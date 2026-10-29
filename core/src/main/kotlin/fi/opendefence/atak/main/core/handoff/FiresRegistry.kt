package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.item.Effect
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.RequestState
import fi.opendefence.atak.main.core.send.FireRequest

/** A request the registry holds for the fires plugins: it, when it was asked, whether this device asked, and where its plugins left it. */
data class FiresHeld(
    val request: Request,
    /** When it was asked, epoch milliseconds. */
    val asked: Long,
    /** This device asked. */
    val mine: Boolean,
    /** The last state a plugin of this device gave it: [RequestState.SENT] until one does. */
    val state: RequestState = RequestState.SENT,
) {
    /** Whether no plugin took it within [FireRequest.LAPSE_S] of its asking, as of [now], epoch milliseconds. */
    fun lapsed(now: Long): Boolean =
        (state == RequestState.SENT || state == RequestState.RECEIVED) && now >= asked + FireRequest.LAPSE_S * MS_PER_S
}

/**
 * The fires plugins and the requests they take (`contract/IN-ATAK.md`, Fires): at most [MAX_PROVIDERS] plugins, by
 * provider id, each with its label, effects and key, and at most [MAX_HELD] requests held. It checks the `nonce` first,
 * so a forged message takes no room or rate. A plugin only ever adds a way to take a request and report on it: what it
 * says reaches the feed through ODMain, only for a request held, only as a legal next state of the request, and at most
 * once a second for one request. Not thread-safe: use it on the thread ATAK delivers broadcasts on.
 */
