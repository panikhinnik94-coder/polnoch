#!/usr/bin/env python3
"""Generates the mod's textures and a preview sheet.

    python tools/gen_textures.py            write textures into src/main/resources and the preview
    python tools/gen_textures.py --check    fail if a committed texture differs from what the code draws
    python tools/gen_textures.py --preview-only

Rules (docs/CONVENTIONS.md): every texture is drawn here and committed together with this script;
editing a PNG by hand without changing the generator is not allowed. The drawing uses integer math
only, so the pixels are identical on every machine; --check compares pixels, not PNG bytes.

The preview (build/previews/textures.png) shows each texture enlarged with nearest-neighbour
scaling, plus the icon at the size Mod Menu and Modrinth App use; CI uploads it as an artifact.
"""

from __future__ import annotations

import argparse
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Callable

import numpy as np
from PIL import Image, ImageDraw, ImageFont

sys.path.insert(0, str(Path(__file__).resolve().parent))
from polnoch_tools import ASSETS, BUILD, ROOT, annotate  # noqa: E402
import archive_art  # noqa: E402
import foundry_art  # noqa: E402

RGBA = tuple[int, int, int, int]


def hex_color(value: str, alpha: int = 255) -> RGBA:
    value = value.lstrip("#")
    return int(value[0:2], 16), int(value[2:4], 16), int(value[4:6], 16), alpha


TRANSPARENT: RGBA = (0, 0, 0, 0)


@dataclass(frozen=True)
class Texture:
    path: str  # relative to assets/polnoch
    draw: Callable[[], np.ndarray]  # returns an (h, w, 4) uint8 array
    preview_scale: int


# --- Drawing helpers (integer math only) ---------------------------------------------------------

def canvas(width: int, height: int, color: RGBA = TRANSPARENT) -> np.ndarray:
    image = np.zeros((height, width, 4), dtype=np.uint8)
    image[:, :] = color
    return image


def put(image: np.ndarray, x: int, y: int, color: RGBA) -> None:
    if 0 <= y < image.shape[0] and 0 <= x < image.shape[1]:
        image[y, x] = color


def rounded_mask(width: int, height: int, x0: int, y0: int, x1: int, y1: int, radius: int) -> np.ndarray:
    """Boolean mask of a rounded rectangle with inclusive corners (x0, y0)-(x1, y1)."""
    ys, xs = np.mgrid[0:height, 0:width]
    inside = (xs >= x0) & (xs <= x1) & (ys >= y0) & (ys <= y1)
    for cx, cy in ((x0 + radius, y0 + radius), (x1 - radius, y0 + radius), (x0 + radius, y1 - radius), (x1 - radius, y1 - radius)):
        corner = ((xs < x0 + radius) if cx == x0 + radius else (xs > x1 - radius)) & \
                 ((ys < y0 + radius) if cy == y0 + radius else (ys > y1 - radius))
        outside = (xs - cx) ** 2 + (ys - cy) ** 2 > radius * radius
        inside &= ~(corner & outside)
    return inside


def box_blur(values: np.ndarray, radius: int) -> np.ndarray:
    """Integer box blur (same size, zero padding)."""
    padded = np.pad(values.astype(np.int64), radius)
    size = 2 * radius + 1
    total = np.zeros_like(values, dtype=np.int64)
    for dy in range(size):
        for dx in range(size):
            total += padded[dy:dy + values.shape[0], dx:dx + values.shape[1]]
    return total // (size * size)


# --- Debug marker: a paper tag on a twine (16x16) ------------------------------------------------

def draw_debug_marker() -> np.ndarray:
    outline = hex_color("#2b241c")
    paper = hex_color("#e2d7b8")
    light = hex_color("#f4eedb")
    shade = hex_color("#bcae88")
    red = hex_color("#b3261e")
    red_dark = hex_color("#7a1712")
    ink = hex_color("#4a4034")
    twine = hex_color("#8f7b55")
    twine_dark = hex_color("#5e4f33")

    image = canvas(16, 16)
    left, right, top, bottom = 3, 12, 3, 14

    # Tag body: a rectangle with chamfered top corners.
    for y in range(top, bottom + 1):
        inset = max(0, top + 2 - y)
        for x in range(left + inset, right - inset + 1):
            edge = x in (left + inset, right - inset) or y in (top, bottom)
            put(image, x, y, outline if edge else paper)

    # Light left edge and shaded right/bottom edges inside the outline.
    for y in range(top + 1, bottom):
        inset = max(0, top + 2 - y)
        put(image, left + inset + 1, y, light)
        put(image, right - inset - 1, y, shade)
    for x in range(left + 1, right):
        put(image, x, bottom - 1, shade)

    # Punched hole with a metal ring.
    for x, y in ((7, 5), (8, 5), (7, 6), (8, 6)):
        put(image, x, y, outline)

    # Twine through the hole up to the corner.
    for x, y in ((9, 4), (10, 3), (11, 2), (12, 1), (13, 0)):
        put(image, x, y, twine)
    for x, y in ((9, 5), (10, 4), (11, 3), (12, 2), (13, 1)):
        put(image, x, y, twine_dark)

    # Red stripe across the tag.
    for x in range(left + 1, right):
        put(image, x, 9, red)
        put(image, x, 10, red_dark)

    # "Handwritten" inventory number.
    for x in (5, 6, 8, 9, 10):
        put(image, x, 12, ink)

    return image


# --- v0.5.1: the marks of the things the tasks want --------------------------------------------------
#
# The playtest of v0.5.0: the things a task wants did not stand out of the clutter, the doors the way goes through looked
# like any other. The Institute marks them the way it marks evidence and the doors of its regime: red stencil paint, a
# paper tag on a string, a yellow band over a door with a card reader, a red cross over a sealed one.

def stencil_worn(x: int, y: int, seed: int) -> int:
    """How much paint a stencil pixel kept: 255, or less where it wore off (a fixed hash of the pixel)."""
    h = (x * 73 + y * 151 + seed * 199) % 23
    return 120 if h == 0 else 185 if h in (5, 11) else 255


