package com.lucio.guzzobot.service.guide

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.lucio.guzzobot.GuzzoBotApp
import com.lucio.guzzobot.MainActivity
import com.lucio.guzzobot.R
import com.lucio.guzzobot.data.guide.GuideSeats
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * L'ingresso di NEXUS che non apre GUZZOBOT: lo usano l'icona sulla schermata
 * Home, il riquadro nella tendina e la scorciatoia dell'icona dell'app.
 *
 * È trasparente e dura un attimo: controlla che ci sia tutto, accende NEXUS e
 * si chiude. Se NEXUS è già acceso lo mette in ascolto (o lo spegne, dalla
 * tendina). Se manca qualcosa apre la scheda di NEXUS nell'app e dice cosa.
 */
class NexusLaunchActivity : ComponentActivity() {

    private val askScreen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            ScreenGuideService.start(this, result.resultCode, data)
            finishWhenRunning()
        } else {
            finish()
        }
    }

    /**
     * Arrivato dalla voce: «Ok Google, apri NEXUS» (l'icona NEXUS), il tasto o il
     * gesto dell'assistente, la parola «Nexus». Allora il microfono si apre subito.
     */
    private val byVoice: Boolean
        get() = intent.action == Intent.ACTION_MAIN || intent.action == Intent.ACTION_ASSIST ||
            intent.action == Intent.ACTION_VOICE_COMMAND || intent.getBooleanExtra(EXTRA_LISTEN, false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lastCreatedAt = android.os.SystemClock.uptimeMillis()
        getSystemService(android.app.NotificationManager::class.java)?.cancel(WakeWordService.WAKE_NOTIFICATION_ID)
        if (savedInstanceState != null) return
        val keyguard = getSystemService(android.app.KeyguardManager::class.java)
        // Dalla schermata di blocco (o a schermo spento) prima si sblocca: NEXUS deve
        // vedere e toccare le app, e sopra il blocco non può.
        if (byVoice && keyguard?.isKeyguardLocked == true) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
                setShowWhenLocked(true)
                setTurnScreenOn(true)
            }
            keyguard.requestDismissKeyguard(
                this,
                object : android.app.KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() = proceed()
                    override fun onDismissCancelled() = finish()
                    override fun onDismissError() = finish()
                },
            )
            return
        }
        proceed()
    }

    private fun proceed() {
        if (ScreenGuideService.isRunning.value) {
            when {
                intent.getBooleanExtra(EXTRA_TOGGLE, false) -> ScreenGuideService.stop(this)
                byVoice -> ScreenGuideService.listen(this)
                else -> ScreenGuideService.talk(this)
            }
            finish()
            return
        }
        lifecycleScope.launch { launchNexus() }
    }

    private suspend fun launchNexus() {
        val app = application as GuzzoBotApp
        if (!app.ready) return openApp(null)
        if (!Settings.canDrawOverlays(this)) return openApp(R.string.nexus_launch_need_overlay)
        val container = app.container
        val settings = container.settingsStore.settings.first()
        if (settings.nexusWake) WakeWordService.start(this)
        val secrets = container.secretStore
        val ready = { p: com.lucio.guzzobot.data.model.Provider -> secrets.hasKey(p.id) || !p.requiresKey }
        if (GuideSeats.pick(settings, ready) == null) return openApp(R.string.guide_no_model)
        // Il sistema collega le mani di NEXUS appena parte l'app: gli si dà un attimo.
        if (NexusHands.isEnabled(this)) {
            withTimeoutOrNull(HANDS_WAIT_MS) {
                while (!NexusHands.canShoot) delay(100)
            }
        }
        if (NexusHands.canShoot) {
            ScreenGuideService.startWithHands(this)
            finishWhenRunning()
        } else {
            // Senza Accessibilità (o prima di Android 11) serve il consenso a vedere lo schermo.
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            runCatching { askScreen.launch(manager.createScreenCaptureIntent()) }.onFailure { finish() }
        }
    }

    /**
     * Si resta aperti (invisibili) finché NEXUS non è partito: finché l'app è in
     * primo piano Android le lascia aprire il microfono.
     */
    private fun finishWhenRunning() {
        lifecycleScope.launch {
            withTimeoutOrNull(START_WAIT_MS) { ScreenGuideService.isRunning.first { it } }
            // Chiamato a voce: il microfono si apre mentre questa finestra è ancora in primo piano.
            if (byVoice && ScreenGuideService.isRunning.value) {
                delay(LISTEN_DELAY_MS)
                ScreenGuideService.listen(this@NexusLaunchActivity)
                delay(LISTEN_DELAY_MS)
            }
            finish()
            overridePendingTransitionCompat()
        }
    }

    private fun openApp(message: Int?) {
        message?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_NEXUS, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
        finish()
    }

    @Suppress("DEPRECATION")
    private fun overridePendingTransitionCompat() = overridePendingTransition(0, 0)

    companion object {
        /** Dalla tendina: se è acceso, lo spegne. */
        const val EXTRA_TOGGLE = "toggle"

        /** Chiamato a voce: appena acceso, NEXUS ascolta. */
        const val EXTRA_LISTEN = "listen"
        private const val LISTEN_DELAY_MS = 300L

        /** L'ultima volta che questa finestra si è aperta: chi la lancia da dietro sa se è servito. */
        @Volatile
        var lastCreatedAt = 0L
            private set
        const val ACTION_LAUNCH = "com.lucio.guzzobot.nexus.LAUNCH"
        private const val HANDS_WAIT_MS = 1500L
        private const val START_WAIT_MS = 3000L

        fun intent(context: Context, toggle: Boolean = false, listen: Boolean = false): Intent =
            Intent(context, NexusLaunchActivity::class.java)
                .setAction(ACTION_LAUNCH)
                .putExtra(EXTRA_TOGGLE, toggle)
                .putExtra(EXTRA_LISTEN, listen)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
