package com.lucio.guzzobot.data.usage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URI
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

/** Un listino: dollari per token, non per milione, così i conti non si dividono. */
@Serializable
data class Price(
    val input: Double,
    val output: Double,
    /** I token letti dalla cache del provider, che costano meno. */
    val cached: Double? = null,
) {
    companion object {
        fun perMillion(input: Double, output: Double, cached: Double? = null) =
            Price(input / 1e6, output / 1e6, cached?.div(1e6))

        val FREE = Price(0.0, 0.0, 0.0)
    }
}

/** Da dove viene un prezzo: per poter scrivere «stima» quando lo è. */
enum class PriceSource { OFFICIAL, OPENROUTER, USER, FREE, LOCAL }

data class Quote(val price: Price, val source: PriceSource)

/**
 * Quanto costa un modello, e quindi una risposta.
 *
 * Tre fonti, in quest'ordine di fiducia:
 * 1. il prezzo che l'utente ha scritto a mano, se l'ha fatto;
 * 2. i listini ufficiali che l'app conosce (DeepSeek, che è il provider
 *    predefinito e ha tariffe diverse per ora del giorno);
 * 3. il catalogo pubblico di OpenRouter, che espone il prezzo per token di
 *    centinaia di modelli e non chiede nessuna chiave. Per chi usa OpenRouter
 *    è il prezzo vero; per chi chiama direttamente Google o OpenAI è il
 *    prezzo di listino del produttore, che OpenRouter ricarica senza
 *    maggiorazione sui token: una stima buona, ma una stima.
 *
 * Quando nessuna fonte lo conosce il costo resta «non noto», non zero.
 */
