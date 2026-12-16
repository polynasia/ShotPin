package com.polynasia.shotpin.export

import android.content.Context
import android.net.Uri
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

    suspend fun write(target: Uri, block: suspend (OutputStream) -> Unit): Boolean = withContext(Dispatchers.IO) {
        try {
            val stream = openTruncating(target) ?: return@withContext false
            stream.use { block(it) }
            true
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
