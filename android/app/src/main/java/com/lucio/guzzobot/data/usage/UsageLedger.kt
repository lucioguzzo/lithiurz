package com.lucio.guzzobot.data.usage

import com.lucio.guzzobot.data.local.ModelSpend
import com.lucio.guzzobot.data.local.UsageDao
import com.lucio.guzzobot.data.local.UsageEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.time.LocalDate
import java.time.ZoneId

/**
 * Il registro delle spese: ogni chiamata a un modello, col suo prezzo.
 *
 * È quello che alimenta il contatore sempre visibile e il budget. Non chiede
 * niente a nessun server: i token li manda il provider con la risposta, il
 * prezzo lo dice il [PriceBook].
 */
class UsageLedger(
    private val dao: UsageDao?,
    val prices: PriceBook,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val clock: () -> Long = System::currentTimeMillis,
) : UsageMeter {

    override suspend fun record(baseUrl: String, model: String, usage: Usage, tag: UsageTag?): Charge {
        val charge = prices.charge(baseUrl, model, usage)
        runCatching {
            dao?.insert(
                UsageEntity(
                    at = clock(),
                    vendor = charge.vendor,
                    model = model,
                    promptTokens = charge.promptTokens,
                    completionTokens = charge.completionTokens,
                    cachedTokens = charge.cachedTokens,
                    costUsd = charge.costUsd,
                    estimated = charge.estimated,
                    conversationId = tag?.conversationId,
                    kind = (tag?.kind ?: UsageKind.OTHER).name,
                ),
            )
        }
        tag?.sink?.invoke(charge)
        return charge
    }

    fun startOfToday(): Long = LocalDate.now(zone()).atStartOfDay(zone()).toInstant().toEpochMilli()

    fun startOfMonth(): Long =
        LocalDate.now(zone()).withDayOfMonth(1).atStartOfDay(zone()).toInstant().toEpochMilli()

    fun spentToday(): Flow<Double> = dao?.observeSpentSince(startOfToday()) ?: flowOf(0.0)

    fun spentThisMonth(): Flow<Double> = dao?.observeSpentSince(startOfMonth()) ?: flowOf(0.0)

    suspend fun monthTotal(): Double = dao?.spentSince(startOfMonth()) ?: 0.0

    fun conversation(id: Long): Flow<Double> = dao?.observeConversationSpend(id) ?: flowOf(0.0)

    fun byModelThisMonth(): Flow<List<ModelSpend>> = dao?.observeByModel(startOfMonth()) ?: flowOf(emptyList())

    fun recent(limit: Int = 12): Flow<List<UsageEntity>> = dao?.observeRecent(limit) ?: flowOf(emptyList())

    suspend fun clear() {
        dao?.clear()
    }
}
