package it.fonoteca.pc

import it.fonoteca.account.CollegamentoSoundCloud
import it.fonoteca.account.LettoreSoundCloud
import it.fonoteca.account.SoundCloudInRete
import it.fonoteca.account.StatoSoundCloud
import it.fonoteca.home.OsservatoreRete
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Solo con -Pdalvivo (W12b): un collegamento vero a un profilo pubblico piccolo e un Aggiorna, nella cartella di
 * prova `%APPDATA%\Brotify-prova\W12b-dalvivo-<ora>`, con la logica e il soundcloud.json del PC. Prima si legge il
 * profilo e, se è grande, ci si ferma: le richieste restano poche. SoundCloud non passa dal Vigile di YouTube.
 */
class SoundCloudDalVivoTest {
    /** Profili pubblici piccoli (il 06/12 "ilysnaz" aveva 298 Mi piace e una playlist: circa 6 richieste per lettura). */
    private val candidati = listOf("ilysnaz")

    @Test fun collegaEAggiornaUnProfiloPiccolo() {
        val profilo = candidati.firstNotNullOfOrNull { nome ->
            SoundCloudInRete.profilo(nome).also { println("Profilo $nome: $it") }.takeIf { it.miPiace in 1..400 && it.playlist <= 5 }
        } ?: error("Nessun profilo piccolo fra $candidati")
        val cartella = File(cartellaDati(null, System.getenv("APPDATA")), "W12b-dalvivo-${System.currentTimeMillis()}")
        val chiamate = mutableListOf<String>()
        val rete = object : LettoreSoundCloud {
            override fun profilo(testo: String) = SoundCloudInRete.profilo(testo).also { chiamate += "profilo" }
            override fun miPiace(id: Long) = SoundCloudInRete.miPiace(id).also { chiamate += "mi piace" }
            override fun playlist(id: Long) = SoundCloudInRete.playlist(id).also { chiamate += "playlist" }
            override fun braniPlaylist(id: Long) = SoundCloudInRete.braniPlaylist(id).also { chiamate += "brani" }
        }
        ServiziPc(cartella, rete = OsservatoreRete { AutoCloseable {} }).use { s ->
            val sc = CollegamentoSoundCloud(ArchivioSoundCloudPc(File(cartella, "soundcloud.json")), { s.db }, s.ambito, rete).apply { inizializza() }
            fun aspetta() = runBlocking { withTimeout(120_000) { s.ambito.coroutineContext[Job]!!.children.toList().forEach { it.join() } } }

            sc.collega(profilo.link)
            aspetta()
            val collegato = sc.stato.value
            println("Collegato: $collegato")
            assertNull(collegato.errore)
            assertEquals(profilo.nome, collegato.nome)
            assertTrue(collegato.miPiace > 0)
            sc.aggiorna()
            aspetta()
            assertEquals(collegato, sc.stato.value)
            val playlist = runBlocking { s.db.playlist().tutte().first().filter { it.idEsterno?.startsWith("sc:") == true } }
            println("Playlist da SoundCloud: ${playlist.map { it.nome }}; chiamate: $chiamate")
            assertTrue(playlist.any { it.nome == "Mi piace su SoundCloud" })
            // Il prossimo avvio del PC ritrova lo stesso profilo dal file.
            assertEquals(StatoSoundCloud(collegato.nome, collegato.link, collegato.miPiace, collegato.playlist), s.soundCloud.stato.value)
        }
        println("Cartella di prova: $cartella")
    }
}
