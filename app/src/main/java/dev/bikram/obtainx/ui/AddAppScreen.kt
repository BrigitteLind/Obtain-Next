package dev.bikram.obtainx.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bikram.obtainx.ObtainXViewModel
import dev.bikram.obtainx.R
import dev.bikram.obtainx.data.SourceType
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun AddAppContent(
    vm: ObtainXViewModel,
    defaultIncludePrereleases: Boolean,
    bottomPadding: Dp,
    onAdded: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val blurActive = backdrop != null

    val urlState = rememberTextFieldState()
    val nameState = rememberTextFieldState()
    val versionState = rememberTextFieldState()
    val apkFilterState = rememberTextFieldState()
    val categoryState = rememberTextFieldState()
    val apps by vm.apps.collectAsStateWithLifecycle()
    var categories by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var includePrereleases by rememberSaveable { mutableStateOf(defaultIncludePrereleases) }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val urlText = urlState.text.toString()
    val detected = localizedSourceDescription(urlText)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        topBar = {
            BlurredBar(backdrop = backdrop, blurActive = blurActive) {
                AdaptiveTopAppBar(
                    title = stringResource(R.string.add_title),
                    subtitle = stringResource(R.string.add_subtitle),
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
            // ------------------------------------------------------------ url
            item(key = "url") {
                CardSegment(
                    isFirst = true,
                    isLast = true,
                    insidePadding = PaddingValues(16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.add_url_title),
                        style = MiuixTheme.textStyles.title4,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.add_url_summary),
                        style = MiuixTheme.textStyles.footnote2,
                        color = colors.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(12.dp))
                    GlassTextField(
                        state = urlState,
                        label = stringResource(R.string.add_url_placeholder),
                        useLabelAsPlaceholder = true,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !loading,
                        lineLimits = TextFieldLineLimits.SingleLine,
                    )
                    if (detected != null) {
                        Spacer(Modifier.height(10.dp))
                        StatusBadge(
                            text = stringResource(R.string.detected_source, detected),
                            container = colors.primaryContainer,
                            content = colors.onPrimaryContainer,
                        )
                    }
                }
            }

            // -------------------------------------------------------- options
            item(key = "options_title") {
                SmallTitle(text = stringResource(R.string.section_options))
            }
            groupedCardItems(
                keyPrefix = "add_options",
                items = buildList {
                    add(
                        CardItem("prerelease") {
                            SwitchPreference(
                                title = stringResource(R.string.option_prerelease_title),
                                summary = stringResource(R.string.option_prerelease_summary),
                                checked = includePrereleases,
                                onCheckedChange = { includePrereleases = it },
                                enabled = !loading,
                            )
                        },
                    )
                    add(
                        CardItem("advanced") {
                            ArrowPreference(
                                title = stringResource(R.string.advanced_options_title),
                                summary = stringResource(
                                    if (showAdvanced) R.string.advanced_options_collapse
                                    else R.string.advanced_options_expand,
                                ),
                                onClick = { showAdvanced = !showAdvanced },
                                holdDownState = showAdvanced,
                            )
                        },
                    )
                    if (showAdvanced) {
                        add(
                            CardItem("advanced_fields") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 14.dp),
                                ) {
                                    GlassTextField(
                                        state = nameState,
                                        label = stringResource(R.string.field_name_override),
                                        modifier = Modifier.fillMaxWidth(),
                                        enabled = !loading,
                                        lineLimits = TextFieldLineLimits.SingleLine,
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    GlassTextField(
                                        state = versionState,
                                        label = stringResource(R.string.field_version_regex_optional),
                                        modifier = Modifier.fillMaxWidth(),
                                        enabled = !loading,
                                        lineLimits = TextFieldLineLimits.SingleLine,
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    GlassTextField(
                                        state = apkFilterState,
                                        label = stringResource(R.string.field_apk_filter_optional),
                                        modifier = Modifier.fillMaxWidth(),
                                        enabled = !loading,
                                        lineLimits = TextFieldLineLimits.SingleLine,
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    CategoryPicker(
                                        state = categoryState,
                                        apps = apps,
                                        selected = categories,
                                        onChange = { categories = it },
                                        enabled = !loading,
                                    )
                                }
                            },
                        )
                    }
                },
            )

            // ---------------------------------------------------------- error
            if (error != null) {
                item(key = "error") {
                    CardSegment(
                        isFirst = true,
                        isLast = true,
                        color = colors.errorContainer,
                        contentColor = colors.onErrorContainer,
                        insidePadding = PaddingValues(16.dp),
                    ) {
                        Text(
                            text = error.orEmpty(),
                            style = MiuixTheme.textStyles.body2,
                        )
                    }
                }
            }

            // --------------------------------------------------- add button
            item(key = "add_button") {
                Column(Modifier.padding(horizontal = 12.dp)) {
                    Button(
                        onClick = {
                            if (loading) return@Button
                            loading = true
                            error = null
                            vm.addApp(
                                rawUrl = urlState.text.toString(),
                                includePrereleases = includePrereleases,
                                nameOverride = nameState.text.toString(),
                                versionRegex = versionState.text.toString(),
                                apkFilterRegex = apkFilterState.text.toString(),
                                categories = categories.withPendingName(categoryState),
                                onResult = { ok, msg ->
                                    loading = false
                                    if (ok) {
                                        urlState.clearText()
                                        nameState.clearText()
                                        versionState.clearText()
                                        apkFilterState.clearText()
                                        categoryState.clearText()
                                        categories = emptyList()
                                        showAdvanced = false
                                        error = null
                                        onAdded()
                                    } else {
                                        error = msg
                                    }
                                },
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !loading && urlText.isNotBlank(),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        insideMargin = PaddingValues(vertical = 14.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (loading) R.string.add_button_loading else R.string.add_button,
                            ),
                            style = MiuixTheme.textStyles.button,
                            color = if (urlText.isNotBlank() && !loading) colors.onPrimary else colors.disabledOnPrimaryButton,
                        )
                    }
                    if (loading) {
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }

            // ------------------------------------------------ supported list
            item(key = "supported_title") {
                SmallTitle(text = stringResource(R.string.supported_title))
            }
            groupedCardItems(
                keyPrefix = "add_supported",
                items = listOf(
                    CardItem("github") {
                        SupportedRow(
                            title = SourceType.GITHUB.localizedLabel(),
                            summary = stringResource(R.string.supported_github_summary),
                        )
                    },
                    CardItem("fdroid") {
                        SupportedRow(
                            title = SourceType.FDROID.localizedLabel(),
                            summary = stringResource(R.string.supported_fdroid_summary),
                        )
                    },
                    CardItem("gitlab") {
                        SupportedRow(
                            title = SourceType.GITLAB.localizedLabel(),
                            summary = stringResource(R.string.supported_gitlab_summary),
                        )
                    },
                    CardItem("codeberg") {
                        SupportedRow(
                            title = SourceType.CODEBERG.localizedLabel(),
                            summary = stringResource(R.string.supported_codeberg_summary),
                        )
                    },
                    CardItem("direct") {
                        SupportedRow(
                            title = SourceType.DIRECT_APK.localizedLabel(),
                            summary = stringResource(R.string.supported_direct_summary),
                        )
                    },
                    CardItem("html") {
                        SupportedRow(
                            title = SourceType.HTML.localizedLabel(),
                            summary = stringResource(R.string.supported_html_summary),
                        )
                    },
                ),
            )
        }
    }
}

@Composable
private fun SupportedRow(title: String, summary: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            text = title,
            style = MiuixTheme.textStyles.body1,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Text(
            text = summary,
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}
