"""P2P zarfi ve uclari (mobile/docs/P2P_SOZLESMESI.md).

Zarf kurallari (imza, sifre, bicim), sabit test vektoru (Android ayni
vektoru kendi testinde dogrular), /api/p2p uclari: tekrar ayirma, sahiplik,
hiz siniri, alici anahtari olmayan sunucu, ihbar, duyuru, olcum.
Gecici SQLite ve gecici anahtar dizini; gercek veriye dokunulmaz.
"""
import json
import os
import sys
import tempfile
import time
from pathlib import Path

import pytest

BASE_DIR = Path(__file__).resolve().parent.parent
if str(BASE_DIR) not in sys.path:
    sys.path.insert(0, str(BASE_DIR))

import p2p_zarf as pz  # noqa: E402

VEKTOR = json.loads((BASE_DIR / "tests" / "veri" / "p2p_vektor.json").read_text(encoding="utf-8"))
SIFRE = "test-sifresi-123"


def _ozel(hex_):
    from cryptography.hazmat.primitives.asymmetric import ec

    return ec.derive_private_key(int(hex_, 16), ec.SECP256R1())


# --- zarf kurallari -----------------------------------------------------------

def test_sabit_vektor():
    """Android ayni dosyayi (tests/veri/p2p_vektor.json) kendi testinde dogrular."""
    z = VEKTOR["zarf"]
    pz.zarf_dogrula(z)
    assert pz.imza_metni(z).decode("utf-8") == VEKTOR["imzaMetni"]
    assert z["mid"].split(".")[0] == VEKTOR["kid"] == pz.kid(pz.b64d(VEKTOR["cihazAcik"]))
    assert pz.sifre_coz(z, _ozel(VEKTOR["ozelAnahtarHex"]["alici"])) == VEKTOR["yuk"]
    d = VEKTOR["duyuru"]
    assert pz.duyuru_imza_metni(d).decode("utf-8") == VEKTOR["duyuruImzaMetni"]
    assert pz.duyuru_dogru(d, pz.noktadan(pz.b64d(VEKTOR["duyuruAcik"])))


def _yeni_zarf(alici_acik, aid="test-1", tur="sos", yuk=None, sira=1, cihaz=None, ilk_ttl=8, olusma_ms=None):
    cihaz = cihaz or pz.anahtar_uret()
    yuk = yuk or {"lat": 36.2, "lon": 36.16, "oncelik": "kritik"}
    return cihaz, pz.zarf_olustur(cihaz, sira, tur, yuk, alici_acik, aid, ilk_ttl=ilk_ttl, olusma_ms=olusma_ms)


def test_araci_ttl_azaltir_imza_bozulmaz():
    alici = pz.anahtar_uret()
    _, z = _yeni_zarf(alici.public_key())
    z["ttl"] -= 3
    pz.zarf_dogrula(z)
    assert pz.atlama(z) == 3


@pytest.mark.parametrize("bozma,neden", [
    (lambda z: z.update(sifreli=z["sifreli"][:-2] + "AA"), "imza"),
    (lambda z: z.update(olusma=z["olusma"] + 1), "imza"),
    (lambda z: z.update(ttl=z["ilkTtl"] + 1), "bicim"),
    (lambda z: z.update(mid="A" * 22 + ".1"), "bicim"),
    (lambda z: z.update(v=2), "surum"),
    (lambda z: z.update(tur="fotograf"), "bicim"),
    (lambda z: z.pop("imza"), "bicim"),
    (lambda z: z.update(sifreli="A" * 5000), "bicim"),
    (lambda z: z.update(pk="BAAA"), "bicim"),
])
def test_bozuk_zarf_reddedilir(bozma, neden):
    alici = pz.anahtar_uret()
    _, z = _yeni_zarf(alici.public_key())
    bozma(z)
    with pytest.raises(pz.ZarfHatasi) as e:
        pz.zarf_dogrula(z)
    assert e.value.neden == neden


