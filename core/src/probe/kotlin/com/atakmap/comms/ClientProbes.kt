package com.atakmap.comms

// ATAK's client as plugin code could subclass it, outside com/atakmap/comms/http/: a probe that calls a member through
// it is refused only by that member's rule, which no exception can lift (owner decision D2). Refused itself, by its
// superclass, which is named in full because core imports nothing from com.atakmap (AGENTS.md tripwire).
open class ClientProbe : com.atakmap.comms.http.TakHttpClient()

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
    fun probe(client: ClientProbe) = client.getHttpClient("http://example.invalid")
}

object GetProbe {
    fun probe(client: ClientProbe) = client.get("http://example.invalid")
}

object GetGZipProbe {
    fun probe(client: ClientProbe) = client.getGZip("http://example.invalid", "")
}

object HeadProbe {
    fun probe(client: ClientProbe) = client.head("http://example.invalid")
}
