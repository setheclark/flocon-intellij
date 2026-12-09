@file:OptIn(ExperimentalComposeUiApi::class)

package io.github.setheclark.intellij.ui.network.details

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.dp
import com.intellij.ide.BrowserUtil
import com.intellij.openapi.application.EDT
import com.intellij.openapi.fileChooser.FileChooserFactory
import com.intellij.openapi.fileChooser.FileSaverDescriptor
import com.intellij.openapi.project.Project
import io.github.setheclark.intellij.PluginBundle
import io.github.setheclark.intellij.flocon.network.ImageMetadata
import io.github.setheclark.intellij.flocon.network.NetworkCallEntity
import io.github.setheclark.intellij.flocon.network.NetworkResponse
import io.github.setheclark.intellij.image.FullSizeImageOpener
import io.github.setheclark.intellij.image.ImageLoadResult
import io.github.setheclark.intellij.image.ImageLoadingService
import io.github.setheclark.intellij.image.imageFileName
import io.github.setheclark.intellij.stringResource
import io.github.setheclark.intellij.ui.LocalProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.jewel.foundation.theme.JewelTheme
import org.jetbrains.jewel.ui.Orientation
import org.jetbrains.jewel.ui.component.Divider
import org.jetbrains.jewel.ui.component.IconActionButton
import org.jetbrains.jewel.ui.component.OutlinedButton
import org.jetbrains.jewel.ui.component.PopupMenu
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.icon.IconKey
import org.jetbrains.jewel.ui.icons.AllIconsKeys
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.Image as AwtImage

/** Whether the device flagged the call's response as an image, which it never sends the bytes of. */
val NetworkCallEntity.isImageCall: Boolean
    get() = (response as? NetworkResponse.Success)?.isImage == true

/** The state of one image's load: [result] is null while it is loading. */
@Stable
class ImageLoad(val result: ImageLoadResult?, val retry: () -> Unit)

/** Loads the image of [call] when the call is shown, and again on [ImageLoad.retry]. */
@Composable
fun rememberImageLoad(call: NetworkCallEntity): ImageLoad {
    var attempt by remember(call.callId) { mutableIntStateOf(0) }
    val url = call.request.url
    val headers = call.request.headers
    val result by produceState<ImageLoadResult?>(initialValue = null, call.callId, url, attempt) {
        value = null
        value = ImageLoadingService.getInstance().load(url, headers)
    }
    return remember(result) { ImageLoad(result, retry = { attempt++ }) }
}

/**
 * Remembers the dimensions, size and format of the image the first time it loads, so the details show them without
 * loading it again, also after the cache dropped it.
 */
@Composable
fun SaveImageMetadataEffect(
    call: NetworkCallEntity,
    load: ImageLoad,
    save: suspend (ImageMetadata) -> Unit,
) {
    val loaded = load.result as? ImageLoadResult.Loaded ?: return
    val success = call.response as? NetworkResponse.Success ?: return
    if (success.imageMetadata != null) return
    val currentSave by rememberUpdatedState(save)
    LaunchedEffect(call.callId, loaded) {
        val size = ImageLoadingService.getInstance().downloadedSize(call.request.url) ?: success.size ?: 0L
        currentSave(ImageMetadata(width = loaded.width, height = loaded.height, sizeBytes = size, format = imageFormat(call)))
    }
}

/** The image of [url] if it is already cached; looking never starts a download. */
@Composable
fun rememberCachedImage(url: String): ImageBitmap? {
    val service = remember { ImageLoadingService.getInstance() }
    val loads by service.loads.collectAsState()
    val bitmap = remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url, loads) {
        if (bitmap.value == null) bitmap.value = service.cachedImage(url)
    }
    return bitmap.value
}

