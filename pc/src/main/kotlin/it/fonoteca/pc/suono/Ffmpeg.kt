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
    private const val CARTELLA = "org/bytedeco/ffmpeg/windows-x86_64/"
    @Volatile private var trovato: String? = null

    fun eseguibile(): String = trovato ?: synchronized(this) { trovato ?: cerca().also { trovato = it } }

    private fun cerca(): String {
        System.getProperty("brotify.ffmpeg")?.let { if (File(it).isFile) return it }
        val url = javaClass.classLoader.getResource(CARTELLA + "ffmpeg.exe")
            ?: error("ffmpeg.exe non trovato: manca il jar org.bytedeco:ffmpeg per windows-x86_64")
        val collegamento = url.openConnection() as JarURLConnection
        collegamento.useCaches = false
        val versione = collegamento.jarFile.name.substringAfterLast(File.separatorChar).removeSuffix(".jar")
        val base = System.getenv("LOCALAPPDATA")?.let(::File) ?: File(System.getProperty("java.io.tmpdir"))
        val cartella = File(base, "Brotify/ffmpeg/$versione")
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
}
