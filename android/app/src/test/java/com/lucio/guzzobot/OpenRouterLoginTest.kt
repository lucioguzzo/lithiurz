package com.lucio.guzzobot

import com.lucio.guzzobot.data.auth.LoopbackCallback
import com.lucio.guzzobot.data.auth.OpenRouterLogin
import com.lucio.guzzobot.data.model.FreeChats
import com.lucio.guzzobot.data.model.Providers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.Proxy
import java.net.URLDecoder

class OpenRouterLoginTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `la pagina di accesso porta ritorno, impronta e stato`() {
        val url = OpenRouterLogin(json).authorizeUrl("http://localhost:4567/callback", "impronta", "stato1")
        assertTrue(url, url.startsWith("https://openrouter.ai/auth?"))
        val params = url.substringAfter('?').split('&').associate {
            it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }
        assertEquals("http://localhost:4567/callback", params["callback_url"])
        assertEquals("impronta", params["code_challenge"])
        assertEquals("S256", params["code_challenge_method"])
        assertEquals("stato1", params["state"])
        assertEquals("GUZZOBOT", params["key_label"])
    }

    @Test
    fun `il codice si scambia con la chiave`() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            server.enqueue(MockResponse().setBody("""{"key":"sk-or-v1-abc","user_id":"u"}"""))
            val key = OpenRouterLogin(json, server.url("/").toString()).exchange("codice", "segreto")
            assertEquals("sk-or-v1-abc", key)
            val request = server.takeRequest()
            assertEquals("/api/v1/auth/keys", request.path)
            val body = json.parseToJsonElement(request.body.readUtf8()).jsonObject
            assertEquals("codice", body["code"]!!.jsonPrimitive.content)
            assertEquals("segreto", body["code_verifier"]!!.jsonPrimitive.content)
            assertEquals("S256", body["code_challenge_method"]!!.jsonPrimitive.content)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `un codice scaduto dice di riprovare`() {
        val server = MockWebServer().apply { start() }
        try {
            server.enqueue(MockResponse().setResponseCode(403).setBody("{}"))
            runBlocking { OpenRouterLogin(json, server.url("/").toString()).exchange("x", "y") }
            fail()
        } catch (error: java.io.IOException) {
            assertTrue(error.message!!, error.message!!.contains("Riprova"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `il ritorno arriva sul telefono e il browser vede la pagina`() = runBlocking {
        val callback = LoopbackCallback.open()
        assertTrue(callback.url, callback.url.startsWith("http://localhost:${callback.port}/callback"))
        val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build()
        val page = LoopbackCallback.page("Quasi fatto", "Torna", "Torna a GUZZOBOT")
        val waiting = async(Dispatchers.IO) { callback.await(10_000, page) }
        val base = "http://127.0.0.1:${callback.port}"
        val (missing, body) = withContext(Dispatchers.IO) {
            // Prima la favicon, come fanno i browser: non deve chiudere l'attesa.
            val favicon = client.newCall(Request.Builder().url("$base/favicon.ico").build()).execute()
                .use { it.code }
            val text = client.newCall(Request.Builder().url("$base/callback?code=abc%2B1&state=s1").build())
                .execute().use { it.body!!.string() }
            favicon to text
        }
        assertEquals(404, missing)
        assertTrue(body, body.contains("Quasi fatto"))
        assertTrue(body.contains(LoopbackCallback.BACK))
        assertEquals(mapOf("code" to "abc+1", "state" to "s1"), waiting.await())
    }

    @Test
    fun `chi non torna in tempo non lascia la porta aperta`() = runBlocking {
        val callback = LoopbackCallback.open()
        val port = callback.port
        try {
            callback.await(200, "")
            fail()
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
        }
        // Chiusa: un'altra connessione fallisce.
        val refused = runCatching { java.net.Socket("127.0.0.1", port).close() }.isFailure
        assertTrue(refused)
    }

    @Test
    fun `il testo nella pagina di ritorno non può diventare codice`() {
        val page = LoopbackCallback.page("<script>x</script>", "a & b", "ok")
        assertFalse(page.contains("<script>x</script>"))
        assertTrue(page.contains("&lt;script&gt;"))
        assertTrue(page.contains("a &amp; b"))
    }

    @Test
    fun `il router gratuito di OpenRouter conta come gratuito, ma in testa c'è il modello a consumo`() {
        val openRouter = Providers.defaults.first { it.id == "openrouter" }
        assertEquals(Providers.OPENROUTER_DEFAULT, openRouter.models.first())
        assertTrue(Providers.OPENROUTER_FREE_ROUTER in openRouter.models)
        val tier = openRouter.freeTier!!
        assertTrue(tier.covers(Providers.OPENROUTER_FREE_ROUTER))
        assertTrue(tier.covers("google/gemma-4-31b-it:free"))
        assertFalse(tier.covers("deepseek/deepseek-v4.1-flash"))
    }

    @Test
    fun `le chat gratuite sono pagine ufficiali in https`() {
        assertTrue(FreeChats.all.size >= 2)
        assertEquals(listOf("deepseek", "qwen"), FreeChats.all.take(2).map { it.id })
        FreeChats.all.forEach { assertTrue(it.url, it.url.startsWith("https://")) }
        assertEquals(FreeChats.all.size, FreeChats.all.map { it.id }.toSet().size)
    }
}
