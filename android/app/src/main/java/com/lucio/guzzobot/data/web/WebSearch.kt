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
import kotlinx.serialization.json.jsonPrimitive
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
enum class Recency(val tavily: String, val brave: String, val google: String, val langsearch: String, val days: Int) {
    DAY("day", "pd", "qdr:d", "oneDay", 1),
    WEEK("week", "pw", "qdr:w", "oneWeek", 7),
    MONTH("month", "pm", "qdr:m", "oneMonth", 31),
    YEAR("year", "py", "qdr:y", "oneYear", 366);

    companion object {
        fun of(value: String?): Recency? = entries.firstOrNull { it.tavily == value?.trim()?.lowercase() }
    }
}

interface SearchEngine {
    val label: String

    /** Chiave per ricordare un motore in pausa (quota finita) fra una ricerca e l'altra. */
    val id: String get() = label
    suspend fun search(query: String, max: Int, recency: Recency?, news: Boolean): List<SearchHit>
}

class SearchException(
    message: String,
    val code: Int = 0,
    /** Quanto il servizio chiede di aspettare prima di riprovare, se lo dice. */
    val retryAfterMillis: Long? = null,
) : IOException(message)

/**
 * Il motivo che il servizio scrive nel corpo dell'errore («error» o
 * «message»): la prima frase, senza link. Senza, all'utente e al modello
 * arriverebbe solo un numero.
 */
internal fun errorReason(body: String, json: Json): String? = runCatching {
    val obj = json.parseToJsonElement(body).jsonObject
    val text = (obj.string("error") ?: obj.string("message") ?: obj.string("detail")) ?: return null
    text.lineSequence().first().substringBefore(" To continue").trim()
        .replace(Regex("https?://\\S+"), "").trim().take(200).ifBlank { null }
}.getOrNull()

/** I secondi di attesa dal corpo («retry_after_seconds») o dall'intestazione Retry-After. */
internal fun retryAfter(body: String, header: String?, json: Json): Long? {
    val seconds = runCatching {
        json.parseToJsonElement(body).jsonObject["retry_after_seconds"]?.jsonPrimitive?.content?.toLongOrNull()
    }.getOrNull() ?: header?.trim()?.toLongOrNull()
    return seconds?.takeIf { it > 0 }?.times(1000)
}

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
                                "Per avere più ricerche l'utente può aggiungere una chiave gratuita " +
                                "in Impostazioni › Accesso al web › Espandi le ricerche."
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

/** Le risposte che vogliono dire «per ora basta»: quota finita o troppe richieste. */
internal fun quotaError(code: Int): Boolean = code == 402 || code == 429 || code == 432 || code == 433

/**
 * Firecrawl: cerca nel web intero e, senza chiave, non chiede nessuna
 * registrazione. Il limite senza chiave è giornaliero e per indirizzo IP;
 * con una chiave gratuita (1.000 crediti al mese) si va oltre.
 */
class FirecrawlSearch(
    private val apiKey: String,
    private val json: Json,
    /** Paese dei risultati (codice ISO, es. "IT"); vuoto = quello di Firecrawl (USA). */
    private val country: String = "",
    private val baseUrl: String = "https://api.firecrawl.dev",
    private val client: OkHttpClient = searchClient,
) : SearchEngine {

    private val keyless get() = apiKey.isBlank()

    override val label get() = if (keyless) "Firecrawl" else "Firecrawl (con chiave)"
    override val id get() = if (keyless) "firecrawl" else "firecrawl-key"

    override suspend fun search(query: String, max: Int, recency: Recency?, news: Boolean): List<SearchHit> =
        withContext(Dispatchers.IO) {
            val body = buildJsonObject {
                put("query", query)
                // Il limite vale per ciascuna fonte: con le notizie sono due elenchi.
                val limit = max.coerceIn(1, 10)
                put("limit", if (news) (limit + 1) / 2 else limit)
                recency?.let { put("tbs", it.google) }
                country.trim().takeIf { it.length == 2 && it.all(Char::isLetter) }
                    ?.let { put("country", it.uppercase()) }
                if (news) {
                    put(
                        "sources",
                        JsonArray(listOf(JsonPrimitive("web"), JsonPrimitive("news"))),
                    )
                }
            }
            val request = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/v2/search")
                .apply { if (!keyless) header("Authorization", "Bearer ${apiKey.trim()}") }
                .post(json.encodeToString(JsonObject.serializer(), body).toRequestBody(JSON_TYPE))
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val wait = retryAfter(text, response.header("Retry-After"), json)
                    val reason = errorReason(text, json)
                    throw SearchException(
                        when {
                            response.code == 401 -> "La chiave Firecrawl non è valida"
                            response.code == 429 && keyless ->
                                "Firecrawl senza chiave ha finito le ricerche di oggi per questa rete" +
                                    (wait?.let { " (torna disponibile tra circa ${hours(it)})" } ?: "")
                            response.code == 402 -> "I crediti Firecrawl del mese sono finiti"
                            response.code == 429 -> "Firecrawl chiede di rallentare"
                            else -> "Firecrawl ha risposto con l'errore ${response.code}" +
                                (reason?.let { ": $it" } ?: "")
                        },
                        response.code,
                        wait,
                    )
                }
                val data = json.parseToJsonElement(text).jsonObject["data"]
                // Con le notizie la risposta ha due elenchi: prima le notizie, poi il web.
                val groups = when (data) {
                    is JsonObject -> listOf(data["news"], data["web"])
                    is JsonArray -> listOf(data)
                    else -> emptyList()
                }
                groups.flatMap { it.array() }.mapNotNull { element ->
                    val item = element as? JsonObject ?: return@mapNotNull null
                    val url = item.string("url") ?: return@mapNotNull null
                    SearchHit(
                        title = item.string("title").orEmpty(),
                        url = url,
                        snippet = (item.string("description") ?: item.string("snippet")).orEmpty(),
                        date = item.string("date"),
                    )
                }.distinctBy { it.url }.take(max)
            }
        }
}

