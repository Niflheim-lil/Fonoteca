# Brotify su Windows

La tua interpretazione è giusta. Tratterei la finestra stretta e la finestra orizzontale come due modi di usare **l’app completa**. Quando l’altezza scende troppo, passerei a un **lettore compatto**. Lo schermo intero usa lo stesso layout della finestra grande, con più spazio per tenere aperti coda e testo. La vista immersiva del player rimane una scelta esplicita.

La scelta che farei prima di tutte le altre è questa: **barra di riproduzione persistente in basso, pannelli a destra su desktop, pagina di riproduzione su richiesta**. Così puoi cercare un album, riordinare la coda e continuare ad ascoltare senza cambiare continuamente vista.

## 1. Soglie di layout

Le soglie sono proposte iniziali in **dp dell’area interna della finestra**, esclusa la barra del titolo di Windows. Leggerei larghezza e altezza dai vincoli del contenitore radice di Compose. A scala Windows 125%, 1.280 px di area interna sono circa 1.024 dp. Un monitor da 1.920 px al 150% offre circa 1.280 dp in larghezza a schermo intero. La risoluzione, da sola, non determina quali pannelli entrano.

| Condizione | Layout | Motivo |
|---|---|---|
| **H < 320 dp**, qualsiasi larghezza | Lettore compatto. Sotto **600 dp** usa due righe. Da **600 dp** dispone metadati, trasporto e volume in orizzontale. | Navigazione, intestazione e barra player lascerebbero troppo poco spazio per sfogliare. |
| **H ≥ 320**, **W < 640 dp** | Una colonna. Navigazione in alto. Coda, Testo e In riproduzione prendono il corpo. | A 360–520 dp una colonna dà più spazio a titoli, metadati e controlli. |
| **H ≥ 320**, **640 ≤ W < 880 dp** | Barra laterale a icone da **56 dp**, corpo centrale e player in basso. Coda e Testo nel corpo. | Si libera altezza per il contenuto mantenendo la navigazione accessibile. |
| **H ≥ 320**, **880 ≤ W < 1.160 dp** | Sidebar da **176–192 dp** con etichette, corpo centrale e player in basso. Coda e Testo nel corpo. | Con un pannello laterale aggiuntivo, ricerca e liste perderebbero troppa larghezza. |
| **W ≥ 1.160**, **H ≥ 520 dp** | Un pannello destro opzionale da **312–360 dp**, con schede **Coda / Testo**. | Rimane spazio per sfogliare e consultare la riproduzione insieme. |
| **W ≥ 1.560**, **H ≥ 680 dp** | Sidebar da **208 dp** e possibilità di aprire **Coda e Testo insieme**. Mantieni almeno **620 dp** al corpo, **300 dp** alla coda e **320 dp** al testo. | Entrambe le viste diventano leggibili senza sacrificare la pagina principale. |

Le regole di larghezza si combinano con l’altezza. Tra **320 e 479 dp** userei intestazione da **44 dp**, player da **56 dp** e spazi verticali ridotti. Sotto **520 dp** Coda e Testo rimangono nel corpo anche se la finestra è larga. Sopra **480 dp** il player normale può usare **64–72 dp**. Quando l’app completa è senza brano, recupera tutto lo spazio della barra player.

Per il minimo di finestra partirei da **288 × 96 dp interni** e lo proverei agli ingrandimenti di Windows. Una striscia da 150 px esterni, sottratta la cornice e applicato il DPI, può arrivare sotto quel minimo. In quel caso lascerei che Windows applichi il minimo effettivo, così i comandi restano utilizzabili.

## 2. Schemi delle viste

Negli schemi `||` indica pausa, `[>]` indica riproduci e `[O]` indica la copertina.

### Stretta e alta · 420 × 840 dp

Home, Cerca e Libreria in alto, con l’ingranaggio a destra. Nella Home entrano due copertine per scaffale. I risultati per brano usano righe. Le viste di riproduzione sostituiscono temporaneamente il corpo e tornano alla pagina precedente con `Esc` o con la freccia.

```text
+----------------------------------+
| Home   Cerca   Libreria     [*]  |
|----------------------------------|
| Ascoltati di recente             |
| [ copertina ]  [ copertina ]     |
| MARYLEAN       YOSHI             |
|                                  |
| Novita'                 Tutte >  |
| [ copertina ]  [ copertina ]     |
|                                  |
|----------------------------------|
| [O] BUD SPENCER      [||] [>|]   |
|     MACHETE          [Coda] [...]|
| ========------------------------ |
+----------------------------------+

  IN RIPRODUZIONE       CODA                 TESTO
+------------------+  +------------------+  +------------------+
| <  Riproduzione  |  | <  Coda          |  | <  Testo         |
|   [copertina]    |  | 18 brani   [...] |  | BUD SPENCER      |
| BUD SPENCER   <3 |  | Radio [Modo v]   |  |  riga precedente |
| MACHETE          |  | In ascolto       |  | > RIGA CANTATA   |
| ==o----- 0:06    |  | BUD SPENCER      |  |  riga successiva |
| [|<] [||] [>|]   |  | Prossimi         |  |  riga successiva |
| Coda Testo  ...  |  | GANG!      [=]   |  |                  |
+------------------+  +------------------+  +------------------+
```

