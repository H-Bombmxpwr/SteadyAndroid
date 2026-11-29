package com.hunter.steady.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.hunter.steady.domain.Meal

/** Port of 75/App/Theme.swift: five accent palettes, light/dark/system, domain tints. */
enum class ThemePalette(val raw: String, val label: String, val a: Color, val b: Color) {
    EMERALD("emerald", "Emerald", Color(0xFF34D399), Color(0xFF22D3EE)),
    OCEAN("ocean", "Ocean", Color(0xFF38BDF8), Color(0xFF6366F1)),
    SUNSET("sunset", "Sunset", Color(0xFFFB923C), Color(0xFFF43F5E)),
    VIOLET("violet", "Violet", Color(0xFFA78BFA), Color(0xFFEC4899)),
    ROSE("rose", "Rose", Color(0xFFFB7185), Color(0xFFFBBF24));
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } ?: EMERALD }
}

object Tints {
    val water = Color(0xFF38BDF8); val food = Color(0xFFFB923C); val weight = Color(0xFFA78BFA)
    val alcohol = Color(0xFFF59E0B); val supplement = Color(0xFF2DD4BF); val workout = Color(0xFFF43F5E)
    val photo = Color(0xFFEC4899); val sleep = Color(0xFF818CF8); val warn = Color(0xFFF59E0B); val danger = Color(0xFFE11D48)
    val flame = Brush.linearGradient(listOf(Color(0xFFF97316), Color(0xFFFBBF24)))
    fun meal(m: Meal?) = when (m) {
        Meal.BREAKFAST -> Color(0xFFFBBF24); Meal.MORNING_SNACK -> Color(0xFF34D399); Meal.LUNCH -> Color(0xFFFB923C)
        Meal.AFTERNOON_SNACK -> Color(0xFF2DD4BF); Meal.DINNER -> Color(0xFF818CF8); Meal.DESSERT -> Color(0xFFEC4899); null -> Color.Gray
    }
    fun density(d: String?) = when (d) { "green" -> Color(0xFF22C55E); "orange" -> Color(0xFFF59E0B); "red" -> Color(0xFFEF4444); else -> Color.Gray }
}

data class SteadyColors(val accent: Color, val accent2: Color, val background: Color, val surface: Color, val surface2: Color, val dark: Boolean) {
    val gradient get() = Brush.linearGradient(listOf(accent, accent2))
    val textDim get() = if (dark) Color.White.copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.55f)
}

val LocalSteady = staticCompositionLocalOf { SteadyColors(Color(0xFF34D399), Color(0xFF22D3EE), Color(0xFFF2F4F7), Color.White, Color(0xFFE4E8EE), false) }

@Composable
fun SteadyTheme(palette: ThemePalette, appearance: String, content: @Composable () -> Unit) {
    val dark = when (appearance) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val bg = if (dark) Color(0xFF0E1116) else Color(0xFFF2F4F7)
    val surface = if (dark) Color(0xFF171C24) else Color.White
    val surface2 = if (dark) Color(0xFF1F2630) else Color(0xFFE4E8EE)
    val scheme = if (dark) darkColorScheme(primary = palette.a, secondary = palette.b, background = bg, surface = surface,
        surfaceVariant = surface2, onPrimary = Color.Black, surfaceContainer = surface, surfaceContainerLow = surface, surfaceContainerHigh = surface2)
    else lightColorScheme(primary = palette.a, secondary = palette.b, background = bg, surface = surface, surfaceVariant = surface2,
        onPrimary = Color.Black, surfaceContainer = surface, surfaceContainerLow = surface, surfaceContainerHigh = surface2)
    androidx.compose.runtime.CompositionLocalProvider(LocalSteady provides SteadyColors(palette.a, palette.b, bg, surface, surface2, dark)) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
