package fi.opendefence.atak.main.probe

import com.atakmap.coremap.loader.NativeLoader
import com.partech.pgscmedia.MediaProcessor
import java.io.File

// System has no class rule, so each of these is refused by its pinned method rule alone.
object SystemLoadProbe {
    fun probe(path: String) = System.load(path)
}

object SystemLoadLibraryProbe {
    fun probe(name: String) = System.loadLibrary(name)
}

// Runtime has a class rule too: the probes' exceptions lift it for these two, so only their pinned method rules refuse.
object RuntimeLoadProbe {
    fun probe(path: String) = Runtime.getRuntime().load(path)
}

object RuntimeLoadLibraryProbe {
    fun probe(name: String) = Runtime.getRuntime().loadLibrary(name)
}

object NativeLoaderProbe {
    fun probe(): Boolean = NativeLoader.loadLibrary("probe")
}

// The probes' exceptions lift MediaProcessor's class rule for these two, so only their pinned method rules refuse.
object MediaInitProbe {
    fun probe(dir: File): Boolean = MediaProcessor.pgscMediaInit(dir, "probe")
}

object MediaInit2Probe {
    fun probe(dir: File): Boolean = MediaProcessor.pgscMediaInit2(dir)
}

// Another member of the class: refused by the class rule, which a plugin may lift for the rest of ATAK's video pipeline.
object MediaProcessorProbe {
    fun probe(): Boolean = MediaProcessor.release()
}
