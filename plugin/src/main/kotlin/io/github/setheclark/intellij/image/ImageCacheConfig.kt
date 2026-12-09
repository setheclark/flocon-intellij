package io.github.setheclark.intellij.image

import com.intellij.openapi.application.PathManager
import io.github.setheclark.intellij.settings.NetworkStorageSettings
import java.nio.file.Path

/**
 * Where and how the downloaded images are cached.
 * With [persist] off nothing is written to [directory]: images live in memory until the IDE closes.
 */
data class ImageCacheConfig(
    val directory: Path,
    val persist: Boolean,
    val maxSizeBytes: Long,
    val maxAgeMillis: Long,
) {
    /** When each cached URL was downloaded. Kept next to the cache, which would delete it as an unknown file. */
    val indexFile: Path get() = directory.resolveSibling("${directory.fileName}.index")

    companion object {
        /** Like network history, the cache lives in the IDE system directory, which is per IDE product and version. */
        fun fromSettings(settings: NetworkStorageSettings) = ImageCacheConfig(
            directory = PathManager.getSystemDir().resolve(PLUGIN_ID).resolve("image-cache"),
            persist = settings.persistHistory,
            maxSizeBytes = settings.imageCacheMaxSizeBytes,
            maxAgeMillis = settings.imageCacheMaxAgeMillis,
        )

        /** Must match the `<id>` in plugin.xml. */
        private const val PLUGIN_ID = "io.github.setheclark.flocon_plugin"
    }
}
