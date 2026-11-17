package fi.opendefence.atak.main.probe

import java.io.InputStream
import java.io.ObjectInputStream

object ObjectInputStreamProbe {
    fun probe(input: InputStream): Any? = ObjectInputStream(input).readObject()
}
