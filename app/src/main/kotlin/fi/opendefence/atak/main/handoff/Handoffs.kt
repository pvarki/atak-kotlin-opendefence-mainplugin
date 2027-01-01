package fi.opendefence.atak.main.handoff

import android.content.Context
import android.os.SystemClock
import android.view.View
import com.atakmap.android.contact.Contacts
import com.atakmap.android.editableShapes.EditablePolyline
import com.atakmap.android.maps.MapItem
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.Marker
import com.atakmap.android.maps.Shape
import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.api.Refusals
import fi.opendefence.atak.main.api.broadcast
import fi.opendefence.atak.main.api.discover
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.Timings
import fi.opendefence.atak.main.core.handoff.Call
import fi.opendefence.atak.main.core.handoff.CallState
import fi.opendefence.atak.main.core.handoff.HandoffApi
import fi.opendefence.atak.main.core.handoff.HandoffRegistry
import fi.opendefence.atak.main.core.handoff.MapMark
import fi.opendefence.atak.main.core.handoff.Offer
import fi.opendefence.atak.main.core.handoff.Snapshot
import fi.opendefence.atak.main.core.handoff.destinationsFor
import fi.opendefence.atak.main.core.handoff.feedRowsFor
import fi.opendefence.atak.main.core.handoff.fireItem
import fi.opendefence.atak.main.core.handoff.handoffIdentity
import fi.opendefence.atak.main.core.handoff.noLongerTakes
import fi.opendefence.atak.main.core.handoff.offerFor
import fi.opendefence.atak.main.core.handoff.offersFor
import fi.opendefence.atak.main.core.handoff.refusesUid
import fi.opendefence.atak.main.core.handoff.sendable
import fi.opendefence.atak.main.core.handoff.snapshot
import fi.opendefence.atak.main.core.item.MetaKeys
import fi.opendefence.atak.main.core.relevance.Summary
import fi.opendefence.atak.main.core.send.FireItem
import fi.opendefence.atak.main.marker.MapDock
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.send.Mine

/**
 * Hands a mark to a family plugin (`contract/IN-ATAK.md`): which live offers fit a mark, the snapshot at the tap, the
 * HANDOFF broadcast, and cards on the dock while the provider is slow. ODMain only ever opens a provider's sheet; the
 * provider sends, and ODMain sends no CoT. Logs carry counts and timings, never labels, names or positions.
 */
