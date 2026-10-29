package fi.opendefence.atak.main.send

import fi.opendefence.atak.main.core.send.Feed

/** The debug builds' test feed, which a release build does not have: no feed, and nothing ever sent. */
internal object TestFeeds {
    fun writable(): Set<Feed> = emptySet()

    @Suppress("UNUSED_PARAMETER")
    fun send(
        feed: Feed,
        uids: List<String>,
    ): Boolean = false
}
