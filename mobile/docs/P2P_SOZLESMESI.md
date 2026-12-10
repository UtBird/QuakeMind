# P2P sözleşmesi: telefondan telefona SOS, ihbar ve duyuru

**Sürüm:** 1 · **Tarih:** 9 Aralık 2026 · **Sunucu tarafı:** `backend/p2p_zarf.py`, `backend/uclar/p2p.py`
**Android tarafı:** 10 Aralık 2026'da kodlandı `[K]` (`core/network/.../p2p/`, `core/data/.../p2p/`, `feature/p2p/`); sabit vektör Kotlin birim testinde geçiyor, emülatörde sunucuya karşı teslim, cihaz kaydı ve duyuru denendi. İki gerçek telefon arası taşıma denenmedi `[Y]`. Bu belge iki tarafın ortak kuralıdır; bir taraf değişirse belge de değişir.

---

## 1. Ne yapıyor

Laptop sunucunun Wi-Fi menzili dışındaki telefon, SOS'unu ya da ihbarını yakındaki telefonlara verir; onlar da başkalarına verir. Zarfı taşıyan telefonlardan biri laptopun Wi-Fi'ına (ya da internete) girince zarfı sunucuya teslim eder. Ters yönde, sunucunun imzaladığı **duyurular** (toplanma alanı değişti, su dağıtımı burada) telefondan telefona yayılır.

```
Tel-C (menzil dışı) ──P2P──▶ Tel-B ──P2P──▶ Tel-A ──HTTPS──▶ LAPTOP
   zarfı üretir          taşır, ttl-1     taşır, teslim eder   açar, kaydeder
```

**Taşıma** (Bluetooth/BLE, Wi-Fi Direct; önerilen Google Nearby Connections, `P2P_CLUSTER`) bu belgenin konusu **değildir**. Belge, telefonlar arasında ve sunucuya giden **zarfı** tanımlar. Taşıma değişse de zarf aynı kalır.

## 2. Anahtarlar

| Anahtar | Kimde | Ne için |
|---|---|---|
| **Cihaz anahtarı** (P-256) | Her telefonda, Android Keystore'da üretilir, cihazdan çıkmaz | Zarfı imzalar. Kimlik: `kid` |
| **Alıcı anahtarı** (P-256, proje çapında) | Özel: bütün güvenilir sunucularda. Açık: **uygulamaya gömülü** | Zarfın içeriği buna şifrelenir. Aracı telefon içeriği okuyamaz |
| **Duyuru anahtarı** (P-256, proje çapında) | Özel: sunucularda. Açık: **uygulamaya gömülü** | Duyuruyu imzalar; telefon doğrular |

- Açık anahtarlar: `python backend/araclar_p2p_anahtar.py acik --json` ya da `GET /api/p2p/anahtarlar`:
  `{"alici":[{"id":"20261209-a1b2","acik":"<b64url>"}], "duyuru":[...]}`.
  `acik` = sıkıştırılmamış X9.62 nokta (65 bayt, `0x04‖X‖Y`), base64url.
- Birden çok sürüm aynı anda durabilir (anahtar değişimi). Telefon şifrelerken **en yeni** alıcı anahtarını kullanır; duyuruyu `anahtar` alanındaki kimliğe göre doğrular.
- Uygulama listeyi gömülü taşır; internet varken `GET /api/p2p/anahtarlar` ile yenisini ekleyebilir (yalnız HTTPS ve canlı sunucu ya da QR ile güvenilen yerel sunucudan).

**`kid`** = SHA-256(cihazın açık noktası, 65 bayt) ilk 16 bayt, base64url → 22 karakter.

**Base64url:** `A-Z a-z 0-9 - _`, **dolgu (`=`) yok**. Bütün ikili alanlar böyle.

## 3. Zarf

