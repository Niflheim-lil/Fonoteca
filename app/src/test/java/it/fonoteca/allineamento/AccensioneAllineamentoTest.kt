package it.fonoteca.allineamento

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

/** Le regole pure di acceso e spento del telefono (piano 3.4) e le scelte che non dipendono da Android. */
class AccensioneAllineamentoTest {
    private fun tutte(): List<CondizioniAllineamento> {
        val vf = listOf(false, true)
        return vf.flatMap { a -> vf.flatMap { s -> vf.flatMap { r -> vf.flatMap { v -> vf.flatMap { m -> vf.map { l ->
            CondizioniAllineamento(a, s, r, v, m, l)
        } } } } } }
    }

    @Test fun senzaAbbinamentiNeSportelloMaiAcceso() {
        // Chi aggiorna e non abbina niente: niente pubblicazione, niente porta, qualunque cosa succeda.
        tutte().filter { !it.abbinamenti && !it.sportello }.forEach { assertFalse(it.toString(), AccensioneAllineamento.acceso(it)) }
    }

    @Test fun senzaReteLocaleMaiAcceso() {
        tutte().filter { !it.reteLocale }.forEach { assertFalse(it.toString(), AccensioneAllineamento.acceso(it)) }
    }

    @Test fun inSecondoPianoFermoSiSpegne() {
        // Né sullo schermo, né musica, né lavoro: su Android 14 l'app verrebbe congelata e non risponderebbe.
        tutte().filter { !it.visibile && !it.musica && !it.lavoro }.forEach { assertFalse(it.toString(), AccensioneAllineamento.acceso(it)) }
    }

    @Test fun accesoConAbbinamentoReteEUnaDelleTre() {
        val base = CondizioniAllineamento(abbinamenti = true, reteLocale = true)
        assertTrue(AccensioneAllineamento.acceso(base.copy(visibile = true)))
        assertTrue(AccensioneAllineamento.acceso(base.copy(musica = true)))
        assertTrue(AccensioneAllineamento.acceso(base.copy(lavoro = true)))
        // Lo sportello aperto basta anche senza abbinamenti (il primo abbinamento).
        assertTrue(AccensioneAllineamento.acceso(CondizioniAllineamento(sportello = true, reteLocale = true, visibile = true)))
    }

    @Test fun ilWiFiPersoSpegne() {
        val acceso = CondizioniAllineamento(abbinamenti = true, reteLocale = true, visibile = true, musica = true)
        assertTrue(AccensioneAllineamento.acceso(acceso))
        assertFalse(AccensioneAllineamento.acceso(acceso.copy(reteLocale = false)))
    }

    @Test fun portaFissaSoloInProva() {
        assertEquals(listOf(47123), AccensioneAllineamento.porte(prova = true, ultima = 50_000))
        assertEquals(listOf(50_000, 0), AccensioneAllineamento.porte(prova = false, ultima = 50_000))
        assertEquals(listOf(0), AccensioneAllineamento.porte(prova = false, ultima = null))
        // Mai la porta di prova né porte di sistema in produzione, anche se scritte nel file.
        assertEquals(listOf(0), AccensioneAllineamento.porte(prova = false, ultima = 47123))
        assertEquals(listOf(0), AccensioneAllineamento.porte(prova = false, ultima = 80))
        assertEquals(listOf(0), AccensioneAllineamento.porte(prova = false, ultima = 70_000))
    }

    @Test fun codiceFissoSoloInProvaConInterruttore() {
        assertEquals("246810", AccensioneAllineamento.codiceDiProva(varianteDiProva = true, interruttore = true))
        assertNull(AccensioneAllineamento.codiceDiProva(varianteDiProva = true, interruttore = false))
        assertNull(AccensioneAllineamento.codiceDiProva(varianteDiProva = false, interruttore = true))
        assertNull(AccensioneAllineamento.codiceDiProva(varianteDiProva = false, interruttore = false))
    }

