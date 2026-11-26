# Fonoteca, resoconto della notte tra il 25 e il 26 novembre 2026

## Da installare

`Musica personale\APK da provare\1 Ultima versione\fonoteca-0.5.1.apk`: si installa sopra la 0.1.4 e tiene i dati
(provato sull'emulatore). La 0.1.4 e la 0.5.0 (superata la notte stessa) sono in `3 Versioni precedenti\`. In `2 Prove speciali\` c'è la variante di prova
aggiornata (2000 brani finti).

## Cosa c'è di nuovo nella 0.5.1

- **Home**: ascoltati di recente, Consigliati per te, Le tue raccolte della settimana (In ripetizione, Scoperte
  della settimana, Riscoperte), Novità (prima gli artisti che ascolti), Fuori tema, scaffali di YouTube Music.
  Si salva sul telefono: si apre subito anche senza rete.
- **Libreria**: ricerca e ordine (Recenti, Titolo, Artista) in ogni sezione; riquadro per collegare YouTube Music.
- **Importa da Spotify** (Libreria, Playlist, Importa): dallo zip dei dati di Spotify (piaciuti nei Preferiti,
  playlist, album salvati, più ascoltati nella cronologia) e dai link incollati nella ricerca.
- **Account di YouTube Music**: accesso nella pagina di Google dentro l'app, le tue playlist e i Piaciuti in
  Libreria, il cuore che vale anche su YouTube Music.
- **Android Auto**: Per te, Preferiti, Playlist, Album, ricerca anche a voce.
- **Effetti dei temi** al cambio di brano: lampo a stella in Cromo, disturbo "CERCO FNT…" in Segnale, copertina che
  si sintonizza in Frequenza; gli sfondi ora seguono il volume vero della musica.
- Equalizzatore, volume uniforme, timer, testi a tempo, archivio con numero FNT (erano già nella notte, ora
  completi e provati).

## Da sapere

1. **YouTube ha bloccato la rete di casa per più di un'ora.** Nella prova di carico dell'importazione ho fatto circa
   2200 ricerche in 4 minuti: dalle 01:49 YouTube risponde "403" a tutta la rete (anche la riproduzione, alle 06:05
   ancora bloccata, più di 4 ore). Si sblocca da solo. Se stamattina YouTube o Fonoteca non vanno sul Wi-Fi di casa, è questo: in
   4G funziona. Ho rallentato l'importazione (una ricerca ogni 0,8 secondi, pausa e ripresa automatica se YouTube
   rifiuta): 2000 brani ora richiedono circa mezz'ora, in sottofondo.
2. **Crossfade vero** (Audio, Passaggio tra i brani, da 2 a 10 secondi): i due brani si sovrappongono, quello che
   finisce sfuma mentre il successivo entra. Provato sull'emulatore (due flussi insieme), da ascoltare in cuffia.
   Corretto anche un difetto: se YouTube non risponde il player non scorre più tutta la coda, si ferma al terzo brano.
3. **Account di YouTube Music**: fatto e provato senza un account vero (cifratura, firma, pagina di Google che si
   apre). La prova vera va fatta con il tuo account.
4. **Aggiornamenti automatici**: tutto pronto, ma si accendono solo quando crei il repository su GitHub (passi in
   `app-android\LEGGIMI.md`, sezione 6, circa 15 minuti). Fino ad allora gli APK si mandano a mano.

## Da provare sul Redmi

- Musica a schermo spento per 30 minuti e la guida per Xiaomi (Aspetto, Musica a schermo spento).
- Effetti dei temi fluidi (60 fotogrammi al secondo) e audio di equalizzatore e volume uniforme in cuffia.
- Collegare YouTube Music (Libreria, Collega).
- Android Auto in auto, dopo aver attivato le "Origini sconosciute" (LEGGIMI.md, sezione 4).

## Prove fatte stanotte

- Modulo sorgenti: 38 prove verdi (ricerca, pagine, testi, Home, Spotify, account).
- Sull'emulatore: database e carico (15), account (3), Android Auto come lo vede il cruscotto (1: passata prima
  del blocco di YouTube, da ripetere quando la rete di casa torna libera perché cerca su YouTube Music).
- Importazione rifatta con lo stesso file (prova automatica, senza rete): niente doppioni di preferiti, playlist,
  album e ascolti; un file più recente aggiunge solo le novità (20 preferiti, una playlist nuova, 15 ascolti).
- Importazione di 2000 piaciuti veri: chiusa a forza a metà, ripresa da sola; 1994 trovati, 4 no, 3 playlist,
  316 ascolti in cronologia, nessun doppione.
- Scatti in `app-android\prove\2026-11-26 notte compiti 28-30\` e `prove\2026-11-26 notte compiti 20-22 e 4c\`.

Piano aggiornato con l'esito di ogni compito: `app-android\tasks\todo.md`.
