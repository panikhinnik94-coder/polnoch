"""«Полигон-0» (polnoch:polygon_0): the test map of stages 1–5, until stage 12 built by the mod's own code
(dev.polnoch.map.PolygonZero). Stage 12 moved it to a map package like every other map; this plan builds exactly what
the code built, block for block (a server test compared the two in CI before the code was removed: run 48032671348).

A low concrete block of the Institute with a corridor and eight rooms; every kind of objective object is here, and
everything the body can do:

     z  x→  1........10 12.......21 23.......32 34.......43
     1      Spawn room   Storage     Switchboard Radio room
            (4 spawns)   (fuse slots,(fuse box,  (zone "radio")
                         crates with switch,
                         a ladder)   shock panel)
    13      ── wall ── doors to every room (the radio room's is boarded up) ──
    14-16   corridor; at x=24 a barricade to vault over (z 14–15) and a duct to crawl under (z 16)
    17      ── wall ── card-reader door to the control room, open way and door to the bay, sealed double door
    18      Control      Loading bay (crate, zone "dock")    Exit hall
    29      (4 buttons, note)                                (zone "exit")

It has no rooms (zones room_*): enemies find their way and noises spread over its blocks, as since stage 4. The
coordinates the server tests use are constants of PolygonZero (LOCKER_X, CRATE_X, ...): keep them in step.
"""

from __future__ import annotations

from maplib import AIR, MapPlan

SIZE_X, SIZE_Y, SIZE_Z = 45, 6, 31
BARRIER_X = 24
LOCKER_X, LOCKER_Z = 6, 1
CRATE_X, CRATE_Z = 15, 11
COT_X, COT_Z = 3, 11
NICHE_X, NICHE_Z = 32, 29
GLASS_X, PUDDLE_X, GRATE_X = 30, 32, 34
SIDE_DOOR_Z = 22
STRONGBOX_X, STRONGBOX_Z = 22, 18

FLOOR = "minecraft:polished_andesite"
CORRIDOR_FLOOR = "minecraft:gray_concrete"
CEILING = "minecraft:smooth_stone"
WALL_LOW = "minecraft:cyan_terracotta"
WALL_HIGH = "minecraft:white_terracotta"
SHELF = "minecraft:spruce_planks"
LANTERN = "minecraft:lantern[hanging=true]"


def door(facing: str, half: str, lock: str, hinge: str = "left") -> str:
    return f"polnoch:door[facing={facing},half={half},hinge={hinge},open=false,powered=false,ajar=false,lock={lock}]"


def container(name: str, facing: str) -> str:
    return f"polnoch:{name}[facing={facing},open=false]"


