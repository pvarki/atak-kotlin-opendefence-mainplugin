package fi.opendefence.atak.main.admin

import android.app.Dialog
import android.content.Context
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.send.Roles
import fi.opendefence.atak.main.core.send.SendTo
import fi.opendefence.atak.main.core.send.Target
import fi.opendefence.atak.main.core.send.TargetKind
import fi.opendefence.atak.main.core.send.UnitTarget
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.UnitPicker
import fi.opendefence.atak.main.send.DataSyncFeeds

/**
 * Each unit's usual targets (owner decision 2), published with the setup under `odmain_send_to`: a line per unit, or
 * for every unit, naming a feed or an ATAK role. A unit's first line is its usual target, the next its alternative; a
 * unit without lines takes its nearest parent's. Add a line, or take one out; each change is one Undo step in the
 * admin's draft ([AdminDraft]).
 */
internal class TargetsEditor(
    private val context: Context,
    private val look: Look,
    private val drafts: AdminDraft,
) {
    private var sheet: Dialog? = null

    fun show() {
        sheet?.dismiss()
        val setup = drafts.draft.setup
        val orbat = setup.orbat
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.addView(look.caption(context.getString(R.string.targets_title).uppercase()))
        body.addView(look.caption(context.getString(R.string.targets_hint)), look.rowParams())
        val lines = setup.sendTo.lines
        lines.forEachIndexed { index, line ->
            val second = index > 0 && lines.subList(0, index).any { it.unit == line.unit }
            val detail = context.getString(if (second) R.string.targets_alternative else R.string.targets_usual)
            val glyph = if (line.target.kind == TargetKind.ROLE) ROLE else FEED
            val title = context.getString(R.string.targets_line, unit(orbat, line.unit), line.target.name)
            body.addView(look.glyphRow(glyph, title, detail, { remove(line) }), look.rowParams())
        }
        val buttons =
            listOf(
                look.chip(context.getString(R.string.done), { sheet?.dismiss() }, Look.Kind.QUIET),
                look.chip(context.getString(R.string.targets_add), ::add, Look.Kind.STRONG),
            )
        body.addView(look.grid(buttons, 2), look.rowParams())
        sheet = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP)
    }

    // For which unit, or every unit; then the target.
    private fun add() {
        val sendTo = drafts.draft.setup.sendTo
        if (sendTo.lines.size >= SendTo.MAX_LINES) return toast(context.getString(R.string.targets_full, SendTo.MAX_LINES))
        sheet?.dismiss()
        val orbat = drafts.draft.setup.orbat
        UnitPicker(context, look).show(orbat, null, context.getString(R.string.targets_every) to { target(null) }) { target(it.id) }
    }

    // A feed Data Sync lists on this phone, another feed by name, or one of ATAK's roles.
    private fun target(unit: String?) {
        lateinit var pick: Dialog
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.addView(look.caption(context.getString(R.string.targets_for, unit(drafts.draft.setup.orbat, unit)).uppercase()))
        body.addView(look.caption(context.getString(R.string.send_feeds).uppercase()), look.rowParams())
        val chosen = { target: Target ->
            pick.dismiss()
            put(UnitTarget(unit, target))
        }
        DataSyncFeeds.writable().map { it.name }.filter { it.trim() == it }.distinct().sorted().forEach { name ->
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
        body.addView(look.caption(context.getString(R.string.targets_roles).uppercase()), look.rowParams())
        Roles.OFFERED.forEach { role ->
            body.addView(look.glyphRow(ROLE, role, null, { chosen(Target(TargetKind.ROLE, role)) }), look.rowParams())
        }
        body.addView(look.chip(context.getString(R.string.cancel), { pick.dismiss() }, Look.Kind.QUIET), look.rowParams())
        pick = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP)
    }

    // [line] as the last line, once: one Undo step.
    private fun put(line: UnitTarget) {
        val lines = drafts.draft.setup.sendTo.lines
        when {
            line in lines -> toast(context.getString(R.string.targets_there))
            lines.size >= SendTo.MAX_LINES -> toast(context.getString(R.string.targets_full, SendTo.MAX_LINES))
            else -> change(SendTo(lines + line))
        }
        show()
    }

    private fun remove(line: UnitTarget) {
        val title = context.getString(R.string.targets_line, unit(drafts.draft.setup.orbat, line.unit), line.target.name)
        look.confirm(
            context.getString(R.string.targets_remove, title),
            context.getString(R.string.keep),
            context.getString(R.string.targets_take_out),
        ) {
            change(SendTo(drafts.draft.setup.sendTo.lines - line))
            show()
        }
    }

    private fun change(next: SendTo) {
        if (!drafts.change(drafts.draft.setup.copy(sendTo = next))) toast(context.getString(R.string.builder_not_saved))
    }

    private fun unit(
        orbat: Orbat,
        id: String?,
    ): String = id?.let { orbat.unit(it)?.let(orbat::label) ?: it } ?: context.getString(R.string.targets_every)

    private fun toast(text: String) = Toast.makeText(MapView.getMapView().context, text, Toast.LENGTH_LONG).show()

    private companion object {
        const val WIDTH_DP = 400
        const val FEED = "↑"
        const val ROLE = "→"
    }
}
