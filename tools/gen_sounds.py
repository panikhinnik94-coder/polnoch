#!/usr/bin/env python3
"""Generates the sounds of the mod (stage 10).

    python tools/gen_sounds.py                  render every sound, write the files the game reads and the previews
    python tools/gen_sounds.py --only 'door.*'  render only the sounds whose names match (fnmatch), keep the rest
    python tools/gen_sounds.py --check          fail if the committed files are not what this script makes
    python tools/gen_sounds.py --report         print the table of sounds (length, loudness, peak, brightness)
    python tools/gen_sounds.py --used           print the recordings the sounds are made of (tools/sound_sources)

What it writes:

    assets/polnoch/sounds/<group>/<name>_<n>.ogg   the sounds (OGG Vorbis; mono where the sound is in the world)
    assets/polnoch/sounds.json                     the sound events of the game: files, volume, how far each is heard
    polnoch/sounds/catalog.json                    what the code of both sides reads: the range of every event, the
                                                   lines (speaker, variants, how long each stays, the sound of a line of
                                                   text)
    assets/polnoch/lang/*.json                     subtitles of the events and the texts of the lines (the keys
                                                   subtitles.polnoch.* and voice.polnoch.*, kept at the end of the files)
    tools/sounds_manifest.json                     length, loudness and peak of every file as it was written
    build/previews/sounds/*.png                    a picture of every sound: its wave and its spectrum

Rules (docs/CONVENTIONS.md): every sound is made here and committed together with this script; a file edited by hand
does not pass --check. A sound is made of recordings (tools/sound_sources, brought in by tools/import_sound_sources.py)
and whatever is random in it is seeded by its name, so a run on another machine makes the same sound; the Vorbis bytes
may differ between machines, so --check does not compare bytes — it renders every sound again and compares what is
heard (length, loudness, the shape of the spectrum over time). Nothing here speaks: the lines of the script are text
(tools/voice_lines.py), and --check fails if a recording a sound needs is missing or is not in the public domain.
"""

from __future__ import annotations

import argparse
import fnmatch
import json
import math
import re
import sys
import time
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import soundlib as sl  # noqa: E402
from polnoch_tools import ASSETS, BUILD, RESOURCES, ROOT, annotate  # noqa: E402
from sound_designs import SOUNDS, Sound  # noqa: E402
import sound_music  # noqa: E402,F401  (adds the music, the accents and the ambience to SOUNDS)
import voice_lines  # noqa: E402
import import_sound_sources  # noqa: E402

SOUND_DIR = ASSETS / "sounds"
SOUNDS_JSON = ASSETS / "sounds.json"
CATALOG = RESOURCES / "polnoch" / "sounds" / "catalog.json"
MANIFEST = ROOT / "tools" / "sounds_manifest.json"
LANG_DIR = ASSETS / "lang"
PREVIEWS = BUILD / "previews" / "sounds"
# The sheet --check draws for the log of the build: the layers of the music and the accents between them.
OVERVIEW = ("music.calm", "music.tension", "music.search", "music.chase", "music.hiding", "music.downed", "stinger.heard", "stinger.spotted",
            "stinger.lost", "stinger.clear", "stinger.grab", "stinger.down")
LANG_PREFIXES = ("subtitles.polnoch.", "voice.polnoch.")
QUALITY = {"music": 0.45, "bed": 0.4}
DEFAULT_QUALITY = 0.5
# How far two renderings of one sound may be apart (soundlib.shape_distance, dB): the codec and the arithmetic of
# another processor move a sound by a fraction of a decibel, an edit by several.
SHAPE_TOLERANCE = 2.0
LOOPS = ("music.", "amb.lit", "amb.dark", "breath.hiding", "breath.wounded", "breath.bad", "nv.hum")


def is_loop(sound: Sound) -> bool:
    return sound.name.startswith(LOOPS)


def stem(name: str) -> str:
    """The path of an event's files under sounds/, without the variant: door.open → door/open."""
    group, _, rest = name.partition(".")
    return f"{group}/{rest.replace('.', '_')}"


