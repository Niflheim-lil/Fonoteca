package it.fonoteca.player

import it.fonoteca.dati.Ascolto
import it.fonoteca.dati.chiave
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Radio
import kotlin.random.Random

// Le regole del lettore del telefono (Riproduzione, ServizioFonoteca e quello che fa Media3), scritte una volta sola
// perché il lettore del PC si comporti allo stesso modo. Sono calcoli: prendono coda, indice, posizione e stato e
// restituiscono una decisione, che applica chi comanda il suono. Niente thread, niente lavori che partono da soli. Il
// telefono usa solo la cronologia (RegolaAscolto, tramite AscoltoSuonato dell'app): cambiarla cambia le due piattaforme.
// Il resto non lo usa: le prove in jvmTest fissano il suo comportamento di oggi, stranezze comprese.

// ---------------------------------------------------------------- Cronologia degli ascolti

/** Perché il brano in ascolto ha lasciato il posto (i motivi di passaggio di Media3 che il telefono guarda). */
enum class PassaggioBrano {
    /** Finito da solo, anche sovrapposto al successivo: l'unico ascolto "completato". */
    DA_SOLO,

    /**
     * Successivo, precedente, tocco su un altro brano della coda, salto al brano già pronto, e il passaggio al
     * successivo dopo un errore ripetuto (S 205: seekToNextMediaItem, cioè SEEK). Chi usa il Motore del PC deve chiudere
     * come A_MANO un cambio arrivato dopo un errore, non come DA_SOLO.
     */
    A_MANO,

    /** Un giro di "ripeti uno": per il telefono non è completato. */
    RIPETI_UNO,

    /**
     * La voce in ascolto cambia perché cambia la coda (PLAYLIST_CHANGED di Media3, S 172): Suona da una lista, ripristino
     * all'avvio, brano in ascolto tolto dalla coda, prima voce aggiunta a una coda vuota.
     */
    CODA_NUOVA,

    /** Il lettore si chiude (servizio fermato, app chiusa). */
    USCITA,
}

/**
 * L'ascolto del brano [chiave] aperto al cambio di brano. [massimoMs] è il punto più avanti raggiunto, non il tempo
 * ascoltato: un salto in avanti conta come ascoltato.
 */
data class AscoltoAperto(val chiave: String, val durataSecondi: Int?, val inizio: Long, val massimoMs: Long = 0)

/** La cronologia come la scrive il telefono (ServizioFonoteca, apriAscolto e chiudiAscolto). */
object RegolaAscolto {
    /** Sotto questi secondi l'ascolto non si registra. */
    const val SOGLIA_SECONDI = 5

    /** Lasciato prima di questi secondi (e prima di metà brano): saltato. */
    const val SALTATO_SOTTO_SECONDI = 30

    /** Ogni quanto il telefono annota la posizione (la W6a campiona la cronologia con questo): il massimo può restare indietro fino a 2 s. */
    const val CAMPIONE_MS = 2000L

    /** Al cambio di brano si apre un ascolto nuovo; [adesso] è l'ora del sistema in millisecondi. */
    fun apri(brano: Brano?, adesso: Long): AscoltoAperto? = brano?.let { AscoltoAperto(it.chiave(), it.durataSecondi, adesso) }

    /** Un campione della posizione: conta solo se in ascolto c'è ancora lo stesso brano. */
    fun campiona(a: AscoltoAperto?, chiaveInAscolto: String?, posizioneMs: Long): AscoltoAperto? =
        if (a != null && a.chiave == chiaveInAscolto) a.copy(massimoMs = maxOf(a.massimoMs, posizioneMs)) else a

    fun completato(passaggio: PassaggioBrano): Boolean = passaggio == PassaggioBrano.DA_SOLO

    /**
     * La riga da scrivere nella cronologia quando l'ascolto [a] si chiude, o null se non conta (meno di 5 s raggiunti).
     * Saltato = non completato, prima di 30 s e prima di metà brano (durata ignota: basta prima di 30 s).
     */
    fun chiudi(a: AscoltoAperto?, passaggio: PassaggioBrano): Ascolto? {
        if (a == null) return null
        val secondi = (a.massimoMs / 1000).toInt()
        if (secondi < SOGLIA_SECONDI) return null
        val durata = a.durataSecondi ?: 0
        val saltato = !completato(passaggio) && secondi < SALTATO_SOTTO_SECONDI && (durata == 0 || secondi < durata / 2)
        return Ascolto(chiaveBrano = a.chiave, inizio = a.inizio, secondi = secondi, saltato = saltato)
    }
}

