package io.github.setheclark.intellij.ui.network.usecase

import dev.zacsweers.metro.Inject
import io.github.openflocon.domain.device.models.DeviceIdAndPackageNameDomainModel
import io.github.setheclark.intellij.domain.models.NetworkFilter
import io.github.setheclark.intellij.flocon.network.NetworkCallEntity
import io.github.setheclark.intellij.flocon.network.NetworkRepository
import io.github.setheclark.intellij.flocon.network.NetworkResponse
import io.github.setheclark.intellij.flocon.network.category
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest

@Inject
class ObserveFilteredNetworkRequestsUseCase(
    private val networkRepository: NetworkRepository,
) {

    operator fun invoke(
        deviceIdAndPackageName: DeviceIdAndPackageNameDomainModel?,
        filter: NetworkFilter,
    ): Flow<List<NetworkCallEntity>> = if (deviceIdAndPackageName == null) {
        flowOf(emptyList())
    } else {
        networkRepository
            .observeCalls(deviceIdAndPackageName.deviceId, deviceIdAndPackageName.packageName)
            .mapLatest { calls ->
                val bodyMatches = if (filter.searchText.isEmpty()) {
                    emptySet()
                } else {
                    networkRepository.searchBodies(
                        deviceIdAndPackageName.deviceId,
                        deviceIdAndPackageName.packageName,
                        filter.searchText,
                    )
                }
                calls.applyFilter(filter, deviceIdAndPackageName, bodyMatches)
            }
            .distinctUntilChanged()
    }
}

private fun List<NetworkCallEntity>.applyFilter(
    filter: NetworkFilter,
    deviceIdAndPackageName: DeviceIdAndPackageNameDomainModel,
    bodyMatches: Set<String>,
): List<NetworkCallEntity> = filter { call ->

    // Filter device and app
    if (call.deviceId != deviceIdAndPackageName.deviceId) return@filter false
    if (call.packageName != deviceIdAndPackageName.packageName) return@filter false

    // Text search filter - searches URL, method, headers and bodies. Bodies are not loaded for the list,
    // so the repository reports which calls have a matching body.
    if (filter.searchText.isNotEmpty()) {
        if (call.callId !in bodyMatches && !call.matchesSearchText(filter.searchText)) {
            return@filter false
        }
    }

    // Method filter
    if (filter.methodFilter != null) {
        if (!call.request.method.equals(filter.methodFilter, ignoreCase = true)) {
            return@filter false
        }
    }

    // Category filter
    if (call.category in filter.hiddenCategories) return@filter false

    true
}

internal fun NetworkCallEntity.matchesSearchText(searchText: String): Boolean {
    val search = searchText.lowercase()

    // Search in request fields
    if (request.url.lowercase().contains(search)) return true
    if (request.method.lowercase().contains(search)) return true
    if (request.headers.any { (key, value) ->
            key.lowercase().contains(search) || value.lowercase().contains(search)
        }
    ) {
        return true
    }

    // Search in response fields
    response?.let { response ->
        when (response) {
            is NetworkResponse.Failure -> {
                response.issue.lowercase().contains(search)
            }

            is NetworkResponse.Success -> {
                if (response.headers.any { (key, value) ->
                        key.lowercase().contains(search) || value.lowercase().contains(search)
                    }
                ) {
                    return true
                }
            }
        }
    }

    return false
}
