"""Exercise online authentication and offline forwarding controls on loopback proxies."""
from contextlib import closing, contextmanager
from dataclasses import dataclass
import base64
import hashlib
from http.client import HTTPConnection
import io
import json
from pathlib import Path
import re
import shutil
import time
import uuid

from forge import (CRUCIBLE, HOST, Distribution, Server, arguments, offline_uuid, prepare_server,
                   private_game, read, require, run, wait)
from fixture_network import BACKENDS, CACHE, NETWORKS, PROXY, stage_libraries
from plugin_forms import select, screen
from proxy_fixture import VELOCITY, Velocity, install_plugin, port, velocity, velocity_plugin

TRAVERTINE = Distribution("Travertine", "travertine-1.16-191.jar", (),
                          "e2d76d6daa9fb237602d2ac9a70b25f02c46abc005cb8adf78fa9881f6bf9763")
SEND = Distribution("cmd_send", "cmd_send-1.16-191.jar", (),
                    "338c393e8f543c746b1f9c62234733c4ec06d7dfb266c890ff60d524de381a41")
NAME = "WaAlpha"


@dataclass(frozen=True)
class Profile:
    identity: str
    texture: str = ""
    signature: str = ""
    name: str = NAME  # Expected on the proxy and backend. Never published as an assignment.
    original: str = NAME

    @property
    def color(self):
        return "336699" if self.name in (NAME, "Jack") else "dd6622"

    def publish(self, path):
        (path / (self.original + ".profile")).write_text("\n".join(
            (self.original, self.identity, self.texture, self.signature)))

    def evidence(self, allowed, verified=None):
        props = "0 none"
        if verified:
            props = "1 " + verified
        elif self.texture:
            raw = (self.texture + "." + self.signature).encode()
            props = "1 " + base64.b64encode(hashlib.sha256(raw).digest()).decode()
        return f"{self.name} {self.identity} {str(allowed).lower()} {props}"


def issue_profile(c, issuer, name=NAME, *, assigned=None):
    from PIL import Image

    marker = ""
    if name == "Jack":
        marker = " blue" if assigned == "Jack" else " orange"
    c.action(f"proxyissuer {issuer.port}{marker}")
    identity = issuer.identity(name)
    require(c.action("pick") == identity and identity != offline_uuid(name), "wrong WA account")
    compact = uuid.UUID(identity).hex
    base = f"http://{HOST}:{issuer.port}/auth"
    with closing(HTTPConnection(HOST, issuer.port, timeout=15)) as http:
        def get(path):
            http.request("GET", "/auth" + path)
            response = http.getresponse()
            require(response.status == 200, f"{path} returned {response.status}")
            return response.read()

        result = json.loads(get(f"/sessionserver/session/minecraft/profile/{compact}?unsigned=false"))
        require(result["name"] == name and uuid.UUID(result["id"]).hex == compact, "wrong WA profile")
        prop, = [p for p in result["properties"] if p["name"] == "textures"]
        payload = json.loads(base64.b64decode(prop["value"]))
        url = payload["textures"]["SKIN"]["url"]
        require(prop["signature"] and url.startswith(base + "/textures/"), "missing signed local skin")
        skin = get(url[len(base):])
        profile = Profile(identity, prop["value"], prop["signature"], assigned or name, name)
        require(bytes(Image.open(io.BytesIO(skin)).convert("RGB").getpixel((10, 10))).hex() == profile.color,
                "wrong skin")
        return profile


