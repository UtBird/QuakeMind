import { useSyncExternalStore } from 'react'
import { ApiHatasi, apiPost, sorguIstemcisi } from '@/veri/istemci'
import type { SosCagrisi } from '@/veri/sorgular'
import type { CagriIstegi } from './veri'

/* ---------------------------------------------------------------------------
   SOS kuyruğu (W-8, W-9). İnternetsiz sahada telefon laptopun Wi-Fi'ından
   çıkıp girebilir. Eskiden SOS gidemezse yalnız "gönderilemedi" deniyordu ve
   bilgi kayboluyordu; yanıt yolda kaybolursa ikinci basış çift kayıt riski
   taşıyordu.

   · Her SOS basışı bir kez `Idempotency-Key` üretir; bütün yeniden denemeler
     aynı anahtarla gider. Sunucu aynı anahtarla ikinci çağrı açmaz (G-23).
   · Gidemeyen SOS bu tarayıcıda (localStorage) saklanır; sayfa kapanıp
     açılsa da durur. Hesaba bağlıdır: başka hesap bu kuyruğu göndermez.
     Çıkışta silinmez (gönderilmemiş SOS kaybolmasın); ortak cihazda konum ve
     not 72 saate kadar bu tarayıcıda kalır, gidince silinir.
   · Yeniden deneme: bağlantı geri gelince (`online`), sayfa öne gelince ve
     artan aralıkla (5 sn → 1 dk). Bu VERİ YOKLAMASI değildir (kural 4):
     sunucudan bir şey okunmaz, gönderilmemiş kendi kaydımız gönderilir; kuyruk
     boşken hiçbir istek atılmaz.
   · Kalıcı hata (422, 409, 403): kayıt kuyruktan çıkar, kullanıcıya söylenir.
     Geçici (ağ yok, 5xx, 429, 401): kalır.
--------------------------------------------------------------------------- */

const DEPO = 'qm-sos-kuyrugu-v1'
const ARALIKLAR_MS = [5_000, 15_000, 30_000, 60_000]
/** Telefon kuyruğu en çok 72 saat tutar (sunucu sözleşmesiyle aynı). */
const EN_UZUN_MS = 72 * 3600_000

export type BekleyenSos = {
  anahtar: string
  kullaniciId: string
  govde: CagriIstegi
  olusma: number
  deneme: number
  sonHata?: string
  /** Sunucu kalıcı olarak reddetti (422 gibi): yeniden denenmez, kullanıcıya gösterilir. */
  kalici?: boolean
}

export type GonderimSonucu = { durum: 'gonderildi'; cagri: SosCagrisi } | { durum: 'kuyrukta' }

function oku(): BekleyenSos[] {
  try {
    const l = JSON.parse(localStorage.getItem(DEPO) ?? '[]') as BekleyenSos[]
    const simdi = Date.now()
    return Array.isArray(l) ? l.filter((b) => simdi - b.olusma < EN_UZUN_MS) : []
  } catch {
    return []
  }
}

let onbellek: BekleyenSos[] = oku()
const dinleyiciler = new Set<() => void>()

function yaz(l: BekleyenSos[]) {
  onbellek = l
  try {
    localStorage.setItem(DEPO, JSON.stringify(l))
  } catch {
    /* depolama dolu ya da kapalı: kuyruk bellekte sürer */
  }
  for (const d of dinleyiciler) d()
}

function yeniAnahtar(): string {
  if (typeof crypto !== 'undefined' && 'randomUUID' in crypto) return `sos-${crypto.randomUUID()}`
  return `sos-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 12)}`
}

function gecici(e: unknown): boolean {
  if (e instanceof ApiHatasi) return e.durum >= 500 || e.durum === 429 || e.durum === 401 || e.durum === 408
  return true // fetch TypeError: ağ yok, sunucuya ulaşılamadı
}

let calisiyor: Promise<void> | null = null
let zamanlayici: ReturnType<typeof setTimeout> | null = null
let etkinKullanici: string | null = null

