package fi.opendefence.atak.main.probe

import android.content.Context
import android.content.ContextWrapper

// CONTEXT_INCLUDE_CODE or CONTEXT_IGNORE_SECURITY, which Kotlin inlines.
object PackageContextProbe {
    fun probe(context: Context): Context = context.createPackageContext("com.example", 3)
}

// The same call through a ContextWrapper, which inherits it: refused through the method rule's lineage.
object PackageContextWrapperProbe {
    fun probe(context: ContextWrapper): Context = context.createPackageContext("com.example", 3)
}
