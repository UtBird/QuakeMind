# QuakeMind — Yazılım Mimarisi

Bu belge sistemin nasıl kurulacağını anlatır: katmanlar, veri sözleşmesi, işin nerede
yapıldığı, ölçek eşikleri ve ölçüm bütçeleri. Kurallar `CLAUDE.md`'de, tasarım sistemi
`ARAYUZ_KARARLARI.md`'de.

Son güncelleme: 28 Kasım 2026 (internetsiz kip ve merkez–saha eşitlemesi — §14) · Kapsam: web + backend; Pi donanımı ve mobil ayrı

---

## 1. Bugünkü bileşenler

| Bileşen | Yer | Durum |
|---|---|---|
| API | `backend/fastapi_app.py` (61 satır) + `cekirdek.py` + `uclar/` (14 modül, 61 uç) | 21 Eyl'de bölündü (Faz 5), davranış farkı 0 |
| Uydu bölütleme (SegFormer MiT-B4) | `apps/road_damage/` | Çalışıyor, ayrı işçiye taşınacak |
| Metin sınıflandırma + NER (BERTurk) | `apps/disaster_nlp/` | Çalışıyor |
| Deprem riski (CatBoost) | `apps/earthquake_risk/` | İstek yolunda eğitiliyor — düzeltilecek |
| Kamera tespiti (YOLO ×2) | `apps/camera_detection/` | Çalışıyor |
| Yol ağı ve rota (OSM + A\*) | `apps/road_damage/utils/network.py` | Bölge bazlı çizge, önbellekli |
| Depo (SQLite, 15 tablo, WAL) | `depo/sqlite_surucu.py` | Çalışıyor; bütün yeni uçlar burada (13 Kas) |
| Mekânsal depo (PostGIS, 6 tablo) | `utils/postgis_manager.py` | **Çalışmıyor**: makinede PostgreSQL yok, eski yol hasarı uçları yedek kipte. Hedef mimari (§3) |
| Web (Next.js 14 + Leaflet) | `quakemind-web/` | Yerini yeni konsol alacak |
| Tanıtım sitesi (Astro) | `tanitim/` | İskelet kuruldu (20 Eyl): tek sayfa, sıfır istemci JS, ekran görüntüleri eklenecek |
| Yeni konsol (Vite + React) | `konsol/` | İskelet kuruldu (20 Eyl): token'lar, giriş, kalıcı harita kabuğu, modlar, tek SSE istemcisi. Uçlar bağlı değil |

> `HANDOFF.md`'de web için "React-Leaflet (60 FPS GPU harita)" yazıyor. Leaflet GPU'da
> çizmez; her nesneyi DOM/Canvas 2D üzerinden işler. Bu ifade düzeltilmeli.

---

## 2. Temel ilke: iş nerede yapılır

Performansı belirleyen şey kütüphane değil, işin yapıldığı yerdir.

```
ÖNCEDEN (ağır iş, bir kez)        SUNUCU (her istek, hafif)      TARAYICI (GPU)
────────────────────────────      ─────────────────────────      ──────────────
model işçileri (ONNX, kuyruk)  →  FastAPI + SQLite (hedef PostGIS) →  olay katmanları (ikili veri)
yoğunluk ızgarası (veri değişince) → ızgara dosyası (4 kanal) →  birleşik ısı (ağırlık GPU'da)
karo üretimi (tek seferlik)    →  statik karo (CPU harcamaz)  →  altlık + uydu (MapLibre)
```

Üç kural:

1. Model hiçbir zaman kullanıcı isteğinin içinde koşmaz.
2. Sunucu istek anında hesap yapmaz, hazır olanı dağıtır.
3. Tarayıcı çizimi GPU'da yapar, ana iş parçacığı yalnız arayüzle uğraşır.

---

## 3. Veri sözleşmesi ve depo

Bütün çıkarım çıktıları tek biçime iner:

```
(konum, hasar/aciliyet skoru, güven, zaman damgası, kaynak tipi)
```

**Bugün (13 Kasım 2026): SQLite.** Çalışan sistemin deposu `backend/veri/quakemind.sqlite3`.
Sürücü `depo/sqlite_surucu.py`: WAL kipi, `synchronous=NORMAL`; tek yazma bağlantısı (kilitli)
ve iş parçacığı başına salt-okunur okuma bağlantısı. Okumalar yazmayı beklemez, yazmalar
okumayı beklemez (J-158). Uç noktalar SQL görmez, yalnız depo yöntemlerini çağırır (depo deseni). ORM yok;
parametreli SQL kullanılır. Tablolar: `kullanicilar`, `oturumlar`, `hesap_kayitlari`,
`hasar_noktalari` (ortak sözleşme), `sos_cagrilari`, `ekipler`, `gorevler`, `gorev_adimlari`,
`yol_kapanmalari`, `bildirimler`, `ihbarlar`, `ihbar_fotograflari` ve yardımcıları. Mekânsal
indeks yok: konum `(lon, lat)` b-tree indeksiyle, kutu sorgusuyla süzülür. Zaman pencereli
sorgular kapsayıcı indekslerden okunur: `ix_sos_zaman_kapsar (zaman, lon, lat, durum)`,
`ix_hasar_zaman_kapsar (zaman, kaynak, skor)`, `ix_sos_kullanici_zaman`. Gruplamada `+durum`
yazılır, yoksa planlayıcı durum indeksini seçip tabloyu tarar. Ölçülen başarım J-158'de
(50 SOS/sn, 5 konsol, 1 milyon satır: yazma p95 1,2 ms, güncellik gecikmesi p95 1,45 sn).

