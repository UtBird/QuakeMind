"""Internetsiz kip ve ozellik matrisi (OPTIMIZASYON_ANALIZI madde 3, 33).

Neden. Kod hangi ozelligin internete bagli oldugunu ortuk biciminde tasiyordu:
dis servise giden uclar internet yokken zaman asimina kadar bekliyor (OSRM
10 sn, karo vekili 20 sn), sonra genel bir hata veriyordu; Hugging Face
istemcisi diskte duran model icin bile aga soruyordu. Saha sunucusunda
(Pi ya da dizustu, afet bolgesinde, hotspot) bu bekleme her istekte odenir.

Kip. `QUAKEMIND_INTERNETSIZ=1` ile acilir; sunucu acilmadan, `fastapi_app`
ilk satirlarinda uygulanir (`kipi_uygula`), cunku huggingface_hub
`HF_HUB_OFFLINE`'i ice aktarilirken okur ve analiz iscisi surecleri ortami
acilista devralir. Acikken:

  * Model ve altlik dosyalari yalniz diskten okunur; eksikse indirme denenmez.
  * Yol maskesi yalniz yerel OSM kopyasindan (`QUAKEMIND_OFFLINE_ONLY=1`).
  * Yalniz dis serviste calisan uclar (asagidaki DIS_SERVISLER) beklemeden
    503 ve neden doner (baslik `X-QuakeMind-Internetsiz: 1`). Karo vekili
    onbellekte olan acik lisansli karoyu vermeye devam eder (`uclar/goruntu.py`).
  * Ag korumasi: `socket.getaddrinfo` sarilir. Yerel olmayan bir konak adi ya
    da genel bir IP cozulmek istenirse aninda reddedilir ve sayilir. Boylece
    unutulmus bir dis cagri da disari gitmez, 10-20 sn zaman asimi beklemez ve
    `engellenenler()` hangi adrese cikilmak istendigini gosterir (kabul olcutu:
    gosterim boyunca 0). Merkez sunucunun adresi (`QUAKEMIND_MERKEZ_URL`) ve
    `QUAKEMIND_INTERNETSIZ_IZINLI` ile verilen adlar serbesttir. Koruma surec
    basinadir: API sureci `kipi_uygula()`, analiz ve metin iscileri kendi
    baslaticilarinda `ag_korumasi_kur()` cagirir. Sayac da surec basinadir;
    her surec engellediklerini `veri/internetsiz_engellenen/<pid>.json`
    dosyasina yazar ve `engellenenler(tum=True)` hepsini toplar (S-4: eskiden
    yalniz API sureci sayiliyordu, isciler "0" gorunuyordu).

Kip merkez sunucuyla esitlemeyi KAPATMAZ (`esitleme.py`): o bizim kendi
baglantimiz, internet geldiginde zaten denenir. Kip "kamuya acik dis
servislere gitme" demektir.

Ozellik matrisi. `durum()` her ozellik icin internetsiz calisip calismadigini
ve bunun dayandigi yerel dosyanin bu makinede olup olmadigini SIMDI olcer;
tablo elle yazilmis bir iddia degildir. `/api/internetsiz` bunu doner.
"""
from __future__ import annotations

import errno
import ipaddress
import json
import logging
import os
import socket
import threading
from collections import Counter
from pathlib import Path
from urllib.parse import urlsplit

from fastapi import HTTPException

BACKEND = Path(__file__).resolve().parent
VERI = BACKEND / "veri"

# Yalniz dis serviste calisan isler. Anahtar uclarda `dis_servis_gerekli`e
# verilir; metin 503 yanitinda kullaniciya yazilir.
DIS_SERVISLER = {
    "uydu_goruntusu": "Uydu görüntüsü (Esri Wayback, Google, OpenAerialMap) internetten gelir.",
    "oam_arama": "OpenAerialMap görüntü araması internet ister.",
    "wayback": "Esri Wayback arşivi internet ister.",
    "osrm": "Yedek yaya rotası dış servisten (OSRM) gelir; yerel yol ağı olan bölgelerde /api/afetzede/rota kullanılır.",
    "deprem_verisi": "Deprem kataloğunu tazelemek internet ister; eldeki katalog kullanılmaya devam eder.",
}


ORTAM_DEGISKENI = "QUAKEMIND_INTERNETSIZ"
IZINLI_DEGISKENI = "QUAKEMIND_INTERNETSIZ_IZINLI"
YANIT_BASLIGI = "X-QuakeMind-Internetsiz"

