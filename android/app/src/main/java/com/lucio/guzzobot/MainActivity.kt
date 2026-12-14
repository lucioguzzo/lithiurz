package com.lucio.guzzobot

import android.content.Intent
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
        val shared = sharedText(intent)
        val sharedFile = sharedStream(intent)

        setContent {
            val viewModel: ChatViewModel = viewModel(factory = ChatViewModel.factory(container))
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val onboardingNeeded by viewModel.onboardingNeeded.collectAsStateWithLifecycle()
            // rememberSaveable: una rotazione non fa ricomparire lo splash.
            var splashVisible by rememberSaveable { mutableStateOf(true) }
            var openFree by rememberSaveable { mutableStateOf(false) }
            GuzzoBotTheme(mode = settings.themeMode) {
                Box(modifier = Modifier.fillMaxSize()) {
                    GuzzoBotNavHost(
                        viewModel = viewModel,
                        sharedText = shared,
                        sharedFile = sharedFile,
                        openFree = openFree,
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
}