```json
{
  "v": 1,
  "mid": "Qx3k…22karakter.17",
  "tur": "sos",
  "olusma": 1765280000000,
  "ilkTtl": 8,
  "ttl": 6,
  "pk": "<cihaz açık noktası, b64url>",
  "anahtar": "20261209-a1b2",
  "epk": "<geçici açık nokta, b64url>",
  "nonce": "<12 bayt, b64url>",
  "sifreli": "<AES-GCM şifreli metin + 16 bayt etiket, b64url>",
  "imza": "<ECDSA DER, b64url>"
}
```

| Alan | Kural |
|---|---|
| `v` | `1` |
| `mid` | `<kid>.<sıra>`. Sıra: cihazda kalıcı, her yeni zarfta +1 (yeniden göndermede **aynı** kalır). Sunucu ve telefonlar tekrarı bununla ayırır |
| `tur` | `sos` \| `ihbar` |
| `olusma` | Zarfın oluştuğu an, ms (telefon saati) |
| `ilkTtl` | 1–16; önerilen 8 |
| `ttl` | Kalan atlama. Aracı başka telefona verirken 1 azaltır; `0` olan zarf başka telefona verilmez ama sunucuya teslim edilir. **İmzaya girmez** |
| `pk` | Cihaz açık noktası; `mid`'in `kid` kısmı bundan türemeli |
| `anahtar` | Şifrelemede kullanılan alıcı anahtarının `id`'si |
| `imza` | Aşağıdaki imza metninin ECDSA-P256-SHA256 imzası, DER |

Zarfın JSON hâli en çok **4096 bayt**, `sifreli` en çok 3000 karakter. Fotoğraf P2P ile **taşınmaz**.

### 3.1 İmza metni

Alanlar bu sırayla, aralarında `\n` (LF), sonda satır sonu yok, UTF-8:

```
QM-P2P-1
<v>
<mid>
<tur>
<olusma>
<ilkTtl>
<pk>
<anahtar>
<epk>
<nonce>
<sifreli>
```

Sayılar ondalık, baştaki sıfır yok. `ttl` ve `imza` girmez.

### 3.2 Şifreleme

1. Geçici P-256 anahtar çifti üret → `epk` = geçici açık nokta (65 bayt).
2. `paylasilan` = ECDH(geçici özel, alıcı açık) → 32 bayt (X koordinatı).
3. `anahtar` = HKDF-SHA256(ikm=`paylasilan`, salt=`epk` (65 bayt), info=`"quakemind-p2p-v1|" + anahtar_id` (ASCII), uzunluk=32).
4. `nonce` = 12 rastgele bayt.
5. `sifreli` = AES-256-GCM(anahtar, nonce, düz=yük JSON (UTF-8), **AAD = `mid` (ASCII)**). Çıktı = şifreli metin ‖ 16 bayt etiket.

AAD `mid` olduğu için şifreli gövde başka bir zarfa taşınamaz.

### 3.3 Yük (şifreli içerik)

**SOS:**
```json
{"lat": 36.2021, "lon": 36.1612, "konumZamani": 1765279990000, "konumDogrulukM": 12,
 "oncelik": "kritik", "metin": "Enkaz altındayız", "kisiSayisi": 3,
 "ihtiyaclar": ["su"], "durumSecildi": true}
```
`lat`, `lon` zorunlu. `oncelik`: `kritik` (varsayılan) \| `yuksek` \| `orta`. `metin` ≤ 500. `kisiSayisi` 1–500. `ihtiyaclar`: `su`, `gida`, `barinma`, `isinma`, `ilac`, `tuvalet`.

**İhbar:**
```json
{"tur": "ihtiyac", "lat": 36.2, "lon": 36.16, "konumZamani": 1765279990000,
 "ihtiyaclar": ["su", "gida"], "kisiSayisi": 4}
```
```json
{"tur": "metin", "lat": 36.2, "lon": 36.16, "metin": "Okulun arkasında bina çöktü",
 "bildirilenKategori": "enkaz"}
```
`tur`: `metin` \| `ihtiyac`. `metin` ≤ 1000. Yazılı ihbar P2P'de **model incelemesinden geçmez**; konsolda "Model incelemedi (P2P)" görünür.

## 4. Aracı telefonun kuralları

