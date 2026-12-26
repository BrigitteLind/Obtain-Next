package dev.bikram.obtainnext.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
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
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationRailDefaults
import top.yukonga.miuix.kmp.glass.GlassSearchOverlay
import top.yukonga.miuix.kmp.glass.glassSearchBarTransition
import top.yukonga.miuix.kmp.glass.rememberGlassSearchBarAlpha
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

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
    val colors = MiuixTheme.colorScheme

    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    val barAlpha = rememberGlassSearchBarAlpha(searchExpanded)

    val subtitle = when {
        states.isEmpty() -> stringResource(R.string.apps_subtitle_empty)
        updateCount > 0 -> stringResource(R.string.apps_subtitle_updates, visibleStates.size, updateCount)
        else -> stringResource(R.string.apps_subtitle_ok, visibleStates.size)
    }
    val searchLabel = stringResource(R.string.search_hint)
    val rail = LocalNavigationRail.current
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val searchTopPadding = {
        if (rail == null) 0.dp else with(GlassNavigationRailDefaults) {
            val capsuleTop = (Margin - statusBarTop).coerceAtLeast(CollapsedTop)
            (capsuleTop + CollapsedHeight + 4.dp) * (1f - rail.progress)
        }
    }

    BackHandler(enabled = searchExpanded) { searchExpanded = false }

    Box(modifier = Modifier.fillMaxSize()) {
        PageBackdropBox(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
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
                                TopBarIconButton(
                                    onClick = { vm.updateAll() },
                                    icon = AppSymbols.Update,
                                    contentDescription = stringResource(R.string.cd_update_all),
                                    enabled = updateCount > 0 && !refreshing,
                                    tint = if (updateCount > 0 && !refreshing) colors.primary else colors.onSurface,
                                )
                                TopBarIconButton(
                                    onClick = { vm.cancelAllDownloads() },
                                    icon = AppSymbols.Close1,
                                    contentDescription = stringResource(R.string.cancel_download_queue),
                                    enabled = activeDownloads.isNotEmpty(),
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
                            if (visibleStates.isEmpty()) {
                                item(key = "empty") {
                                    EmptyState(onGoAdd)
                                }
                            } else {
                                item(key = "health_filter") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        TextButton(
                                            text = stringResource(R.string.health_section_title),
                                            onClick = { attentionOnly = !attentionOnly },
                                            enabled = attentionCount > 0 || attentionOnly,
                                            insideMargin = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            textStyle = MiuixTheme.textStyles.footnote1,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "$attentionCount",
                                            style = MiuixTheme.textStyles.footnote2,
                                            color = colors.onSurfaceVariantSummary,
                                        )
                                    }
                                }
                                items(visibleStates, key = { it.app.id }) { state ->
                                    AppCard(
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
                onDismissRequest = { searchExpanded = false },
                scrollMaterialThreshold = Dp.Unspecified,
                modifier = Modifier.fillMaxSize(),
                horizontalInsetsModifier = Modifier.horizontalCutoutPadding(),
                searchTopPadding = searchTopPadding,
                label = searchLabel,
                blurEnabled = LocalBlurEnabled.current,
                searchIcon = AppSymbols.Search,
                closeIcon = AppSymbols.Close1,
            ) { query ->
                SearchResults(
                    states = states,
                    healthReports = healthReports,
                    query = query,
                    topPadding = statusBarTop + searchTopPadding() + 84.dp,
                    bottomPadding = bottomPadding,
                    onOpen = { id ->
                        searchExpanded = false
                        onOpenDetail(id)
                    },
                )
            }
        }
    }
}

@Composable
private fun SearchResults(
    states: List<AppUiState>,
    healthReports: Map<String, UpdateHealthReport>,
    query: String,
    topPadding: Dp,
    bottomPadding: Dp,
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
    val listState = rememberLazyListState()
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
            .horizontalCutoutPadding(),
        contentPadding = PaddingValues(
            top = topPadding,
            bottom = bottomPadding + 24.dp,
        ),
    ) {
        items(results, key = { it.app.id }) { state ->
            Card(
                modifier = Modifier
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
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = if (compact) 6.dp else 12.dp),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (selected) Modifier.background(colors.primary.copy(alpha = 0.15f))
                        .semantics { this.selected = true } else Modifier,
                )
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

                when {
                    downloading -> {
                        Text(
                            text = if (progress != null) {
                                stringResource(R.string.downloading_progress, (progress * 100).toInt())
                            } else {
                                stringResource(R.string.downloading)
                            },
                            style = MiuixTheme.textStyles.footnote1,
                            color = colors.primary,
                        )
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = progress ?: 0f,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    queued -> {
                        Text(
                            text = stringResource(R.string.download_queued),
                            style = MiuixTheme.textStyles.footnote1,
                            color = colors.primary,
                        )
                    }

                    busy -> {
                        Text(
                            text = stringResource(R.string.installing),
                            style = MiuixTheme.textStyles.footnote1,
                            color = colors.primary,
                        )
                    }

                    state.status == UpdateStatus.UPDATE_AVAILABLE -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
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
                    }

                    state.status == UpdateStatus.UP_TO_DATE -> {
                        Text(
                            text = stringResource(R.string.up_to_date_with_version, state.installedVersion.orEmpty()),
                            style = MiuixTheme.textStyles.footnote1,
                            color = colors.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    else -> {
                        Text(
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

            when {
                downloading || queued -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (downloading) {
                            Text(
                                text = "${((progress ?: 0f) * 100).toInt()}%",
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
                }

                busy -> {
                    Text(
                        text = "…",
                        style = MiuixTheme.textStyles.footnote1,
                        color = colors.primary,
                    )
                }

                state.status == UpdateStatus.UPDATE_AVAILABLE && !app.trackOnly -> {
                    Button(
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
                }

                state.status == UpdateStatus.NOT_INSTALLED && app.latestApkUrl != null && !app.trackOnly -> {
                    Button(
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
                }

                state.status == UpdateStatus.UP_TO_DATE && state.installedVersion != null -> {
                    TextButton(
                        text = stringResource(R.string.action_open),
                        onClick = onAction,
                        minHeight = 34.dp,
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                        textStyle = MiuixTheme.textStyles.footnote1,
                    )
                }
            }
        }
    }
}

@Composable
private fun healthBadgeText(health: UpdateHealthReport?): String? = when {
    health == null || health.dismissed -> null
    HealthReason.FAILED_CHECKS in health.activeReasons -> stringResource(R.string.health_badge_failing)
    HealthReason.STALE_VERSION in health.activeReasons || health.noSuccessfulCheck ->
        stringResource(R.string.health_badge_stale)
    else -> null
}
