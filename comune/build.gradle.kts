import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.compose)
}

// Il codice comune di Brotify per telefono (android) e PC (jvm), fase 1 del piano in tasks/fase 1 piano.md.
// Con soli bersagli JVM (Android e desktop) il commonMain può usare le classi Java e i moduli JVM puri come `sorgenti`
// (provato il 26/11). Bytecode Java 17 come il resto dell'app.
// Compose arriva da Compose Multiplatform, con lo stesso compilatore Compose dell'app (opzioni predefinite): sul
// telefono le sue varianti Android sono gusci senza codice che portano le librerie androidx, e nell'APK restano le
// versioni del BOM dell'app (graphics-shapes con il vincolo in app/build.gradle.kts).
kotlin {
    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
    android {
        namespace = "it.fonoteca.comune"
        compileSdk {
            version = release(37) { minorApiLevel = 2 }
        }
        minSdk = 26
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    sourceSets {
        // api e non implementation: i tipi di Compose (Shape, ImageVector...) stanno nelle firme pubbliche del comune.
        commonMain.dependencies {
            api(libs.cmp.runtime)
            api(libs.cmp.foundation)
            api(libs.cmp.ui)
        }
        jvmTest.dependencies { implementation(libs.junit) }
    }
}

tasks.named<Test>("jvmTest") {
    testLogging { events("passed", "failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
