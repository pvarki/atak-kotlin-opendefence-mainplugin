package androidx.versionedparcelable

// A stand-in for the VersionedParcel ATAK ships, under its name: its public readList, readMap, readArray and readSet
// reach readSerializable (ObjectInputStream). Refused by its package, as any class there is.
abstract class VersionedParcel {
    abstract fun readList(): List<Any?>
}
