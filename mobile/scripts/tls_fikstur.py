"""Android ParmakIziGuveni testi için sertifika fikstürü. Gerçek yerel_tls ile üretilir."""
import datetime as dt, importlib, ipaddress, json, os, sys, tempfile
from pathlib import Path
hedef = Path(sys.argv[1]); hedef.mkdir(parents=True, exist_ok=True)
sys.path.insert(0, sys.argv[2])

def yukle(dizin):
    os.environ["QUAKEMIND_TLS_DIZINI"] = dizin
    import yerel_tls
    return importlib.reload(yerel_tls)

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.x509.oid import NameOID, ExtendedKeyUsageOID

cikti = {}
with tempfile.TemporaryDirectory() as a, tempfile.TemporaryDirectory() as b:
    ta = yukle(a); ta.ca_uret(); ta.sunucu_uret(ipler=["192.168.137.1", "10.0.2.2"])
    (hedef / "zincir_a.pem").write_bytes(ta.SUNUCU_SERTIFIKA.read_bytes())
    cikti["a"] = ta.parmak_izi(ta.CA_SERTIFIKA.read_bytes())
    ca_a = x509.load_pem_x509_certificate(ta.CA_SERTIFIKA.read_bytes())
    ca_a_key = serialization.load_pem_private_key(ta.CA_ANAHTAR.read_bytes(), password=None)
    # A'nın CA'sıyla, ad kısıtının DIŞINDA (8.8.8.8) imzalanmış sunucu: istemci reddetmeli.
    k = ec.generate_private_key(ec.SECP256R1()); simdi = dt.datetime.now(dt.timezone.utc)
    dis = (x509.CertificateBuilder()
           .subject_name(x509.Name([x509.NameAttribute(NameOID.ORGANIZATION_NAME, ta.KURUM), x509.NameAttribute(NameOID.COMMON_NAME, "8.8.8.8")]))
           .issuer_name(ca_a.subject).public_key(k.public_key()).serial_number(x509.random_serial_number())
           .not_valid_before(simdi - dt.timedelta(minutes=5)).not_valid_after(simdi + dt.timedelta(days=397))
           .add_extension(x509.SubjectAlternativeName([x509.IPAddress(ipaddress.ip_address("8.8.8.8"))]), critical=False)
           .add_extension(x509.BasicConstraints(ca=False, path_length=None), critical=True)
           .add_extension(x509.ExtendedKeyUsage([ExtendedKeyUsageOID.SERVER_AUTH]), critical=False)
           .sign(ca_a_key, hashes.SHA256()))
    (hedef / "zincir_disari.pem").write_bytes(dis.public_bytes(serialization.Encoding.PEM) + ca_a.public_bytes(serialization.Encoding.PEM))
    tb = yukle(b); tb.ca_uret(); tb.sunucu_uret(ipler=["192.168.137.1"])
    cikti["b"] = tb.parmak_izi(tb.CA_SERTIFIKA.read_bytes())
    sunucu_b = x509.load_pem_x509_certificates(tb.SUNUCU_SERTIFIKA.read_bytes())[0]
    # B'nin sunucusu + A'nın CA'sı: parmak izi A'yı bulur ama imza tutmaz.
    (hedef / "zincir_karisik.pem").write_bytes(sunucu_b.public_bytes(serialization.Encoding.PEM) + ca_a.public_bytes(serialization.Encoding.PEM))
(hedef / "parmak_izleri.json").write_text(json.dumps(cikti, indent=1))
print("ok", sorted(p.name for p in hedef.iterdir()))
