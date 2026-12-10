package it.fonoteca.pc.scatti

import it.fonoteca.allineamento.AnteprimaPrimaUnione
import it.fonoteca.allineamento.AnteprimaUnione
import it.fonoteca.allineamento.Avanzamento
import it.fonoteca.allineamento.Cancellazioni
import it.fonoteca.allineamento.Conteggi
import it.fonoteca.allineamento.DomandaFreno
import it.fonoteca.allineamento.EsitoAllineamento
import it.fonoteca.allineamento.MotoreVisto
import it.fonoteca.allineamento.PassoAbbinamento
import it.fonoteca.allineamento.PiattaformaAllineamento
import it.fonoteca.allineamento.RegiaAllineamento
import it.fonoteca.allineamento.TelefonoPronto
import it.fonoteca.allineamento.TestiAllineamento
import it.fonoteca.allineamento.TipoElemento
import it.fonoteca.allineamento.VoceAbbinata
import it.fonoteca.dati.CopieAutomatiche
import it.fonoteca.dati.DispositivoAllineato
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.MotivoCopia
import it.fonoteca.dati.apriDatabasePc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * La sezione "Telefono e PC" nelle foto (fase 5, fetta Z8b): la regia vera sopra una piattaforma e un motore finti
 * (dati finti, nessun telefono, nessuna rete), con un database suo per le ore degli ultimi allineamenti e una cartella
 * sua per le copie automatiche, così le foto delle altre pagine non cambiano. L'ora è fissa (21:20 del 9 dicembre 2026
 * nel fuso del PC): "adesso", "oggi alle 21:14" e "ieri alle 22:03" si leggono sempre uguali.
 */
object AllineamentoDiScena {
    private val cartella: File by lazy { Files.createTempDirectory("brotify-scatti-allineamento").toFile() }
    private val ADESSO = ora(9, 21, 20)
    private val db = lazy { apriDatabasePc(File(cartella, "allineamento.db")).also { runBlocking { riempi(it) } } }
    private var ambito: CoroutineScope? = null

    /** La regia della foto di adesso; null nelle scene senza la sezione. */
    var regia: RegiaAllineamento? = null
        private set

    /**
     * La regia della [scena], nuova per ogni foto (la sezione ricorda righe aperte e risposte); null per le scene che
     * non la mostrano, che restano come prima: niente sezione e niente riga in fondo alla barra laterale.
     */
    fun prepara(scena: SchermataScatto, versione: String): RegiaAllineamento? {
        ambito?.cancel()
        ambito = null
        regia = null
        if (!scena.allineamento) return null
        val a = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { ambito = it }
        val copie = if (scena.conCopie) cartellaConCopie else File(cartella, "senza-copie")
        return RegiaAllineamento(piattaforma(scena), db.value, { motore(scena) }, copie, versione, a, orologio = { ADESSO })
            .also { regia = it }
    }

