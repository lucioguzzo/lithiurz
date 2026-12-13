package com.lucio.guzzobot.data.web

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeTraversor
import org.jsoup.select.NodeVisitor
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * Legge una pagina web dal telefono e la riduce al testo che conta.
 *
 * Nessun servizio in mezzo: la richiesta parte da qui, come da un browser,
 * e la pagina non passa da nessun altro. Al modello arriva il testo, senza
 * script, menu e piè di pagina, più l'elenco dei link per proseguire.
 */
class WebPage(
    /** Solo per i test, che girano su un server locale. */
    private val allowPrivate: Boolean = false,
    client: OkHttpClient? = null,
) {

    data class Read(
        val url: String,
        val title: String,
        val text: String,
        val links: List<Pair<String, String>>,
    )

    private val client: OkHttpClient = client ?: OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .addNetworkInterceptor(LocalGuard { allowPrivate })
        .build()

    suspend fun read(address: String): Read = withContext(Dispatchers.IO) {
        val url = normalize(address)
            ?: throw IOException("Indirizzo non valido: «${address.take(200)}»")
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,text/plain,application/json;q=0.9,*/*;q=0.5")
            .header("Accept-Language", "it,en;q=0.8")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("La pagina ha risposto ${response.code}: ${url.take(200)}")
            }
            val body = response.body ?: throw IOException("Pagina vuota")
            val type = body.contentType()
            val subtype = type?.subtype.orEmpty().lowercase()
            val finalUrl = response.request.url.toString()
            if (type != null && type.type != "text" && subtype !in READABLE) {
                throw IOException(
                    "La pagina non è testo (${type.type}/${type.subtype}): " +
                        "non la posso leggere da qui",
                )
            }
            val bytes = body.source().let { source ->
                source.request(MAX_BYTES)
                source.buffer.readByteArray(minOf(source.buffer.size, MAX_BYTES))
            }
            val charset = type?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
            val raw = String(bytes, charset)
            if (subtype == "html" || subtype == "xhtml+xml" || looksLikeHtml(raw)) {
                html(raw, finalUrl)
            } else {
                Read(url = finalUrl, title = "", text = tidy(raw), links = emptyList())
            }
        }
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/124.0 Mobile Safari/537.36 GUZZOBOT"

        /** Oltre, una pagina è quasi sempre roba che al modello non serve. */
        private const val MAX_BYTES = 3L * 1024 * 1024
        private const val MAX_LINKS = 40

        private val READABLE = setOf("html", "xhtml+xml", "json", "xml", "rss+xml", "atom+xml", "javascript")
        private val NOISE = "script,style,noscript,svg,canvas,iframe,template,nav,footer,header," +
            "aside,form,button,dialog,[role=navigation],[role=banner],[role=contentinfo]," +
            "[aria-hidden=true],.cookie,.cookies,#cookie-banner"
        private val BLOCKS = setOf(
            "p", "div", "section", "article", "main", "ul", "ol", "table", "tr", "blockquote",
            "pre", "figure", "figcaption", "dl", "dt", "dd", "hr", "address", "details", "summary",
        )
        private val HEADINGS = mapOf("h1" to 1, "h2" to 2, "h3" to 3, "h4" to 4, "h5" to 5, "h6" to 6)

        /** Accetta anche «esempio.it/pagina», ma solo http e https. */
        fun normalize(address: String): String? {
            val trimmed = address.trim()
            if (trimmed.isEmpty()) return null
            val scheme = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):").find(trimmed)?.groupValues?.get(1)?.lowercase()
            val withScheme = when {
                scheme == null -> "https://$trimmed"
                scheme == "http" || scheme == "https" -> trimmed
                // «localhost:8080» ha la forma di uno schema, ma non lo è.
                !trimmed.contains("://") && Regex("^[^/]+:\\d+").containsMatchIn(trimmed) ->
                    "https://$trimmed"
                else -> return null
            }
            return withScheme.toHttpUrlOrNull()?.toString()
        }

        fun html(raw: String, baseUrl: String): Read {
            val document = Jsoup.parse(raw, baseUrl)
            val title = document.title().trim()
            document.select(NOISE).remove()
            val root = mainContent(document)
            val links = LinkedHashMap<String, String>()
            root.select("a[href]").forEach { anchor ->
                val href = anchor.absUrl("href")
                val label = anchor.text().trim()
                if (href.startsWith("http") && label.length >= 2 && href !in links && links.size < MAX_LINKS) {
                    links[href] = label.take(100)
                }
            }
            return Read(
                url = baseUrl,
                title = title,
                text = tidy(text(root)),
                links = links.map { (href, label) -> label to href },
            )
        }

        /**
         * Dove sta il contenuto. Un solo <article> è l'articolo; molti sono
         * l'elenco di una homepage, e prenderne uno vorrebbe dire perdere
         * tutti gli altri. Un contenitore che tiene meno di un quarto del
         * testo della pagina non è quello principale.
         */
        private fun mainContent(document: org.jsoup.nodes.Document): Element {
            val body = document.body() ?: return document
            val whole = body.text().length
            val articles = body.select("article")
            val candidates = listOfNotNull(
                articles.singleOrNull(),
                body.selectFirst("main"),
                body.selectFirst("[role=main]"),
            )
            return candidates.firstOrNull { it.text().length * 4 >= whole } ?: body
        }

        private fun text(root: Node): String {
            val out = StringBuilder()
            NodeTraversor.traverse(
                object : NodeVisitor {
                    override fun head(node: Node, depth: Int) {
                        when (node) {
                            is TextNode -> out.append(node.text())
                            is Element -> {
                                val name = node.normalName()
                                when {
                                    name in HEADINGS ->
                                        out.append("\n\n").append("#".repeat(HEADINGS.getValue(name))).append(' ')
                                    name == "li" -> out.append("\n- ")
                                    name == "br" -> out.append('\n')
                                    name == "td" || name == "th" -> out.append(" | ")
                                    name in BLOCKS -> out.append('\n')
                                }
                            }
                        }
                    }

                    override fun tail(node: Node, depth: Int) {
                        if (node is Element) {
                            val name = node.normalName()
                            if (name in BLOCKS || name in HEADINGS) out.append('\n')
                        }
                    }
                },
                root,
            )
            return out.toString()
        }

        fun tidy(text: String): String = text
            .replace(' ', ' ')
            .replace(Regex("[ \\t\\x0B\\f\\r]+"), " ")
            .lines()
            .joinToString("\n") { it.trim() }
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()

        private fun looksLikeHtml(raw: String): Boolean {
            val head = raw.take(600).trimStart().lowercase()
            return head.startsWith("<!doctype html") || head.startsWith("<html")
        }

        /** Router di casa, stampanti, servizi del telefono: il modello lì non ci va. */
        fun isPrivate(address: InetAddress): Boolean {
            if (address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress ||
                address.isAnyLocalAddress || address.isMulticastAddress
            ) {
                return true
            }
            val bytes = address.address
            if (address is Inet6Address) {
                // fc00::/7, gli indirizzi locali di IPv6.
                return (bytes[0].toInt() and 0xfe) == 0xfc
            }
            // 100.64.0.0/10, la rete condivisa degli operatori.
            val first = bytes[0].toInt() and 0xff
            val second = bytes[1].toInt() and 0xff
            return first == 100 && second in 64..127 || first == 0
        }
    }

    /**
     * Controlla l'indirizzo a cui ci si è davvero collegati, anche dopo un
     * reindirizzamento: è l'unico punto in cui un nome non può mentire.
     */
    private class LocalGuard(private val allowPrivate: () -> Boolean) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
            val route = chain.connection()?.route()
            if (!allowPrivate() && route != null && route.proxy.type() == Proxy.Type.DIRECT &&
                isPrivate(route.socketAddress.address)
            ) {
                throw IOException("Indirizzo della rete locale: non lo apro")
            }
            return chain.proceed(chain.request())
        }
    }
}
