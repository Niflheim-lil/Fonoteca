#!/usr/bin/env python3
"""Controlla che l'APK non usi funzioni di Java troppo nuove per i telefoni più vecchi supportati.

Perché (26/11/2026): NewPipe Extractor usava URLEncoder/URLDecoder con Charset, che esistono solo da Android 13;
sui telefoni con Android 12 o precedenti l'app si chiudeva al primo brano (NoSuchMethodError). Le funzioni di
Android (android.*) nel nostro codice le controlla lint (NewApi è "fatal" nella build di rilascio) e le librerie le
proteggono con il controllo della versione; quelle di Java (java.*, javax.*) nelle librerie invece no: qui si
guardano tutte, nei file .dex veri, cioè dopo la libreria di compatibilità (desugaring).

Per ogni riferimento a una classe java.*/javax.*, anche attraverso una classe dell'APK che la estende
(class Coda : ArrayList, poi coda.removeFirst()):
- metodi (invoke-*, anche polymorphic) e campi (sget/sput/iget/iput) più nuovi di minSdk;
- tipi (new-instance, check-cast, instance-of, const-class, new-array) di classi più nuove di minSdk;
- "da quando" vale il più nuovo tra classe, membro e legami extends/implements (ExecutorService è AutoCloseable,
  e quindi ha close(), solo da API 36);
- classi o membri che Android non ha affatto (solo nel Java dei PC): errore se li usa NewPipe (si aggiorna da solo)
  o il nostro codice con il nome in chiaro, avviso per il resto (di solito codice che non si raggiunge).
Non vede i cast impliciti a classi di Android (check-cast nascosto dopo remember {} di Compose): per quelli serve
la prova dell'APK di rilascio su un emulatore con Android 8.

Uso: python3 scripts/controlla_api.py <file.apk> [minSdk]   (minSdk predefinito 26)
Esce con 1 se trova riferimenti a rischio o se il controllo non si può fare davvero (dexdump che fallisce, APK senza
dex, strumenti dell'SDK mancanti su GitHub). In locale senza SDK avvisa ed esce con 0.
"""
import collections
import functools
import glob
import os
import re
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile

# Metodi che StringBuilder e StringBuffer ereditano da AbstractStringBuilder, classe nascosta di Android: ci sono da
# API 1, ma le basi api-versions.xml fino ad android-37.0 non li elencano (la 37.2 sì). Senza questa voce il controllo
# su GitHub, con una base più vecchia di quella sul PC, fermava il rilascio 0.9.0 per un falso allarme.
EREDITATI_DA_ASB = {
    "capacity()I", "charAt(I)C", "codePointAt(I)I", "codePointBefore(I)I", "codePointCount(II)I",
    "ensureCapacity(I)V", "getChars(II[CI)V", "indexOf(Ljava/lang/String;)I", "indexOf(Ljava/lang/String;I)I",
    "lastIndexOf(Ljava/lang/String;)I", "lastIndexOf(Ljava/lang/String;I)I", "length()I", "offsetByCodePoints(II)I",
    "setCharAt(IC)V", "setLength(I)V", "subSequence(II)Ljava/lang/CharSequence;", "substring(I)Ljava/lang/String;",
    "substring(II)Ljava/lang/String;", "trimToSize()V",
}

# Riferimenti più nuovi di minSdk ma sicuri: le librerie li usano solo sui telefoni che li hanno.
SICURE = {
    "java.lang.Thread.threadId",                            # kotlinx.coroutines / OkHttp, solo da Android 16
    "javax.net.ssl.SSLParameters.setApplicationProtocols",  # OkHttp, piattaforma Android 10+
    "javax.net.ssl.SSLSocket.getApplicationProtocol",       # OkHttp, piattaforma Android 10+
}
SICURE_CLASSI = (
    "java.lang.ClassValue",        # kotlinx.coroutines e serialization: solo se la classe esiste (Class.forName)
    "java.util.concurrent.Flow",   # ponti della libreria di compatibilità (j$), solo da Android 11
)
# Chi usa Java che Android non ha: errore se è NewPipe o il nostro codice (nelle build di rilascio il nostro codice
# ha i nomi offuscati da R8 e finisce negli avvisi; NewPipe tiene i nomi).
RISCHIO_JDK = ("org.schabi.newpipe.", "it.fonoteca.")
# Parti di Rhino che NewPipe non usa (lo fa girare interpretato): i loro avvisi si contano in una riga sola.
RHINO_SPENTO = ("org.mozilla.javascript.optimizer.", "org.mozilla.javascript.engine.",
                "org.mozilla.javascript.JavaToJSONConverters")
