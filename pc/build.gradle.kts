plugins {
    alias(libs.plugins.kotlin.jvm)
    // Le funzioni @Composable della finestra: Compose per desktop arriva già da :comune (ui-desktop con Skiko).
    alias(libs.plugins.kotlin.compose)
    application
}

// Brotify per il PC (Windows): la finestra con le schermate del modulo comune (fase 2) e il motore del suono (FFmpeg
// separato + effetti comuni + Java Sound) con il programma di prova `ProvaSuono`. Gira solo sul PC: Java 21 come il
// JDK che verrà incluso nell'installatore.
java { sourceCompatibility = JavaVersion.VERSION_21; targetCompatibility = JavaVersion.VERSION_21 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21) } }

// Lo strumento delle foto della finestra (`gradlew :pc:scatti`): servizi finti, nessuna rete, fuori da :pc:test.
// Le prove di :pc:test usano gli stessi servizi finti.
val scatti: SourceSet = sourceSets.create("scatti") {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
    // Database di prova e Home salvata del modulo comune: gli stessi file delle prove JVM del comune.
    resources.srcDir(project(":comune").layout.projectDirectory.dir("src/jvmTest/resources"))
    resources.include("fonoteca.db", "fonoteca.db-wal", "fonoteca.db-shm", "home.json")
}
configurations[scatti.implementationConfigurationName].extendsFrom(configurations.implementation.get())
configurations[scatti.runtimeOnlyConfigurationName].extendsFrom(configurations.runtimeOnly.get())
// Le prove compilano sopra lo strumento delle foto: le sue dipendenze sono anche le loro, dichiarate in un posto solo.
sourceSets.test {
    compileClasspath += scatti.output
    runtimeClasspath += scatti.output
}
configurations.testImplementation.get().extendsFrom(configurations[scatti.implementationConfigurationName])

// La prova di accesso a YouTube Music (fase 3, X1): lo strumento ProvaAccesso e la strada B (finestra WebView2 con SWT).
// Un insieme di sorgenti a parte, così SWT non entra nel pacchetto di Brotify (installDist) finché la prova non sceglie
// la strada B. Le prove lo compilano e lo vedono: la lettura del canale della finestra B si prova lì.
val provaAccesso: SourceSet = sourceSets.create("provaAccesso") {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}
configurations[provaAccesso.implementationConfigurationName].extendsFrom(configurations.implementation.get())
configurations[provaAccesso.runtimeOnlyConfigurationName].extendsFrom(configurations.runtimeOnly.get())
sourceSets.test {
    compileClasspath += provaAccesso.output
    runtimeClasspath += provaAccesso.output
}
configurations.testImplementation.get().extendsFrom(configurations[provaAccesso.implementationConfigurationName])

dependencies {
    implementation(project(":sorgenti"))
    implementation(project(":suono"))
    implementation(project(":comune"))
    implementation(libs.newpipe.extractor) // solo per lo strumento di misura MisuraAperture
    implementation(libs.kotlinx.coroutines.core)
    // Rete.vigile (le richieste della sessione nel registro) è un Interceptor di OkHttp: la stessa okhttp di sorgenti.
    implementation(libs.okhttp)
    // Dispatchers.Main = il thread di Swing della finestra (arriva anche da :comune, qui si dichiara perché la si usa).
    implementation(libs.kotlinx.coroutines.swing)
    // Le copertine: l'ImageLoader del PC con la cache su disco (la stessa Coil 3.6.3 del comune e dell'app).
    implementation(libs.coil.compose)
    // Solo i file di Windows (ffmpeg.exe e le sue DLL), senza la parte Java di JavaCPP: si estraggono al primo avvio.
    runtimeOnly(variantOf(libs.ffmpeg.bytedeco) { classifier("windows-x86_64") }) { isTransitive = false }
    // I controlli multimediali di Windows (riquadro del volume, tasti instradati da Windows): da JMTC si usa la sua DLL
    // C++/WinRT (win32-x86-64/SMTCAdapter.dll nel jar), chiamata con JNA da ControlliSmtc; senza la parte Linux
    // (dbus-java). JNA serve anche ai tasti presi con RegisterHotKey.
    implementation(libs.jmtc) { exclude(group = "com.github.hypfvieh") }
    implementation(libs.jna)
    // La chiave dell'account di YouTube Music cifrata con DPAPI di Windows (Crypt32Util), solo sul PC: l'APK non la porta.
    implementation(libs.jna.platform)
    // soundcloud.json, il profilo SoundCloud del PC, e la Home salvata rinfrescata dai servizi finti delle foto (lo
    // stesso kotlinx-serialization del comune, già fra i jar).
    implementation(libs.kotlinx.serialization.json)
    // Ciclo di vita e ViewModel forniti a mano alla scena senza schermo (la finestra li ha già da sé).
    add(scatti.implementationConfigurationName, libs.lifecycle.runtime.compose)
    add(scatti.implementationConfigurationName, libs.lifecycle.viewmodel.compose)
    add(scatti.implementationConfigurationName, libs.navigationevent.compose)
    // Solo la strada B della prova di accesso: SWT con il suo browser Edge (WebView2 di Windows).
    // Il jar per Windows ha già tutto; il modulo org.eclipse.swt che dichiara sceglie il jar del sistema con i profili
    // di Maven, che Gradle non usa.
    "provaAccessoImplementation"(libs.swt.win32) { isTransitive = false }
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}

