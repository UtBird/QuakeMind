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
Hepsi emülatörde laptop sunucusuna karşı denendi; **10 Aralık akşamı tek gerçek telefonla
(Samsung A55, Android 17) da denendi** (§5a). Gerçek telefon üç hata çıkardı, üçü düzeltildi.
İki telefon arası P2P taşıma hâlâ denenmedi.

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

## 5a. Gerçek telefon testi (10 Aralık 2026, akşam)

**Düzen.** Laptop HUAWEI RLEF-XX, i7-12700H, 16 GB RAM (test sırasında boş bellek ~1 GB);
sunucu internetsiz kipte, HTTPS 8443, ayrı deneme veritabanı ve deneme sertifikası. Telefon
Samsung SM-A556E (A55 5G), Android 17 (SDK 37), mobil veri kapalı. **Laptop ile telefon ev
modeminin Wi-Fi'ındaydı**; laptopun erişim noktası aynı gece ayrıca denendi (tablonun son satırları).
Bütün test kayıtları "TEST … gercek degil" notlu, deneme veritabanında.

| Akış | Sonuç |
|---|---|
| QR'ı telefon kamerasıyla okuma | ✅ `[Ö]` QR'deki ilk adres (WSL sanal ağı, 172.19.x) 3 sn'de zaman aşımına uğradı, ikinci adrese (192.168.0.33) bağlandı; CA parmak izi doğrulandı |
| Misafir oturumu | ✅ |
| SOS ("Yardım gerekli", GPS, not) | ✅ `[Ö]` dokunmadan sunucu veritabanına ≤5,6 sn (ölçüm aracının ekran okuması 2–3 sn dahil; üst sınır) |
| Koordinatör ekip atar → Bildirimlerim | ✅ `[Ö]` ≤7,2 sn, yenilemeden (SSE); "Ekip yolda" ve ekip konumu da geldi |
| Yazılı ihbar | ✅ ≤5,5 sn; metin modeli kapalı olduğundan incelemesiz gitti (beklenen) |
| İhtiyaç talebi | ✅ ≤5,6 sn; ihtiyaçlar, kişi sayısı, GPS doğruluğu kayıtta |
| Fotoğraf ihbarı | ✅ ilk turda bellek yetmedi; ikinci turda (aşağıda) çalıştı |
| Harita, çevrimdışı altlık | ✅ `[Ö]` sekme açılışından 1,5 sn sonra zemin tam; 3 kademe yakınlaştırmada sokak karoları <2,5 sn |
| Tahliye rotası | ✅ Gaziantep'te (elle başlangıç) 255 m yürüme yolu ≤3,6 sn; yol verisi olmayan ilde "yol ağı üretilmedi" (doğru) |
| S2 uçak kipi | ✅ `[Ö]` SOS güncellemesi telefonda kuyruğa girdi, sunucuya gitmedi; uçak kipi kapanınca Wi-Fi IP'yi 15,5 sn'de aldı, SOS **IP'den 0,8 sn sonra** sunucudaydı; yeni kayıt açılmadı, açık çağrı güncellendi |
| P2P, tek telefon | ✅ cihaz anahtarı sunucuya kaydedildi; Bluetooth açıkken Nearby tarama ve duyuruyu başlattı. Taşıma iki telefon ister |
| **İkinci tur (aynı gece)** | |
| Laptopun erişim noktası (S1) | ✅ Windows Mobil etkin nokta (192.168.137.1), sertifika yeni adresle yenilendi, QR ilk denemede bağlandı. ⚠ Windows etkin noktası laptopun kaynak bağlantısı kesilince **kendiliğinden kapanıyor**; internetsiz gösterimde ayrı modem kullanın (`DEMO_CALISTIRMA.md` §8.2) |
| Saha ekibi hesabı | ✅ `[Ö]` Ekibim görevi gösterdi; Yola çıktık ≤4,4 sn; konum paylaşımı anahtarı açılınca konum 0,4 sn'de sunucuda; Vardık; İşimiz bitti + not → görev tamamlandı, SOS kendiliğinden kapandı |
| Metin modeli | ✅ `[Ö]` "Metni incelet" ≤3,2 sn: Enkaz Bildirimi (0,958), Kritik, metinden yer (Karagöz Mah., Gaziantep) ve kişi sayısı forma yazıldı; sunucuda hasar noktası açıldı |
| Fotoğraf ihbarı | ✅ makaledeki çatlak fotoğrafı, "İkisi" (çatlak + yapı hasarı): 4 çatlak (%84, %80, %28, %26), skor 50/100; ihbar sunucuda, hasar noktası açıldı. Süre ölçülmedi (modelin ilk yüklemesinde laptopun belleği bitti). Test fotoğrafı telefondan silindi |
| Saha ekibi rota çizgisi | ✅ yeni (J-202): Ekibim'de "Rotayı haritada göster", 3,6 km rota çizildi |

