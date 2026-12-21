"""«Цех «Ржавчина»» (polnoch:rust_foundry): the foundry of the Stoker (stage 16).

A foundry of the Institute: a cast-iron shop built to look abandoned in a hurry, as the hospital was — the furnaces
cold, the moulds left on the floor, the crane stopped over the bay. It is built by the norms of the hospital of stage 24
(BIBLE, «Нормы карты»: places of the catalogue, loops for a chase, cover, light, signs, places of traps) from the zone set
rust (brick, sheet steel, cast iron; tools/dress.py dresses it).

    level   y (floor block)   what is there
    ground  0                 А «Проходная» (the checkpoint, the locker room, the canteen), Б «Котельная» (the coal store,
                              the boiler hall), Г «Склад» (the scrap yard, the conveyor gallery, the warehouse), В «Литейный
                              цех» — the floor of the casting hall: the mould pit, the cupola, the core shop and the drying
                              oven under the mezzanine; the airlock out to the south
    upper   5                 the offices of А over the checkpoint; in the hall — the north catwalk, the bridge across the
                              bay, the mezzanine over the south rooms, the west catwalk between the stair towers
    top     10                the top catwalk along the north wall of the hall and the cab of the crane

The scenario opens the way forward; a lock pick never does:

    1 «Растопка»    coal from the heaps of the coal store, a bucket at a time, into the firebox of the boiler (Б) — loud.
                    The boiler lit, the plant has steam and power: the lamps come on, the belts run, the gates into the
                    hall open (objects gate_*), and the Stoker comes out of his den
    2 «Форма»       three heavy flasks of the mould (3 of 6 places on the floor of the hall): one hooks a flask, one drives
                    the crane from its cab on the top catwalk; the crane brings it into the mould pit
    3 «Отливка»     the lever of the pour at the cupola, at the moment its signal lamp lights; the key is cast in the pit
    4 «Шлюз»        the key into the lock of the airlock; while the Stoker fills the hall with steam, out through the
                    airlock and its tunnel (zone exit)

The Stoker is wide: single doors, the stair towers and the catwalks are no way for him (check_wide_routes). check_zones
plays the chain on the plan.
"""

from __future__ import annotations

from collections import deque

from maplib import (AIR, DIRS, MapPlan, Walker, bulb, kind, lamp_state, split)
from map_white_block import BARREL, WhiteBlock
from map_white_hospital import LECTERN, NAME_WIDTH, WhiteHospital, check_seed_doors, name_width, unnumbered_name

# The levels: the y of the floor blocks; a room is four blocks of air over its floor.
L0, L1, L2, ROOF = 0, 5, 10, 15
H = 4
SX, SY, SZ = 112, ROOF + 1, 66

# The roles of the zone set rust (tools/maplib.resolve; data/polnoch/polnoch/zone_set/rust.json).
BRICK = "zone:wall"
SHEET = "zone:wall_sheet"
OFFICE_HIGH = "zone:wall_office"
OFFICE_LOW = "zone:paint_green"
BOILER_LOW = "zone:paint_gray"
SLAB = "zone:slab"
SHOP = "zone:floor_shop"
CONCRETE = "zone:floor_concrete"
METAL = "zone:floor_metal"
ROOM = "zone:floor_room"
TILE = "zone:floor_tile"
WOOD = "zone:floor_wood"
BARS_X, BARS_Z = "zone:bars_x", "zone:bars_z"
RED_BARS_X, RED_BARS_Z = "zone:bars_red_x", "zone:bars_red_z"

# The boxes of the building (x1, z1, x2, z2, the outer walls included).
BLOCK_A = (0, 20, 24, 54)      # А: two floors, roof at L2
BLOCK_B = (0, 0, 48, 20)       # Б: one floor (the boiler hall two high)
BLOCK_NE = (48, 0, 88, 20)     # Г, north: scrap yard, tool crib, QC lab, the conveyor gallery
BLOCK_D = (88, 0, 111, 54)     # Г: the loading dock, the warehouse (two high), the offices
HALL = (24, 20, 88, 54)        # В: the casting hall, three levels
EXIT = (44, 54, 52, 65)        # the airlock and its tunnel

LEVEL_NAMES = {L0: ("1 этаж", "1st floor"), L1: ("2 этаж", "2nd floor"), L2: ("3 этаж", "3rd floor")}

# The norms of stage 24 the foundry is held to (BIBLE, «Нормы карты»; maplib.norms checks them on every build).
NORMS = {
    "place_types": 20,
    "loops_per_department": 2,
    "hiding_reach": 22,
    "dead_ends_without_cover": 0,
    "open_run": 16,
    "patrols_in_narrow_ways": 0,
    "objective_cover": 14,
    "quiet_rooms": 1,
    "patrol_reach": 10,
    "patrol_cover": 0.7,
    "patrol_crowd": 3,
    "lit_share_power_min": 0.3,
    "lit_share_power_max": 0.7,
    "lit_share_dark_max": 0.1,
    "battery_dark_blocks": 60,
    "battery_reach": 4,
    "guide_lamp_reach": 8,
    "dept_signs": 1,
    "evacuation_plans": 1,
    "mark_reach": 12,
    "landmark_reach": 20,
    "mark_in_sight": 0.85,
    "trap_places": 6,
    "trap_spacing": 8,
}

# What the panel calls each department: in Russian its letter, in English its word.
DEPARTMENT_TAGS: dict[str, tuple[str, str]] = {
    "a": ("А", "Gate"), "b": ("Б", "Boilers"), "c": ("В", "Foundry"), "d": ("Г", "Store"), "exit": ("Выход", "Exit"),
}
WAY_PREFIXES = ("corridor", "passage", "catwalk", "bridge", "mezzanine", "stairs", "gallery", "exit_tunnel", "hall_gate", "airlock")
# The halls a team crosses as it would a way: no number on them (a number is on the door of a room).
WAY_ROOMS = {"casting_hall", "hall_west_bay", "conveyor_gallery"}

# The finish of every room (tools/dress.py, FINISHES: the walls, the lamps, the wear, the plate by the door).
FINISH_OF = {
    "corridor_a": "rust_corridor", "corridor_a_upper": "rust_corridor", "first_aid": "rust_first_aid", "locker_room": "rust_lockers",
    "checkpoint": "rust_checkpoint", "canteen": "rust_canteen", "time_office": "rust_time_office", "hall_gate": "rust_vestibule",
    "switch_room": "rust_switch", "office": "rust_office", "red_corner": "rust_red_corner", "accounting": "rust_accounting",
    "archive_a": "rust_archive", "foreman": "rust_foreman", "design_office": "rust_design",
    "coal_store": "rust_coal", "boiler_hall": "rust_boiler", "stoker_den": "rust_den", "boiler_store": "rust_boiler_store",
    "corridor_boiler": "rust_corridor_boiler", "ash_room": "rust_ash", "passage_ab": "rust_passage", "pump_room": "rust_pump",
    "boiler_office": "rust_control", "water_room": "rust_water", "passage_bc": "rust_passage",
    "scrap_yard": "rust_scrap", "tool_crib": "rust_tool_crib", "qc_lab": "rust_qc", "conveyor_gallery": "rust_gallery",
    "loading_dock": "rust_loading", "warehouse": "rust_warehouse", "store_office": "rust_storekeeper", "paint_store": "rust_paint_store",
    "packing_room": "rust_packing",
    "casting_hall": "rust_hall", "hall_west_bay": "rust_bay", "core_shop": "rust_core_shop", "passage_airlock": "rust_passage",
    "fettling": "rust_fettling", "drying_oven": "rust_drying", "hall_store": "rust_shop_store", "pattern_store": "rust_patterns",
    "catwalk_north": "rust_catwalk", "bridge": "rust_catwalk", "mezzanine": "rust_catwalk", "catwalk_west": "rust_catwalk",
    "catwalk_top": "rust_catwalk", "crane_cab": "rust_crane",
    "airlock": "rust_airlock", "exit_tunnel": "rust_tunnel",
}


