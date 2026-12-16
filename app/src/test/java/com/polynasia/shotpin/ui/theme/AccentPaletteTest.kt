package com.polynasia.shotpin.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccentPaletteTest {
    private val base = BaseColors.DARK

    @Test
    fun twelveAccentsInFamilyOrderWithCleanUniqueKeys() {
        assertEquals(
            listOf(
                "mintlagoon", "tropicalteal", "petrol",
                "mermaidblue", "iceblue", "steelblue",
                "orange", "solarlava", "solarlava2",
                "coral", "neoncoral", "neoncoral2",
            ),
            AccentPalette.entries.map { it.key },
        )
        AccentPalette.entries.forEach { assertTrue(it.key, Regex("[a-z0-9]+").matches(it.key)) }
        assertTrue(AccentPalette.entries.none { it.key == AccentPalette.SYSTEM_KEY })
    }

    @Test
    fun unknownOrMissingKeysFallBackToTropicalTeal() {
        listOf(null, "", "solar_lava", "TROPICALTEAL").forEach {
            assertEquals("tropicalteal", AccentPalette.fromKey(it).key)
        }
        assertEquals("coral", AccentPalette.fromKey("coral").key)
    }

    @Test
    fun systemNeedsWallpaperColors() {
        assertEquals(AccentChoice.System, AccentPalette.resolve("system", systemColorsAvailable = true))
        assertEquals(
            AccentChoice.Fixed(AccentPalette.default),
            AccentPalette.resolve("system", systemColorsAvailable = false),
        )
        assertEquals(
            AccentChoice.Fixed(AccentPalette.fromKey("iceblue")),
            AccentPalette.resolve("iceblue", systemColorsAvailable = true),
        )
    }

    @Test
    fun accentTextIsReadableOnBackgroundAndDialogs() {
        AccentPalette.entries.forEach {
            assertAtLeast(4.5, contrastRatio(it.accentText, base.background), "${it.key} on background")
            assertAtLeast(4.5, contrastRatio(it.accentText, base.dialog), "${it.key} on dialogs")
        }
    }

    @Test
    fun snackbarActionIsReadable() {
        AccentPalette.entries.forEach {
            assertAtLeast(4.5, contrastRatio(snackbarAction(it, base), base.surfaceHigh), "${it.key} snackbar action")
        }
        assertEquals(base.text, snackbarAction(AccentPalette.fromKey("neoncoral"), base))
        assertEquals(0xFF3FD1B4, snackbarAction(AccentPalette.default, base))
    }

    @Test
    fun contrastRatioMatchesKnownValues() {
        assertEquals(21.0, contrastRatio(0xFF000000, 0xFFFFFFFF), 0.01)
        assertEquals(1.0, contrastRatio(0xFF777777, 0xFF777777), 0.001)
    }

    @Test
    fun onAccentIsReadableOnAccent() {
        AccentPalette.entries.forEach { assertAtLeast(4.5, contrastRatio(it.onAccent, it.accent), it.key) }
    }

    @Test
    fun onlySteelBlueHasSeparateTextValue() {
        assertEquals(
            listOf("steelblue"),
            AccentPalette.entries.filter { it.accentText != it.accent }.map { it.key },
        )
    }

    @Test
    fun mainTextIsReadableOnAllSurfaces() {
        listOf(base.background, base.surface, base.surfaceHigh).forEach {
            assertAtLeast(4.5, contrastRatio(base.text, it), "text")
            assertAtLeast(4.5, contrastRatio(base.textSecondary, it), "secondary text")
        }
    }

    private fun assertAtLeast(minimum: Double, actual: Double, what: String) =
        assertTrue("$what: ${"%.2f".format(actual)} < $minimum", actual >= minimum)
}
