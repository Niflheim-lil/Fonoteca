package it.fonoteca.pc.multimedia

import it.fonoteca.pc.lettore.LettorePc
import it.fonoteca.pc.scatti.BRANI_ALBUM
import it.fonoteca.pc.scatti.MotoreDiScena
import it.fonoteca.pc.scatti.suSwing
import it.fonoteca.pc.ui.AzioniVassoio
import it.fonoteca.pc.ui.TestiTastiPc
import it.fonoteca.pc.ui.VoceVassoio
import it.fonoteca.player.StatoPlayer
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** I controlli di Windows finti: annotano quello che dovrebbero mostrare e lasciano premere i pulsanti. */
private class ControlliFinti(val premuto: (TastoMedia) -> Unit) : ControlliMultimediali {
    override val attivi = true
    val mostrate = java.util.concurrent.CopyOnWriteArrayList<InfoMultimediali>()
    @Volatile var chiusi = false
    override fun mostra(info: InfoMultimediali) { mostrate += info }
    override fun close() { chiusi = true }
}

class TastiMultimedialiTest {
    @get:Rule val cartelle = TemporaryFolder()

    private val brano = Brano(Fonte.YOUTUBE_MUSIC, "x", "Onde corte", listOf("I Segnali Lontani", "Mara"), "Notturni", 200, "https://copertina/x.jpg")

    private fun aspetta(cosa: String, condizione: () -> Boolean) {
        val fine = System.currentTimeMillis() + 5_000
        while (!condizione()) {
            check(System.currentTimeMillis() < fine) { "Non è arrivato: $cosa" }
            Thread.sleep(20)
        }
    }

    /** Un lettore vero (LettorePc sul thread di Swing) sopra il motore delle foto, con l'album finto in pausa sul secondo brano. */
    private fun lettoreInPausa(motore: MotoreDiScena = MotoreDiScena()): LettorePc =
        suSwing { LettorePc(motore, Dispatchers.Main).apply { ripristina(BRANI_ALBUM, 1, 0) } }

    @Test fun iTastiDiWindowsEIloroNumeri() {
        assertEquals(TastoMedia.PLAY_PAUSA, TASTI_DI_WINDOWS[0xB3])
        assertEquals(TastoMedia.SUCCESSIVO, TASTI_DI_WINDOWS[0xB0])
        assertEquals(TastoMedia.PRECEDENTE, TASTI_DI_WINDOWS[0xB1])
        assertEquals(TastoMedia.STOP, TASTI_DI_WINDOWS[0xB2])
        TASTI_DI_WINDOWS.forEach { (vk, tasto) ->
            val n = numeroDelTasto(vk)
            assertTrue("numeri ammessi da RegisterHotKey: $n", n in 1..0xBFFF)
            assertEquals(tasto, tastoDelNumero(n))
        }
        assertEquals(TASTI_DI_WINDOWS.size, TASTI_DI_WINDOWS.keys.map(::numeroDelTasto).toSet().size)
        assertNull(tastoDelNumero(0))
        assertNull(tastoDelNumero(TASTI_DI_WINDOWS.size + 1))
    }

    @Test fun leParoleDelSocket() {
        assertEquals(TastoMedia.PLAY, TastoMedia.da("play"))
        assertEquals(TastoMedia.PAUSA, TastoMedia.da(" PAUSA "))
        assertEquals(TastoMedia.SUCCESSIVO, TastoMedia.da("successivo"))
        assertEquals(TastoMedia.PRECEDENTE, TastoMedia.da("precedente"))
        assertEquals(TastoMedia.STOP, TastoMedia.da("Stop"))
        assertEquals(TastoMedia.PLAY_PAUSA, TastoMedia.da("playpausa"))
        assertNull(TastoMedia.da("avanti"))
    }

