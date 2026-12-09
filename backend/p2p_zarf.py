"""P2P zarfi: telefondan telefona tasinan SOS/ihbar ve sunucu duyurusu.

Sozlesme: `mobile/docs/P2P_SOZLESMESI.md`. Bu dosya sozlesmenin Python
karsiligidir: sunucu (`uclar/p2p.py`) zarfi bununla dogrular ve acar; testler
ve `araclar_p2p_simulasyon.py` telefonu bununla taklit eder. Android ayni
kurallari Kotlin'de uygular; iki taraf ayni test vektoruyle sinanir
(`tests/test_p2p.py::test_sabit_vektor`).

Kriptografi (hepsi Android'in standart Java kriptosunda var):
  * Cihaz kimligi: P-256 anahtar cifti, cihazda (Android Keystore) uretilir.
    `kid` = SHA-256(acik nokta, sikistirilmamis X9.62) ilk 16 bayti, base64url.
  * Imza: ECDSA P-256 + SHA-256, DER; imzalanan metin `imza_metni()`.
    `ttl` imzaya girmez: araci telefon onu bir azaltir.
  * Icerik: sunucunun "P2P alici anahtari"na (P-256) sifrelenir: gecici P-256
    anahtar + ECDH -> HKDF-SHA256 -> AES-256-GCM. Araci telefon icerigi
    (konum, metin) OKUYAMAZ; yalniz yonlendirme alanlarini gorur.
  * Duyuru (sunucudan telefonlara): sifresiz, sunucunun "duyuru anahtari"yla
    imzali; telefon gomulu acik anahtarla dogrular.

Butun ikili alanlar base64url, dolgusuz.
"""
from __future__ import annotations

import base64
import hashlib
import json
import os
import re
import time
import uuid
from typing import Optional

SURUM = 1
TURLER = ("sos", "ihbar")
EN_COK_TTL = 16
EN_COK_ZARF_BAYT = 4096
EN_COK_SIFRELI = 3000
HKDF_BILGI = b"quakemind-p2p-v1"

_MID = re.compile(r"^[A-Za-z0-9_-]{22}\.[0-9]{1,12}$")
_B64 = re.compile(r"^[A-Za-z0-9_-]+$")
_ANAHTAR_ID = re.compile(r"^[a-z0-9-]{1,40}$")


class ZarfHatasi(ValueError):
    """Zarf bicim ya da imza hatasi. `neden` kisa, makine okunur kod."""

    def __init__(self, neden: str, ayrinti: str = ""):
        super().__init__(f"{neden}: {ayrinti}" if ayrinti else neden)
        self.neden = neden


# ---- yardimcilar -------------------------------------------------------------

def b64e(veri: bytes) -> str:
    return base64.urlsafe_b64encode(veri).rstrip(b"=").decode("ascii")


def b64d(metin: str) -> bytes:
    if not isinstance(metin, str) or not _B64.match(metin):
        raise ZarfHatasi("bicim", "base64url degil")
    return base64.urlsafe_b64decode(metin + "=" * (-len(metin) % 4))


def _ec():
    from cryptography.hazmat.primitives.asymmetric import ec

    return ec


def nokta(acik) -> bytes:
    """Acik anahtarin sikistirilmamis X9.62 noktasi (65 bayt)."""
    from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat

    return acik.public_bytes(Encoding.X962, PublicFormat.UncompressedPoint)


def noktadan(veri: bytes):
    ec = _ec()
    if len(veri) != 65 or veri[0] != 4:
        raise ZarfHatasi("bicim", "acik anahtar 65 baytlik sikistirilmamis nokta olmali")
    try:
        return ec.EllipticCurvePublicKey.from_encoded_point(ec.SECP256R1(), veri)
    except ValueError as e:
        raise ZarfHatasi("bicim", "gecersiz egri noktasi") from e


def kid(acik_nokta: bytes) -> str:
    return b64e(hashlib.sha256(acik_nokta).digest()[:16])


def anahtar_uret():
    ec = _ec()
    return ec.generate_private_key(ec.SECP256R1())


# ---- imza metni ----------------------------------------------------------------

