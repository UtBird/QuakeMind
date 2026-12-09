import { Link } from 'react-router-dom'
import { ArrowClockwise, ArrowLeft, CheckCircle, MinusCircle, WifiSlash, XCircle } from '@phosphor-icons/react'
import { useOturum } from './oturum'
import { varsayilanYol } from './roller'
import { Marka } from '@/kabuk/Marka'
import { QrKod } from '@/kabuk/QrKod'
import { EsitlemeBolumu } from './EsitlemeBolumu'
import { sn } from '@/lib/sinif'
import { useBaglantiBilgisi, useInternetsizHazirlik, type HazirlikDurumu } from '@/veri/baglanti'

/* ---------------------------------------------------------------------------
   Telefon bağlantısı ve internetsiz hazırlık (G-15…G-20). Koordinasyon açar.

   İnternetsiz gösterimde laptop sunucudur: telefonlar erişim noktasına bağlanıp
   bu ekrandaki QR'i okutur. QR yalnız sunucunun adresini ve yerel sertifika
   otoritesinin parmak izini taşır; parola ya da jeton taşımaz.
--------------------------------------------------------------------------- */

const DURUM: Record<HazirlikDurumu, { ad: string; simge: typeof CheckCircle; renk: string }> = {
  var: { ad: 'Hazır', simge: CheckCircle, renk: 'text-ok' },
  uyari: { ad: 'Sınırlı', simge: MinusCircle, renk: 'text-ink-2' },
  eksik: { ad: 'Eksik', simge: XCircle, renk: 'text-ink' },
}

/** Sunucu ile bu tarayıcının saati arasındaki kabul edilen fark (O-5). */
const SAAT_TOLERANS_MS = 2 * 60_000

