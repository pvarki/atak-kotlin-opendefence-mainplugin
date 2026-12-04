package androidx.core.os

// A stand-in for androidx's BundleCompat, which ATAK's main.jar ships as public API: it deserializes a value without
// naming Bundle as the owner of the call. Under its own name; it declares the member and calls nothing.
class BundleCompat {
    fun getSerializable(key: String): Any? = key
}
