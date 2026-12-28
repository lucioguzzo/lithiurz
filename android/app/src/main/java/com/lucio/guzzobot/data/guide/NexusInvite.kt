package com.lucio.guzzobot.data.guide

import java.util.Base64
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * L'invito a NEXUS: un link che porta una chiave OpenRouter e il nome di chi
 * la regala. Chi lo riceve installa NEXUS, apre il link (o incolla il
 * messaggio) e NEXUS è pronto, sulle spese di chi ha invitato.
 *
 * Il link non è un segreto ben custodito: chi lo ha può leggere la chiave.
 * Per questo si regala una chiave a parte, con un limite di credito su
 * OpenRouter, che si alza per ricaricare e si revoca se finisce in giro.
 */
object NexusInvite {

    const val SCHEME = "nexusapp"
    const val HOST = "invite"
    private const val PREFIX = "$SCHEME://$HOST?d="
    const val MAX_FROM = 40
    private const val MAX_KEY = 200

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val pattern = Regex("""$SCHEME://$HOST\?d=([A-Za-z0-9_-]{16,600})""")

    /** Le chiavi di OpenRouter: «sk-or-», poi lettere, cifre e trattini. */
    private val openRouterKey = Regex("""sk-or-[A-Za-z0-9_-]{20,190}""")

    @Serializable
    private data class Packet(
        @SerialName("v") val version: Int = 1,
        @SerialName("k") val key: String,
        @SerialName("f") val from: String = "",
    )

    /** Quello che porta un invito. */
    data class Invite(val key: String, val from: String)

    fun isOpenRouterKey(key: String): Boolean = openRouterKey.matchEntire(key.trim()) != null

    /** Il link; null se la chiave non è una chiave OpenRouter. */
    fun link(key: String, from: String): String? {
        val clean = key.trim()
        if (!isOpenRouterKey(clean)) return null
        val packet = Packet(key = clean, from = tidy(from))
        val raw = json.encodeToString(Packet.serializer(), packet).toByteArray(Charsets.UTF_8)
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
    }

    /** Il messaggio per l'amico: cosa fare, in tre righe, poi il link. */
    fun message(key: String, from: String): String? {
        val link = link(key, from) ?: return null
        val who = tidy(from).ifBlank { "un amico" }
        return buildString {
            append("Ti invito a provare NEXUS, l'assistente che usa il telefono al posto tuo. ")
            append("Le domande le pago io ($who): non devi configurare niente.\n\n")
            append("1. Installa NEXUS dal file che ti mando.\n")
            append("2. Copia questo messaggio, apri NEXUS e tocca «Ho un invito» (oppure tocca il link).\n\n")
            append(link)
        }
    }

    fun contains(text: String?): Boolean = text != null && pattern.containsMatchIn(text)

    /** L'invito nel testo (il link o un messaggio che lo contiene); null se non c'è o non è valido. */
    fun read(text: String?): Invite? {
        val payload = text?.let { pattern.find(it)?.groupValues?.get(1) } ?: return null
        val raw = runCatching { Base64.getUrlDecoder().decode(payload) }.getOrNull() ?: return null
        val packet = runCatching { json.decodeFromString(Packet.serializer(), raw.toString(Charsets.UTF_8)) }
            .getOrNull() ?: return null
        val key = packet.key.trim().take(MAX_KEY)
        if (!isOpenRouterKey(key)) return null
        return Invite(key, tidy(packet.from))
    }

    /** Un nome da mostrare: una riga, senza caratteri di controllo, corto. */
    private fun tidy(text: String) = text.replace(Regex("""[\p{Cntrl}\s]+"""), " ").trim().take(MAX_FROM)
}
