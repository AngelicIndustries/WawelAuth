"""Exercise WA two-step sign-in on a disposable HTTPS server with an external test authenticator."""
import base64
import http.client
import json
import re
from pathlib import Path
import secrets
import socket
import ssl
import tempfile
import time

from cryptography.hazmat.primitives.hashes import SHA1
from cryptography.hazmat.primitives.twofactor.totp import TOTP

import https_fixture
from dedicated import link_dependencies
from forge import (CRUCIBLE, DISTRIBUTIONS, HOST, Server, arguments, bootstrap_crucible,
                   check_crucible_libraries, prepare_server, read, require, wait)


def enroll(request, user, issuer):
    """Return the second half of the shared Local Auth check to run after a restart."""
    def factor(name, **body):
        return request("/authserver/factor/" + name, body, 204 if name == "disable" else 200)

    login = "/authserver/authenticate"
    credentials = dict(**user, clientToken="fixture", wawelFactor=1, requestUser=True)
    profile = request(login, credentials)
    session = dict(accessToken=profile["accessToken"], clientToken="fixture")
    require(not factor("status", **session)["enabled"], "new account already enrolled")
    setup = factor("enroll", **session, currentPassword=user["password"])
    require(setup["issuer"] == issuer, "wrong setup issuer")
    authenticator = TOTP(base64.b32decode(setup["secret"]), 6, SHA1(), 30)
    start = int(time.time())
    recovery = factor("confirm", **session, challenge=setup["challenge"],
                      code=authenticator.generate(start).decode())["recoveryCodes"]
    require(len(recovery) == len(set(recovery)) == 8, "wrong recovery set")
    request("/authserver/validate", session, 403)

    def finish(root):
        request(login, user, 403)
        pending = request(login, credentials)
        require(pending["issuer"] == issuer and not {"accessToken", "selectedProfile"} & pending.keys(),
                "expected a pending challenge at the original issuer")
        # The confirmation consumed this time step. Wait for the next one on the real server clock.
        time.sleep(max(0, (start // 30 + 1) * 30 + 1 - time.time()))
        signed = factor("complete", clientToken="fixture", challenge=pending["challenge"],
                        code=authenticator.generate(int(time.time())).decode())
        require(signed["selectedProfile"] == profile["selectedProfile"], "profile changed after enrollment")
        session["accessToken"] = signed["accessToken"]
        require(factor("status", **session)["enabled"], "lost enrollment after restart")
        require(factor("status", **session)["remaining"] == 8, "wrong initial code count")

        def recover(proof):
            challenge = request(login, credentials)["challenge"]
            session["accessToken"] = factor("complete", clientToken="fixture", challenge=challenge,
                                            code=proof)["accessToken"]

        recover(recovery[0])
        status = factor("status", **session)
        require(status["remaining"] == 7 and status["recentRecovery"], "recovery login not recognized")
        replacement = factor("replace", **session, currentPassword=user["password"])
        new_device = TOTP(base64.b32decode(replacement["secret"]), 6, SHA1(), 30)
        replaced = factor("confirm", **session, challenge=replacement["challenge"],
                          code=new_device.generate(int(time.time())).decode())["recoveryCodes"]
        request("/authserver/validate", session, 403)
        recover(replaced[0])
        renewed = factor("regenerate", **session, currentPassword=user["password"],
                         code=replaced[1])["recoveryCodes"]
        require(len(set(recovery + replaced + renewed)) == 24, "recovery sets were reused")
        request("/authserver/validate", session, 403)
        recover(renewed[0])
        factor("disable", **session, currentPassword=user["password"], code=renewed[1])
        request("/authserver/validate", session, 403)
        require(request(login, user)["selectedProfile"] == profile["selectedProfile"], "profile changed after removal")

        for log in root.glob("*.log"):
            text = read(log)
            require(all(value not in text for value in [setup["secret"], replacement["secret"], user["password"],
                                                            *recovery, *replaced, *renewed]),
                    "private fixture material reached the server log")

    return finish


def scenario(server, external_https):
    # Trust only the certificate created inside this fixture. Keep hostname checks enabled.
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    host = https_fixture.SERVER_NAME if external_https else HOST
    issuer = f"https://{host}:{server.port}/auth"

    def request(path, body=None, expected=200):
        conn = http.client.HTTPSConnection(host, server.port, context=context, timeout=15)
        if external_https:
            conn.sock = https_fixture.connect(context, server.port)
        try:
            conn.request("POST" if body else "GET", "/auth" + path, json.dumps(body) if body else None,
                         headers={"Content-Type": "application/json"})
            response = conn.getresponse()
            raw = response.read()
            require(response.status == expected, f"{path} returned {response.status}, expected {expected}")
            require("no-store" in response.getheader("Cache-Control", ""), f"cacheable response on {path}")
            return json.loads(raw) if raw else None
        finally:
            conn.close()

    user = dict(username="TestFixture", password=secrets.token_urlsafe())
    renew = https_fixture.install(server, context) if external_https else None
    with server.running(1):
        if not renew:
            context.load_verify_locations(cadata=(server.db.parent / "https-cert.der").read_bytes())
        require(request("/")["meta"]["wawelauth"]["factorVersion"] == 1, "missing factor capability")
        request("/api/wawelauth/register", user)
        finish = enroll(request, user, issuer)

        if renew:
            renew()
            server.console("wawelauth factors rotate")
            wait(lambda: "Rotated factor key to " in read(server.log), "factor key rotation", server.process)
            rotated, = server.db.parent.glob("wawel-factor-*.key")
            require(rotated.stat().st_mode & 0o077 == 0, "rotated key permissions")
            require((server.db.parent / "wawel-factor.key").is_file(), "old key was removed")

    with server.running(2):
        if renew:
            server.console("wawelauth factors status")
            wait(lambda: "Factor key path: " + rotated.name in read(server.log), "active key after restart", server.process)
        finish(server.root)
        enroll(request, user, issuer)
        server.console("wawelauth factors reset TestFixture")
        prompt = wait(lambda: re.search(r"wawelauth factors reset TestFixture ([0-9a-f]{8})", read(server.log)),
                      "console reset confirmation", server.process)
        server.console("wawelauth factors reset TestFixture " + prompt.group(1))
        wait(lambda: "Reset 2FA for TestFixture" in read(server.log), "console reset", server.process)
        require(request("/authserver/authenticate", user).get("accessToken"), "password changed after reset")

    print("Verified HTTPS enrollment, restart, profile continuity, recovery, device replacement, new codes, removal and console reset")


def replay(args):
    dist = DISTRIBUTIONS[args.server]
    with tempfile.TemporaryDirectory(prefix="wa-factors-") as tmp:
        root = Path(tmp).resolve()
        runtime = args.runtime
        if args.bootstrap_crucible:
            require(dist == CRUCIBLE, "select --server crucible for bootstrap")
            runtime = bootstrap_crucible(root, args.java, runtime)
        elif dist == CRUCIBLE:
            check_crucible_libraries(runtime)
        link_dependencies(root, args)
        with socket.socket() as sock:
            sock.bind((HOST, 0))
            port = sock.getsockname()[1]
        server = Server(root / "primary", args.java, port, "local", dist)
        prepare_server(runtime, server.root, port, root / "mods", "local", dist)
        config = server.root / "config/wawelauth/server.json"
        settings = json.loads(read(config))
        host = https_fixture.SERVER_NAME if args.external_https else HOST
        settings["publicBaseUrl"] = f"https://{host}:{port}"
        if args.external_https:
            settings.setdefault("http", {})["useExternalCertificate"] = True
        config.write_text(json.dumps(settings))
        scenario(server, args.external_https)


if __name__ == "__main__":
    parser = arguments(__doc__)
    parser.add_argument("--dependencies", required=True, type=lambda value: Path(value).resolve(strict=True))
    parser.add_argument("--external-https", action="store_true", help="renew the TLS chain and rotate the factor key")
    replay(parser.parse_args())
