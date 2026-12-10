# Demo çalıştırma — simülasyon (tatbikat) sunumu

26 Eylül 2026'da uçtan uca koşuldu ve doğrulandı. Sunum sırası bu belgede.

## 1. İki sunucu

```bash
backend/venv/Scripts/python.exe -m uvicorn fastapi_app:app --host 127.0.0.1 --port 8000 --app-dir backend
```

```bash
npm --prefix konsol run dev
```

API 8000'de, konsol **http://localhost:3200** adresinde. Konsol `/api` isteklerini
8000'e yönlendirir, ayrı bir ayar gerekmez. API'nin açılması ~20 sn sürer (modeller
tembel yüklenir, ilk tatbikata kadar belleğe girmez).

## 2. Giriş

Veritabanı (`backend/veri/quakemind.sqlite3`) depoya girmez. Projeyi yeni çeken herkes
**bir kez** demo hesaplarını kendi bilgisayarında kurar:

```bash
python backend/araclar_demo_hesaplari.py
```

Araç eksik hesapları açar, var olanlara dokunmaz. Saha hesabını bir ekibe bağlar; ekip yoksa
"Demo Ekip"i açar. Var olan bir demo hesabının şifresi bilinmiyorsa `--sifreleri-sifirla` ile
demo şifresine çekilir.

| Rol | E-posta | Şifre | Giriş ekranında seç |
|---|---|---|---|
| Yönetici | `yonetici-demo@quakemind.local` | `degistir1234` | Koordinasyon |
| Koordinatör (sunum hesabı) | `demo@quakemind.local` | `degistir1234` | Koordinasyon |
| Saha ekibi | `saha-demo@quakemind.local` | `degistir1234` | Saha ekibi |
| Afetzede | `afetzede-demo@quakemind.local` | `degistir1234` | Afetzede |

Bu şifre depoda açık yazılıdır; yalnız yerel geliştirme ve tanıtım içindir. Gerçek kullanımda bu
hesaplar açılmaz.

**Giriş ekranının üç kapısı var (J-156):** Afetzede · Saha ekibi · Koordinasyon. Önce kapıyı seç;
hesabın rolü kapıya uymazsa sunucu girişi reddeder ve doğru kapıyı söyler. Demo hesabı
**Koordinasyon**, `saha-demo` **Saha ekibi** kapısından girer.

Hesap açma yalnız Afetzede kapısında. Ekip hesaplarını koordinatör konsoldaki **Kullanıcılar**
sekmesinden yönetir (tam sayfa, J-157):
- **Yeni ekip hesabı:** ad, e-posta, ekip → "Hesabı aç ve şifre üret". Tek seferlik şifre bir kez
  görünür; kişiye ilet. Kişi ilk girişte kendi şifresini koymadan hiçbir ekrana geçemez.
- **Düzenle:** tablodan bir satıra tıkla. Çekmecede ad, rol, ekip ve durumu (Aktif / Askıda)
  değiştir, **Kaydet**. Ekipsiz saha hesabı görev göremez; tablonun üstündeki uyarı bunları
  gösterir.
- **Şifre unutuldu:** çekmecede "yeni geçici şifre üret".
- **Kayıt defteri** sekmesi: kim, kime, ne zaman, ne yaptı.

Koordinatör saha hesaplarını yönetir; koordinatör ve yönetici hesabını yalnız yönetici açar ve
değiştirir. Kimse kendi rolünü ya da durumunu değiştiremez.

## 3. Tatbikatı koşturma

**Analiz → Simülasyon (tatbikat)** menüsünden gir. Sol panelde sırayla:

1. **Alan:** açılır listede ölçülmüş alan kataloğundan gelir
   (`data/tatbikat_alanlari.json`; 11 gerçek drone alanı, künyeleri ölçülü).
   Demo için: Hatay / Defne — Elektrik Mah.
