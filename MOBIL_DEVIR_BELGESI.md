# Mobil devir belgesi: Android uygulaması internetsiz ve P2P (10 Aralık 2026)

İnceleme için. Bu PR, Android uygulamasını laptop sunucusuna (internetsiz kip), konsolla aynı
akışlara ve telefondan telefona SOS'a bağlar. Sunucu ve web tarafı önceki commit'lerde
(`8d030d3`, `b60b678`, `dd590a0`); onların devri `DEVIR_BELGESI_INTERNETSIZ_P2P.md`. Bu belge
yalnız mobil commit'i anlatır.

Kanıt etiketleri CLAUDE.md §1'deki gibi: `[Ö]` ölçüldü · `[K]` kodda · `[T]` tasarım kararı · `[Y]` yapılmadı.

## 1. Tek paragrafta

Uygulama artık laptop sunucusunu QR ile ekleyip ona yerel HTTPS ile bağlanıyor. Laptopun
sertifikası yalnız QR'deki parmak izi tutarsa kabul ediliyor. SOS ve ihbar internet yokken
kuyruğa giriyor, bağlantı gelince bir kez gidiyor. Fotoğraf, metin ve ihtiyaç ihbarları konsola
model sonucuyla ulaşıyor. Afetzede kendi SOS'unu ve gelen ekibi, saha ekibi de görevini canlı
görüyor (SSE). Harita zemini internetsizken laptopun OSM paketinden telefonda çiziliyor. Hiç
bağlantısı olmayan telefonun SOS'u imzalı ve şifreli zarfla telefondan telefona taşınabiliyor.
**Hepsi emülatörde laptop sunucusuna karşı denendi, gerçek telefonla hiçbiri denenmedi.**

## 2. Neler değişti (faz faz)

Madde numaraları: `A-`/`A-P` → `INTERNETSIZ_VE_P2P_EKSIKLER.md` §4; `G-` → 25 Kasım "mobil–web uyum
görevleri" listesi (`DEVIR_BELGESI_INTERNETSIZ_P2P.md` §4.6). Takip: EKSIKLER J-200 (ayrıntılı
deneme kayıtları orada), J-199, J-201 (arşivde).

| Faz | İçerik | Ana dosyalar |
|---|---|---|
| 1 | SOS kuyruğu (Room + WorkManager + `Idempotency-Key`, A-6), durum/kişi/ihtiyaç/not, GPS yoksa mahalle (G-09), SMS yedeği (A-7), zorunlu ve isteğe bağlı şifre değiştirme (G-03), bildirim önemi ve Türkiye saati (G-06) | `core/data/.../sos/SosKuyrugu.kt`, `sync/.../SosSyncWorker.kt`, `feature/sos/`, `feature/auth/password/` |
| 2 | QR ile yerel sunucu, parmak izli CA güveni, sunucu seçimi ve şerit, sunucu başına oturum ve kuyruk, Wi-Fi'ye bağlama, 503 internetsiz yanıtı (A-1…A-5, A-9), il paketi (A-8) | `core/network/.../sunucu/`, `feature/server/`, `core/data/.../ilpaketi/`, `BackendClient.kt` |
| 3 | Fotoğraf ve metin incelemesinin ihbara bağlanması, ihtiyaç ihbarı (G-01, G-02, G-12) | `feature/damage/`, `feature/report/`, `core/network/.../IhbarSozlesmesi.kt` |
| 4 | Bildirimlerim (G-08), Ekibim (G-07), canlı akış `/api/live` (G-13), tehlike katmanı (G-10), rota (G-11), açılışta kayıtlı oturum (J-201) | `feature/takip/`, `feature/ekip/`, `core/network/.../canli/CanliAkis.kt`, `.../real/Takip.kt`, `.../real/Cevre.kt`, `feature/routing/` |
| A-10 | İnternetsiz harita zemini: `/api/altlik` paketi diske, karolar telefonda çizilir | `feature/map/altlik/`, `OsmMapPanel.kt` |
| 5 | P2P: zarf ve kripto, Keystore cihaz anahtarı, sakla-ilet, telefonlar arası değiş-tokuş, teslim, duyuru, Nearby taşıması, izinler (A-P1…A-P11) | `core/network/.../p2p/`, `core/data/.../p2p/`, `feature/p2p/`, `sync/.../P2pTeslimWorker.kt` |
| G-14 | Belgeler koda uyduruldu | `mobile/README.md`, `quakemind-web/src/lib/api.ts` (yalnız yorum) |

