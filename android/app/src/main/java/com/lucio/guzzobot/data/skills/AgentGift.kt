package com.lucio.guzzobot.data.skills

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Un agente da regalare: una competenza impacchettata in un link che sta in
 * un QR o in un messaggio di WhatsApp.
 *
 * Nel pacchetto ci sono soltanto nome, descrizione, categoria e istruzioni.
 * Niente chiavi, niente provider, niente conversazioni: chi lo riceve lo usa
 * con i modelli suoi e paga i token suoi. Il link porta tutto con sé, quindi
 * non serve nessun server, e GUZZOBOT non ne ha.
 *
 * Il formato è JSON compresso con Deflate e scritto in base64url, dietro uno
 * schema che il telefono di chi riceve apre direttamente con GUZZOBOT.
 */
object AgentGift {

    const val SCHEME = "guzzobot"
    const val HOST = "agent"
    private const val PREFIX = "$SCHEME://$HOST?d="

    /** Oltre questa lunghezza un QR diventa troppo fitto per la fotocamera. */
    const val MAX_QR_CHARS = 2000

    // Limiti al ricevuto: un link è testo di sconosciuti, va trattato così.
    const val MAX_NAME = 80
    const val MAX_DESCRIPTION = 300
    const val MAX_INSTRUCTIONS = 12_000
    private const val MAX_INFLATED = 64 * 1024

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val pattern = Regex("""$SCHEME://$HOST\?d=([A-Za-z0-9_-]{8,})""")

    @Serializable
    private data class Packet(
        @SerialName("v") val version: Int = 1,
        @SerialName("n") val name: String,
        @SerialName("d") val description: String = "",
        @SerialName("i") val instructions: String,
        @SerialName("c") val category: SkillCategory = SkillCategory.SCRITTURA,
    )

    /** Il link che contiene l'agente. */
    fun link(skill: Skill): String {
        val packet = Packet(
            name = skill.name.take(MAX_NAME),
            description = skill.description.take(MAX_DESCRIPTION),
            instructions = skill.instructions.take(MAX_INSTRUCTIONS),
            category = skill.category,
        )
        val raw = json.encodeToString(Packet.serializer(), packet).toByteArray(Charsets.UTF_8)
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(deflate(raw))
    }

    /** Il messaggio da mandare: due righe per chi lo riceve, poi il link. */
    fun message(skill: Skill): String = buildString {
        append("Ti regalo un agente per GUZZOBOT: «").append(skill.name).append("»")
        if (skill.description.isNotBlank()) append(" — ").append(skill.description)
        append("\n\nPer aggiungerlo tocca il link, oppure copia questo messaggio e in GUZZOBOT ")
        append("apri Competenze → Importa.\n\n")
        append(link(skill))
    }

    /** Vero se nel testo c'è un agente regalato. */
    fun contains(text: String?): Boolean = text != null && pattern.containsMatchIn(text)

    /**
     * L'agente contenuto nel testo (un link, o un messaggio che lo contiene),
     * con un id nuovo; null se non c'è o se è rovinato.
     */
    fun read(text: String?, newId: () -> String): Skill? {
        val payload = text?.let { pattern.find(it)?.groupValues?.get(1) } ?: return null
        val bytes = runCatching { Base64.getUrlDecoder().decode(payload) }.getOrNull() ?: return null
        val raw = inflate(bytes) ?: return null
        val packet = runCatching {
            json.decodeFromString(Packet.serializer(), raw.toString(Charsets.UTF_8))
        }.getOrNull() ?: return null
        val name = clean(packet.name).take(MAX_NAME)
        val instructions = packet.instructions.trim().take(MAX_INSTRUCTIONS)
        if (name.isBlank() || instructions.isBlank()) return null
        return Skill(
            id = newId(),
            name = name,
            description = clean(packet.description).take(MAX_DESCRIPTION),
            instructions = instructions,
            category = packet.category,
            builtIn = false,
            enabled = true,
        )
    }

    /** Una riga sola, senza caratteri di controllo. */
    private fun clean(text: String): String =
        text.replace(Regex("""[\p{Cntrl}]+"""), " ").replace(Regex(" {2,}"), " ").trim()

    private fun deflate(input: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(1024)
            while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    /** Con un tetto: un link minuscolo non deve potersi gonfiare in megabyte. */
    private fun inflate(input: ByteArray): ByteArray? {
        val inflater = Inflater(true)
        try {
            // Senza intestazione zlib vuole un byte fittizio in fondo.
            inflater.setInput(input + 0)
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(1024)
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                if (count == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                out.write(buffer, 0, count)
                if (out.size() > MAX_INFLATED) return null
            }
            return if (inflater.finished()) out.toByteArray() else null
        } catch (_: DataFormatException) {
            return null
        } finally {
            inflater.end()
        }
    }
}
