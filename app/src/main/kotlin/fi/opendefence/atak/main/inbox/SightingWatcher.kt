package fi.opendefence.atak.main.inbox

import android.os.SystemClock
import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.maps.MapEvent
import com.atakmap.android.maps.MapEventDispatcher
import com.atakmap.android.maps.MapGroup
import com.atakmap.android.maps.MapItem
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.PointMapItem
import com.atakmap.android.maps.Polyline
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.inbox.Band
import fi.opendefence.atak.main.core.inbox.Change
import fi.opendefence.atak.main.core.inbox.Connection
import fi.opendefence.atak.main.core.inbox.Fix
import fi.opendefence.atak.main.core.inbox.Friendly
import fi.opendefence.atak.main.core.inbox.Ground
import fi.opendefence.atak.main.core.inbox.Inbox
import fi.opendefence.atak.main.core.inbox.Level
import fi.opendefence.atak.main.core.inbox.Origin
import fi.opendefence.atak.main.core.inbox.OwnSends
import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.inbox.ReadSet
import fi.opendefence.atak.main.core.inbox.SentSet
import fi.opendefence.atak.main.core.inbox.Shape
import fi.opendefence.atak.main.core.inbox.Sighting
import fi.opendefence.atak.main.core.inbox.Situation
import fi.opendefence.atak.main.core.inbox.Standing
import fi.opendefence.atak.main.core.item.Observation
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.relevance.lifetimeMs
import fi.opendefence.atak.main.core.symbol.Identity
import com.atakmap.android.maps.Shape as MapShape

/**
 * Feeds the Inbox from ATAK's map. Map events make an update immediate; one tick every [TICK_MS] is the source of
 * truth: it reads the map again, my position, my unit's ground, ageing and the connection. ATAK's import event tells a
 * copy from the network apart from a change made on this device, so a mark I sent and then edit here never reads as
 * someone else's report. Everything runs on the map's thread, and an event from another thread is handed there. It
 * only reads: nothing is sent, and the log carries counts, never uids, names or positions.
 */
