"""Private Quiclime fixture for the two-client Forge and Fabric LAN replay."""
import asyncio
from contextlib import contextmanager
from hashlib import sha256
import json
from pathlib import Path
import shutil
import subprocess
from threading import Event, Thread
import time
from types import SimpleNamespace

from aioquic.asyncio import QuicConnectionProtocol, serve
from aioquic.quic.configuration import QuicConfiguration

from forge import HOST, read, require, wait
from forge1201 import check_status, field
from https_fixture import loopback_certificate


FORGE = {
    "3313a4087661a2678dcf0c26f45bb5a44aed45ad7a36b86878f60bbe1defa6b3": "6.2.3",
    "e7201d52d3b0a25d3f3ae8e864259ed130bba1deccfce4332251981b0d7c1b7a": "5.5.4",
}
FABRIC = {
    "27a889a01c44d54cd05a2cec942b0e76f2fd05988060c1107f55bcdcf42818b5": "6.2.3",
    "9f9e5f59c6d5a660bea84fcac37553cac91fc034172abbed40393efe3d589a1a": "5.5.4",
}
NATIVE = "libnetty_quiche_linux_x86_64_74.so"


class Relay:
    def __init__(self, files, issuer, fabric):
        self.url = f"http://{HOST}:{issuer.server_port}/broker"
        self.pending = Event()
        self.release = Event()
        self.jar, self.native = map(Path, files)
        self.version = (FABRIC if fabric else FORGE).get(sha256(self.jar.read_bytes()).hexdigest())
        require(self.version, "expected e4mc 5.5.4 or 6.2.3 for the selected loader")
        require(sha256(self.native.read_bytes()).hexdigest() ==
                "96139aaf56d7193be493fbedec55013a215b7a5fd551cf2a624ff2440406f702", "unexpected e4mc native")
        self.assigned = self.closed = 0
        self.connection = None

    def install(self, game):
        shutil.copyfile(self.jar, game / "mods/e4mc.jar")
        cache = game.parent / ".e4mc_cache"
        cache.mkdir()
        shutil.copyfile(self.native, cache / NATIVE)
        config = game / "config/e4mc"
        config.mkdir()
        extra = "" if self.version == "5.5.4" else (
            "dialtoneHostEnabled = false\ndialtonePlayerEnabled = false\nhideDomainInChat = true\n")
        (config / "e4mc.toml").write_text(f'useBroker = true\nbrokerUrl = "{self.url}"\n' + extra)

    def broker(self, request):
        first = not self.pending.is_set()
        self.pending.set()
        if not self.release.wait(20):
            request.send_error(504)
            return
        body = json.dumps(dict(id="delayed" if first else "fixture", host=HOST, port=self.port)).encode()
        request.send_response(200)
        request.send_header("Content-Length", str(len(body)))
        request.end_headers()
        request.wfile.write(body)

    def stop_during_lookup(self, host):
        require(self.pending.wait(6), "no e4mc broker lookup")
        host.x("key", "Escape")
        host.click(840, 32)
        host.popup(98)
        host.click(350, 402)
        wait(lambda: "The world is no longer open to LAN" in read(host.client_log), "early stop", host.runner, 6)
        self.release.set()
        wait(lambda: "using relay delayed" in read(host.client_log), "delayed broker result", host.runner, 6)
        time.sleep(2)
        require(self.assigned == 0, "stopped world reopened through a late broker response")

    def control_game(self, host, root, args, client):
        try:
            host.click(480, 246)
            time.sleep(4)
            host.shot("create")
            host.click(480, 25)
            host.click(320, 95)
            host.click(744, 245)
            host.click(320, 505)
            wait(lambda: "WAStartup joined the game" in read(host.client_log), "control host", host.runner)
            time.sleep(1.6)
            host.x("key", "Escape")
            host.click(580, 305)
            host.shot("publish")
            host.click(320, 503)
            wait(lambda: self.assigned == 1, "stock e4mc publication", host.runner, 10)
            with client(root, args, self.tcp, [], "guest", host.runner, host.client_log) as guest:
                try:
                    for i, y in enumerate((242, 100), 1):
                        time.sleep(2)
                        guest.click(480, y)
                        guest.click(271, 450)
                        wait(lambda: guest.server_events("WaBeta joined the game") == i, "control join", host.runner, 15)
                        time.sleep(3)
                        guest.shot("play-" + str(i))
                        start = time.monotonic()
                        guest.disconnect("WaBeta", i)
                        print("Stock e4mc", "LAN" if i == 1 else "QUIC", "disconnect took",
                              round(time.monotonic() - start, 1), "s", flush=True)
                    require(guest.server_events("WaBeta[QuicStreamAddress") == 1, "missing relayed control")
                finally:
                    guest.shot("last")
                    guest.quit()
        finally:
            host.shot("last")
            host.leave_game()
            time.sleep(2)
            host.click(580, 410)

    async def control(self, connection, reader, writer):
        while True:
            size = (await reader.readexactly(1))[0]
            request = json.loads(await reader.readexactly(size))
            if request["kind"] == "request_domain_assignment":
                break
        self.connection = connection
        self.assigned += 1
        writer.write(field(json.dumps(dict(kind="domain_assignment_complete",
                                           domain=f"world{self.assigned}.test")).encode()))
        try:
            while True:
                await asyncio.sleep(2)
                await connection.ping()
        except ConnectionError:
            pass
        finally:
            writer.close()

    async def forward(self, reader, writer):
        async def copy(source, target):
            try:
                while data := await source.read(65536):
                    target.write(data)
                    await target.drain()
            except ConnectionError:
                # The host may close a stream with a status ping or guest still connected.
                pass

        if self.connection is None:
            writer.close()
            return
        remote, stream = await self.connection.create_stream()
        tasks = [asyncio.create_task(copy(reader, stream)), asyncio.create_task(copy(remote, writer))]
        try:
            await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
        finally:
            # A QUIC FIN alone leaves the host waiting for the rest of the TCP conversation.
            stream.transport.abort()
            writer.close()
            for task in tasks:
                task.cancel()
            await asyncio.gather(*tasks, return_exceptions=True)

    def check(self, host, index, provider):
        wait(lambda: self.assigned == index, "e4mc relay assignment", host.runner, 15)
        check_status(self.tcp, [dict(provider, sessionServerUrl=provider["apiRoot"] + "/sessionserver")],
                     fabric=host.args.fabric_client)

    def copy(self, host, index):
        host.click(605, 166)
        result = subprocess.check_output(["xclip", "-selection", "clipboard", "-o"], env=host.env, timeout=5)
        require(result == f"world{index}.test".encode(), "wrong e4mc address on private clipboard")
        host.shot("copied-" + str(index))


