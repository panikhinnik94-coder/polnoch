#!/usr/bin/env python3
"""Builds the trial maps that are made by code and checks them before the game ever sees them.

    python tools/gen_maps.py            write the map files into src/main/resources and the previews
    python tools/gen_maps.py --check    fail if a committed map differs from what this script builds
    python tools/gen_maps.py --preview-only

The first map made here is «Корпус «Белый» — малое крыло» (polnoch:white_wing, stage 6): a small hospital wing of two
floors. Until the map editor of stage 12 this script is the editor: the plan lives in build_white_wing() below, the
game reads the result (src/main/resources/polnoch/maps/white_wing.json, see dev.polnoch.map.MapFile).

Because the Claude sandbox cannot run Minecraft, the script also plays the game's rules on the plan:

* the way finding of the enemies (dev.polnoch.enemy.EnemyPaths: a body two blocks high, steps of at most 0.6, doors)
  is repeated here, and every patrol point, search point, spawn point, objective and hiding spot must be reachable;
* block light is flooded from the lamps, so dark niches are known to be dark and the previews show where it is light
  before and after the power comes on;
* the counts the roadmap asks for (rooms, hiding spots, vents) are checked.

The previews (build/previews/map_<name>_<floor>.png) are what a person looks at instead of the game.
"""

from __future__ import annotations

import argparse
import json
import sys
from collections import deque
from dataclasses import dataclass, field
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from polnoch_tools import BUILD, RESOURCES, ROOT, annotate  # noqa: E402

MAPS = RESOURCES / "polnoch" / "maps"
AIR = "minecraft:air"

# --- Blocks ----------------------------------------------------------------------------------------------

# Vanilla blocks the maps may use, by what they do to a body walking through them: "full" is a whole cube, a number
# is the height of something low to stand on, "none" has no collision, "part" is anything else (blocks the cell).
VANILLA = {
    "air": "none",
    "smooth_stone": "full", "polished_andesite": "full", "andesite": "full", "polished_diorite": "full", "diorite": "full",
    "calcite": "full", "cyan_terracotta": "full", "white_terracotta": "full", "light_gray_terracotta": "full", "gray_terracotta": "full",
    "gray_concrete": "full", "light_gray_concrete": "full", "lime_concrete": "full", "white_concrete": "full", "red_concrete": "full",
    "spruce_planks": "full", "dark_oak_planks": "full", "birch_planks": "full", "bookshelf": "full", "iron_block": "full",
    "polished_deepslate": "full", "stripped_spruce_log": "full", "barrel": "full", "white_wool": "full", "note_block": "full",
    "waxed_copper_bulb": "full", "waxed_exposed_copper_bulb": "full", "waxed_weathered_copper_bulb": "full",
    "waxed_oxidized_copper_bulb": "full", "redstone_lamp": "full", "observer": "full", "smooth_quartz": "full",
    "smooth_stone_slab": "slab", "spruce_slab": "slab", "smooth_quartz_slab": "slab",
    "red_carpet": 1 / 16, "gray_carpet": 1 / 16, "green_carpet": 1 / 16, "white_carpet": 1 / 16,
    "lever": "none", "stone_button": "none", "birch_pressure_plate": "none", "heavy_weighted_pressure_plate": "none",
    "ladder": "part", "lantern": "part", "soul_lantern": "part", "cauldron": "part", "iron_bars": "part", "flower_pot": "part",
}
# Light a block gives when it is lit (a copper bulb or a lamp with lit=true; lanterns always).
LIGHT = {
    "waxed_copper_bulb": 15, "waxed_exposed_copper_bulb": 12, "waxed_weathered_copper_bulb": 8, "waxed_oxidized_copper_bulb": 4,
    "redstone_lamp": 15, "lantern": 15, "soul_lantern": 10,
}
ALWAYS_LIT = {"lantern", "soul_lantern"}
MOD = {
    "door": "door", "locker": "hiding", "crate": "hiding", "cot": "hiding", "supply_box": "part", "nightstand": "part",
    "medicine_cabinet": "part", "broken_glass": "none", "puddle": "none", "floor_grate": "full", "tripwire": "none",
}
HIDING = {"locker", "crate", "cot"}
CONTAINERS = {"supply_box", "nightstand", "medicine_cabinet"}
DIRS = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}


def split(state: str) -> tuple[str, str, dict[str, str]]:
    """'polnoch:door[facing=south,half=lower]' -> ('polnoch', 'door', {'facing': 'south', 'half': 'lower'})."""
    name, _, rest = state.partition("[")
    namespace, _, path = name.partition(":")
    props: dict[str, str] = {}
    if rest:
        for pair in rest.rstrip("]").split(","):
            key, _, value = pair.partition("=")
            props[key] = value
    return namespace, path, props


def kind(state: str):
    """What the block does to a walking body (see VANILLA)."""
    namespace, path, props = split(state)
    table = VANILLA if namespace == "minecraft" else MOD
    if path not in table:
        raise KeyError(f"block {state} is not in the tables of tools/gen_maps.py")
    value = table[path]
    if value == "slab":
        return 0.5 if props.get("type", "bottom") == "bottom" else "part"
    return value


def light_of(state: str, power: bool) -> int:
    namespace, path, props = split(state)
    if namespace != "minecraft" or path not in LIGHT:
        return 0
    if path in ALWAYS_LIT or props.get("lit") == "true":
        return LIGHT[path]
    return 0


# --- The map under construction ---------------------------------------------------------------------------

@dataclass
class MapPlan:
    id: str
    sx: int
    sy: int
    sz: int
    cells: dict[tuple[int, int, int], str] = field(default_factory=dict)
    spawns: list[list] = field(default_factory=list)
    objects: dict[str, dict] = field(default_factory=dict)
    slots: dict[str, list[list[int]]] = field(default_factory=dict)
    zones: dict[str, list[int]] = field(default_factory=dict)
    routes: dict[str, list[list[int]]] = field(default_factory=dict)
    search_points: list[list[int]] = field(default_factory=list)
    forbidden: dict[str, list[int]] = field(default_factory=dict)
    tripwires: list[list[list[int]]] = field(default_factory=list)
    # Not written to the file: what the script knows about its own plan.
    rooms: dict[str, tuple[int, int, int, int, int]] = field(default_factory=dict)
    powered: set[tuple[int, int, int]] = field(default_factory=set)
    vents: list[tuple[int, int, int]] = field(default_factory=list)

    def inside(self, x: int, y: int, z: int) -> bool:
        return 0 <= x < self.sx and 0 <= y < self.sy and 0 <= z < self.sz

    def get(self, x: int, y: int, z: int) -> str:
        return self.cells.get((x, y, z), AIR)

    def set(self, x: int, y: int, z: int, state: str) -> None:
        if not self.inside(x, y, z):
            raise ValueError(f"{x} {y} {z} is outside map {self.id}")
        kind(state)
        if state == AIR:
            self.cells.pop((x, y, z), None)
        else:
            self.cells[(x, y, z)] = state

    def fill(self, x1: int, y1: int, z1: int, x2: int, y2: int, z2: int, state: str) -> None:
        for y in range(min(y1, y2), max(y1, y2) + 1):
            for z in range(min(z1, z2), max(z1, z2) + 1):
                for x in range(min(x1, x2), max(x1, x2) + 1):
                    self.set(x, y, z, state)

    def object(self, name: str, x: int, y: int, z: int, state: str | None = None, label: str | None = None) -> None:
        if name in self.objects:
            raise ValueError(f"object {name} twice")
        if state is not None:
            self.set(x, y, z, state)
        entry: dict = {"id": name, "pos": [x, y, z]}
        if label:
            entry["label"] = label
        self.objects[name] = entry

    def zone(self, name: str, x1: int, y1: int, z1: int, x2: int, y2: int, z2: int) -> None:
        if name in self.zones:
            raise ValueError(f"zone {name} twice")
        self.zones[name] = [min(x1, x2), min(y1, y2), min(z1, z2), max(x1, x2), max(y1, y2), max(z1, z2)]

    def slot(self, group: str, x: int, y: int, z: int) -> None:
        self.slots.setdefault(group, []).append([x, y, z])