    @Test fun ogniTastoSulLettore() {
        val motore = MotoreDiScena()
        val l = lettoreInPausa(motore)
        try {
            fun stato() = suSwing { l.stato.value }
            suSwing { l.premi(TastoMedia.PAUSA) }
            suSwing { l.premi(TastoMedia.STOP) }
            assertFalse("in pausa Pausa e Stop non fanno niente", stato().inRiproduzione)
            assertFalse("${motore.comandi}", motore.comandi.any { it.startsWith("apri") || it == "riprendi" || it == "pausa" })
            suSwing { l.premi(TastoMedia.PLAY) }
            assertTrue(stato().inRiproduzione)
            suSwing { l.premi(TastoMedia.PLAY) }
            assertTrue("Play mentre suona non mette in pausa", stato().inRiproduzione)
            suSwing { l.premi(TastoMedia.STOP) }
            assertFalse("Stop mette in pausa", stato().inRiproduzione)
            assertEquals("brano e punto restano", BRANI_ALBUM[1].id, stato().brano?.id)
            suSwing { l.premi(TastoMedia.PLAY_PAUSA) }
            assertTrue(stato().inRiproduzione)
            suSwing { l.premi(TastoMedia.PLAY_PAUSA) }
            assertFalse(stato().inRiproduzione)
            suSwing { l.premi(TastoMedia.SUCCESSIVO) }
            assertEquals(BRANI_ALBUM[2].id, stato().brano?.id)
            suSwing { l.premi(TastoMedia.PRECEDENTE) }
            assertEquals("all'inizio del brano Precedente torna a quello prima", BRANI_ALBUM[1].id, stato().brano?.id)
        } finally {
            suSwing { l.close() }
        }
    }

    @Test fun ilVassoioPassaDallaStessaStrada() {
        val l = lettoreInPausa()
        try {
            val vassoio = AzioniVassoio({ l }, apri = {}, esci = {})
            suSwing { vassoio.esegui(VoceVassoio.PLAY_PAUSA) }
            assertTrue(suSwing { l.stato.value.inRiproduzione })
            suSwing { vassoio.esegui(VoceVassoio.SUCCESSIVO) }
            assertEquals(BRANI_ALBUM[2].id, suSwing { l.stato.value.brano?.id })
        } finally {
            suSwing { l.close() }
        }
    }

    @Test fun ogniTastoRicevutoSiAnnotaEVaAlLettore() {
        val l = lettoreInPausa()
        val tasti = TastiMultimediali(lettore = { l })
        try {
            assertNull(tasti.ultimo)
            tasti.ricevi(TastoMedia.SUCCESSIVO, Provenienza.SOCKET)
            assertEquals("successivo (socket)", tasti.ultimo)
            aspetta("il successivo") { suSwing { l.stato.value.brano?.id } == BRANI_ALBUM[2].id }
            tasti.ricevi(TastoMedia.PLAY, Provenienza.TASTI_PRESI)
            assertEquals("play (tasti presi)", tasti.ultimo)
            aspetta("il play") { suSwing { l.stato.value.inRiproduzione } }
        } finally {
            tasti.close()
            suSwing { l.close() }
        }
    }

    @Test fun senzaControlliDiWindowsNessunErrore() {
        val l = lettoreInPausa()
        val tasti = TastiMultimediali(lettore = { l })
        try {
            suSwing { tasti.avvia() }
            assertFalse(tasti.smtcAttivo)
            ControlliVuoti.mostra(infoMultimediali(StatoPlayer(brano), null))
            ControlliVuoti.close()
            assertFalse(ControlliVuoti.attivi)
        } finally {
            tasti.close()
            suSwing { l.close() }
        }
        // Fuori da Windows né la DLL né user32: i controlli sono quelli vuoti, nessun tasto è preso.
        val os = System.getProperty("os.name")
        try {
            System.setProperty("os.name", "Linux")
            assertEquals(ControlliVuoti, ControlliSmtc.apri({}))
            var esito: EsitoTasti? = null
            TastiPresi.prendi({}, { esito = it }).close()
            assertEquals(EsitoTasti(emptyList(), TASTI_DI_WINDOWS.values.toList()), esito)
        } finally {
            System.setProperty("os.name", os)
        }
    }

