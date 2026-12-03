package it.fonoteca.pc.lettore

import it.fonoteca.pc.suono.MotivoFermata
import it.fonoteca.player.RicercaRadio
import it.fonoteca.player.Ripeti
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.ModoRadio
import kotlin.random.Random
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Il LettorePc sopra il Motore finto (W6a, L3 della mappa lettore-pc): i comandi di Lettore uno per uno con gli
 * scenari del telefono (tabella 2.5), il successivo detto sempre al Motore, gli errori decisi dal Motore, la coda
 * ripristinata, nessuna richiesta senza play, il brano in ascolto tolto dalla coda. Eventi su un dispatcher di prova:
 * niente rete, niente suono, niente finestra.
 */
class LettorePcTest {
    private val tempo = TestCoroutineScheduler()
    private val motore = MotoreFinto()
    private val ganci = GanciFinti()
    private val l = LettorePc(motore, StandardTestDispatcher(tempo), ganci, Random(7), orologio = { tempo.currentTime })
    private val cambi = mutableListOf<String?>().also { c -> l.alCambioBrano += { b -> c += b?.id } }

    @After fun chiudi() = l.close()

    private fun b(id: String, secondi: Int = 200) = Brano(Fonte.YOUTUBE_MUSIC, id, "Brano $id", listOf("Artista $id"), null, secondi, null)
    private val A = b("a"); private val B = b("b"); private val C = b("c"); private val D = b("d"); private val E = b("e"); private val F = b("f")
    private val X = b("x"); private val Y = b("y"); private val Z = b("z"); private val W = b("w")
    private val R1 = b("r1"); private val R2 = b("r2"); private val R3 = b("r3")

    /** Esegue gli eventi arrivati (sul PC lo farebbe il thread di Swing). */
    private fun eventi() = tempo.runCurrent()

    private fun suonaEConferma(brani: List<Brano>, indice: Int = 0) {
        l.suona(brani, indice); motore.confermaApertura(); eventi()
    }

    private fun ids() = l.coda.value.brani.map { it.id }
    private fun daRadio() = l.coda.value.daRadio
    private fun ultimo() = motore.comandi.last()
    private fun pulisci() = motore.comandi.clear()

    /** Il penultimo brano chiede la radio a fine coda: arrivano [brani] (origine radio, in fondo). */
    private fun rispondiRadio(brani: List<Brano>) { ganci.radio.last().risposta(brani); eventi() }

    // ---------------------------------------------------------------- Suona

    @Test fun suonaFaUnaCodaNuovaEApreIlBranoToccato() {
        l.suona(listOf(A, B, C), 1)
        assertEquals(listOf("apri b da 0"), motore.comandi)
        assertEquals(listOf("a", "b", "c"), ids())
        assertEquals(1, l.coda.value.indice)
        assertEquals("yt:b", l.inAscolto.value)
        assertEquals(B, l.stato.value.brano)
        assertTrue(l.stato.value.inRiproduzione)
        assertEquals(listOf<String?>("b"), cambi)
        motore.confermaApertura(); eventi()
        assertEquals("successivo c", ultimo())
        assertTrue(l.stato.value.haSuccessivo && l.stato.value.haPrecedente)
        assertEquals(200_000L, l.stato.value.durataMs)
    }

    @Test fun suonaUnaListaVuotaNonFaNienteEUnIndiceFuoriSiFermaAllUltimo() {
        l.suona(emptyList(), 0)
        assertTrue(motore.comandi.isEmpty()); assertNull(l.stato.value.brano)
        l.suona(listOf(A, B), 9)
        assertEquals(listOf("apri b da 0"), motore.comandi)
    }

    @Test fun toccareIlBranoInAscoltoNonLoFaRipartireNeCambiaLaCoda() {
        suonaEConferma(listOf(A, B, C))
        l.playPausa(); pulisci()
        l.suona(listOf(X, A), 1)
        assertEquals("in pausa: solo play", listOf("riprendi"), motore.comandi)
        assertEquals(listOf("a", "b", "c"), ids())
        l.suona(listOf(A), 0)
        assertEquals("mentre suona: niente", listOf("riprendi"), motore.comandi)
    }

    @Test fun aCodaFinitaToccareLoStessoBranoRifaLaCoda() {
        suonaEConferma(listOf(A))
        motore.finisceDaSolo(); eventi()
        assertFalse(l.stato.value.inRiproduzione)
        assertEquals("il brano resta, fermo", A, l.stato.value.brano)
        pulisci()
        l.suona(listOf(A, B), 0)
        assertEquals(listOf("apri a da 0"), motore.comandi)
        assertEquals(listOf("a", "b"), ids())
    }

