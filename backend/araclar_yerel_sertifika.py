"""Yerel HTTPS sertifikasi uretir -- G-17.

Internetsiz gosterimde (laptop sunucu + erisim noktasi) telefonlarin sunucuya
HTTPS ile baglanmasi icin. CA bir kez uretilir ve korunur; sunucu sertifikasi
laptopun erisim noktasindaki IP'si degisince yeniden uretilir.

    python araclar_yerel_sertifika.py --otomatik                   # bu makinenin butun yerel IP'leri (onerilen)
    python araclar_yerel_sertifika.py --ip 192.168.137.1          # Windows erisim noktasi
    python araclar_yerel_sertifika.py --ip 10.42.0.1               # Linux (NetworkManager)
    python araclar_yerel_sertifika.py --ip 192.168.137.1 --ad laptop.local
    python araclar_yerel_sertifika.py --yeni-ca ...                # CA'yi de yenile (QR yeniden okutulur)

Dosyalar `backend/veri/tls/` altindadir, depoya girmez. `yerel_ca.key` bu
laptoptan cikarilmamali.
"""

import argparse
import sys

import yerel_tls


def main(argv=None) -> int:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--ip", action="append", default=[], help="Sertifikaya eklenecek IP (birden cok verilebilir)")
    p.add_argument("--ad", action="append", default=[], help="Sertifikaya eklenecek ad (varsayilan: localhost, quakemind.local)")
    p.add_argument("--otomatik", action="store_true",
                   help="Bu makinenin butun yerel IP'lerini ve .local adini ekle (etkin nokta dahil; yerel_ag.py)")
    p.add_argument("--yeni-ca", action="store_true", help="Var olan CA'yi da yeniden uret")
    a = p.parse_args(argv)

    try:
        for ip in a.ip:
            import ipaddress

            ipaddress.ip_address(ip)
    except ValueError as e:
        print(f"Gecersiz IP: {e}", file=sys.stderr)
        return 2

    if a.otomatik:
        import yerel_ag

        bulunan = yerel_ag.yerel_ipler()
        print("Bulunan yerel IP'ler: " + (", ".join(bulunan) or "yok"))
        a.ip = list(dict.fromkeys([*a.ip, *bulunan]))
        ad = yerel_ag.mdns_adi()
        if ad:
            print(f"Bilgisayar adi (mDNS): {ad}")
            a.ad = list(dict.fromkeys([*a.ad, ad]))

    yeni = yerel_tls.ca_uret(zorla=a.yeni_ca)
    print("CA uretildi." if yeni else "Var olan CA kullaniliyor.")
    try:
        adlar = yerel_tls.sunucu_uret(a.ad, a.ip)
    except ValueError as e:
        print(f"Hata: {e}", file=sys.stderr)
        return 2
    d = yerel_tls.durum()
    if d["adKisiti"] is False or d["amacKisiti"] is False:
        print("UYARI: Bu CA eski surum (ad ya da kullanim amaci kisiti yok). Kuruldugu bilgisayarda "
              "baska siteler, program ya da e-posta icin sertifika imzalayabilir. Yenileyin: "
              "python araclar_yerel_sertifika.py --yeni-ca --otomatik (telefonlar QR'i yeniden okutur, "
              "CA'yi kurdugunuz bilgisayarlarda eskisini silip yenisini kurun).", file=sys.stderr)
    print(f"Sunucu sertifikasi: {yerel_tls.SUNUCU_SERTIFIKA}")
    print(f"  Adlar/IP'ler : {', '.join(adlar)}")
    print(f"  Bitis        : {d['bitis']}")
    print(f"  CA parmak izi: {d['caParmakIzi']}")
    if yeni:
        print("Not: CA yeni. Telefonlar konsoldaki QR kodu yeniden okutmali.")
    if not a.ip:
        print("Uyari: hic IP eklenmedi (--otomatik ya da --ip); telefonlar laptopa yalniz ad ile "
              "ulasabilirse baglanir.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
