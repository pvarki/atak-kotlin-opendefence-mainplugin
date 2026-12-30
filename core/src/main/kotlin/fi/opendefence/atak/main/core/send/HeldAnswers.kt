package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.handoff.FiresRegistry
import fi.opendefence.atak.main.core.item.Answer

/** An answer held for a TAK server: its item's [uid], its [feed], and the [answer] its item was made with. */
data class HeldAnswer(
    val uid: String,
    val feed: Feed,
    val answer: Answer,
)

/**
 * The fire answers made while no TAK server was connected, by uid, each with its feed and the answer itself: Data Sync
 * drops a send then, and sends whatever the map holds under the uid when it goes, so an item that does not carry the
 * answer made here, as when another device's answer replaced it, is not sent ([take]). One device's answers to a request
 * share a uid, and the newest replaced the item on the map, so a uid held twice is held once, as the newest. At most
 * [limit], the oldest out first.
 */
class HeldAnswers(
    private val limit: Int = FiresRegistry.MAX_HELD,
) {
    /** What [take] found: the uids due, by feed, and how many held answers it dropped instead. */
    class Taken(
        val byFeed: Map<Feed, List<String>>,
        val dropped: Int,
    ) {
        /** How many answers [byFeed] holds. */
        val due: Int get() = byFeed.values.sumOf { it.size }
    }

    private val held = LinkedHashMap<String, HeldAnswer>()

    val isEmpty: Boolean get() = held.isEmpty()

    /** The answers held, oldest first. */
    val entries: List<HeldAnswer> get() = held.values.toList()

    /**
     * Holds the answer [uid], made as [answer], for [feed], in place of one held of the same uid, as the newest. Returns
     * how many answers it pushed out of the limit: 0 or 1.
     */
    fun hold(
        uid: String,
        feed: Feed,
        answer: Answer,
    ): Int {
        held.remove(uid)
        held[uid] = HeldAnswer(uid, feed, answer)
        if (held.size <= limit) return 0
        held.remove(held.keys.first())
        return 1
    }

    /** The answer [uid] went on its own, so none is held for it. */
    fun sent(uid: String) {
        held.remove(uid)
    }

    /**
     * Takes the answers whose feed is [ready], a TAK server that holds it being connected, and returns those still due:
     * those whose feed is in [writable] and whose item on the map still carries the answer made here, as [kept] says (the
     * answer the item under the uid holds, null when none is there or it holds none). The rest of those taken are dropped
     * and counted. An answer whose feed is not ready stays held. The answers are grouped by feed in the order they were
     * held.
     */
    fun take(
        writable: Set<Feed>,
        ready: (Feed) -> Boolean,
        kept: (String) -> Answer?,
    ): Taken {
        val taken = held.values.filter { ready(it.feed) }
        val due = taken.filter { it.feed in writable && kept(it.uid) == it.answer }
        taken.forEach { held.remove(it.uid) }
        return Taken(due.groupBy({ it.feed }, { it.uid }), taken.size - due.size)
    }
}
