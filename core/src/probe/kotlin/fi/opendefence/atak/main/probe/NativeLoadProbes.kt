package fi.opendefence.atak.main.probe

// One rule each: java/lang/System is no class rule, so only the method rules can refuse these.
object SystemLoadProbe {
    fun probe(path: String) = System.load(path)
}

object SystemLoadLibraryProbe {
    fun probe(name: String) = System.loadLibrary(name)
}
