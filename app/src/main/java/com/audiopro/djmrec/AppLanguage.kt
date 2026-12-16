package com.audiopro.djmrec

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * Per-app language. Android 13+ keeps the choice in [LocaleManager], which also lists it in the
 * system's app-language settings; Android 12 and older keep it in the "settings" preferences.
 */
object AppLanguage {
    /** Supported tags, each named in its own language. Must match res/xml/locales_config.xml. */
    val options: Map<String, String> = linkedMapOf(
        "en" to "English",
        "nl" to "Nederlands",
        "de" to "Deutsch",
        "fr" to "Français",
        "es" to "Español",
        "it" to "Italiano",
        "pt-BR" to "Português (Brasil)",
        "sv" to "Svenska",
        "pl" to "Polski",
        "ja" to "日本語",
        "ko" to "한국어",
        "zh-CN" to "简体中文",
        "zh-TW" to "繁體中文"
    )
    private const val PREF = "app_language"

    /** Locale for a stored tag; null follows the device ("" or a tag the app no longer ships). */
    fun localeFor(tag: String?): Locale? = tag?.takeIf { it in options }?.let(Locale::forLanguageTag)

    /** The option for [locale]: same language and region first, then same language; "" if none. */
    fun tagFor(locale: Locale?): String {
        if (locale == null) return ""
        val supported = options.keys.associateWith(Locale::forLanguageTag)
        return (supported.entries.firstOrNull { it.value.language == locale.language && it.value.country == locale.country }
            ?: supported.entries.firstOrNull { it.value.language == locale.language })?.key.orEmpty()
    }

    /** The chosen tag; "" while following the device language. */
    fun current(context: Context): String =
        if (Build.VERSION.SDK_INT >= 33) tagFor(context.getSystemService(LocaleManager::class.java).applicationLocales[0])
        else prefs(context).getString(PREF, "").orEmpty()

    /** Switches to [tag] ("" = device language) and shows [activity] in it. */
    fun select(activity: Activity, tag: String) {
        if (Build.VERSION.SDK_INT >= 33) {
            // The system stores the choice and recreates the activity itself.
            activity.getSystemService(LocaleManager::class.java).applicationLocales =
                localeFor(tag)?.let { LocaleList(it) } ?: LocaleList.getEmptyLocaleList()
        } else {
            prefs(activity).edit().putString(PREF, tag).apply()
            applyToProcess(activity.applicationContext)
            activity.recreate()
        }
    }

    /** Android 12 and older: the Activity's own resources in the chosen language. */
    fun wrap(base: Context): Context {
        val locale = legacyLocale(base) ?: return base
        return base.createConfigurationContext(Configuration(base.resources.configuration).apply { setLocale(locale) })
    }

    /**
     * Android 12 and older: puts the Application's resources, which services share (so the
     * notification follows too), in the chosen language. Android resets them to the device
     * language on every configuration change, so the Application calls this again then.
     * shortcut: a notification refreshed between that reset and this call shows the device
     * language once, drop this path when minSdk reaches 33.
     */
    @Suppress("DEPRECATION")
    fun applyToProcess(app: Context) {
        if (Build.VERSION.SDK_INT >= 33) return
        val locales = legacyLocale(app)?.let { LocaleList(it) } ?: Resources.getSystem().configuration.locales
        LocaleList.setDefault(locales)
        val resources = app.resources
        resources.updateConfiguration(Configuration(resources.configuration).apply { setLocales(locales) }, resources.displayMetrics)
    }

    /** English resources, for diagnostics text that must stay English whatever the app language. */
    fun english(context: Context): Context =
        context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(Locale.ENGLISH) })

    private fun legacyLocale(context: Context): Locale? =
        if (Build.VERSION.SDK_INT >= 33) null else localeFor(prefs(context).getString(PREF, null))

    private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
}
