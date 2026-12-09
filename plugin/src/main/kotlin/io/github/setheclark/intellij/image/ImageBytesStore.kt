package io.github.setheclark.intellij.image

/**
 * The bytes of the most recently downloaded images, keyed by URL, so Copy and Save need no second download.
 * Bounded by total size: the least recently used images are dropped first.
 */
class ImageBytesStore(private val maxBytes: Long = DEFAULT_MAX_BYTES) {

    private val entries = LinkedHashMap<String, ByteArray>(16, 0.75f, true)
    private var totalBytes = 0L

    @Synchronized
    fun put(url: String, bytes: ByteArray) {
        if (bytes.size > maxBytes) return
        entries.put(url, bytes)?.let { totalBytes -= it.size }
        totalBytes += bytes.size
        val iterator = entries.entries.iterator()
        while (totalBytes > maxBytes && iterator.hasNext()) {
            val eldest = iterator.next()
            totalBytes -= eldest.value.size
            iterator.remove()
        }
    }

    @Synchronized
    fun get(url: String): ByteArray? = entries[url]

    @Synchronized
    fun clear() {
        entries.clear()
        totalBytes = 0
    }

    private companion object {
        const val DEFAULT_MAX_BYTES = 64L * 1024 * 1024
    }
}
