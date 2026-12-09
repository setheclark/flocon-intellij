package io.github.setheclark.intellij.image

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO

/** The image fetch against a real local HTTP server, on the IDE's own HTTP stack. */
class ImageLoadingServiceTest : BasePlatformTestCase() {

    private lateinit var server: HttpServer
    private val port get() = server.address.port
    private val imageHits = AtomicInteger()
    private val seenAtFinal = CopyOnWriteArrayList<Map<String, String?>>()
    private val png: ByteArray = ByteArrayOutputStream().also {
        val image = BufferedImage(40, 30, BufferedImage.TYPE_INT_ARGB)
        image.createGraphics().apply {
            color = Color.RED
            fillRect(0, 0, 40, 30)
            dispose()
        }
        ImageIO.write(image, "png", it)
    }.toByteArray()

    override fun setUp() {
        super.setUp()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/img.png") { ex -> sendPng(ex, countHit = true) }
        server.createContext("/missing.png") { ex ->
            ex.sendResponseHeaders(404, -1)
            ex.close()
        }
        server.createContext("/not-an-image.png") { ex ->
            val body = "<html>nope</html>".toByteArray()
            ex.responseHeaders.add("Content-Type", "image/png")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        // "localhost" and "127.0.0.1" are the same machine but different hosts.
        server.createContext("/to-other-host") { ex -> redirect(ex, "http://localhost:$port/final.png") }
        server.createContext("/to-same-host") { ex -> redirect(ex, "http://127.0.0.1:$port/final.png") }
        server.createContext("/final.png") { ex ->
            seenAtFinal += mapOf(
                "Authorization" to ex.requestHeaders.getFirst("Authorization"),
                "Cookie" to ex.requestHeaders.getFirst("Cookie"),
                "Accept" to ex.requestHeaders.getFirst("Accept"),
            )
            sendPng(ex, countHit = false)
        }
        server.start()
    }

    override fun tearDown() {
        try {
            server.stop(0)
        } finally {
            super.tearDown()
        }
    }

    private fun sendPng(ex: HttpExchange, countHit: Boolean) {
        if (countHit) imageHits.incrementAndGet()
        ex.responseHeaders.add("Content-Type", "image/png")
        ex.sendResponseHeaders(200, png.size.toLong())
        ex.responseBody.use { it.write(png) }
    }

    private fun redirect(ex: HttpExchange, location: String) {
        ex.responseHeaders.add("Location", location)
        ex.sendResponseHeaders(302, -1)
        ex.close()
    }

    private val credentials = mapOf("Authorization" to "Bearer SECRET", "Cookie" to "session=1", "Accept" to "image/webp")

    fun testLoadsAndDecodesTheImage() = runBlocking<Unit> {
        val result = ImageLoadingService().load("http://127.0.0.1:$port/img.png", credentials)

        assertTrue("expected a loaded image, got $result", result is ImageLoadResult.Loaded)
        result as ImageLoadResult.Loaded
        assertEquals(40, result.width)
        assertEquals(30, result.height)
    }

    fun testTheDownloadedBytesAreKeptForCopyAndSaveWithoutAskingTheServerAgain() = runBlocking<Unit> {
        val service = ImageLoadingService()
        val url = "http://127.0.0.1:$port/img.png"
        service.load(url, credentials)

        val bytes = service.bytes(url, credentials)

        assertTrue(bytes.contentEquals(png))
        assertEquals(1, imageHits.get())
    }

    fun testAnErrorStatusIsReportedWithItsCode() = runBlocking<Unit> {
        val result = ImageLoadingService().load("http://127.0.0.1:$port/missing.png", credentials)

        assertEquals(ImageLoadResult.Failed(ImageLoadResult.Reason.Http(404)), result)
    }

    fun testBytesThatAreNotAnImageFailInsteadOfShowingNothing() = runBlocking<Unit> {
        val result = ImageLoadingService().load("http://127.0.0.1:$port/not-an-image.png", credentials)

        assertTrue("expected a failure, got $result", result is ImageLoadResult.Failed)
    }

    fun testCredentialsAreNotSentToAnotherHostAfterARedirect() = runBlocking<Unit> {
        val result = ImageLoadingService().load("http://127.0.0.1:$port/to-other-host", credentials)

        assertTrue(result is ImageLoadResult.Loaded)
        val seen = seenAtFinal.single()
        assertNull(seen["Authorization"])
        assertNull(seen["Cookie"])
        assertEquals("other headers still replay", "image/webp", seen["Accept"])
    }

    fun testCredentialsAreKeptWhenTheRedirectStaysOnTheSameHost() = runBlocking<Unit> {
        val result = ImageLoadingService().load("http://127.0.0.1:$port/to-same-host", credentials)

        assertTrue(result is ImageLoadResult.Loaded)
        val seen = seenAtFinal.single()
        assertEquals("Bearer SECRET", seen["Authorization"])
        assertEquals("session=1", seen["Cookie"])
    }
}
