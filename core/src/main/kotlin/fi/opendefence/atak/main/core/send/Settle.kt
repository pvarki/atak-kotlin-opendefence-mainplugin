package fi.opendefence.atak.main.core.send

/**
 * When the sends held while no TAK server was connected may go: once one has been connected for [MS] without a break
 * the [LinkWatch] saw, a gap between its ticks as much as a tick with none connected. Data Sync drops a send made while
 * none is (ATAK-NOTES.md), and the wait is a margin after a reconnect. The link is any server's: one that comes back while
 * another has stayed up gets no margin.
 */
object Settle {
    const val MS = 15_000L

    /** Whether held sends go now, with the TAK [link] as the tick saw it, null while no server is connected. */
    fun due(link: Link?): Boolean = link != null && link.now - link.since >= MS
}
