package fi.opendefence.atak.main.core.handoff

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val KEY = "6b".repeat(16)
private val OTHER = "7c".repeat(16)
private val NONCE = "5a".repeat(16)
private const val DRONES = "fi.example.atak.drones"
private const val GUNS = "fi.example.atak.guns"

class SettingsRegistryTest {
    private var now = 1_000L
    private val registry = SettingsRegistry(NONCE) { now }

    private val onOff = listOf(FiresOption("off", "Off"), FiresOption("on", "On"))

    private fun offer(
        provider: String = DRONES,
        setting: String = "quotas",
        key: String = KEY,
    ) = SettingOffer(provider, setting, "Drone quotas", onOff, first = 1, key = key)

    private fun offered(vararg offers: SettingOffer) = offers.forEach { assertEquals(Verdict.TAKEN, registry.offer(it, NONCE)) }

    @Test
    fun `an offer without this start's nonce is forged, before any limit`() {
        assertEquals(Verdict.FORGED, registry.offer(offer(), null))
        assertEquals(Verdict.FORGED, registry.offer(offer(), OTHER))
        (1..SettingsRegistry.MAX_OFFERS_PER_MINUTE + 5).forEach {
            assertEquals(Verdict.FORGED, registry.offer(offer(setting = "s$it"), OTHER))
        }
        assertEquals(emptyList(), registry.offers, "a forged offer takes no room")
        offered(offer())
        assertEquals(Verdict.TAKEN, registry.offer(offer(), NONCE), "and no rate: the real plugin is still heard")
        assertFailsWith<IllegalArgumentException> { SettingsRegistry("x") { now } }
    }

    @Test
    fun `a repeat is free, a new key replaces in place and asks for a SETTING`() {
        val second = offer(setting = "ranges")
        assertTrue(registry.isNew(offer()), "the first time")
        offered(offer(), second)
        assertFalse(registry.isNew(offer()), "a repeat needs none")
        assertEquals(Verdict.TAKEN, registry.offer(offer(), NONCE))
        assertEquals(listOf(offer(), second), registry.offers)
        val restarted = offer(key = OTHER)
        assertTrue(registry.isNew(restarted), "a new key")
        assertEquals(Verdict.TAKEN, registry.offer(restarted, NONCE))
        assertEquals(listOf(restarted, second), registry.offers, "in place, keeping the order")
        assertFalse(registry.isNew(restarted))
        assertTrue(registry.isNew(offer(provider = GUNS)), "another plugin's setting of the same name")
    }

    @Test
    fun `at most 10 offers a minute from one plugin, a repeat free, the first over reported once`() {
        val flood = (1..SettingsRegistry.MAX_OFFERS_PER_MINUTE).map { offer(key = "%032x".format(it)) }
        flood.forEach { assertEquals(Verdict.TAKEN, registry.offer(it, NONCE)) }
        assertEquals(Verdict.RATE, registry.offer(offer(), NONCE))
        assertEquals(Verdict.DROPPED, registry.offer(offer(), NONCE))
        assertEquals(Verdict.TAKEN, registry.offer(flood.last(), NONCE), "a repeat of the held offer is free")
        assertEquals(Verdict.TAKEN, registry.offer(offer(provider = GUNS), NONCE), "another plugin has its own rate")
        now += 60_000
        assertEquals(Verdict.TAKEN, registry.offer(offer(), NONCE))
    }

    @Test
    fun `a version ODMain does not speak is reported once, then dropped`() {
        val future = offer().copy(version = 2)
        assertEquals(Verdict.VERSION, registry.offer(future, NONCE))
        assertEquals(Verdict.DROPPED, registry.offer(future, NONCE))
        assertEquals(Verdict.VERSION, registry.offer(future.copy(version = 3), NONCE), "once per version")
        assertEquals(emptyList(), registry.offers)
    }

    @Test
    fun `the versions it speaks are the ones it is given, as the other registries take them`() {
        val wider = SettingsRegistry(NONCE, 1..2) { now }
        assertEquals(Verdict.TAKEN, wider.offer(offer().copy(version = 2), NONCE))
        assertEquals(Verdict.VERSION, wider.offer(offer(setting = "ranges").copy(version = 3), NONCE))
        assertEquals(Verdict.TAKEN, SettingsRegistry(NONCE) { now }.offer(offer().copy(version = HandoffApi.VERSION), NONCE))
    }

