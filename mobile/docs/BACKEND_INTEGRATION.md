# Android / FastAPI backend bağlantısı

Kotlin uygulamasında Hilt artık core/network/real/BackendServices.kt üzerinden
gerçek REST servislerini kullanır. Önceki DevService örnekleri uygulamaya bağlı değildir.

## Backend'i yerelde başlatma

Repo kökünde sanal ortamı bir kez oluşturup backend bağımlılıklarını yükle:

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r backend\requirements.txt
Set-Location backend
..\.venv\Scripts\python.exe fastapi_app.py
```

Sunucu varsayılan olarak `127.0.0.1:8000` üzerinde dinler. Bilgisayarda
`http://127.0.0.1:8000/docs`, Android emülatöründe `http://10.0.2.2:8000/` kullanılır.
Fiziksel telefon için PowerShell'de başlatmadan önce `$env:QUAKEMIND_HOST = '0.0.0.0'`
ayarlayın veya Git Bash'te repo kökünden `./start.sh --telefon` çalıştırın.

## API sunucu adresi

Debug ve release varsayılanı: `https://quakemind-api.dehaozcan.online/`.
Ek bir Gradle parametresi olmadan mobil istekler bu HTTPS sunucusuna gider.

Fiziksel telefonda bilgisayarın yerel ağ IP adresini bul, telefon ve bilgisayarın
birbirine erişebildiğini doğrula ve şu komutu çalıştır:

    .\gradlew.bat :app:assembleDebug -PquakemindDebugApiBaseUrl=http://192.168.1.50:8000/

192.168.1.50 yerine gerçek bilgisayar IP adresini yaz. Emülatör için aynı
debug özelliğine `http://10.0.2.2:8000/` verilebilir. `QUAKEMIND_DEBUG_API_BASE_URL`
yalnız debug adresini değiştirir. Genel `quakemindApiBaseUrl` özelliği veya
`QUAKEMIND_API_BASE_URL` ortam değişkeni iki yapının HTTPS adresini değiştirir;
Gradle özelliği önceliklidir. URL içinde kullanıcı bilgisi, query veya fragment
kabul edilmez. Release HTTP kabul etmez; TLS sertifika kontrolü kapatılmaz.
Sunucu adresi açık kaynakta bulunabilir; parola, SSH/JWT anahtarı veya API
sırrı uygulamaya ve Gradle dosyalarına yazılmaz. Backend yayını için
`$quakemind-backend-deploy` kullanılır; push tek başına dağıtım başlatmaz.

Windows'ta çalışma klasöründe Türkçe karakter olabildiği için
android.overridePathCheck=true Gradle özelliği ayarlanmıştır.
Windows Gradle test çalıştırıcısı buna rağmen Türkçe yol altında test
sınıflarını yükleyemeyebilir. `powershell -ExecutionPolicy Bypass -File .\\scripts\\run-windows-tests.ps1`
komutu geçici boş Q: sürücü harfini kullanır, app + core:data birim testlerini
çalıştırır ve sürücü eşlemesini her durumda temizler. Kaynak dosyaları taşınmaz.

## Bağlanan servisler

| Servis | Backend endpoint |
| --- | --- |
| Misafir, giriş, kayıt | POST /api/oturum/misafir, /giris, /kayit |
| Oturum yenileme, çıkış | POST /api/oturum/yenile, /cikis |
| Depremler | GET /api/risk/all_quakes |
| İhbar | GET ve POST /api/ihbarlar |
| NLP | POST /api/afetzede/metin-analiz |
| Fotoğraf analizi | POST /api/afetzede/fotograf-analiz |
| SOS | POST /api/sos |
| Yakın hizmetler ve AFAD alanları | GET /api/yakin-yerler |
| Yaya rotası | POST /api/afetzede/rota |
| Bölgesel risk tahmini | POST /api/risk/predict |
| Aktif bildirim | GET /api/bildirimler/aktif |
| Kişisel güvende durumu | POST /api/afetzede/guvende-durumu |
| Kapanmış yollar (saha ve üstü) | GET /api/katman/kapanmalar |
| İl paketi (internetsiz kullanım) | GET /api/il-paketi/iller, GET /api/il-paketi/{kod} |
| Yerel sunucu bağlantı bilgisi (konsol QR) | GET /api/baglanti (koordinasyon) |

