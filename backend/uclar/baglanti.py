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

import ipaddress
import json
import os
import socket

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
        # Yalniz API sureci; analiz ve metin iscileri kendi sayaclarini tutar.
        "engellenenDisIstek": internetsiz.engellenenler(),
    }


def _yerel_ipler() -> list[str]:
    """Bu makinenin yerel agdaki IPv4 adresleri (geri donus haric).

    Internet olmadan da calisir: makine adinin cozumlemesi yerel yapilir; UDP
    `connect` paket gondermez, yalniz hangi arayuzun kullanilacagini sorar
    (hedef ozel bir adres, internet gerekmez)."""
    adaylar: list[str] = []
    try:
        for bilgi in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            adaylar.append(bilgi[4][0])
    except OSError:
        pass
    for hedef in ("10.255.255.255", "192.168.255.255"):
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        try:
            s.connect((hedef, 1))
            adaylar.append(s.getsockname()[0])
        except OSError:
            pass
        finally:
            s.close()
    sonuc = []
    for a in dict.fromkeys(adaylar):
        ip = ipaddress.ip_address(a)
        if ip.is_private and not ip.is_loopback and not ip.is_unspecified:
            sonuc.append(a)
    return sonuc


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
    return adresler


@yonlendirici.get("/baglanti")
def baglanti_bilgisi(_kul: dict = Depends(kimlik.rol_gerektir(*KOORDINASYON))):
    tls = yerel_tls.durum()
    adresler = _adresler(tls)
    https = os.environ.get("QUAKEMIND_TLS", "0") == "1"
    # Telefonun okuyacagi metin: kisa, surumlu, yalniz ihtiyac duydugu alanlar.
    # Parola ya da jeton TASIMAZ; QR'i goren biri yalniz sunucunun adresini ogrenir.
    uygun = [a["adres"] for a in adresler if a.get("sertifikadaVar") is not False]
    qr = None
    if uygun:
        qr = json.dumps(
            {"tur": QR_TURU, "s": QR_SURUMU, "adresler": uygun[:4],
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
