import { useMemo } from 'react'
import QRCode from 'qrcode'
import { sn } from '@/lib/sinif'

/* ---------------------------------------------------------------------------
   QR kod (G-16). Modüller SVG yolu olarak çizilir; renk token'dan gelir
   (kaynakta renk kodu yok, ARAYUZ §2). Kameranın okuması için açık zemin
   üstünde koyu modül: `bg-ink text-ground`. Çevresinde 4 modül sessiz bölge.
--------------------------------------------------------------------------- */

export function QrKod({ metin, etiket, className }: { metin: string; etiket: string; className?: string }) {
  const { boyut, yol } = useMemo(() => {
    const kod = QRCode.create(metin, { errorCorrectionLevel: 'M' })
    const n = kod.modules.size
    const veri = kod.modules.data
    let d = ''
    for (let y = 0; y < n; y++) {
      for (let x = 0; x < n; x++) {
        if (veri[y * n + x]) d += `M${x + 4} ${y + 4}h1v1h-1z`
      }
    }
    return { boyut: n + 8, yol: d }
  }, [metin])

  return (
    <svg
      viewBox={`0 0 ${boyut} ${boyut}`}
      role="img"
      aria-label={etiket}
      shapeRendering="crispEdges"
      className={sn('rounded-control bg-ink text-ground', className)}
    >
      <path d={yol} fill="currentColor" />
    </svg>
  )
}