2. **Görüntü katmanı:** alan başına **tek** katman vardır — `Drone ortofoto`
   (Help.NGO / OpenAerialMap, Defne-Elektrik için 2023-02-09, depremden 3 gün
   sonra). Katman kataloğun `tmsUrl` alanından gelir; her alanın kendi sağlayıcısı
   ve çekim tarihi arayüzde yazar.
   **Uyarı:** bu belge bir ara sürümde `Uydu — geniş` (Maxar) ve
   `Deprem öncesi (kontrol)` (Esri Wayback) katmanlarını da sayıyordu; bu ikisi
   arayüzde **yoktur**. Maxar geniş katmanıyla yapılan ölçümler (ör.
   `benchmark/reports/rh_duyarlilik_hatay_elektrik.json`) uç noktayla değil
   `araclar_tatbikat_kos.py` aracıyla koşulmuştur. Deprem öncesi kontrol görüntüsü
   ise ayrı bir katman değil, koşunun içindeki `kontrolKosusu` adımıdır.
   (J-107, 27 Eylül 2026)
3. **Model:** Hızlı (SegFormer-B0) · Dengeli (SegFormer-B2) · **En iyi** (U-Net MiT-B4)
4. **Tatbikatı başlat**

İnce ayarda yalnız eşik, ekip sayısı, afetzede sayısı ve tohum var. Kapanma yarıçapı
(r_h) bilerek yok — gerekçesi `EKSIKLER_VE_SORUNLAR.md` J-70'te.

## 4. Ölçülen süre (En iyi model, geniş katman)

| Aşama | Süre |
|---|---|
| Uydu görüntüsü | 7–10 sn |
| OSM yol ağı | 0–1 sn (önbellekten) |
| Model çıkarımı | ~63 sn (49 yama × 0,61 sn) |
| Lojistik | ~6 sn |
| **Toplam** | **~78 sn** |

Hızlı model ile çıkarım ~15 sn'ye iner. Arkada koşarken arayüz akıcı kalır: çıkarım ayrı
bir işçi sürecinde ve 6 iş parçacığıyla sınırlı (J-66), kalan çekirdekler API'ye ve
tarayıcıya kalır.

## 5. Sunumda gösterilecek sıra

1. **TATBİKAT şeridi** — "gerçek olay değildir", koşu boyunca ekranın üstünde durur.
2. **Kaynak paneli** — sağlayıcı, çekim tarihi, 0,482 m/piksel; "GERÇEK" rozeti.
   Afetzedelerde "senaryo" rozeti: neyin ölçüm neyin kurgu olduğu ekranda yazıyor.
3. **Hasar katmanı** — modelin kendi çıktısı, maske haritaya bindiriliyor.
4. **Kapanan yollar** — hasardan türetilen kapalı kenarlar (kırmızı).
5. **Üç rota** — deprem öncesi / kapanmalara göre / riskli kenar cezalı, aynı çift için.
6. **Arama kartı** — Dijkstra ~59 ms, A* ~34 ms, "ikisi de aynı yolu buldu".
7. **Ölçüm** — ekranda 5 görev, ölçüm 25 çiftten (ortalama uzama, en çok uzama).
8. **Kıyas kolları** — "Kapanmayı bilmeyen ekip" · "Telsizle paylaşan filo" · "QuakeMind".
   Kod adı (R0–R3) kullanılmıyor; ad sahadaki durumu anlatır. Ölçülen örnek
   (Nurdağı, 25 çift): 3,3 dk · 2,7 dk · 1,4 dk — kapanmayı önceden bilmek erişimi
   %58 kısaltıyor. Fark, ekibin kaç kapanmaya fiilen denk geldiğini izler.
   **Sunumda mutlaka söylenecek:** tatbikatta dünya = modelin kapanmalarıdır, bu yüzden
   QuakeMind kolu tanım gereği kusursuz bilgilidir; bu tablo modelin doğruluğunu değil, kapanmayı
   bilmenin kazandırdığı süreyi ölçer. Modelin doğruluğu ayrı ölçülüyor (J-65, J-70).
9. **Görevler** — mahallenin 5 gerçek giriş ağzı (OSM düğümü, yol sınıfıyla) → 5 senaryo
   afetzedesi, ETA'larıyla. Ekipler artık kilometrelerce uzaktaki tesisler değil: o kurguda
   model rota ağının %0,64'ünü görüyordu ve kapanma hiçbir rotaya denk gelmiyordu (J-80).

