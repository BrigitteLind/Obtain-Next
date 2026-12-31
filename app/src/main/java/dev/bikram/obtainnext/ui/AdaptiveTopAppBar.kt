package dev.bikram.obtainnext.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.onConsumedWindowInsetsChanged
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.bikram.obtainnext.R
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical as miuixOverScrollVertical

/**
 * Defaults to a compact title on wide screens. The expanded rail takes up the same inset as
 * the page content, and the collapsed rail leaves a capsule in the center of the title row.
 */

/** Below this width a compact title + subtitle cannot read cleanly beside the capsule. */
internal val TopBarMinReadableTitleWidth = 140.dp

/** Leading control zone reserved before estimating compact title room (icon + spacing). */
internal val TopBarLeadingControlReserve = 36.dp

/** Matches Miuix `TopAppBarDefaults.TitleControlSpacing`. */
internal val TopBarControlTitleSpacing = 12.dp

/**
 * Pure horizontal overlap check between the rail's collapsed capsule rectangle and a target
 * rectangle measured in the same (window) X coordinate space.
 */
internal fun doesCollapsedCapsuleIntersectHorizontally(
    railCollapsedStart: Dp,
    railCollapsedWidth: Dp,
    railViewportStartX: Dp,
    targetWindowStartX: Dp,
    targetWidth: Dp,
): Boolean {
    if (railCollapsedWidth <= 0.dp || targetWidth <= 0.dp) return false
    val capsuleStartX = railViewportStartX + railCollapsedStart
    val capsuleEndX = capsuleStartX + railCollapsedWidth
    val targetEndX = targetWindowStartX + targetWidth
    return capsuleStartX < targetEndX && capsuleEndX > targetWindowStartX
}

/**
 * Remaining horizontal leading inset that `TopAppBarLayout` will still apply after ancestor
 * `windowInsetsPadding` modifiers have consumed part (or all) of the display-cutout /
 * navigation-bar insets. Uses union (max, not sum) and excludes consumed insets.
 */
internal fun remainingWindowStartInset(
    displayCutout: WindowInsets,
    navigationBars: WindowInsets,
    consumedInsets: WindowInsets,
    density: Density,
    layoutDirection: LayoutDirection,
): Int = displayCutout.union(navigationBars).exclude(consumedInsets).getLeft(density, layoutDirection)

/**
 * Resolves `centerObstructionStart` for `GlassTopAppBar` in the bar's own coordinate space.
 *
 * - Returns [Dp.Unspecified] when there is no collapsed capsule or it does not horizontally
 *   intersect this bar (e.g. a narrow left list pane beside a centered capsule).
 * - Returns `0.dp` when the capsule reaches the bar's leading origin, when available leading
 *   room is narrower than [TopBarMinReadableTitleWidth] on a compact (`expandable = false`) bar,
 *   or under RTL (Miuix's left-obstruction placement is LTR-oriented). `0.dp` uses Miuix's native
 *   obstruction transition to fade out the compact title/subtitle smoothly without affecting
 *   `largeTitle` or trailing `actions`.
 * - Otherwise returns the local capsule start so Miuix left-aligns and ellipsizes the title to
 *   the left of the capsule.
 */
internal fun resolveCenterObstructionStart(
    railExpanded: Boolean,
    railCollapsedStart: Dp,
    railCollapsedWidth: Dp,
    railViewportStartX: Dp,
    barWindowStartX: Dp,
    barWidth: Dp,
    barStartInsetPadding: Dp = 0.dp,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    expandable: Boolean = false,
): Dp {
    if (railExpanded || !doesCollapsedCapsuleIntersectHorizontally(
            railCollapsedStart = railCollapsedStart,
            railCollapsedWidth = railCollapsedWidth,
            railViewportStartX = railViewportStartX,
            targetWindowStartX = barWindowStartX,
            targetWidth = barWidth,
        )
    ) {
        return Dp.Unspecified
    }

    if (layoutDirection != LayoutDirection.Ltr) return 0.dp
    val capsuleStartX = railViewportStartX + railCollapsedStart
    val localObstructionStart = capsuleStartX - (barWindowStartX + barStartInsetPadding)
    if (localObstructionStart <= 0.dp) return 0.dp
    val availableTitleWidth = localObstructionStart - TopBarLeadingControlReserve - TopBarControlTitleSpacing
    if (!expandable && availableTitleWidth < TopBarMinReadableTitleWidth) return 0.dp
    return localObstructionStart
}

