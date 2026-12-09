package it.fonoteca.allineamento

import it.fonoteca.sorgenti.Rete
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.IOException
import kotlin.random.Random

/**
 * La prova a caso della Z1 rifatta sui database veri con il motore (fetta Z4): un PC e due telefoni che si allineano
 * solo passando dal PC, 300 modifiche a caso fatte con le scritture dell'app (gli inneschi lasciano i segni), orologi
 * dei telefoni spostati fino a due ore, allineamenti in momenti a caso e a volte interrotti a metà, blocchi piccoli.
 * Alla fine, dopo qualche giro completo, le tre impronte sono uguali e le tabelle di ognuno sono quelle dei suoi segni.
 * I semi sono fissi: un fallimento si ripete lanciando lo stesso seme.
 */
@RunWith(Parameterized::class)
class MotoreACasoTest(private val seme: Long) {
    @get:Rule val cartella = TemporaryFolder()
    private val aperti = mutableListOf<DispositivoDiProva>()

    private val passatePrima = Rete.vigile.passate

    @After fun chiudi() {
        aperti.forEach { it.close() }
        assertEquals("nessuna richiesta a YouTube", passatePrima, Rete.vigile.passate)
    }

    @Test fun treDispositiviArrivanoUguali() = runBlocking {
        val caso = Random(seme)
        // Il freno qui non scatta mai: ha le sue prove, e una risposta a caso non direbbe niente di più.
        val senzaFreno = Freno(massimoPerTipo = Int.MAX_VALUE, percentuale = 100, minimo = Int.MAX_VALUE)
        fun nuovo(id: String, scarto: Long) =
            DispositivoDiProva(id, cartella.root, scarto, senzaFreno, quantiPerBlocco = 2 + caso.nextInt(20)).also { aperti += it }
        val pc = nuovo("pc", 0)
        val telefoni = listOf(nuovo("telefono-1", scartoACaso(caso)), nuovo("telefono-2", scartoACaso(caso)))
        pc.brani(*(1..40).toList().toIntArray())
        telefoni[0].brani(*((1..30) + (41..50)).toIntArray())
        telefoni[1].brani(*(20..60).toList().toIntArray())
        val tutti = listOf(pc) + telefoni
        val uniti = mutableSetOf<String>()

        suspend fun giro(telefono: DispositivoDiProva, guasto: Boolean) {
            if (telefono.id !in uniti) {
                unisci(pc, telefono)
                uniti += telefono.id
                return
            }
            try {
                val esito = allinea(pc, telefono, guastoDopo = if (guasto) caso.nextInt(12) else null)
                assertTrue("seme $seme: $esito", esito is EsitoAllineamento.Allineati)
            } catch (e: IOException) {
                if (!guasto) throw e
            }
        }

        repeat(MODIFICHE) { n ->
            val d = tutti[caso.nextInt(tutti.size)]
            d.spostaOrologio()
            modificaACaso(d, caso)
            if (n % 15 == 14 || caso.nextInt(25) == 0) giro(telefoni[caso.nextInt(2)], guasto = caso.nextInt(4) == 0)
        }
        repeat(3) { telefoni.forEach { giro(it, guasto = false) } }
        val impronte = tutti.map { it.impronta() }
        assertEquals("seme $seme", 1, impronte.toSet().size)
        tutti.forEach { controllaTabelle(it.db) }
    }

    private fun scartoACaso(caso: Random) = caso.nextLong(-2 * ORA, 2 * ORA)

    private suspend fun modificaACaso(d: DispositivoDiProva, caso: Random) {
        val brani = d.db.copia().brani().map { it.chiave.removePrefix("yt:id").toInt() }
        fun brano() = brani[caso.nextInt(brani.size)]
        val playlist = d.db.copia().playlist()
        val una = playlist.takeIf { it.isNotEmpty() }?.let { it[caso.nextInt(it.size)] }
        when (caso.nextInt(10)) {
            0, 1 -> d.cuore(brano())
            2 -> d.cuori().takeIf { it.isNotEmpty() }?.let { d.togliCuore(it.random(caso)) }
            3 -> d.playlist(NOMI[caso.nextInt(NOMI.size)], *IntArray(1 + caso.nextInt(4)) { brano() })
            4 -> una?.let { d.db.playlist().rinomina(it.id, NOMI[caso.nextInt(NOMI.size)], d.adesso()) }
            5 -> una?.let { d.db.playlistViste().aggiungiInFondo(it.id, List(1 + caso.nextInt(3)) { "yt:id${brano()}" }, d.adesso()) }
            6 -> una?.let { p ->
                val voci = d.db.playlist().voci(p.id).map { it.chiaveBrano }.shuffled(caso)
                d.db.playlist().riordina(p.id, if (voci.isNotEmpty() && caso.nextBoolean()) voci.drop(1) else voci, d.adesso())
            }
            7 -> una?.takeIf { caso.nextInt(3) == 0 }?.let { d.db.playlist().elimina(it.id) }
            8 -> d.ascolto(brano(), 1_000_000L * caso.nextInt(200))
            else -> d.db.allineamento().cambiaImpostazione(GRUPPI_IMPOSTAZIONI.random(caso), "valore ${caso.nextInt(5)}")
        }
    }

    companion object {
        private const val MODIFICHE = 300
        private const val ORA = 3_600_000L
        private val NOMI = listOf("Estate", "estate", " Corsa ", "corsa", "Viaggio", "Sera", "Mix")

        @JvmStatic
        @Parameterized.Parameters(name = "seme {0}")
        fun semi(): List<Long> = listOf(3, 17, 29, 41, 59, 73, 89, 101, 127, 139, 151, 167, 181, 199, 211, 227, 241, 257, 271, 283)
    }
}
