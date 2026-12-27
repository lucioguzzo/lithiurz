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

    private val snapseed = listOf(
        ScreenElement(3, "pulsante", "Stili", 0.05f, 0.90f, 0.30f, 0.98f),
        ScreenElement(8, "pulsante", "Strumenti", 0.35f, 0.90f, 0.65f, 0.98f),
        ScreenElement(9, "pulsante", "Esporta", 0.70f, 0.90f, 0.95f, 0.98f),
    )

    private fun tapOf(raw: String, mode: NexusMode = NexusMode.AUTO) = guide.parse(raw, mode, snapseed).action

    @Test
    fun `la mossa si capisce anche scritta in forme diverse`() {
        val forms = listOf(
            """{"say":"Apro Strumenti","action":{"type":"tap","element":8}}""",
            """{"say":"Apro Strumenti","action":{"type":"tap","id":8}}""",
            """{"say":"Apro Strumenti","action":{"type":"click","element_id":"8"}}""",
            """{"say":"Apro Strumenti","action":{"action":"tap","target":"n.8"}}""",
            """{"say":"Apro Strumenti","action":{"type":"tap","element":"#8"}}""",
            """{"say":"Apro Strumenti","action":{"type":"tap","element":[8]}}""",
            """{"say":"Apro Strumenti","action":"tap 8"}""",
            """{"say":"Apro Strumenti","action":"tap(element=8)"}""",
            """{"say":"Apro Strumenti","actions":[{"type":"tap","element":8},{"type":"tap","element":9}]}""",
            """{"say":"Apro Strumenti","action":{"type":"tap","label":"Strumenti"}}""",
            """{"say":"Apro Strumenti","action":{"type":"tap","target":"Strumenti"}}""",
            """{"say":"Apro Strumenti","action":"tocca Strumenti"}""",
        )
        forms.forEach { raw ->
            val action = tapOf(raw)
            assertNotNull(raw, action)
            assertEquals(raw, ActType.TAP, action!!.type)
            assertEquals(raw, 8, action.element)
            assertEquals(raw, 0.5f, action.target!!.centerX, 1e-4f)
        }
    }

    @Test
    fun `scorrere, scrivere e aprire app anche coi nomi alternativi`() {
        assertEquals("up", tapOf("""{"say":"s","action":{"type":"scroll_up"}}""")!!.direction)
        assertEquals("down", tapOf("""{"say":"s","action":"scroll down"}""")!!.direction)
        // Il dito che va a sinistra porta in vista il contenuto a destra.
        assertEquals("right", tapOf("""{"say":"s","action":{"type":"swipe","direction":"sinistra"}}""")!!.direction)
        assertEquals("left", tapOf("""{"say":"s","action":{"type":"scroll","direction":"sinistra"}}""")!!.direction)
        val typed = tapOf("""{"say":"s","action":"type \"gatti neri\""}""")!!
        assertEquals(ActType.TYPE, typed.type)
        assertEquals("gatti neri", typed.text)
        assertEquals("Snapseed", tapOf("""{"say":"s","action":{"type":"launch_app","name":"Snapseed"}}""")!!.app)
        assertEquals("Snapseed", tapOf("""{"say":"s","action":"open Snapseed"}""")!!.app)
        assertEquals(ActType.BACK, tapOf("""{"say":"s","action":"back"}""")!!.type)
    }

    @Test
    fun `numeri inesistenti o mosse vuote non diventano tocchi a caso`() {
        assertNull(tapOf("""{"say":"s","action":{"type":"tap","element":42}}"""))
        assertNull(tapOf("""{"say":"s","action":"tap 42"}"""))
        assertNull(tapOf("""{"say":"Quale foto?","action":null,"done":false}"""))
        assertNull(tapOf("""{"say":"s","action":"none"}"""))
        assertNull(tapOf("""{"say":"s","action":{"type":"vola"}}"""))
        // In modalità «indica e basta» niente mosse, in nessuna forma.
        assertNull(tapOf("""{"say":"s","action":"tap 8"}""", NexusMode.GUIDE))
    }

    @Test
    fun `la risposta grezza resta per il registro dei passi`() {
        val raw = """{"say":"Apro Strumenti","action":{"type":"tap","element":8}}"""
        assertEquals(raw, guide.parse(raw, NexusMode.AUTO, snapseed).raw)
    }

    @Test
    fun `l'obiettivo tiene la prima richiesta e le aggiunte`() {
        assertEquals(
            "apri Snapseed e metti una foto in bianco e nero. Poi l'utente ha aggiunto: «la prima foto»",
            ScreenGuide.goalOf(listOf("apri Snapseed e metti una foto in bianco e nero", "la prima foto.")),
        )
        assertEquals("", ScreenGuide.goalOf(emptyList()))
        assertTrue(ScreenGuide.refinement("usa Effetti", "x").contains("«usa Effetti»"))
    }

    @Test
    fun `il sì e il no a voce per la mossa in attesa`() {
        listOf("sì", "Si!", "vai", "Fallo", "ok vai", "procedi per favore", "Nexus, sì", "va bene", "yes").forEach {
            assertTrue(it, QuickCommands.isYes(it))
        }
        listOf("no", "No grazie", "lo faccio io", "lascia stare").forEach { assertTrue(it, QuickCommands.isNo(it)) }
        assertFalse(QuickCommands.isYes("sì ma usa Effetti"))
        assertFalse(QuickCommands.isYes("apri la foto"))
        assertFalse(QuickCommands.isNo("non quella, la seconda"))
        assertEquals(Quick.MUTE, QuickCommands.match("smetti di ascoltare"))
        assertEquals(Quick.MUTE, QuickCommands.match("Nexus, smetti di ascoltare per favore"))
        assertEquals(Quick.STOP, QuickCommands.match("basta"))
    }

    @Test
    fun `nella cronologia la risposta resta in JSON, non in testo libero`() {
        val reply = guide.parse("""{"say":"Apro Chrome","action":{"type":"open_app","app":"Chrome"}}""", NexusMode.AUTO, snapseed)
        val memory = reply.memory()
        assertTrue(memory, memory.startsWith("{"))
        assertFalse(memory, memory.contains("[open_app"))
        assertNotNull(reply.raw, reply.action)
        // Quello che resta in memoria si rilegge come la stessa mossa.
        assertNotNull(memory, guide.parse(memory, NexusMode.AUTO, snapseed).action)
        assertEquals("Chrome", guide.parse(memory, NexusMode.AUTO, snapseed).action!!.app)
        val waiting = guide.parse("""{"say":"Quale foto?","action":null}""", NexusMode.AUTO, snapseed).memory()
        assertTrue(waiting, waiting.contains("\"action\":null"))
    }

    @Test
    fun `una risposta a parole con la mossa tra quadre si esegue lo stesso`() {
        val chrome = guide.parse("Sì, apro Chrome e cerco su Amazon l'hard disk da 2 TB. [open_app Chrome]", NexusMode.AUTO, snapseed)
        assertEquals(ActType.OPEN_APP, chrome.action!!.type)
        assertEquals("Chrome", chrome.action!!.app)
        assertFalse(chrome.say, chrome.say.contains("["))
        val tap = guide.parse("Tocco Strumenti. [tap \"Strumenti\"]", NexusMode.AUTO, snapseed)
        assertEquals(8, tap.action!!.element)
        // In «indica e basta» resta solo il testo.
        assertNull(guide.parse("Apro Chrome. [open_app Chrome]", NexusMode.GUIDE, snapseed).action)
    }

    @Test
    fun `si richiede la mossa quando l'ha annunciata senza metterla`() {
        fun check(raw: String) = guide.needsRepair(raw, guide.parse(raw, NexusMode.AUTO, snapseed), NexusMode.AUTO)
        assertTrue(check("Apro la terza foto della griglia."))
        assertTrue(check("""{"say":"Tocco il collegamento rapido Amazon.it per aprire il sito.","action":null}"""))
        assertFalse(check("""{"say":"Quale foto vuoi modificare?","action":null}"""))
        assertFalse(check("""{"say":"Fatto: la foto è in bianco e nero.","done":true}"""))
        assertFalse(check("""{"say":"Apro Strumenti","action":{"type":"tap","element":8}}"""))
        val raw = "Apro la terza foto."
        assertFalse(guide.needsRepair(raw, guide.parse(raw, NexusMode.GUIDE, snapseed), NexusMode.GUIDE))
    }

    @Test
    fun `da fermo risponde solo se lo si chiama per nome`() {
        listOf(
            "Ciao Nexus fai una cosa per me Apri Chrome",
            "Nexus, apri Snapseed",
            "ehi nexus cerca un hard disk",
            "Lexus apri le impostazioni",
            "next us apri chrome",
            "NEXUS: torna alla home",
        ).forEach { assertTrue(it, com.lucio.guzzobot.data.guide.WakeWord.calls(it)) }
        // Quello che si sente nella stanza (dal registro dei passi dell'utente) non lo chiama.
        listOf("grande solo per un compleanno", "sono un orologio", "mamma mamma", "programmi", "posso passare di qua ok", "il nexus del problema")
            .forEach { assertFalse(it, com.lucio.guzzobot.data.guide.WakeWord.calls(it)) }
    }

    @Test
    fun `«Nexus» da solo chiama, e il nome si toglie dalla richiesta`() {
        val wake = com.lucio.guzzobot.data.guide.WakeWord
        listOf("Nexus", "nexus.", "Ehi Nexus", "Ciao, Nexus!", "Next us").forEach { assertTrue(it, wake.only(it)) }
        listOf("Nexus ho capito", "Nexus apri WhatsApp", "mamma").forEach { assertFalse(it, wake.only(it)) }
        assertEquals("ho capito", wake.strip("Nexus ho capito"))
        assertEquals("apri WhatsApp", wake.strip("Ehi Nexus, apri WhatsApp"))
        assertEquals("apri Snapseed", wake.strip("Next us apri Snapseed"))
        assertEquals("apri Snapseed", wake.strip("apri Snapseed"))
        assertEquals("Nexus", wake.strip("Nexus"))
    }

    @Test
    fun `«ho capito» e «grazie» chiudono il discorso, «scrolla» scorre senza modello`() {
        listOf("ho capito", "Nexus ho capito", "Grazie!", "perfetto grazie", "ok").forEach { assertTrue(it, QuickCommands.isThanks(it)) }
        listOf("il primo", "apri WhatsApp", "ho capito male, riprova").forEach { assertFalse(it, QuickCommands.isThanks(it)) }
        listOf("scrolla le app", "Nexus scrolla", "scorri le app", "scrolla giù")
            .forEach { assertEquals(it, Quick.SCROLL_DOWN, QuickCommands.match(it)) }
        assertEquals(Quick.SCROLL_UP, QuickCommands.match("scrolla su"))
    }

    @Test
    fun `«apri il telefono» si apre da solo, una richiesta più lunga va al modello`() {
        assertEquals("telefono", QuickCommands.openTarget("Apri il telefono"))
        assertEquals("telefono", QuickCommands.openTarget("Nexus, apri l'app Telefono per favore"))
        assertEquals("whatsapp", QuickCommands.openTarget("avvia WhatsApp"))
        assertEquals("quarta foto", QuickCommands.openTarget("apri la quarta foto"))
        listOf(
            "Apri Whatsapp Manda un messaggio a Cristiano Iorio",
            "apri WhatsApp e scrivi a Cristiano",
            "apri Amazon in Chrome",
            "apri",
            "telefono",
        ).forEach { assertNull(it, QuickCommands.openTarget(it)) }
        val aliases = com.lucio.guzzobot.data.guide.AppAliases
        assertEquals(com.lucio.guzzobot.data.guide.SystemApp.PHONE, aliases.of("telefono"))
        assertEquals(com.lucio.guzzobot.data.guide.SystemApp.PHONE, aliases.of("Chiamate"))
        assertEquals(com.lucio.guzzobot.data.guide.SystemApp.CAMERA, aliases.of("fotocamera"))
        assertEquals(com.lucio.guzzobot.data.guide.SystemApp.EMAIL, aliases.of("e-mail"))
        assertNull(aliases.of("quarta foto"))
        assertNull(aliases.of("whatsapp"))
    }

    @Test
    fun `il drawer è una mossa a sé, e «swipe up» è il dito che sale`() {
        listOf("app_drawer", "drawer", "all_apps", "open_app_drawer")
            .forEach { assertEquals(it, ActType.APP_DRAWER, ScreenGuide.typeOf(it)) }
        val drawer = guide.parse("""{"say":"Apro il drawer.","action":{"type":"app_drawer"},"done":false}""", NexusMode.AUTO)
        assertEquals(ActType.APP_DRAWER, drawer.action?.type)
        assertTrue(drawer.memory().contains("app_drawer"))
        // «scroll up» mostra il contenuto più in alto; «swipe up» (dito che sale) quello più in basso.
        assertEquals("up", guide.parse("""{"say":"s","action":{"type":"scroll","direction":"up"}}""", NexusMode.AUTO).action?.direction)
        assertEquals("down", guide.parse("""{"say":"s","action":{"type":"swipe","direction":"up"}}""", NexusMode.AUTO).action?.direction)
        assertEquals("down", guide.parse("""{"say":"s","action":{"type":"swipe_up"}}""", NexusMode.AUTO).action?.direction)
        listOf("apri l'app drawer", "Nexus apri il drawer", "mostra tutte le app")
            .forEach { assertEquals(it, Quick.APPS, QuickCommands.match(it)) }
        assertTrue(ScreenGuide.system(NexusMode.AUTO).contains("app_drawer"))
        // Il nero dei video protetti (Prime Video) non è un'app bloccata.
        assertTrue(ScreenGuide.system(NexusMode.AUTO).contains("anti-copia"))
        assertTrue(ScreenGuide.system(NexusMode.GUIDE).contains("anti-copia"))
    }

    private val searchScreen = listOf(
        ScreenElement(5, "campo", "Cerca", 0.1f, 0.05f, 0.9f, 0.1f),
        ScreenElement(6, "pulsante", "Invia", 0.8f, 0.9f, 0.95f, 0.95f),
    )

    @Test
    fun `le mosse certe arrivano in then e si fanno di fila`() {
        val reply = guide.parse(
            """{"say":"Cerco","action":{"type":"tap","element":5,"label":"Cerca"},""" +
                """"then":[{"type":"type","text":"Mario","submit":true}],"done":false}""",
            NexusMode.AUTO,
            searchScreen,
        )
        assertEquals(ActType.TAP, reply.action!!.type)
        assertEquals(1, reply.then.size)
        assertEquals(ActType.TYPE, reply.then[0].type)
        assertEquals("Mario", reply.then[0].text)
        assertTrue(reply.memory().contains("\"then\""))
    }

    @Test
    fun `un elenco di azioni diventa prima mossa piu catena, al massimo cinque`() {
        val reply = guide.parse(
            """{"say":"x","actions":[{"type":"tap","element":5},{"type":"type","text":"a"},""" +
                """{"type":"scroll","direction":"down"},{"type":"back"},{"type":"wait"},{"type":"back"},""" +
                """{"type":"scroll","direction":"up"},{"type":"back"}]}""",
            NexusMode.AUTO,
            searchScreen,
        )
        assertEquals(ActType.TAP, reply.action!!.type)
        assertEquals(ScreenGuide.MAX_CHAIN, reply.then.size)
    }

    @Test
    fun `la catena si ferma ad aprire app e a mosse delicate`() {
        val open = guide.parse(
            """{"say":"x","action":{"type":"back"},"then":[{"type":"open_app","app":"Chrome"},{"type":"back"}]}""",
            NexusMode.AUTO,
        )
        assertTrue(open.then.isEmpty())
        val send = guide.parse(
            """{"say":"x","action":{"type":"type","text":"ciao","element":5},"then":[{"type":"tap","element":6,"label":"Invia"}]}""",
            NexusMode.AUTO,
            searchScreen,
        )
        assertTrue("toccare Invia va confermato in un turno suo", send.then.isEmpty())
        val sensitive = guide.parse(
            """{"say":"x","action":{"type":"tap","element":5},"sensitive":true,"then":[{"type":"back"}]}""",
            NexusMode.AUTO,
            searchScreen,
        )
        assertTrue(sensitive.then.isEmpty())
    }

    @Test
    fun `senza poter agire la catena non c'e`() {
        val reply = guide.parse(
            """{"say":"x","action":{"type":"tap","element":5},"then":[{"type":"back"}]}""",
            NexusMode.GUIDE,
            searchScreen,
        )
        assertNull(reply.action)
        assertTrue(reply.then.isEmpty())
    }

    @Test
    fun `il seguito elenca tutte le mosse fatte`() {
        val text = ScreenGuide.continuation(
            listOf(GuideAction(ActType.TAP, label = "Cerca"), GuideAction(ActType.TYPE, text = "Mario", submit = true)),
            "cerca Mario",
        )
        assertTrue(text, text.contains("tap \"Cerca\", poi type \"Mario\" + invio"))
    }

    @Test
    fun `una domanda a compito in corso ha risposta e il lavoro continua`() {
        val text = ScreenGuide.refinement("quanto manca?", "manda un messaggio")
        assertTrue(text.contains("domanda"))
        assertTrue(text.contains("non ferma il lavoro"))
    }

    @Test
    fun `il ritmo predefinito e veloce e si cambia a voce`() {
        assertEquals(com.lucio.guzzobot.data.guide.NexusPace.FAST, com.lucio.guzzobot.data.guide.NexusPace.of(null))
        assertEquals(com.lucio.guzzobot.data.guide.NexusPace.FAST, com.lucio.guzzobot.data.guide.NexusPace.FAST.faster())
        assertEquals(com.lucio.guzzobot.data.guide.NexusPace.NORMAL, com.lucio.guzzobot.data.guide.NexusPace.FAST.slower())
        assertEquals(com.lucio.guzzobot.data.guide.NexusPace.SLOW, com.lucio.guzzobot.data.guide.NexusPace.SLOW.slower())
        assertFalse(com.lucio.guzzobot.data.guide.NexusPace.SLOW.silent)
        assertEquals(Quick.FASTER, QuickCommands.match("Nexus, più veloce"))
        assertEquals(Quick.FASTER, QuickCommands.match("sbrigati"))
        assertEquals(Quick.SLOWER, QuickCommands.match("rallenta per favore"))
        assertEquals(Quick.SLOWER, QuickCommands.match("vai più piano"))
        assertNull(QuickCommands.match("vai più veloce su Google Maps e cerca Roma"))
    }

    @Test
    fun `la velocita dei modelli si capisce dal nome`() {
        val speed = com.lucio.guzzobot.data.model.ModelSpeed
        assertEquals(com.lucio.guzzobot.data.model.ModelSpeed.FAST, speed.of("gemini-3.8-flash"))
        assertEquals(com.lucio.guzzobot.data.model.ModelSpeed.FAST, speed.of("gpt-5-mini"))
        assertEquals(com.lucio.guzzobot.data.model.ModelSpeed.FAST, speed.of("deepseek-v4.1-flash"))
        assertEquals(com.lucio.guzzobot.data.model.ModelSpeed.SLOW, speed.of("deepseek-v4-pro"))
        assertEquals(com.lucio.guzzobot.data.model.ModelSpeed.SLOW, speed.of("o3"))
        assertEquals(com.lucio.guzzobot.data.model.ModelSpeed.SLOW, speed.of("openai/o4"))
        assertEquals(com.lucio.guzzobot.data.model.ModelSpeed.SLOW, speed.of("qwen3-vl-235b-thinking"))
        assertNull(speed.of("gpt-4o"))
    }

    @Test
    fun `il prompt chiede poche parole mentre lavora e spiega then`() {
        val prompt = ScreenGuide.system(NexusMode.AUTO)
        assertTrue(prompt.contains("\"then\""))
        assertTrue(prompt.contains("non legge \"say\""))
    }

    @Test
    fun `a musica avviata il compito e finito`() {
        assertTrue(ScreenGuide.system(NexusMode.AUTO).contains("riproduzione è avviata"))
    }

    @Test
    fun `la parola Nexus ha le sue varianti e la sensibilita cambia la soglia`() {
        val kw = com.lucio.guzzobot.data.guide.WakeKeywords
        val normal = kw.keywords("normal")
        assertEquals(kw.variants.size, normal.split("/").size)
        assertTrue(normal.split("/").all { it.endsWith("@NEXUS") && it.contains("#0.2") })
        assertTrue(kw.threshold("high") < kw.threshold("normal"))
        assertTrue(kw.threshold("low") > kw.threshold("normal"))
        assertTrue(kw.variants.first() == "▁NE X US")
    }

    @Test
    fun `i pezzi delle varianti esistono nel vocabolario del modello`() {
        val tokens = java.io.File("src/main/assets/kws/tokens.txt").readLines()
            .map { it.substringBeforeLast(' ') }.toSet()
        com.lucio.guzzobot.data.guide.WakeKeywords.variants.forEach { variant ->
            variant.split(' ').forEach { piece -> assertTrue("$piece non è nel vocabolario", piece in tokens) }
        }
    }

    @Test
    fun `draw legge i tratti in millesimi e li porta in frazioni`() {
        val raw = """{"say":"Disegno","action":{"type":"draw","strokes":[[[100,200],[300,400],[500,200]],[[10,10],[20,20]]]},"done":false}"""
        val reply = guide.parse(raw, NexusMode.AUTO)
        val action = reply.action!!
        assertEquals(ActType.DRAW, action.type)
        assertEquals(2, action.strokes.size)
        assertEquals(0.1f, action.strokes[0][0].x, 0.001f)
        assertEquals(0.4f, action.strokes[0][1].y, 0.001f)
        assertEquals("draw 2 tratti", action.summary())
    }

    @Test
    fun `draw accetta un tratto solo, i punti come oggetti e il trascinamento`() {
        val single = guide.parse("""{"say":"x","action":{"type":"disegna","points":[[100,100],[900,900]]}}""", NexusMode.AUTO)
        assertEquals(1, single.action!!.strokes.size)
        val flat = guide.parse("""{"say":"x","action":{"type":"draw","strokes":[[100,100],[200,300],[400,500]]}}""", NexusMode.AUTO)
        assertEquals(1, flat.action!!.strokes.size)
        assertEquals(3, flat.action!!.strokes[0].size)
        val objects = guide.parse("""{"say":"x","action":{"type":"draw","strokes":[[{"x":100,"y":100},{"x":500,"y":500}]]}}""", NexusMode.AUTO)
        assertEquals(2, objects.action!!.strokes[0].size)
        val drag = guide.parse("""{"say":"x","action":{"type":"drag","from":[100,500],"to":[900,500]}}""", NexusMode.AUTO)
        assertEquals(ActType.DRAW, drag.action!!.type)
        assertEquals(0.9f, drag.action!!.strokes[0][1].x, 0.001f)
    }

    @Test
    fun `draw senza tratti validi non e una mossa, e si concatena in then`() {
        val empty = guide.parse("""{"say":"x","action":{"type":"draw","strokes":[[[100,100]]]}}""", NexusMode.AUTO)
        assertEquals(null, empty.action)
        val chained = guide.parse(
            """{"say":"x","action":{"type":"draw","strokes":[[[1,1],[500,500]]]},"then":[{"type":"draw","strokes":[[[600,600],[700,700]]]}]}""",
            NexusMode.AUTO,
        )
        assertEquals(1, chained.then.size)
        assertEquals(ActType.DRAW, chained.then.first().type)
    }

    @Test
    fun `le domande i si e i rumori non si accumulano nell obiettivo`() {
        assertFalse(ScreenGuide.addsToGoal("sì"))
        assertFalse(ScreenGuide.addsToGoal("continua"))
        assertFalse(ScreenGuide.addsToGoal("13:15"))
        assertFalse(ScreenGuide.addsToGoal("perché vuoi solo toccare e non tracciare"))
        assertFalse(ScreenGuide.addsToGoal("come mai ci metti tanto?"))
        assertTrue(ScreenGuide.addsToGoal("disegnami un gatto però fallo con un programma di disegno"))
        assertTrue(ScreenGuide.addsToGoal("usa il colore rosso"))
    }

    @Test
    fun `un tocco senza dove toccare si fa richiedere`() {
        val raw = """{"say":"Scelgo la tela 1:1","action":{"type":"tap","label":"1:1 (2K) 2048 x 2048"},"done":false}"""
        val reply = guide.parse(raw, NexusMode.AUTO)
        assertEquals(null, reply.action)
        assertTrue(guide.needsRepair(raw, reply, NexusMode.AUTO))
    }
}