def files_of(sound: Sound) -> list[str]:
    return [f"{stem(sound.name)}_{i + 1}" for i in range(sound.variants)] if sound.make else []


def trim(x: np.ndarray) -> np.ndarray:
    """Cuts the silence a tail leaves at the end of a sound (below −60 dB of its peak), keeping 20 ms."""
    level = np.abs(x).max(axis=1) if x.ndim == 2 else np.abs(x)
    peak = level.max()
    if peak <= 0:
        return x
    heard = np.nonzero(level > peak * 0.001)[0]
    return x[:min(len(x), heard[-1] + sl.samples(0.02))]


def render(sound: Sound, variant: int) -> np.ndarray:
    """One file of a sound, ready to be written: made, trimmed, faded and brought to the loudness of its kind."""
    x = np.asarray(sound.make(sl.rng_of(sound.name, variant), variant), dtype=float)
    if x.ndim == 2 and sound.reach > 0:
        raise ValueError(f"{sound.name} is heard in the world ({sound.reach} blocks), so it must be mono")
    if not is_loop(sound):
        x = sl.fade(trim(x), 0.002, 0.03)
    return sl.normalize(x, sound.kind)


def render_line(line: voice_lines.Line, variant: int) -> np.ndarray:
    """One file of a wordless line: what an enemy's throat does, from where the enemy stands."""
    x = np.asarray(line.make(sl.rng_of(f"voice.{line.id}", variant), variant), dtype=float)
    if x.ndim == 2:
        raise ValueError(f"{line.id} comes from an enemy, so it must be mono")
    return sl.normalize(sl.fade(trim(x), 0.002, 0.03), line.kind)


def all_files() -> dict[str, tuple[str, str, callable]]:
    """Every sound file of the mod: its path under sounds/ → (the name it goes by, its kind of loudness, what renders it)."""
    out: dict[str, tuple[str, str, callable]] = {}
    for sound in SOUNDS:
        for variant, file in enumerate(files_of(sound)):
            out[file] = (sound.name, sound.kind, lambda sound=sound, variant=variant: render(sound, variant))
    for file, (line, variant) in voice_lines.files().items():
        out[file] = (f"voice.{line.id}", line.kind, lambda line=line, variant=variant: render_line(line, variant))
    return out


def describe(x: np.ndarray, kind: str, rate: int = sl.SR) -> dict:
    return {
        "seconds": round(len(x) / rate, 3),
        "channels": 1 if x.ndim == 1 else x.shape[1],
        "lufs": round(sl.measure(x, kind, rate), 2),
        "peak": round(sl.true_peak(x), 2),
    }


def encode(path: Path, x: np.ndarray, kind: str, rate: int, quality: float) -> dict:
    """
    Writes a sound and describes what the file holds. The codec moves the loudness of noisy and of very short sounds
    by a fraction of a decibel and can lift a peak, so the file is read back and, if it is off, written again with
    the gain corrected: what is measured is what the game plays.
    """
    target = sl.LOUDNESS[kind][0]
    info: dict = {}
    for _ in range(4):
        sl.write_ogg(path, x, rate, quality)
        data, _ = sl.read_audio(path)
        info = describe(data, kind, rate)
        off = target - info["lufs"]
        over = info["peak"] + 0.3
        if abs(off) <= 0.15 and over <= 0:
            break
        x = x * sl.db(min(off, -over) if over > 0 else off)
    return info


# --- The files the game reads ----------------------------------------------------------------------------------

