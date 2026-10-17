package fi.opendefence.atak.main.core.orbat

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.SymbolSet
import fi.opendefence.atak.main.core.symbol.UnitType
import fi.opendefence.atak.main.core.symbol.parseSidc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TemplateTest {
    @Test
    fun `each template is the built-in company's unit with everything under it`() {
        assertEquals(
            mapOf(
                Template.RIFLE_COMPANY to ("1K" to 46),
                Template.RIFLE_PLATOON to ("1J" to 6),
                Template.MORTAR_PLATOON to ("KRHJ" to 6),
                Template.COMMAND_PLATOON to ("KNTOJ" to 7),
                Template.SUPPORT_PLATOON to ("HUOLJ" to 8),
            ),
            Template.entries.associateWith { it.orbat.root!!.designation to it.orbat.units.size },
        )
        assertEquals(Orbat.FINNISH_RIFLE_COMPANY.units, Template.RIFLE_COMPANY.orbat.units)
        assertEquals(
            listOf("JOR", "1R", "2R", "3R", "TJR"),
            Template.RIFLE_PLATOON.orbat
                .subordinates("k-j1")
                .map { it.designation },
        )
    }

    @Test
    fun `every template is valid config ODMain can draw`() {
        Template.entries.forEach { template ->
            val orbat = template.orbat
            val ids = orbat.units.map { it.id }
            assertEquals(ids.size, ids.toSet().size, "$template: unique ids")
            assertEquals(0, Orbat.parse(orbat.format()).skipped, "$template: parents first, all valid")
            assertEquals(orbat.units, Orbat.parse(orbat.format()).units, template.name)
            assertNull(orbat.units.first().parent, "$template: at the top")
            orbat.units.forEach { unit ->
                assertTrue(ConfigText.isId(unit.id) && unit.id.length <= 32, unit.id)
                assertEquals(unit.symbol, parseSidc(unit.symbol.sidc), unit.id)
                assertTrue(unit.symbol.identity == Identity.FRIEND && unit.symbol.set == SymbolSet.LAND_UNIT, unit.id)
                assertTrue(UnitType.entries.any { it.entity == unit.symbol.entity }, "${unit.id}: a type ODMain offers")
                assertTrue(ConfigText.isLabel(unit.designation) && ConfigText.isLabel(orbat.label(unit)), unit.id)
            }
        }
    }

    @Test
    fun `a type at a size starts from its template, else alone`() {
        assertSame(Template.RIFLE_COMPANY.orbat, Template.start(UnitType.INFANTRY, Echelon.COMPANY))
        assertSame(Template.RIFLE_PLATOON.orbat, Template.start(UnitType.INFANTRY, Echelon.PLATOON), "not the command platoon")
        assertSame(Template.MORTAR_PLATOON.orbat, Template.start(UnitType.MORTAR, Echelon.PLATOON))
        assertSame(Template.SUPPORT_PLATOON.orbat, Template.start(UnitType.SUSTAINMENT, Echelon.PLATOON))
        val alone =
            mapOf(
                Echelon.BRIGADE to "1",
                Echelon.REGIMENT to "1",
                Echelon.BATTALION to "1P",
                Echelon.COMPANY to "1K",
                Echelon.PLATOON to "1J",
                Echelon.SECTION to "1R",
                Echelon.SQUAD to "1P",
                Echelon.TEAM to "1",
            )
        alone.forEach { (echelon, name) ->
            val orbat = Template.start(UnitType.ENGINEER, echelon)
            val unit = orbat.units.single()
            assertEquals(name to UnitType.ENGINEER.symbol(echelon), unit.designation to unit.symbol, "$echelon")
            assertEquals(orbat.units, Orbat.parse(orbat.format()).units)
        }
    }

    @Test
    fun `the last start from More is remembered, unless a preset gives it`() {
        val text = Template.startText(UnitType.ENGINEER, Echelon.COMPANY)
        assertEquals("ENGINEER|COMPANY", text)
        assertEquals(UnitType.ENGINEER to Echelon.COMPANY, Template.lastStart(text))
        assertEquals(UnitType.MORTAR to Echelon.PLATOON, Template.lastStart("MORTAR|PLATOON"), "a template, not a preset")
        assertEquals(listOf(Template.RIFLE_COMPANY, Template.RIFLE_PLATOON), Template.PRESETS)
        listOf(
            null,
            "",
            "ENGINEER",
            "ENGINEER|COMPANY|X",
            "engineer|COMPANY",
            "ENGINEER|NONE",
            "NOPE|COMPANY",
            "INFANTRY|COMPANY",
            "INFANTRY|PLATOON",
        ).forEach { assertNull(Template.lastStart(it), "$it") }
    }
}
