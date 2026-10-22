package fi.opendefence.atak.main.admin

import android.app.Dialog
import android.content.Context
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.config.LineRefusal
import fi.opendefence.atak.main.core.config.Setup
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.send.FeedsToFollow
import fi.opendefence.atak.main.core.send.Roles
import fi.opendefence.atak.main.core.send.SendTo
import fi.opendefence.atak.main.core.send.Target
import fi.opendefence.atak.main.core.send.TargetKind
import fi.opendefence.atak.main.core.send.UnitTarget
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.UnitPicker
import fi.opendefence.atak.main.send.DataSyncFeeds

/**
 * Each unit's usual targets, published with the setup under `odmain_send_to`: a line per unit, or
 * for every unit, naming a feed or an ATAK role. A unit's first line is its usual target, the next its alternative; a
 * unit without lines takes its nearest parent's. Add a line, or take one out; each change is one Undo step in the
 * admin's draft ([AdminDraft]). It is a page of the admin [pane]; the pickers open as sheets over it.
 */
internal class TargetsEditor(
    private val context: Context,
    private val look: Look,
    private val drafts: AdminDraft,
    private val pane: AdminPane,
) : AdminPage {
    override fun title(): String = context.getString(R.string.targets_cell) // short, beside ‹ in the header

    override fun fill(body: LinearLayout) {
        val setup = drafts.draft.setup
        val orbat = setup.orbat
        body.addView(look.caption(context.getString(R.string.targets_hint)))
        val lines = setup.sendTo.lines
        lines.forEachIndexed { index, line ->
            val second = index > 0 && lines.subList(0, index).any { it.unit == line.unit }
            val detail = context.getString(if (second) R.string.targets_alternative else R.string.targets_usual)
            val glyph = if (line.target.kind == TargetKind.ROLE) ROLE else FEED
            val title = context.getString(R.string.targets_line, lineUnit(context, orbat, line.unit), line.target.name)
            body.addView(look.glyphRow(glyph, title, detail, { remove(line) }), look.rowParams())
        }
        body.addView(look.chip(context.getString(R.string.targets_add), ::add, Look.Kind.STRONG), look.rowParams())
    }

    // For which unit, or every unit; then the target.
    private fun add() {
        val sendTo = drafts.draft.setup.sendTo
        if (sendTo.lines.size >= SendTo.MAX_LINES) return toast(context.getString(R.string.targets_full, SendTo.MAX_LINES))
        val orbat = drafts.draft.setup.orbat
        UnitPicker(context, look).show(orbat, null, context.getString(R.string.targets_every) to { target(null) }) { target(it.id) }
    }

    // A feed Data Sync lists on this phone that no other looks like, nor one in the setup; another feed by name; or one
    // of ATAK's roles.
    private fun target(unit: String?) {
        lateinit var pick: Dialog
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.addView(look.heading(context.getString(R.string.send_feeds)))
        val chosen = { target: Target ->
            pick.dismiss()
            put(UnitTarget(unit, target))
        }
        Target.feedChoices(DataSyncFeeds.writable().map { it.name }, drafts.draft.setup.feedNames).forEach { name ->
            body.addView(look.glyphRow(FEED, name, null, { chosen(Target(TargetKind.FEED, name)) }), look.rowParams())
        }
        val other =
            look.chip(context.getString(R.string.targets_other_feed), {
                pick.dismiss()
                look.ask(context.getString(R.string.targets_feed_name), "") { typed ->
                    val target = Target.of(TargetKind.FEED, typed.trim())
                    if (target == null) toast(context.getString(R.string.targets_bad_name))
                    target?.let { put(UnitTarget(unit, it)) }
                    target != null
                }
            }, Look.Kind.QUIET)
        body.addView(other, look.rowParams())
        body.addView(look.heading(context.getString(R.string.targets_roles)), look.rowParams())
        Roles.ATAK.forEach { role ->
            body.addView(look.glyphRow(ROLE, role, null, { chosen(Target(TargetKind.ROLE, role)) }), look.rowParams())
        }
        body.addView(look.cancel { pick.dismiss() }, look.rowParams())
        val title = context.getString(R.string.targets_for, lineUnit(context, drafts.draft.setup.orbat, unit))
        pick = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP, title)
    }

    // [line] as the last line, unless the setup refuses it: one Undo step.
    private fun put(line: UnitTarget) {
        val setup = drafts.draft.setup
        when (setup.targetRefusal(line)) {
            null -> change(setup.withTarget(line))
            LineRefusal.NO_UNIT -> toast(context.getString(R.string.line_no_unit))
            LineRefusal.THERE -> toast(context.getString(R.string.targets_there))
            LineRefusal.FULL -> toast(context.getString(R.string.targets_full, SendTo.MAX_LINES))
            LineRefusal.LOOKALIKE -> toast(context.getString(R.string.targets_lookalike))
            LineRefusal.TOO_MANY -> toast(tooMany(context, setup, setup.withTarget(line)))
        }
        pane.refresh()
    }

    private fun remove(line: UnitTarget) {
        val title = context.getString(R.string.targets_line, lineUnit(context, drafts.draft.setup.orbat, line.unit), line.target.name)
        look.confirm(
            context.getString(R.string.targets_remove, title),
            context.getString(R.string.keep),
            context.getString(R.string.targets_take_out),
        ) {
            val setup = drafts.draft.setup
            change(setup.copy(sendTo = SendTo(setup.sendTo.lines - line)))
            pane.refresh()
        }
    }

    private fun change(next: Setup) {
        if (!drafts.change(next)) toast(context.getString(R.string.builder_not_saved))
    }

    private fun toast(text: String) = Toast.makeText(MapView.getMapView().context, text, Toast.LENGTH_LONG).show()

    private companion object {
        const val WIDTH_DP = 400
        const val FEED = "↑"
        const val ROLE = "→"
    }
}

/** A line's unit as the admin's pages show it: its label in [orbat], its id if it is not there, or Every unit. */
internal fun lineUnit(
    context: Context,
    orbat: Orbat,
    id: String?,
): String = id?.let { orbat.unit(it)?.let(orbat::label) ?: it } ?: context.getString(R.string.targets_every)

/** Why an admin's page refused a line that takes a unit over the cap ([Setup.overCap]): the first such unit in [next]. */
internal fun tooMany(
    context: Context,
    setup: Setup,
    next: Setup,
): String {
    val unit = lineUnit(context, next.orbat, setup.overCap(next).firstOrNull())
    return context.getString(R.string.line_too_many, unit, FeedsToFollow.MAX_UNIT)
}
