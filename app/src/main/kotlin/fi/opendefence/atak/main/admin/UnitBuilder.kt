package fi.opendefence.atak.main.admin

import android.app.Dialog
import android.content.Context
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.DraftStore
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.config.Draft
import fi.opendefence.atak.main.core.config.Setup
import fi.opendefence.atak.main.core.orbat.Edit
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.OrbatUnit
import fi.opendefence.atak.main.core.orbat.Proposal
import fi.opendefence.atak.main.core.orbat.changeCount
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.UnitLevel

/**
 * The ORBAT builder: the unit picker everyone knows, on the admin's private draft, a level at a time.
 * - The dashed row adds the next unit, filled like its highest-numbered sibling or from a Finnish template; its ⋯
 *   adds something else.
 * - A row with › goes in; a row without one, and the card on top, open the unit's sheet.
 * - Every change is one Undo step, saved at once in ODMain's private files, so a closed sheet or a restart loses
 *   nothing.
 * - Nothing leaves this device: Use on this device sets the draft here, as an imported list would.
 */
internal class UnitBuilder(
    private val context: Context,
    private val look: Look,
    private val settings: Settings,
    private val store: DraftStore,
    private val back: () -> Unit,
) : DraftEdits {
    private val levels = UnitLevel(context, look)

    // The draft once the admin has changed something. Until then there is none: the builder shows the list in use as
    // it is now. A draft with no changes of its own, as after Use on this device or Throw away, follows that list too
    // ([follow]). So a list that arrives meanwhile reads as no change, and Use on this device cannot set the old one back.
    private var saved: Draft? = store.load { toast(context.getString(R.string.builder_not_read)) }
    private val draft: Draft get() = saved ?: Draft(0, null, setup(inUse()))
    override val orbat: Orbat get() = draft.setup.orbat

    // The unit whose units are shown, by id: a unit object would be stale after an edit. Null is the top. This device
    // remembers it, so Units opens where the admin left off, after a restart too.
    private var levelId: String? = (orbat.unit(settings.builderLevel()) ?: orbat.root)?.id
        set(id) {
            if (id != field) settings.setBuilderLevel(id)
            field = id
        }
    private var added: String? = null // outlined as new until the next change
    private var note: String? = null // what the last change did, until the next one
    private var sheet: Dialog? = null
    private var body: LinearLayout? = null

    /** How many changes the draft holds that this device does not use; a draft with none of its own follows first. */
    fun pending(): Int {
        follow()
        return changes()
    }

    fun show() {
        follow()
        if (sheet == null) {
            val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            body = content
            sheet = look.sheet(ScrollView(context).apply { addView(content) }, WIDTH_DP, onClose = ::closed)
        }
        render()
    }

    fun stop() {
        sheet?.dismiss()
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

    private fun render() {
        val body = body ?: return
        body.removeAllViews()
        val orbat = orbat
        val at = orbat.unit(levelId) ?: orbat.root
        levelId = at?.id
        val pending = changes()
        val title = context.getString(R.string.menu_orbat).uppercase()
        val state = context.resources.getQuantityString(R.plurals.builder_pending, pending, pending).takeIf { pending > 0 }
        body.addView(look.caption(listOfNotNull(title, state).joinToString(" · ")))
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
            home = context.getString(R.string.app_name) to ::leave,
        )
        note?.let { body.addView(look.caption(it).apply { setTextColor(Look.ACCENT) }, look.rowParams()) }
        if (at?.parent == null) {
            body.addView(look.chip(context.getString(R.string.orbat_start_over), ::startOver, Look.Kind.QUIET), look.rowParams())
        }
        val steps = draft.undos.size
        val undoLabel = if (steps == 0) context.getString(R.string.builder_undo) else context.getString(R.string.builder_undo_steps, steps)
        val useLabel = context.getString(if (pending > 0) R.string.builder_use else R.string.builder_in_use)
        val undo = look.chip(undoLabel, ::undo, enabled = steps > 0)
        val use = look.chip(useLabel, ::use, Look.Kind.STRONG, enabled = pending > 0)
        body.addView(look.grid(listOf(undo, use), 2), look.rowParams())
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

    // From the top, ‹ goes back to the menu. Android Back closes the builder, which loses nothing.
    private fun leave() {
        stop()
        back()
    }

    private fun closed() {
        sheet = null
        body = null
    }

    private fun undo() {
        val previous = draft.undo() ?: return
        added = null
        note = context.getString(R.string.builder_undone)
        save(previous)
        render()
    }

    // The draft on this device, through the settings an imported list would set; it then follows that list.
    private fun use() {
        settings.setOrbat(orbat)
        saved?.let(::save)
        added = null
        note = context.getString(R.string.builder_used)
        render()
    }

    // The list this device uses in place of the draft, as one more Undo step; it asks first, with the count.
    private fun throwAway() {
        val count = changes()
        lateinit var ask: Dialog
        val yes =
            look.once {
                ask.dismiss()
                added = null
                note = context.getString(R.string.builder_thrown_away)
                change(inUse())
                render()
            }
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(look.caption(context.resources.getQuantityString(R.plurals.builder_throw_away_ask, count, count)))
                addView(look.caption(context.getString(R.string.builder_throw_away_hint)), look.rowParams())
                val buttons =
                    listOf(
                        look.chip(context.getString(R.string.builder_keep), { ask.dismiss() }),
                        look.chip(context.getString(R.string.builder_throw), yes, Look.Kind.DESTRUCTIVE),
                    )
                addView(look.grid(buttons, 2), look.rowParams())
            }
        ask = look.sheet(body, Look.ASK_WIDTH_DP)
    }

    // [next] as the draft, one more Undo step, unless it changes nothing: an untouched draft stays none.
    private fun change(next: Orbat) {
        val now = draft
        now.edit(setup(next)).takeIf { it !== now }?.let(::save)
    }

    // [next] as the draft, marked if it is the list in use ([Draft.follow]), saved. A level that is gone, deleted or
    // undone, gives way to the nearest unit above it.
    private fun save(next: Draft) {
        val was = orbat
        val draft = next.follow(inUse())
        saved = draft
        levelId = orbat.nearest(levelId, was)?.id
        if (!store.save(draft)) toast(context.getString(R.string.builder_not_saved))
    }

    // The draft against the list in use, saved when that changes it: one with no changes of its own takes a list that
    // has come since, an import or a data package, as one more Undo step.
    private fun follow() {
        val now = saved ?: return
        now.follow(inUse()).takeIf { it !== now }?.let(::save)
    }

    private fun changes(): Int = orbat.changeCount(settings.orbat())

    // The ORBAT this device uses; never empty, which would read back as the built-in one.
    private fun inUse(): Orbat = settings.orbat().takeIf { it.units.isNotEmpty() } ?: Setup.BUILT_IN.orbat

    // The builder edits only the ORBAT: the favourites stay out of the draft, as their editor still sets them at once.
    private fun setup(orbat: Orbat) = Setup(orbat, emptyMap(), null)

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

    private companion object {
        const val WIDTH_DP = 380
    }
}
