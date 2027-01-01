package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.send.Feed
import fi.opendefence.atak.main.core.symbol.Identity

/**
 * What [HandoffRegistry] or [BarRegistry] did with a provider's message. Each verdict but [TAKEN] is a refusal for the
 * AUDIT log to count, no content.
 */
enum class Verdict {
    /** Applied. An offer is live: new, a repeat, or the held offer updated in place. */
    TAKEN,

    /** Without this start's nonce: forged by another app, or sent before ODMain restarted. Checked before any limit. */
    FORGED,

    /** Ignored quietly: a refusal already reported. */
    DROPPED,

    /** Outside the versions ODMain speaks; reported once per version. */
    VERSION,

    /** Over a provider's rate, repeats aside, e.g. [HandoffRegistry.MAX_OFFERS_PER_MINUTE]; reported once a minute. */
    RATE,

    /** Over the caps on providers, topics, offers or bar buttons. */
    FULL,

    /** A second bar button of a provider that has one on the bar: one per provider. */
    SECOND,

    /** A bar button the bar has no room for: with it, the bar would not sit flush beside ATAK's corner. */
    ROOM,

    /** Another label, symbol or icon for a topic the provider holds: the first holds until WITHDRAW. */
    CLAIMED,

    /** A bar button named as one of ODMain's, or drawn with one of ODMain's icons. */
    RESERVED,

    /** A bar offer whose icon names a toolbar item ATAK holds no picture for, still, once [BarRegistry.HOLD_MS] end. */
    UNKNOWN,

    /** A bar offer held while ATAK holds no picture for its icon yet: not shown, not refused ([BarRegistry.look]). */
    HELD,

    /** A badge for a bar button ODMain does not hold; a fires status of a plugin or a request ODMain does not hold, or a form result of no call. */
    ABSENT,

    /** A fires status that is no legal next state of its request. */
    ILLEGAL,
}

/**
 * The live offers and the hand-offs in flight (`contract/IN-ATAK.md`). An offer only ever adds an entry to ODMain's
 * UI. Not thread-safe: use it on the thread ATAK delivers broadcasts on.
 */
