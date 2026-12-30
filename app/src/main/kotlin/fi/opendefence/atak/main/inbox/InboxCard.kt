package fi.opendefence.atak.main.inbox

import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.PointMapItem
import com.atakmap.coremap.maps.coords.GeoPoint
import com.atakmap.map.CameraController
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.inbox.CardDescription
import fi.opendefence.atak.main.core.inbox.FeedState
import fi.opendefence.atak.main.core.inbox.InboxPost
import fi.opendefence.atak.main.core.inbox.ItemCard
import fi.opendefence.atak.main.core.inbox.MapArea
import fi.opendefence.atak.main.core.inbox.MapFit
import fi.opendefence.atak.main.core.inbox.MineKind
import fi.opendefence.atak.main.core.inbox.MineNotice
import fi.opendefence.atak.main.core.inbox.Notice
import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.inbox.ReceivedRow
import fi.opendefence.atak.main.core.inbox.Report
import fi.opendefence.atak.main.core.inbox.Standing
import fi.opendefence.atak.main.core.inbox.Unread
import fi.opendefence.atak.main.core.inbox.UnreadOrder
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.relevance.LabelStatus
import fi.opendefence.atak.main.handoff.Handoffs
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MapDock
import fi.opendefence.atak.main.marker.MapFly
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.send.DataSyncFeeds
import com.atakmap.android.maps.Shape as MapShape

/**
 * The card at the bottom of the map after a row, tile, timeline change or banner tap, for an item of any kind: its
 * row's words, its name in up to two lines broken after its date-time group ([ItemCard.title]), its arrow and distance
 * at the end of its name's line, a Received item's source, what became of it and when; who wrote it, on a small line of
 * its own, and who sent it, first added it to its feed and changed it last; its description, the DTG muted,
 * [ItemCard.LINES] lines until a tap shows all, plain text with no links; and the feed history this phone holds of it,
 * which opens that timeline at it. Where the card would not fit the map, who wrote it joins the caption's end where the
 * caption still shows whole, then the caption gives up whole lines, never the name's date-time group: the name shows
 * whole in every step, no line is cut through and who wrote it always shows; what is under them scrolls
 * under its ✕, ending at a whole line with its scroll bar showing, and its chips stay. Once the card is in place, as
 * tall as it stays with a family plugin's action, the map flies to the item and zooms so it, or its whole shape, fills
 * a sensible part of the map clear of the card, a marker kept a margin inside it ([MapFit]); one only my feeds' history
 * holds by where that history last put it, and Locate flies back there, each time marking the place for a few
 * seconds ([SpotMark]); one gone leaves the map where it is. An alert's item keeps me in view where I am near it.
 * ‹ Back goes to the view I had before the first jump, Next to the next unread item of any kind ([UnreadOrder]), in
 * fixed places; a chip that does not apply leaves its gap. Below them, a feed item still in its feed offers Data Sync's
 * timeline at it, where Data Sync is loaded, never on developer ATAK. It stays until ✕, Back, Next or another fly,
 * never closing on a pan, a map tap or a timeout, and ignores taps for its first half second after it appears or
 * changes. A family plugin's action on the mark gets the row below, or on a short map, as on its side, the place in the
 * chips' row Locate would take, which never applies to a live mark; and FOR YOU's mark removed here only offers
 * Remove from HQ too. ODMain never opens ATAK's radial menu, and the camera only moves: draw mode and the pen stay
 * armed. Words from the network pass NetText.
 */
