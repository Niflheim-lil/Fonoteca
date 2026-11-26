#!/usr/bin/env python3
"""Controlla che l'APK non chiami funzioni di Java troppo nuove per i telefoni più vecchi supportati.

Perché (26/11/2026): NewPipe Extractor usava URLEncoder/URLDecoder con Charset, che esistono solo da Android 13;
sui telefoni con Android 12 o precedenti l'app si chiudeva al primo brano (NoSuchMethodError). Le funzioni di
Android (android.*) le controlla già lint nel nostro codice e le librerie le proteggono con il controllo della
versione; quelle di Java (java.*, javax.*) nelle librerie invece no: qui si guardano tutte, nel file .dex vero.

Uso: python3 scripts/controlla_api.py <file.apk> [minSdk]   (minSdk predefinito 26)
Esce con 1 se trova chiamate a rischio; con 0 e un avviso se mancano gli strumenti dell'SDK.
"""
import collections
import glob
import os
import re
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile

# Chiamate più nuove di minSdk ma sicure: le librerie le usano solo sui telefoni che le hanno.
SICURE = {
    "java.lang.Thread.threadId",                     # kotlinx.coroutines / OkHttp, solo da Android 16
    "javax.net.ssl.SSLParameters.setApplicationProtocols",  # OkHttp, piattaforma Android 10+
    "javax.net.ssl.SSLSocket.getApplicationProtocol",       # OkHttp, piattaforma Android 10+
    "java.lang.ClassValue.<init>",                  # kotlinx.coroutines e serialization: solo se la classe esiste
}
SICURE_PREFISSI = ("java.util.concurrent.Flow$",)    # ponti della libreria di compatibilità (j$), solo da Android 11


def sdk():
    for v in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        if os.environ.get(v):
            return os.environ[v]
    locale = os.path.join(os.environ.get("LOCALAPPDATA", ""), "Android", "Sdk")
    return locale if os.path.isdir(locale) else None


def numero(v):
    return tuple(int(x) if x.isdigit() else 0 for x in re.split(r"[.\-]", v))


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    apk, minimo = sys.argv[1], float(sys.argv[2]) if len(sys.argv) > 2 else 26.0
    radice = sdk()
    dexdump = None
    if radice:
        versioni = sorted(os.listdir(os.path.join(radice, "build-tools")), key=numero) if os.path.isdir(os.path.join(radice, "build-tools")) else []
        for v in reversed(versioni):
            for nome in ("dexdump", "dexdump.exe"):
                p = os.path.join(radice, "build-tools", v, nome)
                if os.path.isfile(p):
                    dexdump = p
                    break
            if dexdump:
                break
    basi = sorted(glob.glob(os.path.join(radice or "", "platforms", "android-*", "data", "api-versions.xml")),
                  key=lambda p: numero(p.split("android-")[-1].split(os.sep)[0]))
    if not dexdump or not basi:
        print("::warning::controlla_api: dexdump o api-versions.xml non trovati nell'SDK, controllo saltato")
        return 0

    classi = {}
    for c in ET.parse(basi[-1]).getroot().iter("class"):
        metodi = {m.get("name"): float(m.get("since", c.get("since", "1"))) for m in c.iter("method")}
        padri = [e.get("name") for e in c.iter("extends")] + [e.get("name") for e in c.iter("implements")]
        classi[c.get("name")] = (metodi, padri)

    def da_quando(classe, firma, visti):
        if classe in visti or classe not in classi:
            return None
        visti.add(classe)
        metodi, padri = classi[classe]
        if firma in metodi:
            return metodi[firma]
        for p in padri:
            s = da_quando(p, firma, visti)
            if s is not None:
                return s
        return None

    chiamata = re.compile(r"invoke-\w+(?:/range)? \{[^}]*\}, L((?:java|javax)/[\w/$]+);\.([\w<>$]+):(\([^)]*\)\S+)")
    metodo = re.compile(r"\|\[[0-9a-f]+\] (\S+):")
    trovate = collections.defaultdict(set)
    with tempfile.TemporaryDirectory() as cartella, zipfile.ZipFile(apk) as z:
        for nome in z.namelist():
            if not re.fullmatch(r"classes\d*\.dex", nome):
                continue
            dex = z.extract(nome, cartella)
            uscita = subprocess.run([dexdump, "-d", dex], capture_output=True, text=True, errors="replace").stdout
            attuale = "?"
            for riga in uscita.splitlines():
                m = metodo.search(riga)
                if m:
                    attuale = m.group(1)
                    continue
                m = chiamata.search(riga)
                if not m:
                    continue
                classe, nome_m, firma = m.groups()
                s = da_quando(classe, nome_m + firma, set())
                if s is None or s <= minimo:
                    continue
                completo = classe.replace("/", ".") + "." + nome_m
                if completo in SICURE or completo.startswith(SICURE_PREFISSI) or attuale.startswith("j$."):
                    continue
                trovate[(s, completo)].add(attuale)

    if not trovate:
        print(f"controlla_api: nessuna chiamata Java più nuova di Android API {minimo:g} ({os.path.basename(apk)})")
        return 0
    print(f"::error::controlla_api: l'APK chiama funzioni di Java che mancano sui telefoni con API {minimo:g}: "
          "lì l'app si chiuderebbe (NoSuchMethodError). Rimedi: libreria di compatibilità (desugar_jdk_libs_nio) "
          "o codice che non le usa.")
    for (s, completo), chi in sorted(trovate.items(), key=lambda kv: (-kv[0][0], kv[0][1])):
        print(f"  API {s:g}  {completo}  <- " + "; ".join(sorted(chi)[:4]))
    return 1


if __name__ == "__main__":
    sys.exit(main())
