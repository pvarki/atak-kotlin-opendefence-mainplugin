package fi.opendefence.atak.main.core.config

/** Why a received setup does not replace the accepted one. */
enum class KeepReason {
    /** Not a published setup: it has no meta line. */
    UNREADABLE,

    /** An older version. */
    OLDER,

    /** The accepted setup itself, sent again. */
    SAME,

    /** More than [SetupInbox.MAX_AHEAD] versions ahead of the accepted one: forged, or from a wrong counter. */
    TOO_FAR_AHEAD,
}

/** What to do with a setup the TAK server holds. */
sealed interface Decision {
    /** Switch to [setup]. */
    data class Accept(
        val setup: Setup,
    ) : Decision

    data class KeepOld(
        val reason: KeepReason,
    ) : Decision
}

/**
 * A published setup replaces the accepted one only if it is newer, or another setup of the same version: two admins who
 * publish at once both make one version, and the copy the server keeps wins on every phone, whichever came first.
 * Versions are counters, so a phone with a wrong clock cannot win or freeze the setup.
 */
object SetupInbox {
    /** How far ahead of the accepted version a setup may be. A phone's first setup may carry any version. */
    const val MAX_AHEAD = 1000L

    /**
     * Published setups from newest to oldest, for the pick from one download: the higher version, then for one version
     * the later publish, the publisher, the setup id and the checksum, so every phone that sees the same setups picks
     * the same one. A setup without a meta line is older than any with one.
     */
    val ORDER: Comparator<Setup> =
        compareBy<Setup>({ it.meta?.version }, { it.meta?.published }, { it.meta?.publisher }, { it.meta?.setupId }, { it.checksum() })

    /** The decision on [received], a setup the server holds, given the [accepted] one (null: none yet). */
    fun decide(
        received: Setup,
        accepted: Setup?,
    ): Decision {
        val meta = received.meta ?: return Decision.KeepOld(KeepReason.UNREADABLE)
        if (accepted == null) return Decision.Accept(received)
        val base = accepted.meta?.version ?: 0L // a setup without a meta line counts as version 0
        return when {
            meta.version > base + MAX_AHEAD -> Decision.KeepOld(KeepReason.TOO_FAR_AHEAD)

            received == accepted -> Decision.KeepOld(KeepReason.SAME)

            meta.version >= base -> Decision.Accept(received)

            // the same version: the server's pick now
            else -> Decision.KeepOld(KeepReason.OLDER)
        }
    }
}