class PolygonZero:
    def __init__(self) -> None:
        m = MapPlan("polnoch:polygon_0", SIZE_X, SIZE_Y, SIZE_Z)
        m.floors = [("ground", 0)]
        m.height = 4
        # A test map: no rooms, no zones to chain; the counts of the roadmap and the distance of the patrols from the
        # spawns are the playable maps' business (its west patrol passes the spawn room on purpose).
        m.minimum = {}
        m.start_distance = 0.0
        self.m = m

    def build(self) -> MapPlan:
        m = self.m
        max_x, max_z = SIZE_X - 1, SIZE_Z - 1
        m.fill(0, 0, 0, max_x, 0, max_z, FLOOR)
        m.fill(0, 5, 0, max_x, 5, max_z, CEILING)
        m.fill(1, 0, 14, max_x - 1, 0, 16, CORRIDOR_FLOOR)
        # Outer walls, corridor walls and room partitions.
        self.wall(0, 0, max_x, 0)
        self.wall(0, max_z, max_x, max_z)
        self.wall(0, 0, 0, max_z)
        self.wall(max_x, 0, max_x, max_z)
        self.wall(1, 13, max_x - 1, 13)
        self.wall(1, 17, max_x - 1, 17)
        for x in (11, 22, 33):
            self.wall(x, 1, x, 12)
        self.wall(11, 18, 11, 29)
        self.wall(33, 18, 33, 29)
        # Openings from the corridor into the rooms (3 blocks high).
        for x in (5, 16, 27, 38):
            m.fill(x, 1, 13, x + 1, 3, 13, AIR)
        for x in (5, 16, 27):
            m.fill(x, 1, 17, x + 1, 3, 17, AIR)
        self.lights()
        self.spawn_room()
        self.storage()
        self.switchboard()
        self.radio_room()
        self.control_room()
        self.loading_bay()
        self.exit_hall()
        self.doors()
        self.barrier()
        self.stealth()
        self.gear()
        self.enemy_hints()
        return m

    def wall(self, x1: int, z1: int, x2: int, z2: int) -> None:
        """A wall from (x1, z1) to (x2, z2): painted lower half, white upper half."""
        self.m.fill(x1, 1, z1, x2, 2, z2, WALL_LOW)
        self.m.fill(x1, 3, z1, x2, 4, z2, WALL_HIGH)

    def doors(self) -> None:
        """Plain doors to the spawn room, the storage, the switchboard and the bay; boarded radio room; card reader."""
        self.door("door_spawn", 5, 13, "south", "none")
        self.door("door_storage", 16, 13, "south", "none")
        self.door("door_switchboard", 27, 13, "south", "none")
        self.door("door_radio", 38, 13, "south", "boarded")
        self.door("door_control", 5, 17, "south", "keycard")
        self.door("door_bay", 27, 17, "south", "none")

    def door(self, name: str, x: int, z: int, facing: str, lock: str) -> None:
        """A single door at the left of a two-block opening; the right block becomes wall again."""
        m = self.m
        m.object(name, x, 1, z, door(facing, "lower", lock))
        m.set(x, 2, z, door(facing, "upper", lock))
        m.set(x, 3, z, WALL_HIGH)
        m.fill(x + 1, 1, z, x + 1, 2, z, WALL_LOW)
        m.set(x + 1, 3, z, WALL_HIGH)

    def barrier(self) -> None:
        """A barricade 1.5 blocks high to vault over and a duct one block high to crawl under, across the corridor."""
        m = self.m
        m.fill(BARRIER_X, 1, 14, BARRIER_X, 1, 15, "minecraft:polished_andesite")
        m.fill(BARRIER_X, 2, 14, BARRIER_X, 2, 15, "minecraft:smooth_stone_slab[type=bottom]")
        m.fill(BARRIER_X, 2, 16, BARRIER_X, 4, 16, "minecraft:gray_concrete")
        m.zone("barrier", BARRIER_X - 1, 1, 14, BARRIER_X + 1, 4, 16)

    def stealth(self) -> None:
        """Lockers, a crate, beds, a dark niche and loud floors (stage 3)."""
        m = self.m
        for x in (LOCKER_X, LOCKER_X + 1):
            m.set(x, 1, LOCKER_Z, "polnoch:locker[facing=south,half=lower,hinge=left,open=false,powered=false]")
            m.set(x, 2, LOCKER_Z, "polnoch:locker[facing=south,half=upper,hinge=left,open=false,powered=false]")
        m.set(CRATE_X, 1, CRATE_Z, "polnoch:crate[facing=north,open=false]")
        for x in (COT_X, COT_X + 1):
            m.set(x, 1, COT_Z, "polnoch:cot[facing=north]")
        # The niche: the corner of the bay behind a pillar, far from any lamp.
        m.fill(NICHE_X - 1, 1, NICHE_Z, NICHE_X - 1, 3, NICHE_Z, WALL_LOW)
        m.zone("niche", NICHE_X, 1, NICHE_Z, NICHE_X, 2, NICHE_Z)
        # Loud floors on the way to the exit.
        m.fill(GLASS_X, 1, 14, GLASS_X, 1, 16, "polnoch:broken_glass")
        m.fill(PUDDLE_X, 1, 14, PUDDLE_X, 1, 16, "polnoch:puddle")
        m.fill(GRATE_X, 0, 14, GRATE_X + 1, 0, 16, "polnoch:floor_grate")
        m.fill(4, 1, 7, 7, 1, 7, "minecraft:red_carpet")

    def enemy_hints(self) -> None:
        """Two patrol routes, search points in every room and along the corridor, the duct forbidden (stage 4)."""
        m = self.m
        m.routes["west"] = [[20, 1, 15], [16, 1, 6], [8, 1, 15], [16, 1, 22]]
        m.routes["east"] = [[40, 1, 15], [28, 1, 7], [30, 1, 15], [27, 1, 23]]
        m.search_points.extend([
            # Spawn room, storage, switchboard, radio room.
            [5, 1, 5], [9, 1, 10], [2, 1, 11], [14, 1, 5], [19, 1, 6], [17, 1, 11], [25, 1, 6], [30, 1, 10], [39, 1, 6],
            # Corridor.
            [3, 1, 15], [12, 1, 15], [21, 1, 15], [27, 1, 15], [36, 1, 15], [42, 1, 15],
            # Control room, loading bay, exit hall.
            [5, 1, 24], [14, 1, 20], [21, 1, 27], [28, 1, 22], [31, 1, 27], [26, 1, 28], [38, 1, 23]])
        m.forbidden["duct"] = [BARRIER_X, 1, 16, BARRIER_X, 1, 16]

    def gear(self) -> None:
        """Containers, the bolted side door of the control room and the gas pipe of the radio room (stage 5)."""
        m = self.m
        m.set(13, 1, 6, container("supply_box", "east"))
        m.set(20, 1, 5, container("supply_box", "west"))
        m.set(25, 1, 18, container("supply_box", "south"))
        m.set(5, 1, COT_Z, container("nightstand", "north"))
        m.set(10, 1, 19, container("nightstand", "west"))
        m.set(3, 2, 1, container("medicine_cabinet", "south"))
        m.set(STRONGBOX_X, 1, STRONGBOX_Z, container("strongbox", "south"))
        m.object("door_side", 11, 1, SIDE_DOOR_Z, door("west", "lower", "bolted"))
        m.set(11, 2, SIDE_DOOR_Z, door("west", "upper", "bolted"))
        # A broken pipe on the radio room's ceiling: the gas comes from here.
        m.set(40, 4, 6, "minecraft:iron_bars")

    def lights(self) -> None:
        m = self.m
        for x in (3, 10, 17, 24, 31, 38):
            m.set(x, 4, 15, LANTERN)
        # The east half of the loading bay (the dock and the niche) has no lamp of its own: it is dark (stage 3).
        for x, z in ((5, 6), (16, 6), (27, 6), (38, 6), (5, 23), (17, 23)):
            m.set(x, 4, z, LANTERN)
        # The exit hall is lit from the ceiling above the way out.
        m.set(38, 5, 27, "minecraft:sea_lantern")
        m.set(39, 5, 27, "minecraft:sea_lantern")

    def spawn_room(self) -> None:
        m = self.m
        m.spawns.extend([[3, 1, 5, 0.0], [8, 1, 5, 0.0], [3, 1, 9, 0.0], [8, 1, 9, 0.0]])
        # Benches along the west wall and a table with a "monitor".
        for z in range(3, 11):
            if z != 7:
                m.set(1, 1, z, "minecraft:spruce_stairs[facing=west]")
        m.set(9, 1, 2, "minecraft:spruce_planks")
        m.set(9, 2, 2, "minecraft:observer[facing=south]")

    def storage(self) -> None:
        m = self.m
        m.zone("storage", 12, 1, 1, 21, 4, 12)
        # Two shelf rows; the fuse slots are on top of them.
        m.fill(13, 1, 2, 20, 1, 2, SHELF)
        m.fill(13, 1, 9, 20, 1, 9, SHELF)
        m.fill(13, 3, 1, 20, 3, 1, "minecraft:spruce_slab[type=top]")
        for x, y, z in ((13, 2, 2), (16, 2, 2), (19, 2, 2), (14, 2, 9), (17, 2, 9), (20, 2, 9)):
            m.slot("fuse", x, y, z)
        # Boxes on the floor.
        m.set(12, 1, 12, "minecraft:spruce_log")
        m.set(12, 1, 11, "minecraft:spruce_log")
        m.set(12, 2, 12, "minecraft:spruce_log")
        # Crates stacked two high in the south-east corner, a ladder up their west side; a fuse and a key card may lie on top.
        m.fill(19, 1, 11, 21, 2, 12, "minecraft:barrel[facing=up]")
        m.set(18, 1, 12, "minecraft:ladder[facing=west]")
        m.set(18, 2, 12, "minecraft:ladder[facing=west]")
        m.slot("fuse", 20, 3, 11)
        m.slot("keycard", 21, 3, 12)

    def switchboard(self) -> None:
        m = self.m
        # Fuse box on the north wall and the main switch next to it (waxed copper: it must not change by itself).
        m.object("fuse_box", 26, 2, 1, "minecraft:waxed_copper_bulb[lit=false]")
        m.object("switch", 29, 2, 1, "minecraft:lever[face=wall,facing=south,powered=false]")
        # Cabinets along the wall.
        m.fill(23, 1, 1, 24, 3, 1, "minecraft:iron_block")
        m.fill(31, 1, 1, 32, 3, 1, "minecraft:iron_block")
        m.set(27, 1, 1, "minecraft:iron_bars")
        # Work table with a fuse slot and a key card slot.
        m.set(24, 1, 10, SHELF)
        m.set(25, 1, 10, SHELF)
        m.slot("fuse", 24, 2, 10)
        m.slot("keycard", 25, 2, 10)
        # A broken panel with bare wires on the east wall: touching it gives a shock (the trial's script).
        m.set(32, 3, 6, "minecraft:red_concrete")
        m.object("shock_panel", 32, 2, 6, "minecraft:observer[facing=west]", "trial.polnoch.polygon_0.object.shock_panel")

    def radio_room(self) -> None:
        m = self.m
        m.zone("radio", 36, 1, 4, 41, 4, 9)
        m.fill(36, 0, 4, 41, 0, 9, "minecraft:orange_concrete")
        # Radio desk with "equipment".
        m.fill(37, 1, 1, 41, 1, 1, SHELF)
        m.set(37, 2, 1, "minecraft:jukebox")
        m.set(38, 2, 1, "minecraft:note_block")
        m.set(40, 2, 1, "minecraft:note_block")
        m.set(41, 2, 1, "minecraft:observer[facing=south]")
        m.set(39, 2, 1, "minecraft:spruce_trapdoor[facing=south,half=bottom]")
        # Side tables with a fuse slot and a key card slot.
        m.set(42, 1, 11, SHELF)
        m.slot("fuse", 42, 2, 11)
        m.set(35, 1, 11, SHELF)
        m.slot("keycard", 35, 2, 11)

    def control_room(self) -> None:
        m = self.m
        # Four coloured buttons on the south wall; the colour plates are in the wall above them.
        colours = ("red", "green", "blue", "yellow")
        plates = ("minecraft:red_concrete", "minecraft:lime_concrete", "minecraft:blue_concrete", "minecraft:yellow_concrete")
        for i, colour in enumerate(colours):
            x = 3 + i * 2
            m.set(x, 3, SIZE_Z - 1, plates[i])
            m.object(f"button_{colour}", x, 2, SIZE_Z - 2, "minecraft:stone_button[face=wall,facing=north,powered=false]",
                     f"trial.polnoch.color.{colour}")
        # The note with the code lies on a lectern in the middle of the room.
        m.object("note", 5, 1, 23, "minecraft:lectern[facing=south]")
        # Desk with "monitors" along the west wall.
        m.fill(1, 1, 19, 1, 1, 21, SHELF)
        m.set(1, 2, 19, "minecraft:observer[facing=east]")
        m.set(1, 2, 21, "minecraft:observer[facing=east]")

    def loading_bay(self) -> None:
        m = self.m
        m.object("crate", 14, 1, 26, "minecraft:barrel[facing=up]")
        m.zone("dock", 28, 1, 20, 31, 4, 27)
        m.fill(28, 0, 20, 31, 0, 27, "minecraft:yellow_concrete")
        # Stacks of logs: obstacles to carry the crate around.
        m.fill(19, 1, 20, 20, 2, 21, "minecraft:stripped_spruce_log")
        m.fill(23, 1, 25, 24, 1, 28, "minecraft:stripped_spruce_log")
        m.set(23, 2, 26, "minecraft:stripped_spruce_log")
        m.fill(12, 1, 28, 13, 3, 29, "minecraft:stripped_spruce_log")

    def exit_hall(self) -> None:
        m = self.m
        # Sealed double door from the corridor: the trial opens it when the exit stage starts.
        for name, x, hinge in (("exit_door_left", 38, "left"), ("exit_door_right", 39, "right")):
            m.object(name, x, 1, 17, door("south", "lower", "sealed", hinge))
            m.set(x, 2, 17, door("south", "upper", "sealed", hinge))
        m.zone("exit", 35, 1, 25, 42, 4, 29)
        m.fill(35, 0, 25, 42, 0, 29, "minecraft:lime_concrete")


def build_polygon_0() -> MapPlan:
    return PolygonZero().build()