    /**
     * Dopo la prima composizione: i dispositivi e le copie della scena sono arrivati nella sezione (letti dal database e
     * dalla cartella, fuori dal thread della finestra). Solo se la sezione è composta: nella striscia non c'è.
     */
    fun attesa(scena: SchermataScatto, sezioneInVista: Boolean) {
        val r = regia ?: return
        if (!sezioneInVista) return
        val dispositivi = abbinati(scena).size
        val copie = if (scena.conCopie) COPIE.size else 0
        val fine = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < fine) {
            val s = r.stato.value
            if (s.dispositivi.size == dispositivi && s.copie.size == copie && s.nomeQui.isNotEmpty()) return
            Thread.sleep(20)
        }
        error("La scena ${scena.nome} non arriva ai suoi dati: ${r.stato.value}")
    }

    fun chiudi() {
        ambito?.cancel()
        if (db.isInitialized()) db.value.close()
        cartella.deleteRecursively()
    }

    // ---- I dati finti

    private const val REDMI = "redmi-12"
    private const val PIXEL = "pixel-8"
    private const val GALAXY = "galaxy-a54"
    private const val MOTO = "moto-g84"
    private const val NOTE = "redmi-note-13"
    private const val TAB = "lenovo-tab"

    private val NOMI = mapOf(
        REDMI to "Redmi 12", PIXEL to "Pixel 8", GALAXY to "Galaxy A54", MOTO to "Moto G84", NOTE to "Redmi Note 13", TAB to "Lenovo Tab M10",
    )

    /** L'ultimo allineamento di ogni dispositivo: adesso, oggi alle 21:14, ieri alle 22:03, mai. */
    private val ULTIMI = mapOf(
        REDMI to ADESSO - 20_000, PIXEL to ora(9, 21, 14), GALAXY to ora(8, 22, 3), NOTE to ora(9, 20, 47), TAB to ora(9, 19, 30),
    )

    /** Le copie automatiche delle foto che le mostrano: stasera, il 7 e il 2 dicembre. */
    private val COPIE = listOf(ora(9, 21, 5) to MotivoCopia.PRIMA_UNIONE, ora(7, 15, 30) to MotivoCopia.FRENO, ora(2, 10, 12) to MotivoCopia.TORNA)

    private val cartellaConCopie: File by lazy {
        File(cartella, "con-copie").also { c ->
            val dentro = File(c, CopieAutomatiche.CARTELLA).apply { mkdirs() }
            for ((quando, motivo) in COPIE) {
                val t = LocalDateTime.ofEpochSecond(quando / 1000, 0, ZoneOffset.UTC)
                // Lo stesso nome che darebbe CopieAutomatiche.fai: l'elenco legge data e motivo da lì.
                val nome = "copia-%04d-%02d-%02d-%02d%02d%02d-000-%s.json".format(t.year, t.monthValue, t.dayOfMonth, t.hour, t.minute, t.second, motivo.codice)
                File(dentro, nome).writeText("{}")
            }
        }
    }

    private fun ora(giorno: Int, ore: Int, minuti: Int): Long =
        LocalDateTime.of(2026, 12, giorno, ore, minuti).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private suspend fun riempi(db: FonotecaDb) {
        val a = db.allineamento()
        for ((id, nome) in NOMI) {
            a.aggiungiDispositivo(DispositivoAllineato(id = id, nome = nome, tipo = "telefono", abbinatoIl = ora(1, 18, 0), primaUnioneIl = ora(1, 18, 5)))
            ULTIMI[id]?.let { a.segnaAllineato(id, it) }
        }
    }

    /** I telefoni abbinati della [scena]. */
    private fun abbinati(scena: SchermataScatto): List<String> = when (scena) {
        SchermataScatto.TELEFONO_PC_STATO -> listOf(REDMI, PIXEL, GALAXY, MOTO, NOTE, TAB)
        SchermataScatto.TELEFONO_PC_UNIONE, SchermataScatto.TELEFONO_PC_FRENO, SchermataScatto.TELEFONO_PC_TOGLI,
        SchermataScatto.TELEFONO_PC_COPIE_ABBINATO, SchermataScatto.BARRA_ALLINEAMENTO -> listOf(REDMI)
        else -> emptyList()
    }

    private fun piattaforma(scena: SchermataScatto): PiattaformaAllineamento {
        val abbinati = abbinati(scena)
        val passo = when (scena) {
            SchermataScatto.TELEFONO_PC_PRONTI -> PassoAbbinamento.CercaTelefoni(listOf(TelefonoPronto(REDMI, "Redmi 12"), TelefonoPronto(PIXEL, "Pixel 8")))
            SchermataScatto.TELEFONO_PC_INDIRIZZO -> PassoAbbinamento.CercaTelefoni(emptyList())
            SchermataScatto.TELEFONO_PC_CODICE -> PassoAbbinamento.MostraCodice("Redmi 12", "482913")
            SchermataScatto.TELEFONO_PC_CODICE_SBAGLIATO -> PassoAbbinamento.MostraCodice("Redmi 12", "607154", TestiAllineamento.CODICE_NUOVO_SUL_PC)
            SchermataScatto.TELEFONO_PC_TROPPI -> PassoAbbinamento.Fermo(TestiAllineamento.TROPPI_TENTATIVI)
            else -> null
        }
        return PiattaformaDiScena(
            abbinati.map { VoceAbbinata(it, NOMI.getValue(it)) },
            collegati = abbinati.filter { it != GALAXY && it != MOTO }.toSet(),
            passo = passo,
            rimandate = if (scena == SchermataScatto.TELEFONO_PC_STATO) setOf(TAB) else emptySet(),
        )
    }

    private fun motore(scena: SchermataScatto): MotoreVisto = when (scena) {
        SchermataScatto.TELEFONO_PC_STATO -> MotoreAllineamentoDiScena(
            mapOf(REDMI to ALLINEATI, PIXEL to ALLINEATI, GALAXY to ALLINEATI, NOTE to ALLINEATI, TAB to EsitoAllineamento.PrimaUnioneDaConfermare(anteprima(TAB))),
            avanzamento = mapOf(NOTE to Avanzamento(1_200, 3_400)),
        )
        SchermataScatto.TELEFONO_PC_UNIONE -> MotoreAllineamentoDiScena(mapOf(REDMI to EsitoAllineamento.PrimaUnioneDaConfermare(anteprima(REDMI))))
        SchermataScatto.TELEFONO_PC_FRENO -> MotoreAllineamentoDiScena(mapOf(REDMI to EsitoAllineamento.FrenoDaConfermare(DomandaFreno(REDMI, "Redmi 12", FRENO))))
        else -> MotoreAllineamentoDiScena(abbinati(scena).associateWith { ALLINEATI })
    }

    private val ALLINEATI = EsitoAllineamento.Allineati(0, 0)

    /** "Il telefono vuole togliere 150 preferiti da questo PC. Va bene?" */
    private val FRENO = Cancellazioni(
        mapOf(TipoElemento.PREFERITO_BRANO to (1..150).map { "yt:finto$it" }),
        mapOf(TipoElemento.PREFERITO_BRANO to 412),
    )

    /** L'anteprima del piano (2.5): 19 e 17 playlist, Estate e Corsa unite per nome. */
    private fun anteprima(id: String) = AnteprimaPrimaUnione(
        id, NOMI.getValue(id),
        AnteprimaUnione(
            locale = Conteggi(17, 390, 0, 7_950), remoto = Conteggi(19, 412, 0, 8_200), dopo = Conteggi(21, 431, 0, 8_370),
            unitePerNome = listOf("Estate", "Corsa"), toltiDalLocale = emptyList(), toltiDalRemoto = emptyList(),
        ),
        arrivano = Conteggi(4, 41, 0, 420), partono = Conteggi(2, 19, 0, 170),
    )
}

