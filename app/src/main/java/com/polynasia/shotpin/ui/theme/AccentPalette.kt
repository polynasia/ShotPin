package com.polynasia.shotpin.ui.theme

import kotlin.math.pow

/**
 * Accent colors as plain ARGB values (no Compose types) so the palette stays unit-testable.
 * Taken over from ReelSeek; keys are stored in the settings.
 *
 * - accent: filled surfaces (buttons, switches, selection)
 * - onAccent: text and icons on an accent surface
 * - accentText: accent as text or outline on the dark background
 */
data class AccentDef(
    val key: String,
    val name: String,
    val accent: Long,
    val onAccent: Long,
    val accentText: Long,
)

/** What the user picked: one of the fixed accents, or the system (wallpaper) colors. */
sealed interface AccentChoice {
    data class Fixed(val def: AccentDef) : AccentChoice
    data object System : AccentChoice
}

object AccentPalette {
    const val DEFAULT_KEY = "tropicalteal"
    const val SYSTEM_KEY = "system"

    /** Display order: one color family per row of three. */
    val entries: List<AccentDef> = listOf(
        AccentDef("mintlagoon", "Mint lagoon", 0xFF8FDDB8, 0xFF08241A, 0xFF8FDDB8),
        AccentDef("tropicalteal", "Tropical teal", 0xFF3FD1B4, 0xFF062019, 0xFF3FD1B4),
        AccentDef("petrol", "Petrol", 0xFF2EC4B6, 0xFF062320, 0xFF2EC4B6),
        AccentDef("mermaidblue", "Mermaid blue", 0xFF17C3C9, 0xFF04201F, 0xFF17C3C9),
        AccentDef("iceblue", "Ice blue", 0xFF5AB0FF, 0xFF04182B, 0xFF5AB0FF),
        // Lighter text value, as in ReelSeek.
        AccentDef("steelblue", "Steel blue", 0xFF7CA7D8, 0xFF0A1626, 0xFF8DB4E2),
        AccentDef("orange", "Orange", 0xFFF2A93B, 0xFF1A1305, 0xFFF2A93B),
        AccentDef("solarlava", "Solar lava", 0xFFFFA51F, 0xFF2A1503, 0xFFFFA51F),
        AccentDef("solarlava2", "Solar lava 2", 0xFFFFB21A, 0xFF2A1503, 0xFFFFB21A),
        AccentDef("coral", "Coral", 0xFFFF7A5C, 0xFF2A0E07, 0xFFFF7A5C),
        AccentDef("neoncoral", "Neon coral", 0xFFFF4D6D, 0xFF2A0610, 0xFFFF4D6D),
        AccentDef("neoncoral2", "Neon coral 2", 0xFFFF5F7E, 0xFF2A0610, 0xFFFF5F7E),
    )

    val default: AccentDef = entries.first { it.key == DEFAULT_KEY }

    /** Unknown, missing or retired keys fall back to the default accent. */
    fun fromKey(key: String?): AccentDef = entries.firstOrNull { it.key == key } ?: default

    /**
     * Resolves a stored key. "system" needs wallpaper colors (Android 12+); without them it
     * falls back to the default accent like any unknown key.
     */
    fun resolve(key: String?, systemColorsAvailable: Boolean): AccentChoice =
        if (key == SYSTEM_KEY && systemColorsAvailable) AccentChoice.System else AccentChoice.Fixed(fromKey(key))
}

/** WCAG 2.x contrast ratio of two opaque ARGB colors (1.0 to 21.0). */
fun contrastRatio(a: Long, b: Long): Double {
    fun luminance(argb: Long): Double {
        fun channel(shift: Int): Double {
            val c = ((argb shr shift) and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }
    val (light, dark) = listOf(luminance(a), luminance(b)).sortedDescending()
    return (light + 0.05) / (dark + 0.05)
}

/**
 * Action color on the snackbar surface ([BaseColors.surfaceHigh]): the accent text where it
 * stays readable, otherwise the main text color (Neon coral would be 4.2:1).
 */
fun snackbarAction(def: AccentDef, base: BaseColors): Long =
    if (contrastRatio(def.accentText, base.surfaceHigh) >= 4.5) def.accentText else base.text

/**
 * Neutral base colors of one brightness mode. Only [DARK] exists for now; a light mode adds
 * a LIGHT instance (and light variants of the accents) without changing the theme code.
 */
data class BaseColors(
    val background: Long,
    val surface: Long,
    val surfaceHigh: Long,
    val outline: Long,
    val text: Long,
    val textSecondaryLight: Long,
    val textSecondary: Long,
    val textMuted: Long,
    val error: Long,
    val onError: Long,
    /** Dialogs and menus; kept at [surface] so accent text keeps >= 4.5:1 on them. */
    val dialog: Long,
) {
    companion object {
        val DARK = BaseColors(
            background = 0xFF121417,
            surface = 0xFF1C1F24,
            surfaceHigh = 0xFF2A2F36,
            outline = 0xFF3A414C,
            text = 0xFFECEEF1,
            textSecondaryLight = 0xFFC3C8CF,
            textSecondary = 0xFF9AA1AB,
            textMuted = 0xFF8B939E,
            error = 0xFFE88A80,
            onError = 0xFF2A0E0B,
            dialog = 0xFF1C1F24,
        )
    }
}
