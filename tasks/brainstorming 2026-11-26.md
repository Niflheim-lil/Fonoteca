# Fonoteca: cosa migliorare (confronto Claude e ChatGPT, 26/11/2026)

## Come si è svolto

1. **Primo giro alla cieca.** ChatGPT (Codex, account Plus di Claudio) ha ricevuto il codice pubblico della 0.6.1 e
   sei schermate; Claude ha scritto la sua lista senza leggere quella di ChatGPT.
   Limite: sotto Windows la sandbox in sola lettura ha impedito a ChatGPT di aprire i file, quindi il suo primo giro
   si basa sulle schermate e sul contesto.
2. **Secondo giro.** Claude ha dato a ChatGPT i fatti verificati nel codice sui punti che aveva lasciato aperti, più
   la propria lista; ChatGPT l'ha criticata e ha proposto un piano comune. Claude ha poi deciso dove non è d'accordo.

Testi integrali nello scratchpad della sessione (`brainstorm\giro1_*`, `giro2_*`).

## Cosa è caduto perché c'è già

Ripristino della coda alla riapertura, brani "a mano" prima della radio, ricerca e ordinamenti nella Libreria, FNT che
resta lo stesso quando un download viene riprovato, file parziali, cookie cifrati ed esclusi dai backup.
La voce "Propaganda" con artista "Travis Scott" non è un errore della lista: è un video caricato da un utente che
arriva così dalla radio di YouTube.

## Il piano comune

### Subito (0.6.x)

| # | Cosa | Come | Prova di accettazione |
|---|---|---|---|
| 1 | **Un limite unico per tutte le richieste a YouTube** (M) | Tutte le chiamate (ricerca, Home, radio, import, download) passano da un solo punto con un ritmo massimo; la riproduzione chiesta da te ha la precedenza; pausa comune solo su 429 o pagina "Sorry", non su un 403 isolato. | Con ricerca, Home, radio, import e download insieme (risposte simulate) il totale resta nel limite; un "Sorry" ferma le nuove richieste per la durata della pausa; un 403 isolato non ferma gli altri. |
| 2 | **Ricerca con meno richieste** (S) | Oggi 7 richieste a ogni pausa mentre scrivi. Si parte dalla sola ricerca mista; le schede Artisti, Album, Brani, Playlist si caricano quando le apri; risultati recenti riusati; richieste vecchie annullate davvero. | Le 14 ricerche di prova danno ancora il risultato principale atteso; la prima ricerca fa 1 o 2 richieste; tornare su una scheda non richiede di nuovo; un risultato della parola vecchia non compare mai. |
| 3 | **Controllo dell'aggiornamento prima di installarlo** (M) | Prima di aprire l'installatore: dimensione, nome del pacchetto, versione più alta, stessa firma. | APK troncato, pacchetto diverso, versione vecchia e firma diversa danno quattro messaggi chiari senza aprire l'installatore; quello buono si installa come oggi. |
| 4 | **Prova dell'account YouTube Music vero** (S) | Accesso, riapertura dell'app, uscita, con il tuo account. | Accesso riuscito, account ancora collegato dopo il riavvio, nessun cookie rimasto dopo l'uscita. |
| 5 | **Home senza rete** (S) | Provarla in modalità aereo a memoria vuota; se resta su "Preparo la tua Home…", uno stato "Sei offline" con i brani scaricati e "Riprova". | In modalità aereo la Home esce dal caricamento e porta ai brani scaricati; tornata la rete, "Riprova" la carica. |

### Prossima (0.7)

