package it.fonoteca.pc.suono

import java.io.File
import java.net.JarURLConnection
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Dove si trova ffmpeg.exe. Arriva dentro il jar Windows di bytedeco (build LGPL v3, versione fissa in
 * libs.versions.toml) e al primo avvio si estrae con le sue DLL in %LOCALAPPDATA%\Brotify\ffmpeg\<versione>.
 * Per le prove si può indicare un altro eseguibile con -Dbrotify.ffmpeg=percorso.
 */
object Ffmpeg {
    private const val CARTELLA = "org/bytedeco/ffmpeg/$CLASSIFICATORE/"
    @Volatile private var trovato: String? = null

    /** Il percorso salvato vale solo se il file c'è ancora: un altro Brotify può aver tolto la cartella fra un brano e l'altro. */
    fun eseguibile(): String =
        trovato?.takeIf { File(it).isFile } ?: synchronized(this) { trovato?.takeIf { File(it).isFile } ?: cerca().also { trovato = it } }

    /**
     * Toglie da %LOCALAPPDATA%\Brotify\ffmpeg le cartelle delle versioni diverse da quella del jar (fase 4: dopo un
     * aggiornamento resterebbero 70 MB in più a ogni versione). Restituisce i nomi delle cartelle tolte.
     */
    fun togliVersioniVecchie(): List<String> =
        jar()?.let { c -> togliVersioniVecchie(cartellaVersione(c.jarFile.use { it.name })) }.orEmpty()

    private fun cerca(): String {
        System.getProperty("brotify.ffmpeg")?.let { if (File(it).isFile) return it }
        val collegamento = jar() ?: error("ffmpeg.exe non trovato: manca il jar org.bytedeco:ffmpeg per windows-x86_64")
        val cartella = cartellaVersione(collegamento.jarFile.name)
        collegamento.jarFile.use { jar ->
            jar.entries().asSequence()
                // Le DLL "jni..." servono solo a chi usa FFmpeg dentro Java: qui no.
                .filter { !it.isDirectory && it.name.startsWith(CARTELLA) && !it.name.substringAfterLast('/').startsWith("jni") }
                .forEach { voce ->
                    val file = File(cartella, voce.name.substringAfterLast('/'))
                    if (file.length() != voce.size) {
                        cartella.mkdirs()
                        val parziale = File(cartella, file.name + ".parziale")
                        jar.getInputStream(voce).use { i -> parziale.outputStream().use { i.copyTo(it) } }
                        Files.move(parziale.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                    }
                }
        }
        return File(cartella, "ffmpeg.exe").path
    }

    private fun jar(): JarURLConnection? =
        (javaClass.classLoader.getResource(CARTELLA + "ffmpeg.exe")?.openConnection() as JarURLConnection?)?.apply { useCaches = false }

    /** %LOCALAPPDATA%\Brotify\ffmpeg\<versione del jar> per il jar nel [percorso]: un jar nuovo, una cartella nuova. */
    private fun cartellaVersione(percorso: String): File {
        val versione = versioneDelJar(percorso.substringAfterLast(File.separatorChar))
        val base = System.getenv("LOCALAPPDATA")?.let(::File) ?: File(System.getProperty("java.io.tmpdir"))
        return File(base, "Brotify/ffmpeg/$versione")
    }
}

private const val CLASSIFICATORE = "windows-x86_64"

/**
 * La cartella di FFmpeg per il jar [nome]: il nome fino al classificatore (ffmpeg-8.1.2-1.5.14-windows-x86_64), senza
 * l'impronta che il pacchetto di Brotify.exe aggiunge ai jar (...-windows-x86_64-8a812cc5....jar). Così installDist
 * (anteprime, prove) e Brotify.exe usano la stessa cartella e non si cancellano a vicenda le versioni.
 */
internal fun versioneDelJar(nome: String): String {
    val senza = nome.removeSuffix(".jar")
    val fine = senza.indexOf(CLASSIFICATORE).takeIf { it >= 0 }?.let { it + CLASSIFICATORE.length } ?: return senza
    return senza.substring(0, fine)
}

/**
 * Le cartelle accanto ad [attuale] (le altre versioni di FFmpeg) si cancellano; un file in uso da un ffmpeg.exe in
 * esecuzione resta, e la cartella si ritenta al prossimo avvio. Un altro Brotify fermo fra due brani la perde, ma
 * [Ffmpeg.eseguibile] riestrae i file mancanti al brano successivo. Restituisce i nomi tolti.
 */
internal fun togliVersioniVecchie(attuale: File): List<String> =
    attuale.parentFile?.listFiles().orEmpty()
        .filter { it.isDirectory && it.name != attuale.name }
        .filter { it.deleteRecursively() }
        .map { it.name }
