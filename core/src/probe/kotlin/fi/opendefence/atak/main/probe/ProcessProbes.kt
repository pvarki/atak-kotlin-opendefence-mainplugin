package fi.opendefence.atak.main.probe

// One rule each: a probe another rule also refuses cannot notice the loss of its own rule.
object ProcessBuilderProbe {
    fun probe(command: List<String>): List<String> = ProcessBuilder(command).command()
}

object ProcessProbe {
    fun probe(process: Process): Int = process.waitFor()
}

object RuntimeProbe {
    fun probe(): Int = Runtime.getRuntime().availableProcessors()
}

object ProcessHandleProbe {
    fun probe(): Long = ProcessHandle.current().pid()
}

// The class rules on Runtime and ProcessBuilder are lifted for these two (the probes' exceptions), so only their pinned
// method rules refuse the call. Runtime.exec returns a Process, which its descriptor names: that class rule is pinned.
object RuntimeExecProbe {
    fun probe(command: Array<String>): Any = Runtime.getRuntime().exec(command)
}

// startPipeline takes and returns Lists: no Process shows in its descriptor.
object StartPipelineProbe {
    fun probe(builders: List<ProcessBuilder>): Any = ProcessBuilder.startPipeline(builders)
}
