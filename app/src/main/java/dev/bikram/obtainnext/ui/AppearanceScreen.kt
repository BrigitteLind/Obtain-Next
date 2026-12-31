package dev.bikram.obtainnext.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.bikram.obtainnext.ObtainXViewModel
import dev.bikram.obtainnext.R
import dev.bikram.obtainnext.data.AppLanguageTags
import dev.bikram.obtainnext.data.AppStore
import dev.bikram.obtainnext.data.LANGUAGE_SYSTEM
import dev.bikram.obtainnext.data.PredictiveBackStyle
import dev.bikram.obtainnext.data.Settings
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.RadioButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun AppearanceContent(
    vm: ObtainXViewModel,
    settings: Settings,
    bottomPadding: Dp,
    onBack: () -> Unit,
) {
    var showMaterials by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = showMaterials, onBack = { showMaterials = false })

    if (showMaterials) {
        AdvancedMaterialsContent(
            vm = vm,
            settings = settings,
            bottomPadding = bottomPadding,
            onBack = { showMaterials = false },
        )
        return
    }

    val colors = MiuixTheme.colorScheme
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val pageBackdrop = LocalPageBackdrop.current
    val languageOptions = appLanguageLabels()
    val themeOptions = themeModeLabels()
    val selectedTheme = AppStore.normalizeThemeMode(settings.themeMode).coerceIn(0, themeOptions.lastIndex)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        topBar = {
            BlurredBar(backdrop = backdrop) {
                AdaptiveTopAppBar(
                    title = stringResource(R.string.section_appearance),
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
            item(key = "interface_title") { SmallTitle(text = stringResource(R.string.appearance_interface)) }
            groupedCardItems(
                keyPrefix = "interface",
                items = listOf(
                    CardItem("theme") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 16.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.setting_theme_title),
                                style = MiuixTheme.textStyles.title4,
                                color = colors.onSurface,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.setting_theme_summary),
                                style = MiuixTheme.textStyles.footnote2,
                                color = colors.onSurfaceVariantSummary,
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                themeOptions.take(3).forEachIndexed { index, label ->
                                    ThemeModePreviewCard(
                                        modeIndex = index,
                                        label = label,
                                        selected = selectedTheme == index,
                                        onClick = {
                                            if (selectedTheme != index) {
                                                vm.updateSettings { it.copy(themeMode = index) }
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    },
                    CardItem("language") {
                        GlassDropdownPreference(
                            title = stringResource(R.string.setting_language_title),
                            summary = stringResource(R.string.setting_language_summary),
                            items = languageOptions,
                            selectedIndex = languageIndex(settings.language),
                            onSelectedIndexChange = { index ->
                                val tag = AppLanguageTags.getOrElse(index) { LANGUAGE_SYSTEM }
                                vm.updateSettings { it.copy(language = tag) }
                            },
                            backdrop = pageBackdrop,
                        )
                    },
                    CardItem("matchAppIconColors") {
                        SwitchPreference(
                            title = stringResource(R.string.pref_match_app_icon_colors),
                            summary = stringResource(R.string.pref_match_app_icon_colors_summary),
                            checked = settings.matchAppIconColors,
                            onCheckedChange = { enabled ->
                                vm.updateSettings { it.copy(matchAppIconColors = enabled) }
                            },
                        )
                    },
                ),
            )

            item(key = "navigation_title") { SmallTitle(text = stringResource(R.string.appearance_navigation)) }
            groupedCardItems(
                keyPrefix = "navigation",
                items = buildList {
                    add(
                        CardItem("wideScreenBottomBar") {
                            SwitchPreference(
                                title = stringResource(R.string.appearance_bottom_bar),
                                summary = stringResource(R.string.appearance_bottom_bar_summary),
                                checked = settings.wideScreenBottomBar,
                                onCheckedChange = { enabled -> vm.updateSettings { it.copy(wideScreenBottomBar = enabled) } },
                            )
                        },
                    )
                    add(
                        CardItem("showUpdateBadge") {
                            SwitchPreference(
                                title = stringResource(R.string.appearance_badge),
                                summary = stringResource(R.string.appearance_badge_summary),
                                checked = settings.showUpdateBadge,
                                onCheckedChange = { enabled -> vm.updateSettings { it.copy(showUpdateBadge = enabled) } },
                            )
                        },
                    )
                    add(
                        CardItem("predictiveBack") {
                            SwitchPreference(
                                title = stringResource(R.string.appearance_predictive_back),
                                summary = stringResource(R.string.appearance_predictive_back_summary),
                                checked = settings.predictiveBackEnabled,
                                onCheckedChange = { enabled ->
                                    vm.updateSettings { it.copy(predictiveBackEnabled = enabled) }
                                },
                            )
                        },
                    )
                    if (settings.predictiveBackEnabled) {
                        add(
                            CardItem("predictiveBackStyle") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 16.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.appearance_predictive_back_style),
                                        style = MiuixTheme.textStyles.title4,
                                        color = colors.onSurface,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = stringResource(R.string.appearance_predictive_back_style_summary),
                                        style = MiuixTheme.textStyles.footnote2,
                                        color = colors.onSurfaceVariantSummary,
                                    )
                                    Spacer(Modifier.height(14.dp))
                                    val currentStyle = PredictiveBackStyle.fromId(settings.predictiveBackStyle)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        listOf(
                                            PredictiveBackStyle.MIUIX to stringResource(R.string.predictive_back_style_miuix),
                                            PredictiveBackStyle.AOSP to stringResource(R.string.predictive_back_style_aosp),
                                        ).forEach { (style, label) ->
                                            PredictiveBackStylePreviewCard(
                                                style = style,
                                                label = label,
                                                selected = currentStyle == style,
                                                onClick = {
                                                    if (currentStyle != style) {
                                                        vm.updateSettings { it.copy(predictiveBackStyle = style.id) }
                                                    }
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            },
                        )
                    }
                },
            )

            item(key = "materials_title") { SmallTitle(text = stringResource(R.string.appearance_materials)) }
            groupedCardItems(
                keyPrefix = "materials",
                items = listOf(
                    CardItem("advancedMaterials") {
                        ArrowPreference(
                            title = stringResource(R.string.advanced_materials_title),
                            summary = stringResource(R.string.advanced_materials_summary),
                            onClick = { showMaterials = true },
                        )
                    },
                ),
            )

            item(key = "home_title") { SmallTitle(text = stringResource(R.string.appearance_home)) }
            groupedCardItems(
                keyPrefix = "home",
                items = listOf(
                    CardItem("topBarExpandable") {
                        SwitchPreference(
                            title = stringResource(R.string.appearance_expandable),
                            summary = stringResource(R.string.appearance_expandable_summary),
                            checked = settings.topBarExpandable,
                            onCheckedChange = { enabled -> vm.updateSettings { it.copy(topBarExpandable = enabled) } },
                        )
                    },
                    CardItem("cardCompact") {
                        SwitchPreference(
                            title = stringResource(R.string.appearance_compact_cards),
                            summary = stringResource(R.string.appearance_compact_cards_summary),
                            checked = settings.cardCompact,
                            onCheckedChange = { enabled -> vm.updateSettings { it.copy(cardCompact = enabled) } },
                        )
                    },
                ),
            )
        }
    }
}

@Composable
private fun AdvancedMaterialsContent(
    vm: ObtainXViewModel,
    settings: Settings,
    bottomPadding: Dp,
    onBack: () -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val shaderSupported = remember { isRuntimeShaderSupported() }
    val blurActive = LocalBlurEnabled.current

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        topBar = {
            BlurredBar(backdrop = backdrop) {
                AdaptiveTopAppBar(
                    title = stringResource(R.string.advanced_materials_title),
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
            item(key = "blur_title") {
                SmallTitle(text = stringResource(R.string.advanced_materials_blur_section))
            }
            groupedCardItems(
                keyPrefix = "materials_blur",
                items = listOf(
                    CardItem("blur") {
                        SwitchPreference(
                            title = stringResource(R.string.setting_blur_title),
                            summary = stringResource(
                                if (shaderSupported) R.string.setting_blur_summary else R.string.appearance_blur_unsupported,
                            ),
                            checked = blurActive,
                            enabled = shaderSupported,
                            onCheckedChange = { enabled -> vm.updateSettings { it.copy(blurEnabled = enabled) } },
                        )
                    },
                    CardItem("topBarBlur") {
                        SwitchPreference(
                            title = stringResource(R.string.appearance_top_bar_blur),
                            summary = stringResource(
                                if (blurActive) R.string.appearance_top_bar_blur_summary else R.string.appearance_blur_required,
                            ),
                            checked = blurActive && settings.topBarBlur,
                            enabled = blurActive,
                            onCheckedChange = { enabled -> vm.updateSettings { it.copy(topBarBlur = enabled) } },
                        )
                    },
                ),
            )

            item(key = "shape_title") {
                SmallTitle(text = stringResource(R.string.advanced_materials_shape_section))
            }
            groupedCardItems(
                keyPrefix = "materials_shape",
                items = listOf(
                    CardItem("smoothCorners") {
                        SwitchPreference(
                            title = stringResource(R.string.appearance_smooth_corners),
                            summary = stringResource(
                                if (shaderSupported) R.string.appearance_smooth_corners_summary else R.string.appearance_smooth_corners_unsupported,
                            ),
                            checked = settings.smoothCorners && shaderSupported,
                            enabled = shaderSupported,
                            onCheckedChange = { enabled -> vm.updateSettings { it.copy(smoothCorners = enabled) } },
                        )
                    },
                ),
            )
        }
    }
}

@Composable
private fun ThemeModePreviewCard(
    modeIndex: Int,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (selected) colors.primary.copy(alpha = 0.08f) else colors.surface)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) colors.primary else colors.dividerLine,
                shape = shape,
            )
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ThemeModePreviewCanvas(modeIndex = modeIndex)
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = null)
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MiuixTheme.textStyles.footnote1,
                color = if (selected) colors.primary else colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ThemeModePreviewCanvas(modeIndex: Int) {
    val accent = MiuixTheme.colorScheme.primary
    val shape = RoundedCornerShape(10.dp)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(96.dp)
            .clip(shape)
            .border(0.5.dp, Color.Black.copy(alpha = 0.08f), shape),
    ) {
        val fullWidth = maxWidth
        if (modeIndex == 0) {
            Row(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clipToBounds(),
                ) {
                    ThemeMockup(
                        dark = false,
                        accent = accent,
                        modifier = Modifier
                            .width(fullWidth)
                            .fillMaxHeight()
                            .align(Alignment.TopStart),
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clipToBounds(),
                ) {
                    ThemeMockup(
                        dark = true,
                        accent = accent,
                        modifier = Modifier
                            .width(fullWidth)
                            .fillMaxHeight()
                            .align(Alignment.TopEnd),
                    )
                }
            }
        } else {
            ThemeMockup(
                dark = modeIndex == 2,
                accent = accent,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun ThemeMockup(dark: Boolean, accent: Color, modifier: Modifier = Modifier) {
    val bg = if (dark) Color(0xFF121316) else Color(0xFFF1F3F7)
    val cardBg = if (dark) Color(0xFF282A30) else Color.White
    val titleColor = if (dark) Color(0xFFF2F3F5) else Color(0xFF24262B)
    val subColor = if (dark) Color(0xFF626670) else Color(0xFFC3C7D0)

    Column(modifier = modifier.background(bg).padding(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(26.dp)
                    .height(6.dp)
                    .background(titleColor.copy(alpha = 0.85f), RoundedCornerShape(3.dp)),
            )
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.9f)),
            )
        }
        Spacer(Modifier.height(8.dp))
        repeat(2) { index ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(cardBg, RoundedCornerShape(7.dp))
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(accent.copy(alpha = 0.24f)),
                )
                Spacer(Modifier.width(6.dp))
                Column {
                    Box(
                        modifier = Modifier
                            .width(if (index == 0) 30.dp else 24.dp)
                            .height(5.dp)
                            .background(titleColor.copy(alpha = 0.8f), RoundedCornerShape(2.dp)),
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .width(18.dp)
                            .height(4.dp)
                            .background(subColor, RoundedCornerShape(2.dp)),
                    )
                }
            }
            if (index == 0) Spacer(Modifier.height(5.dp))
        }
    }
}

