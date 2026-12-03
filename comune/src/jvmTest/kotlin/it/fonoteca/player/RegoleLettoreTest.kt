package it.fonoteca.player

import it.fonoteca.dati.Ascolto
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * La tabella del lettore del telefono, letta da `app/.../player/Riproduzione.kt` (R), `ServizioFonoteca.kt` (S) e dal
 * comportamento di Media3 che il telefono usa: queste prove fissano il comportamento di oggi, stranezze comprese. Se
 * una prova cambia, cambia il telefono (o il PC smette di somigliargli): si decide con Claudio. Brani inventati.
 */
class RegoleLettoreTest {
    private fun yt(n: Int, durata: Int? = 200) = Brano(Fonte.YOUTUBE_MUSIC, "id$n", "Brano $n", listOf("Artista"), null, durata, null)
    private fun sc(n: Int) = Brano(Fonte.SOUNDCLOUD, "https://soundcloud.com/a/$n", "Brano sc $n", listOf("Artista"), null, 200, null)

    // ------------------------------------------------------------ Cronologia (S 141-146, 214-217, 246-267, 634)

    /** Un ascolto di [durata] secondi arrivato fino a [massimoMs], chiuso con [passaggio]. */
    private fun chiuso(massimoMs: Long, passaggio: PassaggioBrano, durata: Int? = 200): Ascolto? {
        val a = RegolaAscolto.apri(yt(1, durata), adesso = 1_000L)
        return RegolaAscolto.chiudi(RegolaAscolto.campiona(a, "yt:id1", massimoMs), passaggio)
    }

    @Test fun sottoICinqueSecondiNonSiRegistra() {
        // S 255-256: secondi = massimoMs / 1000 (troncato), sotto 5 non si registra: 4999 ms sono 4 s.
        assertNull(chiuso(4_999, PassaggioBrano.DA_SOLO))
        assertNull(chiuso(0, PassaggioBrano.USCITA))
        assertEquals(Ascolto(chiaveBrano = "yt:id1", inizio = 1_000L, secondi = 5, saltato = true), chiuso(5_000, PassaggioBrano.A_MANO))
        assertEquals(5, chiuso(5_999, PassaggioBrano.A_MANO)?.secondi)
    }

    @Test fun unSaltoPrimaDeiCinqueSecondiNonLasciaTraccia() {
        // Successivo premuto a 3 s: niente cronologia (S 217 chiude con completato = false, poi la soglia di S 256).
        assertNull(chiuso(3_000, PassaggioBrano.A_MANO))
        assertNull(RegolaAscolto.chiudi(RegolaAscolto.apri(yt(1), 0), PassaggioBrano.CODA_NUOVA))
        assertNull(RegolaAscolto.chiudi(null, PassaggioBrano.DA_SOLO))
    }

    @Test fun contaIlPuntoPiuAvantiRaggiuntoNonIlTempoAscoltato() {
        // S 144: massimoMs = max(massimoMs, posizione). Un salto a 90 s e poi indietro a 10 s resta 90 s.
        var a = RegolaAscolto.apri(yt(1), 0)
        for (pos in listOf(2_000L, 90_000L, 10_000L, 12_000L)) a = RegolaAscolto.campiona(a, "yt:id1", pos)
        assertEquals(90_000L, a?.massimoMs)
        // Un campione preso mentre suona già un altro brano non conta (S 144 confronta la voce in ascolto).
        assertEquals(90_000L, RegolaAscolto.campiona(a, "yt:id2", 150_000L)?.massimoMs)
        assertEquals(90, RegolaAscolto.chiudi(a, PassaggioBrano.DA_SOLO)?.secondi)
    }

