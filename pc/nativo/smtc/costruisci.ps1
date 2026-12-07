# Costruisce SMTCAdapter.dll (Windows x64) da SMTCAdapter.cpp con MSVC e il C++/WinRT dell'SDK di Windows, in -Uscita.
# Va lanciato dove cl.exe e link.exe sono nel PATH: nel workflow dll-smtc.yml (ilammy/msvc-dev-cmd) o in una Developer
# PowerShell di Visual Studio. Sul PC di Claudio non c'è un compilatore C++: la DLL si costruisce su GitHub Actions.
# /MT: la libreria C++ sta dentro la DLL, così chi installa Brotify non ha bisogno del Visual C++ Redistributable.
# /Brepro (compilatore e linker): nessuna data nel file, stessi sorgenti e stesso compilatore danno gli stessi byte.
param([Parameter(Mandatory = $true)][string]$Uscita)
$ErrorActionPreference = "Stop"
$sorgente = Join-Path $PSScriptRoot "SMTCAdapter.cpp"
New-Item -ItemType Directory -Force $Uscita | Out-Null
Push-Location $Uscita
try {
    & cl.exe /nologo /std:c++20 /EHsc /O2 /MT /W3 /permissive- /utf-8 /DNDEBUG /Brepro /LD $sorgente /Fe:SMTCAdapter.dll `
        /link /Brepro /INCREMENTAL:NO windowsapp.lib
    if ($LASTEXITCODE -ne 0) { throw "cl.exe uscito con il codice $LASTEXITCODE" }
} finally {
    Pop-Location
}
