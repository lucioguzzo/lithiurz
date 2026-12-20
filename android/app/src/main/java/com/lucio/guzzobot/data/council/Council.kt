package com.lucio.guzzobot.data.council

import com.lucio.guzzobot.data.model.ModelCatalog
import com.lucio.guzzobot.data.model.ModelRef
import com.lucio.guzzobot.data.model.Provider
import com.lucio.guzzobot.data.remote.ApiMessage
import com.lucio.guzzobot.data.remote.ChatApi
import com.lucio.guzzobot.data.remote.Content
import com.lucio.guzzobot.data.model.Roles
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Chi siede al Consiglio, e chi giudica. Vuoto vuol dire «scegli tu». */
@Serializable
data class CouncilConfig(
    val members: List<ModelRef> = emptyList(),
    val judge: ModelRef? = null,
    /** Ogni consigliere legge le risposte degli altri prima del verdetto. */
    val crossReview: Boolean = true,
)

@Serializable
data class CouncilMember(
    /** A, B, C…: il giudice vede le lettere, non i nomi, per non fare il tifo. */
    val label: String,
    val providerId: String,
    val model: String,
    val answer: String = "",
    val review: String = "",
    val error: String? = null,
)

@Serializable
data class Position(val member: String, val position: String)

@Serializable
data class Dispute(val topic: String, val positions: List<Position> = emptyList())

@Serializable
data class Verdict(
    val agree: List<String> = emptyList(),
    val disagree: List<Dispute> = emptyList(),
    val unknown: List<String> = emptyList(),
    val summary: String = "",
    val answer: String = "",
)

/** Quello che resta di una seduta: va salvato col messaggio e mostrato. */
@Serializable
data class CouncilRecord(
    val members: List<CouncilMember>,
    val judge: String,
    val verdict: Verdict? = null,
    val crossReview: Boolean = true,
    val costUsd: Double? = null,
    val tokens: Long = 0,
    /** Il testo del giudice, quando non è riuscito a dare un verdetto in forma. */
    val raw: String? = null,
)

/** Un posto al tavolo, con tutto quello che serve per chiamare il modello. */
data class Seat(
    val label: String,
    val providerId: String,
    val providerName: String,
    val model: String,
    val baseUrl: String,
    val apiKey: String,
)

enum class CouncilPhase { ANSWERING, REVIEWING, JUDGING }

enum class MemberStatus { WRITING, ANSWERED, REVIEWING, REVIEWED, FAILED }

data class MemberState(
    val label: String,
    val model: String,
    val providerName: String,
    val status: MemberStatus,
    val preview: String = "",
)

data class CouncilProgress(
    val conversationId: Long,
    val phase: CouncilPhase,
    val members: List<MemberState>,
    val judge: String,
    val crossReview: Boolean,
)

/**
 * Il Consiglio: più modelli rispondono alla stessa domanda, si leggono a
 * vicenda, e un giudice dice dove sono d'accordo, dove no, e cosa nessuno
 * può sapere.
 *
 * Il valore non sta nella media delle risposte ma nei disaccordi: un punto
 * su cui tre modelli diversi concordano è più affidabile di uno detto da uno
 * solo, e uno su cui si dividono è esattamente quello da controllare.
 */
class CouncilEngine(private val chatApi: ChatApi, private val json: Json) {

