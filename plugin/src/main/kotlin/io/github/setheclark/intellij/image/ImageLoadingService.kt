package io.github.setheclark.intellij.image

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.network.HttpException
import coil3.network.NetworkFetcher
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import kotlinx.coroutines.CancellationException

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
 */
@Service(Service.Level.APP)
class ImageLoadingService {

    private val bytesStore = ImageBytesStore()

    private val imageLoader: ImageLoader by lazy { createImageLoader(bytesStore) }

    suspend fun load(url: String, capturedHeaders: Map<String, String>): ImageLoadResult =
        when (val result = imageLoader.execute(request(url, capturedHeaders))) {
            is SuccessResult -> ImageLoadResult.Loaded(result.image.toBitmap().asComposeImageBitmap())
            is ErrorResult -> ImageLoadResult.Failed(result.throwable.toReason())
        }

    /** The downloaded bytes of an image, downloading it again if they are no longer kept. */
    suspend fun bytes(url: String, capturedHeaders: Map<String, String>): ByteArray? {
        bytesStore.get(url)?.let { return it }
        imageLoader.execute(request(url, capturedHeaders))
        return bytesStore.get(url)
    }

    private fun request(url: String, capturedHeaders: Map<String, String>): ImageRequest {
        val headers = NetworkHeaders.Builder().apply {
            ImageFetchPolicy.replayableHeaders(capturedHeaders).forEach { (name, value) -> set(name, value) }
        }.build()
        return ImageRequest.Builder(PlatformContext.INSTANCE)
            .data(url)
            .httpHeaders(headers)
            .build()
    }

    private fun Throwable.toReason(): ImageLoadResult.Reason = when (this) {
        is CancellationException -> throw this
        is HttpException -> ImageLoadResult.Reason.Http(response.code)
        else -> ImageLoadResult.Reason.Other(message ?: javaClass.simpleName)
    }

    companion object {
        fun getInstance(): ImageLoadingService =
            ApplicationManager.getApplication().getService(ImageLoadingService::class.java)
    }
}

internal fun createImageLoader(bytesStore: ImageBytesStore): ImageLoader =
    ImageLoader.Builder(PlatformContext.INSTANCE)
        .components { add(NetworkFetcher.Factory(networkClient = { HttpRequestsNetworkClient(bytesStore) })) }
        .build()
