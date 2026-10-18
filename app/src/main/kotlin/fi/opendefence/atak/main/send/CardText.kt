package fi.opendefence.atak.main.send

import android.content.Context
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.send.MyMark
import fi.opendefence.atak.main.core.send.RemovedBy
import fi.opendefence.atak.main.core.send.SendState
import java.util.Calendar
import java.util.Locale

/** What the card's first line says about a mark of mine: words only, its state's colour aside. */
internal class CardText(
    private val context: Context,
) {
    /** A card line, amber when the user should act on it. */
    data class Line(
        val text: String,
        val amber: Boolean,
    )

    /**
     * The line for [mark], called [name], in a set of [setSize] items; [locked] when Data Sync no longer lists its feed
     * as writable, [overdue] when its removal is.
     */
    fun line(
        mark: MyMark,
        name: String,
        setSize: Int,
        locked: Boolean,
        overdue: Boolean,
    ): Line {
        val feed = mark.feed?.name
        if (locked && feed != null) return Line(context.getString(R.string.card_locked, feed), amber = false)
        val roles = mark.roles
        return when (val s = mark.state) {
            SendState.Local, is SendState.Handed -> {
                if (roles !=
                    null
                ) {
                    rolesLine(name, roles.roles, roles.uids.size)
                } else {
                    local(mark, name, setSize)
                }
            }

            is SendState.Sending -> {
                Line(text(R.string.card_sending, name, s.feed.name), false)
            }

            is SendState.Queued -> {
                Line(text(R.string.card_queued, name, s.feed.name), false)
            }

            is SendState.InFeed -> {
                Line(inFeed(name, s), false)
            }

            is SendState.NotConfirmed -> {
                Line(text(R.string.card_not_confirmed, name, s.feed.name), true)
            }

            is SendState.Changed -> {
                Line(text(R.string.card_changed, name, s.feed.name), false)
            }

            is SendState.Removing -> {
                removing(name, s, overdue)
            }

            is SendState.Removed -> {
                Line(removed(name, s), false)
            }
        }
    }

    private fun local(
        mark: MyMark,
        name: String,
        setSize: Int,
    ): Line =
        when {
            mark.state is SendState.Handed -> Line(text(R.string.card_handed, name), false)
            setSize > 1 -> Line(context.resources.getQuantityString(R.plurals.card_set, setSize, name, setSize), false)
            else -> Line(text(R.string.card_only_here, name), false)
        }

    private fun rolesLine(
        name: String,
        roles: List<String>,
        phones: Int,
    ) = Line(context.resources.getQuantityString(R.plurals.card_roles, phones, name, roles.joinToString(", "), phones), true)

    private fun inFeed(
        name: String,
        s: SendState.InFeed,
    ): String =
        s.confirmedAt?.let { text(R.string.card_confirmed, name, s.feed.name, clock(it)) } ?: text(R.string.card_in_feed, name, s.feed.name)

    private fun removing(
        name: String,
        s: SendState.Removing,
        overdue: Boolean,
    ): Line =
        if (overdue) {
            Line(text(R.string.card_may_still_have, name, s.feed.name), true)
        } else {
            Line(text(R.string.card_removing, name, s.feed.name), false)
        }

    private fun removed(
        name: String,
        s: SendState.Removed,
    ): String =
        when (s.by) {
            RemovedBy.ME -> s.feed?.let { text(R.string.card_removed_from, name, it.name) } ?: text(R.string.card_removed, name)

            RemovedBy.FEED -> s.feed?.let { text(R.string.card_removed_by_feed, name, it.name) } ?: text(R.string.card_removed, name)

            // ATAK's own trash and anyone's delete look the same here: say what is known, never who.
            RemovedBy.OTHER -> s.feed?.let { text(R.string.card_left_in, name, it.name) } ?: text(R.string.card_left, name)
        }

    private fun text(
        id: Int,
        vararg args: Any,
    ): String = context.getString(id, *args)

    // The local time of [epochMs], as the card shows a ✓.
    private fun clock(epochMs: Long): String =
        Calendar.getInstance().run {
            timeInMillis = epochMs
            String.format(Locale.ROOT, "%02d:%02d", get(Calendar.HOUR_OF_DAY), get(Calendar.MINUTE))
        }
}
