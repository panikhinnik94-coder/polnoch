"""Block states and models of the Institute's own blocks (stage 23), for tools/gen_models.py.

The textures are drawn by tools/gen_env_textures.py into textures/block/institute; the models go to
models/block/institute. A surface (a wall, a floor, a suspended ceiling) has VARIANTS models per state, and its block
state lists them all: the game picks one by the position of the block, so the same pattern does not repeat block
after block. Things on walls are drawn facing north (the wall behind them to the south) and turned by the block state
(north y0, east y90, south y180, west y270), as the rest of the mod's models.

The names of the blocks, their properties and values are those of dev.polnoch.institute (Java) and tools/maplib.py.
"""

from __future__ import annotations

from gen_env_textures import (FLOOR_MARKS, LINOLEUM, MAX_SIGN_BLOCKS, PAINT, POSTERS, ROOM_NUMBER_DEPARTMENTS, SIGNS, VARIANTS, WALL_MARKS, WEARS,
                              sign_blocks)

Json = dict
T = "polnoch:block/institute/"
M = "polnoch:block/institute/"
FACING_Y = {"north": 0, "east": 90, "south": 180, "west": 270}
FULL = [0, 0, 16, 16]

PAINTS = list(PAINT)
PARTS = ("low", "band", "high")
LAMP_KINDS = ("tube", "plafond", "panel", "alarm")
POWERS = ("bright", "normal", "soft", "dim", "faint")
FIXTURES = ("switch", "socket", "bell", "clock")
WINDOW_KINDS = ("painted", "boarded", "broken")
RUG_COLORS = ("red", "green", "gray")
CODE_COLORS = ("red", "green", "blue", "yellow")


def cube_all(texture: str) -> Json:
    return {"parent": "minecraft:block/cube_all", "textures": {"all": texture}}


def cube_bottom_top(top: str, bottom: str, side: str) -> Json:
    return {"parent": "minecraft:block/cube_bottom_top", "textures": {"top": top, "bottom": bottom, "side": side}}


def cube_faces(north: str, side: str, top: str, bottom: str | None = None) -> Json:
    """A full cube whose front (north) differs: drawn facing north, turned by the block state."""
    return {"parent": "minecraft:block/cube", "textures": {"particle": side, "north": north, "south": side, "east": side, "west": side,
                                                          "up": top, "down": bottom or side}}


def element(x0, y0, z0, x1, y1, z1, faces: dict[str, tuple[str, list[float]]], shade: bool = True) -> Json:
    result: Json = {"from": [x0, y0, z0], "to": [x1, y1, z1], "faces": {side: {"uv": uv, "texture": texture} for side, (texture, uv) in faces.items()}}
    if not shade:
        result["shade"] = False
    return result


def model(textures: dict[str, str], elements: list[Json], ambient: bool = True) -> Json:
    result: Json = {"textures": textures, "elements": elements}
    if not ambient:
        result["ambientocclusion"] = False
    return result


def variants_of(names: list[str], y: int = 0, extra_rotations: bool = False) -> list[Json]:
    entries = []
    for name in names:
        for turn in ((0, 180) if extra_rotations else (0,)):
            entry: Json = {"model": M + name}
            if (y + turn) % 360:
                entry["y"] = (y + turn) % 360
            entries.append(entry)
    return entries


def key(**props: str) -> str:
    return ",".join(f"{name}={value}" for name, value in sorted(props.items()))


def item(model_name: str) -> Json:
    return {"model": {"type": "minecraft:model", "model": M + model_name}}


# --- Surfaces --------------------------------------------------------------------------------------------------

def painted_wall(result: dict[str, Json]) -> None:
    variants: Json = {}
    for paint in PAINTS:
        for part in PARTS:
            for wear in WEARS:
                names = [f"whitewash_{wear}_{v}" if part == "high" else f"painted_{paint}_{part}_{wear}_{v}" for v in range(VARIANTS)]
                variants[key(paint=paint, part=part, wear=wear)] = variants_of(names)
    for wear in WEARS:
        for v in range(VARIANTS):
            result[f"models/block/institute/whitewash_{wear}_{v}.json"] = cube_all(T + f"whitewash_{wear}_{v}")
            for paint in PAINTS:
                for part in ("low", "band"):
                    name = f"painted_{paint}_{part}_{wear}_{v}"
                    result[f"models/block/institute/{name}.json"] = cube_all(T + name)
    result["blockstates/painted_wall.json"] = {"variants": variants}
    result["items/painted_wall.json"] = item("painted_green_low_intact_0")


