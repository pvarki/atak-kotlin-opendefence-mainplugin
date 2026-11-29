package gov.tak.api.video

// A stand-in for ATAK's ConnectionEntry, under its name: its CREATOR reads a Serializable out of any Parcel it is given.
// Its own initializer writes the field, which the field rule refuses as well as the probe's read.
object ConnectionEntry {
    @JvmField
    val CREATOR: Any = Any()
}
