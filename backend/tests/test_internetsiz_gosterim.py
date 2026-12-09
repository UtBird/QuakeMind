"""Internetsiz gosterim (J-193; G-16, G-17, G-18, G-20, G-22, G-23).

Ag korumasi, dis servise bagli uclarin 503'u, hazirlik denetimi, yerel HTTPS
(gercek TLS el sikismasi), konsolun ayni kokenden sunulmasi, SOS tekrar
korumasi ve il paketi. Ozellik matrisi ve karo onbellegi `test_internetsiz.py`'de.
Gecici SQLite; gercek veritabanina dokunulmaz.
"""
import json
import os
import socket
import ssl
import sys
import tempfile
import threading
import time
from pathlib import Path

import pytest

BASE_DIR = Path(__file__).resolve().parent.parent
if str(BASE_DIR) not in sys.path:
    sys.path.insert(0, str(BASE_DIR))

SIFRE = "test-sifresi-123"


@pytest.fixture(scope="module", autouse=True)
def gecici_depo():
    os.environ["QUAKEMIND_SQLITE"] = str(Path(tempfile.mkdtemp(prefix="qm_internetsiz_")) / "t.sqlite3")
    import depo as depo_paketi

    depo_paketi._depo = None
    depo_paketi.depo_ac()
    yield


@pytest.fixture
def kip(monkeypatch):
    """Internetsiz kipi acar; test bitince ag korumasini kaldirir. Karo
    onbellegi bos gecici dizin: gercek onbellekteki karo sonucu degistirmesin."""
    import internetsiz

    monkeypatch.setenv("QUAKEMIND_INTERNETSIZ", "1")
    monkeypatch.setenv("QUAKEMIND_KARO_ONBELLEK", tempfile.mkdtemp(prefix="qm_karo_"))
    monkeypatch.delenv("QUAKEMIND_MERKEZ_URL", raising=False)
    internetsiz.ag_korumasi_kur()
    yield internetsiz
    internetsiz.ag_korumasini_kaldir()


def _jeton(eposta, rol="afetzede"):
    import kimlik
    from depo import aktif_depo

    d = aktif_depo()
    k = kimlik.kullanici_kaydet(eposta, eposta, SIFRE)
    if rol != "afetzede":
        d.rol_ata(k["id"], rol)
    return {"Authorization": f"Bearer {kimlik.erisim_jetonu_uret(d.kullanici_id(k['id']))}"}


def _istemci(*moduller):
    from fastapi import FastAPI
    from fastapi.testclient import TestClient

    u = FastAPI()
    for m in moduller:
        u.include_router(m.yonlendirici)
    return TestClient(u)


# --- ag korumasi ---------------------------------------------------------------

@pytest.mark.parametrize("konak,beklenen", [
    ("localhost", True), ("127.0.0.1", True), ("192.168.137.1", True), ("10.42.0.1", True),
    ("172.20.1.5", True), ("fe80::1%eth0", True), ("::1", True), ("0.0.0.0", True),
    ("DESKTOP-ABC", True), ("quakemind.local", True), (None, True), (b"localhost", True),
    ("huggingface.co", False), ("8.8.8.8", False), ("overpass-api.de", False),
    ("mt1.google.com", False), ("1.1.1.1", False), ("quakemind-api.dehaozcan.online", False),
])
def test_yerel_mi(konak, beklenen):
    import internetsiz

    assert internetsiz.yerel_mi(konak) is beklenen


def test_izinli_ad(monkeypatch):
    import internetsiz

    monkeypatch.setenv("QUAKEMIND_INTERNETSIZ_IZINLI", "sunucu.okul.edu.tr")
    assert internetsiz.yerel_mi("sunucu.okul.edu.tr")
    assert not internetsiz.yerel_mi("baska.okul.edu.tr")


def test_merkez_adresi_engellenmez(monkeypatch):
    """Esitleme internet gelince merkeze gider (esitleme.py); kip bunu kesmez."""
    import internetsiz

    monkeypatch.delenv("QUAKEMIND_INTERNETSIZ_IZINLI", raising=False)
    monkeypatch.setenv("QUAKEMIND_MERKEZ_URL", "https://merkez.quakemind.example:8443/")
    assert internetsiz.yerel_mi("merkez.quakemind.example")
    assert not internetsiz.yerel_mi("huggingface.co")
    monkeypatch.setenv("QUAKEMIND_MERKEZ_URL", "https://1.2.3.4/")
    assert internetsiz.yerel_mi("1.2.3.4")
    assert not internetsiz.yerel_mi("1.2.3.5")


def test_koruma_dis_adresi_hemen_reddeder_ve_sayar(kip):
    t0 = time.perf_counter()
    with pytest.raises(socket.gaierror):
        socket.getaddrinfo("huggingface.co", 443)
    with pytest.raises(socket.gaierror):
        socket.create_connection(("8.8.8.8", 53), timeout=5)
    assert time.perf_counter() - t0 < 0.5  # zaman asimi beklenmez
    assert kip.engellenenler()["huggingface.co"] == 1
    assert kip.engellenenler()["8.8.8.8"] == 1
    # Yerel adres cozulur.
    assert socket.getaddrinfo("127.0.0.1", 80)


def test_ham_soket_ve_gethostbyname_de_korunur(kip, monkeypatch):
    """G-6: ad cozmeden IP'ye baglanan kod ve gethostbyname de engellenir."""
    with pytest.raises(socket.gaierror):
        socket.gethostbyname("huggingface.co")
    with pytest.raises(socket.gaierror):
        socket.gethostbyname_ex("overpass-api.de")
    s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    try:
        t0 = time.perf_counter()
        with pytest.raises(ConnectionRefusedError):
            s.connect(("1.1.1.1", 443))
        assert s.connect_ex(("9.9.9.9", 53)) != 0
        assert time.perf_counter() - t0 < 0.5
    finally:
        s.close()
    assert kip.engellenenler()["1.1.1.1"] == 1 and kip.engellenenler()["9.9.9.9"] == 1
    # Yerel baglanti etkilenmez: dinleyen bir yerel sokete baglanilir.
    dinleyen = socket.socket()
    dinleyen.bind(("127.0.0.1", 0))
    dinleyen.listen(1)
    with socket.create_connection(dinleyen.getsockname(), timeout=2):
        pass
    dinleyen.close()