# --- «Корпус «Белый» — малое крыло» -------------------------------------------------------------------------

WALL_LOW = "minecraft:cyan_terracotta"
WALL_HIGH = "minecraft:calcite"
SLAB = "minecraft:smooth_stone"
CORRIDOR = "minecraft:gray_concrete"
ROOM = "minecraft:polished_andesite"
TILE = "minecraft:polished_diorite"
WOOD = "minecraft:spruce_planks"
STEP = "minecraft:smooth_stone"
STEP_SLAB = "minecraft:smooth_stone_slab[type=bottom]"
TABLE = "minecraft:spruce_planks"
DESK = "minecraft:dark_oak_planks"
CABINET = "minecraft:iron_block"
SHELF = "minecraft:bookshelf"
COUNTER = "minecraft:polished_deepslate"
BENCH = "minecraft:spruce_slab[type=bottom]"
# The floor of the ducts: steel (loud underfoot like a grate, but «Эхо» does not list it as a trap).
GRATE = "minecraft:iron_block"
F1 = 0
F2 = 4
# Rows of the plan (z): outer wall 0, duct 1, wall 2, north rooms 3..8, wall 9, corridor 10..12, wall 13, south rooms
# 14..19, wall 20, duct 21, outer wall 22.
NORTH = (3, 8)
SOUTH = (14, 19)
CORRIDOR_Z = (10, 12)


def bulb(sort: str, lit: bool) -> str:
    return f"minecraft:waxed_{sort}copper_bulb[lit={'true' if lit else 'false'}]"


def door_state(facing: str, half: str, lock: str = "none", hinge: str = "left") -> str:
    return f"polnoch:door[facing={facing},half={half},hinge={hinge},lock={lock}]"


