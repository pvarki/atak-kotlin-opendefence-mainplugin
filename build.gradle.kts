import com.android.build.api.artifact.ScopedArtifact
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.ScopedArtifacts
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.net.URI
import java.nio.file.FileSystems
import java.nio.file.Files
import java.util.zip.ZipFile

plugins {
    base
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
}

// Plugin code runs on ATAK's kotlin-stdlib: compile every module for exactly that level.
val atakKotlin =
    KotlinVersion.fromVersion(
        libs.versions.kotlinStdlib
            .get()
            .substringBeforeLast('.'),
    )

// ATAK ships these groups at runtime and its copies win: the SDK's docs/dependencies.txt
// (civReleaseRuntimeClasspath, test libraries left out), plus libraries vendored into main.jar.
// Declare them compileOnly.
val atakShips =
    Regex(
        listOf(
            """androidx(\..+)?""",
            """org\.jetbrains(\.kotlinx?)?""",
            """com\.squareup\.(okhttp3|okio)""",
            """com\.google\.(guava|errorprone|code\.findbugs)""",
            """gov\.tak(\..+)?""",
            """io\.github\.missioncommand""",
            """org\.greenrobot|com\.caverock|com\.github\.mik3y|org\.gavaghan|javax\.inject|org\.jspecify""",
            """org\.simpleframework|org\.apache\.sanselan|commons-lang|com\.ekito(\..+)?|ch\.acra|org\.achartengine|org\.gdal""",
            """com\.google\.zxing|me\.dm7\.barcodescanner|com\.github\.kenglxn\.QRGen""",
        ).joinToString("|"),
    )

// The plugin's package, app/build.gradle.kts's namespace: the one place the scans allow classes (ScanClasses.namespace).
// :app's own scans take the variant's namespace, and rescan :core under it, so the two cannot drift apart unseen.
val pluginNamespace = "fi.opendefence.atak.main"

subprojects {
    tasks.withType<KotlinJvmCompile>().configureEach {
        compilerOptions {
            jvmTarget = JvmTarget.JVM_17
            apiVersion = atakKotlin // no API newer than ATAK's runtime
            languageVersion = atakKotlin
            allWarningsAsErrors = true
            // ATAK's release mapping breaks invokedynamic lambdas. String templates compile to StringBuilder,
            // not invokedynamic, so the bytecode has no invokedynamic at all.
            freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
        }
    }
    configurations
        .matching { it.name.endsWith("RuntimeClasspath", ignoreCase = true) && !it.name.contains("test", ignoreCase = true) }
        .configureEach {
            resolutionStrategy.eachDependency {
                check(!atakShips.matches(requested.group)) {
                    "ATAK ships ${requested.group}:${requested.name}; declare it compileOnly"
                }
            }
        }
}

// One class file's constant pool, read with DataInputStream.
class ConstantPool(
    input: InputStream,
) {
    private val tags: IntArray
    private val first: IntArray
    private val second: IntArray
    private val utf8: Array<String?>
    val thisClass: String
    val supertypes: List<String> // the superclass, then the interfaces

    init {
        val data = DataInputStream(input.buffered())
        check(data.readInt() == 0xCAFEBABE.toInt()) { "not a class file" }
        data.skipBytes(4) // minor and major version
        val count = data.readUnsignedShort()
        tags = IntArray(count)
        first = IntArray(count)
        second = IntArray(count)
        utf8 = arrayOfNulls(count)
        var i = 1
        while (i < count) {
            val tag = data.readUnsignedByte()
            tags[i] = tag
            when (tag) {
                1 -> {
                    utf8[i] = data.readUTF() // the class file's modified UTF-8, as DataInput defines it
                }

                3, 4 -> {
                    data.readInt()
                }

                5, 6 -> {
                    data.readLong()
                    i++ // a long or double takes two entries
                }

                7, 8, 16, 19, 20 -> {
                    first[i] = data.readUnsignedShort()
                }

                9, 10, 11, 12, 17, 18 -> {
                    first[i] = data.readUnsignedShort()
                    second[i] = data.readUnsignedShort()
                }

                15 -> {
                    data.skipBytes(3)
                }

                else -> {
                    error("unknown constant tag $tag") // never skipped: its length is unknown
                }
            }
            i++
        }
        data.skipBytes(2) // access flags
        thisClass = className(data.readUnsignedShort())
        val superClass = data.readUnsignedShort() // 0 only for java/lang/Object and module-info
        val interfaces = List(data.readUnsignedShort()) { className(data.readUnsignedShort()) }
        supertypes = listOfNotNull(superClass.takeIf { it != 0 }?.let(::className)) + interfaces
    }

    val indices get() = 1 until tags.size

    fun tag(index: Int) = tags[index]

    private fun text(index: Int) = checkNotNull(utf8[index]) { "constant $index is not text" }

    // A class constant's name, array forms included: [Ljava/lang/reflect/Method;
    fun className(index: Int) = text(first[index])

    // A field or method reference (tags 9, 10, 11): its owner's name and its own name.
    fun member(index: Int) = className(first[index]) to text(first[second[index]])

    // A name-and-type constant's descriptor (tag 12).
    fun descriptor(index: Int) = text(second[index])

    // What this class references outside `own`: each class (arrays unwrapped) as owner, and each field and method
    // as owner.name, without descriptors.
    fun surface(own: (String) -> Boolean): Set<String> =
        indices.mapNotNullTo(sortedSetOf()) { n ->
            when (tags[n]) {
                7 -> className(n).trimStart('[').removeSurrounding("L", ";").takeIf { it.length > 1 && !own(it) }
                9, 10, 11 -> member(n).takeUnless { own(it.first) }?.let { "${it.first}.${it.second}" }
                else -> null
            }
        }
}

