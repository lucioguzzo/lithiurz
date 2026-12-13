package com.lucio.guzzobot.data.web

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Un risultato di ricerca, quale che sia il motore che l'ha trovato. */
data class SearchHit(
    val title: String,
    val url: String,
    val snippet: String,
    val date: String? = null,
)

/** Quanto indietro guardare: lo decide il modello, secondo la domanda. */
enum class Recency(val tavily: String, val brave: String) {
    DAY("day", "pd"),
    WEEK("week", "pw"),
    MONTH("month", "pm"),
    YEAR("year", "py");

    companion object {
        fun of(value: String?): Recency? = entries.firstOrNull { it.tavily == value?.trim()?.lowercase() }
    }
}

interface SearchEngine {
    val label: String
    suspend fun search(query: String, max: Int, recency: Recency?, news: Boolean): List<SearchHit>
}

class SearchException(message: String, val code: Int = 0) : IOException(message)

internal val searchClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .build()
}

private val JSON_TYPE = "application/json".toMediaType()

/** Toglie i tag che alcuni motori lasciano negli estratti (<strong> e simili). */
internal fun plain(html: String): String = Jsoup.parse(html).text().trim()

/**
 * Tavily: un motore fatto per i modelli, che restituisce già estratti puliti.
 * Il piano gratuito dà 1.000 ricerche al mese senza carta di credito.
 */
class TavilySearch(
    private val apiKey: String,
    private val json: Json,
    private val baseUrl: String = "https://api.tavily.com",
    private val client: OkHttpClient = searchClient,
) : SearchEngine {

    override val label = "Tavily"

    override suspend fun search(query: String, max: Int, recency: Recency?, news: Boolean): List<SearchHit> =
        withContext(Dispatchers.IO) {
            val body = buildJsonObject {
                put("query", query)
                put("max_results", max)
                put("search_depth", "basic")
                put("topic", if (news) "news" else "general")
                recency?.let { put("time_range", it.tavily) }
            }
            val request = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/search")
                .header("Authorization", "Bearer $apiKey")
                .post(json.encodeToString(JsonObject.serializer(), body).toRequestBody(JSON_TYPE))
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw SearchException(tavilyError(response.code), response.code)
                val root = json.parseToJsonElement(text).jsonObject
                root["results"].array().mapNotNull { element ->
                    val item = element as? JsonObject ?: return@mapNotNull null
                    val url = item.string("url") ?: return@mapNotNull null
                    SearchHit(
                        title = item.string("title").orEmpty(),
                        url = url,
                        snippet = item.string("content").orEmpty(),
                        date = item.string("published_date"),
                    )
                }
            }
        }

    private fun tavilyError(code: Int): String = when (code) {
        401 -> "La chiave Tavily non è valida: controllala in Impostazioni › Accesso al web"
        429 -> "Tavily chiede di rallentare: troppe ricerche in poco tempo"
        432, 433 -> "Le ricerche Tavily del mese sono finite: ripartono il primo del mese"
        else -> "Tavily ha risposto con l'errore $code"
    }
}

/**
 * Brave Search: un indice proprio, indipendente da Google e Bing. Ogni mese
 * regala un credito, ma per attivarlo chiede una carta di credito.
 */
