"""Replay online-mode joins against a disposable, loopback-only Forge or Fabric 1.20.1 server."""
import argparse
from contextlib import closing, contextmanager
import gzip
import hashlib
import http.client
import secrets
import ssl
from http.server import BaseHTTPRequestHandler, HTTPServer
from io import BytesIO
import json
import os
import re
from pathlib import Path
import shutil
import socket
import subprocess
import tempfile
from threading import Event, Thread
import time
import zlib
from urllib.parse import parse_qs, urlsplit
from uuid import UUID

from cryptography.hazmat.primitives.asymmetric.padding import PKCS1v15
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms
from cryptography.hazmat.primitives.serialization import load_der_public_key
try:
    from cryptography.hazmat.decrepit.ciphers.modes import CFB8
except ImportError:
    from cryptography.hazmat.primitives.ciphers.modes import CFB8

from forge import HOST, read, require, stop_group, wait

ARGS = "libraries/net/minecraftforge/forge/1.20.1-47.4.29/unix_args.txt"
ALPHA = UUID("39ec822a-d3c4-44f9-9d62-608f31397afe")
BETA = UUID("2d693b74-cf9f-4ad5-9a8c-9f31cd16c506")


def size_prefix(length):
    require(length < 16384, "fixture field too large")
    return bytes([length]) if length < 128 else bytes([128 | (length & 127), length >> 7])


def field(data):
    return size_prefix(len(data)) + data


def send(sock, packet):
    sock.sendall(field(packet))


def varint(stream):
    result = 0
    for shift in range(0, 35, 7):
        raw = stream.read(1)
        require(len(raw) == 1, "connection closed early")
        result |= (raw[0] & 127) << shift
        if raw[0] < 128:
            return result
    raise ValueError("invalid VarInt")


def block(stream):
    length = varint(stream)
    require(length <= 2**21, "unexpected field size")
    data = stream.read(length)
    require(len(data) == length, "truncated packet")
    return data


def login_frame(payload, threshold):
    if threshold is None:
        return field(payload)
    if len(payload) < threshold:
        return field(b"\x00" + payload)
    return field(size_prefix(len(payload)) + zlib.compress(payload))


def login_packet(stream, threshold):
    packet = BytesIO(block(stream))
    if threshold is None:
        return packet
    length = varint(packet)
    if not length:
        return packet
    require(threshold <= length <= 2**21, "unexpected login packet size")
    decoder = zlib.decompressobj()
    payload = decoder.decompress(packet.read(), length + 1)
    require(len(payload) == length and decoder.eof and not decoder.unused_data, "invalid compressed login packet")
    return BytesIO(payload)


