package it.fonoteca.allineamento

import it.fonoteca.dati.GruppiImpostazioni
import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.ui.tema.IdTema
import it.fonoteca.ui.tema.ImpostazioniAspetto
import it.fonoteca.ui.tema.ModoAspetto
import it.fonoteca.ui.tema.MotoreTemi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Le impostazioni arrivate dall'altro dispositivo si vedono subito e un salvataggio uguale a prima non lascia segni. */
class ImpostazioniRicevuteTest {
    @get:Rule val cartella = TemporaryFolder()
    private val aperti = mutableListOf<DispositivoDiProva>()

    @After fun chiudi() = aperti.forEach { it.close() }

    @Test fun ilTemaRicevutoSiVedeSubitoEIlPrimoCambioALocaleNonLoCancella() = runBlocking {
        val pc = DispositivoDiProva("pc", cartella.root, conPreferenze = true).also { aperti += it }
        val preferenze = pc.preferenze!!
        val lavoro = Job()
        val temi = MotoreTemi(preferenze, CoroutineScope(Dispatchers.Default + lavoro))
        temi.avvia()
        assertEquals(IdTema.FREQUENZA, temi.tema.value)

        val arrivato = ImpostazioniAspetto(modo = ModoAspetto.FISSO, temaFisso = IdTema.SEGNALE)
        preferenze.applicaAllineato(GruppiImpostazioni.ASPETTO, GruppiImpostazioni.aspetto(arrivato))
        withTimeout(5_000) { while (temi.tema.value != IdTema.SEGNALE) delay(20) }
        assertEquals(arrivato, temi.impostazioni.value)

        temi.aggiorna(temi.impostazioni.value.copy(riduciAnimazioni = true))
        withTimeout(5_000) { while (!preferenze.valoreAllineato(GruppiImpostazioni.ASPETTO)!!.contains("\"riduciAnimazioni\":true")) delay(20) }
        assertEquals("il tema ricevuto resta", IdTema.SEGNALE, temi.tema.value)
        assertEquals(IdTema.SEGNALE, temi.impostazioni.value.temaFisso)
        lavoro.cancelAndJoin()
    }

    @Test fun salvareLoStessoValoreNonLasciaUnSegno() = runBlocking {
        val pc = DispositivoDiProva("pc", cartella.root, conPreferenze = true).also { aperti += it }
        val preferenze = pc.preferenze!!
        preferenze.salvaModoRadio(ModoRadio.GENERE)
        preferenze.salvaAudio(preferenze.audio.first())
        preferenze.salvaAspetto(preferenze.aspetto.first())
        for (g in GRUPPI_IMPOSTAZIONI) {
            assertEquals(g, 0L, pc.db.allineamento().segno(TipoElemento.IMPOSTAZIONI.codice, g)?.ora)
        }
        preferenze.salvaModoRadio(ModoRadio.ARTISTA)
        assertTrue(requireNotNull(pc.db.allineamento().segno(TipoElemento.IMPOSTAZIONI.codice, "radio")).ora > 0L)
    }
}
