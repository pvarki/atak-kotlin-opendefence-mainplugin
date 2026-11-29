import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.kotlin.jvm)
    jacoco
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

// Code the deny scan is checked against, one file per family: scanProbes (root build.gradle.kts) holds each class to the
// refusals src/probe/expected.txt lists for it. Compiled like main, but never on main's classpath, in the jar or in :app.
val probe = sourceSets.create("probe")

listOf("compileKotlin", "compileProbeKotlin").forEach {
    tasks.named<KotlinCompile>(it) {
        // Link against JDK 17's API, whatever newer JDK runs the build.
        compilerOptions.freeCompilerArgs.add("-Xjdk-release=17")
    }
}

dependencies {
    compileOnly(libs.kotlin.stdlib) // ATAK provides it at runtime
    testImplementation(libs.kotlin.test.junit)
    probe.compileOnlyConfigurationName(libs.kotlin.stdlib)
}

// The tests read the fixtures in contract/, so a change to them runs the tests again. They run in one locale, so a
// machine whose own writes other digits (fa-IR, ar-EG) fails none of them falsely.
tasks.test {
    inputs.dir(rootProject.file("contract/inbox"))
    inputs.dir(rootProject.file("contract/feed-change"))
    systemProperty("user.language", "en")
    systemProperty("user.country", "US")
}

tasks.jacocoTestCoverageVerification {
    setOnlyIf { true } // no test run means 0% coverage, not a skipped check
    violationRules {
        rule {
            limit {
                counter = "INSTRUCTION"
                minimum = "0.75".toBigDecimal()
            }
            limit {
                counter = "BRANCH"
                minimum = "0.75".toBigDecimal()
            }
        }
    }
}
tasks.check { dependsOn(tasks.jacocoTestCoverageVerification) }
