"""«Корпус «Белый» — малое крыло» (polnoch:white_wing, stage 6): a small hospital wing of two floors, the first map made
by code. The plan is build_white_wing(); the game reads the file tools/gen_maps.py writes from it."""

from __future__ import annotations

from maplib import (AIR, BENCH, CABINET, CORRIDOR, COUNTER, DESK, GRATE, ROOM, SHELF, SLAB, STEP, STEP_SLAB, TABLE, TILE, WALL_HIGH,
                    WALL_LOW, WOOD, MapPlan, bulb, door_state, kind)

F1 = 0
F2 = 4
# Rows of the plan (z): outer wall 0, duct 1, wall 2, north rooms 3..8, wall 9, corridor 10..12, wall 13, south rooms
# 14..19, wall 20, duct 21, outer wall 22.
NORTH = (3, 8)
SOUTH = (14, 19)
CORRIDOR_Z = (10, 12)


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
