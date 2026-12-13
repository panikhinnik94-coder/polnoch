#!/usr/bin/env python3
"""Brings the recordings the sounds of the mod are made of into the repository.

    python tools/import_sound_sources.py 'breath/*' door/latch   import the recordings of the list whose names match
    python tools/import_sound_sources.py --all                   import every recording of the list (to try them out)
    python tools/import_sound_sources.py --prune                 remove the recordings no sound uses (before a commit)
    python tools/import_sound_sources.py --check                 fail if the folder is not what its index says (CI)
    python tools/import_sound_sources.py --clones DIR            where the upstream repositories are (or get) cloned

The sounds of the mod are built of recordings of real things and real instruments. tools/sound_sources.py is the list
of the recordings that may be used — which, and where each comes from; all of them are in the public domain (CC0). This
script takes a recording out of its upstream repository at the pinned commit, cuts the silence around it, mixes it to
mono where the list says so, brings it to 44.1 kHz and a common peak and writes it as `tools/sound_sources/<name>.ogg`.
The index next to the files remembers what each was made from (the upstream path, the SHA-256 of the upstream file,
the options, and for a clip of ESC-50 the author of its original), so --check notices a list that changed without its
files.

Only the excerpts the sounds use are committed (tools/gen_sounds.py --check fails on a recording nothing reads, and
on one that is missing): tools/gen_sounds.py reads them, CI renders every sound from them again, and nothing is
downloaded in a build. Upstream repositories are only needed here, when a recording is added. They are cloned without
their files (`--filter=blob:none`); git fetches just the files that are asked for.
"""

from __future__ import annotations

import argparse
import fnmatch
import hashlib
import io
import json
import re
import subprocess
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import soundlib as sl  # noqa: E402
from polnoch_tools import ROOT, annotate  # noqa: E402
from sound_sources import PACKS, REPOS, SOURCES, Source  # noqa: E402

FOLDER = ROOT / "tools" / "sound_sources"
INDEX = FOLDER / "index.json"
CREDITS = ROOT / "docs" / "CREDITS.md"
QUALITY = 0.8  # of the Vorbis encoder: the excerpts are processed further, so they are kept better than the sounds
PEAK = -1.0  # dBFS every excerpt is brought to
# Raise this when the way an excerpt is made changes: every file is then stale until it is imported again.
RECIPE = 1


def clone_of(repo: str, clones: Path) -> Path:
    """The local clone of an upstream repository (made without its files if it is not there yet)."""
    info = REPOS[repo]
    path = clones / repo
    if not (path / ".git").is_dir():
        clones.mkdir(parents=True, exist_ok=True)
        subprocess.run(["git", "-c", "gc.auto=0", "clone", "--quiet", "--filter=blob:none", "--no-checkout", info.url, str(path)], check=True)
    return path


def upstream_bytes(source: Source, clones: Path) -> bytes:
    pack = PACKS[source.pack]
    clone = clone_of(pack.repo, clones)
    path = f"{pack.root}/{source.path}" if pack.root else source.path
    commit = REPOS[pack.repo].commit
    result = subprocess.run(["git", "-c", "gc.auto=0", "-C", str(clone), "show", f"{commit}:{path}"], capture_output=True)
    if result.returncode != 0:
        # The commit may not be in a shallow clone yet.
        subprocess.run(["git", "-c", "gc.auto=0", "-C", str(clone), "fetch", "--quiet", "--filter=blob:none", "origin", commit], check=False)
        result = subprocess.run(["git", "-c", "gc.auto=0", "-C", str(clone), "show", f"{commit}:{path}"], capture_output=True)
    if result.returncode != 0:
        raise RuntimeError(f"{source.pack}: cannot read {path} at {commit[:12]}: {result.stderr.decode(errors='replace').strip()[:200]}")
    return result.stdout


_esc_licences: dict[str, dict] | None = None


