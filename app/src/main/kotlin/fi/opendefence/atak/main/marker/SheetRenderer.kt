package fi.opendefence.atak.main.marker

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Space
import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.item.Activity
import fi.opendefence.atak.main.core.item.MarkUnit
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.symbol.Equipment
import fi.opendefence.atak.main.core.symbol.Geometry
import fi.opendefence.atak.main.core.symbol.Graphic
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.Sizing
import fi.opendefence.atak.main.core.symbol.Status

/** The draft as the marker sheet shows it for one render: the popup's values, copied, for the renderer to read. */
internal class SheetDraft(
    val kind: Kind,
    /** The mark in Edit; null while placing, and in a copy. */
    val edit: Editing?,
    /** The line of the plugin that asked, if one did. */
    val ask: String?,
    val sides: List<Identity>,
    val symbol: MilSymbol,
    val equipment: Equipment?,
    val ownType: String?,
    val graphic: Graphic,
    val graphicStatus: Status,
    val sight: Boolean,
    val colour: Int,
    val activity: Activity?,
    val owner: String?,
    val owning: MarkUnit,
    val orbat: Orbat,
    /** Whether the mark is our own side's. */
    val own: Boolean,
    /** What the mark is called without a name: the unit tile's words. */
    val label: String,
    /** The colour [graphic] is drawn in. */
    val ink: Int?,
    val typedAt: GeoPoint?,
    val moved: GeoPoint?,
    val dtg: String?,
    val remarks: String,
)

/** What a tap on the sheet does: the popup's, one for each control. */
internal class SheetActions(
    val side: (Identity) -> Unit,
    val kind: (Kind) -> Unit,
    val describe: () -> Unit,
    val size: () -> Unit,
    val status: (Status) -> Unit,
    val shapeStatus: (Status) -> Unit,
    val activity: (Activity) -> Unit,
    val sight: () -> Unit,
    val modifiers: () -> Unit,
    val equipment: () -> Unit,
    val symbol: () -> Unit,
    val colour: () -> Unit,
    val unit: () -> Unit,
    val owner: () -> Unit,
    val move: () -> Unit,
    val mgrs: () -> Unit,
    val place: () -> Unit,
    val save: () -> Unit,
    val cancel: () -> Unit,
)

/**
 * Builds the marker sheet's views from the draft: the rows about what the mark is, then those about the symbol, one
 * column upright and side by side in the popup's wide form; Cancel, MGRS and Place below them, or, wide, in the header.
 * Where they do not fit, the rows scroll. The popup keeps the draft and what each tap does ([SheetActions]).
 */