    @Test
    fun `holds 4 settings a plugin and 8 in all`() {
        (1..4).forEach { offered(offer(setting = "s$it")) }
        assertEquals(Verdict.FULL, registry.offer(offer(setting = "s5"), NONCE))
        assertEquals(Verdict.TAKEN, registry.offer(offer(setting = "s1", key = OTHER), NONCE), "one held may still update")
        (1..4).forEach { offered(offer(GUNS, "s$it")) }
        assertEquals(8, registry.offers.size)
        assertEquals(Verdict.FULL, registry.offer(offer("fi.example.atak.air", "s1"), NONCE), "8 in all")
        assertEquals(Verdict.TAKEN, registry.offer(offer(GUNS, "s2", OTHER), NONCE), "one held may still update")
        registry.withdraw(DRONES, NONCE)
        assertEquals(Verdict.TAKEN, registry.offer(offer("fi.example.atak.air", "s1"), NONCE), "room again")
    }

    @Test
    fun `an offer that changes a held setting's label, options or default is refused until it withdraws`() {
        offered(offer())
        assertEquals(Verdict.CLAIMED, registry.offer(offer().copy(label = "Quotas"), NONCE))
        assertEquals(
            Verdict.CLAIMED,
            registry.offer(offer().copy(options = listOf(FiresOption("off", "Off"), FiresOption("on", "Yes"))), NONCE),
        )
        assertEquals(Verdict.CLAIMED, registry.offer(offer().copy(first = 0), NONCE))
        assertEquals(Verdict.CLAIMED, registry.offer(offer().copy(options = onOff + FiresOption("auto", "Auto")), NONCE))
        assertEquals(listOf(offer()), registry.offers)
        registry.withdraw(DRONES, NONCE)
        assertEquals(Verdict.TAKEN, registry.offer(offer().copy(label = "Quotas"), NONCE))
    }

    @Test
    fun `a withdrawal without the nonce is forged and removes nothing, else it drops every setting of the plugin`() {
        offered(offer(), offer(setting = "ranges"), offer(GUNS))
        assertEquals(Verdict.FORGED, registry.withdraw(DRONES, null))
        assertEquals(Verdict.FORGED, registry.withdraw(DRONES, OTHER))
        assertEquals(3, registry.offers.size)
        assertEquals(Verdict.TAKEN, registry.withdraw(DRONES, NONCE))
        assertEquals(listOf(offer(GUNS)), registry.offers)
        assertEquals(Verdict.TAKEN, registry.withdraw(DRONES, NONCE), "withdrawing what is not held is free")
        assertTrue(registry.isNew(offer()), "an offer after a withdrawal asks for a SETTING again")
    }

    @Test
    fun `keeps the order the settings were first offered`() {
        offered(offer(GUNS, "b"), offer(DRONES, "a"), offer(GUNS, "a"))
        assertEquals(listOf(GUNS to "b", DRONES to "a", GUNS to "a"), registry.offers.map { it.provider to it.setting })
        registry.withdraw(DRONES, NONCE)
        offered(offer(DRONES, "a"))
        assertEquals(listOf(GUNS to "b", GUNS to "a", DRONES to "a"), registry.offers.map { it.provider to it.setting }, "back last")
    }

    private val pick = SettingOffer(DRONES, "chat", "Default chat", emptyList(), first = 0, key = KEY, pick = true)

    private val call = "0a".repeat(16)
    private val other = "0b".repeat(16)

    private fun picked(
        call: String = this.call,
        key: String? = KEY,
        value: String = "abc-1",
        caption: String = "Ops chat",
    ) = PickResult(call, key, SettingPickState.PICKED, value, caption)

    @Test
    fun `a picked setting is held as another is, its note changes without a withdraw`() {
        offered(pick.copy(note = "Ops chat"))
        assertEquals(Verdict.TAKEN, registry.offer(pick.copy(note = "Ops chat"), NONCE), "a repeat is free")
        assertEquals(Verdict.TAKEN, registry.offer(pick.copy(note = "Recon chat"), NONCE), "a new note updates in place")
        assertEquals(Verdict.TAKEN, registry.offer(pick, NONCE), "and may go")
        assertEquals(listOf(pick), registry.offers)
        assertEquals(Verdict.CLAIMED, registry.offer(pick.copy(label = "Chat"), NONCE), "the label holds until a withdraw")
        assertEquals(Verdict.CLAIMED, registry.offer(offer(setting = "chat").copy(label = pick.label), NONCE), "and it stays picked")
        assertEquals(listOf(pick), registry.offers)
        registry.withdraw(DRONES, NONCE)
        assertEquals(Verdict.TAKEN, registry.offer(pick.copy(label = "Chat"), NONCE))
    }

