package com.lucio.guzzobot.data.web

import com.lucio.guzzobot.data.remote.ToolCall
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Il web come strumento del modello.
 *
 * Un modello sa solo quello che ha letto fino al giorno del suo addestramento:
 * di quello che è successo dopo non sa nulla, e se non glielo si dice
 * inventa. Con questi due strumenti cerca e legge da sé, nel momento in cui
 * gli serve: prima cerca, poi apre le pagine che contano.
 */
object WebTools {

    const val SEARCH = "web_search"
    const val FETCH = "web_fetch"

    val names = setOf(SEARCH, FETCH)

    /** Quanti caratteri di una pagina mandare per volta: oltre, satura la finestra. */
    const val PAGE_CHARS = 12_000

    fun definitions() = buildJsonArray {
        add(
            function(
                name = SEARCH,
                description = "Cerca sul web in tempo reale. Usalo per tutto ciò che può " +
                    "essere cambiato dopo il tuo addestramento o che non sai con certezza: " +
                    "notizie, eventi, prezzi, orari, meteo, risultati, persone, versioni di " +
                    "software, documentazione. Restituisce titoli, indirizzi ed estratti; " +
                    "per i dettagli apri le pagine con web_fetch.",
            ) {
                putJsonObject("query") {
                    put("type", "string")
                    put("description", "Cosa cercare, come lo scriveresti in un motore di ricerca.")
                }
                putJsonObject("recency") {
                    put("type", "string")
                    putJsonArray("enum") { listOf("day", "week", "month", "year").forEach { add(JsonPrimitive(it)) } }
                    put("description", "Facoltativo: limita ai risultati dell'ultimo giorno, settimana, mese o anno.")
                }
                putJsonObject("news") {
                    put("type", "boolean")
                    put("description", "Facoltativo: true per cercare fra le notizie.")
                }
            },
        )
        add(
            function(
                name = FETCH,
                description = "Apre una pagina web e ne restituisce il testo e i link. " +
                    "Usalo per leggere un risultato di web_search o un indirizzo dato " +
                    "dall'utente. Le pagine lunghe arrivano a pezzi: per il seguito " +
                    "richiama con start.",
            ) {
                putJsonObject("url") {
                    put("type", "string")
                    put("description", "L'indirizzo completo della pagina.")
                }
                putJsonObject("start") {
                    put("type", "integer")
                    put("description", "Facoltativo: da quale carattere riprendere una pagina lunga.")
                }
            },
        )
    }

    private fun function(
        name: String,
        description: String,
        properties: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit,
    ): JsonObject = buildJsonObject {
        put("type", "function")
        putJsonObject("function") {
            put("name", name)
            put("description", description)
            putJsonObject("parameters") {
                put("type", "object")
                putJsonObject("properties", properties)
                putJsonArray("required") { add(JsonPrimitive(if (name == SEARCH) "query" else "url")) }
            }
        }
    }

    fun describe(call: ToolCall, json: Json): String {
        val arguments = arguments(call.arguments, json)
        return when (call.name) {
            SEARCH -> "Cerco sul web: " + arguments.text("query").take(80)
            else -> "Leggo " + arguments.text("url").removePrefix("https://").removePrefix("http://").take(80)
        }
    }

    /** Le istruzioni che accompagnano gli strumenti nel prompt di sistema. */
    fun systemPrompt(engine: String, fullWeb: Boolean): String = buildString {
        append("Hai accesso al web in tempo reale con web_search (motore: $engine) e web_fetch. ")
        append("Quando la risposta dipende da fatti recenti o che possono essere cambiati ")
        append("(notizie, prezzi, orari, meteo, risultati, versioni, persone), cerca prima di ")
        append("rispondere invece di affidarti alla memoria, e non dire mai che non puoi ")
        append("accedere a internet. Apri le pagine più promettenti per verificare. ")
        append("Cita le fonti con link markdown, e distingui ciò che hai letto da ciò che deduci.")
        if (!fullWeb) {
            append(" La ricerca ora copre solo Wikipedia; web_fetch invece apre qualsiasi pagina. ")
            append("Se serve il web intero, l'utente può aggiungere una chiave di ricerca gratuita ")
            append("in Impostazioni › Accesso al web.")
        }
    }

    fun formatHits(query: String, engine: String, hits: List<SearchHit>, note: String? = null): String =
        buildString {
            note?.let { append(it).append("\n\n") }
            if (hits.isEmpty()) {
                append("Nessun risultato per «$query» ($engine). Prova con altre parole.")
                return@buildString
            }
            append("Risultati per «$query» ($engine):\n")
            hits.forEachIndexed { index, hit ->
                append("\n").append(index + 1).append(". ").append(hit.title.ifBlank { hit.url }).append('\n')
                append("   ").append(hit.url).append('\n')
                val snippet = hit.snippet.replace(Regex("\\s+"), " ").trim().take(700)
                val date = hit.date?.let { "[$it] " }.orEmpty()
                if (snippet.isNotEmpty() || date.isNotEmpty()) append("   ").append(date).append(snippet).append('\n')
            }
            append("\nPer leggere una pagina per intero usa web_fetch. Cita le fonti con i loro link.")
        }