// ---------------------------------------------------------------- Successivo, precedente e ripeti (Media3)

/**
 * Il brano dopo e quello prima in ordine di lista, come li calcola Media3 per il telefono: con "ripeti tutto" si
 * gira dall'ultimo al primo e viceversa; per i tasti "ripeti uno" vale come "ripeti no" (si cambia brano), ma a fine
 * brano ripete. Un indice uguale a quello in ascolto vuol dire: lo stesso brano da capo (Media3, coda di un brano solo
 * con "ripeti tutto"). null: non c'è.
 */
object OrdineCoda {
    /** Il tasto Successivo (e haSuccessivo). */
    fun successivo(indice: Int, n: Int, ripeti: Ripeti): Int? = when {
        indice !in 0 until n -> null
        indice + 1 < n -> indice + 1
        ripeti == Ripeti.TUTTO -> 0
        else -> null
    }

    /** Il brano prima (hasPreviousMediaItem di Media3). */
    fun precedente(indice: Int, n: Int, ripeti: Ripeti): Int? = when {
        indice !in 0 until n -> null
        indice > 0 -> indice - 1
        ripeti == Ripeti.TUTTO -> n - 1
        else -> null
    }

    /** Il brano finito da solo: "ripeti uno" lo ripete; null = coda finita (il brano resta quello, fermo). */
    fun allaFine(indice: Int, n: Int, ripeti: Ripeti): Int? =
        if (ripeti == Ripeti.UNO && indice in 0 until n) indice else successivo(indice, n, ripeti)

    /** Il tasto Ripeti: no, tutto, uno, di nuovo no. */
    fun ripetiDopo(r: Ripeti): Ripeti = when (r) {
        Ripeti.NO -> Ripeti.TUTTO
        Ripeti.TUTTO -> Ripeti.UNO
        Ripeti.UNO -> Ripeti.NO
    }
}

/** Il tasto Precedente di Media3: oltre 3 s, o senza un brano prima, il brano in ascolto ricomincia da capo. */
object RegolaPrecedente {
    /** maxSeekToPreviousPosition di Media3. */
    const val SOGLIA_MS = 3000L

    /** Il tasto è attivo (StatoPlayer.haPrecedente del telefono): c'è un brano prima, o si è oltre i 3 s. */
    fun haPrecedente(posizioneMs: Long, precedente: Int?): Boolean = precedente != null || posizioneMs > SOGLIA_MS

    /** Dove si va, sempre dalla posizione 0: [precedente] entro i 3 s, altrimenti [indice] stesso (da capo). */
    fun dove(indice: Int, posizioneMs: Long, precedente: Int?): Int =
        if (precedente != null && posizioneMs <= SOGLIA_MS) precedente else indice
}

// ---------------------------------------------------------------- Suona, Suona dopo, In coda

/** Da dove viene una voce della coda (sul telefono: l'extra "origine" della voce, assente per le scelte). */
enum class OrigineVoce {
    /** Scelta dall'utente: Suona da una lista, oppure "Suona dopo". */
    SCELTA,

    /** Messa "In coda" a mano. */
    A_MANO,

    /** Aggiunta dalla radio. */
    RADIO,
}

/** Cosa fa Suona (Riproduzione.suona). */
sealed interface SceltaSuona {
    /** Lista vuota: niente. */
    data object Niente : SceltaSuona

    /** Il brano toccato è già in ascolto: la coda resta quella di prima (non si sostituisce), si fa solo play. */
    data object GiaInAscolto : SceltaSuona

    /** La lista diventa la coda e suona da [indice] (dall'inizio del brano). */
    data class CodaNuova(val indice: Int) : SceltaSuona
}

