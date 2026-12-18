#!/usr/bin/env python3
"""Compares the screenshots of the client test with the reference frames kept in the repository.

    python tools/ci/compare_screenshots.py SCREENSHOT_DIR... [--print] [--report FILE]
    python tools/ci/compare_screenshots.py --update SCREENSHOT_DIR...      (writes new references)
    python tools/ci/compare_screenshots.py --calibrate DIR_A DIR_B [DIR_C...]  (tolerances from runs of the same code)
    python tools/ci/compare_screenshots.py --calibrate --keep DIR_A DIR_B   (the same, but no tolerance gets smaller)

The client test (PolnochClientGameTest) takes about seventy screenshots in each of its two runs (variants prod and
pack); looking at all of them after every run is slow, and most do not change. So CI compares each screenshot with its
reference — tools/ci/screenshots/<variant>/<name>.jpg, a small copy of an accepted frame — and prints into the job
log only the frames that differ beyond their tolerance and the new ones, each as one picture: the screenshot itself
and, to its right, the reference and a map of the differences. The table of all frames goes into the log too.

How a frame is compared: both are shrunk to 160x90 (the average of each area); for every pixel the largest
difference of its three colours is taken (0-255). Two numbers come out: the mean of that difference over the frame
(something changed everywhere: darker, another room) and the share of pixels where it is above 40 (something appeared
or vanished in one place: a panel, a door, an enemy). A frame differs when either is above its tolerance — the default,
or its own in tools/ci/screenshots/tolerances.json: smoke, particles, the flicker of the night vision device and enemies
in motion make some frames differ from run to run by themselves (--calibrate measures that). The tolerance catches what
the eye would call another picture; a changed line of small text may pass under it, so whatever a stage changes on
purpose is still looked at by eye, and its reference is updated (--update) once it is accepted.

Frames a stage changes on purpose are listed in tools/ci/screenshots/review.txt: they are printed whatever their
difference, until the stage is accepted, the references are updated and the list is emptied. A line may be a pattern
(prod/turntable-* prints every frame of the turntable of the prod run); a line "*" prints every frame (to look through
all of them before updating the references).

The frames of the gallery of the places (stage 24, part 3: polnoch-prod-gallery-...) are left out: they are laid out in
sheets by tools/ci/gallery.py, not compared.

The script never fails the job: it reports. Updating references: extract the printed frames of a green run from its
log (tools/ci/print_images.py --extract LOG DIR: the pictures are named ...compared__polnoch-<variant>-<name>.jpg), look
at them, then run --update DIR: each picture gives the reference of its frame (the screenshot is its left part), the
frames that were not printed keep theirs. Downloaded screenshots of a run (the artifact) work as well.
"""

from __future__ import annotations

import argparse
import fnmatch
import itertools
import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from polnoch_tools import ROOT, annotate  # noqa: E402

REFERENCES = ROOT / "tools" / "ci" / "screenshots"
TOLERANCES = REFERENCES / "tolerances.json"
# Frames the current stage changes on purpose: printed for review whatever their difference (one "variant/name" a line).
REVIEW = REFERENCES / "review.txt"
REFERENCE_SIZE = (240, 135)
COMPARE_SIZE = (160, 90)
SHARP = 40
DEFAULT_MEAN = 3.0
DEFAULT_SHARE = 2.0
SUFFIXES = {".png", ".jpg", ".jpeg"}
# The pictures --print writes into the log are named so: "compared__polnoch-prod-gear-kit.png".
COMPARED = "compared__"
# "0012_polnoch-prod-gear-kit.png", or as print_images.py --extract names it:
# "build__run__prodClientGameTest__screenshots__0012_polnoch-prod-gear-kit.jpg".
NAME = re.compile(r"(?:^|__)(?:\d+_)?polnoch-(?P<variant>[a-z]+)-(?P<name>[a-z0-9-]+)\.(?:png|jpe?g)$")


def frame_key(path: Path) -> str | None:
    match = NAME.search(path.name)
    return f"{match.group('variant')}/{match.group('name')}" if match else None


# Stage 24, part 3: the frames of the gallery of the places (polnoch-prod-gallery-<type>-<light>) are not compared with
# references; tools/ci/gallery.py lays them out in sheets.
GALLERY = re.compile(r"^[a-z]+/gallery-")


def screenshots(directories: list[Path]) -> dict[str, Path]:
    found: dict[str, Path] = {}
    for directory in directories:
        if not directory.is_dir():
            continue
        for path in sorted(directory.rglob("*")):
            if path.suffix.lower() in SUFFIXES:
                key = frame_key(path)
                if key and not GALLERY.match(key):
                    found[key] = path
    return found


def references() -> dict[str, Path]:
    return {f"{path.parent.name}/{path.stem}": path for path in sorted(REFERENCES.glob("*/*.jpg"))}