    @Test fun saltatoPrimaDiTrentaSecondiEPrimaDiMetaBrano() {
        // S 259: saltato = !completato && secondi < 30 && (durata == 0 || secondi < durata / 2).
        assertEquals(true, chiuso(29_999, PassaggioBrano.A_MANO, durata = 200)?.saltato)
        assertEquals(false, chiuso(30_000, PassaggioBrano.A_MANO, durata = 200)?.saltato)
        // Brano di 50 s: metà = 25 s; a 25 s non è più saltato, a 24 s sì.
        assertEquals(false, chiuso(25_000, PassaggioBrano.A_MANO, durata = 50)?.saltato)
        assertEquals(true, chiuso(24_000, PassaggioBrano.A_MANO, durata = 50)?.saltato)
        // Metà con la divisione intera: 51 s → 25.
        assertEquals(false, chiuso(25_000, PassaggioBrano.A_MANO, durata = 51)?.saltato)
        // Durata ignota (null come 0 in S 258): basta essere sotto i 30 s.
        assertEquals(true, chiuso(29_000, PassaggioBrano.A_MANO, durata = null)?.saltato)
        assertEquals(false, chiuso(30_000, PassaggioBrano.A_MANO, durata = null)?.saltato)
    }

    @Test fun completatoSoloQuandoFinisceDaSolo() {
        // S 217: completato = motivo AUTO; l'incrocio passa AUTO (S 388), il salto al pronto SEEK (S 409), un giro di
        // "ripeti uno" REPEAT, la chiusura del servizio false (S 634): solo DA_SOLO è completato.
        assertEquals(false, chiuso(10_000, PassaggioBrano.DA_SOLO)?.saltato)
        for (p in listOf(PassaggioBrano.A_MANO, PassaggioBrano.RIPETI_UNO, PassaggioBrano.CODA_NUOVA, PassaggioBrano.USCITA)) {
            assertFalse(RegolaAscolto.completato(p))
            assertEquals(true, chiuso(10_000, p)?.saltato)
        }
        assertTrue(RegolaAscolto.completato(PassaggioBrano.DA_SOLO))
        // S 205: il passaggio al successivo dopo un errore ripetuto è seekToNextMediaItem (SEEK): A_MANO, non DA_SOLO.
        assertEquals(true, chiuso(10_000, PassaggioBrano.A_MANO)?.saltato)
        // Un giro di "ripeti uno" arrivato alla fine (oltre metà) non è completato ma neanche saltato.
        assertEquals(false, chiuso(150_000, PassaggioBrano.RIPETI_UNO)?.saltato)
    }

    @Test fun nessunBranoNessunAscolto() {
        // S 249: voce null (coda svuotata) = nessun ascolto aperto.
        assertNull(RegolaAscolto.apri(null, 0))
        assertEquals("sc:https://soundcloud.com/a/7", RegolaAscolto.apri(sc(7), 0)?.chiave)
        assertEquals(2_000L, RegolaAscolto.CAMPIONE_MS)
    }

    // ------------------------------------------------------------ Successivo, precedente, ripeti (R 101, 164-165)

    @Test fun successivoComeMedia3() {
        // seekToNextMediaItem: il brano dopo se c'è; dall'ultimo niente, con ripeti tutto il primo.
        assertEquals(1, OrdineCoda.successivo(0, 3, Ripeti.NO))
        assertNull(OrdineCoda.successivo(2, 3, Ripeti.NO))
        assertEquals(0, OrdineCoda.successivo(2, 3, Ripeti.TUTTO))
        // Ripeti uno per i tasti vale come no (commento S 344): Successivo cambia brano, dall'ultimo non va.
        assertEquals(1, OrdineCoda.successivo(0, 3, Ripeti.UNO))
        assertNull(OrdineCoda.successivo(2, 3, Ripeti.UNO))
        // Un brano solo con ripeti tutto: il successivo è lui stesso, cioè ricomincia da capo.
        assertEquals(0, OrdineCoda.successivo(0, 1, Ripeti.TUTTO))
        // Coda vuota o indice fuori: niente.
        assertNull(OrdineCoda.successivo(-1, 0, Ripeti.TUTTO))
        assertNull(OrdineCoda.successivo(3, 3, Ripeti.NO))
    }