    @Test
    fun `a changed note counts toward the 10 offers a minute, a repeat is free`() {
        val flood = (1..SettingsRegistry.MAX_OFFERS_PER_MINUTE).map { pick.copy(note = "Chat $it") }
        flood.forEach { assertEquals(Verdict.TAKEN, registry.offer(it, NONCE)) }
        assertEquals(Verdict.TAKEN, registry.offer(flood.last(), NONCE), "a repeat of the held offer is free")
        assertEquals(Verdict.RATE, registry.offer(pick.copy(note = "Chat over"), NONCE))
        assertEquals(Verdict.DROPPED, registry.offer(pick.copy(note = "Chat again"), NONCE), "reported once")
        assertEquals(listOf(flood.last()), registry.offers)
        now += 60_000
        assertEquals(Verdict.TAKEN, registry.offer(pick.copy(note = "Chat over"), NONCE))
    }

    @Test
    fun `a pick starts only for a live picked setting, with a fresh token`() {
        assertNull(registry.beginPick(DRONES, "chat", call), "not offered")
        offered(offer(), pick)
        assertNull(registry.beginPick(DRONES, "quotas", call), "a setting with options has no picker")
        assertNull(registry.beginPick(GUNS, "chat", call), "another plugin's")
        assertNull(registry.beginPick(DRONES, "chat", "x"), "no token")
        assertNull(registry.beginPick(DRONES, "chat", call.uppercase()))
        assertEquals(pick, registry.beginPick(DRONES, "chat", call))
        assertEquals(pick, registry.beginPick(DRONES, "chat", call), "the same tap again")
        assertEquals(pick, registry.beginPick(DRONES, "chat", other), "a new tap replaces the call")
        assertEquals(Verdict.ABSENT, registry.pickResult(picked(call)).verdict, "the old call is gone")
        assertEquals(Verdict.TAKEN, registry.pickResult(picked(other)).verdict)
    }

    @Test
    fun `one setting's live call cannot be another setting's`() {
        val second = pick.copy(setting = "room")
        offered(pick, second)
        assertEquals(pick, registry.beginPick(DRONES, "chat", call))
        assertNull(registry.beginPick(DRONES, "room", call), "a token names one call")
        assertEquals(second, registry.beginPick(DRONES, "room", other))
        val outcome = registry.pickResult(picked(other, value = "room-1"))
        assertEquals(second, outcome.offer)
        assertEquals(Verdict.TAKEN, registry.pickResult(picked(call)).verdict, "each setting's call lives on")
    }

    @Test
    fun `a picked result with the live call and the key is taken once, and remembers the caption`() {
        offered(pick)
        registry.beginPick(DRONES, "chat", call)
        val outcome = registry.pickResult(picked())
        assertEquals(Verdict.TAKEN, outcome.verdict)
        assertEquals(pick, outcome.offer)
        assertEquals("abc-1", outcome.value)
        assertEquals("Ops chat", registry.caption(DRONES, "chat", "abc-1"))
        assertNull(registry.caption(DRONES, "chat", "other"))
        assertNull(registry.caption(GUNS, "chat", "abc-1"))
        assertNull(registry.caption(DRONES, "room", "abc-1"))
        assertEquals(Verdict.ABSENT, registry.pickResult(picked()).verdict, "the call ended")
    }

    @Test
    fun `a cancel ends the call and remembers nothing`() {
        offered(pick)
        registry.beginPick(DRONES, "chat", call)
        val outcome = registry.pickResult(PickResult(call, KEY, SettingPickState.CANCEL))
        assertEquals(Verdict.TAKEN, outcome.verdict)
        assertEquals(pick, outcome.offer)
        assertNull(outcome.value)
        assertNull(registry.caption(DRONES, "chat", "abc-1"))
        assertEquals(Verdict.ABSENT, registry.pickResult(picked()).verdict, "the call ended")
    }

    @Test
    fun `a result with a wrong or missing key is forged and ends no call`() {
        offered(pick)
        registry.beginPick(DRONES, "chat", call)
        assertEquals(Verdict.FORGED, registry.pickResult(picked(key = OTHER)).verdict)
        assertEquals(Verdict.FORGED, registry.pickResult(picked(key = null)).verdict)
        assertEquals(Verdict.FORGED, registry.pickResult(PickResult(call, OTHER, SettingPickState.CANCEL)).verdict, "no app can cancel it")
        assertNull(registry.caption(DRONES, "chat", "abc-1"), "and a forged result sets nothing")
        assertEquals(Verdict.TAKEN, registry.pickResult(picked()).verdict, "the real answer still counts")
    }