**Hedef: PostGIS.** `depo/__init__.py` önce PostGIS'i deneyecek biçimde yazıldı ama
`postgis_surucu.py` henüz yok. Aynı depo yöntemleri yazılınca uçlar değişmeden geçilir.
Hedef tablolar (GIST mekânsal indeksli): `damage_points`, `road_blockages`, `sos_alerts`,
`afad_assembly_points`, `osm_safety_polygons`, `users`. Bu altı tablo bugün yalnız eski
`utils/postgis_manager.py`'de tanımlı ve makinede PostgreSQL olmadığı için kullanılmıyor.

Afetzede ihbarları (22 Eylül 2026, J-51) ayrı tabloda durur: `ihbarlar` ve
`ihbar_fotograflari`. Afetzede önce fotoğrafını ya da metnini modele inceletir; bu adım kayıt
açmaz. İhbarı gönderince kayıt açılır. Modelin çıktısı sunucudaki incelemeden okunur,
istemciden alınmaz. Model hasar ya da aciliyet çıkardıysa ihbar bu sözleşmeye de nokta
olarak düşer (kaynak `kamera` / `metin`). İhtiyaç talebi hasar değildir; ısıya yazılmaz.

Sevk görevi (22 Eylül 2026, J-54): her sevk `gorevler` tablosunda bir kayıttır. Kayıtta
şunlar var: olay (SOS ya da ihbar), ekip, giden kişi sayısı, atayan, durum ve her adımın
zamanı (atandı → yolda → olay yerinde → tamamlandı; her an iptal). `gorev_adimlari` her
adımı kimden geldiğiyle tutar: ekibin telefonu ya da koordinasyon. Kurallar
veritabanındadır:
- Bir ekibin tek açık görevi olur (kısmi benzersiz indeks). Aynı ekip iki yere birden
  gönderilemez.
- Olaya zaten ekip gidiyorsa ikincisi yalnız "ek destek" olarak gider.
- Olaydaki son görev bitince olayın durumu eşitlenir. İş bitti ise olay kapanır; iptal ya
  da "olay sürüyor" ise SOS kuyruğa döner.
- Olay kapatılınca açık görevler biter.

Ekipten olaya uzaklık ve süre (J-55) araç ağından gelir. Ağ, yerel OSM kopyasından
bölge başına bir kez üretilir (`araclar_arac_agi_uret.py`). Tek yönlere uyar ve bellekte
durur. Arama olaydan ters ağda tek Dijkstra'dır (medyan 22 ms) ve önbellektedir. Süre, yol
türüne göre ortalama hız varsayımıyla hesaplanır; anlık trafik yok.

Ekip ve olay farklı şehirlerdeyse bölgeler arası ağ kullanılır. Bu ağda beş şehir ve
aralarındaki ana yollar birliktedir (513 bin düğüm, arama medyan 111 ms). Şehir dışında ayrı
bir hız varsayımı vardır. Beş şehri kapsayan kutunun dışındaki ekip için kuş uçuşu yazılır.

API iki ara katmanla sarılıdır (25 Eylül 2026). **CORS** en dışta ve adres listesiyle
çalışır (J-60); yıldız değil, çünkü kimlik bilgisiyle birlikte yıldız her siteye kapı açar.
**Gzip** onun içindedir ve 500 bayttan büyük yanıtları 6. seviyede sıkıştırır (J-61); canlı
akış bunun dışındadır, çünkü akışlı yanıtta sıkıştırma olayları tamponlar ve kural 4'ü
çiğner. Ölçüm: konsolun açılışta istediği 16 ucun toplamı 660 KB → 134 KB.

Yetki durumu (24 Eylül 2026, J-53): 91 ucun 51'i rol ya da kimlik ister, 6'sı yalnız eski
webin kullandığı uçlardır ve varsayılanı kapalı bir bayrağın arkasındadır
(`QUAKEMIND_ESKI_UCLAR`), 34'ü hâlâ açıktır (dökümü J-59'da). Model koşturan uçlar —
kamera, metin ve uydu analizi — kimliksiz çalıştırılamaz.

Haritanın başvuru katmanları (24 Eylül 2026, J-56) tek bir modülden gelir
(`uclar/katmanlar.py`): yol kapanmaları depodan, depremler `query.csv` katalogundan
(Kandilli + USGS), fay hatları GEM etkin fay veri setinden, toplanma alanları AFAD
listesinden. Hepsi kutuyla sorulur, kimlik ister ve yanıtında kendi kaynağını taşır; arayüz
kaynağı koda gömmez. Dosyalar açılışta bir kez belleğe alınır, istek yolunda ayrıştırma
yoktur (kural 3). Bu katmanlar bölgeye göre değişmediği için istemci bir kez ister ve
önbellekte tutar; yalnız kapanmalar, analiz bitince gelen canlı mesajla tazelenir.