    @Test fun allaFineDelBranoConRipeti() {
        // A fine brano: ripeti uno lo ripete (transizione REPEAT), ripeti tutto gira, ripeti no finisce la coda.
        assertEquals(1, OrdineCoda.allaFine(1, 3, Ripeti.UNO))
        assertEquals(2, OrdineCoda.allaFine(1, 3, Ripeti.NO))
        assertNull(OrdineCoda.allaFine(2, 3, Ripeti.NO))
        assertEquals(0, OrdineCoda.allaFine(2, 3, Ripeti.TUTTO))
        assertEquals(2, OrdineCoda.allaFine(2, 3, Ripeti.UNO))
        assertNull(OrdineCoda.allaFine(0, 0, Ripeti.UNO))
    }

    @Test fun ilCicloDiRipetiENoTuttoUno() {
        // R 246-248: OFF → ALL → ONE → OFF.
        assertEquals(Ripeti.TUTTO, OrdineCoda.ripetiDopo(Ripeti.NO))
        assertEquals(Ripeti.UNO, OrdineCoda.ripetiDopo(Ripeti.TUTTO))
        assertEquals(Ripeti.NO, OrdineCoda.ripetiDopo(Ripeti.UNO))
    }

    @Test fun precedenteOltreTreSecondiRicominciaDaCapo() {
        // seekToPrevious di Media3 (maxSeekToPreviousPosition = 3000): con un precedente ed entro 3000 ms si va al
        // precedente; oltre, il brano in ascolto da capo.
        val prima = OrdineCoda.precedente(1, 3, Ripeti.NO)
        assertEquals(0, prima)
        assertEquals(0, RegolaPrecedente.dove(1, 2_999, prima))
        assertEquals(0, RegolaPrecedente.dove(1, 3_000, prima))
        assertEquals(1, RegolaPrecedente.dove(1, 3_001, prima))
        // Sul primo brano senza ripeti: sempre da capo, anche a 0 ms.
        val nessuno = OrdineCoda.precedente(0, 3, Ripeti.NO)
        assertNull(nessuno)
        assertEquals(0, RegolaPrecedente.dove(0, 0, nessuno))
        // Con ripeti tutto, dal primo si va all'ultimo; ripeti uno vale come no.
        assertEquals(2, RegolaPrecedente.dove(0, 1_000, OrdineCoda.precedente(0, 3, Ripeti.TUTTO)))
        assertNull(OrdineCoda.precedente(0, 3, Ripeti.UNO))
    }

    @Test fun ilTastoPrecedenteEAttivoConUnBranoPrimaOOltreTreSecondi() {
        // R 101: haPrecedente = hasPreviousMediaItem || posizione > 3000 (maggiore stretto).
        assertTrue(RegolaPrecedente.haPrecedente(0, 0))
        assertFalse(RegolaPrecedente.haPrecedente(3_000, null))
        assertTrue(RegolaPrecedente.haPrecedente(3_001, null))
    }

    // ------------------------------------------------------------ Suona e brano già in ascolto (R 150-161)

    @Test fun ilBranoGiaInAscoltoNonRiparte() {
        // R 155-157: stessa chiave e lettore non IDLE né ENDED → solo play, e la coda NON si sostituisce.
        val lista = listOf(yt(1), yt(2), yt(3))
        assertEquals(SceltaSuona.GiaInAscolto, RegoleCoda.suona(lista, 1, "yt:id2", attivo = true))
        // In pausa è lo stesso (attivo vuol dire coda pronta, non "suona").
        assertTrue(RegoleCoda.giaInAscolto("yt:id2", yt(2), attivo = true))
        // Dopo un errore (IDLE) o a coda finita (ENDED) riparte da capo con la lista nuova.
        assertEquals(SceltaSuona.CodaNuova(1), RegoleCoda.suona(lista, 1, "yt:id2", attivo = false))
        // Un altro brano: coda nuova.
        assertEquals(SceltaSuona.CodaNuova(0), RegoleCoda.suona(lista, 0, "yt:id2", attivo = true))
        // Niente in ascolto.
        assertEquals(SceltaSuona.CodaNuova(2), RegoleCoda.suona(lista, 2, null, attivo = false))
    }