class WhiteWing:
    """The plan of the wing. Coordinates are x (west to east), z (north to south); a floor is its base y (0 or 4)."""

    def __init__(self) -> None:
        self.m = MapPlan("polnoch:white_wing", 47, 9, 23)
        self.lamps: dict[str, int] = {}

    # --- Carving ------------------------------------------------------------------------------------------

    def shell(self) -> None:
        m = self.m
        last_x, last_z = m.sx - 1, m.sz - 1
        m.fill(0, 0, 0, last_x, 0, last_z, SLAB)
        m.fill(0, 4, 0, last_x, 4, last_z, SLAB)
        m.fill(0, 8, 0, last_x, 8, last_z, SLAB)
        for base in (F1, F2):
            m.fill(0, base + 1, 0, last_x, base + 1, last_z, WALL_LOW)
            m.fill(0, base + 2, 0, last_x, base + 3, last_z, WALL_HIGH)

    def room(self, name: str, base: int, x1: int, x2: int, rows: tuple[int, int], floor: str = ROOM) -> None:
        z1, z2 = rows
        self.m.fill(x1, base + 1, z1, x2, base + 3, z2, AIR)
        self.m.fill(x1, base, z1, x2, base, z2, floor)
        self.m.zone(f"room_{name}", x1, base + 1, z1, x2, base + 3, z2)
        self.m.rooms[name] = (base, x1, z1, x2, z2)

    def opening(self, base: int, x1: int, z1: int, x2: int, z2: int, floor: str = CORRIDOR, height: int = 3) -> None:
        self.m.fill(x1, base + 1, z1, x2, base + height, z2, AIR)
        self.m.fill(x1, base, z1, x2, base, z2, floor)

    def door(self, base: int, x: int, z: int, facing: str, lock: str = "none", hinge: str = "left", name: str | None = None) -> None:
        """A door in a wall cell: the two halves, the wall above stays as the lintel."""
        m = self.m
        if kind(m.get(x, base + 1, z)) != "full":
            raise ValueError(f"door at {x} {base + 1} {z} is not in a wall")
        if name:
            m.object(name, x, base + 1, z, door_state(facing, "lower", lock, hinge))
        else:
            m.set(x, base + 1, z, door_state(facing, "lower", lock, hinge))
        m.set(x, base + 2, z, door_state(facing, "upper", lock, hinge))

    def vent(self, name: str, base: int, x1: int, x2: int, z: int, holes: list[int]) -> None:
        """A duct one block high along a duct row, with holes into the rooms next to it (through their back wall)."""
        m = self.m
        wall_z = 2 if z == 1 else 20
        m.fill(x1, base + 1, z, x2, base + 1, z, AIR)
        m.fill(x1, base, z, x2, base, z, GRATE)
        for x in holes:
            if not x1 <= x <= x2:
                raise ValueError(f"vent hole {x} is outside duct {name}")
            m.set(x, base + 1, wall_z, AIR)
            m.set(x, base, wall_z, GRATE)
            m.vents.append((x, base + 1, wall_z))
        m.forbidden[name] = [x1, base + 1, min(z, wall_z), x2, base + 1, max(z, wall_z)]

    def lamp(self, name: str, x: int, base: int, z: int, sort: str = "exposed_", lit: bool = False) -> None:
        """A ceiling lamp: a copper bulb in the top block of the room. Unlit ones come on with the power (the script)."""
        m = self.m
        if name:
            m.object(name, x, base + 3, z, bulb(sort, lit))
        else:
            m.set(x, base + 3, z, bulb(sort, lit))
        if not lit:
            m.powered.add((x, base + 3, z))

    # --- Furniture ----------------------------------------------------------------------------------------

    def locker(self, base: int, x: int, z: int, facing: str) -> None:
        for half, dy in (("lower", 1), ("upper", 2)):
            self.m.set(x, base + dy, z, f"polnoch:locker[facing={facing},half={half},hinge=left]")

    def crate(self, base: int, x: int, z: int, facing: str) -> None:
        self.m.set(x, base + 1, z, f"polnoch:crate[facing={facing},open=false]")

    def cot(self, base: int, x: int, z: int, facing: str) -> None:
        self.m.set(x, base + 1, z, f"polnoch:cot[facing={facing}]")

    def box(self, sort: str, base: int, x: int, z: int, facing: str, dy: int = 1) -> None:
        self.m.set(x, base + dy, z, f"polnoch:{sort}[facing={facing},open=false]")

    def table(self, base: int, x: int, z: int, slot: str | None = None, block: str = TABLE) -> None:
        self.m.set(x, base + 1, z, block)
        if slot:
            self.m.slot(slot, x, base + 2, z)

    def block(self, base: int, x: int, z: int, state: str, height: int = 1) -> None:
        self.m.fill(x, base + 1, z, x, base + height, z, state)

    def niche(self, name: str, base: int, x: int, z: int) -> None:
        self.m.zone(f"niche_{name}", x, base + 1, z, x, base + 2, z)

    def points(self, base: int, *cells: tuple[int, int]) -> None:
        for x, z in cells:
            self.m.search_points.append([x, base + 1, z])

    def tripwire(self, base: int, x1: int, z1: int, x2: int, z2: int) -> None:
        line = [[x, base + 1, z] for x in range(x1, x2 + 1) for z in range(z1, z2 + 1)]
        self.m.tripwires.append(line)

    # --- Stairs -------------------------------------------------------------------------------------------

    def stairwell(self, name: str, x0: int) -> None:
        """
        A stairwell six blocks wide (x0..x0+5) in the north row. The lower flight goes east along z=5, turns on a landing
        at x0+5 and comes back west along z=3 to the upper floor at x0+1; a pier (z=4) stands between the flights, as in
        any stairwell. Every step is half a block (a slab, then a block), so both players and enemies walk it without
        jumping. The rows z=6..8 are floor on both levels; on the upper one a railing closes the well.

        Why the pier and the railing: an enemy takes any drop its way finder allows for a short cut, and a body on a
        half step is taller than its two blocks — flights side by side with a railing over them trapped the orderlies
        on the edge of a step.
        """
        m = self.m
        self.room(f"{name}_lower", F1, x0, x0 + 5, NORTH, SLAB)
        self.room(f"{name}_upper", F2, x0, x0 + 5, NORTH, SLAB)

        def column(x: int, z: int, height: float) -> None:
            whole = int(height)
            m.fill(x, 1, z, x, whole - 1, z, STEP)
            top = whole
            if height > whole:
                m.set(x, whole, z, STEP_SLAB)
                top = whole + 1
            if top <= 7:
                m.fill(x, top, z, x, 7, z, AIR)

        # The lower flight (z=5): the first step stays under the upper floor, the others are open to the top.
        m.set(x0 + 1, 1, 5, STEP_SLAB)
        column(x0 + 2, 5, 2.0)
        column(x0 + 3, 5, 2.5)
        column(x0 + 4, 5, 3.0)
        # The landing, across both flights and the pier.
        for z in (5, 4, 3):
            column(x0 + 5, z, 3.0)
        # The upper flight (z=3).
        column(x0 + 4, 3, 3.5)
        column(x0 + 3, 3, 4.0)
        column(x0 + 2, 3, 4.5)
        m.fill(x0 + 1, 1, 3, x0 + 1, 3, 3, STEP)
        # The pier between the flights, floor to ceiling: a wall like the others, so the steps are seen against it.
        for base in (F1, F2):
            m.fill(x0 + 2, base + 1, 4, x0 + 4, base + 1, 4, WALL_LOW)
            m.fill(x0 + 2, base + 2, 4, x0 + 4, base + 3, 4, WALL_HIGH)
        m.fill(x0 + 2, F2, 4, x0 + 4, F2, 4, SLAB)
        # The railing of the upper floor: across the west end of the well (from the pier, over the second step) and
        # along its south side, on the edge of the floor.
        m.set(x0 + 2, F2 + 1, 5, "minecraft:iron_bars[north=true,south=true]")
        m.set(x0 + 2, F2 + 1, 6, "minecraft:iron_bars[east=true,north=true]")
        for x in range(x0 + 3, x0 + 6):
            m.set(x, F2 + 1, 6, "minecraft:iron_bars[east=true,west=true]")
        # Under the stairs: a dark corner to crouch in.
        self.niche(name, F1, x0, 3)
        # The night light, on both levels.
        self.lamp("", x0 + 3, F1, 7, "weathered_", lit=True)
        self.lamp("", x0 + 3, F2, 7, "weathered_", lit=True)
        self.door(F1, x0 + 1, 9, "north")
        self.door(F2, x0 + 1, 9, "north")
        self.points(F1, (x0 + 4, 7), (x0, 5))
        self.points(F2, (x0 + 4, 7), (x0, 5))

    # --- The plan -----------------------------------------------------------------------------------------

    def build(self) -> MapPlan:
        self.shell()
        self.ground_floor()
        self.upper_floor()
        self.vents_and_ladder()
        self.enemies()
        self.traps()
        return self.m

    def ground_floor(self) -> None:
        m = self.m
        b = F1

        # --- «Приёмный покой»: the hall the subjects are brought into, and the way out at the end.
        self.room("hall", b, 4, 12, (3, 19))
        for x in range(4, 13):
            for z in range(3, 20):
                if (x + z) % 2 == 0:
                    m.set(x, b, z, TILE)
        self.room("vestibule", b, 1, 2, (9, 13), "minecraft:lime_concrete")
        m.zone("exit", 1, b + 1, 9, 2, b + 3, 13)
        for z, hinge, name in ((10, "left", "exit_door_left"), (11, "right", "exit_door_right")):
            self.door(b, 3, z, "east", "sealed", hinge, name)
        self.lamp("exit_lamp", 2, b, 11, "", lit=False)
        m.powered.discard((2, b + 3, 11))
        for x, z in ((6, 8), (10, 8), (6, 14), (10, 14)):
            m.spawns.append([x, b + 1, z, -90.0])
        self.lamp("", 8, b, 11, "weathered_", lit=True)
        self.lamp("lamp_hall_1", 8, b, 5)
        self.lamp("lamp_hall_2", 8, b, 17)
        for z in (4, 5, 6, 7, 15, 16, 17, 18):
            m.set(4, b + 1, z, BENCH)
        self.locker(b, 5, 3, "south")
        self.locker(b, 6, 3, "south")
        self.crate(b, 11, 19, "north")
        self.block(b, 12, 4, "minecraft:stripped_spruce_log", 2)
        self.block(b, 12, 18, "minecraft:stripped_spruce_log", 2)
        self.points(b, (8, 5), (8, 11), (8, 17), (11, 15), (5, 12))

        # --- The corridor: from the hall east to the far stairs, cut in three by fire doors.
        self.opening(b, 13, 10, 45, 12)
        m.zone("room_corridor_lower", 13, b + 1, 10, 45, b + 3, 12)
        m.rooms["corridor_lower"] = (b, 13, 10, 45, 12)
        for x in (27, 35):
            m.fill(x, b + 1, 10, x, b + 1, 12, WALL_LOW)
            m.fill(x, b + 2, 10, x, b + 3, 12, WALL_HIGH)
            self.door(b, x, 11, "east")
        for index, x in enumerate((17, 23, 31, 40), start=1):
            self.lamp(f"lamp_lower_{index}", x, b, 11)
        self.locker(b, 20, 10, "south")
        self.cot(b, 33, 12, "north")
        m.set(38, b + 1, 12, BENCH)
        m.set(39, b + 1, 12, BENCH)
        m.set(30, b + 1, 10, "polnoch:puddle")
        self.points(b, (15, 11), (22, 11), (25, 11), (30, 11), (33, 11), (37, 11), (42, 11), (45, 11))

        # --- North row.
        self.stairwell("stairs_west", 14)

        self.room("cloakroom", b, 21, 26, NORTH)
        self.door(b, 23, 9, "north")
        for x in (21, 22, 23):
            self.locker(b, x, 3, "south")
        self.locker(b, 26, 7, "west")
        self.locker(b, 26, 8, "west")
        self.table(b, 21, 8, "fuse")
        m.set(23, b + 1, 6, BENCH)
        m.set(24, b + 1, 6, BENCH)
        self.box("supply_box", b, 21, 6, "east")
        self.points(b, (24, 4), (22, 7), (25, 7))

        self.room("exam", b, 28, 32, NORTH, TILE)
        self.door(b, 30, 9, "north")
        self.door(b, 27, 5, "east")
        self.cot(b, 28, 7, "east")
        self.box("medicine_cabinet", b, 30, 3, "south", dy=2)
        self.table(b, 32, 3, "fuse")
        self.box("nightstand", b, 32, 8, "west")
        self.block(b, 28, 3, "minecraft:white_wool", 2)
        self.points(b, (30, 5), (31, 7))

        self.room("switchboard", b, 34, 38, NORTH)
        self.door(b, 36, 9, "north")
        m.set(36, b + 1, 3, CABINET)
        m.object("fuse_box", 36, b + 2, 3, bulb("", False))
        m.object("switch", 37, b + 2, 3, "minecraft:lever[face=wall,facing=south,powered=false]")
        self.block(b, 35, 3, CABINET, 2)
        self.niche("switchboard", b, 34, 3)
        self.block(b, 38, 5, CABINET, 2)
        self.block(b, 38, 6, CABINET, 2)
        self.locker(b, 34, 8, "east")
        self.lamp("", 36, b, 6, "oxidized_", lit=True)
        self.points(b, (36, 5), (37, 7))

        self.stairwell("stairs_east", 40)

        # --- South row.
        self.room("registry", b, 14, 19, SOUTH)
        self.door(b, 17, 13, "south")
        # The window to the hall: a counter with a gap above it.
        m.fill(13, b + 2, 16, 13, b + 2, 17, AIR)
        self.table(b, 14, 16, block=DESK)
        self.table(b, 14, 17, block=DESK)
        self.table(b, 16, 19, "fuse", DESK)
        self.block(b, 18, 19, SHELF, 2)
        self.block(b, 19, 19, SHELF, 2)
        self.locker(b, 19, 15, "west")
        self.box("nightstand", b, 14, 19, "north")
        self.points(b, (16, 16), (18, 17))

        self.room("canteen", b, 21, 28, SOUTH)
        self.opening(b, 24, 13, 25, 13, CORRIDOR)
        self.door(b, 29, 16, "east")
        for x, z in ((22, 16), (23, 16), (26, 16), (27, 16), (23, 18), (26, 18)):
            self.table(b, x, z)
        m.slot("fuse", 26, b + 2, 16)
        m.set(24, b + 1, 17, "polnoch:broken_glass")
        m.set(25, b + 1, 15, "polnoch:broken_glass")
        self.crate(b, 28, 19, "north")
        self.box("supply_box", b, 21, 19, "north")
        self.points(b, (24, 15), (22, 18), (27, 18), (28, 15))

        self.room("kitchen", b, 30, 34, SOUTH, TILE)
        self.door(b, 32, 13, "south")
        for x in (30, 31, 32):
            self.table(b, x, 19, block=COUNTER)
        m.slot("fuse", 30, b + 2, 19)
        m.set(31, b + 2, 19, "minecraft:cauldron")
        self.locker(b, 34, 15, "west")
        self.crate(b, 34, 18, "west")
        self.box("supply_box", b, 34, 14, "west")
        m.set(31, b + 1, 16, "polnoch:puddle")
        self.points(b, (32, 16), (31, 18))

        self.room("storage", b, 36, 39, SOUTH)
        # Bolted on the storage side: a lock pick opens it from inside only — a way out of the archive (down the ladder),
        # never a way round its card reader (the first playtest of v0.1.0).
        self.door(b, 37, 13, "south", "bolted", name="door_storage")
        self.crate(b, 36, 16, "east")
        self.crate(b, 36, 18, "east")
        self.box("supply_box", b, 39, 14, "west")
        self.box("supply_box", b, 39, 16, "west")
        self.block(b, 36, 14, SHELF, 2)
        self.points(b, (38, 17))

        self.room("showers", b, 41, 45, SOUTH, TILE)
        self.door(b, 43, 13, "south")
        self.block(b, 45, 18, "minecraft:white_concrete", 2)
        self.niche("showers", b, 45, 19)
        self.block(b, 45, 16, "minecraft:white_concrete", 2)
        self.table(b, 41, 14, "fuse")
        self.locker(b, 41, 19, "north")
        m.set(42, b + 1, 16, "polnoch:puddle")
        m.set(44, b + 1, 17, "polnoch:puddle")
        m.set(44, b + 1, 15, "polnoch:puddle")
        self.points(b, (43, 16), (44, 18))

    def upper_floor(self) -> None:
        m = self.m
        b = F2

        self.opening(b, 1, 10, 45, 12)
        m.zone("room_corridor_upper", 1, b + 1, 10, 45, b + 3, 12)
        m.rooms["corridor_upper"] = (b, 1, 10, 45, 12)
        for x in (9, 22, 35):
            m.fill(x, b + 1, 10, x, b + 1, 12, WALL_LOW)
            m.fill(x, b + 2, 10, x, b + 3, 12, WALL_HIGH)
            self.door(b, x, 11, "east")
        for index, x in enumerate((5, 15, 26, 40), start=1):
            self.lamp(f"lamp_upper_{index}", x, b, 11)
        self.cot(b, 6, 10, "south")
        self.locker(b, 26, 12, "north")
        self.locker(b, 44, 10, "south")
        m.set(13, b + 1, 12, BENCH)
        m.set(14, b + 1, 12, BENCH)
        m.set(31, b + 1, 10, "polnoch:broken_glass")
        self.points(b, (2, 11), (7, 11), (11, 11), (17, 11), (20, 11), (24, 11), (29, 11), (33, 11), (37, 11), (42, 11), (45, 11))

        # --- North row: wards 1–3, the dressing room, the pharmacy.
        self.room("ward_1", b, 1, 6, NORTH, WOOD)
        self.door(b, 3, 9, "north")
        self.door(b, 7, 5, "east")
        self.cot(b, 1, 4, "east")
        self.cot(b, 1, 6, "east")
        self.cot(b, 6, 7, "west")
        self.box("nightstand", b, 1, 5, "east")
        self.table(b, 5, 3, "fuse")
        self.lamp("", 3, b, 5, "oxidized_", lit=True)
        self.points(b, (3, 4), (4, 7))

        self.room("ward_2", b, 8, 12, NORTH, WOOD)
        self.door(b, 10, 9, "north")
        self.cot(b, 12, 4, "west")
        self.cot(b, 12, 6, "west")
        self.cot(b, 8, 7, "east")
        self.box("nightstand", b, 12, 5, "west")
        self.table(b, 9, 3, "fuse")
        self.points(b, (10, 4), (10, 7))

        self.room("ward_3", b, 21, 26, NORTH, WOOD)
        self.door(b, 23, 9, "north")
        self.door(b, 27, 5, "east")
        self.cot(b, 21, 4, "east")
        self.cot(b, 21, 6, "east")
        self.cot(b, 26, 7, "west")
        self.box("nightstand", b, 21, 5, "east")
        self.locker(b, 26, 3, "south")
        self.table(b, 24, 3, "fuse")
        self.lamp("", 23, b, 6, "oxidized_", lit=True)
        self.points(b, (23, 5), (24, 7))

        self.room("dressing", b, 28, 32, NORTH, TILE)
        self.door(b, 30, 9, "north")
        self.cot(b, 28, 7, "east")
        self.box("medicine_cabinet", b, 30, 3, "south", dy=2)
        self.box("medicine_cabinet", b, 32, 6, "west", dy=2)
        self.table(b, 32, 3, "fuse")
        self.locker(b, 28, 3, "south")
        self.points(b, (30, 5), (31, 7))

        self.room("pharmacy", b, 34, 38, NORTH)
        self.door(b, 36, 9, "north")
        for z in (3, 4, 5):
            self.block(b, 34, z, SHELF, 2)
        self.box("medicine_cabinet", b, 36, 3, "south", dy=2)
        self.box("medicine_cabinet", b, 38, 5, "west", dy=2)
        self.table(b, 36, 6, block=COUNTER)
        self.table(b, 37, 6, "keycard", COUNTER)
        self.table(b, 34, 7, "fuse")
        self.crate(b, 38, 8, "west")
        self.points(b, (36, 4), (36, 7))

        # --- South row: the operating room, the doctors' room, the nurses' post, the isolation ward, the office, the archive.
        self.room("operating", b, 1, 8, SOUTH, TILE)
        self.door(b, 4, 13, "south", hinge="left")
        self.door(b, 5, 13, "south", hinge="right")
        self.door(b, 9, 17, "east")
        self.block(b, 4, 16, "minecraft:smooth_quartz")
        self.block(b, 5, 16, "minecraft:smooth_quartz")
        self.lamp("lamp_operating_1", 4, b, 16, "")
        self.lamp("lamp_operating_2", 5, b, 16, "")
        self.locker(b, 1, 19, "east")
        self.locker(b, 8, 19, "west")
        self.box("medicine_cabinet", b, 3, 19, "north", dy=2)
        self.block(b, 1, 14, CABINET)
        self.block(b, 8, 14, CABINET)
        m.set(6, b + 1, 18, "polnoch:broken_glass")
        m.set(3, b + 1, 15, "polnoch:puddle")
        self.points(b, (3, 17), (6, 15), (6, 18))

        self.room("doctors", b, 10, 15, SOUTH, WOOD)
        self.door(b, 12, 13, "south")
        self.door(b, 16, 16, "east")
        self.table(b, 12, 19, "keycard", DESK)
        self.table(b, 11, 19, block=DESK)
        self.locker(b, 10, 19, "north")
        self.locker(b, 15, 19, "north")
        self.box("nightstand", b, 15, 14, "west")
        for x in (11, 12, 13):
            for z in (16, 17):
                m.set(x, b + 1, z, "minecraft:red_carpet")
        m.set(10, b + 1, 14, BENCH)
        m.set(10, b + 1, 15, BENCH)
        self.points(b, (12, 16), (14, 18))

        self.room("nurse_post", b, 17, 21, SOUTH)
        self.opening(b, 18, 13, 20, 13, ROOM)
        for x in (18, 19, 20):
            self.table(b, x, 16, block=DESK)
        m.slot("keycard", 19, b + 2, 16)
        m.set(20, b + 2, 16, "minecraft:soul_lantern[hanging=false]")
        self.block(b, 17, 19, SHELF)
        m.slot("fuse", 17, b + 2, 19)
        self.box("medicine_cabinet", b, 21, 18, "west", dy=2)
        self.box("nightstand", b, 21, 15, "west")
        self.points(b, (19, 14), (19, 18))

        self.room("isolation", b, 23, 27, SOUTH, TILE)
        self.door(b, 25, 13, "south", "boarded", name="door_isolation")
        self.cot(b, 23, 16, "east")
        self.cot(b, 27, 18, "west")
        self.box("nightstand", b, 23, 17, "east")
        self.box("medicine_cabinet", b, 27, 15, "west", dy=2)
        self.crate(b, 23, 19, "east")
        self.points(b, (25, 16), (25, 18))

        self.room("office", b, 29, 34, SOUTH, WOOD)
        self.door(b, 31, 13, "south")
        self.table(b, 31, 17, "keycard", DESK)
        self.table(b, 32, 17, block=DESK)
        for x in (29, 30, 31):
            self.block(b, x, 19, SHELF, 2)
        self.locker(b, 34, 14, "west")
        self.box("supply_box", b, 34, 19, "west")
        for x in (30, 31, 32, 33):
            for z in (15, 16):
                m.set(x, b + 1, z, "minecraft:green_carpet")
        self.points(b, (31, 15), (33, 18))

        self.room("archive", b, 36, 45, SOUTH)
        self.door(b, 38, 13, "south", "keycard", name="door_archive")
        for x, rows in ((40, (15, 18)), (42, (14, 17)), (44, (15, 17))):
            for z in range(rows[0], rows[1] + 1):
                self.block(b, x, z, SHELF, 2)
        for x, z in ((36, 19), (41, 19), (43, 19), (45, 14)):
            self.table(b, x, z, "record", CABINET)
        self.locker(b, 36, 14, "east")
        self.locker(b, 45, 19, "west")
        self.box("supply_box", b, 36, 17, "east")
        m.object("alarm_lamp_1", 38, b + 3, 16, "minecraft:redstone_lamp[lit=false]")
        m.object("alarm_lamp_2", 43, b + 3, 16, "minecraft:redstone_lamp[lit=false]")
        m.object("alarm", 41, b + 3, 14, "minecraft:note_block")
        self.points(b, (38, 15), (41, 16), (43, 18), (45, 16), (38, 18))

    def vents_and_ladder(self) -> None:
        m = self.m
        # Ducts behind the rooms: one block high, a player crawls, an enemy does not fit.
        self.vent("duct_lower_north", F1, 22, 37, 1, [25, 31, 37])
        self.vent("duct_lower_south", F1, 22, 43, 21, [22, 33, 42])
        self.vent("duct_upper_west", F2, 2, 11, 1, [2, 11])
        self.vent("duct_upper_north", F2, 22, 37, 1, [23, 31, 37])
        self.vent("duct_upper_south", F2, 13, 33, 21, [14, 19, 24, 33])
        # The service ladder between the archive and the storage under it: with the record in hand, the short way down.
        for y in range(1, 6):
            m.set(39, y, 19, "minecraft:ladder[facing=north]")
        m.forbidden["ladder"] = [39, 1, 19, 39, 7, 19]

    def enemies(self) -> None:
        m = self.m

        def route(name: str, *points: tuple[int, int, int]) -> None:
            m.routes[name] = [[x, base + 1, z] for base, x, z in points]

        # One orderly a floor comes first; the third walks both floors by the stairs, the fourth the west end.
        route("ground", (F1, 44, 11), (F1, 36, 6), (F1, 30, 6), (F1, 24, 5), (F1, 23, 11), (F1, 25, 17), (F1, 32, 16), (F1, 32, 11),
              (F1, 16, 11), (F1, 9, 11))
        route("upper", (F2, 44, 11), (F2, 36, 5), (F2, 30, 11), (F2, 19, 15), (F2, 12, 16), (F2, 6, 16), (F2, 3, 11), (F2, 3, 5),
              (F2, 10, 5), (F2, 10, 11), (F2, 24, 11))
        route("stairs", (F2, 42, 7), (F1, 42, 7), (F1, 38, 11), (F1, 21, 11), (F1, 16, 7), (F2, 16, 7), (F2, 20, 11), (F2, 38, 11))
        route("west", (F2, 24, 5), (F2, 30, 5), (F2, 30, 11), (F2, 16, 7), (F1, 16, 7), (F1, 9, 6), (F1, 9, 16), (F1, 17, 16),
              (F1, 17, 11), (F1, 16, 7), (F2, 16, 7), (F2, 12, 11))

    def traps(self) -> None:
        # Where a tripwire may hang: across the corridors and just inside doorways. A round picks some by its seed.
        for x in (21, 29, 37):
            self.tripwire(F1, x, 10, x, 12)
        for x, z in ((23, 8), (30, 8), (36, 8)):
            self.tripwire(F1, x, z, x, z)
        self.tripwire(F1, 24, 14, 25, 14)
        for x, z in ((17, 14), (32, 14), (43, 14)):
            self.tripwire(F1, x, z, x, z)
        for x in (16, 28, 38):
            self.tripwire(F2, x, 10, x, 12)
        for x, z in ((3, 8), (10, 8), (23, 8), (30, 8), (36, 8)):
            self.tripwire(F2, x, z, x, z)
        self.tripwire(F2, 4, 14, 5, 14)
        for x, z in ((12, 14), (31, 14)):
            self.tripwire(F2, x, z, x, z)