def worn_cube(result: dict[str, Json], block: str, texture: str) -> None:
    """A wall of one material: tiles, plaster, concrete."""
    variants: Json = {}
    for wear in WEARS:
        names = [f"{texture}_{wear}_{v}" for v in range(VARIANTS)]
        variants[f"wear={wear}"] = variants_of(names)
        for name in names:
            result[f"models/block/institute/{name}.json"] = cube_all(T + name)
    result[f"blockstates/{block}.json"] = {"variants": variants}
    result[f"items/{block}.json"] = item(f"{texture}_intact_0")


def floor(result: dict[str, Json], block: str, texture: str, prefix: dict[str, str] | None = None, turn: bool = False) -> None:
    """
    A floor: its material on top, the whitewashed ceiling of the room below on the bottom (the same block is both),
    concrete at the sides (seen at stairwells and shafts). `prefix` — a property that changes the material (the colour
    of linoleum): value -> texture prefix. `turn` — the variants are also turned half round (patterns without edges).
    """
    variants: Json = {}
    choices = prefix.items() if prefix else [(None, texture)]
    for value, name_prefix in choices:
        for wear in WEARS:
            names = []
            for v in range(VARIANTS):
                name = f"{name_prefix}_{wear}_{v}"
                names.append(name)
                result[f"models/block/institute/{name}.json"] = cube_bottom_top(T + name, T + f"ceiling_{wear}_{v}", T + f"concrete_{wear}_{(v + 1) % VARIANTS}")
            props = {"wear": wear}
            if value is not None:
                props["color"] = value
            variants[key(**props)] = variants_of(names, extra_rotations=turn)
    result[f"blockstates/{block}.json"] = {"variants": variants}
    first = next(iter(choices))[1]
    result[f"items/{block}.json"] = item(f"{first}_intact_0")


def parquet(result: dict[str, Json]) -> None:
    """Stage 17: the parquet of the archive, and its boards that creak (the property `creaky`: the same drawing whatever the
    wear — a board that creaks has to be told at a glance)."""
    variants: Json = {}
    for wear in WEARS:
        names = []
        for v in range(VARIANTS):
            name = f"parquet_{wear}_{v}"
            names.append(name)
            result[f"models/block/institute/{name}.json"] = cube_bottom_top(T + name, T + f"ceiling_{wear}_{v}", T + f"concrete_{wear}_{(v + 1) % VARIANTS}")
        variants[key(creaky="false", wear=wear)] = variants_of(names)
        variants[key(creaky="true", wear=wear)] = variants_of([f"parquet_creaky_{v}" for v in range(VARIANTS)])
    for v in range(VARIANTS):
        result[f"models/block/institute/parquet_creaky_{v}.json"] = cube_bottom_top(T + f"parquet_creaky_{v}", T + f"ceiling_worn_{v}",
                                                                                   T + f"concrete_worn_{(v + 1) % VARIANTS}")
    result["blockstates/parquet.json"] = {"variants": variants}
    result["items/parquet.json"] = item("parquet_intact_0")


def ceiling_panel(result: dict[str, Json]) -> None:
    """The suspended ceiling: a plate one pixel thick at the top of the cell, seen from below."""
    variants: Json = {}
    for wear in WEARS:
        names = []
        for v in range(VARIANTS):
            name = f"ceiling_panel_{wear}_{v}"
            names.append(name)
            texture = "#panel"
            result[f"models/block/institute/{name}.json"] = model(
                {"particle": T + name, "panel": T + name, "back": T + "panel_back"},
                [element(0, 15, 0, 16, 16, 16, {
                    "down": (texture, FULL), "up": ("#back", FULL),
                    "north": (texture, [0, 0, 16, 1]), "south": (texture, [0, 0, 16, 1]),
                    "east": (texture, [0, 0, 16, 1]), "west": (texture, [0, 0, 16, 1])})])
        variants[f"wear={wear}"] = variants_of(names)
    result["blockstates/ceiling_panel.json"] = {"variants": variants}
    result["items/ceiling_panel.json"] = item("ceiling_panel_intact_0")


# --- Lamps ---------------------------------------------------------------------------------------------------------

