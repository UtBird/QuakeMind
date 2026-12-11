"""P2P tablolari: telefondan telefona tasinip sunucuya ulasan zarflar.

`SqliteDepo`'nun karisim sinifi (esitleme_tablolari gibi); SQL burada,
uclar yalniz bu yontemleri cagirir (CLAUDE.md 10).

  * p2p_zarflari: her zarf bir kez (kimlik = mid). Ayni zarfi ikinci bir
    araci getirirse yeni satir acilmaz, `kopya` artar, `atlama` en kucugu
    kalir. Teslim olcumu (P-S8) bu tablodan, SQL'de hesaplanir.
  * p2p_cihazlari: hesabina baglanmis cihaz anahtarlari ("dogrulanmis cihaz").
  * p2p_duyurulari: sunucunun imzaladigi duyurular; telefonlar ceker ve yayar.
"""
from __future__ import annotations

import json
import time
from typing import Optional

P2P_SEMASI = """
CREATE TABLE IF NOT EXISTS p2p_zarflari (
    id          TEXT PRIMARY KEY,
    kid         TEXT NOT NULL,
    sira        INTEGER NOT NULL,
    tur         TEXT NOT NULL,
    olusma      REAL NOT NULL,
    alindi      REAL NOT NULL,
    atlama      INTEGER NOT NULL,
    kopya       INTEGER NOT NULL DEFAULT 1,
    araci_id    TEXT,
    durum       TEXT NOT NULL,
    neden       TEXT,
    kayit_id    TEXT,
    zarf        TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS ix_p2p_alindi ON p2p_zarflari(alindi);
CREATE INDEX IF NOT EXISTS ix_p2p_kid ON p2p_zarflari(kid, alindi);

CREATE TABLE IF NOT EXISTS p2p_cihazlari (
    kid          TEXT PRIMARY KEY,
    pk           TEXT NOT NULL,
    kullanici_id TEXT NOT NULL,
    kaydedildi   REAL NOT NULL
);

CREATE TABLE IF NOT EXISTS p2p_duyurulari (
    id         TEXT PRIMARY KEY,
    olusma     REAL NOT NULL,
    son        REAL NOT NULL,
    olusturan  TEXT,
    zarf       TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS ix_p2p_duyuru_olusma ON p2p_duyurulari(olusma);
"""

# Gecikme ancak bu araliktaysa olcume girer: telefonun saati yanlissa
# (gelecek ya da cok eski) "saat guvenilmez" sayilir, ortalamayi bozmaz.
EN_COK_GECIKME_SN = 7 * 86400


