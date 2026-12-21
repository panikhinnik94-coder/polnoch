#!/usr/bin/env python3
"""Generates the textures of the Institute's own blocks (stage 23) and their sample sheet.

    python tools/gen_env_textures.py            write the textures into src/main/resources and the sample sheet
    python tools/gen_env_textures.py --check    fail if a committed texture differs from what this script draws
    python tools/gen_env_textures.py --preview-only

The art direction is docs/ART.md, «Окружение»: a late-Soviet hospital left in a hurry. Every surface is drawn in
layers — the base colour, broad unevenness, 2-pixel mottle, grime, cracks, chips and worn edges — and every surface
has several variants (the block state picks one by position, so no pattern repeats block after block) and three
states of wear: intact, worn, ruined. Textures are 16x16, like the game's blocks and the mod's items.

A texture drawn by hand replaces the generated one: put the PNG at art/overrides/<its path under assets/polnoch>
(art/overrides/textures/block/institute/linoleum_brown_worn_0.png). This script then copies the override instead of
drawing and never writes over it; --check compares the committed texture with the override.

The sample sheet (build/previews/env_textures.png, CI prints it into the log) shows every texture enlarged and the
walls, floors and ceilings put together as a room would show them.
"""

from __future__ import annotations

import math

import argparse
import shutil
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Callable

import numpy as np
from PIL import Image, ImageDraw, ImageFont

sys.path.insert(0, str(Path(__file__).resolve().parent))
from envlib import (GLYPHS, RGB, S, Rand, blend, blob, canvas, clear, crack, draw_text, drips, finish, gradient_rows, hash_grid, mottle,  # noqa: E402
                    outline, put, ragged_rows, rect, ring_stain, scale, seed_of, shade_mask, speckle, text_width, tint_mask, unevenness,
                    value_noise)
from polnoch_tools import ASSETS, BUILD, ROOT, annotate  # noqa: E402

OVERRIDES = ROOT / "art" / "overrides"
FOLDER = "textures/block/institute"
WEARS = ("intact", "worn", "ruined")
# How many variants a surface has: the block state picks one by position (docs/ART.md: 3–6).
VARIANTS = 4


@dataclass(frozen=True)
class Texture:
    name: str  # under textures/block/institute, without .png
    draw: Callable[[], np.ndarray]  # an (16, 16, 4) uint8 array
    group: str  # the row of the sample sheet

    @property
    def path(self) -> str:
        return f"{FOLDER}/{self.name}.png"


TEXTURES: list[Texture] = []


def texture(name: str, group: str):
    def register(draw: Callable[[], np.ndarray]) -> Callable[[], np.ndarray]:
        TEXTURES.append(Texture(name, draw, group))
        return draw
    return register


def add(name: str, group: str, draw: Callable[[], np.ndarray]) -> None:
    TEXTURES.append(Texture(name, draw, group))


# --- Palette (docs/ART.md, «Окружение»: muted, nothing pure) -------------------------------------------------
# Not darker than this: the zone's darkness (world.fsh) sinks the dim pixels of a lit room to black, so a surface is
# grimy by its stains and its grey, not by being dark (the frames of the sample rooms, stage 23).

PAINT: dict[str, RGB] = {
    "green": (94, 114, 99),     # «больничная» зелень: zone A, the reception
    "ochre": (128, 112, 84),    # zone B, the wards
    "blue": (90, 104, 118),     # zone C, the operating block and the archive
    "gray": (102, 104, 99),     # the basement, the laboratory
}
WHITEWASH: RGB = (186, 180, 164)
PLASTER: RGB = (150, 143, 128)  # under the whitewash, where it came off
BASEBOARD: RGB = (58, 42, 32)
GRIME: RGB = (54, 50, 42)
RUST: RGB = (100, 66, 44)
WATER: RGB = (118, 102, 70)     # the tide line of a stain: yellow-brown
DAMP: RGB = (52, 60, 50)
CONCRETE: RGB = (118, 118, 113)
BRICK: RGB = (104, 66, 54)
SOOT: RGB = (34, 32, 30)
TILE: RGB = (176, 184, 180)
GROUT: RGB = (138, 142, 136)
LINOLEUM: dict[str, RGB] = {"brown": (112, 80, 64), "gray": (104, 108, 100)}
TERRAZZO: RGB = (132, 128, 118)
BRASS: RGB = (106, 92, 62)
STEEL: RGB = (102, 104, 106)


def wear_index(wear: str) -> int:
    return WEARS.index(wear)


# --- Walls -------------------------------------------------------------------------------------------------------

def paint_layer(image: np.ndarray, region: np.ndarray, color: RGB, seed: int, wear: int) -> None:
    """Oil paint: flat, a little thicker in places, brush marks running down."""
    tint_mask(image, region, color, 256)
    unevenness(image, seed, 10 + 6 * wear, 4, region)
    mottle(image, seed + 1, 266, 244, 120 + 140 * wear, region)
    # Brush marks: faint vertical streaks of thicker paint.
    rand = Rand(seed + 2)
    for _ in range(3):
        x = rand.between(1, S - 2)
        mask = np.zeros((S, S), dtype=bool)
        mask[:, x] = True
        shade_mask(image, mask & region, 262)


def whitewash_layer(image: np.ndarray, region: np.ndarray, seed: int, wear: int) -> None:
    """Whitewash over plaster: warm dirty white, uneven, dust settling in it."""
    tint_mask(image, region, WHITEWASH, 256)
    unevenness(image, seed, 12 + 6 * wear, 8, region)
    mottle(image, seed + 1, 262, 238, 140 + 160 * wear, region)


def peel(image: np.ndarray, rand: Rand, region: np.ndarray, under: RGB, count: int, size: tuple[int, int], margin: int = 1) -> np.ndarray:
    """Paint that came off in patches: the layer under it shows, with a darker rim of curled paint around it."""
    peeled = np.zeros((S, S), dtype=bool)
    for _ in range(count):
        cx = rand.between(margin + 2, S - 3 - margin)
        cy = rand.between(margin + 2, S - 3 - margin)
        rx = rand.between(*size)
        ry = rand.between(max(1, size[0] - 1), size[1])
        patch = blob(rand, S, S, cx, cy, rx, ry, 3) & region
        inside = np.zeros((S, S), dtype=bool)
        inside[margin:S - margin, margin:S - margin] = True
        peeled |= patch & inside
    rim = np.zeros_like(peeled)
    rim[1:, :] |= peeled[:-1, :]
    rim[:-1, :] |= peeled[1:, :]
    rim[:, 1:] |= peeled[:, :-1]
    rim[:, :-1] |= peeled[:, 1:]
    rim &= ~peeled & region
    tint_mask(image, peeled, under, 256)
    mottle(image, rand.next(), 270, 236, 400, peeled)
    shade_mask(image, rim, 196)
    return peeled


def wall_base(seed: int) -> np.ndarray:
    return canvas(WHITEWASH)


def flakes(image: np.ndarray, rand: Rand, region: np.ndarray, under: RGB, count: int) -> None:
    """Small flakes of paint gone (1–3 pixels, ragged), the layer under them showing."""
    for _ in range(count):
        x, y = rand.between(1, S - 3), rand.between(1, S - 3)
        mask = np.zeros((S, S), dtype=bool)
        mask[y, x] = True
        for _ in range(rand.between(0, 2)):
            mask[y + rand.below(2), x + rand.below(2)] = True
        tint_mask(image, mask & region, under, 200)


def draw_painted(paint: str, part: str, wear_name: str, variant: int) -> np.ndarray:
    """
    The two-coloured wall of the Institute: oil paint up to 1.5 m, a dark border line, whitewash above.
    low — the bottom metre: paint and a baseboard (2 px) at the floor;
    band — the second metre: paint in its lower half, the border line, whitewash in its upper half;
    high — whitewash only (drawn by draw_whitewash).
    """
    wear = wear_index(wear_name)
    seed = seed_of("painted", paint, part, wear_name, variant)
    rand = Rand(seed)
    color = PAINT[paint]
    image = canvas(WHITEWASH)
    ys = np.mgrid[0:S, 0:S][0]
    if part == "low":
        painted = ys < 14
        board = ys >= 14
    else:
        painted = ys >= 8
        board = np.zeros((S, S), dtype=bool)
    paint_layer(image, painted, color, seed, wear)
    if part == "band":
        white = ys <= 6
        whitewash_layer(image, white, seed + 7, wear)
        line = ys == 7
        tint_mask(image, line, scale(color, 150), 256)
        # The whitewash over the line is greyer: hands, shoulders and dust.
        gradient_rows(image, range(3, 7), GRIME, 0, 24 + 10 * wear, white)
    if part == "low":
        tint_mask(image, board, BASEBOARD, 256)
        shade_mask(image, ys == 14, 290)  # the lip of the baseboard catches the light
        mottle(image, seed + 9, 270, 232, 200, board, size=1)
        shade_mask(image, ys == 13, 228)  # its shadow on the paint
    if wear >= 1:
        # Scuffs at the height of shoes and gurney bumpers.
        scuff_rows = (9, 12) if part == "low" else (10, 13)
        for _ in range(1 + wear):
            y = rand.between(*scuff_rows)
            x = rand.between(1, S - 6)
            mask = np.zeros((S, S), dtype=bool)
            mask[y, x:x + rand.between(3, 5)] = True
            tint_mask(image, mask & painted, GRIME, 90)
        flakes(image, rand, painted, PLASTER, 1 + wear)
        if part == "low":
            # Dirt settles over the baseboard.
            gradient_rows(image, range(9, 14), GRIME, 0, 64 + 24 * wear, painted)
    if wear == 2:
        if part == "low":
            # Rising damp: a dark tide with a ragged edge; a piece of the baseboard gone.
            ragged_rows(image, seed + 11, 8, 13, DAMP, 76, 2)
            gap = rand.between(2, 10)
            rect(image, gap, 14, gap + rand.between(2, 4), 16, SOOT)
        under = PLASTER if rand.below(4) else BRICK
        peel(image, rand, painted, under, 1, (2, 4))
        if rand.below(2) == 0:
            crack(image, rand, rand.between(3, 12), 0 if part == "band" else 1, rand.between(5, 9), scale(color, 150), True)
    return finish(image)


def draw_whitewash(wear_name: str, variant: int) -> np.ndarray:
    """The wall above the paint: whitewash, grey with dust, yellow where water ran."""
    wear = wear_index(wear_name)
    seed = seed_of("whitewash", wear_name, variant)
    rand = Rand(seed)
    image = canvas(WHITEWASH)
    everywhere = np.ones((S, S), dtype=bool)
    whitewash_layer(image, everywhere, seed, wear)
    if wear >= 1:
        drips(image, rand, wear, WATER, 36 + 16 * wear, 0, S - 1)
        gradient_rows(image, range(0, 5), GRIME, 36, 0)
        if rand.below(3) == 0:
            ring_stain(image, rand, rand.between(4, 11), rand.between(4, 11), rand.between(3, 5), rand.between(2, 4), WATER, 50 + 20 * wear)
    if wear == 2:
        peel(image, rand, everywhere, PLASTER if rand.below(2) else CONCRETE, 1, (2, 4))
        if rand.below(2) == 0:
            crack(image, rand, rand.between(2, 13), 0, rand.between(6, 12), scale(WHITEWASH, 150), True)
    return finish(image)


