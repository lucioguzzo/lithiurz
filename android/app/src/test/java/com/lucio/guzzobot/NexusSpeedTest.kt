package com.lucio.guzzobot

import com.lucio.guzzobot.data.guide.ActType
import com.lucio.guzzobot.data.guide.GuideAction
import com.lucio.guzzobot.data.guide.LoopWatch
import com.lucio.guzzobot.data.guide.NexusMode
import com.lucio.guzzobot.data.guide.QuickCommands
import com.lucio.guzzobot.data.guide.Quick
import com.lucio.guzzobot.data.guide.RouteBook
import com.lucio.guzzobot.data.guide.ScreenElement
import com.lucio.guzzobot.data.guide.ScreenGuide
import com.lucio.guzzobot.data.remote.ApiMessage
import com.lucio.guzzobot.data.remote.ChatApi
import com.lucio.guzzobot.data.remote.Content
import com.lucio.guzzobot.data.remote.QuickThinking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** NEXUS più veloce: ragionamento ridotto, mossa anticipata, piani per nome, strade ricordate. */
class NexusSpeedTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }
    private val guide = ScreenGuide(ChatApi(json), json)

    private val elements = listOf(
        ScreenElement(1, "pulsante", "Cerca", 0.1f, 0.05f, 0.9f, 0.10f),
        ScreenElement(2, "pulsante", "Mario Rossi", 0.1f, 0.30f, 0.9f, 0.36f),
        ScreenElement(3, "pulsante", "Invia", 0.8f, 0.90f, 0.95f, 0.95f),
        ScreenElement(4, "pulsante", "Mario Rossi Lavoro", 0.1f, 0.40f, 0.9f, 0.46f),
    )
    private val byId = elements.associateBy { it.id }

    // --- Ragionamento ridotto ---

    @Test
    fun `deepseek spegne il pensiero poi prova senza niente`() {
        val knobs = QuickThinking.knobs("https://api.deepseek.com", "deepseek-v4-flash")
        assertEquals(2, knobs.size)
        assertEquals("disabled", knobs[0].thinking?.get("type")?.toString()?.trim('"'))
        assertTrue(knobs.last().isNone)
    }

    @Test
    fun `openrouter prova reasoning spento poi ridotto`() {
        val knobs = QuickThinking.knobs("https://openrouter.ai/api/v1", "deepseek/deepseek-v4.1-flash")
        assertEquals(3, knobs.size)
        assertEquals("false", knobs[0].reasoning?.get("enabled")?.toString())
        assertEquals("\"low\"", knobs[1].reasoning?.get("effort")?.toString())
        assertTrue(knobs[2].isNone)
    }

    @Test
    fun `gemini 2_5 puo spegnere, dal 3 in poi solo ridurre`() {
        val old = QuickThinking.knobs("https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash")
        assertEquals(listOf("none", "low", null), old.map { it.effort })
        val new = QuickThinking.knobs("https://generativelanguage.googleapis.com/v1beta/openai", "gemini-3-flash")
        assertEquals(listOf("minimal", "low", null), new.map { it.effort })
    }

    @Test
    fun `un provider sconosciuto non riceve parametri`() {
        val knobs = QuickThinking.knobs("https://example.com/v1", "qualcosa")
        assertEquals(1, knobs.size)
        assertTrue(knobs[0].isNone)
    }

    @Test
    fun `solo 400 e 422 fanno passare al modo seguente`() {
        assertTrue(QuickThinking.rejected(400))
        assertTrue(QuickThinking.rejected(422))
        assertFalse(QuickThinking.rejected(401))
        assertFalse(QuickThinking.rejected(500))
    }

    // --- Streaming con i tempi ---

    @Test
    fun `lo streaming ricompone il testo e conta il ragionamento`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val chunks = listOf(
                """{"choices":[{"delta":{"reasoning_content":"penso"}}]}""",
                """{"choices":[{"delta":{"content":"{\"say\":"}}]}""",
                """{"choices":[{"delta":{"content":"\"ok\"}"}}]}""",
                """{"choices":[],"usage":{"prompt_tokens":10,"completion_tokens":3}}""",
            )
            server.enqueue(
                MockResponse().setHeader("Content-Type", "text/event-stream")
                    .setBody(chunks.joinToString("") { "data: $it\n\n" } + "data: [DONE]\n\n"),
            )
            val seen = ArrayList<String>()
            val timed = ChatApi(json).streamText(
                baseUrl = server.url("/v1").toString(),
                apiKey = "k",
                model = "m",
                messages = listOf(ApiMessage("user", Content.text("ciao"))),
                maxTokens = 100,
                quick = true,
            ) { seen += it }
            assertEquals("""{"say":"ok"}""", timed.text)
            assertEquals(5, timed.reasoningChars)
            assertEquals("""{"say":"ok"}""", seen.last())
            assertTrue(timed.firstMs <= timed.totalMs)
        } finally {
            server.shutdown()
        }
    }

    // --- Mossa anticipata ---

    @Test
    fun `la mossa parte quando l'oggetto action e chiuso e innocuo`() {
        val partial = """{"say":"Tocco Cerca","sensitive":false,"action":{"type":"tap","element":1}"""
        val action = guide.earlyAction(partial, byId)
        assertNotNull(action)
        assertEquals(ActType.TAP, action!!.type)
        assertEquals(1, action.element)
    }

    @Test
    fun `una action a meta non parte`() {
        val partial = """{"say":"Tocco","sensitive":false,"action":{"type":"tap","elem"""
        assertNull(guide.earlyAction(partial, byId))
    }

    @Test
    fun `senza sensitive false prima della action si aspetta la fine`() {
        assertNull(guide.earlyAction("""{"say":"x","action":{"type":"tap","element":1}""", byId))
        assertNull(guide.earlyAction("""{"say":"x","sensitive":true,"action":{"type":"tap","element":1}""", byId))
        assertNull(guide.earlyAction("""{"say":"x","action":{"type":"tap","element":1},"sensitive":false""", byId))
    }

    @Test
    fun `un tocco su Invia non parte mai in anticipo`() {
        val partial = """{"say":"Invio","sensitive":false,"action":{"type":"tap","element":3}"""
        assertNull(guide.earlyAction(partial, byId))
    }

    @Test
    fun `le graffe dentro le stringhe non chiudono l'oggetto`() {
        val text = """{"type":"type","text":"ciao } {","element":1} dopo"""
        assertEquals(text.indexOf("} dopo"), ScreenGuide.closingBrace(text, 0))
        assertNull(ScreenGuide.closingBrace("""{"a":{"b":1}""", 0))
        val partial = """{"sensitive":false,"action":{"type":"type","text":"a } b","element":1}"""
        assertEquals("a } b", guide.earlyAction(partial, byId)?.text)
    }

    // --- Piani lunghi con elementi per nome ---

    @Test
    fun `un tocco nel piano senza numero resta per nome`() {
        val reply = guide.parse(
            """{"say":"Apro WhatsApp","sensitive":false,"action":{"type":"open_app","app":"WhatsApp"},""" +
                """"then":[{"type":"tap","label":"Luisa Bianchi"},{"type":"type","text":"Ciao"}],"done":false}""",
            mode = NexusMode.AUTO,
            elements = elements,
        )
        assertEquals(ActType.OPEN_APP, reply.action?.type)
        assertEquals(2, reply.then.size)
        val tap = reply.then[0]
        assertEquals(ActType.TAP, tap.type)
        assertEquals("Luisa Bianchi", tap.label)
        assertNull(tap.target)
    }

    @Test
    fun `il piano arriva fino a cinque mosse`() {
        val steps = (1..7).joinToString(",") { """{"type":"scroll","direction":"down"}""" }
        val reply = guide.parse(
            """{"say":"Scorro","sensitive":false,"action":{"type":"scroll","direction":"down"},"then":[$steps]}""",
            mode = NexusMode.AUTO,
            elements = elements,
        )
        assertEquals(5, reply.then.size)
    }

    @Test
    fun `cerca per nome prima uguale poi il piu corto che lo contiene`() {
        assertEquals(2, ScreenGuide.findByLabel(elements, "mario rossi")?.id)
        assertEquals(4, ScreenGuide.findByLabel(elements, "Lavoro")?.id)
        assertNull(ScreenGuide.findByLabel(elements, "Giulia"))
        assertNull(ScreenGuide.findByLabel(elements, "a"))
    }

    @Test
    fun `un nome con il tipo davanti si ritrova lo stesso`() {
        assertEquals(1, ScreenGuide.findByLabel(elements, "campo Cerca")?.id)
        assertEquals(3, ScreenGuide.findByLabel(elements, "pulsante Invia")?.id)
        assertEquals(3, ScreenGuide.findByLabel(elements, "il tasto Invia")?.id)
    }

    // --- Turni senza immagine ---

    @Test
    fun `il modello puo chiedere di vedere lo schermo`() {
        val raw = """{"need_screen": true}"""
        val reply = guide.parse(raw, mode = NexusMode.AUTO, elements = elements)
        assertTrue(reply.needScreen)
        assertFalse(guide.needsRepair(raw, reply, NexusMode.AUTO))
    }

    // --- Strade ricordate ---

    @Test
    fun `la richiesta si riduce all'osso`() {
        assertEquals("apri le impostazioni del wi fi", RouteBook.key("Nexus, per favore apri le impostazioni del Wi-Fi!"))
        assertEquals(RouteBook.key("Apri il meteo"), RouteBook.key("apri il METEO per favore"))
    }

    @Test
    fun `una strada riuscita si salva e si rilegge`() {
        val file = tmp.newFile("routes.json").also { it.delete() }
        val book = RouteBook(file, json)
        val saved = book.save(
            "Apri le impostazioni del Wi-Fi",
            listOf(
                GuideAction(ActType.OPEN_APP, app = "Impostazioni"),
                GuideAction(ActType.TAP, label = "Rete e Internet", element = 5),
                GuideAction(ActType.TAP, label = "Wi-Fi", element = 2),
            ),
        )
        assertTrue(saved)
        val again = RouteBook(file, json)
        val route = again.find("nexus apri le impostazioni del wi-fi")
        assertNotNull(route)
        assertEquals(3, route!!.steps.size)
        val tap = RouteBook.actionOf(route.steps[1])!!
        assertEquals(ActType.TAP, tap.type)
        assertEquals("Rete e Internet", tap.label)
        // Il numero dell'elemento non si salva: la volta dopo si ritrova per nome.
        assertNull(tap.element)
        again.clear()
        assertEquals(0, RouteBook(file, json).count)
    }

    @Test
    fun `non si ricordano strade con mosse delicate o tocchi senza nome`() {
        val book = RouteBook(null, json)
        assertFalse(book.save("manda ciao a Mario", listOf(GuideAction(ActType.TAP, label = "Invia"))))
        assertFalse(book.save("tocca li", listOf(GuideAction(ActType.TAP, element = 3))))
        assertFalse(book.save("disegna", listOf(GuideAction(ActType.DRAW))))
        assertEquals(0, book.count)
    }

    // --- Giri in tondo ---

    private fun tap(label: String) = GuideAction(ActType.TAP, label = label)

    @Test
    fun `si accorge di Salva Apri Annulla rifatti`() {
        val watch = LoopWatch()
        val moves = listOf(tap("Salva"), tap("Apri"), tap("natale.html"), tap("ANNULLA"), tap("ANNULLA"), tap("Salva"), tap("Apri"))
        val results = moves.map { watch.add(it) }
        assertTrue(results.dropLast(1).all { it == null })
        assertEquals("tap «salva», poi tap «apri»", results.last())
    }

    @Test
    fun `scorrere o tornare indietro piu volte non e un giro`() {
        val watch = LoopWatch()
        val scroll = GuideAction(ActType.SCROLL, direction = "down")
        val back = GuideAction(ActType.BACK)
        repeat(8) { assertNull(watch.add(scroll)) }
        repeat(4) { assertNull(watch.add(back)) }
    }

    @Test
    fun `lo stesso pulsante tre volte e un giro`() {
        val watch = LoopWatch()
        assertNull(watch.add(tap("Salva")))
        assertNull(watch.add(GuideAction(ActType.TYPE, text = "ciao")))
        assertNull(watch.add(tap("Salva")))
        assertNull(watch.add(GuideAction(ActType.SCROLL, direction = "down")))
        assertNotNull(watch.add(tap("Salva")))
    }

    // --- Voce: comandi dal parziale ---

    @Test
    fun `i comandi brevi si riconoscono gia dal parziale`() {
        assertEquals(Quick.BACK, QuickCommands.match("torna indietro"))
        assertEquals(Quick.STOP, QuickCommands.match("Nexus stop"))
        assertNull(QuickCommands.match("torna indietro e apri"))
    }
}
