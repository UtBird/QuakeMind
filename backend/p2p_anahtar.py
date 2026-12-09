"""P2P proje anahtarlari: alici (icerik sifresi) ve duyuru (imza).

Neden proje capinda. Laptop menzili disindaki telefon hangi laptopa ya da
merkeze ulasacagini bilmez; zarfi o an bilinen tek alicinin, projenin acik
anahtarina sifreler (anahtar uygulamaya gomulur). Butun guvenilir sunucular
(saha laptoplari, merkez) ayni ozel anahtari tasir. Duyuru da ayni sekilde
proje anahtariyla imzalanir: telefon duyuruyu hangi laptoptan geldigine
bakmadan dogrular.

Bedeli: bir laptop calinirsa anahtar da gider. Bu yuzden anahtarlarin kimligi
(`id`) vardir ve birden cok surum ayni anda durabilir: yeni anahtar uretilir,
uygulama guncellenir, eskisi bir sure acilmaya devam eder sonra silinir.

Dosyalar `veri/p2p/` altinda, depoya girmez (.gitignore):
  alici-<id>.pem, duyuru-<id>.pem   ozel anahtarlar (PKCS8 PEM)

    python araclar_p2p_anahtar.py uret         # ilk kurulum (merkezde)
    python araclar_p2p_anahtar.py acik         # uygulamaya gomulecek acik anahtarlar
    python araclar_p2p_anahtar.py disari <dosya> / ice <dosya>   # laptoplara dagitim
"""
from __future__ import annotations

import datetime as dt
import os
import threading
import re
import secrets
from pathlib import Path
from typing import Optional

import p2p_zarf

TURLER = ("alici", "duyuru")
_AD = re.compile(r"^(alici|duyuru)-([a-z0-9-]{1,40})\.pem$")


def dizin() -> Path:
    return Path(os.environ.get("QUAKEMIND_P2P_DIZINI") or (Path(__file__).resolve().parent / "veri" / "p2p"))


def _dosyalar(tur: str) -> list[tuple[str, Path]]:
    d = dizin()
    if not d.is_dir():
        return []
    sonuc = []
    for yol in d.iterdir():
        m = _AD.match(yol.name)
        if m and m.group(1) == tur:
            sonuc.append((m.group(2), yol))
    # Kimlik tarihle baslar: siralama = uretim sirasi; en yenisi sonda.
    return sorted(sonuc)


def uret(tur: str, anahtar_id: Optional[str] = None) -> str:
    """Yeni anahtar uretir, kimligini doner. Var olani EZMEZ."""
    from cryptography.hazmat.primitives import serialization

    if tur not in TURLER:
        raise ValueError(tur)
    anahtar_id = anahtar_id or f"{dt.date.today():%Y%m%d}-{secrets.token_hex(2)}"
    yol = dizin() / f"{tur}-{anahtar_id}.pem"
    if yol.exists():
        raise FileExistsError(yol)
    ozel = p2p_zarf.anahtar_uret()
    pem = ozel.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                             serialization.NoEncryption())
    yol.parent.mkdir(parents=True, exist_ok=True)
    gecici = yol.with_suffix(".yaziliyor")
    gecici.write_bytes(pem)
    try:
        os.chmod(gecici, 0o600)
    except OSError:
        pass
    gecici.replace(yol)
    return anahtar_id


def ozel(tur: str, anahtar_id: str):
    """Ozel anahtar; yoksa None."""
    from cryptography.hazmat.primitives import serialization

    for aid, yol in _dosyalar(tur):
        if aid == anahtar_id:
            # Her zarfta PEM cozmek gereksiz: dosya yolu + degisme zamanina
            # gore onbellek (anahtar dosyasi degisirse yeniden okunur).
            try:
                st = yol.stat()
            except OSError:
                return None
            anahtar = (str(yol), st.st_mtime_ns, st.st_size)
            with _onbellek_kilidi:
                if anahtar in _onbellek:
                    return _onbellek[anahtar]
            ozel_anahtar = serialization.load_pem_private_key(yol.read_bytes(), password=None)
            with _onbellek_kilidi:
                if len(_onbellek) > 16:
                    _onbellek.clear()
                _onbellek[anahtar] = ozel_anahtar
            return ozel_anahtar
    return None


_onbellek: dict = {}
_onbellek_kilidi = threading.Lock()


def etkin(tur: str) -> Optional[tuple[str, object]]:
    """En yeni anahtar: (kimlik, ozel anahtar) ya da None."""
    from cryptography.hazmat.primitives import serialization

    d = _dosyalar(tur)
    if not d:
        return None
    aid, yol = d[-1]
    return aid, serialization.load_pem_private_key(yol.read_bytes(), password=None)


def acik_anahtarlar() -> dict:
    """Uygulamaya gomulecek ve `GET /api/p2p/anahtarlar` ile verilecek liste."""
    from cryptography.hazmat.primitives import serialization

    sonuc: dict[str, list] = {}
    for tur in TURLER:
        liste = []
        for aid, yol in _dosyalar(tur):
            o = serialization.load_pem_private_key(yol.read_bytes(), password=None)
            liste.append({"id": aid, "acik": p2p_zarf.b64e(p2p_zarf.nokta(o.public_key()))})
        sonuc[tur] = liste
    return sonuc


def durum() -> dict:
    return {tur: [aid for aid, _ in _dosyalar(tur)] for tur in TURLER}
