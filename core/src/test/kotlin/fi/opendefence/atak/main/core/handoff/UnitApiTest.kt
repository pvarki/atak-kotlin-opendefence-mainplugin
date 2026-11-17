package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.orbat.Orbat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val ID = "0a".repeat(16)
private val NONCE = "5a".repeat(16)
private val company = Orbat.FINNISH_RIFLE_COMPANY
private val platoon = checkNotNull(company.unit("k-j1"))

class UnitApiTest {
    private val ask = mapOf("v" to "1", "id" to ID, "unit" to "k-j1")
    private val pick = mapOf("v" to "1", "id" to ID, "nonce" to NONCE, "title" to "Who asks")

    @Test
    fun `the actions are fixed`() {
        assertEquals("fi.opendefence.atak.main.api.UNIT", UnitApi.UNIT)
        assertEquals("fi.opendefence.atak.main.api.UNIT.result", UnitApi.UNIT_RESULT)
        assertEquals("fi.opendefence.atak.main.api.UNIT_PICK", UnitApi.PICK)
        assertEquals("fi.opendefence.atak.main.api.UNIT_PICK.result", UnitApi.PICK_RESULT)
        assertEquals("fi.opendefence.atak.main.api.UNITS_CHANGED", UnitApi.CHANGED)
    }

    @Test
    fun `decodes a question about a unit, or about mine`() {
        assertEquals(UnitApi.Ask(ID, "k-j1"), UnitApi.decodeUnit(ask))
        assertEquals(UnitApi.Ask(ID, UnitApi.MINE), UnitApi.decodeUnit(ask + ("unit" to "mine")))
        assertEquals(UnitApi.Ask(ID, "a".repeat(32)), UnitApi.decodeUnit(ask + ("unit" to "a".repeat(32))))
        assertEquals(UnitApi.Ask(ID, "k-j1"), UnitApi.decodeUnit(ask + ("other" to "ignored")))
    }

    @Test
    fun `refuses each malformed question whole`() {
        listOf(
            ask - "v",
            ask + ("v" to "2"),
            ask + ("v" to "01"),
            ask - "id",
            ask + ("id" to "x"),
            ask + ("id" to ID.uppercase()),
            ask - "unit",
            ask + ("unit" to "a".repeat(33)),
            ask + ("unit" to "a b"),
            ask + ("unit" to ""),
            ask + ("unit" to "k‮j1"),
            ask + ("id" to "a".repeat(65)),
        ).forEach { assertNull(UnitApi.decodeUnit(it), "$it") }
    }

    @Test
    fun `decodes a pick with its nonce`() {
        assertEquals(UnitApi.Pick(ID, "Who asks", null, null, mine = false) to NONCE, UnitApi.decodePick(pick))
        val full = pick + mapOf("under" to "k", "at" to "k-j1", "mine" to "1", "title" to "A".repeat(24))
        assertEquals(UnitApi.Pick(ID, "A".repeat(24), "k", "k-j1", mine = true) to NONCE, UnitApi.decodePick(full))
        assertEquals(UnitApi.Pick(ID, "Who asks", null, null, mine = false) to NONCE, UnitApi.decodePick(pick + ("x" to "1")))
    }

    @Test
    fun `refuses each malformed pick whole`() {
        listOf(
            pick - "v",
            pick + ("v" to "2"),
            pick - "id",
            pick + ("id" to "x"),
            pick - "nonce",
            pick + ("nonce" to "x"),
            pick - "title",
            pick + ("title" to ""),
            pick + ("title" to "A".repeat(25)),
            pick + ("title" to "a|b"),
            pick + ("title" to "  "),
            pick + ("under" to "a b"),
            pick + ("under" to "a".repeat(33)),
            pick + ("at" to ""),
            pick + ("at" to "a/b"),
            pick + ("mine" to "0"),
            pick + ("mine" to "true"),
            pick + ("mine" to ""),
        ).forEach { assertNull(UnitApi.decodePick(it), "$it") }
    }

