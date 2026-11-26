plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Il suono di Brotify (effetti e dissolvenza) in Kotlin puro: lo usano il telefono (dentro Media3) e il PC (con FFmpeg).
// Bytecode Java 17 come `sorgenti`: finisce anche dentro l'app Android.
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    testImplementation(libs.junit)
}

tasks.test {
    testLogging { events("passed", "failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
