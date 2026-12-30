package com.hunter.steady.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.hunter.steady.domain.Meal

/** Port of 75/App/Theme.swift: five accent palettes, light/dark/system, domain tints. */
enum class ThemePalette(val raw: String, val label: String, val a: Color, val b: Color) {
    EMERALD("emerald", "Emerald", Color(0xFF34D399), Color(0xFF22D3EE)),
    OCEAN("ocean", "Ocean", Color(0xFF38BDF8), Color(0xFF6366F1)),
    SUNSET("sunset", "Sunset", Color(0xFFFB923C), Color(0xFFF43F5E)),
    VIOLET("violet", "Violet", Color(0xFFA78BFA), Color(0xFFEC4899)),
    ROSE("rose", "Rose", Color(0xFFFB7185), Color(0xFFFBBF24));
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } ?: SUNSET }
}

object Tints {
    val water = Color(0xFF38BDF8); val food = Color(0xFFFB923C); val weight = Color(0xFFA78BFA)
    val alcohol = Color(0xFFF59E0B); val supplement = Color(0xFF2DD4BF); val workout = Color(0xFFF43F5E)
    val macro = Color(0xFFF59E0B); val photo = Color(0xFFEC4899); val sleep = Color(0xFF818CF8); val warn = Color(0xFFF59E0B); val danger = Color(0xFFE11D48)
    val flame = Brush.linearGradient(listOf(Color(0xFFF97316), Color(0xFFFBBF24)))
    fun meal(m: Meal?) = when (m) {
        Meal.BREAKFAST -> Color(0xFFFBBF24); Meal.MORNING_SNACK -> Color(0xFF34D399); Meal.LUNCH -> Color(0xFFFB923C)
        Meal.AFTERNOON_SNACK -> Color(0xFF2DD4BF); Meal.DINNER -> Color(0xFF818CF8); Meal.DESSERT -> Color(0xFFEC4899); null -> Color.Gray
    }
    fun density(d: String?) = when (d) { "green" -> Color(0xFF22C55E); "orange" -> Color(0xFFF59E0B); "red" -> Color(0xFFEF4444); else -> Color.Gray }
}

data class SteadyColors(val accent: Color, val accent2: Color, val background: Color, val surface: Color, val surface2: Color, val dark: Boolean) {
    val gradient get() = Brush.linearGradient(listOf(accent, accent2))
    val primary get() = if (dark) Color.White else Color.Black
    val textDim get() = primary.copy(alpha = 0.55f)
    val hairline get() = primary.copy(alpha = 0.08f)
    /** Text and glyphs on an accent fill. The accents are bright, so dark ink reads where white washed out. */
    val onAccent get() = Color(0xFF0A0D13)
}

val LocalSteady = staticCompositionLocalOf { SteadyColors(Color(0xFFFB923C), Color(0xFFF43F5E), Color(0xFF0A0D13), Color(0xFF141922), Color(0xFF212834), true) }

@Composable
fun SteadyTheme(palette: ThemePalette, appearance: String, content: @Composable () -> Unit) {
    val dark = when (appearance) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val bg = if (dark) Color(0xFF0A0D13) else Color(0xFFEFF2F7)
    val surface = if (dark) Color(0xFF141922) else Color.White
    val surface2 = if (dark) Color(0xFF212834) else Color(0xFFE4E8EE)
    val ink = Color(0xFF0A0D13); val text = if (dark) Color.White else Color(0xFF0A0D13)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val line = (if (dark) Color.White else Color.Black).copy(alpha = 0.16f)
    val scheme = base.copy(primary = palette.a, onPrimary = ink, primaryContainer = palette.a.copy(alpha = 0.18f), onPrimaryContainer = text,
        secondary = palette.b, onSecondary = ink, secondaryContainer = palette.a.copy(alpha = 0.18f), onSecondaryContainer = text,
        tertiary = palette.b, background = bg, onBackground = text, surface = surface, onSurface = text, surfaceVariant = surface2,
        onSurfaceVariant = text.copy(alpha = 0.7f), surfaceTint = Color.Transparent, outline = text.copy(alpha = 0.35f), outlineVariant = line,
        surfaceContainerLowest = surface, surfaceContainer = surface, surfaceContainerLow = surface, surfaceContainerHigh = surface, surfaceContainerHighest = surface2,
        error = Tints.danger)
    androidx.compose.runtime.CompositionLocalProvider(LocalSteady provides SteadyColors(palette.a, palette.b, bg, surface, surface2, dark)) {
        MaterialTheme(colorScheme = scheme) {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides text, content = content)
        }
    }
}

/** Big numbers: condensed, and fixed-width so they don't jitter as they change. An instrument's readout. */
private val condensed = FontFamily(listOf(FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { Font(DeviceFontFamilyName("sans-serif-condensed"), it) })
fun readout(size: Int, weight: FontWeight = FontWeight.SemiBold) = TextStyle(fontFamily = condensed, fontSize = size.sp, fontWeight = weight, fontFeatureSettings = "tnum")