## 6. Tatbikat açma ve kapama

Tatbikat bir **moddur, açılır ve kapanır**:

- **Tatbikatı başlat** — koşu kuyruğa girer, TATBİKAT şeridi ekranın üstünde belirir ve
  mod değiştirsen de durur (şerit kapatılamaz: uyarı susturulamamalı).
- Koşunun bulduğu hasar noktaları veritabanına yazılır (`kaynak="uydu"`, "Tatbikat"
  etiketli). **Genel durum** ekranına geçip uydu kanalını açınca tatbikatın çıktısı orada
  da görünür — simülasyon ayrı bir ada değil (J-72).
- **Tatbikatı bitir** — koşunun yazdığı hasar noktaları silinir, şerit kalkar, katmanlar
  düşer, konsol normal akışa döner. Açık olan başka ekranlar da aynı anda çıkar (canlı
  akışa `durum: "iptal"` gider).
- Kontrol koşusu (deprem öncesi görüntü) hasar noktası **yazmaz**: orada bulunan şey
  yanlış alarm tabanıdır, olay değildir.

Doğrulandı (26 Eylül): başlat → 2 nokta yazıldı, şerit açıldı; bitir → şerit kalktı, düğme
"Tatbikatı başlat"a döndü, tatbikatın noktaları silindi, **13 gerçek nokta yerinde kaldı**.

## 7. Bilinen sınırlar (soru gelirse)

- Model **bina hasarı** buluyor; yol kapanması bundan türetiliyor — yol hasarı etiketimiz yok.
- Duyarlılık düşük: drone ortofotosunda en belirgin yıkıntıları buluyor, çoğunu kaçırıyor (J-65).
- EMSR648 yer gerçeğiyle kalibrasyonda en iyi F1 0,205 (J-70) — zayıf; kalibrasyon yeni
  modelle tekrarlanacak.
- Afetzede konumları modelin hasarlı bulduğu alanlardan seçiliyor, üretilmiş veridir.
- Yol ağı ve maskesi yerel bölge dosyasından gelir (`araclar_yerel_osm_kur.py`); Overpass
  kesilse de tatbikat çalışır. Dosya yoksa Overpass'a düşülür ve boş katman `yolKatmaniYok`
  ile yazılır (J-68, J-79).
- Trafik sağdan akar: tek yön uygulanır, sola dönüş ve U dönüşü maliyetlidir (`donus.py`).
- Kapanmaya varan ekibin kaybettiği süre beyan edilmiş bir sabittir (değerlendirme 1,0 dk +
  manevra 25 sn); sonuç bu sabite yaslanmasın diye duyarlılığı ölçülür ve raporda yazılır.

## 8. İnternetsiz gösterim (laptop + erişim noktası)

25 Kasım 2026'da eklendi, 29 Kasım'da `QUAKEMIND_INTERNETSIZ` kipiyle birleşti (J-193, J-196).
Raspberry Pi yok; laptop sunucudur. Telefonlar ve
konsol laptopun açtığı erişim noktasına bağlanır, ortamda internet yoktur (senaryo **S1**).
Telefonun hiç bağlantısı olmadığı durum (**S2**) Android tarafında ayrı iş; aşağıdaki
tabloda ayrı sütunda.

### 8.1 İnternet varken bir kez: hazırlık

```bash
pip install -r backend/requirements.txt -c backend/requirements-sabit.txt  # sabit sürümler (S-12)
cd konsol && npm ci && npm run build && cd ..        # konsol paketi (internetsiz npm çalışmaz)
python backend/araclar_internetsiz_hazirla.py --indir # uydu modeli, metin modeli, harita altlığı (HF)
python backend/araclar_p2p_anahtar.py durum           # P2P anahtarları (aşağıda)
python backend/araclar_risk_egit.py                   # risk modeli yoksa
python backend/araclar_internetsiz_hazirla.py         # denetim: eksik kalmamalı
```

Denetim her kalemi `VAR / UYARI / EKSIK` diye yazar ve eksikse komutunu verir. Aynı liste
konsolda **Profil › Telefon bağlantısı › İnternetsiz hazırlık** bölümünde görünür.