// I gusci org.jetbrains.compose.runtime per desktop sono jar vuoti; con la 1.13.0 stabile hanno lo stesso nome dei jar
// androidx che portano il codice (runtime-desktop-1.13.0.jar) e due file uguali in lib/ fanno fallire installDist (e il
// pacchetto della prova di accesso).
listOf(configurations.runtimeClasspath.get(), configurations[provaAccesso.runtimeClasspathConfigurationName]).forEach {
    it.exclude(group = "org.jetbrains.compose.runtime", module = "runtime-desktop")
    it.exclude(group = "org.jetbrains.compose.runtime", module = "runtime-saveable-desktop")
}

// La finestra di Brotify; gli strumenti si scelgono con -PprincipaleBrotify (per esempio
// -PprincipaleBrotify=it.fonoteca.pc.suono.ProvaSuonoKt per la prova del suono).
application { mainClass.set(providers.gradleProperty("principaleBrotify").getOrElse("it.fonoteca.pc.MainKt")) }

// cmd di Windows non legge righe oltre 8191 caratteri: con 79 jar e una cartella lunga il CLASSPATH di pc.bat le
// supera e il programma non parte. Lo script porta solo pc.jar, che elenca gli altri jar di lib nel suo manifest, nello
// stesso ordine di prima.
val percorsoClassi = configurations.runtimeClasspath.map { c -> c.joinToString(" ") { it.name } }
tasks.jar {
    inputs.property("percorsoClassi", percorsoClassi)
    doFirst { manifest.attributes("Class-Path" to percorsoClassi.get()) }
}
tasks.startScripts { classpath = files(tasks.jar) }

// Le licenze dei caratteri (SIL OFL 1.1, clausola 2: il testo va con ogni copia dei 20 TTF che il jar del comune porta):
// gli stessi file dell'APK, nella cartella licenze del pacchetto e nel jar del PC, da cui le Informazioni le mostrano.
// Nei testi il nome del programma è quello dell'interfaccia. Con loro vanno le licenze dei programmi di terzi
// (licenze/TERZE-PARTI.txt e i testi LGPL v3, GPL v3, Apache 2.0, MIT): la cartella pc/licenze, che prende anche il
// plugin del pacchetto con Java incluso.
val licenzeCaratteri = project(":app").layout.projectDirectory.dir("src/main/assets/licenze")
val licenzeTerzeParti = layout.projectDirectory.dir("licenze")
fun CopySpec.licenze() {
    from(licenzeTerzeParti) { into("licenze") }
    from(licenzeCaratteri) {
        into("licenze")
        filteringCharset = "UTF-8"
        filter { riga: String -> riga.replace("Fonoteca", "Brotify") }
    }
}
tasks.processResources { licenze() }
distributions.main { contents { licenze() } }

