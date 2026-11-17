package fi.opendefence.atak.main.core.handoff

/**
 * Who waits for a plugin's form (`contract/IN-ATAK.md`, Asking): one wait per call, ended by the plugin's result, by the
 * 500 ms running out, or by a later ask of the same plugin. Each wait is answered once, with the form or with null for
 * no answer. A result that is not the plugin's own ([Verdict.FORGED]) or not for a call in flight ends nothing: the call
 * stays open for the plugin's real answer. Not thread-safe: use it on the map's thread.
 */
class FormWaits(
    private val registry: FiresRegistry,
) {
    private class Waiting(
        val provider: String,
        val answer: (FiresForm?) -> Unit,
    )

    private val waiting = HashMap<String, Waiting>()

    /** [answer] waits for the call [call] to [provider]; an earlier wait on the same plugin ends with null. */
    fun begin(
        provider: String,
        call: String,
        answer: (FiresForm?) -> Unit,
    ) {
        waiting.entries
            .filter { it.value.provider == provider }
            .map { it.key }
            .forEach { end(it, null) }
        waiting[call] = Waiting(provider, answer)
    }

    /** Takes back the wait on [call] without answering it: the ask never went out. */
    fun cancel(call: String) {
        waiting.remove(call)
    }

    /** The 500 ms of [call] ran out: its wait, if still open, ends with null. */
    fun expire(call: String) = end(call, null)

    /**
     * The registry's verdict on [result]: its wait gets the form when [Verdict.TAKEN], null when [Verdict.DROPPED] (it came
     * late), and stays open on any other verdict.
     */
    fun result(result: FiresFormResult): Verdict {
        val verdict = registry.formResult(result)
        when (verdict) {
            Verdict.TAKEN -> end(result.call, result.form)
            Verdict.DROPPED -> end(result.call, null)
            else -> Unit
        }
        return verdict
    }

    private fun end(
        call: String,
        form: FiresForm?,
    ) {
        waiting.remove(call)?.answer?.invoke(form)
    }
}
