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


# --- Stage 4: the dummy of «Санитар» (64x64 humanoid skin, zombie layout) -------------------------

ORDERLY_SKIN = "#b6b1a6"
ORDERLY_SKIN_DARK = "#9d988e"
ORDERLY_COAT = "#d9d9cf"
ORDERLY_COAT_DARK = "#bdbdb2"
ORDERLY_COAT_EDGE = "#a3a398"
ORDERLY_TROUSERS = "#46515b"
ORDERLY_TROUSERS_DARK = "#384149"
ORDERLY_SHOES = "#262626"
ORDERLY_EYES = "#140c0c"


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


def draw_orderly() -> np.ndarray:
    """«Санитар» as a dummy: a faceless mannequin head with two dark eye slits and a white cap, a white coat buttoned up
    with a pocket and a rust-brown stain, white sleeves over grey hands, dark trousers and shoes. UV layout of the
    game's 64x64 humanoid (the left arm and leg mirror the right ones)."""
    image = canvas(64, 64)

    # Head (8x8x8 at 0,0): pale even "skin" all round, the face has only the eye slits and a seam for a mouth.
    rect(image, 0, 0, 32, 16, ORDERLY_SKIN)
    worn(image, 0, 0, 32, 16, ORDERLY_SKIN, ORDERLY_SKIN_DARK, 41)
    rect(image, 8, 0, 16, 8, ORDERLY_SKIN_DARK)  # crown, in the shade of the cap
    rect(image, 9, 11, 11, 12, ORDERLY_EYES)
    rect(image, 13, 11, 15, 12, ORDERLY_EYES)
    rect(image, 10, 14, 14, 15, ORDERLY_SKIN_DARK)
    # Hat layer (32,0): a white orderly's cap — the top and a band round the head, the face left open.
    rect(image, 40, 0, 48, 8, ORDERLY_COAT)
    for x0 in (32, 40, 48, 56):
        rect(image, x0, 8, x0 + 8, 10, ORDERLY_COAT)
        rect(image, x0, 10, x0 + 8, 11, ORDERLY_COAT_EDGE)
    rect(image, 40, 8, 48, 11, ORDERLY_COAT)  # the front of the band (above the eyes)

    # Body (8x12x4 at 16,16): the coat, buttoned down the middle, a breast pocket, a stain.
    rect(image, 16, 16, 40, 32, ORDERLY_COAT)
    worn(image, 16, 16, 40, 32, ORDERLY_COAT, ORDERLY_COAT_DARK, 42)
    rect(image, 23, 20, 25, 32, ORDERLY_COAT_EDGE)  # the button strip
    for y in (22, 25, 28, 31):
        put(image, 24, y, hex_color("#8c8c82"))
    rect(image, 25, 22, 28, 25, ORDERLY_COAT_DARK)  # pocket
    rect(image, 25, 22, 28, 23, ORDERLY_COAT_EDGE)
    for x, y in ((21, 27), (22, 27), (21, 28), (22, 29), (20, 28)):
        put(image, x, y, hex_color("#7f4b3b"))
    rect(image, 20, 16, 28, 17, ORDERLY_COAT_EDGE)  # collar seen from above

    # Right arm (4x12x4 at 40,16): a white sleeve, the grey hand below it.
    rect(image, 40, 16, 56, 32, ORDERLY_COAT)
    worn(image, 40, 16, 56, 32, ORDERLY_COAT, ORDERLY_COAT_DARK, 43)
    rect(image, 40, 28, 56, 29, ORDERLY_COAT_EDGE)  # the cuff
    rect(image, 40, 29, 56, 32, ORDERLY_SKIN)
    rect(image, 48, 16, 52, 20, ORDERLY_SKIN)  # the palm, seen from below

    # Right leg (4x12x4 at 0,16): the hem of the coat, trousers, shoes.
    rect(image, 0, 16, 16, 32, ORDERLY_TROUSERS)
    worn(image, 0, 16, 16, 32, ORDERLY_TROUSERS, ORDERLY_TROUSERS_DARK, 44)
    rect(image, 0, 20, 16, 23, ORDERLY_COAT)
    rect(image, 0, 23, 16, 24, ORDERLY_COAT_EDGE)
    rect(image, 0, 29, 16, 32, ORDERLY_SHOES)
    rect(image, 8, 16, 12, 20, ORDERLY_SHOES)  # the sole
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
    Texture("textures/entity/orderly.png", draw_orderly, preview_scale=4),
    Texture("icon.png", draw_icon, preview_scale=1),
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
