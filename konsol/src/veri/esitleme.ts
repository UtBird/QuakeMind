import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiGet, apiPost } from '@/veri/istemci'

/* ---------------------------------------------------------------------------
   Merkez–saha eşitlemesi (J-194; W-2, W-3). Saha laptopu (düğüm) kayıtlarını
   internet gelince merkeze gönderir; merkez gelenleri ayrı tutar.

   Tazeleme yalnız kullanıcı isteyince (kural 4: yoklama yok). Zamanlar
   sunucuda saniye; burada milisaniyeye çevrilir.
--------------------------------------------------------------------------- */

export type DugumDurumu = {
  rol: 'dugum'
  dugum: string
  merkez: string | null
  bekleyen: number
  gonderilen: number
  alinan: number
  sonDeneme: number | null
  sonBasari: number | null
  sonHata: string | null
  sonrakiDenemeSn: number
  reddedilen: {
    sayi: number
    son: Array<{ tablo: string; satir_id: string; neden: string | null; reddedildi: number }>
  }
}

export type MerkezDurumu = {
  rol: 'merkez'
  dugumler: string[]
  gelen: Array<{ dugum: string; tablo: string; sayi: number; sonAlinan: number }>
  /** Aynı telefon zarfı (P2P) birden çok sahadan geldiyse kaç olay (S-9). */
  p2pKopya: number
}

export type KapaliDurum = { rol: null | string; not: string }

export type EsitlemeDurumu = DugumDurumu | MerkezDurumu | KapaliDurum

export type GelenKayit = {
  dugum: string
  tablo: string
  satir_id: string
  sira: number
  alindi: number
  veri: Record<string, unknown>
  /** Telefondan telefona geldiyse zarf kimliği. */
  p2pMid: string | null
  /** Aynı zarfın başka sahalardan gelen kopyaları: aynı olay, ayrı kayıt. */
  ayniZarf: Array<{ dugum: string; satir_id: string }>
}

export const TABLO_ADI: Record<string, string> = {
  sos_cagrilari: 'SOS çağrısı',
  ihbarlar: 'İhbar',
  hasar_noktalari: 'Hasar noktası',
  yol_kapanmalari: 'Yol kapanması',
}

export function useEsitlemeDurumu() {
  return useQuery({
    queryKey: ['esitleme', 'durum'],
    queryFn: () => apiGet<EsitlemeDurumu>('/api/esitleme/durum'),
  })
}

/** Merkezde: düğümlerden gelen son SOS'lar (konsolun SOS listesine girmez; ayrı gösterilir). */
export function useGelenSoslar(acik: boolean) {
  return useQuery({
    queryKey: ['esitleme', 'gelen', 'sos_cagrilari'],
    enabled: acik,
    queryFn: () =>
      apiGet<{ kayitlar: GelenKayit[] }>('/api/esitleme/gelen', { tablo: 'sos_cagrilari', sinir: 50 }).then(
        (y) => y.kayitlar,
      ),
  })
}

export function useEsitlemeIslemi() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (islem: 'simdi' | 'reddedilenleri-yeniden-dene') => apiPost<unknown>(`/api/esitleme/${islem}`, {}),
    onSettled: () => qc.invalidateQueries({ queryKey: ['esitleme'] }),
  })
}
