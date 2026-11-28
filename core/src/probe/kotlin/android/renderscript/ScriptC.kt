package android.renderscript

// A stand-in for the Android framework's ScriptC, under android.jar's name: the real one takes bitcode from a byte array
// and has RenderScript compile it to native code in the caller's process. The package rule refuses the stand-in itself.
open class ScriptC(
    val name: String,
    val bitcode: ByteArray,
)
