"""Entity models in code (stage 8): bones and cubes, the texture sheet they are painted on, keyframe animations, the
files Blockbench reads and a small software renderer for previews.

Formats. A model is written as Bedrock geometry (``<name>.geo.json``, format 1.12.0), its animations as a Bedrock
animation file (``<name>.animation.json``, format 1.8.0): the two formats Blockbench opens and exports ("Bedrock Model"),
so every model of the game can be opened, looked at and changed there. The game reads both files itself
(``dev.polnoch.enemy.model``); this module writes them and checks them.

Coordinates are the Bedrock ones: y up from the ground, in pixels (16 to a block); x and z are those of the game's model
space — the entity looks to -z, its right side is -x (the right arm hangs at x -5). A bone's rotation is in degrees and
turns like the game's model parts: +x swings a hanging limb back (and tips a head down), +z lifts the right arm out
sideways. Positions of animations are pixels, y up.

Textures use box UV, the layout of the game's skins: a cube w x h x d at (u, v) takes a strip 2(d + w) wide and d + h
high — top and bottom in the first d rows, then the right side, the front, the left side and the back. Every face is
painted as seen from outside it (see ``Face``).

Everything is integer math or fixed hashes: the same code gives the same pixels and the same JSON on every machine.
"""

from __future__ import annotations

import json
import math
from dataclasses import dataclass, field
from typing import Callable, Iterable

import numpy as np

RGBA = tuple[int, int, int, int]
TRANSPARENT: RGBA = (0, 0, 0, 0)
FACES = ("top", "bottom", "right", "front", "left", "back")


def rgba(value: str | RGBA, alpha: int = 255) -> RGBA:
    if isinstance(value, tuple):
        return value
    value = value.lstrip("#")
    return int(value[0:2], 16), int(value[2:4], 16), int(value[4:6], 16), alpha


