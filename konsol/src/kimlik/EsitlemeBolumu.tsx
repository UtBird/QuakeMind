import { useQueryClient } from '@tanstack/react-query'
import { ArrowClockwise } from '@phosphor-icons/react'
import { ONCELIK_ADI, type SosCagrisi } from '@/veri/sorgular'
import { sayi, tarihSaat } from '@/lib/bicim'
import {
  TABLO_ADI,
  useEsitlemeDurumu,
  useEsitlemeIslemi,
  useGelenSoslar,
  type DugumDurumu,
  type MerkezDurumu,
} from '@/veri/esitleme'

/* ---------------------------------------------------------------------------
   Merkez eşitlemesi bölümü (W-2, W-3). Sahada laptopu işleten kişinin sorusu:
   "kayıtlarım merkeze gitti mi?" Merkezdekinin sorusu: "sahadan ne geldi?"
   Eskiden bunlar yalnız sunucu günlüğündeydi.
--------------------------------------------------------------------------- */

const kart = 'rounded-panel border border-line bg-panel p-3.5'
const baslik = 'text-micro ls-micro text-ink-3 uppercase'
const dugme =
  'flex h-8 items-center gap-1.5 rounded-control border border-line-2 px-2.5 text-small text-ink-2 hover:bg-hover hover:text-ink disabled:opacity-60'

export function EsitlemeBolumu() {
  const durum = useEsitlemeDurumu()
  const qc = useQueryClient()
  const d = durum.data

  return (
    <section className={kart} aria-labelledby="bg-esitleme">
      <div className="flex items-center justify-between gap-3">
        <h2 id="bg-esitleme" className={baslik}>
          Merkez eşitlemesi
        </h2>
        <button type="button" onClick={() => void qc.invalidateQueries({ queryKey: ['esitleme'] })}
          disabled={durum.isFetching} className={dugme}>
          <ArrowClockwise size={14} aria-hidden />
          Yenile
        </button>
      </div>
      <p className="mt-1.5 text-small text-ink-2">
        Saha laptopu internet gelince kayıtlarını merkeze gönderir; merkez gelenleri ayrı tutar.
      </p>
      {durum.isPending && <p className="mt-2 text-small text-ink-3">Yükleniyor…</p>}
      {durum.isError && <p className="mt-2 text-small text-ink">{durum.error.message}</p>}
      {d && d.rol === 'dugum' && 'bekleyen' in d && <Dugum d={d} />}
      {d && d.rol === 'merkez' && 'gelen' in d && <Merkez d={d} />}
      {d && 'not' in d && <p className="mt-2 text-small text-ink-2">{d.not}</p>}
    </section>
  )
}

function Dugum({ d }: { d: DugumDurumu }) {
  const islem = useEsitlemeIslemi()
  const durumMetni = d.sonHata
    ? `Merkeze ulaşılamıyor: ${d.sonHata}. ${sayi(Math.round(d.sonrakiDenemeSn))} sn sonra yeniden denenecek.`
    : d.bekleyen > 0
      ? `${sayi(d.bekleyen)} kayıt gönderilmeyi bekliyor.`
      : 'Bütün kayıtlar merkeze gitti.'
  return (
    <div className="mt-2 space-y-2 text-small">
      <p className={d.sonHata ? 'text-ink' : 'text-ink-2'}>{durumMetni}</p>
      <dl className="grid grid-cols-2 gap-x-3 gap-y-1">
        <dt className="text-ink-3">Bu düğüm · merkez</dt>
        <dd className="font-mono text-ink-2 break-all">
          {d.dugum} → {d.merkez ?? '—'}
        </dd>
        <dt className="text-ink-3">Gönderilen · alınan</dt>
        <dd className="text-ink-2">
          {sayi(d.gonderilen)} · {sayi(d.alinan)} <span className="text-ink-3">(açılıştan beri)</span>
        </dd>
        <dt className="text-ink-3">Son başarı</dt>
        <dd className="font-mono text-ink-2">{d.sonBasari ? tarihSaat(d.sonBasari * 1000) : 'henüz yok'}</dd>
      </dl>
      {d.reddedilen.sayi > 0 && (
        <div role="alert" className="rounded-control border border-line-2 px-2.5 py-2">
          <p className="text-ink">Merkez {sayi(d.reddedilen.sayi)} kaydı kabul etmedi.</p>
          <ul className="mt-1 space-y-0.5 text-ink-2">
            {d.reddedilen.son.map((r) => (
              <li key={`${r.tablo}-${r.satir_id}`}>
                {TABLO_ADI[r.tablo] ?? r.tablo} <span className="font-mono text-ink-3">{r.satir_id}</span>:{' '}
                {r.neden ?? 'neden bilinmiyor'}
              </li>
            ))}
          </ul>
          <p className="mt-1 text-ink-3">
            Kayıtlar bu laptopta duruyor. Merkezdeki sorun giderilince yeniden gönderilebilir.
          </p>
          <button
            type="button"
            onClick={() => islem.mutate('reddedilenleri-yeniden-dene')}
            disabled={islem.isPending}
            className={`mt-1.5 ${dugme}`}
          >
            Reddedilenleri yeniden gönder
          </button>
        </div>
      )}
      {(d.bekleyen > 0 || d.sonHata) && (
        <button type="button" onClick={() => islem.mutate('simdi')} disabled={islem.isPending} className={dugme}>
          Şimdi dene
        </button>
      )}
      {islem.isSuccess && (
        <p className="text-ink-3">İstek gönderildi; sonucu görmek için birkaç saniye sonra Yenile'ye bas.</p>
      )}
      {islem.isError && <p className="text-ink">{islem.error.message}</p>}
    </div>
  )
}

