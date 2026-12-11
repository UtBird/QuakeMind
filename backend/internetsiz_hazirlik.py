"""Internetsiz calisma icin gereken dosyalarin denetimi (J-193).

Yalniz dosya yollarina bakar; model YUKLEMEZ, agir kutuphane ice aktarmaz.
Ayni denetim iki yerde kullanilir:

* `araclar_internetsiz_hazirla.py` (komut satiri; `--indir` ile eksikleri
  internet varken Hugging Face'ten indirir),
* `GET /api/internetsiz/hazirlik` (konsol, koordinasyon).

`internetsiz.durum()` (ozellik matrisi) "hangi ozellik calisir" sorusunu
yanitlar; bu denetim "calismasi icin ne eksik ve hangi komutla kurulur"
sorusunu. Ikisi de yalniz diske bakar.

Her kalem: `ad`, `durum` ("var" | "eksik" | "uyari"), `ayrinti`, `cozum`.
"eksik" kalem varsa o ozellik internetsiz CALISMAZ; "uyari" calisir ama sinirli.
"""

from __future__ import annotations

import json
import time
from pathlib import Path

BACKEND = Path(__file__).resolve().parent
KOK = BACKEND.parent
VERI = BACKEND / "veri"
HAZIRLA = "python araclar_internetsiz_hazirla.py --indir"

METIN_MODELI_DIZINI = BACKEND / "apps" / "disaster_nlp" / "models" / "2kveri"
METIN_MODELI_DOSYALARI = ("config.json", "model.safetensors", "tokenizer.json", "tokenizer_config.json")
KAMERA_MODELLERI = BACKEND / "apps" / "camera_detection" / "models"
RISK_MODELI = BACKEND / "apps" / "earthquake_risk" / "models" / "risk_catboost.cbm"
DEPREM_KATALOGU = BACKEND / "apps" / "earthquake_risk" / "data" / "query.csv"
TOPLANMA = BACKEND / "apps" / "road_damage" / "data" / "tum_turkiye_toplanma_alanlari.json"
TATBIKAT_ALANLARI = BACKEND / "apps" / "road_damage" / "data" / "tatbikat_alanlari.json"
ALTLIK = VERI / "altlik"
YOL_AGI = VERI / "yol_agi"
ADRES_DIZINI = BACKEND / "metin_analizi" / "veri" / "adres_dizini.json.gz"  # depoda (J-170)
GORUNTU_ONBELLEGI = VERI / "goruntu_onbellek"
KONSOL_DIST = KOK / "konsol" / "dist"


def _kalem(ad: str, durum: str, ayrinti: str, cozum: str = "") -> dict:
    return {"ad": ad, "durum": durum, "ayrinti": ayrinti, "cozum": cozum}


