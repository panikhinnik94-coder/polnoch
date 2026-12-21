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

Stage 5 adds the gear: the items, the containers to search for loot and the snare of «Капкан», and a padlock over a
closed door (lock=locked). The containers are drawn facing north like the hiding spots and have a searched (open) look:

* supply box (polnoch:supply_box): a small box of planks; open, its lid stands up at the back;
* nightstand (polnoch:nightstand): a cabinet with a drawer; open, the drawer is pulled out;
* medicine cabinet (polnoch:medicine_cabinet): hangs on the wall behind it; open, the door stands to the side and the
  shelves show;
* snare (polnoch:snare): open steel jaws on the floor.

Stage 7 adds the traps of the Bible, the surveillance camera and its fuse panel, drawn facing north like the rest:
the bear trap (open and shut), the gas valve, the signal doll, the bell over a door (on the wall behind it), the
firecracker (along x, like the tripwire), the camera (lamp lit or dark) and the panel (with its fuse or without).

Stage 23 adds the Institute's own blocks — walls, floors, ceilings, lamps, details, marks, signs, posters and
furniture; their block states and models are made by tools/env_models.py and written here with the rest.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import env_models  # noqa: E402
import archive_art  # noqa: E402
import foundry_art  # noqa: E402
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


def padlock() -> Json:
    """Stage 5: a hasp with a padlock on both sides of a locked door (lock=locked)."""
    texture = "polnoch:block/door_lock"
    return {
        "ambientocclusion": False,
        "textures": {"particle": texture, "lock": texture},
        "elements": [
            plate("#lock", -1, 0, 6, 11, 6, 10, "west"),
            plate("#lock", 3, 4, 6, 11, 6, 10, "east"),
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


def door_stencil(kind: str) -> Json:
    """v0.5.1: paint over a door of the regime, at the height of the eyes on its upper half, on both sides of the leaf: a
    yellow band with a card (lock=keycard), a red cross (lock=sealed; over the seal)."""
    texture = f"polnoch:block/door_stencil_{kind}"
    out = 0.75 if kind == "sealed" else 0.25
    return {
        "ambientocclusion": False,
        "textures": {"particle": texture, "paint": texture},
        "elements": [
            {"from": [-out, 0, 0], "to": [-out, 16, 16], "faces": {"west": {"uv": [0, 0, 16, 16], "texture": "#paint"}}},
            {"from": [3 + out, 0, 0], "to": [3 + out, 16, 16], "faces": {"east": {"uv": [0, 0, 16, 16], "texture": "#paint"}}},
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
        # v0.5.1: the paint of a door of the regime on its upper half.
        for lock in ("keycard", "sealed"):
            parts.append(part({"facing": facing, "half": "upper", "open": "false", "ajar": "false", "lock": lock},
                              f"polnoch:block/door_stencil_{lock}", CLOSED_Y[facing]))
        parts.append(part({"facing": facing, "half": "lower", "open": "false", "ajar": "false", "lock": "keycard"},
                          "polnoch:block/door_card_reader", CLOSED_Y[facing]))
        parts.append(part({"facing": facing, "half": "lower", "open": "false", "ajar": "false", "lock": "locked"},
                          "polnoch:block/door_padlock", CLOSED_Y[facing]))
        parts.append(part({"facing": facing, "half": "lower", "open": "false", "ajar": "false", "lock": "bolted"},
                          "polnoch:block/door_bolt", CLOSED_Y[facing]))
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


# --- Stage 5: containers and the snare ------------------------------------------------------------------

def box(x0: float, y0: float, z0: float, x1: float, y1: float, z1: float, spec: dict[str, tuple[str, list[float]]]) -> Json:
    return {"from": [x0, y0, z0], "to": [x1, y1, z1], "faces": faces(spec)}


def supply_box(open_: bool) -> Json:
    side, top, inside = "#side", "#top", "#inside"
    textures = {"particle": "polnoch:block/supply_box_side", "side": "polnoch:block/supply_box_side", "top": "polnoch:block/supply_box_top",
                "inside": "polnoch:block/box_inside"}
    height = 8 if open_ else 9
    body = box(2, 0, 3, 14, height, 13, {
        "north": (side, [2, 16 - height, 14, 16]), "south": (side, [2, 16 - height, 14, 16]),
        "east": (side, [3, 16 - height, 13, 16]), "west": (side, [3, 16 - height, 13, 16]),
        "up": (inside if open_ else top, [2, 3, 14, 13]), "down": (top, [2, 3, 14, 13])})
    elements = [body]
    if open_:
        # The lid stands up against the back.
        elements.append(box(2, 8, 13, 14, 18, 14, {
            "north": (top, [2, 3, 14, 13]), "south": (top, [2, 3, 14, 13]), "east": (side, [0, 0, 1, 10]), "west": (side, [0, 0, 1, 10]),
            "up": (side, [2, 0, 14, 1])}))
    return {"ambientocclusion": False, "textures": textures, "elements": elements}


def strongbox(open_: bool, locked: bool = False) -> Json:
    """The first playtest of v0.1.0: the supply box in steel; locked, a padlock hangs on its front."""
    model = supply_box(open_)
    model["textures"] = {"particle": "polnoch:block/strongbox_side", "side": "polnoch:block/strongbox_side", "top": "polnoch:block/strongbox_top",
                         "inside": "polnoch:block/box_inside"}
    if locked:
        model["textures"]["lock"] = "polnoch:block/door_lock"
        model["elements"].append(box(6, 3, 2, 10, 8, 3, {
            "north": ("#lock", [0, 0, 16, 16]), "east": ("#lock", [15, 0, 16, 16]), "west": ("#lock", [0, 0, 1, 16]),
            "up": ("#lock", [0, 0, 16, 1]), "down": ("#lock", [0, 15, 16, 16])}))
    return model


def strongbox_blockstate() -> Json:
    variants: Json = {}
    for facing, y in FACING_Y.items():
        for open_ in ("false", "true"):
            for locked in ("false", "true"):
                name = "polnoch:block/strongbox" + ("_open" if open_ == "true" else "_locked" if locked == "true" else "")
                entry: Json = {"model": name}
                if y:
                    entry["y"] = y
                variants[f"facing={facing},locked={locked},open={open_}"] = entry
    return {"variants": variants}


def bolt() -> Json:
    """A lock on one side of a door (lock=bolted): the padlock of a locked door, on the side the door faces only."""
    texture = "polnoch:block/door_lock"
    return {
        "ambientocclusion": False,
        "textures": {"particle": texture, "lock": texture},
        "elements": [
            plate("#lock", 3, 4, 6, 11, 6, 10, "east"),
        ],
    }


def nightstand(open_: bool) -> Json:
    side, front, top, inside = "#side", "#front", "#top", "#inside"
    textures = {"particle": "polnoch:block/nightstand_side", "side": "polnoch:block/nightstand_side", "front": "polnoch:block/nightstand_front",
                "top": "polnoch:block/nightstand_top", "inside": "polnoch:block/box_inside"}
    elements = [box(1, 0, 2, 15, 14, 15, {
        "north": (front, [1, 2, 15, 16]), "south": (side, [1, 2, 15, 16]), "east": (side, [2, 2, 15, 16]), "west": (side, [1, 2, 14, 16]),
        "up": (top, [1, 2, 15, 15]), "down": (side, [1, 2, 15, 15])})]
    if open_:
        # The drawer pulled out to the front.
        elements.append(box(2, 9, -4, 14, 13, 2, {
            "north": (front, [2, 3, 14, 7]), "east": (side, [0, 3, 6, 7]), "west": (side, [0, 3, 6, 7]),
            "up": (inside, [2, 0, 14, 6]), "down": (side, [2, 0, 14, 6])}))
    return {"ambientocclusion": False, "textures": textures, "elements": elements}


def medicine_cabinet(open_: bool) -> Json:
    door, inside = "#door", "#inside"
    textures = {"particle": "polnoch:block/medicine_cabinet", "door": "polnoch:block/medicine_cabinet",
                "inside": "polnoch:block/medicine_cabinet_inside"}
    elements = [box(2, 3, 11, 14, 15, 16, {
        "north": (inside if open_ else door, [2, 2, 14, 14]), "south": (door, [0, 0, 1, 16]), "east": (door, [0, 0, 5, 1]),
        "west": (door, [0, 0, 5, 1]), "up": (door, [0, 0, 12, 1]), "down": (door, [0, 0, 12, 1])})]
    if open_:
        # The door swung open on its west hinge.
        elements.append(box(1, 3, -1, 2, 15, 11, {
            "west": (door, [2, 2, 14, 14]), "east": (door, [2, 2, 14, 14]), "north": (door, [0, 0, 1, 12]), "up": (door, [0, 0, 1, 12])}))
    return {"ambientocclusion": False, "textures": textures, "elements": elements}


def snare() -> Json:
    texture = "#snare"
    return {
        "ambientocclusion": False,
        "textures": {"particle": "polnoch:block/snare", "snare": "polnoch:block/snare"},
        "elements": [
            box(2, 0, 2, 14, 0.5, 14, {"up": (texture, [2, 2, 14, 14]), "down": (texture, [2, 2, 14, 14])}),
            box(2, 0, 3, 14, 2, 4, {"north": (texture, [2, 3, 14, 4]), "south": (texture, [2, 3, 14, 4]), "up": (texture, [2, 3, 14, 4])}),
            box(2, 0, 12, 14, 2, 13, {"north": (texture, [2, 12, 14, 13]), "south": (texture, [2, 12, 14, 13]), "up": (texture, [2, 12, 14, 13])}),
        ],
    }


def tripwire() -> Json:
    """The tripwire along x: a wire four pixels above the floor between two pegs, three bottles hanging on it."""
    texture = "#wire"
    wire = (texture, [0, 0, 16, 1])
    peg = (texture, [0, 13, 2, 16])
    elements: list[Json] = [
        box(0, 4, 7.5, 16, 4.5, 8.5, {"north": wire, "south": wire, "up": wire, "down": wire}),
        box(0, 0, 7, 1, 5, 9, {"north": peg, "south": peg, "east": peg, "west": peg, "up": peg}),
        box(15, 0, 7, 16, 5, 9, {"north": peg, "south": peg, "east": peg, "west": peg, "up": peg}),
    ]
    for x, u in ((3, 0), (7.5, 6), (11.5, 12)):
        glass = (texture, [u, 4, u + 2, 8])
        neck = (texture, [u, 4, u + 1, 5])
        elements.append(box(x, 0.5, 7, x + 2, 3.5, 9, {"north": glass, "south": glass, "east": glass, "west": glass, "up": glass, "down": glass}))
        elements.append(box(x + 0.5, 3.5, 7.5, x + 1.5, 4.5, 8.5, {"north": neck, "south": neck, "east": neck, "west": neck}))
    return {
        "ambientocclusion": False,
        "textures": {"particle": "polnoch:block/tripwire", "wire": "polnoch:block/tripwire"},
        "elements": elements,
    }


def axis_blockstate(model: str) -> Json:
    return {"variants": {"axis=x": {"model": model}, "axis=z": {"model": model, "y": 90}}}


def open_blockstate(model: str) -> Json:
    variants: Json = {}
    for facing, y in FACING_Y.items():
        for open_ in ("false", "true"):
            entry: Json = {"model": model + ("_open" if open_ == "true" else "")}
            if y:
                entry["y"] = y
            variants[f"facing={facing},open={open_}"] = entry
    return {"variants": variants}


# --- Stage 15: the hospital ----------------------------------------------------------------------

def gurney(tray: bool = False) -> Json:
    """A gurney on four wheels (the facing is its length): legs, a frame, the sheet, rails on the long sides, a push
    bar at the head end. v0.6.4: with `tray`, a tray of instruments on the edge of the sheet by the east rail."""
    wheels, legs = [], []
    for x, z in ((1, 1), (13, 1), (1, 13), (13, 13)):
        wheels.append({"from": [x, 0, z], "to": [x + 2, 2, z + 2], "faces": faces({
            side: ("#wheel", [0, 0, 2, 2]) for side in ("north", "south", "east", "west", "up", "down")})})
        legs.append({"from": [x + 0.5, 2, z + 0.5], "to": [x + 1.5, 10, z + 1.5], "faces": faces({
            side: ("#frame", [0, 6, 1, 14]) for side in ("north", "south", "east", "west")})})
    model: Json = {
        "textures": {"particle": "polnoch:block/gurney_sheet", "frame": "polnoch:block/cot_frame", "sheet": "polnoch:block/gurney_sheet",
                     "wheel": "minecraft:block/black_concrete"},
        "elements": [
            *wheels,
            *legs,
            {"from": [0, 10, 0], "to": [16, 11, 16], "faces": faces({
                "north": ("#frame", [0, 0, 16, 1]), "south": ("#frame", [0, 0, 16, 1]), "east": ("#frame", [0, 0, 16, 1]),
                "west": ("#frame", [0, 0, 16, 1]), "down": ("#frame", FULL)})},
            {"from": [1, 11, 0.5], "to": [15, 13, 15.5], "faces": faces({
                "up": ("#sheet", FULL), "north": ("#sheet", [1, 14, 15, 16]), "south": ("#sheet", [1, 14, 15, 16]),
                "east": ("#sheet", [0, 14, 15, 16]), "west": ("#sheet", [0, 14, 15, 16])})},
            {"from": [0, 11, 1], "to": [1, 14, 15], "faces": faces({
                side: ("#frame", [0, 0, 14 if side in ("east", "west", "up", "down") else 1, 3]) for side in ("north", "south", "east", "west", "up", "down")})},
            {"from": [15, 11, 1], "to": [16, 14, 15], "faces": faces({
                side: ("#frame", [0, 0, 14 if side in ("east", "west", "up", "down") else 1, 3]) for side in ("north", "south", "east", "west", "up", "down")})},
            {"from": [1, 13, 15], "to": [15, 15, 16], "faces": faces({
                side: ("#frame", [0, 0, 14 if side in ("north", "south", "up", "down") else 1, 2]) for side in ("north", "south", "east", "west", "up", "down")})},
        ],
    }
    if tray:
        rim = ("#tray", [0, 14, 16, 15])
        model["textures"]["tray"] = "polnoch:block/gurney_tray"
        model["elements"].append(box(9.5, 13, 1.5, 15, 14, 8, {"up": ("#tray", [0, 0, 16, 14]), "north": rim, "south": rim, "east": rim, "west": rim,
                                                               "down": ("#tray", [0, 15, 16, 16])}))
    return model


def gurney_blockstate() -> Json:
    """v0.6.4: the gurney by its facing, with or without its tray of instruments."""
    variants: Json = {}
    for facing, y in FACING_Y.items():
        for tray in ("false", "true"):
            entry: Json = {"model": "polnoch:block/gurney" + ("_tray" if tray == "true" else "")}
            if y:
                entry["y"] = y
            variants[f"facing={facing},tray={tray}"] = entry
    return {"variants": variants}


def iv_stand(fallen: bool) -> Json:
    """An IV stand: a chrome pole on a cross of feet, a bag of saline on its hook. Fallen: the pole lies along the floor
    the way it fell (its facing: north at y 0), a foot sticks up at its south end, the bag lies beside it."""
    pole = ("#sheet", [0, 0, 1, 16])
    base = ("#sheet", [2, 13, 14, 14])
    if not fallen:
        elements = [
            {"from": [7.5, 0, 2], "to": [8.5, 1, 14], "faces": faces({side: base for side in ("north", "south", "east", "west", "up", "down")})},
            {"from": [2, 0, 7.5], "to": [14, 1, 8.5], "faces": faces({side: base for side in ("north", "south", "east", "west", "up", "down")})},
            {"from": [7.5, 1, 7.5], "to": [8.5, 16, 8.5], "faces": faces({side: pole for side in ("north", "south", "east", "west", "up")})},
            {"from": [8.5, 15, 7.5], "to": [11, 16, 8.5], "faces": faces({side: ("#sheet", [12, 0, 15, 1]) for side in ("north", "south", "east", "west", "up", "down")})},
            {"from": [9, 9, 7.25], "to": [12, 15, 8.75], "faces": faces({
                "north": ("#sheet", [4, 0, 9, 8]), "south": ("#sheet", [4, 0, 9, 8]), "east": ("#sheet", [4, 0, 6, 8]),
                "west": ("#sheet", [4, 0, 6, 8]), "up": ("#sheet", [4, 0, 9, 1]), "down": ("#sheet", [4, 7, 9, 8])})},
            {"from": [10.25, 4, 7.75], "to": [10.75, 9, 8.25], "faces": faces({side: ("#sheet", [7, 8, 8, 12]) for side in ("north", "south", "east", "west")})},
        ]
    else:
        elements = [
            {"from": [2, 0, 14], "to": [14, 1, 15], "faces": faces({side: base for side in ("north", "south", "east", "west", "up", "down")})},
            {"from": [7.5, 0, 15], "to": [8.5, 7, 16], "faces": faces({side: base for side in ("north", "south", "east", "west", "up", "down")})},
            {"from": [7.5, 0, 0], "to": [8.5, 1, 14], "faces": faces({side: pole for side in ("north", "south", "east", "west", "up", "down")})},
            {"from": [9, 0, 2], "to": [13, 1.5, 7], "faces": faces({
                "up": ("#sheet", [4, 0, 9, 8]), "north": ("#sheet", [4, 6, 9, 8]), "south": ("#sheet", [4, 6, 9, 8]),
                "east": ("#sheet", [4, 6, 9, 8]), "west": ("#sheet", [4, 6, 9, 8])})},
        ]
    return {
        "ambientocclusion": False,
        "textures": {"particle": "polnoch:block/iv_stand", "sheet": "polnoch:block/iv_stand"},
        "elements": elements,
    }


def iv_stand_blockstate() -> Json:
    variants: Json = {}
    for facing, y in FACING_Y.items():
        for fallen in ("false", "true"):
            entry: Json = {"model": "polnoch:block/iv_stand" + ("_fallen" if fallen == "true" else "")}
            if y:
                entry["y"] = y
            variants[f"facing={facing},fallen={fallen}"] = entry
    return {"variants": variants}


# --- Items ------------------------------------------------------------------------------------------

# --- Stage 7: traps, the camera and its panel ----------------------------------------------------------

def bear_trap(open_: bool) -> Json:
    """«Капкан»: a steel plate with a pan in the middle; open, the toothed jaws lie flat to the north and south, shut
    they stand up and meet over the pan. A chain runs to the east."""
    t = "#trap"
    teeth = (t, [0, 0, 16, 2])
    plate = (t, [3, 3, 13, 13])
    side = (t, [0, 14, 16, 16])
    elements: list[Json] = [
        box(3, 0, 3, 13, 0.5, 13, {"up": plate, "down": plate, "north": side, "south": side, "east": side, "west": side}),
        box(6.5, 0.5, 6.5, 9.5, 1, 9.5, {"up": (t, [6, 6, 9, 9]), "north": side, "south": side, "east": side, "west": side}),
        box(13, 0, 7.5, 16, 0.5, 8.5, {"up": (t, [13, 12, 16, 13]), "north": (t, [13, 12, 16, 13]), "south": (t, [13, 12, 16, 13])}),
    ]
    if open_:
        for z in (1, 14):
            elements.append(box(1, 0, z, 15, 1.5, z + 1, {"north": teeth, "south": teeth, "up": (t, [1, 2, 15, 3]), "east": side, "west": side}))
    else:
        for z in (7, 8):
            elements.append(box(2, 0.5, z, 14, 5, z + 1, {"north": teeth, "south": teeth, "up": (t, [2, 2, 14, 3]), "east": side, "west": side}))
    return {"ambientocclusion": False, "textures": {"particle": "polnoch:block/bear_trap", "trap": "polnoch:block/bear_trap"}, "elements": elements}


# --- v0.5.1: the things the tasks want --------------------------------------------------------------------

# The picture each kind lies as: the key item's own, drawn again among the blocks (a block model may only use the sprites
# of the blocks atlas, gen_textures.py).
TASK_ITEMS = {
    "fuse": "polnoch:block/task_item_fuse",
    "keycard": "polnoch:block/task_item_keycard",
    "record": "polnoch:block/task_item_record",
    "samples": "polnoch:block/task_item_samples",
    "handwheel": "polnoch:block/task_item_handwheel",
    "cast_key": "polnoch:block/task_item_cast_key",
    "request_slip": "polnoch:block/task_item_request_slip",
    "case_file": "polnoch:block/task_item_case_file",
    "generic": "polnoch:block/supply_box_top",
}


def task_item(kind: str) -> Json:
    """«Вещь для задания»: the thing lying flat (the picture of the key item it gives), a frame of red stencil paint round
    it on whatever it lies on, and a paper tag on a string standing at its side."""
    item, mark, tag = "#item", "#mark", "#tag"
    edge = [0, 7, 16, 8]
    return {
        "ambientocclusion": False,
        "textures": {"particle": "polnoch:block/task_tag", "item": TASK_ITEMS[kind], "mark": "polnoch:block/task_mark",
                     "tag": "polnoch:block/task_tag"},
        "elements": [
            box(1, 0.05, 1, 15, 0.1, 15, {"up": (mark, [1, 1, 15, 15])}),
            box(3, 0.1, 3, 13, 0.85, 13, {"up": (item, [0, 0, 16, 16]), "north": (item, edge), "south": (item, edge), "east": (item, edge),
                                           "west": (item, edge)}),
            box(12.5, 0.1, 9.5, 12.5, 5.1, 14.5, {"east": (tag, [2, 0, 14, 15]), "west": (tag, [2, 0, 14, 15])}),
        ],
    }


def gas_valve() -> Json:
    """«Газ»: a pipe out of the floor with a gauge and a red valve wheel on top (the left half of the sheet is the pipe,
    the right half the wheel)."""
    t = "#valve"
    pipe = (t, [0, 0, 4, 16])
    return {
        "ambientocclusion": False,
        "textures": {"particle": "polnoch:block/gas_valve", "valve": "polnoch:block/gas_valve"},
        "elements": [
            box(6, 0, 6, 10, 6, 10, {"north": pipe, "south": pipe, "east": pipe, "west": pipe, "up": (t, [0, 0, 4, 4])}),
            box(5, 0, 5, 11, 1, 11, {"north": (t, [4, 15, 10, 16]), "south": (t, [4, 15, 10, 16]), "east": (t, [4, 15, 10, 16]),
                                     "west": (t, [4, 15, 10, 16]), "up": (t, [4, 10, 10, 16])}),
            box(4, 6, 4, 12, 7, 12, {"up": (t, [8, 0, 16, 8]), "down": (t, [8, 0, 16, 8]), "north": (t, [8, 8, 16, 9]),
                                     "south": (t, [8, 8, 16, 9]), "east": (t, [8, 8, 16, 9]), "west": (t, [8, 8, 16, 9])}),
            box(7.5, 7, 7.5, 8.5, 8, 8.5, {"up": (t, [11, 3, 12, 4]), "north": pipe, "south": pipe, "east": pipe, "west": pipe}),
            box(10, 3, 7, 11, 5, 9, {"east": (t, [4, 0, 6, 2]), "north": pipe, "south": pipe, "up": pipe}),
        ],
    }


def signal_doll() -> Json:
    """«Сигнальная кукла»: a rag doll sitting with its legs out to the front (north), arms down, a big head with button eyes."""
    t = "#doll"
    face = (t, [0, 0, 6, 5])
    hair = (t, [6, 0, 12, 5])
    dress = (t, [0, 5, 6, 11])
    limb = (t, [12, 0, 14, 6])
    sole = (t, [14, 0, 16, 2])
    return {
        "ambientocclusion": False,
        "textures": {"particle": "polnoch:block/signal_doll", "doll": "polnoch:block/signal_doll"},
        "elements": [
            box(5, 0, 6, 11, 6, 10, {"north": dress, "south": dress, "east": (t, [6, 5, 10, 11]), "west": (t, [6, 5, 10, 11]),
                                     "up": (t, [0, 11, 6, 15]), "down": (t, [0, 11, 6, 15])}),
            box(5, 6, 5.5, 11, 11, 10.5, {"north": face, "south": hair, "east": hair, "west": hair, "up": hair, "down": hair}),
            box(5.5, 0, 2, 7.5, 2, 6, {"north": sole, "east": limb, "west": limb, "up": limb, "down": limb}),
            box(8.5, 0, 2, 10.5, 2, 6, {"north": sole, "east": limb, "west": limb, "up": limb, "down": limb}),
            box(3.5, 1, 7, 5, 6, 9, {"north": limb, "south": limb, "east": limb, "west": limb, "down": sole, "up": sole}),
            box(11, 1, 7, 12.5, 6, 9, {"north": limb, "south": limb, "east": limb, "west": limb, "down": sole, "up": sole}),
        ],
    }


def door_bell() -> Json:
    """«Колокольчик»: an iron arm out of the wall (south) high over a door, a brass bell hanging from its end, a clapper."""
    t = "#bell"
    iron = (t, [0, 14, 16, 16])
    brass = (t, [0, 0, 8, 8])
    rim = (t, [8, 0, 16, 2])
    return {
        "ambientocclusion": False,
        "textures": {"particle": "polnoch:block/door_bell", "bell": "polnoch:block/door_bell"},
        "elements": [
            box(7, 12, 8, 9, 13, 16, {"north": iron, "east": iron, "west": iron, "up": iron, "down": iron}),
            box(6, 10, 15, 10, 14, 16, {"north": iron, "east": iron, "west": iron, "up": iron, "down": iron}),
            box(7.5, 11, 8.5, 8.5, 12, 9.5, {"north": iron, "south": iron, "east": iron, "west": iron}),
            box(6, 7, 7, 10, 11, 11, {"north": brass, "south": brass, "east": brass, "west": brass, "up": (t, [0, 8, 4, 12])}),
            box(5.5, 6, 6.5, 10.5, 7, 11.5, {"north": rim, "south": rim, "east": rim, "west": rim, "up": rim, "down": (t, [8, 2, 13, 7])}),
            box(7.5, 5, 8.5, 8.5, 6, 9.5, {"north": (t, [13, 8, 14, 9]), "south": (t, [13, 8, 14, 9]), "east": (t, [13, 8, 14, 9]),
                                          "west": (t, [13, 8, 14, 9]), "down": (t, [13, 8, 14, 9])}),
        ],
    }


# --- v0.6.4 (stage 24): the hospital's own traps -------------------------------------------------------------

def door_spring() -> Json:
    """«Дверь на пружине»: a steel coil spring along the wall over a door (the wall to the south), on two iron brackets,
    its hook going down to the top of the door."""
    t = "#spring"
    coil = (t, [0, 0, 16, 4])
    iron = (t, [0, 4, 4, 8])
    hook = (t, [0, 8, 1, 12])
    return {
        "ambientocclusion": False,
        "textures": {"particle": "polnoch:block/door_spring", "spring": "polnoch:block/door_spring"},
        "elements": [
            box(1.5, 3, 12, 3, 7, 16, {"north": iron, "east": iron, "west": iron, "up": iron, "down": iron}),
            box(13, 3, 12, 14.5, 7, 16, {"north": iron, "east": iron, "west": iron, "up": iron, "down": iron}),
            box(3, 4, 12.5, 13, 6, 14.5, {"north": coil, "south": coil, "up": coil, "down": coil, "east": (t, [0, 0, 2, 2]), "west": (t, [0, 0, 2, 2])}),
            box(2.5, 0, 13, 3.5, 4, 14, {"north": hook, "south": hook, "east": hook, "west": hook, "down": hook}),
        ],
    }


def motion_sensor(lit: bool) -> Json:
    """«Датчик движения»: a plastic box with a ribbed lens high on the wall (the wall to the south), a short arm and a caged
    lamp under it; lit — the bulb burns and the sensor's little lamp is red."""
    t = "#sensor"
    plastic = (t, [0, 0, 8, 8])
    lens = (t, [8, 0, 16, 6])
    cage = (t, [0, 8, 16, 9])
    bulb = (t, [8, 9, 14, 15]) if lit else (t, [0, 9, 6, 15])
    led = (t, [15, 11, 16, 12]) if lit else (t, [15, 9, 16, 10])
    return {
        "ambientocclusion": False,
        "textures": {"particle": "polnoch:block/motion_sensor", "sensor": "polnoch:block/motion_sensor"},
        "elements": [
            box(5, 9, 12, 11, 14, 16, {"north": plastic, "east": plastic, "west": plastic, "up": plastic, "down": plastic}),
            box(6, 10, 11, 10, 13, 12, {"north": lens, "east": lens, "west": lens, "up": lens, "down": lens}),
            box(10.5, 13, 11.5, 11, 13.5, 12, {"north": led, "east": led, "west": led, "up": led, "down": led}),
            box(7.5, 5, 13, 8.5, 9, 14, {"north": cage, "south": cage, "east": cage, "west": cage}),
            box(6, 2, 11, 10, 5, 15, {"north": bulb, "south": bulb, "east": bulb, "west": bulb, "down": bulb, "up": cage}),
        ],
    }


def wall_phone(receiver: str) -> Json:
    """«Телефон на посту»: a black bakelite wall telephone with a white dial (the wall to the south), the receiver across
    its top on the steel hook; `receiver` is "hung", "ringing" (it jumps on the hook) or "off" (it hangs by its cord)."""
    t = "#phone"
    body = (t, [0, 0, 8, 8])
    dial = (t, [8, 0, 16, 8])
    hand = (t, [0, 8, 16, 11])
    cord = (t, [0, 12, 16, 14])
    hook = (t, [0, 14, 16, 16])
    elements = [
        box(5, 2, 13, 11, 11, 16, {"north": body, "east": body, "west": body, "up": body, "down": body}),
        box(6, 4, 12.5, 10, 8, 13, {"north": dial, "east": dial, "west": dial, "up": dial, "down": dial}),
        box(4, 11, 12.5, 12, 11.5, 15, {"north": hook, "east": hook, "west": hook, "up": hook, "down": hook}),
    ]
    if receiver == "off":
        elements.append(box(3, 0, 12.5, 4.5, 8.5, 14, {"north": hand, "south": hand, "east": hand, "west": hand, "up": hand, "down": hand}))
        elements.append(box(4.5, 6, 13, 5, 11, 13.5, {"north": cord, "east": cord, "west": cord}))
    else:
        lift = 0.75 if receiver == "ringing" else 0.0
        elements.append(box(4, 11.5 + lift, 12, 12, 13 + lift, 14.5, {"north": hand, "south": hand, "east": hand, "west": hand, "up": hand, "down": hand}))
        elements.append(box(4.5, 3, 13, 5, 11.5, 13.5, {"north": cord, "east": cord, "west": cord}))
    return {"ambientocclusion": False, "textures": {"particle": "polnoch:block/wall_phone", "phone": "polnoch:block/wall_phone"}, "elements": elements}


def wall_phone_blockstate() -> Json:
    variants: Json = {}
    for facing, y in FACING_Y.items():
        for ringing in ("false", "true"):
            for off in ("false", "true"):
                model = "wall_phone_off" if off == "true" else "wall_phone_ringing" if ringing == "true" else "wall_phone"
                entry: Json = {"model": f"polnoch:block/{model}"}
                if y:
                    entry["y"] = y
                variants[f"facing={facing},off_hook={off},ringing={ringing}"] = entry
    return {"variants": variants}


def firecracker() -> Json:
    """«Петарда»: the tripwire's wire and pegs along x, with a fat red paper tube and its fuse in the middle."""
    t = "#cracker"
    wire = (t, [0, 0, 16, 1])
    peg = (t, [0, 13, 2, 16])
    paper = (t, [0, 3, 16, 8])
    return {
        "ambientocclusion": False,
        "textures": {"particle": "polnoch:block/firecracker", "cracker": "polnoch:block/firecracker"},
        "elements": [
            box(0, 4, 7.5, 16, 4.5, 8.5, {"north": wire, "south": wire, "up": wire, "down": wire}),
            box(0, 0, 7, 1, 5, 9, {"north": peg, "south": peg, "east": peg, "west": peg, "up": peg}),
            box(15, 0, 7, 16, 5, 9, {"north": peg, "south": peg, "east": peg, "west": peg, "up": peg}),
            box(5, 1, 6.5, 11, 4, 9.5, {"north": paper, "south": paper, "up": paper, "down": paper,
                                       "east": (t, [0, 8, 3, 11]), "west": (t, [0, 8, 3, 11])}),
            box(11, 2.5, 7.5, 13, 3, 8.5, {"north": (t, [4, 9, 6, 10]), "south": (t, [4, 9, 6, 10]), "up": (t, [4, 9, 6, 10])}),
        ],
    }


def camera(powered: bool) -> Json:
    """«Камера наблюдения»: a grey housing on a bracket out of the wall (south), tilted down; a dark lens in front, a
    lamp on top that burns red while it has power."""
    t = "#camera"
    housing = (t, [0, 0, 8, 5])
    top = (t, [0, 5, 10, 13])
    lens = (t, [10, 0, 14, 4])
    lamp = (t, [14, 0, 16, 2]) if powered else (t, [14, 2, 16, 4])
    tilt = {"angle": -22.5, "axis": "x", "origin": [8, 10, 13]}
    elements = [
        {**box(4, 7, 3, 12, 12, 13, {"north": housing, "south": housing, "east": top, "west": top, "up": top, "down": top}), "rotation": tilt},
        {**box(5.5, 8, 2, 10.5, 11, 3, {"north": lens, "east": lens, "west": lens, "up": lens, "down": lens}), "rotation": tilt},
        {**box(10, 12, 9, 11, 13, 10, {"north": lamp, "south": lamp, "east": lamp, "west": lamp, "up": lamp}), "rotation": tilt},
        box(7, 9, 13, 9, 11, 16, {"north": (t, [0, 13, 2, 15]), "east": (t, [0, 13, 3, 15]), "west": (t, [0, 13, 3, 15]),
                                  "up": (t, [0, 13, 2, 16]), "down": (t, [0, 13, 2, 16])}),
    ]
    return {"ambientocclusion": False, "textures": {"particle": "polnoch:block/camera", "camera": "polnoch:block/camera"}, "elements": elements}


def camera_panel(fuse: bool) -> Json:
    """«Щиток камер»: a grey steel box on the wall (south); its front shows the fuse in its clips, or the empty clips."""
    front = "polnoch:block/camera_panel" if fuse else "polnoch:block/camera_panel_empty"
    edge = ("#front", [0, 0, 16, 1])
    return {
        "ambientocclusion": False,
        "textures": {"particle": front, "front": front},
        "elements": [box(3, 2, 12, 13, 14, 16, {"north": ("#front", [3, 2, 13, 14]), "east": edge, "west": edge, "up": edge, "down": edge})],
    }


# --- v0.6.1: the lift's machine room (Issue #20) -------------------------------------------------------------

# The textures of the turning parts are strips of frames; their .png.mcmeta (written with the models) animates them —
# a frame a tick: the wheel goes round in 16 ticks (BodyAnimations.CRANK_TURN), the drum and the cable go by.
ANIMATED = ("winch_wheel_turning", "winch_drum_turning", "winch_cable_moving")


def winch_drive(handle: bool, turning: bool) -> Json:
    """
    The gearbox of the winch, drawn facing north: a cast foot, the ribbed box, the boss of the worm at the back (towards
    the drum, south), the square end of the shaft out of the front — and the hand wheel on it, a disc of 14 pixels in
    front of the block, when it has been put on (handle). Turning, the wheel's texture is the animated one.
    """
    h, steel = "#housing", "#steel"
    elements = [
        box(1, 0, 1, 15, 2, 15, {"up": (h, [1, 1, 15, 15]), "down": (h, FULL), "north": (h, [1, 14, 15, 16]), "south": (h, [1, 14, 15, 16]),
                                 "east": (h, [1, 14, 15, 16]), "west": (h, [1, 14, 15, 16])}),
        box(2, 2, 2, 14, 12, 14, {"up": (h, [2, 2, 14, 14]), "north": (h, [2, 4, 14, 14]), "south": (h, [2, 4, 14, 14]),
                                  "east": (h, [2, 4, 14, 14]), "west": (h, [2, 4, 14, 14])}),
        box(5, 4, 14, 11, 10, 16, {"up": (h, [5, 0, 11, 2]), "down": (h, [5, 0, 11, 2]), "south": (h, [5, 6, 11, 12]),
                                   "east": (h, [0, 6, 2, 12]), "west": (h, [0, 6, 2, 12])}),
        box(7, 6, -1 if handle else 0, 9, 8, 2, {"north": (steel, [7, 7, 9, 9]), "up": (steel, [0, 0, 2, 3]), "down": (steel, [0, 0, 2, 3]),
                                                  "east": (steel, [0, 0, 3, 2]), "west": (steel, [0, 0, 3, 2])}),
    ]
    textures = {"particle": "polnoch:block/winch_housing", "housing": "polnoch:block/winch_housing", "steel": "polnoch:block/winch_cable"}
    if handle:
        textures["wheel"] = "polnoch:block/" + ("winch_wheel_turning" if turning else "winch_wheel")
        elements.append(box(1, 0, -2, 15, 14, -1.5, {"north": ("#wheel", FULL), "south": ("#wheel", [16, 0, 0, 16])}))
    return {"textures": textures, "elements": elements}


def winch_drum(turning: bool) -> Json:
    """
    The drum of the winch, drawn facing north (the gearbox in front of it): two cast cheeks, the drum across between
    them with the coils of cable, the shaft into the gearbox (north), and the cable off the top of the drum into the
    wall of the shaft behind (south). Turning, the coils and the cable go by.
    """
    h, d, c = "#housing", "#drum", "#cable"
    cheek = {"up": (h, [0, 0, 2, 10]), "north": (h, [0, 3, 2, 16]), "south": (h, [0, 3, 2, 16]), "east": (h, [3, 3, 13, 16]),
             "west": (h, [3, 3, 13, 16])}
    return {
        "textures": {"particle": "polnoch:block/winch_housing", "housing": "polnoch:block/winch_housing",
                     "drum": "polnoch:block/" + ("winch_drum_turning" if turning else "winch_drum"),
                     "cable": "polnoch:block/" + ("winch_cable_moving" if turning else "winch_cable")},
        "elements": [
            box(1, 0, 3, 3, 13, 13, cheek),
            box(13, 0, 3, 15, 13, 13, cheek),
            box(3, 3, 4, 13, 12, 12, {"up": (d, [3, 0, 13, 16]), "down": (d, [3, 0, 13, 16]), "north": (d, [3, 0, 13, 16]),
                                      "south": (d, [3, 0, 13, 16]), "east": (h, [4, 4, 12, 13]), "west": (h, [4, 4, 12, 13])}),
            box(6, 5, 0, 10, 9, 4, {"north": (h, [6, 7, 10, 11]), "up": (h, [6, 0, 10, 4]), "down": (h, [6, 0, 10, 4]),
                                    "east": (h, [0, 7, 4, 11]), "west": (h, [0, 7, 4, 11])}),
            box(7, 11.5, 8, 9, 13, 16, {"up": (c, [0, 0, 8, 2], ), "down": (c, [0, 0, 8, 2]), "east": (c, [0, 0, 8, 1.5]),
                                        "west": (c, [0, 0, 8, 1.5])}),
        ],
    }


def lift_brake(released: bool) -> Json:
    """The brake lever, drawn facing north: a cast foot, a pivot, the lever with its red knob — leaning back (the brake
    on), thrown forward (released)."""
    t = "#brake"
    angle = -22.5 if released else 22.5
    turn = {"origin": [8, 4, 8], "axis": "x", "angle": angle}
    steel = (t, [0, 0, 2, 11])
    lever = box(7, 4, 7, 9, 14, 9, {"north": steel, "south": steel, "east": steel, "west": steel})
    lever["rotation"] = turn
    knob = box(6.5, 14, 6.5, 9.5, 16, 9.5, {"north": (t, [8, 0, 11, 2]), "south": (t, [8, 0, 11, 2]), "east": (t, [8, 0, 11, 2]),
                                             "west": (t, [8, 0, 11, 2]), "up": (t, [9, 1, 12, 4])})
    knob["rotation"] = turn
    foot = {"up": (t, [8, 8, 16, 15]), "north": (t, [8, 12, 16, 15]), "south": (t, [8, 12, 16, 15]), "east": (t, [8, 12, 16, 15]),
            "west": (t, [8, 12, 16, 15]), "down": (t, [8, 8, 16, 15])}
    return {
        "textures": {"particle": "polnoch:block/lift_brake", "brake": "polnoch:block/lift_brake"},
        "elements": [
            box(4, 0, 4, 12, 3, 12, foot),
            box(4, 0, 11, 12, 0.5, 15, {"up": (t, [0, 15, 16, 16])}),
            box(6, 3, 6, 10, 5, 10, {"up": (t, [8, 8, 12, 12]), "north": (t, [8, 8, 12, 10]), "south": (t, [8, 8, 12, 10]),
                                     "east": (t, [8, 8, 12, 10]), "west": (t, [8, 8, 12, 10])}),
            lever,
            knob,
        ],
    }


def lift_dial(pos: int, part: int) -> Json:
    """One block of the floor dial on a wall, drawn facing north (the wall behind it to the south): the half-round plate
    12 pixels high; the needle and the stops are in its texture."""
    t = f"polnoch:block/lift_dial_{pos}_{part}"
    return {
        "ambientocclusion": False,
        "textures": {"particle": t, "dial": t},
        "elements": [box(0, 4, 15, 16, 16, 16, {"north": ("#dial", [0, 4, 16, 16]), "up": ("#dial", [0, 4, 16, 5])})],
    }


def lift_blockstates() -> dict[str, Json]:
    winch: Json = {}
    for facing, y in FACING_Y.items():
        for handle in ("false", "true"):
            for turning in ("false", "true"):
                for part in ("drive", "drum"):
                    if part == "drive":
                        name = "winch_drive" + ("_handle" if handle == "true" else "") + ("_turning" if handle == "true" and turning == "true" else "")
                    else:
                        name = "winch_drum" + ("_turning" if turning == "true" else "")
                    entry: Json = {"model": f"polnoch:block/{name}"}
                    if y:
                        entry["y"] = y
                    winch[f"facing={facing},handle={handle},part={part},turning={turning}"] = entry
    dial: Json = {}
    for facing, y in FACING_Y.items():
        for part in (0, 1):
            for pos in range(13):
                entry = {"model": f"polnoch:block/lift_dial_{pos}_{part}"}
                if y:
                    entry["y"] = y
                dial[f"facing={facing},part={part},pos={pos}"] = entry
    return {"blockstates/winch.json": {"variants": winch},
            "blockstates/lift_brake.json": two_state_blockstate("released", "polnoch:block/lift_brake_released", "polnoch:block/lift_brake"),
            "blockstates/lift_dial.json": {"variants": dial}}


def two_state_blockstate(prop: str, model_true: str, model_false: str, facing: bool = True) -> Json:
    variants: Json = {}
    facings = FACING_Y.items() if facing else [(None, 0)]
    for facing_name, y in facings:
        for value, model in (("true", model_true), ("false", model_false)):
            entry: Json = {"model": model}
            if y:
                entry["y"] = y
            key = f"facing={facing_name},{prop}={value}" if facing_name else f"{prop}={value}"
            variants[key] = entry
    return {"variants": variants}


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

    # Stage 5.
    result["models/block/door_padlock.json"] = padlock()
    for name in ("bandage", "syringe", "antidote", "battery", "lockpick", "shocker", "smoke_canister", "cricket"):
        result[f"items/{name}.json"] = item_definition(f"polnoch:item/{name}")
        result[f"models/item/{name}.json"] = generated_item(f"polnoch:item/{name}")
    for name, model in (("supply_box", supply_box), ("nightstand", nightstand), ("medicine_cabinet", medicine_cabinet)):
        result[f"blockstates/{name}.json"] = open_blockstate(f"polnoch:block/{name}")
        result[f"models/block/{name}.json"] = model(False)
        result[f"models/block/{name}_open.json"] = model(True)
        result[f"items/{name}.json"] = item_definition(f"polnoch:block/{name}")
    result["blockstates/snare.json"] = single("polnoch:block/snare")
    result["models/block/snare.json"] = snare()
    result["items/snare.json"] = item_definition("polnoch:item/snare")
    result["models/item/snare.json"] = generated_item("polnoch:block/snare")

    # The first playtest of v0.1.0.
    result["models/block/door_bolt.json"] = bolt()
    result["blockstates/strongbox.json"] = strongbox_blockstate()
    result["models/block/strongbox.json"] = strongbox(False)
    result["models/block/strongbox_locked.json"] = strongbox(False, locked=True)
    result["models/block/strongbox_open.json"] = strongbox(True)
    result["items/strongbox.json"] = item_definition("polnoch:block/strongbox_locked")
    result["items/cracked_brick.json"] = item_definition("polnoch:item/cracked_brick")
    result["models/item/cracked_brick.json"] = generated_item("polnoch:item/cracked_brick")

    # Stage 6.
    result["blockstates/tripwire.json"] = axis_blockstate("polnoch:block/tripwire")
    result["models/block/tripwire.json"] = tripwire()
    for name in ("tripwire", "medical_record"):
        result[f"items/{name}.json"] = item_definition(f"polnoch:item/{name}")
        result[f"models/item/{name}.json"] = generated_item(f"polnoch:item/{name}")

    # Stage 15.
    result["blockstates/gurney.json"] = gurney_blockstate()
    result["models/block/gurney.json"] = gurney()
    result["models/block/gurney_tray.json"] = gurney(tray=True)
    result["items/gurney.json"] = item_definition("polnoch:block/gurney")
    result["blockstates/iv_stand.json"] = iv_stand_blockstate()
    result["models/block/iv_stand.json"] = iv_stand(fallen=False)
    result["models/block/iv_stand_fallen.json"] = iv_stand(fallen=True)
    result["items/iv_stand.json"] = item_definition("polnoch:block/iv_stand")
    for name in ("sample_case", "surgical_lamp"):
        result[f"items/{name}.json"] = item_definition(f"polnoch:item/{name}")
        result[f"models/item/{name}.json"] = generated_item(f"polnoch:item/{name}")

    # Stage 7.
    result["blockstates/bear_trap.json"] = two_state_blockstate("open", "polnoch:block/bear_trap", "polnoch:block/bear_trap_shut", facing=False)
    result["models/block/bear_trap.json"] = bear_trap(open_=True)
    result["models/block/bear_trap_shut.json"] = bear_trap(open_=False)
    result["blockstates/gas_valve.json"] = single("polnoch:block/gas_valve")
    result["models/block/gas_valve.json"] = gas_valve()
    result["blockstates/signal_doll.json"] = facing_blockstate("polnoch:block/signal_doll")
    result["models/block/signal_doll.json"] = signal_doll()
    result["blockstates/door_bell.json"] = facing_blockstate("polnoch:block/door_bell")
    result["models/block/door_bell.json"] = door_bell()
    result["blockstates/firecracker.json"] = axis_blockstate("polnoch:block/firecracker")
    result["models/block/firecracker.json"] = firecracker()
    result["blockstates/camera.json"] = two_state_blockstate("powered", "polnoch:block/camera", "polnoch:block/camera_off")
    result["models/block/camera.json"] = camera(powered=True)
    result["models/block/camera_off.json"] = camera(powered=False)
    result["blockstates/camera_panel.json"] = two_state_blockstate("fuse", "polnoch:block/camera_panel", "polnoch:block/camera_panel_empty")
    result["models/block/camera_panel.json"] = camera_panel(fuse=True)
    result["models/block/camera_panel_empty.json"] = camera_panel(fuse=False)
    for name in ("bear_trap", "gas_valve", "signal_doll", "door_bell", "firecracker", "camera", "camera_panel"):
        result[f"items/{name}.json"] = item_definition(f"polnoch:block/{name}")

    # v0.6.4 (stage 24): the hospital's own traps (the tray is a state of the gurney, the doll in a locker a mark of the floor).
    result["blockstates/door_spring.json"] = facing_blockstate("polnoch:block/door_spring")
    result["models/block/door_spring.json"] = door_spring()
    result["blockstates/motion_sensor.json"] = two_state_blockstate("lit", "polnoch:block/motion_sensor_lit", "polnoch:block/motion_sensor")
    result["models/block/motion_sensor.json"] = motion_sensor(lit=False)
    result["models/block/motion_sensor_lit.json"] = motion_sensor(lit=True)
    result["blockstates/wall_phone.json"] = wall_phone_blockstate()
    for receiver, name in (("hung", "wall_phone"), ("ringing", "wall_phone_ringing"), ("off", "wall_phone_off")):
        result[f"models/block/{name}.json"] = wall_phone(receiver)
    for name in ("door_spring", "motion_sensor", "wall_phone"):
        result[f"items/{name}.json"] = item_definition(f"polnoch:block/{name}")

    # v0.5.1: the things the tasks want, the paint of the doors of the regime.
    result["blockstates/task_item.json"] = {"variants": {f"kind={kind}": {"model": f"polnoch:block/task_item_{kind}"} for kind in TASK_ITEMS}}
    for kind in TASK_ITEMS:
        result[f"models/block/task_item_{kind}.json"] = task_item(kind)
    for lock in ("keycard", "sealed"):
        result[f"models/block/door_stencil_{lock}.json"] = door_stencil(lock)

    # v0.6.1: the lift's machine room.
    result.update(lift_blockstates())
    result["models/block/winch_drive.json"] = winch_drive(False, False)
    result["models/block/winch_drive_handle.json"] = winch_drive(True, False)
    result["models/block/winch_drive_handle_turning.json"] = winch_drive(True, True)
    result["models/block/winch_drum.json"] = winch_drum(False)
    result["models/block/winch_drum_turning.json"] = winch_drum(True)
    result["models/block/lift_brake.json"] = lift_brake(False)
    result["models/block/lift_brake_released.json"] = lift_brake(True)
    for pos in range(13):
        for part in (0, 1):
            result[f"models/block/lift_dial_{pos}_{part}.json"] = lift_dial(pos, part)
    for name in ANIMATED:
        result[f"textures/block/{name}.png.mcmeta"] = {"animation": {"frametime": 1}}
    result["items/winch.json"] = item_definition("polnoch:block/winch_drive_handle")
    result["items/lift_brake.json"] = item_definition("polnoch:block/lift_brake")
    result["items/lift_dial.json"] = item_definition("polnoch:block/lift_dial_6_0")
    result["items/handwheel.json"] = item_definition("polnoch:item/handwheel")
    result["models/item/handwheel.json"] = generated_item("polnoch:item/handwheel")

    # Stage 23: the Institute's own blocks (tools/env_models.py).
    result.update(env_models.files())
    # Stage 16: the things of the foundry (tools/foundry_art.py).
    result.update(foundry_art.files())
    # Stage 17: the things of the archive (tools/archive_art.py).
    result.update(archive_art.files())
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