def build_white_wing() -> MapPlan:
    return WhiteWing().build()


# --- The game's rules, repeated -----------------------------------------------------------------------------

# Every lock a player gets through sooner or later (the script, a key card, a lock pick).
ANY_LOCK = {"none", "boarded", "keycard", "sealed", "locked", "bolted"}
MAX_STEP = 0.6
MAX_DROP = 3
# The deepest drop a map leaves open to those who walk it (the rules allow MAX_DROP; see validate).
MAX_WALK_DROP = 1.5
NEIGHBOURS = [(1, 0), (-1, 0), (0, 1), (0, -1), (1, 1), (1, -1), (-1, 1), (-1, -1)]


class Walker:
    """dev.polnoch.enemy.EnemyPaths over a plan. `doors`: which locks let the walker through."""

    def __init__(self, plan: MapPlan, doors: set[str]) -> None:
        self.plan = plan
        self.doors = doors
        self.heights: dict[tuple[int, int, int], float | None] = {}

    def passes(self, pos: tuple[int, int, int], feet: bool) -> bool:
        x, y, z = pos
        if not self.plan.inside(x, y, z):
            return False
        state = self.plan.get(x, y, z)
        what = kind(state)
        if what == "none":
            return True
        if what == "door":
            props = split(state)[2]
            return props.get("open") == "true" or props.get("lock", "none") in self.doors
        if isinstance(what, float):
            return feet and what <= MAX_STEP
        return False

    def height(self, pos: tuple[int, int, int]) -> float | None:
        if pos not in self.heights:
            self.heights[pos] = self.compute(pos)
        return self.heights[pos]

    def compute(self, pos: tuple[int, int, int]) -> float | None:
        x, y, z = pos
        plan = self.plan
        if not plan.inside(x, y, z) or self.forbidden(pos):
            return None
        if not self.passes(pos, True) or not self.passes((x, y + 1, z), False):
            return None
        what = kind(plan.get(x, y, z))
        if isinstance(what, float):
            if what > 0.05 and not self.passes((x, y + 2, z), False):
                return None
            return y + what
        below = kind(plan.get(x, y - 1, z)) if y > 0 else "none"
        if below != "full":
            return None
        return float(y)

    def forbidden(self, pos: tuple[int, int, int]) -> bool:
        x, y, z = pos
        return any(box[0] <= x <= box[3] and box[1] <= y <= box[4] and box[2] <= z <= box[5] for box in self.plan.forbidden.values())

    def clear(self, pos: tuple[int, int, int]) -> bool:
        x, y, z = pos
        state = self.plan.get(x, y, z)
        open_feet = self.passes(pos, True) and kind(state) != "door"
        head = self.plan.get(x, y + 1, z)
        open_head = self.passes((x, y + 1, z), False) and kind(head) != "door"
        return open_feet and open_head and self.height(pos) is not None

    def step(self, cell: tuple[int, int, int], dx: int, dz: int) -> tuple[int, int, int] | None:
        x, y, z = cell
        here = self.height(cell)
        same = (x + dx, y, z + dz)
        level = self.height(same)
        # Coming down from a slab, the head needs the block over the next cell's head as well.
        raised = here - y > 0.05
        over_next = (x + dx, y + 2, z + dz)
        if level is not None:
            if level - here > MAX_STEP + 1e-6:
                return None
            if raised and level < here - 1e-6 and not self.passes(over_next, False):
                return None
            # And stepping up onto a slab: the head rises while the body is still in this cell.
            return None if level > here + 1e-6 and level - y > 0.05 and not self.passes((x, y + 2, z), False) else same
        up = (x + dx, y + 1, z + dz)
        upper = self.height(up)
        if upper is not None and upper - here <= MAX_STEP + 1e-6 and self.passes((x, y + 2, z), False):
            return up
        if not self.passes(same, False) or not self.passes((x + dx, y + 1, z + dz), False) or raised and not self.passes(over_next, False):
            return None
        for drop in range(1, MAX_DROP + 1):
            down = (x + dx, y - drop, z + dz)
            if self.height(down) is not None:
                return down
            if not self.passes(down, False):
                return None
        return None

    def reach(self, start: tuple[int, int, int]) -> dict[tuple[int, int, int], int]:
        """Every cell the walker gets to from `start`, with the number of steps."""
        if self.height(start) is None:
            raise ValueError(f"nobody can stand at {start}")
        seen = {start: 0}
        queue = deque([start])
        while queue:
            cell = queue.popleft()
            x, y, z = cell
            for dx, dz in NEIGHBOURS:
                if dx and dz and (not self.clear((x + dx, y, z)) or not self.clear((x, y, z + dz))):
                    continue
                nxt = self.step(cell, dx, dz)
                if nxt is not None and nxt not in seen:
                    seen[nxt] = seen[cell] + 1
                    queue.append(nxt)
        return seen


