package fi.opendefence.atak.main.probe

import android.app.Fragment
import android.view.LayoutInflater
import com.atak.plugins.impl.ClassLoaderHelper
import dalvik.system.DexFile
import jdk.internal.probe.Standin
import org.acra.util.ReflectionHelper
import org.apache.commons.lang.ClassUtils
import org.apache.commons.lang.reflect.MethodUtils
import java.lang.invoke.MethodHandles
import kotlin.reflect.KClass
import kotlin.reflect.KDeclarationContainer
import kotlin.reflect.KFunction
import kotlin.reflect.KParameter
import androidx.fragment.app.Fragment as AndroidxFragment

// One call each, on the real type where the compile classpath has it and on a stand-in where it does not. The Kotlin
// reflection calls compile without kotlin-reflect, which the probes do not carry: the compiler's warning is suppressed.
object MethodHandlesProbe {
    fun probe(): Any = MethodHandles.lookup()
}

object DexFileProbe {
    fun probe(file: DexFile): Any = file.entries()
}

object JdkInternalProbe {
    fun probe(standin: Standin): Any = standin.run()
}

object NewInstanceProbe {
    @Suppress("DEPRECATION")
    fun probe(type: Class<*>): Any = type.newInstance()
}

object FragmentInstantiateProbe {
    fun probe(fragment: Fragment): Any = fragment.instantiate("context", "Evil")
}

object AndroidxFragmentInstantiateProbe {
    fun probe(fragment: AndroidxFragment): Any = fragment.instantiate("context", "Evil")
}

object CreateViewProbe {
    fun probe(inflater: LayoutInflater): Any? = inflater.createView("WebView", "android.webkit.")
}

object OnCreateViewProbe {
    fun probe(inflater: LayoutInflater): Any? = inflater.onCreateView("WebView", "attrs")
}

object KMembersProbe {
    @Suppress("NO_REFLECTION_IN_CLASS_PATH")
    fun probe(type: KClass<*>): Any = type.members
}

object KConstructorsProbe {
    @Suppress("NO_REFLECTION_IN_CLASS_PATH")
    fun probe(type: KClass<*>): Any = type.constructors
}

object KContainerMembersProbe {
    @Suppress("NO_REFLECTION_IN_CLASS_PATH")
    fun probe(container: KDeclarationContainer): Any = container.members
}

object KCallProbe {
    @Suppress("NO_REFLECTION_IN_CLASS_PATH")
    fun probe(function: KFunction<*>): Any? = function.call()
}

object KCallByProbe {
    @Suppress("NO_REFLECTION_IN_CLASS_PATH")
    fun probe(
        function: KFunction<*>,
        arguments: Map<KParameter, Any?>,
    ): Any? = function.callBy(arguments)
}

object CommonsReflectProbe {
    fun probe(utils: MethodUtils): Any? = utils.invoke("run")
}

object ClassUtilsProbe {
    fun probe(utils: ClassUtils): Any = utils.getClass("Evil")
}

object ClassLoaderHelperProbe {
    fun probe(helper: ClassLoaderHelper): Any = helper.load("Evil")
}

object ReflectionHelperProbe {
    fun probe(helper: ReflectionHelper): Any? = helper.call("run")
}
