"""Compile a McHarness server probe inside an isolated Forge fixture."""
from copy import copy
import hashlib
import os
import shutil
import socket
import subprocess
import zipfile

from forge import CRUCIBLE, DISTRIBUTIONS, HOST, Server, check_crucible_libraries, prepare_server, require


def link_dependencies(root, args):
    mods = root / "mods"
    mods.mkdir()
    sources = [args.wa, args.angel]
    for pattern in ("gtnhlib-*.jar", "modularui2-*.jar", "*unimixins-all*.jar"):
        jar, = args.dependencies.glob(pattern)
        sources.append(jar)
    for source in sources:
        (mods / source.name).symlink_to(source)
    cache = args.dependencies.parent / "falsepattern"
    if cache.is_dir():
        (root / "falsepattern").symlink_to(cache, target_is_directory=True)


def prepare_probe(root, args, probe, jars):
    dist = DISTRIBUTIONS[getattr(args, "server", "forge")]
    dist.verify(args.runtime)
    if dist == CRUCIBLE:
        check_crucible_libraries(args.runtime)
    mode = "stock"
    if args.wa:
        link_dependencies(root, args)
        mode = "disabled" if args.wa_disabled else "local"
    with socket.socket() as sock:
        sock.bind((HOST, 0))
        port = sock.getsockname()[1]
    server = Server(root / "primary", args.java, port, mode, dist)
    prepare_server(args.runtime, server.root, port, root / "mods", mode, dist)
    target = server.root / "mods"
    if mode == "stock":
        target.mkdir()
    for mod in jars:
        shutil.copyfile(mod, target / mod.name)
    install_probe(root, args, server, probe)
    return server


def repack_control(server, jar):
    # Change only the comment on the disposable jar copy. FML sees the original metadata and code.
    target = server.root / "mods" / jar.name
    require(not target.samefile(jar), "expected a disposable copy of the mod")
    with zipfile.ZipFile(target, "a") as archive:
        archive.comment = b"WA repack control"
    print("Repacked", jar.name, "with the same FML version")


def install_probe(root, args, server, probe):
    target = server.root / "mods"
    classes = root / "classes"
    classes.mkdir()
    source = args.mcharness / "probe/server" / (probe + ".java")
    classpath = [args.runtime / server.distribution.jar]
    if probe == "OwnershipProbe":
        classpath.append(args.wa)
    subprocess.run(["javac", "--release", "8", "-proc:none", "-cp", os.pathsep.join(map(str, classpath)),
                    "-d", classes, source], check=True)
    subprocess.run(["jar", "cf", target / (probe + ".jar"), "-C", classes, "."], check=True)


GTNH_293 = "a798c99c74441e545ba9471227dcb4af5be74ddb23f4a0970b930cb4b5d9fa14"


def prepare_gtnh(root, args, probe):
    # Use only the release mods and configs. The harness supplies the EULA-accepted runtime,
    # private WA state, loopback properties and the game process, never the pack's launch script.
    require(shutil.disk_usage(root).free >= 18 * 1024**3, "GTNH replay needs 6 GiB plus 12 GiB free")
    pack = root / "pack"
    with args.gtnh.open("rb") as source:
        digest = hashlib.sha256()
        for block in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(block)
        require(digest.hexdigest() == GTNH_293, "expected the GTNH 2.9.3 Java 8 server zip")
        with zipfile.ZipFile(source) as archive:
            for name in archive.namelist():
                if name.startswith(("mods/", "config/", "serverutilities/")):
                    archive.extract(name, pack)
    fixture = copy(args)
    fixture.dependencies = pack / "mods"
    if args.dependencies:
        cache = args.dependencies.parent / "falsepattern"
        if cache.is_dir():
            (pack / "falsepattern").symlink_to(cache, target_is_directory=True)
    server = prepare_probe(root, fixture, probe, [])
    for folder in ("mods", "config", "serverutilities"):
        for entry in (pack / folder).iterdir():
            dest = server.root / folder / entry.name
            dest.parent.mkdir(exist_ok=True)
            if dest.exists():
                require(dest.is_file() and entry.read_bytes() == dest.read_bytes(), "unexpected duplicate " + entry.name)
            else:
                entry.rename(dest)
    profiler = server.root / "config/spark/config.json"
    profiler.parent.mkdir(exist_ok=True)
    profiler.write_text('{"backgroundProfiler":false}')
    server.jvm_args = ("-Xmx6G", "-XX:ActiveProcessorCount=5", "-Dfml.readTimeout=180")
    server.start_timeout = 360
    return server
