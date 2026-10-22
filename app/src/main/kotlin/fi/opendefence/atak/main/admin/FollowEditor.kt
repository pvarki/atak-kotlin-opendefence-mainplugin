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
import fi.opendefence.atak.main.core.send.FeedAccess
import fi.opendefence.atak.main.core.send.FeedDirectory
import fi.opendefence.atak.main.core.send.FeedsToFollow
import fi.opendefence.atak.main.core.send.Target
import fi.opendefence.atak.main.core.send.TargetKind
import fi.opendefence.atak.main.core.send.UnitFeed
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.UnitPicker

/**
 * The feeds each unit follows, published with the setup under `odmain_feeds`: a line per unit, or for every unit,
 * naming a feed. Each phone checks its unit's lines, those of every unit above it and its usual targets' feeds against
 * what it is subscribed to, and says which are missing; ODMain subscribes to nothing. A line comes from the server's
 * open feed list as last read ([directory]), or by name for a feed only an invitation lets users in, which that
 * list never shows; a row says which, from the same list. A row tap takes it out. Each change is one Undo step in the
 * admin's draft ([AdminDraft]). It is a page of the admin [pane]; the pickers open as sheets over it.
 */
internal class FollowEditor(
    private val context: Context,
    private val look: Look,
    private val drafts: AdminDraft,
    private val pane: AdminPane,
    /** The last good open feed list from the bound server, or null before the first: read again at each draw. */
    private val directory: () -> FeedDirectory?,
) : AdminPage {
    override fun title(): String = context.getString(R.string.follow_cell) // short, beside ‹ in the header

    override fun fill(body: LinearLayout) {
        val setup = drafts.draft.setup
        val list = directory()
        body.addView(look.caption(context.getString(R.string.follow_hint)))
        setup.feeds.lines.forEach { line ->
            val access = list?.access(line.name) ?: FeedAccess.UNKNOWN
            body.addView(look.glyphRow(FEED, title(setup, line), detail(access), { remove(line) }), look.rowParams())
            if (access == FeedAccess.INVITE_ONLY) body.addView(look.caption(context.getString(R.string.follow_invite_hint)))
        }
        body.addView(look.chip(context.getString(R.string.targets_add), ::add, Look.Kind.STRONG), look.rowParams())
    }

    // For which unit, Every unit on top; then the feed.
    private fun add() {
        val setup = drafts.draft.setup
        val full = setup.feeds.lines.size >= FeedsToFollow.MAX_LINES
        if (full) return toast(context.getString(R.string.targets_full, FeedsToFollow.MAX_LINES))
        val every = context.getString(R.string.targets_every) to { feed(null) }
        UnitPicker(context, look).show(setup.orbat, null, every, onTop = true) { feed(it.id) }
    }

    // A feed on the server's open list that none in the setup looks like, read-only ones marked; then another by name.
    private fun feed(unit: String?) {
        lateinit var pick: Dialog
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.addView(look.heading(context.getString(R.string.follow_listed)))
        val list = directory()
        if (list == null) body.addView(look.caption(context.getString(R.string.follow_not_read)), look.rowParams())
        val listed = list?.feeds.orEmpty().associateBy { it.name }
        Target.feedChoices(listed.keys, drafts.draft.setup.feedNames).forEach { name ->
            val detail = if (listed[name]?.readOnly == true) context.getString(R.string.follow_read_only) else null
            val row =
                look.glyphRow(FEED, name, detail, {
                    pick.dismiss()
                    put(UnitFeed(unit, name))
                })
            body.addView(row, look.rowParams())
        }
        val other =
            look.chip(context.getString(R.string.targets_other_feed), {
                pick.dismiss()
                look.ask(context.getString(R.string.targets_feed_name), "") { typed ->
                    val fits = Target.of(TargetKind.FEED, typed) != null
                    if (fits) put(UnitFeed(unit, typed)) else toast(context.getString(R.string.targets_bad_name))
                    fits
                }
            }, Look.Kind.QUIET)
        body.addView(other, look.rowParams())
        body.addView(look.cancel { pick.dismiss() }, look.rowParams())
        val title = context.getString(R.string.targets_for, lineUnit(context, drafts.draft.setup.orbat, unit))
        pick = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP, title)
    }

    // [line] as the last line, unless the setup refuses it: one Undo step.
    private fun put(line: UnitFeed) {
        val setup = drafts.draft.setup
        val listed = directory()?.feeds.orEmpty().mapTo(HashSet()) { it.name }
        when (setup.followRefusal(line, listed)) {
            null -> change(setup.withFeed(line))
            LineRefusal.NO_UNIT -> toast(context.getString(R.string.line_no_unit))
            LineRefusal.THERE -> toast(context.getString(R.string.targets_there))
            LineRefusal.FULL -> toast(context.getString(R.string.targets_full, FeedsToFollow.MAX_LINES))
            LineRefusal.LOOKALIKE -> toast(context.getString(R.string.follow_lookalike))
            LineRefusal.TOO_MANY -> toast(tooMany(context, setup, setup.withFeed(line)))
        }
        pane.refresh()
    }

    private fun remove(line: UnitFeed) {
        look.confirm(
            context.getString(R.string.targets_remove, title(drafts.draft.setup, line)),
            context.getString(R.string.keep),
            context.getString(R.string.targets_take_out),
        ) {
            val setup = drafts.draft.setup
            change(setup.copy(feeds = FeedsToFollow(setup.feeds.lines - line)))
            pane.refresh()
        }
    }

    private fun change(next: Setup) {
        if (!drafts.change(next)) toast(context.getString(R.string.builder_not_saved))
    }

    private fun title(
        setup: Setup,
        line: UnitFeed,
    ): String = context.getString(R.string.targets_line, lineUnit(context, setup.orbat, line.unit), line.name)

    // What the list says of a line's feed, at the row's end: open and not known say nothing.
    private fun detail(access: FeedAccess): String? =
        when (access) {
            FeedAccess.READ_ONLY -> context.getString(R.string.follow_read_only)
            FeedAccess.INVITE_ONLY -> context.getString(R.string.follow_invite_only)
            FeedAccess.OPEN, FeedAccess.UNKNOWN -> null
        }

    private fun toast(text: String) = Toast.makeText(MapView.getMapView().context, text, Toast.LENGTH_LONG).show()

    private companion object {
        const val WIDTH_DP = 400
        const val FEED = "▤"
    }
}