    // ---------------------------------------------------------------- Play, salti, brani

    @Test fun playPausaAlternaPausaERipresa() {
        suonaEConferma(listOf(A, B)); pulisci()
        l.playPausa()
        assertFalse(l.stato.value.inRiproduzione)
        l.playPausa()
        assertTrue(l.stato.value.inRiproduzione)
        assertEquals(listOf("pausa", "riprendi"), motore.comandi)
    }

    @Test fun vaiASaltaNelBrano() {
        suonaEConferma(listOf(A, B)); pulisci()
        l.vaiA(42_000)
        assertEquals(listOf("salta 42000"), motore.comandi)
        assertEquals(42_000L, l.stato.value.posizioneMs)
    }

    @Test fun vaiAlBranoApreQuelBranoEPerLoStessoTornaACapo() {
        suonaEConferma(listOf(A, B, C)); pulisci()
        l.vaiAlBrano(2)
        assertEquals(listOf("apri c da 0"), motore.comandi)
        assertEquals(2, l.coda.value.indice)
        assertEquals(listOf<String?>("a", "c"), cambi)
        motore.confermaApertura(); eventi(); l.playPausa(); pulisci()
        l.vaiAlBrano(2)
        assertEquals("lo stesso brano: da capo e play, senza cambio", listOf("salta 0", "riprendi"), motore.comandi)
        assertEquals(listOf<String?>("a", "c"), cambi)
        l.vaiAlBrano(9)
        assertEquals(2, motore.comandi.size)
    }

    @Test fun successivoVaAlBranoDopoESenzaRipetiSiFermaAllUltimo() {
        suonaEConferma(listOf(A, B, C)); pulisci()
        l.successivo()
        assertEquals("il successivo che il Motore conosce già passa con prossimo()", listOf("prossimo"), motore.comandi)
        assertEquals(B, l.stato.value.brano)
        motore.confermaApertura(); eventi()
        assertEquals("successivo c", ultimo())
        l.vaiAlBrano(2); motore.confermaApertura(); eventi(); pulisci()
        assertFalse(l.stato.value.haSuccessivo)
        l.successivo()
        assertTrue("all'ultimo senza ripeti non fa niente", motore.comandi.isEmpty())
        l.cambiaRipeti(); pulisci()
        assertTrue(l.stato.value.haSuccessivo)
        l.successivo()
        assertEquals("con ripeti tutto dall'ultimo al primo", listOf("prossimo"), motore.comandi)
        motore.confermaApertura(); eventi()
        assertEquals(0, l.coda.value.indice)
    }

    @Test fun successivoConRipetiUnoApreIlBranoDopoNonQuelloDelMotore() {
        suonaEConferma(listOf(A, B, C))
        l.cambiaRipeti(); l.cambiaRipeti(); pulisci()
        assertEquals(Ripeti.UNO, l.stato.value.ripeti)
        assertEquals("con ripeti uno il Motore ha lo stesso brano come successivo", A, motore.successivo)
        l.successivo()
        assertEquals(listOf("apri b da 0"), motore.comandi)
    }

    @Test fun ilSuccessivoConProssimoAspettaLaConfermaENonCambiaIlSuccessivoNelFrattempo() {
        suonaEConferma(listOf(A, B, C)); pulisci()
        l.successivo()
        // Arriva ancora la posizione di a: non vale, il Motore sta passando a b.
        motore.posizione(150_000); eventi()
        assertEquals(0L, l.stato.value.posizioneMs)
        // Un cambio di coda mentre prossimo() è in volo non tocca il successivo del Motore (andrebbe lì e non a b).
        l.aggiungiInCoda(X)
        assertEquals(listOf("prossimo"), motore.comandi)
        motore.confermaApertura(); eventi()
        assertEquals("alla conferma il brano dopo b, che adesso è x", listOf("prossimo", "successivo x"), motore.comandi)
        motore.posizione(1_000); eventi()
        assertEquals(1_000L, l.stato.value.posizioneMs)
        assertEquals(listOf<String?>("a", "b"), cambi)
    }

    @Test fun ilPassaggioDaSoloArrivatoPrimaDiProssimoValeComeConferma() {
        suonaEConferma(listOf(A, B, C)); pulisci()
        // Il Motore passa da solo a b; il suo evento arriva dopo il tasto Successivo.
        motore.finisceDaSolo()
        l.successivo()
        assertEquals(listOf("prossimo"), motore.comandi)
        eventi()
        assertEquals(1, l.coda.value.indice)
        assertEquals("risposta alla conferma", "successivo c", ultimo())
        assertEquals(listOf<String?>("a", "b"), cambi)
        motore.posizione(2_000); eventi()
        assertEquals("gli eventi tornano a valere", 2_000L, l.stato.value.posizioneMs)
    }

