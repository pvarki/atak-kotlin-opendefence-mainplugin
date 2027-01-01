package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.handoff.FiresApi
import fi.opendefence.atak.main.core.inbox.Display
import fi.opendefence.atak.main.core.inbox.InboxPost
import fi.opendefence.atak.main.core.inbox.Post
import fi.opendefence.atak.main.core.item.Answer
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.RequestState

/** The latest answer [OwnRequests] applied to a request. */
data class Latest(
    val state: RequestState,
    /** The plugin's line, a text of 1 to [Answer.MAX_LINE] characters. */
    val line: String,
    /** The plugin's label. */
    val by: String,
    /** When the answer was made, epoch milliseconds: what orders two answers that no legal move orders. */
    val at: Long,
    /**
     * When the `acc` was made that an `rcv` last opened again, epoch milliseconds, or 0: an answer made then or before is
     * an old copy, which would close the request once more.
     */
    val spent: Long = 0,
)

/** How far a request this device made has come: it waits for a TAK server, went, never went, or its carrier left the feed. */
sealed interface Phase {
    /** Made while no TAK server was connected: it goes to [feed] once one is ([OwnRequests.take]). */
    data class Waiting(
        val feed: Feed,
    ) : Phase

    /** It went, or never had to wait: answers count. */
    data object Went : Phase

    /** It never went: after the wait for a server its feed was not writable, or its lapse had passed. */
    data object Unsent : Phase

    /** It went, and its carrier left the feed: deleted from it, as my feed's history says ([OwnRequests.leftFeed]). */
    data object Removed : Phase

    /** [Removed], and a newer answer came since: the row follows its answers again. */
    data object Followed : Phase
}

/** A request this device made: it, the plugin's label, the mark's name, when it was asked and its latest answer, if one was applied. */
data class Own(
    val request: Request,
    /** The label of the fires plugin asked, as the asker saw it: a text of 1 to [FiresApi.MAX_LABEL] characters. */
    val label: String,
    /** The mark's name as the map holds it, with its placing stamp if any. */
    val name: String,
    /** When it was asked, epoch milliseconds. */
    val asked: Long,
    val latest: Latest? = null,
    /** How far it has come. */
    val phase: Phase = Phase.Went,
) {
    /** Whether it went, though its carrier may have left the feed since: a request that waits or never went did not. */
    val went: Boolean get() = phase == Phase.Went || phase == Phase.Removed || phase == Phase.Followed

    /** Where it stands: [RequestState.SENT] until an answer came. */
    val state: RequestState get() = latest?.state ?: RequestState.SENT

    /**
     * Whether it stands at `snt` or `rcv` [FireRequest.LAPSE_S] after its asking, as of [now], epoch milliseconds; a
     * request opened again too. One that waits for a server, or never went, does not lapse: it never reached a plugin.
     */
    fun lapsed(now: Long): Boolean =
        went &&
            (state == RequestState.SENT || state == RequestState.RECEIVED) && now >= asked + FireRequest.LAPSE_S * MS_PER_S

    /**
     * Whether it still waits for a server after its [FireRequest.LAPSE_S], as of [now], epoch milliseconds: it is never
     * sent, though the wait for a server has not settled it yet ([OwnRequests.take]).
     */
    fun expired(now: Long): Boolean = phase is Phase.Waiting && now >= asked + FireRequest.LAPSE_S * MS_PER_S

    /** Whether it waits for a server and may still go, as of [now], epoch milliseconds: not yet [expired]. */
    fun waits(now: Long): Boolean = phase is Phase.Waiting && !expired(now)
}

/** The words a Sent row shows in place of its state word, ODMain's own, in the user's language. */
data class OwnLines(
    val lapsed: String,
    val waiting: String,
    val notSent: String,
    val removed: String,
    /**
     * The words for a request the feed named [feed] did not confirm, as the Sent row says them: with the advice to join
     * the feed again only for a feed this device may have left ([FeedReach]).
     */
    val unconfirmed: (feed: String) -> String,
)

/**
 * One row of the Inbox under Sent: [own], whether it [lapsed], whether it is [expired], whether it was read back at
 * start ([OwnRequests.restore]), as [restored], and the name of the feed that did not confirm it, as [unconfirmed].
 */
