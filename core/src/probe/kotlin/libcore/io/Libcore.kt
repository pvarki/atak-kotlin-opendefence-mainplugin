package libcore.io

// A stand-in for the platform's Libcore, under its name, with the exec that android.system.Os forwards to. The package
// rule refuses the stand-in itself.
object Libcore {
    fun execv(
        filename: String,
        argv: Array<String>,
    ): Int = filename.length + argv.size
}
