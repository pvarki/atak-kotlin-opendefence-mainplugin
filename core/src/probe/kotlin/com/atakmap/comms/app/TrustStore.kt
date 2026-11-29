package com.atakmap.comms.app

// A stand-in for ATAK's TrustStore, under its name, for ClassLineageProbe: a class whose own rule is not pinned, above a
// pinned one in its supertypes. The supertype is the probe's pick, not copied from ATAK: ClassLoader's rule is pinned,
// TrustStore's is not. It declares a member and calls nothing; the probe's call of it is what names the class.
abstract class TrustStore : ClassLoader() {
    fun size(): Int = 0
}
