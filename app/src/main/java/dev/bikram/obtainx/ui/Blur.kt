package dev.bikram.obtainx.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Global switch for glass blur; mirrors `Settings.blurEnabled`. */
val LocalBlurEnabled = staticCompositionLocalOf { true }

/** Backdrop of the current top bar, sampled by [AdaptiveTopAppBar]. */
val LocalTopAppBarBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

/** Backdrop of the current page, sampled by glass dialogs, dropdowns and sheets. */
val LocalPageBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

/** Returns a backdrop only when blur is enabled and runtime shaders are available. */
@Composable
fun rememberBlurBackdrop(enabled: Boolean = LocalBlurEnabled.current): LayerBackdrop? {
    if (!enabled || !isRuntimeShaderSupported()) return null
    return rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
}

@Composable
fun rememberBlurEnabled(): State<Boolean> =
    rememberUpdatedState(LocalBlurEnabled.current && isRuntimeShaderSupported())

/**
 * Provides [LocalPageBackdrop] for the whole page so overlays (dialogs, dropdowns, search)
 * sample page content instead of sampling themselves. Nested calls reuse the outer backdrop.
 */
@Composable
fun PageBackdropBox(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (LocalPageBackdrop.current != null) {
        Box(modifier = modifier) { content() }
        return
    }
    val pageBackdrop = rememberBlurBackdrop()
    CompositionLocalProvider(LocalPageBackdrop provides pageBackdrop) {
        Box(
            modifier = modifier.then(
                if (pageBackdrop != null) Modifier.layerBackdrop(pageBackdrop) else Modifier,
            ),
        ) {
            content()
        }
    }
}

/**
 * Hosts the top bar and exposes [backdrop] to [AdaptiveTopAppBar]. The glass top app bar draws
 * its own progressive blur when blur is active, so no extra layer is needed here.
 */
@Composable
fun BlurredBar(
    backdrop: LayerBackdrop?,
    blurActive: Boolean = rememberBlurEnabled().value,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalTopAppBarBackdrop provides backdrop) {
        Box { content() }
    }
}
