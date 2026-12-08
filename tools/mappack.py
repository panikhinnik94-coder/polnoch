"""The map package (stage 12): the format the game reads a map from, the editor exports and the tools read.

A package is a folder `<name>/` with two files:

    map.json     the markup: id, size, spawns, objects, slots, zones (rooms are zones "room_*"), patrol routes, search
                 points, forbidden zones (ducts), tripwire places, and since stage 12 the room graph (portals between
                 rooms), the hiding spots and loot containers, vents, cameras, zones of light, reverb and fog, start and
                 exit. See docs/architecture/maps.md.
    blocks.bin   the blocks, gzip-compressed:
                     "PLNB", version (1 byte), size x y z (varints), section size (1 byte, 16),
                     the palette (a varint count, then each block state in command syntax: a varint length and UTF-8),
                     a varint count of sections, then every section of 16 x 16 x 16 in the order y, z, x:
                         0                    only air (palette index 0)
                         1 index              one block state
                         2 n (index length)*n runs of palette indices, cells in the order y, z, x of the section
                     A section at the far edge of the map is clipped to the map.

The game's reader is dev.polnoch.map.MapPackage; the editor in the game exports the same two files. The generator
(tools/gen_maps.py) writes them from a plan and applies the hand edits of a map (maps/<name>.edits.json, made from an
exported package with `gen_maps.py --import`).
"""

from __future__ import annotations

import gzip
import io
import json
from pathlib import Path

MAGIC = b"PLNB"
VERSION = 1
SECTION = 16
FORMAT = 1
AIR = "minecraft:air"
META = "map.json"
BLOCKS = "blocks.bin"


# --- Varints ---------------------------------------------------------------------------------------------------

def put_varint(out: io.BytesIO, value: int) -> None:
    if value < 0:
        raise ValueError(f"negative varint {value}")
    while True:
        byte = value & 0x7F
        value >>= 7
        if value:
            out.write(bytes((byte | 0x80,)))
        else:
            out.write(bytes((byte,)))
            return


def get_varint(data: memoryview, pos: int) -> tuple[int, int]:
    value = 0
    shift = 0
    while True:
        byte = data[pos]
        pos += 1
        value |= (byte & 0x7F) << shift
        if not byte & 0x80:
            return value, pos
        shift += 7
        if shift > 35:
            raise ValueError("varint too long")


# --- Blocks ------------------------------------------------------------------------------------------------------

def encode_blocks(size: tuple[int, int, int], get) -> bytes:
    """The raw (not yet compressed) blocks of a map: `get(x, y, z)` gives the state of a cell."""
    sx, sy, sz = size
    palette = [AIR]
    index = {AIR: 0}
    out = io.BytesIO()
    body = io.BytesIO()
    sections = 0
    for oy in range(0, sy, SECTION):
        for oz in range(0, sz, SECTION):
            for ox in range(0, sx, SECTION):
                sections += 1
                runs: list[list[int]] = []
                for y in range(oy, min(oy + SECTION, sy)):
                    for z in range(oz, min(oz + SECTION, sz)):
                        for x in range(ox, min(ox + SECTION, sx)):
                            state = get(x, y, z)
                            if state not in index:
                                index[state] = len(palette)
                                palette.append(state)
                            value = index[state]
                            if runs and runs[-1][0] == value:
                                runs[-1][1] += 1
                            else:
                                runs.append([value, 1])
                if len(runs) == 1 and runs[0][0] == 0:
                    body.write(b"\x00")
                elif len(runs) == 1:
                    body.write(b"\x01")
                    put_varint(body, runs[0][0])
                else:
                    body.write(b"\x02")
                    put_varint(body, len(runs))
                    for value, length in runs:
                        put_varint(body, value)
                        put_varint(body, length)
    out.write(MAGIC)
    out.write(bytes((VERSION,)))
    for value in size:
        put_varint(out, value)
    out.write(bytes((SECTION,)))
    put_varint(out, len(palette))
    for state in palette:
        raw = state.encode("utf-8")
        put_varint(out, len(raw))
        out.write(raw)
    put_varint(out, sections)
    out.write(body.getvalue())
    return out.getvalue()