def esc_origin(source: Source, clones: Path) -> dict:
    """
    Where a clip of ESC-50 comes from, by the dataset's own LICENSE file: the Freesound recording, its author and its
    licence. Only clips whose original is CC0 may be taken.
    """
    global _esc_licences
    if _esc_licences is None:
        clone = clone_of("esc50", clones)
        text = subprocess.run(["git", "-c", "gc.auto=0", "-C", str(clone), "show", f"{REPOS['esc50'].commit}:LICENSE"], capture_output=True, check=True)
        _esc_licences = {}
        pattern = re.compile(r"^- \[(.+?)\.ogg\]:\s+clip derived from (.*)\((https?://[^)]*)\) by (.*) \[(.+?)\]\s*$")
        for line in text.stdout.decode("utf-8").splitlines():
            found = pattern.match(line)
            if found:
                clip, title, url, author, licence = found.groups()
                _esc_licences[clip] = {"title": title.strip(" []"), "url": url, "author": author.strip(), "licence": licence}
    clip = re.sub(r"-\d+\.wav$", "", source.path)
    origin = _esc_licences.get(clip)
    if origin is None:
        raise RuntimeError(f"ESC-50 says nothing about where {source.path} comes from")
    if origin["licence"] != "CC0":
        raise RuntimeError(f"{source.path}: its original is {origin['licence']}, not CC0 ({origin['url']})")
    return {"title": origin["title"], "author": origin["author"], "url": origin["url"]}


def excerpt(data: np.ndarray, rate: int, source: Source) -> np.ndarray:
    """The part of a recording that is kept: cut, mixed down, trimmed, at 44.1 kHz and the common peak."""
    x = np.asarray(data, dtype=float)
    if source.cut:
        start, end = source.cut
        x = x[int(round(start * rate)):int(round(end * rate)) if end else None]
    if x.ndim == 2 and x.shape[1] > 2:
        x = x[:, :2]
    if x.ndim == 2 and not source.stereo:
        x = x.mean(axis=1)
    x = x - np.mean(x, axis=0)
    x = sl.resample(x, rate, sl.SR)
    level = np.abs(x).max(axis=1) if x.ndim == 2 else np.abs(x)
    peak = float(level.max())
    if peak <= 0:
        raise ValueError("the recording is silent")
    if not source.cut:
        # The silence before the sound (kept: 5 ms) and after it (kept: 40 ms past the last sample within 60 dB of the peak).
        heard = np.nonzero(level > peak * sl.db(-50.0))[0]
        last = np.nonzero(level > peak * sl.db(-60.0))[0]
        x = x[max(0, int(heard[0]) - sl.samples(0.005)):min(len(x), int(last[-1]) + sl.samples(0.04))]
    x = sl.fade(x, 0.002, 0.02 if len(x) > sl.samples(0.1) else 0.004)
    return x / float(np.max(np.abs(x))) * sl.db(PEAK)


def fingerprint(source: Source, digest: str) -> str:
    text = f"{RECIPE}|{source.pack}|{source.path}|{source.stereo}|{source.cut}|{digest}"
    return hashlib.sha256(text.encode("utf-8")).hexdigest()[:16]


def load_index() -> dict:
    if INDEX.exists():
        return json.loads(INDEX.read_text(encoding="utf-8"))
    return {"sources": {}}


def write_index(index: dict) -> None:
    index["packs"] = {name: {"repository": REPOS[pack.repo].url, "commit": REPOS[pack.repo].commit, "folder": pack.root, "title": pack.title,
                             "author": pack.author, "licence": pack.licence, "notice": pack.notice}
                      for name, pack in sorted(PACKS.items()) if any(source.pack == name for source in SOURCES.values())}
    index["sources"] = {name: index["sources"][name] for name in sorted(index["sources"]) if name in SOURCES}
    index["packs"] = {name: pack for name, pack in index["packs"].items() if any(entry["pack"] == name for entry in index["sources"].values())}
    INDEX.write_text(json.dumps(index, ensure_ascii=False, indent="\t") + "\n", encoding="utf-8")
    CREDITS.write_text(credits_text(index), encoding="utf-8")


