package io.github.setheclark.intellij.ui.network

import co.touchlab.kermit.Logger
import com.intellij.openapi.project.Project
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.github.openflocon.domain.device.usecase.ObserveCurrentDeviceIdAndPackageNameUseCase
import io.github.setheclark.intellij.di.ProjectScope
import io.github.setheclark.intellij.di.ViewModelCoroutineScope
import io.github.setheclark.intellij.domain.models.NetworkFilter
import io.github.setheclark.intellij.settings.NetworkFilterProjectState
import io.github.setheclark.intellij.settings.NetworkStorageSettingsProvider
import io.github.setheclark.intellij.settings.updateSettings
import io.github.setheclark.intellij.ui.network.list.NetworkCallListColumn
import io.github.setheclark.intellij.ui.network.usecase.ClearNetworkHistoryUseCase
import io.github.setheclark.intellij.ui.network.usecase.ObserveCurrentAppInstanceUseCase
import io.github.setheclark.intellij.util.withPluginTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch

@Inject
@SingleIn(ProjectScope::class)
class NetworkInspectorViewModel(
    @param:ViewModelCoroutineScope private val scope: CoroutineScope,
    private val clearNetworkHistoryUseCase: ClearNetworkHistoryUseCase,
    private val observeCurrentDeviceIdAndPackageNameUseCase: ObserveCurrentDeviceIdAndPackageNameUseCase,
    private val observeCurrentAppInstanceUseCase: ObserveCurrentAppInstanceUseCase,
    private val settingsProvider: NetworkStorageSettingsProvider,
    project: Project,
) {
    private val log = Logger.withPluginTag("NetworkInspectorViewModel")

    private val filterState = NetworkFilterProjectState.getInstance(project)
    private val initialSettings = settingsProvider.settings.value
    private val _state = MutableStateFlow(
        NetworkInspectorState(
            filter = NetworkFilter(hiddenCategories = filterState.readHiddenCategories()),
            visibleColumns = computeVisibleColumns(initialSettings.hiddenColumns),
            columnWidths = initialSettings.columnWidths,
        ),
    )
    val state: StateFlow<NetworkInspectorState> = _state.asStateFlow()

    private val _openCallInTabEvent = MutableSharedFlow<OpenCallInTabEvent>(extraBufferCapacity = 1)
    val openCallInTabEvent: SharedFlow<OpenCallInTabEvent> = _openCallInTabEvent.asSharedFlow()

    init {
        observeDataSources()
        observeSettings()
    }

    fun dispatch(intent: NetworkInspectorIntent) {
        when (intent) {
            is NetworkInspectorIntent.SelectCall -> {
                log.w { "Call selected: ${intent.callId}" }
                _state.update { it.copy(selectedCallId = intent.callId) }
            }

            is NetworkInspectorIntent.UpdateFilter -> {
                _state.update { it.copy(filter = it.filter.copy(searchText = intent.filter)) }
            }

            is NetworkInspectorIntent.ToggleCategory -> {
                val filter = _state.updateAndGet { it.copy(filter = it.filter.toggleCategory(intent.category)) }.filter
                filterState.writeHiddenCategories(filter.hiddenCategories)
            }

            is NetworkInspectorIntent.ClearHistory -> {
                scope.launch {
                    val deviceAndPackage = observeCurrentDeviceIdAndPackageNameUseCase().first() ?: return@launch
                    clearNetworkHistoryUseCase(deviceAndPackage)
                    _state.update {
                        it.copy(selectedCallId = null, autoScrollEnabled = true)
                    }
                }
            }

            is NetworkInspectorIntent.EnableAutoScroll -> {
                _state.update { it.copy(autoScrollEnabled = true) }
            }

            is NetworkInspectorIntent.DisableAutoScroll -> {
                _state.update { it.copy(autoScrollEnabled = false) }
            }

            is NetworkInspectorIntent.UpdateColumnWidths -> {
                scope.launch {
                    settingsProvider.updateSettings { it.copy(columnWidths = intent.widths) }
                }
            }

            is NetworkInspectorIntent.OpenCallInTab -> {
                scope.launch {
                    _openCallInTabEvent.emit(OpenCallInTabEvent(intent.callId, intent.callName))
                }
            }
        }
    }

    private fun observeDataSources() {
        // Observe session changes to reset auto-scroll when a new app session starts
        scope.launch {
            observeCurrentDeviceIdAndPackageNameUseCase()
                .flatMapLatest { deviceAndPackage ->
                    observeCurrentAppInstanceUseCase(deviceAndPackage)
                        .scan<String?, Pair<String?, String?>>(null to null) { (_, prev), current ->
                            prev to current
                        }
                        .filter { (prev, current) ->
                            // Only emit when transitioning from one non-null instance to another
                            prev != null && current != null && prev != current
                        }
                        .map { }
                }
                .collect {
                    log.i { "New session detected, enabling auto-scroll" }
                    _state.update { it.copy(autoScrollEnabled = true) }
                }
        }
    }

    private fun observeSettings() {
        scope.launch {
            settingsProvider.settings.collect { settings ->
                _state.update { state ->
                    state.copy(
                        visibleColumns = computeVisibleColumns(settings.hiddenColumns),
                        columnWidths = state.columnWidths,
                    )
                }
            }
        }
    }

    private fun computeVisibleColumns(hiddenColumns: Set<String>): List<NetworkCallListColumn> =
        NetworkCallListColumn.entries.filter {
            it == NetworkCallListColumn.TIME || it.name !in hiddenColumns
        }
}
