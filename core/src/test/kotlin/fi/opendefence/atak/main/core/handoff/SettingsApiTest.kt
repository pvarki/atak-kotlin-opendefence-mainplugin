package fi.opendefence.atak.main.core.handoff

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val KEY = "6b".repeat(16)
private val NONCE = "5a".repeat(16)
private const val PROVIDER = "fi.example.atak.drones"

class SettingsApiTest {
    private val offerExtras =
        mapOf(
            "v" to "1",
            "provider" to PROVIDER,
            "setting" to "quotas",
            "label" to "Drone quotas",
            "opts" to "off:Off,*on:On",
            "nonce" to NONCE,
            "key" to KEY,
        )

    private val offer =
        SettingOffer(PROVIDER, "quotas", "Drone quotas", listOf(FiresOption("off", "Off"), FiresOption("on", "On")), first = 1, key = KEY)

    @Test
    fun `the actions are fixed`() {
        assertEquals("fi.opendefence.atak.main.api.SETTING_OFFER", SettingsApi.OFFER)
        assertEquals("fi.opendefence.atak.main.api.SETTING_WITHDRAW", SettingsApi.WITHDRAW)
        assertEquals("fi.opendefence.atak.main.api.SETTING", SettingsApi.SETTING)
    }

    @Test
    fun `decodes a full offer, its default the one starred, else the first`() {
        assertEquals(Echoed(offer, NONCE), SettingsApi.decodeOffer(offerExtras))
        assertEquals("on", offer.default)
        assertTrue(offer.has("off") && offer.has("on") && !offer.has("auto"))
        val plain = SettingsApi.decodeOffer(offerExtras + ("opts" to "off:Off,on:On"))!!.message
        assertEquals(0, plain.first)
        assertEquals("off", plain.default)
        val four = SettingsApi.decodeOffer(offerExtras + ("opts" to "a:A,b:B,c:C,*d:D"))!!.message
        assertEquals(listOf("a", "b", "c", "d"), four.options.map { it.value })
        assertEquals(3, four.first)
    }

    @Test
    fun `passes on a missing or wrong nonce for the registry to refuse as forged`() {
        assertEquals(Echoed(offer, null), SettingsApi.decodeOffer(offerExtras - "nonce"))
        assertEquals(Echoed(offer, "x"), SettingsApi.decodeOffer(offerExtras + ("nonce" to "x")))
        assertNull(SettingsApi.decodeOffer(offerExtras + ("nonce" to "a".repeat(65))), "too long to be any value")
        assertEquals(null, SettingsApi.decodeWithdraw(mapOf("v" to "1", "provider" to PROVIDER))?.nonce)
    }

    @Test
    fun `each listed extra missing or malformed drops the offer whole`() {
        val bad =
            listOf(
                offerExtras - "v",
                offerExtras + ("v" to "0"),
                offerExtras + ("v" to "01"),
                offerExtras - "provider",
                offerExtras + ("provider" to "drones"),
                offerExtras + ("provider" to "Fi.example.atak.drones"),
                offerExtras - "setting",
                offerExtras + ("setting" to "Quotas"),
                offerExtras + ("setting" to "1quotas"),
                offerExtras + ("setting" to "q".repeat(17)),
                offerExtras + ("setting" to ""),
                offerExtras - "label",
                offerExtras + ("label" to ""),
                offerExtras + ("label" to "x".repeat(25)),
                offerExtras + ("label" to "a|b"),
                offerExtras + ("label" to "evil‮label"),
                offerExtras - "opts",
                offerExtras + ("opts" to ""),
                offerExtras + ("opts" to "off:Off"),
                offerExtras + ("opts" to "a:A,b:B,c:C,d:D,e:E"),
                offerExtras + ("opts" to "off:Off,off:Again"),
                offerExtras + ("opts" to "*off:Off,*on:On"),
                offerExtras + ("opts" to "off:Off,on"),
                offerExtras + ("opts" to "Off:Off,on:On"),
                offerExtras + ("opts" to "off:Off,on:O,n"),
                offerExtras + ("opts" to "off:Off,on:" + "x".repeat(17)),
                offerExtras - "key",
                offerExtras + ("key" to KEY.uppercase()),
                offerExtras + ("key" to KEY.drop(1)),
            )
        bad.forEach { assertNull(SettingsApi.decodeOffer(it), it.toString()) }
    }

    @Test
    fun `takes the edges and ignores extras it does not list`() {
        val edge = offerExtras + mapOf("setting" to "q" + "-".repeat(15), "label" to "ä".repeat(24))
        assertEquals("ä".repeat(24), SettingsApi.decodeOffer(edge)!!.message.label)
        val unlisted = mapOf("image" to "x".repeat(64), "evil" to "x‮".repeat(40)) + (1..16).associate { "x$it" to "y" }
        assertEquals(Echoed(offer, NONCE), SettingsApi.decodeOffer(offerExtras + unlisted))
        assertFailsWith<IllegalArgumentException> { offer.copy(options = offer.options.take(1), first = 0) }
        assertFailsWith<IllegalArgumentException> { offer.copy(first = 2) }
        assertFailsWith<IllegalArgumentException> { offer.copy(version = 1000) }
        assertFailsWith<IllegalArgumentException> { offer.copy(setting = "Q") }
    }

    @Test
    fun `decodes a withdrawal`() {
        val extras = mapOf("v" to "1", "provider" to PROVIDER, "nonce" to NONCE)
        assertEquals(Echoed(PROVIDER, NONCE), SettingsApi.decodeWithdraw(extras))
        assertEquals(Echoed(PROVIDER, NONCE), SettingsApi.decodeWithdraw(extras + ("setting" to "quotas")), "unlisted extras ignored")
        listOf(extras - "v", extras - "provider", extras + ("provider" to "x"), extras + ("v" to "1000"), extras + ("v" to "2"))
            .forEach { assertNull(SettingsApi.decodeWithdraw(it), it.toString()) }
    }

    @Test
    fun `tells a plugin the value in use, or none, every extra at most 64 characters`() {
        val base = SettingValue(PROVIDER, KEY, "quotas", "ab12cd34:14", "on")
        val full = SettingsApi.encode(base)
        assertEquals(
            mapOf("v" to "1", "provider" to PROVIDER, "key" to KEY, "setting" to "quotas", "setup" to "ab12cd34:14", "value" to "on"),
            full,
        )
        val none = SettingsApi.encode(base.copy(value = null))
        assertFalse("value" in none)
        assertEquals(5, none.size)
        assertEquals("builtin", SettingsApi.encode(base.copy(setup = "builtin"))["setup"])
        val longest = base.copy(provider = "fi." + "a".repeat(40) + ".b", setting = "q".repeat(16), value = "v".repeat(16))
        assertTrue(SettingsApi.encode(longest).values.all { it.length <= 64 })
        listOf(
            base.copy(provider = "x"),
            base.copy(key = "x"),
            base.copy(setting = "Quotas"),
            base.copy(setup = "x"),
            base.copy(value = "On"),
            base.copy(value = ""),
            base.copy(value = "v".repeat(17)),
        ).forEach { assertFailsWith<IllegalArgumentException> { SettingsApi.encode(it) } }
    }

    @Test
    fun `the key sets are the contract's`() {
        assertEquals(setOf("v", "provider", "setting", "label", "opts", "nonce", "key"), SettingsApi.OFFER_KEYS)
        assertEquals(setOf("v", "provider", "nonce"), SettingsApi.WITHDRAW_KEYS)
        assertEquals(2, SettingsApi.MIN_OPTIONS)
        assertEquals(4, SettingsApi.MAX_OPTIONS)
    }
}