def _json(yol: Path):
    try:
        return json.loads(yol.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None


def _uydu_modeli() -> dict:
    from apps.road_damage.utils import model_kunyesi

    ad = model_kunyesi.etkin_model_adi()
    try:
        yol = model_kunyesi.agirlik_yolu(model_kunyesi.kunye_oku(ad))
    except (FileNotFoundError, KeyError, ValueError) as e:
        return _kalem("Uydu hasar modeli", "eksik", f"Künye okunamadı: {e}", "modeller/uydu/ altına künye ekleyin")
    if yol.exists():
        return _kalem("Uydu hasar modeli", "var", f"{ad} ({yol.stat().st_size // (1 << 20)} MB)")
    # S-5: Internetsiz kipte uydu analizi zaten kapali (goruntu internetten
    # gelir); model yalniz onbellekteki goruntuyle tatbikat icin gerekir.
    # Yoklugu internetsiz calismayi durdurmaz: "uyari".
    return _kalem("Uydu hasar modeli", "uyari",
                  f"{ad} ağırlığı diskte yok (internetsiz kipte yalnız tatbikat için gerekir)", HAZIRLA)


def _kamera_modelleri() -> dict:
    eksik = [m for m in ("catlak.pt", "bina.pt") if not (KAMERA_MODELLERI / m).exists()]
    if not eksik:
        return _kalem("Kamera modelleri", "var", "catlak.pt, bina.pt")
    return _kalem("Kamera modelleri", "eksik", "Eksik: " + ", ".join(eksik),
                  "apps/camera_detection/models/ altına koyun")


def _metin_modeli() -> dict:
    eksik = [d for d in METIN_MODELI_DOSYALARI if not (METIN_MODELI_DIZINI / d).exists()]
    if not eksik:
        return _kalem("Metin modeli", "var", "BERTurk (2kveri)")
    return _kalem("Metin modeli", "eksik", "Eksik: " + ", ".join(eksik), HAZIRLA)


def _risk() -> list[dict]:
    kalemler = []
    if RISK_MODELI.exists():
        kalemler.append(_kalem("Risk modeli", "var", "risk_catboost.cbm"))
    else:
        kalemler.append(_kalem("Risk modeli", "eksik", "Model eğitilmemiş", "python araclar_risk_egit.py"))
    if DEPREM_KATALOGU.exists():
        gun = (time.time() - DEPREM_KATALOGU.stat().st_mtime) / 86400
        kalemler.append(_kalem("Deprem kataloğu", "var" if gun < 30 else "uyari",
                               f"Son tazeleme {gun:.0f} gün önce",
                               "" if gun < 30 else "İnternet varken konsoldan katalog tazeleyin"))
    else:
        kalemler.append(_kalem("Deprem kataloğu", "eksik", "query.csv yok", "İnternet varken katalog tazeleyin"))
    return kalemler


def _altlik() -> list[dict]:
    katalog = _json(ALTLIK / "katalog.json")
    if not katalog:
        kalemler = [_kalem("Harita altlığı", "eksik", "veri/altlik/katalog.json yok", HAZIRLA)]
    else:
        eksik = [b["id"] for b in katalog if not (ALTLIK / f"{b['id']}.json.gz").exists()]
        kalemler = [
            _kalem("Harita altlığı", "uyari" if eksik else "var",
                   f"{len(katalog) - len(eksik)}/{len(katalog)} bölge diskte"
                   + (f"; eksik: {', '.join(eksik[:8])}" + ("…" if len(eksik) > 8 else "") if eksik else ""),
                   HAZIRLA if eksik else ""),
        ]
    # hizmetler.json Hugging Face'te yok: Turkiye PBF'inden uretilir (J-50).
    for dosya, ad, ne, cozum in (
        ("yerler.json", "Mahalle listesi", "GPS yokken mahalle seçimi", HAZIRLA),
        ("hizmetler.json", "Hizmet noktaları", "hastane, eczane, itfaiye, polis",
         "turkey-latest.osm.pbf indirip python araclar_altlik_uret.py --hizmetler"),
    ):
        if (ALTLIK / dosya).exists():
            kalemler.append(_kalem(ad, "var", ne))
        else:
            kalemler.append(_kalem(ad, "eksik", f"{dosya} yok ({ne})", cozum))
    return kalemler


def _yol_verisi() -> list[dict]:
    from apps.road_damage.utils import yerel_yol

    kalemler = []
    if yerel_yol.veri_var():
        kalemler.append(_kalem("Yerel OSM yol verisi", "var", str(yerel_yol.YOLLAR.parent.name) + "/roads.gpkg"))
    else:
        kalemler.append(_kalem("Yerel OSM yol verisi", "eksik", "roads.gpkg yok; analiz Overpass'a gidemez",
                               "python araclar_osm_indir.py, ardından python araclar_yerel_osm_kur.py"))
    katalog = _json(YOL_AGI / "katalog.json") or []
    eksik = [b["id"] for b in katalog if not (YOL_AGI / f"{b['id']}.npz").exists()]
    if katalog and not eksik:
        kalemler.append(_kalem("Yürüme yol ağı", "var", f"{len(katalog)} bölge"))
    else:
        kalemler.append(_kalem("Yürüme yol ağı", "eksik" if not katalog else "uyari",
                               "Katalog yok" if not katalog else f"Eksik bölge: {', '.join(eksik)}",
                               "turkey-latest.osm.pbf indirip python araclar_yol_agi_uret.py"))
    return kalemler


def _adres_dizini() -> dict:
    if ADRES_DIZINI.exists():
        return _kalem("Adres dizini", "var", "metindeki adresi konuma çevirir")
    return _kalem("Adres dizini", "uyari", "Yok: metindeki adres konuma çevrilemez",
                  "python araclar_adres_dizini_kur.py")


def _toplanma() -> dict:
    if TOPLANMA.exists():
        return _kalem("AFAD toplanma alanları", "var", "Türkiye listesi")
    return _kalem("AFAD toplanma alanları", "eksik", "Liste dosyası yok", "Depodaki dosyayı geri getirin")


def _goruntu_onbellegi() -> dict:
    alanlar = _json(TATBIKAT_ALANLARI) or []
    sayi = len([p for p in GORUNTU_ONBELLEGI.glob("*.png") if ".yaziliyor" not in p.name]) \
        if GORUNTU_ONBELLEGI.exists() else 0
    ayrinti = (f"Önbellekte {sayi} görüntü; {len(alanlar)} tatbikat alanı tanımlı. "
               "İnternetsiz kipte tatbikat yalnız önbellekteki görüntüyle ve "
               "QUAKEMIND_UYDU_ISCISI=1 ile çalışır.")
    return _kalem("Uydu/drone görüntü önbelleği", "var" if sayi else "uyari", ayrinti,
                  "" if sayi else "İnternet varken tatbikat alanlarını bir kez koşun")


def _konsol() -> dict:
    if (KONSOL_DIST / "index.html").exists():
        return _kalem("Konsol paketi", "var", "konsol/dist")
    return _kalem("Konsol paketi", "eksik", "konsol/dist yok; sunucu konsolu veremez",
                  "cd konsol && npm ci && npm run build")


def _tls() -> dict:
    import yerel_tls

    d = yerel_tls.durum()
    yenile = "python araclar_yerel_sertifika.py --yeni-ca --otomatik (QR yeniden okutulur)"
    if d["hazir"] and (d.get("adKisiti") is False or d.get("amacKisiti") is False):
        return _kalem("Yerel HTTPS sertifikası", "uyari",
                      "CA eski sürüm (ad ya da kullanım amacı kısıtı yok): kurulduğu bilgisayarda başka "
                      "siteler, program ya da e-posta için sertifika imzalayabilir", yenile)
    if d["hazir"]:
        import yerel_ag

        disarida = [ip for ip in yerel_ag.yerel_ipler() if ip not in d["adlar"]]
        if disarida:
            # S-1: etkin nokta IP'si sertifikada yoksa telefon baglanamaz.
            return _kalem("Yerel HTTPS sertifikası", "uyari",
                          f"Bu makinenin şu IP'leri sertifikada yok: {', '.join(disarida)}",
                          "python araclar_yerel_sertifika.py --otomatik (CA korunur)")
        return _kalem("Yerel HTTPS sertifikası", "var",
                      f"Adresler: {', '.join(d['adlar'])}; bitiş {d['bitis']}")
    return _kalem("Yerel HTTPS sertifikası", "uyari", "Yok: telefonlar yalnız HTTP ile (debug) bağlanır",
                  "python araclar_yerel_sertifika.py --otomatik")


def _p2p() -> dict:
    """P2P alici ve duyuru anahtarlari (p2p_anahtar.py). Yoksa P2P ile gelen
    zarflar acilamaz (saklanir) ve duyuru imzalanamaz."""
    import p2p_anahtar

    d = p2p_anahtar.durum()
    if d["alici"] and d["duyuru"]:
        return _kalem("P2P anahtarları", "var", f"alıcı {d['alici'][-1]}, duyuru {d['duyuru'][-1]}")
    eksik = [t for t in ("alici", "duyuru") if not d[t]]
    return _kalem("P2P anahtarları", "uyari",
                  f"Yok: {', '.join(eksik)}. Telefonlar arası gelen zarflar açılamaz, duyuru imzalanamaz",
                  "Merkezden: python araclar_p2p_anahtar.py disari <dosya>; burada: "
                  "python araclar_p2p_anahtar.py ice <dosya> (ilk kurulumda: uret)")


def _hesaplar() -> dict:
    """S-13, O-3: hesaplar laptopun veritabanindadir; telefonun canli sunucudaki
    hesabi burada yoktur. Koordinasyon ve saha hesaplari ONCEDEN acilmali;
    afetzede misafir girer ya da kendi hesabini acar."""
    from depo import aktif_depo

    n = aktif_depo().etkin_rol_sayilari()
    koord = n.get("koordinator", 0) + n.get("yonetici", 0)
    saha = n.get("saha", 0)
    ayrinti = f"koordinasyon {koord}, saha {saha}, afetzede {n.get('afetzede', 0)}"
    komut = 'python araclar_kullanici.py ekle <eposta> "Ad Soyad" koordinator  (saha icin: saha)'
    if koord == 0:
        return _kalem("Hesaplar", "eksik", f"Konsola girecek koordinatör/yönetici hesabı yok ({ayrinti})",
                      'python araclar_kullanici.py ilk-yonetici <eposta> "Ad Soyad"')
    if saha == 0:
        return _kalem("Hesaplar", "uyari", f"Saha ekibi hesabı yok; ekip ekranına girilemez ({ayrinti})", komut)
    return _kalem("Hesaplar", "var", ayrinti + ". Hesaplar bu laptopa özeldir; canlı sunucudaki şifreler geçmez")


SAAT_TOLERANS_SN = 120


def _saat() -> dict:
    """O-5: internetsiz NTP yok. Laptop saati geri kaymissa yeni kayitlar
    eskilerin oncesine duser, SOS sirasi ve P2P gecikme olcumu bozulur.
    Sunucu dogru saati bilemez; yalniz kesin yanlisi yakalar: saat, veritabanindaki
    en yeni kayittan gerideyse. Telefon ve konsol saatiyle karsilastirma konsolda."""
    simdi = time.time()
    from depo import aktif_depo

    en_yeni = aktif_depo().en_yeni_kayit_zamani()
    yerel = time.strftime("%d.%m.%Y %H:%M", time.localtime(simdi))
    if en_yeni and en_yeni - simdi > SAAT_TOLERANS_SN:
        ileri = time.strftime("%d.%m.%Y %H:%M", time.localtime(en_yeni))
        return _kalem("Saat", "eksik",
                      f"Laptop saati geride: şimdi {yerel}, ama en yeni kayıt {ileri} tarihli",
                      "Laptopun tarih ve saatini elle düzeltin (telefonun saatine bakarak), sonra sunucuyu "
                      "yeniden başlatın")
    return _kalem("Saat", "var",
                  f"Laptop saati {yerel}. İnternetsiz saat eşitlenmez; telefonların saatiyle karşılaştırın "
                  "(konsol, tarayıcının saati 2 dakikadan fazla farklıysa uyarır)")


def denetle() -> list[dict]:
    """Butun kalemler. Bir kalemin denetimi hata verirse "uyari" olarak doner."""
    kalemler: list[dict] = []
    for f in (_uydu_modeli, _kamera_modelleri, _metin_modeli, _risk, _altlik, _yol_verisi,
              _adres_dizini, _toplanma, _goruntu_onbellegi, _konsol, _tls, _p2p, _saat, _hesaplar):
        try:
            sonuc = f()
        except Exception as e:  # noqa: BLE001 -- denetim hic cokmemeli
            sonuc = _kalem(f.__name__.strip("_"), "uyari", f"Denetlenemedi: {e}")
        kalemler.extend(sonuc if isinstance(sonuc, list) else [sonuc])
    return kalemler


def ozet(kalemler: list[dict]) -> dict:
    return {d: sum(1 for k in kalemler if k["durum"] == d) for d in ("var", "uyari", "eksik")}
