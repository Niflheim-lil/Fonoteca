# F · Cromo

**L'idea.** Un lettore di CD del Duemila rifatto oggi. Titoli in cromo con un riflesso che ci passa sopra, dischi iridescenti che cambiano colore quando inclini il telefono, gocce di metallo liquido sul fondo che si muovono piano e respirano con la musica. Nel player la copertina è stampata su un CD che gira, e il numero FNT è una targhetta di metallo avvitata.

**Colori.** Abisso `#08071A` (fondo), Cromo `#EEF0F8` (testi), Fumo `#A7A3C7` (testi secondari), Lilla `#B49CFF` (scheda attiva, accenti), Ciano `#8BE8FF` (brano in ascolto, offline), Rosa `#FF9BD8` e Oro `#FFE6A3` solo dentro l'iridescenza. Sopra il cromo il testo è scuro `#120F24`.

**Caratteri.** Unbounded per titoli e targhetta FNT (largo e tondo, molto anni Duemila), Manrope per testi ed elenchi, Silkscreen (in pixel) solo per i numeri FNT dell'elenco e pochi dettagli.

**Movimenti.**
- Fondo: gocce di metallo che si spostano lentamente, si uniscono e si separano; si gonfiano un poco su ogni colpo di cassa.
- Iridescenza: CD, bordo del pulsante play, barre e copertine olografiche cambiano colore con l'inclinazione del telefono (nella demo un'oscillazione lenta).
- Ritmo: il CD respira, l'alone colorato dietro pulsa, le barre della forma d'onda vicino alla testina saltano, il piccolo misuratore in pixel del mini player sale e scende.
- Cambio brano: lampo a stella sul disco, il disco accelera, il titolo si scioglie e si riforma, le cifre della targhetta FNT ruotano come un contachilometri, le gocce del fondo si rimescolano.
- Tocco: la bolla di cromo si schiaccia; fra le schede una goccia di cromo si allunga verso la nuova scheda e si ritira; play fa partire un piccolo lampo.
- Fonoteca: l'elenco scorre; passando ad Album le righe scivolano via ed entrano i CD rotolando; in Recenti un brano appena archiviato arriva con la sua targhetta e un bagliore.
- Riflesso: ogni 5 secondi circa (e dopo ogni evento) una luce attraversa le scritte cromate e la targhetta.

**Come si fa su Android.** Le animazioni sono di Jetpack Compose (`animate*AsState`, `AnimatedContent`, `graphicsLayer` per schiacciare e ruotare, `TextStyle(brush=…)` per il testo cromato con il riflesso che scorre). Le gocce di metallo sono uno shader AGSL (`RuntimeShader`, Android 13, c'è sul Redmi 12): è lo stesso calcolo di `cromo.js`, quasi riga per riga. Il vetro dei pannelli è lo stesso shader sfocato con `RenderEffect`. Sui telefoni vecchi le gocce diventano sfumature morbide che si spostano piano. L'inclinazione arriva dal giroscopio (sensore di rotazione, letto poche volte al secondo e smorzato). Il ritmo viene dal livello del nostro motore audio, senza permesso del microfono. A schermo spento tutto si ferma, e "Riduci animazioni" (o l'impostazione di Android) lascia solo dissolvenze brevi: niente lampi, gocce quasi ferme.

**Limiti.** Il lampo a stella va tenuto per pochi momenti (play, cambio brano, archiviazione), altrimenti stanca. Le gocce sui lati degli elenchi vanno tenute fuori dalle scritte: nella demo stanno ai bordi e più scure.