data class OwnRow(
    val own: Own,
    val lapsed: Boolean,
    val expired: Boolean = false,
    val restored: Boolean = false,
    val unconfirmed: String? = null,
) {
    /**
     * Its Inbox post, from ODMain itself: the plugin's label, `: ` and the mark's name; under it the first that applies:
     * - [OwnLines.removed], once its carrier left the feed and until a newer answer comes ([Phase.Removed]);
     * - [OwnLines.notSent], when it never went or is [expired];
     * - [OwnLines.waiting], while it waits for a TAK server;
     * - [OwnLines.lapsed], once it lapsed;
     * - [OwnLines.unconfirmed], when the feed did not confirm it ([unconfirmed]);
     * - the latest answer's line alone, as `Launched` (an answer's line is as long as a post's may be);
     * - nothing, and the state word stands.
     *
     * A line over [InboxPost.MAX_OWN_LINE] characters is cut with an ellipsis, so a row never stays as it was for a long
     * word. Null when that line is no text the Inbox may show.
     */
    fun post(lines: OwnLines): Post? {
        val latest = own.latest
        val line =
            when {
                own.phase == Phase.Removed -> lines.removed
                own.phase == Phase.Unsent || expired -> lines.notSent
                own.phase is Phase.Waiting -> lines.waiting
                lapsed -> lines.lapsed
                unconfirmed != null -> lines.unconfirmed(unconfirmed)
                latest != null -> latest.line
                else -> null
            }
        return try {
            val cut = line?.let { Display.ellipsised(it, InboxPost.MAX_OWN_LINE) }
            InboxPost.of(own.request, own.state, FireRequest.title(own.label, own.name), cut)
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /**
     * When its post is dated, epoch milliseconds, or null for the time it is posted: while it waits for a TAK server, when
     * it was asked; once it lapsed (and reads [OwnLines.lapsed]), when its [FireRequest.LAPSE_S] ended, not when its
     * latest answer came. A row that is [back], posted for the first time since a restart, is dated by what it last did:
     * its latest answer, else its asking.
     */
    fun at(back: Boolean): Long? =
        when {
            own.phase is Phase.Waiting && !expired -> own.asked
            lapsed && own.phase != Phase.Removed -> own.asked + FireRequest.LAPSE_S * MS_PER_S
            back -> own.latest?.at ?: own.asked
            else -> null
        }
}

/**
 * The fire requests this device made, and how each is going (`contract/README.md`, The answer): the Inbox's Sent rows.
 * An answer counts only for a request made here that went, as a legal next state, or as a newer one that updates the
 * line or opens an accepted request again ([RequestState.canStepTo]); answers are not signed, so one proves nothing
 * about who sent it. A request made while no TAK server was connected waits for one ([hold], [take]) and goes after it,
 * or is taken back ([cancel]). At most [MAX_ROWS] are held, the oldest dropped first, and one is kept up to a day after
 * its asking. Not thread-safe: use it on the map's thread.
 */
class OwnRequests {
    private val held = LinkedHashMap<String, Own>()

    /** What TAK's change notices confirmed of the carriers of the requests that went, and what they did not in time. */
    val checks = CarrierChecks()

    // The ids read back at start ([restore]): their rows are posted read, and dated by what they did.
    private val back = HashSet<String>()

    /**
     * Holds [request], just made, to the plugin [label], for the mark [name], asked at [now], epoch milliseconds, unless
     * its asking time says other. The number of held requests ([hold]) it pushed out over [MAX_ROWS], for the refusal
     * count.
     */
    fun add(
        request: Request,
        label: String,
        name: String,
        now: Long,
    ): Int {
        held.values.removeAll { now >= it.asked + KEEP_MS }
        if (request.id in held) return 0
        held[request.id] = Own(request, label, name, request.asked?.times(MS_PER_S) ?: now)
        var pushed = 0
        while (held.size > MAX_ROWS) {
            if (held.remove(held.keys.first())?.phase is Phase.Waiting) pushed++
        }
        return pushed
    }

    /** Holds the request [id], made here, for [feed] until a TAK server is connected. False when it is not one made here. */
    fun hold(
        id: String,
        feed: Feed,
    ): Boolean {
        val own = held[id] ?: return false
        held[id] = own.copy(phase = Phase.Waiting(feed))
        return true
    }

    /** The requests held for a TAK server, oldest first. */
    val waiting: List<Own> get() = held.values.filter { it.phase is Phase.Waiting }

    /**
     * The requests kept over a restart ([HeldText]), oldest first: those that wait for a TAK server, and those that went,
     * for their Sent rows. One that never went ([Phase.Unsent]) is not.
     */
    val kept: List<Own> get() = held.values.filter { it.phase != Phase.Unsent }

    /** A request read back at start ([HeldText]), one that waits or one that went; false for one known already, or over [MAX_ROWS]. */
    fun restore(own: Own): Boolean {
        if (own.request.id in held || held.size >= MAX_ROWS) return false
        held[own.request.id] = own
        back += own.request.id
        return true
    }

    /** Takes back the held request [id], which then never goes. False when it is not held. */
    fun cancel(id: String): Boolean {
        if (held[id]?.phase !is Phase.Waiting) return false
        held.remove(id)
        return true
    }

    /**
     * After the wait for a server, as of [now], epoch milliseconds: the held requests that go now, by feed, each no
     * longer held. One whose lapse passed ([Own.expired]) is never sent ([Phase.Unsent]), whether its carrier is on the
     * map or not, so the user sees what happened. Of the rest, one whose carrier is not [onMap] (by request id) is
     * taken back, and one whose feed is not [ready], no TAK server that holds it being connected, keeps waiting, listed
     * or not: Data Sync may not list the feed while its server is down. Of the others, one whose feed is not in
     * [writable] is never sent.
     */
    fun take(
        writable: Set<Feed>,
        ready: (Feed) -> Boolean,
        onMap: (String) -> Boolean,
        now: Long,
    ): Map<Feed, List<Own>> {
        val going = LinkedHashMap<Feed, MutableList<Own>>()
        for (own in waiting) {
            val id = own.request.id
            val feed = (own.phase as? Phase.Waiting)?.feed ?: continue
            when {
                own.expired(now) -> {
                    held[id] = own.copy(phase = Phase.Unsent)
                }

                !onMap(id) -> {
                    held.remove(id)
                }

                !ready(feed) -> {
                    // its server is down: it waits on
                }

                feed !in writable -> {
                    held[id] = own.copy(phase = Phase.Unsent)
                }

                else -> {
                    going.getOrPut(feed) { ArrayList() }.add(own.copy(phase = Phase.Went).also { held[id] = it })
                }
            }
        }
        return going
    }

    /**
     * Notes the requests whose carrier (`odmain-req-` and its id) the history of my feed [feed] in [tags] says left it:
     * each is [Phase.Removed] from then on, whatever answer came before, until a newer one comes ([apply]). A change
     * notice never does: any member of the feed can send one, and it only has the history read early. Nor does another
     * feed's history: any member of that feed can add a carrier's uid there and remove it. A carrier that leaves the
     * map for any other reason leaves its row as it was, and so does a request that waits for a server or never went.
     * Whether any row changed.
     */
    fun leftFeed(
        tags: FeedTags,
        feed: String,
    ): Boolean {
        var changed = false
        for ((id, own) in held.entries.toList()) {
            if (own.phase != Phase.Went) continue
            val uid = FireRequest.uid(id)
            val said = tags.history(uid)
            if (said != null && said.feed == feed && said.removed) {
                held[id] = own.copy(phase = Phase.Removed)
                changed = true
            }
        }
        return changed
    }

    /** Takes the request [id] back: it never went out. */
    fun forget(id: String) {
        held.remove(id)
    }

    /** Whether this device made the request [id]. */
    fun has(id: String): Boolean = id in held

    /** The request [id], if this device made it. */
    operator fun get(id: String): Own? = held[id]

    /**
     * Applies [answer], made at [at], epoch milliseconds, and returns true; or returns false and changes nothing: not a
     * request made here, not a legal next state ([RequestState.canMoveTo]) nor an answer newer than the latest that may
     * follow it ([RequestState.canStepTo]), or one made no later than the `acc` that was opened again ([Latest.spent]),
     * or, while it is open again, than the latest `rcv`. An answer is dated by its sender's clock, which is its own
     * word: it counts as made at [now], epoch milliseconds, when that is later, so a clock far ahead blocks no later
     * answer and what is kept is always read back ([HeldText]).
     */
    fun apply(
        answer: Answer,
        at: Long,
        now: Long,
    ): Boolean {
        val own = held[answer.requestId] ?: return false
        if (!own.went) return false
        val made = minOf(at, now)
        val latest = own.latest
        // While an `rcv` has the request open again, only what is newer than it counts: an `acc` held offline may come late.
        val reopened = latest != null && latest.spent > 0 && latest.state == RequestState.RECEIVED
        if (latest != null && made <= if (reopened) latest.at else latest.spent) return false
        val moves = own.state.canMoveTo(answer.state) || (latest != null && own.state.canStepTo(answer.state) && made > latest.at)
        if (!moves) return false
        val again = latest != null && latest.state == RequestState.ACCEPTED && answer.state == RequestState.RECEIVED
        val spent = if (again) latest.at else latest?.spent ?: 0
        val phase = if (own.phase == Phase.Removed) Phase.Followed else own.phase
        held[answer.requestId] = own.copy(latest = Latest(answer.state, answer.line, answer.by, made, spent), phase = phase)
        return true
    }

    /**
     * The feed that did not confirm the request [id], as of [now], epoch milliseconds: no change notice said this device
     * added its carrier within the time ([CarrierChecks]). Only a request that went and has not lapsed: one that waits for a
     * server, never went or was removed from its feed is never flagged, and Try again is pointless once it lapsed.
     */
    fun unconfirmed(
        id: String,
        now: Long,
    ): Feed? {
        val own = held[id]?.takeIf { it.phase == Phase.Went && !it.lapsed(now) } ?: return null
        return checks.failed(FireRequest.uid(own.request.id))
    }

    /** The ids of the requests that lapsed as of [now], epoch milliseconds. */
    fun lapsed(now: Long): Set<String> = held.values.filter { it.lapsed(now) }.mapTo(LinkedHashSet()) { it.request.id }

    /** The Inbox's Sent rows as of [now], epoch milliseconds, newest first. A request is a row up to a day after its asking. */
    fun rows(now: Long): List<OwnRow> =
        held.values
            .filter { now < it.asked + KEEP_MS }
            .reversed()
            .sortedByDescending { it.asked }
            .map { OwnRow(it, it.lapsed(now), it.expired(now), it.request.id in back, unconfirmed(it.request.id, now)?.name) }

    companion object {
        const val MAX_ROWS = 50

        // How long a request stays after its asking: the longest an Inbox post lives.
        private const val KEEP_MS = InboxPost.TTL_MAX_MS
    }
}

private const val MS_PER_S = 1_000L
