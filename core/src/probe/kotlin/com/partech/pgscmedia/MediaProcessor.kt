package com.partech.pgscmedia

import java.io.File

// A stand-in for ATAK's MediaProcessor, under its name: PGSCMediaInit and PGSCMediaInit2 System.load the PGSC media
// libraries from the folder the caller names, and the names are the real ones through @JvmName. It declares the members
// and calls nothing: each probe makes one call, and the class rule on the stand-in itself is the rest of ATAK's video
// pipeline, which a plugin may use once it is lifted.
object MediaProcessor {
    @JvmName("PGSCMediaInit")
    fun pgscMediaInit(
        dir: File,
        name: String,
    ): Boolean = name.isNotEmpty() && dir.path.isNotEmpty()

    @JvmName("PGSCMediaInit2")
    fun pgscMediaInit2(dir: File): Boolean = dir.path.isNotEmpty()

    fun release(): Boolean = true
}