Android, erişim ve yenileme jetonlarını Android Keystore anahtarıyla şifreleyerek
saklar. HTTP 401 sonrasında yenilemeyi bir defa dener ve çıkışta oturum bilgilerini
temizler. Yeni misafir hesapları IP başına dakikada beş, yeni SOS çağrıları hesap
başına on dakikada beş istekle sınırlıdır.

İhbar formu önce cihaz konumunu ister ve elle koordinat girişine de izin verir.
WorkManager, kategori, aciliyet, mahsur ve yaralı sayıları ile konum bilgilerini
kuyrukta saklar. Geçici hatada aynı Idempotency-Key ile bekleyerek yeniden dener.

Harita verisi için önce gerçek konum elde edilir ve MapRepository.refresh(location)
çağrılır. Gerçek konum bulunamazsa sahte pin veya İstanbul konumu üretilemez.
Gerçek başlangıç ve hedef olmadan rota verilemez. Rota servisi sadece yaya
yolculuğu için sağlanmaktadır. Fotoğraf analizi için gerçek JPEG/PNG Base64
gerekir; metin tarifinden kamera sonucu üretilemez.

## Mevcut kısıtlar

Push token kaydı ve iki aşamalı yükleme bileti/iptali için backend henüz
API sağlamıyor; ilgili servis metotları açık hata üretir. Aile üyesi durum
paylaşımı henüz sağlanmıyor. Kişisel güvende durumu sadece kayıt tutar,
ekiplere çağrı oluşturmaz; acil yardım talebi için ayrı SOS kullanılmalıdır.
Risk analizi yapının taşıyıcı sistem güvenliğini belgelemez.

## Yerel sunucu (internetsiz gösterim) — Android'in yapacağı iş

25 Kasım 2026 (J-193), 29 Kasım'da `QUAKEMIND_INTERNETSIZ` kipiyle birleşti; takip J-196. Sunucu tarafı hazır; Android tarafı bu bölümdeki sözleşmeye göre
yazılacak (görevler G-16, G-19, G-21, G-22, G-23). Gösterim düzeni `DEMO_CALISTIRMA.md` §8.

Laptop `./start.sh --internetsiz` ile açılınca sunucu `https://<laptop IP>:8443/` adresinde,
projeye özel yerel bir sertifika otoritesinin (CA) imzaladığı sertifikayla dinler.

### QR kodu (G-16)

Konsol **Profil › Telefon bağlantısı** ekranında QR gösterir; içeriği `GET /api/baglanti`
yanıtındaki `qr` alanıdır:

```json
{"tur":"quakemind-sunucu","s":1,"adresler":["https://192.168.137.1:8443/"],"ca":"84:A1:…:BE"}
```

- `tur` başka bir değerse ya da `s` bilinmiyorsa QR reddedilir.
- `adresler`: sırayla denenir; ilk yanıt veren (`GET /api/hazir`) seçilir. En çok 4 adres;
  önce IP'ler (erişim noktası ilk), sonda laptopun kendi `.local` adı (ör.
  `https://laptop-1.local:8443/`, 9 Aralık). Ad, router kullanılıp IP değişirse işe yarar;
  Android'in `.local` çözüp çözmediği denenmedi, çözemezse bu adres atlanır.
