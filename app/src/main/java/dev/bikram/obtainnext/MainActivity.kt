package dev.bikram.obtainnext

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.WindowCompat
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bikram.obtainnext.data.AppUiState
import dev.bikram.obtainnext.data.PredictiveBackStyle
import dev.bikram.obtainnext.data.UpdateStatus
import dev.bikram.obtainnext.data.InstallMethod
import androidx.compose.runtime.key
import dev.bikram.obtainnext.ui.AppPanes
import dev.bikram.obtainnext.ui.TwoPaneBackAction
import dev.bikram.obtainnext.ui.twoPaneBackAction
import dev.bikram.obtainnext.ui.shouldUseTwoPane
import dev.bikram.obtainnext.ui.shouldAutoSelect
import dev.bikram.obtainnext.ui.windowWidth
import dev.bikram.obtainnext.ui.AddAppContent
import dev.bikram.obtainnext.ui.AppDetailContent
import dev.bikram.obtainnext.ui.AboutContent
import dev.bikram.obtainnext.ui.AppearanceContent
import dev.bikram.obtainnext.ui.AppListContent
import dev.bikram.obtainnext.ui.AppSymbols
import dev.bikram.obtainnext.ui.BackupContent
import dev.bikram.obtainnext.ui.GlassDialogTextButton
import dev.bikram.obtainnext.ui.GlassMotion
import dev.bikram.obtainnext.ui.LocalBlurEnabled
import dev.bikram.obtainnext.ui.LocalNavigationRail
import dev.bikram.obtainnext.ui.LocalNavigationRailViewportStartPx
import dev.bikram.obtainnext.ui.LocalPageBackdrop
import dev.bikram.obtainnext.ui.LocalPredictiveBackSuppress
import dev.bikram.obtainnext.ui.LocalSearchBridge
import dev.bikram.obtainnext.ui.PredictiveBackContainer
import dev.bikram.obtainnext.ui.SearchBridge
import dev.bikram.obtainnext.ui.LocalTopBarBlur
import dev.bikram.obtainnext.ui.LocalTopBarStartInset
import dev.bikram.obtainnext.ui.LocalizedApp
import dev.bikram.obtainnext.ui.ObtainXTheme
import dev.bikram.obtainnext.ui.PermissionDialog
import dev.bikram.obtainnext.ui.SettingsContent
import dev.bikram.obtainnext.ui.rememberBlurBackdrop
import dev.bikram.obtainnext.ui.rememberIsWideScreen
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarDuration
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.SnackbarResult
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.glass.GlassNavigationRail
import top.yukonga.miuix.kmp.glass.GlassNavigationRailDefaults
import top.yukonga.miuix.kmp.glass.rememberGlassNavigationRailState
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

class MainActivity : ComponentActivity() {

