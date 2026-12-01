package it.fonoteca.importa

import it.fonoteca.dati.AbbinamentoSpotify
import it.fonoteca.dati.BranoEntita
import it.fonoteca.sorgenti.spotify.BranoSpotify
import it.fonoteca.ui.importa.testoRicontrollo
import androidx.work.WorkInfo
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID

/** Ricontrollo dei brani di Spotify non trovati (patch 0.9, P2b): la parte che non ha bisogno di rete né di database. */
class RicontrolloTest {
    private fun riga(chiave: String, esito: String, brano: String?) =
        AbbinamentoSpotify(chiave, "Titolo $chiave", "Artista", brano, esito, 0.9, 1000)

    @Test fun esitoContatoDalleRighe() {
        val righe = listOf(
            riga("a", "CERTO", "yt:1"), riga("b", "INCERTO", "yt:2"), riga("c", "CERTO", "sc:https://soundcloud.com/x/c"),
            riga("d", "NESSUNO", null), riga("e", "NESSUNO", null),
        )
        val e = ImportaSpotify.esitoRicontrollo(righe)
        assertEquals(ImportaSpotify.EsitoRicontrollo(totale = 5, suYtm = 2, suSc = 1), e)
        assertEquals(3, e.trovati)
    }

    @Test fun branoDalloZipOppureDallaRiga() {
        val r = AbbinamentoSpotify("gorilla|bruno mars", "Gorilla", "Bruno Mars${BranoEntita.SEPARATORE_ARTISTI}Pharrell", null, "NESSUNO", 0.0, 1)
        // Senza zip: titolo e artisti dalla riga, e la chiave torna la stessa.
        val s = ImportaSpotify.branoDi(r, emptyMap())
        assertEquals(BranoSpotify("Gorilla", listOf("Bruno Mars", "Pharrell")), s)
        assertEquals(r.chiaveSpotify, s.chiave)
        // Con lo zip vale il brano dello zip, che ha l'album (e a volte la durata).
        val dalloZip = BranoSpotify("Gorilla", listOf("Bruno Mars"), "Unorthodox Jukebox", 244_000)
        assertEquals(dalloZip, ImportaSpotify.branoDi(r, mapOf(r.chiaveSpotify to dalloZip)))
    }

    @Test fun lavoroDaMostrare() {
        fun lavoro(stato: WorkInfo.State, vararg etichette: String) = WorkInfo(UUID.randomUUID(), stato, etichette.toSet())
        val vecchio = lavoro(WorkInfo.State.SUCCEEDED)
        val ricontrollo = lavoro(WorkInfo.State.SUCCEEDED, "ricontrollo", "quando:2000")
        val importazione = lavoro(WorkInfo.State.SUCCEEDED, "quando:3000")
        // WorkManager li dà in ordine sparso: vale l'ora di avvio, non la posizione.
        assertEquals(importazione, ImportaSpotify.daMostrare(listOf(importazione, ricontrollo, vecchio)))
        // Quello in corso prima di tutto (anche se uno più nuovo aspetta dietro di lui).
        val inCorso = lavoro(WorkInfo.State.RUNNING, "quando:1000")
        assertEquals(inCorso, ImportaSpotify.daMostrare(listOf(importazione, inCorso, lavoro(WorkInfo.State.BLOCKED, "quando:4000"))))
        assertEquals(null, ImportaSpotify.daMostrare(emptyList()))
    }

    @Test fun scritteDellEsito() {
        assertEquals("Trovati 37 su 120: 21 su YouTube Music, 16 su SoundCloud.", testoRicontrollo(120, 37, 21, 16))
        assertEquals("Trovato 1 su 5: 0 su YouTube Music, 1 su SoundCloud.", testoRicontrollo(5, 1, 0, 1))
        assertEquals("Ricontrollati 4 brani: nessuno trovato.", testoRicontrollo(4, 0, 0, 0))
        assertEquals("Ricontrollato 1 brano: non trovato.", testoRicontrollo(1, 0, 0, 0))
        assertEquals("Nessun brano da ricontrollare.", testoRicontrollo(0, 0, 0, 0))
    }
}