**Gerçek telefonun çıkardığı hatalar (üçü düzeltildi, emülatörde görünmüyordu):**

1. **Android 17 yerel ağ izni.** SDK 37'yi hedefleyen uygulama `ACCESS_LOCAL_NETWORK` izni
   olmadan 192.168.x adresine bağlanamıyor; QR okununca "adreslerin hiçbirine ulaşılamadı"
   çıkıyordu, sunucuya tek istek gitmedi. İzin manifeste eklendi, QR okutmadan, yerel sunucu
   seçerken ve uygulama açılışında (seçili sunucu yerelse) isteniyor (`YerelAgIzni.kt`,
   `ServerRoute.kt`, `App.kt`). İzin "Yakındaki cihazlar" grubunda: verilince Bluetooth ve
   Nearby izinleri de geliyor, P2P ayrıca izin sormadı.
2. **SOS konumu kapalı alanda alınamıyordu.** SOS ekranı yalnız GPS'i bekliyordu; GPS içeride
   konum vermedi. Artık GPS ve ağ konumu birlikte isteniyor; ilk gelen ±30 m'den iyiyse o, değilse
   6 sn daha iyisi bekleniyor (`SosViewModel.acquireLocation`). Telefonda ±100 m ile 15 sn'de alındı.
3. **P2P hata metni.** Bluetooth kapalıyken ekranda "Çalışmadı: 8007: STATUS_RADIO_ERROR"
   yazıyordu; artık "Bluetooth kapalı. Bluetooth'u açıp bu anahtarı kapatıp yeniden açın."
   (`YakinTasima.baslatmaHatasi`).

Ayrıca yoklama hataları `QuakeMindSunucu` etiketiyle kayda yazılıyor (neden görünür olsun).

**Küçük bulgular.** Üçü aynı gece düzeltildi ve telefonda doğrulandı: harita kaynak kartı tek
satıra indi, sayılar görünür, kaynak ve uyarı dokununca açılır (`MapScreen.kt`); ihbar/ihtiyaç
gönderildi ekranı kuyruk durumunu canlı yazıyor, telefonda 1 sn içinde "Sunucuya ulaştı" oldu
(`IncidentDao.observeSyncStatus` → `IncidentRepository.syncStatusOf` → `ReportViewModel`);
elle konum örneği düzeltildi. Kalanlar §7'de: rota sonucu listenin üstünde ekran dışında kalıyor;
QR adres listesinde WSL sanal ağı ilk sırada (3 sn kayıp).

**Web ile karşılaştırma** (EKSIKLER J-202): afetzede akışlarının hepsi mobilde de var. Tek
eksik olan **düdük** aynı gece eklendi: SOS ekranında, internetsiz, ekran kapalıyken de çalan
ön plan hizmeti, bildirimden durdurma; A55'te sesli denendi (ayrıntı J-202). Saha ekibi
ekranındaki rota çizgisi de ikinci turda eklendi: sunucu rotayı `/api/ekibim`'de zaten
gönderiyordu, mobil okumuyordu (`Takip.kt`, `EkibimScreen.kt`). Koordinasyon konsolu yalnız
web'de, tasarım gereği.

**İkinci turun bulguları:** kayıt ekranında 8 karakterden kısa şifre "internet bağlantınızı
kontrol edin" diye görünüyordu, düzeltildi (`AuthViewModel`); koordinatör bir hesabın rolünü
değiştirince telefona yalnız yeniden girişte yansıyor (J-203, açık).

**Danışman için gösterim kaydı (11 Aralık).** Ağ, telefonun kendi etkin noktasıyla kuruldu (mobil
veri kapalı, laptop telefona bağlı, ortamda internet yok). Telefon kendi etkin noktası üzerinden
laptoptaki sunucuya ulaştı; QR, misafir girişi, mahalle seçerek SOS, konsolda anında görünme, ekip
ataması ve rota, yazılı ihbar ve metin modeli çalıştı. Bulunan hata: telefon etkin nokta iken ihbar
WorkManager'ın ağ şartı yüzünden kuyrukta kalıyordu; düzeltildi ve aynı düzende doğrulandı (J-205).
Açık kalanlar J-206'da: ekip ataması için telefon bildirimi yok; harita konumsuz açılınca zemini
olmayan bölgede kalıyor.

## 5. Denenmeyenler `[Y]`

