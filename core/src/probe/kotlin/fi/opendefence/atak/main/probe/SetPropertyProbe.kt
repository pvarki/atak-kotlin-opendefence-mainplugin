package fi.opendefence.atak.main.probe

object SetPropertyProbe {
    fun probe(
        key: String,
        value: String,
    ): String? = System.setProperty(key, value)
}