def backend(root, args, name, operator, mods):
    server = Server(root / name, args.java, port(), "stock", CRUCIBLE)
    if args.admission:
        from backend_admission import configure
        prepare_server(args.runtime, server.root, server.port, mods, "disabled", CRUCIBLE)
        if args.split_hosts:
            server.host = BACKENDS[name]
            if NETWORKS:
                server.launch_prefix = ("nsenter", "--net", "--target", NETWORKS[name])
            properties = server.root / "server.properties"
            properties.write_text(properties.read_text().replace(f"server-ip={HOST}", f"server-ip={server.host}"))
            server.jvm_args += (f"-Dwawelauth.proxyAddress={PROXY}",)
        configure(server)
    else:
        prepare_server(args.runtime, server.root, server.port, None, "stock", CRUCIBLE)
    (server.root / "spigot.yml").write_text("config-version: 8\nsettings:\n  bungeecord: true\n")
    if operator:
        (server.root / "ops.json").write_text(json.dumps([dict(uuid=operator, name=NAME, level=1)]))
    install_observer(server, args)
    return server


def install_observer(server, args):
    cp = [server.root / CRUCIBLE.jar, *server.root.glob("libraries/net/minecraft/server/*/*.jar"),
          *server.root.glob("libraries/com/google/guava/guava/*/*.jar")]
    dependency = "depend: [PermissionsEx]\n" if args.permissions_ex else ""
    install_plugin(server.root, args, "ForwardingObserver", cp, "plugin.yml",
                   "name: ForwardingObserver\nversion: '1'\nmain: harness.ForwardingObserver\n"
                   f"{dependency}"
                   "permissions:\n  wa.fixture:\n    default: op\n")


class Travertine(Server):
    def console(self, line):
        super().console("end" if line == "stop" else line)

    @contextmanager
    def running(self, generation):
        with self.launch(generation):
            wait(lambda: f"Listening on /{HOST}:{self.port}" in read(self.log), "Travertine ready", self.process)
            self.login_offset = 0
            self.expected_refusals = 0
            for plugin in (self.plugin, "cmd_send"):
                require("Enabled plugin " + plugin in read(self.log), "missing " + plugin)
            if self.plugin == "TravertineOnline":
                require("WA online verifier ready" in read(self.log), "missing verification endpoint")
            print("Travertine ready")
            yield self
        require("ERROR]" not in read(self.log) and "SEVERE]" not in read(self.log),
                "Travertine error during the run")
        require(self.process.returncode == 0, "Travertine shutdown")


def travertine(root, args, first, second):
    server = Travertine(root, args.java, port(), "stock", TRAVERTINE)
    root.mkdir()
    private_game(root, root)
    shutil.copyfile(args.proxies / TRAVERTINE.jar, root / TRAVERTINE.jar)
    TRAVERTINE.verify(root)
    server.plugin = "TravertineOnline" if args.online else "TravertineProfile"
    if args.online:
        url = f"http://{HOST}:{port()}/session/minecraft/hasJoined?username=%s&serverId=%s%s"
        server.jvm_args += ("-Dwaterfall.auth.url=" + url,)
    install_plugin(root, args, server.plugin, [root / TRAVERTINE.jar], "bungee.yml",
                   f"name: {server.plugin}\nversion: '1'\nmain: harness.{server.plugin}\n")
    shutil.copyfile(args.proxies / SEND.jar, root / "plugins" / SEND.jar)
    SEND.verify(root / "plugins")
    (root / "modules.yml").write_text("version: 2\nmodules: []\n")
    (root / "config.yml").write_text(f"""online_mode: {str(args.online).lower()}
ip_forward: true
connection_throttle: -1
listeners:
- host: {HOST}:{server.port}
  priorities: [first]
  forced_hosts: {{"first.invalid": first}}
  force_default_server: true
  query_enabled: false
servers:
  first:
    address: {first.host}:{first.port}
  second:
    address: {second.host}:{second.port}
""")
    return server


def visit(c, network, target, profile, allowed, join, *, selected=None, announced=False, issuer=None, xp=0):
    name = profile.name
    start = len(read(c.output))
    offset = len(read(target.log))
    if join:
        # Both clients share loopback. Respect Velocity's default three-second interval per address.
        if isinstance(network, Velocity):
            time.sleep(max(0, network.next_login - time.monotonic()))
        c.action("join")
    else:
        network.console(f"send {name} {target.root.name}")

    verify_visit(c, network, target, profile, allowed, start, offset, selected=selected,
                 announced=announced, issuer=issuer, xp=xp)
    if join and isinstance(network, Velocity):
        network.next_login = time.monotonic() + 3