internal class Handoffs(
    private val context: Context,
    private val engine: MarkerEngine,
    /** The live offers and the hand-offs in flight. */
    val registry: HandoffRegistry,
    private val settings: Settings,
    /** My marks: a snapshot is my own only when it is one of them. */
    private val mine: Mine,
    private val log: PluginLog,
    /** The refusals counted for the AUDIT log. */
    val refusals: Refusals,
    /** Whether draw mode, the pen, the firing-area editor or an ODMain sheet is up: then nothing is offered. */
    val busy: () -> Boolean,
) {
    private val dock = engine.dock
    private val chooser = HandoffChooser(context, engine)
    private val timers = mutableListOf<Runnable>()
    private var stopped = false

    // The card this class put on the dock, and the call it is about, if it is about one.
    private var cardView: View? = null
    private var cardCall: String? = null

    // Each call's offer label, until the call ends or the registry forgets it: a refusal names the offer it went to,
    // though the offer may have gone since.
    private val labels = LinkedHashMap<String, String>()

    /**
     * The offers for [item], last used first: none while busy, and none for an item ODMain never hands on. One a live
     * offer would take but for its uid is counted.
     */
    fun offersFor(item: MapItem): List<Offer> {
        if (busy()) return emptyList()
        val mark = read(item) ?: return emptyList()
        val role = settings.atakRole()
        if (registry.refusesUid(mark, role)) refusals.note("marks with a bad uid")
        return registry.offersFor(mark, role, settings.lastHandoff())
    }

    /** The Send to… rows for [item], e.g. To Element: none while busy, and none for an item without Send to…. */
    fun destinationsFor(item: MapItem): List<Offer> {
        if (busy()) return emptyList()
        return read(item)?.let { registry.destinationsFor(it, settings.atakRole()) }.orEmpty()
    }

    /**
     * The feed rows for [item], the check rows of Send to… that follow a send to a feed: none while busy, and none for an
     * item without Send to….
     */
    fun feedRowsFor(item: MapItem): List<Offer> {
        if (busy()) return emptyList()
        return read(item)?.let { registry.feedRowsFor(it, settings.atakRole()) }.orEmpty()
    }

    /** The feed row ticked in Send to…, by its offer's id. */
    fun ticked(): String? = settings.tickedFeed()

    /** Ticks the feed row [id], which unticks any other, or none with null. */
    fun tick(id: String?) = settings.setTickedFeed(id)

    /**
     * What a request for fires may be about, if [item] is one (`contract/IN-ATAK.md`, Fires, Asking): its kind and the
     * identity ODMain reads. Which plugins take it is the fires registry's.
     */
    fun fireItem(item: MapItem): FireItem? = read(item)?.fireItem()

    /** [item] as the user sees it now, for a fires plugin's form: null when it fails the snapshot's checks. */
    fun snapshot(item: MapItem): Snapshot? = read(item)?.snapshot(item.uid in mine)

    /** Whether Send to… shows on [item]. One a live offer would take but for its uid is counted. */
    fun sendable(item: MapItem): Boolean {
        val mark = read(item) ?: return false
        if (registry.refusesUid(mark, settings.atakRole())) refusals.note("marks with a bad uid")
        return mark.sendable()
    }

    /**
     * The user tapped ODMain's entry for the mark [uid], which offered [shown]: one offer opens at once, two or more open
     * the chooser. With none left, [start] says why from what was shown.
     */
    fun tapped(
        uid: String,
        shown: List<Offer>,
    ) {
        val mark = find(uid)?.let(::read) ?: return card(R.string.mark_gone)
        val last = settings.lastHandoff()
        val offers = registry.offersFor(mark, settings.atakRole(), last)
        if (offers.size < 2) return (offers.firstOrNull() ?: shown.firstOrNull())?.let { start(uid, it) } ?: card(R.string.not_enemy)
        val identity = mark.handoffIdentity() ?: return card(R.string.not_enemy)
        val snapshot = mark.snapshot(uid in mine) ?: return card(R.string.mark_gone)
        chooser.show(snapshot, identity, offers, last, settings.staleHours(), ::label) { start(uid, it) }
    }

    /**
     * Hands the item [uid] to [offer], a HAND TO entry, a Send to… row or a feed row: looks it up again, checks that the
     * offer still takes it, as the provider offers it now, and snapshots it. An offer still held that no longer takes the
     * item means the item changed: for an entry, no longer an enemy mark; for a row, one the provider cannot take. Any
     * other offer that no longer takes it is not available: gone by a WITHDRAW or a third miss, or not for this role. A
     * feed row also names in [feed] the feed the item was just sent to.
     */
    fun start(
        uid: String,
        offer: Offer,
        feed: String? = null,
    ) {
        val mark = find(uid)?.let(::read) ?: return card(R.string.mark_gone)
        val live =
            registry.offerFor(mark, settings.atakRole(), offer.id)
                ?: return when {
                    !registry.noLongerTakes(mark, offer.id) -> card(context.getString(R.string.not_available, label(offer)))
                    offer.send || offer.feed -> card(context.getString(R.string.refused, label(offer)))
                    else -> card(R.string.not_enemy)
                }
        val snapshot = mark.snapshot(uid in mine) ?: return card(R.string.mark_gone)
        send(snapshot, live, feed)
    }

    /** A provider reported [state] on a [call] ODMain issued. */
    fun result(
        call: Call,
        state: CallState,
    ) {
        if (stopped) return
        if (call.id == cardCall) clearCard()
        val label = if (state == CallState.OPEN) labels[call.id] else labels.remove(call.id)
        when (state) {
            CallState.OPEN -> {
                log.info("hand-off opened in ${SystemClock.elapsedRealtime() - call.started} ms")
            }

            CallState.SENT -> {
                // A Send to… row shared the item: not HAND TO's last used, and nothing handed on.
                if (!call.send) settings.setLastHandoff(call.offerId)
                mine.change { it.handed(call) } // its key checked; the mark itself never left
                log.info(if (call.send) "item shared by the provider" else "hand-off sent by the provider")
                engine.timings.sent(listOf(call.uid), Timings.Via.PROVIDER)
            }

            CallState.CANCEL -> {
                log.info("hand-off cancelled")
            }

            CallState.REFUSED -> {
                log.info("hand-off refused by the provider")
                // Refusing needs no sheet, so ODMain says it, also when the offer went meanwhile.
                label?.let { card(context.getString(R.string.refused, it)) }
            }
        }
    }

    /** ATAK opened a radial: the card goes, whoever's, as on a landscape screen it lies across its lower ring. */
    fun radialOpened() {
        dock.clear(MapDock.Slot.CARD)
        clearCard()
    }

    /** Cancels the timers and takes the cards off the dock; a late result changes nothing. */
    fun stop() {
        stopped = true
        timers.forEach { MapView.getMapView()?.removeCallbacks(it) }
        timers.clear()
        labels.clear()
        clearCard()
    }

    // One call per mark until `open`, a final state or the timeout; a second tap meanwhile does nothing.
    private fun send(
        snapshot: Snapshot,
        offer: Offer,
        feed: String? = null,
    ) {
        val call = registry.begin(snapshot.uid, offer, feed) ?: return
        broadcast(HandoffApi.HANDOFF, HandoffApi.encode(call, snapshot))
        log.info("hand-off offered")
        val label = label(offer)
        labels[call.id] = label
        if (labels.size > HandoffRegistry.MAX_CALLS) labels.remove(labels.keys.first())
        later(HandoffRegistry.SLOW_MS) {
            if (registry.waiting(call.id)) show(dock.card(context.getString(R.string.opening, label)), call)
        }
        later(HandoffRegistry.OPEN_TIMEOUT_MS) {
            if (!registry.overdue(call.id)) {
                // Its offer went before `open`, a WITHDRAW or the provider's third miss, maybe before the Opening card
                // came; else an open or a result took the card off. It sends nothing more.
                if (call.id == cardCall || registry.orphaned(call.id)) card(context.getString(R.string.not_available, label))
                return@later
            }
            log.info("hand-off not opened in ${HandoffRegistry.OPEN_TIMEOUT_MS} ms")
            // A DISCOVER heals a lost offer, but after the third miss it would bring the dropped provider straight back.
            if (registry.holds(call.provider)) discover(registry)
            val retry: () -> Unit = {
                // The same snapshot, to the offer as it stands now; gone after a WITHDRAW or three misses in a row.
                val live = registry.offers.firstOrNull { it.id == offer.id }
                if (live == null) {
                    card(context.getString(R.string.not_available, label))
                } else {
                    clearCard()
                    send(snapshot, live, feed)
                }
            }
            show(
                dock.card(context.getString(R.string.didnt_open, label), context.getString(R.string.try_again), retry),
                call,
                DIDNT_OPEN_MS,
            )
        }
    }

    /** The name [provider] gives itself while it offers, for a mark handed to it. */
    fun app(provider: String): String? = registry.offers.firstOrNull { it.provider == provider }?.app

    /** The offer's label in ODMain's language. */
    fun label(offer: Offer): String = offer.labelIn(finnish())

    /** The offer's Send to… row in ODMain's language, its app beside it: `To Element, ODMatrix`. */
    fun sendRow(offer: Offer): String = offer.sendRow(finnish())

    /** Whether ODMain speaks Finnish, as the plugins' labels are shown. */
    fun finnish() = context.getString(R.string.handoff_language) == "fi"

    private fun card(text: Int) = card(context.getString(text))

    private fun card(text: String) = show(dock.card(text), null, NOTICE_MS)

    private fun show(
        card: View,
        call: Call?,
        forMs: Long? = null,
    ) {
        dock.show(MapDock.Slot.CARD, card)
        cardView = card
        cardCall = call?.id
        forMs?.let { later(it) { dock.clear(MapDock.Slot.CARD, card) } }
    }

    // This class's card, while the dock still holds it: a card shown since, such as a new setup's, stays.
    private fun clearCard() {
        cardView?.let { dock.clear(MapDock.Slot.CARD, it) }
        cardView = null
        cardCall = null
    }

    private fun later(
        ms: Long,
        then: () -> Unit,
    ) {
        val timer =
            object : Runnable {
                override fun run() {
                    timers.remove(this)
                    if (!stopped) then()
                }
            }
        timers.add(timer)
        MapView.getMapView()?.postDelayed(timer, ms)
    }

    private fun find(uid: String): MapItem? = MapView.getMapView()?.rootGroup?.deepFindUID(uid)

    /**
     * What ODMain reads of [item] to decide and to snapshot; raw, for `:core` to check. A drawing's, an R&B line's or a
     * route's spot is the centre of its bounds (`contract/IN-ATAK.md`).
     */
    fun read(item: MapItem): MapMark? {
        val uid = item.uid ?: return null
        val marker = item as? Marker
        // ATAK bounds a shape with nothing drawn, such as a circle without a ring, at 0° 0°: no spot to hand on.
        val bounds = (item as? Shape)?.getBounds(null)?.takeIf { it.north != it.south || it.east != it.west }
        val point = marker?.point ?: bounds?.getCenter(null)
        return MapMark(
            uid = uid,
            type = item.type.orEmpty(),
            how = item.getMetaString(MetaKeys.HOW, null),
            sidc = item.getMetaString(MetaKeys.MILSYM, null),
            title = item.title,
            lat = point?.latitude ?: Double.NaN,
            lon = point?.longitude ?: Double.NaN,
            hae = point?.takeIf { it.altitudeReference == GeoPoint.AltitudeReference.HAE }?.altitude,
            ce = point?.ce,
            // When it was seen, as its map label counts it: ODMain's detail's placing time, else when it was sent, never
            // after ATAK took it in; else when ATAK last took an update.
            time =
                Summary.since(
                    item.getMetaString(MetaKeys.SEEN, null)?.toLongOrNull(),
                    item.getMetaLong(MetaKeys.UPDATED, 0L).takeIf { it > 0 },
                ) ?: 0L,
            point = marker != null,
            // ATAK's own word for a drawing that closes on itself; a rectangle, a circle and an ellipse are closed by type.
            closed = (item as? EditablePolyline)?.isClosed == true,
            contact = uid == MapView.getDeviceUid() || Contacts.getInstance().getContactByUuid(uid) != null,
            detail = MetaKeys.observation { item.getMetaString(it, null) },
        )
    }

    private companion object {
        const val NOTICE_MS = 4_000L
        const val DIDNT_OPEN_MS = 8_000L
    }
}
