package com.lucio.guzzobot.data.guide

import java.text.Normalizer

/** I comandi che NEXUS esegue subito, senza chiedere al modello: istantanei e gratis. */
enum class Quick { STOP, CLOSE, MUTE, HOME, BACK, SCROLL_DOWN, SCROLL_UP }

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
        listOf(
            "smetti di ascoltare", "non ascoltare", "basta ascoltare", "stop ascolto", "spegni il microfono",
            "spegni microfono", "microfono spento", "silenzio", "stop listening", "mute",
        ).forEach { put(it, Quick.MUTE) }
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

    /** «Sì», «vai», «fallo»: il sì a voce per la mossa che aspetta. */
    private val yes = setOf(
        "si", "sì", "vai", "fallo", "fai", "fai pure", "fai tu", "fallo tu", "procedi", "esegui", "conferma", "confermo",
        "ok", "okay", "certo", "va bene", "d accordo", "continua", "avanti", "prosegui", "si fallo", "si vai",
        "si procedi", "si grazie", "ok vai", "ok fallo", "yes", "go", "do it", "go ahead", "sure", "confirm",
    )

    /** «No», «lo faccio io»: la mossa in attesa si lascia all'utente. */
    private val no = setOf("no", "no grazie", "lascia", "lascia stare", "lo faccio io", "faccio io", "non farlo", "nope", "i ll do it")

    fun isYes(text: String): Boolean = normalize(text).let { it in yes || strip(it) in yes }

    fun isNo(text: String): Boolean = normalize(text).let { it in no || strip(it) in no }

    private fun normalize(text: String) = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("""\p{M}+"""), "")
        .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
        .trim()

    private fun strip(text: String): String {
        var t = text
        repeat(2) {
            fillers.filter { it != "ok" }.forEach { f ->
                if (t.startsWith("$f ")) t = t.removePrefix("$f ").trim()
                if (t.endsWith(" $f")) t = t.removeSuffix(" $f").trim()
            }
        }
        return t
    }

    fun match(text: String): Quick? {
        var t = normalize(text)
        // I comandi sono brevi; con «Nexus» e «per favore» intorno arrivano a sette parole.
        if (t.isEmpty() || t.split(' ').size > 7) return null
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

/**
 * «Nexus, …»: il nome con cui lo si chiama quando non sta lavorando. Il
 * riconoscimento vocale lo scrive in molti modi («Lexus», «Next us», «Nexo»),
 * e spesso preceduto da un saluto: «Ciao Nexus», «Ehi Nexus».
 */
object WakeWord {
    private val pattern = Regex(
        """^(?:(?:ciao|ehi|ehy|hey|ei|ok|okay|allora|senti)\s+)?""" +
            """(?:nexus|nexsus|nexuss|neksus|nexos?|nexis|nexxus|lexus|next\s?us|ne\s?xus|nex)\b""",
    )

    fun calls(text: String): Boolean {
        val t = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("""\p{M}+"""), "")
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()
        return pattern.containsMatchIn(t)
    }
}
