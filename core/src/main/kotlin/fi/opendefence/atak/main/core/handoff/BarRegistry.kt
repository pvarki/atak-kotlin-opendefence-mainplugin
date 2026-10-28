package fi.opendefence.atak.main.core.handoff

/** A provider's button as the bar shows it: its offer and its badge's [count], 0 for none. */
data class BarButton(
    val offer: BarOffer,
    val count: Int = 0,
)

/**
 * The family plugins' buttons on ODMain's thumb bar (`contract/IN-ATAK.md`, `P.BAR_OFFER`): at most [MAX_BUTTONS], one
 * per provider, and only while the bar [fits] them, ordered by provider id. A button only ever adds an entry to ODMain's
 * bar; a tap only tells its provider.
 * An offer whose icon ATAK holds no picture for yet is held till every look for it has run, the last [HOLD_MS] after
 * the offer, and takes its place under the limits meanwhile. Not thread-safe: use it on the thread ATAK delivers
 * broadcasts on.
 */
class BarRegistry(
    /** Monotonic milliseconds. */
    private val clock: () -> Long,
    /** A fresh call id for a tap: 32 lower-case hex characters. */
    private val newCallId: () -> String,
    /** This start's nonce, a token, the one PING gives: a BAR_OFFER, BAR_WITHDRAW or BAR_BADGE must echo it. */
    private val nonce: String,
    /** ODMain's own toolbar items: a provider's button is never drawn with their icons. */
    private val ownItems: Set<String>,
    private val versions: IntRange = HandoffApi.VERSION_MIN..HandoffApi.VERSION,
    /** Whether the bar still sits flush with these buttons on it, held ones too: an offer that would not is refused. */
    private val fits: (List<BarOffer>) -> Boolean = { true },
    /** Whether ATAK holds a picture for the toolbar item: an offer whose icon names none waits for it, as [look]. */
    private val knows: (String) -> Boolean,
) {
    private val live = mutableListOf<Held>()
    private val offerRates = Rates(MAX_OFFERS_PER_MINUTE)
    private val badgeRates = Rates(MAX_BADGES_PER_MINUTE)
    private val reportedVersions = mutableSetOf<Int>()

    init {
        require(HandoffApi.isToken(nonce)) { "not a nonce" }
    }

    /** The live buttons, ordered by provider id: the same order whichever offer came first. None held for a picture. */
    val buttons: List<BarButton>
        get() = live.filter { it.waiting == null }.sortedBy { it.offer.provider }.map { BarButton(it.offer, it.count) }

    /**
     * Takes [offer] if it echoes this start's [nonce], checked first, so a forged BAR_OFFER uses up no limit. A repeat
     * of a button held is free, and shows that its provider is there. An offer that passes every check but its icon's
     * picture is [Verdict.HELD], in place of any other its provider has held so; a repeat of it looks again at once.
     */
    fun offer(
        offer: BarOffer,
        nonce: String?,
    ): Verdict {
        if (forged(nonce)) return Verdict.FORGED
        val same = live.firstOrNull { it.offer.id == offer.id }
        if (same != null && same.offer == offer) return if (same.waiting == null) same.answered() else show(same)
        offerRates.note(offer.provider, clock())?.let { return it }
        if (offer.version !in versions) return if (reportedVersions.add(offer.version)) Verdict.VERSION else Verdict.DROPPED
        if (offer.icon in ownItems || listOfNotNull(offer.label, offer.labelFi).any(BarApi::reserved)) return Verdict.RESERVED
        if (same != null && same.waiting == null) {
            val first = same.offer
            if (first.label != offer.label || first.labelFi != offer.labelFi || first.icon != offer.icon) return Verdict.CLAIMED
            same.offer = offer
            return same.answered()
        }
        live.removeAll { it.waiting != null && it.offer.provider == offer.provider }
        if (live.size >= MAX_BUTTONS || live.any { it.offer.provider == offer.provider }) return Verdict.FULL
        if (!fits(live.map { it.offer } + offer)) return Verdict.FULL
        val held = Held(offer, clock())
        live += held
        return show(held)
    }

    /**
     * Looks again for the pictures of the offers held: shows each one ATAK now holds, and drops each one still without
     * it once every look for it has run, so not before [HOLD_MS]; how many it dropped, each a refusal of an icon ATAK
     * lacks ([Verdict.UNKNOWN]). Each call is at most one look for an offer: after a stall of ATAK's main loop, the
     * looks that came due meanwhile follow one a turn, behind the work ATAK queued. `:app` calls it when [nextLook] says.
     */
    fun look(): Int {
        val now = clock()
        val before = live.size
        live.removeAll { held ->
            val since = held.waiting ?: return@removeAll false
            if (now >= since + after(held.looks)) held.looks++
            show(held) == Verdict.HELD && now - since >= HOLD_MS && held.looks >= LOOKS_MS.size
        }
        return before - live.size
    }

    /** In how many milliseconds [look] is due next, 0 for the next main-loop turn; null while no offer is held. */
    fun nextLook(): Long? {
        val now = clock()
        return live.mapNotNull { held -> held.waiting?.let { maxOf(0L, it + after(held.looks) - now) } }.minOrNull()
    }

    /**
     * Refuses the newest offers, held ones too, until the rest [fits]: for when the bar first measures, as the offers
     * that came before it could be counted only. How many it refused.
     */
    fun trim(): Int {
        val before = live.size
        while (live.isNotEmpty() && !fits(live.map { it.offer })) live.removeAt(live.lastIndex)
        return before - live.size
    }

    /** Applies [withdraw], a BAR_WITHDRAW of one topic or all, held offers too, if it echoes this start's [nonce]. */
    fun withdraw(
        withdraw: Withdraw,
        nonce: String?,
    ): Verdict {
        if (forged(nonce)) return Verdict.FORGED
        live.removeAll { it.offer.provider == withdraw.provider && (withdraw.topic == null || it.offer.topic == withdraw.topic) }
        return Verdict.TAKEN
    }

    /**
     * Sets a button's count from [badge] if it echoes this start's [nonce]; one held for its picture keeps the count to
     * show with it. A count it already shows is free; a change counts against its provider's rate. Either shows that
     * the provider is there.
     */
    fun badge(
        badge: BarBadge,
        nonce: String?,
    ): Verdict {
        if (forged(nonce)) return Verdict.FORGED
        val held = live.firstOrNull { it.offer.provider == badge.provider && it.offer.topic == badge.topic } ?: return Verdict.ABSENT
        held.answered()
        if (held.count == badge.count) return Verdict.TAKEN
        badgeRates.note(badge.provider, clock())?.let { return it }
        held.count = badge.count
        return Verdict.TAKEN
    }

    /**
     * The user tapped the button [id] ([BarOffer.id]): the BAR_TAP to send, or null when it is not live. The provider
     * replies nothing; its next BAR_OFFER or BAR_BADGE of the button within [ANSWER_MS], such as its answer to the
     * DISCOVER sent with the tap, shows it is there. A tap without one is a miss, and [MAX_MISSES] in a row take the
     * button off the bar. It sweeps first, as [sweep], so a button whose last miss is due takes no tap; the sweep may
     * take another button off, which leaves this tap to send.
     */
    fun tap(id: String): BarTap? {
        sweep()
        val held = live.firstOrNull { it.offer.id == id && it.waiting == null } ?: return null
        val call = newCallId().takeIf(HandoffApi::isToken) ?: return null
        held.taps += clock()
        return BarTap(call, held.offer)
    }

    /** Counts the taps past [ANSWER_MS] without an answer as misses; whether a third in a row took a button off. */
    fun sweep(): Boolean {
        val now = clock()
        return live.removeAll { held ->
            held.misses += held.taps.count { now - it >= ANSWER_MS }
            held.taps.removeAll { now - it >= ANSWER_MS }
            held.misses >= MAX_MISSES
        }
    }

    // Without this start's nonce.
    private fun forged(echo: String?) = echo != nonce

    // Shows [held] once ATAK holds its icon's picture: TAKEN, or HELD while it waits.
    private fun show(held: Held): Verdict {
        if (knows(held.offer.icon)) held.waiting = null
        return if (held.waiting == null) Verdict.TAKEN else Verdict.HELD
    }

    // When to look for a held offer's picture for the [n]th time after the first, counted from the offer.
    private fun after(n: Int) = LOOKS_MS[minOf(n, LOOKS_MS.size - 1)]

    private class Held(
        var offer: BarOffer,
        // When it began to wait for its icon's picture, by the registry's clock; null once it is on the bar.
        var waiting: Long?,
    ) {
        var count = 0

        // The looks for its picture that were due.
        var looks = 0

        // The taps waiting for an answer, by the registry's clock, and the misses in a row.
        val taps = mutableListOf<Long>()
        var misses = 0

        // A message of the button: its provider is there.
        fun answered(): Verdict {
            taps.clear()
            misses = 0
            return Verdict.TAKEN
        }
    }

    companion object {
        /** At most this many provider buttons on the bar, one per provider: with the Inbox and Markers, 7 in all. */
        const val MAX_BUTTONS = 5
        const val MAX_OFFERS_PER_MINUTE = 10
        const val MAX_BADGES_PER_MINUTE = 60
        const val MAX_MISSES = 3

        /** How long a tap waits for its provider's next message. */
        const val ANSWER_MS = 3_000L

        /**
         * How long, at least, an offer waits for ATAK to hold its icon's picture, as ATAK may add a toolbar item a turn
         * after the provider offers it.
         */
        const val HOLD_MS = 3_000L

        // When to look for a held offer's picture, in milliseconds from the offer: the next two main-loop turns, then
        // more slowly, last as its wait ends.
        private val LOOKS_MS = longArrayOf(0, 0, 250, 1_000, HOLD_MS)
    }
}