# Yerel agda kullanilan ad sonekleri (mDNS ve ev yonlendiricileri).
YEREL_SONEKLER = (".local", ".lan", ".home.arpa", ".internal")

_log = logging.getLogger("quakemind.internetsiz")
_kilit = threading.Lock()
_engellenen: Counter[str] = Counter()
_ozgun_getaddrinfo = socket.getaddrinfo
_ozgun_gethostbyname = socket.gethostbyname
_ozgun_gethostbyname_ex = socket.gethostbyname_ex
_ozgun_connect = socket.socket.connect
_ozgun_connect_ex = socket.socket.connect_ex
_cozulen_izinli: set[str] = set()
_korumali = False
_surec = "api"
# Sureclerin engel sayaclari: kipi_uygula() API surecinde ayarlar ve bosaltir;
# isciler ortami devralir. Degisken yoksa (testler) dosya yazilmaz.
ENGEL_DEGISKENI = "QUAKEMIND_ENGEL_DIZINI"


def etkin() -> bool:
    """Kip acik mi. Her cagrida ortamdan okunur (testler degistirebilsin)."""
    return os.environ.get(ORTAM_DEGISKENI, "0") == "1"


def kipi_uygula() -> bool:
    """Kip aciksa model/veri kitapliklarinin aga cikmasini kapatir.

    Ice aktarmalardan ONCE cagrilmali. Donus: kip acik mi."""
    if not etkin():
        return False
    os.environ["HF_HUB_OFFLINE"] = "1"
    os.environ["TRANSFORMERS_OFFLINE"] = "1"
    os.environ["HF_DATASETS_OFFLINE"] = "1"
    os.environ["HF_HUB_DISABLE_TELEMETRY"] = "1"
    # Yol maskesi: yerel kopya yoksa Overpass'a gitmez, bos maske + uyari.
    os.environ["QUAKEMIND_OFFLINE_ONLY"] = "1"
    # Engel sayaclari dizini: onceki calismanin dosyalari silinir (sayac bu
    # acilistan beri). Isci surecleri bu degiskeni devralir.
    dizin = Path(os.environ.setdefault(ENGEL_DEGISKENI, str(VERI / "internetsiz_engellenen")))
    try:
        dizin.mkdir(parents=True, exist_ok=True)
        for eski in dizin.glob("*.json"):
            eski.unlink(missing_ok=True)
    except OSError:
        pass
    ag_korumasi_kur("api")
    return True


def uydu_iscisi_gerekli() -> bool:
    """Uydu analizi isci sureci acilsin mi. Internetsiz kipte hayir (goruntu
    internetten gelir; surec ~1,2 GB tutar). QUAKEMIND_UYDU_ISCISI=1 zorlar."""
    return not etkin() or os.environ.get("QUAKEMIND_UYDU_ISCISI", "0") == "1"


def dis_servis_gerekli(ad: str) -> None:
    """Kip aciksa 503 ile durur; degilse hicbir sey yapmaz."""
    if etkin():
        raise HTTPException(
            status_code=503,
            detail=f"İnternetsiz kip: {DIS_SERVISLER.get(ad, 'Bu iş internet ister.')}",
            headers={YANIT_BASLIGI: "1"},
        )


# ---- ag korumasi -----------------------------------------------------------

def _izinli_adlar() -> set[str]:
    adlar = {a.strip().lower() for a in os.environ.get(IZINLI_DEGISKENI, "").split(",") if a.strip()}
    # Merkez bizim sunucumuz; esitleme internet gelince oraya gider (esitleme.py).
    merkez = urlsplit(os.environ.get("QUAKEMIND_MERKEZ_URL", "").strip()).hostname
    if merkez:
        adlar.add(merkez.lower())
    return adlar


def yerel_mi(konak) -> bool:
    """Konak yerel agda mi? IP ise ozel/geri donus/baglanti-yerel olmali; ad ise
    tek parcali (makine adi), `localhost`, yerel sonekli ya da izinli olmali."""
    if konak is None:
        return True
    if isinstance(konak, bytes):
        konak = konak.decode("ascii", "ignore")
    ad = str(konak).strip().strip("[]").lower().rstrip(".")
    if not ad:
        return True
    try:
        ip = ipaddress.ip_address(ad.split("%", 1)[0])
    except ValueError:
        if ad == "localhost" or ad.endswith(".localhost"):
            return True
        if ad in _izinli_adlar():
            return True
        if "." not in ad:
            return True  # makine adi (DESKTOP-ABC), yerel ag cozer
        return ad.endswith(YEREL_SONEKLER)
    if ad in _izinli_adlar():
        return True
    return ip.is_private or ip.is_loopback or ip.is_link_local or ip.is_unspecified


