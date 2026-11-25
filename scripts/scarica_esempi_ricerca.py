"""Scarica le risposte vere di YouTube Music per la batteria di ricerche di prova (test senza rete del modulo sorgenti).

Uso:  python scripts/scarica_esempi_ricerca.py
Salva in sorgenti/src/test/resources/ricerca/<ricerca>__<tipo>.json  (tipo: misto, brani, album, artisti, playlist).
Rilanciarlo quando YouTube Music cambia il formato delle risposte, poi rifare i test.
"""
import json
import pathlib
import urllib.request
from datetime import date, timedelta

RICERCHE = ["salmo", "ho paura di uscire", "flop", "midnite", "90min", "salmmo", "ho paura di uscire salmo", "lucio dalla"]
FILTRI = {
    "misto": None,
    "brani": "EgWKAQIIAWoMEA4QChADEAQQCRAF",
    "album": "EgWKAQIYAWoMEA4QChADEAQQCRAF",
    "artisti": "EgWKAQIgAWoMEA4QChADEAQQCRAF",
    "playlist": "EgWKAQIoAWoMEA4QChADEAQQCRAF",
}
VERSIONE = "1." + (date.today() - timedelta(days=1)).strftime("%Y%m%d") + ".01.00"
CARTELLA = pathlib.Path(__file__).resolve().parent.parent / "sorgenti" / "src" / "test" / "resources" / "ricerca"


def cerca(testo, params):
    corpo = {"context": {"client": {"clientName": "WEB_REMIX", "clientVersion": VERSIONE, "hl": "it", "gl": "IT"}}, "query": testo}
    if params:
        corpo["params"] = params
    req = urllib.request.Request(
        "https://music.youtube.com/youtubei/v1/search?prettyPrint=false",
        data=json.dumps(corpo).encode(),
        headers={"Content-Type": "application/json", "Origin": "https://music.youtube.com",
                 "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"},
    )
    return urllib.request.urlopen(req, timeout=20).read()


def main():
    CARTELLA.mkdir(parents=True, exist_ok=True)
    for r in RICERCHE:
        for tipo, params in FILTRI.items():
            nome = CARTELLA / f"{r.replace(' ', '_')}__{tipo}.json"
            nome.write_bytes(cerca(r, params))
            print(nome.name, nome.stat().st_size)


if __name__ == "__main__":
    main()
