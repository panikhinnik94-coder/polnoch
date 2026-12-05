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
