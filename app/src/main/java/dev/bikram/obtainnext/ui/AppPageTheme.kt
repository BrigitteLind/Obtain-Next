package dev.bikram.obtainnext.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** The accent color derived from the current app icon while inside [AppPageIconTheme]. */
val LocalAppPageAccent = staticCompositionLocalOf<Color?> { null }

/**
 * Locally re-themes [content] (an app's detail page) from the colors of its icon.
 *
 * Miuix exposes `MiuixTheme.colorScheme` as a `Colors` value (not a CompositionLocal), so a local
 * override has to go through the `MiuixTheme(colors = ..., textStyles = ...)` overload. When
 * [enabled] is false, [iconBitmap] is null or the icon has no usable color, the content simply
 * keeps the global theme. Dialogs opened from [content] inherit the same composition locals.
 */
@Composable
fun AppPageIconTheme(
    enabled: Boolean,
    iconBitmap: ImageBitmap?,
    content: @Composable () -> Unit,
) {
    val base = MiuixTheme.colorScheme
    val dark = LocalAppDarkMode.current
    val palette by produceState<SeedPalette?>(initialValue = null, enabled, iconBitmap, dark) {
        value = if (enabled && iconBitmap != null) {
            withContext(Dispatchers.Default) {
                runCatching { paletteForBitmap(iconBitmap, dark) }.getOrNull()
            }
        } else {
            null
        }
    }
    val active = palette
    if (!enabled || iconBitmap == null || active == null) {
        content()
        return
    }
    val accent = Color(active.primary)
    val pageColors = remember(base, active, dark) {
        base.copy(
            primary = Color(active.primary),
            onPrimary = Color(active.onPrimary),
            primaryVariant = Color(active.primaryVariant),
            onPrimaryVariant = Color(active.onPrimaryVariant),
            primaryContainer = Color(active.primaryContainer),
            onPrimaryContainer = Color(active.onPrimaryContainer),
            surface = tint(base.surface, accent, if (dark) 0.10f else 0.05f),
            surfaceContainer = tint(base.surfaceContainer, accent, if (dark) 0.14f else 0.08f),
            surfaceVariant = tint(base.surfaceVariant, accent, if (dark) 0.12f else 0.08f),
            surfaceContainerHigh = tint(base.surfaceContainerHigh, accent, if (dark) 0.14f else 0.08f),
        )
    }
    CompositionLocalProvider(LocalAppPageAccent provides accent) {
        MiuixTheme(colors = pageColors, textStyles = MiuixTheme.textStyles) {
            content()
        }
    }
}

private fun tint(base: Color, accent: Color, fraction: Float): Color =
    Color(blendColor(base.toArgb(), accent.toArgb(), fraction))