    @Test fun iControlliSeguonoIlLettoreConLaCopertina() {
        val l = lettoreInPausa()
        var finti: ControlliFinti? = null
        val copertina = File(cartelle.root, "copertina.png")
        val chieste = java.util.concurrent.CopyOnWriteArrayList<String>()
        val tasti = TastiMultimediali(
            lettore = { l },
            apriControlli = { premuto -> ControlliFinti(premuto).also { finti = it } },
            copertina = { url -> chieste += url; copertina },
        )
        try {
            suSwing { tasti.avvia() }
            assertTrue(tasti.smtcAttivo)
            val c = finti!!
            val atteso = BRANI_ALBUM[1]
            aspetta("il brano in pausa con la copertina") {
                c.mostrate.any { it.titolo == atteso.titolo && it.riproduzione == Riproduzione.PAUSA && it.copertina == copertina }
            }
            suSwing { l.playPausa() }
            aspetta("il brano che suona") { c.mostrate.lastOrNull()?.riproduzione == Riproduzione.SUONA }
            // Un pulsante di Windows entra come gli altri tasti.
            c.premuto(TastoMedia.PAUSA)
            assertEquals("pausa (windows)", tasti.ultimo)
            aspetta("la pausa da Windows") { c.mostrate.lastOrNull()?.riproduzione == Riproduzione.PAUSA }
            assertEquals("una sola richiesta per copertina", 1, chieste.count { it == atteso.copertina })
        } finally {
            tasti.close()
            suSwing { l.close() }
        }
        assertTrue("all'uscita la sessione di Windows si chiude", finti!!.chiusi)
    }

    @Test fun laPresaDeiTastiSegueLaScelta() {
        var aperte = 0
        var chiuse = 0
        var esito: ((EsitoTasti) -> Unit)? = null
        val tasti = TastiMultimediali(
            apriPresa = { _, e -> aperte++; esito = e; AutoCloseable { chiuse++ } },
            suInterfaccia = { it() },
        )
        tasti.prendiTasti(true)
        tasti.prendiTasti(true)
        assertEquals("accesa una volta sola", 1, aperte)
        assertNull("l'esito non è ancora arrivato", tasti.esitoTasti)
        val parziale = EsitoTasti(listOf(TastoMedia.PLAY_PAUSA, TastoMedia.SUCCESSIVO, TastoMedia.PRECEDENTE), listOf(TastoMedia.STOP))
        esito!!(parziale)
        assertEquals(parziale, tasti.esitoTasti)
        tasti.prendiTasti(false)
        assertEquals(1, chiuse)
        assertNull("spenta, nessun esito", tasti.esitoTasti)
        esito!!(parziale)
        assertNull("un esito in ritardo dopo lo spegnimento non conta", tasti.esitoTasti)
        tasti.prendiTasti(true)
        tasti.close()
        assertEquals("all'uscita i tasti tornano alle altre app", 2, chiuse)
    }

    @Test fun unEsitoInRitardoDellaPresaVecchiaNonConta() {
        val esiti = mutableListOf<(EsitoTasti) -> Unit>()
        val tasti = TastiMultimediali(apriPresa = { _, e -> esiti += e; AutoCloseable {} }, suInterfaccia = { it() })
        tasti.prendiTasti(true)
        tasti.prendiTasti(false)
        tasti.prendiTasti(true)
        val vecchio = EsitoTasti(listOf(TastoMedia.PLAY_PAUSA), emptyList())
        val nuovo = EsitoTasti(emptyList(), listOf(TastoMedia.STOP))
        esiti[0](vecchio)
        assertNull("l'esito della prima presa non è quello della seconda", tasti.esitoTasti)
        esiti[1](nuovo)
        assertEquals(nuovo, tasti.esitoTasti)
        tasti.close()
    }

    @Test fun unTastoGiaPresoDaiIlCodiceDiErroreVero() {
        Assume.assumeTrue(System.getProperty("os.name").orEmpty().startsWith("Windows"))
        // F24 con un numero lontano da quelli di Brotify: nessun tasto multimediale viene tolto a nessuno.
        val f24 = 0x87
        val numero = 0x7F00
        try {
            assertNull(TastiPresi.registra(f24, numero))
            assertEquals("HOTKEY_ALREADY_REGISTERED", 1409, TastiPresi.registra(f24, numero))
        } finally {
            TastiPresi.lascia(numero)
        }
        assertNull("restituito, si può riprendere", TastiPresi.registra(f24, numero).also { TastiPresi.lascia(numero) })
    }