def credits_text(index: dict) -> str:
    """docs/CREDITS.md: where every recording the sounds are made of comes from, and by whom."""
    count = {}
    for entry in index["sources"].values():
        count[entry["pack"]] = count.get(entry["pack"], 0) + 1
    lines = [
        "# Звуки: чьи записи",
        "",
        "<!-- Файл пишет tools/import_sound_sources.py по tools/sound_sources/index.json. Руками не править: --check в CI сверяет. -->",
        "",
        "С версии 0.4.4 все звуки мода собраны из записей настоящих вещей, людей, животных и инструментов. Записи лежат в",
        "`tools/sound_sources`, обработку описывают `tools/sound_designs.py`, `sound_music.py` и `voice_lines.py`. Синтеза",
        "речи и звуков самой Minecraft в моде нет. Каждая запись — общественное достояние (CC0 1.0): её можно использовать",
        "как угодно, указывать автора не обязательно. Мы указываем: из благодарности и чтобы происхождение любой записи",
        "можно было проверить.",
        "",
        f"## Наборы ({len(index['packs'])})",
        "",
        "| Набор | Автор | Откуда (коммит) | Лицензия и основание | Записей |",
        "|---|---|---|---|---|",
    ]
    for name, pack in sorted(index["packs"].items(), key=lambda item: (-count.get(item[0], 0), item[0])):
        where = pack["repository"].removeprefix("https://github.com/")
        folder = f" — `{pack['folder']}`" if pack["folder"] else ""
        lines.append(f"| {pack['title']} | {pack['author']} | [{where}]({pack['repository']}) (`{pack['commit'][:7]}`){folder} | "
                     f"{pack['licence']}: {pack['notice']} | {count.get(name, 0)} |")
    originals = sorted((name, entry["original"]) for name, entry in index["sources"].items() if "original" in entry)
    if originals:
        lines += [
            "",
            f"## Записи Freesound из ESC-50 ({len(originals)})",
            "",
            "ESC-50 (K. J. Piczak) — набор пятисекундных клипов с Freesound. Целиком он под CC BY-NC, но его файл LICENSE",
            "называет исходник каждого клипа и лицензию исходника. Взяты только клипы, чей исходник — CC0; импорт",
            "(`tools/import_sound_sources.py`) отказывается брать остальные.",
            "",
            "| Запись в моде | Исходник на Freesound | Автор |",
            "|---|---|---|",
        ]
        for name, original in originals:
            title = original["title"].replace("|", "/")
            lines.append(f"| `{name}` | [{title}]({original['url']}) | {original['author']} |")
    return "\n".join(lines) + "\n"


def bring(clones: Path, patterns: list[str]) -> int:
    """Imports the recordings of the list whose names match one of the patterns and that the folder lacks."""
    index = load_index()
    done = 0
    wanted = [name for name in SOURCES if any(fnmatch.fnmatch(name, pattern) for pattern in patterns)]
    for pattern in patterns:
        if not any(fnmatch.fnmatch(name, pattern) for name in SOURCES):
            annotate("error", f"tools/sound_sources.py lists no recording «{pattern}»", "tools/sound_sources.py")
            return 1
    for name in wanted:
        source = SOURCES[name]
        target = FOLDER / f"{name}.ogg"
        noted = index["sources"].get(name)
        if target.exists() and noted and noted.get("made_from") == fingerprint(source, noted.get("sha256", "")):
            continue
        import soundfile

        raw = upstream_bytes(source, clones)
        digest = hashlib.sha256(raw).hexdigest()
        data, rate = soundfile.read(io.BytesIO(raw), dtype="float64", always_2d=False)
        x = excerpt(data, rate, source)
        sl.write_ogg(target, x, sl.SR, QUALITY)
        index["sources"][name] = {"pack": source.pack, "path": source.path, "sha256": digest, "made_from": fingerprint(source, digest),
                                  "seconds": round(len(x) / sl.SR, 3), "channels": 1 if x.ndim == 1 else 2}
        if source.cut:
            index["sources"][name]["cut"] = list(source.cut)
        if source.pack == "esc50":
            index["sources"][name]["original"] = esc_origin(source, clones)
        done += 1
        if done % 25 == 0:
            write_index(index)
    write_index(index)
    size = sum(path.stat().st_size for path in FOLDER.rglob("*.ogg"))
    print(f"imported {done} recording(s); {len(index['sources'])} in tools/sound_sources, {size / 1024 / 1024:.1f} MiB")
    return 0