@Composable
fun ImagePreviewPane(
    call: NetworkCallEntity,
    load: ImageLoad,
    modifier: Modifier = Modifier,
) {
    val project = LocalProject.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val loaded = load.result as? ImageLoadResult.Loaded
    val fileName = remember(call.request.url, call.response) { imageFileName(call.request.url, imageFormat(call)) }
    val canOpenFullSize = remember(fileName) { FullSizeImageOpener.isAvailable(fileName) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (canOpenFullSize) {
                ToolbarIcon(
                    key = AllIconsKeys.General.FitContent,
                    label = stringResource("action.image.openFullSize"),
                    enabled = loaded != null,
                    onClick = { scope.launch { openFullSize(project, call) } },
                )
            }
            ToolbarIcon(
                key = AllIconsKeys.Actions.Copy,
                label = stringResource("action.image.copyImage"),
                enabled = loaded != null,
                onClick = {
                    loaded?.let { scope.launch { clipboard.setClipEntry(ClipEntry(ImageTransferable(it.bitmap.toAwtImage()))) } }
                },
            )
            ToolbarIcon(
                key = AllIconsKeys.Actions.MenuSaveall,
                label = stringResource("action.image.save"),
                enabled = loaded != null,
                onClick = { scope.launch { saveImage(project, call) } },
            )
            Box {
                var menuOpen by remember { mutableStateOf(false) }
                ToolbarIcon(
                    key = AllIconsKeys.Actions.More,
                    label = stringResource("action.image.more"),
                    enabled = true,
                    onClick = { menuOpen = true },
                )
                if (menuOpen) {
                    PopupMenu(
                        onDismissRequest = {
                            menuOpen = false
                            true
                        },
                        horizontalAlignment = Alignment.End,
                    ) {
                        selectableItem(
                            selected = false,
                            onClick = {
                                menuOpen = false
                                BrowserUtil.browse(call.request.url)
                            },
                        ) {
                            Text(stringResource("action.image.openInBrowser"))
                        }
                        selectableItem(
                            selected = false,
                            onClick = {
                                menuOpen = false
                                scope.launch { clipboard.setClipEntry(ClipEntry(StringSelection(call.request.url))) }
                            },
                        ) {
                            Text(stringResource("action.image.copyUrl"))
                        }
                    }
                }
            }
        }
        Divider(orientation = Orientation.Horizontal, modifier = Modifier.fillMaxWidth())

        Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
            when (val result = load.result) {
                null -> Text(stringResource("label.image.loading"), color = JewelTheme.globalColors.text.info)

                is ImageLoadResult.Loaded -> Image(
                    bitmap = result.bitmap,
                    contentDescription = call.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )

                is ImageLoadResult.Failed -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(result.reason.message(), color = JewelTheme.globalColors.text.info)
                    OutlinedButton(onClick = load.retry) { Text(stringResource("action.image.retry")) }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ToolbarIcon(key: IconKey, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconActionButton(
        key = key,
        contentDescription = label,
        onClick = onClick,
        enabled = enabled,
        focusable = false,
        tooltip = { Text(label) },
    )
}

@Composable
private fun ImageLoadResult.Reason.message(): String = when (this) {
    is ImageLoadResult.Reason.Http -> stringResource("label.image.failed.http", code)
    is ImageLoadResult.Reason.Other -> stringResource("label.image.failed.other", message)
}

/** Opens the downloaded image in the IDE's image editor. */
private suspend fun openFullSize(project: Project, call: NetworkCallEntity) {
    val bytes = ImageLoadingService.getInstance().bytes(call.request.url, call.request.headers) ?: return
    FullSizeImageOpener.open(project, imageFileName(call.request.url, imageFormat(call)), bytes)
}

/** Asks where to save the image, then writes the downloaded bytes there. */
private suspend fun saveImage(project: Project, call: NetworkCallEntity) {
    val bytes = ImageLoadingService.getInstance().bytes(call.request.url, call.request.headers) ?: return
    val target = withContext(Dispatchers.EDT) {
        val descriptor = FileSaverDescriptor(
            PluginBundle.message("dialog.image.save.title"),
            PluginBundle.message("dialog.image.save.description"),
        )
        FileChooserFactory.getInstance().createSaveFileDialog(descriptor, project).save(imageFileName(call.request.url, imageFormat(call)))
    } ?: return
    withContext(Dispatchers.IO) { target.file.writeBytes(bytes) }
}

/** The format named by the response's content type, such as `png` for `image/png`. */
fun imageFormat(call: NetworkCallEntity): String? =
    (call.response as? NetworkResponse.Success)?.contentType
        ?.substringBefore(';')?.trim()
        ?.takeIf { it.startsWith("image/", ignoreCase = true) }
        ?.substringAfter('/')
        ?.substringBefore('+')
        ?.lowercase()
        ?.takeIf { it.isNotEmpty() }

private class ImageTransferable(private val image: AwtImage) : Transferable {
    override fun getTransferDataFlavors(): Array<DataFlavor> = arrayOf(DataFlavor.imageFlavor)

    override fun isDataFlavorSupported(flavor: DataFlavor): Boolean = flavor == DataFlavor.imageFlavor

    override fun getTransferData(flavor: DataFlavor): Any =
        if (isDataFlavorSupported(flavor)) image else throw UnsupportedFlavorException(flavor)
}
