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
  /** API sürecinde engellenen dış adresler ve kaç kez denendiği. */
  engellenenDisIstek: Record<string, number>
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
    queryFn: () => apiGet<InternetsizHazirlik>('/api/internetsiz/hazirlik'),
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
