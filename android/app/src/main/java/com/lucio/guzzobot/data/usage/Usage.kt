package com.lucio.guzzobot.data.usage

import kotlinx.coroutines.currentCoroutineContext
import java.util.Locale
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Perché si è chiamato un modello: serve a dire all'utente dove vanno i soldi. */
enum class UsageKind(val label: String) {
    CHAT("Chat"),
    COUNCIL("Consiglio"),
    VERIFY("Verifica"),
    AGENT("Agente"),
    GUIDE("Guida schermo"),
    OTHER("Altro"),
}

/**
 * Quanto è costata una chiamata.
 *
 * [costUsd] è null quando il prezzo del modello non si conosce: meglio dirlo
 * che scrivere zero. [estimated] dice che i token li ha contati l'app, a
 * occhio, perché il provider non li ha mandati.
 */
data class Charge(
    val model: String,
    val vendor: String,
    val promptTokens: Long,
    val completionTokens: Long,
    val cachedTokens: Long = 0,
    val costUsd: Double?,
    val estimated: Boolean = false,
) {
    val tokens: Long get() = promptTokens + completionTokens

    operator fun plus(other: Charge): Charge = Charge(
        model = model,
        vendor = vendor,
        promptTokens = promptTokens + other.promptTokens,
        completionTokens = completionTokens + other.completionTokens,
        cachedTokens = cachedTokens + other.cachedTokens,
        costUsd = if (costUsd == null && other.costUsd == null) null else (costUsd ?: 0.0) + (other.costUsd ?: 0.0),
        estimated = estimated || other.estimated,
    )
}

/**
 * Il contesto di una chiamata, appeso alla coroutine che la fa.
 *
 * Così chi chiama l'API non deve passare la conversazione a ogni livello: il
 * client la ritrova da sé quando arriva il conto. [sink], se c'è, riceve ogni
 * addebito: serve al Consiglio e alla verifica per sommare il costo di
 * un'operazione fatta di più chiamate.
 */
class UsageTag(
    val conversationId: Long? = null,
    val kind: UsageKind = UsageKind.CHAT,
    val sink: ((Charge) -> Unit)? = null,
) : AbstractCoroutineContextElement(UsageTag) {
    companion object Key : CoroutineContext.Key<UsageTag>

    fun copy(sink: ((Charge) -> Unit)?): UsageTag = UsageTag(conversationId, kind, sink)
}

/** Chi registra gli addebiti: il registro dell'app, o niente nei test. */
fun interface UsageMeter {
    suspend fun record(baseUrl: String, model: String, usage: Usage, tag: UsageTag?): Charge
}

/** I token di una chiamata, già ricondotti a una forma sola. */
data class Usage(
    val promptTokens: Long,
    val completionTokens: Long,
    val cachedTokens: Long = 0,
    /** Il costo già calcolato dal provider (OpenRouter), quando lo manda. */
    val reportedCostUsd: Double? = null,
    val estimated: Boolean = false,
) {
    companion object {
        /** Quattro caratteri per token: la regola grossolana, buona per una stima. */
        fun estimate(promptChars: Int, completionChars: Int) = Usage(
            promptTokens = (promptChars / 4L).coerceAtLeast(1),
            completionTokens = completionChars / 4L,
            estimated = true,
        )
    }
}

suspend fun currentUsageTag(): UsageTag? = currentCoroutineContext()[UsageTag]

/**
 * Soldi scritti per chi li legge.
 *
 * I provider fatturano in dollari, quindi si scrive in dollari: convertire in
 * euro vorrebbe dire inventare un cambio. Le cifre piccole hanno più
 * decimali, perché «$0,00» per una risposta da tre decimi di centesimo
 * nasconderebbe proprio quello che il contatore deve mostrare.
 */
object Money {
    private val italian: Locale = Locale.ITALY

    fun format(usd: Double?): String = when {
        usd == null -> "prezzo n.d."
        usd == 0.0 -> "gratis"
        usd < 0.0001 -> "< $0,0001"
        usd < 0.01 -> "$" + String.format(italian, "%.4f", usd)
        usd < 1 -> "$" + String.format(italian, "%.3f", usd)
        else -> "$" + String.format(italian, "%.2f", usd)
    }

    /** I token in forma breve: 950, 12,3k, 1,2M. */
    fun tokens(count: Long): String = when {
        count < 1_000 -> count.toString()
        count < 1_000_000 -> String.format(italian, "%.1fk", count / 1_000.0).replace(",0k", "k")
        else -> String.format(italian, "%.1fM", count / 1_000_000.0).replace(",0M", "M")
    }
}
