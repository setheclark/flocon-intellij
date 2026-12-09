package io.github.setheclark.intellij.image

/**
 * Which of an image call's captured request headers the IDE replays when it fetches the image itself.
 * The fetch is always a `GET`, whatever method the call used.
 */
object ImageFetchPolicy {

    // Describe the original connection or its body, not the resource asked for.
    private val transportHeaders = setOf("host", "connection", "content-length", "transfer-encoding", "accept-encoding")

    private val credentialHeaders = setOf("authorization", "cookie")

    /** The captured headers minus the transport ones. */
    fun replayableHeaders(captured: Map<String, String>): Map<String, String> =
        captured.filterKeys { it.lowercase() !in transportHeaders }

    /**
     * The headers to send to [requestHost] for a fetch that started at [originHost].
     * Credentials go only to the host the app called, so a redirect elsewhere never receives them.
     */
    fun headersFor(headers: Map<String, String>, requestHost: String, originHost: String): Map<String, String> =
        if (requestHost.equals(originHost, ignoreCase = true)) {
            headers
        } else {
            headers.filterKeys { it.lowercase() !in credentialHeaders }
        }
}
