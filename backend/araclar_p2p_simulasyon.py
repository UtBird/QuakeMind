"""P2P telefon benzetimi: Android hazir olmadan sunucunun P2P tarafini sinar.

Ne yapar
--------
N telefon bir alanda rastgele yurur. Bazilari SOS ya da ihbar uretir (zarf,
`p2p_zarf.zarf_olustur`: gercek imza ve sifreleme). Birbirine yakin iki telefon
karsilasinca zarflarini paylasir (sozlesme §4: dogrula, tekrari ayir, ttl'i
azalt, kid basina sinir). Laptopun erisim noktasi menzilindeki telefon "kopru"
olur ve tasidigi zarflari `POST /api/p2p/aktar` ile teslim eder. Sonunda
sunucunun `GET /api/p2p/olcum` sonucu ve benzetimin kendi sayimlari yazilir.

Bu bir BENZETIMDIR (kanit etiketi [T]/benzetim): telefonlarin hareketi, menzil
ve karsilasma modeli varsayimdir; sahadaki teslim oranini OLCMEZ. Olctugu sey
sunucu tarafidir: imza/sifre dogrulamasi, araclar arasi tekrar ayiklama, atlama
kaydi, toplu aktarim suresi.

Kullanim
--------
Sunucusuz (gecici veritabani ve anahtarlarla, ayni surecte):
    python araclar_p2p_simulasyon.py --yerel --telefon 60 --sos 20 --tur 300

Calisan laptop sunucusuna karsi (alici anahtari sunucudan okunur; kopru
telefonlar bu hesapla teslim eder, sifre ortam degiskeninden):
    set QM_SIM_SIFRE=...
    python araclar_p2p_simulasyon.py --sunucu https://192.168.137.1:8443 \
        --ca veri/tls/yerel_ca.crt --eposta sim@ornek.local

Gercek sunucuda SOS kayitlari GERCEK kayit olarak acilir (metinleri
"[BENZETIM]" ile baslar). Gosterim veritabaninda calistirmayin; tatbikat
veritabani kullanin.
"""
from __future__ import annotations

import argparse
import json
import math
import os
import random
import sys
import tempfile
import time
from collections import defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import p2p_zarf  # noqa: E402

KID_SAATLIK_SINIR = 20  # sozlesme §4.5


class Telefon:
    def __init__(self, no: int, x: float, y: float):
        self.no = no
        self.x, self.y = x, y
        self.ozel = p2p_zarf.anahtar_uret()
        self.sira = 0
        self.zarflar: dict[str, dict] = {}  # mid -> zarf (en buyuk ttl)
        self.kid_sayaci: dict[str, int] = defaultdict(int)
        self.teslim_edilen: set[str] = set()

    def yuru(self, adim_m: float, alan_m: float, rnd: random.Random):
        a = rnd.uniform(0, 2 * math.pi)
        self.x = min(alan_m, max(0.0, self.x + adim_m * math.cos(a)))
        self.y = min(alan_m, max(0.0, self.y + adim_m * math.sin(a)))

    def al(self, z: dict) -> bool:
        """Sozlesme §4: dogrula, tekrari ayir, kid basina sinir."""
        if z["mid"] in self.zarflar:
            if z["ttl"] > self.zarflar[z["mid"]]["ttl"]:
                self.zarflar[z["mid"]] = z
            return False
        try:
            p2p_zarf.zarf_dogrula(z)
        except p2p_zarf.ZarfHatasi:
            return False
        kid = z["mid"].split(".")[0]
        if self.kid_sayaci[kid] >= KID_SAATLIK_SINIR:
            return False
        self.kid_sayaci[kid] += 1
        self.zarflar[z["mid"]] = z
        return True


