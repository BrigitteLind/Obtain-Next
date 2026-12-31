package dev.bikram.obtainnext.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.bikram.obtainnext.ObtainXViewModel
import dev.bikram.obtainnext.R
import dev.bikram.obtainnext.data.AppUiState
import dev.bikram.obtainnext.data.UpdateStatus
import dev.bikram.obtainnext.data.HealthReason
import dev.bikram.obtainnext.data.UpdateHealthReport
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardColors
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationRailDefaults
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassSearchOverlay
import top.yukonga.miuix.kmp.glass.GlassSearchOverlayDefaults
import top.yukonga.miuix.kmp.glass.glassSearchBarTransition
import top.yukonga.miuix.kmp.glass.rememberGlassSearchBarAlpha
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * Top avoidance for the search overlay bar so the collapsed rail capsule does not overlap it.
 * Applied only when the capsule's horizontal span intersects this container, smoothly scaling
 * with rail collapse progress (`1 - progress`) during morph transitions.
 */
internal fun resolveSearchTopPaddingAvoidance(
    railCollapsedStart: Dp,
    railCollapsedWidth: Dp,
    railViewportStartX: Dp,
    containerWindowStartX: Dp,
    containerWidth: Dp,
    capsuleClearance: Dp,
    railProgress: Float,
): Dp {
    if (railProgress >= 1f) return 0.dp
    if (!doesCollapsedCapsuleIntersectHorizontally(
            railCollapsedStart = railCollapsedStart,
            railCollapsedWidth = railCollapsedWidth,
            railViewportStartX = railViewportStartX,
            targetWindowStartX = containerWindowStartX,
            targetWidth = containerWidth,
        )
    ) {
        return 0.dp
    }
    return capsuleClearance * (1f - railProgress)
}