def _engelle(host) -> str:
    ad = host.decode("ascii", "ignore") if isinstance(host, bytes) else str(host)
    with _kilit:
        _engellenen[ad] += 1
        ilk = _engellenen[ad] == 1
        _sayaci_yaz()
    if ilk:
        _log.warning("Internetsiz kip: dis adres engellendi (%s sureci): %s", _surec, ad)
    return ad


def _korumali_getaddrinfo(host, *args, **kwargs):
    if not yerel_mi(host):
        ad = _engelle(host)
        raise socket.gaierror(socket.EAI_NONAME, f"Internetsiz kip: {ad} adresine cikilmaz")
    sonuc = _ozgun_getaddrinfo(host, *args, **kwargs)
    # Izinli bir ad (merkez) internetteki bir IP'ye cozulebilir: o IP'lere
    # baglanti da serbest kalsin (asagidaki connect korumasi).
    if host is not None and _ip_degil(host):
        genel = {a[4][0] for a in sonuc if not yerel_mi(a[4][0])}
        if genel:
            with _kilit:
                _cozulen_izinli.update(genel)
    return sonuc


def _ip_degil(host) -> bool:
    try:
        ipaddress.ip_address(str(host).strip("[]").split("%", 1)[0])
        return False
    except ValueError:
        return True


def _korumali_gethostbyname(host):
    if not yerel_mi(host):
        ad = _engelle(host)
        raise socket.gaierror(socket.EAI_NONAME, f"Internetsiz kip: {ad} adresine cikilmaz")
    return _ozgun_gethostbyname(host)


def _korumali_gethostbyname_ex(host):
    if not yerel_mi(host):
        ad = _engelle(host)
        raise socket.gaierror(socket.EAI_NONAME, f"Internetsiz kip: {ad} adresine cikilmaz")
    return _ozgun_gethostbyname_ex(host)


def _dis_ip_mi(sok, adres) -> bool:
    """G-6: ad cozmeden dogrudan internetteki bir IP'ye baglanma denemesi mi?"""
    if sok.family not in (socket.AF_INET, socket.AF_INET6) or not isinstance(adres, tuple) or not adres:
        return False
    host = adres[0]
    if _ip_degil(host) or yerel_mi(host):
        return False
    with _kilit:
        return str(host) not in _cozulen_izinli


def _korumali_connect(self, adres):
    if _dis_ip_mi(self, adres):
        ad = _engelle(adres[0])
        raise ConnectionRefusedError(errno.ECONNREFUSED, f"Internetsiz kip: {ad} adresine cikilmaz")
    return _ozgun_connect(self, adres)


def _korumali_connect_ex(self, adres):
    if _dis_ip_mi(self, adres):
        _engelle(adres[0])
        return errno.ECONNREFUSED
    return _ozgun_connect_ex(self, adres)


def _sayaci_yaz() -> None:
    """Kilit icinde cagrilir. Engel seyrek oldugu icin her engelde yazilir."""
    dizin = os.environ.get(ENGEL_DEGISKENI)
    if not dizin:
        return
    yol = Path(dizin) / f"{os.getpid()}.json"
    try:
        yol.parent.mkdir(parents=True, exist_ok=True)
        gecici = yol.with_suffix(".yaziliyor")
        gecici.write_text(json.dumps({"surec": _surec, "pid": os.getpid(), "engellenen": dict(_engellenen)}),
                          encoding="utf-8")
        gecici.replace(yol)
    except OSError:
        pass


def ag_korumasi_kur(surec: str = "api") -> None:
    """Bu surecte dis adres cozumlemesini kapatir. Kip kapaliysa bir sey yapmaz.
    `surec`: sayacin hangi surece ait oldugu (api, uydu-iscisi, metin-iscisi)."""
    global _korumali, _surec
    if not etkin() or _korumali:
        return
    _surec = surec
    socket.getaddrinfo = _korumali_getaddrinfo
    socket.gethostbyname = _korumali_gethostbyname
    socket.gethostbyname_ex = _korumali_gethostbyname_ex
    # G-6: ad cozmeden IP'ye baglanan kod (ham soket, requests'e IP verilmesi).
    # Kalan acik: Windows'ta asyncio Proactor dongusu baglanmayi soketin
    # connect'i yerine ConnectEx ile yapar; o yol bu korumanin disindadir.
    # Bu kod guvenlik duvari degildir, kazara cikisi yakalar.
    socket.socket.connect = _korumali_connect
    socket.socket.connect_ex = _korumali_connect_ex
    _korumali = True


