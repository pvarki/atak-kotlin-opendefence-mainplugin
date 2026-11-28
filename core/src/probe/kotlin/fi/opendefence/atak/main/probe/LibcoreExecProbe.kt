package fi.opendefence.atak.main.probe

import libcore.io.Libcore

object LibcoreExecProbe {
    fun probe(command: Array<String>): Int = Libcore.execv(command.first(), command)
}