def flood_light(plan: MapPlan, power: bool) -> dict[tuple[int, int, int], int]:
    """Block light of every cell that is not a whole cube, flooded from the lamps (one less each step)."""
    light: dict[tuple[int, int, int], int] = {}
    queue: deque[tuple[int, int, int]] = deque()
    for pos, state in plan.cells.items():
        namespace, path, props = split(state)
        level = 0
        if namespace == "minecraft" and path in LIGHT:
            if path in ALWAYS_LIT or props.get("lit") == "true" or (power and pos in plan.powered):
                level = LIGHT[path]
        if level:
            light[pos] = level
            queue.append(pos)
    while queue:
        pos = queue.popleft()
        level = light[pos] - 1
        if level <= 0:
            continue
        x, y, z = pos
        for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
            nxt = (x + dx, y + dy, z + dz)
            if not plan.inside(*nxt) or kind(plan.get(*nxt)) == "full":
                continue
            if light.get(nxt, 0) < level:
                light[nxt] = level
                queue.append(nxt)
    return light


def hiding_spots(plan: MapPlan) -> list[tuple[str, tuple[int, int, int], tuple[int, int, int]]]:
    """(kind, spot, where an enemy stands to look into it), as dev.polnoch.enemy.Enemies finds them."""
    spots = []
    for (x, y, z), state in sorted(plan.cells.items()):
        namespace, path, props = split(state)
        if namespace == "polnoch" and path in HIDING and props.get("half", "lower") == "lower":
            dx, dz = DIRS[props["facing"]]
            spots.append((path, (x, y, z), (x + dx, y, z + dz)))
    for name, box in plan.zones.items():
        if name.startswith("niche"):
            spots.append(("niche", (box[0], box[1], box[2]), None))
    return spots


