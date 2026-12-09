package it.fonoteca.allineamento

import it.fonoteca.sorgenti.Rete
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * La regia della sezione "Telefono e PC" (Z8) con due database veri: la prima unione ("Non ora" non unisce niente e,
 * dalla Z8b, la domanda non torna da sola nemmeno dopo un riavvio; "Unisci" unisce al giro che parte subito), il freno
 * ("Sì, togli" e "No, tienili") e la pagina che chiude l'abbinamento solo se non torna subito (rotazione).
 * Nessuna richiesta a YouTube.
 */
class RegiaAllineamentoTest {
    @get:Rule val cartella = TemporaryFolder()
    private val aperti = mutableListOf<DispositivoDiProva>()
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val passatePrima = Rete.vigile.passate

    @After fun chiudi() {
        ambito.cancel()
        aperti.forEach { it.close() }
        assertEquals("nessuna richiesta a YouTube", passatePrima, Rete.vigile.passate)
    }

    /**
     * La piattaforma finta: un telefono abbinato e collegato; "Allinea adesso" e "Chiudi l'abbinamento" si contano e
     * basta. Le prime unioni rimandate stanno qui come nell'archivio del PC: sopravvivono a una regia e a un motore nuovi.
     */
    private class PiattaformaFinta(id: String) : PiattaformaAllineamento {
        val adesso = mutableListOf<String>()
        var chiusure = 0
        override val unioniRimandate = MutableStateFlow<Set<String>>(emptySet())
        override fun rimandaUnione(id: String, rimandata: Boolean) {
            unioniRimandate.value = if (rimandata) unioniRimandate.value + id else unioniRimandate.value - id
        }
        override val sulPc = true
        override val nomeQui: StateFlow<String> = MutableStateFlow("PC di casa")
        override val abbinati = MutableStateFlow(listOf(VoceAbbinata(id, "Redmi 12")))
        override val collegati: StateFlow<Set<String>> = MutableStateFlow(setOf(id))
        override val problemi: StateFlow<Map<String, String>> = MutableStateFlow(emptyMap())
        override val passo: StateFlow<PassoAbbinamento?> = MutableStateFlow(null)
        override val messaggio: StateFlow<String?> = MutableStateFlow(null)
        override val apriCartellaCopie: (() -> Unit)? = null
        override fun apriAbbinamento() = Unit
        override fun chiudiAbbinamento() { chiusure++ }
        override fun scegli(id: String) = Unit
        override fun scriviCodice(cifre: String) = Unit
        override fun cambiaNomeQui(nome: String) = Unit
        override fun rinomina(id: String, nome: String) = Unit
        override fun togli(id: String) = Unit
        override fun allineaAdesso(id: String) { synchronized(adesso) { adesso += id } }
        override fun dimenticaMessaggio() = Unit
    }

    private fun dispositivo(id: String) = DispositivoDiProva(id, cartella.root).also { aperti += it }

    private suspend fun coppia(): Triple<DispositivoDiProva, DispositivoDiProva, Pair<PiattaformaFinta, RegiaAllineamento>> {
        val pc = dispositivo("pc")
        val telefono = dispositivo("telefono")
        telefono.brani(*(1..30).toList().toIntArray())
        telefono.cuore(1); telefono.cuore(2)
        telefono.playlist("Corsa", 1, 2)
        pc.brani(*(1..10).toList().toIntArray())
        pc.cuore(3)
        val p = PiattaformaFinta(telefono.id)
        return Triple(pc, telefono, p to RegiaAllineamento(p, pc.db, { pc.motore }, pc.dati, "0.10.0", ambito))
    }

    private suspend fun RegiaAllineamento.riga(condizione: (DispositivoInSezione) -> Boolean): DispositivoInSezione =
        withTimeout(10_000) { dispositivi.first { it.size == 1 && condizione(it.single()) }.single() }

    @Test fun senzaAbbinamentiNienteMotoreNeDatabase() = runBlocking {
        val pc = dispositivo("pc")
        val p = PiattaformaFinta("telefono").apply { abbinati.value = emptyList() }
        val regia = RegiaAllineamento(p, pc.db, { error("il motore non deve nascere senza abbinamenti") }, pc.dati, "0.10.0", ambito)
        assertEquals(emptyList<DispositivoInSezione>(), withTimeout(10_000) { regia.dispositivi.first() })
        assertEquals(StatoSezione(nomeQui = "PC di casa"), withTimeout(10_000) { regia.stato.first { it.nomeQui.isNotEmpty() } })
    }

    @Test fun primaUnioneNonOraNonUnisceENonTornaDaSola() = runBlocking {
        val (pc, telefono, pr) = coppia()
        val (p, regia) = pr
        assertTrue(allinea(pc, telefono) is EsitoAllineamento.PrimaUnioneDaConfermare)
        val domanda = regia.riga { it.domanda != null && !it.domandaNascosta }.domanda
        assertTrue("$domanda", domanda is DomandaInSezione.PrimaUnione)
        val (improntaPc, improntaTelefono) = pc.impronta() to telefono.impronta()

        regia.nonOra(telefono.id)
        val nascosta = regia.riga { it.domandaNascosta }
        assertEquals(TestiAllineamento.UNIONE_DA_CONFERMARE, TestiAllineamento.stato(nascosta, System.currentTimeMillis()))
        assertEquals(emptyList<String>(), p.adesso)
        assertEquals(improntaPc, pc.impronta())
        assertEquals(improntaTelefono, telefono.impronta())

        // I giri dopo controllano soltanto: niente unito e la domanda resta nascosta.
        repeat(3) { assertTrue(allinea(pc, telefono) is EsitoAllineamento.PrimaUnioneDaConfermare) }
        regia.riga { it.domandaNascosta && it.domanda is DomandaInSezione.PrimaUnione }
        assertEquals(improntaPc, pc.impronta())
        assertNotEquals(pc.impronta(), telefono.impronta())

        // Toccando la riga l'anteprima torna; "Non ora" di nuovo la nasconde.
        regia.riapri(telefono.id)
        regia.riga { it.domanda is DomandaInSezione.PrimaUnione && !it.domandaNascosta }
        regia.nonOra(telefono.id)
        regia.riga { it.domandaNascosta }
        assertEquals(improntaPc, pc.impronta())
    }

