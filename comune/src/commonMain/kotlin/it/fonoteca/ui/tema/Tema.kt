package it.fonoteca.ui.tema

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

@Immutable
data class ColoriTema(
    val fondo: Color,
    val fondo2: Color,
    val pannello: Color,
    val testo: Color,
    val testoTenue: Color,
    /** Il colore che identifica il tema: brano in ascolto, scheda attiva, selezioni. */
    val accento: Color,
    /** Secondo accento: cuore, "in onda", stati caldi. */
    val accento2: Color,
    val bordo: Color,
    /** Testo da usare sopra le superfici chiare (cromo, olografico, blocchi ciano). */
    val suChiaro: Color,
)

@Immutable
data class CaratteriTema(
    /** Titoli grandi e intestazioni di schermata. */
    val titolo: FontFamily,
    val pesoTitolo: FontWeight,
    /** Testi, elenchi, comandi. */
    val testo: FontFamily,
    /** Numeri FNT, tempi, contatori. */
    val numeri: FontFamily,
    /** Etichette e schede in maiuscolo. */
    val etichetta: FontFamily,
    /** Alcuni caratteri (VT323) sono più piccoli a parità di corpo: si compensa qui. */
    val scalaTitolo: Float = 1f,
    val maiuscoloTitoli: Boolean = false,
)

@Immutable
data class Tema(
    val id: IdTema,
    val colori: ColoriTema,
    val caratteri: CaratteriTema,
    val forme: FormeTema,
    /** Materiale "prezioso" del tema: cromo, fosforo, olografico. Usato su play, targhetta FNT, barre. */
    val materiale: List<Color>,
    /** Titolo di schermata con il numero di pagina del televideo (solo Segnale). */
    val paginaTelevideo: Boolean = false,
) {
    // Ogni stile ha un'interlinea fissa che dipende solo dal corpo chiesto, uguale nei tre temi (patch 0.9, P5b,
    // compito 61): prima l'altezza delle righe veniva dal carattere (Archivo 1,09 volte il corpo, Chakra Petch e Plex
    // 1,3, VT323 ingrandito 1,3) e, con la rotazione a ogni brano, titoli, testi e liste si spostavano a ogni cambio
    // di tema. Il carattere e la sua grandezza restano quelli del tema; le lettere stanno al centro della riga.
    fun stileTitolo(corpo: TextUnit = 30.sp) = TextStyle(
        fontFamily = caratteri.titolo, fontWeight = caratteri.pesoTitolo,
        fontSize = corpo * caratteri.scalaTitolo, color = colori.testo,
        letterSpacing = if (id == IdTema.SEGNALE) 2.sp else 0.sp,
        lineHeight = corpo * INTERLINEA_TITOLI, lineHeightStyle = RIGA_CENTRATA,
    )
    fun stileTesto(corpo: TextUnit = 15.sp, peso: FontWeight = FontWeight.Medium, colore: Color = colori.testo) =
        TextStyle(fontFamily = caratteri.testo, fontWeight = peso, fontSize = corpo, color = colore,
            lineHeight = corpo * INTERLINEA, lineHeightStyle = RIGA_CENTRATA)
    fun stileNumeri(corpo: TextUnit = 13.sp, colore: Color = colori.testoTenue) =
        TextStyle(fontFamily = caratteri.numeri, fontSize = corpo * (if (id == IdTema.SEGNALE) 1.35f else 1f), color = colore,
            lineHeight = corpo * INTERLINEA_NUMERI, lineHeightStyle = RIGA_CENTRATA)
    fun stileEtichetta(corpo: TextUnit = 11.sp, colore: Color = colori.testoTenue) = TextStyle(
        fontFamily = caratteri.etichetta, fontWeight = FontWeight.SemiBold,
        fontSize = corpo * (if (id == IdTema.SEGNALE) 1.45f else 1f), color = colore, letterSpacing = 1.2.sp,
        lineHeight = corpo * INTERLINEA_ETICHETTE, lineHeightStyle = RIGA_CENTRATA,
    )
    fun pennelloMateriale(): Brush = Brush.linearGradient(materiale)
}

// Le interlinee valgono almeno quanto la riga più alta dei tre temi: Android non stringe una riga sotto l'altezza
// del suo carattere (provato sulla misura: con 1,25 i titoli di Segnale e Frequenza restavano più alti di Cromo).

/** Testi: quella di Chakra Petch (Cromo) e Plex (Segnale), che già erano così; Archivo (Frequenza) è più basso. */
private const val INTERLINEA = 1.3f

/** Titoli: VT323 ingrandito 1,3 volte (Segnale) e Chakra Petch (Frequenza) arrivano a 1,3 volte il corpo. */
private const val INTERLINEA_TITOLI = 1.32f

/** Numeri: VT323 ingrandito 1,35 volte (Segnale). */
private const val INTERLINEA_NUMERI = 1.36f

/** Etichette: VT323 ingrandito 1,45 volte (Segnale). */
private const val INTERLINEA_ETICHETTE = 1.46f

/** Lettere al centro della riga e niente tagli sopra e sotto: ogni riga è alta esattamente quanto l'interlinea. */
private val RIGA_CENTRATA = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

