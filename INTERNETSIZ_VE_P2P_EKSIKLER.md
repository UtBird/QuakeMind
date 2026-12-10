# İnternetsiz çalışma ve P2P: hedef, bugünkü durum, eksikler

**Tarih:** 8 Aralık 2026 · **Güncelleme:** 9 Aralık 2026 (mobil dışındaki işler yapıldı, bkz. §1.1)
**Kapsam:** `feat/internetsiz-birlesik` dalının (UtBird, b60b678) incelemesi, `mobile/` ve `konsol/` kodunun bugünkü hâli.
**Etiketler:** `[K]` kodda var · `[Y]` yapılmadı · `[T]` tasarım önerisi · `[Ö]` ölçüldü (CLAUDE.md §1)

---

## 0. Ne istiyoruz (tek paragraf)

İnternet kesildiğinde **laptop sunucu olmaya devam etsin**: telefonlar ve konsol laptopun Wi-Fi'ına bağlanıp SOS ve ihbar göndersin, koordinatör yerinde görüp ekip atasın. Bunun üstüne **P2P** gelsin: laptopun Wi-Fi menzili dışındaki bir telefonun SOS'u ya da ihbarı, yakındaki başka telefonlar üzerinden atlaya atlaya laptopa ulaşsın. Tersi yönde de laptoptan gelen resmi bilgi (toplanma alanı, uyarı) telefondan telefona yayılsın. İnternet geri gelince laptop topladığı kayıtları merkeze göndersin.

```
              (internet yok)                         internet gelince
                    ✕                                       │
                    │                                       ▼
 Tel-C ··BLE/Wi-Fi Direct·· Tel-B ··· Tel-A ─Wi-Fi─ LAPTOP ─────▶ MERKEZ
 (menzil dışı)            (aracı)   (menzilde)    (sunucu)        (eşitleme)
                                                     │
                                                  Konsol
                                               (koordinatör)
```

Arkadaşımızın dalı bu resmin **laptop kısmını** (sağ yarısını) büyük ölçüde yapıyor. P2P kısmı (sol yarı) **hiç yok**.

---

## 1. Kısa durum tablosu

| Katman | Laptop sunucu (S1) | P2P |
|---|---|---|
| Sunucu | Büyük ölçüde var `[K]`; 3 hata düzeltilmeli | Yok `[Y]` |
| Güvenlik | Yerel HTTPS var `[K]`; CA'da açık var | Yok `[Y]` |
| Ağ | Erişim noktası + HTTPS var `[K]`; IP hatası, 8 cihaz sınırı | Yok `[Y]` |
| Android | **Yok** `[Y]`: QR, yerel sunucuya güven, SOS kuyruğu | Yok `[Y]` |
| Web (konsol) | Var `[K]`: QR ekranı, hazırlık listesi, rozet | Yok `[Y]` |
| Web (afetzede, tarayıcıdan) | Çalışır ama kuyruk ve tekrar koruması yok | Yok |
| Gerçek cihazla deneme | **Yapılmadı** | Yapılmadı |
| Merkez sunucusu | Kod var `[K]`, kurulu bir merkez yok | — |

**Bugün uçtan uca çalışan senaryo yok.** Laptop tarafı otomatik testlerden geçiyor (63/63, tek makine). Android uygulaması yerel sunucuya bağlanamıyor. Hiçbir şey gerçek telefonla denenmedi.

### 1.1 Güncelleme (9 Aralık 2026): mobil dışındaki işler

UtBird'ün dalının üstüne, Android dışındaki işler `internetsiz-tamamlama` dalında yapıldı. Android tarafı (A-, A-P maddeleri) Deha'da; onun için sözleşme `mobile/docs/P2P_SOZLESMESI.md`.

**Durum tablosu yeniden:**

| Katman | Laptop sunucu (S1) | P2P |
|---|---|---|
| Sunucu | Var `[K]`; S-1, S-2 ve küçükler düzeldi | Sunucu tarafı var `[K]`: aktarım ucu, imza, şifre, tekilleştirme, imzalı duyuru, ölçüm |
| Güvenlik | CA'ya amaç kısıtı eklendi `[K]` (OpenSSL ile ölçüldü); ağ koruması ham soketi de kapsıyor | İmza + şifreleme + hız sınırı `[K]` |
| Ağ | Bütün yerel IP'ler ve bilgisayarın `.local` adı sertifikada `[K]` | Telefon tarafı `[Y]` (Deha) |
| Android | `[Y]` (Deha) | `[Y]` (Deha) |
| Web (konsol) | Eşitleme ve merkez bölümü, P2P bilgisi, saat uyarısı `[K]` | P2P ile gelen SOS konsolda ayrı yazılır `[K]` |
| Web (afetzede) | SOS kuyruğu + tekrar koruma anahtarı `[K]` | Tarayıcıda P2P yok (W-10, tarayıcı izin vermez) |
| Gerçek cihazla deneme | **Yapılmadı** | **Yapılmadı**; yalnız benzetim |
| Merkez sunucusu | Kod var `[K]`, kurulu merkez yok (S-10) | — |

**Madde madde (nerede, nasıl doğrulandı):**