function Merkez({ d }: { d: MerkezDurumu }) {
  const sosVar = d.gelen.some((g) => g.tablo === 'sos_cagrilari' && g.sayi > 0)
  const soslar = useGelenSoslar(sosVar)
  return (
    <div className="mt-2 space-y-2 text-small">
      <p className="text-ink-2">
        Bu sunucu merkez. Tanımlı düğümler: <span className="font-mono">{d.dugumler.join(', ') || '—'}</span>
      </p>
      {d.p2pKopya > 0 && (
        <p className="text-ink">
          {sayi(d.p2pKopya)} olay birden çok sahadan geldi: aynı telefon mesajı iki laptopa ulaştı. Aşağıda
          “başka sahadan da geldi” diye işaretli; tek olay olarak ele alın.
        </p>
      )}
      {d.gelen.length === 0 ? (
        <p className="text-ink-2">Sahadan henüz kayıt gelmedi.</p>
      ) : (
        <table className="w-full text-left">
          <thead className="text-ink-3">
            <tr>
              <th className="py-1 font-normal">Düğüm</th>
              <th className="py-1 font-normal">Tür</th>
              <th className="py-1 text-right font-normal">Kayıt</th>
              <th className="py-1 text-right font-normal">Son geliş</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-line">
            {d.gelen.map((g) => (
              <tr key={`${g.dugum}-${g.tablo}`}>
                <td className="py-1 font-mono text-ink-2">{g.dugum}</td>
                <td className="py-1 text-ink-2">{TABLO_ADI[g.tablo] ?? g.tablo}</td>
                <td className="py-1 text-right text-ink">{sayi(g.sayi)}</td>
                <td className="py-1 text-right font-mono text-ink-3">{tarihSaat(g.sonAlinan * 1000)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {sosVar && (
        <div>
          <p className="text-ink">Sahadan gelen SOS çağrıları</p>
          <p className="text-ink-3">
            Bunlar saha laptopundaki çağrıların kopyasıdır; atama ve kapatma sahada yapılır. Konsolun SOS
            listesinde görünmezler.
          </p>
          {soslar.isPending && <p className="text-ink-3">Yükleniyor…</p>}
          {soslar.isError && <p className="text-ink">{soslar.error.message}</p>}
          <ul className="mt-1 divide-y divide-line">
            {soslar.data?.map((k) => {
              const v = k.veri as { oncelik?: SosCagrisi['oncelik']; durum?: string; mahalle?: string | null; lat?: number; lon?: number }
              return (
                <li key={`${k.dugum}-${k.satir_id}`} className="py-1.5">
                  <span className="text-ink">{v.mahalle ?? 'Mahalle bilinmiyor'}</span>
                  <span className="text-ink-3">
                    {' '}
                    · {k.dugum} · {v.oncelik ? ONCELIK_ADI[v.oncelik] : '—'} · {v.durum ?? '—'} · geldi {tarihSaat(k.alindi * 1000)}
                  </span>
                  {k.ayniZarf.length > 0 && (
                    <span className="block text-ink">
                      Aynı telefon mesajı başka sahadan da geldi: {k.ayniZarf.map((a) => a.dugum).join(', ')}
                    </span>
                  )}
                  {v.lat != null && v.lon != null && (
                    <span className="block font-mono text-ink-3">
                      {v.lat.toFixed(5)}, {v.lon.toFixed(5)}
                    </span>
                  )}
                </li>
              )
            })}
          </ul>
        </div>
      )}
    </div>
  )
}