    @Test fun unaCodaNuovaLoDiceAlMotore() {
        assertEquals(0, motore.codeNuove)
        suonaEConferma(listOf(A, B))
        assertEquals(1, motore.codeNuove)
        l.vaiAlBrano(1); l.successivo(); l.aggiungiInCoda(C)
        assertEquals("solo le code nuove", 1, motore.codeNuove)
        l.suona(listOf(C, D))
        assertEquals(2, motore.codeNuove)
    }

    @Test fun laFermataArrivaAiGanci() {
        suonaEConferma(listOf(A, B))
        motore.fermata(MotivoFermata.TRE_BRANI_ROTTI); eventi()
        assertEquals(listOf(MotivoFermata.TRE_BRANI_ROTTI), ganci.fermate)
    }

    /** W7c: la pausa del timer (scaduto, o a fine brano dopo il passaggio al brano dopo) è una pausa: play riprende. */
    @Test fun laPausaDelTimerMetteInPausaEPlayRiprende() {
        suonaEConferma(listOf(A, B, C))
        motore.pausaDelTimer(); eventi()
        assertFalse(l.stato.value.inRiproduzione)
        assertEquals(A, l.stato.value.brano)
        pulisci()
        l.playPausa()
        assertEquals(listOf("riprendi"), motore.comandi)
        assertTrue(l.stato.value.inRiproduzione)
        // A fine brano: prima il passaggio da solo a b, poi la pausa; il brano in ascolto è b, fermo.
        motore.finisceDaSolo(); motore.pausaDelTimer(); eventi()
        assertEquals(B, l.stato.value.brano)
        assertEquals(1, l.coda.value.indice)
        assertFalse(l.stato.value.inRiproduzione)
        assertEquals(listOf<String?>("a", "b"), cambi)
        pulisci()
        l.playPausa()
        assertEquals(listOf("riprendi"), motore.comandi)
    }

    @Test fun successivoInPausaCambiaBranoSenzaFarloSuonare() {
        suonaEConferma(listOf(A, B)); l.playPausa(); pulisci()
        l.successivo()
        assertEquals(listOf("apri b da 0 fermo"), motore.comandi)
        assertFalse(l.stato.value.inRiproduzione)
    }

    @Test fun precedenteEntroTreSecondiTornaIndietroOltreRicominciaDaCapo() {
        suonaEConferma(listOf(A, B, C), 1); pulisci()
        motore.posizione(3000); eventi()
        l.precedente()
        assertEquals("a 3000 ms ancora indietro", listOf("apri a da 0"), motore.comandi)
        l.vaiAlBrano(1); motore.confermaApertura(); eventi(); pulisci()
        motore.posizione(3001); eventi()
        l.precedente()
        assertEquals("oltre 3 s: da capo", listOf("salta 0"), motore.comandi)
        assertEquals(1, l.coda.value.indice)
        assertEquals(listOf<String?>("b", "a", "b"), cambi)
    }

    @Test fun precedenteSulPrimoSenzaRipetiRicominciaConRipetiTuttoVaAllUltimo() {
        suonaEConferma(listOf(A, B, C)); pulisci()
        assertFalse(l.stato.value.haPrecedente)
        l.precedente()
        assertEquals(listOf("salta 0"), motore.comandi)
        l.cambiaRipeti(); pulisci()
        assertTrue(l.stato.value.haPrecedente)
        l.precedente()
        assertEquals(listOf("apri c da 0"), motore.comandi)
    }

    // ---------------------------------------------------------------- Suona dopo, In coda

    @Test fun suonaDopoMetteIlBranoSubitoDopoSenzaFarPartireNiente() {
        suonaEConferma(listOf(A, B, C)); pulisci()
        l.suonaDopo(X)
        assertEquals(listOf("a", "x", "b", "c"), ids())
        assertEquals(listOf(false, false, false, false), daRadio())
        assertEquals("il successivo cambia, niente parte", listOf("successivo x"), motore.comandi)
        assertEquals(0, l.coda.value.indice)
    }

    @Test fun inCodaVaDopoQuelliAManoPrimaDellaRadioEDopoSuonaDopoFiniscePrima() {
        suonaEConferma(listOf(A, B))
        rispondiRadio(listOf(R1, R2))
        assertEquals(listOf("a", "b", "r1", "r2"), ids())
        assertEquals(listOf(false, false, true, true), daRadio())
        l.aggiungiInCoda(X)
        l.aggiungiInCoda(listOf(Y))
        assertEquals("dopo il corrente e dopo quelli a mano", listOf("a", "x", "y", "b", "r1", "r2"), ids())
        l.suonaDopo(Z)
        l.aggiungiInCoda(W)
        assertEquals("la stranezza del telefono: In coda prima del brano di Suona dopo",
            listOf("a", "w", "z", "x", "y", "b", "r1", "r2"), ids())
        assertEquals(listOf(false, false, false, false, false, false, true, true), daRadio())
    }

