"""P2P uclari: telefondan telefona tasinan zarflar ve sunucu duyurulari.

Sozlesme: `mobile/docs/P2P_SOZLESMESI.md`; zarf kurallari `p2p_zarf.py`.

  POST /api/p2p/aktar        (oturum: araci telefon) zarflari teslim eder
  POST /api/p2p/cihaz        (oturum) cihaz anahtarini hesaba baglar
  GET  /api/p2p/anahtarlar   (acik) proje acik anahtarlari
  GET  /api/p2p/duyurular    (oturum) suresi dolmamis imzali duyurular
  POST /api/p2p/duyuru       (koordinasyon) yeni duyuru imzalar ve yayar
  GET  /api/p2p/olcum        (koordinasyon) teslim olcumu (P-S8)

Araci telefon, zarfi getiren telefondur; zarfin sahibi (cikis cihazi) baska
biridir. Kayit cikis cihazina yazilir: cihaz hesabina bagliysa o hesaba
("dogrulanmis"), degilse `p2p:<kid>` kimligine ("dogrulanmamis cihaz").
Gercek bir SOS'u reddetmek sahtesini kabul etmekten daha kotudur; bu yuzden
dogrulanmamis cihazin SOS'u da kabul edilir ama konsolda ayri gorunur.

Her zarf icin sonuc:
  kabul        islendi ya da daha once islenmis (araci zarfi silebilir)
  tekrar-dene  gecici engel (hiz siniri, sunucu hatasi): araci saklar, sonra dener
  red          kalici (bicim, imza, bilinmeyen anahtar surumu): araci siler
"""
from __future__ import annotations

import hashlib
import logging
import time
from typing import Any, Optional

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field

import canli_yayin
import kimlik
import p2p_anahtar
import p2p_zarf
from depo import aktif_depo

yonlendirici = APIRouter(prefix="/api/p2p", tags=["p2p"])
KOORDINASYON = ("koordinator", "yonetici")
EN_COK_ZARF = 50
_log = logging.getLogger("quakemind.p2p")

ONCELIKLER = ("kritik", "yuksek", "orta")
IHBAR_TURLERI = ("metin", "ihtiyac")


class AktarIstegi(BaseModel):
    # list[Any]: bicimi bozuk tek oge butun istegi 422 yapmasin; zarf zarf denetlenir.
    zarflar: list[Any] = Field(..., max_length=EN_COK_ZARF)


class CihazIstegi(BaseModel):
    pk: str = Field(..., max_length=200)
    imza: str = Field(..., max_length=200)


class DuyuruIstegi(BaseModel):
    baslik: str = Field(..., min_length=1, max_length=80)
    metin: str = Field(..., min_length=1, max_length=500)
    sureSaat: float = Field(24, gt=0, le=168)
    kutu: Optional[list[float]] = Field(None, min_length=4, max_length=4)


class _Gecici(Exception):
    """Zarf su an islenemedi; araci sonra yeniden denesin."""


# ---- yuk dogrulama ------------------------------------------------------------

def _sayi(y: dict, ad: str, alt: float, ust: float, zorunlu: bool = True) -> Optional[float]:
    v = y.get(ad)
    if v is None:
        if zorunlu:
            raise p2p_zarf.ZarfHatasi("icerik", f"{ad} gerekli")
        return None
    if isinstance(v, bool) or not isinstance(v, (int, float)) or not (alt <= v <= ust):
        raise p2p_zarf.ZarfHatasi("icerik", f"{ad} araligi")
    return float(v)


def _metin(y: dict, ad: str, uzunluk: int) -> Optional[str]:
    v = y.get(ad)
    if v is None:
        return None
    if not isinstance(v, str):
        raise p2p_zarf.ZarfHatasi("icerik", f"{ad} metin olmali")
    v = v.strip()
    if len(v) > uzunluk:
        raise p2p_zarf.ZarfHatasi("icerik", f"{ad} cok uzun")
    return v or None


def _ihtiyaclar(y: dict, izinli) -> Optional[list[str]]:
    v = y.get("ihtiyaclar")
    if v is None:
        return None
    if not isinstance(v, list) or any(i not in izinli for i in v):
        raise p2p_zarf.ZarfHatasi("icerik", "ihtiyaclar")
    return [i for i in izinli if i in set(v)]


