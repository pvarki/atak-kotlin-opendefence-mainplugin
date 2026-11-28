package com.atakmap.coremap.loader

// A stand-in for ATAK's NativeLoader, under main.jar's name, which loads native libraries into ATAK's process. The
// class rule refuses the stand-in itself and the probe below.
object NativeLoader {
    fun loadLibrary(name: String): Boolean = name.isEmpty()
}

object NativeLoaderProbe {
    fun probe(): Boolean = NativeLoader.loadLibrary("probe")
}