    @Test
    fun `a result for no live call, or one never issued, is stray`() {
        offered(pick)
        assertEquals(Verdict.ABSENT, registry.pickResult(picked()).verdict, "no pick started")
        registry.beginPick(DRONES, "chat", call)
        assertEquals(Verdict.ABSENT, registry.pickResult(picked(other)).verdict, "another call")
        assertEquals(Verdict.ABSENT, registry.pickResult(picked(other, key = OTHER)).verdict, "stray, not forged")
        assertEquals(Verdict.TAKEN, registry.pickResult(picked()).verdict)
    }

    @Test
    fun `a result counts for 10 minutes after the tap`() {
        offered(pick)
        registry.beginPick(DRONES, "chat", call)
        now += SettingsRegistry.PICK_WINDOW_MS
        assertEquals(Verdict.TAKEN, registry.pickResult(picked()).verdict, "at 10 minutes")
        registry.beginPick(DRONES, "chat", call)
        now += SettingsRegistry.PICK_WINDOW_MS + 1
        assertEquals(Verdict.ABSENT, registry.pickResult(picked(value = "late-1", caption = "Late chat")).verdict, "after them")
        assertNull(registry.caption(DRONES, "chat", "late-1"), "and no caption is kept")
        assertEquals(Verdict.ABSENT, registry.pickResult(picked()).verdict, "and the call is gone")
        assertEquals(10 * 60_000L, SettingsRegistry.PICK_WINDOW_MS)
    }

    @Test
    fun `a withdrawal ends the plugin's pick calls and forgets its captions, other plugins' stay`() {
        val guns = pick.copy(provider = GUNS)
        offered(pick, guns)
        registry.beginPick(DRONES, "chat", call)
        registry.pickResult(picked(call))
        registry.beginPick(GUNS, "chat", other)
        registry.pickResult(picked(other, value = "gun-1", caption = "Guns"))
        registry.beginPick(DRONES, "chat", call) // live when the plugin withdraws
        assertEquals("Ops chat", registry.caption(DRONES, "chat", "abc-1"))
        assertEquals("Guns", registry.caption(GUNS, "chat", "gun-1"))
        registry.withdraw(DRONES, NONCE)
        assertNull(registry.caption(DRONES, "chat", "abc-1"))
        assertEquals("Guns", registry.caption(GUNS, "chat", "gun-1"))
        offered(pick)
        assertEquals(Verdict.ABSENT, registry.pickResult(picked()).verdict, "a call from before the withdrawal")
    }

    @Test
    fun `a result for a setting that went is stray`() {
        offered(pick)
        registry.beginPick(DRONES, "chat", call)
        registry.withdraw(DRONES, NONCE)
        assertEquals(Verdict.ABSENT, registry.pickResult(picked()).verdict)
        assertNull(registry.caption(DRONES, "chat", "abc-1"))
    }

    @Test
    fun `a plugin that restarted answers with its new key only`() {
        offered(pick)
        registry.beginPick(DRONES, "chat", call)
        offered(pick.copy(key = OTHER))
        assertEquals(Verdict.FORGED, registry.pickResult(picked(key = KEY)).verdict, "the key of the run before")
        assertEquals(Verdict.TAKEN, registry.pickResult(picked(key = OTHER)).verdict)
    }

    @Test
    fun `keeps at most 16 captions, the oldest forgotten, a repeat of a value the newest`() {
        offered(pick)
        (1..SettingsRegistry.MAX_CAPTIONS + 1).forEach {
            registry.beginPick(DRONES, "chat", call)
            assertEquals(Verdict.TAKEN, registry.pickResult(picked(value = "v$it", caption = "Chat $it")).verdict)
        }
        assertNull(registry.caption(DRONES, "chat", "v1"), "the oldest went")
        assertEquals("Chat 2", registry.caption(DRONES, "chat", "v2"))
        assertEquals("Chat 17", registry.caption(DRONES, "chat", "v17"))
        registry.beginPick(DRONES, "chat", call)
        registry.pickResult(picked(value = "v2", caption = "Renamed"))
        registry.beginPick(DRONES, "chat", call)
        registry.pickResult(picked(value = "v18", caption = "Chat 18"))
        assertEquals("Renamed", registry.caption(DRONES, "chat", "v2"), "a value picked again is the newest")
        assertNull(registry.caption(DRONES, "chat", "v3"))
    }

    @Test
    fun `a picked setting counts among the 4 a plugin and the 8 in all`() {
        (1..4).forEach { offered(pick.copy(setting = "s$it")) }
        assertEquals(Verdict.FULL, registry.offer(pick.copy(setting = "s5"), NONCE))
        assertEquals(Verdict.FULL, registry.offer(offer(setting = "s5"), NONCE))
    }
}
