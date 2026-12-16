package com.polynasia.shotpin.ui.spot

import kotlin.math.max
import kotlin.math.min

object DescriptionText {
    /** New text and where the cursor goes (directly after the dictated words). */
    data class Insertion(val text: String, val cursor: Int)

    /**
     * Inserts dictated text. With [atCursor] it replaces the selection (or goes in at the
     * cursor); otherwise it is appended at the end. Spaces are added only where the words
     * would otherwise run into their neighbours.
     */
    fun insert(current: String, selectionStart: Int, selectionEnd: Int, dictated: String, atCursor: Boolean): Insertion {
        val addition = dictated.trim()
        val base = if (atCursor) current else current.trimEnd()
        val start = if (atCursor) min(selectionStart, selectionEnd).coerceIn(0, base.length) else base.length
        val end = if (atCursor) max(selectionStart, selectionEnd).coerceIn(0, base.length) else base.length
        if (addition.isEmpty()) return Insertion(current, if (atCursor) end else current.length)

        val before = base.substring(0, start)
        val after = base.substring(end)
        val spaceBefore = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
        val spaceAfter = if (after.isNotEmpty() && !after.first().isWhitespace()) " " else ""
        return Insertion(
            text = before + spaceBefore + addition + spaceAfter + after,
            cursor = before.length + spaceBefore.length + addition.length,
        )
    }
}