@Composable
fun AdaptiveTopAppBar(
    title: String,
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
    subtitle: String = "",
    titleAlpha: () -> Float = { 1f },
    expandable: Boolean = !rememberIsWideScreen(),
    scrollBehavior: ScrollBehavior? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
) {
    val backdrop = LocalTopAppBarBackdrop.current
    val rail = LocalNavigationRail.current
    val railViewportStartPx = LocalNavigationRailViewportStartPx.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    var barWindowStartPx by remember { mutableFloatStateOf(0f) }
    var barWidthPx by remember { mutableIntStateOf(0) }
    val topBarStartInset = LocalTopBarStartInset.current
    var consumedWindowInsets by remember { mutableStateOf(WindowInsets(0, 0, 0, 0)) }
    // Miuix TopAppBarLayout applies displayCutout then navigationBars horizontal padding after
    // `contentModifier` (GlassTopAppBar `defaultWindowInsetsPadding = true`); each windowInsetsPadding
    // already excludes insets consumed by ancestors such as TwoPaneLayout's horizontalCutoutPadding.
    val barHorizontalStartPaddingPx = remainingWindowStartInset(
        displayCutout = WindowInsets.displayCutout,
        navigationBars = WindowInsets.navigationBars,
        consumedInsets = consumedWindowInsets,
        density = density,
        layoutDirection = layoutDirection,
    )
    val resolvedContentScrolled by remember(scrollBehavior) {
        computedStateOf {
            scrollBehavior?.state?.let { it.contentOffset < -1f || it.overscrollOffset < -1f } ?: false
        }
    }
    GlassTopAppBar(
        title = title,
        isContentScrolled = resolvedContentScrolled,
        modifier = modifier,
        contentModifier = contentModifier
            .onConsumedWindowInsetsChanged { consumedWindowInsets = it }
            .onGloballyPositioned { coords ->
                barWindowStartPx = coords.positionInWindow().x
                barWidthPx = coords.size.width
            }
            .sidebarStartInset(),
        centerObstructionStart = run {
            if (rail == null) {
                Dp.Unspecified
            } else {
                with(density) {
                    // sidebarStartInset shifts the bar's content inside the outer bar box measured above.
                    val sidebarInsetPx = topBarStartInset().roundToPx().coerceIn(0, barWidthPx)
                    val barContentWindowStartPx = barWindowStartPx +
                        (if (layoutDirection == LayoutDirection.Ltr) sidebarInsetPx else 0)
                    resolveCenterObstructionStart(
                        railExpanded = rail.expanded,
                        railCollapsedStart = rail.collapsedStart,
                        railCollapsedWidth = rail.collapsedWidth,
                        railViewportStartX = railViewportStartPx.toDp(),
                        barWindowStartX = barContentWindowStartPx.toDp(),
                        barWidth = (barWidthPx - sidebarInsetPx).toDp(),
                        barStartInsetPadding = barHorizontalStartPaddingPx.toDp(),
                        layoutDirection = layoutDirection,
                        expandable = expandable,
                    )
                }
            }
        },
        expandable = expandable,
        progressiveBlur = LocalBlurEnabled.current && LocalTopBarBlur.current && backdrop != null,
        backdrop = backdrop,
        subtitle = subtitle,
        titleAlpha = titleAlpha,
        scrollBehavior = scrollBehavior,
        navigationIcon = navigationIcon,
        actions = { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() } },
        bottomContent = bottomContent,
    )
}

@Composable
fun BackNavigationIcon(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    GlassIconButton(
        onClick = onClick,
        modifier = modifier,
    ) {
        Icon(
            imageVector = AppSymbols.ChevronBackward,
            contentDescription = stringResource(R.string.common_back),
            tint = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier
                .size(28.dp)
                .mirrorInRtl(LocalLayoutDirection.current),
        )
    }
}

@Composable
fun TopBarIconButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    tint: Color = MiuixTheme.colorScheme.onSurface,
) {
    val interactive = enabled || isLoading
    // Keep the spinner at full alpha while loading; only a truly disabled icon dims.
    val contentAlpha by animateFloatAsState(
        targetValue = if (interactive) 1f else 0.38f,
        animationSpec = tween(durationMillis = 180),
        label = "topBarIconAlpha",
    )
    GlassIconButton(
        onClick = { if (enabled && !isLoading) onClick() },
        modifier = modifier.semantics(mergeDescendants = true) {
            role = Role.Button
            this.contentDescription = contentDescription
            if (!interactive) disabled()
        },
    ) {
        AnimatedContent(
            targetState = isLoading,
            transitionSpec = {
                ContentTransform(
                    targetContentEnter = fadeIn(animationSpec = tween(180)) +
                        scaleIn(
                            animationSpec = tween(200, easing = FastOutSlowInEasing),
                            initialScale = 0.6f,
                        ),
                    initialContentExit = fadeOut(animationSpec = tween(120)) +
                        scaleOut(
                            animationSpec = tween(140, easing = FastOutSlowInEasing),
                            targetScale = 0.6f,
                        ),
                    // The icon and the spinner share the same slot; no need to animate a size change.
                    sizeTransform = SizeTransform(clip = false),
                )
            },
            label = "topBarIconContent",
        ) { loading ->
            if (loading) {
                CircularProgressIndicator(size = 20.dp, strokeWidth = 2.dp)
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint.copy(alpha = tint.alpha * contentAlpha),
                    modifier = Modifier.size(28.dp),
                )
            }
        }
    }
}

@Composable
fun Modifier.overScrollVertical(scrollBehavior: ScrollBehavior): Modifier {
    val state = scrollBehavior.state
    val onOffsetChanged: (Float) -> Unit = remember(state) {
        { state.overscrollOffset = it }
    }
    return miuixOverScrollVertical(onOffsetChanged = onOffsetChanged)
}
