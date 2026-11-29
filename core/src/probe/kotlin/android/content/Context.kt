package android.content

// Stand-ins for the framework's Context and ContextWrapper, under android.jar's names, with the call that loads another
// installed app's code into the caller's process: the code's class loader inflates the layouts and drawables of the
// context it returns, and no ClassLoader shows in the plugin's classes. They declare the member and call nothing; a
// ContextWrapper inherits it, so one probe calls it through the wrapper.
open class Context {
    fun createPackageContext(
        packageName: String,
        flags: Int,
    ): Context = this
}

open class ContextWrapper : Context()
