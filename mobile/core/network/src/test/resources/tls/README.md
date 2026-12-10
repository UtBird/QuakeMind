# Yerel TLS test fikstürü

`ParmakIziGuveniTest` için zincirler. Gerçek sunucunun CA üreticisiyle (`backend/yerel_tls.py`) geçici
klasörlerde üretildi; burada **yalnız açık sertifikalar** var, özel anahtar yok.

| Dosya | İçerik | Beklenen |
|---|---|---|
| `zincir_a.pem` | A CA'sının imzaladığı sunucu (192.168.137.1, 10.0.2.2) + A CA | A parmak iziyle kabul |
| `zincir_disari.pem` | A CA'sıyla ad kısıtı dışında (8.8.8.8) imzalanmış sunucu + A CA | ret (ad kısıtı) |
| `zincir_karisik.pem` | B'nin sunucusu + A CA | ret (imza) |
| `parmak_izleri.json` | A ve B CA'larının SHA-256 parmak izi | |

Sunucu sertifikası 397 gün geçerli (9 Aralık 2026'da üretildi). Süresi dolunca test düşer; yeniden üret:

```powershell
venv\Scripts\python.exe -I mobile\scripts\tls_fikstur.py mobile\core\network\src\test\resources\tls backend
```
