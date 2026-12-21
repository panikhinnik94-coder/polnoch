"""«Зверинец» (polnoch:menagerie): the test arena of stage 7. Every enemy has a pen of its own to play its scenario in,
every trap has a place in a gallery, two surveillance cameras watch a corridor and the gallery, and the orderly stands
in every zone's dress in a row. The server tests of stage 7 (MenagerieGameTests) use the coordinates below: keep them
in step with the constants there.

     z  x→  1.........20 22........35 37........50 52.......62
     1      Brute hall    Listener    Crawler     Whisperer
            (lockers, a   (dark)      (dark, its   (lit)
            crate; a side             way over the
            room behind a             ceiling)
            narrow gap)
    12      ── wall ── two blocks wide openings into every pen ──
    13-15   corridor: spawns at its west end, «Диктор»'s route, a sealed double door to the exit at x 58
    16      ── wall ──
    17      Cameras       Traps gallery            Looks
            (a camera,    (two places for every    (the orderly of every
            its panel)    trap, a closet with a    zone on a post)
    29                    bell over its door)
    31                    Hospital traps (v0.6.4):
                          gurneys for the tray, a
                          closet with a spring door,
                          sensors, phones, lockers
    41                    for the doll) and the archive's
                          (stage 17: books on the floor)

It has no rooms (zones room_*): enemies find their way and noises spread over its blocks, like Полигон-0. The
crawler's route (crawl_lair) runs over the ceiling of its pen; its first point is its lair, where it drags a player.
"""

from __future__ import annotations

from maplib import AIR, MapPlan, lamp_state

SIZE_X, SIZE_Y, SIZE_Z = 64, 6, 43
CEILING_Y = 5

# Stage 23: the blocks of the zone set "polygon" (plain floors, so the steps of the tests sound as the balance says).
FLOOR = "zone:floor_room"
CORRIDOR_FLOOR = "zone:floor_corridor"
PEN_FLOOR = "zone:floor_concrete"
CEILING = "zone:slab"
WALL_LOW = "zone:paint_gray"
WALL_HIGH = "zone:wall"
LANTERN = lamp_state("plafond", "bright", True)

# The pens of the north row and their openings into the corridor (x of the opening's west block).
BRUTE_X = (1, 20)
LISTENER_X = (22, 35)
CRAWLER_X = (37, 50)
WHISPERER_X = (52, 62)
OPENINGS_NORTH = (5, 28, 43, 56)
# The brute's side room behind a gap one block wide.
SIDE_WALL_X = 14
SIDE_WALL_Z = 6
SIDE_GAP_Z = 3
# The south row: cameras, the traps gallery, the looks.
CAMERAS_X = (1, 24)
TRAPS_X = (26, 49)
LOOKS_X = (51, 62)
OPENINGS_SOUTH = (3, 30, 55)
EXIT_WALL_X = 58

CAMERA_HALL = (12, 4, 17)
CAMERA_GALLERY = (37, 4, 17)
PANEL_HALL = (23, 2, 29)
PANEL_GALLERY = (48, 2, 29)

# Two places for every trap; the closet of the bell's door.
TRAP_PLACES = {
    "bear_trap": [(28, 1, 20), (28, 1, 27)],
    "gas": [(33, 1, 20), (33, 1, 27)],
    "doll": [(38, 1, 20), (38, 1, 27)],
    "firecracker": [(44, 1, 20), (47, 1, 20)],
}
CLOSET_DOOR = (44, 1, 27)
BELL = (43, 3, 27)
# v0.6.4 (stage 24): the room of the hospital's own traps, south of the gallery, through an opening in its south wall;
# two places for each: gurneys for the tray, sensors high on the north wall, phones on the west wall, lockers for the
# doll on the south wall, and a closet with a plain door for the spring.
HOSPITAL_TRAPS_Z = (31, 41)
# The rows of stage 7 end with a wall here.
ROWS_END_Z = 30
HOSPITAL_OPENING_X = 30
GURNEYS = [(31, 1, 36), (36, 1, 36)]
SENSORS = [(38, 3, 31), (46, 3, 31)]
PHONES = [(26, 2, 34), (26, 2, 39)]
DOLL_LOCKERS = [(33, 1, 41), (39, 1, 41)]
SPRING_CLOSET_DOOR = (44, 1, 38)
SPRING = (43, 3, 38)
# Stage 17: the archive's own trap, two books on the floor of the same room.
BOOKS = [(29, 1, 33), (37, 1, 39)]