def test_sifreli_govde_baska_zarfa_tasinamaz():
    """AAD = mid: gecerli bir govde baska mid ile acilamaz."""
    alici = pz.anahtar_uret()
    _, z1 = _yeni_zarf(alici.public_key(), sira=1)
    _, z2 = _yeni_zarf(alici.public_key(), sira=2)
    karisik = {**z2, "epk": z1["epk"], "nonce": z1["nonce"], "sifreli": z1["sifreli"]}
    with pytest.raises(pz.ZarfHatasi) as e:
        pz.sifre_coz(karisik, alici)
    assert e.value.neden == "sifre"


def test_yanlis_alici_acamaz():
    _, z = _yeni_zarf(pz.anahtar_uret().public_key())
    with pytest.raises(pz.ZarfHatasi):
        pz.sifre_coz(z, pz.anahtar_uret())


# --- uclar ---------------------------------------------------------------------

@pytest.fixture()
def ortam(monkeypatch, tmp_path):
    monkeypatch.setenv("QUAKEMIND_SQLITE", str(Path(tempfile.mkdtemp(prefix="qm_p2p_")) / "t.sqlite3"))
    monkeypatch.setenv("QUAKEMIND_P2P_DIZINI", str(tmp_path / "p2p"))
    import depo as depo_paketi
    import p2p_anahtar

    depo_paketi._depo = None
    depo_paketi.depo_ac()
    aid = p2p_anahtar.uret("alici", "test-1")
    p2p_anahtar.uret("duyuru", "test-d1")

    from fastapi import FastAPI
    from fastapi.testclient import TestClient

    from uclar import p2p, sozlesme

    u = FastAPI()
    u.include_router(p2p.yonlendirici)
    u.include_router(sozlesme.yonlendirici)
    c = TestClient(u)
    alici = p2p_anahtar.ozel("alici", aid)
    yield c, alici.public_key()
    depo_paketi._depo = None


def _jeton(eposta, rol="afetzede"):
    import kimlik
    from depo import aktif_depo

    d = aktif_depo()
    k = kimlik.kullanici_kaydet(eposta, eposta, SIFRE)
    if rol != "afetzede":
        d.rol_ata(k["id"], rol)
    return {"Authorization": f"Bearer {kimlik.erisim_jetonu_uret(d.kullanici_id(k['id']))}"}, k["id"]


def test_ayni_zarfi_iki_araci_getirir_tek_sos(ortam):
    c, alici = ortam
    from depo import aktif_depo

    h1, araci1 = _jeton("araci1@t.local")
    h2, _ = _jeton("araci2@t.local")
    _, z = _yeni_zarf(alici, yuk={"lat": 36.2, "lon": 36.16, "oncelik": "kritik", "metin": "enkaz", "kisiSayisi": 2},
                      olusma_ms=int(time.time() * 1000) - 90_000)
    z["ttl"] = 6
    y1 = c.post("/api/p2p/aktar", json={"zarflar": [z]}, headers=h1).json()["sonuclar"][0]
    z2 = {**z, "ttl": 7}
    y2 = c.post("/api/p2p/aktar", json={"zarflar": [z2]}, headers=h2).json()["sonuclar"][0]
    assert y1["sonuc"] == "kabul" and y1["kayit"]
    assert y2["sonuc"] == "kabul" and y2["tekrar"] is True

    d = aktif_depo()
    sos = d.sos_bul(y1["kayit"])
    assert sos["kanal"] == "p2p" and sos["kullanici_id"].startswith("p2p:")
    ek = json.loads(sos["ek"]) if isinstance(sos["ek"], str) else sos["ek"]
    assert ek["p2p"]["dogrulanmis"] is False and ek["p2p"]["araci"] == araci1
    assert ek["p2p"]["atlama"] == 2 and 80 <= ek["p2p"]["gecikmeSn"] <= 200 and ek["kisiSayisi"] == 2
    satir = d.p2p_zarf(z["mid"])
    # atlama ilk teslimdeki (2): sonraki kisa yollu kopya kaydi degistirmez, olcum de ayni sayiyi verir.
    assert satir["kopya"] == 2 and satir["atlama"] == 2 and satir["durum"] == "islendi"
    # Koordinasyon listesinde tek kayit.
    hk, _ = _jeton("koord@t.local", "koordinator")
    liste = [s for s in c.get("/api/sos", headers=hk).json() if s["id"] == y1["kayit"]]
    assert len(liste) == 1


