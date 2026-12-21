"""The things of the archive «Тишина» (stage 17): their textures (for tools/gen_textures.py) and their block states, models
and item definitions (for tools/gen_models.py).

The walls and the floor of the zone (oak wainscot, the vault, the parquet with its creaking boards) are surfaces of the
Institute (tools/gen_env_textures.py, tools/env_models.py); here are the things a team reads, moves and is given away by:

    stack_shelf      a block of the fixed stacks: folders, box files, books or an empty bay; cracked — its bracket gave way,
                     it is about to come down
    mobile_shelf     a block of a carriage of the mobile stacks (rows along z): its ends carry the handwheel and the number
                     of the row; the file a card names sticks out of a side with a red tag
    card_cabinet     a cabinet of the catalogue: small drawers, or one big drawer with its letters on a plate; pulled out
    reading_lamp     the green lamp of a reading table; lit, an island of light
    post_station     a station of the pneumatic post, two blocks high: the desk and the mouth, its lamp green when the line
                     has pressure, red while it gathers it
    post_tube        the brass tube of the post along walls and ceilings
    noise_book       a book on the floor with a spring clapper in its spine; sprung, it lies open
    shelf_rubble     boards, folders and books a rack left when it came down
    typewriter, globe, bust, book_cart, microfilm_reader, paper_stack, flat_file, newspaper_rack   the furniture of the rooms

Everything follows docs/ART.md: muted, nothing pure, one light per thing, readable in the dark by what glows and in night
vision by lightness. The blocks are those of dev.polnoch.archive; their properties and values are the Java ones.
"""

from __future__ import annotations

import numpy as np

from envlib import RGB, S, Rand, blend, blob, canvas, clear, draw_text, finish, mottle, put, rect, scale, seed_of, shade_mask, speckle, text_width, tint_mask, \
    unevenness
from foundry_art import B, FACING_Y, box, front_cube, item_definition

Json = dict

OAK: RGB = (106, 76, 50)
STEEL: RGB = (96, 106, 98)       # the grey-green enamel of the racks
STEEL_DARK: RGB = (58, 66, 62)
BRASS: RGB = (150, 122, 66)
SHADE: RGB = (44, 96, 68)        # the green glass of a reading lamp
SHADE_LIT: RGB = (112, 190, 128)
GLOW: RGB = (255, 226, 160)
PAPER: RGB = (178, 168, 140)
BOARD: RGB = (132, 106, 76)      # box files, cardboard
DARK: RGB = (24, 20, 18)
TAG: RGB = (168, 44, 34)         # the red of the goals: only a file a card names wears it
PLASTER: RGB = (176, 172, 158)
SPINES: list[RGB] = [(96, 70, 56), (70, 82, 72), (122, 112, 92), (68, 74, 90), (112, 98, 72), (150, 144, 126), (92, 52, 46)]
ALL = np.ones((S, S), dtype=bool)

FILLS = ("folders", "boxes", "books", "empty")
FILL_VARIANTS = 2
MOBILE_VARIANTS = 3
ROWS = 5                          # the numbers a wheel can carry (MobileShelfBlock.ROW, 0 — no wheel)
RANGES = ("А-Г", "Д-К", "Л-П", "Р-У", "Ф-Я")   # what the plates of the drawers say (CatalogTask.RANGES)
RUBBLE_VARIANTS = 3


# --- The stacks ------------------------------------------------------------------------------------------------------

def rack(image: np.ndarray, rand: Rand, fill: str) -> None:
    """Two shelves of a steel rack a block high, filled: folders on edge, box files with labels, books, or next to nothing."""
    for y0 in (1, 9):
        rect(image, 1, y0, 15, y0 + 6, DARK)
        if fill == "empty":
            if rand.below(2):
                x = rand.between(2, 9)
                rect(image, x, y0 + 4, x + rand.between(3, 5), y0 + 6, rand.pick(SPINES))
            rect(image, 1, y0 + 5, 15, y0 + 6, (44, 40, 36))
            continue
        x = 1
        while x < 15:
            if fill == "boxes":
                width = rand.between(4, 5)
                color = scale(BOARD, rand.between(210, 270))
                rect(image, x, y0 + 1, min(15, x + width - 1), y0 + 6, color)
                rect(image, x, y0 + 1, min(15, x + width - 1), y0 + 2, scale(color, 290))
                rect(image, x + 1, y0 + 3, min(15, x + width - 2), y0 + 5, PAPER)
                x += width
                continue
            width = rand.between(1, 2) if fill == "folders" else rand.between(2, 3)
            if rand.below(8) == 0:
                x += width
                continue
            color = rand.pick(SPINES) if fill == "books" else scale(rand.pick([PAPER, BOARD, (122, 112, 92), (150, 144, 126)]), rand.between(200, 260))
            top = y0 + rand.below(2)
            rect(image, x, top, min(15, x + width), y0 + 6, color)
            if fill == "books":
                put(image, x, top + 1, scale(BRASS, 220))
                put(image, x, y0 + 4, scale(color, 150))
            else:
                put(image, x, top + 2, scale(color, 150))
            x += width


def uprights(image: np.ndarray) -> None:
    """The steel of the rack: its shelves' edges and its perforated posts."""
    ys, xs = np.mgrid[0:S, 0:S]
    for y in (0, 7, 8, 15):
        tint_mask(image, ys == y, STEEL, 256)
    shade_mask(image, (ys == 7) | (ys == 15), 190)
    posts = (xs == 0) | (xs == 15)
    tint_mask(image, posts, scale(STEEL, 236), 256)
    for y in range(2, S, 3):
        put(image, 0, y, STEEL_DARK)
        put(image, 15, y, STEEL_DARK)


def draw_stack_front(fill: str, variant: int) -> np.ndarray:
    seed = seed_of("stack_front", fill, variant)
    image = canvas(STEEL)
    rack(image, Rand(seed), fill)
    uprights(image)
    mottle(image, seed + 1, 262, 236, 140, ALL, size=1)
    return finish(image)


