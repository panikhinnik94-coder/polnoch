#!/usr/bin/env python3
"""Smoke test of the server package: unpack, start, run /polnoch version, stop.

    python pack/smoke_server.py [build/pack/polnoch-server-<version>.zip] [--workdir build/smoke-server]

Fails when the server does not reach "Done", the command does not answer, or the process exits
with an error. The log is then checked by tools/check_logs.py in CI. Writing eula.txt here accepts
the Minecraft EULA (https://aka.ms/MinecraftEULA) for this automated test run only.
"""

from __future__ import annotations

import argparse
import queue
import shutil
import subprocess
import sys
import threading
import time
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

SERVER_PROPERTIES = """\
level-type=minecraft\\:flat
generate-structures=false
online-mode=false
spawn-protection=0
view-distance=4
simulation-distance=4
max-players=4
motd=Polnoch smoke test
"""


def find_zip() -> Path:
    candidates = sorted((ROOT / "build" / "pack").glob("polnoch-server-*.zip"))
    if not candidates:
        raise SystemExit("no build/pack/polnoch-server-*.zip; run pack/build_pack.py first")
    return candidates[-1]


def wait_for(lines: queue.Queue[str | None], needle: str, timeout: float) -> bool:
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        try:
            line = lines.get(timeout=1)
        except queue.Empty:
            continue
        if line is None:
            return False
        if needle in line:
            return True
    return False


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("zip", nargs="?", type=Path)
    parser.add_argument("--workdir", type=Path, default=ROOT / "build" / "smoke-server")
    parser.add_argument("--start-timeout", type=float, default=600)
    args = parser.parse_args()

    archive = args.zip or find_zip()
    shutil.rmtree(args.workdir, ignore_errors=True)
    args.workdir.mkdir(parents=True)
    with zipfile.ZipFile(archive) as content:
        content.extractall(args.workdir)
    server_dir = next(path for path in args.workdir.iterdir() if path.is_dir())
    (server_dir / "eula.txt").write_text("# Accepted for the automated smoke test (https://aka.ms/MinecraftEULA)\neula=true\n", encoding="utf-8")
    (server_dir / "server.properties").write_text(SERVER_PROPERTIES, encoding="utf-8")
    print(f"starting {server_dir}")

    process = subprocess.Popen(
        ["java", "-Xmx2G", "-jar", "fabric-server-launch.jar", "nogui"],
        cwd=server_dir, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
        text=True, encoding="utf-8", errors="replace", bufsize=1,
    )
    lines: queue.Queue[str | None] = queue.Queue()

    def pump() -> None:
        assert process.stdout is not None
        for line in process.stdout:
            print(f"[server] {line}", end="")
            lines.put(line)
        lines.put(None)

    threading.Thread(target=pump, daemon=True).start()

    def send(command: str) -> None:
        assert process.stdin is not None
        process.stdin.write(command + "\n")
        process.stdin.flush()

    try:
        if not wait_for(lines, "Done (", args.start_timeout):
            print("::error::the server did not finish starting")
            return 1
        send("polnoch version")
        if not wait_for(lines, "network protocol", 60):
            print("::error::/polnoch version did not answer")
            return 1
        send("stop")
        code = process.wait(timeout=180)
        if code != 0:
            print(f"::error::the server exited with code {code}")
            return 1
    finally:
        if process.poll() is None:
            process.kill()
            process.wait()

    print("server smoke test passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
