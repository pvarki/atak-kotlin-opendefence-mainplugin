package android.content

// Stand-ins for the Android framework's Context and ContextWrapper, under android.jar's names, with the call that gives
// a plugin another installed app's code: createPackageContext(package, CONTEXT_INCLUDE_CODE or
// CONTEXT_IGNORE_SECURITY). Each is refused by its own call, ContextWrapper's through its supertype; the probe in
// fi.opendefence.atak.main.probe makes the call too.
open class Context {
    fun createPackageContext(
        packageName: String,
        flags: Int,
    ): Context = if (packageName.isEmpty() || flags < 0) this else Context()

    fun own(): Context = createPackageContext("probe", 3)
}

open class ContextWrapper : Context() {
    fun wrapped(): Context = createPackageContext("probe", 3)
}
