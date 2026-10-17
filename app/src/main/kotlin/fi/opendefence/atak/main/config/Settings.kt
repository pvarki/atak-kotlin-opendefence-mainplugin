package fi.opendefence.atak.main.config

import android.content.Context
import android.content.SharedPreferences
import com.atakmap.android.maps.MapView
import com.atakmap.android.navigation.views.loadout.LoadoutManager
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.config.LastParse
import fi.opendefence.atak.main.core.config.PrefFile
import fi.opendefence.atak.main.core.config.Skipped
import fi.opendefence.atak.main.core.inbox.InboxPrefs
import fi.opendefence.atak.main.core.item.isMarkName
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.Template
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.palette.PaletteEntry
import fi.opendefence.atak.main.core.palette.Recent
import fi.opendefence.atak.main.core.palette.formatRecents
import fi.opendefence.atak.main.core.palette.parseRecents
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Equipment
import fi.opendefence.atak.main.core.symbol.Graphic
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Status
import fi.opendefence.atak.main.core.symbol.UnitType
import fi.opendefence.atak.main.core.relevance.staleHours as parseStaleHours

/**
 * ODMain's settings in ATAK's own preferences: admin config that a Deploy App data package puts there (spike S0-4),
 * and a few things this device remembers. Every value is parsed as untrusted input, because a data package can set any
 * key, and parsed again only when it changes. Popups read them when they open, so a change shows the next time.
 */