    // ---------------------------------------------------------------- Togli, sposta

    @Test fun togliereUnaVoceCheNonSuonaTieneIlBranoInAscolto() {
        suonaEConferma(listOf(A, B, C, D), 1); pulisci()
        l.togli(0)
        assertEquals(listOf("b", "c", "d"), ids()); assertEquals(0, l.coda.value.indice)
        l.togli(1)
        assertEquals(listOf("b", "d"), ids())
        assertEquals(listOf("successivo c", "successivo d"), motore.comandi)
        l.togli(7)
        assertEquals(2, motore.comandi.size)
    }

    @Test fun togliereIlBranoInAscoltoPassaAlBranoDopo() {
        suonaEConferma(listOf(A, B, C), 1); pulisci()
        l.togli(1)
        assertEquals(listOf("a", "c"), ids())
        assertEquals(1, l.coda.value.indice)
        assertEquals(listOf("apri c da 0"), motore.comandi)
        assertTrue(l.stato.value.inRiproduzione)
        assertEquals(listOf<String?>("b", "c"), cambi)
    }

    @Test fun togliereIlBranoInAscoltoInPausaLasciaFermoQuelloDopo() {
        suonaEConferma(listOf(A, B, C), 1); l.playPausa(); pulisci()
        l.togli(1)
        assertEquals(listOf("apri c da 0 fermo"), motore.comandi)
        assertFalse(l.stato.value.inRiproduzione)
    }

    @Test fun togliereLUltimoInAscoltoVaAlPrimoFermoComeAFineCoda() {
        suonaEConferma(listOf(A, B, C), 2); pulisci()
        l.togli(2)
        assertEquals(listOf("a", "b"), ids())
        assertEquals(0, l.coda.value.indice)
        assertEquals(listOf("apri a da 0 fermo"), motore.comandi)
        assertFalse(l.stato.value.inRiproduzione)
        l.playPausa()
        assertEquals("play riparte da capo", "riprendi", ultimo())
        assertTrue(l.stato.value.inRiproduzione)
    }

    @Test fun togliereLUltimoConRipetiTuttoGiraAlPrimoESuona() {
        l.cambiaRipeti()
        suonaEConferma(listOf(A, B, C), 2); pulisci()
        l.togli(2)
        assertEquals(listOf("apri a da 0"), motore.comandi)
        assertTrue(l.stato.value.inRiproduzione)
    }

    @Test fun togliereLUnicoBranoSvuotaLaCodaEFermaIlMotore() {
        suonaEConferma(listOf(A)); pulisci()
        l.togli(0)
        assertEquals(listOf("ferma"), motore.comandi)
        assertNull(l.stato.value.brano); assertNull(l.inAscolto.value)
        assertEquals(-1, l.coda.value.indice)
        assertEquals(listOf("a", null), cambi)
    }

    @Test fun spostareUnaVoceLasciaSeguireIlBranoInAscolto() {
        suonaEConferma(listOf(A, B, C, D), 1); pulisci()
        l.sposta(1, 3)
        assertEquals(listOf("a", "c", "d", "b"), ids())
        assertEquals(3, l.coda.value.indice)
        assertEquals(listOf("successivo nessuno"), motore.comandi)
        assertFalse(l.stato.value.haSuccessivo)
        l.sposta(0, 0); l.sposta(0, 9)
        assertEquals(1, motore.comandi.size)
    }

    // ---------------------------------------------------------------- Ripeti e casuale

    @Test fun ripetiGiraNoTuttoUnoEDiceIlSuccessivoGiusto() {
        suonaEConferma(listOf(A, B)); pulisci()
        l.cambiaRipeti()
        assertEquals(Ripeti.TUTTO, l.stato.value.ripeti)
        l.vaiAlBrano(1); motore.confermaApertura(); eventi()
        assertEquals("ripeti tutto: dopo l'ultimo il primo", "successivo a", ultimo())
        l.cambiaRipeti()
        assertEquals(Ripeti.UNO, l.stato.value.ripeti)
        assertEquals("ripeti uno: a fine brano lo stesso", "successivo b", ultimo())
        assertFalse("per i tasti ripeti uno vale come no", l.stato.value.haSuccessivo)
        motore.finisceDaSolo(); eventi()
        assertEquals(1, l.coda.value.indice)
        assertEquals("il giro di ripeti uno è un cambio di brano", listOf<String?>("a", "b", "b"), cambi)
        l.cambiaRipeti()
        assertEquals(Ripeti.NO, l.stato.value.ripeti)
        assertEquals("successivo nessuno", ultimo())
    }

