package dev.bikram.obtainnext.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.PackageInfoCompat
import dev.bikram.obtainnext.ObtainXViewModel
import dev.bikram.obtainnext.R
import dev.bikram.obtainnext.ui.effect.BgEffectBackground
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurBlendMode
import top.yukonga.miuix.kmp.blur.BlurColors
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun AboutContent(
    vm: ObtainXViewModel,
    bottomPadding: Dp,
    onBack: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val scrollBehavior = MiuixScrollBehavior()
    val lazyListState = rememberLazyListState()
    val context = LocalContext.current

    // Frame-rate scroll progress kept in State form; read sites are limited to topBar and graphicsLayer.
    val scrollProgressState = remember {
        computedStateOf {
            when {
                lazyListState.firstVisibleItemIndex > 0 -> 1f

                else -> {
                    val spacer = lazyListState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "logoSpacer" }
                    if (spacer != null && spacer.size > 0) {
                        (lazyListState.firstVisibleItemScrollOffset.toFloat() / spacer.size).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                }
            }
        }
    }
    val heroCollapsed by remember { computedStateOf { scrollProgressState.value == 1f } }
    val showTitle by remember { computedStateOf { scrollProgressState.value >= 0.45f } }
    val titleAlpha = animateFloatAsState(
        targetValue = if (showTitle) 1f else 0f,
        animationSpec = tween(durationMillis = 200),
    )

    val barBackdrop = rememberBlurBackdrop()
    val barBlurActive = barBackdrop != null && heroCollapsed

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
            BlurredBar(backdrop = barBackdrop, blurActive = barBlurActive) {
                AdaptiveTopAppBar(
                    title = stringResource(R.string.about_title),
                    expandable = false,
                    scrollBehavior = scrollBehavior,
                    titleAlpha = { titleAlpha.value },
                    navigationIcon = { BackNavigationIcon(onClick = onBack) },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (barBackdrop != null) Modifier.layerBackdrop(barBackdrop) else Modifier),
        ) {
            val density = LocalDensity.current
            val logoBackdrop = rememberLayerBackdrop()
            val isDark = LocalAppDarkMode.current
            val blurEnabled = LocalBlurEnabled.current && isRuntimeShaderSupported()
            val effectBackground = blurEnabled

            val logoBlend = remember(isDark) {
                if (isDark) {
                    listOf(
                        BlendColorEntry(Color(0xe6a1a1a1.toInt()), BlurBlendMode.ColorDodge),
                        BlendColorEntry(Color(0x4de6e6e6), BlurBlendMode.LinearLight),
                        BlendColorEntry(Color(0xff1af500.toInt()), BlurBlendMode.Lab),
                    )
                } else {
                    listOf(
                        BlendColorEntry(Color(0xcc4a4a4a.toInt()), BlurBlendMode.ColorBurn),
                        BlendColorEntry(Color(0xff4f4f4f.toInt()), BlurBlendMode.LinearLight),
                        BlendColorEntry(Color(0xff1af200.toInt()), BlurBlendMode.Lab),
                    )
                }
            }

            var logoHeightDp by remember { mutableStateOf(300.dp) }

            val versionProgress = { ((scrollProgressState.value - 0.05f) / 0.15f).coerceIn(0f, 1f) }
            val nameProgress = { ((scrollProgressState.value - 0.20f) / 0.15f).coerceIn(0f, 1f) }
            val iconProgress = { ((scrollProgressState.value - 0.35f) / 0.15f).coerceIn(0f, 1f) }

            val scrollTopPadding = innerPadding.calculateTopPadding()
            val logoTopPadding = scrollTopPadding + 40.dp

            BgEffectBackground(
                dynamicBackground = effectBackground,
                modifier = Modifier.fillMaxSize(),
                bgModifier = Modifier.layerBackdrop(logoBackdrop),
                isFullSize = true,
                effectBackground = effectBackground,
                alpha = { 1f - scrollProgressState.value },
            ) {
                // Hero overlay pinned behind the list so its fade stays smooth while list scrolls over it.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalCutoutPadding()
                        .padding(top = logoTopPadding + 52.dp)
                        .onSizeChanged { size ->
                            with(density) { logoHeightDp = size.height.toDp() }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(140.dp)
                            .clipToBounds()
                            .graphicsLayer {
                                compositingStrategy = CompositingStrategy.Offscreen
                                val p = iconProgress()
                                alpha = 1 - p
                                scaleX = 1 - (p * 0.05f)
                                scaleY = 1 - (p * 0.05f)
                            },
                    ) {
                        Image(
                            modifier = Modifier
                                .requiredSize(208.dp)
                                .then(
                                    if (blurEnabled) {
                                        Modifier.textureBlur(
                                            backdrop = logoBackdrop,
                                            shape = RoundedCornerShape(0.dp),
                                            blurRadius = 150f,
                                            colors = BlurColors(blendColors = logoBlend),
                                            contentBlendMode = BlendMode.DstIn,
                                            enabled = true,
                                        )
                                    } else {
                                        Modifier
                                    },
                                ),
                            painter = painterResource(R.drawable.ic_launcher_foreground),
                            colorFilter = ColorFilter.tint(colors.onBackground),
                            contentDescription = null,
                        )
                    }
                    Text(
                        modifier = Modifier
                            .padding(top = 12.dp, bottom = 5.dp)
                            .graphicsLayer {
                                compositingStrategy = CompositingStrategy.Offscreen
                                val p = nameProgress()
                                alpha = 1 - p
                                scaleX = 1 - (p * 0.05f)
                                scaleY = 1 - (p * 0.05f)
                            }
                            .then(
                                if (blurEnabled) {
                                    Modifier.textureBlur(
                                        backdrop = logoBackdrop,
                                        shape = RoundedCornerShape(16.dp),
                                        blurRadius = 150f,
                                        colors = BlurColors(blendColors = logoBlend),
                                        contentBlendMode = BlendMode.DstIn,
                                        enabled = true,
                                    )
                                } else {
                                    Modifier
                                },
                            ),
                        text = stringResource(R.string.about_title),
                        color = colors.onBackground,
                        fontWeight = FontWeight.Bold,
                        fontSize = 35.sp,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                val p = versionProgress()
                                alpha = 1 - p
                                scaleX = 1 - (p * 0.05f)
                                scaleY = 1 - (p * 0.05f)
                            },
                        color = colors.onSurfaceVariantSummary,
                        text = versionText,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                    )
                }

                LazyColumn(
                    state = lazyListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalCutoutPadding()
                        .scrollEndHaptic()
                        .overScrollVertical(scrollBehavior)
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                    overscrollEffect = null,
                    contentPadding = PaddingValues(
                        top = scrollTopPadding,
                        bottom = bottomPadding + 24.dp,
                    ),
                ) {
                    item(key = "logoSpacer") {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(
                                    logoHeightDp + 52.dp + logoTopPadding - scrollTopPadding + 126.dp,
                                ),
                            contentAlignment = Alignment.TopCenter,
                            content = { },
                        )
                    }

                    item(key = "open_source_section") {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            SmallTitle(text = stringResource(R.string.about_oss_section_title))
                            GlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                                    .padding(bottom = 12.dp),
                                insideMargin = PaddingValues(0.dp),
                            ) {
                                val ossProjects = remember {
                                    listOf(
                                        "Obtain-Next" to "https://github.com/BrigitteLind/Obtain-Next",
                                        "ObtainX" to "https://github.com/bikram-agarwal/ObtainX",
                                        "miuix" to "https://github.com/compose-miuix-ui/miuix",
                                        "Jetpack Compose" to "https://github.com/androidx/androidx",
                                        "Kotlin" to "https://github.com/JetBrains/kotlin",
                                        "OkHttp" to "https://github.com/square/okhttp",
                                        "kotlinx.coroutines" to "https://github.com/Kotlin/kotlinx.coroutines",
                                        "Shizuku" to "https://github.com/RikkaApps/Shizuku-API",
                                    )
                                }
                                ossProjects.forEach { (name, url) ->
                                    ArrowPreference(
                                        title = name,
                                        summary = url.removePrefix("https://"),
                                        onClick = { vm.openUrl(url) },
                                    )
                                }
                                ArrowPreference(
                                    title = stringResource(R.string.about_licenses_title),
                                    summary = stringResource(R.string.about_licenses_summary),
                                    onClick = { showLicenses = true },
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                }
            }
        }
    }

    GlassDialog(
        show = showLicenses,
        backdrop = LocalPageBackdrop.current,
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
