"""The things of the foundry «Ржавчина» (stage 16): their textures (for tools/gen_textures.py) and their block states, models
and item definitions (for tools/gen_models.py).

The walls and the floor of the zone (brick, sheet steel, cast iron) are surfaces of the Institute and are drawn with them
(tools/gen_env_textures.py, tools/env_models.py); here are the things a team uses and is hurt by:

    boiler        the firebox door of a boiler of the boiler house («Растопка» feeds it coal); lit, the fire shows
    cupola        the tap hole of the cupola furnace; lit, molten iron glows in it
    conveyor      a belt level with the floor; running, its ribs go by (an animated strip) and it carries whoever is on it
    mold_part     a heavy cast-iron flask of the mould, the crane's load («Форма»)
    crane_hook    the hook and chains over a hooked part
    steam_valve   a red wheel on a stub of the steam line; open, the wheel is turned and steam hides everybody in it
    embers        the burning trail of the Stoker's poker, dying down (age 0..2)
    slag          a crust of slag glowing in its cracks
    ladle         the pouring ladle; full, molten iron in it
    coal_heap     a heap of coal half a block high
    steam         a cloud of steam out of an open valve: see-through wisps that hide whoever is in them from every eye

Everything follows docs/ART.md: muted, nothing pure, one light per thing (the fire, the iron), readable in the dark by
what glows and in night vision by lightness. The blocks are those of dev.polnoch.foundry; their properties and values are
the Java ones.
"""

from __future__ import annotations

import numpy as np

from envlib import RGB, S, Rand, blend, blob, canvas, clear, finish, mottle, put, rect, scale, seed_of, shade_mask, speckle, tint_mask, unevenness

Json = dict
B = "polnoch:block/"
FACING_Y = {"north": 0, "east": 90, "south": 180, "west": 270}
FULL = [0, 0, 16, 16]

IRON: RGB = (70, 66, 62)
DARK: RGB = (34, 32, 30)
RUST: RGB = (104, 66, 44)
FIRE: RGB = (255, 148, 58)
FIRE_HOT: RGB = (255, 214, 132)
EMBER: RGB = (226, 92, 34)
MOLTEN: RGB = (255, 176, 76)
SAND: RGB = (150, 128, 92)
COAL: RGB = (30, 30, 32)
RED_PAINT: RGB = (150, 44, 36)

# The frames of the running belt: its ribs go by a pixel a frame, the strip loops every 4 frames (a rib every 4 px).
BELT_FRAMES = 4


def rivets(image: np.ndarray, every: int = 4, margin: int = 1) -> None:
    """A rivet head (a light pixel, its shadow under it) along each edge."""
    for i in range(margin, S - margin, every):
        for x, y in ((i, margin), (i, S - 1 - margin), (margin, i), (S - 1 - margin, i)):
            put(image, x, y, scale(IRON, 300))
            if y + 1 < S:
                put(image, x, y + 1, scale(IRON, 170))


# --- The fires -------------------------------------------------------------------------------------------------------

def boiler_shell() -> np.ndarray:
    """The riveted shell of a boiler, black with soot, rust where water ran (unfinished: the front draws on it)."""
    seed = seed_of("boiler_side")
    image = canvas(IRON)
    everywhere = np.ones((S, S), dtype=bool)
    unevenness(image, seed, 12, 4)
    ys, xs = np.mgrid[0:S, 0:S]
    shade_mask(image, (xs == 0) | (ys == 0), 160)
    shade_mask(image, (xs == S - 1) | (ys == S - 1), 140)
    rivets(image)
    mottle(image, seed + 1, 264, 226, 300, everywhere)
    speckle(image, seed + 2, [(RUST, 40), (DARK, 30)])
    return image


def draw_boiler_side() -> np.ndarray:
    return finish(boiler_shell())