internal class SheetRenderer(
    private val context: Context,
    private val engine: MarkerEngine,
    private val labels: MarkerLabels,
    /** The name field's row, kept across renders, so typing is not lost when something else changes. */
    private val nameRow: LinearLayout,
) {
    private val look = engine.look
    private val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val side = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val columns =
        LinearLayout(context).apply {
            addView(rows)
            addView(side)
        }
    private val foot = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    /** The header's row beside ✕: the first slider while placing, and the buttons on a phone on its side. */
    val top =
        LinearLayout(context).apply {
            isBaselineAligned = false
            gravity = Gravity.CENTER_VERTICAL
        }

    /** The sheet's body. */
    val content = look.pinned(columns, foot)

    private fun clear() {
        rows.removeAllViews()
        side.removeAllViews()
        top.removeAllViews()
        (nameRow.parent as? ViewGroup)?.removeView(nameRow)
    }

    /**
     * [views] in the rows' column, top to bottom. One rule for the gaps: each row is a usual gap under the one above, but
     * for the first ones, which [gaps] gives in pixels, in order.
     */
    private fun stack(
        views: List<View>,
        gaps: List<Int> = emptyList(),
    ) {
        views.forEachIndexed { i, view ->
            rows.addView(view, look.rowParams().apply { gaps.getOrNull(i)?.let { topMargin = it } })
        }
    }

    /** A mark being placed, or a point in Edit. */
    fun mark(
        d: SheetDraft,
        on: SheetActions,
        wide: Boolean,
    ) {
        clear()
        val edit = d.edit
        val symbol = d.symbol
        val sliders =
            listOfNotNull(
                if (d.sides.isNotEmpty()) {
                    val options = d.sides.map { labels.identity(it) to labels.colour(it) }
                    look.segmented(options, d.sides.indexOf(symbol.identity), frames = d.sides.map(labels::frame)) { on.side(d.sides[it]) }
                } else {
                    null
                },
                if (edit == null) {
                    val options = Kind.entries.map { context.getString(it.label) to Look.LIGHT }
                    look.segmented(options, Kind.entries.indexOf(d.kind)) { on.kind(Kind.entries[it]) }
                } else {
                    null
                },
            )
        // While placing there is no title: the first slider goes in the header ([arrange]), and the header's margin below it
        // is part of the first row's gap, so every gap stays as it was. The kind slider is apart from the sides slider
        // above it: a different question, what kind of mark, not whose. Above the marker, as on the map: its name; then
        // its description, after its fixed DTG. The plugin's line, muted, on one line, comes first under the header.
        val lead = sliders.firstOrNull().takeIf { edit == null }
        val line =
            d.ask?.let { asked ->
                look.caption(asked).apply {
                    textSize = LINE_SP
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
            }
        val column =
            listOfNotNull(line) +
                (if (lead != null) sliders.drop(1) else sliders) +
                listOf(nameRow, descriptionRow(context, look, d.dtg, d.remarks, on.describe))
        val gaps =
            if (lead == null) {
                if (d.sides.isNotEmpty()) listOf(0) else emptyList()
            } else {
                val header = (top.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin
                val first = (if (d.sides.isNotEmpty()) look.dp(KIND_GAP_DP) else look.rowParams().topMargin) - header
                if (line != null) listOf(first, look.dp(LINE_GAP_DP)) else listOf(first)
            }
        stack(column, gaps)

        // The size mark sits right above the symbol, as APP-6 draws it: an echelon, or how many on equipment and air.
        val mark = if (symbol.set.sizing == Sizing.COUNT) labels.count(symbol.count) else labels.size(symbol.echelon)
        val size =
            look.pill(mark.ifEmpty { context.getString(R.string.size) }, on.size, muted = mark.isEmpty()).apply {
                // Hidden but kept where the layout must not jump; a position never has one, so no gap.
                visibility =
                    if (d.kind.catalogue != null) {
                        View.GONE
                    } else if (symbol.set.sizing != Sizing.NONE) {
                        View.VISIBLE
                    } else {
                        View.INVISIBLE
                    }
            }
        side.addView(size, look.rowParams(wrap = true).apply { gravity = Gravity.CENTER_HORIZONTAL })

        val middle =
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                isBaselineAligned = false // tiles and buttons line up by their boxes, not their text
            }
        if (d.kind.catalogue != null) {
            position(middle, d, on)
        } else {
            unit(middle, d, on)
        }
        side.addView(middle, look.rowParams())

        // A graphic with no symbol has nowhere to keep a state: a plain line, a fighting position, a route.
        if (d.kind.catalogue == null || d.graphic.symbol(symbol.identity) != null) {
            val status = if (d.kind.catalogue != null) d.graphicStatus else symbol.status
            val states = Status.entries.map { labels.status(it) to Look.LIGHT }
            side.addView(look.segmented(states, Status.entries.indexOf(status)) { on.status(Status.entries[it]) }, look.rowParams())
        }
        // Wide, what the mark is doing, or whose it is, and where it is go left, under its description, so the columns end
        // about level. Our own mark's unit and owner take the slot a contact's activity has, as tall, so a side change
        // never resizes the popup.
        val lower = if (wide) rows else side
        if (d.own) {
            // Without my unit, the cell asks for it, outlined, rather than guess one.
            val owning = d.owning
            val unitValue = if (owning.asks) context.getString(R.string.pick_your_unit) else owning.unit?.let(d.orbat::label) ?: NONE
            val cells =
                listOf(
                    look.cell(context.getString(R.string.owning_unit), unitValue, on.unit, selected = owning.asks, slim = true),
                    look.cell(context.getString(R.string.owner), d.owner ?: NONE, on.owner, slim = true),
                )
            lower.addView(look.grid(cells, cells.size))
        } else if (d.kind == Kind.UNIT && !symbol.isControl) { // units, people, vehicles and drones
            val doing = Activity.entries.map { labels.activity(it) to Look.LIGHT }
            val chosen = Activity.entries.indexOf(d.activity)
            lower.addView(look.segmented(doing, chosen, toggles = true) { on.activity(Activity.entries[it]) }, look.rowParams())
        }

        edit?.at?.let { lower.addView(where(it, d.moved, on), look.rowParams()) }

        // MGRS places a point; a line or an area is drawn.
        val point = d.kind.catalogue == null || d.graphic.geometry == Geometry.POINT
        val buttons =
            listOfNotNull(
                look.cancel(on.cancel),
                if (point) look.chip(context.getString(if (d.typedAt == null) R.string.mgrs else R.string.mgrs_set), on.mgrs) else null,
                if (edit == null) {
                    look.chip(context.getString(R.string.place), on.place, Look.Kind.STRONG)
                } else {
                    look.chip(context.getString(R.string.save), on.save, Look.Kind.STRONG)
                },
            )
        arrange(buttons, edit?.caption, wide, lead)
    }

    /** A line, an area or a route in Edit: its name, description and state; ATAK's own editor changes its shape. */
    fun shape(
        edit: Editing,
        dtg: String?,
        remarks: String,
        status: Status,
        on: SheetActions,
        wide: Boolean,
    ) {
        clear()
        stack(listOf(nameRow, descriptionRow(context, look, dtg, remarks, on.describe)))
        // Only an item with an APP-6D code has a state to change: Save writes it into that code.
        if (edit.fill.status != null) {
            val states = Status.entries.map { labels.status(it) to Look.LIGHT }
            side.addView(look.segmented(states, Status.entries.indexOf(status)) { on.shapeStatus(Status.entries[it]) }, look.rowParams())
        }
        val buttons =
            listOf(
                look.cancel(on.cancel),
                look.chip(context.getString(R.string.save), on.save, Look.Kind.STRONG),
            )
        arrange(buttons, edit.caption, wide)
    }

    // [buttons] below the rows, with Edit's [caption] under them; or, [wide], in the header, and the caption atop the
    // right-hand column, under them still. [lead], a slider, has the header's row beside ✕; on its side, the half a
    // title would have, the buttons the other half.
    private fun arrange(
        buttons: List<View>,
        caption: String?,
        wide: Boolean,
        lead: View? = null,
    ) {
        foot.removeAllViews()
        val half = { LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
        lead?.let { top.addView(it, half()) }
        if (wide) {
            val row = LinearLayout(context).apply { isBaselineAligned = false }
            buttons.forEach { row.addView(it, look.cellParams(1f)) }
            top.addView(row, half())
        } else {
            foot.addView(look.grid(buttons, buttons.size))
        }
        top.visibility = if (top.childCount > 0) View.VISIBLE else View.GONE
        caption?.let {
            val text = look.caption(it).apply { gravity = Gravity.CENTER }
            if (wide) side.addView(text, 0, look.rowParams()) else foot.addView(text, look.rowParams())
        }
        look.columns(columns, wide)
    }

    // Where the mark is: a tap enters draw mode, and the new spot waits for Save; cancelling keeps the old one.
    private fun where(
        at: GeoPoint,
        moved: GeoPoint?,
        on: SheetActions,
    ): View {
        val text =
            if (moved == null) {
                context.getString(R.string.edit_position)
            } else {
                context.getString(R.string.edit_moved, context.getString(R.string.metres, at.distanceTo(moved).toInt()))
            }
        return look.lineRow("$TARGET  $text", moved != null, on.move)
    }

    /** Modifiers, the symbol and its equipment. */
    private fun unit(
        middle: LinearLayout,
        d: SheetDraft,
        on: SheetActions,
    ) {
        val symbol = d.symbol
        val set = symbol.modifiers.joinToString(", ", transform = labels::modifierShort)
        val modifiers =
            look.cell(
                context.getString(R.string.modifiers),
                set.ifEmpty { NONE },
                on.modifiers,
                selected = set.isNotEmpty(),
                lines = MODIFIER_LINES, // up to five short words: the indicators, then a sector modifier in each sector
            )
        modifiers.visibility = if (symbol.offered.isNotEmpty()) View.VISIBLE else View.INVISIBLE
        val kitValue = d.equipment?.let(labels::equipment) ?: d.ownType
        val kit =
            look.cell(
                context.getString(R.string.equipment),
                kitValue ?: NONE,
                on.equipment,
                selected = kitValue != null,
                lines = EQUIPMENT_LINES, // "Tila-auto / bussi" whole
            )
        kit.visibility = if (symbol.isControl) View.INVISIBLE else View.VISIBLE
        middle.addView(modifiers, look.cellParams(1f))
        middle.addView(look.tile(symbol.sidc, "${d.label} ›", ICON_DP, hero = true, onClick = on.symbol), look.cellParams(1.3f))
        middle.addView(kit, look.cellParams(1f))
    }

    /** A post's view all round, a fighting or firing position's firing area, or a patrol line's colour; and the item. */
    private fun position(
        middle: LinearLayout,
        d: SheetDraft,
        on: SheetActions,
    ) {
        val graphic = d.graphic
        val fires = graphic.firingArea
        val view =
            if (graphic.coloured && d.own) {
                look.cell(context.getString(R.string.colour), SWATCH, on.colour, tint = d.colour)
            } else {
                look.cell(
                    context.getString(if (fires) R.string.firing_area else R.string.sight),
                    if (!d.sight) {
                        NONE
                    } else if (fires) {
                        context.getString(R.string.on)
                    } else {
                        SIGHT_LABEL
                    },
                    on.sight,
                    selected = d.sight,
                )
            }
        view.visibility = if (graphic.sees || fires || (graphic.coloured && d.own)) View.VISIBLE else View.INVISIBLE
        middle.addView(view, look.cellParams(1f))
        val tile = graphicTile(graphic, d.symbol.identity, d.graphicStatus, d.ink, hero = true, onClick = on.symbol)
        middle.addView(tile, look.cellParams(1.3f))
        middle.addView(Space(context), look.cellParams(1f)) // a plain View would take every pixel offered
    }

    /**
     * An item's icon as the map shows it: its APP-6D symbol, the symbol table's picture of an APP-6D line or area, a
     * unit's own purple spot, or a sample of a plain line: a fighting position's teeth, a patrol's colour. It is
     * [identity]'s and in [status]; a plain line is drawn in [ink], or the accent colour without one.
     */
    fun graphicTile(
        item: Graphic,
        identity: Identity,
        status: Status,
        ink: Int?,
        hero: Boolean = false,
        selected: Boolean = false,
        onClick: () -> Unit,
    ): View {
        val label = if (hero) "${labels.graphic(item)} ›" else labels.graphic(item)
        val symbol = item.symbol(identity)?.copy(status = status)
        val size = if (hero) ICON_DP else TILE_DP
        val stroke = {
            look.strokeTile(
                item.geometry == Geometry.AREA,
                lineStyle(item),
                label,
                size,
                hero,
                selected,
                ink ?: Look.ACCENT,
                when {
                    item.hasGatheringPoint -> Look.LineEnd.TEETH
                    item.arrow -> Look.LineEnd.ARROW
                    item.navigable -> Look.LineEnd.ENDS
                    else -> Look.LineEnd.NONE
                },
                onClick,
            )
        }
        return when {
            item.internal -> {
                look.tile("", label, size, hero, selected, look.dot(PURPLE), onClick = onClick)
            }

            symbol == null -> {
                stroke()
            }

            item.geometry == Geometry.POINT -> {
                look.tile(symbol.sidc, label, size, hero = hero, selected = selected, onClick = onClick)
            }

            else -> {
                val preview = engine.preview(symbol.sidc, look.dp(size))
                preview?.let { look.tile(symbol.sidc, label, size, hero, selected, it, onClick = onClick) } ?: stroke()
            }
        }
    }

    companion object {
        const val NONE = "—"
        private const val TARGET = "⌖"
        private const val SWATCH = "⬤"
        private const val SIGHT_LABEL = "2 km"
        private const val KIND_GAP_DP = 14
        private const val LINE_SP = 13f // the plugin's line
        private const val LINE_GAP_DP = 8
        private const val TILE_DP = 40
        private const val ICON_DP = 64
        private const val MODIFIER_LINES = 3
        private const val EQUIPMENT_LINES = 2
    }
}