def verify_visit(c, network, target, profile, allowed, start, offset, *, selected=None, announced=False, issuer=None, xp=0):
    name = profile.name

    def arrived():
        match = re.search(r"Forwarded (.+)", read(target.log)[offset:])
        return match and match.group(1).strip()

    try:
        evidence = wait(arrived, "Bukkit join on " + target.root.name, target.process, 25)
    except TimeoutError as error:
        raise TimeoutError(f"{error}, client disconnect screen: {c.action('disconnect')}") from error
    verified = None
    if hasattr(network, "forwarded_textures"):
        digest = evidence.rsplit(" ", 1)[-1]
        require(re.fullmatch(r"[A-Za-z0-9+/]{43}=", digest), "missing signed texture fingerprint")
        verified = network.forwarded_textures.setdefault(profile.identity, digest)
    elif issuer:
        from proxy_pair import verified_texture
        verified = verified_texture(read(network.log)[network.login_offset:], profile, issuer)
    require(evidence == profile.evidence(allowed, verified), "wrong Bukkit profile or permission: " + evidence)
    wait(lambda: f"[CHAT] {name} joined the game." in read(c.output)[start:], "new client world", c.process)
    c.expect(name, xp, selected or profile.identity)
    reply = c.action("loginreply")
    require(reply == name + " " + profile.identity, "wrong proxy login reply: " + reply)
    if not announced:
        require(c.action("source " + profile.identity) == "absent", "unexpected provider announcement")
    if profile.texture and not selected:
        wait(lambda: c.action("skin " + profile.identity) == profile.color, "WA skin pixel", c.process, 15)
    screen(c)
    print(target.root.name, evidence)


def roundtrip(c, network, first, second, profile, privileged):
    visit(c, network, first, profile, privileged, True)
    visit(c, network, second, profile, False, False)
    visit(c, network, first, profile, privileged, False)
    c.action("leave")
    require(c.action("observe") == "absent", "client still connected")
    for backend in (first, second):
        path = backend.root / "world/playerdata" / (profile.identity + ".dat")
        wait(lambda: path.is_file(), "player save on " + backend.root.name, backend.process)


def scenario(root, args, c, dist):
    if args.existing_worlds:
        from velocity_worlds import replay
        return replay(root, args, c, dist)

    issuer = Server(root / "issuer", args.java, port(), "local", dist)
    prepare_server(args.runtime, issuer.root, issuer.port, c.game / "mods", "local", dist)
    if args.admission:
        from backend_admission import configure, provision
        provision(root, args.split_hosts, rotate=bool(args.velocity_plugin))
    with issuer.running(1):
        first = backend(root, args, "first", None if args.online else offline_uuid(NAME), c.game / "mods")
        with first.running(1):
            second = backend(root, args, "second", None, c.game / "mods")
            path = root / "proxy"
            if args.velocity_plugin:
                from velocity_release import prepare, replay
                network = prepare(path, args, first, second)
                return replay(root, args, network, first, second, issuer, c)
            with second.running(1):
                if args.split_hosts:
                    from backend_admission import check_peers
                    check_peers(first, second)
                if args.proxy == "velocity":
                    plugin = "VelocityOnline" if args.online else "VelocityProfile"
                    expected = ("Loaded plugin " + plugin.lower(),)
                    if args.online:
                        expected += ("WA online verifier ready",)
                    network = velocity(path, args, first, second, "LEGACY", expected, online=args.online)
                    velocity_plugin(path, args, plugin, [path / VELOCITY.jar])
                else:
                    network = travertine(path, args, first, second)
                if args.admission:
                    configure(network)
                if args.tabfaces:
                    from proxy_pair import replay
                    return replay(root, args, network, first, second, issuer, c)
                with network.running(1):
                    select(c, network, NAME)
                    roundtrip(c, network, first, second, Profile(offline_uuid(NAME)), True)
                    profile = issue_profile(c, issuer)
                    print("Verified WA profile and signed skin source")
                    profile.publish(path)
                    roundtrip(c, network, first, second, profile, False)
                    # Keep the proxy input fixed, but deliberately select the other WaAlpha.
                    c.action("proxyissuer offline")
                    require(c.action("pick") == offline_uuid(NAME), "wrong control account")
                    visit(c, network, first, profile, False, True, selected=offline_uuid(NAME))
                    c.action("leave")
                    require(c.action("observe") == "absent", "still connected after mismatch control")
                    print("Different UUIDs: client kept its selected identity, proxy and backend agreed")