def test_izinli_merkezin_cozulen_ipsine_baglanilir(kip, monkeypatch):
    """Merkez adi internetteki bir IP'ye cozulur; o IP'ye baglanti engellenmez."""
    monkeypatch.setenv("QUAKEMIND_MERKEZ_URL", "https://merkez.ornek.com")
    monkeypatch.setattr(kip, "_ozgun_getaddrinfo",
                        lambda *a, **k: [(socket.AF_INET, socket.SOCK_STREAM, 6, "", ("93.184.216.34", 443))])
    assert socket.getaddrinfo("merkez.ornek.com", 443)
    s = socket.socket()
    assert kip._dis_ip_mi(s, ("93.184.216.34", 443)) is False
    assert kip._dis_ip_mi(s, ("93.184.216.35", 443)) is True
    s.close()


def test_requests_dis_istek_hemen_hata_verir(kip):
    import requests

    t0 = time.perf_counter()
    with pytest.raises(requests.exceptions.ConnectionError):
        requests.get("https://overpass-api.de/api/status", timeout=20)
    assert time.perf_counter() - t0 < 1.0


def test_kip_kapaliyken_koruma_kurulmaz(monkeypatch):
    import internetsiz

    monkeypatch.setenv("QUAKEMIND_INTERNETSIZ", "0")
    internetsiz.ag_korumasi_kur()
    assert socket.getaddrinfo is internetsiz._ozgun_getaddrinfo
    assert socket.socket.connect is internetsiz._ozgun_connect
    internetsiz.dis_servis_gerekli("osrm")  # firlatmaz


def test_kipi_uygula_ag_korumasini_kurar(monkeypatch, tmp_path):
    import internetsiz

    for d in ("HF_HUB_OFFLINE", "TRANSFORMERS_OFFLINE", "HF_DATASETS_OFFLINE", "QUAKEMIND_OFFLINE_ONLY"):
        monkeypatch.delenv(d, raising=False)
    monkeypatch.setenv("QUAKEMIND_INTERNETSIZ", "1")
    # Onceki calismanin sayac dosyasi acilista silinir (sayac "bu acilistan beri").
    (tmp_path / "999999.json").write_text('{"surec":"api","pid":999999,"engellenen":{"x.com":1}}')
    monkeypatch.setenv("QUAKEMIND_ENGEL_DIZINI", str(tmp_path))
    try:
        assert internetsiz.kipi_uygula() is True
        assert os.environ["HF_HUB_OFFLINE"] == "1"
        assert os.environ["TRANSFORMERS_OFFLINE"] == "1"
        assert socket.getaddrinfo is not internetsiz._ozgun_getaddrinfo
        assert not (tmp_path / "999999.json").exists()
    finally:
        internetsiz.ag_korumasini_kaldir()


def test_engel_sayaci_iscileri_de_sayar(kip, monkeypatch, tmp_path):
    """S-4: isci surecinin engelledigi adres de hazirlik ekranina gelir."""
    import json as _json

    monkeypatch.setenv("QUAKEMIND_ENGEL_DIZINI", str(tmp_path))
    with pytest.raises(socket.gaierror):
        socket.getaddrinfo("huggingface.co", 443)
    assert (tmp_path / f"{os.getpid()}.json").exists()
    # Baska bir surec (uydu iscisi) dosyasini yazmis olsun.
    (tmp_path / "4242.json").write_text(_json.dumps(
        {"surec": "uydu-iscisi", "pid": 4242, "engellenen": {"huggingface.co": 2, "overpass-api.de": 1}}))
    assert kip.engellenenler() == {"huggingface.co": 1}
    assert kip.engellenenler(tum=True) == {"huggingface.co": 3, "overpass-api.de": 1}
    from uclar import baglanti

    c = _istemci(baglanti)
    v = c.get("/api/internetsiz/hazirlik", headers=_jeton("koord-s4@t.local", "koordinator")).json()
    assert v["engellenenDisIstek"] == {"huggingface.co": 3, "overpass-api.de": 1}
    assert {d["surec"] for d in v["engellenenSurecler"]} == {"api", "uydu-iscisi"}


# --- dis servise bagli uclar ----------------------------------------------------

def test_dis_servis_uclari_503_doner(kip):
    from uclar import goruntu, hasar_analiz, risk, yerler

    c = _istemci(goruntu, yerler, hasar_analiz, risk)
    saha = _jeton("saha-cd@t.local", "saha")
    koord = _jeton("koord-cd@t.local", "koordinator")
    istekler = [
        ("get", "/api/goruntu/karo/17/1/1", {"params": {"kaynak": "google"}, "headers": saha}),
        ("post", "/api/afetzede/sokak-rotasi", {"json": {"baslangicLat": 36.2, "baslangicLon": 36.16,
                                                          "hedefLat": 36.21, "hedefLon": 36.17}, "headers": saha}),
        ("get", "/api/road_damage/wayback_versions", {"headers": saha}),
        ("get", "/api/road_damage/wayback_goruntuler", {"params": {"latitude": 36.2, "longitude": 36.16}, "headers": saha}),
        ("get", "/api/road_damage/oam_search", {"params": {"latitude": 36.2, "longitude": 36.16}, "headers": saha}),
        ("post", "/api/risk/refresh_live_data", {"headers": koord}),
    ]
    for yontem, yol, ayar in istekler:
        y = getattr(c, yontem)(yol, **ayar)
        assert y.status_code == 503, (yol, y.status_code, y.text)
        assert y.headers.get("X-QuakeMind-Internetsiz") == "1"
        assert "İnternetsiz kip" in y.json()["detail"]
    assert kip.engellenenler() == {}  # hicbiri disari cikmaya calismadi