def review_list() -> set[str]:
    if not REVIEW.exists():
        return set()
    lines = (line.split("#")[0].strip() for line in REVIEW.read_text(encoding="utf-8").splitlines())
    return {line for line in lines if line}


def load_tolerances() -> dict:
    if TOLERANCES.exists():
        return json.loads(TOLERANCES.read_text(encoding="utf-8"))
    return {"default": {"mean": DEFAULT_MEAN, "share": DEFAULT_SHARE}, "frames": {}}


def reference_copy(image):
    """What a frame becomes as a reference: shrunk to REFERENCE_SIZE and saved as a JPEG."""
    import io

    from PIL import Image

    buffer = io.BytesIO()
    image.convert("RGB").resize(REFERENCE_SIZE, Image.Resampling.BOX).save(buffer, "JPEG", quality=85, optimize=True)
    buffer.seek(0)
    return Image.open(buffer)


def load_frame(path: Path):
    """A screenshot as RGB; of a picture printed by --print, its left part: the screenshot at full size."""
    from PIL import Image

    with Image.open(path) as image:
        frame = image.convert("RGB")
    if COMPARED in path.name:
        frame = frame.crop((0, 0, round(frame.width / 1.5), frame.height))
    return frame


def small(path: Path):
    """The frame as it is compared: through the same steps as a reference (shrunk, a JPEG), then shrunk to 160x90."""
    import numpy as np
    from PIL import Image

    frame = load_frame(path)
    frame = frame if frame.size == REFERENCE_SIZE else reference_copy(frame).convert("RGB")
    return np.asarray(frame.resize(COMPARE_SIZE, Image.Resampling.BOX), dtype=np.float32)


def difference(a, b) -> tuple[float, float, object]:
    import numpy as np

    diff = np.abs(a - b).max(axis=2)
    return float(diff.mean()), float((diff > SHARP).mean() * 100.0), diff