    /** SMTCAdapter.dll finta: annota ogni chiamata come "nome(argomenti)". */
    private class DllFinta {
        val chiamate = java.util.concurrent.CopyOnWriteArrayList<String>()
        val dll: AdattatoreSmtc = java.lang.reflect.Proxy.newProxyInstance(
            AdattatoreSmtc::class.java.classLoader, arrayOf(AdattatoreSmtc::class.java),
        ) { _, m, a ->
            chiamate += m.name + (a?.joinToString(prefix = "(", postfix = ")") ?: "()")
            if (m.returnType == java.lang.Byte.TYPE) 1.toByte() else null
        } as AdattatoreSmtc
    }

    @Test fun iControlliDiWindowsAggiornanoSoloQuelloCheCambia() {
        val finta = DllFinta()
        val esecutore = java.util.concurrent.Executors.newSingleThreadExecutor()
        val c = ControlliSmtc(esecutore, finta.dll, {})
        fun mostra(i: InfoMultimediali) { c.mostra(i); esecutore.submit {}.get() }
        fun nuove(da: Int) = finta.chiamate.drop(da)
        val pausa = infoMultimediali(StatoPlayer(brano, haSuccessivo = true, durataMs = 200_000), null)

        mostra(pausa)
        val prima = finta.chiamate.toList()
        assertEquals("reset prima del brano nuovo", "reset()", prima.first())
        assertTrue("setMusicTitle(Onde corte)" in prima)
        assertTrue("setMusicArtist(I Segnali Lontani, Mara)" in prima)
        assertTrue("setMusicAlbumTitle(Notturni)" in prima)
        assertTrue("pulsanti attivi, Successivo compreso", "setNextEnabled(true)" in prima && "setPlayEnabled(true)" in prima)
        assertTrue("in pausa", "setPlaybackState(1)" in prima)
        assertTrue("il brano non si scorre da Windows", "setTimelineProperties(0, 200000, 0, 0)" in prima)

        val dopoPrima = finta.chiamate.size
        mostra(pausa)
        assertEquals("niente di nuovo: niente chiamate", emptyList<String>(), nuove(dopoPrima))

        mostra(pausa.copy(riproduzione = Riproduzione.SUONA))
        val suona = nuove(dopoPrima)
        assertTrue("solo lo stato", "setPlaybackState(3)" in suona && suona.none { it.startsWith("reset") || it.startsWith("setMusic") })

        val dopoSuona = finta.chiamate.size
        mostra(pausa.copy(riproduzione = Riproduzione.SUONA, successivo = false))
        assertEquals(listOf("setNextEnabled(false)"), nuove(dopoSuona).filter { it.startsWith("setNext") })

        val dopoSenza = finta.chiamate.size
        mostra(pausa.copy(riproduzione = Riproduzione.SUONA, successivo = false, chiave = "yt:y", titolo = "Altro", album = ""))
        val altro = nuove(dopoSenza)
        assertEquals("reset()", altro.first())
        assertTrue("setMusicTitle(Altro)" in altro && altro.none { it.startsWith("setMusicAlbumTitle") })

        val dopoAltro = finta.chiamate.size
        mostra(infoMultimediali(StatoPlayer(), null))
        val niente = nuove(dopoAltro)
        assertTrue("sessione chiusa, pulsanti spenti", "setPlaybackState(0)" in niente && "setPlayEnabled(false)" in niente)
        assertTrue("nessun titolo per il niente", niente.none { it.startsWith("setMusicTitle") })

        c.close()
        assertTrue("alla chiusura la sessione si toglie", finta.chiamate.takeLast(4) ==
            listOf("setPlaybackState(0)", "reset()", "update()", "setEnabled(false)"))
        assertTrue(esecutore.isShutdown)
    }