def imza_metni(z: dict) -> bytes:
    """Imzalanan baytlar: sabit sirada, satir sonuyla ayrilmis alanlar.
    JSON'u yeniden bicimlemek gerekmez; Kotlin'de ayni dizgi kurulur."""
    alanlar = ("QM-P2P-1", str(z["v"]), z["mid"], z["tur"], str(z["olusma"]), str(z["ilkTtl"]),
               z["pk"], z["anahtar"], z["epk"], z["nonce"], z["sifreli"])
    return "\n".join(alanlar).encode("utf-8")


def duyuru_imza_metni(d: dict) -> bytes:
    """`kutu` tamsayi mikroderece (derece x 1e6): ondalik sayinin yazimi
    diller arasinda farkli olabilir, tamsayininki degil."""
    kutu = d.get("kutu")
    kutu_metni = "-" if kutu is None else ",".join(str(int(v)) for v in kutu)
    alanlar = ("QM-P2P-DUYURU-1", str(d["v"]), d["did"], str(d["olusma"]), str(d["son"]), d["anahtar"],
               kutu_metni, d["baslik"], d["metin"])
    return "\n".join(alanlar).encode("utf-8")


def mikroderece(kutu: Optional[list]) -> Optional[list[int]]:
    return None if kutu is None else [int(round(float(v) * 1_000_000)) for v in kutu]


def cihaz_kayit_metni(kullanici_id: str, pk: str) -> bytes:
    """Cihaz anahtarinin hesaba baglanmasi: cihaz bu metni imzalar (anahtara
    sahip oldugunu gosterir)."""
    return f"QM-P2P-CIHAZ-1\n{kullanici_id}\n{pk}".encode("utf-8")


def imzala(ozel, metin: bytes) -> str:
    from cryptography.hazmat.primitives import hashes

    return b64e(ozel.sign(metin, _ec().ECDSA(hashes.SHA256())))


def imza_dogru(acik, metin: bytes, imza_b64: str) -> bool:
    from cryptography.exceptions import InvalidSignature
    from cryptography.hazmat.primitives import hashes

    try:
        acik.verify(b64d(imza_b64), metin, _ec().ECDSA(hashes.SHA256()))
        return True
    except (InvalidSignature, ZarfHatasi, ValueError):
        return False


# ---- sifreleme -------------------------------------------------------------------

def _anahtar_turet(paylasilan: bytes, epk: bytes, anahtar_id: str) -> bytes:
    from cryptography.hazmat.primitives import hashes
    from cryptography.hazmat.primitives.kdf.hkdf import HKDF

    return HKDF(algorithm=hashes.SHA256(), length=32, salt=epk,
                info=HKDF_BILGI + b"|" + anahtar_id.encode("ascii")).derive(paylasilan)