def test_kayitli_cihazin_sos_u_hesabina_yazilir(ortam):
    c, alici = ortam
    from depo import aktif_depo

    h, kul_id = _jeton("sahip@t.local")
    cihaz = pz.anahtar_uret()
    pk = pz.b64e(pz.nokta(cihaz.public_key()))
    # Baskasinin anahtarini (imzasiz) baglayamaz.
    yanlis = pz.imzala(pz.anahtar_uret(), pz.cihaz_kayit_metni(kul_id, pk))
    assert c.post("/api/p2p/cihaz", json={"pk": pk, "imza": yanlis}, headers=h).status_code == 422
    imza = pz.imzala(cihaz, pz.cihaz_kayit_metni(kul_id, pk))
    assert c.post("/api/p2p/cihaz", json={"pk": pk, "imza": imza}, headers=h).json()["kullaniciId"] == kul_id

    ha, _ = _jeton("araci3@t.local")
    _, z = _yeni_zarf(alici, cihaz=cihaz)
    s = c.post("/api/p2p/aktar", json={"zarflar": [z]}, headers=ha).json()["sonuclar"][0]
    sos = aktif_depo().sos_bul(s["kayit"])
    ek = json.loads(sos["ek"]) if isinstance(sos["ek"], str) else sos["ek"]
    assert sos["kullanici_id"] == kul_id and ek["p2p"]["dogrulanmis"] is True
    # Sahibi kendi listesinde gorur.
    assert any(x["id"] == s["kayit"] for x in c.get("/api/sos", headers=h).json())


def test_bozuk_zarf_digerlerini_bozmaz(ortam):
    c, alici = ortam
    h, _ = _jeton("araci4@t.local")
    _, iyi = _yeni_zarf(alici)
    _, kotu = _yeni_zarf(alici)
    kotu["olusma"] += 5
    _, icerik_kotu = _yeni_zarf(alici, yuk={"lat": 999, "lon": 36.16})
    sonuclar = c.post("/api/p2p/aktar", json={"zarflar": [kotu, iyi, icerik_kotu, "metin"]}, headers=h).json()["sonuclar"]
    assert [s["sonuc"] for s in sonuclar] == ["red", "kabul", "red", "red"]
    assert sonuclar[0]["neden"] == "imza" and sonuclar[2]["neden"] == "icerik"
    # Reddedilen zarf yeniden gelirse yine red; yeni kayit acilmaz.
    assert c.post("/api/p2p/aktar", json={"zarflar": [icerik_kotu]}, headers=h).json()["sonuclar"][0]["sonuc"] == "red"


def test_oturumsuz_aktarim_yok(ortam):
    c, alici = ortam
    _, z = _yeni_zarf(alici)
    assert c.post("/api/p2p/aktar", json={"zarflar": [z]}).status_code == 401


def test_alici_anahtari_yoksa_sifreli_saklanir_sonra_islenir(ortam, monkeypatch):
    c, alici = ortam
    import p2p_anahtar
    from depo import aktif_depo

    h, _ = _jeton("araci5@t.local")
    yeni_id = "20991231-ffff"
    _, z = _yeni_zarf(alici, aid=yeni_id)  # bu sunucuda olmayan anahtar kimligi
    s = c.post("/api/p2p/aktar", json={"zarflar": [z]}, headers=h).json()["sonuclar"][0]
    assert s["sonuc"] == "kabul" and s["neden"] == "sifreli-saklandi"
    assert aktif_depo().p2p_zarf(z["mid"])["durum"] == "sifreli"
    assert [b["id"] for b in aktif_depo().p2p_bekleyen_zarflar()] == [z["mid"]]