Ekibin görevde olup olmadığı saklanmaz, görevlerden okunur. Eskiden ekip üç çağrıya atanmış
iken "müsait" görünüyordu. `ekipler` tablosu kurum, tür ve kişi sayısı alanlarını kazandı.
`kullanicilar.ekip_id` saha hesabını ekibe bağlar. Eski veritabanı açılışta tamamlanır
(`ALTER TABLE ... ADD COLUMN`), veri kaybolmaz.

Eklenecek indeksler: zaman kolonlarında BRIN (append-only), `source_type` için kısmi
indeks, bölge kimliği için b-tree.

Arayüz modellere değil bu sözleşmeye bağlanır.

---

## 4. Çıkarım mimarisi

**Kuyruk.** Bugün: süreç içi `ProcessPoolExecutor` (`cekirdek.py` `road_damage_pool`) ve
bellekteki iş kaydı (`road_damage_jobs`, sınırlı sayıda iş tutar). Sunucu yeniden başlarsa
koşan ve biten işlerin kaydı kaybolur. Hedef: ek servis kurulmadan Postgres tablosu +
`FOR UPDATE SKIP LOCKED`. İş kaydı: `(id, tip, parametreler, durum, ilerleme, sonuç, hata, zaman)`.

**İşçi süreç.** Modeller tek bir çıkarım işçisinde yüklenir. Bugün modeller
`fastapi_app.py:123-145` içinde, import sırasında yükleniyor; uvicorn birden çok worker ile
çalıştığında her worker aynı modelleri kendi belleğine ayrıca yükler.

**Model yükleme.** Tembel yükleme + uzun süre kullanılmayanı bellekten atma (LRU).
Hangi modüllerin açık olduğu yapılandırmayla belirlenir.

**Hız ve bellek.** Sıra: (1) ONNX Runtime'a geçiş, (2) BERT için dinamik int8 nicemleme,
(3) SegFormer pencerelerini toplu işleme, (4) iş parçacığı sayısını fiziksel çekirdeğe
sabitleme. Her adımdan sonra doğruluk (F1 / IoU) yeniden ölçülür ve kaydedilir.

**Eğitim.** Ayrı komut, çıktı dosyaya yazılır, API yalnızca yükler. CatBoost bugün
`risk_engine.py:408` → `:294` yolunda istek sırasında eğitiliyor (800 iterasyon, derinlik 8)
ve diske yazılmıyor.

---

## 5. Birleşik ısı haritası

Rapor 2.4.3'teki Gauss çekirdekli yoğunluk haritası, dört kanal (uydu, kamera, metin, SOS)
için **ayrı ayrı** üretilir.

**Hesap.** Noktaları metrik ızgarada say (`np.histogram2d`, ağırlık = skor × güven × zaman
sönümü), sonra tek bir Gauss bulanıklaştırması uygula (`scipy.ndimage.gaussian_filter`).
Maliyet "nokta × hücre" yerine "nokta + hücre" olur; nokta sayısından bağımsız hale gelir.
Bugünkü `apps/road_damage/utils/heatmap.py` her nokta için tüm ızgarayı Python döngüsüyle
geziyor.

**Geçiş şartı.** Yeni yöntem, eski fonksiyonla aynı girdide karşılaştırılır (hücre başına
en büyük fark raporlanır). Makaledeki sayılar değişmemeli.

**Ölçek.** Normalizasyon **mutlak** olur; istek başına maksimuma göre ölçeklenmez. Aksi
halde aynı mahalle, harita kaydırılınca başka renkte görünür (bugünkü davranış).

**Taşıma.** Dört kanal hücre başına 4 bayt olarak tek ikili dosyada gider. 25 m hücreli
10 × 10 km'lik bölge = 400 × 400 hücre = 640 KB (sıkıştırmasız).

**Karışım.** Ağırlıklı toplama ve renklendirme tarayıcıda, ekran kartında yapılır. Kullanıcı
ağırlığı değiştirince sunucuya istek gitmez. Negatif ağırlık desteklenir: "uydu yıkık
gösteriyor ama çağrı yok" sorusu böyle sorulur.

**Ekranda görünen = makaledeki.** Bant genişliği tanımı sunucuda kalır; istemci ikinci kez
bulanıklaştırma yapmaz. Bugünkü `leaflet.heat` sunucunun ızgarasını 28 piksel yarıçapla
yeniden bulanıklaştırıyor.

---

## 6. Canlı veri

Tek bir SSE akışı: `/api/live`. Sunucu yalnızca değişiklik olduğunda mesaj gönderir;
mesaj tipleri: yeni SOS, iş durumu, yeni analiz, ısı sürümü, ekip konumu.

