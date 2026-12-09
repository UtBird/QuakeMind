"""Internetsiz il paketi -- G-22 (sunucu tarafi).

Telefon baglanti varken ilini secip bu paketi indirir ve cihazda saklar;
sonra internetsiz de toplanma alanlarini ve yakin hizmetleri gosterir.

* `GET /api/il-paketi/iller`: paketi olan iller (AFAD listesindeki 80 il).
* `GET /api/il-paketi/{kod}`: ilin AFAD toplanma alanlari + ilin kutusundaki
  OSM hizmet noktalari (hastane, saglik merkezi, eczane, itfaiye, polis) +
  kutuyla kesisen harita altligi bolgeleri. `surum` icerigin ozetidir:
  telefon elindeki surum ayniysa yeniden indirmez.

Hangi hizmet hangi ilin (S-14). Il sinir poligonu elimizde yok. Eskiden
ilin kutusundaki (dikdortgen) her hizmet pakete giriyordu; kutu komsu ilin
bir kismini da kapsadigi icin komsu ilin hastaneleri de geliyordu. Simdi
hizmet, kendisine EN YAKIN AFAD toplanma alaninin iline atanir. Yaklasiktir:
il sinirina cok yakin bir nokta yanlis ile dusebilir; `hizmetKapsami.yontem`
bunu yazar.

Kimlikler `/api/yakin-yerler` ile aynidir (`afad-<sira>`, OSM kimligi): cihazdaki
kayit ile sunucudan gelen ayni yeri gosterir. Hizmet verisi yalniz altligi
uretilmis bolgelerde vardir; disarida liste bos gelir ve `hizmetKapsami` bunu
soyler ("yok" degil "bilinmiyor").
"""

from __future__ import annotations

import hashlib
import json
import time
from functools import lru_cache
from typing import Optional

from fastapi import APIRouter, Depends, Header, HTTPException, Response
from fastapi.responses import JSONResponse

import cekirdek as ck
import kimlik
from uclar import yerler

yonlendirici = APIRouter(prefix="/api/il-paketi", tags=["il-paketi"])

_ASCII = str.maketrans({"Ç": "c", "Ğ": "g", "İ": "i", "I": "i", "Ö": "o", "Ş": "s", "Ü": "u",
                        "ç": "c", "ğ": "g", "ı": "i", "ö": "o", "ş": "s", "ü": "u", " ": "-"})
PAY_DERECE = 0.02  # il kutusunun kenar payi (~2 km): sinira yakin hastane disarida kalmasin


def _kod(il: str) -> str:
    return il.strip().translate(_ASCII).lower()


@lru_cache(maxsize=1)
def _iller() -> dict[str, dict]:
    """kod -> {ad, kayitlar:[(sira, ad, adres, lat, lon)]}. Sira, `yerler._afad`
    ile ayni: gecersiz koordinatli kayit ikisinde de atlanir."""
    yol = ck.ROAD_ROOT / "data" / "tum_turkiye_toplanma_alanlari.json"
    iller: dict[str, dict] = {}
    sira = 0
    for k in json.loads(yol.read_text(encoding="utf-8")):
        try:
            la, lo = float(k["enlem"]), float(k["boylam"])
        except (KeyError, TypeError, ValueError):
            continue
        il = (k.get("il") or "").strip()
        if il and il != "-":
            adres = " · ".join(
                yerler._tr_baslik(x) for x in (k.get("mahalle"), k.get("ilce"), k.get("il"))
                if x and x.strip() != "-"
            )
            d = iller.setdefault(_kod(il), {"ad": yerler._tr_baslik(il), "kayitlar": []})
            d["kayitlar"].append((sira, yerler._tr_baslik(k.get("toplanma_alani")), adres or None, la, lo))
        sira += 1
    return iller


@lru_cache(maxsize=1)
def _il_agaci():
    """Butun toplanma alanlari icin en yakin komsu agaci: (agac, il kodlari).
    Enlem/boylam duz koordinat olarak kullanilir; ayni enlem kusaginda
    'en yakin' karsilastirmasi icin yeterli (yaklasik, bkz. modul notu)."""
    import numpy as np
    from scipy.spatial import cKDTree

    noktalar, kodlar = [], []
    for kod, d in _iller().items():
        for _, _, _, la, lo in d["kayitlar"]:
            noktalar.append((lo * np.cos(np.radians(la)), la))
            kodlar.append(kod)
    return cKDTree(np.array(noktalar)), np.array(kodlar)


