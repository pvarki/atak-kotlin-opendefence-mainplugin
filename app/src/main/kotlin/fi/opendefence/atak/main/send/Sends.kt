package fi.opendefence.atak.main.send

import android.os.SystemClock
import com.atakmap.android.contact.Contact
import com.atakmap.android.contact.Contacts
import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.Timings.Via
import fi.opendefence.atak.main.core.handoff.MapMark
import fi.opendefence.atak.main.core.handoff.handoffIdentity
import fi.opendefence.atak.main.core.relevance.LabelStatus
import fi.opendefence.atak.main.core.send.Feed
import fi.opendefence.atak.main.core.send.FeedTags
import fi.opendefence.atak.main.core.send.LastUsed
import fi.opendefence.atak.main.core.send.MyMark
import fi.opendefence.atak.main.core.send.Roles
import fi.opendefence.atak.main.core.send.SendSheet
import fi.opendefence.atak.main.core.send.SendState
import fi.opendefence.atak.main.core.send.SheetRow
import fi.opendefence.atak.main.core.send.Target
import fi.opendefence.atak.main.core.send.TargetKind
import fi.opendefence.atak.main.core.send.Used
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.marker.MarkerEngine

/**
 * Where my marks, and anyone's item Send to… shows, go, decided at the tap: a feed,
 * through Data Sync's own SEND_TO_MISSION as ATAK's contact list sends it, or an ATAK role, to the phones holding it that
 * are online now. Every target is read again when asked, never cached: Data Sync's writable feeds, the role contacts
 * online, and the admin's usual targets. One target per send. On the map's thread; logs carry counts only, never
 * names, feeds or roles. A send to a feed made while no TAK server is connected is held here and goes once one is: Data
 * Sync drops it otherwise (ATAK-NOTES.md).
 */
