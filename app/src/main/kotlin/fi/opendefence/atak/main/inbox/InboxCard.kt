package fi.opendefence.atak.main.inbox

import android.content.Context
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Space
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.PointMapItem
import com.atakmap.android.util.ATAKUtilities
import com.atakmap.coremap.maps.coords.GeoPoint
import com.atakmap.map.CameraController
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.inbox.Notice
import fi.opendefence.atak.main.core.inbox.Report
import fi.opendefence.atak.main.core.inbox.Row
import fi.opendefence.atak.main.core.inbox.Standing
import fi.opendefence.atak.main.handoff.Handoffs
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MapDock
import fi.opendefence.atak.main.marker.MarkerEngine
import com.atakmap.android.maps.Shape as MapShape

/**
 * The card at the bottom of the map after a row or banner tap: the map fits me and the item, and the card offers
 * ‹ Back to the view I had and Next to the next unread item, in fixed places; a chip that does not apply leaves its gap.
 * It stays until ✕, Back, Next or another fly, never closing on a pan, a map tap or a timeout, and ignores taps for its
 * first half second after it appears or changes. A family plugin's action on the mark gets the row below. ODMain never
 * opens ATAK's radial menu, and the camera only moves: draw mode and the pen stay armed.
 */
internal class InboxCard(
    private val context: Context,
    private val engine: MarkerEngine,
    private val settings: Settings,
    private val watcher: SightingWatcher,
    private val text: InboxText,
    private val handoffs: Handoffs?,
) {
    private val look = engine.look
    private val dock = engine.dock
    private var key: String? = null
    private var view: Parts? = null
    private var shownAt = 0L

    // Where the camera was before the first jump, its centre and resolution in metres per pixel, so Back after several
    // Nexts still goes home.
    private var home: Pair<GeoPoint, Double>? = null

    private class Parts(
        val card: View,
        val row: Look.ItemRow,
        val next: Button,
        val actions: LinearLayout,
    )

    /** Flies to [key]'s item, keeping the view from before the first jump, and shows its card. */
    fun open(key: String) {
        val map = MapView.getMapView() ?: return
        val row = find(key) ?: return
        if (home == null) home = map.centerPoint.get() to map.mapResolution
        this.key = key
        fly(row)
        render(row)
    }

    /** Updates the card in place: its age, distance and Next; never a tap guard for that. */
    fun changed() {
        val key = key ?: return
        val parts = view ?: return
        val row = find(key) ?: return stop()
        put(parts, row)
    }

    fun stop() {
        view?.let { dock.clear(MapDock.Slot.ITEM, it.card) }
        view = null
        key = null
        home = null
    }

    // Any row held, also one listed only in a sector's list: beyond every band, it still flies.
    private fun find(key: String): Row? = watcher.inbox.find(key)

    // The map fits me and the item, a line or an area by all its points; a lone point is centred.
    private fun fly(row: Row) {
        val me = watcher.fix()?.let { GeoPoint(it.lat, it.lon) }
        val item =
            when (row) {
                is Report -> row.sighting.points.map { GeoPoint(it.lat, it.lon) }
                is Notice -> target(row)
            }
        fit(item + listOfNotNull(me))
    }

    /** Flies to the item [uid] on the map, with me, without a card: a row of FROM FEEDS or FOR YOU. */
    fun flyTo(uid: String) {
        val points =
            when (val item = MapView.getMapView()?.rootGroup?.deepFindUID(uid)) {
                is PointMapItem -> listOfNotNull(item.point)
                is MapShape -> item.points?.toList().orEmpty()
                else -> return
            }
        fit(points + listOfNotNull(watcher.fix()?.let { GeoPoint(it.lat, it.lon) }))
    }

    /** Moves the camera only, to fit [points] clear of the card and the toolbar; a lone point is centred. */
    fun fit(points: List<GeoPoint>) {
        val map = MapView.getMapView() ?: return
        val valid = points.filter { it.isValid }
        if (valid.isEmpty()) return
        if (valid.size == 1) return CameraController.Programmatic.panTo(map.renderer3, valid[0], true)
        val width = map.width - look.dp(SIDE_DP)
        val height = maxOf(map.height / 3, map.height - look.dp(CARD_ROOM_DP))
        ATAKUtilities.scaleToFit(map, valid.toTypedArray(), width, height)
    }

    // A post's mark, if it names one that is on the map.
    private fun target(n: Notice): List<GeoPoint> {
        val uid = n.post.target ?: return emptyList()
        return when (val item = MapView.getMapView()?.rootGroup?.deepFindUID(uid)) {
            is PointMapItem -> listOfNotNull(item.point)
            is MapShape -> item.points?.toList().orEmpty()
            else -> emptyList()
        }
    }

    private fun render(row: Row) {
        view?.let { dock.clear(MapDock.Slot.ITEM, it.card) }
        val item = look.itemRow(icon(row), null) {}
        item.view.isClickable = false
        item.view.background = null
        val close = look.chip(CROSS, guard(::stop))
        close.contentDescription = context.getString(R.string.close)
        close.minWidth = look.dp(TARGET_DP)
        close.minimumWidth = look.dp(TARGET_DP)
        val top =
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(item.view, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(close)
            }
        val next = look.chip("", guard(::next))
        val back = look.chip(context.getString(R.string.inbox_back), guard(::back))
        val chips = look.grid(listOf(back, FrameLayout(context).apply { addView(next) }, Space(context)), CHIPS)
        val actions = LinearLayout(context)
        val card =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = look.card()
                val pad = look.dp(8)
                setPadding(pad, pad, pad, pad)
                addView(top)
                addView(chips)
                addView(actions)
            }
        val parts = Parts(card, item, next, actions)
        view = parts
        put(parts, row)
        shownAt = SystemClock.uptimeMillis()
        dock.show(MapDock.Slot.ITEM, card, wide = true)
        // After the sheet's dismissal has gone through: a family plugin offers nothing while an ODMain sheet is up.
        MapView.getMapView()?.post(
            object : Runnable {
                override fun run() {
                    if (view === parts) offer(parts, row)
                }
            },
        )
    }

    private fun put(
        parts: Parts,
        row: Row,
    ) {
        text.fill(parts.row, row, System.currentTimeMillis(), settings.orbat())
        // A removed report offers Back only.
        val left = if (row is Report && row.standing == Standing.REMOVED) 0 else others()
        parts.next.text = context.getString(R.string.inbox_next, left)
        val shown = if (left > 0) View.VISIBLE else View.INVISIBLE
        if (parts.next.visibility != shown) {
            parts.next.visibility = shown
            shownAt = SystemClock.uptimeMillis()
        }
    }

    private fun icon(row: Row) =
        when (row) {
            is Report -> text.icon(row.sighting, look.dp(ICON_DP))
            is Notice -> text.icon(row, look.dp(ICON_DP))
        }

    private fun others(): Int = watcher.inbox.unread().count { it.key != key }

    // A family plugin's action on a live enemy mark, as its offer names it; two or more open the chooser.
    private fun offer(
        parts: Parts,
        row: Row,
    ) {
        val handoffs = handoffs ?: return
        val uid = (row as? Report)?.takeIf { it.standing == Standing.LIVE }?.key ?: return
        val item = MapView.getMapView()?.rootGroup?.deepFindUID(uid) ?: return
        val offers = handoffs.offersFor(item)
        if (offers.isEmpty()) return
        val label = if (offers.size == 1) handoffs.label(offers[0]) else context.getString(R.string.handoff_request)
        val glyph = context.getDrawable(R.drawable.ic_handoff)
        val chip =
            look.chip(label, guard { handoffs.tapped(uid, offers) }).apply {
                setCompoundDrawablesRelativeWithIntrinsicBounds(glyph, null, null, null)
                compoundDrawablePadding = look.dp(8)
            }
        parts.actions.addView(chip, look.rowParams())
        shownAt = SystemClock.uptimeMillis()
    }

    private fun next() {
        val next =
            watcher.inbox
                .unread()
                .firstOrNull { it.key != key }
                ?.key ?: return
        watcher.markRead(listOf(next))
        open(next)
    }

    // The exact view I had before the first jump, then the card goes.
    private fun back() {
        val map = MapView.getMapView()
        home?.let { (centre, resolution) ->
            if (map != null) {
                CameraController.Programmatic.panTo(map.renderer3, centre, false)
                CameraController.Programmatic.zoomTo(map.renderer3, resolution, false) // its gsd, not a map scale
            }
        }
        stop()
    }

    // [action], unless the card appeared or changed within [GUARD_MS]: a pan under way cannot hit it.
    private fun guard(action: () -> Unit): () -> Unit =
        {
            if (SystemClock.uptimeMillis() - shownAt >= GUARD_MS) action()
        }

    private companion object {
        const val GUARD_MS = 500L
        const val ICON_DP = 32
        const val TARGET_DP = 44 // gloves
        const val SIDE_DP = 96
        const val CARD_ROOM_DP = 560 // the card and the toolbar, kept clear above and below the fit
        const val CHIPS = 3
        const val CROSS = "✕"
    }
}
