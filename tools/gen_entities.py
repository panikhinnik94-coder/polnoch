#!/usr/bin/env python3
"""Generates the enemies' models, textures, animations and bodies (stage 8) and their previews.

    python tools/gen_entities.py            write the files into src/main/resources and the previews
    python tools/gen_entities.py --check    fail if a committed file differs from what the code makes (or a check fails)
    python tools/gen_entities.py --preview-only

What it writes (assets/polnoch/):

    geo/<model>.geo.json                 every model, Bedrock geometry 1.12.0 — Blockbench opens it ("Bedrock Model")
    animations/<set>.animation.json      the animations of a body, Bedrock animations 1.8.0 (Blockbench imports them)
    animations/player.animation.json     the player's poses in an enemy's hands (BodyAnimations)
    textures/entity/<model>.png          the texture of a model; <model>_glow.png — what glows (eyes, lamps), drawn at full
                                         brightness over the model, seen in the dark
    bodies/<body>.json                   which model, animations and textures an entity type of the game wears (per look)
    sounds.json                          the sound events the animations play (each points at a sound of the game)

The designs are tools/entity_art.py, the animations tools/entity_anims.py, the building blocks tools/entitylib.py; the
art guide they follow is docs/ART.md. Previews (build/previews/entities_*.png): every model from four sides, in the dark
and through night vision, its sheet, the key poses of its animations, and the holds through the held player's eyes —
CI prints them into the log.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, str(Path(__file__).resolve().parent))
import entity_anims as anims  # noqa: E402
import entity_art as art  # noqa: E402
import entitylib as lib  # noqa: E402
from polnoch_tools import ASSETS, BUILD, annotate  # noqa: E402

# The bodies of the game (entity types polnoch:<body>): the model and the animation set of each; the orderly has a model
# for every zone's look. Shadow radius in blocks. A body seen only through night vision is drawn for nobody else.
BODIES = {
    "orderly": {"model": "orderly", "animations": "orderly", "shadow": 0.45,
                "looks": {"rust": "orderly_rust", "silence": "orderly_silence", "depth": "orderly_depth", "pines": "orderly_pines"}},
    "shelest": {"model": "shelest", "animations": "shelest", "shadow": 0.45},
    "brute": {"model": "brute", "animations": "brute", "shadow": 0.75},
    "listener": {"model": "listener", "animations": "listener", "shadow": 0.4},
    "crawler": {"model": "crawler", "animations": "crawler", "shadow": 0.6},
    "whisperer": {"model": "whisperer", "animations": "whisperer", "shadow": 0.35, "night_vision_only": True},
    "stoker": {"model": "stoker", "animations": "stoker", "shadow": 0.8},
    "librarian": {"model": "librarian", "animations": "librarian", "shadow": 0.4},
    "machinist": {"model": "machinist", "animations": "machinist", "shadow": 0.45},
    "huntsman": {"model": "huntsman", "animations": "huntsman", "shadow": 0.45},
    "hound": {"model": "hound", "animations": "hound", "shadow": 0.45},
}

# Animations every body must have: the game asks for them by these names (EnemyAnimator); the rest fall back.
REQUIRED = ("idle", "walk", "run", "attack", "grab", "scream", "stun")


def models() -> dict[str, lib.Model]:
    return {name: build() for name, build in art.MODELS.items()}


def animation_sets(built: dict[str, lib.Model]) -> dict[str, list[lib.Animation]]:
    sets = {}
    for body in BODIES.values():
        sets[body["animations"]] = anims.animations_of(body["animations"], built[body["model"]])
    return sets


def texture_id(model: str, glow: bool = False) -> str:
    return f"polnoch:textures/entity/{model}{'_glow' if glow else ''}.png"


def body_json(name: str, body: dict, glows: dict[str, bool]) -> dict:
    out = {"model": f"polnoch:{body['model']}", "animations": f"polnoch:{body['animations']}", "texture": texture_id(body["model"])}
    if glows[body["model"]]:
        out["glow"] = texture_id(body["model"], True)
    if body.get("looks"):
        looks = {}
        for look, model in body["looks"].items():
            entry = {"model": f"polnoch:{model}", "texture": texture_id(model)}
            if glows[model]:
                entry["glow"] = texture_id(model, True)
            looks[look] = entry
        out["looks"] = looks
    out["shadow"] = body["shadow"]
    if body.get("night_vision_only"):
        out["night_vision_only"] = True
    return out


def sounds_json() -> dict:
    out = {}
    for name, (event, volume, pitch) in sorted(anims.SOUNDS.items()):
        out[name] = {
            "sounds": [{"name": event, "type": "event", "volume": volume, "pitch": pitch}],
            "subtitle": f"subtitles.polnoch.{name}",
        }
    return out


def files() -> tuple[dict[Path, str], dict[Path, np.ndarray], list[str], dict, dict]:
    """Everything the generator writes: text files, images, and the problems the checks found."""
    built = models()
    sets = animation_sets(built)
    texts: dict[Path, str] = {}
    images: dict[Path, np.ndarray] = {}
    problems: list[str] = []
    glows: dict[str, bool] = {}
    sheets = {}
    for name, model in built.items():
        texture, glow = lib.paint(model)
        sheets[name] = (texture, glow)
        glows[name] = bool(glow[:, :, 3].any())
        texts[ASSETS / "geo" / f"{name}.geo.json"] = lib.dumps(lib.geometry_json(model, f"geometry.polnoch.{name}"))
        images[ASSETS / "textures" / "entity" / f"{name}.png"] = texture
        if glows[name]:
            images[ASSETS / "textures" / "entity" / f"{name}_glow.png"] = glow
    for set_name, animations in sets.items():
        texts[ASSETS / "animations" / f"{set_name}.animation.json"] = lib.dumps(lib.animations_json(f"polnoch.{set_name}", animations))
        names = {a.name for a in animations}
        for required in REQUIRED:
            if required not in names:
                problems.append(f"animations {set_name}: no «{required}»")
    texts[ASSETS / "animations" / "player.animation.json"] = lib.dumps(lib.animations_json("polnoch.player", anims.player_set()))
    for body_name, body in BODIES.items():
        texts[ASSETS / "bodies" / f"{body_name}.json"] = lib.dumps(body_json(body_name, body, glows))
        for model_name in [body["model"], *body.get("looks", {}).values()]:
            problems += lib.check(built[model_name], sets[body["animations"]], anims.sound_ids())
    texts[ASSETS / "sounds.json"] = lib.dumps(sounds_json())
    return texts, images, problems, built, sheets


def write(texts: dict[Path, str], images: dict[Path, np.ndarray]) -> None:
    for path, text in texts.items():
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")
    for path, image in images.items():
        path.parent.mkdir(parents=True, exist_ok=True)
        Image.fromarray(image, "RGBA").save(path)
    print(f"wrote {len(texts)} files and {len(images)} textures")


def compare(texts: dict[Path, str], images: dict[Path, np.ndarray]) -> int:
    failures = 0
    for path, text in texts.items():
        if not path.exists() or path.read_text(encoding="utf-8") != text:
            annotate("error", "differs from tools/gen_entities.py (run it and commit the result)", str(path.relative_to(ASSETS.parents[3])))
            failures += 1
    for path, image in images.items():
        if not path.exists():
            annotate("error", "missing (run tools/gen_entities.py)", str(path.relative_to(ASSETS.parents[3])))
            failures += 1
            continue
        committed = np.asarray(Image.open(path).convert("RGBA"))
        if committed.shape != image.shape or not np.array_equal(committed, image):
            annotate("error", "pixels differ from tools/gen_entities.py", str(path.relative_to(ASSETS.parents[3])))
            failures += 1
    return failures


# --- Previews ----------------------------------------------------------------------------------------------------------

def night_vision(frame: np.ndarray) -> np.ndarray:
    """Roughly what the night vision device makes of a dark frame: brightened, green, grainy at the edges (GearHud)."""
    gray = frame.astype(np.float64).mean(axis=2)
    lifted = np.clip(gray * 3.2 + 28, 0, 255)
    out = np.zeros_like(frame, dtype=np.float64)
    out[..., 0] = lifted * 0.35
    out[..., 1] = lifted * 0.95
    out[..., 2] = lifted * 0.4
    for y in range(0, out.shape[0], 3):
        out[y] *= 0.9
    return np.clip(out, 0, 255).astype(np.uint8)


def label(image: np.ndarray, text: str) -> np.ndarray:
    picture = Image.fromarray(image)
    ImageDraw.Draw(picture).text((4, 2), text, fill=(235, 220, 120))
    return np.asarray(picture)


def preview_model(name: str, model: lib.Model, texture: np.ndarray, glow: np.ndarray, size: int = 176) -> np.ndarray:
    """One row: the model from the front, its right side, the back, its left side and three-quarters (lit), in the dark,
    through night vision, and its texture sheet."""
    low, high = lib.bounds(model)
    extent = max(high[1] - low[1], (high[0] - low[0]) * 1.1, (high[2] - low[2]) * 1.1)
    scale = (size - 24) / max(extent, 8.0)
    views = [lib.render(model, texture, glow, None, yaw=yaw, size=size, scale=scale, pitch=8) for yaw in (0, 90, 180, 270, 35)]
    dark = lib.render(model, texture, glow, None, yaw=25, size=size, scale=scale, pitch=8, light=0.06, background=(5, 5, 7))
    nv = night_vision(lib.render(model, texture, glow, None, yaw=25, size=size, scale=scale, pitch=8, light=0.18, background=(10, 11, 12)))
    sheet = Image.fromarray(texture, "RGBA")
    zoom = max(1, (size - 16) // max(texture.shape[0], texture.shape[1]))
    sheet = sheet.resize((texture.shape[1] * zoom, texture.shape[0] * zoom), Image.NEAREST)
    board = Image.new("RGBA", (size, size), (30, 30, 34, 255))
    board.alpha_composite(sheet, ((size - sheet.width) // 2, (size - sheet.height) // 2))
    row = [label(views[0], name), *views[1:], label(dark, "dark"), label(nv, "night vision"), np.asarray(board.convert("RGB"))]
    return np.hstack(row)


def preview_animations(name: str, model: lib.Model, texture: np.ndarray, glow: np.ndarray, animations: list[lib.Animation],
                       size: int = 128) -> np.ndarray:
    """Key poses: six moments of every animation, from three-quarters."""
    low, high = lib.bounds(model)
    extent = max(high[1] - low[1], (high[0] - low[0]) * 1.1, (high[2] - low[2]) * 1.1)
    scale = (size - 20) / max(extent, 8.0)
    rows = []
    for animation in animations:
        frames = []
        for i in range(6):
            t = animation.length * i / (6 if animation.loop is True else 5)
            frame = lib.render(model, texture, glow, lib.pose_at(animation, t), yaw=40, size=size, scale=scale, pitch=10)
            frames.append(label(frame, f"{animation.name} {t:.2f}") if i == 0 else frame)
        rows.append(np.hstack(frames))
    return np.vstack(rows)


# What a held player sees (Enemies.HOLD_DISTANCE 0.8 blocks in front of the holder, eyes 1.62 blocks up), in pixels.
HELD_DISTANCE = 12.8
HELD_EYE = 25.92


def preview_held(sets: dict[str, list[lib.Animation]], built: dict[str, lib.Model], sheets: dict) -> np.ndarray:
    """The holds through the held player's eyes: every body that grabs standing up (not the low ones: the crawler drags
    its player along the floor, the hound bites), at the start of its «grab» and at a jerk. The whole face should be in
    view, a step away — not a wall of texture, not the inside of a head (docs/ART.md)."""
    rows = []
    for body_name, body in BODIES.items():
        animations = {a.name: a for a in sets[body["animations"]]}
        model = built[body["model"]]
        if "grab" not in animations or lib.bounds(model)[1][1] < 24:
            continue
        frames = []
        for t in (0.0, animations["grab"].length * 0.6):
            frame = lib.render_eyes(model, *sheets[body["model"]], lib.pose_at(animations["grab"], t), distance=HELD_DISTANCE, eye=HELD_EYE)
            frames.append(label(frame, f"{body_name} held {t:.2f}") if t == 0.0 else frame)
        rows.append(np.hstack(frames))
    return np.vstack(rows)


def write_previews(built: dict[str, lib.Model], sheets: dict, out: Path) -> None:
    out.mkdir(parents=True, exist_ok=True)
    sets = animation_sets(built)
    names = list(built)
    for start in range(0, len(names), 5):
        group = names[start:start + 5]
        rows = [preview_model(name, built[name], *sheets[name]) for name in group]
        Image.fromarray(np.vstack(rows)).save(out / f"entities_{start // 5 + 1}.png")
    for body_name, body in BODIES.items():
        model = built[body["model"]]
        Image.fromarray(preview_animations(body_name, model, *sheets[body["model"]], sets[body["animations"]])).save(
            out / f"entities_animations_{body_name}.png")
    Image.fromarray(preview_held(sets, built, sheets)).save(out / "entities_held.png")
    print(f"previews in {out}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--check", action="store_true", help="only compare the committed files with the generator")
    mode.add_argument("--preview-only", action="store_true", help="only write the previews")
    parser.add_argument("--previews", type=Path, default=BUILD / "previews", help="where the previews go")
    parser.add_argument("--no-previews", action="store_true", help="skip the previews (they take a while)")
    args = parser.parse_args()

    texts, images, problems, built, sheets = files()
    for problem in problems:
        annotate("error", problem)
    if args.check:
        failures = compare(texts, images) + len(problems)
        if not args.no_previews:
            write_previews(built, sheets, args.previews)
        print(f"{len(texts)} files, {len(images)} textures checked: {failures} problem(s)")
        return 1 if failures else 0
    if problems:
        return 1
    if not args.preview_only:
        write(texts, images)
    if not args.no_previews:
        write_previews(built, sheets, args.previews)
    return 0


if __name__ == "__main__":
    sys.exit(main())