internal class Sends(
    private val engine: MarkerEngine,
    private val mine: Mine,
    private val settings: Settings,
    /** What TAK's notices and Data Sync's catch-up say of someone else's item: in a feed, it stays there. */
    private val tags: FeedTags,
    private val log: PluginLog,
) {
    private val last: LastUsed
    private var hiddenSaid = 0
    private var connectedSince: Long? = null // monotonic milliseconds

    init {
        val parsed = LastUsed.parse(settings.lastUsed())
        if (parsed.skipped > 0) log.audit("skipped ${parsed.skipped} malformed lines of the targets used last")
        last = parsed.value
    }

    /** Send to… for [marks], as it stands now: the family plugins' rows come from Handoffs, not from here. */
    fun sheet(marks: List<MyMark>): SendSheet = sheet(marks, lastFor(marks), inAFeed = false)

    /** Send to… for someone else's item [mark], as it stands now: in a feed ([feedOf]), it goes nowhere else. */
    fun sheet(mark: MapMark): SendSheet = sheet(emptyList(), mark.handoffIdentity()?.let { last[it] }, feedOf(mark.uid) != null)

    /** The feed someone else's item [uid] is in, as [FeedTags.feedOf] says; null while it is LOCAL. */
    fun feedOf(uid: String): LabelStatus.InFeed? = tags.feedOf(uid)

    private fun sheet(
        marks: List<MyMark>,
        last: Used?,
        inAFeed: Boolean,
    ): SendSheet {
        val online = roles().mapValues { it.value.size }
        val sheet = SendSheet.of(marks, feeds(), online, myTargets(), adminFeeds(), last, connected(), inAFeed)
        // One AUDIT line when feeds are hidden by their names (NetText), with their count and never the names.
        if (sheet.hidden != hiddenSaid && sheet.hidden > 0) log.audit("hid ${sheet.hidden} feeds by their names")
        hiddenSaid = sheet.hidden
        return sheet
    }

    /** The usual target's row for [mark], for the card's last chip; null without one. */
    fun usual(mark: MyMark): SheetRow? {
        val mine = myTargets()
        val target = mine.firstOrNull() ?: last[mark.identity]?.target ?: return null
        // Only the usual role's phones are counted: the card asks every second.
        val online = if (target.kind == TargetKind.ROLE) mapOf(target.name to phones(target.name).size) else emptyMap()
        return SendSheet.of(listOf(mark), feeds(), online, mine, adminFeeds(), last[mark.identity], connected()).usual
    }

    /**
     * Sends my marks [uids] to [row]'s target, read again now, [via] the favourite or else the row's kind; how many went,
     * 0 when it no longer takes them.
     */
    fun send(
        uids: List<String>,
        row: SheetRow,
        via: Via? = null,
    ): Int {
        val feed = row.feed
        return when {
            row.mute != null -> 0
            feed != null -> toFeed(uids, feed, via ?: Via.FEED)
            row.target.kind == TargetKind.ROLE -> toRole(uids, row.target.name, via ?: Via.ROLE)
            else -> 0
        }
    }

    /**
     * Sends someone else's item [mark], still on this map and in no feed, to [row]'s target, read again now: a feed
     * through Data Sync, quiet, or the item as it is now to the role's phones online now. It never becomes mine: a
     * feed's notice tags it. Offline, a feed send does not go: someone else's item has no state to hold it. 1 when it
     * went, else 0.
     */
    fun send(
        mark: MapMark,
        row: SheetRow,
    ): Int {
        val feed = row.feed
        val role = row.target.name
        val went =
            when {
                row.mute != null || feedOf(mark.uid) != null || engine.find(mark.uid) == null -> false
                feed != null -> (feed in DataSyncFeeds.writable() && live(feed)).also { if (it) DataSyncFeeds.send(feed, listOf(mark.uid)) }
                row.target.kind != TargetKind.ROLE || !Roles.isRole(role) || !connected() -> false
                else -> engine.sendTo(mark.uid, Roles.recipients(phones(role)), listOf(role))
            }
        if (!went) return 0
        feed?.let { tags.sent(mark.uid, it.name) }
        mark.handoffIdentity()?.let { used(it, Used(row.target, feed?.contactUid)) }
        log.info("sent 1 item of someone else's to a ${if (feed != null) "feed" else "role"}")
        return 1
    }

    /**
     * Try again on my marks [uids] not confirmed in the first one's feed: the same feed, the same broadcast, as one; a
     * repeat while they are sending does nothing.
     */
    fun retry(uids: List<String>): Int {
        val failed = uids.mapNotNull { mine[it] }.filter { it.state is SendState.NotConfirmed }
        val feed = failed.firstOrNull()?.feed ?: return 0
        return toFeed(failed.filter { it.feed == feed }.map { it.uid }, feed)
    }

    /**
     * Sends my marks [uids] still on this map to [feed], if Data Sync still lists it as writable: as one quiet
     * SEND_TO_MISSION, a set as one, an ORBAT unit moved here while in [feed] too. Each waits for TAK's notice. With no
     * TAK server connected they are held here and go once one is ([flush]). How many went or wait; the field timings
     * hear them [via]. The feed becomes the usual one for their identity unless [remember] is off: a request for fires
     * is no choice of a feed.
     */
    fun toFeed(
        uids: List<String>,
        feed: Feed,
        via: Via? = null,
        remember: Boolean = true,
    ): Int {
        if (feed !in DataSyncFeeds.writable()) return 0
        val marks = uids.mapNotNull { mine[it] }.filter { engine.find(it.uid) != null && it.canSendTo(feed) }
        val sent = hand(marks, feed)
        val target = Target.of(TargetKind.FEED, feed.name)
        if (remember && target != null) sent.firstOrNull()?.let { used(it.identity, Used(target, feed.contactUid)) }
        if (sent.isNotEmpty()) log.info("sent ${sent.size} marks to a feed")
        via?.let { engine.timings.sent(sent.map(MyMark::uid), it) }
        return sent.size
    }

    /**
     * Edit saved my mark [uid], or Move back put it back, and the map holds it: its feed gets it with the marks placed with
     * it, as one quiet SEND_TO_MISSION, held while offline. A send of [uid] still under way goes again, for it carried the
     * version before. Nothing goes in no feed, or one that no longer takes it.
     */
    fun update(uid: String) {
        val feed = mine[uid]?.feed ?: return
        if (feed !in DataSyncFeeds.writable()) return
        val went = hand(mine.marks.updates(uid).filter { engine.find(it.uid) != null }, feed, edited = uid)
        if (went.isNotEmpty()) log.info("sent ${went.size} marks' change to a feed")
    }

    // Whether [feed] takes a send now: a TAK server is connected, or it is the debug builds' test feed, which goes over
    // the mesh with none.
    private fun live(feed: Feed): Boolean = connected() || feed in TestFeeds.writable()

    // Hands [marks] to Data Sync for [feed] as one quiet SEND_TO_MISSION while it takes a send now, else holds them for
    // [flush]: each sending or held, as MyMarks lets it, [edited] as Edit's own mark. Those the test feed took while a
    // server is connected are in it, unconfirmed. The marks that went or wait.
    private fun hand(
        marks: List<MyMark>,
        feed: Feed,
        edited: String? = null,
    ): List<MyMark> {
        val live = live(feed)
        val now = System.currentTimeMillis()
        val went = marks.filter { mark -> mine.change { it.sending(mark.uid, feed, now, marks.size, live, mark.uid == edited) } }
        if (went.isEmpty()) return went
        if (!live) {
            log.info("held ${went.size} marks until a TAK server is connected")
            return went
        }
        val noNotice = DataSyncFeeds.send(feed, went.map { it.uid })
        if (noNotice && connected()) went.forEach { mark -> mine.change { it.sentWithoutNotice(mark.uid, feed) } }
        return went
    }

    /**
     * Sends the marks held while no TAK server was connected, once one has been for [SETTLE_MS], so Data Sync lists its
     * feeds again first: one send per feed, as Send to… sends. A held mark not on the map stays held until it is; one
     * whose feed Data Sync no longer lists as writable is not confirmed. On the map's thread, each second (CardDock).
     */
    fun flush() {
        val now = SystemClock.elapsedRealtime()
        if (!connected()) {
            connectedSince = null
            return
        }
        val since = connectedSince ?: now.also { connectedSince = it }
        if (now - since < SETTLE_MS) return
        val held = mine.marks.queued()
        if (held.isEmpty()) return
        val writable = DataSyncFeeds.writable()
        for ((feed, marks) in held) {
            if (feed !in writable) {
                marks.forEach { m -> mine.change { it.unheld(m.uid) } }
                continue
            }
            hand(marks.filter { engine.find(it.uid) != null }, feed)
        }
    }

    /**
     * Sends my marks [uids] to the phones holding [role] that are online now, at most [Roles.MAX_RECIPIENTS] per mark
     * with those it went to before: each is recorded before it goes, so a later Undo reaches every one, and the record
     * is taken back when it then does not go, the role not becoming the usual one. Each copy names every role the mark
     * went to. How many went; the field timings hear those that went [via].
     */
    fun toRole(
        uids: List<String>,
        role: String,
        via: Via,
    ): Int {
        if (!Roles.isRole(role) || !connected()) return 0
        val phones = phones(role)
        if (phones.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val sent = mutableListOf<String>()
        for (mark in uids.mapNotNull { mine[it] }.filter { it.canSendToRoles && engine.find(it.uid) != null }) {
            val before = mine[mark.uid]?.roles
            val to = Roles.recipients(phones, before?.uids.orEmpty())
            if (to.isEmpty() || !mine.change { it.sentToRoles(mark.uid, listOf(role), to, now) }) continue
            val roles = mine[mark.uid]?.roles?.roles ?: continue
            if (engine.sendTo(mark.uid, to, roles)) {
                sent += mark.uid
                used(mark.identity, Used(Target(TargetKind.ROLE, role)))
            } else {
                mine.change { it.unsentToRoles(mark.uid, before) } // nothing went: the record is taken back
            }
        }
        if (sent.isNotEmpty()) log.info("sent ${sent.size} marks to a role")
        engine.timings.sent(sent, via)
        return sent.size
    }

    /** Whether a TAK server is connected: role sends reach only phones online now. */
    fun connected(): Boolean = CotMapComponent.getInstance()?.isServerConnected == true

    /** Data Sync's writable feeds now, or null when Data Sync is not loaded. */
    fun feeds(): List<Feed>? {
        val writable = DataSyncFeeds.writable()
        return if (writable.isEmpty() && !DataSyncFeeds.loaded()) null else writable.toList()
    }

    /** The phones online now per role Send to… offers that a known contact holds, by contact uid, this phone left out. */
    fun roles(): Map<String, List<String>> {
        val contacts = Contacts.getInstance() ?: return emptyMap()
        return Roles.ATAK
            .mapNotNull { role ->
                contacts.getAllContactsWithRole(role).takeIf { it.isNotEmpty() }?.let { role to online(it) }
            }.toMap()
    }

    // The phones holding [role] that are online now.
    private fun phones(role: String): List<String> = online(Contacts.getInstance()?.getAllContactsWithRole(role).orEmpty())

    // Of the contact uids [uids], those well formed, not this phone, and current: seen lately.
    private fun online(uids: List<String>): List<String> {
        val contacts = Contacts.getInstance() ?: return emptyList()
        val me = MapView.getDeviceUid()
        return uids.distinct().filter { uid ->
            Roles.isReachable(uid, me, contacts.getContactByUuid(uid)?.updateStatus == Contact.UpdateStatus.CURRENT)
        }
    }

    // The admin's targets for my unit, in order: my unit's, its nearest parent's, or every unit's.
    private fun myTargets(): List<Target> = settings.inUse().sendTo.forUnit(settings.orbat(), settings.myUnitId())

    private fun adminFeeds(): Set<String> =
        settings
            .inUse()
            .sendTo.feeds
            .toSet()

    private fun lastFor(marks: List<MyMark>): Used? = marks.firstOrNull()?.let { last[it.identity] }

    private fun used(
        identity: Identity,
        target: Used,
    ) {
        last.used(identity, target)
        settings.setLastUsed(last.format())
    }

    private companion object {
        const val SETTLE_MS = 15_000L
    }
}
