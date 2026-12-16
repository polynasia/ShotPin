package com.polynasia.shotpin.ui.theme

import android.os.Build
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext

/** Colors Material 3 has no role for. */
@Immutable
data class ShotPinColors(
    /** Accent as text or outline on the background (differs from primary for Steel blue). */
    val accentText: Color,
    val textSecondaryLight: Color,
    val textMuted: Color,
)

val LocalShotPinColors = staticCompositionLocalOf {
    themeExtras(AccentPalette.default, BaseColors.DARK)
}

/**
 * Text cursor and selection handles keep the default accent whatever the user picks, like
 * the system elements in ReelSeek (colorAccent there).
 */
val FixedCursorColor = Color(AccentPalette.default.accent)

@Composable
fun ShotPinTheme(choice: AccentChoice, content: @Composable () -> Unit) {
    val base = BaseColors.DARK
    val (scheme, extras) = when {
        // resolve() only yields System on Android 12+; the check repeats that for lint.
        choice is AccentChoice.System && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val dynamic = dynamicDarkColorScheme(LocalContext.current)
            dynamic to ShotPinColors(
                accentText = dynamic.primary,
                textSecondaryLight = dynamic.onSurface,
                textMuted = dynamic.onSurfaceVariant,
            )
        }
        else -> {
            val def = (choice as? AccentChoice.Fixed)?.def ?: AccentPalette.default
            fixedScheme(def, base) to themeExtras(def, base)
        }
    }
    CompositionLocalProvider(LocalShotPinColors provides extras) {
        MaterialTheme(colorScheme = scheme) {
            // Inside MaterialTheme: it provides its own selection colors from primary.
            CompositionLocalProvider(
                LocalTextSelectionColors provides TextSelectionColors(
                    handleColor = FixedCursorColor,
                    backgroundColor = FixedCursorColor.copy(alpha = 0.4f),
                ),
                content = content,
            )
        }
    }
}

private fun themeExtras(def: AccentDef, base: BaseColors) = ShotPinColors(
    accentText = Color(def.accentText),
    textSecondaryLight = Color(base.textSecondaryLight),
    textMuted = Color(base.textMuted),
)

/**
 * Every role standard components read is set, so nothing falls back to Material's purple
 * defaults (FABs use primaryContainer, selected chips secondaryContainer, snackbars the
 * inverse roles, dialogs and menus the surface containers).
 */
fun fixedScheme(def: AccentDef, base: BaseColors): ColorScheme {
    val accent = Color(def.accent)
    val onAccent = Color(def.onAccent)
    val background = Color(base.background)
    val surface = Color(base.surface)
    val surfaceHigh = Color(base.surfaceHigh)
    val dialog = Color(base.dialog)
    val text = Color(base.text)
    // Tonal fill for selected chips and banners; a full accent would be too loud there.
    val tonal = lerp(surface, accent, 0.25f)
    return darkColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = accent,
        onPrimaryContainer = onAccent,
        inversePrimary = Color(snackbarAction(def, base)), // snackbar action on inverseSurface
        secondary = accent,
        onSecondary = onAccent,
        secondaryContainer = tonal,
        onSecondaryContainer = text,
        tertiary = accent,
        onTertiary = onAccent,
        tertiaryContainer = tonal,
        onTertiaryContainer = text,
        background = background,
        onBackground = text,
        surface = surface,
        onSurface = text,
        surfaceVariant = surfaceHigh,
        onSurfaceVariant = Color(base.textSecondary),
        surfaceTint = Color.Transparent,
        inverseSurface = surfaceHigh,
        inverseOnSurface = text,
        error = Color(base.error),
        onError = Color(base.onError),
        errorContainer = lerp(surface, Color(base.error), 0.25f),
        onErrorContainer = text,
        outline = Color(base.outline),
        outlineVariant = surfaceHigh,
        scrim = Color.Black,
        surfaceBright = surfaceHigh,
        surfaceDim = background,
        surfaceContainerLowest = background,
        surfaceContainerLow = surface,
        surfaceContainer = dialog,
        surfaceContainerHigh = dialog,
        surfaceContainerHighest = surfaceHigh,
    )
}
