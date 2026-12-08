"""The map generator library (stage 12): buildings assembled from room modules by a graph, furnished by rules, lit and
marked up for the game — what the large maps of stages 15–19 start from before a person finishes them in the editor.

A building is described by a spec (Spec): its size, its floors, the rooms of each floor by kind and the seed. The graph
the building is assembled by:

    floor      a corridor (the spine) runs along the building; rooms hang off it on both sides, each with a door into it
    loops      some rooms next to each other get a door between them too (a chase runs round them) — by the seed
    ducts      a few neighbours without such a door get a duct through the wall, low enough to crawl (a player's way only)
    stairs     a stairwell at the east end joins the floors (the corpus stairwell of half steps, enemies walk it too); its
               door on the ground floor may have a lock (the scenario opens the upper floor)
    hall       the west end of the ground floor is the hall with the spawns, and the vestibule of the exit behind a
               sealed double door

A room is a module of the library (MODULES): its sizes, how it is furnished (letters along its walls, as in the plan of
the corpus: L locker, C crate, B cot, S supply box, N nightstand, M medicine cabinet, X strongbox, T table, D desk,
K counter, H shelf, I cabinet, W partition, U screen, G barrel, b bench, ~ puddle, c cauldron, 1 2 3 carpets; f k r a
table, a desk, a cabinet with an objective slot), whether it is lit, which objectives it can hold. The style (STYLES)
gives the blocks of a zone: walls, floors, lamps — the five zones of the Bible each have one.

The markup is automatic: search points (the middle and the corners of every room, along the corridors), patrol routes
(along each corridor and into rooms), places for tripwires (across the corridors), lamps on the power line (objects
lamp_*), night lights, the spawns and the exit. What a module or the spec cannot say, a person adds in the game's editor
(/polnoch map edit) and the edits come back with `gen_maps.py --import`.
"""

from __future__ import annotations

import random
from dataclasses import dataclass, field

from maplib import (AIR, ANY_LOCK, BENCH, CABINET, COUNTER, DESK, DIRS, GRATE, SHELF, STEP, STEP_SLAB, TABLE, MapPlan, Walker, bulb,
                    door_state, kind, reaches_block, split)


# --- Styles: the blocks of each zone of the Bible ----------------------------------------------------------------------

@dataclass(frozen=True)
class Style:
    name: str
    wall_low: str
    wall_high: str
    slab: str
    room_floor: str
    corridor_floor: str
    wet_floor: str
    # The lamps on the power line: a copper bulb of this kind ("", "exposed_", "weathered_", "oxidized_").
    lamp: str
    # The night lights, always on and weak.
    night: str


STYLES = {
    # Корпус «Белый»: tiles, a cyan band, white walls (the corpus of v0.2.0).
    "white": Style("white", "minecraft:cyan_terracotta", "minecraft:calcite", "minecraft:smooth_stone", "minecraft:polished_andesite",
                   "minecraft:gray_concrete", "minecraft:polished_diorite", "exposed_", "weathered_"),
    # Цех «Ржавчина»: steel and soot.
    "rust": Style("rust", "minecraft:gray_terracotta", "minecraft:polished_deepslate", "minecraft:smooth_stone", "minecraft:gray_concrete",
                  "minecraft:iron_block", "minecraft:polished_andesite", "weathered_", "oxidized_"),
    # Архив «Тишина»: dark wood and paper.
    "silence": Style("silence", "minecraft:light_gray_terracotta", "minecraft:white_terracotta", "minecraft:dark_oak_planks",
                     "minecraft:spruce_planks", "minecraft:dark_oak_planks", "minecraft:polished_diorite", "weathered_", "oxidized_"),
    # Станция «Глубина»: tiles of the metro.
    "depth": Style("depth", "minecraft:yellow_terracotta", "minecraft:smooth_quartz", "minecraft:smooth_stone", "minecraft:polished_diorite",
                   "minecraft:gray_concrete", "minecraft:smooth_stone", "exposed_", "oxidized_"),
    # Посёлок «Сосны»: logs and planks.
    "pines": Style("pines", "minecraft:stripped_spruce_log", "minecraft:spruce_planks", "minecraft:spruce_planks", "minecraft:birch_planks",
                   "minecraft:spruce_planks", "minecraft:andesite", "weathered_", "oxidized_"),
}

