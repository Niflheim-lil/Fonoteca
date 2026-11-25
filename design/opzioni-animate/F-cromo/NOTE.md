# F · Cromo (v2, metallo fresato)

**L'idea.** Un lettore di CD del Duemila rifatto oggi, in metallo lavorato: titoli in cromo con un riflesso che li attraversa, pezzi a spigoli vivi con gli angoli smussati a 45 gradi come lamiere fresate, un CD iridescente che cambia colore quando inclini il telefono, gocce di metallo liquido sul fondo che respirano con la musica. Rispetto alla v1 (in `v1\`) sparisce ogni forma a pillola: raggi al massimo 4 px, tasto play a ottagono, copertine quadrate, il CD resta l'unico oggetto rotondo ed è chiuso in una custodia.

**Colori.** Abisso `#08071A` (fondo), Cromo `#EEF0F8` (testi), Fumo `#A7A3C7` (testi secondari), Lilla `#B49CFF` (accenti), Ciano `#8BE8FF` (brano in ascolto, offline), Rosa `#FF9BD8` e Oro `#FFE6A3` solo dentro l'iridescenza. Sopra il cromo il testo è scuro `#120F24`.

**Caratteri.** Oxanium (squadrato, tecnico, nei pesi 700 e 800 regge bene il riempimento a cromo) per titoli e targhetta FNT; Chakra Petch (lettere con gli angoli tagliati) per testi, elenchi e comandi; Silkscreen in pixel solo per i numeri FNT dell'elenco. Ho provato Michroma: con un solo peso sottile il cromo non si leggeva.

**Movimenti.**
- Fondo: gocce di metallo che si spostano piano, si uniscono e si gonfiano sul ritmo (ora più piccole, ai margini e più scure).
- Iridescenza: CD, filo dell'ottagono, dorso della custodia e barre cambiano colore con l'inclinazione del telefono.
- Ritmo: il CD respira, l'alone dietro la custodia pulsa, le barre vicino alla testina a rombo saltano, il misuratore in pixel sale e scende.
- Cambio brano: lampo a stella sul disco, il disco accelera, il titolo si scioglie e si riforma, le cifre FNT ruotano, le gocce si rimescolano; nel mini player la copertina gira come una carta.
- Tocco: l'ottagono di cromo si schiaccia; la placca esagonale si allunga verso la nuova scheda o vista e si ritira.
- Fonoteca: l'elenco scorre; su Album le righe escono di taglio, le custodie entrano inclinate e il CD esce rotolando; in Recenti il brano archiviato arriva con la targhetta 0057 e un bagliore.

**Firma del tema e struttura comune.** Sono la firma di Cromo: il cromo sui titoli con il riflesso, l'iridescenza legata all'inclinazione, il CD nella custodia, la targhetta FNT di metallo, l'ottagono, gli smussi a 45 gradi, le gocce di metallo del fondo, il lampo a stella, i dettagli in pixel e in reticolo. È invece struttura comune agli altri temi (lo scheletro che non cambia): posizioni e misure di barra di stato, campo di ricerca, mini player, barra schede e comandi del player, righe di elenco da 60 px con numero FNT, copertina, titolo, offline e menu, le sei viste della Fonoteca, i momenti animati (fondo, ritmo, cambio brano, tocco, archiviazione) e il livello audio che li guida.

**Come si fa su Android.** Jetpack Compose per le animazioni (`animate*AsState`, `AnimatedContent`, `graphicsLayer`); gli smussi sono una `GenericShape` di poche righe, il testo cromato è `TextStyle(brush=…)` con il riflesso che scorre. Le gocce sono uno shader AGSL (`RuntimeShader`, Android 13, c'è sul Redmi 12), con sfumature semplici sui telefoni vecchi; il vetro è lo stesso shader sfocato con `RenderEffect` dentro i pannelli. Inclinazione dal giroscopio, ritmo dal nostro motore audio (niente microfono). A schermo spento tutto si ferma; "Riduci animazioni" lascia solo dissolvenze brevi.

## Decisione di Claudio (25/11/2026)

Nella versione rifinita va tutto bene, con una sola eccezione: **il tasto play resta rotondo** (play grande del player, play del mini player e play dell'artista). Materiale e movimenti del tasto restano quelli del tema; solo la forma torna circolare. Nell'app vale questa regola, anche se i prototipi mostrano l'ottagono.
