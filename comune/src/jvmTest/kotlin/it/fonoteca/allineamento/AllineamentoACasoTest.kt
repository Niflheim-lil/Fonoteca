package it.fonoteca.allineamento

import it.fonoteca.allineamento.TipoElemento.ABBINAMENTO_SPOTIFY
import it.fonoteca.allineamento.TipoElemento.ASCOLTO
import it.fonoteca.allineamento.TipoElemento.IMPOSTAZIONI
import it.fonoteca.allineamento.TipoElemento.ORDINE_PLAYLIST
import it.fonoteca.allineamento.TipoElemento.PLAYLIST
import it.fonoteca.allineamento.TipoElemento.PREFERITO_ALBUM
import it.fonoteca.allineamento.TipoElemento.PREFERITO_BRANO
import it.fonoteca.allineamento.TipoElemento.VOCE_PLAYLIST
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import kotlin.random.Random

/**
 * La prova a caso della fetta Z1: un PC e due telefoni (che si allineano solo passando dal PC), 1.000 modifiche a caso,
 * allineamenti in momenti a caso e a volte interrotti a metà, orologi dei telefoni sbagliati di qualche ora, prima
 * unione, freno con risposte a caso. Alla fine, dopo qualche giro completo, i tre stati devono essere identici fra
 * loro e uguali all'unione di tutti i segni mai scritti, e le tre impronte uguali. I semi sono fissi: un fallimento
 * si ripete lanciando lo stesso seme.
 */
@RunWith(Parameterized::class)
class AllineamentoACasoTest(private val seme: Long) {
    @Test fun treDispositiviArrivanoUguali() = Simulazione(seme).esegui()

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "seme {0}")
        fun semi(): List<Long> = listOf(
            3, 17, 29, 41, 59, 73, 89, 101, 127, 139, 151, 167, 181, 199, 211, 227, 241, 257, 271, 283,
            307, 313, 331, 347, 359, 373, 389, 401, 419, 433, 449, 461, 479, 491, 503, 521, 541, 557, 569, 587,
            601, 613, 631, 643, 659, 673, 691, 709, 727, 739,
        )
    }
}

private const val MODIFICHE = 1_000
private const val ORA = 3_600_000L

/** Un dispositivo come lo vedranno Z2 e Z4: segni con numero progressivo, orologio ibrido, punto di arrivo per altro. */
private class Dispositivo(val codice: String, var scarto: Long) {
    val stato = HashMap<ChiaveElemento, Segno>()
    val numero = HashMap<ChiaveElemento, Long>()
    var ultimoNumero = 0L
    var orologio = Orologio(codice)
    val ricevutoDa = HashMap<String, Long>()
    val unitoCon = HashSet<String>()
    var contatore = 0

    fun adesso(t: Long) = t + scarto

    fun salva(s: Segno) {
        stato[s.id] = s
        numero[s.id] = ++ultimoNumero
    }

    /** Le novità dopo il numero [n], in ordine di numero, con il loro numero. */
    fun novitaDopo(n: Long): List<Pair<Long, Segno>> =
        numero.entries.filter { it.value > n }.sortedBy { it.value }.map { it.value to stato.getValue(it.key) }

    fun ricevi(da: String, blocco: List<Pair<Long, Segno>>) {
        val segni = blocco.map { it.second }
        orologio = orologio.dopo(segni)
        for (s in segni) unisci(stato[s.id], s)?.let(::salva)
        ricevutoDa[da] = blocco.last().first
    }
}

private class Simulazione(seme: Long) {
    private val caso = Random(seme)
    private val pc = Dispositivo("pc-casa", 0)
    private val telefoni = listOf(Dispositivo("telefono-1", scartoACaso()), Dispositivo("telefono-2", scartoACaso()))
    private val tutti = mutableListOf<Segno>()
    private var t = 10_000_000L
    private val brani = (0 until 30).map { "yt:b$it" }
    private val nomi = listOf("Estate", "estate", " Corsa ", "corsa", "Viaggio", "Sera", "Mix")