    suspend fun run(
        conversationId: Long,
        question: String,
        history: List<ApiMessage>,
        systemPrompt: String,
        members: List<Seat>,
        judge: Seat,
        crossReview: Boolean,
        onProgress: (CouncilProgress) -> Unit,
    ): CouncilRecord {
        require(members.isNotEmpty()) { "Il Consiglio ha bisogno di almeno un consigliere" }
        val states = members.map {
            MemberState(it.label, it.model, it.providerName, MemberStatus.WRITING)
        }.toMutableList()
        var phase = CouncilPhase.ANSWERING
        val lock = Any()
        fun publish() = onProgress(
            CouncilProgress(conversationId, phase, synchronized(lock) { states.toList() }, judge.model, crossReview),
        )
        fun update(index: Int, change: (MemberState) -> MemberState) {
            synchronized(lock) { states[index] = change(states[index]) }
            publish()
        }
        publish()

        // 1. Ognuno risponde per conto suo, tutti insieme.
        val answers = coroutineScope {
            members.mapIndexed { index, seat ->
                async {
                    val result = runCatching {
                        ask(seat, answerPrompt(systemPrompt), history + user(question), MAX_ANSWER)
                    }
                    update(index) { state ->
                        result.fold(
                            onSuccess = { state.copy(status = MemberStatus.ANSWERED, preview = preview(it)) },
                            onFailure = { state.copy(status = MemberStatus.FAILED, preview = it.message.orEmpty()) },
                        )
                    }
                    result
                }
            }.awaitAll()
        }
        var council = members.mapIndexed { index, seat ->
            CouncilMember(
                label = seat.label,
                providerId = seat.providerId,
                model = seat.model,
                answer = answers[index].getOrNull().orEmpty(),
                error = answers[index].exceptionOrNull()?.message,
            )
        }
        val speaking = council.filter { it.error == null && it.answer.isNotBlank() }
        if (speaking.isEmpty()) {
            throw IllegalStateException(
                "Nessun consigliere ha risposto: " +
                    council.mapNotNull { it.error }.distinct().joinToString(" · ").take(300),
            )
        }

        // 2. Ognuno legge gli altri e corregge il tiro.
        if (crossReview && speaking.size > 1) {
            phase = CouncilPhase.REVIEWING
            council.forEachIndexed { index, member ->
                if (member.error == null) update(index) { it.copy(status = MemberStatus.REVIEWING) }
            }
            val reviews = coroutineScope {
                council.mapIndexed { index, member ->
                    async {
                        if (member.error != null || member.answer.isBlank()) return@async null
                        val others = speaking.filter { it.label != member.label }
                        val result = runCatching {
                            ask(
                                members[index],
                                REVIEW_SYSTEM,
                                listOf(user(reviewPrompt(question, member, others))),
                                MAX_REVIEW,
                            )
                        }
                        update(index) { state ->
                            state.copy(
                                status = MemberStatus.REVIEWED,
                                preview = result.getOrNull()?.let(::preview) ?: state.preview,
                            )
                        }
                        result.getOrNull()
                    }
                }.awaitAll()
            }
            council = council.mapIndexed { index, member -> member.copy(review = reviews[index].orEmpty()) }
        }

        // 3. Il giudice.
        phase = CouncilPhase.JUDGING
        publish()
        val raw = ask(
            judge,
            JUDGE_SYSTEM,
            listOf(user(judgePrompt(question, council.filter { it.error == null && it.answer.isNotBlank() }))),
            MAX_JUDGE,
        )
        val verdict = parseVerdict(raw)
        return CouncilRecord(
            members = council,
            judge = judge.model,
            verdict = verdict,
            crossReview = crossReview,
            raw = raw.takeIf { verdict == null },
        )
    }

    private suspend fun ask(seat: Seat, system: String, messages: List<ApiMessage>, maxTokens: Int): String {
        val text = chatApi.complete(
            baseUrl = seat.baseUrl,
            apiKey = seat.apiKey,
            model = seat.model,
            messages = listOf(ApiMessage(role = Roles.SYSTEM, content = Content.text(system))) + messages,
            maxTokens = maxTokens,
        )
        if (text.isBlank()) throw IllegalStateException("${seat.model} ha risposto vuoto")
        return text
    }

