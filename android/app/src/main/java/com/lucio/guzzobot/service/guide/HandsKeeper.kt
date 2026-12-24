package com.lucio.guzzobot.service.guide

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import com.lucio.guzzobot.BuildConfig
import com.lucio.guzzobot.data.guide.NexusLog

/**
 * Tiene accese le mani di NEXUS (il servizio di Accessibilità).
 *
 * Android lo spegne da sé in due casi: quando l'app viene chiusa con la forza
 * (il «chiudi tutto», il risparmio energetico aggressivo di alcuni telefoni,
 * «Arresto forzato») e, su alcune versioni modificate come MyOS di Nubia,
 * quando l'app si aggiorna. Con il permesso WRITE_SECURE_SETTINGS, che si dà
 * una volta con Shizuku (o da PC) e resta anche dopo gli aggiornamenti,
 * GUZZOBOT lo riaccende da solo appena riparte.
 *
 * Annota anche quando lo trova spento e perché, nel registro di NEXUS.
 */
object HandsKeeper {

    private const val PREFS = "nexus_hands"
    private const val SEEN_VERSION = "seen_version"
    private const val SEEN_AT = "seen_at"

    /** GUZZOBOT può riaccendere da sé il servizio. */
    fun canRestore(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** Il servizio è acceso: lo si ricorda, per capire poi perché si è spento. */
    fun seen(context: Context) {
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt(SEEN_VERSION, BuildConfig.VERSION_CODE)
                .putLong(SEEN_AT, System.currentTimeMillis())
                .apply()
        }
    }

    /**
     * Se il servizio era acceso e ora non lo è più, lo riaccende (potendo) e
     * annota il probabile motivo. Restituisce se adesso è acceso.
     */
    fun restore(context: Context): Boolean {
        if (NexusHands.isEnabled(context)) {
            seen(context)
            return true
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val seenVersion = prefs.getInt(SEEN_VERSION, 0)
        // Mai stato acceso: lo deve attivare l'utente, non è stato perso.
        if (seenVersion == 0) return false
        val cause = if (seenVersion != BuildConfig.VERSION_CODE) {
            "spenta dopo l'aggiornamento dell'app"
        } else {
            "spenta mentre l'app era chiusa (chiusura forzata o risparmio energetico)"
        }
        if (!canRestore(context)) {
            NexusLog.add("accessibilità", "$cause: va riattivata a mano")
            return false
        }
        val ok = runCatching {
            val resolver = context.contentResolver
            val me = ComponentName(context, NexusHands::class.java).flattenToString()
            val current = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?.split(':')?.filter { it.isNotBlank() }.orEmpty()
            Settings.Secure.putString(
                resolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                (current + me).distinct().joinToString(":"),
            )
            Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        }.isSuccess && NexusHands.isEnabled(context)
        NexusLog.add("accessibilità", if (ok) "$cause: riaccesa da sola" else "$cause: non sono riuscito a riaccenderla")
        if (ok) seen(context)
        return ok
    }

    /** Dopo un aggiornamento l'app riparte qui, prima ancora di essere aperta. */
    class Updated : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) restore(context)
        }
    }
}