def _yuk(tur: str, t: Telefon, rnd: random.Random, merkez_lat: float, merkez_lon: float, alan_m: float) -> dict:
    lat = merkez_lat + (t.y - alan_m / 2) / 111_320
    lon = merkez_lon + (t.x - alan_m / 2) / (111_320 * math.cos(math.radians(merkez_lat)))
    simdi = int(time.time() * 1000)
    if tur == "sos":
        return {"lat": round(lat, 6), "lon": round(lon, 6), "konumZamani": simdi, "konumDogrulukM": 15,
                "oncelik": rnd.choice(["kritik", "yuksek", "orta"]), "kisiSayisi": rnd.randint(1, 6),
                "metin": f"[BENZETIM] telefon {t.no}", "durumSecildi": True}
    return {"tur": "ihtiyac", "lat": round(lat, 6), "lon": round(lon, 6), "konumZamani": simdi,
            "ihtiyaclar": rnd.sample(["su", "gida", "barinma", "isinma", "ilac"], 2), "kisiSayisi": rnd.randint(1, 8)}


# ---- sunucu baglantisi ------------------------------------------------------

class YerelSunucu:
    """Ayni surecte FastAPI + gecici veritabani + gecici anahtarlar."""

    def __init__(self):
        gecici = Path(tempfile.mkdtemp(prefix="qm_p2p_sim_"))
        os.environ["QUAKEMIND_SQLITE"] = str(gecici / "sim.sqlite3")
        os.environ["QUAKEMIND_P2P_DIZINI"] = str(gecici / "p2p")
        import depo as depo_paketi
        import kimlik
        import p2p_anahtar
        from fastapi import FastAPI
        from fastapi.testclient import TestClient

        # uclar.ihbar ilk ice aktarilirken cekirdek yuklenir (~15 sn). Gercek
        # sunucuda bu acilista olur; olcume girmesin diye burada onceden.
        from uclar import ihbar, p2p, sozlesme  # noqa: F401

        depo_paketi._depo = None
        depo_paketi.depo_ac()
        p2p_anahtar.uret("alici", "sim-1")
        p2p_anahtar.uret("duyuru", "sim-d1")
        u = FastAPI()
        u.include_router(p2p.yonlendirici)
        u.include_router(sozlesme.yonlendirici)
        self.c = TestClient(u)
        self._kimlik, self._depo = kimlik, depo_paketi.aktif_depo()
        self.dizin = gecici
        self._kopruler: dict[int, dict] = {}
        self._koord: dict | None = None

    def _jeton(self, eposta: str, rol: str = "afetzede") -> dict:
        k = self._kimlik.kullanici_kaydet(eposta, eposta, "Benzetim-" + os.urandom(6).hex())
        if rol != "afetzede":
            self._depo.rol_ata(k["id"], rol)
        return {"Authorization": f"Bearer {self._kimlik.erisim_jetonu_uret(self._depo.kullanici_id(k['id']))}"}

    def kopru_basliklari(self, no: int) -> dict:
        # Her kopru telefon ayri hesap (gercekte her telefon kendi oturumuyla teslim eder).
        if no not in self._kopruler:
            self._kopruler[no] = self._jeton(f"kopru-{no}@benzetim.local")
        return self._kopruler[no]

    def olcum(self) -> dict:
        if self._koord is None:
            self._koord = self._jeton("koord@benzetim.local", "koordinator")
        return self.c.get("/api/p2p/olcum", headers=self._koord).json()

    def get(self, yol, basliklar=None):
        return self.c.get(yol, headers=basliklar)

    def post(self, yol, govde, basliklar):
        return self.c.post(yol, json=govde, headers=basliklar)


