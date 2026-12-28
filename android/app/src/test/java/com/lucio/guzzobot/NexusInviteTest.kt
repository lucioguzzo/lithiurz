package com.lucio.guzzobot

import com.lucio.guzzobot.data.guide.NexusInvite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexusInviteTest {

    private val key = "sk-or-v1-" + "a1b2c3d4".repeat(8)

    @Test
    fun `il link riporta chiave e nome`() {
        val link = NexusInvite.link(key, "Lucio")!!
        assertTrue(link.startsWith("nexusapp://invite?d="))
        val invite = NexusInvite.read(link)!!
        assertEquals(key, invite.key)
        assertEquals("Lucio", invite.from)
    }

    @Test
    fun `il messaggio intero si legge come il link`() {
        val message = NexusInvite.message(key, "Lucio")!!
        assertTrue(NexusInvite.contains(message))
        assertTrue("Lucio" in message)
        assertEquals(key, NexusInvite.read("Inoltrato:\n$message\nciao")!!.key)
    }

    @Test
    fun `solo chiavi OpenRouter`() {
        assertNull(NexusInvite.link("sk-proj-abcdefghijklmnopqrstuvwxyz", "Lucio"))
        assertNull(NexusInvite.link("", "Lucio"))
        assertNotNull(NexusInvite.link("  $key  ", ""))
    }

    @Test
    fun `un invito rovinato o falso non passa`() {
        assertNull(NexusInvite.read("nexusapp://invite?d=AAAAAAAAAAAAAAAAAAAA"))
        assertNull(NexusInvite.read("ciao, niente invito qui"))
        assertNull(NexusInvite.read(null))
        // Un pacchetto ben fatto ma con una chiave che non è di OpenRouter.
        val fake = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"k":"sk-proj-abcdefghijklmnopqrstuvwxyz","f":"x"}""".toByteArray())
        assertNull(NexusInvite.read("nexusapp://invite?d=$fake"))
    }

    @Test
    fun `il nome arriva in una riga e corto`() {
        val invite = NexusInvite.read(NexusInvite.link(key, "Luc\nio\u0007 " + "x".repeat(100)))!!
        assertTrue('\n' !in invite.from && '\u0007' !in invite.from)
        assertTrue(invite.from.length <= NexusInvite.MAX_FROM)
        assertTrue(invite.from.startsWith("Luc io"))
    }
}
