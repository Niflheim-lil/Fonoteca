import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

plugins {
    alias(libs.plugins.kotlin.jvm)
    // Le funzioni @Composable della finestra: Compose per desktop arriva già da :comune (ui-desktop con Skiko).
    alias(libs.plugins.kotlin.compose)
    // Il pacchetto per Windows (fase 4): createDistributable fa Brotify.exe con Java 21 ridotto. Le dipendenze di
    // Compose restano quelle di :comune; installDist resta per le anteprime e le prove.
    alias(libs.plugins.compose.multiplatform)
    // installDist senza il plugin application, che vorrebbe anche lui il task run del plugin Compose.
    distribution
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

// La prova di accesso a YouTube Music (fase 3, X1): lo strumento ProvaAccesso, che usa le strade A e B del programma
// (dalla X3 nel main, SWT compreso). Un insieme di sorgenti a parte, fuori dal pacchetto di Brotify. Le prove lo
// compilano e lo vedono: il resoconto della prova si prova lì.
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
    // I controlli multimediali di Windows (riquadro del volume, tasti instradati da Windows): SMTCAdapter.dll costruita
    // dal sorgente di JMTC in nativo/smtc (workflow dll-smtc.yml) e messa nelle risorse con la sua impronta, chiamata
    // con JNA da ControlliSmtc. JNA serve anche ai tasti presi con RegisterHotKey.
    implementation(libs.jna)
    // La chiave dell'account di YouTube Music cifrata con DPAPI di Windows (Crypt32Util) e l'AppUserModelID di Brotify
    // (Shell32), solo sul PC: l'APK non porta JNA.
    implementation(libs.jna.platform)
    // soundcloud.json, il profilo SoundCloud del PC, e la Home salvata rinfrescata dai servizi finti delle foto (lo
    // stesso kotlinx-serialization del comune, già fra i jar).
    implementation(libs.kotlinx.serialization.json)
    // Ciclo di vita e ViewModel forniti a mano alla scena senza schermo (la finestra li ha già da sé).
    add(scatti.implementationConfigurationName, libs.lifecycle.runtime.compose)
    add(scatti.implementationConfigurationName, libs.lifecycle.viewmodel.compose)
    add(scatti.implementationConfigurationName, libs.navigationevent.compose)
    // La strada B dell'accesso a YouTube Music (fase 3, X3): la finestra di accesso di Brotify, SWT con il suo browser
    // Edge (WebView2 di Windows), in un processo a parte (FinestraWebView2.kt). Licenza EPL 2.0 in licenze/EPL-2.0.txt.
    // Il jar per Windows ha già tutto; il modulo org.eclipse.swt che dichiara sceglie il jar del sistema con i profili
    // di Maven, che Gradle non usa.
    implementation(libs.swt.win32) { isTransitive = false }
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

// La grafica di sola Windows x64 (fase 4): al posto di skiko-awt-runtime-all, che porta anche le librerie di Linux,
// macOS e Windows ARM (circa 36 MB compressi in più), il jar di Windows x64 alla stessa versione che chiede Compose.
// In tutte le configurazioni del modulo: pacchetto, installDist, prove e foto usano la stessa grafica.
configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.jetbrains.skiko" && requested.name == "skiko-awt-runtime-all") {
            useTarget("${requested.group}:skiko-awt-runtime-windows-x64:${requested.version}")
            because("Brotify per il PC gira solo su Windows x64")
        }
    }
}

/**
 * Solo Windows anche dentro i jar (fase 4): JNA e lo SQLite incluso portano le librerie native di tutti i sistemi
 * (Linux, macOS, AIX, BSD, Solaris: circa 10 MB). Nei jar che ne hanno, le librerie che non sono DLL si tolgono; le
 * classi e le DLL restano uguali, il nome del jar anche (il Class-Path di pc.jar lo usa). I gusci [vuoto] non entrano:
 * quelli JetBrains di lifecycle-runtime-compose (2.9.6) e navigationevent-compose (1.1.0) per desktop hanno lo stesso
 * nome dei jar androidx che portano il codice (2.11.1 e 1.1.1, le versioni che Gradle sceglie) e nel pacchetto
 * sembravano due versioni della stessa libreria. Restano nel grafo (portano loro la dipendenza dai jar androidx):
 * comune e APK non cambiano.
 */
