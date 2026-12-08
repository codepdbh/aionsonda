package org.aionlink.open

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList

internal object AppLanguage {
    private fun prefs(context: Context) = context.getSharedPreferences("aionlink-ui", Context.MODE_PRIVATE)

    fun selected(context: Context): Boolean = prefs(context).getBoolean("language_selected", false) ||
        (Build.VERSION.SDK_INT >= 33 && context.getSystemService(LocaleManager::class.java)
            .applicationLocales[0]?.language in setOf("en", "es"))

    fun legacyContext(context: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return context
        val tag = prefs(context).getString("legacy_language", null) ?: return context
        val config = Configuration(context.resources.configuration)
        config.setLocales(LocaleList.forLanguageTags(tag))
        return context.createConfigurationContext(config)
    }

    fun select(activity: MainActivity, tag: String) {
        require(tag == "en" || tag == "es")
        prefs(activity).edit().putBoolean("language_selected", true).putString("legacy_language", tag).apply()
        if (Build.VERSION.SDK_INT >= 33) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
        } else if (activity.resources.configuration.locales[0].language != tag) {
            activity.recreate()
        }
    }
}
