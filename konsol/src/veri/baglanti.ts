import { useQuery } from '@tanstack/react-query'
import { apiGet } from '@/veri/istemci'

/* ---------------------------------------------------------------------------
   İnternetsiz çalışma (J-193; G-15…G-20). Laptop sunucudur; telefonlar ve
   konsol onun erişim noktasına bağlanır.

   Tazeleme yalnız kullanıcı isteyince olur (kural 4: yoklama yok). Hazırlık
   durumu dosya denetimidir, canlı akışta mesajı yoktur.
--------------------------------------------------------------------------- */

export type HazirlikDurumu = 'var' | 'uyari' | 'eksik'

export type HazirlikKalemi = {
  ad: string
  durum: HazirlikDurumu
  ayrinti: string
  /** Eksikse çalıştırılacak komut ya da yapılacak iş. */
  cozum: string
}

export type InternetsizHazirlik = {
  kip: boolean
  kalemler: HazirlikKalemi[]
  ozet: Record<HazirlikDurumu, number>
  /** Engellenen dış adresler ve kaç kez denendiği: API ve işçi süreçleri toplamı (S-4). */
  engellenenDisIstek: Record<string, number>
  engellenenSurecler?: Array<{ surec: string; pid: number; engellenen: Record<string, number> }>
  /** Sunucunun saati (ms), yanıt üretildiği an (O-5). */
  sunucuSaati?: number
  /** İstemcide eklenir: yanıt geldiği an tarayıcının saati eksi sunucu saati (ms). */
  saatFarkiMs?: number
}

export type BaglantiAdresi = {
  adres: string
  kaynak: string
  /** HTTPS'te: bu IP sunucu sertifikasında yazıyor mu. HTTP'de null. */
  sertifikadaVar?: boolean | null
}

export type BaglantiBilgisi = {
  kip: boolean
  https: boolean
  adresler: BaglantiAdresi[]
  caParmakIzi: string | null
  sertifikaBitis: string | null
  /** Telefonun okuyacağı metin (QR). Adres bulunamazsa null. */
  qr: string | null
  uyarilar: string[]
}

export function useInternetsizHazirlik() {
  return useQuery({
    queryKey: ['internetsiz', 'hazirlik'],
    queryFn: async () => {
      const gitti = Date.now()
      const d = await apiGet<InternetsizHazirlik>('/api/internetsiz/hazirlik')
      const geldi = Date.now()
      // Yolculuk süresinin yarısı düşülür; fark dakikalar düzeyinde aranır.
      return d.sunucuSaati != null ? { ...d, saatFarkiMs: (gitti + geldi) / 2 - d.sunucuSaati } : d
    },
  })
}

export function useBaglantiBilgisi() {
  return useQuery({
    queryKey: ['internetsiz', 'baglanti'],
    queryFn: () => apiGet<BaglantiBilgisi>('/api/baglanti'),
  })
}

/** Sunucu internetsiz kipte mi? `/api/hazir` oturumsuzdur ve sunucu tam hazır
    değilken 503 döner; gövde yine okunur, bu yüzden `apiGet` kullanılmaz. */
export function useInternetsizKip() {
  return useQuery({
    queryKey: ['internetsiz', 'kip'],
    queryFn: async () => {
      const y = await fetch('/api/hazir', { credentials: 'same-origin' })
      const g = (await y.json()) as { internetsiz?: boolean }
      return g.internetsiz === true
    },
    retry: false,
  })
}