    @Test fun nonOraRestaDopoUnRiavvioDelMotore() = runBlocking {
        val (pc, telefono, pr) = coppia()
        val (p, regia) = pr
        assertTrue(allinea(pc, telefono) is EsitoAllineamento.PrimaUnioneDaConfermare)
        regia.riga { it.domanda != null }
        regia.nonOra(telefono.id)
        regia.riga { it.domandaNascosta }
        val improntaPc = pc.impronta()

        // Brotify si chiude e riparte: motore e regia nuovi, la scelta resta nell'archivio della piattaforma.
        pc.close()
        aperti -= pc
        val pcDopo = dispositivo("pc")
        val regiaDopo = RegiaAllineamento(p, pcDopo.db, { pcDopo.motore }, pcDopo.dati, "0.10.0", ambito)
        assertTrue(allinea(pcDopo, telefono) is EsitoAllineamento.PrimaUnioneDaConfermare)
        regiaDopo.riga { it.domanda is DomandaInSezione.PrimaUnione && it.domandaNascosta }
        assertTrue(allinea(pcDopo, telefono) is EsitoAllineamento.PrimaUnioneDaConfermare)
        regiaDopo.riga { it.domandaNascosta }
        assertEquals(improntaPc, pcDopo.impronta())

        // "Unisci" dopo averla riaperta: la scelta si dimentica e il giro unisce.
        regiaDopo.riapri(telefono.id)
        regiaDopo.riga { !it.domandaNascosta }
        regiaDopo.unisci(telefono.id)
        assertEquals(emptySet<String>(), p.unioniRimandate.value)
        assertTrue(allinea(pcDopo, telefono) is EsitoAllineamento.Allineati)
        uguali(pcDopo, telefono)
    }

    @Test fun laPaginaChiusaChiudeLAbbinamentoSoloDopoUnAttimo() = runBlocking {
        val pc = dispositivo("pc")
        val p = PiattaformaFinta("telefono").apply { abbinati.value = emptyList() }
        val regia = RegiaAllineamento(p, pc.db, { pc.motore }, pc.dati, "0.10.0", ambito, ritardoChiusuraMs = 300)
        // Una rotazione: la pagina si chiude e si riapre subito, l'abbinamento resta aperto.
        regia.paginaChiusa()
        regia.paginaAperta()
        delay(600)
        assertEquals(0, p.chiusure)
        // Uscire davvero: dopo il ritardo si chiude, una volta.
        regia.paginaChiusa()
        withTimeout(5_000) { while (p.chiusure == 0) delay(20) }
        delay(400)
        assertEquals(1, p.chiusure)
    }

    @Test fun unisciUnisceAlGiroCheParteSubito() = runBlocking {
        val (pc, telefono, pr) = coppia()
        val (p, regia) = pr
        assertTrue(allinea(pc, telefono) is EsitoAllineamento.PrimaUnioneDaConfermare)
        regia.riga { it.domanda != null }

        regia.unisci(telefono.id)
        assertEquals(listOf(telefono.id), p.adesso)
        regia.riga { it.domandaNascosta }
        assertTrue(allinea(pc, telefono) is EsitoAllineamento.Allineati)
        uguali(pc, telefono)
        val riga = regia.riga { it.domanda == null && it.ultimoAllineamento != null }
        assertEquals("Allineato con Redmi 12", TestiAllineamento.rigaBreve(listOf(riga)))
    }

    @Test fun frenoNoTieniliESiTogli() = runBlocking {
        val (pc, telefono, pr) = coppia()
        val (p, regia) = pr
        unisci(pc, telefono)
        (11..30).forEach { telefono.cuore(it) }
        assertTrue(allinea(pc, telefono) is EsitoAllineamento.Allineati)
        (11..16).forEach { telefono.togliCuore(it) }

        assertTrue(allinea(pc, telefono) is EsitoAllineamento.FrenoDaConfermare)
        val freno = regia.riga { it.domanda is DomandaInSezione.Freno && !it.domandaNascosta }.domanda as DomandaInSezione.Freno
        assertEquals(
            (11..16).map { "yt:id$it" }.toSet(),
            freno.domanda.cancellazioni.chiavi.getValue(TipoElemento.PREFERITO_BRANO).toSet(),
        )
        regia.rispondiFreno(telefono.id, togli = false)
        assertEquals(listOf(telefono.id), p.adesso)
        regia.riga { it.domandaNascosta }
        assertTrue(allinea(pc, telefono) is EsitoAllineamento.Allineati)
        assertTrue((11..16).all { it in telefono.cuori() })

        (11..16).forEach { telefono.togliCuore(it) }
        assertTrue(allinea(pc, telefono) is EsitoAllineamento.FrenoDaConfermare)
        regia.riga { it.domanda is DomandaInSezione.Freno && !it.domandaNascosta }
        regia.rispondiFreno(telefono.id, togli = true)
        assertTrue(allinea(pc, telefono) is EsitoAllineamento.Allineati)
        assertTrue((11..16).none { it in pc.cuori() })
        uguali(pc, telefono)
    }
}
