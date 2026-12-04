package androidx.core.os

// A stand-in for androidx's ParcelCompat, which ATAK's main.jar ships as public API: its readers deserialize a value
// without naming Parcel as the owner of the call. Under its own name; it declares the members and calls nothing.
class ParcelCompat {
    fun readSerializable(): Any? = null

    fun readList(): Any? = null

    fun readArrayList(): Any? = null

    fun readArray(): Any? = null

    fun readSparseArray(): Any? = null

    fun readMap(): Any? = null

    fun readHashMap(): Any? = null
}