def _ortak_ek(z: dict, y: dict, araci: dict, dogrulanmis: bool) -> dict:
    alindi = time.time()
    gecikme = alindi - z["olusma"] / 1000.0
    konum_zamani = _sayi(y, "konumZamani", 0, 1e14, zorunlu=False)
    ek = {
        "konumKaynagi": "gps",
        "p2p": {
            "mid": z["mid"],
            "atlama": p2p_zarf.atlama(z),
            "araci": araci["id"],
            "dogrulanmis": dogrulanmis,
            # Telefonun saati yanlissa gecikme anlamsizdir: yazilmaz.
            "gecikmeSn": round(gecikme) if 0 <= gecikme <= 7 * 86400 else None,
            "olusma": z["olusma"],
            "konumZamani": int(konum_zamani) if konum_zamani is not None else None,
        },
    }
    dogruluk = _sayi(y, "konumDogrulukM", 0, 100000, zorunlu=False)
    if dogruluk is not None:
        ek["konumDogrulukM"] = round(dogruluk)
    return ek


# ---- isleme -------------------------------------------------------------------

def _sahip(kid: str) -> tuple[str, bool]:
    cihaz = aktif_depo().p2p_cihaz(kid)
    if cihaz is not None:
        return cihaz["kullanici_id"], True
    return f"p2p:{kid}", False


def _sos_isle(z: dict, y: dict, araci: dict) -> str:
    from uclar import sozlesme

    lat = _sayi(y, "lat", -90, 90)
    lon = _sayi(y, "lon", -180, 180)
    oncelik = y.get("oncelik", "kritik")
    if oncelik not in ONCELIKLER:
        raise p2p_zarf.ZarfHatasi("icerik", "oncelik")
    kisi = _sayi(y, "kisiSayisi", 1, 500, zorunlu=False)
    sahip, dogrulanmis = _sahip(z["mid"].split(".", 1)[0])
    ek = _ortak_ek(z, y, araci, dogrulanmis)
    if kisi is not None:
        ek["kisiSayisi"] = int(kisi)
    ihtiyaclar = _ihtiyaclar(y, sozlesme.IHTIYACLAR)
    if ihtiyaclar:
        ek["ihtiyaclar"] = ihtiyaclar
    if isinstance(y.get("durumSecildi"), bool):
        ek["durumSecildi"] = y["durumSecildi"]

    import hiz_siniri

    try:
        # Cihaz basina sinir: ayni cihazin SOS seli araci uzerinden de kesilir.
        hiz_siniri.sos_kontrol(sahip, None)
    except HTTPException as e:
        if e.status_code == 429:
            raise _Gecici("hiz siniri") from e
        raise
    from depo.sqlite_surucu import SosTekrari

    try:
        kayit, _ = sozlesme.sos_kaydet(
            lon=lon, lat=lat, oncelik=oncelik, metin=_metin(y, "metin", 500), mahalle=None,
            kullanici_id=sahip, kanal="p2p", ek=ek,
            istemci_anahtari=z["mid"], istek_ozeti=hashlib.sha256(z["sifreli"].encode()).hexdigest(),
        )
    except SosTekrari as t:
        # Ayni zarf iki araciyla ayni anda geldi; ikincisi ilk kaydi gosterir.
        return t.sos_id
    return kayit["id"]


