package fi.opendefence.atak.main.core.handoff

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val NONCE = "5a".repeat(16)
private val CALL = "0a".repeat(16)
private const val PROVIDER = "fi.example.atak.drones"

class MarkOpenApiTest {
    private val extras =
        mapOf(
            "v" to "1",
            "provider" to PROVIDER,
            "nonce" to NONCE,
            "call" to CALL,
            "lat" to "60.170000",
            "lon" to "24.940000",
            "line" to "From Strike 7",
        )
    private val bare = MarkOpen(PROVIDER, CALL, 60.17, 24.94, "From Strike 7")

    @Test
    fun `decodes a good call with the nonce it echoes`() {
        assertEquals(MarkOpen(PROVIDER, CALL, 60.17, 24.94, "From Strike 7") to NONCE, MarkOpenApi.decodeOpen(extras))
        assertEquals(
            MarkOpen(PROVIDER, CALL, 60.17, 24.94, "From Strike 7") to NONCE,
            MarkOpenApi.decodeOpen(extras + ("x" to "1")),
            "other keys are ignored",
        )
    }

    @Test
    fun `passes on a well-formed other nonce as it came, for the bridge to refuse as forged`() {
        val other = "6b".repeat(16)
        assertEquals(other, MarkOpenApi.decodeOpen(extras + ("nonce" to other))?.second)
        assertEquals(
            MarkOpen(PROVIDER, CALL, 60.17, 24.94, "From Strike 7"),
            MarkOpenApi.decodeOpen(extras + ("nonce" to other))?.first,
        )
    }

    @Test
    fun `reads the points of the ranges and the ends of the globe`() {
        fun at(
            lat: String,
            lon: String,
        ) = MarkOpenApi.decodeOpen(extras + ("lat" to lat) + ("lon" to lon))?.first
        assertEquals(-90.0 to 180.0, at("-90", "180")?.let { it.lat to it.lon })
        assertEquals(90.0 to -180.0, at("90.000000", "-180.000000")?.let { it.lat to it.lon })
        assertEquals(0.0 to 0.0, at("0", "0")?.let { it.lat to it.lon })
        assertEquals(-5.5 to 7.25, at("-5.5", "7.25")?.let { it.lat to it.lon })
    }

    @Test
    fun `rejects each extra that is missing or malformed`() {
        listOf(
            extras - "v",
            extras + ("v" to "0"),
            extras + ("v" to "9"),
            extras + ("v" to "01"),
            extras - "provider",
            extras + ("provider" to "x"),
            extras - "nonce",
            extras + ("nonce" to "x"),
            extras + ("nonce" to NONCE.uppercase()),
            extras - "call",
            extras + ("call" to "x"),
            extras + ("call" to CALL.uppercase()),
            extras + ("call" to CALL + "0"),
            extras - "lat",
            extras - "lon",
            extras - "line",
        ).forEach { assertNull(MarkOpenApi.decodeOpen(it), it.toString()) }
    }

    @Test
    fun `rejects a latitude or a longitude out of range, not finite or not a number`() {
        listOf("90.000001", "-90.1", "91", "180", "-180", "999", "1000").forEach {
            assertNull(MarkOpenApi.decodeOpen(extras + ("lat" to it)), "lat $it")
        }
        listOf("180.000001", "-180.1", "181", "999").forEach {
            assertNull(MarkOpenApi.decodeOpen(extras + ("lon" to it)), "lon $it")
        }
        listOf(
            "NaN",
            "Infinity",
            "-Infinity",
            "+60",
            "1e1",
            "1E1",
            "0x10",
            "6,5",
            "",
            " ",
            "60.",
            ".5",
            "-",
            "1.1234567",
            "60 ",
            "٣٠",
        ).forEach {
            assertNull(MarkOpenApi.decodeOpen(extras + ("lat" to it)), "lat $it")
            assertNull(MarkOpenApi.decodeOpen(extras + ("lon" to it)), "lon $it")
        }
    }

    @Test
    fun `rejects a line too long, empty, blank or with a control character`() {
        listOf(
            "",
            " ",
            "x".repeat(49),
            "tab\there",
            "new\nline",
            "bad‮line",
            "pipe|here",
            "Strike 🚁",
        ).forEach { assertNull(MarkOpenApi.decodeOpen(extras + ("line" to it)), it) }
        assertEquals("x".repeat(48), MarkOpenApi.decodeOpen(extras + ("line" to "x".repeat(48)))?.first?.line)
        assertEquals("x", MarkOpenApi.decodeOpen(extras + ("line" to "x"))?.first?.line)
    }

    @Test
    fun `reads a height and an error radius, each on its own`() {
        val both = extras + ("hae" to "123.4") + ("ce" to "30")
        assertEquals(bare.copy(hae = 123.4, ce = 30) to NONCE, MarkOpenApi.decodeOpen(both))
        assertFalse(MarkOpenApi.leftOut(both, bare.copy(hae = 123.4, ce = 30)))
        assertEquals(bare.copy(hae = 123.4) to NONCE, MarkOpenApi.decodeOpen(extras + ("hae" to "123.4")))
        assertEquals(bare.copy(ce = 30) to NONCE, MarkOpenApi.decodeOpen(extras + ("ce" to "30")))
        assertFalse(MarkOpenApi.leftOut(extras, bare))
    }

    @Test
    fun `reads the ends of the height and error radius ranges`() {
        fun hae(text: String) = MarkOpenApi.decodeOpen(extras + ("hae" to text))?.first?.hae

        fun ce(text: String) = MarkOpenApi.decodeOpen(extras + ("ce" to text))?.first?.ce
        assertEquals(-14000.0, hae("-14000"))
        assertEquals(76000.0, hae("76000.0"))
        assertEquals(0.0, hae("0"))
        assertEquals(-12.5, hae("-12.5"))
        assertEquals(7.0, hae("7"))
        assertEquals(0, ce("0"))
        assertEquals(9999, ce("9999"))
        assertEquals(100, ce("100"))
    }

