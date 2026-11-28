package android.system

// A stand-in for the Android framework's Os, under android.jar's name, with the call that replaces the process with
// another program from plain Strings. OsExecProbe makes that call, so no Process type shows in the probe.
object Os {
    fun execv(
        filename: String,
        argv: Array<String>,
    ): Int = filename.length + argv.size
}
