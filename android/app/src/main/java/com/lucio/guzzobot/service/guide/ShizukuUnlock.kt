package com.lucio.guzzobot.service.guide

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/**
 * Lo sblocco dell'accessibilità senza PC, per i telefoni che non mostrano
 * «Consenti impostazioni con limitazioni» (alcune versioni modificate di
 * Android, come MyOS di Nubia).
 *
 * Shizuku (dal Play Store) si avvia col Debug wireless e presta alle app che
 * l'utente autorizza gli stessi poteri del comando adb dal PC. GUZZOBOT lo usa
 * una volta sola, su richiesta esplicita, per dare a sé stesso i due comandi
 * ufficiali che si darebbero dal computer: togliere il blocco e attivare
 * NEXUS in Accessibilità.
 */
object ShizukuUnlock {

    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    const val REQUEST_CODE = 4712

    enum class State { MISSING, STOPPED, NEEDS_PERMISSION, READY }

    fun state(context: Context): State {
        val installed = runCatching {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
        }.isSuccess
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        return when {
            running && !Shizuku.isPreV11() && granted() -> State.READY
            running -> State.NEEDS_PERMISSION
            installed -> State.STOPPED
            else -> State.MISSING
        }
    }

    private fun granted(): Boolean =
        runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)

    fun requestPermission() {
        runCatching { Shizuku.requestPermission(REQUEST_CODE) }
    }

    /**
     * Toglie il blocco delle impostazioni con limitazioni e accende NEXUS in
     * Accessibilità, senza togliere gli altri servizi già attivi.
     */
    suspend fun unlock(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val pkg = context.packageName
            // Su Android 12 e precedenti questo blocco non esiste: l'errore non conta.
            runCatching { run("cmd appops set $pkg ACCESS_RESTRICTED_SETTINGS allow") }
            val me = "$pkg/${NexusHands::class.java.name}"
            val current = run("settings get secure enabled_accessibility_services").trim()
                .takeUnless { it.isEmpty() || it == "null" }
            val services = current?.split(':')?.filter { it.isNotBlank() }.orEmpty()
            if (services.none { it.equals(me, ignoreCase = true) }) {
                val list = (services + me).joinToString(":")
                run("settings put secure enabled_accessibility_services " + quote(list))
            }
            run("settings put secure accessibility_enabled 1")
            // Il permesso di riaccenderlo da sé, se Android lo spegne (resta dopo gli aggiornamenti).
            runCatching { run("pm grant $pkg android.permission.WRITE_SECURE_SETTINGS") }
            Unit
        }
    }

    private fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"

    /**
     * Un comando di shell con i poteri di Shizuku. Il metodo è privato nella
     * libreria (per spingere verso i servizi dedicati): per due comandi una
     * tantum basta chiamarlo così.
     */
    private fun run(command: String): String {
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java,
        ).apply { isAccessible = true }
        val process = method.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
        val out = process.inputStream.bufferedReader().readText()
        val err = process.errorStream.bufferedReader().readText()
        val code = process.waitFor()
        if (code != 0) error(err.ifBlank { out }.trim().ifBlank { "exit $code" })
        return out
    }
}