def sounds_json(manifest: dict) -> dict:
    """assets/polnoch/sounds.json."""
    by_name = {sound.name: sound for sound in SOUNDS}
    out = {}
    for sound in SOUNDS:
        entries = []
        source = by_name[sound.files] if sound.files else sound
        for file in files_of(source):
            entry: dict = {"name": f"polnoch:{file}"}
            if sound.volume != 1.0:
                entry["volume"] = sound.volume
            if sound.pitch != 1.0:
                entry["pitch"] = sound.pitch
            if sound.reach > 0 and sound.reach != 16.0:
                entry["attenuation_distance"] = int(round(sound.reach))
            if sound.stream or source.stream:
                entry["stream"] = True
            entries.append(entry)
        event: dict = {"sounds": entries}
        if sound.ru:
            event["subtitle"] = f"subtitles.polnoch.{sound.name}"
        out[sound.name] = event
    # A wordless line is a sound event of its own, with the game's subtitle; a line of text plays its speaker's carrier.
    for file, (line, variant) in voice_lines.files().items():
        entry = {"name": f"polnoch:{file}"}
        reach = voice_lines.SPEAKERS[line.speaker].reach
        if reach > 0 and reach != 16.0:
            entry["attenuation_distance"] = int(round(reach))
        out[voice_lines.event_of(line, variant)] = {"sounds": [entry], "subtitle": voice_lines.key_of(line, variant)}
    return dict(sorted(out.items()))


def game_catalog(manifest: dict) -> dict:
    """polnoch/sounds/catalog.json: what the code reads on both sides."""
    events = {}
    by_name = {sound.name: sound for sound in SOUNDS}
    for sound in SOUNDS:
        source = by_name[sound.files] if sound.files else sound
        lengths = [manifest["files"][file]["seconds"] for file in files_of(source) if file in manifest["files"]]
        entry: dict = {"reach": sound.reach}
        if lengths:
            entry["ticks"] = int(math.ceil(max(lengths) * 20.0))
        events[sound.name] = entry
    speakers = {name: {"reach": speaker.reach, "positional": speaker.positional} for name, speaker in voice_lines.SPEAKERS.items()}
    lines = {}
    for line in voice_lines.all_lines():
        entry = {"speaker": line.speaker, "words": line.words}
        if line.words:
            # A line of text stays for as long as it takes to read; what is heard is its speaker's carrier.
            entry["ticks"] = [voice_lines.text_ticks(line, variant) for variant in range(len(line.texts))]
            entry["sound"] = voice_lines.SPEAKERS[line.speaker].carrier
        else:
            entry["ticks"] = [int(math.ceil(manifest["files"].get(voice_lines.file_of(line, variant), {"seconds": 2.0})["seconds"] * 20.0))
                              for variant in range(len(line.texts))]
        lines[line.id] = entry
    return {"events": dict(sorted(events.items())), "speakers": speakers, "lines": dict(sorted(lines.items()))}


def lang_entries() -> dict[str, dict[str, str]]:
    """The keys this script owns in the lang files: subtitles of the events, speakers and texts of the voice lines."""
    out: dict[str, dict[str, str]] = {"ru_ru": {}, "en_us": {}}
    for sound in SOUNDS:
        if sound.ru:
            if not sound.en:
                raise ValueError(f"{sound.name} has a Russian subtitle and no English one")
            out["ru_ru"][f"subtitles.polnoch.{sound.name}"] = sound.ru
            out["en_us"][f"subtitles.polnoch.{sound.name}"] = sound.en
    for name, speaker in voice_lines.SPEAKERS.items():
        out["ru_ru"][f"voice.polnoch.speaker.{name}"] = speaker.ru
        out["en_us"][f"voice.polnoch.speaker.{name}"] = speaker.en
    for line in voice_lines.all_lines():
        for variant, (ru, en) in enumerate(line.texts):
            out["ru_ru"][voice_lines.key_of(line, variant)] = ru
            out["en_us"][voice_lines.key_of(line, variant)] = en
    return out


def lang_text(language: str, entries: dict[str, str]) -> str:
    """The lang file with this script's keys taken out of wherever they were and written, sorted, at its end."""
    file = LANG_DIR / f"{language}.json"
    lines = file.read_text(encoding="utf-8").split("\n")
    kept = [line for line in lines if not line.strip().startswith(tuple(f'"{prefix}' for prefix in LANG_PREFIXES))]
    end = max(i for i, line in enumerate(kept) if line.strip() == "}")
    body = kept[:end]
    while body and not body[-1].strip():
        body.pop()
    body[-1] = body[-1].rstrip().rstrip(",") + ","
    ours = [f"\t{json.dumps(key, ensure_ascii=False)}: {json.dumps(text, ensure_ascii=False)}," for key, text in sorted(entries.items())]
    ours[-1] = ours[-1].rstrip(",")
    text = "\n".join(body + [""] + ours + ["}"]) + "\n"
    json.loads(text)
    return text


