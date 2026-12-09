package io.github.setheclark.intellij.domain.models

import io.github.setheclark.intellij.flocon.network.NetworkCallCategory

/**
 * Filter criteria for network calls.
 */
data class NetworkFilter(
    val searchText: String = "",
    val methodFilter: String? = null, // null = all methods
    /** Categories left out of the list. Empty shows every category. */
    val hiddenCategories: Set<NetworkCallCategory> = emptySet(),
) {
    /**
     * Hides [category] if it is shown and shows it if it is hidden. The last shown category cannot be hidden,
     * so the list never filters itself down to nothing.
     */
    fun toggleCategory(category: NetworkCallCategory): NetworkFilter {
        val hidden = if (category in hiddenCategories) {
            hiddenCategories - category
        } else {
            val remaining = hiddenCategories + category
            if (remaining.size == NetworkCallCategory.entries.size) hiddenCategories else remaining
        }
        return copy(hiddenCategories = hidden)
    }
}