    @Test fun ilSuccessivoConRipetiTuttoSuUnaCodaDiUnBranoRicominciaDaCapo() {
        l.cambiaRipeti()
        suonaEConferma(listOf(A)); pulisci()
        assertTrue(l.stato.value.haSuccessivo)
        l.successivo()
        assertEquals(listOf("salta 0"), motore.comandi)
    }

    /** Suona sei brani col casuale fino a fine coda e restituisce l'ordine. */
    private fun giroCasuale(seme: Int): List<String> {
        val m = MotoreFinto()
        val t = TestCoroutineScheduler()
        val lettore = LettorePc(m, StandardTestDispatcher(t), GanciFinti(), Random(seme))
        try {
            lettore.suona(listOf(A, B, C, D, E, F)); m.confermaApertura(); t.runCurrent()
            lettore.casuale()
            val ordine = mutableListOf("a")
            while (m.successivo != null) {
                m.finisceDaSolo(); t.runCurrent()
                ordine += lettore.stato.value.brano!!.id
            }
            m.finisceDaSolo(); t.runCurrent()
            assertFalse("dopo il giro la coda è finita", lettore.stato.value.inRiproduzione)
            return ordine
        } finally { lettore.close() }
    }

    @Test fun ilCasualeSuonaTuttiIBraniUnaVoltaEConLoStessoSemeNelloStessoOrdine() {
        val primo = giroCasuale(42)
        assertEquals(6, primo.size)
        assertEquals(setOf("a", "b", "c", "d", "e", "f"), primo.toSet())
        assertEquals(primo, giroCasuale(42))
        assertNotEquals("con un altro seme un altro ordine", primo, giroCasuale(3))
    }

    @Test fun conIlCasualeIlTastoSuccessivoVaDoveAndrebbeIlMotore() {
        suonaEConferma(listOf(A, B, C, D, E, F))
        l.casuale()
        assertTrue(l.stato.value.casuale)
        val previsto = motore.successivo!!
        l.successivo()
        assertEquals("prossimo", ultimo())
        assertEquals(previsto, l.stato.value.brano)
        motore.confermaApertura(); eventi()
        l.precedente()
        assertEquals("precedente col casuale: il brano suonato prima", "apri a da 0", ultimo())
    }

    // ---------------------------------------------------------------- Mescola, svuota, radio

    @Test fun mescolaIlRestoTieneSopraITuoiESottoLaRadio() {
        suonaEConferma(listOf(A, B, C), 1)
        rispondiRadio(listOf(R1, R2, R3))
        assertEquals(listOf("a", "b", "c", "r1", "r2", "r3"), ids())
        l.aggiungiInCoda(X)
        val prima = ids()
        l.mescolaIlResto()
        val dopo = ids()
        assertNotEquals(prima, dopo)
        assertEquals(listOf("a", "b"), dopo.take(2))
        assertEquals(setOf("x", "c"), dopo.subList(2, 4).toSet())
        assertEquals(setOf("r1", "r2", "r3"), dopo.drop(4).toSet())
        assertEquals(listOf(false, false, false, false, true, true, true), daRadio())
        assertTrue(ultimo().startsWith("successivo"))
        l.vaiAlBrano(6); val n = motore.comandi.size
        l.mescolaIlResto()
        assertEquals("meno di due brani dopo: niente", n, motore.comandi.size)
    }

    @Test fun svuotaTieneSoloIlBranoInAscolto() {
        suonaEConferma(listOf(A, B, C), 1); pulisci()
        l.svuota()
        assertEquals(listOf("b"), ids()); assertEquals(0, l.coda.value.indice)
        assertEquals(listOf("successivo nessuno"), motore.comandi)
    }

    @Test fun togliSuggerimentiToglieLaRadioDopoIlBranoInAscolto() {
        suonaEConferma(listOf(A, B, C), 1)
        rispondiRadio(listOf(R1, R2))
        l.aggiungiInCoda(X)
        l.togliSuggerimenti()
        assertEquals(listOf("a", "b", "x", "c"), ids())
        assertEquals(listOf(false, false, false, false), daRadio())
    }

