#!/usr/bin/env python3
"""Prints images into the CI job log as base64, so they can be read back from the log.

    python tools/ci/print_images.py PATH...        PATH: an image or a directory with images
    python tools/ci/print_images.py --extract LOG OUTDIR

Artifacts are the normal way to look at CI screenshots, but downloading them needs direct access to
GitHub's artifact storage, which an agent sandbox may not have, while job logs come through the GitHub
API. Each image is converted to a full-size JPEG (quality 92) and printed between marker lines;
--extract turns a downloaded job log back into image files.
"""

from __future__ import annotations

import argparse
import base64
import io
import re
import sys
from pathlib import Path

BEGIN = "POLNOCH-IMAGE-BEGIN"
END = "POLNOCH-IMAGE-END"
LINE = 120
SUFFIXES = {".png", ".jpg", ".jpeg"}


def print_image(path: Path) -> None:
    from PIL import Image  # imported here so --extract works without Pillow

    with Image.open(path) as image:
        buffer = io.BytesIO()
        image.convert("RGB").save(buffer, format="JPEG", quality=92)
    data = base64.b64encode(buffer.getvalue()).decode("ascii")
    name = path.as_posix().replace(" ", "_")
    print(f"::group::{name} ({len(buffer.getvalue()) // 1024} KiB as JPEG)")
    print(f"{BEGIN} {name}")
    for start in range(0, len(data), LINE):
        print(data[start:start + LINE])
    print(END)
    print("::endgroup::")


def extract(log: Path, out: Path) -> int:
    timestamp = re.compile(r"^\S+Z ")
    out.mkdir(parents=True, exist_ok=True)
    name, chunks, count = None, [], 0
    for raw in log.read_text(encoding="utf-8", errors="replace").splitlines():
        line = timestamp.sub("", raw, count=1).strip()
        if line.startswith(BEGIN):
            name, chunks = line[len(BEGIN):].strip(), []
        elif line == END and name:
            target = out / (Path(name).with_suffix(".jpg").as_posix().replace("/", "__"))
            target.write_bytes(base64.b64decode("".join(chunks)))
            print(f"extracted {target}")
            name, count = None, count + 1
        elif name:
            chunks.append(line)
    return 0 if count else 1


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("paths", nargs="*", type=Path)
    parser.add_argument("--extract", nargs=2, type=Path, metavar=("LOG", "OUTDIR"))
    args = parser.parse_args()
    if args.extract:
        return extract(*args.extract)
    images = []
    for path in args.paths:
        if path.is_dir():
            images += sorted(p for p in path.rglob("*") if p.suffix.lower() in SUFFIXES)
        elif path.is_file():
            images.append(path)
    for image in images:
        print_image(image)
    print(f"printed {len(images)} image(s)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