/** Le regole della coda del telefono (Riproduzione). */
object RegoleCoda {
    /**
     * Toccare di nuovo il brano in ascolto non lo fa ripartire da capo (riscontro di Claudio del 26/11). [attivo]: il
     * lettore ha la coda pronta, cioè sul telefono non è IDLE (dopo un errore) né ENDED (coda finita). La coda
     * ripristinata all'avvio sul telefono è pronta (prepare), anche se non suona.
     */
    fun giaInAscolto(chiaveInAscolto: String?, nuovo: Brano, attivo: Boolean): Boolean =
        attivo && chiaveInAscolto != null && chiaveInAscolto == nuovo.chiave()

    fun suona(brani: List<Brano>, indice: Int, chiaveInAscolto: String?, attivo: Boolean): SceltaSuona {
        if (brani.isEmpty()) return SceltaSuona.Niente
        val i = indice.coerceIn(0, brani.size - 1)
        return if (giaInAscolto(chiaveInAscolto, brani[i], attivo)) SceltaSuona.GiaInAscolto else SceltaSuona.CodaNuova(i)
    }

    /** Dove va "Suona dopo": subito dopo il brano in ascolto, come voce [OrigineVoce.SCELTA]. Non fa partire niente. */
    fun posizioneSuonaDopo(indice: Int, n: Int): Int = (indice + 1).coerceIn(0, n)

    /**
     * Dove va "In coda" ([OrigineVoce.A_MANO]): dopo il brano in ascolto e dopo le voci già messe in coda a mano,
     * prima della radio. Salta solo le voci [OrigineVoce.A_MANO]: dopo un "Suona dopo" (voce [OrigineVoce.SCELTA])
     * un "In coda" finisce prima di quel brano. È il comportamento del telefono: non si corregge senza Claudio.
     */
    fun posizioneInCoda(indice: Int, origini: List<OrigineVoce>): Int =
        Radio.posizioneInCoda(indice, origini.map { it == OrigineVoce.A_MANO })
}

// ---------------------------------------------------------------- Radio a fine coda

/** Cosa fare quando arrivano i brani della radio a fine coda (ServizioFonoteca.radioSeServe, all'arrivo). */
enum class ArrivoRadio {
    /** Nessun brano (rete, YouTube, radio spenta): il seme si toglie dai già usati e si riprova al prossimo cambio. */
    RIPROVA_DOPO,

    /** Intanto la coda si è allungata: non si aggiunge niente. */
    LASCIA,

    /** Intanto la coda si è allungata e la musica era finita: si riparte dal brano dopo, con l'entrata lunga. */
    RIPARTI_DAL_SUCCESSIVO,

    /** Si aggiungono in fondo, come voci [OrigineVoce.RADIO]. */
    AGGIUNGI,

    /** Si aggiungono in fondo e si riparte dal primo di loro, con l'entrata lunga (la coda era finita). */
    AGGIUNGI_E_RIPARTI,
}

/** La radio a fine coda del telefono: serve? da quale seme? cosa fare all'arrivo? La ricerca dei brani la fa [CostruttoreRadio]. */
object RadioAFineCoda {
    /** Senza ripetizione e con almeno un brano, sul penultimo e sull'ultimo della coda. */
    fun serve(indice: Int, n: Int, ripeti: Ripeti): Boolean = ripeti == Ripeti.NO && n > 0 && indice >= n - 2

    /**
     * Il seme: l'ultimo brano di YouTube Music della coda partendo dal fondo; se non ce n'è, l'ultimo in assoluto (va
     * bene solo per "Dai preferiti": da un seme SoundCloud [CostruttoreRadio] non trova niente).
     */
    fun seme(brani: List<Brano>): Brano? = brani.lastOrNull { it.chiave().startsWith("yt:") } ?: brani.lastOrNull()