# Furniture by its letter: (block, how many blocks high).
SOLID = {
    "T": (TABLE, 1), "D": (DESK, 1), "K": (COUNTER, 1), "Q": ("minecraft:smooth_quartz", 1), "G": ("minecraft:barrel[facing=up,open=false]", 1),
    "H": (SHELF, 2), "I": (CABINET, 2), "W": ("minecraft:white_concrete", 2), "U": ("minecraft:white_wool", 2),
    "P": ("minecraft:stripped_spruce_log", 2), "J": ("minecraft:barrel[facing=up,open=false]", 2),
}
FLOOR = {"b": BENCH, "~": "polnoch:puddle", "x": "polnoch:broken_glass", "c": "minecraft:cauldron", "1": "minecraft:red_carpet",
         "2": "minecraft:green_carpet", "3": "minecraft:gray_carpet"}
SLOTS = {"f": ("fuse", TABLE), "k": ("keycard", DESK), "r": ("record", CABINET)}
BOXES = {"S": ("supply_box", 1), "N": ("nightstand", 1), "M": ("medicine_cabinet", 2), "X": ("strongbox", 1)}
# What may lie where a door opens or a duct comes out.
UNDERFOOT = set("~x123")


# --- Room modules --------------------------------------------------------------------------------------------------

@dataclass(frozen=True)
class Module:
    """
    A kind of room. `far`, `near` and `sides` are the furniture along its walls, as letters tiled along each wall
    ('.' is a gap): the far wall (opposite the door), the near wall (the door's, kept clear by the door) and the two
    sides. `middle` are rows of furniture across the middle of a deep enough room. `lamps`: 0 — dark, otherwise lamps
    on the power line spread over the ceiling.
    """
    kind: str
    ru: str
    en: str
    width: tuple[int, int]
    far: str = ""
    near: str = ""
    sides: str = ""
    middle: str = ""
    lamps: int = 1
    wet: bool = False


MODULES = {
    "ward": Module("ward", "Палата", "Ward", (7, 9), far="BNB.", sides="L..", near="N...", lamps=1),
    "office": Module("office", "Кабинет", "Office", (6, 7), far="D.H.", sides="L..", near="S...", lamps=1),
    "storage": Module("storage", "Кладовая", "Storage room", (6, 8), far="HHCS", sides="J.C", near="G", lamps=0),
    "exam": Module("exam", "Смотровая", "Examination room", (6, 7), far="U.MT", sides="L..", near="N...", lamps=1),
    "washroom": Module("washroom", "Санузел", "Washroom", (6, 7), far="W.W.", sides="c~", lamps=0, wet=True),
    "canteen": Module("canteen", "Столовая", "Canteen", (8, 10), far="KKS.", sides="b.", middle="TbT.", lamps=2),
    "kitchen": Module("kitchen", "Кухня", "Kitchen", (7, 8), far="KKI.", sides="C.K", near="G..", lamps=1),
    "operating": Module("operating", "Операционная", "Operating room", (8, 9), far="IMI.", sides="L.", middle="Q", lamps=2),
    "pharmacy": Module("pharmacy", "Аптека", "Pharmacy", (6, 7), far="IMI.", sides="H.", near="X...", lamps=1),
    "lounge": Module("lounge", "Комната отдыха", "Lounge", (6, 8), far="b2b.", sides="L..N", lamps=1),
    # The rooms of a scenario: the objectives lie on their tables and cabinets.
    "switchboard": Module("switchboard", "Щитовая", "Switchboard room", (7, 8), far="I.I.", sides="H.", near="f", lamps=0),
    "archive": Module("archive", "Архив", "Archive", (9, 10), far="HrHr", sides="r.H", middle="H.H", lamps=1),
    "records": Module("records", "Регистратура", "Registry", (7, 8), far="DfD.", sides="H.", near="N..", lamps=1),
    "depot": Module("depot", "Склад инвентаря", "Equipment store", (7, 8), far="HfHC", sides="J.", near="S..", lamps=0),
    "duty": Module("duty", "Кабинет дежурного", "Duty office", (6, 7), far="DkD.", sides="L..", near="N..", lamps=1),
}


# --- The spec -------------------------------------------------------------------------------------------------------

@dataclass
class Spec:
    """
    A building of two floors. `ground` and `upper` are the rooms north and south of each corridor, west to east, by the
    kind of their module (a name of its own after a colon: "switchboard:switchboard"). `stairs_lock`: the lock of the
    stairwell's door on the ground floor. `loops`: how many neighbours get a door between them, `ducts` how many a duct.
    """
    id: str
    seed: int
    style: str
    width: int
    ground: tuple[list[str], list[str]]
    upper: tuple[list[str], list[str]]
    stairs_lock: str = "none"
    loops: int = 3
    ducts: int = 2
    partitions: int = 1
    names: dict[str, tuple[str, str]] = field(default_factory=dict)


