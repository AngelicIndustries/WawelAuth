"""Exercise WA two-step sign-in on a disposable HTTPS server with an external test authenticator."""
import base64
import http.client
import json
from pathlib import Path
import secrets
import socket
import ssl
import tempfile
import time

from cryptography.hazmat.primitives.hashes import SHA1
from cryptography.hazmat.primitives.twofactor.totp import TOTP

from dedicated import link_dependencies
from forge import (CRUCIBLE, DISTRIBUTIONS, HOST, Server, arguments, bootstrap_crucible,
                   check_crucible_libraries, prepare_server, read, require)


def scenario(server):
    # Trust only the certificate created inside this fixture. Keep hostname checks enabled.
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    issuer = f"https://{HOST}:{server.port}/auth"

    def request(path, body=None, expected=200):
        conn = http.client.HTTPSConnection(HOST, server.port, context=context, timeout=15)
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

    def factor(name, **body):
        return request("/authserver/factor/" + name, body, 204 if name == "disable" else 200)

    login = "/authserver/authenticate"
    user = dict(username="TestFixture", password=secrets.token_urlsafe())
    credentials = dict(**user, clientToken="fixture", wawelFactor=1, requestUser=True)
    with server.running(1):
        context.load_verify_locations(cadata=(server.db.parent / "https-cert.der").read_bytes())
        require(request("/")["meta"]["wawelauth"]["factorVersion"] == 1, "missing factor capability")
        request("/api/wawelauth/register", user)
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

    with server.running(2):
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
        factor("disable", **session, currentPassword=user["password"], code=recovery[0])
        request("/authserver/validate", session, 403)
        require(request(login, user)["selectedProfile"] == profile["selectedProfile"], "profile changed after removal")

    for log in server.root.glob("*.log"):
        text = read(log)
        require(all(value not in text for value in [setup["secret"], user["password"], *recovery]),
                "private fixture material reached the server log")
    print("Verified HTTPS enrollment, restart, second step, profile continuity, recovery and removal")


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
        settings["publicBaseUrl"] = f"https://{HOST}:{port}"
        config.write_text(json.dumps(settings))
        scenario(server)


if __name__ == "__main__":
    parser = arguments(__doc__)
    parser.add_argument("--dependencies", required=True, type=lambda value: Path(value).resolve(strict=True))
    replay(parser.parse_args())