def test_onbellekte_olmayan_goruntu_indirilmez(kip, tmp_path, monkeypatch):
    from apps.road_damage.utils import fetcher

    monkeypatch.setattr(fetcher, "GORUNTU_ONBELLEGI", tmp_path)
    t0 = time.perf_counter()
    img, sinir = fetcher.fetch_satellite_area(36.19, 36.14, bbox=(36.14, 36.19, 36.145, 36.195),
                                             zoom_level=17, provider="custom",
                                             custom_url="https://tiles.example.org/{z}/{x}/{y}.png")
    assert img is None and sinir is None
    assert time.perf_counter() - t0 < 1.0
    assert kip.engellenenler() == {}  # indirme denenmedi bile


def test_onbellekteki_goruntu_internetsiz_kullanilir(kip, tmp_path, monkeypatch):
    from PIL import Image

    from apps.road_damage.utils import fetcher

    monkeypatch.setattr(fetcher, "GORUNTU_ONBELLEGI", tmp_path)
    url = "https://tiles.example.org/{z}/{x}/{y}.png"
    bbox = (36.14, 36.19, 36.145, 36.195)
    # Onbellek yolunu fetcher'in kendi hesabiyla bul ve bir goruntu koy.
    yazilan = {}
    gercek = fetcher._onbellek_yolu

    def kaydet(kaynak, z, x0, x1, y0, y1):
        yol = gercek(kaynak, z, x0, x1, y0, y1)
        yazilan.setdefault("yol", yol)
        return yol

    monkeypatch.setattr(fetcher, "_onbellek_yolu", kaydet)
    fetcher.fetch_satellite_area(36.19, 36.14, bbox=bbox, zoom_level=17, provider="custom", custom_url=url)
    Image.new("RGB", (512, 512), (40, 80, 120)).save(yazilan["yol"])
    img, sinir = fetcher.fetch_satellite_area(36.19, 36.14, bbox=bbox, zoom_level=17, provider="custom", custom_url=url)
    assert img is not None and img.size == (512, 512)


def test_altlik_internetsiz_indirmez(kip):
    from uclar import altlik

    assert altlik._al("olmayan-bolge.json.gz") is None
    assert kip.engellenenler() == {}


# --- hazirlik ve durum uclari --------------------------------------------------

def test_hazirlik_denetimi_bicimi():
    import internetsiz_hazirlik as hz

    kalemler = hz.denetle()
    adlar = {k["ad"] for k in kalemler}
    for ad in ("Uydu hasar modeli", "Kamera modelleri", "Metin modeli", "Risk modeli", "Harita altlığı",
               "Yerel OSM yol verisi", "AFAD toplanma alanları", "Konsol paketi", "Yerel HTTPS sertifikası"):
        assert ad in adlar
    assert all(k["durum"] in ("var", "uyari", "eksik") for k in kalemler)
    assert all(k["cozum"] for k in kalemler if k["durum"] == "eksik")
    ozet = hz.ozet(kalemler)
    assert sum(ozet.values()) == len(kalemler)


def test_hazirlik_betigi_cikis_kodu(capsys):
    import araclar_internetsiz_hazirla as betik
    import internetsiz_hazirlik as hz

    kod = betik.main(["--json"])
    cikti = json.loads(capsys.readouterr().out)
    assert kod == (1 if cikti["ozet"]["eksik"] else 0)
    assert len(cikti["kalemler"]) == len(hz.denetle())


def test_hazirlik_ucu_koordinasyona_acik(kip):
    from uclar import baglanti

    c = _istemci(baglanti)
    assert c.get("/api/internetsiz/hazirlik", headers=_jeton("afz-cd@t.local")).status_code == 403
    assert c.get("/api/internetsiz/hazirlik", headers=_jeton("saha2-cd@t.local", "saha")).status_code == 403
    y = c.get("/api/internetsiz/hazirlik", headers=_jeton("yon-cd@t.local", "yonetici"))
    assert y.status_code == 200
    v = y.json()
    assert v["kip"] is True and v["kalemler"] and set(v["ozet"]) == {"var", "uyari", "eksik"}
    assert isinstance(v["engellenenDisIstek"], dict)


# --- yerel HTTPS ---------------------------------------------------------------

@pytest.fixture
def tls_dizini(tmp_path, monkeypatch):
    import yerel_tls

    for ad, dosya in (("TLS_DIZINI", tmp_path), ("CA_SERTIFIKA", tmp_path / "yerel_ca.crt"),
                      ("CA_ANAHTAR", tmp_path / "yerel_ca.key"), ("SUNUCU_SERTIFIKA", tmp_path / "sunucu.crt"),
                      ("SUNUCU_ANAHTAR", tmp_path / "sunucu.key")):
        monkeypatch.setattr(yerel_tls, ad, dosya)
    return yerel_tls


def test_sertifika_uretimi(tls_dizini):
    yt = tls_dizini
    assert yt.durum()["hazir"] is False
    assert yt.ca_uret() is True
    assert yt.ca_uret() is False  # var olan CA korunur
    adlar = yt.sunucu_uret(["laptop.local"], ["192.168.137.1"])
    assert {"localhost", "quakemind.local", "laptop.local", "127.0.0.1", "192.168.137.1"} <= set(adlar)
    d = yt.durum()
    assert d["hazir"] and "192.168.137.1" in d["adlar"]
    assert len(d["caParmakIzi"].split(":")) == 32
    # Sunucu yeniden uretilince CA (parmak izi) degismez: telefon QR'i yeniden okutmaz.
    yt.sunucu_uret([], ["10.42.0.1"])
    assert yt.durum()["caParmakIzi"] == d["caParmakIzi"]
    if os.name != "nt":
        assert (yt.CA_ANAHTAR.stat().st_mode & 0o077) == 0


def test_tls_ayari_sertifikasiz_hata_verir(tls_dizini, monkeypatch):
    monkeypatch.setenv("QUAKEMIND_TLS", "1")
    with pytest.raises(FileNotFoundError):
        tls_dizini.uvicorn_ayarlari()
    monkeypatch.setenv("QUAKEMIND_TLS", "0")
    assert tls_dizini.uvicorn_ayarlari() is None