**Veritabanı:** Room şeması 3 → 7. Göçler `MIGRATION_3_4` (SOS kuyruğu), `4_5` (kayıtların
sunucusu), `5_6` (ihbar türü ve incelemesi), `6_7` (P2P). Şemalar `core/database/schemas/` altında.
v6'dan v7'ye yerinde kurulum emülatörde denendi `[Ö]`; v3'ten zincirleme göç denenmedi.

**Yeni bağımlılık:** `com.google.android.gms:play-services-nearby:19.3.0` (P2P taşıması). Play
Hizmetleri olmayan telefonda P2P çalışmaz, ekranda yazar; uygulamanın geri kalanı etkilenmez.

**Kaldırılan:** eski `RoadStatusService` (yerine `/api/afetzede/cevre`).

## 3. İncelemede özellikle bakılsın

| Konu | Neden | Nerede |
|---|---|---|
| Yerel CA güveni | TLS denetimi kapatılmıyor; yerel CA yalnız QR'deki adresler için ve yalnız parmak izi tutarsa kabul ediliyor. Hata burada güvenlik açığı olur | `core/network/.../sunucu/ParmakIziGuveni.kt`, `BackendClient.kt` |
| Sunucu başına oturum | Canlı sunucunun jetonu yerel sunucuya gitmemeli; kuyruk kaydı yalnız basıldığı sunucuya ve hesaba gider | `SunucuDeposu.kt`, `SosKuyrugu.kt` (`bekleyenleriGonder`) |
| P2P zarfı | Sözleşmeye bire bir uymalı (`mobile/docs/P2P_SOZLESMESI.md`). Test vektörü kopyalanmadan `backend/tests/veri/p2p_vektor.json`'dan okunuyor; sözleşme değişirse test kırılır | `core/network/.../p2p/P2pKripto.kt`, `P2pKriptoTest.kt` |
| Kendi SOS zarfı teslim edilmiyor `[T]` | SOS kuyruğu doğrudan gönderiyor; zarf da gönderilirse sunucuda (kayıtsız cihazda) ikinci kayıt açılabilirdi. Zarf yalnız başka telefonlara veriliyor | `P2pDao.teslimEdilecekler`, `SosViewModel.sendSos` |
| Nearby bağlantı kabulü | Bağlantılar otomatik kabul ediliyor `[T]`: içerik imzalı ve şifreli, gelen zarf yine doğrulanıyor, `kid` başına saatte 20 sınırı var. Uç adı rastgele, her açılışta değişiyor | `feature/p2p/YakinTasima.kt`, `P2pDeposu.al` |
| Harita karo katmanı z-sırası 0 | `openmapview` 0.30 eksi z-sıralı karo katmanını `MapType.NONE`'da hiç istemiyor (emülatörde görüldü, bytecode'da doğrulandı) | `OsmMapPanel.kt` yorumu |
| Renkler | Kırmızı, turuncu ve sarı yalnız hasar ve aciliyet için (CLAUDE.md §6). Harita zemininde ve yollarda yok | `AltlikCizici.kt` (`AltlikRenkleri`) |

## 4. Nasıl denenir

