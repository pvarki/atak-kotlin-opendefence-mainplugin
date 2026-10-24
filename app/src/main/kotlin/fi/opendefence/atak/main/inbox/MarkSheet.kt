package fi.opendefence.atak.main.inbox

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import com.atakmap.coremap.conversions.CoordinateFormat
import com.atakmap.coremap.conversions.CoordinateFormatUtilities
import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.inbox.Compass
import fi.opendefence.atak.main.core.inbox.FeedState
import fi.opendefence.atak.main.core.inbox.ItemCard
import fi.opendefence.atak.main.core.inbox.Locator
import fi.opendefence.atak.main.core.inbox.MarkBy
import fi.opendefence.atak.main.core.inbox.MarkDetails
import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.inbox.ReceivedRow
import fi.opendefence.atak.main.core.inbox.Report
import fi.opendefence.atak.main.core.inbox.Shape
import fi.opendefence.atak.main.core.inbox.Sighting
import fi.opendefence.atak.main.core.inbox.Unread
import fi.opendefence.atak.main.core.inbox.UnreadOrder
import fi.opendefence.atak.main.core.inbox.Whereabouts
import fi.opendefence.atak.main.marker.Look

/** A Timelines mark's item, as its details need it. */
internal class MarkItem(
    /** The item's uid. */
    val uid: String,
    /** Its whole name, its date-time group and all. */
    val title: String,
    /** Its symbol, a picture of its own. */
    val icon: Drawable?,
    /** What became of it, the change the mark stands for. */
    val became: Became,
    /** That change in words, when it was too: "Changed ×3 · today 14:49". */
    val change: String,
    /** When that change was, epoch milliseconds. */
    val at: Long,
    /** Its lane's name: its feed's, or Direct. */
    val source: String,
    /** The feed timeline it came from, if any: the card's too. */
    val state: FeedState?,
    /** The newest place its feed's history gives, if any. */
    val where: Point?,
    /** Who sent it, as the seen log keeps it, for what came directly. */
    val sender: String?,
    /** Whether its card shows something: it is on the map, or its history gives a place. */
    val opens: Boolean,
)

/**
 * A Timelines mark's details, on a sheet over Timelines, which stay as they were under it until it closes by ✕, Back or
 * a pull down: the item's symbol and whole name, its lane and what the mark's change was and when, the day and time on
 * one line; who added it, as its pill says; when it was observed, where that says more; its MGRS, and how far and which
 * way it is from me; its status in the card's words; and a small picture of where it is ([LocatorView]), where it shows
 * something to read ([Locator.shows]). Close and go to, blue, where it has a place to go to and is not removed:
 * Timelines and the details close, the map flies to it and zooms in, and its card opens. Upright the picture is a small
 * square beside the facts, each fact's name over its words; on its side, the picture is wider, on the left, each fact's
 * name before its words. Words from the network pass NetText and are plain text.
 */
