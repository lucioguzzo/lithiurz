package com.lucio.guzzobot

import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.lifecycle.lifecycleScope
import android.content.Intent
import androidx.compose.runtime.LaunchedEffect
import com.lucio.guzzobot.data.skills.AgentGift
import com.lucio.guzzobot.ui.settings.GiftReceivedDialog
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lucio.guzzobot.ui.GuzzoBotNavHost
import com.lucio.guzzobot.ui.chat.ChatViewModel
import com.lucio.guzzobot.ui.crash.CrashDialog
import com.lucio.guzzobot.ui.onboarding.OnboardingScreen
import com.lucio.guzzobot.ui.splash.SplashScreen
import com.lucio.guzzobot.ui.theme.GuzzoBotTheme
import com.lucio.guzzobot.data.model.ThemeMode

class MainActivity : ComponentActivity() {

    /** L'ascolto di «Nexus» riparte a ogni apertura: dopo un riavvio Android non lo lascia partire da solo. */
    override fun onResume() {
        super.onResume()
        val app = application as GuzzoBotApp
        if (!app.ready) return
        runCatching { com.lucio.guzzobot.service.guide.HandsKeeper.restore(this) }
        lifecycleScope.launch {
            val settings = app.container.settingsStore.settings.first()
            if (settings.nexusWake) com.lucio.guzzobot.service.guide.WakeWordService.start(this@MainActivity)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as GuzzoBotApp
        // Prima di tutto il resto, che è proprio ciò che potrebbe ricadere: se
        // l'ultima volta l'app è caduta, il motivo si vede subito, anche quando
        // cade a ogni apertura.
        val crash = runCatching { app.crashes.read() }.getOrNull()
        if (crash != null || !app.ready) {
            showCrash(app, crash)
            return
        }
        val container = app.container
        // Un agente regalato arriva da un link (QR, WhatsApp) o da un testo
        // condiviso: non finisce nella chat, si mostra per essere accettato.
        val incoming = sharedText(intent)
        val gift = incoming?.takeIf { AgentGift.contains(it) }
            ?: intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString
                ?.takeIf { AgentGift.contains(it) }
        val shared = incoming?.takeUnless { gift != null }
        val sharedFile = sharedStream(intent)
        // Dall'icona di NEXUS, quando manca qualcosa per accenderlo: si apre la sua scheda.
        val openNexus = intent?.getBooleanExtra(EXTRA_OPEN_NEXUS, false) == true
        com.lucio.guzzobot.service.guide.NexusEntry.publish(this)

        // L'app NEXUS a sé: solo la sua scheda e i provider, niente chat né primo avvio di GUZZOBOT.
        if (BuildConfig.NEXUS_ONLY) {
            setContent {
                val viewModel: ChatViewModel = viewModel(factory = ChatViewModel.factory(container))
                val settings by viewModel.settings.collectAsStateWithLifecycle()
                GuzzoBotTheme(mode = settings.themeMode) {
                    com.lucio.guzzobot.ui.NexusNavHost(viewModel = viewModel, incomingInvite = inviteText(intent))
                }
            }
            return
        }

        setContent {
            val viewModel: ChatViewModel = viewModel(factory = ChatViewModel.factory(container))
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val onboardingNeeded by viewModel.onboardingNeeded.collectAsStateWithLifecycle()
            // rememberSaveable: una rotazione non fa ricomparire lo splash.
            var splashVisible by rememberSaveable { mutableStateOf(true) }
            var openFree by rememberSaveable { mutableStateOf(false) }
            var giftRead by rememberSaveable { mutableStateOf(false) }
            val received by viewModel.gift.collectAsStateWithLifecycle()
            LaunchedEffect(gift) {
                if (gift != null && !giftRead) {
                    giftRead = true
                    viewModel.receiveGift(gift)
                }
            }
            GuzzoBotTheme(mode = settings.themeMode) {
                Box(modifier = Modifier.fillMaxSize()) {
                    GuzzoBotNavHost(
                        viewModel = viewModel,
                        sharedText = shared,
                        sharedFile = sharedFile,
                        openFree = openFree,
                        openGuide = openNexus,
                    )
                    // Solo quando le impostazioni sono state lette: finché è
                    // null non si sa, e indovinare farebbe lampeggiare il
                    // primo avvio a chi l'ha già fatto.
                    AnimatedVisibility(
                        visible = onboardingNeeded == true,
                        exit = fadeOut(tween(300)),
                    ) {
                        OnboardingScreen(
                            viewModel = viewModel,
                            onOpenFree = {
                                openFree = true
                                viewModel.completeOnboarding()
                            },
                        )
                    }
                    AnimatedVisibility(
                        visible = splashVisible,
                        exit = fadeOut(tween(420)),
                    ) {
                        SplashScreen(onFinished = { splashVisible = false })
                    }
                    val pending = received
                    if (pending != null && !splashVisible && onboardingNeeded == false) {
                        GiftReceivedDialog(
                            skill = pending,
                            onAccept = viewModel::acceptGift,
                            onDismiss = viewModel::dismissGift,
                        )
                    }
                }
            }
        }
    }

    /** Solo il rapporto, senza toccare impostazioni, database o modello. */
    private fun showCrash(app: GuzzoBotApp, report: String?) {
        setContent {
            GuzzoBotTheme(mode = ThemeMode.SYSTEM) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    CrashDialog(report = report.orEmpty(), onDone = {
                        app.crashes.clear()
                        // Se l'avvio non è riuscito non c'è un'app da mostrare:
                        // al prossimo tocco si riprova da capo.
                        if (app.ready) recreate() else finishAndRemoveTask()
                    })
                }
            }
        }
    }

    /** Un invito a NEXUS: il link aperto, o il messaggio condiviso con NEXUS. */
    private fun inviteText(intent: Intent?): String? =
        (intent?.dataString ?: sharedText(intent))?.takeIf { com.lucio.guzzobot.data.guide.NexusInvite.contains(it) }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Con NEXUS già aperto, un invito arriva qui: si riparte per mostrarlo.
        if (BuildConfig.NEXUS_ONLY && inviteText(intent) != null) {
            setIntent(intent)
            recreate()
        }
    }

    private fun sharedText(intent: Intent?): String? =
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }
        } else {
            null
        }

    /** Un file condiviso da un'altra app: immagine, documento o audio. */
    private fun sharedStream(intent: Intent?): Pair<Uri, String>? {
        if (intent?.action != Intent.ACTION_SEND) return null
        val type = intent.type ?: return null
        if (type == "text/plain") return null
        @Suppress("DEPRECATION")
        val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: return null
        return uri to type
    }

    companion object {
        /** Apre direttamente la scheda di NEXUS. */
        const val EXTRA_OPEN_NEXUS = "open_nexus"
    }
}
