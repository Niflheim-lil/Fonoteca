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
; lo riapre la riga [Run] sotto.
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

[Files]
Source: "{#CartellaApp}\*"; DestDir: "{app}"; Flags: recursesubdirs createallsubdirs ignoreversion

[Icons]
; AppUserModelID uguale a quello che il programma imposta all'avvio: il riquadro del volume e la barra delle
; applicazioni mostrano "Brotify" e raggruppano la finestra sul collegamento.
Name: "{autoprograms}\Brotify"; Filename: "{app}\Brotify.exe"; AppUserModelID: "Brotify"
Name: "{autodesktop}\Brotify"; Filename: "{app}\Brotify.exe"; AppUserModelID: "Brotify"; Tasks: icondesktop

[Run]
; Alla fine dell'installazione normale: casella "Avvia Brotify". Negli aggiornamenti silenziosi (/SILENT, lanciati
; da Brotify stesso) la casella non c'è e Brotify si riapre da solo.
Filename: "{app}\Brotify.exe"; Description: "Avvia Brotify"; Flags: nowait postinstall skipifsilent
Filename: "{app}\Brotify.exe"; Flags: nowait; Check: WizardSilent

[UninstallDelete]
; Solo ciò che si può rifare (FFmpeg estratto, copertine, profili temporanei dell'accesso, aggiornamenti scaricati).
; I dati di Brotify (%APPDATA%\Brotify: coda, libreria, impostazioni) restano.
Type: filesandordirs; Name: "{localappdata}\Brotify\ffmpeg"
Type: filesandordirs; Name: "{localappdata}\Brotify\copertine"
Type: filesandordirs; Name: "{localappdata}\Brotify\copertine-prova"
Type: filesandordirs; Name: "{localappdata}\Brotify\accesso"
Type: filesandordirs; Name: "{localappdata}\Brotify\aggiornamenti"
Type: dirifempty; Name: "{localappdata}\Brotify"
