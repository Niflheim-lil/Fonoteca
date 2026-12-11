package it.fonoteca.pc.ui

import it.fonoteca.dati.AlbumEntita
import it.fonoteca.dati.ArtistaSeguito
import it.fonoteca.dati.PlaylistRiassunto
import it.fonoteca.ui.pagine.Destinazione
import org.junit.Assert.assertEquals
import org.junit.Test

/** Le voci della libreria a sinistra (fase 7): ordine, filtri e la riga del tipo sotto il nome. */
class LibreriaLateralePcTest {
    private val mia = PlaylistRiassunto(1, "Strada", "fonoteca", false, null, 2, 12, null, uid = "p:1:1")
    private val seguita = PlaylistRiassunto(2, "Hit", "youtube", true, "YouTube Music", 1, 50, null, uid = "ext:VLhit")
    private val disco = AlbumEntita("MPRE1", "Onde corte", "I Segnali Lontani", null, "2020", "Album", null)
    private val salmo = ArtistaSeguito("UCsalmo", "Salmo", null, 5)

    @Test fun preferitiInCimaPoiPlaylistPoiAlbum() {
        val v = vociLibreria(null, 3, listOf(mia, seguita), listOf(disco))
        assertEquals(listOf("Preferiti", "Strada", "Hit", "Onde corte"), v.map { it.nome })
        assertEquals(listOf(Destinazione.Preferiti, Destinazione.DiPlaylistLocale(1)), v.take(2).map { it.destinazione })
        assertEquals("MPRE1", (v.last().destinazione as Destinazione.DiAlbum).id)
    }

    @Test fun iFiltri() {
        assertEquals(listOf("Preferiti", "Strada", "Hit"), vociLibreria(FiltroLibreriaPc.PLAYLIST, 0, listOf(mia, seguita), listOf(disco)).map { it.nome })
        assertEquals(listOf("Onde corte"), vociLibreria(FiltroLibreriaPc.ALBUM, 0, listOf(mia, seguita), listOf(disco)).map { it.nome })
    }

    @Test fun gliArtistiSeguitiFraPlaylistEAlbumEColFiltro() {
        val v = vociLibreria(null, 0, listOf(mia), listOf(disco), listOf(salmo))
        assertEquals(listOf("Preferiti", "Strada", "Salmo", "Onde corte"), v.map { it.nome })
        assertEquals(Destinazione.DiArtista("UCsalmo", "Salmo"), v[2].destinazione)
        assertEquals("Artista", dettaglioVoce(v[2]))
        assertEquals(listOf("Salmo"), vociLibreria(FiltroLibreriaPc.ARTISTI, 0, listOf(mia), listOf(disco), listOf(salmo)).map { it.nome })
        assertEquals(listOf("Onde corte"), vociLibreria(FiltroLibreriaPc.ALBUM, 0, listOf(mia), listOf(disco), listOf(salmo)).map { it.nome })
    }

    /** "Fissa in cima" (11/12): dopo i Preferiti le fissate, nell'ordine dato, poi le altre voci senza di loro. */
    @Test fun leFissateSubitoDopoIPreferiti() {
        val v = vociLibreria(null, 0, listOf(mia, seguita), listOf(disco), listOf(salmo), fissate = listOf("pa:MPRE1", "pl:ext:VLhit"))
        assertEquals(listOf("Preferiti", "Onde corte", "Hit", "Strada", "Salmo"), v.map { it.nome })
        assertEquals(listOf(false, true, true, false, false), v.map { it.fissata })
        assertEquals("pa:MPRE1", v[1].chiaveFissata)
        assertEquals(null, v[4].chiaveFissata)
    }

    @Test fun leFissateRispettanoIlFiltro() {
        val fissate = listOf("pa:MPRE1", "pl:ext:VLhit")
        assertEquals(listOf("Preferiti", "Hit", "Strada"), vociLibreria(FiltroLibreriaPc.PLAYLIST, 0, listOf(mia, seguita), listOf(disco), fissate = fissate).map { it.nome })
        assertEquals(listOf("Onde corte"), vociLibreria(FiltroLibreriaPc.ALBUM, 0, listOf(mia, seguita), listOf(disco), fissate = fissate).map { it.nome })
    }

    @Test fun laRigaSottoIlNome() {
        val v = vociLibreria(null, 1, listOf(mia, seguita), listOf(disco, disco.copy(id = "MPRE2", artista = null)))
        assertEquals(listOf("Playlist · 1 brano", "Playlist · 12 brani", "Playlist · YouTube Music", "Album · I Segnali Lontani", "Album"), v.map(::dettaglioVoce))
    }
}