def dumps(data: dict) -> str:
    return json.dumps(data, ensure_ascii=False, indent="\t") + "\n"


def texts(manifest: dict) -> dict[Path, str]:
    entries = lang_entries()
    return {
        SOUNDS_JSON: dumps(sounds_json(manifest)),
        CATALOG: dumps(game_catalog(manifest)),
        LANG_DIR / "ru_ru.json": lang_text("ru_ru", entries["ru_ru"]),
        LANG_DIR / "en_us.json": lang_text("en_us", entries["en_us"]),
    }


# --- The catalog's own rules -----------------------------------------------------------------------------------

def problems_of_catalog() -> list[str]:
    problems = []
    names = [sound.name for sound in SOUNDS]
    for name in sorted({n for n in names if names.count(n) > 1}):
        problems.append(f"{name}: defined twice")
    by_name = {sound.name: sound for sound in SOUNDS}
    for sound in SOUNDS:
        if sound.kind not in sl.LOUDNESS:
            problems.append(f"{sound.name}: unknown kind of loudness «{sound.kind}»")
        if sound.files and sound.files not in by_name:
            problems.append(f"{sound.name}: plays the files of {sound.files}, which is not in the catalog")
        if not sound.make and not sound.files:
            problems.append(f"{sound.name}: has nothing to play")
        if not 0.0 < sound.volume <= 1.0:
            problems.append(f"{sound.name}: volume {sound.volume} is not in (0, 1]")
        if bool(sound.ru) != bool(sound.en):
            problems.append(f"{sound.name}: a subtitle in one language only")
        if sound.reach > 0 and not sound.ru and not is_loop(sound):
            problems.append(f"{sound.name}: a sound of the world without a subtitle")
    # The animations of the enemies (tools/entity_anims.py) name their sounds.
    try:
        import entity_anims
        for name in entity_anims.SOUNDS:
            if name not in by_name:
                problems.append(f"{name}: the animations play it, the catalog does not have it")
    except ImportError as error:
        problems.append(f"cannot read the sounds of the animations: {error}")
    # Sounds the trials play by name.
    for file in sorted((RESOURCES / "data").glob("*/polnoch/trial/*.json")):
        for action in actions_of(json.loads(file.read_text(encoding="utf-8"))):
            if action.get("type") == "sound":
                sound = str(action.get("sound", ""))
                if not sound.startswith("polnoch:"):
                    problems.append(f"{file.name}: plays {sound}: a round has its own sounds only")
                elif sound[len("polnoch:"):] not in by_name:
                    problems.append(f"{file.name}: plays {sound}, which is not in the catalog")
            if action.get("type") == "say" and str(action.get("line", "")) not in voice_lines.ids():
                problems.append(f"{file.name}: says «{action.get('line')}», which is not a line")
    problems += voice_lines.problems()
    for name, speaker in voice_lines.SPEAKERS.items():
        if speaker.carrier and speaker.carrier not in by_name:
            problems.append(f"speaker {name}: its lines are marked by {speaker.carrier}, which is not in the catalog")
    problems += problems_of_code(by_name)
    return problems