| # | Cosa | Come | Prova di accettazione |
|---|---|---|---|
| 6 | **Impostazioni in un posto solo** (M), richiesta tua | Una pagina con Aspetto, Audio, Radio e coda, Scaricamenti, Account, Aggiornamenti, Informazioni. Da disegnare insieme. | Da un solo ingresso si arriva a tutto; le scelte fatte nella 0.6.x restano dopo l'aggiornamento. |
| 7 | **Radio riconoscibile e spegnibile** (S) | Nella Coda una riga "Dalla radio" separa i brani suggeriti; "Togli i suggerimenti"; terza scelta **Spenta** accanto a Stesso genere e Stesso artista. | Togliere i suggerimenti lascia i brani messi a mano e quello in ascolto; con la radio spenta non parte nessuna richiesta, neanche a fine coda o dopo un riavvio. |
| 8 | **Copia di sicurezza della libreria in un file** (M) | Esporta Preferiti, playlist, catalogo FNT e cronologia in un file da salvare su Drive o mandare su WhatsApp; ripristino su un telefono nuovo (libreria vuota). | Su un'installazione nuova tornano Preferiti, playlist nel loro ordine, numeri FNT e cronologia; un file rovinato non tocca niente. |
| 9 | **Scaricamenti visibili dalla pagina dell'album** (M) | Avanzamento "12 di 17" nella pagina, "Riprova i mancanti", opzione "Solo Wi-Fi". | Con "Solo Wi-Fi" un album chiesto in 4G aspetta; in Wi-Fi la pagina mostra l'avanzamento; un brano fallito riparte con lo stesso FNT. |

### Dopo

| # | Cosa | Come | Prova di accettazione |
|---|---|---|---|
| 10 | **Radio più pulita** (S) | Se nella radio c'è sia il video caricato da un utente sia la versione ufficiale dello stesso brano, si tiene l'ufficiale; nessuna richiesta in più. | Sulla radio salvata l'ufficiale precede il video amatoriale; un video senza equivalente ufficiale resta. |
| 11 | **Due prove automatiche su emulatore in GitHub** (M) | Ripristino della coda e ripristino della copia di sicurezza, senza account. | Girano a ogni rilascio e bloccano la pubblicazione se falliscono. |

Rimandati: scelta della qualità audio, suggerimento la prima volta per i gesti, pagina di diagnostica, account Brand
(solo se usi un account Brand). Per la batteria prima la misura di 30 minuti sul Redmi, poi eventuali interventi.

## Dove Claude e ChatGPT non erano d'accordo, e come si è chiuso

- **Pausa su ogni 403.** Claude la voleva per tutta l'app; ChatGPT ha fatto notare che un 403 può riguardare un solo
  brano. Accolto: pausa comune solo su 429 e pagina "Sorry".
- **Ricerca.** Claude proponeva mista + Brani subito; ChatGPT solo la mista. Si decide con la prova: se le 14 ricerche
  di prova reggono con la sola mista, resta una richiesta sola.
- **Video caricati da utenti nella radio.** Claude voleva scartarli tutti; ChatGPT ha osservato che spesso sono le
  uniche versioni disponibili. Accolto: si scartano solo se c'è l'ufficiale equivalente.
- **Radio accesa o spenta all'inizio.** ChatGPT raccomanda **spenta** sulle installazioni nuove. Claude non è
  d'accordo: oggi stesso hai segnalato come difetto la coda che si fermava. Proposta di Claude: **accesa (Stesso
  genere)** di predefinito, con **Spenta** come scelta. Decidi tu (vedi sotto).

## Le decisioni che spettano a te

1. **Radio all'inizio: accesa o spenta?** Claude: accesa su Stesso genere. ChatGPT: spenta per i nuovi.
2. **Copia di sicurezza: solo ripristino su un telefono nuovo, o anche unione di due librerie?** Tutti e due:
   prima solo ripristino. Unire due librerie richiede una regola su quale numero FNT vince quando due brani diversi
   hanno lo stesso numero.
3. **Usi un account Brand su YouTube** (un canale con un nome diverso dal tuo)? Se no, non serve gestirlo.
4. **Impostazioni:** una pagina sola con sezioni, o un ingresso per ogni argomento? Hai detto che le sistemiamo
   insieme: questo è il punto da cui partire.

## Le risposte di Claudio (26/11 pomeriggio)

1. **Radio:** accesa (Stesso genere) con la possibilità di spegnerla → fatto nella 0.6.2 (scelta *Spenta*).
2. **Copia di sicurezza:** chiesta una spiegazione più semplice. Si parte comunque dal solo ripristino su un telefono
   nuovo; l'unione di due librerie solo se servirà.
3. **Account Brand:** usa un nome utente, non un canale Brand → non serve gestirlo.
4. **Impostazioni:** una pagina sola divisa in sezioni.

Prima ondata (punti 1, 2, 3, 5) e radio spegnibile (punto 7) fatte nella 0.6.2: esiti in `tasks\todo.md`, compiti
38-43. Resta il punto 4 (account vero), che prova Claudio.