class HandoffRegistry(
    /** Monotonic milliseconds. */
    private val clock: () -> Long,
    /** A fresh call id: 32 lower-case hex characters. */
    private val newCallId: () -> String,
    /** This start's DISCOVER nonce, a token: an OFFER or WITHDRAW must echo it. Never logged. */
    private val nonce: String,
    versions: IntRange = HandoffApi.VERSION_MIN..HandoffApi.VERSION,
) {
    private val live = mutableListOf<Offer>()
    private val gate = AdmissionGate(nonce, clock, versions, MAX_OFFERS_PER_MINUTE)
    private val misses = mutableMapOf<String, Int>()
    private val calls = linkedMapOf<String, Pending>()

    /** The live offers, in the order they arrived. */
    val offers: List<Offer> get() = live.toList()

    /**
     * The messages refused as forged since ODMain started, for the AUDIT log: OFFERs and WITHDRAWs without this start's
     * nonce, and results without their call's key.
     */
    var forged = 0
        private set

    /** ODMain's DISCOVER, with this start's nonce. */
    fun discovery(): Map<String, String> = HandoffApi.encodeDiscover(nonce)

    /** ODMain's answer to the PING [id], with its own version [ver] and this start's nonce. */
    fun pingResult(
        id: String,
        ver: String,
    ): Map<String, String> = HandoffApi.encodePingResult(id, ver, nonce)

    /** Takes [offer] if it echoes this start's [nonce]: checked first, so a forged OFFER uses up no limit. */
    fun offer(
        offer: Offer,
        nonce: String?,
    ): Verdict {
        // A provider answers every DISCOVER with all its topics, so a repeat of an offer held costs nothing.
        val verdict = gate.admit(nonce, offer.provider, offer.version) { Verdict.TAKEN.takeIf { offer in live } }
        if (verdict != null) return verdict.counted()
        val same = live.indexOfFirst { it.provider == offer.provider && it.topic == offer.topic }
        if (same >= 0) {
            val first = live[same]
            if (first.label != offer.label || first.labelFi != offer.labelFi || first.symbol != offer.symbol) return Verdict.CLAIMED
            live[same] = offer
            return Verdict.TAKEN
        }
        val held = live.count { it.provider == offer.provider }
        val providers = live.map { it.provider }.toSet().size
        if ((held == 0 && providers >= MAX_PROVIDERS) || held >= MAX_TOPICS || live.size >= MAX_OFFERS) return Verdict.FULL
        live += offer
        return Verdict.TAKEN
    }

    /** Applies [withdraw] if it echoes this start's [nonce]. */
    fun withdraw(
        withdraw: Withdraw,
        nonce: String?,
    ): Verdict {
        if (forged(nonce)) return Verdict.FORGED
        live.removeAll { withdraw.covers(it.provider, it.topic) }
        // Its calls in flight end with the offer, so they cannot count against the one a later OFFER brings back.
        calls.values.filter { withdraw.covers(it.call.provider, it.call.topic) }.forEach { it.orphaned = true }
        if (live.none { it.provider == withdraw.provider }) misses.remove(withdraw.provider)
        return Verdict.TAKEN
    }

    /**
     * The HAND TO offers (never a Send to… row or a feed row) for a mark of [identity] on a device in ATAK [role]:
     * Send to…'s and the chooser's rows, and the Inbox card's chip, the one used last ([Offer.id], from settings; a stale
     * or bad value matches nothing) first, then in arrival order.
     */
    fun offersFor(
        identity: Identity,
        role: String?,
        lastUsed: String?,
    ): List<Offer> {
        val (last, rest) =
            live
                .filter { !it.send && !it.feed && identity in it.accepts && it.shownTo(role) }
                .partition { it.id == lastUsed }
        return last + rest
    }

    /** The Send to… offers ([Offer.send]) for ATAK [role], in arrival order: [destinationsFor] keeps the item's. */
    internal fun destinations(role: String?): List<Offer> = live.filter { it.send && it.shownTo(role) }

    /** The feed rows ([Offer.feed]) for ATAK [role], in arrival order: [feedRowsFor] keeps the item's. */
    internal fun feedOffers(role: String?): List<Offer> = live.filter { it.feed && it.shownTo(role) }

    /**
     * A new hand-off of the mark [uid] to [offer], or null while one to that mark waits for `open`. A feed row's call
     * names in [feed] the feed the item was sent to ([Feed.isName]); without one, or for any other offer, there is no
     * hand-off.
     */
    fun begin(
        uid: String,
        offer: Offer,
        feed: String? = null,
    ): Call? {
        val now = clock()
        calls.values.filter { it.waiting && now - it.call.started >= OPEN_TIMEOUT_MS }.forEach(::miss)
        if (!isUid(uid) || offer !in live || (feed != null) != offer.feed || (feed != null && !Feed.isName(feed))) return null
        if (calls.values.any { it.waiting && it.call.uid == uid }) return null
        val id = newCallId().takeIf { HandoffApi.isToken(it) && it !in calls } ?: return null
        val call = Call(id, offer.provider, offer.topic, uid, offer.version, now, offer.key, offer.send || offer.feed, feed)
        calls[id] = Pending(call)
        if (calls.size > MAX_CALLS) calls.remove(calls.keys.first())
        return call
    }

    /** Whether any offer of [provider] is live: after its third miss in a row, none is until it offers again. */
    fun holds(provider: String): Boolean = live.any { it.provider == provider }

    /** Whether [call] still waits for `open`: after [SLOW_MS] the app says it is opening. */
    fun waiting(call: String): Boolean = calls[call]?.waiting == true

    /** Whether [call] lost its offer before `open`, to a WITHDRAW or its provider's third miss: the app says so. */
    fun orphaned(call: String): Boolean = calls[call]?.let { it.orphaned && !it.opened } == true

    /** Whether [call] is past [OPEN_TIMEOUT_MS] without `open`: then it counts, once, as a miss. */
    fun overdue(call: String): Boolean {
        val pending = calls[call] ?: return false
        if (!pending.waiting || clock() - pending.call.started < OPEN_TIMEOUT_MS) return false
        miss(pending)
        return true
    }

    /**
     * Applies a provider's result and returns the call it is for, or null when ODMain never issued the call, the call
     * has ended, or the state repeats. A late `open` still counts. `cancel`, `sent` and `refused` end the call. A result
     * without its call's key is forged: counted, and it changes nothing.
     */
    fun result(result: CallResult): Call? {
        val pending = calls[result.call] ?: return null
        if (result.key != pending.call.key) {
            forged++
            return null
        }
        if (result.state == CallState.OPEN) {
            if (pending.opened) return null
            pending.opened = true
        } else {
            calls.remove(result.call)
        }
        misses.remove(pending.call.provider)
        return pending.call
    }

    private fun Offer.shownTo(role: String?): Boolean = roles.isEmpty() || (role != null && role in roles)

    private fun forged(echo: String?): Boolean = gate.forged(echo).also { if (it) forged++ }

    // [this], counted when forged: the AUDIT log's count.
    private fun Verdict.counted(): Verdict = also { if (this == Verdict.FORGED) forged++ }

    private fun Withdraw.covers(
        provider: String,
        topic: Topic,
    ): Boolean = provider == this.provider && (this.topic == null || topic == this.topic)

    // Three misses in a row drop the provider's offers; any result clears the count, and a later OFFER restores them.
    private fun miss(pending: Pending) {
        if (!pending.waiting) return
        pending.missed = true
        val provider = pending.call.provider
        val count = (misses[provider] ?: 0) + 1
        if (count < MAX_MISSES) {
            misses[provider] = count
            return
        }
        misses.remove(provider)
        live.removeAll { it.provider == provider }
        // Its other calls end with it, so they cannot count against the offers a later OFFER restores.
        calls.values.filter { it.call.provider == provider }.forEach { it.orphaned = true }
    }

    private class Pending(
        val call: Call,
    ) {
        var opened = false

        /** It timed out. */
        var missed = false

        /** Its offer went: a WITHDRAW, or its provider's third miss. */
        var orphaned = false
        val waiting: Boolean get() = !opened && !missed && !orphaned
    }

    companion object {
        const val MAX_PROVIDERS = 4
        const val MAX_TOPICS = 4
        const val MAX_OFFERS = 8
        const val MAX_OFFERS_PER_MINUTE = 10
        const val MAX_MISSES = 3
        const val SLOW_MS = 300L
        const val OPEN_TIMEOUT_MS = 3_000L

        /** The calls kept, the oldest forgotten first: a result for one forgotten is stray. */
        const val MAX_CALLS = 16
    }
}
