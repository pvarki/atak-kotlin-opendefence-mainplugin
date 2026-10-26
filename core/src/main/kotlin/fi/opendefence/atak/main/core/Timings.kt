package fi.opendefence.atak.main.core

import fi.opendefence.atak.main.core.inbox.Ground
import fi.opendefence.atak.main.core.symbol.Identity

/**
 * How long placing, sending and arriving take, for measuring ODMain in the field, as lines told to [tell]: a kind,
 * counts, milliseconds and the via word only, never a uid, callsign, name, position, symbol or text. Nothing is shown
 * to the user.
 *
 * - **Placing.** A round starts at the toolbar or thumb bar tap that opens the marker popup ([start]), that tap its
 *   first, and counts each [tap] on ODMain's controls and the map tap that places. The round's first new mark logs
 *   `timing placed kind=enemy taps=3 ms=4200` ([placed]), its kind `friendly` for our own side and `enemy` for any
 *   contact side, hostile, unknown or neutral; that mark's first send logs
 *   `timing sent kind=enemy taps=4 ms=6100 via=favourite` ([sent]) and ends the round. An [edit] before placing and
 *   [undone] end it with nothing more.
 * - **Arriving.** The first copy of someone else's ODMain mark logs `timing arrived kind=enemy ms=850` ([arrived]): when
 *   it arrived less the CoT `time` its sender's ATAK stamped as it sent, clamped to [MIN_MS]..[MAX_MS], with `skew=1`
 *   below 0, as phone clocks differ. A flood logs at most one line a period, `dropped=n` telling how many it left out
 *   since the last line, and [due] tells a count still held once the flood stops: `timing dropped arrivals=n`.
 *
 * [clock] is monotonic (elapsedRealtime). On ATAK's main thread; not thread-safe.
 */
class Timings(
    private val clock: () -> Long,
    private val tell: (String) -> Unit,
) {
    /** The side a mark's identity is on: a round's mark, or an arrival. */
    private enum class Kind { ENEMY, FRIENDLY }

    /** How a mark first went: a feed or a role picked in Send to…, the usual target in one tap, or a provider plugin. */
    enum class Via { FEED, ROLE, FAVOURITE, PROVIDER }

    private var opened: Long? = null // while a round is on
    private var taps = 0
    private var mark: String? = null
    private var kind = Kind.ENEMY // the round's mark's, once placed
    private val flood = Tally(SECOND_MS)

    /** The tap that opens the marker popup: a new round, with that tap counted. */
    fun start() {
        opened = clock()
        taps = 1
        mark = null
    }

    /** A tap on one of ODMain's controls, or the map tap that places; a round counts those since it started. */
    fun tap() {
        taps++
    }

    /** The new mark [uid], placed as [identity], is on the map: the round's first is told, and its first send will be. */
    fun placed(
        uid: String,
        identity: Identity,
    ) {
        val opened = opened ?: return
        if (mark != null) return
        mark = uid
        kind = side(identity)
        tell("timing placed ${counts(opened)}")
    }

    /** My marks [uids] went [via]: the round's mark among them is told, and the round ends. */
    fun sent(
        uids: Collection<String>,
        via: Via,
    ) {
        val opened = opened ?: return
        val mark = mark ?: return
        if (mark !in uids) return
        tell("timing sent ${counts(opened)} via=${via.word}")
        end()
    }

    /**
     * An Edit opens: a round that has not placed ends with nothing more told, so a copy the Edit places is never its mark;
     * one that has goes on to its mark's send.
     */
    fun edit() {
        if (mark == null) end()
    }

    /** [uid] was undone: the round ends with nothing more told when it is the round's mark. */
    fun undone(uid: String) {
        if (uid == mark) end()
    }

    /**
     * The first copy of someone else's ODMain mark of [identity] arrived at [now], its CoT time [sentAt], both epoch
     * milliseconds by the coordinated clock its ATAK keeps.
     */
    fun arrived(
        identity: Identity?,
        sentAt: Long,
        now: Long,
    ) {
        val count = flood.note(ARRIVED, clock()) ?: return
        val ms = (now - sentAt).coerceIn(MIN_MS, MAX_MS)
        val skew = if (ms < 0) " skew=1" else ""
        val dropped = if (count > 1) " dropped=${count - 1}" else ""
        tell("timing arrived kind=${side(identity).word} ms=$ms$skew$dropped")
    }

    /** Tells the arrivals a flood left out, once its period is over. */
    fun due() {
        flood.due(clock())[ARRIVED]?.let { tell("timing dropped arrivals=$it") }
    }

    private fun end() {
        opened = null
        mark = null
    }

    private fun side(identity: Identity?) = if (Ground.isFriendly(identity)) Kind.FRIENDLY else Kind.ENEMY

    private fun counts(opened: Long) = "kind=${kind.word} taps=$taps ms=${clock() - opened}"

    private val Enum<*>.word: String get() = name.lowercase()

    companion object {
        /** An arrival this far before its CoT time is told as this, with `skew=1`. */
        const val MIN_MS = -60_000L

        /** An arrival later than this is told as this. */
        const val MAX_MS = 3_600_000L

        private const val SECOND_MS = 1_000L
        private const val ARRIVED = "arrived"
    }
}