/** Bu hesabın bekleyen SOS'larını sırayla gönderir. Aynı anda tek boşaltma. */
export function bosalt(kullaniciId: string): Promise<void> {
  etkinKullanici = kullaniciId
  if (calisiyor) return calisiyor
  calisiyor = (async () => {
    try {
      for (const b of onbellek.filter((x) => x.kullaniciId === kullaniciId && !x.kalici)) {
        try {
          await apiPost<SosCagrisi>('/api/sos', b.govde, { 'idempotency-key': b.anahtar })
          yaz(onbellek.filter((x) => x.anahtar !== b.anahtar))
          void sorguIstemcisi.invalidateQueries({ queryKey: ['sos'] })
        } catch (e) {
          if (!gecici(e)) {
            // Kalıcı: sunucu bu çağrıyı hiçbir zaman kabul etmeyecek.
            yaz(onbellek.map((x) => (x.anahtar === b.anahtar ? { ...x, kalici: true, sonHata: hataOzeti(e) } : x)))
            continue
          }
          yaz(onbellek.map((x) => (x.anahtar === b.anahtar ? { ...x, deneme: x.deneme + 1, sonHata: hataOzeti(e) } : x)))
          zamanla(b.deneme)
          return // sıra korunur: ilk gidemeyen gitmeden sonrakiler denenmez
        }
      }
    } finally {
      calisiyor = null
    }
  })()
  return calisiyor
}

function hataOzeti(e: unknown): string {
  // 502/503/504: araya giren vekil sunucuya ulaşamadı (laptop kapalı, ağ yok).
  if (e instanceof ApiHatasi && [502, 503, 504].includes(e.durum)) return 'Sunucuya ulaşılamadı'
  if (e instanceof ApiHatasi) return e.durum >= 500 ? 'Sunucu kaydedemedi' : e.message
  return 'Sunucuya ulaşılamadı'
}

function zamanla(deneme: number) {
  if (zamanlayici) clearTimeout(zamanlayici)
  const ms = ARALIKLAR_MS[Math.min(deneme, ARALIKLAR_MS.length - 1)]
  zamanlayici = setTimeout(() => {
    zamanlayici = null
    if (etkinKullanici) void bosalt(etkinKullanici)
  }, ms)
}

/** Kalıcı reddedilen kaydı kullanıcı siler. */
export function bekleyeniSil(anahtar: string) {
  yaz(onbellek.filter((x) => x.anahtar !== anahtar))
}

/**
 * SOS gönderir. Gidemezse kuyruğa alır ve `kuyrukta` döner (hata FIRLATMAZ);
 * kalıcı hata (422 gibi) fırlatır. Yanıt gelmeden bağlantı koparsa da kuyrukta
 * kalır: yeniden gönderimde aynı anahtar çift kayıt açmaz.
 */
export async function sosGonder(govde: CagriIstegi, kullaniciId: string): Promise<GonderimSonucu> {
  const b: BekleyenSos = { anahtar: yeniAnahtar(), kullaniciId, govde, olusma: Date.now(), deneme: 0 }
  yaz([...onbellek, b])
  // Önce bekleyenler (sıra korunur); bu kayıt da onların arasında.
  const oncekiler = onbellek.filter((x) => x.kullaniciId === kullaniciId && !x.kalici && x.anahtar !== b.anahtar)
  if (oncekiler.length === 0) {
    try {
      const cagri = await apiPost<SosCagrisi>('/api/sos', govde, { 'idempotency-key': b.anahtar })
      yaz(onbellek.filter((x) => x.anahtar !== b.anahtar))
      return { durum: 'gonderildi', cagri }
    } catch (e) {
      if (!gecici(e)) {
        yaz(onbellek.filter((x) => x.anahtar !== b.anahtar))
        throw e
      }
      yaz(onbellek.map((x) => (x.anahtar === b.anahtar ? { ...x, deneme: 1, sonHata: hataOzeti(e) } : x)))
      etkinKullanici = kullaniciId
      zamanla(0)
      return { durum: 'kuyrukta' }
    }
  }
  void bosalt(kullaniciId)
  return { durum: 'kuyrukta' }
}

/** Bu hesabın bekleyen SOS'ları; değişince yeniden çizer. */
export function useBekleyenSoslar(kullaniciId: string | null | undefined): BekleyenSos[] {
  const l = useSyncExternalStore(
    (d) => {
      dinleyiciler.add(d)
      return () => dinleyiciler.delete(d)
    },
    () => onbellek,
  )
  return kullaniciId ? l.filter((b) => b.kullaniciId === kullaniciId) : []
}

/** Uygulama açılınca bir kez: bağlantı gelince ve sayfa öne gelince kuyruğu boşaltır. */
export function kuyrukDinleyicisiKur(kullaniciId: string): () => void {
  etkinKullanici = kullaniciId
  const dene = () => {
    if (onbellek.some((b) => b.kullaniciId === kullaniciId && !b.kalici)) void bosalt(kullaniciId)
  }
  const gorunurluk = () => {
    if (document.visibilityState === 'visible') dene()
  }
  window.addEventListener('online', dene)
  document.addEventListener('visibilitychange', gorunurluk)
  dene()
  return () => {
    window.removeEventListener('online', dene)
    document.removeEventListener('visibilitychange', gorunurluk)
  }
}