Clic su copertina o titolo della barra per aprire In riproduzione. Coda ha un accesso diretto. Testo, Audio e Timer sono disponibili nel menu della barra e nella vista di riproduzione. Su Coda e Testo mantieni la barra compatta. In riproduzione usa un solo gruppo di comandi.

### Orizzontale ridotta · 1.040 × 650 dp

Sidebar con etichette, ricerca sempre visibile nella testata e contenuto centrale. In riproduzione sfrutta l’orientamento orizzontale con copertina a sinistra e metadati e controlli a destra. Coda e Testo usano lo stesso spazio principale. Passando **1.160 × 520 dp**, ciascuno può aprirsi a fianco della pagina.

```text
+------------------------------------------------------------------+
| <  >   [ Cerca brani, artisti, album...             Ctrl+K ]     |
+--------------+---------------------------------------------------+
| Home         | Home                                              |
| Cerca        | Ascoltati di recente                              |
| Libreria     | [ cover ]   [ cover ]   [ cover ]   [ cover ]     |
|              |                                                   |
|              | Novita'                                  Tutte >  |
| Impostazioni | [ cover ]   [ cover ]   [ cover ]   [ cover ]     |
+--------------+---------------------------------------------------+
| [O] BUD SPENCER   [|<] [||] [>|]   [Coda] [Testo]  Vol --o--    |
|     MACHETE          0:06 ========---------------- 1:51         |
+------------------------------------------------------------------+

  VARIANTI DEL CORPO CENTRALE
+-----------------------+-----------------------+------------------+
| IN RIPRODUZIONE       | CODA                  | TESTO            |
| [ cover ] Titolo      | 18 brani  Radio [v]   | BUD SPENCER      |
| [       ] Artista <3  | In ascolto            | riga precedente  |
| [       ] Seek        | Prossimi        [=]   | > RIGA CANTATA   |
|           Coda Testo  | Dalla radio           | riga successiva  |
+-----------------------+-----------------------+------------------+
```

### Bassa e larga · 1.040 × 190 dp

Qui darei priorità a metadati, trasporto, posizione e volume. La copertina fa parte del lettore. Coda e Testo possono occupare l’area sopra il trasporto, **uno alla volta**, in versione breve.

```text
+------------------------------------------------------------------+
| Brotify  [Espandi app]                    [Fissa] [Coda] [Testo] |
| [O] BUD SPENCER            [|<] [||] [>|]         Volume --o--   |
|     MACHETE, Salmo, Lazza       0:06 ====----------- 1:51        |
+------------------------------------------------------------------+

  CODA APERTA                        TESTO APERTO
+-------------------------------+  +-------------------------------+
| Coda  18  [Apri completa] [x] |  | Testo [Apri completo]    [x] |
| > BUD SPENCER                 |  |   riga precedente            |
|   GANG!                 [=]   |  | > RIGA CANTATA                |
| [O]  [|<] [||] [>|]   --o--    |  | [O]  [|<] [||] [>|]   --o--  |
+-------------------------------+  +-------------------------------+
```

Sotto **144 dp** di altezza interna, Coda e Testo ripristinano l’ultima dimensione utile dell’app e aprono la vista richiesta. Sopra quella soglia, la coda breve mostra il brano corrente e i prossimi che entrano. Per riordinare oltre i brani visibili, gestire la radio o salvare la coda, c’è **Apri completa**. `Ctrl+K` ripristina la finestra e porta il focus alla ricerca.

### Grande o a schermo intero · da 1.560 × 680 dp utili

Coda e Testo iniziano come pannelli opzionali. Aprirei **un solo pannello alla volta come comportamento predefinito**. L’utente può fissare entrambi quando ha spazio e Brotify ricorda la preferenza. Una finestra grande può mostrare la stessa struttura anche senza entrare a schermo intero.