class RustFoundry(WhiteHospital):
    """The plan of the foundry. Coordinates are x (west to east) and z (north to south); a level is its base y."""

    # The traps of the Bible by the meaning of the place (WhiteHospital.trap_places): gas where steam, water and paint
    # are, a bear trap by a heap of coal, a mould flask, a drum, a cot; a doll where the workers left their things; a
    # firecracker across a passage or a walk; a bell over a door from a way.
    GAS_ROOMS = ("pump_room", "water_room", "ash_room", "drying_oven", "core_shop", "paint_store", "boiler_store", "qc_lab", "fettling",
                 "hall_store", "first_aid", "switch_room")
    BEAR_ROOMS = ("coal_store", "boiler_hall", "stoker_den", "first_aid", "scrap_yard", "fettling", "casting_hall", "loading_dock", "ash_room",
                  "warehouse", "core_shop", "hall_west_bay")
    BEAR_BY = ("cot", "coal", "mold_part", "drum", "crate")
    DOLL_ROOMS = ("locker_room", "canteen", "red_corner", "stoker_den", "design_office", "packing_room", "store_office", "time_office",
                  "accounting", "first_aid", "pattern_store")
    FIRECRACKER_ROOMS = ("passage_ab", "passage_bc", "passage_airlock", "corridor_a", "corridor_a_upper", "corridor_boiler", "catwalk_north",
                         "bridge", "mezzanine", "catwalk_west", "catwalk_top", "hall_gate")
    BELL_WAYS = ("corridor", "gallery", "passage", "catwalk", "mezzanine", "hall_gate", "conveyor_gallery")
    SPRING_WAYS = ("corridor", "passage", "catwalk", "mezzanine", "bridge", "stairs", "conveyor_gallery", "hall_gate", "airlock", "exit_tunnel")
    # The hospital's own traps where a foundry has their like (hospital_trap_places): no gurneys here, so no tray; a doll
    # in a worker's locker, a phone on the wall of an office, a motion sensor over a long way, a door on a spring.
    TRAY_ROOMS = ()
    DOLL_LOCKER_ROOMS = ("locker_room", "first_aid", "stoker_den", "tool_crib", "core_shop", "red_corner", "boiler_store", "hall_west_bay",
                         "pattern_store", "packing_room", "conveyor_gallery", "crane_cab")
    PHONE_ROOMS = ("checkpoint", "time_office", "foreman", "boiler_office", "store_office", "switch_room", "office", "qc_lab", "tool_crib",
                   "accounting")
    SENSOR_ROOMS = ("corridor_a", "corridor_a_upper", "conveyor_gallery", "catwalk_north", "mezzanine", "warehouse",
                    "passage_airlock", "loading_dock", "catwalk_top")
    SPRING_ROOMS = ("canteen", "boiler_hall", "coal_store", "drying_oven", "fettling", "core_shop", "paint_store", "loading_dock", "packing_room",
                    "water_room")
    # At most this many doors of the seed (WhiteHospital.variant_doors), this far apart.
    VARIANT_DOORS = 16
    VARIANT_SPACING = 6
    # The door from the boiler corridor into the boiler hall is the cover of the corridor's long straight run (the norm
    # open_run): shut, the run is 18 blocks.
    KEEP_DOORS = ((18, 1, 12),)

    def __init__(self) -> None:  # noqa: D107 — not the hospital's constructor: a plan of its own
        WhiteBlock.__init__(self)
        m = MapPlan("polnoch:rust_foundry", SX, SY, SZ)
        m.floors = [("ground", L0), ("upper", L1), ("top", L2)]
        m.height = H
        m.look = "rust"
        m.minimum = {"rooms": 40, "hiding_spots": 120, "floors": 3, "vent_holes": 4, "containers": 50, "tripwire_places": 20,
                     "search_points": 150}
        m.zoned = True
        m.checks = [check_zones, check_wide_routes, check_crane]
        m.max_path = 420
        self.m = m
        self.lamps = 0
        self.places: dict[str, str] = {}
        self.departments: dict[str, str] = {}
        self.section_lamps = {"p": 0}

    # --- Helpers of the foundry ------------------------------------------------------------------------------------

    def level_name(self, base: int) -> tuple[str, str]:
        return LEVEL_NAMES[base]

    def lamp(self, x: int, base: int, z: int, y: int | None = None, bright: bool = False) -> None:
        """
        A lamp of the plant's power (objects lamp_p_*): the boiler lit, the script lights them all. It hangs under what is
        over it: in a room of one level under its ceiling; in the boiler hall, the store and over the bay of the casting
        hall under the slab or the roof high above (unless `y` says where: a lamp on the side of a column).
        """
        if y is None:
            y = base + H
            while self.m.get(x, y + 1, z) == AIR and y + 1 < ROOF:
                y += 1
        pos = (x, y, z)
        if self.m.get(*pos) != AIR:
            raise ValueError(f"a lamp at {pos} lands on {self.m.get(*pos)}")
        self.m.object(self.section_name("p"), *pos, bulb("" if bright else "exposed_", False))
        self.m.powered.add(pos)

    def solid(self, box: tuple[int, int, int, int], levels: tuple[int, ...], low: str, high: str, roof: int) -> None:
        """A block of the building made solid: for each level its floor slab, a band of `low` and walls of `high` over it."""
        x1, z1, x2, z2 = box
        m = self.m
        for base in levels:
            m.fill(x1, base, z1, x2, base, z2, SLAB)
            m.fill(x1, base + 1, z1, x2, base + 1, z2, low)
            m.fill(x1, base + 2, z1, x2, base + H, z2, high)
        m.fill(x1, roof, z1, x2, roof, z2, SLAB)

    def walls_of(self, base: int) -> tuple[str, str]:
        """What the walls of a level of a cell are: brick in the shops, painted in the offices of А."""
        return BRICK, BRICK

    def carve(self, name: str, base: int, x1: int, z1: int, x2: int, z2: int, ru: str, en: str, floor: str, place: str,
              dept: str, height: int = H) -> None:
        """A room: its air, its floor, its zone and name, its place of the catalogue and its department."""
        m = self.m
        m.fill(x1, base + 1, z1, x2, base + height, z2, AIR)
        m.fill(x1, base, z1, x2, base, z2, floor)
        m.zone(f"room_{name}", x1, base + 1, z1, x2, base + H, z2)
        m.rooms[name] = (base, x1, z1, x2, z2)
        self.names[name] = (ru, en)
        self.catalogue(name, place, dept)

    def double_door(self, base: int, x: int, z: int, facing: str, lock: str = "none", name: str | None = None) -> None:
        """Two doors side by side (the second to the east of a door facing north or south, to the south of one facing east
        or west): a way two blocks wide — the Stoker's."""
        from maplib import door_state

        m = self.m
        dx, dz = (1, 0) if facing in ("north", "south") else (0, 1)
        fx, fz = DIRS[facing]
        cells = [(x, z), (x + dx, z + dz)]
        for cx, cz in cells:
            if kind(m.get(cx, base + 1, cz)) != "full" or kind(m.get(cx, base + 2, cz)) != "full":
                raise ValueError(f"double door at {cx} {base + 1} {cz} is not in a wall")
            for side in (1, -1):
                if m.get(cx + fx * side, base + 1, cz + fz * side) != AIR:
                    raise ValueError(f"double door at {cx} {base + 1} {cz} opens into {m.get(cx + fx * side, base + 1, cz + fz * side)}")
                self.keep_free.add((cx + fx * side, base, cz + fz * side))
        for jx, jz in ((x - dx, z - dz), (x + 2 * dx, z + 2 * dz)):
            if kind(m.get(jx, base + 1, jz)) != "full":
                raise ValueError(f"double door at {x} {base + 1} {z} facing {facing} has no jamb at {jx} {jz}")
        for index, ((cx, cz), hinge) in enumerate(zip(cells, ("left", "right")), start=1):
            if name:
                m.object(f"{name}_{index}", cx, base + 1, cz, door_state(facing, "lower", lock, hinge))
            else:
                m.set(cx, base + 1, cz, door_state(facing, "lower", lock, hinge))
            m.set(cx, base + 2, cz, door_state(facing, "upper", lock, hinge))

    def railing(self, base: int, x1: int, z1: int, x2: int, z2: int, red: bool = False) -> None:
        """A railing two blocks high on the floor of a level (bars along x or along z)."""
        along_x = z1 == z2
        state = (RED_BARS_X if along_x else RED_BARS_Z) if red else (BARS_X if along_x else BARS_Z)
        self.m.fill(x1, base + 1, z1, x2, base + 2, z2, state)

    def put(self, x: int, y: int, z: int, state: str) -> None:
        if self.m.get(x, y, z) != AIR:
            raise ValueError(f"{state} at {x} {y} {z} lands on {self.m.get(x, y, z)}")
        self.m.set(x, y, z, state)

    def piece(self, base: int, x: int, z: int, code: str, facing: str, room: str) -> None:
        """
        The furniture of the block and the hospital, and of the foundry: m a mould flask, o a heap of coal (half a block),
        l a ladle, e a crust of slag underfoot, y a drum with a bucket on it (two high: a stack).
        """
        m = self.m
        if code in "moley":
            if m.get(x, base + 1, z) != AIR:
                raise ValueError(f"{room}: '{code}' at {x} {z} lands on {m.get(x, base + 1, z)}")
            if (x, base, z) in self.keep_free and code != "e":
                raise ValueError(f"{room}: '{code}' at {x} {z} stands in a doorway")
            if code == "m":
                m.set(x, base + 1, z, "zone:mold_part")
            elif code == "o":
                m.set(x, base + 1, z, "zone:coal")
            elif code == "l":
                m.set(x, base + 1, z, f"polnoch:ladle[facing={facing},full=false]")
            elif code == "e":
                m.set(x, base + 1, z, "zone:slag")
            else:
                m.fill(x, base + 1, z, x, base + 2, z, BARREL)
            return
        super().piece(base, x, z, code, facing, room)

    # --- The shell ---------------------------------------------------------------------------------------------------

    def shell(self) -> None:
        self.solid(BLOCK_A, (L0, L1), OFFICE_LOW, OFFICE_HIGH, L2)
        self.solid(BLOCK_B, (L0,), BRICK, BRICK, L1)
        self.solid(BLOCK_NE, (L0,), BRICK, BRICK, L1)
        self.solid(BLOCK_D, (L0,), BRICK, BRICK, L1)
        self.solid(HALL, (L0, L1, L2), BRICK, BRICK, ROOF)
        self.solid(EXIT, (L0,), "zone:wall_concrete", "zone:wall_concrete", L1)
        # The ground floor of А is the factory's: brick at the foot of the checkpoint's walls is painted (dress paints by
        # the foot of the column) — the offices above keep their green panel.
        m = self.m
        x1, z1, x2, z2 = BLOCK_A
        m.fill(x1, L0 + 1, z1, x2, L0 + 1, z2, OFFICE_LOW)

    # --- А «Проходная»: the checkpoint, the locker room, the canteen; the offices above ----------------------------------

    def block_a(self) -> None:
        m = self.m
        g, u = L0, L1
        # Ground floor: the corridor of the amenities, rooms west and east of it.
        self.carve("corridor_a", g, 11, 21, 13, 53, "Коридор бытовок", "Amenities corridor", CONCRETE, "amenities_corridor", "a")
        self.carve("first_aid", g, 1, 21, 9, 26, "Медпункт", "First aid post", TILE, "first_aid", "a")
        self.carve("locker_room", g, 1, 28, 9, 36, "Гардероб", "Locker room", TILE, "locker_room", "a")
        self.carve("checkpoint", g, 1, 38, 9, 46, "Проходная", "Checkpoint", CONCRETE, "checkpoint", "a")
        self.carve("canteen", g, 1, 48, 9, 53, "Столовая", "Canteen", TILE, "canteen", "a")
        self.carve("time_office", g, 15, 41, 23, 45, "Табельная", "Time office", ROOM, "time_office", "a")
        self.carve("hall_gate", g, 15, 35, 23, 39, "Тамбур цеха", "Shop vestibule", SHOP, "vestibule", "a")
        self.carve("switch_room", g, 15, 47, 23, 53, "Щитовая", "Switch room", CONCRETE, "switch_room", "a")
        # Doors off the corridor: two into each of the big rooms (a loop each), one into the small.
        for z in (23, 25):
            self.door(g, 10, z, "east")
        for z in (30, 34):
            self.door(g, 10, z, "east")
        for z in (40, 44):
            self.door(g, 10, z, "east")
        self.door(g, 10, 50, "east")
        self.door(g, 14, 37, "west")
        self.door(g, 14, 43, "west")
        self.door(g, 14, 50, "west")
        self.door(g, 14, 52, "west")
        # The stairwell of А (strip on its west side, off the corridor).
        self.stair_tower("stairs_a", 15, 21, g, u, "Лестница бытовок", "Amenities stairs", strip_east=False, kind="service", dept="a")
        self.door(g, 14, 27, "west")
        # Upper floor: offices off the upper corridor.
        self.carve("corridor_a_upper", u, 11, 21, 13, 53, "Коридор конторы", "Office corridor", ROOM, "office_corridor", "a")
        self.carve("office", u, 1, 21, 9, 28, "Контора цеха", "Shop office", WOOD, "office", "a")
        self.carve("red_corner", u, 1, 30, 9, 40, "Красный уголок", "Red corner", WOOD, "red_corner", "a")
        self.carve("accounting", u, 1, 42, 9, 47, "Бухгалтерия", "Accounting", WOOD, "accounting", "a")
        self.carve("archive_a", u, 1, 49, 9, 53, "Техархив", "Drawing archive", WOOD, "drawing_archive", "a")
        self.carve("foreman", u, 15, 35, 23, 40, "Кабинет мастера", "Foreman's office", WOOD, "foreman_office", "a")
        self.carve("design_office", u, 15, 42, 23, 53, "Техбюро", "Design office", ROOM, "design_office", "a")
        self.door(u, 14, 27, "west")
        self.door(u, 10, 23, "east")
        self.door(u, 10, 27, "east")
        self.door(u, 10, 32, "east")
        self.door(u, 10, 38, "east")
        self.door(u, 10, 44, "east")
        self.door(u, 10, 51, "east")
        self.door(u, 14, 37, "west")
        self.door(u, 14, 45, "west")
        self.door(u, 14, 51, "west")
        # From the north end of the corridor into the boiler house.
        self.door(g, 12, 20, "south")
        self.start_and_furniture_a()

    def start_and_furniture_a(self) -> None:
        m = self.m
        g, u = L0, L1
        m.spawns = [[3, g + 1, 42, -90.0], [3, g + 1, 44, -90.0], [5, g + 1, 42, -90.0], [5, g + 1, 44, -90.0]]
        m.start = "room_checkpoint"
        # The turnstiles of the checkpoint (bars across, a way past them on both ends) and the gatehouse window.
        self.railing(g, 7, 39, 7, 41)
        self.railing(g, 7, 45, 7, 45)
        self.furnish("checkpoint", north="1:LK", south="1:S", inside=(), points=((4, 39), (6, 45), (8, 42)), lamps=[(4, 42)])
        self.furnish("first_aid", north="1:MB 5:N", south="1:C 7:B", points=((5, 24), (8, 23)), lamps=[(5, 23)])
        self.furnish("locker_room", north="1:LLL 6:LLL", south="1:LLL 6:LL", inside=((3, 32, "bbb", "south"),), points=((5, 30), (5, 34), (8, 32)),
                     lamps=[(5, 32)])
        self.furnish("canteen", north="1:S 5:L", south="1:KKK 6:KK", inside=((3, 50, "TT", "south"), (6, 50, "TT", "south")), points=((2, 50), (8, 51)),
                     lamps=[(5, 50)])
        self.furnish("time_office", north="15:I 19:DD", south="16:S 21:L", points=((17, 43), (22, 43)), lamps=[(19, 43)])
        self.furnish("hall_gate", north="15:C", south="15:G", points=((18, 37), (22, 37)), lamps=[(19, 37)])
        self.furnish("switch_room", north="15:I 19:X", south="15:L 18:IS", points=((17, 49), (21, 51)), lamps=[(19, 50)])
        # The breaker of the plant's power (the trial's power section): the fired boiler gives it current, a hand pulls it.
        fx, fz = DIRS["west"]
        if kind(m.get(23 - fx, g + 2, 49 - fz)) != "full":
            raise ValueError("breaker_plant: no wall behind it")
        m.object("breaker_plant", 23, g + 2, 49, "minecraft:lever[face=wall,facing=west,powered=true]", "trial.polnoch.rust_foundry.object.breaker")
        self.furnish("corridor_a", west="", east="29:L 46:L", points=((12, 22), (12, 31), (12, 39), (12, 47), (12, 52)), lamps=[(12, 28), (12, 46)])
        self.furnish("corridor_a_upper", east="30:L 42:L", points=((12, 22), (12, 33), (12, 43), (12, 52)), lamps=[(12, 30), (12, 44)])
        self.furnish("office", north="1:DD 5:I", south="1:L 4:DD 8:S", inside=((4, 24, "T", "south"),), points=((3, 25), (8, 25)),
                     lamps=[(5, 24)])
        self.furnish("red_corner", north="1:H 5:H", south="1:L 3:bbbb", inside=((3, 33, "TT", "south"), (6, 33, "TT", "south")),
                     points=((2, 35), (8, 35), (5, 37)), lamps=[(5, 35)])
        self.furnish("accounting", north="1:DD 5:DD", south="1:S 5:I 8:L", points=((3, 44), (7, 45)), lamps=[(5, 44)])
        self.furnish("archive_a", north="1:HHH 6:HH", south="1:HH 5:C", points=((4, 51), (8, 51)), lamps=[(5, 51)])
        self.furnish("foreman", north="16:DD 21:I", south="15:L 19:S", points=((17, 38), (22, 37)), lamps=[(19, 37)])
        self.furnish("design_office", north="15:TT 19:TT", south="15:HH 19:L 22:S", inside=((17, 47, "DD", "south"), (21, 47, "D", "south")),
                     points=((16, 45), (22, 45), (19, 50)), lamps=[(19, 47)])

    # --- Б «Котельная»: the coal store, the boiler hall, the den ---------------------------------------------------------

    def block_b(self) -> None:
        m = self.m
        g = L0
        self.carve("coal_store", g, 1, 1, 13, 11, "Угольный склад", "Coal store", CONCRETE, "coal_store", "b")
        self.carve("boiler_hall", g, 15, 1, 37, 11, "Котельный зал", "Boiler hall", CONCRETE, "boiler_hall", "b", height=2 * H + 1)
        self.carve("stoker_den", g, 39, 1, 47, 5, "Каморка кочегара", "Stoker's den", CONCRETE, "stoker_den", "b")
        self.carve("boiler_store", g, 39, 7, 47, 11, "Склад котельной", "Boiler store", CONCRETE, "boiler_store", "b")
        self.carve("corridor_boiler", g, 1, 13, 47, 14, "Коридор котельной", "Boiler house corridor", CONCRETE, "boiler_corridor", "b")
        self.carve("ash_room", g, 1, 16, 9, 19, "Зольная", "Ash room", CONCRETE, "ash_room", "b")
        self.carve("passage_ab", g, 11, 16, 13, 19, "Проход в бытовки", "Way to the amenities", CONCRETE, "service_passage", "b")
        self.carve("pump_room", g, 15, 16, 21, 19, "Насосная", "Pump room", CONCRETE, "pump_room", "b")
        self.carve("boiler_office", g, 23, 16, 29, 19, "Диспетчерская котельной", "Boiler control room", ROOM, "control_room", "b")
        self.carve("water_room", g, 31, 16, 39, 19, "Водоподготовка", "Water treatment", TILE, "water_treatment", "b")
        self.carve("passage_bc", g, 41, 16, 47, 19, "Проход в цех", "Way to the shop", CONCRETE, "shop_passage", "b")
        # The coal store opens wide onto the boiler hall (no door: the Stoker's way back to his fires).
        m.fill(14, g + 1, 5, 14, g + 3, 7, AIR)
        m.fill(14, g, 5, 14, g, 7, CONCRETE)
        for z in range(5, 8):
            self.keep_free.update({(13, g, z), (15, g, z)})
        # Doors: the corridor to every room of both rows; two into the big ones.
        self.double_door(g, 5, 12, "north")
        self.double_door(g, 25, 12, "north")
        self.door(g, 18, 12, "north")
        self.door(g, 33, 12, "north")
        self.door(g, 43, 12, "north")
        self.door(g, 43, 6, "south")
        self.door(g, 5, 15, "south")
        self.door(g, 12, 15, "south")
        self.door(g, 18, 15, "south")
        self.door(g, 26, 15, "south")
        self.door(g, 34, 15, "south")
        self.double_door(g, 44, 15, "south")
        # The Stoker's den opens onto the boiler hall through a double door: his way to his fires (he is wide).
        self.double_door(g, 38, 2, "east")
        self.boilers()
        self.furniture_b()

    def boilers(self) -> None:
        """Two boilers along the north wall of the boiler hall, their firebox doors facing south; the first is fired."""
        m = self.m
        g = L0
        for index, x0 in enumerate((18, 28), start=1):
            # The body: sheet steel and brick, three high, five wide, three deep, against the north wall.
            m.fill(x0, g + 1, 1, x0 + 4, g + 3, 3, SHEET)
            m.fill(x0, g + 4, 1, x0 + 4, g + 4, 2, SHEET)
            for x in range(x0, x0 + 5):
                m.set(x, g + 1, 3, BRICK)
            m.object(f"boiler_{index}", x0 + 2, g + 1, 3, f"polnoch:boiler[facing=south,lit=false]",
                     "trial.polnoch.rust_foundry.object.boiler")
            m.powered.add((x0 + 2, g + 1, 3))
            # The steam line up from the body to the roof.
            m.fill(x0 + 2, g + 5, 1, x0 + 2, g + 2 * H, 1, SHEET)
        # Coal heaps where the shovels left them in front of the cold boiler; the shovelled heaps of the store are the
        # sources of «Растопка» (objects coal_1..4).
        for index, (x, z) in enumerate(((2, 2), (12, 2), (2, 10), (12, 10)), start=1):
            m.object(f"coal_{index}", x, g + 1, z, "zone:coal", "trial.polnoch.rust_foundry.object.coal")

    def furniture_b(self) -> None:
        g = L0
        self.furnish("coal_store", north="4:ooo 8:oo", south="2:oo 8:C 10:oo", west="4:oo", east="", points=((5, 6), (9, 4), (9, 9)),
                     lamps=[(7, 6)])
        self.furnish("boiler_hall", south="15:C 19:L 22:GG 30:L 36:C", inside=((24, 6, "G", "south"),), points=((17, 7), (25, 8), (35, 7), (24, 4)),
                     lamps=[(20, 7), (32, 7)])
        self.furnish("stoker_den", north="40:B 44:G", south="39:S 46:G", points=((42, 3), (45, 4)), lamps=[])
        self.furnish("boiler_store", north="39:HH 44:C", south="40:I 45:HH", points=((42, 9), (46, 9)), lamps=[(43, 9)])
        self.furnish("corridor_boiler", north="", south="", points=((3, 14), (15, 14), (29, 14), (40, 14), (46, 13)), lamps=[(10, 13), (24, 13), (38, 13)])
        self.furnish("ash_room", north="2:oo", south="1:C 4:GG 8:L", points=((6, 18),), lamps=[(5, 17)])
        self.furnish("passage_ab", points=((12, 17),), lamps=[(12, 18)])
        self.furnish("pump_room", north="16:I", south="15:L 17:GG 20:S", points=((19, 17),), lamps=[(18, 17)])
        self.furnish("boiler_office", north="23:I 27:D", south="23:L 26:DD", points=((25, 17),), lamps=[(26, 17)])
        self.furnish("water_room", north="31:GG 36:GG", south="31:L 34:C 38:S", points=((33, 17), (37, 17)), lamps=[(35, 17)])
        self.furnish("passage_bc", north="41:C", south="41:G", points=((43, 17),), lamps=[(44, 17)])

    # --- Г: the scrap yard, the tool crib, the QC lab, the conveyor gallery; the warehouse -------------------------------

    def block_d(self) -> None:
        m = self.m
        g = L0
        self.carve("scrap_yard", g, 49, 1, 63, 11, "Склад шихты", "Scrap yard", CONCRETE, "scrap_yard", "d")
        self.carve("tool_crib", g, 65, 1, 73, 11, "Инструментальная кладовая", "Tool crib", CONCRETE, "tool_crib", "d")
        self.carve("qc_lab", g, 75, 1, 87, 11, "Лаборатория ОТК", "Quality lab", TILE, "qc_lab", "d")
        self.carve("conveyor_gallery", g, 49, 13, 87, 19, "Конвейерная галерея", "Conveyor gallery", SHOP, "conveyor_gallery", "d")
        self.carve("loading_dock", g, 89, 1, 110, 11, "Погрузочная рампа", "Loading dock", CONCRETE, "loading_dock", "d")
        self.carve("warehouse", g, 89, 13, 110, 37, "Склад готовой продукции", "Finished goods store", CONCRETE, "warehouse", "d", height=2 * H + 1)
        self.carve("store_office", g, 89, 39, 97, 45, "Кладовщик", "Storekeeper", ROOM, "storekeeper", "d")
        self.carve("paint_store", g, 99, 39, 110, 45, "Склад красок", "Paint store", CONCRETE, "paint_store", "d")
        self.carve("packing_room", g, 89, 47, 110, 53, "Упаковочная", "Packing room", WOOD, "packing_room", "d")
        # Doors; from the boiler house into the gallery (two wide: the Stoker's way round) and into the scrap yard.
        self.double_door(g, 48, 13, "east")
        self.door(g, 48, 9, "east")
        self.double_door(g, 55, 12, "north")
        self.door(g, 69, 12, "north")
        self.door(g, 80, 12, "north")
        self.door(g, 84, 12, "north")
        self.door(g, 64, 6, "east")
        self.door(g, 74, 6, "east")
        self.door(g, 88, 6, "east")
        self.double_door(g, 88, 15, "east")
        self.double_door(g, 99, 12, "north")
        self.door(g, 93, 38, "north")
        self.door(g, 104, 38, "north")
        self.door(g, 98, 42, "east")
        self.door(g, 93, 46, "north")
        self.door(g, 106, 46, "north")
        self.conveyors()
        self.furniture_d()

    def conveyors(self) -> None:
        """Two belts along the gallery: the north one runs east to the warehouse, the south one back west to the boilers."""
        m = self.m
        for x in range(50, 87):
            m.set(x, L0, 14, "polnoch:conveyor[facing=east,running=false]")
            m.set(x, L0, 18, "polnoch:conveyor[facing=west,running=false]")
            m.undressed.update({(x, L0, 14), (x, L0, 18)})

    def furniture_d(self) -> None:
        self.furnish("scrap_yard", north="50:GG 54:JJ 58:G 61:C", south="50:C 53:mm 57:GG 61:L", west="4:J 8:G",
                     inside=((53, 6, "mm", "south"), (58, 5, "J", "south")), points=((51, 4), (56, 9), (61, 4), (60, 9)), lamps=[(56, 6)])
        self.furnish("tool_crib", north="65:HHH 70:HH", south="65:II 71:L 73:S", inside=((68, 6, "KK", "south"),), points=((66, 8), (72, 4)),
                     lamps=[(69, 6)])
        self.furnish("qc_lab", north="75:KKK 80:KK 85:I", south="75:I 77:S 79:L 82:TT", inside=((78, 6, "TT", "south"), (83, 6, "T", "south")),
                     points=((76, 4), (86, 9), (81, 8)), lamps=[(81, 6)])
        self.furnish("conveyor_gallery", north="60:L 74:L 86:L", south="52:L 62:L 72:L 82:L", points=((52, 16), (62, 16), (72, 16), (82, 16), (86, 15)),
                     inside=((58, 16, "C", "south"), (68, 16, "C", "south"), (77, 16, "C", "south")), lamps=[(55, 16), (68, 15), (80, 16)])
        self.furnish("loading_dock", north="90:GG 95:JJ 100:C 105:GG", south="91:C 95:L 103:L 107:C", east="3:J 7:G",
                     inside=((95, 6, "GG", "south"), (103, 6, "C", "south")), points=((92, 4), (100, 8), (108, 4), (98, 3)),
                     lamps=[(94, 6), (104, 6)])
        self.furnish("warehouse", north="89:HH 95:L 98:C 103:HH 108:C", south="89:HH 94:C 100:L 105:HH",
                     west="18:HH 22:L 26:HH 33:C", east="16:HH 21:C 25:HH 31:L",
                     inside=((92, 18, "HHHH", "south"), (99, 18, "HHHH", "south"), (106, 18, "HHH", "south"),
                             (92, 24, "HHHH", "south"), (99, 24, "C", "south"), (103, 24, "HHHH", "south"),
                             (92, 30, "HHH", "south"), (98, 30, "HHHH", "south"), (105, 30, "C", "south")),
                     points=((90, 15), (97, 21), (104, 21), (90, 27), (101, 27), (109, 27), (94, 34), (103, 34), (109, 15)),
                     lamps=[(94, 15), (104, 15), (95, 27), (104, 27), (99, 35)])
        self.furnish("store_office", north="89:I 95:DD", south="89:L 92:S 95:C", points=((91, 43), (96, 42)), lamps=[(93, 42)])
        self.furnish("paint_store", north="100:GG 106:JJ 109:G", south="100:L 103:GG 107:C", points=((101, 42), (108, 42)), lamps=[(104, 42)])
        self.furnish("packing_room", north="96:TT 101:C 108:L", south="89:C 92:TT 96:S 100:TT 105:L 108:C",
                     inside=((98, 50, "TT", "south"),), points=((91, 50), (103, 50), (109, 50)), lamps=[(95, 50), (104, 50)])

    # --- В «Литейный цех»: the casting hall --------------------------------------------------------------------------

    def hall(self) -> None:
        m = self.m
        g, u, t = L0, L1, L2
        # The floor of the hall: one room over the whole bay; over the bay (south of the north catwalk) the air goes up
        # through both upper levels to the roof.
        self.carve("casting_hall", g, 35, 21, 87, 46, "Литейный зал", "Casting hall", SHOP, "casting_hall", "c")
        m.fill(35, u, 24, 87, ROOF - 1, 46, AIR)
        # The west bay under the west catwalk, open onto the hall.
        self.carve("hall_west_bay", g, 25, 35, 33, 39, "Западный пролёт", "West bay", SHOP, "west_bay", "c")
        m.fill(34, g + 1, 35, 34, g + 3, 39, AIR)
        m.fill(34, g, 35, 34, g, 39, SHOP)
        for z in range(35, 40):
            self.keep_free.update({(33, g, z), (35, g, z)})
        # Under the mezzanine along the south wall: the rooms of the shop behind sheet-steel partitions.
        self.carve("core_shop", g, 35, 48, 45, 53, "Стержневая", "Core shop", CONCRETE, "core_shop", "c")
        self.carve("passage_airlock", g, 47, 48, 49, 53, "Проход к шлюзу", "Way to the airlock", SHOP, "airlock_passage", "c")
        self.carve("fettling", g, 51, 48, 61, 53, "Обрубная", "Fettling shop", SHOP, "fettling_shop", "c")
        self.carve("drying_oven", g, 63, 48, 73, 53, "Сушило", "Drying oven", CONCRETE, "drying_oven", "c")
        self.carve("hall_store", g, 75, 48, 87, 53, "Кладовая цеха", "Shop store", CONCRETE, "shop_store", "c")
        for x in (34, 46, 50, 62, 74):
            m.fill(x, g + 1, 48, x, g + H, 53, SHEET)
        m.fill(35, g + 1, 47, 87, g + H, 47, SHEET)
        # The pattern store under the north-west stair tower (its ceiling is the tower's lower floor).
        self.carve("pattern_store", g, 25, 21, 33, 33, "Модельная", "Pattern store", WOOD, "pattern_store", "c")
        m.fill(34, g + 1, 21, 34, g + H, 34, SHEET)
        # Doors of the shop rooms (single: no way for the Stoker).
        for x, z, facing in ((40, 47, "north"), (56, 47, "north"), (68, 47, "north"), (80, 47, "north"), (84, 47, "north"),
                             (29, 34, "south"), (34, 28, "east"), (46, 51, "west"), (62, 51, "east")):
            self.door(g, x, z, facing)
        # The way to the airlock: a double door off the hall, the airlock's own door at its south end (opened by the key).
        m.fill(47, g + 1, 47, 49, g + H, 47, AIR)
        for x in (47, 48, 49):
            m.set(x, g, 47, SHOP)
            self.keep_free.add((x, g, 47))
        self.stair_tower("stairs_hall", 25, 41, g, u, "Лестница цеха", "Shop stairs", strip_east=True, kind="fire", dept="c")
        self.stair_tower("stairs_crane", 25, 21, u, t, "Лестница к крану", "Crane stairs", strip_east=True, kind="fire", dept="c")
        self.door(g, 34, 44, "east")
        self.door(g, 32, 40, "south")
        self.columns()
        self.catwalks()
        self.cupola_and_pit()
        self.crane()
        self.furniture_hall()

    def columns(self) -> None:
        """
        The columns of the crane runway along both edges of the bay, brick up to the roof; on the side of some of them,
        at the height of the aisles' ceilings, a lamp — the light of the bay floor is pools round the columns, under the
        bridge and at the cupola, the dark between them.
        """
        m = self.m
        g = L0
        for z, xs in ((24, (40, 48, 56, 66, 76, 84)), (46, (42, 50, 58, 66, 76, 86))):
            for x in xs:
                if m.get(x, g + 1, z) != AIR or (x, g, z) in self.keep_free:
                    raise ValueError(f"a column at {x} {z} lands on {m.get(x, g + 1, z)}")
                m.fill(x, g + 1, z, x, ROOF - 1, z, BRICK)
        for x, z in ((40, 25), (56, 25), (76, 25), (42, 45), (50, 45), (58, 45), (66, 45), (76, 45), (86, 45)):
            self.lamp(x, g, z, y=g + H)

    def catwalks(self) -> None:
        """The steel walks of the hall: the north catwalk and the bridge on the upper level, the mezzanine over the south rooms,
        the west catwalk between the stair towers; the top catwalk with the crane's cab on the top level."""
        m = self.m
        u, t = L1, L2
        # The north catwalk: three wide over the north aisle, a railing on its edge.
        self.carve("catwalk_north", u, 35, 21, 87, 23, "Северные мостки", "North catwalk", METAL, "catwalk", "c")
        self.railing(u, 35, 23, 58, 23)
        self.railing(u, 63, 23, 87, 23)
        # The bridge across the bay (x 59..62): railings on both sides, the walk between.
        self.carve("bridge", u, 59, 24, 62, 46, "Мост через пролёт", "Bridge over the bay", METAL, "bridge", "c")
        self.railing(u, 59, 24, 59, 46)
        self.railing(u, 62, 24, 62, 46)
        # The mezzanine over the south rooms (their roof is its floor), a railing on its north edge.
        self.carve("mezzanine", u, 35, 47, 87, 53, "Антресоль", "Mezzanine", METAL, "mezzanine", "c")
        self.railing(u, 35, 47, 58, 47)
        self.railing(u, 63, 47, 87, 47)
        # The west catwalk between the towers.
        self.carve("catwalk_west", u, 25, 35, 33, 39, "Западные мостки", "West catwalk", METAL, "catwalk", "c")
        self.railing(u, 34, 35, 34, 39)
        self.door(u, 32, 34, "south")
        self.door(u, 32, 40, "south")
        self.door(u, 34, 22, "east")
        self.door(u, 34, 48, "east")
        # The top catwalk and the cab of the crane at its east end.
        self.carve("catwalk_top", t, 35, 21, 54, 23, "Верхние мостки", "Top catwalk", METAL, "catwalk", "c")
        self.railing(t, 35, 23, 54, 23)
        self.carve("crane_cab", t, 56, 21, 60, 23, "Кабина крана", "Crane cab", METAL, "crane_cab", "c")
        m.fill(55, t + 1, 21, 55, t + H, 23, SHEET)
        m.fill(61, t + 1, 21, 61, t + H, 23, SHEET)
        m.fill(56, t + 3, 24, 60, t + H, 24, SHEET)
        m.fill(56, t + 1, 24, 60, t + 2, 24, BARS_X)
        m.fill(56, t, 24, 60, t, 24, METAL)
        self.door(t, 55, 22, "east")
        self.door(t, 34, 22, "east")

    def cupola_and_pit(self) -> None:
        """The cupola against the east wall, its tap hole facing west; the trough of slag to the mould pit; the pour's lever
        and signal lamp on the pouring platform beside it."""
        m = self.m
        g = L0
        # The shaft of the cupola: brick round a steel shell, up to the roof.
        m.fill(85, g + 1, 33, 87, ROOF - 1, 37, BRICK)
        m.fill(85, g + 1, 34, 85, g + 3, 36, SHEET)
        m.set(85, g + 1, 35, AIR)
        m.object("cupola", 85, g + 2, 35, "polnoch:cupola[facing=west,lit=false]", "trial.polnoch.rust_foundry.object.cupola")
        m.powered.add((85, g + 2, 35))
        # The trough of the pour along the floor to the pit, crusted with slag.
        for x in range(80, 85):
            m.set(x, g + 1, 35, "zone:slag")
            m.undressed.add((x, g + 1, 35))
        # The mould pit: four by four, its floor sand (the flasks go in here).
        m.zone("mold_pit", 75, g + 1, 33, 78, g + 2, 37)
        # The pour: the lever on the pouring platform north of the trough, the signal lamp in the cupola's brick over the tap.
        m.object("pour_lever", 83, g + 1, 32, "minecraft:lever[face=floor,facing=south,powered=false]",
                 "trial.polnoch.rust_foundry.object.pour_lever")
        m.object("pour_lamp", 84, g + 3, 34, "polnoch:signal_lamp[lit=false]", "trial.polnoch.rust_foundry.object.pour_lamp")
        m.set(84, g + 3, 34, "polnoch:signal_lamp[lit=false]")
        m.object("ladle", 82, g + 1, 33, "polnoch:ladle[facing=south,full=false]")
        m.slot("key", 76, g + 1, 35)

    def crane(self) -> None:
        """The crane: its console in the cab, the places of the six flasks on the floor of the bay (3 of them by the seed)."""
        m = self.m
        g, t = L0, L2
        m.object("crane_console", 58, t + 1, 21, "zone:counter", "trial.polnoch.rust_foundry.object.crane_console")
        for x, z in ((40, 26), (52, 42), (66, 27), (70, 42), (46, 34), (56, 30)):
            m.slot("flask", x, g + 1, z)
        # Where the crane sets the three flasks down round the place of the key in the mould pit, and its hook over the bay.
        for index, (x, z) in enumerate(((75, 35), (77, 35), (76, 34)), start=1):
            m.object(f"pit_{index}", x, g + 1, z)
        m.object("crane_hook", 66, g + 4, 36, "polnoch:crane_hook")

    def furniture_hall(self) -> None:
        g, u = L0, L1
        self.furnish("casting_hall",
                     inside=((36, 25, "C", "south"), (44, 24, "mm", "south"), (50, 24, "C", "south"), (54, 25, "GG", "south"),
                             (63, 24, "C", "south"), (72, 24, "mm", "south"), (78, 25, "L", "south"), (82, 24, "C", "south"),
                             (37, 31, "m", "south"), (42, 30, "C", "south"), (50, 32, "JJ", "south"), (64, 32, "C", "south"),
                             (68, 35, "m", "south"), (72, 31, "L", "east"), (37, 39, "C", "south"), (42, 41, "mm", "south"),
                             (48, 39, "J", "south"), (54, 37, "C", "south"), (64, 40, "L", "south"), (72, 38, "C", "south"),
                             (80, 41, "C", "south"), (83, 44, "J", "south"), (37, 45, "L", "south"), (54, 45, "C", "south"),
                             (64, 45, "C", "south"), (77, 44, "m", "south"), (75, 26, "C", "south"), (49, 27, "L", "south"),
                             (66, 38, "C", "south")),
                     points=((38, 28), (47, 28), (57, 26), (68, 29), (78, 28), (84, 28), (40, 36), (51, 36), (60, 36),
                             (70, 36), (79, 39), (44, 44), (58, 43), (69, 44), (86, 44)),
                     lamps=[(60, 27), (61, 38), (44, 30), (72, 38)])
        self.furnish("hall_west_bay", north="25:C 30:G", south="25:L 27:C", points=((27, 37), (31, 37)), lamps=[(29, 37)])
        self.furnish("pattern_store", north="25:HHH 29:HHH", south="25:HH 30:C", west="24:H 27:H 30:H", east="",
                     inside=((27, 26, "HH", "south"), (27, 29, "HH", "south")), points=((26, 23), (31, 25), (31, 31), (26, 32)),
                     lamps=[(29, 27)])
        self.furnish("core_shop", north="", south="35:TT 39:TT 43:L", west="49:I", inside=((37, 50, "TT", "south"),),
                     points=((36, 49), (44, 50), (41, 52)), lamps=[(40, 50)])
        self.furnish("passage_airlock", points=((48, 49), (48, 52)), lamps=[(48, 51)])
        self.furnish("fettling", south="51:KK 55:C 58:KK", inside=((53, 50, "mm", "south"),), points=((52, 49), (60, 49), (57, 51)),
                     lamps=[(56, 50)])
        self.furnish("drying_oven", south="63:L 66:GG 70:C", inside=((65, 50, "GG", "south"), (69, 50, "G", "south")), points=((64, 49), (72, 49)),
                     lamps=[(68, 51)])
        self.furnish("hall_store", south="75:HH 79:C 83:HH 86:L", inside=((77, 50, "HH", "south"), (82, 50, "C", "south")),
                     points=((76, 49), (86, 49), (80, 52)), lamps=[(80, 49)])
        self.furnish("catwalk_north", north="40:C 52:L 70:C 80:L", points=((37, 22), (48, 22), (57, 22), (66, 22), (76, 22), (86, 22)),
                     lamps=[(44, 21), (56, 21), (70, 21), (82, 21)])
        self.furnish("bridge", inside=((61, 35, "C", "west"),), points=((60, 27), (60, 36), (60, 43)), lamps=[(60, 35)])
        self.furnish("mezzanine", south="38:C 45:L 52:C 66:L 74:C 83:L", inside=((48, 49, "C", "south"), (58, 49, "C", "south"), (70, 49, "C", "south"), (80, 49, "C", "south")),
                     points=((37, 50), (44, 49), (54, 50), (64, 50), (72, 52), (84, 50)), lamps=[(42, 51), (56, 51), (70, 51), (82, 51)])
        self.furnish("catwalk_west", north="25:C", south="25:L", points=((27, 37), (31, 37)), lamps=[(29, 37)])
        self.furnish("catwalk_top", north="40:C 50:L", points=((37, 22), (45, 22), (53, 22)), lamps=[(42, 21), (52, 21)])
        self.furnish("crane_cab", north="60:L", points=((57, 22),), lamps=[(59, 23)])

    def gates(self) -> None:
        """The gates into the hall, sealed until the boiler is lit (objects gate_*): two blocks wide but the upper one."""
        g, u = L0, L1
        self.double_door(g, 24, 36, "west", "sealed", "gate_a")
        self.door(u, 24, 37, "west", "sealed", name="gate_a_upper")
        self.double_door(g, 44, 20, "south", "sealed", "gate_b")
        self.double_door(g, 66, 20, "south", "sealed", "gate_g")
        self.double_door(g, 88, 30, "west", "sealed", "gate_d")

    # --- The airlock and the way out ----------------------------------------------------------------------------------

    def exit_way(self) -> None:
        m = self.m
        g = L0
        self.carve("airlock", g, 46, 55, 50, 58, "Шлюз", "Airlock", METAL, "airlock", "exit")
        self.carve("exit_tunnel", g, 47, 60, 49, 64, "Тоннель к воротам", "Tunnel to the gate", CONCRETE, "exit_tunnel", "exit")
        self.door(g, 48, 54, "south", "sealed", name="airlock_inner")
        self.door(g, 48, 59, "south", "sealed", name="airlock_outer")
        m.zone("exit", 47, g + 1, 62, 49, g + 2, 64)
        m.zone("airlock_zone", 46, g + 1, 55, 50, g + 2, 58)
        # The lock of the airlock on the hall's side, by its door: the cast key goes in here.
        m.object("airlock_lock", 47, g + 2, 53, "polnoch:signal_lamp[lit=false]", "trial.polnoch.rust_foundry.object.airlock_lock")
        # Where the Stoker stands up for the last chase (the scene steam: enemy_hunt): the floor of the airlock passage.
        m.object("stoker_hunt", 48, g + 1, 50)
        self.furnish("airlock", north="", south="", points=((47, 56), (49, 57)), lamps=[(48, 56)])
        self.furnish("exit_tunnel", points=((48, 61),), lamps=[])

    # --- The tower of stairs, with its strip on the side of the hall -------------------------------------------------

    def stair_tower(self, name: str, x0: int, z0: int, low: int, high: int, ru: str, en: str, strip_east: bool, kind: str,
                    dept: str) -> None:
        """
        The stairwell of the hospital (WhiteHospital.stairwell_between), its strip on the west side or (`strip_east`) on the
        east, where the hall is: nine blocks wide (x0..x0+8), thirteen long (z0..z0+12). The flights of half steps are two
        wide; doors open onto the strip.
        """
        m = self.m
        step, step_slab, railing = self.STAIR_KINDS[kind]

        def at(u: int, v: int) -> tuple[int, int]:
            return (x0 + 8 - u if strip_east else x0 + u), z0 + v

        (low_ru, low_en), (high_ru, high_en) = self.level_name(low), self.level_name(high)
        self.room(f"{name}_lower", low, x0, z0, x0 + 8, z0 + 12, f"{ru}, {low_ru}", f"{en}, {low_en}", SLAB)
        self.room(f"{name}_upper", high, x0, z0, x0 + 8, z0 + 12, f"{ru}, {high_ru}", f"{en}, {high_en}", SLAB)
        for part in ("lower", "upper"):
            self.catalogue(f"{name}_{part}", "stairs", dept)

        def column(u: int, v: int, top: float) -> None:
            x, z = at(u, v)
            whole = int(top)
            if whole >= 1:
                m.fill(x, low + 1, z, x, low + whole, z, step)
            first = low + whole + 1
            if top > whole:
                m.set(x, first, z, step_slab)
                first += 1
            m.fill(x, first, z, x, high + H, z, AIR)

        for u in (7, 8):
            for v, top in ((9, 0.5), (8, 1.0), (7, 1.5), (6, 2.0)):
                column(u, v, top)
        for u in range(4, 9):
            for v in (4, 5):
                column(u, v, 2.5)
        for u in (4, 5):
            for v, top in ((6, 3.0), (7, 3.5), (8, 4.0), (9, 4.5)):
                column(u, v, top)

        def wall_column(x: int, z: int) -> None:
            for base in (low, high):
                m.set(x, base, z, SLAB)
                m.set(x, base + 1, z, BRICK)
                m.fill(x, base + 2, z, x, base + H, z, BRICK)

        for u, rows in ((3, range(4, 10)), (6, range(6, 10))):
            for v in rows:
                wall_column(*at(u, v))
        for u in range(4, 9):
            x, z = at(u, 3)
            m.set(x, low + 1, z, BRICK)
            m.fill(x, low + 2, z, x, low + H, z, BRICK)
            m.set(x, high + 1, z, railing)
        for u in (7, 8):
            x, z = at(u, 10)
            m.set(x, high + 1, z, railing)
        x, z = at(7, 0)
        m.fill(x, low + 1, z, x, low + 2, z, BARREL)
        x, z = at(8, 0)
        self.niches += 1
        m.zone(f"niche_{self.niches}", x, low + 1, z, x, low + 2, z)
        for base in (low, high):
            x, z = at(1, 6)
            self.night_light(x, base + H, z)
            x, z = at(5, 11)
            self.night_light(x, base + H, z)
            self.points(base, at(1, 2), at(1, 10), at(5, 11), at(5, 1))

    # --- What a team searches and crawls through -------------------------------------------------------------------

    def containers(self) -> None:
        """Supply boxes, lockers of the workers' things, first-aid kits and strongboxes — most of them by the main way."""
        g, u = L0, L1
        for room, base, x, z, code, facing in (
                ("corridor_a", g, 13, 32, "S", "west"), ("corridor_a", g, 11, 47, "S", "east"), ("checkpoint", g, 9, 39, "S", "west"),
                ("checkpoint", g, 9, 46, "N", "west"), ("locker_room", g, 9, 32, "N", "west"), ("first_aid", g, 9, 24, "M", "west"),
                ("canteen", g, 9, 52, "S", "west"), ("hall_gate", g, 23, 39, "S", "west"), ("time_office", g, 15, 44, "N", "east"),
                ("switch_room", g, 23, 51, "X", "west"), ("corridor_a_upper", u, 13, 25, "S", "west"), ("office", u, 9, 25, "N", "west"),
                ("red_corner", u, 9, 37, "S", "west"), ("accounting", u, 9, 46, "N", "west"), ("foreman", u, 23, 39, "X", "west"),
                ("design_office", u, 23, 44, "S", "west"), ("coal_store", g, 13, 4, "S", "west"), ("boiler_hall", g, 37, 6, "S", "west"),
                ("boiler_hall", g, 15, 9, "N", "east"), ("stoker_den", g, 47, 2, "X", "west"), ("boiler_store", g, 39, 9, "S", "east"),
                ("ash_room", g, 9, 17, "S", "west"),
                ("pump_room", g, 21, 18, "N", "west"), ("boiler_office", g, 29, 17, "M", "west"), ("water_room", g, 39, 17, "S", "west"),
                ("scrap_yard", g, 63, 3, "S", "west"), ("scrap_yard", g, 49, 10, "X", "east"), ("tool_crib", g, 73, 3, "X", "west"),
                ("qc_lab", g, 87, 4, "N", "west"), ("qc_lab", g, 75, 9, "M", "east"), ("conveyor_gallery", g, 63, 13, "S", "south"),
                ("conveyor_gallery", g, 74, 19, "S", "north"), ("loading_dock", g, 110, 9, "S", "west"), ("loading_dock", g, 89, 5, "N", "east"),
                ("warehouse", g, 110, 19, "S", "west"), ("warehouse", g, 89, 21, "S", "east"), ("warehouse", g, 110, 34, "X", "west"),
                ("store_office", g, 97, 40, "N", "west"), ("paint_store", g, 110, 43, "S", "west"), ("packing_room", g, 110, 49, "S", "west"),
                ("casting_hall", g, 36, 21, "S", "south"), ("casting_hall", g, 60, 21, "S", "south"), ("casting_hall", g, 87, 26, "S", "west"),
                ("casting_hall", g, 87, 44, "X", "west"), ("casting_hall", g, 46, 46, "S", "north"), ("hall_west_bay", g, 31, 39, "S", "north"),
                ("pattern_store", g, 33, 23, "N", "west"), ("core_shop", g, 35, 51, "S", "east"), ("fettling", g, 61, 49, "N", "west"),
                ("drying_oven", g, 73, 51, "S", "west"), ("hall_store", g, 87, 51, "X", "west"), ("passage_airlock", g, 49, 52, "S", "west"),
                ("catwalk_north", u, 44, 21, "S", "south"), ("catwalk_north", u, 74, 21, "S", "south"), ("mezzanine", u, 60, 53, "S", "north"),
                ("mezzanine", u, 87, 52, "N", "west"), ("catwalk_top", u + 5, 47, 21, "S", "south")):
            self.piece(base, x, z, code, facing, room)

    def ducts(self) -> None:
        """Short crawl holes through walls between rooms of one department: a player creeps through, nobody else fits."""
        g = L0
        self.duct("duct_a", g, 5, 27, 5, 27, [(5, 27)])
        self.duct("duct_b", g, 40, 18, 40, 18, [(40, 18)])
        self.duct("duct_d", g, 74, 9, 74, 9, [(74, 9)])
        self.duct("duct_c", g, 62, 49, 62, 49, [(62, 49)])
        self.duct("duct_c2", g, 46, 49, 46, 49, [(46, 49)])

    def tripwires(self) -> None:
        """Places for the tripwires: across the corridors and the walks, in the first cell past a door."""
        g, u, t = L0, L1, L2
        for z in (24, 33, 42, 51):
            self.tripwire(g, 11, z, 13, z)
        for z in (24, 34, 47):
            self.tripwire(u, 11, z, 13, z)
        for x in (8, 22, 30, 38):
            self.tripwire(g, x, 13, x, 14)
        for x in (12,):
            self.tripwire(g, x - 1, 17, x + 1, 17)
        for x in (54, 64, 76, 86):
            self.tripwire(g, x, 15, x, 17)
        for x in (46, 58, 76, 84):
            self.tripwire(u, x, 21, x, 22)
        for z in (30, 40):
            self.tripwire(u, 60, z, 61, z)
        for x in (42, 56, 64, 78):
            self.tripwire(u, x, 48, x, 52)
        self.tripwire(t, 44, 21, 44, 22)
        self.tripwire(g, 47, 50, 49, 50)
        self.tripwire(u, 30, 36, 30, 38)

    # --- The patrols ----------------------------------------------------------------------------------------------------

    def route(self, name: str, base: int, *cells: tuple[int, int] | tuple[int, int, int]) -> None:
        points = []
        for cell in cells:
            if len(cell) == 3:
                x, z, level = cell
                points.append([x, level + 1, z])
            else:
                x, z = cell
                points.append([x, base + 1, z])
        self.m.routes[name] = points

    def patrols(self) -> None:
        """
        The workers' rounds (orderlies in the look of the zone): each in its zone of the chain — А with Б (one zone before
        the boiler), Г, the floor of the hall and its walks; the Stoker's routes are two blocks wide everywhere.
        """
        g, u, t = L0, L1, L2
        self.route("ab_round", g, (30, 14), (44, 14), (44, 17), (40, 14), (12, 14), (12, 18), (12, 24), (12, 31), (5, 33),
                   (12, 41), (5, 42), (12, 50), (5, 51), (12, 50), (18, 50), (12, 43), (19, 43), (12, 37), (19, 37), (12, 28), (12, 18), (12, 14))
        self.route("a_upper", u, (12, 22), (5, 24), (12, 27), (5, 35), (12, 38), (19, 38), (12, 45), (5, 45), (12, 51), (5, 51),
                   (12, 51), (19, 48), (12, 45), (12, 33))
        self.route("b_boiler", g, (24, 7), (33, 8), (35, 4), (26, 9), (14, 6), (8, 6), (4, 9), (6, 13), (18, 14), (18, 17), (18, 14),
                   (26, 14), (26, 17), (34, 17), (34, 14), (43, 13), (43, 9), (43, 13), (33, 13))
        self.route("d_gallery", g, (56, 16), (56, 9), (60, 4), (52, 4), (56, 9), (56, 16), (69, 16), (80, 16), (81, 8),
                   (85, 4), (80, 16), (86, 16), (69, 16))
        self.route("d_store", g, (96, 15), (101, 6), (108, 4), (92, 9), (96, 15), (96, 21), (102, 27), (108, 22), (102, 33), (96, 33),
                   (93, 42), (90, 50), (100, 50), (108, 50), (106, 42), (102, 36), (90, 27), (96, 21))
        self.route("c_floor", g, (40, 28), (54, 28), (68, 29), (80, 28), (82, 37), (80, 43), (68, 43), (54, 41), (40, 43), (36, 36),
                   (29, 37), (36, 36), (47, 36), (62, 36), (71, 36), (56, 22), (40, 22))
        self.route("c_upper", u, (38, 22), (50, 22), (60, 22), (60, 30), (61, 40), (60, 49), (50, 50), (40, 50), (36, 49), (32, 46),
                   (32, 37), (29, 37), (32, 27), (32, 22, t), (40, 22, t), (52, 22, t), (40, 22, t), (32, 22, t), (32, 27), (36, 22),
                   (70, 22), (84, 22), (84, 49), (70, 51), (60, 49), (61, 30))
        self.route("stoker_den", g, (44, 3), (36, 4), (24, 8), (14, 6), (24, 8), (36, 4))
        self.route("stoker_hall", g, (44, 28), (60, 27), (76, 28), (82, 40), (66, 42), (50, 43), (38, 40), (40, 30))
        self.route("stoker_boiler", g, (44, 18), (44, 14), (30, 13), (20, 13), (8, 13), (6, 7), (14, 6), (24, 7), (34, 7), (24, 7),
                   (14, 6), (6, 7), (8, 13), (30, 13), (44, 14))
        self.route("stoker_store", g, (52, 16), (66, 16), (84, 16), (94, 16), (100, 22), (94, 16), (84, 16), (66, 16))

    # --- The steam lines, the pipes ---------------------------------------------------------------------------------

    def steam_lines(self) -> None:
        """
        The valves of the steam line on the walls (objects steam_*): the Stoker opens them to fill a part of the shop with
        steam, players open and close them by hand. Pipes along the walls at the height of a hand — knocked on, heard by
        the Stoker wherever he is.
        """
        g = L0
        valves = ((40, 2, 21, "south"), (72, 2, 21, "south"), (87, 2, 26, "west"), (70, 2, 46, "north"), (52, 2, 46, "north"),
                  (35, 2, 40, "east"), (27, 2, 11, "north"), (9, 2, 1, "south"), (46, 2, 13, "south"), (104, 2, 13, "south"),
                  (58, 2, 13, "south"), (12, 2, 53, "north"))
        for index, (x, y, z, facing) in enumerate(valves, start=1):
            dx, dz = DIRS[facing]
            if kind(self.m.get(x - dx, y, z - dz)) != "full":
                raise ValueError(f"steam_{index}: no wall behind {x} {y} {z}")
            self.m.object(f"steam_{index}", x, y, z, f"polnoch:steam_valve[facing={facing},open=false]",
                          "trial.polnoch.rust_foundry.object.steam")
        for x1, x2, y, z, facing in ((44, 58, 3, 21, "south"), (68, 84, 3, 21, "south"), (2, 10, 3, 13, "south"), (16, 30, 3, 14, "north"),
                                     (52, 62, 3, 19, "north"), (74, 84, 3, 19, "north"), (90, 98, 3, 13, "south"), (12, 13, 3, 21, "south")):
            dx, dz = DIRS[facing]
            for x in range(x1, x2 + 1):
                if self.m.get(x, y, z) == AIR and kind(self.m.get(x - dx, y, z - dz)) == "full":
                    self.m.set(x, y, z, f"polnoch:pipes[facing={facing}]")
                    self.m.undressed.add((x, y, z))

    # --- The story, the way, the names -------------------------------------------------------------------------------

    def notes(self) -> None:
        """
        The papers of the shop on lecterns (objects note_1..4, read through the trial's script): the gatekeeper's log at
        the time office, the boiler-house log, the foreman's order, the Stoker's own scrawl in his den.
        """
        m = self.m
        g, u = L0, L1
        for name, x, y, z, facing in (("note_1", 22, g + 1, 42, "west"), ("note_2", 28, g + 1, 18, "north"),
                                      ("note_3", 20, u + 1, 38, "north"), ("note_4", 46, g + 1, 3, "west")):
            if m.get(x, y, z) != AIR or (x, y - 1, z) in self.keep_free:
                raise ValueError(f"{name}: the lectern at {x} {y} {z} lands on {m.get(x, y, z)}")
            m.object(name, x, y, z, LECTERN.format(facing=facing), "trial.polnoch.rust_foundry.object.note")

    def wayfinding(self) -> None:
        """
        How a team finds its way in the shop (BIBLE, «Нормы карты»): painted lanes on the floor in the colour of where
        they lead (ochre to the boilers, blue into the shop to the mould pit, grey to the store, red out through the
        airlock), the letter of each department at its entrance, pointers at the forks, a plan of evacuation in every
        department; red lamps of the alarm at the stairs and along the way out; the workers' scrawls by what they warn of.
        """
        g, u, t = L0, L1, L2
        # The lanes.
        self.stripe(g, "ochre", (8, 43), (12, 42), (12, 22), (12, 17), (12, 14), (25, 14), (25, 9))
        self.stripe(g, "blue", (27, 13), (44, 13), (44, 18), (45, 24), (52, 29), (72, 29), (74, 32))
        self.stripe(g, "gray", (36, 14), (47, 14), (52, 16), (86, 16), (92, 16), (100, 21), (100, 34))
        self.stripe(g, "red", (74, 38), (62, 42), (49, 44), (48, 48), (48, 53), (48, 57), (48, 63))
        self.stripe(u, "green", (12, 22), (12, 52))
        # The letters of the departments at their entrances.
        self.wall_sign(g, 13, 28, "west", "dept_rust_a", y=g + 3)
        self.wall_sign(g, 14, 13, "south", "dept_rust_b")
        self.wall_sign(g, 47, 21, "south", "dept_rust_c")
        self.wall_sign(g, 50, 13, "south", "dept_rust_d")
        # Pointers at the forks.
        self.way_sign(g, 11, 25, "east", "boiler", (12, 20), y=g + 3)
        self.way_sign(g, 38, 13, "south", "store", (49, 14))
        self.way_sign(g, 54, 46, "north", "airlock", (48, 50), y=g + 3)
        self.way_sign(u, 36, 21, "south", "stairs", (34, 22))
        self.way_sign(u, 64, 21, "south", "stairs", (34, 22))
        self.way_sign(u, 40, 53, "north", "stairs", (34, 48))
        # The plans of evacuation (objects evac_*: read, each says where one is, where the stairs and the airlock are).
        for name, base, x, z, facing in (("evac_a", g, 13, 34, "west"), ("evac_b", g, 38, 14, "north"), ("evac_c", g, 28, 39, "north"),
                                         ("evac_d", g, 70, 19, "north"), ("evac_c2", u, 56, 53, "north")):
            self.wall_poster(base, x, z, facing, "evacuation")
            self.m.object(name, x, base + 2, z, None, "trial.polnoch.rust_foundry.object.evacuation")
        # The posters of the shop: the rules of safety, the card of the crane in its cab.
        self.wall_poster(g, 65, 13, "south", "safety")
        self.wall_poster(u, 81, 53, "north", "safety")
        self.wall_poster(t, 60, 22, "west", "crane_manual")
        # The workers' scrawls: by the pipes, by the boilers, on the way to the crane, by the cupola.
        self.wall_sign(g, 28, 13, "south", "note_pipes")
        self.wall_sign(g, 23, 11, "north", "note_heat")
        self.wall_sign(t, 36, 21, "south", "note_crane")
        self.wall_sign(g, 87, 38, "west", "note_pour")
        # The red lamps: before the doors of the stair towers, along the way out.
        for base, x, z in ((g, 12, 26), (u, 12, 26), (g, 31, 38), (u, 27, 38), (t, 36, 22), (g, 48, 49), (g, 49, 57), (g, 48, 63)):
            self.guide_lamp(base, x, z)
        # What is seen from afar: the boilers, the turnstiles, the cupola, the mould pit, the bridge over the bay, the cab of
        # the crane, the belts, the racks of the store, the heap of scrap.
        self.m.landmarks = [("boilers", (25, g + 2, 4)), ("coal_heaps", (7, g + 1, 6)), ("turnstiles", (7, g + 1, 42)),
                            ("cupola", (85, g + 2, 35)), ("mold_pit", (76, g + 1, 35)), ("bridge", (60, u, 35)),
                            ("crane_cab", (58, t + 1, 22)), ("conveyor", (68, g + 1, 16)), ("racks", (100, g + 2, 24)),
                            ("scrap", (56, g + 1, 6))]

    def zone_of(self, cell: tuple[int, int, int]) -> str:
        """The zone of the chain a cell is in: the start (А, Б, Г), the hall (В, opened by the fired boiler), the way out."""
        room = self.room_at(cell)
        return {"c": "c", "exit": "exit"}.get(self.departments.get(room) if room else None, "start")

    def numbered(self, room: str) -> bool:
        """Whether a room of the foundry has a number on its door (a way, a hall crossed as a way, the way out have none)."""
        return not room.startswith(WAY_PREFIXES) and room not in WAY_ROOMS and self.departments.get(room) in DEPARTMENT_TAGS \
            and self.departments.get(room) != "exit"

    def number_rooms(self) -> None:
        """The number of every numbered room in its department: floor by floor, from the north and the west."""
        m = self.m
        numbers: dict[str, int] = {}
        for dept in sorted({d for d in m.departments.values() if d in DEPARTMENT_TAGS and d != "exit"}):
            rooms = [room for room, d in m.departments.items() if d == dept and room in m.rooms and self.numbered(room)]
            for number, room in enumerate(sorted(rooms, key=lambda r: (m.rooms[r][0], m.rooms[r][2], m.rooms[r][1], r)), start=1):
                numbers[room] = number
        m.numbers = numbers

    def name_rooms(self) -> None:
        """
        Every room gets its name after the tag of its department (and its number, if it has one): «Б-3 · Насосная»; no two
        rooms are called the same, and no name is wider than the team's panel shows whole.
        """
        names = {}
        for room in self.m.rooms:
            ru, en = DEPARTMENT_TAGS[self.m.departments[room]]
            body_ru, body_en = self.names[room]
            number = self.m.numbers.get(room)
            if number is None:
                names[room] = (f"{ru} · {body_ru}", f"{en} · {body_en}")
            else:
                names[room] = (f"{ru}-{number} · {unnumbered_name(body_ru)}", f"{en} {number} · {unnumbered_name(body_en)}")
        problems = []
        for index in (0, 1):
            seen: dict[str, str] = {}
            for room, both in names.items():
                if both[index] in seen:
                    problems.append(f"{room} and {seen[both[index]]} are both called «{both[index]}»")
                seen[both[index]] = room
                if name_width(both[index]) > NAME_WIDTH:
                    problems.append(f"«{both[index]}» is {name_width(both[index])} px wide, more than {NAME_WIDTH}")
        if problems:
            raise ValueError("room names: " + "; ".join(problems))
        self.names = names

    # --- The build ----------------------------------------------------------------------------------------------------

    def build(self) -> MapPlan:
        self.shell()
        self.block_b()
        self.block_a()
        self.block_d()
        self.hall()
        self.exit_way()
        self.gates()
        self.refresh_doors()
        self.containers()
        self.ducts()
        self.tripwires()
        self.patrols()
        self.steam_lines()
        self.notes()
        self.wayfinding()
        self.trap_places()
        self.hospital_trap_places()
        self.finishing()
        self.variant_doors()
        self.number_rooms()
        self.name_rooms()
        return self.m

    def finishing(self) -> None:
        """What the plan says of itself for tools/dress.py and maplib: departments, places, finishes, the norms of stage 24."""
        m = self.m
        missing = sorted(room for room in m.rooms if room not in self.departments or room not in self.places)
        if missing:
            raise ValueError(f"rooms without a department or a place of the catalogue: {missing}")
        m.departments = dict(self.departments)
        m.places = dict(self.places)
        m.finishes.update({room: FINISH_OF.get(room, "rust_stairs" if room.startswith("stairs") else None) for room in m.rooms})
        unfinished = sorted(room for room, finish in m.finishes.items() if finish is None)
        if unfinished:
            raise ValueError(f"rooms without a finish: {unfinished}")
        m.norms = dict(NORMS)


