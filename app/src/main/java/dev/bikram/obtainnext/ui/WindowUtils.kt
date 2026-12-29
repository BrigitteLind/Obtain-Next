package dev.bikram.obtainnext.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import top.yukonga.miuix.kmp.glass.GlassNavigationRailState

val LocalTopBarStartInset = staticCompositionLocalOf<() -> Dp> { { 0.dp } }

/** Only a visible rail can obstruct the title or search field when collapsed. */
val LocalNavigationRail = staticCompositionLocalOf<GlassNavigationRailState?> { null }

/** Window X of the rail viewport's physical left edge (after the rail's own window-inset padding). */
val LocalNavigationRailViewportStartPx = staticCompositionLocalOf { 0f }

val LocalHorizontalCutoutSides = staticCompositionLocalOf { WindowInsetsSides.Horizontal }

private val WideScreenMinWidth = 600.dp

/** Windows >= 600dp default to a rail unless the user prefers floating navigation. */
@Composable
fun rememberIsWideScreen(): Boolean = windowWidth() >= WideScreenMinWidth

@Composable
fun windowWidth(): Dp {
    val width = LocalWindowInfo.current.containerSize.width
    return with(LocalDensity.current) { width.toDp() }
}

@Composable
fun Modifier.sidebarStartInset(): Modifier {
    val startInset = LocalTopBarStartInset.current
    return layout { measurable, constraints ->
        val insetPx = startInset().roundToPx().coerceIn(0, constraints.maxWidth)
        if (insetPx == 0) {
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
        } else {
            val placeable = measurable.measure(constraints.offset(horizontal = -insetPx))
            layout(placeable.width + insetPx, placeable.height) {
                placeable.placeRelative(insetPx, 0)
            }
        }
    }
}

/**
 * Adds horizontal display-cutout / navigation-bar insets and, unless disabled, shifts content
 * right by the expanded navigation rail width. Applied after `layerBackdrop`.
 */
@Composable
fun Modifier.horizontalCutoutPadding(applySidebarInset: Boolean = true): Modifier = this
    .windowInsetsPadding(
        WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(LocalHorizontalCutoutSides.current),
    )
    .then(if (applySidebarInset) Modifier.sidebarStartInset() else Modifier)

@Composable
fun isInMultiWindowMode(): Boolean {
    val config = LocalConfiguration.current
    val context = LocalContext.current
    return config.screenWidthDp > 0 && context.findActivity()?.isInMultiWindowMode == true
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
