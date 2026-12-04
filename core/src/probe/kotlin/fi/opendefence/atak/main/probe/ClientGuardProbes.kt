package fi.opendefence.atak.main.probe

import com.atakmap.comms.SslNetCotPort
import com.atakmap.comms.http.TakHttpClient
import com.atakmap.comms.http.TakHttpClient2

// ATAK's clients as plugin code could subclass them, outside com/atakmap/comms/http/: a probe that calls a member through
// one is refused only by that member's rule, which no exception can lift. The subclasses themselves are refused by their
// superclass's package.
open class ClientProbe : TakHttpClient()

open class Client2Probe : TakHttpClient2()

object BasicAuthenticationProbe {
    fun probe(client: ClientProbe) = client.addBasicAuthentication(client)
}

object StaticBasicAuthenticationProbe {
    fun probe(client: ClientProbe) = client.addBasicAuthenticationStatic(client)
}

object PermissiveModeProbe {
    fun probe(client: ClientProbe) = client.setGlobalHttpPermissiveMode(true)
}

object GetHttpClientProbe {
    fun probe(client: ClientProbe) = client.getHttpClient("https://example.invalid")
}

object GetProbe {
    fun probe(client: ClientProbe) = client.get("https://example.invalid")
}

object GetGZipProbe {
    fun probe(client: ClientProbe) = client.getGZip("https://example.invalid", "")
}

object HeadProbe {
    fun probe(client: ClientProbe) = client.head("https://example.invalid")
}

object Client2GetProbe {
    fun probe(client: Client2Probe) = client.get("https://example.invalid")
}

object Client2GetGZipProbe {
    fun probe(client: Client2Probe) = client.getGZip("https://example.invalid", "")
}

object Client2HeadProbe {
    fun probe(client: Client2Probe) = client.head("https://example.invalid")
}

object SecureApiPortProbe {
    fun probe(port: SslNetCotPort) = port.setSecureServerApiPort(1)
}

object UnsecureApiPortProbe {
    fun probe(port: SslNetCotPort) = port.setUnsecureServerApiPort(1)
}

object EnrollmentApiPortProbe {
    fun probe(port: SslNetCotPort) = port.setCertEnrollmentApiPort(1)
}
