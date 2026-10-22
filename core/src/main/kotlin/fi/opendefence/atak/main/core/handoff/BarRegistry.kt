package fi.opendefence.atak.main.core.handoff

/** A provider's button as the bar shows it: its offer and its badge's [count], 0 for none. */
data class BarButton(
    val offer: BarOffer,
    val count: Int = 0,
)

/**
 * The family plugins' buttons on ODMain's thumb bar (`contract/IN-ATAK.md`, `P.BAR_OFFER`): at most [MAX_BUTTONS], one
 * per provider, ordered by provider id. A button only ever adds an entry to ODMain's bar; a tap only tells its provider.
 * Not thread-safe: use it on the thread ATAK delivers broadcasts on.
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
    /** Whether ATAK holds a picture for the toolbar item: a button whose icon names none is refused. */
    private val knows: (String) -> Boolean,
) {
    private val live = mutableListOf<Held>()
    private val offerRates = Rates(MAX_OFFERS_PER_MINUTE)
    private val badgeRates = Rates(MAX_BADGES_PER_MINUTE)
    private val reportedVersions = mutableSetOf<Int>()

    init {
        require(HandoffApi.isToken(nonce)) { "not a nonce" }
    }

    /** The live buttons, ordered by provider id: the same order whichever offer came first. */
    val buttons: List<BarButton> get() = live.sortedBy { it.offer.provider }.map { BarButton(it.offer, it.count) }

    /**
     * Takes [offer] if it echoes this start's [nonce], checked first, so a forged BAR_OFFER uses up no limit. A repeat
     * of a button held is free, and shows that its provider is there.
     */
    fun offer(
        offer: BarOffer,
        nonce: String?,
    ): Verdict {
        if (forged(nonce)) return Verdict.FORGED
        val same = live.firstOrNull { it.offer.id == offer.id }
        if (same != null && same.offer == offer) return same.answered()
        offerRates.note(offer.provider, clock())?.let { return it }
        if (offer.version !in versions) return if (reportedVersions.add(offer.version)) Verdict.VERSION else Verdict.DROPPED
        if (offer.icon in ownItems || listOfNotNull(offer.label, offer.labelFi).any(BarApi::reserved)) return Verdict.RESERVED
        if (same != null) {
            val first = same.offer
            if (first.label != offer.label || first.labelFi != offer.labelFi || first.icon != offer.icon) return Verdict.CLAIMED
            same.offer = offer
            return same.answered()
        }
        if (!knows(offer.icon)) return Verdict.UNKNOWN
        if (live.size >= MAX_BUTTONS || live.any { it.offer.provider == offer.provider }) return Verdict.FULL
        live += Held(offer)
        return Verdict.TAKEN
    }

    /** Applies [withdraw], a BAR_WITHDRAW of one topic or all, if it echoes this start's [nonce]. */
    fun withdraw(
        withdraw: Withdraw,
        nonce: String?,
    ): Verdict {
        if (forged(nonce)) return Verdict.FORGED
        live.removeAll { it.offer.provider == withdraw.provider && (withdraw.topic == null || it.offer.topic == withdraw.topic) }
        return Verdict.TAKEN
    }

    /**
     * Sets a button's count from [badge] if it echoes this start's [nonce]. A count it already shows is free; a change
     * counts against its provider's rate. Either shows that the provider is there.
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
        val held = live.firstOrNull { it.offer.id == id } ?: return null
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

    private class Held(
        var offer: BarOffer,
    ) {
        var count = 0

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
        /** At most this many provider buttons on the bar, one per provider. */
        const val MAX_BUTTONS = 2
        const val MAX_OFFERS_PER_MINUTE = 10
        const val MAX_BADGES_PER_MINUTE = 60
        const val MAX_MISSES = 3

        /** How long a tap waits for its provider's next message. */
        const val ANSWER_MS = 3_000L
    }
}
