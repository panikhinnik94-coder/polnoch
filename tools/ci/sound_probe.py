#!/usr/bin/env python3
"""Measures the recorded sounds of the game and prints the table into the CI log.

    python tools/ci/sound_probe.py [PREFIX ...]

The Claude sandbox cannot download Minecraft, and a session cannot listen to anything: to build the mod's sounds of
the game's own recordings (tools/gen_sounds.py points at them by name, the files themselves are never copied into the
mod), it has to know which files a sound event plays and how long, how loud and how dark each of them is. This script
reads the assets Loom has downloaded (`./gradlew downloadAssets`) and prints two tables:

    FILE   <path under sounds/> <seconds> <channels> <rate> <LUFS integrated> <LUFS of the loudest 400 ms>
           <true peak, dBFS> <spectral centroid, Hz> <% of the energy under 250 Hz> <% above 4 kHz>
    EVENT  <event id> = <file>[*volume][@pitch][w<weight>][~<attenuation distance>][stream][event] ...

Only names and measurements are printed, never the audio. With prefixes, only the files and events under them
(`block/iron_door`, `entity.warden`). The music and the records are listed without being measured.
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import soundlib as sl  # noqa: E402

ASSET_ROOTS = [Path.home() / ".gradle" / "caches" / "fabric-loom" / "assets", Path(".gradle") / "loom-cache" / "assets"]
UNMEASURED = ("music/", "records/")


def find_index() -> tuple[Path, dict]:
    """The newest asset index Loom has, and the directory of the objects next to it."""
    found = []
    for root in ASSET_ROOTS:
        for index in (root / "indexes").glob("*.json") if (root / "indexes").is_dir() else []:
            try:
                objects = json.loads(index.read_text(encoding="utf-8")).get("objects", {})
            except (OSError, ValueError):
                continue
            if "minecraft/sounds.json" in objects:
                found.append((index.stat().st_mtime, root, index, objects))
    if not found:
        raise SystemExit("no asset index with minecraft/sounds.json under " + ", ".join(str(root) for root in ASSET_ROOTS)
                         + ": run ./gradlew downloadAssets first")
    _, root, index, objects = max(found, key=lambda item: item[0])
    print(f"asset index {index.name}: {len(objects)} objects")
    return root / "objects", objects


def path_of(objects_dir: Path, objects: dict, name: str) -> Path | None:
    entry = objects.get(name)
    if entry is None:
        return None
    digest = entry["hash"]
    path = objects_dir / digest[:2] / digest
    return path if path.is_file() else None


def spectrum_of(x: np.ndarray, rate: int) -> tuple[float, float, float]:
    """The spectral centroid (Hz), and the shares of the energy under 250 Hz and above 4 kHz (%)."""
    mono = x.mean(axis=1) if x.ndim == 2 else x
    if len(mono) < 64:
        return 0.0, 0.0, 0.0
    power = np.abs(np.fft.rfft(mono * np.hanning(len(mono)))) ** 2
    freqs = np.fft.rfftfreq(len(mono), 1.0 / rate)
    total = float(power.sum())
    if total <= 0:
        return 0.0, 0.0, 0.0
    centroid = float((freqs * power).sum() / total)
    return centroid, 100.0 * float(power[freqs < 250.0].sum()) / total, 100.0 * float(power[freqs > 4000.0].sum()) / total


def main() -> int:
    prefixes = tuple(sys.argv[1:])
    objects_dir, objects = find_index()
    sounds_json = path_of(objects_dir, objects, "minecraft/sounds.json")
    if sounds_json is None:
        raise SystemExit("minecraft/sounds.json is in the index but not downloaded: run ./gradlew downloadAssets")
    events = json.loads(sounds_json.read_text(encoding="utf-8"))

    def wanted_event(event: str) -> bool:
        return not prefixes or event.startswith(prefixes)

    used: dict[str, None] = {}
    print()
    print("EVENTS")
    for event in sorted(events):
        parts = []
        for sound in events[event].get("sounds", []):
            if isinstance(sound, str):
                sound = {"name": sound}
            name = sound["name"]
            text = name
            if sound.get("volume", 1.0) != 1.0:
                text += f"*{sound['volume']:g}"
            if sound.get("pitch", 1.0) != 1.0:
                text += f"@{sound['pitch']:g}"
            if sound.get("weight", 1) != 1:
                text += f"w{sound['weight']}"
            if sound.get("attenuation_distance", 16) != 16:
                text += f"~{sound['attenuation_distance']}"
            if sound.get("stream"):
                text += " stream"
            if sound.get("type") == "event":
                text += " event"
            elif wanted_event(event) or name.startswith(prefixes):
                used[name.removeprefix("minecraft:")] = None
            parts.append(text)
        if wanted_event(event) or any(part.startswith(prefixes) for part in parts if prefixes):
            print(f"EVENT {event} = {' | '.join(parts)}")

    import soundfile

    files = sorted(name[len("minecraft/sounds/"):-len(".ogg")] for name in objects
                   if name.startswith("minecraft/sounds/") and name.endswith(".ogg"))
    print()
    print("FILES  name seconds channels rate lufs_integrated lufs_momentary peak_dbfs centroid_hz low% high%")
    measured = 0
    for name in files:
        if prefixes and not name.startswith(prefixes) and name not in used:
            continue
        path = path_of(objects_dir, objects, f"minecraft/sounds/{name}.ogg")
        if path is None:
            print(f"FILE {name} missing")
            continue
        if name.startswith(UNMEASURED):
            info = soundfile.info(str(path))
            print(f"FILE {name} {info.frames / info.samplerate:.2f} {info.channels} {info.samplerate} - - - - - -")
            continue
        try:
            data, rate = soundfile.read(str(path), dtype="float64", always_2d=False)
        except Exception as problem:  # a file libsndfile cannot read is a line of the table, not the end of it
            print(f"FILE {name} unreadable ({problem})")
            continue
        channels = 1 if data.ndim == 1 else data.shape[1]
        centroid, low, high = spectrum_of(data, rate)
        print(f"FILE {name} {len(data) / rate:.3f} {channels} {rate} {sl.loudness(data, rate):.1f} {sl.momentary_max(data, rate):.1f}"
              f" {sl.true_peak(data):.1f} {centroid:.0f} {low:.0f} {high:.0f}", flush=measured % 200 == 0)
        measured += 1
    print()
    print(f"{len(events)} events, {len(files)} files, {measured} measured")
    return 0


if __name__ == "__main__":
    sys.exit(main())