def draw_boiler_front(lit: bool) -> np.ndarray:
    """
    The firebox door of a boiler: a heavy cast door on the shell, its hinges on the left, the latch on the right and a
    row of air slits at its foot; lit, the fire shows through the slits and round the warped edge of the door.
    """
    seed = seed_of("boiler_front")
    image = boiler_shell()
    rect(image, 3, 4, 13, 14, scale(IRON, 236))
    rect(image, 4, 5, 12, 13, scale(IRON, 260))
    mottle(image, seed + 1, 270, 226, 260, np.ones((S, S), dtype=bool), size=1)
    for y in (6, 11):
        rect(image, 2, y, 4, y + 1, DARK)
    rect(image, 11, 8, 14, 10, scale(IRON, 320))
    put(image, 13, 9, DARK)
    for x in (5, 7, 9):
        rect(image, x, 11, x + 1, 12, FIRE if lit else DARK)
    if lit:
        for x in range(4, 12):
            put(image, x, 12, blend(scale(IRON, 260), FIRE, 120))
            put(image, x, 4, blend(scale(IRON, 236), FIRE, 70))
        for y in range(5, 13):
            put(image, 12, y, blend(scale(IRON, 236), FIRE, 90))
        put(image, 6, 11, FIRE_HOT)
        put(image, 8, 11, FIRE_HOT)
    return finish(image)


def draw_cupola_side() -> np.ndarray:
    """The steel shell of the cupola, bands round it, the paint burnt off to rust."""
    seed = seed_of("cupola_side")
    image = canvas(scale(RUST, 220))
    unevenness(image, seed, 14, 4)
    ys = np.mgrid[0:S, 0:S][0]
    for band in (2, 9):
        shade_mask(image, (ys == band) | (ys == band + 1), 150)
        shade_mask(image, ys == band + 2, 180)
    mottle(image, seed + 1, 266, 224, 360, np.ones((S, S), dtype=bool))
    speckle(image, seed + 2, [(DARK, 50), (scale(RUST, 150), 40)])
    return finish(image)


