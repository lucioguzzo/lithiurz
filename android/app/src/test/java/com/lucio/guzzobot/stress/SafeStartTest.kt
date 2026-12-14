package com.lucio.guzzobot.stress

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.lucio.guzzobot.AppContainer
import com.lucio.guzzobot.GuzzoBotApp
import com.lucio.guzzobot.MainActivity
import com.lucio.guzzobot.R
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Un avvio che non riesce: niente Keystore, per esempio. */
class BrokenApp : GuzzoBotApp() {
    override fun createContainer(): AppContainer = throw IllegalStateException("Keystore illeggibile")
    override fun scheduleWork() = Unit
}

/**
 * Se GUZZOBOT cade all'avvio, chi lo apre deve vedere il motivo, non un'app
 * che si chiude a ogni tocco senza dire niente.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SafeStartTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<GuzzoBotApp>()

    private fun awaitText(text: String) = compose.waitUntil(timeoutMillis = 15_000) {
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    @Config(application = BrokenApp::class, sdk = [34])
    fun `un avvio fallito mostra il rapporto invece di chiudersi`() {
        assertFalse(app.ready)
        val saved = app.crashes.read()
        assertTrue(saved != null && "Keystore illeggibile" in saved)
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitText(app.getString(R.string.crash_title))
            awaitText("Keystore illeggibile")
        }
    }

    @Test
    @Config(application = TestApp::class, sdk = [34])
    fun `il rapporto di un crash si vede prima di tutto il resto`() {
        assertTrue(app.ready)
        app.crashes.save("GUZZOBOT 6.8 (39)\n\njava.lang.IllegalStateException: composizione rotta\n")
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitText("composizione rotta")
            compose.onNodeWithText(app.getString(R.string.crash_dismiss)).performClick()
            compose.waitForIdle()
            assertNull(app.crashes.read())
        }
    }
}