abstract class SoloLibrerieWindows : TransformAction<TransformParameters.None> {
    @get:InputArtifact abstract val jar: Provider<FileSystemLocation>

    override fun transform(uscite: TransformOutputs) {
        val entrata = jar.get().asFile
        if (vuoto(entrata)) return
        val nativa = Regex("""\.(so|dylib|jnilib)$""")
        if (ZipFile(entrata).use { z -> z.entries().asSequence().none { nativa.containsMatchIn(it.name) } }) {
            uscite.file(jar)
            return
        }
        val daTogliere = Regex("""\.(so|dylib|jnilib|a)$""")
        ZipFile(entrata).use { z ->
            ZipOutputStream(uscite.file(entrata.name).outputStream()).use { uscita ->
                z.entries().asSequence().filterNot { daTogliere.containsMatchIn(it.name) }.forEach { voce ->
                    uscita.putNextEntry(ZipEntry(voce.name).apply { time = voce.time })
                    z.getInputStream(voce).use { it.copyTo(uscita) }
                    uscita.closeEntry()
                }
            }
        }
    }

    companion object {
        private val INTESTAZIONE = Regex("""^META-INF/(MANIFEST\.MF|[^/]*\.kotlin_module|(.*/)?LICENSE[^/]*)$""")

        /** Un guscio: un jar senza classi né risorse, con il solo manifest, il .kotlin_module e la licenza. */
        fun vuoto(jar: File): Boolean =
            ZipFile(jar).use { z -> z.entries().asSequence().filterNot { it.isDirectory }.all { INTESTAZIONE.matches(it.name) } }
    }
}
val soloWindows: Attribute<Boolean> = Attribute.of("it.fonoteca.soloWindows", Boolean::class.javaObjectType)
dependencies {
    attributesSchema { attribute(soloWindows) }
    artifactTypes.getByName("jar") { attributes.attribute(soloWindows, false) }
    registerTransform(SoloLibrerieWindows::class) {
        from.attribute(soloWindows, false).attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, "jar")
        to.attribute(soloWindows, true).attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, "jar")
    }
}
// Il pacchetto e installDist (le prove e le foto restano sui jar originali: girano sullo stesso Windows).
configurations.runtimeClasspath { attributes { attribute(soloWindows, true) } }

/** Scritta nella configurazione di Brotify.exe: l'app installata usa la cartella dei dati vera (Cartelle.kt). */
val INSTALLATO = "-Dbrotify.installato=true"

// Una sola versione per tutto Brotify (fase 4): quella del rilascio (FONOTECA_VERSION_NAME, come l'APK), in locale
// 0.0.0-sviluppo. Il programma la legge da versione.txt nelle sue risorse; il pacchetto prende la parte numerica.
val versioneBrotify: Provider<String> = providers.environmentVariable("FONOTECA_VERSION_NAME").orElse("0.0.0-sviluppo")
val versionePc = tasks.register("versionePc") {
    val cartella = layout.buildDirectory.dir("generated/versione")
    val versione = versioneBrotify
    inputs.property("versione", versione)
    outputs.dir(cartella)
    doLast {
        cartella.get().file("it/fonoteca/pc/versione.txt").asFile.apply { parentFile.mkdirs(); writeText(versione.get()) }
    }
}
sourceSets.main { resources.srcDir(versionePc) }

// La finestra di Brotify; gli strumenti si scelgono con -PprincipaleBrotify (per esempio
// -PprincipaleBrotify=it.fonoteca.pc.suono.ProvaSuonoKt per la prova del suono), per run, installDist e il pacchetto.
val principale: String = providers.gradleProperty("principaleBrotify").getOrElse("it.fonoteca.pc.MainKt")