def draw_stack_cracked(variant: int) -> np.ndarray:
    """A rack about to come down: its middle shelf hangs off one bracket, the folders slid into the low corner, white dust."""
    seed = seed_of("stack_cracked", variant)
    rand = Rand(seed)
    image = canvas(STEEL)
    rack(image, rand, "folders")
    uprights(image)
    ys, xs = np.mgrid[0:S, 0:S]
    slope = (xs * 5) // 16 if variant % 2 == 0 else ((15 - xs) * 5) // 16
    gap = (ys >= 5) & (ys <= 12) & (xs >= 1) & (xs <= 14)
    tint_mask(image, gap, DARK, 256)
    shelf = (ys == 6 + slope) | (ys == 7 + slope)
    tint_mask(image, shelf & (xs >= 1) & (xs <= 14), scale(STEEL, 290), 256)
    for x in range(2, 14):
        if rand.below(3):
            y = 6 + int(slope[0, x])
            for up in range(1, rand.between(2, 4)):
                put(image, x, y - up, rand.pick([PAPER, BOARD, (150, 144, 126)]))
    # The torn bracket and the crack of the post, bright metal in it: the sign one learns to look for.
    side = 1 if variant % 2 == 0 else 14
    for y in range(3, 13):
        put(image, side if y % 3 else side + (1 if side == 1 else -1), y, (206, 200, 184))
    speckle(image, seed + 2, [((196, 190, 172), 60)])
    return finish(image)


def draw_stack_side() -> np.ndarray:
    """The end of a rack: a sheet of enamelled steel, its edges folded, a paper label in a holder."""
    seed = seed_of("stack_side")
    image = canvas(STEEL)
    ys, xs = np.mgrid[0:S, 0:S]
    unevenness(image, seed, 10, 8)
    shade_mask(image, (xs == 0) | (ys == 0), 290)
    shade_mask(image, (xs == 15) | (ys == 15), 180)
    rect(image, 5, 4, 11, 8, STEEL_DARK)
    rect(image, 6, 5, 10, 7, PAPER)
    mottle(image, seed + 1, 262, 236, 200, ALL)
    speckle(image, seed + 2, [((104, 70, 48), 24)])
    return finish(image)


def draw_stack_top() -> np.ndarray:
    """The top of a rack: a steel sheet under grey dust, a bundle of papers left on it."""
    seed = seed_of("stack_top")
    image = canvas(scale(STEEL, 210))
    unevenness(image, seed, 16, 4)
    mottle(image, seed + 1, 276, 232, 500, ALL)
    rect(image, 4, 5, 11, 11, scale(BOARD, 220))
    rect(image, 5, 6, 10, 10, scale(PAPER, 230))
    rect(image, 7, 5, 8, 11, scale(BOARD, 160))
    return finish(image)


def draw_mobile_front(variant: int, case: bool) -> np.ndarray:
    """The face of a carriage: three narrow shelves of folders; with the file a card names, it sticks out, a red tag on it."""
    seed = seed_of("mobile_front", variant)
    rand = Rand(seed)
    image = canvas(scale(STEEL, 236))
    for y0 in (1, 6, 11):
        rect(image, 0, y0, 16, y0 + 4, DARK)
        x = 0
        while x < 16:
            width = rand.between(1, 3)
            if rand.below(9):
                color = scale(rand.pick([PAPER, BOARD, (122, 112, 92), (150, 144, 126), (98, 104, 96)]), rand.between(190, 256))
                rect(image, x, y0 + rand.below(2), min(16, x + width), y0 + 4, color)
                put(image, x, y0 + 2, scale(color, 150))
            x += width
    ys = np.mgrid[0:S, 0:S][0]
    tint_mask(image, (ys == 0) | (ys == 5) | (ys == 10) | (ys == 15), scale(STEEL, 236), 256)
    mottle(image, seed + 1, 262, 238, 120, ALL, size=1)
    if case:
        rect(image, 5, 4, 11, 11, (52, 40, 32))
        rect(image, 6, 4, 10, 11, (196, 184, 150))
        rect(image, 6, 4, 10, 5, (222, 212, 180))
        rect(image, 7, 6, 9, 9, TAG)
        put(image, 9, 10, (120, 110, 88))
    return finish(image)


def mobile_panel() -> np.ndarray:
    seed = seed_of("mobile_end")
    image = canvas((118, 124, 112))
    ys, xs = np.mgrid[0:S, 0:S]
    unevenness(image, seed, 10, 8)
    shade_mask(image, (xs <= 1) | (xs >= 14), 206)
    shade_mask(image, xs == 2, 290)
    mottle(image, seed + 1, 262, 238, 180, ALL)
    speckle(image, seed + 2, [((104, 70, 48), 20), (STEEL_DARK, 20)])
    return image


def draw_mobile_end() -> np.ndarray:
    return finish(mobile_panel())


def draw_mobile_wheel(row: int) -> np.ndarray:
    """The end of a carriage at the height of the hands: the three-spoked wheel, black and brass, the number of the row."""
    image = mobile_panel()
    ys, xs = np.mgrid[0:S, 0:S]
    cx, cy = 7.5, 9.0
    d2 = (xs - cx) ** 2 + (ys - cy) ** 2
    rim = (d2 <= 5.6 ** 2) & (d2 >= 4.0 ** 2)
    shade_mask(image, d2 <= 6.3 ** 2, 190)
    tint_mask(image, rim, (40, 38, 36), 256)
    tint_mask(image, rim & (ys < 7), (86, 84, 78), 200)
    spoke = ((np.abs(xs - cx) <= 0.6) & (ys <= cy)) | ((np.abs((xs - cx) * 0.58 - (ys - cy)) <= 0.7) & (xs >= cx)) \
        | ((np.abs((cx - xs) * 0.58 - (ys - cy)) <= 0.7) & (xs <= cx))
    tint_mask(image, spoke & (d2 <= 4.6 ** 2), (74, 72, 66), 256)
    tint_mask(image, d2 <= 1.6 ** 2, BRASS, 256)
    rect(image, 11, 0, 16, 7, STEEL_DARK)
    rect(image, 11, 0, 16, 6, (214, 206, 178))
    draw_text(image, str(row), 12, 0, (44, 36, 30))
    return finish(image)


def draw_mobile_top() -> np.ndarray:
    seed = seed_of("mobile_top")
    image = canvas((108, 112, 102))
    ys, xs = np.mgrid[0:S, 0:S]
    unevenness(image, seed, 14, 4)
    shade_mask(image, xs == 7, 200)
    mottle(image, seed + 1, 272, 234, 420, ALL)
    return finish(image)


# --- The catalogue ----------------------------------------------------------------------------------------------------

