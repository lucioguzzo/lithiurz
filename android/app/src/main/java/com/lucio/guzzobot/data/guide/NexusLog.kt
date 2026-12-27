package com.lucio.guzzobot.data.guide

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Il registro degli ultimi passi di NEXUS: cosa ha sentito, cosa ha risposto
 * il modello, quale mossa ne è uscita e com'è andata. Resta sul telefono (anche
 * a app chiusa, le ultime [MAX_LINES] righe): serve a capire perché NEXUS si è
 * fermato, e si può copiare o condividere dalla sua scheda.
 *
 * Non contiene screenshot; il testo dello schermo compare solo nella risposta
 * del modello, troncata.
 */
object NexusLog {
    private const val MAX_LINES = 3000
    private const val MAX_RAW = 500

    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines

    private val clock = SimpleDateFormat("HH:mm:ss", Locale.ROOT)
    private val day = SimpleDateFormat("dd/MM", Locale.ROOT)
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor()

    @Volatile
    private var file: java.io.File? = null
    private var lastDay = ""

    /** Riprende il registro salvato sul telefono: sopravvive alla chiusura dell'app. */
    fun init(context: android.content.Context) {
        if (file != null) return
        val f = java.io.File(context.filesDir, "nexus/log.txt")
        file = f
        writer.execute {
            runCatching {
                if (f.exists()) {
                    val saved = f.readLines().takeLast(MAX_LINES)
                    _lines.value = (saved + _lines.value).takeLast(MAX_LINES)
                }
            }
        }
    }

    fun add(kind: String, text: String) {
        val clean = text.replace(Regex("""\s+"""), " ").trim().take(MAX_RAW)
        val now = Date()
        val today = day.format(now)
        val added = buildList {
            // Il giorno si scrive quando cambia: le ore da sole non bastano in un registro di giorni.
            if (today != lastDay) add("— $today —")
            add("${clock.format(now)} $kind: $clean")
        }
        lastDay = today
        _lines.value = (_lines.value + added).takeLast(MAX_LINES)
        val f = file ?: return
        writer.execute {
            runCatching {
                f.parentFile?.mkdirs()
                f.appendText(added.joinToString("\n", postfix = "\n"))
                // Ogni tanto si accorcia il file, perché non cresca senza fine.
                if (f.length() > MAX_FILE_BYTES) f.writeText(_lines.value.joinToString("\n", postfix = "\n"))
            }
        }
    }

    fun clear() {
        _lines.value = emptyList()
        lastDay = ""
        val f = file ?: return
        writer.execute { runCatching { f.delete() } }
    }

    fun text(): String = _lines.value.joinToString("\n")

    /** Il registro intero in un file da condividere (WhatsApp, mail, Drive…). */
    fun exportFile(context: android.content.Context): java.io.File {
        val dir = java.io.File(context.filesDir, "attachments").apply { mkdirs() }
        return java.io.File(dir, "nexus-registro.txt").apply { writeText(text()) }
    }

    private const val MAX_FILE_BYTES = 1_500_000L
}
