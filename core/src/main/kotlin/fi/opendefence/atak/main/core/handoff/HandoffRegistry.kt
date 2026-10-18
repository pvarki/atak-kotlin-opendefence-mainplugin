package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.symbol.Identity

/**
 * What [HandoffRegistry.offer] or [HandoffRegistry.withdraw] did. Each verdict but [TAKEN] is a refusal for the AUDIT
 * log to count, no content.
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

    /** Over [HandoffRegistry.MAX_OFFERS_PER_MINUTE] from one provider, repeats aside; reported once a minute. */
    RATE,

    /** Over the caps on providers, topics or offers. */
    FULL,

    /** Another label or symbol for a topic the provider holds: the first holds until WITHDRAW. */
    CLAIMED,
}

/** How a provider stands, as WORKS WITH says it. */
enum class Health {
    READY,
    NOT_ANSWERING,
    UPDATE_PROVIDER,
    UPDATE_ODMAIN,
}

/** One WORKS WITH row. */
data class Entry(
    val offer: Offer,
    val health: Health,
)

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
    private val versions: IntRange = HandoffApi.VERSION_MIN..HandoffApi.VERSION,
) {
    private val live = mutableListOf<Offer>()
    private val outdated = mutableMapOf<String, Offer>()
    private val reportedVersions = mutableSetOf<Int>()
    private val windows = mutableMapOf<String, Window>()
    private val misses = mutableMapOf<String, Int>()
    private val calls = linkedMapOf<String, Pending>()

    init {
        require(HandoffApi.isToken(nonce)) { "not a nonce" }
    }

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
        if (forged(nonce)) return Verdict.FORGED
        // A provider answers every DISCOVER with all its topics, so a repeat of an offer held costs nothing.
        if (offer in live) return Verdict.TAKEN
        rate(offer.provider, clock())?.let { return it }
        if (offer.version !in versions) return outdated(offer)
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
        outdated.remove(offer.provider)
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
        if (live.none { it.provider == withdraw.provider }) {
            misses.remove(withdraw.provider)
            outdated.remove(withdraw.provider)
        }
        return Verdict.TAKEN
    }

    /**
     * The HAND TO offers for a mark of [identity] on a device in ATAK [role]: the chooser's rows and the dock's chips,
     * the one used last ([Offer.id], from settings; a stale or bad value matches nothing) first, then in arrival order.
     */
    fun offersFor(
        identity: Identity,
        role: String?,
        lastUsed: String?,
    ): List<Offer> {
        val (last, rest) =
            live
                .filter { !it.send && identity in it.accepts && it.shownTo(role) }
                .partition { it.id == lastUsed }
        return last + rest
    }

    /** The Send to… offers ([Offer.send]) for ATAK [role], in arrival order: [destinationsFor] keeps the item's. */
    internal fun destinations(role: String?): List<Offer> = live.filter { it.send && it.shownTo(role) }

    /** A new hand-off of the mark [uid] to [offer], or null while one to that mark waits for `open`. */
    fun begin(
        uid: String,
        offer: Offer,
    ): Call? {
        val now = clock()
        calls.values.filter { it.waiting && now - it.call.started >= OPEN_TIMEOUT_MS }.forEach(::miss)
        if (!isUid(uid) || offer !in live || calls.values.any { it.waiting && it.call.uid == uid }) return null
        val id = newCallId().takeIf { HandoffApi.isToken(it) && it !in calls } ?: return null
        val call = Call(id, offer.provider, offer.topic, uid, offer.version, now, offer.key, offer.send)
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

    /** The WORKS WITH rows: the live offers, then those outside the versions ODMain speaks. */
    fun entries(): List<Entry> =
        live.map { Entry(it, if (it.provider in misses) Health.NOT_ANSWERING else Health.READY) } +
            outdated.values.map { Entry(it, if (it.version < versions.first) Health.UPDATE_PROVIDER else Health.UPDATE_ODMAIN) }

    private fun Offer.shownTo(role: String?): Boolean = roles.isEmpty() || (role != null && role in roles)

    private fun forged(echo: String?): Boolean {
        if (echo == nonce) return false
        forged++
        return true
    }

    private fun rate(
        provider: String,
        now: Long,
    ): Verdict? {
        windows.entries.removeAll { now - it.value.start >= MINUTE_MS }
        val window =
            windows[provider] ?: Window(now).also {
                if (windows.size >= MAX_WINDOWS) return Verdict.DROPPED
                windows[provider] = it
            }
        window.count++
        if (window.count <= MAX_OFFERS_PER_MINUTE) return null
        if (window.reported) return Verdict.DROPPED
        window.reported = true
        return Verdict.RATE
    }

    private fun Withdraw.covers(
        provider: String,
        topic: Topic,
    ): Boolean = provider == this.provider && (this.topic == null || topic == this.topic)

    private fun outdated(offer: Offer): Verdict {
        val room = offer.provider in outdated || outdated.size < MAX_PROVIDERS
        if (room && live.none { it.provider == offer.provider }) outdated[offer.provider] = offer
        return if (reportedVersions.add(offer.version)) Verdict.VERSION else Verdict.DROPPED
    }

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

    private class Window(
        val start: Long,
    ) {
        var count = 0
        var reported = false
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
        private const val MINUTE_MS = 60_000L

        /** The calls kept, the oldest forgotten first: a result for one forgotten is stray. */
        const val MAX_CALLS = 16

        // Bounds the state a flood of provider ids can leave behind.
        private const val MAX_WINDOWS = 16
    }
}
