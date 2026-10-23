package fi.opendefence.atak.main.core.inbox

/**
 * Whether the Timelines lanes are still: no finger on them, and nothing moved them since they last [settled], a swipe's
 * or a fling's scroll, or a pinch. What waits for that ([whenStill]), as an older read that came in, runs then, so the
 * lanes are never laid out anew under a moving finger. The caller says when a finger goes [down] and the last one is
 * [up], when the lanes [moved], and that they [settled] a moment after the last move: no clock is kept here. Memory
 * only, on one thread.
 */
class Stillness {
    private var touching = false
    private var moving = false
    private var waiting: (() -> Unit)? = null

    /** Whether no finger is on the lanes and nothing moved them since they last settled. */
    val still: Boolean get() = !touching && !moving

    /** [then] runs once the lanes are still: now where they are, else as they settle; a later one takes its place. */
    fun whenStill(then: () -> Unit) {
        waiting = then
        run()
    }

    /** A finger went down on the lanes. */
    fun down() {
        touching = true
    }

    /** The last finger left the lanes: a fling may move them on, so they are still only once they settle. */
    fun up() {
        touching = false
        moving = true
    }

    /** The lanes moved. */
    fun moved() {
        moving = true
    }

    /** A moment went by with no move: what waits runs, unless a finger is on the lanes. */
    fun settled() {
        moving = false
        run()
    }

    private fun run() {
        if (!still) return
        val then = waiting ?: return
        waiting = null
        then()
    }
}