def composite(current: Path, reference: Path | None, diff) -> object:
    """The screenshot at full size; to its right the reference and the map of differences, each at half size."""
    import numpy as np
    from PIL import Image, ImageDraw

    shot = load_frame(current)
    width, height = shot.size
    half = (width // 2, height // 2)
    canvas = Image.new("RGB", (width + half[0], height), (24, 24, 24))
    canvas.paste(shot, (0, 0))
    pen = ImageDraw.Draw(canvas)
    if reference is not None:
        with Image.open(reference) as image:
            canvas.paste(image.convert("RGB").resize(half, Image.Resampling.BILINEAR), (width, 0))
        heat = np.clip(diff * 3.0, 0, 255).astype("uint8")
        canvas.paste(Image.fromarray(heat, "L").resize(half, Image.Resampling.NEAREST).convert("RGB"), (width, half[1]))
        pen.text((width + 4, 4), "reference", fill=(255, 255, 0))
        pen.text((width + 4, half[1] + 4), "difference x3", fill=(255, 255, 0))
    else:
        pen.text((width + 4, 4), "no reference: a new frame", fill=(255, 255, 0))
    return canvas


def update(directories: list[Path]) -> int:
    from PIL import Image

    frames = screenshots(directories)
    for key, path in frames.items():
        target = REFERENCES / f"{key}.jpg"
        target.parent.mkdir(parents=True, exist_ok=True)
        load_frame(path).resize(REFERENCE_SIZE, Image.Resampling.BOX).save(target, "JPEG", quality=85, optimize=True)
    print(f"wrote {len(frames)} reference(s) into {REFERENCES.relative_to(ROOT)}")
    return 0 if frames else 1


def calibrate(directories: list[Path], keep: bool) -> int:
    """Tolerances from several runs of the same code: half as much again as the worst difference seen, and a margin.

    With keep, each frame keeps the larger of its current tolerance and the new one: runs of another version of the code
    can be added to what earlier runs have shown, without measuring frames that changed between versions.
    """
    runs = [screenshots([directory]) for directory in directories]
    keys = sorted(set().union(*runs))
    kept = load_tolerances().get("frames", {}) if keep else {}
    frames = {}
    for key in keys:
        shots = [small(run[key]) for run in runs if key in run]
        worst_mean = worst_share = 0.0
        for a, b in itertools.combinations(shots, 2):
            mean, share, _ = difference(a, b)
            worst_mean, worst_share = max(worst_mean, mean), max(worst_share, share)
        mean = round(max(DEFAULT_MEAN, worst_mean * 1.5 + 0.5), 1)
        share = round(max(DEFAULT_SHARE, worst_share * 1.5 + 0.5), 1)
        seen = [round(worst_mean, 2), round(worst_share, 2)]
        if keep and key in kept:
            old = kept[key]
            mean, share = max(mean, old["mean"]), max(share, old["share"])
            seen = [max(seen[0], old.get("seen", [0, 0])[0]), max(seen[1], old.get("seen", [0, 0])[1])]
        if mean > DEFAULT_MEAN or share > DEFAULT_SHARE:
            frames[key] = {"mean": mean, "share": share, "seen": seen}
    if keep:
        frames.update({key: value for key, value in kept.items() if key not in frames})
        frames = dict(sorted(frames.items()))
    data = {"default": {"mean": DEFAULT_MEAN, "share": DEFAULT_SHARE}, "frames": frames}
    TOLERANCES.parent.mkdir(parents=True, exist_ok=True)
    TOLERANCES.write_text(json.dumps(data, indent=1, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"{len(frames)} of {len(keys)} frames need a tolerance of their own; wrote {TOLERANCES.relative_to(ROOT)}")
    return 0


def compare(directories: list[Path], print_frames: bool, report: Path | None) -> int:
    sys.path.insert(0, str(Path(__file__).resolve().parent))
    from print_images import print_image  # noqa: E402

    tolerances = load_tolerances()
    default = tolerances.get("default", {"mean": DEFAULT_MEAN, "share": DEFAULT_SHARE})
    frames = screenshots(directories)
    refs = references()
    review = review_list()
    rows = []
    to_print = []

    for key, path in sorted(frames.items()):
        tolerance = tolerances.get("frames", {}).get(key, default)
        reference = refs.get(key)
        if reference is None:
            rows.append((key, "NEW", None, None, tolerance))
            to_print.append((key, path, None, None))
            continue
        mean, share, diff = difference(small(path), small(reference))
        differs = mean > tolerance["mean"] or share > tolerance["share"]
        status = "DIFFERS" if differs else "REVIEW" if any(fnmatch.fnmatchcase(key, line) for line in review) else "same"
        rows.append((key, status, mean, share, tolerance))
        if status != "same":
            to_print.append((key, path, reference, diff))

    missing = sorted(key for key in refs if key not in frames and key.split("/")[0] in {k.split("/")[0] for k in frames})
    for key in missing:
        rows.append((key, "MISSING", None, None, default))

    lines = [f"{'frame':44} {'status':8} {'mean':>6} {'share %':>8}   tolerance"]
    for key, status, mean, share, tolerance in sorted(rows, key=lambda row: (row[1] == "same", row[1] == "REVIEW", row[0])):
        shown_mean = f"{mean:6.2f}" if mean is not None else "     -"
        shown_share = f"{share:8.2f}" if share is not None else "       -"
        lines.append(f"{key:44} {status:8} {shown_mean} {shown_share}   {tolerance['mean']} / {tolerance['share']}")
    counts = {status: sum(1 for row in rows if row[1] == status) for status in ("same", "REVIEW", "DIFFERS", "NEW", "MISSING")}
    lines.append(f"{len(frames)} screenshot(s): {counts['same'] + counts['REVIEW']} as their reference ({counts['REVIEW']} of them on the review list), "
                 f"{counts['DIFFERS']} differ, {counts['NEW']} new, {counts['MISSING']} reference(s) without a screenshot")
    text = "\n".join(lines)
    print(text)
    if report is not None:
        report.parent.mkdir(parents=True, exist_ok=True)
        report.write_text(text + "\n", encoding="utf-8")

    if counts["DIFFERS"] or counts["NEW"]:
        annotate("notice", f"screenshots: {counts['DIFFERS']} differ from their reference, {counts['NEW']} new — printed in the log for review")
    if counts["MISSING"]:
        annotate("warning", f"screenshots: {counts['MISSING']} reference(s) have no screenshot: " + ", ".join(missing[:10]))

    if print_frames and to_print:
        import tempfile

        with tempfile.TemporaryDirectory() as temp:
            for key, path, reference, diff in to_print:
                picture = composite(path, reference, diff)
                variant, name = key.split("/")
                out = Path(temp) / f"{COMPARED}polnoch-{variant}-{name}.png"
                picture.save(out)
                print_image(out)
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("directories", nargs="+", type=Path)
    parser.add_argument("--print", dest="print_frames", action="store_true", help="print the differing and new frames into the log")
    parser.add_argument("--report", type=Path, help="also write the table into this file")
    parser.add_argument("--update", action="store_true", help="write these screenshots as the new references")
    parser.add_argument("--calibrate", action="store_true", help="tolerances from these runs of the same code")
    parser.add_argument("--keep", action="store_true", help="with --calibrate: no tolerance gets smaller than it is")
    args = parser.parse_args()
    if args.update:
        return update(args.directories)
    if args.calibrate:
        return calibrate(args.directories, args.keep)
    return compare(args.directories, args.print_frames, args.report)


if __name__ == "__main__":
    sys.exit(main())
