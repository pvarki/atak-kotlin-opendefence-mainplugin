package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.item.Activity
import fi.opendefence.atak.main.core.palette.PaletteEntry
import fi.opendefence.atak.main.core.relevance.bearingDegrees
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Status
import gov.tak.api.commons.graphics.Bitmap
import gov.tak.api.ui.IHostUIService
import gov.tak.api.ui.Pane
import gov.tak.api.ui.PaneBuilder
import gov.tak.api.ui.ToolbarItem
import gov.tak.api.ui.ToolbarItemAdapter
import gov.tak.platform.marshal.MarshalManager

/**
 * What every marker tool shares. Tap a tile, tap the map: placed. One more map tap, if the user wants, gives it a
 * direction. Everything else is behind "Modifiers ›", like symbols.army: a short form that changes the mark in place.
 * A tool only decides its header, its tiles and which modifiers it offers.
 */
internal abstract class MarkerTool(
    protected val context: Context,
    private val ui: IHostUIService?,
    protected val engine: MarkerEngine,
    protected val settings: Settings,
    title: Int,
    icon: Int,
    identifier: String,
) {
    /** The modifiers a tool can offer in its form. */
    protected enum class Field { SIZE, QUANTITY, STATUS, ACTIVITY, DIRECTION }

    private val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val scroll = ScrollView(context).apply { addView(content) }
    private var pane: Pane? = null
    private var directionArmed = false
    private var formOpen = false

    /** The mark being made: picked but not yet placed (no position), or placed and still editable. */
    protected var draft: Mark? = null
        private set

    val toolbarItem: ToolbarItem =
        ToolbarItem
            .Builder(context.getString(title), MarshalManager.marshal(context.getDrawable(icon), Drawable::class.java, Bitmap::class.java))
            .setIdentifier(identifier)
            .setListener(
                // An object, not a SAM lambda: lambdas break in release builds.
                object : ToolbarItemAdapter() {
                    override fun onClick(item: ToolbarItem) = show()
                },
            ).build()

    /** Rebuilds the pane, e.g. after admin config changed. */
    fun refresh() {
        content.removeAllViews()
        render(content)
    }

    fun stop() {
        finish()
        pane?.let { ui?.closePane(it) }
        pane = null
    }

    /** Header, then [statusAndForm], then tiles: the status line stays at the top, where the eye already is. */
    protected abstract fun render(into: LinearLayout)

    /** Called once a mark is on the map. */
    protected open fun placed(mark: Mark) = Unit

    /** The label once the user changes the size: a favourite's label such as "Inf platoon" would no longer fit. */
    protected open fun resizedLabel(mark: Mark): String = mark.label

    /** A tile was tapped: the next map tap places [entry]. A fixed [uid] moves that mark instead of adding one. */
    protected fun pick(
        entry: PaletteEntry,
        uid: String? = null,
        designation: String? = null,
    ) {
        finish()
        draft = Mark(entry.symbol, entry.label, uid ?: engine.newUid(), designation = designation)
        engine.arm(::placeAt)
        refresh()
    }

    /** Places [entry] at [at] at once, e.g. "my unit here". */
    protected fun placeNow(
        entry: PaletteEntry,
        at: GeoPoint,
        uid: String? = null,
        designation: String? = null,
    ) {
        finish()
        draft = Mark(entry.symbol, entry.label, uid ?: engine.newUid(), designation = designation)
        placeAt(at)
    }

    /** Changes the mark; once it is on the map, every change is sent at once. */
    protected fun update(change: (Mark) -> Mark) {
        val mark = draft ?: return
        draft = change(mark)
        draft?.takeIf { it.at != null }?.let(engine::send)
        refresh()
    }

    protected fun grid(
        into: LinearLayout,
        columns: Int,
    ): Grid = Grid(into, columns)

    /** One line saying what happens next, with Cancel or Undo, and "Modifiers ›" that opens the form below it. */
    protected fun statusAndForm(
        into: LinearLayout,
        fields: Set<Field>,
    ) {
        val mark = draft ?: return
        val line =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
        val text =
            when {
                mark.at == null -> context.getString(R.string.hint_place, mark.label)
                directionArmed -> context.getString(R.string.hint_direction, mark.label)
                else -> context.getString(R.string.hint_placed, mark.label)
            }
        line.addView(TextView(context).apply { this.text = text }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (fields.isNotEmpty()) {
            line.addView(
                engine.link(context.getString(if (formOpen) R.string.modifiers_close else R.string.modifiers), ::toggleForm),
            )
        }
        line.addView(engine.link(context.getString(if (mark.at == null) R.string.cancel else R.string.undo), ::undo))
        into.addView(line, rowParams())
        if (formOpen) form(into, mark, fields)
    }

    private fun form(
        into: LinearLayout,
        mark: Mark,
        fields: Set<Field>,
    ) {
        if (Field.SIZE in fields && mark.symbol.isUnit) {
            val labels = ECHELONS.map { (echelon, glyph) -> "${context.getString(echelonName(echelon))} $glyph".trim() }
            field(
                into,
                R.string.size,
                engine.dropdown(labels, ECHELONS.indexOfFirst { it.first == mark.symbol.echelon }) { i ->
                    update { it.copy(symbol = it.symbol.copy(echelon = ECHELONS[i].first), label = resizedLabel(it)) }
                },
            )
        }
        if (Field.QUANTITY in fields) {
            val count = mark.observation.count ?: 1
            val stepper = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            stepper.addView(
                engine.link("−") {
                    update {
                        it.copy(
                            observation =
                                it.observation.copy(
                                    count =
                                        (count - 1).takeIf { n ->
                                            n > 1
                                        },
                                ),
                        )
                    }
                },
            )
            stepper.addView(
                TextView(context).apply {
                    text = "$count"
                    gravity = Gravity.CENTER
                    textSize = 16f
                },
            )
            stepper.addView(engine.link("+") { update { it.copy(observation = it.observation.copy(count = minOf(999, count + 1))) } })
            field(into, R.string.quantity, stepper)
        }
        if (Field.STATUS in fields) {
            val options = listOf(context.getString(R.string.present), context.getString(R.string.suspected))
            field(
                into,
                R.string.status,
                engine.dropdown(options, if (mark.symbol.status == Status.ANTICIPATED) 1 else 0) { i ->
                    update { it.copy(symbol = it.symbol.copy(status = if (i == 1) Status.ANTICIPATED else Status.PRESENT)) }
                },
            )
        }
        if (Field.ACTIVITY in fields) {
            val options = listOf("—") + ACTIVITIES.map { context.getString(it.second) }
            val selected = ACTIVITIES.indexOfFirst { it.first == mark.observation.activity } + 1
            field(
                into,
                R.string.activity,
                engine.dropdown(options, selected) { i ->
                    update { it.copy(observation = it.observation.copy(activity = ACTIVITIES.getOrNull(i - 1)?.first)) }
                },
            )
        }
        if (Field.DIRECTION in fields && mark.at != null) {
            val heading = mark.observation.heading
            val value =
                if (heading == null) {
                    engine.link(context.getString(R.string.tap_map_for_direction)) { armDirection() }
                } else {
                    engine.link("$heading° ✕") { update { it.copy(observation = it.observation.copy(heading = null)) } }
                }
            field(into, R.string.direction, value)
        }
    }

    private fun field(
        into: LinearLayout,
        label: Int,
        control: View,
    ) {
        val row =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
        row.addView(
            TextView(context).apply {
                text = context.getString(label)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        row.addView(control, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2f))
        into.addView(row, rowParams())
    }

    protected inner class Grid(
        private val into: LinearLayout,
        private val columns: Int,
    ) {
        private var row: LinearLayout? = null
        private var count = 0

        fun cell(view: View) {
            val current =
                row.takeIf { count % columns != 0 }
                    ?: LinearLayout(context)
                        .apply {
                            orientation = LinearLayout.HORIZONTAL
                            weightSum = columns.toFloat() // the last row keeps the same cell width
                        }.also {
                            into.addView(it, rowParams())
                            row = it
                        }
            current.addView(
                view,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    val m = engine.dp(3)
                    setMargins(m, m, m, m)
                },
            )
            count++
        }
    }

    private fun placeAt(at: GeoPoint) {
        val mark = draft?.copy(at = at) ?: return
        draft = mark
        engine.send(mark)
        placed(mark)
        armDirection()
    }

    /** The next map tap, if the user makes one, points the mark that way. Picking another tile simply ends it. */
    private fun armDirection() {
        val from = draft?.at ?: return
        directionArmed = true
        engine.arm { to ->
            directionArmed = false
            update {
                it.copy(
                    observation = it.observation.copy(heading = bearingDegrees(from.latitude, from.longitude, to.latitude, to.longitude)),
                )
            }
        }
        refresh()
    }

    private fun toggleForm() {
        formOpen = !formOpen
        refresh()
    }

    private fun undo() {
        draft?.takeIf { it.at != null }?.let(engine::undo)
        finish()
        refresh()
    }

    private fun finish() {
        engine.disarm()
        directionArmed = false
        formOpen = false
        draft = null
    }

    private fun rowParams() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)

    private fun show() {
        val host = ui ?: return
        refresh()
        val shown =
            pane ?: PaneBuilder(scroll)
                .setMetaValue(Pane.RELATIVE_LOCATION, Pane.Location.Default)
                .setMetaValue(Pane.PREFERRED_WIDTH_RATIO, 0.4)
                .setMetaValue(Pane.PREFERRED_HEIGHT_RATIO, 0.8)
                .build()
                .also { pane = it }
        if (!host.isPaneVisible(shown)) host.showPane(shown, null)
    }

    private companion object {
        val ECHELONS =
            listOf(
                Echelon.NONE to "",
                Echelon.TEAM to "Ø",
                Echelon.SQUAD to "•",
                Echelon.SECTION to "••",
                Echelon.PLATOON to "•••",
                Echelon.COMPANY to "I",
                Echelon.BATTALION to "II",
            )

        val ACTIVITIES =
            listOf(
                Activity.MOVING to R.string.activity_moving,
                Activity.STATIONARY to R.string.activity_stationary,
                Activity.DIGGING_IN to R.string.activity_digging,
                Activity.FIRING to R.string.activity_firing,
            )

        fun echelonName(echelon: Echelon): Int =
            when (echelon) {
                Echelon.NONE -> R.string.echelon_none
                Echelon.TEAM -> R.string.echelon_team
                Echelon.SQUAD -> R.string.echelon_squad
                Echelon.SECTION -> R.string.echelon_section
                Echelon.PLATOON -> R.string.echelon_platoon
                Echelon.COMPANY -> R.string.echelon_company
                Echelon.BATTALION -> R.string.echelon_battalion
                Echelon.REGIMENT, Echelon.BRIGADE -> R.string.echelon_none
            }
    }
}
