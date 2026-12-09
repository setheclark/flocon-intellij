package io.github.setheclark.intellij.ui.network.usecase

import dev.zacsweers.metro.Inject
import io.github.setheclark.intellij.flocon.network.ImageMetadata
import io.github.setheclark.intellij.flocon.network.NetworkRepository

/** Remembers the dimensions, size and format of an image the first time the IDE loads it. */
@Inject
class SaveImageMetadataUseCase(
    private val networkRepository: NetworkRepository,
) {
    suspend operator fun invoke(callId: String, metadata: ImageMetadata) =
        networkRepository.saveImageMetadata(callId, metadata)
}
