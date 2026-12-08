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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * La tabella dei casi delle regole dell'allineamento (fetta Z1). Ogni unione fra due dispositivi controlla anche che
 * l'ordine di arrivo non conti e che rifarla non cambi niente.
 */
@RunWith(Parameterized::class)
class RegoleAllineamentoTest(@Suppress("unused") private val nome: String, private val prova: () -> Unit) {
    @Test fun caso() = prova()

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{index}: {0}")
        fun casi(): List<Array<Any>> = CASI.map { (nome, prova) -> arrayOf(nome, prova) }
    }
}

// Codici dei dispositivi: il PC ha il codice più alto del telefono, così a parità d'ora vincerebbe lui.
private const val TEL = "a-telefono"
private const val PC = "b-pc"
private const val TEL2 = "c-telefono"

private fun v(ora: Long, chi: String) = Versione(ora, chi)
private fun cuore(brano: String, ora: Long, chi: String, via: Boolean = false) = Segno(PREFERITO_BRANO, brano, v(ora, chi), via)
private fun album(id: String, ora: Long, chi: String, via: Boolean = false) = Segno(PREFERITO_ALBUM, id, v(ora, chi), via)
private fun playlist(uid: String, nome: String, ora: Long, chi: String, via: Boolean = false, blocco: Boolean = false) =
    Segno(PLAYLIST, uid, v(ora, chi), via, Valore.Playlist(nome, blocco))
private fun voce(uid: String, brano: String, ora: Long, chi: String, via: Boolean = false) =
    Segno(VOCE_PLAYLIST, chiaveVoce(uid, brano), v(ora, chi), via)
private fun ordine(uid: String, brani: List<String>, ora: Long, chi: String, via: Boolean = false) =
    Segno(ORDINE_PLAYLIST, uid, v(ora, chi), via, if (via) null else Valore.Ordine(brani))
private fun ascolto(brano: String, inizio: Long, ora: Long, chi: String, secondi: Int = 200) =
    Segno(ASCOLTO, chiaveAscolto(brano, inizio), v(ora, chi), valore = Valore.Testo("$secondi"))
private fun impostazioni(gruppo: String, testo: String, ora: Long, chi: String) =
    Segno(IMPOSTAZIONI, gruppo, v(ora, chi), valore = Valore.Testo(testo))
private fun abbinamento(chiave: String, testo: String, ora: Long, chi: String, via: Boolean = false) =
    Segno(ABBINAMENTO_SPOTIFY, chiave, v(ora, chi), via, if (via) null else Valore.Testo(testo))

/** Una playlist a mano con i suoi brani, come la scrive un dispositivo dall'ora [ora] in poi. */
private fun playlistConBrani(uid: String, nome: String, brani: List<String>, ora: Long, chi: String): List<Segno> =
    listOf(playlist(uid, nome, ora, chi)) +
        brani.mapIndexed { i, b -> voce(uid, b, ora + 1 + i, chi) } +
        ordine(uid, brani, ora + 1 + brani.size, chi)

private fun stato(segni: List<Segno>) = statoDi(segni)

/** Unisce gli stati di due dispositivi nei due sensi, controlla che diano lo stesso e che rifarlo non cambi niente. */
private fun unione(a: List<Segno>, b: List<Segno>): StatoAllineato {
    val ab = applica(stato(a), b).stato
    val ba = applica(stato(b), a).stato
    assertEquals("l'ordine di arrivo non deve contare", ab, ba)
    assertEquals(impronta(ab), impronta(ba))
    assertTrue("rifare l'unione non cambia niente", applica(ab, b).cambiati.isEmpty() && applica(ab, a).cambiati.isEmpty())
    return ab
}

private fun brani(s: StatoAllineato, uid: String) = vista(s).playlist.getValue(uid).brani

/** Molti preferiti tolti: [quanti] cancellazioni su [totale] preferiti. */
private fun cuoriTolti(totale: Int, quanti: Int): Cancellazioni {
    val locale = stato((0 until totale).map { cuore("yt:$it", 10, TEL) })
    return cancellazioni(locale, (0 until quanti).map { cuore("yt:$it", 100, PC, via = true) })
}

