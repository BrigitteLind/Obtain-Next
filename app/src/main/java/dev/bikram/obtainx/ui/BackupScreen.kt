package dev.bikram.obtainx.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.bikram.obtainx.ObtainXViewModel
import dev.bikram.obtainx.R
import dev.bikram.obtainx.data.Settings
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> if (uri != null) vm.exportBackup(uri) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) vm.importBackupFrom(uri) }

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
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = bottomPadding + 28.dp,
            ),
        ) {
            // --------------------------------------------------------- summary
            item(key = "library") {
                val categoryCount = remember(apps) {
                    apps.flatMap { it.categories }.distinct().size
                }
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
                            categoryCount,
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
                            title = stringResource(R.string.export_backup_title),
                            summary = stringResource(R.string.export_backup_summary),
                            onClick = {
                                val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                                exportLauncher.launch("obtainx-backup-$stamp.json")
                            },
                        )
                    },
                    CardItem("import") {
                        ArrowPreference(
                            title = stringResource(R.string.import_backup_title),
                            summary = stringResource(R.string.import_backup_summary),
                            onClick = {
                                importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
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
}
