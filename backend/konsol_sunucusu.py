"""Konsolu API ile ayni kokenden sunar -- G-20.

Internetsiz gosterimde laptop tek sunucudur: `konsol/dist` (npm run build
ciktisi) ve API ayni adresten (or. https://192.168.137.1:8443) gelir. Ayni
koken; CORS ve cerez sorunlarini da kaldirir.

Yalniz `QUAKEMIND_KONSOL=1` iken devrededir. Canli kurulumda konsolu nginx
verir (deploy/), bu katman kapalidir ve kok yol (`/`) saglik ucu olarak kalir.

Kural: `/api` ile baslayan her istek API'ye gider. Digerleri `dist` icinden
dosya olarak verilir; dosya yoksa `index.html` (konsol istemci tarafinda
yonlendirir: /hesap gibi).
"""

from __future__ import annotations

import os
from pathlib import Path

from starlette.responses import FileResponse, PlainTextResponse
from starlette.types import ASGIApp, Receive, Scope, Send

ORTAM_DEGISKENI = "QUAKEMIND_KONSOL"
VARSAYILAN_DIST = Path(__file__).resolve().parents[1] / "konsol" / "dist"


def acik() -> bool:
    return os.environ.get(ORTAM_DEGISKENI, "0") == "1"


class KonsolSunucusu:
    def __init__(self, app: ASGIApp, dist: Path | None = None) -> None:
        self.app = app
        self.dist = (dist or Path(os.environ.get("QUAKEMIND_KONSOL_DIST") or VARSAYILAN_DIST)).resolve()

    def _dosya(self, yol: str) -> Path | None:
        aday = (self.dist / yol.lstrip("/")).resolve()
        # Dizin disina cikma (../) engellenir.
        if aday != self.dist and self.dist not in aday.parents:
            return None
        return aday if aday.is_file() else None

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        yol = scope.get("path", "")
        if scope["type"] != "http" or yol.startswith("/api") or scope.get("method") not in ("GET", "HEAD"):
            await self.app(scope, receive, send)
            return
        dosya = self._dosya(yol) if yol not in ("", "/") else None
        if dosya is not None:
            # Vite parcalari icerik ozetli adla gelir: degismez, uzun saklanir.
            onbellek = "public, max-age=31536000, immutable" if "/assets/" in yol else "no-cache"
            yanit = FileResponse(dosya, headers={"Cache-Control": onbellek})
        elif "." in yol.rsplit("/", 1)[-1]:
            # Uzantili ama olmayan dosya (eski bir parca): index.html donmek
            # tarayicida anlasilmaz bir sozdizimi hatasi verirdi.
            yanit = PlainTextResponse("Bulunamadı.", status_code=404)
        else:
            index = self.dist / "index.html"
            if not index.is_file():
                yanit = PlainTextResponse(
                    "Konsol paketi yok: cd konsol && npm ci && npm run build", status_code=503)
            else:
                yanit = FileResponse(index, headers={"Cache-Control": "no-cache"})
        await yanit(scope, receive, send)