def build_rust_foundry() -> MapPlan:
    return RustFoundry().build()


def room_names() -> dict[str, tuple[str, str]]:
    foundry = RustFoundry()
    foundry.build()
    return foundry.names


# --- The logic of the zones ---------------------------------------------------------------------------------------

def check_zones(plan: MapPlan, seeded: bool = True) -> list[str]:
    """
    The chain of the scenario on the plan: before the boiler is lit, А, Б and Г (and the gallery) are reached and the hall
    is not; with the gates open, the hall; the airlock and the way out only once the airlock is opened; the coal heaps in
    Б, the flasks and the key in the hall; everything reached without a lock pick.
    """
    problems: list[str] = []
    gates = {tuple(entry["pos"]) for name, entry in plan.objects.items() if name.startswith("gate_")}
    gate_cells = set()
    for x, y, z in gates:
        gate_cells.update({(x, y, z), (x, y + 1, z)})
    airlock = {tuple(plan.objects[name]["pos"]) for name in ("airlock_inner", "airlock_outer")}
    airlock_cells = set()
    for x, y, z in airlock:
        airlock_cells.update({(x, y, z), (x, y + 1, z)})
    start = tuple(plan.spawns[0][:3])

    def walk(opened: set) -> dict:
        return Walker(plan, {"none", "boarded"}, opened=opened, one_way=True).reach(start)

    def room_of(cell: tuple[int, int, int]) -> str | None:
        x, y, z = cell
        best = None
        for room, (base, x1, z1, x2, z2) in plan.rooms.items():
            if x1 <= x <= x2 and z1 <= z <= z2 and base < y <= base + H:
                area = (x2 - x1 + 1) * (z2 - z1 + 1)
                if best is None or area < best[0]:
                    best = (area, room)
        return best[1] if best else None

    before = walk(set())
    hall_rooms = {room for room, dept in plan.departments.items() if dept == "c"}
    for cell in before:
        room = room_of(cell)
        if room in hall_rooms or plan.departments.get(room) == "exit":
            problems.append(f"zones: {room} is reached before the boiler is lit (at {list(cell)})")
            break
    for index in range(1, 5):
        coal = tuple(plan.objects[f"coal_{index}"]["pos"])
        if not any(abs(c[0] - coal[0]) + abs(c[2] - coal[2]) <= 2 and abs(c[1] - coal[1]) <= 1 for c in before):
            problems.append(f"zones: the coal heap coal_{index} is not reached at the start")
    boiler = tuple(plan.objects["boiler_1"]["pos"])
    if not any(abs(c[0] - boiler[0]) + abs(c[2] - boiler[2]) <= 2 and abs(c[1] - boiler[1]) <= 1 for c in before):
        problems.append("zones: the boiler is not reached at the start")
    lit = walk(gate_cells)
    for cell in lit:
        if plan.departments.get(room_of(cell)) == "exit":
            problems.append("zones: the airlock is reached before it is opened")
            break
    for slot in plan.slots.get("flask", []) + plan.slots.get("key", []):
        if not any(abs(c[0] - slot[0]) + abs(c[2] - slot[2]) <= 2 and abs(c[1] - slot[1]) <= 1 for c in lit):
            problems.append(f"zones: the slot {slot} is not reached once the hall is open")
    for name in ("crane_console", "pour_lever", "airlock_lock"):
        pos = tuple(plan.objects[name]["pos"])
        if not any(abs(c[0] - pos[0]) + abs(c[2] - pos[2]) <= 2 and abs(c[1] - pos[1]) <= 2 for c in lit):
            problems.append(f"zones: {name} is not reached once the hall is open")
    out = walk(gate_cells | airlock_cells)
    exit_box = plan.zones["exit"]
    if not any(exit_box[0] <= c[0] <= exit_box[3] and exit_box[2] <= c[2] <= exit_box[5] for c in out):
        problems.append("zones: the way out is not reached with the airlock open")
    if seeded:
        problems.extend(check_seed_doors(plan, zones=check_zones))
    return problems


