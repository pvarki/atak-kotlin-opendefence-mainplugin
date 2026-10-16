package fi.opendefence.atak.main.config

import android.content.Context
import android.content.SharedPreferences
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.palette.PaletteEntry
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Status

/**
 * ODMain's settings in ATAK's own preferences: admin config that a Deploy App data package puts there (spike S0-4),
 * and a few things this device remembers. Every value is parsed as untrusted input, because a data package can set any
 * key. [onChange] runs when any ODMain key changes.
 */
internal class Settings(
    private val log: PluginLog,
    private val onChange: () -> Unit,
) {
    private val prefs: SharedPreferences =
        MapView.getMapView().context.let { it.getSharedPreferences("${it.packageName}_preferences", Context.MODE_PRIVATE) }

    // Held in a field: SharedPreferences keeps its listeners weakly.
    private val listener =
        object : SharedPreferences.OnSharedPreferenceChangeListener {
            override fun onSharedPreferenceChanged(
                sharedPreferences: SharedPreferences,
                key: String?,
            ) {
                if (key == null || (key.startsWith(PREFIX) && !key.startsWith(LOCAL))) onChange()
            }
        }

    fun start() = prefs.registerOnSharedPreferenceChangeListener(listener)

    fun stop() = prefs.unregisterOnSharedPreferenceChangeListener(listener)

    /** The admin's favourites for an identity, or the built-in ones. */
    fun favourites(identity: Identity): Palette =
        when (identity) {
            Identity.HOSTILE -> palette("palette_enemy", identity, Palette.DEFAULT_ENEMY)
            Identity.UNKNOWN -> palette("palette_unknown", identity, Palette.DEFAULT_UNKNOWN)
            Identity.FRIEND -> palette("palette_friendly", identity, Palette.DEFAULT_FRIENDLY)
            Identity.NEUTRAL -> Palette(emptyList())
        }

    fun orbat(): Orbat = Orbat.parse(prefs.getString("${PREFIX}orbat", null)).also { skipped("orbat", it.skipped) }

    fun myUnitId(): String? = prefs.getString(MY_UNIT, null)

    fun setMyUnit(id: String?) = prefs.edit().putString(MY_UNIT, id).apply()

    /** The affiliation the Enemy tool showed last: unknown or hostile. */
    fun lastAffiliation(): Identity = if (prefs.getString(AFFILIATION, null) == "u") Identity.UNKNOWN else Identity.HOSTILE

    fun setLastAffiliation(identity: Identity) = prefs.edit().putString(AFFILIATION, if (identity == Identity.UNKNOWN) "u" else "h").apply()

    /** The types this device placed most recently for an identity, newest first, at most [RECENTS], in palette form. */
    fun recents(identity: Identity): List<PaletteEntry> =
        Palette.parse(prefs.getString(recentKey(identity), null), identity, Palette(emptyList())).entries.take(RECENTS)

    fun recordUse(entry: PaletteEntry) {
        val used = entry.copy(symbol = entry.symbol.copy(status = Status.PRESENT), label = entry.label.take(LABEL_MAX))
        val after = (listOf(used) + recents(used.symbol.identity).filter { it.symbol != used.symbol }).take(RECENTS)
        prefs.edit().putString(recentKey(used.symbol.identity), after.joinToString("\n") { "${it.symbol.sidc}|${it.label}" }).apply()
    }

    private fun recentKey(identity: Identity) = "${LOCAL}recent_${identity.name.lowercase()}"

    private fun palette(
        key: String,
        identity: Identity,
        fallback: Palette,
    ): Palette = Palette.parse(prefs.getString(PREFIX + key, null), identity, fallback).also { skipped(key, it.skipped) }

    private fun skipped(
        what: String,
        count: Int,
    ) {
        if (count > 0) log.audit("skipped $count malformed admin config lines in $what")
    }

    private companion object {
        const val PREFIX = "odmain_"

        // What this device remembers for itself; changes to it need no pane refresh.
        const val LOCAL = "${PREFIX}local_"
        const val MY_UNIT = "${PREFIX}my_unit"
        const val AFFILIATION = "${LOCAL}affiliation"
        const val RECENTS = 4
        const val LABEL_MAX = 24
    }
}
