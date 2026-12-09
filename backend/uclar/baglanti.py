"""Internetsiz calisma uclari: hazirlik durumu ve telefon baglanti bilgisi.

* `GET /api/internetsiz/hazirlik` (koordinasyon): kip acik mi, internetsiz
  calisma icin gereken dosyalarin denetimi ve bu surecte engellenen dis
  istekler. Ozellik matrisi ayri: `GET /api/internetsiz` (uclar/genel.py).
* `GET /api/baglanti` (koordinasyon): telefonlarin bu sunucuya baglanmasi icin
  adresler ve yerel CA parmak izi; konsol bunu QR kod olarak gosterir (G-16).

Ikisi de koordinasyona acik: sunucu adresleri ve hangi dosyanin eksik oldugu
afetzedeyi ilgilendirmez. `/api/hazir` ise oturumsuz kalir ve yalniz
`internetsiz: true/false` ekler.
"""

from __future__ import annotations

import json
import os
import time

from fastapi import APIRouter, Depends

import internetsiz
import internetsiz_hazirlik
import kimlik
import yerel_tls

yonlendirici = APIRouter(prefix="/api", tags=["internetsiz"])
KOORDINASYON = ("koordinator", "yonetici")
QR_TURU = "quakemind-sunucu"
QR_SURUMU = 1


@yonlendirici.get("/internetsiz/hazirlik")
def internetsiz_hazirlik_durumu(_kul: dict = Depends(kimlik.rol_gerektir(*KOORDINASYON))):
    kalemler = internetsiz_hazirlik.denetle()
    return {
        "kip": internetsiz.etkin(),
        "kalemler": kalemler,
        "ozet": internetsiz_hazirlik.ozet(kalemler),
        # O-5: konsol kendi saatiyle karsilastirir (ms).
        "sunucuSaati": round(time.time() * 1000),
        # API ve isci surecleri toplami (S-4); surec ayrintisi ayrica.
        "engellenenDisIstek": internetsiz.engellenenler(tum=True),
        "engellenenSurecler": internetsiz.engellenen_surecler(),
    }


def _yerel_ipler() -> list[str]:
    """Bu makinenin telefonlarin ulasabilecegi IPv4 adresleri (yerel_ag.py):
    butun arayuzler, etkin nokta araligi once. Sertifika da ayni listeden
    uretilir (araclar_yerel_sertifika.py --otomatik), bu yuzden etkin nokta
    IP'si artik sertifikanin disinda kalmaz (S-1)."""
    import yerel_ag

    return yerel_ag.yerel_ipler()


def _adresler(tls: dict) -> list[dict]:
    https = os.environ.get("QUAKEMIND_TLS", "0") == "1"
    port = os.environ.get("QUAKEMIND_PORT", "8443" if https else "8000")
    sema = "https" if https else "http"
    elle = [a.strip().rstrip("/") + "/" for a in os.environ.get("QUAKEMIND_YEREL_ADRES", "").split(",") if a.strip()]
    adresler = [{"adres": a, "kaynak": "QUAKEMIND_YEREL_ADRES"} for a in elle]
    sertifikadaki = set(tls.get("adlar") or [])
    for ip in _yerel_ipler():
        adresler.append({
            "adres": f"{sema}://{ip}:{port}/",
            "kaynak": "ağ arayüzü",
            # HTTPS'te telefon yalniz sertifikada yazan IP'ye baglanabilir.
            "sertifikadaVar": (ip in sertifikadaki) if https else None,
        })
    import yerel_ag

    ad = yerel_ag.mdns_adi()
    if ad:
        # N-5: IP degisirse (router) ad sabit kalir. Telefonda .local cozumu
        # Android surumune bagli; IP'ler once denenir.
        adresler.append({
            "adres": f"{sema}://{ad}:{port}/",
            "kaynak": "bilgisayar adı (mDNS)",
            "sertifikadaVar": (ad in sertifikadaki) if https else None,
        })
    return adresler


@yonlendirici.get("/baglanti")
def baglanti_bilgisi(_kul: dict = Depends(kimlik.rol_gerektir(*KOORDINASYON))):
    tls = yerel_tls.durum()
    adresler = _adresler(tls)
    https = os.environ.get("QUAKEMIND_TLS", "0") == "1"
    # Telefonun okuyacagi metin: kisa, surumlu, yalniz ihtiyac duydugu alanlar.
    # Parola ya da jeton TASIMAZ; QR'i goren biri yalniz sunucunun adresini ogrenir.
    uygun = [a["adres"] for a in adresler if a.get("sertifikadaVar") is not False]
    # QR en cok dort adres tasir; ad varsa son sirada mutlaka girsin.
    adli = [a["adres"] for a in adresler if a["kaynak"].startswith("bilgisayar adı") and a["adres"] in uygun][:1]
    uygun = [x for x in uygun if x not in adli][: 4 - len(adli)] + adli
    qr = None
    if uygun:
        qr = json.dumps(
            {"tur": QR_TURU, "s": QR_SURUMU, "adresler": uygun,
             "ca": tls["caParmakIzi"] if https else None},
            ensure_ascii=False, separators=(",", ":"),
        )
    uyarilar = []
    if not https:
        uyarilar.append("HTTPS kapalı: release uygulama bağlanamaz, yalnız debug sürüm bağlanır. "
                        "QUAKEMIND_TLS=1 ile başlatın (start.sh --internetsiz).")
    elif not tls["hazir"]:
        uyarilar.append("Sertifika yok ya da süresi dolmuş: python araclar_yerel_sertifika.py --ip <laptop IP>")
    if https and adresler and not uygun:
        uyarilar.append("Bu makinenin IP'si sertifikada yok. Sertifikayı bu IP ile yeniden üretin.")
    if not adresler:
        uyarilar.append("Yerel ağ adresi bulunamadı. Erişim noktasını açın ya da QUAKEMIND_YEREL_ADRES verin.")
    return {
        "kip": internetsiz.etkin(),
        "https": https,
        "adresler": adresler,
        "caParmakIzi": tls["caParmakIzi"] if https else None,
        "sertifikaBitis": tls["bitis"] if https else None,
        "qr": qr,
        "uyarilar": uyarilar,
    }
