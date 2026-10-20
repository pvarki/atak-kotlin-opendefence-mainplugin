package fi.opendefence.atak.main.core.inbox

/**
 * The items offered a feed banner since it last showed, each under its feed or Direct, the latest one it came under.
 * The banner tells of those still unread when it shows: one item alone, or '37 new · RECON 30 · Direct 7'. Network
 * input fills it while a sheet holds the banner back, so past [cap] the items no longer unread go: with the [FeedInbox]
 * rows' unread state, that keeps it at [FeedInbox.MAX_ROWS]. Not thread-safe.
 */
class FeedTally(
    private val cap: Int = FeedInbox.MAX_ROWS,
) {
    private val offered = LinkedHashMap<String, LinkedHashSet<String>>()

    /** The item [key] was offered under [source]; past the cap, the items no longer [unread] go. */
    fun add(
        source: String,
        key: String,
        unread: (String) -> Boolean,
    ) {
        offered.values.forEach { it.remove(key) }
        offered.getOrPut(source) { LinkedHashSet() }.add(key)
        if (offered.values.sumOf { it.size } > cap) offered.values.forEach { it.retainAll(unread) }
        offered.values.removeAll { it.isEmpty() }
    }

    /** The items offered and still [unread], by source, the most first, sources with none left out; then none. */
    fun take(unread: (String) -> Boolean): List<Pair<String, List<String>>> {
        val tally =
            offered
                .map { (source, keys) -> source to keys.filter(unread) }
                .filter { it.second.isNotEmpty() }
                .sortedByDescending { it.second.size }
        clear()
        return tally
    }

    /** Forgets every item offered: their banner was dropped. */
    fun clear() = offered.clear()
}
