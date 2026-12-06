package it.fonoteca.pc.importa

import it.fonoteca.home.OsservatoreRete
import it.fonoteca.pc.ServiziPc
import it.fonoteca.pc.cartellaDati
import it.fonoteca.pc.importa.StatoImportazionePc.Fase
import it.fonoteca.sorgenti.Rete
import it.fonoteca.sorgenti.spotify.AlbumSpotify
import it.fonoteca.sorgenti.spotify.BranoSpotify
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Solo con -Pdalvivo (X5): uno zip minuscolo (3 brani noti, una playlist, un album) importato davvero dal lavoro del
 * PC, con le ricerche vere su YouTube Music, nella cartella di prova `%APPDATA%\Brotify-prova\X5-dalvivo-<ora>`. Al
 * massimo una decina di richieste (3 ricerche di brani, una di album, qualche ricerca di riserva); poi lo stesso zip una
 * seconda volta: nessuna ricerca in più e nessun ascolto doppio.
 */
class ImportaDalVivoTest {
    @Test fun unoZipMinuscoloConLeRicercheVere() = runBlocking {
        val cartella = File(cartellaDati(null, System.getenv("APPDATA")), "X5-dalvivo-${System.currentTimeMillis()}")
        val brani = listOf(
            BranoSpotify("Bohemian Rhapsody", listOf("Queen"), "A Night at the Opera"),
            BranoSpotify("Azzurro", listOf("Adriano Celentano"), "Azzurro"),
            BranoSpotify("Nel blu dipinto di blu", listOf("Domenico Modugno"), "Nel blu dipinto di blu"),
        )
        val zip = zipSpotify(File(cartella, "prova/spotify-minuscolo.zip"), brani, mapOf("Prova X5" to brani.take(2)),
            listOf(AlbumSpotify("A Night at the Opera", "Queen", "spotify:album:prova")), ascolti = listOf(brani[0] to 1_700_000_040_000L))
        val prima = Rete.vigile.passate
        ServiziPc(cartella, rete = OsservatoreRete { AutoCloseable {} }).use { s ->
            s.importazione.daZip(zip)
            withTimeout(180_000) { s.importazione.stato.first { it.fase == Fase.FATTA || it.fase == Fase.NON_RIUSCITA || it.fase == Fase.IN_PAUSA } }
            println("Esito: ${TestiImportaPc.stato(s.importazione.stato.value)}")
            assertEquals(Fase.FATTA, s.importazione.stato.value.fase)
            val dopoLaPrima = Rete.vigile.passate
            println("Richieste a YouTube della prima importazione: ${dopoLaPrima - prima}")
            assertTrue("poche richieste", dopoLaPrima - prima in 1..12)
            assertTrue("almeno 2 brani trovati", (s.importazione.stato.value.avanzamento?.certi ?: 0) + (s.importazione.stato.value.avanzamento?.incerti ?: 0) >= 2)
            val ascolti = s.db.ascolti().quanti()

            val primoEsito = s.importazione.stato.value
            s.importazione.riapplica()
            // La seconda finisce con 0 ascolti: un esito diverso dal primo.
            withTimeout(60_000) { s.importazione.stato.first { it.fase == Fase.FATTA && it != primoEsito } }
            println("Esito della seconda: ${TestiImportaPc.stato(s.importazione.stato.value)}")
            assertEquals("lo stesso zip: nessuna ricerca nuova", dopoLaPrima, Rete.vigile.passate)
            assertEquals("nessun ascolto doppio", ascolti, s.db.ascolti().quanti())
        }
        println("Richieste a YouTube in tutto: ${Rete.vigile.passate - prima}; dati in ${cartella.absolutePath}")
    }
}
