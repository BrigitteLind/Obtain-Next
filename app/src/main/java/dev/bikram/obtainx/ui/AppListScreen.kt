package dev.bikram.obtainx.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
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
import dev.bikram.obtainx.ObtainXViewModel
import dev.bikram.obtainx.R
import dev.bikram.obtainx.data.AppUiState
import dev.bikram.obtainx.data.UpdateStatus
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
import top.yukonga.miuix.kmp.glass.GlassSearchOverlay
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow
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
    bottomPadding: Dp,
    onOpenDetail: (String) -> Unit,
    onGoAdd: () -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val blurActive = backdrop != null
    val categories = remember(states) {
        states.flatMap { it.app.categories }.distinct().sorted()
    }
    // Empty labels are never persisted, so "" can represent unassigned apps; null means all.
    val filters = remember(categories, states) {
        if (categories.isNotEmpty() && states.any { it.app.categories.isEmpty() }) categories + "" else categories
    }
    var managing by rememberSaveable { mutableStateOf(false) }
    var selectedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    val visible = remember(states, selectedCategory, filters) {
        val cat = selectedCategory
        when {
            cat == null || cat !in filters -> states
            cat.isEmpty() -> states.filter { it.app.categories.isEmpty() }
            else -> states.filter { cat in it.app.categories }
        }
    }
    val updateCount = states.count { it.status == UpdateStatus.UPDATE_AVAILABLE }
    val colors = MiuixTheme.colorScheme

    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    val barAlpha = rememberGlassSearchBarAlpha(searchExpanded)

    val subtitle = when {
        states.isEmpty() -> stringResource(R.string.apps_subtitle_empty)
        updateCount > 0 -> stringResource(R.string.apps_subtitle_updates, states.size, updateCount)
        else -> stringResource(R.string.apps_subtitle_ok, states.size)
    }
    val allLabel = stringResource(R.string.filter_all)
    val searchLabel = stringResource(R.string.search_hint)

    BackHandler(enabled = searchExpanded) { searchExpanded = false }

    Box(modifier = Modifier.fillMaxSize()) {
        PageBackdropBox(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                topBar = {
                    BlurredBar(backdrop = backdrop, blurActive = blurActive) {
                        AdaptiveTopAppBar(
                            title = stringResource(R.string.apps_title),
                            subtitle = subtitle,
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
                            },
                        )
                    }
                },
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = innerPadding.calculateTopPadding()),
                ) {
                    if (states.isNotEmpty()) {
                        val uncategorized = stringResource(R.string.categories_unassigned)
                        val tabs = listOf(allLabel) + filters.map { it.ifEmpty { uncategorized } }
                        val selectedIndex = selectedCategory?.let { filters.indexOf(it) + 1 } ?: 0
                        val select: (Int) -> Unit = { selectedCategory = filters.getOrNull(it - 1) }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalCutoutPadding()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (filters.isEmpty()) {
                                TextButton(
                                    text = stringResource(R.string.categories_manage),
                                    onClick = { managing = true },
                                )
                            } else {
                                if (backdrop != null && tabs.size <= 3 && tabs.all { it.length <= 10 }) {
                                    GlassSegmentedTabRow(
                                        tabs = tabs,
                                        selectedIndex = selectedIndex,
                                        onSelect = select,
                                        backdrop = backdrop,
                                        modifier = Modifier.weight(1f),
                                    )
                                } else {
                                    LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(tabs.size) { idx ->
                                            FilterChip(
                                                text = tabs[idx],
                                                selected = selectedIndex == idx,
                                                onClick = { select(idx) },
                                            )
                                        }
                                    }
                                }
                                TopBarIconButton(
                                    icon = AppSymbols.GridView,
                                    contentDescription = stringResource(R.string.categories_manage),
                                    onClick = { managing = true },
                                )
                            }
                        }
                    }

                    val contentPadding = PaddingValues(top = 6.dp, bottom = bottomPadding + 24.dp)
                    PullToRefresh(
                        isRefreshing = refreshing,
                        onRefresh = { vm.refreshAll() },
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = contentPadding,
                    ) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                                .horizontalCutoutPadding()
                                .scrollEndHaptic()
                                .overScrollVertical(scrollBehavior)
                                .nestedScroll(scrollBehavior.nestedScrollConnection),
                            contentPadding = contentPadding,
                        ) {
                            if (visible.isEmpty()) {
                                item(key = "empty") {
                                    EmptyState(onGoAdd)
                                }
                            } else {
                                items(visible, key = { it.app.id }) { state ->
                                    AppCard(
                                        state = state,
                                        downloading = downloading.contains(state.app.id),
                                        progress = progress[state.app.id],
                                        busy = busyInstalling.contains(state.app.id),
                                        onClick = { onOpenDetail(state.app.id) },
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
                label = searchLabel,
                blurEnabled = LocalBlurEnabled.current,
                searchIcon = AppSymbols.Search,
                closeIcon = AppSymbols.Close1,
            ) { query ->
                SearchResults(
                    states = visible,
                    query = query,
                    bottomPadding = bottomPadding,
                    onOpen = { id ->
                        searchExpanded = false
                        onOpenDetail(id)
                    },
                )
            }
            CategoryManager(
                show = managing,
                categories = categories,
                apps = states.map { it.app },
                onDismiss = { managing = false },
                onRename = { old, new ->
                    vm.renameCategory(old, new)
                    if (selectedCategory == old) selectedCategory = new
                },
                onDelete = { name ->
                    vm.deleteCategory(name)
                    if (selectedCategory == name) selectedCategory = null
                },
                onSetMembers = vm::setCategoryMembers,
            )
        }
    }
}

@Composable
private fun SearchResults(
    states: List<AppUiState>,
    query: String,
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
                    app.packageName?.contains(trimmed, ignoreCase = true) == true ||
                    app.categories.any { it.contains(trimmed, ignoreCase = true) }
            }
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(trimmed) { listState.scrollToItem(0) }
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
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
            top = statusBarTop + 84.dp,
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
    state: AppUiState,
    downloading: Boolean,
    progress: Float?,
    busy: Boolean,
    onClick: () -> Unit,
    onAction: () -> Unit,
) {
    val app = state.app
    val colors = MiuixTheme.colorScheme
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(app, 52.dp)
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
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = listOfNotNull(
                        app.author.takeIf { it.isNotBlank() },
                        app.sourceType.localizedShort(),
                    ).distinct().plus(app.categories).joinToString(" · "),
                    style = MiuixTheme.textStyles.footnote2,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))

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
                downloading || busy -> {
                    Text(
                        text = if (busy && !downloading) "…" else "${((progress ?: 0f) * 100).toInt()}%",
                        style = MiuixTheme.textStyles.footnote1,
                        color = colors.primary,
                    )
                }

                state.status == UpdateStatus.UPDATE_AVAILABLE -> {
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

                state.status == UpdateStatus.NOT_INSTALLED && app.latestApkUrl != null -> {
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
