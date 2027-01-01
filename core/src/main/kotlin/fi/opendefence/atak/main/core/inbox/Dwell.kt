package fi.opendefence.atak.main.core.inbox

/**
 * Which rows have been on screen long enough to count as read: [threshold] milliseconds without a break. A row
 * scrolled away, a pocket open or a screen gone dark starts its count again. Times are monotonic. Not thread-safe.
 */
class Dwell(
    private val threshold: Long = THRESHOLD_MS,
) {
    private val since = HashMap<String, Long>()
    private val done = HashSet<String>()

    /** The keys read since [clear], each as [seen] returned it. */
    val read: Set<String> get() = done

    /** The keys [visible] at [now]; returns those that have now been visible for [threshold], each once. */
    fun seen(
        visible: Set<String>,
        now: Long,
    ): Set<String> {
        since.keys.retainAll(visible)
        val read = HashSet<String>()
        for (key in visible) {
            if (key in done) continue
            if (now - since.getOrPut(key) { now } >= threshold) read.add(key)
        }
        done.addAll(read)
        return read
    }

    /**
     * The row of [key] shows unread now, [tracked] telling whether its row was already tracked. One read here and shown
     * unread again while still tracked stays read: its look is never counted twice, as when an Undo brings its dot back.
     * One shown after the list was filled again, so not tracked, is read anew: its count and its reading are forgotten,
     * and it is read again after the threshold.
     */
    fun shownUnread(
        key: String,
        tracked: Boolean,
    ) {
        if (tracked || key !in done) return
        since.remove(key)
        done.remove(key)
    }

    /** Forgets every count: the sheet closed. */
    fun clear() {
        since.clear()
        done.clear()
    }

    companion object {
        const val THRESHOLD_MS = 1_500L
    }
}