// Each class's supertypes, for the rules that match through them: from the scanned classes, then the compile
// classpath, then the JDK that runs the build (the SDK-free :core has no android.jar). A class found nowhere has none.
class Hierarchy(
    scanned: List<ConstantPool>,
    classpath: Iterable<File>,
) : AutoCloseable {
    private val direct = scanned.associateTo(HashMap()) { it.thisClass to it.supertypes }
    private val zips = classpath.filter { it.isFile }.map(::ZipFile)
    private val dirs = classpath.filter { it.isDirectory }
    private val jdk = Files.list(FileSystems.getFileSystem(URI.create("jrt:/")).getPath("/modules")).use { it.toList() }
    private val lineages = HashMap<String, Set<String>>()

    private fun supertypes(name: String): List<String> =
        direct.getOrPut(name) {
            val file = "$name.class"
            val input =
                zips.firstNotNullOfOrNull { zip -> zip.getEntry(file)?.let(zip::getInputStream) }
                    ?: dirs.map { File(it, file) }.firstOrNull { it.isFile }?.inputStream()
                    ?: jdk.map { it.resolve(file) }.firstOrNull(Files::isRegularFile)?.let(Files::newInputStream)
            input?.use { ConstantPool(it).supertypes }.orEmpty()
        }

    // The class itself, then every supertype.
    fun lineage(name: String): Set<String> =
        lineages.getOrPut(name) {
            val seen = linkedSetOf(name)
            val queue = ArrayDeque(seen)
            while (queue.isNotEmpty()) supertypes(queue.removeFirst()).filter(seen::add).forEach(queue::addLast)
            seen
        }

    override fun close() = zips.forEach(ZipFile::close)
}

