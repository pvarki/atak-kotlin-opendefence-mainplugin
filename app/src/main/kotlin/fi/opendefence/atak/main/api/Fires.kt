package fi.opendefence.atak.main.api

import android.os.SystemClock
import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.PointMapItem
import com.atakmap.coremap.cot.event.CotDetail
import com.atakmap.coremap.cot.event.CotEvent
import com.atakmap.coremap.cot.event.CotPoint
import com.atakmap.coremap.maps.time.CoordinatedTime
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.handoff.FiresApi
import fi.opendefence.atak.main.core.handoff.FiresDelivery
import fi.opendefence.atak.main.core.handoff.FiresForm
import fi.opendefence.atak.main.core.handoff.FiresFormAsk
import fi.opendefence.atak.main.core.handoff.FiresFormResult
import fi.opendefence.atak.main.core.handoff.FiresHeld
import fi.opendefence.atak.main.core.handoff.FiresOffer
import fi.opendefence.atak.main.core.handoff.FiresRegistry
import fi.opendefence.atak.main.core.handoff.FiresStatus
import fi.opendefence.atak.main.core.handoff.FormWaits
import fi.opendefence.atak.main.core.handoff.Snapshot
import fi.opendefence.atak.main.core.handoff.UnitApi
import fi.opendefence.atak.main.core.handoff.Verdict
import fi.opendefence.atak.main.core.handoff.Withdraw
import fi.opendefence.atak.main.core.inbox.Display
import fi.opendefence.atak.main.core.item.Answer
import fi.opendefence.atak.main.core.item.MetaKeys
import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.item.titleOf
import fi.opendefence.atak.main.core.send.CarrierChecks
import fi.opendefence.atak.main.core.send.Feed
import fi.opendefence.atak.main.core.send.FeedChange
import fi.opendefence.atak.main.core.send.FeedTags
import fi.opendefence.atak.main.core.send.FireAnswer
import fi.opendefence.atak.main.core.send.FireItem
import fi.opendefence.atak.main.core.send.FireRequest
import fi.opendefence.atak.main.core.send.HeldAnswers
import fi.opendefence.atak.main.core.send.HeldText
import fi.opendefence.atak.main.core.send.Latest
import fi.opendefence.atak.main.core.send.Link
import fi.opendefence.atak.main.core.send.OwnRequests
import fi.opendefence.atak.main.core.send.Phase
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.send.DataSyncFeeds
import fi.opendefence.atak.main.send.FireRequests

/**
 * ODMain's end of the fires API (`contract/IN-ATAK.md`, Fires): the plugins that take fire requests, what each shows in the
 * Request sheet, the requests they are told of and how they say each is going. Registers the offers, asks a plugin for its
 * form, sends the live plugin a request names every request that reaches this device, and turns a plugin's status into
 * the answer on the fires feed (held on this map while no TAK server is connected), shown at once to the asker
 * when this device asked, and tells the plugin a request this device asked was asked of the answer it holds
 * (`FIRES_ANSWER`). A plugin's choices, its line and its words go nowhere but into the sheet and the answer. Counts
 * only at AUDIT: never a token, an id, a uid, a name, a line, a value or a position. On the map's thread, but for
 * [requestArrived] and [answerArrived], which the CoT detail handler calls off it. After [stop] nothing posted runs,
 * and nothing more is posted.
 */
