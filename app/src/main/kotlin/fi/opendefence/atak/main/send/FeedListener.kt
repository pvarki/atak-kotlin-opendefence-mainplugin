package fi.opendefence.atak.main.send

import android.os.Bundle
import android.os.SystemClock
import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.maps.MapView
import com.atakmap.comms.CommsMapComponent
import com.atakmap.comms.CotServiceRemote
import com.atakmap.coremap.cot.event.CotDetail
import com.atakmap.coremap.cot.event.CotEvent
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.send.Element
import fi.opendefence.atak.main.core.send.FeedChange
import fi.opendefence.atak.main.core.send.FeedChanges
import fi.opendefence.atak.main.core.send.NoticeGate

/**
 * TAK Server's feed change notices (t-x-m-c), read in-process (owner decision 3): only from a configured server, as
 * ATAK's own `serverFrom` names it, at most 50 a second, and strictly parsed by `:core`. A display hint only: a notice
 * confirms my own sends, tags Inbox rows with their feed and names who changed my marks. It never alerts by itself: it
 * decides only whether a copy that did arrive, or my mark that did leave the map, offers a banner. It never grants
 * trust or editing, creates, moves or deletes. Any other CoT returns at once, before anything is copied. ATAK calls
 * the listener on its dispatch threads: the bounded copy is made there, the rest on the map's thread.
 */
internal class FeedListener(
    private val log: PluginLog,
) {
    /** Told on the map's thread of each notice taken: the change, its server's connect string, epoch milliseconds. */
    var onChange: ((FeedChange, String, Long) -> Unit)? = null

    private val gate = NoticeGate()

    @Volatile private var stopped = true
    private var refused = 0
    private var saidAt = 0L

    // A CotEventListener's Bundle is the received event's own (from, serverFrom), never a server's stored settings.
    private val listener =
        object : CotServiceRemote.CotEventListener {
            override fun onCotEvent(
                event: CotEvent?,
                extra: Bundle?,
            ) {
                if (stopped || event?.type != FeedChanges.TYPE) return
                val server = extra?.getString(SERVER_FROM)?.takeIf { it.length <= MAX_SERVER } ?: return
                if (!synchronized(gate) { gate.allow(SystemClock.elapsedRealtime()) }) return
                val copy = Copy()
                val detail = event.detail?.let { copy.of(it, 0) }
                val change = detail?.takeIf { !copy.over }?.let(FeedChanges::parse)
                MapView.getMapView()?.post(
                    object : Runnable {
                        override fun run() = take(change, server)
                    },
                )
            }
        }

    fun start() {
        stopped = false
        CommsMapComponent.getInstance()?.addOnCotEventListener(listener)
    }

    fun stop() {
        stopped = true
        CommsMapComponent.getInstance()?.removeOnCotEventListener(listener)
        onChange = null
    }

    // On the map's thread: a notice from a server ODMain is not configured for is ignored; a malformed one is counted.
    private fun take(
        change: FeedChange?,
        server: String,
    ) {
        if (stopped) return
        val configured =
            CotMapComponent
                .getInstance()
                ?.servers
                .orEmpty()
                .any { it?.connectString == server }
        if (!configured) return
        if (change == null) return refused()
        onChange?.invoke(change, server, System.currentTimeMillis())
    }

    // One AUDIT line a minute at most, with the count since the last: a flood of forgeries never floods the log.
    private fun refused() {
        refused++
        val now = SystemClock.elapsedRealtime()
        if (saidAt != 0L && now - saidAt < AUDIT_MS) return
        log.audit("refused $refused malformed feed change notices")
        refused = 0
        saidAt = now
    }

    // ATAK's detail as `:core` reads it, bounded: at most [MAX_DEPTH] levels and [MAX_NODES] elements, and one more
    // child than `:core` takes on a level, so a flood is seen and refused. Only the notice's own containers are walked,
    // and only the attributes and texts `:core` reads are copied.
    private class Copy {
        var over = false
        private var nodes = 0

        fun of(
            detail: CotDetail,
            depth: Int,
        ): Element? {
            if (++nodes > MAX_NODES) over = true
            val name = detail.elementName?.takeIf { it.length <= MAX_NAME } ?: return null
            if (over) return null
            val walk = depth < MAX_DEPTH && name in CONTAINERS
            val count = if (walk) minOf(detail.childCount(), FeedChanges.MAX_CHILDREN + 1) else 0
            val children = (0 until count).mapNotNull { i -> detail.getChild(i)?.let { of(it, depth + 1) } }
            val attributes = ATTRIBUTES.mapNotNull { key -> detail.getAttribute(key)?.takeIf { it.length <= MAX_VALUE }?.let { key to it } }
            val text = detail.innerText?.takeIf { name in TEXTS && it.length <= MAX_VALUE }
            return Element(name, attributes.toMap(), text, children)
        }
    }

    private companion object {
        const val SERVER_FROM = "serverFrom" // ATAK's own: the stream an event came in on
        const val MAX_SERVER = 256
        const val AUDIT_MS = 60_000L
        const val MAX_DEPTH = 4
        const val MAX_NODES = 1_024
        const val MAX_NAME = 64
        const val MAX_VALUE = 256
        val CONTAINERS = setOf("detail", "mission", "MissionChanges", "MissionChange")
        val ATTRIBUTES = listOf("type", "tool", "name", "authorUid", "callsign")
        val TEXTS = setOf("type", "contentUid", "creatorUid", "missionName")
    }
}