    @Test fun limitePerIndirizzoIpv4EPerPrefissoIpv6() {
        fun chiave(testo: String) = AccensioneAllineamento.chiaveIndirizzo(InetAddress.getByName(testo).address)
        assertEquals("192.168.1.20", chiave("192.168.1.20"))
        assertEquals("192.168.1.20", AccensioneAllineamento.chiaveIndirizzo(byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, -1, -1, -64, -88, 1, 20)))
        // Due indirizzi dello stesso /64 sono la stessa persona; un altro /64 no.
        assertEquals(chiave("2001:db8:1:2::1"), chiave("2001:db8:1:2:ffff:eeee:dddd:cccc"))
        assertNotEquals(chiave("2001:db8:1:2::1"), chiave("2001:db8:1:3::1"))
        assertEquals("20010db800010002/64", chiave("2001:db8:1:2::1"))
    }

    @Test fun limiteDellaZ5ConLeChiaviDelTelefono() {
        // 5 al minuto per lo stesso /64, poi niente: un attaccante IPv6 non scappa cambiando indirizzo.
        val limite = LimiteTentativi()
        val indirizzi = (1..6).map { InetAddress.getByName("2001:db8:1:2::$it").address }
        val esiti = indirizzi.map { limite.permesso(AccensioneAllineamento.chiaveIndirizzo(it), 1_000L) }
        assertEquals(listOf(true, true, true, true, true, false), esiti)
        assertTrue(limite.permesso(AccensioneAllineamento.chiaveIndirizzo(InetAddress.getByName("2001:db8:9:9::1").address), 1_000L))
        assertTrue(limite.permesso(AccensioneAllineamento.chiaveIndirizzo(indirizzi[0]), 61_000L))
    }

    @Test fun interfacceDelWiFiEDellHotspot() {
        listOf("wlan0", "wlan1", "ap0", "swlan0", "softap0").forEach { assertTrue(it, AccensioneAllineamento.interfacciaLocale(it)) }
        listOf("rmnet_data0", "ccmni0", "p2p0", "lo", "eth0", "tun0", "wlan").forEach { assertFalse(it, AccensioneAllineamento.interfacciaLocale(it)) }
    }

    /** 0.10.1: il tethering USB (il PC fisso col cavo) è rete locale come l'hotspot. */
    @Test fun tetheringUsbERetelocale() {
        listOf("rndis0", "usb0", "ncm0").forEach { assertTrue(it, AccensioneAllineamento.interfacciaLocale(it)) }
    }

    /** 0.10.1: l'indirizzo di "Abbina un PC": prima la condivisione (hotspot, USB), poi il Wi-Fi; mai dati mobili o IPv4 pubblici. */
    @Test fun indirizzoDaMostrare() {
        fun ip(t: String) = InetAddress.getByName(t).address
        val wifi = "wlan0" to listOf(ip("192.168.1.23"))
        assertEquals("192.168.1.23", AccensioneAllineamento.indirizzoDaMostrare(listOf(wifi)))
        assertEquals("192.168.42.129", AccensioneAllineamento.indirizzoDaMostrare(listOf(wifi, "rndis0" to listOf(ip("192.168.42.129")))))
        assertEquals("10.214.5.1", AccensioneAllineamento.indirizzoDaMostrare(listOf(wifi, "ap0" to listOf(ip("10.214.5.1")))))
        assertNull(AccensioneAllineamento.indirizzoDaMostrare(listOf("rmnet_data0" to listOf(ip("10.1.2.3")))))
        assertNull(AccensioneAllineamento.indirizzoDaMostrare(listOf("wlan0" to listOf(ip("8.8.8.8")))))
        assertNull(AccensioneAllineamento.indirizzoDaMostrare(emptyList()))
    }

    @Test fun lavoroPeriodicoAlMassimoUnMinutoSenzaPc() {
        assertFalse(AccensioneAllineamento.lavoroFinito(59_999, pcGirati = 0, collegati = 0, acceso = true))
        assertTrue(AccensioneAllineamento.lavoroFinito(60_000, pcGirati = 0, collegati = 0, acceso = true))
        // Il PC è collegato: si aspetta che il giro finisca, ma non oltre 5 minuti.
        assertFalse(AccensioneAllineamento.lavoroFinito(120_000, pcGirati = 0, collegati = 1, acceso = true))
        assertTrue(AccensioneAllineamento.lavoroFinito(300_000, pcGirati = 0, collegati = 1, acceso = true))
        assertTrue(AccensioneAllineamento.lavoroFinito(1_000, pcGirati = 1, collegati = 1, acceso = true, abbinati = 1, dalPrimoGiroMs = 0))
        // Niente rete locale: niente da aspettare.
        assertTrue(AccensioneAllineamento.lavoroFinito(0, pcGirati = 0, collegati = 0, acceso = false))
    }

    @Test fun conPiuPcSiAspettanoTuttiQuelliCheSiFannoVivi() {
        // Due abbinati, uno solo ha fatto il giro: si lascia all'altro il tempo di trovare il telefono.
        assertFalse(AccensioneAllineamento.lavoroFinito(5_000, pcGirati = 1, collegati = 1, acceso = true, abbinati = 2, dalPrimoGiroMs = 3_000))
        assertTrue(AccensioneAllineamento.lavoroFinito(25_000, pcGirati = 1, collegati = 1, acceso = true, abbinati = 2, dalPrimoGiroMs = 20_000))
        // L'altro si è collegato e non ha ancora finito: si aspetta lui.
        assertFalse(AccensioneAllineamento.lavoroFinito(40_000, pcGirati = 1, collegati = 2, acceso = true, abbinati = 2, dalPrimoGiroMs = 35_000))
        // Hanno finito tutti e due: subito.
        assertTrue(AccensioneAllineamento.lavoroFinito(41_000, pcGirati = 2, collegati = 2, acceso = true, abbinati = 2, dalPrimoGiroMs = 36_000))
        // Tre abbinati, tutti e tre fatti.
        assertTrue(AccensioneAllineamento.lavoroFinito(10_000, pcGirati = 3, collegati = 0, acceso = true, abbinati = 3, dalPrimoGiroMs = 1_000))
        // Mai oltre 5 minuti.
        assertTrue(AccensioneAllineamento.lavoroFinito(300_000, pcGirati = 1, collegati = 2, acceso = true, abbinati = 3, dalPrimoGiroMs = 1_000))
    }

    @Test fun nomeDelTelefono() {
        assertEquals("Redmi 12", AccensioneAllineamento.nomeTelefono(" Redmi 12 "))
        assertEquals("Telefono", AccensioneAllineamento.nomeTelefono(null))
        assertEquals("Telefono", AccensioneAllineamento.nomeTelefono("\u0007 "))
        assertEquals(64, AccensioneAllineamento.nomeTelefono("x".repeat(100)).length)
    }

    @Test fun identitaConservataSoloSeCoincideConIlDatabase() {
        val copia = IdentitaDispositivo(IdentitaDispositivo.nuovoId(), "Redmi 12")
        assertSame(copia, IdentitaTelefono.decidi(copia, copia.id))
        // Copia mancante (telefono nuovo ripristinato dal backup, o primo avvio): identità nuova.
        assertNull(IdentitaTelefono.decidi(null, "0123456789abcdef"))
        // Il database dice un altro codice: arriva da un altro telefono.
        assertNull(IdentitaTelefono.decidi(copia, "0123456789abcdef"))
        // Una copia rovinata non vale.
        assertNull(IdentitaTelefono.decidi(IdentitaDispositivo("non va!", "x"), "non va!"))
    }
}