```text
+----------------------------------------------------------------------------------+
| <  >   [ Cerca in Brotify                                     Ctrl+K ]           |
+-------------+-----------------------------------+----------------+---------------+
| Home        | Home                              | Coda       [x] | Testo     [x] |
| Cerca       |                                   | 18 brani       | BUD SPENCER   |
| Libreria    | Ascoltati di recente               | Radio [Modo v] |               |
|             | [cover] [cover] [cover] [cover]    | In ascolto     | riga passata  |
|             |                                   | > BUD SPENCER  | > RIGA ATTIVA |
|             | Novita'                            | Prossimi       | riga seguente |
| Impostaz.   | [cover] [cover] [cover] [cover]    | GANG!      [=] |               |
|             |                                   | Dalla radio    |               |
+-------------+-----------------------------------+----------------+---------------+
| [O] BUD SPENCER   <3      [|<] [||] [>|]     [Coda] [Testo] [Audio] Vol --o--    |
|     MACHETE                  0:06 =======------------------ 1:51                 |
+----------------------------------------------------------------------------------+

  IN RIPRODUZIONE, APERTA DALLA COPERTINA O DAL TITOLO
+----------------------------------------------------------------------------------+
| < Torna alla pagina                                            [Vista immersiva] |
|          [ copertina 320-480 dp ]   BUD SPENCER                             <3    |
|          [                      ]   MACHETE, Salmo, Lazza              BTY 0018  |
|          [                      ]   0:06 =====o--------------------- 1:51        |
|                                     [|<]      [||]       [>|]                     |
|                                     [Coda] [Testo] [Audio] [Timer]                |
+----------------------------------------------------------------------------------+
```

**In riproduzione** è una vista dedicata con un solo gruppo di trasporto. La **vista immersiva** può occupare tutto lo schermo, con copertina e testo affiancati quando il testo è attivo. `Esc` riporta alla vista precedente. Lascerei l’ampiezza della copertina entro **320–480 dp** nella vista normale, dimensionandola anche sull’altezza utile.

## 3. Navigazione, Coda e Testo

- **Home** mantiene gli scaffali. Con più spazio mostra più elementi, mentre **Tutte** apre la pagina completa. **Cerca** è sia una destinazione con risultati e chip sia un campo sempre pronto nella testata desktop.
- **Libreria** raggruppa preferiti, playlist e raccolte dei servizi collegati. La voce **Scaricati** e l’azione **Scarica** sono assenti su Windows. **Impostazioni** sta in fondo alla sidebar o nel pulsante della testata stretta.
- **Album, artista, playlist e raccolte** usano la stessa cronologia di navigazione. Aprire un pannello di riproduzione lascia la pagina e lo scroll dove sono. Audio ed equalizzatore possono aprirsi in una finestra di dialogo o nel corpo nelle dimensioni strette. Per Timer basta un popup ancorato al comando.
- **Coda** ha una testata fissa con conteggio e modalità radio, e una lista a scorrimento indipendente con **Già ascoltati / In ascolto / Prossimi / Dalla radio**. Nel pannello da 312–360 dp userei un selettore compatto per i cinque modi radio, lasciando i chip alla vista larga della coda. **Mescola**, **Svuota** e **Salva** stanno nel menu della testata del pannello.
- **Testo** tiene la riga cantata a circa **un terzo dall’alto** dell’area leggibile. Clic su una riga sincronizzata per andare a quel punto. Lo scroll manuale sospende l’inseguimento e mostra **Torna al brano**. Con entrambi i pannelli aperti, il testo avanza indipendentemente dallo scroll e dal trascinamento della coda.

## 4. Interazioni che contano su PC

