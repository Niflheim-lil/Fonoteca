package it.fonoteca.allineamento

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** I testi della sezione "Telefono e PC" (Z8): righe di stato, migliaia, riga breve della barra e del vassoio. */
class TestiAllineamentoTest {
    private val zona = ZoneId.of("Europe/Rome")
    private fun ms(g: Int, h: Int, m: Int) = LocalDateTime.of(2026, 12, g, h, m).atZone(zona).toInstant().toEpochMilli()
    private val adesso = ms(9, 21, 30)

    private fun d(
        raggiungibile: Boolean = true,
        ultimo: Long? = null,
        avanzamento: Avanzamento? = null,
        nome: String = "Redmi 12",
    ) = DispositivoInSezione("id-$nome", nome, raggiungibile, ultimo, avanzamento)

    @Test fun adessoOggiIeriEData() {
        assertEquals("adesso", TestiAllineamento.quando(adesso - 30_000, adesso, zona))
        assertEquals("oggi alle 21:14", TestiAllineamento.quando(ms(9, 21, 14), adesso, zona))
        assertEquals("ieri alle 22:03", TestiAllineamento.quando(ms(8, 22, 3), adesso, zona))
        assertEquals("il 7 dicembre", TestiAllineamento.quando(ms(7, 10, 0), adesso, zona))
        assertEquals("il 7 dicembre 2025", TestiAllineamento.quando(LocalDateTime.of(2025, 12, 7, 10, 0).atZone(zona).toInstant().toEpochMilli(), adesso, zona))
    }

    @Test fun righeDiStato() {
        assertEquals("«Redmi 12»: Allineato adesso", TestiAllineamento.rigaStato(d(ultimo = adesso - 5_000), adesso, zona))
        assertEquals("«Redmi 12»: Allineato oggi alle 21:14", TestiAllineamento.rigaStato(d(ultimo = ms(9, 21, 14)), adesso, zona))
        assertEquals(
            "«Redmi 12»: Non raggiungibile. Ultimo allineamento ieri alle 22:03",
            TestiAllineamento.rigaStato(d(raggiungibile = false, ultimo = ms(8, 22, 3)), adesso, zona),
        )
        assertEquals("«Redmi 12»: Non raggiungibile", TestiAllineamento.rigaStato(d(raggiungibile = false), adesso, zona))
    }

    @Test fun allineoConIlPuntoDelleMigliaia() {
        assertEquals("1.200", TestiAllineamento.migliaia(1200))
        assertEquals("999", TestiAllineamento.migliaia(999))
        assertEquals("«Redmi 12»: Allineo… 1.200 di 3.400", TestiAllineamento.rigaStato(d(avanzamento = Avanzamento(1200, 3400)), adesso, zona))
        assertEquals("Allineo… 12.000 di 34.000", TestiAllineamento.stato(d(avanzamento = Avanzamento(12_000, 34_000)), adesso, zona))
    }

    @Test fun rigaBreveSoloConAbbinamenti() {
        assertNull(TestiAllineamento.rigaBreve(emptyList()))
        assertEquals("Allineato con Redmi 12", TestiAllineamento.rigaBreve(listOf(d(ultimo = adesso))))
        assertEquals("Collegato con Redmi 12", TestiAllineamento.rigaBreve(listOf(d())))
        assertEquals("Redmi 12 non raggiungibile", TestiAllineamento.rigaBreve(listOf(d(raggiungibile = false, ultimo = adesso))))
        assertEquals("Allineo con Redmi 12…", TestiAllineamento.rigaBreve(listOf(d(avanzamento = Avanzamento(10, 3400)))))
        assertEquals(
            "Allineato con Redmi 12 e Pixel",
            TestiAllineamento.rigaBreve(listOf(d(ultimo = adesso), d(ultimo = adesso, nome = "Pixel"))),
        )
    }

    @Test fun laConfermaDiTogliELaNotificaDelFreno() {
        // Parte 4 del piano, senza "togli a mano anche sull'altro": dalla Z8b l'altro lo sa alla prossima volta.
        assertEquals(
            "Togli l'abbinamento con «Redmi 12»? Su tutti e due resta tutto quello che c'è adesso; da ora le modifiche non passano più.",
            TestiAllineamento.togliDomanda("Redmi 12"),
        )
        assertEquals("Brotify: una domanda sull'allineamento con «PC di casa»", TestiAllineamento.notificaFreno("PC di casa"))
    }

    @Test fun nienteTrattiniLunghi() {
        val testi = listOf(
            TestiAllineamento.SPIEGAZIONE, TestiAllineamento.RETE, TestiAllineamento.RETE_CONDIVISA, TestiAllineamento.TROPPI_TENTATIVI,
            TestiAllineamento.PRIMA_DI_UNIRE, TestiAllineamento.togliDomanda("Redmi 12"), TestiAllineamento.nonRiconosce("Redmi 12", true),
            TestiAllineamento.COPIE_SPIEGAZIONE, TestiAllineamento.TORNA_SICURO,
        )
        testi.forEach { t -> assertFalse(t, t.contains(LINEETTA) || t.contains(TRATTINO_MEDIO)) }
        assertEquals("Troppi tentativi: ricomincia dall'inizio.", TestiAllineamento.TROPPI_TENTATIVI)
        assertEquals("Prima di unire, Brotify salva una copia di tutti e due.", TestiAllineamento.PRIMA_DI_UNIRE)
    }

    private companion object {
        val LINEETTA = 0x2014.toChar()
        val TRATTINO_MEDIO = 0x2013.toChar()
    }
}
