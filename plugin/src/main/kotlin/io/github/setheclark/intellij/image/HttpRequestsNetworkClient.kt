package io.github.setheclark.intellij.image

import coil3.Extras
import coil3.network.NetworkClient
import coil3.network.NetworkHeaders
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.network.NetworkResponseBody
import com.intellij.util.io.HttpRequests
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.BufferedSink
import okio.FileSystem
import okio.Path
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

/** A request that may only be answered from the cache: reaching the network client means the cache has no answer. */
internal val CacheOnly = Extras.Key(default = false)

internal class CacheMissException(url: String) : IOException("$url is not cached")

/**
 * Coil's network layer on the IDE's own [HttpRequests], so the IDE's proxy, proxy authentication and trusted
 * certificates apply. Credentials in the request headers are sent only to the host of the original URL, also
 * across redirects.
 */
class HttpRequestsNetworkClient(
    private val bytesStore: ImageBytesStore,
    private val onDownloaded: (url: String) -> Unit = {},
) : NetworkClient {

    override suspend fun <T> executeRequest(
        request: NetworkRequest,
        block: suspend (NetworkResponse) -> T,
    ): T {
        if (request.extras[CacheOnly] == true) throw CacheMissException(request.url)
        val originHost = URI(request.url).host.orEmpty()
        val requested = request.headers.asMap().mapValues { (_, values) -> values.joinToString(",") }
        val requestMillis = System.currentTimeMillis()

        val received = withContext(Dispatchers.IO) {
            HttpRequests.request(request.url)
                .throwStatusCodeException(false)
                // The tuner runs again for every redirect hop, with the connection's current URL.
                .tuner { connection ->
                    ImageFetchPolicy.headersFor(requested, connection.url.host.orEmpty(), originHost)
                        .forEach { (name, value) -> connection.setRequestProperty(name, value) }
                }
                .connect { http ->
                    val connection = http.connection as HttpURLConnection
                    val code = connection.responseCode
                    Received(
                        code = code,
                        headers = connection.headerFields.toNetworkHeaders(),
                        bytes = if (code < HTTP_ERROR_FLOOR) http.readBytes(null) else ByteArray(0),
                    )
                }
        }
        if (received.code < HTTP_ERROR_FLOOR) {
            bytesStore.put(request.url, received.bytes)
            onDownloaded(request.url)
        }

        val body = object : NetworkResponseBody {
            override suspend fun writeTo(sink: BufferedSink) {
                sink.write(received.bytes)
            }

            override suspend fun writeTo(fileSystem: FileSystem, path: Path) {
                fileSystem.write(path) { write(received.bytes) }
            }

            override fun close() = Unit
        }
        return block(
            NetworkResponse(
                code = received.code,
                requestMillis = requestMillis,
                responseMillis = System.currentTimeMillis(),
                headers = received.headers,
                body = body,
            ),
        )
    }

    private fun Map<String?, List<String>>.toNetworkHeaders(): NetworkHeaders = NetworkHeaders.Builder().apply {
        forEach { (name, values) -> if (name != null) values.forEach { add(name, it) } }
    }.build()

    private class Received(val code: Int, val headers: NetworkHeaders, val bytes: ByteArray)

    private companion object {
        const val HTTP_ERROR_FLOOR = 400
    }
}