LOOKS = ("white", "rust", "silence", "depth", "pines")


def door(facing: str, half: str, lock: str, hinge: str = "left") -> str:
    return f"polnoch:door[facing={facing},half={half},hinge={hinge},open=false,powered=false,ajar=false,lock={lock}]"


class Menagerie:
    def __init__(self) -> None:
        m = MapPlan("polnoch:menagerie", SIZE_X, SIZE_Y, SIZE_Z)
        m.look = "polygon"
        m.floors = [("ground", 0)]
        m.height = 4
        # A test map: no rooms to count, the enemies are where the tests put them.
        m.minimum = {}
        m.start_distance = 0.0
        self.m = m

    def build(self) -> MapPlan:
        m = self.m
        max_x, max_z = SIZE_X - 1, SIZE_Z - 1
        m.fill(0, 0, 0, max_x, 0, max_z, FLOOR)
        m.fill(0, CEILING_Y, 0, max_x, CEILING_Y, max_z, CEILING)
        m.fill(1, 0, 13, max_x - 1, 0, 15, CORRIDOR_FLOOR)
        m.fill(1, 0, 1, max_x - 1, 0, 11, PEN_FLOOR)
        self.wall(0, 0, max_x, 0)
        self.wall(0, max_z, max_x, max_z)
        # The south wall of the rows of stage 7 (v0.6.4: the room of the hospital's traps lies beyond it).
        self.wall(0, ROWS_END_Z, max_x, ROWS_END_Z)
        self.wall(0, 0, 0, max_z)
        self.wall(max_x, 0, max_x, max_z)
        self.wall(1, 12, max_x - 1, 12)
        self.wall(1, 16, max_x - 1, 16)
        for x in (21, 36, 51):
            self.wall(x, 1, x, 11)
        for x in (25, 50):
            self.wall(x, 17, x, 29)
        for x in OPENINGS_NORTH:
            m.fill(x, 1, 12, x + 1, 3, 12, AIR)
        for x in OPENINGS_SOUTH:
            m.fill(x, 1, 16, x + 1, 3, 16, AIR)
        self.corridor()
        self.brute_hall()
        self.listener_room()
        self.crawler_room()
        self.whisperer_room()
        self.cameras()
        self.traps_gallery()
        self.hospital_traps()
        self.looks()
        return m

    def wall(self, x1: int, z1: int, x2: int, z2: int) -> None:
        """A wall from (x1, z1) to (x2, z2): painted lower half, white upper half."""
        self.m.fill(x1, 1, z1, x2, 2, z2, WALL_LOW)
        self.m.fill(x1, 3, z1, x2, 4, z2, WALL_HIGH)

    def corridor(self) -> None:
        m = self.m
        m.spawns.extend([[2, 1, 13, -90.0], [2, 1, 15, -90.0], [4, 1, 13, -90.0], [4, 1, 15, -90.0]])
        # No lamp near the crawler's pen (x 43–44): light scares it off its way.
        for x in (8, 18, 30, 52):
            m.set(x, 4, 14, LANTERN)
        # «Диктор»'s enemy comes in at the east end of the corridor.
        m.routes["director"] = [[52, 1, 14], [36, 1, 14]]
        m.search_points.extend([[10, 1, 14], [24, 1, 14], [40, 1, 14], [54, 1, 14]])
        # The way out: a sealed double door in a wall across the east end; the script opens it.
        self.wall(EXIT_WALL_X, 13, EXIT_WALL_X, 15)
        for name, z, hinge in (("exit_door_left", 13, "left"), ("exit_door_right", 14, "right")):
            m.object(name, EXIT_WALL_X, 1, z, door("west", "lower", "sealed", hinge))
            m.set(EXIT_WALL_X, 2, z, door("west", "upper", "sealed", hinge))
        m.zone("exit", EXIT_WALL_X + 1, 1, 13, SIZE_X - 2, 4, 15)
        m.fill(EXIT_WALL_X + 1, 0, 13, SIZE_X - 2, 0, 15, "polnoch:floor_tile[wear=intact]")
        m.set(61, 4, 14, LANTERN)
        # The button that ends the visit, on the corridor's south wall by the exit.
        m.object("done_button", 57, 2, 15, "minecraft:stone_button[face=wall,facing=north,powered=false]",
                 "trial.polnoch.menagerie.object.done_button")

    def brute_hall(self) -> None:
        """Lockers and a crate along the north wall to smash; a side room behind a gap the brute does not fit through."""
        m = self.m
        for x in (3, 5):
            m.set(x, 1, 1, "polnoch:locker[facing=south,half=lower,hinge=left,open=false,powered=false]")
            m.set(x, 2, 1, "polnoch:locker[facing=south,half=upper,hinge=left,open=false,powered=false]")
        m.set(9, 1, 1, "polnoch:crate[facing=south,open=false]")
        self.wall(SIDE_WALL_X, 1, SIDE_WALL_X, SIDE_WALL_Z)
        self.wall(SIDE_WALL_X + 1, SIDE_WALL_Z, BRUTE_X[1], SIDE_WALL_Z)
        m.fill(SIDE_WALL_X, 1, SIDE_GAP_Z, SIDE_WALL_X, 2, SIDE_GAP_Z, AIR)
        m.set(7, 4, 6, LANTERN)
        m.set(17, 4, 3, LANTERN)
        m.routes["brute"] = [[4, 1, 8], [11, 1, 8], [11, 1, 3], [4, 1, 4]]
        m.search_points.extend([[7, 1, 3], [17, 1, 3], [10, 1, 10], [3, 1, 10]])

    def listener_room(self) -> None:
        """Dark: no lamps. Barrels in the corners."""
        m = self.m
        for x, z in ((22, 1), (35, 1), (35, 11)):
            m.set(x, 1, z, "zone:drum")
        m.routes["listener"] = [[24, 1, 4], [33, 1, 4], [33, 1, 9], [24, 1, 9]]
        m.search_points.extend([[28, 1, 6], [24, 1, 10]])

    def crawler_room(self) -> None:
        """Dark. The crawler's way runs over the ceiling; its lair is the north-east corner."""
        m = self.m
        m.routes["crawl_lair"] = [[49, 4, 1], [38, 4, 1], [38, 4, 10], [49, 4, 10]]
        m.set(37, 1, 1, "zone:drum")
        m.search_points.extend([[43, 1, 6], [48, 1, 9]])

    def whisperer_room(self) -> None:
        m = self.m
        m.set(57, 4, 6, LANTERN)
        m.routes["whisperer"] = [[54, 1, 3], [60, 1, 3], [60, 1, 9], [54, 1, 9]]
        m.search_points.extend([[57, 1, 6]])

    def cameras(self) -> None:
        """A sweeping camera over the cameras' corridor, a fixed one over the gallery; each with its fuse panel."""
        m = self.m
        m.set(*CAMERA_HALL, "polnoch:camera[facing=south,powered=true]")
        m.set(*CAMERA_GALLERY, "polnoch:camera[facing=south,powered=true]")
        m.object("panel_hall", *PANEL_HALL, "polnoch:camera_panel[facing=north,fuse=true]")
        m.object("panel_gallery", *PANEL_GALLERY, "polnoch:camera_panel[facing=north,fuse=true]")
        m.cameras.append({"id": "cam_hall", "pos": list(CAMERA_HALL), "yaw": 0, "pitch": 30, "fov": 70, "range": 14, "sweep": 35,
                          "panel": "panel_hall", "name": "hud.polnoch.camera.menagerie.hall"})
        m.cameras.append({"id": "cam_gallery", "pos": list(CAMERA_GALLERY), "yaw": 0, "pitch": 35, "fov": 60, "range": 12, "sweep": 0,
                          "panel": "panel_gallery", "name": "hud.polnoch.camera.menagerie.gallery"})
        for x in (6, 18):
            m.set(x, 4, 23, LANTERN)
        m.search_points.extend([[12, 1, 23], [20, 1, 27]])

    def traps_gallery(self) -> None:
        """Two places for every trap of stage 7 (objects trap_<kind>_<n>), and a closet with a plain door for the bell."""
        m = self.m
        for kind, places in TRAP_PLACES.items():
            for number, (x, y, z) in enumerate(places, start=1):
                m.object(f"trap_{kind}_{number}", x, y, z)
        # The closet: walls at x 44 and z 25, a plain door at (44, 1, 27); the bell's place is over it, on the gallery side.
        self.wall(44, 25, 44, 29)
        self.wall(45, 25, 49, 25)
        m.set(*CLOSET_DOOR, door("west", "lower", "none"))
        m.set(CLOSET_DOOR[0], 2, CLOSET_DOOR[2], door("west", "upper", "none"))
        m.object("trap_bell_1", *BELL)
        for x in (32, 42):
            m.set(x, 4, 23, LANTERN)
        m.set(47, 4, 27, LANTERN)
        m.search_points.extend([[30, 1, 23], [40, 1, 23], [47, 1, 28]])

    def hospital_traps(self) -> None:
        """
        v0.6.4 (stage 24): the room of the hospital's own traps (objects trap_<kind>_<n>), south of the traps gallery
        through an opening in its south wall: a tray goes onto a gurney, a doll into a locker (its leg out under the door),
        a spring over the closet's door, sensors high on the north wall, phones on the west wall.
        """
        m = self.m
        z1, z2 = HOSPITAL_TRAPS_Z
        max_z = SIZE_Z - 1
        m.fill(TRAPS_X[0], 0, z1, TRAPS_X[1], 0, z2, FLOOR)
        # What lies beyond the room's side walls (the cameras' and the looks' rows end at z 30): solid, nobody walks there.
        for x1, x2 in ((1, TRAPS_X[0] - 1), (TRAPS_X[1] + 1, SIZE_X - 2)):
            m.fill(x1, 1, z1, x2, 2, max_z - 1, WALL_LOW)
            m.fill(x1, 3, z1, x2, 4, max_z - 1, WALL_HIGH)
        m.fill(HOSPITAL_OPENING_X, 1, ROWS_END_Z, HOSPITAL_OPENING_X + 1, 3, ROWS_END_Z, AIR)
        for number, (x, y, z) in enumerate(GURNEYS, start=1):
            m.set(x, y, z, "polnoch:gurney[facing=north,tray=false]")
            m.object(f"trap_tray_{number}", x, y, z)
        for number, (x, y, z) in enumerate(DOLL_LOCKERS, start=1):
            m.set(x, y, z, "polnoch:locker[facing=north,half=lower,hinge=left,open=false,powered=false]")
            m.set(x, y + 1, z, "polnoch:locker[facing=north,half=upper,hinge=left,open=false,powered=false]")
            m.object(f"trap_doll_locker_{number}", x, y, z)
        for number, (x, y, z) in enumerate(SENSORS, start=1):
            m.object(f"trap_motion_sensor_{number}", x, y, z)
        for number, (x, y, z) in enumerate(PHONES, start=1):
            m.object(f"trap_phone_{number}", x, y, z)
        # The closet of the spring: walls at x 44 and z 35, a plain door at (44, 1, 38); the spring's place is over it, on
        # the room's side.
        self.wall(44, 35, 44, max_z - 1)
        self.wall(45, 35, TRAPS_X[1], 35)
        m.set(*SPRING_CLOSET_DOOR, door("west", "lower", "none"))
        m.set(SPRING_CLOSET_DOOR[0], 2, SPRING_CLOSET_DOOR[2], door("west", "upper", "none"))
        m.object("trap_spring_door_1", *SPRING)
        for number, (x, y, z) in enumerate(BOOKS, start=1):
            m.object(f"trap_noise_book_{number}", x, y, z)
        for x, z in ((30, 37), (40, 34)):
            m.set(x, 4, z, LANTERN)
        m.set(47, 4, 38, LANTERN)
        m.search_points.extend([[34, 1, 33], [41, 1, 38], [47, 1, 39]])

    def looks(self) -> None:
        """The orderly of every zone on a post: routes of one point, looking north."""
        m = self.m
        for index, look in enumerate(LOOKS):
            m.routes[f"parade_{look}"] = [[53 + index * 2, 1, 24]]
        for x in (54, 60):
            m.set(x, 4, 21, LANTERN)
        m.search_points.extend([[56, 1, 27]])


def build_menagerie() -> MapPlan:
    return Menagerie().build()
