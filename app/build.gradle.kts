import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// La chiave di firma vive in keystore\ (fuori dal controllo di versione). Su GitHub arriva dai segreti.
val firma = Properties().apply {
    val f = rootProject.file("keystore/firma.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun valoreFirma(chiave: String, ambiente: String): String? =
    firma.getProperty(chiave) ?: System.getenv(ambiente)

android {
    namespace = "it.fonoteca"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "it.fonoteca"
        minSdk = 26
        targetSdk = 36
        versionCode = (System.getenv("FONOTECA_VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("FONOTECA_VERSION_NAME") ?: "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Dove l'app legge l'ultimo rilascio (GitHub Releases, compito 24). Vuoto = controllo spento.
        buildConfigField("String", "AGGIORNAMENTI_URL", "\"${System.getenv("FONOTECA_AGGIORNAMENTI_URL") ?: ""}\"")
        // Telefono e PC: porta fissa 47123 e codice fisso dell'abbinamento, solo con l'interruttore di prova. Nel rilascio
        // è falso e R8 toglie tutto il codice che ne dipende.
        buildConfigField("boolean", "ALLINEAMENTO_PROVA", "false")
    }

    signingConfigs {
        create("fonoteca") {
            val percorso = valoreFirma("storeFile", "FONOTECA_KEYSTORE")
            if (percorso != null) {
                storeFile = rootProject.file(percorso)
                storePassword = valoreFirma("storePassword", "FONOTECA_KEYSTORE_PASSWORD")
                keyAlias = valoreFirma("keyAlias", "FONOTECA_KEY_ALIAS")
                keyPassword = valoreFirma("keyPassword", "FONOTECA_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".prova"
            versionNameSuffix = "-prova"
            // Nella versione di prova gli aggiornamenti si provano con un finto rilascio servito dal PC (adb reverse).
            buildConfigField("String", "AGGIORNAMENTI_URL", "\"http://127.0.0.1:8099/latest.json\"")
            buildConfigField("boolean", "ALLINEAMENTO_PROVA", "true")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("fonoteca").takeIf { it.storeFile != null }
        }
        // Come il rilascio (R8, niente controlli di debug) ma installabile accanto e con il comando per riempire
        // il database di dati finti (src/misura). Serve solo per misurare velocità e memoria: mai distribuita.
        create("misura") {
            initWith(getByName("release"))
            applicationIdSuffix = ".misura"
            versionNameSuffix = "-misura"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            buildConfigField("boolean", "ALLINEAMENTO_PROVA", "true")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures { compose = true; buildConfig = true }

    // Le prove sul PC del telefono che risponde (allineamento) passano dal registro di Android: lì non scrive niente.
    testOptions { unitTests.isReturnDefaultValues = true }

    // NewApi (funzioni di Android più nuove di minSdk usate senza controllo della versione) ferma la build di
    // rilascio: lintVitalRelease, che parte con assembleRelease, guarda solo i difetti "fatal". Senza questa riga il
    // 27/11 è uscito context.mainExecutor (Android 9) chiamato all'avvio: su Android 8 l'app non si apriva.
    lint {
        fatal += "NewApi"
        checkDependencies = true
    }

    packaging {
        resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
        // I testi dei certificati X.509 di Bouncy Castle (circa 15 KB): l'allineamento usa solo l'API leggera.
        resources.excludes += "org/bouncycastle/x509/CertPathReviewerMessages*.properties"
    }
}

// Nome dell'APK di rilascio: brotify-<versione>.apk (l'app si chiama Brotify dal 26/11; il nome interno resta it.fonoteca)
androidComponents {
    onVariants(selector().withBuildType("release")) { variante ->
        variante.outputs.forEach { uscita ->
            (uscita as? com.android.build.api.variant.impl.VariantOutputImpl)
                ?.outputFileName?.set("brotify-${uscita.versionName.get()}.apk")
        }
    }
    // Il database sta nel modulo comune con i suoi schemi: le prove di migrazione (MigrationTestHelper) li leggono
    // dagli asset delle prove, dove prima li metteva il plugin Room applicato qui.
    onVariants { v -> v.androidTest?.sources?.assets?.addStaticSourceDirectory(rootProject.file("comune/schemas").path) }
}

dependencies {
    implementation(project(":sorgenti"))
    implementation(project(":suono"))
    implementation(project(":comune"))
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    // Il foundation di Compose Multiplatform del modulo comune chiede graphics-shapes 1.1.0: nell'APK resta la 1.0.1 di
    // foundation 1.13.0 e material3 1.5.0 del BOM, come prima del modulo comune.
    constraints { implementation("androidx.graphics:graphics-shapes") { version { strictly("1.0.1") } } }

    implementation(libs.room.runtime)
    implementation(libs.datastore.preferences)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.work.runtime)
    implementation(libs.reorderable)
    implementation(libs.coil.okhttp)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
