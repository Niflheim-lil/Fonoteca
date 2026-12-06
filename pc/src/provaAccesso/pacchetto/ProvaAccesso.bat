@echo off
rem Prova di accesso a YouTube Music sul PC (fase 3, X1): strada A (Edge o Chrome) e strada B (finestra WebView2).
rem Non salva niente: scrive solo prova-accesso.txt in questa cartella (nomi dei cookie, mai i valori).
if not defined JAVA_HOME set "JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot"
set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
if not exist "%JAVA_EXE%" set "JAVA_EXE=java"
"%JAVA_EXE%" -cp "%~dp0lib\*" it.fonoteca.pc.accesso.ProvaAccessoKt "%~dp0." %*
echo.
pause
