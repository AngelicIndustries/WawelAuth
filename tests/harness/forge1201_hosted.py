"""Loopback WA account service and manager replay. Only synthetic, fixed test inputs."""
import base64
import hashlib
from socketserver import StreamRequestHandler, ThreadingTCPServer
from contextlib import closing, contextmanager
from http.server import HTTPServer
import json
import sqlite3
import subprocess
import ssl
from threading import Event, Thread
import time

from cryptography.hazmat.primitives import serialization

from forge import HOST, read, require, wait
from forge1201 import ALPHA, Provider, block, field, send
from https_fixture import loopback_certificate


NAME, PASSWORD, NEW_PASSWORD = "WaAlpha", "synthetic1", "synthetic2"
INVITE = "fixtureinvite"
KEY = "A" * 32
CODES = [f"fixture-recovery-{i:05}" for i in range(8)]
SETUP = "00000000-0000-0000-0000-000000000001"
LOGIN = "00000000-0000-0000-0000-000000000002"


class Hosted(Provider):
    def respond(self, value):
        data = json.dumps(value).encode() if value is not None else b""
        self.send_response(200 if data else 204)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        if self.path.rstrip("/") == "/auth":
            self.server.probes += 1
            if self.server.redirect:
                self.send_response(302)
                self.send_header("Location", self.server.url + "/other")
                self.end_headers()
                return
            self.server.release.wait(5)
            actions = dict(version=1, registration=self.server.registration, changePassword=True, deleteAccount=True)
            self.respond(dict(meta=dict(wawelauth=dict(accountActions=actions, factorVersion=1)),
                              signaturePublickey=self.server.public_key, skinDomains=[HOST]))
        elif self.path == "/auth/other":
            self.server.followed = True
            self.send_error(404)
        elif self.path.startswith("/auth/sessionserver/session/minecraft/profile/"):
            self.respond(dict(id=ALPHA.hex, name=NAME, properties=[]))
        else:
            self.send_error(404)

    def signed_in(self):
        server = self.server
        server.session = dict(clientToken=server.client_id, accessToken=f"fixture-{len(server.events)}")
        profile = dict(name=NAME, id=ALPHA.hex)
        return dict(**server.session, availableProfiles=[profile], selectedProfile=profile,
                    user=dict(id=ALPHA.hex, properties=[]))

    def do_POST(self):
        size = int(self.headers.get("Content-Length", 0))
        if not self.path.startswith("/auth/") or not 0 < size < 4096:
            self.send_error(400)
            return
        body = json.loads(self.rfile.read(size))
        path, _, action = self.path.removeprefix("/auth/").rpartition("/")
        server = self.server
        session = server.session and server.session.items() <= body.items()
        password = server.password and body.get("currentPassword") == server.password
        result = None
        if (path == "api/wawelauth" and action == "register" and not server.password
                and body == dict(username=NAME, password=PASSWORD, inviteToken=INVITE)):
            server.password = PASSWORD
        elif (path == "authserver" and action == "authenticate" and body.get("username") == NAME
              and body.get("password") == server.password and body.get("wawelFactor") == 1 and body.get("clientToken")):
            server.client_id = body["clientToken"]
            result = dict(wawelFactor=1, challenge=LOGIN, issuer=server.url) if server.enabled else self.signed_in()
        elif path == "authserver" and action == "validate" and session:
            self.respond(None)
            return
        elif path == "authserver/factor" and action == "status" and session:
            result = dict(enabled=server.enabled)
        elif path == "authserver/factor" and action == "enroll" and session and password and not server.enabled:
            result = dict(wawelFactor=1, challenge=SETUP, issuer=server.url, secret=KEY, username=NAME)
        elif (path == "authserver/factor" and action == "confirm" and session
              and body.get("challenge") == SETUP and body.get("code") == "007123"):
            server.enabled, server.session = True, None
            result = dict(recoveryCodes=CODES)
        elif (path == "authserver/factor" and action == "complete" and server.enabled
              and body == dict(clientToken=server.client_id, challenge=LOGIN, code=CODES[0])):
            result = self.signed_in()
        elif (path == "authserver/factor" and action == "disable" and session and password
              and server.enabled and body.get("code") == CODES[1]):
            server.enabled, server.session = False, None
        elif (path == "api/wawelauth" and action == "change-password" and session and password
              and not server.enabled and body.get("newPassword") == NEW_PASSWORD):
            server.password = NEW_PASSWORD
        elif (path == "api/wawelauth" and action == "delete-account" and session and password
              and not server.enabled and server.password == NEW_PASSWORD):
            server.password, server.session = None, None
        else:
            self.send_error(403)
            return
        server.events.append(action)
        self.respond(result)