- Yerel OSM, yürüme yol ağı ve adres dizini Hugging Face'te değil, üretim betikleriyle kurulur
  (denetim komutlarını yazar).
- Tatbikat internetsiz yalnız **önbellekteki** görüntüyle çalışır
  (`backend/veri/goruntu_onbellek/`, en çok 40 dosya). Gösterilecek tatbikat alanlarını internet
  varken bir kez koşun. İnternetsiz kipte uydu işçisi bellek için açılmaz; tatbikat gösterilecekse
  `QUAKEMIND_UYDU_ISCISI=1 ./start.sh --internetsiz` (işçi ~1,2 GB tutar).
- **P2P anahtarları** (telefondan telefona SOS/ihbar ve imzalı duyuru;
  `mobile/docs/P2P_SOZLESMESI.md`). Proje genelinde tek alıcı ve tek duyuru anahtarı vardır;
  her laptopa aynısı kurulur. Bir kez üretilir, sonra dışa aktarılıp öbür laptoplara alınır:
  `python backend/araclar_p2p_anahtar.py uret` (alıcı + duyuru, yalnız ilk kurulumda bir kez),
  sonra `disari <dosya>` / öbür laptopta `ice <dosya>`. Anahtar dosyası gizlidir (depoya girmez, `veri/p2p/`).
  Anahtar yoksa P2P zarfları açılamaz ("şifreli saklandı") ve bildirimler telefonlar arası yayılmaz;
  hazırlık denetimi uyarır.
- Konsoldaki uydu/drone karoları da önbellekten verilir (`backend/veri/karo_onbellek/`;
  OpenAerialMap ve Esri Wayback, Google lisansı gereği saklanmaz). Gösterilecek bölgeyi internet
  varken konsolda bir kez açın.

### 8.2 Başlatma

1. Laptopta erişim noktasını açın (Windows: Mobil etkin nokta, genelde `192.168.137.1`;
   Linux/NetworkManager: `10.42.0.1`). Laptopun interneti kesik olabilir.
   - ⚠ **Windows Mobil etkin nokta kaynak bağlantı olmadan kapanıyor** (10 Aralık 2026, A55 ile
     denendi `[Ö]`): laptop ev Wi-Fi'ından ayrılınca etkin nokta aynı saniyede durdu. İnternetsiz
     gösterimde ayrı bir modem (interneti olmayan) ya da bir telefonun etkin noktası kullanın; laptop
     ve telefonlar ona bağlanır. Etkin nokta açıkken telefon QR'ı ilk denemede bağlandı.
2. `./start.sh --internetsiz` (eski adı `--cevrimdisi` de çalışır)
   - Sunucu `https://<laptop IP>:8443` adresinde açılır, dışarı çıkmaz.
   - Konsolu da kendisi verir: aynı adres.
   - Sertifika yoksa ya da laptopun **bütün** yerel IP'leri (erişim noktası, ev Wi-Fi'ı,
     Ethernet) sertifikada yoksa sunucu sertifikası `--otomatik` ile yeniden üretilir
     (`backend/yerel_ag.py`, S-1). Erişim noktası adresi listede ilk sıradadır. Yerel CA
     korunur, telefonların QR'i yeniden okutması gerekmez.
