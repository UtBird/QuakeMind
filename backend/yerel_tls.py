"""Yerel agda HTTPS -- G-17.

Internetsiz gosterimde laptop sunucudur; telefonlar ona erisim noktasi
uzerinden baglanir. Genel bir sertifika otoritesi yerel IP'ye sertifika
vermez, duz HTTP ise release uygulamada kapali (ve kapali kalmali). Cozum:
projeye ozel, bu laptopta uretilen bir yerel sertifika otoritesi (CA).

* `araclar_yerel_sertifika.py` CA'yi ve sunucu sertifikasini uretir.
* Dosyalar `veri/tls/` altindadir ve depoya GIRMEZ (.gitignore). CA'nin ozel
  anahtari bu dizinden cikmaz.
* Telefon CA'yi uygulamaya gommek zorunda degildir: konsolun gosterdigi QR
  kodda CA'nin SHA-256 parmak izi vardir; uygulama yalniz bu yerel sunucu icin
  o CA'ya guvenir (G-16, Android tarafi).
* Konsolu baska bir bilgisayardan acmak icin CA (`yerel_ca.crt`) o bilgisayara
  guvenilir kok olarak kurulur; ayni makinede `https://localhost:8443` de olur.
* Ad kisiti (Name Constraints, RFC 5280 4.2.1.10): CA yalniz yerel adlara
  (localhost, .local, .lan, .home.arpa, .internal) ve ozel IP araliklarina
  sertifika imzalayabilir. CA'yi guvenilir kok olarak kuran bir bilgisayarda,
  anahtar sizsa bile bankanin ya da baska bir genel sitenin sahte sertifikasi
  gecmez: istemci (OpenSSL, tarayicilar, Android) kisiti zincir dogrulamasinda
  uygular. Kisitsiz eski CA `durum()["adKisiti"] = False` doner.
* Kullanim amaci kisiti (Extended Key Usage, yalniz sunucu kimligi -- G-1):
  Ad kisiti yalniz DNS adlarini ve IP'leri kapsar; kod imzalama ve e-posta
  (S/MIME) sertifikasini durdurmaz. Olculdu (8 Aralik 2026, OpenSSL 3.5.5):
  kisitsiz amacli CA ile imzalanan kod imzalama ve `destek@banka.com.tr`
  e-posta sertifikalari `openssl verify` ile GECIYORDU. Uc onlem:
    - EKU=serverAuth (e-posta ve istemci sertifikasini OpenSSL'de durdurur;
      Windows ve Chrome da EKU'yu zincirde uygular),
    - dizin adi kisiti `O=QuakeMind yerel` (OpenSSL kod imzalama amacinda
      CA'nin EKU'suna BAKMIYOR, olculdu; sahip adi kisiti bunu durdurur),
    - e-posta kisiti `quakemind.invalid` (hicbir gercek adres).
  Kalan risk: sahip adi `O=QuakeMind yerel, CN=<istenen ad>` olan bir kod
  imzalama sertifikasi dizin kisitindan gecer; Windows'ta EKU'nun bunu
  durdurmasi beklenir ama Windows'ta denenmedi. Bu yuzden CA'yi baska
  bilgisayara kurarken amaci "Sunucu Kimlik Dogrulamasi" ile sinirlayin
  (DEMO_CALISTIRMA.md 8.2). Eski CA `durum()["amacKisiti"] = False` doner.
"""

from __future__ import annotations

import datetime as dt
import hashlib
import ipaddress
import os
from pathlib import Path
from typing import Iterable, Optional

TLS_DIZINI = Path(os.environ.get("QUAKEMIND_TLS_DIZINI") or (Path(__file__).resolve().parent / "veri" / "tls"))
CA_SERTIFIKA = TLS_DIZINI / "yerel_ca.crt"
CA_ANAHTAR = TLS_DIZINI / "yerel_ca.key"
SUNUCU_SERTIFIKA = TLS_DIZINI / "sunucu.crt"
SUNUCU_ANAHTAR = TLS_DIZINI / "sunucu.key"

