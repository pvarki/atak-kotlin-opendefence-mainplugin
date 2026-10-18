package fi.opendefence.atak.main.send

import android.content.Context
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.send.Mute
import fi.opendefence.atak.main.core.send.MyMark
import fi.opendefence.atak.main.core.send.SheetRow
import fi.opendefence.atak.main.core.send.TargetKind
import fi.opendefence.atak.main.core.send.UsualFrom
import fi.opendefence.atak.main.core.symbol.Identity

/** What Send to… and the card say about a target: its chip, and why it is muted. Words only. */
internal class SendText(
    private val context: Context,
) {
    /** The card's last chip for [row]: ↑ a feed, → a role. */
    fun chip(row: SheetRow): String =
        context.getString(if (row.target.kind == TargetKind.ROLE) R.string.usual_chip_role else R.string.usual_chip, row.label)

    /** Why [row] is muted, for [mark] when one is meant: a tap on it says this, and nothing is sent. */
    fun reason(
        row: SheetRow,
        mark: MyMark?,
    ): String =
        when (row.mute) {
            Mute.NOT_IN_IT -> context.getString(R.string.send_not_in_it, row.target.name)
            Mute.NO_DATA_SYNC -> context.getString(R.string.send_no_data_sync)
            Mute.TWO_FEEDS -> context.getString(R.string.send_two_feeds, row.target.name)
            Mute.NOBODY_ONLINE -> context.getString(R.string.send_nobody_online, row.target.name)
            Mute.OFFLINE -> context.getString(R.string.send_offline)
            Mute.IN_A_FEED -> context.getString(R.string.send_in_a_feed, mark?.feed?.name.orEmpty())
            null -> ""
        }

    /** A muted row's few words at its end. */
    fun short(
        row: SheetRow,
        mark: MyMark?,
    ): String =
        when (row.mute) {
            Mute.NOT_IN_IT -> context.getString(R.string.send_short_not_in_it)
            Mute.NO_DATA_SYNC -> context.getString(R.string.send_short_no_data_sync)
            Mute.TWO_FEEDS -> context.getString(R.string.send_short_two_feeds)
            Mute.NOBODY_ONLINE -> context.resources.getQuantityString(R.plurals.send_online, 0, 0)
            Mute.OFFLINE -> context.getString(R.string.send_short_offline)
            Mute.IN_A_FEED -> context.getString(R.string.send_short_in_a_feed, mark?.feed?.name.orEmpty())
            null -> ""
        }

    /**
     * The usual row's caption, honest about where it comes from: the admin's target for my unit, or the one used last
     * for this kind of mark.
     */
    fun usual(
        from: UsualFrom?,
        row: SheetRow,
        mark: MyMark?,
    ): String? =
        when (from) {
            UsualFrom.UNIT -> {
                context.getString(if (row.target.kind == TargetKind.ROLE) R.string.send_usual_role else R.string.send_usual_feed)
            }

            UsualFrom.LAST_USED -> {
                when (mark?.identity) {
                    Identity.FRIEND -> context.getString(R.string.send_last_friendly)
                    Identity.NEUTRAL -> context.getString(R.string.send_last_neutral)
                    else -> context.getString(R.string.send_last_enemy)
                }
            }

            null -> {
                null
            }
        }

    /** What the card says when a tap sent nothing: [row]'s target no longer takes the mark. */
    fun notSent(row: SheetRow): String = context.getString(R.string.send_not_sent, row.label)
}
