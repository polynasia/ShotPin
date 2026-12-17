package com.polynasia.shotpin.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MapTitlesTest {
    @Test
    fun shortTitlesStayAsTheyAre() {
        assertEquals("Old bridge", mapTitle("  Old bridge  "))
        assertEquals("First line", mapTitle("First line\nsecond line"))
    }

    @Test
    fun longTitlesAreShortenedWithAnEllipsis() {
        val title = mapTitle("Waterfall behind the old mill at the river")
        assertEquals("Waterfall behind the ol…", title)
        assertEquals(24, title!!.length)
    }

    @Test
    fun emptyTitlesShowNothing() {
        assertNull(mapTitle(""))
        assertNull(mapTitle("   \n  "))
    }

    @Test
    fun anEmojiAtTheCutIsNotSplit() {
        val title = mapTitle("a".repeat(22) + "\uD83D\uDCF7 camera spot")!!
        assertEquals("a".repeat(22) + "…", title)
    }
}