**Durum (20 Eyl):** uç kuruldu — `backend/canli_yayin.py` (süreç içi olay yolu) +
`GET /api/live`. Bugün yayınlananlar: hasar analizi iş durumu (ilerleme, bitti, hata),
yeni analiz ve yeni SOS. Tek uvicorn worker'ı varsayar; çok worker'a geçilince
`yayinla` gövdesi Postgres `LISTEN/NOTIFY`'a bağlanacak, abonelik ve uç aynı kalacak.

Çoklu worker'da yayın için Postgres `LISTEN/NOTIFY` kullanılır; Redis gerekmez. **13 Kasım
2026 itibarıyla PostgreSQL yok;** sistem tek worker'la çalışır ve yayın süreç içidir.

İstemci tarafında SSE mesajı ilgili sorguyu tazeler (TanStack Query). Yoklama yapılmaz.
Aynı sorgu anahtarına gelen mesajlar 1 sn'lik pencerede birleşir (`canliAkis.ts`
`birlestirici`, J-158). İlk mesaj hemen tazeler, yoğunlukta en çok 1 sn gecikme olur. Afette
her SOS her konsolda tam listeyi istetmesin diye.

**Durum (22 Eyl):**
- Mesaj tiplerine `bildirim` (J-45) ve `ihbar` (J-51: afetzede fotoğraf, yazılı ve ihtiyaç
  ihbarı ile durum değişikliği) eklendi.
- Afetzede yalnız kendi kaydının kimliğini ve durumunu alır.
- İstemci mesaja göre yalnız değişen sorguyu tazeler. Örnek: ihbar ısıya nokta yazdıysa
  yalnız o kanalın ızgarası tazelenir.
- Canlı modda sorguların bitişi açıktır. Eskiden son dakikaya bağlıydı ve yeni kayıt 60 sn'ye
  kadar geç düşüyordu (J-52). Başlangıç 15 dakikalık çapaya yuvarlanır (J-46).
- `gorev` mesajı eklendi (J-54): görev açıldı ya da durumu değişti. Konsol olayı, ekip
  listesini ve aday ekipleri tazeler.
- Afetzedeye gidenler: kendi olayının `gorev` mesajı ve o olaya giden ekibin `ekip-konumu`
  mesajı. Bu mesajlar koordinat taşımaz; istemci kendi çağrısını yeniden ister. Başka
  ekiplerin konumu gitmez.
- Ekibin telefonu konumunu sayfa açıkken gönderir: en çok 30 sn'de bir ya da 25 m'den fazla
  yer değişince. Bu yoklama değildir; cihaz konum verdikçe gider.

---

## 7. Arayüz mimarisi

- **Vite + React + TypeScript**, tek sayfa uygulaması. Statik dosyalara derlenir; çalıştırmak
  için Node sunucusu gerekmez.
- **Tek kalıcı harita.** Harita uygulama iskeletinde bir kez kurulur. Sayfalar yerine
  **modlar** vardır (genel durum, SOS, yol ve rota, hasar analizi, metin, risk); mod
  değişince yan paneller ve açık katmanlar değişir, harita yerinde kalır.
- **Rota bazlı kod bölme.** Afetzede ekranı analiz modüllerini indirmez. Harita motoru SOS formu
  çizildikten sonra tembel yüklenir. Form ilk açılışta 137 KB (gzip) JS ile çalışır; harita
  ~560 KB ile arkadan gelir. İhbar pencereleri de yalnız açılınca iner (J-51). Karar 22 Eylül
  2026'da kullanıcıdan geldi (J-50); önceki kural haritayı hiç indirmemekti.
- **Büyük veri ikili formatta** gelir (Arrow / typed array); JSON yalnız küçük yanıtlar için.
- **Ağır çözümleme Web Worker'da** yapılır; ana iş parçacığı bloklanmaz.
- Durum: sunucu verisi TanStack Query, arayüz durumu Zustand.

---

## 8. Harita veri hattı ve ölçek eşikleri

**Altlık bizim.** Yollar, yapılar ve su kendi verimizden çizilir (OSM + Copernicus).
Dışarıdan karo servisi zorunlu değildir; kullanılırsa yalnız kolaylık içindir.

**Yürüme yol ağı da bizim (22 Eylül 2026, J-44).** Beş bölgenin yürünebilir yolları
yerel OSM kopyasından bir kez üretilir: `araclar_yol_agi_uret.py` → `veri/yol_agi/`.
- Sunucu ağı bir kez belleğe alır (`yol_agi.py`).
- Afetzede rotası tek bir Dijkstra koşusudur (~25 ms). Araç motorunun hasar cezası
  (`risk_weight`) kullanılır; bilinen kapanmalar yumuşak maliyetle dolaşılır.
- Dış rota servisine yalnız yol ağı olmayan bölgede ve afetzede isteyince gidilir.

**Eşikler:**

