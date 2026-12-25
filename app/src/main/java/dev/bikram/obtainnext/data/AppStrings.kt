package dev.bikram.obtainnext.data

import android.content.Context
import android.content.res.Configuration
import androidx.annotation.StringRes
import java.util.Locale

const val LANGUAGE_SYSTEM = "system"
const val LANGUAGE_ZH_CN = "zh-CN"
const val LANGUAGE_EN = "en"

/** Language tags selectable in Settings. The first entry is the persisted default. */
val AppLanguageTags: List<String> = listOf(LANGUAGE_SYSTEM, LANGUAGE_ZH_CN, LANGUAGE_EN)

/**
 * Tiny localization helper for non-Composable code (ViewModel messages, source errors, root
 * install output). It keeps track of the in-app language override so background messages match
 * the UI language even when the system locale differs.
 */
object AppStrings {

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var language: String = LANGUAGE_SYSTEM

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun setLanguage(tag: String?) {
        language = normalizeLanguage(tag)
    }

    fun normalizeLanguage(tag: String?): String =
        if (tag in AppLanguageTags) tag!! else LANGUAGE_SYSTEM

    fun contextFor(tag: String, base: Context): Context {
        val normalized = normalizeLanguage(tag)
        if (normalized == LANGUAGE_SYSTEM) return base
        val locale = Locale.forLanguageTag(normalized)
        val config = Configuration(base.resources.configuration).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
        return base.createConfigurationContext(config)
    }

    fun get(@StringRes id: Int, vararg args: Any?): String {
        val base = appContext ?: return ""
        val ctx = contextFor(language, base)
        return if (args.isEmpty()) ctx.getString(id) else ctx.getString(id, *args)
    }
}
