"""araclar_yedek.py (O-6): sunucu calisirken tutarli yedek, dondurme, geri yukleme."""
import sqlite3
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))


def test_calisan_veritabanindan_yedek_ve_geri_yukleme(tmp_path, monkeypatch):
    import araclar_yedek as y
    from depo import SqliteDepo

    vt = tmp_path / "canli" / "quakemind.sqlite3"
    vt.parent.mkdir()
    monkeypatch.setenv("QUAKEMIND_SQLITE", str(vt))
    d = SqliteDepo(str(vt))  # "sunucu" acik: yazma baglantisi WAL kipinde
    for _ in range(3):
        d.sos_ekle(lon=36.16, lat=36.2, oncelik="kritik")
    usb = tmp_path / "usb #1"  # URI'de ozel karakter
    ilk = y.yedekle(usb, tut=2)
    assert ilk["sosSayisi"] == 3 and Path(ilk["yedek"]).exists()

    # Yedekten sonra yazilan kayit sonraki yedege girer; en yeni 2 yedek kalir.
    d.sos_ekle(lon=36.16, lat=36.2, oncelik="orta")
    time.sleep(0.01)
    y.yedekle(usb, tut=2)
    time.sleep(0.01)
    son = y.yedekle(usb, tut=2)
    assert son["sosSayisi"] == 4 and son["silinenEski"] == 1
    assert len([p for p in usb.iterdir() if y._AD.match(p.name)]) == 2
    assert not list(usb.glob("*.yaziliyor"))

    # Geri yukleme: eski dosya kenara alinir, silinmez.
    d.sos_ekle(lon=36.16, lat=36.2, oncelik="orta")
    d._baglanti.close()
    assert not Path(ilk["yedek"]).exists()  # dondurmeyle silindi
    sonuc = y.geri_yukle(Path(son["yedek"]))
    assert Path(sonuc["kenaraAlinan"]).exists()
    b = sqlite3.connect(str(vt))
    assert b.execute("SELECT COUNT(*) FROM sos_cagrilari").fetchone()[0] == 4
    b.close()


def test_bozuk_yedek_geri_yuklenmez(tmp_path):
    import araclar_yedek as y
    import pytest

    bozuk = tmp_path / "quakemind-20261209-140512-345.sqlite3"
    bozuk.write_bytes(b"SQLite format 3\x00" + b"\x00" * 200)
    with pytest.raises((RuntimeError, sqlite3.DatabaseError)):
        y.geri_yukle(bozuk, hedef=tmp_path / "hedef.sqlite3")
    assert not (tmp_path / "hedef.sqlite3").exists()


def test_yedek_veritabaniyla_ayni_klasore_alinmaz(tmp_path, monkeypatch):
    import araclar_yedek as y
    import pytest

    monkeypatch.setenv("QUAKEMIND_SQLITE", str(tmp_path / "quakemind.sqlite3"))
    with pytest.raises(SystemExit):
        y.main([str(tmp_path)])