// The rules of gradle/class-scan-rules.txt, applied to one class file's constant pool. The file fails closed: a blank
// file, an empty section, a lost rule kind or a lost pinned rule stops the build.
class ClassScanRules(
    lines: List<String>,
    unspelled: List<String>,
) {
    private val packages = mutableListOf<String>()
    private val classes = mutableSetOf<String>()
    private val subtypes = mutableSetOf<String>()
    private val methods = mutableSetOf<Pair<String, String>>()
    private val packageMethods = mutableListOf<Pair<String, String>>()
    private val fields = mutableSetOf<Pair<String, String>>()
    private val descriptorType = Regex("L([^;]+);")
    private val internalName = Regex("[\\w/\$]*") // java/lang/String; a tab or a dot fails to parse

    // A method rule matches through the owner's supertypes, and these are shared: every class has java/lang/Object,
    // every Serializable one java/io/Serializable, every Kotlin lambda kotlin/jvm/internal/Lambda. A package-form method
    // rule on the package of one, or on a package above it (java/, java/lang/, kotlin/), would match every call of its name.
    private val sharedSupertypes = listOf("java/lang/Object", "java/io/Serializable", "kotlin/jvm/internal/Lambda")

    // gradle/class-scan-pinned.txt: a rule a line, as in the rules file, words single-spaced.
    private val unspelledRules =
        unspelled
            .map { it.substringBefore('#').trim() }
            .filter { it.isNotEmpty() }
            .map { it.split(' ').filter(String::isNotEmpty).joinToString(" ") }

    // The rules no edit of class-scan-rules.txt may drop and no exception may lift: each runs code the plugin did not
    // compile (found by name, built from bytes, another app's, native code, another program), reads ATAK's memory or stored
    // passwords wholesale, or keeps ATAK's TAK clients from sending credentials where their package is lifted. The fence on
    // process execution in Gradle scripts refuses some names in a .kts file: those rules are in
    // gradle/class-scan-pinned.txt, read with these and held to the same terms. Every pinned rule has a probe.
    val pinned =
        listOf(
            // Reflection and class loading
            "package java/lang/reflect/",
            "package java/lang/invoke/", // method handles do what reflection does
            "package dalvik/system/",
            "package kotlin/reflect/full/",
            "package kotlin/reflect/jvm/",
            "package sun/misc/",
            "package jdk/internal/",
            "class java/lang/ClassLoader",
            "class java/util/ServiceLoader",
            "method java/lang/Class forName",
            "method java/lang/Class newInstance",
            "method android/app/Fragment instantiate",
            "method androidx/fragment/app/Fragment instantiate",
            "method android/view/LayoutInflater createView",
            "method android/view/LayoutInflater onCreateView",
            "method kotlin/reflect/KClass getMembers",
            "method kotlin/reflect/KDeclarationContainer getMembers",
            "method kotlin/reflect/KClass getConstructors",
            "method kotlin/reflect/ call",
            "method kotlin/reflect/ callBy",
            "package org/apache/commons/lang/reflect/",
            "method org/apache/commons/lang/ClassUtils getClass",
            "class com/atak/plugins/impl/ClassLoaderHelper",
            "class org/acra/util/ReflectionHelper",
            // Another app's code, bytes to native code, native code
            "method android/content/Context createPackageContext", // another app's code, with no ClassLoader in sight
            "package android/renderscript/", // bitcode from a byte array becomes native code
            "method java/lang/System load",
            "method java/lang/System loadLibrary",
            "class com/atakmap/coremap/loader/NativeLoader",
            "method com/partech/pgscmedia/MediaProcessor PGSCMediaInit", // loads native libraries from a folder the caller names
            "method com/partech/pgscmedia/MediaProcessor PGSCMediaInit2",
            // Programs and raw system calls
            "class java/lang/Process",
            "class java/lang/ProcessHandle",
            "class android/system/Os", // Os.execv starts a program from Strings: no Process shows, so the class is refused
            "package libcore/", // what Os calls into: a stand-in for it still reaches the platform's at runtime
            // ATAK's memory
            "method android/os/Debug dumpHprofData",
            // ATAK's stored passwords
            "method com/atakmap/comms/TAKServer getPassword",
            "method com/atakmap/comms/TAKServer getData",
            "method com/atakmap/comms/CommsMapComponent getAllPortsBundle",
            "class com/atakmap/comms/TAKServerSerializer",
            "class com/atakmap/app/preferences/json/JSONPreferenceControl",
            "method com/atakmap/comms/CotService loadCotStreamProperties",
            "method com/atakmap/comms/CotService getConnectionsDir",
            "method com/atakmap/comms/CotService getConnectionConfig",
            // The guards of ATAK's TAK clients, which stay where their package is lifted
            "method com/atakmap/comms/http/ addBasicAuthentication",
            "method com/atakmap/comms/http/ AddBasicAuthentication",
            "method com/atakmap/comms/http/ setGlobalHttpPermissiveMode",
            "method com/atakmap/comms/http/ GetHttpClient",
            "method com/atakmap/comms/http/TakHttpClient get",
            "method com/atakmap/comms/http/TakHttpClient getGZip",
            "method com/atakmap/comms/http/TakHttpClient head",
            "method com/atakmap/comms/http/TakHttpClient2 get",
            "method com/atakmap/comms/http/TakHttpClient2 getGZip",
            "method com/atakmap/comms/http/TakHttpClient2 head",
            "method com/atakmap/comms/SslNetCotPort setSecureServerApiPort",
            "method com/atakmap/comms/SslNetCotPort setUnsecureServerApiPort",
            "method com/atakmap/comms/SslNetCotPort setCertEnrollmentApiPort",
        ) + unspelledRules

    // Every rule as written, words single-spaced: what an exception names.
    val all: Set<String>

    // -Xlambdas=class, -Xsam-conversions=class and -Xstring-concat=inline leave Kotlin no reason for these. Always on.
    private val handleConstants =
        mapOf(15 to "method handle constant", 16 to "method type constant", 17 to "dynamic constant", 18 to "invokedynamic")

    init {
        val sections = mutableListOf<Pair<String, MutableList<String>>>()
        lines.forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("## ")) {
                sections += line to mutableListOf()
                return@forEach
            }
            val rule = line.substringBefore('#').trim().takeIf { it.isNotEmpty() } ?: return@forEach
            val words = rule.split(' ').filter(String::isNotEmpty)
            val section = sections.lastOrNull() ?: error("class-scan-rules.txt: '$rule' is outside a ## section")
            section.second += words.joinToString(" ")
            when {
                !words.all(internalName::matches) -> {
                    error("class-scan-rules.txt: cannot read '$rule'")
                }

                words.size == 2 && words[0] == "package" && words[1].endsWith("/") -> {
                    packages += words[1]
                }

                words.size == 2 && words[0] == "class" -> {
                    classes += words[1]
                }

                words.size == 2 && words[0] == "subtype" -> {
                    subtypes += words[1]
                }

                words.size == 3 && words[0] == "method" && words[1].endsWith("/") -> {
                    sharedSupertypes.firstOrNull { it.startsWith(words[1]) }?.let {
                        error("class-scan-rules.txt: '$rule' would match every call of ${words[2]}: ${words[1]} holds or contains $it")
                    }
                    packageMethods += words[1] to words[2]
                }

                words.size == 3 && words[0] == "method" -> {
                    methods += words[1] to words[2]
                }

                words.size == 3 && words[0] == "field" -> {
                    fields += words[1] to words[2]
                }

                else -> {
                    error("class-scan-rules.txt: cannot read '$rule'")
                }
            }
        }
        check(sections.isNotEmpty()) { "class-scan-rules.txt has no rules" }
        check(unspelledRules.isNotEmpty()) { "class-scan-pinned.txt has no rules" }
        sections.filter { it.second.isEmpty() }.forEach { error("class-scan-rules.txt: section '${it.first}' has no rules") }
        check(
            listOf(packages, classes, subtypes, methods, packageMethods, fields).none {
                it.isEmpty()
            },
        ) { "class-scan-rules.txt lost a rule kind" }
        all = sections.flatMap { it.second }.toSet()
        pinned.filter { it !in all }.forEach { error("class-scan-rules.txt lost the pinned rule '$it'") }
    }

    // A class rule also matches every subtype. A package rule matches by name only: java/lang/Class implements
    // java/lang/reflect/Type. Every rule the name breaks comes back, each with the label of what broke it: the package
    // rules on the name, and the class rule of the name or of any supertype. No rule hides another, so an exception for
    // one never lifts a pinned one beside it.
    private fun forbidden(
        name: String,
        lineage: (String) -> Set<String>,
    ): List<Pair<String, String>> =
        packages.filter { name.startsWith(it) }.map { name to "package $it" } +
            lineage(name).filter { it in classes }.map { (if (it == name) name else "$name (a $it)") to "class $it" }

    // Every method rule on the member: the one that names its owner, and each package-form rule for the owner's package.
    private fun callRules(member: Pair<String, String>): List<String> =
        listOfNotNull("method ${member.first} ${member.second}".takeIf { member in methods }) +
            packageMethods
                .filter { (owner, name) -> member.first.startsWith(owner) && member.second == name }
                .map { "method ${it.first} ${it.second}" }

    private fun fieldRules(member: Pair<String, String>): List<String> =
        listOfNotNull("field ${member.first} ${member.second}".takeIf { member in fields })

    /**
     * Every forbidden reference in [pool], one entry for each rule it breaks (null for the constants no rule names), by
     * label and then rule. A subtype rule judges the class itself: what it extends or implements, however far up.
     */
    fun hits(
        pool: ConstantPool,
        lineage: (String) -> Set<String>,
    ): List<Pair<String, String?>> {
        val hits = linkedSetOf<Pair<String, String?>>()
        lineage(pool.thisClass).filter { it != pool.thisClass && it in subtypes }.forEach {
            hits += "${pool.thisClass} (a $it)" to "subtype $it"
        }
        for (n in pool.indices) {
            when (pool.tag(n)) {
                // Any class used, array forms included.
                7 -> {
                    hits +=
                        pool
                            .className(n)
                            .trimStart('[')
                            .removeSurrounding("L", ";")
                            .let { forbidden(it, lineage) }
                }

                // The JVM resolves a member through its owner's supertypes: Sub.setDefault reaches Authenticator's.
                9, 10, 11 -> {
                    val (owner, name) = pool.member(n)
                    val field = pool.tag(n) == 9
                    for (o in lineage(owner)) {
                        val rules = if (field) fieldRules(o to name) else callRules(o to name)
                        rules.forEach { hits += (if (o == owner) "$owner.$name" else "$owner.$name (in $o)") to it }
                    }
                }

                // The type of every field or method used, even when no class constant names it.
                12 -> {
                    descriptorType.findAll(pool.descriptor(n)).forEach { hits += forbidden(it.groupValues[1], lineage) }
                }

                15, 16, 17, 18 -> {
                    hits += handleConstants.getValue(pool.tag(n)) to null
                }
            }
        }
        return hits.sortedWith(compareBy({ it.first }, { it.second.orEmpty() }))
    }
}