    @Test fun suonaConListaVuotaOIndiceFuori() {
        // R 151-152: lista vuota niente; indice limitato fra il primo e l'ultimo.
        assertEquals(SceltaSuona.Niente, RegoleCoda.suona(emptyList(), 0, null, attivo = false))
        assertEquals(SceltaSuona.CodaNuova(1), RegoleCoda.suona(listOf(yt(1), yt(2)), 7, null, attivo = false))
        assertEquals(SceltaSuona.CodaNuova(0), RegoleCoda.suona(listOf(yt(1), yt(2)), -3, null, attivo = false))
        // L'indice limitato vale anche per riconoscere il brano già in ascolto.
        assertEquals(SceltaSuona.GiaInAscolto, RegoleCoda.suona(listOf(yt(1), yt(2)), 7, "yt:id2", attivo = true))
    }

    // ------------------------------------------------------------ Suona dopo e In coda (R 168, 175-181)

    /** Una coda di prova: chiavi e origini insieme, con le due operazioni del telefono. */
    private class Coda(val voci: MutableList<Pair<String, OrigineVoce>>, val indice: Int) {
        fun suonaDopo(k: String) = voci.add(RegoleCoda.posizioneSuonaDopo(indice, voci.size), k to OrigineVoce.SCELTA)
        fun inCoda(vararg k: String) =
            voci.addAll(RegoleCoda.posizioneInCoda(indice, voci.map { it.second }), k.map { it to OrigineVoce.A_MANO })
        fun chiavi() = voci.map { it.first }
    }

    private fun coda(indice: Int, vararg voci: Pair<String, OrigineVoce>) = Coda(voci.toMutableList(), indice)

    @Test fun inCodaVaDopoQuelliMessiAManoEPrimaDellaRadio() {
        // Radio.posizioneInCoda (sorgenti/.../Radio.kt:93): dopo il corrente e dopo le voci A_MANO consecutive.
        val c = coda(0, "A" to OrigineVoce.SCELTA, "R1" to OrigineVoce.RADIO, "R2" to OrigineVoce.RADIO)
        c.inCoda("X")
        c.inCoda("Y", "Z")
        assertEquals(listOf("A", "X", "Y", "Z", "R1", "R2"), c.chiavi())
    }

    @Test fun suonaDopoVaSubitoDopoIlCorrente() {
        // R 168: indice + 1 (al massimo n), origine null (scelta), anche davanti a quelli messi in coda a mano.
        val c = coda(1, "A" to OrigineVoce.SCELTA, "B" to OrigineVoce.SCELTA, "M" to OrigineVoce.A_MANO, "C" to OrigineVoce.SCELTA)
        c.suonaDopo("X")
        assertEquals(listOf("A", "B", "X", "M", "C"), c.chiavi())
        assertEquals(OrigineVoce.SCELTA, c.voci[2].second)
        // Sull'ultimo brano va in fondo; con la coda vuota diventa la prima voce.
        assertEquals(3, RegoleCoda.posizioneSuonaDopo(2, 3))
        assertEquals(0, RegoleCoda.posizioneSuonaDopo(-1, 0))
        assertEquals(0, RegoleCoda.posizioneSuonaDopo(0, 0))
        // Con la coda vuota "In coda" mette i brani in testa: diventano la coda.
        assertEquals(0, RegoleCoda.posizioneInCoda(-1, emptyList()))
    }