@Composable
fun AppListContent(
    vm: ObtainXViewModel,
    states: List<AppUiState>,
    refreshing: Boolean,
    downloading: Set<String>,
    progress: Map<String, Float>,
    busyInstalling: Set<String>,
    topBarExpandable: Boolean,
    cardCompact: Boolean,
    bottomPadding: Dp,
    onOpenDetail: (String) -> Unit,
    onGoAdd: () -> Unit,
    selectedAppId: String? = null,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val healthReports by vm.healthReports.collectAsState()
    val activeDownloads by vm.activeDownloads.collectAsState()
    var attentionOnly by rememberSaveable { mutableStateOf(false) }
    val visibleStates = remember(states, healthReports, attentionOnly) {
        states.filter { state ->
            !state.app.onDemandOnly &&
                (!attentionOnly || healthReports[state.app.id]?.needsAttention == true)
        }
    }
    val attentionCount = states.count {
        !it.app.onDemandOnly && healthReports[it.app.id]?.needsAttention == true
    }
    val updateCount = visibleStates.count { it.status == UpdateStatus.UPDATE_AVAILABLE }
    // Only apps the batch "Update all" would actually install are counted in the action chip.
    val actionableUpdateCount = states.count {
        !it.app.onDemandOnly && !it.app.trackOnly && it.status == UpdateStatus.UPDATE_AVAILABLE
    }
    val hasTrackedApps = states.any { !it.app.onDemandOnly }
    val showContextBar = actionableUpdateCount > 0 || activeDownloads.isNotEmpty() || attentionCount > 0
    val colors = MiuixTheme.colorScheme

    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    val blurActive = LocalBlurEnabled.current
    val barAlpha = rememberGlassSearchBarAlpha(searchExpanded)
    val queryState = remember { TextFieldState() }
    var searchRecent by rememberSaveable { mutableStateOf("") }
    var searchExit by remember { mutableStateOf<SearchExit?>(null) }
    val searchTriggerFocus = remember { FocusRequester() }
    val searchListState = rememberLazyListState()
    var searchBouncePx by remember { mutableFloatStateOf(0f) }
    val searchBridge = LocalSearchBridge.current
    var pendingFocusRestore by remember { mutableStateOf(false) }

    fun requestSearchClose(resultId: String? = null) {
        if (!searchExpanded) return
        val query = queryState.text.toString()
        if (query.isNotBlank()) searchRecent = query
        searchExit = SearchExit(query)
        searchExpanded = false
        if (resultId == null) pendingFocusRestore = true
    }

    LaunchedEffect(pendingFocusRestore) {
        if (pendingFocusRestore) {
            pendingFocusRestore = false
            if (!searchExpanded) {
                searchTriggerFocus.requestFocus()
            }
        }
    }

    LaunchedEffect(searchExpanded) {
        if (searchExpanded) searchExit = null
    }

    androidx.compose.runtime.SideEffect {
        if (searchBridge != null) {
            searchBridge.expanded = searchExpanded
            searchBridge.closeActive = { requestSearchClose(null) }
        }
    }
    androidx.compose.runtime.DisposableEffect(searchBridge) {
        onDispose {
            searchBridge?.expanded = false
            searchBridge?.closeActive = null
        }
    }

    val subtitle = when {
        states.isEmpty() -> stringResource(R.string.apps_subtitle_empty)
        updateCount > 0 -> stringResource(R.string.apps_subtitle_updates, visibleStates.size, updateCount)
        else -> stringResource(R.string.apps_subtitle_ok, visibleStates.size)
    }
    val searchLabel = stringResource(R.string.search_hint)
    val rail = LocalNavigationRail.current
    val railViewportStartPx = LocalNavigationRailViewportStartPx.current
    val density = LocalDensity.current
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var containerWindowStartPx by remember { mutableFloatStateOf(0f) }
    var containerWidthPx by remember { mutableIntStateOf(0) }
    val searchTopPadding = {
        if (rail == null) {
            0.dp
        } else {
            val capsuleClearance = with(GlassNavigationRailDefaults) {
                (Margin - statusBarTop).coerceAtLeast(CollapsedTop) + CollapsedHeight + 4.dp
            }
            with(density) {
                resolveSearchTopPaddingAvoidance(
                    railCollapsedStart = rail.collapsedStart,
                    railCollapsedWidth = rail.collapsedWidth,
                    railViewportStartX = railViewportStartPx.toDp(),
                    containerWindowStartX = containerWindowStartPx.toDp(),
                    containerWidth = containerWidthPx.toDp(),
                    capsuleClearance = capsuleClearance,
                    railProgress = rail.progress,
                )
            }
        }
    }

    BackHandler(enabled = searchExpanded) { requestSearchClose(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                containerWindowStartPx = coords.positionInWindow().x
                containerWidthPx = coords.size.width
            },
    ) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .focusProperties { onEnter = { if (searchExpanded) cancelFocusChange() } }
                .focusGroup()
                .then(if (searchExpanded) Modifier.clearAndSetSemantics { } else Modifier),
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                topBar = {
                    BlurredBar(backdrop = backdrop) {
                        AdaptiveTopAppBar(
                            title = stringResource(R.string.apps_title),
                            subtitle = subtitle,
                            expandable = topBarExpandable,
                            scrollBehavior = scrollBehavior,
                            contentModifier = Modifier.glassSearchBarTransition(
                                expanded = searchExpanded,
                                blurEnabled = LocalBlurEnabled.current,
                                barAlpha = { barAlpha.value },
                            ),
                            actions = {
                                TopBarIconButton(
                                    onClick = { searchExpanded = true },
                                    icon = AppSymbols.Search,
                                    contentDescription = stringResource(R.string.cd_search),
                                )
                                TopBarIconButton(
                                    onClick = { vm.refreshAll() },
                                    icon = AppSymbols.Refresh,
                                    contentDescription = stringResource(R.string.cd_refresh_all),
                                    enabled = !refreshing,
                                    isLoading = refreshing,
                                )
                            },
                        )
                    }
                },
            ) { innerPadding ->
                // Keep the entire scrolling surface behind the bar, including during a pull.
                // Only the refresh indicator and the first list item need a top offset.
                val contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding() + 6.dp,
                    bottom = bottomPadding + 24.dp,
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                        .horizontalCutoutPadding(),
                ) {
                    PullToRefresh(
                        isRefreshing = refreshing,
                        onRefresh = { vm.refreshAll() },
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = contentPadding,
                        refreshTexts = listOf(
                            stringResource(R.string.refresh_pull),
                            stringResource(R.string.refresh_release),
                            stringResource(R.string.refresh_checking),
                            stringResource(R.string.refresh_finished),
                        ),
                    ) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .scrollEndHaptic()
                                .overScrollVertical(scrollBehavior)
                                .nestedScroll(scrollBehavior.nestedScrollConnection),
                            overscrollEffect = null,
                            contentPadding = contentPadding,
                        ) {
                            // Always present so the bar can expand and collapse inside the list
                            // without leaving a gap when there is nothing contextual to show.
                            item(key = "context_bar") {
                                AppListContextBar(
                                    visible = showContextBar,
                                    updateCount = actionableUpdateCount,
                                    refreshing = refreshing,
                                    attentionCount = attentionCount,
                                    attentionOnly = attentionOnly,
                                    onUpdateAll = { vm.updateAll() },
                                    onToggleAttention = { attentionOnly = !attentionOnly },
                                    cancelQueueAction = {
                                        if (activeDownloads.isNotEmpty()) {
                                            ContextActionChip(
                                                text = stringResource(
                                                    R.string.context_cancel_queue_count,
                                                    activeDownloads.size,
                                                ),
                                                icon = AppSymbols.Close1,
                                                contentDescription = stringResource(R.string.cancel_download_queue),
                                                onClick = { vm.cancelAllDownloads() },
                                            )
                                        }
                                    },
                                )
                            }
                            if (visibleStates.isEmpty()) {
                                item(key = "empty") {
                                    if (attentionOnly && hasTrackedApps) {
                                        HealthEmptyState(onShowAll = { attentionOnly = false })
                                    } else {
                                        EmptyState(onGoAdd)
                                    }
                                }
                            } else {
                                items(visibleStates, key = { it.app.id }) { state ->
                                    AppCard(
                                        modifier = Modifier.animateItem(),
                                        state = state,
                                        selected = state.app.id == selectedAppId,
                                        compact = cardCompact,
                                        downloading = downloading.contains(state.app.id),
                                        // busyInstalling is reserved at enqueue time, so a queued
                                        // item is "busy" too; queued only excludes active transfer.
                                        queued = activeDownloads.contains(state.app.id) &&
                                            !downloading.contains(state.app.id),
                                        progress = progress[state.app.id],
                                        busy = busyInstalling.contains(state.app.id),
                                        health = healthReports[state.app.id],
                                        onClick = { onOpenDetail(state.app.id) },
                                        onCancelDownload = { vm.cancelDownload(state.app.id) },
                                        onAction = {
                                            when (state.status) {
                                                UpdateStatus.UPDATE_AVAILABLE, UpdateStatus.NOT_INSTALLED ->
                                                    vm.downloadAndInstall(state.app.id)

                                                UpdateStatus.UP_TO_DATE -> vm.openApp(state.app.packageName)
                                            }
                                        },
                                    )
                                }
                                item(key = "footer") {
                                    Text(
                                        text = stringResource(R.string.footer_pull),
                                        style = MiuixTheme.textStyles.footnote2,
                                        color = colors.onSurfaceVariantSummary,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 6.dp, bottom = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

        GlassSearchOverlay(
            expanded = searchExpanded,
            onDismissRequest = { requestSearchClose(null) },
            queryState = queryState,
            modifier = Modifier.fillMaxSize(),
            horizontalInsetsModifier = Modifier.horizontalCutoutPadding(),
            topInsets = WindowInsets.statusBars,
            searchTopPadding = searchTopPadding,
            label = searchLabel,
            blurEnabled = blurActive,
            scrollOffset = {
                if (searchListState.layoutInfo.totalItemsCount == 0) {
                    0f
                } else if (searchListState.firstVisibleItemIndex == 0) {
                    searchListState.firstVisibleItemScrollOffset.toFloat() - searchBouncePx
                } else {
                    searchListState.firstVisibleItemScrollOffset.toFloat()
                }
            },
            searchIcon = AppSymbols.Search,
            closeIcon = AppSymbols.Close1,
        ) { query ->
            val exit = searchExit
            SearchResults(
                states = states,
                healthReports = healthReports,
                query = exit?.query ?: query,
                topPadding = statusBarTop + searchTopPadding() + GlassSearchOverlayDefaults.BarHeight + GlassSearchOverlayDefaults.VerticalPadding * 2,
                bottomPadding = bottomPadding,
                listState = searchListState,
                onBounceChanged = { searchBouncePx = it },
                onRestoreRecent = if (exit == null && query.isBlank() && searchRecent.isNotBlank()) {
                    {
                        val recent = searchRecent
                        queryState.edit { replace(0, length, recent) }
                    }
                } else {
                    null
                },
                onOpen = { id ->
                    requestSearchClose(id)
                    onOpenDetail(id)
                },
            )
        }
    }
}

/**
 * Contextual action bar shown above the list only when there is something to act on:
 * pending updates, an active download queue, or apps that need attention.
 */
@Composable
private fun AppListContextBar(
    visible: Boolean,
    updateCount: Int,
    refreshing: Boolean,
    attentionCount: Int,
    attentionOnly: Boolean,
    onUpdateAll: () -> Unit,
    onToggleAttention: () -> Unit,
    cancelQueueAction: @Composable () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = GlassMotion.expandEnter,
        exit = GlassMotion.expandExit,
        label = "appListContextBar",
    ) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (updateCount > 0) {
                ContextActionChip(
                    text = stringResource(R.string.context_update_all_count, updateCount),
                    icon = AppSymbols.Update,
                    onClick = onUpdateAll,
                    enabled = !refreshing,
                    emphasized = true,
                )
            }
            cancelQueueAction()
            if (attentionCount > 0) {
                ContextActionChip(
                    text = stringResource(R.string.context_health_attention_count, attentionCount),
                    icon = AppSymbols.Filter,
                    onClick = onToggleAttention,
                    emphasized = attentionOnly,
                )
            }
        }
    }
}

