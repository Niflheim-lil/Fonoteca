package it.fonoteca.auto

import android.content.ComponentName
import android.os.Handler
import android.os.HandlerThread
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import it.fonoteca.FonotecaApp
import it.fonoteca.dati.Ascolto
import it.fonoteca.dati.PreferitoBrano
import it.fonoteca.dati.chiave
import it.fonoteca.dati.entita
import it.fonoteca.player.AlberoAuto
import it.fonoteca.player.ServizioFonoteca
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * Android Auto (compito 22) visto come lo vede il cruscotto: un MediaBrowser che si collega al servizio,
 * sfoglia l'albero, tocca un brano di una playlist, cerca a testo e a voce.
 * La ricerca e le copertine usano la rete (YouTube Music): l'emulatore deve essere collegato.
 */
@RunWith(AndroidJUnit4::class)
class AutoTest {
    private val app = ApplicationProvider.getApplicationContext<FonotecaApp>()
    private val filo = HandlerThread("prova-auto").apply { start() }
    private val gestore = Handler(filo.looper)
    private lateinit var browser: MediaBrowser

    private fun brano(n: Int) = Brano(Fonte.YOUTUBE_MUSIC, "provaAuto$n", "Brano di prova $n", listOf("Artista Prova"), "Album Prova", 180, null)

    /** I comandi del browser vanno dati dal suo filo. */
    private fun <T> sul(blocco: () -> T): T {
        val f = SettableFuture.create<T>()
        gestore.post { try { f.set(blocco()) } catch (e: Throwable) { f.setException(e) } }
        return f.get(30, TimeUnit.SECONDS)
    }
    private fun <T> ListenableFuture<T>.attendi(): T = get(60, TimeUnit.SECONDS)

    @Before fun prepara() = runBlocking {
        val brani = (1..3).map(::brano)
        app.db.brani().salvaTutti(brani.map { it.entita() })
        app.db.preferiti().aggiungiBrano(PreferitoBrano(brani[0].chiave(), 1))
        app.db.preferiti().aggiungiBrano(PreferitoBrano(brani[2].chiave(), 2))
        app.db.ascolti().registra(Ascolto(chiaveBrano = brani[1].chiave(), inizio = System.currentTimeMillis(), secondi = 100, saltato = false))
        app.libreria.creaPlaylist("Playlist Auto", brani)
        val token = SessionToken(app, ComponentName(app, ServizioFonoteca::class.java))
        browser = sul { MediaBrowser.Builder(app, token).setApplicationLooper(filo.looper).buildAsync() }.attendi()
    }

    @After fun chiudi() { sul { browser.release() }; filo.quitSafely() }

    @Test fun alberoRicercaEVoce() {
        // Radice con la ricerca e le quattro schede.
        val radice = sul { browser.getLibraryRoot(null) }.attendi()
        assertEquals(AlberoAuto.RADICE, radice.value!!.mediaId)
        assertTrue(radice.params!!.extras.getBoolean("android.media.browse.SEARCH_SUPPORTED"))
        val schede = sul { browser.getChildren(AlberoAuto.RADICE, 0, 100, null) }.attendi().value!!
        assertEquals(listOf("Per te", "Preferiti", "Playlist", "Album"), schede.map { it.mediaMetadata.title.toString() })

        // Per te: ascoltati di recente.
        val perTe = sul { browser.getChildren(schede[0].mediaId, 0, 100, null) }.attendi().value!!
        assertTrue(perTe.any { it.mediaMetadata.title.toString() == "Ascoltati di recente" })

        // Preferiti: i due brani col cuore, suonabili.
        val preferiti = sul { browser.getChildren(schede[1].mediaId, 0, 100, null) }.attendi().value!!
        assertEquals(setOf("Brano di prova 1", "Brano di prova 3"), preferiti.map { it.mediaMetadata.title.toString() }.toSet())
        assertTrue(preferiti.all { it.mediaMetadata.isPlayable == true })

        // Playlist: la cartella e i suoi tre brani in ordine.
        val playlist = sul { browser.getChildren(schede[2].mediaId, 0, 100, null) }.attendi().value!!
        val mia = playlist.first { it.mediaMetadata.title.toString() == "Playlist Auto" }
        val suoi = sul { browser.getChildren(mia.mediaId, 0, 100, null) }.attendi().value!!
        assertEquals((1..3).map { "Brano di prova $it" }, suoi.map { it.mediaMetadata.title.toString() })

        // Tocco sul secondo brano della playlist: in coda tutta la playlist, si parte dal secondo.
        sul { browser.setMediaItems(listOf(MediaItem.Builder().setMediaId(suoi[1].mediaId).build())) }
        aspetta { sul { browser.mediaItemCount } == 3 }
        assertEquals(1, sul { browser.currentMediaItemIndex })
        assertEquals("yt:provaAuto2", sul { browser.currentMediaItem!!.mediaId })

        // Ricerca a testo dal cruscotto.
        val trovati = sul { browser.getSearchResult("salmo", 0, 20, null) }.attendi().value!!
        assertTrue("la ricerca deve trovare brani", trovati.isNotEmpty())
        assertTrue(trovati.all { it.mediaMetadata.isPlayable == true })

        // Copertina servita al cruscotto da content://.
        val copertina = trovati.firstNotNullOf { it.mediaMetadata.artworkUri }
        assertEquals("content", copertina.scheme)
        val byte = app.contentResolver.openFileDescriptor(copertina, "r")!!.use { it.statSize }
        assertTrue("copertina vuota", byte > 1000)

        // "Ok Google, metti ho paura di uscire su Fonoteca": voce senza id, solo testo.
        val aVoce = MediaItem.Builder().setRequestMetadata(
            MediaItem.RequestMetadata.Builder().setSearchQuery("ho paura di uscire salmo").build()
        ).build()
        sul { browser.setMediaItems(listOf(aVoce)) }
        aspetta { sul { browser.mediaItemCount } > 3 || sul { browser.currentMediaItem?.mediaMetadata?.title?.toString()?.contains("paura", true) } == true }
        assertTrue(sul { browser.currentMediaItem!!.mediaMetadata.title.toString() }.contains("paura", ignoreCase = true))
    }

    private fun aspetta(condizione: () -> Boolean) {
        val fine = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < fine) { if (condizione()) return; Thread.sleep(200) }
        throw AssertionError("condizione non raggiunta in 20 s")
    }
}