    /**
     * STRANEZZA DEL TELEFONO, da NON correggere senza Claudio (mappa lettore-pc 2.5): "Suona dopo" mette il brano con
     * origine null (R 168), e "In coda" salta solo le voci A_MANO (R 178-179, Radio.posizioneInCoda): così un "In coda"
     * dato dopo un "Suona dopo" finisce PRIMA del brano di "Suona dopo". Il PC fa lo stesso per somigliare al telefono.
     */
    @Test fun stranezzaInCodaDopoSuonaDopoFiniscePrimaDiQuelBrano() {
        val c = coda(0, "A" to OrigineVoce.SCELTA, "B" to OrigineVoce.SCELTA, "C" to OrigineVoce.SCELTA)
        c.suonaDopo("X")
        assertEquals(listOf("A", "X", "B", "C"), c.chiavi())
        c.inCoda("Y")
        assertEquals(listOf("A", "Y", "X", "B", "C"), c.chiavi())
        // E il secondo "In coda" va dopo Y (A_MANO), sempre prima di X.
        c.inCoda("Z")
        assertEquals(listOf("A", "Y", "Z", "X", "B", "C"), c.chiavi())
    }

    // ------------------------------------------------------------ Radio a fine coda (S 566-615, 164-167, 172)

    @Test fun laRadioServeSulPenultimoESullUltimoSenzaRipeti() {
        // S 575-576: niente con ripeti, niente con la coda vuota, niente se indice < n - 2.
        assertFalse(RadioAFineCoda.serve(0, 3, Ripeti.NO))
        assertTrue(RadioAFineCoda.serve(1, 3, Ripeti.NO))
        assertTrue(RadioAFineCoda.serve(2, 3, Ripeti.NO))
        assertFalse(RadioAFineCoda.serve(2, 3, Ripeti.TUTTO))
        assertFalse(RadioAFineCoda.serve(2, 3, Ripeti.UNO))
        assertFalse(RadioAFineCoda.serve(-1, 0, Ripeti.NO))
        // Un brano solo: è già l'ultimo.
        assertTrue(RadioAFineCoda.serve(0, 1, Ripeti.NO))
    }

    @Test fun ilSemeEUltimoBranoDiYouTubeDalFondo() {
        // S 578-579: dal fondo la prima voce "yt:"; senza, l'ultima in assoluto (anche SoundCloud).
        assertEquals("id2", RadioAFineCoda.seme(listOf(yt(1), yt(2), sc(3), sc(4)))?.id)
        assertEquals(sc(4).id, RadioAFineCoda.seme(listOf(sc(3), sc(4)))?.id)
        assertNull(RadioAFineCoda.seme(emptyList()))
        // Il seme è l'ultimo della coda, non il brano in ascolto.
        assertEquals("id3", RadioAFineCoda.semeDaChiedere(listOf(yt(1), yt(2), yt(3)), 1, Ripeti.NO, emptySet(), false)?.id)
    }

    @Test fun loStessoSemeNonSiChiedeDueVolteSalvoACodaFinita() {
        // S 582: semiRadio.add(seme.id) falso (già usato) e non a coda finita → niente.
        val brani = listOf(yt(1), yt(2))
        assertNull(RadioAFineCoda.semeDaChiedere(brani, 1, Ripeti.NO, setOf("id2"), ripartiAllaFine = false))
        // S 164-167: a coda finita (STATE_ENDED con ripeti NO) si richiede anche lo stesso seme.
        assertEquals("id2", RadioAFineCoda.semeDaChiedere(brani, 1, Ripeti.NO, setOf("id2"), ripartiAllaFine = true)?.id)
        // Il seme già usato era un altro (la coda è cambiata in fondo): si chiede.
        assertEquals("id2", RadioAFineCoda.semeDaChiedere(brani, 1, Ripeti.NO, setOf("id1"), ripartiAllaFine = false)?.id)
        // Con ripeti o lontano dalla fine, niente anche a coda finita.
        assertNull(RadioAFineCoda.semeDaChiedere(brani, 1, Ripeti.TUTTO, emptySet(), ripartiAllaFine = true))
        assertNull(RadioAFineCoda.semeDaChiedere(listOf(yt(1), yt(2), yt(3)), 0, Ripeti.NO, emptySet(), false))
        assertNull(RadioAFineCoda.semeDaChiedere(emptyList(), 0, Ripeti.NO, emptySet(), true))
    }