def check_wide_routes(plan: MapPlan) -> list[str]:
    """
    The Stoker is wide (behavior.wide, EnemyPaths.Rules.wide): he stands only where a square of 2 x 2 is free and goes
    only through ways two blocks wide. Every point of his routes (stoker_*) stands so, and they are joined so.
    """
    walker = Walker(plan, {"none", "boarded", "sealed", "keycard", "locked", "bolted"})
    problems: list[str] = []

    def square(cell: tuple[int, int, int]) -> bool:
        x, y, z = cell
        for ox in (0, -1):
            for oz in (0, -1):
                cells = [(x + ox + a, y, z + oz + b) for a in (0, 1) for b in (0, 1)]
                heights = [walker.height(c) for c in cells]
                if all(h is not None for h in heights) and max(heights) - min(heights) <= 0.6:
                    return True
        return False

    for name, points in sorted(plan.routes.items()):
        if not name.startswith("stoker"):
            continue
        start = tuple(points[0])
        if not square(start):
            problems.append(f"wide: the first point of {name} {list(start)} has no free square of 2 x 2")
            continue
        seen = {start}
        queue = deque([start])
        while queue:
            cell = queue.popleft()
            x, y, z = cell
            for dx, dz in DIRS.values():
                nxt = walker.step(cell, dx, dz)
                if nxt is not None and nxt not in seen and square(nxt):
                    seen.add(nxt)
                    queue.append(nxt)
        for point in points[1:]:
            if tuple(point) not in seen:
                problems.append(f"wide: the point {point} of {name} is not reached by a wide body from its first point")

    # The scenario sends him from route to route (the den, the hall, the boilers, the store) and puts him in the airlock
    # passage for the last chase: from his den, every route and that place are reached by a wide body through plain
    # doors and the gates (open once the boiler is fired), with every door of the seed and the airlock shut — he opens
    # no lock and breaks no boards on his rounds (v0.7.0: a seed that locked a leaf of the den's double door kept him in).
    shut = set()
    for name, entry in plan.objects.items():
        if name.startswith("door_variant") or name in ("airlock_inner", "airlock_outer"):
            x, y, z = entry["pos"]
            shut.update({(x, y, z), (x, y + 1, z)})
    rounds = Walker(plan, {"none", "sealed"})

    def free_square(cell: tuple[int, int, int]) -> bool:
        x, y, z = cell
        for ox in (0, -1):
            for oz in (0, -1):
                cells = [(x + ox + a, y, z + oz + b) for a in (0, 1) for b in (0, 1)]
                heights = [None if c in shut else rounds.height(c) for c in cells]
                if all(h is not None for h in heights) and max(heights) - min(heights) <= 0.6:
                    return True
        return False

    if "stoker_den" in plan.routes:
        start = tuple(plan.routes["stoker_den"][0])
        seen = {start}
        queue = deque([start])
        while queue:
            cell = queue.popleft()
            for dx, dz in DIRS.values():
                nxt = rounds.step(cell, dx, dz)
                if nxt is not None and nxt not in shut and nxt not in seen and free_square(nxt):
                    seen.add(nxt)
                    queue.append(nxt)
        places = [(name, point) for name, points in sorted(plan.routes.items()) if name.startswith("stoker") for point in points]
        if "stoker_hunt" in plan.objects:
            places.append(("stoker_hunt", plan.objects["stoker_hunt"]["pos"]))
        for name, point in places:
            if tuple(point) not in seen:
                problems.append(f"wide: {name} {point} is not reached from the den by a wide body with the doors of the seed shut")
    return problems