def draw_task_mark() -> np.ndarray:
    """A frame of red stencil paint (the item lies inside it): two pixels thick at the corners, bridges of the stencil
    in the middle of each side, worn in places."""
    red = (179, 38, 30)
    image = canvas(16, 16)
    for y in range(16):
        for x in range(16):
            ring = x in (1, 14) or y in (1, 14)
            corner = (x <= 3 or x >= 12) and (y <= 3 or y >= 12) and (x in (1, 2, 13, 14) or y in (1, 2, 13, 14))
            bridge = (x in (7, 8) and y in (1, 14)) or (y in (7, 8) and x in (1, 14))
            if (ring or corner) and not bridge and 1 <= x <= 14 and 1 <= y <= 14:
                put(image, x, y, (*red, stencil_worn(x, y, 1) * 230 // 255))
    return image


def draw_task_tag() -> np.ndarray:
    """The paper tag on a string («бирка») a task's thing wears: the same tag as the debug marker's."""
    return draw_debug_marker()


def draw_door_stencil_keycard() -> np.ndarray:
    """A band of yellow paint across the door at the height of the eyes, a card stencilled on it in black: a card reader
    is on this door."""
    yellow = (214, 166, 31)
    black = (24, 22, 20)
    image = canvas(16, 16)
    for y in range(5, 11):
        for x in range(1, 15):
            put(image, x, y, (*yellow, stencil_worn(x, y, 2) * 235 // 255))
    # The card: an outline with a stripe, the stencil's bridges at its corners.
    for x in range(5, 11):
        for y in (6, 9):
            if x not in (5, 10):
                put(image, x, y, (*black, 240))
    for y in (7, 8):
        put(image, 5, y, (*black, 240))
        put(image, 10, y, (*black, 240))
    for x in range(6, 10):
        put(image, x, 7, (*black, 200))
    return image


def draw_door_stencil_sealed() -> np.ndarray:
    """A red stencilled cross over a sealed door: the script opens it, nobody else."""
    red = (186, 34, 26)
    image = canvas(16, 16)
    for i in range(2, 14):
        if i in (7, 8):
            continue  # the bridge of the stencil in the middle
        for x, y in ((i, i), (i + 1, i), (15 - i, i), (14 - i, i)):
            if 1 <= x <= 14:
                put(image, x, y, (*red, stencil_worn(x, y, 3) * 235 // 255))
    return image


# --- Fuse: a ceramic cartridge fuse with brass caps, lying diagonally (16x16) --------------------

def draw_fuse() -> np.ndarray:
    outline = hex_color("#231d16")
    ceramic = hex_color("#e7dfcc")
    ceramic_light = hex_color("#f8f3e6")
    ceramic_shade = hex_color("#b9ad93")
    brass = hex_color("#c9a24a")
    brass_light = hex_color("#f0d58a")
    brass_shade = hex_color("#8a6a26")
    pin = hex_color("#6f6a63")
    red = hex_color("#b3261e")

    image = canvas(16, 16)
    ys, xs = np.mgrid[0:16, 0:16]
    along = xs + (15 - ys)  # 0 at the bottom left, 30 at the top right
    across = xs - (15 - ys)  # 0 on the diagonal

    body = (np.abs(across) <= 2) & (along >= 7) & (along <= 23)
    pins = (np.abs(across) <= 0) & (((along >= 4) & (along <= 6)) | ((along >= 24) & (along <= 26)))
    shape = body | pins

    grown = shape.copy()
    for dy in (-1, 0, 1):
        for dx in (-1, 0, 1):
            grown |= np.roll(np.roll(shape, dy, axis=0), dx, axis=1)
    image[grown & ~shape] = outline

    caps = body & ((along <= 9) | (along >= 21))
    ceramic_part = body & ~caps
    image[ceramic_part] = ceramic
    image[ceramic_part & (across == -2)] = ceramic_light
    image[ceramic_part & (across == 2)] = ceramic_shade
    image[ceramic_part & (along >= 14) & (along <= 16)] = red
    image[caps] = brass
    image[caps & (across == -2)] = brass_light
    image[caps & (across >= 1)] = brass_shade
    image[pins] = pin
    return image


# --- Institute door: pale green paint over wood, a kick plate, a wired-glass window (16x16 x2) ------

DOOR_PAINT = "#8fa58f"
DOOR_PAINT_LIGHT = "#a9bea7"
DOOR_PAINT_DARK = "#6f866f"
DOOR_EDGE = "#566b57"


def door_base() -> np.ndarray:
    """The painted face shared by both halves: paint, a darker edge on the hinge and handle sides, scuffs."""
    image = canvas(16, 16, hex_color(DOOR_PAINT))
    for y in range(16):
        put(image, 0, y, hex_color(DOOR_EDGE))
        put(image, 15, y, hex_color(DOOR_EDGE))
        put(image, 1, y, hex_color(DOOR_PAINT_DARK))
        put(image, 14, y, hex_color(DOOR_PAINT_DARK))
    return image


def bevel(image: np.ndarray, x0: int, y0: int, x1: int, y1: int, fill: str, light: str, dark: str) -> None:
    """A recessed panel: dark top and left inner edges (in shadow), light bottom and right edges."""
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            color = fill
            if y == y0 or x == x0:
                color = dark
            elif y == y1 or x == x1:
                color = light
            put(image, x, y, hex_color(color))


def draw_door_bottom() -> np.ndarray:
    image = door_base()
    # A recessed panel and a scuffed steel kick plate at the floor.
    bevel(image, 3, 4, 12, 11, "#879d87", DOOR_PAINT_LIGHT, DOOR_PAINT_DARK)
    for x in range(2, 14):
        put(image, x, 13, hex_color("#9a9d9f"))
        put(image, x, 14, hex_color("#83878a"))
        put(image, x, 15, hex_color("#5e6265"))
    for x, y in ((4, 14), (9, 13), (11, 14)):
        put(image, x, y, hex_color("#b7babc"))
    # Lever handle and keyhole on the handle side (the right edge of the texture), at the top of the lower half.
    for x in range(10, 14):
        put(image, x, 1, hex_color("#2f3133"))
    put(image, 13, 0, hex_color("#2f3133"))
    put(image, 13, 2, hex_color("#4a4d50"))
    put(image, 13, 3, hex_color("#1b1c1d"))
    for x in range(10, 13):
        put(image, x, 2, hex_color("#6b6e71"))
    # Paint wear: a few lighter and darker spots.
    for x, y in ((5, 2), (8, 12), (2, 7), (12, 3)):
        put(image, x, y, hex_color(DOOR_PAINT_LIGHT))
    for x, y in ((6, 6), (10, 9), (3, 12)):
        put(image, x, y, hex_color(DOOR_PAINT_DARK))
    return image


def draw_door_top() -> np.ndarray:
    image = door_base()
    # Wired glass in a frame: dark glass, a wire grid and a pale reflection.
    for y in range(2, 11):
        for x in range(3, 13):
            frame = y in (2, 10) or x in (3, 12)
            put(image, x, y, hex_color("#4f644f" if frame else "#2e3b40"))
    for y in range(3, 10):
        for x in range(4, 12):
            if (x - 4) % 3 == 1 or (y - 3) % 3 == 1:
                put(image, x, y, hex_color("#46555b"))
    for x, y in ((5, 8), (6, 7), (7, 6), (8, 5), (9, 4)):
        put(image, x, y, hex_color("#7d9299"))
    # The room plate under the window: white enamel with a dark number.
    for x in range(5, 11):
        put(image, x, 12, hex_color("#e8e6dc"))
        put(image, x, 13, hex_color("#d2d0c6"))
    for x in (6, 8, 9):
        put(image, x, 12, hex_color("#2b2b2b"))
    put(image, 7, 13, hex_color("#2b2b2b"))
    for x, y in ((2, 13), (13, 5)):
        put(image, x, y, hex_color(DOOR_PAINT_LIGHT))
    return image


# --- Card reader on a locked door: a dark box with a slot and a red lamp (16x16) ------------------

def draw_card_reader() -> np.ndarray:
    image = canvas(16, 16, hex_color("#3b3f44"))
    for y in range(1, 15):
        for x in range(1, 15):
            put(image, x, y, hex_color("#23272b"))
    for x in range(1, 15):
        put(image, x, 1, hex_color("#4c5157"))
    for x in range(3, 13):
        put(image, x, 8, hex_color("#060708"))
        put(image, x, 9, hex_color("#14171a"))
    for x, y in ((11, 3), (12, 3), (11, 4), (12, 4)):
        put(image, x, y, hex_color("#ff3b2f"))
    put(image, 11, 3, hex_color("#ffb3a8"))
    for x, y in ((10, 3), (13, 4), (11, 5), (12, 2)):
        put(image, x, y, hex_color("#6e2a26"))
    for x in range(3, 8):
        put(image, x, 4, hex_color("#5b6066"))
    for x in range(3, 6):
        put(image, x, 12, hex_color("#5b6066"))
    return image


# --- Seal over a door: a riveted steel plate with a hazard band (16x16) ---------------------------

def draw_door_seal() -> np.ndarray:
    image = canvas(16, 16, hex_color("#7d8387"))
    for y in range(16):
        for x in range(16):
            if x in (0, 15) or y in (0, 15):
                put(image, x, y, hex_color("#555a5e"))
            elif (x * 7 + y * 3) % 11 == 0:
                put(image, x, y, hex_color("#868c90"))
    for y in range(6, 10):
        for x in range(1, 15):
            stripe = ((x + y) // 2) % 2 == 0
            put(image, x, y, hex_color("#d9b52b" if stripe else "#1f1f1f"))
    for x, y in ((2, 2), (13, 2), (2, 13), (13, 13)):
        put(image, x, y, hex_color("#3d4245"))
        put(image, x - 1, y - 1, hex_color("#a7adb1"))
    return image


# --- Door item: a small green door with a window (16x16) ------------------------------------------

def draw_door_item() -> np.ndarray:
    image = canvas(16, 16)
    outline = hex_color("#2b3a2c")
    for y in range(0, 16):
        for x in range(3, 13):
            edge = x in (3, 12) or y in (0, 15)
            put(image, x, y, outline if edge else hex_color(DOOR_PAINT))
    for y in range(1, 15):
        put(image, 4, y, hex_color(DOOR_PAINT_LIGHT))
        put(image, 11, y, hex_color(DOOR_PAINT_DARK))
    for y in range(2, 7):
        for x in range(5, 11):
            frame = y in (2, 6) or x in (5, 10)
            put(image, x, y, hex_color("#4f644f" if frame else "#2e3b40"))
    put(image, 7, 4, hex_color("#7d9299"))
    put(image, 8, 3, hex_color("#7d9299"))
    for x in range(8, 11):
        put(image, x, 9, hex_color("#2f3133"))
    put(image, 10, 10, hex_color("#1b1c1d"))
    for y in range(12, 15):
        for x in range(4, 12):
            put(image, x, y, hex_color("#8d9093" if y < 14 else "#6a6e71"))
    return image


# --- Keycard: a white plastic pass with a red stripe and a chip (16x16) ---------------------------

def draw_keycard() -> np.ndarray:
    image = canvas(16, 16)
    outline = hex_color("#2a2622")
    left, right, top, bottom = 1, 14, 4, 12
    for y in range(top, bottom + 1):
        for x in range(left, right + 1):
            corner = (x in (left, right)) and (y in (top, bottom))
            if corner:
                continue
            edge = x in (left, right) or y in (top, bottom)
            put(image, x, y, outline if edge else hex_color("#ece8dd"))
    for x in range(left + 1, right):
        put(image, x, top + 1, hex_color("#b3261e"))
        put(image, x, top + 2, hex_color("#8f1c16"))
    for y in range(top + 4, top + 7):
        for x in range(3, 6):
            put(image, x, y, hex_color("#c9a24a" if (x + y) % 2 == 0 else "#a8852f"))
    for x in range(7, 13):
        put(image, x, top + 4, hex_color("#5a554e"))
    for x in range(7, 11):
        put(image, x, top + 6, hex_color("#8a847a"))
    for x in range(left + 1, right):
        put(image, x, bottom - 1, hex_color("#cfcabd"))
    return image


# --- Mod icon: a CRT monitor showing 00:00 (128x128) ---------------------------------------------

DIGIT_ZERO = [
    ".##.",
    "#..#",
    "#..#",
    "#..#",
    "#..#",
    "#..#",
    ".##.",
]
COLON = [".", ".", "#", ".", "#", ".", "."]


def draw_icon() -> np.ndarray:
    size = 128
    image = canvas(size, size)
    ys, xs = np.mgrid[0:size, 0:size]

    # Plastic case with a lighter top edge.
    case = rounded_mask(size, size, 4, 4, 123, 123, 18)
    case_color = np.array(hex_color("#2d2822"), dtype=np.int64)
    shade = np.clip(40 - (ys - 4) // 3, 0, 40)[..., None]
    rgb = np.clip(case_color[:3] + shade - 20, 0, 255)
    image[case, :3] = rgb[case]
    image[case, 3] = 255
    edge = case & ~rounded_mask(size, size, 6, 6, 121, 121, 16)
    image[edge, :3] = hex_color("#15120f")[:3]

    # Screen: dark phosphor with a vignette.
    sx0, sy0, sx1, sy1 = 14, 14, 113, 93
    screen = rounded_mask(size, size, sx0, sy0, sx1, sy1, 12)
    bezel = rounded_mask(size, size, sx0 - 3, sy0 - 3, sx1 + 3, sy1 + 3, 14) & ~screen
    image[bezel, :3] = hex_color("#0d0b09")[:3]
    cx, cy = (sx0 + sx1) // 2, (sy0 + sy1) // 2
    distance = ((xs - cx) * 3) ** 2 + ((ys - cy) * 4) ** 2  # elliptical
    vignette = np.clip(256 - distance // 120, 90, 256)
    base = np.array(hex_color("#123526")[:3], dtype=np.int64)
    screen_rgb = (base[None, None, :] * vignette[..., None]) // 256

    # Glowing digits "00:00".
    scale = 4
    glyphs = [DIGIT_ZERO, DIGIT_ZERO, COLON, DIGIT_ZERO, DIGIT_ZERO]
    units = sum(len(g[0]) for g in glyphs) + len(glyphs) - 1
    text_w, text_h = units * scale, 7 * scale
    tx, ty = cx - text_w // 2 + 1, cy - text_h // 2
    mask = np.zeros((size, size), dtype=np.int64)
    pen = tx
    for glyph in glyphs:
        for gy, row in enumerate(glyph):
            for gx, cell in enumerate(row):
                if cell == "#":
                    mask[ty + gy * scale: ty + (gy + 1) * scale, pen + gx * scale: pen + (gx + 1) * scale] = 255
        pen += (len(glyph[0]) + 1) * scale
    glow = box_blur(box_blur(mask, 3), 3)
    phosphor = np.array(hex_color("#8dffb8")[:3], dtype=np.int64)
    screen_rgb = screen_rgb + (phosphor[None, None, :] * glow[..., None]) // 400
    screen_rgb = np.where(mask[..., None] > 0, phosphor[None, None, :], screen_rgb)

    # Scanlines.
    screen_rgb = np.where((ys % 2 == 1)[..., None], (screen_rgb * 3) // 4, screen_rgb)
    screen_rgb = np.clip(screen_rgb, 0, 255)
    image[screen, :3] = screen_rgb[screen]
    image[screen, 3] = 255

    # Red "on air" lamp and two knobs under the screen.
    lamp_x, lamp_y = 101, 108
    lamp_glow = np.clip(160 - ((xs - lamp_x) ** 2 + (ys - lamp_y) ** 2) * 6, 0, 160)
    lamp_area = case & ~screen & ~bezel
    lamp_rgb = image[..., :3].astype(np.int64) + (np.array([255, 40, 30])[None, None, :] * lamp_glow[..., None]) // 255
    image[lamp_area, :3] = np.clip(lamp_rgb, 0, 255)[lamp_area]
    lamp = (xs - lamp_x) ** 2 + (ys - lamp_y) ** 2 <= 9
    image[lamp, :3] = hex_color("#ff3b2f")[:3]
    put(image, lamp_x - 1, lamp_y - 1, hex_color("#ffb3a8"))
    for knob_x in (22, 36):
        knob = (xs - knob_x) ** 2 + (ys - 108) ** 2 <= 20
        image[knob, :3] = hex_color("#4a433a")[:3]
        notch = (xs == knob_x) & (ys >= 104) & (ys <= 106)
        image[notch, :3] = hex_color("#15120f")[:3]

    return image


# --- Stage 3: hiding spots, loud floors, things to throw (16x16) ---------------------------------

LOCKER_PAINT = "#6d7a73"
LOCKER_LIGHT = "#86948c"
LOCKER_DARK = "#525d57"
LOCKER_EDGE = "#3c4440"


def noise_at(x: int, y: int, seed: int) -> int:
    """A small deterministic hash 0..15 for paint wear (integer math only)."""
    value = (x * 73856093) ^ (y * 19349663) ^ (seed * 83492791)
    return (value >> 4) & 15


def locker_base() -> np.ndarray:
    image = canvas(16, 16, hex_color(LOCKER_PAINT))
    for y in range(16):
        for x in range(16):
            wear = noise_at(x, y, 3)
            if wear == 0:
                put(image, x, y, hex_color(LOCKER_LIGHT))
            elif wear == 1:
                put(image, x, y, hex_color(LOCKER_DARK))
    return image


def draw_locker_side() -> np.ndarray:
    """Painted steel sheet: a folded edge on each side and a row of rivets."""
    image = locker_base()
    for y in range(16):
        put(image, 0, y, hex_color(LOCKER_EDGE))
        put(image, 15, y, hex_color(LOCKER_EDGE))
        put(image, 1, y, hex_color(LOCKER_LIGHT))
    for y in (2, 13):
        put(image, 4, y, hex_color("#3b423e"))
        put(image, 11, y, hex_color("#3b423e"))
        put(image, 4, y - 1, hex_color("#9aa79f"))
        put(image, 11, y - 1, hex_color("#9aa79f"))
    return image


def draw_locker_inside() -> np.ndarray:
    """Inside a locker: dark bare steel."""
    image = canvas(16, 16, hex_color("#1d2120"))
    for y in range(16):
        for x in range(16):
            if noise_at(x, y, 7) < 2:
                put(image, x, y, hex_color("#262b29"))
    return image


def locker_louvres(image: np.ndarray, rows: list[int]) -> None:
    """Louvres: a dark slit with a light lip under it, between x 3 and 12."""
    for y in rows:
        for x in range(3, 13):
            put(image, x, y, hex_color("#101312"))
            put(image, x, y + 1, hex_color(LOCKER_LIGHT))


def draw_locker_door_top() -> np.ndarray:
    image = locker_base()
    for y in range(16):
        put(image, 0, y, hex_color(LOCKER_EDGE))
        put(image, 15, y, hex_color(LOCKER_EDGE))
    for x in range(16):
        put(image, x, 0, hex_color(LOCKER_EDGE))
    locker_louvres(image, [3, 6, 9, 12])
    return image


def draw_locker_door_bottom() -> np.ndarray:
    image = locker_base()
    for y in range(16):
        put(image, 0, y, hex_color(LOCKER_EDGE))
        put(image, 15, y, hex_color(LOCKER_EDGE))
    for x in range(16):
        put(image, x, 15, hex_color(LOCKER_EDGE))
    # A lever handle with a padlock eye at the top of the lower half, on the right.
    for y in range(1, 6):
        put(image, 12, y, hex_color("#2b2f2d"))
    put(image, 13, 2, hex_color("#2b2f2d"))
    put(image, 11, 4, hex_color("#b7a165"))
    put(image, 11, 5, hex_color("#8f7c45"))
    locker_louvres(image, [9, 12])
    # A paper label with a number.
    for y in range(2, 5):
        for x in range(4, 9):
            put(image, x, y, hex_color("#d9d3c1" if y < 4 else "#bdb6a2"))
    put(image, 5, 3, hex_color("#2b2b2b"))
    put(image, 7, 3, hex_color("#2b2b2b"))
    return image


def draw_locker_item() -> np.ndarray:
    image = canvas(16, 16)
    outline = hex_color("#262c29")
    for y in range(0, 16):
        for x in range(4, 12):
            edge = x in (4, 11) or y in (0, 15)
            put(image, x, y, outline if edge else hex_color(LOCKER_PAINT))
    for y in (3, 5, 7, 10, 12):
        for x in range(6, 10):
            put(image, x, y, hex_color("#101312"))
    put(image, 10, 8, hex_color("#2b2f2d"))
    put(image, 10, 9, hex_color("#2b2f2d"))
    return image


def boards(image: np.ndarray, horizontal: bool) -> None:
    """Planks of a crate: three boards with dark gaps and nails."""
    for y in range(16):
        for x in range(16):
            u, v = (x, y) if horizontal else (y, x)
            board = v // 5
            shade = ("#9c7a4c", "#8e6e43", "#a6845a")[board % 3]
            grain = noise_at(u // 3, v, 11 + board)
            color = shade if grain > 2 else "#7d5f38"
            if v % 5 == 4:
                color = "#2a1d10"
            put(image, x, y, hex_color(color))
    for u, v in ((1, 1), (14, 1), (1, 6), (14, 6), (1, 11), (14, 11)):
        x, y = (u, v) if horizontal else (v, u)
        put(image, x, y, hex_color("#4a4a4a"))


def draw_crate_side() -> np.ndarray:
    image = canvas(16, 16)
    boards(image, horizontal=True)
    # Corner posts.
    for y in range(16):
        for x in (0, 15):
            put(image, x, y, hex_color("#5f4526"))
    return image


def draw_crate_top() -> np.ndarray:
    image = canvas(16, 16)
    boards(image, horizontal=False)
    for x in range(16):
        put(image, x, 0, hex_color("#5f4526"))
        put(image, x, 15, hex_color("#5f4526"))
    return image


def draw_cot_frame() -> np.ndarray:
    image = canvas(16, 16, hex_color("#5c6266"))
    for y in range(16):
        for x in range(16):
            if (x + y) % 7 == 0:
                put(image, x, y, hex_color("#6d7479"))
            if noise_at(x, y, 5) == 0:
                put(image, x, y, hex_color("#7a5a3a"))  # a spot of rust
    for x in range(16):
        put(image, x, 0, hex_color("#80878c"))
    return image


def draw_cot_mattress() -> np.ndarray:
    """Striped ticking of a hospital mattress under a grey blanket."""
    image = canvas(16, 16, hex_color("#8c949b"))
    for y in range(16):
        for x in range(16):
            if x % 4 == 1:
                put(image, x, y, hex_color("#6f7880"))
            if noise_at(x, y, 9) == 0:
                put(image, x, y, hex_color("#a2a9af"))
    for x in range(16):
        put(image, x, 0, hex_color("#5d656c"))
        put(image, x, 15, hex_color("#5d656c"))
    return image


def draw_broken_glass() -> np.ndarray:
    """Shards on the floor: pale glass splinters, the rest transparent."""
    image = canvas(16, 16)
    shards = [
        ((2, 3), (4, 2), (5, 4)), ((9, 1), (11, 2), (10, 4)), ((13, 6), (14, 9), (12, 8)),
        ((6, 7), (8, 6), (8, 9)), ((2, 11), (4, 10), (3, 13)), ((10, 12), (13, 13), (11, 14)),
        ((6, 13), (7, 12), (7, 15)),
    ]
    for points in shards:
        for i, (x, y) in enumerate(points):
            put(image, x, y, hex_color("#e8f6f8" if i == 0 else "#a9d2d8", 230 if i == 0 else 200))
        (x0, y0), (x1, y1) = points[0], points[1]
        put(image, (x0 + x1) // 2, (y0 + y1) // 2, hex_color("#cfeef2", 210))
    for x, y in ((0, 7), (5, 0), (15, 3), (14, 15), (8, 3), (12, 10), (1, 15), (4, 6)):
        put(image, x, y, hex_color("#c4e4e9", 170))
    return image


def draw_puddle() -> np.ndarray:
    """A puddle: dark water in an uneven shape, clear at the edges, with a pale glint."""
    image = canvas(16, 16)
    for y in range(16):
        for x in range(16):
            dx, dy = x * 2 - 15, y * 2 - 15
            wobble = noise_at(x // 2, y // 2, 13)
            if dx * dx * 4 + dy * dy * 5 <= 900 + wobble * 40:
                put(image, x, y, hex_color("#2c4a5e", 170))
    for x, y in ((5, 5), (6, 5), (7, 6), (10, 9), (11, 9)):
        put(image, x, y, hex_color("#9cc4dc", 200))
    return image


def draw_floor_grate() -> np.ndarray:
    """A steel floor grate: bars in a grid over a dark pit."""
    image = canvas(16, 16, hex_color("#0c0d0e"))
    for y in range(16):
        for x in range(16):
            bar = x % 4 in (0, 1) or y % 4 in (0, 1)
            if bar:
                light = x % 4 == 0 or y % 4 == 0
                color = "#7c8388" if light else "#5a6064"
                if noise_at(x, y, 17) == 0:
                    color = "#6b4f36"
                put(image, x, y, hex_color(color))
    return image


def draw_bottle() -> np.ndarray:
    """An empty green glass bottle."""
    image = canvas(16, 16)
    outline = hex_color("#14301d")
    glass = hex_color("#3f8a52", 230)
    light = hex_color("#8fd3a0", 240)
    for y in range(1, 5):
        for x in (7, 8):
            put(image, x, y, glass)
        put(image, 6, y, outline)
        put(image, 9, y, outline)
    for x in range(6, 10):
        put(image, x, 0, hex_color("#6b4f36"))
    for y in range(5, 15):
        inset = 1 if y == 5 else 0
        for x in range(4 + inset, 12 - inset):
            edge = x in (4 + inset, 11 - inset) or y == 14
            put(image, x, y, outline if edge else glass)
    for y in range(7, 13):
        put(image, 6, y, light)
    for x in range(6, 10):
        put(image, x, 10, hex_color("#d9cfae", 240))
    return image


def draw_brick() -> np.ndarray:
    """A red clay brick, seen at an angle."""
    image = canvas(16, 16)
    outline = hex_color("#3b1a12")
    for y in range(5, 12):
        for x in range(1, 15):
            edge = x in (1, 14) or y in (5, 11)
            top = y < 7
            color = outline if edge else hex_color("#b4553d" if top else "#93412e")
            if not edge and noise_at(x, y, 19) == 0:
                color = hex_color("#7d3526")
            put(image, x, y, color)
    for x in range(2, 14):
        put(image, x, 6, hex_color("#c8694f"))
    for x, y in ((4, 8), (9, 9), (12, 8)):
        put(image, x, y, hex_color("#6a2c20"))
    return image


def draw_cracked_brick() -> np.ndarray:
    """The brick after its first hit on an enemy: a corner gone, a crack across."""
    image = draw_brick()
    crack = hex_color("#2a110b")
    for x, y in ((7, 6), (7, 7), (8, 8), (8, 9), (9, 10), (6, 8), (10, 9)):
        put(image, x, y, crack)
    for x, y in ((13, 5), (14, 5), (14, 6), (13, 6), (14, 7)):
        put(image, x, y, TRANSPARENT)
    for x, y in ((12, 5), (13, 7), (14, 8)):
        put(image, x, y, hex_color("#3b1a12"))
    return image


# --- Helpers of the painted sheets ------------------------------------------------------------------


def rect(image: np.ndarray, x0: int, y0: int, x1: int, y1: int, color: str) -> None:
    """Fills the pixels x0 <= x < x1, y0 <= y < y1."""
    image[y0:y1, x0:x1] = hex_color(color)


def worn(image: np.ndarray, x0: int, y0: int, x1: int, y1: int, light: str, dark: str, seed: int) -> None:
    """Uneven cloth or skin: a few pixels lighter or darker, from a fixed hash."""
    for y in range(y0, y1):
        for x in range(x0, x1):
            wear = noise_at(x, y, seed)
            if wear == 0:
                put(image, x, y, hex_color(light))
            elif wear in (1, 2):
                put(image, x, y, hex_color(dark))


# --- Stage 5: gear -------------------------------------------------------------------------------

def outline_shape(image: np.ndarray, color: str) -> None:
    """A one-pixel outline around every opaque pixel (on transparent neighbours)."""
    alpha = image[:, :, 3] > 0
    height, width = alpha.shape
    edge = hex_color(color)
    for y in range(height):
        for x in range(width):
            if alpha[y, x]:
                continue
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, ny = x + dx, y + dy
                if 0 <= nx < width and 0 <= ny < height and alpha[ny, nx]:
                    put(image, x, y, edge)
                    break


def draw_bandage() -> np.ndarray:
    """A roll of white gauze with a loose end."""
    image = canvas(16, 16)
    rect(image, 4, 4, 12, 12, "#e6e2d6")
    for y in range(4, 12):
        put(image, 4, y, hex_color("#cfcabc"))
        put(image, 11, y, hex_color("#bdb8aa"))
    for x in range(4, 12):
        if x % 2 == 0:
            put(image, x, 7, hex_color("#d3cec0"))
    rect(image, 6, 6, 10, 10, "#f4f1e8")
    rect(image, 7, 7, 9, 9, "#a9a497")  # the hole of the roll
    for x in range(11, 15):
        put(image, x, 11 + (x - 11) // 2, hex_color("#e6e2d6"))
        put(image, x, 12 + (x - 11) // 2, hex_color("#cfcabc"))
    outline_shape(image, "#5c574c")
    return image


def draw_syringe() -> np.ndarray:
    """A glass syringe with a yellow stimulant, needle up and to the right."""
    image = canvas(16, 16)
    for i in range(9):
        x, y = 3 + i, 12 - i
        put(image, x, y, hex_color("#cfe7ef"))
        put(image, x + 1, y, hex_color("#e4f3f7"))
        put(image, x, y - 1, hex_color("#e4f3f7"))
        if 2 <= i <= 6:
            put(image, x, y, hex_color("#e3c23c"))
            put(image, x + 1, y, hex_color("#f0d75a"))
    for i in range(3):
        put(image, 12 + i, 3 - i, hex_color("#9aa4a8"))  # the needle
    for x, y in ((1, 13), (2, 14), (2, 12), (3, 13)):
        put(image, x, y, hex_color("#5a6266"))  # plunger
    outline_shape(image, "#2e3a3e")
    return image


def draw_antidote() -> np.ndarray:
    """A small brown vial with a red cross on the label."""
    image = canvas(16, 16)
    rect(image, 6, 2, 10, 4, "#c9c3b4")  # cap
    rect(image, 7, 4, 9, 5, "#5c3a1e")
    rect(image, 5, 5, 11, 15, "#6e4220")
    for y in range(5, 15):
        put(image, 6, y, hex_color("#8f5a2e"))
    rect(image, 5, 8, 11, 13, "#e8e2d2")  # label
    rect(image, 7, 9, 9, 12, "#c0392b")
    rect(image, 6, 10, 10, 11, "#c0392b")
    outline_shape(image, "#2b1a0c")
    return image


def draw_battery() -> np.ndarray:
    """A round battery: a grey body with a green band and a brass tip."""
    image = canvas(16, 16)
    rect(image, 5, 4, 11, 15, "#3d4245")
    rect(image, 5, 6, 11, 11, "#3f8f4e")
    for y in range(4, 15):
        put(image, 6, y, hex_color("#5a6064"))
    put(image, 6, 7, hex_color("#62b672"))
    put(image, 6, 8, hex_color("#62b672"))
    rect(image, 7, 2, 9, 4, "#c8a85a")
    rect(image, 7, 8, 9, 9, "#e6e6e6")  # a plus sign
    put(image, 7, 7, hex_color("#e6e6e6"))
    put(image, 7, 9, hex_color("#e6e6e6"))
    outline_shape(image, "#191b1c")
    return image


def draw_lockpick() -> np.ndarray:
    """Two thin steel picks crossed, with wrapped handles."""
    image = canvas(16, 16)
    for i in range(11):
        put(image, 3 + i, 13 - i, hex_color("#b9c0c4"))
        put(image, 4 + i, 13 - i, hex_color("#8a9398"))
    put(image, 14, 2, hex_color("#b9c0c4"))
    put(image, 14, 1, hex_color("#b9c0c4"))
    put(image, 13, 1, hex_color("#b9c0c4"))  # the hook
    for i in range(9):
        put(image, 4 + i, 4 + i, hex_color("#a5adb1"))
    put(image, 12, 13, hex_color("#a5adb1"))
    put(image, 13, 13, hex_color("#a5adb1"))  # the wave of the second pick
    rect(image, 2, 12, 5, 15, "#7a2f25")
    rect(image, 3, 2, 6, 5, "#7a2f25")
    outline_shape(image, "#22272a")
    return image


def draw_shocker() -> np.ndarray:
    """Black brass knuckles with two prongs and a blue spark."""
    image = canvas(16, 16)
    rect(image, 2, 5, 14, 9, "#2a2c2e")
    for x in (3, 6, 9, 12):
        rect(image, x, 6, x + 2, 8, "#121314")  # finger holes
    rect(image, 3, 9, 13, 12, "#3a3d40")
    rect(image, 4, 12, 12, 13, "#4a4d50")
    rect(image, 5, 3, 6, 5, "#b0b5b8")  # prongs
    rect(image, 10, 3, 11, 5, "#b0b5b8")
    for x, y in ((7, 2), (8, 3), (9, 2), (8, 1)):
        put(image, x, y, hex_color("#7fd3ff"))
    put(image, 8, 2, hex_color("#e8f8ff"))
    outline_shape(image, "#0b0c0d")
    return image


def draw_smoke_canister() -> np.ndarray:
    """A grey smoke canister with a ring pull."""
    image = canvas(16, 16)
    rect(image, 5, 4, 11, 15, "#6d7378")
    for y in range(4, 15):
        put(image, 6, y, hex_color("#868d92"))
    rect(image, 5, 8, 11, 10, "#c8c8c8")
    rect(image, 6, 2, 10, 4, "#4a4f53")
    put(image, 10, 1, hex_color("#b0b0b0"))
    put(image, 11, 2, hex_color("#b0b0b0"))
    outline_shape(image, "#24272a")
    return image


def draw_cricket() -> np.ndarray:
    """A small clockwork decoy: a brass box with a speaker grille and a winding key."""
    image = canvas(16, 16)
    rect(image, 3, 6, 13, 13, "#a8884a")
    rect(image, 3, 6, 13, 7, "#c8a85a")
    for y in (8, 10):
        for x in range(5, 11):
            if x % 2 == 1:
                put(image, x, y, hex_color("#4a3a1a"))
    rect(image, 7, 3, 9, 6, "#6f7478")  # the key
    rect(image, 6, 2, 10, 3, "#6f7478")
    outline_shape(image, "#2e2410")
    return image


def wood(image: np.ndarray, x0: int, y0: int, x1: int, y1: int, seed: int) -> None:
    """Painted plywood of hospital furniture: pale grey-green with a faint grain."""
    for y in range(y0, y1):
        for x in range(x0, x1):
            color = "#a8b0a2" if noise_at(x // 2, y, seed) > 2 else "#98a092"
            put(image, x, y, hex_color(color))


def draw_supply_box_side() -> np.ndarray:
    """A small box of planks with stencilled marks."""
    image = canvas(16, 16)
    boards(image, horizontal=True)
    for y in range(16):
        put(image, 0, y, hex_color("#5f4526"))
        put(image, 15, y, hex_color("#5f4526"))
    for x in range(5, 11):
        put(image, x, 7, hex_color("#2c2c2c"))  # a stencilled bar
    return image


def draw_supply_box_top() -> np.ndarray:
    image = canvas(16, 16)
    boards(image, horizontal=False)
    for x in range(16):
        put(image, x, 0, hex_color("#5f4526"))
        put(image, x, 15, hex_color("#5f4526"))
    rect(image, 6, 6, 10, 10, "#7a1f1a")  # a red stencil square
    rect(image, 7, 7, 9, 9, "#a8884a")
    return image


def draw_strongbox_side() -> np.ndarray:
    """The first playtest of v0.1.0: a steel box, riveted, for what a lock pick is kept for."""
    image = canvas(16, 16, hex_color("#5d6670"))
    for y in range(16):
        for x in range(16):
            if noise_at(x, y, 41) == 0:
                put(image, x, y, hex_color("#525a63"))
    for x in range(16):
        put(image, x, 0, hex_color("#3a4047"))
        put(image, x, 15, hex_color("#30353b"))
        put(image, x, 8, hex_color("#474e56"))
    for y in range(16):
        put(image, 0, y, hex_color("#3a4047"))
        put(image, 15, y, hex_color("#3a4047"))
    for x, y in ((2, 2), (13, 2), (2, 13), (13, 13), (2, 6), (13, 6), (2, 10), (13, 10)):
        put(image, x, y, hex_color("#9aa3ad"))
    return image


def draw_strongbox_top() -> np.ndarray:
    image = canvas(16, 16, hex_color("#66707a"))
    for y in range(16):
        for x in range(16):
            if noise_at(x, y, 43) == 0:
                put(image, x, y, hex_color("#5a636c"))
    for x in range(16):
        put(image, x, 0, hex_color("#3a4047"))
        put(image, x, 15, hex_color("#3a4047"))
    for y in range(16):
        put(image, 0, y, hex_color("#3a4047"))
        put(image, 15, y, hex_color("#3a4047"))
    rect(image, 6, 7, 10, 9, "#2c3136")  # the handle
    for x, y in ((2, 2), (13, 2), (2, 13), (13, 13)):
        put(image, x, y, hex_color("#9aa3ad"))
    return image


def draw_box_inside() -> np.ndarray:
    """The inside of a box or a cabinet: dark, a little straw."""
    image = canvas(16, 16, hex_color("#2a2116"))
    for y in range(16):
        for x in range(16):
            if noise_at(x, y, 23) == 0:
                put(image, x, y, hex_color("#6a5a30"))
    return image


def draw_nightstand_side() -> np.ndarray:
    image = canvas(16, 16)
    wood(image, 0, 0, 16, 16, 31)
    for y in range(16):
        put(image, 0, y, hex_color("#7c8476"))
        put(image, 15, y, hex_color("#7c8476"))
    return image


def draw_nightstand_front() -> np.ndarray:
    """The front: a drawer with a handle over a little door."""
    image = canvas(16, 16)
    wood(image, 0, 0, 16, 16, 32)
    bevel(image, 1, 2, 14, 5, "#a8b0a2", "#b8c0b2", "#7c8476")  # the drawer
    rect(image, 6, 3, 10, 4, "#4a4a4a")
    bevel(image, 1, 7, 14, 14, "#a8b0a2", "#b8c0b2", "#7c8476")  # the door
    put(image, 12, 10, hex_color("#4a4a4a"))
    put(image, 12, 11, hex_color("#4a4a4a"))
    return image


def draw_nightstand_top() -> np.ndarray:
    image = canvas(16, 16)
    wood(image, 0, 0, 16, 16, 33)
    for x in range(16):
        put(image, x, 0, hex_color("#7c8476"))
        put(image, x, 15, hex_color("#7c8476"))
    put(image, 4, 5, hex_color("#c9c0a8"))  # a ring left by a glass
    put(image, 5, 4, hex_color("#c9c0a8"))
    put(image, 6, 5, hex_color("#c9c0a8"))
    put(image, 5, 6, hex_color("#c9c0a8"))
    return image


def draw_medicine_cabinet() -> np.ndarray:
    """A white steel cabinet with a red cross on its door."""
    image = canvas(16, 16, hex_color("#e3e4df"))
    for y in range(16):
        for x in range(16):
            if noise_at(x, y, 35) == 0:
                put(image, x, y, hex_color("#cfd1cb"))
    for i in range(16):
        put(image, 0, i, hex_color("#a9aba5"))
        put(image, 15, i, hex_color("#a9aba5"))
        put(image, i, 0, hex_color("#a9aba5"))
        put(image, i, 15, hex_color("#a9aba5"))
    rect(image, 6, 3, 10, 13, "#c0392b")
    rect(image, 3, 6, 13, 10, "#c0392b")
    put(image, 13, 12, hex_color("#5a5a5a"))  # the lock
    return image


def draw_medicine_cabinet_inside() -> np.ndarray:
    """Inside the cabinet: shelves with vials."""
    image = canvas(16, 16, hex_color("#c9cbc5"))
    for x in range(16):
        put(image, x, 7, hex_color("#8d8f8a"))
        put(image, x, 14, hex_color("#8d8f8a"))
    for x, color in ((2, "#6e4220"), (5, "#3f6f8f"), (9, "#e6e2d6"), (12, "#6e4220")):
        rect(image, x, 3, x + 2, 7, color)
    for x, color in ((3, "#e6e2d6"), (7, "#c0392b"), (11, "#3f8f4e")):
        rect(image, x, 10, x + 2, 14, color)
    return image


def draw_snare() -> np.ndarray:
    """Steel jaws of a snare, open, with teeth, seen from above."""
    image = canvas(16, 16)
    for x in range(2, 14):
        put(image, x, 3, hex_color("#5a6064"))
        put(image, x, 12, hex_color("#5a6064"))
        if x % 2 == 0:
            put(image, x, 4, hex_color("#9aa1a5"))
            put(image, x, 11, hex_color("#9aa1a5"))
    for y in range(3, 13):
        put(image, 2, y, hex_color("#4a4f52"))
        put(image, 13, y, hex_color("#4a4f52"))
    rect(image, 6, 6, 10, 10, "#3a3d3f")  # the plate
    rect(image, 7, 7, 9, 9, "#7a5a3a")  # rust
    for x in range(10, 15):
        put(image, x, 8, hex_color("#6a6f72"))  # the chain
    return image


def draw_door_lock() -> np.ndarray:
    """A hasp with a brass padlock."""
    image = canvas(16, 16, hex_color("#5a5e60"))
    for y in range(16):
        put(image, 0, y, hex_color("#3d4042"))
        put(image, 15, y, hex_color("#3d4042"))
    rect(image, 4, 2, 12, 5, "#6f7478")  # the shackle
    rect(image, 6, 3, 10, 5, "#5a5e60")
    rect(image, 3, 5, 13, 14, "#c8a85a")  # the body
    rect(image, 3, 5, 13, 6, "#e0c57a")
    rect(image, 7, 8, 9, 11, "#3a2e14")  # the keyhole
    return image


# --- Stage 6: the tripwire and the medical record ---------------------------------------------------

def draw_tripwire() -> np.ndarray:
    """The sheet the tripwire's model cuts its faces from: the wire, three bottles, the pegs."""
    image = canvas(16, 16, hex_color("#1b1b1b"))
    for x in range(16):
        put(image, x, 0, hex_color("#9a9a94" if x % 3 else "#c9c9c2"))
        put(image, x, 1, hex_color("#5c5c58"))
    for x0, glass, light, dark in ((0, "#3f6b46", "#79b181", "#27462d"), (6, "#6b4a2a", "#a87c48", "#44301c"), (12, "#9fb3b0", "#e4eeec", "#6e8380")):
        rect(image, x0, 4, x0 + 4, 12, glass)
        for y in range(4, 12):
            put(image, x0, y, hex_color(light))
            put(image, x0 + 3, y, hex_color(dark))
        put(image, x0 + 1, 5, hex_color(light))
    rect(image, 0, 13, 16, 16, "#5a4630")
    for x in range(0, 16, 2):
        put(image, x, 14, hex_color("#6f573c"))
    return image


def draw_tripwire_item() -> np.ndarray:
    """The tripwire in a hand: two pegs, the wire sagging between them, three bottles on it."""
    image = canvas(16, 16)
    outline = hex_color("#231d16")
    for x in (1, 14):
        for y in range(3, 14):
            put(image, x, y, hex_color("#6f573c"))
        put(image, x, 2, outline)
        put(image, x, 14, outline)
    for x in range(2, 14):
        sag = 5 if 4 <= x <= 11 else 4
        put(image, x, sag, hex_color("#c9c9c2"))
    for x0, glass, light in ((3, "#3f6b46", "#79b181"), (7, "#6b4a2a", "#a87c48"), (10, "#9fb3b0", "#e4eeec")):
        put(image, x0 + 1, 6, hex_color(glass))
        rect(image, x0, 7, x0 + 3, 12, glass)
        for y in range(7, 12):
            put(image, x0, y, hex_color(light))
        for x in range(x0, x0 + 3):
            put(image, x, 12, outline)
    return image


def draw_medical_record() -> np.ndarray:
    """«История болезни»: a worn cardboard folder with a label, a red stamp and string ties."""
    image = canvas(16, 16)
    outline = hex_color("#2a2622")
    rect(image, 2, 2, 14, 15, "#b99b6b")
    for y in range(2, 15):
        put(image, 2, y, outline)
        put(image, 13, y, outline)
    for x in range(2, 14):
        put(image, x, 2, outline)
        put(image, x, 14, outline)
    rect(image, 3, 3, 13, 4, "#d2b888")  # the lit edge
    rect(image, 4, 5, 12, 9, "#ece8dd")  # the label
    for x in range(5, 11):
        put(image, x, 6, hex_color("#5a554e"))
    for x in range(5, 9):
        put(image, x, 8, hex_color("#8a847a"))
    rect(image, 9, 10, 12, 13, "#b3261e")  # the stamp
    put(image, 10, 11, hex_color("#e0766f"))
    for y in range(9, 14):
        put(image, 3, y, hex_color("#7a6340"))  # the string
    for x in range(3, 6):
        put(image, x, 11, hex_color("#7a6340"))
    return image


# --- Stage 15: the hospital of Доктор Шелест ------------------------------------------------------

def draw_gurney_sheet() -> np.ndarray:
    """The top of a gurney: a white sheet over a thin mattress, a fold across it, a strap."""
    image = canvas(16, 16, hex_color("#d8dcd8"))
    for y in range(16):
        for x in range(16):
            if noise_at(x, y, 151) == 0:
                put(image, x, y, hex_color("#e9ece8"))
            elif noise_at(x, y, 152) == 1:
                put(image, x, y, hex_color("#c3c8c4"))
    for x in range(16):
        put(image, x, 4, hex_color("#bcc2be"))  # the fold of the sheet
        put(image, x, 5, hex_color("#eef1ed"))
        put(image, x, 10, hex_color("#3f4549"))  # the strap
        put(image, x, 11, hex_color("#2e3337"))
    rect(image, 7, 9, 9, 12, "#9aa1a5")  # its buckle
    for x in range(16):
        put(image, x, 0, hex_color("#aab0ac"))
        put(image, x, 15, hex_color("#aab0ac"))
    return image


IV_POLE = "#c3cbd0"
IV_POLE_SHADE = "#8b959b"
IV_BAG = "#d7e9ec"
IV_LIQUID = "#a9d3db"
IV_BASE = "#4a5156"


def draw_iv_stand() -> np.ndarray:
    """The sheet the IV stand's model cuts its faces from: the chrome pole (x 0–1), the bag of saline (x 4–9,
    y 0–7) with its tube, the dark base (y 13–15)."""
    image = canvas(16, 16, hex_color("#1d2124"))
    for y in range(16):
        put(image, 0, y, hex_color(IV_POLE))
        put(image, 1, y, hex_color(IV_POLE_SHADE))
    rect(image, 4, 0, 10, 8, IV_BAG)
    rect(image, 4, 3, 10, 8, IV_LIQUID)
    for y in range(0, 8):
        put(image, 4, y, hex_color("#eef7f8"))
        put(image, 9, y, hex_color("#94b6bd"))
    rect(image, 5, 1, 9, 2, "#e8e2d2")  # the label
    put(image, 6, 1, hex_color("#b3261e"))
    for y in range(8, 12):
        put(image, 7, y, hex_color("#e6eef0"))  # the tube
    rect(image, 2, 13, 16, 16, IV_BASE)
    for x in range(2, 16, 3):
        put(image, x, 13, hex_color("#6a7378"))
    rect(image, 12, 0, 16, 4, "#9da7ad")  # the hook
    return image


def draw_sample_case() -> np.ndarray:
    """«Кейс с образцами»: a small aluminium case with a handle, a red cross and two latches."""
    image = canvas(16, 16)
    rect(image, 6, 2, 10, 3, "#5c6266")  # the handle
    put(image, 6, 3, hex_color("#5c6266"))
    put(image, 9, 3, hex_color("#5c6266"))
    rect(image, 2, 4, 14, 14, "#b9c1c6")
    for y in range(4, 14):
        put(image, 2, y, hex_color("#dde3e6"))
        put(image, 13, y, hex_color("#8a949a"))
    for x in range(2, 14):
        put(image, x, 4, hex_color("#dde3e6"))
        put(image, x, 13, hex_color("#8a949a"))
        put(image, x, 7, hex_color("#97a1a7"))  # the lid's seam
    rect(image, 7, 8, 9, 13, "#c0392b")  # the cross
    rect(image, 6, 9, 10, 11, "#c0392b")
    for x in (4, 11):
        rect(image, x, 6, x + 1, 9, "#4f565b")  # latches
    outline_shape(image, "#272c30")
    return image


def draw_surgical_lamp() -> np.ndarray:
    """The operating lamp on its pole: a round reflector with a bright glass, the pole down to a wheeled foot."""
    image = canvas(16, 16)
    for i in range(10):
        put(image, 4 + i // 3, 14 - i, hex_color(IV_POLE))  # the pole, leaning
        put(image, 5 + i // 3, 14 - i, hex_color(IV_POLE_SHADE))
    rect(image, 2, 14, 9, 15, IV_BASE)  # the foot
    put(image, 2, 15, hex_color("#1d2124"))
    put(image, 8, 15, hex_color("#1d2124"))
    rect(image, 8, 1, 15, 7, "#d9dcd6")  # the reflector
    for x in range(8, 15):
        put(image, x, 1, hex_color("#f3f4ef"))
        put(image, x, 6, hex_color("#9aa1a5"))
    rect(image, 9, 2, 14, 6, "#fff6c8")  # the glass, lit
    rect(image, 10, 3, 13, 5, "#ffffff")
    rect(image, 7, 6, 9, 8, "#8b959b")  # the joint
    outline_shape(image, "#272c30")
    return image


SURGEON_SKIN = "#b3aea3"
SURGEON_SKIN_DARK = "#9a958b"
SURGEON_GOWN = "#7fa197"
SURGEON_GOWN_DARK = "#6a8a81"
SURGEON_GOWN_EDGE = "#56736b"
SURGEON_MASK = "#d6e2dc"
SURGEON_GLOVE = "#d9cfa3"
SURGEON_GLOVE_DARK = "#c2b88d"
SURGEON_CLOG = "#e4e4dc"
SURGEON_STAIN = "#6f3b30"


# --- Stage 7: the traps, the camera and its panel -------------------------------------------------------

def draw_bear_trap() -> np.ndarray:
    """The sheet of «Капкан»: a row of teeth, the jaws' tops, the plate with its pan and rust, the chain, the steel sides."""
    image = canvas(16, 16, hex_color("#3d4245"))
    for x in range(16):
        tooth = x % 3 == 1
        put(image, x, 0, hex_color("#c3c9cc" if tooth else "#2a2d2f"))
        put(image, x, 1, hex_color("#9aa1a5"))
        put(image, x, 2, hex_color("#6f777b"))
    worn(image, 3, 3, 13, 13, "#4a5054", "#33383b", 71)
    rect(image, 6, 6, 9, 9, "#5b6266")  # the pan
    for x, y in ((4, 10), (5, 11), (10, 4), (11, 5), (7, 7)):
        put(image, x, y, hex_color("#7a5236"))  # rust
    for x in range(13, 16):
        put(image, x, 12, hex_color("#8c9295" if x % 2 else "#5f6669"))  # the chain
    for y in (14, 15):
        for x in range(16):
            put(image, x, y, hex_color("#5a6064" if (x + y) % 4 else "#73797c"))
    return image


def draw_gas_valve() -> np.ndarray:
    """The sheet of the gas valve: the pipe (left), a gauge, the base plate, the red wheel seen from above (right)."""
    image = canvas(16, 16, hex_color("#2b2b2b"))
    for y in range(16):
        for x in range(4):
            put(image, x, y, hex_color(("#6d7174", "#8d9295", "#7a7f82", "#55595c")[x]))
    rect(image, 4, 0, 6, 2, "#e8e4d6")  # the gauge
    put(image, 5, 0, hex_color("#b3261e"))
    worn(image, 4, 10, 10, 16, "#4f5356", "#3c3f42", 72)
    rect(image, 8, 0, 16, 8, "#2b2b2b")
    for y in range(8):
        for x in range(8, 16):
            dx, dy = x - 11.5, y - 3.5
            r2 = dx * dx + dy * dy
            if 9 <= r2 <= 16 or (abs(dx) < 1 or abs(dy) < 1) and r2 <= 16:
                put(image, x, y, hex_color("#b3261e" if (x + y) % 3 else "#d94a3a"))
    rect(image, 11, 3, 13, 5, "#7a7f82")  # the hub
    rect(image, 8, 8, 16, 9, "#9c2119")  # the rim seen from the side
    return image


def draw_signal_doll() -> np.ndarray:
    """The sheet of the signal doll: its face (button eyes, a stitched mouth), yarn hair, a faded dotted dress, cloth limbs."""
    image = canvas(16, 16, hex_color("#cdb89a"))
    rect(image, 0, 0, 6, 5, "#e3cfb4")  # the face
    put(image, 1, 2, hex_color("#151515"))
    put(image, 4, 2, hex_color("#151515"))
    put(image, 1, 1, hex_color("#5a4a3a"))
    put(image, 4, 1, hex_color("#5a4a3a"))
    for x in (2, 3):
        put(image, x, 4, hex_color("#9b2c2c"))  # the stitched mouth
    put(image, 1, 4, hex_color("#c7a98c"))
    put(image, 4, 4, hex_color("#c7a98c"))
    worn(image, 6, 0, 12, 5, "#6b4a2b", "#4c321b", 73)  # yarn hair
    rect(image, 0, 5, 10, 11, "#6c7f96")  # the dress
    worn(image, 0, 5, 10, 11, "#7d90a6", "#5b6c80", 74)
    for x, y in ((1, 6), (4, 7), (2, 9), (5, 10), (7, 6), (8, 9)):
        put(image, x, y, hex_color("#dfe3e8"))
    rect(image, 0, 11, 6, 15, "#5b6c80")
    rect(image, 12, 0, 14, 6, "#d8c6a8")  # limbs
    put(image, 12, 3, hex_color("#b9a487"))  # a stitch
    rect(image, 14, 0, 16, 2, "#3a2f28")  # shoes
    put(image, 3, 12, hex_color("#8a3b2f"))  # a stain
    return image


def draw_door_bell() -> np.ndarray:
    """The sheet of the bell: the brass of the bell, darker to its lip; the rim; the dark inside; the clapper; the iron arm."""
    image = canvas(16, 16, hex_color("#2a2622"))
    for y in range(8):
        for x in range(8):
            shade = ("#e7c76b", "#d8b558", "#c9a347", "#b88f38", "#a87d2d", "#996d25", "#8a5f1f", "#7b521b")[y]
            put(image, x, y, hex_color("#f3dc8e" if x == 1 and y < 6 else shade))
    rect(image, 8, 0, 16, 2, "#8a5f1f")
    rect(image, 8, 2, 13, 7, "#2d2414")
    rect(image, 0, 8, 4, 12, "#d8b558")
    rect(image, 13, 8, 14, 9, "#5c4a2a")
    for x in range(16):
        put(image, x, 14, hex_color("#3c3f42"))
        put(image, x, 15, hex_color("#2a2c2e" if x % 3 else "#55595c"))
    return image


# --- v0.6.4 (stage 24): the hospital's own traps -------------------------------------------------------------

def draw_gurney_tray() -> np.ndarray:
    """The tray on the edge of a gurney («поднос с инструментами»): an enamelled kidney dish seen from above with a
    scalpel, forceps and scissors in it, a brown smear of iodine; the bottom rows are its steel rim seen from the side."""
    image = canvas(16, 16, hex_color("#2f3133"))
    rect(image, 0, 0, 16, 14, "#aeb4b6")
    for y in range(14):
        for x in range(16):
            if x in (0, 15) or y in (0, 13):
                put(image, x, y, hex_color("#8d9396"))
            elif (x + 2 * y) % 11 == 0:
                put(image, x, y, hex_color("#bfc5c7"))
    for i in range(9):  # the scalpel: its blade bright, the handle darker
        put(image, 3 + i, 3 + i // 4, hex_color("#e6eaec" if i < 3 else "#6f777b"))
    for i in range(7):  # the forceps: two legs that meet at the tip
        put(image, 4 + i, 8 - i // 3, hex_color("#d2d8da"))
        put(image, 4 + i, 9 - i // 3, hex_color("#9aa1a5"))
    for x, y in ((11, 8), (12, 9), (13, 10), (11, 10), (12, 11)):  # the scissors' rings
        put(image, x, y, hex_color("#5a6064"))
    for x, y in ((2, 10), (3, 11), (2, 11), (4, 11)):  # iodine
        put(image, x, y, hex_color("#7a4a22"))
    for x in range(16):
        put(image, x, 14, hex_color("#c3c9cc" if x % 3 else "#9aa1a5"))
        put(image, x, 15, hex_color("#6f777b"))
    return image


def draw_door_spring() -> np.ndarray:
    """The sheet of the door spring: the steel coil (its turns as bright and dark stripes), the iron brackets, the hook."""
    image = canvas(16, 16, hex_color("#2a2c2e"))
    for y in range(4):
        for x in range(16):
            turn = (x + y) % 3
            put(image, x, y, hex_color(("#c3c9cc", "#8d9396", "#4f5558")[turn]))
    for y in range(4, 8):
        for x in range(16):
            put(image, x, y, hex_color("#3c3f42" if (x + y) % 4 else "#55595c"))
    rect(image, 0, 8, 4, 12, "#6f777b")  # the hook
    put(image, 1, 9, hex_color("#9aa1a5"))
    for x in range(16):
        put(image, x, 14, hex_color("#4a3a2a" if x % 5 else "#6d4d2d"))  # rust on the bracket
        put(image, x, 15, hex_color("#2f3133"))
    return image


def draw_motion_sensor() -> np.ndarray:
    """The sheet of the motion sensor: its yellowed plastic box (top left), the ribbed lens, the lamp's wire cage, the
    bulb cold (left) and burning (right), the little red lamp of the sensor off and on."""
    image = canvas(16, 16, hex_color("#1e1f20"))
    worn(image, 0, 0, 8, 8, "#d9d2bd", "#bdb39a", 91)  # the plastic
    rect(image, 8, 0, 16, 6, "#3a3d40")  # the lens
    for x in range(8, 16):
        for y in range(6):
            if (x + y) % 2 == 0:
                put(image, x, y, hex_color("#575b5f"))
    for x in range(0, 16):  # the wire cage
        put(image, x, 8, hex_color("#2c2e30" if x % 2 else "#7a7f82"))
    rect(image, 0, 9, 6, 15, "#8a8a80")  # the bulb, cold
    put(image, 2, 11, hex_color("#b5b5aa"))
    rect(image, 8, 9, 14, 15, "#fff4c8")  # the bulb, burning
    rect(image, 9, 10, 13, 14, "#fffdf0")
    put(image, 15, 9, hex_color("#5a1a14"))  # the red lamp, off
    put(image, 15, 11, hex_color("#ff3b24"))  # ... and on
    return image


def draw_wall_phone() -> np.ndarray:
    """The sheet of the wall telephone: black bakelite with a dull shine, the white dial with its holes, the receiver,
    the coiled cord, the steel hook."""
    image = canvas(16, 16, hex_color("#151515"))
    worn(image, 0, 0, 8, 8, "#2a2a2a", "#101010", 92)  # bakelite
    for y in range(8):
        for x in range(8, 16):
            dx, dy = x - 11.5, y - 3.5
            r2 = dx * dx + dy * dy
            if r2 <= 16:
                put(image, x, y, hex_color("#d8d4c8"))
            if 4 <= r2 <= 10 and (x + y) % 2 == 0:
                put(image, x, y, hex_color("#1a1a1a"))  # the finger holes
    put(image, 11, 3, hex_color("#8a8478"))
    rect(image, 0, 8, 16, 11, "#1c1c1c")  # the receiver
    for x in range(16):
        put(image, x, 8, hex_color("#3a3a3a" if x % 4 else "#4a4a4a"))
    for x in range(16):  # the coiled cord
        put(image, x, 12, hex_color("#0d0d0d" if x % 2 else "#2a2a2a"))
        put(image, x, 13, hex_color("#2a2a2a" if x % 2 else "#0d0d0d"))
    rect(image, 0, 14, 16, 16, "#8d9396")  # the hook
    return image


def draw_firecracker() -> np.ndarray:
    """The sheet of the firecracker: the wire, a red paper tube with a label band, its end caps, the fuse, the pegs."""
    image = canvas(16, 16, hex_color("#1b1b1b"))
    for x in range(16):
        put(image, x, 0, hex_color("#9a9a94" if x % 3 else "#c9c9c2"))
    rect(image, 0, 3, 16, 8, "#b3261e")
    for x in range(16):
        put(image, x, 3, hex_color("#d94a3a"))
        put(image, x, 7, hex_color("#7d1a14"))
    rect(image, 6, 3, 10, 8, "#e8d9a8")  # the label band
    for y in (4, 6):
        put(image, 7, y, hex_color("#2a2622"))
        put(image, 8, y + 1, hex_color("#2a2622"))
    rect(image, 0, 8, 3, 11, "#c9b98a")  # the end caps
    put(image, 1, 9, hex_color("#5c4a2a"))
    rect(image, 4, 9, 6, 10, "#8a8a80")  # the fuse
    put(image, 5, 9, hex_color("#e0802a"))
    rect(image, 0, 13, 16, 16, "#5a4630")
    for x in range(0, 16, 2):
        put(image, x, 14, hex_color("#6f573c"))
    return image


def draw_camera() -> np.ndarray:
    """The sheet of the camera: the housing with vents, its top, the lens, the lamp lit and dark, the bracket."""
    image = canvas(16, 16, hex_color("#2b2d2f"))
    rect(image, 0, 0, 8, 5, "#8d9295")
    for x in range(1, 7, 2):
        put(image, x, 2, hex_color("#5f6467"))
        put(image, x, 3, hex_color("#5f6467"))
    worn(image, 0, 5, 10, 13, "#a3a8ab", "#7d8285", 75)
    rect(image, 10, 0, 14, 4, "#121416")
    rect(image, 11, 1, 13, 3, "#1f2f3a")
    put(image, 11, 1, hex_color("#7fa6c0"))  # a glint
    rect(image, 14, 0, 16, 2, "#ff2a1e")
    rect(image, 14, 2, 16, 4, "#4a1512")
    rect(image, 0, 13, 3, 16, "#3c3f42")
    return image


def camera_panel_base() -> np.ndarray:
    image = canvas(16, 16, hex_color("#6f7578"))
    worn(image, 0, 0, 16, 16, "#7d8386", "#62686b", 76)
    for x in range(16):
        put(image, x, 0, hex_color("#4f5457"))
    rect(image, 3, 2, 13, 14, "#7a8083")
    for x in range(3, 13):
        put(image, x, 2, hex_color("#e0c021" if x % 2 else "#1b1b1b"))  # a warning stripe
    rect(image, 5, 5, 11, 12, "#2a2c2e")  # the socket
    rect(image, 5, 5, 6, 12, "#a9adb0")  # the clips
    rect(image, 10, 5, 11, 12, "#a9adb0")
    for x, y in ((4, 13), (11, 13), (4, 3), (11, 3)):
        put(image, x, y, hex_color("#3c3f42"))  # screws
    return image


def draw_camera_panel() -> np.ndarray:
    """«Щиток камер» with its fuse: a white ceramic fuse with steel caps in the clips."""
    image = camera_panel_base()
    rect(image, 6, 6, 10, 11, "#e8e4d6")
    rect(image, 6, 6, 10, 7, "#b8bcbf")
    rect(image, 6, 10, 10, 11, "#b8bcbf")
    put(image, 7, 8, hex_color("#b3261e"))
    return image


def draw_camera_panel_empty() -> np.ndarray:
    """The panel with the fuse knocked out: empty clips, a scorch mark."""
    image = camera_panel_base()
    for x, y in ((7, 8), (8, 9), (8, 7)):
        put(image, x, y, hex_color("#151515"))
    return image


# --- v0.6.1: the lift's machine room (Issue #20: the winch made anew) ------------------------------------------------

# cos and sin of k * 22.5 degrees, times 1024 (k = 0..15): the wheel turns in sixteen steps, integer math only.
TURN_COS = (1024, 946, 724, 392, 0, -392, -724, -946, -1024, -946, -724, -392, 0, 392, 724, 946)
TURN_SIN = (0, 392, 724, 946, 1024, 946, 724, 392, 0, -392, -724, -946, -1024, -946, -724, -392)
# The frames of a turn of the wheel (BodyAnimations.CRANK_TURN: one turn in 16 ticks, a frame a tick).
WHEEL_FRAMES = 16
# The frames of the drum and the cable going by (2 pixels a frame along a pattern 16 pixels long).
CABLE_FRAMES = 8
WHEEL_RED = "#9c2a22"
WHEEL_LIGHT = "#c2483a"
WHEEL_DARK = "#6a1a14"
CAST_IRON = "#3f4a44"
CAST_LIGHT = "#56635b"
CAST_DARK = "#2b332e"


def wheel(image: np.ndarray, step: int, ox: int = 0, oy: int = 0) -> None:
    """
    The hand wheel of the winch seen face on, centred in a 16 x 16 tile at (ox, oy), turned by `step` sixteenths of a
    turn: a red cast-iron rim, four spokes, a steel hub, a black handle on the rim (it shows the wheel going round).
    Coordinates are doubled (the centre is between pixels): integer math only.
    """
    c, s_ = TURN_COS[step % 16], TURN_SIN[step % 16]
    for y in range(16):
        for x in range(16):
            dx, dy = 2 * x + 1 - 16, 2 * y + 1 - 16
            r2 = dx * dx + dy * dy
            if 121 <= r2 <= 196:
                shade = WHEEL_LIGHT if dx * -1 + dy * -1 > 8 else WHEEL_DARK if dx + dy > 10 else WHEEL_RED
                put(image, ox + x, oy + y, hex_color(shade))
                continue
            if r2 > 121:
                continue
            if r2 <= 16:
                put(image, ox + x, oy + y, hex_color("#8d9295" if r2 > 4 else "#5b6064"))
                continue
            # A spoke: near one of the two lines through the centre at the angle of the wheel (and a quarter turn on).
            along = (dx * c + dy * s_)
            across = (-dx * s_ + dy * c)
            if abs(across) <= 1400 or abs(along) <= 1400:
                put(image, ox + x, oy + y, hex_color(WHEEL_RED if (x + y) % 3 else WHEEL_DARK))
    # The handle: a black knob on the rim at the angle of the wheel.
    hx = 8 * 1024 + (c * 25) // 4
    hy = 8 * 1024 + (s_ * 25) // 4
    cx, cy = hx // 1024, hy // 1024
    for x in range(cx - 1, cx + 1):
        for y in range(cy - 1, cy + 1):
            if 0 <= x < 16 and 0 <= y < 16:
                put(image, ox + x, oy + y, hex_color("#1b1b1d" if (x, y) != (cx - 1, cy - 1) else "#4a4a50"))


def draw_winch_wheel() -> np.ndarray:
    """The hand wheel on the shaft of the winch, standing (the face of the wheel in the model)."""
    image = canvas(16, 16)
    wheel(image, 0)
    return image


def draw_winch_wheel_turning() -> np.ndarray:
    """The hand wheel turning: a strip of 16 frames, a sixteenth of a turn each (animated: textures/.../.png.mcmeta)."""
    image = canvas(16, 16 * WHEEL_FRAMES)
    for frame in range(WHEEL_FRAMES):
        wheel(image, frame, 0, frame * 16)
    return image


def draw_handwheel() -> np.ndarray:
    """«Штурвал»: the hand wheel taken off the winch (the item and its picture on the floor), a little tilted."""
    image = canvas(16, 16)
    wheel(image, 3)
    outline_shape(image, "#2a0f0c")
    return image


def cast_iron(image: np.ndarray, x0: int, y0: int, x1: int, y1: int, seed: int) -> None:
    """Cast iron painted green-grey long ago: hammered paint, chipped to the dark iron here and there."""
    rect(image, x0, y0, x1, y1, CAST_IRON)
    for y in range(y0, y1):
        for x in range(x0, x1):
            wear = noise_at(x, y, seed)
            if wear in (0, 7):
                put(image, x, y, hex_color(CAST_LIGHT))
            elif wear in (1, 2):
                put(image, x, y, hex_color(CAST_DARK))
            elif wear == 3 and (x + y) % 5 == 0:
                put(image, x, y, hex_color("#5a3a26"))


def draw_winch_housing() -> np.ndarray:
    """The gearbox of the winch: ribbed cast iron, a brass plate with the maker's number, an oil cup."""
    image = canvas(16, 16)
    cast_iron(image, 0, 0, 16, 16, 91)
    for x in (2, 6, 10, 14):
        rect(image, x, 1, x + 1, 15, CAST_DARK)
        rect(image, x + 1, 1, x + 2, 15, CAST_LIGHT)
    rect(image, 4, 5, 12, 9, "#9a7a3a")
    rect(image, 5, 6, 11, 8, "#7a5e2a")
    for x in (6, 8, 10):
        put(image, x, 7, hex_color("#c8a860"))
    rect(image, 12, 11, 15, 14, "#8d9295")
    put(image, 13, 12, hex_color("#2a2a2a"))
    return image


def drum(image: np.ndarray, shift: int, ox: int = 0, oy: int = 0) -> None:
    """The coils of steel cable on the drum, greasy, going by `shift` pixels (the drum turning)."""
    for y in range(16):
        for x in range(16):
            v = (y + shift) % 16
            # A coil every 3 pixels across, the strands slanting.
            strand = (x + 2 * v) % 3
            color = ("#6f7375", "#4b4f51", "#2e3133")[strand]
            if noise_at(x, v, 57) == 0:
                color = "#1e1f20"
            put(image, ox + x, oy + y, hex_color(color))
    for y in range(16):
        put(image, ox + 0, oy + y, hex_color("#2b332e"))
        put(image, ox + 15, oy + y, hex_color("#2b332e"))


def draw_winch_drum() -> np.ndarray:
    image = canvas(16, 16)
    drum(image, 0)
    return image


def draw_winch_drum_turning() -> np.ndarray:
    """The drum turning: 8 frames, the coils going by 2 pixels a frame."""
    image = canvas(16, 16 * CABLE_FRAMES)
    for frame in range(CABLE_FRAMES):
        drum(image, frame * 2, 0, frame * 16)
    return image


def cable(image: np.ndarray, shift: int, ox: int = 0, oy: int = 0) -> None:
    """The steel cable: twisted strands, a pattern 16 pixels long that runs along x."""
    for y in range(16):
        for x in range(16):
            v = (x + shift) % 16
            strand = (v + y) % 4
            put(image, ox + x, oy + y, hex_color(("#7d8285", "#5d6265", "#3e4244", "#5d6265")[strand]))


def draw_winch_cable() -> np.ndarray:
    image = canvas(16, 16)
    cable(image, 0)
    return image


def draw_winch_cable_moving() -> np.ndarray:
    """The cable running: 8 frames, 2 pixels a frame."""
    image = canvas(16, 16 * CABLE_FRAMES)
    for frame in range(CABLE_FRAMES):
        cable(image, frame * 2, 0, frame * 16)
    return image


def draw_lift_brake() -> np.ndarray:
    """
    The sheet of the brake lever: the steel of the lever (left half), its red knob (top right), the cast foot (bottom
    right), a strip of yellow-and-black warning paint (row 15).
    """
    image = canvas(16, 16, hex_color("#2b2b2b"))
    for y in range(16):
        for x in range(8):
            put(image, x, y, hex_color(("#8d9295", "#a4a9ac", "#7a7f82", "#5d6265")[x % 4]))
    rect(image, 8, 0, 16, 8, "#b3261e")
    rect(image, 9, 1, 12, 3, "#d94a3a")
    rect(image, 13, 5, 16, 8, "#7c1a14")
    cast_iron(image, 8, 8, 16, 15, 92)
    for x in range(16):
        put(image, x, 15, hex_color("#d8b02a" if (x // 2) % 2 == 0 else "#1b1b1b"))
    return image


# The dial over the doors of the lift: a half-round face across two blocks (32 x 16), «П 1 2 3» round its top, a needle
# from the hub at the bottom. Its 13 positions (LiftDialBlock.STEPS + 1: quarters of a floor) sweep from П at the left
# (165 degrees) to 3 at the right (15 degrees). cos and sin of those angles times 1024:
DIAL_COS = (-989, -908, -784, -623, -433, -222, 0, 222, 433, 623, 784, 908, 989)
DIAL_SIN = (265, 473, 658, 812, 928, 1000, 1024, 1000, 928, 812, 658, 473, 265)
# The stops: the glyph and where its middle is on the face (the needle never reaches them).
DIAL_STOPS = (("П", 6, 11), ("1", 11, 8), ("2", 21, 8), ("3", 26, 11))
# The glyphs of the stops, 3 x 5 (the face is too small for the font of the signs).
DIAL_GLYPHS = {
    "П": ("###", "#.#", "#.#", "#.#", "#.#"),
    "1": (".#.", "##.", ".#.", ".#.", "###"),
    "2": ("##.", "..#", ".#.", "#..", "###"),
    "3": ("##.", "..#", ".#.", "..#", "##."),
}


def dial_point(step: int, rx: int, ry: int) -> tuple[int, int]:
    """A point of the dial at the angle of `step`, `rx` and `ry` tenths of a pixel out from the hub (16, 15.5)."""
    x = (16 * 10240 + DIAL_COS[step] * rx) // 10240
    y = (158720 - DIAL_SIN[step] * ry) // 10240
    return x, y


def draw_lift_dial_sheet(pos: int) -> np.ndarray:
    """
    The whole dial with the needle at `pos` (0 — the basement, 12 — the third floor): 32 x 16, a half ellipse on its
    straight lower edge (rows 4..15). The stops round the rim («П» in red), the needle short of them so that it never
    hides the one it points at. Integer math only.
    """
    image = canvas(32, 16)
    for y in range(4, 16):
        for x in range(32):
            dx, dy = 2 * x + 1 - 32, 2 * y + 1 - 31
            if dx * dx * 22 * 22 + dy * dy * 30 * 30 > (30 * 22) ** 2:
                continue
            rim = dx * dx * 19 * 19 + dy * dy * 27 * 27 > (27 * 19) ** 2 or y == 15
            put(image, x, y, hex_color("#9a7a3a" if rim else "#d6ccb0"))
            if not rim and noise_at(x, y, 93) == 0:
                put(image, x, y, hex_color("#c4b894"))
    for glyph, gx, gy in DIAL_STOPS:
        for row, line in enumerate(DIAL_GLYPHS[glyph]):
            for column, mark in enumerate(line):
                if mark == "#":
                    put(image, gx - 1 + column, gy - 2 + row, hex_color("#8a2a20" if glyph == "П" else "#2a2622"))
    # The needle: 6 pixels from the hub, the last two red.
    for length in range(5, 61, 5):
        nx, ny = dial_point(pos, length, length)
        put(image, nx, ny, hex_color("#b3261e" if length > 40 else "#151515"))
    rect(image, 15, 14, 17, 16, "#5b6064")
    return image


def draw_lift_dial_part(pos: int, part: int) -> np.ndarray:
    sheet = draw_lift_dial_sheet(pos)
    return np.ascontiguousarray(sheet[:, part * 16:(part + 1) * 16])


def draw_fx_params() -> np.ndarray:
    """Stage 9: the placeholder of the post effects' numbers (16x2, all zero: every effect "off"). The client registers
    its own texture at this path and writes the numbers into it every frame; this one only shows if it could not."""
    return canvas(16, 2, (0, 0, 0, 0))


def draw_shadow_skin() -> np.ndarray:
    """Stage 9: a teammate seen by a clouded player — a black figure, no face, no clothes: near-black with a faint
    grain, the same over the whole skin (both layers), so the outer layer makes the shadow a little bulkier."""
    image = canvas(64, 64, hex_color("#0a0a0d"))
    for y in range(64):
        for x in range(64):
            n = noise_at(x, y, 909)
            if n < 3:
                image[y, x] = hex_color("#050507")
            elif n > 13:
                image[y, x] = hex_color("#121217")
    return image


TEXTURES = [
    Texture("textures/item/debug_marker.png", draw_debug_marker, preview_scale=8),
    Texture("textures/item/fuse.png", draw_fuse, preview_scale=8),
    Texture("textures/item/keycard.png", draw_keycard, preview_scale=8),
    Texture("textures/item/door.png", draw_door_item, preview_scale=8),
    Texture("textures/block/door_bottom.png", draw_door_bottom, preview_scale=8),
    Texture("textures/block/door_top.png", draw_door_top, preview_scale=8),
    Texture("textures/block/card_reader.png", draw_card_reader, preview_scale=8),
    Texture("textures/block/door_seal.png", draw_door_seal, preview_scale=8),
    Texture("textures/block/locker_side.png", draw_locker_side, preview_scale=8),
    Texture("textures/block/locker_inside.png", draw_locker_inside, preview_scale=8),
    Texture("textures/block/locker_door_top.png", draw_locker_door_top, preview_scale=8),
    Texture("textures/block/locker_door_bottom.png", draw_locker_door_bottom, preview_scale=8),
    Texture("textures/block/crate_side.png", draw_crate_side, preview_scale=8),
    Texture("textures/block/crate_top.png", draw_crate_top, preview_scale=8),
    Texture("textures/block/cot_frame.png", draw_cot_frame, preview_scale=8),
    Texture("textures/block/cot_mattress.png", draw_cot_mattress, preview_scale=8),
    Texture("textures/block/broken_glass.png", draw_broken_glass, preview_scale=8),
    Texture("textures/block/puddle.png", draw_puddle, preview_scale=8),
    Texture("textures/block/floor_grate.png", draw_floor_grate, preview_scale=8),
    Texture("textures/item/locker.png", draw_locker_item, preview_scale=8),
    Texture("textures/item/bottle.png", draw_bottle, preview_scale=8),
    Texture("textures/item/brick.png", draw_brick, preview_scale=8),
    Texture("textures/item/cracked_brick.png", draw_cracked_brick, preview_scale=8),
    Texture("textures/item/bandage.png", draw_bandage, preview_scale=8),
    Texture("textures/item/syringe.png", draw_syringe, preview_scale=8),
    Texture("textures/item/antidote.png", draw_antidote, preview_scale=8),
    Texture("textures/item/battery.png", draw_battery, preview_scale=8),
    Texture("textures/item/lockpick.png", draw_lockpick, preview_scale=8),
    Texture("textures/item/shocker.png", draw_shocker, preview_scale=8),
    Texture("textures/item/smoke_canister.png", draw_smoke_canister, preview_scale=8),
    Texture("textures/item/cricket.png", draw_cricket, preview_scale=8),
    Texture("textures/block/supply_box_side.png", draw_supply_box_side, preview_scale=8),
    Texture("textures/block/supply_box_top.png", draw_supply_box_top, preview_scale=8),
    Texture("textures/block/strongbox_side.png", draw_strongbox_side, preview_scale=8),
    Texture("textures/block/strongbox_top.png", draw_strongbox_top, preview_scale=8),
    Texture("textures/block/box_inside.png", draw_box_inside, preview_scale=8),
    Texture("textures/block/nightstand_side.png", draw_nightstand_side, preview_scale=8),
    Texture("textures/block/nightstand_front.png", draw_nightstand_front, preview_scale=8),
    Texture("textures/block/nightstand_top.png", draw_nightstand_top, preview_scale=8),
    Texture("textures/block/medicine_cabinet.png", draw_medicine_cabinet, preview_scale=8),
    Texture("textures/block/medicine_cabinet_inside.png", draw_medicine_cabinet_inside, preview_scale=8),
    Texture("textures/block/snare.png", draw_snare, preview_scale=8),
    Texture("textures/block/door_lock.png", draw_door_lock, preview_scale=8),
    Texture("textures/block/tripwire.png", draw_tripwire, preview_scale=8),
    Texture("textures/item/tripwire.png", draw_tripwire_item, preview_scale=8),
    Texture("textures/item/medical_record.png", draw_medical_record, preview_scale=8),
    Texture("textures/block/gurney_sheet.png", draw_gurney_sheet, preview_scale=8),
    Texture("textures/block/iv_stand.png", draw_iv_stand, preview_scale=8),
    Texture("textures/item/sample_case.png", draw_sample_case, preview_scale=8),
    Texture("textures/item/surgical_lamp.png", draw_surgical_lamp, preview_scale=8),
    Texture("textures/block/bear_trap.png", draw_bear_trap, preview_scale=8),
    Texture("textures/block/gas_valve.png", draw_gas_valve, preview_scale=8),
    Texture("textures/block/signal_doll.png", draw_signal_doll, preview_scale=8),
    Texture("textures/block/door_bell.png", draw_door_bell, preview_scale=8),
    Texture("textures/block/firecracker.png", draw_firecracker, preview_scale=8),
    Texture("textures/block/gurney_tray.png", draw_gurney_tray, preview_scale=8),
    Texture("textures/block/door_spring.png", draw_door_spring, preview_scale=8),
    Texture("textures/block/motion_sensor.png", draw_motion_sensor, preview_scale=8),
    Texture("textures/block/wall_phone.png", draw_wall_phone, preview_scale=8),
    Texture("textures/block/camera.png", draw_camera, preview_scale=8),
    Texture("textures/block/camera_panel.png", draw_camera_panel, preview_scale=8),
    Texture("textures/block/camera_panel_empty.png", draw_camera_panel_empty, preview_scale=8),
    Texture("textures/block/task_mark.png", draw_task_mark, preview_scale=8),
    Texture("textures/block/task_tag.png", draw_task_tag, preview_scale=8),
    # The pictures of the key items, for the task items lying on the floor: a block model may only use the sprites of the
    # blocks atlas (26.3 rejects a block model with an item texture — the first client frame of v0.5.1 showed the
    # missing model), so each picture is drawn a second time among the blocks.
    Texture("textures/block/task_item_fuse.png", draw_fuse, preview_scale=8),
    Texture("textures/block/task_item_keycard.png", draw_keycard, preview_scale=8),
    Texture("textures/block/task_item_record.png", draw_medical_record, preview_scale=8),
    Texture("textures/block/task_item_samples.png", draw_sample_case, preview_scale=8),
    Texture("textures/block/task_item_handwheel.png", draw_handwheel, preview_scale=8),
    # v0.6.1: the lift's machine room. The turning parts are strips of frames, animated by their .png.mcmeta
    # (tools/gen_models.py writes them).
    Texture("textures/item/handwheel.png", draw_handwheel, preview_scale=8),
    Texture("textures/block/winch_wheel.png", draw_winch_wheel, preview_scale=8),
    Texture("textures/block/winch_wheel_turning.png", draw_winch_wheel_turning, preview_scale=4),
    Texture("textures/block/winch_housing.png", draw_winch_housing, preview_scale=8),
    Texture("textures/block/winch_drum.png", draw_winch_drum, preview_scale=8),
    Texture("textures/block/winch_drum_turning.png", draw_winch_drum_turning, preview_scale=4),
    Texture("textures/block/winch_cable.png", draw_winch_cable, preview_scale=8),
    Texture("textures/block/winch_cable_moving.png", draw_winch_cable_moving, preview_scale=4),
    Texture("textures/block/lift_brake.png", draw_lift_brake, preview_scale=8),
    *[Texture(f"textures/block/lift_dial_{pos}_{part}.png", lambda p=pos, q=part: draw_lift_dial_part(p, q), preview_scale=8)
      for pos in range(13) for part in range(2)],
    Texture("textures/block/door_stencil_keycard.png", draw_door_stencil_keycard, preview_scale=8),
    Texture("textures/block/door_stencil_sealed.png", draw_door_stencil_sealed, preview_scale=8),
    Texture("textures/effect/fx_params.png", draw_fx_params, preview_scale=8),
    Texture("textures/misc/shadow_skin.png", draw_shadow_skin, preview_scale=4),
    Texture("icon.png", draw_icon, preview_scale=1),
    # Stage 16: the things of the foundry «Ржавчина» (tools/foundry_art.py).
    *[Texture(path, draw, preview_scale=preview) for path, draw, preview in foundry_art.TEXTURES],
    # Stage 17: the things of the archive «Тишина» (tools/archive_art.py).
    *[Texture(path, draw, preview_scale=preview) for path, draw, preview in archive_art.TEXTURES],
]


# --- Output ---------------------------------------------------------------------------------------

def to_image(array: np.ndarray) -> Image.Image:
    return Image.fromarray(np.ascontiguousarray(array, dtype=np.uint8))


def write_textures() -> None:
    for texture in TEXTURES:
        target = ASSETS / texture.path
        target.parent.mkdir(parents=True, exist_ok=True)
        to_image(texture.draw()).save(target, format="PNG")
        print(f"wrote {target.relative_to(ROOT)}")


def check_textures() -> int:
    failures = 0
    for texture in TEXTURES:
        target = ASSETS / texture.path
        relative = str(target.relative_to(ROOT))
        expected = texture.draw()
        if not target.exists():
            annotate("error", "texture is missing; run python tools/gen_textures.py", relative)
            failures += 1
            continue
        with Image.open(target) as committed:
            actual = np.asarray(committed.convert("RGBA"))
        if actual.shape != expected.shape or not np.array_equal(actual, expected):
            annotate("error", "texture differs from tools/gen_textures.py output; run the generator and commit the result", relative)
            failures += 1
    if failures == 0:
        print(f"all {len(TEXTURES)} textures match the generator")
    return failures


def checkerboard(width: int, height: int, cell: int = 8) -> Image.Image:
    ys, xs = np.mgrid[0:height, 0:width]
    light = ((xs // cell + ys // cell) % 2 == 0)
    board = np.where(light[..., None], np.array([70, 70, 74, 255]), np.array([52, 52, 56, 255]))
    return to_image(board)


def write_preview(path: Path) -> None:
    font = ImageFont.load_default()
    tiles: list[tuple[str, Image.Image]] = []
    for texture in TEXTURES:
        image = to_image(texture.draw())
        scaled = image.resize((image.width * texture.preview_scale, image.height * texture.preview_scale), Image.Resampling.NEAREST)
        tiles.append((f"{texture.path} ({image.width}x{image.height}, x{texture.preview_scale})", scaled))
        if texture.path == "icon.png":
            for size in (64, 32):
                small = image.resize((size, size), Image.Resampling.LANCZOS)
                tiles.append((f"icon.png at {size}px", small))

    padding, label_height, per_row = 16, 18, 6
    measure = ImageDraw.Draw(Image.new("RGBA", (1, 1)))
    column = max(max(tile.width, int(measure.textlength(label, font=font)) + 4) for label, tile in tiles)
    row_height = max(tile.height for _, tile in tiles) + label_height + padding
    rows = (len(tiles) + per_row - 1) // per_row
    width = min(len(tiles), per_row) * (column + padding) + padding
    height = rows * row_height + padding
    sheet = Image.new("RGBA", (width, height), (32, 32, 36, 255))
    draw = ImageDraw.Draw(sheet)
    for index, (label, tile) in enumerate(tiles):
        x = padding + (index % per_row) * (column + padding)
        y = padding + (index // per_row) * row_height
        sheet.paste(checkerboard(tile.width, tile.height), (x, y + label_height))
        sheet.alpha_composite(tile, (x, y + label_height))
        draw.text((x, y), label, fill=(220, 220, 220, 255), font=font)
    path.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(path, format="PNG")
    print(f"wrote preview {path.relative_to(ROOT)}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--check", action="store_true", help="only compare committed textures with the generator")
    mode.add_argument("--preview-only", action="store_true", help="only write the preview sheet")
    parser.add_argument("--preview", type=Path, default=BUILD / "previews" / "textures.png", help="preview sheet path")
    args = parser.parse_args()

    if args.check:
        failures = check_textures()
        write_preview(args.preview)
        return 1 if failures else 0
    if not args.preview_only:
        write_textures()
    write_preview(args.preview)
    return 0


if __name__ == "__main__":
    sys.exit(main())
