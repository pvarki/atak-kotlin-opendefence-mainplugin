package fi.opendefence.atak.main.core.handoff

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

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
    fun `an open checks itself`() {
        val open = MarkOpen(PROVIDER, CALL, 60.17, 24.94, "From Strike 7")
        assertFailsWith<IllegalArgumentException> { open.copy(provider = "x") }
        assertFailsWith<IllegalArgumentException> { open.copy(call = "x") }
        assertFailsWith<IllegalArgumentException> { open.copy(lat = Double.NaN) }
        assertFailsWith<IllegalArgumentException> { open.copy(lon = Double.POSITIVE_INFINITY) }
        assertFailsWith<IllegalArgumentException> { open.copy(lat = 90.5) }
        assertFailsWith<IllegalArgumentException> { open.copy(lon = -180.5) }
        assertFailsWith<IllegalArgumentException> { open.copy(line = "") }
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
        assertEquals(setOf("v", "provider", "nonce", "call", "lat", "lon", "line"), MarkOpenApi.OPEN_KEYS)
    }
}