// A plugin's reviewed exceptions to the deny rules, gradle/class-scan-exceptions-<module>.txt: each lets one class, by
// its exact name, reach what one rule denies, nothing else. Nested classes and lambdas are other classes. The file
// fails closed: an exception outside a "## " section (which says why, and where it was reviewed), for a rule the
// deny file does not have, for a pinned rule, or that no scanned class uses, stops the build. invokedynamic and the
// other handle constants have no rule, so nothing lifts them.
class ClassScanExceptions(
    lines: List<String>,
    rules: ClassScanRules,
) {
    private val allowed = mutableSetOf<Pair<String, String>>()
    private val used = mutableSetOf<Pair<String, String>>()
    private val className = Regex("[\\w\$]+(/[\\w\$]+){1,}") // a/b/C: at least one package

    init {
        var section = false
        lines.forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("## ")) {
                section = true
                return@forEach
            }
            val entry = line.substringBefore('#').trim().takeIf { it.isNotEmpty() } ?: return@forEach
            val words = entry.split(' ').filter(String::isNotEmpty)
            check(section) { "class-scan exceptions: '$entry' is outside a ## section that says why" }
            check(words.size >= 4 && words[0] == "allow" && className.matches(words[1])) { "class-scan exceptions: cannot read '$entry'" }
            val rule = words.drop(2).joinToString(" ")
            check(rule in rules.all) { "class-scan exceptions: '$rule' is not a rule in class-scan-rules.txt" }
            check(rule !in rules.pinned) { "class-scan exceptions: the pinned rule '$rule' cannot be lifted" }
            check(allowed.add(words[1] to rule)) { "class-scan exceptions: '$entry' is listed twice" }
        }
    }

    /** Whether [cls] may break [rule]; a use is remembered, so an exception nothing uses can be refused. */
    fun allows(
        cls: String,
        rule: String?,
    ): Boolean = rule != null && (cls to rule).let { it in allowed && used.add(it).let { true } }

    fun unused(): List<String> = (allowed - used).map { "allow ${it.first} ${it.second}" }
}

// What one scanned class is refused for: each reference, by the rule behind it (the rule as written, or OUTSIDE). A
// reference breaks every rule that matches it, so a label can appear once for each rule.
class Verdict(
    val label: String,
    val cls: String?, // null when the class could not be read
    val refusals: List<Pair<String, String>>,
) {
    // Each refusal's label, and its rule in brackets where the label does not already say it.
    fun describe(): String {
        val plain = setOf(OUTSIDE, UNREADABLE)
        return refusals.joinToString { (what, rule) -> if (rule == what || rule in plain) what else "$what [$rule]" }
    }

    companion object {
        const val OUTSIDE = "outside"
        const val UNREADABLE = "unreadable"
    }
}