@Composable
private fun ContextActionChip(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    emphasized: Boolean = false,
    contentDescription: String? = null,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        minHeight = 36.dp,
        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        colors = if (emphasized) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors(),
    ) {
        Icon(imageVector = icon, contentDescription = contentDescription, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Text(text = text, style = MiuixTheme.textStyles.footnote1)
    }
}

@Composable
private fun HealthEmptyState(onShowAll: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .squircleBackground(colors.secondaryContainer, 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = AppSymbols.Ok,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    tint = colors.onSecondaryContainer,
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = stringResource(R.string.health_empty_title),
                style = MiuixTheme.textStyles.title3,
                color = colors.onBackground,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.health_empty_desc),
                style = MiuixTheme.textStyles.body2,
                color = colors.onSurfaceVariantSummary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onShowAll,
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text(
                    text = stringResource(R.string.health_show_all),
                    color = colors.onPrimary,
                    style = MiuixTheme.textStyles.button,
                )
            }
        }
    }
}

private class SearchExit(val query: String)

@Composable
private fun SearchResults(
    states: List<AppUiState>,
    healthReports: Map<String, UpdateHealthReport>,
    query: String,
    topPadding: Dp,
    bottomPadding: Dp,
    listState: LazyListState,
    onBounceChanged: (Float) -> Unit,
    onRestoreRecent: (() -> Unit)?,
    onOpen: (String) -> Unit,
) {
    val trimmed = query.trim()
    val results = remember(states, trimmed) {
        if (trimmed.isEmpty()) {
            states
        } else {
            states.filter { state ->
                val app = state.app
                app.name.contains(trimmed, ignoreCase = true) ||
                    app.author.contains(trimmed, ignoreCase = true) ||
                    app.packageName?.contains(trimmed, ignoreCase = true) == true
            }
        }
    }
    LaunchedEffect(trimmed) { listState.scrollToItem(0) }
    if (results.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .horizontalCutoutPadding(),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.search_empty),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        return
    }
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .overScrollVertical(onOffsetChanged = { onBounceChanged(it) })
            .horizontalCutoutPadding()
            .sidebarStartInset(),
        overscrollEffect = null,
        contentPadding = PaddingValues(
            top = topPadding,
            bottom = bottomPadding + 24.dp,
        ),
    ) {
        if (onRestoreRecent != null) {
            item(key = "restore_recent_search") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                ) {
                    TextButton(
                        text = stringResource(R.string.search_restore_last),
                        onClick = onRestoreRecent,
                    )
                }
            }
        }
        items(results, key = { it.app.id }) { state ->
            Card(
                modifier = Modifier
                    .animateItem()
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 10.dp),
                onClick = { onOpen(state.app.id) },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(state.app, 40.dp, 12.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = state.app.name,
                            style = MiuixTheme.textStyles.title4,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = listOfNotNull(
                                state.app.author.takeIf { it.isNotBlank() },
                                state.app.latestVersion ?: state.installedVersion,
                                stringResource(R.string.track_badge_only).takeIf { state.app.trackOnly },
                                stringResource(R.string.track_badge_on_demand).takeIf { state.app.onDemandOnly },
                                healthBadgeText(healthReports[state.app.id]),
                            ).joinToString(" · ").ifBlank { state.app.url },
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyState(onGoAdd: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .squircleBackground(colors.secondaryContainer, 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = AppSymbols.Install,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    tint = colors.onSecondaryContainer,
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = stringResource(R.string.empty_title),
                style = MiuixTheme.textStyles.title3,
                color = colors.onBackground,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.empty_desc),
                style = MiuixTheme.textStyles.body2,
                color = colors.onSurfaceVariantSummary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onGoAdd,
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Icon(
                    imageVector = AppSymbols.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = colors.onPrimary,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.empty_add),
                    color = colors.onPrimary,
                    style = MiuixTheme.textStyles.button,
                )
            }
        }
    }
}