class Provider(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def properties(self, name, identity):
        return [{"name": "waFixture", "value": "example"}]

    def do_POST(self):
        name, = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        route = self.path.split("/")[1]
        self.server.queries.append((route, name))
        if name == "WaSlow":
            self.server.lookup_started.set()
            self.server.release_lookup.wait(8)
        match = self.server.profiles.get((route, name.lower()))
        self.send_response(200)
        self.end_headers()
        self.wfile.write(json.dumps([dict(name=match[0], id=match[1].hex)] if match else []).encode())

    def do_GET(self):
        request = urlsplit(self.path)
        params = parse_qs(request.query)
        key = (request.path, params["username"][0], params["serverId"][0])
        identity = self.server.joins.pop(key, None) if params.get("ip") == self.server.expected_ip else None
        self.server.lookups.append(request.path)
        self.send_response(200 if identity else 204)
        self.end_headers()
        if identity:
            self.wfile.write(json.dumps({"name": key[1], "id": identity.hex,
                                         "properties": self.properties(key[1], identity)}).encode())


def status(port, marked):
    with socket.create_connection((HOST, port), timeout=10) as sock, sock.makefile("rb") as stream:
        virtual_port = 0 if marked else port
        send(sock, b"\x00\xfb\x05" + field(HOST.encode()) + virtual_port.to_bytes(2, "big") + b"\x01")
        send(sock, b"\x00")
        response = BytesIO(block(stream))
        require(varint(response) == 0, "expected status response")
        return json.loads(block(response))


def check_status(port, providers, *, fabric=False):
    plain, marked, after = (status(port, flag) for flag in (False, True, False))
    require("angellib" not in plain and "angellib" not in after, "ordinary ping received WA data")
    payload = marked.pop("angellib")["wawelauth"]
    require(payload["version"] == 1 and not payload["localAuthSupported"]
            and not payload["providesYggdrasilService"], "incorrect hosted service flags")
    advertised = payload["acceptedProviderDescriptors"]
    require([p["sessionServerUrl"] for p in advertised] == [p["sessionServerUrl"] for p in providers],
            "incorrect advertised providers")
    require(("forgeData" in plain) != fabric and plain == marked == after, "modified loader status")
    print("Verified marked and ordinary status responses", flush=True)
    return plain


def join(port, issuer, name, identity, route, refusal=None, *, local_join=None, expected_paths=None, playing=None,
         login_query=None, proxy=None, assigned=None, expect_drop=False):
    # A fresh protocol 763 client and a single synthetic issuer response, local to this run.
    with socket.create_connection((HOST, port), timeout=15) as sock, sock.makefile("rb") as stream:
        send(sock, b"\x00\xfb\x05" + field(HOST.encode()) + port.to_bytes(2, "big") + b"\x02")
        send(sock, b"\x00" + field(name.encode()) + b"\x00")
        challenge = BytesIO(block(stream))
        if login_query:
            send(sock, login_query(challenge))
            challenge = BytesIO(block(stream))
        require(varint(challenge) == 1, "expected the online-mode encryption request")
        server_id, public, nonce = (block(challenge) for _ in range(3))
        key = load_der_public_key(public)
        secret = os.urandom(16)
        digest = hashlib.sha1(server_id + secret + public).digest()
        token = format(int.from_bytes(digest, "big", signed=True), "x")
        issuer.lookups.clear()
        if local_join:
            local_join(token)
        elif route:
            issuer.joins[(f"/{route}/session/minecraft/hasJoined", name, token)] = identity

        def encrypted(value):
            data = key.encrypt(value, PKCS1v15())
            require(len(data) == 128, "expected Minecraft's 1024-bit handshake key")
            return b"\x80\x01" + data

        send(sock, b"\x01" + encrypted(secret) + encrypted(nonce))
        cipher = Cipher(algorithms.AES(secret), CFB8(secret)).decryptor()

        class Response:
            def read(self, count):
                return cipher.update(stream.read(count))

        outgoing = Cipher(algorithms.AES(secret), CFB8(secret)).encryptor()
        # Fabric announces compression before login queries, including on integrated servers.
        threshold = None
        while True:
            result = login_packet(Response(), threshold)
            kind = varint(result)
            if kind == 3:
                require(threshold is None, "duplicate compression threshold")
                threshold = varint(result)
                continue
            if kind != 4:
                break
            start = result.tell()
            varint(result)
            transaction = result.getvalue()[start:result.tell()]
            channel = block(result)
            reply = b"\x00"
            if channel == b"wawelauth:assigned_names":
                require(result.read() == b"\x01", "unexpected name capability version")
                if assigned:
                    reply = b"\x01\x01"
            sock.sendall(outgoing.update(login_frame(b"\x02" + transaction + reply, threshold)))
        if refusal:
            require(kind == 0 and refusal in block(result).decode(), f"missing refusal for {name}: {refusal}")
        else:
            require(kind == 2, f"expected login success for {name}, received packet {kind}")
            require(UUID(bytes=result.read(16)) == identity and block(result).decode() == (assigned or name), "wrong identity")
            if proxy:
                proxy(result, Response())
                # Drain pending chunks so a clean test disconnect does not reset the proxy connection.
                if not expect_drop:
                    sock.shutdown(socket.SHUT_WR)
                try:
                    while stream.read(65536):
                        pass
                except ConnectionResetError:
                    if not expect_drop:
                        raise
            elif local_join:
                properties = {}
                for _ in range(varint(result)):
                    key, value = block(result), block(result)
                    signature = block(result) if result.read(1) == b"\x01" else None
                    require(key not in properties, "duplicate local profile property")
                    properties[key] = (value, signature)
                require(all(properties.get(b"textures", (None, None))), "missing signed local textures")
                expected_url = f"https://{HOST}:{port}/accounts/sessionserver".encode()
                require(properties.get(b"wawelauth:issuer") == (expected_url, None), "wrong local issuer hint")
            else:
                require(varint(result) == 1 and block(result) == b"waFixture" and block(result) == b"example",
                        "lost profile properties")
            if not proxy:
                require(block(Response()), "expected play traffic")
            if playing:
                def complete(command):
                    # Protocol 763, encrypted play with compression disabled by prepare().
                    sock.sendall(outgoing.update(field(b"\x09\x01" + field(command.encode()))))
                    deadline = time.monotonic() + 10
                    while time.monotonic() < deadline:
                        packet = BytesIO(block(Response()))
                        if varint(packet) == 0x0f:
                            break
                    else:
                        raise AssertionError("no suggestions response for " + command)
                    require(varint(packet) == 1, "unexpected suggestion transaction")
                    start, length = varint(packet), varint(packet)
                    choices = set()
                    for _ in range(varint(packet)):
                        option = block(packet).decode()
                        if packet.read(1) == b"\x01":
                            block(packet)
                        choices.add(command[:start] + option + command[start + length:])
                    return choices

                playing(complete)
        require(not issuer.joins, "provider did not receive the matching join")
        expected = [] if local_join else (["first"] if route == "first" else ["first", "second"])
        if expected_paths is None:
            expected_paths = [f"/{slug}/session/minecraft/hasJoined" for slug in expected]
        require(issuer.lookups == expected_paths, "provider order")
        print("Verified", name, refusal or "login and play traffic", flush=True)


@contextmanager
def running(root, java, generation, *, wa=True, startup_error=None, jvm_args=(), launch_prefix=()):
    log = root / f"server-{generation}.log"
    fabric = (root / "fabric-server-launch.jar").is_file()
    loader = "Fabric" if fabric else "Forge"
    launch = ["-jar", "fabric-server-launch.jar"] if fabric else ["@" + ARGS]
    cmd = [*launch_prefix, java, *jvm_args, "-Xms256M", "-Xmx1400M", "-XX:ActiveProcessorCount=3",
           "-Duser.home=" + str(root), "-Djava.io.tmpdir=" + str(root), *launch, "nogui"]
    with log.open("w") as out:
        process = subprocess.Popen(cmd, cwd=root, stdin=subprocess.PIPE, stdout=out, stderr=subprocess.STDOUT,
                                   start_new_session=True, text=True, env={"HOME": str(root), "PATH": os.environ["PATH"]})
    try:
        if startup_error:
            process.wait(timeout=120)
            require(startup_error in read(log) and "Done (" not in read(log),
                    "startup did not stop for " + startup_error)
            yield process, log
            return
        try:
            wait(lambda: "Done (" in read(log), loader + " 1.20.1 startup", process, 120)
        except RuntimeError:
            print(read(log)[-10000:])
            raise
        require(("Wawel Auth provider verification active" in read(log)) == wa, "unexpected WA server state")
        print(loader, "1.20.1 ready", generation, flush=True)
        yield process, log
    finally:
        try:
            if process.poll() is None:
                process.stdin.write("stop\n")
                process.stdin.flush()
                # A cold spawn save can take longer than 40s on a busy disk. Never restart from a partial save.
                process.wait(timeout=120)
        finally:
            process.stdin.close()
            stop_group(process)
    require(process.returncode == 0, "unclean server shutdown")


def prepare(root, args, providers, *, gui=False, check_ip=True, port=0):
    shutil.copytree(args.runtime / "libraries", root / "libraries")
    shutil.copyfile(args.eula, root / "eula.txt")
    (root / "mods").mkdir()
    shutil.copyfile(args.wa, root / "mods/wawelauth.jar")
    with socket.socket() as address:
        address.bind((HOST, port))
        port = address.getsockname()[1]
    if getattr(args, "fabric", False):
        for name in ("fabric-server-launch.jar", "server.jar"):
            shutil.copyfile(args.runtime / name, root / name)
        if args.fabric_api:
            shutil.copyfile(args.fabric_api, root / "mods/fabric-api.jar")
    else:
        (root / "defaultconfigs").mkdir()
        (root / "defaultconfigs/forge-server.toml").write_text("[server]\nadvertiseDedicatedServerToLan=false\n")
    (root / "server.properties").write_text(
        f"server-ip={HOST}\nserver-port={port}\nonline-mode=true\nnetwork-compression-threshold={256 if gui else -1}\n"
        f"white-list={str(not gui).lower()}\nprevent-proxy-connections={str(check_ip).lower()}\n"
        'generator-settings={"biome":"minecraft:plains","layers":[{"block":"minecraft:bedrock","height":1}]}\n'
        "level-type=minecraft:flat\nview-distance=3\nsimulation-distance=3\nspawn-protection=0\n"
        "enable-rcon=false\nenable-query=false\nspawn-monsters=false\nspawn-animals=false\n")
    config = root / "config/wawelauth"
    config.mkdir(parents=True)
    (config / "fallback-servers.json").write_text(json.dumps({"fallbackServers": providers}))
    return port


def replay(root, args, issuer):
    providers = [{"name": route, "sessionServerUrl": f"http://{HOST}:{issuer.server_port}/{route}"}
                 for route in ("first", "second")]
    port = prepare(root, args, providers)
    names = root / "world/data/wawelauth-names.json"
    moved = UUID("a17ba685-9a92-4f5c-9f1a-deeece52d311")
    with running(root, args.java, 1) as (process, log):
        check_status(port, providers, fabric=args.fabric)
        join(port, issuer, "WaDenied", ALPHA, "first", "not_whitelisted")
        require(json.loads(names.read_text()) == [], "denied login was persisted")
        process.stdin.write("whitelist off\n")
        process.stdin.flush()
        wait(lambda: "white-list=false" in read(root / "server.properties"), "whitelist off", process)
        join(port, issuer, "WaAbsent", None, None, "unverified_username")
        join(port, issuer, "WaAlpha", ALPHA, "second")
        wait(lambda: "WaAlpha joined the game" in read(log), "world admission", process)
        wait(lambda: "WaAlpha left the game" in read(log), "player release", process)
        join(port, issuer, "WaOther", ALPHA, "first", "different provider")
        join(port, issuer, "WaAlpha", BETA, "first", "WaAlpha_2")
        join(port, issuer, "WaBeta", BETA, "first")
        wait(lambda: "WaBeta joined the game" in read(log), "second admission", process)
        join(port, issuer, "WaOld", moved, "second")
        wait(lambda: "WaOld left the game" in read(log), "third admission", process)
    require(len(json.loads(names.read_text())) == 3, "incorrect owner count")
    for identity in (ALPHA, BETA, moved):
        require((root / "world/playerdata" / f"{identity}.dat").is_file(), "missing player data")
    with running(root, args.java, 2) as (process, log):
        join(port, issuer, "WaOther", ALPHA, "first", "different provider")
        join(port, issuer, "WaAlpha", ALPHA, "second")
        wait(lambda: "WaAlpha joined the game" in read(log), "returning player", process)
        commands(process, log, "team add restored", "team join restored WaAlpha",
                 "scoreboard objectives add kept dummy", "scoreboard players set WaAlpha kept 37",
                 "team add moved", "team join moved WaOld", "scoreboard players set WaOld kept 19",
                 "scoreboard objectives add button trigger", "scoreboard players enable WaOld button",
                 "scoreboard players set #fixture kept 71", "scoreboard players set WaTaken kept 82")

    # Keep the actual saves. Review one unchanged assignment and one deliberate rename.
    review = root / "world/data/wawelauth-names-review.json"
    entries = json.loads(names.read_text())
    retained = [row for row in entries if row["id"] == str(BETA)]
    names.write_text(json.dumps(retained))
    with running(root, args.java, 3, startup_error="Review existing player ownership"):
        require(json.loads(names.read_text()) == retained, "unapproved review changed ownership")
        plan = json.loads(review.read_text())
        rows = {UUID(row["uuid"]): row for row in plan["players"]}
        require(set(rows) == {ALPHA, moved} and not any(row["provider"] for row in rows.values())
                and not plan["approved"], "unapproved owner assignment")
    rows[ALPHA].update(provider="second", original="WaAlpha", name="WaAlpha")
    plan["approved"] = True
    board = root / "world/data/scoreboard.dat"
    before = names.read_bytes(), board.read_bytes()
    for attempt, provider, name, reason in ((4, "first", "WaRenamed", "scoreboard owner and provider"),
                                            (5, "second", "WaTaken", "WaTaken is occupied")):
        rows[moved].update(provider=provider, original="WaRenamed", name=name)
        review.write_text(json.dumps(plan))
        with running(root, args.java, attempt, startup_error="Review existing player ownership") as (_, log):
            require(reason in read(log), "unexpected review rejection")
            require((names.read_bytes(), board.read_bytes()) == before, "rejected review changed the world")
    print("Verified provider mismatch and occupied name leave directory and scoreboard unchanged", flush=True)
    rows[moved].update(provider="second", original="WaRenamed", name="WaRenamed")
    review.write_text(json.dumps(plan))
    with running(root, args.java, 6) as (process, log):
        require(not review.exists() and len(json.loads(names.read_text())) == 3, "incomplete review import")
        join(port, issuer, "WaOther", ALPHA, "first", "different provider")
        def check_restored_player(_complete):
            wait(lambda: "WaAlpha joined the game" in read(log), "reviewed player", process)
            reply = commands(process, log, "execute as @a[team=restored] if score @s kept matches 37 run say wa-restored")
            require("wa-restored" in reply, "team or score did not survive the reviewed restore")

        join(port, issuer, "WaAlpha", ALPHA, "second", playing=check_restored_player)
        wait(lambda: "WaAlpha left the game" in read(log), "reviewed player release", process)

        def check_renamed_player(_complete):
            wait(lambda: "WaRenamed[/" in read(log), "renamed player", process)
            reply = commands(process, log,
                             "execute as @a[team=moved] if score @s kept matches 19 run say wa-moved",
                             "execute as WaRenamed run trigger button add 1",
                             "execute if score WaRenamed button matches 1 run say wa-trigger")
            require("wa-moved" in reply and "wa-trigger" in reply, "lost team, score or enabled trigger: " + reply[-500:])

        join(port, issuer, "WaRenamed", moved, "second", playing=check_renamed_player)
        print("Verified ownership review, retained and renamed players, teams, scores and trigger state", flush=True)

    with running(root, args.java, 7) as (process, log):
        result = commands(process, log, "team list moved",
                          "execute if score WaRenamed kept matches 19 if score WaRenamed button matches 1 "
                          "unless score WaOld kept matches 19 if score #fixture kept matches 71 "
                          "if score WaTaken kept matches 82 run say wa-persisted")
        require("wa-persisted" in result and "WaRenamed" in result and "WaOld" not in result, "incorrect saved board")
        guest = UUID("88d226fe-e885-489e-b91f-d13b609323cf")
        join(port, issuer, "WaTaken", guest, "first", "WaTaken_2")
        if args.fabric:
            def renamed(profile, stream):
                properties = {}
                for _ in range(varint(profile)):
                    key, value = block(profile), block(profile)
                    require(profile.read(1) == b"\x00", "expected unsigned fixture properties")
                    properties[key] = value
                require(properties == {b"waFixture": b"example", b"wawelauth:original": b"WaTaken",
                                       b"wawelauth:issuer": providers[0]["sessionServerUrl"].encode()},
                        "wrong assigned profile hints")
                require(block(stream), "missing assigned player traffic")
                wait(lambda: "WaTaken_2 joined the game" in read(log), "assigned name admission", process)
            join(port, issuer, "WaTaken", guest, "first", assigned="WaTaken_2", proxy=renamed)
            wait(lambda: "WaTaken_2 left the game" in read(log), "assigned name release", process)
            join(port, issuer, "WaTaken", guest, "first", "WaTaken_2")
            print("Verified Fabric assigned-name negotiation is per connection")
        print("Verified second restart, fake players and unowned score protection", flush=True)


def commands(process, log, *lines):
    marker = "wa-check-" + secrets.token_hex(5)
    start = len(read(log))
    process.stdin.write("\n".join((*lines, "say " + marker)) + "\n")
    process.stdin.flush()
    wait(lambda: marker in read(log)[start:], "console round trip", process, 15)
    output = read(log)[start:]
    require("unexpected error" not in output.lower() and "exception" not in output.lower(), "command failed: " + output[-500:])
    return output


def replay_commands(root, args, issuer):
    providers = [{"name": key, "sessionServerUrl": f"http://{HOST}:{issuer.server_port}/{key}"}
                 for key in ("first", "second")]
    port = prepare(root, args, providers)
    # A restored world with two providers sharing an original name. The profile cache predates the assignments.
    players = {ALPHA: "WaAlpha", BETA: "WaAlpha_2"}
    owners = root / "world/data/wawelauth-names.json"
    owners.parent.mkdir(parents=True)
    owners.write_text(json.dumps([dict(id=str(uid), issuer=provider["sessionServerUrl"], original="WaAlpha", name=name)
                                  for (uid, name), provider in zip(players.items(), providers)]))
    cache = root / "usercache.json"
    stale = [dict(name=name, uuid=str(BETA), expiresOn="2050-01-01 00:00:00 +0000")
             for name in ("WaAlpha", "WaUnknown")]
    cache.write_text(json.dumps(stale))

    newcomer = UUID("02fd425d-cc33-4c00-9ba9-ff597fce3815")
    players[newcomer] = "WaNew"
    issuer.lookup_started = Event()
    issuer.release_lookup = Event()
    issuer.queries = []
    issuer.profiles = {(route, "wanew"): ("WaNew", newcomer) for route in ("first", "second")}
    issuer.profiles["first", "waslow"] = ("WaSlow", newcomer)
    issuer.profiles["first", "wamissing"] = ("WrongPlayer", newcomer)
    issuer.profiles["second", "waalpha"] = ("WaAlpha", BETA)

    def check(filename, *expected):
        rows = json.loads((root / (filename + ".json")).read_text())
        found = [(UUID(row["uuid"]), row["name"]) for row in rows]
        require(sorted(found) == sorted((uid, players[uid]) for uid in expected), f"{filename}: wrong targets {found}")

    with running(root, args.java, 1) as (process, log):
        result = commands(process, log, "op waalpha", "whitelist add WAALPHA_2", "ban WaAlpha_2 fixture",
                          "op WaUnknown")
        check("ops", ALPHA)
        check("whitelist", BETA)
        check("banned-players", BETA)
        require(result.count("That player does not exist") == 1, "unassigned cache entry resolved")
        commands(process, log, "team add first", "team add second", "team join first WaAlpha",
                 "team join second WaAlpha_2", "scoreboard objectives add points dummy",
                 "scoreboard players set WaAlpha points 13", "scoreboard players set WaAlpha_2 points 29",
                 "scoreboard players set #fixture points 7", "scoreboard objectives add elapsed minecraft.custom:minecraft.play_time")
        def resolve(line, expected):
            start = len(read(log))
            commands(process, log, line)
            wait(lambda: expected in read(log)[start:], line, process, 10)

        commands(process, log, "op WaSlow@first")
        wait(issuer.lookup_started.is_set, "pending external lookup", process, 5)
        try:
            reply = commands(process, log, "op WaSlow@first", "deop WaSlow@first", "op WaNew@unknown")
            require(all(message in reply for message in ("Already looking up", "Canceled pending", "Unknown provider")),
                    "unexpected pending command results")
        finally:
            issuer.release_lookup.set()
        resolve("op WaMissing@first", "Provider could not confirm")
        check("ops", ALPHA)
        resolve("op WaAlpha@second", "Made WaAlpha_2 a server operator")
        check("ops", ALPHA, BETA)
        commands(process, log, "deop WaAlpha@second")
        resolve("op wanew@SeCoNd", "Made WaNew a server operator")
        resolve("whitelist add WaNew@first", "different provider")
        resolve("whitelist add WaNew@second", "Added WaNew to the whitelist")
        resolve("ban WaNew@second fixture reason", "fixture reason")
        check("ops", ALPHA, newcomer)
        check("whitelist", BETA, newcomer)
        check("banned-players", BETA, newcomer)
        require(len(json.loads(read(owners))) == 2, "a grant reserved a name before login")
        require(any(row["reason"] == "fixture reason" and UUID(row["uuid"]) == newcomer
                    for row in json.loads(read(root / "banned-players.json"))), "lost qualified ban reason")
        issuer.profiles.clear()
        issuer.queries.clear()

        def saved_targets(complete):
            wait(lambda: "WaAlpha joined the game" in read(log), "operator before restart", process)
            for command in ("deop", "whitelist remove", "pardon"):
                require(complete(f"/{command} WaN") == {f"/{command} WaNew@second"},
                        "pre-join suggestion must include its provider for " + command)
            require(complete("/pardon WaAlpha@") == {"/pardon WaAlpha@second"}, "lost original ban name")
            require(complete("/pardon WaA") == {"/pardon WaAlpha_2"}, "lost assigned ban name")
            require(not issuer.queries, "saved-list suggestions contacted a provider")

        join(port, issuer, "WaAlpha", ALPHA, "first", playing=saved_targets)
        wait(lambda: "WaAlpha left the game" in read(log), "operator release", process)
        print("Verified saved-list suggestions, stale cache, omitted cache entry and unknown name", flush=True)

    cache.unlink(missing_ok=True)
    with running(root, args.java, 2) as (process, log):
        def run(*lines):
            return commands(process, log, *lines)

        check("ops", ALPHA, newcomer)
        check("whitelist", BETA, newcomer)
        check("banned-players", BETA, newcomer)
        join(port, issuer, "WaNew", newcomer, "first", "different provider")
        run("pardon WaNew@second", f"deop {newcomer}")
        check("ops", ALPHA)
        check("banned-players", BETA)
        join(port, issuer, "WaNew", newcomer, "second")
        wait(lambda: "WaNew left the game" in read(log), "new player release", process)
        run("whitelist remove WaNew@second")
        require(not issuer.queries, "removal contacted the provider")
        print("Verified provider grants before login, restart, issuer conflict, admission and offline removals", flush=True)
        run("deop WaAlpha", "whitelist remove waalpha_2", "pardon WAALPHA_2")
        for filename in ("ops", "whitelist", "banned-players"):
            check(filename)
        run("execute run op WaAlpha_2", "whitelist add WaAlpha", "ban WaAlpha")
        check("ops", BETA)
        check("whitelist", ALPHA)
        check("banned-players", ALPHA)
        run("pardon WaAlpha", "deop WaAlpha_2")
        check("ops")
        check("banned-players")
        for name, points in (("WaAlpha", 13), ("WaAlpha_2", 29), ("#fixture", 7)):
            reply = run(f"execute if score {name} points matches {points} run say wa-points-ok")
            require("wa-points-ok" in reply, "wrong score after restart for " + name)
        for team, name in zip(("first", "second"), players.values()):
            reply = run("team list " + team)
            require(re.search(r"\b" + name + r"\b", reply), "wrong team after restart: " + reply[-400:])

        def online(complete):
            wait(lambda: "WaAlpha joined the game" in read(log), "online target", process)
            require(not complete("/op WaNew@"), "non-operator received op targets")
            require(complete("/msg WaAlpha@") == {"/msg WaAlpha@first"}, "wrong live issuer")
            reply = run("op @a[team=first]", "execute if score @a[limit=1] points matches 13 run say wa-live-ok")
            check("ops", ALPHA)
            require("wa-live-ok" in reply, "online score or team mismatch")
            for partial, expected in (
                    ("/op WaNew@", {"first", "second"}), ("/whitelist add WaNew@s", {"second"}),
                    ("/ban WaNew@F", {"first"}), ("/deop WaAlpha@", {"first"}),
                    ("/whitelist remove WaAlpha@", {"first"}), ("/execute as WaAlpha@f", {"first"})):
                suggestions = complete(partial)
                require(suggestions == {partial.split("@")[0] + "@" + label for label in expected},
                        f"wrong completions for {partial}: {suggestions}")
            require("/deop WaAlpha" in complete("/deop Wa"), "lost assigned name completion")
            reply = run("execute as waalpha@FIRST if score @s points matches 13 run say wa-qualified-ok",
                        "execute as WaAlpha@second run say wa-wrong-issuer",
                        "execute as WaAlpha@unknown run say wa-unknown-issuer",
                        "experience add WaAlpha@first 3 points", "experience query WaAlpha points")
            require("wa-qualified-ok" in reply and "wa-wrong-issuer" not in reply and "wa-unknown-issuer" not in reply
                    and "3 experience points" in reply, "wrong live command target: " + reply[-600:])
            require(not issuer.queries, "completion or online commands contacted a provider")
            print("Verified live qualified targets and command completions over the play connection", flush=True)
            run("deop waalpha")
            check("ops")
            wait(lambda: "wa-ticks-ok" in run("execute if score WaAlpha elapsed matches 1.. run say wa-ticks-ok"),
                 "automatic play time for assigned name", process, 5)

        join(port, issuer, "WaAlpha", ALPHA, "first", playing=online)
        wait(lambda: "WaAlpha left the game" in read(log), "player release", process)
        join(port, issuer, "WaAlpha", ALPHA, "second", "different provider")
        print("Verified empty cache, selectors, live and offline commands, teams and scores", flush=True)

    # A dedicated server with WA installed but no providers must retain vanilla lookup.
    control = root / "control"
    control.mkdir()
    prepare(control, args, [])
    (control / "config/wawelauth/fallback-servers.json").unlink()
    (control / "usercache.json").write_text(json.dumps(stale[:1]))
    with running(control, args.java, 3, wa=False) as (process, log):
        commands(process, log, "op WaAlpha", "team add plain", "team join plain WaAlpha")
        rows = json.loads((control / "ops.json").read_text())
        require([UUID(row["uuid"]) for row in rows] == [BETA], "inactive WA changed vanilla lookup")
    with gzip.open(control / "world/data/scoreboard.dat", "rb") as saved:
        board = saved.read()
        require(b"WaAlpha" in board and b"WawelAuthOwnersV1" not in board, "inactive WA altered the saved board")
    print("Verified vanilla cache lookup and scoreboard with WA inactive", flush=True)


def replay_local(root, args, issuer):
    """Real WA account routes share the TCP port with Minecraft, including after restart."""
    port = prepare(root, args, [])
    config = root / "config/wawelauth"
    fallback = config / "fallback-servers.json"
    fallback.unlink()
    origin = f"https://{HOST}:{port}"
    settings = dict(wawelAuthEnabled=True, enableLocalAuth=True, publicBaseUrl=origin,
                    apiRoot="accounts", registration={"policy": "INVITE_ONLY"},
                    admin={"enabled": True, "token": secrets.token_urlsafe()})
    (config / "server.json").write_text(json.dumps(settings))
    properties = root / "server.properties"
    properties.write_text(read(properties).replace("white-list=true", "white-list=false")
                          + "max-players=37\nmotd=WA public fixture\n")
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    user = dict(username="WaLocal", password=secrets.token_urlsafe())

    def request(path, body=None, expected=200):
        conn = http.client.HTTPSConnection(HOST, port, context=context, timeout=15)
        try:
            conn.request("POST" if body else "GET", "/accounts" + path, json.dumps(body) if body else None,
                         headers={"Content-Type": "application/json"})
            response = conn.getresponse()
            raw = response.read()
            require(response.status == expected, f"{path} returned {response.status}")
            require(response.getheader("X-Authlib-Injector-API-Location") == "/accounts", "wrong API location")
            return json.loads(raw) if raw else None
        finally:
            conn.close()

    def public(path, expected=200):
        with closing(http.client.HTTPSConnection(HOST, port, context=context, timeout=10)) as conn:
            conn.request("GET", path)
            response = conn.getresponse()
            require(response.status == expected, f"public route {path} returned {response.status}")
            return response.read()

    def access(add):
        headers = {"Content-Type": "application/json"}

        def panel(path, data=None, expected=200):
            with closing(http.client.HTTPSConnection(HOST, port, context=context, timeout=10)) as conn:
                conn.request("POST" if data is not None else "GET", "/api/wawelauth/admin/" + path,
                             json.dumps(data) if data is not None else None, headers=headers)
                response = conn.getresponse()
                raw = response.read()
                require(response.status == (204 if path == "logout" else expected), f"{path} returned {response.status}")
                return json.loads(raw) if raw else None

        require(public("/admin") and public("/admin/logo-dragon-outline.png").startswith(b"\x89PNG"),
                "missing administration assets")
        headers["X-WawelAuth-Admin-Session"] = panel("login", {"token": settings["admin"]["token"]})["sessionToken"]
        try:
            users = {u["username"]: u for u in panel("users")["users"]}
            require(users["WaEnrolled"]["twoFactorEnabled"] is True, "missing enrollment on admin panel")
            target = users["WaReset"]
            require(target["canResetFactor"] == (not add), "unexpected reset permission")
            endpoint = "users/" + target["uuid"] + "/reset-factor"
            if add:
                panel(endpoint, {}, 403)
            else:
                pending = panel(endpoint, {})
                require("confirmation" in pending, "reset missing explicit confirmation")
                require(panel(endpoint, pending).get("reset"), "reset failed")
                current = {u["username"]: u for u in panel("users")["users"]}["WaReset"]
                require(not current["twoFactorEnabled"] and current["uuid"] == target["uuid"], "wrong reset result")
                require(request("/authserver/authenticate", reset_user).get("accessToken"), "password changed")
                require(users["WaLocal"]["twoFactorEnabled"] is False, "unenrolled player marked enrolled")
            for group in ("whitelist", "ops"):
                if add:
                    panel(group + "/add", dict(username="WaEnrolled", provider="local"))
                [entry] = panel(group)["entries"]
                require(entry["name"] == "WaEnrolled" and entry["provider"] == "local", "wrong permission owner")
                if not add:
                    panel(group + "/remove", dict(uuid=entry["uuid"]))
                    require(not panel(group)["entries"], "permission removal failed")
        finally:
            panel("logout", {})
        print("Verified panel permissions", "before first join" if add else "after restart and removal")

    def play(process, log, identity):
        login = request("/authserver/authenticate", user)
        require(UUID(login["selectedProfile"]["id"]) == identity, "wrong selected profile")

        def local_join(server_id):
            request("/sessionserver/session/minecraft/join",
                    dict(accessToken=login["accessToken"], selectedProfile=identity.hex, serverId=server_id), 204)

        join(port, issuer, user["username"], identity, None, local_join=local_join)
        wait(lambda: "WaLocal left the game" in read(log), "local player release", process)

    def announcement():
        require("angellib" not in status(port, False), "ordinary ping received WA data")
        payload = status(port, True)["angellib"]["wawelauth"]
        require(payload["localAuthSupported"] and payload["localAuthApiRoot"] == origin + "/accounts",
                "missing local issuer")
        metadata = request("/")
        require(payload["localAuthPublicKeyBase64"] in metadata["signaturePublickey"], "wrong local signing key")
        require(metadata["meta"]["wawelauth"]["factorVersion"] == 1, "missing factor support")
        return payload

    with running(root, args.java, 1) as (process, log):
        context.load_verify_locations(cadata=(config / "data/https-cert.der").read_bytes())
        first = announcement()
        public("/__server-info", 404)
        require(not (config / "public-page").exists(), "public page seeded without opt-in")
        def command(text, marker):
            offset = len(read(log))
            process.stdin.write("wawelauth " + text + "\n")
            process.stdin.flush()
            wait(lambda: marker in read(log)[offset:], "admin command " + text.split()[0], process, 15)
            return read(log)[offset:]

        command("test", "[Concurrency Test] ALL TESTS PASSED")
        command("factors status", "Factor key path")
        from factors import enroll
        enrolled = dict(username="WaEnrolled", password=secrets.token_urlsafe())
        command("register WaEnrolled " + enrolled["password"], "Registered user 'WaEnrolled'")
        finish = enroll(request, enrolled, origin + "/accounts")
        reset_user = dict(username="WaReset", password=secrets.token_urlsafe())
        command("register WaReset " + reset_user["password"], "Registered user 'WaReset'")
        enroll(request, reset_user, origin + "/accounts")
        prompt = command("factors reset WaReset", "Confirm within 60 seconds")
        confirmation = re.search(r"wawelauth factors reset WaReset ([0-9a-f]{8})", prompt).group(1)
        command("factors reset WaReset " + confirmation, "Reset 2FA for WaReset")
        enroll(request, reset_user, origin + "/accounts")
        command("factors rotate", "Rotated factor key")
        access(True)
        command("names preview", "WA names: 0 assigned, 0 renamed")
        command("invite create 0", "Invite uses must")
        created = command("invite create 1", "Created invite")
        code = re.search(r"Created invite: ([A-Za-z0-9-]+)", created).group(1)
        command("invite list", "Invites (1)")
        identity = UUID(request("/api/wawelauth/register", dict(user, inviteToken=code))["id"])
        commands(process, log, "whitelist add WaLocal@local", "op WaLocal@self", "ban WaLocal@LocalAuth fixture")
        for granted in (True, False):
            for filename in ("ops", "whitelist", "banned-players"):
                rows = json.loads(read(root / (filename + ".json")))
                require(any(UUID(row["uuid"]) == identity for row in rows) == granted, "bad local " + filename)
            if granted:
                commands(process, log, "pardon WaLocal@WawelAuth", "deop WaLocal@local", "whitelist remove WaLocal@self")
        print("Verified local provider commands before login", flush=True)
        command("invite purge", "Purged fully consumed invites")
        command("invite list", "No invites.")
        extra = command("invite create unlimited", "Created invite")
        command("invite delete " + re.search(r"Created invite: ([A-Za-z0-9-]+)", extra).group(1), "Deleted invite")
        command("invite list", "No invites.")
        play(process, log, identity)
        command("names preview", "WA names: 1 assigned, 0 renamed")
        print("Verified admin commands and invite-only registration")
    names = root / "world/data/wawelauth-names.json"
    require(json.loads(read(names))[0]["issuer"] == "local", "lost local issuer")
    require((root / "world/playerdata" / f"{identity}.dat").is_file(), "missing local player save")
    provider = dict(name="first", sessionServerUrl=f"http://{HOST}:{issuer.server_port}/first")
    fallback.write_text(json.dumps({"fallbackServers": [provider]}))
    settings["admin"]["factorReset"] = "CONSOLE_AND_PANEL"
    settings.update(enablePublicPage=True, enablePublicInfoApi=True, publicPagePath="/welcome")
    (config / "server.json").write_text(json.dumps(settings))
    with running(root, args.java, 2) as (process, log):
        second = announcement()
        site = json.loads(public("/welcome/__server-info"))
        require(site["branding"]["minecraftVersion"] == "1.20.1" and "modlist" not in site
                and site["links"].get("admin") == "/admin", "wrong game branding or unexpected public information")
        require(site["server"]["maxPlayers"] == 37 and site["server"]["motd"] == "WA public fixture",
                "wrong startup player limit or MOTD")
        require(site["server"]["registration"]["id"] == "INVITE_ONLY", "wrong registration policy")
        require(b"apiRootValue" in public("/welcome") and b"/welcome/__server-info" in public("/welcome/app.js")
                and public("/welcome/logo-dragon-outline.png").startswith(b"\x89PNG"), "missing public page assets")
        print("Verified public page opt-in, custom mount, branding, assets and registration status")
        access(False)
        finish(root)
        require(first["localAuthPublicKeyBase64"] == second["localAuthPublicKeyBase64"], "changed signing key")
        require(second["acceptedProviderDescriptors"][0]["name"] == "first", "missing external issuer")
        play(process, log, identity)
        join(port, issuer, "WaExternal", ALPHA, "first")
        wait(lambda: "WaExternal joined the game" in read(log), "external player", process)
    require(len(json.loads(read(names))) == 2, "incorrect mixed owner count")


def arguments(parser, *, allow_fabric=False):
    if allow_fabric:
        parser.add_argument("--fabric", action="store_true", help="use Fabric with the modules bundled in WA")
        parser.add_argument("--fabric-api", type=lambda s: Path(s).resolve(strict=True),
                            help="also install the full Fabric API jar (implies --fabric)")
    for option in ("runtime", "eula", "wa", "java"):
        parser.add_argument("--" + option, required=True, type=lambda value: Path(value).resolve(strict=True))
    args = parser.parse_args()
    args.fabric = allow_fabric and (args.fabric or args.fabric_api is not None)
    if not getattr(args, "live_plugin", None):
        if args.fabric:
            for name in ("fabric-server-launch.jar", "server.jar", "libraries"):
                require((args.runtime / name).exists(), "missing Fabric runtime file " + name)
        else:
            require((args.runtime / ARGS).is_file(), "supply an installed Forge 47.4.29 runtime")
    require("eula=true" in read(args.eula).splitlines(), "supply an accepted EULA file")
    return args


@contextmanager
def fixture(handler):
    with tempfile.TemporaryDirectory(prefix="wa-1201-") as tmp, HTTPServer((HOST, 0), handler) as issuer:
        root = Path(tmp)
        issuer.joins, issuer.lookups = {}, []
        issuer.expected_ip = [HOST]
        worker = Thread(target=issuer.serve_forever, daemon=True)
        worker.start()
        try:
            yield root, issuer
        finally:
            issuer.shutdown()
            worker.join()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--local-auth", action="store_true", help="host Local Auth on the game port")
    mode.add_argument("--commands", action="store_true", help="verify assigned moderation targets, teams and scores")
    args = arguments(parser, allow_fabric=True)
    with fixture(Provider) as (root, issuer):
        run = replay_commands if args.commands else replay_local if args.local_auth else replay
        run(root, args, issuer)
    print("PASS: 1.20.1 joins, ownership and cleanup")


if __name__ == "__main__":
    main()
