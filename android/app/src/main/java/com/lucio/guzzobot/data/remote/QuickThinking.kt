package com.lucio.guzzobot.data.remote

import com.lucio.guzzobot.data.usage.PriceBook
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Un modo di chiedere a un modello di pensare poco o niente, nella lingua del
 * suo provider. [label] va nel registro di NEXUS.
 */
data class ThinkingKnob(
    val label: String,
    val thinking: JsonObject? = null,
    val reasoning: JsonObject? = null,
    val effort: String? = null,
) {
    val isNone: Boolean get() = thinking == null && reasoning == null && effort == null
}

/**
 * Il ragionamento ridotto per NEXUS: per toccare un pulsante non serve che il
 * modello pensi per dieci secondi.
 *
 * Ogni provider lo chiede a modo suo (dalle loro documentazioni, lette a
 * dicembre 2026):
 * - DeepSeek e Z.ai: "thinking": {"type": "disabled"};
 * - OpenRouter: "reasoning": {"enabled": false}, che traduce per ogni modello;
 * - Google: "reasoning_effort" ("none" solo sui 2.5; dal 3 in poi il pensiero
 *   non si spegne, "minimal" o "low" lo riducono);
 * - OpenAI, xAI, Groq: "reasoning_effort", che i modelli senza ragionamento rifiutano.
 *
 * Si prova il primo modo; se il provider lo rifiuta (errore 400 o 422) si
 * passa al seguente, fino a niente. Quello che ha funzionato si ricorda per
 * modello, così l'errore si paga una volta sola.
 */
object QuickThinking {

    private val NONE = ThinkingKnob("normale")
    private val learned = ConcurrentHashMap<String, Int>()

    private fun disabled() = buildJsonObject { put("type", JsonPrimitive("disabled")) }
    private fun effort(value: String) = ThinkingKnob("ridotto ($value)", effort = value)

    /** I modi da provare, in ordine; l'ultimo è sempre «niente». */
    fun knobs(baseUrl: String, model: String): List<ThinkingKnob> {
        val name = model.lowercase()
        val list = when (PriceBook.vendorOf(baseUrl)) {
            "deepseek", "zai", "moonshot" -> listOf(ThinkingKnob("spento", thinking = disabled()))
            "openrouter" -> listOf(
                ThinkingKnob("spento", reasoning = buildJsonObject { put("enabled", JsonPrimitive(false)) }),
                ThinkingKnob("ridotto (low)", reasoning = buildJsonObject { put("effort", JsonPrimitive("low")) }),
            )
            "google" -> if (name.contains("2.5")) listOf(effort("none"), effort("low")) else listOf(effort("minimal"), effort("low"))
            "openai", "xai" -> listOf(effort("none"), effort("minimal"), effort("low"))
            "groq" -> listOf(effort("none"), effort("low"))
            else -> emptyList()
        }
        return list + NONE
    }

    /** Da dove partire per questo modello: dal modo che ha già funzionato. */
    fun start(baseUrl: String, model: String): Int = learned[key(baseUrl, model)] ?: 0

    fun remember(baseUrl: String, model: String, index: Int) {
        learned[key(baseUrl, model)] = index
    }

    /** Un errore che vuol dire «questo parametro non lo conosco», non «la richiesta è sbagliata». */
    fun rejected(code: Int): Boolean = code == 400 || code == 422

    private fun key(baseUrl: String, model: String) = "${baseUrl.trim().lowercase()}|$model"

    /** Per i test. */
    internal fun forget() = learned.clear()
}
