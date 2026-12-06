package it.fonoteca.player

import it.fonoteca.dati.Ascolto
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

/**
 * La cronologia del telefono dalla W14: conta solo i secondi suonati davvero in questa sessione, come la W7d del PC.
 * Decisione di Claudio del 03/12, confermata il 06/12 col via alla W14: il punto salvato della coda ripristinata non è
 * un ascolto. Gli eventi sono quelli che manda ServizioFonoteca: apri al cambio di brano, suona quando il lettore parte,
 * il campione ogni 2 s (anche in pausa), i salti nel brano, chiudi al cambio successivo o all'uscita. Brani inventati.
 */
class AscoltoSuonatoTest {
    private var adesso = 1_000_000L
    private val ascolto = AscoltoSuonato { adesso }
    private val brano = Brano(Fonte.YOUTUBE_MUSIC, "id1", "Brano 1", listOf("Artista"), null, 200, null)
    private val altro = Brano(Fonte.YOUTUBE_MUSIC, "id2", "Brano 2", listOf("Artista"), null, 180, null)

    /** I campioni di ogni 2 s mentre il lettore resta fermo a [posizioneMs]. */
    private fun fermoA(posizioneMs: Long, campioni: Int = 10, id: String = "yt:id1") = repeat(campioni) {
        adesso += RegolaAscolto.CAMPIONE_MS
        ascolto.campiona(id, posizioneMs)
    }

    /** Il lettore suona da [daMs] a [aMs], con un campione ogni 2 s. */
    private fun suonaDa(daMs: Long, aMs: Long, id: String = "yt:id1") {
        var p = daMs
        while (p < aMs) {
            p = minOf(aMs, p + RegolaAscolto.CAMPIONE_MS)
            adesso += RegolaAscolto.CAMPIONE_MS
            ascolto.campiona(id, p)
        }
    }

    @Test fun aprireEChiudereLAppSenzaPlayNonScriveNiente() {
        // Due aperture con la coda ripristinata sul brano a 2:00, senza toccare play: prima della W14 ognuna scriveva 120 s.
        repeat(2) {
            ascolto.apri("yt:id1", brano, posizioneMs = 120_000, staSuonando = false)
            fermoA(120_000)
            assertNull(ascolto.chiudi(completato = false))
        }
    }

    @Test fun cambiareBranoSenzaSuonareNonScriveNiente() {
        ascolto.apri("yt:id1", brano, posizioneMs = 120_000, staSuonando = false)
        fermoA(120_000)
        assertNull(ascolto.chiudi(completato = false))
        ascolto.apri("yt:id2", altro, posizioneMs = 0, staSuonando = false)
        fermoA(0, id = "yt:id2")
        assertNull(ascolto.chiudi(completato = false))
    }

    @Test fun ripristinatoADueMinutiSuonatoDieciSecondiPoiSuccessivo() {
        ascolto.apri("yt:id1", brano, posizioneMs = 120_000, staSuonando = false)
        fermoA(120_000, campioni = 3)
        val play = adesso
        ascolto.suona()
        suonaDa(120_000, 130_000)
        // 10 s suonati, sopra la soglia dei 5: si registra. "Saltato" resta quello di sempre, dalla posizione raggiunta
        // (2:10, oltre i 30 s): non saltato. L'inizio è l'ora del primo suono.
        assertEquals(Ascolto(chiaveBrano = "yt:id1", inizio = play, secondi = 10, saltato = false), ascolto.chiudi(completato = false)?.riga)
    }

    @Test fun sottoICinqueSecondiSuonatiNonSiRegistraAncheSeLaPosizioneEOltre() {
        ascolto.apri("yt:id1", brano, posizioneMs = 120_000, staSuonando = false)
        ascolto.suona()
        suonaDa(120_000, 124_000)
        assertNull(ascolto.chiudi(completato = false))
    }

    @Test fun unSaltoPrimaDelPlaySpostaIlPuntoDiPartenza() {
        ascolto.apri("yt:id1", brano, posizioneMs = 120_000, staSuonando = false)
        ascolto.salto(120_000, 30_000)
        ascolto.suona()
        suonaDa(30_000, 42_000)
        assertEquals(12, ascolto.chiudi(completato = false)?.riga?.secondi)
    }