// cmd di Windows non legge righe oltre 8191 caratteri: con 79 jar e una cartella lunga il CLASSPATH di pc.bat le
// supera e il programma non parte. Lo script porta solo pc.jar, che elenca gli altri jar di lib nel suo manifest, nello
// stesso ordine di prima. I nomi si leggono dai jar originali: SoloLibrerieWindows non li cambia (e i gusci vuoti che
// toglie non si elencano), e così pc.jar non aspetta di ripulire i jar.
val percorsoClassi = configurations.runtimeClasspath.map { c ->
    c.incoming.artifactView { attributes { attribute(soloWindows, false) } }.files
        .filterNot(SoloLibrerieWindows::vuoto).joinToString(" ") { it.name }
}
tasks.jar {
    inputs.property("percorsoClassi", percorsoClassi)
    doFirst { manifest.attributes("Class-Path" to percorsoClassi.get()) }
}
val startScripts = tasks.register<CreateStartScripts>("startScripts") {
    description = "Prepara bin/pc.bat e bin/pc di installDist (PC_OPTS per le proprietà, come con il plugin application)."
    applicationName = "pc"
    mainClass.set(principale)
    classpath = files(tasks.jar)
    outputDir = layout.buildDirectory.dir("scripts").get().asFile
}

// Le licenze dei caratteri (SIL OFL 1.1, clausola 2: il testo va con ogni copia dei 22 TTF che il jar del comune porta):
// gli stessi file dell'APK, nella cartella licenze del pacchetto e nel jar del PC, da cui le Informazioni le mostrano.
// Nei testi il nome del programma è quello dell'interfaccia. Con loro vanno le licenze dei programmi di terzi
// (licenze/TERZE-PARTI.txt e i testi LGPL v3, GPL v3, MPL 2.0, EPL 2.0, Apache 2.0, MIT, BSD): la cartella pc/licenze, che prende anche il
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
// installDist (pc/build/install/pc) come con il plugin application: bin con gli script, lib con pc.jar e i jar,
// licenze. È la cartella delle anteprime (Brotify.bat) e della prova di fumo.
distributions.main {
    contents {
        into("bin") { from(startScripts) }
        into("lib") { from(tasks.jar); from(configurations.runtimeClasspath) }
        licenze()
    }
}

// Le risorse del pacchetto per Windows (cartella app\resources accanto ai jar): le stesse licenze di installDist.
val risorsePacchetto = tasks.register<Sync>("risorsePacchetto") {
    into(layout.buildDirectory.dir("risorse-pacchetto"))
    into("common") { licenze() }
}

/**
 * Il pacchetto di Brotify per Windows (fase 4): `gradlew :pc:createDistributable` fa
 * pc/build/compose/binaries/main/app/Brotify con Brotify.exe, i jar in app\ e Java 21 ridotto in runtime\ (la cartella
 * che l'installatore della Y4 impacchetta). Brotify.exe usa la cartella dei dati vera (brotify.installato, Cartelle.kt);
 * le prove la cambiano con --dati=. ProGuard spento: Room, NewPipe, kotlinx-serialization e JNA usano la riflessione.
 * Il Java ridotto non ha java.exe: il processo a parte della finestra di accesso (strada B, X3) è Brotify.exe stesso
 * con --finestra-accesso (FinestraWebView2.kt); SWT estrae le sue DLL in %LOCALAPPDATA%\Brotify\swt al primo uso.
 */