/** La piattaforma delle foto: stati fissi, e ogni tasto non fa niente (nessun telefono, nessuna rete). */
private class PiattaformaDiScena(
    abbinati: List<VoceAbbinata>,
    collegati: Set<String>,
    passo: PassoAbbinamento?,
    rimandate: Set<String>,
) : PiattaformaAllineamento {
    override val sulPc = true
    override val nomeQui: StateFlow<String> = MutableStateFlow("PC di casa")
    override val abbinati: StateFlow<List<VoceAbbinata>> = MutableStateFlow(abbinati)
    override val collegati: StateFlow<Set<String>> = MutableStateFlow(collegati)
    override val problemi: StateFlow<Map<String, String>> = MutableStateFlow(emptyMap())
    override val passo: StateFlow<PassoAbbinamento?> = MutableStateFlow(passo)
    override val messaggio: StateFlow<String?> = MutableStateFlow(null)
    override val apriCartellaCopie: () -> Unit = {}
    override val unioniRimandate: StateFlow<Set<String>> = MutableStateFlow(rimandate)
    override fun apriAbbinamento() = Unit
    override fun chiudiAbbinamento() = Unit
    override fun scegli(id: String) = Unit
    override fun scriviCodice(cifre: String) = Unit
    override fun cambiaNomeQui(nome: String) = Unit
    override fun rinomina(id: String, nome: String) = Unit
    override fun togli(id: String) = Unit
    override fun allineaAdesso(id: String) = Unit
    override fun dimenticaMessaggio() = Unit
    override fun rimandaUnione(id: String, rimandata: Boolean) = Unit
}

/** Il motore delle foto: esiti e avanzamento già pronti, un giro fatto con ognuno; le risposte non cambiano niente. */
private class MotoreAllineamentoDiScena(esiti: Map<String, EsitoAllineamento>, avanzamento: Map<String, Avanzamento> = emptyMap()) : MotoreVisto {
    override val esiti: StateFlow<Map<String, EsitoAllineamento>> = MutableStateFlow(esiti)
    override val giri: StateFlow<Map<String, Int>> = MutableStateFlow(esiti.mapValues { 1 })
    override val avanzamento: StateFlow<Map<String, Avanzamento>> = MutableStateFlow(avanzamento)
    override fun confermaPrimaUnione(idAltro: String) = Unit
    override fun rispondiFreno(idAltro: String, togli: Boolean) = Unit
}
