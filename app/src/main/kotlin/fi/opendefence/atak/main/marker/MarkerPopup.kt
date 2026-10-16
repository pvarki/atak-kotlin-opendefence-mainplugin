package fi.opendefence.atak.main.marker

import android.app.Dialog
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.Toast
import com.atakmap.android.maps.MapView
import com.atakmap.coremap.conversions.CoordinateFormat
import com.atakmap.coremap.conversions.CoordinateFormatUtilities
import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.item.isMarkName
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Equipment
import fi.opendefence.atak.main.core.symbol.HqTfDummy
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.Status
import fi.opendefence.atak.main.core.symbol.SymbolSet

/**
 * The marker popup, like symbols.army but simpler: the affiliation slider; the name above the marker; the marker in
 * the middle (tap it for favourites or search), its size mark above it, modifiers left, equipment right, state below;
 * then Cancel, MGRS and Place. Only what fits the symbol is shown. It opens on the type placed last, if there is one.
 * Place goes to draw mode, or straight onto a typed MGRS.
 */
internal class MarkerPopup(
    private val tool: MarkerTool,
) {
    private val context = tool.context
    private val engine = tool.engine
    private val look = engine.look
    private val labels = MarkerLabels(context)
    private val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var dialog: Dialog? = null

    private val last = tool.lastMade(tool.startIdentity())
    private var favourite: Favourite? = last?.first
    private var symbol = last?.first?.symbol ?: MilSymbol(tool.startIdentity(), SymbolSet.LAND_UNIT, "000000")
    private var equipment: Equipment? = last?.second
    private var typedAt: GeoPoint? = null
    private var typedMgrs = ""

    // Kept across renders, so typing is not lost when something else changes.
    private val stamp = look.caption(mono = true)
    private val nameField =
        look.field("").apply {
            filters = arrayOf(InputFilter.LengthFilter(NAME_MAX))
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
    private val nameRow = look.fieldRow(nameField, stamp)

    fun show() {
        render()
        dialog =
            look.sheet(content, WIDTH_DP).apply {
                window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN) // keyboard only for Name
            }
    }

    fun dismiss() {
        dialog?.dismiss()
    }

    private fun render() {
        content.removeAllViews()
        if (tool.identities.size > 1) {
            val options = tool.identities.map { labels.identity(it) to labels.colour(it) }
            content.addView(look.segmented(options, tool.identities.indexOf(symbol.identity)) { setIdentity(tool.identities[it]) })
        }
        // Above the marker, as on the map: its name, after the stamp every placed mark gets.
        stamp.text = engine.stamp()
        nameField.hint = label()
        (nameRow.parent as? ViewGroup)?.removeView(nameRow)
        content.addView(nameRow, look.rowParams())

        val mark = labels.size(symbol.echelon)
        val size =
            look.chip(mark.ifEmpty { context.getString(R.string.size) }, ::chooseSize, Look.Kind.QUIET).apply {
                if (mark.isNotEmpty()) textSize = 22f // sp, the mark itself
                if (mark.isEmpty()) setTextColor(Look.MUTED)
                visibility = if (symbol.isUnit) View.VISIBLE else View.INVISIBLE
            }
        content.addView(size, look.rowParams(wrap = true).apply { gravity = Gravity.CENTER_HORIZONTAL })

        val middle =
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                isBaselineAligned = false // tiles and buttons line up by their boxes, not their text
            }
        val modifiers = look.chip(context.getString(R.string.modifiers), ::chooseModifiers, selected = symbol.indicators.isNotEmpty())
        modifiers.visibility = if (symbol.isUnit) View.VISIBLE else View.INVISIBLE
        val kit = look.chip(equipment?.let(labels::equipment) ?: context.getString(R.string.equipment), ::chooseEquipment)
        kit.visibility = if (Equipment.forSymbol(symbol).isEmpty()) View.INVISIBLE else View.VISIBLE
        middle.addView(modifiers, look.cellParams(1f))
        middle.addView(look.tile(symbol.sidc, "${label()} ›", ICON_DP, framed = false, onClick = ::pickSymbol), look.cellParams(1.3f))
        middle.addView(kit, look.cellParams(1f))
        content.addView(middle, look.rowParams())

        val states = Status.entries.map { labels.status(it) to Look.LIGHT }
        content.addView(
            look.segmented(states, Status.entries.indexOf(symbol.status)) {
                set {
                    symbol =
                        symbol.copy(status = Status.entries[it])
                }
            },
            look.rowParams(),
        )

        val actions =
            listOf(
                look.chip(context.getString(R.string.cancel), ::dismiss),
                look.chip(context.getString(if (typedAt == null) R.string.mgrs else R.string.mgrs_set), ::askMgrs),
                look.chip(context.getString(R.string.place), ::place, Look.Kind.STRONG),
            )
        content.addView(look.grid(actions, actions.size))
    }

    /** What the mark is called without a name: the equipment when it changed the symbol, the type, or the affiliation. */
    private fun label(): String =
        equipment?.takeIf { changed() }?.let(labels::equipment) ?: favourite?.label ?: labels.identity(symbol.identity)

    /** The symbol picked, or the plain one. */
    private fun base(): MilSymbol = favourite?.symbol ?: MilSymbol(symbol.identity, SymbolSet.LAND_UNIT, "000000")

    private fun changed() = symbol.set != base().set || symbol.entity != base().entity

    private fun set(change: () -> Unit) {
        change()
        render()
    }

    private fun setIdentity(identity: Identity) =
        set {
            tool.identityChanged(identity)
            symbol = symbol.copy(identity = identity)
        }

    private fun pickSymbol() =
        SymbolPicker(context, look).show(tool.favourites(symbol.identity), symbol.identity) { picked ->
            set {
                favourite = picked
                symbol = picked.symbol.copy(identity = symbol.identity, status = symbol.status)
                equipment = null
            }
        }

    /** The symbol drawn at each size: no words needed. */
    private fun chooseSize() =
        choose(SIZE_COLUMNS) { done ->
            labels.sizes.map { echelon ->
                val sized = symbol.copy(echelon = echelon)
                look.tile(sized.sidc, "", SIZE_ICON_DP, selected = echelon == symbol.echelon) { done { symbol = sized } }
            }
        }

    private fun chooseEquipment() {
        val fits = Equipment.forSymbol(symbol)
        val options = if (Equipment.GENERAL in fits) fits else listOf(null) + fits
        choose(2) { done ->
            options.map { option ->
                val kind = if (option == equipment) Look.Kind.STRONG else Look.Kind.PLAIN
                look.chip(option?.let(labels::equipment) ?: "—", {
                    done {
                        symbol =
                            option?.applyTo(symbol)
                                ?: if (changed()) base().copy(identity = symbol.identity, status = symbol.status) else symbol
                        equipment = option
                    }
                }, kind)
            }
        }
    }

    /** Toggles, applied at once; OK closes. */
    private fun chooseModifiers() {
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        lateinit var sheet: Dialog

        fun fill() {
            body.removeAllViews()
            val toggles =
                HqTfDummy.entries.map { indicator ->
                    val on = indicator in symbol.indicators
                    look.chip(labels.indicator(indicator), {
                        set { symbol = symbol.copy(indicators = if (on) symbol.indicators - indicator else symbol.indicators + indicator) }
                        fill()
                    }, if (on) Look.Kind.STRONG else Look.Kind.PLAIN)
                }
            body.addView(look.grid(toggles + look.chip(context.getString(R.string.ok), { sheet.dismiss() }, Look.Kind.QUIET), 1))
        }
        fill()
        sheet = look.sheet(body, CHOICE_WIDTH_DP)
    }

    private fun askMgrs() {
        val input =
            look.field(context.getString(R.string.mgrs)).apply {
                setText(typedMgrs)
                inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_CHARACTERS
            }
        lateinit var sheet: Dialog
        val ok = {
            val text = input.text.toString().trim()
            val point =
                try {
                    if (text.isEmpty()) null else CoordinateFormatUtilities.convert(text, CoordinateFormat.MGRS)
                } catch (ignored: IllegalArgumentException) {
                    null
                }
            if (text.isNotEmpty() && point?.isValid != true) {
                toast(R.string.bad_mgrs)
            } else {
                sheet.dismiss()
                set {
                    typedAt = point
                    typedMgrs = text
                }
            }
        }
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(look.fieldRow(input))
                addView(
                    look.grid(
                        listOf(
                            look.chip(context.getString(R.string.cancel), {
                                sheet.dismiss()
                            }),
                            look.chip(context.getString(R.string.ok), ok, Look.Kind.STRONG),
                        ),
                        2,
                    ),
                )
            }
        sheet = look.sheet(body, CHOICE_WIDTH_DP)
    }

    private fun place() {
        val name = nameField.text.toString().trim()
        if (name.isNotEmpty() && !isMarkName(name)) return toast(R.string.bad_name)
        dismiss()
        val mark = Mark(symbol, label(), favourite?.uid ?: engine.newUid(), name.ifEmpty { null }, equipment?.type)
        val placed = { tool.placed(symbol, label(), equipment) }
        val typed = typedAt
        if (typed != null) {
            engine.send(mark, typed)
            placed()
            return
        }
        tool.drawMode.start(symbol.sidc, symbol.isAirborne) { at, heading, speed ->
            engine.send(mark.copy(heading = heading, speed = speed), at)
            placed()
        }
    }

    /** A sheet of [cells] in [columns]; a cell calls `done { change }` to apply its change and close the sheet. */
    private fun choose(
        columns: Int,
        cells: (done: (() -> Unit) -> Unit) -> List<View>,
    ) {
        lateinit var sheet: Dialog
        val done: (() -> Unit) -> Unit = { change ->
            sheet.dismiss()
            set(change)
        }
        sheet = look.sheet(look.grid(cells(done), columns), CHOICE_WIDTH_DP)
    }

    private fun toast(message: Int) = Toast.makeText(MapView.getMapView().context, context.getString(message), Toast.LENGTH_SHORT).show()

    private companion object {
        const val WIDTH_DP = 400
        const val CHOICE_WIDTH_DP = 360
        const val ICON_DP = 64
        const val SIZE_ICON_DP = 40
        const val SIZE_COLUMNS = 4
        const val NAME_MAX = 24
    }
}