CA_OMRU_GUN = 3650
# Android ve tarayicilar yerel CA ile imzali sertifikada 398 gun sinirini
# uygulamaz; yine de kisa tutulur, yenilemek tek komut.
SUNUCU_OMRU_GUN = 397
VARSAYILAN_ADLAR = ("localhost", "quakemind.local")
VARSAYILAN_IPLER = ("127.0.0.1",)

# CA'nin imzalayabilecegi adlar ve IP araliklari. DNS kisiti soldan etiket
# eklenmis her adi kapsar: "local" -> "quakemind.local", "laptop.local".
IZINLI_ADLAR = ("localhost", "local", "lan", "home.arpa", "internal")
IZINLI_AGLAR = ("127.0.0.0/8", "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "169.254.0.0/16",
                "::1/128", "fc00::/7", "fe80::/10")


def yerel_ad_mi(ad: str) -> bool:
    ad = ad.strip().lower().rstrip(".")
    return any(ad == k or ad.endswith("." + k) for k in IZINLI_ADLAR)


def yerel_ip_mi(ip: str) -> bool:
    adres = ipaddress.ip_address(ip.strip())
    return any(adres in ipaddress.ip_network(a) for a in IZINLI_AGLAR)


KURUM = "QuakeMind yerel"
# E-posta ad kisiti: gercek bir alan adi olamayan (.invalid, RFC 2606) tek alan.
# Kisitta e-posta turu bulundugu icin baska her e-posta adresi kisit disidir.
EPOSTA_KISITI = "quakemind.invalid"


def _ad_kisiti():
    """Ad kisiti. DNS ve IP: yalniz yerel adlar ve ozel aglar. Dizin adi: her
    sertifikanin sahibi `O=QuakeMind yerel` altinda olmali (G-1: OpenSSL kod
    imzalama amacinda CA'nin EKU'suna bakmiyor; sahip adi kisiti bunu da
    durdurur). E-posta: yalniz `quakemind.invalid`, yani hicbir gercek adres."""
    from cryptography import x509
    from cryptography.x509.oid import NameOID

    return x509.NameConstraints(
        permitted_subtrees=[x509.DNSName(a) for a in IZINLI_ADLAR]
        + [x509.IPAddress(ipaddress.ip_network(a)) for a in IZINLI_AGLAR]
        + [x509.DirectoryName(x509.Name([x509.NameAttribute(NameOID.ORGANIZATION_NAME, KURUM)])),
           x509.RFC822Name(EPOSTA_KISITI)],
        excluded_subtrees=None,
    )


def _yaz(yol: Path, veri: bytes, gizli: bool = False) -> None:
    yol.parent.mkdir(parents=True, exist_ok=True)
    gecici = yol.with_suffix(yol.suffix + ".yaziliyor")
    gecici.write_bytes(veri)
    if gizli:
        try:
            os.chmod(gecici, 0o600)
        except OSError:
            pass  # Windows: izinler NTFS'te; dosya zaten kullanici dizininde
    gecici.replace(yol)


def parmak_izi(sertifika_pem: bytes) -> str:
    """Sertifikanin DER bicimindeki SHA-256'si, onaltilik, iki nokta ayrimli."""
    from cryptography import x509
    from cryptography.hazmat.primitives.serialization import Encoding

    der = x509.load_pem_x509_certificate(sertifika_pem).public_bytes(Encoding.DER)
    h = hashlib.sha256(der).hexdigest().upper()
    return ":".join(h[i:i + 2] for i in range(0, len(h), 2))


