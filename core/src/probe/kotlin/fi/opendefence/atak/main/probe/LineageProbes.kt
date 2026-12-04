package fi.opendefence.atak.main.probe

import android.webkit.WebView
import com.atakmap.comms.app.TrustStore

// A reference breaks every rule that matches it, not the first one found. These two call a class that breaks an
// unpinned rule on its own name and the pinned class rule on ClassLoader through its supertype: the probes' exceptions
// lift the unpinned rule, so what is left is the pinned one, which no other class constant of the probe names.
object ClassLineageProbe {
    fun probe(store: TrustStore): Int = store.size()
}

object PackageLineageProbe {
    fun probe(view: WebView): Int = view.size()
}
