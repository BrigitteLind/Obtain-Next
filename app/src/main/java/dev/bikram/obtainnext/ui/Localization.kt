package dev.bikram.obtainnext.ui

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import dev.bikram.obtainnext.R
import dev.bikram.obtainnext.data.AppLanguageTags
import dev.bikram.obtainnext.data.AppStrings
import dev.bikram.obtainnext.data.LANGUAGE_SYSTEM
import dev.bikram.obtainnext.data.SourceType
import java.util.Locale

/**
 * Applies the in-app language override to everything below it (including `stringResource`).
 * Only [LocalResources] / [LocalConfiguration] are swapped so the activity context (and with it
 * the activity result registry, window, etc.) stays intact. When the setting is "system" the
 * platform resources are used unchanged.
 */
@Composable
fun LocalizedApp(language: String, content: @Composable () -> Unit) {
    val baseContext = LocalContext.current
    val baseConfig = LocalConfiguration.current
    val override = remember(language, baseConfig, baseContext) {
        if (language == LANGUAGE_SYSTEM) {
            null
        } else {
            val locale = Locale.forLanguageTag(language)
            val config = Configuration(baseConfig).apply {
                setLocale(locale)
                setLayoutDirection(locale)
            }
            baseContext.createConfigurationContext(config).resources
        }
    }
    // Always wrap in CompositionLocalProvider so toggling the language keeps the same
    // composition structure and in-app navigation state survives the switch.
    CompositionLocalProvider(
        LocalResources provides (override ?: LocalResources.current),
        LocalConfiguration provides (override?.configuration ?: baseConfig),
        content = content,
    )
}

@Composable
fun appLanguageLabels(): List<String> = listOf(
    stringResource(R.string.lang_system),
    stringResource(R.string.lang_zh),
    stringResource(R.string.lang_en),
)

fun languageIndex(tag: String): Int =
    AppLanguageTags.indexOf(AppStrings.normalizeLanguage(tag)).coerceAtLeast(0)

@Composable
fun SourceType.localizedLabel(): String = stringResource(
    when (this) {
        SourceType.GITHUB -> R.string.source_github
        SourceType.FDROID -> R.string.source_fdroid
        SourceType.GITLAB -> R.string.source_gitlab
        SourceType.CODEBERG -> R.string.source_codeberg
        SourceType.DIRECT_APK -> R.string.source_direct
        SourceType.HTML -> R.string.source_html
    },
)

@Composable
fun SourceType.localizedShort(): String = when (this) {
    SourceType.DIRECT_APK -> stringResource(R.string.short_direct)
    SourceType.HTML -> "HTML"
    else -> short
}

/** Localized source name for the Add screen preview (returns null for blank input). */
@Composable
fun localizedSourceDescription(rawUrl: String): String? {
    if (rawUrl.isBlank()) return null
    return dev.bikram.obtainnext.data.SourceResolver.detectSource(rawUrl).localizedLabel()
}