def validate(plan: MapPlan) -> list[str]:
    problems: list[str] = []
    start = tuple(plan.spawns[0][:3])
    enemy = Walker(plan, {"none", "boarded"}).reach(start)
    anyone = Walker(plan, ANY_LOCK).reach(start)
    calm = Walker(plan, {"none"}).reach(start)

    def near(cells: dict, pos: tuple[int, int, int], reach: float = 3.2) -> bool:
        x, y, z = pos
        return any(abs(cx - x) <= 3 and abs(cz - z) <= 3 and -2 <= y - cy <= 2 and ((cx - x) ** 2 + (cz - z) ** 2 + (cy + 1.6 - y - 0.5) ** 2) ** 0.5 <= reach
                   for (cx, cy, cz) in cells)

    for spawn in plan.spawns:
        if tuple(spawn[:3]) not in calm:
            problems.append(f"spawn {spawn[:3]} is cut off")
    for name, points in plan.routes.items():
        for point in points:
            if tuple(point) not in calm:
                problems.append(f"route {name}: nobody walks to {point} through plain doors")
    # A patrol is a round trip: every point must be reached from the one before it (the way down a floor is not the way
    # up), through doors an enemy opens.
    patrol = Walker(plan, {"none"})
    for name, points in plan.routes.items():
        for index, point in enumerate(points):
            after = tuple(points[(index + 1) % len(points)])
            if tuple(point) in calm and after not in patrol.reach(tuple(point)):
                problems.append(f"route {name}: no way from {point} to {list(after)}")
    # Nobody drops more than a step and a half: an enemy takes any drop the rules allow for a short cut, and a body
    # jumping down a stairwell is not what a patrol looks like.
    for cell in calm:
        for dx, dz in NEIGHBOURS[:4]:
            landing = patrol.step(cell, dx, dz)
            if landing is not None and patrol.height(cell) - patrol.height(landing) > MAX_WALK_DROP + 1e-6:
                problems.append(f"a drop of {patrol.height(cell) - patrol.height(landing):.1f} from {list(cell)} to {list(landing)}: put a railing there")
    for point in plan.search_points:
        if tuple(point) not in anyone:
            problems.append(f"search point {point} cannot be reached")
    for group, slots in plan.slots.items():
        for slot in slots:
            x, y, z = slot
            if kind(plan.get(x, y, z)) != "none":
                problems.append(f"slot {group} {slot} is not empty")
            if kind(plan.get(x, y - 1, z)) != "full":
                problems.append(f"slot {group} {slot} has nothing under it")
            if not near(anyone, (x, y, z)):
                problems.append(f"slot {group} {slot} is out of reach")
    for name, entry in plan.objects.items():
        if not near(anyone, tuple(entry["pos"]), 4.5):
            problems.append(f"object {name} at {entry['pos']} is out of reach")
    for what, spot, stand in hiding_spots(plan):
        if what == "niche":
            if spot not in anyone:
                problems.append(f"niche at {spot}: nobody gets in")
            continue
        if stand not in anyone:
            problems.append(f"{what} at {spot}: no enemy can stand in front of it at {stand}")
    for (x, y, z), state in plan.cells.items():
        namespace, path, props = split(state)
        if namespace == "polnoch" and path in CONTAINERS:
            dx, dz = DIRS[props["facing"]]
            if not near(anyone, (x, y, z), 3.5):
                problems.append(f"{path} at {x} {y} {z} is out of reach")
            if kind(plan.get(x + dx, y, z + dz)) != "none":
                problems.append(f"{path} at {x} {y} {z} faces a block")
        if namespace == "polnoch" and path == "door" and props["half"] == "lower":
            along = (1, 0) if props["facing"] in ("north", "south") else (0, 1)
            for side in (-1, 1):
                front = (x + along[1] * side, y, z + along[0] * side)
                if Walker(plan, ANY_LOCK).height(front) is None:
                    problems.append(f"door at {x} {y} {z}: nobody can stand at {front}")
    for line in plan.tripwires:
        for cell in line:
            if tuple(cell) not in calm:
                problems.append(f"tripwire cell {cell} is not on anyone's way")
            if plan.get(*cell) != AIR:
                problems.append(f"tripwire cell {cell} is taken by {plan.get(*cell)}")
    zone = plan.zones.get("exit")
    if not zone or not any(zone[0] <= x <= zone[3] and zone[2] <= z <= zone[5] and y == zone[1] for (x, y, z) in anyone):
        problems.append("the exit zone cannot be reached")
    if any(zone[0] <= x <= zone[3] and zone[1] <= y <= zone[4] and zone[2] <= z <= zone[5] for (x, y, z) in calm):
        problems.append("the exit zone is open before the script opens it")

    # Dark niches must be dark with the power on as well, and closed on three sides.
    for power in (False, True):
        light = flood_light(plan, power)
        for name, box in plan.zones.items():
            if name.startswith("niche"):
                level = max(light.get((box[0], box[1], box[2]), 0), light.get((box[0], box[1] + 1, box[2]), 0))
                if level > 4:
                    problems.append(f"{name} is lit ({level}) with the power {'on' if power else 'off'}")
    for name, box in plan.zones.items():
        if name.startswith("niche"):
            for dy in (0, 1):
                walls = sum(1 for dx, dz in DIRS.values() if kind(plan.get(box[0] + dx, box[1] + dy, box[2] + dz)) == "full")
                if walls < 3:
                    problems.append(f"{name} has {walls} walls at height {dy}")

    # Vents: a body two blocks high must not fit, a crawling player must.
    for x, y, z in plan.vents:
        if kind(plan.get(x, y + 1, z)) != "full" or kind(plan.get(x, y, z)) != "none":
            problems.append(f"vent hole {x} {y} {z} is not one block high")
    for name, box in plan.forbidden.items():
        if name.startswith("duct") and any(box[0] <= x <= box[3] and y == box[1] and box[2] <= z <= box[5] for (x, y, z) in enemy):
            problems.append(f"an enemy can walk into {name}")

    counts = stats(plan)
    if counts["rooms"] < 24:
        problems.append(f"only {counts['rooms']} rooms")
    if counts["hiding_spots"] <= 30:
        problems.append(f"only {counts['hiding_spots']} hiding spots")
    if counts["floors"] < 2 or counts["vent_holes"] < 4:
        problems.append("the map needs two floors and vents")
    return problems


