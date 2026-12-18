package com.polynasia.shotpin.map

/** Spot titles are drawn under the pins from this zoom level on (about a city district). */
const val TITLES_MIN_ZOOM = 15f

/**
 * Viewing directions are drawn from this zoom level on: the cone keeps its size on screen,
 * so further out it would cover far more ground than the spot's view.
 */
const val DIRECTIONS_MIN_ZOOM = 16f

private const val TITLE_MAX_CHARS = 24

/**
 * A spot's title as drawn under its pin: one line, shortened with an ellipsis so close
 * spots overlap less; null when there is nothing to show.
 */
fun mapTitle(title: String): String? {
    val line = title.trim().lineSequence().firstOrNull()?.trim().orEmpty()
    if (line.isEmpty()) return null
    if (line.length <= TITLE_MAX_CHARS) return line
    var end = TITLE_MAX_CHARS - 1
    // Never split a surrogate pair (emoji) in half.
    if (Character.isHighSurrogate(line[end - 1])) end--
    return line.substring(0, end).trimEnd() + "…"
}
