"""QuakeMind API -- uygulama girisi.

TASIMA_PLANI.md Faz 5: bu dosya eskiden 2.859 satirlik tek parcaydi. Artik
yalnizca uygulamayi kurar ve router'lari baglar:

  cekirdek.py        paylasilan durum, yardimcilar, veri modelleri, lifespan
  uclar/*.py         uclar, konuya gore (her biri 400 satirin altinda)

Yerel mobil istemci icin: python fastapi_app.py
"""

import os

# Internetsiz kip, model ve veri kitapliklari ice aktarilmadan ONCE (internetsiz.py).
import internetsiz

internetsiz.kipi_uygula()

from fastapi import FastAPI  # noqa: E402
from fastapi.middleware.cors import CORSMiddleware
from starlette.middleware.gzip import GZipMiddleware
from starlette.types import ASGIApp, Receive, Scope, Send

import cekirdek as ck  # noqa: E402
import konsol_sunucusu  # noqa: E402
from uclar import (  # noqa: E402
    afetzede_cevre,
    baglanti,
    kapanma_durum,
    altlik,
    bildirim,
    canli,
    ekip,
    esitleme,
    eski_kimlik,
    eski_sos,
    genel,
    gorev,
    goruntu,
    guvenlik,
    guzergah,
    hasar_analiz,
    ihbar,
    il_paketi,
    islem,
    p2p,
    kamera,
    kapanma,
    katmanlar,
    metin,
    oturum,
    risk,
    rota,
    simulasyon,
    sozlesme,
    yerler,
    zaman,
)

# API belgeleri (/docs, /redoc, /openapi.json) varsayilan KAPALI (J-167 S-4):
# oturumsuz aciktilar ve butun uclarin haritasini veriyorlardi. Gelistirmede
# QUAKEMIND_BELGELER=1 ile acilir. Konsol bunlara bagli degil.
_BELGELER = os.environ.get("QUAKEMIND_BELGELER", "0") == "1"
app = FastAPI(
    title="QuakeMind API",
    version="1.0.0",
    lifespan=ck.lifespan,
    docs_url="/docs" if _BELGELER else None,
    redoc_url="/redoc" if _BELGELER else None,
    openapi_url="/openapi.json" if _BELGELER else None,
)

# Siralama korunur: yeni oturum ve sozlesme uclari eskiden de ilk sirada
# kaydediliyordu; ardindan eski dosyadaki sirayla digerleri.
for modul in (
    oturum,
    sozlesme,
    genel,
    metin,
    risk,
    hasar_analiz,
    canli,
    rota,
    kapanma,
    eski_sos,
    kamera,
    ekip,
    eski_kimlik,
    bildirim,
    altlik,
    yerler,
    afetzede_cevre,
    baglanti,
    il_paketi,
    kapanma_durum,
    ihbar,
    guvenlik,
    gorev,
    katmanlar,
    simulasyon,
    goruntu,
    islem,
    guzergah,
    zaman,
    esitleme,
    p2p,
):
    app.include_router(modul.yonlendirici)


class SecmeliGzip:
    """Gzip, canli akis disindaki yanitlara uygulanir (25 Eylul 2026).

    Starlette 0.38.6'nin GZipMiddleware'i AKISLI yaniti parca parca tamponda
    biriktirir ve yalniz akis kapaninca bosaltir (`gzip.py`; parca basina flush
    yok). SSE boyle sikistirilsaydi olaylar tarayiciya akis bitene kadar
    ulasmazdi -- kural 4'un tam tersi. Bu yuzden `/api/live` gzip'e hic girmez.

    Sunucu tarafi Server-Sent Events disinda akisli yanit uretmiyor; yeni bir
    akis ucu eklenirse yolu HARIC listesine yazilmali.
    """

    HARIC = ("/api/live",)

    # Seviye 9 degil 6: 462 KB'lik toplanma yanitinda ikisi de 4,9x sikistiriyor
    # ama seviye 9 sikistirma 55,9 ms, seviye 6 13,5 ms suruyor (olculdu,
    # 25 Eylul 2026). 1 KB icin 4 kat CPU.
    def __init__(self, app: ASGIApp, en_az_bayt: int = 500, seviye: int = 6) -> None:
        self.app = app
        self.gzipli = GZipMiddleware(app, minimum_size=en_az_bayt, compresslevel=seviye)

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] == "http" and not scope["path"].startswith(self.HARIC):
            await self.gzipli(scope, receive, send)
            return
        await self.app(scope, receive, send)


# Gelistirmedeki istemciler; uretimde QUAKEMIND_CORS ile alan adi eklenir.
# Konsol Vite vekili uzerinden ayni origin'den konustugu icin bu liste asil
# dogrudan baglanan istemciler icindir (eski web, mobil, dis arac).
KOKENLER = [
    f"http://{makine}:{port}"
    for makine in ("127.0.0.1", "localhost")
    for port in (3200, 3201, 3100, 4173, 5173)
]
KOKENLER += [k.strip() for k in os.environ.get("QUAKEMIND_CORS", "").split(",") if k.strip()]

# Onemli: middleware'de SON eklenen en distadir. CORS en distaki olsun ki hata
# yanitlarina da basligi eklensin; gzip onun icinde calissin.
app.add_middleware(SecmeliGzip)
app.add_middleware(
    CORSMiddleware,
    # Eskiden `allow_origins=["*"]` + `allow_credentials=True` idi (J-60):
    # bu ikili istegi atan origin'i oldugu gibi yansitir, yani HER site kimlik
    # bilgisiyle bu API'ye istek atabilirdi. Yenileme cerezinin SameSite=lax
    # olmasi zarari sinirliyordu ama dogrusu adres listesi.
    allow_origins=KOKENLER,
    allow_credentials=True,
    allow_methods=["GET", "POST", "PUT", "DELETE", "OPTIONS"],
    allow_headers=["authorization", "content-type", "idempotency-key"],
)

# Internetsiz gosterimde konsol da bu sunucudan gelir (G-20). Yalniz
# QUAKEMIND_KONSOL=1 iken; canlida konsolu nginx verir.
if konsol_sunucusu.acik():
    app.add_middleware(konsol_sunucusu.KonsolSunucusu)


if __name__ == "__main__":
    import uvicorn

    import yerel_tls

    # QUAKEMIND_TLS=1: yerel agda HTTPS (G-17); sertifika araclar_yerel_sertifika.py ile uretilir.
    tls = yerel_tls.uvicorn_ayarlari() or {}
    uvicorn.run(
        app,
        host=os.environ.get("QUAKEMIND_HOST", "127.0.0.1"),
        port=int(os.environ.get("QUAKEMIND_PORT", "8443" if tls else "8000")),
        **tls,
    )
