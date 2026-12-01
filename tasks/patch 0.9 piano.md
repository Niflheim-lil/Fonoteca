# Patch 0.9 del telefono (piano del 01/12/2026)

Richiesta di Claudio (01/12): "prendi i punti che ti ho dato per migliorare l'app da telefono e poi pubblichiamo la
patch nuova" (compiti 59-62), più la ricerca su SoundCloud che "non funziona bene" e un ricontrollo dei brani di Spotify
non trovati, "che invece ci sono anche solo su SoundCloud". "Alla fine pubblichiamo su GitHub."

Risposte di Claudio alle domande (01/12):
- Coda (59): sia le linguette della radio (Stesso genere, Stesso artista, Scoperte, Dai preferiti) sia Mescola devono
  aggiornare subito e visibilmente i brani in arrivo.
- SoundCloud: risultati sbagliati (remix, mashup, omonimi in cima) e troppo pochi.
- Spotify: tasto "Ricontrolla i non trovati" per la libreria già importata, e le importazioni nuove cercano da sole
  anche su SoundCloud.

## Decisioni

- **Ramo**: si lavora su `app-pc` (cartella `app-android-pc`), che contiene la 0.8.2 più la fase 1 (codice comune,
  provato identico e firmato sopra la 0.8.0). Fare la patch su main e poi riportarla in app-pc vorrebbe dire rifare a
  mano le modifiche nei file spostati (Coda, temi, Impostazioni). Al rilascio app-pc si unisce in main.
- **Versione**: 0.9.0 (versionCode 900). La 0.8.1 e la 0.8.2 non sono mai uscite: la 0.9.0 le contiene.
- **Testi**: in questa patch si possono cambiare (non vale più la regola "nessun testo cambiato" della fase 1).
  Le scritte "DA SPOTIFY A FONOTECA" e "1 brani" si correggono qui.
- **Ritmo delle richieste**: YouTube blocca la rete di casa con troppe ricerche. Il ricontrollo usa il `Ritmo` di
  oggi (poco più di una ricerca al secondo) e SoundCloud un ritmo suo.

## Compiti, in ordine

### P1. Ricerca su SoundCloud migliore (M)
`sorgenti/SoundCloud.kt`, `sorgenti/Rilevanza.kt`, `comune/.../ui/schermate/Cerca.kt`.
Oggi si prende la prima pagina (10 brani) così com'è: "salmo" dà salmi religiosi e remix di "Salmo Wave".
- Prendere più risultati (due pagine, circa 40) e riordinarli: autore uguale all'artista cercato prima, titolo che
  contiene le parole cercate, giù remix, mashup, slowed, speed up, edit, cover, karaoke, live non richiesti, giù le
  durate oltre 15 minuti (mix e dirette); fuori le anteprime da 30 s come oggi.
- Se il testo è il nome di un artista che esiste su SoundCloud, i suoi brani vengono prima.
- Nella Generale più di 3 brani di SoundCloud (5), la sezione intera fino a 30.
- Prove: riordino su risultati fissati (senza rete) e una prova dal vivo con `-Pdalvivo`.

### P1b. SoundCloud solo per quello che YouTube Music non ha (S)
Claudio (01/12): "a noi interessa la ricerca su SoundCloud solo per i brani che si trovano solo lì o quasi".
Nella scheda Cerca la sezione di SoundCloud (Generale e linguetta) mostra solo i brani che NON corrispondono a un
brano di YouTube Music della stessa ricerca (titolo base e artista normalizzati, con `Rilevanza`); se restano zero,
la sezione non c'è. Nome della sezione: "Solo su SoundCloud". Prove senza rete sul filtro. Si fa dopo P2 (un solo
Gradle alla volta).