internal class Fires(
    private val registry: FiresRegistry,
    /** The requests this device made, and how each is going. */
    private val own: OwnRequests,
    private val engine: MarkerEngine,
    private val refusals: Refusals,
    private val settings: Settings,
    private val log: PluginLog,
    /** Whether ODMain speaks Finnish: a plugin's label is shown in ODMain's language. */
    private val finnish: () -> Boolean = { false },
) {
    /** What is known of a request's sender and point, each the sender's word, and checked before a plugin sees it. */
    class Facts(
        val by: String?,
        /** The asker's device uid, from the request's author link. */
        val uid: String?,
        val unit: String?,
        val lat: Double?,
        val lon: Double?,
    )

    /** The feed the answers go to, through [FireRequests.feed]; wired by the composition root. */
    var requests: FireRequests? = null

    /** Tells that the Inbox's rows of this device's own requests changed: the request just made, the request just answered. */
    var onOwn: ((fresh: String?, answered: String?) -> Unit)? = null

    // What came with each request held, for a plugin that offers anew; as many as the registry holds requests.
    private val facts = LinkedHashMap<String, Facts>()
    private val waits = FormWaits(registry)
    private var answered = 0
    private var unconfirmedRequests = 0
    private var unconfirmedAnswers = 0

    // The answer carriers handed to Data Sync, checked as the requests' are. ODMain has no screen for an HQ's answer: a
    // lost one is counted in the log and tells its feed to [FeedReach].
    private val answerChecks = CarrierChecks()

    // The work posted to the map's thread that has not run yet: [stop] takes it off the queue. [stopped] is set and read
    // under its lock, so nothing is added once stop took the list.
    private val pending = HashSet<Runnable>()
    private var stopped = false

    // The answers made while no TAK server was connected: Data Sync drops a send then, and ATAK asks the user to set up
    // a server (ATAK-NOTES.md). They go once one has been connected for `Settle.MS` ([flush]), as do the requests of
    // [own] that wait; both are kept over a restart ([HeldText]), and so are the requests of [own] that went, with their
    // latest answer, for the asker's Sent rows.
    private val held: HeldAnswers
    private var saved: String? = null // the text last written, so a change alone is written

    init {
        val parsed = HeldText.parse(settings.heldSends(), System.currentTimeMillis())
        held = parsed.value.answers
        var skipped = parsed.skipped
        var known = 0 // held already, as after a restart of the plugin in this ATAK: no fault of the file
        parsed.value.requests.forEach {
            when {
                own.has(it.request.id) -> known++
                !own.restore(it) -> skipped++
            }
        }
        saved = HeldText.format(held, own.kept)
        // Lines the file should never hold are AUDIT; those too old, or held already, are routine.
        if (skipped > 0) log.audit("held sends at start: $skipped malformed or surplus lines")
        val old = parsed.value.tooOld
        if (old + known > 0) log.info("held sends at start: $old too old, $known held already")
    }

    /**
     * Takes a plugin's FIRES_OFFER; a plugin that is new here, or offers with a new key, is sent every request held that
     * is still open and that it takes: not lapsed, and not ended in `rej` or `don`, by this device's plugins or, for a
     * request this device asked, by the answers from other devices, whose `acc` also keeps it from lapsing.
     */
    fun offer(
        offer: FiresOffer,
        nonce: String?,
    ): Verdict {
        val before = registry.providers.firstOrNull { it.provider == offer.provider }
        val verdict = registry.offer(offer, nonce)
        if (verdict == Verdict.TAKEN &&
            before != offer
        ) {
            registry.pending(offer, System.currentTimeMillis()) { own[it]?.latest?.state }.forEach { send(offer, it) }
        }
        return verdict
    }

    fun withdraw(
        withdraw: Withdraw,
        nonce: String?,
    ): Verdict = registry.withdraw(withdraw, nonce)

    /** The live plugins that take [item], in the order they first offered: the Request sheet's switch. */
    fun takers(item: FireItem): List<FiresOffer> = registry.takers(item.kind, item.identity)

    /** [offer]'s label in ODMain's language. */
    fun label(offer: FiresOffer): String = offer.labelIn(finnish())

    /**
     * Asks the live plugin [provider] to fill the Request sheet for the item [snapshot], [area] when it is a drawn area:
     * a `P.FIRES_FORM` with a new call. [answer] gets what the plugin says within 500 ms, once, else null: no plugin
     * live, a late answer or none. A later ask of the same plugin ends this one, null, so the sheet that wanted the
     * earlier answer drops it.
     */
    fun form(
        provider: String,
        snapshot: Snapshot,
        area: Boolean,
        answer: (FiresForm?) -> Unit,
    ) {
        if (synchronized(pending) { stopped }) return answer(null)
        val offer = registry.providers.firstOrNull { it.provider == provider }
        val call = offer?.let { registry.beginForm(provider, newToken()) }
        if (offer == null || call == null) return answer(null)
        waits.begin(provider, call.id, answer)
        val extras =
            try {
                FiresApi.encode(FiresFormAsk(offer, call.id, snapshot, area))
            } catch (_: IllegalArgumentException) {
                waits.cancel(call.id)
                refusals.note("fires forms a plugin cannot be asked")
                return answer(null)
            }
        val map = MapView.getMapView()
        if (map == null) {
            waits.cancel(call.id)
            return answer(null)
        }
        broadcast(FiresApi.FORM, extras)
        later(map, FiresRegistry.FORM_MS) { waits.expire(call.id) }
    }

    /** A plugin's form result: handed to whoever asked, if the registry takes it, once and within 500 ms; a forged one leaves the ask open. */
    fun formResult(result: FiresFormResult): Verdict = waits.result(result)

    /**
     * A plugin says where a request stands: if the registry would take it, the answer goes on the fires feed and, when
     * this device asked, is applied to its request at once; only then does the registry move the request on, so a status
     * that went nowhere can be sent again.
     */
    fun status(
        status: FiresStatus,
        nonce: String?,
    ): Verdict {
        val verdict = registry.check(status, nonce)
        if (verdict == Verdict.TAKEN && answer(status)) registry.commit(status)
        return verdict
    }

    /**
     * A request that reached this device: made here, or arrived from the fires feed. The live plugin it names is sent it
     * once, and no other; one held already and one of another topic are not.
     */
    fun deliver(
        request: Request,
        facts: Facts,
    ) {
        if (request.topic.token != FireRequest.TOPIC) return
        // A request of mine still waiting for a TAK server reaches the plugins from [flush], not from its echo here.
        if (own[request.id]?.phase is Phase.Waiting) return
        val now = System.currentTimeMillis()
        val asked = request.asked?.times(MS_PER_S) ?: now
        val mine = own.has(request.id)
        if (!registry.hold(request, asked, mine, now)) return
        remember(request.id, facts)
        val held = registry.held(request.id) ?: return
        registry.providers.firstOrNull { it.provider == request.to }?.let { send(it, held) }
    }

    /** The CoT detail handler read a request, off the map's thread: it is handed to the plugins on the map's. */
    fun requestArrived(
        request: Request,
        facts: Facts,
    ) = onMap {
        deliver(request, facts)
        engine.find(FireRequest.uid(request.id))?.let(::quiet)
    }

    /**
     * The CoT detail handler read an answer, off the map's thread, made at [at], epoch milliseconds, as the item [uid]:
     * applied on the map's, to the request this device made, if it is one and the answer is a legal next state of it. The
     * item is quieted ([quiet]) when it is on the map by then.
     */
    fun answerArrived(
        answer: Answer,
        at: Long,
        uid: String?,
    ) = onMap {
        // An answer from another device proves the request reached the feed; this device's own proves nothing.
        val mine = MapView.getDeviceUid()?.let { FireAnswer.uid(answer.requestId, it) }
        val reached = uid != null && uid != mine && own.checks.reached(FireRequest.uid(answer.requestId))
        if (own.apply(answer, at, System.currentTimeMillis())) {
            save()
            onOwn?.invoke(null, answer.requestId)
            tell(answer.requestId)
        } else if (reached) {
            onOwn?.invoke(null, null)
        }
        uid?.let { engine.find(it) }?.let(::quiet)
    }

    /** This device made the request [id]: a new row of the Inbox's Sent. */
    fun asked(id: String) {
        onOwn?.invoke(id, null)
    }

    /**
     * The request [request] this device just made, on its map, goes to the fires feed [feed] and to the plugin it names,
     * once a TAK server is connected: Data Sync drops a send made with none. Until then it is held, and its row says so
     * ([flush]).
     */
    fun send(
        request: Request,
        feed: Feed,
    ) {
        if (DataSyncFeeds.live(feed)) {
            handed(feed, listOf(FireRequest.uid(request.id)))
            deliver(request, factsOf(request))
            save()
        } else if (own.hold(request.id, feed)) {
            save()
            log.info("held a request until a TAK server is connected")
        }
    }

    /**
     * Takes back the request [id] that waits for a TAK server: its carrier leaves the map, and nothing is sent. False
     * when it is not held, as one that already went.
     */
    fun cancel(id: String): Boolean {
        if (!own.cancel(id)) return false
        engine.find(FireRequest.uid(id))?.removeFromGroup()
        save()
        onOwn?.invoke(null, null)
        log.info("took back a request held for a TAK server")
        return true
    }

    /** Whether the request [id] waits for a TAK server and may still go: one past its 120 minutes never does. */
    fun waiting(id: String): Boolean = own[id]?.waits(System.currentTimeMillis()) == true

    /** Whether the feed did not confirm the request [id] this device made: its Sent row says so, and its card offers Try again. */
    fun unconfirmed(id: String): Boolean = own.unconfirmed(id, System.currentTimeMillis()) != null

    /**
     * Try again on the request [id] the feed did not confirm: its carrier goes to the feed it was handed to, and is checked
     * anew. Only the carrier: the plugin is told nothing, as it holds the request already, and the mark has its own Try
     * again. False, sending nothing, when the request is not flagged, its carrier left the map, or Data Sync no longer lists
     * its feed as writable or no TAK server that holds it is connected.
     */
    fun retry(id: String): Boolean {
        if (synchronized(pending) { stopped }) return false
        val feed = own.unconfirmed(id, System.currentTimeMillis()) ?: return false
        val uid = FireRequest.uid(id)
        if (engine.find(uid) == null || feed !in DataSyncFeeds.writable() || !DataSyncFeeds.live(feed)) return false
        val sent = DataSyncFeeds.send(feed, listOf(uid))
        if (sent) own.checks.reached(uid) else own.checks.handed(listOf(uid), feed, SystemClock.elapsedRealtime())
        onOwn?.invoke(null, null)
        log.info("sent a request again on Try again")
        return true
    }

    // Sends [held] to [offer]'s plugin, with what ODMain knows of it.
    private fun send(
        offer: FiresOffer,
        held: FiresHeld,
    ) {
        val request = held.request
        val known = facts[request.id]
        val name =
            engine
                .find(request.target)
                ?.title
                ?.let {
                    Display.label(titleOf(it))
                }?.let { NetText.shown(Display.ellipsised(it, MAX_TEXT), MAX_TEXT) }
        val lat = known?.lat
        val lon = known?.lon
        val placed = lat != null && lon != null && Math.abs(lat) <= MAX_LAT && Math.abs(lon) <= MAX_LON
        val delivery =
            try {
                FiresDelivery(
                    offer,
                    request.id,
                    request.target,
                    request.x,
                    request.asked ?: (held.asked / MS_PER_S),
                    by = NetText.shown(known?.by, MAX_TEXT),
                    byUid = known?.uid?.takeIf(::isUid),
                    unit = known?.unit?.takeIf(UnitApi::isUnit),
                    name = name,
                    lat = lat.takeIf { placed },
                    lon = lon.takeIf { placed },
                    mine = held.mine,
                    area = request.area,
                )
            } catch (_: IllegalArgumentException) {
                return refusals.note("fires requests a plugin cannot be sent")
            }
        broadcast(FiresApi.REQUEST, FiresApi.encode(delivery))
        // A plugin that started after the answer came has lost it: a request this device asked brings the latest again.
        own[request.id]?.latest?.let { tell(offer, request.id, it) }
    }

    // Tells the live plugin that the request [id], which this device asked, was asked of how it stands now, if it has an answer.
    private fun tell(id: String) {
        val asked = own[id] ?: return
        val latest = asked.latest ?: return
        registry.providers.firstOrNull { it.provider == asked.request.to }?.let { tell(it, id, latest) }
    }

    // FIRES_ANSWER to [offer]'s plugin: [latest] for the request [id]. Never a position.
    private fun tell(
        offer: FiresOffer,
        id: String,
        latest: Latest,
    ) {
        val extras =
            try {
                FiresApi.encode(offer, id, latest.state, latest.line)
            } catch (_: IllegalArgumentException) {
                return refusals.note("fires answers a plugin cannot be sent")
            }
        broadcast(FiresApi.ANSWER, extras)
    }

    // The answer to the status the registry would take: on the feed through Data Sync, and on the asker's own row. True
    // once it went out; false, with nothing changed, when it could not.
    private fun answer(status: FiresStatus): Boolean {
        val held = registry.held(status.id) ?: return false
        val label = registry.providers.firstOrNull { it.provider == status.provider }?.label ?: return false
        val answer = Answer(status.id, status.state, status.line, label)
        val now = CoordinatedTime()
        val item = engine.find(FireRequest.uid(status.id)) as? PointMapItem
        // The request's own point only: what its event said, else its item; never this phone's or a mark's.
        val known = facts[status.id]?.takeIf { it.lat != null && it.lon != null }
        val lat = known?.lat ?: item?.point?.latitude
        val lon = known?.lon ?: item?.point?.longitude
        if (lat == null || lon == null || Math.abs(lat) > MAX_LAT || Math.abs(lon) > MAX_LON) {
            refusals.note("answers with no point")
            return false
        }
        val name = engine.find(held.request.target)?.title ?: own[status.id]?.name.orEmpty()
        if (!send(answer, name, lat, lon, item?.point?.altitude ?: Double.NaN, now)) return false
        // The asker sees it at once, with the time the answer carries, so the same answer coming back from the feed is no news.
        if (own.apply(answer, now.milliseconds, System.currentTimeMillis())) {
            save()
            onOwn?.invoke(null, status.id)
            tell(status.id)
        }
        return true
    }

    // The answer as an event of its own: on this map, so Data Sync can read it, then to the feed, at once while a TAK
    // server is connected, else once one is.
    private fun send(
        answer: Answer,
        name: String,
        lat: Double,
        lon: Double,
        altitude: Double,
        now: CoordinatedTime,
    ): Boolean {
        val feed =
            requests?.feed() ?: run {
                refusals.note("answers with no fires feed")
                return false
            }
        val uid = FireAnswer.uid(answer.requestId, MapView.getDeviceUid())
        val detail =
            CotDetail("detail").apply {
                addChild(CotDetail("contact").apply { setAttribute("callsign", FireAnswer.title(answer.by, name, answer.line)) })
                addChild(CotDetail(OdmainDetail.NAME).apply { OdmainDetail.encode(answer).forEach { (k, v) -> setAttribute(k, v) } })
                addChild(CotDetail("archive")) // ATAK keeps archived items across restarts
                addChild(engine.author(now))
                addChild(CotDetail("remarks").apply { setInnerText(answer.line) })
            }
        val event =
            CotEvent().apply {
                this.uid = uid
                type = TYPE
                how = HOW
                time = now
                start = now
                stale = CoordinatedTime(now.milliseconds + FireAnswer.STALE_S * MS_PER_S)
                setPoint(CotPoint(lat, lon, altitude.takeIf { it.isFinite() } ?: CotPoint.UNKNOWN, CotPoint.UNKNOWN, CotPoint.UNKNOWN))
                setDetail(detail)
            }
        // The internal dispatch is synchronous, so the item is on the map now or not at all.
        CotMapComponent.getInternalDispatcher().dispatch(event)
        val made = engine.find(uid)
        if (made == null) {
            log.audit("an answer never reached the map")
            return false
        }
        quiet(made)
        // The debug builds' test feeds go over the mesh, with no TAK server.
        if (DataSyncFeeds.live(feed)) {
            held.sent(uid) // the newest goes now, and an older one held no more
            save()
            if (!DataSyncFeeds.send(feed, listOf(uid))) answerChecks.handed(listOf(uid), feed, SystemClock.elapsedRealtime())
        } else {
            hold(uid, feed, answer)
        }
        answered++
        log.audit("answered fire requests: $answered this run")
        return true
    }

    // Holds the answer [uid], made as [answer], for [feed] until a TAK server is connected ([flush]).
    private fun hold(
        uid: String,
        feed: Feed,
        answer: Answer,
    ) {
        repeat(held.hold(uid, feed, answer)) { refusals.note("held answers over the limit") }
        save()
        log.info("held an answer until a TAK server is connected")
    }

    // Hands the request carriers [uids] to Data Sync for [feed] and checks that a feed notice confirms them. The debug
    // builds' test feeds take them over the mesh, and no notice ever confirms those.
    private fun handed(
        feed: Feed,
        uids: List<String>,
    ) {
        if (!DataSyncFeeds.send(feed, uids)) own.checks.handed(uids, feed, SystemClock.elapsedRealtime())
    }

    /**
     * Each second of the TAK [link], null while no server is connected: the requests no feed notice confirmed in time are
     * flagged on their Sent rows, and their feed is told to [unconfirmed] under the rule marks use. The log counts them, and
     * the answers no notice confirmed.
     */
    fun tick(
        link: Link?,
        unconfirmed: (Feed) -> Unit,
    ) {
        if (synchronized(pending) { stopped }) return
        val lost = answerChecks.tick(link, unconfirmed)
        if (lost.isNotEmpty()) {
            unconfirmedAnswers += lost.size
            log.info("answers no feed notice confirmed: $unconfirmedAnswers this run")
        }
        val failed = own.checks.tick(link, unconfirmed)
        if (failed.isEmpty()) return
        unconfirmedRequests += failed.size
        log.info("requests no feed notice confirmed: $unconfirmedRequests this run")
        onOwn?.invoke(null, null)
    }

    /** TAK's change [change] from the server [server]: a carrier of this device it confirms, a request's or an answer's, clears its flag. */
    fun noticed(
        change: FeedChange,
        server: String,
    ) {
        if (synchronized(pending) { stopped }) return
        val me = MapView.getDeviceUid()
        answerChecks.noticed(change, server, me)
        if (own.checks.noticed(change, server, me)) onOwn?.invoke(null, null)
    }

    /** Notes the requests whose carrier left its feed ([OwnRequests.leftFeed]), and keeps them so over a restart. */
    fun leftFeed(tags: FeedTags) {
        val feed = requests?.feed()?.name ?: return
        if (!own.leftFeed(tags, feed)) return
        save()
        onOwn?.invoke(null, null)
    }

    // Keeps what is held, and the requests that went, over a restart, off the map's thread, when it changed.
    private fun save() {
        val text = HeldText.format(held, own.kept)
        if (text == saved) return
        saved = text
        settings.setHeldSends(text)
    }

    /**
     * Sends the answers and the requests held while no TAK server was connected, one send per feed ([flushAnswers],
     * [flushRequests]). On the map's thread, once a server has been connected for `Settle.MS` (MainPlugin).
     */
    fun flush() {
        if (synchronized(pending) { stopped }) return
        flushAnswers()
        flushRequests()
    }

    // The answers held go, one send per feed, each if Data Sync still lists its feed and the item on this map still carries
    // the answer made here (Data Sync sends whatever the map holds under the uid): the rest are dropped and counted. An
    // answer whose feed has no server connected stays held.
    private fun flushAnswers() {
        if (held.isEmpty) return
        val taken =
            held.take(DataSyncFeeds.writable(), { feed -> DataSyncFeeds.live(feed) }) { uid ->
                engine.find(uid)?.let { item -> OdmainDetail.decodeAnswer(MetaKeys.answer { item.getMetaString(it, null) }) }
            }
        repeat(taken.dropped) { refusals.note("held answers with no feed, or no item of their own") }
        taken.byFeed.forEach { (feed, uids) ->
            if (!DataSyncFeeds.send(feed, uids)) answerChecks.handed(uids, feed, SystemClock.elapsedRealtime())
        }
        if (taken.due > 0) log.info("sent ${taken.due} answers held while no TAK server was connected")
        save()
    }

    // The requests held go, one send per feed, and then to the plugin each names; one whose feed is not writable now, or
    // that waited past its lapse, is never sent, and one whose carrier left the map is taken back. One whose feed has no
    // server connected waits on.
    private fun flushRequests() {
        val before = own.waiting.size
        if (before == 0) return
        val live = { feed: Feed -> DataSyncFeeds.live(feed) }
        val went = own.take(DataSyncFeeds.writable(), live, { engine.find(FireRequest.uid(it)) != null }, System.currentTimeMillis())
        if (own.waiting.size == before) return // each waits on for a server of its feed
        for ((feed, requests) in went) {
            handed(feed, requests.map { FireRequest.uid(it.request.id) })
            requests.forEach { deliver(it.request, factsOf(it.request)) }
        }
        save()
        onOwn?.invoke(null, null)
        val count = went.values.sumOf { it.size }
        if (count > 0) log.info("sent $count requests held while no TAK server was connected")
    }

    // What a request of this device's own says of its asker, as its carrier on the map holds it.
    private fun factsOf(request: Request): Facts {
        val point = (engine.find(FireRequest.uid(request.id)) as? PointMapItem)?.point
        return Facts(MapView.getMapView()?.deviceCallsign, MapView.getDeviceUid(), request.unit, point?.latitude, point?.longitude)
    }

    private fun remember(
        id: String,
        known: Facts,
    ) {
        facts[id] = known
        while (facts.size > FiresRegistry.MAX_HELD) facts.remove(facts.keys.first())
    }

    private fun onMap(block: () -> Unit) {
        MapView.getMapView()?.let { later(it, 0, block) }
    }

    // Runs [block] on [map]'s thread after [delayMs], unless [stop] came first; callable from any thread.
    private fun later(
        map: MapView,
        delayMs: Long,
        block: () -> Unit,
    ) {
        val job =
            object : Runnable {
                override fun run() {
                    val live =
                        synchronized(pending) {
                            pending.remove(this)
                            !stopped
                        }
                    if (live) block()
                }
            }
        synchronized(pending) {
            if (stopped) return
            pending.add(job)
            map.postDelayed(job, delayMs)
        }
    }

    /**
     * Ends the fires API: the requests and answers posted to the map's thread and the form expiries still waiting are
     * taken off its queue and never run, and nothing more is posted. A request that was held stays held. Answers and
     * requests waiting for a TAK server are kept ([HeldText]) and go after the next start.
     */
    fun stop() {
        val waiting =
            synchronized(pending) {
                stopped = true
                pending.toList().also { pending.clear() }
            }
        val map = MapView.getMapView() ?: return
        waiting.forEach { map.removeCallbacks(it) }
    }

    private companion object {
        const val MS_PER_S = 1_000L
        const val MAX_TEXT = 24
        const val TYPE = "b-m-p-s-m"
        const val HOW = "h-e"
        const val MAX_LAT = 90.0
        const val MAX_LON = 180.0
    }
}