// core/src/probe/expected.txt: what scanProbes must find in each probe class, exactly, once the probes' exceptions are
// applied: the rules it breaks as written in class-scan-rules.txt, "outside" for a class outside the plugin's package,
// or "pass" for none. One expectation a line: "<class> <rule | outside | pass>". "unprobed <pinned rule> <reason>" excuses
// a pinned rule from needing a probe. The file fails closed: a line for a rule the rules file lacks, one listed twice, a
// "pass" beside another line, or an "unprobed" line for a rule that is not pinned stops the build.
class ProbeExpectations(
    lines: List<String>,
    rules: ClassScanRules,
) {
    /** Each probe class's refusals; empty for a class that must pass. */
    val refusals: Map<String, Set<String>>

    /** The pinned rules no probe can exercise, each with its reason. */
    val unprobed = linkedMapOf<String, String>()

    init {
        val className = Regex("[\\w\$]+(/[\\w\$]+){1,}") // a/b/C: at least one package
        val found = linkedMapOf<String, MutableList<String>>()
        lines.forEach { raw ->
            val entry = raw.substringBefore('#').trim().takeIf { it.isNotEmpty() } ?: return@forEach
            val words = entry.split(' ').filter(String::isNotEmpty)
            if (words[0] == "unprobed") {
                val size = if (words.getOrNull(1) == "method" || words.getOrNull(1) == "field") 3 else 2
                val rule = words.drop(1).take(size).joinToString(" ")
                check(words.size > 1 + size) { "expected.txt: '$entry' has no reason" }
                check(rule in rules.pinned) { "expected.txt: '$rule' is not a pinned rule, so it needs a probe" }
                check(unprobed.put(rule, words.drop(1 + size).joinToString(" ")) == null) { "expected.txt: '$entry' is listed twice" }
                return@forEach
            }
            check(words.size >= 2 && className.matches(words[0])) { "expected.txt: cannot read '$entry'" }
            val what = words.drop(1).joinToString(" ")
            check(
                what == Verdict.OUTSIDE || what == "pass" || what in rules.all,
            ) { "expected.txt: '$what' is not a rule in class-scan-rules.txt" }
            val list = found.getOrPut(words[0]) { mutableListOf() }
            check(what !in list) { "expected.txt: '$entry' is listed twice" }
            list += what
        }
        refusals =
            found.mapValues { (cls, list) ->
                if ("pass" in list) {
                    check(list.size == 1) { "expected.txt: $cls must pass, so it has no other line" }
                    emptySet()
                } else {
                    list.toSet()
                }
            }
    }
}