    @Test fun ilModoNonDecideSeLaRadioVaChiesta() {
        // S 585-586: il modo si legge dopo la decisione e passa a CostruttoreRadio; anche Spenta chiede (risposta vuota,
        // senza rete: CostruttoreRadio.kt:34), e un seme SoundCloud vale solo per Dai preferiti (CostruttoreRadio.kt:36).
        // La decisione qui non ha il modo fra i dati: la stessa coda dà lo stesso seme in ogni modo.
        val soloSoundCloud = listOf(sc(1), sc(2))
        assertEquals(sc(2).id, RadioAFineCoda.semeDaChiedere(soloSoundCloud, 1, Ripeti.NO, emptySet(), false)?.id)
    }

    @Test fun allArrivoDeiBraniDellaRadio() {
        // S 590-594: nessun brano → si toglie il seme dai già usati e si riproverà.
        assertEquals(ArrivoRadio.RIPROVA_DOPO, RadioAFineCoda.arrivo(0, 3, 2, finita = true, ripartiAllaFine = true))
        // S 605-611: coda come prima (sul penultimo, che suona) → in fondo.
        assertEquals(ArrivoRadio.AGGIUNGI, RadioAFineCoda.arrivo(25, 3, 1, finita = false, ripartiAllaFine = false))
        assertEquals(ArrivoRadio.AGGIUNGI, RadioAFineCoda.arrivo(25, 3, 2, finita = false, ripartiAllaFine = false))
        // A coda finita: in fondo e si riparte dal primo nuovo (entrata lunga).
        assertEquals(ArrivoRadio.AGGIUNGI_E_RIPARTI, RadioAFineCoda.arrivo(25, 3, 2, finita = true, ripartiAllaFine = true))
        // Partita a fine coda ma la musica nel frattempo è ripresa: si riparte lo stesso dal primo nuovo (S 608).
        assertEquals(ArrivoRadio.AGGIUNGI_E_RIPARTI, RadioAFineCoda.arrivo(25, 3, 2, finita = false, ripartiAllaFine = true))
        // Finita mentre la richiesta (partita sul penultimo) era in corso: S 608 guarda anche lo stato ENDED.
        assertEquals(ArrivoRadio.AGGIUNGI_E_RIPARTI, RadioAFineCoda.arrivo(25, 3, 2, finita = true, ripartiAllaFine = false))
    }

    @Test fun allArrivoLaCodaSiEAllungataNelFrattempo() {
        // S 597-603: due o più brani dopo il corrente → non si aggiunge; uno solo e coda finita → si riparte dal brano
        // dopo (entrata lunga), senza aggiungere.
        assertEquals(ArrivoRadio.LASCIA, RadioAFineCoda.arrivo(25, 5, 2, finita = false, ripartiAllaFine = false))
        assertEquals(ArrivoRadio.RIPARTI_DAL_SUCCESSIVO, RadioAFineCoda.arrivo(25, 5, 2, finita = true, ripartiAllaFine = true))
        assertEquals(ArrivoRadio.RIPARTI_DAL_SUCCESSIVO, RadioAFineCoda.arrivo(25, 4, 2, finita = true, ripartiAllaFine = true))
        // Un brano solo dopo il corrente e musica che suona: si aggiunge.
        assertEquals(ArrivoRadio.AGGIUNGI, RadioAFineCoda.arrivo(25, 4, 2, finita = false, ripartiAllaFine = false))
    }

    @Test fun dopoUnCambioDiModoNienteDoppioni() {
        // R 234-235: si tengono i brani arrivati la cui chiave non è già in coda.
        val presenti = listOf(yt(1), yt(2), sc(3))
        assertEquals(listOf(yt(4), yt(5)), RadioAFineCoda.senzaDoppioni(listOf(yt(2), yt(4), sc(3), yt(5)), presenti))
    }

    // ------------------------------------------------------------ Casuale del PC (regola nuova, mappa 2.10)

