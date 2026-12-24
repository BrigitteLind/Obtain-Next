package dev.bikram.obtainx.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import dev.bikram.obtainx.R
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical as miuixOverScrollVertical

private fun Modifier.topBarStartInset(startInset: () -> Dp): Modifier = layout { measurable, constraints ->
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

/**
 * Adaptive glass top app bar: expands on phones, stays compact on wide screens, and shifts its
 * content right when the navigation rail is expanded.
 */
@Composable
fun AdaptiveTopAppBar(
    title: String,
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
    subtitle: String = "",
    expandable: Boolean = !rememberIsWideScreen(),
    scrollBehavior: ScrollBehavior? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
) {
    val backdrop = LocalTopAppBarBackdrop.current
    val startInset = LocalTopBarStartInset.current
    val blurEnabled = LocalBlurEnabled.current
    val resolvedContentScrolled by remember(scrollBehavior) {
        computedStateOf {
            scrollBehavior?.state?.let { it.contentOffset < -1f || it.overscrollOffset < -1f } ?: false
        }
    }
    GlassTopAppBar(
        title = title,
        isContentScrolled = resolvedContentScrolled,
        modifier = modifier,
        contentModifier = contentModifier.topBarStartInset(startInset),
        expandable = expandable,
        progressiveBlur = blurEnabled && backdrop != null,
        backdrop = backdrop,
        subtitle = subtitle,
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
    if (!enabled || isLoading) {
        Box(
            modifier = modifier
                .size(GlassTopAppBarDefaults.ButtonSize)
                .background(GlassTopAppBarDefaults.buttonFill(), CircleShape)
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    disabled()
                    this.contentDescription = contentDescription
                },
            contentAlignment = Alignment.Center,
        ) {
            if (isLoading) {
                CircularProgressIndicator(size = 20.dp, strokeWidth = 2.dp)
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint.copy(alpha = 0.38f),
                    modifier = Modifier.size(28.dp),
                )
            }
        }
        return
    }
    GlassIconButton(
        onClick = onClick,
        modifier = modifier,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(28.dp),
        )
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