1. **Doğrula, sonra taşı.** Zarfın imzasını ve `mid`↔`pk` uyumunu kontrol et; tutmayanı taşıma.
2. **Tekrarı ayır.** Görülen `mid`'leri sakla (en az 72 saat); aynı zarfı ikinci kez yayma, `ttl`'i daha büyük olanı sakla.
3. **`ttl`'i azalt.** Başka telefona verirken `ttl - 1`. `ttl == 0` → yalnız sunucuya teslim.
4. **Yaş sınırı.** İlk gördüğün andan 24 saat sonra zarfı yayma (sunucuya teslim etmeye devam et).
5. **Sınır.** Cihaz başına (`kid`) saatte en çok 20 zarf taşı; fazlasını at (sel koruması).
6. **İçeriğe dokunma.** Şifreli gövdeyi açamazsın ve değiştirmemelisin; değişen zarf sunucuda reddedilir.
7. **Teslim.** Sunucuya ulaşınca `POST /api/p2p/aktar` ile en çok 50'şer gönder; sonuca göre davran (§5).
8. **Pil.** Pil %20'nin altındaysa yalnız kendi zarflarını taşı, taramayı seyrelt.

## 5. Sunucu uçları

### `POST /api/p2p/aktar` (oturum: aracının kendi oturumu, misafir olabilir)
```json
{"zarflar": [ {zarf}, {zarf} ]}
```
Yanıt (her zarf için, aynı sırada):
```json
{"sonuclar": [
  {"mid": "…", "sonuc": "kabul", "kayit": "sos-…"},
  {"mid": "…", "sonuc": "kabul", "tekrar": true},
  {"mid": "…", "sonuc": "tekrar-dene", "neden": "hiz siniri"},
  {"mid": "…", "sonuc": "red", "neden": "imza"}
]}
```

| `sonuc` | Aracı ne yapar |
|---|---|
| `kabul` | Zarfı teslim edilmiş say. Başka telefonlara yaymaya devam edebilir (ttl varsa) ama sunucuya bir daha gönderme |
| `tekrar-dene` | Sakla, sonra tekrar gönder (geçici engel) |
| `red` | Sil, yayma (`neden`: `bicim`, `imza`, `surum`, `icerik`, `sifre`) |

Aracı başına 10 dakikada en çok 120 istek (429 dönerse bekle).

**Sahiplik:** Zarf, aracının değil **çıkış cihazının** kaydı olur. Cihaz bir hesaba bağlıysa (§`/cihaz`) o hesabın SOS'u sayılır ("doğrulanmış"); değilse `p2p:<kid>` adına kaydedilir ve konsolda **doğrulanmamış cihaz** diye görünür. Gerçek bir SOS'u reddetmek, sahtesini kabul etmekten daha kötü olduğu için doğrulanmamış SOS da kabul edilir. Cihaz başına bir açık SOS kuralı ve dakikada 6 SOS sınırı geçerlidir.

### `POST /api/p2p/cihaz` (oturum)
Telefon, internet ya da laptop varken cihaz anahtarını hesabına bağlar:
```json
{"pk": "<cihaz açık noktası>", "imza": "<'QM-P2P-CIHAZ-1\n<kullanıcı id>\n<pk>' metninin imzası>"}
```
Kullanıcı id `GET /api/oturum/ben` yanıtındaki `id` alanıdır. Yanıt: `{"kid", "kullaniciId"}`.
Not: Kayıt o sunucuda tutulur. Telefon bağlandığı her sunucuda (canlı, laptop) bir kez yapmalı.

### `GET /api/p2p/anahtarlar` (açık)
§2'deki liste.

### `GET /api/p2p/duyurular?sonra=<ms>` (oturum)
Süresi dolmamış duyurular, eskiden yeniye: `{"duyurular": [ {duyuru}, … ]}`.

### `POST /api/p2p/duyuru` (koordinatör, yönetici)
Konsoldan duyuru: `{"baslik": "≤80", "metin": "≤500", "sureSaat": 24, "kutu": [bati, guney, dogu, kuzey] | null}`. Sunucu imzalar, saklar ve canlı akışa `duyuru` olayı yayar.

