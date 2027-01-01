package fi.opendefence.atak.main.config

import android.content.Context
import android.content.SharedPreferences
import com.atakmap.android.maps.MapView
import com.atakmap.android.navigation.views.loadout.LoadoutManager
import fi.opendefence.atak.main.core.bar.BarLayout
import fi.opendefence.atak.main.core.config.Setup
import fi.opendefence.atak.main.core.inbox.AlertPrefs
import fi.opendefence.atak.main.core.inbox.InboxOrder
import fi.opendefence.atak.main.core.inbox.InboxPrefs
import fi.opendefence.atak.main.core.inbox.TimelineHistory
import fi.opendefence.atak.main.core.item.isMarkName
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.Template
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.palette.PaletteEntry
import fi.opendefence.atak.main.core.palette.Recent
import fi.opendefence.atak.main.core.palette.formatRecents
import fi.opendefence.atak.main.core.palette.parseRecents
import fi.opendefence.atak.main.core.palette.withUse
import fi.opendefence.atak.main.core.send.HeldText
import fi.opendefence.atak.main.core.send.MyMarksText
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Equipment
import fi.opendefence.atak.main.core.symbol.Graphic
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.UnitType
import java.io.IOException

/**
 * ODMain's settings: the setup an admin published, which comes only from the TAK server ([SetupStore]), and, in ATAK's
 * own preferences, a few things this device remembers. Every preference is read as untrusted input, because a
 * preference import can set any key. Popups read them when they open, so a change shows the next time.
 */
