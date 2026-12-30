"""Offline credential provisioning for the WA proxy admission channel."""
import argparse
from datetime import datetime, timedelta, timezone
from ipaddress import ip_address, ip_network
import os
from pathlib import Path
import re
import sys

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization as ser
from cryptography.hazmat.primitives.asymmetric import rsa

NETWORKS = tuple(map(ip_network, ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "fc00::/7")))


def private(value):
    address = ip_address(value)
    if "%" in value or not (address.is_loopback or any(address in network for network in NETWORKS)):
        raise ValueError("Expected loopback, RFC 1918 or IPv6 ULA")
    return address


def issue(name, days, ca=None, proxy_ip=None):
    subject = x509.Name([x509.NameAttribute(x509.NameOID.COMMON_NAME, name)])
    key = rsa.generate_private_key(public_exponent=65537, key_size=3072)
    now = datetime.now(timezone.utc)
    until = now + timedelta(days=days)
    if ca is not None and (ca[1].not_valid_before_utc > now or ca[1].not_valid_after_utc < until):
        raise ValueError("Admission CA does not cover the requested validity period")
    cert = (x509.CertificateBuilder().subject_name(subject).issuer_name(ca[1].subject if ca else subject)
            .public_key(key.public_key()).serial_number(x509.random_serial_number())
            .not_valid_before(now - timedelta(minutes=1)).not_valid_after(until)
            .add_extension(x509.BasicConstraints(ca=ca is None, path_length=0 if ca is None else None), critical=True))
    if ca:
        purpose = x509.ExtendedKeyUsageOID.SERVER_AUTH if proxy_ip else x509.ExtendedKeyUsageOID.CLIENT_AUTH
        cert = cert.add_extension(x509.ExtendedKeyUsage([purpose]), critical=True)
    if proxy_ip:
        cert = cert.add_extension(x509.SubjectAlternativeName([x509.IPAddress(proxy_ip)]), critical=False)
    return key, cert.sign(ca[0] if ca else key, hashes.SHA256())


def save(directory, identity):
    directory.mkdir(mode=0o700)
    key, cert = identity
    with (directory / "admission-key.der").open("xb") as out:
        os.fchmod(out.fileno(), 0o600)
        out.write(key.private_bytes(ser.Encoding.DER, ser.PrivateFormat.PKCS8, ser.NoEncryption()))
    (directory / "admission.der").write_bytes(cert.public_bytes(ser.Encoding.DER))


def load_ca(directory):
    key = ser.load_der_private_key((directory / "admission-key.der").read_bytes(), password=None)
    ca = x509.load_der_x509_certificate((directory / "admission.der").read_bytes())
    if key.public_key() != ca.public_key() or not ca.extensions.get_extension_for_class(x509.BasicConstraints).value.ca:
        raise ValueError("Expected matching offline CA certificate and key")
    return key, ca


def provision(output, ca, proxy, port, destinations, days):
    if not 1 <= port <= 65535 or not 1 <= days <= 365:
        raise ValueError("Use port 1–65535 and validity of 1–365 days")
    backends = {}
    for destination in destinations:
        name, _, value = destination.partition("=")
        if not re.fullmatch("[a-zA-Z0-9_-]{1,64}", name) or name.lower() == "proxy" or name in backends:
            raise ValueError("Invalid or duplicate backend ID")
        address = private(value)
        if (proxy.version != address.version or proxy.is_loopback != address.is_loopback
                or (not address.is_loopback and address == proxy)):
            raise ValueError("Incompatible proxy and backend addresses")
        backends[name] = address

    output.mkdir(mode=0o700)
    peers = []
    for name in ["proxy", *backends]:
        target = output / name
        identity = issue(name, days, ca, proxy if name == "proxy" else None)
        save(target, identity)
        (target / "port").write_text(f"{port}\n")
        (target / "admission-ca.der").write_bytes(ca[1].public_bytes(ser.Encoding.DER))
        if name != "proxy":
            filename = f"peer-{name}.der"
            (output / "proxy" / filename).write_bytes(identity[1].public_bytes(ser.Encoding.DER))
            peers.append(f"{name} {backends[name]} {filename}\n")
    (output / "proxy" / "peers").write_text("".join(peers))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(required=True, dest="action")
    init = commands.add_parser("init", help="create a dedicated offline CA")
    init.add_argument("directory", type=Path)
    bundle = commands.add_parser("issue", help="write new, separate proxy and backend directories")
    bundle.add_argument("directory", type=Path)
    source = bundle.add_mutually_exclusive_group(required=True)
    source.add_argument("--ca", type=Path)
    source.add_argument("--ephemeral", action="store_true", help="discard the signing key after this test run")
    bundle.add_argument("--proxy", type=private, required=True)
    bundle.add_argument("--port", type=int, required=True)
    bundle.add_argument("--days", type=int, default=90)
    bundle.add_argument("backends", nargs="+", metavar="NAME=IP")
    args = parser.parse_args()
    if args.action == "init":
        save(args.directory, issue("WA admission CA", 1825))
    else:
        ca = issue("WA test CA", 366) if args.ephemeral else load_ca(args.ca)
        provision(args.directory, ca, args.proxy, args.port, args.backends, args.days)


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError) as error:
        sys.exit(str(error))