def draw_card_front() -> np.ndarray:
    """Small drawers of a card cabinet, three by four, each with a brass holder for its label and a pull."""
    seed = seed_of("card_front")
    image = canvas(OAK)
    ys, xs = np.mgrid[0:S, 0:S]
    unevenness(image, seed, 12, 4)
    shade_mask(image, (xs % 5 == 0) | (ys % 4 == 3), 150)
    shade_mask(image, (xs % 5 == 1) & (ys % 4 != 3), 284)
    for y in range(0, S, 4):
        for x in (2, 7, 12):
            put(image, x, y + 1, scale(PAPER, 220))
            put(image, x + 1, y + 1, scale(PAPER, 236))
            put(image, x, y + 2, BRASS)
    mottle(image, seed + 1, 262, 238, 160, ALL, size=1)
    return finish(image)


def draw_card_plate(plate: int, open_: bool) -> np.ndarray:
    """
    The one big drawer of a cabinet a card is looked for in: its letters on a cream plate in brass, a cup pull under it;
    pulled out — the dark over the cards and their dog-eared edges.
    """
    seed = seed_of("card_plate", plate)
    image = canvas(scale(OAK, 270))
    ys, xs = np.mgrid[0:S, 0:S]
    unevenness(image, seed, 10, 4)
    shade_mask(image, (xs == 0) | (ys == 0), 300)
    shade_mask(image, (xs == 15) | (ys == 15), 150)
    if open_:
        rect(image, 1, 0, 15, 6, DARK)
        for x in range(2, 14):
            rect(image, x, 2 + (x * 7 + plate) % 3, x + 1, 6, scale(PAPER, 200 + (x * 37) % 60))
        for y in range(S - 1, 5, -1):
            shade_mask(image, ys == y, 256 + (y - 6) * 3)
    rect(image, 0, 7 if open_ else 3, 16, 14 if open_ else 10, scale(BRASS, 236))
    top = 8 if open_ else 4
    rect(image, 1, top, 15, top + 5, (214, 204, 172))
    text = RANGES[plate - 1]
    draw_text(image, text, (S - text_width(text)) // 2 + (1 if text_width(text) % 2 == 0 else 0), top, (40, 32, 28))
    if not open_:
        rect(image, 6, 11, 10, 13, BRASS)
        rect(image, 6, 13, 10, 14, scale(BRASS, 150))
    mottle(image, seed + 1, 260, 244, 80, ALL, size=1)
    return finish(image)


def draw_card_side() -> np.ndarray:
    seed = seed_of("card_side")
    image = canvas(scale(OAK, 230))
    ys, xs = np.mgrid[0:S, 0:S]
    unevenness(image, seed, 12, 8)
    shade_mask(image, (xs % 4 == 3) & ((ys + xs) % 5 != 0), 236)
    shade_mask(image, (ys == 0) | (xs == 0), 290)
    shade_mask(image, (ys == 15) | (xs == 15), 180)
    mottle(image, seed + 1, 262, 238, 160, ALL, size=1)
    return finish(image)


# --- The reading lamp -------------------------------------------------------------------------------------------------

def draw_reading_lamp(lit: bool) -> np.ndarray:
    """The sheet of the lamp: rows 0–5 its green glass, rows 6–9 the under side of the glass, the rest brass."""
    seed = seed_of("reading_lamp")
    image = canvas(BRASS)
    glass = SHADE_LIT if lit else SHADE
    rect(image, 0, 0, 16, 6, glass)
    rect(image, 0, 0, 16, 1, scale(glass, 310))
    rect(image, 0, 5, 16, 6, scale(glass, 190 if not lit else 300))
    rect(image, 0, 6, 16, 10, GLOW if lit else scale(PLASTER, 200))
    rect(image, 6, 7, 10, 9, (255, 246, 220) if lit else scale(PLASTER, 240))
    ys, xs = np.mgrid[0:S, 0:S]
    brass = ys >= 10
    shade_mask(image, brass & (xs % 4 == 0), 300)
    shade_mask(image, brass & (xs % 4 == 3), 170)
    mottle(image, seed, 262, 240, 120, brass, size=1)
    return finish(image)


# --- The pneumatic post -----------------------------------------------------------------------------------------------

def post_panel(seed: int) -> np.ndarray:
    image = canvas((92, 78, 62))
    ys, xs = np.mgrid[0:S, 0:S]
    unevenness(image, seed, 12, 8)
    shade_mask(image, (xs == 0) | (ys == 0), 290)
    shade_mask(image, (xs == 15) | (ys == 15), 170)
    for x, y in ((1, 1), (14, 1), (1, 14), (14, 14)):
        put(image, x, y, scale(BRASS, 290))
    mottle(image, seed + 1, 262, 238, 160, ALL, size=1)
    return image


def draw_post_mouth(ready: bool) -> np.ndarray:
    """The mouth of a station: a round brass hatch, a gauge at its left, the lamp of the line at its right."""
    image = post_panel(seed_of("post_mouth"))
    ys, xs = np.mgrid[0:S, 0:S]
    d2 = (xs - 7.5) ** 2 + (ys - 9.5) ** 2
    tint_mask(image, d2 <= 5.4 ** 2, scale(BRASS, 200), 256)
    tint_mask(image, d2 <= 4.6 ** 2, BRASS, 256)
    tint_mask(image, (d2 <= 4.6 ** 2) & (d2 >= 3.6 ** 2) & (ys < 9), scale(BRASS, 310), 256)
    tint_mask(image, d2 <= 3.0 ** 2, (30, 26, 24), 256)
    rect(image, 7, 8, 9, 12, scale(BRASS, 280))
    # The gauge: a white dial, the needle up when there is pressure.
    tint_mask(image, (xs - 2.5) ** 2 + (ys - 3.0) ** 2 <= 2.3 ** 2, (206, 202, 186), 256)
    put(image, 2, 2 if ready else 3, (60, 30, 26))
    put(image, 3 if ready else 1, 1 if ready else 4, (60, 30, 26))
    lamp = (112, 220, 128) if ready else (214, 58, 40)
    rect(image, 11, 1, 15, 5, (40, 36, 34))
    rect(image, 12, 2, 14, 4, lamp)
    put(image, 12, 2, blend(lamp, (255, 255, 255), 140))
    return finish(image)


def draw_post_base() -> np.ndarray:
    """The desk of a station: a rack of three empty capsules, a slot for the receipts."""
    image = post_panel(seed_of("post_base"))
    for x in (2, 6, 10):
        rect(image, x, 3, x + 4, 12, DARK)
        rect(image, x + 1, 4, x + 3, 12, (120, 124, 116))
        rect(image, x + 1, 4, x + 3, 5, scale(BRASS, 280))
        rect(image, x + 1, 11, x + 3, 12, scale(BRASS, 220))
        put(image, x + 1, 7, (170, 174, 164))
    rect(image, 4, 13, 12, 14, DARK)
    return finish(image)


def draw_post_side() -> np.ndarray:
    return finish(post_panel(seed_of("post_side")))


def draw_post_tube() -> np.ndarray:
    """A brass tube along x (the rows of the sheet round it), a coupling every block, verdigris under the coupling."""
    seed = seed_of("post_tube")
    image = canvas(BRASS)
    ys, xs = np.mgrid[0:S, 0:S]
    for row, light in enumerate((176, 230, 300, 330, 280, 236, 200, 160, 176, 230, 300, 330, 280, 236, 200, 160)):
        shade_mask(image, ys == row, light)
    collar = (xs >= 6) & (xs <= 9)
    shade_mask(image, collar, 210)
    shade_mask(image, (xs == 6), 300)
    tint_mask(image, ((xs == 5) | (xs == 10)) & (ys % 8 >= 5), (76, 112, 92), 150)
    mottle(image, seed, 264, 236, 160, ALL, size=1)
    return finish(image)


# --- The book that shouts, the rubble ----------------------------------------------------------------------------------

def draw_noise_book(sprung: bool) -> np.ndarray:
    """
    Shut: a thick book in blue-green cloth lying on the floor (red is for the goals), too thick for its boards — the spring in its spine holds it
    ajar, the brass tongue of the clapper shows. Sprung: it lies open, its pages out, the tongue up.
    """
    seed = seed_of("noise_book", sprung)
    image = clear()
    cloth: RGB = (38, 88, 98)
    if not sprung:
        rect(image, 3, 2, 13, 14, scale(cloth, 160))
        rect(image, 4, 3, 13, 13, cloth)
        rect(image, 4, 3, 5, 13, scale(cloth, 190))
        rect(image, 6, 4, 12, 5, scale(BRASS, 240))
        rect(image, 6, 11, 12, 12, scale(BRASS, 240))
        rect(image, 12, 3, 13, 13, (206, 196, 166))
        rect(image, 7, 7, 11, 9, BRASS)
        put(image, 8, 7, scale(BRASS, 320))
    else:
        rect(image, 0, 3, 16, 13, scale(cloth, 200))
        rect(image, 1, 4, 8, 12, (206, 196, 166))
        rect(image, 8, 4, 15, 12, (196, 186, 156))
        for y in range(5, 12, 2):
            rect(image, 2, y, 7, y + 1, (142, 132, 110))
            rect(image, 9, y, 14, y + 1, (134, 124, 102))
        rect(image, 7, 2, 9, 14, BRASS)
        rect(image, 7, 2, 8, 14, scale(BRASS, 320))
    shown = image[:, :, 3] > 0
    mottle(image, seed, 262, 240, 120, shown, size=1)
    return finish(image)


def draw_rubble(variant: int) -> np.ndarray:
    """What a rack left when it came down: boards at every angle, folders burst open, bent steel, pale dust over all."""
    seed = seed_of("shelf_rubble", variant)
    rand = Rand(seed)
    image = canvas((40, 34, 30))
    ys, xs = np.mgrid[0:S, 0:S]
    for _ in range(9):
        cx, cy = rand.between(0, 15), rand.between(0, 15)
        color = rand.pick([PAPER, scale(PAPER, 200), BOARD, (122, 112, 92), (96, 70, 56), (150, 144, 126)])
        slope = rand.between(-3, 3) / 4
        width, length = rand.between(1, 2), rand.between(3, 6)
        sheet = (np.abs((ys - cy) - slope * (xs - cx)) <= width) & (np.abs(xs - cx) <= length)
        tint_mask(image, sheet, scale(color, rand.between(200, 270)), 256)
        shade_mask(image, (np.abs((ys - cy) - slope * (xs - cx) - width) < 0.8) & (np.abs(xs - cx) <= length), 170)
    for _ in range(2):
        cx, cy = rand.between(2, 13), rand.between(2, 13)
        slope = rand.between(-5, 5) / 4
        bar = (np.abs((ys - cy) - slope * (xs - cx)) <= 0.8) & (np.abs(xs - cx) <= 7)
        tint_mask(image, bar, scale(STEEL, 280), 256)
    speckle(image, seed + 1, [((196, 190, 172), 70), (DARK, 60)])
    mottle(image, seed + 2, 264, 236, 200, ALL, size=1)
    return finish(image)


# --- The furniture ----------------------------------------------------------------------------------------------------

def draw_typewriter() -> np.ndarray:
    """The sheet of a typewriter: rows 0–5 the keys, rows 6–11 the black body with its name, rows 12–15 the roller."""
    image = canvas((44, 46, 46))
    for y in range(0, 6, 2):
        for x in range(1 + y // 2 % 2, 15, 2):
            put(image, x, y + 1, (196, 190, 170))
    rect(image, 0, 6, 16, 12, (36, 38, 38))
    rect(image, 0, 6, 16, 7, (72, 74, 72))
    rect(image, 5, 8, 11, 9, scale(BRASS, 230))
    rect(image, 0, 12, 16, 16, (24, 24, 24))
    rect(image, 4, 12, 12, 16, (206, 200, 178))
    rect(image, 5, 14, 10, 15, (120, 114, 100))
    return finish(image)


def draw_globe() -> np.ndarray:
    """The globe of the reading hall: a sea gone brown, lands in ochre, a brass meridian; its stand below."""
    seed = seed_of("globe")
    rand = Rand(seed)
    image = canvas((74, 92, 92))
    for _ in range(5):
        land = blob(rand, S, S, rand.between(1, 14), rand.between(1, 11), rand.between(2, 4), rand.between(1, 3), 3)
        tint_mask(image, land, (146, 122, 76), 230)
    ys, xs = np.mgrid[0:S, 0:S]
    shade_mask(image, ys % 4 == 3, 226)
    shade_mask(image, xs % 5 == 4, 232)
    rect(image, 0, 12, 16, 16, OAK)
    rect(image, 0, 12, 16, 13, BRASS)
    mottle(image, seed + 1, 264, 238, 160, ALL, size=1)
    return finish(image)


def draw_bust(face: bool) -> np.ndarray:
    """The founder of the Institute in plaster: a heavy brow, empty eyes, the end of the nose knocked off."""
    seed = seed_of("bust")
    image = canvas(PLASTER)
    unevenness(image, seed, 12, 4)
    ys, xs = np.mgrid[0:S, 0:S]
    if face:
        rect(image, 4, 5, 7, 7, scale(PLASTER, 130))
        rect(image, 9, 5, 12, 7, scale(PLASTER, 130))
        rect(image, 3, 4, 13, 5, scale(PLASTER, 290))
        rect(image, 7, 6, 9, 10, scale(PLASTER, 290))
        rect(image, 7, 9, 9, 10, (120, 114, 102))
        rect(image, 5, 11, 11, 12, scale(PLASTER, 150))
        rect(image, 4, 12, 12, 14, scale(PLASTER, 226))
    else:
        shade_mask(image, (ys < 8) & ((xs + ys) % 4 == 0), 216)
    mottle(image, seed + 1, 264, 236, 260, ALL, size=1)
    speckle(image, seed + 2, [(scale(PLASTER, 180), 40)])
    return finish(image)


def draw_book_cart() -> np.ndarray:
    """The side of a librarian's cart: two shelves of books waiting to go back, an oak frame."""
    seed = seed_of("book_cart")
    rand = Rand(seed)
    image = canvas(scale(OAK, 250))
    for y0 in (1, 8):
        rect(image, 1, y0, 15, y0 + 5, DARK)
        x = 1
        while x < 15:
            width = rand.between(1, 3)
            color = rand.pick(SPINES)
            rect(image, x, y0 + rand.below(3), min(15, x + width), y0 + 5, color)
            put(image, x, y0 + 3, scale(BRASS, 210))
            x += width
    mottle(image, seed + 1, 262, 238, 140, ALL, size=1)
    return finish(image)


def draw_microfilm(front: bool) -> np.ndarray:
    """A microfilm reader: a grey hood round a screen that still glows a little; the side is louvred steel."""
    seed = seed_of("microfilm", front)
    image = canvas((112, 116, 110))
    unevenness(image, seed, 10, 8)
    ys, xs = np.mgrid[0:S, 0:S]
    if front:
        rect(image, 2, 2, 14, 11, (30, 32, 32))
        rect(image, 3, 3, 13, 10, (120, 144, 128))
        rect(image, 4, 4, 12, 5, (164, 186, 164))
        for y in (6, 8):
            rect(image, 4, y, 11, y + 1, (84, 104, 92))
        for x in (4, 7, 10):
            put(image, x, 13, (52, 54, 52))
    else:
        shade_mask(image, (ys % 3 == 0) & (xs >= 3) & (xs <= 12), 170)
    shade_mask(image, (xs == 0) | (ys == 0), 290)
    shade_mask(image, (xs == 15) | (ys == 15), 170)
    mottle(image, seed + 1, 262, 240, 120, ALL, size=1)
    return finish(image)


def draw_paper_stack(top: bool) -> np.ndarray:
    """Bundles of files tied with string and left on the floor."""
    seed = seed_of("paper_stack", top)
    rand = Rand(seed)
    image = canvas(scale(PAPER, 236))
    ys, xs = np.mgrid[0:S, 0:S]
    if top:
        unevenness(image, seed, 14, 4)
        rect(image, 7, 0, 9, 16, scale(BOARD, 190))
        rect(image, 0, 7, 16, 9, scale(BOARD, 200))
        rect(image, 3, 3, 6, 5, (120, 108, 84))
    else:
        for y in range(S):
            shade_mask(image, ys == y, 200 + rand.below(70))
        for y in (5, 10):
            shade_mask(image, ys == y, 130)
        rect(image, 7, 0, 9, 16, scale(BOARD, 180))
    mottle(image, seed + 1, 262, 240, 160, ALL, size=1)
    return finish(image)


def draw_flat_file(face: str) -> np.ndarray:
    """A plan chest: five shallow drawers for maps, brass pulls; on its top a map weighed down and forgotten."""
    seed = seed_of("flat_file", face)
    image = canvas(scale(OAK, 240))
    ys, xs = np.mgrid[0:S, 0:S]
    unevenness(image, seed, 12, 8)
    if face == "front":
        shade_mask(image, ys % 3 == 0, 150)
        shade_mask(image, ys % 3 == 1, 280)
        for y in range(1, S, 3):
            rect(image, 3, y + 1, 5, y + 2, BRASS)
            rect(image, 11, y + 1, 13, y + 2, BRASS)
    elif face == "top":
        rect(image, 2, 3, 14, 13, (178, 168, 134))
        tint_mask(image, blob(Rand(seed), S, S, 6, 8, 3, 2, 3), (120, 136, 116), 200)
        rect(image, 10, 5, 13, 6, (150, 110, 70))
        rect(image, 2, 3, 4, 5, (70, 66, 60))
    mottle(image, seed + 1, 262, 238, 140, ALL, size=1)
    return finish(image)


def draw_newspaper_rack() -> np.ndarray:
    """Newspapers on their sticks, hung one over another; the headlines have run."""
    seed = seed_of("newspaper_rack")
    rand = Rand(seed)
    image = canvas((186, 178, 154))
    ys, xs = np.mgrid[0:S, 0:S]
    for y0 in (0, 8):
        rect(image, 0, y0, 16, y0 + 1, scale(OAK, 230))
        rect(image, 2, y0 + 2, 14, y0 + 4, (72, 68, 62))
        for y in range(y0 + 5, y0 + 8):
            for x in range(1, 15):
                if x % 5 and rand.below(4):
                    put(image, x, y, (128, 122, 106))
    mottle(image, seed + 1, 262, 238, 160, ALL, size=1)
    return finish(image)


# --- The key items ----------------------------------------------------------------------------------------------------

def draw_request_slip() -> np.ndarray:
    """A request slip of the archive: a narrow cream form, a stamp, the shelf mark written in ink."""
    image = clear()
    rect(image, 3, 1, 13, 15, (150, 140, 114))
    rect(image, 3, 1, 12, 14, (210, 200, 168))
    rect(image, 4, 2, 11, 3, (92, 70, 54))
    for y in (5, 7):
        rect(image, 4, y, 11, y + 1, (160, 150, 124))
    for x, y in ((4, 9), (5, 10), (6, 9), (7, 10), (8, 9), (9, 10), (10, 9)):
        put(image, x, y, (44, 52, 88))
    rect(image, 8, 11, 11, 13, (156, 60, 48))
    return finish(image)


def draw_case_file() -> np.ndarray:
    """A case file: a buff folder tied with tape, «ДЕЛО» in a frame, the red tag of the stacks."""
    image = clear()
    rect(image, 2, 2, 14, 15, (92, 72, 50))
    rect(image, 2, 2, 13, 14, (164, 134, 92))
    rect(image, 2, 2, 13, 3, (196, 166, 120))
    rect(image, 4, 5, 11, 9, (208, 196, 160))
    rect(image, 5, 6, 10, 7, (70, 56, 46))
    rect(image, 5, 8, 9, 9, (150, 136, 108))
    rect(image, 7, 10, 8, 14, (120, 96, 66))
    rect(image, 10, 11, 13, 14, TAG)
    return finish(image)


TEXTURES: list[tuple[str, object, int]] = [
    *[(f"textures/block/stack_front_{f}_{v}.png", (lambda f=f, v=v: draw_stack_front(f, v)), 8) for f in FILLS for v in range(FILL_VARIANTS)],
    *[(f"textures/block/stack_cracked_{v}.png", (lambda v=v: draw_stack_cracked(v)), 8) for v in range(FILL_VARIANTS)],
    ("textures/block/stack_side.png", draw_stack_side, 8),
    ("textures/block/stack_top.png", draw_stack_top, 8),
    *[(f"textures/block/mobile_front_{v}.png", (lambda v=v: draw_mobile_front(v, False)), 8) for v in range(MOBILE_VARIANTS)],
    ("textures/block/mobile_front_case.png", lambda: draw_mobile_front(0, True), 8),
    ("textures/block/mobile_end.png", draw_mobile_end, 8),
    *[(f"textures/block/mobile_wheel_{row}.png", (lambda r=row: draw_mobile_wheel(r)), 8) for row in range(1, ROWS + 1)],
    ("textures/block/mobile_top.png", draw_mobile_top, 8),
    ("textures/block/card_front.png", draw_card_front, 8),
    *[(f"textures/block/card_plate_{p}.png", (lambda p=p: draw_card_plate(p, False)), 8) for p in range(1, len(RANGES) + 1)],
    *[(f"textures/block/card_plate_{p}_open.png", (lambda p=p: draw_card_plate(p, True)), 8) for p in range(1, len(RANGES) + 1)],
    ("textures/block/card_side.png", draw_card_side, 8),
    ("textures/block/reading_lamp.png", lambda: draw_reading_lamp(False), 8),
    ("textures/block/reading_lamp_lit.png", lambda: draw_reading_lamp(True), 8),
    ("textures/block/post_mouth.png", lambda: draw_post_mouth(False), 8),
    ("textures/block/post_mouth_ready.png", lambda: draw_post_mouth(True), 8),
    ("textures/block/post_base.png", draw_post_base, 8),
    ("textures/block/post_side.png", draw_post_side, 8),
    ("textures/block/post_tube.png", draw_post_tube, 8),
    ("textures/block/noise_book.png", lambda: draw_noise_book(False), 8),
    ("textures/block/noise_book_sprung.png", lambda: draw_noise_book(True), 8),
    *[(f"textures/block/shelf_rubble_{v}.png", (lambda v=v: draw_rubble(v)), 8) for v in range(RUBBLE_VARIANTS)],
    ("textures/block/typewriter.png", draw_typewriter, 8),
    ("textures/block/globe.png", draw_globe, 8),
    ("textures/block/bust_face.png", lambda: draw_bust(True), 8),
    ("textures/block/bust.png", lambda: draw_bust(False), 8),
    ("textures/block/book_cart.png", draw_book_cart, 8),
    ("textures/block/microfilm_front.png", lambda: draw_microfilm(True), 8),
    ("textures/block/microfilm_side.png", lambda: draw_microfilm(False), 8),
    ("textures/block/paper_stack_side.png", lambda: draw_paper_stack(False), 8),
    ("textures/block/paper_stack_top.png", lambda: draw_paper_stack(True), 8),
    ("textures/block/flat_file_front.png", lambda: draw_flat_file("front"), 8),
    ("textures/block/flat_file_side.png", lambda: draw_flat_file("side"), 8),
    ("textures/block/flat_file_top.png", lambda: draw_flat_file("top"), 8),
    ("textures/block/newspaper_rack.png", draw_newspaper_rack, 8),
    ("textures/item/request_slip.png", draw_request_slip, 8),
    ("textures/item/case_file.png", draw_case_file, 8),
    # A block model may only use the sprites of the blocks atlas: the task items are drawn among the blocks too.
    ("textures/block/task_item_request_slip.png", draw_request_slip, 8),
    ("textures/block/task_item_case_file.png", draw_case_file, 8),
]


# --- Models ------------------------------------------------------------------------------------------------------------

def cube(north: str, south: str, east: str, west: str, up: str, down: str, particle: str) -> Json:
    return {"parent": "minecraft:block/cube", "textures": {"particle": B + particle, "north": B + north, "south": B + south, "east": B + east,
                                                          "west": B + west, "up": B + up, "down": B + down}}


def entry(model: str, y: int = 0, x: int = 0, **more) -> Json:
    result: Json = {"model": B + model}
    if x:
        result["x"] = x
    if y:
        result["y"] = y
    return result | more


def boxed(texture: str, x0, y0, z0, x1, y1, z1, uv: list[float], up: list[float] | None = None, down: list[float] | None = None) -> Json:
    """A box whose sides share one piece of the sheet, its top and bottom another."""
    return box(x0, y0, z0, x1, y1, z1, {**{side: (texture, uv) for side in ("north", "south", "east", "west")}, "up": (texture, up or uv),
                                        "down": (texture, down or up or uv)})


def sheet_model(name: str, elements: list[Json], shade: bool = True) -> Json:
    result: Json = {"textures": {"particle": B + name, "all": B + name}, "elements": elements}
    if not shade:
        result["ambientocclusion"] = False
    return result


def reading_lamp(name: str) -> Json:
    """A brass foot, a stem, the long green shade over it: 8/16 wide, 11/16 high."""
    t = "#all"
    return sheet_model(name, [
        boxed(t, 5, 0, 6, 11, 1, 10, [4, 12, 10, 13], [4, 11, 10, 15]),
        boxed(t, 7, 1, 7, 9, 7, 9, [6, 10, 8, 16]),
        box(2, 7, 5, 14, 11, 11, {"north": (t, [0, 1, 12, 5]), "south": (t, [0, 1, 12, 5]), "east": (t, [0, 1, 6, 5]), "west": (t, [0, 1, 6, 5]),
                                  "up": (t, [0, 0, 12, 5]), "down": (t, [0, 6, 12, 10])}),
    ], shade=False)


def post_tube() -> Json:
    """The tube along x, 6/16 thick, in the middle of its block."""
    t = "#all"
    side, end = [0, 0, 16, 8], [6, 0, 12, 6]
    return sheet_model("post_tube", [box(0, 5, 5, 16, 11, 11, {"north": (t, side), "south": (t, side), "up": (t, side), "down": (t, side),
                                                               "east": (t, end), "west": (t, end)})])


def noise_book(name: str, sprung: bool) -> Json:
    t = "#all"
    if sprung:
        return sheet_model(name, [box(0, 0, 3, 16, 2, 13, {"up": (t, [0, 3, 16, 13]), "down": (t, [0, 3, 16, 13]), "north": (t, [0, 12, 16, 13]),
                                                           "south": (t, [0, 12, 16, 13]), "east": (t, [0, 12, 10, 13]), "west": (t, [0, 12, 10, 13])}),
                                  box(7, 2, 5, 9, 6, 11, {side: (t, [7, 3, 9, 9]) for side in ("north", "south", "east", "west", "up")})], shade=False)
    return sheet_model(name, [box(3, 0, 2, 13, 4, 14, {"up": (t, [3, 2, 13, 14]), "down": (t, [3, 2, 13, 14]), "north": (t, [3, 4, 13, 8]),
                                                       "south": (t, [3, 4, 13, 8]), "east": (t, [11, 3, 13, 13]), "west": (t, [4, 3, 6, 13])})], shade=False)


def typewriter() -> Json:
    t = "#all"
    return sheet_model("typewriter", [
        box(2, 0, 3, 14, 3, 13, {"north": (t, [2, 9, 14, 12]), "south": (t, [2, 9, 14, 12]), "east": (t, [3, 9, 13, 12]), "west": (t, [3, 9, 13, 12]),
                                 "up": (t, [2, 0, 14, 6]), "down": (t, [2, 9, 14, 12])}),
        box(3, 3, 8, 13, 6, 13, {side: (t, [3, 6, 13, 9]) for side in ("north", "south", "east", "west", "up")}),
        box(1, 6, 9, 15, 8, 12, {side: (t, [0, 12, 16, 16]) for side in ("north", "south", "east", "west", "up", "down")}),
    ])


def globe() -> Json:
    t = "#all"
    return sheet_model("globe", [
        boxed(t, 5, 0, 5, 11, 2, 11, [4, 13, 10, 15]),
        boxed(t, 7, 2, 7, 9, 4, 9, [0, 12, 2, 13]),
        boxed(t, 3, 4, 3, 13, 14, 13, [0, 0, 12, 12]),
    ])


def bust() -> Json:
    """Drawn facing north: the shoulders, the head, the brow."""
    t, f = "#all", "#face"
    result = sheet_model("bust", [
        boxed(t, 3, 0, 4, 13, 4, 12, [2, 10, 12, 14], [2, 2, 12, 10]),
        box(4, 4, 4, 12, 14, 12, {"north": (f, [3, 3, 13, 15]), "south": (t, [3, 3, 13, 15]), "east": (t, [3, 3, 13, 15]), "west": (t, [3, 3, 13, 15]),
                                  "up": (t, [4, 4, 12, 12]), "down": (t, [4, 4, 12, 12])}),
    ])
    result["textures"]["face"] = B + "bust_face"
    return result


def book_cart() -> Json:
    t = "#all"
    side, end = [0, 0, 16, 14], [1, 0, 11, 14]
    return sheet_model("book_cart", [box(0, 2, 3, 16, 15, 13, {"north": (t, side), "south": (t, side), "east": (t, end), "west": (t, end),
                                                               "up": (t, [0, 13, 16, 16]), "down": (t, [0, 13, 16, 16])}),
                                     boxed(t, 1, 0, 4, 3, 2, 12, [0, 14, 2, 16]), boxed(t, 13, 0, 4, 15, 2, 12, [0, 14, 2, 16])])


def microfilm_reader() -> Json:
    f, s = "#front", "#side"
    return {"textures": {"particle": B + "microfilm_side", "front": B + "microfilm_front", "side": B + "microfilm_side"},
            "elements": [box(1, 0, 3, 15, 13, 15, {"north": (f, [1, 1, 15, 14]), "south": (s, [1, 1, 15, 14]), "east": (s, [2, 1, 14, 14]),
                                                   "west": (s, [2, 1, 14, 14]), "up": (s, [1, 2, 15, 14]), "down": (s, [1, 2, 15, 14])})]}


def paper_stack() -> Json:
    s, t = "#side", "#top"
    return {"textures": {"particle": B + "paper_stack_top", "side": B + "paper_stack_side", "top": B + "paper_stack_top"},
            "elements": [box(1, 0, 2, 9, 9, 14, {"north": (s, [1, 7, 9, 16]), "south": (s, [1, 7, 9, 16]), "east": (s, [2, 7, 14, 16]), "west": (s, [2, 7, 14, 16]),
                                                 "up": (t, [1, 2, 9, 14]), "down": (t, [1, 2, 9, 14])}),
                         box(9, 0, 3, 15, 5, 12, {"north": (s, [2, 11, 8, 16]), "south": (s, [2, 11, 8, 16]), "east": (s, [3, 11, 12, 16]), "west": (s, [3, 11, 12, 16]),
                                                  "up": (t, [3, 3, 9, 12]), "down": (t, [3, 3, 9, 12])})]}


def newspaper_rack() -> Json:
    """A stand across the block, two rows of papers on sticks on each side."""
    t = "#all"
    return sheet_model("newspaper_rack", [box(0, 1, 6, 16, 16, 10, {"north": (t, [0, 0, 16, 15]), "south": (t, [0, 0, 16, 15]), "east": (t, [0, 0, 4, 15]),
                                                                    "west": (t, [0, 0, 4, 15]), "up": (t, [0, 0, 16, 1]), "down": (t, [0, 0, 16, 1])}),
                                          boxed(t, 1, 0, 3, 3, 1, 13, [0, 0, 2, 1]), boxed(t, 13, 0, 3, 15, 1, 13, [0, 0, 2, 1])])


def facing_variants(model: str, **props: str) -> dict[str, Json]:
    tail = "".join(f",{name}={value}" for name, value in props.items())
    return {f"facing={facing}{tail}": entry(model, y) for facing, y in FACING_Y.items()}


def files() -> dict[str, Json]:
    result: dict[str, Json] = {}

    def model(name: str, value: Json) -> None:
        result[f"models/block/{name}.json"] = value

    def states(name: str, variants: Json) -> None:
        result[f"blockstates/{name}.json"] = {"variants": variants}

    def item(name: str, of: str) -> None:
        result[f"items/{name}.json"] = item_definition(B + of)

    # The fixed stacks: a rack along x shows its folders to the north and the south, one along z to the east and the west.
    variants: Json = {}
    for fill in FILLS:
        names = [f"stack_{fill}_{v}" for v in range(FILL_VARIANTS)]
        for v, name in enumerate(names):
            front, back = f"stack_front_{fill}_{v}", f"stack_front_{fill}_{(v + 1) % FILL_VARIANTS}"
            model(name, cube(front, back, "stack_side", "stack_side", "stack_top", "stack_side", "stack_side"))
        for axis, y in (("x", 0), ("z", 90)):
            variants[f"axis={axis},cracked=false,fill={fill}"] = [entry(name, (y + turn) % 360) for name in names for turn in (0, 180)]
            variants[f"axis={axis},cracked=true,fill={fill}"] = [entry(f"stack_cracked_{v}", y) for v in range(FILL_VARIANTS)]
    for v in range(FILL_VARIANTS):
        model(f"stack_cracked_{v}", cube(f"stack_cracked_{v}", f"stack_cracked_{(v + 1) % FILL_VARIANTS}", "stack_side", "stack_side", "stack_top", "stack_side", "stack_side"))
    states("stack_shelf", variants)
    item("stack_shelf", "stack_folders_0")

    # The mobile stacks: a carriage runs along z, its folders to the east and the west; its ends — a panel or the wheel.
    variants = {}
    for case in ("none", "west", "east"):
        for v in range(MOBILE_VARIANTS):
            east = "mobile_front_case" if case == "east" else f"mobile_front_{v}"
            west = "mobile_front_case" if case == "west" else f"mobile_front_{(v + 1) % MOBILE_VARIANTS}"
            for end in ("none", "north", "south"):
                for row in range(ROWS + 1):
                    if end == "none" and row:
                        continue
                    face = "mobile_end" if row == 0 else f"mobile_wheel_{row}"
                    name = f"mobile_{case}_{end}_{row}_{v}"
                    model(name, cube(face if end == "north" else "mobile_end", face if end == "south" else "mobile_end", east, west, "mobile_top", "mobile_end",
                                     "mobile_end"))
        for end in ("none", "north", "south"):
            for row in range(ROWS + 1):
                shown = 0 if end == "none" else row
                variants[f"case={case},end={end},row={row}"] = [entry(f"mobile_{case}_{end}_{shown}_{v}") for v in range(MOBILE_VARIANTS)]
    states("mobile_shelf", variants)
    item("mobile_shelf", "mobile_none_north_1_0")

    # The catalogue.
    variants = {}
    for plate in range(len(RANGES) + 1):
        for open_ in ("false", "true"):
            name = "card_cabinet" if plate == 0 else f"card_cabinet_{plate}" + ("_open" if open_ == "true" else "")
            front = "card_front" if plate == 0 else f"card_plate_{plate}" + ("_open" if open_ == "true" else "")
            model(name, front_cube(B + front, B + "card_side"))
            variants.update(facing_variants(name, open=open_, plate=str(plate)))
    states("card_cabinet", variants)
    item("card_cabinet", "card_cabinet_1")

    model("reading_lamp", reading_lamp("reading_lamp"))
    model("reading_lamp_lit", reading_lamp("reading_lamp_lit"))
    states("reading_lamp", {"lit=false": entry("reading_lamp"), "lit=true": entry("reading_lamp_lit")})
    item("reading_lamp", "reading_lamp_lit")

    # The pneumatic post.
    variants = {}
    model("post_base", front_cube(B + "post_base", B + "post_side"))
    for ready in ("false", "true"):
        name = "post_mouth" + ("_ready" if ready == "true" else "")
        model(name, front_cube(B + name, B + "post_side"))
        variants.update(facing_variants("post_base", half="lower", ready=ready))
        variants.update(facing_variants(name, half="upper", ready=ready))
    states("post_station", variants)
    item("post_station", "post_mouth_ready")
    model("post_tube", post_tube())
    states("post_tube", {"axis=x": entry("post_tube"), "axis=y": entry("post_tube", 90, 90), "axis=z": entry("post_tube", 90)})
    item("post_tube", "post_tube")

    model("noise_book", noise_book("noise_book", False))
    model("noise_book_sprung", noise_book("noise_book_sprung", True))
    states("noise_book", {**facing_variants("noise_book", sprung="false"), **facing_variants("noise_book_sprung", sprung="true")})
    item("noise_book", "noise_book")
    for v in range(RUBBLE_VARIANTS):
        model(f"shelf_rubble_{v}", {"parent": "minecraft:block/cube_all", "textures": {"all": B + f"shelf_rubble_{v}"}})
    states("shelf_rubble", {"": [entry(f"shelf_rubble_{v}", y) for v in range(RUBBLE_VARIANTS) for y in (0, 90, 180, 270)]})
    item("shelf_rubble", "shelf_rubble_0")

    # The furniture.
    model("typewriter", typewriter())
    model("bust", bust())
    model("book_cart", book_cart())
    model("microfilm_reader", microfilm_reader())
    model("newspaper_rack", newspaper_rack())
    model("flat_file", {"parent": "minecraft:block/cube", "textures": {
        "particle": B + "flat_file_side", "north": B + "flat_file_front", "south": B + "flat_file_side", "east": B + "flat_file_side",
        "west": B + "flat_file_side", "up": B + "flat_file_top", "down": B + "flat_file_side"}})
    for name in ("typewriter", "bust", "book_cart", "microfilm_reader", "newspaper_rack", "flat_file"):
        states(name, facing_variants(name))
        item(name, name)
    for name, value in (("globe", globe()), ("paper_stack", paper_stack())):
        model(name, value)
        states(name, {"": [entry(name, y) for y in (0, 90, 180, 270)]})
        item(name, name)

    for name in ("request_slip", "case_file"):
        result[f"items/{name}.json"] = item_definition(f"polnoch:item/{name}")
        result[f"models/item/{name}.json"] = {"parent": "minecraft:item/generated", "textures": {"layer0": f"polnoch:item/{name}"}}
    return result