def test_gercek_tls_el_sikismasi(tls_dizini, monkeypatch):
    """Uretilen sertifikayla uvicorn HTTPS acar; yalniz yerel CA'ya guvenen
    istemci baglanir, CA'yi tanimayan reddedilir."""
    import uvicorn
    from fastapi import FastAPI

    yt = tls_dizini
    yt.ca_uret()
    yt.sunucu_uret([], [])
    monkeypatch.setenv("QUAKEMIND_TLS", "1")
    ayar = yt.uvicorn_ayarlari()

    u = FastAPI()

    @u.get("/api/hazir")
    def _h():
        return {"hazir": True}

    s = socket.socket()
    s.bind(("127.0.0.1", 0))
    port = s.getsockname()[1]
    s.close()
    sunucu = uvicorn.Server(uvicorn.Config(u, host="127.0.0.1", port=port, log_level="error", **ayar))
    t = threading.Thread(target=sunucu.run, daemon=True)
    t.start()
    try:
        for _ in range(100):
            if sunucu.started:
                break
            time.sleep(0.05)
        import httpx

        baglam = ssl.create_default_context(cafile=str(yt.CA_SERTIFIKA))
        y = httpx.get(f"https://localhost:{port}/api/hazir", verify=baglam, timeout=5)
        assert y.json() == {"hazir": True}
        with pytest.raises(httpx.ConnectError):
            httpx.get(f"https://localhost:{port}/api/hazir", verify=ssl.create_default_context(), timeout=5)
    finally:
        sunucu.should_exit = True
        t.join(timeout=5)


def _yaprak_imzala(yt, adlar=(), ipler=(), ca=None, ca_anahtar=None):
    """CA ile, yerel_tls'in denetimini ATLAYARAK yaprak sertifika imzalar: anahtari
    sizmis bir CA'nin yapabilecegini taklit eder. Doner: (sertifika PEM, anahtar PEM)."""
    import datetime as dt
    import ipaddress

    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.x509.oid import NameOID

    ca = ca or x509.load_pem_x509_certificate(yt.CA_SERTIFIKA.read_bytes())
    ca_anahtar = ca_anahtar or serialization.load_pem_private_key(yt.CA_ANAHTAR.read_bytes(), password=None)
    anahtar = ec.generate_private_key(ec.SECP256R1())
    simdi = dt.datetime.now(dt.timezone.utc)
    san = [x509.DNSName(a) for a in adlar] + [x509.IPAddress(ipaddress.ip_address(i)) for i in ipler]
    sertifika = (
        x509.CertificateBuilder()
        .subject_name(x509.Name([x509.NameAttribute(NameOID.ORGANIZATION_NAME, yt.KURUM),
                                 x509.NameAttribute(NameOID.COMMON_NAME, (list(adlar) or ["x"])[0])]))
        .issuer_name(ca.subject).public_key(anahtar.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(simdi - dt.timedelta(minutes=5)).not_valid_after(simdi + dt.timedelta(days=1))
        .add_extension(x509.SubjectAlternativeName(san), critical=False)
        .add_extension(x509.BasicConstraints(ca=False, path_length=None), critical=True)
        .sign(ca_anahtar, hashes.SHA256())
    )
    return (sertifika.public_bytes(serialization.Encoding.PEM),
            anahtar.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                                  serialization.NoEncryption()))


def _el_sikis(tmp_path, ca_pem: Path, sertifika: bytes, anahtar: bytes, sunucu_adi: str) -> None:
    """Yerel bir TLS sunucusuyla el sikisir; dogrulama hatasini oldugu gibi firlatir."""
    sp, ap = tmp_path / f"{sunucu_adi}.crt", tmp_path / f"{sunucu_adi}.key"
    sp.write_bytes(sertifika)
    ap.write_bytes(anahtar)
    sunucu_baglami = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    sunucu_baglami.load_cert_chain(sp, ap)
    dinleyici = socket.create_server(("127.0.0.1", 0))
    port = dinleyici.getsockname()[1]

    def kabul():
        try:
            baglanti, _ = dinleyici.accept()
            with sunucu_baglami.wrap_socket(baglanti, server_side=True):
                pass
        except (ssl.SSLError, OSError):
            pass

    t = threading.Thread(target=kabul, daemon=True)
    t.start()
    try:
        istemci = ssl.create_default_context(cafile=str(ca_pem))
        with socket.create_connection(("127.0.0.1", port), timeout=5) as ham:
            with istemci.wrap_socket(ham, server_hostname=sunucu_adi):
                pass
    finally:
        dinleyici.close()
        t.join(timeout=5)


def test_ca_ad_kisiti_tasir_ve_disaridaki_adi_uretmez(tls_dizini):
    from cryptography import x509

    yt = tls_dizini
    yt.ca_uret()
    uzanti = x509.load_pem_x509_certificate(yt.CA_SERTIFIKA.read_bytes()).extensions.get_extension_for_class(
        x509.NameConstraints)
    assert uzanti.critical
    izinli = {str(a.value) for a in uzanti.value.permitted_subtrees}
    assert {"localhost", "local", "192.168.0.0/16", "10.0.0.0/8"} <= izinli
    for adlar, ipler in ((["banka.com.tr"], []), ([], ["8.8.8.8"]), (["DESKTOP-ABC"], [])):
        with pytest.raises(ValueError):
            yt.sunucu_uret(adlar, ipler)
    yt.sunucu_uret(["laptop.local", "ev.lan"], ["192.168.137.1", "10.42.0.1"])
    assert yt.durum()["adKisiti"] is True


def test_ad_kisiti_tls_dogrulamasinda_uygulanir(tls_dizini, tmp_path):
    """Anahtar sizsa bile CA genel bir ad icin gecerli sertifika uretemez:
    istemci (OpenSSL) zincir dogrulamasinda kisiti uygular."""
    yt = tls_dizini
    yt.ca_uret()
    sertifika, anahtar = _yaprak_imzala(yt, adlar=["laptop.local"])
    _el_sikis(tmp_path, yt.CA_SERTIFIKA, sertifika, anahtar, "laptop.local")  # izinli: gecer
    sertifika, anahtar = _yaprak_imzala(yt, adlar=["example.com"])
    with pytest.raises(ssl.SSLCertVerificationError):
        _el_sikis(tmp_path, yt.CA_SERTIFIKA, sertifika, anahtar, "example.com")