internal class MarkSheet(
    private val context: Context,
    private val look: Look,
    private val settings: Settings,
    private val watcher: SightingWatcher,
    private val text: InboxText,
) {
    private var sheet: Dialog? = null

    /**
     * [item]'s details over Timelines, its times worded by [stamp]; Close and go to runs [go]. One at a time: another
     * replaces it.
     */
    fun show(
        item: MarkItem,
        stamp: (Long) -> String,
        go: () -> Unit,
    ) {
        sheet?.dismiss()
        val received = watcher.received(settings.orbat())
        val entry = find(item, received)
        val now = System.currentTimeMillis()
        val removed = item.became == Became.REMOVED
        val sighting = sighting(entry)
        val me = watcher.fix()?.point
        val shapes = listOf(sighting?.shape, watcher.shape(item.uid), item.where?.let { Shape(listOf(it)) })
        val details =
            MarkDetails.of(
                item.at,
                removed,
                sighting?.observedAt,
                watcher.author(item.uid, item.state, received),
                item.sender,
                shapes,
                me,
                item.opens && entry != null,
            )
        val facts = facts(details, entry?.let { text.status(it, now, settings.orbat()) }, stamp)
        val drawn = shapes.firstOrNull { it?.valid == true }?.takeIf { Locator.shows(it, me) }
        val picture = details.place?.let { place -> drawn?.let { picture(item, it, place, me, removed) } }
        val columns = LinearLayout(context).apply { isBaselineAligned = false }
        arrange(columns, facts, picture, look.wide(WIDTH_DP, WIDE_DP))
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(columns, look.rowParams())
            }
        val foot =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                if (details.goes) {
                    val button = look.chip(context.getString(R.string.mark_go), go, Look.Kind.STRONG)
                    addView(button, look.rowParams())
                }
            }
        lateinit var dialog: Dialog
        dialog =
            look.sheet(
                look.pinned(body, foot),
                WIDTH_DP,
                wideDp = WIDE_DP,
                top = header(item),
                onTurn = { arrange(columns, facts, picture, look.wide(WIDTH_DP, WIDE_DP)) },
            ) { if (sheet === dialog) sheet = null }
        look.retitle(dialog, null) // the item's row has the title's room
        sheet = dialog
    }

    fun stop() {
        sheet?.dismiss()
    }

    // The facts, each on its line: who added it, when it was observed, where it is and how far and which way from me,
    // and its [status].
    private fun facts(
        details: MarkDetails,
        status: String?,
        stamp: (Long) -> String,
    ): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            details.by?.let { addView(fact(R.string.mark_by, by(it)), factParams()) }
            details.observed?.let { addView(fact(R.string.mark_observed, stamp(it)), factParams()) }
            addView(fact(R.string.mark_where, where(details.place)), factParams())
            details.place?.let { addView(fact(R.string.mark_from_you, fromMe(it)), factParams()) }
            status?.let { addView(fact(R.string.mark_status, sentence(it)), factParams()) }
        }

    // What the Inbox holds of the item, as its card finds it: a list's row, else what my feeds' history, or the
    // timeline the mark is on, holds of it.
    private fun find(
        item: MarkItem,
        received: List<ReceivedRow>,
    ): Unread? =
        UnreadOrder.find(item.uid, watcher.inbox, watcher.feeds, received)
            ?: watcher.held(item.uid, item.state)?.let { Unread.Received(it) }

    // The copy the Inbox holds of [entry], a report's or a row of Received's.
    private fun sighting(entry: Unread?): Sighting? =
        when (entry) {
            is Unread.Listed -> (entry.row as? Report)?.sighting
            is Unread.Received -> entry.row.item?.sighting
            is Unread.ForYou, null -> null
        }

    // The header: the item's symbol, its whole name in up to two lines, broken after its date-time group, and under it,
    // muted, its lane and the change.
    private fun header(item: MarkItem): View {
        val icon =
            ImageView(context).apply {
                setImageDrawable(item.icon)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
            }
        val words =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(look.line(TITLE_SP, Color.WHITE, Look.MEDIUM, ItemCard.title(item.title), TITLE_LINES))
                addView(look.line(CAPTION_SP, Look.MUTED, null, listOf(item.source, item.change).joinToString(SEPARATOR), CAPTION_LINES))
            }
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(look.dp(SIDE_DP), 0, 0, 0)
            if (item.icon != null) addView(icon, LinearLayout.LayoutParams(look.dp(ICON_DP), look.dp(ICON_DP)))
            addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = look.dp(SIDE_DP) })
        }
    }

    // The small picture of where [shape], the item's, is from [me], named for TalkBack by how far and which way, its
    // [place]; the symbol a picture of its own.
    private fun picture(
        item: MarkItem,
        shape: Shape,
        place: Whereabouts,
        me: Point?,
        removed: Boolean,
    ): View {
        val icon = item.icon?.constantState?.newDrawable(context.resources)
        val colour = text.colour(item.uid)
        return LocatorView(context, shape, me, icon, colour, removed, context.getString(R.string.mark_north), text::ring).apply {
            contentDescription =
                if (place.compass != null) {
                    context.getString(R.string.mark_map, fromMe(place))
                } else {
                    context.getString(R.string.mark_map_alone)
                }
        }
    }

    // The [facts] and the [picture], if any, in [columns]: upright, the facts with each name over its words and the
    // picture a small square on their right; [wide], the picture wider on the left and each name before its words; with
    // no picture, the facts alone, each name before its words.
    private fun arrange(
        columns: LinearLayout,
        facts: LinearLayout,
        picture: View?,
        wide: Boolean,
    ) {
        columns.removeAllViews()
        val stacked = picture != null && !wide
        for (i in 0 until facts.childCount) stack(facts.getChildAt(i) as LinearLayout, stacked)
        val grow = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        when {
            picture == null -> {
                columns.addView(facts, grow)
            }

            wide -> {
                columns.addView(picture, LinearLayout.LayoutParams(0, look.dp(WIDE_PICTURE_DP), 1f))
                columns.addView(facts, grow.apply { marginStart = look.dp(GAP_DP) })
            }

            else -> {
                columns.addView(facts, grow)
                val square = look.dp(PICTURE_DP)
                columns.addView(picture, LinearLayout.LayoutParams(square, square).apply { marginStart = look.dp(GAP_DP) })
            }
        }
    }

    // One fact: its name, muted, then its words.
    private fun fact(
        name: Int,
        words: String,
    ): LinearLayout =
        LinearLayout(context).apply {
            addView(look.line(KEY_SP, Look.MUTED, null, context.getString(name)))
            addView(look.line(VALUE_SP, Color.WHITE, null, words, VALUE_LINES))
            setPadding(look.dp(SIDE_DP), 0, look.dp(SIDE_DP), 0)
        }

    // [fact]'s name over its words, [stacked], or before them in a column of its own.
    private fun stack(
        fact: LinearLayout,
        stacked: Boolean,
    ) {
        fact.orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        fact.getChildAt(0).layoutParams =
            LinearLayout.LayoutParams(if (stacked) ViewGroup.LayoutParams.MATCH_PARENT else look.dp(KEY_DP), wrap)
        fact.getChildAt(1).layoutParams =
            if (stacked) LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, wrap) else LinearLayout.LayoutParams(0, wrap, 1f)
    }

    private fun factParams() =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = look.dp(FACT_GAP_DP)
        }

    // [words] as a value starts, its first letter a capital: "Not on your map".
    private fun sentence(words: String): String = words.substring(0, 1).uppercase() + words.substring(1)

    // Who added it, as its pill says: you, or their name.
    private fun by(by: MarkBy): String =
        when (by) {
            MarkBy.You -> context.getString(R.string.mark_you)
            is MarkBy.Named -> by.name
        }

    // Its MGRS, ATAK's own; 'Not known' without a place.
    private fun where(place: Whereabouts?): String =
        place?.let { CoordinateFormatUtilities.formatToString(GeoPoint(it.centre.lat, it.centre.lon), CoordinateFormat.MGRS) }
            ?: context.getString(R.string.mark_place_unknown)

    // How far and which way it is from me, "1.4 km NE"; 'Here' on or inside it; 'No position fix' without a fix.
    private fun fromMe(place: Whereabouts): String {
        val metres = place.metres ?: return context.getString(R.string.mark_no_fix)
        val compass = place.compass ?: return context.getString(R.string.inbox_here)
        return context.getString(R.string.mark_distance, text.metres(metres), compass(compass))
    }

    private fun compass(c: Compass): String =
        context.getString(
            when (c) {
                Compass.N -> R.string.compass_n
                Compass.NE -> R.string.compass_ne
                Compass.E -> R.string.compass_e
                Compass.SE -> R.string.compass_se
                Compass.S -> R.string.compass_s
                Compass.SW -> R.string.compass_sw
                Compass.W -> R.string.compass_w
                Compass.NW -> R.string.compass_nw
            },
        )

    private companion object {
        const val WIDTH_DP = Look.ASK_WIDTH_DP
        const val WIDE_DP = 720 // on its side: the picture beside the words, each as wide as the sheet upright
        const val PICTURE_DP = 120 // upright, a small square beside the facts
        const val WIDE_PICTURE_DP = 184
        const val GAP_DP = 12
        const val ICON_DP = 32
        const val SIDE_DP = 4
        const val TITLE_SP = 17f
        const val TITLE_LINES = 2
        const val CAPTION_SP = 14f
        const val CAPTION_LINES = 2
        const val KEY_SP = 14f
        const val KEY_DP = 96
        const val VALUE_SP = 15f
        const val VALUE_LINES = 2
        const val FACT_GAP_DP = 6
        const val SEPARATOR = " · "
    }
}
