"""Drawing helpers of the Institute's surfaces (stage 23): an integer random, tileable noise and the layers a surface is
made of — base, mottle, grime, cracks, chips and stains.

Everything is integer math on uint8/int32 arrays, so a texture comes out the same on every machine and
tools/gen_env_textures.py --check can compare pixels. A texture is an (h, w, 4) int32 array while it is drawn; colours
are (r, g, b) tuples. The rule of the art guide (docs/ART.md, «Окружение»): blotches, not noise — the eye at ten blocks
sees 2-pixel spots, single pixels turn into grey ripple.
"""

from __future__ import annotations

import numpy as np

S = 16
RGB = tuple[int, int, int]


# --- Random ----------------------------------------------------------------------------------------------------

def mix32(value: int) -> int:
    """A 32-bit integer hash (the finaliser of MurmurHash3)."""
    value &= 0xFFFFFFFF
    value ^= value >> 16
    value = (value * 0x85EBCA6B) & 0xFFFFFFFF
    value ^= value >> 13
    value = (value * 0xC2B2AE35) & 0xFFFFFFFF
    value ^= value >> 16
    return value


def seed_of(*parts) -> int:
    """A seed from a mix of strings and integers (the name of a texture, its variant)."""
    value = 0x9E3779B9
    for part in parts:
        if isinstance(part, str):
            for char in part.encode("utf-8"):
                value = mix32(value ^ char) + 0x632BE5AB
        else:
            value = mix32(value ^ (int(part) & 0xFFFFFFFF)) + 0x5BD1E995
    return mix32(value)


class Rand:
    """A small deterministic random (a counter through mix32)."""

    def __init__(self, seed: int) -> None:
        self.state = seed & 0xFFFFFFFF
        self.count = 0

    def next(self) -> int:
        self.count += 1
        return mix32(self.state + self.count * 0x9E3779B9)

    def below(self, bound: int) -> int:
        return self.next() % bound if bound > 0 else 0

    def between(self, low: int, high: int) -> int:
        """low..high inclusive."""
        return low + self.below(high - low + 1)

    def chance(self, per_mille: int) -> bool:
        return self.below(1000) < per_mille

    def pick(self, items):
        return items[self.below(len(items))]


def hash_grid(width: int, height: int, seed: int) -> np.ndarray:
    """Per-pixel hash 0..65535 (vectorised mix32 of x, y and the seed)."""
    ys, xs = np.mgrid[0:height, 0:width].astype(np.uint64)
    value = (xs * np.uint64(374761393) + ys * np.uint64(668265263) + np.uint64(seed & 0xFFFFFFFF) * np.uint64(2246822519)) & np.uint64(0xFFFFFFFF)
    value ^= value >> np.uint64(15)
    value = (value * np.uint64(2246822519)) & np.uint64(0xFFFFFFFF)
    value ^= value >> np.uint64(13)
    value = (value * np.uint64(3266489917)) & np.uint64(0xFFFFFFFF)
    value ^= value >> np.uint64(16)
    return (value & np.uint64(0xFFFF)).astype(np.int64)


