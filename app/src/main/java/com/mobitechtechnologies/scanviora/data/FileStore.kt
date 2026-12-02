package com.mobitechtechnologies.scanviora.data

import android.content.Context
import java.io.File

/**
 * App-private storage for page images: filesDir/library/<docId>/.
 * Nothing here is exposed through the FileProvider (only cache/exports is).
 */
class FileStore(context: Context) {
    val root: File = File(context.filesDir, "library").apply { mkdirs() }
    val unlockedRoot: File = File(context.cacheDir, "unlocked")
    val tmpDir: File = File(context.cacheDir, "capture").apply { mkdirs() }

    fun docDir(docId: Long) = File(root, docId.toString()).apply { mkdirs() }
    fun resolve(relative: String) = File(root, relative)
    fun relative(file: File): String = file.relativeTo(root).path

    fun newPageFiles(docId: Long): Triple<File, File, File> {
        val stamp = System.nanoTime().toString(36)
        val d = docDir(docId)
        return Triple(File(d, "p${stamp}_orig.jpg"), File(d, "p${stamp}_proc.jpg"), File(d, "p${stamp}_thumb.jpg"))
    }

    fun newCaptureFile() = File(tmpDir, "cap-${System.nanoTime()}.jpg")

    fun deleteDoc(docId: Long) { File(root, docId.toString()).deleteRecursively(); File(unlockedRoot, docId.toString()).deleteRecursively() }

    fun clearUnlocked() { unlockedRoot.deleteRecursively() }
}
