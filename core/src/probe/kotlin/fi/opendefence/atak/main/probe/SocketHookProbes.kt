package fi.opendefence.atak.main.probe

import java.net.ResponseCache
import java.net.Socket
import java.net.SocketImplFactory

// JDK 17 deprecates the hook; the rule still matters on the Android runtime that ATAK uses.
object SocketImplFactoryProbe {
    @Suppress("DEPRECATION")
    fun probe(factory: SocketImplFactory) = Socket.setSocketImplFactory(factory)
}

object ResponseCacheProbe {
    fun probe(cache: ResponseCache) = ResponseCache.setDefault(cache)
}
