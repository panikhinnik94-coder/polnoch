"""«Корпус «Белый»» (polnoch:white_block): the large map, made after the first playtest of v0.1.0.

The plan is build_white_block(); the game reads the file tools/gen_maps.py writes from it. The building is 106 x 68
blocks and two floors of rooms four blocks high. It is cut into three zones a team goes through in a chain, and the way
forward is opened by the scenario only:

    zone A  «Приёмное отделение»   ground floor, west of the wall at x 45: the start, the switchboard, the way out
    zone B  «Стационар»            ground floor, east of that wall: opens when the power comes on (the gate at x 45)
    zone C  «Оперблок и архив»     upper floor: reached by stairwell B, behind a card reader; the key card lies in B

A lock pick never opens the way forward. It opens two short cuts back — doors bolted on their far side, so they are
picked only by those who have already been round (ground floor, x 45 z 15: from zone B back into the north corridor of
zone A; upper floor, x 30 z 53: from the corridor of zone C down stairwell A to the way out) — and the padlocks of
strongboxes. There are four short ducts, each between neighbouring rooms of one zone. check_zones() below plays these
rules on the plan and fails the build when a door, a duct or a slot breaks them.

Rooms are furnished wall by wall (WhiteBlock.furnish): for each wall, runs of letters placed by their map coordinate
("6:LLL 10:LLL"), one letter for a piece of furniture, which faces into the room:

    L locker   C crate   B cot          hiding spots
    S supply box   N nightstand   M medicine cabinet (on the wall)   X strongbox (padlocked)
    T table   D desk   K counter   Q operating table   G barrel   b bench            one block high or lower
    H shelf   I steel cabinet   W tiled partition   U screen   P post   J barrels    two blocks high
    f table with a fuse slot   k desk with a key card slot   r cabinet with a record slot
    ~ puddle   x broken glass   c cauldron   1 2 3 carpets   n dark niche   * search point
"""

from __future__ import annotations

from maplib import (AIR, BENCH, CABINET, CORRIDOR, COUNTER, DESK, DIRS, GRATE, ROOM, SHELF, SLAB, STEP, STEP_SLAB, TABLE, TILE, WALL_HIGH,
                    WOOD, MapPlan, Walker, bulb, door_state, kind, reaches_block, split)

G1 = 0
G2 = 5
ROOF = 10
# Blocks of air in a room.
H = 4
SX, SY, SZ = 106, 11, 68
# The wall between the zones A and B of the ground floor.
ZONE_WALL_X = 45
# The low band of the walls tells the zones apart.
BAND = {"a": "minecraft:cyan_terracotta", "b": "minecraft:yellow_terracotta", "c": "minecraft:light_gray_terracotta"}
QUARTZ = "minecraft:smooth_quartz"
SCREEN = "minecraft:white_wool"
PARTITION = "minecraft:white_concrete"
POST = "minecraft:stripped_spruce_log"
BARREL = "minecraft:barrel[facing=up,open=false]"
BARS_X = "minecraft:iron_bars[east=true,west=true]"
BARS_Z = "minecraft:iron_bars[north=true,south=true]"

# Furniture by its letter: (block, how many blocks high).
SOLID = {
    "T": (TABLE, 1), "D": (DESK, 1), "K": (COUNTER, 1), "Q": (QUARTZ, 1), "G": (BARREL, 1), "H": (SHELF, 2), "I": (CABINET, 2),
    "W": (PARTITION, 2), "U": (SCREEN, 2), "P": (POST, 2), "J": (BARREL, 2),
}
FLOOR = {"b": BENCH, "~": "polnoch:puddle", "x": "polnoch:broken_glass", "c": "minecraft:cauldron", "1": "minecraft:red_carpet",
         "2": "minecraft:green_carpet", "3": "minecraft:gray_carpet"}
SLOTS = {"f": ("fuse", TABLE), "k": ("keycard", DESK), "r": ("record", CABINET)}
BOXES = {"S": ("supply_box", 1), "N": ("nightstand", 1), "M": ("medicine_cabinet", 2), "X": ("strongbox", 1)}
# What may lie where a door opens or a duct comes out.
UNDERFOOT = set("~x123*")


def band_of(base: int, x: int) -> str:
    if base == G2:
        return BAND["c"]
    return BAND["a"] if x <= ZONE_WALL_X else BAND["b"]