    fun formatPage(page: WebPage.Read, start: Int): String = buildString {
        val total = page.text.length
        val from = start.coerceIn(0, total)
        val to = (from + PAGE_CHARS).coerceAtMost(total)
        if (page.title.isNotBlank()) append("Titolo: ").append(page.title).append('\n')
        append("Indirizzo: ").append(page.url).append('\n')
        if (total == 0) {
            append("\nLa pagina non contiene testo leggibile: forse si costruisce con JavaScript. ")
            append("Prova un'altra fonte.")
            return@buildString
        }
        if (from > 0 || to < total) {
            append("[caratteri ").append(from).append("–").append(to).append(" di ").append(total)
            if (to < total) append("; per il seguito richiama web_fetch con start=").append(to)
            append("]\n")
        }
        append('\n').append(page.text, from, to).append('\n')
        if (to >= total && page.links.isNotEmpty()) {
            append("\nLink nella pagina:\n")
            page.links.forEach { (label, href) -> append("- ").append(label).append(": ").append(href).append('\n') }
        }
    }

    internal fun arguments(raw: String, json: Json): JsonObject = runCatching {
        json.parseToJsonElement(raw.ifBlank { "{}" }).jsonObject
    }.getOrElse { JsonObject(emptyMap()) }

    internal fun JsonObject.text(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    internal fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }

    internal fun JsonObject.flag(key: String): Boolean =
        (this[key] as? JsonPrimitive)?.contentOrNull?.lowercase() == "true"
}

/**
 * Chi esegue davvero gli strumenti del web: il motore scelto, con Wikipedia
 * sempre pronta come ripiego, e la lettura delle pagine dal telefono.
 */
class WebRunner(
    private val engine: SearchEngine,
    private val fallback: SearchEngine?,
    private val page: WebPage,
    private val json: Json,
) {
    /** True se si cerca nel web intero, non solo su Wikipedia. */
    val fullWeb: Boolean get() = engine !is WikipediaSearch

    val engineLabel: String get() = engine.label

    suspend fun execute(call: ToolCall): String {
        val arguments = WebTools.arguments(call.arguments, json)
        return with(WebTools) {
            when (call.name) {
                WebTools.SEARCH -> search(
                    query = arguments.text("query"),
                    recency = Recency.of(arguments.text("recency")),
                    news = arguments.flag("news"),
                )
                WebTools.FETCH -> {
                    val url = arguments.text("url")
                    if (url.isBlank()) throw SearchException("Serve l'indirizzo della pagina")
                    formatPage(page.read(url), arguments.int("start") ?: 0)
                }
                else -> throw SearchException("Strumento sconosciuto: ${call.name}")
            }
        }
    }

    private suspend fun search(query: String, recency: Recency?, news: Boolean): String {
        if (query.isBlank()) throw SearchException("Serve cosa cercare")
        return try {
            WebTools.formatHits(query, engine.label, engine.search(query, MAX_RESULTS, recency, news))
        } catch (error: Throwable) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            val backup = fallback ?: throw error
            // Meglio Wikipedia che niente, ma il modello deve sapere perché.
            val note = "${engine.label} non ha risposto (${error.message}): ripiego su ${backup.label}."
            WebTools.formatHits(query, backup.label, backup.search(query, MAX_RESULTS, recency, news), note)
        }
    }

    private companion object {
        const val MAX_RESULTS = 6
    }
}

/** Costruisce il WebRunner secondo le chiavi che l'utente ha messo. */
class WebAccess(
    private val json: Json,
    private val page: WebPage = WebPage(),
) {
    fun runner(tavilyKey: String, braveKey: String, language: String): WebRunner {
        val wikipedia = WikipediaSearch(language, json)
        val engine = when {
            tavilyKey.isNotBlank() -> TavilySearch(tavilyKey.trim(), json)
            braveKey.isNotBlank() -> BraveSearch(braveKey.trim(), json)
            else -> wikipedia
        }
        return WebRunner(engine, wikipedia.takeIf { engine !== it }, page, json)
    }

    companion object {
        const val TAVILY_SECRET = "web_tavily"
        const val BRAVE_SECRET = "web_brave"
        const val TAVILY_SIGNUP = "https://app.tavily.com"
        const val BRAVE_SIGNUP = "https://api-dashboard.search.brave.com"
    }
}