internal class Settings(
    private val log: PluginLog,
) {
    private val prefs: SharedPreferences =
        MapView.getMapView().context.let { it.getSharedPreferences("${it.packageName}_preferences", Context.MODE_PRIVATE) }
    private val orbats = LastParse { text: String? -> Orbat.parse(text, Orbat.FINNISH_RIFLE_COMPANY) }
    private val palettes = HashMap<Identity, LastParse<Palette>>()

    /** The admin's favourites for an identity, or the built-in ones. */
    fun favourites(identity: Identity): Palette =
        when (identity) {
            Identity.HOSTILE -> palette("palette_enemy", identity, Palette.DEFAULT_ENEMY)
            Identity.UNKNOWN -> palette("palette_unknown", identity, Palette.DEFAULT_UNKNOWN)
            Identity.FRIEND -> palette("palette_friendly", identity, Palette.DEFAULT_FRIENDLY)
            Identity.NEUTRAL -> palette("palette_neutral", identity, Palette.DEFAULT_NEUTRAL)
        }

    /** The admin's ORBAT, or the Finnish rifle company when there is none. */
    fun orbat(): Orbat {
        val text = string(PrefFile.ORBAT)
        return orbats.of(text) { if (it.skipped > 0) skipped("orbat", Skipped.orbat(text)) }
    }

    fun myUnitId(): String? = string(MY_UNIT)

    /** My unit, picked on this device: personal, never an admin key. */
    fun setMyUnitId(id: String) = prefs.edit().putString(MY_UNIT, id).apply()

    /** The types this device placed most recently for an identity, newest first, at most [RECENTS], in palette form. */
    fun recents(identity: Identity): List<PaletteEntry> = recentMarks(identity).map { it.entry }

    /** [recents], each with the ORBAT unit it was, if it was one. */
    fun recentMarks(identity: Identity): List<Recent> = parseRecents(string(recentKey(identity)), identity).take(RECENTS)

    /** Records a placed mark, size and all: its type goes first among the recents, its equipment is kept with it. */
    fun recordUse(
        recent: Recent,
        equipment: Equipment?,
        ownType: String?,
    ) {
        val entry = recent.entry
        val used = recent.copy(entry = entry.copy(symbol = entry.symbol.copy(status = Status.PRESENT), label = entry.label.take(LABEL_MAX)))
        val identity = entry.symbol.identity
        val after = (listOf(used) + recentMarks(identity).filter { it.entry.symbol.type != entry.symbol.type }).take(RECENTS)
        prefs
            .edit()
            .putString(recentKey(identity), formatRecents(after))
            .putString(equipmentKey(identity), equipment?.name)
            .putString(ownTypeKey(identity), ownType)
            .apply()
    }

    /** The positions this device placed most recently, newest first, at most [RECENTS]. */
    fun recentGraphics(): List<Graphic> =
        string(POSITIONS)
            .orEmpty()
            .split(',')
            .mapNotNull { name -> Graphic.entries.firstOrNull { it.name == name } }
            .take(RECENTS)

    fun recordGraphic(graphic: Graphic) {
        val after = (listOf(graphic) + recentGraphics().filter { it != graphic }).take(RECENTS)
        prefs.edit().putString(POSITIONS, after.joinToString(",") { it.name }).apply()
    }

    /** The equipment type written in for the mark placed last for an identity, if it had one. */
    fun lastOwnType(identity: Identity): String? = string(ownTypeKey(identity))?.takeIf(::isMarkName)

    /** The equipment of the mark placed last for an identity, if it had one. */
    fun lastEquipment(identity: Identity): Equipment? {
        val name = string(equipmentKey(identity)) ?: return null
        return Equipment.entries.firstOrNull { it.name == name }
    }

    /** Hours until someone else's observation is stale: the admin's setting, a day by default. */
    fun staleHours(): Int = parseStaleHours(string(STALE_HOURS_KEY))

    /** Whether ODMain has put its tool on the toolbar once; after that, the toolbar is the user's. */
    fun pinned(): Boolean = read(false) { prefs.getBoolean(PINNED, false) }

    fun setPinned() = prefs.edit().putBoolean(PINNED, true).apply()

    /** The unit the ORBAT builder showed last, by id: Units opens there again, after a restart too. */
    fun builderLevel(): String? = string(BUILDER_LEVEL)

    fun setBuilderLevel(id: String?) = prefs.edit().putString(BUILDER_LEVEL, id).apply()

    /** The unit type and size Start over's More… made last: the sheet offers it again, first. */
    fun lastStart(): Pair<UnitType, Echelon>? = Template.lastStart(string(LAST_START))

    fun setLastStart(
        type: UnitType,
        echelon: Echelon,
    ) = prefs.edit().putString(LAST_START, Template.startText(type, echelon)).apply()

    /** How much white washes the map out, 0 to 100 percent. */
    fun dim(): Int = read(0) { prefs.getInt(DIM, 0) }.coerceIn(0, MAX_DIM)

    fun setDim(percent: Int) = prefs.edit().putInt(DIM, percent.coerceIn(0, MAX_DIM)).apply()

    /** The admin config set on this device, as text: what an admin edits and exports. */
    fun adminConfig(): Map<String, String> = PrefFile.ADMIN_KEYS.mapNotNull { key -> string(key)?.let { key to it } }.toMap()

    /**
     * Sets [values] as this device's admin config, as a data package would; the keys left out are cleared, so the
     * built-in defaults apply. Only admin keys: anything else is ignored.
     */
    fun applyAdminConfig(values: Map<String, String>) {
        val edit = prefs.edit()
        PrefFile.ADMIN_KEYS.forEach { key -> values[key]?.let { edit.putString(key, it) } ?: edit.remove(key) }
        edit.apply()
        log.audit("admin config applied on this device: ${values.keys.sorted().joinToString()}")
    }

    /** Sets the admin's ORBAT on this device, as a data package would. */
    fun setOrbat(orbat: Orbat) = setAdmin(PrefFile.ORBAT, orbat.format())

    /** Sets the admin's favourites for [identity] on this device, as a data package would. */
    fun setFavourites(
        identity: Identity,
        palette: Palette,
    ) = setAdmin(PrefFile.FAVOURITES.getValue(identity), palette.format())

    private fun setAdmin(
        key: String,
        value: String,
    ) {
        prefs.edit().putString(key, value).apply()
        log.audit("admin config changed on this device: $key")
    }

    /** This device's role as ATAK names it, e.g. `Team Member`: what a hand-off offer's roles are matched with. */
    fun atakRole(): String = string(ATAK_ROLE) ?: DEFAULT_ROLE

    /** The hand-off offer used last, by its key. Untrusted like any value here: it only ever matches a live offer. */
    fun lastHandoff(): String? = string(LAST_HANDOFF)

    fun setLastHandoff(key: String) = prefs.edit().putString(LAST_HANDOFF, key).apply()

    /** ENEMY NEAR ME, metres: this device's own choice, never an admin key. */
    fun inboxRadius(): Int = InboxPrefs.radius(string(INBOX_RADIUS))

    fun setInboxRadius(metres: Int) = prefs.edit().putString(INBOX_RADIUS, metres.toString()).apply()

    /** When No buzz ends, epoch milliseconds, or null while it is off: always within 8 h of [now]. */
    fun inboxQuietUntil(now: Long): Long? = InboxPrefs.quietUntil(string(INBOX_QUIET_UNTIL), now)

    /** The No buzz choice used last, hours, to highlight. */
    fun inboxQuietLast(): Int? = InboxPrefs.quietLast(string(INBOX_QUIET_LAST))

    /** No buzz for [hours] from [now]; null turns it off. */
    fun setInboxQuiet(
        hours: Int?,
        now: Long,
    ) {
        val edit = prefs.edit()
        if (hours == null) {
            edit.remove(INBOX_QUIET_UNTIL)
        } else {
            edit.putString(INBOX_QUIET_UNTIL, InboxPrefs.quietFor(hours, now).toString()).putString(INBOX_QUIET_LAST, hours.toString())
        }
        edit.apply()
    }

    /** The marks read on this device, as `:core`'s ReadSet writes them; never sent anywhere. */
    fun inboxRead(): String? = string(INBOX_READ)

    fun setInboxRead(text: String) = prefs.edit().putString(INBOX_READ, text).apply()

    /** The uids this device sent, as `:core`'s SentSet writes them: what makes a mark mine. */
    fun inboxSent(): String? = string(INBOX_SENT)

    fun setInboxSent(text: String) = prefs.edit().putString(INBOX_SENT, text).apply()

    /** Whether ODMain has put the Inbox on the toolbar once; after that, the toolbar is the user's. */
    fun inboxPinned(): Boolean = read(false) { prefs.getBoolean(INBOX_PINNED, false) }

    fun setInboxPinned() = prefs.edit().putBoolean(INBOX_PINNED, true).apply()

    /** ATAK's own saved form of a toolbar loadout, or null. */
    fun loadout(uid: String): Set<String>? = read(null) { prefs.getStringSet(LoadoutManager.LOADOUT_PREFIX + uid, null) }

    private fun recentKey(identity: Identity) = "${LOCAL}recent_${identity.name.lowercase()}"

    private fun equipmentKey(identity: Identity) = "${LOCAL}equipment_${identity.name.lowercase()}"

    private fun ownTypeKey(identity: Identity) = "${LOCAL}own_type_${identity.name.lowercase()}"

    private fun palette(
        key: String,
        identity: Identity,
        fallback: Palette,
    ): Palette {
        val text = string(PREFIX + key)
        val last = palettes.getOrPut(identity) { LastParse { Palette.parse(it, identity, fallback) } }
        return last.of(text) { if (it.skipped > 0) skipped(key, Skipped.palette(text, identity)) }
    }

    private fun string(key: String): String? = read(null) { prefs.getString(key, null) }

    // A value of another class, which a data package can set for any key, reads as unset.
    private inline fun <T> read(
        unset: T,
        get: () -> T,
    ): T =
        try {
            get()
        } catch (_: ClassCastException) {
            unset
        }

    private fun skipped(
        what: String,
        skipped: Skipped,
    ) {
        if (skipped.malformed > 0) log.audit("skipped ${skipped.malformed} malformed admin config lines in $what")
        if (skipped.overCap > 0) log.audit("skipped ${skipped.overCap} admin config lines over the cap in $what")
    }

    private companion object {
        const val PREFIX = "odmain_"

        // What this device remembers for itself.
        const val LOCAL = "${PREFIX}local_"
        const val MY_UNIT = "${PREFIX}my_unit"
        const val PINNED = "${LOCAL}pinned"
        const val POSITIONS = "${LOCAL}recent_positions"
        const val RECENTS = 8 // units and positions share them
        const val LABEL_MAX = 24
        const val DIM = "${LOCAL}dim"
        const val BUILDER_LEVEL = "${LOCAL}builder_level"
        const val LAST_START = "${LOCAL}last_start"
        const val STALE_HOURS_KEY = "odmain_stale_hours"
        const val MAX_DIM = 100
        const val LAST_HANDOFF = "${LOCAL}handoff_last"
        const val INBOX_RADIUS = "${LOCAL}inbox_radius"
        const val INBOX_QUIET_UNTIL = "${LOCAL}inbox_quiet_until"
        const val INBOX_QUIET_LAST = "${LOCAL}inbox_quiet_last"
        const val INBOX_READ = "${LOCAL}inbox_read"
        const val INBOX_SENT = "${LOCAL}inbox_sent"
        const val INBOX_PINNED = "${LOCAL}inbox_pinned"

        // ATAK's own preference, and the role ATAK reads it as when unset.
        const val ATAK_ROLE = "atakRoleType"
        const val DEFAULT_ROLE = "Team Member"
    }
}
