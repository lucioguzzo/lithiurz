package com.lucio.guzzobot

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.lucio.guzzobot.data.prefs.SecretStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Un Keystore che non funziona non deve impedire di aprire l'app: su un
 * telefono vero falliva con «Memory allocation failed» a ogni avvio.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class SecretStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val fallback get() = context.getSharedPreferences(SecretStore.FALLBACK, Context.MODE_PRIVATE)
    private val noPause: (Long) -> Unit = {}

    private fun broken(): (Context) -> SharedPreferences =
        { throw IllegalStateException("Memory allocation failed (internal Keystore code: -41)") }

    @Test
    fun `senza Keystore l'app parte e le chiavi si salvano`() {
        val store = SecretStore(SecretStore.open(context, broken(), noPause))
        store.setApiKey("openrouter", "sk-or-v1-abc")
        assertEquals("sk-or-v1-abc", store.apiKey("openrouter"))
        assertEquals("sk-or-v1-abc", fallback.getString("api_key_openrouter", null))
    }

    @Test
    fun `un errore di passaggio si supera riprovando`() {
        val secure = context.getSharedPreferences("finto_cifrato", Context.MODE_PRIVATE)
        var calls = 0
        val flaky: (Context) -> SharedPreferences = {
            calls++
            if (calls < 3) throw IllegalStateException("Memory allocation failed") else secure
        }
        assertSame(secure, SecretStore.open(context, flaky, noPause))
        assertEquals(3, calls)
    }

    @Test
    fun `quando il Keystore torna le chiavi passano nel file cifrato`() {
        SecretStore(SecretStore.open(context, broken(), noPause)).setApiKey("gemini", "AIzaChiave")
        val secure = context.getSharedPreferences("finto_cifrato_2", Context.MODE_PRIVATE)
        val store = SecretStore(SecretStore.open(context, { secure }, noPause))
        assertEquals("AIzaChiave", store.apiKey("gemini"))
        assertEquals("AIzaChiave", secure.getString("api_key_gemini", null))
        assertTrue(fallback.all.isEmpty())
    }
}