def lamp_model(kind: str, lit: bool) -> Json:
    state = "on" if lit else "off"
    housing = T + "lamp_housing"
    if kind == "tube":
        # A fluorescent fixture under the ceiling, long along x: the tubes face down.
        return model({"particle": housing, "housing": housing, "tube": T + f"tube_{state}"}, [
            element(1, 13, 3, 15, 16, 13, {
                "down": ("#tube", [1, 3, 15, 13]), "up": ("#housing", [1, 3, 15, 13]),
                "north": ("#housing", [1, 0, 15, 3]), "south": ("#housing", [1, 0, 15, 3]),
                "east": ("#housing", [3, 0, 13, 3]), "west": ("#housing", [3, 0, 13, 3])}, shade=not lit)], ambient=not lit)
    if kind == "plafond":
        # A milk-glass dish on the ceiling.
        glass = T + f"plafond_{state}"
        return model({"particle": glass, "glass": glass, "side": T + f"plafond_side_{state}", "housing": housing}, [
            element(3, 13, 3, 13, 16, 13, {
                "down": ("#glass", [3, 3, 13, 13]), "up": ("#housing", [3, 3, 13, 13]),
                "north": ("#side", [3, 12, 13, 15]), "south": ("#side", [3, 12, 13, 15]),
                "east": ("#side", [3, 12, 13, 15]), "west": ("#side", [3, 12, 13, 15])}, shade=not lit)], ambient=not lit)
    if kind == "panel":
        # A lamp of the suspended ceiling, flush with its panels.
        panel = T + f"panel_lamp_{state}"
        return model({"particle": panel, "panel": panel, "back": T + "panel_back"}, [
            element(0, 15, 0, 16, 16, 16, {
                "down": ("#panel", FULL), "up": ("#back", FULL),
                "north": ("#panel", [0, 0, 16, 1]), "south": ("#panel", [0, 0, 16, 1]),
                "east": ("#panel", [0, 0, 16, 1]), "west": ("#panel", [0, 0, 16, 1])}, shade=not lit)], ambient=not lit)
    # The alarm lamp: red glass in a cage under the ceiling.
    glass = T + f"alarm_{state}"
    return model({"particle": glass, "glass": glass, "housing": housing}, [
        element(4, 12, 4, 12, 16, 12, {
            "down": ("#glass", [4, 4, 12, 12]), "up": ("#housing", [4, 4, 12, 12]),
            "north": ("#glass", [4, 4, 12, 8]), "south": ("#glass", [4, 4, 12, 8]),
            "east": ("#glass", [4, 4, 12, 8]), "west": ("#glass", [4, 4, 12, 8])}, shade=not lit)], ambient=not lit)


def lamps(result: dict[str, Json]) -> None:
    variants: Json = {}
    for kind in LAMP_KINDS:
        for lit in (False, True):
            result[f"models/block/institute/lamp_{kind}_{'on' if lit else 'off'}.json"] = lamp_model(kind, lit)
        for axis in ("x", "z"):
            for power in POWERS:
                for lit in ("false", "true"):
                    entry: Json = {"model": M + f"lamp_{kind}_{'on' if lit == 'true' else 'off'}"}
                    if axis == "z":
                        entry["y"] = 90
                    variants[key(kind=kind, axis=axis, power=power, lit=lit)] = entry
    result["blockstates/lamp.json"] = {"variants": variants}
    result["items/lamp.json"] = item("lamp_tube_on")
    signal: Json = {}
    for lit in (False, True):
        state = "on" if lit else "off"
        result[f"models/block/institute/signal_lamp_{state}.json"] = cube_all(T + f"signal_{state}")
        signal[f"lit={'true' if lit else 'false'}"] = {"model": M + f"signal_lamp_{state}"}
    result["blockstates/signal_lamp.json"] = {"variants": signal}
    result["items/signal_lamp.json"] = item("signal_lamp_on")


# --- Things on walls -----------------------------------------------------------------------------------------------

def facing_variants(model_name: str, **props: str) -> dict[str, Json]:
    variants: Json = {}
    for facing, y in FACING_Y.items():
        entry: Json = {"model": M + model_name}
        if y:
            entry["y"] = y
        variants[key(facing=facing, **props)] = entry
    return variants