    private fun scartoACaso() = (caso.nextLong(-3 * ORA, 3 * ORA + 1)).takeIf { caso.nextInt(3) > 0 } ?: 0L

    fun esegui() {
        libreriePrima()
        repeat(MODIFICHE) {
            t += caso.nextLong(0, 4_000) + if (caso.nextInt(50) == 0) caso.nextLong(ORA) else 0
            if (caso.nextInt(100) < 8) allinea(telefoni.random(caso), interrompibile = true, freno = true)
            if (caso.nextInt(100) == 0) telefoni.random(caso).scarto = scartoACaso()
            val chi = when (caso.nextInt(100)) {
                in 0..39 -> pc
                in 40..74 -> telefoni[0]
                else -> telefoni[1]
            }
            modificaACaso(chi)
        }
        repeat(3) { telefoni.forEach { allinea(it, interrompibile = false, freno = false) } }

        val atteso = statoDi(tutti)
        val dispositivi = listOf(pc) + telefoni
        for (d in dispositivi) assertEquals("stato di ${d.codice} diverso dall'unione di tutti i segni", atteso, d.stato.toMap())
        val impronte = dispositivi.map { impronta(it.stato) }.toSet()
        assertEquals("impronte diverse: $impronte", 1, impronte.size)
    }

    /**
     * Librerie di prima dell'aggiornamento, segnate come farà la migrazione: il PC ha la copia del primo telefono
     * (stessi uid, ascolti e preferiti), tutti hanno playlist con nomi uguali e le impostazioni con l'ora zero.
     */
    private fun libreriePrima() {
        val (tel1, tel2) = telefoni
        fun copia(d: Dispositivo) {
            playlistIniziale(d, "p:1000:1", "Di casa", listOf("yt:b1", "yt:b2", "yt:b3"), 1_000)
            for (i in 0..4) iniziale(d, Segno(PREFERITO_BRANO, brani[i], Versione(2_000L + i, d.codice)))
            for (i in 0..2) iniziale(d, Segno(ASCOLTO, chiaveAscolto(brani[i], 3_000L + i), Versione(3_000L + i, d.codice), valore = Valore.Testo("180")))
        }
        copia(pc)
        copia(tel1)
        playlistIniziale(pc, "p:4000:2", "Estate", listOf("yt:b5", "yt:b6"), 4_000)
        playlistIniziale(tel1, "p:4100:7", "estate", listOf("yt:b7", "yt:b5"), 4_100)
        playlistIniziale(tel2, "p:4200:3", " Corsa", listOf("yt:b8"), 4_200)
        playlistIniziale(tel2, "p:4300:4", "Estate ", listOf("yt:b9"), 4_300)
        for (d in listOf(pc, tel1, tel2)) {
            for (g in listOf("aspetto", "audio", "radio")) iniziale(d, Segno(IMPOSTAZIONI, g, Versione(0, d.codice), valore = Valore.Testo("$g di ${d.codice}")))
            d.orologio = d.orologio.dopo(d.stato.values)
        }
    }

    private fun iniziale(d: Dispositivo, s: Segno) {
        d.salva(s)
        tutti += s
    }

    private fun playlistIniziale(d: Dispositivo, uid: String, nome: String, elenco: List<String>, ora: Long) {
        iniziale(d, Segno(PLAYLIST, uid, Versione(ora, d.codice), valore = Valore.Playlist(nome, false)))
        elenco.forEach { iniziale(d, Segno(VOCE_PLAYLIST, chiaveVoce(uid, it), Versione(ora, d.codice))) }
        iniziale(d, Segno(ORDINE_PLAYLIST, uid, Versione(ora, d.codice), valore = Valore.Ordine(elenco)))
    }

