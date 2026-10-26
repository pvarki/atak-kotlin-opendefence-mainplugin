package fi.opendefence.atak.main.admin

import android.app.Dialog
import android.content.Context
import android.widget.LinearLayout
import android.widget.Toast
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.orbat.Edit
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.OrbatUnit
import fi.opendefence.atak.main.core.orbat.Proposal
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.UnitLevel

/**
 * The ORBAT (order of battle) builder: the same level-by-level unit list as ODMain's unit picker ([UnitLevel]), on the
 * admin's private draft.
 * - The dashed row adds the next unit, filled like its highest-numbered sibling or from a Finnish template; its ⋯
 *   adds something else.
 * - A row with › goes in; a row without one, and the card on top, open the unit's sheet.
 * - Every change is one Undo step in the admin's draft ([AdminDraft]), so a closed pane or a restart loses nothing.
 * - Nothing leaves this device until the admin publishes it ([Publisher]).
 *
 * It is a page of the admin [pane]; the pane's ‹ goes back to the menu.
 */
internal class UnitBuilder(
    private val context: Context,
    private val look: Look,
    private val settings: Settings,
    private val drafts: AdminDraft,
    private val publisher: Publisher,
    private val pane: AdminPane,
) : DraftEdits,
    AdminPage {
    private val levels = UnitLevel(context, look)
    override val orbat: Orbat get() = drafts.draft.setup.orbat

    // The unit whose units are shown, by id: a unit object would be stale after an edit. Null is the top. This device
    // remembers it, so Units opens where the admin left off, after a restart too.
    private var levelId: String? = (orbat.unit(settings.builderLevel()) ?: orbat.root)?.id
        set(id) {
            if (id != field) settings.setBuilderLevel(id)
            field = id
        }
    private var added: String? = null // outlined as new until the next change
    private var note: String? = null // what the last change did, until the next one

    /** How many changes the draft holds that this device does not use; a draft with none of its own follows first. */
    fun pending(): Int = drafts.changes()

    /** [said] is what last changed the draft, e.g. an import: the builder says so until the next change. */
    fun tell(said: String) {
        added = null
        note = said
    }

    override fun apply(
        edit: Edit,
        said: (Edit.Ok) -> String?,
    ): Boolean {
        when (edit) {
            is Edit.Refused -> {
                toast(refusal(edit.reason))
                render() // fresh rows, each good for one tap again
                return false
            }

            is Edit.Ok -> {
                added = null
                note = said(edit)
                change(edit.orbat)
                render()
                return true
            }
        }
    }

    override fun add(
        parentId: String,
        proposal: Proposal,
    ) {
        apply(orbat.addFilled(parentId, proposal)) { ok ->
            added = ok.id
            val name = proposal.designation
            val under = proposal.size - 1
            val what =
                if (under == 0) {
                    context.getString(R.string.builder_added, name)
                } else {
                    context.resources.getQuantityString(R.plurals.builder_added_with, under, name, under)
                }
            listOfNotNull(what, ok.renamedFrom?.let { context.getString(R.string.builder_renamed, it, name) }).joinToString(" ")
        }
    }

    // The pane draws the builder again, the count of changes too.
    private fun render() = pane.refresh()

    override fun fill(body: LinearLayout) {
        val orbat = orbat
        val at = orbat.unit(levelId) ?: orbat.root
        levelId = at?.id
        val pending = drafts.changes()
        if (pending > 0) body.addView(look.caption(context.resources.getQuantityString(R.plurals.builder_pending, pending, pending)))
        levels.fill(
            body,
            orbat,
            at,
            ::open,
            ::edit,
            goesIn = { orbat.children(it.id).isNotEmpty() || orbat.proposal(it.id) != null },
            selected = { it.id == at?.id || it.id == added },
            detail = { detail(orbat, at, it) },
            extra = at?.let(::ghost),
        )
        note?.let { body.addView(look.caption(it).apply { setTextColor(Look.ACCENT) }, look.rowParams()) }
        if (at?.parent == null) {
            body.addView(look.chip(context.getString(R.string.orbat_start_over), ::startOver, Look.Kind.QUIET), look.rowParams())
        }
        val steps = drafts.draft.undos.size
        val undoLabel = if (steps == 0) context.getString(R.string.builder_undo) else context.getString(R.string.builder_undo_steps, steps)
        val undo = look.chip(undoLabel, ::undo, enabled = steps > 0)
        val publishable = publisher.publishable(drafts)
        val publish = look.chip(publisher.label(drafts), { publisher.ask(drafts, ::render) }, Look.Kind.STRONG, enabled = publishable)
        body.addView(look.grid(listOf(undo, publish), 2), look.rowParams())
        if (pending > 0) {
            body.addView(look.chip(context.getString(R.string.builder_throw_away), ::throwAway, Look.Kind.QUIET), look.rowParams())
        }
    }

    // The dashed row under [at], after the sibling it follows: the next unit, one tap away; null under a patrol.
    private fun ghost(at: OrbatUnit) =
        orbat.proposal(at.id)?.let { proposal ->
            val detail =
                proposal.like?.let { context.getString(R.string.builder_like, it) }
                    ?: context.resources.getQuantityString(R.plurals.menu_units, proposal.size, proposal.size).takeIf { proposal.size > 1 }
            val row =
                look.ghostRow(
                    proposal.symbol.sidc,
                    context.getString(R.string.builder_add, proposal.designation),
                    detail,
                    look.once { add(at.id, proposal) },
                    { sheets().addUnder(at.id) },
                )
            proposal.after to row
        }

    // How many units are under a row; on the card on top, that and Edit; on a unit just added, new.
    private fun detail(
        orbat: Orbat,
        at: OrbatUnit?,
        unit: OrbatUnit,
    ): String? {
        val under = orbat.subordinates(unit.id).size
        return when {
            unit.id == at?.id -> {
                val count = context.resources.getQuantityString(R.plurals.builder_under, under, under).takeIf { under > 0 }
                listOfNotNull(count, context.getString(R.string.builder_edit)).joinToString(" · ")
            }

            unit.id == added -> {
                context.getString(R.string.builder_new)
            }

            under > 0 -> {
                "$under"
            }

            else -> {
                null
            }
        }
    }

    private fun open(unit: OrbatUnit?) {
        levelId = unit?.id
        added = null
        note = null
        render()
    }

    private fun edit(unit: OrbatUnit) = UnitSheet(context, look, this, unit.id).show()

    private fun startOver() = sheets().startOver()

    private fun sheets() = TemplateSheets(context, look, this, settings)

    // Short, beside ‹ in the pane's header; how many changes the draft holds is the page's first line.
    override fun title(): String = context.getString(R.string.menu_orbat)

    private fun undo() {
        added = null
        note = context.getString(R.string.builder_undone)
        saved(orbat) { drafts.undo() }
        render()
    }

    // The list this device uses in place of the draft, as one more Undo step; it asks first, with the count.
    private fun throwAway() {
        val count = drafts.changes()
        lateinit var ask: Dialog
        val yes =
            look.once {
                ask.dismiss()
                added = null
                note = context.getString(R.string.builder_thrown_away)
                val was = orbat
                saved(was) { drafts.change(settings.inUse()) }
                render()
            }
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(look.caption(context.getString(R.string.builder_throw_away_hint)))
                val buttons =
                    listOf(
                        look.chip(context.getString(R.string.builder_keep), { ask.dismiss() }),
                        look.chip(context.getString(R.string.builder_throw), yes, Look.Kind.DESTRUCTIVE),
                    )
                addView(look.grid(buttons, 2), look.rowParams())
            }
        ask = look.sheet(body, Look.ASK_WIDTH_DP, context.resources.getQuantityString(R.plurals.builder_throw_away_ask, count, count))
    }

    // [next] as the draft's ORBAT, one more Undo step, unless it changes nothing: an untouched draft stays none.
    private fun change(next: Orbat) {
        val was = orbat
        saved(was) { drafts.change(drafts.draft.setup.copy(orbat = next)) }
    }

    // After [edit] of the draft, which held [was]: a level that is gone, deleted or undone, gives way to the nearest
    // unit above it; a draft not saved says so.
    private fun saved(
        was: Orbat,
        edit: () -> Boolean,
    ) {
        if (!edit()) toast(context.getString(R.string.builder_not_saved))
        levelId = orbat.nearest(levelId, was)?.id
    }

    private fun refusal(reason: Edit.Reason): String =
        when (reason) {
            Edit.Reason.FULL -> context.getString(R.string.builder_full, Orbat.MAX_UNITS)
            Edit.Reason.BAD_LABEL -> context.getString(R.string.bad_designation)
            Edit.Reason.DUPLICATE_NAME -> context.getString(R.string.orbat_name_taken)
            Edit.Reason.CYCLE -> context.getString(R.string.builder_cycle)
            Edit.Reason.NO_SUCH_UNIT -> context.getString(R.string.builder_gone)
            Edit.Reason.NOT_FRIENDLY -> context.getString(R.string.orbat_not_unit)
        }

    private fun toast(text: String) = Toast.makeText(MapView.getMapView().context, text, Toast.LENGTH_SHORT).show()
}