def on_disk() -> set[str]:
    return {path.relative_to(FOLDER).with_suffix("").as_posix() for path in FOLDER.rglob("*.ogg")} if FOLDER.exists() else set()


def prune() -> int:
    """Removes the recordings no sound reads: every sound is rendered once to find out which they are."""
    import gen_sounds

    used = gen_sounds.used_sources()
    index = load_index()
    removed = 0
    for name in sorted(on_disk() - used):
        (FOLDER / f"{name}.ogg").unlink()
        removed += 1
    index["sources"] = {name: entry for name, entry in index["sources"].items() if name in used}
    for folder in sorted((path for path in FOLDER.rglob("*") if path.is_dir()), reverse=True):
        if not any(folder.iterdir()):
            folder.rmdir()
    write_index(index)
    size = sum(path.stat().st_size for path in FOLDER.rglob("*.ogg"))
    print(f"removed {removed} recording(s) nothing uses; {len(index['sources'])} in tools/sound_sources, {size / 1024 / 1024:.1f} MiB")
    return 0


def problems() -> list[str]:
    """What is wrong with the folder: it must be what its index says, made of what the list says, all in the public domain."""
    found = []
    index = load_index()
    files = on_disk()
    for name, pack in PACKS.items():
        if pack.repo not in REPOS:
            found.append(f"pack {name}: no repository «{pack.repo}»")
        if pack.licence != "CC0-1.0":
            found.append(f"pack {name}: its licence is {pack.licence}; only recordings in the public domain (CC0) are taken")
    for name, source in SOURCES.items():
        if source.pack not in PACKS:
            found.append(f"{name}: no pack «{source.pack}»")
    if not CREDITS.exists() or CREDITS.read_text(encoding="utf-8") != credits_text(index):
        found.append("docs/CREDITS.md is not what the index says: run python tools/import_sound_sources.py --prune")
    for name in sorted(files | set(index["sources"])):
        noted = index["sources"].get(name)
        source = SOURCES.get(name)
        if source is None:
            found.append(f"{name}: tools/sound_sources.py does not list this recording")
        elif noted is None:
            found.append(f"{name}: the file is not in the index: import it with python tools/import_sound_sources.py {name}")
        elif name not in files:
            found.append(f"{name}: is in the index, the file is missing")
        elif noted.get("made_from") != fingerprint(source, noted.get("sha256", "")):
            found.append(f"{name}: was imported from something else: run python tools/import_sound_sources.py {name}")
        elif noted.get("pack") not in index.get("packs", {}) or index["packs"][noted["pack"]].get("licence") != "CC0-1.0":
            found.append(f"{name}: the index does not say its pack is in the public domain")
        elif source.pack == "esc50" and not noted.get("original", {}).get("author"):
            found.append(f"{name}: a clip of ESC-50 without the author of its original")
    return found


def check() -> int:
    found = problems()
    for problem in found:
        annotate("error", problem, "tools/sound_sources.py")
    if found:
        print(f"{len(found)} problem(s) with the recordings")
        return 1
    index = load_index()
    size = sum((FOLDER / f"{name}.ogg").stat().st_size for name in index["sources"])
    print(f"recordings OK: {len(index['sources'])} excerpts of {len(index['packs'])} packs ({len(SOURCES)} in the list), {size / 1024 / 1024:.1f} MiB, "
          "all in the public domain (CC0)")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("names", nargs="*", help="the recordings to import: names of tools/sound_sources.py, or patterns (fnmatch)")
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--all", action="store_true", help="import every recording of the list")
    parser.add_argument("--prune", action="store_true", help="remove the recordings no sound uses")
    parser.add_argument("--clones", type=Path, default=ROOT / "build" / "sound-clones")
    args = parser.parse_args()
    if args.check:
        return check()
    if args.prune:
        return prune()
    if not args.names and not args.all:
        parser.error("say which recordings to import (names or patterns), or --all, --prune, --check")
    return bring(args.clones, ["*"] if args.all else args.names)


if __name__ == "__main__":
    sys.exit(main())
