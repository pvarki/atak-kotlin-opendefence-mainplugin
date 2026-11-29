package android.os

// A stand-in for the framework's Parcel, under android.jar's name, with the readers that deserialize a value (the
// platform runs ObjectInputStream inside them, nested values included). It declares the members and calls nothing:
// each probe makes one call, so each rule has a probe that no other rule refuses.
class Parcel {
    fun readSerializable(): Any? = null

    fun readValue(loader: Any?): Any? = loader

    fun readList(): Any? = null

    fun readArrayList(): Any? = null

    fun readHashMap(): Any? = null

    fun readMap(): Any? = null

    fun readArray(): Any? = null

    fun readSparseArray(): Any? = null
}
