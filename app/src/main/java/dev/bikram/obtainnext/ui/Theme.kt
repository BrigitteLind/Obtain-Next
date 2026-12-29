package dev.bikram.obtainnext.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import dev.bikram.obtainnext.R
import dev.bikram.obtainnext.data.Settings
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.squircle.LocalSquircleEnabled
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeColorSpec
import top.yukonga.miuix.kmp.theme.ThemeController

val LocalAppDarkMode = staticCompositionLocalOf { false }

@Composable
fun themeModeLabels(): List<String> = listOf(
    stringResource(R.string.theme_system),
    stringResource(R.string.theme_light),
    stringResource(R.string.theme_dark),
)

@Composable
fun ObtainXTheme(settings: Settings, content: @Composable () -> Unit) {
    val mode = when (settings.themeMode) {
        1 -> ColorSchemeMode.Light
        2 -> ColorSchemeMode.Dark
        else -> ColorSchemeMode.System
    }
    val isDark = when (settings.themeMode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    val controller = remember(mode) {
        ThemeController(
            colorSchemeMode = mode,
            colorSpec = ThemeColorSpec.Spec2025,
        )
    }
    CompositionLocalProvider(
        LocalAppDarkMode provides isDark,
        LocalSquircleEnabled provides settings.smoothCorners,
    ) {
        MiuixTheme(controller = controller, content = content)
    }
}
