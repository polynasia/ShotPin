package com.polynasia.shotpin.export

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Reads and writes documents the user picked in the system file dialogs. */
class DocumentIo(private val context: Context) {
    suspend fun write(target: Uri, content: String): Boolean =
        write(target) { it.write(content.toByteArray(Charsets.UTF_8)) }

    /**
     * [deleteOnFailure] removes the document when writing fails after it was opened (and
     * truncated), so no half-written file remains under a valid-looking name. A failure to
     * open leaves it alone: it may be an intact older file the user chose to overwrite.
     */
    suspend fun write(
        target: Uri,
        deleteOnFailure: Boolean = false,
        block: suspend (OutputStream) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        var opened = false
        val ok = try {
            val stream = openTruncating(target)
            if (stream == null) {
                false
            } else {
                opened = true
                stream.use { block(it) }
                true
            }
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            // Providers reject unknown URIs or modes this way, across Binder.
            false
        } catch (_: UnsupportedOperationException) {
            false
        }
        if (!ok && opened && deleteOnFailure) delete(target)
        ok
    }

    /**
     * Best effort: some providers do not support deleting, and local providers throw
     * IllegalStateException when the delete fails (e.g. the SD card was removed).
     */
    private fun delete(target: Uri): Boolean =
        try {
            DocumentsContract.deleteDocument(context.contentResolver, target)
        } catch (_: FileNotFoundException) {
            false
        } catch (_: RuntimeException) {
            false
        }

    /**
     * Returns null when the document cannot be opened; errors thrown by [block] while
     * reading are passed on to the caller.
     */
    suspend fun <T> read(source: Uri, block: suspend (InputStream) -> T): T? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(source)?.use { block(it) }
        } catch (_: FileNotFoundException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /**
     * "wt" truncates when the user picked an existing file to overwrite; some providers
     * reject that mode, then plain "w" (their new documents are empty anyway).
     */
    private fun openTruncating(target: Uri): OutputStream? =
        try {
            context.contentResolver.openOutputStream(target, "wt")
        } catch (_: IllegalArgumentException) {
            context.contentResolver.openOutputStream(target, "w")
        } catch (_: FileNotFoundException) {
            context.contentResolver.openOutputStream(target, "w")
        }
}
