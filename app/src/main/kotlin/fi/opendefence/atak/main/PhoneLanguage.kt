package fi.opendefence.atak.main

import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.view.LayoutInflater
import java.util.Locale

/**
 * The plugin's context in the phone's language. ATAK keeps its app language at en-US ahead of the phone's, and
 * Android counts default resources as English, so values-fi never shows through ATAK's plugin context. This context
 * overrides only the locale and keeps ATAK's plugin context underneath, so the class loader stays ATAK's. The
 * language is read once, as ODMain starts.
 */
internal class PhoneLanguage private constructor(
    plugin: Context,
    private val localized: Resources,
) : ContextWrapper(plugin) {
    private val theme: Resources.Theme = localized.newTheme().apply { setTo(plugin.theme) }

    override fun getResources(): Resources = localized

    override fun getAssets(): AssetManager = localized.assets

    override fun getTheme(): Resources.Theme = theme

    override fun setTheme(resid: Int) = theme.applyStyle(resid, true)

    override fun getSystemService(name: String): Any? =
        super.getSystemService(name).let { if (it is LayoutInflater) it.cloneInContext(this) else it }

    companion object {
        fun of(plugin: Context): Context {
            val phone = Configuration()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // From Android 13 ATAK's app language overrides Resources.getSystem() too; LocaleManager keeps the phone's.
                phone.setLocales(plugin.getSystemService(LocaleManager::class.java).systemLocales)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                phone.setLocales(Resources.getSystem().configuration.locales)
            } else {
                @Suppress("DEPRECATION") // the only way before Android 7
                phone.setLocale(Resources.getSystem().configuration.locale)
            }
            return PhoneLanguage(plugin, plugin.createConfigurationContext(phone).resources)
        }

        /** The language [context] reads its strings in: the phone's, through [of]. */
        fun locale(context: Context): Locale =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                context.resources.configuration.locales[0]
            } else {
                @Suppress("DEPRECATION") // the only way before Android 7
                context.resources.configuration.locale
            }
    }
}
