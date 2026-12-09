"""Veritabani yedegi (O-6): laptop arizalanirsa o gune kadarki SOS'lar kaybolmasin.

Sunucu calisirken guvenle kopyalar: SQLite'in cevrimici yedek API'si
(`sqlite3.Connection.backup`) tutarli bir anlik goruntu alir; WAL kipinde dosyayi
elle kopyalamak (yalniz .sqlite3) son yazilanlari kacirabilir ya da bozuk kopya
verebilir. Her yedek `PRAGMA quick_check` ile denetlenir; bozuksa silinir ve
hata doner. En yeni N yedek tutulur.

    python araclar_yedek.py E:/quakemind-yedek               # bir kez
    python araclar_yedek.py E:/quakemind-yedek --her 10      # 10 dakikada bir, Ctrl+C ile durur
    python araclar_yedek.py E:/quakemind-yedek --tut 48      # en yeni 48 yedek (varsayilan 24)
    python araclar_yedek.py --geri-yukle E:/quakemind-yedek/quakemind-20261209-140512-345.sqlite3

Yedek, hesaplarin sifre ozetlerini ve SOS kayitlarini (konum, not) icerir: kisisel
veridir. USB bellek gosterimden sonra silinir ya da kilitli yerde tutulur. P2P ve
TLS ozel anahtarlari yedege GIRMEZ (veri/p2p, veri/tls; onlar `araclar_p2p_anahtar.py
disari` ile ayrica ve bilerek tasinir).

Geri yukleme sunucu KAPALIYKEN yapilir; mevcut veritabani once
`<ad>.geri-yukleme-oncesi-<zaman>` adiyla kenara alinir, silinmez.
"""
from __future__ import annotations

import argparse
import os
import re
import shutil
import sqlite3
import sys
import time
from pathlib import Path

BURASI = Path(__file__).resolve().parent
_AD = re.compile(r"^quakemind-\d{8}-\d{6}-\d{3}\.sqlite3$")


def _uri(yol: Path) -> str:
    """Yoldaki '#', '?', '%' URI'yi bozmasin."""
    from urllib.parse import quote

    return quote(yol.resolve().as_posix(), safe="/:")


def veritabani_yolu() -> Path:
    return Path(os.environ.get("QUAKEMIND_SQLITE", str(BURASI / "veri" / "quakemind.sqlite3")))


def yedekle(hedef_dizin: Path, kaynak: Path | None = None, tut: int = 24) -> dict:
    kaynak = kaynak or veritabani_yolu()
    if not kaynak.exists():
        raise FileNotFoundError(f"Veritabani yok: {kaynak}")
    hedef_dizin.mkdir(parents=True, exist_ok=True)
    simdi = time.time()
    ad = time.strftime("quakemind-%Y%m%d-%H%M%S", time.localtime(simdi)) + f"-{int(simdi * 1000) % 1000:03d}.sqlite3"
    hedef = hedef_dizin / ad
    gecici = hedef.with_suffix(".yaziliyor")
    bas = time.perf_counter()
    # Salt okunur kaynak baglantisi: sunucunun yazmasini engellemez (WAL).
    kaynak_b = sqlite3.connect(f"file:{_uri(kaynak)}?mode=ro", uri=True, timeout=30)
    hedef_b = sqlite3.connect(str(gecici))
    try:
        # Sayfa parcalari halinde: buyuk veritabaninda yazicilari uzun bekletmez.
        kaynak_b.backup(hedef_b, pages=4096, sleep=0.005)
        # Kopya tek dosya olsun: WAL kipinde kalirsa yaninda -wal/-shm ister ve
        # USB'den salt okunur acilamaz.
        hedef_b.execute("PRAGMA journal_mode=DELETE")
        sonuc = hedef_b.execute("PRAGMA quick_check").fetchone()[0]
        sos = hedef_b.execute("SELECT COUNT(*) FROM sos_cagrilari").fetchone()[0]
    finally:
        hedef_b.close()
        kaynak_b.close()
    if sonuc != "ok":
        gecici.unlink(missing_ok=True)
        raise RuntimeError(f"Yedek denetimden gecmedi: {sonuc}")
    gecici.replace(hedef)
    silinen = _eskileri_sil(hedef_dizin, tut)
    return {"yedek": str(hedef), "bayt": hedef.stat().st_size, "sosSayisi": sos,
            "sureSn": round(time.perf_counter() - bas, 2), "silinenEski": silinen}


def _eskileri_sil(dizin: Path, tut: int) -> int:
    yedekler = sorted(p for p in dizin.iterdir() if _AD.match(p.name))
    fazla = yedekler[:-tut] if tut > 0 else []
    for p in fazla:
        p.unlink(missing_ok=True)
    return len(fazla)


def geri_yukle(yedek: Path, hedef: Path | None = None) -> dict:
    hedef = hedef or veritabani_yolu()
    # immutable: yan dosya (-shm) yaratmadan, kilitsiz okur; yedek degismez.
    b = sqlite3.connect(f"file:{_uri(yedek)}?mode=ro&immutable=1", uri=True)
    try:
        sonuc = b.execute("PRAGMA quick_check").fetchone()[0]
    finally:
        b.close()
    if sonuc != "ok":
        raise RuntimeError(f"Yedek bozuk, geri yuklenmedi: {sonuc}")
    kenar = None
    if hedef.exists():
        kenar = hedef.with_name(f"{hedef.name}.geri-yukleme-oncesi-{time.strftime('%Y%m%d-%H%M%S')}")
        hedef.replace(kenar)
        for ek in ("-wal", "-shm"):
            yan = hedef.with_name(hedef.name + ek)
            if yan.exists():
                yan.replace(kenar.with_name(kenar.name + ek))
    shutil.copy2(yedek, hedef)
    return {"geriYuklenen": str(hedef), "kenaraAlinan": str(kenar) if kenar else None}


def main(argv=None) -> int:
    p = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    p.add_argument("hedef", nargs="?", help="yedek klasoru (USB bellek)")
    p.add_argument("--her", type=float, help="dakikada bir tekrarla")
    p.add_argument("--tut", type=int, default=24, help="tutulacak en yeni yedek sayisi")
    p.add_argument("--geri-yukle", metavar="YEDEK", help="yedekten geri yukle (sunucu kapaliyken)")
    a = p.parse_args(argv)

    if a.geri_yukle:
        print(geri_yukle(Path(a.geri_yukle)))
        return 0
    if not a.hedef:
        p.error("yedek klasoru gerekli")
    hedef = Path(a.hedef)
    if hedef.resolve() == veritabani_yolu().resolve().parent:
        p.error("yedek, veritabaniyla ayni klasore alinmaz (ayni disk arizasinda ikisi de gider)")
    while True:
        try:
            print(yedekle(hedef, tut=a.tut), flush=True)
        except (OSError, sqlite3.Error, RuntimeError) as e:
            print(f"YEDEK ALINAMADI: {e}", file=sys.stderr, flush=True)
            if not a.her:
                return 1
        if not a.her:
            return 0
        time.sleep(a.her * 60)


if __name__ == "__main__":
    raise SystemExit(main())
