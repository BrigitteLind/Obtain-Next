package dev.bikram.obtainnext.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.bikram.obtainnext.ObtainXViewModel
import dev.bikram.obtainnext.R
import dev.bikram.obtainnext.data.AppLanguageTags
import dev.bikram.obtainnext.data.AppStore
import dev.bikram.obtainnext.data.LANGUAGE_SYSTEM
import dev.bikram.obtainnext.data.Settings
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun AppearanceContent(
    vm: ObtainXViewModel,
    settings: Settings,
    bottomPadding: Dp,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val pageBackdrop = LocalPageBackdrop.current
    val shaderSupported = remember { isRuntimeShaderSupported() }
    val blurActive = LocalBlurEnabled.current
    val themeOptions = themeModeLabels()
    val languageOptions = appLanguageLabels()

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
                        GlassDropdownPreference(
                            title = stringResource(R.string.setting_theme_title),
                            summary = stringResource(R.string.setting_theme_summary),
                            items = themeOptions,
                            selectedIndex = AppStore.normalizeThemeMode(settings.themeMode)
                                .coerceIn(0, themeOptions.lastIndex),
                            onSelectedIndexChange = { index -> vm.updateSettings { it.copy(themeMode = index) } },
                            backdrop = pageBackdrop,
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

            item(key = "navigation_title") { SmallTitle(text = stringResource(R.string.appearance_navigation)) }
            groupedCardItems(
                keyPrefix = "navigation",
                items = listOf(
                    CardItem("wideScreenBottomBar") {
                        SwitchPreference(
                            title = stringResource(R.string.appearance_bottom_bar),
                            summary = stringResource(R.string.appearance_bottom_bar_summary),
                            checked = settings.wideScreenBottomBar,
                            onCheckedChange = { enabled -> vm.updateSettings { it.copy(wideScreenBottomBar = enabled) } },
                        )
                    },
                    CardItem("showUpdateBadge") {
                        SwitchPreference(
                            title = stringResource(R.string.appearance_badge),
                            summary = stringResource(R.string.appearance_badge_summary),
                            checked = settings.showUpdateBadge,
                            onCheckedChange = { enabled -> vm.updateSettings { it.copy(showUpdateBadge = enabled) } },
                        )
                    },
                ),
            )

            item(key = "effects_title") { SmallTitle(text = stringResource(R.string.appearance_effects)) }
            groupedCardItems(
                keyPrefix = "effects",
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
