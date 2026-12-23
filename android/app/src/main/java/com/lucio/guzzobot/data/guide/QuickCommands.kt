package com.lucio.guzzobot.data.guide

import java.text.Normalizer

/** I comandi che NEXUS esegue subito, senza chiedere al modello: istantanei e gratis. */
enum class Quick { STOP, CLOSE, MUTE, HOME, BACK, SCROLL_DOWN, SCROLL_UP, APPS, FASTER, SLOWER }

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
        listOf(
            "drawer", "app drawer", "apri drawer", "apri il drawer", "apri app drawer", "apri l app drawer",
            "apri il drawer delle app", "cassetto delle app", "apri il cassetto delle app", "tutte le app",
            "mostra tutte le app", "apri tutte le app", "elenco delle app", "apri l elenco delle app",
            "open app drawer", "all apps", "show all apps",
        ).forEach { put(it, Quick.APPS) }
        listOf(
            "scorri giu", "scorri in giu", "scorri verso il basso", "giu", "scendi", "vai giu", "scroll down", "scroll",
            "scorri", "scrolla", "scrolla giu", "scrolla in giu", "scrolla verso il basso", "scorri le app",
            "scrolla le app", "scorri la pagina", "scrolla la pagina", "scorri la lista", "scrolla la lista",
        ).forEach { put(it, Quick.SCROLL_DOWN) }
        listOf(
            "scorri su", "scorri in su", "scorri verso l alto", "sali", "vai su", "torna su", "scroll up",
            "scrolla su", "scrolla in su", "scrolla verso l alto",
        ).forEach { put(it, Quick.SCROLL_UP) }
        // Il ritmo, cambiato a voce mentre lavora: non ferma il compito.
        listOf(
            "piu veloce", "vai piu veloce", "fai piu veloce", "fai piu in fretta", "piu in fretta", "veloce", "vai veloce",
            "velocizza", "accelera", "sbrigati", "muoviti", "dai muoviti", "fai presto", "piu rapido", "vai piu rapido",
            "faster", "go faster", "hurry", "hurry up", "speed up",
        ).forEach { put(it, Quick.FASTER) }
        listOf(
            "piu lento", "vai piu lento", "piu piano", "vai piu piano", "vai piano", "piano", "rallenta", "rallenta un po",
            "con calma", "fai con calma", "vai con calma", "lento", "vai lento", "fammi vedere", "fammi vedere i passi",
            "slower", "slow down", "go slower",
        ).forEach { put(it, Quick.SLOWER) }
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

    /**
     * «Ho capito», «grazie», «perfetto»: a lavoro finito chiudono il discorso.
     * Non sono una richiesta, e mandarle al modello costa solo una risposta in più.
     */
    private val thanks = setOf(
        "grazie", "grazie mille", "ho capito", "capito", "ok", "okay", "ok grazie", "va bene", "va bene grazie",
        "perfetto", "perfetto grazie", "bene", "benissimo", "ottimo", "bravo", "bravissimo", "fantastico",
        "d accordo", "ricevuto", "ok ho capito", "si ho capito", "thanks", "thank you", "got it", "great", "perfect",
    )

    fun isThanks(text: String): Boolean = normalize(text).let { it in thanks || strip(it) in thanks }

    fun isYes(text: String): Boolean = normalize(text).let { it in yes || strip(it) in yes }

    fun isNo(text: String): Boolean = normalize(text).let { it in no || strip(it) in no }

    internal fun normalize(text: String) = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("""\p{M}+"""), "")
        .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
        .trim()

    private val openVerbs = listOf("apri", "aprimi", "avvia", "lancia", "open", "launch")
    private val articles = listOf(
        "l applicazione ", "l app ", "applicazione ", "app ", "il ", "lo ", "la ", "l ", "i ", "gli ", "le ", "the ",
    )

    /**
     * «Apri il telefono», «avvia WhatsApp»: se la frase è solo questo, restituisce
     * il nome dell'app («telefono», «whatsapp»), che NEXUS apre da solo, senza
     * modello e anche offline. «Apri WhatsApp e scrivi a…» è una richiesta: null.
     */
    fun openTarget(text: String): String? {
        val t = strip(normalize(text))
        val verb = openVerbs.firstOrNull { t.startsWith("$it ") } ?: return null
        var rest = t.removePrefix(verb).trim() + " "
        repeat(2) { articles.forEach { a -> if (rest.startsWith(a)) rest = rest.removePrefix(a) } }
        rest = rest.trim()
        val words = rest.split(' ')
        if (rest.isEmpty() || words.size > 3) return null
        if (words.any { it in setOf("e", "poi", "per", "con", "su", "in", "nella", "nel", "della", "del", "and", "then") }) return null
        return rest
    }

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

    fun calls(text: String): Boolean = pattern.containsMatchIn(normalize(text))

    /** «Nexus» da solo (o «Ehi Nexus»): lo si chiama, e la richiesta arriva subito dopo. */
    fun only(text: String): Boolean {
        val t = normalize(text)
        return pattern.find(t)?.let { it.range.last + 1 == t.length } == true
    }

    /** «Nexus, ho capito» → «ho capito»: il nome serve a chiamarlo, non è parte della richiesta. */
    fun strip(text: String): String {
        val words = text.trim().split(Regex("""\s+"""))
        // Si tolgono le prime parole finché formano ancora la chiamata («Ehi», «Nexus», «Next us»).
        for (n in minOf(3, words.size) downTo 1) {
            val head = words.take(n).joinToString(" ")
            if (only(head)) {
                val rest = words.drop(n).joinToString(" ").trimStart(',', '.', '!', ':', ';', ' ')
                return rest.ifBlank { text.trim() }
            }
        }
        return text.trim()
    }

    private fun normalize(text: String) = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("""\p{M}+"""), "")
        .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
        .trim()
}

/** Le app di sistema che ogni telefono chiama a modo suo: «Telefono» può chiamarsi «Chiamate» o «Contatti». */
enum class SystemApp { PHONE, MESSAGES, CAMERA, SETTINGS, CONTACTS, GALLERY, CALENDAR, BROWSER, EMAIL, CALCULATOR, MAPS, MUSIC }

object AppAliases {
    private val table: Map<String, SystemApp> = buildMap {
        listOf("telefono", "phone", "chiamate", "chiama", "dialer", "tastierino", "compositore", "telefonate")
            .forEach { put(it, SystemApp.PHONE) }
        listOf("messaggi", "sms", "messages", "messaggistica").forEach { put(it, SystemApp.MESSAGES) }
        listOf("fotocamera", "camera", "videocamera", "foto camera").forEach { put(it, SystemApp.CAMERA) }
        listOf("impostazioni", "settings", "impostazioni del telefono").forEach { put(it, SystemApp.SETTINGS) }
        listOf("contatti", "rubrica", "contacts").forEach { put(it, SystemApp.CONTACTS) }
        listOf("galleria", "gallery").forEach { put(it, SystemApp.GALLERY) }
        listOf("calendario", "agenda", "calendar").forEach { put(it, SystemApp.CALENDAR) }
        listOf("browser", "internet").forEach { put(it, SystemApp.BROWSER) }
        listOf("email", "e mail", "mail", "posta", "posta elettronica").forEach { put(it, SystemApp.EMAIL) }
        listOf("calcolatrice", "calculator").forEach { put(it, SystemApp.CALCULATOR) }
        listOf("mappe", "maps", "navigatore").forEach { put(it, SystemApp.MAPS) }
        listOf("musica", "music").forEach { put(it, SystemApp.MUSIC) }
    }

    fun of(name: String): SystemApp? = table[QuickCommands.normalize(name)]
}
