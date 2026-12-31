package dev.bikram.obtainnext.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.bikram.obtainnext.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal fun shouldUseTwoPane(widthDp: Float) = widthDp >= 840f
internal fun listPaneWidthDp(widthDp: Float) = (widthDp * 0.36f).coerceIn(300f, 420f)
internal fun shouldAutoSelect(split: Boolean, tab: Int, detailId: String?, closed: Boolean) =
    split && tab == 0 && detailId == null && !closed

internal enum class TwoPaneBackAction { CLOSE_APPEARANCE, OPEN_APPS_TAB, CLEAR_DETAIL, EXIT_SYSTEM }

/** When true, predictive back has already animated the pop and route swaps must not animate again. */
internal val LocalPredictiveBackSuppress = staticCompositionLocalOf { false }

// Closing a detail is the same navigation operation on both sides of the breakpoint.
internal fun twoPaneBackAction(appearanceOpen: Boolean, tab: Int, detailId: String?) = when {
    appearanceOpen -> TwoPaneBackAction.CLOSE_APPEARANCE
    tab != 0 -> TwoPaneBackAction.OPEN_APPS_TAB
    detailId != null -> TwoPaneBackAction.CLEAR_DETAIL
    else -> TwoPaneBackAction.EXIT_SYSTEM
}

/**
 * Shared motion tokens for the whole app. Everything stays quick and restrained
 * (180–280 ms or a moderately damped spring) so navigation feels immediate, not showy.
 */
internal object GlassMotion {
    /** Bottom bar slide-in: a slightly under-damped spring that settles without wobble. */
    fun barExpand(): FiniteAnimationSpec<IntOffset> = spring(
        dampingRatio = 0.86f,
        stiffness = Spring.StiffnessMediumLow,
        visibilityThreshold = IntOffset(1, 1),
    )

    /** Bottom bar slide-out: direct and bounce-free so it clears the content quickly. */
    fun barCollapse(): FiniteAnimationSpec<IntOffset> = tween(
        durationMillis = 220,
        easing = FastOutSlowInEasing,
    )

    /** Full-page horizontal push (open) / pop (back). */
    val pageEnterSpec: FiniteAnimationSpec<IntOffset> = tween(durationMillis = 260, easing = FastOutSlowInEasing)
    val pageExitSpec: FiniteAnimationSpec<IntOffset> = tween(durationMillis = 220, easing = FastOutSlowInEasing)

    val fadeInSpec: FiniteAnimationSpec<Float> = tween(durationMillis = 200)
    val fadeOutSpec: FiniteAnimationSpec<Float> = tween(durationMillis = 140)
    val crossfadeSpec: FiniteAnimationSpec<Float> = tween(durationMillis = 220, easing = FastOutSlowInEasing)

    /** Download progress interpolation: linear so frequent updates never starve a slow-in ramp. */
    val progressSpec: FiniteAnimationSpec<Float> = tween(durationMillis = 200, easing = LinearEasing)

    /** Per-app detail entrance (used when the wide-pane detail swaps apps in place). */
    val screenInSpec: FiniteAnimationSpec<Float> = tween(durationMillis = 240, easing = FastOutSlowInEasing)

    /** Layout size changes for expanding / collapsing blocks. */
    val sizeChangeSpec: FiniteAnimationSpec<IntSize> = tween(durationMillis = 240, easing = FastOutSlowInEasing)

    /** Expand / collapse of conditional page sections. */
    val expandEnter: EnterTransition =
        expandVertically(
            animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
            expandFrom = Alignment.Top,
        ) + fadeIn(animationSpec = tween(durationMillis = 180, delayMillis = 20))
    val expandExit: ExitTransition =
        shrinkVertically(
            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
            shrinkTowards = Alignment.Top,
        ) + fadeOut(animationSpec = tween(durationMillis = 120))

    /** Tiny scale + fade used when swapping action / status states in place. */
    val stateIn: EnterTransition =
        scaleIn(initialScale = 0.985f, animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)) +
            fadeIn(animationSpec = tween(durationMillis = 200))
    val stateOut: ExitTransition = fadeOut(animationSpec = tween(durationMillis = 120))
}

@Composable
internal fun AppPanes(
    width: Dp,
    hasDetail: Boolean,
    empty: Boolean,
    list: @Composable () -> Unit,
    detail: @Composable () -> Unit,
) {
    if (!shouldUseTwoPane(width.value)) {
        // Mirror the push / pop direction in RTL so "forward" always comes from the end edge.
        val directionSign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
        val suppressTransition = LocalPredictiveBackSuppress.current
        AnimatedContent(
            targetState = hasDetail,
            transitionSpec = {
                if (suppressTransition) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else if (targetState) {
                    // List -> detail: the detail page pushes in from the end edge while the
                    // list recedes a quarter width and fades, keeping focus on the new page.
                    (slideInHorizontally(animationSpec = GlassMotion.pageEnterSpec) { fullWidth ->
                        directionSign * fullWidth
                    } + fadeIn(animationSpec = GlassMotion.fadeInSpec)) togetherWith
                        (slideOutHorizontally(animationSpec = GlassMotion.pageExitSpec) { fullWidth ->
                            -directionSign * fullWidth / 4
                        } + fadeOut(animationSpec = GlassMotion.fadeOutSpec))
                } else {
                    // Detail -> list (back): reverse the motion so the pop feels physical.
                    (slideInHorizontally(animationSpec = GlassMotion.pageEnterSpec) { fullWidth ->
                        -directionSign * fullWidth / 4
                    } + fadeIn(animationSpec = GlassMotion.fadeInSpec)) togetherWith
                        (slideOutHorizontally(animationSpec = GlassMotion.pageExitSpec) { fullWidth ->
                            directionSign * fullWidth
                        } + fadeOut(animationSpec = GlassMotion.fadeOutSpec))
                }
            },
            label = "listDetailPane",
        ) { showDetail ->
            if (showDetail) detail() else list()
        }
        return
    }
    // Reserve the rail once, outside both panes, so it never squeezes the list controls.
    val bounds = Modifier.fillMaxSize().horizontalCutoutPadding()
    val colors = MiuixTheme.colorScheme
    CompositionLocalProvider(LocalTopBarStartInset provides { 0.dp }) {
        Row(bounds) {
            Box(Modifier.width(listPaneWidthDp(width.value).dp).fillMaxHeight()) { list() }
            Box(Modifier.width(1.dp).fillMaxHeight().background(colors.onSurface.copy(alpha = 0.12f)))
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Crossfade(
                    targetState = hasDetail,
                    animationSpec = if (LocalPredictiveBackSuppress.current) snap() else GlassMotion.crossfadeSpec,
                    label = "detailPane",
                ) { showDetail ->
                    if (showDetail) {
                        detail()
                    } else {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(AppSymbols.GridView, contentDescription = null, modifier = Modifier.size(48.dp), tint = colors.primary)
                            Spacer(Modifier.height(16.dp))
                            Text(
                                stringResource(if (empty) R.string.tablet_no_apps_hint else R.string.tablet_select_app_hint),
                                color = colors.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Keeps the last non-null value around while an exit transition is playing so the
 * collapsing content does not blank out mid-animation.
 */
@Composable
internal fun <T : Any> rememberLastNonNull(value: T?): T? {
    val last = remember { mutableStateOf(value) }
    SideEffect { if (value != null) last.value = value }
    return value ?: last.value
}
