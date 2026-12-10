@file:OptIn(ExperimentalComposeUiApi::class)

package io.github.setheclark.intellij.ui.network.details.common

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.ContextMenuState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.setheclark.intellij.PluginBundle.message
import io.github.setheclark.intellij.stringResource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.jewel.foundation.theme.JewelTheme
import org.jetbrains.jewel.ui.component.Icon
import org.jetbrains.jewel.ui.component.IconButton
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.Tooltip
import org.jetbrains.jewel.ui.icons.AllIconsKeys
import java.awt.datatransfer.StringSelection
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun HeadersTable(
    headers: Map<String, String>?,
    modifier: Modifier = Modifier,
) {
    val sortedHeaders = remember(headers) {
        headers?.entries?.sortedBy { it.key.lowercase() }.orEmpty()
    }
    val keyWidth = rememberMaxKeyWidth(sortedHeaders.map { it.key })

    if (sortedHeaders.isEmpty()) {
        Box(
            modifier = modifier.fillMaxWidth().padding(8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource("label.noHeaders"))
        }
        return
    }

    Column(modifier = modifier) {
        sortedHeaders.forEach { (name, value) ->
            HeaderRow(name = name, value = value, keyWidth = keyWidth)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HeaderRow(name: String, value: String, keyWidth: Dp) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copies by remember { mutableIntStateOf(0) }
    var copied by remember { mutableStateOf(false) }

    // A new click restarts the effect, which shows the checkmark again from the start.
    LaunchedEffect(copies) {
        if (copies > 0) flashCopied { copied = it }
    }

    // Workaround for https://issuetracker.google.com/issues/300781578?pli=1
    DisableSelection {
        ContextMenuArea(
            items = {
                listOf(
                    ContextMenuItem(message("action.copyName.text")) {
                        scope.launch { clipboard.copyString(name) }
                    },
                    ContextMenuItem(message("action.copyValue.text")) {
                        scope.launch { clipboard.copyString(value) }
                    },
                    ContextMenuItem(message("action.copyNameValue.text", name, value)) {
                        scope.launch { clipboard.copyString(headerLine(name, value)) }
                    },
                )
            },
        ) {
            KeyValueRow(
                key = name,
                value = value,
                keyWidth = keyWidth,
                trailing = {
                    val label = stringResource("action.copyHeader.text")
                    Tooltip(tooltip = { Text(label) }) {
                        IconButton(
                            onClick = {
                                scope.launch { clipboard.copyString(headerLine(name, value)) }
                                copies++
                            },
                            modifier = Modifier.padding(top = 1.dp),
                            focusable = false,
                        ) {
                            Icon(
                                key = if (copied) AllIconsKeys.Actions.Checked else AllIconsKeys.Actions.Copy,
                                contentDescription = label,
                                tint = JewelTheme.globalColors.text.info,
                            )
                        }
                    }
                },
            )
        }
    }
}

/** A header as one line, the way it appears on the wire. */
internal fun headerLine(name: String, value: String): String = "$name: $value"

/** How long the copy button shows its checkmark. */
internal const val COPIED_FLASH_MILLIS = 1_500L

/** Reports `true` now and `false` after [COPIED_FLASH_MILLIS], or as soon as the caller is cancelled. */
internal suspend fun flashCopied(report: (Boolean) -> Unit) {
    report(true)
    try {
        delay(COPIED_FLASH_MILLIS.milliseconds)
    } finally {
        report(false)
    }
}

suspend fun Clipboard.copyString(text: String) {
    setClipEntry(ClipEntry(StringSelection(text)))
}
