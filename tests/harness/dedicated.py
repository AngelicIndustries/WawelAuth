"""Compile a McHarness server probe inside an isolated Forge fixture."""
import shutil
import socket
import subprocess

from forge import FORGE, HOST, Server, prepare_server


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
    mode = "stock"
    if args.wa:
        link_dependencies(root, args)
        mode = "disabled" if args.wa_disabled else "local"
    with socket.socket() as sock:
        sock.bind((HOST, 0))
        port = sock.getsockname()[1]
    server = Server(root / "primary", args.java, port, mode)
    prepare_server(args.runtime, server.root, port, root / "mods", mode)
    target = server.root / "mods"
    if mode == "stock":
        target.mkdir()
    for mod in jars:
        shutil.copyfile(mod, target / mod.name)
    install_probe(root, args, server, probe)
    return server


def install_probe(root, args, server, probe):
    target = server.root / "mods"
    classes = root / "classes"
    classes.mkdir()
    source = args.mcharness / "probe/server" / (probe + ".java")
    subprocess.run(["javac", "--release", "8", "-proc:none", "-cp", args.runtime / FORGE,
                    "-d", classes, source], check=True)
    subprocess.run(["jar", "cf", target / (probe + ".jar"), "-C", classes, "."], check=True)
