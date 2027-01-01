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
        assertEquals(setOf("v", "provider", "setting", "label", "opts", "nonce", "key", "pick", "note"), SettingsApi.OFFER_KEYS)
        assertEquals(setOf("v", "call", "key", "state", "value", "caption"), SettingsApi.PICK_RESULT_KEYS)
        assertEquals(setOf("v", "provider", "nonce"), SettingsApi.WITHDRAW_KEYS)
        assertEquals(2, SettingsApi.MIN_OPTIONS)
        assertEquals(4, SettingsApi.MAX_OPTIONS)
    }

    private val pickExtras = offerExtras - "opts" + mapOf("setting" to "chat", "label" to "Default chat", "pick" to "1")

    private val pickOffer = SettingOffer(PROVIDER, "chat", "Default chat", emptyList(), first = 0, key = KEY, pick = true)

    @Test
    fun `decodes a picked setting, with no options, with and without a note`() {
        assertEquals(Echoed(pickOffer, NONCE), SettingsApi.decodeOffer(pickExtras))
        assertEquals(Echoed(pickOffer.copy(note = "Ops chat"), NONCE), SettingsApi.decodeOffer(pickExtras + ("note" to "Ops chat")))
        assertEquals("ä".repeat(24), SettingsApi.decodeOffer(pickExtras + ("note" to "ä".repeat(24)))!!.message.note)
        val picked = SettingsApi.decodeOffer(pickExtras)!!.message
        assertTrue(picked.pick && picked.options.isEmpty())
        assertNull(picked.default, "no default of ODMain's: the plugin's own holds")
        assertFalse(picked.has("any"))
        assertFalse(offer.pick, "a setting without pick is as before")
        assertNull(offer.note)
        assertTrue(pickExtras.size + 1 <= HandoffApi.MAX_EXTRAS)
    }

    @Test
    fun `a picked setting with options, a pick that is not 1 and a note without pick drop the offer whole`() {
        val bad =
            listOf(
                pickExtras + ("opts" to "off:Off,*on:On"),
                pickExtras + ("opts" to ""),
                pickExtras + ("pick" to "0"),
                pickExtras + ("pick" to "true"),
                pickExtras + ("pick" to ""),
                pickExtras + ("pick" to "11"),
                offerExtras + ("pick" to "yes"),
                offerExtras + ("note" to "Ops chat"), // a note only with pick=1
                offerExtras + mapOf("pick" to "0", "note" to "Ops chat"),
                pickExtras + ("note" to ""),
                pickExtras + ("note" to "x".repeat(25)),
                pickExtras + ("note" to "a|b"),
                pickExtras + ("note" to "evil‮note"), // bidi override
                pickExtras + ("note" to "tab\there"),
                pickExtras + ("note" to "   "), // draws nothing
                pickExtras + ("note" to "x".repeat(65)),
                pickExtras - "label",
                pickExtras - "key",
                pickExtras - "setting",
            )
        bad.forEach { assertNull(SettingsApi.decodeOffer(it), it.toString()) }
        assertNull(SettingsApi.decodeOffer(offerExtras - "opts"), "without pick, opts are required as before")
        assertEquals(Echoed(offer, NONCE), SettingsApi.decodeOffer(offerExtras), "and a setting with options is as before")
    }

    @Test
    fun `a setting offer checks itself, a picked one has no options and an option setting no note`() {
        assertFailsWith<IllegalArgumentException> { pickOffer.copy(options = offer.options) }
        assertFailsWith<IllegalArgumentException> { pickOffer.copy(first = 1) }
        assertFailsWith<IllegalArgumentException> { pickOffer.copy(note = "") }
        assertFailsWith<IllegalArgumentException> { pickOffer.copy(note = "a|b") }
        assertFailsWith<IllegalArgumentException> { offer.copy(note = "Ops chat") }
        assertFailsWith<IllegalArgumentException> { offer.copy(pick = true) }
        assertEquals("Ops chat", pickOffer.copy(note = "Ops chat").note)
    }

    @Test
    fun `a picked setting's row says the caption, else the note for the value in use, else nothing`() {
        val noted = pickOffer.copy(note = "Ops chat")
        assertEquals("Recon", noted.holds("abc", "abc", "Recon"), "the caption a pick on this phone returned")
        assertEquals("Recon", noted.holds("abc", "xyz", "Recon"), "whatever is in use")
        assertEquals("Ops chat", noted.holds("abc", "abc", null), "the note, for the value in use")
        assertNull(noted.holds("abc", "xyz", null), "a value that is not the one in use: only Set")
        assertNull(noted.holds("abc", null, null))
        assertNull(pickOffer.holds("abc", "abc", null), "no note")
        assertNull(noted.holds(null, "abc", "Recon"), "no value, no words")
        assertNull(noted.holds(null, null, null))
    }

    @Test
    fun `asks a plugin to pick, every extra at most 64 characters`() {
        val call = "0a".repeat(16)
        val extras = SettingsApi.encodePick(pickOffer, call)
        assertEquals(mapOf("v" to "1", "provider" to PROVIDER, "key" to KEY, "setting" to "chat", "call" to call), extras)
        assertTrue(extras.size <= HandoffApi.MAX_EXTRAS && extras.values.all { it.length <= 64 })
        assertEquals("fi.opendefence.atak.main.api.SETTING_PICK", SettingsApi.PICK)
        assertEquals("fi.opendefence.atak.main.api.SETTING_PICK.result", SettingsApi.PICK_RESULT)
        assertFailsWith<IllegalArgumentException> { SettingsApi.encodePick(offer, call) }
        assertFailsWith<IllegalArgumentException> { SettingsApi.encodePick(pickOffer, "x") }
        assertFailsWith<IllegalArgumentException> { SettingsApi.encodePick(pickOffer, call.uppercase()) }
    }

    private val call = "0a".repeat(16)

    private val resultExtras =
        mapOf(
            "v" to "1",
            "call" to call,
            "key" to KEY,
            "state" to "picked",
            "value" to "abc-1",
            "caption" to "Ops chat",
        )

    @Test
    fun `decodes a pick result, picked with its value and caption, or cancelled`() {
        assertEquals(PickResult(call, KEY, SettingPickState.PICKED, "abc-1", "Ops chat"), SettingsApi.decodePickResult(resultExtras))
        assertEquals(PickResult(call, KEY, SettingPickState.CANCEL), SettingsApi.decodePickResult(resultExtras + ("state" to "cancel")))
        val bare = mapOf("v" to "1", "call" to call, "key" to KEY, "state" to "cancel")
        assertEquals(PickResult(call, KEY, SettingPickState.CANCEL), SettingsApi.decodePickResult(bare))
        val ignored = SettingsApi.decodePickResult(bare + ("value" to "NOT A VALUE"))
        assertEquals(PickResult(call, KEY, SettingPickState.CANCEL), ignored, "ignored")
        val edge = resultExtras + mapOf("value" to "v".repeat(16), "caption" to "ä".repeat(24))
        assertEquals(PickResult(call, KEY, SettingPickState.PICKED, "v".repeat(16), "ä".repeat(24)), SettingsApi.decodePickResult(edge))
        assertEquals(setOf("v", "call", "key", "state", "value", "caption"), SettingsApi.PICK_RESULT_KEYS)
    }

    @Test
    fun `passes on a missing or wrong key for the registry to refuse as forged`() {
        val keyless = SettingsApi.decodePickResult(resultExtras - "key")
        assertEquals(PickResult(call, null, SettingPickState.PICKED, "abc-1", "Ops chat"), keyless)
        assertEquals("x", SettingsApi.decodePickResult(resultExtras + ("key" to "x"))!!.key)
        assertNull(SettingsApi.decodePickResult(resultExtras + ("key" to "a".repeat(65))), "too long to be any value")
        assertNull(SettingsApi.decodePickResult(resultExtras + ("key" to "x‮")))
    }

    @Test
    fun `a pick caption is a text, so marks alone, private-use glyphs and invisible fillers are dropped`() {
        listOf(
            "\u0301".repeat(24),
            "\uE000".repeat(24),
            "\u3164".repeat(24),
        ).forEach {
            assertNull(SettingsApi.decodePickResult(resultExtras + ("caption" to it)), it)
            assertFailsWith<IllegalArgumentException> { PickResult(call, KEY, SettingPickState.PICKED, "abc", it) }
        }
    }

    @Test
    fun `a pick result with a listed extra missing or malformed is dropped whole`() {
        val bad =
            listOf(
                resultExtras - "v",
                resultExtras + ("v" to "0"),
                resultExtras + ("v" to "01"),
                resultExtras - "call",
                resultExtras + ("call" to call.uppercase()),
                resultExtras + ("call" to call.drop(1)),
                resultExtras - "state",
                resultExtras + ("state" to "Picked"),
                resultExtras + ("state" to "done"),
                resultExtras + ("state" to ""),
                resultExtras - "value",
                resultExtras + ("value" to ""),
                resultExtras + ("value" to "Abc"),
                resultExtras + ("value" to "a b"),
                resultExtras + ("value" to "v".repeat(17)),
                resultExtras - "caption",
                resultExtras + ("caption" to ""),
                resultExtras + ("caption" to "x".repeat(25)),
                resultExtras + ("caption" to "a|b"),
                resultExtras + ("caption" to "evil‮caption"), // bidi override
                resultExtras + ("caption" to "tab\there"),
                resultExtras + ("caption" to "x".repeat(65)),
            )
        bad.forEach { assertNull(SettingsApi.decodePickResult(it), it.toString()) }
        val unlisted = mapOf("image" to "x".repeat(64), "evil" to "x‮".repeat(40)) + (1..16).associate { "x$it" to "y" }
        val kept = SettingsApi.decodePickResult(resultExtras + unlisted)
        assertEquals(PickResult(call, KEY, SettingPickState.PICKED, "abc-1", "Ops chat"), kept)
        assertFailsWith<IllegalArgumentException> { PickResult(call, KEY, SettingPickState.PICKED) }
        assertFailsWith<IllegalArgumentException> { PickResult(call, KEY, SettingPickState.PICKED, "abc") }
        assertFailsWith<IllegalArgumentException> { PickResult(call, KEY, SettingPickState.CANCEL, "abc", "Abc") }
        assertFailsWith<IllegalArgumentException> { PickResult("x", KEY, SettingPickState.CANCEL) }
    }
}