def decode_blocks(raw: bytes) -> tuple[tuple[int, int, int], list[str], list[int]]:
    """(size, palette, the palette index of every cell in the order y, z, x) from raw blocks."""
    data = memoryview(raw)
    if bytes(data[:4]) != MAGIC:
        raise ValueError("not the blocks of a map package")
    if data[4] != VERSION:
        raise ValueError(f"blocks of version {data[4]}, this reader knows {VERSION}")
    pos = 5
    size = []
    for _ in range(3):
        value, pos = get_varint(data, pos)
        size.append(value)
    sx, sy, sz = size
    section = data[pos]
    pos += 1
    count, pos = get_varint(data, pos)
    palette = []
    for _ in range(count):
        length, pos = get_varint(data, pos)
        palette.append(bytes(data[pos:pos + length]).decode("utf-8"))
        pos += length
    sections, pos = get_varint(data, pos)
    cells = [0] * (sx * sy * sz)
    seen = 0
    for oy in range(0, sy, section):
        for oz in range(0, sz, section):
            for ox in range(0, sx, section):
                seen += 1
                kind = data[pos]
                pos += 1
                order = [(x, y, z) for y in range(oy, min(oy + section, sy)) for z in range(oz, min(oz + section, sz))
                         for x in range(ox, min(ox + section, sx))]
                if kind == 0:
                    continue
                if kind == 1:
                    value, pos = get_varint(data, pos)
                    for x, y, z in order:
                        cells[(y * sz + z) * sx + x] = value
                    continue
                if kind != 2:
                    raise ValueError(f"section {seen}: unknown kind {kind}")
                runs, pos = get_varint(data, pos)
                at = 0
                for _ in range(runs):
                    value, pos = get_varint(data, pos)
                    length, pos = get_varint(data, pos)
                    for x, y, z in order[at:at + length]:
                        cells[(y * sz + z) * sx + x] = value
                    at += length
                if at != len(order):
                    raise ValueError(f"section {seen}: {at} cells for {len(order)}")
    if seen != sections:
        raise ValueError(f"{sections} sections announced, {seen} read")
    return (sx, sy, sz), palette, cells


def compress(raw: bytes) -> bytes:
    # mtime 0: the same blocks give the same file (as far as the zlib of the machine goes; --check compares raw bytes).
    return gzip.compress(raw, compresslevel=9, mtime=0)


# --- The markup --------------------------------------------------------------------------------------------------

def dump_meta(meta: dict) -> str:
    """map.json: one entry of a list or a dict per line, so that a diff shows what changed."""
    lines = ["{"]
    keys = list(meta)
    for position, key in enumerate(keys):
        value = meta[key]
        comma = "," if position < len(keys) - 1 else ""
        if isinstance(value, dict) and value:
            lines.append(f'\t"{key}": {{')
            names = list(value)
            lines.extend(f"\t\t{json.dumps(name, ensure_ascii=False)}: {json.dumps(value[name], ensure_ascii=False)}{',' if i < len(names) - 1 else ''}"
                         for i, name in enumerate(names))
            lines.append(f"\t}}{comma}")
        elif isinstance(value, list) and value and not all(isinstance(entry, (int, float)) for entry in value):
            lines.append(f'\t"{key}": [')
            lines.extend(f"\t\t{json.dumps(entry, ensure_ascii=False)}{',' if i < len(value) - 1 else ''}" for i, entry in enumerate(value))
            lines.append(f"\t]{comma}")
        else:
            lines.append(f'\t"{key}": {json.dumps(value, ensure_ascii=False)}{comma}')
    lines.append("}")
    return "\n".join(lines) + "\n"


def write(folder: Path, meta: dict, raw_blocks: bytes) -> None:
    folder.mkdir(parents=True, exist_ok=True)
    (folder / META).write_text(dump_meta(meta), encoding="utf-8")
    (folder / BLOCKS).write_bytes(compress(raw_blocks))


def read(folder: Path) -> tuple[dict, tuple[int, int, int], list[str], list[int]]:
    """(markup, size, palette, cells) of a package folder."""
    meta = json.loads((folder / META).read_text(encoding="utf-8"))
    size, palette, cells = decode_blocks(gzip.decompress((folder / BLOCKS).read_bytes()))
    if list(size) != list(meta["size"]):
        raise ValueError(f"{folder}: the blocks are {size}, the markup says {meta['size']}")
    return meta, size, palette, cells


def raw_blocks(folder: Path) -> bytes:
    return gzip.decompress((folder / BLOCKS).read_bytes())


class Blocks:
    """The blocks of a read package, cell by cell."""

    def __init__(self, size: tuple[int, int, int], palette: list[str], cells: list[int]) -> None:
        self.sx, self.sy, self.sz = size
        self.palette = palette
        self.cells = cells

    def get(self, x: int, y: int, z: int) -> str:
        if not (0 <= x < self.sx and 0 <= y < self.sy and 0 <= z < self.sz):
            return AIR
        return self.palette[self.cells[(y * self.sz + z) * self.sx + x]]


# --- Hand edits ---------------------------------------------------------------------------------------------------

