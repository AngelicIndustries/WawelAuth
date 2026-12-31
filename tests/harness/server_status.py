"""Read protocol 5 status replies from a disposable loopback server."""
from io import BytesIO
import json
import socket

from fixture_network import BACKENDS, OTHER, PROXY


def varint(stream):
    value = 0
    for shift in range(0, 35, 7):
        byte = stream.read(1)
        if not byte:
            raise EOFError("incomplete status response")
        value |= (byte[0] & 127) << shift
        if byte[0] < 128:
            return value
    raise ValueError("invalid status length")


def read_status(stream):
    length = varint(stream)
    raw = stream.read(length)
    if len(raw) != length or stream.read(1):
        raise ValueError("status size mismatch")
    status = json.loads(raw)
    angel = status.get("angellib", {})
    wa = angel.get("wawelauth")
    if wa is None:
        return "none", status.get("players", {})
    if type(wa["localAuthSupported"]) is not bool:
        raise ValueError("expected a boolean localAuthSupported")
    return ("local" if wa["localAuthSupported"] else "disabled"), status.get("players", {})


def status_packets(port, angel, *, legacy=False, address="127.0.0.1", source="127.0.0.1"):
    if (address, source) != ("127.0.0.1", "127.0.0.1") and (address not in BACKENDS.values() or source not in (PROXY, OTHER)):
        raise ValueError("expected a fixture address")
    # AngelLib 1.0.4 marks a server list ping with a zero port in the handshake.
    host = address.encode("ascii") + (b"\0angellib\0" if legacy else b"")
    handshake = bytes([0, 5, len(host)]) + host + (0 if angel else port).to_bytes(2, "big") + b"\x01"
    ping = b"\x01" + bytes(8)
    result = []
    with socket.create_connection((address, port), timeout=5, source_address=(source, 0)) as sock, sock.makefile("rb") as stream:
        sock.sendall(bytes([len(handshake)]) + handshake + b"\x01\x00")
        while True:
            size = varint(stream)
            if not 1 <= size <= 2**21:
                raise ValueError("unexpected status packet size")
            data = stream.read(size)
            if data == ping:
                return result
            if len(data) != size or data[0] != 0 or len(result) >= 4:
                raise ValueError("unexpected status packet")
            result.append(read_status(BytesIO(data[1:])))
            if len(result) == 1:
                sock.sendall(bytes([len(ping)]) + ping)


def replies(port, angel):
    return [auth for auth, _ in status_packets(port, angel)]


def has_local_player_sample(port, name, identity):
    return has_local_roster(port, {name: identity})


def has_local_roster(port, roster):
    # Vanilla refreshes its sample on a timer. The caller waits for the current player after each switch.
    for angel, expected in [(False, "none"), (True, "local")]:
        packets = status_packets(port, angel)
        if len(packets) != 1 or packets[0][0] != expected:
            raise RuntimeError("unexpected WA status while a player was online")
        players = packets[0][1]
        sample = players.get("sample", [])
        if (players.get("online") != len(roster) or len(sample) != len(roster)
                or {profile.get("name"): profile.get("id") for profile in sample} != roster):
            return False
    return True


def check_local_status(port):
    # Check a marked ping between ordinary ones, on three independent connections.
    before, marked, after = [replies(port, flag) for flag in (False, True, False)]
    summary = f"ordinary={before}, AngelLib={marked}, ordinary={after}"
    if (before, marked, after) != (["none"], ["local"], ["none"]):
        raise RuntimeError("unexpected WA status replies before registration: " + summary)
    print("Verified WA status replies: " + summary)
