package com.lucio.guzzobot

import com.lucio.guzzobot.data.web.WebPage
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.InetAddress

class WebPageTest {

    private lateinit var server: MockWebServer

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() = server.shutdown()

    private fun html(body: String) = MockResponse()
        .setHeader("Content-Type", "text/html; charset=utf-8")
        .setBody(body)

    @Test
    fun `della pagina resta il testo, senza script menu e piè di pagina`() = runBlocking {
        server.enqueue(
            html(
                """
                <html><head><title>Notizia del giorno</title><style>p{color:red}</style></head>
                <body>
                  <nav><a href="/home">Home</a> Menu principale</nav>
                  <header>Testata del sito</header>
                  <article>
                    <h1>Il titolo vero</h1>
                    <p>Primo paragrafo con un <a href="/altro">link utile</a>.</p>
                    <script>var tracker = "segreto";</script>
                    <ul><li>uno</li><li>due</li></ul>
                  </article>
                  <footer>Copyright e cookie</footer>
                </body></html>
                """.trimIndent(),
            ),
        )
        val read = WebPage(allowPrivate = true).read(server.url("/pagina").toString())

        assertEquals("Notizia del giorno", read.title)
        assertTrue(read.text, read.text.contains("# Il titolo vero"))
        assertTrue(read.text.contains("Primo paragrafo con un link utile."))
        assertTrue(read.text.contains("- uno"))
        assertTrue(read.text.contains("- due"))
        listOf("tracker", "Menu principale", "Testata", "Copyright", "color:red").forEach {
            assertFalse("«$it» non doveva esserci", read.text.contains(it))
        }
        // I link diventano assoluti, così il modello li può aprire.
        assertEquals("link utile" to server.url("/altro").toString(), read.links.single())
    }

    @Test
    fun `una homepage con molte notizie le tiene tutte, non solo la prima`() {
        val page = WebPage.html(
            """
            <html><body><main>
              <article><h2>Prima notizia</h2><p>uno</p></article>
              <article><h2>Seconda notizia</h2><p>due</p></article>
              <article><h2>Terza notizia</h2><p>tre</p></article>
            </main></body></html>
            """.trimIndent(),
            "https://giornale.it/",
        )
        listOf("Prima notizia", "Seconda notizia", "Terza notizia").forEach {
            assertTrue(page.text, page.text.contains(it))
        }
    }

    @Test
    fun `un contenitore quasi vuoto non è il contenuto principale`() {
        val page = WebPage.html(
            "<html><body><main><p>Cookie?</p></main><div><p>${"Testo vero. ".repeat(40)}</p></div></body></html>",
            "https://x.it/",
        )
        assertTrue(page.text.contains("Testo vero."))
    }

    @Test
    fun `il testo semplice passa così com'è`() = runBlocking {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/plain").setBody("riga uno\n\n\n\nriga due"))
        val read = WebPage(allowPrivate = true).read(server.url("/a.txt").toString())
        assertEquals("riga uno\n\nriga due", read.text)
    }

    @Test
    fun `un'immagine non si legge, e lo dice`() {
        server.enqueue(MockResponse().setHeader("Content-Type", "image/png").setBody("PNG"))
        val error = failure { WebPage(allowPrivate = true).read(server.url("/foto.png").toString()) }
        assertTrue(error.message!!, error.message!!.contains("non è testo"))
    }

    @Test
    fun `una pagina che non c'è riporta il codice`() {
        server.enqueue(MockResponse().setResponseCode(404))
        val error = failure { WebPage(allowPrivate = true).read(server.url("/manca").toString()) }
        assertTrue(error.message!!.contains("404"))
    }

    @Test
    fun `la rete di casa non si apre`() {
        server.enqueue(html("<p>pannello del router</p>"))
        val error = failure { WebPage().read(server.url("/admin").toString()) }
        assertTrue(error.message!!, error.message!!.contains("rete locale"))
        assertEquals("La richiesta non deve nemmeno partire", 0, server.requestCount)
    }

    @Test
    fun `nemmeno passando da un reindirizzamento`() {
        // Una pagina pubblica che rimanda a un indirizzo locale: il controllo
        // avviene sull'indirizzo a cui ci si collega davvero, a ogni salto.
        val inside = server.url("/router").toString()
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", inside))
        val error = failure { WebPage().read(server.url("/pubblica").toString()) }
        assertTrue(error.message!!.contains("rete locale"))
    }

    @Test
    fun `gli indirizzi accettati`() {
        assertEquals("https://esempio.it/pagina", WebPage.normalize("esempio.it/pagina"))
        assertEquals("http://esempio.it/", WebPage.normalize(" http://esempio.it "))
        assertEquals("https://esempio.it:8080/", WebPage.normalize("esempio.it:8080"))
        assertNull(WebPage.normalize("file:///sdcard/segreti.txt"))
        assertNull(WebPage.normalize("javascript:alert(1)"))
        assertNull(WebPage.normalize("content://contatti"))
        assertNull(WebPage.normalize(""))
    }

    @Test
    fun `quali indirizzi sono della rete locale`() {
        listOf("127.0.0.1", "10.0.0.1", "192.168.1.1", "172.16.5.4", "169.254.1.1", "100.64.0.1", "0.0.0.0", "::1", "fd00::1")
            .forEach { assertTrue(it, WebPage.isPrivate(InetAddress.getByName(it))) }
        listOf("8.8.8.8", "151.101.1.69", "2a00:1450:4002:402::200e")
            .forEach { assertFalse(it, WebPage.isPrivate(InetAddress.getByName(it))) }
    }

    private fun failure(block: suspend () -> Unit): Throwable = try {
        runBlocking { block() }
        fail("Doveva fallire")
        throw IllegalStateException()
    } catch (error: IOException) {
        error
    }
}