- **Gerçek telefonda:** mobil veri açıkken Wi-Fi'ye bağlama, `.local` adı, Android'in CA ad
  kısıtını uygulayıp uygulamadığı, koordinatör hesabıyla telefon (koordinasyon yalnız web'de),
  fotoğraf analizinin süresi, interneti hiç olmayan laptopta (ayrı modemle) S1.
- **P2P iki ya da üç telefon arası:** taşıma, menzil, teslim oranı. Değiş-tokuş protokolü sahte
  taşımayla, üç telefonlu zincir birim testinde sınandı; emülatörde yalnız Nearby'nin tarama ve
  duyurmayı başlattığı görüldü.
- **Arka planda P2P:** yok. Taşıma yalnız uygulama ön plandayken ve kullanıcı "Yakındaki
  telefonlarla SOS taşı" anahtarını açtıysa çalışıyor (varsayılan kapalı).
- **Harita zemini:** emülatörde z15'te ekranı dolduran 35 karo ~4,1 sn `[Ö]`; A55'te çok daha hızlı
  (§5a), ama karo sayılı ölçüm yapılmadı. Yer ve sokak adları çizilmiyor.
- **Room göçü v3'ten v7'ye zincirleme.**

## 6. Ekipten beklenen kararlar

| Karar | Neden |
|---|---|
| **Gerçek P2P proje anahtarı** (alıcı + duyuru): kim, ne zaman üretecek, nerede saklanacak | Uygulamadaki gömülü liste boş. Telefon anahtarı ilk bağlandığı sunucudan alıyor; hiç sunucuya bağlanmamış telefon zarf üretemiyor (SOS ekranı yazıyor). Anahtar üretilince `P2pAnahtarDeposu.GOMULU_ALICI/GOMULU_DUYURU` doldurulacak |
| **G-04 canlı kamera**: **teslimden sonraya ertelendi** (10 Aralık) | Açılınca verilecek kararlar (dağıtım, hedef cihaz, nicemleme ve doğruluğun yeniden ölçümü) `mobile/docs/G04_CANLI_KAMERA_KARARLARI.md`. Makalede "telefonda cihaz üstü tespit" denmez |
| Arka planda P2P istenecek mi | Ön plan hizmeti ve bildirim ister; pil ve Android arka plan kısıtları gerçek telefonda denenmeli |
| İki telefonla P2P günü | Tek telefonla yapılabilenler 10 Aralık'ta yapıldı, erişim noktası dahil (§5a); kalan `DEMO_CALISTIRMA.md` §8.4, P2P için `GET /api/p2p/olcum` |
| Afetzedenin QR'sız bağlanması (EKSIKLER J-204) | QR'ı yalnız laptopun yanındaki saha ekibi okutabilir. Afetzede için: önce gerçek P2P anahtarı gömülmeli (yoksa sunucuya hiç bağlanmamış telefon zarf üretemez), sonra gömülü proje CA'sı ve sunucuyu kendiliğinden bulma |
| Gösterimde hangi erişim noktası | Windows etkin noktası kaynak bağlantısız kapanıyor (§5a); ayrı modem ya da bir telefonun etkin noktası gerekir |

## 7. Bilinen küçük konular

- Açık SOS güncellenirken sunucu önceliği yalnız yükseltiyor (`sqlite_surucu.py`); "Yardım gerekli"
  ile güncellenen kritik çağrı kritik kalıyor. Sunucu davranışı, bu PR'da değişmedi.
- Harita paketi diskte açık JSON (antep 7,8 MB, ülke 4,6 MB): OkHttp gzip'i açarak yazıyor.
- Duyuru ilk çizimden sonra gelirse Ana Sayfa başa kaydırılıyor (yoksa listenin üstünde kalıyordu).
- Gerçek telefon testinden (§5a): tahliye rotasında sonuç ekran dışında kalıyor;
  `GET /api/baglanti` QR'ına WSL/Hyper-V sanal ağ adresini de koyuyor (telefon 3 sn kaybediyor).
- Düdük alarm sesini en yükseğe alıyor `[T]`; pil tüketimi ve duyulma mesafesi ölçülmedi (J-202).
- Rol değişikliği telefona yeniden girişe kadar yansımıyor (J-203): saha ekibine alınan kişi çıkış yapıp yeniden girmeli.
- Yeni izinler: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK` (düdük), `ACCESS_LOCAL_NETWORK` (Android 17).

## 8. İlgili belgeler

- `DEVIR_BELGESI_INTERNETSIZ_P2P.md`: sunucu, web ve güvenlik tarafı; §4.3 P2P durumu, §4.6–4.7 görev listesi.
- `mobile/docs/P2P_SOZLESMESI.md`: zarf sözleşmesi (bağlayıcı).
- `mobile/docs/BACKEND_INTEGRATION.md`: uç noktaları ve kod karşılıkları.
- `EKSIKLER_VE_SORUNLAR.md` J-199, J-200: ayrıntılı deneme kayıtları ve kalanlar.
