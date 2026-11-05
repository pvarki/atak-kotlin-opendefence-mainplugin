package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AlertPrefsTest {
    @Test
    fun `defaults are on for everything, close enemy and requests buzzing`() {
        val prefs = AlertPrefs()
        assertEquals(
            listOf(Delivery.BUZZ, Delivery.BUZZ, Delivery.BANNER, Delivery.BANNER, Delivery.BANNER),
            Category.entries.map { prefs[it] },
        )
        assertEquals(Delivery.BANNER, prefs.feed("PLAN FRAGO3"), "a feed seen for the first time")
        assertFalse(prefs.closeOff)
    }

    @Test
    fun `settings go to local keys and come back the same`() {
        val prefs = AlertPrefs()
        prefs[Category.CLOSE] = Delivery.LIST
        prefs[Category.MY_MARKS] = Delivery.BUZZ
        prefs[Category.DIRECT] = Delivery.LIST
        prefs.setFeed("PLAN FRAGO3", Delivery.LIST)
        prefs.setFeed("RECON", Delivery.BUZZ)
        prefs.setFeed("A|B", Delivery.LIST)
        assertTrue(prefs.closeOff)
        val values = prefs.format()
        assertEquals(AlertPrefs.KEYS.toSet(), values.keys)
        assertEquals("list", values["odmain_local_alert_close"])
        assertEquals("list", values["odmain_local_alert_direct"])
        assertEquals("PLAN FRAGO3|list\nRECON|buzz", values["odmain_local_alert_feeds"])
        val back = AlertPrefs.parse(values)
        assertEquals(0, back.skipped)
        assertEquals(values, back.value.format())
    }

    @Test
    fun `a value that is not exactly what format writes falls back to its default and is counted`() {
        val values =
            mapOf(
                "odmain_local_alert_close" to "LIST",
                "odmain_local_alert_near" to " list",
                "odmain_local_alert_requests" to null,
                "odmain_local_alert_feeds" to "RECON|list\nRECON|buzz\nOB\u200BS|list\nPLAN|loud\nnobar\n\nOBS|banner",
            )
        val parsed = AlertPrefs.parse(values)
        assertEquals(6, parsed.skipped)
        assertEquals(Delivery.BUZZ, parsed.value[Category.CLOSE])
        assertEquals(Delivery.LIST, parsed.value.feed("RECON"), "the first line for a feed")
        assertEquals("RECON|list\nOBS|banner", parsed.value.format()["odmain_local_alert_feeds"])
        assertEquals(1, AlertPrefs.parse(mapOf("odmain_local_alert_feeds" to "x".repeat(5000))).skipped)
        val many = (1..21).joinToString("\n") { "F$it|list" }
        assertEquals(1, AlertPrefs.parse(mapOf("odmain_local_alert_feeds" to many)).skipped, "over the cap")
    }

    @Test
    fun `at most 20 feeds are kept, the one set longest ago dropped first`() {
        val prefs = AlertPrefs()
        (1..21).forEach { prefs.setFeed("F$it", Delivery.LIST) }
        assertEquals(Delivery.BANNER, prefs.feed("F1"))
        assertEquals(Delivery.LIST, prefs.feed("F21"))
        prefs.setFeed("F2", Delivery.BUZZ)
        prefs.setFeed("F22", Delivery.LIST)
        assertEquals(Delivery.BUZZ, prefs.feed("F2"), "set again: newest now")
        assertEquals(Delivery.BANNER, prefs.feed("F3"))
    }

    @Test
    fun `only turning close enemy down to the list asks first, and feed rows are capped`() {
        assertTrue(AlertPrefs.confirms(Category.CLOSE, Delivery.LIST))
        assertFalse(AlertPrefs.confirms(Category.CLOSE, Delivery.BANNER))
        assertFalse(AlertPrefs.confirms(Category.NEAR, Delivery.LIST))
        assertEquals(
            listOf("OBS", "RECON", "PLAN"),
            AlertPrefs.feedRows(listOf("OBS"), listOf("RECON", "OBS", "A|B"), listOf("PLAN", "RECON")),
        )
        assertEquals(20, AlertPrefs.feedRows((1..30).map { "F$it" }, emptyList(), emptyList()).size)
        val mixed = "${Char(0x041E)}${Char(0x0412)}S"
        assertEquals(
            listOf("OBS", "PLAN"),
            AlertPrefs.feedRows(listOf("OBS"), listOf("obs", "PLAN", mixed), listOf("Plan ", "OBS ", mixed)),
            "lookalikes and mixed scripts are left out",
        )
    }

    @Test
    fun `the sheet offers Requests only while a source can post`() {
        assertEquals(Category.entries, Category.offered())
        assertEquals(Category.entries - Category.REQUESTS, Category.offered(emptyMap()))
        assertEquals(Category.entries, Category.offered(TEST_SOURCES))
    }
}
