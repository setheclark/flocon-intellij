package io.github.setheclark.intellij.image

import io.kotest.matchers.shouldBe
import org.junit.Test

class ImageFetchPolicyTest {

    @Test
    fun `transport headers are dropped whatever their case and the rest are replayed`() {
        val captured = mapOf(
            "Host" to "cdn.example.com",
            "connection" to "keep-alive",
            "CONTENT-LENGTH" to "0",
            "Transfer-Encoding" to "chunked",
            "Accept-Encoding" to "gzip",
            "Authorization" to "Bearer token",
            "Accept" to "image/webp",
            "User-Agent" to "okhttp",
        )

        ImageFetchPolicy.replayableHeaders(captured) shouldBe mapOf(
            "Authorization" to "Bearer token",
            "Accept" to "image/webp",
            "User-Agent" to "okhttp",
        )
    }

    @Test
    fun `credentials go only to the original host`() {
        val headers = mapOf("Authorization" to "Bearer token", "cookie" to "a=b", "Accept" to "image/*")

        ImageFetchPolicy.headersFor(headers, requestHost = "CDN.example.com", originHost = "cdn.example.com") shouldBe headers
        ImageFetchPolicy.headersFor(headers, requestHost = "evil.example.net", originHost = "cdn.example.com") shouldBe
            mapOf("Accept" to "image/*")
    }
}