@Composable
private fun AppCard(
    modifier: Modifier = Modifier,
    selected: Boolean,
    state: AppUiState,
    compact: Boolean,
    downloading: Boolean,
    queued: Boolean,
    progress: Float?,
    busy: Boolean,
    health: UpdateHealthReport?,
    onClick: () -> Unit,
    onCancelDownload: () -> Unit,
    onAction: () -> Unit,
) {
    val app = state.app
    val colors = MiuixTheme.colorScheme
    val cardColor by animateColorAsState(
        targetValue = if (selected) {
            lerp(colors.surfaceContainer, colors.primary, 0.14f)
        } else {
            colors.surfaceContainer
        },
        animationSpec = tween(durationMillis = 220),
        label = "appCardSelection",
    )
    val animatedProgress by animateFloatAsState(
        targetValue = if (downloading) (progress ?: 0f).coerceIn(0f, 1f) else 0f,
        animationSpec = GlassMotion.progressSpec,
        label = "appCardProgress",
    )
    val statusStage = when {
        downloading -> CardStatusStage.Downloading
        queued -> CardStatusStage.Queued
        busy -> CardStatusStage.Busy
        state.status == UpdateStatus.UPDATE_AVAILABLE -> CardStatusStage.Update
        state.status == UpdateStatus.UP_TO_DATE -> CardStatusStage.UpToDate
        else -> CardStatusStage.Other
    }
    val actionStage = when {
        downloading || queued -> CardActionStage.Cancel
        busy -> CardActionStage.Busy
        state.status == UpdateStatus.UPDATE_AVAILABLE && !app.trackOnly -> CardActionStage.Update
        state.status == UpdateStatus.NOT_INSTALLED && app.latestApkUrl != null && !app.trackOnly ->
            CardActionStage.Install

        state.status == UpdateStatus.UP_TO_DATE && state.installedVersion != null -> CardActionStage.Open
        else -> CardActionStage.None
    }
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = if (compact) 6.dp else 12.dp),
        onClick = onClick,
        colors = CardColors(color = cardColor, contentColor = colors.onSurface),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (selected) Modifier.semantics { this.selected = true } else Modifier)
                .padding(horizontal = 14.dp, vertical = if (compact) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (compact) AppIcon(app, 40.dp, 12.dp) else AppIcon(app)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = app.name,
                        style = MiuixTheme.textStyles.title4,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (app.pinned) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = AppSymbols.Pin,
                            contentDescription = stringResource(R.string.cd_pinned),
                            modifier = Modifier.size(14.dp),
                            tint = colors.primary,
                        )
                    }
                    if (app.trackOnly) {
                        Spacer(Modifier.width(4.dp))
                        StatusBadge(
                            text = stringResource(R.string.track_badge_only),
                            container = colors.secondaryContainer,
                            content = colors.onSecondaryContainer,
                        )
                    }
                    if (app.onDemandOnly) {
                        Spacer(Modifier.width(4.dp))
                        StatusBadge(
                            text = stringResource(R.string.track_badge_on_demand),
                            container = colors.secondaryContainer,
                            content = colors.onSecondaryContainer,
                        )
                    }
                    healthBadgeText(health)?.let { badge ->
                        Spacer(Modifier.width(4.dp))
                        StatusBadge(
                            text = badge,
                            container = colors.errorContainer,
                            content = colors.onErrorContainer,
                        )
                    }
                }
                if (!compact) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = listOfNotNull(
                            app.author.takeIf { it.isNotBlank() },
                            app.sourceType.localizedShort(),
                        ).distinct().joinToString(" · "),
                        style = MiuixTheme.textStyles.footnote2,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(if (compact) 2.dp else 6.dp))

                AnimatedContent(
                    targetState = statusStage,
                    transitionSpec = { GlassMotion.stateIn togetherWith GlassMotion.stateOut },
                    label = "appCardStatus",
                ) { stage ->
                    when (stage) {
                        CardStatusStage.Downloading -> Column {
                            Text(
                                text = if (progress != null) {
                                    stringResource(R.string.downloading_progress, (animatedProgress * 100).toInt())
                                } else {
                                    stringResource(R.string.downloading)
                                },
                                style = MiuixTheme.textStyles.footnote1,
                                color = colors.primary,
                            )
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = animatedProgress,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        CardStatusStage.Queued -> Text(
                            text = stringResource(R.string.download_queued),
                            style = MiuixTheme.textStyles.footnote1,
                            color = colors.primary,
                        )

                        CardStatusStage.Busy -> Text(
                            text = stringResource(R.string.installing),
                            style = MiuixTheme.textStyles.footnote1,
                            color = colors.primary,
                        )

                        CardStatusStage.Update -> Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusBadge(
                                text = stringResource(R.string.badge_update),
                                container = colors.primaryContainer,
                                content = colors.onPrimaryContainer,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    R.string.version_arrow,
                                    state.installedVersion.orEmpty(),
                                    app.latestVersion.orEmpty(),
                                ),
                                style = MiuixTheme.textStyles.footnote1,
                                color = colors.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        CardStatusStage.UpToDate -> Text(
                            text = stringResource(R.string.up_to_date_with_version, state.installedVersion.orEmpty()),
                            style = MiuixTheme.textStyles.footnote1,
                            color = colors.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        CardStatusStage.Other -> Text(
                            text = app.latestVersion?.let {
                                stringResource(R.string.latest_version_short, it)
                            } ?: stringResource(R.string.not_installed),
                            style = MiuixTheme.textStyles.footnote1,
                            color = colors.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (state.status != UpdateStatus.UPDATE_AVAILABLE && state.status != UpdateStatus.NOT_INSTALLED && app.lastError != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = app.lastError,
                        style = MiuixTheme.textStyles.footnote2,
                        color = colors.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))

            AnimatedContent(
                targetState = actionStage,
                transitionSpec = { GlassMotion.stateIn togetherWith GlassMotion.stateOut },
                contentAlignment = Alignment.CenterEnd,
                label = "appCardAction",
            ) { stage ->
                when (stage) {
                    CardActionStage.Cancel -> Row(verticalAlignment = Alignment.CenterVertically) {
                        if (downloading) {
                            Text(
                                text = "${(animatedProgress * 100).toInt()}%",
                                style = MiuixTheme.textStyles.footnote1,
                                color = colors.primary,
                            )
                        }
                        TextButton(
                            text = stringResource(R.string.common_cancel),
                            onClick = onCancelDownload,
                            minHeight = 34.dp,
                            insideMargin = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            textStyle = MiuixTheme.textStyles.footnote1,
                        )
                    }

                    CardActionStage.Busy -> Text(
                        text = "…",
                        style = MiuixTheme.textStyles.footnote1,
                        color = colors.primary,
                    )

                    CardActionStage.Update -> Button(
                        onClick = onAction,
                        minHeight = 34.dp,
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Icon(
                            imageVector = AppSymbols.Update,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = colors.onPrimary,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.action_update),
                            style = MiuixTheme.textStyles.footnote1,
                            color = colors.onPrimary,
                        )
                    }

                    CardActionStage.Install -> Button(
                        onClick = onAction,
                        minHeight = 34.dp,
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                        colors = ButtonDefaults.buttonColors(),
                    ) {
                        Icon(
                            imageVector = AppSymbols.Download,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = colors.onSecondaryVariant,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.action_install),
                            style = MiuixTheme.textStyles.footnote1,
                            color = colors.onSecondaryVariant,
                        )
                    }

                    CardActionStage.Open -> TextButton(
                        text = stringResource(R.string.action_open),
                        onClick = onAction,
                        minHeight = 34.dp,
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                        textStyle = MiuixTheme.textStyles.footnote1,
                    )

                    CardActionStage.None -> Unit
                }
            }
        }
    }
}

private enum class CardStatusStage { Downloading, Queued, Busy, Update, UpToDate, Other }

private enum class CardActionStage { Cancel, Busy, Update, Install, Open, None }

@Composable
private fun healthBadgeText(health: UpdateHealthReport?): String? = when {
    health == null || health.dismissed -> null
    HealthReason.FAILED_CHECKS in health.activeReasons -> stringResource(R.string.health_badge_failing)
    HealthReason.STALE_VERSION in health.activeReasons || health.noSuccessfulCheck ->
        stringResource(R.string.health_badge_stale)
    else -> null
}
