package fi.opendefence.atak.main.core.inbox

/** Whose a copy of a mark is, as the Inbox takes it in. */
enum class Origin {
    /**
     * Mine: the echo of my own send, or a mark I sent when the Inbox is built from the map or ATAK puts it back. Never an
     * alert.
     */
    MINE,

    /** Someone else's report, or their update of a mark I sent. */
    THEIRS,

    /** A mark I sent, changed on this device after its echo, as ATAK's own editors do: not taken in. */
    LOCAL,
}

/**
 * What makes a copy of a mark mine: its uid is in the [sent] set or one of my marks ([mine]), which hold more than
 * [SentSet]'s cap, and it is the echo of my own send on the map. ATAK
 * puts a mark I send on my map at once, so a copy within [window] of my send is its echo. A later copy is someone
 * else's only when ATAK imported it from the network, or the Inbox already holds the mark: ATAK's own editors refresh
 * a mark on this device too (its colour, type, echelon or a vertex), and that is never someone else's report. When the
 * Inbox is built from the map, or ATAK puts back what it saved, nothing tells them apart, so a uid I sent counts as
 * mine. Times are monotonic. Not thread-safe.
 */
class OwnSends(
    private val sent: SentSet,
    /** Whether a uid is one of my marks. */
    private val mine: (String) -> Boolean = { false },
    private val window: Long = WINDOW_MS,
) {
    private val at = LinkedHashMap<String, Long>()

    /** I sent [uid] at [epochNow] and [now], monotonic: recorded in [sent], which `:app` then saves. */
    fun sent(
        uid: String,
        epochNow: Long,
        now: Long,
    ) {
        sent.add(uid, epochNow)
        at.remove(uid)
        at[uid] = now
        while (at.size > MAX_PENDING) at.remove(at.keys.first())
    }

    /**
     * Whose a copy of [uid] seen at [now] is: [imported] when ATAK took it in from the network, [held] when the Inbox
     * holds the mark already, and [fromMap] when the Inbox is built from the map or ATAK puts the mark back.
     */
    fun origin(
        uid: String,
        now: Long,
        imported: Boolean,
        held: Boolean,
        fromMap: Boolean = false,
    ): Origin {
        if (uid !in sent && !mine(uid)) return Origin.THEIRS
        if (fromMap || echo(uid, now)) return Origin.MINE
        return if (imported || held) Origin.THEIRS else Origin.LOCAL
    }

    private fun echo(
        uid: String,
        now: Long,
    ): Boolean {
        val sentAt = at[uid] ?: return false
        return now - sentAt in 0..window
    }

    companion object {
        const val WINDOW_MS = 5_000L

        // Sends remembered for their echo: a user places a few marks a minute at most.
        private const val MAX_PENDING = 64
    }
}
