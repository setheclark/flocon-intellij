package io.github.setheclark.intellij.flocon.network

data class NetworkCallEntity(
    val callId: String,
    val deviceId: String,
    val packageName: String,
    val appInstance: String,
    val startTime: Long,
    val name: String,
    val request: NetworkRequest,
    val response: NetworkResponse?,
)

data class NetworkRequest(
    val url: String,
    val method: String,
    val headers: Map<String, String>,
    val body: String?,
    val type: Type,
    val size: Long?,
) {
    sealed interface Type {
        data object Http : Type
        data class GraphQl(
            val persisted: Boolean,
            val query: String?,
            val operationName: String?,
            /** Null when the type cannot be known (e.g. persisted queries carry no query text). */
            val operationType: String?,
        ) : Type

        data object Grpc : Type
    }
}

sealed interface NetworkResponse {
    val durationMs: Double

    data class Success(
        override val durationMs: Double,
        val body: String?,
        val headers: Map<String, String>,
        val size: Long?,
        val contentType: String?,
        val statusCode: Int?,
        /** The device flagged the response as an image. Its bytes are never sent, so [body] is null. */
        val isImage: Boolean = false,
        /** What the IDE learned about the image the first time it loaded it, if it ever did. */
        val imageMetadata: ImageMetadata? = null,
    ) : NetworkResponse

    data class Failure(
        override val durationMs: Double,
        val issue: String,
    ) : NetworkResponse
}

/** Facts about an image that only its decoded bytes can give. */
data class ImageMetadata(
    val width: Int,
    val height: Int,
    /** Bytes the IDE downloaded, as opposed to the size the device reported. */
    val sizeBytes: Long,
    /** Lower-case format name such as `png` or `webp`. */
    val format: String?,
)

/** The kind of call a user filters the list by. An image call is only [IMAGES], never also [HTTP]. */
enum class NetworkCallCategory { HTTP, GRAPHQL, GRPC, IMAGES }

val NetworkCallEntity.category: NetworkCallCategory
    get() = when {
        (response as? NetworkResponse.Success)?.isImage == true -> NetworkCallCategory.IMAGES
        request.type is NetworkRequest.Type.GraphQl -> NetworkCallCategory.GRAPHQL
        request.type is NetworkRequest.Type.Grpc -> NetworkCallCategory.GRPC
        else -> NetworkCallCategory.HTTP
    }