def ag_korumasini_kaldir() -> None:
    """Testler icin."""
    global _korumali
    socket.getaddrinfo = _ozgun_getaddrinfo
    socket.gethostbyname = _ozgun_gethostbyname
    socket.gethostbyname_ex = _ozgun_gethostbyname_ex
    socket.socket.connect = _ozgun_connect
    socket.socket.connect_ex = _ozgun_connect_ex
    _korumali = False
    with _kilit:
        _cozulen_izinli.clear()
    with _kilit:
        _engellenen.clear()


def engellenen_surecler() -> list[dict]:
    """Butun sureclerin (API + isciler) engel sayaclari: [{surec, pid, engellenen}]."""
    with _kilit:
        kendi = {"surec": _surec, "pid": os.getpid(), "engellenen": dict(_engellenen)}
    sonuc = {kendi["pid"]: kendi}
    dizin = os.environ.get(ENGEL_DEGISKENI)
    if dizin and Path(dizin).is_dir():
        for yol in Path(dizin).glob("*.json"):
            d = _json(yol)
            if isinstance(d, dict) and isinstance(d.get("engellenen"), dict) and d.get("pid") != kendi["pid"]:
                sonuc[d.get("pid")] = d
    return [d for d in sonuc.values() if d["engellenen"]]


def engellenenler(tum: bool = False) -> dict[str, int]:
    """Engellenen dis adresler ve sayilari. `tum=False`: yalniz bu surec;
    `tum=True`: API ve isci surecleri toplami (hazirlik ekrani bunu gosterir)."""
    if not tum:
        with _kilit:
            return dict(_engellenen.most_common())
    toplam: Counter[str] = Counter()
    for d in engellenen_surecler():
        toplam.update({str(k): int(v) for k, v in d["engellenen"].items()})
    return dict(toplam.most_common())


# ---- ozellik matrisi -------------------------------------------------------