    /**
     * Il seme da passare a [CostruttoreRadio], o null se la radio non va chiesta. [semiUsati]: gli id dei semi già
     * usati con questa coda (si svuota a ogni coda nuova nel senso di [PassaggioBrano.CODA_NUOVA], S 172; chi chiede ci aggiunge il seme). Lo stesso seme non si chiede
     * due volte, salvo a coda finita ([ripartiAllaFine], altrimenti la musica si ferma). Dopo un errore ripetuto senza
     * brano dopo ([AzioneErrore.RESTA]) il telefono non arriva a ENDED: non è una coda finita e la radio non va chiesta
     * con [ripartiAllaFine]. Il modo della radio non
     * conta qui: anche "Spenta" passa da [CostruttoreRadio], che risponde vuoto senza rete.
     */
    fun semeDaChiedere(brani: List<Brano>, indice: Int, ripeti: Ripeti, semiUsati: Set<String>, ripartiAllaFine: Boolean): Brano? {
        if (!serve(indice, brani.size, ripeti)) return null
        val s = seme(brani) ?: return null
        return if (s.id in semiUsati && !ripartiAllaFine) null else s
    }

    /**
     * All'arrivo di [arrivati] brani, con la coda di adesso ([n] voci, [indice] in ascolto, [finita] se la musica è
     * ferma a fine coda). [ripartiAllaFine]: la richiesta era partita a coda finita.
     */
    fun arrivo(arrivati: Int, n: Int, indice: Int, finita: Boolean, ripartiAllaFine: Boolean): ArrivoRadio {
        if (arrivati == 0) return ArrivoRadio.RIPROVA_DOPO
        val dopo = n - 1 - indice
        if (dopo >= 2 || (dopo >= 1 && finita)) return if (finita) ArrivoRadio.RIPARTI_DAL_SUCCESSIVO else ArrivoRadio.LASCIA
        return if (ripartiAllaFine || finita) ArrivoRadio.AGGIUNGI_E_RIPARTI else ArrivoRadio.AGGIUNGI
    }

    /** Dopo un cambio di modo nella Coda (Riproduzione.cambiaModoRadio): i brani arrivati che non sono già in coda. */
    fun senzaDoppioni(nuovi: List<Brano>, presenti: List<Brano>): List<Brano> {
        val gia = presenti.map { it.chiave() }.toSet()
        return nuovi.filter { it.chiave() !in gia }
    }
}

// ---------------------------------------------------------------- Casuale (regola del PC)

/**
 * Il casuale del PC. Non è quello del telefono (l'ordine interno di Media3, che non si può rifare uguale): è una regola
 * nuova e semplice, dichiarata come differenza voluta. Col casuale il brano dopo è uno a caso fra quelli della coda non
 * ancora suonati in questo giro; finito il giro, con "ripeti tutto" ne comincia un altro, altrimenti la coda è finita.
 * Il precedente è il brano suonato prima in questo giro. Ripetibile: lo stesso [Random] con lo stesso seme dà lo
 * stesso ordine. Il giro è fatto di chiavi, così regge inserimenti, spostamenti e voci tolte.
 */
object OrdineCasuale {
    /** Il brano da suonare; [giroNuovo]: il giro di prima è finito, chi comanda riparte con un giro di sola questa chiave. */
    data class Passo(val indice: Int, val giroNuovo: Boolean = false)

    /**
     * Il tasto Successivo col casuale. [giro]: le chiavi suonate in questo giro, in ordine, l'ultima è quella in
     * ascolto. "Ripeti uno" vale come "ripeti no", come per i tasti di Media3.
     */
    fun successivo(chiavi: List<String>, indice: Int, giro: List<String>, ripeti: Ripeti, caso: Random): Passo? {
        if (indice !in chiavi.indices) return null
        val suonati = giro.toSet()
        val restano = chiavi.indices.filter { it != indice && chiavi[it] !in suonati }
        if (restano.isNotEmpty()) return Passo(restano[caso.nextInt(restano.size)])
        if (ripeti != Ripeti.TUTTO) return null
        val altri = chiavi.indices.filter { it != indice }.ifEmpty { listOf(indice) }
        return Passo(altri[caso.nextInt(altri.size)], giroNuovo = true)
    }

    /** Il tasto Successivo è attivo col casuale: come [successivo] != null, ma senza consumare il [Random]. */
    fun haSuccessivo(chiavi: List<String>, indice: Int, giro: List<String>, ripeti: Ripeti): Boolean {
        if (indice !in chiavi.indices) return false
        if (ripeti == Ripeti.TUTTO) return true
        val suonati = giro.toSet()
        return chiavi.indices.any { it != indice && chiavi[it] !in suonati }
    }

