package fi.opendefence.atak.main.probe

import android.renderscript.ScriptC

object RenderScriptProbe {
    fun probe(bitcode: ByteArray): Any = ScriptC("probe", bitcode)
}