    @Test fun laRadioAFineCodaSiChiedeSulPenultimoUnaVoltaPerSeme() {
        suonaEConferma(listOf(A, B, C))
        assertTrue("sul primo di tre non serve", ganci.radio.isEmpty())
        motore.finisceDaSolo(); eventi()
        assertEquals("sul penultimo sì, dall'ultimo brano di YouTube", "c", ganci.radio.single().seme.id)
        assertEquals(listOf("a", "b", "c"), ganci.radio.single().presenti.map { it.id })
        motore.finisceDaSolo(); eventi()
        assertEquals("lo stesso seme non si chiede due volte", 1, ganci.radio.size)
        rispondiRadio(emptyList())
        motore.finisceDaSolo(); eventi()
        assertEquals("a coda finita si chiede di nuovo", 2, ganci.radio.size)
        pulisci()
        rispondiRadio(listOf(R1, R2))
        assertEquals("arrivati a coda finita: si riparte dal primo, con l'entrata lunga", listOf("apri r1 da 0 lunga"), motore.comandi)
        assertEquals(listOf("a", "b", "c", "r1", "r2"), ids())
    }

    @Test fun avviaRadioSalvaIlModoESuonaSoloQuelBrano() {
        suonaEConferma(listOf(A, B, C)); pulisci()
        l.avviaRadio(D, ModoRadio.ARTISTA)
        assertEquals(listOf(ModoRadio.ARTISTA), ganci.modi)
        assertEquals(listOf("d"), ids())
        assertEquals(listOf("apri d da 0"), motore.comandi)
        assertEquals("la radio parte perché è l'ultimo", "d", ganci.radio.single().seme.id)
    }

    @Test fun laRadioAFineCodaPortaIlModoAppenaScelto() {
        l.avviaRadio(D, ModoRadio.ARTISTA)
        assertEquals(ModoRadio.ARTISTA, ganci.radio.single().modo)
    }

    @Test fun cambiaModoRadioRifaLaRadioDopoIlBranoInAscolto() {
        suonaEConferma(listOf(A, B, C), 1)
        rispondiRadio(listOf(R1, R2))
        l.cambiaModoRadio(ModoRadio.ARTISTA)
        assertEquals(listOf(ModoRadio.ARTISTA), ganci.modi)
        assertEquals("la radio di prima se ne va subito", listOf("a", "b", "c"), ids())
        assertEquals(RicercaRadio(ModoRadio.ARTISTA, "Artista b"), l.ricercaRadio.value)
        val r = ganci.rifatte.single()
        assertEquals("b", r.seme.id); assertEquals(ModoRadio.ARTISTA, r.modo)
        r.risposta(listOf(C, R3)); eventi()
        assertEquals("senza doppioni", listOf("a", "b", "c", "r3"), ids())
        assertEquals(listOf(false, false, false, true), daRadio())
        assertNull("la riga dell'attesa sparisce con i brani", l.ricercaRadio.value)
    }

    @Test fun unCambioDiModoNuovoAnnullaQuelloDiPrimaESpentaTogliEBasta() {
        suonaEConferma(listOf(A, B, C), 1)
        l.cambiaModoRadio(ModoRadio.GENERE)
        l.cambiaModoRadio(ModoRadio.SCOPERTE)
        ganci.rifatte[0].risposta(listOf(R1)); eventi()
        assertEquals("il turno di prima non conta", listOf("a", "b", "c"), ids())
        ganci.rifatte[1].risposta(listOf(R2)); eventi()
        assertEquals(listOf("a", "b", "c", "r2"), ids())
        l.cambiaModoRadio(ModoRadio.SPENTA)
        assertEquals(listOf("a", "b", "c"), ids())
        assertNull(l.ricercaRadio.value)
        assertEquals(2, ganci.rifatte.size)
    }

    // ---------------------------------------------------------------- Il successivo lo decide il lettore

    @Test fun aOgniCambioEAOgniCambioDiCodaIlLettoreDiceIlSuccessivo() {
        suonaEConferma(listOf(A, B, C, D))
        assertEquals("successivo b", ultimo())
        motore.finisceDaSolo(); eventi()
        assertEquals(1, l.coda.value.indice)
        assertEquals("dopo un passaggio da solo", "successivo c", ultimo())
        val comandi: List<Pair<String, () -> Unit>> = listOf(
            "suona dopo" to { l.suonaDopo(X) }, "in coda" to { l.aggiungiInCoda(Y) }, "sposta" to { l.sposta(2, 4) },
            "togli" to { l.togli(5) }, "casuale" to { l.casuale() }, "ripeti" to { l.cambiaRipeti() },
            "mescola" to { l.mescolaIlResto() }, "togli suggerimenti" to { l.togliSuggerimenti() }, "svuota" to { l.svuota() },
        )
        for ((nome, comando) in comandi) {
            pulisci(); comando()
            assertTrue("$nome: ${motore.comandi}", motore.comandi.singleOrNull()?.startsWith("successivo") == true)
        }
        assertEquals("successivo b", ultimo())
    }