def mix(a: str | RGBA, b: str | RGBA, t_num: int, t_den: int) -> RGBA:
    """a + (b - a) * t_num / t_den, integer math."""
    ca, cb = rgba(a), rgba(b)
    return tuple(ca[i] + (cb[i] - ca[i]) * t_num // t_den for i in range(4))  # type: ignore[return-value]


def shade(color: str | RGBA, percent: int) -> RGBA:
    """The colour made lighter (percent > 100) or darker (< 100)."""
    c = rgba(color)
    return tuple(min(255, c[i] * percent // 100) for i in range(3)) + (c[3],)  # type: ignore[return-value]


def hash2(x: int, y: int, seed: int) -> int:
    """A small deterministic hash 0..255."""
    h = (x * 374761393 + y * 668265263 + seed * 2147483647) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    return (h ^ (h >> 16)) & 0xFF


# --- The model -------------------------------------------------------------------------------------------------------

Painter = Callable[["Face"], None]


@dataclass
class Cube:
    origin: tuple[float, float, float]
    size: tuple[int, int, int]
    paint: dict[str, Painter] = field(default_factory=dict)
    glow: dict[str, Painter] = field(default_factory=dict)
    inflate: float = 0.0
    mirror: bool = False
    share: "Cube | None" = None
    rotation: tuple[float, float, float] | None = None
    pivot: tuple[float, float, float] | None = None
    uv: tuple[int, int] | None = None
    name: str = ""

    def region(self) -> tuple[int, int]:
        w, h, d = self.size
        return 2 * (d + w), d + h


@dataclass
class Bone:
    name: str
    parent: str | None
    pivot: tuple[float, float, float]
    rotation: tuple[float, float, float] = (0.0, 0.0, 0.0)
    cubes: list[Cube] = field(default_factory=list)

    def cube(self, origin, size, paint: Painter | dict | None = None, glow: Painter | dict | None = None, inflate: float = 0.0,
             mirror: bool = False, share: Cube | None = None, rotation=None, pivot=None, name: str = "") -> Cube:
        """A cube with its min corner at ``origin`` (pixels, y up). ``paint``/``glow`` paint its faces: one painter for
        all six, or a dict by face name ("all" for the rest)."""
        c = Cube(tuple(float(v) for v in origin), tuple(int(v) for v in size), faces(paint), faces(glow), inflate, mirror, share,
                 None if rotation is None else tuple(float(v) for v in rotation), None if pivot is None else tuple(float(v) for v in pivot),
                 name=name or f"{self.name}#{len(self.cubes)}")
        for v in size:
            if int(v) != v or v < 0:
                raise ValueError(f"{c.name}: cube sizes are whole pixels, got {size}")
        self.cubes.append(c)
        return c


def faces(painter: Painter | dict | None) -> dict[str, Painter]:
    if painter is None:
        return {}
    if callable(painter):
        return {face: painter for face in FACES}
    rest = painter.get("all")
    return {face: painter.get(face, rest) for face in FACES if painter.get(face, rest) is not None}


class Model:
    def __init__(self, name: str, width: int = 64, height: int = 64):
        self.name = name
        self.width = width
        self.height = height
        self.bones: dict[str, Bone] = {}

    def bone(self, name: str, parent: str | None = None, pivot=(0, 0, 0), rotation=(0, 0, 0)) -> Bone:
        if name in self.bones:
            raise ValueError(f"{self.name}: bone {name} twice")
        if parent is not None and parent not in self.bones:
            raise ValueError(f"{self.name}: bone {name} under {parent}, which is not there yet")
        bone = Bone(name, parent, tuple(float(v) for v in pivot), tuple(float(v) for v in rotation))
        self.bones[name] = bone
        return bone

    def cubes(self) -> list[Cube]:
        return [cube for bone in self.bones.values() for cube in bone.cubes]

    def children(self, name: str | None) -> list[Bone]:
        return [bone for bone in self.bones.values() if bone.parent == name]


def pack(model: Model) -> None:
    """Gives every cube without a UV of its own (and not sharing another's) a place on the sheet: the first free spot from
    the top left, big cubes first. Three orders are tried (by height, width, area); the first that fits wins."""
    todo = [cube for cube in model.cubes() if cube.uv is None and cube.share is None]
    fixed = np.zeros((model.height, model.width), dtype=bool)
    for cube in model.cubes():
        if cube.uv is not None and cube.share is None:
            w, h = cube.region()
            fixed[cube.uv[1]:cube.uv[1] + h, cube.uv[0]:cube.uv[0] + w] = True
    orders = [
        lambda c: (-c.region()[1], -c.region()[0], c.name),
        lambda c: (-c.region()[0], -c.region()[1], c.name),
        lambda c: (-c.region()[0] * c.region()[1], c.name),
    ]
    failure = ""
    for order in orders:
        used = fixed.copy()
        places = {}
        for cube in sorted(todo, key=order):
            spot = free_spot(used, *cube.region())
            if spot is None:
                failure = f"{model.name}: no room on the {model.width}x{model.height} sheet for {cube.name} {cube.region()}"
                break
            x, y = spot
            w, h = cube.region()
            used[y:y + h, x:x + w] = True
            places[id(cube)] = spot
        else:
            for cube in todo:
                cube.uv = places[id(cube)]
            break
    else:
        raise ValueError(failure)
    for cube in model.cubes():
        if cube.share is not None:
            if cube.share.size != cube.size:
                raise ValueError(f"{cube.name} shares the UV of {cube.share.name}, a cube of another size")
            cube.uv = cube.share.uv


def free_spot(used: np.ndarray, w: int, h: int) -> tuple[int, int] | None:
    height, width = used.shape
    for y in range(0, height - h + 1):
        for x in range(0, width - w + 1):
            if not used[y:y + h, x:x + w].any():
                return x, y
    return None


# --- Painting --------------------------------------------------------------------------------------------------------

class Face:
    """One face of a cube on the sheet, painted as seen from outside it: (0, 0) is its top-left pixel.

    Front: left is the entity's right side. Back: left is its left side. Right side: left is the back, right the
    front; left side: left is the front. Top and bottom: the bottom row is the front, left is the entity's right side.
    """

    def __init__(self, image: np.ndarray, cube: Cube, face: str):
        u, v = cube.uv
        w, h, d = cube.size
        self.image = image
        self.cube = cube
        self.name = face
        self.x0, self.y0, self.w, self.h = {
            "top": (u + d, v, w, d),
            "bottom": (u + d + w, v, w, d),
            "right": (u, v + d, d, h),
            "front": (u + d, v + d, w, h),
            "left": (u + d + w, v + d, d, h),
            "back": (u + 2 * d + w, v + d, w, h),
        }[face]

    def px(self, x: int, y: int, color) -> None:
        if 0 <= x < self.w and 0 <= y < self.h:
            self.image[self.y0 + y, self.x0 + x] = rgba(color)

    def get(self, x: int, y: int) -> RGBA:
        return tuple(int(c) for c in self.image[self.y0 + y, self.x0 + x])  # type: ignore[return-value]

    def rect(self, x0: int, y0: int, x1: int, y1: int, color) -> None:
        """Fills x0 <= x < x1, y0 <= y < y1 (clipped to the face)."""
        x0, x1 = max(0, x0), min(self.w, x1)
        y0, y1 = max(0, y0), min(self.h, y1)
        if x0 < x1 and y0 < y1:
            self.image[self.y0 + y0:self.y0 + y1, self.x0 + x0:self.x0 + x1] = rgba(color)

    def fill(self, color) -> None:
        self.rect(0, 0, self.w, self.h, color)

    def row(self, y: int, color, x0: int = 0, x1: int | None = None) -> None:
        self.rect(x0, y, self.w if x1 is None else x1, y + 1, color)

    def col(self, x: int, color, y0: int = 0, y1: int | None = None) -> None:
        self.rect(x, y0, x + 1, self.h if y1 is None else y1, color)

    def speckle(self, light, dark, seed: int, every: int = 7) -> None:
        """A few pixels lighter or darker (cloth, skin, wear), from a fixed hash of the pixel on the sheet."""
        for y in range(self.h):
            for x in range(self.w):
                n = hash2(self.x0 + x, self.y0 + y, seed) % every
                if n == 0 and light is not None:
                    self.px(x, y, light)
                elif n == 1 and dark is not None:
                    self.px(x, y, dark)

    def mirrored_x(self, x: int) -> int:
        return self.w - 1 - x


def paint(model: Model) -> tuple[np.ndarray, np.ndarray]:
    """The texture and the glow sheet of a packed model (each painter of each face of each cube, in order)."""
    image = np.zeros((model.height, model.width, 4), dtype=np.uint8)
    glow = np.zeros((model.height, model.width, 4), dtype=np.uint8)
    for cube in model.cubes():
        if cube.share is not None:
            continue
        for face in FACES:
            painter = cube.paint.get(face)
            if painter is not None:
                painter(Face(image, cube, face))
            painter = cube.glow.get(face)
            if painter is not None:
                painter(Face(glow, cube, face))
    return image, glow


# --- Animations ------------------------------------------------------------------------------------------------------

@dataclass
class Key:
    time: float
    value: tuple[float, float, float]
    lerp: str = "linear"  # linear, catmullrom, step


@dataclass
class Animation:
    name: str
    length: float
    loop: bool | str = False  # True, False or "hold_on_last_frame"
    distance: bool = False  # time is the distance walked, in blocks (Bedrock: query.modified_distance_moved)
    bones: dict[str, dict[str, list[Key]]] = field(default_factory=dict)
    sounds: list[tuple[float, str]] = field(default_factory=list)
    markers: list[tuple[float, str]] = field(default_factory=list)  # named moments ("strike"), Bedrock "timeline"

    def channel(self, bone: str, target: str, keys: Iterable[tuple], lerp: str = "catmullrom") -> "Animation":
        """Keys of one bone: (time, (x, y, z)) or (time, x) for a rotation about x only."""
        out = []
        for key in keys:
            time, value = key[0], key[1]
            mode = key[2] if len(key) > 2 else lerp
            if not isinstance(value, (tuple, list)):
                value = (value, 0.0, 0.0)
            out.append(Key(round(float(time), 4), (float(value[0]), float(value[1]), float(value[2])), mode))
        out.sort(key=lambda k: k.time)
        self.bones.setdefault(bone, {})[target] = out
        return self

    def rot(self, bone: str, *keys, lerp: str = "catmullrom") -> "Animation":
        return self.channel(bone, "rotation", keys, lerp)

    def pos(self, bone: str, *keys, lerp: str = "catmullrom") -> "Animation":
        return self.channel(bone, "position", keys, lerp)

    def scale(self, bone: str, *keys, lerp: str = "linear") -> "Animation":
        return self.channel(bone, "scale", keys, lerp)

    def sound(self, time: float, effect: str) -> "Animation":
        self.sounds.append((round(float(time), 4), effect))
        self.sounds.sort()
        return self

    def mark(self, time: float, name: str) -> "Animation":
        """A named moment: ``strike`` is when a blow, a throw or a snatch lands (the game lines it up with the event)."""
        self.markers.append((round(float(time), 4), name))
        self.markers.sort()
        return self


def sample_channel(keys: list[Key], time: float) -> tuple[float, float, float]:
    """The value of a channel at ``time``, as the game samples it (``dev.polnoch.enemy.model.Channel``)."""
    if not keys:
        return 0.0, 0.0, 0.0
    if time <= keys[0].time:
        return keys[0].value
    if time >= keys[-1].time:
        return keys[-1].value
    for i in range(len(keys) - 1):
        a, b = keys[i], keys[i + 1]
        if a.time <= time <= b.time:
            if a.lerp == "step":
                return a.value
            span = b.time - a.time
            t = 0.0 if span <= 0 else (time - a.time) / span
            if a.lerp == "catmullrom" or b.lerp == "catmullrom":
                p0 = keys[i - 1].value if i > 0 else a.value
                p3 = keys[i + 2].value if i + 2 < len(keys) else b.value
                return tuple(catmullrom(t, p0[j], a.value[j], b.value[j], p3[j]) for j in range(3))  # type: ignore[return-value]
            return tuple(a.value[j] + (b.value[j] - a.value[j]) * t for j in range(3))  # type: ignore[return-value]
    return keys[-1].value


def catmullrom(t: float, p0: float, p1: float, p2: float, p3: float) -> float:
    return 0.5 * (2 * p1 + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t * t + (-p0 + 3 * p1 - 3 * p2 + p3) * t * t * t)


def pose_at(animation: Animation, time: float) -> dict[str, dict[str, tuple[float, float, float]]]:
    """Every channel of the animation at ``time`` (wrapped for a loop, held at the end otherwise)."""
    if animation.loop is True and animation.length > 0:
        time = time % animation.length
    else:
        time = min(time, animation.length)
    return {bone: {target: sample_channel(keys, time) for target, keys in channels.items()} for bone, channels in animation.bones.items()}


# --- Files -----------------------------------------------------------------------------------------------------------

def num(value: float) -> float | int:
    """A number for JSON: whole numbers without ".0", others rounded to 4 places."""
    rounded = round(float(value), 4)
    return int(rounded) if rounded == int(rounded) else rounded


def vec(values) -> list:
    return [num(v) for v in values]


def geometry_json(model: Model, identifier: str) -> dict:
    bones = []
    for bone in model.bones.values():
        entry: dict = {"name": bone.name}
        if bone.parent is not None:
            entry["parent"] = bone.parent
        entry["pivot"] = vec(bone.pivot)
        if any(bone.rotation):
            entry["rotation"] = vec(bone.rotation)
        cubes = []
        for cube in bone.cubes:
            c: dict = {"origin": vec(cube.origin), "size": vec(cube.size), "uv": vec(cube.uv)}
            if cube.inflate:
                c["inflate"] = num(cube.inflate)
            if cube.mirror:
                c["mirror"] = True
            if cube.rotation is not None:
                c["pivot"] = vec(cube.pivot)
                c["rotation"] = vec(cube.rotation)
            cubes.append(c)
        if cubes:
            entry["cubes"] = cubes
        bones.append(entry)
    low, high = bounds(model)
    width = max(abs(low[0]), abs(high[0]), abs(low[2]), abs(high[2])) * 2 / 16 + 0.5
    return {
        "format_version": "1.12.0",
        "minecraft:geometry": [{
            "description": {
                "identifier": identifier,
                "texture_width": model.width,
                "texture_height": model.height,
                "visible_bounds_width": num(math.ceil(width * 2) / 2),
                "visible_bounds_height": num(math.ceil(high[1] / 16 * 2) / 2 + 0.5),
                "visible_bounds_offset": [0, num(math.ceil(high[1] / 16) / 2), 0],
            },
            "bones": bones,
        }],
    }


def animations_json(prefix: str, animations: Iterable[Animation]) -> dict:
    out = {}
    for animation in animations:
        entry: dict = {}
        if animation.loop is True:
            entry["loop"] = True
        elif animation.loop == "hold_on_last_frame":
            entry["loop"] = "hold_on_last_frame"
        entry["animation_length"] = num(animation.length)
        if animation.distance:
            entry["anim_time_update"] = "query.modified_distance_moved"
        bones = {}
        for bone, channels in animation.bones.items():
            out_channels = {}
            for target in ("rotation", "position", "scale"):
                keys = channels.get(target)
                if not keys:
                    continue
                frames = {}
                for key in keys:
                    stamp = f"{key.time:.4f}".rstrip("0").rstrip(".")
                    stamp = stamp if "." in stamp else stamp + ".0"
                    if key.lerp == "linear":
                        frames[stamp] = vec(key.value)
                    else:
                        frames[stamp] = {"post": vec(key.value), "lerp_mode": key.lerp}
                out_channels[target] = frames
            bones[bone] = out_channels
        entry["bones"] = bones
        if animation.sounds:
            sounds = {}
            for time, effect in animation.sounds:
                stamp = f"{time:.4f}".rstrip("0").rstrip(".")
                stamp = stamp if "." in stamp else stamp + ".0"
                sounds.setdefault(stamp, []).append({"effect": effect})
            entry["sound_effects"] = {stamp: (effects[0] if len(effects) == 1 else effects) for stamp, effects in sounds.items()}
        if animation.markers:
            timeline = {}
            for time, name in animation.markers:
                stamp = f"{time:.4f}".rstrip("0").rstrip(".")
                stamp = stamp if "." in stamp else stamp + ".0"
                timeline[stamp] = name
            entry["timeline"] = timeline
        out[f"animation.{prefix}.{animation.name}"] = entry
    return {"format_version": "1.8.0", "animations": out}


def dumps(data) -> str:
    """JSON as committed: two-space indent, a final newline, lists of numbers on one line."""
    return encode(data, 0) + "\n"


def encode(value, depth: int) -> str:
    pad = "  " * depth
    inner = "  " * (depth + 1)
    if isinstance(value, dict):
        if not value:
            return "{}"
        if len(value) <= 3 and all(not isinstance(item, dict) and (not isinstance(item, list) or all(not isinstance(i, (dict, list)) for i in item))
                                   for item in value.values()):
            # A small object of numbers (a keyframe, a sound): on one line.
            return "{" + ", ".join(f"{json.dumps(key, ensure_ascii=False)}: {encode(item, depth + 1)}" for key, item in value.items()) + "}"
        items = [f"{inner}{json.dumps(key, ensure_ascii=False)}: {encode(item, depth + 1)}" for key, item in value.items()]
        return "{\n" + ",\n".join(items) + "\n" + pad + "}"
    if isinstance(value, list):
        if all(not isinstance(item, (dict, list)) for item in value):
            return "[" + ", ".join(json.dumps(item, ensure_ascii=False) for item in value) + "]"
        items = [inner + encode(item, depth + 1) for item in value]
        return "[\n" + ",\n".join(items) + "\n" + pad + "]"
    return json.dumps(value, ensure_ascii=False)


# --- Bounds and checks -----------------------------------------------------------------------------------------------

def bounds(model: Model) -> tuple[tuple[float, float, float], tuple[float, float, float]]:
    low = [math.inf] * 3
    high = [-math.inf] * 3
    for cube in model.cubes():
        for i in range(3):
            low[i] = min(low[i], cube.origin[i] - cube.inflate)
            high[i] = max(high[i], cube.origin[i] + cube.size[i] + cube.inflate)
    return tuple(low), tuple(high)  # type: ignore[return-value]


def check(model: Model, animations: Iterable[Animation], sound_ids: set[str]) -> list[str]:
    """Problems: an animated bone the model does not have, a sound nobody defined, a cube off the sheet."""
    problems = []
    for animation in animations:
        for bone in animation.bones:
            if bone not in model.bones:
                problems.append(f"{model.name}: animation {animation.name} moves bone {bone}, which the model does not have")
        for _, effect in animation.sounds:
            if effect not in sound_ids:
                problems.append(f"{model.name}: animation {animation.name} plays {effect}, which sounds.json does not define")
    for cube in model.cubes():
        w, h = cube.region()
        if cube.uv is None or cube.uv[0] + w > model.width or cube.uv[1] + h > model.height:
            problems.append(f"{model.name}: cube {cube.name} lies off the {model.width}x{model.height} sheet")
    return problems


# --- The game's model math (dev.polnoch.client.enemy.EnemyModel) -------------------------------------------------------

def rot_zyx(x: float, y: float, z: float) -> np.ndarray:
    """Rz * Ry * Rx (radians), as the game turns a model part (Quaternionf.rotationZYX)."""
    cx, sx = math.cos(x), math.sin(x)
    cy, sy = math.cos(y), math.sin(y)
    cz, sz = math.cos(z), math.sin(z)
    rx = np.array([[1, 0, 0], [0, cx, -sx], [0, sx, cx]])
    ry = np.array([[cy, 0, sy], [0, 1, 0], [-sy, 0, cy]])
    rz = np.array([[cz, -sz, 0], [sz, cz, 0], [0, 0, 1]])
    return rz @ ry @ rx


@dataclass
class Part:
    """A model part as the game builds it from a bone: offset from its parent (pixels, y down) and rotation (radians)."""
    name: str
    offset: np.ndarray
    rotation: np.ndarray
    boxes: list[tuple[Cube, np.ndarray, np.ndarray]]  # cube, min corner (y down), size
    children: list["Part"]


def build_parts(model: Model) -> list[Part]:
    """The parts of the model as ``EnemyModels.layer`` makes them (a rotated cube gets a child part of its own)."""

    def make(bone: Bone, parent_pivot: tuple[float, float, float]) -> Part:
        p = bone.pivot
        offset = np.array([p[0] - parent_pivot[0], -(p[1] - parent_pivot[1]), p[2] - parent_pivot[2]])
        rotation = np.radians(np.array(bone.rotation))
        boxes = []
        children = []
        for index, cube in enumerate(bone.cubes):
            if cube.rotation is None:
                boxes.append((cube, np.array([cube.origin[0] - p[0], p[1] - cube.origin[1] - cube.size[1], cube.origin[2] - p[2]]),
                              np.array(cube.size, dtype=float)))
            else:
                c = cube.pivot
                child_box = (cube, np.array([cube.origin[0] - c[0], c[1] - cube.origin[1] - cube.size[1], cube.origin[2] - c[2]]),
                             np.array(cube.size, dtype=float))
                children.append(Part(f"{bone.name}_r{index}", np.array([c[0] - p[0], -(c[1] - p[1]), c[2] - p[2]]),
                                     np.radians(np.array(cube.rotation)), [child_box], []))
        part = Part(bone.name, offset, rotation, boxes, children)
        for child in model.children(bone.name):
            part.children.append(make(child, p))
        return part

    return [make(bone, (0.0, 24.0, 0.0)) for bone in model.children(None)]


def locate(model: Model, pose: dict, bone: str, point: tuple[float, float, float]) -> np.ndarray:
    """Where a point of a bone (model space: pixels, y up) is in a pose: entity space, pixels — x as in the model, y up
    from the ground, z forward (the way the body faces)."""
    target = model.bones[bone]

    def walk(part: Part, matrix: np.ndarray):
        anim = pose.get(part.name, {})
        offset = part.offset.copy()
        if "position" in anim:
            ax, ay, az = anim["position"]
            offset += np.array([ax, -ay, az])
        rotation = part.rotation.copy()
        if "rotation" in anim:
            rotation += np.radians(np.array(anim["rotation"]))
        local = np.eye(4)
        local[:3, 3] = offset
        turn = np.eye(4)
        turn[:3, :3] = rot_zyx(*rotation)
        m = matrix @ local @ turn
        if part.name == bone:
            here = m @ np.array([point[0] - target.pivot[0], target.pivot[1] - point[1], point[2] - target.pivot[2], 1.0])
            return np.array([here[0], 24.0 - here[1], -here[2]])
        for child in part.children:
            found = walk(child, m)
            if found is not None:
                return found
        return None

    for root in build_parts(model):
        found = walk(root, np.eye(4))
        if found is not None:
            return found
    raise ValueError(f"{model.name}: no bone {bone}")


def cube_quads(cube: Cube, low: np.ndarray, size: np.ndarray, tex_w: int, tex_h: int):
    """The six faces of a box as the game builds them (ModelPart.Cube): corners (y down) and their UVs."""
    g = cube.inflate
    x0, y0, z0 = low - g
    x1, y1, z1 = low + size + g
    if cube.mirror:
        x0, x1 = x1, x0
    v7 = (x0, y0, z0); v0 = (x1, y0, z0); v1 = (x1, y1, z0); v2 = (x0, y1, z0)
    v3 = (x0, y0, z1); v4 = (x1, y0, z1); v5 = (x1, y1, z1); v6 = (x0, y1, z1)
    u, v = cube.uv
    w, h, d = size
    f4, f5, f6, f7, f8, f9 = u, u + d, u + d + w, u + d + w + w, u + d + w + d, u + d + w + d + w
    f10, f11, f12 = v, v + d, v + d + h
    polys = [
        ("down", (v4, v3, v7, v0), f5, f10, f6, f11),
        ("up", (v1, v2, v6, v5), f6, f11, f7, f10),
        ("west", (v7, v3, v6, v2), f4, f11, f5, f12),
        ("north", (v0, v7, v2, v1), f5, f11, f6, f12),
        ("east", (v4, v0, v1, v5), f6, f11, f8, f12),
        ("south", (v3, v4, v5, v6), f8, f11, f9, f12),
    ]
    out = []
    for name, verts, u1, v1_, u2, v2_ in polys:
        uvs = [(u2, v1_), (u1, v1_), (u1, v2_), (u2, v2_)]
        out.append((name, [np.array(p, dtype=float) for p in verts], uvs))
    return out


def render(model: Model, texture: np.ndarray, glow: np.ndarray | None, pose: dict | None = None, yaw: float = 0.0, size: int = 192,
           scale: float = 4.0, pitch: float = 8.0, light: float = 1.0, background=(54, 54, 58), center_y: float | None = None,
           glow_only: bool = False, hidden: set[str] | None = None) -> np.ndarray:
    """A picture of the model from the front (yaw 0; 90 shows its left side, 180 its back), lit like an entity of the
    game in full light (``light`` 0..1 darkens it; the glow sheet shines at full brightness whatever the light)."""
    pose = pose or {}
    hidden = hidden or set()
    image = np.zeros((size, size, 3), dtype=np.float64)
    image[:, :] = background
    depth = np.full((size, size), -np.inf)
    low, high = bounds(model)
    cy = (high[1] / 2) if center_y is None else center_y
    view = rot_zyx(math.radians(pitch), 0, 0) @ rot_zyx(0, math.radians(yaw), 0)

    def to_view(point_model: np.ndarray) -> np.ndarray:
        # Model space (pixels, y down, ground at 24) -> entity space (y up) as the renderer flips it, turned 180° to face +z.
        e = np.array([point_model[0], 24.0 - point_model[1], -point_model[2]])
        e[1] -= cy
        return view @ e

    quads = []

    def walk(part: Part, matrix: np.ndarray, hidden_branch: bool):
        anim = pose.get(part.name, {})
        offset = part.offset.copy()
        if "position" in anim:
            ax, ay, az = anim["position"]
            offset += np.array([ax, -ay, az])
        rotation = part.rotation.copy()
        if "rotation" in anim:
            rotation += np.radians(np.array(anim["rotation"]))
        scale_v = np.array(anim.get("scale", (1.0, 1.0, 1.0))) if "scale" in anim else np.ones(3)
        local = np.eye(4)
        local[:3, 3] = offset
        r = np.eye(4)
        r[:3, :3] = rot_zyx(*rotation) @ np.diag(scale_v)
        m = matrix @ local @ r
        hide = hidden_branch or part.name in hidden
        if not hide:
            for cube, box_low, box_size in part.boxes:
                for name, verts, uvs in cube_quads(cube, box_low, box_size, model.width, model.height):
                    world = [to_view((m @ np.append(p, 1.0))[:3]) for p in verts]
                    quads.append((world, uvs, name))
        for child in part.children:
            walk(child, m, hide)

    for part in build_parts(model):
        walk(part, np.eye(4), False)

    sun = np.array([0.35, 0.8, 0.5])
    sun = sun / np.linalg.norm(sun)
    for world, uvs, _ in quads:
        normal = np.cross(world[1] - world[0], world[2] - world[0])
        n = np.linalg.norm(normal)
        if n < 1e-9:
            continue
        normal = normal / n
        bright = 0.55 + 0.45 * abs(float(normal @ sun))
        for tri in ((0, 1, 2), (0, 2, 3)):
            raster(image, depth, [world[i] for i in tri], [uvs[i] for i in tri], texture, glow, bright * light, scale, size, glow_only)
    return np.clip(image, 0, 255).astype(np.uint8)


def render_eyes(model: Model, texture: np.ndarray, glow: np.ndarray | None, pose: dict | None = None, distance: float = 12.8,
                eye: float = 25.92, pitch: float = 5.0, fov: float = 70.0, width: int = 320, height: int = 180,
                background=(40, 38, 36)) -> np.ndarray:
    """The model as someone standing ``distance`` pixels in front of it sees it, eyes ``eye`` pixels up, looking back at
    it ``pitch`` degrees down, with the game's vertical field of view: what a held player sees (Enemies.HOLD_DISTANCE,
    1.62 blocks up). A perspective picture, unlike render(); faces behind the eyes are left out."""
    pose = pose or {}
    image = np.zeros((height, width, 3), dtype=np.float64)
    image[:, :] = background
    depth = np.full((height, width), np.inf)
    camera = np.array([0.0, eye, distance])
    cp, sp = math.cos(math.radians(pitch)), math.sin(math.radians(pitch))
    forward = np.array([0.0, -sp, -cp])
    right = np.array([1.0, 0.0, 0.0])
    up = np.cross(right, forward)
    focal = 1.0 / math.tan(math.radians(fov) / 2)
    aspect = width / height
    sun = np.array([0.35, 0.8, 0.5])
    sun = sun / np.linalg.norm(sun)

    def walk(part: Part, matrix: np.ndarray):
        anim = pose.get(part.name, {})
        offset = part.offset.copy()
        if "position" in anim:
            ax, ay, az = anim["position"]
            offset += np.array([ax, -ay, az])
        rotation = part.rotation.copy()
        if "rotation" in anim:
            rotation += np.radians(np.array(anim["rotation"]))
        local = np.eye(4)
        local[:3, 3] = offset
        turn = np.eye(4)
        turn[:3, :3] = rot_zyx(*rotation)
        m = matrix @ local @ turn
        for cube, box_low, box_size in part.boxes:
            for _, verts, uvs in cube_quads(cube, box_low, box_size, model.width, model.height):
                world = [m @ np.append(p, 1.0) for p in verts]
                # Entity space, pixels: x, y up from the ground, z forward.
                world = [np.array([w[0], 24.0 - w[1], -w[2]]) for w in world]
                normal = np.cross(world[1] - world[0], world[2] - world[0])
                n = np.linalg.norm(normal)
                if n < 1e-9:
                    continue
                bright = 0.55 + 0.45 * abs(float((normal / n) @ sun))
                seen = [((w - camera) @ right, (w - camera) @ up, (w - camera) @ forward) for w in world]
                if any(z < 0.5 for _, _, z in seen):
                    continue
                screen = [(x / z * focal / aspect * width / 2 + width / 2, height / 2 - y / z * focal * height / 2, z) for x, y, z in seen]
                for tri in ((0, 1, 2), (0, 2, 3)):
                    raster_perspective(image, depth, [screen[i] for i in tri], [uvs[i] for i in tri], texture, glow, bright)
        for child in part.children:
            walk(child, m)

    for root in build_parts(model):
        walk(root, np.eye(4))
    return np.clip(image, 0, 255).astype(np.uint8)


def raster_perspective(image, depth, pts, uvs, texture, glow, bright):
    """A triangle of render_eyes(): screen x, y and the depth; texture coordinates interpolated for the perspective."""
    h, w = depth.shape
    xs = [p[0] for p in pts]
    ys = [p[1] for p in pts]
    min_x, max_x = max(0, int(math.floor(min(xs)))), min(w - 1, int(math.ceil(max(xs))))
    min_y, max_y = max(0, int(math.floor(min(ys)))), min(h - 1, int(math.ceil(max(ys))))
    if min_x > max_x or min_y > max_y:
        return
    area = (xs[1] - xs[0]) * (ys[2] - ys[0]) - (xs[2] - xs[0]) * (ys[1] - ys[0])
    if abs(area) < 1e-9:
        return
    gx, gy = np.meshgrid(np.arange(min_x, max_x + 1) + 0.5, np.arange(min_y, max_y + 1) + 0.5)
    w0 = ((xs[1] - gx) * (ys[2] - gy) - (xs[2] - gx) * (ys[1] - gy)) / area
    w1 = ((xs[2] - gx) * (ys[0] - gy) - (xs[0] - gx) * (ys[2] - gy)) / area
    w2 = 1 - w0 - w1
    inside = (w0 >= -1e-6) & (w1 >= -1e-6) & (w2 >= -1e-6)
    if not inside.any():
        return
    inverse = [1.0 / p[2] for p in pts]
    z = 1.0 / (w0 * inverse[0] + w1 * inverse[1] + w2 * inverse[2])
    u = (w0 * uvs[0][0] * inverse[0] + w1 * uvs[1][0] * inverse[1] + w2 * uvs[2][0] * inverse[2]) * z
    v = (w0 * uvs[0][1] * inverse[0] + w1 * uvs[1][1] * inverse[1] + w2 * uvs[2][1] * inverse[2]) * z
    th, tw = texture.shape[:2]
    ui = np.clip(np.floor(u).astype(int), 0, tw - 1)
    vi = np.clip(np.floor(v).astype(int), 0, th - 1)
    texel = texture[vi, ui]
    region = depth[min_y:max_y + 1, min_x:max_x + 1]
    visible = inside & (texel[..., 3] > 25) & (z < region - 1e-9)
    if not visible.any():
        return
    color = texel[..., :3].astype(np.float64) * bright
    if glow is not None:
        lit = glow[vi, ui]
        color = np.where((lit[..., 3] > 25)[..., None], np.maximum(color, lit[..., :3].astype(np.float64)), color)
    target = image[min_y:max_y + 1, min_x:max_x + 1]
    target[visible] = color[visible]
    region[visible] = z[visible]


def raster(image, depth, pts, uvs, texture, glow, bright, scale, size, glow_only):
    xs = [p[0] * scale + size / 2 for p in pts]
    ys = [size / 2 - p[1] * scale for p in pts]
    zs = [p[2] for p in pts]
    min_x, max_x = max(0, int(math.floor(min(xs)))), min(size - 1, int(math.ceil(max(xs))))
    min_y, max_y = max(0, int(math.floor(min(ys)))), min(size - 1, int(math.ceil(max(ys))))
    if min_x > max_x or min_y > max_y:
        return
    area = (xs[1] - xs[0]) * (ys[2] - ys[0]) - (xs[2] - xs[0]) * (ys[1] - ys[0])
    if abs(area) < 1e-9:
        return
    gx, gy = np.meshgrid(np.arange(min_x, max_x + 1) + 0.5, np.arange(min_y, max_y + 1) + 0.5)
    w0 = ((xs[1] - gx) * (ys[2] - gy) - (xs[2] - gx) * (ys[1] - gy)) / area
    w1 = ((xs[2] - gx) * (ys[0] - gy) - (xs[0] - gx) * (ys[2] - gy)) / area
    w2 = 1 - w0 - w1
    inside = (w0 >= -1e-6) & (w1 >= -1e-6) & (w2 >= -1e-6)
    if not inside.any():
        return
    z = w0 * zs[0] + w1 * zs[1] + w2 * zs[2]
    u = w0 * uvs[0][0] + w1 * uvs[1][0] + w2 * uvs[2][0]
    v = w0 * uvs[0][1] + w1 * uvs[1][1] + w2 * uvs[2][1]
    th, tw = texture.shape[:2]
    ui = np.clip(np.floor(u).astype(int), 0, tw - 1)
    vi = np.clip(np.floor(v).astype(int), 0, th - 1)
    texel = texture[vi, ui]
    region = depth[min_y:max_y + 1, min_x:max_x + 1]
    visible = inside & (texel[..., 3] > 25) & (z > region + 1e-6)
    if not visible.any():
        return
    color = texel[..., :3].astype(np.float64) * bright
    if glow is not None:
        lit = glow[vi, ui]
        glowing = lit[..., 3] > 25
        color = np.where(glowing[..., None], np.maximum(color, lit[..., :3].astype(np.float64)), color)
        if glow_only:
            color = np.where(glowing[..., None], lit[..., :3].astype(np.float64), color * 0.0)
    elif glow_only:
        color = color * 0.0
    target = image[min_y:max_y + 1, min_x:max_x + 1]
    target[visible] = color[visible]
    region[visible] = z[visible]