JAVA = ("java/", "javax/")
PIATTAFORMA = ("android/", "dalvik/", "com/android/")   # Android: lo controlla lint, qui non serve

METODO = re.compile(r"\|\[[0-9a-f]+\] (\S+):")
INVOCA = re.compile(r"invoke-[\w-]+(?:/range)? \{[^}]*\}, L([\w/$-]+);\.([\w<>$-]+):(\([^)]*\)[^\s,]+)")
CAMPO = re.compile(r"\|[0-9a-f]+: [si](?:get|put)(?:-[\w-]+)? [^L]*L([\w/$-]+);\.([\w$-]+):")
TIPO_ISTR = re.compile(r"\|[0-9a-f]+: (?:new-instance|check-cast|instance-of|const-class|new-array|filled-new-array(?:/range)?) "
                       r".*?, \[*L([\w/$-]+);")
CLASSE = re.compile(r"^\s*Class descriptor\s*:\s*'L([^;]+);'")
SUPER = re.compile(r"^\s*Superclass\s*:\s*'L([^;]+);'")
SEZIONE = re.compile(r"^\s*(Interfaces|Static fields|Instance fields|Direct methods|Virtual methods)\s*-")
INTERFACCIA = re.compile(r"^\s*#\d+\s*:\s*'L([^;]+);'")
NOME = re.compile(r"^\s*name\s*:\s*'([^']*)'")
TIPO = re.compile(r"^\s*type\s*:\s*'([^']*)'")


def sdk():
    for v in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        if os.environ.get(v):
            return os.environ[v]
    locale = os.path.join(os.environ.get("LOCALAPPDATA", ""), "Android", "Sdk")
    return locale if os.path.isdir(locale) else None


def numero(v):
    return tuple(int(x) if x.isdigit() else 0 for x in re.split(r"[.\-]", v))


def punto(nome):
    return nome.replace("/", ".")


def sicuro(nome):
    return nome in SICURE or nome.startswith(SICURE_CLASSI)


def leggi_api(percorso):
    """{classe: (da quando, {metodo+descrittore: da quando}, {campo: da quando}, [(padre, legame da quando)])}"""
    classi = {}
    for c in ET.parse(percorso).getroot().iter("class"):
        cs = float(c.get("since", "1"))
        metodi = {m.get("name"): float(m.get("since", cs)) for m in c.iter("method")}
        campi = {f.get("name"): float(f.get("since", cs)) for f in c.iter("field")}
        padri = [(e.get("name"), float(e.get("since", "1"))) for tag in ("extends", "implements") for e in c.iter(tag)]
        classi[c.get("name")] = (cs, metodi, campi, padri)
    return classi