class UzakSunucu:
    def __init__(self, url: str, ca: str | None, eposta: str):
        import httpx

        sifre = os.environ.get("QM_SIM_SIFRE")
        if not sifre:
            sys.exit("QM_SIM_SIFRE ortam degiskeni yok (kopru hesabinin sifresi; komut satirina yazilmaz).")
        self.c = httpx.Client(base_url=url.rstrip("/"), verify=ca if ca else True, timeout=30)
        y = self.c.post("/api/oturum/giris", json={"eposta": eposta, "sifre": sifre})
        if y.status_code != 200:
            sys.exit(f"Giris basarisiz: HTTP {y.status_code} {y.text[:200]}")
        self._baslik = {"Authorization": f"Bearer {y.json()['erisimJetonu']}"}

    def kopru_basliklari(self, no: int) -> dict:
        return self._baslik  # gercek sunucuda tek hesap butun kopruleri temsil eder

    def get(self, yol, basliklar=None):
        return self.c.get(yol, headers=basliklar or self._baslik)

    def olcum(self) -> dict:
        y = self.get("/api/p2p/olcum")
        return y.json() if y.status_code == 200 else {"hata": f"HTTP {y.status_code} (olcum koordinator ister)"}

    def post(self, yol, govde, basliklar):
        return self.c.post(yol, json=govde, headers=basliklar)


# ---- benzetim ---------------------------------------------------------------

