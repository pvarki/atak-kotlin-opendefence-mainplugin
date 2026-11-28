package fi.opendefence.atak.main.probe

import java.lang.invoke.MethodHandles

object MethodHandlesProbe {
    fun probe(): Any = MethodHandles.lookup()
}
