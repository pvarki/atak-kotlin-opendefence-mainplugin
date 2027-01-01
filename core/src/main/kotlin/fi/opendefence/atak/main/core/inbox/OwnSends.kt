package fi.opendefence.atak.main.core.inbox

/** Whose a copy of a mark is, as the Inbox takes it in. */
enum class Origin {
    /**
     * Mine: the echo of my own send, a mark I sent when the Inbox is built from the map or ATAK puts it back, a copy
     * from the network of one of my marks, Data Sync's catch-up of an item I sent or made, or a new item made here.
     * Never an alert.
     */
    MINE,

    /** Someone else's report, or their live change of an item I only sent. */
    THEIRS,

    /** A mark I sent, changed on this device after its echo, as ATAK's own editors do: not taken in. */
    LOCAL,
}

/**
 * What makes a copy of a mark mine: its uid is in the [sent] set, in the [made] set or one of my marks ([mine]), which
 * hold more than [SentSet]'s cap, and it is the echo of my own send on the map. ATAK
 * puts a mark I send on my map at once, so a copy within [window] of my send is its echo. A later copy is someone
 * else's only when ATAK imported it from the network, or the Inbox already holds the mark: ATAK's own editors refresh
 * a mark on this device too (its colour, type, echelon or a vertex), and that is never someone else's report. When the
 * Inbox is built from the map, or ATAK puts back what it saved, nothing tells them apart, so a uid I sent counts as
 * mine. A new item ATAK added that names this device its author is mine too, and so is a copy from the network of one
 * of my marks ([origin]). Naming this device its author never makes mine a report the Inbox holds, an import, ATAK's
 * put-back or the build from the map: ATAK also adds and refreshes an item while it imports it from the network, any
 * sender can write the parent uid, and ATAK keeps it on what it saves. So an added item no import followed is noted in
 * [made] ([added]), to stay mine after a restart, and leaves it when a copy from the network of it comes ([imported]),
 * which Data Sync's catch-up never makes mine. Times are monotonic. Not thread-safe.
 */
class OwnSends(
    private val sent: SentSet,
    private val made: MadeSet,
    /** Whether a uid is one of my marks. */
    private val mine: (String) -> Boolean = { false },
    private val window: Long = WINDOW_MS,
) {
    private val at = LinkedHashMap<String, Long>()

    // The new items ATAK added naming this device their author, each with when, until an import says otherwise.
    private val adds = LinkedHashMap<String, Long>()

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
     * holds the mark already, and [fromMap] when the Inbox is built from the map or ATAK puts the mark back. [authored]
     * when ATAK names this device its author on an add or a refresh: it makes a new item mine, and never one the Inbox
     * [held] already, an import or one [fromMap], since ATAK also adds and refreshes an item while it imports it from
     * the network, any sender can write that name, and ATAK keeps it on what it saves. A copy of one of my marks from
     * the network is mine too: another device's change is FOR YOU's alone, and a catch-up is my own content. [catchUp]
     * when Data Sync fetched it after offline time: a uid this device sent is mine then, as on the map; a live copy from
     * the network of an item I only sent is someone else's change, and so is any copy of one only noted as made here.
     */
    fun origin(
        uid: String,
        now: Long,
        imported: Boolean,
        held: Boolean,
        fromMap: Boolean = false,
        authored: Boolean = false,
        catchUp: Boolean = false,
    ): Origin {
        if (uid !in sent && uid !in made && !mine(uid)) {
            return if (authored && !held && !imported && !fromMap) Origin.MINE else Origin.THEIRS
        }
        if (fromMap || echo(uid, now) || (imported && (mine(uid) || (catchUp && uid in sent)))) return Origin.MINE
        return if (imported || held) Origin.THEIRS else Origin.LOCAL
    }

    /**
     * ATAK added [uid] at [now] naming this device its author, and [origin] took it as mine: made here once [MADE_MS]
     * passes with no import of it ([made]). Whether it began to wait: not one sent, made or one of my marks, nor one
     * waiting already. At most [MAX_PENDING] wait, the oldest out first.
     */
    fun added(
        uid: String,
        now: Long,
    ): Boolean {
        if (uid in sent || uid in made || mine(uid) || uid in adds) return false
        adds[uid] = now
        while (adds.size > MAX_PENDING) adds.remove(adds.keys.first())
        return true
    }

    /**
     * ATAK imported [uid], from the network when [network] or not: its add was the import's, so it was not made here. A
     * copy from the network also takes it out of [made]: a feed never sends an item back to its sender, so the copy is
     * someone else's, and whoever wrote this device as its author wrote it. A Data Sync catch-up counts as a network
     * import, so it ends a made-here note too; that fails safe, with an extra alert. Whether [made] lost it, for `:app`
     * to save.
     */
    fun imported(
        uid: String,
        network: Boolean,
    ): Boolean {
        adds.remove(uid)
        return network && made.remove(uid)
    }

    /**
     * The adds no import followed within [MADE_MS] by [now], noted in [made] at [epochNow], so ATAK's put-back and the
     * build from the map keep them mine after a restart. Whether any was, for `:app` to save the made set.
     */
    fun made(
        now: Long,
        epochNow: Long,
    ): Boolean {
        val due = adds.filterValues { now - it >= MADE_MS }.keys.toList()
        due.forEach {
            adds.remove(it)
            made.add(it, epochNow)
        }
        return due.isNotEmpty()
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

        /** ATAK imports a network copy right after its add: an add no import followed this long was made here. */
        const val MADE_MS = 2_000L

        // Sends remembered for their echo, and adds for their import: a user places a few marks a minute at most.
        private const val MAX_PENDING = 64
    }
}