3. Konsola laptopta `https://localhost:8443` adresinden girin. Başka bir bilgisayardan açmak
   için `backend/veri/tls/yerel_ca.crt` o bilgisayara güvenilir kök olarak kurulur.
   CA'nın yetkisi kısıtlıdır (`backend/yerel_tls.py`, G-1):
   - **Ad kısıtı:** yalnız `localhost`, `.local`/`.lan`/`.home.arpa`/`.internal` adları ve
     özel IP'ler için sertifika imzalayabilir; anahtar sızsa bile genel bir sitenin sahtesi
     o bilgisayarda geçmez.
   - **Amaç kısıtı:** CA yalnız sunucu kimliği (`serverAuth`) için. Kod imzalama ve e-posta
     sertifikası imzalayamaz: konu adı `O=QuakeMind yerel` dışında olan ve e-posta adresi
     `quakemind.invalid` dışında olan sertifika zincirde reddedilir (OpenSSL ile ölçüldü).
     Kalan risk: konusu `O=QuakeMind yerel` olan bir kod imzalama sertifikası OpenSSL'de
     geçer; Windows'ta zincir davranışı denenmedi. Bu yüzden CA'yı Windows'a kurarken
     "Sertifika amaçları" sekmesinde yalnız **Sunucu Kimlik Doğrulaması**nı açık bırakın.
   - 9 Aralık 2026'dan önce üretilmiş CA'da amaç kısıtı yoktur (29 Kasım'dan öncekinde ad
     kısıtı da yok); hazırlık denetimi uyarır. Yenileme:
     `python backend/araclar_yerel_sertifika.py --yeni-ca --otomatik` (telefonlar QR'i
     yeniden okutur).
4. **Profil › Telefon bağlantısı**: QR, adresler ve uyarılar. Telefonlar erişim noktasına
   bağlanıp uygulamada QR'i okutur (Android tarafı: `mobile/docs/BACKEND_INTEGRATION.md`,
   "Yerel sunucu").

Üst çubukta **İnternetsiz** rozeti görünür. Dış servise bağlı uçlar beklemeden 503 döner;
yanıt başlığında `X-QuakeMind-Internetsiz: 1` vardır. Hangi özelliğin bu makinede çalıştığını
sunucu diskten ölçüp `GET /api/internetsiz` ile verir (özellik matrisi); aşağıdaki tablo bunun
elle yazılmış özetidir, çelişirse uç doğrudur.

### 8.3 Ne çalışır

`[K]` kodda ve testte doğrulandı; `[Y]` henüz yapılmadı; "denenmedi" = kodda var ama model
dosyasıyla uçtan uca koşulmadı.

| Özellik | S1 (laptop + erişim noktası) | S2 (telefonda bağlantı yok) |
|---|---|---|
| Giriş, misafir oturumu, hesaplar | Çalışır `[K]` | Son oturumla açılış denetlenmedi (G-21) |
| SOS | Çalışır, tekrar koruması var `[K]`. Web'de gidemeyen SOS tarayıcıda kuyruğa girer, bağlantı gelince aynı anahtarla gider `[K]` (W-8, W-9) | Android kuyruğu ve SMS yedeği yok `[Y]` (G-23) |
| Telefondan telefona (P2P) SOS ve ihtiyaç/yazılı ihbar | Sunucu tarafı hazır: imza, şifre, araçlar arası tekrar ayıklama, atlama ve gecikme kaydı `[K]`; benzetimle sınandı | Android tarafı yapılmadı `[Y]` (Deha) |
| Yazılı ve ihtiyaç ihbarı | Dış servis kullanmaz; internetsiz kipte denenmedi | Cihazda kuyruğa girer, bağlantı gelince gider |
| Fotoğraf incelemesi | Kamera modelleri diskte; denenmedi | Yok; cihazda canlı kamera G-04 `[Y]` |
| Metin incelemesi | Metin modeli diskteyse; denenmedi | Yok |
| Toplanma alanları, yakın hizmetler | Çalışır `[K]`; hizmetler altlığı üretilmiş bölgede | İl paketi ucu hazır `[K]`, Android'de saklama yok `[Y]` (G-22) |
| Yürüme rotası (kendi yol ağımız) | Yol ağı üretilmiş bölgede | Yok |
| Yedek sokak rotası (OSRM) | Çalışmaz: 503 `[K]` | Yok |
| Harita altlığı | Diskteki bölgeler `[K]` | Android'de yok `[Y]` |
| Uydu/drone karoları (konsol) | Yalnız önbellektekiler (OAM, Esri); önbellekte yoksa 503 `[K]` | — |
| Uydu hasar analizi | Çalışmaz: 503, görüntü internetten `[K]`; sonuçlar merkezden eşitlemeyle gelir | — |
| Tatbikat | Yalnız `QUAKEMIND_UYDU_ISCISI=1` ve önbellekteki görüntüyle `[K]`; denenmedi | — |
| Deprem riski | Son indirilen katalogla; tazeleme 503 `[K]` | — |
| Canlı akış, ekip sevki, duyuru | Dış servis kullanmaz; internetsiz kipte denenmedi. Duyuru P2P anahtarı varsa imzalı duyuru olarak da üretilir `[K]` | Telefonlar arası duyuru Android'de yok `[Y]` |
| Merkezle eşitleme | İnternet gelince kendiliğinden (`esitleme.py`, J-194); merkezin reddettiği kayıt kaybolmaz, konsolda görünür ve yeniden gönderilir `[K]` (S-2). İnternetteki merkez için HTTPS zorunlu (S-6). İki gerçek sunucuyla denenmedi | — |

