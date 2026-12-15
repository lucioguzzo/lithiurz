package com.lucio.guzzobot

import com.lucio.guzzobot.data.remote.ToolCall
import com.lucio.guzzobot.data.web.BraveSearch
import com.lucio.guzzobot.data.web.EnginePauses
import com.lucio.guzzobot.data.web.ExaSearch
import com.lucio.guzzobot.data.web.FirecrawlSearch
import com.lucio.guzzobot.data.web.LangSearch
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
            assertTrue(error.message!!.contains("Espandi le ricerche"))
        }
        val agent = server.takeRequest().getHeader("User-Agent")!!
        assertTrue("Wikimedia vuole nome e versione: $agent", Regex("^GUZZOBOT/[0-9.]+ ").containsMatchIn(agent))
    }

    @Test
    fun `se il motore cade, si passa al successivo e il modello sa perché`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        server.enqueue(ok("""{"query":{"search":[{"title":"Roma","snippet":"capitale"}]}}"""))
        val runner = WebRunner(
            engines = listOf(TavilySearch("sbagliata", json, base), WikipediaSearch("it", json, base.trimEnd('/'))),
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
    fun `un motore senza quota resta in pausa e non si riprova a ogni domanda`() = runBlocking {
        var clock = 0L
        val pauses = EnginePauses { clock }
        val runner = WebRunner(
            engines = listOf(FirecrawlSearch("", json, baseUrl = base), WikipediaSearch("it", json, base.trimEnd('/'))),
            page = WebPage(allowPrivate = true),
            json = json,
            pauses = pauses,
        )
        val wiki = """{"query":{"search":[{"title":"Roma","snippet":"capitale"}]}}"""
        server.enqueue(MockResponse().setResponseCode(429).setBody("{}"))
        server.enqueue(ok(wiki))
        val first = runner.execute(ToolCall("1", WebTools.SEARCH, """{"query":"roma"}"""))
        assertTrue(first, first.contains("finito le ricerche di oggi"))
        assertEquals(2, server.requestCount)

        // Subito dopo Firecrawl non viene nemmeno chiamato.
        server.enqueue(ok(wiki))
        runner.execute(ToolCall("2", WebTools.SEARCH, """{"query":"roma"}"""))
        assertEquals(3, server.requestCount)
        assertTrue(server.takeRequest().path!!.startsWith("/v2/search"))
        assertFalse(server.takeRequest().path!!.startsWith("/v2/search"))
        assertFalse(server.takeRequest().path!!.startsWith("/v2/search"))

        // Passata la pausa, si riprova.
        clock += 11 * 60 * 1000L
        server.enqueue(ok("""{"success":true,"data":{"web":[{"url":"https://a.it","title":"A"}]}}"""))
        val later = runner.execute(ToolCall("3", WebTools.SEARCH, """{"query":"roma"}"""))
        assertTrue(later, later.contains("(Firecrawl)"))
    }

    @Test
    fun `se cadono tutti, il messaggio dice cosa è successo a ciascuno`() {
        server.enqueue(MockResponse().setResponseCode(500).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(503).setBody("{}"))
        val runner = WebRunner(
            engines = listOf(FirecrawlSearch("", json, baseUrl = base), WikipediaSearch("it", json, base.trimEnd('/'))),
            page = WebPage(allowPrivate = true),
            json = json,
        )
        try {
            runBlocking { runner.execute(ToolCall("1", WebTools.SEARCH, """{"query":"x"}""")) }
            fail()
        } catch (error: SearchException) {
            assertTrue(error.message!!, error.message!!.contains("Firecrawl ha risposto con l'errore 500"))
            assertTrue(error.message!!.contains("Wikipedia ha risposto con l'errore 503"))
        }
    }

    @Test
    fun `Firecrawl senza chiave non manda nessuna autorizzazione`() = runBlocking {
        server.enqueue(
            ok(
                """{"success":true,"data":{"web":[{"url":"https://a.it/1","title":"Uno","description":"primo","position":1}],
                "news":[{"url":"https://b.it/n","title":"Notizia","snippet":"fresca","date":"2 ore fa"}]}}""",
            ),
        )
        val engine = FirecrawlSearch("", json, country = "it", baseUrl = base)
        assertEquals("Firecrawl", engine.label)
        val hits = engine.search("mercati", 6, Recency.DAY, news = true)

        val request = server.takeRequest()
        assertEquals("/v2/search", request.path)
        assertEquals(null, request.getHeader("Authorization"))
        val body = json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals("mercati", body["query"]!!.jsonPrimitive.content)
        assertEquals("qdr:d", body["tbs"]!!.jsonPrimitive.content)
        assertEquals("IT", body["country"]!!.jsonPrimitive.content)
        assertEquals("3", body["limit"]!!.jsonPrimitive.content)
        assertTrue(body["sources"].toString(), body["sources"].toString().contains("news"))

        assertEquals(listOf("Notizia", "Uno"), hits.map { it.title })
        assertEquals("2 ore fa", hits[0].date)
        assertEquals("primo", hits[1].snippet)
    }

    @Test
    fun `Firecrawl con chiave la manda, e senza notizie cerca solo nel web`() = runBlocking {
        server.enqueue(ok("""{"success":true,"data":[{"url":"https://a.it","title":"A","description":"d"}]}"""))
        val engine = FirecrawlSearch("fc-123", json, baseUrl = base)
        assertEquals("Firecrawl (con chiave)", engine.label)
        val hits = engine.search("x", 6, null, news = false)
        val request = server.takeRequest()
        assertEquals("Bearer fc-123", request.getHeader("Authorization"))
        val body = json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertFalse(body.containsKey("sources"))
        assertFalse(body.containsKey("country"))
        assertEquals("6", body["limit"]!!.jsonPrimitive.content)
        assertEquals(listOf("https://a.it"), hits.map { it.url })
    }

    @Test
    fun `Exa riceve la chiave nel suo header e restituisce gli estratti`() = runBlocking {
        server.enqueue(
            ok(
                """{"results":[{"title":"Exa","url":"https://e.it","highlights":["uno","due"],
                "publishedDate":"2026-12-12T10:00:00.000Z"}]}""",
            ),
        )
        val hits = ExaSearch("exa-k", json, base).search("x", 5, Recency.WEEK, news = true)
        val request = server.takeRequest()
        assertEquals("exa-k", request.getHeader("x-api-key"))
        val body = json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals("news", body["category"]!!.jsonPrimitive.content)
        assertTrue(body.containsKey("startPublishedDate"))
        assertEquals("Exa", hits.single().title)
        assertTrue(hits.single().snippet, hits.single().snippet.contains("uno"))
    }

    @Test
    fun `LangSearch usa la sua freschezza e legge webPages`() = runBlocking {
        server.enqueue(
            ok(
                """{"code":200,"data":{"webPages":{"value":[{"name":"L","url":"https://l.it",
                "snippet":"breve","datePublished":"2026-12-12"}]}}}""",
            ),
        )
        val hits = LangSearch("ls-k", json, base).search("x", 5, Recency.MONTH, news = false)
        val request = server.takeRequest()
        assertEquals("Bearer ls-k", request.getHeader("Authorization"))
        val body = json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals("oneMonth", body["freshness"]!!.jsonPrimitive.content)
        assertEquals(listOf("L"), hits.map { it.title })
        assertEquals("breve", hits.single().snippet)
    }

    @Test
    fun `web_fetch legge la pagina attraverso il runner`() = runBlocking {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/html")
                .setBody("<html><head><title>Orari</title></head><body><main><p>Apre alle 9.</p></main></body></html>"),
        )
        val runner = WebRunner(listOf(WikipediaSearch("it", json)), WebPage(allowPrivate = true), json)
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

    @Test
    fun `un rifiuto di Firecrawl porta il motivo scritto nella risposta`() {
        server.enqueue(
            MockResponse().setResponseCode(403)
                .setBody("""{"success":false,"error":"This website is no longer supported. See https://x.dev/y"}"""),
        )
        try {
            runBlocking { FirecrawlSearch("", json, baseUrl = base).search("amazon", 5, null, false) }
            fail()
        } catch (error: SearchException) {
            assertEquals(403, error.code)
            assertTrue(error.message!!, error.message!!.contains("errore 403: This website is no longer supported."))
            assertFalse(error.message!!, error.message!!.contains("https://"))
        }
    }

    @Test
    fun `senza chiave si aspetta quanto dice Firecrawl, non dieci minuti`() = runBlocking {
        var clock = 0L
        val runner = WebRunner(
            engines = listOf(FirecrawlSearch("", json, baseUrl = base), WikipediaSearch("it", json, base.trimEnd('/'))),
            page = WebPage(allowPrivate = true),
            json = json,
            pauses = EnginePauses { clock },
        )
        val wiki = """{"query":{"search":[{"title":"Roma","snippet":"capitale"}]}}"""
        server.enqueue(
            MockResponse().setResponseCode(429).setHeader("Retry-After", "16552").setBody(
                """{"success":false,"error":"You've hit Firecrawl's keyless free tier rate limit. To continue now, create a free API key at https://firecrawl.dev/k/abc","reason":"credits","retry_after_seconds":16552}""",
            ),
        )
        server.enqueue(ok(wiki))
        val first = runner.execute(ToolCall("1", WebTools.SEARCH, """{"query":"roma"}"""))
        assertTrue(first, first.contains("tra circa 5 ore"))

        // Dopo un'ora Firecrawl è ancora in pausa: si va dritti su Wikipedia.
        clock += 60 * 60 * 1000L
        server.enqueue(ok(wiki))
        runner.execute(ToolCall("2", WebTools.SEARCH, """{"query":"roma"}"""))
        assertEquals(3, server.requestCount)
        server.takeRequest()
        server.takeRequest()
        assertFalse(server.takeRequest().path!!.startsWith("/v2/search"))
    }
}
