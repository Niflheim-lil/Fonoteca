package it.fonoteca.importa

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.Data
import androidx.work.WorkInfo
import androidx.work.WorkManager
import it.fonoteca.FonotecaApp
import it.fonoteca.dati.AbbinamentoSpotify
import it.fonoteca.dati.AlbumEntita
import it.fonoteca.dati.GeneratoreBrani
import it.fonoteca.sorgenti.spotify.AlbumSpotify
import it.fonoteca.sorgenti.spotify.BranoSpotify
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Importazione da Spotify ripetuta (compito 20): rifare l'importazione con lo stesso zip non deve creare doppioni,
 * e uno zip più recente deve aggiungere solo le novità. Gli abbinamenti sono già nel database, come dopo una prima
 * importazione: la prova non fa nessuna ricerca su YouTube Music e gira anche senza rete.
 */
@RunWith(AndroidJUnit4::class)
class ImportaSpotifyTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = ctx.applicationContext as FonotecaApp
    private val giorno = 86_400_000L
    private val minuto = 60_000L
    /** Ascolti della prima esportazione: finiscono dieci giorni fa, al minuto (come nel file di Spotify). */
    private val base = (System.currentTimeMillis() - 10 * giorno) / minuto * minuto

    private val yt = GeneratoreBrani.brani(400)
    private fun spotify(i: Int) = BranoSpotify("Brano di prova $i", listOf("Artista ${i % 37}"), "Disco ${i % 11}")
    private fun album(k: Int) = AlbumSpotify("Album di prova $k", "Artista $k", "spotify:album:prova$k")

    @Before fun pulisci() = runBlocking {
        val wm = WorkManager.getInstance(ctx)
        wm.cancelUniqueWork(ImportaSpotify.LAVORO).result.get()
        wm.pruneWork().result.get()
        app.db.clearAllTables()
        app.preferenze.impostaAscoltiSpotifyFinoA(0)
        // Come dopo una prima importazione: brani e album di YouTube Music salvati, abbinamenti fatti.
        app.db.brani().salvaTutti(yt)
        val adesso = System.currentTimeMillis()
        app.db.abbinamenti().salvaTutti(yt.indices.map { i ->
            val s = spotify(i)
            AbbinamentoSpotify(s.chiave, s.titolo, s.artisti.first(), yt[i].chiave, "CERTO", 1.0, adesso)
        })
        (0 until 3).forEach { k ->
            app.db.preferiti().salvaAlbum(AlbumEntita("MPREb_prova$k", "Album di prova $k", "Artista $k", null, "2020", "Album", null))
            val a = album(k)
            app.db.abbinamenti().salvaTutti(listOf(
                AbbinamentoSpotify(LavoroImportaSpotify.chiaveAlbum(a), a.titolo, a.artista, "MPREb_prova$k", "CERTO", 1.0, adesso),
            ))
        }
    }

    @Test fun rifareLImportazioneNonCreaDoppioni() = runBlocking {
        val abbinamenti = app.db.abbinamenti().quanti()
        val playlistA = mapOf("Corsa" to (0 until 100), "Studio" to (100 until 150), "Notte" to (150 until 180))
        val ascoltiA = (0 until 40).flatMap { i -> (0 until 3).map { k -> i to base - (i * 3 + k) * minuto } }
        val zipA = zip("a", piaciuti = 0 until 300, playlist = playlistA, album = 0 until 3, ascolti = ascoltiA)

        // 1. Prima importazione.
        val primo = importa(zipA)
        assertEquals(300, primo.getInt("preferiti", -1))
        assertEquals(3, primo.getInt(ImportaSpotify.PLAYLIST, -1))
        assertEquals(3, primo.getInt(ImportaSpotify.ALBUM, -1))
        assertEquals(120, primo.getInt(ImportaSpotify.ASCOLTI, -1))
        val foto1 = foto()
        assertEquals(Foto(300, mapOf("Corsa" to 100, "Studio" to 50, "Notte" to 30), 3, 120), foto1.senzaId())
        assertEquals("nessuna ricerca nuova", abbinamenti, app.db.abbinamenti().quanti())

        // 2. Stesso zip di nuovo: tutto uguale, stesse playlist (stessi id), nessun ascolto in più.
        val secondo = importa(zipA)
        assertEquals(0, secondo.getInt(ImportaSpotify.ASCOLTI, -1))
        assertEquals(foto1, foto())
        assertEquals(abbinamenti, app.db.abbinamenti().quanti())

        // 3. Zip più recente: 20 piaciuti in più, una playlist cambiata e una nuova, 15 ascolti dopo l'ultima volta.
        val playlistB = playlistA + mapOf("Studio" to (100 until 160), "Nuova" to (300 until 310))
        val ascoltiB = ascoltiA + (0 until 15).map { j -> (300 + j) to base + giorno + j * minuto }
        val terzo = importa(zip("b", piaciuti = 0 until 320, playlist = playlistB, album = 0 until 3, ascolti = ascoltiB))
        assertEquals(15, terzo.getInt(ImportaSpotify.ASCOLTI, -1))
        val foto3 = foto()
        assertEquals(Foto(320, mapOf("Corsa" to 100, "Studio" to 60, "Notte" to 30, "Nuova" to 10), 3, 135), foto3.senzaId())
        assertEquals("le playlist che c'erano restano le stesse", foto1.idPlaylist, foto3.idPlaylist - "Nuova")
        assertEquals(abbinamenti, app.db.abbinamenti().quanti())
    }

    // ------------------------------------------------------------ Supporto

    private data class Foto(val preferiti: Int, val playlist: Map<String, Int>, val album: Int, val ascolti: Int, val idPlaylist: Map<String, Long> = emptyMap()) {
        fun senzaId() = copy(idPlaylist = emptyMap())
    }

    private suspend fun foto(): Foto {
        val viste = app.db.playlistViste().tutte().first()
        assertEquals("playlist doppie: ${viste.map { it.nome }}", viste.map { it.nome }.distinct().size, viste.size)
        return Foto(
            preferiti = app.db.preferiti().brani().first().size,
            playlist = viste.associate { it.nome to it.brani },
            album = app.db.preferiti().albumPreferiti().first().size,
            ascolti = app.db.ascolti().quanti(),
            idPlaylist = viste.associate { it.nome to it.id },
        )
    }

    /** Avvia l'importazione come la schermata Importa e aspetta la fine. Se cercasse in rete, YouTube la rallenterebbe e qui si fermerebbe per tempo. */
    private suspend fun importa(zip: File): Data {
        WorkManager.getInstance(ctx).pruneWork().result.get()
        ImportaSpotify.daZip(ctx, Uri.fromFile(zip))
        val info = withTimeout(90_000) {
            ImportaSpotify.stato(ctx).first { l -> l.isNotEmpty() && l.all { it.state.isFinished } }.last()
        }
        assertEquals("esito: ${info.outputData}", WorkInfo.State.SUCCEEDED, info.state)
        return info.outputData
    }

    private fun zip(nome: String, piaciuti: IntRange, playlist: Map<String, IntRange>, album: IntRange, ascolti: List<Pair<Int, Long>>): File {
        val formato = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val libreria = buildJsonObject {
            putJsonArray("tracks") {
                piaciuti.forEach { i -> val s = spotify(i); addJsonObject { put("artist", s.artisti.first()); put("album", s.album); put("track", s.titolo); put("uri", "spotify:track:prova$i") } }
            }
            putJsonArray("albums") { album.forEach { k -> val a = album(k); addJsonObject { put("artist", a.artista); put("album", a.titolo); put("uri", a.uri) } } }
        }
        val elenchi = buildJsonObject {
            putJsonArray("playlists") {
                playlist.forEach { (n, brani) ->
                    addJsonObject {
                        put("name", n); put("lastModifiedDate", "2026-11-01")
                        putJsonArray("items") {
                            brani.forEach { i -> val s = spotify(i); addJsonObject { putJsonObject("track") { put("trackName", s.titolo); put("artistName", s.artisti.first()); put("albumName", s.album); put("trackUri", "spotify:track:prova$i") } } }
                        }
                    }
                }
            }
        }
        val cronologia = buildJsonArray {
            ascolti.forEach { (i, fine) -> val s = spotify(i); addJsonObject { put("endTime", formato.format(Date(fine))); put("artistName", s.artisti.first()); put("trackName", s.titolo); put("msPlayed", 150_000) } }
        }
        val f = File(ctx.cacheDir, "spotify-prova-$nome.zip")
        ZipOutputStream(f.outputStream()).use { z ->
            fun voce(n: String, t: String) { z.putNextEntry(ZipEntry("Spotify Account Data/$n")); z.write(t.toByteArray()); z.closeEntry() }
            voce("YourLibrary.json", libreria.toString())
            voce("Playlist1.json", elenchi.toString())
            voce("StreamingHistory_music_0.json", cronologia.toString())
        }
        return f
    }
}