export function TelefonBaglantisi() {
  const { oturum } = useOturum()
  const baglanti = useBaglantiBilgisi()
  const durum = useInternetsizHazirlik()
  if (!oturum) return null

  const kart = 'rounded-panel border border-line bg-panel p-3.5'
  const baslik = 'text-micro ls-micro text-ink-3 uppercase'
  const b = baglanti.data
  const d = durum.data
  const engellenen = d ? Object.entries(d.engellenenDisIstek) : []

  return (
    <div className="h-full overflow-auto bg-ground">
      <header className="flex h-topbar items-center gap-3 border-b border-line bg-panel px-4">
        <Marka />
        <span className="h-5 w-px bg-line-2" />
        <h1 className="text-body text-ink">Telefon bağlantısı</h1>
        <Link
          to={varsayilanYol(oturum.rol)}
          className="ml-auto flex h-9 items-center gap-1.5 rounded-control border border-line-2 px-3 text-body text-ink-2 hover:bg-hover hover:text-ink"
        >
          <ArrowLeft size={16} aria-hidden />
          Geri dön
        </Link>
      </header>

      <main className="mx-auto w-full max-w-form space-y-3 px-4 py-5">
        <p className="text-small text-ink-2">
          Telefonlar bu sunucuya internet olmadan bağlanır: laptopun erişim noktasına katılıp uygulamada
          “Yerel sunucu” seçilir ve aşağıdaki QR okutulur.
        </p>

        <section className={kart} aria-labelledby="bg-qr">
          <div className="flex items-center gap-2">
            <h2 id="bg-qr" className={baslik}>
              Bağlantı
            </h2>
            {b?.kip && (
              <span className="flex items-center gap-1 rounded-badge border border-line-2 px-1.5 py-0.5 text-micro text-ink-2">
                <WifiSlash size={12} aria-hidden />
                İnternetsiz kip
              </span>
            )}
          </div>
          {baglanti.isPending && <p className="mt-2 text-small text-ink-3">Yükleniyor…</p>}
          {baglanti.isError && <p className="mt-2 text-small text-ink">{baglanti.error.message}</p>}
          {b && (
            <div className="mt-3 flex flex-wrap items-start gap-4">
              {b.qr ? (
                <QrKod metin={b.qr} etiket="Telefonun okutacağı sunucu bağlantı kodu" className="h-48 w-48 shrink-0" />
              ) : (
                <p className="text-small text-ink-2">QR oluşturulamadı: kullanılabilir adres yok.</p>
              )}
              <dl className="min-w-0 flex-1 space-y-2 text-small">
                <div>
                  <dt className="text-ink-3">Adresler</dt>
                  <dd>
                    <ul className="mt-0.5 space-y-0.5">
                      {b.adresler.map((a) => (
                        <li key={a.adres} className={sn('font-mono break-all', a.sertifikadaVar === false ? 'text-ink-3 line-through' : 'text-ink')}>
                          {a.adres}
                          {a.sertifikadaVar === false && <span className="ml-1 font-sans no-underline">(sertifikada yok)</span>}
                        </li>
                      ))}
                      {b.adresler.length === 0 && <li className="text-ink-2">Bulunamadı</li>}
                    </ul>
                  </dd>
                </div>
                <div>
                  <dt className="text-ink-3">Bağlantı</dt>
                  <dd className="text-ink-2">{b.https ? `HTTPS, sertifika bitişi ${b.sertifikaBitis ?? '—'}` : 'HTTP (yalnız debug uygulama)'}</dd>
                </div>
                {b.caParmakIzi && (
                  <div>
                    <dt className="text-ink-3">Yerel CA parmak izi (SHA-256)</dt>
                    <dd className="font-mono text-micro break-all text-ink-2">{b.caParmakIzi}</dd>
                  </div>
                )}
              </dl>
            </div>
          )}
          {b && b.uyarilar.length > 0 && (
            <ul className="mt-3 space-y-1 border-t border-line pt-2.5 text-small text-ink">
              {b.uyarilar.map((u) => (
                <li key={u}>{u}</li>
              ))}
            </ul>
          )}
        </section>

        <section className={kart} aria-labelledby="bg-hazirlik">
          <div className="flex items-center justify-between gap-3">
            <h2 id="bg-hazirlik" className={baslik}>
              İnternetsiz hazırlık
            </h2>
            <button
              type="button"
              onClick={() => {
                void durum.refetch()
                void baglanti.refetch()
              }}
              disabled={durum.isFetching}
              className="flex h-8 items-center gap-1.5 rounded-control border border-line-2 px-2.5 text-small text-ink-2 hover:bg-hover hover:text-ink disabled:opacity-60"
            >
              <ArrowClockwise size={14} aria-hidden />
              Yeniden denetle
            </button>
          </div>
          <p className="mt-1.5 text-small text-ink-2">
            İnternet kesilmeden önce diskte olması gerekenler. Eksik olan özellik internetsiz çalışmaz; komutlar
            sunucu bilgisayarında, internet varken çalıştırılır.
          </p>
          {durum.isPending && <p className="mt-2 text-small text-ink-3">Yükleniyor…</p>}
          {durum.isError && <p className="mt-2 text-small text-ink">{durum.error.message}</p>}
          {d && (
            <>
              <p className="mt-2 text-small text-ink">
                {d.ozet.var} hazır · {d.ozet.uyari} sınırlı · {d.ozet.eksik} eksik
              </p>
              {d.saatFarkiMs != null && Math.abs(d.saatFarkiMs) > SAAT_TOLERANS_MS && (
                <p role="alert" className="mt-2 rounded-control border border-line-2 px-2.5 py-2 text-small text-ink">
                  Bu bilgisayarın saati sunucudan {Math.round(Math.abs(d.saatFarkiMs) / 60_000)} dakika{' '}
                  {d.saatFarkiMs > 0 ? 'ileride' : 'geride'}. İnternetsiz saat eşitlenmez; çağrıların sırası ve
                  süreler yanlış görünür. Hangisi yanlışsa (telefonun saatine bakın) elle düzeltin.
                </p>
              )}
              <ul className="mt-2 divide-y divide-line">
                {d.kalemler.map((k) => {
                  const g = DURUM[k.durum]
                  const Simge = g.simge
                  return (
                    <li key={k.ad} className="flex gap-2.5 py-2">
                      <Simge size={16} weight="fill" className={sn('mt-0.5 shrink-0', g.renk)} aria-hidden />
                      <div className="min-w-0">
                        <p className="text-small text-ink">
                          {k.ad} <span className="text-ink-3">· {g.ad}</span>
                        </p>
                        <p className="text-small text-ink-2">{k.ayrinti}</p>
                        {k.durum !== 'var' && k.cozum && (
                          <p className="mt-0.5 font-mono text-micro break-all text-ink-3">{k.cozum}</p>
                        )}
                      </div>
                    </li>
                  )
                })}
              </ul>
              {d.kip && (
                <p className="mt-2 border-t border-line pt-2.5 text-small text-ink-2">
                  {engellenen.length === 0
                    ? 'Sunucu açıldığından beri (API ve işçiler) dış adrese çıkma denemesi olmadı.'
                    : `Engellenen dış adresler: ${engellenen.map(([a, n]) => `${a} (${n})`).join(', ')}`}
                </p>
              )}
            </>
          )}
        </section>

        <EsitlemeBolumu />
      </main>
    </div>
  )
}
