import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// Schema del database esportato a ogni versione, in una sola copia: serve alle migrazioni automatiche (i dati non si
// perdono mai) e alle prove di migrazione dell'app, che lo ricevono negli asset di androidTest.
room { schemaDirectory("$projectDir/schemas") }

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
        // Le risorse Android del comune (i caratteri in res/font) e la classe it.fonoteca.comune.R.
        androidResources { enable = true }
    }
    sourceSets {
        // api e non implementation: i tipi di Compose (Shape, ImageVector...) stanno nelle firme pubbliche del comune.
        commonMain.dependencies {
            api(libs.cmp.runtime)
            api(libs.cmp.foundation)
            api(libs.cmp.ui)
            api(libs.cmp.material3)
            // Il database (FonotecaDb, entità, DAO) sta nelle firme pubbliche, con Brano di sorgenti e i Flow.
            api(project(":sorgenti"))
            // Bande, preset e timer di spegnimento per le pagine Audio e Timer: come sorgenti, un modulo JVM puro.
            implementation(project(":suono"))
            // Le Informazioni delle Impostazioni leggono Rete.vigile, che è un Interceptor di OkHttp: la stessa
            // okhttp 5.5.1 che sorgenti e l'app hanno già, solo perché il compilatore veda il tipo.
            implementation(libs.okhttp)
            api(libs.room.runtime)
            api(libs.kotlinx.coroutines.core)
            // Preferenze riceve un DataStore<Preferences>: il tipo sta nella firma pubblica.
            api(libs.datastore.preferences.core)
            implementation(libs.kotlinx.serialization.json)
            // Le copertine (Copertina in Schermate.kt): la stessa Coil 3.6.3 dell'app.
            implementation(libs.coil.compose)
            // Il riordino trascinando della playlist propria (Libreria.kt): la stessa reorderable 3.1.0 dell'app.
            implementation(libs.reorderable)
            // Il ViewModel di Cerca (la ricerca resta cambiando scheda) e collectAsStateWithLifecycle: lo stesso
            // androidx.lifecycle 2.11.1 dell'app, che ha anche la variante per il PC.
            implementation(libs.lifecycle.viewmodel.compose)
            implementation(libs.lifecycle.runtime.compose)
            // L'allineamento fra telefono e PC (pacchetto allineamento): J-PAKE, ECDH e HKDF dall'API leggera di Bouncy
            // Castle, stesso codice sui due lati; nessun provider registrato. AES-GCM e HMAC restano della piattaforma.
            implementation(libs.bouncycastle.bcprov)
        }
        androidMain.dependencies {
            // Il delegato preferencesDataStore, che sul telefono tiene un solo DataStore delle impostazioni per processo.
            implementation(libs.datastore.preferences)
            // Il BackHandler del gesto indietro (GestoIndietro.android.kt): la stessa activity-compose 1.13.0 dell'app.
            implementation(libs.activity.compose)
        }
        // I caratteri restano in un solo originale: sul PC la stessa cartella res entra nel jar (font/<nome>.ttf).
        jvmMain { resources.srcDir("src/androidMain/res") }
        jvmMain.dependencies {
            // Lo SQLite incluso solo sul PC: sul telefono Room resta sullo SQLite di sistema.
            implementation(libs.sqlite.bundled)
            // Le copertine dalla rete per Coil sul PC (sul telefono le dà già l'app, con lo stesso modulo).
            implementation(libs.coil.okhttp)
            // Dispatchers.Main sul PC (Swing): Coil carica le immagini su Dispatchers.Main.immediate e il ViewModel di
            // Cerca lavora in viewModelScope.
            implementation(libs.kotlinx.coroutines.swing)
            // Il gesto indietro sul PC (GestoIndietro.jvm.kt, il tasto Esc): solo qui, sul telefono c'è activity-compose.
            implementation(libs.navigationevent.compose)
        }
        jvmTest.dependencies {
            implementation(libs.junit)
            implementation(libs.kotlinx.coroutines.test)
            // MigrationTestHelper per il PC: le migrazioni del database provate sugli schemi esportati in schemas/.
            implementation(libs.room.testing)
        }
    }
}

dependencies {
    add("kspAndroid", libs.room.compiler)
    add("kspJvm", libs.room.compiler)
}

tasks.named<Test>("jvmTest") {
    testLogging { events("passed", "failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    // Le prove che si accendono solo a mano: -PdbVero=<cartella con fonoteca.db> (il database vero dell'emulatore,
    // mai nel repository) e -Pmisura=1 (tempi con e senza inneschi, lunga).
    systemProperty("brotify.schemi", "$projectDir/schemas")
    providers.gradleProperty("dbVero").orNull?.let { systemProperty("brotify.dbVero", it) }
    providers.gradleProperty("misura").orNull?.let { systemProperty("brotify.misura", it) }
}