def fallisci(messaggio):
    print("::error::controlla_api: " + messaggio)
    return 1


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    apk, minimo = sys.argv[1], float(sys.argv[2]) if len(sys.argv) > 2 else 26.0
    radice = sdk()
    dexdump = None
    if radice and os.path.isdir(os.path.join(radice, "build-tools")):
        for v in sorted(os.listdir(os.path.join(radice, "build-tools")), key=numero, reverse=True):
            for nome in ("dexdump", "dexdump.exe"):
                p = os.path.join(radice, "build-tools", v, nome)
                if os.path.isfile(p):
                    dexdump = dexdump or p
    basi = sorted(glob.glob(os.path.join(radice or "", "platforms", "android-*", "data", "api-versions.xml")),
                  key=lambda p: numero(p.split("android-")[-1].split(os.sep)[0]))
    if not dexdump or not basi:
        if os.environ.get("GITHUB_ACTIONS") == "true":
            return fallisci("dexdump o api-versions.xml non trovati nell'SDK: il controllo non si può fare")
        print("::warning::controlla_api: dexdump o api-versions.xml non trovati nell'SDK, controllo saltato")
        return 0

    classi = leggi_api(basi[-1])

    @functools.lru_cache(maxsize=None)
    def da_quando(classe, firma, campo):
        """API da cui classe.firma esiste su Android (None se Android non l'ha)."""
        info = classi.get(classe)
        if info is None:
            return None
        cs, metodi, campi, padri = info
        tab = campi if campo else metodi
        if firma in tab:
            return max(cs, tab[firma])
        if not campo and classe in ("java/lang/StringBuilder", "java/lang/StringBuffer") and firma in EREDITATI_DA_ASB:
            return cs
        if firma.startswith("<init>"):
            return None          # i costruttori non si ereditano
        migliore = None
        for padre, legame in padri:
            s = da_quando(padre, firma, campo)
            if s is not None:
                s = max(s, legame, cs)
                migliore = s if migliore is None else min(migliore, s)
        return migliore

    app = {}                                     # classi dell'APK: [super, interfacce, metodi, campi]
    membri = collections.defaultdict(set)        # (proprietario, firma, campo) -> chi lo usa
    tipi = collections.defaultdict(set)          # classe java/javax -> chi la usa come tipo
    letti = istruzioni = 0
    with tempfile.TemporaryDirectory() as cartella, zipfile.ZipFile(apk) as z:
        for nome_dex in z.namelist():
            if not re.fullmatch(r"classes\d*\.dex", nome_dex):
                continue
            dex = z.extract(nome_dex, cartella)
            errori = os.path.join(cartella, "errori.txt")
            with open(errori, "w") as e:
                proc = subprocess.Popen([dexdump, "-d", dex], stdout=subprocess.PIPE, stderr=e,
                                        text=True, encoding="utf-8", errors="replace")
                attuale, classe, sezione, nome_m = "?", None, None, None
                for riga in proc.stdout:
                    if "|" in riga:
                        if "|[" in riga:
                            m = METODO.search(riga)
                            if m:
                                attuale = m.group(1)
                            continue
                        if attuale.startswith("j$."):
                            continue
                        if "invoke-" in riga:
                            m = INVOCA.search(riga)
                            if m:
                                istruzioni += 1
                                proprietario, nome_inv, descrittore = m.groups()
                                if proprietario.startswith(PIATTAFORMA):
                                    continue
                                chi = membri[(proprietario, nome_inv + descrittore, False)]
                                if len(chi) < 6:
                                    chi.add(attuale)
                            continue
                        if "get" in riga or "put" in riga:
                            m = CAMPO.search(riga)
                            if m:
                                if not m.group(1).startswith(PIATTAFORMA):
                                    chi = membri[(m.group(1), m.group(2), True)]
                                    if len(chi) < 6:
                                        chi.add(attuale)
                                continue
                        if not any(x in riga for x in ("-instance", "check-cast", "instance-of", "const-class", "-array")):
                            continue
                        m = TIPO_ISTR.search(riga)
                        if m and m.group(1).startswith(JAVA + ("jdk/",)):
                            chi = tipi[m.group(1)]
                            if len(chi) < 6:
                                chi.add(attuale)
                        continue
                    m = CLASSE.match(riga)
                    if m:
                        classe, sezione, nome_m = m.group(1), None, None
                        app[classe] = [None, [], set(), set()]
                        continue
                    if classe is None:
                        continue
                    m = SUPER.match(riga)
                    if m:
                        app[classe][0] = m.group(1)
                        continue
                    m = SEZIONE.match(riga)
                    if m:
                        sezione = m.group(1)
                        continue
                    if sezione == "Interfaces":
                        m = INTERFACCIA.match(riga)
                        if m:
                            app[classe][1].append(m.group(1))
                        continue
                    m = NOME.match(riga)
                    if m:
                        nome_m = m.group(1)
                        continue
                    m = TIPO.match(riga)
                    if m and nome_m is not None:
                        if sezione and sezione.endswith("fields"):
                            app[classe][3].add(nome_m)
                        else:
                            app[classe][2].add(nome_m + m.group(1))
                        nome_m = None
                if proc.wait() != 0:
                    return fallisci(f"dexdump non riesce a leggere {nome_dex} (uscita {proc.returncode}): "
                                    + open(errori, encoding="utf-8", errors="replace").read()[:300])
            letti += 1
    if letti == 0 or istruzioni == 0:
        return fallisci(f"nell'APK non c'è codice da controllare ({letti} dex, {istruzioni} chiamate lette)")

    def eredita(classe, firma, campo):
        """(classi java/javax/jdk da cui una classe dell'APK può ereditare il membro, True se tra gli antenati c'è anche
        Android); None se il membro lo definisce l'APK stesso."""
        catena, c = [], classe
        while c in app:
            sup, interfacce, metodi, campi = app[c]
            if firma in (campi if campo else metodi):
                return None
            catena.append(c)
            c = sup
        candidati, android = [], False

        def antenato(x):
            nonlocal android
            if x and x.startswith(JAVA + ("jdk/",)):
                candidati.append(x)
            elif x:
                android = True
        antenato(c)
        coda, visti = [i for k in catena for i in app[k][1]], set()
        while coda:
            i = coda.pop()
            if i in visti:
                continue
            visti.add(i)
            if i in app:
                if firma in (app[i][3] if campo else app[i][2]):
                    return None
                coda += app[i][1]
            else:
                antenato(i)
        return candidati, android

    trovate = collections.defaultdict(set)   # (da quando, nome) -> chi
    jdk = collections.defaultdict(set)       # nome -> chi (Android non ce l'ha)
    for (proprietario, firma, campo), chi in membri.items():
        android = False
        if proprietario in app:
            if firma.startswith("<init>"):
                continue
            ereditato = eredita(proprietario, firma, campo)
            if not ereditato or not ereditato[0]:
                continue
            candidati, android = ereditato
        elif proprietario.startswith(JAVA + ("jdk/",)):
            candidati = [proprietario]
        else:
            continue
        valori = [s for s in (da_quando(c, firma, campo) for c in candidati) if s is not None]
        nome = punto(candidati[0]) + "." + firma.split("(")[0]
        if proprietario in app:
            nome += f" (tramite {punto(proprietario)})"
        if not valori:
            if not android:      # con un antenato di Android il membro può venire da lì: lo guarda lint
                jdk[nome] |= chi
            continue
        s = min(valori)
        if s > minimo and not sicuro(punto(candidati[0]) + "." + firma.split("(")[0]):
            trovate[(s, nome)] |= chi
    for classe, chi in tipi.items():
        if classe in app:
            continue
        info = classi.get(classe)
        if info is None:
            jdk[punto(classe) + " (classe)"] |= chi
        elif info[0] > minimo and not sicuro(punto(classe)):
            trovate[(info[0], punto(classe) + " (classe)")] |= chi

    gravi = {n: c for n, c in jdk.items() if any(x.startswith(RISCHIO_JDK) for x in c)}
    print(f"controlla_api: {letti} dex, {istruzioni} chiamate, {len(membri)} membri e {len(tipi)} tipi java/javax "
          f"controllati per API {minimo:g} ({os.path.basename(apk)})")
    lievi = {n: c for n, c in jdk.items() if n not in gravi}
    rhino = {n for n, c in lievi.items() if all(x.startswith(RHINO_SPENTO) for x in c)}
    if rhino:
        print(f"controlla_api: {len(rhino)} riferimenti a Java che Android non ha, tutti da parti di Rhino che NewPipe "
              "non usa (ottimizzatore, motore javax.script, JavaToJSONConverters)")
    altri = {n: c for n, c in lievi.items() if n not in rhino}
    if altri:
        print(f"::warning::controlla_api: {len(altri)} riferimenti a Java che Android non ha, da librerie: di solito codice "
              "che non si raggiunge (strumenti di debug). Se uno serve davvero, l'app si chiude su ogni telefono.")
        for n, c in sorted(altri.items())[:12]:
            print(f"  {n}  <- " + "; ".join(sorted(c)[:2]))
    if not trovate and not gravi:
        print("controlla_api: nessun riferimento a Java più nuovo dei telefoni supportati")
        return 0
    print(f"::error::controlla_api: l'APK usa funzioni di Java che mancano sui telefoni con API {minimo:g}: lì l'app si "
          "chiuderebbe (NoSuchMethodError, NoClassDefFoundError). Rimedi: libreria di compatibilità "
          "(desugar_jdk_libs_nio), codice che non le usa, o controllo della versione e voce in SICURE.")
    for (s, nome), chi in sorted(trovate.items(), key=lambda kv: (-kv[0][0], kv[0][1])):
        print(f"  API {s:g}  {nome}  <- " + "; ".join(sorted(chi)[:4]))
    for nome, chi in sorted(gravi.items()):
        print(f"  mai su Android  {nome}  <- " + "; ".join(sorted(chi)[:4]))
    return 1


if __name__ == "__main__":
    sys.exit(main())