@Composable
private fun PredictiveBackStylePreviewCard(
    style: PredictiveBackStyle,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (selected) colors.primary.copy(alpha = 0.08f) else colors.surface)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) colors.primary else colors.dividerLine,
                shape = shape,
            )
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PredictiveBackStylePreviewCanvas(style = style)
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = null)
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MiuixTheme.textStyles.footnote1,
                color = if (selected) colors.primary else colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Draws a representative mid-gesture frame from the exact runtime transform curves. */
@Composable
private fun PredictiveBackStylePreviewCanvas(style: PredictiveBackStyle) {
    val accent = MiuixTheme.colorScheme.primary
    val shape = RoundedCornerShape(10.dp)
    val previewProgress = 0.45f
    val backSpec = predictiveBackBackSpec(style, previewProgress, rtl = false)
    val frontSpec = predictiveBackFrontSpec(style, previewProgress, rtl = false)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(96.dp)
            .clip(shape)
            .background(if (style == PredictiveBackStyle.AOSP) Color.Black else Color.Transparent)
            .border(0.5.dp, Color.Black.copy(alpha = 0.08f), shape),
    ) {
        val fullWidth = maxWidth
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = backSpec.translationXFraction * size.width
                    scaleX = backSpec.scale
                    scaleY = backSpec.scale
                    alpha = backSpec.alpha
                },
        ) {
            ThemeMockup(
                dark = true,
                accent = accent,
                modifier = Modifier
                    .width(fullWidth)
                    .fillMaxHeight(),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = backSpec.scrimAlpha)),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .graphicsLayer {
                    translationX = frontSpec.translationXFraction * size.width
                    scaleX = frontSpec.scale
                    scaleY = frontSpec.scale
                    alpha = frontSpec.alpha
                    clip = true
                },
        ) {
            ThemeMockup(
                dark = false,
                accent = accent,
                modifier = Modifier
                    .width(fullWidth)
                    .fillMaxHeight(),
            )
        }
    }
}