@contextmanager
def service(root, key):
    with HTTPServer((HOST, 0), Hosted) as server:
        # Reuse the legacy harness CA layout. Only the disposable client loads its trust store.
        server.db = root / "db/accounts.db"
        server.trust, provision = loopback_certificate(root)
        provision(server)
        tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        tls.load_cert_chain(root / "https/fullchain.pem", root / "https/privkey.pem")
        server.socket = tls.wrap_socket(server.socket, server_side=True)
        server.url = f"https://{HOST}:{server.server_port}/auth"
        server.public_key = key.public_key().public_bytes(
            serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo).decode()
        server.probes, server.events = 0, []
        server.redirect = server.followed = False
        server.release = Event()
        server.release.set()
        server.registration = "INVITE_ONLY"
        server.enabled = False
        server.session = server.password = server.client_id = None
        worker = Thread(target=server.serve_forever, daemon=True)
        worker.start()
        try:
            yield server
        finally:
            server.shutdown()
            worker.join()


def replay(ui, server):
    db = ui.client_log.parents[1] / "config/wawelauth/client/accounts.db"

    def state(expected):
        def matches():
            with closing(sqlite3.connect(db.as_uri() + "?mode=ro", uri=True)) as conn:
                rows = conn.execute("SELECT profile_name, profile_uuid, status FROM accounts "
                                    "WHERE provider_name='Hosted'").fetchall()
            return rows == ([(NAME, str(ALPHA), expected)] if expected else [])
        wait(matches, "account " + (expected or "removed"), ui.runner, 6)

    expected_events = []

    def event(action):
        expected_events.append(action)
        wait(lambda: len(server.events) >= len(expected_events), "hosted " + action, ui.runner, 6)
        require(server.events == expected_events, "wrong account actions " + repr(server.events))
        print("Verified hosted", action, flush=True)
        time.sleep(.4)

    def enter(value):
        ui.x("type", "--delay", "25", value)
        ui.x("key", "Return")

    def signin(recovery=False):
        ui.login_form()
        ui.shot("hosted-reauth" if recovery else "hosted-signin")
        enter(PASSWORD)
        event("authenticate")
        if recovery:
            state("EXPIRED")
            ui.shot("hosted-challenge")
            enter(CODES[0])
            event("complete")
        state("VALID")

    def credentials():
        ui.click(504, 482)
        ui.popup(72)

    def factors():
        credentials()
        ui.click(360, 430)
        event("status")

    ui.click(928, 30)
    ui.click(236, 250)
    ui.popup(154, 250)
    ui.x("type", "Hosted")
    ui.x("key", "Tab")
    ui.x("type", server.url)
    ui.click(600, 348)
    wait(lambda: server.probes >= 2, "provider review", ui.runner, 8)
    time.sleep(.4)
    ui.click(600, 332)
    wait(lambda: server.probes >= 3, "account capabilities", ui.runner, 6)
    time.sleep(.4)
    ui.click(424, 482)
    ui.registration_form()
    ui.shot("hosted-registration")
    for index, value in enumerate((NAME, PASSWORD, PASSWORD, INVITE)):
        ui.click(350, 208 + index * 48)
        ui.x("type", value)
    ui.x("key", "Return")
    event("register")
    state(None)
    signin()

    factors()
    ui.shot("hosted-factor-off")
    enter(PASSWORD)
    event("enroll")
    ui.shot("hosted-factor-verify")
    enter("007123")
    event("confirm")
    state("EXPIRED")
    ui.x("key", "Escape")  # Only explicit acknowledgement dismisses recovery codes
    ui.shot("hosted-factor-recovery")
    ui.click(600, 452)  # I saved the codes
    ui.click(464, 482)
    signin(recovery=True)

    factors()
    ui.shot("hosted-factor-on")
    enter(PASSWORD)
    enter(CODES[1])
    event("disable")
    state("EXPIRED")
    ui.shot("hosted-factor-removed")
    ui.x("key", "Escape")
    ui.click(464, 482)
    signin()

    credentials()
    ui.shot("hosted-credentials")
    for index, value in enumerate((PASSWORD, NEW_PASSWORD, NEW_PASSWORD)):
        ui.click(350, 170 + index * 48)
        ui.x("type", value)
    ui.click(360, 382)
    event("change-password")
    ui.click(350, 170)
    ui.x("type", NEW_PASSWORD)
    ui.click(600, 382)
    ui.popup(178)
    ui.shot("hosted-confirm-delete")
    ui.click(360, 430)  # Covered two-step settings button
    ui.x("key", "Escape")
    ui.popup(72)
    require(server.password == NEW_PASSWORD, "deletion skipped confirmation")
    ui.click(600, 382)  # Cancel kept the typed password
    ui.popup(178)
    ui.click(600, 325)
    event("delete-account")
    state(None)
    log = read(ui.client_log)
    require(all(value not in log for value in [PASSWORD, NEW_PASSWORD, INVITE, KEY, *CODES]),
            "fixture material reached the client log")
    ui.x("key", "Escape")
    ui.quit()