# Markup kept as a list of points: an edit adds and removes points.
POINT_LISTS = ("search_points",)
# Markup kept by name: an edit replaces (or removes, with null) the whole entry.
NAMED = ("routes", "zones", "forbidden")


def diff(base_meta: dict, base: Blocks, meta: dict, blocks: Blocks) -> dict:
    """The hand edits that turn the package (base_meta, base) into (meta, blocks): what maps/<name>.edits.json holds."""
    if base_meta["size"] != meta["size"]:
        raise ValueError(f"the edited map is {meta['size']}, the generated one {base_meta['size']}: the size cannot be edited")
    edits: dict = {"map": meta["id"]}
    changed = []
    for y in range(base.sy):
        for z in range(base.sz):
            for x in range(base.sx):
                state = blocks.get(x, y, z)
                if state != base.get(x, y, z):
                    changed.append([x, y, z, state])
    if changed:
        edits["blocks"] = changed
    if base_meta.get("spawns", []) != meta.get("spawns", []):
        edits["spawns"] = meta.get("spawns", [])
    for key in POINT_LISTS:
        before = {tuple(point) for point in base_meta.get(key, [])}
        after = {tuple(point) for point in meta.get(key, [])}
        if before != after:
            edits[key] = {"add": sorted(list(point) for point in after - before), "remove": sorted(list(point) for point in before - after)}
    slots: dict = {}
    for group in sorted(set(base_meta.get("slots", {})) | set(meta.get("slots", {}))):
        before = {tuple(point) for point in base_meta.get("slots", {}).get(group, [])}
        after = {tuple(point) for point in meta.get("slots", {}).get(group, [])}
        if before != after:
            slots[group] = {"add": sorted(list(point) for point in after - before), "remove": sorted(list(point) for point in before - after)}
    if slots:
        edits["slots"] = slots
    for key in NAMED:
        entries: dict = {}
        for name in sorted(set(base_meta.get(key, {})) | set(meta.get(key, {}))):
            if base_meta.get(key, {}).get(name) != meta.get(key, {}).get(name):
                entries[name] = meta.get(key, {}).get(name)
        if entries:
            edits[key] = entries
    before_wires = {json.dumps(line) for line in base_meta.get("tripwires", [])}
    after_wires = {json.dumps(line) for line in meta.get("tripwires", [])}
    if before_wires != after_wires:
        edits["tripwires"] = {"add": [json.loads(line) for line in sorted(after_wires - before_wires)],
                              "remove": [json.loads(line) for line in sorted(before_wires - after_wires)]}
    objects: dict = {}
    base_objects = {entry["id"]: entry for entry in base_meta.get("objects", [])}
    new_objects = {entry["id"]: entry for entry in meta.get("objects", [])}
    for name in sorted(set(base_objects) | set(new_objects)):
        if base_objects.get(name) != new_objects.get(name):
            objects[name] = new_objects.get(name)
    if objects:
        edits["objects"] = objects
    return edits


def apply(plan, edits: dict) -> None:
    """Applies hand edits (maps/<name>.edits.json) to a plan of tools/maplib.py; a stale edit is an error."""
    if edits.get("map") != plan.id:
        raise ValueError(f"the edits are for {edits.get('map')}, the plan is {plan.id}")
    for x, y, z, state in edits.get("blocks", []):
        plan.set(x, y, z, state)
    if "spawns" in edits:
        plan.spawns = [list(spawn) for spawn in edits["spawns"]]
    for key in POINT_LISTS:
        if key in edits:
            points = getattr(plan, key)
            for point in edits[key].get("remove", []):
                if point not in points:
                    raise ValueError(f"{key}: the edit removes {point}, the plan has no such point")
                points.remove(point)
            points.extend(list(point) for point in edits[key].get("add", []))
    for group, change in edits.get("slots", {}).items():
        slots = plan.slots.setdefault(group, [])
        for point in change.get("remove", []):
            if point not in slots:
                raise ValueError(f"slots.{group}: the edit removes {point}, the plan has no such slot")
            slots.remove(point)
        slots.extend(list(point) for point in change.get("add", []))
        if not slots:
            del plan.slots[group]
    for key in NAMED:
        entries = getattr(plan, key)
        for name, value in edits.get(key, {}).items():
            if value is None:
                entries.pop(name, None)
            else:
                entries[name] = value
    if "tripwires" in edits:
        for line in edits["tripwires"].get("remove", []):
            if line not in plan.tripwires:
                raise ValueError(f"tripwires: the edit removes {line}, the plan has no such place")
            plan.tripwires.remove(line)
        plan.tripwires.extend(edits["tripwires"].get("add", []))
    for name, entry in edits.get("objects", {}).items():
        if entry is None:
            plan.objects.pop(name, None)
        else:
            plan.objects[name] = entry