internal class SightingWatcher(
    private val settings: Settings,
    private val log: PluginLog,
) {
    /** What the Inbox's views hear. */
    interface Listener {
        /** The rows, the badge or the status changed. */
        fun changed()

        /** The report or post [key] offers an alert of [level]. */
        fun raised(
            key: String,
            level: Level,
        )
    }

    private val read: ReadSet
    private val sent: SentSet
    private val own: OwnSends
    private var savedRead: String

    /** The Inbox itself; only this watcher and the views on the map's thread touch it. */
    val inbox: Inbox

    /** Whether a TAK server is connected, as of the last tick. */
    val connection = Connection()

    /** My unit's area and my sub-units' ground, as of the last tick. */
    var ground: Ground = Ground.NONE
        private set

    var listener: Listener? = null

    // The uids the Inbox holds, for the event thread: a copy, replaced whole.
    @Volatile private var known: Set<String> = emptySet()
    private var stopped = true
    private var refused = 0
    private var dropped = 0

    init {
        val readText = settings.inboxRead()
        val parsedRead = ReadSet.parse(readText)
        val parsedSent = SentSet.parse(settings.inboxSent())
        if (parsedRead.skipped + parsedSent.skipped > 0) {
            log.audit("inbox skipped ${parsedRead.skipped} read and ${parsedSent.skipped} sent lines in local preferences")
        }
        read = parsedRead.value
        sent = parsedSent.value
        savedRead = readText.orEmpty()
        own = OwnSends(sent)
        inbox = Inbox(read)
    }

    private val events =
        object : MapEventDispatcher.MapEventDispatchListener {
            override fun onMapEvent(event: MapEvent) {
                val item = event.item ?: return
                val uid = item.uid ?: return
                val removed = event.type == MapEvent.ITEM_REMOVED
                // A flood of friendly positions stops at the type, before anything is copied.
                if (uid !in known && (removed || !Sighting.isCandidate(item.type.orEmpty()))) return
                val imported = event.type == MapEvent.ITEM_IMPORTED && event.extras?.getString(FROM) !in LOCAL_FROM
                MapView.getMapView()?.post(
                    object : Runnable {
                        override fun run() = if (removed) gone(uid) else seen(item, imported)
                    },
                )
            }
        }

    private val tick =
        object : Runnable {
            override fun run() {
                update(fromMap = false)
                MapView.getMapView()?.postDelayed(this, TICK_MS)
            }
        }

    /** Builds the Inbox from the map once, then listens. */
    fun start() {
        stopped = false
        update(fromMap = true)
        val dispatcher = MapView.getMapView()?.mapEventDispatcher ?: return
        EVENTS.forEach { dispatcher.addMapEventListener(it, events) }
        MapView.getMapView()?.postDelayed(tick, TICK_MS)
    }

    fun stop() {
        stopped = true
        MapView.getMapView()?.removeCallbacks(tick)
        val dispatcher = MapView.getMapView()?.mapEventDispatcher
        EVENTS.forEach { dispatcher?.removeMapEventListener(it, events) }
        saveRead()
    }

    /** This device sent the mark [uid]: its echo on the map is mine, and never an alert. */
    fun sent(uid: String) {
        own.sent(uid, System.currentTimeMillis(), SystemClock.elapsedRealtime())
        settings.setInboxSent(sent.format())
    }

    /** Marks [keys] read, tapped or long enough on screen, and saves the read set. */
    fun markRead(keys: Collection<String>) {
        if (!inbox.markRead(keys)) return
        saveRead()
        listener?.changed()
    }

    /** Measures again now, e.g. after ENEMY NEAR ME or my unit changed: what now qualifies joins the list. */
    fun refresh() {
        if (!stopped) update(fromMap = false)
    }

    /** Where I am and what counts, now. */
    fun situation(now: Long = System.currentTimeMillis()): Situation =
        Situation(fix(), ground.area, now, settings.inboxRadius(), lifetimeMs(settings.staleHours()))

    /**
     * My position from ATAK's self marker; null without a fix. ATAK marks both a position set by hand and the last point
     * it keeps when GPS is lost `h-e`.
     */
    fun fix(): Fix? {
        val self = MapView.getMapView()?.selfMarker ?: return null
        val point = self.point ?: return null
        if (!point.isValid || (point.latitude == 0.0 && point.longitude == 0.0)) return null
        return Fix(point.latitude, point.longitude, SystemClock.elapsedRealtime(), noGps = self.getMetaString(HOW, null) == NO_GPS)
    }

    // A copy from an event: [imported] when ATAK took it in from the network.
    private fun seen(
        item: MapItem,
        imported: Boolean,
    ) {
        val uid = item.uid ?: return
        if (stopped) return
        val now = System.currentTimeMillis()
        val origin = own.origin(uid, SystemClock.elapsedRealtime(), imported, inbox.has(uid))
        if (origin == Origin.LOCAL) return
        val s = read(item, now, origin == Origin.MINE) ?: return
        if (after(mapOf(uid to inbox.observe(s, situation(now))))) listener?.changed()
    }

    // An item gone from its group may be on its way to another one; it counts as removed only if it is gone from the map.
    private fun gone(uid: String) {
        if (stopped || MapView.getMapView()?.rootGroup?.deepFindUID(uid) != null) return
        if (after(mapOf(uid to inbox.remove(uid, System.currentTimeMillis())))) listener?.changed()
    }

    // The tick, and the build from the map at start: my position, my unit's ground, the connection, and every report
    // measured and aged again. Reports come in by their events; the build reads each once, and the tick only notes what
    // left the map without an event, so a flood held over the row cap cannot come back on every tick.
    private fun update(fromMap: Boolean) {
        val now = System.currentTimeMillis()
        val candidates = mutableListOf<MapItem>()
        val onMap = HashSet<String>()
        val friendlies = mutableListOf<Friendly>()
        MapView.getMapView()?.rootGroup?.deepForEachItem(
            object : MapGroup.MapItemsCallback {
                override fun onItemFunction(item: MapItem): Boolean {
                    val type = item.type ?: return false
                    if (Sighting.isCandidate(type) || item.uid in known) {
                        onMap.add(item.uid)
                        if (fromMap) candidates.add(item)
                    }
                    friendly(item, type)?.let(friendlies::add)
                    return false
                }
            },
        )
        ground = Ground.of(friendlies, settings.orbat(), settings.myUnitId())
        val server = CotMapComponent.getInstance()?.isServerConnected == true
        connection.update(CotMapComponent.hasServer(), server, SystemClock.elapsedRealtime())
        val at = situation(now)
        val changes = LinkedHashMap<String, Change>()
        for (item in candidates) {
            val mine = own.origin(item.uid, SystemClock.elapsedRealtime(), imported = false, held = false, fromMap = true) == Origin.MINE
            read(item, now, mine, fromMap = true)?.let { changes[it.uid] = inbox.observe(it, at) }
        }
        inbox.reports().filter { it.standing == Standing.LIVE && it.key !in onMap }.forEach { changes[it.key] = inbox.remove(it.key, now) }
        changes.putAll(inbox.tick(at))
        saveRead()
        audit()
        after(changes)
        listener?.changed()
    }

    // Alerts and counts for [changes]; whether any changed something.
    private fun after(changes: Map<String, Change>): Boolean {
        if (changes.values.all { it == Change.IGNORED }) return false
        known = inbox.reports().mapTo(HashSet()) { it.key }
        val raised = HashMap<Band, Int>()
        for ((key, change) in changes) {
            inbox.alert(key, change)?.let { listener?.raised(key, it) }
            if (change == Change.RAISED || change == Change.ESCALATED) {
                inbox.reports().firstOrNull { it.key == key }?.let { raised[it.band] = (raised[it.band] ?: 0) + 1 }
            }
        }
        if (raised.isNotEmpty()) log.info("inbox raised ${raised.entries.joinToString { "${it.value} ${it.key.name.lowercase()}" }}")
        return true
    }

    /** [item] as the Inbox reads it, untrusted: raw values, which `:core` checks. */
    private fun read(
        item: MapItem,
        now: Long,
        mine: Boolean,
        fromMap: Boolean = false,
    ): Sighting? {
        val uid = item.uid ?: return null
        val type = item.type ?: return null
        val points = points(item) ?: return null
        val sidc = item.getMetaString(MILSYM, null)
        val detail = detail(item)
        val updated = item.getMetaLong(UPDATED, 0L).takeIf { it > 0 }
        val received = if (fromMap) updated ?: now else now
        return Sighting(
            uid = uid,
            identity = Identity.fromCotType(type, sidc),
            sidc = sidc,
            cotType = type,
            points = points,
            closed = closed(item),
            // When its sender saw it, as ODMain's detail recorded it; else when ATAK took it in.
            observedAt = item.getMetaString(SEEN, null)?.toLongOrNull() ?: updated ?: received,
            receivedAt = received,
            status = Sighting.statusOf(sidc),
            count = detail?.count,
            echelon = Sighting.echelonOf(sidc),
            activity = detail?.activity,
            reporterUnit = detail?.unit,
            title = item.title,
            mine = mine,
        )
    }

    // A Friendly item of an ORBAT unit: ODMain's own positions, routes, areas and unit marks.
    private fun friendly(
        item: MapItem,
        type: String,
    ): Friendly? {
        if (!item.hasMetaValue(ODMAIN + "u")) return null
        val unit = detail(item)?.unit ?: return null
        val sidc = item.getMetaString(MILSYM, null)
        if (!Ground.isFriendly(Identity.fromCotType(type, sidc))) return null
        val points = points(item) ?: return null
        return Friendly(unit, Shape(points, closed(item)), Ground.isAreaOfOperations(sidc))
    }

    // ODMain's detail as OdmainDetailHandler stored it, decoded again through `:core`'s allow-list.
    private fun detail(item: MapItem): Observation? =
        OdmainDetail.decodeObservation(DETAIL_KEYS.mapNotNull { k -> item.getMetaString(ODMAIN + k, null)?.let { k to it } }.toMap())

    private fun closed(item: MapItem) = item is MapShape && (item.style and Polyline.STYLE_CLOSED_MASK) != 0

    // One more point than `:core` takes, so an oversized shape is refused and counted, not copied whole.
    private fun points(item: MapItem): List<Point>? =
        when (item) {
            is PointMapItem -> item.point?.let { listOf(Point(it.latitude, it.longitude)) }
            is MapShape -> item.points?.take(Shape.MAX_POINTS + 1)?.map { Point(it.latitude, it.longitude) }
            else -> null
        }

    private fun saveRead() {
        val text = read.format()
        if (text == savedRead) return
        settings.setInboxRead(text)
        savedRead = text
    }

    private fun audit() {
        if (inbox.refused > refused) log.audit("inbox refused ${inbox.refused - refused} marks with a bad uid or geometry")
        if (inbox.dropped > dropped) log.audit("inbox dropped ${inbox.dropped - dropped} rows over its cap")
        refused = inbox.refused
        dropped = inbox.dropped
    }

    private companion object {
        const val TICK_MS = 15_000L
        val EVENTS = listOf(MapEvent.ITEM_ADDED, MapEvent.ITEM_REFRESH, MapEvent.ITEM_IMPORTED, MapEvent.ITEM_REMOVED)

        // ATAK's import extra: `internal` for this device's own dispatch, `StateSaver` and `MissionPackage` for what it
        // restores here; a copy from the network carries its event's uid.
        const val FROM = "from"
        val LOCAL_FROM = setOf("internal", "StateSaver", "MissionPackage")
        const val MILSYM = "milsym"
        const val ODMAIN = "odmain."
        const val SEEN = "odmain.local.seen"
        const val UPDATED = "lastUpdateTime" // ATAK's own
        const val HOW = "how"
        const val NO_GPS = "h-e" // ATAK's self marker, placed by hand or kept since GPS was lost
        val DETAIL_KEYS = listOf("v", "k", "n", "a", "h", "o", "u")
    }
}
