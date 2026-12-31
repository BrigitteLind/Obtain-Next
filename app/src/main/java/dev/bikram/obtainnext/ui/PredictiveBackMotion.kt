package dev.bikram.obtainnext.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.bikram.obtainnext.data.PredictiveBackStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Per-layer visual transform for predictive back. Kept pure and Compose-free so unit tests can
 * verify the finger-following curve and the exact resting endpoints for seamless commits.
 *
 * @param translationXFraction translation as a fraction of the page width (positive = right).
 * @param scale uniform scale factor around the center.
 * @param alpha layer alpha (1 = fully opaque).
 * @param scrimAlpha dim scrim drawn between the revealed page and the leaving page.
 */
internal data class PredictiveBackLayerSpec(
    val translationXFraction: Float,
    val scale: Float,
    val alpha: Float,
    val scrimAlpha: Float = 0f,
)

internal fun predictiveBackFrontSpec(
    style: PredictiveBackStyle,
    progress: Float,
    rtl: Boolean,
): PredictiveBackLayerSpec {
    val p = progress.coerceIn(0f, 1f)
    val sign = if (rtl) -1f else 1f
    return when (style) {
        // Miuix MiuixDefault pop: leaving page slides the full width toward the trailing edge.
        PredictiveBackStyle.MIUIX -> PredictiveBackLayerSpec(
            translationXFraction = sign * p,
            scale = 1f,
            alpha = 1f,
        )
        // AOSP stock predictive-back crossfade: current window scales down toward the swipe direction and fades.
        PredictiveBackStyle.AOSP -> PredictiveBackLayerSpec(
            translationXFraction = sign * 0.2f * p,
            scale = 1f - 0.12f * p,
            alpha = 1f - p,
        )
    }
}

internal fun predictiveBackBackSpec(
    style: PredictiveBackStyle,
    progress: Float,
    rtl: Boolean,
): PredictiveBackLayerSpec {
    val p = progress.coerceIn(0f, 1f)
    val d = 1f - p
    val sign = if (rtl) -1f else 1f
    return when (style) {
        // MiuixDefault covered page: -25% parallax offset and 0.9 alpha under a 0.5 scrim, both easing to identity.
        PredictiveBackStyle.MIUIX -> PredictiveBackLayerSpec(
            translationXFraction = -sign * 0.25f * d,
            scale = 1f,
            alpha = 1f - 0.1f * d,
            scrimAlpha = 0.5f * d,
        )
        // AOSP covered page: grows from 90% scale back to 100% while crossfading in.
        PredictiveBackStyle.AOSP -> PredictiveBackLayerSpec(
            translationXFraction = 0f,
            scale = 0.9f + 0.1f * p,
            alpha = 0.75f + 0.25f * p,
            scrimAlpha = 0.15f * d,
        )
    }
}

private class PredictiveSessionCounter {
    var value: Int = 0
}

/**
 * Shared back-gesture container supporting both switchable predictive styles and classic back.
 *
 * When [predictiveEnabled] is on and [backAction] is not [TwoPaneBackAction.EXIT_SYSTEM], a
 * `PredictiveBackHandler` tracks the OS back stream 1:1 with the finger:
 * - Gesture completion animates the current style to its resting endpoint, then performs
 *   [onCommitBack] with programmatic transitions suppressed ([LocalPredictiveBackSuppress]) so the
 *   destination page never animates twice.
 * - Gesture cancellation (`CancellationException` from the back flow) springs back to progress 0.
 * - Non-gesture back events (3-button navigation, keyboard) close the flow with zero events and also
 *   play the commit animation cleanly.
 *
 * When [predictiveEnabled] is off, falls back to a standard [BackHandler] while the root page
 * (`EXIT_SYSTEM`) is left to the system back-to-home animation.
 */
