package dev.bikram.obtainnext.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Global switch for glass blur; mirrors `Settings.blurEnabled`. */
val LocalBlurEnabled = staticCompositionLocalOf { true }

/** The progressive band can be disabled without disabling glass on buttons and dialogs. */
val LocalTopBarBlur = staticCompositionLocalOf { true }

/** Backdrop of the current top bar, sampled by [AdaptiveTopAppBar]. */
val LocalTopAppBarBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

/** Backdrop of the whole screen (including bars and rail), sampled by glass dialogs, dropdowns and sheets. */
val LocalPageBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

/** Returns a backdrop only when blur is enabled and runtime shaders are available. */
@Composable
fun rememberBlurBackdrop(enabled: Boolean = LocalBlurEnabled.current): LayerBackdrop? {
    if (!enabled || !isRuntimeShaderSupported()) return null
    return rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
}

/**
 * Hosts the top bar and exposes [backdrop] to [AdaptiveTopAppBar]. The glass top app bar draws
 * its own progressive blur when blur is active, so no extra layer is needed here.
 */
@Composable
fun BlurredBar(
    backdrop: LayerBackdrop?,
    blurActive: Boolean = LocalBlurEnabled.current,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalTopAppBarBackdrop provides backdrop.takeIf { blurActive }) {
        Box { content() }
    }
}


/** Lets the outer navigation bars dismiss an in-page search before handling their own actions. */
internal class SearchBridge {
    var expanded: Boolean = false
    var closeActive: (() -> Unit)? = null
}

internal val LocalSearchBridge = androidx.compose.runtime.staticCompositionLocalOf<SearchBridge?> { null }
