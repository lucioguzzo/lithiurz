package com.lucio.guzzobot.data.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Che giorno è. Un modello non lo sa: crede di vivere nel giorno in cui
 * l'hanno addestrato, e senza questa riga cerca «le ultime notizie» di un
 * anno fa, o calcola età e scadenze sbagliate.
 */
object Today {

    fun line(
        now: Date = Date(),
        zone: TimeZone = TimeZone.getDefault(),
        locale: Locale = Locale.ITALIAN,
    ): String {
        val format = SimpleDateFormat("EEEE d MMMM yyyy, 'ore' HH:mm", locale).apply { timeZone = zone }
        return "Oggi è ${format.format(now)} (fuso ${zone.id}). " +
            "Considera questa la data attuale: quello che sai si ferma al tuo addestramento."
    }
}
