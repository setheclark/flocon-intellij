package io.github.setheclark.intellij.ui.network.filter

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.setheclark.intellij.flocon.network.NetworkCallCategory
import io.github.setheclark.intellij.stringResource
import io.github.setheclark.intellij.ui.toolwindow.DeviceAppPicker
import io.github.setheclark.intellij.ui.toolwindow.DevicesRenderModel
import io.github.setheclark.intellij.ui.toolwindow.ToolWindowIntent
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import org.jetbrains.jewel.foundation.theme.JewelTheme
import org.jetbrains.jewel.ui.component.Chip
import org.jetbrains.jewel.ui.component.Icon
import org.jetbrains.jewel.ui.component.IconButton
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.TextField
import org.jetbrains.jewel.ui.component.styling.ChipMetrics
import org.jetbrains.jewel.ui.component.styling.ChipStyle
import org.jetbrains.jewel.ui.component.styling.LocalChipStyle
import org.jetbrains.jewel.ui.icons.AllIconsKeys
import org.jetbrains.jewel.ui.painter.hints.Stateful
import org.jetbrains.jewel.ui.theme.textFieldStyle

@Composable
fun NetworkFilterPanel(
    viewModel: NetworkFilterViewModel,
    devices: DevicesRenderModel,
    hiddenCategories: Set<NetworkCallCategory>,
    onToolWindowIntent: (ToolWindowIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val searchState = rememberTextFieldState()

    LaunchedEffect(searchState) {
        snapshotFlow { searchState.text.toString() }
            .distinctUntilChanged()
            .collectLatest { text ->
                viewModel.dispatch(NetworkFilterIntent.UpdateFilter(text))
            }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DeviceAppPicker(devices = devices, onIntent = onToolWindowIntent)

        TextField(
            modifier = Modifier.weight(1f),
            state = searchState,
            placeholder = {
                Text(text = stringResource("label.filter.placeholder"))
            },
            leadingIcon = {
                Icon(
                    key = AllIconsKeys.Actions.Find,
                    contentDescription = null,
                )
            },
            trailingIcon = if (searchState.text.isNotEmpty()) {
                {
                    IconButton(
                        onClick = { searchState.setTextAndPlaceCursorAtEnd("") },
                        style = JewelTheme.textFieldStyle.iconButtonStyle,
                    ) { buttonState ->
                        Icon(
                            key = AllIconsKeys.General.Close,
                            contentDescription = null,
                            hint = Stateful(buttonState),
                        )
                    }
                }
            } else {
                null
            },
        )

        val compactStyle = rememberCompactChipStyle()
        NetworkCallCategory.entries.forEach { category ->
            Chip(
                // A clicked chip would keep the keyboard focus and draw its focus border, which reads as "selected".
                modifier = Modifier.focusProperties { canFocus = false },
                selected = category !in hiddenCategories,
                style = compactStyle,
                onClick = { viewModel.dispatch(NetworkFilterIntent.ToggleCategory(category)) },
            ) {
                Text(text = stringResource(category.labelKey()), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun rememberCompactChipStyle(): ChipStyle {
    val base = LocalChipStyle.current
    return remember(base) {
        ChipStyle(
            colors = base.colors,
            metrics = ChipMetrics(
                cornerSize = base.metrics.cornerSize,
                padding = PaddingValues(horizontal = 8.dp, vertical = 1.dp),
                borderWidth = base.metrics.borderWidth,
                borderWidthSelected = base.metrics.borderWidthSelected,
                minSize = DpSize.Zero,
            ),
        )
    }
}

private fun NetworkCallCategory.labelKey(): String = when (this) {
    NetworkCallCategory.HTTP -> "filter.category.http"
    NetworkCallCategory.GRAPHQL -> "filter.category.graphql"
    NetworkCallCategory.GRPC -> "filter.category.grpc"
    NetworkCallCategory.IMAGES -> "filter.category.images"
}
