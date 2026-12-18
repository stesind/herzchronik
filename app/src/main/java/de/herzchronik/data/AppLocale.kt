package de.herzchronik.data

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

enum class AppLanguage(val tag: String) {
    SYSTEM(""),
    GERMAN("de"),
    ENGLISH("en");

    companion object {
        fun fromTag(tag: String?): AppLanguage = when {
            tag.isNullOrBlank() -> SYSTEM
            tag.lowercase().startsWith("de") -> GERMAN
            tag.lowercase().startsWith("en") -> ENGLISH
            else -> SYSTEM
        }
    }
}

/**
 * Verwaltet die App-Sprache (System, Deutsch, Englisch):
 * - Ab Android 13 (API 33+) über den offiziellen [LocaleManager] (auch sichtbar in den Android-App-Einstellungen).
 * - Auf Android 9–12 über SharedPreferences + Konfigurations-Wrapper.
 */
object AppLocale {

    private const val PREF_KEY = "app_language"

    fun current(context: Context): AppLanguage {
        if (Build.VERSION.SDK_INT >= 33) {
            val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
            val tag = if (locales != null && !locales.isEmpty) locales[0].language else ""
            return AppLanguage.fromTag(tag)
        }
        val tag = context.getSharedPreferences("herzchronik", Context.MODE_PRIVATE).getString(PREF_KEY, "")
        return AppLanguage.fromTag(tag)
    }

    fun set(context: Context, language: AppLanguage, activity: Activity? = null) {
        context.getSharedPreferences("herzchronik", Context.MODE_PRIVATE)
            .edit().putString(PREF_KEY, language.tag).apply()
        if (Build.VERSION.SDK_INT >= 33) {
            val list = if (language == AppLanguage.SYSTEM) LocaleList.getEmptyLocaleList()
            else LocaleList.forLanguageTags(language.tag)
            context.getSystemService(LocaleManager::class.java)?.applicationLocales = list
        } else {
            activity?.recreate()
        }
    }

    /** Liefert auf Android < 13 einen Context mit der gewählten App-Sprache; ab API 33 unverändert. */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val lang = current(base)
        if (lang == AppLanguage.SYSTEM) return base
        val locale = Locale.forLanguageTag(lang.tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }

    fun activeLocale(context: Context): Locale =
        context.resources.configuration.locales[0] ?: Locale.getDefault()
}
