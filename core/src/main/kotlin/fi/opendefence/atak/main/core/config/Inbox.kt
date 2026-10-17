package fi.opendefence.atak.main.core.config

/** Why a received list does not replace the accepted one. */
enum class KeepReason {
    /** A key is missing or the checksum does not match: ATAK applies a package's keys one at a time. Look again. */
    INCOMPLETE,

    /** A meta line or a text that cannot be read strictly: corruption or tampering. */
    UNREADABLE,

    /** An older version, or the loser of a tie. */
    OLDER,

    /** The accepted list itself, sent again. */
    SAME,

    /** More than [Inbox.MAX_AHEAD] versions ahead of the accepted one: forged, or from a wrong counter. */
    TOO_FAR_AHEAD,
}

/** Why the inbox holds nothing to decide on. */
enum class IgnoreReason {
    /** A list without a meta line, on a phone that has accepted a list before. */
    NO_META_AFTER_FIRST,

    /** No ODMain list at all. */
    NOTHING,
}

/** What to do with what ATAK's preferences hold. */
sealed interface Decision {
    /** Switch to [setup]. */
    data class Accept(
        val setup: Setup,
    ) : Decision

    data class KeepOld(
        val reason: KeepReason,
    ) : Decision

    data class Ignore(
        val reason: IgnoreReason,
    ) : Decision
}

/**
 * ATAK's preferences are only an inbox: a list there replaces the accepted one only if it is whole, strictly valid and
 * newer. Versions are counters, so a phone with a wrong clock cannot win or freeze the list.
 */
object Inbox {
    /** How far ahead of the accepted version a list may be. A phone's first list may carry any version. */
    const val MAX_AHEAD = 1000L

    /** The decision on [received], the ODMain keys ATAK's preferences hold, given the [accepted] list (null: none yet). */
    fun decide(
        received: Map<String, String>,
        accepted: Setup?,
    ): Decision {
        if (Setup.KEYS.none { it in received }) return Decision.Ignore(IgnoreReason.NOTHING)
        if (Setup.KEY !in received) {
            if (accepted != null) return Decision.Ignore(IgnoreReason.NO_META_AFTER_FIRST)
            return Setup.legacy(received)?.let { Decision.Accept(it) } ?: Decision.KeepOld(KeepReason.UNREADABLE)
        }
        val (meta, checksum) = Setup.meta(received[Setup.KEY]) ?: return Decision.KeepOld(KeepReason.UNREADABLE)
        if (Setup.KEYS.any { it !in received }) return Decision.KeepOld(KeepReason.INCOMPLETE)
        val setup = Setup.content(received, meta) ?: return Decision.KeepOld(KeepReason.UNREADABLE)
        if (setup.checksum() != checksum) return Decision.KeepOld(KeepReason.INCOMPLETE)
        return against(setup, meta, accepted)
    }

    private fun against(
        setup: Setup,
        meta: SetupMeta,
        accepted: Setup?,
    ): Decision {
        if (accepted == null) return Decision.Accept(setup)
        val old = accepted.meta
        val base = old?.version ?: 0L // a list without a meta line counts as version 0
        return when {
            meta.version > base + MAX_AHEAD -> Decision.KeepOld(KeepReason.TOO_FAR_AHEAD)

            meta.version > base -> Decision.Accept(setup)

            meta.version < base -> Decision.KeepOld(KeepReason.OLDER)

            old == null -> Decision.Accept(setup)

            // a versioned list beats one without a meta line
            setup == accepted -> Decision.KeepOld(KeepReason.SAME)

            tie(setup, meta, accepted, old) > 0 -> Decision.Accept(setup)

            else -> Decision.KeepOld(KeepReason.OLDER)
        }
    }

    // Two lists of one version: the later publish wins, then the publisher, the setup id and the checksum, so every
    // phone ends on the same list.
    private fun tie(
        setup: Setup,
        meta: SetupMeta,
        accepted: Setup,
        old: SetupMeta,
    ): Int =
        when {
            meta.published != old.published -> meta.published.compareTo(old.published)
            meta.publisher != old.publisher -> meta.publisher.compareTo(old.publisher)
            meta.setupId != old.setupId -> meta.setupId.compareTo(old.setupId)
            else -> setup.checksum().compareTo(accepted.checksum())
        }
}
