package fi.opendefence.atak.main.probe

import android.net.ConnectivityManager
import android.net.http.HttpResponseCache
import java.io.File
import java.net.ContentHandlerFactory
import java.net.CookieHandler
import java.net.DatagramSocket
import java.net.DatagramSocketImplFactory
import java.net.ServerSocket
import java.net.SocketImplFactory
import java.net.URL
import java.net.URLConnection
import java.net.URLStreamHandlerFactory
import java.security.MessageDigest
import java.security.Provider
import java.security.Security
import java.util.Properties
import javax.crypto.Cipher
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory

// Process-wide hooks, one call each: a call that changes every connection, lookup or thread in ATAK. Where the JDK has
// the class the probe uses it, and a stand-in where only Android does.
object SecurityAddProviderProbe {
    fun probe(provider: Provider): Int = Security.addProvider(provider)
}

object SecurityRemoveProviderProbe {
    fun probe(name: String) = Security.removeProvider(name)
}

object SecuritySetPropertyProbe {
    fun probe(
        key: String,
        value: String,
    ) = Security.setProperty(key, value)
}

// A Provider is the live table the security services are built from: no way to hold one is open.
object SecurityGetProvidersProbe {
    fun probe(): Any = Security.getProviders()
}

object JavaSecurityGetProviderProbe {
    fun probe(digest: MessageDigest): Any = digest.provider
}

object CryptoGetProviderProbe {
    fun probe(cipher: Cipher): Any = cipher.provider
}

object SslGetProviderProbe {
    fun probe(context: SSLContext): Any = context.provider
}

object SslContextSetDefaultProbe {
    fun probe(context: SSLContext) = SSLContext.setDefault(context)
}

object HttpsDefaultSocketFactoryProbe {
    fun probe(factory: SSLSocketFactory) = HttpsURLConnection.setDefaultSSLSocketFactory(factory)
}

object CookieHandlerProbe {
    fun probe(handler: CookieHandler) = CookieHandler.setDefault(handler)
}

object UrlStreamHandlerFactoryProbe {
    fun probe(factory: URLStreamHandlerFactory) = URL.setURLStreamHandlerFactory(factory)
}

// JDK 17 deprecates the two socket hooks; the rules still matter on the Android runtime that ATAK uses.
object ServerSocketFactoryProbe {
    @Suppress("DEPRECATION")
    fun probe(factory: SocketImplFactory) = ServerSocket.setSocketFactory(factory)
}

object DatagramSocketFactoryProbe {
    @Suppress("DEPRECATION")
    fun probe(factory: DatagramSocketImplFactory) = DatagramSocket.setDatagramSocketImplFactory(factory)
}

object ContentHandlerFactoryProbe {
    fun probe(factory: ContentHandlerFactory) = URLConnection.setContentHandlerFactory(factory)
}

object HttpResponseCacheProbe {
    fun probe(
        cache: HttpResponseCache,
        directory: File,
    ): Long = cache.install(directory, 1L)
}

object BindProcessToNetworkProbe {
    fun probe(manager: ConnectivityManager): Boolean = manager.bindProcessToNetwork(null)
}

object SetProcessDefaultNetworkProbe {
    fun probe(manager: ConnectivityManager): Boolean = manager.setProcessDefaultNetwork(null)
}

// The live table of system properties: a put on it is a setProperty the rule on System.setProperty never sees.
object SystemGetPropertiesProbe {
    fun probe(): Properties = System.getProperties()
}

object SystemSetPropertiesProbe {
    fun probe(properties: Properties) = System.setProperties(properties)
}

object SystemClearPropertyProbe {
    fun probe(key: String): String? = System.clearProperty(key)
}

object DefaultUncaughtHandlerProbe {
    fun probe(handler: Thread.UncaughtExceptionHandler) = Thread.setDefaultUncaughtExceptionHandler(handler)
}
