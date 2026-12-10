# G-04 — Canlı kamerada cihaz üstü tespit: bekleyen kararlar

Son güncelleme: 10 Aralık 2026. Durum: **ertelendi, teslimden sonra `[Y]`** (Furkan'ın kararı,
10 Aralık). Kod yazılmadı.

**Neden ertelendi:** afet anında hayati değil. Fotoğraf ön incelemesi bugün sunucuda çalışıyor
(G-01), internetsiz kipte de laptop sunucusunda çalışıyor. Cihaz üstü çıkarım yalnız sunucuya hiç
ulaşılamayan durumu ve canlı önizlemeyi ekler. Aşağıdaki üç karar verilmeden yazılan kod ya yanlış
modeli taşır ya da ölçülemez (CLAUDE.md §8).

**Makalede ve sunumda:** "telefonda cihaz üstü hasar tespiti" denmez; fotoğraf incelemesi sunucuda
yapılır `[K]`, cihaz üstü çıkarım yapılmadı `[Y]`.

## 1. Bugün ne var

| Konu | Durum | Kanıt |
|---|---|---|
| Fotoğraf ön incelemesi | Sunucuda: telefon fotoğrafı yollar, `catlak`/`bina`/`ikisi` seçilir (G-01) | `[K]` `feature/damage/DamageLiveViewModel.kt` |
| Kamera modelleri | `backend/apps/camera_detection/models/catlak.pt` ve `bina.pt`, her biri 22,5 MB | `[Ö]` 10 Aralık, `ls` |
| `catlak.pt` | YOLO tespit, 1 sınıf (`crack`), giriş 640 px | `[Ö]` ultralytics 8.4.41 ile yüklendi |
| `bina.pt` | YOLO tespit, 3 sınıf (`0_NoDamage`, `1_ModerateDamage`, `2_VeryHeavyDamage`), giriş 640 px | `[Ö]` aynı |
| Android'de çıkarım | Yok. LiteRT/TFLite bağımlılığı yok | `[K]` `gradle/libs.versions.toml` |
| TFLite dışa aktarma | Yapılamaz durumda: venv'de `tensorflow` yok (ultralytics `format="tflite"` onu ister) | `[Ö]` |

## 2. Verilmesi gereken kararlar

### K1. Model dağıtımı
| Seçenek | Artı | Eksi |
|---|---|---|
| a) APK içinde (fp16 ~22 MB ×2, int8 ~11 MB ×2, tahmin `[T]`) | İnternetsiz ilk açılışta çalışır | APK büyür; model değişince yeni sürüm |
| b) Laptop sunucusundan indirme (`/api/...` yeni uç, altlık gibi) | APK küçük; internetsiz kipte de laptoptan iner | Sunucuya bir kez bağlanmadan çalışmaz |
| c) Hugging Face'ten indirme (CLAUDE.md §9 düzeni) | Depoya model girmez | İnternet ister; afet anında yok |

Öneri `[T]`: **b**, altlıkla aynı düzen (`AltlikDeposu`: `.part` dosyasına indir, adını değiştir, diskte tut).

### K2. Hedef cihaz ve hedef hız
Ölçmeden önce yazılır (CLAUDE.md §8): hangi telefon (model, SoC, RAM), hangi Android sürümü,
CPU mu GPU delegesi mi, hedef kare hızı (ör. ≥ 5 kare/sn, 640 px) ve en çok gecikme.
Emülatörde ölçülen hız geçerli değildir.

### K3. Nicemleme ve doğruluk ölçümü
- fp32 → fp16 dönüşüm doğruluğu az değiştirir; int8 daha çok değiştirir. Hangisi?
- Dönüşümden **önce ve sonra** aynı doğrulama kümesinde mAP50 / F1 ölçülür (CLAUDE.md §8).
  Doğrulama kümesi: modellerin eğitimde ayrılan bölmesi (hangisi olduğu `backend/apps/camera_detection`
  eğitim kayıtlarından alınmalı; bulunamazsa bu da karar).
- Makaledeki model ile telefonda koşan model farklı olur; makalede belirtilir.

## 3. Kararlardan sonra iş sırası

1. Laptopta (GPU gerekmez): `pip install tensorflow` ayrı venv'de; `YOLO(...).export(format="tflite", half=True)`
   ya da `int8=True, data=<doğrulama yaml>`. Süre CPU'da modele göre dakikalar.
2. Dışa aktarılan modelle aynı kümede mAP50 ölç (`yolo val model=...tflite`), `.pt` ile karşılaştır, tabloya yaz.
3. Android: `com.google.ai.edge.litert` bağımlılığı; CameraX `ImageAnalysis` (son kare, `STRATEGY_KEEP_ONLY_LATEST`)
   → 640 px'e ölçekle → çıkarım → NMS → kutuları önizlemenin üstüne çiz. Çıkarım ana iş parçacığında değil.
4. Sonuç ortak sözleşmeye iner (CLAUDE.md §2): `(konum, skor, güven, zaman, kaynak="kamera-cihaz")`;
   ihbara eklenirken sunucu yine kendi incelemesini yapar (cihaz sonucu "ön inceleme" etiketli).
5. Hedef cihazda ölç: kare hızı, gecikme (p50/p95), pil (10 dk sürekli kullanım). Taban çizgi: bugünkü sunucu
   incelemesinin uçtan uca süresi.

## 4. Yapılmayacak olan
- Sahte ya da rastgele ağırlıklı modelle "çalışıyor" gösterimi.
- Ölçülmeden "cihazda gerçek zamanlı" ifadesi (belgede, sunumda, makalede).