def problems_of_code(by_name: dict[str, Sound]) -> list[str]:
    """What the game's code names: the constants of Sfx, the accents, the layers of the music, the voices of the enemies."""
    problems = []
    java = ROOT / "src" / "main" / "java" / "dev" / "polnoch"
    client = ROOT / "src" / "client" / "java" / "dev" / "polnoch" / "client"
    named: dict[str, str] = {}
    for file, pattern in ((java / "sound" / "Sfx.java", r'PolnochSounds\.require\("([a-z0-9_.]+)"\)'),
                          (java / "sound" / "SoundCue.java", r'^\t[A-Z_]+\("([a-z0-9_.]+)"\)'),
                          (client / "sound" / "MusicDirector.java", r'^\t\t[A-Z_]+\("([a-z0-9_.]+)"')):
        if not file.exists():
            problems.append(f"{file.relative_to(ROOT)}: is missing")
            continue
        for name in re.findall(pattern, file.read_text(encoding="utf-8"), re.M):
            named[name] = file.name
            if name not in by_name:
                problems.append(f"{file.name}: names the sound {name}, which is not in the catalog")
    # Every sound of the catalog has its constant; a footstep of a floor and a gait is found by name (Sfx.step).
    for sound in SOUNDS:
        if sound.name not in named and not re.fullmatch(r"step\.[a-z]+\.(sneak|walk|run)", sound.name):
            problems.append(f"{sound.name}: no constant in Sfx.java plays it")
    # What an enemy says at a moment: the moments the round knows must be lines of some voice, and a voice an enemy
    # file names must be one that speaks from a place.
    speakers = {speaker for speaker, entry in voice_lines.SPEAKERS.items() if entry.positional}
    cues = {line.id.split(".", 1)[1] for line in voice_lines.all_lines() if line.speaker in speakers and line.id.count(".") == 1}
    round_sound = java / "trial" / "RoundSound.java"
    if round_sound.exists():
        text = round_sound.read_text(encoding="utf-8")
        for cue in sorted(set(re.findall(r'bark\([a-z]+, "([a-z_]+)"\)', text)) | set(re.findall(r'-> "([a-z_]+)";', text))
                          | set(re.findall(r'\? "([a-z_]+)" : null', text))):
            if cue not in cues:
                problems.append(f"RoundSound.java: an enemy says «{cue}», which no voice has")
    for file in sorted((RESOURCES / "data").glob("*/polnoch/enemy/*.json")):
        voice = json.loads(file.read_text(encoding="utf-8")).get("voice")
        if voice is not None and voice not in speakers:
            problems.append(f"{file.name}: the voice «{voice}» is not a speaker with a place")
    return problems


def actions_of(node) -> list[dict]:
    found = []
    if isinstance(node, dict):
        if isinstance(node.get("type"), str) and ("sound" in node or "line" in node):
            found.append(node)
        for value in node.values():
            found += actions_of(value)
    elif isinstance(node, list):
        for value in node:
            found += actions_of(value)
    return found


# --- Previews --------------------------------------------------------------------------------------------------

