package fi.opendefence.atak.main.marker

import android.app.AlertDialog
import android.content.DialogInterface
import android.graphics.Color
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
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
 * the middle (tap it for favourites or search), its size above it, modifiers left, equipment right, state below; then
 * MGRS, Cancel and Place. Only what fits the symbol is shown. Place goes to draw mode, or straight onto a typed MGRS.
 */
internal class MarkerPopup(
    private val tool: MarkerTool,
) {
    private val context = tool.context
    private val engine = tool.engine
    private val labels = MarkerLabels(context)
    private val content =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = engine.dp(12)
            setPadding(pad, pad, pad, pad)
        }
    private val dialog: AlertDialog = AlertDialog.Builder(MapView.getMapView().context).setView(content).create()

    // It starts from the plain symbol of the slider's affiliation; tapping it picks a type.
    private var favourite: Favourite? = null
    private var symbol = MilSymbol(tool.startIdentity(), SymbolSet.LAND_UNIT, "000000")
    private var equipment: Equipment? = null
    private var sizeChosen = false
    private var typedAt: GeoPoint? = null
    private var typedMgrs = ""

    // Kept across renders, so typing is not lost when something else changes.
    private val stamp = TextView(context).apply { setTextColor(Color.GRAY) }
    private val nameField =
        EditText(context).apply {
            setSingleLine()
            filters = arrayOf(InputFilter.LengthFilter(NAME_MAX))
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
    private val nameRow =
        LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(stamp)
            addView(nameField, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }

    fun show() {
        render()
        dialog.show()
        dialog.window?.apply {
            setLayout(engine.dialogWidth(WIDTH_DP), ViewGroup.LayoutParams.WRAP_CONTENT)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN) // the keyboard only when Name is tapped
        }
    }

    fun dismiss() = dialog.dismiss()

    private fun render() {
        content.removeAllViews()
        if (tool.identities.size > 1) {
            val options = tool.identities.map { labels.identity(it) to labels.colour(it) }
            content.addView(
                engine.segmented(options, tool.identities.indexOf(symbol.identity)) {
                    setIdentity(tool.identities[it])
                },
                engine.rowParams(),
            )
        }
        // Above the marker, as on the map: its name, after the stamp every placed mark gets.
        stamp.text = engine.stamp()
        nameField.hint = label()
        (nameRow.parent as? ViewGroup)?.removeView(nameRow)
        content.addView(nameRow, engine.rowParams())

        val size =
            engine.chip(
                if (symbol.echelon == Echelon.NONE &&
                    !sizeChosen
                ) {
                    context.getString(R.string.size)
                } else {
                    labels.size(symbol.echelon)
                },
                ::chooseSize,
            )
        size.visibility = if (symbol.isUnit) View.VISIBLE else View.INVISIBLE
        content.addView(size, engine.rowParams(wrap = true).apply { gravity = Gravity.CENTER_HORIZONTAL })

        val middle =
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                isBaselineAligned = false // tiles and buttons line up by their boxes, not their text
            }
        val modifiers =
            engine.chip(
                context.getString(R.string.modifiers) + if (symbol.indicators.isEmpty()) "" else " ✓",
                ::chooseModifiers,
            )
        modifiers.visibility = if (symbol.isUnit) View.VISIBLE else View.INVISIBLE
        val kit = engine.chip(equipment?.let(labels::equipment) ?: context.getString(R.string.equipment), ::chooseEquipment)
        kit.visibility = if (Equipment.forSymbol(symbol).isEmpty()) View.INVISIBLE else View.VISIBLE
        middle.addView(modifiers, engine.cellParams(1f))
        middle.addView(engine.tile(symbol.sidc, "${label()} ›", ICON_DP, ::pickSymbol), engine.cellParams(1.2f))
        middle.addView(kit, engine.cellParams(1f))
        content.addView(middle, engine.rowParams())

        val states = Status.entries.map { labels.status(it) to STATE_COLOUR }
        content.addView(
            engine.segmented(states, Status.entries.indexOf(symbol.status)) {
                set {
                    symbol =
                        symbol.copy(status = Status.entries[it])
                }
            },
            engine.rowParams(),
        )

        val actions = LinearLayout(context)
        actions.addView(
            engine.chip(
                context.getString(
                    if (typedAt ==
                        null
                    ) {
                        R.string.mgrs
                    } else {
                        R.string.mgrs_set
                    },
                ),
                ::askMgrs,
            ),
            engine.cellParams(1f),
        )
        actions.addView(engine.chip(context.getString(R.string.cancel), ::dismiss), engine.cellParams(1f))
        actions.addView(engine.chip(context.getString(R.string.place), ::place, strong = true), engine.cellParams(1f))
        content.addView(actions, engine.rowParams())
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
        SymbolPicker(context, engine).show(tool.favourites(symbol.identity), symbol.identity) { picked ->
            set {
                favourite = picked
                symbol = picked.symbol.copy(identity = symbol.identity, status = symbol.status)
                equipment = null
                sizeChosen = false
            }
        }

    private fun chooseSize() =
        list(labels.sizes.map(labels::size)) { i ->
            symbol = symbol.copy(echelon = labels.sizes[i])
            sizeChosen = true
        }

    private fun chooseEquipment() {
        val fits = Equipment.forSymbol(symbol)
        val options = if (Equipment.GENERAL in fits) fits else listOf(null) + fits
        list(options.map { it?.let(labels::equipment) ?: "—" }) { i ->
            val picked = options[i]
            symbol = picked?.applyTo(symbol) ?: if (changed()) base().copy(identity = symbol.identity, status = symbol.status) else symbol
            equipment = picked
        }
    }

    private fun chooseModifiers() {
        val all = HqTfDummy.entries
        val checked = BooleanArray(all.size) { all[it] in symbol.indicators }
        AlertDialog
            .Builder(MapView.getMapView().context)
            .setMultiChoiceItems(
                all.map(labels::indicator).toTypedArray(),
                checked,
                object : DialogInterface.OnMultiChoiceClickListener {
                    override fun onClick(
                        dialog: DialogInterface,
                        which: Int,
                        isChecked: Boolean,
                    ) {
                        checked[which] = isChecked
                    }
                },
            ).setPositiveButton(
                context.getString(R.string.ok),
                object : DialogInterface.OnClickListener {
                    override fun onClick(
                        dialog: DialogInterface,
                        which: Int,
                    ) = set { symbol = symbol.copy(indicators = all.filterIndexed { i, _ -> checked[i] }.toSet()) }
                },
            ).show()
    }

    private fun askMgrs() =
        ask(context.getString(R.string.mgrs), typedMgrs) { text ->
            val point =
                try {
                    if (text.isEmpty()) null else CoordinateFormatUtilities.convert(text, CoordinateFormat.MGRS)
                } catch (ignored: IllegalArgumentException) {
                    null
                }
            if (text.isNotEmpty() && point?.isValid != true) {
                toast(R.string.bad_mgrs)
            } else {
                typedAt = point
                typedMgrs = text
            }
        }

    private fun place() {
        val name = nameField.text.toString().trim()
        if (name.isNotEmpty() && !isMarkName(name)) return toast(R.string.bad_name)
        dismiss()
        val mark = Mark(symbol, label(), favourite?.uid ?: engine.newUid(), name.ifEmpty { null }, equipment?.type)
        val typed = typedAt
        if (typed != null) {
            engine.send(mark, typed)
            tool.placed(symbol, label())
            return
        }
        tool.drawMode.start(symbol.sidc, symbol.isAirborne) { at, heading, speed ->
            engine.send(mark.copy(heading = heading, speed = speed), at)
            tool.placed(symbol, label())
        }
    }

    private fun list(
        options: List<String>,
        then: (Int) -> Unit,
    ) {
        AlertDialog
            .Builder(MapView.getMapView().context)
            .setItems(
                options.toTypedArray(),
                object : DialogInterface.OnClickListener {
                    override fun onClick(
                        dialog: DialogInterface,
                        which: Int,
                    ) = set { then(which) }
                },
            ).show()
    }

    private fun ask(
        title: String,
        initial: String,
        then: (String) -> Unit,
    ) {
        val input =
            EditText(context).apply {
                setText(initial)
                setSingleLine()
                inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_CHARACTERS
            }
        AlertDialog
            .Builder(MapView.getMapView().context)
            .setTitle(title)
            .setView(input)
            .setPositiveButton(
                context.getString(R.string.ok),
                object : DialogInterface.OnClickListener {
                    override fun onClick(
                        dialog: DialogInterface,
                        which: Int,
                    ) = set { then(input.text.toString().trim()) }
                },
            ).setNegativeButton(context.getString(R.string.cancel), null)
            .show()
    }

    private fun toast(message: Int) = Toast.makeText(MapView.getMapView().context, context.getString(message), Toast.LENGTH_SHORT).show()

    private companion object {
        const val WIDTH_DP = 400
        const val ICON_DP = 56
        const val NAME_MAX = 24
        val STATE_COLOUR = Color.rgb(0xE8, 0xE8, 0xE8)
    }
}
