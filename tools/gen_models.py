#!/usr/bin/env python3
"""Generates the mod's block states and models.

    python tools/gen_models.py            write the JSON files into src/main/resources
    python tools/gen_models.py --check    fail if a committed file differs from what this script makes

Rules (docs/CONVENTIONS.md): like textures, models are made here and committed together with this script;
editing the JSON by hand without changing the generator is not allowed. --check compares parsed JSON, not bytes.

The Institute door (polnoch:door) is a vanilla-like door with two extra properties: ajar (standing about 45 degrees
open) and lock (none, keycard, boarded, sealed). Every door model is one panel 3 pixels thick on the west edge of the
block (x 0..3), turned into place by the block state, as vanilla does it:

* closed: facing east y0, south y90, west y180, north y270 (both hinges);
* open: the panel of the other hinge, turned a quarter more (left: east y90, north y0, south y180, west y270;
  right: east y270, north y180, south y0, west y90);
* ajar: the closed panel turned 45 degrees about its hinge towards the open side (the hinge of a left door is at
  z=0, of a right door at z=16), with the closed turn of the block state;
* locks draw over a closed door: boards nailed across, a card reader at the handle height, a steel seal.

Stage 3 adds the hiding spots and loud floors. Their models are drawn with the front facing north and turned by the
block state (north y0, east y90, south y180, west y270):

* locker (polnoch:locker, two halves): a hollow steel box, walls one pixel thick, dark inside; the closed door is the
  front wall, the open door stands out to the front from the west edge;
* crate (polnoch:crate): a wooden crate; open, its lid leans up against the back;
* cot (polnoch:cot): a mattress on an iron frame 10 pixels up, four legs;
* broken glass and puddle: a layer one pixel thick; floor grate: a full block.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from polnoch_tools import ASSETS, ROOT, annotate  # noqa: E402

Json = dict

FACINGS = ["east", "south", "west", "north"]
CLOSED_Y = {"east": 0, "south": 90, "west": 180, "north": 270}
OPEN_Y = {
    "left": {"east": 90, "north": 0, "south": 180, "west": 270},
    "right": {"east": 270, "north": 180, "south": 0, "west": 90},
}
HALVES = {"lower": "bottom", "upper": "top"}
HINGES = ["left", "right"]
AJAR_ANGLE = {"left": 45, "right": -45}
AJAR_ORIGIN_Z = {"left": 0, "right": 16}
BOARDS = "minecraft:block/spruce_planks"


# --- Door panels ----------------------------------------------------------------------------------

def panel(half: str, hinge: str, ajar: bool) -> Json:
    """One door panel: x 0..3 across the whole block. A left door has its handle at z=16, a right door at z=0."""
    texture = f"polnoch:block/door_{half}"
    front = [0, 0, 16, 16]
    mirrored = [16, 0, 0, 16]
    west, east = (front, mirrored) if hinge == "left" else (mirrored, front)
    cull = not ajar

    def face(uv: list[float], cullface: str | None) -> Json:
        result: Json = {"uv": uv, "texture": "#door"}
        if cull and cullface:
            result["cullface"] = cullface
        return result

    faces: Json = {
        "north": face([3, 0, 0, 16], "north"),
        "south": face([0, 0, 3, 16], "south"),
        "west": face(west, "west"),
        "east": face(east, None),
    }
    if half == "bottom":
        faces = {"down": face([13, 0, 16, 16], "down"), **faces}
    else:
        faces = {"up": face([13, 0, 16, 16], "up"), **faces}

    element: Json = {"from": [0, 0, 0], "to": [3, 16, 16]}
    if ajar:
        element["rotation"] = {"origin": [1.5, 8, AJAR_ORIGIN_Z[hinge]], "axis": "y", "angle": AJAR_ANGLE[hinge]}
    element["faces"] = faces
    return {
        "ambientocclusion": False,
        "textures": {"particle": texture, "door": texture},
        "elements": [element],
    }


def parent(model: str) -> Json:
    return {"parent": model}


# --- Lock overlays ----------------------------------------------------------------------------------

def board(y: float, angle: float, x0: float, x1: float, face: str) -> Json:
    """A plank nailed across the door, tilted in the plane of the door."""
    return {
        "from": [x0, y, -2],
        "to": [x1, y + 3, 18],
        "rotation": {"origin": [(x0 + x1) / 2, y + 1.5, 8], "axis": "x", "angle": angle},
        "faces": {
            face: {"uv": [0, 4, 16, 7], "texture": "#boards"},
            "up": {"uv": [0, 4, 16, 5], "texture": "#boards"},
            "down": {"uv": [0, 6, 16, 7], "texture": "#boards"},
            "north": {"uv": [0, 4, 1, 7], "texture": "#boards"},
            "south": {"uv": [15, 4, 16, 7], "texture": "#boards"},
        },
    }


def boards(half: str) -> Json:
    y, angle = (5, -22.5) if half == "bottom" else (6, 22.5)
    return {
        "ambientocclusion": False,
        "textures": {"particle": BOARDS, "boards": BOARDS},
        "elements": [board(y, angle, -1, 0, "west"), board(y, angle, 3, 4, "east")],
    }


def plate(texture_key: str, x0: float, x1: float, y0: float, y1: float, z0: float, z1: float, face: str) -> Json:
    """A thin box on one side of the door; its outer face shows the whole texture, its edges a strip of it."""
    return {
        "from": [x0, y0, z0],
        "to": [x1, y1, z1],
        "faces": {
            face: {"uv": [0, 0, 16, 16], "texture": texture_key},
            "up": {"uv": [0, 0, 16, 1], "texture": texture_key},
            "down": {"uv": [0, 15, 16, 16], "texture": texture_key},
            "north": {"uv": [0, 0, 1, 16], "texture": texture_key},
            "south": {"uv": [15, 0, 16, 16], "texture": texture_key},
        },
    }


def card_reader() -> Json:
    texture = "polnoch:block/card_reader"
    return {
        "ambientocclusion": False,
        "textures": {"particle": texture, "reader": texture},
        "elements": [
            plate("#reader", -1, 0, 10, 14, 6, 10, "west"),
            plate("#reader", 3, 4, 10, 14, 6, 10, "east"),
        ],
    }


def seal() -> Json:
    texture = "polnoch:block/door_seal"
    return {
        "ambientocclusion": False,
        "textures": {"particle": texture, "seal": texture},
        "elements": [
            plate("#seal", -0.5, 0, 1, 15, 1, 15, "west"),
            plate("#seal", 3, 3.5, 1, 15, 1, 15, "east"),
        ],
    }


# --- Block state ------------------------------------------------------------------------------------

def part(when: Json, model: str, y: int) -> Json:
    apply: Json = {"model": model}
    if y:
        apply["y"] = y
    return {"when": when, "apply": apply}


def blockstate() -> Json:
    parts: list[Json] = []
    for facing in FACINGS:
        for half, name in HALVES.items():
            for hinge in HINGES:
                base = {"facing": facing, "half": half, "hinge": hinge}
                parts.append(part({**base, "open": "false", "ajar": "false"}, f"polnoch:block/door_{name}_{hinge}", CLOSED_Y[facing]))
                parts.append(part({**base, "open": "false", "ajar": "true"}, f"polnoch:block/door_{name}_{hinge}_ajar", CLOSED_Y[facing]))
                parts.append(part({**base, "open": "true"}, f"polnoch:block/door_{name}_{hinge}_open", OPEN_Y[hinge][facing]))

    for facing in FACINGS:
        for half, name in HALVES.items():
            closed = {"facing": facing, "half": half, "open": "false", "ajar": "false"}
            parts.append(part({**closed, "lock": "boarded"}, f"polnoch:block/door_boards_{name}", CLOSED_Y[facing]))
            parts.append(part({**closed, "lock": "sealed"}, "polnoch:block/door_seal", CLOSED_Y[facing]))
        parts.append(part({"facing": facing, "half": "lower", "open": "false", "ajar": "false", "lock": "keycard"},
                          "polnoch:block/door_card_reader", CLOSED_Y[facing]))
    return {"multipart": parts}


# --- Stage 3: hiding spots and loud floors -------------------------------------------------------------

FACING_Y = {"north": 0, "east": 90, "south": 180, "west": 270}


def faces(spec: dict[str, tuple[str, list[float]]]) -> Json:
    return {side: {"uv": uv, "texture": texture} for side, (texture, uv) in spec.items()}


FULL = [0, 0, 16, 16]


def locker(half: str, open_: bool) -> Json:
    """One half of the locker; the front faces north."""
    side, inside = "#side", "#inside"
    door = "#door"
    elements: list[Json] = [
        {"from": [0, 0, 15], "to": [16, 16, 16], "faces": faces({
            "south": (side, FULL), "north": (inside, FULL), "east": (side, [0, 0, 1, 16]), "west": (side, [15, 0, 16, 16]),
            "up": (side, [0, 15, 16, 16]), "down": (side, [0, 15, 16, 16])})},
        {"from": [0, 0, 0], "to": [1, 16, 15], "faces": faces({
            "west": (side, [1, 0, 16, 16]), "east": (inside, [0, 0, 15, 16]), "north": (side, [0, 0, 1, 16]),
            "up": (side, [0, 0, 1, 15]), "down": (side, [0, 0, 1, 15])})},
        {"from": [15, 0, 0], "to": [16, 16, 15], "faces": faces({
            "east": (side, [0, 0, 15, 16]), "west": (inside, [1, 0, 16, 16]), "north": (side, [15, 0, 16, 16]),
            "up": (side, [15, 0, 16, 15]), "down": (side, [15, 0, 16, 15])})},
    ]
    if half == "bottom":
        elements.append({"from": [1, 0, 0], "to": [15, 1, 15], "faces": faces({
            "up": (inside, [1, 0, 15, 15]), "down": (side, [1, 0, 15, 15]), "north": (side, [1, 15, 15, 16])})})
    else:
        elements.append({"from": [1, 15, 0], "to": [15, 16, 15], "faces": faces({
            "down": (inside, [1, 0, 15, 15]), "up": (side, [1, 0, 15, 15]), "north": (side, [1, 0, 15, 1])})})
    if open_:
        elements.append({"from": [0, 0, -15], "to": [1, 16, 0], "faces": faces({
            "west": (door, FULL), "east": (inside, FULL), "north": (side, [0, 0, 1, 16]),
            "up": (side, [0, 0, 1, 15]), "down": (side, [0, 0, 1, 15])})})
    else:
        # Only the outer side: from inside, a player looks out through the door (the view through its louvres is drawn
        # over the screen, see StealthHud).
        elements.append({"from": [1, 0, 0], "to": [15, 16, 1], "faces": faces({
            "north": (door, [1, 0, 15, 16])})})
    texture_half = "bottom" if half == "bottom" else "top"
    return {
        "ambientocclusion": False,
        "textures": {
            "particle": "polnoch:block/locker_side",
            "side": "polnoch:block/locker_side",
            "inside": "polnoch:block/locker_inside",
            "door": f"polnoch:block/locker_door_{texture_half}",
        },
        "elements": elements,
    }


def locker_blockstate() -> Json:
    variants: Json = {}
    for facing, y in FACING_Y.items():
        for half, name in HALVES.items():
            for open_ in ("false", "true"):
                model = f"polnoch:block/locker_{name}" + ("_open" if open_ == "true" else "")
                entry: Json = {"model": model}
                if y:
                    entry["y"] = y
                variants[f"facing={facing},half={half},open={open_}"] = entry
    return {"variants": variants}


def crate(open_: bool) -> Json:
    side, top, inside = "#side", "#top", "#inside"
    if not open_:
        return {
            "textures": {"particle": "polnoch:block/crate_side", "side": "polnoch:block/crate_side", "top": "polnoch:block/crate_top"},
            "elements": [{"from": [0, 0, 0], "to": [16, 16, 16], "faces": {
                **{f: {"uv": FULL, "texture": side, "cullface": f} for f in ("north", "south", "east", "west")},
                "up": {"uv": FULL, "texture": top, "cullface": "up"},
                "down": {"uv": FULL, "texture": top, "cullface": "down"}}}],
        }
    return {
        "ambientocclusion": False,
        "textures": {"particle": "polnoch:block/crate_side", "side": "polnoch:block/crate_side", "top": "polnoch:block/crate_top",
                     "inside": "polnoch:block/locker_inside"},
        "elements": [
            {"from": [0, 0, 0], "to": [16, 15, 16], "faces": {
                **{f: {"uv": [0, 1, 16, 16], "texture": side, "cullface": f} for f in ("north", "south", "east", "west")},
                "up": {"uv": FULL, "texture": inside},
                "down": {"uv": FULL, "texture": top, "cullface": "down"}}},
            {"from": [0, 15, 15], "to": [16, 31, 16], "faces": faces({
                "north": (top, FULL), "south": (top, FULL), "east": (side, [0, 0, 1, 16]), "west": (side, [15, 0, 16, 16]),
                "up": (side, [0, 0, 16, 1])})},
        ],
    }


def cot() -> Json:
    legs = []
    for x, z in ((1, 1), (13, 1), (1, 13), (13, 13)):
        legs.append({"from": [x, 0, z], "to": [x + 2, 10, z + 2], "faces": faces({
            "north": ("#frame", [0, 6, 2, 16]), "south": ("#frame", [0, 6, 2, 16]),
            "east": ("#frame", [0, 6, 2, 16]), "west": ("#frame", [0, 6, 2, 16]), "down": ("#frame", [0, 0, 2, 2])})})
    return {
        "textures": {"particle": "polnoch:block/cot_mattress", "frame": "polnoch:block/cot_frame", "mattress": "polnoch:block/cot_mattress"},
        "elements": [
            *legs,
            {"from": [0, 10, 0], "to": [16, 12, 16], "faces": faces({
                "north": ("#frame", [0, 0, 16, 2]), "south": ("#frame", [0, 0, 16, 2]), "east": ("#frame", [0, 0, 16, 2]),
                "west": ("#frame", [0, 0, 16, 2]), "down": ("#frame", FULL)})},
            {"from": [1, 12, 1], "to": [15, 14, 15], "faces": faces({
                "up": ("#mattress", [1, 1, 15, 15]), "north": ("#mattress", [1, 14, 15, 16]), "south": ("#mattress", [1, 14, 15, 16]),
                "east": ("#mattress", [1, 14, 15, 16]), "west": ("#mattress", [1, 14, 15, 16])})},
        ],
    }


def facing_blockstate(model: str) -> Json:
    variants: Json = {}
    for facing, y in FACING_Y.items():
        entry: Json = {"model": model}
        if y:
            entry["y"] = y
        variants[f"facing={facing}"] = entry
    return {"variants": variants}


def crate_blockstate() -> Json:
    variants: Json = {}
    for facing, y in FACING_Y.items():
        for open_ in ("false", "true"):
            entry: Json = {"model": "polnoch:block/crate" + ("_open" if open_ == "true" else "")}
            if y:
                entry["y"] = y
            variants[f"facing={facing},open={open_}"] = entry
    return {"variants": variants}


def layer(texture: str) -> Json:
    return {
        "ambientocclusion": False,
        "textures": {"particle": texture, "layer": texture},
        "elements": [{"from": [0, 0, 0], "to": [16, 1, 16], "faces": {
            "up": {"uv": FULL, "texture": "#layer"},
            "down": {"uv": FULL, "texture": "#layer", "cullface": "down"}}}],
    }


def single(model: str) -> Json:
    return {"variants": {"": {"model": model}}}


# --- Items ------------------------------------------------------------------------------------------

def item_definition(model: str) -> Json:
    return {"model": {"type": "minecraft:model", "model": model}}


def generated_item(texture: str) -> Json:
    return {"parent": "minecraft:item/generated", "textures": {"layer0": texture}}


# --- All files --------------------------------------------------------------------------------------

def files() -> dict[str, Json]:
    result: dict[str, Json] = {"blockstates/door.json": blockstate()}
    for name in HALVES.values():
        for hinge in HINGES:
            other = "right" if hinge == "left" else "left"
            result[f"models/block/door_{name}_{hinge}.json"] = panel(name, hinge, ajar=False)
            result[f"models/block/door_{name}_{hinge}_ajar.json"] = panel(name, hinge, ajar=True)
            # An open door shows the panel of the other hinge (the handle stays at the free end).
            result[f"models/block/door_{name}_{hinge}_open.json"] = parent(f"polnoch:block/door_{name}_{other}")
        result[f"models/block/door_boards_{name}.json"] = boards(name)
    result["models/block/door_card_reader.json"] = card_reader()
    result["models/block/door_seal.json"] = seal()
    result["items/door.json"] = item_definition("polnoch:item/door")
    result["models/item/door.json"] = generated_item("polnoch:item/door")
    result["items/keycard.json"] = item_definition("polnoch:item/keycard")
    result["models/item/keycard.json"] = generated_item("polnoch:item/keycard")

    # Stage 3.
    result["blockstates/locker.json"] = locker_blockstate()
    for half in ("bottom", "top"):
        result[f"models/block/locker_{half}.json"] = locker(half, open_=False)
        result[f"models/block/locker_{half}_open.json"] = locker(half, open_=True)
    result["blockstates/crate.json"] = crate_blockstate()
    result["models/block/crate.json"] = crate(open_=False)
    result["models/block/crate_open.json"] = crate(open_=True)
    result["blockstates/cot.json"] = facing_blockstate("polnoch:block/cot")
    result["models/block/cot.json"] = cot()
    for name in ("broken_glass", "puddle"):
        result[f"blockstates/{name}.json"] = single(f"polnoch:block/{name}")
        result[f"models/block/{name}.json"] = layer(f"polnoch:block/{name}")
        result[f"items/{name}.json"] = item_definition(f"polnoch:item/{name}")
        result[f"models/item/{name}.json"] = generated_item(f"polnoch:block/{name}")
    result["blockstates/floor_grate.json"] = single("polnoch:block/floor_grate")
    result["models/block/floor_grate.json"] = {"parent": "minecraft:block/cube_all", "textures": {"all": "polnoch:block/floor_grate"}}
    for name in ("crate", "cot", "floor_grate"):
        result[f"items/{name}.json"] = item_definition(f"polnoch:block/{name}")
    for name in ("locker", "bottle", "brick"):
        result[f"items/{name}.json"] = item_definition(f"polnoch:item/{name}")
        result[f"models/item/{name}.json"] = generated_item(f"polnoch:item/{name}")
    return result


def dump(data: Json) -> str:
    return json.dumps(data, ensure_ascii=False, indent="\t") + "\n"


def write() -> None:
    for path, data in files().items():
        target = ASSETS / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(dump(data), encoding="utf-8")
        print(f"wrote {target.relative_to(ROOT)}")


def check() -> int:
    failures = 0
    for path, data in files().items():
        target = ASSETS / path
        relative = str(target.relative_to(ROOT))
        if not target.exists():
            annotate("error", "model file is missing; run python tools/gen_models.py", relative)
            failures += 1
            continue
        if json.loads(target.read_text(encoding="utf-8")) != json.loads(dump(data)):
            annotate("error", "model file differs from tools/gen_models.py output; run the generator and commit the result", relative)
            failures += 1
    if failures == 0:
        print(f"all {len(files())} model files match the generator")
    return failures


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--check", action="store_true", help="only compare committed files with the generator")
    args = parser.parse_args()
    if args.check:
        return 1 if check() else 0
    write()
    return 0


if __name__ == "__main__":
    sys.exit(main())
