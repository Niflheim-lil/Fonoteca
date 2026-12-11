plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

// Bytecode Java 17: lo stesso modulo finira' dentro l'app Android
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(libs.newpipe.extractor)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
}

tasks.test {
    // I test contro YouTube e SoundCloud veri si lanciano solo a richiesta: -Pdalvivo
    if (!project.hasProperty("dalvivo")) exclude("**/*DalVivo*")
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

// La chiave di Genius (ricerca dalle parole dei testi, 11/12): mai nel codice, che è pubblico. Su GitHub dal segreto
// GENIUS_TOKEN, in locale dal file _chiavi/genius.txt nella cartella che contiene il progetto (Musica personale). Senza
// chiave la ricerca nei testi non c'è: Genius.disponibile è falso e non si chiede niente.
val chiaveGenius: Provider<String> = providers.environmentVariable("GENIUS_TOKEN")
    .orElse(providers.fileContents(rootProject.layout.projectDirectory.file("../_chiavi/genius.txt")).asText)
    .map { it.trim() }
    .orElse("")
val sorgenteChiaveGenius = tasks.register("chiaveGenius") {
    val cartella = layout.buildDirectory.dir("generated/chiave")
    val chiave = chiaveGenius
    inputs.property("chiave", chiave)
    outputs.dir(cartella)
    doLast {
        val k = chiave.get().filter { it.isLetterOrDigit() || it == '-' || it == '_' }
        cartella.get().file("it/fonoteca/sorgenti/ChiaveGenius.kt").asFile.apply {
            parentFile.mkdirs()
            writeText("package it.fonoteca.sorgenti\n\n/** Generato dalla build (sorgenti/build.gradle.kts): non si modifica a mano. */\ninternal object ChiaveGenius { const val VALORE = \"$k\" }\n")
        }
    }
}
kotlin.sourceSets.main { kotlin.srcDir(sorgenteChiaveGenius) }