@contextmanager
def relay(root, args, issuer):
    fixture = issuer.relay = Relay(args.e4mc, issuer, args.fabric_client)
    args.fixture_trust, provision = loopback_certificate(root)
    provision(SimpleNamespace(db=root / "db/test"))
    config = QuicConfiguration(is_client=False, alpn_protocols=["quiclime"])
    config.load_cert_chain(root / "https/fullchain.pem", root / "https/privkey.pem")

    class Protocol(QuicConnectionProtocol):
        def __init__(self, *params, **kwargs):
            def stream(reader, writer):
                asyncio.create_task(fixture.control(self, reader, writer))
            super().__init__(*params, **dict(kwargs, stream_handler=stream))

        def quic_event_received(self, event):
            from aioquic.quic.events import ConnectionTerminated
            if isinstance(event, ConnectionTerminated) and self is fixture.connection:
                fixture.connection = None
                if event.error_code == 0:
                    fixture.closed += 1
            super().quic_event_received(event)

    runner = asyncio.Runner()
    loop = runner.get_loop()
    server = loop.run_until_complete(serve(HOST, 0, configuration=config, create_protocol=Protocol))
    fixture.port = server._transport.get_extra_info("sockname")[1]
    tcp = loop.run_until_complete(asyncio.start_server(fixture.forward, HOST, 0))
    fixture.tcp = tcp.sockets[0].getsockname()[1]
    thread = Thread(target=loop.run_forever)
    thread.start()
    try:
        yield fixture
    finally:
        fixture.release.set()
        loop.call_soon_threadsafe(loop.stop)
        thread.join()
        tcp.close()
        server.close()
        runner.close()