    @Test
    fun `leaves out a malformed height or error radius and still opens`() {
        listOf(
            "-14000.1",
            "76000.1",
            "100000",
            "123.45",
            "1e2",
            "1E2",
            "+5",
            "NaN",
            "Infinity",
            "0x10",
            "12,5",
            "12.",
            ".5",
            "-",
            "",
            " ",
            "5 ",
            "١٢",
            "12\u202E",
            "1".repeat(65),
        ).forEach {
            val sent = extras + ("hae" to it) + ("ce" to "30")
            assertEquals(bare.copy(ce = 30) to NONCE, MarkOpenApi.decodeOpen(sent), "hae $it")
            assertTrue(MarkOpenApi.leftOut(sent, bare.copy(ce = 30)), "hae $it")
        }
        listOf("-1", "10000", "30.0", "3e1", "+30", "NaN", "", " ", "30 ", "٣٠", "3".repeat(65)).forEach {
            val sent = extras + ("hae" to "123.4") + ("ce" to it)
            assertEquals(bare.copy(hae = 123.4) to NONCE, MarkOpenApi.decodeOpen(sent), "ce $it")
            assertTrue(MarkOpenApi.leftOut(sent, bare.copy(hae = 123.4)), "ce $it")
        }
        assertEquals(bare to NONCE, MarkOpenApi.decodeOpen(extras + ("hae" to "x") + ("ce" to "x")))
    }

    @Test
    fun `a height and an error radius save no message that is malformed without them`() {
        val with = extras + ("hae" to "123.4") + ("ce" to "30")
        listOf(with - "lat", with + ("call" to "x"), with + ("line" to "")).forEach {
            assertNull(MarkOpenApi.decodeOpen(it), it.toString())
        }
    }

    @Test
    fun `an open checks itself`() {
        val open = MarkOpen(PROVIDER, CALL, 60.17, 24.94, "From Strike 7")
        assertFailsWith<IllegalArgumentException> { open.copy(provider = "x") }
        assertFailsWith<IllegalArgumentException> { open.copy(call = "x") }
        assertFailsWith<IllegalArgumentException> { open.copy(lat = Double.NaN) }
        assertFailsWith<IllegalArgumentException> { open.copy(lon = Double.POSITIVE_INFINITY) }
        assertFailsWith<IllegalArgumentException> { open.copy(lat = 90.5) }
        assertFailsWith<IllegalArgumentException> { open.copy(lon = -180.5) }
        assertFailsWith<IllegalArgumentException> { open.copy(line = "") }
        assertFailsWith<IllegalArgumentException> { open.copy(hae = Double.NaN) }
        assertFailsWith<IllegalArgumentException> { open.copy(hae = Double.NEGATIVE_INFINITY) }
        assertFailsWith<IllegalArgumentException> { open.copy(hae = -14000.5) }
        assertFailsWith<IllegalArgumentException> { open.copy(hae = 76000.5) }
        assertFailsWith<IllegalArgumentException> { open.copy(ce = -1) }
        assertFailsWith<IllegalArgumentException> { open.copy(ce = 10000) }
    }

    @Test
    fun `encodes the three states, and a placed one with or without a uid`() {
        assertEquals(
            mapOf("v" to "1", "call" to CALL, "state" to "placed", "uid" to "odmain-enemy-3"),
            MarkOpenApi.encode(MarkOpenResult(CALL, MarkOpenState.PLACED, "odmain-enemy-3")),
        )
        assertEquals(
            mapOf("v" to "1", "call" to CALL, "state" to "placed"),
            MarkOpenApi.encode(MarkOpenResult(CALL, MarkOpenState.PLACED)),
            "a catalogue's mark or several is placed with no uid",
        )
        assertEquals(
            mapOf("v" to "1", "call" to CALL, "state" to "cancelled"),
            MarkOpenApi.encode(MarkOpenResult(CALL, MarkOpenState.CANCELLED)),
        )
        assertEquals(mapOf("v" to "1", "call" to CALL, "state" to "busy"), MarkOpenApi.encode(MarkOpenResult(CALL, MarkOpenState.BUSY)))
    }

    @Test
    fun `a result never holds a position and keeps a uid for a placed mark alone`() {
        MarkOpenState.entries.forEach { state ->
            val keys = MarkOpenApi.encode(MarkOpenResult(CALL, state)).keys
            assertEquals(setOf("v", "call", "state"), keys)
        }
        assertFailsWith<IllegalArgumentException> { MarkOpenResult("x", MarkOpenState.BUSY) }
        assertFailsWith<IllegalArgumentException> { MarkOpenResult(CALL, MarkOpenState.CANCELLED, "odmain-enemy-3") }
        assertFailsWith<IllegalArgumentException> { MarkOpenResult(CALL, MarkOpenState.BUSY, "odmain-enemy-3") }
        assertFailsWith<IllegalArgumentException> { MarkOpenResult(CALL, MarkOpenState.PLACED, "a b") }
    }

    @Test
    fun `the actions and key set are the contract's`() {
        assertEquals("fi.opendefence.atak.main.api.MARK_OPEN", MarkOpenApi.OPEN)
        assertEquals("fi.opendefence.atak.main.api.MARK_OPEN.result", MarkOpenApi.RESULT)
        assertEquals(setOf("v", "provider", "nonce", "call", "lat", "lon", "line", "hae", "ce"), MarkOpenApi.OPEN_KEYS)
    }
}
