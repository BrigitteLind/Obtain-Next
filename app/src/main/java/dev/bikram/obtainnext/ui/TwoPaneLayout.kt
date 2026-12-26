package dev.bikram.obtainnext.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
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

// Closing a detail is the same navigation operation on both sides of the breakpoint.
internal fun twoPaneBackAction(appearanceOpen: Boolean, tab: Int, detailId: String?) = when {
    appearanceOpen -> TwoPaneBackAction.CLOSE_APPEARANCE
    tab != 0 -> TwoPaneBackAction.OPEN_APPS_TAB
    detailId != null -> TwoPaneBackAction.CLEAR_DETAIL
    else -> TwoPaneBackAction.EXIT_SYSTEM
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
        if (hasDetail) detail() else list()
        return
    }
    // Reserve the rail once, outside both panes, so it never squeezes the list controls.
    val bounds = Modifier.fillMaxSize().horizontalCutoutPadding()
    val colors = MiuixTheme.colorScheme
    CompositionLocalProvider(LocalTopBarStartInset provides { 0.dp }, LocalNavigationRail provides null) {
        Row(bounds) {
            Box(Modifier.width(listPaneWidthDp(width.value).dp).fillMaxHeight()) { list() }
            Box(Modifier.width(1.dp).fillMaxHeight().background(colors.onSurface.copy(alpha = 0.12f)))
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                if (hasDetail) detail() else Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Icon(AppSymbols.GridView, contentDescription = null, modifier = Modifier.size(48.dp), tint = colors.primary)
                    Text(stringResource(if (empty) R.string.tablet_no_apps_hint else R.string.tablet_select_app_hint),
                        color = colors.onSurfaceVariantSummary)
                }
            }
        }
    }
}
