package io.github.setheclark.intellij.image

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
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

    private val cacheRoot: Path = Files.createTempDirectory("image-cache-test")
    private val cacheDirectory: Path = cacheRoot.resolve("image-cache")

    override fun tearDown() {
        try {
            server.stop(0)
            cacheRoot.toFile().deleteRecursively()
        } finally {
            super.tearDown()
        }
    }

    private fun service(persist: Boolean = false, maxAgeMillis: Long = DAY_MILLIS) = ImageLoadingService(
        ImageCacheConfig(
            directory = cacheDirectory,
            persist = persist,
            maxSizeBytes = 10L * 1024 * 1024,
            maxAgeMillis = maxAgeMillis,
        ),
    )

    private val credentials = mapOf("Authorization" to "Bearer SECRET", "Cookie" to "session=1", "Accept" to "image/webp")

    fun testLoadsAndDecodesTheImage() = runBlocking<Unit> {
        val result = service().load("http://127.0.0.1:$port/img.png", credentials)

        assertTrue("expected a loaded image, got $result", result is ImageLoadResult.Loaded)
        result as ImageLoadResult.Loaded
        assertEquals(40, result.width)
        assertEquals(30, result.height)
    }

    fun testTheDownloadedBytesAreKeptForCopyAndSaveWithoutAskingTheServerAgain() = runBlocking<Unit> {
        val service = service()
        val url = "http://127.0.0.1:$port/img.png"
        service.load(url, credentials)

        val bytes = service.bytes(url, credentials)

        assertTrue(bytes.contentEquals(png))
        assertEquals(1, imageHits.get())
    }

    fun testAGifLoadsAsAStillImage() = runBlocking<Unit> {
        val gif = ByteArrayOutputStream().also {
            ImageIO.write(BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB), "gif", it)
        }.toByteArray()
        server.createContext("/anim.gif") { ex ->
            ex.responseHeaders.add("Content-Type", "image/gif")
            ex.sendResponseHeaders(200, gif.size.toLong())
            ex.responseBody.use { it.write(gif) }
        }

        val result = service().load("http://127.0.0.1:$port/anim.gif", credentials)

        assertTrue("expected a loaded image, got $result", result is ImageLoadResult.Loaded)
        assertEquals(20, (result as ImageLoadResult.Loaded).width)
    }

    fun testAnErrorStatusIsReportedWithItsCode() = runBlocking<Unit> {
        val result = service().load("http://127.0.0.1:$port/missing.png", credentials)

        assertEquals(ImageLoadResult.Failed(ImageLoadResult.Reason.Http(404)), result)
    }

    fun testBytesThatAreNotAnImageFailInsteadOfShowingNothing() = runBlocking<Unit> {
        val result = service().load("http://127.0.0.1:$port/not-an-image.png", credentials)

        assertTrue("expected a failure, got $result", result is ImageLoadResult.Failed)
    }

    fun testCredentialsAreNotSentToAnotherHostAfterARedirect() = runBlocking<Unit> {
        val result = service().load("http://127.0.0.1:$port/to-other-host", credentials)

        assertTrue(result is ImageLoadResult.Loaded)
        val seen = seenAtFinal.single()
        assertNull(seen["Authorization"])
        assertNull(seen["Cookie"])
        assertEquals("other headers still replay", "image/webp", seen["Accept"])
    }

    fun testCredentialsAreKeptWhenTheRedirectStaysOnTheSameHost() = runBlocking<Unit> {
        val result = service().load("http://127.0.0.1:$port/to-same-host", credentials)

        assertTrue(result is ImageLoadResult.Loaded)
        val seen = seenAtFinal.single()
        assertEquals("Bearer SECRET", seen["Authorization"])
        assertEquals("session=1", seen["Cookie"])
    }

    fun testAnImageIsCachedOnDiskAcrossRestartsAndServedWithoutTheNetwork() = runBlocking<Unit> {
        val url = "http://127.0.0.1:$port/img.png"
        service(persist = true).load(url, credentials)

        val afterRestart = service(persist = true)
        val cached = afterRestart.cachedImage(url)

        assertNotNull("the image should come from the disk cache", cached)
        assertEquals(40, cached!!.width)
        assertEquals(1, imageHits.get())
        assertEquals(png.size.toLong(), afterRestart.downloadedSize(url))
        assertTrue(afterRestart.bytes(url, credentials)!!.contentEquals(png))
        assertEquals("Copy and Save need no download either", 1, imageHits.get())
    }

    fun testWithPersistenceOffNothingIsWrittenToDiskAndARestartDownloadsAgain() = runBlocking<Unit> {
        val url = "http://127.0.0.1:$port/img.png"
        val first = service(persist = false)
        first.load(url, credentials)
        assertNotNull("kept in memory while the IDE runs", first.cachedImage(url))
        assertEquals(png.size.toLong(), first.downloadedSize(url))

        assertNull(service(persist = false).cachedImage(url))

        assertFalse("no image bytes touch the disk", Files.exists(cacheDirectory))
        assertFalse(Files.exists(cacheRoot.resolve("image-cache.index")))
    }

    fun testLookingUpACachedImageNeverGoesToTheNetwork() = runBlocking<Unit> {
        val cached = service(persist = true).cachedImage("http://127.0.0.1:$port/img.png")

        assertNull(cached)
        assertEquals(0, imageHits.get())
    }

    fun testImagesDownloadedLongerAgoThanTheMaximumAgeAreDroppedAtStartup() = runBlocking<Unit> {
        val url = "http://127.0.0.1:$port/img.png"
        val other = "http://127.0.0.1:$port/other.png"
        server.createContext("/other.png") { ex -> sendPng(ex, countHit = false) }
        val first = service(persist = true)
        first.load(url, credentials)
        first.load(other, credentials)
        val index = ImageCacheIndex(cacheRoot.resolve("image-cache.index"))
        index.rewrite(index.read().mapValues { (u, time) -> if (u == url) time - 2 * DAY_MILLIS else time })

        val afterRestart = service(persist = true, maxAgeMillis = DAY_MILLIS)

        assertNull("expired", afterRestart.cachedImage(url))
        assertNotNull("recent", afterRestart.cachedImage(other))
        assertEquals(setOf(other), index.read().keys)
    }

    fun testClearingTheCacheForgetsImagesInMemoryAndOnDisk() = runBlocking<Unit> {
        val url = "http://127.0.0.1:$port/img.png"
        val first = service(persist = true)
        first.load(url, credentials)

        first.clearCache()

        assertNull(first.cachedImage(url))
        assertNull(service(persist = true).cachedImage(url))
    }

    private companion object {
        const val DAY_MILLIS = 24L * 60 * 60 * 1000
    }
}