# The crane carries a flask this high over the floor of its place (dev.polnoch.objective.CraneTask#HEIGHT), its hook a
# block over it.
CRANE_HEIGHT = 2


def crane_path(start: tuple[int, int, int], goal: tuple[int, int, int]) -> list[tuple[int, int, int]]:
    """
    The way of a flask on the crane's hook (dev.polnoch.objective.CraneTask#path, the same steps): up from its place by
    CRANE_HEIGHT, along x, along z, down to its place in the pit.
    """
    x, y, z = start
    height = y + CRANE_HEIGHT
    path = [(x, level, z) for level in range(y + 1, height + 1)]
    while x != goal[0]:
        x += 1 if goal[0] > x else -1
        path.append((x, height, z))
    while z != goal[2]:
        z += 1 if goal[2] > z else -1
        path.append((x, height, z))
    path += [(x, level, z) for level in range(height - 1, goal[1] - 1, -1)]
    return path


def check_crane(plan: MapPlan) -> list[str]:
    """Every flask goes from each of its places to each place in the pit through air, its hook a block over it."""
    problems: list[str] = []
    targets = [tuple(plan.objects[name]["pos"]) for name in sorted(plan.objects) if name.startswith("pit_")]
    if not targets:
        return ["crane: no places in the pit (objects pit_*)"]
    for slot in plan.slots.get("flask", []):
        for goal in targets:
            for cell in crane_path(tuple(slot), goal):
                for pos in (cell, (cell[0], cell[1] + 1, cell[2])):
                    if plan.get(*pos) != AIR:
                        problems.append(f"crane: the way of the flask from {list(slot)} to {list(goal)} runs into {plan.get(*pos)} at {list(pos)}")
                        break
                else:
                    continue
                break
    return problems
