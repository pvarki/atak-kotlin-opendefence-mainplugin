package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.relevance.Freshness
import fi.opendefence.atak.main.core.relevance.STALE_HOURS_DEFAULT
import fi.opendefence.atak.main.core.relevance.lifetimeMs

/** What a call did to a row. */
enum class Change {
    /** Nothing: not an enemy, mine and new, the same copy again, bad, or over a cap. */
    IGNORED,

    /** Held or updated in place, nothing new to read. */
    SILENT,

    /** New in a band, unread. */
    RAISED,

    /** Into a closer band, unknown turned hostile, now firing, or grown: unread again, on top. */
    ESCALATED,

    /** Changed materially ([FeedInbox.material]), whatever its time, or fresh after held back stale unread: unread again, on top. */
    RESEEN,

    /** Now friendly, neutral or without an identity: amber and off the badge, gone after ten minutes. */
    TURNED,

    /** Gone from the map: amber and off the badge, gone after ten minutes. */
    REMOVED,
}

/** The Inbox's sections, top first. Each lists newest first, by its rows' last material change. */
enum class Section {
    FOR_YOU,
    SENT,
    CLOSE,
    NEAR,
    AREA,

    /** Without a fix: every fresh report outside my unit's area, with no distances. */
    NO_FIX,
    OLDER,
}

/** Whether a report is still on the map as an enemy. */
enum class Standing {
    LIVE,
    REMOVED,
    TURNED,
}

/** Where I am and what counts, at one moment: what the Inbox measures against. */
data class Situation(
    /** My position; null without a fix. */
    val me: Fix?,
    /** My unit's area; null while my unit is not set. */
    val area: UnitArea?,
    /** Epoch milliseconds. */
    val now: Long,
    /** ENEMY NEAR ME, metres. */
    val radius: Int = InboxPrefs.RADIUS_DEFAULT,
    /** How long an observation lives, from the admin's stale hours. */
    val lifetime: Long = lifetimeMs(STALE_HOURS_DEFAULT),
) {
    init {
        require(radius > 0 && lifetime > 0) { "a radius and a lifetime" }
    }
}

/** One row of the Inbox. */
sealed interface Row {
    val key: String
    val unread: Boolean

    /** The last material change, epoch milliseconds: rows list newest first by it. */
    val since: Long
}

/** An enemy report, as the Inbox holds it. */
data class Report(
    /** The latest copy. */
    val sighting: Sighting,
    override val unread: Boolean,
    override val since: Long,
    /** [Sighting.time]: when it was observed, never later than it arrived. */
    val time: Long,
    val band: Band,
    val freshness: Freshness,
    val standing: Standing,
    /** Metres from me, 0 when I am on or inside it; null without a fix. */
    val distance: Double?,
    /** Degrees true from me to its nearest point; null without a fix, or on or inside it ('Here'). */
    val bearing: Int?,
    /** Metres it has moved since it was first reported here, when more than [FeedInbox.MOVED_M]. */
    val moved: Double?,
    /** When it was removed or turned, epoch milliseconds. */
    val goneAt: Long?,
) : Row {
    override val key: String get() = sighting.uid
}

/** A family plugin's post, or one of ODMain's own requests. */
data class Notice(
    val post: Post,
    override val unread: Boolean,
    override val since: Long,
    /** When it lapses unless its source posts it again, epoch milliseconds. */
    val expiresAt: Long,
) : Row {
    override val key: String get() = post.key
}
