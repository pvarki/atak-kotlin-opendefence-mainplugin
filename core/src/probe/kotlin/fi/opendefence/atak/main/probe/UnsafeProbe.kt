package fi.opendefence.atak.main.probe

import sun.misc.Unsafe

object UnsafeProbe {
    fun probe(unsafe: Unsafe): Int = unsafe.addressSize()
}
