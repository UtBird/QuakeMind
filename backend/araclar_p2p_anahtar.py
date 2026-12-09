"""P2P proje anahtarlari (p2p_anahtar.py).

    python araclar_p2p_anahtar.py uret                 # alici + duyuru anahtari uretir (ilk kurulum)
    python araclar_p2p_anahtar.py durum                # hangi anahtarlar var
    python araclar_p2p_anahtar.py acik [--json]        # uygulamaya gomulecek acik anahtarlar
    python araclar_p2p_anahtar.py disari <dosya>       # ozel anahtarlari tek dosyaya yazar (laptoplara)
    python araclar_p2p_anahtar.py ice <dosya>          # o dosyayi bu sunucuya kurar

Ozel anahtar dosyasi GIZLIDIR: elden (USB) tasinir, e-postayla ya da sohbetle
gonderilmez, depoya girmez. Kaybolursa: yeni anahtar uretilir, uygulama
guncellenir, eski anahtar bir sure sonra silinir (bkz. P2P_SOZLESMESI.md).
"""
import argparse
import json
import sys
from pathlib import Path

import p2p_anahtar


def main(argv=None) -> int:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    alt = p.add_subparsers(dest="komut", required=True)
    alt.add_parser("uret")
    alt.add_parser("durum")
    a = alt.add_parser("acik")
    a.add_argument("--json", action="store_true")
    d = alt.add_parser("disari")
    d.add_argument("dosya")
    i = alt.add_parser("ice")
    i.add_argument("dosya")
    g = p.parse_args(argv)

    if g.komut == "uret":
        for tur in p2p_anahtar.TURLER:
            print(f"{tur}: {p2p_anahtar.uret(tur)}")
        print(f"Dizin: {p2p_anahtar.dizin()}")
        print("Acik anahtarlar (uygulamaya gomulur): python araclar_p2p_anahtar.py acik")
        return 0
    if g.komut == "durum":
        d = p2p_anahtar.durum()
        for tur in p2p_anahtar.TURLER:
            print(f"{tur}: {', '.join(d[tur]) or 'YOK'}")
        return 0 if all(d.values()) else 1
    if g.komut == "acik":
        acik = p2p_anahtar.acik_anahtarlar()
        if g.json:
            print(json.dumps(acik, indent=2))
        else:
            for tur, liste in acik.items():
                for k in liste:
                    print(f"{tur} {k['id']} {k['acik']}")
        return 0
    if g.komut == "disari":
        paket = {}
        for tur in p2p_anahtar.TURLER:
            for aid, yol in p2p_anahtar._dosyalar(tur):
                paket[yol.name] = yol.read_text(encoding="ascii")
        if not paket:
            print("Anahtar yok; once: python araclar_p2p_anahtar.py uret", file=sys.stderr)
            return 1
        Path(g.dosya).write_text(json.dumps(paket, indent=2), encoding="ascii")
        print(f"{len(paket)} anahtar yazildi: {g.dosya}  (GIZLI: elden tasiyin, isiniz bitince silin)")
        return 0
    if g.komut == "ice":
        paket = json.loads(Path(g.dosya).read_text(encoding="ascii"))
        hedef = p2p_anahtar.dizin()
        hedef.mkdir(parents=True, exist_ok=True)
        kurulan = 0
        for ad, pem in paket.items():
            if not p2p_anahtar._AD.match(ad):
                print(f"Atlandi (bilinmeyen ad): {ad}", file=sys.stderr)
                continue
            yol = hedef / ad
            if yol.exists():
                continue
            yol.write_text(pem, encoding="ascii")
            kurulan += 1
        print(f"{kurulan} anahtar kuruldu: {hedef}")
        return 0
    return 2


if __name__ == "__main__":
    sys.exit(main())