    @Test fun casualeFaUnGiroSenzaRipetereEDaLoStessoOrdineConLoStessoSeme() {
        val chiavi = (0 until 8).map { "yt:id$it" }
        fun giro(seme: Long): List<Int> {
            val caso = Random(seme)
            var indice = 3
            val suonati = mutableListOf(chiavi[indice])
            val ordine = mutableListOf(indice)
            while (true) {
                val p = OrdineCasuale.successivo(chiavi, indice, suonati, Ripeti.NO, caso) ?: break
                assertFalse(p.giroNuovo)
                indice = p.indice; suonati += chiavi[indice]; ordine += indice
            }
            return ordine
        }
        val a = giro(42)
        assertEquals((0 until 8).toSet(), a.toSet())
        assertEquals(8, a.size)
        assertEquals(a, giro(42))
        assertNotEquals(a, giro(7))
    }

    @Test fun casualeAFineGiroConRipetiTuttoNeCominciaUnAltro() {
        val chiavi = listOf("yt:a", "yt:b", "yt:c")
        val tutti = listOf("yt:a", "yt:b", "yt:c")
        val p = OrdineCasuale.successivo(chiavi, 2, tutti, Ripeti.TUTTO, Random(1))
        assertTrue(p!!.giroNuovo)
        assertNotEquals(2, p.indice)
        // Ripeti no o uno (per i tasti come no): giro finito = coda finita.
        assertNull(OrdineCasuale.successivo(chiavi, 2, tutti, Ripeti.NO, Random(1)))
        assertNull(OrdineCasuale.successivo(chiavi, 2, tutti, Ripeti.UNO, Random(1)))
        // A fine brano ripeti uno ripete.
        assertEquals(OrdineCasuale.Passo(2), OrdineCasuale.allaFine(chiavi, 2, tutti, Ripeti.UNO, Random(1)))
        // Un brano solo con ripeti tutto: ricomincia lui.
        assertEquals(OrdineCasuale.Passo(0, giroNuovo = true), OrdineCasuale.successivo(listOf("yt:a"), 0, listOf("yt:a"), Ripeti.TUTTO, Random(1)))
        // Coda vuota: niente.
        assertNull(OrdineCasuale.successivo(emptyList(), -1, emptyList(), Ripeti.TUTTO, Random(1)))
    }

    @Test fun casualeHaSuccessivoSenzaConsumareIlCaso() {
        val chiavi = listOf("yt:a", "yt:b", "yt:c")
        val giri = listOf(listOf("yt:a"), listOf("yt:a", "yt:b"), chiavi, listOf("yt:c", "yt:a", "yt:b"))
        for (r in Ripeti.entries) for (i in -1..3) for (g in giri) {
            assertEquals(OrdineCasuale.successivo(chiavi, i, g, r, Random(1)) != null, OrdineCasuale.haSuccessivo(chiavi, i, g, r))
        }
        assertFalse(OrdineCasuale.haSuccessivo(emptyList(), -1, emptyList(), Ripeti.TUTTO))
    }

    @Test fun casualePrecedenteEIlBranoSuonatoPrima() {
        val chiavi = listOf("yt:a", "yt:b", "yt:c", "yt:d")
        // Suonati c, a, d (in ascolto d, indice 3): prima c'era a.
        assertEquals(0, OrdineCasuale.precedente(chiavi, 3, listOf("yt:c", "yt:a", "yt:d")))
        // a tolto dalla coda nel frattempo: si torna a c.
        assertEquals(1, OrdineCasuale.precedente(listOf("yt:b", "yt:c", "yt:d"), 2, listOf("yt:c", "yt:a", "yt:d")))
        // Primo del giro: nessun precedente (il tasto allora ricomincia da capo, RegolaPrecedente).
        assertNull(OrdineCasuale.precedente(chiavi, 3, listOf("yt:d")))
        // Un brano aggiunto dopo l'inizio del giro è fra quelli che possono uscire.
        val conNuovo = chiavi + "yt:e"
        assertEquals(OrdineCasuale.Passo(4), OrdineCasuale.successivo(conNuovo, 3, chiavi, Ripeti.NO, Random(1)))
    }

