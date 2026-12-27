package com.lucio.guzzobot.data.auth

import com.lucio.guzzobot.BuildConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * «Accedi con OpenRouter»: la chiave arriva da sola, senza copiarla.
 *
 * È il flusso OAuth con PKCE che OpenRouter offre alle app: l'utente entra nel
 * suo account dal browser e conferma, OpenRouter rimanda il browser a un
 * indirizzo locale del telefono con un codice, e il codice si scambia con una
 * chiave sua. Le richieste e la quota gratuita restano dell'utente: a chi
 * distribuisce l'app non costa niente.
 *
 * Il ritorno è su `http://localhost:<porta>`, la strada che OpenRouter
 * documenta («Localhost callbacks are supported on any port»): l'app ascolta
 * solo sull'interfaccia di loopback, quindi dalla rete non la vede nessuno.
 */
class OpenRouterLogin(
    private val json: Json,
    private val baseUrl: String = "https://openrouter.ai",
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
) {

    /** La pagina di OpenRouter da aprire nel browser. */
    fun authorizeUrl(callback: String, challenge: String, state: String): String {
        val params = listOf(
            "callback_url" to callback,
            "code_challenge" to challenge,
            "code_challenge_method" to "S256",
            "state" to state,
            "key_label" to KEY_LABEL,
        )
        return "${baseUrl.trimEnd('/')}/auth?" + params.joinToString("&") { (key, value) ->
            "$key=" + URLEncoder.encode(value, "UTF-8")
        }
    }

    /** Scambia il codice con la chiave. Il codice vale una volta e per dieci minuti. */
    suspend fun exchange(code: String, verifier: String): String = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("code", code)
            put("code_verifier", verifier)
            put("code_challenge_method", "S256")
        }
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/v1/auth/keys")
            .post(json.encodeToString(JsonObject.serializer(), body).toRequestBody(JSON_TYPE))
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException(
                    when (response.code) {
                        403 -> "OpenRouter non ha accettato il codice: è scaduto o già usato. Riprova l'accesso."
                        else -> "OpenRouter ha risposto con l'errore ${response.code}"
                    },
                )
            }
            val key = runCatching {
                json.parseToJsonElement(text).jsonObject["key"]?.jsonPrimitive?.contentOrNull
            }.getOrNull()
            key?.takeIf { it.isNotBlank() } ?: throw IOException("OpenRouter non ha restituito una chiave")
        }
    }

    companion object {
        val KEY_LABEL = if (BuildConfig.NEXUS_ONLY) "NEXUS" else "GUZZOBOT"
        private val JSON_TYPE = "application/json".toMediaType()
    }
}

/**
 * Il punto di ritorno sul telefono: un piccolo server che risponde a una sola
 * richiesta, su 127.0.0.1 e, se c'è, su ::1 (il browser può risolvere
 * «localhost» in tutti e due).
 */
class LoopbackCallback private constructor(private val sockets: List<ServerSocket>) : Closeable {

    val port: Int get() = sockets.first().localPort

    val url: String get() = "http://localhost:$port$PATH"

    /**
     * Aspetta che il browser arrivi a [PATH] e ne restituisce i parametri.
     * Al browser risponde con [page]; le altre richieste (la favicon) hanno 404.
     */
    suspend fun await(timeoutMillis: Long, page: String): Map<String, String> = coroutineScope {
        val result = CompletableDeferred<Map<String, String>>()
        sockets.forEach { socket -> launch(Dispatchers.IO) { serve(socket, result, page) } }
        try {
            withTimeout(timeoutMillis) { result.await() }
        } finally {
            // Chiudere sblocca accept(): solo così i lettori finiscono.
            close()
        }
    }

    private fun serve(socket: ServerSocket, result: CompletableDeferred<Map<String, String>>, page: String) {
        while (!result.isCompleted && !socket.isClosed) {
            val connection = try {
                socket.accept()
            } catch (_: IOException) {
                return
            }
            runCatching { handle(connection, result, page) }
        }
    }

    private fun handle(connection: Socket, result: CompletableDeferred<Map<String, String>>, page: String) {
        connection.use { socket ->
            socket.soTimeout = 5_000
            val reader = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            val requestLine = reader.readLine().orEmpty()
            // Le intestazioni si leggono fino in fondo, o il browser vede la
            // connessione chiusa prima di aver finito di scrivere.
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
            }
            val target = requestLine.split(' ').getOrNull(1).orEmpty()
            if (requestLine.startsWith("GET ") && target.substringBefore('?') == PATH) {
                respond(socket, 200, page)
                result.complete(parseQuery(target.substringAfter('?', "")))
            } else {
                respond(socket, 404, "")
            }
        }
    }

    private fun respond(socket: Socket, code: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val status = if (code == 200) "200 OK" else "404 Not Found"
        val head = "HTTP/1.1 $status\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        socket.getOutputStream().apply {
            write(head.toByteArray(Charsets.ISO_8859_1))
            write(bytes)
            flush()
        }
    }

    override fun close() {
        sockets.forEach { runCatching { it.close() } }
    }

    companion object {
        const val PATH = "/callback"

        fun open(): LoopbackCallback {
            val v4 = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
            // La stessa porta anche su IPv6, se il telefono ce l'ha: non è un
            // errore se manca.
            val v6 = runCatching { ServerSocket(v4.localPort, 8, InetAddress.getByName("::1")) }.getOrNull()
            return LoopbackCallback(listOfNotNull(v4, v6))
        }

        internal fun parseQuery(query: String): Map<String, String> =
            query.substringBefore('#').split('&').mapNotNull { part ->
                val key = part.substringBefore('=', "")
                if (key.isBlank()) return@mapNotNull null
                key to runCatching { URLDecoder.decode(part.substringAfter('=', ""), "UTF-8") }.getOrDefault("")
            }.toMap()

        /**
         * La pagina che il browser mostra al ritorno. Il pulsante riporta
         * nell'app; lo script ci prova da solo, ma molti browser vogliono un tocco.
         */
        fun page(title: String, message: String, button: String): String {
            fun esc(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            return """<!doctype html><html lang="it"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>${if (BuildConfig.NEXUS_ONLY) "NEXUS" else "GUZZOBOT"}</title>
<style>body{font-family:system-ui,sans-serif;background:#faf9f5;color:#1f1e1d;margin:0;padding:48px 24px;text-align:center}
@media (prefers-color-scheme:dark){body{background:#262624;color:#f5f4ef}}
h1{font-size:22px;margin:0 0 12px}p{font-size:16px;line-height:1.5;margin:0 0 28px}
a{display:inline-block;background:#d97757;color:#fff;text-decoration:none;padding:14px 26px;border-radius:14px;font-size:16px}</style>
</head><body><h1>${esc(title)}</h1><p>${esc(message)}</p><a href="$BACK">${esc(button)}</a>
<script>setTimeout(function(){location.href="$BACK"},400)</script></body></html>"""
        }

        /** Riporta nell'app: lo intercetta OAuthRedirectActivity, che si chiude subito. */
        val BACK = BuildConfig.APP_SCHEME + "://oauth?back=1"
    }
}