if __name__ == "__main__":
    parser = arguments(__doc__, distribution=CRUCIBLE)
    parser.add_argument("--proxy", choices=("velocity", "travertine"), required=True)
    parser.add_argument("--proxies", type=Path, required=True)
    parser.add_argument("--proxy-java", type=Path, required=True)
    parser.add_argument("--velocity-plugin", type=lambda path: Path(path).resolve(strict=True),
                        help="install the standalone WA plugin instead of the Velocity fixture")
    parser.set_defaults(mode="forwarding")
    parser.add_argument("--tabfaces", type=lambda path: Path(path).resolve(strict=True),
                        help="run two simultaneous WA clients and check remote skins with this TabFaces jar")
    parser.add_argument("--same-name", action="store_true", help="use two Jack profiles and reverse the reconnect order")
    parser.add_argument("--online", action="store_true", help="authenticate both clients through the proxy and WA")
    parser.add_argument("--admission", action="store_true", help="require confirmation before loading backend data")
    parser.add_argument("--split-hosts", action="store_true", help="exercise three distinct loopback addresses")
    parser.add_argument("--existing-worlds", action="store_true",
                        help="rehearse a Velocity cutover on stopped copies of two standalone worlds")
    parser.add_argument("--permissions-ex", type=lambda path: Path(path).resolve(strict=True),
                        help="check PermissionsEx 1.22.10 UUID grants before and after the existing-world cutover")
    parser.add_argument("--world-mods", type=lambda path: Path(path).resolve(strict=True),
                        help="directory of pinned Galacticraft, EnderStorage and dependency jars for the cutover")
    parser.add_argument("--orbit", action="store_true",
                        help="move station owners to orbit and check saved dimensions through cutover and rollback")
    options = parser.parse_args()
    if options.orbit and not options.world_mods:
        parser.error("--orbit requires --world-mods")
    if options.permissions_ex and not options.existing_worlds:
        parser.error("--permissions-ex requires --existing-worlds")
    if options.world_mods and not options.permissions_ex:
        parser.error("--world-mods requires --permissions-ex and --existing-worlds")
    if options.existing_worlds and not options.velocity_plugin:
        parser.error("--existing-worlds requires --velocity-plugin")
    if options.velocity_plugin and (options.proxy != "velocity" or not options.admission or not options.same_name):
        parser.error("--velocity-plugin requires --proxy velocity --admission --same-name")
    if options.split_hosts and not options.admission:
        parser.error("--split-hosts requires --admission")
    if options.admission and not options.online:
        parser.error("--admission requires --online")
    if options.online and not options.tabfaces:
        parser.error("--online requires --tabfaces")
    if options.same_name and not options.tabfaces:
        parser.error("--same-name requires --tabfaces")
    if options.tabfaces:
        options.extra_mods = [options.tabfaces]
    if options.world_mods:
        from world_mods import jars
        options.extra_mods.extend(jars(options.world_mods))
    run(options, stage_libraries if CACHE and not NETWORKS else scenario)
