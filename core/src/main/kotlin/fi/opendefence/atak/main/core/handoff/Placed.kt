package fi.opendefence.atak.main.core.handoff

/**
 * The uids of the points this device placed while ODMain runs, the newest [max]: the only thing that makes a mark
 * `own`. A mark's parent and its `__odmain` owner come from whoever sent it, so neither does. Memory only: after a
 * restart, ODMain's earlier marks read as their owner's, like anyone's.
 */
class Placed(
    private val max: Int = MAX,
) {
    private val uids = LinkedHashSet<String>()

    fun add(uid: String) {
        uids.remove(uid)
        uids.add(uid)
        if (uids.size > max) uids.remove(uids.first())
    }

    operator fun contains(uid: String): Boolean = uid in uids

    private companion object {
        const val MAX = 1_000
    }
}