class P2PKarisimi:
    """SqliteDepo'ya eklenen P2P yontemleri (self._yazma, _oku, _tek)."""

    def _p2p_semasi(self) -> None:
        self._baglanti.executescript(P2P_SEMASI)

    # ---- zarflar ----------------------------------------------------------

    def p2p_zarf_al(self, z: dict, araci_id: Optional[str]) -> tuple[str, dict]:
        """Zarfi kaydeder. Doner: ("yeni" | "tekrar", satir). Kontrol ve yazma
        ayni kilitte: ayni zarfi ayni anda getiren iki araci iki satir acamaz."""
        mid = z["mid"]
        atlama = int(z["ilkTtl"]) - int(z["ttl"])
        simdi = time.time()
        with self._yazma():
            b = self._baglanti
            onceki = b.execute("SELECT * FROM p2p_zarflari WHERE id = ?", (mid,)).fetchone()
            if onceki is not None:
                b.execute(
                    # atlama ilk teslimdeki kalir: kaydi o kopya acti; SOS'taki
                    # ek.p2p.atlama ve olcum ayni sayiyi gosterir.
                    "UPDATE p2p_zarflari SET kopya = kopya + 1 WHERE id = ?",
                    (mid,),
                )
                b.commit()
                return "tekrar", dict(onceki)
            kid, sira = mid.split(".", 1)
            satir = {
                "id": mid, "kid": kid, "sira": int(sira), "tur": z["tur"], "olusma": z["olusma"] / 1000.0,
                "alindi": simdi, "atlama": atlama, "kopya": 1, "araci_id": araci_id, "durum": "alindi",
                "neden": None, "kayit_id": None,
                "zarf": json.dumps(z, ensure_ascii=False, separators=(",", ":")),
            }
            b.execute(
                f"INSERT INTO p2p_zarflari ({','.join(satir)}) VALUES ({','.join('?' * len(satir))})",
                tuple(satir.values()),
            )
            b.commit()
        return "yeni", satir

    def p2p_zarf_sonuc(self, mid: str, durum: str, neden: Optional[str] = None,
                       kayit_id: Optional[str] = None) -> None:
        self._yaz("UPDATE p2p_zarflari SET durum = ?, neden = ?, kayit_id = ? WHERE id = ?",
                  (durum, neden, kayit_id, mid))

    def p2p_zarf(self, mid: str) -> Optional[dict]:
        return self._tek("SELECT * FROM p2p_zarflari WHERE id = ?", (mid,))

    def p2p_bekleyen_zarflar(self, sinir: int = 200) -> list[dict]:
        """Alici anahtari olmadigi icin acilamamis zarflar (anahtar sonradan
        eklenince yeniden islenir)."""
        return self._oku(
            "SELECT * FROM p2p_zarflari WHERE durum = 'sifreli' ORDER BY alindi LIMIT ?", (int(sinir),))

    # ---- cihazlar ---------------------------------------------------------

    def p2p_cihaz_kaydet(self, kid: str, pk: str, kullanici_id: str) -> None:
        self._yaz(
            "INSERT INTO p2p_cihazlari (kid, pk, kullanici_id, kaydedildi) VALUES (?,?,?,?) "
            "ON CONFLICT(kid) DO UPDATE SET pk = excluded.pk, kullanici_id = excluded.kullanici_id, "
            "kaydedildi = excluded.kaydedildi",
            (kid, pk, kullanici_id, time.time()),
        )

    def p2p_cihaz(self, kid: str) -> Optional[dict]:
        return self._tek("SELECT kid, pk, kullanici_id, kaydedildi FROM p2p_cihazlari WHERE kid = ?", (kid,))

    # ---- duyurular --------------------------------------------------------

    def p2p_duyuru_ekle(self, d: dict, olusturan: Optional[str]) -> None:
        self._yaz(
            "INSERT INTO p2p_duyurulari (id, olusma, son, olusturan, zarf) VALUES (?,?,?,?,?)",
            (d["did"], d["olusma"] / 1000.0, d["son"] / 1000.0, olusturan,
             json.dumps(d, ensure_ascii=False, separators=(",", ":"))),
        )

    def p2p_duyurular(self, sonra: float = 0.0, sinir: int = 100) -> list[dict]:
        """Suresi dolmamis duyurular, eskiden yeniye (sonra: olusma, sn)."""
        satirlar = self._oku(
            "SELECT zarf FROM p2p_duyurulari WHERE son > ? AND olusma > ? ORDER BY olusma LIMIT ?",
            (time.time(), float(sonra), int(sinir)),
        )
        return [json.loads(s["zarf"]) for s in satirlar]

    # ---- olcum (P-S8) -----------------------------------------------------

    def p2p_olcum(self, baslangic: float = 0.0) -> dict:
        """Teslim olcumu; sayim ve yuzdelikler SQL'de (CLAUDE.md 10)."""
        ozet = self._tek(
            "SELECT COUNT(*) AS zarf, COUNT(DISTINCT kid) AS cihaz, COALESCE(SUM(kopya), 0) AS kopya, "
            "SUM(durum = 'islendi') AS islendi, SUM(durum = 'sifreli') AS sifreli, "
            "SUM(durum = 'reddedildi') AS reddedildi "
            "FROM p2p_zarflari WHERE alindi >= ?",
            (float(baslangic),),
        ) or {}
        atlamalar = self._oku(
            "SELECT atlama, COUNT(*) AS sayi FROM p2p_zarflari WHERE alindi >= ? GROUP BY atlama ORDER BY atlama",
            (float(baslangic),),
        )
        kosul = "alindi >= ? AND alindi - olusma BETWEEN 0 AND ?"
        p = (float(baslangic), EN_COK_GECIKME_SN)
        n = int((self._tek(f"SELECT COUNT(*) AS n FROM p2p_zarflari WHERE {kosul}", p) or {"n": 0})["n"])

        def yuzdelik(oran: float) -> Optional[float]:
            if n == 0:
                return None
            s = self._tek(
                f"SELECT alindi - olusma AS g FROM p2p_zarflari WHERE {kosul} ORDER BY g LIMIT 1 OFFSET ?",
                (*p, min(n - 1, int(oran * n))),
            )
            return round(s["g"], 1) if s else None

        return {
            "zarf": int(ozet.get("zarf") or 0),
            "cihaz": int(ozet.get("cihaz") or 0),
            "kopya": int(ozet.get("kopya") or 0),
            "durumlar": {"islendi": int(ozet.get("islendi") or 0), "sifreli": int(ozet.get("sifreli") or 0),
                         "reddedildi": int(ozet.get("reddedildi") or 0)},
            "atlama": {str(s["atlama"]): s["sayi"] for s in atlamalar},
            "gecikmeSn": {"olculen": n, "p50": yuzdelik(0.5), "p90": yuzdelik(0.9)},
            "not": "Gecikme telefonun saatine dayanir; 0 sn - 7 gun disindakiler sayilmaz (saat güvenilmez).",
        }
