package fi.opendefence.atak.main.core.sheet

/**
 * The pages of a pane, like an iOS navigation stack: [root] at the bottom, the page shown on top. ‹ and Back go back
 * one page; the root always stays.
 */
class PageStack<P : Any>(
    root: P,
) {
    private val pages: MutableList<P> = mutableListOf(root)

    /** The page shown. */
    val top: P get() = pages[pages.size - 1]

    /** The page ‹ goes back to; null on the root. */
    val previous: P? get() = if (pages.size > 1) pages[pages.size - 2] else null

    /** How many pages are on the stack, the root included. */
    val depth: Int get() = pages.size

    /** [page] on top; a page already on the stack is gone back to instead, so no page is ever there twice. */
    fun push(page: P) {
        val at = pages.indexOf(page)
        if (at < 0) pages.add(page) else truncate(at + 1)
    }

    /** [page] in place of the top, e.g. a list that led to it; on the root, on top of it. */
    fun replace(page: P) {
        pop()
        push(page)
    }

    /** Goes back one page; false on the root, which stays. */
    fun pop(): Boolean {
        if (pages.size == 1) return false
        pages.removeAt(pages.size - 1)
        return true
    }

    /** Back to the root alone, e.g. when the pane closes. */
    fun reset() = truncate(1)

    /**
     * Whether Back goes back a page: only on a pane on screen, deeper than its root, and while nothing else that takes
     * Back, e.g. draw mode or a sheet, is [busy]. Otherwise Back is ATAK's, which on the root closes the pane.
     */
    fun takesBack(
        visible: Boolean,
        busy: Boolean,
    ): Boolean = visible && !busy && pages.size > 1

    private fun truncate(size: Int) {
        while (pages.size > size) pages.removeAt(pages.size - 1)
    }
}
