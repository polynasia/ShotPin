package com.polynasia.shotpin.data

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Photo files in app-specific storage (`files/photos/`). The database keeps only the
 * file names; this class owns the files.
 */
class PhotoStore(private val context: Context) {
    val directory: File = File(context.filesDir, DIRECTORY).apply { mkdirs() }

    fun file(fileName: String): File = File(directory, fileName)

    /** A new, still empty target file for the camera, with a content URI it can write to. */
    fun newCameraTarget(): Pair<String, Uri> {
        val name = newFileName()
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file(name))
        return name to uri
    }

    /** Copies a picked image into the store; returns the new file name or null on failure. */
    suspend fun importFrom(source: Uri): String? = withContext(Dispatchers.IO) {
        val name = newFileName()
        val target = file(name)
        try {
            val input = context.contentResolver.openInputStream(source) ?: return@withContext null
            input.use { inStream -> target.outputStream().use { inStream.copyTo(it) } }
            if (target.length() == 0L) {
                target.delete()
                null
            } else {
                name
            }
        } catch (_: IOException) {
            target.delete()
            null
        } catch (_: SecurityException) {
            target.delete()
            null
        }
    }

    /** True if the camera actually wrote an image into this file. */
    fun hasContent(fileName: String): Boolean = file(fileName).length() > 0

    suspend fun delete(fileName: String) {
        withContext(Dispatchers.IO) { file(fileName).delete() }
    }

    private fun newFileName() = "${UUID.randomUUID()}.jpg"

    companion object {
        const val DIRECTORY = "photos"
    }
}