- `ca`: yerel CA sertifikasının SHA-256 parmak izi (DER, büyük harf onaltılık, `:` ayrımlı).
  Uygulama **yalnız bu adresler için** zinciri bu CA'ya karşı doğrular: sunucunun gönderdiği
  zincirin son sertifikası (CA) parmak iziyle eşleşmeli, sunucu sertifikası o CA'nın imzasını
  taşımalı, adres sertifikanın SAN listesinde olmalı. Sistem CA'ları bu adreslere uygulanmaz;
  canlı sunucu bugünkü gibi sistem CA'larıyla kalır. TLS denetimi hiçbir durumda kapatılmaz.
- Yerel CA ad kısıtı (Name Constraints, kritik) taşır: yalnız yerel adlar ve özel IP aralıkları.
  **Ama istemci buna yaslanamaz (9 Aralık, ölçüldü):** Java'nın standart PKIX doğrulayıcısı güven
  çapası olan CA'nın kendi ad kısıtını uygulamıyor (RFC 5280'de isteğe bağlı); CA'yla `8.8.8.8`
  için imzalanmış sertifika JVM'de kabul edildi. Android'de (Conscrypt) ayrıca ölçülmedi. Bu
  yüzden uygulama standart doğrulamadan sonra sunucu sertifikasının bütün SAN adlarının yerel
  olduğunu kendisi denetler (`ParmakIziGuveni.adlariDenetle`); standart doğrulamanın yerine değil,
  ardından.
- `ca` `null` ise sunucu HTTP'dedir (`QUAKEMIND_TLS=1` değil); release uygulama bağlanmaz.
- QR parola ya da jeton taşımaz. Oturum, yerel sunucuda ayrıca açılır (misafir ya da giriş);
  canlı sunucunun jetonu yerel sunucuya gönderilmez, kuyruktaki kayıt hangi sunucuya ait
  olduğunu bilir.

### Android'deki karşılığı (9 Aralık 2026, Faz 2, J-200) `[K]`

| Sözleşme | Kod |
|---|---|
| QR çözme ve doğrulama (`tur`, `s`, `ca`, en çok 4 adres; yalnız `https`, yol/kullanıcı bilgisi yok, yalnız yerel ad ya da özel IP; ad çözümlemesi yapılmaz) | `core/network/.../sunucu/SunucuProfili.kt` (`QrCozucu`) |
| Kamera ile QR (CameraX + ZXing, Play Hizmetleri gerekmez) ve "QR metnini yapıştır" yedeği | `app/.../feature/server/QrTarayici.kt`, `ServerScreen.kt` |
| Yalnız parmak izli CA'ya güven + SAN denetimi; canlı sunucu sistem CA'larıyla | `ParmakIziGuveni.kt`, `BackendClient.clientFor` |
| Adresleri sırayla `GET /api/hazir` ile yoklama, yanıt vereni seçme | `BackendClient.probe` |
| Sunucu başına oturum (ayrı `SharedPreferences`), kuyruk kaydında sunucu kimliği (Room şema 5: `incident_queue.sunucuId`, `sos_queue.sunucu`) | `BackendClient`, `SosKuyrugu`, `IncidentSyncWorker` |
| Wi-Fi'a bağlama (internet yeteneği aranmadan Wi-Fi ağı; soket ve DNS o ağdan) | `YerelAg.kt`, `BackendClient.clientFor` |
| 503 + `X-QuakeMind-Internetsiz` → "Bu özellik internetsiz kullanılamıyor." | `BackendException.offlineFeature` |
| İl paketi: dosyada saklanır, `If-None-Match: "<surum>"`, 304'te inmez; sunucuya ulaşılamazsa haritada 5 km içindeki yerler paketten (kaynağı ve indirme saati yazılı) | `core/data/.../ilpaketi/IlPaketiDeposu.kt`, `DefaultMapRepository.refresh` |
| Sunucu seçimi giriş ekranından ve Profil'den; yerel sunucudayken her ekranın üstünde şerit | `feature/server/`, `App.kt` |

### Faz 4 karşılıkları (10 Aralık 2026, J-200) `[K]`