def details(result: dict[str, Json]) -> None:
    front, side = T + "radiator_front", T + "radiator_side"
    result["models/block/institute/radiator.json"] = model({"particle": front, "front": front, "side": side}, [
        element(1, 2, 12, 15, 12, 15, {
            "north": ("#front", [1, 4, 15, 14]), "south": ("#side", [1, 4, 15, 14]), "up": ("#side", [1, 12, 15, 15]),
            "down": ("#side", [1, 12, 15, 15]), "east": ("#side", [12, 4, 15, 14]), "west": ("#side", [12, 4, 15, 14])}),
        element(2, 0, 13, 3, 2, 14, {s: ("#side", [0, 0, 1, 2]) for s in ("north", "south", "east", "west")}),
        element(13, 0, 13, 14, 2, 14, {s: ("#side", [0, 0, 1, 2]) for s in ("north", "south", "east", "west")}),
        element(13, 10, 15, 14, 11, 16, {s: ("#side", [0, 0, 1, 1]) for s in ("north", "south", "east", "west", "up", "down")}),
    ])
    result["blockstates/radiator.json"] = {"variants": facing_variants("radiator")}
    result["items/radiator.json"] = item("radiator")

    pipe = T + "pipe"
    pipe_faces = lambda: {"north": ("#pipe", [0, 4, 16, 6]), "south": ("#pipe", [0, 4, 16, 6]), "up": ("#pipe", [0, 3, 16, 5]),
                          "down": ("#pipe", [0, 7, 16, 9]), "east": ("#pipe", [4, 4, 6, 6]), "west": ("#pipe", [4, 4, 6, 6])}
    result["models/block/institute/pipes.json"] = model({"particle": pipe, "pipe": pipe, "bracket": T + "radiator_side"}, [
        element(0, 11, 12, 16, 13, 14, pipe_faces()),
        element(0, 7, 13, 16, 9, 15, pipe_faces()),
        element(7, 6, 14, 8, 14, 16, {s: ("#bracket", [0, 0, 1, 8]) for s in ("north", "south", "east", "west")}),
    ])
    result["blockstates/pipes.json"] = {"variants": facing_variants("pipes")}
    result["items/pipes.json"] = item("pipes")

    vent = T + "vent_grille"
    result["models/block/institute/vent_grille.json"] = model({"particle": vent, "vent": vent}, [
        element(3, 3, 15, 13, 10, 16, {"north": ("#vent", FULL), "up": ("#vent", [0, 0, 16, 1]), "down": ("#vent", [0, 15, 16, 16]),
                                        "east": ("#vent", [0, 0, 1, 16]), "west": ("#vent", [15, 0, 16, 16])})])
    result["blockstates/vent_grille.json"] = {"variants": facing_variants("vent_grille")}
    result["items/vent_grille.json"] = item("vent_grille")

    boxes = {"switch": (5, 4, 11, 12, 15.5), "socket": (5, 4, 11, 12, 15.5), "bell": (4, 4, 12, 12, 14), "clock": (1, 1, 15, 15, 15)}
    fixture_variants: Json = {}
    for kind, (x0, y0, x1, y1, z0) in boxes.items():
        texture = T + f"fixture_{kind}"
        uv = [x0, 16 - y1, x1, 16 - y0]
        result[f"models/block/institute/fixture_{kind}.json"] = model({"particle": texture, "f": texture}, [
            element(x0, y0, z0, x1, y1, 16, {"north": ("#f", uv), "up": ("#f", [x0, 16 - y1, x1, 17 - y1]), "down": ("#f", [x0, 15 - y0, x1, 16 - y0]),
                                             "east": ("#f", [x0, 16 - y1, x0 + 1, 16 - y0]), "west": ("#f", [x1 - 1, 16 - y1, x1, 16 - y0])})])
        fixture_variants.update(facing_variants(f"fixture_{kind}", kind=kind))
    result["blockstates/wall_fixture.json"] = {"variants": fixture_variants}
    result["items/wall_fixture.json"] = item("fixture_clock")

    window_variants: Json = {}
    for kind in WINDOW_KINDS:
        for part in ("lower", "upper"):
            name = f"window_{kind}_{part}"
            result[f"models/block/institute/{name}.json"] = {
                "parent": "minecraft:block/cube",
                "textures": {"particle": T + name, "north": T + name, "south": T + name, "east": T + name, "west": T + name,
                             "up": T + "whitewash_worn_0", "down": T + "whitewash_worn_1"}}
            window_variants[key(kind=kind, part=part)] = {"model": M + name}
    result["blockstates/window.json"] = {"variants": window_variants}
    result["items/window.json"] = item("window_painted_lower")

    plate_variants: Json = {}
    for color in CODE_COLORS:
        result[f"models/block/institute/code_plate_{color}.json"] = cube_all(T + f"code_plate_{color}")
        plate_variants[f"color={color}"] = {"model": M + f"code_plate_{color}"}
    result["blockstates/code_plate.json"] = {"variants": plate_variants}
    result["items/code_plate.json"] = item("code_plate_red")


# --- Marks, signs, posters -----------------------------------------------------------------------------------------

def marks(result: dict[str, Json]) -> None:
    floor_variants: Json = {}
    for mark in FLOOR_MARKS:
        names = []
        for v in range(2):
            name = f"floor_mark_{mark}_{v}"
            names.append(name)
            result[f"models/block/institute/{name}.json"] = model({"particle": T + name, "mark": T + name}, [
                element(0, 0.25, 0, 16, 0.25, 16, {"up": ("#mark", FULL)})])
        for facing, y in FACING_Y.items():
            floor_variants[key(mark=mark, facing=facing)] = variants_of(names, y)
    result["blockstates/floor_mark.json"] = {"variants": floor_variants}
    result["items/floor_mark.json"] = item("floor_mark_stain_0")

    wall_variants: Json = {}
    for mark in WALL_MARKS:
        names = []
        for v in range(2):
            name = f"wall_mark_{mark}_{v}"
            names.append(name)
            result[f"models/block/institute/{name}.json"] = model({"particle": T + name, "mark": T + name}, [
                element(0, 0, 15.75, 16, 16, 15.75, {"north": ("#mark", FULL)})])
        for facing, y in FACING_Y.items():
            wall_variants[key(mark=mark, facing=facing)] = variants_of(names, y)
    result["blockstates/wall_mark.json"] = {"variants": wall_variants}
    result["items/wall_mark.json"] = item("wall_mark_drip_0")


