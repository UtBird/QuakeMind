# QuakeMind — Geliştirme Kuralları

Bu dosya proje genelinde uyulacak kuralları içerir. Claude Code ve insan geliştiriciler
bu kuralları **istisnasız** uygular. Ayrıntılar iki belgede:

| Belge | İçerik |
|---|---|
| `MIMARI.md` | Yazılım mimarisi: katmanlar, veri sözleşmesi, işin nerede yapıldığı, ölçek eşikleri, ölçüm bütçeleri |
| `ARAYUZ_KARARLARI.md` | Tasarım sistemi: renk ve tip token'ları, bileşenler, hareket, düzen, panel kuralı |
| `PROJE_DOSYASI.md` | Sistem ve veri mimarisinin akademik tanıtımı (kanıt etiketli) |
| `EKSIKLER_VE_SORUNLAR.md` | Açık sorunların kimlikli takibi |

Son güncelleme: 9 Aralık 2026 (internetsiz çalışma ve P2P sunucu tarafı, §10; veritabanı gerçeği: SQLite, §2–4 ve §10).

---

## 1. Veri dürüstlüğü — her sayının bir kaynağı vardır

Bu projenin çıktısı bir makale ve bir karar destek sistemi. İkisinde de uydurma veri
kabul edilmez.

- Gerçek bölge, gerçek görüntü, kendi modelimizin çıktısı ya da açık lisanslı veri kullanılır.
- Sentetik veri **yalnızca** etiketli ve gerçeğiyle eşleştirilmiş olarak kullanılır.
- **Arayüzde her katman kaynağını yazar.** Senaryo verisi "senaryo verisi" diye etiketlenir,
  gerçek ölçümle aynı görünmez. Prototipte SOS çağrılarının saatleri üretildiği için bu
  durum veri kaynakları panelinde açıkça yazılıdır — aynı disiplin üründe de sürer.
- Bir halka için gerçek veri yoksa uydurulmaz, eksik olduğu söylenir.
- Kanıt etiketleri `[Ö]` ölçülmüş · `[K]` kodda · `[A]` atıfla · `[T]` tasarım kararı ·
  `[Y]` yapılmadı (bkz. `PROJE_DOSYASI.md`). Makaleye yalnız `[Ö]` ve `[K]` taşınır.

## 2. Ortak çıktı sözleşmesi — bütün modeller aynı biçime iner

Uydu bölütlemesi, kamera tespiti, metin analizi ve acil çağrı; hepsi tek biçime indirgenir:

```
(konum, hasar/aciliyet skoru, güven, zaman damgası, kaynak tipi)
```

Bu kayıtlar tek tabloda toplanır: bugün SQLite `hasar_noktalari`
(`backend/depo/sqlite_surucu.py`), hedef PostGIS `damage_points` (bkz. §10). **Yeni bir model eklemek, bu
sözleşmeye uymak demektir.** Arayüz modellere değil bu sözleşmeye bağlanır; bu yüzden
arayüz, modeller bitmeden geliştirilebilir.

## 3. Pahalı iş kullanıcı isteğinin içinde çalışmaz

Model çıkarımı, model eğitimi, ızgara hesabı ve karo üretimi istek yolunda yapılmaz.

```
İstek  →  iş kuyruğu                                  →  işçi süreç
                                                        ↓
arayüz  ←  SSE "yeni veri var"  ←  sonuç tabloya yazılır
```

- Modeller API sürecinde değil, tek bir çıkarım işçisinde bellekte durur.
- Eğitim ayrı bir komuttur; model dosyaya yazılır, API yalnız yükler.
  (Risk modeli buna uyuyor: `araclar_risk_egit.py` eğitir, model yoksa API eğitmez, hata verir.)