    @Test fun unSaltoIndietroDopoIlPlayChiudeIlTrattoESommaISecondi() {
        ascolto.apri("yt:id1", brano, posizioneMs = 120_000, staSuonando = false)
        ascolto.suona()
        suonaDa(120_000, 130_000)
        ascolto.salto(131_000, 60_000)
        suonaDa(60_000, 70_000)
        // 11 s fino al salto (la posizione del salto conta anche fra due campioni) più 10 s dopo.
        assertEquals(21, ascolto.chiudi(completato = false)?.riga?.secondi)
    }

    @Test fun unSaltoIndietroRestandoSopraIlPuntoDiPartenzaNonChiudeIlTratto() {
        ascolto.apri("yt:id1", brano, posizioneMs = 120_000, staSuonando = false)
        ascolto.suona()
        suonaDa(120_000, 130_000)
        ascolto.salto(131_000, 125_000)
        suonaDa(125_000, 128_000)
        // Il tratto resta uno solo, da 2:00 al punto più avanti (2:10): 10 s.
        assertEquals(10, ascolto.chiudi(completato = false)?.riga?.secondi)
    }

    @Test fun unSaltoAvantiDopoIlPlayContaFinoAlPuntoRaggiunto() {
        ascolto.apri("yt:id1", brano, posizioneMs = 120_000, staSuonando = false)
        ascolto.suona()
        suonaDa(120_000, 130_000)
        ascolto.salto(130_000, 160_000)
        suonaDa(160_000, 170_000)
        // Come sul PC (MemoriaLettoreTest): un salto in avanti non chiude il tratto, che arriva fino al punto più avanti.
        assertEquals(50, ascolto.chiudi(completato = false)?.riga?.secondi)
    }

    @Test fun iCampioniDiUnAltraVoceNonContano() {
        ascolto.apri("yt:id1", brano, posizioneMs = 0, staSuonando = true)
        suonaDa(0, 60_000, id = "yt:id2")
        assertNull(ascolto.chiudi(completato = true))
    }

    @Test fun siChiudeUnaVoltaSola() {
        ascolto.apri("yt:id1", brano, posizioneMs = 0, staSuonando = true)
        suonaDa(0, 60_000)
        assertEquals(60, ascolto.chiudi(completato = true)?.riga?.secondi)
        assertNull(ascolto.chiudi(completato = true))
    }

    @Test fun ilBranoSenzaDatiNonSiScrive() {
        ascolto.apri("yt:id1", null, posizioneMs = 0, staSuonando = true)
        suonaDa(0, 60_000)
        assertNull(ascolto.chiudi(completato = true))
    }

    @Test fun saltatoECompletatoComeSempre() {
        ascolto.apri("yt:id1", brano, posizioneMs = 0, staSuonando = false)
        ascolto.suona()
        suonaDa(0, 8_000)
        assertEquals(true, ascolto.chiudi(completato = false)?.riga?.saltato)
        ascolto.apri("yt:id1", brano, posizioneMs = 0, staSuonando = false)
        ascolto.suona()
        suonaDa(0, 8_000)
        assertEquals(false, ascolto.chiudi(completato = true)?.riga?.saltato)
    }

    /**
     * Un brano che entra già suonando (passaggio da solo, incrocio, brano dopo già pronto) e parte da zero scrive la
     * stessa riga di prima della W14 (RegolaAscolto con tutti i campioni), anche con pause e salti in avanti.
     */
    @Test fun unBranoDallInizioScriveLaRigaDiPrima() {
        repeat(300) { seme ->
            val r = Random(seme)
            val durata = r.nextInt(20, 400)
            val b = Brano(Fonte.YOUTUBE_MUSIC, "id1", "Brano 1", listOf("Artista"), null, durata, null)
            val inizio = adesso
            ascolto.apri("yt:id1", b, posizioneMs = 0, staSuonando = true)
            var prima = RegolaAscolto.apri(b, inizio)
            var p = 0L
            repeat(r.nextInt(0, 120)) {
                p += when (r.nextInt(6)) {
                    0 -> 0L
                    1 -> r.nextLong(0, 30_000)
                    else -> RegolaAscolto.CAMPIONE_MS
                }
                adesso += RegolaAscolto.CAMPIONE_MS
                ascolto.campiona("yt:id1", p)
                prima = RegolaAscolto.campiona(prima, "yt:id1", p)
            }
            val completato = r.nextBoolean()
            assertEquals("seme $seme", RegolaAscolto.chiudi(prima, if (completato) PassaggioBrano.DA_SOLO else PassaggioBrano.A_MANO), ascolto.chiudi(completato)?.riga)
        }
    }
}