compose.desktop {
    application {
        mainClass = principale
        // La memoria massima resta quella di oggi (nessun -Xmx: la sceglie Java dalla memoria del PC, come in pc.bat).
        jvmArgs += INSTALLATO
        buildTypes.release.proguard { isEnabled.set(false) }
        nativeDistributions {
            packageName = "Brotify"
            // jpackage vuole solo numeri (MAJOR.MINOR.BUILD): l'anteprima resta nel nome dell'installatore.
            packageVersion = Regex("""^\d+\.\d+\.\d+""").find(versioneBrotify.get())?.value ?: "0.0.0"
            vendor = "Brotify"
            // La descrizione del file Brotify.exe: è il nome che Gestione attività mostra per il processo.
            description = "Brotify"
            appResourcesRootDir.set(risorsePacchetto.map { layout.projectDirectory.dir(it.destinationDir.path) })
            // Java ridotto: i moduli che suggestRuntimeModules trova nei jar (java.instrument, java.management,
            // java.net.http, jdk.dynalink, jdk.unsupported per JNA e Skiko), più quelli che non si vedono dalle classi
            // (un modulo che manca si vede solo eseguendo Brotify.exe: prova di fumo sull'exe): java.desktop e
            // java.logging (li mette anche il plugin), jdk.crypto.ec per le connessioni HTTPS moderne (curve
            // ellittiche), java.naming, jdk.localedata per date e numeri in italiano e jdk.accessibility per i lettori
            // di schermo, come con il JDK intero di installDist. java.sql non serve: suggestRuntimeModules lo propone
            // per Bouncy Castle (il suo module-info e x509.util.LDAPStoreHelper), ma l'API leggera che Brotify usa per
            // l'allineamento non lo tocca (prova Z0b: la sonda gira sul Java ridotto senza java.sql).
            modules(
                "java.desktop", "java.logging", "java.instrument", "java.management", "java.net.http", "java.naming",
                "jdk.dynalink", "jdk.unsupported", "jdk.crypto.ec", "jdk.localedata", "jdk.accessibility",
            )
            windows {
                // L'icona di Brotify.exe arriva con la fetta Y3 (pc/installatore/Brotify.ico): finché il file non c'è,
                // resta quella di Java.
                project.file("installatore/Brotify.ico").takeIf { it.isFile }?.let { iconFile.set(it) }
            }
        }
    }
}

// L'indirizzo degli aggiornamenti del PC (fase 4), come AGGIORNAMENTI_URL dell'APK: dalla variabile
// FONOTECA_AGGIORNAMENTI_URL del rilascio; in locale vuoto, cioè controllo spento. Una risorsa del jar del PC.
val indirizzoAggiornamenti = providers.environmentVariable("FONOTECA_AGGIORNAMENTI_URL").orElse("")
val risorseAggiornamenti = tasks.register("risorseAggiornamenti") {
    val cartella = layout.buildDirectory.dir("generated/aggiornamenti")
    inputs.property("indirizzo", indirizzoAggiornamenti)
    outputs.dir(cartella)
    doLast {
        val file = cartella.get().file("brotify-aggiornamenti.properties").asFile
        file.parentFile.mkdirs()
        file.writeText("indirizzo=${indirizzoAggiornamenti.get()}\n")
    }
}
sourceSets.main { resources.srcDir(risorseAggiornamenti) }

