package com.lucio.guzzobot

import androidx.test.core.app.ApplicationProvider
import com.lucio.guzzobot.data.agent.ToolHub
import com.lucio.guzzobot.data.mcp.McpClient
import com.lucio.guzzobot.data.model.Today
import com.lucio.guzzobot.data.prefs.SecretStore
import com.lucio.guzzobot.data.remote.ToolCall
import com.lucio.guzzobot.data.web.WebAccess
import com.lucio.guzzobot.data.web.WebTools
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class WebToolsTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val access = WebAccess(json)

    private fun hub(web: Boolean): ToolHub {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        return ToolHub(
            bundle = null,
            servers = emptyList(),
            mcpClient = McpClient(json),
            secrets = SecretStore(app.getSharedPreferences("prova", 0)),
            json = json,
            web = if (web) access.runner({ "" }, "it") else null,
        )
    }

    private fun names(hub: ToolHub) = hub.definitions(agent = false).orEmpty().map {
        it.jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content
    }

    @Test
    fun `col web acceso il modello riceve i due strumenti, anche senza altro`() {
        val hub = hub(web = true)
        assertTrue(hub.hasTools)
        assertEquals(listOf(WebTools.SEARCH, WebTools.FETCH), names(hub))
    }

    @Test
    fun `spento non c'è`() {
        val hub = hub(web = false)
        assertFalse(hub.hasTools)
        assertNull(hub.definitions(agent = false))
    }

    @Test
    fun `cercare e leggere non chiedono conferma`() {
        val hub = hub(web = true)
        assertFalse(hub.modifies(ToolCall("1", WebTools.SEARCH, "{}")))
        assertFalse(hub.modifies(ToolCall("2", WebTools.FETCH, "{}")))
    }

    @Test
    fun `nella chat si vede cosa sta cercando o leggendo`() {
        val hub = hub(web = true)
        assertEquals(
            "Cerco sul web: prezzo del bitcoin",
            hub.describe(ToolCall("1", WebTools.SEARCH, """{"query":"prezzo del bitcoin"}""")),
        )
        assertEquals(
            "Leggo www.ansa.it/notizia",
            hub.describe(ToolCall("2", WebTools.FETCH, """{"url":"https://www.ansa.it/notizia"}""")),
        )
    }

    @Test
    fun `senza chiavi cerca nel web intero con Firecrawl, senza registrazione`() {
        val runner = access.runner({ "" }, "it")
        assertEquals("Firecrawl", runner.engineLabel)
        assertTrue(runner.fullWeb)
        assertEquals(listOf("Firecrawl", "Wikipedia"), runner.labels)
    }

    @Test
    fun `le chiavi messe vengono prima, nell'ordine della lista`() {
        val keys = mapOf(WebAccess.BRAVE_SECRET to "b", WebAccess.TAVILY_SECRET to " tvly-x ")
        val runner = access.runner({ keys[it].orEmpty() }, "it")
        assertEquals(listOf("Tavily", "Brave Search", "Firecrawl", "Wikipedia"), runner.labels)
        val firecrawl = access.runner({ if (it == WebAccess.FIRECRAWL_SECRET) "fc-x" else "" }, "it")
        assertEquals(listOf("Firecrawl (con chiave)", "Firecrawl", "Wikipedia"), firecrawl.labels)
    }

    @Test
    fun `ogni motore con chiave ha dove prenderla`() {
        assertEquals(5, WebAccess.KEYED.size)
        assertEquals(WebAccess.KEYED.size, WebAccess.KEYED.map { it.secret }.toSet().size)
        WebAccess.KEYED.forEach { assertTrue(it.signupUrl, it.signupUrl.startsWith("https://")) }
    }

    @Test
    fun `il modello sa che giorno è`() {
        val zone = TimeZone.getTimeZone("Europe/Rome")
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply { timeZone = zone }.parse("2026-12-13 10:42")!!
        assertEquals(
            "Oggi è domenica 13 dicembre 2026, ore 10:42 (fuso Europe/Rome). " +
                "Considera questa la data attuale: quello che sai si ferma al tuo addestramento.",
            Today.line(date, zone),
        )
    }
}
