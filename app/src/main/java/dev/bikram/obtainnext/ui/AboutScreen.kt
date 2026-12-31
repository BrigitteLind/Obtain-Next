package dev.bikram.obtainnext.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.PackageInfoCompat
import dev.bikram.obtainnext.ObtainXViewModel
import dev.bikram.obtainnext.R
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun AboutContent(
    vm: ObtainXViewModel,
    bottomPadding: Dp,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val colors = MiuixTheme.colorScheme
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val pageBackdrop = LocalPageBackdrop.current
    val context = LocalContext.current

    val packageInfo = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
    }
    val rawVersion = packageInfo?.versionName.orEmpty().ifBlank { "—" }
    val versionName = if (rawVersion.startsWith("v", ignoreCase = true)) rawVersion else "v$rawVersion"
    val versionCode = packageInfo?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0L
    val versionText = "$versionName ($versionCode)"

    var showLicenses by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        topBar = {
            BlurredBar(backdrop = backdrop) {
                AdaptiveTopAppBar(
                    title = stringResource(R.string.section_about),
                    scrollBehavior = scrollBehavior,
                    navigationIcon = { BackNavigationIcon(onClick = onBack) },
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
            // ------------------------------------------------------ hero card
            item(key = "about_hero") {
                CardSegment(isFirst = true, isLast = true, outerBottomPadding = 12.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .squircleSurface(colorResource(R.color.ic_launcher_background), 16.dp),
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_launcher_foreground),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = stringResource(R.string.about_title),
                            style = MiuixTheme.textStyles.title2,
                            color = colors.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = versionText,
                            style = MiuixTheme.textStyles.footnote1,
                            color = colors.onSurfaceVariantSummary,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.about_desc),
                            style = MiuixTheme.textStyles.body2,
                            color = colors.onSurfaceVariantSummary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            // ---------------------------------------------------- information
            groupedCardItems(
                keyPrefix = "about_info",
                items = listOf(
                    CardItem("version") {
                        AboutInfoRow(
                            title = stringResource(R.string.about_version_title),
                            value = versionText,
                        )
                    },
                    CardItem("package") {
                        AboutInfoRow(
                            title = stringResource(R.string.about_package_title),
                            value = context.packageName,
                        )
                    },
                ),
            )

            // --------------------------------------------------------- links
            item(key = "about_links_title") {
                SmallTitle(text = stringResource(R.string.about_links_title))
            }
            groupedCardItems(
                keyPrefix = "about_links",
                items = listOf(
                    CardItem("repo") {
                        ArrowPreference(
                            title = stringResource(R.string.link_repo_title),
                            summary = stringResource(R.string.link_repo_summary),
                            onClick = { vm.openUrl("https://github.com/BrigitteLind/Obtain-Next") },
                        )
                    },
                    CardItem("obtainx") {
                        ArrowPreference(
                            title = stringResource(R.string.link_obtainx_title),
                            summary = stringResource(R.string.link_obtainx_summary),
                            onClick = { vm.openUrl("https://github.com/bikram-agarwal/ObtainX") },
                        )
                    },
                    CardItem("miuix") {
                        ArrowPreference(
                            title = stringResource(R.string.link_miuix_title),
                            summary = stringResource(R.string.link_miuix_summary),
                            onClick = { vm.openUrl("https://github.com/compose-miuix-ui/miuix") },
                        )
                    },
                ),
            )

            // ----------------------------------------------------- open source
            item(key = "about_oss_title") {
                SmallTitle(text = stringResource(R.string.about_oss_title))
            }
            groupedCardItems(
                keyPrefix = "about_oss",
                items = listOf(
                    CardItem("licenses") {
                        ArrowPreference(
                            title = stringResource(R.string.about_licenses_title),
                            summary = stringResource(R.string.about_licenses_summary),
                            onClick = { showLicenses = true },
                        )
                    },
                ),
            )
        }
    }

    GlassDialog(
        show = showLicenses,
        backdrop = pageBackdrop,
        title = stringResource(R.string.about_licenses_title),
        onDismissRequest = { showLicenses = false },
    ) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.about_licenses_dialog_text),
                style = MiuixTheme.textStyles.body2,
                color = colors.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 16.dp),
            )
            GlassDialogTextButton(
                text = stringResource(R.string.common_confirm),
                onClick = { if (showLicenses) showLicenses = false },
                modifier = Modifier.fillMaxWidth(),
                role = GlassDialogButtonRole.Primary,
            )
        }
    }
}

@Composable
private fun AboutInfoRow(title: String, value: String) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MiuixTheme.textStyles.body1,
            color = colors.onSurface,
        )
        Spacer(Modifier.width(16.dp))
        Text(
            text = value,
            style = MiuixTheme.textStyles.body1,
            color = colors.onSurfaceVariantSummary,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}