def test_hiz_siniri_tekrar_dene_sonra_islenir(ortam, monkeypatch):
    c, alici = ortam
    import hiz_siniri

    monkeypatch.setattr(hiz_siniri, "SOS_HESAP_SINIRI", 2)
    h, _ = _jeton("araci6@t.local")
    cihaz = pz.anahtar_uret()
    zarflar = [_yeni_zarf(alici, cihaz=cihaz, sira=i)[1] for i in range(1, 4)]
    sonuclar = c.post("/api/p2p/aktar", json={"zarflar": zarflar}, headers=h).json()["sonuclar"]
    assert [s["sonuc"] for s in sonuclar] == ["kabul", "kabul", "tekrar-dene"]
    monkeypatch.setattr(hiz_siniri, "SOS_HESAP_SINIRI", 100)
    s = c.post("/api/p2p/aktar", json={"zarflar": [zarflar[2]]}, headers=h).json()["sonuclar"][0]
    assert s["sonuc"] == "kabul" and s.get("kayit")


def test_ihbar_ihtiyac_ve_metin(ortam):
    c, alici = ortam
    from depo import aktif_depo

    h, _ = _jeton("araci7@t.local")
    cihaz = pz.anahtar_uret()
    _, ihtiyac = _yeni_zarf(alici, cihaz=cihaz, sira=1, tur="ihbar",
                            yuk={"tur": "ihtiyac", "lat": 36.2, "lon": 36.16, "ihtiyaclar": ["su", "gida"], "kisiSayisi": 4})
    _, metin = _yeni_zarf(alici, cihaz=cihaz, sira=2, tur="ihbar",
                          yuk={"tur": "metin", "lat": 36.2, "lon": 36.16, "metin": "Okulun arkasinda bina coktu"})
    _, foto = _yeni_zarf(alici, cihaz=cihaz, sira=3, tur="ihbar",
                         yuk={"tur": "fotograf", "lat": 36.2, "lon": 36.16})
    s = c.post("/api/p2p/aktar", json={"zarflar": [ihtiyac, metin, foto]}, headers=h).json()["sonuclar"]
    assert [x["sonuc"] for x in s] == ["kabul", "kabul", "red"]
    d = aktif_depo()
    i1, i2 = d.ihbar_bul(s[0]["kayit"]), d.ihbar_bul(s[1]["kayit"])
    assert i1["tur"] == "ihtiyac" and "Su" in i1["etiket"]
    assert i2["tur"] == "metin" and i2["etiket"] == "Model incelemedi (P2P)"


def test_duyuru(ortam):
    c, _ = ortam
    hk, _ = _jeton("koord-d@t.local", "koordinator")
    ha, _ = _jeton("afz-d@t.local")
    govde = {"baslik": "Su dağıtımı", "metin": "Parkta 14:00", "sureSaat": 2, "kutu": [36.0, 36.1, 36.3, 36.3]}
    assert c.post("/api/p2p/duyuru", json=govde, headers=ha).status_code == 403
    d = c.post("/api/p2p/duyuru", json=govde, headers=hk).json()
    assert d["kutu"] == [36000000, 36100000, 36300000, 36300000]
    acik = {k["id"]: k["acik"] for k in c.get("/api/p2p/anahtarlar").json()["duyuru"]}
    assert pz.duyuru_dogru(d, pz.noktadan(pz.b64d(acik[d["anahtar"]])))
    liste = c.get("/api/p2p/duyurular", headers=ha).json()["duyurular"]
    assert [x["did"] for x in liste] == [d["did"]]
    assert c.get("/api/p2p/duyurular", params={"sonra": d["olusma"]}, headers=ha).json()["duyurular"] == []
    # Degistirilmis duyuru dogrulanmaz.
    assert not pz.duyuru_dogru({**d, "metin": "Parkta 15:00"}, pz.noktadan(pz.b64d(acik[d["anahtar"]])))