def spectrogram(x: np.ndarray, width: int, height: int) -> np.ndarray:
    """A picture of a sound: time across, pitch up (50 Hz – 16 kHz, logarithmic), loudness as brightness (60 dB)."""
    from scipy import signal

    mono = x.mean(axis=1) if x.ndim == 2 else x
    if len(mono) < 1024:
        mono = np.concatenate([mono, np.zeros(1024 - len(mono))])
    nper = 1024 if len(mono) < sl.SR * 4 else 2048
    freqs, _, z = signal.stft(mono, fs=sl.SR, nperseg=nper, noverlap=nper * 3 // 4)
    power = 20.0 * np.log10(np.abs(z) + 1e-9)
    top = power.max()
    rows = np.geomspace(50.0, 16000.0, height)
    index = np.clip(np.searchsorted(freqs, rows), 0, len(freqs) - 1)
    cols = np.clip((np.arange(width) * power.shape[1] / width).astype(int), 0, power.shape[1] - 1)
    image = power[index][:, cols]
    image = np.clip((image - (top - 60.0)) / 60.0, 0.0, 1.0)[::-1]
    return image


def sheet(group: str, rendered: list[tuple[Sound, int, np.ndarray, dict]], target: Path) -> None:
    from PIL import Image, ImageDraw

    row_h, wave_w, spec_w, text_w = 74, 260, 420, 330
    image = Image.new("RGB", (text_w + wave_w + spec_w + 30, row_h * len(rendered) + 28), (14, 16, 18))
    draw = ImageDraw.Draw(image)
    draw.text((8, 6), f"{group}: wave and spectrum (50 Hz - 16 kHz, 60 dB)", fill=(230, 230, 230))
    for row, (sound, variant, x, info) in enumerate(rendered):
        top = 28 + row * row_h
        draw.text((8, top + 4), f"{sound.name} #{variant + 1}", fill=(240, 220, 140))
        draw.text((8, top + 20), f"{info['seconds']:.2f} s, {info['lufs']:.1f} LUFS ({sound.kind}), peak {info['peak']:.1f} dB", fill=(190, 190, 190))
        draw.text((8, top + 36), f"volume {sound.volume}, reach {sound.reach:g}, {sound.en or ''}"[:54], fill=(140, 150, 160))
        mono = x.mean(axis=1) if x.ndim == 2 else x
        # The wave: the peak of each column.
        columns = np.array_split(np.abs(mono), wave_w) if len(mono) >= wave_w else [np.abs(mono)]
        for i, column in enumerate(columns):
            level = float(column.max()) if len(column) else 0.0
            half = int(level * (row_h - 12) / 2)
            middle = top + row_h // 2
            draw.line((text_w + i, middle - half, text_w + i, middle + half), fill=(120, 200, 160))
        spec = spectrogram(x, spec_w, row_h - 8)
        colour = np.zeros((spec.shape[0], spec.shape[1], 3), dtype=np.uint8)
        colour[..., 0] = (255 * spec ** 0.7).astype(np.uint8)
        colour[..., 1] = (255 * spec ** 1.6).astype(np.uint8)
        colour[..., 2] = (120 * (1.0 - spec) * spec * 2.0).astype(np.uint8)
        image.paste(Image.fromarray(colour), (text_w + wave_w + 16, top + 4))
    target.parent.mkdir(parents=True, exist_ok=True)
    image.save(target)


def write_previews(rendered: dict[str, list[tuple[Sound, int, np.ndarray, dict]]]) -> None:
    for group, rows in rendered.items():
        for part in range(0, len(rows), 12):
            suffix = "" if len(rows) <= 12 else f"_{part // 12 + 1}"
            sheet(group, rows[part:part + 12], PREVIEWS / f"{group}{suffix}.png")


# --- Rendering and checking ------------------------------------------------------------------------------------

def load_manifest() -> dict:
    if MANIFEST.exists():
        return {"files": json.loads(MANIFEST.read_text(encoding="utf-8")).get("files", {})}
    return {"files": {}}


def generate(only: str | None, previews: bool) -> int:
    problems = problems_of_catalog()
    if problems:
        for problem in problems:
            annotate("error", problem, "tools/sound_designs.py")
        return 1
    manifest = load_manifest()
    started = time.time()
    rendered: dict[str, list] = {}
    by_name = {sound.name: sound for sound in SOUNDS}
    lines = {f"voice.{line.id}": line for line in voice_lines.all_lines()}
    files = all_files()
    wanted = set(files)
    count = 0
    for file, (name, kind, make) in files.items():
        if only and not fnmatch.fnmatch(name, only):
            continue
        x = make()
        info = encode(SOUND_DIR / f"{file}.ogg", x, kind, sl.SR, QUALITY.get(kind, DEFAULT_QUALITY))
        if abs(info["lufs"] - sl.LOUDNESS[kind][0]) > 0.5:
            annotate("error", f"{file}: {info['lufs']} LUFS, cannot be brought to the loudness of «{kind}» without clipping: "
                              "give it more body or a quieter kind", "tools/sound_designs.py")
            return 1
        manifest["files"][file] = info | {"kind": kind}
        # A wordless line is drawn on the sheets as the sound it is: its speaker's reach, its caption.
        shown = by_name.get(name) or as_sound(name, lines[name])
        rendered.setdefault("voice_" + name.split(".")[1] if name in lines else name.split(".")[0], []).append((shown, int(file.rsplit("_", 1)[1]) - 1, x, info))
        count += 1
    # Files nothing plays any more go away.
    for path in sorted(SOUND_DIR.rglob("*.ogg")):
        file = path.relative_to(SOUND_DIR).with_suffix("").as_posix()
        if file not in wanted:
            path.unlink()
            print(f"removed {path.relative_to(ROOT)}")
    manifest["files"] = {file: manifest["files"][file] for file in sorted(manifest["files"]) if file in wanted}
    MANIFEST.write_text(dumps(manifest), encoding="utf-8")
    for path, text in texts(manifest).items():
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")
    if previews and rendered:
        write_previews(rendered)
    size = sum(path.stat().st_size for path in SOUND_DIR.rglob("*.ogg"))
    print(f"rendered {count} sound file(s) in {time.time() - started:.0f} s; {len(wanted)} files, {size / 1024 / 1024:.1f} MiB; "
          f"{len(SOUNDS)} events, {len(voice_lines.all_lines())} lines ({sum(1 for line in voice_lines.all_lines() if line.words)} of text)")
    return 0


def as_sound(name: str, line: voice_lines.Line) -> Sound:
    """A wordless line described the way a sound of the catalog is (for the sheets)."""
    return Sound(name, line.make, line.kind, len(line.texts), 1.0, voice_lines.SPEAKERS[line.speaker].reach, *line.texts[0])


def check() -> int:
    problems = [("tools/sound_designs.py", problem) for problem in problems_of_catalog()]
    # The recordings: what the folder holds must be what its index says, and all of it in the public domain.
    problems += [("tools/sound_sources/index.json", problem) for problem in import_sound_sources.problems()]
    recordings: set[str] = set()
    manifest = load_manifest()
    by_name = {sound.name: sound for sound in SOUNDS}
    files = all_files()
    on_disk = {path.relative_to(SOUND_DIR).with_suffix("").as_posix() for path in SOUND_DIR.rglob("*.ogg")} if SOUND_DIR.exists() else set()
    for file in sorted(set(files) - on_disk):
        problems.append((f"sounds/{file}.ogg", "is missing: run python tools/gen_sounds.py"))
    for file in sorted(on_disk - set(files)):
        problems.append((f"sounds/{file}.ogg", "nothing plays this file"))
    worst = 0.0
    overview = {}
    for file, (event, kind, make) in sorted(files.items()):
        if file not in on_disk:
            continue
        name = f"sounds/{file}.ogg"
        sound = by_name.get(event)
        data, rate = sl.read_audio(SOUND_DIR / f"{file}.ogg")
        problems += [(name, problem) for problem in file_problems(data, rate, kind, manifest["files"].get(file), sound is None or sound.reach > 0)]
        try:
            sl.USED.clear()
            fresh = make()
        except FileNotFoundError as missing:
            problems.append((name, f"cannot be made: {missing}"))
            continue
        # A sound of the mod is made of recordings of real things: one drawn from oscillators alone sounds like a toy.
        if not sl.USED:
            problems.append((name, "is not made of any recording (tools/sound_sources): the mod has no synthesized sounds"))
        recordings |= sl.USED
        if event in OVERVIEW and file.endswith("_1"):
            overview[event] = (sound, 0, data, describe(data, kind, rate))
        if abs(len(fresh) - len(data)) > max(64, 0.02 * len(fresh)):
            problems.append((name, f"is {len(data) / rate:.3f} s long, the generator makes {len(fresh) / sl.SR:.3f} s"))
            continue
        distance = sl.shape_distance(sl.shape_of(fresh), sl.shape_of(data, rate))
        worst = max(worst, distance)
        if distance > SHAPE_TOLERANCE:
            problems.append((name, f"differs from what the generator makes by {distance:.1f} dB (more than {SHAPE_TOLERANCE})"))
    for path, text in texts(manifest).items():
        if not path.exists() or path.read_text(encoding="utf-8") != text:
            problems.append((str(path.relative_to(ROOT)), "differs from what the generator writes: run python tools/gen_sounds.py"))
    # Every recording in the repository is there because a sound is made of it (when every sound could be rendered).
    if set(files) <= on_disk and not any("cannot be made" in message for _file, message in problems):
        for recording in sorted(import_sound_sources.on_disk() - recordings):
            problems.append((f"tools/sound_sources/{recording}.ogg", "no sound is made of this recording: python tools/import_sound_sources.py --prune"))
    for file, message in problems:
        annotate("error", message, file)
    # What the states of the game sound like, as the files on the disk have it: one sheet for the log of the build.
    if all(name in overview for name in OVERVIEW):
        sheet("the sound of each state (the files of the mod)", [overview[name] for name in OVERVIEW], PREVIEWS / "overview.png")
    if problems:
        print(f"{len(problems)} sound problem(s)")
        return 1
    print(f"sounds OK: {len(SOUNDS)} events and {len(voice_lines.all_lines())} lines in {len(files)} files, made of {len(recordings)} recordings "
          f"in the public domain; every file is within {sl.TOLERANCE:g} LU of the loudness of its kind and does not clip; rendered again, "
          f"the farthest is {worst:.2f} dB from its file")
    return 0


def file_problems(data: np.ndarray, rate: int, kind: str, noted: dict | None, positional: bool) -> list[str]:
    """What is wrong with a sound file as it is on the disk."""
    problems = []
    if positional and data.ndim != 1:
        problems.append("a sound of the world must be mono")
    target = sl.LOUDNESS[kind][0]
    measured = sl.measure(data, kind, rate)
    if abs(measured - target) > sl.TOLERANCE:
        problems.append(f"is {measured:.1f} LUFS, its kind «{kind}» is {target:g} (±{sl.TOLERANCE:g})")
    peak = sl.true_peak(data)
    if peak > 0.0:
        problems.append(f"its true peak is {peak:.2f} dBFS: it clips")
    if noted is None:
        problems.append("is not in tools/sounds_manifest.json")
    else:
        if abs(noted["seconds"] - len(data) / rate) > 0.005:
            problems.append(f"is {len(data) / rate:.3f} s long, the manifest says {noted['seconds']}")
        if abs(noted["lufs"] - measured) > 0.6:
            problems.append(f"is {measured:.2f} LUFS, the manifest says {noted['lufs']}")
    return problems


def report() -> int:
    manifest = load_manifest()
    print(f"{'event':30s} {'files':>5s} {'kind':8s} {'seconds':>8s} {'LUFS':>7s} {'peak':>6s} {'volume':>6s} {'reach':>5s}")
    for sound in SOUNDS:
        files = files_of(sound)
        if not files:
            print(f"{sound.name:30s} {'→ ' + sound.files}")
            continue
        infos = [manifest["files"][file] for file in files if file in manifest["files"]]
        if not infos:
            print(f"{sound.name:30s} not rendered")
            continue
        print(f"{sound.name:30s} {len(files):5d} {sound.kind:8s} {np.mean([i['seconds'] for i in infos]):8.2f} "
              f"{np.mean([i['lufs'] for i in infos]):7.1f} {max(i['peak'] for i in infos):6.1f} {sound.volume:6.2f} {sound.reach:5g}")
    return 0


def used_sources() -> set[str]:
    """The recordings the sounds are made of: every sound is rendered once and what it reads is written down."""
    sl.USED.clear()
    for _name, _kind, make in all_files().values():
        make()
    return set(sl.USED)


def used() -> int:
    for name in sorted(used_sources()):
        print(name)
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--check", action="store_true", help="compare the committed files with what this script makes")
    parser.add_argument("--only", help="render only the sounds whose names match this pattern")
    parser.add_argument("--report", action="store_true", help="print the table of sounds")
    parser.add_argument("--used", action="store_true", help="print the recordings the sounds are made of")
    parser.add_argument("--no-previews", action="store_true")
    args = parser.parse_args()
    if args.check:
        return check()
    if args.report:
        return report()
    if args.used:
        return used()
    return generate(args.only, not args.no_previews)


if __name__ == "__main__":
    sys.exit(main())
