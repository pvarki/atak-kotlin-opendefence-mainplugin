package fi.opendefence.atak.main.probe

import libcore.io.Libcore

object LibcoreProbe {
    fun probe(): Any = Libcore.os
}