    // ------------------------------------------------------------ Errori (S 183-207, 154, 172)

    @Test fun primoErroreRiprovaPoiSaltaAlTerzoBranoDiFilaSiFerma() {
        // S 192-205: primo errore su un brano → riprova; secondo → salta (contando i brani saltati di fila); al terzo
        // brano di fila → pausa e il conto torna a zero.
        var conto = ContoErrori()
        val azioni = mutableListOf<AzioneErrore>()
        for (k in listOf("yt:a", "yt:a", "yt:b", "yt:b", "yt:c", "yt:c")) {
            val e = RegolaErrori.errore(conto, k, haSuccessivo = true)
            azioni += e.azione; conto = e.conto
        }
        assertEquals(listOf(AzioneErrore.RIPROVA, AzioneErrore.SALTA, AzioneErrore.RIPROVA, AzioneErrore.SALTA,
            AzioneErrore.RIPROVA, AzioneErrore.FERMATI), azioni)
        assertEquals(0, conto.saltatiDiFila)
        assertEquals(3, RegolaErrori.BRANI_DI_FILA)
    }

    @Test fun quandoQualcosaSuonaIlContoDiFilaRiparte() {
        // S 154: braniSaltatiDiFila = 0 quando il lettore suona; i riprovati invece restano fino a una coda nuova (S 172: ogni PLAYLIST_CHANGED, anche brano in ascolto tolto).
        var conto = RegolaErrori.errore(ContoErrori(), "yt:a", true).conto
        conto = RegolaErrori.errore(conto, "yt:a", true).conto
        assertEquals(1, conto.saltatiDiFila)
        conto = RegolaErrori.suona(conto)
        assertEquals(ContoErrori(riprovati = setOf("yt:a"), saltatiDiFila = 0), conto)
        // Lo stesso brano che si rompe di nuovo con la stessa coda: niente riprova, si salta subito.
        assertEquals(AzioneErrore.SALTA, RegolaErrori.errore(conto, "yt:a", true).azione)
        // Con una coda nuova si riprova di nuovo.
        assertEquals(AzioneErrore.RIPROVA, RegolaErrori.errore(RegolaErrori.codaNuova(conto), "yt:a", true).azione)
    }

    @Test fun erroreRipetutoSenzaBranoDopoResta() {
        // S 195 e 202: il conto cresce prima di guardare il successivo; senza successivo non si fa niente.
        val c1 = RegolaErrori.errore(ContoErrori(riprovati = setOf("yt:z")), "yt:z", haSuccessivo = false)
        assertEquals(AzioneErrore.RESTA, c1.azione)
        assertEquals(1, c1.conto.saltatiDiFila)
        // S 164-166: il lettore resta in IDLE, non arriva a ENDED: non è una coda finita, la radio con ripartiAllaFine
        // non va chiesta (il Motore del PC, che chiama allaFine, deve tenerne conto nella W6a).
        // Ma se è il terzo di fila ci si ferma comunque.
        val c3 = RegolaErrori.errore(ContoErrori(riprovati = setOf("yt:z"), saltatiDiFila = 2), "yt:z", haSuccessivo = false)
        assertEquals(AzioneErrore.FERMATI, c3.azione)
    }

    @Test fun youTubeCheRifiutaFermaSubito() {
        // Solo PC (Motore.erroreBrano, pc/.../suono/Motore.kt:622-633): con il Vigile in pausa ci si ferma subito,
        // senza riprovare e senza contare il brano fra i riprovati.
        val e = RegolaErrori.errore(ContoErrori(saltatiDiFila = 1), "yt:a", haSuccessivo = true, rifiuto = true)
        assertEquals(Pair(AzioneErrore.FERMATI, ContoErrori()), e.azione to e.conto)
    }
}