class PriceBook(
    private val dir: File?,
    private val json: Json,
    private val now: () -> Instant = Instant::now,
) {
    private val catalog = MutableStateFlow<Map<String, Price>>(emptyMap())
    private val _overrides = MutableStateFlow<Map<String, Price>>(emptyMap())

    /** I prezzi scritti dall'utente, per chiave «vendor|modello». */
    val overrides: StateFlow<Map<String, Price>> = _overrides

    /** Quando è stato scaricato il catalogo l'ultima volta (0 = mai). */
    var catalogAt: Long = 0L
        private set

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .build()
    }

    init {
        load()
    }

    private fun load() {
        val folder = dir ?: return
        runCatching {
            val file = File(folder, CATALOG_FILE)
            if (file.exists()) {
                catalog.value = json.decodeFromString(PRICES, file.readText())
                catalogAt = file.lastModified()
            }
        }
        runCatching {
            val file = File(folder, OVERRIDES_FILE)
            if (file.exists()) _overrides.value = json.decodeFromString(PRICES, file.readText())
        }
    }

    /** Sostituisce il catalogo con quello dato: per i test, e per l'aggiornamento. */
    fun useCatalog(prices: Map<String, Price>) {
        catalog.value = prices
    }

    /** Scarica il catalogo di OpenRouter se è più vecchio di un giorno. */
    suspend fun refreshIfStale(maxAgeMillis: Long = DAY) {
        if (catalog.value.isNotEmpty() && now().toEpochMilli() - catalogAt < maxAgeMillis) return
        runCatching { refresh() }
    }

    suspend fun refresh(): Int = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(CATALOG_URL).get().build()
        val body = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Catalogo prezzi: HTTP ${response.code}")
            response.body?.string().orEmpty()
        }
        val parsed = parseCatalog(body, json)
        if (parsed.isEmpty()) error("Catalogo prezzi vuoto")
        catalog.value = parsed
        dir?.let { folder ->
            folder.mkdirs()
            File(folder, CATALOG_FILE).writeText(json.encodeToString(PRICES, parsed))
        }
        catalogAt = now().toEpochMilli()
        parsed.size
    }

    fun setOverride(vendor: String, model: String, price: Price?) {
        val key = key(vendor, model)
        val updated = _overrides.value.toMutableMap().apply {
            if (price == null) remove(key) else put(key, price)
        }
        _overrides.value = updated
        dir?.let { folder ->
            runCatching {
                folder.mkdirs()
                File(folder, OVERRIDES_FILE).writeText(json.encodeToString(PRICES, updated))
            }
        }
    }

    /** Il prezzo di un modello servito da [baseUrl], se lo si conosce. */
    fun quote(baseUrl: String, model: String): Quote? {
        val vendor = vendorOf(baseUrl)
        _overrides.value[key(vendor, model)]?.let { return Quote(it, PriceSource.USER) }
        if (vendor == LOCAL) return Quote(Price.FREE, PriceSource.LOCAL)
        if (isFree(vendor, model)) return Quote(Price.FREE, PriceSource.FREE)
        official(vendor, model)?.let { return Quote(it, PriceSource.OFFICIAL) }
        val id = when (vendor) {
            "openrouter" -> model
            else -> OPENROUTER_PREFIX[vendor]?.let { it + model.removePrefix("models/") }
        } ?: return null
        val known = catalog.value
        val price = known[id] ?: known[id.substringBefore(':')] ?: return null
        return Quote(price, PriceSource.OPENROUTER)
    }

    /** Il conto di una chiamata. */
    fun charge(baseUrl: String, model: String, usage: Usage): Charge {
        val vendor = vendorOf(baseUrl)
        val quote = quote(baseUrl, model)
        val computed = quote?.price?.let { price ->
            val cached = usage.cachedTokens.coerceIn(0, usage.promptTokens)
            (usage.promptTokens - cached) * price.input +
                cached * (price.cached ?: price.input) +
                usage.completionTokens * price.output
        }
        // Il conto che manda OpenRouter è il conto vero: vince sul calcolo,
        // a meno che l'utente non abbia deciso un prezzo suo.
        val cost = if (quote?.source == PriceSource.USER) computed else usage.reportedCostUsd ?: computed
        return Charge(
            model = model,
            vendor = vendor,
            promptTokens = usage.promptTokens,
            completionTokens = usage.completionTokens,
            cachedTokens = usage.cachedTokens,
            costUsd = cost,
            estimated = usage.estimated,
        )
    }

    /** Una stima prima di spendere: per [promptTokens] in entrata e [completionTokens] in uscita. */
    fun estimate(baseUrl: String, model: String, promptTokens: Long, completionTokens: Long): Double? =
        quote(baseUrl, model)?.price?.let { it.input * promptTokens + it.output * completionTokens }

    private fun isFree(vendor: String, model: String): Boolean = when {
        model.endsWith(":free", ignoreCase = true) -> true
        vendor == "openrouter" && model.equals("openrouter/free", ignoreCase = true) -> true
        // I modelli che Z.ai dichiara senza costo a token.
        vendor == "zai" -> ZAI_FREE.any { model.equals(it, ignoreCase = true) }
        else -> false
    }

    /**
     * I listini ufficiali scritti nell'app.
     *
     * DeepSeek, da api-docs.deepseek.com/quick_start/pricing (letta il
     * 20 dicembre 2026): due modelli, con la cache che costa una frazione e
     * le ore di punta (01-04 e 06-10 UTC, dal lunedì al venerdì) che costano
     * il doppio. I nomi vecchi di Flash sono serviti e fatturati come Flash.
     */
    private fun official(vendor: String, model: String): Price? {
        if (vendor != "deepseek") return null
        val name = model.lowercase()
        val peak = isDeepSeekPeak(now())
        val factor = if (peak) 1.0 else 0.5
        val base = when {
            name.startsWith("deepseek-v4-pro") -> Price.perMillion(1.32, 3.96, 0.044)
            name == "deepseek-flash" || name.startsWith("deepseek-v4-flash") ||
                name == "deepseek-chat" || name == "deepseek-reasoner" ->
                Price.perMillion(0.30, 1.20, 0.006)
            else -> return null
        }
        return Price(base.input * factor, base.output * factor, base.cached?.times(factor))
    }

    companion object {
        const val LOCAL = "local"
        private const val CATALOG_URL = "https://openrouter.ai/api/v1/models"
        private const val CATALOG_FILE = "openrouter.json"
        private const val OVERRIDES_FILE = "overrides.json"
        private const val DAY = 24L * 60 * 60 * 1000
        private val PRICES = MapSerializer(String.serializer(), Price.serializer())

        private val ZAI_FREE = listOf("glm-4.7-flash", "glm-4.5-flash", "glm-4.6v-flash")

        /** Il nome che un produttore ha su OpenRouter, per ritrovarne il listino. */
        private val OPENROUTER_PREFIX = mapOf(
            "google" to "google/",
            "openai" to "openai/",
            "xai" to "x-ai/",
            "moonshot" to "moonshotai/",
            "zai" to "z-ai/",
            "mistral" to "mistralai/",
            "deepseek" to "deepseek/",
        )

        fun key(vendor: String, model: String) = "$vendor|$model"

        /** Chi serve il modello, ricavato dall'indirizzo: indipendente dal nome dato al provider. */
        fun vendorOf(baseUrl: String): String {
            val trimmed = baseUrl.trim()
            if (trimmed.startsWith("http://", ignoreCase = true)) return LOCAL
            val host = runCatching { URI(trimmed).host }.getOrNull()?.lowercase() ?: return trimmed
            return when {
                host.endsWith("deepseek.com") -> "deepseek"
                host.endsWith("openrouter.ai") -> "openrouter"
                host.endsWith("generativelanguage.googleapis.com") -> "google"
                host.endsWith("openai.com") -> "openai"
                host.endsWith("x.ai") -> "xai"
                host.contains("moonshot") -> "moonshot"
                host.endsWith("z.ai") || host.endsWith("bigmodel.cn") -> "zai"
                host.endsWith("mistral.ai") -> "mistral"
                host.endsWith("groq.com") -> "groq"
                host.endsWith("cerebras.ai") -> "cerebras"
                else -> host
            }
        }

        fun isDeepSeekPeak(at: Instant): Boolean {
            val utc = at.atOffset(ZoneOffset.UTC)
            if (utc.dayOfWeek == DayOfWeek.SATURDAY || utc.dayOfWeek == DayOfWeek.SUNDAY) return false
            val hour = utc.hour
            return hour in 1..3 || hour in 6..9
        }

        /** Dal JSON di /models di OpenRouter ai soli prezzi, in dollari per token. */
        fun parseCatalog(body: String, json: Json): Map<String, Price> = runCatching {
            json.parseToJsonElement(body).jsonObject["data"]?.jsonArray.orEmpty()
                .mapNotNull { element ->
                    val item = element as? JsonObject ?: return@mapNotNull null
                    val id = item["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val pricing = item["pricing"] as? JsonObject ?: return@mapNotNull null
                    fun number(name: String) =
                        pricing[name]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                    val input = number("prompt") ?: return@mapNotNull null
                    val output = number("completion") ?: return@mapNotNull null
                    // -1 vuol dire «variabile» (i router): non è un prezzo.
                    if (input < 0 || output < 0) return@mapNotNull null
                    id to Price(input, output, number("input_cache_read"))
                }
                .toMap()
        }.getOrDefault(emptyMap())
    }
}
