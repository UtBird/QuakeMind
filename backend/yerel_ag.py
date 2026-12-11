"""Bu makinenin yerel agdaki adresleri (S-1).

Neden ayri modul. Eskiden `start.sh` tek bir IP buluyordu: `8.8.8.8` yonune
hangi arayuzden cikilacagini soruyordu. Windows Mobil etkin nokta genelde
paylasacak baska bir baglanti (Wi-Fi, Ethernet) ister; o durumda bulunan IP o
baglantinin IP'si oluyor, etkin noktanin `192.168.137.1`'i degil. Sertifikaya
yanlis IP yaziliyor, telefon baglanamiyordu.

Simdi butun arayuzler sayilir; sertifika (araclar_yerel_sertifika.py
--otomatik), `start.sh` ve `/api/baglanti` ayni listeyi kullanir.

Sira: once etkin nokta araliklari (telefonlar buradan gelir), sonra diger
ozel adresler, en sonda baglanti-yerel (169.254, DHCP'siz arayuz). QR ilk
dort adresi tasir.
"""
from __future__ import annotations

import ipaddress
import re
import socket

# Windows Mobil etkin nokta ve Linux NetworkManager paylasimi.
ETKIN_NOKTA_AGLARI = ("192.168.137.0/24", "10.42.0.0/24")


def _psutil_adresleri() -> list[str]:
    try:
        import psutil
    except ImportError:
        return []
    adresler = []
    try:
        durumlar = psutil.net_if_stats()
        for ad, liste in psutil.net_if_addrs().items():
            d = durumlar.get(ad)
            if d is not None and not d.isup:
                continue
            for a in liste:
                if a.family == socket.AF_INET:
                    adresler.append(a.address)
    except Exception:  # noqa: BLE001 -- adres bulunamazsa yedek yola dusulur
        return []
    return adresler


def _yedek_adresler() -> list[str]:
    """psutil yoksa: makine adinin cozumlemesi + UDP 'connect' (paket gitmez)."""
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
    return adaylar


def _oncelik(ip: str) -> tuple[int, str]:
    adres = ipaddress.ip_address(ip)
    if any(adres in ipaddress.ip_network(a) for a in ETKIN_NOKTA_AGLARI):
        return 0, ip
    if adres.is_link_local:
        return 2, ip
    return 1, ip


def yerel_ipler() -> list[str]:
    """Telefonlarin ulasabilecegi IPv4 adresleri: ozel, geri donus degil, yerel
    CA'nin imzalayabildigi aralikta (yerel_tls.yerel_ip_mi). Internet gerekmez."""
    import yerel_tls

    sonuc = []
    for a in dict.fromkeys(_psutil_adresleri() + _yedek_adresler()):
        try:
            ip = ipaddress.ip_address(a)
        except ValueError:
            continue
        if ip.version != 4 or ip.is_loopback or ip.is_unspecified:
            continue
        if yerel_tls.yerel_ip_mi(a):
            sonuc.append(a)
    return sorted(sonuc, key=_oncelik)


_ETIKET = re.compile(r"^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$")


def mdns_adi() -> str | None:
    """Bilgisayarin kendi `.local` adi (N-5): Windows 10+ ve Linux (avahi)
    bilgisayar adini mDNS ile kendiliginden duyurur. Router kullanilip IP
    degisse de ad sabit kalir. `quakemind.local` adini duyuran bir sey YOK;
    o ad sertifikada yalniz elle hosts dosyasina yazilirsa ise yarar.
    Ad DNS etiketine uymuyorsa (bosluk, Turkce harf) None. Telefonlarin .local
    cozmesi Android surumune baglidir; denenmedi, QR'de IP'ler once gelir."""
    ad = socket.gethostname().split(".")[0].strip().lower()
    return f"{ad}.local" if _ETIKET.match(ad) and ad != "localhost" else None


if __name__ == "__main__":
    print("\n".join(yerel_ipler()))
