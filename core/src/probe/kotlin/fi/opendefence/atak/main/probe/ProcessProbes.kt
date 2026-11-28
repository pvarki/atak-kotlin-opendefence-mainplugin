package fi.opendefence.atak.main.probe

// One rule each: a probe another rule also refuses cannot notice the loss of its own rule.
object ProcessBuilderProbe {
    fun probe(command: List<String>): List<String> = ProcessBuilder(command).command()
}

object ProcessProbe {
    fun probe(process: Process): Int = process.waitFor()
}

object RuntimeProbe {
    fun probe(): Int = Runtime.getRuntime().availableProcessors() // no method rule: only the class rule refuses this
}

object ProcessHandleProbe {
    fun probe(): Long = ProcessHandle.current().pid()
}
