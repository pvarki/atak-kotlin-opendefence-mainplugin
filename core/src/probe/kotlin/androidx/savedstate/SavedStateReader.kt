package androidx.savedstate

// A stand-in for androidx's SavedStateReader, which ATAK's main.jar ships as public API: its getJavaSerializable-impl
// deserializes a Bundle value. A method name with a dash cannot be a rule, so the class is. Refused by its own name.
class SavedStateReader
