package libcore.io

// A stand-in for the platform's Libcore, under its name: Os.execv is Libcore.os.execv, and at runtime the platform's
// class replaces a stand-in. It declares the member and calls nothing: its own package is what the rule refuses.
object Libcore {
    val os: Any = Any()
}