| Madde | Ne yapıldı | Nerede | Doğrulama |
|---|---|---|---|
| S-1 / N-1 | Bütün yerel IP'ler (etkin nokta önce) sertifikaya ve QR'e; `start.sh` hepsi sertifikada değilse yeniden üretir | `backend/yerel_ag.py`, `araclar_yerel_sertifika.py --otomatik`, `start.sh` | Test `[K]` |
| S-2 | Merkezin reddettiği kayıt "reddedildi" + neden; durumda görünür; yeniden gönderilir | `esitleme.py`, `depo/esitleme_tablolari.py`, `POST /api/esitleme/reddedilenleri-yeniden-dene` | Test `[K]` (eski merkez sürümü dahil) |
| S-3 / G-1 | CA'ya EKU=serverAuth + DirectoryName (`O=QuakeMind yerel`) + e-posta (`quakemind.invalid`) kısıtı; eski CA için uyarı | `yerel_tls.py` | OpenSSL ile ölçüldü `[Ö]`: kod imzalama (konu dışarıda), e-posta, istemci sertifikası reddedildi. Kalan risk: konusu `O=QuakeMind yerel` olan kod imzalama sertifikası geçer; Windows denenmedi → CA kurulurken amaç "yalnız sunucu" seçilmeli (DEMO §8.2) |
| S-4 | Engel sayacı API + uydu + metin işçilerinin toplamı | `internetsiz.py` (süreç başına dosya) | Test `[K]` |
| S-5 | Uydu modeli internetsiz kipte "uyarı" | `internetsiz_hazirlik.py` | Test `[K]` |
| S-6 / G-5 | İnternetteki merkez için `https` zorunlu; düz http yalnız yerel ağ adresinde | `esitleme.py` | Test `[K]` |
| S-7 | `QUAKEMIND_ESITLEME_ESKI_KAYITLAR=gonderme` ile prova kayıtları merkeze gitmez | `esitleme.py`, `esitleme_kur(eski_kayitlar=False)` | Test `[K]` |
| S-8 / W-2 / W-3 | Konsol **Telefon bağlantısı** ekranında "Merkez eşitlemesi" bölümü: düğümde bekleyen/reddedilen, "şimdi dene"; merkezde düğüm başına gelenler ve sahadan gelen SOS listesi | `konsol/src/kimlik/EsitlemeBolumu.tsx`, `konsol/src/veri/esitleme.ts` | `tsc` + token denetimi; tarayıcıda görülmedi |
| S-9 | Aynı P2P zarfı iki sahadan gelirse merkezde bağlanır (`p2p_mid` sütunu, indeksli) ve konsolda işaretlenir. P2P dışı aynı olay hâlâ ayrı kayıt `[Y]` | `depo/esitleme_tablolari.py` | Test `[K]` |
| S-11 | SOS tekrar anahtarları 30 günde budanır (açılışta) | `depo/sqlite_surucu.py`, `cekirdek.py` | Test `[K]` |
| S-12 | Sabit sürümler: `pip install -r requirements.txt -c requirements-sabit.txt`; `psutil` eklendi | `backend/requirements-sabit.txt` | Bu makinedeki tam test koşusunun ortamı |
| S-13 / O-3 | Hazırlık denetimi hesapları sayar: koordinasyon yoksa "eksik", saha yoksa "uyarı" | `internetsiz_hazirlik.py` | Test `[K]` |
| S-14 | Hizmet, en yakın AFAD toplanma alanının iline atanır (komşu ilin hastanesi girmez); `uretildi` kaynak verinin tarihi; `ETag` + 304 | `uclar/il_paketi.py` | Test `[K]`; Gaziantep kutuda 680 → ilde 660 hizmet |
| Karo budaması | İstek yolundan çıktı, arka planda tek budama | `karo_onbellegi.py` | Test `[K]` |
| P-S1…P-S8 | Aktarım ucu, araçlar arası tekilleştirme (`mid`), imza, kayıtsız cihaz için `p2p:<kid>` sahibi, atlama/gecikme kaydı, imzalı duyuru, aracı başına hız sınırı, ölçüm ucu | `uclar/p2p.py`, `p2p_zarf.py`, `p2p_anahtar.py`, `depo/p2p_tablolari.py` | 25 test `[K]` + sabit test vektörü (Android aynı vektörü doğrulamalı) |
| P2P duyuru | Konsoldan yayınlanan acil bildirim, anahtar varsa imzalı duyuru olur | `uclar/bildirim.py` | Test `[K]` |
| P2P benzetimi | Telefonları ve aracıları benzetip sunucuya gerçek uçtan teslim eden araç (`--yerel` ya da `--sunucu`) | `backend/araclar_p2p_simulasyon.py` | Test `[K]`; aşağıdaki ölçüm |
| W-4 | P2P ile gelen SOS konsolda "telefondan telefona, N telefon üzerinden, gecikme"; kayıtsız cihaz "doğrulanmamış" | `konsol/src/modlar/sos.tsx`, `uclar/sozlesme.py` (`p2p` alanı) | Tarayıcıda görüldü (benzetimle gelen SOS'lar, liste ve ayrıntı) |
| W-1 | `qrcode` kuruldu (kilit dosyasındaki sürümle); `tsc`, token denetimi ve `npm run build` temiz | `konsol/` | 9 Aralık `[Ö]` |
| W-6 | Metin "API ve işçiler" | `TelefonBaglantisi.tsx` | — |
| W-8 / W-9 | Afetzede web SOS'u: her basışa bir `Idempotency-Key`; gidemezse tarayıcıda kuyruk (72 sa), bağlantı gelince/sayfa öne gelince/artan aralıkla yeniden; kalıcı ret ayrı gösterilir | `konsol/src/afetzede/sosKuyrugu.ts`, `SosKarti.tsx` | Tarayıcıda denendi: API kapalıyken SOS "bu telefonda kaydedildi" dedi, kuyruğa girdi; API açılınca kendiliğinden gitti (`201`), kart "Bekliyor"a geçti, kuyruk boşaldı. Kalıcı ret yolu yalnız kodda |
| N-5 | Bilgisayarın kendi `.local` adı (Windows/avahi duyurur) sertifikada ve QR'in son adresi. `quakemind.local`'ı duyuran bir şey yok | `yerel_ag.mdns_adi()`, `uclar/baglanti.py` | Test `[K]`; telefonda `.local` çözümü denenmedi |
| G-6 | Ağ koruması `gethostbyname` ve ham soket `connect`'i de kapsar; merkez adının çözüldüğü IP serbest | `internetsiz.py` | Test `[K]`. Kalan: Windows asyncio Proactor yolu (`ConnectEx`) kapsanmıyor; güvenlik duvarı değildir |
| O-5 | Hazırlıkta saat denetimi (saat en yeni kayıttan gerideyse "eksik"); konsol tarayıcı–sunucu farkı 2 dk'yı geçerse uyarır | `internetsiz_hazirlik.py`, `TelefonBaglantisi.tsx` | Test `[K]` |
| O-6 | Çalışırken tutarlı yedek (SQLite yedek API), `quick_check`, en yeni N tutulur, geri yükleme eskiyi kenara alır | `backend/araclar_yedek.py` | Test `[K]`; 1,2 MB veritabanı 0,04 sn `[Ö]` |

**Ölçümler (bu laptop, 9 Aralık 2026, tek makine, TestClient):**

- P2P aktarım isteği (en çok 50 zarf; imza + şifre çözme + yazma): p50 30–47 ms, p90 47–73 ms `[Ö]`. Zarf başına ~4 ms (SOS) `[Ö]`.
- Arka uç testleri: 28 dosya, 284 test; hem sistem Python'unda hem uygulamanın venv'inde (cryptography 48, fastapi 0.136) hepsi geçti `[Ö]`.
- Aynısı gerçek HTTP ile, çalışan sunucuya (venv, `--sunucu`, 12 telefon): 30 istek, p50 7,2 ms, p90 11,1 ms; 48 kopya 4 kayda indi `[Ö]`.
- Benzetim (200 telefon, 2 km × 2 km, 300 adım, tohum 7): 50 zarf üretildi, 545 kopya teslim edildi, sunucu 50 kayda indirdi, çift kayıt yok `[Ö]` (sunucu davranışı). Teslim oranı ve atlama dağılımı **benzetimin varsayımlarına** bağlıdır, saha ölçümü değildir `[T]`.

**Hâlâ açık (mobil dışı):**

| Madde | Neden açık |
|---|---|
| S-10 / O-7 | Merkez sunucusu kurulu değil; kim, nerede çalıştıracak kararı. |
| N-6 | Yakalayıcı sayfa (captive portal) yok: erişim noktası DNS'ini yönetmek gerekir, Windows Mobil etkin noktada mümkün değil; router ile yapılabilir. |
| G-2, G-3 | CA anahtarı ve veritabanı diskte şifresiz: BitLocker önerisi, gösterimden sonra silme kuralı (KVKK) — işletim kararı. |
| O-1, O-8 | Gerçek cihazla deneme ve 8 GB laptopta bellek ölçümü yapılmadı. |
| O-9, O-10, O-12 | Ekip kararları (§11). |
| Tarayıcıda doğrulama | SOS kuyruğu, P2P satırı ve **Telefon bağlantısı** sayfası (QR, `.local` adresi, saat ve hesap kalemleri, eşitleme kapalı hâli) tarayıcıda görüldü. Merkez ve düğüm hâlleri yalnız testte; saat farkı uyarısı tetiklenmedi. |

---

## 2. Arkadaşımızın dalında ne var (laptop sunucu kısmı)

Ayrıntı için dalın commit mesajı ve `DEMO_CALISTIRMA.md` §8'e bakın. Kısaca:

| Parça | Dosya | Ne yapıyor |
|---|---|---|
| İnternetsiz kip | `backend/internetsiz.py` | `./start.sh --internetsiz`. İnternet isteyen uçlar beklemeden 503 döner. Model ve harita yalnız diskten okunur. Dışarı çıkan istek engellenir ve sayılır. Uydu işçisi açılmaz (~1,2 GB bellek kazancı). |
| Özellik listesi | `GET /api/internetsiz` | Bu makinede hangi özelliğin internetsiz çalıştığını diske bakarak söyler. |
| Hazırlık denetimi | `araclar_internetsiz_hazirla.py`, `GET /api/internetsiz/hazirlik` | İnternet kesilmeden önce eksik dosyaları ve kurulum komutlarını listeler. |
| Yerel HTTPS | `backend/yerel_tls.py` | Laptopa özel CA üretir, sunucu 8443'te HTTPS ile dinler. CA'da ad kısıtı var. |
| Konsol aynı adresten | `backend/konsol_sunucusu.py` | Derlenmiş konsolu API ile aynı adresten verir. |
| Telefon bağlantısı | `GET /api/baglanti`, konsolda Profil › Telefon bağlantısı | QR: laptopun adresleri ve CA parmak izi. Parola yok. |
| SOS tekrar koruması | `POST /api/sos` + `Idempotency-Key` | Kuyruktan tekrar gelen SOS yeni çağrı açmaz. |
| İl paketi | `GET /api/il-paketi/...` | Bir ilin toplanma alanları ve hizmet noktaları tek yanıtta. |
| Merkez–saha eşitlemesi | `backend/esitleme.py` | İnternet gelince SOS, ihbar, hasar ve kapanma merkeze gider; hasar ve kapanma merkezden gelir. |

**Laptopa bağlı telefon internetsiz ne yapabilir** (veriler laptopta hazırsa):

- **Çalışır:** giriş, SOS, yazılı/fotoğraflı/ihtiyaç ihbarı, metin analizi, fotoğraf tespiti, konsolda canlı akış, ekip atama, toplanma alanları, deprem riski hesabı.
- **Kısmen çalışır:** harita altlığı (indirilmiş bölgeler), yürüme ve araç rotası (yol ağı üretilmiş 5 bölge), uydu karoları (önceden açılmışlar), tatbikat (önbellekteki görüntü).
- **Çalışmaz:** uydu hasar analizi, OSRM yedek rotası, deprem kataloğunu tazeleme, merkeze bilgi gitmesi (internet gelene kadar).

### 2.1 Dal incelemesi: neyi doğruladık, iyi yanlar

**Test sonuçları** (8 Aralık 2026, tek Windows makine, Python 3.10, dalın ayrı bir kopyası):

| Ne | Sonuç | Not |
|---|---|---|
| Dalın yeni testleri: `test_internetsiz`, `test_esitleme`, `test_internetsiz_gosterim` | **63/63 geçti** | Gerçek TLS el sıkışması ve ad kısıtı testi dahil |
| Dalın etkilediği eski testler: `test_depo_eszamanlilik`, `test_hiz_siniri`, `test_akis_rolleri`, `test_uc_yetkileri`, `test_tatbikat_bitir`, `test_road_damage_api`, `test_islem_kaydi` | **Hepsi geçti** | |
| `test_kapanma_durum` | 2 test düşüyor | **Taban commit'te (48aeae7) de aynı şekilde düşüyor**, bu dalın getirdiği bir hata değil. Büyük olasılıkla temiz kopyada veri eksikliği. |
| CA ad kısıtı (OpenSSL 3.5.5 ile elle) | Web sitesi sertifikası reddedildi; kod imzalama ve e-posta sertifikası kabul edildi | Bkz. G-1 |
| Konsol sunumu (uygulamanın yol listesi çıkarıldı) | `/api` dışındaki tek GET yolu `/` | Konsol başka bir API yolunu ezmiyor |
| Konsol derlemesi (`npm run build`, `tsc`) | **Denenmedi** | Yeni `qrcode` paketi kurulu değildi; indirme yapılmadı (W-1) |
| Gerçek telefon, ikinci bilgisayar, erişim noktası | **Denenmedi** | Arkadaşımızın commit mesajında da "gerçek telefonla deneme yapılmadı" yazıyor |

Arkadaşımızın commit mesajındaki ölçümler (kendi makinesinde, bizim tekrarlamadığımız): bütün arka uç testleri 234/234, SOS yazması eşitlemeyle 0,045 → 0,078 ms, internetsiz kipte arka uç belleği 3130 → 2645 MB, metin modeli ısınması 67 sn.

**İyi yanlar:**

- **SOS tekrar koruması doğru kurulmuş.** İhbardaki desenin aynısı: kontrol yazma kilidi içinde, aynı anahtar farklı gövdeyle gelirse 409, eşzamanlı tekrar için test var.
- **Konsol sunumu güvenli.** Dizin dışına çıkma (`../`) engelli; uzantılı ama olmayan dosya için `index.html` yerine 404 dönüyor.
- **Yeni uçların hepsinde yetki kontrolü var** (`Depends`). Bağlantı ve hazırlık bilgisi yalnız koordinasyona açık. QR parola ya da jeton taşımıyor.
- **Eşitlemede tatbikat verisi iki yönde de dışarıda.** SQL parametreli; tablo ve sütun adları sabit listelerden geliyor.
- **Dürüst sınır notları.** Ağ korumasının güvenlik duvarı olmadığı, telefonla deneme yapılmadığı, açık kalanlar commit mesajında açıkça yazılı.
- **Ad kısıtı web siteleri için gerçekten çalışıyor.** Yerel CA ile banka sitesi taklit edilemiyor (yalnız kod imzalama ve e-posta açık, G-1).
- **Yoklama gerekçeli.** Eşitlemedeki 30 sn'lik döngü sunucudan sunucuya; CLAUDE.md §4'ün arayüz yasağına neden takılmadığı yazılmış.

**Ek küçük not:** Karo önbelleği temizliği (`karo_onbellegi.buda()`) her 200 yazmada bir, istek sırasında bütün karo klasörünü tarıyor. Önbellek büyüyünce o istek yavaşlar; arka plana alınabilir.

---

## 3. Sunucu tarafı eksikleri

### 3.1 Birleştirmeden önce düzeltilmeli (dal incelemesinden)

**S-1. Erişim noktası IP'si sertifikaya girmeyebilir.** `start.sh` → `get_lan_ip`
IP önce `8.8.8.8` yönüyle bulunuyor. Windows'ta Mobil etkin nokta genelde başka bir bağlantı (Wi-Fi/Ethernet) ister. O durumda bulunan IP o bağlantının IP'si olur, erişim noktasının `192.168.137.1` adresi değil. Erişim noktası IP'si sertifikada olmadığı için QR'den çıkar ve telefon bağlanamaz.
→ Sertifikaya bilgisayarın **bütün özel ağ IP'leri** eklensin (`uclar/baglanti.py` → `_yerel_ipler()` zaten buluyor).

**S-2. Eşitlemede reddedilen kayıt sessizce kayboluyor.** `esitleme.py` → `Esitleyici.gonder`
Merkezin reddettiği kayıtlar da "gönderildi" işaretleniyor. Yorumda "günlüğe yazılır" diyor ama kayıt satırı yok. Reddedilen bir SOS merkeze hiç ulaşmaz ve kimse görmez.
→ Reddedilenler ayrı bir durumla işaretlensin, sayısı `/api/esitleme/durum`'da görünsün.

**S-3. CA kod imzalama ve e-posta sertifikası imzalayabiliyor.** Güvenlik bölümünde (5.1) anlatılıyor.

### 3.2 Laptop sunucu için kalan işler

| No | Eksik | Neden önemli |
|---|---|---|
| S-4 | Engellenen dış istek sayacı yalnız API sürecini sayıyor, işçileri saymıyor | DEMO S1 adım 8'in "dışarı çıkılmadı" ölçütü bu sayaca dayanıyor. İşçiler de sayılmalı ya da metin "API süreci" diye daraltılmalı. |
| S-5 | Hazırlık denetimi uydu modelini "eksik" sayıyor | Bu kipte uydu analizi zaten kapalı. "Uyarı" olmalı, yoksa "0 eksik" ölçütü yanıltıcı. |
| S-6 | Eşitleme `http://` adresine izin veriyor | Düğüm anahtarı şifresiz gider. Yerel IP dışında `https` zorunlu olmalı. |
| S-7 | İlk eşitlemede laptoptaki **bütün eski** SOS ve ihbar merkeze gidiyor | Prova yapılmış laptopta prova kayıtları gerçek gibi merkeze gider. Ya bayrak ya belge uyarısı. |
| S-8 | Merkez konsolunda gelen kayıtların ekranı yok (J-195) | Merkez yalnız `GET /api/esitleme/gelen` ile görüyor. |
| S-9 | İki düğüm aynı olayı bildirirse merkezde iki kayıt (J-195) | Tekilleştirme yok. |
| S-10 | Kurulu bir merkez sunucusu yok | Eşitleme kodu var ama gönderecek yer yok. Kim, nerede çalıştıracak? |
| S-11 | `sos_istemci_anahtarlari` tablosu hiç budanmıyor | Küçük ama sınırsız büyür. |
| S-12 | `requirements.txt` sürüm sabitlemiyor | Temiz kurulum en yeni paketleri çeker; laptopta kurulum bozulabilir. |
| S-13 | Hesaplar laptopun veritabanında | Telefonun canlı sunucudaki hesabı laptopta yok. Koordinatör ve saha hesapları laptopta **önceden** açılmalı; afetzede misafir girer. |
| S-14 | İl paketi küçükleri | `uretildi` zamanı önbellek yüzünden donuyor; il kutusu dikdörtgen olduğu için komşu ilin hastaneleri de giriyor. |

### 3.3 P2P için sunucuda gerekenler `[Y]`

Bunların hiçbiri yok.

| No | İş | Ayrıntı |
|---|---|---|
| P-S1 | **Aktarılmış kayıt ucu** | Bugün `POST /api/sos` gönderenin kendi hesabıyla çalışıyor. P2P'de SOS'u laptopa **başkasının telefonu** getirir. Kaydın asıl sahibi (çıkış cihazı) ile getiren (aracı) ayrı tutulmalı. |
| P-S2 | **Genel tekilleştirme** | Bugünkü `Idempotency-Key` kullanıcı başına tutuluyor (`kullanici_id + anahtar`). Aynı SOS'u üç farklı aracı getirirse **üç çağrı açılır**. Anahtar çıkış cihazına bağlı ve küresel olmalı (ör. `cihaz_kimligi + sıra`). |
| P-S3 | **İmza doğrulama** | Aracı telefon SOS'u değiştirmemeli, sahte SOS üretmemeli. Sunucu imzayı doğrulamalı (bkz. 5.3). |
| P-S4 | **Çıkış cihazının kimliği** | Menzil dışındaki telefonun laptopta hesabı olmayabilir. "Hiç görülmemiş cihazdan aktarılan SOS" nasıl kaydedilir, nasıl gösterilir? Kural yazılmalı. |
| P-S5 | **Gecikme ve yol bilgisi** | Kayıtta oluşma zamanı, laptopa varış zamanı, kaç atlamayla geldiği. Konsol "8 dk önce, 3 telefon üzerinden geldi" diyebilmeli. Konumun yaşı ayrıca gösterilmeli. |
| P-S6 | **Aşağı yönde imzalı duyuru** | Laptop resmi bilgiyi (toplanma alanı değişikliği, uyarı) kendi anahtarıyla imzalar, telefonlar yayar. Telefon imzayı QR'den aldığı anahtarla doğrular. |
| P-S7 | **Sel koruması** | Tek bir cihazdan gelen aşırı sayıda aktarılmış kayıt sınırlanmalı. Bugünkü hız sınırı kullanıcı ve IP başına; P2P'de IP hep aracının IP'si olur. |
| P-S8 | **Teslim ölçümü** | Başvurudaki "P2P mesajlaşma %90+ başarı" ölçütü için sunucu her aktarılmış kaydın yolunu kaydetmeli (bkz. 9). |

---

## 4. Android eksikleri

Bugünkü durum (8 Aralık, `mobile/`):

- Sunucu adresi derlemeye gömülü (`core/network/build.gradle.kts`, `BuildConfig.API_BASE_URL`). Çalışırken yerel sunucu seçilemiyor.
- Release sürümde düz HTTP kapalı (`network_security_config.xml`). Bu doğru, kapalı kalmalı.
- **İhbar** için çevrimdışı kuyruk var `[K]`: Room (`IncidentEntity`), WorkManager (`IncidentSyncWorker`), `Idempotency-Key`. Bu iyi bir temel.
- **SOS için kuyruk yok** `[K]`: `SosViewModel.sendSos()` doğrudan gönderiyor. Başarısız olursa "112'yi arayın" diyor, kaydı saklamıyor, `Idempotency-Key` göndermiyor (`BackendSosService.send`).
- Bluetooth, Wi-Fi Direct, Nearby ve QR okuma için kod ya da izin yok.

### 4.1 Laptop sunucuya bağlanmak için (J-196; görev numaraları dalın belgesinden)

| No | İş | Ayrıntı |
|---|---|---|
| A-1 (G-16) | **QR okuyup yerel sunucuyu seçme** | QR biçimi `mobile/docs/BACKEND_INTEGRATION.md` "Yerel sunucu" bölümünde. Adresler sırayla denenir (`GET /api/hazir`). |
| A-2 (G-16) | **Yalnız o adresler için yerel CA'ya güven** | Zincirin kökü QR'deki parmak iziyle eşleşmeli. Sistem CA'ları canlı sunucu için aynen kalır. TLS denetimi hiçbir koşulda kapatılmaz. |
| A-3 | **Sunucu seçimi ekranı** | "Canlı sunucu / yerel sunucu". Hangisine bağlı olduğu ekranda hep görünmeli. |
| A-4 | **Sunucu başına ayrı oturum** | Canlı sunucunun jetonu yerel sunucuya gönderilmez. Kuyruktaki her kayıt hangi sunucuya ait olduğunu bilir. |
| A-5 (G-19) | **İsteği doğru ağa bağlama** | İnternetsiz Wi-Fi'da Android trafiği mobil veriye yönlendirebilir. Yerel sunucu isteği o Wi-Fi ağına bağlanmalı (`Network.socketFactory` / `bindProcessToNetwork`). |
| A-6 (G-21, G-23) | **SOS kuyruğu** | İhbardaki Room + WorkManager deseni SOS'a da uygulanmalı. Anahtar SOS basışında bir kez üretilir, bütün denemelerde aynı kalır. |
| A-7 (G-23) | **SMS yedeği** | Hiçbir sunucuya ulaşılamazsa hazır SMS metni (konum dahil) ve 112 yönlendirmesi. |
| A-8 (G-22) | **İl paketini cihazda saklama** | Bağlantı varken indirilir, Room'da durur. Toplanma alanı ve hastane internetsiz de görünür. |
| A-9 | **503 + `X-QuakeMind-Internetsiz: 1` yanıtını ayrı göstermek** | "Sunucuya ulaşılamadı" değil, "bu özellik internetsiz kullanılamıyor". |
| A-10 | **Haritanın internetsiz hâli** | **10 Aralık 2026, kapandı `[K]`:** yerel sunucudayken zemin `/api/altlik` paketinden telefonda çiziliyor (`mobile/app/.../feature/map/altlik/`); emülatörde denendi. |
| A-11 | **Farklı cihazlarda deneme** | En az iki marka ve iki Android sürümü. |

### 4.2 P2P için (10 Aralık 2026: A-P1…A-P11 kodda `[K]`, iki telefonla denenmedi; durum `DEVIR_BELGESI_INTERNETSIZ_P2P.md` §4.3)

| No | İş | Ayrıntı |
|---|---|---|
| A-P1 | **Taşıma katmanı** | Öneri `[T]`: Google Nearby Connections API. Bluetooth/BLE ve Wi-Fi Direct arasında kendisi seçer, internet istemez. **Kısıt:** Google Play Hizmetleri gerekir; Play Hizmetleri olmayan telefonlarda (ör. bazı Huawei modelleri) çalışmaz. Alternatif: doğrudan BLE + Wi-Fi Direct (çok daha fazla iş). |
| A-P2 | **Sakla ve ilet kuyruğu** | Telefon kendi kayıtlarını ve aldığı aktarılmış kayıtları Room'da saklar. Laptopa ya da internete ulaşınca gönderir, sonra başka telefona da verir. |
| A-P3 | **Mesaj biçimi** | Küçük ve sabit: çıkış cihaz kimliği, sıra no, tür, konum, konum zamanı, öncelik, kısa metin, kalan atlama sayısı (TTL), imza. **Fotoğraf P2P'de taşınmaz.** |
| A-P4 | **Tekilleştirme** | Aynı mesaj birçok telefondan gelecek. Görülen kimlikler tutulur, ikinci kez yayılmaz. |
| A-P5 | **Atlama ve süre sınırı** | TTL (ör. en çok N atlama) ve yaş sınırı; eski mesaj sonsuza kadar dolaşmaz. |
| A-P6 | **Cihaz anahtarı ve imza** | Her kurulum kendi anahtar çiftini üretir (Android Keystore), mesajlarını imzalar. Bkz. 5.3. |
| A-P7 | **İçerik şifreleme** | Aracı telefon, başkasının SOS metnini ve konumunu okuyamamalı. Mesaj, QR'den alınan sunucu açık anahtarıyla şifrelenir; yalnız laptop açar. |
| A-P8 | **Aşağı yönde duyuru** | Laptop imzalı duyurusu telefonlarda doğrulanır ve yayılır. |
| A-P9 | **Pil ve arka plan** | Sürekli tarama pili hızla bitirir. Ön plan servisi + aralıklı tarama + pil düşükken yalnız kendi SOS'unu taşıma. Android'in arka plan kısıtları ayrıca denenmeli. |
| A-P10 | **İzinler** | Android 12+: `BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT`; Android 13+: `NEARBY_WIFI_DEVICES`; eski sürümlerde konum izni. İzin reddedilirse uygulama yine çalışmalı (P2P'siz). |
| A-P11 | **Kullanıcıya gösterim** | "SOS'un 2 telefona iletildi, henüz merkeze ulaşmadı" / "Merkeze ulaştı" ayrımı. Ulaştı denmeden önce sunucu onayı şart. |

---

## 5. Güvenlik eksikleri

### 5.1 Laptop sunucu

| No | Eksik | Ayrıntı ve öneri |
|---|---|---|
| G-1 | **CA kod imzalama ve e-posta sertifikası imzalayabiliyor** | Denendi (OpenSSL 3.5.5): CA ile `www.banka.com.tr` için imzalanan sertifika **reddedildi** (ad kısıtı çalışıyor). Ama kod imzalama ve `destek@banka.com.tr` için e-posta sertifikası **OK** aldı. CA güvenilir kök olarak kurulmuş bir Windows'ta anahtar sızarsa sahte imzalı program "doğrulanmış yayıncı" görünebilir. → CA'ya `ExtendedKeyUsage([SERVER_AUTH])` eklensin, test yazılsın, belgedeki "anahtar sızsa bile geçmez" cümlesi düzeltilsin. |
| G-2 | CA'nın özel anahtarı laptopta şifresiz | Windows'ta dosya izni de sınırlanmıyor. Laptop kaybolursa anahtar da gider. En azından disk şifreleme (BitLocker) önerilmeli. |
| G-3 | SOS ve ihbarlarda kişisel veri | Konum, metin, fotoğraf laptopun SQLite dosyasında. Disk şifreleme, gösterimden sonra silme ya da saklama kuralı yazılmalı (KVKK). |
| G-4 | Erişim noktası parolası | Parolayı bilen herkes ağa girer ve misafir hesap açabilir (IP başına dakikada 5). Gösterimde güçlü parola; gerçek kullanımda açık ağ mı parolalı mı, karar verilmeli. |
| G-5 | Eşitleme anahtarı düz HTTP'de | Bkz. S-6. |
| G-6 | Ağ koruması yalnız `getaddrinfo`'yu sarıyor | Ham soket ve `gethostbyname` korumanın dışında. Kodda yazılı; güvenlik duvarı değildir. Gerçek kullanımda işletim sistemi güvenlik duvarı kuralı eklenebilir. |

### 5.2 Android ↔ laptop

| No | Eksik | Ayrıntı |
|---|---|---|
| G-7 | QR sahteciliği | Biri sahte bir laptopla sahte QR gösterirse telefon ona güvenir. QR yalnız koordinatörün oturum açtığı konsolda görünüyor (iyi). Ek olarak parmak izinin ilk 8 hanesi telefonda gösterilip konsoldakiyle karşılaştırılabilir. |
| G-8 | Yerel ve canlı oturumların karışması | Bkz. A-4. Canlı sunucunun jetonu yerel sunucuya asla gitmemeli. |

### 5.3 P2P `[T]`

| No | Tehdit | Önlem |
|---|---|---|
| G-9 | **Sahte SOS** (biri sahte yerlerden yüzlerce SOS yayar) | Cihaz imzası + cihaz başına sınır. Laptopta görülmüş (QR okutmuş) cihazların anahtarı tanınır; hiç görülmemiş cihazdan gelen SOS kabul edilir ama konsolda "doğrulanmamış cihaz" diye ayrı gösterilir. Gerçek bir SOS'u reddetmek, sahte bir SOS'u kabul etmekten daha kötü. |
| G-10 | **Aracının içeriği değiştirmesi** | İmza; değişen mesaj reddedilir. |
| G-11 | **Mahremiyet** (aracı başkasının konumunu okur) | Sunucu açık anahtarıyla şifreleme (A-P7). Yalnız yönlendirme için gereken alanlar (kimlik, TTL, zaman) açık kalır. |
| G-12 | **Tekrar yayını / sel** | Tekilleştirme, TTL, yaş sınırı, cihaz başına hız sınırı. |
| G-13 | **Sahte duyuru** (biri "toplanma alanı değişti" diye yayar) | Duyurular yalnız laptop anahtarıyla imzalı olursa gösterilir. |
| G-14 | **Takip** (yayın yapan telefonun izlenmesi) | Reklam kimliği periyodik değişmeli; kalıcı cihaz kimliği yayında açık olmamalı. |

---

## 6. Ağ eksikleri

| No | Eksik | Ayrıntı |
|---|---|---|
| N-1 | **Erişim noktası IP hatası** | S-1. Gösterimi doğrudan bozabilir. |
| N-2 | **Cihaz sınırı** | Windows Mobil etkin nokta en fazla 8 cihaz kabul eder. Daha fazlası için ayrı bir Wi-Fi erişim cihazı (router) gerekir. Router kullanılırsa laptop ona kablo/Wi-Fi ile bağlanır, IP'ler değişir, sertifika yeniden üretilir. |
| N-3 | **Menzil** | Laptop Wi-Fi'ı açık alanda birkaç on metre, bina içinde daha az. Ölçülmedi. |
| N-4 | **Windows etkin noktası ve bağlantı** | Windows Mobil etkin nokta genelde paylaşacak bir bağlantı ister. "İnternet tamamen yok" durumunda açılıp açılmadığı denenmeli; açılmıyorsa router gerekir. |
| N-5 | **`quakemind.local` adı çözülmüyor** | Sertifikada `quakemind.local` var ama bu adı ağa duyuran (mDNS) bir şey yok. Telefonlar IP ile bağlanır. |
| N-6 | **Yakalayıcı sayfa yok** (OPTIMIZASYON madde 38) | Uygulaması olmayan biri Wi-Fi'a bağlanınca otomatik olarak afetzede sayfasına yönlendirilmiyor. |
| N-7 | **Android'in Wi-Fi'ı terk etmesi** | İnternetsiz Wi-Fi'da Android "internet yok" deyip mobil veriye geçebilir ya da ağdan çıkabilir. A-5 ile çözülür, denenmeli. |
| N-8 | **P2P menzil ve yoğunluk** `[Y]` | BLE ve Wi-Fi Direct menzili onlarca metre düzeyinde ve ortama çok bağlı. Mesajın laptopa ulaşması aradaki telefon yoğunluğuna bağlı. Ölçülmeden iddia edilmemeli. |

---

## 7. Web eksikleri

### 7.1 Konsol (koordinatör)

| No | Eksik | Ayrıntı |
|---|---|---|
| W-1 | Konsol derlemesi doğrulanmadı | Dal `qrcode` bağımlılığı ekliyor (lockfile'a ~30 paket). Derleme, tsc ve token denetimi temiz bir kurulumda denenmeli. |
| W-2 | Merkez ekranı yok (J-195) | Merkez konsolunda düğümlerden gelen SOS/ihbar görünmüyor. |
| W-3 | Eşitleme durumu ekranı yok | `GET /api/esitleme/durum` var, konsolda gösterilmiyor: bekleyen kayıt, son başarı, son hata. |
| W-4 | P2P ile gelen kaydın gösterimi `[Y]` | "Aktarıldı, 3 telefon üzerinden, 8 dk gecikmeli", "doğrulanmamış cihaz" (P-S5, G-9). |
| W-5 | İkinci bilgisayardan konsol | CA o bilgisayara kök olarak kurulmalı (G-1 düzelmeden kurulmamalı). |
| W-6 | "Dış adrese çıkma denemesi olmadı" metni | Yalnız API sürecini sayıyor (S-4). |

### 7.2 Afetzede sayfası (uygulaması olmayan telefon, tarayıcıdan)

| No | Eksik | Ayrıntı |
|---|---|---|
| W-7 | Sertifika uyarısı | Tarayıcı yerel CA'yı tanımaz, kullanıcı "yine de devam et" demek zorunda. Afetzede için kötü deneyim; gösterimde açıklanmalı. |
| W-8 | SOS'ta `Idempotency-Key` yok | `konsol/src/afetzede/veri.ts` SOS'u anahtarsız gönderiyor. Bağlantı yarıda kesilirse çift kayıt ya da kayıp. |
| W-9 | Çevrimdışı kuyruk yok | Service worker / PWA yok. Bağlantı koparsa SOS saklanmıyor. |
| W-10 | Tarayıcıda P2P yok | Tarayıcı Bluetooth ile telefonlar arası aktarım yapamaz. P2P yalnız Android uygulamasıyla olur. |

---

## 8. İşleyiş (operasyon) eksikleri

| No | Eksik | Ayrıntı |
|---|---|---|
| O-1 | **Gerçek cihazla hiç denenmedi** | Bkz. 9. İlk iş bu olmalı. |
| O-2 | **Hazırlık listesi** | İnternet varken: venv, modeller, OSM, risk modeli, il paketleri, konsol derlemesi, demo hesapları, sertifika. Laptopta `araclar_internetsiz_hazirla.py` "0 eksik" demeli. Bunu kim, ne zaman yapıyor? |
| O-3 | **Hesaplar** | Koordinatör ve saha hesapları laptopta önceden açılmalı (S-13). |
| O-4 | **Enerji** | Laptop pili, şarj, yedek güç. Telefonların şarjı (P2P pili hızla tüketir). |
| O-5 | **Saat** | İnternetsiz NTP yok. Laptop ve telefon saatleri farklıysa SOS sıralaması ve gecikme ölçümü bozulur. Laptop saati gösterimden önce kontrol edilmeli; P2P'de laptopa varış zamanı ayrıca kaydedilmeli. |
| O-6 | **Veri yedeği** | Laptop arızalanırsa o güne kadarki SOS'lar kaybolur. SQLite dosyasının düzenli kopyası (USB) ya da ikinci laptop. |
| O-7 | **Merkez kimde** | Eşitlemenin gideceği merkez sunucusu kurulu değil (S-10). |
| O-8 | **Tek laptopun sınırı** | 8 GB RAM'de bellek. Dal 2,6 GB ölçmüş; tatbikat açıkken daha fazla. Gösterimden önce ölçülmeli. |
| O-9 | **Kapsam kararı** | Dal CLAUDE.md §10'da "internetsiz çalışma ertelendi" yerine "kapsamda" yazıyor. Ekipçe onaylanmalı. |
| O-10 | **P2P'nin yanlış sınıflandırılması** | Dal başvurudaki P2P/BLE maddesini (OPTIMIZASYON madde 39) J-198'e, "Pi donanımına bağlı işler" altına koyuyor ve Pi'yi kapsam dışı ilan ediyor. **P2P Pi gerektirmez**, telefonda yapılır. Başvuruda söz verilen iş (IP5, "%90+ başarı") böylece sessizce düşüyor. Ya yapılmalı ya danışmanla konuşulup "süre/kapsam" gerekçesiyle "yapılmadı" yazılmalı. |
| O-11 | **Makaledeki dil** | Denenmeden "internet olmadan insanlar bilgiye ulaşıyor" denmez. Şimdilik `[K]` ve `[T]`; gerçek cihazla ölçülünce `[Ö]`. |
| O-12 | **Eski `origin/p2p-ozellikleri` dalı** | Temmuz'dan kalma. Adı "mesh" ama telefonlar bir sunucuya WebSocket ile bağlanıyor, telefonlar arası doğrudan aktarım yok. Eski proje yapısında, birleştirilmedi. Dalda `key.pem` (özel anahtar) ve ~22 MB'lık 5 model dosyası commit'lenmiş (CLAUDE.md §9'a aykırı). Yeni P2P işine temel alınmamalı; dal silinip silinmeyeceğine karar verilmeli. |

---

## 9. Test planı (ölçmeden iddia yok, CLAUDE.md §8)

Her denemede cihazların modeli, Android sürümü ve RAM'i kayda geçer.

### 9.1 Laptop sunucu (S1) — Android A-1…A-6 bitmeden yalnız tarayıcıyla

**Cihazlar:** Laptop A (sunucu), bilgisayar B (ikinci konsol), en az 2 farklı Android telefon.

| Adım | Ne yapılır | Ölçülen / beklenen |
|---|---|---|
| 1 | İnternet varken hazırlık | `araclar_internetsiz_hazirla.py` → 0 eksik |
| 2 | Laptop A bir Wi-Fi'a da bağlıyken erişim noktası açılır, `./start.sh --internetsiz` | Telefon bağlantısı ekranında erişim noktası IP'si **üstü çizili değil** (S-1 düzeldi mi) |
| 3 | Laptop A'nın interneti kesilir | — |
| 4 | Telefon erişim noktasına bağlanır, tarayıcıda afetzede sayfası, misafir giriş, SOS | **SOS'a basıştan konsolda görünmeye kadar süre (sn)**, her telefonda 5 deneme |
| 5 | İkinci telefondan SOS | Telefonlar birbirinin SOS'unu görmüyor |
| 6 | Bilgisayar B'de konsol, ekip atama | Telefon atanan ekibi görüyor |
| 7 | Telefon Wi-Fi'dan çıkıp girer, laptop yeniden başlatılır | Telefon yeniden bağlanıyor, kayıt kaybı yok |
| 8 | Kaç cihaz bağlanabiliyor | 8. ve 9. cihaz (N-2) |
| 9 | Bellek | Laptop A'nın en yüksek bellek kullanımı (GB) |
| 10 | Dış istek | Hazırlık ekranında engellenen dış adres sayısı (S-4 düzeldiyse işçiler dahil) |

### 9.2 Android uygulamasıyla S1 (A-1…A-6 bitince)

9.1'e ek olarak: QR okutma, yerel CA'ya güven, ağa bağlanma (A-5), **SOS kuyruğu**: telefon Wi-Fi dışındayken SOS'a basılır, Wi-Fi'a girince otomatik gider ve **tek kayıt** açılır.

### 9.3 P2P

**Ölçüt önce yazılır.** Başvurudaki "%90+ başarı" için öneri `[T]`:

> **Teslim oranı** = laptopa T dakika içinde ulaşan benzersiz SOS sayısı ÷ gönderilen SOS sayısı.
> Koşullar: N telefon, M tanesi laptop menzili dışında, telefonlar arası mesafe D metre, ortam (açık alan / bina içi), T süre sınırı.

| Deney | Düzen | Ölçülen |
|---|---|---|
| P2P-1 | 1 atlama: Tel-B menzilde, Tel-C menzil dışında ama Tel-B'ye yakın | Teslim oranı, gecikme (sn) |
| P2P-2 | 2–3 atlama, düz hat | Atlama sayısına göre teslim oranı ve gecikme |
| P2P-3 | Aynı SOS'u 3 aracı getirir | Laptopta **tek kayıt** (P-S2) |
| P2P-4 | Değiştirilmiş mesaj | Reddedildi (G-10) |
| P2P-5 | Pil | 1 saat P2P açık; pil düşüşü (%) |
| P2P-6 | Farklı markalar | Play Hizmetleri olmayan bir cihaz varsa davranışı |

---

## 10. Önerilen sıra

1. **Arkadaşımızın dalı:** S-1, S-2, G-1 düzeltilsin; O-9 ve O-10 ekipçe kararlaştırılsın; sonra birleştirilsin.
2. **Tarayıcıyla S1 denemesi (9.1):** Android'i beklemeden laptop tarafının gerçekten çalıştığı görülür.
3. **Android A-1…A-6:** QR, yerel CA, ağ bağlama, SOS kuyruğu. Bu olmadan uygulama internetsiz hiçbir şey yapamaz.
4. **Android ile S1 denemesi (9.2).**
5. **P2P kararı:** Yapılacaksa önce sunucu (P-S1, P-S2, P-S3), sonra Android (A-P1…A-P11), ölçüt (9.3) en başta yazılarak.
6. **P2P denemeleri (9.3)** ve sonuçların makaleye `[Ö]` olarak girmesi.
7. Kalanlar: merkez sunucusu ve ekranı (S-8, S-10, W-2), yakalayıcı sayfa (N-6), afetzede sayfasında kuyruk (W-8, W-9).

---

## 11. Ekipçe verilmesi gereken kararlar

1. İnternetsiz çalışma resmen kapsamda mı? (CLAUDE.md §10 değişikliği)
2. P2P yapılacak mı, yoksa danışmanla konuşulup "yapılmadı" mı yazılacak? (Başvuru IP5)
3. P2P için Nearby Connections (kolay, Play Hizmetleri ister) mi, doğrudan BLE/Wi-Fi Direct mi?
4. Gösterim Windows etkin noktasıyla mı (8 cihaz) yoksa ayrı bir router ile mi?
5. Merkez sunucusu kim tarafından, nerede çalıştırılacak?
6. Hiç görülmemiş cihazdan P2P ile gelen SOS nasıl gösterilecek? (Öneri: kabul et, "doğrulanmamış" diye işaretle.)
7. Eski `origin/p2p-ozellikleri` dalı ne olacak? (İçinde özel anahtar ve model dosyaları var.)
