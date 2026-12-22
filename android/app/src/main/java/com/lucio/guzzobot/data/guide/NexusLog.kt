package com.lucio.guzzobot.data.guide

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Il registro degli ultimi passi di NEXUS: cosa ha sentito, cosa ha risposto
 * il modello, quale mossa ne è uscita e com'è andata. Resta solo in memoria,
 * finché l'app è aperta: serve a capire perché NEXUS si è fermato, e si può
 * copiare dalla sua scheda per mandarlo a chi lo sta sistemando.
 *
 * Non contiene screenshot; il testo dello schermo compare solo nella risposta
 * del modello, troncata.
 */
object NexusLog {
    private const val MAX_LINES = 60
    private const val MAX_RAW = 500

    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines

    private val clock = SimpleDateFormat("HH:mm:ss", Locale.ROOT)

    fun add(kind: String, text: String) {
        val clean = text.replace(Regex("""\s+"""), " ").trim().take(MAX_RAW)
        val line = "${clock.format(Date())} $kind: $clean"
        _lines.value = (_lines.value + line).takeLast(MAX_LINES)
    }

    fun clear() {
        _lines.value = emptyList()
    }

    fun text(): String = _lines.value.joinToString("\n")
}
