package fi.opendefence.atak.main.send

import android.content.Context
import fi.opendefence.atak.main.PhoneLanguage
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.inbox.Display
import fi.opendefence.atak.main.core.item.shownAt
import fi.opendefence.atak.main.core.relevance.LabelStatus
import fi.opendefence.atak.main.core.send.FeedReach
import fi.opendefence.atak.main.core.send.MyMark
import fi.opendefence.atak.main.core.send.RemovedBy
import fi.opendefence.atak.main.core.send.SendState
import java.util.Calendar
import java.util.Locale

/** What the card says about a mark of mine: its title, then its last line, words only, its state's colour aside. */
internal class CardText(
    private val context: Context,
    private val reach: FeedReach,
) {
    /** A card line, amber when the user should act on it. */
    data class Line(
        val text: String,
        val amber: Boolean,
    )

    /** The card's first line: the mark's [name], without its stamp, and how many items when it is a set of [setSize]. */
    fun title(
        name: String,
        setSize: Int,
    ): String = if (setSize > 1) context.resources.getQuantityString(R.plurals.card_set, setSize, name, setSize) else name

    /**
     * The last line for [mark], under its title and description: NOT SENT while it is not sent, then what is under way;
     * a role send's line; else where it stands. [locked] when Data Sync no longer lists its feed, which then says so in
     * place of its state, [overdue] when its removal is. A send not confirmed to a feed this device may have left says
     * that instead of "not confirmed", beside Try again.
     */
    fun line(
        mark: MyMark,
        locked: Boolean,
        overdue: Boolean,
    ): Line {
        // The map label's order: a role send before a feed says where it went, else NOT SENT until TAK confirms it.
        val roles = mark.roles?.takeIf { mark.labelStatus is LabelStatus.Roles }
        if (roles != null) {
            val phones = roles.uids.size
            return Line(context.resources.getQuantityString(R.plurals.card_roles, phones, roles.roles.joinToString(", "), phones), true)
        }
        val feed = mark.feed
        // Not confirmed to a feed this device may have left: that, beside Try again, in place of "not confirmed".
        val left = feed != null && mark.state is SendState.NotConfirmed && feed in reach.left(DataSyncFeeds.writable())
        val said =
            when {
                feed == null -> state(mark, overdue)
                left -> Line(text(R.string.card_left_feed, feed.name), amber = true)
                locked -> Line(text(R.string.card_locked, feed.name), amber = false)
                else -> state(mark, overdue)
            }
        val words = listOfNotNull(text(R.string.not_sent).takeIf { mark.notSent }, said?.text).joinToString(SEP)
        return Line(words, amber = mark.notSent || said?.amber == true)
    }

    // Where [mark] stands, without NOT SENT; null when that is all there is to say.
    private fun state(
        mark: MyMark,
        overdue: Boolean,
    ): Line? =
        when (val s = mark.state) {
            SendState.Local -> {
                null
            }

            is SendState.Sending -> {
                Line(text(if (s.update) R.string.card_update_sending else R.string.card_sending, s.feed.name), false)
            }

            is SendState.Queued -> {
                Line(text(if (s.update) R.string.card_update_queued else R.string.card_queued, s.feed.name), false)
            }

            is SendState.InFeed -> {
                Line(inFeed(s), false)
            }

            is SendState.NotConfirmed -> {
                Line(text(if (s.update) R.string.card_update_not_confirmed else R.string.card_not_confirmed, s.feed.name), true)
            }

            is SendState.Changed -> {
                Line(text(R.string.card_changed, s.feed.name), true)
            }

            is SendState.Removing -> {
                removing(s, overdue)
            }

            is SendState.Removed -> {
                Line(removed(s), false)
            }

            is SendState.Handed -> {
                Line(text(R.string.card_handed), false)
            }

            is SendState.Shared -> {
                Line(text(R.string.card_shared), false)
            }
        }

    private fun inFeed(s: SendState.InFeed): String =
        s.confirmedAt?.let { text(R.string.card_confirmed, Display.ellipsised(s.feed.name, CONFIRMED_FEED), shown(it)) }
            ?: text(R.string.card_in_feed, s.feed.name)

    private fun removing(
        s: SendState.Removing,
        overdue: Boolean,
    ): Line =
        if (overdue) {
            Line(text(R.string.card_may_still_have, s.feed.name), true)
        } else {
            Line(text(R.string.card_removing, s.feed.name), false)
        }

    private fun removed(s: SendState.Removed): String =
        when (s.by) {
            RemovedBy.ME -> s.feed?.let { text(R.string.card_removed_from, it.name) } ?: text(R.string.card_removed)

            RemovedBy.FEED -> s.feed?.let { text(R.string.card_removed_by_feed, it.name) } ?: text(R.string.card_removed)

            // ATAK's own trash and anyone's delete look the same here: say what is known, never who.
            RemovedBy.OTHER -> s.feed?.let { text(R.string.card_left_in, it.name) } ?: text(R.string.card_left)
        }

    private fun text(
        id: Int,
        vararg args: Any,
    ): String = context.getString(id, *args)

    private companion object {
        const val SEP = ", "
        const val CONFIRMED_FEED = 32 // a feed's name before a ✓ and a full DTG, so the card's two lines keep the time
    }
}

/** The phone's local time of [epochMs], `1209`, where a day heading or an axis names the day: never alone. */
internal fun clock(epochMs: Long): String =
    Calendar.getInstance().run {
        timeInMillis = epochMs
        String.format(Locale.ROOT, "%02d%02d", get(Calendar.HOUR_OF_DAY), get(Calendar.MINUTE))
    }

/** When [time] was, as this phone states it: `1209` on its local day of [now], else the full DTG ([shownAt]). */
internal fun shown(
    time: Long,
    now: Long = System.currentTimeMillis(),
): String = shownAt(time, now, ::clockOffset)

/**
 * The locale dates are written in: the phone's own where it speaks the language ODMain's words are in, else that
 * language, so an sv-FI phone, which gets ODMain's English, never gets Swedish dates among them.
 */
internal fun wordsLocale(context: Context): Locale {
    val language = if (context.resources.getBoolean(R.bool.labels_in_finnish)) "fi" else "en"
    val phone = PhoneLanguage.locale(context) // ATAK's process says en_US
    return if (phone.language == language) phone else Locale.forLanguageTag(language)
}

/** How far the phone's clock runs ahead of UTC at [epochMs], in milliseconds, summer time included. */
internal fun clockOffset(epochMs: Long): Long =
    Calendar.getInstance().run {
        timeInMillis = epochMs
        (get(Calendar.ZONE_OFFSET) + get(Calendar.DST_OFFSET)).toLong()
    }