object Temi {
    val cromo = Tema(
        id = IdTema.CROMO,
        colori = ColoriTema(
            fondo = Color(0xFF08071A), fondo2 = Color(0xFF120D2E), pannello = Color(0xFF15112F),
            testo = Color(0xFFEEF0F8), testoTenue = Color(0xFFA7A3C7),
            accento = Color(0xFF8BE8FF), accento2 = Color(0xFFFF9BD8),
            bordo = Color(0x2BFFFFFF), suChiaro = Color(0xFF120F24),
        ),
        caratteri = CaratteriTema(
            titolo = Caratteri.oxanium, pesoTitolo = FontWeight.ExtraBold,
            testo = Caratteri.chakraPetch, numeri = Caratteri.silkscreen, etichetta = Caratteri.chakraPetch,
        ),
        forme = Forme.cromo,
        // Iridescenza: ciano, lilla, rosa, oro, verde acqua.
        materiale = listOf(Color(0xFF8BE8FF), Color(0xFFB49CFF), Color(0xFFFF9BD8), Color(0xFFFFE6A3), Color(0xFF9FF5D8), Color(0xFF8BE8FF)),
    )

    val segnale = Tema(
        id = IdTema.SEGNALE,
        colori = ColoriTema(
            fondo = Color(0xFF02040A), fondo2 = Color(0xFF071433), pannello = Color(0xFF071433),
            testo = Color(0xFFE8FCFF), testoTenue = Color(0xFF8FB4C8),
            accento = Color(0xFF5CF2FF), accento2 = Color(0xFFFF6B2C),
            // Bordi tenui (richiesta di Claudio dopo la prova sul Redmi: niente linee troppo marcate).
            bordo = Color(0x2A5CF2FF), suChiaro = Color(0xFF02040A),
        ),
        caratteri = CaratteriTema(
            titolo = Caratteri.vt323, pesoTitolo = FontWeight.Normal,
            testo = Caratteri.plexCondensed, numeri = Caratteri.vt323, etichetta = Caratteri.vt323,
            scalaTitolo = 1.3f, maiuscoloTitoli = true,
        ),
        forme = Forme.segnale,
        // Fosforo: ciano e verde oscilloscopio.
        materiale = listOf(Color(0xFF5CF2FF), Color(0xFF3DFFB0), Color(0xFF5CF2FF)),
        paginaTelevideo = true,
    )

    val frequenza = Tema(
        id = IdTema.FREQUENZA,
        colori = ColoriTema(
            fondo = Color(0xFF07071A), fondo2 = Color(0xFF12103A), pannello = Color(0xFF17123F),
            testo = Color(0xFFF3F1FF), testoTenue = Color(0xFFABA7D1),
            accento = Color(0xFF5CF2FF), accento2 = Color(0xFFFF4FB3),
            bordo = Color(0x29BEB4FF), suChiaro = Color(0xFF150C33),
        ),
        caratteri = CaratteriTema(
            titolo = Caratteri.chakraPetch, pesoTitolo = FontWeight.Bold,
            testo = Caratteri.archivo, numeri = Caratteri.jetbrainsMono, etichetta = Caratteri.chakraPetch,
        ),
        forme = Forme.frequenza,
        // Olografico.
        materiale = listOf(Color(0xFF86F0FF), Color(0xFFBBA6FF), Color(0xFFFF97E0), Color(0xFFFFE4A0), Color(0xFF86F0FF)),
    )

    /**
     * Aurora (11/12/2026, il quarto tema): un'aurora boreale sulla notte polare. Fondo blu notte quasi nero, veli di
     * luce verde smeraldo, acquamarina e viola che scorrono lenti (Sfondi.kt), stelle fini. Accento verde aurora, secondo
     * accento orchidea; titoli in Fraunces, un carattere con le grazie morbide, l'unico tema non tecnico. Contrasti sul
     * fondo: testo 17:1, testo tenue 9:1, accento 14:1.
     */
    val aurora = Tema(
        id = IdTema.AURORA,
        colori = ColoriTema(
            fondo = Color(0xFF050A17), fondo2 = Color(0xFF0A1730), pannello = Color(0xFF0C1A2E),
            testo = Color(0xFFECF6F3), testoTenue = Color(0xFF9FB4C2),
            accento = Color(0xFF6CF5B4), accento2 = Color(0xFFE77CFF),
            bordo = Color(0x2E7FFFD0), suChiaro = Color(0xFF03140F),
        ),
        caratteri = CaratteriTema(
            titolo = Caratteri.fraunces, pesoTitolo = FontWeight.Bold,
            testo = Caratteri.archivo, numeri = Caratteri.jetbrainsMono, etichetta = Caratteri.archivo,
        ),
        forme = Forme.aurora,
        // Il velo dell'aurora: verde, acquamarina, indaco, viola, orchidea.
        materiale = listOf(Color(0xFF6CF5B4), Color(0xFF43D9D3), Color(0xFF6F8BFF), Color(0xFFB57BFF), Color(0xFFE77CFF)),
    )

    fun di(id: IdTema) = when (id) {
        IdTema.CROMO -> cromo
        IdTema.SEGNALE -> segnale
        IdTema.FREQUENZA -> frequenza
        IdTema.AURORA -> aurora
    }
}

val LocalTema = staticCompositionLocalOf { Temi.frequenza }

/** Livello della musica da 0 a 1, aggiornato dal motore audio (per ora 0: il player arriva nel compito 6). */
val LocalLivelloAudio = staticCompositionLocalOf<() -> Float> { { 0f } }

/** True se l'utente (o Android) chiede animazioni ridotte. */
val LocalAnimazioniRidotte = staticCompositionLocalOf { false }