def test_kisitsiz_eski_ca_uyari_verir(tls_dizini, monkeypatch):
    import datetime as dt

    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.x509.oid import NameOID

    import internetsiz_hazirlik as hz

    yt = tls_dizini
    anahtar = ec.generate_private_key(ec.SECP256R1())
    ad = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "eski CA")])
    simdi = dt.datetime.now(dt.timezone.utc)
    ca = (x509.CertificateBuilder().subject_name(ad).issuer_name(ad).public_key(anahtar.public_key())
          .serial_number(1).not_valid_before(simdi).not_valid_after(simdi + dt.timedelta(days=30))
          .add_extension(x509.BasicConstraints(ca=True, path_length=0), critical=True)
          .sign(anahtar, hashes.SHA256()))
    yt.TLS_DIZINI.mkdir(parents=True, exist_ok=True)
    yt.CA_SERTIFIKA.write_bytes(ca.public_bytes(serialization.Encoding.PEM))
    yt.CA_ANAHTAR.write_bytes(anahtar.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                                                    serialization.NoEncryption()))
    yt.sunucu_uret([], ["192.168.137.1"])
    assert yt.durum()["adKisiti"] is False
    kalem = hz._tls()
    assert kalem["durum"] == "uyari" and "--yeni-ca" in kalem["cozum"]


# --- G-1: CA yalniz sunucu kimligi verir -------------------------------------------

def _amacli_yaprak(yt, eku_oid, san=None, kurum=None):
    """CA anahtariyla (yerel_tls'i atlayarak) belirli amacli yaprak imzalar."""
    import datetime as dt

    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.x509.oid import NameOID

    ca = x509.load_pem_x509_certificate(yt.CA_SERTIFIKA.read_bytes())
    ca_anahtar = serialization.load_pem_private_key(yt.CA_ANAHTAR.read_bytes(), password=None)
    anahtar = ec.generate_private_key(ec.SECP256R1())
    simdi = dt.datetime.now(dt.timezone.utc)
    b = (x509.CertificateBuilder()
         .subject_name(x509.Name(([x509.NameAttribute(NameOID.ORGANIZATION_NAME, kurum)] if kurum else [])
                                 + [x509.NameAttribute(NameOID.COMMON_NAME, "Ornek Yazilim A.S.")]))
         .issuer_name(ca.subject).public_key(anahtar.public_key()).serial_number(x509.random_serial_number())
         .not_valid_before(simdi - dt.timedelta(minutes=5)).not_valid_after(simdi + dt.timedelta(days=1))
         .add_extension(x509.KeyUsage(True, False, False, False, False, False, False, False, False), critical=True)
         .add_extension(x509.ExtendedKeyUsage([eku_oid]), critical=False))
    if san:
        b = b.add_extension(x509.SubjectAlternativeName(san), critical=False)
    return b.sign(ca_anahtar, hashes.SHA256()).public_bytes(serialization.Encoding.PEM)


def test_ca_yalniz_sunucu_amacli(tls_dizini):
    from cryptography import x509
    from cryptography.x509.oid import ExtendedKeyUsageOID

    yt = tls_dizini
    yt.ca_uret()
    yt.sunucu_uret([], ["192.168.137.1"])
    eku = x509.load_pem_x509_certificate(yt.CA_SERTIFIKA.read_bytes()).extensions.get_extension_for_class(
        x509.ExtendedKeyUsage).value
    assert list(eku) == [ExtendedKeyUsageOID.SERVER_AUTH]
    assert yt.durum()["amacKisiti"] is True


@pytest.mark.skipif(__import__("shutil").which("openssl") is None, reason="openssl komutu yok")
def test_ca_kod_imzalama_ve_eposta_sertifikasi_gecmez(tls_dizini, tmp_path):
    """G-1'in olcumu: anahtar sizsa bile bu CA ile imzalanan kod imzalama ve
    e-posta sertifikasi OpenSSL dogrulamasindan gecmez; sunucu sertifikasi gecer."""
    import subprocess

    from cryptography import x509
    from cryptography.x509.oid import ExtendedKeyUsageOID

    yt = tls_dizini
    yt.ca_uret()

    def dogrula(pem: bytes, amac: str) -> bool:
        yol = tmp_path / f"{amac}.crt"
        yol.write_bytes(pem)
        r = subprocess.run(["openssl", "verify", "-CAfile", str(yt.CA_SERTIFIKA), "-purpose", amac, str(yol)],
                           capture_output=True, text=True)
        return r.returncode == 0 and ": OK" in r.stdout

    kod = _amacli_yaprak(yt, ExtendedKeyUsageOID.CODE_SIGNING)
    eposta = _amacli_yaprak(yt, ExtendedKeyUsageOID.EMAIL_PROTECTION, [x509.RFC822Name("destek@banka.com.tr")])
    # Sahip adi kurum altinda olsa bile gercek e-posta adresi gecmez.
    eposta_kurum = _amacli_yaprak(yt, ExtendedKeyUsageOID.EMAIL_PROTECTION,
                                  [x509.RFC822Name("destek@banka.com.tr")], kurum=yt.KURUM)
    istemci = _amacli_yaprak(yt, ExtendedKeyUsageOID.CLIENT_AUTH, kurum=yt.KURUM)
    sunucu = _amacli_yaprak(yt, ExtendedKeyUsageOID.SERVER_AUTH, [x509.DNSName("laptop.local")], kurum=yt.KURUM)
    assert not dogrula(kod, "codesign")          # dizin adi kisiti
    assert not dogrula(eposta, "smimesign")      # EKU + e-posta kisiti
    assert not dogrula(eposta_kurum, "smimesign")
    assert not dogrula(istemci, "sslclient")     # EKU
    assert dogrula(sunucu, "sslserver")


