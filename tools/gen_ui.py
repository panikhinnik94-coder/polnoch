#!/usr/bin/env python3
"""Generates the interface of «аппаратная» (stage 11): the terminal font, the icons, the grain of the film.

    python tools/gen_ui.py            write the font, the icons and the textures into src/main/resources, and the preview
    python tools/gen_ui.py --check    fail if a committed file differs from what the code draws
    python tools/gen_ui.py --preview-only

What it writes (docs/architecture/client.md, «Интерфейс»):

- ``font/terminal.json`` and ``textures/font/terminal.png`` (+ ``terminal_wide.png``): a monospace dot-matrix font of
  the Institute's control room — every glyph 5x7 with two rows of descender and one row above the capitals (Ё, Й),
  6 points from glyph to glyph. Latin, Cyrillic, the punctuation the lang files use and the marks of the interface
  (✔ ○ ◇ ● ▲ ▼ ▸ ★ arrows…). A glyph the font does not have falls back to the game's own font (the last provider).
  Bitmap fonts of the game take a glyph as wide as its rightmost coloured column; a glyph narrower than five columns
  gets one pixel of alpha 1 in its fifth column, so that every glyph advances 6 (invisible: 1/255).
- ``textures/gui/sprites/ui/<name>.png``: the icons, 9x9, white — the HUD tints them.
- ``textures/gui/crt/grain.png``: 128x128 grey noise, the film grain laid over panels and screens.

Everything is drawn from the tables below with integer math: the same pixels on every machine; ``--check`` compares
pixels and JSON, not PNG bytes. The preview (build/previews/ui.png) shows the font at four times its size in both
languages and every icon; CI prints it into the log of the build.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

sys.path.insert(0, str(Path(__file__).resolve().parent))
from polnoch_tools import ASSETS, BUILD, ROOT, annotate  # noqa: E402

CELL_W = 6
CELL_H = 10
GLYPH_W = 5
COLUMNS = 16
ASCENT = 8
WIDE_CELL_W = 12

# --- Glyphs ----------------------------------------------------------------------------------------------------------
#
# A glyph is a list of rows of '#' (ink) and '.' (none), five columns each. Seven rows are the capital's rows 1-7 (row 0
# above the capitals is empty, rows 8-9 below the baseline too); eight or nine rows go on into the descender; ten rows
# give the row above the capitals as well (Ё, Й). Lower case letters have their x-height in rows 3-7.

G: dict[str, list[str]] = {}


def glyph(chars: str, *rows: str) -> None:
    for char in chars:
        G[char] = list(rows)


# Capitals and digits (rows 1-7).
glyph("AА", ".###.", "#...#", "#...#", "#####", "#...#", "#...#", "#...#")
glyph("BВ", "####.", "#...#", "#...#", "####.", "#...#", "#...#", "####.")
glyph("CС", ".###.", "#...#", "#....", "#....", "#....", "#...#", ".###.")
glyph("D", "####.", "#...#", "#...#", "#...#", "#...#", "#...#", "####.")
glyph("EЕ", "#####", "#....", "#....", "####.", "#....", "#....", "#####")
glyph("F", "#####", "#....", "#....", "####.", "#....", "#....", "#....")
glyph("G", ".###.", "#...#", "#....", "#.###", "#...#", "#...#", ".####")
glyph("HН", "#...#", "#...#", "#...#", "#####", "#...#", "#...#", "#...#")
glyph("I", ".###.", "..#..", "..#..", "..#..", "..#..", "..#..", ".###.")
glyph("J", "..###", "...#.", "...#.", "...#.", "...#.", "#..#.", ".##..")
glyph("KК", "#...#", "#..#.", "#.#..", "##...", "#.#..", "#..#.", "#...#")
glyph("L", "#....", "#....", "#....", "#....", "#....", "#....", "#####")
glyph("MМ", "#...#", "##.##", "#.#.#", "#.#.#", "#...#", "#...#", "#...#")
glyph("N", "#...#", "#...#", "##..#", "#.#.#", "#..##", "#...#", "#...#")
glyph("OО", ".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###.")
glyph("PР", "####.", "#...#", "#...#", "####.", "#....", "#....", "#....")
glyph("Q", ".###.", "#...#", "#...#", "#...#", "#.#.#", "#..#.", ".##.#")
glyph("R", "####.", "#...#", "#...#", "####.", "#.#..", "#..#.", "#...#")
glyph("S", ".####", "#....", "#....", ".###.", "....#", "....#", "####.")
glyph("TТ", "#####", "..#..", "..#..", "..#..", "..#..", "..#..", "..#..")
glyph("U", "#...#", "#...#", "#...#", "#...#", "#...#", "#...#", ".###.")
glyph("V", "#...#", "#...#", "#...#", "#...#", "#...#", ".#.#.", "..#..")
glyph("W", "#...#", "#...#", "#...#", "#.#.#", "#.#.#", "#.#.#", ".#.#.")
glyph("XХ", "#...#", "#...#", ".#.#.", "..#..", ".#.#.", "#...#", "#...#")
glyph("Y", "#...#", "#...#", ".#.#.", "..#..", "..#..", "..#..", "..#..")
glyph("Z", "#####", "....#", "...#.", "..#..", ".#...", "#....", "#####")
glyph("0", ".###.", "#...#", "#..##", "#.#.#", "##..#", "#...#", ".###.")
glyph("1", "..#..", ".##..", "..#..", "..#..", "..#..", "..#..", ".###.")
glyph("2", ".###.", "#...#", "....#", "...#.", "..#..", ".#...", "#####")
glyph("3", "#####", "...#.", "..#..", "...#.", "....#", "#...#", ".###.")
glyph("4", "...#.", "..##.", ".#.#.", "#..#.", "#####", "...#.", "...#.")
glyph("5", "#####", "#....", "####.", "....#", "....#", "#...#", ".###.")
glyph("6", "..##.", ".#...", "#....", "####.", "#...#", "#...#", ".###.")
glyph("7", "#####", "....#", "...#.", "..#..", ".#...", ".#...", ".#...")
glyph("8", ".###.", "#...#", "#...#", ".###.", "#...#", "#...#", ".###.")
glyph("9", ".###.", "#...#", "#...#", ".####", "....#", "...#.", ".##..")

# Latin lower case.
glyph("aа", ".....", ".....", ".###.", "....#", ".####", "#...#", ".####")
glyph("b", "#....", "#....", "#.##.", "##..#", "#...#", "#...#", "####.")
glyph("cс", ".....", ".....", ".###.", "#....", "#....", "#...#", ".###.")
glyph("d", "....#", "....#", ".##.#", "#..##", "#...#", "#...#", ".####")
glyph("eе", ".....", ".....", ".###.", "#...#", "#####", "#....", ".###.")
glyph("f", "..##.", ".#..#", ".#...", "###..", ".#...", ".#...", ".#...")
glyph("g", ".....", ".....", ".####", "#...#", "#...#", "#...#", ".####", "....#", ".###.")
glyph("h", "#....", "#....", "#.##.", "##..#", "#...#", "#...#", "#...#")
glyph("i", "..#..", ".....", ".##..", "..#..", "..#..", "..#..", ".###.")
glyph("j", "...#.", ".....", "..##.", "...#.", "...#.", "...#.", "...#.", "#..#.", ".##..")
glyph("k", "#....", "#....", "#..#.", "#.#..", "##...", "#.#..", "#..#.")
glyph("l", ".##..", "..#..", "..#..", "..#..", "..#..", "..#..", ".###.")
glyph("m", ".....", ".....", "##.#.", "#.#.#", "#.#.#", "#.#.#", "#.#.#")
glyph("n", ".....", ".....", "#.##.", "##..#", "#...#", "#...#", "#...#")
glyph("oо", ".....", ".....", ".###.", "#...#", "#...#", "#...#", ".###.")
glyph("pр", ".....", ".....", "####.", "#...#", "#...#", "#...#", "####.", "#....", "#....")
glyph("q", ".....", ".....", ".####", "#...#", "#...#", "#...#", ".####", "....#", "....#")
glyph("r", ".....", ".....", "#.##.", "##..#", "#....", "#....", "#....")
glyph("s", ".....", ".....", ".####", "#....", ".###.", "....#", "####.")
glyph("t", ".#...", ".#...", "###..", ".#...", ".#...", ".#..#", "..##.")
glyph("u", ".....", ".....", "#...#", "#...#", "#...#", "#..##", ".##.#")
glyph("v", ".....", ".....", "#...#", "#...#", "#...#", ".#.#.", "..#..")
glyph("w", ".....", ".....", "#...#", "#...#", "#.#.#", "#.#.#", ".#.#.")
glyph("xх", ".....", ".....", "#...#", ".#.#.", "..#..", ".#.#.", "#...#")
glyph("yу", ".....", ".....", "#...#", "#...#", "#...#", "#...#", ".####", "....#", ".###.")
glyph("z", ".....", ".....", "#####", "...#.", "..#..", ".#...", "#####")

# Cyrillic capitals the Latin ones did not give.
glyph("Б", "#####", "#....", "#....", "####.", "#...#", "#...#", "####.")
glyph("Г", "#####", "#....", "#....", "#....", "#....", "#....", "#....")
glyph("Д", ".###.", ".#.#.", ".#.#.", ".#.#.", ".#.#.", ".#.#.", "#####", "#...#")
glyph("Ё", ".#.#.", "#####", "#....", "#....", "####.", "#....", "#....", "#####", ".....", ".....")
glyph("Ж", "#.#.#", "#.#.#", ".###.", "..#..", ".###.", "#.#.#", "#.#.#")
glyph("З", ".###.", "#...#", "....#", "..##.", "....#", "#...#", ".###.")
glyph("И", "#...#", "#...#", "#..##", "#.#.#", "##..#", "#...#", "#...#")
glyph("Й", ".###.", "#...#", "#...#", "#..##", "#.#.#", "##..#", "#...#", "#...#", ".....", ".....")
glyph("Л", "..###", ".#..#", ".#..#", ".#..#", ".#..#", ".#..#", "#...#")
glyph("П", "#####", "#...#", "#...#", "#...#", "#...#", "#...#", "#...#")
glyph("У", "#...#", "#...#", "#...#", ".####", "....#", "#...#", ".###.")
glyph("Ф", "..#..", ".###.", "#.#.#", "#.#.#", "#.#.#", ".###.", "..#..")
glyph("Ц", "#..#.", "#..#.", "#..#.", "#..#.", "#..#.", "#..#.", "#####", "....#")
glyph("Ч", "#...#", "#...#", "#...#", ".####", "....#", "....#", "....#")
glyph("Ш", "#...#", "#.#.#", "#.#.#", "#.#.#", "#.#.#", "#.#.#", "#####")
glyph("Щ", "#.#.#", "#.#.#", "#.#.#", "#.#.#", "#.#.#", "#.#.#", "#####", "....#")
glyph("Ъ", "##...", ".#...", ".#...", ".###.", ".#..#", ".#..#", ".###.")
glyph("Ы", "#...#", "#...#", "#...#", "###.#", "#.#.#", "#.#.#", "###.#")
glyph("Ь", "#....", "#....", "#....", "####.", "#...#", "#...#", "####.")
glyph("Э", ".###.", "#...#", "....#", "..###", "....#", "#...#", ".###.")
glyph("Ю", "#..#.", "#.#.#", "#.#.#", "###.#", "#.#.#", "#.#.#", "#..#.")
glyph("Я", ".####", "#...#", "#...#", ".####", "..#.#", ".#..#", "#...#")

# Cyrillic lower case the Latin ones did not give.
glyph("б", "..##.", ".#...", "#....", "####.", "#...#", "#...#", ".###.")
glyph("в", ".....", ".....", "####.", "#...#", "####.", "#...#", "####.")
glyph("г", ".....", ".....", "#####", "#....", "#....", "#....", "#....")
glyph("д", ".....", ".....", ".###.", ".#.#.", ".#.#.", ".#.#.", "#####", "#...#")
glyph("ё", ".#.#.", ".....", ".###.", "#...#", "#####", "#....", ".###.")
glyph("ж", ".....", ".....", "#.#.#", ".###.", "..#..", ".###.", "#.#.#")
glyph("з", ".....", ".....", ".###.", "#...#", "..##.", "#...#", ".###.")
glyph("и", ".....", ".....", "#...#", "#..##", "#.#.#", "##..#", "#...#")
glyph("й", "#...#", ".###.", "#...#", "#..##", "#.#.#", "##..#", "#...#")
glyph("к", ".....", ".....", "#..#.", "#.#..", "##...", "#.#..", "#..#.")
glyph("л", ".....", ".....", "..###", ".#..#", ".#..#", ".#..#", "#...#")
glyph("м", ".....", ".....", "#...#", "##.##", "#.#.#", "#...#", "#...#")
glyph("н", ".....", ".....", "#...#", "#...#", "#####", "#...#", "#...#")
glyph("п", ".....", ".....", "#####", "#...#", "#...#", "#...#", "#...#")
glyph("т", ".....", ".....", "#####", "..#..", "..#..", "..#..", "..#..")
glyph("ф", "..#..", "..#..", ".###.", "#.#.#", "#.#.#", "#.#.#", ".###.", "..#..", "..#..")
glyph("ц", ".....", ".....", "#..#.", "#..#.", "#..#.", "#..#.", "#####", "....#")
glyph("ч", ".....", ".....", "#...#", "#...#", ".####", "....#", "....#")
glyph("ш", ".....", ".....", "#.#.#", "#.#.#", "#.#.#", "#.#.#", "#####")
glyph("щ", ".....", ".....", "#.#.#", "#.#.#", "#.#.#", "#.#.#", "#####", "....#")
glyph("ъ", ".....", ".....", "##...", ".#...", ".###.", ".#..#", ".###.")
glyph("ы", ".....", ".....", "#...#", "#...#", "###.#", "#.#.#", "###.#")
glyph("ь", ".....", ".....", "#....", "#....", "####.", "#...#", "####.")
glyph("э", ".....", ".....", ".###.", "#...#", "..###", "#...#", ".###.")
glyph("ю", ".....", ".....", "#..#.", "#.#.#", "###.#", "#.#.#", "#..#.")
glyph("я", ".....", ".....", ".####", "#...#", ".####", ".#..#", "#...#")

# Punctuation.
glyph("!", "..#..", "..#..", "..#..", "..#..", "..#..", ".....", "..#..")
glyph('"', ".#.#.", ".#.#.", ".....", ".....", ".....", ".....", ".....")
glyph("#", ".#.#.", ".#.#.", "#####", ".#.#.", "#####", ".#.#.", ".#.#.")
glyph("$", "..#..", ".####", "#.#..", ".###.", "..#.#", "####.", "..#..")
glyph("%", "##...", "##..#", "...#.", "..#..", ".#...", "#..##", "...##")
glyph("&", ".##..", "#..#.", "#.#..", ".#...", "#.#.#", "#..#.", ".##.#")
glyph("'", "..#..", "..#..", ".....", ".....", ".....", ".....", ".....")
glyph("(", "...#.", "..#..", ".#...", ".#...", ".#...", "..#..", "...#.")
glyph(")", ".#...", "..#..", "...#.", "...#.", "...#.", "..#..", ".#...")
glyph("*", ".....", "..#..", "#.#.#", ".###.", "#.#.#", "..#..", ".....")
glyph("+", ".....", "..#..", "..#..", "#####", "..#..", "..#..", ".....")
glyph(",", ".....", ".....", ".....", ".....", ".....", ".....", "..#..", ".#...")
glyph("-", ".....", ".....", ".....", ".###.", ".....", ".....", ".....")
glyph(".", ".....", ".....", ".....", ".....", ".....", ".....", "..#..")
glyph("/", "....#", "....#", "...#.", "..#..", ".#...", "#....", "#....")
glyph(":", ".....", ".....", "..#..", ".....", ".....", "..#..", ".....")
glyph(";", ".....", ".....", "..#..", ".....", ".....", ".....", "..#..", ".#...")
glyph("<", "...#.", "..#..", ".#...", "#....", ".#...", "..#..", "...#.")
glyph("=", ".....", ".....", "#####", ".....", "#####", ".....", ".....")
glyph(">", ".#...", "..#..", "...#.", "....#", "...#.", "..#..", ".#...")
glyph("?", ".###.", "#...#", "....#", "...#.", "..#..", ".....", "..#..")
glyph("@", ".###.", "#...#", "....#", ".##.#", "#.#.#", "#.#.#", ".###.")
glyph("[", ".###.", ".#...", ".#...", ".#...", ".#...", ".#...", ".###.")
glyph("\\", "#....", "#....", ".#...", "..#..", "...#.", "....#", "....#")
glyph("]", ".###.", "...#.", "...#.", "...#.", "...#.", "...#.", ".###.")
glyph("^", "..#..", ".#.#.", "#...#", ".....", ".....", ".....", ".....")
glyph("_", ".....", ".....", ".....", ".....", ".....", ".....", ".....", "#####")
glyph("`", ".#...", "..#..", ".....", ".....", ".....", ".....", ".....")
glyph("{", "...##", "..#..", "..#..", ".#...", "..#..", "..#..", "...##")
glyph("|", "..#..", "..#..", "..#..", "..#..", "..#..", "..#..", "..#..")
glyph("}", "##...", "..#..", "..#..", "...#.", "..#..", "..#..", "##...")
glyph("~", ".....", ".....", ".#...", "#.#.#", "...#.", ".....", ".....")
glyph("«", ".....", ".....", "..#.#", ".#.#.", "#.#..", ".#.#.", "..#.#")
glyph("»", ".....", ".....", "#.#..", ".#.#.", "..#.#", ".#.#.", "#.#..")
glyph("—–", ".....", ".....", ".....", "#####", ".....", ".....", ".....")
glyph("…", ".....", ".....", ".....", ".....", ".....", ".....", "#.#.#")
glyph("·", ".....", ".....", ".....", "..#..", ".....", ".....", ".....")
glyph("•", ".....", ".....", ".###.", ".###.", ".###.", ".....", ".....")
glyph("°", ".##..", "#..#.", ".##..", ".....", ".....", ".....", ".....")
glyph("×", ".....", ".....", "#...#", ".#.#.", "..#..", ".#.#.", "#...#")
glyph("“", "#.#..", ".#.#.", ".....", ".....", ".....", ".....", ".....")
glyph("”", ".#.#.", "#.#..", ".....", ".....", ".....", ".....", ".....")
glyph("„", ".....", ".....", ".....", ".....", ".....", ".....", ".#.#.", "#.#..")
glyph("‘", "..#..", ".#...", ".....", ".....", ".....", ".....", ".....")
glyph("’", "..#..", "..#..", ".#...", ".....", ".....", ".....", ".....")
glyph("±", "..#..", "..#..", "#####", "..#..", "..#..", ".....", "#####")

# Marks of the interface.
glyph("✔✓", ".....", "....#", "...#.", "#.#..", ".#...", ".....", ".....")
glyph("✗✘", ".....", "#...#", ".#.#.", "..#..", ".#.#.", "#...#", ".....")
glyph("○", ".....", ".###.", "#...#", "#...#", "#...#", ".###.", ".....")
glyph("●", ".....", ".###.", "#####", "#####", "#####", ".###.", ".....")
glyph("◇", "..#..", ".#.#.", "#...#", ".#.#.", "..#..", ".....", ".....")
glyph("◆", "..#..", ".###.", "#####", ".###.", "..#..", ".....", ".....")
glyph("■", ".....", "#####", "#####", "#####", "#####", "#####", ".....")
glyph("□", ".....", "#####", "#...#", "#...#", "#...#", "#####", ".....")
glyph("▪", ".....", ".....", ".###.", ".###.", ".###.", ".....", ".....")
glyph("▸", ".....", ".#...", ".##..", ".###.", ".##..", ".#...", ".....")
glyph("◂", ".....", "...#.", "..##.", ".###.", "..##.", "...#.", ".....")
glyph("►▶", "#....", "##...", "###..", "####.", "###..", "##...", "#....")
glyph("◄◀", "....#", "...##", "..###", ".####", "..###", "...##", "....#")
glyph("▲", ".....", ".....", "..#..", ".###.", "#####", ".....", ".....")
glyph("▼", ".....", ".....", "#####", ".###.", "..#..", ".....", ".....")
glyph("★", "..#..", "..#..", "#####", ".###.", ".#.#.", "#...#", ".....")
glyph("→", ".....", "..#..", "...#.", "#####", "...#.", "..#..", ".....")
glyph("←", ".....", "..#..", ".#...", "#####", ".#...", "..#..", ".....")
glyph("↑", "..#..", ".###.", "#.#.#", "..#..", "..#..", "..#..", ".....")
glyph("↓", "..#..", "..#..", "..#..", "#.#.#", ".###.", "..#..", ".....")
glyph("⏸", ".....", "##.##", "##.##", "##.##", "##.##", "##.##", ".....")
glyph("⏮", ".....", "#..##", "#.###", "#####", "#.###", "#..##", ".....")
glyph("⏭", ".....", "##..#", "###.#", "#####", "###.#", "##..#", ".....")
glyph("█", "#####", "#####", "#####", "#####", "#####", "#####", "#####", "#####", "#####", "#####")
glyph("▒", "#.#.#", ".#.#.", "#.#.#", ".#.#.", "#.#.#", ".#.#.", "#.#.#", ".#.#.", "#.#.#", ".#.#.")

# Wide glyphs (two cells, eleven columns): the numero sign.
WIDE: dict[str, list[str]] = {
    "№": ["#...#......", "##..#......", "#.#.#.###..", "#..##.#.#..", "#...#.###..", "#...#......", "#...#.###.."],
}


def expand(rows: list[str], width: int) -> list[str]:
    """The ten rows of a cell from the rows of a glyph (see the note above the tables)."""
    for row in rows:
        if len(row) != width or set(row) - {"#", "."}:
            raise ValueError(f"bad glyph row {row!r} (want {width} of '#' or '.')")
    blank = "." * width
    if len(rows) == 10:
        return rows
    if 7 <= len(rows) <= 9:
        return [blank] + rows + [blank] * (9 - len(rows))
    raise ValueError(f"a glyph has 7 to 10 rows, not {len(rows)}")


def draw_sheet(glyphs: dict[str, list[str]], cell_w: int, glyph_w: int) -> tuple[np.ndarray, list[str]]:
    """The PNG of a bitmap provider and its rows of characters."""
    chars = sorted(glyphs, key=ord)
    rows = (len(chars) + COLUMNS - 1) // COLUMNS
    image = np.zeros((rows * CELL_H, COLUMNS * cell_w, 4), dtype=np.uint8)
    lines: list[str] = []
    for index, char in enumerate(chars):
        cx = (index % COLUMNS) * cell_w
        cy = (index // COLUMNS) * CELL_H
        cell = expand(glyphs[char], glyph_w)
        for y, row in enumerate(cell):
            for x, ink in enumerate(row):
                if ink == "#":
                    image[cy + y, cx + x] = (255, 255, 255, 255)
        if all(row[glyph_w - 1] == "." for row in cell):
            # The game takes a glyph as wide as its rightmost pixel: a narrow one gets an invisible pixel at the last column.
            image[cy + CELL_H - 1, cx + glyph_w - 1] = (255, 255, 255, 1)
    for start in range(0, rows * COLUMNS, COLUMNS):
        line = "".join(chars[start:start + COLUMNS])
        lines.append(line + "\u0000" * (COLUMNS - len(line)))
    return image, lines


def font_json(lines: list[str], wide_lines: list[str]) -> str:
    providers = [
        {"type": "space", "advances": {" ": CELL_W, "‌": 0}},
        {"type": "bitmap", "file": "polnoch:font/terminal.png", "height": CELL_H, "ascent": ASCENT, "chars": lines},
        {"type": "bitmap", "file": "polnoch:font/terminal_wide.png", "height": CELL_H, "ascent": ASCENT, "chars": wide_lines},
        # Whatever the terminal does not have (a name in another script, a rare mark) comes from the game's own font.
        {"type": "reference", "id": "minecraft:default"},
    ]
    return json.dumps({"providers": providers}, indent=2, ensure_ascii=True) + "\n"


# --- Icons (9x9, white; the HUD tints them) ---------------------------------------------------------------------------
#
# '#' is full white, '+' half transparent (a shade inside an icon), '.' nothing.

ICONS: dict[str, list[str]] = {
    "health": [".##...##.", "####.####", "#########", "#########", ".#######.", "..#####..", "...###...", "....#....", "........."],
    "stamina": [".....##..", "....##...", "...##....", "..######.", "....##...", "...##....", "..##.....", ".#.......", "........."],
    "battery": [".........", "#######..", "#.....##.", "#.###.##.", "#.###.##.", "#.....##.", "#######..", ".........", "........."],
    "night_vision": [".........", ".........", ".###.###.", "#+++#+++#", "#+#+#+#+#", "#+++#+++#", ".###.###.", ".........", "........."],
    "module": [".#.#.#.#.", "#########", ".#.....#.", "##.###.##", ".#.#+#.#.", "##.###.##", ".#.....#.", "#########", ".#.#.#.#."],
    "clouding": [".........", "..#####..", ".#.....#.", ".#.###.#.", ".#.#.#.#.", ".#.#...#.", ".#.#####.", ".#.......", "........."],
    "eye": [".........", ".........", "..#####..", ".#..#..#.", "#..###..#", ".#..#..#.", "..#####..", ".........", "........."],
    "eye_closed": [".........", ".........", ".........", ".........", "#.......#", ".#.....#.", "..#####..", "..#.#.#..", "........."],
    "noise": ["......#..", "...#...#.", "..##.#..#", "###.#.#.#", "###.#.#.#", "..##.#..#", "...#...#.", "......#..", "........."],
    "mic": ["...###...", "...###...", "...###...", ".#.###.#.", ".#.###.#.", "..#...#..", "...###...", "....#....", "..#####.."],
    "breath": [".........", ".....##..", "....#..#.", ".##..##..", "#..#.....", "#..#..#..", ".##..#.#.", "......#..", "........."],
    "hidden": [".#######.", ".#.....#.", ".#.###.#.", ".#.....#.", ".#.###.#.", ".#.....#.", ".#.###.#.", ".#.....#.", ".#######."],
    "task": [".........", ".#######.", ".#.....#.", ".#.....#.", ".#.....#.", ".#.....#.", ".#.....#.", ".#######.", "........."],
    "task_done": [".........", ".#######.", ".#....##.", ".#...#.#.", ".##.#..#.", ".#.##..#.", ".#..#..#.", ".#######.", "........."],
    "lock": ["...###...", "..#...#..", "..#...#..", ".#######.", ".#######.", ".###.###.", ".###.###.", ".#######.", "........."],
    "optional": ["....#....", "...#.#...", "..#...#..", ".#.....#.", "#.......#", ".#.....#.", "..#...#..", "...#.#...", "....#...."],
    "person": ["...###...", "..#####..", "..#####..", "...###...", ".........", ".#######.", "#########", "#########", "#########"],
    "cross": ["...###...", "...###...", "#########", "#########", "#########", "...###...", "...###...", ".........", "........."],
    "out": ["#.......#", ".#.....#.", "..#...#..", "...#.#...", "....#....", "...#.#...", "..#...#..", ".#.....#.", "#.......#"],
    "escaped": [".#####...", ".#...#...", ".#...#.#.", ".#..#####", ".#...#.#.", ".#...#...", ".#...#...", ".#####...", "........."],
    "ping": ["....#....", "...###...", "..#####..", ".###.###.", "###...###", ".###.###.", "..#####..", "...###...", "....#...."],
    "key": [".........", "#########", "#.......#", "#.###...#", "#.......#", "#.#####.#", "#.......#", "#########", "........."],
    "hand": ["..#.#.#..", "..#.#.#..", ".##.#.#..", ".#######.", ".#######.", ".########", "..######.", "...####..", "...####.."],
    "flag": [".#.......", ".######..", ".######..", ".######..", ".#.......", ".#.......", ".#.......", ".#.......", ".#......."],
    "warning": ["....#....", "...#.#...", "...#.#...", "..#.#.#..", "..#.#.#..", ".#.....#.", ".#..#..#.", "#########", "........."],
    "hint": ["..#####..", ".#.....#.", "#..###..#", "#.#...#.#", "#....#..#", "#...#...#", "#.......#", ".#..#..#.", "..#####.."],
    "alarm": ["....#....", "..#####..", ".#.....#.", ".#.....#.", ".#.....#.", ".#.....#.", "#########", "....#....", "........."],
    "spark": ["#...#...#", ".#..#..#.", "..#.#.#..", "...###...", "#########", "...###...", "..#.#.#..", ".#..#..#.", "#...#...#"],
    "vigor": ["...###...", "...#+#...", "...#+#...", "####+####", "#+++++++#", "####+####", "...#+#...", "...#+#...", "...###..."],
    "echo": ["..#####..", ".#.....#.", "#..###..#", "#.#...#.#", "#.#.#.#.#", "#.#...#.#", "#..###..#", ".#.....#.", "..#####.."],
    "fog": [".........", "...###...", "..#+++#..", ".#+++++##", "#+++++++#", "#+++++++#", ".#######.", ".........", "........."],
    "cricket": ["#.......#", ".#.....#.", "..#####..", ".#######.", "#.#####.#", ".#######.", "#.#####.#", "..#####..", ".#.....#."],
    "snare": [".........", "#.#.#.#.#", "#########", "#.......#", "#.......#", "#########", "#.#.#.#.#", ".........", "........."],
    "habit": ["..#####..", ".#.....#.", "#..#.#..#", "#.......#", "#.#...#.#", "#..###..#", ".#.....#.", "..#####..", "........."],
    "trial": ["....#....", "...###...", "..#####..", ".#######.", ".#.#.#.#.", ".#######.", ".#.#.#.#.", ".#######.", "#########"],
    "settings": ["...#.#...", ".#.###.#.", "..#####..", "###...###", ".##...##.", "###...###", "..#####..", ".#.###.#.", "...#.#..."],
    "replay": ["..####...", ".#....#..", "#......#.", "#....###.", "#.....#..", "#........", ".#....#..", "..####...", "........."],
    "rating": ["....#....", "...###...", "#########", ".#######.", "..#####..", "..##.##..", ".##...##.", ".#.....#.", "........."],
    "map": ["##.###.##", "#.#...#.#", "#.#.#.#.#", "#...#...#", "###.#.###", "#...#...#", "#.#.#.#.#", "#.#...#.#", "##.###.##"],
    # v0.6.2 (Issue #22): an enemy that hunts the player but has lost them — it looks, it does not see.
    "search": ["..###....", ".#...#...", "#.....#..", "#.....#..", "#.....#..", ".#...#...", "..####...", ".....##..", "......##."],
}

ICON_SIZE = 9


def draw_icon(rows: list[str]) -> np.ndarray:
    if len(rows) != ICON_SIZE or any(len(row) != ICON_SIZE or set(row) - {"#", "+", "."} for row in rows):
        raise ValueError(f"an icon is {ICON_SIZE}x{ICON_SIZE} of '#', '+' or '.'")
    image = np.zeros((ICON_SIZE, ICON_SIZE, 4), dtype=np.uint8)
    for y, row in enumerate(rows):
        for x, ink in enumerate(row):
            if ink == "#":
                image[y, x] = (255, 255, 255, 255)
            elif ink == "+":
                image[y, x] = (255, 255, 255, 110)
    return image


# --- v0.5.1: the soft glow round the things the tasks want ----------------------------------------------------------------

GLOW_SIZE = 32


def draw_glow() -> np.ndarray:
    """A white halo, opaque in the middle and gone at the edge: alpha falls off as (1 - r²/R²)², integer math only (the
    distance in half pixels from the middle of the sprite)."""
    ys, xs = np.mgrid[0:GLOW_SIZE, 0:GLOW_SIZE].astype(np.int64)
    dx = 2 * xs - (GLOW_SIZE - 1)
    dy = 2 * ys - (GLOW_SIZE - 1)
    big = GLOW_SIZE * GLOW_SIZE
    left = np.maximum(0, big - (dx * dx + dy * dy))
    alpha = left * left * 255 // (big * big)
    image = np.zeros((GLOW_SIZE, GLOW_SIZE, 4), dtype=np.uint8)
    image[..., 0:3] = 255
    image[..., 3] = alpha.astype(np.uint8)
    return image


# --- v0.6.3: what the HUD drew a pixel or a row at a time -------------------------------------------------------------
#
# The game's GUI state looks for the elements a new one overlaps (to put it above them), so a picture of hundreds of
# one-pixel fills cost hundreds squared tests a frame (Issue #24: the hatching of the closed kit cells, the scanlines of
# the screens). Each is now one picture, drawn exactly as the fills were.

KIT_CELL = 18
SCANLINES_HEIGHT = 512


def draw_hatch() -> np.ndarray:
    """The hatching of a kit cell the habits have not opened (KitHud): every fourth diagonal, white at 0x30."""
    image = np.zeros((KIT_CELL, KIT_CELL, 4), dtype=np.uint8)
    for d in range(2, KIT_CELL * 2, 4):
        for i in range(max(0, d - KIT_CELL + 1), min(KIT_CELL, d + 1)):
            if d - i < KIT_CELL:
                image[d - i, i] = (255, 255, 255, 0x30)
    return image


def draw_scanlines() -> np.ndarray:
    """The lines of a picture tube (Ui.scanlines): one pixel wide, every odd row black and opaque (the HUD sets how dark)."""
    image = np.zeros((SCANLINES_HEIGHT, 1, 4), dtype=np.uint8)
    image[1::2, 0, 3] = 255
    return image


# --- The grain of the film ----------------------------------------------------------------------------------------------

GRAIN_SIZE = 128


def draw_grain() -> np.ndarray:
    """Grey noise: a hash of each pixel, two octaves (fine grain and a faint coarser clump), integer math only."""
    ys, xs = np.mgrid[0:GRAIN_SIZE, 0:GRAIN_SIZE].astype(np.uint64)

    def hashed(x: np.ndarray, y: np.ndarray, seed: int) -> np.ndarray:
        h = (x * np.uint64(0x9E3779B1) + y * np.uint64(0x85EBCA77) + np.uint64(seed)) & np.uint64(0xFFFFFFFF)
        h ^= h >> np.uint64(15)
        h = (h * np.uint64(0x2C1B3C6D)) & np.uint64(0xFFFFFFFF)
        h ^= h >> np.uint64(12)
        h = (h * np.uint64(0x297A2D39)) & np.uint64(0xFFFFFFFF)
        h ^= h >> np.uint64(15)
        return (h & np.uint64(0xFF)).astype(np.int64)

    fine = hashed(xs, ys, 11)
    coarse = hashed(xs // np.uint64(2), ys // np.uint64(2), 29)
    value = (fine * 3 + coarse) // 4
    image = np.zeros((GRAIN_SIZE, GRAIN_SIZE, 4), dtype=np.uint8)
    image[..., 0] = value
    image[..., 1] = value
    image[..., 2] = value
    image[..., 3] = 255
    return image


# --- Files ---------------------------------------------------------------------------------------------------------------

def outputs() -> dict[str, np.ndarray | str]:
    """Every file this script writes, by its path under assets/polnoch."""
    sheet, lines = draw_sheet(G, CELL_W, GLYPH_W)
    wide, wide_lines = draw_sheet(WIDE, WIDE_CELL_W, WIDE_CELL_W - 1)
    files: dict[str, np.ndarray | str] = {
        "textures/font/terminal.png": sheet,
        "textures/font/terminal_wide.png": wide,
        "font/terminal.json": font_json(lines, wide_lines),
        "textures/gui/crt/grain.png": draw_grain(),
    }
    for name, rows in ICONS.items():
        files[f"textures/gui/sprites/ui/{name}.png"] = draw_icon(rows)
    files["textures/gui/sprites/ui/glow.png"] = draw_glow()
    files["textures/gui/sprites/ui/hatch.png"] = draw_hatch()
    files["textures/gui/crt/scanlines.png"] = draw_scanlines()
    return files


def write_all() -> None:
    for path, content in outputs().items():
        target = ASSETS / path
        target.parent.mkdir(parents=True, exist_ok=True)
        if isinstance(content, str):
            target.write_text(content, encoding="utf-8")
        else:
            Image.fromarray(content).save(target, format="PNG")
    print(f"wrote {len(outputs())} files of the interface")


def check_all() -> int:
    failures = 0
    files = outputs()
    for path, expected in files.items():
        target = ASSETS / path
        relative = str(target.relative_to(ROOT))
        if not target.exists():
            annotate("error", "interface file is missing; run python tools/gen_ui.py", relative)
            failures += 1
            continue
        if isinstance(expected, str):
            same = target.read_text(encoding="utf-8") == expected
        else:
            with Image.open(target) as committed:
                actual = np.asarray(committed.convert("RGBA"))
            same = actual.shape == expected.shape and np.array_equal(actual, expected)
        if not same:
            annotate("error", "interface file differs from tools/gen_ui.py output; run the generator and commit the result", relative)
            failures += 1
    known = {str((ASSETS / path).resolve()) for path in files}
    for extra in sorted((ASSETS / "textures" / "gui" / "sprites" / "ui").glob("*.png")):
        if str(extra.resolve()) not in known:
            annotate("error", "icon is not drawn by tools/gen_ui.py (delete it or add it to ICONS)", str(extra.relative_to(ROOT)))
            failures += 1
    if failures == 0:
        print(f"all {len(files)} files of the interface match the generator ({len(G) + len(WIDE)} glyphs, {len(ICONS)} icons)")
    return failures


# --- Preview -------------------------------------------------------------------------------------------------------------

SAMPLES = [
    "ЗАДАНИЕ · ЭТАП 2/4 · КАРТОТЕКА  12:34",
    "✔ Предохранители 3/3   ○ Ключ-карта   ◇ Журнал",
    "Съешь же ещё этих мягких французских булок, да выпей чаю.",
    "СЪЕШЬ ЖЕ ЕЩЁ ЭТИХ МЯГКИХ ФРАНЦУЗСКИХ БУЛОК, ДА ВЫПЕЙ ЧАЮ.",
    "The quick brown fox jumps over the lazy dog: 0123456789",
    "THE QUICK BROWN FOX JUMPS OVER THE LAZY DOG! «№ 3» — ok…",
    "● ЭФИР 63 ▲ ×1.4   ★ хост   ▸ Subject   ← ↑ → ↓   ⏮ ▶ ⏸ ⏭",
    "[ПКМ] Удерживать — спрятаться в шкафчик · [B] Задержать дыхание",
]


def render_text(text: str, sheet: np.ndarray, wide: np.ndarray, ink: tuple[int, int, int]) -> np.ndarray:
    """The text as the game draws it, one point a pixel: 6 points a glyph (12 for a wide one), 10 rows."""
    chars = sorted(G, key=ord)
    wide_chars = sorted(WIDE, key=ord)
    width = sum(WIDE_CELL_W if ch in WIDE else CELL_W for ch in text)
    out = np.zeros((CELL_H, width, 4), dtype=np.uint8)
    x = 0
    for ch in text:
        if ch == " ":
            x += CELL_W
            continue
        if ch in WIDE:
            index = wide_chars.index(ch)
            source, cell_w = wide, WIDE_CELL_W
        elif ch in G:
            index = chars.index(ch)
            source, cell_w = sheet, CELL_W
        else:
            raise ValueError(f"the preview text uses {ch!r}, which the font does not have")
        cx = (index % COLUMNS) * cell_w
        cy = (index // COLUMNS) * CELL_H
        cell = source[cy:cy + CELL_H, cx:cx + cell_w]
        mask = cell[..., 3] > 16
        out[:, x:x + cell_w][mask] = (*ink, 255)
        x += cell_w
    return out


def write_preview(path: Path) -> None:
    files = outputs()
    sheet = files["textures/font/terminal.png"]
    wide = files["textures/font/terminal_wide.png"]
    scale = 3
    rendered = [render_text(text, sheet, wide, (210, 235, 214)) for text in SAMPLES]
    text_width = max(r.shape[1] for r in rendered) * scale
    label_font = ImageFont.load_default()
    icon_scale = 4
    icons = [(name, files[f"textures/gui/sprites/ui/{name}.png"]) for name in ICONS]
    per_row = 10
    icon_cell = ICON_SIZE * icon_scale + 70
    icon_rows = (len(icons) + per_row - 1) // per_row
    width = max(text_width, per_row * icon_cell) + 32
    height = 16 + len(rendered) * (CELL_H * scale + 6) + 24 + icon_rows * (ICON_SIZE * icon_scale + 26) + 16
    canvas = Image.new("RGBA", (width, height), (6, 10, 8, 255))
    draw = ImageDraw.Draw(canvas)
    y = 16
    for r in rendered:
        image = Image.fromarray(r).resize((r.shape[1] * scale, CELL_H * scale), Image.Resampling.NEAREST)
        canvas.alpha_composite(image, (16, y))
        y += CELL_H * scale + 6
    y += 12
    draw.text((16, y - 10), "icons (9x9, x4)", fill=(126, 154, 134, 255), font=label_font)
    for index, (name, icon) in enumerate(icons):
        x = 16 + (index % per_row) * icon_cell
        top = y + 4 + (index // per_row) * (ICON_SIZE * icon_scale + 26)
        image = Image.fromarray(icon).resize((ICON_SIZE * icon_scale, ICON_SIZE * icon_scale), Image.Resampling.NEAREST)
        tinted = Image.new("RGBA", image.size, (240, 182, 64, 255))
        tinted.putalpha(image.getchannel("A"))
        canvas.alpha_composite(tinted, (x, top))
        draw.text((x, top + ICON_SIZE * icon_scale + 2), name, fill=(210, 235, 214, 255), font=label_font)
    path.parent.mkdir(parents=True, exist_ok=True)
    canvas.save(path, format="PNG")
    print(f"wrote preview {path.relative_to(ROOT)}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--check", action="store_true", help="only compare the committed files with the generator")
    mode.add_argument("--preview-only", action="store_true", help="only write the preview sheet")
    parser.add_argument("--preview", type=Path, default=BUILD / "previews" / "ui.png", help="preview sheet path")
    args = parser.parse_args()

    if args.check:
        failures = check_all()
        write_preview(args.preview)
        return 1 if failures else 0
    if not args.preview_only:
        write_all()
    write_preview(args.preview)
    return 0


if __name__ == "__main__":
    sys.exit(main())
