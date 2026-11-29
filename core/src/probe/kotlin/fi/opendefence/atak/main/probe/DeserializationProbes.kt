package fi.opendefence.atak.main.probe

import android.content.Intent
import android.os.BaseBundle
import android.os.Bundle
import android.os.Parcel
import androidx.core.content.IntentCompat
import androidx.core.os.BundleCompat
import androidx.core.os.ParcelCompat
import androidx.savedstate.SavedStateReader
import androidx.versionedparcelable.VersionedParcel
import org.simpleframework.xml.core.Persister

// One call each on a stand-in, so that each rule has a probe that no other rule refuses. ObjectInputStreamProbe has its
// own file: it uses the JDK's class.
object IntentSerializableExtraProbe {
    fun probe(intent: Intent): Any? = intent.getSerializableExtra("extra")
}

object BundleSerializableProbe {
    fun probe(bundle: Bundle): Any? = bundle.getSerializable("key")
}

object BaseBundleGetProbe {
    fun probe(bundle: BaseBundle): Any? = bundle.get("key")
}

// Bundle inherits BaseBundle's get, so this call names Bundle: refused through the rule's lineage.
object BundleGetProbe {
    fun probe(bundle: Bundle): Any? = bundle.get("key")
}

object ParcelSerializableProbe {
    fun probe(parcel: Parcel): Any? = parcel.readSerializable()
}

object ParcelReadValueProbe {
    fun probe(parcel: Parcel): Any? = parcel.readValue(null)
}

object ParcelReadListProbe {
    fun probe(parcel: Parcel): Any? = parcel.readList()
}

object ParcelReadArrayListProbe {
    fun probe(parcel: Parcel): Any? = parcel.readArrayList()
}

object ParcelReadHashMapProbe {
    fun probe(parcel: Parcel): Any? = parcel.readHashMap()
}

object ParcelReadMapProbe {
    fun probe(parcel: Parcel): Any? = parcel.readMap()
}

object ParcelReadArrayProbe {
    fun probe(parcel: Parcel): Any? = parcel.readArray()
}

object ParcelReadSparseArrayProbe {
    fun probe(parcel: Parcel): Any? = parcel.readSparseArray()
}

object IntentCompatSerializableProbe {
    fun probe(compat: IntentCompat): Any? = compat.getSerializableExtra("extra")
}

object BundleCompatSerializableProbe {
    fun probe(compat: BundleCompat): Any? = compat.getSerializable("key")
}

object ParcelCompatSerializableProbe {
    fun probe(compat: ParcelCompat): Any? = compat.readSerializable()
}

object ParcelCompatListProbe {
    fun probe(compat: ParcelCompat): Any? = compat.readList()
}

object ParcelCompatArrayListProbe {
    fun probe(compat: ParcelCompat): Any? = compat.readArrayList()
}

object ParcelCompatArrayProbe {
    fun probe(compat: ParcelCompat): Any? = compat.readArray()
}

object ParcelCompatSparseArrayProbe {
    fun probe(compat: ParcelCompat): Any? = compat.readSparseArray()
}

object ParcelCompatMapProbe {
    fun probe(compat: ParcelCompat): Any? = compat.readMap()
}

object ParcelCompatHashMapProbe {
    fun probe(compat: ParcelCompat): Any? = compat.readHashMap()
}

// The class rule on SavedStateReader needs a use of the class: a parameter type alone is no reference.
object SavedStateReaderProbe {
    fun probe(reader: Any): Boolean = reader is SavedStateReader
}

// The package rules on VersionedParcel and Simple XML refuse the call's owner.
object VersionedParcelProbe {
    fun probe(parcel: VersionedParcel): List<Any?> = parcel.readList()
}

object SimpleXmlProbe {
    fun probe(persister: Persister): Any? = persister.read("<x/>")
}
