package io.github.setheclark.intellij.image

import com.intellij.openapi.application.EDT
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.fileTypes.FileTypes
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path

/**
 * Opens an image in the IDE's own image editor, which brings zoom, pan and a background grid.
 * The editor needs a file, so the bytes go to a temporary one that is deleted when its editor closes.
 */
object FullSizeImageOpener {

    /**
     * Whether the IDE has an image editor for a file called [fileName]. It comes with the bundled Images plugin,
     * which registers the image file types; with the plugin disabled or left out they are unknown.
     */
    fun isAvailable(fileName: String): Boolean =
        FileTypeManager.getInstance().getFileTypeByFileName(fileName) != FileTypes.UNKNOWN

    /** Writes [bytes] to a temporary file called [fileName] and opens it in an editor. Returns the file. */
    suspend fun open(project: Project, fileName: String, bytes: ByteArray): VirtualFile? {
        val directory = withContext(Dispatchers.IO) { Files.createTempDirectory("flocon-image") }
        val path = directory.resolve(fileName)
        withContext(Dispatchers.IO) {
            Files.write(path, bytes)
            // Best effort for what stays open when the IDE exits.
            path.toFile().deleteOnExit()
            directory.toFile().deleteOnExit()
        }
        val file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path)
        if (file == null) {
            deleteTemporary(path)
            return null
        }
        withContext(Dispatchers.EDT) {
            deleteWhenClosed(project, file, path)
            FileEditorManager.getInstance(project).openFile(file, true)
        }
        return file
    }

    private fun deleteWhenClosed(project: Project, file: VirtualFile, path: Path) {
        val listenerLifetime = Disposer.newDisposable("FullSizeImageOpener")
        Disposer.register(project, listenerLifetime)
        project.messageBus.connect(listenerLifetime).subscribe(
            FileEditorManagerListener.FILE_EDITOR_MANAGER,
            object : FileEditorManagerListener {
                override fun fileClosed(source: FileEditorManager, closed: VirtualFile) {
                    if (closed != file) return
                    Disposer.dispose(listenerLifetime)
                    deleteTemporary(path)
                }
            },
        )
    }

    private fun deleteTemporary(path: Path) {
        Files.deleteIfExists(path)
        Files.deleteIfExists(path.parent)
    }
}
