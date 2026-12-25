package dev.bikram.obtainnext

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bikram.obtainnext.data.UpdateStatus
import dev.bikram.obtainnext.data.InstallMethod
import dev.bikram.obtainnext.ui.AddAppContent
import dev.bikram.obtainnext.ui.AppDetailContent
import dev.bikram.obtainnext.ui.AppearanceContent
import dev.bikram.obtainnext.ui.AppListContent
import dev.bikram.obtainnext.ui.AppSymbols
import dev.bikram.obtainnext.ui.BackupContent
import dev.bikram.obtainnext.ui.GlassDialogTextButton
import dev.bikram.obtainnext.ui.LocalBlurEnabled
import dev.bikram.obtainnext.ui.LocalNavigationRail
import dev.bikram.obtainnext.ui.LocalPageBackdrop
import dev.bikram.obtainnext.ui.LocalTopBarBlur
import dev.bikram.obtainnext.ui.LocalTopBarStartInset
import dev.bikram.obtainnext.ui.LocalizedApp
import dev.bikram.obtainnext.ui.ObtainXTheme
import dev.bikram.obtainnext.ui.PageBackdropBox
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
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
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
    var appearanceOpen by rememberSaveable { mutableStateOf(false) }
    val selectTab: (Int) -> Unit = { index ->
        detailId = null
        appearanceOpen = false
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
    val showBottomBar = !useRail && detailState == null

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

    LaunchedEffect(detailId, detailState) {
        if (detailId != null && detailState == null) detailId = null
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

    BackHandler(enabled = detailId != null) { detailId = null }
    BackHandler(enabled = detailId == null && !appearanceOpen && tab != 0) { tab = 0 }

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
    CompositionLocalProvider(
        LocalBlurEnabled provides (settings.blurEnabled && shaderSupported),
        LocalTopBarBlur provides settings.topBarBlur,
    ) {
        // Only one navigation surface is visible. Create its sampling layer under the master
        // blur switch so changing the switch also affects the rail and floating bar.
        val navigationBackdrop = if (useRail || showBottomBar) rememberBlurBackdrop() else null
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.surface),
        ) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0),
                bottomBar = {
                    if (showBottomBar) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                            GlassNavigationBar(
                                items = glassItems,
                                selectedIndex = tab,
                                onSelect = selectTab,
                                backdrop = navigationBackdrop,
                                modifier = Modifier.widthIn(max = 520.dp).padding(horizontal = 24.dp),
                            )
                        }
                    }
                },
                snackbarHost = { SnackbarHost(state = snackbarHostState) },
            ) { innerPadding ->
                // The page backdrop wraps only the page content. Dialogs and dropdowns are hosted
                // by this root Scaffold above it, so their glass panels never sample themselves.
                PageBackdropBox(modifier = Modifier.fillMaxSize()) {
                    val report by vm.report.collectAsStateWithLifecycle()
                    UpdateReportDialog(report, vm::dismissReport)
                    PermissionDialog(vm)
                    val navBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    val pageBottomPadding = if (showBottomBar) {
                        innerPadding.calculateBottomPadding()
                    } else {
                        navBottomInset
                    }
                    CompositionLocalProvider(
                        LocalNavigationRail provides if (useRail) railState else null,
                        LocalTopBarStartInset provides {
                            if (useRail) {
                                (GlassNavigationRailDefaults.Margin + GlassNavigationRailDefaults.ExpandedWidth) * railState.progress
                            } else {
                                0.dp
                            }
                        },
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (navigationBackdrop != null) {
                                        Modifier.layerBackdrop(navigationBackdrop)
                                    } else {
                                        Modifier
                                    },
                                ),
                        ) {
                            if (detailState != null) {
                                AppDetailContent(
                                    vm = vm,
                                    state = detailState,
                                    checking = checking.contains(detailState.app.id),
                                    downloading = downloading.contains(detailState.app.id),
                                    progress = progress[detailState.app.id],
                                    busy = busyInstalling.contains(detailState.app.id),
                                    rootActive = InstallMethod.fromId(settings.installMethod) == InstallMethod.ROOT &&
                                        rootAvailable == true,
                                    bottomPadding = pageBottomPadding,
                                    onBack = { detailId = null },
                                )
                            } else if (appearanceOpen) {
                                AppearanceContent(
                                    vm = vm,
                                    settings = settings,
                                    bottomPadding = pageBottomPadding,
                                    onBack = { appearanceOpen = false },
                                )
                            } else {
                                when (tab) {
                                    0 -> AppListContent(
                                        vm = vm,
                                        states = states,
                                        refreshing = refreshing,
                                        downloading = downloading,
                                        progress = progress,
                                        busyInstalling = busyInstalling,
                                        topBarExpandable = settings.topBarExpandable,
                                        cardCompact = settings.cardCompact,
                                        bottomPadding = pageBottomPadding,
                                        onOpenDetail = { id -> detailId = id },
                                        onGoAdd = { tab = 1 },
                                    )

                                    1 -> AddAppContent(
                                        vm = vm,
                                        defaultIncludePrereleases = settings.includePrereleasesDefault,
                                        bottomPadding = pageBottomPadding,
                                        onAdded = { tab = 0 },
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
                                        onOpenAppearance = { appearanceOpen = true },
                                    )
                                }
                            }
                        }
                    }
                    if (useRail) {
                        GlassNavigationRail(
                            items = glassItems,
                            selectedIndex = if (detailState == null) tab else -1,
                            onSelect = selectTab,
                            backdrop = navigationBackdrop,
                            state = railState,
                            modifier = Modifier.align(Alignment.TopStart),
                            expandContentDescription = expandRailLabel,
                            collapseContentDescription = collapseRailLabel,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateReportDialog(report: UpdateReport?, dismiss: () -> Unit) {
    GlassDialog(
        show = report != null,
        backdrop = LocalPageBackdrop.current,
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
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
