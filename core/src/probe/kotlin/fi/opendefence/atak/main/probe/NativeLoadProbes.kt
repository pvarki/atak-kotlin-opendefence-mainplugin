package fi.opendefence.atak.main.probe

// One rule each: java/lang/System is no class rule, so only the method rules can refuse these.
object SystemLoadProbe {
    fun probe(path: String) = System.load(path)
}

object SystemLoadLibraryProbe {
    fun probe(name: String) = System.loadLibrary(name)
}

// Runtime is a class rule too, which refuses these two as well: the pinned rules keep their method rules.
object RuntimeLoadProbe {
    fun probe(path: String) = Runtime.getRuntime().load(path)
}

object RuntimeLoadLibraryProbe {
    fun probe(name: String) = Runtime.getRuntime().loadLibrary(name)
}