class BraveSearch(
    private val apiKey: String,
    private val json: Json,
    private val baseUrl: String = "https://api.search.brave.com",
    private val client: OkHttpClient = searchClient,
) : SearchEngine {

    override val label = "Brave Search"

    override suspend fun search(query: String, max: Int, recency: Recency?, news: Boolean): List<SearchHit> =
        withContext(Dispatchers.IO) {
            val url = "${baseUrl.trimEnd('/')}/res/v1/web/search".toHttpUrl().newBuilder()
                .addQueryParameter("q", query)
                .addQueryParameter("count", max.coerceIn(1, 20).toString())
                .apply { recency?.let { addQueryParameter("freshness", it.brave) } }
                .build()
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("X-Subscription-Token", apiKey)
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw SearchException(
                        when (response.code) {
                            401, 403 -> "La chiave Brave non è valida: controllala in Impostazioni › Accesso al web"
                            429 -> "Brave chiede di rallentare, o il credito del mese è finito"
                            else -> "Brave Search ha risposto con l'errore ${response.code}"
                        },
                        response.code,
                    )
                }
                val root = json.parseToJsonElement(text).jsonObject
                root["web"]?.jsonObject?.get("results").array().mapNotNull { element ->
                    val item = element as? JsonObject ?: return@mapNotNull null
                    val link = item.string("url") ?: return@mapNotNull null
                    SearchHit(
                        title = plain(item.string("title").orEmpty()),
                        url = link,
                        snippet = plain(item.string("description").orEmpty()),
                        date = item.string("age") ?: item.string("page_age"),
                    )
                }
            }
        }
}

/**
 * Wikipedia: non chiede chiavi, ed è il ripiego quando non c'è un motore
 * configurato. Copre i fatti e le voci aggiornate, non le notizie di oggi.
 */
class WikipediaSearch(
    private val language: String,
    private val json: Json,
    private val baseUrl: String? = null,
    private val client: OkHttpClient = searchClient,
) : SearchEngine {

    override val label = "Wikipedia"

    private val host: String
        get() = baseUrl ?: "https://${language.ifBlank { "it" }}.wikipedia.org"

    override suspend fun search(query: String, max: Int, recency: Recency?, news: Boolean): List<SearchHit> =
        withContext(Dispatchers.IO) {
            val url = "${host.trimEnd('/')}/w/api.php".toHttpUrl().newBuilder()
                .addQueryParameter("action", "query")
                .addQueryParameter("list", "search")
                .addQueryParameter("srsearch", query)
                .addQueryParameter("srlimit", max.coerceIn(1, 10).toString())
                .addQueryParameter("format", "json")
                .addQueryParameter("utf8", "1")
                .build()
            val request = Request.Builder()
                .url(url)
                // Wikimedia chiede che ogni programma si presenti col suo nome,
                // la versione e la libreria che usa.
                .header("User-Agent", "GUZZOBOT/${com.lucio.guzzobot.BuildConfig.VERSION_NAME} (Android) okhttp/4.12.0")
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw SearchException(
                        if (response.code == 429) {
                            // Le ricerche anonime hanno un tetto. Leggere le voci
                            // invece funziona: il modello può aprirle da sé.
                            "Wikipedia limita le ricerche senza chiave e per ora non risponde. " +
                                "Puoi aprire direttamente le pagine con web_fetch (per esempio " +
                                "${host.trimEnd('/')}/wiki/Titolo_della_voce, o il sito di un giornale). " +
                                "Per cercare nel web intero l'utente può aggiungere una chiave " +
                                "Tavily gratuita in Impostazioni › Accesso al web."
                        } else {
                            "Wikipedia ha risposto con l'errore ${response.code}"
                        },
                        response.code,
                    )
                }
                val root = json.parseToJsonElement(text).jsonObject
                root["query"]?.jsonObject?.get("search").array().mapNotNull { element ->
                    val item = element as? JsonObject ?: return@mapNotNull null
                    val title = item.string("title") ?: return@mapNotNull null
                    SearchHit(
                        title = title,
                        url = "${host.trimEnd('/')}/wiki/" +
                            java.net.URLEncoder.encode(title.replace(' ', '_'), "UTF-8")
                                .replace("%2F", "/").replace("%3A", ":"),
                        snippet = plain(item.string("snippet").orEmpty()),
                        date = item.string("timestamp")?.take(10),
                    )
                }
            }
        }
}

private fun kotlinx.serialization.json.JsonElement?.array(): JsonArray =
    (this as? JsonArray) ?: runCatching { this?.jsonArray }.getOrNull() ?: JsonArray(emptyList())

private fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