    @Test fun gliEventiArrivatiDopoUnComandoNonSpostanoLaCoda() {
        suonaEConferma(listOf(A, B, C))
        l.vaiAlBrano(2)
        motore.passa(B); eventi()
        assertEquals("il passaggio di prima non conta", 2, l.coda.value.indice)
        assertEquals(C, l.stato.value.brano)
        assertEquals("ma il successivo si dice comunque", "successivo nessuno", ultimo())
        motore.confermaApertura(); eventi()
        assertEquals(2, l.coda.value.indice)
        assertEquals(listOf<String?>("a", "c"), cambi)
    }

    @Test fun gliEventiSiEseguonoSulDispatcherDelLettore() {
        suonaEConferma(listOf(A, B))
        motore.finisceDaSolo()
        assertEquals("non ancora: aspetta il suo thread", 0, l.coda.value.indice)
        eventi()
        assertEquals(1, l.coda.value.indice)
    }

    // ---------------------------------------------------------------- Errori (li decide il Motore)

    @Test fun ilCambioDopoUnErroreNonContaComeBranoFinito() {
        suonaEConferma(listOf(A, B, C))
        motore.posizione(20_000); eventi()
        tempo.advanceTimeBy(2000); tempo.runCurrent()
        motore.errore(); motore.finisceDaSolo(); eventi()
        assertEquals(1, l.coda.value.indice)
        val a = ganci.ascolti.single()
        assertEquals("yt:a", a.chiaveBrano); assertEquals(20, a.secondi)
        assertTrue("lasciato a 20 s per errore: saltato", a.saltato)
    }

    @Test fun ilBranoFinitoDaSoloEUnAscoltoCompleto() {
        suonaEConferma(listOf(A, B, C))
        motore.posizione(20_000); eventi()
        tempo.advanceTimeBy(2000); tempo.runCurrent()
        motore.finisceDaSolo(); eventi()
        val a = ganci.ascolti.single()
        assertEquals(20, a.secondi)
        assertFalse(a.saltato)
    }

    @Test fun sottoICinqueSecondiNonSiScriveNienteEAllaChiusuraSiChiude() {
        suonaEConferma(listOf(A, B))
        motore.posizione(4_999); eventi()
        tempo.advanceTimeBy(2000); tempo.runCurrent()
        l.successivo(); motore.confermaApertura(); eventi()
        assertTrue(ganci.ascolti.isEmpty())
        motore.posizione(10_000); eventi()
        tempo.advanceTimeBy(2000); tempo.runCurrent()
        l.close()
        assertEquals("yt:b", ganci.ascolti.single().chiaveBrano)
        assertTrue(ganci.ascolti.single().saltato)
    }

    @Test fun laFineDopoUnErroreSenzaSuccessivoNonFaPartireLaRadio() {
        suonaEConferma(listOf(A))
        assertEquals(1, ganci.radio.size)
        motore.errore(); motore.finisceDaSolo(); eventi()
        assertEquals("fermo sull'errore, non coda finita", 1, ganci.radio.size)
        assertFalse(l.stato.value.inRiproduzione)
        assertEquals(A, l.stato.value.brano)
        pulisci()
        l.playPausa()
        assertEquals("play riprova da dov'era", listOf("salta 0", "riprendi"), motore.comandi)
    }

    @Test fun laCodaFinitaSenzaErroriChiedeLaRadio() {
        suonaEConferma(listOf(A))
        rispondiRadio(emptyList())
        motore.finisceDaSolo(); eventi()
        assertEquals("a coda finita anche col seme già usato", 2, ganci.radio.size)
    }

    @Test fun aCodaFinitaConLaRicercaDelloStessoSemeInVoloNonSeNeChiedeUnAltra() {
        suonaEConferma(listOf(A))
        motore.finisceDaSolo(); eventi()
        assertEquals("una ricerca per seme", 1, ganci.radio.size)
        pulisci()
        rispondiRadio(listOf(R1, R2))
        assertEquals("la risposta trova la coda finita e riparte", listOf("apri r1 da 0 lunga"), motore.comandi)
        assertEquals(listOf("a", "r1", "r2"), ids())
    }

    @Test fun laFermataDelMotoreMetteInPausaEPlayRiprova() {
        suonaEConferma(listOf(A, B, C))
        motore.errore(rifiuto = true); motore.fermata(MotivoFermata.YOUTUBE_IN_PAUSA); eventi()
        assertFalse(l.stato.value.inRiproduzione)
        assertEquals("il brano resta quello fermo", A, l.stato.value.brano)
        pulisci()
        l.playPausa()
        assertEquals(listOf("salta 0", "riprendi"), motore.comandi)
        assertTrue(l.stato.value.inRiproduzione)
    }