def ca_uret(zorla: bool = False) -> bool:
    """CA yoksa (ya da zorla) uretir. Uretildiyse True. Var olan CA korunur:
    degisirse telefonlar QR'i yeniden okutmak zorunda kalir."""
    if CA_SERTIFIKA.exists() and CA_ANAHTAR.exists() and not zorla:
        return False
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.x509.oid import ExtendedKeyUsageOID, NameOID

    anahtar = ec.generate_private_key(ec.SECP256R1())
    ad = x509.Name([
        x509.NameAttribute(NameOID.ORGANIZATION_NAME, KURUM),
        x509.NameAttribute(NameOID.COMMON_NAME, "QuakeMind yerel CA"),
    ])
    simdi = dt.datetime.now(dt.timezone.utc)
    sertifika = (
        x509.CertificateBuilder()
        .subject_name(ad)
        .issuer_name(ad)
        .public_key(anahtar.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(simdi - dt.timedelta(minutes=5))
        .not_valid_after(simdi + dt.timedelta(days=CA_OMRU_GUN))
        .add_extension(x509.BasicConstraints(ca=True, path_length=0), critical=True)
        .add_extension(x509.KeyUsage(digital_signature=True, key_cert_sign=True, crl_sign=True,
                                     content_commitment=False, key_encipherment=False,
                                     data_encipherment=False, key_agreement=False,
                                     encipher_only=False, decipher_only=False), critical=True)
        .add_extension(x509.SubjectKeyIdentifier.from_public_key(anahtar.public_key()), critical=False)
        .add_extension(_ad_kisiti(), critical=True)
        # G-1: yalniz HTTPS sunucusu. Kod imzalama, e-posta, istemci kimligi yok.
        .add_extension(x509.ExtendedKeyUsage([ExtendedKeyUsageOID.SERVER_AUTH]), critical=False)
        .sign(anahtar, hashes.SHA256())
    )
    _yaz(CA_ANAHTAR, anahtar.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                                           serialization.NoEncryption()), gizli=True)
    _yaz(CA_SERTIFIKA, sertifika.public_bytes(serialization.Encoding.PEM))
    return True


def sunucu_uret(adlar: Iterable[str] = (), ipler: Iterable[str] = ()) -> list[str]:
    """CA ile imzali sunucu sertifikasi uretir. Donen: sertifikadaki adlar/IP'ler.
    CA'nin ad kisitinin disinda kalan ad ya da IP verilirse ValueError: istemci
    o sertifikayi zaten reddederdi, uretmeden soylemek daha acik."""
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.x509.oid import ExtendedKeyUsageOID, NameOID

    if not (CA_SERTIFIKA.exists() and CA_ANAHTAR.exists()):
        raise FileNotFoundError("Önce CA üretilmeli (ca_uret).")
    ca = x509.load_pem_x509_certificate(CA_SERTIFIKA.read_bytes())
    ca_anahtar = serialization.load_pem_private_key(CA_ANAHTAR.read_bytes(), password=None)

    tum_adlar = list(dict.fromkeys([*VARSAYILAN_ADLAR, *[a.strip().lower() for a in adlar if a.strip()]]))
    tum_ipler = list(dict.fromkeys([*VARSAYILAN_IPLER, *[i.strip() for i in ipler if i.strip()]]))
    disarida = [a for a in tum_adlar if not yerel_ad_mi(a)] + [i for i in tum_ipler if not yerel_ip_mi(i)]
    if disarida:
        raise ValueError(
            "Yerel CA yalnız yerel ad (localhost, .local, .lan, .home.arpa, .internal) ve özel IP için "
            f"sertifika imzalar: {', '.join(disarida)}")
    san = [x509.DNSName(a) for a in tum_adlar] + [x509.IPAddress(ipaddress.ip_address(i)) for i in tum_ipler]

    anahtar = ec.generate_private_key(ec.SECP256R1())
    simdi = dt.datetime.now(dt.timezone.utc)
    sertifika = (
        x509.CertificateBuilder()
        # Sahip adi CA'nin dizin adi kisitinin icinde (O=QuakeMind yerel).
        .subject_name(x509.Name([x509.NameAttribute(NameOID.ORGANIZATION_NAME, KURUM),
                                 x509.NameAttribute(NameOID.COMMON_NAME, tum_adlar[-1])]))
        .issuer_name(ca.subject)
        .public_key(anahtar.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(simdi - dt.timedelta(minutes=5))
        .not_valid_after(simdi + dt.timedelta(days=SUNUCU_OMRU_GUN))
        .add_extension(x509.SubjectAlternativeName(san), critical=False)
        .add_extension(x509.BasicConstraints(ca=False, path_length=None), critical=True)
        .add_extension(x509.ExtendedKeyUsage([ExtendedKeyUsageOID.SERVER_AUTH]), critical=False)
        .add_extension(x509.AuthorityKeyIdentifier.from_issuer_public_key(ca_anahtar.public_key()), critical=False)
        .sign(ca_anahtar, hashes.SHA256())
    )
    _yaz(SUNUCU_ANAHTAR, anahtar.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                                               serialization.NoEncryption()), gizli=True)
    # Zincir: sunucu + CA. Istemci CA'yi parmak iziyle tanir.
    _yaz(SUNUCU_SERTIFIKA, sertifika.public_bytes(serialization.Encoding.PEM)
         + ca.public_bytes(serialization.Encoding.PEM))
    return tum_adlar + tum_ipler