def value_noise(width: int, height: int, cell: int, seed: int, period_x: int | None = None, period_y: int | None = None) -> np.ndarray:
    """
    Smooth noise 0..255, tileable with the period of the texture: lattice values every `cell` pixels, interpolated
    with integer weights (bilinear). period_x / period_y — the lattice wraps after that many cells (default: the size).
    """
    px = period_x if period_x is not None else max(1, width // cell)
    py = period_y if period_y is not None else max(1, height // cell)
    lattice = hash_grid(px, py, seed) & 0xFF
    ys, xs = np.mgrid[0:height, 0:width]
    gx, fx = xs // cell, xs % cell
    gy, fy = ys // cell, ys % cell
    x0, x1 = gx % px, (gx + 1) % px
    y0, y1 = gy % py, (gy + 1) % py
    a = lattice[y0, x0]
    b = lattice[y0, x1]
    c = lattice[y1, x0]
    d = lattice[y1, x1]
    top = a * (cell - fx) + b * fx
    bottom = c * (cell - fx) + d * fx
    return (top * (cell - fy) + bottom * fy) // (cell * cell)


# --- The canvas ------------------------------------------------------------------------------------------------

def canvas(color: RGB, width: int = S, height: int = S, alpha: int = 255) -> np.ndarray:
    image = np.zeros((height, width, 4), dtype=np.int32)
    image[:, :, 0], image[:, :, 1], image[:, :, 2] = color
    image[:, :, 3] = alpha
    return image


def clear(width: int = S, height: int = S) -> np.ndarray:
    return np.zeros((height, width, 4), dtype=np.int32)


def finish(image: np.ndarray) -> np.ndarray:
    return np.clip(image, 0, 255).astype(np.uint8)


def hexrgb(value: str) -> RGB:
    value = value.lstrip("#")
    return int(value[0:2], 16), int(value[2:4], 16), int(value[4:6], 16)


def scale(color: RGB, per_256: int) -> RGB:
    """A colour times per_256 / 256 (darker under 256, lighter over it)."""
    return tuple(max(0, min(255, c * per_256 // 256)) for c in color)  # type: ignore[return-value]


def blend(a: RGB, b: RGB, per_256: int) -> RGB:
    """a towards b by per_256 / 256."""
    return tuple((x * (256 - per_256) + y * per_256) // 256 for x, y in zip(a, b))  # type: ignore[return-value]


def put(image: np.ndarray, x: int, y: int, color: RGB, alpha: int = 255) -> None:
    h, w = image.shape[:2]
    if 0 <= x < w and 0 <= y < h:
        image[y, x, 0:3] = color
        image[y, x, 3] = alpha


def rect(image: np.ndarray, x0: int, y0: int, x1: int, y1: int, color: RGB, alpha: int = 255) -> None:
    """Fills x0 <= x < x1, y0 <= y < y1."""
    image[y0:y1, x0:x1, 0:3] = color
    image[y0:y1, x0:x1, 3] = alpha


def shade_mask(image: np.ndarray, mask: np.ndarray, per_256: int) -> None:
    """Multiplies the colour under `mask` by per_256 / 256."""
    for channel in range(3):
        image[:, :, channel] = np.where(mask, image[:, :, channel] * per_256 // 256, image[:, :, channel])


def tint_mask(image: np.ndarray, mask: np.ndarray, color: RGB, per_256: int) -> None:
    """Moves the colour under `mask` towards `color` by per_256 / 256."""
    for channel in range(3):
        image[:, :, channel] = np.where(mask, (image[:, :, channel] * (256 - per_256) + color[channel] * per_256) // 256, image[:, :, channel])


def shade_field(image: np.ndarray, field: np.ndarray, region: np.ndarray | None = None) -> None:
    """Multiplies each pixel by field / 256 (an int array of the image's size)."""
    for channel in range(3):
        shaded = image[:, :, channel] * field // 256
        image[:, :, channel] = shaded if region is None else np.where(region, shaded, image[:, :, channel])


# --- Layers ----------------------------------------------------------------------------------------------------

def unevenness(image: np.ndarray, seed: int, amount: int, cell: int = 4, region: np.ndarray | None = None) -> None:
    """Broad, soft unevenness: ±amount (of 256) from tileable noise — paint that is thicker here, a trowel there."""
    noise = value_noise(image.shape[1], image.shape[0], cell, seed)
    field = 256 + (noise - 128) * amount // 128
    shade_field(image, field, region)


def mottle(image: np.ndarray, seed: int, light: int, dark: int, per_mille: int, region: np.ndarray | None = None, size: int = 2) -> None:
    """
    Spots of `size` pixels, lighter (light/256) or darker (dark/256): the wear the eye still sees at ten blocks.
    The spots stay inside the texture (no spot is cut by its edge), so neighbouring variants meet without a seam.
    """
    h, w = image.shape[:2]
    rand = Rand(seed)
    count = w * h * per_mille // (1000 * size * size)
    for _ in range(count):
        x = rand.below(w - size + 1)
        y = rand.below(h - size + 1)
        factor = light if rand.below(2) == 0 else dark
        spot = np.zeros((h, w), dtype=bool)
        spot[y:y + size, x:x + size] = True
        # Ragged spots: a 2x2 spot loses one corner now and then.
        if size == 2 and rand.below(3) == 0:
            spot[y + rand.below(2), x + rand.below(2)] = False
        if region is not None:
            spot &= region
        shade_mask(image, spot, factor)


def speckle(image: np.ndarray, seed: int, colors: list[tuple[RGB, int]], region: np.ndarray | None = None) -> None:
    """Single pixels of other colours (chips of a terrazzo, pores of concrete): (colour, per mille)."""
    h, w = image.shape[:2]
    grid = hash_grid(w, h, seed) % 1000
    low = 0
    for color, per_mille in colors:
        mask = (grid >= low) & (grid < low + per_mille)
        if region is not None:
            mask &= region
        tint_mask(image, mask, color, 256)
        low += per_mille


def blob(rand: Rand, w: int, h: int, cx: int, cy: int, rx: int, ry: int, ragged: int = 3) -> np.ndarray:
    """An irregular blob (an ellipse with a hashed edge): peeled paint, a stain, a missing piece of plaster."""
    ys, xs = np.mgrid[0:h, 0:w]
    dx = (xs - cx) * 64 // max(1, rx)
    dy = (ys - cy) * 64 // max(1, ry)
    edge = hash_grid(w, h, rand.next()) % (ragged * 16 + 1)
    return dx * dx + dy * dy <= (64 * 64) - edge * 64


def crack(image: np.ndarray, rand: Rand, x: int, y: int, length: int, color: RGB, down: bool = True, region: np.ndarray | None = None,
          light: RGB | None = None) -> np.ndarray:
    """A crack: a one-pixel line that wanders down (or sideways), with an optional light lip beside it."""
    h, w = image.shape[:2]
    mask = np.zeros((h, w), dtype=bool)
    for _ in range(length):
        if 0 <= x < w and 0 <= y < h and (region is None or region[y, x]):
            mask[y, x] = True
            if light is not None and 0 <= x + 1 < w and not mask[y, x + 1]:
                put(image, x + 1, y, light)
        step = rand.below(5)
        if down:
            y += 1
            x += (-1 if step == 0 else 1 if step == 1 else 0)
        else:
            x += 1
            y += (-1 if step == 0 else 1 if step == 1 else 0)
    tint_mask(image, mask, color, 256)
    return mask


def ring_stain(image: np.ndarray, rand: Rand, cx: int, cy: int, rx: int, ry: int, color: RGB, strength: int, region: np.ndarray | None = None) -> None:
    """A water stain: a faint inside and a darker tide line at its edge (the yellow rings of a leaking ceiling)."""
    h, w = image.shape[:2]
    outer = blob(rand, w, h, cx, cy, rx, ry, 2)
    inner = blob(rand, w, h, cx, cy, max(1, rx - 1), max(1, ry - 1), 2)
    rim = outer & ~inner
    if region is not None:
        outer &= region
        rim &= region
        inner &= region
    tint_mask(image, inner, color, strength // 2)
    tint_mask(image, rim, color, strength)


def drips(image: np.ndarray, rand: Rand, count: int, color: RGB, strength: int, top: int, bottom: int, region: np.ndarray | None = None) -> None:
    """Streaks that ran down: a darker vertical line, thicker at the top, fading towards its end."""
    h, w = image.shape[:2]
    for _ in range(count):
        x = rand.between(1, w - 2)
        y0 = top
        length = rand.between(max(2, (bottom - top) // 3), max(3, bottom - top))
        for i in range(length):
            y = y0 + i
            if y >= h:
                break
            fade = strength * (length - i) // length
            mask = np.zeros((h, w), dtype=bool)
            mask[y, x] = True
            if i < length // 3 and rand.below(3) == 0 and x + 1 < w - 1:
                mask[y, x + 1] = True
            if region is not None:
                mask &= region
            tint_mask(image, mask, color, fade)


def gradient_rows(image: np.ndarray, rows: range, color: RGB, start: int, end: int, region: np.ndarray | None = None) -> None:
    """Grime towards `color` growing from `start` to `end` (of 256) over the rows (dirt above a baseboard, soot below a ceiling)."""
    h, w = image.shape[:2]
    rows = list(rows)
    for index, y in enumerate(rows):
        strength = start + (end - start) * index // max(1, len(rows) - 1)
        mask = np.zeros((h, w), dtype=bool)
        mask[y, :] = True
        if region is not None:
            mask &= region
        tint_mask(image, mask, color, strength)


def ragged_rows(image: np.ndarray, seed: int, y_top: int, y_bottom: int, color: RGB, strength: int, jitter: int = 2) -> np.ndarray:
    """A band from y_top to y_bottom whose upper edge is ragged (rising damp, a tide of dirt). Returns its mask."""
    h, w = image.shape[:2]
    noise = value_noise(w, 1, 2, seed)[0]
    mask = np.zeros((h, w), dtype=bool)
    for x in range(w):
        start = y_top + (noise[x] * (2 * jitter + 1)) // 256 - jitter
        mask[max(0, start):y_bottom + 1, x] = True
    tint_mask(image, mask, color, strength)
    return mask


def outline(image: np.ndarray, color: RGB) -> None:
    """A one-pixel outline around every opaque pixel, on its transparent neighbours."""
    alpha = image[:, :, 3] > 0
    h, w = alpha.shape
    edge = np.zeros_like(alpha)
    edge[:, 1:] |= alpha[:, :-1]
    edge[:, :-1] |= alpha[:, 1:]
    edge[1:, :] |= alpha[:-1, :]
    edge[:-1, :] |= alpha[1:, :]
    edge &= ~alpha
    image[edge, 0], image[edge, 1], image[edge, 2] = color
    image[edge, 3] = 255


# --- A pixel font with Cyrillic (signs and posters) -------------------------------------------------------------

# Glyphs 5 rows high; '#' is ink. Widths vary (3 by default, 5 for the wide letters).
GLYPHS = {
    "А": [".#.", "#.#", "###", "#.#", "#.#"],
    "Б": ["###", "#..", "##.", "#.#", "##."],
    "В": ["##.", "#.#", "##.", "#.#", "##."],
    "Г": ["###", "#..", "#..", "#..", "#.."],
    "Д": ["..##.", ".#.#.", ".#.#.", "#####", "#...#"],
    "Е": ["###", "#..", "##.", "#..", "###"],
    "Ё": ["###", "#..", "##.", "#..", "###"],
    "Ж": ["#.#.#", "#.#.#", ".###.", "#.#.#", "#.#.#"],
    "З": ["##.", "..#", ".#.", "..#", "##."],
    "И": ["#..#", "#..#", "#.##", "##.#", "#..#"],
    "Й": ["#..#", "#..#", "#.##", "##.#", "#..#"],
    "К": ["#.#", "#.#", "##.", "#.#", "#.#"],
    "Л": [".##", "#.#", "#.#", "#.#", "#.#"],
    "М": ["#...#", "##.##", "#.#.#", "#...#", "#...#"],
    "Н": ["#.#", "#.#", "###", "#.#", "#.#"],
    "О": [".#.", "#.#", "#.#", "#.#", ".#."],
    "П": ["###", "#.#", "#.#", "#.#", "#.#"],
    "Р": ["##.", "#.#", "##.", "#..", "#.."],
    "С": [".##", "#..", "#..", "#..", ".##"],
    "Т": ["###", ".#.", ".#.", ".#.", ".#."],
    "У": ["#.#", "#.#", ".##", "..#", "##."],
    "Ф": [".#.", "###", "#.#", "###", ".#."],
    "Х": ["#.#", "#.#", ".#.", "#.#", "#.#"],
    "Ц": ["#.#.", "#.#.", "#.#.", "####", "...#"],
    "Ч": ["#.#", "#.#", ".##", "..#", "..#"],
    "Ш": ["#.#.#", "#.#.#", "#.#.#", "#.#.#", "#####"],
    "Щ": ["#.#.#.", "#.#.#.", "#.#.#.", "#####.", ".....#"],
    "Ъ": ["##..", ".#..", ".##.", ".#.#", ".##."],
    "Ы": ["#...#", "#...#", "##..#", "#.#.#", "##..#"],
    "Ь": ["#..", "#..", "##.", "#.#", "##."],
    "Э": ["##.", "..#", ".##", "..#", "##."],
    "Ю": ["#.##.", "#.#.#", "###.#", "#.#.#", "#.##."],
    "Я": [".##", "#.#", ".##", "#.#", "#.#"],
    "0": [".#.", "#.#", "#.#", "#.#", ".#."],
    "1": [".#.", "##.", ".#.", ".#.", "###"],
    "2": ["##.", "..#", ".#.", "#..", "###"],
    "3": ["##.", "..#", ".#.", "..#", "##."],
    "4": ["#.#", "#.#", "###", "..#", "..#"],
    "5": ["###", "#..", "##.", "..#", "##."],
    "6": [".##", "#..", "##.", "#.#", ".#."],
    "7": ["###", "..#", ".#.", ".#.", ".#."],
    "8": [".#.", "#.#", ".#.", "#.#", ".#."],
    "9": [".#.", "#.#", ".##", "..#", "##."],
    "№": ["#..#..", "##.#..", "#.##.#", "#..#.#", "#..#.."],
    ".": [".", ".", ".", ".", "#"],
    ",": [".", ".", ".", "#", "#"],
    ":": [".", "#", ".", "#", "."],
    "!": ["#", "#", "#", ".", "#"],
    "-": ["...", "...", "###", "...", "..."],
    "—": ["....", "....", "####", "....", "...."],
    " ": ["..", "..", "..", "..", ".."],
    # Stage 24: the arrows of the signs that show the way.
    "→": ["..#..", "...#.", "#####", "...#.", "..#.."],
    "←": ["..#..", ".#...", "#####", ".#...", "..#.."],
    "↑": ["..#..", ".###.", "#.#.#", "..#..", "..#.."],
    "↓": ["..#..", "..#..", "#.#.#", ".###.", "..#.."],
}


# Marks over a letter, drawn in the row above it (the plates leave that row free).
ACCENTS = {"Й": ".##.", "Ё": "#.#"}


def text_width(text: str) -> int:
    return sum(len(GLYPHS[char][0]) + 1 for char in text) - 1 if text else 0


def draw_text(image: np.ndarray, text: str, x: int, y: int, color: RGB, alpha: int = 255) -> None:
    for char in text:
        glyph = GLYPHS[char]
        for column, ink in enumerate(ACCENTS.get(char, "")):
            if ink == "#":
                put(image, x + column, y - 2, color, alpha)
        for row, line in enumerate(glyph):
            for column, ink in enumerate(line):
                if ink == "#":
                    put(image, x + column, y + row, color, alpha)
        x += len(glyph[0]) + 1
