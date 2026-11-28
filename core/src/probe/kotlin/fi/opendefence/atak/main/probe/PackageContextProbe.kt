package fi.opendefence.atak.main.probe

import android.content.Context

object PackageContextProbe {
    fun probe(
        context: Context,
        packageName: String,
    ): Context = context.createPackageContext(packageName, 3) // CONTEXT_INCLUDE_CODE or CONTEXT_IGNORE_SECURITY
}
