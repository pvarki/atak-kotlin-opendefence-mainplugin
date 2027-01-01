package fi.opendefence.atak.main.config

import android.app.AlertDialog
import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import com.atakmap.android.preference.PluginPreferenceFragment
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.handoff.SettingOffer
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
    /** The settings the family plugins on this phone offer for the whole operation. */
    val offered: () -> List<SettingOffer>,
    /** Whether the TAK server last said this user is an admin. */
    val isAdmin: () -> Boolean,
    /** Opens ODMain's menu over the map, where an admin sets the operation's settings. */
    val openMenu: () -> Unit,
)

/**
 * ODMain's page in ATAK's Settings > Tool Preferences: this phone's own settings, the same ones ODMain's menu sets (My
 * unit, the map's wash-out, Enemy near me, Timeline history and Reported by your unit), the family plugins' operation
 * settings as published, and the user manual. No field persists itself: each change goes through [Settings], so the
 * page and the menu always agree, and each row shows what is in use when the page opens. Android recreates a
 * fragment through its no-argument constructor, so the running plugin is held weakly ([remember]); with ODMain
 * stopped the rows are off.
 */
class OdmainPreferences : PluginPreferenceFragment(context(), R.xml.odmain_preferences) {
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION") // ATAK's Tool Preferences host android.preference fragments
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val hooks = hooks.get()
        if (hooks == null) {
            for (key in listOf(UNIT, DIM, NEAR, HISTORY, PICTURE)) findPreference(key)?.isEnabled = false
        } else {
            bindUnit(hooks)
            bindDim(hooks)
            bindNear(hooks)
            bindHistory(hooks)
            bindPicture(hooks)
        }
        bindOperation(hooks)
        bindManual()
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION") // android.preference, as onCreate
    private fun list(
        key: String,
        entries: List<Pair<String, String>>,
        current: String?,
        note: String? = null,
        changed: (String) -> Unit,
    ) {
        val row = findPreference(key) as? android.preference.ListPreference ?: return
        row.entries = entries.map { it.second }.toTypedArray()
        row.entryValues = entries.map { it.first }.toTypedArray()
        row.value = current

        // The chosen value, and under it [note] when the row has one.
        fun summary(value: String?) =
            (entries.firstOrNull { it.first == value }?.second ?: context().getString(R.string.pick_your_unit))
                .let { if (note == null) it else "$it\n$note" }
        row.summary = summary(current)
        row.onPreferenceChangeListener =
            object : android.preference.Preference.OnPreferenceChangeListener {
                override fun onPreferenceChange(
                    preference: android.preference.Preference,
                    newValue: Any?,
                ): Boolean {
                    val value = (newValue as? String)?.takeIf { v -> entries.any { it.first == v } } ?: return false
                    changed(value)
                    preference.summary = summary(value)
                    return true
                }
            }
    }

