package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.symbol.Identity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val KEY = "6b".repeat(16)
private val OTHER = "7c".repeat(16)
private val NONCE = "5a".repeat(16)
private val CALL = "0a".repeat(16)
private val CALL2 = "0b".repeat(16)
private const val DRONES = "fi.example.atak.drones"

class FormWaitsTest {
    private var now = 1_000L
    private val registry = FiresRegistry({ now }, NONCE)
    private val waits = FormWaits(registry)
    private val form = FiresForm(line = "Ready")
    private val answers = mutableListOf<FiresForm?>()
    private val drones = FiresOffer(DRONES, "Drones", accepts = setOf(Identity.HOSTILE), key = KEY)

    private fun ask(call: String = CALL) {
        registry.beginForm(DRONES, call)
        waits.begin(DRONES, call) { answers += it }
    }

    init {
        registry.offer(drones, NONCE)
    }

    @Test
    fun `the plugin's result reaches the sheet once`() {
        ask()
        assertEquals(Verdict.TAKEN, waits.result(FiresFormResult(CALL, KEY, form)))
        assertEquals(listOf<FiresForm?>(form), answers)
        assertEquals(Verdict.ABSENT, waits.result(FiresFormResult(CALL, KEY, form)))
        waits.expire(CALL)
        assertEquals(1, answers.size, "answered once")
    }

    @Test
    fun `a forged result ends nothing, and the plugin's real one still reaches the sheet`() {
        ask()
        assertEquals(Verdict.FORGED, waits.result(FiresFormResult(CALL, OTHER, FiresForm(line = "Forged"))))
        assertEquals(Verdict.FORGED, waits.result(FiresFormResult(CALL, null, FiresForm(line = "Forged"))))
        assertTrue(answers.isEmpty(), "the sheet is not answered by a forgery")
        assertEquals(Verdict.TAKEN, waits.result(FiresFormResult(CALL, KEY, form)))
        assertEquals(listOf<FiresForm?>(form), answers)
    }

    @Test
    fun `a forged result leaves the 500 ms to run out as No answer`() {
        ask()
        waits.result(FiresFormResult(CALL, OTHER, form))
        waits.expire(CALL)
        assertEquals(listOf<FiresForm?>(null), answers)
    }

    @Test
    fun `a late result ends the wait with no answer`() {
        ask()
        now += FiresRegistry.FORM_MS + 1
        assertEquals(Verdict.DROPPED, waits.result(FiresFormResult(CALL, KEY, form)))
        assertEquals(listOf<FiresForm?>(null), answers)
    }

    @Test
    fun `a later ask of the same plugin ends the earlier one, and a cancelled one is never answered`() {
        ask()
        ask(CALL2)
        assertEquals(listOf<FiresForm?>(null), answers, "the earlier wait ends with null")
        assertEquals(Verdict.ABSENT, waits.result(FiresFormResult(CALL, KEY, form)), "an answer to an older call is ignored")
        waits.cancel(CALL2)
        waits.expire(CALL2)
        assertEquals(1, answers.size)
        assertNull(answers.single())
    }
}