def _ihbar_isle(z: dict, y: dict, araci: dict) -> str:
    from uclar import ihbar as ihbar_uclari

    tur = y.get("tur")
    if tur not in IHBAR_TURLERI:
        raise p2p_zarf.ZarfHatasi("icerik", "ihbar turu: metin | ihtiyac (fotograf P2P ile tasinmaz)")
    lat = _sayi(y, "lat", -90, 90)
    lon = _sayi(y, "lon", -180, 180)
    metin = _metin(y, "metin", 1000)
    sahip, dogrulanmis = _sahip(z["mid"].split(".", 1)[0])
    ek = _ortak_ek(z, y, araci, dogrulanmis)
    if tur == "metin":
        if not metin:
            raise p2p_zarf.ZarfHatasi("icerik", "ihbar metni bos")
        kategori = y.get("bildirilenKategori")
        if kategori is not None and kategori not in ihbar_uclari.BILDIRILEN_KATEGORILER:
            raise p2p_zarf.ZarfHatasi("icerik", "kategori")
        if kategori:
            ek["bildirilenKategori"] = kategori
        # Model incelemesi P2P'de yapilmaz (inceleme istegi telefondan gelir);
        # etiket bunu acikca soyler, model sonucu gibi gorunmez.
        etiket = ihbar_uclari.BILDIRILEN_KATEGORILER.get(kategori, "Model incelemedi (P2P)")
    else:
        ihtiyaclar = _ihtiyaclar(y, ihbar_uclari.IHTIYACLAR)
        if not ihtiyaclar:
            raise p2p_zarf.ZarfHatasi("icerik", "en az bir ihtiyac")
        kisi = _sayi(y, "kisiSayisi", 1, 500, zorunlu=False)
        ek.update(ihtiyaclar=ihtiyaclar, kisiSayisi=int(kisi) if kisi is not None else None)
        etiket = ", ".join(ihbar_uclari.IHTIYAC_ADI[i] for i in ihtiyaclar)

    depo = aktif_depo()
    son = depo.ihbar_listele(baslangic=time.time() - ihbar_uclari.PENCERE_SN, kullanici_id=sahip,
                             sinir=ihbar_uclari.KISI_BASI_SINIR)
    if len(son) >= ihbar_uclari.KISI_BASI_SINIR:
        raise _Gecici("hiz siniri")
    ozet = hashlib.sha256(z["sifreli"].encode()).hexdigest()
    onceki = depo.ihbar_istemci_anahtari(sahip, z["mid"])
    if onceki is not None:
        return onceki["id"]
    kayit = depo.ihbar_ekle(
        ihbar_id=ihbar_uclari.yeni_ihbar_kimligi(), tur=tur, lon=lon, lat=lat, kullanici_id=sahip,
        metin=metin, etiket=etiket, ek=ek, zaman=time.time(), istemci_anahtari=z["mid"], istek_ozeti=ozet,
    )
    ihbar_uclari._yayinla(kayit)
    return kayit["id"]


def zarf_isle(z, araci: dict) -> dict:
    """Tek zarf: dogrula, tekrar mi bak, ac, kaydi yaz. Doner: sonuc sozlugu."""
    mid = z.get("mid") if isinstance(z, dict) else None
    try:
        p2p_zarf.zarf_dogrula(z)
    except p2p_zarf.ZarfHatasi as e:
        return {"mid": mid, "sonuc": "red", "neden": e.neden}

    depo = aktif_depo()
    durum, satir = depo.p2p_zarf_al(z, araci["id"])
    if durum == "tekrar" and satir["durum"] not in ("alindi", "ertelendi"):
        return {"mid": mid, "sonuc": "red" if satir["durum"] == "reddedildi" else "kabul",
                "neden": satir.get("neden"), "tekrar": True}

    ozel = p2p_anahtar.ozel("alici", z["anahtar"])
    if ozel is None:
        # Bu sunucuda o surumun ozel anahtari yok: zarf saklanir, anahtar
        # kurulunca (ya da merkezde) acilir. Araci icin teslim tamamdir.
        depo.p2p_zarf_sonuc(mid, "sifreli", "alici anahtari bu sunucuda yok")
        _log.warning("P2P: %s icin alici anahtari yok (%s)", mid, z["anahtar"])
        return {"mid": mid, "sonuc": "kabul", "neden": "sifreli-saklandi"}
    try:
        yuk = p2p_zarf.sifre_coz(z, ozel)
        kayit_id = _sos_isle(z, yuk, araci) if z["tur"] == "sos" else _ihbar_isle(z, yuk, araci)
    except p2p_zarf.ZarfHatasi as e:
        depo.p2p_zarf_sonuc(mid, "reddedildi", e.neden)
        return {"mid": mid, "sonuc": "red", "neden": e.neden}
    except _Gecici as e:
        depo.p2p_zarf_sonuc(mid, "ertelendi", str(e))
        return {"mid": mid, "sonuc": "tekrar-dene", "neden": str(e)}
    depo.p2p_zarf_sonuc(mid, "islendi", None, kayit_id)
    return {"mid": mid, "sonuc": "kabul", "kayit": kayit_id}


# ---- uclar --------------------------------------------------------------------

@yonlendirici.post("/aktar")
def aktar(istek: AktarIstegi, kul: dict = Depends(kimlik.kullanici)):
    """Araci telefon tasidigi zarflari teslim eder. Her zarfin sonucu ayri;
    bir zarfin hatasi digerlerini bozmaz."""
    import hiz_siniri

    # Araci basina sinir: tek telefon sunucuyu zarf seline bogamasin.
    hiz_siniri.p2p_kontrol(kul["id"])
    return {"sonuclar": [zarf_isle(z, kul) for z in istek.zarflar]}