def draw_cupola_front(lit: bool) -> np.ndarray:
    """The tap hole of the cupola: refractory brick round a round hole and the trough under it; lit, molten iron in it."""
    seed = seed_of("cupola_front")
    image = canvas((132, 112, 92))
    ys, xs = np.mgrid[0:S, 0:S]
    joint = (ys % 4 == 3) | (((xs + (ys // 4 % 2) * 4) % 8) == 7)
    tint_mask(image, joint, (86, 74, 64), 256)
    mottle(image, seed, 266, 226, 300, ~joint, size=1)
    soot = (ys < 9) & (np.abs(xs - 7.5) < 6)
    tint_mask(image, soot, DARK, 110)
    hole = (xs * 2 - 15) ** 2 + (ys * 2 - 13) ** 2 <= 5 * 5
    tint_mask(image, hole, MOLTEN if lit else DARK, 256)
    if lit:
        tint_mask(image, (xs * 2 - 15) ** 2 + (ys * 2 - 13) ** 2 <= 2 * 2, FIRE_HOT, 256)
        rim = ((xs * 2 - 15) ** 2 + (ys * 2 - 13) ** 2 <= 8 * 8) & ~hole
        tint_mask(image, rim, FIRE, 90)
    rect(image, 5, 10, 11, 12, scale(IRON, 220))
    rect(image, 6, 10, 10, 11, MOLTEN if lit else scale(IRON, 160))
    return finish(image)


# --- The belt --------------------------------------------------------------------------------------------------------

def belt(offset: int) -> np.ndarray:
    """The top of the belt: black rubber, a rib across every 4 px (moved `offset` px towards the north), steel rails."""
    seed = seed_of("belt")
    image = canvas((40, 40, 40))
    ys, xs = np.mgrid[0:S, 0:S]
    rails = (xs <= 1) | (xs >= S - 2)
    ribs = ((ys + offset) % 4 == 0) & ~rails
    shade_mask(image, ribs, 190)
    shade_mask(image, ((ys + offset) % 4 == 1) & ~rails, 300)
    mottle(image, seed, 262, 236, 140, ~rails, size=1)
    tint_mask(image, rails, (96, 96, 92), 256)
    shade_mask(image, xs == 1, 150)
    shade_mask(image, xs == S - 2, 150)
    for y in range(1, S, 4):
        put(image, 0, y, scale((96, 96, 92), 290))
        put(image, S - 1, y, scale((96, 96, 92), 290))
    return finish(image)


def draw_conveyor_top() -> np.ndarray:
    return belt(0)


def draw_conveyor_top_running() -> np.ndarray:
    """The belt going: BELT_FRAMES frames one under another (its .png.mcmeta animates them, a frame every 2 ticks)."""
    return np.concatenate([belt(frame) for frame in range(BELT_FRAMES)], axis=0)


def draw_conveyor_side() -> np.ndarray:
    """The steel frame of the belt, its rollers' ends in a row, oil and dust."""
    seed = seed_of("conveyor_side")
    image = canvas((78, 80, 76))
    ys, xs = np.mgrid[0:S, 0:S]
    shade_mask(image, ys <= 2, 220)
    for cx in (3, 8, 13):
        ring = (xs - cx) ** 2 + (ys - 6) ** 2 <= 4
        shade_mask(image, ring, 290)
        put(image, cx, 6, DARK)
    shade_mask(image, ys >= 10, 180)
    mottle(image, seed, 264, 228, 300, np.ones((S, S), dtype=bool), size=1)
    speckle(image, seed + 1, [(RUST, 40), (DARK, 40)])
    return finish(image)


# --- The mould and the crane -----------------------------------------------------------------------------------------

def draw_mold_part_side() -> np.ndarray:
    """A cast-iron flask: a frame with flanges top and bottom, a lifting lug in the middle, stencilled numbers."""
    seed = seed_of("mold_part_side")
    image = canvas((80, 78, 74))
    ys, xs = np.mgrid[0:S, 0:S]
    unevenness(image, seed, 12, 4)
    shade_mask(image, (ys <= 1) | (ys >= 12), 160)
    shade_mask(image, ys == 2, 290)
    rect(image, 6, 3, 10, 7, scale((80, 78, 74), 300))
    rect(image, 7, 4, 9, 6, DARK)
    mottle(image, seed + 1, 266, 226, 300, np.ones((S, S), dtype=bool), size=1)
    for x in (3, 4, 11, 12):
        put(image, x, 9, (176, 170, 150))
    speckle(image, seed + 2, [(RUST, 50)])
    image[13:, :, 3] = 0
    return finish(image)


def draw_mold_part_top() -> np.ndarray:
    """The top of the flask: the iron frame round rammed moulding sand with the imprint of the pattern in it."""
    seed = seed_of("mold_part_top")
    image = canvas(SAND)
    ys, xs = np.mgrid[0:S, 0:S]
    frame = (xs <= 2) | (xs >= 13) | (ys <= 2) | (ys >= 13)
    tint_mask(image, frame, (80, 78, 74), 256)
    mottle(image, seed, 266, 230, 400, ~frame, size=1)
    imprint = (np.abs(xs - 7.5) <= 2.5) & (ys >= 4) & (ys <= 11)
    shade_mask(image, imprint, 200)
    shade_mask(image, imprint & (ys == 4), 160)
    speckle(image, seed + 1, [(scale(SAND, 160), 40)], ~frame)
    return finish(image)


def draw_crane_hook() -> np.ndarray:
    """The hook and the chains it hangs on (a cross of two planes): links down the middle, the hook at the foot."""
    image = clear()
    for y in range(0, 10):
        x = 7 if y % 2 == 0 else 8
        put(image, x, y, (98, 96, 90))
        put(image, x + (1 if y % 2 == 0 else -1), y, (58, 56, 52))
    rect(image, 6, 10, 10, 11, (118, 116, 108))
    for x, y in ((9, 11), (10, 12), (10, 13), (9, 14), (8, 14), (7, 14), (6, 13)):
        put(image, x, y, (122, 120, 112))
    put(image, 6, 12, (90, 88, 82))
    return finish(image)


# --- Steam, fire on the floor, the ladle, coal ----------------------------------------------------------------------

def draw_steam_valve(open_: bool) -> np.ndarray:
    """The left half: the grey stub of the steam line; the right half: the red wheel (turned a little when open)."""
    image = clear()
    rect(image, 0, 4, 8, 12, (100, 102, 98))
    shade_mask(image, np.mgrid[0:S, 0:S][0] == 4, 300)
    shade_mask(image, np.mgrid[0:S, 0:S][0] == 11, 160)
    ys, xs = np.mgrid[0:S, 0:S]
    cx, cy = 11.5, 7.5
    d2 = (xs - cx) ** 2 + (ys - cy) ** 2
    rim = (d2 <= 3.9 ** 2) & (d2 >= 2.6 ** 2) & (xs >= 8)
    tint_mask(image, rim, RED_PAINT, 256)
    image[rim, 3] = 255
    spokes = ((xs == 11) | (xs == 12)) & (np.abs(ys - cy) <= 3.5) if not open_ else (np.abs((xs - cx) - (ys - cy)) <= 0.6) & (d2 <= 12)
    spokes2 = ((ys == 7) | (ys == 8)) & (np.abs(xs - cx) <= 3.5) & (xs >= 8) if not open_ else (np.abs((xs - cx) + (ys - cy)) <= 0.6) & (d2 <= 12) & (xs >= 8)
    both = (spokes | spokes2) & (xs >= 8)
    tint_mask(image, both, scale(RED_PAINT, 230), 256)
    image[both, 3] = 255
    put(image, 11, 7, (60, 58, 56))
    put(image, 12, 8, (60, 58, 56))
    return finish(image)


def draw_embers(age: int) -> np.ndarray:
    """Embers on the floor: glowing bits round a scorched smear; they dim and thin out with age."""
    seed = seed_of("embers", age)
    rand = Rand(seed)
    image = clear()
    ys, xs = np.mgrid[0:S, 0:S]
    smear = blob(rand, S, S, 8, 8, 6, 3, 3)
    tint_mask(image, smear, (40, 30, 26), 256)
    image[smear, 3] = 200 - 40 * age
    count = (22, 14, 8)[age]
    for _ in range(count):
        x, y = rand.between(2, 13), rand.between(5, 11)
        hot = FIRE_HOT if age == 0 and rand.below(3) == 0 else EMBER if age < 2 else scale(EMBER, 190)
        put(image, x, y, hot)
    return finish(image)


# The frames of steam: its wisps rise a pixel and a half a frame and loop every STEAM_FRAMES frames.
STEAM_FRAMES = 8
STEAM: RGB = (206, 210, 212)


def steam_field() -> np.ndarray:
    """The density of the steam over a tile twice as tall as it, wrapping: soft wisps of a few blobs, summed and softened."""
    seed = seed_of("steam")
    rand = Rand(seed)
    height = S * 2
    field = np.zeros((height, S), dtype=np.int32)
    for _ in range(14):
        cx, cy = rand.between(0, S - 1), rand.between(0, height - 1)
        rx, ry = rand.between(3, 6), rand.between(4, 9)
        weight = rand.between(30, 70)
        for oy in (-height, 0, height):
            for ox in (-S, 0, S):
                field += blob(rand, S, height, cx + ox, cy + oy, rx, ry, 2).astype(np.int32) * weight
    # A box blur three times: the wisps have no edges.
    for _ in range(3):
        field = (field + np.roll(field, 1, 0) + np.roll(field, -1, 0) + np.roll(field, 1, 1) + np.roll(field, -1, 1)) // 5
    return field


def draw_steam() -> np.ndarray:
    """Steam: white-grey wisps, see-through, drifting up — STEAM_FRAMES frames one under another (animated by its .mcmeta)."""
    field = steam_field()
    height = field.shape[0]
    frames = []
    for frame in range(STEAM_FRAMES):
        rows = (np.arange(S) + frame * height // STEAM_FRAMES) % height
        density = field[rows, :]
        image = canvas(STEAM)
        image[:, :, 3] = np.clip(48 + density * 90 // max(1, int(field.max())), 40, 150)
        unevenness(image, seed_of("steam", frame), 6, 2)
        frames.append(finish(image))
    return np.concatenate(frames, axis=0)


def draw_slag() -> np.ndarray:
    """A crust of slag, grey-black and glassy, glowing orange where it cracked."""
    seed = seed_of("slag")
    rand = Rand(seed)
    image = canvas((58, 52, 50))
    unevenness(image, seed, 18, 4)
    mottle(image, seed + 1, 280, 220, 400, np.ones((S, S), dtype=bool), size=1)
    for _ in range(4):
        x, y = rand.between(1, 14), rand.between(1, 14)
        for _step in range(rand.between(4, 8)):
            put(image, x, y, EMBER if rand.below(3) else FIRE_HOT)
            x = max(0, min(S - 1, x + rand.between(-1, 1)))
            y = max(0, min(S - 1, y + rand.between(0, 1)))
    return finish(image)


def draw_ladle_side() -> np.ndarray:
    """The ladle's steel shell lined with refractory, a band at the lip, the trunnion boss."""
    seed = seed_of("ladle_side")
    image = canvas((74, 70, 66))
    ys = np.mgrid[0:S, 0:S][0]
    unevenness(image, seed, 14, 4)
    shade_mask(image, ys <= 2, 280)
    shade_mask(image, ys == 3, 160)
    rect(image, 6, 6, 10, 10, (100, 96, 90))
    put(image, 7, 7, DARK)
    mottle(image, seed + 1, 266, 226, 320, np.ones((S, S), dtype=bool), size=1)
    speckle(image, seed + 2, [(RUST, 50)])
    image[13:, :, 3] = 0
    return finish(image)


def draw_ladle_top(full: bool) -> np.ndarray:
    """The ladle seen from above: the lip round the lining; full, molten iron with a skin of slag drifting on it."""
    seed = seed_of("ladle_top", full)
    image = canvas((74, 70, 66))
    ys, xs = np.mgrid[0:S, 0:S]
    inside = (xs >= 3) & (xs <= 12) & (ys >= 3) & (ys <= 12)
    tint_mask(image, inside, MOLTEN if full else (54, 46, 42), 256)
    if full:
        tint_mask(image, inside & ((xs + ys) % 5 == 0), FIRE_HOT, 200)
        skin = blob(Rand(seed), S, S, 9, 6, 2, 1, 2) & inside
        tint_mask(image, skin, (98, 70, 52), 220)
    else:
        mottle(image, seed, 270, 220, 400, inside, size=1)
    mottle(image, seed + 1, 266, 230, 200, ~inside, size=1)
    return finish(image)


def draw_coal_heap(top: bool) -> np.ndarray:
    """Lumps of coal: black, a few glinting faces; the side shows the slope of the heap."""
    seed = seed_of("coal_heap", top)
    image = canvas(COAL)
    mottle(image, seed, 300, 200, 600, np.ones((S, S), dtype=bool), size=2)
    speckle(image, seed + 1, [((86, 86, 92), 24), ((60, 60, 66), 40)])
    if not top:
        image[:8, :, 3] = 0
    return finish(image)


# --- The key items ---------------------------------------------------------------------------------------------------

def draw_coal_bucket() -> np.ndarray:
    """A dented iron bucket heaped with coal, its bail up."""
    image = clear()
    for x in range(4, 12):
        put(image, x, 2 if 5 <= x <= 10 else 3, (104, 102, 96))
    put(image, 3, 4, (104, 102, 96))
    put(image, 12, 4, (104, 102, 96))
    rect(image, 3, 6, 13, 8, COAL)
    for x, y in ((5, 5), (8, 5), (10, 6), (6, 6)):
        put(image, x, y, (70, 70, 76))
    for y in range(8, 14):
        inset = (y - 8) // 3
        rect(image, 3 + inset, y, 13 - inset, y + 1, (92, 90, 84))
        put(image, 3 + inset, y, (60, 58, 54))
        put(image, 12 - inset, y, (120, 118, 110))
    put(image, 7, 10, (66, 64, 60))
    put(image, 8, 11, (66, 64, 60))
    return finish(image)


def draw_cast_key() -> np.ndarray:
    """A crude key fresh from the sand: grey cast iron, a ring bow, a heavy bit; the flash of the mould still on it."""
    image = clear()
    iron, light, dark = (118, 114, 106), (150, 146, 136), (70, 68, 64)
    ys, xs = np.mgrid[0:S, 0:S]
    d2 = (xs - 4.5) ** 2 + (ys - 4.5) ** 2
    ring = (d2 <= 3.6 ** 2) & (d2 >= 1.8 ** 2)
    tint_mask(image, ring, iron, 256)
    image[ring, 3] = 255
    for i in range(7):
        put(image, 7 + i, 7 + i, iron)
        put(image, 7 + i, 8 + i, dark)
        put(image, 8 + i, 7 + i, light)
    for x, y in ((10, 12), (11, 13), (12, 11), (13, 12)):
        put(image, x, y, iron)
    put(image, 3, 2, light)
    put(image, 2, 4, light)
    return finish(image)


TEXTURES: list[tuple[str, object, int]] = [
    ("textures/block/boiler_side.png", draw_boiler_side, 8),
    ("textures/block/boiler_front.png", lambda: draw_boiler_front(False), 8),
    ("textures/block/boiler_front_lit.png", lambda: draw_boiler_front(True), 8),
    ("textures/block/cupola_side.png", draw_cupola_side, 8),
    ("textures/block/cupola_front.png", lambda: draw_cupola_front(False), 8),
    ("textures/block/cupola_front_lit.png", lambda: draw_cupola_front(True), 8),
    ("textures/block/conveyor_top.png", draw_conveyor_top, 8),
    ("textures/block/conveyor_top_running.png", draw_conveyor_top_running, 4),
    ("textures/block/conveyor_side.png", draw_conveyor_side, 8),
    ("textures/block/mold_part_side.png", draw_mold_part_side, 8),
    ("textures/block/mold_part_top.png", draw_mold_part_top, 8),
    ("textures/block/crane_hook.png", draw_crane_hook, 8),
    ("textures/block/steam_valve.png", lambda: draw_steam_valve(False), 8),
    ("textures/block/steam_valve_open.png", lambda: draw_steam_valve(True), 8),
    *[(f"textures/block/embers_{age}.png", (lambda a=age: draw_embers(a)), 8) for age in range(3)],
    ("textures/block/slag.png", draw_slag, 8),
    ("textures/block/steam.png", draw_steam, 4),
    ("textures/block/ladle_side.png", draw_ladle_side, 8),
    ("textures/block/ladle_top.png", lambda: draw_ladle_top(False), 8),
    ("textures/block/ladle_top_full.png", lambda: draw_ladle_top(True), 8),
    ("textures/block/coal_heap_top.png", lambda: draw_coal_heap(True), 8),
    ("textures/block/coal_heap_side.png", lambda: draw_coal_heap(False), 8),
    ("textures/item/coal_bucket.png", draw_coal_bucket, 8),
    ("textures/item/cast_key.png", draw_cast_key, 8),
    # A block model may only use the sprites of the blocks atlas: the task item of the key is drawn among the blocks too.
    ("textures/block/task_item_cast_key.png", draw_cast_key, 8),
]


# --- Models ------------------------------------------------------------------------------------------------------------

def box(x0: float, y0: float, z0: float, x1: float, y1: float, z1: float, spec: dict[str, tuple[str, list[float]]]) -> Json:
    return {"from": [x0, y0, z0], "to": [x1, y1, z1], "faces": {side: {"uv": uv, "texture": texture} for side, (texture, uv) in spec.items()}}


def front_cube(front: str, side: str) -> Json:
    """A whole block drawn facing north: its front one texture, the rest the shell."""
    return {"parent": "minecraft:block/cube", "textures": {"particle": side, "north": front, "south": side, "east": side, "west": side,
                                                          "up": side, "down": side}}


def facing_lit_blockstate(name: str, prop: str) -> Json:
    variants: Json = {}
    for facing, y in FACING_Y.items():
        for value in ("false", "true"):
            entry: Json = {"model": B + name + ("_" + ("lit" if prop == "lit" else prop) if value == "true" else "")}
            if y:
                entry["y"] = y
            variants[f"facing={facing},{prop}={value}"] = entry
    return {"variants": variants}


def conveyor(running: bool) -> Json:
    top = B + ("conveyor_top_running" if running else "conveyor_top")
    side = B + "conveyor_side"
    return {"parent": "minecraft:block/cube", "textures": {"particle": side, "up": top, "down": "polnoch:block/institute/ceiling_intact_0",
                                                          "north": side, "south": side, "east": side, "west": side}}


def mold_part() -> Json:
    s, t = "#side", "#top"
    side_uv = [1, 3, 15, 16]
    return {"textures": {"particle": B + "mold_part_side", "side": B + "mold_part_side", "top": B + "mold_part_top"},
            "elements": [box(1, 0, 1, 15, 13, 15, {"north": (s, side_uv), "south": (s, side_uv), "east": (s, side_uv), "west": (s, side_uv),
                                                   "up": (t, [1, 1, 15, 15]), "down": (t, [1, 1, 15, 15])})]}


def cross(texture: str) -> Json:
    return {"parent": "minecraft:block/cross", "textures": {"cross": texture, "particle": texture}}


def steam_valve(open_: bool) -> Json:
    """Drawn facing north (the wall to the south): the stub of the line out of the wall, the wheel in front of it."""
    t = "#valve"
    pipe_uv, wheel_uv = [0, 4, 8, 12], [8, 3.5, 16, 11.5]
    return {"ambientocclusion": False,
            "textures": {"particle": B + "steam_valve", "valve": B + ("steam_valve_open" if open_ else "steam_valve")},
            "elements": [
                box(6, 6, 12, 10, 10, 16, {"north": (t, pipe_uv), "east": (t, pipe_uv), "west": (t, pipe_uv), "up": (t, pipe_uv), "down": (t, pipe_uv)}),
                box(4, 4, 11, 12, 12, 12, {"north": (t, wheel_uv), "south": (t, wheel_uv)}),
            ]}


def flat(texture: str, height: float) -> Json:
    return {"ambientocclusion": False, "textures": {"particle": texture, "layer": texture},
            "elements": [{"from": [0, 0, 0], "to": [16, height, 16], "faces": {
                "up": {"uv": FULL, "texture": "#layer"},
                "down": {"uv": FULL, "texture": "#layer", "cullface": "down"}}}]}


def ladle(full: bool) -> Json:
    s, t = "#side", "#top"
    side_uv = [2, 3, 14, 16]
    return {"textures": {"particle": B + "ladle_side", "side": B + "ladle_side", "top": B + ("ladle_top_full" if full else "ladle_top")},
            "elements": [box(2, 0, 2, 14, 13, 14, {"north": (s, side_uv), "south": (s, side_uv), "east": (s, side_uv), "west": (s, side_uv),
                                                   "up": (t, [2, 2, 14, 14]), "down": (s, [2, 2, 14, 14])})]}


def coal_heap() -> Json:
    s, t = "#side", "#top"
    return {"textures": {"particle": B + "coal_heap_top", "side": B + "coal_heap_side", "top": B + "coal_heap_top"},
            "elements": [box(0, 0, 0, 16, 8, 16, {"north": (s, [0, 8, 16, 16]), "south": (s, [0, 8, 16, 16]), "east": (s, [0, 8, 16, 16]),
                                                  "west": (s, [0, 8, 16, 16]), "up": (t, FULL), "down": (t, FULL)})]}


def item_definition(model: str) -> Json:
    return {"model": {"type": "minecraft:model", "model": model}}


def files() -> dict[str, Json]:
    result: dict[str, Json] = {}
    for name in ("boiler", "cupola"):
        result[f"models/block/{name}.json"] = front_cube(B + f"{name}_front", B + f"{name}_side")
        result[f"models/block/{name}_lit.json"] = front_cube(B + f"{name}_front_lit", B + f"{name}_side")
        result[f"blockstates/{name}.json"] = facing_lit_blockstate(name, "lit")
        result[f"items/{name}.json"] = item_definition(B + f"{name}_lit")
    result["models/block/conveyor.json"] = conveyor(False)
    result["models/block/conveyor_running.json"] = conveyor(True)
    result["blockstates/conveyor.json"] = facing_lit_blockstate("conveyor", "running")
    result["items/conveyor.json"] = item_definition(B + "conveyor")
    result["textures/block/conveyor_top_running.png.mcmeta"] = {"animation": {"frametime": 2}}
    result["models/block/mold_part.json"] = mold_part()
    result["blockstates/mold_part.json"] = {"variants": {"": {"model": B + "mold_part"}}}
    result["items/mold_part.json"] = item_definition(B + "mold_part")
    result["models/block/crane_hook.json"] = cross(B + "crane_hook")
    result["blockstates/crane_hook.json"] = {"variants": {"": {"model": B + "crane_hook"}}}
    result["items/crane_hook.json"] = item_definition(B + "crane_hook")
    result["models/block/steam_valve.json"] = steam_valve(False)
    result["models/block/steam_valve_open.json"] = steam_valve(True)
    result["blockstates/steam_valve.json"] = facing_lit_blockstate("steam_valve", "open")
    result["items/steam_valve.json"] = item_definition(B + "steam_valve")
    for age in range(3):
        result[f"models/block/embers_{age}.json"] = flat(B + f"embers_{age}", 0.5)
    result["blockstates/embers.json"] = {"variants": {f"age={age}": {"model": B + f"embers_{age}"} for age in range(3)}}
    result["items/embers.json"] = item_definition(B + "embers_0")
    result["models/block/slag.json"] = flat(B + "slag", 2)
    result["blockstates/slag.json"] = {"variants": {"": {"model": B + "slag"}}}
    result["items/slag.json"] = item_definition(B + "slag")
    result["models/block/ladle.json"] = ladle(False)
    result["models/block/ladle_full.json"] = ladle(True)
    result["blockstates/ladle.json"] = facing_lit_blockstate("ladle", "full")
    result["items/ladle.json"] = item_definition(B + "ladle_full")
    # Steam: a cube of see-through wisps on every side; its own faces between two cells of steam are not culled, so a
    # cloud thickens with depth.
    result["models/block/steam.json"] = {"parent": "minecraft:block/block", "textures": {"particle": B + "steam", "all": B + "steam"},
                                         "elements": [box(0, 0, 0, 16, 16, 16, {face: ("#all", FULL) for face in ("north", "south", "east", "west", "up", "down")})]}
    result["blockstates/steam.json"] = {"variants": {"": {"model": B + "steam"}}}
    result["textures/block/steam.png.mcmeta"] = {"animation": {"frametime": 3, "interpolate": True}}
    result["models/block/coal_heap.json"] = coal_heap()
    result["blockstates/coal_heap.json"] = {"variants": {"": {"model": B + "coal_heap"}}}
    result["items/coal_heap.json"] = item_definition(B + "coal_heap")
    for item in ("coal_bucket", "cast_key"):
        result[f"items/{item}.json"] = item_definition(f"polnoch:item/{item}")
        result[f"models/item/{item}.json"] = {"parent": "minecraft:item/generated", "textures": {"layer0": f"polnoch:item/{item}"}}
    return result