### 8.4 Test protokolü

Ölçüm hedefini önceden yazın (`CLAUDE.md` §8). Her koşuda laptopun modeli, RAM'i ve
işlemcisi, telefon sayısı ve modelleri kayda geçer. README en az 8 GB, önerilen 16 GB RAM
diyor; 8 GB'lık laptopta tatbikatı gösterimden önce bir kez koşup süresini ölçün.

**S1 — laptop + erişim noktası.** Laptopun interneti kesik, telefonlarda mobil veri kapalı.

1. `QUAKEMIND_UYDU_ISCISI=1 ./start.sh --internetsiz`; hazırlık denetiminde `EKSIK` yok.
2. Konsolda **Telefon bağlantısı**: QR görünüyor, uyarı yok.
3. Telefon: misafir giriş → SOS. Konsolda SOS kuyruğuna düşme süresi ölçülür.
4. Telefon: yazılı ihbar, fotoğraf ihbarı, ihtiyaç talebi → konsolda görünüyor.
5. Konsol: SOS'a ekip ata → telefon gelen ekibi görüyor.
6. Telefon: toplanma alanı ve yürüme rotası.
7. Konsol: tatbikat (önbellekteki alanla) koşuyor, süre ölçülür.
8. **Telefon bağlantısı › İnternetsiz hazırlık**: "dış adrese çıkma denemesi olmadı" yazıyor;
   yazmıyorsa engellenen adresler listelenir ve hangi kodun dışarı çıkmak istediği bulunur.
   Sayaç API ile uydu ve metin işçilerinin toplamıdır (S-4).
9. **P2P, sunucu tarafı** (Android hazır olmadan): laptopta
   `QM_SIM_SIFRE=... python backend/araclar_p2p_simulasyon.py --sunucu https://<IP>:8443 --ca backend/veri/tls/yerel_ca.crt --eposta <köprü hesabı>`.
   Benzetimdeki SOS'lar **gerçek kayıt** açar (metni `[BENZETIM]`); gösterim veritabanında
   koşmayın. Sunucusuz deneme: `python backend/araclar_p2p_simulasyon.py --yerel`.
   Benzetim telefonların hareketini varsayar; saha teslim oranı ölçmez.

**S2 — telefonda bağlantı yok** (Android tarafı bitince). Telefon uçak kipinde.

1. Uygulamayı soğuk açın: son depremler, duyurular, toplanma alanları tarihleriyle görünüyor.
2. Yazılı ihbar ve SOS kuyruğa giriyor; SOS ekranında SMS yedeği açılıyor.
3. Erişim noktasına bağlanın: kuyruk bir kez boşalıyor, konsolda tek SOS ve tek ihbar görünüyor.

| Tarih | Laptop (model, RAM, işlemci) | Telefonlar | SOS → konsol (sn) | Tatbikat (sn) | Engellenen dış istek | Not |
|---|---|---|---|---|---|---|
| 10 Ara 2026 | HUAWEI RLEF-XX, 16 GB, i7-12700H | 1 × Samsung A55 (SM-A556E, Android 17) | ≤5,6 (sunucu veritabanına; ölçüm aracının 2–3 sn'si dahil) · S2: Wi-Fi IP'den 0,8 | koşulmadı | bakılmadı | Erişim noktası değil, ev modemi Wi-Fi'ı. Fotoğraf ihbarı ve tatbikat koşulmadı. Ayrıntı `MOBIL_DEVIR_BELGESI.md` §5a |
