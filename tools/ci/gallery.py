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
                       the places of another zone, their types marked with its prefix (stage 16: rust_, «Цех
                       «Ржавчина»»; stage 17: silence_, «Архив «Тишина»»), get sheets of their own: gallery-rust-<light>.png;
  alike.txt            the pairs of places whose lit frames look the most alike, and every pair closer than D — the
                       roadmap asks that «кадры галереи не похожи друг на друга»; the zones are compared with each
                       other too: a place of the foundry that looks like one of the hospital is named as well.

How alike two frames are: both shrunk to 64x36 in grey (the average of each area), each brought to its own mean and
contrast (a contrast of 6 of 255 at least: the faint grain of a dark frame is no picture), then the mean difference of
the two. The lit frames of the hospital are dim — a plain difference of the colours called nearly every pair alike in the
first run (1351 of 1378 pairs under 18 of 255) —, so the shapes are compared, not the light: two different places differ
by 0.7 on average (the first run: 0.31 for the closest twentieth of the pairs); under D (default 0.15) the two places
look alike at a glance — the same stair, the same tiles from the same corner. The script never fails the job: it reports
(an annotation for each pair under D).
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
# Stages 16, 17: the zones whose places are marked by a prefix of their type (the hospital's are not marked).
ZONES = ("rust", "silence")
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


def zone_of(place: str) -> str:
    """The zone a type of place is marked with, or "" for the hospital's."""
    head, _, rest = place.partition("_")
    return head if head in ZONES and rest else ""


def sheet(shots: dict[str, Path], light: str, out: Path, zone: str = "") -> Path:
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
        label = place[len(zone) + 1:] if zone else place
        pen.text((x + 4, y + height + 1), label.replace("_", " "), fill=(210, 235, 214))
    target = out / (f"gallery-{zone}-{light}.png" if zone else f"gallery-{light}.png")
    picture.save(target)
    return target


# The least contrast a frame is brought to (see the description): grey levels of 0-255.
CONTRAST = 6.0


def small(path: Path):
    """The frame as it is compared: grey, 64x36, its mean taken away and its contrast brought to one."""
    import numpy as np
    from PIL import Image

    with Image.open(path) as image:
        grey = np.asarray(image.convert("L").resize(SMALL, Image.Resampling.BOX), dtype=np.float32)
    return (grey - grey.mean()) / max(float(grey.std()), CONTRAST)


def alike(shots: dict[str, Path], pairs: int, threshold: float) -> tuple[list[tuple[float, str, str]], list[str]]:
    """The pairs of places closest to each other, the closest first, and the lines of the report."""
    import numpy as np

    pictures = {place: small(path) for place, path in sorted(shots.items())}
    found = []
    for (a, first), (b, second) in itertools.combinations(pictures.items(), 2):
        found.append((float(np.abs(first - second).mean()), a, b))
    found.sort()
    middle = found[len(found) // 2][0] if found else 0.0
    lines = [f"{len(pictures)} places lit, {len(found)} pairs (median {middle:.2f}); the {min(pairs, len(found))} most alike "
             f"(0: the same frame, under {threshold:g}: alike at a glance):"]
    lines += [f"  {distance:6.3f}  {a} — {b}" + ("  ← alike" if distance < threshold else "") for distance, a, b in found[:pairs]]
    close = [pair for pair in found if pair[0] < threshold]
    lines.append(f"pairs under {threshold:g}: {len(close)}")
    return close, lines


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("directories", nargs="+", type=Path)
    parser.add_argument("--out", type=Path, default=ROOT / "build" / "reports" / "gallery")
    parser.add_argument("--pairs", type=int, default=12, help="how many of the most alike pairs to list")
    parser.add_argument("--alike", type=float, default=0.15, help="two places closer than this look alike")
    args = parser.parse_args()

    found = frames(args.directories)
    if not any(found.values()):
        print("no frames of the gallery (the client test films them in the run of the mod alone)")
        return 0
    args.out.mkdir(parents=True, exist_ok=True)
    for light in LIGHTS:
        for zone in sorted({zone_of(place) for place in found[light]}):
            shots = {place: path for place, path in found[light].items() if zone_of(place) == zone}
            target = sheet(shots, light, args.out, zone)
            print(f"{light}{' of ' + zone if zone else ''}: {len(shots)} places -> {target}")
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
            annotate("warning", f"the gallery: {a} and {b} look alike lit ({distance:.3f})", "tools/ci/gallery.py")
    return 0


if __name__ == "__main__":
    sys.exit(main())