private val CASI: List<Pair<String, () -> Unit>> = listOf(
    // ----- Chi vince
    "vince l'ora più alta" to {
        val vecchio = cuore("yt:1", 10, TEL)
        val nuovo = cuore("yt:1", 20, PC, via = true)
        assertSame(nuovo, vince(vecchio, nuovo))
        assertSame(nuovo, vince(nuovo, vecchio))
    },
    "a parità d'ora vince il codice del dispositivo più alto" to {
        val delTelefono = cuore("yt:1", 10, TEL)
        val delPc = cuore("yt:1", 10, PC, via = true)
        assertTrue(v(10, PC) > v(10, TEL))
        assertSame(delPc, vince(delTelefono, delPc))
        assertSame(delPc, vince(delPc, delTelefono))
    },
    "lo stesso segno arrivato due volte non cambia niente" to {
        val s = cuore("yt:1", 10, TEL)
        assertNull(unisci(s, s.copy()))
        val una = applica(emptyMap(), listOf(s))
        assertEquals(1, una.cambiati.size)
        assertTrue(applica(una.stato, listOf(s)).cambiati.isEmpty())
    },
    "un segno più vecchio non sostituisce quello più nuovo" to {
        val vecchio = cuore("yt:1", 10, TEL, via = true)
        val nuovo = cuore("yt:1", 20, TEL)
        assertNull(unisci(nuovo, vecchio))
        assertSame(nuovo, unisci(vecchio, nuovo))
        assertSame(vecchio, unisci(null, vecchio))
    },
    "la cancellazione più recente toglie il preferito" to {
        val s = unione(listOf(cuore("yt:1", 10, TEL)), listOf(cuore("yt:1", 20, PC, via = true)))
        assertFalse("yt:1" in vista(s).preferitiBrani)
    },
    "l'aggiunta più recente della cancellazione resta" to {
        val s = unione(listOf(cuore("yt:1", 30, TEL)), listOf(cuore("yt:1", 20, PC, via = true)))
        assertTrue("yt:1" in vista(s).preferitiBrani)
    },
    "a versione identica la presenza vince sulla cancellazione" to {
        val c = cuore("yt:1", 10, TEL)
        val via = cuore("yt:1", 10, TEL, via = true)
        assertSame(c, vince(c, via))
        assertSame(c, vince(via, c))
    },
    "riaggiunta dopo una cancellazione arrivata da un orologio avanti: vince la riaggiunta" to {
        // Il telefono ha l'orologio avanti di un'ora e toglie il cuore; il PC lo riceve e poi lo rimette.
        val tolto = cuore("yt:1", 3_600_000 + 1_000, TEL, via = true)
        val orologioPc = Orologio(PC, ultima = 900).dopo(listOf(tolto))
        val rimesso = Segno(PREFERITO_BRANO, "yt:1", orologioPc.prossima(adesso = 2_000))
        assertTrue(rimesso.versione > tolto.versione)
        val s = unione(listOf(cuore("yt:1", 500, PC), tolto), listOf(rimesso))
        assertTrue("yt:1" in vista(s).preferitiBrani)
    },
    "orologio ibrido: l'ora più grande fra quella del dispositivo e l'ultima più uno" to {
        val o = Orologio(PC, ultima = 100)
        assertEquals(v(101, PC), o.prossima(adesso = 50))
        assertEquals(v(500, PC), o.prossima(adesso = 500))
        assertEquals(900, o.dopo(v(900, TEL)).ultima)
        assertSame(o, o.dopo(v(10, TEL)))
        assertEquals(700, o.dopo(listOf(cuore("yt:1", 700, TEL), cuore("yt:2", 30, TEL))).ultima)
    },
    "elementi diversi non si toccano" to {
        val s = unione(listOf(cuore("yt:1", 10, TEL), album("al:1", 10, TEL)), listOf(cuore("yt:2", 20, PC)))
        assertEquals(setOf("yt:1", "yt:2"), vista(s).preferitiBrani)
        assertEquals(setOf("al:1"), vista(s).preferitiAlbum)
    },

    // ----- Playlist brano per brano
    "un brano aggiunto sul telefono e uno sul PC restano tutti e due" to {
        val base = playlistConBrani("u", "Estate", listOf("a", "b"), 10, TEL)
        val telefono = base + voce("u", "c", 100, TEL) + ordine("u", listOf("a", "b", "c"), 101, TEL)
        val pc = base + voce("u", "d", 200, PC) + ordine("u", listOf("a", "b", "d"), 201, PC)
        assertEquals(listOf("a", "b", "d", "c"), brani(unione(telefono, pc), "u"))
    },
    "rinomina sul PC e brano aggiunto sul telefono valgono tutte e due" to {
        val base = playlistConBrani("u", "Estate", listOf("a", "b"), 10, TEL)
        val telefono = base + voce("u", "c", 100, TEL) + ordine("u", listOf("a", "b", "c"), 101, TEL)
        val pc = base + playlist("u", "Estate 2026", 200, PC)
        val p = vista(unione(telefono, pc)).playlist.getValue("u")
        assertEquals("Estate 2026", p.nome)
        assertEquals(listOf("a", "b", "c"), p.brani)
    },
    "riordino sul PC e brano tolto sul telefono: il brano tolto non torna" to {
        val base = playlistConBrani("u", "Estate", listOf("a", "b", "c"), 10, TEL)
        val telefono = base + voce("u", "a", 100, TEL, via = true) + ordine("u", listOf("b", "c"), 101, TEL)
        val pc = base + ordine("u", listOf("c", "b", "a"), 200, PC)
        assertEquals(listOf("c", "b"), brani(unione(telefono, pc), "u"))
    },
    "brano tolto su uno e rimesso più tardi sull'altro: c'è" to {
        val base = playlistConBrani("u", "Estate", listOf("a", "b"), 10, TEL)
        val telefono = base + voce("u", "a", 100, TEL, via = true) + ordine("u", listOf("b"), 101, TEL)
        val pc = base + voce("u", "a", 200, PC) + ordine("u", listOf("b", "a"), 201, PC)
        assertEquals(listOf("b", "a"), brani(unione(telefono, pc), "u"))
    },
    "playlist cancellata e brano aggiunto dopo sull'altro: torna con il nome e i soli brani vivi" to {
        val base = playlistConBrani("u", "Estate", listOf("a", "b"), 10, TEL)
        val pc = base + playlist("u", "Estate", 100, PC, via = true) + voce("u", "a", 101, PC, via = true) +
            voce("u", "b", 102, PC, via = true) + ordine("u", emptyList(), 103, PC, via = true)
        val telefono = base + voce("u", "c", 200, TEL) + ordine("u", listOf("a", "b", "c"), 201, TEL)
        val p = vista(unione(telefono, pc)).playlist.getValue("u")
        assertEquals("Estate", p.nome)
        assertEquals(listOf("c"), p.brani)
    },
    "playlist cancellata dopo l'ultima modifica dell'altro: sparisce" to {
        val base = playlistConBrani("u", "Estate", listOf("a"), 10, TEL)
        val telefono = base + voce("u", "c", 100, TEL) + ordine("u", listOf("a", "c"), 101, TEL)
        val pc = base + playlist("u", "Estate", 200, PC, via = true) + voce("u", "a", 201, PC, via = true)
        assertFalse("u" in vista(unione(telefono, pc)).playlist)
    },
    "le voci cancellate insieme alla playlist, anche dopo il suo segno, non la fanno tornare" to {
        val base = playlistConBrani("u", "Estate", listOf("a", "b"), 10, TEL)
        val pc = base + playlist("u", "Estate", 299, PC, via = true) + voce("u", "a", 300, PC, via = true) +
            voce("u", "b", 301, PC, via = true) + ordine("u", emptyList(), 302, PC, via = true)
        assertFalse("u" in vista(unione(base, pc)).playlist)
    },
    "playlist cancellata e poi rinominata sull'altro: torna con i suoi brani" to {
        val base = playlistConBrani("u", "Corsa", listOf("a", "b"), 10, TEL)
        val pc = base + playlist("u", "Corsa", 100, PC, via = true)
        val telefono = base + playlist("u", "Corsa 2026", 200, TEL)
        val p = vista(unione(telefono, pc)).playlist.getValue("u")
        assertEquals("Corsa 2026", p.nome)
        assertEquals(listOf("a", "b"), p.brani)
    },
    "playlist cancellata e poi riordinata sull'altro: torna con i suoi brani" to {
        val base = playlistConBrani("u", "Corsa", listOf("a", "b"), 10, TEL)
        val pc = base + playlist("u", "Corsa", 100, PC, via = true)
        val telefono = base + ordine("u", listOf("b", "a"), 200, TEL)
        assertEquals(listOf("b", "a"), brani(unione(telefono, pc), "u"))
    },
    "playlist seguita: vale l'ultimo blocco intero, le voci non contano" to {
        val uid = PREFISSO_ESTERNO + "spotify:1"
        val telefono = listOf(playlist(uid, "Top", 10, TEL, blocco = true), ordine(uid, listOf("a", "b", "c"), 100, TEL))
        val pc = listOf(playlist(uid, "Top", 20, PC, blocco = true), ordine(uid, listOf("x", "y"), 200, PC), voce(uid, "z", 300, PC))
        assertEquals(listOf("x", "y"), brani(unione(telefono, pc), uid))
    },
    "brani dell'ordine senza voce non compaiono, voci fuori dall'ordine vanno in fondo dalla più vecchia" to {
        val s = stato(
            listOf(
                playlist("u", "Mix", 5, TEL), voce("u", "a", 10, TEL), voce("u", "c", 30, TEL), voce("u", "b", 20, TEL),
                ordine("u", listOf("c", "z"), 40, TEL),
            ),
        )
        assertEquals(listOf("c", "a", "b"), brani(s, "u"))
    },
    "i doppioni dell'ordine restano" to {
        val s = stato(playlistConBrani("u", "Mix", listOf("a", "b"), 10, TEL) + ordine("u", listOf("a", "b", "a"), 50, TEL))
        assertEquals(listOf("a", "b", "a"), brani(s, "u"))
    },
    "le voci arrivate prima della playlist si vedono quando arriva la playlist" to {
        val senza = stato(listOf(voce("u", "a", 11, TEL), ordine("u", listOf("a"), 12, TEL)))
        assertFalse("u" in vista(senza).playlist)
        val con = applica(senza, listOf(playlist("u", "Mix", 30, TEL))).stato
        assertEquals(listOf("a"), brani(con, "u"))
    },
    "la stessa playlist importata su tutti e due diventa una" to {
        val uid = PREFISSO_ESTERNO + "spotify:7"
        val s = unione(
            listOf(playlist(uid, "Radar", 10, TEL, blocco = true), ordine(uid, listOf("a"), 11, TEL)),
            listOf(playlist(uid, "Radar", 20, PC, blocco = true), ordine(uid, listOf("a", "b"), 21, PC)),
        )
        assertEquals(1, vista(s).playlist.size)
        assertEquals(listOf("a", "b"), brani(s, uid))
    },

    // ----- Cronologia, impostazioni, abbinamenti
    "lo stesso ascolto su due dispositivi conta una volta, gli altri tutti" to {
        val s = unione(
            listOf(ascolto("yt:1", 1_000, 1_000, TEL), ascolto("yt:2", 5_000, 5_000, TEL)),
            listOf(ascolto("yt:1", 1_000, 1_000, PC), ascolto("yt:3", 9_000, 9_000, PC)),
        )
        assertEquals(3, vista(s).ascolti.size)
    },
    "un ascolto cancellato sparisce anche dall'altro" to {
        val s = unione(listOf(ascolto("yt:1", 1_000, 1_000, TEL)), listOf(Segno(ASCOLTO, chiaveAscolto("yt:1", 1_000), v(2_000, PC), true)))
        assertTrue(vista(s).ascolti.isEmpty())
    },
    "impostazioni: vale l'ultima modifica del gruppo, gli altri gruppi restano" to {
        val s = unione(
            listOf(impostazioni("aspetto", "scuro", 100, TEL), impostazioni("audio", "uniforme", 100, TEL)),
            listOf(impostazioni("aspetto", "chiaro", 200, PC)),
        )
        assertEquals(mapOf("aspetto" to "chiaro", "audio" to "uniforme"), vista(s).impostazioni)
    },
    "abbinamento con Spotify: vale il più recente, anche se è una cancellazione" to {
        val s = unione(
            listOf(abbinamento("sp:1", "CERTO", 100, TEL), abbinamento("sp:2", "INCERTO", 100, TEL)),
            listOf(abbinamento("sp:1", "", 200, PC, via = true), abbinamento("sp:2", "CERTO", 300, PC)),
        )
        assertEquals(mapOf("sp:2" to "CERTO"), vista(s).abbinamenti)
    },

    // ----- Prima unione
    "prima unione: preferiti di tutti e due, quelli tolti dopo l'aggiornamento si tolgono e l'anteprima li elenca" to {
        val pc = stato(listOf(cuore("yt:1", 10, PC), cuore("yt:2", 10, PC), cuore("yt:3", 10, PC)))
        val telefono = stato(listOf(cuore("yt:1", 10, TEL), cuore("yt:2", 500, TEL, via = true), cuore("yt:4", 600, TEL)))
        val u = primaUnione(pc, telefono, Orologio(PC, 10), adesso = 1_000)
        val finale = applica(applica(pc, telefono.values).stato, u.modifiche).stato
        assertEquals(setOf("yt:1", "yt:3", "yt:4"), vista(finale).preferitiBrani)
        assertEquals(listOf(ChiaveElemento(PREFERITO_BRANO, "yt:2")), u.anteprima.toltiDalLocale)
        assertTrue(u.anteprima.toltiDalRemoto.isEmpty())
        assertEquals(Conteggi(0, 3, 0, 0), u.anteprima.locale)
        assertEquals(Conteggi(0, 2, 0, 0), u.anteprima.remoto)
        assertEquals(Conteggi(0, 3, 0, 0), u.anteprima.dopo)
    },
    "prima unione: la copia ripristinata sul PC non raddoppia cronologia e playlist" to {
        val copia = { chi: String ->
            playlistConBrani("p:1000:4", "Casa", listOf("a", "b"), 1_000, chi) +
                listOf(ascolto("yt:1", 1_000, 1_000, chi), ascolto("yt:2", 2_000, 2_000, chi), ascolto("yt:3", 3_000, 3_000, chi))
        }
        val pc = stato(copia(PC) + ascolto("yt:4", 4_000, 4_000, PC))
        val telefono = stato(copia(TEL) + ascolto("yt:5", 5_000, 5_000, TEL))
        val u = primaUnione(pc, telefono, Orologio(PC, 4_000), adesso = 6_000)
        assertEquals(Conteggi(1, 0, 0, 5), u.anteprima.dopo)
        assertTrue(u.anteprima.unitePerNome.isEmpty())
        assertTrue(u.modifiche.isEmpty())
    },
    "prima unione: stesso nome e codice diverso diventano una, prima l'ordine della più recente" to {
        val pc = stato(playlistConBrani("uP", "Estate", listOf("a", "b"), 50, PC) + playlist("uP", "Estate", 300, PC))
        val telefono = stato(playlistConBrani("uT", "estate", listOf("b", "c", "d"), 100, TEL))
        val u = primaUnione(pc, telefono, Orologio(PC, 300), adesso = 1_000)
        val finale = applica(applica(pc, telefono.values).stato, u.modifiche).stato
        val vf = vista(finale)
        assertEquals(setOf("uP"), vf.playlist.keys)
        assertEquals(listOf("a", "b", "c", "d"), vf.playlist.getValue("uP").brani)
        assertEquals(listOf("Estate"), u.anteprima.unitePerNome)
        assertEquals(1, u.anteprima.dopo.playlist)
        assertTrue(u.anteprima.toltiDalRemoto.isEmpty())
        // Un terzo dispositivo che riceve tutto, in un altro ordine, vede lo stesso.
        val terzo = statoDi((u.modifiche + telefono.values + pc.values).reversed())
        assertEquals(impronta(finale), impronta(terzo))
    },
    "prima unione: maiuscole e spazi del nome non contano" to {
        val pc = stato(playlistConBrani("uP", "  Corsa   Mattina", listOf("a"), 10, PC))
        val telefono = stato(playlistConBrani("uT", "corsa mattina", listOf("b"), 20, TEL))
        val u = primaUnione(pc, telefono, Orologio(PC, 20), adesso = 100)
        assertEquals(1, u.anteprima.dopo.playlist)
        assertEquals(listOf("corsa mattina"), u.anteprima.unitePerNome)
    },
    "prima unione: playlist seguite o importate con lo stesso nome restano separate" to {
        val seguita = PREFISSO_ESTERNO + "sc:pl:1"
        val importata = PREFISSO_ESTERNO + "spotify:2"
        val pc = stato(listOf(playlist(seguita, "Estate", 10, PC, blocco = true)) + playlistConBrani("uP", "Notte", listOf("a"), 10, PC))
        val telefono = stato(playlistConBrani("uT", "Estate", listOf("b"), 20, TEL) + playlistConBrani(importata, "Notte", listOf("c"), 20, TEL))
        val u = primaUnione(pc, telefono, Orologio(PC, 20), adesso = 100)
        assertEquals(4, u.anteprima.dopo.playlist)
        assertTrue(u.modifiche.isEmpty())
    },
    "prima unione: due playlist con lo stesso nome sullo stesso dispositivo restano due" to {
        val pc = stato(playlistConBrani("uA", "Mix", listOf("a"), 10, PC) + playlistConBrani("uB", "Mix", listOf("b"), 20, PC))
        val telefono = stato(playlistConBrani("uC", "Altro", listOf("c"), 20, TEL))
        val u = primaUnione(pc, telefono, Orologio(PC, 20), adesso = 100)
        assertEquals(3, u.anteprima.dopo.playlist)
        assertTrue(u.modifiche.isEmpty())
    },
    "prima unione: playlist con lo stesso nome e gli stessi codici su tutti e due restano due" to {
        val copia = { chi: String ->
            playlistConBrani("p:1000:3", "Nuova playlist", listOf("a"), 10, chi) + playlistConBrani("p:2000:5", "Nuova playlist", listOf("b"), 20, chi)
        }
        val u = primaUnione(stato(copia(PC)), stato(copia(TEL)), Orologio(PC, 40), adesso = 100)
        assertEquals(2, u.anteprima.dopo.playlist)
        assertTrue(u.anteprima.unitePerNome.isEmpty())
        assertTrue(u.modifiche.isEmpty())
    },
    "prima unione: due playlist omonime su un dispositivo e una sola sull'altro restano due" to {
        val pc = stato(playlistConBrani("uX", "Mix", listOf("a"), 10, PC) + playlistConBrani("uY", "Mix", listOf("b"), 20, PC))
        val telefono = stato(playlistConBrani("uX", "Mix", listOf("a"), 10, TEL))
        val u = primaUnione(pc, telefono, Orologio(PC, 30), adesso = 100)
        assertEquals(2, u.anteprima.dopo.playlist)
        assertTrue(u.modifiche.isEmpty())
    },
    "prima unione: una playlist rinominata sul telefono e una nuova con il vecchio nome restano due" to {
        val pc = stato(playlistConBrani("uA", "Estate", listOf("a"), 10, PC))
        val telefono = stato(
            playlistConBrani("uA", "Estate", listOf("a"), 10, TEL) + playlist("uA", "Mare", 5_000, TEL) +
                playlistConBrani("uB", "Estate", listOf("b"), 6_000, TEL),
        )
        val u = primaUnione(pc, telefono, Orologio(PC, 20), adesso = 7_000)
        assertEquals(2, u.anteprima.dopo.playlist)
        assertTrue(u.anteprima.unitePerNome.isEmpty())
        assertTrue(u.modifiche.isEmpty())
        val finale = vista(applica(pc, telefono.values).stato).playlist
        assertEquals(setOf("Mare", "Estate"), finale.values.map { it.nome }.toSet())
    },
    "prima unione: impostazioni mai cambiate prendono quelle del telefono, quelle cambiate l'ultima" to {
        val pc = stato(listOf(impostazioni("aspetto", "pc", 0, PC), impostazioni("audio", "pc nuovo", 500, PC)))
        val telefono = stato(listOf(impostazioni("aspetto", "telefono", 0, TEL), impostazioni("audio", "telefono", 0, TEL)))
        val u = primaUnione(pc, telefono, Orologio(PC, 500), adesso = 1_000)
        val finale = applica(applica(pc, telefono.values).stato, u.modifiche).stato
        assertEquals(mapOf("aspetto" to "telefono", "audio" to "pc nuovo"), vista(finale).impostazioni)
    },
    "prima unione: le modifiche hanno una versione più alta di tutto quello che c'era" to {
        val pc = stato(playlistConBrani("uP", "Estate", listOf("a"), 10, PC))
        val telefono = stato(playlistConBrani("uT", "Estate", listOf("b"), 9_000, TEL))
        val u = primaUnione(pc, telefono, Orologio(PC, 20), adesso = 100)
        val piuAlta = (pc.values + telefono.values).maxOf { it.versione }
        assertTrue(u.modifiche.isNotEmpty() && u.modifiche.all { it.versione > piuAlta })
        assertEquals(u.modifiche.maxOf { it.versione.ora }, u.orologio.ultima)
    },

    // ----- Freno
    "freno: 21 preferiti tolti fermano, 20 no" to {
        assertTrue(Freno().scatta(cuoriTolti(400, 21)))
        assertFalse(Freno().scatta(cuoriTolti(400, 20)))
    },
    "freno: più del 10 % dei preferiti ferma, ma solo da 3 elementi in su" to {
        assertTrue(Freno().scatta(cuoriTolti(40, 5)))
        assertFalse(Freno().scatta(cuoriTolti(40, 4)))
        assertTrue(Freno().scatta(cuoriTolti(10, 3)))
        assertTrue(Freno().scatta(cuoriTolti(20, 3)))
        assertFalse("1 su 5 è il 20 % ma è uno solo", Freno().scatta(cuoriTolti(5, 1)))
        assertFalse("2 su 10 sono il 20 % ma sono due", Freno().scatta(cuoriTolti(10, 2)))
        assertFalse(Freno().scatta(cuoriTolti(10, 1)))
        assertFalse("3 su 31 sono il 9,7 %", Freno().scatta(cuoriTolti(31, 3)))
        assertFalse("3 su 30 sono esattamente il 10 %", Freno().scatta(cuoriTolti(30, 3)))
        assertTrue("3 su 29 sono oltre il 10 %", Freno().scatta(cuoriTolti(29, 3)))
    },
    "freno: il minimo vale anche per le playlist" to {
        val locale = stato((0 until 5).flatMap { playlistConBrani("u$it", "P$it", listOf("a"), 10, TEL) })
        val via = { n: Int -> (0 until n).map { playlist("u$it", "P$it", 100, PC, via = true) } }
        assertFalse(Freno().scatta(cancellazioni(locale, via(2))))
        assertTrue(Freno().scatta(cancellazioni(locale, via(3))))
        assertTrue("senza minimo (0) scatterebbe", Freno(minimo = 0).scatta(cancellazioni(locale, via(1))))
    },
    "freno: 3 playlist su 19 fermano, 1 no" to {
        val locale = stato((0 until 19).flatMap { playlistConBrani("u$it", "P$it", listOf("a"), 10, TEL) })
        val via = { n: Int -> (0 until n).map { playlist("u$it", "P$it", 100, PC, via = true) } }
        assertTrue(Freno().scatta(cancellazioni(locale, via(3))))
        assertFalse(Freno().scatta(cancellazioni(locale, via(1))))
    },
    "freno: più di 20 brani tolti da una playlist fermano" to {
        val brani = (0 until 30).map { "yt:$it" }
        val locale = stato(playlistConBrani("u", "Lunga", brani, 10, TEL))
        val tolti = brani.take(21).map { voce("u", it, 500, PC, via = true) } + ordine("u", brani.drop(21), 600, PC)
        val c = cancellazioni(locale, tolti)
        assertEquals(21, c.chiavi.getValue(VOCE_PLAYLIST).size)
        assertTrue(Freno().scatta(c))
    },
    "freno: i brani di una playlist cancellata contano come la sola playlist" to {
        val brani = (0 until 30).map { "yt:$it" }
        val locale = stato((0 until 40).flatMap { playlistConBrani("u$it", "P$it", brani, 10, TEL) })
        val via = listOf(playlist("u0", "P0", 500, PC, via = true)) + brani.map { voce("u0", it, 501, PC, via = true) }
        val c = cancellazioni(locale, via)
        assertEquals(listOf("u0"), c.chiavi.getValue(PLAYLIST))
        assertFalse(VOCE_PLAYLIST in c.chiavi)
        assertFalse(Freno().scatta(c))
    },
    "No, tienili: i preferiti tornano su tutti e due" to {
        val cuori = (0 until 30).map { cuore("yt:$it", 10, TEL) }
        val telefono = stato(cuori)
        val pc = stato(cuori.map { it.copy(versione = v(10, PC)) } + (0 until 25).map { cuore("yt:$it", 100, PC, via = true) })
        val ricevuti = pc.values.toList()
        val c = cancellazioni(telefono, ricevuti)
        assertTrue(Freno().scatta(c))
        val r = rifiutaCancellazioni(telefono, ricevuti, c, Orologio(TEL, 10), adesso = 50)
        val sulTelefono = applica(applica(telefono, ricevuti).stato, r.segni).stato
        val sulPc = applica(pc, r.segni).stato
        assertEquals(30, vista(sulTelefono).preferitiBrani.size)
        assertEquals(impronta(sulTelefono), impronta(sulPc))
        assertTrue(r.segni.all { it.versione.ora > 100 } && r.orologio.ultima > 100)
    },
    "No, tienili: una playlist cancellata torna con nome e brani" to {
        val base = playlistConBrani("u", "Estate", listOf("a", "b", "c"), 10, TEL)
        val ricevuti = listOf(playlist("u", "Estate", 100, PC, via = true)) +
            listOf("a", "b", "c").map { voce("u", it, 101, PC, via = true) } + ordine("u", emptyList(), 102, PC, via = true)
        val telefono = stato(base)
        val c = cancellazioni(telefono, ricevuti)
        val r = rifiutaCancellazioni(telefono, ricevuti, c, Orologio(TEL, 20), adesso = 30)
        val finale = applica(applica(telefono, ricevuti).stato, r.segni).stato
        assertEquals(listOf("a", "b", "c"), brani(finale, "u"))
        assertEquals("Estate", vista(finale).playlist.getValue("u").nome)
    },

    // ----- Orologi
    "orologi: fino a 2 minuti nessun avviso, oltre sì (anche indietro)" to {
        assertEquals(EsitoOrologi.Ok, controllaOrologi(1_000_000, 1_000_000 + AVVISO_OROLOGI_MS))
        assertEquals(EsitoOrologi.Avviso(AVVISO_OROLOGI_MS + 1), controllaOrologi(1_000_000, 1_000_000 + AVVISO_OROLOGI_MS + 1))
        assertEquals(EsitoOrologi.Avviso(-3 * 3_600_000L), controllaOrologi(20_000_000, 20_000_000 - 3 * 3_600_000L))
    },
    "orologi: oltre un giorno di differenza ci si ferma" to {
        val adesso = 100 * LIMITE_OROLOGI_MS
        assertTrue(controllaOrologi(adesso, adesso + LIMITE_OROLOGI_MS) is EsitoOrologi.Avviso)
        assertEquals(EsitoOrologi.Stop(LIMITE_OROLOGI_MS + 1, null), controllaOrologi(adesso, adesso + LIMITE_OROLOGI_MS + 1))
        assertTrue(controllaOrologi(adesso, adesso - LIMITE_OROLOGI_MS - 1) is EsitoOrologi.Stop)
    },
    "orologi: una modifica ricevuta oltre un giorno nel futuro ferma" to {
        val adesso = 100 * LIMITE_OROLOGI_MS
        val alLimite = cuore("yt:1", adesso + LIMITE_OROLOGI_MS, TEL)
        val oltre = cuore("yt:2", adesso + LIMITE_OROLOGI_MS + 1, TEL)
        assertEquals(EsitoOrologi.Ok, controllaOrologi(adesso, adesso, listOf(alLimite)))
        assertEquals(EsitoOrologi.Stop(0, oltre.versione.ora), controllaOrologi(adesso, adesso, listOf(alLimite, oltre)))
    },

    // ----- Impronta
    "impronta: uguale per la stessa libreria con segni, versioni e cancellazioni diverse" to {
        val a = stato(playlistConBrani("u", "Mix", listOf("a", "b"), 10, TEL) + cuore("yt:1", 10, TEL) + cuore("yt:9", 20, TEL, via = true))
        val b = stato(
            (playlistConBrani("u", "Mix", listOf("a", "b"), 500, PC) + cuore("yt:1", 70, PC) + album("al:3", 80, PC, via = true)).reversed(),
        )
        assertEquals(impronta(a), impronta(b))
        assertEquals(64, impronta(a).length)
    },
    "impronta: cambia con un brano, un ordine, un nome o un'impostazione diversi" to {
        val base = playlistConBrani("u", "Mix", listOf("a", "b"), 10, TEL) + impostazioni("aspetto", "scuro", 10, TEL)
        val prima = impronta(stato(base))
        assertNotEquals(prima, impronta(stato(base + voce("u", "c", 100, TEL))))
        assertNotEquals(prima, impronta(stato(base + ordine("u", listOf("b", "a"), 100, TEL))))
        assertNotEquals(prima, impronta(stato(base + playlist("u", "Mix 2", 100, TEL))))
        assertNotEquals(prima, impronta(stato(base + impostazioni("aspetto", "chiaro", 100, TEL))))
        assertNotEquals(prima, impronta(stato(base + cuore("a", 100, TEL))))
    },
    "impronta e regole: tre dispositivi in catena arrivano allo stesso, in qualunque ordine" to {
        val telefono = playlistConBrani("u", "Estate", listOf("a"), 10, TEL) + cuore("yt:1", 15, TEL)
        val pc = listOf(voce("u", "b", 30, PC), ordine("u", listOf("a", "b"), 31, PC), cuore("yt:1", 40, PC, via = true))
        val secondo = listOf(voce("u", "c", 35, TEL2), ordine("u", listOf("a", "c"), 36, TEL2), cuore("yt:2", 50, TEL2))
        // telefono -> PC -> secondo telefono, e poi indietro.
        val pcDopo = applica(applica(stato(pc), telefono).stato, secondo).stato
        val secondoDopo = applica(stato(secondo), pcDopo.values).stato
        val telefonoDopo = applica(stato(telefono), secondoDopo.values).stato
        assertEquals(pcDopo, secondoDopo)
        assertEquals(pcDopo, telefonoDopo)
        assertEquals(listOf("a", "c", "b"), brani(pcDopo, "u"))
        assertEquals(setOf("yt:2"), vista(pcDopo).preferitiBrani)
    },
)
