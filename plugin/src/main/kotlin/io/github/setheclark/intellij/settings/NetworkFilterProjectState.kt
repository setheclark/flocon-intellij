package io.github.setheclark.intellij.settings

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.StoragePathMacros
import com.intellij.openapi.project.Project
import com.intellij.util.xmlb.XmlSerializerUtil
import io.github.setheclark.intellij.flocon.network.NetworkCallCategory

/**
 * Which call categories the developer has hidden in the list of one project.
 * Kept in the project's workspace file, so it stays on the machine and out of version control.
 */
@Service(Service.Level.PROJECT)
@State(
    name = "FloconNetworkFilter",
    storages = [Storage(StoragePathMacros.WORKSPACE_FILE)],
)
class NetworkFilterProjectState : PersistentStateComponent<NetworkFilterProjectState> {

    /** [NetworkCallCategory] names. Unknown names, from a newer plugin version, are ignored on read. */
    var hiddenCategories: MutableSet<String> = mutableSetOf()

    override fun getState(): NetworkFilterProjectState = this

    override fun loadState(state: NetworkFilterProjectState) {
        XmlSerializerUtil.copyBean(state, this)
    }

    fun readHiddenCategories(): Set<NetworkCallCategory> =
        hiddenCategories.mapNotNullTo(mutableSetOf()) { name -> NetworkCallCategory.entries.firstOrNull { it.name == name } }

    fun writeHiddenCategories(categories: Set<NetworkCallCategory>) {
        hiddenCategories = categories.mapTo(mutableSetOf()) { it.name }
    }

    companion object {
        fun getInstance(project: Project): NetworkFilterProjectState = project.getService(NetworkFilterProjectState::class.java)
    }
}
