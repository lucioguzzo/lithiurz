package com.lucio.guzzobot.data.council

import com.lucio.guzzobot.data.model.Roles
import com.lucio.guzzobot.data.remote.ApiMessage
import com.lucio.guzzobot.data.remote.ChatApi
import com.lucio.guzzobot.data.remote.Content
import com.lucio.guzzobot.data.remote.ToolCall
import com.lucio.guzzobot.data.web.WebRunner
import com.lucio.guzzobot.data.web.WebTools
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** L'esito di un'affermazione controllata. */
enum class ClaimVerdict(val label: String) {
    CONFIRMED("confermata"),
    CONTRADICTED("smentita"),
    UNCERTAIN("non verificabile");

    companion object {
        fun of(raw: String?): ClaimVerdict = when (raw?.trim()?.lowercase()) {
            "confermata", "confirmed", "vera", "true" -> CONFIRMED
            "smentita", "contradicted", "falsa", "false" -> CONTRADICTED
            else -> UNCERTAIN
        }
    }
}

@Serializable
data class CheckedClaim(
    val claim: String,
    val verdict: ClaimVerdict,
    val note: String = "",
    val sources: List<String> = emptyList(),
)

/** Il risultato di «Non fidarti di me», salvato insieme al messaggio. */
@Serializable
data class Verification(
    val claims: List<CheckedClaim> = emptyList(),
    val summary: String = "",
    val model: String = "",
    val engine: String = "",
    val costUsd: Double? = null,
    val at: Long = 0,
) {
    val confirmed: Int get() = claims.count { it.verdict == ClaimVerdict.CONFIRMED }
    val contradicted: Int get() = claims.count { it.verdict == ClaimVerdict.CONTRADICTED }
    val uncertain: Int get() = claims.count { it.verdict == ClaimVerdict.UNCERTAIN }
}

/**
 * «Non fidarti di me»: la risposta di un modello passata al setaccio.
 *
 * Tre passi. Un modello — possibilmente diverso da quello che ha risposto —
 * estrae le affermazioni che si possono controllare (numeri, date, nomi,
 * fatti). Per ognuna si cerca sul web. Poi lo stesso modello confronta
 * ciascuna affermazione con quello che le fonti dicono davvero.
 *
 * Le fonti citate nel verdetto devono comparire fra i risultati trovati:
 * un modello che verifica non può inventarsi i link con cui verifica.
 */
class Verifier(private val chatApi: ChatApi, private val json: Json) {

