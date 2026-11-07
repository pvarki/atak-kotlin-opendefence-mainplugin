package fi.opendefence.atak.main.core.handoff

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val NONCE = "5a".repeat(16)
private val OTHER = "7c".repeat(16)
private const val PROVIDER = "fi.example.atak.drones"
private const val LIMIT = 3

class AdmissionGateTest {
    private var now = 1_000L
    private var asked = 0
    private val gate = AdmissionGate(NONCE, { now }, 1..2, LIMIT)

    // A message that repeats nothing held.
    private fun admit(
        echo: String? = NONCE,
        provider: String = PROVIDER,
        version: Int = 1,
    ) = gate.admit(echo, provider, version) {
        asked++
        null
    }

    // A message that repeats one held.
    private fun again(
        echo: String? = NONCE,
        version: Int = 1,
    ) = gate.admit(echo, PROVIDER, version) {
        asked++
        Verdict.TAKEN
    }

    @Test
    fun `only this start's nonce is no forgery, and it must itself be a token`() {
        assertFalse(gate.forged(NONCE))
        assertTrue(gate.forged(null))
        assertTrue(gate.forged(OTHER))
        assertFailsWith<IllegalArgumentException> { AdmissionGate("not a token", { now }, 1..1, LIMIT) }
    }

    @Test
    fun `a forged message is forged over a repeat, the rate and the version, and uses up none of them`() {
        assertEquals(Verdict.FORGED, again(null))
        assertEquals(Verdict.FORGED, admit(OTHER, version = 9))
        assertEquals(0, asked, "the registry is not even asked whether it holds the message")
        repeat(LIMIT * 4) { assertEquals(Verdict.FORGED, admit(OTHER, version = 9)) }
        repeat(LIMIT) { assertNull(admit(), "the forged flood took none of the rate") }
        assertEquals(Verdict.RATE, admit(), "so the rate is as the real messages left it")
        now += 60_000
        assertEquals(Verdict.VERSION, admit(version = 9), "and the forged version was never reported")
    }

    @Test
    fun `a repeat is answered before the rate and the version, and costs no rate`() {
        repeat(LIMIT * 4) { assertEquals(Verdict.TAKEN, again()) }
        assertEquals(Verdict.TAKEN, again(version = 9), "a repeat is answered whatever version it says")
        repeat(LIMIT) { assertNull(admit(), "the repeats took none of the rate") }
        assertEquals(Verdict.RATE, admit())
        assertEquals(Verdict.TAKEN, again(), "a repeat is still free over the rate")
    }

    @Test
    fun `the answer to a repeat is the registry's own`() {
        assertEquals(Verdict.HELD, gate.admit(NONCE, PROVIDER, 1) { Verdict.HELD })
        assertEquals(Verdict.HELD, gate.admit(NONCE, PROVIDER, 1) { Verdict.HELD }, "and again, at no rate")
    }

    @Test
    fun `the rate comes before the version, and a message of another version counts against it`() {
        assertEquals(Verdict.VERSION, admit(version = 3))
        assertEquals(Verdict.VERSION, admit(version = 4))
        assertEquals(Verdict.DROPPED, admit(version = 3), "reported already")
        assertEquals(Verdict.RATE, admit(version = 5), "the fourth message of the minute is over the rate, whatever it says")
        assertEquals(Verdict.DROPPED, admit(version = 6), "the rate was reported")
        now += 60_000
        assertEquals(Verdict.VERSION, admit(version = 5), "its version was never reported, the rate came first")
        assertEquals(Verdict.VERSION, admit(version = 6))
    }

    @Test
    fun `a version outside the versions is reported once a version, then dropped`() {
        assertNull(admit(version = 1))
        assertNull(admit(version = 2))
        now += 60_000
        assertEquals(Verdict.VERSION, admit(version = 3))
        assertEquals(Verdict.DROPPED, admit(version = 3))
        assertEquals(Verdict.VERSION, admit(version = 0), "below the versions too, once")
        now += 60_000
        assertEquals(Verdict.DROPPED, admit(version = 0))
        assertEquals(Verdict.DROPPED, admit(version = 3), "still reported once, not once a minute")
    }

    @Test
    fun `each provider has its own rate`() {
        repeat(LIMIT) { assertNull(admit()) }
        assertEquals(Verdict.RATE, admit())
        assertNull(admit(provider = "fi.example.atak.guns"))
        now += 60_000
        assertNull(admit(), "and a minute on it is heard again")
    }
}
