package fi.opendefence.atak.main.core.handoff

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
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
}
