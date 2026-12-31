package dev.bikram.obtainnext.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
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
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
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

    val isDark = LocalAppDarkMode.current
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val pageBackdrop = LocalPageBackdrop.current
    val languageOptions = appLanguageLabels()
    val selectedTheme = AppStore.normalizeThemeMode(settings.themeMode)
    val widePreview = rememberIsWideScreen()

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
                top = innerPadding.calculateTopPadding() + 12.dp,
                bottom = bottomPadding + 28.dp,
            ),
        ) {
            item(key = "themePreview") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ThemeModePreview(
                            title = stringResource(R.string.theme_light),
                            dark = false,
                            wide = widePreview,
                            isSelected = !isDark,
                            onClick = { vm.updateSettings { it.copy(themeMode = 1) } },
                            modifier = Modifier.weight(1f),
                        )
                        ThemeModePreview(
                            title = stringResource(R.string.theme_dark),
                            dark = true,
                            wide = widePreview,
                            isSelected = isDark,
                            onClick = { vm.updateSettings { it.copy(themeMode = 2) } },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            groupedCardItems(
                keyPrefix = "themeMode",
                items = listOf(
                    CardItem("themeSystem") {
                        SwitchPreference(
                            title = stringResource(R.string.theme_system),
                            checked = selectedTheme == 0,
                            onCheckedChange = { follow ->
                                vm.updateSettings {
                                    it.copy(themeMode = if (follow) 0 else if (isDark) 2 else 1)
                                }
                            },
                        )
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
                ),
            )

            item(key = "interface_title") { SmallTitle(text = stringResource(R.string.appearance_interface)) }
            groupedCardItems(
                keyPrefix = "interface",
                items = listOf(
                    CardItem("advancedMaterials") {
                        ArrowPreference(
                            title = stringResource(R.string.advanced_materials_title),
                            summary = stringResource(R.string.advanced_materials_summary),
                            onClick = { showMaterials = true },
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

            item(key = "navigation_title") { SmallTitle(text = stringResource(R.string.appearance_navigation)) }
            groupedCardItems(
                keyPrefix = "navigation",
                items = buildList {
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
                        val currentStyle = PredictiveBackStyle.fromId(settings.predictiveBackStyle)
                        add(
                            CardItem("predictiveBackStyle") {
                                GlassDropdownPreference(
                                    title = stringResource(R.string.appearance_predictive_back_style),
                                    summary = stringResource(R.string.appearance_predictive_back_style_summary),
                                    items = listOf(
                                        stringResource(R.string.predictive_back_style_miuix),
                                        stringResource(R.string.predictive_back_style_aosp),
                                    ),
                                    selectedIndex = if (currentStyle == PredictiveBackStyle.AOSP) 1 else 0,
                                    onSelectedIndexChange = { index ->
                                        val style = if (index == 1) PredictiveBackStyle.AOSP else PredictiveBackStyle.MIUIX
                                        vm.updateSettings { it.copy(predictiveBackStyle = style.id) }
                                    },
                                    backdrop = pageBackdrop,
                                )
                            },
                        )
                    }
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
                },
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
private fun ThemeModePreview(
    title: String,
    dark: Boolean,
    wide: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        cornerRadius = 26.dp,
        insideMargin = PaddingValues(vertical = 6.dp),
        colors = CardDefaults.defaultColors(color = Color.Transparent),
        pressFeedbackType = PressFeedbackType.Sink,
        showIndication = true,
        onClick = onClick,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .squircleBorder(
                    width = 3.dp,
                    color = if (isSelected) MiuixTheme.colorScheme.primary else Color.Transparent,
                    cornerRadius = 26.dp,
                )
                .padding(6.dp),
        ) {
            ThemeModeIllustration(dark = dark, wide = wide)
        }
        Text(
            text = title,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            color = if (isSelected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceSecondary,
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ThemeModeIllustration(dark: Boolean, wide: Boolean) {
    val gradientColors = listOf(
        Color(0xFF406EFF),
        Color(0xFF55B9FA),
    )
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(if (wide) 2f else 1f)
            .squircleClip(20.dp),
    ) {
        drawRect(
            brush = androidx.compose.ui.graphics.Brush.linearGradient(gradientColors),
            size = size,
        )

        val barHeight = 176f
        val barWidth = size.width * 0.84f
        val startX = (size.width - barWidth) / 2f
        val barColor = Color.White.copy(alpha = 0.28f)
        val strokeWidth = 24f

        val topOffset = if (wide) size.height * 0.27f else size.height * 0.22f
        val bottomOffset = topOffset + size.height * 0.40f

        fun drawCardLine(topY: Float, shortLine: Boolean) {
            drawRoundRect(
                color = barColor,
                topLeft = Offset(startX, topY),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(44f, 44f),
            )
            drawLine(
                color = Color.White.copy(alpha = 0.45f),
                start = Offset(startX + strokeWidth * 2f, topY + barHeight * 0.38f),
                end = Offset(startX + barWidth - strokeWidth * 3f, topY + barHeight * 0.38f),
                strokeWidth = strokeWidth,
            )
            drawLine(
                color = Color.White.copy(alpha = 0.35f),
                start = Offset(startX + strokeWidth * 2f, topY + barHeight * 0.68f),
                end = Offset(startX + barWidth * (if (shortLine) 0.45f else 0.62f), topY + barHeight * 0.68f),
                strokeWidth = strokeWidth,
            )
        }
        drawCardLine(topOffset, shortLine = false)
        drawCardLine(bottomOffset, shortLine = true)

        if (dark) {
            drawRect(
                color = Color.Black.copy(alpha = 0.32f),
                size = size,
            )
        }
    }
}