Konsolun **acil bildirimi** (`POST /api/bildirimler`) de, sunucuda duyuru anahtarı varsa, kendiliğinden imzalı duyuru olur: başlık önemine göre `ACİL: ` / `Uyarı: ` önekiyle, metin 500 karakterde kısaltılmış (`…`), `kutu: null`, süre 24 saat. Konsolda bildirim geri çekilse de imzalı duyuru telefonlarda `son`'a kadar kalır (sürüm 1'de geri çekme yok).

### `GET /api/p2p/olcum?baslangic=<ms>` (koordinatör, yönetici)
Teslim ölçümü: zarf, cihaz, kopya sayısı, atlama dağılımı (kaydı açan ilk teslimin atlaması), gecikme p50/p90.

## 6. Duyuru

```json
{"v": 1, "did": "uuid", "tur": "duyuru", "olusma": 1765280000000, "son": 1765366400000,
 "anahtar": "20261209-c3d4", "kutu": [36000000, 36100000, 36300000, 36300000],
 "baslik": "Su dağıtımı", "metin": "Atatürk Parkı'nda 14:00'te", "imza": "<b64url>"}
```
`kutu`: `[batı, güney, doğu, kuzey]`, **tamsayı mikroderece** (derece × 1 000 000) ya da `null`. Tamsayı seçildi çünkü ondalık sayının metin yazımı diller arasında farklı olabilir (`36.0` / `36`), tamsayınınki değil.

İmza metni (`\n` ile, UTF-8):
```
QM-P2P-DUYURU-1
<v>
<did>
<olusma>
<son>
<anahtar>
<kutu: dört tamsayı virgülle, boşluksuz; yoksa "-">
<baslik>
<metin>
```

Telefon duyuruyu yalnız gömülü duyuru anahtarıyla doğrulanırsa gösterir ve yayar; `son` geçince siler. `kutu` varsa yalnız o kutudaki (ya da yakınındaki) kullanıcıya bildirim gösterir, yaymaya yine devam eder.

## 7. Güvenlik özeti

| Tehdit | Önlem |
|---|---|
| Aracı içeriği okur | İçerik alıcı anahtarına şifreli (§3.2) |
| Aracı içeriği değiştirir | İmza + AAD |
| Sahte SOS seli | Cihaz başına sınır (telefonda ve sunucuda), aracı başına sınır, doğrulanmamış cihaz ayrı gösterilir |
| Sahte duyuru | Yalnız proje duyuru anahtarıyla imzalı olan gösterilir |
| Takip | Taşımada kalıcı kimlik yayınlanmaz; Nearby'nin uç adı rastgele ve periyodik değişir |
| Laptop çalınır | Alıcı/duyuru anahtarı da gider: yeni anahtar üretilir, uygulama güncellenir, eski anahtar kaldırılır |

## 8. Test vektörü ve uyum

`backend/tests/test_p2p.py::test_sabit_vektor` sabit anahtarlarla bir zarfı doğrular ve açar. Android tarafı aynı vektörü kendi birim testinde doğrular (imza metni, kid, HKDF, AES-GCM): `mobile/core/network/src/test/kotlin/com/quakemind/core/network/p2p/P2pKriptoTest.kt` vektörü kopyalamadan buradan okur. Python referansı: `backend/p2p_zarf.py`; telefon benzetimi: `backend/araclar_p2p_simulasyon.py`.

## 9. Yapılmayanlar (sürüm 1)

- Fotoğraf P2P ile taşınmaz.
- "Güvendeyim" durumu P2P'de yok.
- Yazılı ihbar P2P'de model incelemesinden geçmez.
- Cihaz kaydı sunucular arasında eşitlenmez (her sunucuda ayrı kayıt).
- İmzalı duyuru geri çekilemez; süresi dolana kadar telefonlarda kalır.
- Merkez, laptopların açamadığı (`sifreli` durumda kalan) zarfları henüz otomatik almıyor; bütün laptoplara alıcı anahtarı kurulmalı (hazırlık denetimi uyarır).
