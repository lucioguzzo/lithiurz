package com.lucio.guzzobot.data.guide

import java.text.Normalizer

/** I comandi che NEXUS esegue subito, senza chiedere al modello: istantanei e gratis. */
enum class Quick { STOP, CLOSE, HOME, BACK, SCROLL_DOWN, SCROLL_UP }

/**
 * Riconosce i comandi al volo solo quando sono tutta la frase: «torna
 * indietro» è un comando, «torna indietro e apri le impostazioni» è una
 * richiesta per il modello.
 */
object QuickCommands {
    private val table: Map<String, Quick> = buildMap {
        listOf("stop", "fermati", "ferma", "fermo", "basta", "annulla", "alt", "aspetta", "cancel", "wait")
            .forEach { put(it, Quick.STOP) }
        listOf("chiudi nexus", "esci da nexus", "spegni nexus", "close nexus", "quit nexus")
            .forEach { put(it, Quick.CLOSE) }
        listOf("home", "vai alla home", "torna alla home", "schermata home", "vai a home", "torna a home", "go home")
            .forEach { put(it, Quick.HOME) }
        listOf("indietro", "torna indietro", "vai indietro", "back", "go back")
            .forEach { put(it, Quick.BACK) }
        listOf("scorri giu", "scorri in giu", "scorri verso il basso", "giu", "scendi", "vai giu", "scroll down", "scroll")
            .forEach { put(it, Quick.SCROLL_DOWN) }
        listOf("scorri su", "scorri in su", "scorri verso l alto", "sali", "vai su", "torna su", "scroll up")
            .forEach { put(it, Quick.SCROLL_UP) }
    }

    private val fillers = listOf("nexus", "per favore", "perfavore", "grazie", "please", "ok", "dai")

    fun match(text: String): Quick? {
        var t = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("""\p{M}+"""), "")
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()
        if (t.isEmpty() || t.split(' ').size > 5) return null
        // «Nexus, torna indietro per favore» → «torna indietro». Si guarda prima
        // la frase intera: in «chiudi NEXUS» il nome fa parte del comando.
        table[t]?.let { return it }
        repeat(2) {
            fillers.forEach { f ->
                if (t.startsWith("$f ")) t = t.removePrefix("$f ").trim()
                if (t.endsWith(" $f")) t = t.removeSuffix(" $f").trim()
                table[t]?.let { return it }
            }
        }
        return null
    }
}