@contextmanager
def local_status(hosted):
    """Only the marked status response advertises local WA. This fixture never accepts game joins."""
    der = serialization.load_pem_public_key(hosted.public_key.encode()).public_bytes(
        serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
    hosted.fingerprint = hashlib.sha256(der).hexdigest()
    hosted.announcement = hosted.url

    class Status(StreamRequestHandler):
        def handle(self):
            self.request.settimeout(5)
            handshake = block(self.rfile)
            require(block(self.rfile) == b"\x00", "unexpected request")
            result = dict(version=dict(name="1.20.1", protocol=763), description="WA Local",
                          players=dict(max=4, online=0))
            if handshake.endswith(b"\0\0\1"):
                result["angellib"] = dict(wawelauth=dict(
                    version=1, localAuthSupported=True, localAuthApiRoot=hosted.announcement,
                    localAuthPublicKeyFingerprint=hosted.fingerprint,
                    localAuthPublicKeyBase64=base64.b64encode(der).decode(),
                    accountActions=dict(version=1, registration="INVITE_ONLY")))
            data = json.dumps(result).encode()
            send(self.request, b"\x00" + field(data))
            if self.rfile.read(1) == b"\x09":
                send(self.request, self.rfile.read(9))

    with ThreadingTCPServer((HOST, 0), Status) as status:
        worker = Thread(target=status.serve_forever, daemon=True)
        worker.start()
        try:
            yield status
        finally:
            status.shutdown()
            worker.join()


def local_manager(ui, label, accounts):
    # The fixtures fill the provider list. The selected local row follows the group header.
    try:
        ui.check_color("6x28+332+200", "94e4d3", "focused Local Auth provider")
    finally:
        ui.shot(label)
    ui.x("key", "Escape")
    ui.picker_ready(accounts, local=True)


def register_local(ui, invite=None):
    ui.pick_action(4, 580)
    ui.registration_form()
    values = [NAME, PASSWORD, PASSWORD]
    if invite:
        values.append(invite)
    for index, value in enumerate(values):
        ui.click(350, 208 + index * 48)
        ui.type_input(value)
    ui.x("key", "Return")
    ui.login_form()
    ui.type_input(PASSWORD)
    ui.x("key", "Return")
    ui.picker_ready(1, local=True, bound=True)


def dedicated_factors(ui):
    """Exercise the public controls on McHarness's private display. Never capture enrollment screens."""
    from cryptography.hazmat.primitives.hashes import SHA1
    from cryptography.hazmat.primitives.twofactor.totp import TOTP

    db = ui.client_log.parents[1] / "config/wawelauth/client/accounts.db"

    def account():
        with closing(sqlite3.connect(db.as_uri() + "?mode=ro", uri=True)) as conn:
            return conn.execute("SELECT profile_uuid, status FROM accounts WHERE profile_name=?", (NAME,)).fetchall()

    [(identity, status)] = account()
    require(status == "VALID", "missing bound local account")

    def state(expected):
        wait(lambda: account() == [(identity, expected)], "same local account " + expected, ui.runner, 8)
        time.sleep(.4)

    def enter(value):
        ui.type_input(value)
        ui.x("key", "Return")

    def factors():
        ui.click(584, 482)  # Credentials after the local trust and fingerprint buttons.
        ui.popup(72)
        ui.click(360, 430)
        time.sleep(.7)

    def panel_click(x, offset):
        # Only inspect the popup's left border. QR dimensions depend on the fixture URL.
        strip = subprocess.check_output(["import", "-window", ui.window, "-crop", "1x540+230+0",
                                         "-depth", "8", "rgb:-"], env=ui.env, timeout=6)
        border = bytes.fromhex("666a6d" * 2)
        end = strip.rfind(border)
        require(end > 0 and end % 3 == 0, "missing factor panel border")
        y = end // 3 + 2 - offset
        ui.click(x, y)

    def copied(x, offset):
        panel_click(x, offset)
        try:
            return subprocess.check_output(["xclip", "-selection", "clipboard", "-o"], env=ui.env,
                                           stderr=subprocess.DEVNULL, timeout=4).decode().strip()
        finally:
            subprocess.run(["xclip", "-selection", "clipboard"], input=b"", env=ui.env,
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=4, check=True)

    def signin(proof=None):
        before = account()
        ui.click(544, 482)  # Reauthenticate.
        ui.login_form()
        enter(PASSWORD)
        if proof:
            time.sleep(.8)
            require(account() == before, "account changed before second step")
            enter(proof)
        state("VALID")

    factors()
    enter(PASSWORD)
    time.sleep(1)
    key = copied(600, 90)
    require(len(key) == 32 and key.isalnum(), "expected an authenticator setup key")
    authenticator = TOTP(base64.b32decode(key), 6, SHA1(), 30)
    print("Verified authenticator key copy", flush=True)
    start = int(time.time())
    enter(authenticator.generate(start).decode())
    state("EXPIRED")
    codes = copied(360, 38).splitlines()
    require(len(set(codes)) == len(codes) == 8, "expected eight recovery codes")
    ui.click(600, 452)
    print("Verified native enrollment, sign-out and recovery code copy", flush=True)

    time.sleep(max(0, (start // 30 + 1) * 30 + 1 - time.time()))
    signin(authenticator.generate(int(time.time())).decode())
    print("Verified fresh authenticator sign-in", flush=True)
    signin(codes[0])

    def remaining():
        server_db = ui.log.parent / "config/wawelauth/data/wawelauth.db"
        with closing(sqlite3.connect(server_db.as_uri() + "?mode=ro", uri=True)) as conn:
            return conn.execute("SELECT count(*) FROM factor_recovery").fetchone()[0]

    wait(lambda: remaining() == 7, "one recovery code consumed", ui.server, 8)
    print("Verified recovery sign-in", flush=True)
    factors()
    ui.shot("factor-management")
    panel_click(480, 138)  # Replace authenticator after a recovery login.
    enter(PASSWORD)
    time.sleep(1)
    replacement = copied(600, 90)
    require(len(replacement) == 32 and replacement != key, "expected a different authenticator")
    enter(TOTP(base64.b32decode(replacement), 6, SHA1(), 30).generate(int(time.time())).decode())
    state("EXPIRED")
    replaced = copied(360, 38).splitlines()
    require(len(set(replaced)) == 8 and not set(replaced).intersection(codes), "replacement failed")
    ui.click(600, 452)
    signin(replaced[0])
    factors()
    panel_click(480, 90)  # Regenerate the recovery set.
    enter(PASSWORD)
    enter(replaced[1])
    state("EXPIRED")
    renewed = copied(360, 38).splitlines()
    require(len(set(renewed)) == 8 and not set(renewed).intersection(replaced), "regeneration failed")
    ui.click(600, 452)
    print("Verified authenticator replacement and code regeneration", flush=True)
    signin(renewed[0])
    factors()
    panel_click(600, 38)
    enter(PASSWORD)
    enter(renewed[1])
    state("EXPIRED")
    ui.x("key", "Escape")
    signin()
    for path in (ui.client_log, ui.log):
        log = read(path)
        require(all(value not in log for value in [PASSWORD, key, replacement, *codes, *replaced, *renewed]), "private test input reached the log")
    print("Verified two-step removal and password sign-in on the original UUID", flush=True)


def dedicated_replay(ui, refresh, account=None):
    ui.castle()
    ui.picker_ready(0, local=True)
    ui.pick_action(1)
    ui.popup(130)
    ui.shot("dedicated-review")
    ui.click(600, 372)
    db = ui.client_log.parents[1] / "config/wawelauth/client/accounts.db"

    def saved():
        with closing(sqlite3.connect(db.as_uri() + "?mode=ro", uri=True)) as conn:
            return conn.execute("SELECT count(*) FROM providers WHERE manual_added=0 AND api_root LIKE 'https://127.0.0.1:%'").fetchone()[0] == 1

    wait(saved, "native local provider", ui.runner, 8)
    time.sleep(.5)
    local_manager(ui, "dedicated-trusted", 0)
    register_local(ui)
    ui.shot("dedicated-bound")
    if account:
        account(ui)
    ui.x("key", "Escape")
    ui.join_selected()
    if account:
        ui.joined(0, NAME, 1, "first")
        ui.tab(0, ["first"])
    else:
        wait(lambda: NAME + " joined the game" in read(ui.log), "native local join", ui.server, 25)
        ui.wait_for_play(1)
        time.sleep(2)
        ui.shot("dedicated-play")
        ui.x("key", "k")
        try:
            ui.check_color("6x28+332+64", "94e4d3", "connected provider first in account manager")
        finally:
            ui.shot("dedicated-shortcut")
        ui.x("key", "Escape")
        ui.wait_for_play(1)
    refresh()
    ui.disconnect(NAME, 1)
    ui.quit()


def local_replay(ui, server):
    game = ui.client_log.parents[1]
    db = game / "config/wawelauth/client/accounts.db"

    def saved():
        with closing(sqlite3.connect(db.as_uri() + "?mode=ro", uri=True)) as conn:
            return conn.execute("SELECT manual_added, public_key_fingerprint FROM providers WHERE api_root=?",
                                (server.url,)).fetchall()

    def review():
        ui.picker_ready(0, local=True)
        ui.pick_action(1)
        ui.popup(130)

    ui.x("mousemove", "--window", ui.window, "728", "108", "keydown", "Shift_L")
    ui.shot("castle-local")
    ui.click(728, 108)
    ui.x("keyup", "Shift_L")
    ui.popup(130)
    ui.shot("local-review")
    ui.click(350, 372)
    review()
    require(not server.probes and not saved(), "review or cancellation contacted or saved provider")
    server.announcement += "/changed"
    ui.click(600, 372)
    time.sleep(.7)
    ui.shot("local-changed")
    require(not server.probes and not saved(), "stale offer accepted")
    server.announcement = server.url
    server.redirect = True
    ui.click(350, 372)
    review()
    ui.click(600, 372)
    wait(lambda: server.probes == 1, "redirect request", ui.runner, 6)
    time.sleep(.4)
    require(not saved() and not server.followed, "followed provider redirect")
    server.redirect = False
    ui.click(350, 372)
    review()
    server.release.clear()
    ui.click(600, 372)
    wait(lambda: server.probes == 2, "delayed metadata", ui.runner, 6)
    ui.click(350, 372)
    ui.picker_ready(0, local=True)
    server.release.set()
    time.sleep(.5)
    require(not saved(), "closed review persisted a late result")
    print("Verified redirect refusal and delayed cancellation", flush=True)
    review()
    ui.click(600, 372)
    expected = [(0, server.fingerprint)]
    wait(lambda: saved() == expected, "trusted provider", ui.runner, 6)
    require(b"wawelAccountId" not in (game / "servers.dat").read_bytes(), "trust created a binding")
    time.sleep(.4)
    local_manager(ui, "local-trusted", 0)
    register_local(ui, INVITE)
    require(server.events == ["register", "authenticate"], "unexpected login flow")
    require(b"wawelAccountId" in (game / "servers.dat").read_bytes(), "local account not bound")
    ui.shot("local-bound")
    print("Verified local provider review, cancellation, stale announcement, invite registration and binding", flush=True)
    server.registration = "CLOSED"
    before = server.probes
    ui.pick_action(1)
    wait(lambda: server.probes > before, "refresh local account actions", ui.runner, 6)
    time.sleep(.5)
    local_manager(ui, "local-closed", 1)
    # The ping still advertises registration. Both shortcuts must verify the current HTTPS policy.
    before = server.probes
    ui.pick_action(4, 580)
    ui.popup(130)
    wait(lambda: server.probes > before, "recheck registration on shortcut", ui.runner, 6)
    time.sleep(.5)
    ui.click(450, 372)
    ui.picker_ready(1, local=True)
    ui.pick_action(4, 380)
    ui.login_form()
    ui.x("key", "Escape")
    ui.picker_ready(1, local=True)
    require(server.events == ["register", "authenticate"], "shortcut submitted without user input")
    require(saved() == expected, "local provider duplicated or replaced")
    print("Verified provider reuse and live registration policy", flush=True)
    ui.x("key", "Escape")
    ui.quit()