CLADDING = {"tile": "tiled", "plaster": "plaster", "concrete": "concrete", "padded": "padded"}
CLADDING_MARKS = ("damp", "drip", "crack")
# The side of the block a wall is on -> the turn of a model drawn with its wall to the south.
WALL_SIDE_Y = {"south": 0, "west": 90, "north": 180, "east": 270}


def cladding(result: dict[str, Json]) -> None:
    """
    Tiles, plaster or concrete over the inside of a room's walls: a plate half a pixel thick on each side of the block
    where a wall is (multipart: a block in a corner has two), with damp, rust or a crack drawn over it.
    """
    parts: list[Json] = []
    for material, texture in CLADDING.items():
        for wear in WEARS:
            names = []
            for v in range(VARIANTS):
                name = f"cladding_{material}_{wear}_{v}"
                names.append(name)
                face = T + f"{texture}_{wear}_{v}"
                result[f"models/block/institute/{name}.json"] = model({"particle": face, "face": face}, [
                    element(0, 0, 15.5, 16, 16, 16, {
                        "north": ("#face", FULL), "up": ("#face", [0, 0, 16, 0.5]), "down": ("#face", [0, 15.5, 16, 16]),
                        "east": ("#face", [0, 0, 0.5, 16]), "west": ("#face", [15.5, 0, 16, 16])})])
            for side, y in WALL_SIDE_Y.items():
                parts.append({"when": {side: "true", "material": material, "wear": wear}, "apply": variants_of(names, y)})
    for mark in CLADDING_MARKS:
        names = []
        for v in range(2):
            name = f"cladding_mark_{mark}_{v}"
            names.append(name)
            texture = T + f"wall_mark_{mark}_{v}"
            result[f"models/block/institute/{name}.json"] = model({"particle": texture, "mark": texture}, [
                element(0, 0, 15.25, 16, 16, 15.25, {"north": ("#mark", FULL)})])
        for side, y in WALL_SIDE_Y.items():
            parts.append({"when": {side: "true", "mark": mark}, "apply": variants_of(names, y)})
    result["blockstates/cladding.json"] = {"multipart": parts}
    result["items/cladding.json"] = item("cladding_tile_intact_0")


def room_numbers(result: dict[str, Json]) -> None:
    """
    v0.6.4: the number plate of a room (dev.polnoch.institute.RoomNumberBlock: facing, dept a–e, number 0–99, 0 a blank
    plate): multipart — the plate with the letter of the department, then its digits laid over it a hair in front, each a
    clear block with one glyph (the tens, the ones, or a digit alone in the middle).
    """
    parts: list[Json] = []
    for dept in ROOM_NUMBER_DEPARTMENTS:
        name = f"room_number_plate_{dept}"
        result[f"models/block/institute/{name}.json"] = model({"particle": T + name, "s": T + name}, [
            element(0, 4, 15, 16, 12, 16, {"north": ("#s", [0, 4, 16, 12]), "up": ("#s", [0, 4, 16, 5]), "down": ("#s", [0, 11, 16, 12]),
                                           "east": ("#s", [0, 4, 1, 12]), "west": ("#s", [15, 4, 16, 12])})])
        for facing, y in FACING_Y.items():
            parts.append({"when": {"facing": facing, "dept": dept}, "apply": {"model": M + name, "y": y}})
    glyphs: list[tuple[str, list[int]]] = []
    for digit in range(10):
        glyphs.append((f"room_number_ones_{digit}", [10 * tens + digit for tens in range(1, 10)]))
        if digit:
            glyphs.append((f"room_number_tens_{digit}", [10 * digit + ones for ones in range(10)]))
            glyphs.append((f"room_number_single_{digit}", [digit]))
    for name, numbers in glyphs:
        result[f"models/block/institute/{name}.json"] = model({"particle": T + name, "d": T + name}, [
            element(0, 4, 14.98, 16, 12, 14.98, {"north": ("#d", [0, 4, 16, 12])})], ambient=False)
        for facing, y in FACING_Y.items():
            parts.append({"when": {"facing": facing, "number": "|".join(str(n) for n in numbers)}, "apply": {"model": M + name, "y": y}})
    result["blockstates/room_number.json"] = {"multipart": parts}
    result["items/room_number.json"] = item("room_number_plate_b")