// `gradlew :pc:run -Dbrotify.dati=<cartella> -Dskiko.renderApi=SOFTWARE_FAST`: le proprietà brotify.* e skiko.* della
// riga di comando arrivano al programma.
tasks.named<JavaExec>("run") {
    systemProperties(providers.systemPropertiesPrefixedBy("brotify.").get())
    systemProperties(providers.systemPropertiesPrefixedBy("skiko.").get())
}

// La scena senza schermo usa PaginaAlbumVista del comune, che è internal: lo strumento la vede come le prove del comune.
tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileScattiKotlin") {
    friendPaths.from(project(":comune").layout.buildDirectory.dir("classes/kotlin/jvm/main"))
    friendPaths.from(project(":comune").layout.buildDirectory.file("libs/comune-jvm.jar"))
}

/**
 * Foto della finestra senza schermo: `gradlew :pc:scatti -Pfoto=<cartella>` (predefinita pc/build/scatti). Facoltativi
 * -Ptemi=Cromo,Frequenza,SEGNALE, -Pmisure=1280x800,..., -Pdensita=1,1.25 e -Pschermate=home,cerca,... per farne meno.
 */
tasks.register<JavaExec>("scatti") {
    group = "verification"
    description = "Fotografa le schermate della finestra con servizi finti, senza schermo e senza rete."
    classpath = scatti.runtimeClasspath
    mainClass.set("it.fonoteca.pc.scatti.ScattiKt")
    jvmArgs("-Djava.awt.headless=true", "-Xmx2g")
    val foto = providers.gradleProperty("foto").orElse(layout.buildDirectory.dir("scatti").map { it.asFile.absolutePath })
    val filtri = listOf("temi", "misure", "densita", "schermate").associateWith { providers.gradleProperty(it) }
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(foto.get()) + filtri.mapNotNull { (nome, valore) -> valore.orNull?.let { "$nome=$it" } }
    })
}

/**
 * L'icona del programma: `gradlew :pc:icona` riscrive installatore/Brotify.ico dal disegno di IconaBrotify. Il file è
 * nel repository (plugin del pacchetto, installatore e collegamenti lo prendono da lì): si rigenera solo se il disegno cambia.
 */
tasks.register<JavaExec>("icona") {
    group = "distribution"
    description = "Disegna IconaBrotify a 16, 20, 24, 32, 40, 48, 64 e 256 px e scrive pc/installatore/Brotify.ico."
    classpath = scatti.runtimeClasspath
    mainClass.set("it.fonoteca.pc.scatti.GeneraIconaKt")
    jvmArgs("-Djava.awt.headless=true")
    args(layout.projectDirectory.file("installatore/Brotify.ico").asFile.absolutePath)
}

/**
 * La cartella della prova di accesso per Claudio: `gradlew :pc:provaAccesso -Pcartella=<cartella>` (predefinita
 * pc/build/prova-accesso). Dentro: ProvaAccesso.bat, il foglio della prova, lib/ con i jar (anche SWT) e le licenze
 * (EPL 2.0 di SWT). Il resoconto prova-accesso.txt di una prova già fatta resta.
 */
val provaAccessoJar = tasks.register<Jar>("provaAccessoJar") {
    archiveBaseName.set("prova-accesso")
    from(provaAccesso.output)
}
tasks.register<Sync>("provaAccesso") {
    group = "distribution"
    description = "Prepara la cartella dello strumento ProvaAccesso (strade A e B dell'accesso a YouTube Music)."
    into(providers.gradleProperty("cartella").orElse(layout.buildDirectory.dir("prova-accesso").map { it.asFile.absolutePath }))
    from(provaAccessoJar) { into("lib") }
    from(tasks.jar) { into("lib") }
    from(configurations[provaAccesso.runtimeClasspathConfigurationName]) { into("lib") }
    from("src/provaAccesso/pacchetto")
    licenze()
    preserve { include("prova-accesso.txt") }
}

tasks.test {
    // La prova contro YouTube vero si lancia solo a richiesta: -Pdalvivo
    if (!project.hasProperty("dalvivo")) exclude("**/*DalVivo*")
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
