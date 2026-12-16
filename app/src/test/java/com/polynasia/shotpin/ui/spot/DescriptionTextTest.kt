package com.polynasia.shotpin.ui.spot

import org.junit.Assert.assertEquals
import org.junit.Test

class DescriptionTextTest {
    @Test
    fun dictationFillsEmptyDescription() {
        assertEquals("Sunrise over the lake", DescriptionText.append("", "  Sunrise over the lake "))
    }

    @Test
    fun dictationIsAppendedWithSingleSpace() {
        assertEquals("Old bridge best at dusk", DescriptionText.append("Old bridge  ", "best at dusk"))
    }

    @Test
    fun blankDictationKeepsText() {
        assertEquals("Keep me ", DescriptionText.append("Keep me ", "   "))
    }
}