    // No unit first, so a unit once picked can be cleared. While no units are published the row is off and says so:
    // no unit is used then, and one picked before stays stored.
    @Suppress("DEPRECATION") // android.preference, as onCreate
    private fun bindUnit(hooks: PreferenceHooks) {
        val setup = hooks.settings.inUse()
        val orbat = setup.orbat
        if (!setup.unitsPublished) {
            val row = findPreference(UNIT) ?: return
            row.summary = context().getString(R.string.no_units_published)
            row.isEnabled = false
            return
        }
        val units = listOf(NO_UNIT to context().getString(R.string.unit_none)) + orbat.units.map { it.id to orbat.label(it) }
        list(UNIT, units, hooks.settings.myUnitId()) { hooks.settings.setMyUnitId(it.takeIf { id -> id != NO_UNIT }) }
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

    // As ODMain's menu: the usual distances, the phone's own if it has one, and a last row to type another.
    private fun bindNear(hooks: PreferenceHooks) {
        val c = context()
        val locale = Locale.forLanguageTag(c.getString(R.string.handoff_language))
        val radius = hooks.settings.inboxRadius()
        val radii = (InboxPrefs.RADII + radius).distinct().sorted()
        val choices = radii.map { "$it" to InboxPrefs.told(it, locale) } + (OWN to c.getString(R.string.near_own_row))
        list(NEAR, choices, "$radius") {
            if (it == OWN) {
                askNear(hooks, if (radius in InboxPrefs.RADII) "" else InboxPrefs.km(radius, locale))
            } else {
                setNear(hooks, it.toInt())
            }
        }
    }

    @Suppress("DEPRECATION") // android.preference, as onCreate
    private fun askNear(
        hooks: PreferenceHooks,
        initial: String,
    ) {
        val host = activity ?: return
        val c = context()
        val field =
            EditText(host).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText(initial)
                hint = c.getString(R.string.near_own)
            }
        AlertDialog
            .Builder(host)
            .setTitle(c.getString(R.string.menu_near))
            .setView(field)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val metres = InboxPrefs.typed(field.text.toString())
                if (metres == null) Toast.makeText(host, c.getString(R.string.bad_near), Toast.LENGTH_LONG).show()
                if (metres != null) setNear(hooks, metres) else bindNear(hooks)
            }.setNegativeButton(android.R.string.cancel) { _, _ -> bindNear(hooks) }
            .setOnCancelListener { bindNear(hooks) }
            .show()
    }

    private fun setNear(
        hooks: PreferenceHooks,
        metres: Int,
    ) {
        hooks.settings.setInboxRadius(metres)
        hooks.radiusChanged()
        bindNear(hooks)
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

    // Off or On, with its one line under the value: a list row, as the others, which adds nothing to the surface lock.
    private fun bindPicture(hooks: PreferenceHooks) {
        val c = context()
        val choices = listOf("0" to c.getString(R.string.off), "1" to c.getString(R.string.on))
        list(PICTURE, choices, if (hooks.settings.inboxPicture()) "1" else "0", c.getString(R.string.picture_line)) {
            hooks.settings.setInboxPicture(it == "1")
        }
    }

    /**
     * The family plugins' settings for the whole operation, read only: each one's value in the setup in use, or its
     * plugin's default while none is published. An admin sets them in ODMain's menu, which the last row opens over the
     * map. Without ODMain running or a setting offered, the section is left out.
     */
    @Suppress("DEPRECATION") // as onCreate
    private fun bindOperation(hooks: PreferenceHooks?) {
        val section = findPreference(OPERATION) as? android.preference.PreferenceCategory ?: return
        val host = activity ?: return
        val offers = hooks?.offered().orEmpty()
        if (hooks == null || offers.isEmpty()) {
            preferenceScreen.removePreference(section)
            return
        }
        val c = context()
        val plugins = hooks.settings.inUse().plugins
        for (offer in offers) {
            val value = plugins.value(offer.provider, offer.setting)
            val label = offer.options.firstOrNull { it.value == value }?.label ?: value
            section.addPreference(
                android.preference.Preference(host).apply {
                    title = offer.label
                    summary = label ?: c.getString(R.string.prefs_operation_default, offer.options[offer.first].label)
                    isSelectable = false
                    isPersistent = false
                },
            )
        }
        if (!hooks.isAdmin()) return
        section.addPreference(
            android.preference.Preference(host).apply {
                title = c.getString(R.string.prefs_operation_edit)
                summary = c.getString(R.string.prefs_operation_edit_summary)
                isPersistent = false
                onPreferenceClickListener =
                    android.preference.Preference.OnPreferenceClickListener {
                        hooks.openMenu()
                        host.finish()
                        true
                    }
            },
        )
    }

    /**
     * The user manual row ([UserManual]). Only TPP builds carry the PDF, so elsewhere the row says it is not in this
     * build.
     */
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION") // as onCreate
    private fun bindManual() {
        val row = findPreference(MANUAL) ?: return
        val c = context()
        if (!UserManual.inBuild(c)) {
            row.summary = c.getString(R.string.prefs_manual_missing)
            row.isEnabled = false
            return
        }
        row.onPreferenceClickListener =
            object : android.preference.Preference.OnPreferenceClickListener {
                override fun onPreferenceClick(row: android.preference.Preference): Boolean {
                    val host = activity ?: return true
                    UserManual.open(c, host)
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
        private const val PICTURE = "odmain_pref_picture"
        private const val MANUAL = "odmain_pref_manual"
        private const val OPERATION = "odmain_pref_operation"
        private const val NO_UNIT = "" // the No unit row's value
        private const val OWN = "own" // Enemy near me's last row: type a distance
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
