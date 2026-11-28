package com.partech.pgscmedia

import java.io.File

// A stand-in for ATAK's MediaProcessor, under main.jar's name, whose PGSCMediaInit loads native libraries from the
// folder it is given. The names are the real ones through @JvmName. The second function calls the first, so the stand-in
// is refused by the first rule; MediaInitProbe and MediaInit2Probe make one call each.
object MediaProcessor {
    @JvmName("PGSCMediaInit")
    fun pgscMediaInit(
        dir: File,
        name: String,
    ): Boolean = name.isNotEmpty() && dir.path.isNotEmpty()

    @JvmName("PGSCMediaInit2")
    fun pgscMediaInit2(dir: File): Boolean = pgscMediaInit(dir, "probe")
}
