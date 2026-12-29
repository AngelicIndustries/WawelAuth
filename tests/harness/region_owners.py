"""Read owner hints from a stopped 1.7.10 world's Anvil files. Never infer or write ownership."""
import argparse
import json
from pathlib import Path
import re
import struct
import sys
import zlib

LIMIT = 16 * 1024 * 1024
FIELDS = {"Owner", "owner", "OwnerUUID", "ownerUUID", "OwnerId", "ownerId", "OwnerName", "ownerName",
          "OwnerUUIDMost", "OwnerUUIDLeast", "Thrower", "username", "Username"}
KEEP = FIELDS | {"Level", "Entities", "TileEntities", "id", "x", "y", "z", "Pos"}


class Tags:
    """Read only selected fields. Skip bulk arrays and nested payloads such as inventories."""
    def __init__(self, data):
        self.data = data
        self.pos = 0
        self.remaining = 500_000

    def take(self, count):
        start = self.pos
        self.pos += count
        if count < 0 or self.pos > len(self.data):
            raise ValueError("truncated tag")
        return self.data[start:self.pos]

    def number(self, size):
        return int.from_bytes(self.take(size), "big", signed=size == 4)

    def string(self):
        # DataInput.readUTF uses Java modified UTF-8. Join surrogate pairs before JSON encoding.
        raw = self.take(self.number(2)).replace(b"\xc0\x80", b"\0")
        text = raw.decode("utf-8", "surrogatepass")
        return text.encode("utf-16-le", "surrogatepass").decode("utf-16-le", "replace")

    def value(self, kind, keep=True, depth=0):
        self.remaining -= 1
        if depth > 64 or self.remaining < 0:
            raise ValueError("tag limit exceeded")
        if 1 <= kind <= 6:
            return struct.unpack(">" + "bhiqfd"[kind-1], self.take((1, 2, 4, 8, 4, 8)[kind-1]))[0]
        if kind in (7, 11, 12):
            self.take(self.number(4) * {7: 1, 11: 4, 12: 8}[kind])
            return None
        if kind == 8:
            return self.string()
        if kind == 9:
            child, count = self.number(1), self.number(4)
            if not 0 <= count <= self.remaining:
                raise ValueError("invalid list length")
            result = []
            for _ in range(count):
                value = self.value(child, keep, depth+1)
                if keep:
                    result.append(value)
            return result
        if kind == 10:
            result = {}
            while child := self.number(1):
                key = self.string()
                wanted = keep and key in KEEP
                value = self.value(child, wanted, depth+1)
                if wanted:
                    result[key] = value
            return result
        raise ValueError("unknown tag type")

    def level(self):
        if self.number(1) != 10 or self.string() != "":
            raise ValueError("expected unnamed NBT root")
        root = self.value(10)
        if not isinstance(root.get("Level"), dict):
            raise ValueError("missing chunk Level")
        return root["Level"]


def chunks(path):
    with path.open("rb") as stream:
        offsets = stream.read(4096)
        if len(offsets) != 4096 or len(stream.read(4096)) != 4096:
            raise ValueError("incomplete region header")
        for index, (entry,) in enumerate(struct.iter_unpack(">I", offsets)):
            if not entry:
                continue
            sector, sectors = entry >> 8, entry & 255
            if sector < 2 or not sectors:
                raise ValueError("invalid sector")
            stream.seek(sector * 4096)
            length = int.from_bytes(stream.read(4), "big")
            codec = stream.read(1)
            if not 1 < length <= sectors * 4096 - 4 or codec not in (b"\1", b"\2"):
                raise ValueError("invalid chunk header")
            data = stream.read(length-1)
            decoder = zlib.decompressobj(31 if codec == b"\1" else 15)
            raw = decoder.decompress(data, LIMIT+1)
            if len(raw) > LIMIT or not decoder.eof or len(data) != length-1:
                raise ValueError("incomplete or oversized chunk")
            yield index, Tags(raw).level()


def hints(region):
    for slot, level in chunks(region):
        for kind in ("Entities", "TileEntities"):
            rows = level.get(kind, [])
            if not isinstance(rows, list) or any(not isinstance(row, dict) for row in rows):
                raise ValueError("invalid " + kind)
            for row in rows:
                fields = {k: v for k, v in row.items() if k in FIELDS and isinstance(v, (str, int)) and v != ""}
                if fields:
                    yield dict(slot=slot, kind=kind, id=row.get("id"), fields=fields,
                               position=row.get("Pos", [row.get(k) for k in "xyz"]))


def scan(world):
    failed = False
    for region in sorted(world.glob("**/region/r.*.*.mca")):
        if not re.fullmatch(r"r\.-?\d+\.-?\d+\.mca", region.name):
            continue
        try:
            if region.resolve() != region:
                raise ValueError("linked region")
            for hint in hints(region):
                print(json.dumps(dict(region=str(region.relative_to(world)), **hint), sort_keys=True))
        except (ValueError, OSError, zlib.error) as exc:
            print(region, exc, file=sys.stderr)
            failed = True
    return 2 if failed else 0


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("world", type=lambda p: Path(p).resolve(strict=True))
    args = parser.parse_args()
    if not (args.world / "region").is_dir():
        parser.error("expected an overworld region directory")
    sys.exit(scan(args.world))