def test_amac_kisitsiz_ca_uyari_verir(tls_dizini, monkeypatch):
    """29 Kasim - 8 Aralik arasi uretilen CA: ad kisiti var, amac kisiti yok."""
    import internetsiz_hazirlik as hz

    yt = tls_dizini
    yt.ca_uret()
    yt.sunucu_uret([], ["192.168.137.1"])
    monkeypatch.setattr(yt, "amac_kisiti", lambda _ca: False)
    assert yt.durum()["amacKisiti"] is False
    kalem = hz._tls()
    assert kalem["durum"] == "uyari" and "--yeni-ca" in kalem["cozum"]


# --- S-1: butun yerel IP'ler -----------------------------------------------------

def test_yerel_ag_butun_arayuzler_etkin_nokta_once(monkeypatch):
    import yerel_ag

    monkeypatch.setattr(yerel_ag, "_psutil_adresleri",
                        lambda: ["192.168.1.5", "169.254.3.3", "192.168.137.1", "8.8.8.8", "127.0.0.1", "100.64.0.2"])
    monkeypatch.setattr(yerel_ag, "_yedek_adresler", lambda: ["192.168.1.5", "10.42.0.1"])
    assert yerel_ag.yerel_ipler() == ["10.42.0.1", "192.168.137.1", "192.168.1.5", "169.254.3.3"]


def test_otomatik_sertifika_etkin_nokta_ipsini_icerir(tls_dizini, monkeypatch, capsys):
    """S-1: laptop hem ev Wi-Fi'ina (192.168.1.5) hem etkin noktaya
    (192.168.137.1) bagliyken ikisi de sertifikaya girer."""
    import araclar_yerel_sertifika
    import yerel_ag

    import internetsiz_hazirlik as hz

    monkeypatch.setattr(yerel_ag, "yerel_ipler", lambda: ["192.168.137.1", "192.168.1.5"])
    monkeypatch.setattr(yerel_ag, "mdns_adi", lambda: "laptop-1.local")
    assert araclar_yerel_sertifika.main(["--otomatik"]) == 0
    adlar = tls_dizini.durum()["adlar"]
    assert "192.168.137.1" in adlar and "192.168.1.5" in adlar
    assert "laptop-1.local" in adlar  # N-5: bilgisayarin .local adi
    assert hz._tls()["durum"] == "var"
    # Yeni bir arayuz acilirsa hazirlik bunu soyler.
    monkeypatch.setattr(yerel_ag, "yerel_ipler", lambda: ["192.168.137.1", "192.168.1.5", "10.42.0.1"])
    kalem = hz._tls()
    assert kalem["durum"] == "uyari" and "10.42.0.1" in kalem["ayrinti"] and "--otomatik" in kalem["cozum"]


def test_mdns_adi_dns_etiketine_uyar(monkeypatch):
    import yerel_ag

    for ad, beklenen in (("LAPTOP-AB12", "laptop-ab12.local"), ("Furkan'ın PC", None), ("localhost", None),
                         ("saha1.ev.lan", "saha1.local"), ("-kotu", None)):
        monkeypatch.setattr(yerel_ag.socket, "gethostname", lambda ad=ad: ad)
        assert yerel_ag.mdns_adi() == beklenen, ad


def test_qr_adi_dort_adres_icinde_tasir(tls_dizini, monkeypatch):
    """N-5: cok IP'li makinede de .local adi QR'den dusmez; IP'ler once gelir."""
    import json as _json

    import yerel_ag
    from uclar import baglanti

    ipler = ["192.168.137.1", "192.168.1.5", "10.0.0.7", "172.16.0.9", "192.168.56.1"]
    monkeypatch.setattr(yerel_ag, "yerel_ipler", lambda: ipler)
    monkeypatch.setattr(yerel_ag, "mdns_adi", lambda: "laptop-1.local")
    tls_dizini.ca_uret()
    tls_dizini.sunucu_uret(["laptop-1.local"], ipler)
    monkeypatch.setenv("QUAKEMIND_TLS", "1")
    c = _istemci(baglanti)
    v = c.get("/api/baglanti", headers=_jeton("koord-mdns@t.local", "koordinator")).json()
    qr = _json.loads(v["qr"])["adresler"]
    assert qr == ["https://192.168.137.1:8443/", "https://192.168.1.5:8443/", "https://10.0.0.7:8443/",
                  "https://laptop-1.local:8443/"]
    assert any(a["kaynak"].startswith("bilgisayar adı") and a["sertifikadaVar"] for a in v["adresler"])


def test_baglanti_bilgisi(tls_dizini, monkeypatch):
    from uclar import baglanti

    c = _istemci(baglanti)
    koord = _jeton("koord-bg@t.local", "koordinator")
    assert c.get("/api/baglanti", headers=_jeton("afz-bg@t.local")).status_code == 403

    # HTTP: uyari var, QR'de CA yok.
    monkeypatch.setenv("QUAKEMIND_TLS", "0")
    monkeypatch.setenv("QUAKEMIND_YEREL_ADRES", "http://192.168.137.1:8000")
    v = c.get("/api/baglanti", headers=koord).json()
    assert v["https"] is False and any("HTTPS kapalı" in u for u in v["uyarilar"])
    qr = json.loads(v["qr"])
    assert qr["tur"] == "quakemind-sunucu" and qr["ca"] is None
    assert "http://192.168.137.1:8000/" in qr["adresler"]

    # HTTPS: CA parmak izi QR'de; sertifikada olmayan IP QR'e girmez.
    yt = tls_dizini
    yt.ca_uret()
    yt.sunucu_uret([], ["192.168.137.1"])
    monkeypatch.setenv("QUAKEMIND_TLS", "1")
    monkeypatch.setenv("QUAKEMIND_YEREL_ADRES", "https://192.168.137.1:8443")
    monkeypatch.setattr(baglanti, "_yerel_ipler", lambda: ["192.168.137.1", "10.0.0.7"])
    v = c.get("/api/baglanti", headers=koord).json()
    qr = json.loads(v["qr"])
    assert qr["ca"] == yt.durum()["caParmakIzi"] == v["caParmakIzi"]
    assert "https://192.168.137.1:8443/" in qr["adresler"]
    assert "https://10.0.0.7:8443/" not in qr["adresler"]
    durumlar = {a["adres"]: a["sertifikadaVar"] for a in v["adresler"] if a["kaynak"] == "ağ arayüzü"}
    assert durumlar == {"https://192.168.137.1:8443/": True, "https://10.0.0.7:8443/": False}
    assert "jeton" not in v["qr"].lower() and "sifre" not in v["qr"].lower()