| Sözleşme | Kod |
|---|---|
| Canlı akış `GET /api/live`: çerez başlıkta, ön plandayken, artan beklemeyle yeniden bağlanma, `oturum-bitti`/401'de durma | `core/network/.../canli/CanliAkis.kt`, `BackendClient.liveCall`, `feature/canli/CanliAkisViewModel.kt`, `App.kt` |
| Afetzede takibi (`/api/sos`, `/api/ihbarlar`, `gorevler`) ve durum kuralları (web `afetzedeDurumu`) | `core/network/.../real/Takip.kt`, `core/model/.../Gorev.kt`, `feature/takip/` |
| Ekip ekranı (`/api/ekibim`, görev durumu, ekip konumu) | `Takip.kt` (`EkipService`), `feature/ekip/` |
| Tehlike katmanı (`/api/afetzede/cevre`; kapanma çizgisi `[enlem, boylam]`) | `core/network/.../real/Cevre.kt`, `feature/map/OsmMapPanel.kt` |
| Yürüme rotası ve yedek sokak rotası (`koordinatlar` `[boylam, enlem]`) | `Cevre.kt`, `feature/routing/` |
| Açılışta kayıtlı oturum (J-201) ve çıkış | `SessionGateViewModel`, `AppNavHost`, `ProfileViewModel.logout` |

### A-10 ve Faz 5 karşılıkları (10 Aralık 2026, J-200, J-199) `[K]`

