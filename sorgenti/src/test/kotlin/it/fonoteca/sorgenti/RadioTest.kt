package it.fonoteca.sorgenti

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

/**
 * Radio dopo un brano cercato (richiesta di Claudio del 26/11): niente altre versioni dello stesso brano e
 * artisti alternati, sulla risposta vera salvata di "HO PAURA DI USCIRE".
 */
class RadioTest {
    private fun json(nome: String) = Json.parseToJsonElement(javaClass.getResource("/ricerca/$nome.json")!!.readText()).jsonObject
    private fun b(id: String, titolo: String, vararg artisti: String) = Brano(Fonte.YOUTUBE_MUSIC, id, titolo, artisti.toList(), null, 200, null)

    private val seme = b("WxcxfDTETfs", "HO PAURA DI USCIRE", "Salmo")

    @Test fun radioVeraSenzaIlBranoDiPartenza() {
        val radio = Pagine.radio(json("next_radio_ho_paura"))
        val r = Radio.diversifica(radio, listOf(seme))
        assertTrue(r.size >= 40)
        assertTrue(r.none { it.id == seme.id })
        assertTrue(r.none { Rilevanza.titoloBase(it.titolo) == "ho paura di uscire" })
        // Mai lo stesso artista due volte di fila (nella radio vera Salmo compare 14 volte su 50).
        assertTrue(r.zipWithNext().none { (a, c) -> Radio.artistaPrincipale(a) == Radio.artistaPrincipale(c) })
        assertEquals(radio.size - 1, r.size)   // si riordina, non si butta via niente di buono
    }

    @Test fun altreVersioniDelloStessoBranoEscono() {
        val radio = listOf(
            b("a", "Ho paura di uscire (Machete version)", "Salmo"),
            b("b", "HO PAURA DI USCIRE", "Salmo"),
            b("c", "Ho paura di uscire 2", "Salmo"),
            b("d", "Ho Paura Di Uscire - Live", "Salmo"),
            b("e", "Ho paura di uscire pt. 2", "Salmo", "Noyz Narcos"),
            b("f", "Mollami Pt.2", "Guè"),
            b("g", "90MIN", "Salmo"),
        )
        assertEquals(listOf("f", "g"), Radio.diversifica(radio, listOf(seme)).map { it.id })
    }

    @Test fun doppioniDentroLaRadioEGiaInCoda() {
        val radio = listOf(b("x", "Brivido (con Marracash)", "Guè"), b("y", "Brivido", "Guè"), b("z", "90MIN", "Salmo"), b("w", "LEI", "Marracash"))
        val presenti = listOf(seme, b("z2", "90MIN", "Salmo"))
        assertEquals(listOf("x", "w"), Radio.diversifica(radio, presenti).map { it.id })
    }

    @Test fun stessoBrano() {
        assertTrue(Radio.stessoBrano("Ho paura di uscire", "HO PAURA DI USCIRE (feat. X)"))
        assertTrue(Radio.stessoBrano("Ho paura di uscire", "Ho paura di uscire 2"))
        assertTrue(Radio.stessoBrano("Mollami", "Mollami Pt.2"))
        assertFalse(Radio.stessoBrano("Ho paura di uscire", "Ho paura"))
        assertFalse(Radio.stessoBrano("Lei", "Lei non sa"))
        assertFalse(Radio.stessoBrano("1999", "2000"))
    }

    @Test fun stessoArtistaSullaRadioVera() {
        val radio = Pagine.radio(json("next_radio_ho_paura"))
        val r = Radio.diversifica(radio, listOf(seme), ModoRadio.ARTISTA, seme)
        // Nella radio vera ci sono 14 brani di Salmo: il seme esce, restano gli altri 13 (anche quelli "con Fabri Fibra").
        assertEquals(13, r.size)
        assertTrue(r.all { "Salmo" in it.artisti })
        assertTrue(r.none { Rilevanza.titoloBase(it.titolo) == "ho paura di uscire" })
        assertTrue(r.any { it.titolo.startsWith("STAI ZITTO") })
        // Gli album si alternano finché si può (8 brani su 13 vengono dall'album "Playlist").
        val diFila = r.zipWithNext().count { (a, b) -> a.album == b.album }
        val diFilaPrima = radio.filter { "Salmo" in it.artisti && it.id != seme.id }.zipWithNext().count { (a, b) -> a.album == b.album }
        assertTrue("di fila $diFila, prima $diFilaPrima", diFila <= diFilaPrima)
    }

    @Test fun stessoArtistaPerIdAncheConNomeDiverso() {
        val s = Brano(Fonte.YOUTUBE_MUSIC, "s", "Brano", listOf("Salmo"), null, 200, null, idArtisti = listOf("UCsalmo"))
        val altro = Brano(Fonte.YOUTUBE_MUSIC, "a", "Altro", listOf("SALMO & Noyz"), null, 200, null, idArtisti = listOf("UCsalmo"))
        val no = Brano(Fonte.YOUTUBE_MUSIC, "n", "Niente", listOf("Guè"), null, 200, null, idArtisti = listOf("UCgue"))
        assertEquals(listOf("a"), Radio.diversifica(listOf(altro, no), listOf(s), ModoRadio.ARTISTA, s).map { it.id })
    }

    @Test fun inCodaDopoQuelliMessiAMano() {
        // corrente = 1; dopo ci sono due brani messi in coda a mano e poi la radio: il nuovo va in posizione 4.
        assertEquals(4, Radio.posizioneInCoda(1, listOf(false, false, true, true, false, false)))
        assertEquals(2, Radio.posizioneInCoda(1, listOf(false, false, false)))
        assertEquals(1, Radio.posizioneInCoda(0, listOf(false)))
        assertEquals(0, Radio.posizioneInCoda(-1, emptyList()))
    }
}
