package com.atakmap.comms.http

// A stand-in for ATAK's TakHttpClient, under main.jar's name, with the members the pinned client rules name. Refused by
// com/atakmap/comms/http/'s package rule, as any class there is; the probes reach its members through ClientProbe.
open class TakHttpClient {
    fun get(url: String): String = url

    fun getGZip(
        url: String,
        type: String,
    ): String = url + type

    fun head(url: String): Boolean = url.isEmpty()

    fun addBasicAuthentication(request: Any): Int = request.hashCode()

    @JvmName("AddBasicAuthentication")
    fun addBasicAuthenticationStatic(request: Any): Int = request.hashCode()

    fun setGlobalHttpPermissiveMode(permissive: Boolean): Boolean = permissive

    // No TakHttpClient in a signature: a probe's reference to that type would be refused by the package rule alone.
    @JvmName("GetHttpClient")
    fun getHttpClient(url: String): Int = url.length
}