def test_yerel_ipler_internetsiz_calisir(kip):
    from uclar import baglanti

    ipler = baglanti._yerel_ipler()
    assert all(not i.startswith("127.") for i in ipler)
    assert kip.engellenenler() == {}


# --- konsolun ayni kokenden sunulmasi ----------------------------------------------

def test_konsol_sunucusu(tmp_path):
    from fastapi import FastAPI
    from fastapi.testclient import TestClient

    import konsol_sunucusu

    (tmp_path / "assets").mkdir()
    (tmp_path / "index.html").write_text("<html>konsol</html>", encoding="utf-8")
    (tmp_path / "assets" / "giris-abc123.js").write_text("console.log(1)", encoding="utf-8")
    (tmp_path.parent / "gizli.txt").write_text("gizli", encoding="utf-8")

    u = FastAPI()

    @u.get("/api/hazir")
    def _h():
        return {"hazir": True}

    u.add_middleware(konsol_sunucusu.KonsolSunucusu, dist=tmp_path)
    c = TestClient(u)
    assert c.get("/api/hazir").json() == {"hazir": True}
    assert c.get("/api/olmayan").status_code == 404  # /api konsola dusmez
    for yol in ("/", "/hesap", "/ekip/gorev"):
        y = c.get(yol)
        assert y.status_code == 200 and "konsol" in y.text and y.headers["cache-control"] == "no-cache"
    y = c.get("/assets/giris-abc123.js")
    assert y.status_code == 200 and "immutable" in y.headers["cache-control"]
    assert c.get("/assets/eski-parca.js").status_code == 404
    assert "gizli" not in c.get("/../gizli.txt").text
    assert "gizli" not in c.get("/%2e%2e/gizli.txt").text


def test_konsol_paketi_yoksa_acik_hata(tmp_path):
    from fastapi import FastAPI
    from fastapi.testclient import TestClient

    import konsol_sunucusu

    u = FastAPI()
    u.add_middleware(konsol_sunucusu.KonsolSunucusu, dist=tmp_path / "yok")
    y = TestClient(u).get("/")
    assert y.status_code == 503 and "npm run build" in y.text


# --- SOS tekrar korumasi --------------------------------------------------------

def _sos_istemci():
    import hiz_siniri  # noqa: F401  (sozlesme ice aktarir)
    from uclar import sozlesme

    return _istemci(sozlesme)


def test_sos_ayni_anahtar_yeni_cagri_acmaz():
    from depo import aktif_depo

    c = _sos_istemci()
    j = _jeton("sos-tekrar@t.local")
    govde = {"lon": 36.16, "lat": 36.2, "oncelik": "kritik", "kanal": "android", "konumKaynagi": "gps"}
    bas = {**j, "Idempotency-Key": "qm-sos-0001-aaaa"}
    y1 = c.post("/api/sos", json=govde, headers=bas)
    assert y1.status_code == 201, y1.text
    sos_id = y1.json()["id"]
    y2 = c.post("/api/sos", json=govde, headers=bas)
    assert y2.status_code == 200 and y2.json()["id"] == sos_id and y2.json()["tekrar"] is True

    # Cagri kapandiktan sonra gelen gecikmis tekrar yeni cagri ACMAZ.
    aktif_depo().sos_kapat(sos_id)
    y3 = c.post("/api/sos", json=govde, headers=bas)
    assert y3.status_code == 200 and y3.json()["id"] == sos_id and y3.json()["tekrar"] is True
    assert y3.json()["durum"] == "kapandi"
    kayitlar = c.get("/api/sos", headers=j).json()
    assert [k["id"] for k in kayitlar] == [sos_id]

    # Ayni anahtar baska icerikle: 409.
    y4 = c.post("/api/sos", json={**govde, "lat": 36.3}, headers=bas)
    assert y4.status_code == 409
    # Yeni anahtar: yeni cagri.
    y5 = c.post("/api/sos", json=govde, headers={**j, "Idempotency-Key": "qm-sos-0002-bbbb"})
    assert y5.status_code == 201 and y5.json()["id"] != sos_id


def test_sos_anahtar_bicimi_ve_anahtarsiz_davranis():
    c = _sos_istemci()
    j = _jeton("sos-bicim@t.local")
    govde = {"lon": 36.16, "lat": 36.2, "oncelik": "kritik"}
    assert c.post("/api/sos", json=govde, headers={**j, "Idempotency-Key": "kisa"}).status_code == 422
    assert c.post("/api/sos", json=govde, headers={**j, "Idempotency-Key": "bosluk var 123"}).status_code == 422
    # Anahtarsiz eski davranis: acik cagri guncellenir (200), yeni satir acilmaz.
    assert c.post("/api/sos", json=govde, headers=j).status_code == 201
    y = c.post("/api/sos", json=govde, headers=j)
    assert y.status_code == 200 and y.json().get("guncellendi") is True


def test_sos_tekrari_hiz_sinirina_sayilmaz(monkeypatch):
    import hiz_siniri

    c = _sos_istemci()
    j = _jeton("sos-hiz@t.local")
    govde = {"lon": 36.16, "lat": 36.2, "oncelik": "orta"}
    bas = {**j, "Idempotency-Key": "qm-sos-hiz-0001"}
    assert c.post("/api/sos", json=govde, headers=bas).status_code == 201
    sayac = []
    monkeypatch.setattr(hiz_siniri, "sos_kontrol", lambda *a, **k: sayac.append(a))
    for _ in range(5):
        assert c.post("/api/sos", json=govde, headers=bas).status_code == 200
    assert sayac == []


