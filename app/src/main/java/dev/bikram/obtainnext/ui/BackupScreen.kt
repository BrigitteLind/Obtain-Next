package dev.bikram.obtainnext.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.bikram.obtainnext.ObtainXViewModel
import dev.bikram.obtainnext.BackupPreview
import dev.bikram.obtainnext.BackupInput
import dev.bikram.obtainnext.R
import dev.bikram.obtainnext.data.CustomIconStore
import dev.bikram.obtainnext.data.Settings
import dev.bikram.obtainnext.data.normalizeBulkSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import android.net.Uri
import androidx.compose.ui.text.style.TextOverflow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Upper bound for a backup file read from a user-picked document (JSON or ZIP). */
private const val MAX_BACKUP_DOCUMENT_BYTES = 64 * 1024 * 1024

@Composable
fun BackupContent(
    vm: ObtainXViewModel,
    settings: Settings,
    bottomPadding: Dp,
) {
    val colors = MiuixTheme.colorScheme
    val apps by vm.apps.collectAsState()
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val blurActive = backdrop != null
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingPreview by remember { mutableStateOf<BackupPreview?>(null) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var importSettings by remember { mutableStateOf(true) }
    var restoreInput by remember { mutableStateOf<BackupInput?>(null) }

    fun readBackup(uri: Uri, onRead: suspend (ByteArray) -> Unit) {
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    val input = context.contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException(context.getString(R.string.msg_cannot_open_file))
                    input.use { CustomIconStore.readBoundedBytes(it, MAX_BACKUP_DOCUMENT_BYTES) }
                        ?: throw IllegalStateException(context.getString(R.string.msg_invalid_backup_file))
                }
                onRead(bytes)
            } catch (e: Exception) {
                vm.showMessage(
                    context.getString(
                        R.string.msg_import_failed,
                        e.message ?: context.getString(R.string.msg_invalid_backup_file),
                    ),
                )
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri -> if (uri != null) vm.exportBackupZip(uri) }

    val jsonExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> if (uri != null) vm.exportBackup(uri) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            readBackup(uri) { bytes ->
                val preview = vm.inspectBackup(BackupInput.FileBytes(bytes))
                selectedIds = preview.apps
                    .filter { normalizeBulkSource(it.url) !in preview.duplicates }
                    .mapTo(HashSet()) { it.id }
                importSettings = true
                pendingPreview = preview
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) readBackup(uri) { bytes -> restoreInput = BackupInput.FileBytes(bytes) } }

    val treeExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri -> if (uri != null) vm.exportIconsToTree(uri) }

    val treeImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri -> if (uri != null) vm.importIconsFromTree(uri) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        topBar = {
            BlurredBar(backdrop = backdrop, blurActive = blurActive) {
                AdaptiveTopAppBar(
                    title = stringResource(R.string.backup_title),
                    subtitle = stringResource(R.string.backup_subtitle),
                    scrollBehavior = scrollBehavior,
                )
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                .horizontalCutoutPadding()
                .scrollEndHaptic()
                .overScrollVertical(scrollBehavior)
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            overscrollEffect = null,
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = bottomPadding + 28.dp,
            ),
        ) {
            // --------------------------------------------------------- summary
            item(key = "library") {
                CardSegment(
                    isFirst = true,
                    isLast = true,
                    insidePadding = PaddingValues(16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.library_title),
                        style = MiuixTheme.textStyles.title4,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(
                            R.string.library_summary,
                            apps.size,
                            apps.count { it.pinned },
                        ),
                        style = MiuixTheme.textStyles.body2,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
            }

            // ---------------------------------------------------------- backup
            item(key = "backup_title") {
                SmallTitle(text = stringResource(R.string.backup_title))
            }
            groupedCardItems(
                keyPrefix = "backup_actions",
                items = listOf(
                    CardItem("export") {
                        ArrowPreference(
                            title = stringResource(R.string.export_full_backup_zip),
                            summary = stringResource(R.string.export_backup_summary),
                            onClick = {
                                val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                                exportLauncher.launch("obtain-next-backup-$stamp.zip")
                            },
                        )
                    },
                    CardItem("export_json") {
                        ArrowPreference(
                            title = stringResource(R.string.export_backup_title),
                            summary = stringResource(R.string.export_backup_summary),
                            onClick = {
                                val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                                jsonExportLauncher.launch("obtain-next-backup-$stamp.json")
                            },
                        )
                    },
                    CardItem("import") {
                        ArrowPreference(
                            title = stringResource(R.string.import_backup_title),
                            summary = stringResource(R.string.import_backup_summary),
                            onClick = {
                                importLauncher.launch(
                                    arrayOf("application/json", "application/zip", "text/plain", "*/*"),
                                )
                            },
                        )
                    },
                    CardItem("restore") {
                        ArrowPreference(
                            title = stringResource(R.string.restore_title),
                            summary = stringResource(R.string.restore_summary),
                            onClick = {
                                restoreLauncher.launch(
                                    arrayOf("application/json", "application/zip", "text/plain", "*/*"),
                                )
                            },
                        )
                    },
                ),
            )

            // --------------------------------------------------------- app icons
            item(key = "icon_backup_title") {
                SmallTitle(text = stringResource(R.string.section_custom_icons))
            }
            groupedCardItems(
                keyPrefix = "icon_backup_actions",
                items = listOf(
                    CardItem("export_icons_to_folder") {
                        ArrowPreference(
                            title = stringResource(R.string.export_icons_to_folder),
                            summary = stringResource(R.string.export_icons_to_folder_summary),
                            onClick = { treeExportLauncher.launch(null) },
                        )
                    },
                    CardItem("import_icons_from_folder") {
                        ArrowPreference(
                            title = stringResource(R.string.import_icons_from_folder),
                            summary = stringResource(R.string.import_icons_from_folder_summary),
                            onClick = { treeImportLauncher.launch(null) },
                        )
                    },
                ),
            )

            // ----------------------------------------------------- compatibility
            item(key = "compat_title") {
                SmallTitle(text = stringResource(R.string.compat_title))
            }
            item(key = "compat") {
                CardSegment(
                    isFirst = true,
                    isLast = true,
                    insidePadding = PaddingValues(16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.compat_desc),
                        style = MiuixTheme.textStyles.body2,
                        color = colors.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusBadge(
                            text = stringResource(R.string.badge_json),
                            container = colors.secondaryContainer,
                            content = colors.onSecondaryContainer,
                        )
                        StatusBadge(
                            text = stringResource(R.string.badge_merge_import),
                            container = colors.secondaryContainer,
                            content = colors.onSecondaryContainer,
                        )
                        StatusBadge(
                            text = stringResource(R.string.badge_settings_included),
                            container = colors.secondaryContainer,
                            content = colors.onSecondaryContainer,
                        )
                    }
                }
            }

            // --------------------------------------------------- current settings
            item(key = "current_title") {
                SmallTitle(text = stringResource(R.string.current_settings_title))
            }
            item(key = "current") {
                val themeLabels = themeModeLabels()
                val themeLabel = themeLabels.getOrElse(settings.themeMode) { themeLabels.first() }
                val onLabel = stringResource(R.string.toggle_on)
                val offLabel = stringResource(R.string.toggle_off)
                CardSegment(
                    isFirst = true,
                    isLast = true,
                    insidePadding = PaddingValues(16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.current_theme_line, themeLabel),
                        style = MiuixTheme.textStyles.body2,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(
                            R.string.current_prefs_line,
                            if (settings.includePrereleasesDefault) onLabel else offLabel,
                            if (settings.checkOnLaunch) onLabel else offLabel,
                        ),
                        style = MiuixTheme.textStyles.footnote2,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }

    val preview = pendingPreview
    val cachedPreview = remember { mutableStateOf(preview) }
    androidx.compose.runtime.SideEffect {
        if (preview != null) cachedPreview.value = preview
    }
    GlassDialog(
        show = preview != null,
        backdrop = LocalPageBackdrop.current,
        title = stringResource(R.string.import_select_title),
        summary = stringResource(R.string.import_select_summary),
        onDismissRequest = { pendingPreview = null },
    ) {
        val shownPreview = preview ?: cachedPreview.value
        if (shownPreview != null) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        text = stringResource(R.string.import_select_all),
                        enabled = preview != null,
                        onClick = { selectedIds = shownPreview.apps.mapTo(HashSet()) { it.id } },
                        textStyle = MiuixTheme.textStyles.body2,
                    )
                    TextButton(
                        text = stringResource(R.string.import_select_none),
                        enabled = preview != null,
                        onClick = { selectedIds = emptySet() },
                        textStyle = MiuixTheme.textStyles.body2,
                    )
                    Text(
                        text = stringResource(R.string.import_selected_count, selectedIds.size, shownPreview.apps.size),
                        style = MiuixTheme.textStyles.footnote2,
                        color = colors.onSurfaceVariantSummary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                AnimatedVisibility(
                    visible = shownPreview.duplicates.isNotEmpty(),
                    enter = GlassMotion.expandEnter,
                    exit = GlassMotion.expandExit,
                ) {
                    Column {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.import_duplicates_skipped, shownPreview.duplicates.size),
                            style = MiuixTheme.textStyles.footnote2,
                            color = colors.onSurfaceVariantSummary,
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        state = if (importSettings) ToggleableState.On else ToggleableState.Off,
                        onClick = { importSettings = !importSettings },
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MiuixTheme.textStyles.body2,
                        color = colors.onSurface,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.45f)
                        .verticalScroll(rememberScrollState()),
                ) {
                    shownPreview.apps.forEach { app ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                state = if (app.id in selectedIds) ToggleableState.On else ToggleableState.Off,
                                onClick = {
                                    selectedIds = if (app.id in selectedIds) selectedIds - app.id else selectedIds + app.id
                                },
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = app.name,
                                style = MiuixTheme.textStyles.body2,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GlassDialogTextButton(
                        text = stringResource(R.string.common_cancel),
                        enabled = preview != null,
                        onClick = { pendingPreview = null },
                        modifier = Modifier.weight(1f),
                    )
                    GlassDialogTextButton(
                        text = stringResource(R.string.import_action_selected),
                        enabled = preview != null,
                        onClick = {
                            val current = preview ?: return@GlassDialogTextButton
                            val chosen = current.apps.filter { it.id in selectedIds }
                            if (chosen.isEmpty()) {
                                vm.showMessage(context.getString(R.string.import_msg_nothing_selected))
                            } else {
                                vm.importSelectedBackup(
                                    chosen,
                                    if (importSettings) current.settings else null,
                                    current.customIcons,
                                ) { count ->
                                    vm.showMessage(context.getString(R.string.msg_imported, count))
                                }
                                pendingPreview = null
                            }
                        },
                        modifier = Modifier.weight(1f),
                        role = GlassDialogButtonRole.Primary,
                    )
                }
            }
        }
    }

    val pendingRestore = restoreInput
    GlassDialog(
        show = pendingRestore != null,
        backdrop = LocalPageBackdrop.current,
        title = stringResource(R.string.restore_title),
        summary = stringResource(R.string.restore_summary),
        onDismissRequest = { restoreInput = null },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassDialogTextButton(
                text = stringResource(R.string.common_cancel),
                enabled = restoreInput != null,
                onClick = { restoreInput = null },
                modifier = Modifier.weight(1f),
            )
            GlassDialogTextButton(
                text = stringResource(R.string.restore_action),
                enabled = restoreInput != null,
                onClick = {
                    val input = pendingRestore
                    restoreInput = null
                    if (input != null) {
                        vm.restoreBackup(input) { count, error ->
                            vm.showMessage(
                                error ?: context.getString(R.string.restore_msg_done, count),
                            )
                        }
                    }
                },
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Destructive,
            )
        }
    }
}
