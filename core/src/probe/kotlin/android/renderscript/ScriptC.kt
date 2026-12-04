package android.renderscript

// A stand-in for the framework's ScriptC, under android.jar's name: its constructor takes bitcode from a plain byte
// array and compiles it to native code in the caller's process. Refused by its own package name, so it is the probe.
open class ScriptC(
    val bitcode: ByteArray,
)
