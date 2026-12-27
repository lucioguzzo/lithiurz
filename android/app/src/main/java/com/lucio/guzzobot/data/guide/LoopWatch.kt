package com.lucio.guzzobot.data.guide

/**
 * Si accorge quando NEXUS gira in tondo: la stessa sequenza di mosse rifatta
 * (tocca Salva, poi Apri… annulla… tocca Salva, poi Apri) o lo stesso pulsante
 * toccato tre volte. Scorrere, aspettare e tornare indietro più volte di fila
 * sono normali e non contano.
 */
class LoopWatch(private val size: Int = 12) {

    private val trail = ArrayList<String>()

    fun clear() = trail.clear()

    /** Aggiunge una mossa fatta; se con lei si ripete qualcosa, dice cosa (e ricomincia a contare). */
    fun add(action: GuideAction): String? {
        trail += signature(action)
        while (trail.size > size) trail.removeAt(0)
        val found = repeated()
        if (found != null) trail.clear()
        return found
    }

    private fun repeated(): String? {
        for (k in 3 downTo 2) {
            if (trail.size < 2 * k) continue
            val last = trail.takeLast(k)
            if (last.all { it.startsWith(PLAIN) }) continue
            val earlier = trail.dropLast(k)
            if (earlier.windowed(k).any { it == last }) return last.joinToString(", poi ")
        }
        val tap = trail.last()
        if (tap.startsWith("tap ") && trail.count { it == tap } >= 3) return "$tap (tre volte)"
        return null
    }

    companion object {
        private const val PLAIN = "~"

        fun signature(a: GuideAction): String = when (a.type) {
            ActType.SCROLL -> "$PLAIN scroll ${a.direction}"
            ActType.WAIT -> "$PLAIN wait"
            ActType.BACK -> "$PLAIN back"
            ActType.TAP, ActType.LONG_PRESS -> "tap «${a.label.trim().lowercase().ifBlank { "elemento ${a.element}" }}»"
            ActType.TYPE -> "type «${a.text.trim().lowercase().take(24)}»"
            ActType.OPEN_APP -> "open_app ${a.app.trim().lowercase()}"
            else -> a.type.name.lowercase()
        }
    }
}
