package com.atakmap.comms.http

// A stand-in for ATAK's TakHttpClient, under its name, with the members the pinned client rules name: the calls that add
// ATAK's stored server password as Basic authentication, turn plain HTTP on for the whole process, hand out the raw
// client, and follow redirects with the user's TAK client key. The real names are used where Kotlin's differ (@JvmName).
// It declares the members and calls nothing; its package is what refuses the class, and the probes reach its members
// through ClientProbe.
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
