package fi.opendefence.atak.main.core.sheet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PageStackTest {
    @Test
    fun `a new stack shows its root alone`() {
        val stack = PageStack("menu")
        assertEquals("menu", stack.top)
        assertNull(stack.previous)
        assertEquals(1, stack.depth)
    }

    @Test
    fun `a push shows the page, and back goes to the one before`() {
        val stack = PageStack("menu")
        stack.push("orbat")
        assertEquals("orbat", stack.top)
        assertEquals("menu", stack.previous, "the title ‹ shows")
        assertEquals(2, stack.depth)
        assertTrue(stack.pop())
        assertEquals("menu", stack.top)
        assertEquals(1, stack.depth)
    }

    @Test
    fun `the root never pops`() {
        val stack = PageStack("menu")
        assertFalse(stack.pop())
        assertEquals("menu", stack.top)
        assertEquals(1, stack.depth)
    }

    @Test
    fun `a page already on the stack is gone back to, never there twice`() {
        val stack = PageStack("menu")
        stack.push("import")
        stack.push("orbat")
        stack.push("import")
        assertEquals(listOf("import", "menu"), listOfNotNull(stack.top, stack.previous))
        assertEquals(2, stack.depth)
        stack.push("import")
        assertEquals(2, stack.depth, "the top again changes nothing")
        stack.push("menu")
        assertEquals(1, stack.depth, "the root again is the root alone")
    }

    @Test
    fun `replace swaps the top, and pushes on the root`() {
        val stack = PageStack("menu")
        stack.push("import")
        stack.replace("orbat")
        assertEquals("orbat", stack.top)
        assertEquals("menu", stack.previous, "back from the builder is the menu, not the import list")
        assertEquals(2, stack.depth)
        val root = PageStack("menu")
        root.replace("orbat")
        assertEquals("orbat", root.top)
        assertEquals("menu", root.previous)
    }

    @Test
    fun `reset leaves the root alone`() {
        val stack = PageStack("menu")
        stack.push("favourites")
        stack.push("targets")
        stack.reset()
        assertEquals("menu", stack.top)
        assertEquals(1, stack.depth)
    }

    @Test
    fun `back goes back a page only on a deeper pane on screen with nothing else in the way`() {
        val stack = PageStack("menu")
        assertFalse(stack.takesBack(visible = true, busy = false), "on the root Back is ATAK's: it closes the pane")
        stack.push("orbat")
        assertTrue(stack.takesBack(visible = true, busy = false))
        assertFalse(stack.takesBack(visible = false, busy = false), "a pane hidden to its handle")
        assertFalse(stack.takesBack(visible = true, busy = true), "draw mode, the pen, the fire editor or a sheet")
    }
}