class WhiteBlock:
    """The plan of the block. Coordinates are x (west to east) and z (north to south); a floor is its base y (0 or 5)."""

    def __init__(self) -> None:
        m = MapPlan("polnoch:white_block", SX, SY, SZ)
        m.floors = [("lower", G1), ("upper", G2)]
        m.height = H
        m.minimum = {"rooms": 60, "hiding_spots": 180, "floors": 2, "vent_holes": 9, "containers": 90, "tripwire_places": 60,
                     "search_points": 200}
        m.zoned = True
        m.checks = [check_zones]
        self.m = m
        self.lamps = 0
        self.niches = 0
        # Cells that stay empty: in front of every door, at the mouths of the ducts, under the arches.
        self.keep_free: set[tuple[int, int, int]] = set()
        # Room names for the lang files: id -> (ru, en).
        self.names: dict[str, tuple[str, str]] = {}

    # --- Carving ------------------------------------------------------------------------------------------

    def shell(self) -> None:
        m = self.m
        last_x, last_z = SX - 1, SZ - 1
        for y in (G1, G2, ROOF):
            m.fill(0, y, 0, last_x, y, last_z, SLAB)
        for base in (G1, G2):
            m.fill(0, base + 2, 0, last_x, base + H, last_z, WALL_HIGH)
        m.fill(0, G1 + 1, 0, ZONE_WALL_X, G1 + 1, last_z, BAND["a"])
        m.fill(ZONE_WALL_X + 1, G1 + 1, 0, last_x, G1 + 1, last_z, BAND["b"])
        m.fill(0, G2 + 1, 0, last_x, G2 + 1, last_z, BAND["c"])

    def room(self, name: str, base: int, x1: int, z1: int, x2: int, z2: int, ru: str, en: str, floor: str = ROOM) -> None:
        m = self.m
        m.fill(x1, base + 1, z1, x2, base + H, z2, AIR)
        m.fill(x1, base, z1, x2, base, z2, floor)
        m.zone(f"room_{name}", x1, base + 1, z1, x2, base + H, z2)
        m.rooms[name] = (base, x1, z1, x2, z2)
        self.names[name] = (ru, en)

    def corridor(self, name: str, base: int, x1: int, z1: int, x2: int, z2: int, ru: str, en: str) -> None:
        self.room(name, base, x1, z1, x2, z2, ru, en, CORRIDOR)

    def arch(self, base: int, x1: int, z1: int, x2: int, z2: int, height: int = 3) -> None:
        self.m.fill(x1, base + 1, z1, x2, base + height, z2, AIR)
        self.m.fill(x1, base, z1, x2, base, z2, CORRIDOR)
        for x in range(x1 - 1, x2 + 2):
            for z in range(z1, z2 + 1):
                self.keep_free.add((x, base, z))

    def door(self, base: int, x: int, z: int, facing: str, lock: str = "none", hinge: str = "left", name: str | None = None) -> None:
        """
        A door in a wall cell: the two halves, the wall above stays as the lintel. It faces `facing`: its panel stands on
        the opposite edge of the block, and a bolted door is picked from the side it faces.
        """
        m = self.m
        if kind(m.get(x, base + 1, z)) != "full" or kind(m.get(x, base + 2, z)) != "full":
            raise ValueError(f"door at {x} {base + 1} {z} is not in a wall")
        fx, fz = DIRS[facing]
        for side in (1, -1):
            if m.get(x + fx * side, base + 1, z + fz * side) != AIR:
                raise ValueError(f"door at {x} {base + 1} {z} facing {facing} opens into {m.get(x + fx * side, base + 1, z + fz * side)}")
            self.keep_free.add((x + fx * side, base, z + fz * side))
        for side in (1, -1):
            if kind(m.get(x + fz * side, base + 1, z + fx * side)) != "full":
                raise ValueError(f"door at {x} {base + 1} {z} facing {facing} has no jamb")
        if name:
            m.object(name, x, base + 1, z, door_state(facing, "lower", lock, hinge))
        else:
            m.set(x, base + 1, z, door_state(facing, "lower", lock, hinge))
        m.set(x, base + 2, z, door_state(facing, "upper", lock, hinge))

    def partition(self, base: int, x: int, z1: int, z2: int) -> None:
        """Fire doors across a corridor that runs east–west: one door in a corridor three wide, two in one five wide."""
        m = self.m
        m.fill(x, base + 1, z1, x, base + 1, z2, band_of(base, x))
        m.fill(x, base + 2, z1, x, base + H, z2, WALL_HIGH)
        doors = (z1 + 1,) if z2 - z1 == 2 else (z1 + 1, z2 - 1)
        for index, z in enumerate(doors):
            self.door(base, x, z, "east", hinge="left" if index == 0 else "right")

    def partition_z(self, base: int, z: int, x1: int, x2: int) -> None:
        """Fire doors across a corridor that runs north–south."""
        m = self.m
        m.fill(x1, base + 1, z, x2, base + 1, z, band_of(base, x1))
        m.fill(x1, base + 2, z, x2, base + H, z, WALL_HIGH)
        self.door(base, (x1 + x2) // 2, z, "south")

    def duct(self, name: str, base: int, x1: int, z1: int, x2: int, z2: int, holes: list[tuple[int, int]]) -> None:
        """
        A duct one block high through the walls: a player crawls, an enemy does not fit. `holes` are its mouths — cells
        of the duct itself or of the wall between it and a room.
        """
        m = self.m
        cells = [(x, z) for x in range(x1, x2 + 1) for z in range(z1, z2 + 1)]
        cells += [hole for hole in holes if hole not in cells]
        for x, z in cells:
            if kind(m.get(x, base + 1, z)) != "full":
                raise ValueError(f"duct {name} runs through an open cell {x} {z}")
        for x, z in cells:
            m.set(x, base + 1, z, AIR)
            m.set(x, base, z, GRATE)
        for x, z in holes:
            m.vents.append((x, base + 1, z))
            for dx, dz in DIRS.values():
                if (x + dx, z + dz) not in cells and m.get(x + dx, base + 1, z + dz) == AIR:
                    self.keep_free.add((x + dx, base, z + dz))
        xs = [x for x, _ in cells]
        zs = [z for _, z in cells]
        m.forbidden[name] = [min(xs), base + 1, min(zs), max(xs), base + 1, max(zs)]

    def lamp(self, x: int, base: int, z: int, y: int | None = None, bright: bool = False) -> None:
        """A ceiling lamp that comes on with the power: an object of the group lamp_* (the script lights them all)."""
        pos = (x, base + H if y is None else y, z)
        if self.m.get(*pos) != AIR:
            raise ValueError(f"a lamp at {pos} lands on {self.m.get(*pos)}")
        self.lamps += 1
        self.m.object(f"{'lamp_bright' if bright else 'lamp'}_{self.lamps}", *pos, bulb("" if bright else "exposed_", False))
        self.m.powered.add(pos)

    def night_light(self, x: int, y: int, z: int, sort: str = "weathered_") -> None:
        """A lamp that is always on: weak (weathered 8, oxidized 4), so the dark is not black."""
        self.m.set(x, y, z, bulb(sort, True))

    # --- Furniture ----------------------------------------------------------------------------------------

    def piece(self, base: int, x: int, z: int, code: str, facing: str, room: str) -> None:
        m = self.m
        if code == ".":
            return
        tall = code in "LM" or code in SOLID and SOLID[code][1] == 2
        if m.get(x, base + 1, z) != AIR or tall and m.get(x, base + 2, z) != AIR:
            raise ValueError(f"{room}: '{code}' at {x} {z} lands on {m.get(x, base + 1, z)}")
        if (x, base, z) in self.keep_free and code not in UNDERFOOT:
            raise ValueError(f"{room}: '{code}' at {x} {z} stands in a doorway")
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
        elif code == "n":
            self.niches += 1
            m.zone(f"niche_{self.niches}", x, base + 1, z, x, base + 2, z)
        elif code == "*":
            m.search_points.append([x, base + 1, z])
        else:
            raise ValueError(f"{room}: unknown furniture '{code}'")

    def furnish(self, name: str, north: str = "", south: str = "", west: str = "", east: str = "", inside: tuple = (),
                points: tuple = (), lamps: list | None = None, bright: bool = False) -> None:
        """
        Furniture of a room, wall by wall. Each wall is runs of letters placed by their map coordinate: "6:LLL 10:LLL"
        for `north` and `south` (x, eastwards), "20:bbb" for `west` and `east` (z, southwards; between the corners).
        Every piece faces into the room. `inside` are runs in the middle: (x, z, letters[, facing[, "z"]]), eastwards
        (or southwards with "z"). `points` are search points (x, z); `lamps` the ceiling lamps (None: one in the
        middle; an empty list: a dark room).
        """
        base, x1, z1, x2, z2 = self.m.rooms[name]

        def runs(text: str, low: int, high: int):
            for token in text.split():
                start, _, codes = token.partition(":")
                for i, code in enumerate(codes):
                    if not low <= int(start) + i <= high:
                        raise ValueError(f"{name}: '{token}' runs out of the wall ({low}..{high})")
                    yield int(start) + i, code

        for x, code in runs(north, x1, x2):
            self.piece(base, x, z1, code, "south", name)
        for x, code in runs(south, x1, x2):
            self.piece(base, x, z2, code, "north", name)
        for z, code in runs(west, z1 + 1, z2 - 1):
            self.piece(base, x1, z, code, "east", name)
        for z, code in runs(east, z1 + 1, z2 - 1):
            self.piece(base, x2, z, code, "west", name)
        for entry in inside:
            x, z, codes = entry[:3]
            facing = entry[3] if len(entry) > 3 else "south"
            along_z = len(entry) > 4 and entry[4] == "z"
            for i, code in enumerate(codes):
                px, pz = (x, z + i) if along_z else (x + i, z)
                if not (x1 <= px <= x2 and z1 <= pz <= z2):
                    raise ValueError(f"{name}: '{codes}' at {x} {z} runs out of the room")
                self.piece(base, px, pz, code, facing, name)
        for x, z in points:
            if not (x1 <= x <= x2 and z1 <= z <= z2):
                raise ValueError(f"{name}: search point {x} {z} is outside the room")
            self.m.search_points.append([x, base + 1, z])
        if lamps is None:
            lamps = [((x1 + x2) // 2, (z1 + z2) // 2)]
        for x, z in lamps:
            self.lamp(x, base, z, bright=bright)

    def tripwire(self, base: int, x1: int, z1: int, x2: int, z2: int) -> None:
        self.m.tripwires.append([[x, base + 1, z] for x in range(x1, x2 + 1) for z in range(z1, z2 + 1)])

    def points(self, base: int, *cells: tuple[int, int]) -> None:
        for x, z in cells:
            self.m.search_points.append([x, base + 1, z])

    # --- Stairs -------------------------------------------------------------------------------------------

    def stairwell(self, name: str, x0: int, z0: int, flip: bool, ru: str, en: str) -> None:
        """
        A stairwell nine blocks wide (x0..x0+8) and thirteen long (z0..z0+12), the same on both floors. Seen with the
        strip on the left and the flights going away (v 0 is the far end; `flip` turns the stairwell end for end):

            u 0..2      the strip: floor on both levels, the whole length — the doors open onto it
            u 3         a wall beside the flights (v 4..9)
            u 4..5      the upper flight: from the landing back towards v 10, where it comes out on the upper floor
            u 6         the pier between the flights (v 6..9)
            u 7..8      the lower flight: from the ground floor at v 10 up to the landing
            v 4..5      the landing, across both flights (u 4..8), two and a half blocks up
            v 0..2      a nook behind the landing on both levels (a wall closes it off from the landing below, a railing
                        above); v 10..12 the lobby in front of the flights

        Every step is half a block (a slab, then a block), ten of them for the five blocks between the floors, so both
        players and enemies walk it without jumping; the flights are two blocks wide. The wall, the pier and the
        railings are there because an enemy takes any drop its way finder allows for a short cut (see the small wing).
        """
        m = self.m

        def at(u: int, v: int) -> tuple[int, int]:
            return x0 + u, z0 + (12 - v if flip else v)

        self.room(f"{name}_lower", G1, x0, z0, x0 + 8, z0 + 12, f"{ru}, 1 этаж", f"{en}, ground floor", SLAB)
        self.room(f"{name}_upper", G2, x0, z0, x0 + 8, z0 + 12, f"{ru}, 2 этаж", f"{en}, upper floor", SLAB)

        def column(u: int, v: int, top: float) -> None:
            """A column of the stairs: solid up to `top` blocks above the ground floor, open from there to the roof."""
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
        # The nook behind the landing: a wall below (no jumping down from the landing), a railing above.
        for u in range(4, 9):
            x, z = at(u, 3)
            m.set(x, G1 + 1, z, band_of(G1, x))
            m.fill(x, G1 + 2, z, x, G1 + H, z, WALL_HIGH)
            m.set(x, G2 + 1, z, BARS_X)
        # The railing over the first steps of the lower flight.
        for u in (7, 8):
            x, z = at(u, 10)
            m.set(x, G2 + 1, z, BARS_X)
        # Under the stairs, in the nook of the ground floor: a dark corner to crouch in, behind a stack of barrels.
        x, z = at(7, 0)
        m.fill(x, G1 + 1, z, x, G1 + 2, z, BARREL)
        x, z = at(8, 0)
        self.niches += 1
        m.zone(f"niche_{self.niches}", x, G1 + 1, z, x, G1 + 2, z)
        # Night lights, on both levels: over the strip and over the lobby.
        for base in (G1, G2):
            x, z = at(1, 6)
            self.night_light(x, base + H, z)
            x, z = at(5, 11)
            self.night_light(x, base + H, z, sort="oxidized_")
            self.points(base, at(1, 2), at(1, 10), at(5, 11), at(5, 1))

    def wall_column(self, x: int, z: int) -> None:
        """A wall through both floors."""
        m = self.m
        m.set(x, G1 + 1, z, band_of(G1, x))
        m.fill(x, G1 + 2, z, x, G1 + H, z, WALL_HIGH)
        m.set(x, G2, z, SLAB)
        m.set(x, G2 + 1, z, band_of(G2, x))
        m.fill(x, G2 + 2, z, x, G2 + H, z, WALL_HIGH)

    # --- The plan -----------------------------------------------------------------------------------------

    def build(self) -> MapPlan:
        self.shell()
        self.zone_a()
        self.zone_b()
        self.zone_c()
        self.zone_doors()
        self.fire_doors()
        self.ducts()
        self.furniture_a()
        self.furniture_b()
        self.furniture_c()
        self.traps()
        self.enemies()
        return self.m

    def zone_a(self) -> None:
        m = self.m
        b = G1

        # --- The way out: a vestibule behind two sealed doors, a lamp between them.
        self.room("vestibule", b, 1, 30, 4, 36, "Тамбур", "Vestibule", "minecraft:lime_concrete")
        m.zone("exit", 1, b + 1, 30, 4, b + H, 36)

        # --- «Приёмный покой»: the hall the subjects are brought into, two floors high, a gallery of the upper floor
        # along its east side.
        self.room("reception", b, 6, 18, 24, 48, "Приёмный покой", "Reception hall")
        m.zones["room_reception"] = [6, b + 1, 18, 24, ROOF - 1, 48]
        m.fill(6, G2, 18, 20, ROOF - 1, 48, AIR)
        for x in range(6, 25):
            for z in range(18, 49):
                if (x + z) % 2 == 0:
                    m.set(x, b, z, TILE)
        for z, hinge, name in ((32, "left", "exit_door_left"), (34, "right", "exit_door_right")):
            self.door(b, 5, z, "east", "sealed", hinge, name)
        m.object("exit_lamp", 5, b + 3, 33, bulb("", False))
        for x, z in ((8, 32), (8, 34), (7, 33), (9, 33)):
            m.spawns.append([x, b + 1, z, -90.0])
            self.keep_free.add((x, b, z))

        # --- Corridors: a service corridor north and south of the hall, the main one east of it, up to the gate.
        self.corridor("corridor_a_north", b, 6, 14, 44, 16, "Северный коридор приёмного", "Admission, north corridor")
        self.corridor("corridor_a_south", b, 6, 50, 44, 52, "Южный коридор приёмного", "Admission, south corridor")
        self.corridor("corridor_a_main", b, 26, 31, 44, 35, "Главный коридор приёмного", "Admission, main corridor")
        self.arch(b, 25, 31, 25, 35)

        # --- Rooms.
        self.room("cloakroom", b, 6, 1, 24, 12, "Гардероб", "Cloakroom")
        self.room("exam_2", b, 26, 3, 34, 12, "Смотровая № 2", "Examination room 2", TILE)
        self.room("equipment", b, 36, 3, 44, 12, "Склад инвентаря", "Equipment store")
        self.room("exam_1", b, 26, 18, 34, 29, "Смотровая № 1", "Examination room 1", TILE)
        self.room("switchboard", b, 36, 18, 44, 29, "Щитовая", "Switchboard room")
        self.room("registry", b, 26, 37, 34, 48, "Регистратура", "Registry", WOOD)
        self.room("duty_office", b, 36, 37, 44, 48, "Кабинет дежурного", "Duty office", WOOD)
        self.room("decontamination", b, 6, 54, 14, 66, "Санпропускник", "Decontamination", TILE)
        self.room("showers", b, 16, 54, 24, 66, "Душевая", "Showers", TILE)
        self.room("linen", b, 36, 54, 44, 66, "Бельевая", "Linen room")
        self.stairwell("stairs_a", 26, 54, True, "Лестница А", "Stairwell A")

        for x, z, facing in ((15, 17, "south"), (15, 49, "north"), (15, 13, "north"), (30, 13, "north"), (40, 13, "north"), (30, 17, "south"),
                             (30, 30, "north"), (40, 17, "south"), (40, 30, "north"), (30, 36, "south"), (30, 49, "north"), (40, 36, "south"),
                             (10, 53, "south"), (20, 53, "south"), (15, 60, "east"), (30, 53, "south"), (40, 53, "south")):
            self.door(b, x, z, facing)

    def zone_b(self) -> None:
        b = G1

        self.corridor("corridor_b_west", b, 46, 14, 48, 52, "Западный коридор стационара", "Wards, west corridor")
        self.corridor("corridor_b_main", b, 49, 31, 91, 35, "Главный коридор стационара", "Wards, main corridor")
        self.corridor("corridor_b_north", b, 72, 14, 91, 16, "Северный коридор стационара", "Wards, north corridor")
        self.corridor("corridor_b_south", b, 49, 50, 91, 52, "Южный коридор стационара", "Wards, south corridor")
        self.corridor("corridor_b_east", b, 92, 14, 94, 52, "Восточный коридор стационара", "Wards, east corridor")

        self.room("ward", b, 50, 1, 70, 29, "Общая палата", "General ward", WOOD)
        self.room("procedure", b, 72, 3, 80, 12, "Процедурная", "Treatment room", TILE)
        self.room("doctors", b, 82, 3, 90, 12, "Ординаторская", "Doctors' room", WOOD)
        self.room("nurses", b, 72, 18, 80, 29, "Сестринская", "Nurses' room", WOOD)
        self.room("isolation", b, 82, 18, 90, 29, "Изолятор", "Isolation ward", TILE)
        self.room("store", b, 96, 14, 104, 25, "Кладовая", "Storeroom")
        self.room("lavatory", b, 96, 41, 104, 52, "Санузел", "Lavatory", TILE)
        self.room("supplies", b, 92, 2, 104, 12, "Материальная", "Supply room")
        self.room("utility", b, 92, 54, 104, 65, "Хозблок", "Utility room")
        self.room("canteen", b, 50, 37, 70, 48, "Столовая", "Canteen")
        self.room("showers_b", b, 72, 37, 80, 48, "Душевые стационара", "Ward showers", TILE)
        self.room("lounge", b, 82, 37, 90, 48, "Комната отдыха", "Day room", WOOD)
        self.room("kitchen", b, 50, 54, 62, 64, "Кухня", "Kitchen", TILE)
        self.room("pantry", b, 64, 54, 70, 64, "Кладовая кухни", "Pantry")
        self.room("laundry", b, 72, 54, 90, 64, "Прачечная", "Laundry", TILE)
        self.stairwell("stairs_b", 96, 27, False, "Лестница Б", "Stairwell B")

        for x, z, facing in ((49, 15, "east"), (71, 15, "west"), (55, 30, "north"), (65, 30, "north"), (76, 13, "north"), (86, 13, "north"),
                             (76, 17, "south"), (76, 30, "north"), (95, 20, "east"), (95, 46, "east"), (93, 13, "north"), (93, 53, "south"),
                             (55, 36, "south"), (65, 36, "south"), (60, 49, "north"), (76, 36, "south"), (86, 36, "south"), (86, 49, "north"),
                             (56, 53, "south"), (63, 60, "east"), (67, 53, "south"), (76, 53, "south"), (86, 53, "south")):
            self.door(b, x, z, facing)
        # The isolation ward is boarded up: its boards come off noisily.
        self.door(b, 86, 30, "north", "boarded", name="door_isolation")

    def zone_c(self) -> None:
        m = self.m
        b = G2

        self.corridor("corridor_c_east", b, 92, 14, 94, 52, "Восточный коридор оперблока", "Surgery, east corridor")
        self.corridor("corridor_c_main", b, 26, 31, 91, 35, "Главный коридор оперблока", "Surgery, main corridor")
        self.corridor("corridor_c_west", b, 46, 14, 48, 52, "Поперечный коридор оперблока", "Surgery, cross corridor")
        self.corridor("corridor_c_north", b, 49, 14, 70, 16, "Коридор операционных", "Operating rooms corridor")
        self.corridor("corridor_c_south", b, 25, 50, 91, 52, "Южный коридор оперблока", "Surgery, south corridor")
        # The gallery over the hall: a railing two blocks high (nobody climbs over it down into the hall).
        self.corridor("gallery", b, 21, 18, 24, 52, "Галерея над приёмным покоем", "Gallery over the reception hall")
        self.arch(b, 25, 31, 25, 35)
        for z in range(18, 49):
            m.fill(21, b + 1, z, 21, b + 2, z, BARS_Z)
        # What holds the gallery up: columns under its edge; and two columns of the hall itself, floor to roof, with a
        # night light in each.
        for z in (24, 33, 42):
            m.fill(21, G1 + 1, z, 21, G1 + H, z, WALL_HIGH)
        for z in (26, 40):
            m.fill(13, G1 + 1, z, 13, ROOF - 1, z, WALL_HIGH)
            self.night_light(13, G1 + 3, z)

        self.room("archive", b, 26, 1, 44, 29, "Архив", "Archive")
        self.room("preop", b, 50, 1, 70, 12, "Предоперационная", "Scrub room", TILE)
        self.room("operating_1", b, 50, 18, 59, 29, "Операционная № 1", "Operating room 1", TILE)
        self.room("operating_2", b, 61, 18, 70, 29, "Операционная № 2", "Operating room 2", TILE)
        self.room("icu", b, 72, 1, 90, 29, "Реанимация", "Intensive care", TILE)
        self.room("surgeons", b, 26, 37, 34, 48, "Ординаторская оперблока", "Surgeons' room", WOOD)
        self.room("head_office", b, 36, 37, 44, 48, "Кабинет заведующего", "Head's office", WOOD)
        self.room("laboratory", b, 50, 37, 70, 48, "Лаборатория", "Laboratory", TILE)
        self.room("pharmacy", b, 72, 37, 80, 48, "Аптека", "Pharmacy")
        self.room("dressing", b, 82, 37, 90, 48, "Перевязочная", "Dressing room", TILE)
        self.room("drug_store", b, 50, 54, 62, 66, "Склад препаратов", "Drug store")
        self.room("staff_room", b, 64, 54, 80, 66, "Комната персонала", "Staff room", WOOD)
        self.room("dispatch", b, 82, 54, 90, 66, "Диспетчерская", "Dispatch room")
        self.room("closet", b, 96, 14, 104, 25, "Подсобка", "Closet")
        self.room("lavatory_upper", b, 96, 41, 104, 52, "Санузел, 2 этаж", "Lavatory, upper floor", TILE)
        self.room("security", b, 92, 2, 104, 12, "Комната охраны", "Security room")
        self.room("linen_upper", b, 92, 54, 104, 65, "Бельевая, 2 этаж", "Linen room, upper floor")

        for x, z, facing in ((95, 33, "east"), (45, 15, "east"), (35, 30, "north"), (55, 13, "north"), (65, 13, "north"), (54, 17, "south"),
                             (54, 30, "north"), (66, 17, "south"), (66, 30, "north"), (71, 15, "east"), (91, 15, "west"), (81, 30, "north"),
                             (30, 36, "south"), (30, 49, "north"), (40, 36, "south"), (55, 36, "south"), (65, 36, "south"), (60, 49, "north"),
                             (76, 36, "south"), (86, 36, "south"), (56, 53, "south"), (72, 53, "south"), (86, 53, "south"), (95, 20, "east"),
                             (95, 46, "east"), (93, 13, "north"), (93, 53, "south")):
            self.door(b, x, z, facing)

    def zone_doors(self) -> None:
        """The doors between the zones: what the scenario opens, and the two short cuts back."""
        m = self.m
        # The gate of the main corridor: the script opens it when the power comes on; a lamp between its leaves.
        for z, hinge, name in ((32, "left", "gate_north"), (34, "right", "gate_south")):
            self.door(G1, ZONE_WALL_X, z, "east", "sealed", hinge, name)
        m.object("lamp_gate", ZONE_WALL_X, G1 + 3, 33, bulb("exposed_", False))
        m.powered.add((ZONE_WALL_X, G1 + 3, 33))
        # The way up: stairwell B behind a card reader. The key card lies somewhere in zone B.
        self.door(G1, 95, 33, "east", "keycard", name="door_stairs")
        # Short cuts back. A bolted door is picked from the side it faces: the north corridor of zone A is reached from
        # zone B, stairwell A (and the way out below it) from the south corridor of zone C.
        self.door(G1, ZONE_WALL_X, 15, "east", "bolted", name="door_shortcut_b")
        self.door(G2, 30, 53, "north", "bolted", name="door_shortcut_a")

    def fire_doors(self) -> None:
        """Fire doors cut the long corridors into stretches nobody sees along from end to end."""
        g, u = G1, G2
        for x in (25, 35):
            self.partition(g, x, 14, 16)
            self.partition(g, x, 50, 52)
        for x in (60, 81):
            self.partition(g, x, 31, 35)
        self.partition(g, 81, 14, 16)
        for x in (71, 81):
            self.partition(g, x, 50, 52)
        for z in (24, 42):
            self.partition_z(g, z, 46, 48)
        for z in (26, 40):
            self.partition_z(g, z, 92, 94)
        for x in (45, 71):
            self.partition(u, x, 31, 35)
        for x in (45, 65, 81):
            self.partition(u, x, 50, 52)
        for z in (24, 42):
            self.partition_z(u, z, 46, 48)
        for z in (26, 40):
            self.partition_z(u, z, 92, 94)

    def ducts(self) -> None:
        # Four short ducts, each between neighbouring rooms of one zone (the first playtest: a duct in nearly every room
        # made hiding too cheap). Steel underfoot: crawling there is heard.
        self.duct("duct_a", G1, 28, 1, 42, 1, [(30, 2), (40, 2)])
        self.duct("duct_b_north", G1, 74, 1, 88, 1, [(76, 2), (86, 2)])
        self.duct("duct_b_south", G1, 56, 66, 78, 66, [(58, 65), (67, 65), (76, 65)])
        self.duct("duct_c", G2, 45, 6, 49, 6, [(45, 6), (49, 6)])

    # --- Zone A: the admission department ---------------------------------------------------------------------

    def furniture_a(self) -> None:
        m = self.m
        b = G1

        # The hall: benches for those who wait, the reception counters in the middle, lockers by the end walls.
        self.furnish("reception",
                     north="6:LL 9:C 12:b 14:b 16:b 18:b 21:N 23:LL",
                     south="6:LL 9:S 12:b 14:b 16:b 18:b 21:C 23:LL",
                     west="20:bbb 44:bbb",
                     east="20:LL 23:N 28:C 45:S 46:L",
                     inside=((8, 21, "bbbbb"), (15, 21, "bbbbb"), (8, 23, "bbbbb"), (15, 23, "bbbbb"),
                             (8, 43, "bbbbb"), (15, 43, "bbbbb"), (8, 45, "bbbbb"), (15, 45, "bbbbb"),
                             (10, 29, "DDfDD"), (10, 37, "DDDDD"), (14, 31, "N", "west"), (14, 35, "S", "west")),
                     points=((9, 26), (18, 26), (11, 33), (16, 33), (22, 33), (9, 40), (18, 40), (22, 46), (22, 20), (12, 47), (12, 19)),
                     lamps=[])
        for x, z in ((10, 24), (17, 24), (10, 33), (17, 33), (10, 42), (17, 42)):
            self.lamp(x, b, z, y=ROOF - 1)
        for z in (21, 28, 38, 45):
            self.lamp(23, b, z)

        self.furnish("cloakroom",
                     north="6:LLL 10:LLL 18:LLL 22:LLL",
                     south="6:C 14:N 16:S 23:f 24:C",
                     west="3:bb 7:bb",
                     east="3:bb 7:bb",
                     inside=((10, 5, "bbbbb"), (16, 5, "bbbbb"), (10, 9, "bbbbb"), (16, 9, "bbbbb")),
                     points=((8, 3), (15, 7), (22, 3), (15, 11), (8, 11)),
                     lamps=[(10, 7), (20, 7)])
        self.furnish("exam_2",
                     north="26:L 28:M 32:f 33:I",
                     south="26:U 34:H",
                     west="6:B",
                     east="5:N 10:C",
                     inside=((29, 8, "Q"), (31, 8, "U")),
                     points=((30, 5), (32, 10)))
        self.furnish("equipment",
                     north="36:HH 39:H 42:HH 44:X",
                     south="36:CC 44:J",
                     west="5:S 10:G",
                     east="6:f 9:S",
                     inside=((39, 7, "HH"), (39, 9, "JG")),
                     points=((40, 5), (42, 11)),
                     lamps=[])
        self.night_light(41, b + H, 8, sort="oxidized_")
        self.furnish("exam_1",
                     north="26:M 28:L 32:I 34:H",
                     south="26:N 28:U 32:f 34:L",
                     west="22:B",
                     east="23:B",
                     inside=((30, 23, "Q"),),
                     points=((30, 21), (30, 26)))
        # The switchboard: the fuse box and the switch on the east wall, a pilot light that never goes out, a dark
        # corner behind the cabinets.
        self.furnish("switchboard",
                     north="36:II 43:I 44:n",
                     south="36:L 42:C 44:I",
                     west="21:I 24:I",
                     east="22:I 25:I",
                     points=((40, 21), (40, 26)),
                     lamps=[])
        m.set(44, b + 1, 23, CABINET)
        m.object("fuse_box", 44, b + 2, 23, bulb("", False))
        m.set(44, b + 1, 24, CABINET)
        m.object("switch", 44, b + 2, 24, "minecraft:lever[face=wall,facing=west,powered=false]")
        self.night_light(40, b + H, 24, sort="oxidized_")
        # The registry: a window with a counter to the hall.
        self.furnish("registry",
                     north="26:HH 33:HH",
                     south="26:L 33:f 34:N",
                     west="41:DDDD",
                     east="38:H 40:HH 43:H 46:C",
                     inside=((29, 42, "1"), (29, 43, "1")),
                     points=((30, 39), (31, 45)))
        m.fill(25, b + 2, 41, 25, b + 2, 44, AIR)
        self.furnish("duty_office",
                     north="36:L 38:H 42:HH 44:X",
                     south="36:B 38:N 43:f 44:D",
                     west="40:D",
                     east="42:H 44:S",
                     inside=((39, 42, "22"), (39, 43, "22"), (41, 44, "T")),
                     points=((40, 39), (40, 46)))
        self.furnish("decontamination",
                     north="6:L 8:L 12:W 14:S",
                     south="6:WW 8:n 9:W 12:f 14:C",
                     west="56:b 58:b 60:b",
                     east="56:W 62:W",
                     inside=((10, 60, "~"), (8, 63, "~")),
                     points=((10, 57), (10, 63)))
        self.furnish("showers",
                     north="16:W 18:W 22:W 24:L",
                     south="16:W 18:W 20:W 23:W 24:n",
                     west="56:~ 63:W",
                     east="57:~ 61:~",
                     inside=((19, 58, "~"), (21, 62, "~"), (18, 64, "x")),
                     points=((20, 56), (20, 61)),
                     lamps=[])
        self.night_light(20, b + H, 60, sort="oxidized_")
        self.furnish("linen",
                     north="36:HH 43:HH",
                     south="36:CC 39:f 43:S 44:L",
                     west="57:H 59:H 61:H",
                     east="57:H 59:H 61:H 64:N",
                     inside=((39, 57, "H"), (41, 57, "H"), (39, 61, "U"), (41, 61, "U")),
                     points=((40, 55), (40, 64)),
                     lamps=[])

        self.furnish("corridor_a_north",
                     north="8:L 20:b 22:b 33:C",
                     south="10:b 12:b 37:B",
                     points=((9, 15), (18, 15), (28, 15), (38, 15), (43, 15)),
                     lamps=[(10, 15), (20, 15), (30, 15), (40, 15)])
        self.furnish("corridor_a_south",
                     north="6:B 22:C 38:b",
                     south="8:b 13:b 23:L 32:b 37:b",
                     points=((8, 51), (18, 51), (28, 51), (37, 51), (43, 51)),
                     lamps=[(10, 51), (20, 51), (30, 51), (40, 51)])
        self.furnish("corridor_a_main",
                     north="27:bb 35:L",
                     south="33:b 35:b 37:b",
                     points=((28, 33), (35, 33), (42, 33)),
                     lamps=[(29, 33), (37, 33)])
        self.night_light(15, b + H, 15)
        self.night_light(15, b + H, 51)
        self.night_light(43, b + H, 33)

    # --- Zone B: the wards ------------------------------------------------------------------------------------

    def furniture_b(self) -> None:
        b = G1

        # The general ward: beds along the long walls with a nightstand between them, screens, a nurses' post in the
        # middle.
        beds = "2:B 4:N 5:B 7:N 8:B 10:N 11:B 17:B 19:N 20:B 22:N 23:B 25:N 26:B"
        self.furnish("ward",
                     north="51:L 52:M 55:U 60:L 65:U 67:M 68:S 69:L",
                     south="50:LL 63:C 69:LL",
                     west=beds,
                     east=beds,
                     inside=((56, 6, "U"), (56, 10, "U"), (64, 6, "U"), (64, 10, "U"), (56, 20, "U"), (56, 24, "U"), (64, 20, "U"), (64, 24, "U"),
                             (58, 14, "DDkDD"), (58, 16, "D"), (62, 16, "D"), (60, 16, "N", "north"), (59, 4, "B"), (61, 4, "B"),
                             (59, 26, "B", "north"), (61, 26, "B", "north"), (60, 22, "T"), (60, 8, "T")),
                     points=((53, 4), (60, 6), (67, 4), (53, 15), (67, 15), (60, 18), (53, 25), (60, 24), (67, 25), (60, 12)),
                     lamps=[(55, 7), (65, 7), (60, 15), (55, 23), (65, 23)])
        self.furnish("procedure",
                     north="72:M 74:I 78:K 80:M",
                     south="72:L 80:N",
                     west="6:B 10:K",
                     east="7:K 9:S",
                     inside=((76, 7, "Q"), (75, 9, "U")),
                     points=((76, 5), (77, 10)))
        self.furnish("doctors",
                     north="82:H 84:H 88:HH 90:L",
                     south="82:B 84:N 90:L",
                     west="6:D 8:D",
                     east="6:k 9:N",
                     inside=((85, 7, "22"), (85, 8, "22"), (86, 9, "T")),
                     points=((86, 5), (88, 10)))
        self.furnish("nurses",
                     north="72:M 74:N 78:H 80:L",
                     south="72:L 74:S 78:D 80:M",
                     west="22:D 24:D",
                     east="21:k 25:B",
                     inside=((75, 23, "TT"),),
                     points=((76, 20), (76, 27)))
        # The isolation ward behind its boards: nobody has been in for a while.
        self.furnish("isolation",
                     north="82:B 84:N 88:X 89:U 90:n",
                     south="82:U 90:C",
                     west="21:B 25:B",
                     east="23:M 26:B",
                     inside=((86, 21, "x"), (85, 24, "~"), (88, 23, "U")),
                     points=((86, 22), (86, 27)),
                     lamps=[])
        self.furnish("store",
                     north="96:HH 99:HH 102:HH 104:n",
                     south="96:CC 100:S 103:JJ",
                     east="16:H 18:H 20:S 22:H",
                     inside=((98, 18, "HH"), (98, 21, "GJ"), (101, 18, "H"), (101, 21, "H")),
                     points=((97, 16), (100, 23)),
                     lamps=[])
        self.furnish("lavatory",
                     north="96:W 98:W 100:W 102:W 104:L",
                     south="96:W 98:W 100:W 103:W 104:n",
                     east="42:~ 47:c 50:~",
                     inside=((99, 46, "~"), (101, 44, "x")),
                     points=((98, 46), (102, 49)),
                     lamps=[])
        self.furnish("supplies",
                     north="92:HH 95:HH 98:HH 101:HH 104:X",
                     south="92:C 98:S 102:k 104:L",
                     west="5:H 9:H",
                     east="4:S 7:H 10:C",
                     inside=((95, 5, "HH"), (99, 5, "HH"), (95, 8, "JG"), (99, 8, "GJ")),
                     points=((93, 10), (98, 7), (102, 10)),
                     lamps=[(98, 7)])
        self.furnish("utility",
                     north="92:L 95:J 97:G 99:HH 102:C 104:S",
                     south="92:CC 95:k 99:J 101:G 103:I 104:n",
                     west="59:G 63:H",
                     east="57:H 59:H 63:I",
                     inside=((96, 58, "TT"), (96, 61, "c"), (100, 59, "HH")),
                     points=((94, 57), (98, 63), (102, 58)),
                     lamps=[])
        self.night_light(98, b + H, 59, sort="oxidized_")
        self.furnish("canteen",
                     north="50:L 52:S 60:C 70:L",
                     south="50:K 52:K 54:K 62:N 66:K 68:K 70:C",
                     west="39:b 41:b 43:b",
                     east="39:b 41:b 43:b",
                     inside=((53, 39, "TT.TT"), (53, 40, "bb.bb"), (62, 39, "TT.TT"), (62, 40, "bb.bb"), (53, 43, "TT.TT"), (53, 44, "bb.bb"),
                             (62, 43, "TT.TT"), (62, 44, "bb.bb"), (59, 42, "x"), (60, 45, "x")),
                     points=((51, 38), (60, 40), (69, 38), (60, 46), (55, 46), (66, 46)),
                     lamps=[(55, 42), (65, 42)])
        self.furnish("showers_b",
                     north="72:W 74:W 78:W 80:W",
                     south="72:W 74:W 76:W 79:W 80:n",
                     west="39:~ 44:W",
                     east="40:~ 42:L 46:~",
                     inside=((75, 41, "~"), (77, 44, "~"), (74, 46, "x")),
                     points=((76, 39), (76, 43)),
                     lamps=[])
        self.furnish("lounge",
                     north="82:H 84:N 88:H 90:L",
                     south="82:L 84:k 90:B",
                     west="40:b 42:b",
                     east="42:T 44:C",
                     inside=((85, 41, "11"), (85, 42, "TT"), (85, 43, "11"), (85, 44, "bb")),
                     points=((86, 39), (87, 46)))
        self.furnish("kitchen",
                     north="50:KKK 54:K 60:KK 62:L",
                     south="50:K 52:K 54:K 56:S 62:C",
                     west="56:K 58:K 60:K 62:K",
                     inside=((54, 58, "KKKKK"), (56, 59, "c"), (54, 60, "KKKKK"), (52, 62, "~"), (59, 62, "x")),
                     points=((56, 56), (52, 61), (60, 62)))
        self.furnish("pantry",
                     north="64:HH 69:HH",
                     south="64:C 65:S 70:J",
                     west="57:H",
                     east="57:k 59:S 63:G",
                     inside=((67, 57, "G"), (67, 61, "J")),
                     points=((67, 56), (66, 62)),
                     lamps=[])
        self.furnish("laundry",
                     north="72:c 74:c 78:c 80:c 82:c 88:J 89:G 90:C",
                     south="72:CC 84:S 87:U 89:U 90:n",
                     west="57:J 61:G",
                     east="56:U 60:S",
                     inside=((76, 58, "TTTT"), (83, 58, "TTTT"), (76, 60, "U.U.U"), (83, 60, "U.U.U"), (80, 62, "~"), (86, 62, "~")),
                     points=((74, 56), (81, 59), (88, 57), (81, 63)),
                     lamps=[(81, 56)])

        self.furnish("corridor_b_west",
                     west="17:B 37:L 45:x",
                     east="20:b 22:b 45:b",
                     points=((47, 17), (47, 22), (47, 28), (47, 38), (47, 46)),
                     lamps=[(47, 19), (47, 28), (47, 38), (47, 47)])
        self.furnish("corridor_b_main",
                     north="50:b 52:b 63:L 72:~ 88:b 90:b",
                     south="57:b 62:b 67:B 83:B",
                     points=((52, 33), (64, 33), (73, 33), (86, 33), (90, 33)),
                     lamps=[(54, 33), (66, 33), (75, 33), (87, 33)])
        self.furnish("corridor_b_north",
                     north="79:b 83:b 89:C",
                     south="74:L 88:B",
                     points=((74, 15), (84, 15), (90, 15)),
                     lamps=[(78, 15), (87, 15)])
        self.furnish("corridor_b_south",
                     north="53:x 64:L 78:b 83:b",
                     south="51:C 60:b 62:b 73:~",
                     points=((52, 51), (63, 51), (74, 51), (84, 51), (90, 51)),
                     lamps=[(54, 51), (65, 51), (76, 51), (87, 51)])
        self.furnish("corridor_b_east",
                     west="22:b 44:B",
                     east="17:L 29:C 43:b 49:b",
                     points=((93, 16), (93, 23), (93, 29), (93, 37), (93, 48)),
                     lamps=[(93, 18), (93, 33), (93, 46)])

    # --- Zone C: the operating block and the archive ----------------------------------------------------------

    def furniture_c(self) -> None:
        m = self.m
        b = G2

        # The archive: rows of shelves with aisles between them, the cabinets with the medical records by the walls, the
        # alarm over the door.
        shelves = tuple(entry for z in (5, 9, 13, 19, 23) for entry in ((28, z, "HHHH"), (34, z, "HHHH"), (40, z, "HHH")))
        self.furnish("archive",
                     north="26:L 28:H 30:H 32:r 34:H 36:H 38:H 40:r 42:H 44:L",
                     south="26:L 28:S 33:N 42:S 44:L",
                     west="5:H 9:H 13:r 17:H 21:H",
                     east="4:H 10:H 20:r 24:H",
                     inside=shelves + ((28, 16, "DD"), (40, 16, "DD"), (34, 27, "C", "north"), (37, 27, "X", "north")),
                     points=((27, 3), (35, 7), (43, 3), (32, 11), (38, 15), (27, 17), (43, 21), (35, 25), (29, 28), (41, 28)),
                     lamps=[(31, 7), (39, 7), (35, 16), (31, 25), (39, 25)])
        for index, (x, z) in enumerate(((30, 11), (40, 11), (30, 21), (40, 21)), start=1):
            m.object(f"alarm_lamp_{index}", x, b + H, z, "minecraft:redstone_lamp[lit=false]")
        m.object("alarm", 35, b + H, 27, "minecraft:note_block")
        self.furnish("preop",
                     north="50:KK 53:KK 56:KK 59:M 61:KK 64:KK 67:KK 70:L",
                     south="50:L 60:C 70:N",
                     west="3:b 4:b 9:b",
                     east="4:b 6:b 9:S",
                     inside=((55, 6, "~"), (62, 7, "~"), (58, 5, "bbbbb")),
                     points=((52, 4), (60, 8), (68, 4)),
                     lamps=[(55, 7), (65, 7)])
        self.furnish("operating_1",
                     north="50:M 52:K 56:K 59:I",
                     south="50:L 52:K 56:K 57:II 59:n",
                     west="21:K 25:K",
                     east="23:I",
                     inside=((54, 23, "QQ"), (53, 25, "x")),
                     points=((52, 21), (57, 26)),
                     lamps=[(54, 22), (55, 22)], bright=True)
        self.furnish("operating_2",
                     north="61:I 64:K 68:K 70:M",
                     south="61:L 64:K 68:K 70:L",
                     west="24:I",
                     east="21:K 25:K",
                     inside=((65, 23, "QQ"), (67, 25, "~")),
                     points=((63, 26), (68, 21)),
                     lamps=[(65, 22), (66, 22)], bright=True)
        # Intensive care: beds in bays behind screens along the long walls, the doctors' desks in the middle.
        bays = "2:B 4:N 7:B 9:N 12:B 17:B 19:N 22:B 24:N 27:B"
        screens = tuple(entry for z in (5, 10, 20, 25) for entry in ((73, z, "UU"), (88, z, "UU")))
        self.furnish("icu",
                     north="73:L 74:M 77:K 79:K 83:K 85:K 88:M 89:L",
                     south="72:L 74:S 79:N 86:C 90:L",
                     west=bays,
                     east=bays,
                     inside=screens + ((79, 14, "DDDDD"), (79, 16, "D"), (83, 16, "D"), (81, 16, "N", "north"), (81, 7, "Q"), (81, 22, "Q"),
                                       (81, 10, "x"), (80, 19, "~")),
                     points=((75, 4), (81, 4), (87, 4), (75, 15), (87, 15), (81, 12), (81, 18), (75, 26), (81, 26), (87, 26)),
                     lamps=[(76, 7), (86, 7), (81, 15), (76, 23), (86, 23)])
        self.furnish("surgeons",
                     north="26:H 28:N 32:H 34:L",
                     south="26:B 28:N 33:D 34:B",
                     west="40:D 42:D",
                     east="40:L 44:N",
                     inside=((29, 41, "22"), (29, 42, "TT"), (29, 43, "22")),
                     points=((30, 39), (31, 46)))
        self.furnish("head_office",
                     north="36:HHH 42:HHH",
                     south="36:L 38:HH 41:X 43:H 44:L",
                     west="40:N",
                     east="45:S",
                     inside=((38, 41, "11111"), (38, 42, "DDDDD"), (38, 43, "11.11"), (40, 44, "N", "north"), (38, 45, "b"), (42, 45, "b")),
                     points=((40, 39), (40, 46)))
        self.furnish("laboratory",
                     north="50:KK 53:K 57:KK 60:KK 63:M 67:K 69:K 70:I",
                     south="50:L 52:K 54:K 56:K 64:K 66:K 68:K 70:L",
                     west="40:I 44:I",
                     east="40:I 44:S",
                     inside=((53, 41, "KKKK"), (63, 41, "KKKK"), (53, 44, "KKKK"), (63, 44, "KKKK"), (59, 40, "x"), (61, 45, "~"), (60, 42, "c")),
                     points=((51, 38), (60, 39), (69, 38), (58, 46), (62, 46)),
                     lamps=[(55, 42), (65, 42)])
        self.furnish("pharmacy",
                     north="72:HH 74:M 78:M 79:HH",
                     south="72:HH 75:HH 78:HH 80:L",
                     west="40:H 42:H 44:H",
                     east="40:H 42:H 44:M",
                     inside=((75, 41, "KKK"), (75, 44, "HH"), (78, 44, "S", "north")),
                     points=((76, 39), (74, 46)))
        self.furnish("dressing",
                     north="82:M 84:K 88:K 90:M",
                     south="82:L 84:U 86:B 88:U 90:N",
                     west="40:B 44:K",
                     east="42:B",
                     inside=((86, 42, "Q"), (85, 44, "~")),
                     points=((86, 39), (88, 45)))
        self.furnish("drug_store",
                     north="50:HH 53:HH 58:HH 61:H 62:X",
                     south="50:CC 53:HH 56:HH 59:HH 61:H 62:n",
                     west="57:H 61:H",
                     east="57:H 61:H 64:S",
                     inside=((53, 57, "HHH"), (58, 57, "HH"), (53, 60, "HHH"), (58, 60, "HH"), (53, 63, "JGJ"), (58, 63, "HH")),
                     points=((51, 55), (56, 58), (61, 64), (56, 65)),
                     lamps=[])
        self.night_light(56, b + H, 60, sort="oxidized_")
        self.furnish("staff_room",
                     north="64:LLL 68:L 74:N 77:H 78:LLL",
                     south="64:B 66:N 67:B 69:N 72:S 75:C 78:B 80:N",
                     west="57:b 59:b 61:b",
                     east="57:b 59:b 61:b 64:L",
                     inside=((68, 58, "TTT"), (68, 59, "bbb"), (74, 58, "TTT"), (74, 59, "bbb"), (69, 62, "11111"), (69, 63, "TT.TT")),
                     points=((66, 56), (72, 60), (78, 56), (72, 64)),
                     lamps=[(68, 60), (76, 60)])
        self.furnish("dispatch",
                     north="82:DD 84:D 88:D 89:DD",
                     south="82:L 84:I 86:I 88:II 90:n",
                     west="57:D 59:D",
                     east="57:D 59:D 63:S",
                     inside=((85, 59, "TTT"), (86, 62, "N", "north")),
                     points=((86, 57), (86, 64)))
        self.furnish("closet",
                     north="96:HH 99:J 101:G 103:H 104:n",
                     south="96:CC 99:S 102:J 104:G",
                     east="17:H 19:H 23:S",
                     inside=((99, 18, "HH"), (99, 21, "GJ")),
                     points=((97, 16), (101, 23)),
                     lamps=[])
        self.furnish("lavatory_upper",
                     north="96:W 98:W 100:W 102:W 104:L",
                     south="96:W 98:W 100:W 103:W 104:n",
                     east="43:~ 47:c 51:~",
                     inside=((99, 47, "~"), (102, 44, "x")),
                     points=((98, 46), (102, 49)),
                     lamps=[])
        self.furnish("security",
                     north="92:DD 95:DD 98:L 100:L 102:I 104:X",
                     south="92:C 98:N 103:B",
                     west="5:D 9:D",
                     east="4:I 7:S",
                     inside=((96, 6, "TTT"), (96, 7, "bbb"), (101, 7, "33"), (101, 8, "33")),
                     points=((93, 10), (98, 9), (102, 5)))
        self.furnish("linen_upper",
                     north="92:L 95:HH 98:HH 101:HH 104:S",
                     south="92:CC 95:HH 98:HH 101:HH 103:H 104:n",
                     west="59:H 63:H",
                     east="57:H 61:H 63:N",
                     inside=((96, 58, "HH"), (100, 58, "HH"), (96, 61, "UU"), (100, 61, "UU")),
                     points=((94, 57), (98, 60), (102, 63)),
                     lamps=[])

        self.furnish("gallery",
                     east="20:b 22:b 40:b 42:b 47:L",
                     points=((23, 20), (23, 33), (23, 45), (22, 51)),
                     lamps=[(23, 24), (23, 42)])
        self.furnish("corridor_c_main",
                     north="27:b 29:b 38:L 60:b 62:b 75:x 87:L",
                     south="33:B 51:C 60:~ 80:B",
                     points=((29, 33), (40, 33), (50, 33), (60, 33), (69, 33), (80, 33), (88, 33)),
                     lamps=[(31, 33), (41, 33), (51, 33), (61, 33), (76, 33), (86, 33)])
        self.furnish("corridor_c_west",
                     west="18:C 37:b 39:b",
                     east="20:b 45:L",
                     points=((47, 17), (47, 22), (47, 28), (47, 38), (47, 46)),
                     lamps=[(47, 19), (47, 29), (47, 46)])
        self.furnish("corridor_c_north",
                     north="51:b 53:b 60:L",
                     south="58:B 62:b",
                     points=((51, 15), (60, 15), (68, 15)),
                     lamps=[(57, 15), (63, 15)])
        self.furnish("corridor_c_south",
                     north="34:b 36:b 43:L 52:C 76:B 84:b 86:b",
                     south="27:x 53:~ 68:L",
                     points=((27, 51), (37, 51), (47, 51), (58, 51), (69, 51), (77, 51), (88, 51)),
                     lamps=[(29, 51), (39, 51), (50, 51), (60, 51), (72, 51), (85, 51)])
        self.furnish("corridor_c_east",
                     east="17:C 29:L 43:b 49:b",
                     points=((93, 16), (93, 23), (93, 29), (93, 37), (93, 48)),
                     lamps=[(93, 18), (93, 33), (93, 46)])

    # --- Tripwires and enemies ------------------------------------------------------------------------------

    def traps(self) -> None:
        # Where a tripwire may hang: across the corridors and in the first cell behind a door, where nobody walks round
        # it. A round picks some by its seed.
        g, u = G1, G2
        for x in (19, 29, 39):
            self.tripwire(g, x, 14, x, 16)
            self.tripwire(g, x, 50, x, 52)
        for x in (32, 39):
            self.tripwire(g, x, 31, x, 35)
        for x, z in ((15, 12), (30, 12), (40, 12), (30, 18), (40, 29), (30, 37), (40, 37), (10, 54), (20, 54), (40, 54)):
            self.tripwire(g, x, z, x, z)
        for x in (54, 66, 75, 87):
            self.tripwire(g, x, 31, x, 35)
            self.tripwire(g, x, 50, x, 52)
        for z in (19, 28, 46):
            self.tripwire(g, 46, z, 48, z)
        for z in (19, 30, 47):
            self.tripwire(g, 92, z, 94, z)
        for x, z in ((55, 29), (65, 29), (76, 12), (86, 12), (76, 18), (55, 37), (65, 37), (76, 37), (86, 37), (56, 54), (76, 54), (86, 54)):
            self.tripwire(g, x, z, x, z)
        for x in (30, 40, 53, 63, 77, 85):
            self.tripwire(u, x, 31, x, 35)
        for x in (38, 54, 73, 88):
            self.tripwire(u, x, 50, x, 52)
        for z in (19, 28, 46):
            self.tripwire(u, 46, z, 48, z)
        for z in (19, 30, 47):
            self.tripwire(u, 92, z, 94, z)
        for z in (25, 44):
            self.tripwire(u, 22, z, 24, z)
        for x, z in ((35, 29), (55, 12), (65, 12), (54, 18), (66, 18), (81, 29), (30, 37), (40, 37), (55, 37), (65, 37), (76, 37), (86, 37),
                     (56, 54), (72, 54), (86, 54)):
            self.tripwire(u, x, z, x, z)

    def enemies(self) -> None:
        m = self.m

        def route(name: str, base: int, *points: tuple[int, int]) -> None:
            m.routes[name] = [[x, base + 1, z] for x, z in points]

        g, u = G1, G2
        # Each route stays in its zone (the doors between the zones are the script's). A round takes the first routes of
        # the trial's list, so that list goes round the zones: every zone has an orderly before any has two.
        # The two of zone A start at its far end, by the gate: nobody stands over the subjects when the round begins.
        route("a_north", g, (40, 33), (40, 27), (40, 21), (40, 15), (22, 15), (15, 11), (15, 7), (15, 15), (15, 33), (15, 19), (15, 15),
              (30, 15), (30, 21), (30, 27), (30, 33))
        route("a_south", g, (40, 45), (40, 33), (33, 33), (30, 39), (30, 51), (40, 51), (40, 56), (40, 51), (20, 51), (20, 57), (12, 60),
              (10, 57), (10, 51), (12, 40), (15, 47), (15, 51), (30, 51), (30, 45), (30, 39), (30, 33), (40, 33), (40, 39))
        route("b_ward", g, (47, 33), (47, 20), (47, 15), (52, 15), (57, 12), (57, 3), (63, 3), (63, 12), (68, 15), (74, 15), (76, 20), (76, 27),
              (76, 33), (65, 33), (65, 27), (57, 27), (55, 33), (50, 33))
        route("b_east", g, (93, 33), (93, 29), (93, 20), (98, 20), (93, 20), (93, 15), (86, 15), (86, 11), (86, 15), (78, 15), (76, 10),
              (76, 15), (86, 15), (93, 15), (93, 10), (97, 7), (93, 10), (93, 15), (93, 37), (93, 46), (98, 46), (93, 46))
        route("b_south", g, (47, 51), (56, 51), (56, 56), (60, 62), (62, 60), (66, 59), (67, 55), (67, 51), (60, 51), (60, 46), (60, 41),
              (55, 38), (55, 33), (58, 32), (62, 32), (65, 33), (65, 38), (60, 46), (60, 51), (74, 51), (76, 56), (81, 59), (86, 56),
              (86, 51), (86, 46), (86, 39), (86, 33), (76, 33), (76, 39), (76, 33), (86, 33), (86, 46), (86, 51), (74, 51), (60, 51))
        # The one of the archive starts deep in it, not at the gallery over the heads of the subjects.
        route("c_west", u, (33, 11), (33, 3), (39, 3), (39, 11), (39, 15), (43, 15), (47, 15), (47, 20), (47, 28), (47, 33), (43, 32), (40, 33),
              (40, 39), (40, 33), (30, 33), (30, 39), (30, 46), (30, 51), (26, 51), (23, 51), (23, 45), (23, 33), (26, 33), (30, 33),
              (35, 33), (35, 27), (33, 21))
        route("c_east", u, (93, 33), (93, 29), (93, 20), (98, 20), (93, 20), (93, 15), (88, 15), (86, 10), (81, 4), (76, 10), (75, 15), (76, 20),
              (81, 18), (86, 20), (88, 15), (93, 15), (93, 37), (93, 46), (98, 46), (93, 46), (93, 51), (94, 57), (93, 51), (93, 37))
        route("c_south", u, (47, 51), (56, 51), (56, 56), (56, 58), (56, 51), (60, 51), (60, 46), (58, 39), (55, 38), (55, 33), (65, 33),
              (65, 38), (62, 46), (60, 51), (72, 51), (72, 56), (72, 60), (72, 51), (86, 51), (86, 56), (86, 51), (74, 51), (60, 51),
              (47, 51), (47, 46), (47, 38), (47, 46))
        route("c_ops", u, (47, 20), (47, 15), (51, 15), (55, 10), (60, 8), (65, 10), (65, 15), (66, 20), (63, 26), (66, 28), (66, 33), (54, 33),
              (54, 27), (52, 21), (54, 19), (54, 15), (51, 15), (47, 15))


def build_white_block() -> MapPlan:
    return WhiteBlock().build()


def room_names() -> dict[str, tuple[str, str]]:
    """Room ids with their names in Russian and English, for the lang files."""
    block = WhiteBlock()
    block.build()
    return block.names


# --- The logic of the zones ---------------------------------------------------------------------------------------

STAIRS_A = (26, 54, 34, 66)
STAIRS_B = (96, 27, 104, 39)


def zone_of(cell: tuple[int, int, int]) -> str:
    """Which zone a cell an enemy or a player stands in belongs to: a, b, c or exit."""
    x, y, z = cell

    def within(box: tuple[int, int, int, int]) -> bool:
        return box[0] <= x <= box[2] and box[1] <= z <= box[3]

    if within(STAIRS_A):
        return "a"
    if within(STAIRS_B):
        return "c"
    if y > G2:
        return "c"
    if x <= 4:
        return "exit"
    return "a" if x <= ZONE_WALL_X else "b"


def check_zones(plan: MapPlan) -> list[str]:
    """
    The chain of the zones, played on the plan (the first playtest of v0.1.0: a key card found before the fuses and a
    locked door into the room behind the card reader let a team skip stages):

    * before the power only zone A is reached — with every lock pick in the world as well;
    * with the gate open, zones A and B; the key card lies in B only; the fuses and the switchboard are in A;
    * with the key card, zone C, where the record lies; and only then the bolted doors are reached from the side their
      locks hang on: short cuts back;
    * a duct never leaves its zone.
    """
    problems: list[str] = []
    start = tuple(plan.spawns[0][:3])
    picks = {"none", "boarded", "locked", "bolted"}
    gate = set()
    for name in ("gate_north", "gate_south"):
        x, y, z = plan.objects[name]["pos"]
        gate |= {(x, y, z), (x, y + 1, z)}

    def allowed(cells: dict, zones: set[str], what: str) -> None:
        strays = sorted(cell for cell in cells if kind(plan.get(*cell)) != "door" and zone_of(cell) not in zones)
        if strays:
            problems.append(f"{what}: {len(strays)} cells outside zones {sorted(zones)} are reached, the first at {list(strays[0])}")

    dark = Walker(plan, picks, one_way=True).reach(start)
    powered = Walker(plan, picks, opened=gate, one_way=True).reach(start)
    carded = Walker(plan, picks | {"keycard"}, opened=gate, one_way=True).reach(start)
    no_picks = Walker(plan, {"none", "boarded", "keycard"}, opened=gate).reach(start)
    allowed(dark, {"a"}, "before the power")
    allowed(powered, {"a", "b"}, "with the power on")
    allowed(carded, {"a", "b", "c"}, "with the key card")
    if not any(zone_of(cell) == "b" for cell in powered) or not any(zone_of(cell) == "c" for cell in carded):
        problems.append("the gate or the card reader leads nowhere")

    def slots(group: str, cells: dict, without: dict | None, what: str) -> None:
        for slot in plan.slots.get(group, []):
            if not reaches_block(cells, tuple(slot)):
                problems.append(f"slot {group} {slot} is not reached {what}")
            if without is not None and reaches_block(without, tuple(slot)):
                problems.append(f"slot {group} {slot} is reached too early")

    slots("fuse", dark, None, "before the power")
    slots("keycard", powered, dark, "with the power on")
    slots("record", no_picks, powered, "with the key card and no lock pick")
    for name in ("fuse_box", "switch"):
        if not reaches_block(dark, tuple(plan.objects[name]["pos"]), 4.5):
            problems.append(f"{name} is not reached before the power")
    if len(plan.slots.get("fuse", [])) < 6 or len(plan.slots.get("keycard", [])) < 5 or len(plan.slots.get("record", [])) < 3:
        problems.append(f"too few slots: {dict((group, len(cells)) for group, cells in plan.slots.items())}")
    # The whole map without a single lock pick, and the short cuts for those who have one.
    everything = Walker(plan, {"none", "boarded", "keycard", "sealed", "locked", "bolted"}).reach(start)
    missed = sorted(cell for cell in everything if cell not in no_picks and zone_of(cell) != "exit" and kind(plan.get(*cell)) != "door")
    if missed:
        problems.append(f"{len(missed)} cells are reached with a lock pick only, the first at {list(missed[0])}")
    for (x, y, z), state in plan.cells.items():
        props = split(state)[2]
        if kind(state) == "door" and props.get("half") == "lower" and props.get("lock") == "bolted":
            if (x, y, z) not in carded:
                problems.append(f"the bolted door at {x} {y} {z} is never reached from its lock")
            if (x, y, z) in dark or (x, y, z) in powered and y > G2:
                problems.append(f"the bolted door at {x} {y} {z} is picked too early")
    for name, points in plan.routes.items():
        zones = {zone_of(tuple(point)) for point in points}
        if len(zones) != 1:
            problems.append(f"route {name} walks through zones {sorted(zones)}")
    # Ducts: the rooms a duct comes out in are all in one zone.
    for name, box in plan.forbidden.items():
        zones = set()
        for x, y, z in plan.vents:
            if box[0] <= x <= box[3] and y == box[1] and box[2] <= z <= box[5]:
                for dx, dz in DIRS.values():
                    cell = (x + dx, y, z + dz)
                    if cell in everything:
                        zones.add(zone_of(cell))
        if len(zones) != 1:
            problems.append(f"duct {name} comes out in zones {sorted(zones)}")
    return problems
