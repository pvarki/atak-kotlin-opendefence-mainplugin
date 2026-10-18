package fi.opendefence.atak.main.core.send

/** A chip on the after-place card. */
enum class Chip {
    UNDO,
    EDIT,

    /** Opens Send to…. */
    SEND_TO,

    /** Sends straight to the usual target (owner decision 1): last, and the strongest. */
    USUAL,

    /** Sends to the same feed again, after no notice came. */
    TRY_AGAIN,

    /** Brings back a mark I undid. */
    PUT_BACK,
}

/** A chip, and whether it is muted: drawn faint, and a tap only explains why. */
data class ChipState(
    val chip: Chip,
    val muted: Boolean = false,
)

/** What the card's last line, under the mark's title and description, says. */
enum class CardStatus {
    /**
     * A small amber NOT SENT, then its state's detail, if any: [MyMark.labelled], and not a role send before a feed.
     */
    NOT_SENT,

    /** Its role send: the roles and phones it reached, with no receipt. */
    ROLES,

    /** Its state's own line, e.g. in a feed ✓, handed on, removed: anything else. */
    STATE,
}

/** What the card's slot shows. */
enum class Shape {
    CARD,

    /** Nothing for now: a sheet, the popup, draw mode or ATAK's radial is up. */
    HIDDEN,
    GONE,
}

/**
 * The card after Place, in the dock: it follows the mark placed last and says where it stands. A single-threaded state
 * machine on monotonic milliseconds (uptime): `:app` tells it what happens and draws [shape] and [chips]. It never times
 * out while its mark is on its way or not sent; once the mark is settled it leaves after [SETTLED_MS]. ✕ only closes it:
 * a mark not sent keeps its yellow NOT SENT label on the map (owner, 2026-10-18). Its chips ignore taps for [GUARD_MS]
 * after it appears or changes, and after a sheet closes, and are spent at the first tap until then.
 */
class MarkCard {
    /** The mark the card follows. */
    var uid: String? = null
        private set

    private var shape = Shape.GONE
    private var busy = false
    private var guardFrom = 0L
    private var spent = false
    private var state: SendState? = null
    private var settledAt: Long? = null
    private var putBackUntil: Long? = null

    /** What the slot shows now. */
    val shown: Shape get() = if (busy && shape != Shape.GONE) Shape.HIDDEN else shape

    /** I placed [uid] at [now]: the card follows it, and Put back for the one before is gone. */
    fun placed(
        uid: String,
        now: Long,
    ) {
        this.uid = uid
        shape = Shape.CARD
        state = null
        settledAt = null
        putBackUntil = null
        fresh(now)
    }

    /** A sheet, the popup, draw mode or ATAK's radial on another mark opened ([on]) or closed, at [now]. */
    fun busy(
        on: Boolean,
        now: Long,
    ) {
        if (busy && !on) fresh(now)
        busy = on
    }

    /** I opened Send to… or another sheet from the card, which closed at [now]: the chips come back after the guard. */
    fun sheetClosed(now: Long) = fresh(now)

    /** I undid the mark at [now]: Put back is offered while the card is up, at most [PUT_BACK_MS]. */
    fun undone(now: Long) {
        putBackUntil = now + PUT_BACK_MS
    }

    /** Whether a tap on a chip at [now] counts: on the card, after the guard, and not spent. Then every chip is spent. */
    fun tap(now: Long): Boolean {
        if (shown != Shape.CARD || !live(now)) return false
        spent = true
        return true
    }

    /** Whether the chips are live at [now], not drawn faint: past the guard, and not spent. */
    fun live(now: Long): Boolean = !spent && now - guardFrom >= GUARD_MS

    /** ✕: the card goes, and Put back with it. */
    fun close() {
        shape = Shape.GONE
        putBackUntil = null
    }

    /**
     * The tick at [now], with the card's [mark] as it stands: a change restarts the guard, a settled mark leaves after
     * [SETTLED_MS], and Put back lapses.
     */
    fun tick(
        now: Long,
        mark: MyMark?,
    ) {
        if (putBackUntil?.let { now >= it } == true) putBackUntil = null
        if (shape != Shape.CARD) return
        if (mark == null || mark.uid != uid) {
            close()
            return
        }
        if (mark.state != state) {
            if (state != null) fresh(now)
            state = mark.state
        }
        val settled = !mark.labelled && mark.state !is SendState.Removing
        settledAt = if (settled) settledAt ?: now else null
        if (settledAt?.let { now - it >= SETTLED_MS } == true) close()
    }

    /** Whether Put back is offered now. */
    val putBack: Boolean get() = putBackUntil != null

    private fun fresh(now: Long) {
        guardFrom = now
        spent = false
    }

    companion object {
        const val GUARD_MS = 600L
        const val SETTLED_MS = 2 * 60_000L
        const val PUT_BACK_MS = 2 * 60_000L

        /**
         * The card's last line for [mark] (owner, 2026-10-18): NOT SENT, in place of 'only on this phone', while it is
         * not sent, on its way included, until TAK confirms it, followed by what is under way; a role send before a feed
         * keeps its own line, which says where it went; every other state its line.
         */
        fun status(mark: MyMark): CardStatus =
            when {
                mark.roles != null && mark.beforeFeed -> CardStatus.ROLES
                mark.labelled -> CardStatus.NOT_SENT
                else -> CardStatus.STATE
            }

        /**
         * The chips for [mark], in the owner's order, Undo · Edit · Send to… · the usual target, with [access] read at
         * the tap, the card's [usual] row (from [SendSheet]), whether Put back is offered, and whether its removal is
         * overdue (then its feed may still have it).
         */
        fun chips(
            mark: MyMark,
            access: Access,
            usual: SheetRow?,
            putBack: Boolean,
            overdue: Boolean,
        ): List<ChipState> {
            val s = mark.state
            if (s is SendState.Removed) return listOfNotNull(ChipState(Chip.PUT_BACK).takeIf { putBack && s.by == RemovedBy.ME })
            if (s is SendState.Removing) return listOfNotNull(ChipState(Chip.PUT_BACK).takeIf { overdue })
            val locked = access != Access.OPEN
            val moving = s is SendState.Sending || s is SendState.Queued
            val last = if (s is SendState.NotConfirmed) ChipState(Chip.TRY_AGAIN) else usual?.let { ChipState(Chip.USUAL, it.mute != null) }
            return listOfNotNull(ChipState(Chip.UNDO, locked), ChipState(Chip.EDIT, locked || moving), ChipState(Chip.SEND_TO), last)
        }
    }
}
