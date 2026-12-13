package com.lucio.guzzobot

import com.lucio.guzzobot.data.remote.ToolCall
import com.lucio.guzzobot.data.web.BraveSearch
import com.lucio.guzzobot.data.web.Recency
import com.lucio.guzzobot.data.web.SearchException
import com.lucio.guzzobot.data.web.TavilySearch
import com.lucio.guzzobot.data.web.WebPage
import com.lucio.guzzobot.data.web.WebRunner
import com.lucio.guzzobot.data.web.WebTools
import com.lucio.guzzobot.data.web.WikipediaSearch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class WebSearchTest {

    private val json = Json { ignoreUnknownKeys = true }
    private lateinit var server: MockWebServer

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() = server.shutdown()

    private val base get() = server.url("/").toString()

    private fun ok(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    @Test
    fun `Tavily riceve la chiave e la domanda come vuole la sua API`() = runBlocking {
        server.enqueue(
            ok(
                """{"query":"q","results":[
                  {"title":"Titolo","url":"https://a.it/1","content":"Estratto","score":0.9,"published_date":"Fri, 12 Dec 2026 10:00:00 GMT"},
                  {"title":"Senza indirizzo","content":"x"}
                ],"response_time":0.4}""",
            ),
        )
        val hits = TavilySearch("tvly-prova", json, base).search("elezioni", 5, Recency.WEEK, news = true)

        val request = server.takeRequest()
        assertEquals("/search", request.path)
        assertEquals("Bearer tvly-prova", request.getHeader("Authorization"))
        val body = json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals("elezioni", body["query"]!!.jsonPrimitive.content)
        assertEquals("5", body["max_results"]!!.jsonPrimitive.content)
        assertEquals("basic", body["search_depth"]!!.jsonPrimitive.content)
        assertEquals("news", body["topic"]!!.jsonPrimitive.content)
        assertEquals("week", body["time_range"]!!.jsonPrimitive.content)

        assertEquals(1, hits.size)
        assertEquals("https://a.it/1", hits[0].url)
        assertEquals("Estratto", hits[0].snippet)
        assertEquals("Fri, 12 Dec 2026 10:00:00 GMT", hits[0].date)
    }

    @Test
    fun `quando finiscono le ricerche del mese, Tavily lo dice in chiaro`() {
        server.enqueue(MockResponse().setResponseCode(432).setBody("{}"))
        try {
            runBlocking { TavilySearch("k", json, base).search("x", 5, null, false) }
            fail()
        } catch (error: SearchException) {
            assertTrue(error.message!!, error.message!!.contains("ripartono il primo del mese"))
        }
    }

    @Test
    fun `Brave restituisce estratti senza tag`() = runBlocking {
        server.enqueue(
            ok(
                """{"web":{"results":[
                  {"title":"Il <strong>meteo</strong>","url":"https://b.it","description":"Sole a <strong>Roma</strong>","age":"2 ore fa"}
                ]}}""",
            ),
        )
        val hits = BraveSearch("chiave-brave", json, base).search("meteo roma", 3, Recency.DAY, news = false)
        val request = server.takeRequest()
        assertEquals("chiave-brave", request.getHeader("X-Subscription-Token"))
        val url = request.requestUrl!!
        assertEquals("/res/v1/web/search", url.encodedPath)
        assertEquals("meteo roma", url.queryParameter("q"))
        assertEquals("pd", url.queryParameter("freshness"))
        assertEquals("Il meteo", hits.single().title)
        assertEquals("Sole a Roma", hits.single().snippet)
        assertEquals("2 ore fa", hits.single().date)
    }

    @Test
    fun `Wikipedia funziona senza chiave e costruisce i link alle voci`() = runBlocking {
        server.enqueue(
            ok(
                """{"query":{"search":[
                  {"title":"Leonardo da Vinci","snippet":"pittore <span class=\"searchmatch\">italiano</span>","timestamp":"2026-11-30T08:00:00Z"}
                ]}}""",
            ),
        )
        val hits = WikipediaSearch("it", json, base.trimEnd('/')).search("leonardo", 4, null, false)
        val url = server.takeRequest().requestUrl!!
        assertEquals("/w/api.php", url.encodedPath)
        assertEquals("leonardo", url.queryParameter("srsearch"))
        val hit = hits.single()
        assertEquals("${base}wiki/Leonardo_da_Vinci", hit.url)
        assertEquals("pittore italiano", hit.snippet)
        assertEquals("2026-11-30", hit.date)
    }

    @Test
    fun `se Wikipedia limita le ricerche, il modello sa che può ancora aprire le pagine`() {
        server.enqueue(MockResponse().setResponseCode(429).setBody("too many"))
        try {
            runBlocking { WikipediaSearch("it", json, base.trimEnd('/')).search("x", 3, null, false) }
            fail()
        } catch (error: SearchException) {
            assertTrue(error.message!!, error.message!!.contains("web_fetch"))
            assertTrue(error.message!!.contains("Tavily"))
        }
        val agent = server.takeRequest().getHeader("User-Agent")!!
        assertTrue("Wikimedia vuole nome e versione: $agent", Regex("^GUZZOBOT/[0-9.]+ ").containsMatchIn(agent))
    }

    @Test
    fun `se il motore cade, si ripiega su Wikipedia e il modello sa perché`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        server.enqueue(ok("""{"query":{"search":[{"title":"Roma","snippet":"capitale"}]}}"""))
        val runner = WebRunner(
            engine = TavilySearch("sbagliata", json, base),
            fallback = WikipediaSearch("it", json, base.trimEnd('/')),
            page = WebPage(allowPrivate = true),
            json = json,
        )
        val result = runner.execute(ToolCall("1", WebTools.SEARCH, """{"query":"roma"}"""))
        assertTrue(result, result.contains("Tavily non ha risposto"))
        assertTrue(result.contains("chiave Tavily non è valida"))
        assertTrue(result.contains("(Wikipedia)"))
        assertTrue(result.contains("1. Roma"))
    }

    @Test
    fun `web_fetch legge la pagina attraverso il runner`() = runBlocking {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/html")
                .setBody("<html><head><title>Orari</title></head><body><main><p>Apre alle 9.</p></main></body></html>"),
        )
        val runner = WebRunner(WikipediaSearch("it", json), null, WebPage(allowPrivate = true), json)
        val result = runner.execute(ToolCall("1", WebTools.FETCH, """{"url":"${server.url("/orari")}"}"""))
        assertTrue(result, result.startsWith("Titolo: Orari"))
        assertTrue(result.contains("Apre alle 9."))
    }

    @Test
    fun `le pagine lunghe arrivano a pezzi, e si sa come continuare`() {
        val text = "a".repeat(WebTools.PAGE_CHARS) + "FINE"
        val page = WebPage.Read("https://x.it", "Lunga", text, listOf("Altro" to "https://x.it/2"))

        val first = WebTools.formatPage(page, 0)
        assertTrue(first.contains("start=${WebTools.PAGE_CHARS}"))
        assertFalse(first.contains("FINE"))
        assertFalse("I link vengono alla fine", first.contains("https://x.it/2"))

        val second = WebTools.formatPage(page, WebTools.PAGE_CHARS)
        assertTrue(second.contains("FINE"))
        assertFalse(second.contains("start="))
        assertTrue(second.contains("- Altro: https://x.it/2"))
    }

    @Test
    fun `i risultati portano titolo indirizzo e data`() {
        val text = WebTools.formatHits(
            "q",
            "Tavily",
            listOf(com.lucio.guzzobot.data.web.SearchHit("T", "https://t.it", "  estratto\n su   righe ", "oggi")),
        )
        assertTrue(text, text.contains("1. T\n   https://t.it\n   [oggi] estratto su righe"))
        assertTrue(WebTools.formatHits("q", "Tavily", emptyList()).contains("Nessun risultato"))
    }

    @Test
    fun `il prompt vieta di dire che non si può andare su internet`() {
        val prompt = WebTools.systemPrompt("Tavily", fullWeb = true)
        assertTrue(prompt.contains("web_search"))
        assertTrue(prompt.contains("non dire mai che non puoi"))
        assertFalse(prompt.contains("solo Wikipedia"))
        assertTrue(WebTools.systemPrompt("Wikipedia", fullWeb = false).contains("solo Wikipedia"))
    }
}