| Interazione | Comportamento |
|---|---|
| **Clic e doppio clic** | Un clic sul corpo della riga brano seleziona. Doppio clic o `Invio` riproducono dal contesto della lista. Clic sul pulsante Play riproduce subito. Un clic su una scheda album, artista o playlist apre la pagina relativa. |
| **Tasto destro / `Shift+F10`** | Stesso menu di `⋯`, ancorato alla riga o al puntatore. Metti in cima **Riproduci dopo** e **Aggiungi alla coda**, poi preferito, playlist, radio e navigazione ad artista o album. |
| **Hover e focus** | Evidenzia la riga, mostra Play e `⋯` in spazi già riservati. Ogni azione resta raggiungibile da tastiera. Tooltip per icone, titoli troncati e tasti rapidi. |
| **Trascinamento** | Maniglia per spostare un brano fra i **Prossimi**, linea di inserimento e autoscroll ai bordi. Trascinare un risultato nel pannello Coda lo accoda. `Alt+↑/↓` sulla riga consente il riordino senza mouse. Se il brano cambia mentre trascini, valida la destinazione al rilascio usando l’ID della voce in coda. |
| **Ricerca** | **`Ctrl+K`** mette il focus nel campo e seleziona il testo esistente. Terrei `Ctrl+L` come alias, utile per chi arriva dal browser. `Esc` chiude prima menu o popup, poi la vista temporanea. |
| **Trasporto** | `Spazio` per play/pausa quando il focus è sul contenuto. In un input scrive uno spazio, su un pulsante attiva il pulsante. Tasti multimediali instradati alla stessa sessione di riproduzione. Su Windows, per averli anche fuori focus, prevedi l’integrazione **SMTC** secondo il motore audio scelto. [Microsoft Learn](https://learn.microsoft.com/en-us/previous-versions/windows/desktop/mediatransport/media-transport-controls-portal) |
| **Volume** | Rotella solo su icona o slider del volume, a passi del **5%**. Clic sull’icona per muto e ripristino del livello precedente. Sopra una lista, la rotella continua a scorrere la lista. |
| **Area di notifica** | Menu con **Apri**, **Play/Pausa**, **Successivo** ed **Esci**. Renderei **Chiudi nell’area di notifica** un’impostazione esplicita, così il comportamento della `X` è prevedibile. |
| **Sempre in primo piano** | Puntina visibile nel lettore stretto e nella striscia. Stato disattivato per impostazione iniziale e indicatore chiaro quando è attivo. Salverei la preferenza per la modalità compatta. |

La scelta più discutibile è **clic per selezionare, doppio clic per riprodurre**. La preferisco perché protegge la riproduzione mentre l’utente sfoglia o trascina. Il pulsante Play sulla riga dà comunque accesso in un clic. Proverei soprattutto quel gesto con chi oggi usa solo la versione Android.

## 5. Cosa condividere in Compose

| Condividi con Android | Adatta su Windows |
|---|---|
| Modelli, stato di riproduzione, ricerca, libreria, preferiti, azioni della coda, sincronizzazione del testo e preset audio. | Struttura della finestra, sidebar, pannelli, cronologia del focus, mouse, tastiera, tray e integrazione multimediale. |
| Token di Frequenza, angoli **8/10/12 dp**, accento, copertine, icone e componenti base. Oxanium per i titoli, Chakra Petch per il testo. | Stati hover, focus e selezione. Il ciano mantiene i ruoli già decisi. Usa una superficie tonale per la selezione di una riga e un contorno per il focus. |
| Componibili di scaffale, riga brano, testata, testo sincronizzato e controlli player, con parametri per densità e azioni. | **48–52 dp** per righe brano desktop, **56 dp** nel layout stretto. Copertine di riga **36–40 dp**. Mostra durata ed eventuale album solo quando c’è spazio. |
| Gerarchia tipografica e tema per brano. | Mantieni **28 sp** per pagina, **19 sp** per sezione, **15/13 sp** per testo e metadati. Copertine scaffale **132–168 dp**, margini **16 dp** nel layout stretto e **24–32 dp** sul desktop. |
| Onde reattive e velo del tema. | Un fondo animato comune per finestra, con superfici leggibili sotto liste e pannelli. Abbassa la presenza delle onde dietro il testo e limita il lavoro grafico quando la finestra è nascosta. |

In Home, usa la larghezza per aggiungere copertine. In Libreria e nei risultati per brano, usala per aggiungere informazioni utili alla riga. Sul 1440p, quando i pannelli sono chiusi, darei alla pagina centrale una larghezza massima di circa **1.320 dp** con margini elastici. Così la finestra guadagna densità e contesto senza trasformare ogni copertina in un manifesto.

## 6. Errori da evitare durante il resize

- **Ricomporre la navigazione come se si aprisse una nuova pagina.** Rotta, ricerca, filtri, selezione, coda e riproduzione vivono sopra i rami del layout. Per lo scroll salva l’ID del primo elemento visibile e l’offset per destinazione, così puoi ritrovarlo anche passando da griglia a lista.
- **Chiudere una vista che l’utente sta usando.** Quando due pannelli diventano uno, conserva in primo piano l’ultimo usato e ricorda l’altro. Se il pannello diventa una pagina, mantieni la stessa vista e riposiziona il focus sul controllo corrispondente.
- **Far oscillare la struttura vicino a una soglia.** Usa una fascia di **16–24 dp** per i cambi di struttura, compatibilmente con le larghezze minime. Durante il trascinamento del bordo fai un riassetto immediato, senza animazioni lunghe. Rimanda il cambio di struttura se è in corso un riordino o uno spostamento del cursore di riproduzione.
- **Moltiplicare i punti di riproduzione.** Barra, vista dedicata, tray e tasti multimediali leggono lo stesso stato e inviano azioni allo stesso controller. Cambiare layout o tema non ricrea la sessione audio.
- **Collaudare soltanto a 100%.** Verificherei le soglie a **100%, 125%, 150% e 200%**, anche spostando la finestra fra monitor. Le prove più rivelatrici sono la striscia con un titolo lungo, la ricerca mentre si restringe la finestra e il passaggio da due pannelli a uno con il testo sincronizzato attivo.