**Derleme ve birim testleri** (`mobile/` içinde, Android Studio JDK'sıyla):

```
./gradlew testDebugUnitTest :app:assembleDebug :app:compileDebugAndroidTestKotlin
```

Birim testi 19 → 116, hepsi geçiyor `[Ö]` (10 Aralık, bu laptop).

**Emülatörde laptop sunucusuna karşı:**
1. Laptopta `./start.sh --internetsiz`. Konsolda **Profil › Telefon bağlantısı** QR'ı gösterir.
2. Uygulamada **giriş ekranı › Sunucu** ya da **Profil › Sunucu**: QR'ı okut ya da metnini yapıştır.
   Emülatörden laptopun adresi `10.0.2.2:8443`.
3. Hesap laptopa özel: `python backend/araclar_demo_hesaplari.py` ya da `araclar_kullanici.py ekle`.
4. P2P için sunucuda proje anahtarı gerekir. Geliştirmede `python backend/araclar_p2p_anahtar.py uret`
   (özel anahtar `backend/veri/p2p/` altına iner, depoya girmez). Gerçek anahtar üretilmedi (aşağıda §6).

Emülatörde neyin denendiği ve sonuçları: EKSIKLER J-200 (her fazın "Emülatörde" maddesi).

## 5. Denenmeyenler `[Y]`

- **Gerçek telefon, hiçbir akış.** Kamerayla QR okuma, mobil veri açıkken Wi-Fi'ye bağlama, `.local`
  adı, Android'in CA ad kısıtını uygulayıp uygulamadığı.
- **P2P iki ya da üç telefon arası:** taşıma, menzil, teslim oranı. Değiş-tokuş protokolü sahte
  taşımayla, üç telefonlu zincir birim testinde sınandı; emülatörde yalnız Nearby'nin tarama ve
  duyurmayı başlattığı görüldü.
- **Arka planda P2P:** yok. Taşıma yalnız uygulama ön plandayken ve kullanıcı "Yakındaki
  telefonlarla SOS taşı" anahtarını açtıysa çalışıyor (varsayılan kapalı).
- **Harita zemini gerçek telefonda hız:** emülatörde z15'te ekranı dolduran 35 karo ~4,1 sn `[Ö]`.
  Yer ve sokak adları çizilmiyor.
- **Room göçü v3'ten v7'ye zincirleme.**

## 6. Ekipten beklenen kararlar

| Karar | Neden |
|---|---|
| **Gerçek P2P proje anahtarı** (alıcı + duyuru): kim, ne zaman üretecek, nerede saklanacak | Uygulamadaki gömülü liste boş. Telefon anahtarı ilk bağlandığı sunucudan alıyor; hiç sunucuya bağlanmamış telefon zarf üretemiyor (SOS ekranı yazıyor). Anahtar üretilince `P2pAnahtarDeposu.GOMULU_ALICI/GOMULU_DUYURU` doldurulacak |
| **G-04 canlı kamera**: **teslimden sonraya ertelendi** (10 Aralık) | Açılınca verilecek kararlar (dağıtım, hedef cihaz, nicemleme ve doğruluğun yeniden ölçümü) `mobile/docs/G04_CANLI_KAMERA_KARARLARI.md`. Makalede "telefonda cihaz üstü tespit" denmez |
| Arka planda P2P istenecek mi | Ön plan hizmeti ve bildirim ister; pil ve Android arka plan kısıtları gerçek telefonda denenmeli |
| Gerçek telefonla deneme günü | `DEMO_CALISTIRMA.md` §8.4 protokolü; P2P için `GET /api/p2p/olcum` |

## 7. Bilinen küçük konular

- Açık SOS güncellenirken sunucu önceliği yalnız yükseltiyor (`sqlite_surucu.py`); "Yardım gerekli"
  ile güncellenen kritik çağrı kritik kalıyor. Sunucu davranışı, bu PR'da değişmedi.
- Harita paketi diskte açık JSON (antep 7,8 MB, ülke 4,6 MB): OkHttp gzip'i açarak yazıyor.
- Duyuru ilk çizimden sonra gelirse Ana Sayfa başa kaydırılıyor (yoksa listenin üstünde kalıyordu).

## 8. İlgili belgeler

- `DEVIR_BELGESI_INTERNETSIZ_P2P.md`: sunucu, web ve güvenlik tarafı; §4.3 P2P durumu, §4.6–4.7 görev listesi.
- `mobile/docs/P2P_SOZLESMESI.md`: zarf sözleşmesi (bağlayıcı).
- `mobile/docs/BACKEND_INTEGRATION.md`: uç noktaları ve kod karşılıkları.
- `EKSIKLER_VE_SORUNLAR.md` J-199, J-200: ayrıntılı deneme kayıtları ve kalanlar.
