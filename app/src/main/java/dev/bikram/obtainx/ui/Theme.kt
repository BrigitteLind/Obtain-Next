package dev.bikram.obtainx.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import dev.bikram.obtainx.R
import dev.bikram.obtainx.data.Settings
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeColorSpec
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

/** Accent seeds for Monet-style dynamic colors. null = follow the system wallpaper palette. */
val AccentSeeds: List<Color?> = listOf(
    null,
    Color(0xFF3482FF),
    Color(0xFF36D167),
    Color(0xFF7C4DFF),
    Color(0xFFFFB21D),
    Color(0xFFFF5722),
    Color(0xFFE91E63),
    Color(0xFF00BCD4),
)

val LocalAppDarkMode = staticCompositionLocalOf { false }
val LocalAppMonetEnabled = staticCompositionLocalOf { false }

@Composable
fun themeModeLabels(): List<String> = listOf(
    stringResource(R.string.theme_system),
    stringResource(R.string.theme_light),
    stringResource(R.string.theme_dark),
    stringResource(R.string.theme_monet_system),
    stringResource(R.string.theme_monet_light),
    stringResource(R.string.theme_monet_dark),
)

@Composable
fun paletteLabels(): List<String> = listOf(
    stringResource(R.string.palette_tonal_spot),
    stringResource(R.string.palette_neutral),
    stringResource(R.string.palette_vibrant),
    stringResource(R.string.palette_expressive),
    stringResource(R.string.palette_rainbow),
    stringResource(R.string.palette_fruit_salad),
    stringResource(R.string.palette_monochrome),
    stringResource(R.string.palette_fidelity),
    stringResource(R.string.palette_content),
    stringResource(R.string.palette_cmf),
)

@Composable
fun accentLabels(): List<String> = listOf(
    stringResource(R.string.accent_system),
    stringResource(R.string.accent_blue),
    stringResource(R.string.accent_green),
    stringResource(R.string.accent_purple),
    stringResource(R.string.accent_yellow),
    stringResource(R.string.accent_orange),
    stringResource(R.string.accent_pink),
    stringResource(R.string.accent_teal),
)

@Composable
fun ObtainXTheme(settings: Settings, content: @Composable () -> Unit) {
    val modeIndex = settings.themeMode.coerceIn(0, ColorSchemeMode.entries.size - 1)
    val mode = ColorSchemeMode.entries[modeIndex]
    val palette = ThemePaletteStyle.entries[settings.paletteStyle.coerceIn(0, ThemePaletteStyle.entries.size - 1)]
    val keyColor = AccentSeeds.getOrNull(settings.keyColorIndex)
    val isDark = when (settings.themeMode) {
        1, 4 -> false
        2, 5 -> true
        else -> isSystemInDarkTheme()
    }
    val monet = settings.themeMode >= 3
    val controller = remember(mode, palette, keyColor) {
        ThemeController(
            colorSchemeMode = mode,
            keyColor = keyColor,
            colorSpec = ThemeColorSpec.Spec2025,
            paletteStyle = palette,
        )
    }
    CompositionLocalProvider(
        LocalAppDarkMode provides isDark,
        LocalAppMonetEnabled provides monet,
    ) {
        MiuixTheme(controller = controller, content = content)
    }
}
