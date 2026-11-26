"""Controllo di NewPipe Extractor (compito 25), usato dall'azione "Controllo librerie" su GitHub.

Legge la versione in gradle/libs.versions.toml, chiede a GitHub l'ultima uscita di TeamNewPipe/NewPipeExtractor
e, se e' piu' nuova, aggiorna il file. Scrive in $GITHUB_OUTPUT:
  nuova=v0.25.0      (vuoto se non c'e' niente da aggiornare)
  prossima=0.3.1     (la versione di Fonoteca da pubblicare: ultima etichetta + 1)

Uso a mano:  python scripts/aggiorna_librerie.py --prova   (dice cosa farebbe, non cambia nulla)
Solo libreria standard: gira su qualunque macchina con Python 3.
"""
import json
import os
import re
import subprocess
import sys
import urllib.request
from pathlib import Path

RADICE = Path(__file__).resolve().parent.parent
TOML = RADICE / "gradle" / "libs.versions.toml"
CHIAVE = "newpipeExtractor"


def numeri(v: str) -> tuple:
    return tuple(int(x) for x in re.findall(r"\d+", v.split("-")[0])[:3])


def ultima_newpipe() -> str:
    richiesta = urllib.request.Request(
        "https://api.github.com/repos/TeamNewPipe/NewPipeExtractor/releases/latest",
        headers={"Accept": "application/vnd.github+json", "User-Agent": "fonoteca-controllo-librerie"},
    )
    token = os.environ.get("GH_TOKEN")
    if token:
        richiesta.add_header("Authorization", f"Bearer {token}")
    with urllib.request.urlopen(richiesta, timeout=30) as r:
        return json.load(r)["tag_name"]


def versione_attuale(testo: str) -> str:
    m = re.search(rf'^{CHIAVE}\s*=\s*"([^"]+)"', testo, re.M)
    if not m:
        sys.exit(f"{CHIAVE} non trovato in {TOML}")
    return m.group(1)


def prossima_versione() -> str:
    """Ultima etichetta vX.Y.Z del repository, con la terza cifra + 1 (0.2.0 se non ce ne sono)."""
    try:
        etichette = subprocess.run(["git", "tag", "-l", "v*"], cwd=RADICE, capture_output=True, text=True, check=True).stdout.split()
    except (OSError, subprocess.CalledProcessError):
        etichette = []
    valide = sorted((numeri(e) for e in etichette if re.fullmatch(r"v\d+\.\d+\.\d+", e)), reverse=True)
    if not valide:
        return "0.2.0"
    ma, mi, pa = valide[0]
    return f"{ma}.{mi}.{pa + 1}"


def scrivi_uscita(**valori):
    destinazione = os.environ.get("GITHUB_OUTPUT")
    righe = "".join(f"{k}={v}\n" for k, v in valori.items())
    if destinazione:
        with open(destinazione, "a", encoding="utf-8") as f:
            f.write(righe)
    print(righe, end="")


def main():
    prova = "--prova" in sys.argv
    testo = TOML.read_text(encoding="utf-8")
    attuale = versione_attuale(testo)
    ultima = ultima_newpipe()
    print(f"NewPipe Extractor: in uso {attuale}, ultima {ultima}")
    if numeri(ultima) <= numeri(attuale):
        print("Niente da aggiornare.")
        scrivi_uscita(nuova="", prossima="")
        return
    if not prova:
        TOML.write_text(re.sub(rf'^({CHIAVE}\s*=\s*)"[^"]+"', rf'\g<1>"{ultima}"', testo, count=1, flags=re.M), encoding="utf-8")
        print(f"Aggiornato {TOML.name}: {attuale} -> {ultima}")
    else:
        print(f"(prova) aggiornerei {attuale} -> {ultima}")
    scrivi_uscita(nuova=ultima, prossima=prossima_versione())


if __name__ == "__main__":
    main()
