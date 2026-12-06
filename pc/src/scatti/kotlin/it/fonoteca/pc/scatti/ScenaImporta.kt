package it.fonoteca.pc.scatti

import it.fonoteca.dati.AbbinamentoSpotify
import it.fonoteca.dati.BranoEntita
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.dati.chiave
import it.fonoteca.dati.entita
import it.fonoteca.home.OsservatoreRete
import it.fonoteca.importa.EsitoImportazione
import it.fonoteca.importa.StatoImportazione
import it.fonoteca.pc.importa.EsecutoreImportazione
import it.fonoteca.pc.importa.ImportazionePc
import it.fonoteca.pc.importa.StatoImportazionePc.Fase
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * La pagina Importa nelle foto: un lavoro dell'importazione con il motore finto (nessuna ricerca, nessuna rete), uno
 * nuovo per ogni foto e portato nello stato della scena, e due database suoi (senza righe e con gli elenchi da
 * controllare, su SoundCloud e non trovati), così le foto delle altre pagine non cambiano. L'ora è fissa (14:30 del
 * 3 dicembre 2026): la ripresa di una pausa si legge sempre "alle 14:30".
 */
object ImportaDiScena {
    private val cartella: File by lazy { Files.createTempDirectory("brotify-scatti-importa").toFile() }
    private val ORA = LocalDateTime.of(2026, 12, 3, 14, 29, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val vuoto = lazy { apriDatabasePc(File(cartella, "vuoto.db")) }
    private val conElenchi = lazy { apriDatabasePc(File(cartella, "elenchi.db")).also { runBlocking { riempi(it) } } }
    private var numero = 0

    var importazione: ImportazionePc? = null
        private set
    var db: FonotecaDb? = null
        private set

    /** Un lavoro nuovo per la [scena], già avviato verso il suo stato (che arriva sul thread di Swing); [attesa] lo aspetta. */
    fun prepara(scena: SchermataScatto) {
        importazione?.close()
        val esecutore = EsecutoreImportazione { _, _, avanzamento, _ ->
            when (scena) {
                SchermataScatto.IMPORTA_IN_CORSO, SchermataScatto.IMPORTA_INTERROTTA -> { avanzamento(StatoImportazione("abbino", 120, 300)); awaitCancellation() }
                SchermataScatto.IMPORTA_PAUSA -> { avanzamento(StatoImportazione("pausa", 120, 300, nome = "YouTube Music")); awaitCancellation() }
                SchermataScatto.IMPORTA_SOSPESA -> EsitoImportazione.Rallenta("YouTube Music")
                SchermataScatto.IMPORTA_LINK -> EsitoImportazione.Fatto(StatoImportazione("fatto", nome = "Corsa del mattino", playlist = 1, certi = 24, nessuno = 1))
                SchermataScatto.IMPORTA_RICONTROLLATA -> EsitoImportazione.Fatto(StatoImportazione("ricontrollato", totale = 5, certi = 2, suYtm = 1, suSc = 1))
                SchermataScatto.IMPORTA_NON_RIUSCITA -> EsitoImportazione.Fallito("YouTube Music non risponde, riprova domani")
                else -> EsitoImportazione.Fatto(StatoImportazione("fatto", certi = 276, incerti = 2, nessuno = 3, playlist = 4, album = 6,
                    ascolti = 1520, totale = 281, preferiti = 250))
            }
        }
        val nuova = ImportazionePc(File(cartella, "lavoro-${++numero}"), esecutore, OsservatoreRete { AutoCloseable {} },
            reteAttiva = { scena != SchermataScatto.IMPORTA_RETE }, orologio = { ORA })
        importazione = nuova
        db = (if (scena.conElenchi) conElenchi else vuoto).value
        when (scena) {
            SchermataScatto.IMPORTA -> {}
            SchermataScatto.IMPORTA_RICONTROLLATA -> nuova.ricontrolla()
            SchermataScatto.IMPORTA_IN_CORSO -> { nuova.daLink("playlist", "finto"); nuova.ricontrolla() }
            else -> nuova.daLink("playlist", "finto")
        }
    }

    /** Dopo la prima composizione: lo stato della scena è arrivato (Interrompi già premuto per quella interrotta). */
    fun attesa(scena: SchermataScatto) {
        val imp = importazione ?: return
        fun aspetta(fase: Fase) {
            val fine = System.currentTimeMillis() + 5_000
            while (imp.stato.value.fase != fase && System.currentTimeMillis() < fine) Thread.sleep(20)
            check(imp.stato.value.fase == fase) { "La scena ${scena.nome} non arriva a $fase: ${imp.stato.value}" }
        }
        when (scena) {
            SchermataScatto.IMPORTA -> {}
            SchermataScatto.IMPORTA_RETE -> aspetta(Fase.ATTESA_RETE)
            SchermataScatto.IMPORTA_SOSPESA -> aspetta(Fase.IN_PAUSA)
            SchermataScatto.IMPORTA_NON_RIUSCITA -> aspetta(Fase.NON_RIUSCITA)
            SchermataScatto.IMPORTA_IN_CORSO, SchermataScatto.IMPORTA_PAUSA -> aspetta(Fase.IN_CORSO)
            SchermataScatto.IMPORTA_INTERROTTA -> { aspetta(Fase.IN_CORSO); imp.annulla(); aspetta(Fase.INTERROTTA) }
            else -> aspetta(Fase.FATTA)
        }
        if (scena == SchermataScatto.IMPORTA_IN_CORSO) {
            val fine = System.currentTimeMillis() + 5_000
            while (imp.stato.value.inCoda < 1 && System.currentTimeMillis() < fine) Thread.sleep(20)
        }
    }

    fun chiudi() {
        importazione?.close()
        if (vuoto.isInitialized()) vuoto.value.close()
        if (conElenchi.isInitialized()) conElenchi.value.close()
        cartella.deleteRecursively()
    }

    /** Due abbinamenti da controllare, due brani trovati su SoundCloud e tre non trovati, con titoli inventati. */
    private suspend fun riempi(db: FonotecaDb) {
        fun brano(fonte: Fonte, id: String, titolo: String, artista: String) =
            Brano(fonte, id, titolo, listOf(artista), null, 200, "finto://copertina/$id")
        val incerti = listOf(
            Triple("Notte di vetro", "Marta Riva", brano(Fonte.YOUTUBE_MUSIC, "imp1", "Notte di vetro (dal vivo)", "Marta Riva")),
            Triple("Onde lunghe", "I Fari", brano(Fonte.YOUTUBE_MUSIC, "imp2", "Onde lunghe - versione radio", "I Fari")),
        )
        val suSoundCloud = listOf(
            Triple("Demo di cantina", "Rumore Bianco", brano(Fonte.SOUNDCLOUD, "https://soundcloud.com/prova/demo", "Demo di cantina", "Rumore Bianco")),
            Triple("Prove aperte", "Le Antenne", brano(Fonte.SOUNDCLOUD, "https://soundcloud.com/prova/prove", "Prove aperte", "Le Antenne")),
        )
        val nessuno = listOf("Canzone perduta" to "Gruppo Sconosciuto", "Lato B" to "Nastro Rotto", "Inedito 1998" to "Cantina Sociale")
        db.brani().inserisciSeMancano((incerti + suSoundCloud).map { it.third.entita(ORA) })
        fun riga(titolo: String, artista: String, chiave: String?, esito: String, punteggio: Double) =
            AbbinamentoSpotify("${titolo.lowercase()}|${artista.lowercase()}", titolo, artista.split(", ").joinToString(BranoEntita.SEPARATORE_ARTISTI), chiave, esito, punteggio, ORA)
        db.abbinamenti().salvaTutti(
            incerti.map { (t, a, b) -> riga(t, a, b.chiave(), "INCERTO", 0.7) } +
                suSoundCloud.map { (t, a, b) -> riga(t, a, b.chiave(), "CERTO", 0.95) } +
                nessuno.map { (t, a) -> riga(t, a, null, "NESSUNO", 0.0) },
        )
    }
}