    @Test fun dopoUnSaltoLaPosizioneVecchiaDelMotoreSiIgnora() {
        suonaEConferma(listOf(A, B, C), 1)
        motore.posizione(60_000); eventi()
        l.vaiA(0); pulisci()
        motore.posizione(60_200); eventi()
        assertEquals("la posizione vecchia non vale", 0L, l.stato.value.posizioneMs)
        l.precedente()
        assertEquals("il secondo precedente va al brano prima", listOf("apri a da 0"), motore.comandi)
    }

    @Test fun dopoUnSaltoLaPrimaPosizioneVicinaRiprendeIlSeguito() {
        suonaEConferma(listOf(A, B, C), 1)
        l.vaiA(30_000)
        motore.posizione(60_000); eventi()
        assertEquals(30_000L, l.stato.value.posizioneMs)
        motore.posizione(30_250); eventi()
        assertEquals(30_250L, l.stato.value.posizioneMs)
        motore.posizione(31_000); eventi()
        assertEquals("l'attesa è finita", 31_000L, l.stato.value.posizioneMs)
    }

    @Test fun unSaltoIndietroDiPocoNonPrendeLaPosizioneVecchia() {
        suonaEConferma(listOf(A, B, C), 1)
        motore.posizione(31_500); eventi()
        l.vaiA(30_000)
        motore.posizione(31_750); eventi()
        assertEquals("1,75 s oltre il punto: è ancora quella di prima del salto", 30_000L, l.stato.value.posizioneMs)
        motore.posizione(30_000); eventi()
        assertEquals(30_000L, l.stato.value.posizioneMs)
    }

    @Test fun lAperturaDiUnBranoAzzeraLAttesaDelSalto() {
        suonaEConferma(listOf(A, B, C), 1)
        l.vaiA(90_000)
        l.vaiAlBrano(2); motore.confermaApertura(); eventi()
        motore.posizione(1_000); eventi()
        assertEquals(1_000L, l.stato.value.posizioneMs)
    }

    // ---------------------------------------------------------------- Coda ripristinata, nessuna richiesta senza play

    @Test fun laCodaRipristinataNonChiamaIlMotoreEToccareIlBranoFaSoloPlay() {
        l.ripristina(listOf(A, B, C), 1, 65_000)
        assertTrue(motore.comandi.isEmpty())
        assertEquals(B, l.stato.value.brano)
        assertEquals(65_000L, l.stato.value.posizioneMs)
        assertFalse(l.stato.value.inRiproduzione)
        assertEquals(listOf<String?>("b"), cambi)
        l.suona(listOf(X, B), 1)
        assertEquals("solo play dal punto salvato", listOf("apri b da 65000"), motore.comandi)
        assertEquals(listOf("a", "b", "c"), ids())
    }

    @Test fun ilRipristinoNonToccaUnaCodaGiaMessa() {
        suonaEConferma(listOf(A)); pulisci()
        l.ripristina(listOf(X, Y), 1, 5000)
        assertTrue("niente ferma", motore.comandi.isEmpty())
        assertEquals(listOf("a"), ids())
        assertEquals(A, l.stato.value.brano)
    }

    @Test fun nessunaRichiestaSenzaPlay() {
        l.ripristina(listOf(A, B, C, D), 1, 1000)
        l.casuale(); l.cambiaRipeti(); l.casuale()
        l.aggiungiInCoda(X); l.aggiungiInCoda(listOf(Y, Z)); l.suonaDopo(W)
        l.sposta(0, 2); l.vaiA(5000); l.successivo(); l.precedente(); l.mescolaIlResto()
        l.togli(if (l.coda.value.indice == 0) 1 else 0)
        l.togliSuggerimenti(); eventi()
        assertTrue("niente al Motore: ${motore.comandi}", motore.comandi.isEmpty())
        assertTrue("niente radio", ganci.radio.isEmpty())
        l.playPausa()
        assertEquals(1, motore.comandi.size)
        assertTrue(ultimo().startsWith("apri ") && !ultimo().endsWith("fermo"))
    }

    @Test fun inCodaSuUnaCodaVuotaPreparaSenzaChiedereEIlTocco() {
        l.aggiungiInCoda(listOf(A, B))
        assertTrue(motore.comandi.isEmpty())
        assertEquals(A, l.stato.value.brano)
        assertEquals(listOf<String?>("a"), cambi)
        l.suona(listOf(A, B), 0)
        assertEquals(listOf("apri a da 0"), motore.comandi)
    }
}