def stats(plan: MapPlan) -> dict[str, int]:
    spots = hiding_spots(plan)
    containers = sum(1 for state in plan.cells.values() if split(state)[0] == "polnoch" and split(state)[1] in CONTAINERS)
    return {
        "rooms": len(plan.rooms),
        "floors": len({room[0] for room in plan.rooms.values()}),
        "hiding_spots": len(spots),
        "lockers": sum(1 for spot in spots if spot[0] == "locker"),
        "crates": sum(1 for spot in spots if spot[0] == "crate"),
        "cots": sum(1 for spot in spots if spot[0] == "cot"),
        "niches": sum(1 for spot in spots if spot[0] == "niche"),
        "containers": containers,
        "vent_holes": len(plan.vents),
        "doors": sum(1 for state in plan.cells.values() if split(state)[1] == "door" and "half=lower" in state),
        "tripwire_places": len(plan.tripwires),
        "search_points": len(plan.search_points),
        "blocks": len(plan.cells),
    }


# --- The file the game reads ---------------------------------------------------------------------------------

def encode(plan: MapPlan) -> dict:
    palette = [AIR]
    index = {AIR: 0}
    runs: list[str] = []
    previous = None
    count = 0

    def flush() -> None:
        if previous is not None:
            runs.append(str(previous) if count == 1 else f"{previous}*{count}")

    for y in range(plan.sy):
        for z in range(plan.sz):
            for x in range(plan.sx):
                state = plan.get(x, y, z)
                if state not in index:
                    index[state] = len(palette)
                    palette.append(state)
                value = index[state]
                if value == previous:
                    count += 1
                else:
                    flush()
                    previous, count = value, 1
    flush()
    return {
        "id": plan.id,
        "size": [plan.sx, plan.sy, plan.sz],
        "palette": palette,
        "blocks": " ".join(runs),
        "spawns": plan.spawns,
        "objects": list(plan.objects.values()),
        "slots": plan.slots,
        "zones": plan.zones,
        "routes": plan.routes,
        "search_points": plan.search_points,
        "forbidden": plan.forbidden,
        "tripwires": plan.tripwires,
    }