def _ildeki_hizmetler(kod: str, adaylar: list[dict]) -> list[dict]:
    if not adaylar:
        return []
    import numpy as np

    agac, kodlar = _il_agaci()
    xy = np.array([(y["lon"] * np.cos(np.radians(y["lat"])), y["lat"]) for y in adaylar])
    _, en_yakin = agac.query(xy)
    return [y for y, i in zip(adaylar, en_yakin) if kodlar[i] == kod]


@yonlendirici.get("/iller")
def il_listesi(_kul: dict = Depends(kimlik.kullanici)):
    iller = _iller()
    return {
        "iller": sorted(
            ({"kod": kod, "ad": d["ad"], "toplanmaSayisi": len(d["kayitlar"])} for kod, d in iller.items()),
            key=lambda x: x["kod"],
        ),
        "kaynak": "AFAD toplanma alanları listesi",
    }


def _kaynak_zamani() -> int:
    yollar = [ck.ROAD_ROOT / "data" / "tum_turkiye_toplanma_alanlari.json", yerler.ALTLIK / "hizmetler.json"]
    zamanlar = [y.stat().st_mtime for y in yollar if y.exists()]
    return round(max(zamanlar) * 1000) if zamanlar else round(time.time() * 1000)


@lru_cache(maxsize=96)
def _paket(kod: str) -> dict:
    d = _iller()[kod]
    kayitlar = d["kayitlar"]
    lats = [k[3] for k in kayitlar]
    lons = [k[4] for k in kayitlar]
    kutu = [min(lons) - PAY_DERECE, min(lats) - PAY_DERECE, max(lons) + PAY_DERECE, max(lats) + PAY_DERECE]
    w, s, e, n = kutu

    toplanma = [{"id": f"afad-{sira}", "ad": ad, "adres": adres, "lat": la, "lon": lo}
                for sira, ad, adres, la, lo in kayitlar]

    hizmetler, hizmet_kaynagi = [], None
    h = yerler._hizmetler()
    if h:
        veri = h[0]
        hizmet_kaynagi = veri.get("kaynak")
        kutudakiler = [y for y in veri["yerler"] if w <= y["lon"] <= e and s <= y["lat"] <= n]
        for y in _ildeki_hizmetler(kod, kutudakiler):
            hizmetler.append({"id": y["osm"], "tur": y["tur"], "ad": y.get("ad"), "lat": y["lat"], "lon": y["lon"]})

    def kesisir(b):
        bw, bs, be, bn = b["kutu"]
        return not (be < w or bw > e or bn < s or bs > n)

    bolgeler = [b["id"] for b in yerler._bolgeler() if kesisir(b)]
    icerik = {"toplanma": toplanma, "hizmetler": hizmetler}
    surum = hashlib.sha1(json.dumps(icerik, sort_keys=True, ensure_ascii=False).encode("utf-8")).hexdigest()[:16]
    return {
        "kod": kod,
        "il": d["ad"],
        "surum": surum,
        # Kaynak verinin tarihi (S-14): AFAD listesi ve hizmet dosyasinin en
        # yenisi. Eskiden paketin bellekte hesaplandigi an yaziliyordu.
        "uretildi": _kaynak_zamani(),
        "kutu": kutu,
        **icerik,
        "hizmetKapsami": {
            "bolgeler": bolgeler,
            "yontem": "Hizmet, en yakın AFAD toplanma alanının iline atanır (il sınırı verisi yok; "
                      "sınıra çok yakın bir nokta komşu ile düşebilir).",
            "not": None if bolgeler else
            "Bu ilde hizmet noktası verisi üretilmedi; liste boş olması orada hastane olmadığı anlamına gelmez.",
        },
        "kaynaklar": {"toplanma": "AFAD toplanma alanları listesi", "hizmet": hizmet_kaynagi},
        "uyari": "Kayıttır: yerin şu an açık ya da güvenli olduğunu söylemez.",
    }


@yonlendirici.get("/{kod}")
def il_paketi(
    kod: str,
    if_none_match: Optional[str] = Header(default=None),
    _kul: dict = Depends(kimlik.kullanici),
):
    """`ETag` paketin surumudur. Telefon elindeki surumu `If-None-Match` ile
    gonderirse ve degismediyse 304 doner (govde yok; zayif baglantida tasarruf)."""
    kod = kod.strip().lower()
    if kod not in _iller():
        raise HTTPException(status_code=404, detail="Bu il için paket yok. Liste: /api/il-paketi/iller")
    paket = _paket(kod)
    etiket = f'"{paket["surum"]}"'
    if if_none_match and etiket in [x.strip() for x in if_none_match.split(",")]:
        return Response(status_code=304, headers={"ETag": etiket})
    return JSONResponse(paket, headers={"ETag": etiket, "Cache-Control": "private, no-cache"})