    @Test fun leInformazioniPerWindows() {
        val niente = infoMultimediali(StatoPlayer(), null)
        assertEquals(Riproduzione.NIENTE, niente.riproduzione)
        assertNull(niente.chiave)
        val f = File("c.png")
        val suona = infoMultimediali(StatoPlayer(brano, inRiproduzione = true, posizioneMs = 1_500, haSuccessivo = true), f)
        assertEquals(InfoMultimediali("yt:x", "Onde corte", "I Segnali Lontani, Mara", "Notturni", f, Riproduzione.SUONA, 1_500, 200_000, true), suona)
        val pausa = infoMultimediali(StatoPlayer(brano.copy(album = null), durataMs = 199_500), null)
        assertEquals(Riproduzione.PAUSA, pausa.riproduzione)
        assertEquals("", pausa.album)
        assertEquals("la durata del lettore vince su quella del brano", 199_500, pausa.durataMs)
    }

    @Test fun laLineaDelTempoSiAggiornaPoco() {
        val a = infoMultimediali(StatoPlayer(brano, inRiproduzione = true, posizioneMs = 10_000), null)
        assertTrue("la prima volta", lineaDaAggiornare(null, a, 0))
        assertFalse("suona come previsto", lineaDaAggiornare(a, a.copy(posizioneMs = 11_000), 1_000))
        assertTrue("ogni 5 s", lineaDaAggiornare(a, a.copy(posizioneMs = 15_000), 5_000))
        assertTrue("un salto in avanti", lineaDaAggiornare(a, a.copy(posizioneMs = 60_000), 1_000))
        assertTrue("un salto indietro", lineaDaAggiornare(a, a.copy(posizioneMs = 0), 1_000))
        assertTrue("pausa", lineaDaAggiornare(a, a.copy(riproduzione = Riproduzione.PAUSA), 100))
        assertTrue("altro brano", lineaDaAggiornare(a, a.copy(chiave = "yt:y"), 100))
        val ferma = a.copy(riproduzione = Riproduzione.PAUSA)
        assertFalse("in pausa il tempo non passa", lineaDaAggiornare(ferma, ferma, 60_000))
        assertTrue("in pausa, spostato", lineaDaAggiornare(ferma, ferma.copy(posizioneMs = 30_000), 100))
    }

    @Test fun leCopertinePerWindowsSuFile() {
        val cartella = File(cartelle.root, "windows")
        var chieste = 0
        val copertine = CopertinePerWindows(cartella, png = { url -> chieste++; if ("rotta" in url) null else url.toByteArray() }, tenute = 2)
        runBlocking {
            val a = copertine.file("https://a")!!
            assertEquals(CopertinePerWindows.nomeFile("https://a"), a.name)
            assertEquals("https://a", a.readText())
            assertEquals(a, copertine.file("https://a"))
            assertEquals("la seconda volta dal file", 1, chieste)
            assertNull(copertine.file("https://rotta"))
            Thread.sleep(20); copertine.file("https://b")
            Thread.sleep(20); copertine.file("https://c")
        }
        assertEquals("restano le ultime 2", setOf("https://b", "https://c").map(CopertinePerWindows::nomeFile).toSet(),
            cartella.list()!!.toSet())
    }

    @Test fun leScritteDellaSezione() {
        assertEquals("Tasti presi: Play/Pausa, Successivo, Precedente, Stop." to false,
            TestiTastiPc.esito(EsitoTasti(TASTI_DI_WINDOWS.values.toList(), emptyList())))
        assertEquals("Non presi: Stop. Li usa già un'altra app: chiudila, poi spegni e riaccendi questa scelta." to true,
            TestiTastiPc.esito(EsitoTasti(listOf(TastoMedia.PLAY_PAUSA), listOf(TastoMedia.STOP))))
        assertTrue(TestiTastiPc.esito(EsitoTasti(emptyList(), TASTI_DI_WINDOWS.values.toList())).second)
        assertTrue("Brotify" in TestiTastiPc.stato(true))
        assertFalse("Fonoteca" in TestiTastiPc.stato(true) + TestiTastiPc.stato(false) + TestiTastiPc.PRENDI + TestiTastiPc.SPIEGAZIONE_PRENDI)
    }
}
