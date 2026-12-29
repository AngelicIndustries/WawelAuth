"""Read the same release and platform policy used by WA, without importing Minecraft."""
from dataclasses import dataclass, field
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "src/main/resources/wawelauth-compat.txt"


@dataclass
class Group:
    name: str
    family: str
    selector: str
    mod: str
    runner: str
    servers: tuple
    pins: dict = field(default_factory=dict)
    versions: set = field(default_factory=set)

    @property
    def requires_version(self):
        return self.selector in ("annotation", "both", "container")


def parse(lines):
    platforms, groups = {}, {}
    current = None
    for raw in lines:
        if not raw.strip() or raw.lstrip().startswith("#"):
            continue
        key, *args = raw.strip().split(maxsplit=3 if raw.lstrip().startswith("+") else -1)
        if key == "@":
            platform, build, digest = args
            if platform in platforms or (digest != "-" and not re.fullmatch("[0-9a-f]{64}", digest)):
                raise ValueError("Invalid platform " + raw)
            platforms[platform] = (build, digest)
            current = None
        elif key == "+":
            if current is None or len(args) not in (2, 3):
                raise ValueError("Missing group or release " + raw)
            label, digest = args[:2]
            current.versions.add(args[2] if len(args) == 3 else label)
            if digest != "-":
                if not re.fullmatch("[0-9a-f]{64}", digest) or digest in current.pins:
                    raise ValueError("Invalid release " + raw)
                current.pins[digest] = label
        else:
            family, selector, mod, runner, servers = args
            targets = () if servers == "-" else tuple(servers.split(","))
            if (key in groups or not set(targets) <= platforms.keys() or
                    len(set(targets)) != len(targets) or bool(targets) != (runner != "-") or
                    selector not in ("annotation", "both", "digest", "container", "native", "review")):
                raise ValueError("Invalid patch " + raw)
            current = groups[key] = Group(key, family, selector, mod, runner, targets)
    for group in groups.values():
        if group.selector not in ("native", "review") and (group.mod == "-" or not group.versions):
            raise ValueError("Missing release selector " + group.name)
        if group.selector in ("both", "digest") and not group.pins:
            raise ValueError("Missing digest " + group.name)
    return platforms, groups


PLATFORMS, GROUPS = parse(SOURCE.read_text().splitlines())


def pins(group):
    return dict(GROUPS[group].pins)


def pin(group):
    digest, = pins(group)
    return digest
