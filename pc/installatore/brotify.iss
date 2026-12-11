; Installatore di Brotify per Windows (fase 4, Y4): impacchetta la cartella di :pc:createDistributable.
; Si costruisce con `gradlew :pc:installatore` (che passa i /D sotto); a mano:
;   ISCC.exe /DVersione=0.9.0 /DVersioneNumerica=0.9.0.0 /DCartellaApp=<...\app\Brotify> /DCartellaUscita=<cartella> brotify.iss
; NON si lancia mai sul PC di sviluppo (installerebbe sopra i dati e il menu Start veri): la prova è in Windows Sandbox.

#ifndef Versione
  #define Versione "0.0.0-sviluppo"
#endif
#ifndef VersioneNumerica
  #define VersioneNumerica "0.0.0.0"
#endif
#ifndef CartellaApp
  #error Manca /DCartellaApp=<cartella Brotify di createDistributable>
#endif
#ifndef CartellaUscita
  #define CartellaUscita "."
#endif

[Setup]
; Identità dell'installazione: un aggiornamento la riconosce da questo GUID. MAI PIU' CAMBIARE (un GUID diverso
; farebbe installare Brotify una seconda volta accanto alla prima, con due voci in Installazione app).
AppId={{2A152D4F-ADF1-4D60-8A11-1812C19D2E08}
AppName=Brotify
AppVersion={#Versione}
AppVerName=Brotify {#Versione}
AppPublisher=Brotify
VersionInfoVersion={#VersioneNumerica}
VersionInfoProductName=Brotify
VersionInfoDescription=Installazione di Brotify
; Per utente, senza amministratore: %LOCALAPPDATA%\Programs\Brotify. Chi vuole può scegliere un'altra cartella.
PrivilegesRequired=lowest
DefaultDirName={autopf}\Brotify
DisableProgramGroupPage=yes
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
; Windows chiude Brotify (anche negli aggiornamenti silenziosi) prima di sovrascrivere i file e non lo riapre da solo:
; lo riapre la riga [Run] sotto, ma solo se chi installa in silenzio lo chiede con /RIAPRI=1.
CloseApplications=yes
RestartApplications=no
UninstallDisplayIcon={app}\Brotify.exe
UninstallDisplayName=Brotify
SetupIconFile=Brotify.ico
OutputDir={#CartellaUscita}
OutputBaseFilename=Brotify-Setup-{#Versione}
Compression=lzma2/max
SolidCompression=yes
WizardStyle=modern
; Le immagini di Brotify al posto di quelle standard (disegnate da `gradlew :pc:icona`, come Brotify.ico): una misura
; per ogni zoom di Windows, Inno Setup sceglie la più adatta.
WizardImageFile=installazione-grande-164.bmp,installazione-grande-246.bmp,installazione-grande-328.bmp,installazione-grande-410.bmp
WizardSmallImageFile=installazione-piccola-55.bmp,installazione-piccola-83.bmp,installazione-piccola-110.bmp,installazione-piccola-138.bmp
; Le licenze stanno nella cartella licenze\ del programma, non in una pagina dell'installazione.

; Firma (SignTool di Inno Setup): spenta nella prima versione. Per accenderla: definire /DFirma e registrare in ISCC
; uno SignTool di nome "firma" (/Sfirma=...) con il certificato nei segreti di GitHub.
#ifdef Firma
SignTool=firma
SignedUninstaller=yes
#endif

[Languages]
Name: "italiano"; MessagesFile: "compiler:Languages\Italian.isl"

[Tasks]
Name: "icondesktop"; Description: "Crea un collegamento sul desktop"; Flags: unchecked

[InstallDelete]
; createDistributable mette l'impronta del contenuto nei nomi dei jar: senza questo, a ogni aggiornamento i jar della
; versione prima resterebbero in app\. Gira dopo la chiusura di Brotify e prima della copia. Solo la cartella del
; programma: i dati (%APPDATA%\Brotify) e la cache (%LOCALAPPDATA%\Brotify) non si toccano.
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"

[Files]
Source: "{#CartellaApp}\*"; DestDir: "{app}"; Flags: recursesubdirs createallsubdirs ignoreversion

[Icons]
; AppUserModelID uguale a quello che il programma imposta all'avvio: il riquadro del volume e la barra delle
; applicazioni mostrano "Brotify" e raggruppano la finestra sul collegamento.
Name: "{autoprograms}\Brotify"; Filename: "{app}\Brotify.exe"; AppUserModelID: "Brotify"
Name: "{autodesktop}\Brotify"; Filename: "{app}\Brotify.exe"; AppUserModelID: "Brotify"; Tasks: icondesktop

[Run]
; Alla fine dell'installazione normale: casella "Avvia Brotify". Negli aggiornamenti silenziosi la casella non c'è e
; Brotify si riapre solo se l'aggiornatore (Y5) passa /RIAPRI=1: un'installazione silenziosa qualunque (la prova in
; Windows Sandbox, Y7) non deve avviare Brotify, che rifarebbe la Home da YouTube sulla cartella dati vera.
Filename: "{app}\Brotify.exe"; Description: "Avvia Brotify"; Flags: nowait postinstall skipifsilent
Filename: "{app}\Brotify.exe"; Flags: nowait; Check: WizardSilent and RiapriDopo

[Registry]
; "Avvia Brotify con Windows" (Impostazioni > Finestra, fase 7) la scrive Brotify stesso in HKCU\...\Run: qui non si crea
; nulla (ValueType: none, dontcreatekey), ma la disinstallazione toglie la voce, e lo "spento" di Windows accanto.
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: none; ValueName: "Brotify"; Flags: uninsdeletevalue dontcreatekey
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Explorer\StartupApproved\Run"; ValueType: none; ValueName: "Brotify"; Flags: uninsdeletevalue dontcreatekey

[UninstallDelete]
; Solo ciò che si può rifare (FFmpeg estratto, DLL dei controlli multimediali e di SWT estratte, copertine, profili temporanei
; dell'accesso, aggiornamenti scaricati dalla Y5). I dati di Brotify (%APPDATA%\Brotify: coda, libreria, impostazioni) restano.
; Le copertine sono quattro cartelle (cartellaCopertine e Main.kt): quelle di Coil e quelle in PNG per i controlli multimediali
; di Windows ("-windows"), per la cartella dei dati vera e per quelle di prova ("-prova", con --dati=).
Type: filesandordirs; Name: "{localappdata}\Brotify\ffmpeg"
Type: filesandordirs; Name: "{localappdata}\Brotify\nativo"
Type: filesandordirs; Name: "{localappdata}\Brotify\copertine"
Type: filesandordirs; Name: "{localappdata}\Brotify\copertine-windows"
Type: filesandordirs; Name: "{localappdata}\Brotify\copertine-prova"
Type: filesandordirs; Name: "{localappdata}\Brotify\copertine-prova-windows"
Type: filesandordirs; Name: "{localappdata}\Brotify\accesso"
Type: filesandordirs; Name: "{localappdata}\Brotify\swt"
Type: filesandordirs; Name: "{localappdata}\Brotify\aggiornamenti"
Type: dirifempty; Name: "{localappdata}\Brotify"

[Code]
// Vero solo con /RIAPRI=1 nella riga di comando (lo passa l'aggiornatore del programma).
function RiapriDopo: Boolean;
begin
  Result := ExpandConstant('{param:RIAPRI|0}') = '1';
end;