    @Test
    fun `answers for a unit with its path, symbol and the units above it`() {
        val answer = assertNotNull(UnitApi.answer(company, "k-j1"))
        assertEquals("k-j1", answer.unit)
        assertEquals(company.label(platoon), answer.path)
        assertEquals("1J", answer.path)
        assertEquals(platoon.symbol.sidc, answer.sidc)
        assertEquals(listOf("k"), answer.up)
        val squad = assertNotNull(UnitApi.answer(company, "k-j1-r1"))
        assertEquals("1R/1J", squad.path)
        assertEquals(listOf("k-j1", "k"), squad.up, "nearest first")
    }

    @Test
    fun `the top unit has nothing above it, and an unknown unit no answer`() {
        assertEquals(emptyList(), assertNotNull(UnitApi.answer(company, "k")).up)
        assertEquals("1K", UnitApi.answer(company, "k")?.path)
        assertNull(UnitApi.answer(company, "nobody"))
        assertNull(UnitApi.answer(company, null))
        assertNull(UnitApi.answer(Orbat.EMPTY, "k"))
    }

    @Test
    fun `a chain 10 deep is cut to the 8 nearest units`() {
        val sidc = platoon.symbol.sidc
        val chain = Orbat.parse((0..9).joinToString("\n") { "u$it|U$it|$sidc|${if (it == 0) "" else "u${it - 1}"}" })
        val answer = assertNotNull(UnitApi.answer(chain, "u9"))
        assertEquals((8 downTo 1).map { "u$it" }, answer.up)
        assertEquals(UnitApi.MAX_UP, answer.up.size)
        val sent = UnitApi.unitResult(ID, "u9", "builtin", answer)
        assertEquals("u1", sent["up8"])
        assertNull(sent["up9"])
        assertTrue(sent.size <= HandoffApi.MAX_EXTRAS)
    }

    @Test
    fun `a long path is cut to 64 characters, and a path that shows nothing gives no answer`() {
        val sidc = platoon.symbol.sidc
        val name = "A".repeat(24)
        val long = Orbat.parse("r|$name|$sidc|\na|$name|$sidc|r\nb|$name|$sidc|a\nc|$name|$sidc|b\nd|$name|$sidc|c")
        assertEquals(64, UnitApi.answer(long, "d")?.path?.length)
        val hidden = Orbat.parse("r|R|$sidc|\nm|́R|$sidc|r")
        assertNotNull(hidden.unit("m"), "ORBAT takes it")
        assertNull(UnitApi.answer(hidden, "m"))
    }

    @Test
    fun `a reply without an answer has only v, id, asked and setup`() {
        assertEquals(
            mapOf("v" to "1", "id" to ID, "asked" to "mine", "setup" to "builtin"),
            UnitApi.unitResult(ID, "mine", "builtin", null),
        )
    }

    @Test
    fun `a reply with an answer names the unit, path, symbol and the units above`() {
        val answer = assertNotNull(UnitApi.answer(company, "k-j1-r2"))
        val sent = UnitApi.unitResult(ID, "k-j1-r2", "ab12cd34:17", answer)
        assertEquals(
            mapOf(
                "v" to "1",
                "id" to ID,
                "asked" to "k-j1-r2",
                "setup" to "ab12cd34:17",
                "unit" to "k-j1-r2",
                "path" to "2R/1J",
                "sidc" to answer.sidc,
                "up1" to "k-j1",
                "up2" to "k",
            ),
            sent,
        )
    }

