package fi.opendefence.atak.main.core.handoff

/**
 * The settings the family plugins offer (`contract/IN-ATAK.md`, Settings): at most [MAX_PER_PROVIDER] for one plugin and
 * [MAX_SETTINGS] in all, in the order first offered, each with its caption, options, default and the provider's key. It
 * checks the `nonce` first, so a forged message takes no room or rate. An offer only ever adds a row to the admin
 * section: the value an admin picks is ODMain's own and travels in the setup, never from here. Not thread-safe: use it
 * on the thread ATAK delivers broadcasts on.
 */
class SettingsRegistry(
    /** This start's nonce, a token, the one PING gives: a SETTING_OFFER or SETTING_WITHDRAW must echo it. Never logged. */
    private val nonce: String,
    /** Monotonic milliseconds. */
    private val clock: () -> Long,
) {
    private val live = LinkedHashMap<Pair<String, String>, SettingOffer>()
    private val rates = Rates(MAX_OFFERS_PER_MINUTE)
    private val reportedVersions = mutableSetOf<Int>()

    init {
        require(HandoffApi.isToken(nonce)) { "not a nonce" }
    }

    /** The live settings, in the order they were first offered. */
    val offers: List<SettingOffer>
        get() = live.values.toList()

    /**
     * Takes [offer] if it echoes this start's [nonce], checked first. A repeat of an offer held is free of the rate. A new
     * setting past [MAX_PER_PROVIDER] for its plugin or [MAX_SETTINGS] in all is [Verdict.FULL]; an offer that changes a
     * held setting's label, options or default is [Verdict.CLAIMED], refused until the plugin withdraws; any other change,
     * such as a new key after the plugin restarted, updates the offer in place, keeping its place in the order.
     */
    fun offer(
        offer: SettingOffer,
        nonce: String?,
    ): Verdict {
        if (forged(nonce)) return Verdict.FORGED
        val at = offer.provider to offer.setting
        val same = live[at]
        if (same == offer) return Verdict.TAKEN
        rates.note(offer.provider, clock())?.let { return it }
        if (offer.version !in HandoffApi.VERSION_MIN..HandoffApi.VERSION) {
            return if (reportedVersions.add(offer.version)) Verdict.VERSION else Verdict.DROPPED
        }
        if (same == null) {
            if (live.keys.count { it.first == offer.provider } >= MAX_PER_PROVIDER || live.size >= MAX_SETTINGS) return Verdict.FULL
        } else if (same.label != offer.label || same.options != offer.options || same.first != offer.first) {
            return Verdict.CLAIMED
        }
        live[at] = offer
        return Verdict.TAKEN
    }

    /**
     * Whether a SETTING is due for [offer] once it is taken: it is the first for its plugin's setting since ODMain
     * started, or comes with a new key. A free repeat needs none. Ask before [offer].
     */
    fun isNew(offer: SettingOffer): Boolean = live[offer.provider to offer.setting]?.key != offer.key

    /** Takes every setting of [provider] off, if the withdrawal echoes this start's [nonce]. */
    fun withdraw(
        provider: String,
        nonce: String?,
    ): Verdict {
        if (forged(nonce)) return Verdict.FORGED
        live.keys.removeAll { it.first == provider }
        return Verdict.TAKEN
    }

    private fun forged(echo: String?): Boolean = echo != nonce

    companion object {
        const val MAX_PER_PROVIDER = 4
        const val MAX_SETTINGS = 8
        const val MAX_OFFERS_PER_MINUTE = 10
    }
}
