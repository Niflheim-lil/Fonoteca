package it.fonoteca.ui.pagine

import it.fonoteca.ui.Pagina
import it.fonoteca.ui.Scheda
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

/**
 * Il tasto indietro del telefono prima e dopo la W14. [GuscioDiOggi] è la copia delle righe del guscio del telefono al
 * commit 21251a9 (app/.../ui/Guscio.kt, righe 50-58, 72-83, 96-97), [GuscioConStato] lo stesso guscio sopra
 * [StatoNavigazione]. Tutti e due registrano i gesti come Android: prima i due del guscio, poi quelli delle schermate
 * (più in basso nell'albero); vince l'ultimo registrato fra gli attivi, e senza gesti attivi Android chiude l'app.
 * Le stesse azioni, anche a caso, devono dare sempre lo stesso stato e lo stesso indietro.
 */
class IndietroDelTelefonoTest {
    /** Un gesto registrato: attivo o no, e cosa fa. */
    private class Gesto(val attivo: Boolean, val azione: () -> Unit)

    private interface Guscio {
        val scheda: Scheda
        var pagina: Pagina
        val pila: List<Destinazione>
        val navigazione: Navigazione
        fun apriAspetto()
        fun barraSchede(s: Scheda)
        fun gestiDelGuscio(): List<Gesto>

        /** I gesti delle schermate composte (Player, Coda, Testo, Audio, Timer; Aspetto e Audio dalle Impostazioni). */
        fun gestiDelleSchermate(): List<Gesto> = when (pagina) {
            Pagina.PLAYER -> listOf(Gesto(true) { pagina = Pagina.NESSUNA })
            Pagina.CODA, Pagina.TESTO, Pagina.AUDIO, Pagina.TIMER -> listOf(Gesto(true) { pagina = Pagina.PLAYER })
            Pagina.NESSUNA -> when (pila.lastOrNull()) {
                Destinazione.Aspetto, Destinazione.Audio -> listOf(Gesto(true, navigazione.indietro))
                else -> emptyList()
            }
        }

        /** Il tasto indietro: false = nessun gesto attivo, Android chiude l'app. */
        fun indietro(): Boolean {
            val g = (gestiDelGuscio() + gestiDelleSchermate()).lastOrNull { it.attivo } ?: return false
            g.azione()
            return true
        }
    }

    private class GuscioDiOggi : Guscio {
        override var scheda = Scheda.HOME
        override var pagina = Pagina.NESSUNA
        override val pila = mutableListOf<Destinazione>()
        override val navigazione = Navigazione(apri = { pila.add(it); pagina = Pagina.NESSUNA }, indietro = { if (pila.isNotEmpty()) pila.removeAt(pila.lastIndex) })
        override fun apriAspetto() { if (pila.lastOrNull() != Destinazione.Impostazioni) navigazione.apri(Destinazione.Impostazioni) }
        override fun barraSchede(s: Scheda) { scheda = s; pila.clear() }
        override fun gestiDelGuscio() = listOf(
            Gesto(pagina == Pagina.NESSUNA && scheda != Scheda.HOME) { scheda = Scheda.HOME },
            Gesto(pagina == Pagina.NESSUNA && pila.isNotEmpty()) { pila.removeAt(pila.lastIndex) },
        )
    }

    private class GuscioConStato : Guscio {
        val nav = StatoNavigazione()
        override val scheda get() = nav.scheda
        override var pagina by nav::pagina
        override val pila get() = nav.pila
        override val navigazione get() = nav.navigazione
        override fun apriAspetto() = nav.apriImpostazioni()
        override fun barraSchede(s: Scheda) = nav.scegliScheda(s)
        override fun gestiDelGuscio() = listOf(
            Gesto(nav.indietroAllaHome) { nav.tornaAllaHome() },
            Gesto(nav.indietroNellaPila) { nav.togliUltima() },
        )
    }

    private val destinazioni = listOf(
        Destinazione.DiAlbum("MPREb1"), Destinazione.DiArtista("UC1", "Artista"), Destinazione.DiPlaylistLocale(3),
        Destinazione.Aspetto, Destinazione.Audio,
    )

    private fun stato(g: Guscio) = Triple(g.scheda, g.pagina, g.pila.toList())