    /** Una modifica locale, con la versione dell'orologio ibrido: quello che farà un innesco della Z2. */
    private fun scrivi(d: Dispositivo, tipo: TipoElemento, chiave: String, cancellato: Boolean = false, valore: Valore? = null) {
        val versione = d.orologio.prossima(d.adesso(t))
        d.orologio = d.orologio.dopo(versione)
        val s = Segno(tipo, chiave, versione, cancellato, valore)
        d.salva(s)
        tutti += s
    }

    private fun modificaACaso(d: Dispositivo) {
        val v = vista(d.stato)
        val playlist = v.playlist.values.toList()
        val aMano = playlist.filter { !it.bloccoUnico }
        when (caso.nextInt(100)) {
            in 0..18 -> brani.random(caso).let { scrivi(d, PREFERITO_BRANO, it, cancellato = it in v.preferitiBrani) }
            19 -> v.preferitiBrani.forEach { scrivi(d, PREFERITO_BRANO, it, cancellato = true) }
            in 20..24 -> "al:${caso.nextInt(8)}".let { scrivi(d, PREFERITO_ALBUM, it, cancellato = it in v.preferitiAlbum) }
            in 25..29 -> if (caso.nextInt(4) == 0) {
                val uid = PREFISSO_ESTERNO + "spotify:${caso.nextInt(4)}"
                scrivi(d, PLAYLIST, uid, valore = Valore.Playlist(nomi.random(caso), true, "spotify"))
                scrivi(d, ORDINE_PLAYLIST, uid, valore = Valore.Ordine(brani.shuffled(caso).take(caso.nextInt(1, 6))))
            } else {
                val uid = "u-${d.codice}-${d.contatore++}"
                scrivi(d, PLAYLIST, uid, valore = Valore.Playlist(nomi.random(caso), false))
                scrivi(d, ORDINE_PLAYLIST, uid, valore = Valore.Ordine(emptyList()))
            }
            in 30..34 -> playlist.randomOrNull(caso)?.let {
                scrivi(d, PLAYLIST, it.uid, valore = Valore.Playlist(nomi.random(caso), it.bloccoUnico, it.dati))
            }
            in 35..37 -> playlist.randomOrNull(caso)?.let { p ->
                // Gli inneschi della Z2 possono scrivere i segni della cancellazione in qualunque ordine.
                val scritture = mutableListOf<() -> Unit>(
                    { scrivi(d, PLAYLIST, p.uid, cancellato = true, valore = Valore.Playlist(p.nome, p.bloccoUnico, p.dati)) },
                    { scrivi(d, ORDINE_PLAYLIST, p.uid, cancellato = true) },
                )
                if (!p.bloccoUnico) p.brani.distinct().forEach { b -> scritture += { scrivi(d, VOCE_PLAYLIST, chiaveVoce(p.uid, b), cancellato = true) } }
                scritture.shuffled(caso).forEach { it() }
            }
            in 38..54 -> playlist.randomOrNull(caso)?.let { p ->
                if (p.bloccoUnico) {
                    scrivi(d, ORDINE_PLAYLIST, p.uid, valore = Valore.Ordine(brani.shuffled(caso).take(caso.nextInt(1, 6))))
                } else {
                    val b = brani.filter { it !in p.brani }.randomOrNull(caso) ?: return
                    scrivi(d, VOCE_PLAYLIST, chiaveVoce(p.uid, b))
                    scrivi(d, ORDINE_PLAYLIST, p.uid, valore = Valore.Ordine(p.brani + b))
                }
            }
            in 55..62 -> aMano.filter { it.brani.isNotEmpty() }.randomOrNull(caso)?.let { p ->
                val b = p.brani.random(caso)
                scrivi(d, VOCE_PLAYLIST, chiaveVoce(p.uid, b), cancellato = true)
                scrivi(d, ORDINE_PLAYLIST, p.uid, valore = Valore.Ordine(p.brani - b))
            }
            in 63..67 -> aMano.randomOrNull(caso)?.let { p ->
                scrivi(d, ORDINE_PLAYLIST, p.uid, valore = Valore.Ordine(p.brani.shuffled(caso)))
            }
            in 68..84 -> {
                // A volte lo stesso ascolto (brano e ora di inizio) arriva da più dispositivi, come dalla copia.
                val inizio = if (caso.nextInt(10) == 0) 5_000L + caso.nextInt(5) * 1_000L else d.adesso(t)
                scrivi(d, ASCOLTO, chiaveAscolto(brani.random(caso), inizio), valore = Valore.Testo("${caso.nextInt(300)}"))
            }
            in 85..87 -> v.ascolti.keys.randomOrNull(caso)?.let { scrivi(d, ASCOLTO, it, cancellato = true) }
            in 88..94 -> scrivi(d, IMPOSTAZIONI, listOf("aspetto", "audio", "radio").random(caso), valore = Valore.Testo("${d.codice} ${caso.nextInt(1000)}"))
            else -> "sp:${caso.nextInt(10)}".let {
                if (it in v.abbinamenti && caso.nextInt(3) == 0) scrivi(d, ABBINAMENTO_SPOTIFY, it, cancellato = true)
                else scrivi(d, ABBINAMENTO_SPOTIFY, it, valore = Valore.Testo("CERTO ${caso.nextInt(100)}"))
            }
        }
    }

