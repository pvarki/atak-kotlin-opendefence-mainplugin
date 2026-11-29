package androidx.core.content

// A stand-in for androidx's IntentCompat, which ATAK's main.jar ships as public API: it deserializes an extra without
// naming Intent as the owner of the call. Under its own name; it declares the member and calls nothing.
class IntentCompat {
    fun getSerializableExtra(name: String): Any? = name
}
