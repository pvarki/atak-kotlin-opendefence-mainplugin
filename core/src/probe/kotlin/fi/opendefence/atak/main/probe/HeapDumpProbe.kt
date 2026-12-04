package fi.opendefence.atak.main.probe

import android.os.Debug

object HeapDumpProbe {
    fun probe(
        debug: Debug,
        fileName: String,
    ): Int = debug.dumpHprofData(fileName)
}
