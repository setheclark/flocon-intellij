@file:OptIn(ExperimentalCoilApi::class)

package io.github.setheclark.intellij.image

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.annotation.ExperimentalCoilApi
import coil3.disk.DiskCache
import coil3.network.CacheStrategy
import coil3.network.HttpException
import coil3.network.NetworkFetcher
import coil3.network.NetworkHeaders
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.network.httpHeaders
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.request.SuccessResult
import coil3.toBitmap
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import io.github.setheclark.intellij.settings.NetworkStorageSettingsState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okio.Path.Companion.toOkioPath
import java.nio.file.Files
import java.util.Comparator

/** What loading an image ended in. */
sealed interface ImageLoadResult {
    data class Loaded(val bitmap: ImageBitmap) : ImageLoadResult {
        val width: Int get() = bitmap.width
        val height: Int get() = bitmap.height
    }

    data class Failed(val reason: Reason) : ImageLoadResult

    sealed interface Reason {
        /** The server answered with an error status. */
        data class Http(val code: Int) : Reason

        /** Anything else: no connection, a certificate problem, or bytes that are not a supported image. */
        data class Other(val message: String) : Reason
    }
}

/**
 * Loads the images of image calls. The device never sends the pixels, so the IDE downloads the URL itself,
 * replaying the call's captured request headers (see [ImageFetchPolicy]).
 *
 * Downloaded images are cached in memory, and on disk unless history persistence is off (see [ImageCacheConfig]).
 * The cache serves an image whatever its cache headers say: the point is to inspect what the app loaded.
 */
@Service(Service.Level.APP)
class ImageLoadingService internal constructor(private val config: ImageCacheConfig) {

    constructor() : this(ImageCacheConfig.fromSettings(NetworkStorageSettingsState.getInstance().toSettings()))

    private val bytesStore = ImageBytesStore()

    private val index = if (config.persist) ImageCacheIndex(config.indexFile) else null

    private val imageLoader: ImageLoader by lazy { createLoader() }

    private val loadCount = MutableStateFlow(0)

    /** Counts the images loaded so far, so a list can look again for images that have become cached. */
    val loads: StateFlow<Int> = loadCount.asStateFlow()

    suspend fun load(url: String, capturedHeaders: Map<String, String>): ImageLoadResult =
        when (val result = imageLoader.execute(request(url, capturedHeaders))) {
            is SuccessResult -> {
                loadCount.update { it + 1 }
                ImageLoadResult.Loaded(result.image.toBitmap().asComposeImageBitmap())
            }

            is ErrorResult -> ImageLoadResult.Failed(result.throwable.toReason())
        }

    /** The image if it is already cached, without ever going to the network. */
    suspend fun cachedImage(url: String): ImageBitmap? {
        val request = request(url, emptyMap()).newBuilder().apply { extras.set(CacheOnly, true) }.build()
        return (imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap()?.asComposeImageBitmap()
    }

    /** The downloaded bytes of an image, downloading it again if they are no longer kept. */
    suspend fun bytes(url: String, capturedHeaders: Map<String, String>): ByteArray? {
        bytesStore.get(url)?.let { return it }
        readFromDisk(url)?.let { return it }
        imageLoader.execute(request(url, capturedHeaders))
        return bytesStore.get(url)
    }

    /** How many bytes the image took to download, if it is cached. */
    fun downloadedSize(url: String): Long? {
        val disk = imageLoader.diskCache
        disk?.openSnapshot(url)?.use { snapshot -> return disk.fileSystem.metadata(snapshot.data).size }
        return bytesStore.get(url)?.size?.toLong()
    }

    /** Forgets every cached image, in memory and on disk. */
    fun clearCache() {
        imageLoader.memoryCache?.clear()
        imageLoader.diskCache?.clear()
        bytesStore.clear()
        index?.rewrite(emptyMap())
        // Also remove what an earlier run with persistence on left behind.
        if (!config.persist) deleteRecursively(config.directory)
        loadCount.update { it + 1 }
    }

    private fun readFromDisk(url: String): ByteArray? {
        val disk = imageLoader.diskCache ?: return null
        return disk.openSnapshot(url)?.use { snapshot ->
            disk.fileSystem.read(snapshot.data) { readByteArray() }
        }
    }

    private fun request(url: String, capturedHeaders: Map<String, String>): ImageRequest {
        val headers = NetworkHeaders.Builder().apply {
            ImageFetchPolicy.replayableHeaders(capturedHeaders).forEach { (name, value) -> set(name, value) }
        }.build()
        return ImageRequest.Builder(PlatformContext.INSTANCE)
            .data(url)
            .diskCacheKey(url)
            .httpHeaders(headers)
            .build()
    }

    private fun createLoader(): ImageLoader {
        val disk = if (config.persist) {
            DiskCache.Builder()
                .directory(config.directory.toOkioPath())
                .maxSizeBytes(config.maxSizeBytes)
                .build()
                .also { purgeExpired(it) }
        } else {
            null
        }
        return createImageLoader(bytesStore, disk) { url -> index?.record(url, System.currentTimeMillis()) }
    }

    /** Drops the images downloaded longer ago than the maximum age, and forgets those the cache has evicted. */
    private fun purgeExpired(disk: DiskCache) {
        val index = index ?: return
        val cutoff = System.currentTimeMillis() - config.maxAgeMillis
        val kept = LinkedHashMap<String, Long>()
        index.read().forEach { (url, downloadedAt) ->
            if (downloadedAt < cutoff) {
                disk.remove(url)
            } else if (disk.openSnapshot(url)?.use { true } == true) {
                kept[url] = downloadedAt
            }
        }
        index.rewrite(kept)
    }

    private fun Throwable.toReason(): ImageLoadResult.Reason = when (this) {
        is CancellationException -> throw this
        is HttpException -> ImageLoadResult.Reason.Http(response.code)
        else -> ImageLoadResult.Reason.Other(message ?: javaClass.simpleName)
    }

    private fun deleteRecursively(directory: java.nio.file.Path) {
        if (!Files.exists(directory)) return
        Files.walk(directory).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
    }

    companion object {
        fun getInstance(): ImageLoadingService =
            ApplicationManager.getApplication().getService(ImageLoadingService::class.java)
    }
}

internal fun createImageLoader(
    bytesStore: ImageBytesStore,
    diskCache: DiskCache? = null,
    onDownloaded: (url: String) -> Unit = {},
): ImageLoader = ImageLoader.Builder(PlatformContext.INSTANCE)
    .components {
        add(
            NetworkFetcher.Factory(
                networkClient = { HttpRequestsNetworkClient(bytesStore, onDownloaded) },
                cacheStrategy = { AlwaysCachedStrategy },
            ),
        )
    }
    .diskCache(diskCache)
    .build()

/** Serves a cached response whatever its cache headers say, and stores every response. */
private object AlwaysCachedStrategy : CacheStrategy {
    override suspend fun read(
        cacheResponse: NetworkResponse,
        networkRequest: NetworkRequest,
        options: Options,
    ): CacheStrategy.ReadResult = CacheStrategy.ReadResult(cacheResponse)

    override suspend fun write(
        cacheResponse: NetworkResponse?,
        networkRequest: NetworkRequest,
        networkResponse: NetworkResponse,
        options: Options,
    ): CacheStrategy.WriteResult = CacheStrategy.WriteResult(networkResponse)
}
