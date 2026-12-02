plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

// Brotify per il PC (Windows). Fase 0: il motore del suono (FFmpeg separato + effetti comuni + Java Sound) e il
// programma di prova `ProvaSuono`. Gira solo sul PC: Java 21 come il JDK che verrà incluso nell'installatore.
java { sourceCompatibility = JavaVersion.VERSION_21; targetCompatibility = JavaVersion.VERSION_21 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21) } }

dependencies {
    implementation(project(":sorgenti"))
    implementation(project(":suono"))
    implementation(project(":comune"))
    implementation(libs.newpipe.extractor) // solo per lo strumento di misura MisuraAperture
    implementation(libs.kotlinx.coroutines.core)
    // Solo i file di Windows (ffmpeg.exe e le sue DLL), senza la parte Java di JavaCPP: si estraggono al primo avvio.
    runtimeOnly(variantOf(libs.ffmpeg.bytedeco) { classifier("windows-x86_64") }) { isTransitive = false }
    testImplementation(libs.junit)
}

// I gusci org.jetbrains.compose.runtime per desktop sono jar vuoti; con la 1.13.0 stabile hanno lo stesso nome dei jar
// androidx che portano il codice (runtime-desktop-1.13.0.jar) e due file uguali in lib/ fanno fallire installDist.
configurations.runtimeClasspath {
    exclude(group = "org.jetbrains.compose.runtime", module = "runtime-desktop")
    exclude(group = "org.jetbrains.compose.runtime", module = "runtime-saveable-desktop")
}

application { mainClass.set(providers.gradleProperty("principaleBrotify").getOrElse("it.fonoteca.pc.suono.ProvaSuonoKt")) }

tasks.test {
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