def signs(result: dict[str, Json]) -> None:
    """
    A sign: an enamel plate 8 px high on the wall; a long one is 2–5 blocks side by side (part 0 on the reader's left).
    Every part the block has (SignBlock.MAX_PARTS) is drawn: past the end of a short text it repeats the last block.
    """
    sign_variants: Json = {}
    for name, (text, _plate, _ink) in SIGNS.items():
        blocks = sign_blocks(text)
        for part in range(MAX_SIGN_BLOCKS):
            texture_part = min(part, blocks - 1)
            texture = T + f"sign_{name}_{texture_part}"
            model_name = f"sign_{name}_{texture_part}"
            result[f"models/block/institute/{model_name}.json"] = model({"particle": texture, "s": texture}, [
                element(0, 4, 15, 16, 12, 16, {"north": ("#s", [0, 4, 16, 12]), "up": ("#s", [0, 4, 16, 5]), "down": ("#s", [0, 11, 16, 12]),
                                               "east": ("#s", [0, 4, 1, 12]), "west": ("#s", [15, 4, 16, 12])})])
            sign_variants.update(facing_variants(model_name, text=name, part=str(part)))
    result["blockstates/sign.json"] = {"variants": sign_variants}
    result["items/sign.json"] = item("sign_exit_0")
    room_numbers(result)

    poster_variants: Json = {}
    for name in POSTERS:
        for part in range(4):
            texture = T + f"poster_{name}_{part}"
            model_name = f"poster_{name}_{part}"
            result[f"models/block/institute/{model_name}.json"] = model({"particle": texture, "p": texture}, [
                element(0, 0, 15.5, 16, 16, 15.5, {"north": ("#p", FULL)})])
            poster_variants.update(facing_variants(model_name, kind=name, part=str(part)))
    result["blockstates/poster.json"] = {"variants": poster_variants}
    result["items/poster.json"] = item("poster_quiet_0")


# --- Furniture -------------------------------------------------------------------------------------------------------

def fallen_gurney(result: dict[str, Json]) -> None:
    """An overturned gurney: the gurney's own model on its side (x 90), turned by its facing."""
    variants: Json = {}
    for facing, y in FACING_Y.items():
        entry: Json = {"model": "polnoch:block/gurney", "x": 90}
        if y:
            entry["y"] = y
        variants[f"facing={facing}"] = entry
    result["blockstates/fallen_gurney.json"] = {"variants": variants}
    result["items/fallen_gurney.json"] = {"model": {"type": "minecraft:model", "model": "polnoch:block/gurney"}}