// J1's hard stop (AGENTS.md): code that runs in ATAK's process may not reach the entry points the rules enumerate.
abstract class ScanClasses : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val rules: RegularFileProperty

    // The pinned rules the build script cannot spell.
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val pinnedRules: RegularFileProperty

    @get:Classpath
    abstract val jars: ListProperty<RegularFile>

    @get:Classpath
    abstract val dirs: ListProperty<Directory>

    // Read only for supertypes, never scanned.
    @get:Classpath
    abstract val classpath: ConfigurableFileCollection

    // Supertypes also resolve from the JDK that runs the build (jrt:/): a JDK change reruns the scan.
    @get:Input
    val javaVersion: String = System.getProperty("java.version")

    @get:Input
    val javaVendor: String = System.getProperty("java.vendor")

    @get:OutputFile
    abstract val report: RegularFileProperty

    // The plugin's namespace. Every scanned class must sit under it, and its generated R classes stay out of the surface.
    // The scan reads every class it finds as the plugin's own, so a class under any other name, a stand-in for one of the
    // platform's or ATAK's, would lend its own supertypes to the rules and leave its calls out of the surface lock, while
    // at runtime ATAK's class of that name wins (its loader asks its parent first) and the call reaches the real one.
    // ATAK's classes are not all on any classpath, so no list of their names can be complete: only the plugin's own
    // package is allowed, and the plugin bundles no library.
    @get:Input
    abstract val namespace: Property<String>

    @get:OutputFile
    abstract val surface: RegularFileProperty

    // scanProbes: what each probe class must be refused for, exactly (ProbeExpectations). Only that task sets it: the
    // scan then judges the probes against it instead of failing on them.
    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val expected: RegularFileProperty

    // The module's reviewed exceptions (ClassScanExceptions); none when the file does not exist.
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val exceptions: ConfigurableFileCollection

    @TaskAction
    fun scan() {
        val out = report.get().asFile
        out.delete() // a failed run never leaves the last run's clean report behind
        val file = rules.get().asFile
        if (!file.isFile) throw GradleException("$file is missing")
        val pinned = pinnedRules.get().asFile
        if (!pinned.isFile) throw GradleException("$pinned is missing")
        val rules = ClassScanRules(file.readLines(), pinned.readLines())
        val exemptions =
            ClassScanExceptions(
                exceptions.files
                    .filter { it.isFile }
                    .also { check(it.size <= 1) { "more than one class-scan exceptions file: $it" } }
                    .flatMap { it.readLines() },
                rules,
            )
        val read = mutableListOf<Pair<String, Result<ConstantPool>>>()

        fun record(
            label: String,
            open: () -> InputStream,
        ) {
            read += label to runCatching { open().use(::ConstantPool) }
        }

        val home = namespace.get().replace('.', '/') + "/"
        val probing = expected.isPresent

        // AGP dexes every file whose name ends in .class, in any case: match the same way.
        fun isClass(name: String) = name.endsWith(".class", ignoreCase = true)
        dirs.get().map { it.asFile }.filter { it.isDirectory }.forEach { root ->
            root.walk().filter { it.isFile && isClass(it.name) }.forEach { f ->
                record(f.relativeTo(root).invariantSeparatorsPath) { f.inputStream() }
            }
        }
        jars.get().map { it.asFile }.forEach { jar ->
            ZipFile(jar).use { zip ->
                zip.entries().asSequence().filter { !it.isDirectory && isClass(it.name) }.forEach { entry ->
                    record("${jar.name}!${entry.name}") { zip.getInputStream(entry) }
                }
            }
        }
        // Every class is read before any is judged: the rules match through the scanned classes' supertypes too.
        val pools = read.mapNotNull { it.second.getOrNull() }
        val exempted = mutableMapOf<String, Set<String>>()
        val results =
            Hierarchy(pools, classpath.files)
                .use { hierarchy ->
                    read.map { (label, pool) ->
                        try {
                            val cls = pool.getOrThrow().thisClass
                            // An exception lifts the reference that breaks its own rule; what else the reference breaks stays.
                            val (waived, left) =
                                rules.hits(pool.getOrThrow(), hierarchy::lineage).partition { exemptions.allows(cls, it.second) }
                            if (waived.isNotEmpty()) exempted[label] = waived.mapTo(sortedSetOf()) { "${it.first} by '${it.second}'" }
                            val refusals = left.map { it.first to (it.second ?: it.first) }.toMutableList()
                            // No rule names this, so no exception lifts it. module-info is a descriptor, not a class.
                            if (cls != "module-info" && !cls.startsWith(home)) {
                                refusals += "$cls is outside $home: a stand-in for a platform or ATAK class" to Verdict.OUTSIDE
                            }
                            Verdict(label, cls, refusals)
                        } catch (e: Exception) {
                            // A probe the scan cannot judge is a scanner fault, not a refusal.
                            if (probing) throw GradleException("Cannot scan probe $label", e)
                            Verdict(label, null, listOf("unreadable ($e)" to Verdict.UNREADABLE)) // a class the scan cannot read is refused
                        }
                    }
                }.sortedBy { it.label }
        val failed = results.filter { it.refusals.isNotEmpty() }
        out.writeText(
            results.joinToString("") { verdict ->
                val note = exempted[verdict.label]?.let { " (exempted: ${it.joinToString()})" }.orEmpty()
                "${verdict.label}: ${verdict.describe().ifEmpty { "ok" }}$note\n"
            } +
                "${results.size} classes, ${failed.size} with forbidden references, ${exempted.size} with exceptions\n",
        )
        val own = pools.map { it.thisClass }.toSet()
        val generated = Regex(Regex.escape(home.removeSuffix("/")) + "/R(\\$.*)?")
        surface.get().asFile.writeText(
            pools
                .flatMapTo(sortedSetOf()) { pool -> pool.surface { it in own || generated.matches(it) } }
                .joinToString("") { "$it\n" },
        )
        if (results.isEmpty()) throw GradleException("No classes to scan: the scan's inputs are wired wrong")
        exemptions.unused().takeIf { it.isNotEmpty() }?.let {
            throw GradleException("Exceptions no scanned class uses; remove them:\n" + it.joinToString("\n") { e -> "  $e" })
        }
        if (probing) {
            val expectations = ProbeExpectations(expected.get().asFile.readLines(), rules)
            val wrong = mutableListOf<String>()
            for (verdict in results) {
                val found = verdict.refusals.map { it.second }.toSet()
                val want = expectations.refusals[verdict.cls]
                when {
                    want == null -> {
                        wrong +=
                            "${verdict.label}: no line in expected.txt, refused for ${found.joinToString().ifEmpty { "nothing" }}"
                    }

                    found != want -> {
                        wrong +=
                            "${verdict.label}: expected ${want.joinToString().ifEmpty { "pass" }}, " +
                            "missing ${(want - found).joinToString().ifEmpty { "nothing" }}, " +
                            "unexpected ${(found - want).joinToString().ifEmpty { "nothing" }}"
                    }
                }
            }
            val covered =
                expectations.refusals.values
                    .flatten()
                    .toSet()
            rules.pinned.filter { it !in covered && it !in expectations.unprobed }.forEach { wrong += "the pinned rule '$it' has no probe" }
            expectations.unprobed.keys
                .filter { it in covered }
                .forEach { wrong += "'$it' is unprobed in expected.txt, but has a probe" }
            val scanned = results.mapNotNull { it.cls }.toSet()
            (expectations.refusals.keys - scanned).forEach { wrong += "$it: a line in expected.txt, but no such class was scanned" }
            if (wrong.isNotEmpty()) {
                throw GradleException(
                    "The scan judged these probes wrongly (core/src/probe/expected.txt, gradle/class-scan-rules.txt and the probes' " +
                        "exceptions):\n" + wrong.joinToString("\n") { "  $it" },
                )
            }
            return
        }
        if (failed.isNotEmpty()) {
            throw GradleException(
                "Forbidden references (gradle/class-scan-rules.txt):\n" +
                    failed.joinToString("\n") { verdict -> "  ${verdict.label}: ${verdict.describe()}" },
            )
        }
    }
}

// J1's reviewed guard (AGENTS.md): the external surface a scan computed must match gradle/class-surface-<module>.txt
// exactly. It never writes the file: writeClassSurface does, and review reads the diff.
abstract class CheckClassSurface : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val surface: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val lock: RegularFileProperty

    @TaskAction
    fun compare() {
        val computed = surface.get().asFile.readText()
        val locked = lock.get().asFile.readText()
        if (computed == locked) return
        val now = computed.lines().filter(String::isNotEmpty).toSet()
        val then = locked.lines().filter(String::isNotEmpty).toSet()
        val diff = (now - then).map { "+$it" } + (then - now).map { "-$it" }
        throw GradleException(
            "${lock.get().asFile.name} does not match the compiled classes. Run ./gradlew writeClassSurface and " +
                "review the diff:\n" +
                diff.ifEmpty { listOf("(the same lines: sorted, unique, one per line)") }.joinToString("\n") { "  $it" },
        )
    }
}

