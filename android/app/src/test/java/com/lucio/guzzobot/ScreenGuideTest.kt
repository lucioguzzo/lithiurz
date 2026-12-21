package com.lucio.guzzobot

import com.lucio.guzzobot.data.guide.ActType
import com.lucio.guzzobot.data.guide.GuideAction
import com.lucio.guzzobot.data.guide.MarkShape
import com.lucio.guzzobot.data.guide.NexusMode
import com.lucio.guzzobot.data.guide.Quick
import com.lucio.guzzobot.data.guide.QuickCommands
import com.lucio.guzzobot.data.guide.ScreenElement
import com.lucio.guzzobot.data.guide.Sensitive
import com.lucio.guzzobot.data.guide.ScreenGuide
import com.lucio.guzzobot.data.remote.ChatApi
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenGuideTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val guide = ScreenGuide(ChatApi(json), json)

    @Test
    fun `il riquadro in millesimi diventa frazioni dello schermo`() {
        val reply = guide.parse(
            """{"say":"Tocca **Impostazioni**.","marks":[{"type":"box","box":[100,200,300,260],"text":"Impostazioni"}],"done":false}""",
        )
        assertEquals("Tocca Impostazioni.", reply.say)
        val mark = reply.marks.single()
        assertEquals(MarkShape.BOX, mark.shape)
        assertEquals(0.1f, mark.left, 1e-4f)
        assertEquals(0.2f, mark.top, 1e-4f)
        assertEquals(0.3f, mark.right, 1e-4f)
        assertEquals(0.26f, mark.bottom, 1e-4f)
        assertEquals("Impostazioni", mark.text)
        assertFalse(reply.done)
    }

    @Test
    fun `un punto da solo diventa un segno grande quanto un dito`() {
        val reply = guide.parse("""{"say":"Qui","marks":[{"type":"circle","x":500,"y":500}]}""")
        val mark = reply.marks.single()
        assertEquals(0.5f, mark.centerX, 1e-4f)
        assertEquals(0.5f, mark.centerY, 1e-4f)
        assertTrue(mark.right - mark.left >= 0.059f)
    }

    @Test
    fun `segni rovinati o fuori scala si scartano, gli altri si tengono`() {
        val reply = guide.parse(
            """
            Ecco: {"say":"Ok","marks":[
              {"type":"circle","box":[1,2,3]},
              {"type":"arrow","box":[99999,0,10,10]},
              {"type":"freccia","box":[900,950,980,1020]},
              {"type":"label","y":10}
            ],"done":true}
            """.trimIndent(),
        )
        val mark = reply.marks.single()
        assertEquals(MarkShape.ARROW, mark.shape)
        assertEquals(1f, mark.bottom, 0f)
        assertTrue(reply.done)
    }

    @Test
    fun `al massimo sei segni`() {
        val many = (1..10).joinToString(",") { """{"box":[${it * 10},10,${it * 10 + 50},60]}""" }
        assertEquals(ScreenGuide.MAX_MARKS, guide.parse("""{"say":"x","marks":[$many]}""").marks.size)
    }

    @Test
    fun `senza JSON si dice il testo, senza segni`() {
        val reply = guide.parse("Apri il menu in alto a destra.")
        assertEquals("Apri il menu in alto a destra.", reply.say)
        assertTrue(reply.marks.isEmpty())
    }

    @Test
    fun `una risposta vuota non resta muta`() {
        assertTrue(guide.parse("""{"say":"","marks":[]}""").say.isNotBlank())
    }

    @Test
    fun `un tocco proposto diventa una mossa con il suo cerchio`() {
        val reply = guide.parse(
            """{"say":"Apro Wi-Fi.","marks":[],"action":{"type":"tap","box":[100,300,900,360],"label":"Wi-Fi"},"done":true}""",
            NexusMode.AUTO,
        )
        assertNotNull(reply.action)
        val action = reply.action!!
        assertEquals(ActType.TAP, action.type)
        assertEquals("Wi-Fi", action.label)
        assertEquals(0.5f, action.target!!.centerX, 1e-4f)
        // Il cerchio si aggiunge da solo, e con una mossa in corso il compito non è finito.
        assertEquals(MarkShape.CIRCLE, reply.marks.single().shape)
        assertFalse(reply.done)
    }

    @Test
    fun `in modalita indicazioni le mosse si ignorano`() {
        val reply = guide.parse(
            """{"say":"Tocca qui","marks":[],"action":{"type":"tap","box":[1,2,3,4]}}""",
            NexusMode.GUIDE,
        )
        assertNull(reply.action)
        assertTrue(reply.marks.isEmpty())
    }

    @Test
    fun `le mosse incomplete o sconosciute si scartano`() {
        listOf(
            """{"type":"tap"}""",
            """{"type":"type","text":"  "}""",
            """{"type":"open_app"}""",
            """{"type":"fly"}""",
        ).forEach { move ->
            assertNull(move, guide.parse("""{"say":"x","action":$move}""", NexusMode.ASK).action)
        }
    }

    @Test
    fun `scrittura, scorrimento, app e mossa delicata`() {
        val typed = guide.parse(
            """{"say":"Cerco","action":{"type":"type","text":"pizza","submit":true},"sensitive":false}""",
            NexusMode.ASK,
        ).action!!
        assertEquals(ActType.TYPE, typed.type)
        assertEquals("pizza", typed.text)
        assertTrue(typed.submit)
        assertNull(typed.target)

        val scroll = guide.parse("""{"say":"Giù","action":{"type":"swipe","direction":"sideways"}}""", NexusMode.AUTO).action!!
        assertEquals(ActType.SCROLL, scroll.type)
        assertEquals("down", scroll.direction)

        val open = guide.parse("""{"say":"Apro","action":{"type":"open","app":"Impostazioni"}}""", NexusMode.AUTO).action!!
        assertEquals(GuideAction(ActType.OPEN_APP, app = "Impostazioni"), open)

        val pay = guide.parse("""{"say":"Pago","action":{"type":"tap","x":500,"y":900,"label":"Paga"},"sensitive":true}""", NexusMode.AUTO)
        assertTrue(pay.sensitive)
        assertEquals("tap \"Paga\"", pay.action!!.summary())
    }

    @Test
    fun `il prompt cambia con la modalita`() {
        assertTrue(ScreenGuide.system(NexusMode.AUTO).contains("\"action\""))
        assertTrue(ScreenGuide.system(NexusMode.GUIDE).contains("Non mettere \"action\""))
    }

    private val screen = listOf(
        ScreenElement(1, "pulsante", "Wi-Fi", 0.1f, 0.30f, 0.9f, 0.36f),
        ScreenElement(2, "campo", "Cerca", 0.1f, 0.05f, 0.9f, 0.10f),
        ScreenElement(3, "pulsante", "Invia", 0.8f, 0.90f, 0.95f, 0.95f),
    )

    @Test
    fun `il modello indica l'elemento col numero e il riquadro viene dall'elenco`() {
        val reply = guide.parse(
            """{"say":"Apro il Wi-Fi","marks":[{"type":"box","element":1}],"action":{"type":"tap","element":"1"}}""",
            NexusMode.AUTO,
            screen,
        )
        val action = reply.action!!
        assertEquals(1, action.element)
        assertEquals("Wi-Fi", action.label)
        assertEquals(0.5f, action.target!!.centerX, 1e-4f)
        assertEquals(0.33f, action.target!!.centerY, 1e-4f)
        assertEquals(MarkShape.BOX, reply.marks.single().shape)
        assertFalse(reply.sensitive)
    }

    @Test
    fun `un numero che non esiste non diventa un tocco a caso`() {
        assertNull(guide.parse("""{"say":"x","action":{"type":"tap","element":99}}""", NexusMode.AUTO, screen).action)
    }

    @Test
    fun `scrivere nel campo indicato col numero`() {
        val action = guide.parse(
            """{"say":"Cerco","action":{"type":"type","element":2,"text":"meteo","submit":true}}""",
            NexusMode.ASK,
            screen,
        ).action!!
        assertEquals(ActType.TYPE, action.type)
        assertEquals(2, action.element)
        assertTrue(action.submit)
    }

    @Test
    fun `il nome del pulsante basta a rendere delicata una mossa`() {
        val reply = guide.parse(
            """{"say":"Mando","action":{"type":"tap","element":3},"sensitive":false}""",
            NexusMode.AUTO,
            screen,
        )
        assertTrue(reply.sensitive)
        listOf("Invia", "Paga ora", "Acquista", "Elimina chat", "Post", "Place order").forEach { assertTrue(it, Sensitive.matches(it)) }
        listOf("Wi-Fi", "Impostazioni", "Ordina per data", "Posta", "Postazione").forEach { assertFalse(it, Sensitive.matches(it)) }
    }

    @Test
    fun `l'impronta cambia se cambia lo schermo o lo stato di un interruttore`() {
        val before = ScreenElement.fingerprint(screen)
        assertEquals(before, ScreenElement.fingerprint(screen.map { it.copy() }))
        val toggled = screen.map { if (it.id == 1) it.copy(role = "interruttore acceso") else it }
        assertTrue(before != ScreenElement.fingerprint(toggled))
        assertNull(ScreenElement.fingerprint(emptyList()))
        assertEquals("[1] pulsante «Wi-Fi» [100,300,900,360]", screen[0].line())
    }

    @Test
    fun `comandi al volo solo quando sono tutta la frase`() {
        assertEquals(Quick.STOP, QuickCommands.match("Stop!"))
        assertEquals(Quick.STOP, QuickCommands.match("Nexus, fermati"))
        assertEquals(Quick.BACK, QuickCommands.match("torna indietro per favore"))
        assertEquals(Quick.HOME, QuickCommands.match("Vai alla Home"))
        assertEquals(Quick.SCROLL_DOWN, QuickCommands.match("scorri giù"))
        assertEquals(Quick.SCROLL_DOWN, QuickCommands.match("scorri giu"))
        assertEquals(Quick.SCROLL_UP, QuickCommands.match("Scroll up"))
        assertEquals(Quick.CLOSE, QuickCommands.match("chiudi NEXUS"))
        assertNull(QuickCommands.match("torna indietro e apri le impostazioni"))
        assertNull(QuickCommands.match("come attivo il wi-fi"))
        assertNull(QuickCommands.match("chiudi"))
        assertNull(QuickCommands.match(""))
    }
}
