# Brief comune: proposte grafiche ANIMATE per Fonoteca

Fonoteca è un'app Android personale di musica (player YouTube Music e SoundCloud senza pubblicità) che Claudio userà sul
suo Redmi 12 (Android 13 o successivo) e darà ad alcuni amici. Progetto NON lavorativo: niente marchi aziendali.
Un primo giro di quattro proposte statiche è in `..\opzioni\` (Archivio, Hi-Fi, Notturno, Manifesto): guardale per
capire contenuti e livello, NON per copiarle.

Claudio ha messo tre esempi che gli piacciono (guardali con lo strumento Read):
1. `C:\Users\Utente\Desktop\Claude WorkSpace\_Temp\esempio 1.jpg`: app musicale scura, blu notte e viola, accento
   magenta, foto illuminate al neon in bicromia, copertina rotonda nel player, sfumature sulle immagini.
2. `C:\Users\Utente\Desktop\Claude WorkSpace\_Temp\esempio 2.jpg`: estetica Y2K, scritte cromate, sfumature
   olografiche, vetro (glassmorphism), bolle liquide, bagliori di lente, wireframe, pixel art, CD iridescente.
3. `C:\Users\Utente\Desktop\Claude WorkSpace\_Temp\essempio 3.jpg`: schermo CRT disturbato, righe del monitor,
   sub-pixel RGB, glitch, ciano e blu su nero. **Nasce come video**: sfarfallio, righe che scorrono, disturbi.

Le sue parole: "vorrei che fossero dinamici e che dessero un'idea di movimento, anzi meglio se quando vengono
implementati nell'app si muovessero, sarebbe bellissimo". Quindi: il MOVIMENTO è il cuore della proposta.

## Cosa consegnare (nella tua cartella, sotto `design\opzioni-animate\`)

1. `cerca.html`, `player.html`, `fonoteca.html`: schermate a misura di telefono (contenitore 390 x 844 px), in
   HTML/CSS/JS, **animate**. Contenuti obbligatori:
   - Cerca: campo compilato ("lucio"), un artista in evidenza, alcuni brani (titolo, artista, durata, copertina, ⋯),
     un paio di album, sezione SoundCloud separata, mini player sopra la barra schede.
   - Player: copertina grande, titolo, artista, album, avanzamento con tempi, comandi (precedente, play/pausa,
     successivo, ripeti, casuale), cuore, numero di catalogo "FNT 0042" (ogni brano archiviato ne ha uno: è la firma
     dell'app), Testo, Audio, Coda, Timer.
   - Fonoteca: viste Brani · Artisti · Album · Generi · Recenti · Offline, elenco con numeri FNT, indicatore offline,
     spazio occupato, mini player, barra schede.
   - Barra schede: Cerca, Playlist, Fonoteca, Coda. Testi in italiano, nomi di brani e artisti inventati,
     copertine disegnate in CSS/SVG/canvas (niente immagini reali). Font da Google Fonts.
2. Movimenti da mostrare (devono vedersi nel video, quindi fai girare una **dimostrazione automatica** in JS):
   - movimento di fondo quando non si tocca nulla (lento, vivo, non fastidioso);
   - la musica che suona: qualcosa reagisce al ritmo (simula il livello audio con una funzione nel tempo);
   - il **cambio di brano**: transizione forte e riconoscibile (nella demo, cambia brano ogni 4 secondi circa);
   - risposta al tocco su play e sulle schede (simulala nella demo: un cerchio-dito che preme);
   - nella Fonoteca, una lista che scorre o il passaggio tra due viste.
   Rispetta `prefers-reduced-motion` con una versione calma.
3. `tavola.html` 1600 x 1000 con le tre schermate animate affiancate in sagome di telefono, nome e una riga di concetto;
   `tavola.png` (fermo immagine, Chrome headless:
   `& "C:\Program Files\Google\Chrome\Application\chrome.exe" --headless=new --disable-gpu --hide-scrollbars --window-size=1600,1000 --virtual-time-budget=3000 --screenshot="<percorso>\tavola.png" "file:///<percorso>/tavola.html"`).
4. `video.mp4` di circa 12 secondi della tavola, con lo strumento già pronto:
   `node "C:\Users\Utente\AppData\Local\Temp\claude\fc95ca4d5a5d0fab\028f5854-7128-4455-be63-298d5dd09b30\scratchpad\registra\registra.js" "<percorso>\tavola.html" "<percorso>\video.mp4" 12 1600 1000`
   Guarda il video estraendo 4-6 fotogrammi con ffmpeg (`ffmpeg -i video.mp4 -vf fps=0.5 f_%02d.png`, poi Read) e
   correggi almeno una volta: testi tagliati, sovrapposizioni, movimenti che non si vedono o che stancano.
   Cancella i fotogrammi di prova alla fine.
5. `NOTE.md` per Claudio (italiano semplice, non è un designer, 8-12 righe): l'idea, colori in esadecimale, caratteri,
   **elenco dei movimenti**, e come si fanno nell'app Android: animazioni di Jetpack Compose, shader AGSL
   (RuntimeShader, Android 13 e successivi, c'è sul Redmi 12) con una versione più semplice per i telefoni vecchi,
   inclinazione del telefono dal giroscopio se la usi, livello audio preso dal nostro motore audio (niente permesso
   microfono). Le animazioni si fermano a schermo spento e c'è un'opzione "Riduci animazioni" per la batteria.

## Vincoli

- Realizzabile in Jetpack Compose + AGSL: niente che solo un browser sa fare.
- Testi leggibili (contrasto WCAG AA), bersagli tattili di almeno 48 px, le animazioni non devono mai rendere
  illeggibili titolo, tempi e comandi (il glitch, se c'è, è breve e sulle decorazioni, non sui comandi).
- Non imitare app esistenti (Spotify, Apple Music, YouTube Music). Ispirarsi agli esempi senza ricopiarli.
- Lavora SOLO nella tua cartella. Alla fine rispondi con: percorsi di tavola e video, 3 righe sul concetto,
  i movimenti principali, eventuali limiti.