abstract class WriteClassSurface : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val surface: RegularFileProperty

    @get:Internal
    abstract val lock: RegularFileProperty

    @TaskAction
    fun write() = lock.get().asFile.writeText(surface.get().asFile.readText())
}

// Each module scans exactly the classes that run in ATAK: :core its jar, resources included, as :app receives it (the
// SDK-free job runs that), and :app every variant's dexed classes. Test classes are never scanned. The surface lock
// covers :core and :app's civRelease. All of it hangs off check.
subprojects {
    val lock = rootProject.layout.projectDirectory.file("gradle/class-surface-${project.name}.txt")
    tasks.withType<ScanClasses>().configureEach {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Scans the classes that run in ATAK for forbidden references."
        rules = rootProject.layout.projectDirectory.file("gradle/class-scan-rules.txt")
        pinnedRules = rootProject.layout.projectDirectory.file("gradle/class-scan-pinned.txt")
        report = project.layout.buildDirectory.file("reports/class-scan/$name.txt")
        surface = project.layout.buildDirectory.file("reports/class-surface/$name.txt")
        namespace.convention(pluginNamespace)
        exceptions.from(rootProject.layout.projectDirectory.file("gradle/class-scan-exceptions-${project.name}.txt"))
    }
    tasks.withType<CheckClassSurface>().configureEach {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Checks the external classes and members the classes that run in ATAK use against ${lock.asFile.name}."
        this.lock = lock
    }
    tasks.withType<WriteClassSurface>().configureEach {
        description = "Rewrites ${lock.asFile.name} from the compiled classes, for review."
        this.lock = lock
    }
    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        val scan =
            tasks.register<ScanClasses>("scanClasses") {
                jars.add(tasks.named<Jar>("jar").flatMap { it.archiveFile })
                classpath.from(configurations.named("compileClasspath"))
            }
        val checkSurface = tasks.register<CheckClassSurface>("checkClassSurface") { surface = scan.flatMap { it.surface } }
        tasks.register<WriteClassSurface>("writeClassSurface") { surface = scan.flatMap { it.surface } }
        tasks.named("check") { dependsOn(scan, checkSurface) }
        // The scanner itself: the same scan over :core's probe classes must judge each one as expected.txt says.
        extensions.getByType<SourceSetContainer>().matching { it.name == "probe" }.configureEach {
            val probes =
                tasks.register<ScanClasses>("scanProbes") {
                    description = "Checks that the scan judges every probe class as core/src/probe/expected.txt says."
                    dirs.add(tasks.named<KotlinJvmCompile>(getCompileTaskName("kotlin")).flatMap { it.destinationDirectory })
                    classpath.from(configurations.named(compileClasspathConfigurationName))
                    expected = project.file("src/probe/expected.txt")
                    exceptions.setFrom(project.file("src/probe/class-scan-exceptions.txt"))
                }
            tasks.named("check") { dependsOn(probes) }
        }
    }
    pluginManager.withPlugin("com.android.application") {
        val all =
            tasks.register("scanClasses") {
                group = LifecycleBasePlugin.VERIFICATION_GROUP
                description = "Scans every variant's classes that run in ATAK for forbidden references."
            }
        val checkSurface = tasks.register<CheckClassSurface>("checkClassSurface")
        val writeSurface = tasks.register<WriteClassSurface>("writeClassSurface")
        tasks.named("check") { dependsOn(all, checkSurface) }
        val components = extensions.getByType<ApplicationAndroidComponentsExtension>()
        components.onVariants { variant ->
            val scan =
                tasks.register<ScanClasses>("scan${variant.name.replaceFirstChar { it.uppercase() }}Classes") {
                    namespace = variant.namespace
                    classpath.from(variant.compileClasspath, components.sdkComponents.bootClasspath)
                }
            // What gets dexed: the module, :core and any bundled library; ATAK's main.jar stays compileOnly.
            variant.artifacts
                .forScope(ScopedArtifacts.Scope.ALL)
                .use(scan)
                .toGet(ScopedArtifact.CLASSES, ScanClasses::jars, ScanClasses::dirs)
            all.configure { dependsOn(scan) }
            // The variant TAK.gov's Third-Party Pipeline (TPP) builds; without it, the surface tasks have no input and fail.
            if (variant.name == "civRelease") {
                checkSurface.configure { surface = scan.flatMap { it.surface } }
                writeSurface.configure { surface = scan.flatMap { it.surface } }
            }
        }
    }
}

