package io.github.setheclark.intellij.image

import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path

/**
 * The temporary file behind the image editor. The test opens a `.txt` file, because the Images plugin is not part
 * of the test IDE; the file's lifetime does not depend on which editor shows it.
 */
class FullSizeImageOpenerTest : BasePlatformTestCase() {

    override fun setUp() {
        super.setUp()
        // The system temp directory is reached through a symlink on macOS, which the test IDE does not allow.
        VfsRootAccess.allowRootAccess(testRootDisposable, Path.of(System.getProperty("java.io.tmpdir")).toRealPath().toString())
    }

    // The test thread is the event thread, which the opener needs: run it elsewhere and pump events until it is done.
    private fun open(fileName: String, bytes: ByteArray): VirtualFile {
        val opened = CoroutineScope(Dispatchers.Default).async { FullSizeImageOpener.open(project, fileName, bytes) }
        PlatformTestUtil.waitWithEventsDispatching("image opened", { opened.isCompleted }, 30)
        return runBlocking { opened.await() }!!
    }

    fun testTheBytesAreOpenedInAnEditorFromATemporaryFile() {
        val bytes = "pretend image".toByteArray()

        val file = open("pic.txt", bytes)

        assertEquals("pic.txt", file.name)
        assertTrue(bytes.contentEquals(Files.readAllBytes(file.toNioPath())))
        assertTrue(FileEditorManager.getInstance(project).isFileOpen(file))
        FileEditorManager.getInstance(project).closeFile(file)
    }

    fun testTheTemporaryFileIsDeletedWhenItsEditorCloses() {
        val file = open("pic.txt", "pretend image".toByteArray())
        val path = file.toNioPath()
        assertTrue(Files.exists(path))

        FileEditorManager.getInstance(project).closeFile(file)
        PlatformTestUtil.waitWithEventsDispatching("temporary file deleted", { !Files.exists(path) }, 10)

        assertFalse(Files.exists(path))
        assertFalse("its directory goes too", Files.exists(path.parent))
    }

    fun testTheActionIsOfferedOnlyWhenTheIdeKnowsTheFileType() {
        assertTrue(FullSizeImageOpener.isAvailable("notes.txt"))
        assertFalse(FullSizeImageOpener.isAvailable("picture.flocon-unknown-extension"))
    }
}