def sifrele(yuk: dict, alici_acik, anahtar_id: str, mid: str) -> tuple[str, str, str]:
    """Doner: (epk, nonce, sifreli). AAD = mid: sifreli govde baska zarfa tasinamaz."""
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM

    gecici = anahtar_uret()
    epk = nokta(gecici.public_key())
    anahtar = _anahtar_turet(gecici.exchange(_ec().ECDH(), alici_acik), epk, anahtar_id)
    nonce = os.urandom(12)
    duz = json.dumps(yuk, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    return b64e(epk), b64e(nonce), b64e(AESGCM(anahtar).encrypt(nonce, duz, mid.encode("ascii")))


def sifre_coz(z: dict, alici_ozel) -> dict:
    from cryptography.exceptions import InvalidTag
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM

    epk = b64d(z["epk"])
    anahtar = _anahtar_turet(alici_ozel.exchange(_ec().ECDH(), noktadan(epk)), epk, z["anahtar"])
    try:
        duz = AESGCM(anahtar).decrypt(b64d(z["nonce"]), b64d(z["sifreli"]), z["mid"].encode("ascii"))
    except InvalidTag as e:
        raise ZarfHatasi("sifre", "icerik acilamadi") from e
    try:
        yuk = json.loads(duz.decode("utf-8"))
    except (UnicodeDecodeError, ValueError) as e:
        raise ZarfHatasi("bicim", "icerik JSON degil") from e
    if not isinstance(yuk, dict):
        raise ZarfHatasi("bicim", "icerik nesne degil")
    return yuk


# ---- zarf ------------------------------------------------------------------------

def zarf_olustur(cihaz_ozel, sira: int, tur: str, yuk: dict, alici_acik, anahtar_id: str,
                 ilk_ttl: int = 8, olusma_ms: Optional[int] = None) -> dict:
    """Telefonun yapacagi is (referans; testler ve benzetim kullanir)."""
    pk = nokta(cihaz_ozel.public_key())
    mid = f"{kid(pk)}.{int(sira)}"
    epk, nonce, sifreli = sifrele(yuk, alici_acik, anahtar_id, mid)
    z = {"v": SURUM, "mid": mid, "tur": tur,
         "olusma": int(olusma_ms if olusma_ms is not None else time.time() * 1000),
         "ilkTtl": int(ilk_ttl), "ttl": int(ilk_ttl), "pk": b64e(pk), "anahtar": anahtar_id,
         "epk": epk, "nonce": nonce, "sifreli": sifreli}
    z["imza"] = imzala(cihaz_ozel, imza_metni(z))
    return z


def zarf_dogrula(z) -> None:
    """Bicim + kimlik + imza. Hata: ZarfHatasi (neden: bicim | imza)."""
    if not isinstance(z, dict):
        raise ZarfHatasi("bicim", "zarf nesne degil")
    if len(json.dumps(z, separators=(",", ":"))) > EN_COK_ZARF_BAYT:
        raise ZarfHatasi("bicim", "zarf cok buyuk")
    gerekli = ("v", "mid", "tur", "olusma", "ilkTtl", "ttl", "pk", "anahtar", "epk", "nonce", "sifreli", "imza")
    eksik = [a for a in gerekli if a not in z]
    if eksik:
        raise ZarfHatasi("bicim", "eksik alan: " + ",".join(eksik))
    if z["v"] != SURUM:
        raise ZarfHatasi("surum", f"bilinmeyen surum {z['v']!r}")
    if z["tur"] not in TURLER:
        raise ZarfHatasi("bicim", "bilinmeyen tur")
    if not isinstance(z["mid"], str) or not _MID.match(z["mid"]):
        raise ZarfHatasi("bicim", "mid bicimi")
    for a in ("olusma", "ilkTtl", "ttl"):
        if not isinstance(z[a], int) or isinstance(z[a], bool):
            raise ZarfHatasi("bicim", f"{a} tamsayi olmali")
    if not (1 <= z["ilkTtl"] <= EN_COK_TTL) or not (0 <= z["ttl"] <= z["ilkTtl"]):
        raise ZarfHatasi("bicim", "ttl araligi")
    if not isinstance(z["anahtar"], str) or not _ANAHTAR_ID.match(z["anahtar"]):
        raise ZarfHatasi("bicim", "anahtar kimligi")
    for a in ("pk", "epk", "nonce", "sifreli", "imza"):
        if not isinstance(z[a], str) or not _B64.match(z[a]):
            raise ZarfHatasi("bicim", f"{a} base64url degil")
    if len(z["sifreli"]) > EN_COK_SIFRELI:
        raise ZarfHatasi("bicim", "sifreli govde cok buyuk")
    pk = b64d(z["pk"])
    acik = noktadan(pk)
    if z["mid"].split(".", 1)[0] != kid(pk):
        raise ZarfHatasi("bicim", "mid cihaz anahtarina ait degil")
    if len(b64d(z["nonce"])) != 12:
        raise ZarfHatasi("bicim", "nonce 12 bayt olmali")
    noktadan(b64d(z["epk"]))
    if not imza_dogru(acik, imza_metni(z), z["imza"]):
        raise ZarfHatasi("imza", "imza dogrulanamadi")


def atlama(z: dict) -> int:
    return int(z["ilkTtl"]) - int(z["ttl"])


# ---- duyuru ----------------------------------------------------------------------

def duyuru_olustur(imza_ozel, anahtar_id: str, baslik: str, metin: str, son_ms: int,
                   kutu: Optional[list] = None, olusma_ms: Optional[int] = None) -> dict:
    d = {"v": SURUM, "did": str(uuid.uuid4()), "tur": "duyuru",
         "olusma": int(olusma_ms if olusma_ms is not None else time.time() * 1000),
         "son": int(son_ms), "anahtar": anahtar_id, "kutu": kutu, "baslik": baslik, "metin": metin}
    d["imza"] = imzala(imza_ozel, duyuru_imza_metni(d))
    return d


def duyuru_dogru(d: dict, acik) -> bool:
    try:
        return imza_dogru(acik, duyuru_imza_metni(d), d["imza"])
    except (KeyError, TypeError):
        return False
