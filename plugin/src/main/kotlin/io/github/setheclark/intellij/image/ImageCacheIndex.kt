package io.github.setheclark.intellij.image

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * When each cached image was downloaded, so the cache can drop images by age: Coil's disk cache only evicts by size.
 * Append-only while running; [rewrite] compacts it.
 */
class ImageCacheIndex(private val file: Path) {

    @Synchronized
    fun record(url: String, downloadedAt: Long) {
        Files.createDirectories(file.parent)
        Files.writeString(file, "$url\t$downloadedAt\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND)
    }

    /** The last download time of every URL. Lines that cannot be read are skipped. */
    @Synchronized
    fun read(): Map<String, Long> {
        if (!Files.exists(file)) return emptyMap()
        val entries = LinkedHashMap<String, Long>()
        Files.readAllLines(file).forEach { line ->
            val separator = line.lastIndexOf('\t')
            val time = line.substring(separator + 1).toLongOrNull()
            if (separator > 0 && time != null) entries[line.substring(0, separator)] = time
        }
        return entries
    }

    @Synchronized
    fun rewrite(entries: Map<String, Long>) {
        if (entries.isEmpty()) {
            Files.deleteIfExists(file)
            return
        }
        Files.createDirectories(file.parent)
        Files.writeString(file, entries.entries.joinToString("") { (url, time) -> "$url\t$time\n" })
    }
}