def test_sos_eszamanli_tekrar_tek_kayit():
    """Ayni anahtarla ayni anda gelen istekler (depoda kilit) tek anahtar satiri yazar."""
    from depo import aktif_depo
    from depo.sqlite_surucu import SosTekrari

    import kimlik

    d = aktif_depo()
    kid = kimlik.kullanici_kaydet("sos-eszaman@t.local", "sos-eszaman@t.local", SIFRE)["id"]
    sonuclar, hatalar = [], []

    def gonder():
        try:
            sonuclar.append(d.sos_ac_ya_da_guncelle(lon=36.1, lat=36.2, oncelik="kritik", kullanici_id=kid,
                                                    istemci_anahtari="es-zaman-0001", istek_ozeti="ozet"))
        except SosTekrari as t:
            hatalar.append(t)

    ipler = [threading.Thread(target=gonder) for _ in range(8)]
    for t in ipler:
        t.start()
    for t in ipler:
        t.join()
    assert len(sonuclar) == 1 and len(hatalar) == 7
    assert {t.sos_id for t in hatalar} == {sonuclar[0][0]["id"]}


# --- il paketi -------------------------------------------------------------------

def test_il_paketi():
    from uclar import il_paketi, yerler

    c = _istemci(il_paketi, yerler)
    j = _jeton("il-paketi@t.local")
    iller = c.get("/api/il-paketi/iller", headers=j).json()["iller"]
    kodlar = {i["kod"]: i for i in iller}
    assert len(iller) >= 80 and "hatay" in kodlar and "kahramanmaras" in kodlar
    assert kodlar["hatay"]["ad"] == "Hatay"

    p = c.get("/api/il-paketi/hatay", headers=j).json()
    assert p["il"] == "Hatay" and p["toplanma"] and len(p["toplanma"]) == kodlar["hatay"]["toplanmaSayisi"]
    w, s, e, n = p["kutu"]
    assert all(w <= t["lon"] <= e and s <= t["lat"] <= n for t in p["toplanma"])
    assert p["surum"] == c.get("/api/il-paketi/hatay", headers=j).json()["surum"]
    assert "Kayıttır" in p["uyari"]

    # Kimlik /api/yakin-yerler ile ayni: ayni yer ayni id.
    ilk = p["toplanma"][0]
    yakin = c.get("/api/yakin-yerler", params={"lat": ilk["lat"], "lon": ilk["lon"], "yaricapKm": 0.2, "sinir": 30},
                  headers=j).json()["yerler"]["toplanma"]
    assert ilk["id"] in {y["id"] for y in yakin}

    assert c.get("/api/il-paketi/atlantis", headers=j).status_code == 404
    assert c.get("/api/il-paketi/hatay").status_code == 401

    # S-14: surum ETag'dir; degismeyen paket yeniden inmez. uretildi kaynak verinin tarihidir.
    y = c.get("/api/il-paketi/hatay", headers=j)
    assert y.headers["etag"] == f'"{p["surum"]}"'
    y304 = c.get("/api/il-paketi/hatay", headers={**j, "If-None-Match": y.headers["etag"]})
    assert y304.status_code == 304 and y304.content == b""
    assert c.get("/api/il-paketi/hatay", headers={**j, "If-None-Match": '"eski"'}).status_code == 200
    assert p["uretildi"] == il_paketi._kaynak_zamani() < time.time() * 1000
    # Hizmet, en yakin toplanma alaninin iline atanir: komsu ilin hastanesi girmez.
    agac, kodlar_dizisi = il_paketi._il_agaci()
    import numpy as np

    for h in p["hizmetler"]:
        _, i = agac.query([h["lon"] * np.cos(np.radians(h["lat"])), h["lat"]])
        assert kodlar_dizisi[i] == "hatay"


def test_sos_tekrar_anahtarlari_budanir():
    """S-11: 30 gunden eski tekrar anahtari silinir, yenisi kalir."""
    from depo import aktif_depo

    d = aktif_depo()
    with d._yazma():
        d._baglanti.execute("INSERT INTO sos_istemci_anahtarlari VALUES ('k1','eski-anahtar-1','o','s1',?)",
                            (time.time() - 40 * 86400,))
        d._baglanti.execute("INSERT INTO sos_istemci_anahtarlari VALUES ('k1','yeni-anahtar-1','o','s2',?)",
                            (time.time(),))
        d._baglanti.commit()
    assert d.sos_istemci_anahtarlarini_buda() >= 1
    assert d.sos_istemci_anahtari("k1", "eski-anahtar-1") is None
    assert d.sos_istemci_anahtari("k1", "yeni-anahtar-1") is not None


def test_saat_geri_kaymissa_hazirlik_eksik_der(monkeypatch):
    """O-5: laptop saati en yeni kayittan gerideyse 'eksik'."""
    import internetsiz_hazirlik as ih
    from depo import aktif_depo

    d = aktif_depo()
    d.sos_ekle(lon=36.16, lat=36.2, oncelik="orta")
    assert ih._saat()["durum"] == "var"
    gercek = time.time
    monkeypatch.setattr(ih.time, "time", lambda: gercek() - 3600)
    k = ih._saat()
    assert k["durum"] == "eksik" and "geride" in k["ayrinti"]


def test_hazirlik_hesaplari_sayar(monkeypatch):
    """S-13: koordinasyon hesabi yoksa eksik, saha yoksa uyari."""
    import internetsiz_hazirlik as ih
    from depo import aktif_depo

    d = aktif_depo()
    monkeypatch.setattr(d, "etkin_rol_sayilari", lambda: {"afetzede": 3})
    assert ih._hesaplar()["durum"] == "eksik"
    monkeypatch.setattr(d, "etkin_rol_sayilari", lambda: {"koordinator": 1})
    assert ih._hesaplar()["durum"] == "uyari"
    monkeypatch.setattr(d, "etkin_rol_sayilari", lambda: {"yonetici": 1, "saha": 2})
    assert ih._hesaplar()["durum"] == "var"
    monkeypatch.undo()
    assert set(d.etkin_rol_sayilari()) <= {"afetzede", "saha", "koordinator", "yonetici"}
