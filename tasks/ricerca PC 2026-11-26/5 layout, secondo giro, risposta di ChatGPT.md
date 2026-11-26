Confermo la navigazione in alto nella stretta, le righe da **56 dp sotto 640 dp** e da **52 dp altrove**. Terrei **clic singolo per selezionare, doppio clic per riprodurre** a tutte le larghezze. Nella vista laterale, il pulsante Play sempre visibile sulla riga dà a Claudio la riproduzione con un clic. Nelle altre viste compare al passaggio del mouse e quando la riga riceve il focus.

Per la **stretta e alta**, terrei la puntina sempre visibile, la ricerca in alto e il volume dell’app a portata di mano, regolabile anche con la rotella sul cursore. Toglierei le schede in basso e le copertine grandi dalle liste, così resta spazio per i brani mentre si lavora.

Nella **striscia**, sì alla riga cantata al posto dell’artista quando c’è testo sincronizzato. La riga si aggiorna a tempo e scorre in orizzontale solo se serve. Coda e Testo ripristinano l’ultima finestra fuori dalla striscia e aprono la vista richiesta.

Per i **tasti multimediali fuori focus**, partirei da **SMTC via WinRT**. La sessione resta disponibile anche in pausa, così Play può riprendere Brotify. Lascerei a Windows la gestione dei tasti multimediali globali. Registrare `VK_MEDIA_*` solo durante la riproduzione può comunque creare conflitti e, rilasciandoli in pausa, si perde proprio la ripresa fuori focus. [SMTC](https://learn.microsoft.com/en-us/windows/apps/develop/media-playback/system-media-transport-controls) · [RegisterHotKey](https://learn.microsoft.com/en-us/windows/desktop/api/winuser/nf-winuser-registerhotkey)

### Tabella finale

`L` è la larghezza e `H` l’altezza utile della finestra, in dp. La striscia ha precedenza. Le soglie hanno una fascia d’isteresi di **24 dp complessivi**, 12 per lato.

| Condizione | Layout | Navigazione | Player | Coda e testo |
|---|---|---|---|---|
| **H < 320** | Striscia orizzontale | Nascosta | Comandi, titolo, avanzamento e volume. Riga cantata se disponibile | Ripristinano la finestra e aprono la vista |
| **H ≥ 320, L < 640** | Una colonna, puntina visibile | Home, Cerca e Libreria in alto | Mini player in basso. In ascolto a tutta finestra | Viste a tutta finestra, una alla volta |
| **H ≥ 320, 640 ≤ L < 880** | Contenuto con barra laterale compatta | Icone a sinistra, 72 dp | Barra inferiore da 80 dp | Viste a tutta finestra, una alla volta |
| **H ≥ 320, 880 ≤ L < 1160** | Contenuto più largo, liste brani in tabella | Icone a sinistra, 72 dp | Barra inferiore da 80 dp | Pannello a destra apribile, una scheda alla volta |
| **H ≥ 320, 1160 ≤ L < 1560** | Sidebar, contenuto e pannello facoltativo | Sidebar da 240 dp con etichette e playlist | Barra inferiore da 88 dp | Pannello da 340 dp con schede Coda, Testo e In ascolto |
| **H ≥ 320, L ≥ 1560** | Griglie più larghe, liste fino a 1.400 dp | Sidebar da 240 dp con etichette e playlist | Barra inferiore da 88 dp | Pannello aperto al primo uso. Testo separabile e affiancabile alla Coda |
| **320 ≤ H < 520** | Variante compatta della fascia di larghezza | Come sopra | In ascolto senza copertina grande | Come sopra |
| **520 ≤ H < 680** | Variante intermedia | Come sopra | Copertina ridotta in In ascolto | Come sopra |
| **H ≥ 680** | Variante alta | Come sopra | Copertina grande in In ascolto | Come sopra |

A 1560 dp l’apertura del pannello è il valore iniziale. Una chiusura esplicita resta memorizzata, così come navigazione, scorrimento, scheda attiva, disposizione dei pannelli, dimensione e posizione della finestra.

### Scorciatoie definitive

| Tasto | Azione |
|---|---|
| **Spazio** | Play/pausa |
| **Ctrl+← / →** | Brano precedente/successivo |
| **Maiusc+← / →** | Indietro/avanti di 10 secondi |
| **Ctrl+↑ / ↓** | Alza/abbassa il volume dell’app |
| **Ctrl+K** | Apri e metti a fuoco Cerca |
| **Ctrl+Q** | Apri/chiudi Coda |
| **Ctrl+T** | Apri/chiudi Testo |
| **F11** | Attiva/disattiva In ascolto immersivo a schermo intero |
| **Esc** | Chiudi il menu o la vista sovrapposta attiva, poi esci dallo schermo intero |
| **Invio** | Riproduci il brano selezionato quando la lista ha il focus |
| **Maiusc+F10** | Apri il menu contestuale della riga |
| **Tasti multimediali** | Play/pausa, precedente e successivo tramite SMTC, anche fuori focus |

Spazio e le frecce conservano il comportamento del controllo attivo durante la digitazione o la regolazione di un cursore.