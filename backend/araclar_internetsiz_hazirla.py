"""Internetsiz gosterim icin hazirlik denetimi (J-193).

    python araclar_internetsiz_hazirla.py            # yalniz denetle (internet gerekmez)
    python araclar_internetsiz_hazirla.py --indir    # eksikleri Hugging Face'ten indir (internet gerekir)
    python araclar_internetsiz_hazirla.py --json     # makine okunur cikti

Denetlenenler: uydu, kamera ve metin modelleri, risk modeli ve deprem katalogu,
harita altligi, mahalle listesi, hizmet noktalari, yerel OSM yol verisi, yurume
yol agi, adres dizini, AFAD toplanma alanlari, goruntu onbellegi, konsol paketi
ve yerel HTTPS sertifikasi.

`--indir` yalniz Hugging Face'te duranlari indirir (uydu modeli, metin modeli,
altlik). Yerel OSM, yol agi ve adres dizini uretim betikleriyle kurulur; cikti
hangi komutun calistirilacagini yazar.

Cikis kodu: eksik kalem yoksa 0, varsa 1.
"""

import argparse
import json
import sys

import internetsiz
import internetsiz_hazirlik as hz

ISARET = {"var": "[ VAR ]", "uyari": "[UYARI]", "eksik": "[EKSIK]"}


def indir() -> None:
    """Hugging Face'te duranlari indirir. Hata veren kalem atlanir, sonra denetim gosterir."""
    if internetsiz.etkin():
        print("QUAKEMIND_INTERNETSIZ=1 iken indirme yapilmaz.", file=sys.stderr)
        return
    from apps.road_damage.utils import model_kunyesi

    def uydu():
        model_kunyesi.agirligi_hazirla(model_kunyesi.kunye_oku())

    def metin():
        from huggingface_hub import snapshot_download

        hz.METIN_MODELI_DIZINI.mkdir(parents=True, exist_ok=True)
        snapshot_download(repo_id="Utbird/EqTwitterTr", local_dir=str(hz.METIN_MODELI_DIZINI),
                          allow_patterns=list(hz.METIN_MODELI_DOSYALARI))

    def altlik():
        from uclar import altlik as a

        katalog = a._al("katalog.json")
        if katalog is None:
            raise RuntimeError("HF'te altlik katalogu yok")
        for ad in ("yerler.json", "hizmetler.json"):
            a._al(ad)
        for b in json.loads(katalog.read_text(encoding="utf-8")):
            a._al(f"{b['id']}.json.gz")

    adimlar = [("Uydu hasar modeli", uydu), ("Metin modeli", metin), ("Harita altligi", altlik)]
    for ad, f in adimlar:
        print(f"Indiriliyor: {ad}…", flush=True)
        try:
            f()
        except Exception as e:  # noqa: BLE001
            print(f"  atlandi: {e}", flush=True)


def main(argv=None) -> int:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--indir", action="store_true", help="Eksikleri Hugging Face'ten indir")
    p.add_argument("--json", action="store_true", help="JSON cikti")
    a = p.parse_args(argv)

    if a.indir:
        indir()
    kalemler = hz.denetle()
    ozet = hz.ozet(kalemler)
    if a.json:
        print(json.dumps({"kalemler": kalemler, "ozet": ozet}, ensure_ascii=False, indent=2))
    else:
        for k in kalemler:
            satir = f"{ISARET[k['durum']]} {k['ad']}: {k['ayrinti']}"
            if k["cozum"] and k["durum"] != "var":
                satir += f"\n          -> {k['cozum']}"
            print(satir)
        print(f"\nOzet: {ozet['var']} hazir, {ozet['uyari']} uyari, {ozet['eksik']} eksik.")
        if ozet["eksik"]:
            print("Eksik kalemler internetsiz CALISMAZ.")
    return 1 if ozet["eksik"] else 0


if __name__ == "__main__":
    sys.exit(main())