internal class Settings(
    private val setups: SetupStore,
    /** Writes my marks and the sent set off the map's thread. */
    private val files: PrivateWriter,
) {
    private val prefs: SharedPreferences =
        MapView.getMapView().context.let { it.getSharedPreferences("${it.packageName}_preferences", Context.MODE_PRIVATE) }

    /** The published favourites for an identity, or the built-in ones. */
    fun favourites(identity: Identity): Palette = setups.current.favourites(identity)

    /** The published ORBAT, or the Finnish rifle company before one is published. */
    fun orbat(): Orbat = setups.current.orbat

    /** My unit, only in a setup that publishes units ([Setup.myUnitId]). */
    fun myUnitId(): String? = setups.current.myUnitId(storedUnitId())

    /** My unit as stored, whatever setup is in use: for [SetupSync] and [setMyUnitId] only. */
    fun storedUnitId(): String? = string(MY_UNIT)

    /** Told on the map's thread when my unit changes here: the feeds it follows are checked again. */
    var unitChanged: (() -> Unit)? = null

    /** My unit, picked on this device, or none: personal, never an admin key. */
    fun setMyUnitId(id: String?) {
        val changed = id != storedUnitId()
        prefs.edit().putString(MY_UNIT, id).apply()
        if (changed) unitChanged?.invoke()
    }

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
        val identity = recent.entry.symbol.identity
        val after = withUse(recentMarks(identity), recent, RECENTS)
        prefs
            .edit()
            .putString(recentKey(identity), formatRecents(after))
            .putString(equipmentKey(identity), equipment?.name)
            .putString(ownTypeKey(identity), ownType)
            .apply()
    }

    /** The positions this device placed most recently, newest first, at most [RECENTS]. */
    fun recentGraphics(): List<Graphic> = Graphic.parseRecent(string(POSITIONS)).take(RECENTS)

    fun recordGraphic(graphic: Graphic) {
        prefs.edit().putString(POSITIONS, Graphic.formatRecent(Graphic.withUse(recentGraphics(), graphic, RECENTS))).apply()
    }

    /** The equipment type written in for the mark placed last for an identity, if it had one. */
    fun lastOwnType(identity: Identity): String? = string(ownTypeKey(identity))?.takeIf(::isMarkName)

    /** The equipment of the mark placed last for an identity, if it had one. */
    fun lastEquipment(identity: Identity): Equipment? {
        val name = string(equipmentKey(identity)) ?: return null
        return Equipment.entries.firstOrNull { it.name == name }
    }

    /**
     * Hours until someone else's observation is stale: the published setup's, a day before one sets other. Never a
     * preference, which any preference import sets.
     */
    fun staleHours(): Int = setups.current.staleHours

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

    /** The setup this device uses, which the admin's draft follows. */
    fun inUse(): Setup = setups.current

    /** This device's role as ATAK names it, e.g. `Team Member`: what a hand-off offer's roles are matched with. */
    fun atakRole(): String = string(ATAK_ROLE) ?: DEFAULT_ROLE

    /** The hand-off offer used last, by its id. Untrusted like any value here: it only ever matches a live offer. */
    fun lastHandoff(): String? = string(LAST_HANDOFF)

    fun setLastHandoff(id: String) = prefs.edit().putString(LAST_HANDOFF, id).apply()

    /** The fires plugin a request went to last, by its provider. Untrusted like any value here: it only ever matches a live plugin. */
    fun lastFires(): String? = string(LAST_FIRES)

    fun setLastFires(provider: String) = prefs.edit().putString(LAST_FIRES, provider).apply()

    /** ENEMY NEAR ME, metres: this device's own choice, never an admin key. */
    fun inboxRadius(): Int = InboxPrefs.radius(string(INBOX_RADIUS))

    fun setInboxRadius(metres: Int) = prefs.edit().putString(INBOX_RADIUS, metres.toString()).apply()

    /** The order of the Inbox's enemy reports: this device's own choice, nearest threat until it picks newest. */
    fun inboxOrder(): InboxOrder = InboxOrder.parse(string(INBOX_ORDER))

    fun setInboxOrder(order: InboxOrder) = prefs.edit().putString(INBOX_ORDER, order.text).apply()

    /** Whether the Inbox shows Reported by your unit: this phone's own choice, off at first. */
    fun inboxPicture(): Boolean = read(false) { prefs.getBoolean(INBOX_PICTURE, false) }

    fun setInboxPicture(on: Boolean) = prefs.edit().putBoolean(INBOX_PICTURE, on).apply()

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

    /** The Timelines lanes unfolded on this device, as `:core`'s LaneFolds writes them; never sent anywhere. */
    fun timelineOpen(): String? = string(TIMELINE_OPEN)

    fun setTimelineOpen(text: String) = prefs.edit().putString(TIMELINE_OPEN, text).apply()

    /** How far back Timelines reach and read: this device's own choice, never an admin key. */
    fun timelineHistory(): TimelineHistory = TimelineHistory.parse(string(TIMELINE_HISTORY))

    fun setTimelineHistory(history: TimelineHistory) = prefs.edit().putString(TIMELINE_HISTORY, history.text).apply()

    /** The marks read on this device, as `:core`'s ReadSet writes them; never sent anywhere. */
    fun inboxRead(): String? = string(INBOX_READ)

    fun setInboxRead(text: String) = prefs.edit().putString(INBOX_READ, text).apply()

    /**
     * The uids this device sent, as `:core`'s SentSet writes them: what makes a mark mine. In ATAK's private files,
     * where a preference import cannot write, as my marks are. A missing file reads as none.
     */
    fun inboxSent(): String? = privateText(INBOX_SENT, SENT_FILE, SENT_BYTES)

    fun setInboxSent(text: String) = files.write(privateFile(SENT_FILE), text.toByteArray(Charsets.UTF_8))

    /** The uids of new items made here, as `:core`'s MadeSet writes them, in ATAK's private files like the sent set. */
    fun inboxMade(): String? = privateText(null, MADE_FILE, MADE_BYTES)

    fun setInboxMade(text: String) = files.write(privateFile(MADE_FILE), text.toByteArray(Charsets.UTF_8))

    /**
     * My marks and where each went, as `:core`'s MyMarksText writes them; never sent anywhere. In ATAK's private files,
     * where a preference import cannot write: a planted list would aim a Remove at other phones. A missing file reads
     * as none, and a list left in the old preference key is removed unread.
     */
    fun myMarks(): String? = privateText(MY_MARKS, MY_MARKS_FILE, MY_MARKS_BYTES)

    fun setMyMarks(text: String) = files.write(privateFile(MY_MARKS_FILE), text.toByteArray(Charsets.UTF_8))

    /**
     * Received's unread rows from a feed, as `:core`'s UnreadSet writes them, the bound server first; never sent
     * anywhere. In ATAK's private files; a missing file reads as none.
     */
    fun inboxUnread(): String? = privateText(null, UNREAD_FILE, UNREAD_BYTES)

    fun setInboxUnread(text: String) = files.write(privateFile(UNREAD_FILE), text.toByteArray(Charsets.UTF_8))

    /** The sends held for a TAK server, as [HeldText] writes them; null when there is no such file or it cannot be read. */
    fun heldSends(): String? = privateText(null, HELD_FILE, HELD_BYTES)

    fun setHeldSends(text: String) = files.write(privateFile(HELD_FILE), text.toByteArray(Charsets.UTF_8))

    // The text of the private file [name], at most [max] bytes, or null when there is none or it cannot be read. A
    // missing file reads as none, and the preference [key] that pre-1.0.0 test builds kept the text under, if there is
    // one, is removed unread, so a preference import has nowhere to plant a list.
    private fun privateText(
        key: String?,
        name: String,
        max: Int,
    ): String? {
        val file = privateFile(name)
        if (!file.isFile) {
            if (key != null && string(key) != null) prefs.edit().remove(key).apply()
            return null
        }
        return try {
            readCapped(file, max)
        } catch (_: IOException) {
            null
        }
    }

    /** How each alert reaches me, by its local key, as `:core`'s AlertPrefs writes them: this device's own choice. */
    fun alertValues(): Map<String, String?> = AlertPrefs.KEYS.associateWith { string(it) }

    fun setAlertValues(values: Map<String, String>) {
        val edit = prefs.edit()
        values.forEach { (key, value) -> edit.putString(key, value) }
        edit.apply()
    }

    /** The target used last for each identity, as `:core`'s LastUsed writes it; never sent anywhere. */
    fun lastUsed(): String? = string(LAST_USED)

    fun setLastUsed(text: String) = prefs.edit().putString(LAST_USED, text).apply()

    /**
     * Whether Data Sync asks before it removes a mark from a feed: its own preference, only ever read. Its 'never
     * remove' button turns it off for good; a value of another class reads as asking.
     */
    fun dataSyncAsksToRemove(): Boolean = read(true) { prefs.getBoolean(DATA_SYNC_REMOVAL_PROMPT, true) }

    /** Whether the Inbox was on the toolbar once, put by ODMain or the user; after that, the toolbar is the user's. */
    fun inboxPinned(): Boolean = read(false) { prefs.getBoolean(INBOX_ON_TOOLBAR, false) }

    fun setInboxPinned() = prefs.edit().putBoolean(INBOX_ON_TOOLBAR, true).apply()

    /** Whether ATAK draws its self box in the map's bottom-right corner, which the thumb bar keeps clear of: only read. */
    fun selfBoxInCorner(): Boolean = BarLayout.selfBoxInCorner(string(SELF_COORD_DISPLAY))

    /** ATAK's own saved form of a toolbar loadout, or null. */
    fun loadout(uid: String): Set<String>? = read(null) { prefs.getStringSet(LoadoutManager.LOADOUT_PREFIX + uid, null) }

    private fun recentKey(identity: Identity) = "${LOCAL}recent_${identity.name.lowercase()}"

    private fun equipmentKey(identity: Identity) = "${LOCAL}equipment_${identity.name.lowercase()}"

    private fun ownTypeKey(identity: Identity) = "${LOCAL}own_type_${identity.name.lowercase()}"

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

    private companion object {
        const val PREFIX = "odmain_"

        // What this device remembers for itself.
        const val LOCAL = "${PREFIX}local_"
        const val MY_UNIT = "${PREFIX}my_unit"
        const val PINNED = "${LOCAL}pinned"
        const val POSITIONS = "${LOCAL}recent_positions"
        const val RECENTS = 8 // units and positions share them
        const val DIM = "${LOCAL}dim"
        const val BUILDER_LEVEL = "${LOCAL}builder_level"
        const val LAST_START = "${LOCAL}last_start"
        const val MAX_DIM = 100
        const val LAST_HANDOFF = "${LOCAL}handoff_last"
        const val LAST_FIRES = "${LOCAL}fires_last"
        const val INBOX_RADIUS = "${LOCAL}inbox_radius"
        const val INBOX_ORDER = "${LOCAL}inbox_order"
        const val INBOX_PICTURE = "${LOCAL}inbox_picture"
        const val INBOX_QUIET_UNTIL = "${LOCAL}inbox_quiet_until"
        const val INBOX_QUIET_LAST = "${LOCAL}inbox_quiet_last"
        const val INBOX_READ = "${LOCAL}inbox_read"
        const val INBOX_SENT = "${LOCAL}inbox_sent" // legacy: removed unread, the text lives in [SENT_FILE]
        const val SENT_FILE = "inbox_sent.txt"
        const val SENT_BYTES = 64 * 1024 // SentSet reads 16 Ki characters at most
        const val MADE_FILE = "inbox_made.txt"
        const val MADE_BYTES = 64 * 1024 // MadeSet reads 16 Ki characters at most
        const val UNREAD_FILE = "inbox_unread.txt"
        const val UNREAD_BYTES = 64 * 1024 // UnreadSet reads 16 Ki characters at most
        const val INBOX_ON_TOOLBAR = "${LOCAL}inbox_on_toolbar" // set only once the Inbox is on the toolbar
        const val MY_MARKS = "${LOCAL}my_marks" // legacy: removed unread, the text lives in [MY_MARKS_FILE]
        const val MY_MARKS_FILE = "my_marks.txt"
        const val MY_MARKS_BYTES = 4 * MyMarksText.MAX_TEXT // MyMarksText reads its cap in characters
        const val HELD_FILE = "held_sends.txt"
        const val HELD_BYTES = 4 * HeldText.MAX_TEXT // HeldText reads its cap in characters
        const val LAST_USED = "${LOCAL}send_last"
        const val TIMELINE_OPEN = "${LOCAL}timeline_open"
        const val TIMELINE_HISTORY = "${LOCAL}timeline_history"

        // ATAK's own preference, and the role ATAK reads it as when unset.
        const val ATAK_ROLE = "atakRoleType"
        const val DEFAULT_ROLE = "Team Member"

        // ATAK's own: where it shows my position's box, bottom_right by default. ODMain never writes it.
        const val SELF_COORD_DISPLAY = "self_coord_info_display"

        // Data Sync's own, in ATAK's preferences: ODMain never writes it.
        const val DATA_SYNC_REMOVAL_PROMPT = "datasyncDisplayRemovalPrompt"
    }
}
