package io.github.setheclark.intellij.ui.network.details

import com.intellij.openapi.project.Project
import com.intellij.ui.JBColor
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import dev.zacsweers.metro.Inject
import io.github.setheclark.intellij.ui.WithProject
import io.github.setheclark.intellij.ui.network.usecase.GetCallBodyUseCase
import io.github.setheclark.intellij.ui.network.usecase.ObserveCallUseCase
import io.github.setheclark.intellij.ui.network.usecase.SaveImageMetadataUseCase
import kotlinx.coroutines.flow.flowOf
import org.jetbrains.jewel.bridge.compose
import java.awt.BorderLayout
import javax.swing.JPanel

enum class DetailLayoutMode {
    ToolWindow,
    Editor,
}

@Inject
class DetailPanelFactory(
    private val project: Project,
    private val observeCallUseCase: ObserveCallUseCase,
    private val getCallBodyUseCase: GetCallBodyUseCase,
    private val saveImageMetadataUseCase: SaveImageMetadataUseCase,
) {
    fun create(callId: String, layoutMode: DetailLayoutMode = DetailLayoutMode.ToolWindow): DetailsPanel {
        val viewModel = DetailPanelViewModel(
            callIdFlow = flowOf(callId),
            observeCallUseCase = observeCallUseCase,
            getCallBodyUseCase = getCallBodyUseCase,
            saveImageMetadataUseCase = saveImageMetadataUseCase,
            layoutMode = layoutMode,
        )
        return DetailsPanel(project, viewModel)
    }

    class DetailsPanel(
        project: Project,
        viewModel: DetailPanelViewModel,
    ) : JPanel(BorderLayout()) {

        init {
            background = UIUtil.getPanelBackground()
            border = JBUI.Borders.customLineLeft(JBColor.border())
            add(
                compose(focusOnClickInside = false) {
                    WithProject(project) {
                        DetailsContent(viewModel)
                    }
                },
                BorderLayout.CENTER,
            )
        }
    }
}