// `gradlew :pc:run -Dbrotify.dati=<cartella> -Dskiko.renderApi=SOFTWARE_FAST`: le proprietà brotify.* e skiko.* della
// riga di comando arrivano al programma. run e runRelease del plugin Compose sono prove come installDist: senza
// brotify.installato (che il plugin passa anche a loro), così senza -Dbrotify.dati la cartella resta Brotify-prova.
tasks.withType<JavaExec>().configureEach {
    if (name != "run" && name != "runRelease") return@configureEach
    systemProperties(providers.systemPropertiesPrefixedBy("brotify.").get())
    systemProperties(providers.systemPropertiesPrefixedBy("skiko.").get())
    doFirst { jvmArgs = jvmArgs.orEmpty().filterNot { it == INSTALLATO } }
}
// runDistributable avvierebbe Brotify.exe sulla cartella dei dati vera: l'exe si prova a mano con --dati=<cartella>.
tasks.withType<org.jetbrains.compose.desktop.application.tasks.AbstractRunDistributableTask>().configureEach {
    doFirst { throw GradleException("Brotify.exe usa %APPDATA%\\Brotify: avvialo a mano con --dati=<cartella di prova>") }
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
 * L'icona del programma: `gradlew :pc:icona` riscrive installatore/Brotify.ico dal disegno di IconaBrotify, e accanto le
 * immagini dell'installazione guidata (installazione-grande-*.bmp, installazione-piccola-*.bmp). I file sono
 * nel repository (plugin del pacchetto, installatore e collegamenti li prendono da lì): si rigenerano solo se il disegno cambia.
 */
tasks.register<JavaExec>("icona") {
    group = "distribution"
    description = "Disegna IconaBrotify a 16, 20, 24, 32, 40, 48, 64 e 256 px in pc/installatore/Brotify.ico e le immagini dell'installazione."
    classpath = scatti.runtimeClasspath
    mainClass.set("it.fonoteca.pc.scatti.GeneraIconaKt")
    jvmArgs("-Djava.awt.headless=true")
    args(layout.projectDirectory.file("installatore/Brotify.ico").asFile.absolutePath)
}

/**
 * La cartella della prova di accesso per Claudio: `gradlew :pc:provaAccesso -Pcartella=<cartella>` (predefinita
 * pc/build/prova-accesso). Dentro: ProvaAccesso.bat, il foglio della prova, lib/ con i jar (anche SWT) e le licenze
 * del pacchetto (con la EPL 2.0 di SWT). Il resoconto prova-accesso.txt di una prova già fatta resta.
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

/**
 * L'installatore (fase 4, Y4): `gradlew :pc:installatore` costruisce con Inno Setup
 * pc/build/installatore/Brotify-Setup-<versione>.exe dalla cartella di createDistributable. ISCC.exe si cerca nella
 * proprietà -Piscc=<percorso>, nella variabile ISCC e nelle cartelle solite (anche quella per utente di winget).
 * Non lo lancia nessuno su questo PC: l'installazione vera si prova in Windows Sandbox.
 */
tasks.register<Exec>("installatore") {
    group = "distribution"
    description = "Costruisce Brotify-Setup-<versione>.exe con Inno Setup dalla cartella di createDistributable."
    dependsOn("createDistributable")
    val versione = versioneBrotify
    val script = layout.projectDirectory.file("installatore/brotify.iss")
    val cartellaApp = layout.buildDirectory.dir("compose/binaries/main/app/Brotify")
    val uscita = layout.buildDirectory.dir("installatore")
    inputs.file(script)
    inputs.file(layout.projectDirectory.file("installatore/Brotify.ico"))
    inputs.files(fileTree("installatore") { include("installazione-*.bmp") })
    inputs.dir(cartellaApp)
    inputs.property("versione", versione)
    outputs.dir(uscita)
    val indicata = providers.gradleProperty("iscc").orElse(providers.environmentVariable("ISCC"))
    val usuali = listOf("LOCALAPPDATA" to "Programs/Inno Setup 6", "ProgramFiles(x86)" to "Inno Setup 6", "ProgramFiles" to "Inno Setup 6")
        .mapNotNull { (variabile, cartella) -> System.getenv(variabile)?.let { File(it, "$cartella/ISCC.exe") } }
    val iscc = indicata.map(::File).orElse(providers.provider { usuali.firstOrNull { it.isFile } })
    doFirst {
        val eseguibile = iscc.orNull?.takeIf { it.isFile }
            ?: throw GradleException("ISCC.exe non trovato: installa Inno Setup (winget install -e --id JRSoftware.InnoSetup --scope user) o passa -Piscc=<percorso>")
        val numerica = Regex("""^\d+\.\d+\.\d+""").find(versione.get())?.value ?: "0.0.0"
        uscita.get().asFile.mkdirs()
        // Un solo installatore nella cartella: le versioni finte della prova di aggiornamento non si accumulano.
        uscita.get().asFile.listFiles { f -> f.extension == "exe" }?.forEach { it.delete() }
        commandLine(
            eseguibile.absolutePath, "/Qp",
            "/DVersione=${versione.get()}", "/DVersioneNumerica=$numerica.0",
            "/DCartellaApp=${cartellaApp.get().asFile.absolutePath}", "/DCartellaUscita=${uscita.get().asFile.absolutePath}",
            script.asFile.absolutePath,
        )
    }
}
