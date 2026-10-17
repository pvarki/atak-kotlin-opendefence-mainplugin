package fi.opendefence.atak.main.admin

import android.app.Dialog
import android.content.Context
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.orbat.Edit
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.OrbatUnit
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.UnitType
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MarkerLabels
import fi.opendefence.atak.main.marker.SymbolPicker
import fi.opendefence.atak.main.marker.UnitLevel
import fi.opendefence.atak.main.marker.tableSymbol

/**
 * One unit of the draft, over the builder: its name, its size as pictures with a word under each, its type, Move… and
 * Delete. A size or a type applies at once and redraws; the name applies on Done or when the sheet closes, unless
 * another unit would read the same: Done then stays, and any other way out says the name was not changed. The top unit
 * has no Move and no Delete: Start over replaces it.
 */
internal class UnitSheet(
    private val context: Context,
    private val look: Look,
    private val edits: DraftEdits,
    private val id: String,
) {
    private val labels = MarkerLabels(context)
    private val name =
        look.field(context.getString(R.string.unit_name)).apply {
            filters = arrayOf(InputFilter.LengthFilter(NAME_MAX))
            inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_CHARACTERS
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
    private val nameRow = look.fieldRow(name)
    private val problem =
        look.caption().apply {
            visibility = View.GONE
            setTextColor(Look.RED)
        }
    private val rest = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var sheet: Dialog? = null
    private var deleting = false // so closing for a delete renames nothing

    fun show() {
        val unit = edits.orbat.unit(id) ?: return
        name.setText(unit.designation)
        name.addTextChangedListener(
            object : TextWatcher {
                override fun afterTextChanged(text: Editable) {
                    check()
                }

                override fun beforeTextChanged(
                    text: CharSequence,
                    start: Int,
                    count: Int,
                    after: Int,
                ) = Unit

                override fun onTextChanged(
                    text: CharSequence,
                    start: Int,
                    before: Int,
                    count: Int,
                ) = Unit
            },
        )
        name.setOnEditorActionListener(
            object : TextView.OnEditorActionListener {
                override fun onEditorAction(
                    view: TextView,
                    action: Int,
                    event: KeyEvent?,
                ): Boolean {
                    if (rename()) render() // Delete names it anew
                    return false // the keyboard closes as usual
                }
            },
        )
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(nameRow)
                addView(problem, look.rowParams())
                addView(rest)
            }
        sheet =
            look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP, onClose = ::closed).apply {
                window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN) // the keyboard only for Name
            }
        render()
    }

    private fun render() {
        rest.removeAllViews()
        val orbat = edits.orbat
        val unit = orbat.unit(id) ?: return close()
        val under = orbat.subordinates(id).size
        val where =
            listOfNotNull(
                orbat.unit(unit.parent)?.let { context.getString(R.string.unit_in, orbat.label(it)) },
                context.resources.getQuantityString(R.plurals.unit_under, under, under).takeIf { under > 0 },
            ).joinToString(" · ")
        if (where.isNotEmpty()) rest.addView(look.caption(where), look.rowParams())
        rest.addView(look.caption(context.getString(R.string.size).uppercase()), look.rowParams())
        val sizes =
            SIZES.map { echelon ->
                val sized = unit.symbol.copy(echelon = echelon)
                look.tile(sized.sidc, labels.sizeName(echelon), SIZE_ICON_DP, selected = echelon == unit.symbol.echelon) { resize(echelon) }
            }
        rest.addView(look.grid(sizes, SIZE_COLUMNS), look.rowParams())
        rest.addView(look.caption(context.getString(R.string.orbat_type).uppercase()), look.rowParams())
        rest.addView(look.row(unit.symbol.sidc, typeName(unit), false, ::retype, ::retype), look.rowParams())
        if (orbat.canRemove(id)) rest.addView(look.chip(context.getString(R.string.unit_move), ::pickParent), look.rowParams())
        val delete =
            if (orbat.canRemove(id)) {
                val label =
                    if (under == 0) {
                        context.getString(R.string.unit_delete, unit.designation)
                    } else {
                        context.resources.getQuantityString(R.plurals.unit_delete_with, under, unit.designation, under)
                    }
                look.chip(label, ::confirmDelete, Look.Kind.DESTRUCTIVE)
            } else {
                Space(context)
            }
        val done = look.chip(context.getString(R.string.done), { if (rename()) close() }, Look.Kind.STRONG)
        rest.addView(look.grid(listOf(delete, done), 2), look.rowParams())
    }

    private fun close() {
        sheet?.dismiss()
    }

    // At once, the name kept: the picture redraws.
    private fun resize(echelon: Echelon) {
        val now =
            edits.orbat
                .unit(id)
                ?.symbol
                ?.echelon
        if (now != echelon) edits.apply(edits.orbat.resize(id, echelon)) { null }
        render()
    }

    // What is wrong with the typed name, or null: an empty one keeps the old name.
    private fun check(): String? {
        val orbat = edits.orbat
        val unit = orbat.unit(id)
        val text = name.text.toString().trim()
        val refused = if (unit == null || text.isEmpty()) null else (orbat.rename(id, text) as? Edit.Refused)?.reason
        val said =
            when (refused) {
                null -> null
                Edit.Reason.DUPLICATE_NAME -> taken(orbat, unit?.parent, text)
                else -> context.getString(R.string.bad_designation)
            }
        problem.text = said.orEmpty()
        problem.visibility = if (said == null) View.GONE else View.VISIBLE
        look.markError(nameRow, said != null)
        return said
    }

    // The typed name, if it is new and allowed; whether the unit may close, i.e. nothing is wrong with it.
    private fun rename(): Boolean {
        if (deleting) return true
        if (check() != null) return false
        val unit = edits.orbat.unit(id) ?: return true
        val text = name.text.toString().trim()
        if (text.isNotEmpty() && text != unit.designation) edits.apply(edits.orbat.rename(id, text)) { null }
        return true
    }

    // Closed by Back or a tap outside, which Done's check cannot stop: a name that cannot be kept is said, not lost.
    private fun closed() {
        if (!rename()) toast(context.getString(R.string.unit_name_not_kept, problem.text))
    }

    // The unit's type by name: ODMain's in the user's language; else the full name in ATAK's symbol table, as the Type
    // search showed it; else the word Type.
    private fun typeName(unit: OrbatUnit): String {
        val type = UnitType.entries.firstOrNull { it.symbol(unit.symbol.echelon).type == unit.symbol.type }
        val finnish = context.resources.getBoolean(R.bool.unit_types_in_finnish)
        return type?.let { if (finnish) it.finnishLabel else it.label }
            ?: tableSymbol(unit.symbol.sidc)?.fullName?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.orbat_type)
    }

    // A friendly land unit type; the size, status and indicators stay.
    private fun retype() {
        val unit = edits.orbat.unit(id) ?: return
        SymbolPicker(context, look).showUnitTypes(unit.symbol.echelon, table = true) { picked ->
            edits.apply(edits.orbat.retypeAs(id, picked.symbol)) { null }
            render()
        }
    }

    // The unit and the units under it; it asks first, naming them.
    private fun confirmDelete() {
        val orbat = edits.orbat
        val unit = orbat.unit(id) ?: return
        val under = orbat.subordinates(id).size
        lateinit var ask: Dialog
        val question =
            if (under == 0) {
                context.getString(R.string.unit_delete_ask, unit.designation)
            } else {
                context.resources.getQuantityString(R.plurals.orbat_delete_what, under, unit.designation, under)
            }
        val yes = if (under == 0) context.getString(R.string.orbat_delete) else context.getString(R.string.unit_delete_count, under + 1)
        val delete =
            look.once {
                ask.dismiss()
                deleting = true
                close()
                val label = edits.orbat.unit(id)?.let(edits.orbat::label) ?: return@once
                edits.apply(Edit.Ok(edits.orbat.remove(id), id)) { deleted(label, under) }
            }
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(look.caption(question))
                addView(look.caption(context.getString(R.string.unit_delete_marks)), look.rowParams())
                val buttons =
                    listOf(
                        look.chip(context.getString(R.string.cancel), { ask.dismiss() }),
                        look.chip(yes, delete, Look.Kind.DESTRUCTIVE),
                    )
                addView(look.grid(buttons, 2), look.rowParams())
            }
        ask = look.sheet(body, Look.ASK_WIDTH_DP)
    }

    private fun deleted(
        label: String,
        under: Int,
    ) = if (under == 0) {
        context.getString(R.string.unit_deleted, label)
    } else {
        context.resources.getQuantityString(R.plurals.unit_deleted_with, under, label, under)
    }

    /**
     * Another unit to go under, in place of this sheet: the unit picker, opened a level above the current parent, as
     * a sister unit is the usual choice. A row only goes in; the strong button names the unit it moves under. The unit
     * itself and its own units are greyed out, and the current parent says now.
     */
    private fun pickParent() {
        if (!rename()) return
        close()
        val orbat = edits.orbat
        val unit = orbat.unit(id) ?: return
        val moving = setOf(id) + orbat.subordinates(id).map { it.id }
        val levels = UnitLevel(context, look)
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        lateinit var picker: Dialog

        fun open(at: OrbatUnit?) {
            body.removeAllViews()
            body.addView(look.caption(context.getString(R.string.move_title, orbat.label(unit)).uppercase()))
            levels.fill(
                body,
                orbat,
                at,
                ::open,
                choose = {},
                goesIn = { true },
                selected = { it.id == at?.id },
                detail = { if (it.id == unit.parent) context.getString(R.string.move_now) else null },
                enabled = { it.id !in moving },
            )
            val target = at?.takeIf { it.id != unit.parent }
            val go = look.once { target?.let { move(unit, it, picker) } }
            val buttons =
                listOf(
                    look.chip(context.getString(R.string.cancel), { picker.dismiss() }),
                    look.chip(
                        context.getString(R.string.move_under, at?.designation ?: "…"),
                        go,
                        Look.Kind.STRONG,
                        enabled = target != null,
                    ),
                )
            body.addView(look.grid(buttons, 2), look.rowParams())
        }
        open(orbat.unit(unit.parent)?.let { orbat.unit(it.parent) ?: it })
        picker = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP)
    }

    // [unit] under [target]. A numbered name taken there is renumbered by core; any other asks for a free one.
    private fun move(
        unit: OrbatUnit,
        target: OrbatUnit,
        picker: Dialog,
    ) {
        picker.dismiss()
        val edit = edits.orbat.move(id, target.id)
        if (edit != Edit.Refused(Edit.Reason.DUPLICATE_NAME)) {
            edits.apply(edit) { moved(it, target) }
            return
        }
        toast(taken(edits.orbat, target.id, unit.designation))
        look.ask(context.getString(R.string.move_new_name), edits.orbat.freeName(target.id, unit.designation)) { text ->
            edits.apply(edits.orbat.move(id, target.id, text)) { moved(it, target) }
        }
    }

    // Where the unit went, and why it was renumbered: a sibling had its name, or the unit at the top.
    private fun moved(
        ok: Edit.Ok,
        target: OrbatUnit,
    ): String {
        val now = ok.orbat.unit(id) ?: return ""
        val under = ok.orbat.label(target)
        val was = ok.renamedFrom ?: return context.getString(R.string.move_done, now.designation, under)
        val top = ok.orbat.namesake(target.id, was, id)?.takeIf { it.parent == null }
        return top?.let { context.getString(R.string.move_renamed_top, ok.orbat.label(now), it.designation) }
            ?: context.getString(R.string.move_renamed, ok.orbat.label(now), under, was)
    }

    // That this unit, under [parent], cannot be called [text], naming the unit that is: one beside it, the one at the
    // top, or for the top, one under it.
    private fun taken(
        orbat: Orbat,
        parent: String?,
        text: String,
    ): String {
        val other = orbat.namesake(parent, text, id) ?: return context.getString(R.string.orbat_name_taken)
        val above = orbat.unit(other.parent)
        return when {
            above != null -> context.getString(R.string.unit_taken, orbat.label(above), other.designation)
            parent != null -> context.getString(R.string.top_taken, other.designation)
            else -> context.getString(R.string.orbat_name_taken)
        }
    }

    private fun toast(text: String) = Toast.makeText(MapView.getMapView().context, text, Toast.LENGTH_SHORT).show()

    companion object {
        /** Every size a unit can be, smallest first: crew, patrol (one dot), squad (two dots), then platoon up. */
        val SIZES =
            listOf(
                Echelon.TEAM,
                Echelon.SQUAD,
                Echelon.SECTION,
                Echelon.PLATOON,
                Echelon.COMPANY,
                Echelon.BATTALION,
                Echelon.REGIMENT,
                Echelon.BRIGADE,
            )
        const val SIZE_COLUMNS = 4
        const val SIZE_ICON_DP = 36
        private const val NAME_MAX = 24
        private const val WIDTH_DP = 380
    }
}