    internal fun parseVerdict(raw: String): Verdict? {
        val root = JsonBlock.extract(raw, json) ?: return null
        fun strings(name: String): List<String> = (root[name] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
            .filter { it.isNotEmpty() }
        val disputes = (root["disagree"] as? JsonArray).orEmpty().mapNotNull { item ->
            val entry = item as? JsonObject ?: return@mapNotNull null
            val topic = (entry["topic"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val positions = (entry["positions"] as? JsonArray).orEmpty().mapNotNull { position ->
                val value = position as? JsonObject ?: return@mapNotNull null
                val member = (value["member"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val text = (value["position"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (text.isEmpty()) null else Position(member, text)
            }
            if (topic.isEmpty() && positions.isEmpty()) null else Dispute(topic, positions)
        }
        val answer = (root["answer"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val summary = (root["summary"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (answer.isEmpty() && summary.isEmpty()) return null
        return Verdict(
            agree = strings("agree"),
            disagree = disputes,
            unknown = strings("unknown"),
            summary = summary,
            answer = answer.ifEmpty { summary },
        )
    }

    private fun user(text: String) = ApiMessage(role = Roles.USER, content = Content.text(text))

    private fun preview(text: String): String =
        text.replace(Regex("[#*_`>]"), "").replace(Regex("\\s+"), " ").trim().take(160)

    private fun answerPrompt(systemPrompt: String) = systemPrompt.trim() + "\n\n" +
        "Fai parte di un consiglio di assistenti AI: altri modelli rispondono alla stessa " +
        "domanda e un giudice confronterà le risposte. Rispondi in modo completo ma conciso " +
        "(al massimo 350 parole). Quando non sei sicuro di un fatto, di un numero o di una " +
        "data, dillo esplicitamente invece di indovinare."

    private fun reviewPrompt(question: String, own: CouncilMember, others: List<CouncilMember>) = buildString {
        append("Domanda dell'utente:\n").append(question.take(4_000)).append("\n\n")
        append("La tua risposta:\n").append(own.answer.take(6_000)).append("\n\n")
        append("Le risposte degli altri consiglieri:\n")
        others.forEach { append("[").append(it.label).append("] ").append(it.answer.take(6_000)).append("\n\n") }
        append(
            "Rileggi con occhio critico. In al massimo 150 parole scrivi: 1) gli errori o le " +
                "affermazioni dubbie che trovi nelle altre risposte o nella tua; 2) la tua posizione " +
                "finale, correggendoti se gli altri ti hanno convinto. Niente complimenti.",
        )
    }

    private fun judgePrompt(question: String, members: List<CouncilMember>) = buildString {
        append("Domanda dell'utente:\n").append(question.take(4_000)).append("\n\n")
        members.forEach { member ->
            append("=== Consigliere ").append(member.label).append(" ===\n")
            append(member.answer.take(7_000)).append("\n")
            if (member.review.isNotBlank()) {
                append("--- Dopo aver letto gli altri ---\n").append(member.review.take(2_000)).append("\n")
            }
            append("\n")
        }
        append(
            "Rispondi SOLO con un oggetto JSON, senza testo prima o dopo, con queste chiavi:\n" +
                "\"agree\": i punti su cui tutti i consiglieri concordano (al massimo 5, frasi brevi);\n" +
                "\"disagree\": i punti su cui si dividono, come elenco di oggetti " +
                "{\"topic\": \"...\", \"positions\": [{\"member\": \"A\", \"position\": \"...\"}]};\n" +
                "\"unknown\": quello che nessuno può sapere o le informazioni che mancano per " +
                "rispondere con precisione (al massimo 4);\n" +
                "\"summary\": la conclusione in una o due frasi;\n" +
                "\"answer\": la risposta finale migliore per l'utente, in markdown, che integra i " +
                "punti condivisi e segnala apertamente i disaccordi. Non dire chi è il modello.\n" +
                "Scrivi nella lingua della domanda. Se un consigliere ha sbagliato un fatto, " +
                "correggilo nella risposta finale.",
        )
    }

    companion object {
        const val MAX_MEMBERS = 4
        private const val MAX_ANSWER = 1_400
        private const val MAX_REVIEW = 500
        private const val MAX_JUDGE = 2_400

        private const val REVIEW_SYSTEM =
            "Sei un revisore severo e onesto. Il tuo compito è trovare errori, non fare la pace."

        private const val JUDGE_SYSTEM =
            "Sei il giudice imparziale di un consiglio di assistenti AI. Confronti le loro " +
                "risposte e restituisci un verdetto strutturato in JSON."

        val LABELS = listOf("A", "B", "C", "D")

        /**
         * I consiglieri da proporre quando l'utente non ha scelto: modelli di
         * provider diversi, perché modelli della stessa famiglia tendono a
         * sbagliare nello stesso modo. Con un provider solo si prendono due
         * modelli suoi diversi: meno indipendenti, ma meglio di niente.
         */
        fun suggest(
            providers: List<Provider>,
            ready: (Provider) -> Boolean,
            activeProviderId: String,
            activeModel: String,
        ): List<ModelRef> {
            val usable = providers.filter { !it.imageOnly && ready(it) }
            if (usable.isEmpty()) return emptyList()
            val ordered = usable.sortedByDescending { it.id == activeProviderId }
            val picks = mutableListOf<ModelRef>()
            ordered.forEach { provider ->
                if (picks.size >= 3) return@forEach
                val model = if (provider.id == activeProviderId) {
                    activeModel
                } else {
                    val curated = com.lucio.guzzobot.data.model.Providers.defaults
                        .firstOrNull { it.id == provider.id }?.models.orEmpty()
                    ModelCatalog.preferredChat(provider.models, curated)
                } ?: return@forEach
                picks += ModelRef(provider.id, model)
            }
            if (picks.size < 2) {
                val provider = ordered.first()
                ModelCatalog.chatModels(provider.models)
                    .filter { model -> picks.none { it.model == model } && !ModelCatalog.isPreview(model) }
                    .take(2 - picks.size + 1)
                    .forEach { picks += ModelRef(provider.id, it) }
            }
            return picks.distinct().take(3)
        }
    }
}
