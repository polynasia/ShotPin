package com.polynasia.shotpin.export

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream

/** Writes into a document the user picked (system "create document" dialog). */
class ExportWriter(private val context: Context) {
    suspend fun write(target: Uri, content: String): Boolean =
        write(target) { it.write(content.toByteArray(Charsets.UTF_8)) }

    suspend fun write(target: Uri, block: (OutputStream) -> Unit): Boolean = withContext(Dispatchers.IO) {
        try {
            val stream = openTruncating(target) ?: return@withContext false
            stream.use(block)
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
