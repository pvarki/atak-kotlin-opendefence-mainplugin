package fi.opendefence.atak.main.config

import android.content.Context
import android.os.Bundle
import com.atakmap.android.preference.PluginPreferenceFragment
import com.atakmap.android.util.PdfHelper
import com.atakmap.coremap.filesystem.FileSystemUtils
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.inbox.InboxPrefs
import fi.opendefence.atak.main.core.inbox.TimelineHistory
import fi.opendefence.atak.main.marker.MapDimmer
import java.lang.ref.WeakReference
import java.util.Locale

/** What the page changes, and who must hear of it, from the running plugin. */
internal class PreferenceHooks(
    val context: Context,
    val settings: Settings,
    val dimmer: MapDimmer,
    /** Enemy near me changed: the Inbox measures again. */
    val radiusChanged: () -> Unit,
)

/**
 * ODMain's page in ATAK's Settings > Tool Preferences: this phone's own settings, the same ones ODMain's menu sets (My
 * unit, the map's wash-out, Enemy near me and Timeline history), and the user manual. No field persists itself: each
 * change goes through [Settings], so the page and the menu always agree, and each row shows what is in use when the page
 * opens. Android recreates a fragment through its no-argument constructor, so the running plugin is held weakly
 * ([remember]); with ODMain stopped the rows are off.
 */
class OdmainPreferences : PluginPreferenceFragment(context(), R.xml.odmain_preferences) {
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION") // ATAK's Tool Preferences host android.preference fragments
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val hooks = hooks.get()
        if (hooks == null) {
            for (key in listOf(UNIT, DIM, NEAR, HISTORY)) findPreference(key)?.isEnabled = false
        } else {
            bindUnit(hooks)
            bindDim(hooks)
            bindNear(hooks)
            bindHistory(hooks)
        }
        bindManual()
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION") // android.preference, as onCreate
    private fun list(
        key: String,
        entries: List<Pair<String, String>>,
        current: String?,
        changed: (String) -> Unit,
    ) {
        val row = findPreference(key) as? android.preference.ListPreference ?: return
        row.entries = entries.map { it.second }.toTypedArray()
        row.entryValues = entries.map { it.first }.toTypedArray()
        row.value = current
        row.summary = entries.firstOrNull { it.first == current }?.second ?: context().getString(R.string.pick_your_unit)
        row.onPreferenceChangeListener =
            object : android.preference.Preference.OnPreferenceChangeListener {
                override fun onPreferenceChange(
                    preference: android.preference.Preference,
                    newValue: Any?,
                ): Boolean {
                    val value = (newValue as? String)?.takeIf { v -> entries.any { it.first == v } } ?: return false
                    changed(value)
                    preference.summary = entries.first { it.first == value }.second
                    return true
                }
            }
    }

    private fun bindUnit(hooks: PreferenceHooks) {
        val orbat = hooks.settings.orbat()
        val units = orbat.units.map { it.id to orbat.label(it) }
        list(UNIT, units, hooks.settings.myUnitId()) { hooks.settings.setMyUnitId(it) }
    }

    private fun bindDim(hooks: PreferenceHooks) {
        val c = context()
        val levels = DIM_LEVELS.map { "$it" to if (it == 0) c.getString(R.string.off) else "$it %" }
        list(DIM, levels, "${hooks.settings.dim()}") {
            val percent = it.toInt()
            hooks.settings.setDim(percent)
            hooks.dimmer.set(percent)
        }
    }

    private fun bindNear(hooks: PreferenceHooks) {
        val locale = Locale.forLanguageTag(context().getString(R.string.handoff_language))
        val radius = hooks.settings.inboxRadius()
        // A value of the phone's own, set in ODMain's menu, stays a choice here.
        val radii = (InboxPrefs.RADII + radius).distinct().sorted()
        list(NEAR, radii.map { "$it" to InboxPrefs.told(it, locale) }, "$radius") {
            hooks.settings.setInboxRadius(it.toInt())
            hooks.radiusChanged()
        }
    }

    private fun bindHistory(hooks: PreferenceHooks) {
        val c = context()
        val words =
            mapOf(
                TimelineHistory.DAY to R.string.history_24h,
                TimelineHistory.THREE_DAYS to R.string.history_3d,
                TimelineHistory.WEEK to R.string.history_7d,
            )
        val choices = TimelineHistory.entries.map { it.text to c.getString(words.getValue(it)) }
        list(HISTORY, choices, hooks.settings.timelineHistory().text) { text ->
            TimelineHistory.entries.firstOrNull { it.text == text }?.let(hooks.settings::setTimelineHistory)
        }
    }

    /**
     * The user manual row: ATAK's PdfHelper copies the PDF from the plugin's assets under ATAK's tools folder and opens
     * it in the device's PDF viewer. Only TPP builds carry the PDF, so elsewhere the row says it is not in this build.
     */
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION") // as onCreate
    private fun bindManual() {
        val row = findPreference(MANUAL) ?: return
        val c = context()
        if (c.assets.list("")?.contains(MANUAL_ASSET) != true) {
            row.summary = c.getString(R.string.prefs_manual_missing)
            row.isEnabled = false
            return
        }
        row.onPreferenceClickListener =
            object : android.preference.Preference.OnPreferenceClickListener {
                override fun onPreferenceClick(row: android.preference.Preference): Boolean {
                    val host = activity ?: return true
                    PdfHelper.extractAndShow(c, host, MANUAL_ASSET, FileSystemUtils.getItem(MANUAL_FILE).path, true)
                    return true
                }
            }
    }

    companion object {
        /** The page's key in ATAK's Tool Preferences. */
        const val KEY = "odmain_preferences"

        private const val UNIT = "odmain_pref_unit"
        private const val DIM = "odmain_pref_dim"
        private const val NEAR = "odmain_pref_near"
        private const val HISTORY = "odmain_pref_history"
        private const val MANUAL = "odmain_pref_manual"
        private const val MANUAL_ASSET = "usermanual.pdf"
        private const val MANUAL_FILE = "tools/odmain/usermanual.pdf"
        private val DIM_LEVELS = listOf(0, 25, 50, 75)

        private var plugin = WeakReference<Context>(null)
        private var hooks = WeakReference<PreferenceHooks>(null)

        /** Called as ODMain starts, before the page can open. */
        internal fun remember(hooks: PreferenceHooks) {
            plugin = WeakReference(hooks.context)
            this.hooks = WeakReference(hooks)
        }

        private fun context(): Context = checkNotNull(plugin.get()) { "ODMain is not running" }
    }
}
