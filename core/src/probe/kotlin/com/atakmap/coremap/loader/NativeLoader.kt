package com.atakmap.coremap.loader

// A stand-in for ATAK's NativeLoader, under its name, which loads native libraries into ATAK's process. It declares the
// member and calls nothing: its own name is what the class rule refuses.
object NativeLoader {
    fun loadLibrary(name: String): Boolean = name.isNotEmpty()
}