    /** Il brano finito da solo col casuale: "ripeti uno" lo ripete. */
    fun allaFine(chiavi: List<String>, indice: Int, giro: List<String>, ripeti: Ripeti, caso: Random): Passo? =
        if (ripeti == Ripeti.UNO && indice in chiavi.indices) Passo(indice) else successivo(chiavi, indice, giro, ripeti, caso)

    /** Il brano suonato prima di quello in ascolto in questo giro, se è ancora in coda (la sua prima voce). */
    fun precedente(chiavi: List<String>, indice: Int, giro: List<String>): Int? {
        if (indice !in chiavi.indices) return null
        val prima = giro.dropLast(1)
        for (k in prima.indices.reversed()) {
            val i = chiavi.indexOf(prima[k])
            if (i >= 0 && i != indice) return i
        }
        return null
    }
}

// ---------------------------------------------------------------- Errori

/** Cosa fare quando il brano in ascolto non si apre o si interrompe (ServizioFonoteca.onPlayerError). */
enum class AzioneErrore {
    /** Primo errore su questo brano: indirizzo nuovo (dimentica) e si riprova dallo stesso punto. */
    RIPROVA,

    /** Errore ripetuto: si passa al brano dopo. */
    SALTA,

    /** Terzo brano di fila che non si apre (o YouTube che rifiuta): pausa, senza scorrere la coda. */
    FERMATI,

    /** Errore ripetuto senza un brano dopo: il lettore resta fermo sull'errore (IDLE, mai ENDED: niente radio a fine coda). */
    RESTA,
}

/**
 * Il conto degli errori: [riprovati] le chiavi già riprovate una volta (si svuota a ogni coda nuova nel senso di
 * [PassaggioBrano.CODA_NUOVA], S 172, non quando qualcosa suona), [saltatiDiFila] i brani lasciati per errore senza che niente suonasse nel mezzo.
 */
data class ContoErrori(val riprovati: Set<String> = emptySet(), val saltatiDiFila: Int = 0)

/**
 * Gli errori del telefono: con 2000 preferiti rotti scorrere la coda sarebbero 2000 richieste, e YouTube blocca la
 * rete di casa. Sul PC il Motore (modulo pc) decide già da sé passaggio e fermata dei brani che non si aprono: questa
 * è la tabella del telefono. Differenza da chiudere nella W6a: sul Motore, con [AzioneErrore.RESTA], un allaFine
 * arrivato subito dopo l'errore non deve far partire la radio.
 */
object RegolaErrori {
    const val BRANI_DI_FILA = 3

    data class Esito(val azione: AzioneErrore, val conto: ContoErrori)

    /**
     * Errore sul brano [chiave]. [rifiuto]: YouTube ha chiesto una pausa (il Vigile del PC); il telefono non lo
     * distingue, il Motore del PC si ferma subito senza altre richieste.
     */
    fun errore(conto: ContoErrori, chiave: String, haSuccessivo: Boolean, rifiuto: Boolean = false): Esito {
        if (rifiuto) return Esito(AzioneErrore.FERMATI, conto.copy(saltatiDiFila = 0))
        if (chiave !in conto.riprovati) return Esito(AzioneErrore.RIPROVA, conto.copy(riprovati = conto.riprovati + chiave))
        val saltati = conto.saltatiDiFila + 1
        return when {
            saltati >= BRANI_DI_FILA -> Esito(AzioneErrore.FERMATI, conto.copy(saltatiDiFila = 0))
            haSuccessivo -> Esito(AzioneErrore.SALTA, conto.copy(saltatiDiFila = saltati))
            else -> Esito(AzioneErrore.RESTA, conto.copy(saltatiDiFila = saltati))
        }
    }

    /** Qualcosa suona: i brani rotti non sono più di fila. */
    fun suona(conto: ContoErrori): ContoErrori = conto.copy(saltatiDiFila = 0)

    /** Coda nuova: ogni brano si può riprovare di nuovo. */
    fun codaNuova(conto: ContoErrori): ContoErrori = conto.copy(riprovati = emptySet())
}
