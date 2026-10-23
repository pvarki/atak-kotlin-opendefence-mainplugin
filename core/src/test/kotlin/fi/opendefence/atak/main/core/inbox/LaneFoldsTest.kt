package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LaneFoldsTest {
    private val recon = "2a8951a5-54bc-4ea0-91f1-0fb62c5f59fe"
    private val patrol = "5ecc37dc-c31b-46a3-a631-4653ed3b63b0"

    @Test
    fun `every lane starts folded, and stays as last left`() {
        val none = LaneFolds.parse(null)
        assertTrue(none.folded(recon))
        assertTrue(none.folded(LaneFolds.DIRECT))
        val open = none.toggled(recon).toggled(LaneFolds.DIRECT)
        assertFalse(open.folded(recon))
        assertFalse(open.folded(LaneFolds.DIRECT))
        assertTrue(open.folded(patrol))
        assertEquals("direct,$recon", open.format(), "the newest unfolded first")
        val back = LaneFolds.parse(open.format())
        assertFalse(back.folded(recon), "read back as written")
        assertTrue(back.toggled(recon).folded(recon), "folded again")
        assertEquals("direct", back.toggled(recon).format())
        assertEquals("LaneFolds(2 unfolded)", back.toString())
    }

    @Test
    fun `a planted preference keeps only lane keys, once, at most 64`() {
        val read = LaneFolds.parse("direct,,DIRECT,$recon,$recon,${recon.uppercase()},../x,$patrol x")
        assertEquals("direct,$recon", read.format())
        assertTrue(LaneFolds.parse("x".repeat(LaneFolds.MAX * 37 + 1)).folded(LaneFolds.DIRECT), "too long: all folded")
        assertEquals("", LaneFolds.ALL_FOLDED.toggled("not a key").format(), "only a lane's key unfolds")
        val many = (0 until LaneFolds.MAX + 1).map { "%08x-0000-4000-8000-000000000000".format(it) }
        val all = many.fold(LaneFolds.ALL_FOLDED) { f, k -> f.toggled(k) }
        assertTrue(all.folded(many.first()), "the one unfolded longest ago folds")
        assertFalse(all.folded(many.last()))
        assertEquals(all.format(), LaneFolds.parse(all.format()).format(), "64 read back whole")
        assertEquals(LaneFolds.MAX, all.format().split(",").size)
    }
}
