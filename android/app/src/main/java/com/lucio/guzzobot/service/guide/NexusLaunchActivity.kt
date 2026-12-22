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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        if (ScreenGuideService.isRunning.value) {
            if (intent.getBooleanExtra(EXTRA_TOGGLE, false)) {
                ScreenGuideService.stop(this)
            } else {
                ScreenGuideService.talk(this)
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
        const val ACTION_LAUNCH = "com.lucio.guzzobot.nexus.LAUNCH"
        private const val HANDS_WAIT_MS = 1500L
        private const val START_WAIT_MS = 3000L

        fun intent(context: Context, toggle: Boolean = false): Intent =
            Intent(context, NexusLaunchActivity::class.java)
                .setAction(ACTION_LAUNCH)
                .putExtra(EXTRA_TOGGLE, toggle)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
