package fi.opendefence.atak.main.core.handoff

/**
 * The settings the family plugins offer (`contract/IN-ATAK.md`, Settings): at most [MAX_PER_PROVIDER] for one plugin and
 * [MAX_SETTINGS] in all, in the order first offered, each with its caption, options, default and the provider's key. It
 * checks the `nonce` first, so a forged message takes no room or rate. An offer only ever adds a row to the admin
 * section: the value an admin picks is ODMain's own and travels in the setup, never from here. It also holds the one pick
 * call live for each picked setting, and what the plugin called the values picked, in memory only. Not thread-safe: use
 * it on the thread ATAK delivers broadcasts on.
 */
class SettingsRegistry(
    /** This start's nonce, a token, the one PING gives: a SETTING_OFFER or SETTING_WITHDRAW must echo it. Never logged. */
    nonce: String,
    versions: IntRange = HandoffApi.VERSION_MIN..HandoffApi.VERSION,
    /** Monotonic milliseconds. */
    private val clock: () -> Long,
) {
    private val live = LinkedHashMap<Pair<String, String>, SettingOffer>()
    private val gate = AdmissionGate(nonce, clock, versions, MAX_OFFERS_PER_MINUTE)

    // The pick call live for a picked setting, by its provider and setting, and when it started: a new tap replaces it.
    private val picks = LinkedHashMap<Pair<String, String>, LivePick>()

    // What a plugin called a value a pick returned, by provider, setting and value; the oldest forgotten past MAX_CAPTIONS.
    private val captions = LinkedHashMap<CaptionKey, String>()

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
        val at = offer.provider to offer.setting
        val same = live[at]
        gate.admit(nonce, offer.provider, offer.version) { Verdict.TAKEN.takeIf { same == offer } }?.let { return it }
        if (same == null) {
            if (live.keys.count { it.first == offer.provider } >= MAX_PER_PROVIDER || live.size >= MAX_SETTINGS) return Verdict.FULL
        } else if (same.label != offer.label || same.pick != offer.pick || same.options != offer.options || same.first != offer.first) {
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

    /**
     * Takes every setting of [provider] off, if the withdrawal echoes this start's [nonce], with its pick calls and the
     * captions its picks returned.
     */
    fun withdraw(
        provider: String,
        nonce: String?,
    ): Verdict {
        if (gate.forged(nonce)) return Verdict.FORGED
        live.keys.removeAll { it.first == provider }
        picks.keys.removeAll { it.first == provider }
        captions.keys.removeAll { it.provider == provider }
        return Verdict.TAKEN
    }

    /**
     * Starts a pick for the picked setting [setting] of [provider]: [call], a fresh token, becomes the one live call for
     * it, replacing the one before. The offer to send the plugin, or null when that setting is not live and picked, or
     * [call] is no token or is another setting's live call.
     */
    fun beginPick(
        provider: String,
        setting: String,
        call: String,
    ): SettingOffer? {
        val at = provider to setting
        val offer = live[at]?.takeIf { it.pick && HandoffApi.isToken(call) } ?: return null
        if (picks.any { it.key != at && it.value.call == call }) return null
        picks[at] = LivePick(call, clock())
        return offer
    }

    /**
     * Takes a plugin's answer to a pick: only for the live call of a live picked setting, with that provider's key, no later
     * than [PICK_WINDOW_MS] after the tap. A wrong or missing key is [Verdict.FORGED] and leaves the call live, so that no
     * other app can end a pick; any other result, for a call not live, one that ran out or one whose setting went, is
     * [Verdict.ABSENT]. A taken `picked` result remembers the caption for the value, and ends the call, as `cancel` does.
     */
    fun pickResult(result: PickResult): PickOutcome {
        val (at, pick) = picks.entries.firstOrNull { it.value.call == result.call } ?: return PickOutcome(Verdict.ABSENT)
        val offer = live[at]?.takeIf { it.pick }
        if (offer == null) {
            picks.remove(at)
            return PickOutcome(Verdict.ABSENT)
        }
        if (result.key != offer.key) return PickOutcome(Verdict.FORGED)
        picks.remove(at)
        if (clock() - pick.started > PICK_WINDOW_MS) return PickOutcome(Verdict.ABSENT)
        val value = result.value ?: return PickOutcome(Verdict.TAKEN, offer)
        val named = CaptionKey(offer.provider, offer.setting, value)
        captions.remove(named)
        result.caption?.let { captions[named] = it }
        while (captions.size > MAX_CAPTIONS) captions.remove(captions.keys.first())
        return PickOutcome(Verdict.TAKEN, offer, value)
    }

    /** What [provider] called [value] of its picked setting [setting] when a pick returned it on this phone, if it did. */
    fun caption(
        provider: String,
        setting: String,
        value: String,
    ): String? = captions[CaptionKey(provider, setting, value)]

    private data class CaptionKey(
        val provider: String,
        val setting: String,
        val value: String,
    )

    private class LivePick(
        val call: String,
        val started: Long,
    )

    companion object {
        const val MAX_PER_PROVIDER = 4
        const val MAX_SETTINGS = 8
        const val MAX_OFFERS_PER_MINUTE = 10

        /** A pick result counts for 10 minutes after the tap. */
        const val PICK_WINDOW_MS = 10 * 60_000L

        /** The captions kept, the oldest forgotten first. */
        const val MAX_CAPTIONS = 16
    }
}

/**
 * What [SettingsRegistry.pickResult] made of a result: its [verdict], and for [Verdict.TAKEN] the [offer] of the setting
 * and the [value] the user picked, null when they cancelled.
 */
class PickOutcome(
    val verdict: Verdict,
    val offer: SettingOffer? = null,
    val value: String? = null,
)
