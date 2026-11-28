package fi.opendefence.atak.main.probe

import com.partech.pgscmedia.MediaProcessor
import java.io.File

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

// MediaProcessor is no class rule: only its two method rules refuse these.
object MediaInitProbe {
    fun probe(dir: File) = MediaProcessor.pgscMediaInit(dir, "probe")
}

object MediaInit2Probe {
    fun probe(dir: File) = MediaProcessor.pgscMediaInit2(dir)
}
