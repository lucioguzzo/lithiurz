package com.lucio.guzzobot

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.lucio.guzzobot.stress.TestApp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** L'app NEXUS a sé: si apre sulla scheda di NEXUS, con i provider, e la pagina di un provider si raggiunge. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34])
class NexusAppStartTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private fun text(id: Int) = ApplicationProvider.getApplicationContext<GuzzoBotApp>().getString(id)

    private fun await(value: String) = compose.waitUntil(timeoutMillis = 20_000) {
        compose.onAllNodesWithText(value, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun `si apre sulla scheda di NEXUS senza chat ne primo avvio`() {
        assertTrue(BuildConfig.NEXUS_ONLY)
        ActivityScenario.launch(MainActivity::class.java).use {
            await(text(R.string.nexus_access_title))
            compose.onNodeWithText(text(R.string.guide_model)).performScrollTo()
            assertTrue(compose.onAllNodesWithText(text(R.string.onboarding_start)).fetchSemanticsNodes().isEmpty())
            compose.onNodeWithText(text(R.string.add_provider)).performScrollTo().performClick()
            await(text(R.string.api_key))
        }
    }
}
