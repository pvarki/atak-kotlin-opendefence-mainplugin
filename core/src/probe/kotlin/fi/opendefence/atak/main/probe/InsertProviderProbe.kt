package fi.opendefence.atak.main.probe

import java.security.Provider
import java.security.Security

object InsertProviderProbe {
    fun probe(provider: Provider): Int = Security.insertProviderAt(provider, 1)
}