### P2. Ricontrollo dei brani di Spotify non trovati (L, in due passi)
P2a (sorgenti): `Abbinatore` con ricerche di riserva: titolo senza "feat."/"con"/parentesi, artista principale da solo,
titolo da solo; poi SoundCloud con lo stesso punteggio (durata entro pochi secondi, autore simile all'artista).
P2b (app): lavoro "ricontrolla" nello stesso `LavoroImportaSpotify` (stesso nome unico, così non partono due lavori
insieme): rilegge gli abbinamenti NESSUNO, cerca con P2a al ritmo giusto, salva i brani trovati (anche `sc:`) e gli
abbinamenti CERTO/INCERTO, poi rifà le playlist (`riapplica` dallo zip salvato; per le playlist da link si aggiungono
i brani trovati nella stessa posizione). Nella pagina Importa: "Ricontrolla i N non trovati" con avanzamento e esito
("trovati 37 su 120: 21 su YouTube Music, 16 su SoundCloud"). Le importazioni nuove usano la stessa ricerca di riserva.

### P3. La Coda si aggiorna subito (59, M)
`app/.../player/Riproduzione.kt`, `comune/.../ui/player/Coda.kt`.
- `cambiaModoRadio` rifà sempre i brani in arrivo dal brano in ascolto, anche se dopo non c'erano brani della radio;
  una ricostruzione in corso si annulla se si cambia di nuovo linguetta (niente brani di due modi mescolati).
- Durante la ricerca la Coda mostra "Cerco brani simili…" al posto dei brani in arrivo; se non trova niente lo dice.
- Mescola: la coda si vede rimescolata subito; cambiando poi modo, i brani della radio si rifanno come sopra.

### P4. Dissolvenza regolare all'attacco (60, M)
`app/.../player/ServizioFonoteca.kt` (dissolvenza). Prima si misura (`logcat -s Dissolvenza`, molti passaggi), poi si
corregge la causa: entrata calcolata con durata ancora sconosciuta (volume pieno di colpo), vuoto per l'indirizzo del
successivo non pronto o uscita troppo anticipata. Se serve, il volume passa nel processore audio.

### P4b. Sovrapposizione vera e precarica a scelta (decisioni di Claudio del 01/12)
Misure di P4 (commit 9370f1d): con la dissolvenza a 6 s il volume resta sotto -30 dB per circa 4,5 s attorno al
passaggio (uscita e poi entrata, "niente sovrapposizioni"): è il vuoto che Claudio sente. Al salto con Successivo
passano 0,7-1,7 s di caricamento.
- **Sovrapposizione vera** (scelta di Claudio): il brano che finisce si abbassa MENTRE il nuovo si alza (due lettori
  o una tecnica equivalente con Media3), per la durata scelta nelle Impostazioni; "Senza pause" resta il passaggio
  secco di oggi. Notifica, cuffie, Android Auto, coda, cronologia e radio a fine coda devono vedere un solo brano in
  ascolto. Il testo della nota nelle Impostazioni va aggiornato (oggi dice "Niente sovrapposizioni").
- **Precarica del brano dopo**, nuova scelta nelle Impostazioni (Claudio: "si può decidere se permetterlo con il
  wi-fi, con i dati o di non usarlo"): "Con il Wi-Fi" (predefinita), "Anche con i dati", "Mai". Quando permessa, il
  brano dopo si carica per intero in anticipo, così il salto è quasi immediato e la sovrapposizione parte in tempo.
- Nota: la curva della dissolvenza è nel modulo suono, comune con il PC (`MotoreTest` del modulo pc la fissa):
  se cambia, aggiornare anche quella prova.

### P5. Cambio dei temi morbido (61, L, in due passi)
P5a: passaggio in dissolvenza fra un tema e l'altro (colori e sfondi), senza scatti.
P5b: impaginazione che non salta: righe delle liste, titoli e testi con le stesse altezze in tutti e tre i temi
(caratteri scalati per occupare lo stesso spazio). Cambia l'aspetto: nuove foto di riferimento, da mostrare a Claudio.

### P6. Immagini delle playlist (62, L, in due passi)
P6a: nel menu della playlist propria "Cambia immagine" (dalla galleria, ritaglio quadrato centrato automatico, file
nella memoria dell'app) e "Torna all'automatica"; le immagini entrano nella copia di sicurezza.
P6b: all'importazione si prende l'immagine originale: Spotify (pagina embed; lo zip non le contiene, da verificare),
YouTube Music (miniature della playlist), SoundCloud (artwork_url).

### P7. Rilascio 0.9.0
Unire main in app-pc, versione 0.9.0, note di rilascio, prove complete, `controlla_api.py`, APK firmato provato sopra
la 0.8.0 su Android 14, 12 e 8.1, poi app-pc in main e pubblicazione su GitHub (via di Claudio dato il 01/12).

## Verifica di ogni compito
Come nella fase 1: prove JVM e unitarie, compilazioni (debug, release, misura), `controlla_api.py`, lint NewApi del
comune (`fase1-strumenti/lint-comune.init.gradle.kts`), prova sull'emulatore emulator-5554 con i dati veri salvati
prima e rimessi dopo (md5 file per file), foto nei tre temi dove l'aspetto non deve cambiare. Chi implementa prova
solo sulla variante misura.

## Rischi
| Rischio | Contromisura |
|---|---|
| Il ricontrollo fa troppe richieste e YouTube blocca la casa | Ritmo di oggi, SoundCloud con ritmo suo, si ferma al primo rifiuto e riprende dopo |
| Abbinamenti sbagliati da SoundCloud (remix, cover) | Stesso punteggio con durata e autore; i dubbi vanno fra gli "incerti" da controllare |
| P5b cambia l'aspetto di tutte le schermate | Foto prima/dopo da mostrare a Claudio prima del rilascio |
| La fase 1 arriva agli utenti con la patch | Provata identica in 12 fette e con la prova firmata; in più prova sopra la 0.8.0 su tre Android |

## Stato al 01/12 sera (lavoro fermato da Claudio per le planimetrie)
- FATTI e verificati sui dati veri dell'emulatore: P1, P1b, P1c, P2a, P2b, P3, P4 (commit da 6d67d20 a 9370f1d).
  Verifica: tutto passato; da correggere: brani SoundCloud bloccati in Italia (GIORNO DA CANI, "Could not get any
  stream": scartare policy BLOCK/non riproducibili), doppioni SoundCloud di utenti diversi, un fotogramma con "Dalla
  radio" doppio nella Coda al cambio di linguetta, "1 brani" -> "1 brano".
- A META' (non verificati):
  - ritocchi qui sopra: `git stash` su app-pc ("Ritocchi SoundCloud e Coda dalla verifica P1-P4, A META'");
  - P4b (sovrapposizione + precarica): ramo `patch-p4b`, cartella `Musica personale\patch-p4b`, commit 1aa5d18;
  - P6 (immagini playlist): ramo `patch-p6`, cartella `Musica personale\patch-p6`, commit 918536b.
- DA FARE: P5 (temi), poi unire patch-p4b e patch-p6 in app-pc, verifica finale, P7 rilascio.
- main e' andato avanti (c9e9599, altra sessione): anteprime pre-release `vX.Y.Z-anteprimaN`; unirlo in app-pc prima
  del rilascio e usare un'anteprima 0.9.0 per far provare a Claudio il ricontrollo di Spotify sul telefono.