# Heights: the floors (the y of the floor blocks), the room height, the roof.
G1, G2, H, ROOF = 0, 5, 4, 10
# Rows (z): outer wall 0, north rooms 1..7, wall 8, corridor 9..11, wall 12, south rooms 13..19, outer wall 20.
NORTH = (1, 7)
CORRIDOR = (9, 11)
SOUTH = (13, 19)
DEPTH = 21
# The west end of the ground floor: the vestibule of the exit, the hall with the spawns.
VESTIBULE = (1, 4)
HALL = (6, 14)


@dataclass
class Room:
    name: str
    module: Module
    base: int
    x1: int
    z1: int
    x2: int
    z2: int
    # The side of the room the corridor is on: "south" for a room north of the corridor.
    toward: str
    door: tuple[int, int, int] | None = None


class Building:
    """Assembles a spec into a plan."""

    def __init__(self, spec: Spec) -> None:
        self.spec = spec
        self.style = STYLES[spec.style]
        self.rng = random.Random(spec.seed)
        m = MapPlan(spec.id, spec.width, ROOF + 1, DEPTH)
        m.floors = [("lower", G1), ("upper", G2)]
        m.height = H
        m.zoned = True
        m.minimum = {}
        self.m = m
        self.rooms: list[Room] = []
        self.keep_free: set[tuple[int, int, int]] = set()
        self.names: dict[str, tuple[str, str]] = {}
        self.lamps = 0
        self.niches = 0
        self.ducts = 0
        self.counters: dict[str, int] = {}
        # The east end: the stairwell (x0..x0 + 8) behind the wall at x0 - 1; the rows end before that wall.
        self.stairs_x = spec.width - 10
        self.row_end = self.stairs_x - 2

    # --- Carving ------------------------------------------------------------------------------------------------

    def shell(self) -> None:
        m, s = self.m, self.style
        last_x, last_z = m.sx - 1, m.sz - 1
        for y in (G1, G2, ROOF):
            m.fill(0, y, 0, last_x, y, last_z, s.slab)
        for base in (G1, G2):
            m.fill(0, base + 1, 0, last_x, base + 1, last_z, s.wall_low)
            m.fill(0, base + 2, 0, last_x, base + H, last_z, s.wall_high)

    def carve(self, name: str, base: int, x1: int, z1: int, x2: int, z2: int, ru: str, en: str, floor: str) -> None:
        m = self.m
        m.fill(x1, base + 1, z1, x2, base + H, z2, AIR)
        m.fill(x1, base, z1, x2, base, z2, floor)
        m.zone(f"room_{name}", x1, base + 1, z1, x2, base + H, z2)
        m.rooms[name] = (base, x1, z1, x2, z2)
        self.names[name] = (ru, en)

    def door(self, base: int, x: int, z: int, facing: str, lock: str = "none", hinge: str = "left", name: str | None = None) -> None:
        """A door in a wall cell; the cells it opens between are kept clear of furniture."""
        m = self.m
        if kind(m.get(x, base + 1, z)) != "full" or kind(m.get(x, base + 2, z)) != "full":
            raise ValueError(f"door at {x} {base + 1} {z} is not in a wall")
        fx, fz = DIRS[facing]
        for side in (1, -1):
            if m.get(x + fx * side, base + 1, z + fz * side) != AIR:
                raise ValueError(f"door at {x} {base + 1} {z} facing {facing} opens into {m.get(x + fx * side, base + 1, z + fz * side)}")
            self.keep_free.add((x + fx * side, base, z + fz * side))
        if name:
            m.object(name, x, base + 1, z, door_state(facing, "lower", lock, hinge))
        else:
            m.set(x, base + 1, z, door_state(facing, "lower", lock, hinge))
        m.set(x, base + 2, z, door_state(facing, "upper", lock, hinge))

    def lamp(self, x: int, base: int, z: int) -> None:
        pos = (x, base + H, z)
        if self.m.get(*pos) != AIR:
            raise ValueError(f"a lamp at {pos} lands on {self.m.get(*pos)}")
        self.lamps += 1
        self.m.object(f"lamp_{self.lamps}", *pos, bulb(self.style.lamp, False))
        self.m.powered.add(pos)

    def night_light(self, x: int, y: int, z: int) -> None:
        self.m.set(x, y, z, bulb(self.style.night, True))

    # --- Furniture ----------------------------------------------------------------------------------------------

    def piece(self, base: int, x: int, z: int, code: str, facing: str, room: str) -> bool:
        """One piece of furniture; False when the cell is taken or must stay clear (the piece is left out)."""
        m = self.m
        if code == ".":
            return True
        tall = code in "LM" or code in SOLID and SOLID[code][1] == 2
        if m.get(x, base + 1, z) != AIR or tall and m.get(x, base + 2, z) != AIR:
            return False
        if (x, base, z) in self.keep_free and code not in UNDERFOOT:
            return False
        if code in SOLID:
            block, height = SOLID[code]
            m.fill(x, base + 1, z, x, base + height, z, block)
        elif code in FLOOR:
            m.set(x, base + 1, z, FLOOR[code])
        elif code in SLOTS:
            group, block = SLOTS[code]
            m.set(x, base + 1, z, block)
            m.slot(group, x, base + 2, z)
        elif code in BOXES:
            sort, dy = BOXES[code]
            extra = ",locked=true" if sort == "strongbox" else ""
            m.set(x, base + dy, z, f"polnoch:{sort}[facing={facing},open=false{extra}]")
        elif code == "L":
            for half, dy in (("lower", 1), ("upper", 2)):
                m.set(x, base + dy, z, f"polnoch:locker[facing={facing},half={half},hinge=left]")
        elif code == "C":
            m.set(x, base + 1, z, f"polnoch:crate[facing={facing},open=false]")
        elif code == "B":
            m.set(x, base + 1, z, f"polnoch:cot[facing={facing}]")
        else:
            raise ValueError(f"{room}: unknown furniture '{code}'")
        # What stands in front of a piece that faces into the room must stay clear: an enemy looks into a locker from
        # there, a player opens a box from there.
        if code in "LCBSNMXfkr":
            dx, dz = DIRS[facing]
            self.keep_free.add((x + dx, base, z + dz))
        return True

    def furnish(self, room: Room) -> None:
        """Lays the module's furniture along the walls of the room, facing into it, and lights it."""
        module, base = room.module, room.base
        x1, z1, x2, z2 = room.x1, room.z1, room.x2, room.z2
        far_z, near_z = (z1, z2) if room.toward == "south" else (z2, z1)
        into = "south" if room.toward == "south" else "north"
        away = "north" if into == "south" else "south"

        def tile(pattern: str, length: int) -> str:
            if not pattern:
                return "." * length
            start = self.rng.randrange(len(pattern))
            return "".join(pattern[(start + i) % len(pattern)] for i in range(length))

        # The far wall: the whole width but the corners. The near wall: the same, but never beside the door.
        for x, code in zip(range(x1 + 1, x2), tile(module.far, x2 - x1 - 1)):
            self.piece(base, x, far_z, code, into, room.name)
        door_x = room.door[0] if room.door else None
        for x, code in zip(range(x1 + 1, x2), tile(module.near, x2 - x1 - 1)):
            if door_x is None or abs(x - door_x) > 1:
                self.piece(base, x, near_z, code, away, room.name)
        # The sides: from one row in from the far wall to one row in from the near wall.
        rows = range(min(far_z, near_z) + 1, max(far_z, near_z))
        for x, facing in ((x1, "east"), (x2, "west")):
            for z, code in zip(rows, tile(module.sides, len(rows))):
                self.piece(base, x, z, code, facing, room.name)
        # Rows across the middle of a deep room: one row, two cells clear of every wall.
        if module.middle and x2 - x1 >= 6 and z2 - z1 >= 6:
            z = (z1 + z2) // 2
            for x, code in zip(range(x1 + 2, x2 - 1), tile(module.middle, x2 - x1 - 3)):
                self.piece(base, x, z, code, "south", room.name)
        # Search points: in front of the far wall by both corners, and the middle (those nobody reaches go later).
        inward = 1 if far_z == z1 else -1
        for x in (x1 + 1, x2 - 1):
            self.m.search_points.append([x, base + 1, far_z + inward])
        self.m.search_points.append([(x1 + x2) // 2, base + 1, (z1 + z2) // 2 - inward])
        if module.lamps:
            spots = [((x1 + x2) // 2, (z1 + z2) // 2)] if module.lamps == 1 else [(x1 + (x2 - x1) // 3, (z1 + z2) // 2), (x2 - (x2 - x1) // 3, (z1 + z2) // 2)]
            for x, z in spots:
                self.lamp(x, base, z)

    # --- The stairwell (the corpus stairwell, tools/map_white_block.py) -----------------------------------------------

    def stairwell(self, x0: int, z0: int) -> None:
        """
        A stairwell nine blocks wide (x0..x0 + 8) and thirteen long (z0..z0 + 12) through both floors, the strip its
        doors open onto on its west side. Every step is half a block (a slab, then a block), ten of them for the five
        blocks between the floors; the wall, the pier and the railings keep enemies from jumping down (see the corpus).
        """
        m, s = self.m, self.style

        def at(u: int, v: int) -> tuple[int, int]:
            return x0 + u, z0 + v

        self.carve("stairs_lower", G1, x0, z0, x0 + 8, z0 + 12, "Лестница, 1 этаж", "Stairwell, ground floor", s.slab)
        self.carve("stairs_upper", G2, x0, z0, x0 + 8, z0 + 12, "Лестница, 2 этаж", "Stairwell, upper floor", s.slab)

        def column(u: int, v: int, top: float) -> None:
            x, z = at(u, v)
            whole = int(top)
            if whole >= 1:
                m.fill(x, G1 + 1, z, x, G1 + whole, z, STEP)
            first = G1 + whole + 1
            if top > whole:
                m.set(x, first, z, STEP_SLAB)
                first += 1
            m.fill(x, first, z, x, ROOF - 1, z, AIR)

        for u in (7, 8):
            for v, top in ((9, 0.5), (8, 1.0), (7, 1.5), (6, 2.0)):
                column(u, v, top)
        for u in range(4, 9):
            for v in (4, 5):
                column(u, v, 2.5)
        for u in (4, 5):
            for v, top in ((6, 3.0), (7, 3.5), (8, 4.0), (9, 4.5)):
                column(u, v, top)
        for u, rows in ((3, range(4, 10)), (6, range(6, 10))):
            for v in rows:
                self.wall_column(*at(u, v))
        for u in range(4, 9):
            x, z = at(u, 3)
            m.set(x, G1 + 1, z, s.wall_low)
            m.fill(x, G1 + 2, z, x, G1 + H, z, s.wall_high)
            m.set(x, G2 + 1, z, "minecraft:iron_bars[east=true,west=true]")
        for u in (7, 8):
            x, z = at(u, 10)
            m.set(x, G2 + 1, z, "minecraft:iron_bars[east=true,west=true]")
        x, z = at(7, 0)
        m.fill(x, G1 + 1, z, x, G1 + 2, z, "minecraft:barrel[facing=up,open=false]")
        x, z = at(8, 0)
        self.niches += 1
        m.zone(f"niche_{self.niches}", x, G1 + 1, z, x, G1 + 2, z)
        for base in (G1, G2):
            x, z = at(1, 6)
            self.night_light(x, base + H, z)
            for u, v in ((1, 2), (1, 10), (5, 11), (5, 1)):
                px, pz = at(u, v)
                m.search_points.append([px, base + 1, pz])

    def wall_column(self, x: int, z: int) -> None:
        m, s = self.m, self.style
        m.set(x, G1 + 1, z, s.wall_low)
        m.fill(x, G1 + 2, z, x, G1 + H, z, s.wall_high)
        m.set(x, G2, z, s.slab)
        m.set(x, G2 + 1, z, s.wall_low)
        m.fill(x, G2 + 2, z, x, G2 + H, z, s.wall_high)

    # --- The floors ---------------------------------------------------------------------------------------------

    def name(self, entry: str) -> tuple[Module, str, str, str]:
        """'ward' -> (module, 'ward_2', 'Палата № 2', 'Ward 2'); 'switchboard:switchboard' keeps its own name."""
        kind_name, _, own = entry.partition(":")
        module = MODULES[kind_name]
        if own:
            return module, own, module.ru, module.en
        number = self.counters[kind_name] = self.counters.get(kind_name, 0) + 1
        return module, f"{kind_name}_{number}", f"{module.ru} № {number}", f"{module.en} {number}"

    def row(self, base: int, entries: list[str], x_start: int, x_end: int, rows: tuple[int, int], toward: str) -> list[Room]:
        """Rooms side by side between x_start and x_end; their widths split the row (one wall between neighbours)."""
        count = len(entries)
        modules = [self.name(entry) for entry in entries]
        wanted = [self.rng.randint(*module.width) for module, *_ in modules]
        free = x_end - x_start + 1 - (count - 1)
        # Stretch or squeeze the wishes to fill the row exactly, at least five cells each.
        total = sum(wanted)
        widths = [max(5, round(w * free / total)) for w in wanted]
        widths[-1] += free - sum(widths)
        if widths[-1] < 5:
            raise ValueError(f"the row {entries} does not fit between x {x_start} and {x_end}")
        rooms: list[Room] = []
        x = x_start
        for (module, name, ru, en), width in zip(modules, widths):
            floor = self.style.wet_floor if module.wet else self.style.room_floor
            self.carve(name, base, x, rows[0], x + width - 1, rows[1], ru, en, floor)
            rooms.append(Room(name, module, base, x, rows[0], x + width - 1, rows[1], toward))
            x += width + 1
        return rooms

    def corridor(self, name: str, base: int, x1: int, x2: int, ru: str, en: str) -> None:
        self.carve(name, base, x1, CORRIDOR[0], x2, CORRIDOR[1], ru, en, self.style.corridor_floor)

    def room_doors(self, rooms: list[Room]) -> None:
        """Each room's door into the corridor, somewhere along its wall but not at its corners."""
        for room in rooms:
            wall_z = room.z2 + 1 if room.toward == "south" else room.z1 - 1
            x = self.rng.randint(room.x1 + 1, room.x2 - 1)
            self.door(room.base, x, wall_z, room.toward)
            room.door = (x, room.base, wall_z)

    def loops_and_ducts(self, rows: list[list[Room]]) -> None:
        """Doors between some neighbours (loops for a chase), ducts between some others (a player's way only)."""
        pairs = [(a, b) for row in rows for a, b in zip(row, row[1:])]
        self.rng.shuffle(pairs)
        for a, b in pairs[:self.spec.loops]:
            z = (a.z1 + a.z2) // 2
            self.door(a.base, a.x2 + 1, z, "east")
        for a, b in pairs[self.spec.loops:self.spec.loops + self.spec.ducts]:
            z = (a.z1 + a.z2) // 2 + (1 if a.toward == "south" else -1)
            x, y = a.x2 + 1, a.base + 1
            self.ducts += 1
            self.m.set(x, y, z, AIR)
            self.m.set(x, a.base, z, GRATE)
            self.m.vents.append((x, y, z))
            self.m.forbidden[f"duct_{self.ducts}"] = [x, y, z, x, y, z]
            self.keep_free.update({(x - 1, a.base, z), (x + 1, a.base, z)})

    def partitions(self, base: int, x1: int, x2: int, count: int) -> list[int]:
        """Fire doors across a corridor, evenly; never in front of a room's door."""
        doors = {room.door[0] for room in self.rooms if room.door and room.base == base}
        placed = []
        for i in range(1, count + 1):
            x = x1 + (x2 - x1) * i // (count + 1)
            while any(abs(x - d) <= 1 for d in doors):
                x += 1
            m = self.m
            m.fill(x, base + 1, CORRIDOR[0], x, base + 1, CORRIDOR[1], self.style.wall_low)
            m.fill(x, base + 2, CORRIDOR[0], x, base + H, CORRIDOR[1], self.style.wall_high)
            self.door(base, x, (CORRIDOR[0] + CORRIDOR[1]) // 2, "east")
            placed.append(x)
        return placed

    # --- The building -------------------------------------------------------------------------------------------

    def build(self) -> MapPlan:
        spec, m = self.spec, self.m
        self.shell()
        # The ground floor: the vestibule, the hall, the corridor and its rooms.
        self.carve("vestibule", G1, VESTIBULE[0], 7, VESTIBULE[1], 13, "Тамбур", "Vestibule", self.style.corridor_floor)
        m.zone("exit", VESTIBULE[0], G1 + 1, 7, VESTIBULE[1], G1 + H, 13)
        self.carve("hall", G1, HALL[0], NORTH[0], HALL[1], SOUTH[1], "Приёмный покой", "Reception hall", self.style.room_floor)
        for z, name, hinge in ((9, "exit_door_left", "left"), (10, "exit_door_right", "right")):
            self.door(G1, VESTIBULE[1] + 1, z, "west", "sealed", hinge, name)
        m.object("exit_lamp", VESTIBULE[1] - 1, G1 + H, 10, bulb("", False))
        self.corridor("corridor_lower", G1, HALL[1] + 2, self.row_end, "Коридор, 1 этаж", "Corridor, ground floor")
        m.fill(HALL[1] + 1, G1 + 1, CORRIDOR[0], HALL[1] + 1, G1 + 3, CORRIDOR[1], AIR)
        m.fill(HALL[1] + 1, G1, CORRIDOR[0], HALL[1] + 1, G1, CORRIDOR[1], self.style.corridor_floor)
        for z in range(CORRIDOR[0], CORRIDOR[1] + 1):
            self.keep_free.update({(HALL[1], G1, z), (HALL[1] + 2, G1, z)})
        lower = [self.row(G1, spec.ground[0], HALL[1] + 2, self.row_end, NORTH, "south"),
                 self.row(G1, spec.ground[1], HALL[1] + 2, self.row_end, SOUTH, "north")]
        # The upper floor: rooms over the hall too.
        self.corridor("corridor_upper", G2, 1, self.row_end, "Коридор, 2 этаж", "Corridor, upper floor")
        upper = [self.row(G2, spec.upper[0], 1, self.row_end, NORTH, "south"),
                 self.row(G2, spec.upper[1], 1, self.row_end, SOUTH, "north")]
        for row in lower + upper:
            self.rooms.extend(row)
            self.room_doors(row)
        # The stairwell at the east end; its door on the ground floor has the spec's lock, upstairs an open arch.
        self.stairwell(self.stairs_x, (DEPTH - 13) // 2)
        self.door(G1, self.stairs_x - 1, 10, "west", spec.stairs_lock, name="door_stairs")
        m.fill(self.stairs_x - 1, G2 + 1, CORRIDOR[0], self.stairs_x - 1, G2 + 3, CORRIDOR[1], AIR)
        m.fill(self.stairs_x - 1, G2, CORRIDOR[0], self.stairs_x - 1, G2, CORRIDOR[1], self.style.corridor_floor)
        for z in range(CORRIDOR[0], CORRIDOR[1] + 1):
            self.keep_free.update({(self.stairs_x - 2, G2, z), (self.stairs_x, G2, z)})
        self.loops_and_ducts(lower + upper)
        self.partitions(G1, HALL[1] + 2, self.row_end, spec.partitions)
        self.partitions(G2, 1, self.row_end, spec.partitions + 1)
        self.scenario_objects()
        for room in self.rooms:
            self.furnish(room)
        self.hall()
        self.corridor_markup()
        self.routes()
        # Auto-markup keeps what a body gets to: search points in a cell taken by furniture or walled in by it go.
        reached = Walker(m, ANY_LOCK).reach(tuple(m.spawns[0][:3]))
        seen: set[tuple[int, int, int]] = set()
        m.search_points = [point for point in m.search_points if tuple(point) in reached and tuple(point) not in seen and not seen.add(tuple(point))]
        m.checks.append(lambda plan: check_chain(plan, self))
        return m

    def scenario_objects(self) -> None:
        """The fuse box and the switch on the far wall of the switchboard; the alarm and its red lamps in the archive."""
        m = self.m
        for room in self.rooms:
            far_z = room.z1 if room.toward == "south" else room.z2
            wall_z = far_z - 1 if room.toward == "south" else far_z + 1
            facing = "south" if room.toward == "south" else "north"
            if room.module.kind == "switchboard":
                x = (room.x1 + room.x2) // 2
                m.object("fuse_box", x, room.base + 2, wall_z, bulb("", False))
                m.object("switch", x + 1, room.base + 2, wall_z, f"minecraft:lever[face=wall,facing={facing},powered=false]")
                # Whoever puts the fuses in and throws the switch stands in front of them.
                self.keep_free.update({(x, room.base, far_z), (x + 1, room.base, far_z)})
            if room.module.kind == "archive":
                # The bell under the ceiling by the far wall (the lamp hangs in the middle).
                m.object("alarm", (room.x1 + room.x2) // 2, room.base + H, far_z + (1 if room.toward == "south" else -1), "minecraft:note_block")
                for i, x in enumerate((room.x1 + 1, room.x2 - 1)):
                    m.object(f"alarm_lamp_{i + 1}", x, room.base + H, (room.z1 + room.z2) // 2, "minecraft:redstone_lamp[lit=false]")

    def hall(self) -> None:
        """Benches and lockers along the hall, four spawns facing east, two lamps and a night light."""
        m = self.m
        for z in (2, 3, 17, 18):
            for x in (HALL[0] + 2, HALL[0] + 5):
                m.set(x, G1 + 1, z, BENCH)
        for z in (5, 15):
            self.piece(G1, HALL[1], z, "L", "west", "hall")
        self.piece(G1, HALL[0], 4, "N", "east", "hall")
        self.piece(G1, HALL[0], 16, "S", "east", "hall")
        for i, z in enumerate((8, 9, 11, 12)):
            m.spawns.append([HALL[0] + 3, G1 + 1, z, -90.0])
        for z in (5, 15):
            self.lamp((HALL[0] + HALL[1]) // 2, G1, z)
        self.night_light(HALL[0] + 1, G1 + H, 10)
        for x, z in ((HALL[0] + 1, 1), (HALL[1] - 1, 19), ((HALL[0] + HALL[1]) // 2, 10)):
            m.search_points.append([x, G1 + 1, z])

    def corridor_markup(self) -> None:
        """Along each corridor: lamps, night lights, search points and places for tripwires across it."""
        m = self.m
        for base, x1 in ((G1, HALL[1] + 2), (G2, 1)):
            doors = {room.door[0] for room in self.rooms if room.door and room.base == base}
            for x in range(x1 + 2, self.row_end, 6):
                if m.get(x, base + H, 10) == AIR:
                    self.lamp(x, base, 10)
            for x in range(x1 + 5, self.row_end, 12):
                if m.get(x, base + H, 9) == AIR:
                    self.night_light(x, base + H, 9)
            for x in range(x1 + 3, self.row_end, 7):
                m.search_points.append([x, base + 1, 10])
            for x in range(x1 + 4, self.row_end - 1, 5):
                cells = [[x, base + 1, z] for z in range(CORRIDOR[0], CORRIDOR[1] + 1)]
                if all(m.get(*cell) == AIR for cell in cells) and all(abs(x - d) > 1 for d in doors):
                    m.tripwires.append(cells)

    def routes(self) -> None:
        """
        A patrol along each corridor and back, looking into a room on the way; upstairs two (the west and the east half).
        The first point of each is far from the spawns (CONVENTIONS: enemies do not start next to the players).
        """
        m = self.m
        lower = [r for r in self.rooms if r.base == G1 and r.door]
        upper = [r for r in self.rooms if r.base == G2 and r.door]

        def into(room: Room) -> list[int]:
            x = room.door[0]
            z = room.z2 - 1 if room.toward == "south" else room.z1 + 1
            return [x, room.base + 1, z]

        east = self.row_end - 2
        lower_far = max(lower, key=lambda r: r.x1)
        lower_mid = sorted(lower, key=lambda r: r.x1)[len(lower) // 2]
        m.routes["ground"] = [[east, G1 + 1, 10], into(lower_far), [HALL[1] + 4, G1 + 1, 10], into(lower_mid)]
        middle = self.row_end // 2
        west_rooms = [r for r in upper if r.x2 < middle]
        east_rooms = [r for r in upper if r.x1 > middle]
        m.routes["upper_east"] = [[east, G2 + 1, 10], into(max(east_rooms, key=lambda r: r.x1)), [middle + 2, G2 + 1, 10],
                                  into(min(east_rooms, key=lambda r: r.x1))]
        m.routes["upper_west"] = [[middle - 2, G2 + 1, 10], into(max(west_rooms, key=lambda r: r.x1)), [3, G2 + 1, 10],
                                  into(min(west_rooms, key=lambda r: r.x1))]


def check_chain(plan: MapPlan, building: Building) -> list[str]:
    """
    The rule of the maps (CONVENTIONS, «вперёд ведёт только сценарий»): before the stairwell's lock is opened only the
    ground floor is reached; the fuses and the key card lie there, the record upstairs; the upper floor is reached
    through the stairwell's door only.
    """
    problems: list[str] = []
    start = tuple(plan.spawns[0][:3])
    door = tuple(plan.objects["door_stairs"]["pos"])
    lock = split(plan.get(*door))[2].get("lock", "none")
    before = Walker(plan, {"none", "boarded"}).reach(start)
    upstairs = [cell for cell in before if cell[1] > G2]
    if lock != "none" and upstairs:
        problems.append(f"the upper floor is reached before the stairwell's lock is open: {list(upstairs[0])}")
    for group, where in (("fuse", "ground"), ("keycard", "ground"), ("record", "upper")):
        for slot in plan.slots.get(group, []):
            if (slot[1] > G2) != (where == "upper"):
                problems.append(f"slot {group} {slot} is not on the {where} floor")
            cells = before if where == "ground" else Walker(plan, ANY_LOCK).reach(start)
            if not reaches_block(cells, tuple(slot)):
                problems.append(f"slot {group} {slot} is out of reach")
    for group in ("fuse", "keycard", "record"):
        if not plan.slots.get(group):
            problems.append(f"no slot for the {group}")
    return problems


def generate(spec: Spec) -> tuple[MapPlan, dict[str, tuple[str, str]]]:
    """The plan of the building and the names of its rooms (ru, en) for the lang files."""
    building = Building(spec)
    plan = building.build()
    return plan, building.names
