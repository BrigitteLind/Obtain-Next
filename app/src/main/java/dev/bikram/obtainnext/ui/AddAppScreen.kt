package dev.bikram.obtainnext.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.bikram.obtainnext.ObtainXViewModel
import dev.bikram.obtainnext.R
import dev.bikram.obtainnext.data.InstalledCandidate
import dev.bikram.obtainnext.data.SourceType
import dev.bikram.obtainnext.data.filterInstalledCandidates
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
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
    onAdded: (addedAppId: String?) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val blurActive = backdrop != null

    val urlState = rememberTextFieldState()
    val nameState = rememberTextFieldState()
    val versionState = rememberTextFieldState()
    val apkFilterState = rememberTextFieldState()
    var includePrereleases by rememberSaveable { mutableStateOf(defaultIncludePrereleases) }
    var trackOnly by rememberSaveable { mutableStateOf(false) }
    var onDemandOnly by rememberSaveable { mutableStateOf(false) }
    var apkFilterInvert by rememberSaveable { mutableStateOf(false) }
    var fallbackToOlderReleases by rememberSaveable { mutableStateOf(true) }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val batchState = rememberTextFieldState()
    var batchLoading by remember { mutableStateOf(false) }
    var batchResult by remember { mutableStateOf<String?>(null) }
    var batchFailures by remember { mutableStateOf<List<String>>(emptyList()) }
    var showInstalledPicker by remember { mutableStateOf(false) }
    var pickerLoading by remember { mutableStateOf(false) }
    var installedCandidates by remember { mutableStateOf<List<InstalledCandidate>>(emptyList()) }
    val pickerQueryState = rememberTextFieldState()
    var pickerSelection by remember { mutableStateOf(emptySet<String>()) }
    val pickerQuery = pickerQueryState.text.toString().trim()
    val visibleCandidates = installedCandidates.filter {
        pickerQuery.isEmpty() ||
            it.label.contains(pickerQuery, ignoreCase = true) ||
            it.packageName.contains(pickerQuery, ignoreCase = true)
    }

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
            overscrollEffect = null,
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
                    val shownDetected = rememberLastNonNull(detected)
                    AnimatedVisibility(
                        visible = detected != null,
                        enter = GlassMotion.expandEnter,
                        exit = GlassMotion.expandExit,
                    ) {
                        if (shownDetected != null) {
                            Column {
                                Spacer(Modifier.height(10.dp))
                                StatusBadge(
                                    text = stringResource(R.string.detected_source, shownDetected),
                                    container = colors.primaryContainer,
                                    content = colors.onPrimaryContainer,
                                )
                            }
                        }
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
                    add(
                        CardItem("track_only") {
                            SwitchPreference(
                                title = stringResource(R.string.track_only_title),
                                summary = stringResource(R.string.track_only_summary),
                                checked = trackOnly,
                                onCheckedChange = { trackOnly = it },
                                enabled = !loading,
                            )
                        },
                    )
                    add(
                        CardItem("on_demand") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateContentSize(GlassMotion.sizeChangeSpec),
                            ) {
                                SwitchPreference(
                                    title = stringResource(R.string.track_on_demand_title),
                                    summary = stringResource(R.string.track_on_demand_summary),
                                    checked = onDemandOnly,
                                    onCheckedChange = { onDemandOnly = it },
                                    enabled = !loading,
                                )
                                // Advanced rows live inside the same card item so the
                                // grouped card's corner radius never jumps while expanding.
                                AnimatedVisibility(
                                    visible = showAdvanced,
                                    enter = GlassMotion.expandEnter,
                                    exit = GlassMotion.expandExit,
                                ) {
                                    Column(Modifier.fillMaxWidth()) {
                                        SwitchPreference(
                                            title = stringResource(R.string.apk_filter_invert_title),
                                            summary = stringResource(R.string.apk_filter_invert_summary),
                                            checked = apkFilterInvert,
                                            onCheckedChange = { apkFilterInvert = it },
                                            enabled = !loading,
                                        )
                                        SwitchPreference(
                                            title = stringResource(R.string.apk_fallback_older_title),
                                            summary = stringResource(R.string.apk_fallback_older_summary),
                                            checked = fallbackToOlderReleases,
                                            onCheckedChange = { fallbackToOlderReleases = it },
                                            enabled = !loading,
                                        )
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
                                        }
                                    }
                                }
                            }
                        },
                    )
                },
            )

            // ---------------------------------------------------------- error
            item(key = "error") {
                val shownError = rememberLastNonNull(error)
                AnimatedVisibility(
                    visible = error != null,
                    enter = GlassMotion.expandEnter,
                    exit = GlassMotion.expandExit,
                ) {
                    if (shownError != null) {
                        CardSegment(
                            isFirst = true,
                            isLast = true,
                            color = colors.errorContainer,
                            contentColor = colors.onErrorContainer,
                            insidePadding = PaddingValues(16.dp),
                        ) {
                            Text(
                                text = shownError,
                                style = MiuixTheme.textStyles.body2,
                            )
                        }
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
                            var addedAppId: String? = null
                            vm.addApp(
                                rawUrl = urlState.text.toString(),
                                includePrereleases = includePrereleases,
                                nameOverride = nameState.text.toString(),
                                versionRegex = versionState.text.toString(),
                                apkFilterRegex = apkFilterState.text.toString(),
                                onResult = { ok, msg ->
                                    loading = false
                                    if (ok) {
                                        urlState.clearText()
                                        nameState.clearText()
                                        versionState.clearText()
                                        apkFilterState.clearText()
                                        trackOnly = false
                                        onDemandOnly = false
                                        apkFilterInvert = false
                                        fallbackToOlderReleases = true
                                        showAdvanced = false
                                        error = null
                                        onAdded(addedAppId)
                                    } else {
                                        error = msg
                                    }
                                },
                                onAddedId = { addedAppId = it },
                                trackOnly = trackOnly,
                                onDemandOnly = onDemandOnly,
                                apkFilterInvert = apkFilterInvert,
                                fallbackToOlderReleases = fallbackToOlderReleases,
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
                    AnimatedVisibility(
                        visible = loading,
                        enter = GlassMotion.expandEnter,
                        exit = GlassMotion.expandExit,
                    ) {
                        Column {
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            // ------------------------------------------------ supported list
            item(key = "supported_title") {
                SmallTitle(text = stringResource(R.string.supported_title))
            }
            item(key = "batch_title") {
                SmallTitle(text = stringResource(R.string.batch_add_title))
            }
            item(key = "batch_form") {
                CardSegment(
                    isFirst = true,
                    isLast = false,
                    insidePadding = PaddingValues(16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.batch_add_summary),
                        style = MiuixTheme.textStyles.footnote2,
                        color = colors.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(10.dp))
                    GlassTextField(
                        state = batchState,
                        label = stringResource(R.string.batch_add_hint),
                        useLabelAsPlaceholder = true,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !batchLoading,
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            if (batchLoading) return@Button
                            batchLoading = true
                            batchResult = null
                            batchFailures = emptyList()
                            vm.bulkAddSources(batchState.text.toString()) { added, failures ->
                                batchLoading = false
                                batchResult = context.getString(R.string.batch_add_result, added, failures.size)
                                batchFailures = failures
                                if (added > 0) batchState.clearText()
                                if (added > 0) onAdded(null)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !batchLoading && batchState.text.isNotBlank(),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        insideMargin = PaddingValues(vertical = 12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.batch_add_action),
                            style = MiuixTheme.textStyles.button,
                            color = colors.onPrimary,
                        )
                    }
                    AnimatedVisibility(
                        visible = batchLoading,
                        enter = GlassMotion.expandEnter,
                        exit = GlassMotion.expandExit,
                    ) {
                        Column {
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
            item(key = "batch_picker") {
                CardSegment(
                    isFirst = false,
                    isLast = true,
                    outerBottomPadding = 12.dp,
                ) {
                    ArrowPreference(
                        title = stringResource(R.string.bulk_picker_title),
                        summary = stringResource(R.string.bulk_picker_summary),
                        onClick = {
                            showInstalledPicker = true
                            pickerLoading = true
                            pickerSelection = emptySet()
                            pickerQueryState.clearText()
                            scope.launch {
                                installedCandidates = filterInstalledCandidates(
                                    vm.loadInstalledCandidates(),
                                    vm.apps.value.map { it.url },
                                )
                                pickerLoading = false
                            }
                        },
                    )
                    // Batch outcome rows live inside the picker card so showing or
                    // clearing them never changes the card's rounded corners.
                    val shownBatchResult = rememberLastNonNull(batchResult)
                    AnimatedVisibility(
                        visible = batchResult != null,
                        enter = GlassMotion.expandEnter,
                        exit = GlassMotion.expandExit,
                    ) {
                        if (shownBatchResult != null) {
                            Text(
                                text = shownBatchResult,
                                style = MiuixTheme.textStyles.body2,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                            )
                        }
                    }
                    val shownFailures = rememberLastNonNull(batchFailures.takeIf { it.isNotEmpty() })
                    AnimatedVisibility(
                        visible = batchFailures.isNotEmpty(),
                        enter = GlassMotion.expandEnter,
                        exit = GlassMotion.expandExit,
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            shownFailures?.forEachIndexed { index, line ->
                                Text(
                                    text = stringResource(R.string.batch_add_failed_line, index + 1, line),
                                    style = MiuixTheme.textStyles.footnote2,
                                    color = colors.onSurfaceVariantSummary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                )
                            }
                        }
                    }
                }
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

    GlassDialog(
        show = showInstalledPicker,
        backdrop = LocalPageBackdrop.current,
        title = stringResource(R.string.bulk_picker_title),
        summary = stringResource(R.string.bulk_picker_summary),
        onDismissRequest = { showInstalledPicker = false },
    ) {
        Column(Modifier.fillMaxWidth()) {
            GlassTextField(
                readOnly = !showInstalledPicker,
                state = pickerQueryState,
                label = stringResource(R.string.batch_add_hint),
                useLabelAsPlaceholder = true,
                modifier = Modifier.fillMaxWidth(),
                lineLimits = TextFieldLineLimits.SingleLine,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    text = stringResource(R.string.import_select_all),
                    onClick = { pickerSelection = visibleCandidates.mapTo(HashSet()) { it.packageName } },
                    textStyle = MiuixTheme.textStyles.body2,
                )
                TextButton(
                    text = stringResource(R.string.import_select_none),
                    onClick = { pickerSelection = emptySet() },
                    textStyle = MiuixTheme.textStyles.body2,
                )
                Text(
                    text = stringResource(R.string.import_selected_count, pickerSelection.size, visibleCandidates.size),
                    style = MiuixTheme.textStyles.footnote2,
                    color = colors.onSurfaceVariantSummary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(8.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.45f)
                    .verticalScroll(rememberScrollState()),
            ) {
                AnimatedVisibility(
                    visible = pickerLoading,
                    enter = GlassMotion.expandEnter,
                    exit = GlassMotion.expandExit,
                ) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                visibleCandidates.forEach { candidate ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            state = if (candidate.packageName in pickerSelection) ToggleableState.On else ToggleableState.Off,
                            onClick = {
                                pickerSelection = if (candidate.packageName in pickerSelection) {
                                    pickerSelection - candidate.packageName
                                } else {
                                    pickerSelection + candidate.packageName
                                }
                            },
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = candidate.label,
                                style = MiuixTheme.textStyles.body2,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = candidate.packageName,
                                style = MiuixTheme.textStyles.footnote2,
                                color = colors.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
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
                    enabled = showInstalledPicker,
                    onClick = { showInstalledPicker = false },
                    modifier = Modifier.weight(1f),
                )
                GlassDialogTextButton(
                    text = stringResource(R.string.bulk_picker_action),
                    enabled = showInstalledPicker,
                    onClick = {
                        val chosen = pickerSelection.toList()
                        showInstalledPicker = false
                        if (chosen.isEmpty()) {
                            vm.showMessage(context.getString(R.string.import_msg_nothing_selected))
                        } else {
                            vm.bulkAddPackages(chosen) { added, failures ->
                                batchResult = context.getString(R.string.batch_add_result, added, failures.size)
                                batchFailures = failures
                                if (added > 0) onAdded(null)
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Primary,
                )
            }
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