    /** Un'azione a caso fra quelle che il telefono può fare, uguale sui due gusci; restituisce cosa ha fatto. */
    private fun azione(r: Random, gusci: List<Guscio>): String = when (r.nextInt(9)) {
        0 -> { val d = destinazioni.random(r); gusci.forEach { it.navigazione.apri(d) }; "apri $d" }
        1 -> { gusci.forEach { it.apriAspetto() }; "ingranaggio" }
        2 -> { val s = Scheda.entries.random(r); gusci.forEach { it.barraSchede(s) }; "scheda $s" }
        // Mini player e tocchi nel player: solo dove si vedono.
        3 -> { gusci.forEach { if (it.pagina == Pagina.NESSUNA) it.pagina = Pagina.PLAYER }; "player" }
        4 -> { val p = listOf(Pagina.CODA, Pagina.TESTO, Pagina.AUDIO, Pagina.TIMER).random(r); gusci.forEach { if (it.pagina == Pagina.PLAYER) it.pagina = p }; "sotto-pagina $p" }
        5 -> { gusci.forEach { if (it.pagina == Pagina.NESSUNA) it.pagina = Pagina.CODA }; "coda dal mini player" }
        6 -> { gusci.forEach { it.navigazione.indietro() }; "Indietro nella testata" }
        else -> {
            val esiti = gusci.map { it.indietro() }
            assertEquals("il tasto indietro chiude l'app su un guscio e non sull'altro", 1, esiti.distinct().size)
            "tasto indietro ${esiti.first()}"
        }
    }

    @Test fun leStesseAzioniDannoLoStessoStatoELoStessoIndietro() {
        repeat(200) { seme ->
            val r = Random(seme)
            val oggi = GuscioDiOggi(); val nuovo = GuscioConStato()
            val fatte = mutableListOf<String>()
            repeat(60) {
                val fatta = azione(r, listOf(oggi, nuovo))
                fatte += fatta
                assertEquals("seme $seme: $fatte", stato(oggi), stato(nuovo))
            }
            // Alla fine il tasto indietro svuota tutto nello stesso ordine fino all'uscita dall'app.
            while (true) {
                val a = oggi.indietro(); val b = nuovo.indietro()
                assertEquals("seme $seme", a, b)
                assertEquals("seme $seme", stato(oggi), stato(nuovo))
                if (!a) break
            }
            assertEquals(Triple(Scheda.HOME, Pagina.NESSUNA, emptyList<Destinazione>()), stato(nuovo))
        }
    }

    /** L'ordine del telefono di oggi: sotto-pagina del player, player, pila dall'ultima, Home, poi l'app si chiude. */
    @Test fun ordineDelTastoIndietroSulGuscioConStato() {
        val g = GuscioConStato()
        g.barraSchede(Scheda.LIBRERIA)
        g.navigazione.apri(Destinazione.DiAlbum("MPREb1"))
        g.apriAspetto()
        g.navigazione.apri(Destinazione.Aspetto)
        g.pagina = Pagina.PLAYER
        g.pagina = Pagina.TIMER
        val visti = mutableListOf(stato(g))
        while (g.indietro()) visti += stato(g)
        val album = Destinazione.DiAlbum("MPREb1")
        assertEquals(
            listOf(
                Triple(Scheda.LIBRERIA, Pagina.TIMER, listOf(album, Destinazione.Impostazioni, Destinazione.Aspetto)),
                Triple(Scheda.LIBRERIA, Pagina.PLAYER, listOf(album, Destinazione.Impostazioni, Destinazione.Aspetto)),
                Triple(Scheda.LIBRERIA, Pagina.NESSUNA, listOf(album, Destinazione.Impostazioni, Destinazione.Aspetto)),
                Triple(Scheda.LIBRERIA, Pagina.NESSUNA, listOf(album, Destinazione.Impostazioni)),
                Triple(Scheda.LIBRERIA, Pagina.NESSUNA, listOf(album)),
                Triple(Scheda.LIBRERIA, Pagina.NESSUNA, emptyList()),
                Triple(Scheda.HOME, Pagina.NESSUNA, emptyList()),
            ),
            visti,
        )
    }
}