| Sözleşme | Kod |
|---|---|
| Harita zemini (A-10): yerel sunucudayken `GET /api/altlik` katalog, `GET /api/altlik/{bolge}` paket (ülke + konumun bölgesi); telefon diske indirir, karoları kendisi çizer (`MapType.NONE` + `TileOverlay`). Canlı sunucuda kütüphanenin OSM karoları | `feature/map/altlik/` (`AltlikDeposu`, `AltlikOkuyucu`, `AltlikCizici`), `BackendClient.downloadToFile`, `App.kt` (`LocalAltlikZemini`) |
| P2P zarfı, imza metni, `kid`, ECDH + HKDF + AES-GCM, duyuru doğrulama (`P2P_SOZLESMESI.md` §2–3, §6) | `core/network/.../p2p/P2pKripto.kt`; uyum testi `backend/tests/veri/p2p_vektor.json` |
| Cihaz anahtarı (Keystore), `mid` sırası, proje anahtarları (`GET /api/p2p/anahtarlar`) | `core/data/.../p2p/CihazAnahtari.kt`, `P2pAnahtarDeposu.kt` |
| Sakla-ilet kuralları (§4), Room v7 `p2p_zarf`/`p2p_duyuru` | `core/data/.../p2p/P2pDeposu.kt`, `core/database/.../P2pDao.kt`, `MIGRATION_6_7` |
| Telefonlar arası değiş-tokuş (uygulamanın iç çerçevesi: `envanter` → `paket` → `bitti`, mesaj ≤ 30 KiB) | `core/data/.../p2p/P2pProtokol.kt` |
| Teslim (`POST /api/p2p/aktar` 50'şer), cihaz kaydı, duyurular (§5) | `core/data/.../p2p/P2pEsitleme.kt`, `sync/.../P2pTeslimWorker.kt` |
| Taşıma: Nearby Connections `P2P_CLUSTER`, izinler, pil kuralı, gösterim (A-P1, A-P9…A-P11) | `feature/p2p/` (`YakinTasima`, `YakinPaneli`), `feature/sos/` |

Emülatörde denenenler ve iki telefonla denenmeyenler: `DEVIR_BELGESI_INTERNETSIZ_P2P.md` §4.3 sonu.

### Ağ seçimi (G-19)

İnternetsiz Wi-Fi'de Android varsayılan trafiği mobil veriye bırakabilir. Yerel sunucu
kipinde istekler sunucunun bulunduğu Wi-Fi ağına bağlanır (`Network.socketFactory` ya da
`bindProcessToNetwork`); `NetworkMonitor` internet doğrulamasına değil sunucuya ulaşılıp
ulaşılmadığına bakar.

### Çevrimdışı yanıtı

Sunucu internetsiz kipteyken dış servise bağlı uçlar beklemeden **503** döner, başlıkta
`X-QuakeMind-Internetsiz: 1` vardır (`detail` Türkçe açıklama). Uygulama bunu "sunucuya
ulaşılamadı" değil "bu özellik internetsiz kullanılamıyor" diye yazar. `GET /api/hazir`
yanıtında `internetsiz: true|false` alanı var. Hangi özelliğin çalıştığı `GET /api/internetsiz`
(oturum gerekir) ile ölçülmüş olarak gelir: `ozellikler[].internetsiz` = `evet | kismen | hayir`.

### SOS tekrar koruması (G-23)

`POST /api/sos` artık `Idempotency-Key` başlığını kabul eder (8–128 karakter,
`[A-Za-z0-9._:-]`). Kuyruktan yeniden gönderilen SOS aynı anahtarı taşır:

| Durum | Yanıt |
|---|---|
| Anahtar ilk kez | 201 (yeni çağrı) ya da 200 + `guncellendi: true` (açık çağrı güncellendi) |
| Aynı anahtar, aynı gövde | 200 + `tekrar: true`, çağrının bugünkü hali; hiçbir şey yazılmaz, hız sınırına sayılmaz |
| Aynı anahtar, farklı gövde | 409 |
| Arada çağrı kapandıysa | Yine 200 + `tekrar: true` (durum `kapandi`); **yeni çağrı açılmaz** |

Anahtar her SOS basışında bir kez üretilir ve o kaydın bütün yeniden denemelerinde aynı kalır.

**Android (9 Aralık 2026, J-200 Faz 1):** `core/data/.../sos/SosKuyrugu.kt` SOS'u önce Room'a
(`sos_queue`) yazar, sonra gönderir; anahtar `sos-<uuid>`. Gidemezse ekran açıkken bağlantı
gelince, kapalıyken `SosSyncWorker` (WorkManager, doğrusal 30 sn bekleme) gönderir. 400/404/409/422
ve rolden gelen 403 kalıcı red; 401, 403 `SIFRE_DEGISMELI`, 408/425/429, 5xx ve ağ hatası yeniden
denenir; 72 saatten eski SOS gönderilmez. Gövde: `lat, lon, oncelik, durumSecildi, konumKaynagi
(gps|mahalle), konumDogrulukM, mahalle, kisiSayisi, ihtiyaclar, metin, kanal: android`.

### İl paketi (G-22)

Telefon bağlantı varken ilini seçip paketi indirir ve Room'da saklar; sonra internetsiz de
toplanma alanlarını ve yakın hizmetleri gösterir.

| Uç | Yanıt |
|---|---|
| `GET /api/il-paketi/iller` | `iller: [{kod, ad, toplanmaSayisi}]` (AFAD listesindeki 80 il) |
| `GET /api/il-paketi/{kod}` | `il, kod, surum, kutu, toplanma[], hizmetler[], hizmetKapsami, kaynaklar, uyari` |

- Kimlikler `/api/yakin-yerler` ile aynı (`afad-<sıra>`, OSM kimliği).
- `surum` içeriğin özetidir; elindeki sürüm aynıysa telefon yeniden indirmez. Yanıtta
  `ETag: "<surum>"` var; telefon `If-None-Match: "<surum>"` gönderirse ve paket değişmediyse
  **304** (gövdesiz) döner (9 Aralık).
- `uretildi`: kaynak verinin (AFAD listesi, hizmet dosyası) tarihi, ms.
- Hizmet noktaları yalnız harita altlığı üretilmiş bölgelerde var. `hizmetKapsami.bolgeler`
  boşsa ekran "bu ilde hizmet verisi yok" değil "bilinmiyor" der.
- Toplanma alanı bir kayıttır; açık ya da güvenli olduğunu söylemez (`uyari`).