def durum() -> dict:
    """Sertifika var mi, hangi adlar icin, ne zaman bitiyor, CA parmak izi,
    CA'da ad kisiti var mi."""
    if not (SUNUCU_SERTIFIKA.exists() and SUNUCU_ANAHTAR.exists() and CA_SERTIFIKA.exists()):
        return {"hazir": False, "adlar": [], "bitis": None, "caParmakIzi": None, "adKisiti": None,
                "amacKisiti": None}
    from cryptography import x509

    ca_sertifika = x509.load_pem_x509_certificate(CA_SERTIFIKA.read_bytes())
    try:
        ca_sertifika.extensions.get_extension_for_class(x509.NameConstraints)
        ad_kisiti = True
    except x509.ExtensionNotFound:
        ad_kisiti = False

    sertifika = x509.load_pem_x509_certificate(SUNUCU_SERTIFIKA.read_bytes())
    try:
        san = sertifika.extensions.get_extension_for_class(x509.SubjectAlternativeName).value
        adlar = [str(a) for a in san.get_values_for_type(x509.DNSName)] + \
                [str(i) for i in san.get_values_for_type(x509.IPAddress)]
    except x509.ExtensionNotFound:
        adlar = []
    bitis = sertifika.not_valid_after_utc
    return {
        "hazir": bitis > dt.datetime.now(dt.timezone.utc),
        "adlar": adlar,
        "bitis": bitis.date().isoformat(),
        "caParmakIzi": parmak_izi(CA_SERTIFIKA.read_bytes()),
        "adKisiti": ad_kisiti,
        "amacKisiti": amac_kisiti(ca_sertifika),
    }


def amac_kisiti(ca_sertifika) -> bool:
    """CA yalniz HTTPS sunucusu icin mi sertifika verebilir (G-1)? Uc kosul:
    EKU yalniz serverAuth, ad kisitinda dizin adi ve e-posta turu var."""
    from cryptography import x509
    from cryptography.x509.oid import ExtendedKeyUsageOID

    try:
        eku = ca_sertifika.extensions.get_extension_for_class(x509.ExtendedKeyUsage).value
        kisit = ca_sertifika.extensions.get_extension_for_class(x509.NameConstraints).value
    except x509.ExtensionNotFound:
        return False
    turler = {type(a) for a in (kisit.permitted_subtrees or [])}
    return (list(eku) == [ExtendedKeyUsageOID.SERVER_AUTH]
            and x509.DirectoryName in turler and x509.RFC822Name in turler)


def uvicorn_ayarlari() -> Optional[dict]:
    """`QUAKEMIND_TLS=1` ve sertifika hazirsa uvicorn'un ssl ayarlari; yoksa None."""
    if os.environ.get("QUAKEMIND_TLS", "0") != "1":
        return None
    if not (SUNUCU_SERTIFIKA.exists() and SUNUCU_ANAHTAR.exists()):
        raise FileNotFoundError(
            "QUAKEMIND_TLS=1 ama sertifika yok. Üretin: python araclar_yerel_sertifika.py --ip <laptop IP>")
    return {"ssl_certfile": str(SUNUCU_SERTIFIKA), "ssl_keyfile": str(SUNUCU_ANAHTAR)}
