import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
}

// Il codice comune di Brotify per telefono (android) e PC (jvm), fase 1 del piano in tasks/app PC 2026-11-26.md.
// Con soli bersagli JVM (Android e desktop) il commonMain può usare le classi Java e i moduli JVM puri come `sorgenti`
// (provato il 26/11). Bytecode Java 17 come il resto dell'app.
kotlin {
    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
    android {
        namespace = "it.fonoteca.comune"
        compileSdk = 36
        minSdk = 26
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
}
