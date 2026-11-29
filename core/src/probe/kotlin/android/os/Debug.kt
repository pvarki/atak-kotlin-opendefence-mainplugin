package android.os

// A stand-in for the framework's Debug, under android.jar's name, with the call that writes the whole Java heap of the
// caller's process to a file it names. It declares the member and calls nothing.
class Debug {
    fun dumpHprofData(fileName: String): Int = fileName.length
}
