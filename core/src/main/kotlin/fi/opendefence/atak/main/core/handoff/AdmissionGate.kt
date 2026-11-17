package fi.opendefence.atak.main.core.handoff

/**
 * What a registry checks before it lets a provider's OFFER, BAR_OFFER, FIRES_OFFER or SETTING_OFFER change anything
 * (`contract/IN-ATAK.md`, Trust; J6), in this order and in this one place: the nonce first, so a forged message uses up
 * no limit; then a repeat of what is held, free; then the provider's rate ([Rates]); then the
 * version, reported once a version. A registry with its own checks after these puts them after the gate. Not
 * thread-safe: use it on the thread ATAK delivers broadcasts on.
 */
internal class AdmissionGate(
    /** This start's nonce, a token: a message must echo it. Never logged. */
    private val nonce: String,
    /** Monotonic milliseconds. */
    private val clock: () -> Long,
    /** The API versions ODMain speaks. */
    private val versions: IntRange,
    /** At most this many messages a minute from one provider, repeats aside. */
    offersPerMinute: Int,
) {
    private val rates = Rates(offersPerMinute)
    private val reportedVersions = mutableSetOf<Int>()

    init {
        require(HandoffApi.isToken(nonce)) { "not a nonce" }
    }

    /** Whether [echo] is not this start's nonce: forged by another app, or sent before ODMain restarted. */
    fun forged(echo: String?): Boolean = echo != nonce

    /**
     * Null when the message of [provider] at API [version], echoing [echo], passes, and the registry goes on; else the
     * first check to refuse it:
     * 1. [Verdict.FORGED]: [echo] is not this start's nonce.
     * 2. What [repeat] answers, called only now: a message that repeats one held is answered at once, and costs no rate.
     *    Null when it repeats nothing.
     * 3. [Verdict.RATE], then [Verdict.DROPPED]: over the provider's rate. A message of another version counts here too.
     * 4. [Verdict.VERSION], then [Verdict.DROPPED]: [version] is not one ODMain speaks; reported once a version.
     */
    fun admit(
        echo: String?,
        provider: String,
        version: Int,
        repeat: () -> Verdict?,
    ): Verdict? {
        if (forged(echo)) return Verdict.FORGED
        repeat()?.let { return it }
        rates.note(provider, clock())?.let { return it }
        if (version in versions) return null
        return if (reportedVersions.add(version)) Verdict.VERSION else Verdict.DROPPED
    }
}
