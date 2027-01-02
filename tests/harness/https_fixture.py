"""Private CA for the dedicated factor replay. Nothing is added to a global trust store."""
from datetime import datetime, timedelta, timezone
from ipaddress import ip_address
from pathlib import Path
import shutil
import socket
import subprocess

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization as ser
from cryptography.hazmat.primitives.asymmetric import ec, rsa

from forge import HOST, read, require, wait


SERVER_NAME = "mc.wa.example.test"


def connect(context, port):
    # Keep the socket on loopback while checking a real wildcard SAN, without changing desktop DNS.
    sock = socket.create_connection((HOST, port), timeout=15)
    return context.wrap_socket(sock, server_hostname=SERVER_NAME)


def issue(name, key, parent=None, ca=False, *, san=None, lifetime=timedelta(hours=1)):
    subject = x509.Name([x509.NameAttribute(x509.NameOID.COMMON_NAME, name)])
    issuer, signer = (parent[0].subject, parent[1]) if parent else (subject, key)
    now = datetime.now(timezone.utc)
    cert = (x509.CertificateBuilder().subject_name(subject).issuer_name(issuer)
            .public_key(key.public_key()).serial_number(x509.random_serial_number())
            .not_valid_before(now - timedelta(minutes=5)).not_valid_after(now + (timedelta(days=365) if ca else lifetime))
            .add_extension(x509.BasicConstraints(ca, None), critical=True)
            .add_extension(x509.SubjectKeyIdentifier.from_public_key(key.public_key()), critical=False)
            .add_extension(x509.AuthorityKeyIdentifier.from_issuer_public_key(signer.public_key()), critical=False)
            .add_extension(x509.KeyUsage(digital_signature=True, content_commitment=False, key_encipherment=False,
                                         data_encipherment=False, key_agreement=False, key_cert_sign=ca, crl_sign=ca,
                                         encipher_only=False, decipher_only=False), critical=True))
    if not ca:
        cert = cert.add_extension(x509.SubjectAlternativeName([san or x509.DNSName("*.wa.example.test")]), critical=False)
        cert = cert.add_extension(x509.ExtendedKeyUsage([x509.ExtendedKeyUsageOID.SERVER_AUTH]), critical=False)
    return cert.sign(signer, hashes.SHA256()), key


def loopback_certificate(root, *, lifetime=timedelta(hours=1)):
    """One local issuer trusted only by the child game. Preserve public roots for mod dependencies."""
    issuer = issue("Scratch UI fixture", ec.generate_private_key(ec.SECP256R1()), ca=True)
    cert = root / "issuer.pem"
    cert.write_bytes(issuer[0].public_bytes(ser.Encoding.PEM))
    keytool = Path(shutil.which("keytool")).resolve(strict=True)
    trust = root / "client-cacerts"
    shutil.copyfile(keytool.parents[1] / "lib/security/cacerts", trust)
    subprocess.run([keytool, "-importcert", "-noprompt", "-alias", "wa-ui-fixture", "-file", cert,
                    "-keystore", trust, "-storepass", "changeit"], check=True, timeout=15)
    leaf, key = issue(HOST, ec.generate_private_key(ec.SECP256R1()), issuer,
                      san=x509.IPAddress(ip_address(HOST)), lifetime=lifetime)

    def provision(server):
        directory = server.db.parent.parent / "https"
        directory.mkdir(mode=0o700)
        (directory / "fullchain.pem").write_bytes(leaf.public_bytes(ser.Encoding.PEM)
                                                  + issuer[0].public_bytes(ser.Encoding.PEM))
        (directory / "privkey.pem").write_bytes(key.private_bytes(
            ser.Encoding.PEM, ser.PrivateFormat.PKCS8, ser.NoEncryption()))

    return trust, provision


def install(server, context):
    directory = server.db.parent.parent / "https"
    directory.mkdir(mode=0o700)
    root = issue("Fixture root", ec.generate_private_key(ec.SECP256R1()), ca=True)
    intermediate = issue("Fixture issuer", ec.generate_private_key(ec.SECP256R1()), root, ca=True)
    context.load_verify_locations(cadata=root[0].public_bytes(ser.Encoding.DER))

    def provision(key, version):
        leaf, _ = issue("Fixture server", key, intermediate)
        files = directory / version
        files.mkdir(mode=0o700)
        (files / "fullchain.pem").write_bytes(leaf.public_bytes(ser.Encoding.PEM)
                                               + intermediate[0].public_bytes(ser.Encoding.PEM))
        (files / "privkey.pem").write_bytes(key.private_bytes(
            ser.Encoding.PEM, ser.PrivateFormat.PKCS8, ser.NoEncryption()))
        return leaf.public_bytes(ser.Encoding.DER)

    def replace(name, version):
        pending = directory / (name + ".new")
        pending.symlink_to(f"{version}/{name}")
        pending.replace(directory / name)

    def served():
        with connect(context, server.port) as tls:
            return tls.getpeercert(binary_form=True)

    first = provision(rsa.generate_private_key(public_exponent=65537, key_size=2048), "initial")
    replace("privkey.pem", "initial")
    replace("fullchain.pem", "initial")

    def renew():
        require(served() == first, "wrong initial certificate")
        warning = "HTTPS server certificate expires at "
        require(read(server.log).count(warning) == 1, "missing or duplicate expiry warning")
        second = provision(ec.generate_private_key(ec.SECP256R1()), "renewed")
        replace("privkey.pem", "renewed")
        wait(lambda: "HTTPS reload failed" in read(server.log), "incomplete renewal", server.process)
        require(served() == first, "incomplete renewal replaced the working certificate")
        replace("fullchain.pem", "renewed")
        wait(lambda: read(server.log).count(warning) == 2, "automatic renewal", server.process)
        require(served() == second, "renewed leaf was not served")
        server.console("wawelauth https reload")
        wait(lambda: "Reloaded external HTTPS certificate" in read(server.log), "manual reload", server.process)
        require(served() == second, "manual reload changed the active certificate")
        require(read(server.log).count(warning) == 2, "unchanged manual reload repeated the expiry warning")
        require(not (server.db.parent / "https-private.der").exists(), "unexpected self-signed fallback")
        print("Verified wildcard TLS, expiry warnings, partial renewal, automatic RSA to EC switch and manual reload")

    return renew
