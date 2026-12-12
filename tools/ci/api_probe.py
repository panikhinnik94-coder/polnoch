#!/usr/bin/env python3
"""Prints Minecraft API signatures and vanilla data files into the CI log.

    python tools/ci/api_probe.py REQUEST_FILE
    python tools/ci/api_probe.py --request "class net.minecraft.world.entity.Entity; resource data/minecraft/dimension_type/overworld.json"

The Claude sandbox cannot download Minecraft (Mojang's servers and the Fabric Maven are closed to it),
so a session asks CI: the workflow .github/workflows/api-probe.yml prepares the game jars with Loom
and runs this script. The output is read through the GitHub API (job logs).

Request lines (empty lines and lines starting with # are skipped):

    class   <fully.qualified.Name>   public and protected members (javap -protected)
    private <fully.qualified.Name>   all members, fields included (javap -private)
    list    <package/path/prefix>    class names under a package, e.g. net/minecraft/world/level/portal/
    find    <regex>                  class names (with dots) matching a regular expression
    resource <path/in/jar>           text file from the jars, e.g. data/minecraft/dimension_type/overworld.json
    resources <path/prefix>          names of the files under a directory of the jars
    sounds  [prefix ...]             the recorded sounds of the game: the files every sound event plays, and for
                                     every file its length, loudness and where its energy sits (tools/ci/sound_probe.py;
                                     measurements and names only, never the audio); with prefixes, only the events and
                                     files under them, e.g. `sounds entity.warden block/iron_door`

Besides the game jars, the jars of Fabric API modules that Gradle has downloaded are searched too
(for example net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext).

Only signatures (the same information as Mojang's published mappings), small data files and measurements are
printed, never decompiled code and never the game's art or audio.
"""

from __future__ import annotations

import argparse
import re
import subprocess
import sys
import zipfile
from pathlib import Path

SEARCH_ROOTS = [Path.home() / ".gradle" / "caches" / "fabric-loom", Path(".gradle") / "loom-cache"]


def find_jars() -> list[Path]:
    jars: list[Path] = []
    for root in SEARCH_ROOTS:
        if root.is_dir():
            for jar in root.rglob("*.jar"):
                name = jar.name
                if name.startswith("minecraft-") and "sources" not in name:
                    jars.append(jar)
    fabric_api = Path.home() / ".gradle" / "caches" / "modules-2" / "files-2.1" / "net.fabricmc.fabric-api"
    if fabric_api.is_dir():
        for jar in fabric_api.rglob("fabric-*.jar"):
            if "sources" not in jar.name:
                jars.append(jar)
    return sorted(set(jars))


def section(title: str) -> None:
    print()
    print("=" * 100)
    print(title)
    print("=" * 100, flush=True)


def javap(jars: list[Path], flag: str, name: str) -> None:
    classpath = ":".join(str(jar) for jar in jars)
    result = subprocess.run(["javap", "-cp", classpath, flag, name], capture_output=True, text=True)
    print(result.stdout.rstrip() or result.stderr.rstrip(), flush=True)


def entries(jars: list[Path]) -> dict[str, Path]:
    found: dict[str, Path] = {}
    for jar in jars:
        with zipfile.ZipFile(jar) as content:
            for name in content.namelist():
                found.setdefault(name, jar)
    return found


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("file", nargs="?", type=Path)
    parser.add_argument("--request", help="request lines separated by ';'")
    args = parser.parse_args()

    if args.request:
        lines = [part.strip() for part in args.request.split(";")]
    elif args.file:
        lines = args.file.read_text(encoding="utf-8").splitlines()
    else:
        parser.error("give a request file or --request")

    jars = find_jars()
    section("Minecraft jars")
    for jar in jars:
        print(jar)
    if not jars:
        print("no Minecraft jars found under", ", ".join(str(root) for root in SEARCH_ROOTS))
        return 1

    index = entries(jars)
    classes = sorted(name[:-6].replace("/", ".") for name in index if name.endswith(".class"))

    for raw in lines:
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        kind, _, value = line.partition(" ")
        value = value.strip()
        section(line)
        if kind == "class":
            javap(jars, "-protected", value)
        elif kind == "private":
            javap(jars, "-private", value)
        elif kind == "list":
            prefix = value.replace("/", ".")
            for name in classes:
                if name.startswith(prefix) and "$" not in name[len(prefix):]:
                    print(name)
        elif kind == "find":
            pattern = re.compile(value)
            for name in classes:
                if pattern.search(name):
                    print(name)
        elif kind == "resource":
            jar = index.get(value)
            if jar is None:
                print("not found")
                continue
            with zipfile.ZipFile(jar) as content:
                print(content.read(value).decode("utf-8", errors="replace").rstrip())
        elif kind == "resources":
            for name in sorted(index):
                if name.startswith(value) and not name.endswith("/"):
                    print(name)
        elif kind == "sounds":
            # Its own script: it needs numpy and the assets of the game, which the workflow downloads for it.
            sys.stdout.flush()
            subprocess.run([sys.executable, str(Path(__file__).with_name("sound_probe.py")), *value.split()], check=False)
        else:
            print(f"unknown request kind {kind!r}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
