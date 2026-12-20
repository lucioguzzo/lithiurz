package com.lucio.guzzobot

import com.lucio.guzzobot.data.guide.MarkShape
import com.lucio.guzzobot.data.guide.ScreenGuide
import com.lucio.guzzobot.data.remote.ChatApi
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