@Composable
internal fun PredictiveBackContainer(
    predictiveEnabled: Boolean,
    backAction: TwoPaneBackAction,
    style: PredictiveBackStyle,
    onCommitBack: (TwoPaneBackAction) -> Unit,
    modifier: Modifier = Modifier,
    underlyingContent: @Composable (TwoPaneBackAction) -> Unit,
    content: @Composable () -> Unit,
) {
    val progressAnim = remember { Animatable(0f) }
    var sessionActive by remember { mutableStateOf(false) }
    var activeAction by remember { mutableStateOf<TwoPaneBackAction?>(null) }
    var suppressTransitions by remember { mutableStateOf(false) }
    val counter = remember { PredictiveSessionCounter() }
    val currentOnCommit by rememberUpdatedState(onCommitBack)
    val currentStyle by rememberUpdatedState(style)

    LaunchedEffect(suppressTransitions) {
        if (suppressTransitions) {
            // Let AnimatedContent / Crossfade / AppPanes swap to the committed target without transitions.
            withFrameNanos { }
            withFrameNanos { }
            suppressTransitions = false
        }
    }

    LaunchedEffect(predictiveEnabled) {
        if (!predictiveEnabled && sessionActive) {
            counter.value += 1
            progressAnim.stop()
            progressAnim.snapTo(0f)
            sessionActive = false
            activeAction = null
        }
    }

    BackHandler(enabled = !predictiveEnabled && backAction != TwoPaneBackAction.EXIT_SYSTEM) {
        onCommitBack(backAction)
    }

    PredictiveBackHandler(enabled = predictiveEnabled && backAction != TwoPaneBackAction.EXIT_SYSTEM) { events ->
        val action = backAction
        counter.value += 1
        val mySession = counter.value
        progressAnim.stop()

        val commitSpec = when (style) {
            PredictiveBackStyle.MIUIX -> spring(
                dampingRatio = 1f,
                stiffness = 300f,
                visibilityThreshold = 0.0025f,
            )
            PredictiveBackStyle.AOSP -> tween(
                durationMillis = 200,
                easing = FastOutLinearInEasing,
            )
        }
        val cancelSpec = when (style) {
            PredictiveBackStyle.MIUIX -> spring(
                dampingRatio = 1f,
                stiffness = 300f,
                visibilityThreshold = 0.0025f,
            )
            PredictiveBackStyle.AOSP -> tween(
                durationMillis = 220,
                easing = FastOutSlowInEasing,
            )
        }

        try {
            activeAction = action
            sessionActive = true
            events.collect { event ->
                progressAnim.snapTo(event.progress.coerceIn(0f, 1f))
            }

            // Flow closed normally: commit back. For non-predictive back this also animates from 0.
            progressAnim.animateTo(targetValue = 1f, animationSpec = commitSpec)
            if (mySession == counter.value) {
                suppressTransitions = true
                sessionActive = false
                activeAction = null
                progressAnim.snapTo(0f)
                currentOnCommit(action)
            }
        } catch (cancelled: CancellationException) {
            if (mySession == counter.value) {
                withContext(NonCancellable) {
                    progressAnim.animateTo(targetValue = 0f, animationSpec = cancelSpec)
                    if (mySession == counter.value) {
                        sessionActive = false
                        activeAction = null
                    }
                }
            }
            throw cancelled
        }
    }

    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val cornerShape = RoundedCornerShape(if (style == PredictiveBackStyle.MIUIX) 28.dp else 32.dp)

    Box(modifier = modifier) {
        val action = activeAction
        if (sessionActive && action != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val spec = predictiveBackBackSpec(currentStyle, progressAnim.value, rtl)
                        translationX = spec.translationXFraction * size.width
                        scaleX = spec.scale
                        scaleY = spec.scale
                        alpha = spec.alpha
                        shape = cornerShape
                        clip = true
                    },
            ) {
                underlyingContent(action)
            }
            // Scrim sits above the revealed page and below the leaving page (Miuix dimAmount curve).
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .graphicsLayer {
                        alpha = predictiveBackBackSpec(currentStyle, progressAnim.value, rtl).scrimAlpha
                    },
            )
        }

        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (sessionActive) {
                        val spec = predictiveBackFrontSpec(currentStyle, progressAnim.value, rtl)
                        translationX = spec.translationXFraction * size.width
                        scaleX = spec.scale
                        scaleY = spec.scale
                        alpha = spec.alpha
                        shape = cornerShape
                        clip = progressAnim.value > 0.001f && progressAnim.value < 0.999f
                    }
                },
        ) {
            CompositionLocalProvider(
                LocalPredictiveBackSuppress provides suppressTransitions,
                content = content,
            )
        }
    }
}
