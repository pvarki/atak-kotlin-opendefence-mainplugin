package fi.opendefence.atak.main.core.inbox

/**
 * The order Timelines show their lanes in, for one opening: the busiest first as the sheet opens ([TimelineLanes.order]),
 * and that order kept as the lanes are built again, e.g. by 'Update', so a lane never moves under the user's finger.
 * One per opening.
 */
class LaneOrder {
    private var opened: List<String>? = null

    /**
     * The indices of [keys], each lane's key, in the order they show. The first call fixes the order by how many marks
     * each lane holds, [busy], the busiest first, those as busy in the order given; later calls keep it, a lane the
     * first did not know last, in the order given.
     */
    fun of(
        keys: List<String>,
        busy: List<Int>,
    ): List<Int> {
        require(keys.size == busy.size) { "a count for each lane" }
        val order = opened ?: TimelineLanes.order(busy).map { keys[it] }.also { opened = it }
        return keys.indices.sortedBy { order.indexOf(keys[it]).takeIf { i -> i >= 0 } ?: Int.MAX_VALUE }
    }
}