def draw_tiled(wear_name: str, variant: int) -> np.ndarray:
    """Glazed wall tiles, 4 px (25 cm): pale, uneven glaze, grey grout; chipped in the operating block, gone in places."""
    wear = wear_index(wear_name)
    seed = seed_of("tiled", wear_name, variant)
    rand = Rand(seed)
    image = canvas(TILE)
    ys, xs = np.mgrid[0:S, 0:S]
    grout = (xs % 4 == 3) | (ys % 4 == 3)
    tiles = ~grout
    # Each tile its own shade of glaze.
    for ty in range(4):
        for tx in range(4):
            cell = (xs // 4 == tx) & (ys // 4 == ty) & tiles
            shade_mask(image, cell, 248 + rand.below(16))
            # The glint of the glaze in the corner; v0.5.1: brighter and two pixels long, so a dim light catches the
            # tiles before the plaster (the playtest of v0.5.0: «отсветы на кафеле»).
            put(image, tx * 4, ty * 4, scale(TILE, 286))
            put(image, tx * 4 + 1, ty * 4 + 1, scale(TILE, 266))
    tint_mask(image, grout, GROUT, 256)
    mottle(image, seed + 1, 262, 246, 60 + 80 * wear, tiles, size=1)
    if wear >= 1:
        tint_mask(image, grout, GRIME, 40 + 40 * wear)
        for _ in range(wear):
            tx, ty = rand.below(4), rand.below(4)
            # A crack across a tile, corner to corner.
            for i in range(3):
                put(image, tx * 4 + i, ty * 4 + (i if rand.below(2) else 2 - i), scale(GROUT, 160))
        for _ in range(wear * 2):
            tx, ty = rand.below(4), rand.below(4)
            put(image, tx * 4 + rand.below(3), ty * 4 + rand.below(3), CONCRETE)
    if wear == 2:
        # Tiles knocked off: the grey cement with the marks of the comb.
        for _ in range(rand.between(2, 4)):
            tx, ty = rand.below(4), rand.below(4)
            x0, y0 = tx * 4, ty * 4
            rect(image, x0, y0, x0 + 4, y0 + 4, scale(CONCRETE, 230))
            for row in range(4):
                if row % 2 == 0:
                    rect(image, x0, y0 + row, x0 + 4, y0 + row + 1, scale(CONCRETE, 196))
        drips(image, rand, 1, RUST, 70, 0, 12)
    return finish(image)


def draw_plaster(wear_name: str, variant: int) -> np.ndarray:
    """Whitewashed plaster (stores, stairs, the tunnel): uneven from the trowel; bricks show where it fell off."""
    wear = wear_index(wear_name)
    seed = seed_of("plaster", wear_name, variant)
    rand = Rand(seed)
    image = canvas(scale(WHITEWASH, 236))
    everywhere = np.ones((S, S), dtype=bool)
    unevenness(image, seed, 16 + 6 * wear, 4)
    mottle(image, seed + 1, 264, 234, 200 + 160 * wear, everywhere)
    if wear >= 1:
        gradient_rows(image, range(10, 16), GRIME, 0, 60 + 30 * wear)
        if rand.below(2) == 0:
            crack(image, rand, rand.between(2, 13), rand.between(0, 4), rand.between(4, 8), scale(WHITEWASH, 160), True)
    if wear == 2:
        cx, cy = rand.between(5, 10), rand.between(5, 10)
        hole = blob(rand, S, S, cx, cy, rand.between(3, 5), rand.between(3, 4), 3)
        inside = np.zeros((S, S), dtype=bool)
        inside[1:S - 1, 1:S - 1] = True
        hole &= inside
        ys, xs = np.mgrid[0:S, 0:S]
        mortar = (ys % 4 == 3) | (((xs + (ys // 4) % 2 * 4) % 8) == 7)
        tint_mask(image, hole, BRICK, 256)
        tint_mask(image, hole & mortar, (96, 88, 78), 256)
        mottle(image, seed + 3, 270, 232, 400, hole, size=1)
        rim = np.zeros_like(hole)
        rim[1:, :] |= hole[:-1, :]
        rim[:-1, :] |= hole[1:, :]
        rim[:, 1:] |= hole[:, :-1]
        rim[:, :-1] |= hole[:, 1:]
        shade_mask(image, rim & ~hole, 200)
    return finish(image)


def draw_padded(wear_name: str, variant: int) -> np.ndarray:
    """
    Stage 24, the padded room: quilted leatherette over the walls, yellowed white, a button where the stitches cross
    every 4 px; worn — grimy at the foot, rubbed shiny; ruined — slit open, the grey wadding showing.
    """
    wear = wear_index(wear_name)
    seed = seed_of("padded", wear_name, variant)
    rand = Rand(seed)
    image = canvas((176, 168, 146))
    ys, xs = np.mgrid[0:S, 0:S]
    # The quilting: diamonds, each a little puffed (lighter in the middle), the seams between them darker.
    u = (xs + ys + variant) % 8
    v = (xs - ys + 64 + variant) % 8
    seam = (u == 0) | (v == 0)
    puff = (np.minimum(u, 8 - u) + np.minimum(v, 8 - v))
    for level in range(1, 8):
        shade_mask(image, ~seam & (puff == level), 236 + 4 * level)
    tint_mask(image, seam, (128, 120, 102), 256)
    buttons = (u == 0) & (v == 0)
    tint_mask(image, buttons, (96, 88, 74), 256)
    mottle(image, seed + 1, 262, 240, 80 + 120 * wear, ~seam, size=1)
    if wear >= 1:
        gradient_rows(image, range(9, 16), GRIME, 0, 50 + 40 * wear)
        ring_stain(image, rand, rand.between(3, 12), rand.between(3, 12), 3, 2, WATER, 70 + 30 * wear, np.ones((S, S), dtype=bool))
    if wear == 2:
        # A slit along a seam, the wadding bulging out of it.
        x0, y0 = rand.between(3, 8), rand.between(3, 8)
        for i in range(5):
            put(image, x0 + i, y0 + i, (148, 150, 146))
            put(image, x0 + i + 1, y0 + i, (124, 126, 122))
        put(image, x0 + 2, y0 + 1, (172, 174, 170))
    return finish(image)


def draw_concrete(wear_name: str, variant: int) -> np.ndarray:
    """Cast concrete (the basement, the tunnel, the edges of floors): marks of the formwork boards, pores; rebar where it spalled."""
    wear = wear_index(wear_name)
    seed = seed_of("concrete", wear_name, variant)
    rand = Rand(seed)
    image = canvas(CONCRETE)
    everywhere = np.ones((S, S), dtype=bool)
    unevenness(image, seed, 14 + 6 * wear, 4)
    ys = np.mgrid[0:S, 0:S][0]
    # The joints of the formwork boards every 8 px.
    shade_mask(image, ys % 8 == 0, 232)
    speckle(image, seed + 1, [(scale(CONCRETE, 190), 30), (scale(CONCRETE, 150), 10)])
    mottle(image, seed + 2, 262, 238, 160 + 140 * wear, everywhere)
    if wear >= 1:
        drips(image, rand, 1 + wear, DAMP, 50 + 20 * wear, 0, S - 1)
    if wear == 2:
        cx, cy = rand.between(5, 10), rand.between(5, 10)
        spall = blob(rand, S, S, cx, cy, rand.between(2, 4), rand.between(2, 3), 3)
        tint_mask(image, spall, scale(CONCRETE, 170), 256)
        mottle(image, seed + 3, 280, 220, 600, spall, size=1)
        y = cy
        mask = np.zeros((S, S), dtype=bool)
        mask[y, max(1, cx - 3):min(S - 1, cx + 4)] = True
        tint_mask(image, mask & spall, RUST, 256)
        crack(image, rand, rand.between(2, 13), 0, rand.between(6, 12), scale(CONCRETE, 150), True)
    return finish(image)


# --- Floors (the top face) and ceilings (the bottom face of the same block) ----------------------------------------

def draw_linoleum(color_name: str, wear_name: str, variant: int) -> np.ndarray:
    """Sheet linoleum with a faint marbling; worn paths, black heel marks; torn in places down to the concrete."""
    wear = wear_index(wear_name)
    seed = seed_of("linoleum", color_name, wear_name, variant)
    rand = Rand(seed)
    base = LINOLEUM[color_name]
    image = canvas(base)
    everywhere = np.ones((S, S), dtype=bool)
    # The marbling: soft lighter veins.
    veins = value_noise(S, S, 4, seed) + value_noise(S, S, 8, seed + 1) // 2
    shade_mask(image, (veins > 230) & (veins < 250), 272)
    shade_mask(image, veins < 60, 242)
    mottle(image, seed + 2, 264, 240, 140 + 160 * wear, everywhere)
    if wear >= 1:
        # A worn path: the colour goes grey and dull.
        path = value_noise(S, S, 8, seed + 3) > 170 - 20 * wear
        tint_mask(image, path, (100, 94, 86), 26 + 16 * wear)
        for _ in range(2 + 2 * wear):
            x, y = rand.between(1, S - 4), rand.between(1, S - 2)
            mask = np.zeros((S, S), dtype=bool)
            mask[y, x:x + rand.between(1, 3)] = True
            tint_mask(image, mask, SOOT, 170)
    if wear == 2:
        cx, cy = rand.between(4, 11), rand.between(4, 11)
        tear = blob(rand, S, S, cx, cy, rand.between(2, 4), rand.between(2, 3), 3)
        inside = np.zeros((S, S), dtype=bool)
        inside[1:S - 1, 1:S - 1] = True
        tear &= inside
        tint_mask(image, tear, scale(CONCRETE, 210), 256)
        mottle(image, seed + 4, 270, 230, 500, tear, size=1)
        rim = np.zeros_like(tear)
        rim[1:, :] |= tear[:-1, :]
        rim[:, 1:] |= tear[:, :-1]
        shade_mask(image, rim & ~tear, 156)
        rim2 = np.zeros_like(tear)
        rim2[:-1, :] |= tear[1:, :]
        rim2[:, :-1] |= tear[:, 1:]
        shade_mask(image, rim2 & ~tear & ~rim, 300)  # the curled edge
    return finish(image)


def draw_floor_tile(wear_name: str, variant: int) -> np.ndarray:
    """«Метлахская» floor tile: small squares, brick-red and sand in a chequer, dark grout."""
    wear = wear_index(wear_name)
    seed = seed_of("floor_tile", wear_name, variant)
    rand = Rand(seed)
    red, sand, grout = (122, 88, 70), (146, 132, 108), (84, 74, 64)
    image = canvas(red)
    ys, xs = np.mgrid[0:S, 0:S]
    seams = (xs % 4 == 3) | (ys % 4 == 3)
    light = ((xs // 4 + ys // 4) % 2 == 0) & ~seams
    tint_mask(image, light, sand, 256)
    for ty in range(4):
        for tx in range(4):
            cell = (xs // 4 == tx) & (ys // 4 == ty) & ~seams
            shade_mask(image, cell, 244 + rand.below(24))
    tint_mask(image, seams, grout, 256)
    mottle(image, seed + 1, 262, 240, 100 + 120 * wear, ~seams, size=1)
    if wear >= 1:
        tint_mask(image, seams, GRIME, 80)
        dirt = value_noise(S, S, 8, seed + 2) > 170 - 30 * wear
        tint_mask(image, dirt & ~seams, GRIME, 40 + 20 * wear)
    if wear == 2:
        for _ in range(rand.between(1, 3)):
            tx, ty = rand.below(4), rand.below(4)
            rect(image, tx * 4, ty * 4, tx * 4 + 3, ty * 4 + 3, scale(CONCRETE, 200))
            put(image, tx * 4 + rand.below(3), ty * 4 + rand.below(3), scale(CONCRETE, 150))
        crack(image, rand, rand.between(1, 14), 0, rand.between(6, 14), SOOT, True)
    return finish(image)


def draw_terrazzo(wear_name: str, variant: int) -> np.ndarray:
    """«Мраморная крошка»: grey with dark and white chips, a brass strip along two edges (squares of a metre)."""
    wear = wear_index(wear_name)
    seed = seed_of("terrazzo", wear_name, variant)
    rand = Rand(seed)
    image = canvas(TERRAZZO)
    everywhere = np.ones((S, S), dtype=bool)
    unevenness(image, seed, 10, 8)
    speckle(image, seed + 1, [((82, 80, 74), 70), ((150, 146, 136), 46), ((124, 94, 78), 10), ((96, 100, 94), 30)])
    mottle(image, seed + 2, 262, 242, 80 + 140 * wear, everywhere)
    ys, xs = np.mgrid[0:S, 0:S]
    strip = (xs == 0) | (ys == 0)
    tint_mask(image, strip, BRASS, 256)
    shade_mask(image, (xs == 1) & (ys > 0) | (ys == 1) & (xs > 0), 236)
    if wear >= 1:
        dirt = value_noise(S, S, 8, seed + 3) > 160 - 30 * wear
        tint_mask(image, dirt & ~strip, GRIME, 36 + 20 * wear)
        tint_mask(image, strip, SOOT, 60)
    if wear == 2:
        crack(image, rand, rand.between(2, 13), 1, rand.between(8, 14), scale(TERRAZZO, 140), True, None, scale(TERRAZZO, 270))
        cx, cy = rand.between(4, 11), rand.between(4, 11)
        hole = blob(rand, S, S, cx, cy, 2, 2, 2) & ~strip
        tint_mask(image, hole, scale(CONCRETE, 170), 256)
        mottle(image, seed + 4, 280, 220, 600, hole, size=1)
    return finish(image)


def draw_concrete_floor(wear_name: str, variant: int) -> np.ndarray:
    """A concrete floor (the basement, the tunnel, stores): trowelled, oil stains, cracks; rubble where it broke."""
    wear = wear_index(wear_name)
    seed = seed_of("concrete_floor", wear_name, variant)
    rand = Rand(seed)
    image = canvas(scale(CONCRETE, 240))
    everywhere = np.ones((S, S), dtype=bool)
    unevenness(image, seed, 16 + 4 * wear, 8)
    speckle(image, seed + 1, [(scale(CONCRETE, 150), 30), (scale(CONCRETE, 290), 20)])
    mottle(image, seed + 2, 264, 236, 180 + 140 * wear, everywhere)
    if wear >= 1:
        cx, cy = rand.between(4, 11), rand.between(4, 11)
        stain = blob(rand, S, S, cx, cy, rand.between(2, 4), rand.between(2, 3), 3)
        tint_mask(image, stain, SOOT, 70 + 30 * wear)
    if wear == 2:
        crack(image, rand, rand.between(2, 13), 0, S, scale(CONCRETE, 130), True)
        if rand.below(2) == 0:
            crack(image, rand, 0, rand.between(2, 13), S, scale(CONCRETE, 130), False)
        speckle(image, seed + 3, [(scale(CONCRETE, 200), 60), (scale(CONCRETE, 130), 50)])
    return finish(image)


def draw_steel_floor(wear_name: str, variant: int) -> np.ndarray:
    """Checker plate: raised diamonds in rows; rust spreads from the edges and the joints."""
    wear = wear_index(wear_name)
    seed = seed_of("steel_floor", wear_name, variant)
    rand = Rand(seed)
    image = canvas(STEEL)
    everywhere = np.ones((S, S), dtype=bool)
    unevenness(image, seed, 10, 8)
    ys, xs = np.mgrid[0:S, 0:S]
    # The diamonds: a light pixel with its shadow, two directions in turn.
    row = ys // 4
    lit = ((xs + 2 * (row % 2)) % 4 == 1) & (ys % 4 == 1)
    shadow = ((xs + 2 * (row % 2)) % 4 == 2) & (ys % 4 == 2)
    shade_mask(image, lit, 320)
    shade_mask(image, shadow, 176)
    shade_mask(image, (xs == 0) | (ys == 0), 200)
    mottle(image, seed + 1, 262, 240, 80 + 100 * wear, everywhere)
    if wear >= 1:
        rust = value_noise(S, S, 4, seed + 2) > 200 - 30 * wear
        tint_mask(image, rust, RUST, 70 + 30 * wear)
    if wear == 2:
        speckle(image, seed + 3, [(scale(RUST, 150), 80), (scale(RUST, 230), 60)])
    return finish(image)


def draw_ceiling(wear_name: str, variant: int) -> np.ndarray:
    """A whitewashed ceiling: grey with dust, yellow rings where the floor above leaked; peeled down to the slab."""
    wear = wear_index(wear_name)
    seed = seed_of("ceiling", wear_name, variant)
    rand = Rand(seed)
    image = canvas(scale(WHITEWASH, 244))
    everywhere = np.ones((S, S), dtype=bool)
    unevenness(image, seed, 12 + 6 * wear, 8)
    mottle(image, seed + 1, 262, 236, 140 + 160 * wear, everywhere)
    if wear >= 1:
        ring_stain(image, rand, rand.between(4, 11), rand.between(4, 11), rand.between(3, 6), rand.between(3, 5), WATER, 80 + 30 * wear)
    if wear == 2:
        peel(image, rand, everywhere, CONCRETE, 1, (2, 4))
        crack(image, rand, rand.between(1, 14), 0, S, scale(WHITEWASH, 150), True)
    return finish(image)


def draw_ceiling_panel(wear_name: str, variant: int) -> np.ndarray:
    """
    A suspended ceiling seen from below: four mineral panels (8 px, 50 cm) in a grid of light T-bars along two edges,
    fissured and pinholed; brown rings where water came through, a sagging panel, a broken corner.
    """
    wear = wear_index(wear_name)
    seed = seed_of("ceiling_panel", wear_name, variant)
    rand = Rand(seed)
    panel = (158, 154, 142)
    image = canvas(panel)
    ys, xs = np.mgrid[0:S, 0:S]
    bars = (xs % 8 == 0) | (ys % 8 == 0)
    inner = ~bars
    for py in range(2):
        for px in range(2):
            cell = (xs // 8 == px) & (ys // 8 == py) & inner
            shade_mask(image, cell, 244 + rand.below(18))
    # The fissures of the mineral board: short dark dashes, and pinholes on a grid.
    pin = (xs % 2 == 1) & (ys % 3 == 1) & inner & (hash_grid(S, S, seed + 1) % 3 == 0)
    shade_mask(image, pin, 214)
    mottle(image, seed + 2, 260, 240, 100 + 100 * wear, inner, size=1)
    tint_mask(image, bars, (136, 136, 132), 256)
    if wear >= 1:
        px, py = rand.below(2), rand.below(2)
        ring_stain(image, rand, px * 8 + 4, py * 8 + 4, 3, 3, WATER, 90 + 40 * wear, (xs // 8 == px) & (ys // 8 == py) & inner)
        dirt = value_noise(S, S, 4, seed + 3) > 180 - 30 * wear
        tint_mask(image, dirt & inner, GRIME, 30 + 20 * wear)
    if wear == 2:
        px, py = rand.below(2), rand.below(2)
        sag = (xs // 8 == px) & (ys // 8 == py) & inner
        shade_mask(image, sag, 196)
        x0, y0 = px * 8 + 1 + rand.below(2) * 4, py * 8 + 1 + rand.below(2) * 4
        rect(image, x0, y0, x0 + 3, y0 + 3, (24, 24, 24))  # a broken corner: the dark above the grid
    return finish(image)


def draw_panel_back() -> np.ndarray:
    """The back of a ceiling panel, seen only through a gap in the grid: dusty brown fibre board."""
    seed = seed_of("panel_back")
    image = canvas((70, 64, 56))
    mottle(image, seed, 264, 230, 300, np.ones((S, S), dtype=bool))
    return finish(image)


add("panel_back", "ceilings: suspended", draw_panel_back)


# --- Registration of the surfaces -------------------------------------------------------------------------------

for _wear in WEARS:
    for _v in range(VARIANTS):
        for _paint in PAINT:
            for _part in ("low", "band"):
                add(f"painted_{_paint}_{_part}_{_wear}_{_v}", "walls: painted",
                    lambda p=_paint, q=_part, w=_wear, v=_v: draw_painted(p, q, w, v))
        add(f"whitewash_{_wear}_{_v}", "walls: whitewash", lambda w=_wear, v=_v: draw_whitewash(w, v))
        add(f"tiled_{_wear}_{_v}", "walls: tiles", lambda w=_wear, v=_v: draw_tiled(w, v))
        add(f"plaster_{_wear}_{_v}", "walls: plaster", lambda w=_wear, v=_v: draw_plaster(w, v))
        add(f"concrete_{_wear}_{_v}", "walls: concrete", lambda w=_wear, v=_v: draw_concrete(w, v))
        add(f"padded_{_wear}_{_v}", "walls: padded", lambda w=_wear, v=_v: draw_padded(w, v))
        for _color in LINOLEUM:
            add(f"linoleum_{_color}_{_wear}_{_v}", "floors: linoleum", lambda c=_color, w=_wear, v=_v: draw_linoleum(c, w, v))
        add(f"floor_tile_{_wear}_{_v}", "floors: tile", lambda w=_wear, v=_v: draw_floor_tile(w, v))
        add(f"terrazzo_{_wear}_{_v}", "floors: terrazzo", lambda w=_wear, v=_v: draw_terrazzo(w, v))
        add(f"concrete_floor_{_wear}_{_v}", "floors: concrete", lambda w=_wear, v=_v: draw_concrete_floor(w, v))
        add(f"steel_floor_{_wear}_{_v}", "floors: steel", lambda w=_wear, v=_v: draw_steel_floor(w, v))
        add(f"ceiling_{_wear}_{_v}", "ceilings", lambda w=_wear, v=_v: draw_ceiling(w, v))
        add(f"ceiling_panel_{_wear}_{_v}", "ceilings: suspended", lambda w=_wear, v=_v: draw_ceiling_panel(w, v))


# --- Lamps (stage 23: the light sources of the rooms; stage 22's light field, stage 9's flicker) ------------------

ENAMEL: RGB = (150, 150, 142)
LIT_WHITE: RGB = (236, 244, 246)
LIT_CORE: RGB = (255, 255, 255)
GLASS_OFF: RGB = (118, 122, 120)


def draw_lamp_housing() -> np.ndarray:
    """The steel body of a fixture: white enamel gone grey, a seam, two screws, rust at the edges."""
    seed = seed_of("lamp_housing")
    image = canvas(ENAMEL)
    unevenness(image, seed, 10, 4)
    mottle(image, seed + 1, 262, 236, 260, np.ones((S, S), dtype=bool))
    ys, xs = np.mgrid[0:S, 0:S]
    shade_mask(image, (ys == 0) | (ys == S - 1), 180)
    put(image, 3, 7, (70, 70, 66))
    put(image, 12, 7, (70, 70, 66))
    speckle(image, seed + 2, [(RUST, 30)], (xs == 0) | (xs == S - 1) | (ys == S - 1))
    return finish(image)


def draw_tube(lit: bool) -> np.ndarray:
    """A fluorescent fixture from below: two tubes along x behind a cracked prismatic grid; lit — they glare."""
    seed = seed_of("tube", lit)
    image = canvas(ENAMEL)
    ys, xs = np.mgrid[0:S, 0:S]
    rect(image, 1, 3, 15, 13, (58, 60, 58))
    for y in (5, 10):
        rect(image, 1, y - 1, 15, y + 1, LIT_WHITE if lit else GLASS_OFF)
        rect(image, 1, y, 15, y + 1, LIT_CORE if lit else scale(GLASS_OFF, 230))
        # The dark ends of an old tube.
        put(image, 1, y - 1, (60, 58, 52))
        put(image, 1, y, (60, 58, 52))
        put(image, 14, y, (90, 86, 76) if not lit else (210, 214, 210))
    grid = (xs % 3 == 0) & (ys >= 3) & (ys < 13) & (xs > 0) & (xs < 15)
    shade_mask(image, grid, 210 if lit else 170)
    if lit:
        glow = (ys >= 3) & (ys < 13) & ~grid & (image[:, :, 0] < 120)
        tint_mask(image, glow, (196, 206, 210), 256)
    shade_mask(image, (xs == 0) | (xs == 15) | (ys <= 1) | (ys >= 14), 200)
    return finish(image)


def draw_plafond(lit: bool) -> np.ndarray:
    """A milk-glass «таблетка» from below: a disc, a dark rim, the shadows of dead flies inside."""
    seed = seed_of("plafond", lit)
    rand = Rand(seed)
    image = clear()
    ys, xs = np.mgrid[0:S, 0:S]
    d2 = (xs * 2 - 15) ** 2 + (ys * 2 - 15) ** 2
    disc = d2 <= 13 * 13
    rim = disc & (d2 > 11 * 11)
    glass = (236, 238, 230) if lit else (150, 150, 140)
    tint_mask(image, disc, glass, 256)
    image[disc, 3] = 255
    shade_mask(image, rim, 150 if not lit else 200)
    if lit:
        core = d2 <= 6 * 6
        tint_mask(image, core, LIT_CORE, 256)
    for _ in range(4):
        x, y = rand.between(5, 10), rand.between(5, 10)
        put(image, x, y, (60, 56, 46) if not lit else (150, 140, 110))
    return finish(image)


def draw_plafond_side(lit: bool) -> np.ndarray:
    """The rim of the plafond from the side: a band of glass under a steel ring."""
    image = clear()
    rect(image, 0, 12, 16, 16, (236, 238, 228) if lit else (140, 140, 132))
    rect(image, 0, 11, 16, 12, (84, 84, 80))
    return finish(image)


def draw_panel_lamp(lit: bool) -> np.ndarray:
    """A lamp in the suspended ceiling: the grid of the panels around a diffuser with two tubes behind it."""
    image = canvas((158, 154, 142))
    ys, xs = np.mgrid[0:S, 0:S]
    bars = (xs % 8 == 0) | (ys % 8 == 0)
    rect(image, 2, 2, 15, 15, (226, 234, 236) if lit else (128, 130, 126))
    for y in (5, 11):
        rect(image, 2, y, 15, y + 1, LIT_CORE if lit else (104, 106, 102))
    grid = ((xs % 2 == 0) | (ys % 2 == 0)) & (xs >= 2) & (xs < 15) & (ys >= 2) & (ys < 15)
    shade_mask(image, grid, 236 if lit else 214)
    tint_mask(image, (xs == 0) | (ys == 0), (136, 136, 132), 256)
    shade_mask(image, (xs == 1) | (ys == 1) | (xs == 15) | (ys == 15), 170)
    return finish(image)


def draw_alarm(lit: bool) -> np.ndarray:
    """An alarm lamp: red glass in a wire cage (the scripts light it when the alarm rings)."""
    image = clear()
    ys, xs = np.mgrid[0:S, 0:S]
    d2 = (xs * 2 - 15) ** 2 + (ys * 2 - 15) ** 2
    disc = d2 <= 11 * 11
    tint_mask(image, disc, (250, 120, 90) if lit else (96, 34, 30), 256)
    image[disc, 3] = 255
    if lit:
        tint_mask(image, d2 <= 5 * 5, (255, 220, 190), 256)
    cage = disc & ((xs == 7) | (xs == 8) | (ys == 7) | (ys == 8) | (d2 > 9 * 9))
    tint_mask(image, cage, (40, 40, 40), 256)
    return finish(image)


def draw_signal(lit: bool) -> np.ndarray:
    """A small signal lamp on a panel (the light of a fuse box): a lens in a black bezel."""
    image = canvas((54, 56, 54))
    mottle(image, seed_of("signal"), 264, 236, 200, np.ones((S, S), dtype=bool))
    ys, xs = np.mgrid[0:S, 0:S]
    d2 = (xs * 2 - 15) ** 2 + (ys * 2 - 15) ** 2
    rect(image, 3, 3, 13, 13, (30, 30, 30))
    lens = d2 <= 7 * 7
    tint_mask(image, lens, (210, 255, 170) if lit else (60, 78, 56), 256)
    if lit:
        tint_mask(image, d2 <= 3 * 3, (250, 255, 240), 256)
    return finish(image)


add("lamp_housing", "lamps", draw_lamp_housing)
for _lit in (False, True):
    _state = "on" if _lit else "off"
    add(f"tube_{_state}", "lamps", lambda l=_lit: draw_tube(l))
    add(f"plafond_{_state}", "lamps", lambda l=_lit: draw_plafond(l))
    add(f"plafond_side_{_state}", "lamps", lambda l=_lit: draw_plafond_side(l))
    add(f"panel_lamp_{_state}", "lamps", lambda l=_lit: draw_panel_lamp(l))
    add(f"alarm_{_state}", "lamps", lambda l=_lit: draw_alarm(l))
    add(f"signal_{_state}", "lamps", lambda l=_lit: draw_signal(l))


# --- Details --------------------------------------------------------------------------------------------------------

IRON: RGB = (116, 116, 110)   # «серебрянка» over cast iron
DARK_IRON: RGB = (48, 46, 44)


def draw_radiator_front() -> np.ndarray:
    """Cast-iron sections, silver paint coming off, rust running from the valve."""
    seed = seed_of("radiator_front")
    rand = Rand(seed)
    image = canvas(IRON)
    ys, xs = np.mgrid[0:S, 0:S]
    gaps = (xs % 3 == 2)
    shade_mask(image, gaps, 120)
    shade_mask(image, (xs % 3 == 0) & ~gaps, 292)
    shade_mask(image, (ys <= 1) | (ys >= 14), 170)
    mottle(image, seed + 1, 266, 230, 300, ~gaps, size=1)
    speckle(image, seed + 2, [(RUST, 70), (DARK_IRON, 40)])
    drips(image, rand, 2, RUST, 120, 2, 15)
    return finish(image)


def draw_radiator_side() -> np.ndarray:
    seed = seed_of("radiator_side")
    image = canvas(scale(IRON, 230))
    mottle(image, seed, 266, 230, 300, np.ones((S, S), dtype=bool), size=1)
    speckle(image, seed + 1, [(RUST, 60), (DARK_IRON, 40)])
    return finish(image)


def draw_pipe() -> np.ndarray:
    """A pipe along x: grey paint, a lighter top, the dark underside, rust at the joint."""
    seed = seed_of("pipe")
    image = canvas((104, 106, 102))
    ys = np.mgrid[0:S, 0:S][0]
    for y in range(S):
        shade = 300 - abs(y - 5) * 22
        shade_mask(image, ys == y, max(120, shade))
    mottle(image, seed, 266, 230, 220, np.ones((S, S), dtype=bool), size=1)
    xs = np.mgrid[0:S, 0:S][1]
    joint = (xs == 7) | (xs == 8)
    tint_mask(image, joint, RUST, 150)
    speckle(image, seed + 1, [(RUST, 40)])
    return finish(image)


def draw_vent_grille() -> np.ndarray:
    """A ventilation grille: white-painted louvres, dust and soot blown out over them."""
    seed = seed_of("vent")
    image = canvas((140, 140, 134))
    ys, xs = np.mgrid[0:S, 0:S]
    slots = (ys % 2 == 1) & (xs >= 2) & (xs <= 13) & (ys >= 2) & (ys <= 13)
    tint_mask(image, slots, (22, 22, 22), 256)
    shade_mask(image, (xs == 0) | (ys == 0), 280)
    shade_mask(image, (xs == 15) | (ys == 15), 170)
    gradient_rows(image, range(0, 8), SOOT, 120, 0, ~slots)
    mottle(image, seed, 264, 232, 200, ~slots, size=1)
    return finish(image)


def draw_fixture(kind: str) -> np.ndarray:
    """Small things on the wall: a switch, a socket, a fire bell, a clock that stopped at midnight."""
    image = clear()
    if kind == "switch":
        rect(image, 5, 4, 11, 12, (190, 184, 168))
        rect(image, 7, 6, 9, 10, (60, 54, 46))
        put(image, 7, 6, (120, 112, 96))
        shade_mask(image, (np.mgrid[0:S, 0:S][0] == 11) & (image[:, :, 3] > 0), 200)
    elif kind == "socket":
        rect(image, 5, 4, 11, 12, (52, 48, 44))
        rect(image, 6, 5, 10, 11, (66, 62, 56))
        put(image, 7, 8, (10, 10, 10))
        put(image, 8, 8, (10, 10, 10))
    elif kind == "bell":
        ys, xs = np.mgrid[0:S, 0:S]
        d2 = (xs * 2 - 15) ** 2 + (ys * 2 - 15) ** 2
        dome = d2 <= 11 * 11
        tint_mask(image, dome, (132, 40, 34), 256)
        image[dome, 3] = 255
        tint_mask(image, d2 <= 3 * 3, (70, 22, 20), 256)
        shade_mask(image, dome & (xs + ys < 12), 300)
    elif kind == "clock":
        ys, xs = np.mgrid[0:S, 0:S]
        d2 = (xs * 2 - 15) ** 2 + (ys * 2 - 15) ** 2
        face = d2 <= 14 * 14
        tint_mask(image, face, (196, 190, 172), 256)
        image[face, 3] = 255
        shade_mask(image, face & (d2 > 12 * 12), 110)
        for x, y in ((7, 2), (8, 2), (13, 7), (13, 8), (7, 13), (8, 13), (2, 7), (2, 8)):
            put(image, x, y, (40, 38, 34))
        # Both hands up: midnight.
        for y in range(3, 8):
            put(image, 7, y, (24, 22, 20))
            put(image, 8, y, (24, 22, 20))
        put(image, 7, 8, (24, 22, 20))
        crack_rand = Rand(seed_of("clock_crack"))
        crack(image, crack_rand, 10, 3, 7, (110, 106, 96), True, face)
    return finish(image)


def draw_window(kind: str, part: str) -> np.ndarray:
    """
    A window two blocks high: a wooden frame, its glass painted over from inside (brush strokes, a scratched patch the
    dark shows through), bars outside; boarded — planks nailed across.
    """
    seed = seed_of("window", kind, part)
    rand = Rand(seed)
    image = canvas(WHITEWASH)
    whitewash_layer(image, np.ones((S, S), dtype=bool), seed, 1)
    ys, xs = np.mgrid[0:S, 0:S]
    frame = (xs >= 1) & (xs <= 14) & ((ys >= 1) if part == "upper" else (ys <= 14))
    tint_mask(image, frame, (150, 146, 132), 256)
    glass_top, glass_bottom = (2, 15) if part == "upper" else (0, 13)
    glass = (xs >= 2) & (xs <= 13) & (ys >= glass_top) & (ys <= glass_bottom) & (xs != 7) & (xs != 8)
    tint_mask(image, glass, (176, 178, 168), 256)
    strokes = value_noise(S, S, 2, seed + 1, None, None)
    shade_mask(image, glass & (strokes > 170), 236)
    # Where the paint was scratched off: the dark behind.
    cx, cy = rand.between(4, 11), rand.between(5, 10)
    scratch = blob(rand, S, S, cx, cy, 2, 1, 2) & glass
    tint_mask(image, scratch, (14, 16, 18), 256)
    tint_mask(image, (xs == 7) | (xs == 8), (122, 118, 106), 256)
    if part == "lower":
        tint_mask(image, (ys >= 14) & (xs >= 1) & (xs <= 14), (128, 124, 112), 256)  # the sill
    if kind == "broken":
        # v0.6.1, the landmark of the laboratory: the paint and the glass are gone but for shards in the frame — the
        # polar night shows through, snow flies in, a drift of it lies on the sill; the bars outside hold.
        hole = glass & ~((ys == glass_top) | (ys == glass_bottom) | (xs == 2) | (xs == 13))
        jag = value_noise(S, S, 3, seed + 7, None, None)
        shards = glass & ~hole | (glass & (jag > 205))
        night = hole & ~shards
        tint_mask(image, night, (12, 16, 26), 256)
        sky = value_noise(S, S, 4, seed + 9, None, None)
        tint_mask(image, night & (sky > 168), (22, 28, 44), 256)
        tint_mask(image, shards, (150, 160, 162), 256)
        shade_mask(image, shards & (jag > 230), 280)
        for _ in range(9 if part == "upper" else 6):
            x, y = rand.between(3, 12), rand.between(glass_top + 1, glass_bottom - 1)
            if night[y, x]:
                put(image, x, y, (214, 222, 228))
        if part == "lower":
            drift = (ys >= 11) & (ys <= 14) & (xs >= 2) & (xs <= 13) & (ys >= 11 + (np.abs(xs - 7.5) / 3).astype(int))
            tint_mask(image, drift, (226, 232, 236), 256)
            shade_mask(image, drift & (ys == 14), 220)
        bars = ((xs == 3) | (xs == 12) | (xs == 7)) & ~((ys == 15) & (part == "lower"))
        tint_mask(image, bars & ~shards, (34, 34, 36), 256)
    elif kind == "boarded":
        for y0 in ((2, 8) if part == "upper" else (3, 9)):
            board = (ys >= y0) & (ys <= y0 + 3) & (xs >= 0)
            tint_mask(image, board, (104, 84, 60), 256)
            shade_mask(image, board & (ys == y0 + 3), 180)
            mottle(image, seed + y0, 266, 230, 300, board, size=1)
            put(image, 2, y0 + 1, (40, 36, 30))
            put(image, 13, y0 + 2, (40, 36, 30))
    else:
        bars = ((xs == 3) | (xs == 12)) & ~((ys == 15) & (part == "lower"))
        tint_mask(image, bars, (40, 40, 40), 256)
    return finish(image)


def draw_code_plate(color: str) -> np.ndarray:
    """A coloured steel plate by the buttons of a code lock (the colours are the code: they must stay clear)."""
    colors = {"red": (150, 50, 40), "green": (70, 130, 60), "blue": (50, 76, 140), "yellow": (190, 160, 50)}
    seed = seed_of("code_plate", color)
    image = canvas((70, 72, 70))
    mottle(image, seed, 262, 236, 200, np.ones((S, S), dtype=bool), size=1)
    rect(image, 3, 3, 13, 13, colors[color])
    mottle(image, seed + 1, 266, 230, 200, np.ones((S, S), dtype=bool), size=1)
    for x, y in ((1, 1), (14, 1), (1, 14), (14, 14)):
        put(image, x, y, (36, 36, 36))
    return finish(image)


add("radiator_front", "details", draw_radiator_front)
add("radiator_side", "details", draw_radiator_side)
add("pipe", "details", draw_pipe)
add("vent_grille", "details", draw_vent_grille)
for _kind in ("switch", "socket", "bell", "clock"):
    add(f"fixture_{_kind}", "details", lambda k=_kind: draw_fixture(k))
for _kind in ("painted", "boarded", "broken"):
    for _part in ("lower", "upper"):
        add(f"window_{_kind}_{_part}", "details", lambda k=_kind, p=_part: draw_window(k, p))
for _color in ("red", "green", "blue", "yellow"):
    add(f"code_plate_{_color}", "details", lambda c=_color: draw_code_plate(c))


# --- Marks over walls and floors (no naturalism: rust, soot, damp, dark spots of no telling what) -----------------

def draw_floor_mark(mark: str, variant: int) -> np.ndarray:
    seed = seed_of("floor_mark", mark, variant)
    rand = Rand(seed)
    image = clear()
    ys, xs = np.mgrid[0:S, 0:S]
    if mark == "dirt":
        field = value_noise(S, S, 4, seed) + value_noise(S, S, 2, seed + 1) // 3
        mask = field > 170
        tint_mask(image, mask, GRIME, 256)
        image[mask, 3] = 150 + (field[mask] - 170)
    elif mark == "stain":
        stain = blob(rand, S, S, rand.between(6, 9), rand.between(6, 9), rand.between(4, 6), rand.between(3, 5), 4)
        tint_mask(image, stain, (30, 24, 22), 256)
        image[stain, 3] = 200
        rim = stain & ~blob(rand, S, S, 8, 8, 3, 3, 4)
        image[rim, 3] = 230
        for _ in range(3):
            x, y = rand.between(1, 14), rand.between(1, 14)
            put(image, x, y, (30, 24, 22), 190)
    elif mark == "drag":
        # Two dark streaks along z (the block state turns them), smeared, uneven: something was dragged.
        for x0 in (5, 10):
            for y in range(S):
                x = x0 + (1 if (y + variant * 3) % 7 == 0 else 0)
                put(image, x, y, (44, 38, 34), 170 + rand.below(60))
                if rand.below(3) == 0:
                    put(image, x + 1, y, (54, 48, 42), 110)
    elif mark == "scratches":
        for _ in range(5):
            x, y = rand.between(1, 12), rand.between(1, 14)
            for i in range(rand.between(3, 6)):
                put(image, x + i, y - i // 3, (160, 154, 140), 170)
    elif mark == "debris":
        for _ in range(9):
            x, y = rand.between(1, 13), rand.between(1, 13)
            color = rand.pick([WHITEWASH, scale(WHITEWASH, 200), (158, 154, 142), CONCRETE])
            rect(image, x, y, x + rand.between(1, 3), y + rand.between(1, 2), color)
            put(image, x, y + 1, scale(color, 150))
        speckle(image, seed + 1, [(scale(WHITEWASH, 220), 50)])
        image[:, :, 3] = np.where(image[:, :, 0:3].sum(axis=2) > 0, 255, 0)
    elif mark == "papers":
        for _ in range(3):
            x, y = rand.between(1, 9), rand.between(1, 10)
            w, h = rand.between(4, 6), rand.between(3, 5)
            rect(image, x, y, x + w, y + h, (180, 176, 160))
            for line in range(y + 1, y + h - 1, 2):
                rect(image, x + 1, line, x + w - 1, line + 1, (120, 118, 112))
            shade_mask(image, (ys == y + h - 1) & (xs >= x) & (xs < x + w), 210)
    # v0.5.1 (the playtest of v0.5.0: the ward looked empty): what was dropped when something happened here.
    elif mark == "linen":
        # A sheet pulled off a bed, crumpled on the floor: pale, its folds darker.
        sheet = blob(rand, S, S, rand.between(7, 8), rand.between(7, 8), 7, rand.between(5, 6), 4)
        tint_mask(image, sheet, (190, 192, 184), 256)
        image[sheet, 3] = 245
        folds = value_noise(S, S, 3, seed + 2)
        shade_mask(image, sheet & (folds > 168), 205)
        shade_mask(image, sheet & (folds > 200), 180)
        edge = sheet & ~blob(rand, S, S, 8, 8, 5, 3, 4)
        shade_mask(image, edge & (ys > 8), 214)
    elif mark == "pills":
        # A jar knocked over and the pills rolled out of it.
        jx, jy = rand.between(2, 9), rand.between(3, 11)
        rect(image, jx, jy, jx + 4, jy + 2, (120, 74, 30))
        rect(image, jx, jy, jx + 1, jy + 2, (200, 198, 190))
        put(image, jx + 2, jy, (164, 108, 52))
        for _ in range(8 + variant * 3):
            x, y = rand.between(1, 14), rand.between(1, 14)
            color = rand.pick([(222, 220, 210), (222, 220, 210), (206, 182, 92)])
            put(image, x, y, color, 250)
            if rand.below(3) == 0:
                put(image, x + 1, y, scale(color, 210), 250)
    elif mark == "tray":
        # A kidney dish turned over, the instruments out of it.
        cx, cy = rand.between(6, 9), rand.between(6, 9)
        dish = blob(rand, S, S, cx, cy, 5, 3, 2) & ~blob(rand, S, S, cx, cy - 2, 3, 2, 1)
        tint_mask(image, dish, STEEL, 256)
        image[dish, 3] = 250
        shade_mask(image, dish & (ys >= cy + 1), 190)
        for _ in range(2):
            x, y = rand.between(1, 10), rand.between(1, 14)
            for i in range(rand.between(4, 6)):
                put(image, x + i, y - i // 3, (156, 160, 162), 240)
        x, y = rand.between(10, 13), rand.between(2, 12)
        rect(image, x, y, x + 2, y + 2, (216, 214, 206), 240)
    elif mark.startswith("stripe_"):
        # A stripe of floor paint along z (the block state turns it), 4 px wide in the middle of the block; worn by feet.
        color = STRIPES[mark[len("stripe_"):]]
        band = (xs >= 6) & (xs <= 9)
        tint_mask(image, band, color, 256)
        image[band, 3] = 235
        mottle(image, seed + 1, 262, 236, 160, band, size=1)
        for _ in range(3 + variant * 2):
            x, y = rand.between(6, 9), rand.between(0, 15)
            image[y, x, 3] = rand.pick([0, 90, 140])
        shade_mask(image, band & ((xs == 6) | (xs == 9)), 226)
    elif mark == "doll":
        # v0.6.4 (the hospital's own traps, «шкаф с сигнальной куклой внутри»): a rag doll's leg and a limp arm out from
        # under the door of a locker — the top of the texture is the locker's side (the round turns the mark to it). The
        # cloth is pale and grubby, the shoe black with a strap; the hem of the dress shows at the edge.
        cloth, hem, shoe = (196, 182, 160), (120, 46, 40), (26, 24, 26)
        lx = 5 + variant * 4
        leg = (xs >= lx) & (xs <= lx + 2) & (ys >= 0) & (ys <= 8)
        tint_mask(image, leg, cloth, 256)
        image[leg, 3] = 250
        shade_mask(image, leg & (xs == lx + 2), 200)
        rect(image, lx - 1, 0, lx + 4, 2, hem, 250)
        for x in range(lx - 1, lx + 4):
            if (x + variant) % 2 == 0:
                put(image, x, 2, scale(hem, 180), 250)
        rect(image, lx - 1, 9, lx + 3, 12, shoe, 255)
        put(image, lx + 3, 11, shoe, 255)
        rect(image, lx - 1, 10, lx + 3, 11, (70, 66, 70), 255)
        # The arm: thinner, lying out the other side, the stitched mitten of a hand at its end.
        ax = 11 - variant * 8
        for y in range(0, 6):
            put(image, ax + (1 if y > 3 else 0), y, cloth, 245)
            put(image, ax + 1 + (1 if y > 3 else 0), y, scale(cloth, 210), 245)
        rect(image, ax + 1, 6, ax + 4, 8, scale(cloth, 230), 250)
        put(image, ax + 2, 7, (88, 70, 62), 250)
        # Grime on the cloth: it has lain on hospital floors.
        speckle_mask = leg & (value_noise(S, S, 2, seed + 3) > 190)
        shade_mask(image, speckle_mask, 170)
    elif mark == "footprints":
        # Shoe prints along z (the block state turns them): somebody went this way in a hurry, on wet soles.
        for x0, y0 in ((4, 1), (9, 9)):
            sole = (xs >= x0) & (xs <= x0 + 2) & (ys >= y0) & (ys <= y0 + 3)
            heel = (xs >= x0) & (xs <= x0 + 2) & (ys >= y0 + 5) & (ys <= y0 + 6)
            tint_mask(image, sole | heel, (48, 44, 38), 256)
            image[sole | heel, 3] = 120 + variant * 30
            shade_mask(image, (sole | heel) & (xs == x0 + 1), 230)
    return finish(image)


def draw_wall_mark(mark: str, variant: int) -> np.ndarray:
    seed = seed_of("wall_mark", mark, variant)
    rand = Rand(seed)
    image = clear()
    ys, xs = np.mgrid[0:S, 0:S]
    if mark == "drip":
        for _ in range(3 + variant):
            x = rand.between(1, 14)
            length = rand.between(6, 16)
            for y in range(length):
                put(image, x, y, RUST, max(60, 210 - y * 150 // length))
                if y < 4:
                    put(image, x + 1, y, RUST, 120)
    elif mark == "crack":
        mask = crack(image, rand, rand.between(4, 11), 0, S + 4, (30, 28, 26), True)
        image[mask, 3] = 230
        branch = crack(image, rand, rand.between(4, 11), rand.between(5, 10), 6, (30, 28, 26), True)
        image[branch, 3] = 200
    elif mark == "damp":
        field = value_noise(S, S, 4, seed) + (ys * 10)
        mask = field > 200
        tint_mask(image, mask, DAMP, 256)
        image[mask, 3] = np.clip(120 + (field[mask] - 200), 0, 210)
        edge = mask & (field < 230)
        tint_mask(image, edge, (70, 88, 60), 256)
    elif mark == "soot":
        field = value_noise(S, S, 4, seed) + (S - ys) * 8
        mask = field > 190
        tint_mask(image, mask, SOOT, 256)
        image[mask, 3] = np.clip(90 + (field[mask] - 190) * 2, 0, 220)
    elif mark == "scratches":
        for _ in range(4):
            x, y = rand.between(2, 12), rand.between(3, 8)
            for i in range(rand.between(4, 7)):
                put(image, x + (i // 4), y + i, (40, 36, 32), 200)
    # v0.5.1: the traces of what happened here (no naturalism: grey, smudged).
    elif mark == "tally":
        # Days counted in the plaster: groups of four strokes crossed by a fifth.
        for row, y0 in enumerate((2, 9)):
            groups = 1 if row == 1 and variant == 0 else 2
            for g in range(groups):
                x0 = 1 + g * 8
                for i in range(4):
                    for y in range(y0, y0 + 5):
                        put(image, x0 + i * 2, y, (52, 48, 44), 200)
                for i in range(8):
                    put(image, x0 - 1 + i, y0 + 4 - i * 4 // 7, (40, 36, 32), 220)
    elif mark == "handprint":
        # A hand that slid down the wall, smudged grey.
        cx, cy = rand.between(6, 9), rand.between(5, 7)
        palm = blob(rand, S, S, cx, cy + 2, 2, 2, 2)
        fingers = np.zeros((S, S), dtype=bool)
        for i, dx in enumerate((-2, -1, 0, 1)):
            fingers |= (xs == cx + dx) & (ys >= cy - 3 + (1 if i in (0, 3) else 0)) & (ys <= cy)
        fingers |= (xs == cx + 3) & (ys >= cy + 1) & (ys <= cy + 2)
        smear = (xs >= cx - 1) & (xs <= cx + 1) & (ys > cy + 3) & (ys <= cy + 9)
        tint_mask(image, palm | fingers, (46, 44, 42), 256)
        image[palm | fingers, 3] = 170
        tint_mask(image, smear, (46, 44, 42), 256)
        image[smear, 3] = np.clip(150 - (ys[smear] - cy - 3) * 18, 30, 150)
    return finish(image)


FLOOR_MARKS = ("dirt", "stain", "drag", "scratches", "debris", "papers", "linen", "pills", "tray", "footprints",
               "stripe_green", "stripe_ochre", "stripe_blue", "stripe_gray", "stripe_red", "doll")
# Stage 24: the coloured stripes on the floor that lead to the departments (as in a real hospital), each the colour of
# its department's paint, brighter, so it reads on the floor in the dark; red leads to the way out.
STRIPES: dict[str, RGB] = {"green": (92, 150, 104), "ochre": (184, 150, 70), "blue": (88, 128, 176), "gray": (150, 152, 148),
                           "red": (164, 58, 46)}
WALL_MARKS = ("drip", "crack", "damp", "soot", "scratches", "tally", "handprint")
for _v in range(2):
    for _mark in FLOOR_MARKS:
        add(f"floor_mark_{_mark}_{_v}", "marks", lambda m=_mark, v=_v: draw_floor_mark(m, v))
    for _mark in WALL_MARKS:
        add(f"wall_mark_{_mark}_{_v}", "marks", lambda m=_mark, v=_v: draw_wall_mark(m, v))


# --- Signs and posters: original texts of the Institute ------------------------------------------------------------

# A sign: (text, plate colour, ink colour). Each is 1–4 blocks wide; the plate hangs in the middle of the block.
SIGNS: dict[str, tuple[str, RGB, RGB]] = {
    "reception": ("ПРИЁМНЫЙ ПОКОЙ", (40, 52, 70), (188, 186, 170)),
    "registry": ("РЕГИСТРАТУРА", (40, 52, 70), (188, 186, 170)),
    "ward": ("ПАЛАТА", (40, 52, 70), (188, 186, 170)),
    "doctors": ("ОРДИНАТОРСКАЯ", (40, 52, 70), (188, 186, 170)),
    "nurses": ("СЕСТРИНСКАЯ", (40, 52, 70), (188, 186, 170)),
    "head": ("ЗАВЕДУЮЩИЙ", (40, 52, 70), (188, 186, 170)),
    "procedure": ("ПРОЦЕДУРНАЯ", (40, 52, 70), (188, 186, 170)),
    "operating": ("ОПЕРАЦИОННАЯ", (40, 52, 70), (188, 186, 170)),
    "archive": ("АРХИВ", (40, 52, 70), (188, 186, 170)),
    "lab": ("ЛАБОРАТОРИЯ", (40, 52, 70), (188, 186, 170)),
    "morgue": ("МОРГ", (40, 52, 70), (188, 186, 170)),
    "cold": ("ХОЛОДИЛЬНИК", (40, 52, 70), (188, 186, 170)),
    "staff": ("СЛУЖЕБНЫЙ ВХОД", (120, 116, 104), (40, 38, 34)),
    "no_entry": ("ВХОД ЗАПРЕЩЁН", (120, 116, 104), (110, 30, 26)),
    "quiet": ("ТИХИЙ ЧАС", (120, 116, 104), (40, 38, 34)),
    "on_air": ("ТИШЕ! ИДЁТ ЭФИР", (84, 24, 22), (210, 190, 160)),
    "exit": ("ВЫХОД", (40, 84, 52), (210, 220, 200)),
    # Stage 24: the plate of each department at its entrances, in its colour, the letter first.
    "dept_a": ("А — ПРИЁМНОЕ", (58, 92, 66), (214, 222, 206)),
    "dept_b": ("Б — СТАЦИОНАР", (128, 100, 50), (226, 218, 196)),
    "dept_c": ("В — ОПЕРБЛОК", (52, 76, 112), (214, 220, 228)),
    "dept_d": ("Г — ЛАБОРАТОРИЯ", (84, 88, 88), (220, 222, 216)),
    "dept_e": ("Д — МОРГ", (70, 72, 70), (210, 212, 206)),
    # ...and the signs that show the way to them (the arrow as the reader sees it).
    "way_wards_r": ("СТАЦИОНАР →", (40, 52, 70), (188, 186, 170)),
    "way_wards_l": ("← СТАЦИОНАР", (40, 52, 70), (188, 186, 170)),
    "way_admission_r": ("ПРИЁМНОЕ →", (40, 52, 70), (188, 186, 170)),
    "way_admission_l": ("← ПРИЁМНОЕ", (40, 52, 70), (188, 186, 170)),
    "way_surgery_up": ("ОПЕРБЛОК ↑", (40, 52, 70), (188, 186, 170)),
    "way_surgery_r": ("ОПЕРБЛОК →", (40, 52, 70), (188, 186, 170)),
    "way_surgery_l": ("← ОПЕРБЛОК", (40, 52, 70), (188, 186, 170)),
    "way_archive_r": ("АРХИВ →", (40, 52, 70), (188, 186, 170)),
    "way_archive_l": ("← АРХИВ", (40, 52, 70), (188, 186, 170)),
    "way_lab_up": ("ЛАБОРАТОРИЯ ↑", (40, 52, 70), (188, 186, 170)),
    "way_lab_r": ("ЛАБОРАТОРИЯ →", (40, 52, 70), (188, 186, 170)),
    "way_lab_l": ("← ЛАБОРАТОРИЯ", (40, 52, 70), (188, 186, 170)),
    "way_morgue_down": ("МОРГ ↓", (40, 52, 70), (188, 186, 170)),
    "way_morgue_r": ("МОРГ →", (40, 52, 70), (188, 186, 170)),
    "way_morgue_l": ("← МОРГ", (40, 52, 70), (188, 186, 170)),
    "way_exit_r": ("ВЫХОД →", (40, 84, 52), (210, 220, 200)),
    "way_exit_l": ("← ВЫХОД", (40, 84, 52), (210, 220, 200)),
    "way_stairs_r": ("ЛЕСТНИЦА →", (40, 52, 70), (188, 186, 170)),
    "way_stairs_l": ("← ЛЕСТНИЦА", (40, 52, 70), (188, 186, 170)),
    # Rooms that come in rows have numbers.
    "ward_1": ("ПАЛАТА № 1", (40, 52, 70), (188, 186, 170)),
    "ward_2": ("ПАЛАТА № 2", (40, 52, 70), (188, 186, 170)),
    "ward_3": ("ПАЛАТА № 3", (40, 52, 70), (188, 186, 170)),
    "operating_1": ("ОПЕРАЦИОННАЯ 1", (40, 52, 70), (188, 186, 170)),
    "operating_2": ("ОПЕРАЦИОННАЯ 2", (40, 52, 70), (188, 186, 170)),
    # The X-ray room: its plate and the warning over its heavy door.
    "xray": ("РЕНТГЕН", (40, 52, 70), (188, 186, 170)),
    "xray_warn": ("НЕ ВХОДИТЬ", (120, 116, 104), (110, 30, 26)),
    # v0.6.1: what a service room is for (the breakers, the supplies, the closets, the lift's machine).
    "switch_room": ("ЩИТОВАЯ", (40, 52, 70), (188, 186, 170)),
    "electrical": ("ЭЛЕКТРОЩИТОВАЯ", (40, 52, 70), (188, 186, 170)),
    "store": ("КЛАДОВАЯ", (40, 52, 70), (188, 186, 170)),
    "linen": ("БЕЛЬЕВАЯ", (40, 52, 70), (188, 186, 170)),
    "utility": ("ХОЗБЛОК", (40, 52, 70), (188, 186, 170)),
    "closet": ("ПОДСОБКА", (40, 52, 70), (188, 186, 170)),
    "machine_room": ("МАШИННОЕ ОТД.", (120, 116, 104), (40, 38, 34)),
    # v0.6.1 (Issue #20, the names of the rooms): every plate says what the room is called in the team's panel, and
    # no two doors near each other read the same — the supply room by the storeroom, the linen store by the linen room.
    "supplies": ("МАТЕРИАЛЬНАЯ", (40, 52, 70), (188, 186, 170)),
    "linen_store": ("КАСТЕЛЯННАЯ", (40, 52, 70), (188, 186, 170)),
    "dressing": ("ПЕРЕВЯЗОЧНАЯ", (40, 52, 70), (188, 186, 170)),
    "autopsy": ("СЕКЦИОННАЯ", (40, 52, 70), (188, 186, 170)),
    # Paper notes of the subjects before (the staged stories of the hospital): a strip of paper, pencil, tape.
    "note_quiet": ("НЕ ШУМИ", (176, 168, 146), (52, 50, 58)),
    "note_light": ("ОНИ ВИДЯТ СВЕТ", (176, 168, 146), (52, 50, 58)),
    # v0.6.1: the lift mechanic's note on the wall of the machine room (read, it says where the hand wheel is).
    "note_lift": ("ШТУРВАЛ У МЕНЯ", (176, 168, 146), (52, 50, 58)),
    # Stage 16, the foundry «Ржавчина»: the plates of its departments (А green, Б the soot-brown of the boiler house, В the
    # blue-grey of the shop, Г grey), the pointers, the plates of its rooms, and the notes of the subjects before.
    "dept_rust_a": ("А — ПРОХОДНАЯ", (58, 92, 66), (214, 222, 206)),
    "dept_rust_b": ("Б — КОТЕЛЬНАЯ", (96, 70, 52), (224, 212, 192)),
    "dept_rust_c": ("В — ЛИТЕЙНЫЙ ЦЕХ", (60, 74, 92), (214, 220, 228)),
    "dept_rust_d": ("Г — СКЛАД", (84, 88, 88), (220, 222, 216)),
    "way_boiler_r": ("КОТЕЛЬНАЯ →", (40, 52, 70), (188, 186, 170)),
    "way_boiler_l": ("← КОТЕЛЬНАЯ", (40, 52, 70), (188, 186, 170)),
    "way_shop_r": ("ЦЕХ →", (40, 52, 70), (188, 186, 170)),
    "way_shop_l": ("← ЦЕХ", (40, 52, 70), (188, 186, 170)),
    "way_store_r": ("СКЛАД →", (40, 52, 70), (188, 186, 170)),
    "way_store_l": ("← СКЛАД", (40, 52, 70), (188, 186, 170)),
    "way_airlock_r": ("ШЛЮЗ →", (40, 84, 52), (210, 220, 200)),
    "way_airlock_l": ("← ШЛЮЗ", (40, 84, 52), (210, 220, 200)),
    "checkpoint": ("ПРОХОДНАЯ", (40, 52, 70), (188, 186, 170)),
    "lockers": ("ГАРДЕРОБ", (40, 52, 70), (188, 186, 170)),
    "first_aid": ("МЕДПУНКТ", (40, 52, 70), (188, 186, 170)),
    "canteen": ("СТОЛОВАЯ", (40, 52, 70), (188, 186, 170)),
    "time_office": ("ТАБЕЛЬНАЯ", (40, 52, 70), (188, 186, 170)),
    "shop_office": ("КОНТОРА", (40, 52, 70), (188, 186, 170)),
    "red_corner": ("КРАСНЫЙ УГОЛОК", (110, 34, 30), (222, 200, 170)),
    "accounting": ("БУХГАЛТЕРИЯ", (40, 52, 70), (188, 186, 170)),
    "drawing_archive": ("ТЕХАРХИВ", (40, 52, 70), (188, 186, 170)),
    "foreman": ("МАСТЕР", (40, 52, 70), (188, 186, 170)),
    "design_office": ("ТЕХБЮРО", (40, 52, 70), (188, 186, 170)),
    "coal_store": ("УГОЛЬНЫЙ СКЛАД", (40, 52, 70), (188, 186, 170)),
    "boiler_room": ("КОТЕЛЬНАЯ", (40, 52, 70), (188, 186, 170)),
    "ash_room": ("ЗОЛЬНАЯ", (40, 52, 70), (188, 186, 170)),
    "pump_room": ("НАСОСНАЯ", (40, 52, 70), (188, 186, 170)),
    "control_room": ("ДИСПЕТЧЕРСКАЯ", (40, 52, 70), (188, 186, 170)),
    "water_treatment": ("ВОДОПОДГОТОВКА", (40, 52, 70), (188, 186, 170)),
    "scrap": ("ШИХТА", (40, 52, 70), (188, 186, 170)),
    "tool_crib": ("ИНСТРУМЕНТАЛЬНАЯ", (40, 52, 70), (188, 186, 170)),
    "qc_lab": ("ЛАБОРАТОРИЯ ОТК", (40, 52, 70), (188, 186, 170)),
    "goods_store": ("СКЛАД", (40, 52, 70), (188, 186, 170)),
    "storekeeper": ("КЛАДОВЩИК", (40, 52, 70), (188, 186, 170)),
    "flammable": ("ОГНЕОПАСНО", (120, 116, 104), (110, 30, 26)),
    "packing": ("УПАКОВОЧНАЯ", (40, 52, 70), (188, 186, 170)),
    "loading": ("ПОГРУЗОЧНАЯ", (40, 52, 70), (188, 186, 170)),
    "core_shop": ("СТЕРЖНЕВАЯ", (40, 52, 70), (188, 186, 170)),
    "fettling": ("ОБРУБНАЯ", (40, 52, 70), (188, 186, 170)),
    "drying": ("СУШИЛО", (40, 52, 70), (188, 186, 170)),
    "patterns": ("МОДЕЛЬНАЯ", (40, 52, 70), (188, 186, 170)),
    "airlock": ("ШЛЮЗ", (40, 84, 52), (210, 220, 200)),
    "crane": ("КРАН", (120, 116, 104), (40, 38, 34)),
    "den": ("КАМОРКА", (120, 116, 104), (40, 38, 34)),
    "note_pipes": ("ОН СЛЫШИТ ТРУБЫ", (176, 168, 146), (52, 50, 58)),
    "note_crane": ("КРАН — ВДВОЁМ", (176, 168, 146), (52, 50, 58)),
    "note_heat": ("У ПЕЧИ НЕ СТОЙ", (176, 168, 146), (52, 50, 58)),
    "note_pour": ("ЖДИ ЛАМПУ", (176, 168, 146), (52, 50, 58)),
    # Stage 17, the archive «Тишина»: the plates of its departments (А the green of the reading lamps, Б the ochre of the
    # catalogue, В the blue-grey of the vault, Г the brown of the dispatch), the pointers, the plates of its rooms, the years
    # over the cabinets of the catalogue, the numbers of the bays of the mobile stacks, the notes of the subjects before.
    "dept_silence_a": ("А — ЧИТАЛЬНЯ", (46, 84, 62), (214, 222, 206)),
    "dept_silence_b": ("Б — КАТАЛОГ", (124, 94, 44), (232, 222, 196)),
    "dept_silence_c": ("В — ХРАНИЛИЩЕ", (58, 72, 88), (214, 220, 228)),
    "dept_silence_d": ("Г — ЭКСПЕДИЦИЯ", (92, 66, 48), (226, 214, 194)),
    "way_catalog_r": ("КАТАЛОГ →", (40, 52, 70), (188, 186, 170)),
    "way_catalog_l": ("← КАТАЛОГ", (40, 52, 70), (188, 186, 170)),
    "way_reading_r": ("ЧИТАЛЬНЯ →", (40, 52, 70), (188, 186, 170)),
    "way_reading_l": ("← ЧИТАЛЬНЯ", (40, 52, 70), (188, 186, 170)),
    "way_stacks_r": ("ХРАНИЛИЩЕ →", (40, 52, 70), (188, 186, 170)),
    "way_stacks_l": ("← ХРАНИЛИЩЕ", (40, 52, 70), (188, 186, 170)),
    "way_post_r": ("ПОЧТА →", (40, 52, 70), (188, 186, 170)),
    "way_post_l": ("← ПОЧТА", (40, 52, 70), (188, 186, 170)),
    "way_service_r": ("ВЫХОД →", (40, 84, 52), (210, 220, 200)),
    "way_service_l": ("← ВЫХОД", (40, 84, 52), (210, 220, 200)),
    "coats": ("ГАРДЕРОБ", (40, 52, 70), (188, 186, 170)),
    "registration": ("ЗАПИСЬ", (40, 52, 70), (188, 186, 170)),
    "buffet": ("БУФЕТ", (40, 52, 70), (188, 186, 170)),
    "smoking": ("КУРИТЕЛЬНАЯ", (40, 52, 70), (188, 186, 170)),
    "newspapers": ("ГАЗЕТНЫЙ ЗАЛ", (40, 52, 70), (188, 186, 170)),
    "reading_hall": ("ЧИТАЛЬНЫЙ ЗАЛ", (46, 84, 62), (214, 222, 206)),
    "issue_desk": ("ВЫДАЧА", (40, 52, 70), (188, 186, 170)),
    "periodicals": ("ПЕРИОДИКА", (40, 52, 70), (188, 186, 170)),
    "lecture_hall": ("ЛЕКТОРИЙ", (40, 52, 70), (188, 186, 170)),
    "exhibition": ("ВЫСТАВКА", (40, 52, 70), (188, 186, 170)),
    "head_reader": ("ЗАВЕДУЮЩАЯ", (40, 52, 70), (188, 186, 170)),
    "method_room": ("МЕТОДКАБИНЕТ", (40, 52, 70), (188, 186, 170)),
    "radio_room": ("РАДИОУЗЕЛ", (110, 34, 30), (222, 200, 170)),
    "rest_room": ("КОМНАТА ОТДЫХА", (40, 52, 70), (188, 186, 170)),
    "catalog_hall": ("КАТАЛОГ", (124, 94, 44), (232, 222, 196)),
    "cataloguing": ("ОБРАБОТКА", (40, 52, 70), (188, 186, 170)),
    "bibliographer": ("БИБЛИОГРАФ", (40, 52, 70), (188, 186, 170)),
    "typists": ("МАШБЮРО", (40, 52, 70), (188, 186, 170)),
    "copying": ("СВЕТОКОПИЯ", (40, 52, 70), (188, 186, 170)),
    "restoration": ("РЕСТАВРАЦИЯ", (40, 52, 70), (188, 186, 170)),
    "bindery": ("ПЕРЕПЛЁТНАЯ", (40, 52, 70), (188, 186, 170)),
    "microfilm": ("МИКРОФИЛЬМЫ", (40, 52, 70), (188, 186, 170)),
    "photo_lab": ("ФОТОЛАБОРАТОРИЯ", (40, 52, 70), (188, 186, 170)),
    "viewing": ("ПРОСМОТРОВАЯ", (40, 52, 70), (188, 186, 170)),
    "paper_store": ("СКЛАД БУМАГИ", (40, 52, 70), (188, 186, 170)),
    "accession": ("КОМПЛЕКТОВАНИЕ", (40, 52, 70), (188, 186, 170)),
    "director": ("ДИРЕКТОР", (40, 52, 70), (188, 186, 170)),
    "council": ("УЧЁНЫЙ СОВЕТ", (40, 52, 70), (188, 186, 170)),
    "main_stacks": ("ОСНОВНОЙ ФОНД", (58, 72, 88), (214, 220, 228)),
    "mobile_stacks": ("ПОДВИЖНОЙ ФОНД", (58, 72, 88), (214, 220, 228)),
    "keeper": ("ХРАНИТЕЛЬ", (120, 116, 104), (40, 38, 34)),
    "special_store": ("СПЕЦХРАН", (110, 34, 30), (222, 200, 170)),
    "map_store": ("КАРТЫ И ПЛАНЫ", (40, 52, 70), (188, 186, 170)),
    "film_store": ("ФИЛЬМОТЕКА", (40, 52, 70), (188, 186, 170)),
    "disinfection": ("ДЕЗКАМЕРА", (120, 116, 104), (110, 30, 26)),
    "dusting": ("ОБЕСПЫЛИВАНИЕ", (40, 52, 70), (188, 186, 170)),
    "book_lift": ("КНИЖНЫЙ ЛИФТ", (40, 52, 70), (188, 186, 170)),
    "stack_post": ("ПОСТ", (40, 52, 70), (188, 186, 170)),
    "drawings_store": ("ЧЕРТЕЖИ", (40, 52, 70), (188, 186, 170)),
    "post_hall": ("ПНЕВМОПОЧТА", (92, 66, 48), (226, 214, 194)),
    "compressor": ("КОМПРЕССОРНАЯ", (40, 52, 70), (188, 186, 170)),
    "sorting": ("СОРТИРОВОЧНАЯ", (40, 52, 70), (188, 186, 170)),
    "dispatcher": ("ДИСПЕТЧЕР", (40, 52, 70), (188, 186, 170)),
    "crates_store": ("СКЛАД ТАРЫ", (40, 52, 70), (188, 186, 170)),
    "vent_chamber": ("ВЕНТКАМЕРА", (40, 52, 70), (188, 186, 170)),
    "drainage": ("ДРЕНАЖНАЯ", (40, 52, 70), (188, 186, 170)),
    "joinery": ("СТОЛЯРНАЯ", (40, 52, 70), (188, 186, 170)),
    "projection": ("КИНОБУДКА", (40, 52, 70), (188, 186, 170)),
    "museum": ("МУЗЕЙ", (40, 52, 70), (188, 186, 170)),
    "duplicates": ("ДУБЛЕТЫ", (40, 52, 70), (188, 186, 170)),
    "personnel": ("ОТДЕЛ КАДРОВ", (40, 52, 70), (188, 186, 170)),
    "reserve": ("ЗАПАСНИК", (40, 52, 70), (188, 186, 170)),
    "phonotheque": ("ФОНОТЕКА", (40, 52, 70), (188, 186, 170)),
    "bound_papers": ("ПОДШИВКИ", (40, 52, 70), (188, 186, 170)),
    "negatives": ("НЕГАТИВЫ", (40, 52, 70), (188, 186, 170)),
    "manuscripts": ("РУКОПИСИ", (40, 52, 70), (188, 186, 170)),
    "evacuated": ("ЭВАКОФОНД", (40, 52, 70), (188, 186, 170)),
    "conservation": ("КОНСЕРВАЦИЯ", (40, 52, 70), (188, 186, 170)),
    "broadcast_store": ("ПЛЁНКИ ЭФИРА", (110, 34, 30), (222, 200, 170)),
    "gatehouse": ("ПРОПУСКНОЙ ПУНКТ", (40, 84, 52), (210, 220, 200)),
    "years_1": ("1948-1952", (176, 166, 138), (56, 44, 34)),
    "years_2": ("1953-1957", (176, 166, 138), (56, 44, 34)),
    "years_3": ("1958-1962", (176, 166, 138), (56, 44, 34)),
    "bay_1": ("ОТСЕК 1", (58, 72, 88), (214, 220, 228)),
    "bay_2": ("ОТСЕК 2", (58, 72, 88), (214, 220, 228)),
    "bay_3": ("ОТСЕК 3", (58, 72, 88), (214, 220, 228)),
    "note_hush": ("ОНА СЛЫШИТ ВСЁ", (176, 168, 146), (52, 50, 58)),
    "note_boards": ("СМОТРИ ПОД НОГИ", (176, 168, 146), (52, 50, 58)),
    "note_still": ("ЗАМРИ. УЙДЁТ", (176, 168, 146), (52, 50, 58)),
    "note_books": ("КНИГИ НЕ ТРОГАЙ", (176, 168, 146), (52, 50, 58)),
    "note_racks": ("ТРЕСНУЛ — ПАДАЕТ", (176, 168, 146), (52, 50, 58)),
}
# The signs drawn as paper, not enamel.
PAPER_SIGNS = frozenset({"note_quiet", "note_light", "note_lift", "note_pipes", "note_crane", "note_heat", "note_pour",
                         "note_hush", "note_boards", "note_still", "note_books", "note_racks"})


# The most blocks a sign takes (SignBlock.MAX_PARTS: its property `part` is 0..4).
MAX_SIGN_BLOCKS = 5


def sign_blocks(text: str) -> int:
    blocks = (text_width(text) + 6 + S - 1) // S
    if blocks > MAX_SIGN_BLOCKS:
        raise ValueError(f"the sign «{text}» takes {blocks} blocks, more than {MAX_SIGN_BLOCKS} (SignBlock.MAX_PARTS)")
    return blocks


def draw_sign_strip(name: str) -> np.ndarray:
    """The whole sign as one strip (its blocks side by side), 16 px high, the plate in rows 4–11."""
    text, plate, ink = SIGNS[name]
    if name in PAPER_SIGNS:
        return draw_note_strip(name)
    blocks = sign_blocks(text)
    width = blocks * S
    seed = seed_of("sign", name)
    image = clear(width, S)
    rect(image, 0, 4, width, 12, plate)
    region = np.zeros((S, width), dtype=bool)
    region[4:12, :] = True
    mottle(image, seed, 268, 232, 260, region, size=1)
    shade_mask(image, region & (np.mgrid[0:S, 0:width][0] == 11), 170)
    shade_mask(image, region & (np.mgrid[0:S, 0:width][0] == 4), 260)
    draw_text(image, text, (width - text_width(text)) // 2, 6, ink)
    rand = Rand(seed + 1)
    # Chips of enamel: the steel under it.
    for _ in range(2 + blocks):
        x = rand.between(1, width - 2)
        put(image, x, rand.pick([4, 11]), (60, 58, 54))
    for x in (1, width - 2):
        put(image, x, 7, (24, 24, 24))
    return image


def draw_note_strip(name: str) -> np.ndarray:
    """A note on paper: a strip a little narrower than its blocks, ragged at the edges, taped at the ends, in pencil."""
    text, paper, ink = SIGNS[name]
    blocks = sign_blocks(text)
    width = blocks * S
    seed = seed_of("note", name)
    rand = Rand(seed)
    image = clear(width, S)
    left, right = 2, width - 2
    rect(image, left, 4, right, 12, paper)
    region = np.zeros((S, width), dtype=bool)
    region[4:12, left:right] = True
    mottle(image, seed, 270, 236, 240, region, size=1)
    ring_stain(image, rand, rand.between(left + 4, right - 4), rand.between(5, 10), 3, 2, WATER, 90, region)
    # Ragged edges: bites out of the top and the bottom row.
    for x in range(left, right):
        for y in (4, 11):
            if rand.chance(0.35):
                image[y, x, 3] = 0
    # Tape at both ends, yellowed.
    for x0 in (left, right - 3):
        rect(image, x0, 4, x0 + 3, 7, (186, 178, 140))
    draw_text(image, text, (width - text_width(text)) // 2, 6, ink)
    return image


def draw_sign_part(name: str, part: int) -> np.ndarray:
    strip = draw_sign_strip(name)
    return finish(strip[:, part * S:(part + 1) * S])


# v0.6.4 (stage 24, «номера комнат»): the number plate by the door of a room (polnoch:room_number): the letter of its
# department on a plate in the department's colour (as on the plates at the entrances, «Б — СТАЦИОНАР») and its number,
# one or two digits, laid over the plate by the block state (multipart: a plate, a digit of tens, a digit of ones, or one
# digit alone in the middle). Pixels of the block: the letter in columns 1–5, the tens in 8–10, the ones in 12–14, a
# lone digit in 10–12; the glyphs in rows 6–10 of the plate (rows 4–11), as on the signs.
ROOM_NUMBER_DEPARTMENTS: dict[str, tuple[str, RGB]] = {
    "a": ("А", SIGNS["dept_a"][1]), "b": ("Б", SIGNS["dept_b"][1]), "c": ("В", SIGNS["dept_c"][1]), "d": ("Г", SIGNS["dept_d"][1]),
    "e": ("Д", SIGNS["dept_e"][1]),
}
ROOM_NUMBER_INK: RGB = (220, 218, 206)
ROOM_NUMBER_COLUMNS = {"tens": 8, "ones": 12, "single": 10}


def draw_room_number_plate(dept: str) -> np.ndarray:
    """The plate of a department with its letter: enamel in its colour, chipped, two rivets."""
    letter, plate = ROOM_NUMBER_DEPARTMENTS[dept]
    seed = seed_of("room_number", dept)
    image = clear()
    rect(image, 0, 4, S, 12, plate)
    region = np.zeros((S, S), dtype=bool)
    region[4:12, :] = True
    mottle(image, seed, 268, 232, 260, region, size=1)
    shade_mask(image, region & (np.mgrid[0:S, 0:S][0] == 11), 170)
    shade_mask(image, region & (np.mgrid[0:S, 0:S][0] == 4), 260)
    draw_text(image, letter, 1 + (5 - text_width(letter)) // 2, 6, ROOM_NUMBER_INK)
    rand = Rand(seed + 1)
    for _ in range(2):
        put(image, rand.between(1, S - 2), rand.pick([4, 11]), (60, 58, 54))
    put(image, 0, 7, (24, 24, 24))
    put(image, S - 1, 7, (24, 24, 24))
    return finish(image)


def draw_room_number_digit(digit: str, place: str) -> np.ndarray:
    """A digit alone on a clear block, where the plate has its place (`place`: tens, ones or single)."""
    image = clear()
    draw_text(image, digit, ROOM_NUMBER_COLUMNS[place], 6, ROOM_NUMBER_INK)
    return finish(image)


for _dept in ROOM_NUMBER_DEPARTMENTS:
    add(f"room_number_plate_{_dept}", "signs", lambda d=_dept: draw_room_number_plate(d))
for _digit in "0123456789":
    add(f"room_number_ones_{_digit}", "signs", lambda d=_digit: draw_room_number_digit(d, "ones"))
    if _digit != "0":
        add(f"room_number_tens_{_digit}", "signs", lambda d=_digit: draw_room_number_digit(d, "tens"))
        add(f"room_number_single_{_digit}", "signs", lambda d=_digit: draw_room_number_digit(d, "single"))


POSTERS = ("quiet", "rules", "rounds", "safe", "evacuation", "clock", "lift_manual", "safety", "crane_manual",
           "silence", "catalog_manual", "stacks_manual", "post_manual")
# The posters dress.py hangs by chance (stage 23); the plan, not the dice, hangs the evacuation plans and the clock.
DRESS_POSTERS = ("quiet", "rules", "rounds", "safe")


def draw_poster_sheet(name: str) -> np.ndarray:
    """A poster 2 x 2 blocks (32 x 32): yellowed paper, a title, a picture or lines, a stamp, torn corners."""
    seed = seed_of("poster", name)
    rand = Rand(seed)
    size = 2 * S
    image = clear(size, size)
    paper = (168, 160, 136)
    rect(image, 1, 1, size - 1, size - 1, paper)
    region = image[:, :, 3] > 0
    unevenness(image, seed, 14, 8, region)
    mottle(image, seed + 1, 262, 236, 240, region, size=2)
    ink, red = (40, 36, 32), (120, 36, 30)
    if name == "quiet":
        draw_text(image, "ТИХИЙ", 5, 3, ink)
        draw_text(image, "ЧАС", 10, 10, red)
        # A head in profile with a finger at its lips.
        ys, xs = np.mgrid[0:size, 0:size]
        head = ((xs - 13) ** 2 + (ys - 23) ** 2) <= 16
        tint_mask(image, head, (70, 64, 56), 256)
        rect(image, 17, 20, 18, 27, (70, 64, 56))
        rect(image, 16, 24, 19, 25, (70, 64, 56))
    elif name == "rules":
        draw_text(image, "ПРАВИЛА", 3, 3, ink)
        for row, width in enumerate((18, 14, 20, 12, 16)):
            put(image, 4, 11 + row * 4, ink)
            rect(image, 7, 11 + row * 4, 7 + width, 12 + row * 4, (96, 90, 80))
    elif name == "rounds":
        draw_text(image, "ОБХОД", 6, 3, ink)
        draw_text(image, "00:00", 6, 10, red)
        for row in range(3):
            rect(image, 4, 18 + row * 4, 28, 19 + row * 4, (96, 90, 80))
            rect(image, 4, 17 + row * 4, 5, 20 + row * 4, (96, 90, 80))
    elif name == "safe":
        draw_text(image, "ВСЁ", 10, 3, ink)
        draw_text(image, "ХОРОШО", 4, 10, ink)
        ys, xs = np.mgrid[0:size, 0:size]
        face = ((xs - 16) ** 2 + (ys - 23) ** 2) <= 30
        ring = face & (((xs - 16) ** 2 + (ys - 23) ** 2) > 18)
        tint_mask(image, ring, ink, 256)
        put(image, 14, 21, ink)
        put(image, 18, 21, ink)
        for x in range(13, 20):
            put(image, x, 25 + (1 if x in (14, 15, 16, 17, 18) else 0), ink)
    elif name == "evacuation":
        # Stage 24: «ПЛАН» in red over a plan of a floor — corridors, rooms, green arrows to the stairs and the exit — and
        # the red dot «ВЫ ЗДЕСЬ». The same plan everywhere: it says where one is only by where it hangs.
        draw_text(image, "ПЛАН", 9, 2, red)
        line = (58, 56, 52)
        rect(image, 3, 9, 29, 10, line)
        rect(image, 3, 23, 29, 24, line)
        rect(image, 3, 9, 4, 24, line)
        rect(image, 28, 9, 29, 24, line)
        rect(image, 3, 15, 29, 16, line)
        for x in (9, 15, 21):
            rect(image, x, 9, x + 1, 15, line)
            rect(image, x + 2, 16, x + 3, 23, line)
        green = (52, 120, 60)
        for x in range(6, 26, 2):
            put(image, x, 18, green)
        put(image, 26, 17, green)
        put(image, 26, 19, green)
        put(image, 27, 18, green)
        ys, xs = np.mgrid[0:size, 0:size]
        dot = ((xs - 7) ** 2 + (ys - 19) ** 2) <= 3
        tint_mask(image, dot, red, 256)
        # The legend under the plan: the red dot, «ЗДЕСЬ».
        legend = ((xs - 5) ** 2 + (ys - 28) ** 2) <= 3
        tint_mask(image, legend, red, 256)
        draw_text(image, "ЗДЕСЬ", 9, 26, ink)
    elif name == "lift_manual":
        # v0.6.1: the instruction on the wall of the lift's machine room — how to move the cabin by hand, three steps
        # in the order they are done: the hand wheel onto the shaft, the brake off, turn. A red arrow between them.
        draw_text(image, "ЛИФТ", 8, 2, red)
        for row, word in enumerate(("ШТУРВАЛ", "ТОРМОЗ", "КРУТИТЬ")):
            y = 9 + row * 7
            draw_text(image, word, (size - text_width(word)) // 2, y, ink)
            if row < 2:
                put(image, 16, y + 6, red)
    elif name == "safety":
        # Stage 16: «ТЕХНИКА БЕЗОПАСНОСТИ» of the foundry — a flame in a red triangle and «5 СЕК»: at a fire, five seconds.
        draw_text(image, "ТБ", 12, 2, red)
        ys, xs = np.mgrid[0:size, 0:size]
        triangle = (ys >= 9) & (ys <= 24) & (np.abs(xs - 15.5) <= (ys - 9) * 0.62 + 0.5)
        inner = (ys >= 12) & (ys <= 22) & (np.abs(xs - 15.5) <= (ys - 12) * 0.62 - 0.6)
        tint_mask(image, triangle & ~inner, red, 256)
        flame = (ys >= 15) & (ys <= 21) & (np.abs(xs - 15.5) <= (ys - 14) * 0.45)
        tint_mask(image, flame, (176, 96, 40), 256)
        draw_text(image, "5 СЕК", 5, 25, ink)
    elif name == "crane_manual":
        # Stage 16: the instruction of the crane — the hook on the flask, the cab, drive; a red arrow between the steps.
        draw_text(image, "КРАН", 8, 2, red)
        for row, word in enumerate(("КРЮК", "КАБИНА", "ВЕЗТИ")):
            y = 9 + row * 7
            draw_text(image, word, (size - text_width(word)) // 2, y, ink)
            if row < 2:
                put(image, 16, y + 6, red)
    elif name == "silence":
        # Stage 17: «ТИШИНА» of the archive — a pale face with a finger at its lips, no eyes: she does not need them.
        draw_text(image, "ТИШИНА", (size - text_width("ТИШИНА")) // 2, 2, red)
        ys, xs = np.mgrid[0:size, 0:size]
        hair = ((xs - 15.5) / 8.4) ** 2 + ((ys - 16.0) / 9.0) ** 2 <= 1.0
        tint_mask(image, hair & (ys < 24), ink, 256)
        face = ((xs - 15.5) / 6.2) ** 2 + ((ys - 17.5) / 7.6) ** 2 <= 1.0
        tint_mask(image, face, (206, 196, 172), 256)
        # Where the eyes should be: two smudges of ink rubbed out.
        for cx in (12, 19):
            tint_mask(image, (np.abs(xs - cx) <= 2) & (np.abs(ys - 16) <= 1), (116, 104, 92), 200)
        rect(image, 13, 22, 19, 23, red)
        rect(image, 15, 18, 17, 29, (190, 178, 152))
        rect(image, 15, 18, 16, 29, (150, 138, 116))
    elif name == "catalog_manual":
        # Stage 17: how a card is found — the year finds the cabinet, the letter the drawer.
        draw_text(image, "КАТАЛОГ", (size - text_width("КАТАЛОГ")) // 2, 2, red)
        for row, word in enumerate(('ГОД', 'БУКВА', 'ЯЩИК')):
            y = 9 + row * 7
            draw_text(image, word, (size - text_width(word)) // 2, y, ink)
            if row < 2:
                put(image, 16, y + 6, red)
    elif name == "stacks_manual":
        # Stage 17: the mobile stacks — look into the aisle, turn the wheel.
        draw_text(image, "СТЕЛЛАЖ", (size - text_width("СТЕЛЛАЖ")) // 2, 2, red)
        for row, word in enumerate(('ПРОВЕРЬ', 'ПРОХОД', 'КРУТИ')):
            y = 9 + row * 7
            draw_text(image, word, (size - text_width(word)) // 2, y, ink)
            if row < 2:
                put(image, 16, y + 6, red)
    elif name == "post_manual":
        # Stage 17: the pneumatic post — the file into the capsule, the green lamp, send.
        draw_text(image, "ПОЧТА", (size - text_width("ПОЧТА")) // 2, 2, red)
        for row, word in enumerate(('ДЕЛО', 'ЛАМПА', 'ПУСК')):
            y = 9 + row * 7
            draw_text(image, word, (size - text_width(word)) // 2, y, ink)
            if row < 2:
                put(image, 16, y + 6, red)
    elif name == "clock":
        # Stage 24: the big clock of the reception hall, stopped at midnight: a white dial, the hours as strokes, both
        # hands up; a crack across the glass.
        ys, xs = np.mgrid[0:size, 0:size]
        clear_area = np.ones((size, size), dtype=bool)
        image[clear_area, 3] = 0
        r2 = (xs - 15.5) ** 2 + (ys - 15.5) ** 2
        rim = (r2 <= 15.5 ** 2) & (r2 > 13.5 ** 2)
        dial = r2 <= 13.5 ** 2
        tint_mask(image, dial, (196, 190, 172), 256)
        image[dial, 3] = 255
        tint_mask(image, rim, (44, 40, 36), 256)
        image[rim, 3] = 255
        mottle(image, seed + 5, 262, 240, 120, dial, size=1)
        for hour in range(12):
            angle = hour * math.pi / 6
            for radius in (11.0, 12.0):
                put(image, int(round(15.5 + radius * math.sin(angle))), int(round(15.5 - radius * math.cos(angle))), (40, 36, 32))
        rect(image, 15, 6, 17, 16, (30, 28, 26))
        rect(image, 15, 9, 17, 16, (30, 28, 26))
        put(image, 15, 16, (120, 36, 30))
        put(image, 16, 16, (120, 36, 30))
        for i in range(9):
            put(image, 6 + i, 20 + i // 3, (230, 228, 220), 200)
        return image
    # The stamp of the Institute, a little crooked (not over the plan of a floor: it has to stay readable).
    sx, sy = rand.between(20, 24), rand.between(22, 25)
    ys, xs = np.mgrid[0:size, 0:size]
    stamp = (((xs - sx) ** 2 + (ys - sy) ** 2) <= 12) & (((xs - sx) ** 2 + (ys - sy) ** 2) >= 6)
    if name != "evacuation":
        tint_mask(image, stamp & region, (86, 60, 104), 110)
    # Torn corners and a water stain.
    for cx, cy in ((1, 1), (size - 2, size - 2)):
        if rand.below(2) == 0:
            image[cy - 1:cy + 2, cx - 1:cx + 2, 3] = 0
    ring_stain(image, rand, rand.between(8, 24), rand.between(8, 24), 5, 4, WATER, 80, region)
    return image


def draw_poster_part(name: str, part: int) -> np.ndarray:
    sheet = draw_poster_sheet(name)
    x, y = (part % 2) * S, (part // 2) * S
    return finish(sheet[y:y + S, x:x + S])


for _name, (_text, _plate, _ink) in SIGNS.items():
    for _part in range(sign_blocks(_text)):
        add(f"sign_{_name}_{_part}", "signs", lambda n=_name, p=_part: draw_sign_part(n, p))
for _name in POSTERS:
    for _part in range(4):
        add(f"poster_{_name}_{_part}", "posters", lambda n=_name, p=_part: draw_poster_part(n, p))


# --- Furniture of the Institute (instead of planks, bookshelves and blocks of iron) ------------------------------

WOOD_LACQUER: RGB = (88, 58, 40)
WHITE_ENAMEL: RGB = (156, 156, 148)
STEEL_PAINT: RGB = (92, 102, 96)
LAMINATE: RGB = (128, 136, 128)


def wood(image: np.ndarray, region: np.ndarray, seed: int, color: RGB = WOOD_LACQUER) -> None:
    """Lacquered wood: grain along x, a few knots, the lacquer worn grey at the edges."""
    tint_mask(image, region, color, 256)
    grain = value_noise(S, S, 2, seed, None, None)
    ys = np.mgrid[0:S, 0:S][0]
    shade_mask(image, region & (grain > 160) & (ys % 2 == 0), 224)
    mottle(image, seed + 1, 262, 236, 200, region, size=1)


def draw_table_top() -> np.ndarray:
    """A table top: grey-green laminate, chipped at the edge, a cup's ring and a burn."""
    seed = seed_of("table_top")
    rand = Rand(seed)
    image = canvas(LAMINATE)
    everywhere = np.ones((S, S), dtype=bool)
    unevenness(image, seed, 10, 8)
    mottle(image, seed + 1, 262, 238, 200, everywhere)
    ys, xs = np.mgrid[0:S, 0:S]
    edge = (xs == 0) | (xs == 15) | (ys == 0) | (ys == 15)
    tint_mask(image, edge, (90, 70, 52), 256)
    ring_stain(image, rand, rand.between(4, 11), rand.between(4, 11), 2, 2, (88, 70, 50), 140)
    return finish(image)


def draw_table_side() -> np.ndarray:
    """The apron and legs of a table: white enamel steel gone grey (the model cuts the legs out of it)."""
    seed = seed_of("table_side")
    image = canvas(WHITE_ENAMEL)
    mottle(image, seed, 262, 232, 260, np.ones((S, S), dtype=bool), size=1)
    ys = np.mgrid[0:S, 0:S][0]
    tint_mask(image, ys <= 1, (90, 70, 52), 256)
    speckle(image, seed + 1, [(DARK_IRON, 30), (RUST, 20)])
    return finish(image)


def draw_desk(face: str) -> np.ndarray:
    """A heavy office desk: drawers with brass handles on the front, lacquer gone dull; green baize on the top."""
    seed = seed_of("desk", face)
    image = canvas(WOOD_LACQUER)
    everywhere = np.ones((S, S), dtype=bool)
    wood(image, everywhere, seed)
    ys, xs = np.mgrid[0:S, 0:S]
    if face == "front":
        for y0 in (1, 6, 11):
            rect(image, 1, y0, 15, y0 + 4, scale(WOOD_LACQUER, 280))
            shade_mask(image, (ys == y0 + 3) & (xs >= 1) & (xs < 15), 170)
            rect(image, 6, y0 + 1, 10, y0 + 2, (140, 118, 70))
    elif face == "top":
        rect(image, 1, 1, 15, 15, (56, 74, 58))
        mottle(image, seed + 2, 262, 232, 300, (xs >= 1) & (xs < 15) & (ys >= 1) & (ys < 15), size=2)
        rect(image, 9, 3, 13, 8, (176, 170, 150))  # a forgotten sheet of paper
    shade_mask(image, (xs == 0) | (xs == 15), 200)
    return finish(image)


def draw_counter(face: str) -> np.ndarray:
    """A white enamel cabinet with a grey worktop: two doors with long handles, chipped black at the corners."""
    seed = seed_of("counter", face)
    rand = Rand(seed)
    image = canvas(WHITE_ENAMEL)
    everywhere = np.ones((S, S), dtype=bool)
    mottle(image, seed, 262, 236, 240, everywhere, size=1)
    ys, xs = np.mgrid[0:S, 0:S]
    if face == "top":
        tint_mask(image, everywhere, (100, 102, 98), 256)
        mottle(image, seed + 1, 264, 232, 300, everywhere, size=2)
        shade_mask(image, (xs == 0) | (ys == 0) | (xs == 15) | (ys == 15), 200)
        return finish(image)
    tint_mask(image, ys <= 1, (100, 102, 98), 256)
    if face == "front":
        shade_mask(image, (xs == 7) | (xs == 8), 190)
        rect(image, 5, 4, 6, 9, (60, 60, 58))
        rect(image, 10, 4, 11, 9, (60, 60, 58))
        tint_mask(image, ys >= 15, (40, 40, 38), 256)
    for _ in range(3):
        put(image, rand.pick([1, 14, 2, 13]), rand.between(2, 15), (34, 34, 32))
    return finish(image)


def draw_operating_table(face: str) -> np.ndarray:
    """The operating table: a black rubber mattress cracked with age over a steel frame."""
    seed = seed_of("operating_table", face)
    image = canvas((130, 134, 134))
    everywhere = np.ones((S, S), dtype=bool)
    mottle(image, seed, 264, 232, 240, everywhere, size=1)
    ys, xs = np.mgrid[0:S, 0:S]
    if face == "top":
        rect(image, 1, 1, 15, 15, (34, 34, 34))
        mottle(image, seed + 1, 290, 230, 260, (xs >= 1) & (xs < 15) & (ys >= 1) & (ys < 15), size=1)
        crack(image, Rand(seed + 2), 4, 2, 10, (60, 58, 54), True)
        shade_mask(image, (ys == 7), 150)
    else:
        tint_mask(image, ys <= 2, (34, 34, 34), 256)
        speckle(image, seed + 3, [(RUST, 30)])
    return finish(image)


def draw_shelf(face: str, half: str) -> np.ndarray:
    """Open shelves of a records room: box files and folders in faded colours, some fallen over, some gone."""
    seed = seed_of("shelf", face, half)
    rand = Rand(seed)
    image = canvas(scale(WOOD_LACQUER, 240))
    everywhere = np.ones((S, S), dtype=bool)
    wood(image, everywhere, seed, scale(WOOD_LACQUER, 230))
    if face != "front":
        return finish(image)
    spines = [(96, 70, 56), (70, 80, 70), (120, 112, 92), (66, 70, 86), (110, 96, 70), (150, 146, 130)]
    for y0 in (1, 9):
        rect(image, 1, y0, 15, y0 + 6, (22, 18, 16))
        x = 1
        while x < 15:
            width = rand.between(1, 3)
            if rand.below(6) == 0:
                x += width
                continue
            color = rand.pick(spines)
            top = y0 + rand.below(2)
            if rand.below(7) == 0:
                rect(image, x, y0 + 4, min(15, x + 4), y0 + 6, color)  # one lying flat
                x += 4
                continue
            rect(image, x, top, min(15, x + width), y0 + 6, color)
            put(image, x, top + 2, scale(color, 150))
            x += width
        rect(image, 0, y0 + 6, 16, y0 + 7, scale(WOOD_LACQUER, 280))
    return finish(image)


def draw_cabinet(face: str, half: str) -> np.ndarray:
    """A steel cabinet two blocks high, painted grey-green: two doors, a handle with a lock, a card holder; glass above."""
    seed = seed_of("cabinet", face, half)
    rand = Rand(seed)
    image = canvas(STEEL_PAINT)
    everywhere = np.ones((S, S), dtype=bool)
    unevenness(image, seed, 8, 8)
    mottle(image, seed + 1, 264, 236, 220, everywhere, size=1)
    ys, xs = np.mgrid[0:S, 0:S]
    if face == "front":
        shade_mask(image, (xs == 7) | (xs == 8), 170)
        shade_mask(image, (xs == 0) | (xs == 15), 190)
        if half == "upper":
            for x0 in (2, 10):
                rect(image, x0, 2, x0 + 4, 13, (40, 46, 46))
                for _ in range(2):
                    put(image, x0 + rand.below(4), rand.between(6, 12), (130, 120, 96))  # jars behind the glass
                put(image, x0, 3, (120, 130, 130))
            shade_mask(image, ys == 0, 180)
        else:
            rect(image, 6, 3, 7, 8, (40, 40, 38))
            rect(image, 9, 3, 10, 8, (40, 40, 38))
            put(image, 6, 9, (150, 130, 80))
            rect(image, 2, 3, 5, 5, (170, 166, 150))
            shade_mask(image, ys == 15, 160)
    speckle(image, seed + 2, [(RUST, 20), (DARK_IRON, 16)])
    return finish(image)


def draw_screen(half: str) -> np.ndarray:
    """A hospital screen: grey-white cloth on a steel frame, stained; under the cloth, the dark (the block is solid)."""
    seed = seed_of("screen", half)
    rand = Rand(seed)
    image = canvas((166, 164, 154))
    ys, xs = np.mgrid[0:S, 0:S]
    cloth = (xs >= 1) & (xs <= 14)
    unevenness(image, seed, 14, 4, cloth)
    # Folds.
    shade_mask(image, cloth & (xs % 4 == 0), 220)
    shade_mask(image, cloth & (xs % 4 == 1), 268)
    tint_mask(image, ~cloth, (110, 112, 112), 256)
    if half == "upper":
        tint_mask(image, ys <= 0, (110, 112, 112), 256)
        ring_stain(image, rand, rand.between(4, 11), rand.between(6, 11), 3, 3, WATER, 110, cloth)
    else:
        tint_mask(image, ys >= 13, (110, 112, 112), 256)
        tint_mask(image, (ys >= 13) & (xs >= 2) & (xs <= 13), (24, 24, 22), 256)
        gradient_rows(image, range(6, 13), GRIME, 0, 80, cloth)
    return finish(image)


# v0.6.5 (stage 24, «занавеси и простыни, режущие обзор»): the cloth of polnoch:curtain. A ward's curtain is a faded
# institutional green on rings; a laundry's sheet an old yellowed white on pegs. The lower half's cloth is its rows 0..12
# (its hem three pixels over the floor), the upper half's rows 1..15 (the rail or the line over it is another element).
CURTAIN_CLOTH: dict[str, RGB] = {"curtain": (118, 142, 128), "sheet": (196, 191, 172)}


def draw_curtain(cloth: str, half: str) -> np.ndarray:
    """A curtain or a sheet hanging straight: soft vertical folds, the stains of hands and of water; nothing under the hem."""
    seed = seed_of("curtain", cloth, half)
    rand = Rand(seed)
    base = CURTAIN_CLOTH[cloth]
    image = canvas(base)
    ys, xs = np.mgrid[0:S, 0:S]
    rows = (ys <= 12) if half == "lower" else (ys >= 1)
    unevenness(image, seed, 10 if cloth == "curtain" else 14, 4, rows)
    # Folds: a fold every four pixels, the light on one side of it and the shadow on the other.
    shade_mask(image, rows & (xs % 4 == 0), 214)
    shade_mask(image, rows & (xs % 4 == 1), 236)
    shade_mask(image, rows & (xs % 4 == 3), 268)
    if half == "lower":
        # Where hands push it aside: grime at the height of a hand, a darker band along the hem.
        gradient_rows(image, range(2, 11), GRIME, 0, 40 if cloth == "curtain" else 28, rows)
        gradient_rows(image, range(4, 11), GRIME, 0, 36 if cloth == "curtain" else 26, rows & (xs >= 5) & (xs <= 10))
        tint_mask(image, (ys >= 11) & (ys <= 12), scale(base, 170), 200)
        if cloth == "sheet":
            # A ragged hem: the old sheet frayed and torn here and there.
            for x in range(S):
                if rand.chance(300):
                    image[12, x, 3] = 0
            ring_stain(image, rand, rand.between(4, 11), rand.between(4, 9), 3, 2, WATER, 120, rows)
        image[13:, :, 3] = 0
    else:
        image[0, :, 3] = 0
        if cloth == "curtain":
            # The rings that hang it on its rail.
            for x in range(1, S, 4):
                put(image, x, 1, (92, 94, 92))
                put(image, x + 1, 1, (150, 152, 148))
            ring_stain(image, rand, rand.between(4, 11), rand.between(7, 12), 3, 3, WATER, 90, rows)
        else:
            # The pegs that hold it on its line, and the fold where it hangs over the line.
            tint_mask(image, ys == 1, scale(base, 225), 256)
            for x in (2, 8, 13):
                rect(image, x, 1, x + 2, 4, (128, 98, 64))
                put(image, x, 1, (154, 122, 84))
            ring_stain(image, rand, rand.between(4, 11), rand.between(6, 12), 4, 3, WATER, 130, rows)
    return finish(image)


def draw_curtain_gathered(cloth: str) -> np.ndarray:
    """A curtain or a sheet pushed aside: the cloth bunched up in deep, narrow folds."""
    seed = seed_of("curtain", cloth, "gathered")
    base = CURTAIN_CLOTH[cloth]
    image = canvas(scale(base, 236))
    ys, xs = np.mgrid[0:S, 0:S]
    everywhere = np.ones((S, S), dtype=bool)
    unevenness(image, seed, 12, 4, everywhere)
    shade_mask(image, xs % 2 == 0, 196)
    shade_mask(image, xs % 6 == 1, 280)
    gradient_rows(image, range(8, 16), GRIME, 0, 50, everywhere)
    return finish(image)


def draw_bench(face: str) -> np.ndarray:
    seed = seed_of("bench", face)
    image = canvas(scale(WOOD_LACQUER, 250))
    everywhere = np.ones((S, S), dtype=bool)
    wood(image, everywhere, seed, scale(WOOD_LACQUER, 250))
    ys, xs = np.mgrid[0:S, 0:S]
    if face == "top":
        shade_mask(image, ys % 4 == 3, 140)
    else:
        tint_mask(image, ys >= 10, (60, 62, 60), 256)
    return finish(image)


def draw_rug(color: str) -> np.ndarray:
    """A corridor runner: a field with a darker border and two stripes, threadbare in the middle."""
    colors = {"red": ((104, 44, 38), (60, 74, 52)), "green": ((60, 76, 54), (104, 44, 38)), "gray": ((84, 84, 80), (60, 58, 56))}
    field, stripe = colors[color]
    seed = seed_of("rug", color)
    image = canvas(field)
    everywhere = np.ones((S, S), dtype=bool)
    unevenness(image, seed, 12, 4)
    xs = np.mgrid[0:S, 0:S][1]
    tint_mask(image, (xs == 1) | (xs == 14), stripe, 256)
    tint_mask(image, (xs == 3) | (xs == 12), scale(stripe, 230), 200)
    worn = value_noise(S, S, 4, seed + 1) > 170
    tint_mask(image, worn & (xs > 3) & (xs < 12), (110, 100, 90), 70)
    mottle(image, seed + 2, 262, 236, 200, everywhere, size=1)
    return finish(image)


def draw_bucket(face: str) -> np.ndarray:
    """An enamel bucket: white with a blue rim, black where the enamel chipped; a mop in it."""
    seed = seed_of("bucket", face)
    rand = Rand(seed)
    image = canvas((176, 176, 168))
    everywhere = np.ones((S, S), dtype=bool)
    mottle(image, seed, 262, 236, 200, everywhere, size=1)
    ys = np.mgrid[0:S, 0:S][0]
    if face == "top":
        tint_mask(image, everywhere, (60, 56, 48), 256)
        speckle(image, seed + 1, [((120, 112, 90), 200)])
    else:
        tint_mask(image, ys <= 1, (56, 74, 120), 256)
        for _ in range(4):
            put(image, rand.between(1, 14), rand.between(2, 14), (30, 30, 30))
    return finish(image)


def draw_drum(face: str) -> np.ndarray:
    """A steel drum: grey-blue paint, two rolling hoops, rust in the creases; the lid with a bung."""
    seed = seed_of("drum", face)
    image = canvas((80, 90, 96))
    everywhere = np.ones((S, S), dtype=bool)
    unevenness(image, seed, 10, 4)
    ys, xs = np.mgrid[0:S, 0:S]
    if face == "top":
        shade_mask(image, (xs == 0) | (ys == 0) | (xs == 15) | (ys == 15), 170)
        rect(image, 10, 3, 13, 6, (50, 52, 54))
        speckle(image, seed + 1, [(RUST, 80)])
    else:
        shade_mask(image, (ys == 4) | (ys == 11), 160)
        shade_mask(image, (ys == 3) | (ys == 10), 290)
        rust = value_noise(S, S, 4, seed + 2) > 200
        tint_mask(image, rust, RUST, 120)
        shade_mask(image, (xs == 0) | (xs == 15), 200)
    mottle(image, seed + 3, 262, 236, 200, everywhere, size=1)
    return finish(image)


# v0.6.4: the paints of bars (BarsBlock.PAINT): rod, its lit edge, crossbar.
BARS_PAINT: dict[str, tuple[RGB, RGB, RGB]] = {
    "steel": ((56, 56, 54), (74, 74, 70), (48, 48, 46)),
    # The railings of the fire stairs: fire-engine red gone dull, the steel showing where hands wore it.
    "red": ((128, 38, 30), (156, 54, 42), (112, 32, 26)),
}


def draw_bars(paint: str = "steel") -> np.ndarray:
    """Steel bars: three rods and two crossbars, painted, rust at the welds; the rest is see-through."""
    rod, edge, cross = BARS_PAINT[paint]
    image = clear()
    for x in (2, 7, 12):
        rect(image, x, 0, x + 2, S, rod)
        rect(image, x, 0, x + 1, S, edge)
    for y in (3, 12):
        rect(image, 0, y, S, y + 1, cross)
    speckle(image, seed_of("bars"), [(RUST, 60)], image[:, :, 3] > 0)
    if paint != "steel":
        # The paint worn off the top crossbar, where a hand slides along it.
        for x in range(0, S, 3):
            put(image, x, 3, (88, 86, 80))
    return finish(image)


def draw_steel_step(face: str) -> np.ndarray:
    """v0.6.4: a step of the fire stairs — chequered steel, a nosing worn bright; the side a plate of the same steel."""
    image = draw_steel_floor("worn", 1).astype(np.int32)
    if face == "top":
        image[0:2, :, 0:3] = (118, 120, 118)
        image[2, :, 0:3] = (60, 62, 62)
    else:
        image[0:1, :, 0:3] = (118, 120, 118)
        image[1:, :, 0:3] = image[1:, :, 0:3] * 7 // 8
    return finish(image)


def draw_concrete_step(face: str) -> np.ndarray:
    """v0.6.4: a step of the service stairs — cast concrete, the edge chipped, no nosing."""
    image = draw_concrete_floor("worn", 2).astype(np.int32)
    rand = Rand(seed_of("concrete_step", face))
    for x in range(S):
        if rand.chance(0.3):
            image[0, x, 0:3] = image[0, x, 0:3] * 5 // 8
    if face != "top":
        image[1:, :, 0:3] = image[1:, :, 0:3] * 7 // 8
    return finish(image)


def draw_step(face: str) -> np.ndarray:
    """A stair step: terrazzo tread with a steel nosing; concrete under it."""
    if face == "top":
        image = draw_terrazzo("worn", 1).astype(np.int32)
        image[0:2, :, 0:3] = (70, 72, 72)
        image[2, :, 0:3] = (150, 150, 146)
        return finish(image)
    image = draw_concrete("worn", 2).astype(np.int32)
    image[0:1, :, 0:3] = (70, 72, 72)
    return finish(image)


add("table_top", "furniture", draw_table_top)
add("table_side", "furniture", draw_table_side)
for _face in ("front", "side", "top"):
    add(f"desk_{_face}", "furniture", lambda f=_face: draw_desk(f))
    add(f"counter_{_face}", "furniture", lambda f=_face: draw_counter(f))
for _face in ("top", "side"):
    add(f"operating_table_{_face}", "furniture", lambda f=_face: draw_operating_table(f))
    add(f"bench_{_face}", "furniture", lambda f=_face: draw_bench(f))
    add(f"bucket_{_face}", "furniture", lambda f=_face: draw_bucket(f))
    add(f"drum_{_face}", "furniture", lambda f=_face: draw_drum(f))
    add(f"step_{_face}", "furniture", lambda f=_face: draw_step(f))
for _half in ("lower", "upper"):
    add(f"shelf_front_{_half}", "furniture", lambda h=_half: draw_shelf("front", h))
    add(f"cabinet_front_{_half}", "furniture", lambda h=_half: draw_cabinet("front", h))
    add(f"screen_{_half}", "furniture", lambda h=_half: draw_screen(h))
add("shelf_side", "furniture", lambda: draw_shelf("side", "lower"))
add("cabinet_side", "furniture", lambda: draw_cabinet("side", "lower"))
for _color in ("red", "green", "gray"):
    add(f"rug_{_color}", "furniture", lambda c=_color: draw_rug(c))
for _cloth in ("curtain", "sheet"):
    for _half in ("lower", "upper"):
        add(f"curtain_{_cloth}_{_half}", "furniture", lambda c=_cloth, h=_half: draw_curtain(c, h))
    add(f"curtain_{_cloth}_gathered", "furniture", lambda c=_cloth: draw_curtain_gathered(c))
add("bars", "furniture", draw_bars)
add("bars_red", "furniture", lambda: draw_bars("red"))
add("steel_step_top", "furniture", lambda: draw_steel_step("top"))
add("steel_step_side", "furniture", lambda: draw_steel_step("side"))
add("concrete_step_top", "furniture", lambda: draw_concrete_step("top"))
add("concrete_step_side", "furniture", lambda: draw_concrete_step("side"))


# --- Stage 16: «Цех «Ржавчина»» — the walls and the floor of the foundry (the zone set rust) ---------------------------
# A foundry of the fifties left in a hurry, as the Institute built it: factory brick black with soot over the fires, the
# partitions of riveted sheet steel bleeding rust at the seams, a ribbed cast-iron floor. Darker and warmer than the
# hospital, but not darker than a lit floor needs (the zone's darkness sinks dim pixels): grime is stains, not black.

FACTORY_BRICK: RGB = (112, 70, 56)
MORTAR: RGB = (104, 96, 86)
SHEET: RGB = (86, 92, 84)        # the grey-green paint of the sheets, gone dull
CAST_IRON: RGB = (92, 90, 86)


def draw_brick(wear_name: str, variant: int) -> np.ndarray:
    """
    Factory brick in a running bond, courses of 4 px, each brick its own shade of fired red; soot spreads down from above
    and grime up from the floor; worn — mortar washed out of the joints, salt bloom; ruined — bricks spalled and gone.
    """
    wear = wear_index(wear_name)
    seed = seed_of("brick", wear_name, variant)
    rand = Rand(seed)
    image = canvas(FACTORY_BRICK)
    ys, xs = np.mgrid[0:S, 0:S]
    course = ys // 4
    joint = (ys % 4 == 3) | (((xs + (course % 2) * 4) % 8) == 7)
    bricks = ~joint
    for row in range(4):
        for col in range(3):
            cell = bricks & (course == row) & (((xs + (row % 2) * 4) // 8) == col)
            shade_mask(image, cell, 226 + rand.below(48))
    tint_mask(image, joint, MORTAR, 256)
    unevenness(image, seed + 1, 12 + 6 * wear, 4, bricks)
    mottle(image, seed + 2, 266, 232, 160 + 140 * wear, bricks, size=1)
    # Soot from the fires of the shop: heavier at the top of the block.
    soot = value_noise(S, S, 6, seed + 3) + (S - 1 - ys) * 6
    tint_mask(image, soot > 230 - 24 * wear, SOOT, 60 + 30 * wear)
    if wear >= 1:
        tint_mask(image, joint, GRIME, 70 + 40 * wear)
        # Salt bloom: whitish patches where the wall drank water.
        bloom = value_noise(S, S, 4, seed + 4) > 214 - 20 * wear
        tint_mask(image, bloom & bricks, (168, 160, 146), 60 + 20 * wear)
    if wear == 2:
        for _ in range(rand.between(2, 3)):
            row, col = rand.below(4), rand.below(2)
            x0 = col * 8 + (row % 2) * 4 - (4 if row % 2 else 0)
            hole = bricks & (course == row) & (xs >= max(0, x0)) & (xs < min(S, x0 + 7))
            tint_mask(image, hole, (52, 40, 36), 256)
            mottle(image, seed + 5, 280, 220, 500, hole, size=1)
        crack(image, rand, rand.between(2, 13), 0, rand.between(6, 12), (60, 44, 38), True)
    return finish(image)


def draw_sheet(wear_name: str, variant: int) -> np.ndarray:
    """
    Riveted sheet steel on a frame: a seam every 8 px down the block with a row of rivets, the paint dull grey-green;
    worn — rust bleeding from the rivets and the seams, the paint flaking; ruined — the sheet holed and bent, rust brown.
    """
    wear = wear_index(wear_name)
    seed = seed_of("sheet", wear_name, variant)
    rand = Rand(seed)
    image = canvas(SHEET)
    ys, xs = np.mgrid[0:S, 0:S]
    unevenness(image, seed, 10 + 4 * wear, 8)
    seam = (xs % 8 == 0)
    shade_mask(image, seam, 168)
    shade_mask(image, xs % 8 == 1, 288)
    rivets = ((xs % 8 == 2) | (xs % 8 == 6)) & (ys % 4 == 1)
    shade_mask(image, rivets, 300)
    shade_mask(image, ((xs % 8 == 2) | (xs % 8 == 6)) & (ys % 4 == 2), 196)
    mottle(image, seed + 1, 262, 238, 120 + 120 * wear, ~seam, size=2)
    if wear >= 1:
        for x in range(S):
            if x % 8 in (2, 6) and rand.below(3) <= wear:
                length = rand.between(2, 4 + 3 * wear)
                for y in range(1 + 4 * rand.below(3), min(S, 2 + length + 4 * rand.below(3))):
                    put(image, x, y, RUST, 120 + 40 * wear)
        flakes = value_noise(S, S, 4, seed + 2) > 206 - 24 * wear
        tint_mask(image, flakes & ~seam, RUST, 90 + 40 * wear)
    if wear == 2:
        cx, cy = rand.between(4, 11), rand.between(4, 11)
        hole = blob(rand, S, S, cx, cy, rand.between(1, 3), rand.between(1, 2), 2)
        tint_mask(image, hole, (30, 24, 22), 256)
        rim = np.zeros_like(hole)
        rim[1:, :] |= hole[:-1, :]
        rim[:-1, :] |= hole[1:, :]
        rim[:, 1:] |= hole[:, :-1]
        rim[:, :-1] |= hole[:, 1:]
        tint_mask(image, rim & ~hole, scale(RUST, 150), 256)
        speckle(image, seed + 3, [(scale(RUST, 160), 70), (RUST, 60)])
    return finish(image)


def draw_cast_iron(wear_name: str, variant: int) -> np.ndarray:
    """
    The floor of the shops: cast-iron plates 8 px square with raised ribs in a lattice, black with oil and sand ground
    into them; worn — rust in the hollows, the ribs rubbed bright; ruined — a plate cracked across, sand and slag on it.
    """
    wear = wear_index(wear_name)
    seed = seed_of("cast_iron", wear_name, variant)
    rand = Rand(seed)
    image = canvas(CAST_IRON)
    ys, xs = np.mgrid[0:S, 0:S]
    unevenness(image, seed, 12, 8)
    edge = (xs % 8 == 0) | (ys % 8 == 0)
    rib = ((xs % 8 == 4) | (ys % 8 == 4)) & ~edge
    hollow = ~edge & ~rib
    shade_mask(image, edge, 150)
    shade_mask(image, rib, 290 + 10 * wear)
    shade_mask(image, hollow, 224)
    speckle(image, seed + 1, [(scale(CAST_IRON, 150), 40), ((118, 104, 82), 24)], hollow)
    mottle(image, seed + 2, 262, 236, 140 + 120 * wear, hollow, size=1)
    oil = blob(rand, S, S, rand.between(3, 12), rand.between(3, 12), rand.between(2, 4), rand.between(2, 3), 3)
    tint_mask(image, oil, SOOT, 50 + 30 * wear)
    if wear >= 1:
        rust = value_noise(S, S, 4, seed + 3) > 196 - 26 * wear
        tint_mask(image, rust & hollow, RUST, 70 + 30 * wear)
    if wear == 2:
        crack(image, rand, rand.between(1, 14), 0, S, (40, 38, 36), True)
        speckle(image, seed + 4, [((132, 120, 96), 70), ((70, 58, 50), 50)])
    return finish(image)


for _wear in WEARS:
    for _v in range(VARIANTS):
        add(f"brick_{_wear}_{_v}", "walls: brick (rust)", lambda w=_wear, v=_v: draw_brick(w, v))
        add(f"sheet_{_wear}_{_v}", "walls: sheet steel (rust)", lambda w=_wear, v=_v: draw_sheet(w, v))
        add(f"cast_iron_{_wear}_{_v}", "floors: cast iron (rust)", lambda w=_wear, v=_v: draw_cast_iron(w, v))


# --- Stage 17: «Архив «Тишина»» — the walls and the floor of the archive (the zone set silence) -------------------------
# A state archive dug under the city: the readers' floors in oak and parquet, as solemn as a library was meant to be, the
# vault under them limewashed concrete with the seams of its formwork. Everything is a little too neat: nobody ran here,
# they were asked to be quiet. Browns and grey-greens, muted; the dust is lighter than what it lies on.

OAK: RGB = (106, 76, 50)
OAK_DRY: RGB = (142, 118, 88)    # where the varnish is gone
VAULT: RGB = (136, 140, 128)     # limewash over concrete, a breath of green in it
PARQUET: RGB = (124, 90, 58)
BITUMEN: RGB = (40, 34, 30)      # under a strip that came out


def draw_oak(wear_name: str, variant: int) -> np.ndarray:
    """
    Oak wainscot, a framed panel a block: stiles and rails round a bevelled field, dark varnish; worn — the varnish dulled
    and scratched, dry wood showing at the edges; ruined — the field split, a board of it gone, the dark behind.
    """
    wear = wear_index(wear_name)
    seed = seed_of("oak", wear_name, variant)
    rand = Rand(seed)
    image = canvas(OAK)
    ys, xs = np.mgrid[0:S, 0:S]
    grain = value_noise(S, S, 3, seed)
    everywhere = np.ones((S, S), dtype=bool)
    shade_mask(image, (grain > 150) & (xs % 3 == variant % 3), 232)
    unevenness(image, seed + 1, 10 + 4 * wear, 8)
    frame = (xs <= 1) | (xs >= S - 2) | (ys <= 1) | (ys >= S - 2)
    shade_mask(image, frame, 268)
    # The joint of the frame and the bevel of the field: a dark line, a light one inside it.
    shade_mask(image, ((xs == 2) | (xs == S - 3)) & (ys >= 2) & (ys <= S - 3), 176)
    shade_mask(image, ((ys == 2) | (ys == S - 3)) & (xs >= 2) & (xs <= S - 3), 176)
    shade_mask(image, (ys == 3) & (xs >= 3) & (xs <= S - 4), 300)
    shade_mask(image, (xs == 3) & (ys >= 3) & (ys <= S - 4), 288)
    shade_mask(image, (xs == 0) | (ys == S - 1), 190)
    mottle(image, seed + 2, 262, 238, 120 + 120 * wear, everywhere, size=1)
    if wear >= 1:
        dry = value_noise(S, S, 4, seed + 3) > 214 - 22 * wear
        tint_mask(image, dry, OAK_DRY, 80 + 30 * wear)
        for _ in range(2 + wear):
            x, y = rand.between(3, 12), rand.between(3, 11)
            for step in range(rand.between(2, 4)):
                put(image, x + step, y + step // 2, OAK_DRY, 180)
    if wear == 2:
        crack(image, rand, rand.between(5, 10), 3, 11, (52, 36, 26), True)
        x = rand.between(4, 9)
        gone = (xs >= x) & (xs <= x + 2) & (ys >= 5 + rand.below(3)) & (ys <= 12)
        tint_mask(image, gone, (34, 26, 22), 256)
        shade_mask(image, (xs == x + 3) & (ys >= 5) & (ys <= 12), 300)
    return finish(image)


def draw_vault(wear_name: str, variant: int) -> np.ndarray:
    """
    The vault: limewashed concrete with the seams of its formwork every 8 px, tie holes in a row; worn — the wash rubbed
    off in patches, damp climbing; ruined — the concrete spalled down to a rusted bar.
    """
    wear = wear_index(wear_name)
    seed = seed_of("vault", wear_name, variant)
    rand = Rand(seed)
    image = canvas(VAULT)
    ys, xs = np.mgrid[0:S, 0:S]
    everywhere = np.ones((S, S), dtype=bool)
    unevenness(image, seed, 14 + 4 * wear, 4)
    shade_mask(image, ys % 8 == 7, 206)
    shade_mask(image, ys % 8 == 0, 270)
    shade_mask(image, (xs == (variant * 5 + 3) % S) & (ys < 8), 224)
    for x in (4, 12):
        put(image, x, 3, scale(VAULT, 150))
        put(image, x, 4, scale(VAULT, 286))
    mottle(image, seed + 1, 262, 240, 140 + 120 * wear, everywhere, size=2)
    if wear >= 1:
        bare = value_noise(S, S, 5, seed + 2) > 206 - 24 * wear
        tint_mask(image, bare, CONCRETE, 170)
        damp = value_noise(S, S, 6, seed + 3) + ys * 6 > 250 - 20 * wear
        tint_mask(image, damp, DAMP, 50 + 20 * wear)
    if wear == 2:
        cx, cy = rand.between(4, 11), rand.between(4, 10)
        hole = blob(rand, S, S, cx, cy, rand.between(3, 4), rand.between(2, 3), 3)
        tint_mask(image, hole, (84, 80, 74), 256)
        speckle(image, seed + 4, [((112, 108, 100), 160), ((60, 58, 54), 120)], hole)
        tint_mask(image, hole & (xs == cx), RUST, 230)
        crack(image, rand, cx, cy + 2, rand.between(4, 7), (70, 70, 64), True)
    return finish(image)


def parquet_strips(xs: np.ndarray, ys: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """The strips of the parquet: squares of 8 px, four strips each, the grain turned from square to square. Gives the
    number of each pixel's strip and the joints between the strips."""
    square = (xs // 8) + 2 * (ys // 8)
    along_x = ((xs // 8) + (ys // 8)) % 2 == 0
    strip = np.where(along_x, ys % 8 // 2, xs % 8 // 2)
    joint = np.where(along_x, (ys % 2 == 1) & (ys % 8 != 7), (xs % 2 == 1) & (xs % 8 != 7))
    return square * 4 + strip, joint


def draw_parquet(wear_name: str, variant: int) -> np.ndarray:
    """
    Oak parquet in squares of four strips, waxed; worn — the wax trodden off along the middle, grey dust in the joints;
    ruined — strips come up and gone, black bitumen under them.
    """
    wear = wear_index(wear_name)
    seed = seed_of("parquet", wear_name, variant)
    rand = Rand(seed)
    image = canvas(PARQUET)
    ys, xs = np.mgrid[0:S, 0:S]
    strips, joint = parquet_strips(xs, ys)
    for number in range(16):
        shade_mask(image, strips == number, 226 + rand.below(50))
    shade_mask(image, joint, 226)
    shade_mask(image, (xs % 8 == 7) | (ys % 8 == 7), 206)
    grain = value_noise(S, S, 2, seed + 1)
    shade_mask(image, grain > 190, 240)
    mottle(image, seed + 2, 262, 240, 100 + 120 * wear, None, size=1)
    if wear >= 1:
        trodden = value_noise(S, S, 5, seed + 3) > 190 - 22 * wear
        tint_mask(image, trodden, (132, 120, 102), 80 + 30 * wear)
    if wear == 2:
        for number in sorted({rand.below(16) for _ in range(3)}):
            tint_mask(image, strips == number, BITUMEN, 256)
        speckle(image, seed + 4, [((92, 80, 64), 40)])
    return finish(image)


def draw_parquet_creaky(variant: int) -> np.ndarray:
    """
    A board of the parquet that creaks: a long pale plank laid in by a repair, sprung up from its bed — a black gap all
    round it, its raised edge catching the light, two nail heads working out. It has to be seen from three steps away in a
    dim light: it is the lightest and the darkest thing on the floor.
    """
    seed = seed_of("parquet_creaky", variant)
    rand = Rand(seed)
    image = draw_parquet("worn", variant).astype(np.int32)
    ys, xs = np.mgrid[0:S, 0:S]
    along_x = variant % 2 == 0
    u, v = (xs, ys) if along_x else (ys, xs)
    low = 4 + variant // 2 * 3
    plank = (v >= low) & (v <= low + 5) & (u >= 1) & (u <= S - 2)
    gap = (v >= low - 1) & (v <= low + 6) & ~plank
    tint_mask(image, gap, (26, 20, 16), 256)
    tint_mask(image, plank, (166, 134, 94), 256)
    grain = value_noise(S, S, 3, seed)
    shade_mask(image, plank & (grain > 168), 232)
    shade_mask(image, plank & (v == low), 300)
    shade_mask(image, plank & (v == low + 5), 196)
    crack_at = rand.between(5, 10)
    tint_mask(image, plank & (u == crack_at) & (v >= low + 1) & (v <= low + 3), (70, 52, 38), 256)
    for nail in (3, S - 4):
        tint_mask(image, plank & (u == nail) & (v == low + 2), (58, 56, 54), 256)
        shade_mask(image, plank & (u == nail + 1) & (v == low + 2), 300)
    return finish(image)


for _wear in WEARS:
    for _v in range(VARIANTS):
        add(f"oak_{_wear}_{_v}", "walls: oak (silence)", lambda w=_wear, v=_v: draw_oak(w, v))
        add(f"vault_{_wear}_{_v}", "walls: vault (silence)", lambda w=_wear, v=_v: draw_vault(w, v))
        add(f"parquet_{_wear}_{_v}", "floors: parquet (silence)", lambda w=_wear, v=_v: draw_parquet(w, v))
for _v in range(VARIANTS):
    add(f"parquet_creaky_{_v}", "floors: parquet (silence)", lambda v=_v: draw_parquet_creaky(v))


# --- Output ------------------------------------------------------------------------------------------------------

def override_of(item: Texture) -> Path:
    return OVERRIDES / item.path


def pixels(item: Texture) -> np.ndarray:
    """What the texture is: the hand-drawn override if there is one, else the drawing."""
    override = override_of(item)
    if override.exists():
        with Image.open(override) as image:
            return np.asarray(image.convert("RGBA"))
    return item.draw()


def to_image(array: np.ndarray) -> Image.Image:
    return Image.fromarray(np.ascontiguousarray(array, dtype=np.uint8))


def write_textures() -> None:
    names = set()
    for item in TEXTURES:
        if item.name in names:
            raise ValueError(f"texture {item.name} twice")
        names.add(item.name)
        target = ASSETS / item.path
        target.parent.mkdir(parents=True, exist_ok=True)
        override = override_of(item)
        if override.exists():
            shutil.copyfile(override, target)
            print(f"copied override {override.relative_to(ROOT)}")
            continue
        to_image(item.draw()).save(target, format="PNG")
    stale = [path for path in (ASSETS / FOLDER).glob("*.png") if path.stem not in names]
    for path in stale:
        path.unlink()
        print(f"removed {path.relative_to(ROOT)} (no longer drawn)")
    print(f"wrote {len(TEXTURES)} textures into {(ASSETS / FOLDER).relative_to(ROOT)}")


def check_textures() -> int:
    failures = 0
    names = {item.name for item in TEXTURES}
    for item in TEXTURES:
        target = ASSETS / item.path
        relative = str(target.relative_to(ROOT))
        if not target.exists():
            annotate("error", "texture is missing; run python tools/gen_env_textures.py", relative)
            failures += 1
            continue
        with Image.open(target) as committed:
            actual = np.asarray(committed.convert("RGBA"))
        expected = pixels(item)
        if actual.shape != expected.shape or not np.array_equal(actual, expected):
            source = "art/overrides" if override_of(item).exists() else "tools/gen_env_textures.py"
            annotate("error", f"texture differs from {source}; run python tools/gen_env_textures.py and commit the result", relative)
            failures += 1
    for path in sorted((ASSETS / FOLDER).glob("*.png")):
        if path.stem not in names:
            annotate("error", "texture is not drawn by tools/gen_env_textures.py; remove it or draw it", str(path.relative_to(ROOT)))
            failures += 1
    if failures == 0:
        print(f"all {len(TEXTURES)} Institute textures match the generator")
    return failures


def write_preview(path: Path) -> None:
    """The sample sheet: every texture at x4 by group, then a wall, a floor and a ceiling assembled as in a room."""
    font = ImageFont.load_default()
    zoom, pad, label = 4, 6, 14
    groups: dict[str, list[Texture]] = {}
    for item in TEXTURES:
        groups.setdefault(item.group, []).append(item)
    tile = S * zoom
    per_row = 24
    rows = []
    for group, items in groups.items():
        for start in range(0, len(items), per_row):
            rows.append((group if start == 0 else "", items[start:start + per_row]))
    mock = room_mockups()
    width = max(per_row * (tile + 2) + 2 * pad, mock.width + 2 * pad)
    height = len(rows) * (tile + label + 4) + 2 * pad + mock.height + label + pad
    sheet = Image.new("RGBA", (width, height), (24, 24, 26, 255))
    draw = ImageDraw.Draw(sheet)
    y = pad
    for title, items in rows:
        if title:
            draw.text((pad, y), title, fill=(220, 220, 220, 255), font=font)
        y += label
        for index, item in enumerate(items):
            image = to_image(pixels(item)).resize((tile, tile), Image.Resampling.NEAREST)
            sheet.alpha_composite(image, (pad + index * (tile + 2), y))
        y += tile + 4
    draw.text((pad, y), "assembled: walls of each paint (intact | worn | ruined), the floors and the ceilings", fill=(220, 220, 220, 255), font=font)
    sheet.alpha_composite(mock, (pad, y + label))
    path.parent.mkdir(parents=True, exist_ok=True)
    sheet.convert("RGB").save(path, format="PNG")
    print(f"wrote sample sheet {path.relative_to(ROOT)}")


def by_name() -> dict[str, Texture]:
    return {item.name: item for item in TEXTURES}


def room_mockups() -> Image.Image:
    """Walls 3 blocks high and 4 wide for each paint and wear (low, band, high), the floors below them, x3."""
    names = by_name()
    zoom = 3
    blocks_w, gap = 4, 8
    panels = []
    for paint in PAINT:
        for wear in WEARS:
            wall = np.zeros((S * 4, S * blocks_w, 4), dtype=np.uint8)
            for bx in range(blocks_w):
                v = (bx * 7 + len(paint) + WEARS.index(wear)) % VARIANTS
                wall[0:S, bx * S:(bx + 1) * S] = pixels(names[f"whitewash_{wear}_{v}"])
                wall[S:2 * S, bx * S:(bx + 1) * S] = pixels(names[f"painted_{paint}_band_{wear}_{v}"])
                wall[2 * S:3 * S, bx * S:(bx + 1) * S] = pixels(names[f"painted_{paint}_low_{wear}_{v}"])
                floor = "linoleum_brown" if paint in ("green", "ochre") else "terrazzo"
                wall[3 * S:4 * S, bx * S:(bx + 1) * S] = pixels(names[f"{floor}_{wear}_{(v + 1) % VARIANTS}"])
            panels.append(to_image(wall).resize((S * blocks_w * zoom, S * 4 * zoom), Image.Resampling.NEAREST))
    per_row = 6
    rows = (len(panels) + per_row - 1) // per_row
    pw, ph = panels[0].size
    sheet = Image.new("RGBA", (per_row * (pw + gap), rows * (ph + gap) + (S * 2 * zoom + gap) * 2), (24, 24, 26, 255))
    for index, panel in enumerate(panels):
        sheet.alpha_composite(panel, ((index % per_row) * (pw + gap), (index // per_row) * (ph + gap)))
    # Floors and ceilings as strips 8 blocks long (two rows each, the variants mixed).
    y = rows * (ph + gap)
    strips = [f"linoleum_brown", "linoleum_gray", "floor_tile", "terrazzo", "concrete_floor", "steel_floor", "ceiling", "ceiling_panel",
              "tiled", "plaster", "concrete"]
    x = 0
    for strip in strips:
        for wear in WEARS:
            image = np.zeros((S * 2, S * 2, 4), dtype=np.uint8)
            for by in range(2):
                for bx in range(2):
                    v = (bx * 3 + by * 5 + WEARS.index(wear)) % VARIANTS
                    image[by * S:(by + 1) * S, bx * S:(bx + 1) * S] = pixels(names[f"{strip}_{wear}_{v}"])
            scaled = to_image(image).resize((S * 2 * zoom, S * 2 * zoom), Image.Resampling.NEAREST)
            if x + scaled.width > sheet.width:
                x = 0
                y += scaled.height + gap
            sheet.alpha_composite(scaled, (x, y))
            x += scaled.width + gap
    return sheet


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--check", action="store_true", help="only compare committed textures with the generator")
    mode.add_argument("--preview-only", action="store_true", help="only write the sample sheet")
    parser.add_argument("--preview", type=Path, default=BUILD / "previews" / "env_textures.png", help="sample sheet path")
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