- Uzun işler HTTP 202 + iş kimliği döner; istemci yoklamaz, SSE dinler.
- **Bugünkü kuyruk:** süreç içi `ProcessPoolExecutor` (`cekirdek.py`, `road_damage_pool`)
  ve bellekteki iş kaydı (`road_damage_jobs`). Sunucu yeniden başlarsa koşan işler kaybolur.
  Hedef: Postgres tablosu + `FOR UPDATE SKIP LOCKED` (PostGIS'e geçince, §10).

## 4. Canlı veri tek akıştan gelir — yoklama yasak

`setInterval` ile uç nokta yoklamak yasaktır. Tek bir SSE akışı vardır, sunucu yalnızca
değişiklik olduğunda mesaj gönderir. Bugün yayın süreç içidir (`canli_yayin.py`) ve tek
uvicorn worker'ı varsayar; birden çok worker'a geçilirse Postgres `LISTEN/NOTIFY`'a bağlanır.

Ölçüm: bugünkü `quakemind-web/src/app/command/map/page.tsx` sekme başına dakikada ~65
istek atıyor, hiçbir şey değişmese bile.

## 5. Kimlik ve yetki

- **Rol asla istemciden gelmez.** Kayıt ve giriş uçları istemcinin gönderdiği rolü kabul
  etmez. (Bugün ihlal ediliyor: `backend/fastapi_app.py:2333`.)
- Her uç noktada yetki kontrolü bir bağımlılıkla (`Depends`) yapılır. Bugün 43 uç noktanın
  yalnız 3'ünde var.
- Kısa ömürlü erişim token'ı + httpOnly çerezde yenileme token'ı. Token URL'de taşınmaz.
- Arayüzdeki yönlendirme koruması yalnız görünümdür, güvenlik değildir.

## 6. Arayüz kuralları (özet — ayrıntısı `ARAYUZ_KARARLARI.md`)

- Tasarım token'ları tek dosyada; **keyfi değer yasak** (`text-[13px]`, `bg-[#0b0f17]`).
  CI bunu kontrol eder. Bugünkü web'de 139 keyfi piksel yazı boyutu var.
- Cam efekti (backdrop-blur), neon parlama, gradyan zemin ve sürekli yanıp sönen öğe yok.
- **Her panel ne işe yaradığını kendi yazar:** tek cümlelik amaç, altında gerçek soruları
  temsil eden hazır seçenekler, ince ayar en altta.
- Kırmızı, turuncu ve sarı yalnız hasar ve aciliyet içindir; marka rengi olamaz.
- Harita tek örnektir, sayfa değişiminde yeniden kurulmaz.

## 7. Yeni konsol ayrı geliştirilir

Yeni arayüz `konsol/` altında sıfırdan yazılır (Vite + React). Mevcut `quakemind-web/`
(Next.js) **olduğu gibi kalır**; onay verilene kadar ikisi yan yana durur, onaydan sonra
yeni konsol devralır. Eski web'de yalnız kritik düzeltme yapılır.

## 8. Ölçmeden iddia yok

- Performans, doğruluk ve "hızlandı" iddiaları ölçümle kanıtlanır.
- Ölçümden önce **sayma birimi ve hedef** yazılır (ne ölçüyoruz, hangi cihazda, kaç kayıtla).
- Taban çizgi (baseline) alınmadan iyileştirmeye başlanmaz.
- Modelde nicemleme veya mimari değişikliği yapılırsa doğruluk (IoU / F1) yeniden ölçülür;
  makaledeki model ile üründe koşan model farklıysa bu makalede belirtilir.

## 9. Dal, commit ve dağıtım

- Bu çalışma kopyasında `origin` `geniusprr/QuakeMind`, `upstream` `UtBird/QuakeMind`; aktif geliştirme dalı `deha/backend-gelistirme`.
- İş, konusuna göre ayrı bir dalda yapılır; `main` doğrudan değiştirilmez.
- **Commit, push ve dağıtım kullanıcı o an açıkça söylemeden yapılmaz.**
- Ağır model dosyaları depoya girmez, Hugging Face'ten indirilir (bkz. `backend/README.md`).

## 10. Kapsam notları (20 Eylül 2026)

- **İnternetsiz çalışma kapsamda (J-193, J-194).** Gösterim laptopla yapılır: laptop
  sunucudur, telefonlar ve konsol onun erişim noktasına bağlanır (S1). Telefonun hiç
  bağlantısı olmadığı durum (S2) Android tarafında ayrı iş. Ayrıntı ve test protokolü
  `DEMO_CALISTIRMA.md` §8, mimari `MIMARI.md` §14.
  - `./start.sh --internetsiz`: `QUAKEMIND_INTERNETSIZ=1` (`internetsiz.py`: dış servis uçları
    beklemeden 503, ağ koruması dış adres çözümlemesini reddeder), HTTPS 8443 (`yerel_tls.py`),
    konsol aynı kökenden (`konsol_sunucusu.py`). Uydu işçisi bu kipte açılmaz
    (`QUAKEMIND_UYDU_ISCISI=1` açar).
  - Hangi özellik çalışır: `GET /api/internetsiz` (özellik matrisi). Ne eksik, hangi komutla
    kurulur: `python backend/araclar_internetsiz_hazirla.py` (internet varken `--indir`).
  - Merkez–saha eşitlemesi (`esitleme.py`) kipten bağımsızdır; merkez adresi ağ korumasından
    muaftır.
  - Dış servise giden yeni kod ya `internetsiz.dis_servis_gerekli(...)` ile 503 döner ya da
    önbellekten çalışır.
  - **P2P (telefondan telefona):** sunucu tarafı var (`uclar/p2p.py`, sözleşme
    `mobile/docs/P2P_SOZLESMESI.md`), Android tarafı kodda (10 Aralık; `mobile/.../p2p/`), iki gerçek telefonla denenmedi. Zarf biçimi ve imza metni
    sözleşmedir: değişirse `tests/veri/p2p_vektor.json` ve sözleşme birlikte güncellenir.
    Benzetim (`araclar_p2p_simulasyon.py`) sunucuyu sınar, saha teslim oranı ölçmez.
  - Açık işlerin listesi: `INTERNETSIZ_VE_P2P_EKSIKLER.md` §1.1.
- **Raspberry Pi kapsam dışı** (donanım ve bütçe yok). Pi'ye bağlı ölçüm ve ağ işleri
  (OPTIMIZASYON madde 34–36, 38–39) J-198'de bekler; `backend/OPTIMIZASYON_ANALIZI.md`'nin
  Pi bölümleri geçerli değil.
- 7 Kasım 2026 itibarıyla eski Flutter klasörü yerini `mobile/` altındaki Kotlin/Compose Android uygulamasına bıraktı; Android-backend entegrasyonu geliştirme kapsamındadır.
- `OPTIMIZASYON_ANALIZI.md` içindeki durum alanları bayat (hepsi "Bekliyor" görünüyor ama
  bazıları yapılmış). Oradan madde kullanmadan önce koda bak.
- **Veritabanı (13 Kasım 2026): çalışan sistem SQLite kullanır**, PostgreSQL/PostGIS değil.
  - Dosya `backend/veri/quakemind.sqlite3`; WAL kipinde. Tek yazma bağlantısı +
    iş parçacığı başına okuma bağlantısı, kapsayıcı zaman indeksleri (`depo/sqlite_surucu.py`). Uçlar SQL görmez, yalnız depo yöntemlerini çağırır. ORM yok;
    parametreli SQL kullanılır.
  - PostGIS sürücüsü (`depo/postgis_surucu.py`) yazılmadı. Eski `utils/postgis_manager.py`
    yalnız eski yol hasarı uçlarında kullanılır; makinede PostgreSQL olmadığı için yedek kipte
    çalışır.
  - Belgede, sunumda ve makalede "sistem PostGIS kullanıyor" denmez; PostGIS **hedef**
    mimaridir.
  - Performans (J-158): 50 SOS/sn ve 5 konsolda 1 milyon satıra kadar hedef yazma süresi
    tutuyor. Sayım ve özet SQL'de yapılır, satırları Python'a çekip saymak yasak. Yeni zaman
    pencereli sorgu eklenince `EXPLAIN QUERY PLAN` ile tablo taranmadığına bak.
