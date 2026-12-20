package com.lucio.guzzobot

import com.lucio.guzzobot.data.council.ClaimVerdict
import com.lucio.guzzobot.data.council.CouncilEngine
import com.lucio.guzzobot.data.council.JsonBlock
import com.lucio.guzzobot.data.council.Verifier
import com.lucio.guzzobot.data.remote.ChatApi
import com.lucio.guzzobot.data.skills.AgentGift
import com.lucio.guzzobot.data.skills.Skill
import com.lucio.guzzobot.data.skills.SkillCategory
import com.lucio.guzzobot.data.usage.Money
import com.lucio.guzzobot.data.usage.Price
import com.lucio.guzzobot.data.usage.PriceBook
import com.lucio.guzzobot.data.usage.PriceSource
import com.lucio.guzzobot.data.usage.Usage
import java.time.Instant
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrustAndCostTest {

    private val json = Json { ignoreUnknownKeys = true }

    // Mercoledì 16 dicembre 2026: alle 02 UTC è punta, alle 12 no.
    private val peak = Instant.parse("2026-12-16T02:30:00Z")
    private val offPeak = Instant.parse("2026-12-16T12:00:00Z")

    // --- listino ------------------------------------------------------------

    @Test
    fun `chi serve il modello si ricava dall'indirizzo`() {
        assertEquals("deepseek", PriceBook.vendorOf("https://api.deepseek.com/v1"))
        assertEquals("openrouter", PriceBook.vendorOf("https://openrouter.ai/api/v1"))
        assertEquals("google", PriceBook.vendorOf("https://generativelanguage.googleapis.com/v1beta/openai"))
        assertEquals(PriceBook.LOCAL, PriceBook.vendorOf("http://192.168.1.10:11434/v1"))
    }

    @Test
    fun `DeepSeek costa il doppio nelle ore di punta, e la cache quasi niente`() {
        assertTrue(PriceBook.isDeepSeekPeak(peak))
        assertFalse(PriceBook.isDeepSeekPeak(offPeak))
        assertFalse(PriceBook.isDeepSeekPeak(Instant.parse("2026-12-19T02:30:00Z"))) // sabato

        val atPeak = PriceBook(null, json) { peak }
        val usage = Usage(promptTokens = 1_000_000, completionTokens = 1_000_000, cachedTokens = 0)
        val charge = atPeak.charge("https://api.deepseek.com/v1", "deepseek-flash", usage)
        assertEquals(0.30 + 1.20, charge.costUsd!!, 1e-9)

        val quiet = PriceBook(null, json) { offPeak }
        val half = quiet.charge("https://api.deepseek.com/v1", "deepseek-flash", usage)
        assertEquals((0.30 + 1.20) / 2, half.costUsd!!, 1e-9)

        val cached = atPeak.charge(
            "https://api.deepseek.com/v1",
            "deepseek-flash",
            Usage(promptTokens = 1_000_000, completionTokens = 0, cachedTokens = 1_000_000),
        )
        assertEquals(0.006, cached.costUsd!!, 1e-9)
    }

    @Test
    fun `il conto di OpenRouter vince, il prezzo dell'utente vince su tutto`() {
        val book = PriceBook(null, json) { offPeak }
        book.useCatalog(mapOf("deepseek/deepseek-v4.1-flash" to Price.perMillion(0.05, 0.48)))
        val url = "https://openrouter.ai/api/v1"
        val model = "deepseek/deepseek-v4.1-flash"
        assertEquals(PriceSource.OPENROUTER, book.quote(url, model)?.source)

        val reported = Usage(promptTokens = 100, completionTokens = 100, cachedTokens = 0, reportedCostUsd = 0.123)
        assertEquals(0.123, book.charge(url, model, reported).costUsd!!, 1e-12)

        book.setOverride("openrouter", model, Price.perMillion(1.0, 1.0))
        assertEquals(PriceSource.USER, book.quote(url, model)?.source)
        assertEquals(200 / 1e6, book.charge(url, model, reported).costUsd!!, 1e-12)
    }

    @Test
    fun `gratuiti e locali costano zero, gli sconosciuti non hanno prezzo`() {
        val book = PriceBook(null, json)
        assertEquals(0.0, book.estimate("https://openrouter.ai/api/v1", "openrouter/free", 1000, 1000)!!, 0.0)
        assertEquals(0.0, book.estimate("https://openrouter.ai/api/v1", "google/gemma-4-31b-it:free", 1000, 1000)!!, 0.0)
        assertEquals(0.0, book.estimate("http://localhost:11434/v1", "llama", 1000, 1000)!!, 0.0)
        assertNull(book.quote("https://api.example.com/v1", "boh"))
    }

    @Test
    fun `il listino di OpenRouter si legge per token`() {
        val body = """{"data":[{"id":"x-ai/grok-4.7","pricing":{"prompt":"0.000002","completion":"0.000006"}}]}"""
        val prices = PriceBook.parseCatalog(body, json)
        assertEquals(0.000002, prices["x-ai/grok-4.7"]!!.input, 1e-12)
        assertEquals(0.000006, prices["x-ai/grok-4.7"]!!.output, 1e-12)
    }

    @Test
    fun `i soldi si scrivono all'italiana`() {
        assertEquals("prezzo n.d.", Money.format(null))
        assertEquals("gratis", Money.format(0.0))
        assertTrue(Money.format(0.00001).startsWith("<"))
        assertTrue(Money.format(1.5).contains("1,50"))
    }

    // --- Consiglio e verifica -------------------------------------------------

    @Test
    fun `il JSON si trova anche in mezzo al testo, con graffe nelle stringhe`() {
        val raw = "Ecco il verdetto:\n```json\n{\"summary\": \"usa {graffe}\", \"n\": 1}\n```\nFine."
        val root = JsonBlock.extract(raw, json)
        assertNotNull(root)
        assertEquals("\"usa {graffe}\"", root!!["summary"].toString())
    }

    @Test
    fun `il verdetto del giudice separa accordo, disaccordo e ignoto`() {
        val engine = CouncilEngine(ChatApi(json), json)
        val verdict = engine.parseVerdict(
            """
            {"agree":["Roma è la capitale"],
             "disagree":[{"topic":"Abitanti","positions":[{"member":"A","position":"2,7 milioni"},{"member":"B","position":"2,8 milioni"}]}],
             "unknown":["Il dato del 2026"],
             "summary":"Quasi tutto concorde.",
             "answer":"Roma, circa 2,8 milioni di abitanti."}
            """.trimIndent(),
        )
        assertNotNull(verdict)
        assertEquals(listOf("Roma è la capitale"), verdict!!.agree)
        assertEquals("Abitanti", verdict.disagree.single().topic)
        assertEquals(2, verdict.disagree.single().positions.size)
        assertEquals(listOf("Il dato del 2026"), verdict.unknown)
        assertNull(engine.parseVerdict("non è JSON"))
    }

    @Test
    fun `una conferma senza una fonte vera diventa non verificabile`() {
        val verifier = Verifier(ChatApi(json), json)
        val raw = """
            {"results":[
              {"i":1,"verdict":"confirmed","note":"ok","sources":["https://vera.it/a"]},
              {"i":2,"verdict":"confirmed","note":"inventata","sources":["https://inventata.it"]},
              {"i":3,"verdict":"contradicted","note":"no","sources":[]}
            ]}
        """.trimIndent()
        val checked = verifier.parseJudgement(
            raw,
            claims = listOf("uno", "due", "tre"),
            evidence = listOf("fonte https://vera.it/a testo", "niente di utile", "altro"),
        )
        assertEquals(ClaimVerdict.CONFIRMED, checked[0].verdict)
        assertEquals(listOf("https://vera.it/a"), checked[0].sources)
        assertEquals(ClaimVerdict.UNCERTAIN, checked[1].verdict)
        assertTrue(checked[1].sources.isEmpty())
        assertEquals(ClaimVerdict.CONTRADICTED, checked[2].verdict)
    }

    // --- agenti da regalare ---------------------------------------------------

    private val agent = Skill(
        id = "mio",
        name = "Avvocato del diavolo",
        description = "Trova i punti deboli di un'idea",
        instructions = "Contesta ogni affermazione con l'obiezione più forte. ".repeat(10).trim(),
        category = SkillCategory.ANALISI,
        builtIn = true,
        enabled = false,
    )

    @Test
    fun `un agente fa andata e ritorno nel link, con id nuovo e senza flag interni`() {
        val link = AgentGift.link(agent)
        assertTrue(link.startsWith("guzzobot://agent?d="))
        assertTrue(link.length < AgentGift.MAX_QR_CHARS)
        val back = AgentGift.read(AgentGift.message(agent)) { "nuovo" }
        assertNotNull(back)
        assertEquals("nuovo", back!!.id)
        assertEquals(agent.name, back.name)
        assertEquals(agent.description, back.description)
        assertEquals(agent.instructions, back.instructions)
        assertEquals(SkillCategory.ANALISI, back.category)
        assertFalse(back.builtIn)
        assertTrue(back.enabled)
    }

    @Test
    fun `un link rovinato o estraneo non diventa un agente`() {
        assertNull(AgentGift.read("ciao, niente qui") { "x" })
        assertNull(AgentGift.read("guzzobot://agent?d=AAAAAAAAAAAA") { "x" })
        val link = AgentGift.link(agent)
        assertNull(AgentGift.read(link.dropLast(12)) { "x" })
        assertFalse(AgentGift.contains("guzzobot://oauth?code=1"))
    }

    @Test
    fun `un link minuscolo non può gonfiarsi in megabyte`() {
        val bomb = agent.copy(instructions = "a".repeat(200_000))
        // Il mittente taglia; ma anche un pacchetto fatto a mano oltre il tetto
        // viene rifiutato in lettura.
        val read = AgentGift.read(AgentGift.link(bomb)) { "x" }
        assertNotNull(read)
        assertEquals(AgentGift.MAX_INSTRUCTIONS, read!!.instructions.length)
    }
}