// gradle/atak-lines.txt is the one list of the ATAK lines ODMain ships (MAINTAINING.md, ATAK lines). The records
// each line needs elsewhere follow it: its trust lines for TPP's devkit build, and its main.jar's sweep into the deny
// rules. A line added without them, or retired with them left behind, fails here, without the SDK.
val checkAtakLines by tasks.registering {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Checks that each ATAK line in gradle/atak-lines.txt, and only those, has its trust lines and sweep record."
    val table = layout.projectDirectory.file("gradle/atak-lines.txt").asFile
    val metadata = layout.projectDirectory.file("gradle/verification-metadata.xml").asFile
    val rules = layout.projectDirectory.file("gradle/class-scan-rules.txt").asFile
    val properties = layout.projectDirectory.file("gradle.properties").asFile
    listOf(table, metadata, rules, properties).forEach { inputs.file(it) }
    doLast {
        val problems = mutableListOf<String>()
        val hex = Regex("[0-9a-f]{64}")
        val rows =
            table
                .readLines()
                .map { it.substringBefore('#').trim() }
                .filter { it.isNotEmpty() }
                .map { row -> row.split(' ', '\t').filter(String::isNotEmpty) }
                .filter { row ->
                    val ok =
                        row.size == 5 &&
                            Regex("[0-9]{1,4}\\.[0-9]{1,4}").matches(row[0]) &&
                            Regex(Regex.escape(row[0]) + "\\.0\\.[0-9]{1,6}").matches(row[1]) &&
                            hex.matches(row[2]) &&
                            Regex("[0-9]{1,4}\\.[0-9]{1,4}\\.[0-9]{1,4}").matches(row[3]) &&
                            hex.matches(row[4])
                    if (!ok) problems += "gradle/atak-lines.txt: cannot read '${row.joinToString(" ")}'"
                    ok
                }
        val lines = rows.map { it[0] }
        val order = lines.map { line -> line.split('.').let { it[0].toInt() * 1000 + it[1].toInt() } }
        if (lines.isEmpty()) problems += "gradle/atak-lines.txt lists no line"
        if (order != order.sorted().distinct()) problems += "gradle/atak-lines.txt: list each line once, oldest first"
        val atakVersion =
            java.util
                .Properties()
                .apply { properties.reader().use(::load) }
                .getProperty("atakVersion")
        if (atakVersion !in lines.map { "$it.0" }) {
            problems += "gradle.properties: atakVersion $atakVersion is not a line in gradle/atak-lines.txt"
        }

        // takdev and the SDK come from the TAK repo in TPP's devkit build: trusted per line, never beyond the lines.
        val xml = metadata.readText()
        mapOf("atak-connected-test" to rows.map { it[1] }.toSet(), "atak-gradle-takdev" to rows.map { it[3] }.toSet())
            .forEach { (name, want) ->
                val have = Regex("""name="$name" version="([0-9.]+)"/>""").findAll(xml).map { it.groupValues[1] }.toSet()
                (want - have).forEach { problems += "gradle/verification-metadata.xml: no trust line for $name $it" }
                (have - want).forEach { problems += "gradle/verification-metadata.xml: $name $it is trusted, but no line uses it" }
            }
        val artifacts =
            listOf("common" to "api", "common" to "javadoc") +
                listOf("odk", "release", "sdk").flatMap { group -> listOf("apk", "coreRules", "mapping").map { group to it } } +
                listOf("release" to "keystore")
        for (line in lines) {
            val version = line.replace(".", "\\.") + """\.0\.[0-9]+([.-].*)?"""
            for ((group, name) in artifacts) {
                val trust = """<trust group="com\.atakmap\.app\.civ\.$group" name="$name" version="$version" regex="true"/>"""
                if (trust !in xml) problems += "gradle/verification-metadata.xml: no trust line for ATAK $line's $group $name"
            }
        }
        Regex("""version="([0-9]+)\\\.([0-9]+)\\\.0\\\.""")
            .findAll(xml)
            .map { "${it.groupValues[1]}.${it.groupValues[2]}" }
            .toSet()
            .minus(lines.toSet())
            .forEach { problems += "gradle/verification-metadata.xml: trust lines for ATAK $it, which gradle/atak-lines.txt does not list" }

        // Each shipped line's main.jar is swept into the deny rules, and the record names that main.jar.
        val swept =
            Regex("""^# Swept: ATAK ([0-9]+\.[0-9]+), main\.jar ([0-9.]+),""", RegexOption.MULTILINE)
                .findAll(rules.readText())
                .associate { it.groupValues[1] to it.groupValues[2] }
        for (row in rows) {
            if (swept[row[0]] != row[1]) problems += "gradle/class-scan-rules.txt: no sweep record for ATAK ${row[0]}, main.jar ${row[1]}"
        }
        (swept.keys - lines.toSet()).forEach {
            problems += "gradle/class-scan-rules.txt: a sweep record for ATAK $it, which is not shipped"
        }

        if (problems.isNotEmpty()) throw GradleException("ATAK lines (MAINTAINING.md):\n" + problems.joinToString("\n") { "  $it" })
    }
}
tasks.check { dependsOn(checkAtakLines) }

val ktlint by configurations.creating
dependencies {
    ktlint(libs.ktlint.cli) {
        attributes { attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL)) }
    }
}
val ktlintPatterns = listOf("**/src/**/*.kt", "**/*.kts", "!**/build/**", "!.gradle-home/**")
val ktlintCheck by tasks.registering(JavaExec::class) {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Checks Kotlin style."
    classpath = ktlint // a hash-verified Maven artifact, not a downloaded script
    mainClass = "com.pinterest.ktlint.Main"
    args(ktlintPatterns)
}
tasks.check { dependsOn(ktlintCheck) }
tasks.register<JavaExec>("ktlintFormat") {
    description = "Fixes Kotlin style."
    classpath = ktlint
    mainClass = "com.pinterest.ktlint.Main"
    args(listOf("--format") + ktlintPatterns)
}