    /** Un allineamento fra il PC e [telefono]: prima il PC riceve (con la prima unione, la prima volta), poi il telefono. */
    private fun allinea(telefono: Dispositivo, interrompibile: Boolean, freno: Boolean) {
        val daTelefono = telefono.novitaDopo(pc.ricevutoDa[telefono.codice] ?: 0)
        val esito = controllaOrologi(pc.adesso(t), telefono.adesso(t), daTelefono.map { it.second })
        assertFalse("gli orologi non devono fermare questa prova: $esito", esito is EsitoOrologi.Stop)

        if (telefono.codice !in pc.unitoCon) {
            val unione = primaUnione(pc.stato.toMap(), statoDi(daTelefono.map { it.second }), pc.orologio, pc.adesso(t))
            if (daTelefono.isNotEmpty()) pc.ricevi(telefono.codice, daTelefono)
            pc.orologio = unione.orologio
            for (s in unione.modifiche) {
                unisci(pc.stato[s.id], s)?.let(pc::salva)
                tutti += s
            }
            pc.unitoCon += telefono.codice
        } else if (!ricevi(pc, telefono, daTelefono, interrompibile, freno)) {
            return
        }
        ricevi(telefono, pc, pc.novitaDopo(telefono.ricevutoDa[pc.codice] ?: 0), interrompibile, freno)
    }

    /** Riceve a blocchi di grandezza a caso; false se si è interrotto a metà. Il freno guarda tutto l'allineamento. */
    private fun ricevi(chi: Dispositivo, da: Dispositivo, novita: List<Pair<Long, Segno>>, interrompibile: Boolean, freno: Boolean): Boolean {
        if (novita.isEmpty()) return true
        val segni = novita.map { it.second }
        if (freno) {
            val prima = chi.stato.toMap()
            val c = cancellazioni(prima, segni)
            if (!c.nessuna && Freno().scatta(c) && caso.nextBoolean()) {
                chi.ricevi(da.codice, novita)
                val rifiuto = rifiutaCancellazioni(prima, segni, c, chi.orologio, chi.adesso(t))
                chi.orologio = rifiuto.orologio
                for (s in rifiuto.segni) {
                    unisci(chi.stato[s.id], s)?.let(chi::salva)
                    tutti += s
                }
                return true
            }
        }
        for (blocco in novita.chunked(caso.nextInt(1, 40))) {
            chi.ricevi(da.codice, blocco)
            if (interrompibile && caso.nextInt(10) == 0) return false
        }
        return true
    }
}