def test_konsol_bildirimi_p2p_duyurusu_olur(ortam, monkeypatch):
    """Konsoldan yayinlanan bildirim imzali duyuru olarak da uretilir;
    duyuru anahtari yoksa bildirim yine yayinlanir."""
    c, _ = ortam
    from uclar import bildirim

    c.app.include_router(bildirim.yonlendirici)
    hk, _ = _jeton("koord-b@t.local", "koordinator")
    ha, _ = _jeton("afz-b@t.local")
    y = c.post("/api/bildirimler", json={"baslik": "Artçı sarsıntı", "metin": "Binalara girmeyin. " * 40,
                                         "onem": "acil"}, headers=hk)
    assert y.status_code == 201 and y.json()["p2pDuyuru"] is True
    d = c.get("/api/p2p/duyurular", headers=ha).json()["duyurular"][-1]
    assert d["baslik"] == "ACİL: Artçı sarsıntı" and len(d["metin"]) <= 500 and d["metin"].endswith("…")
    acik = {k["id"]: k["acik"] for k in c.get("/api/p2p/anahtarlar").json()["duyuru"]}
    assert pz.duyuru_dogru(d, pz.noktadan(pz.b64d(acik[d["anahtar"]])))

    import p2p_anahtar

    monkeypatch.setattr(p2p_anahtar, "etkin", lambda tur: None)
    y = c.post("/api/bildirimler", json={"baslik": "Su dağıtımı", "metin": "Parkta 14:00", "onem": "bilgi"},
               headers=hk)
    assert y.status_code == 201 and y.json()["p2pDuyuru"] is False


def test_anahtarlar_gizli_bilgi_vermez(ortam):
    c, _ = ortam
    v = c.get("/api/p2p/anahtarlar").json()
    metin = json.dumps(v)
    assert set(v) == {"alici", "duyuru"} and "PRIVATE" not in metin and "BEGIN" not in metin


def test_olcum(ortam):
    c, alici = ortam
    h, _ = _jeton("araci8@t.local")
    hk, _ = _jeton("koord-o@t.local", "koordinator")
    simdi = int(time.time() * 1000)
    zarflar = []
    for i, (gecikme_sn, atlama) in enumerate([(10, 1), (20, 1), (30, 2), (40, 3)]):
        _, z = _yeni_zarf(alici, olusma_ms=simdi - gecikme_sn * 1000)
        z["ttl"] = z["ilkTtl"] - atlama
        zarflar.append(z)
    _, saati_bozuk = _yeni_zarf(alici, olusma_ms=simdi + 3_600_000)  # telefon saati ileride
    c.post("/api/p2p/aktar", json={"zarflar": zarflar + [saati_bozuk]}, headers=h)
    assert c.get("/api/p2p/olcum", headers=h).status_code == 403
    o = c.get("/api/p2p/olcum", params={"baslangic": simdi - 60_000}, headers=hk).json()
    assert o["zarf"] == 5 and o["cihaz"] == 5 and o["durumlar"]["islendi"] == 5
    assert o["atlama"] == {"0": 1, "1": 2, "2": 1, "3": 1}
    assert o["gecikmeSn"]["olculen"] == 4 and 15 <= o["gecikmeSn"]["p50"] <= 35


def test_benzetim_araci_uctan_uca(monkeypatch, tmp_path):
    """araclar_p2p_simulasyon: kopyalar sunucuda tek kayda iner, hepsi kabul."""
    import argparse

    import araclar_p2p_simulasyon as sim
    import depo as depo_paketi

    monkeypatch.setenv("QUAKEMIND_SQLITE", str(tmp_path / "sim.sqlite3"))
    monkeypatch.setenv("QUAKEMIND_P2P_DIZINI", str(tmp_path / "p2p"))
    a = argparse.Namespace(telefon=20, sos=5, ihbar=2, tur=80, alan=300.0, menzil=40.0, ap_menzil=80.0,
                           adim=30.0, ttl=8, tohum=3, lat=36.2021, lon=36.1612)
    try:
        sonuc = sim.calistir(a, sim.YerelSunucu())
    finally:
        depo_paketi._depo = None
    assert sonuc["uretilen"] == 7 and sonuc["teslimEdilen"] >= 1
    assert set(sonuc["sunucuSonuclari"]) == {"kabul:-"}
    olcum = sonuc["sunucuOlcumu"]
    assert olcum["zarf"] == sonuc["teslimEdilen"] == olcum["durumlar"]["islendi"]
    assert olcum["kopya"] == sonuc["aktarilanZarf"] >= olcum["zarf"]