    suspend fun verify(
        answer: String,
        question: String?,
        seat: Seat,
        web: WebRunner,
        onStep: (String) -> Unit,
    ): Verification {
        onStep("Cerco le affermazioni da controllare…")
        val claims = extract(answer, question, seat)
        if (claims.isEmpty()) {
            return Verification(
                summary = "Nella risposta non ci sono fatti controllabili sul web: " +
                    "opinioni, consigli o testo creativo non si verificano così.",
                model = seat.model,
                engine = web.engineLabel,
                at = System.currentTimeMillis(),
            )
        }
        val evidence = claims.mapIndexed { index, claim ->
            onStep("Cerco sul web (${index + 1}/${claims.size}): ${claim.first.take(60)}")
            val found = runCatching {
                web.execute(
                    ToolCall(
                        id = "verify_$index",
                        name = WebTools.SEARCH,
                        arguments = json.encodeToString(
                            JsonObject.serializer(),
                            buildJsonObject { put("query", claim.second) },
                        ),
                    ),
                )
            }.getOrElse { "Ricerca non riuscita: ${it.message}" }
            found.take(EVIDENCE_CHARS)
        }
        onStep("Confronto le affermazioni con le fonti…")
        val raw = ask(seat, JUDGE_SYSTEM, judgePrompt(claims.map { it.first }, evidence), 1_800)
        val checked = parseJudgement(raw, claims.map { it.first }, evidence)
        val summary = JsonBlock.extract(raw, json)?.get("summary")
            ?.let { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
        return Verification(
            claims = checked,
            summary = summary,
            model = seat.model,
            engine = web.engineLabel,
            at = System.currentTimeMillis(),
        )
    }

    private suspend fun extract(answer: String, question: String?, seat: Seat): List<Pair<String, String>> {
        val prompt = buildString {
            if (!question.isNullOrBlank()) append("Domanda dell'utente:\n").append(question.take(2_000)).append("\n\n")
            append("Risposta da controllare:\n").append(answer.take(8_000)).append("\n\n")
            append(
                "Elenca al massimo $MAX_CLAIMS affermazioni di fatto contenute nella risposta che si " +
                    "possono verificare con una ricerca sul web: numeri, date, nomi, eventi, " +
                    "caratteristiche tecniche, norme. Scegli le più importanti per l'utente e quelle " +
                    "più a rischio di errore. Ignora opinioni, consigli e ovvietà. " +
                    "Rispondi SOLO con JSON nella forma " +
                    "{\"claims\": [{\"claim\": \"affermazione in una frase\", \"query\": \"ricerca web breve\"}]}. " +
                    "Se non ce ne sono, {\"claims\": []}.",
            )
        }
        val raw = ask(seat, EXTRACT_SYSTEM, prompt, 700)
        val root = JsonBlock.extract(raw, json) ?: return emptyList()
        return (root["claims"] as? JsonArray).orEmpty().mapNotNull { item ->
            val entry = item as? JsonObject ?: return@mapNotNull null
            val claim = (entry["claim"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val query = (entry["query"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (claim.isEmpty()) null else claim to query.ifEmpty { claim.take(120) }
        }.take(MAX_CLAIMS)
    }

    internal fun parseJudgement(raw: String, claims: List<String>, evidence: List<String>): List<CheckedClaim> {
        val root = JsonBlock.extract(raw, json)
        val results = (root?.get("results") as? JsonArray).orEmpty()
        return claims.mapIndexed { index, claim ->
            val entry = results.firstOrNull { item ->
                ((item as? JsonObject)?.get("i") as? JsonPrimitive)?.intOrNull == index + 1
            } as? JsonObject ?: results.getOrNull(index) as? JsonObject
            val verdict = ClaimVerdict.of((entry?.get("verdict") as? JsonPrimitive)?.contentOrNull)
            val note = (entry?.get("note") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val found = evidence.getOrElse(index) { "" }
            val sources = (entry?.get("sources") as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
                .filter { it.startsWith("http") && found.contains(it.trimEnd('/', '.', ')')) }
                .distinct()
                .take(3)
            CheckedClaim(
                claim = claim,
                // Una conferma senza nessuna fonte vera dietro non è una conferma.
                verdict = if (verdict == ClaimVerdict.CONFIRMED && sources.isEmpty()) ClaimVerdict.UNCERTAIN else verdict,
                note = note.ifEmpty { if (entry == null) "Il verificatore non si è pronunciato." else "" },
                sources = sources,
            )
        }
    }

    private suspend fun ask(seat: Seat, system: String, prompt: String, maxTokens: Int): String =
        chatApi.complete(
            baseUrl = seat.baseUrl,
            apiKey = seat.apiKey,
            model = seat.model,
            messages = listOf(
                ApiMessage(role = Roles.SYSTEM, content = Content.text(system)),
                ApiMessage(role = Roles.USER, content = Content.text(prompt)),
            ),
            maxTokens = maxTokens,
        )

    private fun judgePrompt(claims: List<String>, evidence: List<String>) = buildString {
        claims.forEachIndexed { index, claim ->
            append("### Affermazione ").append(index + 1).append("\n").append(claim).append("\n")
            append("Risultati della ricerca:\n").append(evidence[index]).append("\n\n")
        }
        append(
            "Per ogni affermazione decidi, basandoti SOLO sui risultati qui sopra e non su quello " +
                "che sai: \"confermata\" se le fonti la sostengono, \"smentita\" se la contraddicono, " +
                "\"incerta\" se non bastano. Rispondi SOLO con JSON nella forma " +
                "{\"results\": [{\"i\": 1, \"verdict\": \"confermata|smentita|incerta\", " +
                "\"note\": \"una frase: cosa dicono le fonti, con il dato corretto se è smentita\", " +
                "\"sources\": [\"url presi dai risultati\"]}], \"summary\": \"una frase complessiva\"}. " +
                "Usa solo indirizzi che compaiono nei risultati. Scrivi in italiano.",
        )
    }

    companion object {
        const val MAX_CLAIMS = 5
        private const val EVIDENCE_CHARS = 2_400
        private const val EXTRACT_SYSTEM =
            "Sei un fact-checker. Estrai affermazioni verificabili in modo preciso e neutrale."
        private const val JUDGE_SYSTEM =
            "Sei un fact-checker scrupoloso. Giudichi solo in base alle fonti fornite, mai a memoria."
    }
}