    private val vm: ObtainXViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by vm.settings.collectAsStateWithLifecycle()
            LocalizedApp(settings.language) {
                ObtainXTheme(settings) {
                    AppHostSystemChrome()
                    ObtainXApp(vm)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.onAppResume()
    }
}

@Composable
fun ObtainXApp(vm: ObtainXViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    var settingsSubpage by rememberSaveable { mutableStateOf<String?>(null) }
    val width = windowWidth()
    val split = shouldUseTwoPane(width.value)
    var detailClosedByUser by rememberSaveable { mutableStateOf(false) }
    val closeDetail: () -> Unit = {
        detailId = null
        detailClosedByUser = true
    }
    val selectTab: (Int) -> Unit = { index ->
        if (!split && tab == 0 && detailId != null) closeDetail()
        settingsSubpage = null
        tab = index
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val states by vm.appStates.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val checking by vm.checking.collectAsStateWithLifecycle()
    val downloading by vm.downloading.collectAsStateWithLifecycle()
    val progress by vm.downloadProgress.collectAsStateWithLifecycle()
    val busyInstalling by vm.busyInstalling.collectAsStateWithLifecycle()
    val rootAvailable by vm.rootAvailable.collectAsStateWithLifecycle()

    val updateCount = states.count { it.status == UpdateStatus.UPDATE_AVAILABLE }
    val detailState = detailId?.let { id -> states.find { it.app.id == id } }
    val useRail = rememberIsWideScreen() && !settings.wideScreenBottomBar
    val fullDetail = !split && tab == 0 && detailState != null
    val showBottomBar = !useRail && !fullDetail
    // Drives the bottom bar's enter/exit. Initialised at the current visibility so the first
    // frame does not animate, and read by the backdrop host so blur sampling survives the exit.
    val bottomBarTransition = remember { MutableTransitionState(showBottomBar) }
    bottomBarTransition.targetState = showBottomBar
    val bottomBarPresent = showBottomBar || !bottomBarTransition.isIdle
    // Keep the last selected detail alive through the closing transition, otherwise the
    // outgoing AnimatedContent page would lose its state (and render blank) while sliding out.
    val lastDetailState = remember { mutableStateOf<AppUiState?>(null) }
    SideEffect { if (detailState != null) lastDetailState.value = detailState }
    val paneDetailState = detailState ?: lastDetailState.value
    val directionSign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1

    val appsLabel = stringResource(R.string.nav_apps)
    val addLabel = stringResource(R.string.nav_add)
    val backupLabel = stringResource(R.string.nav_backup)
    val settingsLabel = stringResource(R.string.nav_settings)
    val context by rememberUpdatedState(LocalContext.current)
    var permissionId by rememberSaveable { mutableStateOf<String?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val id = permissionId
        permissionId = null
        if (id != null) vm.onPermissionResult(id)
    }
    val expandRailLabel = stringResource(R.string.cd_expand_rail)
    val collapseRailLabel = stringResource(R.string.cd_collapse_rail)

    val firstId = states.firstOrNull { !it.app.onDemandOnly }?.app?.id
    LaunchedEffect(detailId, detailState != null, split, tab, firstId, detailClosedByUser) {
        // appStates starts empty; do not discard a saved selection while it loads.
        if (detailId != null && detailState == null && vm.apps.value.none { it.id == detailId }) {
            closeDetail()
        } else if (shouldAutoSelect(split, tab, detailId, detailClosedByUser)) {
            detailId = firstId
        }
    }

    LaunchedEffect(Unit) {
        vm.messages.collect { msg ->
            scope.launch { snackbarHostState.showSnackbar(msg) }
        }
    }
    LaunchedEffect(Unit) {
        vm.events.collect { event ->
            when (event) {
                is UiEvent.RequestInstallPermission -> {
                    if (!vm.isPermissionPending(event.requestId)) return@collect
                    if (permissionId != null) {
                        vm.onPermissionResult(event.requestId)
                        return@collect
                    }
                    permissionId = event.requestId
                    val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    runCatching { permissionLauncher.launch(intent) }.onFailure {
                        permissionId = null
                        vm.onPermissionResult(event.requestId)
                        scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.msg_open_settings_hint)) }
                    }
                }
                is UiEvent.Removed -> scope.launch {
                    val result = snackbarHostState.showSnackbar(
                        context.getString(R.string.msg_removed, event.app.name),
                        context.getString(R.string.undo_remove),
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) vm.undoDelete(event.app)
                }
            }
        }
    }

    val backAction = twoPaneBackAction(settingsSubpage != null, tab, detailId)

    val railState = rememberGlassNavigationRailState(initialExpanded = true)
    val colors = MiuixTheme.colorScheme
    val badgeText = when {
        !settings.showUpdateBadge || updateCount == 0 -> null
        updateCount > 99 -> "99+"
        else -> updateCount.toString()
    }
    val glassItems = remember(appsLabel, addLabel, backupLabel, settingsLabel, badgeText) {
        listOf(
            GlassNavigationItem(
                icon = AppSymbols.GridView,
                label = appsLabel,
                contentDescription = appsLabel,
                badge = if (badgeText != null) {
                    { Badge { Text(text = badgeText) } }
                } else {
                    null
                },
            ),
            GlassNavigationItem(icon = AppSymbols.Add, label = addLabel, contentDescription = addLabel),
            GlassNavigationItem(icon = AppSymbols.Backup, label = backupLabel, contentDescription = backupLabel),
            GlassNavigationItem(icon = AppSymbols.Settings, label = settingsLabel, contentDescription = settingsLabel),
        )
    }

    val shaderSupported = remember { isRuntimeShaderSupported() }
    val blurActive = settings.blurEnabled && shaderSupported
    CompositionLocalProvider(
        LocalBlurEnabled provides blurActive,
        LocalTopBarBlur provides settings.topBarBlur,
    ) {
        // Official sampling layers (surfaces.md):
        // - bars: the scrolling page content only, sampled by bottom bar and rail (behindRail).
        // - page: the whole screen including visible bars and rail, sampled by dialogs/dropdowns.
        // Both are created whenever blur is active (page) or a sampling bar is visible (bars),
        // and stay attached while exiting so sampling survives transitions.
        val barsBackdrop = if (blurActive && (useRail || bottomBarPresent)) {
            rememberLayerBackdrop(backgroundColor = colors.surface)
        } else {
            null
        }
        val pageBackdrop = if (blurActive) rememberLayerBackdrop() else null

        val safe = WindowInsets.systemBars.union(WindowInsets.captionBar).union(WindowInsets.displayCutout)
        val aligned = remember(safe) {
            safe.union(WindowInsets(top = GlassNavigationRailDefaults.MinTopInset))
        }

        var bottomBarHeightPx by remember { mutableIntStateOf(0) }
        var railViewportStartPx by remember { mutableFloatStateOf(0f) }
        val density = LocalDensity.current
        val navBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val pageBottomPadding = if (bottomBarPresent) {
            if (bottomBarHeightPx > 0) with(density) { bottomBarHeightPx.toDp() } else 56.dp + navBottomInset
        } else {
            navBottomInset
        }

        val searchBridge = remember { SearchBridge() }
        CompositionLocalProvider(LocalPageBackdrop provides pageBackdrop, LocalSearchBridge provides searchBridge) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0),
                snackbarHost = { SnackbarHost(state = snackbarHostState) },
            ) {
                // Dialogs and dropdowns are hosted by this root Scaffold's popup host above
                // everything below, so `page` never samples overlays or their scrims.
                UpdateReportDialog(
                    report = vm.report.collectAsStateWithLifecycle().value,
                    dismiss = vm::dismissReport,
                    blurActive = blurActive,
                )
                PermissionDialog(vm)

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (pageBackdrop != null) Modifier.layerBackdrop(pageBackdrop) else Modifier)
                        .background(colors.surface),
                ) {
                    // Pages only (no bottom bar, no rail): this is `bars` / `behindRail`.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (barsBackdrop != null) Modifier.layerBackdrop(barsBackdrop) else Modifier),
                    ) {
                        CompositionLocalProvider(
                            LocalNavigationRail provides if (useRail) railState else null,
                            LocalNavigationRailViewportStartPx provides railViewportStartPx,
                            LocalTopBarStartInset provides {
                                if (useRail) {
                                    (GlassNavigationRailDefaults.Margin + GlassNavigationRailDefaults.ExpandedWidth) * railState.progress
                                } else {
                                    0.dp
                                }
                            },
                        ) {
                            val mainTabContent: @Composable (Int, Boolean) -> Unit = { currentTab, hasDetail ->
                                when (currentTab) {
                                    0 -> AppPanes(
                                        width = width,
                                        hasDetail = hasDetail,
                                        empty = firstId == null,
                                        list = {
                                            AppListContent(
                                                vm = vm,
                                                states = states,
                                                refreshing = refreshing,
                                                downloading = downloading,
                                                progress = progress,
                                                busyInstalling = busyInstalling,
                                                topBarExpandable = settings.topBarExpandable,
                                                cardCompact = settings.cardCompact,
                                                bottomPadding = pageBottomPadding,
                                                selectedAppId = detailId,
                                                onOpenDetail = { id ->
                                                    detailId = id
                                                    detailClosedByUser = false
                                                },
                                                onGoAdd = { tab = 1 },
                                            )
                                        },
                                    ) {
                                        val shownState = paneDetailState
                                        if (shownState != null) {
                                            val shownId = shownState.app.id
                                            key(shownId) {
                                                AppDetailContent(
                                                    vm = vm,
                                                    state = shownState,
                                                    checking = checking.contains(shownId),
                                                    downloading = downloading.contains(shownId),
                                                    progress = progress[shownId],
                                                    busy = busyInstalling.contains(shownId),
                                                    rootActive = InstallMethod.fromId(settings.installMethod) == InstallMethod.ROOT &&
                                                        rootAvailable == true,
                                                    bottomPadding = pageBottomPadding,
                                                    onBack = if (split) null else closeDetail,
                                                )
                                            }
                                        }
                                    }

                                    1 -> AddAppContent(
                                        vm = vm,
                                        defaultIncludePrereleases = settings.includePrereleasesDefault,
                                        bottomPadding = pageBottomPadding,
                                        onAdded = { addedAppId ->
                                            settingsSubpage = null
                                            if (addedAppId != null) {
                                                detailId = addedAppId
                                                detailClosedByUser = false
                                            } else if (!split && detailId != null) {
                                                closeDetail()
                                            }
                                            tab = 0
                                        },
                                    )

                                    2 -> BackupContent(
                                        vm = vm,
                                        settings = settings,
                                        bottomPadding = pageBottomPadding,
                                    )

                                    else -> SettingsContent(
                                        vm = vm,
                                        settings = settings,
                                        rootAvailable = rootAvailable,
                                        bottomPadding = pageBottomPadding,
                                        onOpenAppearance = { settingsSubpage = "appearance" },
                                        onOpenAbout = { settingsSubpage = "about" },
                                    )
                                }
                            }

                            PredictiveBackContainer(
                                // On split screens a detail panel lives beside the list, so only
                                // full-width detail pages participate in gesture back previews.
                                predictiveEnabled = settings.predictiveBackEnabled &&
                                    !(backAction == TwoPaneBackAction.CLEAR_DETAIL && split),
                                backAction = backAction,
                                style = PredictiveBackStyle.fromId(settings.predictiveBackStyle),
                                onCommitBack = { action ->
                                    when (action) {
                                        TwoPaneBackAction.CLOSE_APPEARANCE -> settingsSubpage = null
                                        TwoPaneBackAction.OPEN_APPS_TAB -> tab = 0
                                        TwoPaneBackAction.CLEAR_DETAIL -> closeDetail()
                                        TwoPaneBackAction.EXIT_SYSTEM -> Unit
                                    }
                                },
                                modifier = Modifier.fillMaxSize(),
                                underlyingContent = { action ->
                                    when (action) {
                                        TwoPaneBackAction.CLOSE_APPEARANCE -> mainTabContent(tab, detailState != null)
                                        TwoPaneBackAction.OPEN_APPS_TAB -> mainTabContent(0, detailState != null)
                                        TwoPaneBackAction.CLEAR_DETAIL -> mainTabContent(0, false)
                                        TwoPaneBackAction.EXIT_SYSTEM -> Unit
                                    }
                                },
                            ) {
                                val suppressTransition = LocalPredictiveBackSuppress.current
                                AnimatedContent(
                                    targetState = settingsSubpage,
                                    modifier = Modifier.fillMaxSize(),
                                    transitionSpec = {
                                        when {
                                            suppressTransition -> EnterTransition.None togetherWith ExitTransition.None
                                            targetState != null -> {
                                                (slideInHorizontally(animationSpec = GlassMotion.pageEnterSpec) { fullWidth ->
                                                    directionSign * fullWidth
                                                } + fadeIn(animationSpec = GlassMotion.fadeInSpec)) togetherWith
                                                    (slideOutHorizontally(animationSpec = GlassMotion.pageExitSpec) { fullWidth ->
                                                        -directionSign * fullWidth / 5
                                                    } + fadeOut(animationSpec = GlassMotion.fadeOutSpec))
                                            }
                                            else -> {
                                                (slideInHorizontally(animationSpec = GlassMotion.pageExitSpec) { fullWidth ->
                                                    -directionSign * fullWidth / 5
                                                } + fadeIn(animationSpec = GlassMotion.fadeInSpec)) togetherWith
                                                    (slideOutHorizontally(animationSpec = GlassMotion.pageEnterSpec) { fullWidth ->
                                                        directionSign * fullWidth
                                                    } + fadeOut(animationSpec = GlassMotion.fadeOutSpec))
                                            }
                                        }
                                    },
                                    label = "settingsSubpage",
                                ) { subpage ->
                                    if (subpage == "appearance") {
                                        AppearanceContent(
                                            vm = vm,
                                            settings = settings,
                                            bottomPadding = pageBottomPadding,
                                            onBack = { settingsSubpage = null },
                                        )
                                    } else if (subpage == "about") {
                                        AboutContent(
                                            vm = vm,
                                            bottomPadding = pageBottomPadding,
                                            onBack = { settingsSubpage = null },
                                        )
                                    } else {
                                        Crossfade(
                                            targetState = tab,
                                            modifier = Modifier.fillMaxSize(),
                                            animationSpec = if (suppressTransition) snap() else GlassMotion.crossfadeSpec,
                                            label = "tabPage",
                                        ) { currentTab ->
                                            mainTabContent(currentTab, detailState != null)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Bottom navigation bar overlays the page box so it is recorded in `page`
                    // (for dialogs/menus) but excluded from `bars` (so it never samples itself).
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        AnimatedVisibility(
                            visibleState = bottomBarTransition,
                            enter = slideInVertically(animationSpec = GlassMotion.barExpand()) { fullHeight -> fullHeight } +
                                fadeIn(animationSpec = GlassMotion.fadeInSpec),
                            exit = slideOutVertically(animationSpec = GlassMotion.barCollapse()) { fullHeight -> fullHeight } +
                                fadeOut(animationSpec = GlassMotion.fadeOutSpec),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onSizeChanged { bottomBarHeightPx = it.height },
                                contentAlignment = Alignment.BottomCenter,
                            ) {
                                GlassNavigationBar(
                                    items = glassItems,
                                    selectedIndex = tab,
                                    onSelect = { index ->
                                        searchBridge.closeActive?.invoke()
                                        selectTab(index)
                                    },
                                    backdrop = barsBackdrop,
                                    capsuleMaxWidth = GlassNavigationBarDefaults.maxWidth(glassItems.size),
                                    modifier = Modifier.padding(horizontal = 24.dp),
                                )
                            }
                        }
                    }

                    // Rail samples `bars` (pages + top app bar, excluding the rail itself) and
                    // is drawn inside `page` so dialogs and menus include the visible rail.
                    if (useRail) {
                        GlassNavigationRail(
                            items = glassItems,
                            selectedIndex = if (fullDetail) -1 else tab,
                            onSelect = { index ->
                                searchBridge.closeActive?.invoke()
                                selectTab(index)
                            },
                            backdrop = barsBackdrop,
                            state = railState,
                            modifier = Modifier.windowInsetsPadding(
                                aligned.exclude(WindowInsets(bottom = GlassNavigationRailDefaults.Margin)),
                            ).onGloballyPositioned { railViewportStartPx = it.positionInWindow().x },
                            defaultWindowInsetsPadding = false,
                            expandContentDescription = expandRailLabel,
                            collapseContentDescription = collapseRailLabel,
                        )
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

@Composable
private fun AppHostSystemChrome() {
    val context = LocalContext.current
    val activity = remember(context) { context.findHostActivity() }
    val colors = MiuixTheme.colorScheme
    val lightSurface = colors.surface.luminance() >= 0.5f
    SideEffect {
        val window = activity?.window ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = lightSurface
        controller.isAppearanceLightNavigationBars = lightSurface
    }
    LaunchedEffect(activity, colors.surface) {
        val act = activity ?: return@LaunchedEffect
        val color = colors.surface.toArgb()
        @Suppress("DEPRECATION")
        val description = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ActivityManager.TaskDescription.Builder()
                .setPrimaryColor(color)
                .setBackgroundColor(color)
                .setStatusBarColor(color)
                .setNavigationBarColor(color)
                .build()
        } else {
            ActivityManager.TaskDescription(null, 0, color)
        }
        act.setTaskDescription(description)
    }
}

@Composable
private fun UpdateReportDialog(report: UpdateReport?, dismiss: () -> Unit, blurActive: Boolean) {
    GlassDialog(
        show = report != null,
        backdrop = LocalPageBackdrop.current.takeIf { blurActive },
        title = stringResource(R.string.update_failures),
        summary = report?.let { stringResource(R.string.batch_result, it.installed, it.failures.size) }.orEmpty(),
        onDismissRequest = dismiss,
    ) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
            items(report?.failures.orEmpty()) { failure ->
                Text(failure, modifier = Modifier.padding(vertical = 6.dp), style = MiuixTheme.textStyles.body2)
            }
        }
        GlassDialogTextButton(
            text = stringResource(R.string.batch_done),
            onClick = dismiss,
            enabled = report != null,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