internal class InboxCard(
    private val context: Context,
    private val engine: MarkerEngine,
    private val settings: Settings,
    private val watcher: SightingWatcher,
    private val text: InboxText,
    private val handoffs: Handoffs?,
    /** Data Sync's timeline of [feed] on the TAK [server] if known, at the item [item], once ODMain's sheets and this card close. */
    private val dataSync: (feed: String, server: String?, item: String?) -> Unit,
    /** Next stepped to the unread item [key]: it opens as a tapped row does, so a source's post hands control back. */
    private val opened: (key: String) -> Unit,
    /** The history row was tapped: my feed [guid]'s timeline, at the item [uid]. */
    private val history: (guid: String, uid: String) -> Unit,
) {
    private val look = engine.look
    private val dock = engine.dock
    private val fly = MapFly(look)
    private var key: String? = null
    private var from: FeedState? = null // the timeline the card was opened from
    private var view: Parts? = null
    private var shownAt = 0L
    private var whole = false // the description shown whole
    private var spot: SpotMark? = null // the brief mark at the place of an item not on the map

    // Where the camera was before the first jump, its centre and resolution in metres per pixel, so Back after several
    // Nexts still goes home.
    private var home: Pair<GeoPoint, Double>? = null

    /** Sends a delete to the role phones that keep a mark of mine removed here only; whether it went. */
    var removeFromRoles: ((String) -> Boolean)? = null

    /** Takes back a request of mine that waits for a TAK server, by its id; whether it did. */
    var cancelRequest: ((String) -> Boolean)? = null

    /** Whether the request [id] of mine waits for a TAK server. */
    var requestWaits: ((String) -> Boolean)? = null

    /** Whether the feed did not confirm the request [id] of mine: its row says so, and the card offers Try again. */
    var requestUnconfirmed: ((String) -> Boolean)? = null

    /** Sends the request [id] of mine again, the carrier only; whether it went. */
    var retryRequest: ((String) -> Boolean)? = null

    private class Parts(
        val card: View,
        val top: View,
        val words: View,
        val row: Look.ItemRow,
        val more: LinearLayout,
        val next: Button,
        val where: Button,
        val third: FrameLayout,
        val dataSync: View,
        val actions: LinearLayout,
    ) {
        var extras: Extras? = null // what [more] shows
        var place: Point? = null // where Locate pans
        var feed: String? = null // the feed Data Sync's timeline opens at
        var entry: Unread? = null // what it shows
        var name: String = "" // its whole name
        var status: String = "" // the caption's own words: what became of it and when
        var by: String? = null // who wrote it
        var form = Form.FULL // how its row's words go
        var most = CAPTION_LINES // the most lines its caption may take: ODMain's own sentence wraps further
        var lines = CAPTION_LINES // the caption's most lines now
    }

    // How the row's words go, fullest first: who wrote it on a line of its own, else [inline] at the caption's end. The
    // name is always whole, in up to two lines broken after its date-time group.
    private enum class Form(
        val inline: Boolean,
    ) {
        FULL(false),
        JOINED(true),
        LEAST(false),
    }

    // The card's column. Where the map leaves too little room for its row's words, they take the next [Form], measured
    // again, until they fit, who wrote it at the caption's end only where the caption shows all of it; at the least,
    // who wrote it on one line of its own and the caption giving up whole lines, cut with an ellipsis, all of them
    // where the name needs it ([ItemCard.captionLines]). So no line is ever cut through, and the whole name and who
    // wrote it always show. Once for each room, width and words. What scrolls under the row ends at a whole line too
    // ([whole]).
    private inner class Column(
        context: Context,
    ) : LinearLayout(context) {
        private var fitted: List<Any?>? = null

        override fun onMeasure(
            widthMeasureSpec: Int,
            heightMeasureSpec: Int,
        ) {
            val parts = this@InboxCard.view?.takeIf { it.card === this }
            val top = parts?.top?.layoutParams as? LayoutParams
            top?.height = ViewGroup.LayoutParams.WRAP_CONTENT
            top?.weight = 1f
            val room = MeasureSpec.getSize(heightMeasureSpec).takeIf { MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED }
            val key = listOf(room, MeasureSpec.getSize(widthMeasureSpec), parts?.name, parts?.status, parts?.by, parts?.most)
            if (parts == null || room == null || key == fitted) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            } else {
                // The row's words in the fullest form that fits the room. A joined caption may take a line more, so
                // the measure tells whether it shows whole.
                fitted = key
                val caption = parts.row.caption
                val most = parts.most
                for (form in Form.entries) {
                    words(parts, form, if (form.inline) most + 1 else most)
                    super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                    val over = over(parts, room)
                    if (form == Form.LEAST && over > 0) {
                        words(parts, form, ItemCard.captionLines(minOf(caption.lineCount, most), over, caption.lineHeight))
                        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                    }
                    if (form == Form.LEAST || (over <= 0 && caption.lineCount <= most)) break
                }
            }
            if (parts == null || top == null) return
            val whole = whole(parts) ?: return
            top.height = whole
            top.weight = 0f
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }

        // Where what scrolls under the row would be cut through, as just measured: the height that ends after the last
        // part under the row that shows whole, the row at least. Null where all of it shows, or it already ends so.
        private fun whole(parts: Parts): Int? {
            val shown = parts.top.measuredHeight
            if (parts.words.measuredHeight <= shown) return null
            var keep = parts.row.view.measuredHeight
            for (i in 0 until parts.more.childCount) {
                val child = parts.more.getChildAt(i)
                val margins = child.layoutParams as? MarginLayoutParams
                val tall = child.measuredHeight + (margins?.topMargin ?: 0) + (margins?.bottomMargin ?: 0)
                if (keep + tall > shown) break
                keep += tall
            }
            return keep.takeIf { it < shown }
        }

        // How much taller than its [room] the card is with its row's words whole, as just measured.
        private fun over(
            parts: Parts,
            room: Int,
        ) = measuredHeight - parts.top.measuredHeight + parts.row.view.measuredHeight - room
    }

    // The row's words in [form]: its name; the caption's own words and who wrote it, at its end, the callsign never
    // broken across lines, or on a line of its own; the caption in [lines] lines at most.
    private fun words(
        parts: Parts,
        form: Form,
        lines: Int,
    ) {
        parts.form = form
        parts.lines = lines
        val row = parts.row
        val by = parts.by
        row.title.text = ItemCard.title(parts.name)
        row.title.maxLines = TITLE_LINES
        row.caption.text =
            if (form.inline && by != null) {
                val head = parts.status + SEPARATOR
                SpannableString(head + by.replace(' ', NO_BREAK)).apply {
                    setSpan(ForegroundColorSpan(Look.MUTED), head.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            } else {
                parts.status
            }
        row.caption.maxLines = maxOf(lines, 1)
        row.caption.visibility = if (lines > 0) View.VISIBLE else View.GONE
        row.by.text = by.orEmpty()
        row.by.maxLines = if (form == Form.LEAST) 1 else BY_LINES
        row.by.visibility = if (by != null && !form.inline) View.VISIBLE else View.GONE
    }

    // The most lines [entry]'s caption takes: for an ODMain post, the sentence whole, as many as its row allows; else
    // [CAPTION_LINES].
    private fun captionLines(entry: Unread): Int {
        val own = ((entry as? Unread.Listed)?.row as? Notice)?.takeIf { it.post.source == InboxPost.ODMAIN }
        return if (own != null) text.captionLines(own) else CAPTION_LINES
    }

    // What the card shows under its row's words, built again only when it changes: the description; the feed history
    // it offers; FOR YOU's notice, for Remove from HQ too; the id of a request of mine that waits for a TAK server, for
    // Cancel request; and the id of one the feed did not confirm, for Try again.
    private data class Extras(
        val description: CardDescription?,
        val history: Offer?,
        val notice: MineNotice?,
        val cancel: String?,
        val retry: String?,
    )

    // My feed [guid], named [name], whose timeline holds [changes] changes of the item.
    private data class Offer(
        val guid: String,
        val name: String,
        val changes: Int,
    )

    /**
     * Shows [key]'s card and, once it is in place, flies to its item, keeping the view from before the first jump: what
     * the Inbox holds of it, else what my feeds' history, or the timeline it was opened [from], holds; an alert's,
     * [withMe], with me where I am near it. Nothing for a key none of them holds.
     */
    fun open(
        key: String,
        from: FeedState? = null,
        withMe: Boolean = false,
    ) {
        val map = MapView.getMapView() ?: return
        val received = watcher.received(settings.orbat())
        val entry = find(key, from, received) ?: return
        unmark()
        if (home == null) home = map.centerPoint.get() to map.mapResolution
        if (key != this.key) whole = false
        this.key = key
        this.from = from
        render(entry, received) { fly(entry, withMe) }
    }

    /** Updates the card in place, with [received] Received's rows now: its time, distance and Next; never a tap guard. */
    fun changed(received: List<ReceivedRow>) {
        val key = key ?: return
        val parts = view ?: return
        val entry = find(key, from, received) ?: return stop()
        put(parts, entry, received)
    }

    /** Whether the card is on the map. */
    val showing: Boolean get() = view != null

    fun stop() {
        unmark()
        view?.let { dock.clear(MapDock.Slot.ITEM, it.card) }
        view = null
        key = null
        from = null
        home = null
    }

    // What the Inbox holds of [key], read or not; else the row my feeds' history, or the timeline [from], gives it.
    private fun find(
        key: String,
        from: FeedState?,
        received: List<ReceivedRow>,
    ): Unread? = UnreadOrder.find(key, watcher.inbox, watcher.feeds, received) ?: watcher.held(key, from)?.let { Unread.Received(it) }

    // [action] once the card [parts] is laid out where the dock puts it, at once where it is and nothing was [added]
    // since, unless another card took its place first.
    private fun placed(
        parts: Parts,
        added: Boolean,
        action: () -> Unit,
    ) {
        val card = parts.card
        if (!added && card.isAttachedToWindow && card.height > 0) return action()
        card.viewTreeObserver.addOnGlobalLayoutListener(
            object : ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    if (view === parts && (!card.isAttachedToWindow || card.height == 0)) return
                    card.viewTreeObserver.removeOnGlobalLayoutListener(this)
                    if (view === parts) action()
                }
            },
        )
    }

    // The map flies to the item, a line or an area by all its points, and an alert's, [withMe], with me where I am near
    // it; one only my feeds' history holds, the place it last gave, which it marks. One gone leaves the map where it is.
    private fun fly(
        entry: Unread,
        withMe: Boolean,
    ) {
        if (entry.removed) return
        val there =
            when (entry) {
                is Unread.Listed -> {
                    (entry.row as? Report)?.sighting?.points?.map(::geo) ?: points((entry.row as? Notice)?.post?.target)
                }

                is Unread.Received -> {
                    entry.row.item
                        ?.sighting
                        ?.points
                        ?.map(::geo)
                        ?: points(entry.key).ifEmpty { listOfNotNull(entry.row.where?.let(::geo)) }
                }

                is Unread.ForYou -> {
                    points(entry.key)
                }
            }
        if (there.isEmpty()) return
        go(there, watcher.fix()?.point?.takeIf { withMe })
        view?.place?.let(::mark)
    }

    // The camera to [there], all its points, with [me] kept in view if given.
    private fun go(
        there: List<GeoPoint>,
        me: Point?,
    ) {
        val points = there.filter { it.isValid }.map { Point(it.latitude, it.longitude) }
        place(MapFit.withMe(points, me), MapFit.marks(points, me))
    }

    /** Flies the map to the mark [uid] as an item's card does, with no card: a source's post, once its row is tapped. */
    fun flyTo(uid: String?) {
        val there = points(uid)
        if (there.isNotEmpty()) go(there, null)
    }

    // A brief mark at [place], where an item not on the map last was, in its identity's colour with its symbol: drawn
    // over the map, nothing placed on it.
    private fun mark(place: Point) {
        unmark()
        val map = MapView.getMapView() ?: return
        val host = look.mapHost() ?: return
        val entry = view?.entry
        val colour = entry?.let(text::fill)
        val symbol = entry?.let { text.icon(it, look.dp(SPOT_DP)) }
        spot = SpotMark(context, map, geo(place), colour, symbol).also { it.show(host) }
    }

    private fun unmark() {
        spot?.stop()
        spot = null
    }

    /**
     * Moves the camera only, so [points] fill a sensible part of the map clear of ATAK's toolbar and of the card, if it
     * is on the map: zoomed in on a lone point and its surroundings, a large area shown whole, each point a marker
     * ([MapFit]).
     */
    fun fit(points: List<GeoPoint>) = points.filter { it.isValid }.map { Point(it.latitude, it.longitude) }.let { place(it, it) }

    // The camera to [points], those drawn as markers, [marks], kept a margin inside the room ([MapFit]).
    private fun place(
        points: List<Point>,
        marks: List<Point>,
    ) {
        val map = MapView.getMapView() ?: return
        val room = fly.room(map) ?: return
        val card = view?.card?.takeIf { it.isAttachedToWindow && it.height > 0 }?.let { area(it, map) }
        fly.go(map, MapFit.camera(points, room.open, card, room.focus, room.rotation, room.clear, marks))
    }

    // Where [v] is on the [map], in pixels from the map's top-left corner.
    private fun area(
        v: View,
        map: MapView,
    ): MapArea {
        val at = IntArray(2).also(v::getLocationInWindow)
        val origin = IntArray(2).also(map::getLocationInWindow)
        val left = (at[0] - origin[0]).toFloat()
        val top = (at[1] - origin[1]).toFloat()
        return MapArea(left, top, left + v.width, top + v.height)
    }

    // The points of the item [uid] on the map; none when it is not there.
    private fun points(uid: String?): List<GeoPoint> =
        when (val item = uid?.let { MapView.getMapView()?.rootGroup?.deepFindUID(it) }) {
            is PointMapItem -> listOfNotNull(item.point)
            is MapShape -> item.points?.toList().orEmpty()
            else -> emptyList()
        }

    private fun geo(p: Point) = GeoPoint(p.lat, p.lon)

    // [entry]'s card, in place of any other; then [placed], once it is laid out as it stays, a family plugin's action
    // and all.
    private fun render(
        entry: Unread,
        received: List<ReceivedRow>,
        placed: () -> Unit,
    ) {
        view?.let { dock.clear(MapDock.Slot.ITEM, it.card) }
        val item = look.itemRow(text.icon(entry, look.dp(ICON_DP)), null, besideTitle = true) {}
        item.view.isClickable = false
        item.view.background = null
        // Within the card's own padding: no row's height or padding of its own, and no read dot.
        item.view.minimumHeight = 0
        item.view.setPadding(look.dp(ROW_START_DP), 0, look.dp(ROW_END_DP), 0)
        item.dot.visibility = View.GONE
        val close = look.cross(guard(::stop), Look.Kind.PLAIN)
        val more = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        // The row's words clear of the ✕, then what is under them, scrolling under the ✕ where the map lacks room.
        val words =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                val clear = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                addView(item.view, clear.apply { marginEnd = look.dp(CLOSE_DP) })
                addView(more)
            }
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val corner = FrameLayout.LayoutParams(wrap, wrap, Gravity.TOP or Gravity.END)
        val top =
            FrameLayout(context).apply {
                addView(
                    ScrollView(context).apply {
                        isScrollbarFadingEnabled = false // where more scrolls under the row, its bar says so
                        addView(words)
                    },
                )
                addView(close, corner)
            }
        // As tall as what it holds, less what the map lacks: the chips stay.
        val fit = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        val next = look.chip("", guard(::next))
        val back = look.chip(context.getString(R.string.inbox_back), guard(::back))
        val where = look.chip(context.getString(R.string.timeline_show_where), guard(::showWhere)).apply { visibility = View.INVISIBLE }
        val third = FrameLayout(context).apply { addView(where) }
        val chips =
            look.grid(
                listOf(back, FrameLayout(context).apply { addView(next) }, third),
                CHIPS,
            )
        val dataSync = look.chip(context.getString(R.string.inbox_card_data_sync), guard(::openDataSync)).apply { visibility = View.GONE }
        val actions = LinearLayout(context)
        val card =
            Column(context).apply {
                orientation = LinearLayout.VERTICAL
                background = look.card()
                val pad = look.dp(8)
                setPadding(pad, pad, pad, pad)
                addView(top, fit)
                addView(chips)
                addView(dataSync, look.rowParams())
                addView(actions)
            }
        val parts = Parts(card, top, words, item, more, next, where, third, dataSync, actions)
        view = parts
        put(parts, entry, received)
        shownAt = SystemClock.uptimeMillis()
        dock.show(MapDock.Slot.ITEM, card, wide = true)
        // After the sheet's dismissal has gone through: a family plugin offers nothing while an ODMain sheet is up.
        // Only then is the card as tall as it stays, so the fly fits the room it leaves.
        MapView.getMapView()?.post(
            object : Runnable {
                override fun run() {
                    if (view === parts) placed(parts, offer(parts, entry), placed)
                }
            },
        )
    }

    private fun put(
        parts: Parts,
        entry: Unread,
        received: List<ReceivedRow>,
    ) {
        val now = System.currentTimeMillis()
        val orbat = settings.orbat()
        parts.entry = entry
        val row = (entry as? Unread.Received)?.row
        if (row != null) text.card(parts.row, row, now, orbat) else text.fill(parts.row, entry, now, orbat)
        // Who wrote it, muted, on a line of its own under the caption, or at its end where the map is short.
        parts.name =
            parts.row.title.text
                .toString()
        parts.status =
            parts.row.caption.text
                .toString()
        parts.by = by(entry, received, orbat)
        val most = captionLines(entry)
        if (most != parts.most) {
            parts.most = most
            parts.lines = most
        }
        words(parts, parts.form, parts.lines)
        val extras = extras(entry)
        if (extras != parts.extras) {
            parts.extras = extras
            more(parts.more, extras)
            shownAt = SystemClock.uptimeMillis()
        }
        parts.place = row?.takeUnless { entry.removed }?.let(text::where)
        show(parts.where, parts.place != null)
        // Not for an item gone from its feed, nor for FOR YOU's mark removed. Received's row may name the feed a notice
        // took its item out of: the chip asks whether it is in that feed now.
        val gone = entry.removed || (entry is Unread.ForYou && entry.notice.kind != MineKind.CHANGED)
        val inFeed = if (entry is Unread.Received) (watcher.tags.status(entry.key) as? LabelStatus.InFeed)?.feed else feed(entry)
        parts.feed = inFeed?.takeIf { !gone && DataSyncFeeds.loaded() }
        val dataSync = if (parts.feed != null) View.VISIBLE else View.GONE
        if (parts.dataSync.visibility != dataSync) {
            parts.dataSync.visibility = dataSync
            shownAt = SystemClock.uptimeMillis()
            dock.show(MapDock.Slot.ITEM, parts.card, wide = true) // taller or shorter: the dock places it again
        }
        // A removed item offers Back only.
        val left = if (entry.removed) 0 else unread(received).count { it.key != key }
        parts.next.text = context.getString(R.string.inbox_next, left)
        show(parts.next, left > 0)
    }

    // [chip] shown, or its place kept; a change restarts the tap guard.
    private fun show(
        chip: View,
        shown: Boolean,
    ) {
        val visibility = if (shown) View.VISIBLE else View.INVISIBLE
        if (chip.visibility == visibility) return
        chip.visibility = visibility
        shownAt = SystemClock.uptimeMillis()
    }

    // Who wrote [entry] ([InboxText.byLine]): a row of Received's author and unit; for a band's report, its row of
    // Received's author, the report naming its unit; none for a post, nor for FOR YOU, whose caption names who did it.
    private fun by(
        entry: Unread,
        received: List<ReceivedRow>,
        orbat: Orbat,
    ): String? =
        when (entry) {
            is Unread.Received -> {
                text.byLine(
                    entry.row.author,
                    entry.row.unit
                        ?.let(orbat::unit)
                        ?.let(orbat::label),
                )
            }

            is Unread.Listed -> {
                received.firstOrNull { it.key == entry.key }?.let { text.byLine(it.author, null) }
            }

            is Unread.ForYou -> {
                null
            }
        }

    // What [entry]'s card shows under its row: the description its map item carries; the feed history of it this phone
    // holds, the feed its row names first; and FOR YOU's notice. A post has neither description nor history.
    private fun extras(entry: Unread): Extras {
        val post = (entry as? Unread.Listed)?.row is Notice
        val item =
            MapView
                .getMapView()
                ?.rootGroup
                ?.deepFindUID(entry.key)
                .takeUnless { post }
        val history =
            ItemCard.history(entry.key, watcher.history.feeds, feed(entry))?.takeUnless { post }?.let { (state, n) ->
                Offer(state.feed.guid, state.feed.name, n)
            }
        val notice = (entry as? Unread.ForYou)?.notice
        val request =
            ((entry as? Unread.Listed)?.row as? Notice)
                ?.post
                ?.takeIf { it.source == InboxPost.ODMAIN }
                ?.id
        return Extras(
            item?.let { ItemCard.description(it.remarks, it.title) },
            history,
            notice,
            request?.takeIf { requestWaits?.invoke(it) == true },
            request?.takeIf { requestUnconfirmed?.invoke(it) == true },
        )
    }

    // The feed [entry] is in, as its row, its tag or FOR YOU's notice names it; none for a post.
    private fun feed(entry: Unread): String? =
        when (entry) {
            is Unread.Received -> entry.row.feed
            is Unread.Listed -> watcher.tags[entry.key]?.takeIf { !it.removed && entry.row !is Notice }?.feed
            is Unread.ForYou -> entry.notice.feed
        }

    // Data Sync's timeline at the card's item, in its feed, on the server of the timeline the card was opened from.
    private fun openDataSync() {
        val key = key ?: return
        val feed = view?.feed ?: return
        dataSync(feed, from?.feed?.takeIf { it.name == feed }?.server, key)
    }

    // [extras] in [box], in place of what it showed.
    private fun more(
        box: LinearLayout,
        extras: Extras,
    ) {
        box.removeAllViews()
        extras.description?.let { description(box, it) }
        extras.history?.let { (guid, name, n) ->
            val words = context.resources.getQuantityString(R.plurals.inbox_card_history, n, name, n)
            val glyph = context.getDrawable(R.drawable.ic_timeline)
            val chip = look.chip(words, guard { key?.let { history(guid, it) } }, Look.Kind.QUIET, glyph = glyph)
            box.addView(chip, look.rowParams())
        }
        extras.notice?.let { text.removeChip(it, removeFromRoles, ::guard) }?.let { box.addView(it, look.rowParams()) }
        extras.cancel?.let { id ->
            val words = context.getString(R.string.inbox_request_cancel)
            val chip = look.chip(words, guard { if (cancelRequest?.invoke(id) == true) stop() }, Look.Kind.DESTRUCTIVE)
            box.addView(chip, look.rowParams())
        }
        // The sentence is the row's own caption, above: the card says it too, and only the action is new.
        extras.retry?.let { id ->
            val chip = look.chip(context.getString(R.string.try_again), guard { retryRequest?.invoke(id) }, Look.Kind.STRONG)
            box.addView(chip, look.rowParams())
        }
    }

    // The DTG, muted, then the text, plain, [ItemCard.LINES] lines with an ellipsis until a tap shows all, and again;
    // text NetText refuses, a muted line that says it is not shown.
    private fun description(
        box: LinearLayout,
        d: CardDescription,
    ) {
        d.dtg?.let { box.addView(look.caption(it), look.rowParams()) }
        if (d.refused) box.addView(look.caption(context.getString(R.string.inbox_card_description_hidden)), look.rowParams())
        val words = d.text ?: return
        val shown =
            look.line(DESCRIPTION_SP, Color.WHITE, text = words, rows = if (whole) Int.MAX_VALUE else ItemCard.LINES).apply {
                val pad = look.dp(SIDE_PAD_DP)
                setPadding(pad, 0, pad, 0)
            }
        val toggle =
            guard {
                whole = !whole
                shown.maxLines = if (whole) Int.MAX_VALUE else ItemCard.LINES
            }
        shown.setOnClickListener(
            object : View.OnClickListener {
                override fun onClick(v: View) = toggle()
            },
        )
        box.addView(shown, look.rowParams().apply { if (d.dtg != null) topMargin = 0 })
    }

    // Locate: the place my feeds' history last gave an item the map does not have, flown to and marked; nothing is
    // placed.
    private fun showWhere() {
        val place = view?.place ?: return
        fit(listOf(geo(place)))
        mark(place)
    }

    // Every unread item of any kind, close enemies first, then the newest: what Next steps through.
    private fun unread(received: List<ReceivedRow>): List<Unread> = UnreadOrder.unread(watcher.inbox, watcher.feeds, received)

    // A family plugin's action on a live enemy mark, as its offer names it; two or more open the chooser. Whether one
    // was added.
    private fun offer(
        parts: Parts,
        entry: Unread,
    ): Boolean {
        val handoffs = handoffs ?: return false
        val uid = ((entry as? Unread.Listed)?.row as? Report)?.takeIf { it.standing == Standing.LIVE }?.key ?: return false
        val item = MapView.getMapView()?.rootGroup?.deepFindUID(uid) ?: return false
        val offers = handoffs.offersFor(item)
        if (offers.isEmpty()) return false
        val label = if (offers.size == 1) handoffs.label(offers[0]) else context.getString(R.string.handoff_request)
        val chip = look.chip(label, guard { handoffs.tapped(uid, offers) }, glyph = context.getDrawable(R.drawable.ic_handoff))
        // On a short map, as on its side, in the chips' row, in Locate's place: never shown for a live mark.
        val map = MapView.getMapView()
        if (map != null && map.width > map.height) {
            val cell = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            parts.third.addView(chip, cell)
        } else {
            parts.actions.addView(chip, look.rowParams())
        }
        shownAt = SystemClock.uptimeMillis()
        dock.show(MapDock.Slot.ITEM, parts.card, wide = true) // taller: the dock places it again
        return true
    }

    private fun next() {
        val next = unread(watcher.received(settings.orbat())).firstOrNull { it.key != key }?.key ?: return
        opened(next)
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
        const val SPOT_DP = 24 // the symbol in the spot's ring
        const val CLOSE_DP = 44 // the ✕, which the row's words keep clear of
        const val CHIPS = 3
        const val TITLE_LINES = 2 // its whole name, as long as it is
        const val CAPTION_LINES = 3 // what became of it and when
        const val BY_LINES = 2 // who wrote it
        const val ROW_START_DP = 8
        const val ROW_END_DP = 12
        const val SEPARATOR = ", "
        const val NO_BREAK = '\u00A0'
        const val DESCRIPTION_SP = 15f
        const val SIDE_PAD_DP = 12 // a caption's, so the text lines up with its DTG
    }
}