def calistir(a, sunucu) -> dict:
    rnd = random.Random(a.tohum)
    anahtarlar = sunucu.get("/api/p2p/anahtarlar").json()
    if not anahtarlar.get("alici"):
        sys.exit("Sunucuda alici anahtari yok: python araclar_p2p_anahtar.py uret")
    alici = anahtarlar["alici"][0]
    alici_acik = p2p_zarf.noktadan(p2p_zarf.b64d(alici["acik"]))

    telefonlar = [Telefon(i, rnd.uniform(0, a.alan), rnd.uniform(0, a.alan)) for i in range(a.telefon)]
    laptop = (a.alan / 2, a.alan / 2)
    ureticiler = rnd.sample(telefonlar, min(a.sos + a.ihbar, len(telefonlar)))
    uretilen: dict[str, int] = {}  # mid -> uretildigi tur
    for i, t in enumerate(ureticiler):
        tur = "sos" if i < a.sos else "ihbar"
        t.sira += 1
        z = p2p_zarf.zarf_olustur(t.ozel, t.sira, tur, _yuk(tur, t, rnd, a.lat, a.lon, a.alan),
                                  alici_acik, alici["id"], ilk_ttl=a.ttl)
        t.al(z)
        uretilen[z["mid"]] = 0

    teslim_turu: dict[str, int] = {}
    sonuc_sayaci: dict[str, int] = defaultdict(int)
    aktarim_sureleri: list[float] = []
    istek = 0
    for tur in range(1, a.tur + 1):
        for t in telefonlar:
            t.yuru(a.adim, a.alan, rnd)
        # Karsilasmalar: menzildeki ciftler (izgara ile, O(n) yakini).
        izgara: dict[tuple[int, int], list[Telefon]] = defaultdict(list)
        for t in telefonlar:
            izgara[(int(t.x // a.menzil), int(t.y // a.menzil))].append(t)
        for (gx, gy), hucre in izgara.items():
            komsular = [k for dx in (-1, 0, 1) for dy in (-1, 0, 1) for k in izgara.get((gx + dx, gy + dy), [])]
            for t in hucre:
                for k in komsular:
                    if k.no <= t.no or math.hypot(t.x - k.x, t.y - k.y) > a.menzil:
                        continue
                    for x, y in ((t, k), (k, t)):
                        for z in list(x.zarflar.values()):
                            if z["ttl"] > 0:
                                y.al({**z, "ttl": z["ttl"] - 1})
        # Kopruler: laptop menzilindekiler teslim eder (50'lik paketler).
        for t in telefonlar:
            if math.hypot(t.x - laptop[0], t.y - laptop[1]) > a.ap_menzil:
                continue
            bekleyen = [z for m, z in t.zarflar.items() if m not in t.teslim_edilen]
            for i in range(0, len(bekleyen), 50):
                paket = bekleyen[i:i + 50]
                basliklar = sunucu.kopru_basliklari(t.no)  # hesap acma (bcrypt) sureye girmesin
                bas = time.perf_counter()
                y = sunucu.post("/api/p2p/aktar", {"zarflar": paket}, basliklar)
                aktarim_sureleri.append((time.perf_counter() - bas) * 1000)
                istek += 1
                if y.status_code != 200:
                    sonuc_sayaci[f"http-{y.status_code}"] += len(paket)
                    continue
                for z, s in zip(paket, y.json()["sonuclar"]):
                    sonuc_sayaci[f"{s['sonuc']}:{s.get('neden') or '-'}"] += 1
                    if s["sonuc"] == "kabul":
                        t.teslim_edilen.add(z["mid"])
                        teslim_turu.setdefault(z["mid"], tur)

    sureler = sorted(aktarim_sureleri)
    olcum = sunucu.olcum()
    return {
        "etiket": "BENZETIM (hareket ve menzil varsayim; saha teslim orani degildir)",
        "ayar": {k: getattr(a, k) for k in ("telefon", "sos", "ihbar", "tur", "alan", "menzil", "ap_menzil", "adim",
                                            "ttl", "tohum")},
        "uretilen": len(uretilen),
        "teslimEdilen": len(teslim_turu),
        "teslimOrani": round(len(teslim_turu) / len(uretilen), 3) if uretilen else None,
        "teslimTuru": {"p50": _yuzdelik(sorted(teslim_turu.values()), 0.5),
                       "p90": _yuzdelik(sorted(teslim_turu.values()), 0.9)},
        "aktarimIstegi": istek,
        # Istek basina (en cok 50 zarf), sunucu + TestClient/ag. Ilk istek soguk baslangictir.
        "aktarimMs": {"p50": _yuzdelik(sureler, 0.5), "p90": _yuzdelik(sureler, 0.9),
                      "en": round(sureler[-1], 1) if sureler else None},
        "aktarilanZarf": sum(sonuc_sayaci.values()),
        "sunucuSonuclari": dict(sonuc_sayaci),
        "sunucuOlcumu": olcum,
    }


def _yuzdelik(l: list, oran: float):
    if not l:
        return None
    v = l[min(len(l) - 1, int(oran * len(l)))]
    return round(v, 1) if isinstance(v, float) else v


def main(argv=None) -> int:
    p = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    kaynak = p.add_mutually_exclusive_group(required=True)
    kaynak.add_argument("--yerel", action="store_true", help="ayni surecte gecici sunucu")
    kaynak.add_argument("--sunucu", help="calisan sunucunun adresi (https://ip:8443)")
    p.add_argument("--ca", help="yerel CA sertifikasi (HTTPS dogrulamasi)")
    p.add_argument("--eposta", help="--sunucu ile: kopru hesabinin e-postasi (sifre QM_SIM_SIFRE)")
    p.add_argument("--telefon", type=int, default=60)
    p.add_argument("--sos", type=int, default=15)
    p.add_argument("--ihbar", type=int, default=5)
    p.add_argument("--tur", type=int, default=240, help="benzetim adimi (1 adim ~ 1 dakika varsayimi)")
    p.add_argument("--alan", type=float, default=1500.0, help="kare alanin kenari, m")
    p.add_argument("--menzil", type=float, default=40.0, help="telefon-telefon menzili, m")
    p.add_argument("--ap-menzil", type=float, default=80.0, help="laptop erisim noktasi menzili, m")
    p.add_argument("--adim", type=float, default=40.0, help="adim basina yurume, m")
    p.add_argument("--ttl", type=int, default=8)
    p.add_argument("--tohum", type=int, default=7)
    p.add_argument("--lat", type=float, default=36.2021)
    p.add_argument("--lon", type=float, default=36.1612)
    a = p.parse_args(argv)
    if a.telefon < 2 or a.sos + a.ihbar > a.telefon or not (1 <= a.ttl <= p2p_zarf.EN_COK_TTL):
        p.error("telefon >= 2, sos+ihbar <= telefon, 1 <= ttl <= 16")
    if a.sunucu and not a.eposta:
        p.error("--sunucu ile --eposta gerekli")
    sunucu = YerelSunucu() if a.yerel else UzakSunucu(a.sunucu, a.ca, a.eposta)
    print(json.dumps(calistir(a, sunucu), ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