def dump(data: dict) -> str:
    lines = ["{"]
    keys = list(data)
    for position, key in enumerate(keys):
        value = data[key]
        comma = "," if position < len(keys) - 1 else ""
        if key == "palette":
            lines.append(f'\t"{key}": [')
            lines.extend(f"\t\t{json.dumps(entry)}{',' if i < len(value) - 1 else ''}" for i, entry in enumerate(value))
            lines.append(f"\t]{comma}")
        elif isinstance(value, dict) and key != "id":
            lines.append(f'\t"{key}": {{')
            names = list(value)
            lines.extend(f"\t\t{json.dumps(name)}: {json.dumps(value[name])}{',' if i < len(names) - 1 else ''}" for i, name in enumerate(names))
            lines.append(f"\t}}{comma}")
        elif key in ("objects", "tripwires", "spawns"):
            lines.append(f'\t"{key}": [')
            lines.extend(f"\t\t{json.dumps(entry, ensure_ascii=False)}{',' if i < len(value) - 1 else ''}" for i, entry in enumerate(value))
            lines.append(f"\t]{comma}")
        else:
            lines.append(f'\t"{key}": {json.dumps(value, ensure_ascii=False)}{comma}')
    lines.append("}")
    return "\n".join(lines) + "\n"


# --- Previews --------------------------------------------------------------------------------------------------

def preview(plan: MapPlan, base: int, power: bool, path: Path) -> None:
    from PIL import Image, ImageDraw

    scale = 20
    image = Image.new("RGB", (plan.sx * scale, plan.sz * scale), (10, 10, 12))
    draw = ImageDraw.Draw(image)
    light = flood_light(plan, power)
    feet = base + 1
    for z in range(plan.sz):
        for x in range(plan.sx):
            state = plan.get(x, feet, z)
            head = plan.get(x, feet + 1, z)
            namespace, name, props = split(state)
            what = kind(state)
            box = (x * scale, z * scale, x * scale + scale - 1, z * scale + scale - 1)
            level = max(light.get((x, feet, z), 0), light.get((x, feet + 1, z), 0))
            shade = 60 + level * 12
            label = ""
            if what == "full":
                color = (38, 44, 48) if kind(head) == "full" else (96, 78, 52)
                label = "" if kind(head) == "full" else "▪"
            elif what == "door":
                lock = props.get("lock", "none")
                color = {"none": (150, 110, 60), "keycard": (60, 110, 200), "sealed": (60, 180, 80), "locked": (200, 170, 40), "bolted": (230, 130, 30), "boarded": (140, 60, 40)}[lock]
                label = "D"
            elif namespace == "polnoch" and name in HIDING:
                color = (40, 130, 150)
                label = {"locker": "L", "crate": "C", "cot": "B"}[name]
            elif namespace == "polnoch" and name in CONTAINERS:
                color = (150, 120, 40)
                label = "$"
            elif name == "ladder":
                color = (120, 90, 40)
                label = "#"
            elif what == "none" or isinstance(what, float):
                solid_above = kind(head) == "full"
                color = (shade // 3, shade // 3, shade // 2) if solid_above else (shade, shade, int(shade * 0.85))
                if name in ("broken_glass", "puddle"):
                    label = "~"
                if isinstance(what, float) and what >= 0.5:
                    label = "="
                if solid_above:
                    label = "v"
            else:
                color = (90, 90, 90)
                label = "·"
            if kind(plan.get(x, base, z)) == "none" and what == "none":
                color = (0, 0, 0)
                label = "x"
            draw.rectangle(box, fill=color)
            if label:
                draw.text((x * scale + 6, z * scale + 4), label, fill=(240, 240, 240))
            lamp = plan.get(x, base + 3, z)
            if split(lamp)[1] in LIGHT:
                on = light_of(lamp, False) or (power and (x, base + 3, z) in plan.powered)
                draw.ellipse((x * scale + 6, z * scale + 6, x * scale + 13, z * scale + 13), fill=(255, 230, 90) if on else (110, 100, 60))
    for group, slots in plan.slots.items():
        for x, y, z in slots:
            if base < y <= base + 3:
                draw.text((x * scale + 11, z * scale + 9), group[0].upper(), fill={"fuse": (255, 120, 60), "keycard": (90, 170, 255)}.get(group, (120, 255, 120)))
    for x, y, z in plan.search_points:
        if y == feet:
            draw.rectangle((x * scale + 9, z * scale + 9, x * scale + 11, z * scale + 11), fill=(255, 0, 255))
    colors = [(255, 80, 80), (80, 255, 120), (255, 200, 60), (120, 160, 255)]
    for number, (name, points) in enumerate(plan.routes.items()):
        mine = [(x * scale + 10 + number * 2 - 3, z * scale + 10 + number * 2 - 3) for x, y, z in points if y == feet]
        for a, b in zip(mine, mine[1:]):
            draw.line((a, b), fill=colors[number % 4], width=1)
        for index, point in enumerate(mine):
            draw.ellipse((point[0] - 3, point[1] - 3, point[0] + 3, point[1] + 3), outline=colors[number % 4])
    for line in plan.tripwires:
        for x, y, z in line:
            if y == feet:
                draw.line((x * scale + 2, z * scale + 17, x * scale + 17, z * scale + 17), fill=(255, 60, 60), width=2)
    for x, y, z, _ in plan.spawns:
        if y == feet:
            draw.text((x * scale + 6, z * scale + 4), "S", fill=(60, 255, 60))
    for name, (room_base, x1, z1, x2, z2) in plan.rooms.items():
        if room_base == base:
            draw.text((x1 * scale + 2, z1 * scale - 9 if "corridor" in name else z2 * scale + 8), name, fill=(255, 255, 255))
    for x in range(0, plan.sx, 5):
        draw.text((x * scale + 2, 2), str(x), fill=(255, 255, 0))
    for z in range(0, plan.sz, 5):
        draw.text((2, z * scale + 2), str(z), fill=(255, 255, 0))
    path.parent.mkdir(parents=True, exist_ok=True)
    image.save(path)


# --- Entry point -------------------------------------------------------------------------------------------------

PLANS = {"white_wing": build_white_wing}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--check", action="store_true", help="only compare the committed files with the generator")
    parser.add_argument("--preview-only", action="store_true")
    args = parser.parse_args()
    failures = 0

    for name, builder in PLANS.items():
        plan = builder()
        problems = validate(plan)
        for problem in problems:
            annotate("error", f"map {name}: {problem}", "tools/gen_maps.py")
        failures += len(problems)
        text = dump(encode(plan))
        target = MAPS / f"{name}.json"
        relative = str(target.relative_to(ROOT))

        if args.check:
            if not target.exists():
                annotate("error", "map file is missing; run python tools/gen_maps.py", relative)
                failures += 1
            elif json.loads(target.read_text(encoding="utf-8")) != json.loads(text):
                annotate("error", "map file differs from tools/gen_maps.py output; run the generator and commit the result", relative)
                failures += 1
        elif not args.preview_only:
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(text, encoding="utf-8")
            print(f"wrote {relative}")

        try:
            for label, base in (("lower", F1), ("upper", F2)):
                for power in (False, True):
                    preview(plan, base, power, BUILD / "previews" / f"map_{name}_{label}_{'power' if power else 'dark'}.png")
        except ImportError:
            print("Pillow is not installed: no previews")

        print(f"map {name}: " + ", ".join(f"{key} {value}" for key, value in stats(plan).items()))

    if failures == 0:
        print(f"all {len(PLANS)} map(s) pass their checks")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
