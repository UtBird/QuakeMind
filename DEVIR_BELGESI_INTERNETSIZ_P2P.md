# Devir belgesi: internetsiz çalışma ve P2P

**Tarih:** 9 Aralık 2026
**Kimden:** Furkan (sunucu, web, güvenlik, ağ) · **Kime:** Deha (Android); ekip bilgi için
**Dal:** `internetsiz-tamamlama` (UtBird'ün `feat/internetsiz-birlesik` dalının, b60b678, üstünde). Yerelde commit'li; **henüz push edilmedi.** Deha'nın kodu görebilmesi için push gerekiyor (bkz. §9).
**Etiketler:** `[K]` kodda ve testte var · `[Ö]` ölçüldü · `[T]` tasarım/öneri · `[Y]` yapılmadı

Bu belge tek başına okunabilsin diye yazıldı. Ayrıntılar şu belgelerde:

| Belge | Ne var |
|---|---|
| `mobile/docs/P2P_SOZLESMESI.md` | **P2P'nin bağlayıcı sözleşmesi**: zarf, imza metni, şifreleme, aracı kuralları, uçlar. Android bunu birebir uygular. |
| `mobile/docs/BACKEND_INTEGRATION.md` → "Yerel sunucu" | Laptop sunucuya bağlanma: QR biçimi, CA güveni, ağ seçimi, SOS tekrar koruması, il paketi |
| `INTERNETSIZ_VE_P2P_EKSIKLER.md` | Bütün eksiklerin kimlikli listesi (S-, P-S, A-, A-P, G-, N-, W-, O-); §1.1 güncel durum |
| `DEMO_CALISTIRMA.md` §8 | Laptopu internetsiz sunucu olarak açma ve test protokolü |

---

## 1. Tek paragrafta

İnternet kesilince **laptop sunucu olmaya devam ediyor**: telefonlar ve konsol laptopun Wi-Fi erişim noktasına bağlanıp SOS ve ihbar gönderiyor, koordinatör yerinde görüp ekip atıyor. Bunun üstüne **P2P** geliyor: laptopun menzili dışındaki telefonun SOS'u başka telefonlar üzerinden atlaya atlaya laptopa ulaşıyor; laptopun imzalı duyuruları da telefondan telefona yayılıyor. İnternet gelince laptop kayıtları merkeze gönderiyor. **Sunucu, web, güvenlik ve ağ tarafı hazır ve testten geçti. Android tarafının neredeyse tamamı yapılacak.** Hiçbir şey gerçek telefonla denenmedi.

```
              (internet yok)                              internet gelince
                    ✕                                            │
 Tel-C ··P2P·· Tel-B ··P2P·· Tel-A ──Wi-Fi/HTTPS── LAPTOP ──────────▶ MERKEZ
 (menzil dışı)  (aracı)      (menzilde)            (sunucu)          (eşitleme)
                                                      │
                                                   Konsol (koordinatör, tarayıcı)
```

## 2. Katman katman durum

| Katman | Laptop sunucu (S1) | P2P | Kimde |
|---|---|---|---|
| **Sunucu** | Hazır `[K]` | Sunucu tarafı hazır `[K]` | — |
| **Web (konsol + afetzede sayfası)** | Hazır `[K]`, tarayıcıda denendi | P2P'li SOS konsolda ayrı görünüyor `[K]`; tarayıcı P2P yapamaz | — |
| **Güvenlik** | Yerel HTTPS, kısıtlı CA, ağ koruması `[K]` | İmza + şifreleme + hız sınırı `[K]` | Android'in payı §4.4 |
| **Ağ** | Bütün IP'ler + `.local` adı sertifikada `[K]`; 8 cihaz sınırı | Telefon menzili ölçülmedi | — |
| **Android** | **Yapılacak** `[Y]` | **Yapılacak** `[Y]` | **Deha** |
| **Gerçek cihazla deneme** | Yapılmadı | Yapılmadı (yalnız benzetim) | Herkes |
| **Merkez sunucusu** | Kod var, kurulu merkez yok | — | Karar bekliyor |

---

## 3. Yapılanlar (sunucu, web, güvenlik, ağ)

### 3.1 Laptop sunucu
- **Kip:** `./start.sh --internetsiz` → HTTPS 8443, konsol aynı adresten, dış servise giden uçlar beklemeden 503 + `X-QuakeMind-Internetsiz: 1`. (UtBird'ün dalı.)
- **IP sorunu düzeldi (S-1):** Sertifikaya ve QR'a laptopun **bütün** yerel IP'leri giriyor, erişim noktası IP'si (`192.168.137.1` / `10.42.0.1`) ilk sırada; laptopun kendi `.local` adı (`<bilgisayaradı>.local`) da sertifikada ve QR'in son adresi. `start.sh` biri eksikse sertifikayı yeniler, CA korunur (telefonların QR'i yeniden okutması gerekmez).
- **SOS tekrar koruması:** `POST /api/sos` `Idempotency-Key` kabul ediyor (UtBird'ün dalı). Tablo artık 30 günde budanıyor (S-11).
- **İl paketi:** Hizmetler artık doğru ile atanıyor (komşu ilin hastanesi girmiyor); `ETag` + `If-None-Match` ile değişmeyen paket yeniden inmiyor (304).
- **Hazırlık denetimi** (`python backend/araclar_internetsiz_hazirla.py` ve konsolda): modeller, harita, sertifika, P2P anahtarları, **laptop saati**, **hesaplar** dahil 18 kalem. Bu laptopta: 16 hazır, 2 sınırlı, 0 eksik.
- **Yedek (O-6):** `python backend/araclar_yedek.py <USB klasörü> --her 10` → sunucu çalışırken tutarlı SQLite yedeği, döndürme, geri yükleme.
- **Sabit sürümler (S-12):** `pip install -r backend/requirements.txt -c backend/requirements-sabit.txt`.

### 3.2 Merkez–saha eşitlemesi
- Merkezin reddettiği kayıt artık kaybolmuyor; nedeniyle görünüyor, yeniden gönderilebiliyor (S-2).
- İnternetteki merkez için HTTPS zorunlu (S-6). Prova kayıtları `QUAKEMIND_ESITLEME_ESKI_KAYITLAR=gonderme` ile merkeze gitmiyor (S-7).
- Konsolda **Telefon bağlantısı › Merkez eşitlemesi** bölümü: bekleyen/reddedilen, merkezde sahadan gelenler (S-8).
- Aynı P2P zarfı iki ayrı laptoptan merkeze gelirse merkezde birbirine bağlanıyor (S-9, yalnız P2P için).

### 3.3 P2P, sunucu tarafı (Android'in konuşacağı taraf)
- `POST /api/p2p/aktar`: aracı telefon taşıdığı zarfları teslim eder. Sunucu imzayı doğrular, `mid` ile **aracılar arası tekilleştirir** (10 telefon aynı SOS'u getirse tek kayıt), içeriği açar, normal SOS/ihbar yolundan kaydeder. Atlama sayısı, gecikme, cihazın bir hesaba bağlı olup olmadığı kaydediliyor.
- Kayıtsız cihazın SOS'u **reddedilmiyor**, `p2p:<kid>` adına açılıyor ve konsolda "doğrulanmamış cihaz" yazıyor (gerçek SOS'u reddetmek sahtesini kabul etmekten kötü).
- `POST /api/p2p/cihaz`: cihaz anahtarını hesaba bağlar. `GET /api/p2p/anahtarlar`, `GET /api/p2p/duyurular`, `POST /api/p2p/duyuru`, `GET /api/p2p/olcum`.
- Konsoldan yayınlanan **acil bildirim** otomatik olarak imzalı P2P duyurusu da oluyor.
- Python referans uygulama: `backend/p2p_zarf.py`. Sabit test vektörü: `backend/tests/veri/p2p_vektor.json`.
- **Benzetim aracı:** `backend/araclar_p2p_simulasyon.py` telefonları ve aracıları benzetip gerçek uca teslim ediyor (`--yerel` ya da `--sunucu https://…`). Android bitmeden sunucuyu sınamak için.

### 3.4 Güvenlik
- Yerel CA: ad kısıtı (yalnız yerel adlar, özel IP'ler) + **amaç kısıtı** (yalnız sunucu sertifikası; kod imzalama ve e-posta sertifikası zincirde reddediliyor, OpenSSL ile ölçüldü `[Ö]`).
- Ağ koruması: internetsiz kipte ad çözümlemesi, `gethostbyname` ve doğrudan IP'ye bağlanma engelleniyor ve sayılıyor (API + işçiler).
- P2P: P-256 ECDSA imza, ECIES (ECDH + HKDF-SHA256 + AES-256-GCM) şifreleme; aracı içeriği okuyamaz, değiştiremez. Aracı başına 10 dakikada 120 istek; cihaz başına dakikada 6 SOS.

### 3.5 Web
- **Afetzede sayfası (tarayıcıdan):** SOS gidemezse tarayıcıda kuyruğa giriyor, aynı `Idempotency-Key` ile bağlantı gelince bir kez gidiyor. Tarayıcıda denendi: sunucu kapalıyken "bu telefonda kaydedildi" dedi, sunucu açılınca kendiliğinden gitti `[Ö]`.
- **Konsol:** P2P ile gelen SOS "Telefondan telefona geldi: N telefon üzerinden, gecikme" ve "doğrulanmamış cihaz" diye görünüyor (tarayıcıda görüldü). Telefon bağlantısı sayfası: QR, adresler, hazırlık, eşitleme, saat uyarısı (tarayıcıda görüldü). `qrcode` paketi kuruldu; `tsc`, token denetimi ve `npm run build` temiz.

### 3.6 Testler ve ölçümler
- Arka uç: **28 dosya, 284 test**, sistem Python'unda ve uygulamanın venv'inde hepsi geçti `[Ö]` (başlangıçta 237).
- P2P aktarım isteği (≤50 zarf), gerçek HTTP, bu laptop: p50 7,2 ms, p90 11,1 ms `[Ö]`. Benzetimde 545 kopya 50 kayda indi, çift kayıt yok `[Ö]`. **Teslim oranı benzetim varsayımıdır, saha ölçümü değildir.**

---

## 4. Deha için: Android işleri

### 4.1 Android'in bugünkü hâli (kodda baktım, 9 Aralık)

| Konu | Durum | Nerede |
|---|---|---|
| Sunucu adresi | Derlemeye gömülü (`BuildConfig.API_BASE_URL`); çalışırken değiştirilemiyor | `mobile/core/network/build.gradle.kts` |
| Düz HTTP | Release'te kapalı — **doğru, kapalı kalmalı** | `app/src/main/res/xml/network_security_config.xml` |
| İhbar kuyruğu | **Var** (Room + WorkManager + `Idempotency-Key`) — iyi temel | `sync/.../IncidentSyncWorker.kt` |
| SOS | **Kuyruk yok, `Idempotency-Key` yok.** Gidemezse "112'yi arayın" diyor, kaydı saklamıyor | `SosViewModel.sendSos()`, `BackendSosService.send` |
| SMS yedeği | **Var**: SOS ekranında konumlu hazır SMS (`smsto:`) | `SosScreen.kt` |
| QR okuma, yerel CA, sunucu seçimi | Yok | — |
| Bluetooth / Wi-Fi Direct / Nearby | Yok (kod ve izin yok) | — |
| SDK | minSdk 26, targetSdk 37 | `app/build.gradle.kts` |

### 4.2 Birinci öncelik: laptop sunucuya bağlanmak (P2P'den önce, P2P buna dayanıyor)

Sözleşme: `mobile/docs/BACKEND_INTEGRATION.md` "Yerel sunucu". Sunucu tarafı hazır.

| Sıra | İş | Ne yapılacak | Bitti sayılır |
|---|---|---|---|
| 1 | **A-6 SOS kuyruğu** | İhbardaki Room + WorkManager desenini SOS'a uygula. `Idempotency-Key` SOS basışında **bir kez** üretilir, bütün denemelerde aynı kalır (biçim: 8–128 karakter, `[A-Za-z0-9._:-]`, ör. `sos-<uuid>`). 409 = aynı anahtar farklı gövde (hata), 200 + `tekrar: true` = zaten kayıtlı. Kuyruk en çok 72 saat tutar. | Uçak kipinde SOS → kuyrukta; Wi-Fi gelince konsolda **tek** SOS |
| 2 | **A-1 QR okuyup yerel sunucu seçme** | QR: `{"tur":"quakemind-sunucu","s":1,"adresler":[…],"ca":"AA:BB:…"}`. `tur`/`s` bilinmiyorsa reddet. Adresleri sırayla `GET /api/hazir` ile dene, ilk yanıt vereni seç. | QR okutunca laptopa bağlanıyor |
| 3 | **A-2 Yalnız o adresler için yerel CA'ya güven** | Sunucunun gönderdiği zincirin kökü QR'deki SHA-256 parmak iziyle eşleşmeli; standart doğrulama (Conscrypt) ad kısıtını kendisi uygular. **TLS denetimi hiçbir durumda kapatılmaz**, `trustAll` yok. Canlı sunucu sistem CA'larıyla kalır. | Yanlış parmak izli QR'de bağlantı **reddediliyor** |
| 4 | **A-3 Sunucu seçimi ekranı** | "Canlı sunucu / Yerel sunucu (laptop)". Hangisine bağlı olduğu ekranda hep görünür. | — |
| 5 | **A-4 Sunucu başına ayrı oturum** | Canlı sunucunun jetonu yerel sunucuya **asla** gitmez. Kuyruktaki her kayıt hangi sunucuya ait olduğunu bilir. Yerel sunucuda misafir giriş ya da yerel hesap. | Jeton sızıntısı testi |
| 6 | **A-5 İsteği Wi-Fi ağına bağlama** | İnternetsiz Wi-Fi'da Android trafiği mobil veriye kaydırabilir. Yerel sunucu istekleri o Wi-Fi'a bağlanır (`Network.socketFactory` / `bindProcessToNetwork`). "Bağlı mı" denetimi internete değil sunucuya bakar. | Mobil veri açıkken bile laptopa gidiyor |
| 7 | **A-9 503 ayrı göster** | `503` + `X-QuakeMind-Internetsiz: 1` → "bu özellik internetsiz kullanılamıyor" (sunucuya ulaşılamadı değil). | — |
| 8 | **A-8 İl paketi** | `GET /api/il-paketi/{kod}` → Room. Güncel mi diye `If-None-Match: "<surum>"` gönder; 304 gelirse indirme. | Uçak kipinde toplanma alanı ve hastane görünüyor |
| 9 | **A-10 Harita** | Harita kütüphanesi karoları internetten çekiyor olabilir; internetsiz zemin boş kalabilir. Dene; gerekirse karolar laptoptan verilir (sunucuda karo vekili var). | — |
| 10 | **A-7 SMS yedeği** | Zaten var; kuyruk gidemezse SOS ekranında öne çıkar. | — |

### 4.3 İkinci öncelik: P2P (telefondan telefona)

Sözleşme: **`mobile/docs/P2P_SOZLESMESI.md`** (bağlayıcı). Sunucu tarafı hazır, test vektörü hazır.

| Sıra | İş | Not |
|---|---|---|
| 1 | **Önce test vektörü** | `backend/tests/veri/p2p_vektor.json`'daki zarfı Kotlin'de doğrula ve aç: imza metni, `kid`, HKDF, AES-GCM. Bu geçmeden taşıma katmanına geçme; geçerse sunucu da kabul eder. |
| 2 | **A-P6 Cihaz anahtarı** | P-256, Android Keystore'da üretilir, cihazdan çıkmaz. `kid` = SHA-256(65 baytlık açık nokta) ilk 16 bayt, base64url (dolgusuz). |
| 3 | **A-P3/A-P7 Zarf üretme** | `mid = <kid>.<sıra>`; sıra cihazda kalıcı, yeniden göndermede aynı. İçerik gömülü **alıcı** açık anahtarına şifrelenir (aracı okuyamaz). `ttl` imzaya girmez. Fotoğraf taşınmaz. |
| 4 | **A-P2/A-P4/A-P5 Sakla-ilet** | Room'da kendi ve aldığı zarflar. Aracı kuralları sözleşme §4: doğrula sonra taşı; görülen `mid`'leri 72 sa sakla; `ttl-1`; 24 sa sonra yayma; `kid` başına saatte 20 zarf. |
| 5 | **Teslim** | Laptopa/internete ulaşınca `POST /api/p2p/aktar`, 50'şer. `kabul` → bir daha gönderme; `tekrar-dene` → sakla; `red` → sil. 429 → bekle. |
| 6 | **Cihaz kaydı** | Oturum varken `POST /api/p2p/cihaz` (imza: `QM-P2P-CIHAZ-1\n<kullanıcı id>\n<pk>`, kullanıcı id `GET /api/oturum/ben`'den). Her sunucuda bir kez. Kayıtsız cihazın SOS'u da kabul edilir ama "doğrulanmamış" görünür. |
| 7 | **A-P1 Taşıma** | Öneri `[T]`: Google Nearby Connections (`P2P_CLUSTER`). Kısıt: Play Hizmetleri gerekir (bazı Huawei'lerde yok). |
| 8 | **A-P8 Duyuru** | `GET /api/p2p/duyurular`; yalnız gömülü **duyuru** anahtarıyla doğrulananı göster ve yay; `son` geçince sil. `kutu` tamsayı mikroderece. |
| 9 | **A-P9/A-P10 Pil ve izinler** | Android 12+: `BLUETOOTH_SCAN/ADVERTISE/CONNECT`; 13+: `NEARBY_WIFI_DEVICES`. İzin reddedilirse uygulama P2P'siz çalışmaya devam eder. Pil %20 altında yalnız kendi zarfını taşı. |
| 10 | **A-P11 Kullanıcıya gösterim** | "SOS'un 2 telefona iletildi, henüz merkeze ulaşmadı" ile "Merkeze ulaştı" ayrı. "Ulaştı" yalnız sunucu `kabul` dedikten sonra. |

**Anahtarlar hakkında önemli:** Gerçek proje anahtarı (alıcı + duyuru) **henüz üretilmedi**. Geliştirme için kendi laptopunda `python backend/araclar_p2p_anahtar.py uret` ile geliştirme anahtarı üret, açık anahtarları `python backend/araclar_p2p_anahtar.py acik --json` ile al ve uygulamaya geliştirme anahtarı olarak göm. Teslimden önce gerçek anahtar bir kez üretilip bütün laptoplara (`disari`/`ice`) kurulacak ve uygulamaya gömülecek (karar §8). Özel anahtar dosyası **asla** depoya, sohbete, e-postaya girmez.

### 4.4 Android'in uyması gereken güvenlik kuralları
- TLS doğrulaması kapatılmaz; yerel CA'ya **yalnız QR'deki adresler için** ve **yalnız parmak izi tutarsa** güvenilir.
- Canlı ve yerel sunucunun oturumları karışmaz (G-8).
- QR sahteciliğine karşı (G-7) öneri: parmak izinin ilk 8 hanesi telefonda gösterilsin, konsoldakiyle karşılaştırılsın.
- P2P'de kalıcı cihaz kimliği yayınlanmaz; Nearby uç adı rastgele ve periyodik değişir (G-14).
- Cihaz özel anahtarı Keystore'dan çıkmaz; zarf içeriği loglanmaz.

### 4.5 Android'i sunucuya karşı nasıl test edersin
1. Laptopta: `./start.sh --internetsiz` (ilk kez: `DEMO_CALISTIRMA.md` §8.1 hazırlık). Konsolda **Profil › Telefon bağlantısı** → QR.
2. Hesaplar laptopa özel: `python backend/araclar_demo_hesaplari.py` (yerel demo hesapları) ya da `python backend/araclar_kullanici.py ekle …`.
3. P2P'yi Android olmadan görmek için: `python backend/araclar_p2p_simulasyon.py --yerel` (sunucusuz) ya da çalışan laptopa karşı `--sunucu https://<IP>:8443 --ca backend/veri/tls/yerel_ca.crt --eposta <hesap>` (şifre `QM_SIM_SIFRE` ortam değişkeninden). **Benzetim gerçek SOS kaydı açar**, gösterim veritabanında koşma.
4. Teslim ölçümü: `GET /api/p2p/olcum?baslangic=<ms>` (koordinatör).
5. Protokol: `DEMO_CALISTIRMA.md` §8.4 (S1: laptop + erişim noktası; S2: telefon uçak kipinde). Sonuçlar tablosuna laptop modeli, telefon modelleri ve süreler yazılır.

---

## 5. Uç noktaları (Android'in kullanacağı)

| Uç | Oturum | Ne için |
|---|---|---|
| `GET /api/hazir` | yok | Adres yoklama; `internetsiz: true|false` |
| `GET /api/internetsiz` | var | Hangi özellik bu sunucuda çalışıyor (ölçülmüş) |
| `POST /api/sos` + `Idempotency-Key` | var | SOS (kuyruktan tekrar güvenli) |
| `GET /api/il-paketi/iller`, `GET /api/il-paketi/{kod}` | var | İl paketi; `ETag`/304 |
| `GET /api/oturum/ben` | var | Kullanıcı id (cihaz kaydı imzası için) |
| `POST /api/p2p/aktar` | var (misafir olabilir) | Taşınan zarfları teslim |
| `POST /api/p2p/cihaz` | var | Cihaz anahtarını hesaba bağla |
| `GET /api/p2p/anahtarlar` | yok | Alıcı ve duyuru açık anahtarları |
| `GET /api/p2p/duyurular?sonra=<ms>` | var | İmzalı duyurular |

---

## 6. Bilinen sorunlar ve riskler (mobil dışı, açık)

| Kimlik | Sorun | Etkisi | Ne yapılabilir |
|---|---|---|---|
| O-1 | **Hiçbir şey gerçek telefonla denenmedi** | Bütün "çalışır" ifadeleri tek makinede, testte | Android A-1…A-6 bitince ilk iş S1 protokolü |
| N-2 | Windows Mobil etkin nokta **en çok 8 cihaz** | Gösterimde 9. telefon bağlanamaz | Daha fazlası için router; IP'ler değişir, `start.sh` sertifikayı yeniler |
| N-4 | Windows etkin noktası "hiç internet yok"ken açılıyor mu denenmedi | Açılmazsa gösterim olmaz | Dene; açılmazsa router |
| N-7 | Android internetsiz Wi-Fi'dan çıkabilir | Telefon laptopa ulaşamaz | A-5 ile çözülür; denenmeli |
| N-8 | P2P menzili ve yoğunluğu ölçülmedi | Teslim oranı iddia edilemez | Gerçek telefonlarla ölçüm |
| N-5 | `.local` adını Android çözer mi bilinmiyor | Yalnız IP değişince önemli | QR'de IP'ler önce; denenmeli |
| N-6 | Yakalayıcı sayfa (captive portal) yok | Uygulaması olmayan biri Wi-Fi'a girince sayfa açılmaz | Windows etkin noktada mümkün değil; router ile |
| S-10 / O-7 | **Kurulu merkez sunucusu yok** | Eşitleme kodu var, gidecek yer yok | Karar §8 |
| S-9 | P2P dışı aynı olay iki laptoptan gelirse merkezde iki kayıt | Merkezde çift sayım | Yapılmadı |
| — | P2P cihaz kaydı sunucular arasında eşitlenmiyor | Telefon her sunucuda ayrı kayıt yapmalı | Sözleşmede yazılı |
| — | Laptopun alıcı anahtarı yoksa zarf "şifreli saklanır", merkez onu otomatik açmıyor | O SOS konsolda görünmez | Bütün laptoplara anahtar kurulmalı (hazırlık uyarır) |
| — | İmzalı duyuru geri çekilemez | Yanlış duyuru 24 sa telefonlarda kalır | Sürüm 2'de geri çekme duyurusu |
| G-1 kalan | Konusu `O=QuakeMind yerel` olan kod imzalama sertifikası OpenSSL'de geçer; Windows'ta denenmedi | CA anahtarı sızarsa | CA'yı Windows'a kurarken amaç olarak yalnız "Sunucu Kimlik Doğrulaması" seç |
| G-6 kalan | Windows'ta asyncio Proactor bağlantı yolu ağ korumasının dışında | Kazara dış istek kaçabilir | Güvenlik duvarı değildir; gerçek kullanımda OS güvenlik duvarı |
| G-2, G-3 | CA anahtarı ve veritabanı (konum, not) diskte şifresiz | Laptop kaybında kişisel veri | BitLocker; gösterimden sonra silme kuralı (KVKK) |
| G-4 | Erişim noktası parolasını bilen ağa girer | Misafir hesap açabilir (sınırlı) | Güçlü parola; açık/parolalı ağ kararı |
| O-8 | 8 GB laptopta bellek ölçülmedi | Tatbikat açıkken yetmeyebilir | Gösterimden önce ölç |
| O-4 | Enerji: laptop ve telefon şarjı, P2P pili hızlı tüketir | — | Gösterim planına yaz |
| — | Uydu analizi ve OSRM rotası internetsiz çalışmaz (bilerek 503) | — | Beklenen davranış |
| — | Kendi yürüme/araç yol ağımız yalnız 5 bölgede (J-197) | Diğer yerlerde rota internet ister | `turkey-latest.osm.pbf` (~600 MB) indirilip üretilmeli |
| — | Harita altlığı 14/82 bölge diskte | Eksik bölgede harita internetsiz açılmaz | `python backend/araclar_internetsiz_hazirla.py --indir` |

## 7. P2P sürüm 1'de bilerek yapılmayanlar
Fotoğraf P2P ile taşınmaz · "Güvendeyim" P2P'de yok · Yazılı ihbar P2P'de model incelemesinden geçmez · Duyuru geri çekilemez · Tarayıcıda P2P yok (tarayıcı Bluetooth/Wi-Fi Direct'e izin vermez).

## 8. Ekipten beklenen kararlar

| Konu | Neden önemli |
|---|---|
| **Gerçek P2P proje anahtarını kim, ne zaman üretecek ve nerede saklanacak** | Uygulamaya gömülecek; laptop çalınırsa değişim planı lazım |
| **Merkez sunucusunu kim, nerede çalıştıracak** (S-10) | Eşitlemenin gideceği yer yok |
| **Kapsam** (O-9): CLAUDE.md §10'da internetsiz çalışma "kapsamda" | Ekipçe onaylanmalı |
| **P2P'nin yeri** (O-10): başvurudaki P2P maddesi Pi'ye bağlı değil | Ya yapılacak (bu belge) ya danışmanla "yapılmadı" diye yazılacak |
| **Eski `origin/p2p-ozellikleri` dalı** (O-12): özel anahtar ve model dosyası commit'li | Temel alınmamalı; silinsin mi |
| Erişim noktası açık mı parolalı mı (G-4) | Gerçek kullanımda erişim/kötüye kullanım dengesi |
| Makalede dil (O-11) | Gerçek cihazla ölçülene kadar `[K]`/`[T]`; "internetsiz insanlar bilgiye ulaşıyor" denmez |

## 9. Sıradaki adımlar
1. **Furkan:** dalı push (Deha'nın kodu görmesi için), PR.
2. **Deha:** §4.2 sıra 1–6 (SOS kuyruğu, QR, CA güveni, oturum ayrımı, ağ bağlama).
3. **Birlikte:** gerçek telefonlarla S1 protokolü; sonuçlar `DEMO_CALISTIRMA.md` §8.4 tablosuna.
4. **Deha:** P2P test vektörü → cihaz anahtarı → zarf → sakla-ilet → Nearby.
5. **Birlikte:** iki-üç telefonla P2P menzil ve teslim ölçümü (`GET /api/p2p/olcum`).

## 10. Dosya haritası (bu işte eklenen/değişen)

| Alan | Dosyalar |
|---|---|
| P2P sunucu | `backend/uclar/p2p.py`, `backend/p2p_zarf.py`, `backend/p2p_anahtar.py`, `backend/araclar_p2p_anahtar.py`, `backend/depo/p2p_tablolari.py`, `backend/araclar_p2p_simulasyon.py` |
| Laptop sunucu | `backend/yerel_ag.py`, `backend/yerel_tls.py`, `backend/araclar_yerel_sertifika.py`, `backend/internetsiz.py`, `backend/internetsiz_hazirlik.py`, `backend/uclar/baglanti.py`, `backend/uclar/il_paketi.py`, `backend/karo_onbellegi.py`, `start.sh` |
| Eşitleme | `backend/esitleme.py`, `backend/depo/esitleme_tablolari.py`, `backend/uclar/esitleme.py` |
| İşletim | `backend/araclar_yedek.py`, `backend/requirements-sabit.txt` |
| Testler | `backend/tests/test_p2p.py`, `test_yedek.py`, `test_esitleme.py`, `test_internetsiz.py`, `test_internetsiz_gosterim.py`, `tests/veri/p2p_vektor.json` |
| Web | `konsol/src/afetzede/sosKuyrugu.ts`, `SosKarti.tsx`, `konsol/src/kimlik/EsitlemeBolumu.tsx`, `TelefonBaglantisi.tsx`, `konsol/src/veri/esitleme.ts`, `konsol/src/modlar/sos.tsx` |
| Belgeler | `mobile/docs/P2P_SOZLESMESI.md`, `mobile/docs/BACKEND_INTEGRATION.md`, `INTERNETSIZ_VE_P2P_EKSIKLER.md`, `DEMO_CALISTIRMA.md` §8, `MIMARI.md` §14, `EKSIKLER_VE_SORUNLAR.md` (J-195, J-199) |