@yonlendirici.post("/cihaz")
def cihaz_kaydet(istek: CihazIstegi, kul: dict = Depends(kimlik.kullanici)):
    """Cihaz anahtarini bu hesaba baglar. Cihaz `cihaz_kayit_metni`ni imzalar:
    baskasinin anahtarini kendi hesabina baglayamazsin."""
    try:
        pk = p2p_zarf.b64d(istek.pk)
        acik = p2p_zarf.noktadan(pk)
    except p2p_zarf.ZarfHatasi as e:
        raise HTTPException(status_code=422, detail=f"Gecersiz anahtar: {e}") from e
    if not p2p_zarf.imza_dogru(acik, p2p_zarf.cihaz_kayit_metni(kul["id"], istek.pk), istek.imza):
        raise HTTPException(status_code=422, detail="Imza dogrulanamadi.")
    kid = p2p_zarf.kid(pk)
    aktif_depo().p2p_cihaz_kaydet(kid, istek.pk, kul["id"])
    return {"kid": kid, "kullaniciId": kul["id"]}


@yonlendirici.get("/anahtarlar")
def anahtarlar():
    """Proje acik anahtarlari (gizli degil). Uygulama bunlari gomulu tasir;
    bu uc yeni surumu gormek icindir."""
    return p2p_anahtar.acik_anahtarlar()


@yonlendirici.get("/duyurular")
def duyurular(sonra: float = 0, _kul: dict = Depends(kimlik.kullanici)):
    """`sonra`: olusma, ms. Telefon bunlari saklar ve P2P ile yayar."""
    return {"duyurular": aktif_depo().p2p_duyurular(sonra=max(0.0, sonra) / 1000.0)}


def _kisalt(metin: str, sinir: int) -> str:
    metin = metin.strip()
    return metin if len(metin) <= sinir else metin[: sinir - 1].rstrip() + "…"


def duyuru_uret(baslik: str, metin: str, kullanici_id: str, sure_saat: float = 24.0,
                kutu: Optional[list] = None) -> Optional[dict]:
    """Imzali duyuru uretir, saklar, canli akisa yazar. Duyuru anahtari yoksa
    None (cagiran karar verir: P2P ucu 503, bildirim ucu P2P'siz devam eder).
    Konsoldan yayinlanan bildirim de bu yolla telefonlar arasi yayilir."""
    etkin = p2p_anahtar.etkin("duyuru")
    if etkin is None:
        return None
    aid, ozel = etkin
    simdi = int(time.time() * 1000)
    d = p2p_zarf.duyuru_olustur(ozel, aid, _kisalt(baslik, 80), _kisalt(metin, 500),
                                son_ms=simdi + int(sure_saat * 3600 * 1000),
                                kutu=p2p_zarf.mikroderece(kutu), olusma_ms=simdi)
    aktif_depo().p2p_duyuru_ekle(d, kullanici_id)
    canli_yayin.yayinla("duyuru", did=d["did"], baslik=d["baslik"])
    return d


@yonlendirici.post("/duyuru", status_code=201)
def duyuru_yayinla(istek: DuyuruIstegi, kul: dict = Depends(kimlik.rol_gerektir(*KOORDINASYON))):
    if istek.kutu is not None:
        w, s, e, n = istek.kutu
        if not (-180 <= w < e <= 180 and -90 <= s < n <= 90):
            raise HTTPException(status_code=422, detail="kutu: [bati, guney, dogu, kuzey]")
    d = duyuru_uret(istek.baslik, istek.metin, kul["id"], istek.sureSaat, istek.kutu)
    if d is None:
        raise HTTPException(status_code=503, detail="Duyuru anahtari yok: python araclar_p2p_anahtar.py ice <dosya>")
    return d


@yonlendirici.get("/olcum")
def olcum(baslangic: float = 0, _kul: dict = Depends(kimlik.rol_gerektir(*KOORDINASYON))):
    """Teslim olcumu: kac zarf, kac cihaz, kac kopya, atlama dagilimi,
    gecikme yuzdelikleri. `baslangic`: ms (deneyin baslangici)."""
    return aktif_depo().p2p_olcum(baslangic=max(0.0, baslangic) / 1000.0)