    @Test
    fun `never emits a malformed value`() {
        val answer = assertNotNull(UnitApi.answer(company, "k-j1"))
        listOf<() -> Unit>(
            { UnitApi.unitResult("x", "k", "builtin", null) },
            { UnitApi.unitResult(ID, "a b", "builtin", null) },
            { UnitApi.unitResult(ID, "k", "ab12cd34", null) },
            { UnitApi.unitResult(ID, "k", "AB12CD34:1", null) },
            { UnitApi.unitResult(ID, "k", "ab12cd34:01", null) },
            { UnitApi.pickResult("x", PickState.CANCEL, null, null) },
            { UnitApi.pickResult(ID, PickState.PICKED, "builtin", null) },
            { UnitApi.pickResult(ID, PickState.PICKED, null, answer) },
            { UnitApi.pickResult(ID, PickState.PICKED, "nope", answer) },
            { UnitApi.changed("nope") },
            { UnitApi.Answer("a b", "1J", answer.sidc, emptyList()) },
            { UnitApi.Answer("k", "", answer.sidc, emptyList()) },
            { UnitApi.Answer("k", "1J", "123", emptyList()) },
            { UnitApi.Answer("k", "1J", answer.sidc, List(9) { "k" }) },
            { UnitApi.Answer("k", "1J", answer.sidc, listOf("a b")) },
        ).forEach { assertFailsWith<IllegalArgumentException> { it() } }
    }

    @Test
    fun `a pick's result says only its state unless a unit was picked`() {
        val answer = assertNotNull(UnitApi.answer(company, "k-j1"))
        assertEquals(mapOf("v" to "1", "id" to ID, "state" to "cancel"), UnitApi.pickResult(ID, PickState.CANCEL, "builtin", answer))
        assertEquals(mapOf("v" to "1", "id" to ID, "state" to "busy"), UnitApi.pickResult(ID, PickState.BUSY, null, null))
        assertEquals(
            mapOf(
                "v" to "1",
                "id" to ID,
                "state" to "picked",
                "unit" to "k-j1",
                "path" to "1J",
                "sidc" to answer.sidc,
                "setup" to "builtin",
            ),
            UnitApi.pickResult(ID, PickState.PICKED, "builtin", answer),
        )
    }

    @Test
    fun `says which setup changed`() {
        assertEquals(mapOf("v" to "1", "setup" to "ab12cd34:17"), UnitApi.changed("ab12cd34:17"))
        assertEquals("builtin", UnitApi.setupLabel(null, null))
        assertEquals("builtin", UnitApi.setupLabel("ab12cd34", null))
        assertEquals("builtin", UnitApi.setupLabel(null, 3))
        assertEquals("ab12cd34:17", UnitApi.setupLabel("ab12cd34", 17))
        assertEquals(mapOf("v" to "1", "setup" to "builtin"), UnitApi.changed(UnitApi.setupLabel(null, null)))
    }

    @Test
    fun `narrows an ORBAT to a unit and the units under it`() {
        val narrowed = assertNotNull(UnitApi.under(company, "k-j1"))
        assertEquals("k-j1", narrowed.root?.id)
        assertEquals(company.subordinates("k-j1").map { it.id }, narrowed.units.drop(1).map { it.id })
        assertNull(UnitApi.under(company, "nobody"))
    }

    @Test
    fun `knows a unit id`() {
        listOf("k", "k-j1", "A.b_c-9", "a".repeat(32), "mine").forEach { assertTrue(UnitApi.isUnit(it), it) }
        listOf("", "a b", "a/b", "a".repeat(33), "ä").forEach { assertFalse(UnitApi.isUnit(it), it) }
    }

    @Test
    fun `answers at most 50 questions in a second, and again in the next`() {
        val rate = UnitRate()
        assertTrue((0 until 50).all { rate.allow(1_000L + it * 10L) })
        assertFalse(rate.allow(1_999L), "the 51st")
        assertFalse(rate.allow(1_999L), "and the rest of the second")
        assertTrue(rate.allow(2_000L), "the next second")
        val few = UnitRate(2)
        assertTrue(few.allow(0))
        assertTrue(few.allow(999))
        assertFalse(few.allow(999))
        assertTrue(few.allow(5_000))
    }
}
