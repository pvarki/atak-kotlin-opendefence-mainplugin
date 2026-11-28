package fi.opendefence.atak.main.probe

import android.system.Os

object OsExecProbe {
    fun probe(command: Array<String>): Int = Os.execv(command.first(), command)
}