def furniture(result: dict[str, Json]) -> None:
    top, side = T + "table_top", T + "table_side"
    legs = [element(x, 0, z, x + 2, 14, z + 2, {s: ("#side", [0, 2, 2, 16]) for s in ("north", "south", "east", "west")})
            for x, z in ((1, 1), (13, 1), (1, 13), (13, 13))]
    result["models/block/institute/table.json"] = model({"particle": top, "top": top, "side": side}, [
        element(0, 14, 0, 16, 16, 16, {"up": ("#top", FULL), "down": ("#side", FULL), "north": ("#side", [0, 0, 16, 2]),
                                       "south": ("#side", [0, 0, 16, 2]), "east": ("#side", [0, 0, 16, 2]), "west": ("#side", [0, 0, 16, 2])}),
        *legs,
        element(1, 4, 1, 15, 5, 15, {"up": ("#side", FULL), "down": ("#side", FULL)}),
    ])
    result["blockstates/table.json"] = {"variants": {"": {"model": M + "table"}}}
    result["items/table.json"] = item("table")

    for block in ("desk", "counter"):
        result[f"models/block/institute/{block}.json"] = cube_faces(T + f"{block}_front", T + f"{block}_side", T + f"{block}_top")
        result[f"blockstates/{block}.json"] = {"variants": facing_variants(block)}
        result[f"items/{block}.json"] = item(block)

    otop, oside = T + "operating_table_top", T + "operating_table_side"
    result["models/block/institute/operating_table.json"] = model({"particle": oside, "top": otop, "side": oside}, [
        element(0, 11, 0, 16, 16, 16, {"up": ("#top", FULL), "down": ("#side", FULL), **{s: ("#side", [0, 0, 16, 5]) for s in ("north", "south", "east", "west")}}),
        element(5, 0, 4, 11, 11, 12, {s: ("#side", [5, 5, 11, 16]) for s in ("north", "south", "east", "west")}),
        element(3, 0, 2, 13, 1, 14, {"up": ("#side", FULL), **{s: ("#side", [0, 15, 16, 16]) for s in ("north", "south", "east", "west")}}),
    ])
    result["blockstates/operating_table.json"] = {"variants": facing_variants("operating_table")}
    result["items/operating_table.json"] = item("operating_table")

    for block, texture in (("shelf", "shelf"), ("steel_cabinet", "cabinet")):
        variants: Json = {}
        for half in ("lower", "upper"):
            name = f"{block}_{half}"
            result[f"models/block/institute/{name}.json"] = cube_faces(T + f"{texture}_front_{half}", T + f"{texture}_side", T + f"{texture}_side")
            variants.update(facing_variants(name, half=half))
        result[f"blockstates/{block}.json"] = {"variants": variants}
        result[f"items/{block}.json"] = item(f"{block}_lower")

    screen_variants: Json = {}
    for half in ("lower", "upper"):
        texture = T + f"screen_{half}"
        name = f"screen_{half}"
        # A solid block (the wall of a niche): cloth across, the steel frame at the ends and on top.
        result[f"models/block/institute/{name}.json"] = {"parent": "minecraft:block/cube", "textures": {
            "particle": texture, "north": texture, "south": texture, "east": T + "cabinet_side", "west": T + "cabinet_side",
            "up": T + "cabinet_side", "down": T + "cabinet_side"}}
        screen_variants[key(axis="x", half=half)] = {"model": M + name}
        screen_variants[key(axis="z", half=half)] = {"model": M + name, "y": 90}
    result["blockstates/screen.json"] = {"variants": screen_variants}
    result["items/screen.json"] = item("screen_lower")

    # v0.6.5: curtains and sheets (polnoch:curtain) — cloth across the middle of the block along x (turned for z). The
    # lower half's cloth hangs from the top of the block to three sixteenths over the floor, the upper half's from its
    # rail (or line) down; parted, the cloth hangs gathered at both ends. The shapes are CurtainBlock's.
    steel = T + "cabinet_side"
    curtain_variants: Json = {}
    for cloth in ("curtain", "sheet"):
        gathered = T + f"curtain_{cloth}_gathered"
        for half in ("lower", "upper"):
            texture = T + f"curtain_{cloth}_{half}"
            y0, y1, uv = (3, 16, [0, 0, 16, 13]) if half == "lower" else (0, 15, [0, 1, 16, 16])
            rail = [element(0, 15, 7.5, 16, 16, 8.5, {s: ("#steel", [0, 0, 16, 1]) for s in ("north", "south", "east", "west", "up", "down")})] if half == "upper" else []
            name = f"curtain_{cloth}_{half}"
            result[f"models/block/institute/{name}.json"] = model({"particle": texture, "cloth": texture, "steel": steel}, [
                element(0, y0, 7.25, 16, y1, 8.75, {"north": ("#cloth", uv), "south": ("#cloth", uv), "east": ("#cloth", [0, uv[1], 1.5, uv[3]]),
                                                    "west": ("#cloth", [14.5, uv[1], 16, uv[3]]), "up": ("#cloth", [0, uv[1], 16, uv[1] + 1.5]),
                                                    "down": ("#cloth", [0, uv[3] - 1.5, 16, uv[3]])}),
                *rail,
            ], ambient=False)
            parted = f"curtain_{cloth}_{half}_parted"
            bunch = {s: ("#gathered", [0, 16 - (y1 - y0), 3, 16]) for s in ("north", "south", "east", "west")}
            ends = {"up": ("#gathered", [0, 0, 3, 3]), "down": ("#gathered", [0, 13, 3, 16])}
            result[f"models/block/institute/{parted}.json"] = model({"particle": gathered, "gathered": gathered, "steel": steel}, [
                element(0, y0, 6.5, 3, y1, 9.5, {**bunch, **ends}),
                element(13, y0, 6.5, 16, y1, 9.5, {**bunch, **ends}),
                *rail,
            ], ambient=False)
            for is_parted, model_name in (("false", name), ("true", parted)):
                curtain_variants[key(axis="x", cloth=cloth, half=half, parted=is_parted)] = {"model": M + model_name}
                curtain_variants[key(axis="z", cloth=cloth, half=half, parted=is_parted)] = {"model": M + model_name, "y": 90}
    result["blockstates/curtain.json"] = {"variants": curtain_variants}
    result["items/curtain.json"] = item("curtain_curtain_lower")

    btop, bside = T + "bench_top", T + "bench_side"
    result["models/block/institute/bench.json"] = model({"particle": btop, "top": btop, "side": bside}, [
        element(0, 6, 1, 16, 8, 15, {"up": ("#top", [0, 1, 16, 15]), "down": ("#side", [0, 1, 16, 15]),
                                     **{s: ("#side", [0, 8, 16, 10]) for s in ("north", "south", "east", "west")}}),
        element(1, 0, 2, 3, 6, 14, {s: ("#side", [0, 10, 2, 16]) for s in ("north", "south", "east", "west")}),
        element(13, 0, 2, 15, 6, 14, {s: ("#side", [0, 10, 2, 16]) for s in ("north", "south", "east", "west")}),
    ])
    result["blockstates/bench.json"] = {"variants": {"": {"model": M + "bench"}}}
    result["items/bench.json"] = item("bench")

    rug_variants: Json = {}
    for color in RUG_COLORS:
        texture = T + f"rug_{color}"
        result[f"models/block/institute/rug_{color}.json"] = {"parent": "minecraft:block/carpet", "textures": {"wool": texture, "particle": texture}}
        rug_variants[key(color=color, axis="x")] = {"model": M + f"rug_{color}", "y": 90}
        rug_variants[key(color=color, axis="z")] = {"model": M + f"rug_{color}"}
    result["blockstates/rug.json"] = {"variants": rug_variants}
    result["items/rug.json"] = item("rug_red")

    btex, bside2 = T + "bucket_top", T + "bucket_side"
    result["models/block/institute/bucket.json"] = model({"particle": bside2, "top": btex, "side": bside2, "handle": T + "radiator_side"}, [
        element(5, 0, 5, 11, 7, 11, {"up": ("#top", [5, 5, 11, 11]), "down": ("#side", [5, 5, 11, 11]),
                                     **{s: ("#side", [5, 0, 11, 7]) for s in ("north", "south", "east", "west")}}),
        element(7.5, 5, 7.5, 8.5, 16, 8.5, {s: ("#handle", [0, 0, 1, 11]) for s in ("north", "south", "east", "west", "up")}),
    ])
    result["blockstates/bucket.json"] = {"variants": {"": {"model": M + "bucket"}}}
    result["items/bucket.json"] = item("bucket")

    result["models/block/institute/drum.json"] = cube_bottom_top(T + "drum_top", T + "drum_top", T + "drum_side")
    result["blockstates/drum.json"] = {"variants": {"": {"model": M + "drum"}}}
    result["items/drum.json"] = item("drum")

    bars_variants: Json = {}
    for paint in ("steel", "red"):
        name = "bars" if paint == "steel" else f"bars_{paint}"
        bars = T + name
        result[f"models/block/institute/{name}.json"] = model({"particle": bars, "b": bars}, [
            element(0, 0, 7, 16, 16, 9, {"north": ("#b", FULL), "south": ("#b", FULL), "east": ("#b", [7, 0, 9, 16]), "west": ("#b", [7, 0, 9, 16]),
                                         "up": ("#b", [0, 7, 16, 9]), "down": ("#b", [0, 7, 16, 9])})])
        bars_variants[key(axis="x", paint=paint)] = {"model": M + name}
        bars_variants[key(axis="z", paint=paint)] = {"model": M + name, "y": 90}
    result["blockstates/bars.json"] = {"variants": bars_variants}
    result["items/bars.json"] = item("bars")

    # The steps: terrazzo with a steel nosing (stage 23); v0.6.4 the steel of the fire stairs and the concrete of the
    # service stairs.
    for block in ("step", "steel_step", "concrete_step"):
        stop, sside = T + f"{block}_top", T + f"{block}_side"
        result[f"models/block/institute/{block}_bottom.json"] = {"parent": "minecraft:block/slab", "textures": {"top": stop, "bottom": sside, "side": sside}}
        result[f"models/block/institute/{block}_top.json"] = {"parent": "minecraft:block/slab_top", "textures": {"top": stop, "bottom": sside, "side": sside}}
        result[f"models/block/institute/{block}_double.json"] = cube_bottom_top(stop, sside, sside)
        result[f"blockstates/{block}.json"] = {"variants": {"type=bottom": {"model": M + f"{block}_bottom"}, "type=top": {"model": M + f"{block}_top"},
                                                          "type=double": {"model": M + f"{block}_double"}}}
        result[f"items/{block}.json"] = item(f"{block}_bottom")


def files() -> dict[str, Json]:
    result: dict[str, Json] = {}
    painted_wall(result)
    worn_cube(result, "tiled_wall", "tiled")
    worn_cube(result, "plaster_wall", "plaster")
    worn_cube(result, "concrete_wall", "concrete")
    # Stage 16: the walls and the floor of the foundry (the zone set rust).
    worn_cube(result, "brick_wall", "brick")
    worn_cube(result, "sheet_wall", "sheet")
    floor(result, "cast_iron_floor", "cast_iron")
    # Stage 17: the walls and the floor of the archive (the zone set silence).
    worn_cube(result, "oak_panel", "oak")
    worn_cube(result, "vault_wall", "vault")
    parquet(result)
    floor(result, "linoleum", "linoleum", {color: f"linoleum_{color}" for color in LINOLEUM}, turn=True)
    floor(result, "floor_tile", "floor_tile")
    floor(result, "terrazzo", "terrazzo")
    floor(result, "concrete_floor", "concrete_floor", turn=True)
    floor(result, "steel_floor", "steel_floor")
    ceiling_panel(result)
    lamps(result)
    details(result)
    marks(result)
    cladding(result)
    signs(result)
    fallen_gurney(result)
    furniture(result)
    return result