class FiresRegistry(
    /** Monotonic milliseconds. */
    private val clock: () -> Long,
    /** This start's nonce, a token, the one PING gives: a FIRES_OFFER, FIRES_ASK, FIRES_STATUS or FIRES_WITHDRAW must echo it. Never logged. */
    private val nonce: String,
    private val versions: IntRange = HandoffApi.VERSION_MIN..HandoffApi.VERSION,
) {
    private val live = LinkedHashMap<String, FiresOffer>()
    private val offerRates = Rates(MAX_OFFERS_PER_MINUTE)
    private val askRates = Rates(MAX_ASKS_PER_MINUTE)
    private val reportedVersions = mutableSetOf<Int>()
    private val held = LinkedHashMap<String, Held>()

    init {
        require(HandoffApi.isToken(nonce)) { "not a nonce" }
    }

    /** The live plugins, ordered by provider id. */
    val providers: List<FiresOffer>
        get() = live.values.sortedBy { it.provider }

    /** The live plugins that take a request that wants [effect], ordered by provider id: `any` goes to all. */
    fun providersFor(effect: Effect): List<FiresOffer> = providers.filter { it.serves(effect) }

    /**
     * Takes [offer] if it echoes this start's [nonce], checked first. A repeat of an offer held is free; an offer that
     * changes a held plugin's label or effects is [Verdict.CLAIMED], refused until it withdraws; any other change, such
     * as a new key after the plugin restarted, updates the offer in place. A new plugin past [MAX_PROVIDERS] is
     * [Verdict.FULL].
     */
    fun offer(
        offer: FiresOffer,
        nonce: String?,
    ): Verdict {
        if (forged(nonce)) return Verdict.FORGED
        val same = live[offer.provider]
        if (same == offer) return Verdict.TAKEN
        offerRates.note(offer.provider, clock())?.let { return it }
        if (offer.version !in versions) return if (reportedVersions.add(offer.version)) Verdict.VERSION else Verdict.DROPPED
        if (same == null) {
            if (live.size >= MAX_PROVIDERS) return Verdict.FULL
        } else if (same.label != offer.label || same.effects != offer.effects) {
            return Verdict.CLAIMED
        }
        live[offer.provider] = offer
        return Verdict.TAKEN
    }

    /** Takes the plugin [withdraw] names off, if it echoes this start's [nonce]. Requests held stay. */
    fun withdraw(
        withdraw: Withdraw,
        nonce: String?,
    ): Verdict {
        if (forged(nonce)) return Verdict.FORGED
        live.remove(withdraw.provider)
        return Verdict.TAKEN
    }

    /**
     * Counts a FIRES_ASK of [provider]: [Verdict.FORGED] without this start's [nonce], checked first; at most
     * [MAX_ASKS_PER_MINUTE] a minute from one provider, the first over it [Verdict.RATE] and the rest
     * [Verdict.DROPPED], each counted and with no result; else [Verdict.TAKEN].
     */
    fun ask(
        provider: String,
        nonce: String?,
    ): Verdict {
        if (forged(nonce)) return Verdict.FORGED
        return askRates.note(provider, clock()) ?: Verdict.TAKEN
    }

    /**
     * Holds [request], [asked] at epoch milliseconds, for the plugins; true when it is new here. A request held is
     * kept up to a day after its asking and the [MAX_HELD] newest; [now] is epoch milliseconds.
     */
    fun hold(
        request: Request,
        asked: Long,
        mine: Boolean,
        now: Long,
    ): Boolean {
        held.values.removeAll { now >= it.asked + KEEP_MS }
        if (request.id in held) return false
        held[request.id] = Held(request, asked, mine)
        while (held.size > MAX_HELD) held.remove(held.keys.first())
        return true
    }

    /** The request [id] as held, or null. */
    fun held(id: String): FiresHeld? = held[id]?.view()

    /**
     * The requests a plugin offering anew is sent: those held that are still open, that [offer] takes, oldest first. A
     * request is open until it lapses at [now] (epoch milliseconds) or ends in `rej` or `don`. [elsewhere] is where the
     * answers from other devices left a request this device asked, null when none came: an `acc` there keeps it from
     * lapsing, and a `rej` or a `don` there ends it as one here does.
     */
    fun pending(
        offer: FiresOffer,
        now: Long,
        elsewhere: (String) -> RequestState? = { null },
    ): List<FiresHeld> =
        held.values
            .map { it.view() }
            .filter { h ->
                val there = elsewhere(h.request.id)
                offer.serves(h.request.effect) && !h.state.ended && there?.ended != true &&
                    (!h.lapsed(now) || there == RequestState.ACCEPTED)
            }.sortedBy { it.asked }

    private val RequestState.ended: Boolean get() = this == RequestState.REJECTED || this == RequestState.DONE

    /**
     * Checks the plugin's [status] without taking it: it must echo this start's [nonce] (checked first), come from a live
     * plugin, be for a request held, be a legal next state of it and come at least a second after the last status of the
     * request: [Verdict.FORGED], [Verdict.ABSENT], [Verdict.ILLEGAL] or [Verdict.RATE]; else [Verdict.TAKEN]. Changes
     * nothing: [commit] moves the request on, once the answer went out.
     */
    fun check(
        status: FiresStatus,
        nonce: String?,
    ): Verdict {
        if (forged(nonce)) return Verdict.FORGED
        if (status.provider !in live) return Verdict.ABSENT
        val request = held[status.id] ?: return Verdict.ABSENT
        if (!request.state.canStepTo(status.state)) return Verdict.ILLEGAL
        if (request.lastStatus?.let { clock() - it < STATUS_GAP_MS } == true) return Verdict.RATE
        return Verdict.TAKEN
    }

    /** Moves the request [status] names on to its state, now: what a [check] that said [Verdict.TAKEN] allowed. */
    fun commit(status: FiresStatus) {
        val request = held[status.id] ?: return
        request.state = status.state
        request.lastStatus = clock()
    }

    /** [check]s [status] and, if it is [Verdict.TAKEN], [commit]s it: a status taken moves the request on. */
    fun status(
        status: FiresStatus,
        nonce: String?,
    ): Verdict = check(status, nonce).also { if (it == Verdict.TAKEN) commit(status) }

    /** Whether a message without this start's nonce: forged by another app, or sent before ODMain restarted. */
    fun forged(echo: String?): Boolean = echo != nonce

    private class Held(
        val request: Request,
        val asked: Long,
        val mine: Boolean,
    ) {
        var state = RequestState.SENT
        var lastStatus: Long? = null

        fun view() = FiresHeld(request, asked, mine, state)
    }

    companion object {
        const val MAX_PROVIDERS = 4
        const val MAX_HELD = 50
        const val MAX_OFFERS_PER_MINUTE = 10
        const val MAX_ASKS_PER_MINUTE = 10

        /** The least time between two statuses of one request. */
        const val STATUS_GAP_MS = 1_000L

        // How long a request stays held after its asking.
        private const val KEEP_MS = 24 * 60 * 60 * 1_000L
    }
}

private const val MS_PER_S = 1_000L
