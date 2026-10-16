package fi.opendefence.atak.main.config

import android.content.Context
import android.content.SharedPreferences
import com.atakmap.android.maps.MapView
import com.atakmap.android.navigation.views.loadout.LoadoutManager
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.item.isMarkName
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.palette.PaletteEntry
import fi.opendefence.atak.main.core.symbol.Equipment
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Position
import fi.opendefence.atak.main.core.symbol.Status

/**
 * ODMain's settings in ATAK's own preferences: admin config that a Deploy App data package puts there (spike S0-4),
 * and a few things this device remembers. Every value is parsed as untrusted input, because a data package can set any
 * key. Popups read them when they open, so a change shows the next time.
 */
internal class Settings(
    private val log: PluginLog,
) {
    private val prefs: SharedPreferences =
        MapView.getMapView().context.let { it.getSharedPreferences("${it.packageName}_preferences", Context.MODE_PRIVATE) }

    /** The admin's favourites for an identity, or the built-in ones. */
    fun favourites(identity: Identity): Palette =
        when (identity) {
            Identity.HOSTILE -> palette("palette_enemy", identity, Palette.DEFAULT_ENEMY)
            Identity.UNKNOWN -> palette("palette_unknown", identity, Palette.DEFAULT_UNKNOWN)
            Identity.FRIEND -> palette("palette_friendly", identity, Palette.DEFAULT_FRIENDLY)
            Identity.NEUTRAL -> palette("palette_neutral", identity, Palette.DEFAULT_NEUTRAL)
        }

    /** The admin's ORBAT, or a US rifle company when there is none. */
    fun orbat(): Orbat = Orbat.parse(prefs.getString("${PREFIX}orbat", null), Orbat.US_RIFLE_COMPANY).also { skipped("orbat", it.skipped) }

    fun myUnitId(): String? = prefs.getString(MY_UNIT, null)

    /** The affiliation the Enemy tool showed last: neutral, unknown or hostile. */
    fun lastAffiliation(): Identity =
        when (prefs.getString(AFFILIATION, null)) {
            "u" -> Identity.UNKNOWN
            "n" -> Identity.NEUTRAL
            else -> Identity.HOSTILE
        }

    fun setLastAffiliation(identity: Identity) = prefs.edit().putString(AFFILIATION, identity.name.take(1).lowercase()).apply()

    /** The types this device placed most recently for an identity, newest first, at most [RECENTS], in palette form. */
    fun recents(identity: Identity): List<PaletteEntry> =
        Palette.parse(prefs.getString(recentKey(identity), null), identity, Palette(emptyList())).entries.take(RECENTS)

    /** Records a placed mark, size and all: its type goes first among the recents, its equipment is kept with it. */
    fun recordUse(
        entry: PaletteEntry,
        equipment: Equipment?,
        ownType: String?,
    ) {
        val used = entry.copy(symbol = entry.symbol.copy(status = Status.PRESENT), label = entry.label.take(LABEL_MAX))
        val identity = used.symbol.identity
        val after = (listOf(used) + recents(identity).filter { it.symbol.type != used.symbol.type }).take(RECENTS)
        prefs
            .edit()
            .putString(recentKey(identity), after.joinToString("\n") { "${it.symbol.sidc}|${it.label}" })
            .putString(equipmentKey(identity), equipment?.name)
            .putString(ownTypeKey(identity), ownType)
            .apply()
    }

    /** The positions this device placed most recently, newest first, at most [RECENTS]. */
    fun recentPositions(): List<Position> =
        prefs
            .getString(POSITIONS, null)
            .orEmpty()
            .split(',')
            .mapNotNull { name -> Position.entries.firstOrNull { it.name == name } }
            .take(RECENTS)

    fun recordPosition(position: Position) {
        val after = (listOf(position) + recentPositions().filter { it != position }).take(RECENTS)
        prefs.edit().putString(POSITIONS, after.joinToString(",") { it.name }).apply()
    }

    /** The equipment type written in for the mark placed last for an identity, if it had one. */
    fun lastOwnType(identity: Identity): String? = prefs.getString(ownTypeKey(identity), null)?.takeIf(::isMarkName)

    /** The equipment of the mark placed last for an identity, if it had one. */
    fun lastEquipment(identity: Identity): Equipment? {
        val name = prefs.getString(equipmentKey(identity), null) ?: return null
        return Equipment.entries.firstOrNull { it.name == name }
    }

    /** Whether ODMain has put its tool on the toolbar once; after that, the toolbar is the user's. */
    fun pinned(): Boolean = prefs.getBoolean(PINNED, false)

    fun setPinned() = prefs.edit().putBoolean(PINNED, true).apply()

    /** ATAK's own saved form of a toolbar loadout, or null. */
    fun loadout(uid: String): Set<String>? = prefs.getStringSet(LoadoutManager.LOADOUT_PREFIX + uid, null)

    private fun recentKey(identity: Identity) = "${LOCAL}recent_${identity.name.lowercase()}"

    private fun equipmentKey(identity: Identity) = "${LOCAL}equipment_${identity.name.lowercase()}"

    private fun ownTypeKey(identity: Identity) = "${LOCAL}own_type_${identity.name.lowercase()}"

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

        // What this device remembers for itself.
        const val LOCAL = "${PREFIX}local_"
        const val MY_UNIT = "${PREFIX}my_unit"
        const val AFFILIATION = "${LOCAL}affiliation"
        const val PINNED = "${LOCAL}pinned"
        const val POSITIONS = "${LOCAL}recent_positions"
        const val RECENTS = 8 // units and positions share them
        const val LABEL_MAX = 24
    }
}
