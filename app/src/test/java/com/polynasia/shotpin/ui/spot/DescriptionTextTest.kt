package com.polynasia.shotpin.ui.spot

import com.polynasia.shotpin.ui.spot.DescriptionText.Insertion
import org.junit.Assert.assertEquals
import org.junit.Test

class DescriptionTextTest {
    @Test
    fun withoutCursorDictationIsAppendedAndCursorEndsAfterIt() {
        assertEquals(
            Insertion("Old bridge best at dusk", 23),
            DescriptionText.insert("Old bridge  ", 0, 0, "best at dusk", atCursor = false),
        )
    }

    @Test
    fun emptyFieldGetsTheTrimmedDictation() {
        assertEquals(Insertion("Sunrise", 7), DescriptionText.insert("", 0, 0, "  Sunrise ", atCursor = true))
    }

    @Test
    fun insertsAtCursorWithSpacesOnBothSides() {
        // "Lake|view": cursor between the words without spaces.
        assertEquals(
            Insertion("Lake at dawn view", 12),
            DescriptionText.insert("Lakeview", 4, 4, "at dawn", atCursor = true),
        )
    }

    @Test
    fun reusesExistingSpacesAroundTheCursor() {
        assertEquals(
            Insertion("Lake at dawn view", 12),
            DescriptionText.insert("Lake  view", 5, 5, "at dawn", atCursor = true),
        )
        assertEquals(
            Insertion("Lake at dawn view", 12),
            DescriptionText.insert("Lake view", 5, 5, "at dawn", atCursor = true),
        )
    }

    @Test
    fun replacesTheSelection() {
        assertEquals(
            Insertion("Bridge at night", 15),
            DescriptionText.insert("Bridge at noon", 10, 14, "night", atCursor = true),
        )
    }

    @Test
    fun cursorAtStartPutsDictationInFront() {
        assertEquals(Insertion("Best spot", 4), DescriptionText.insert("spot", 0, 0, "Best", atCursor = true))
    }

    @Test
    fun blankDictationKeepsTextAndCursor() {
        assertEquals(Insertion("Keep me ", 4), DescriptionText.insert("Keep me ", 4, 4, "   ", atCursor = true))
    }
}