def _json(yol: Path):
    try:
        return json.loads(yol.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None


def _bolge_dosyalari(katalog: Path, dizin: Path, uzanti: str) -> dict:
    """Katalogdaki bolgelerden kacinin dosyasi diskte."""
    k = _json(katalog)
    if not isinstance(k, list):
        return {"tanimli": 0, "yerelde": 0, "bolgeler": []}
    var = [b["id"] for b in k if isinstance(b, dict) and (dizin / f"{b['id']}{uzanti}").exists()]
    return {"tanimli": len(k), "yerelde": len(var), "bolgeler": var}


def _uydu_modelleri() -> dict:
    try:
        from apps.road_damage.utils import model_kunyesi
    except Exception:  # noqa: BLE001
        return {"tanimli": 0, "yerelde": 0}
    tanimli = yerelde = 0
    for yol in sorted(model_kunyesi.KUNYE_DIZINI.glob("*.json")):
        tanimli += 1
        try:
            yerelde += model_kunyesi.agirlik_yolu(model_kunyesi.kunye_oku(yol.stem)).exists()
        except Exception:  # noqa: BLE001
            pass
    return {"tanimli": tanimli, "yerelde": yerelde}


def _yerel_dosyalar() -> dict:
    """Ozelliklerin dayandigi yerel dosyalar; yalniz var/yok ve sayi."""
    metin_modeli = BACKEND / "apps" / "disaster_nlp" / "models" / "2kveri"
    kamera = BACKEND / "apps" / "camera_detection" / "models"
    risk_modeli = BACKEND / "apps" / "earthquake_risk" / "models"
    try:
        from apps.road_damage.utils import yerel_yol

        yol_verisi = bool(yerel_yol.veri_var())
    except Exception:  # noqa: BLE001
        yol_verisi = False
    katalog = BACKEND / "apps" / "earthquake_risk" / "data" / "query.csv"
    return {
        "metinModeli": (metin_modeli / "config.json").exists(),
        "kameraModeli": (kamera / "catlak.pt").exists() or (kamera / "bina.pt").exists(),
        "riskModeli": risk_modeli.is_dir() and any(risk_modeli.glob("*.cbm")),
        "depremKatalogu": katalog.exists(),
        "yerelYolVerisi": yol_verisi,
        "toplanmaAlanlari": (BACKEND / "apps" / "road_damage" / "data" / "tum_turkiye_toplanma_alanlari.json").exists(),
        "uyduModeli": _uydu_modelleri(),
        "altlik": _bolge_dosyalari(VERI / "altlik" / "katalog.json", VERI / "altlik", ".json.gz"),
        "yuruyusAgi": _bolge_dosyalari(VERI / "yol_agi" / "katalog.json", VERI / "yol_agi", ".npz"),
        "aracAgi": _bolge_dosyalari(VERI / "yol_agi" / "arac" / "katalog.json", VERI / "yol_agi" / "arac", ".npz"),
    }


def _ozellik(ad, calisir, kosul=None, not_=None) -> dict:
    """calisir: "evet" | "kismen" | "hayir". kosul: yerel dosya hazir mi
    (None: dosyaya dayanmiyor)."""
    if kosul is False and calisir != "hayir":
        calisir = "hayir"
    return {"ozellik": ad, "internetsiz": calisir, "yerelVeriHazir": kosul, "not": not_}


def matris(y: dict | None = None) -> list[dict]:
    y = y or _yerel_dosyalar()
    altlik, yuruyus, arac, uydu = y["altlik"], y["yuruyusAgi"], y["aracAgi"], y["uyduModeli"]
    return [
        _ozellik("Giriş, hesaplar, roller", "evet", None, "Kimlik ve oturum yerel veritabanında."),
        _ozellik("SOS, ihbar, görev, ekip, bildirim", "evet", None,
                 "Yerel SQLite; canlı akış (SSE) aynı sunucudan. Merkeze eşitleme bağlantı gelince."),
        _ozellik("Metin analizi (sınıflandırma + adres)", "evet", y["metinModeli"],
                 "Model diskte; adres yerel dizinden (J-170), dışarı gitmez."),
        _ozellik("Fotoğraf / kamera tespiti (YOLO)", "evet", y["kameraModeli"], "Model diskte."),
        _ozellik("Deprem riski hesabı", "evet", y["riskModeli"] and y["depremKatalogu"],
                 "Model ve katalog diskte; katalog tazelemesi internet ister."),
        _ozellik("Deprem kataloğunu tazeleme", "hayir", None, DIS_SERVISLER["deprem_verisi"]),
        _ozellik("Deprem, fay, toplanma alanı katmanları", "evet", y["depremKatalogu"] and y["toplanmaAlanlari"], None),
        _ozellik("Harita altlığı", "kismen" if altlik["yerelde"] < altlik["tanimli"] else "evet",
                 altlik["yerelde"] > 0,
                 f"{altlik['yerelde']}/{altlik['tanimli']} bölge diskte; eksik bölge internetsiz açılmaz."),
        _ozellik("Yürüme rotası (kendi yol ağımız)", "kismen", yuruyus["yerelde"] > 0,
                 f"Yalnız yol ağı üretilmiş {yuruyus['yerelde']} bölgede: {', '.join(yuruyus['bolgeler']) or '—'}. "
                 "Diğer yerlerde yedek OSRM rotası internet ister."),
        _ozellik("Araç rotası (ekip güzergâhı)", "kismen", arac["yerelde"] > 0,
                 f"Yalnız {arac['yerelde']} bölgede: {', '.join(arac['bolgeler']) or '—'}."),
        _ozellik("Uydu hasar analizi", "hayir", None,
                 f"Uydu görüntüsü internetten gelir. Model {uydu['yerelde']}/{uydu['tanimli']} diskte; "
                 "sonuçlar merkezden eşitlemeyle gelir."),
        _ozellik("Tatbikat", "evet" if uydu_iscisi_gerekli() else "hayir", None,
                 "Önbellekteki görüntüyle koşar; internetsiz kipte uydu işçisi bellek için açılmaz "
                 "(QUAKEMIND_UYDU_ISCISI=1 açar)."),
        _ozellik("Uydu / drone görüntü karoları", "kismen", None,
                 "Daha önce açılmış OpenAerialMap ve Esri Wayback karoları sunucunun önbelleğinden "
                 "(analiz görüntüsüyle aynı kural, J-172). Google karoları lisansı gereği saklanmaz, internet ister."),
        _ozellik("Yol maskesi (analiz içinde)", "evet" if y["yerelYolVerisi"] else "hayir", y["yerelYolVerisi"],
                 "Yerel OSM kopyası (roads.gpkg) varsa; yoksa Overpass internet ister."),
    ]


def durum() -> dict:
    y = _yerel_dosyalar()
    return {"kip": etkin(), "ozellikler": matris(y), "yerelDosyalar": y}