| Katmandaki nesne sayısı | Yöntem |
|---|---|
| ≤ ~100 bin | Doğrudan gönder (ikili), tek katmanda çiz |
| > ~100 bin | Vektör karo (MVT): tarayıcı yalnız ekrandaki karoyu ve o zoom seviyesindeki ayrıntıyı ister |
| Zaman süzmesi, yüz binlerce olay | Süzmeyi ekran kartına taşı (deck.gl DataFilterExtension) ya da karo seviyesinde yap |
| Uydu görüntüsü | Bir kez karoya çevir (WebP piramidi / PMTiles); istek anında görüntü işleme yapma |

Isı haritası bu eşiklerden bağımsızdır: tarayıcı nokta sayısı ne olursa olsun tek bir doku
çizer.

**Bilinen kırılma noktaları:** büyük veriyi JSON ile göndermek (asıl darboğaz ayrıştırma),
düşük zoomda her nesneyi çizmek, çok sayıda etiketi aynı anda yerleştirmek, veriyi JS
nesneleri olarak bellekte tutmak.

---

## 9. Kimlik ve yetki

- Kimlik tek yerden verilir: FastAPI + kendi `users` tablosu + JWT. (Bugün web'de Firebase
  ile backend token'ı birbirini tanımıyor.)
- Şifre: bcrypt/Argon2. Erişim token'ı kısa ömürlü, yenileme token'ı httpOnly çerezde.
- Roller: afetzede · saha ekibi · koordinatör · yönetici. Rol yalnızca veritabanından okunur.
- Kayıt düzeyinde kontrol: afetzede yalnız kendi çağrısını görür; ekip yalnız kendi görevini
  bırakabilir.
- Sevk (J-54, 22 Eyl):
  - Koordinatör ve yönetici her ekibi gönderir, her görevi günceller.
  - Saha hesabı yalnız bağlı olduğu ekip adına çalışır: kendi ekibini gönderir, kendi
    görevini ve konumunu günceller.
  - Hesabı ekibe koordinasyon bağlar.
  - Afetzede kendi olayına giden ekibin adını, kişi sayısını, aşamasını ve görev açıkken
    konumunu görür (kullanıcı kararı). Kimin atadığını ve iç notu görmez.
- Bölge bazlı yetki (ekip yalnız atandığı bölgeleri görür) ikinci aşamada eklenir.

---

## 10. Ölçüm bütçeleri

Taban çizgi alınmadan iyileştirme yapılmaz. Ölçülecekler:

| Ölçüm | Hedef |
|---|---|
| Etkileşime tepki (INP) | < 200 ms |
| Mod geçişi | < 200 ms |
| Harita kaydırırken kare hızı (10 bin nokta) | 60 fps |
| İlk açılışta ana içerik (LCP) | < 2,5 s |
| Uç nokta gecikmesi (p95) | ölç, sonra hedef koy |
| Süreç başına RAM | ölç, sonra hedef koy |
| Sekme başına istek/dakika | SSE sonrası ~0 (yalnız değişiklikte) |

2209-A başvurusunun başarı ölçütlerinde bir `<500 ms` gecikme hedefi var
(`OPTIMIZASYON_ANALIZI.md` madde 47) ve bugüne kadar izlenmiyor.

---

## 11. Bugünkü kod ile hedef arasındaki fark

> **Durum notu (21 Eylül).** Aşağıdaki satırların çoğu kapatıldı; ölçümler
> `TASIMA_PLANI.md` Faz 1-4'te. Eski web'in kendi sorunları (yoklama, kendi
> harita örnekleri, keyfi yazı boyutları) devam ediyor — o taraf devralınana
> kadar dokunulmuyor.

| Bulgu | Yer | Ölçüm | Durum |
|---|---|---|---|
| Giriş, istemcinin gönderdiği rolle hesap açıyor | `fastapi_app.py:2333` | `"role":"admin"` gönderen admin oluyor | Yeni `/api/oturum/*` akışında kapatıldı; eski uç duruyor |
| Yetki kontrolü neredeyse hiç yok | `fastapi_app.py` | 44 uç noktanın 0'ında | Yeni uçların hepsinde `Depends` var |
| CatBoost istek yolunda eğitiliyor, diske yazılmıyor | `risk_engine.py` | 38,8 sn ilk istek | **Kapandı**: eğitim ayrı komut, istek ortanca 168 ms |
| Modeller her worker'da ayrı yükleniyor | `fastapi_app.py:123-145` | import sırasında | YOLO tembel yüklemeye alındı: API süreci 932 → 571 MB |
| Isı haritası nokta başına Python döngüsü | `utils/heatmap.py` | 20 bin noktada 15,8 sn | **Kapandı**: 14,7 ms (1.079×) |
| Isı, istek başına maksimuma göre ölçekleniyor | `utils/heatmap.py` | aynı yer farklı renkte | **Kapandı**: mutlak ölçek, referans yanıtta |
| `leaflet.heat` sunucunun ızgarasını yeniden bulanıklaştırıyor | `components/map/HeatmapLayer.tsx:19` | 28 px yarıçap + 22 px blur |
| Yoklama | `app/command/map/page.tsx` | sekme başına ~65 istek/dk |
| Her sayfa kendi haritasını kuruyor | `app/command/**` | 6 sayfada 8 harita örneği |
| Keyfi yazı boyutları | `quakemind-web/src` | 139 adet `text-[Npx]` |

---

## 12. Geçiş planı

1. **Ölç.** Yukarıdaki bütün satırlar için taban çizgi al.
2. **Backend düzeltmeleri** (yeni arayüzden bağımsız, eski web de faydalanır):
   kimlik ve yetki, modelleri işçiye taşıma, CatBoost'u dosyaya yazma, ısı haritasının
   hızlı yolu, `fastapi_app.py`'nin `APIRouter`'lara bölünmesi, tek SSE akışı.
3. **Yeni konsol iskeleti** (`konsol/`): giriş, kalıcı harita kabuğu, SSE, tasarım token'ları.
4. **Modları tek tek taşı:** en ağır ikisi (genel durum haritası, yol ve rota) önce.
5. **Devralma:** onay verilince `quakemind-web` yerini `konsol`a bırakır.

---

## 13. Karar günlüğü

| Tarih | Karar |
|---|---|
| 19 Eyl 2026 | Raspberry Pi ve internetsiz çalışma ertelendi; odak web + backend |
| 19 Eyl 2026 | Yeni arayüz Vite + React; Astro yalnız tanıtım sayfası için uygun (uygulama için değil), Next.js'in sunucu tarafı bu işte kazanç sağlamıyor |
| 19 Eyl 2026 | Harita: MapLibre + deck.gl, kendi harita stilimiz |
| 19 Eyl 2026 | Tek SSE akışı; yoklama kaldırılacak |
| 20 Eyl 2026 | Koyu tema; referans: Linear uygulaması + Zoom Earth |
| 20 Eyl 2026 | Isı haritası: kanal başına ızgara sunucuda, ağırlıklı karışım GPU'da, mutlak ölçek, negatif ağırlık desteklenir |
| 20 Eyl 2026 | Zaman aralığı varsayılan **canlı**: pencere şimdiye kilitli, geri çekilince geçmiş moduna geçer |
| 20 Eyl 2026 | Yeni konsol ayrı klasörde geliştirilir, onaydan sonra devralır |
| 22 Eyl 2026 | Ekip-olay uzaklığı araç yolundan (J-55): kendi araç ağımız, tek yöne uyar; süre yol türü hız varsayımıyla, trafik verisi yok. Konum 10 dakikadan eskiyse afetzedeye süre gösterilmez |
| 22 Eyl 2026 | Sevk bir görev kaydıdır (J-54). Ekip durumu görevden okunur. Durumu hem ekip telefonundan hem koordinasyon işaretler. Afetzede kendi olayına gelen ekibin adını, kişi sayısını ve konumunu görür |
| 28 Kas 2026 | İnternetsiz çalışmanın yazılım tarafı başladı (Pi donanımı hâlâ yok): `QUAKEMIND_INTERNETSIZ` kipi, ölçülen özellik matrisi, karo önbelleği, merkez–saha eşitlemesi (§14) |
| 28 Kas 2026 | Eşitleme tek yönlü iş akışı: SOS ve ihbar sahadan merkeze yalnız ham kayıt olarak gider, merkezde atanmaz; hasar ve kapanma iki yönlü (gözlem, iş akışı değil) |
| 28 Kas 2026 | Karo önbelleği analiz görüntüsünün kuralıyla (J-172): OpenAerialMap ve Esri Wayback saklanır, Google saklanmaz |

---

## 14. İnternetsiz çalışma ve eşitleme

Hedef (OPTIMIZASYON_ANALIZI Bölüm 0): afet bölgesindeki saha sunucusu (Pi ya da dizüstü,
hotspot) internet olmadan bölgesine hizmet verir, bağlantı gelince merkezle kayıt alışverişi
yapar. Pi donanımı yok; aşağıdakiler aynı kodun herhangi bir makinede çalışan kısmıdır.

**Kip.** `QUAKEMIND_INTERNETSIZ=1` (`backend/internetsiz.py`). `fastapi_app` ilk satırlarında
uygulanır: Hugging Face istemcisi ve analiz işçileri ağa çıkmaz, yol maskesi yalnız yerel OSM
kopyasından, eksik altlık indirilmez. Yalnız dış serviste çalışan uçlar (uydu analizi, Wayback,
OAM araması, OSRM yedek rotası, deprem kataloğu tazeleme) beklemeden 503 ve nedenini döner;
eskiden internet yokken 10–20 sn zaman aşımını bekliyorlardı. Kip merkezle eşitlemeyi kapatmaz.
Ağ koruması: kip açıkken `socket.getaddrinfo`, `gethostbyname` ve soketin `connect`'i sarılır
(G-6); yerel olmayan ad ya da genel IP API sürecinde ve analiz/metin işçilerinde anında
reddedilir ve sayılır (unutulmuş bir dış çağrı da dışarı gitmez; sayaç süreç başına dosyada,
hazırlık ekranı toplamı gösterir). Windows'ta asyncio Proactor yolu kapsanmaz; güvenlik duvarı
değildir. Merkezin adresi (`QUAKEMIND_MERKEZ_URL`) ve `QUAKEMIND_INTERNETSIZ_IZINLI`
muaftır. 503 yanıtlarında `X-QuakeMind-Internetsiz: 1` başlığı var.

**Özellik matrisi.** `GET /api/internetsiz` (giriş yapmış her kullanıcı). Elle yazılmış tablo
değil: her çağrıda hangi yerel dosyanın bu sunucuda olduğu ölçülür, yol dönmez. Bu makinede
(28 Kasım 2026) çıkan hal:

| Özellik | İnternetsiz | Dayanak |
|---|---|---|
| Giriş, hesaplar, roller; SOS, ihbar, görev, ekip, bildirim, canlı akış | evet | yerel SQLite, aynı sunucunun SSE akışı |
| Metin analizi (sınıflandırma + adres) | evet | model diskte, adres yerel dizinden (J-170) |
| Fotoğraf / kamera tespiti | evet | YOLO ağırlıkları diskte |
| Deprem riski; deprem, fay, toplanma katmanları | evet | model, katalog, AFAD listesi diskte |
| Deprem kataloğunu tazeleme | hayır | Kandilli/USGS |
| Harita altlığı | evet (81/81 bölge diskte) | eksik bölge internetsiz açılmaz |
| Yürüme ve araç rotası | kısmen | kendi yol ağımız yalnız 5 bölgede (J-197); diğer yerlerde yedek OSRM internet ister |
| Uydu hasar analizi | hayır | görüntü internetten; sonuç merkezden eşitlemeyle gelir |
| Görüntü karoları | kısmen | daha önce açılmış OAM ve Esri karoları önbellekten; Google saklanmaz |
| Yol maskesi (analiz içinde) | evet | yerel `roads.gpkg` |
| Tatbikat | hayır (kipte) | uydu işçisi internetsiz kipte bellek için açılmaz; `QUAKEMIND_UYDU_ISCISI=1` açar |

**Bellek** `[Ö]` (6,9 GB'lik dizüstü, arka uç cgroup'u): uydu işçisiyle 3 130 MB, internetsiz kipte
(uydu işçisi kapalı) 2 645 MB. Ayrıntı J-193.

**Karo önbelleği** (`backend/karo_onbellegi.py`). `veri/karo_onbellek/`, sınır
`QUAKEMIND_KARO_ONBELLEK_MB` (varsayılan 2048); 200 yazmada bir ölçülür, aşılınca en eski
erişilen silinir. Anahtar karonun tam adresi: aynı yerin farklı görüntüsü ayrı dosyadır.

**Telefonların bağlanması** (gösterim düzeni S1, `DEMO_CALISTIRMA.md` §8). `./start.sh --internetsiz`
kipi, yerel HTTPS'i ve konsol sunumunu birlikte açar:

- Yerel HTTPS (`yerel_tls.py`, `araclar_yerel_sertifika.py`): projeye özel CA ve onun imzaladığı
  sunucu sertifikası, `QUAKEMIND_TLS=1` ile 8443. Anahtarlar `veri/tls/`, depoya girmez. CA ad
  kısıtı taşır (yerel adlar ve özel IP aralıkları, kritik uzantı); kısıt dışı ad için sunucu
  sertifikası üretilmez, istemci de kısıtı zincir doğrulamasında uygular (testte gerçek TLS ile).
  9 Aralık'tan beri amaç kısıtı da var: EKU yalnız `serverAuth`, konu adı `O=QuakeMind yerel`,
  e-posta `quakemind.invalid` (kod imzalama ve e-posta sertifikası zincirde reddedilir, OpenSSL ile
  ölçüldü). Sertifika makinenin bütün yerel IP'lerini (`yerel_ag.py`, etkin nokta önce) ve kendi
  `.local` adını taşır.
- Konsol aynı kökenden (`konsol_sunucusu.py`, `QUAKEMIND_KONSOL=1`): `konsol/dist` API ile aynı
  adresten; ayrı web sunucusu ve CORS gerekmez.
- `GET /api/baglanti` (koordinasyon): laptopun yerel adresleri ve CA parmak izi; konsol bunu
  **Profil › Telefon bağlantısı**'nda QR olarak gösterir. QR parola ya da jeton taşımaz.
  Android tarafı (QR okuma, yalnız o adresler için CA'ya güven) J-196'da açık.
- Hazırlık: `GET /api/internetsiz/hazirlik` ve `araclar_internetsiz_hazirla.py` (`--indir`)
  eksik dosyaları ve kurulum komutunu yazar; özellik matrisi "ne çalışır", hazırlık "ne eksik".
- `POST /api/sos` `Idempotency-Key`: telefonun kuyruktan yeniden gönderdiği SOS yeni çağrı açmaz
  (`sos_istemci_anahtarlari` tablosu, yazma kilidinde denetlenir). İl paketi
  (`GET /api/il-paketi/...`) ilin toplanma alanlarını ve hizmet noktalarını tek yanıtta verir.

**Eşitleme** (`backend/esitleme.py`, `depo/esitleme_tablolari.py`, `uclar/esitleme.py`).

```
saha sunucusu (düğüm)                              merkez
  hasar, kapanma, SOS, ihbar ── POST /api/esitleme/al ──►  gelen_kayitlar (ham, son hali)
     (tetikleyici → degisim_gunlugu)                       hasar, kapanma → kendi tablosu
                                                            "<düğüm>~<kimlik>"
  hasar, kapanma ◄── GET /api/esitleme/ver?sonra=N ───────  degisim_gunlugu (sira > N)
     "merkez~<kimlik>", gunluge girmez
```

- İstek hep düğümden çıkar (düğüm hotspot/NAT arkasında). 30 sn'de bir dener, hata olursa
  aralık ikiye katlanır (en çok 10 dk); koordinatör `POST /api/esitleme/simdi` ile hemen
  yeniden deneyebilir. Bu sunucudan sunucuya bir döngüdür; arayüzün yoklama yasağı (kural 4) sürer.
- Değişim günlüğünü SQLite tetikleyicileri yazar; günlük her satırın yalnız son değişikliğini
  tutar (tablo + kimlik tekil), yani budanmadan satır sayısını geçmez. Aynı kayıt iki kez
  gelirse bir kez sayılır, eski sürüm yenisini ezmez.
- Gönderilmeyenler: tatbikat verisi (kural 1), ihbar fotoğrafları, ihbarın tekrar-istek anahtarı.
- Kimlik doğrulama: merkezde `QUAKEMIND_ESITLEME_DUGUMLERI="ad:anahtar,..."`, düğümde
  `QUAKEMIND_MERKEZ_URL`, `QUAKEMIND_DUGUM_ADI`, `QUAKEMIND_ESITLEME_ANAHTARI` (en az 24
  karakter, sabit zamanlı karşılaştırma). Kullanıcı jetonu eşitleme uçlarından geçmez.
- Ölçüm `[Ö]` (`benchmark/esitleme_yazma_olcumu.py`, i5-12450H, disk, 3×2000 yazma): SOS yazması
  ortanca 0,04–0,05 ms → düğüm rolünde 0,07–0,08 ms; %95 0,10–0,13 → 0,17–0,21 ms. J-158'in
  20 ms yazma bütçesinin çok altında.
- Merkezin reddettiği kayıt kaybolmaz: `degisim_gunlugu.reddedildi` + neden, durumda görünür,
  `POST /api/esitleme/reddedilenleri-yeniden-dene` ile yeniden sıraya girer. İnternetteki merkez
  için HTTPS zorunlu. İlk açılışta eski kayıtlar `QUAKEMIND_ESITLEME_ESKI_KAYITLAR=gonderme` ile
  gönderilmeyebilir (prova laptopu).
- Konsol: **Telefon bağlantısı › Merkez eşitlemesi** düğümde bekleyen/reddedileni, merkezde
  düğüm başına gelenleri ve sahadan gelen SOS'ları gösterir.
- Aynı P2P zarfı iki sahadan gelirse merkezde `gelen_kayitlar.p2p_mid` ile bağlanır.
- Yapılmadı: P2P dışı aynı olayın düğümler arası tekilleştirmesi, sahada değiştirilen merkez
  kapanmasının geri bildirimi (J-195).

**P2P (telefondan telefona), sunucu tarafı** (`uclar/p2p.py`, `p2p_zarf.py`, `p2p_anahtar.py`,
`depo/p2p_tablolari.py`; sözleşme `mobile/docs/P2P_SOZLESMESI.md`). Telefon SOS'u ya da ihbarı
imzalı (P-256 ECDSA) ve şifreli (ECIES: ECDH + HKDF + AES-256-GCM) bir zarfa koyar; aracı telefonlar
içeriği okuyamaz, değiştiremez. Laptopa ulaşan aracı `POST /api/p2p/aktar` ile teslim eder.
Sunucu: imzayı doğrular, zarf kimliğiyle (`mid` = cihaz anahtarı kimliği + sıra) araçlar arası
tekilleştirir, açar, olağan SOS/ihbar yolundan (`sozlesme.sos_kaydet`) kaydeder; atlama, gecikme ve
cihazın bir hesaba bağlı olup olmadığı `ek.p2p`'ye yazılır. Alıcı anahtarı yoksa zarf şifreli
saklanır. Aşağı yönde: konsol bildirimi imzalı duyuru olur (`GET /api/p2p/duyurular`). Ölçüm
`[Ö]` (bu laptop, TestClient): aktarım isteği (≤50 zarf) p50 30–47 ms; benzetimde 545 kopya 50
kayda indi. Telefon tarafı yapılmadı (Android).

**İşletim araçları.** `araclar_yedek.py` (çalışırken tutarlı SQLite yedeği, `quick_check`,
döndürme, geri yükleme); hazırlık denetimi saat (O-5) ve hesapları (S-13) da denetler.

