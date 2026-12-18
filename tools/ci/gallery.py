#!/usr/bin/env python3
"""Lays the frames of the gallery of the places out in sheets and names the places that look alike (stage 24, part 3).

    python tools/ci/gallery.py SCREENSHOT_DIR... [--out DIR] [--pairs N] [--alike D]

The client test films every type of place of the hospital's catalogue — its largest room, from the spot of it that sees
the most (tools/maplib.py, gallery) — in the dark before the power, through the night vision device and with the power
on (PolnochClientGameTest.playGallery): polnoch-prod-gallery-<type>-<light>.png, the light being dark, nv or lit. Those
frames are not compared with references (tools/ci/compare_screenshots.py leaves them out); this script writes into DIR
(default build/reports/gallery):

  gallery-<light>.png  the frames of one light side by side, six in a row, the type of the place under each — what a
                       person looks through instead of the game («кадр каждого типа места на свету, в темноте и в ПНВ»);
  alike.txt            the pairs of places whose lit frames look the most alike, and every pair closer than D — the
                       roadmap asks that «кадры галереи не похожи друг на друга».

How alike two frames are: both shrunk to 64x36 (the average of each area), the mean over the pixels of the largest
difference of their three colours, 0-255. Two rooms of one kind filmed from their best spots differ by 40 and more; under
D (default 18) the two places look alike at a glance — the same paint, the same light, the same furniture where the
camera looks. The script never fails the job: it reports (an annotation for each pair under D).
"""

from __future__ import annotations

import argparse
import itertools
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from polnoch_tools import ROOT, annotate  # noqa: E402

LIGHTS = ("dark", "nv", "lit")
NAME = re.compile(r"(?:^|_)polnoch-(?P<variant>[a-z]+)-gallery-(?P<type>[a-z0-9_]+)-(?P<light>dark|nv|lit)\.(?:png|jpe?g)$")
THUMB = (320, 180)
COLUMNS = 6
LABEL = 14
SMALL = (64, 36)


def frames(directories: list[Path]) -> dict[str, dict[str, Path]]:
    """The frames of the gallery by light, then by type of place."""
    found: dict[str, dict[str, Path]] = {light: {} for light in LIGHTS}
    for directory in directories:
        if not directory.is_dir():
            continue
        for path in sorted(directory.rglob("*")):
            match = NAME.search(path.name)
            if match:
                found[match.group("light")][match.group("type")] = path
    return found


def sheet(shots: dict[str, Path], light: str, out: Path) -> Path:
    from PIL import Image, ImageDraw

    types = sorted(shots)
    rows = (len(types) + COLUMNS - 1) // COLUMNS
    width, height = THUMB
    picture = Image.new("RGB", (COLUMNS * width, rows * (height + LABEL)), (16, 18, 16))
    pen = ImageDraw.Draw(picture)
    for index, place in enumerate(types):
        x = (index % COLUMNS) * width
        y = (index // COLUMNS) * (height + LABEL)
        with Image.open(shots[place]) as image:
            picture.paste(image.convert("RGB").resize(THUMB, Image.Resampling.BOX), (x, y))
        pen.text((x + 4, y + height + 1), place.replace("_", " "), fill=(210, 235, 214))
    target = out / f"gallery-{light}.png"
    picture.save(target)
    return target


def small(path: Path):
    import numpy as np
    from PIL import Image

    with Image.open(path) as image:
        return np.asarray(image.convert("RGB").resize(SMALL, Image.Resampling.BOX), dtype=np.float32)


def alike(shots: dict[str, Path], pairs: int, threshold: float) -> tuple[list[tuple[float, str, str]], list[str]]:
    """The pairs of places closest to each other, the closest first, and the lines of the report."""
    import numpy as np

    pictures = {place: small(path) for place, path in sorted(shots.items())}
    found = []
    for (a, first), (b, second) in itertools.combinations(pictures.items(), 2):
        found.append((float(np.abs(first - second).max(axis=2).mean()), a, b))
    found.sort()
    lines = [f"{len(pictures)} places lit, {len(found)} pairs; the {min(pairs, len(found))} most alike (0: the same frame, "
             f"{threshold:g} and under: alike at a glance):"]
    lines += [f"  {distance:6.1f}  {a} — {b}" + ("  ← alike" if distance < threshold else "") for distance, a, b in found[:pairs]]
    close = [pair for pair in found if pair[0] < threshold]
    lines.append(f"pairs under {threshold:g}: {len(close)}")
    return close, lines


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("directories", nargs="+", type=Path)
    parser.add_argument("--out", type=Path, default=ROOT / "build" / "reports" / "gallery")
    parser.add_argument("--pairs", type=int, default=12, help="how many of the most alike pairs to list")
    parser.add_argument("--alike", type=float, default=18.0, help="two places closer than this look alike")
    args = parser.parse_args()

    found = frames(args.directories)
    if not any(found.values()):
        print("no frames of the gallery (the client test films them in the run of the mod alone)")
        return 0
    args.out.mkdir(parents=True, exist_ok=True)
    for light in LIGHTS:
        if found[light]:
            target = sheet(found[light], light, args.out)
            print(f"{light}: {len(found[light])} places -> {target}")
    types = set().union(*(set(shots) for shots in found.values()))
    for light in LIGHTS:
        missing = sorted(types - set(found[light]))
        if missing:
            annotate("warning", f"the gallery has no {light} frame of {', '.join(missing)}", "tools/ci/gallery.py")
    if found["lit"]:
        close, lines = alike(found["lit"], args.pairs, args.alike)
        (args.out / "alike.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")
        print("\n".join(lines))
        for distance, a, b in close:
            annotate("warning", f"the gallery: {a} and {b} look alike lit ({distance:.1f})", "tools/ci/gallery.py")
    return 0


if __name__ == "__main__":
    sys.exit(main())