private fun hours(millis: Long): String {
    val minutes = (millis / 60_000).coerceAtLeast(1)
    return if (minutes < 90) "$minutes minuti" else "${(minutes + 30) / 60} ore"
}

/**
 * Exa: un indice pensato per i modelli. Il piano gratuito rinnova 10 $ al
 * mese, circa 2.500 ricerche del tipo più economico, senza carta.
 */
class ExaSearch(
    private val apiKey: String,
    private val json: Json,
    private val baseUrl: String = "https://api.exa.ai",
    private val client: OkHttpClient = searchClient,
    private val today: () -> java.time.LocalDate = { java.time.LocalDate.now() },
) : SearchEngine {

    override val label = "Exa"

    override suspend fun search(query: String, max: Int, recency: Recency?, news: Boolean): List<SearchHit> =
        withContext(Dispatchers.IO) {
            val body = buildJsonObject {
                put("query", query)
                // «lite» è il tipo più economico: 4 $ ogni mille ricerche.
                put("type", "lite")
                put("numResults", max.coerceIn(1, 10))
                put("contents", buildJsonObject { put("highlights", buildJsonObject { put("maxCharacters", 600) }) })
                recency?.let { put("startPublishedDate", today().minusDays(it.days.toLong()).toString()) }
                if (news) put("category", "news")
            }
            val request = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/search")
                .header("x-api-key", apiKey.trim())
                .post(json.encodeToString(JsonObject.serializer(), body).toRequestBody(JSON_TYPE))
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw SearchException(
                        when (response.code) {
                            401, 403 -> "La chiave Exa non è valida"
                            402 -> "Il credito Exa del mese è finito: si rinnova il primo del mese"
                            429 -> "Exa chiede di rallentare"
                            else -> "Exa ha risposto con l'errore ${response.code}"
                        },
                        response.code,
                    )
                }
                json.parseToJsonElement(text).jsonObject["results"].array().mapNotNull { element ->
                    val item = element as? JsonObject ?: return@mapNotNull null
                    val url = item.string("url") ?: return@mapNotNull null
                    val highlights = item["highlights"].array()
                        .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                        .joinToString(" … ")
                    SearchHit(
                        title = item.string("title").orEmpty(),
                        url = url,
                        snippet = highlights.ifBlank { item.string("text").orEmpty().take(600) },
                        date = item.string("publishedDate")?.take(10),
                    )
                }
            }
        }
}

/**
 * LangSearch: ricerca web gratuita, con una quota che si rinnova ogni giorno
 * a mezzanotte UTC. Serve una chiave, gratis.
 */
class LangSearch(
    private val apiKey: String,
    private val json: Json,
    private val baseUrl: String = "https://api.langsearch.com",
    private val client: OkHttpClient = searchClient,
) : SearchEngine {

    override val label = "LangSearch"

    override suspend fun search(query: String, max: Int, recency: Recency?, news: Boolean): List<SearchHit> =
        withContext(Dispatchers.IO) {
            val body = buildJsonObject {
                put("query", query)
                put("count", max.coerceIn(1, 20))
                put("freshness", recency?.langsearch ?: "noLimit")
            }
            val request = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/v1/web-search")
                .header("Authorization", "Bearer ${apiKey.trim()}")
                .post(json.encodeToString(JsonObject.serializer(), body).toRequestBody(JSON_TYPE))
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw SearchException(
                        when (response.code) {
                            401, 403 -> "La chiave LangSearch non è valida"
                            429 -> "LangSearch ha finito la quota di oggi: riparte a mezzanotte UTC"
                            else -> "LangSearch ha risposto con l'errore ${response.code}"
                        },
                        response.code,
                    )
                }
                val root = json.parseToJsonElement(text).jsonObject
                root["data"]?.jsonObject?.get("webPages")?.jsonObject?.get("value").array().mapNotNull { element ->
                    val item = element as? JsonObject ?: return@mapNotNull null
                    val url = item.string("url") ?: return@mapNotNull null
                    SearchHit(
                        title = item.string("name").orEmpty(),
                        url = url,
                        snippet = (item.string("snippet") ?: item.string("summary") ?: item.string("text"))
                            .orEmpty().take(700),
                        date = item.string("datePublished")?.take(10),
                    )
                }
            }
        }
}

internal fun kotlinx.serialization.json.JsonElement?.array(): JsonArray =
    (this as? JsonArray) ?: runCatching { this?.jsonArray }.getOrNull() ?: JsonArray(emptyList())

internal fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
