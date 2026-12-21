"""«Архив «Тишина»» (polnoch:silence_archive): the archive of the Librarian (stage 17).

A state archive dug under the city: the readers come in at the top, the files lie at the bottom. It is built by the norms
of the hospital of stage 24 (BIBLE, «Нормы карты»: places of the catalogue, loops for a chase, cover, light, signs, places
of traps) from the zone set silence (oak, parquet, a limewashed vault; tools/dress.py dresses it).

    level   y (floor block)   what is there
    lower   0                 В «Хранилище» — the labyrinth of the main stacks, the mobile stacks on their rails, the special
                              store, the Librarian's room; Г «Экспедиция» — the hall of the pneumatic post, its compressor,
                              the sorting room, the foot of the service stairs
    middle  5                 А «Читальня» — the vestibule (the start), the reading hall two floors high, the issue desk, the
                              lecture hall; Б «Каталог» — the catalogue hall and the workshops; the landing of the service
                              stairs
    upper   10                the gallery round the reading hall, the offices; the gatehouse and the tunnel out

The scenario opens the way forward; a lock pick never does:

    1 «Каталог»        four request slips (4 of 10 places on the tables of А and Б), each with a shelf mark — a year and a
                       letter; the year finds the cabinet of the catalogue, the letter its drawer (objects drawer_<c>_<l>)
    2 «Дела»           the cards open the vault (objects gate_*) and light the archive; four files in the mobile stacks, in
                       the aisles the cards name: a row is moved by its wheel, loudly (zones bay_<n>, dev.polnoch.trial.RoundArchive)
    3 «Пневмопочта»    the files into the stations of the post (objects post_a, post_b, post_d); the dispatch opens (gate_post)
    4 «Закрытие»       the service stairs up to the gatehouse and out (zone exit), the lights going out hall after hall

check_zones plays the chain on the plan; check_bays, check_collapses, check_creaks and check_post keep the archive's own
things from ever shutting a way.
"""

from __future__ import annotations

from collections import deque

from maplib import (AIR, DIRS, NEIGHBOURS, MapPlan, Walker, bulb, kind, reaches_block, split)
from map_rust_foundry import NORMS as FOUNDRY_NORMS
from map_rust_foundry import RustFoundry
from map_white_block import BARREL, WhiteBlock
from map_white_hospital import LECTERN, NAME_WIDTH, WhiteHospital, check_seed_doors, name_width, unnumbered_name

L0, L1, L2, ROOF = 0, 5, 10, 15
H = 4
SX, SY, SZ = 112, ROOF + 1, 66

OAK = "zone:wall_oak"
VAULT = "zone:wall_vault"
WHITE = "zone:wall"
OCHRE = "zone:paint_ochre"
GRAY = "zone:paint_gray"
BRICK = "zone:wall_brick"
SLAB = "zone:slab"
PARQUET = "zone:floor_parquet"
CREAKY = "zone:floor_creaky"
LINO = "zone:floor_room"
BROWN = "zone:floor_wood"
TERRAZZO = "zone:floor_corridor"
CONCRETE = "zone:floor_concrete"
TILE = "zone:floor_tile"
METAL = "zone:floor_metal"
BARS_X, BARS_Z = "zone:bars_x", "zone:bars_z"
TABLE, DESK = "zone:table", "zone:desk"

# «Читальные лампы создают островки света»: the reading lamps that burn from the start (x, level, z) — one in each quarter of
# the reading hall, one on the way in each hall after it, the lamp of the clearing in the stacks and the keeper's own. The
# others wait for a hand; no more of them, or the start is not dark (NORMS, lit_share_dark_max).
BURNING = {(22, L1, 14), (35, L1, 20), (19, L1, 29), (38, L1, 35), (10, L1, 5), (29, L1, 43), (65, L1, 27), (30, L0, 21), (64, L0, 4)}

# Counted from the top, as people went down: the tier of the way out, of the readers, of the vault.
LEVEL_NAMES = {L0: ("ярус 3", "tier 3"), L1: ("ярус 2", "tier 2"), L2: ("ярус 1", "tier 1")}

NORMS = dict(FOUNDRY_NORMS)

DEPARTMENT_TAGS: dict[str, tuple[str, str]] = {
    "a": ("А", "Reading"), "b": ("Б", "Catalogue"), "c": ("В", "Vault"), "d": ("Г", "Dispatch"), "exit": ("Выход", "Exit"),
}
WAY_PREFIXES = ("corridor", "passage", "gallery", "stairs", "exit_tunnel", "vestibule")
# The halls a team crosses as it would a way: no number on them.
WAY_ROOMS = {"reading_hall", "catalog_hall", "main_stacks", "mobile_stacks", "post_hall", "gatehouse"}

FINISH_OF = {
    "vestibule": "sil_vestibule", "cloakroom": "sil_coats", "registration": "sil_registration", "lavatory": "sil_lavatory", "buffet": "sil_buffet",
    "smoking": "sil_smoking", "newspapers": "sil_newspapers", "periodicals": "sil_periodicals", "method_room": "sil_method",
    "corridor_a": "sil_corridor", "corridor_a_upper": "sil_corridor", "reading_hall": "sil_reading", "issue_desk": "sil_issue",
    "lecture_hall": "sil_lecture", "projection": "sil_projection", "gallery_north": "sil_gallery", "gallery_south": "sil_gallery",
    "gallery_west": "sil_gallery", "gallery_east": "sil_gallery", "exhibition": "sil_exhibition", "museum": "sil_museum",
    "head_reader": "sil_head_reader", "rest_room": "sil_rest", "radio_room": "sil_radio", "council": "sil_council",
    "catalog_hall": "sil_catalog", "cataloguing": "sil_cataloguing", "bibliographer": "sil_bibliographer", "accession": "sil_accession",
    "corridor_b": "sil_corridor_b", "corridor_b_upper": "sil_corridor_b", "passage_b": "sil_corridor_b", "switch_room": "sil_switch",
    "typists": "sil_typists", "restoration": "sil_restoration", "copying": "sil_copying", "paper_store": "sil_paper_store", "bindery": "sil_bindery",
    "microfilm": "sil_microfilm", "photo_lab": "sil_photo", "director": "sil_director", "accounting": "sil_accounting", "viewing": "sil_viewing",
    "duplicates": "sil_duplicates", "personnel": "sil_personnel",
    "main_stacks": "sil_stacks", "mobile_stacks": "sil_mobile", "corridor_c": "sil_corridor_c", "passage_c": "sil_passage", "keeper_room": "sil_keeper",
    "special_store": "sil_special", "map_store": "sil_maps", "film_store": "sil_films", "disinfection": "sil_disinfection", "dusting": "sil_dusting",
    "book_lift": "sil_book_lift", "stack_post": "sil_post", "drawings_store": "sil_drawings", "reserve": "sil_reserve", "phonotheque": "sil_phonotheque",
    "bound_papers": "sil_bound", "negatives": "sil_negatives", "manuscripts": "sil_manuscripts", "broadcast_store": "sil_broadcast", "evacuated": "sil_evacuated", "conservation": "sil_conservation", "passage_north": "sil_passage",
    "corridor_d": "sil_corridor_d", "post_hall": "sil_post_hall", "compressor": "sil_compressor", "sorting": "sil_sorting", "packing_room": "sil_packing",
    "dispatcher": "sil_dispatcher", "crates_store": "sil_crates", "vent_chamber": "sil_vent", "drainage": "sil_drainage", "joinery": "sil_joinery",
    "passage_service": "sil_passage", "gatehouse": "sil_gatehouse", "exit_tunnel": "sil_tunnel",
}

# The bays of the mobile stacks (dev.polnoch.trial.RoundArchive reads the zones): carriages one block thick along z, one
# more aisle than carriages and one of them open, two blocks wide. The plan leaves them pushed to the east, the aisle at
# the west open; the round shuffles them by its seed.
GAP = 2
BAY_Z = (12, 26)
BAYS = {1: (50, 54), 2: (57, 61), 3: (64, 68)}
CABINETS = {1: 14, 2: 19, 3: 24}      # the z of the front of each cabinet of the catalogue
DRAWER_X = (56, 57, 58, 59, 60)


class SilenceArchive(RustFoundry):
    """The plan of the archive. Coordinates are x (west to east) and z (north to south); a level is its base y."""

    GAS_ROOMS = ("disinfection", "photo_lab", "restoration", "film_store", "copying", "lavatory", "smoking", "vent_chamber", "drainage",
                 "compressor", "bindery", "dusting", "negatives")
    BEAR_ROOMS = ("main_stacks", "reserve", "crates_store", "joinery", "special_store", "paper_store", "evacuated", "bound_papers", "cloakroom",
                  "sorting", "duplicates", "broadcast_store", "drawings_store")
    BEAR_BY = ("crate", "stack_shelf", "drum", "paper_stack")
    DOLL_ROOMS = ("exhibition", "museum", "rest_room", "lecture_hall", "keeper_room", "phonotheque", "council", "method_room", "viewing",
                  "packing_room", "head_reader")
    FIRECRACKER_ROOMS = ("corridor_a", "corridor_a_upper", "corridor_b", "corridor_b_upper", "corridor_c", "corridor_d", "passage_b", "passage_c",
                         "passage_service", "gallery_west", "gallery_east")
    BELL_WAYS = ("corridor", "passage", "gallery", "reading_hall", "catalog_hall")
    SPRING_WAYS = ("corridor", "passage", "gallery", "stairs", "catalog_hall", "reading_hall", "exit_tunnel")
    TRAY_ROOMS = ()
    DOLL_LOCKER_ROOMS = ("cloakroom", "rest_room", "packing_room", "joinery", "typists", "bindery", "keeper_room", "dispatcher", "stack_post",
                         "lecture_hall", "sorting", "buffet")
    PHONE_ROOMS = ("registration", "issue_desk", "stack_post", "dispatcher", "director", "bibliographer", "head_reader", "accession", "accounting",
                   "radio_room", "switch_room")
    SENSOR_ROOMS = ("corridor_a", "corridor_a_upper", "corridor_b", "corridor_c", "corridor_d", "passage_service", "gallery_north", "gallery_south",
                    "corridor_b_upper", "post_hall")
    SPRING_ROOMS = ("buffet", "bindery", "copying", "disinfection", "dusting", "compressor", "joinery", "packing_room", "lecture_hall", "smoking",
                    "photo_lab", "restoration")
    # Stage 17, the archive's own trap: where a book would lie on the floor.
    BOOK_ROOMS = ("reading_hall", "catalog_hall", "main_stacks", "issue_desk", "periodicals", "newspapers", "cataloguing", "bound_papers", "special_store",
                  "exhibition", "gallery_south", "gallery_north", "manuscripts", "duplicates", "bindery")
    VARIANT_DOORS = 16
    VARIANT_SPACING = 6
    KEEP_DOORS = ()

    def __init__(self) -> None:  # noqa: D107 — a plan of its own
        WhiteBlock.__init__(self)
        m = MapPlan("polnoch:silence_archive", SX, SY, SZ)
        m.floors = [("lower", L0), ("middle", L1), ("upper", L2)]
        m.height = H
        m.look = "silence"
        m.minimum = {"rooms": 60, "hiding_spots": 130, "floors": 3, "vent_holes": 4, "containers": 70, "tripwire_places": 20, "search_points": 170}
        m.zoned = True
        m.checks = [check_zones, check_bays, check_collapses, check_creaks, check_post, check_power]
        m.max_path = 420
        self.m = m
        self.lamps = 0
        self.places: dict[str, str] = {}
        self.departments: dict[str, str] = {}
        self.section_lamps = {"a": 0, "b": 0, "c": 0, "d": 0}
        self.parquet_rooms: list[str] = []

    # --- Helpers -----------------------------------------------------------------------------------------------------

    def level_name(self, base: int) -> tuple[str, str]:
        return LEVEL_NAMES[base]

    def section_of(self, x: int, y: int, z: int) -> str:
        """
        The power section of a lamp: of the department of the room it lights — under the roof of the reading hall that is the
        hall two floors below. The way out burns with the dispatch.
        """
        return section_under(self.m.rooms, self.departments, x, y, z)

    def lamp(self, x: int, base: int, z: int, y: int | None = None, bright: bool = False) -> None:
        """A lamp of a department's power (objects lamp_a_* .. lamp_d_*: the finale puts them out hall after hall)."""
        if y is None:
            y = base + H
            while self.m.get(x, y + 1, z) == AIR and y + 1 < ROOF:
                y += 1
        pos = (x, y, z)
        if self.m.get(*pos) != AIR:
            raise ValueError(f"a lamp at {pos} lands on {self.m.get(*pos)}")
        self.m.object(self.section_name(self.section_of(x, base + 1, z)), *pos, bulb("" if bright else "exposed_", False))
        self.m.powered.add(pos)

    def carve(self, name: str, base: int, x1: int, z1: int, x2: int, z2: int, ru: str, en: str, floor: str, place: str, dept: str,
              height: int = H) -> None:
        super().carve(name, base, x1, z1, x2, z2, ru, en, floor, place, dept, height)
        if floor == PARQUET:
            self.parquet_rooms.append(name)

    def fill_of(self, x: int, y: int, z: int, among: tuple[str, ...]) -> str:
        """What a block of a rack holds: a hash of its place (neighbours in runs of three hold the same: a shelf is a shelf)."""
        value = ((x + z) // 3 * 73856093) ^ (y * 19349663) ^ ((x - z) // 5 * 83492791)
        return among[(value >> 4) % len(among)]

    def rack(self, base: int, x: int, z: int, axis: str, among: tuple[str, ...] = ("folders", "boxes", "folders", "books", "folders"), height: int = 3) -> None:
        m = self.m
        for y in range(base + 1, base + 1 + height):
            if m.get(x, y, z) != AIR:
                raise ValueError(f"a rack at {x} {y} {z} lands on {m.get(x, y, z)}")
            if (x, base, z) in self.keep_free:
                raise ValueError(f"a rack at {x} {z} stands in a doorway")
            m.set(x, y, z, f"polnoch:stack_shelf[axis={axis},cracked=false,fill={self.fill_of(x, y, z, among)}]")

    def racks(self, base: int, x1: int, z1: int, x2: int, z2: int, **more) -> None:
        """A line of racks along x or along z."""
        axis = "x" if z1 == z2 else "z"
        for x in range(x1, x2 + 1):
            for z in range(z1, z2 + 1):
                self.rack(base, x, z, axis, **more)

    def piece(self, base: int, x: int, z: int, code: str, facing: str, room: str) -> None:
        """
        The furniture of the block, and of the archive: F a rack three high (R of books, E of boxes), w a card cabinet three
        high, A a plan chest, h a newspaper rack, z bundles of papers, j a book cart; on a table — a a reading lamp, q the
        place of a request slip, v a microfilm reader, O the globe; t a typewriter on a desk; u the bust on its post.
        """
        m = self.m
        if code not in "FREwAhzjaqvOtu":
            WhiteHospital.piece(self, base, x, z, code, facing, room)
            return
        if m.get(x, base + 1, z) != AIR or code in "FREwaqvOtu" and m.get(x, base + 2, z) != AIR:
            raise ValueError(f"{room}: '{code}' at {x} {z} lands on {m.get(x, base + 1, z)}")
        if (x, base, z) in self.keep_free:
            raise ValueError(f"{room}: '{code}' at {x} {z} stands in a doorway")
        axis = "x" if facing in ("north", "south") else "z"
        if code == "F":
            self.rack(base, x, z, axis)
        elif code == "R":
            self.rack(base, x, z, axis, among=("books",))
        elif code == "E":
            self.rack(base, x, z, axis, among=("boxes", "boxes", "folders"))
        elif code == "w":
            for y in range(base + 1, base + 4):
                m.set(x, y, z, f"polnoch:card_cabinet[facing={facing},open=false,plate=0]")
        elif code == "A":
            m.set(x, base + 1, z, f"polnoch:flat_file[facing={facing}]")
        elif code == "h":
            m.set(x, base + 1, z, f"polnoch:newspaper_rack[facing={facing}]")
        elif code == "z":
            m.set(x, base + 1, z, "zone:paper_stack")
        elif code == "j":
            m.set(x, base + 1, z, f"polnoch:book_cart[facing={facing}]")
        elif code == "u":
            m.set(x, base + 1, z, "zone:post")
            m.set(x, base + 2, z, f"polnoch:bust[facing={facing}]")
        elif code == "t":
            m.set(x, base + 1, z, DESK)
            m.set(x, base + 2, z, f"polnoch:typewriter[facing={facing}]")
        else:
            m.set(x, base + 1, z, TABLE)
            if code == "a":
                m.set(x, base + 2, z, f"polnoch:reading_lamp[lit={'true' if (x, base, z) in BURNING else 'false'}]")
            elif code == "q":
                m.slot("slip", x, base + 2, z)
            elif code == "v":
                m.set(x, base + 2, z, f"polnoch:microfilm_reader[facing={facing}]")
            else:
                m.set(x, base + 2, z, "zone:globe")

    def carpet(self, base: int, x1: int, z1: int, x2: int, z2: int, color: str = "red") -> None:
        """A runner on the floor: a step on it is half as loud — the quiet way through a room."""
        axis = "x" if x2 - x1 >= z2 - z1 else "z"
        for x in range(x1, x2 + 1):
            for z in range(z1, z2 + 1):
                if self.m.get(x, base + 1, z) == AIR:
                    self.m.set(x, base + 1, z, f"polnoch:rug[axis={axis},color={color}]")
                    self.m.undressed.add((x, base + 1, z))

    def shell_block(self, box: tuple[int, int, int, int], base: int, *courses: str) -> None:
        """One level of a part of the building made solid: its floor slab and four courses of wall over it."""
        x1, z1, x2, z2 = box
        self.m.fill(x1, base, z1, x2, base, z2, SLAB)
        for index in range(H):
            self.m.fill(x1, base + 1 + index, z1, x2, base + 1 + index, z2, courses[min(index, len(courses) - 1)])

    def shell(self) -> None:
        m = self.m
        self.shell_block((0, 0, 88, SZ - 1), L0, VAULT)
        self.shell_block((89, 0, SX - 1, SZ - 1), L0, BRICK, BRICK, VAULT)
        self.shell_block((0, 0, 47, SZ - 1), L1, OAK, OAK, WHITE)
        self.shell_block((48, 0, 95, SZ - 1), L1, OCHRE, WHITE)
        self.shell_block((96, 0, SX - 1, SZ - 1), L1, VAULT)
        self.shell_block((0, 0, 47, SZ - 1), L2, OAK, OAK, WHITE)
        self.shell_block((48, 0, 95, SZ - 1), L2, OCHRE, WHITE)
        self.shell_block((96, 0, SX - 1, SZ - 1), L2, GRAY, WHITE)
        m.fill(0, ROOF, 0, SX - 1, ROOF, SZ - 1, SLAB)

    # --- А «Читальня» -------------------------------------------------------------------------------------------------

    def reading(self) -> None:
        c = L1
        carve = self.carve
        carve("vestibule", c, 1, 27, 9, 37, "Вестибюль", "Vestibule", TERRAZZO, "vestibule", "a")
        carve("registration", c, 1, 18, 9, 25, "Запись читателей", "Registration", PARQUET, "registration", "a")
        carve("smoking", c, 1, 10, 9, 16, "Курительная", "Smoking room", LINO, "smoking_room", "a")
        carve("newspapers", c, 1, 1, 20, 8, "Газетный зал", "Newspaper hall", PARQUET, "newspaper_hall", "a")
        carve("periodicals", c, 22, 1, 34, 8, "Периодика", "Periodicals", BROWN, "periodicals", "a")
        carve("method_room", c, 36, 1, 46, 8, "Методкабинет", "Method room", BROWN, "method_room", "a")
        carve("corridor_a", c, 11, 10, 13, 54, "Коридор читальни", "Readers' corridor", PARQUET, "readers_corridor", "a")
        carve("cloakroom", c, 1, 39, 9, 46, "Гардероб", "Cloakroom", TILE, "cloakroom", "a")
        carve("lavatory", c, 1, 48, 9, 54, "Санузел", "Lavatory", TILE, "lavatory", "a")
        carve("buffet", c, 1, 56, 13, 64, "Буфет", "Buffet", TILE, "buffet", "a")
        carve("projection", c, 15, 56, 23, 64, "Кинобудка", "Projection booth", BROWN, "projection_booth", "a")
        carve("lecture_hall", c, 25, 50, 46, 64, "Лекторий", "Lecture hall", PARQUET, "lecture_hall", "a")
        carve("issue_desk", c, 25, 41, 46, 48, "Выдача книг", "Issue desk", PARQUET, "issue_desk", "a")
        carve("reading_hall", c, 15, 10, 46, 39, "Читальный зал", "Reading hall", PARQUET, "reading_hall", "a")
        self.tower("stairs_a", 15, 41, L1, L2, "Лестница читальни", "Readers' stairs", "plain", "a", OAK, WHITE)
        for x, z, facing in ((10, 30, "east"), (10, 34, "east"), (10, 21, "east"), (5, 26, "south"), (10, 13, "east"), (12, 9, "north"), (18, 9, "north"),
                             (21, 4, "east"), (28, 9, "north"), (35, 5, "east"), (41, 9, "north"), (10, 42, "east"), (5, 38, "south"), (10, 51, "east"),
                             (12, 55, "south"), (14, 60, "east"), (24, 58, "east"), (36, 49, "south"), (30, 40, "south"), (42, 40, "south"),
                             (14, 47, "west"), (5, 17, "south"), (5, 55, "south")):
            self.door(c, x, z, facing)
        self.double_door(c, 14, 17, "west")
        self.double_door(c, 14, 31, "west")

    def reading_furniture(self) -> None:
        m = self.m
        c = L1
        m.spawns = [[3, c + 1, 31, -90.0], [3, c + 1, 33, -90.0], [5, c + 1, 31, -90.0], [5, c + 1, 33, -90.0]]
        m.start = "room_vestibule"
        for x, _, z, _ in m.spawns:
            self.keep_free.add((x, c, z))
        self.furnish("vestibule", north="1:h 8:N", south="1:S 8:j", west="29:b 35:b", inside=(), points=((7, 29), (7, 36)), lamps=[(5, 32)])
        self.furnish("registration", north="1:wwww", south="1:L 8:S", inside=((3, 22, "KKqK", "south"),), points=((3, 20), (8, 23)), lamps=[(5, 21)])
        self.furnish("smoking", north="1:bbb 6:c", south="1:S 7:L", inside=((4, 13, "TT", "south"),), points=((2, 13), (8, 11)), lamps=[(5, 13)])
        self.furnish("newspapers", north="1:hh 5:hh 9:L 13:hh 17:hh", south="1:F 4:S 7:C 14:hh", inside=((3, 5, "aTq", "south"), (9, 5, "TaT", "south"), (15, 5, "TTa", "south")),
                     points=((2, 3), (12, 3), (19, 6), (8, 7)), lamps=[(5, 4), (15, 4)])
        self.furnish("periodicals", north="22:RRR 27:RRR 32:L", south="22:C 25:S 31:RR 34:L", inside=((24, 4, "RRR", "south"), (29, 4, "RRR", "south")),
                     points=((23, 6), (28, 3), (33, 5)), lamps=[(28, 6)])
        self.furnish("method_room", north="36:RR 40:H 45:I", south="36:L 44:X", inside=((39, 4, "DD", "south"), (43, 4, "tD", "south")), points=((37, 6), (45, 6)),
                     lamps=[(41, 5)])
        self.furnish("corridor_a", west="24:L 45:L", east="12:S 26:C 41:L 50:S", points=((12, 12), (12, 24), (12, 36), (12, 49)), lamps=[(12, 16), (12, 32), (12, 48)])
        self.furnish("cloakroom", north="1:II 7:L", south="1:LL 6:LL", inside=((3, 42, "KKKK", "south"),), points=((5, 44), (8, 41)), lamps=[(5, 43)])
        self.furnish("lavatory", north="1:c 7:L", south="1:LW 9:S", points=((5, 51), (8, 53)), lamps=[(5, 51)])
        self.furnish("buffet", north="1:L 8:S", south="1:KKKKK 9:C 12:L", inside=((3, 59, "TT", "south"), (8, 59, "Tq", "south")), points=((2, 58), (11, 62), (6, 61)),
                     lamps=[(4, 60), (10, 60)])
        self.furnish("projection", north="17:H 21:I", south="15:L 18:C 22:H", inside=((19, 60, "TT", "south"),), points=((17, 58), (22, 62)), lamps=[(19, 58)])
        self.furnish("lecture_hall", north="26:L 40:L 45:S", south="26:C 33:KKK 38:u 45:L", points=((27, 52), (35, 51), (45, 57), (29, 61), (40, 62)),
                     inside=((28, 53, "bbbb", "south"), (38, 53, "bbbb", "south"), (28, 55, "bbbb", "south"), (38, 55, "bbbb", "south"),
                             (28, 57, "bbbb", "south"), (38, 57, "bbbb", "south"), (28, 59, "bbbb", "south"), (38, 59, "bbbb", "south"), (34, 61, "qa", "south")),
                     lamps=[(30, 52), (42, 52), (36, 61)])
        self.furnish("issue_desk", north="25:F 36:F 46:L", south="26:FFF 31:FFF 40:FF 45:L", west="43:S",
                     inside=((27, 43, "KKaKqK", "south"), (38, 43, "KaKK", "south")), points=((26, 46), (34, 45), (44, 46), (35, 42)), lamps=[(30, 45), (41, 45)])
        # The reading hall: long tables with their green lamps, benches along them, a runner down the middle to the catalogue
        # and across to the issue desk; the globe and the founder where they meet.
        rows = []
        for z in (14, 20, 29, 35):
            rows += [(19, z, "aTTaTT", "south"), (33, z, "TTaTTa", "south")]
            rows += [(20, z - 1, "bb", "south"), (23, z + 1, "bb", "south"), (34, z + 1, "bb", "south"), (37, z - 1, "bb", "south")]
        self.furnish("reading_hall", north="15:F 23:L 31:C 36:F 45:L", south="16:L 22:F 36:C 45:F", west="13:S 23:L 36:C", east="13:L 20:S 35:L",
                     inside=(*rows, (29, 23, "O", "south"), (26, 26, "C", "south"), (39, 26, "q", "south"), (22, 23, "q", "south"), (32, 27, "u", "north")),
                     points=((17, 16), (28, 12), (43, 17), (30, 21), (17, 27), (44, 28), (28, 32), (40, 32), (19, 37), (33, 37)), lamps=[])
        self.carpet(c, 15, 24, 46, 25)
        self.carpet(c, 29, 10, 30, 22)
        self.carpet(c, 29, 27, 30, 39)
        # Under the roof, two floors over the tables: the brightest there are, and still it is dusk down there.
        for x, z in ((22, 17), (36, 17), (22, 32), (36, 32), (29, 25)):
            self.lamp(x, L2, z, y=ROOF - 1, bright=True)
        for x, z in ((17, 12), (44, 12), (17, 37), (44, 37)):
            self.lamp(x, c, z, y=c + H)

    # --- Б «Каталог» -----------------------------------------------------------------------------------------------------

    def catalogue_dept(self) -> None:
        c = L1
        carve = self.carve
        carve("catalog_hall", c, 48, 10, 70, 30, "Каталожный зал", "Catalogue hall", PARQUET, "catalog_hall", "b")
        carve("cataloguing", c, 48, 1, 60, 8, "Отдел обработки", "Cataloguing", BROWN, "cataloguing", "b")
        carve("bibliographer", c, 62, 1, 70, 8, "Библиограф", "Bibliographer", PARQUET, "bibliographer", "b")
        carve("accession", c, 72, 1, 94, 8, "Комплектование", "Accession", LINO, "accession", "b")
        carve("corridor_b", c, 48, 32, 94, 34, "Коридор мастерских", "Workshop corridor", LINO, "workshop_corridor", "b")
        carve("passage_b", c, 82, 24, 84, 30, "Проход к лестнице", "Way to the stairs", LINO, "stair_passage", "b")
        carve("switch_room", c, 86, 24, 94, 30, "Щитовая", "Switch room", CONCRETE, "switch_room", "b")
        carve("duplicates", c, 92, 10, 94, 22, "Дублетный фонд", "Duplicates", CONCRETE, "duplicates", "b")
        carve("typists", c, 48, 36, 57, 44, "Машбюро", "Typists", LINO, "typists", "b")
        carve("restoration", c, 59, 36, 70, 44, "Реставрация", "Restoration", LINO, "restoration", "b")
        carve("copying", c, 72, 36, 80, 44, "Светокопия", "Copying", CONCRETE, "copying", "b")
        carve("paper_store", c, 82, 36, 94, 44, "Склад бумаги", "Paper store", CONCRETE, "paper_store", "b")
        carve("bindery", c, 59, 46, 70, 54, "Переплётная", "Bindery", BROWN, "bindery", "b")
        carve("microfilm", c, 72, 46, 80, 54, "Микрофильмы", "Microfilm", LINO, "microfilm", "b")
        carve("photo_lab", c, 82, 46, 94, 54, "Фотолаборатория", "Photo lab", TILE, "photo_lab", "b")
        self.tower("stairs_b", 82, 10, L1, L2, "Лестница каталога", "Catalogue stairs", "service", "b", OCHRE, WHITE)
        for x, z, facing in ((52, 9, "north"), (66, 9, "north"), (61, 5, "east"), (71, 5, "east"), (83, 9, "north"), (93, 9, "north"), (93, 23, "north"),
                             (54, 31, "south"), (66, 31, "south"), (83, 31, "south"), (90, 31, "south"), (83, 23, "south"), (85, 27, "east"), (47, 33, "east"),
                             (52, 35, "south"), (62, 35, "south"), (68, 35, "south"), (76, 35, "south"), (86, 35, "south"), (92, 35, "south"),
                             (64, 45, "south"), (76, 45, "south"), (88, 45, "south"), (58, 40, "east"), (71, 40, "east"), (81, 40, "east"),
                             (71, 50, "east"), (81, 50, "east")):
            self.door(c, x, z, facing)
        self.double_door(c, 47, 24, "west")
        # Upstairs: the offices.
        u = L2
        carve("corridor_b_upper", u, 48, 22, 80, 24, "Коридор дирекции", "Directors' corridor", PARQUET, "directors_corridor", "b")
        carve("director", u, 48, 10, 58, 20, "Директор архива", "Director", PARQUET, "director", "b")
        carve("accounting", u, 60, 10, 68, 20, "Бухгалтерия", "Accounting", BROWN, "accounting", "b")
        carve("viewing", u, 70, 10, 80, 20, "Просмотровая", "Viewing room", BROWN, "viewing_room", "b")
        carve("council", u, 48, 26, 62, 36, "Учёный совет", "Council room", PARQUET, "council_room", "b")
        carve("personnel", u, 64, 26, 80, 36, "Отдел кадров", "Personnel", BROWN, "personnel", "b")
        for x, z, facing in ((47, 23, "east"), (54, 21, "north"), (64, 21, "north"), (75, 21, "north"), (59, 15, "east"), (69, 15, "east"), (52, 25, "south"),
                             (60, 25, "south"), (70, 25, "south"), (63, 31, "east"), (81, 18, "east")):
            self.door(u, x, z, facing)

    def catalogue_furniture(self) -> None:
        m = self.m
        c, u = L1, L2
        # The cabinets of the catalogue: three islands of small drawers, five big ones with letters in the face of each; the
        # years of the cabinet on a plate over them.
        for number, z in CABINETS.items():
            for x in range(54, 63):
                for y in range(c + 1, c + 4):
                    for dz, facing in ((0, "south"), (-1, "north")):
                        m.set(x, y, z + dz, f"polnoch:card_cabinet[facing={facing},open=false,plate=0]")
            for plate, x in enumerate(DRAWER_X, start=1):
                m.object(f"drawer_{number}_{plate}", x, c + 2, z, f"polnoch:card_cabinet[facing=south,open=false,plate={plate}]",
                         "trial.polnoch.silence_archive.object.drawer")
                self.keep_free.add((x, c, z + 1))
            self.wall_sign(c, 57, z + 1, "south", f"years_{number}", y=c + 3)
        self.furnish("catalog_hall", north="48:F 58:L 62:F 70:L", south="48:L 58:S 62:F 70:F", west="13:F 20:L", east="13:S 19:L 26:F",
                     inside=((50, 17, "aT", "south"), (65, 17, "Tq", "south"), (50, 27, "Ta", "south"), (65, 27, "aT", "south"), (68, 22, "j", "south"),
                             (51, 22, "C", "south")),
                     points=((50, 12), (60, 12), (68, 15), (52, 24), (66, 24), (58, 28)), lamps=[(52, 17), (66, 17), (58, 17), (52, 27), (66, 27), (58, 22)])
        self.carpet(c, 48, 24, 52, 25)
        self.furnish("cataloguing", north="49:RRR 54:L 57:RR", south="48:H 55:S 59:L", inside=((52, 5, "Dt", "south"), (56, 5, "qD", "south")), points=((50, 6), (59, 3)),
                     lamps=[(54, 5)])
        self.furnish("bibliographer", north="62:RRR 67:I", south="62:L 69:N", inside=((65, 4, "DaD", "south"),), points=((63, 6), (69, 5)), lamps=[(66, 6)])
        self.furnish("accession", north="73:EEE 79:EEE 85:L 90:EE", south="73:z 78:S 87:C 90:L", inside=((75, 5, "TT", "south"), (80, 5, "zz", "south"), (86, 5, "TT", "south")),
                     points=((73, 5), (83, 6), (92, 5)), lamps=[(77, 4), (89, 4)])
        self.furnish("corridor_b", north="50:L 62:C 74:L 79:S", south="57:S 65:L 74:C 81:L", points=((50, 33), (60, 33), (72, 33), (85, 33), (93, 33)),
                     lamps=[(56, 33), (70, 33), (86, 33)])
        self.furnish("passage_b", east="", west="28:S", points=((83, 26),), lamps=[(83, 28)])
        self.furnish("switch_room", north="87:I 89:X", south="87:L 93:S", points=((88, 27), (92, 28)), lamps=[(90, 27)])
        for name, x in (("breaker_a", 90), ("breaker_b", 92)):
            self.breaker(name, x, c + 2, 24, "south")
        self.furnish("duplicates", west="", east="12:F 14:F 18:L 20:C", points=((92, 14),), lamps=[(93, 16)])
        self.furnish("typists", north="48:I 55:S", south="48:L 54:H 57:L", inside=((50, 39, "tt", "south"), (54, 39, "tt", "south"), (50, 42, "tq", "south")),
                     points=((49, 41), (56, 41)), lamps=[(53, 40)])
        self.furnish("restoration", north="59:M 65:I", south="60:HH 67:L 70:S", inside=((61, 39, "TTa", "south"), (66, 39, "TT", "south"), (62, 42, "AA", "south")),
                     points=((60, 41), (69, 41)), lamps=[(64, 40)])
        self.furnish("copying", north="72:G 78:S", south="72:L 74:G 79:C", inside=((74, 40, "KK", "south"),), points=((73, 42), (79, 40)), lamps=[(76, 40)])
        self.furnish("paper_store", north="83:EE 89:zz", south="82:L 84:EE 91:EEE", inside=((84, 40, "EEE", "south"), (89, 40, "EE", "south"), (92, 38, "z", "south")),
                     points=((83, 38), (88, 42), (93, 41)), lamps=[(87, 38), (91, 42)])
        self.furnish("bindery", north="60:RR 67:L", south="59:C 61:TT 65:H 69:S", inside=((62, 50, "KKK", "south"), (68, 51, "z", "south")), points=((60, 48), (66, 52), (69, 48)),
                     lamps=[(64, 48)])
        self.furnish("microfilm", north="73:I 79:L", south="72:HH 77:S 80:C", inside=((74, 50, "vT", "south"), (78, 50, "v", "south")), points=((73, 52), (79, 48)), lamps=[(76, 52)])
        self.furnish("photo_lab", north="82:N 91:L", south="83:TT 87:I 90:C 94:S", inside=((85, 50, "TT", "south"), (90, 50, "KK", "south")), points=((83, 48), (93, 50), (88, 52)),
                     lamps=[(88, 48)])
        self.furnish("corridor_b_upper", north="50:L 60:S 71:C", south="56:C 66:L 78:L", points=((49, 23), (62, 23), (74, 23), (79, 23)), lamps=[(56, 23), (72, 23)])
        self.furnish("director", north="48:RRRR 54:u 57:I", south="48:L 50:X 57:N", inside=((51, 15, "DaD", "north"), (52, 13, "b", "south")), points=((49, 17), (57, 18), (56, 12)),
                     lamps=[(53, 17)])
        self.carpet(u, 52, 17, 55, 19, "green")
        self.furnish("accounting", north="60:II 66:L", south="60:H 67:S", inside=((62, 13, "Dt", "south"), (65, 16, "DD", "south")), points=((61, 17), (67, 13)), lamps=[(64, 14)])
        self.furnish("viewing", north="71:F 78:L", south="70:C 79:S", inside=((72, 14, "bbb", "south"), (77, 14, "bb", "south"), (72, 17, "vT", "south")), points=((71, 18), (79, 16), (75, 12)),
                     lamps=[(75, 16)])
        self.furnish("council", north="55:L 57:S", south="49:RR 53:u 58:RR 62:L", west="29:C", inside=((52, 30, "TTaTTT", "south"), (52, 31, "TTTTaT", "south"), (53, 29, "bb", "south"), (56, 32, "bb", "south")),
                     points=((50, 34), (60, 29), (56, 34)), lamps=[(51, 32), (59, 32)])
        self.furnish("personnel", north="64:III 73:II 79:L", south="65:H 70:S 74:HH 79:C", inside=((67, 31, "DD", "south"), (74, 31, "tD", "south")), points=((66, 34), (72, 29), (78, 33)),
                     lamps=[(68, 33), (76, 33)])

    # --- The gallery and the rooms over the reading hall ----------------------------------------------------------------

    def upper_a(self) -> None:
        m = self.m
        u = L2
        carve = self.carve
        # The air of the reading hall goes up through the gallery's level to the roof.
        m.fill(19, u, 14, 42, ROOF - 1, 35, AIR)
        carve("gallery_north", u, 15, 10, 46, 13, "Северная галерея", "North gallery", PARQUET, "gallery", "a")
        carve("gallery_south", u, 15, 36, 46, 39, "Южная галерея", "South gallery", PARQUET, "gallery", "a")
        carve("gallery_west", u, 15, 14, 18, 35, "Западная галерея", "West gallery", PARQUET, "gallery", "a")
        carve("gallery_east", u, 43, 14, 46, 35, "Восточная галерея", "East gallery", PARQUET, "gallery", "a")
        self.railing(u, 19, 13, 42, 13)
        self.railing(u, 19, 36, 42, 36)
        self.railing(u, 18, 13, 18, 36)
        self.railing(u, 43, 13, 43, 36)
        carve("corridor_a_upper", u, 11, 10, 13, 54, "Коридор над читальней", "Upper corridor", PARQUET, "upper_corridor", "a")
        carve("exhibition", u, 1, 1, 34, 8, "Выставочный зал", "Exhibition hall", PARQUET, "exhibition_hall", "a")
        carve("head_reader", u, 1, 10, 9, 18, "Заведующая читальней", "Head of reading", BROWN, "head_reader", "a")
        carve("rest_room", u, 1, 20, 9, 28, "Комната отдыха", "Staff lounge", BROWN, "rest_room", "a")
        carve("radio_room", u, 1, 30, 9, 37, "Радиоузел", "Radio room", BROWN, "radio_room", "a")
        carve("museum", u, 25, 41, 46, 53, "Музей Института", "Institute museum", PARQUET, "museum", "a")
        for x, z, facing in ((14, 11, "west"), (14, 38, "west"), (12, 9, "north"), (26, 9, "north"), (10, 14, "east"), (10, 24, "east"), (10, 33, "east"),
                             (5, 19, "south"), (5, 29, "south"), (16, 40, "south"), (31, 40, "south"), (42, 40, "south"), (14, 47, "west")):
            self.door(u, x, z, facing)
        self.furnish("gallery_north", north="18:F 22:L 30:F 34:C 40:L 44:F", points=((17, 12), (28, 11), (39, 12)), lamps=[(20, 11), (36, 11)])
        self.furnish("gallery_south", south="19:F 24:C 34:L 39:F 45:L", points=((18, 38), (29, 38), (40, 38)), lamps=[(24, 38), (38, 38)])
        self.furnish("gallery_west", west="17:F 21:C 27:L 32:F", points=((17, 19), (17, 30)), lamps=[(16, 24)])
        self.furnish("gallery_east", east="17:L 20:F 28:C 33:F", points=((44, 19), (44, 31)), lamps=[(45, 25)])
        self.carpet(u, 15, 37, 46, 37, "green")
        self.furnish("corridor_a_upper", west="17:C 40:L 49:S", east="22:L 29:S 44:C", points=((12, 12), (12, 26), (12, 41), (12, 52)), lamps=[(12, 20), (12, 36), (12, 50)])
        self.furnish("exhibition", north="2:F 7:u 14:F 19:u 24:F 33:L", south="1:C 7:L 17:S 31:C 34:F",
                     inside=((4, 4, "AA", "south"), (10, 4, "O", "south"), (15, 4, "AA", "south"), (21, 4, "AA", "south"), (28, 4, "AA", "south")),
                     points=((2, 6), (12, 3), (19, 6), (26, 3), (32, 6)), lamps=[(8, 5), (18, 3), (28, 6)])
        self.carpet(u, 3, 6, 11, 6)
        self.furnish("head_reader", north="1:RRR 6:I", south="1:L 8:X", inside=((4, 14, "DaD", "south"),), points=((2, 16), (8, 12)), lamps=[(5, 12)])
        self.furnish("rest_room", north="1:bbb 8:L", south="1:S 8:L", inside=((4, 24, "TT", "south"),), points=((2, 22), (7, 26)), lamps=[(5, 23)])
        self.furnish("radio_room", north="1:I 8:N", south="1:L 3:TT 6:H 9:C", inside=(), points=((3, 33), (7, 35)), lamps=[(5, 33)])
        self.furnish("museum", north="26:L 36:u 45:F", south="26:F 30:C 36:O 41:C 46:L", inside=((28, 45, "AA", "south"), (34, 45, "AA", "south"), (40, 45, "AA", "south"),
                     (29, 49, "AA", "south"), (38, 49, "AA", "south")), points=((27, 47), (36, 47), (44, 47), (34, 51)), lamps=[(31, 47), (41, 47)])

    # --- В «Хранилище» ---------------------------------------------------------------------------------------------------

    def vault(self) -> None:
        g = L0
        carve = self.carve
        carve("main_stacks", g, 15, 8, 46, 40, "Основной фонд", "Main stacks", PARQUET, "main_stacks", "c")
        carve("mobile_stacks", g, 48, 8, 70, 30, "Подвижной фонд", "Mobile stacks", LINO, "mobile_stacks", "c")
        carve("corridor_c", g, 1, 42, 88, 44, "Проход хранилища", "Vault passage", CONCRETE, "vault_corridor", "c")
        carve("drawings_store", g, 1, 1, 13, 6, "Чертежи", "Drawings store", LINO, "drawings_store", "c")
        carve("special_store", g, 1, 8, 13, 20, "Спецхран", "Special store", CONCRETE, "special_store", "c")
        carve("film_store", g, 1, 22, 13, 30, "Фильмотека", "Film store", TILE, "film_store", "c")
        carve("map_store", g, 1, 32, 13, 40, "Карты и планы", "Map store", LINO, "map_store", "c")
        carve("dusting", g, 15, 1, 26, 6, "Обеспыливание", "Dusting room", TILE, "dusting_room", "c")
        carve("disinfection", g, 28, 1, 36, 6, "Дезкамера", "Disinfection", TILE, "disinfection", "c")
        carve("book_lift", g, 38, 1, 46, 6, "Книжный лифт", "Book lift", CONCRETE, "book_lift", "c")
        carve("stack_post", g, 48, 1, 58, 6, "Пост хранилища", "Vault post", LINO, "vault_post", "c")
        carve("keeper_room", g, 60, 1, 70, 6, "Кабинет хранителя", "Keeper's room", PARQUET, "keeper_room", "c")
        carve("passage_c", g, 72, 26, 74, 40, "Проход к подвижному фонду", "Way to the mobile stacks", CONCRETE, "vault_passage", "c")
        carve("negatives", g, 76, 26, 88, 32, "Негативы", "Negatives", TILE, "negatives", "c")
        carve("bound_papers", g, 76, 34, 88, 40, "Подшивки", "Bound newspapers", LINO, "bound_papers", "c")
        carve("manuscripts", g, 82, 8, 88, 24, "Рукописи", "Manuscripts", PARQUET, "manuscripts", "c")
        carve("conservation", g, 72, 1, 88, 6, "Консервация", "Conservation", CONCRETE, "conservation", "c")
        carve("passage_north", g, 72, 8, 74, 10, "Проход к лестнице фонда", "Way to the stack stairs", CONCRETE, "vault_passage", "c")
        carve("reserve", g, 1, 46, 13, 56, "Запасник", "Reserve store", CONCRETE, "reserve", "c")
        carve("phonotheque", g, 15, 46, 28, 56, "Фонотека", "Sound archive", BROWN, "phonotheque", "c")
        carve("evacuated", g, 30, 46, 46, 56, "Эвакофонд", "Evacuated fund", CONCRETE, "evacuated_fund", "c")
        carve("broadcast_store", g, 58, 46, 88, 54, "Плёнки эфира", "Broadcast tapes", LINO, "broadcast_store", "c")
        self.tower("stairs_vault", 48, 46, L0, L1, "Лестница хранилища", "Vault stairs", "plain", "c", VAULT, VAULT)
        self.tower("stairs_stack", 72, 12, L0, L1, "Лестница фонда", "Stack stairs", "fire", "c", VAULT, VAULT)
        for x, z, facing in ((7, 7, "south"), (14, 4, "east"), (27, 4, "east"), (37, 4, "east"), (47, 4, "east"), (59, 4, "east"), (71, 4, "east"),
                             (20, 7, "south"), (32, 7, "south"), (43, 7, "south"), (54, 7, "south"),
                             (14, 12, "east"), (14, 26, "east"), (14, 36, "east"), (7, 21, "south"), (7, 31, "south"), (7, 41, "south"),
                             (20, 41, "south"), (38, 41, "south"), (47, 28, "east"), (47, 11, "east"), (71, 18, "east"), (73, 25, "south"), (73, 41, "south"),
                             (71, 28, "east"), (75, 29, "east"), (75, 37, "east"), (82, 33, "south"), (82, 41, "south"), (85, 25, "south"), (85, 7, "south"),
                             (7, 45, "south"), (14, 50, "east"), (21, 45, "south"), (29, 50, "east"), (38, 45, "south"), (49, 45, "south"),
                             (63, 45, "south"), (82, 45, "south")):
            self.door(g, x, z, facing)
        # The Librarian's room opens onto the mobile stacks too: her way out.
        self.door(g, 65, 7, "south")
        self.door(g, 73, 7, "south")
        self.door(g, 73, 11, "south")

    def vault_furniture(self) -> None:
        g = L0
        self.labyrinth()
        self.mobile_stacks()
        self.furnish("corridor_c", north="4:L 16:C 27:S 33:L 51:L 60:C 66:S 78:L", south="12:S 26:L 33:C 44:L 55:S 70:L 76:C", points=((4, 43), (17, 43), (30, 43), (44, 43), (58, 43), (70, 43), (85, 43)),
                     lamps=[(12, 43), (28, 43), (42, 43), (68, 43), (84, 43)])
        self.furnish("drawings_store", north="1:AAA 6:L 9:AAA", south="1:C 10:AA 13:S", points=((3, 4), (11, 4)), lamps=[(6, 4)])
        self.furnish("special_store", north="1:X 3:FF 9:FF", south="1:L 3:FF 10:C", inside=((3, 11, "FFFF", "south"), (9, 11, "FF", "south"), (3, 14, "FF", "south"), (7, 14, "FFFF", "south"),
                     (3, 17, "FFFF", "south"), (9, 17, "FF", "south")), points=((2, 10), (12, 15), (6, 16), (2, 19)), lamps=[(7, 10), (6, 19)])
        # The bars of the special store: a cage across its south end, its gate open.
        self.furnish("film_store", north="1:II 10:L", south="1:S 9:II 13:C", inside=((3, 26, "IIII", "south"), (9, 26, "II", "south")), points=((2, 28), (8, 24), (12, 28)), lamps=[(7, 24)])
        self.furnish("map_store", north="1:AAA 10:C", south="1:L 3:AA 10:S", inside=((3, 36, "AAA", "south"), (9, 36, "AA", "south")), points=((2, 34), (8, 38), (12, 38)), lamps=[(7, 38)])
        self.furnish("dusting", north="15:KKK 21:L", south="16:S 23:C", inside=((21, 4, "KK", "south"),), points=((17, 4), (25, 3)), lamps=[(19, 4)])
        self.furnish("disinfection", north="28:GG 33:G", south="28:L 35:I", points=((30, 4), (35, 3)), lamps=[(32, 4)])
        self.furnish("book_lift", north="38:WWW 45:S", south="38:C 46:L", inside=((41, 4, "j", "south"),), points=((40, 5), (45, 4)), lamps=[(43, 4)])
        self.furnish("stack_post", north="48:I 53:DD 57:L", south="49:H 57:S", inside=(), points=((50, 4), (56, 4)), lamps=[(53, 5)])
        self.breaker("breaker_c", 50, g + 2, 1, "south")
        self.furnish("keeper_room", north="60:RRRR 67:L 69:B", south="61:H 69:X", inside=((63, 4, "Da", "south"),), points=((61, 4), (68, 4)), lamps=[(66, 3)])
        self.furnish("passage_c", west="33:C", east="33:L", points=((73, 28), (73, 38)), lamps=[(73, 35)])
        self.furnish("negatives", north="77:II 82:II 87:L", south="77:S 87:C", inside=((79, 29, "II", "south"), (84, 29, "II", "south")), points=((77, 30), (87, 29)), lamps=[(82, 31)])
        self.furnish("bound_papers", north="77:EE 86:EE", south="77:L 87:S", inside=((78, 37, "EEE", "south"), (84, 37, "EE", "south")), points=((77, 39), (87, 36), (82, 35)), lamps=[(82, 39)])
        self.furnish("manuscripts", north="82:X", south="82:L 88:C", west="11:FF", east="11:FFFF 18:FFF", inside=((85, 13, "Ta", "south"), (85, 17, "aT", "south")), points=((84, 10), (84, 20), (86, 15)),
                     lamps=[(85, 10), (85, 21)])
        self.furnish("conservation", north="75:EEE 82:L", south="77:C 80:S 88:G", inside=((78, 4, "TT", "south"), (84, 4, "z", "south")), points=((75, 4), (87, 3)), lamps=[(80, 4)])
        self.furnish("reserve", north="1:C 11:JJ", south="1:EE 6:L 9:C 12:EE", inside=((3, 50, "zz", "south"), (8, 49, "JJ", "south"), (4, 53, "EEE", "south")), points=((2, 48), (11, 54), (10, 51)),
                     lamps=[(6, 48)])
        self.furnish("phonotheque", north="16:HH 24:HH", south="15:L 18:HHH 25:C 28:S", inside=((18, 50, "TaT", "south"), (24, 50, "TT", "south")), points=((17, 48), (27, 53), (22, 53)), lamps=[(21, 52)])
        self.furnish("evacuated", north="31:JJ 43:GG", south="31:L 35:CC 41:EE 46:C", inside=((33, 50, "EEE", "south"), (39, 50, "zz", "south"), (43, 51, "JJ", "south")), points=((32, 53), (38, 48), (45, 49)),
                     lamps=[(37, 53), (43, 48)])
        self.furnish("broadcast_store", north="59:FFF 67:FFFF 74:L 77:FFF 86:C", south="58:L 60:FFFF 68:FF 73:S 78:FFFF 88:L",
                     inside=((61, 50, "FFFF", "south"), (68, 50, "vT", "south"), (74, 50, "FFFF", "south"), (82, 50, "FFFF", "south")), points=((60, 48), (71, 52), (80, 48), (87, 52)), lamps=[(66, 48), (72, 52), (84, 48)])

    def labyrinth(self) -> None:
        """
        The main stacks: racks three high in lines along x, an aisle of two blocks between them, their gaps never one behind
        another, cross racks that break every long view; in the middle a clearing with a table and its lamp. Some racks are
        cracked (collapse_<n>): a noise beside one brings it down across its aisle (dev.polnoch.trial.RoundArchive).
        """
        g = L0
        m = self.m
        lines = {
            10: ((17, 22), (25, 31), (34, 38), (41, 44)),
            13: ((15, 19), (22, 27), (30, 36), (39, 46)),
            16: ((17, 23), (26, 30), (33, 41), (44, 44)),
            19: ((15, 18), (21, 25), (37, 40), (43, 46)),
            22: ((17, 22), (40, 44)),
            25: ((15, 19), (22, 25), (37, 41), (44, 46)),
            28: ((17, 24), (27, 34), (37, 43)),
            31: ((15, 20), (23, 29), (32, 38), (41, 46)),
            34: ((17, 21), (24, 31), (34, 40), (43, 44)),
            37: ((15, 18), (21, 27), (30, 36), (39, 46)),
        }
        for z, runs in lines.items():
            for x1, x2 in runs:
                for x in range(x1, x2 + 1):
                    if (x, g, z) not in self.keep_free and m.get(x, g + 1, z) == AIR:
                        self.rack(g, x, z, "x")
        # Cross racks: one cell of the two of an aisle, so that nobody sees down its whole length.
        for x, z in ((24, 11), (36, 12), (28, 14), (41, 15), (20, 17), (34, 18), (24, 20), (42, 21), (20, 23), (42, 24), (24, 26), (36, 27), (30, 29), (40, 30),
                     (22, 32), (35, 33), (28, 35), (42, 36), (24, 38), (37, 39)):
            if (x, g, z) not in self.keep_free and m.get(x, g + 1, z) == AIR:
                self.rack(g, x, z, "z")
        self.furnish("main_stacks", north="16:L 28:C 37:L 45:S", south="16:C 29:L 34:S 45:L", west="11:C 18:L 29:C 33:L", east="15:L 23:C 33:L",
                     inside=((30, 21, "aT", "south"), (30, 23, "bb", "south"), (33, 21, "z", "south"), (28, 24, "j", "south"), (26, 17, "C", "south"), (40, 17, "z", "south"),
                             (19, 26, "C", "south"), (33, 26, "L", "south"), (38, 32, "C", "south"), (26, 32, "z", "south"), (18, 35, "S", "south")),
                     points=((16, 9), (31, 11), (44, 11), (18, 15), (38, 14), (27, 21), (35, 23), (45, 21), (17, 24), (28, 27), (44, 27), (22, 30), (39, 33), (17, 39), (33, 36), (44, 39)),
                     lamps=[(20, 11), (40, 12), (32, 18), (31, 25), (18, 21), (44, 26), (26, 30), (38, 36), (20, 39), (44, 18)])
        for number, (x, z, box) in enumerate(((23, 16, (24, 14, 24, 15)), (39, 13, (38, 11, 38, 12)), (22, 22, (23, 20, 23, 21)), (37, 25, (36, 23, 36, 24)),
                                              (24, 28, (25, 26, 25, 27)), (32, 31, (31, 29, 31, 30)), (19, 34, (18, 32, 18, 33)), (39, 37, (38, 35, 38, 36))), start=1):
            for y in range(g + 1, g + 4):
                state = m.get(x, y, z)
                if split(state)[1] != "stack_shelf":
                    raise ValueError(f"collapse_{number}: no rack at {x} {y} {z} ({state})")
                m.set(x, y, z, "polnoch:stack_shelf[axis=x,cracked=true,fill=folders]")
            m.object(f"collapse_{number}", x, g + 2, z)
            x1, z1, x2, z2 = box
            m.zone(f"collapse_{number}", x1, g + 1, z1, x2, g + 2, z2)

    def mobile_stacks(self) -> None:
        """The mobile stacks: three bays of three carriages between two standing aisles, on steel rails; the number of each bay
        on the walls at both its ends, the wheels at both ends of every carriage."""
        g = L0
        m = self.m
        z1, z2 = BAY_Z
        for number, (x1, x2) in BAYS.items():
            m.zone(f"bay_{number}", x1, g + 1, z1, x2, g + 3, z2)
            m.fill(x1, g, z1, x2, g, z2, METAL)
            for row, x in enumerate(range(x1 + GAP, x2 + 1), start=1):
                for z in range(z1, z2 + 1):
                    end = "north" if z == z1 else "south" if z == z2 else "none"
                    for y in range(g + 1, g + 4):
                        m.set(x, y, z, f"polnoch:mobile_shelf[case=none,end={end},row={row if end != 'none' and y == g + 2 else 0}]")
                        m.undressed.add((x, y, z))
            # What a round may move stays clear of everything: no mark, no trap, no lamp hangs in a bay.
            for x in range(x1, x2 + 1):
                for z in range(z1, z2 + 1):
                    self.keep_free.add((x, g, z))
                    m.undressed.update((x, y, z) for y in range(g + 1, g + H + 1))
                for z in (z1 - 1, z2 + 1):
                    self.keep_free.add((x, g, z))
            self.wall_sign(g, x1 + 1, 8, "south", f"bay_{number}", y=g + 3)
            self.wall_sign(g, x2 - 1, 30, "north", f"bay_{number}", y=g + 3)
        self.furnish("mobile_stacks", north="48:L 56:S 63:C 70:L", south="48:C 55:L 62:S 69:C", points=((49, 10), (59, 10), (69, 10), (49, 28), (59, 28), (69, 28), (55, 19), (62, 19)),
                     lamps=[(52, 10), (66, 10), (55, 16), (62, 22), (52, 28), (66, 28)])

    # --- Г «Экспедиция» --------------------------------------------------------------------------------------------------

    def dispatch(self) -> None:
        g, c, u = L0, L1, L2
        carve = self.carve
        carve("post_hall", g, 90, 40, 110, 50, "Пневмопочтовая", "Pneumatic post hall", TERRAZZO, "post_hall", "d")
        carve("crates_store", g, 90, 52, 100, 64, "Склад тары", "Crate store", CONCRETE, "crate_store", "d")
        carve("compressor", g, 102, 52, 110, 64, "Компрессорная", "Compressor room", CONCRETE, "compressor_room", "d")
        carve("corridor_d", g, 98, 1, 100, 38, "Коридор экспедиции", "Dispatch corridor", CONCRETE, "dispatch_corridor", "d")
        carve("sorting", g, 90, 1, 96, 10, "Сортировочная", "Sorting room", LINO, "sorting_room", "d")
        carve("packing_room", g, 90, 12, 96, 20, "Упаковочная", "Packing room", BROWN, "packing_room", "d")
        carve("dispatcher", g, 90, 22, 96, 28, "Диспетчер", "Dispatcher", LINO, "dispatcher", "d")
        carve("joinery", g, 90, 30, 96, 38, "Столярная", "Joinery", BROWN, "joinery", "d")
        carve("vent_chamber", g, 102, 18, 110, 24, "Венткамера", "Vent chamber", METAL, "vent_chamber", "d")
        carve("drainage", g, 102, 26, 110, 38, "Дренажная", "Drainage", CONCRETE, "drainage", "d")
        self.tower("stairs_service", 102, 4, L0, L1, "Служебная лестница", "Service stairs", "service", "d", BRICK, VAULT)
        carve("passage_service", c, 96, 4, 100, 36, "Служебный проход", "Service passage", CONCRETE, "service_passage", "d")
        self.tower("stairs_upper", 102, 24, L1, L2, "Лестница к выходу", "Exit stairs", "service", "d", VAULT, GRAY)
        carve("gatehouse", u, 98, 38, 110, 45, "Пропускной пункт", "Gatehouse", TERRAZZO, "gatehouse", "exit")
        carve("exit_tunnel", u, 103, 47, 105, 64, "Тоннель к воротам", "Tunnel to the gate", CONCRETE, "exit_tunnel", "exit")
        for x, z, facing in ((97, 5, "east"), (97, 16, "east"), (97, 25, "east"), (97, 34, "east"), (93, 11, "south"), (93, 21, "south"), (93, 29, "south"),
                             (93, 39, "south"), (99, 39, "south"), (106, 39, "south"), (101, 21, "east"), (101, 30, "east"), (106, 25, "south"), (95, 51, "south"),
                             (106, 51, "south"), (101, 58, "east")):
            self.door(g, x, z, facing)
        self.door(c, 101, 10, "east")
        self.door(c, 101, 30, "east")
        self.door(u, 103, 37, "south")
        self.door(u, 104, 46, "south")
        self.furnish("post_hall", north="90:L 96:I 101:TT 109:L", south="91:C 98:TT 108:S", inside=((95, 45, "KKK", "south"), (101, 45, "Kz", "south"), (107, 46, "C", "south")),
                     points=((92, 43), (99, 47), (108, 43), (104, 48)), lamps=[(94, 44), (105, 44), (99, 49)])
        self.furnish("crates_store", north="91:JJ 98:C", south="90:CC 95:EE 100:L", inside=((92, 56, "EE", "south"), (97, 56, "JJ", "south"), (93, 60, "C", "south"), (98, 61, "z", "south")),
                     points=((91, 54), (96, 62), (99, 58)), lamps=[(95, 58)])
        self.furnish("compressor", north="103:G 109:L", south="103:JJ 108:C 110:S", inside=((105, 56, "GG", "south"), (108, 59, "GG", "south")), points=((104, 54), (109, 57), (106, 62)), lamps=[(106, 60)])
        self.furnish("corridor_d", west="10:L 19:S 30:C", east="13:C 25:S 34:L", points=((99, 3), (99, 14), (99, 22), (99, 36)), lamps=[(99, 8), (99, 20), (99, 32)])
        self.furnish("sorting", north="90:EE 95:L", south="90:S 96:C", inside=((91, 5, "TTT", "south"),), points=((92, 8), (95, 3)), lamps=[(93, 7)])
        self.furnish("packing_room", north="90:C 95:H", south="90:L 95:S", inside=((91, 16, "TT", "south"), (95, 17, "z", "south")), points=((91, 18), (95, 14)), lamps=[(93, 14)])
        self.furnish("dispatcher", north="90:I 95:N", south="90:L 95:X", inside=((92, 25, "DD", "south"),), points=((91, 23), (95, 27)), lamps=[(93, 26)])
        self.breaker("breaker_d", 90, g + 2, 25, "east")
        self.furnish("joinery", north="90:H 95:G", south="90:C 96:L", inside=((91, 34, "TT", "south"),), points=((91, 32), (95, 36)), lamps=[(93, 36)])
        self.furnish("vent_chamber", north="103:GG 109:C", south="103:L 109:S", inside=((106, 21, "II", "south"),), points=((104, 20), (109, 22)), lamps=[(105, 23)])
        self.furnish("drainage", north="103:C 109:G", south="103:L 109:GG", inside=((105, 30, "~~", "south"), (108, 33, "~~", "south"), (106, 34, "~", "south")), points=((104, 28), (109, 31), (104, 35)),
                     lamps=[(106, 31)])
        self.furnish("passage_service", west="8:L 18:C 28:L", east="13:C 19:S 25:L 35:C", points=((99, 6), (99, 16), (99, 26), (99, 34)), lamps=[(99, 12), (99, 24)])
        self.furnish("gatehouse", north="99:I 109:L", south="99:S 108:C", inside=((106, 41, "KK", "south"),), points=((100, 42), (109, 43)), lamps=[(104, 42)])
        self.furnish("exit_tunnel", west="54:C", points=((104, 50), (104, 60)), lamps=[])
        self.m.zone("exit", 103, u + 1, 61, 105, u + 2, 64)

    # --- Stairs -------------------------------------------------------------------------------------------------------------

    def tower(self, name: str, x0: int, z0: int, low: int, high: int, ru: str, en: str, sort: str, dept: str, low_wall: str, high_wall: str) -> None:
        """The stairwell of the hospital (RustFoundry.stair_tower), its strip on the west side, its inner walls of the zone."""
        m = self.m
        step, step_slab, railing = self.STAIR_KINDS[sort]

        def at(a: int, v: int) -> tuple[int, int]:
            return x0 + a, z0 + v

        (low_ru, low_en), (high_ru, high_en) = self.level_name(low), self.level_name(high)
        self.room(f"{name}_lower", low, x0, z0, x0 + 8, z0 + 12, f"{ru}, {low_ru}", f"{en}, {low_en}", SLAB)
        self.room(f"{name}_upper", high, x0, z0, x0 + 8, z0 + 12, f"{ru}, {high_ru}", f"{en}, {high_en}", SLAB)
        for part in ("lower", "upper"):
            self.catalogue(f"{name}_{part}", "stairs" if sort == "plain" else f"stairs_{sort}", dept)

        def column(a: int, v: int, top: float) -> None:
            x, z = at(a, v)
            whole = int(top)
            if whole >= 1:
                m.fill(x, low + 1, z, x, low + whole, z, step)
            first = low + whole + 1
            if top > whole:
                m.set(x, first, z, step_slab)
                first += 1
            m.fill(x, first, z, x, high + H, z, AIR)

        for a in (7, 8):
            for v, top in ((9, 0.5), (8, 1.0), (7, 1.5), (6, 2.0)):
                column(a, v, top)
        for a in range(4, 9):
            for v in (4, 5):
                column(a, v, 2.5)
        for a in (4, 5):
            for v, top in ((6, 3.0), (7, 3.5), (8, 4.0), (9, 4.5)):
                column(a, v, top)

        def wall_column(x: int, z: int) -> None:
            for base, wall in ((low, low_wall), (high, high_wall)):
                m.set(x, base, z, SLAB)
                m.fill(x, base + 1, z, x, base + H, z, wall)

        for a, rows in ((3, range(4, 10)), (6, range(6, 10))):
            for v in rows:
                wall_column(*at(a, v))
        for a in range(4, 9):
            x, z = at(a, 3)
            m.fill(x, low + 1, z, x, low + H, z, low_wall)
            m.set(x, high + 1, z, railing)
        for a in (7, 8):
            x, z = at(a, 10)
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

    def partitions(self) -> None:
        """Doors across the long ways: nobody sees from one end of the vault passage, of the workshops' or the readers' corridor to
        the other, and a chase has something to shut behind it."""
        m = self.m
        for base, x, z1, z2, wall in ((L0, 29, 42, 44, VAULT), (L0, 57, 42, 44, VAULT), (L0, 75, 42, 44, VAULT), (L1, 71, 32, 34, OCHRE)):
            m.fill(x, base + 1, z1, x, base + H, z2, wall)
            if wall == OCHRE:
                m.fill(x, base + 2, z1, x, base + H, z2, WHITE)
            self.door(base, x, z1 + 1, "east")
        for base, z, x1, x2 in ((L1, 25, 11, 13), (L2, 30, 11, 13)):
            m.fill(x1, base + 1, z, x2, base + 2, z, OAK)
            m.fill(x1, base + 3, z, x2, base + H, z, WHITE)
            self.door(base, x1 + 1, z, "south")

    # --- What the script opens, the stations of the post -----------------------------------------------------------------

    def gates(self) -> None:
        """The doors of the vault, sealed until the cards are found (gate_*); of the dispatch, until the files are (gate_post*); the
        door of the service stairs, until they are sent (service_door)."""
        g, c, u = L0, L1, L2
        self.door(c, 47, 47, "east", "sealed", name="gate_vault")
        self.door(c, 71, 14, "east", "sealed", name="gate_stack")
        self.double_door(g, 89, 43, "east", "sealed", "gate_post")
        self.door(g, 89, 4, "east", "sealed", name="gate_sorting")
        self.door(g, 101, 15, "east", "sealed", name="service_door")
        # Where the Librarian comes out of for the last chase: the round takes the one some 32 blocks from the nearest player.
        for number, (x, y, z) in enumerate(((17, c + 1, 25), (66, c + 1, 28), (45, g + 1, 33), (55, g + 1, 28), (38, g + 1, 43)), start=1):
            self.m.object(f"librarian_hunt_{number}", x, y, z)
        # A short way back: from the service passage into the switch room of the catalogue, bolted on the passage's side.
        self.door(c, 95, 27, "east", "bolted")

    def stations(self) -> None:
        """The stations of the pneumatic post (objects post_*, the mouth of each at the height of the hands), and its tubes."""
        m = self.m
        for name, base, x, z, facing in (("post_a", L1, 46, 44, "west"), ("post_b", L1, 48, 4, "east"), ("post_d", L0, 105, 40, "south")):
            dx, dz = DIRS[facing]
            if kind(m.get(x - dx, base + 1, z - dz)) != "full":
                raise ValueError(f"{name}: no wall behind {x} {z}")
            for y, half in ((base + 1, "lower"), (base + 2, "upper")):
                if m.get(x, y, z) != AIR:
                    raise ValueError(f"{name} at {x} {y} {z} lands on {m.get(x, y, z)}")
                state = f"polnoch:post_station[facing={facing},half={half},ready=false]"
                if half == "upper":
                    m.object(name, x, y, z, state, "trial.polnoch.silence_archive.object.post")
                else:
                    m.set(x, y, z, state)
                m.undressed.add((x, y, z))
            self.keep_free.add((x + dx, base, z + dz))
            for y in range(base + 3, base + H + 1):
                m.set(x, y, z, "polnoch:post_tube[axis=y]")
                m.undressed.add((x, y, z))
        # The tubes one sees and follows: along the passage of the vault to the dispatch, over the post hall, along the hall of
        # the readers under the gallery and over the catalogue.
        for y, z, x1, x2 in ((L0 + H, 42, 50, 88), (L0 + H, 42, 90, 110), (L1 + H, 39, 16, 46), (L1 + H, 10, 48, 70)):
            for x in range(x1, x2 + 1):
                if m.get(x, y, z) == AIR:
                    m.set(x, y, z, "polnoch:post_tube[axis=x]")
                    m.undressed.add((x, y, z))

    # --- What a team searches, crawls through, stumbles over ------------------------------------------------------------

    def containers(self) -> None:
        g, c, u = L0, L1, L2
        for room, base, x, z, code, facing in (
                ("vestibule", c, 9, 28, "N", "west"), ("registration", c, 9, 19, "X", "west"), ("newspapers", c, 20, 2, "N", "west"),
                ("periodicals", c, 22, 6, "S", "east"), ("method_room", c, 46, 3, "N", "west"), ("reading_hall", c, 15, 34, "S", "east"),
                ("reading_hall", c, 46, 30, "S", "west"), ("reading_hall", c, 33, 39, "S", "north"), ("issue_desk", c, 25, 46, "X", "east"),
                ("lecture_hall", c, 25, 57, "S", "east"), ("lecture_hall", c, 46, 60, "N", "west"), ("projection", c, 23, 62, "S", "west"),
                ("catalog_hall", c, 70, 23, "N", "west"), ("catalog_hall", c, 48, 28, "S", "east"), ("catalog_hall", c, 60, 10, "S", "south"), ("accession", c, 94, 7, "S", "west"),
                ("paper_store", c, 94, 40, "S", "west"), ("restoration", c, 70, 38, "N", "west"), ("photo_lab", c, 94, 48, "M", "west"),
                ("gallery_south", u, 27, 39, "S", "north"), ("gallery_north", u, 28, 10, "S", "south"), ("exhibition", u, 34, 3, "X", "west"),
                ("museum", u, 46, 45, "X", "west"), ("council", u, 48, 33, "N", "east"), ("personnel", u, 80, 28, "N", "west"),
                ("main_stacks", g, 15, 24, "S", "east"), ("main_stacks", g, 46, 10, "S", "west"), ("main_stacks", g, 46, 29, "S", "west"), ("main_stacks", g, 24, 8, "S", "south"),
                ("main_stacks", g, 23, 40, "S", "north"), ("mobile_stacks", g, 48, 19, "S", "east"), ("mobile_stacks", g, 70, 23, "S", "west"),
                ("corridor_c", g, 48, 42, "S", "south"), ("corridor_c", g, 22, 42, "S", "south"), ("corridor_c", g, 86, 44, "S", "north"), ("special_store", g, 13, 17, "X", "west"),
                ("film_store", g, 1, 25, "S", "east"), ("map_store", g, 13, 34, "N", "west"), ("disinfection", g, 36, 5, "M", "west"), ("keeper_room", g, 70, 3, "X", "west"),
                ("phonotheque", g, 28, 48, "N", "west"), ("evacuated", g, 30, 52, "S", "east"), ("reserve", g, 13, 54, "S", "west"), ("broadcast_store", g, 88, 49, "X", "west"),
                ("bound_papers", g, 88, 38, "S", "west"), ("manuscripts", g, 82, 21, "S", "east"), ("passage_c", g, 72, 30, "S", "east"), ("post_hall", g, 110, 44, "S", "west"), ("post_hall", g, 90, 47, "S", "east"),
                ("compressor", g, 110, 55, "N", "west"), ("crates_store", g, 90, 58, "S", "east"), ("sorting", g, 90, 8, "N", "east"), ("dispatcher", g, 96, 23, "N", "west"),
                ("drainage", g, 110, 36, "S", "west"), ("joinery", g, 90, 36, "S", "east"), ("passage_service", c, 96, 33, "S", "east"), ("gatehouse", u, 110, 39, "N", "west"),
                ("corridor_d", g, 100, 6, "S", "west"), ("corridor_a", c, 13, 22, "S", "west"), ("corridor_a", c, 11, 27, "S", "east"), ("corridor_b", c, 48, 32, "S", "south"),
                ("corridor_b", c, 94, 34, "N", "north")):
            self.piece(base, x, z, code, facing, room)

    def ducts(self) -> None:
        """Short crawl holes through walls between rooms of one department."""
        g, c = L0, L1
        self.duct("duct_a", c, 5, 47, 5, 47, [(5, 47)])
        self.duct("duct_b", c, 71, 38, 71, 38, [(71, 38)])
        self.duct("duct_c", g, 14, 18, 14, 18, [(14, 18)])
        self.duct("duct_c2", g, 29, 54, 29, 54, [(29, 54)])
        self.duct("duct_d", g, 101, 62, 101, 62, [(101, 62)])

    def tripwires(self) -> None:
        g, c, u = L0, L1, L2
        for z in (15, 28, 40, 53):
            self.tripwire(c, 11, z, 13, z)
        for z in (15, 27, 46):
            self.tripwire(u, 11, z, 13, z)
        for x in (58, 70, 82):
            self.tripwire(c, x, 32, x, 34)
        for x in (52, 67, 76):
            self.tripwire(u, x, 22, x, 24)
        for x in (10, 24, 41, 53, 65, 80):
            self.tripwire(g, x, 42, x, 44)
        self.tripwire(g, 72, 32, 74, 32)
        for z in (12, 28, 36):
            self.tripwire(g, 98, z, 100, z)
        for z in (9, 21, 31):
            self.tripwire(c, 96, z, 100, z)
        self.tripwire(c, 82, 27, 84, 27)
        self.tripwire(u, 32, 10, 32, 12)
        self.tripwire(u, 44, 26, 46, 26)

    # --- The rounds ------------------------------------------------------------------------------------------------------

    def patrols(self) -> None:
        """The archivists (orderlies in the look of the zone), the Listener in the stacks, the Librarian's own ways."""
        g, c, u = L0, L1, L2
        self.route("a_reading", c, (40, 23), (44, 33), (33, 32), (30, 41 - 3), (30, 45), (43, 46), (35, 47), (36, 52), (27, 60), (35, 62), (44, 54), (36, 52), (42, 45), (42, 38), (31, 26), (27, 17),
                   (18, 18), (27, 12), (42, 12))
        self.route("a_west", c, (28, 6), (33, 3), (28, 11), (18, 11), (12, 11), (18, 6), (12, 4), (4, 7), (12, 11), (12, 21), (5, 23), (12, 21), (12, 42), (5, 44), (12, 42), (12, 51), (5, 51), (12, 52),
                   (6, 57), (11, 61), (20, 58), (27, 58), (27, 52), (35, 47), (31, 45), (30, 38), (18, 27), (18, 12), (28, 11))
        self.route("a_upper", u, (17, 38), (30, 37), (44, 38), (44, 24), (44, 12), (30, 12), (26, 7), (18, 5), (12, 6), (4, 5), (12, 11), (12, 14), (5, 16), (12, 24), (5, 26), (12, 33), (7, 32), (12, 39),
                   (17, 38), (31, 43), (43, 50), (28, 51), (31, 43))
        self.route("b_catalog", c, (66, 12), (52, 12), (52, 7), (59, 6), (66, 7), (74, 5), (83, 6), (92, 4), (83, 6), (83, 12), (83, 25), (90, 28), (83, 28), (84, 33), (66, 33), (66, 28), (52, 21), (50, 14))
        self.route("b_workshops", c, (76, 33), (76, 38), (75, 42), (76, 48), (84, 52), (92, 48), (88, 43), (86, 37), (86, 33), (62, 33), (62, 37), (64, 43), (64, 47), (68, 53), (64, 47), (68, 37), (52, 33),
                   (52, 37), (52, 43), (52, 33))
        self.route("b_upper", u, (76, 23), (75, 18), (71, 12), (66, 19), (61, 15), (54, 18), (56, 12), (54, 23), (52, 27), (50, 33), (60, 34), (66, 29), (78, 30), (70, 34), (70, 23))
        self.route("c_stacks", g, (45, 9), (32, 9), (16, 12), (20, 15), (31, 18), (28, 21), (35, 21), (45, 24), (35, 27), (26, 27), (16, 27), (21, 33), (31, 33), (40, 33), (45, 36), (38, 39), (20, 39),
                   (20, 43), (38, 43), (38, 39), (45, 30), (40, 21), (45, 18), (38, 15))
        self.route("c_west", g, (7, 43), (7, 38), (2, 33), (7, 29), (12, 24), (7, 19), (12, 13), (7, 9), (7, 5), (12, 3), (20, 5), (31, 5), (43, 5), (50, 3), (54, 9), (62, 10), (69, 17), (69, 29), (59, 28), (49, 29),
                   (49, 10), (45, 11), (45, 9), (32, 9), (20, 9), (16, 12), (16, 27), (16, 36), (7, 43 - 5))
        self.route("c_south", g, (62, 43), (63, 47), (72, 48), (86, 47), (86, 53), (72, 52), (63, 47), (62, 43), (49, 43), (38, 43), (38, 48), (45, 53), (32, 48), (26, 52), (16, 48), (21, 43), (7, 43), (3, 47), (10, 48), (7, 43),
                   (38, 43), (73, 43), (73, 38), (80, 35), (86, 36), (82, 39), (82, 43))
        self.route("d_dispatch", g, (99, 30), (99, 22), (93, 24), (99, 16), (93, 14), (93, 18), (99, 16), (99, 4), (92, 7), (99, 4), (99, 21), (104, 22), (108, 23), (99, 21), (99, 30), (104, 33), (108, 28), (106, 38),
                   (106, 42), (94, 42), (95, 49), (95, 55), (99, 60), (95, 49), (99, 42), (99, 37))
        # The Librarian: out of her room, round the stacks, up through the halls of the readers, on the tail of the last capsule.
        self.route("librarian_den", g, (66, 4), (65, 9), (55, 10), (49, 18), (55, 28), (62, 28), (69, 18), (65, 9))
        self.route("librarian_stacks", g, (49, 29), (45, 27), (35, 24), (27, 21), (17, 24), (16, 33), (22, 39), (38, 39), (45, 33), (45, 27), (49, 29), (69, 28), (69, 10), (49, 10))
        self.route("librarian_halls", c, (50, 24), (44, 25), (30, 25), (17, 25), (30, 25), (30, 38), (35, 45), (42, 38), (44, 25), (50, 24), (52, 12), (66, 12), (68, 28), (55, 33), (66, 33), (66, 28), (52, 28))
        self.route("librarian_post", g, (92, 43), (108, 43), (104, 48), (94, 48), (99, 43), (99, 30), (99, 14), (99, 30), (99, 43))

    # --- The story, the way, the names ------------------------------------------------------------------------------------

    def notes(self) -> None:
        m = self.m
        g, c, u = L0, L1, L2
        for name, x, y, z, facing in (("note_1", 1, c + 1, 22, "east"), ("note_2", 67, g + 1, 5, "west"), ("note_3", 70, c + 1, 20, "west"), ("note_4", 92, g + 1, 27, "north")):
            if m.get(x, y, z) != AIR or (x, y - 1, z) in self.keep_free:
                raise ValueError(f"{name}: the lectern at {x} {y} {z} lands on {m.get(x, y, z)}")
            m.object(name, x, y, z, LECTERN.format(facing=facing), "trial.polnoch.silence_archive.object.note")

    def wayfinding(self) -> None:
        """
        Lanes on the floor in the colour of where they lead (green through the readers' halls, ochre to the catalogue, blue
        down into the vault and through it, red out by the service stairs), the letter of each department at its entrance,
        pointers at the forks, a plan of evacuation in every department, red lamps at the stairs and along the way out. No
        board under a lane creaks (creaks): the painted way is the quiet way.
        """
        g, c, u = L0, L1, L2
        self.stripe(c, "green", (8, 32), (12, 32), (12, 18), (12, 12))
        self.stripe(c, "ochre", (12, 31), (20, 32), (27, 32), (27, 26), (44, 27), (49, 26), (53, 22), (57, 21))
        self.stripe(c, "blue", (57, 22), (64, 22), (69, 14), (73, 15))
        self.stripe(c, "blue", (43, 38), (43, 45), (45, 47), (49, 47))
        self.stripe(g, "blue", (49, 47), (49, 43), (47, 43), (48, 29), (49, 27))
        self.stripe(g, "gray", (73, 20), (69, 19), (69, 28))
        self.stripe(g, "red", (52, 43), (86, 43), (92, 43), (99, 42), (99, 20), (99, 15), (103, 15))
        self.stripe(c, "red", (103, 9), (99, 10), (99, 30), (103, 30))
        self.stripe(u, "red", (103, 33), (103, 40), (104, 49), (104, 62))
        self.wall_sign(c, 13, 28, "west", "dept_silence_a", y=c + 3)
        self.wall_sign(c, 48, 22, "east", "dept_silence_b", y=c + 3)
        self.wall_sign(g, 53, 44, "north", "dept_silence_c", y=g + 3)
        self.wall_sign(g, 90, 49, "east", "dept_silence_d", y=g + 3)
        self.way_sign(c, 11, 23, "east", "reading", (14, 18), y=c + 3)
        self.way_sign(c, 46, 20, "west", "catalog", (47, 24), y=c + 3)
        self.way_sign(c, 70, 18, "west", "stacks", (71, 14), y=c + 3)
        self.way_sign(c, 38, 41, "south", "stacks", (47, 47), y=c + 3)
        self.way_sign(g, 72, 42, "south", "post", (88, 43), y=g + 3)
        self.way_sign(g, 94, 50, "north", "service", (99, 38), y=g + 3)
        self.way_sign(g, 98, 23, "east", "service", (101, 15), y=g + 3)
        for name, base, x, z, facing in (("evac_a", c, 13, 43, "west"), ("evac_b", c, 60, 34, "north"), ("evac_c", g, 30, 42, "south"), ("evac_d", g, 98, 28, "east"),
                                         ("evac_a2", u, 13, 32, "west"), ("evac_b2", u, 58, 22, "south")):
            self.wall_poster(base, x, z, facing, "evacuation")
            self.m.object(name, x, base + 2, z, None, "trial.polnoch.silence_archive.object.evacuation")
        self.wall_poster(c, 64, 30, "north", "catalog_manual")
        self.wall_poster(g, 60, 8, "south", "stacks_manual")
        self.wall_poster(g, 57, 30, "north", "stacks_manual")
        self.wall_poster(g, 107, 40, "south", "post_manual")
        self.wall_poster(c, 46, 42, "west", "post_manual")
        self.wall_poster(c, 9, 32, "west", "silence")
        self.wall_sign(c, 13, 34, "west", "note_boards")
        self.wall_sign(g, 36, 44, "north", "note_hush", y=g + 3)
        self.wall_sign(g, 32, 8, "south", "note_racks", y=g + 3)
        self.wall_sign(u, 11, 38, "east", "note_books", y=u + 3)
        self.wall_sign(g, 72, 37, "east", "note_still")
        for base, x, z in ((c, 12, 47), (u, 12, 44), (c, 83, 29), (u, 79, 18), (g, 49, 44), (c, 45, 47), (c, 70, 15), (g, 70, 17), (g, 99, 15), (g, 99, 4), (c, 99, 9), (c, 99, 31), (u, 103, 39),
                           (u, 104, 48), (u, 104, 59), (g, 73, 27)):
            self.guide_lamp(base, x, z)
        self.m.landmarks = [("globe", (29, c + 2, 23)), ("founder", (32, c + 2, 27)), ("cabinets", (58, c + 2, 19)), ("reading_tables", (22, c + 2, 14)),
                            ("carriages", (59, g + 2, 19)), ("clearing", (30, g + 2, 21)), ("post_station", (105, g + 2, 40)), ("exhibits", (15, u + 1, 4)),
                            ("issue_counter", (30, c + 2, 43)), ("lecture_benches", (36, c + 1, 56)), ("tapes", (72, g + 2, 50))]

    def stories(self) -> None:
        """
        Small stories told by things (as in the hospital, stage 23): what happened here before the subjects came — and what
        a round may do to them. tools/dress.py leaves them as they are; a solid thing stands on no way, spawn, search point or
        door front (dress.context knows them).
        """
        import dress

        m = self.m
        ctx = dress.context(m)

        def put(x: int, y: int, z: int, state: str, solid: bool = False) -> None:
            pos = (x, y, z)
            if m.get(*pos) != AIR or pos in ctx.keep or (solid and pos in ctx.no_solid):
                raise ValueError(f"story piece {state} at {pos}: the cell is taken or must stay clear ({m.get(*pos)})")
            m.set(x, y, z, state)
            m.undressed.add(pos)

        g, c, u = L0 + 1, L1 + 1, L2 + 1
        # The accession room: a rack came down here long ago and nobody has cleared it — what the cracked ones of the vault do is
        # seen before the vault.
        for x, z in ((90, 2), (91, 2), (91, 3)):
            put(x, c, z, "polnoch:shelf_rubble", solid=True)
        for x, z, facing in ((89, 2, "east"), (90, 3, "south"), (92, 3, "west"), (91, 4, "north")):
            put(x, c, z, f"polnoch:floor_mark[facing={facing},mark=papers]")
        # The council sat behind its own barricade: the desks and a cabinet against the door, pushed aside since; the scratches of
        # them before it.
        for x in (50, 51):
            put(x, u, 26, "polnoch:desk[facing=north]", solid=True)
        put(53, u, 26, "polnoch:steel_cabinet[facing=north,half=lower]", solid=True)
        put(53, u + 1, 26, "polnoch:steel_cabinet[facing=north,half=upper]", solid=True)
        put(52, u, 27, "polnoch:floor_mark[facing=south,mark=scratches]")
        # The Librarian takes home whoever was loud: the drag of it over the threshold of her room.
        for x, z in ((66, 9), (65, 9), (65, 8), (65, 6), (65, 5)):
            put(x, g, z, "polnoch:floor_mark[facing=south,mark=drag]")
        put(64, g, 5, "polnoch:floor_mark[facing=east,mark=stain]")
        # The dispatch left in a hurry: the files of the last capsule on the floor before the station, the steps of those who ran in
        # the tunnel.
        for x, z, facing in ((104, 42, "east"), (106, 43, "south"), (103, 41, "west")):
            put(x, g, z, f"polnoch:floor_mark[facing={facing},mark=papers]")
        for z in (49, 52, 55):
            put(105, u, z, "polnoch:floor_mark[facing=south,mark=footprints]")

    def book_places(self) -> None:
        """Places of the archive's own trap (objects trap_noise_book_<n>): a book on the floor by a rack, a table, a cabinet — two of
        them eight blocks apart, none by a slot, before a door or where a wire hangs."""
        import dress

        m = self.m
        ctx = dress.context(m)
        slots = [tuple(slot) for group in m.slots.values() for slot in group]
        traps = [tuple(entry["pos"]) for name, entry in m.objects.items() if name.startswith("trap_")]
        by = {"stack_shelf", "table", "desk", "card_cabinet", "flat_file", "shelf", "counter"}
        chosen: list[tuple[int, int, int]] = []
        for room in self.BOOK_ROOMS:
            base, x1, z1, x2, z2 = m.rooms[room]
            placed, most = 0, 3 if room in ("main_stacks", "reading_hall") else 1
            for x in range(x1, x2 + 1):
                for z in sorted(range(z1, z2 + 1), key=lambda v: (v * 7 + x * 3) % 11):
                    pos = (x, base + 1, z)
                    if placed >= most or m.get(*pos) != AIR or pos in ctx.keep or pos in ctx.no_solid or not self.walkable(*pos):
                        continue
                    if any(abs(pos[0] - s[0]) + abs(pos[2] - s[2]) <= 3 and abs(pos[1] - s[1]) <= 2 for s in slots):
                        continue
                    if any(abs(pos[0] - t[0]) + abs(pos[2] - t[2]) <= 2 and abs(pos[1] - t[1]) <= 2 for t in traps):
                        continue
                    if any(abs(pos[0] - c[0]) + abs(pos[2] - c[2]) < 9 and abs(pos[1] - c[1]) < 4 for c in chosen):
                        continue
                    if split(m.get(x, base, z))[2].get("creaky") == "true":
                        continue
                    if not any(split(m.get(x + dx, base + 1, z + dz))[1] in by for dx, dz in DIRS.values()):
                        continue
                    chosen.append(pos)
                    placed += 1
        for number, pos in enumerate(chosen, start=1):
            m.object(f"trap_noise_book_{number}", *pos)

    def creaks(self) -> None:
        """
        The boards that creak (dev.polnoch.trial.RoundArchive): one cell in fourteen or so of the parquet, by a hash of its
        place — never two side by side, never under a lane, a runner or furniture, in a doorway, by a slot or where there is
        no way round it: whoever looks where they step walks past every one.
        """
        m = self.m
        slots = [tuple(slot) for group in m.slots.values() for slot in group]
        chosen: set[tuple[int, int, int]] = set()
        points = {tuple(point) for route in m.routes.values() for point in route}
        for room in self.parquet_rooms:
            base, x1, z1, x2, z2 = m.rooms[room]
            for x in range(x1, x2 + 1):
                for z in range(z1, z2 + 1):
                    if ((x * 73856093) ^ (z * 19349663) ^ (base * 83492791)) >> 3 & 0xFF >= 26:
                        continue
                    if split(m.get(x, base, z))[1] != "parquet" or m.get(x, base + 1, z) != AIR or (x, base, z) in self.keep_free or (x, base + 1, z) in points:
                        continue
                    if any((x + dx, base, z + dz) in chosen for dx in (-1, 0, 1) for dz in (-1, 0, 1)):
                        continue
                    if any(abs(x - s[0]) <= 1 and abs(z - s[2]) <= 1 and 0 <= s[1] - base <= 3 for s in slots):
                        continue
                    near = [(x + dx, base + 1, z + dz) for dx, dz in NEIGHBOURS if self.walkable(x + dx, base + 1, z + dz)]
                    if len(near) < 4 or not way_round(self.walkable, (x, base + 1, z), chosen):
                        continue
                    chosen.add((x, base, z))
        for x, y, z in chosen:
            m.set(x, y, z, CREAKY)

    def hollow(self) -> None:
        """The rock between the rooms is not built: a block whose every side is a whole block is seen by nobody — a third of the map
        less to place (the instance stands sooner, the client meshes less)."""
        m = self.m
        # A carriage goes away, a cracked rack comes down: what is behind them is seen then.
        whole = {pos for pos, state in m.cells.items() if kind(state) == "full" and split(state)[1] != "mobile_shelf"
                 and split(state)[2].get("cracked") != "true"}
        taken = {tuple(entry["pos"]) for entry in m.objects.values()}
        gone = [(x, y, z) for x, y, z in whole if (x, y, z) not in taken and all(
            (x + dx, y + dy, z + dz) in whole or not m.inside(x + dx, y + dy, z + dz)
            for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)))]
        for pos in gone:
            del m.cells[pos]

    def zone_of(self, cell: tuple[int, int, int]) -> str:
        """The zone of the chain a cell is in: the start (А, Б), the vault (В), the dispatch (Г), the way out."""
        room = self.room_at(cell)
        return {"c": "c", "d": "d", "exit": "exit"}.get(self.departments.get(room) if room else None, "start")

    def numbered(self, room: str) -> bool:
        return not room.startswith(WAY_PREFIXES) and room not in WAY_ROOMS and self.departments.get(room) in DEPARTMENT_TAGS and self.departments.get(room) != "exit"

    # --- The build ----------------------------------------------------------------------------------------------------------

    def build(self) -> MapPlan:
        plan = self.lay()
        burning = {(x, y - 2, z) for (x, y, z), state in plan.cells.items() if state == "polnoch:reading_lamp[lit=true]"}
        if burning != BURNING:
            raise ValueError(f"reading lamps that should burn and do not stand: {sorted(BURNING - burning)}")
        return plan

    def lay(self) -> MapPlan:
        self.shell()
        self.reading()
        self.upper_a()
        self.catalogue_dept()
        self.vault()
        self.dispatch()
        self.gates()
        self.partitions()
        self.stations()
        self.reading_furniture()
        self.catalogue_furniture()
        self.vault_furniture()
        self.refresh_doors()
        self.containers()
        self.ducts()
        self.tripwires()
        self.patrols()
        self.notes()
        self.wayfinding()
        self.creaks()
        self.trap_places()
        self.hospital_trap_places()
        self.book_places()
        self.stories()
        self.finishing()
        self.variant_doors()
        self.number_rooms()
        self.name_rooms()
        self.hollow()
        return self.m

    def number_rooms(self) -> None:
        m = self.m
        numbers: dict[str, int] = {}
        for dept in sorted({d for d in m.departments.values() if d in DEPARTMENT_TAGS and d != "exit"}):
            rooms = [room for room, d in m.departments.items() if d == dept and room in m.rooms and self.numbered(room)]
            for number, room in enumerate(sorted(rooms, key=lambda r: (-m.rooms[r][0], m.rooms[r][2], m.rooms[r][1], r)), start=1):
                numbers[room] = number
        m.numbers = numbers

    def name_rooms(self) -> None:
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

    def finishing(self) -> None:
        m = self.m
        missing = sorted(room for room in m.rooms if room not in self.departments or room not in self.places)
        if missing:
            raise ValueError(f"rooms without a department or a place of the catalogue: {missing}")
        m.departments = dict(self.departments)
        m.places = dict(self.places)
        for room in m.rooms:
            finish = FINISH_OF.get(room)
            if finish is None and room.startswith("stairs"):
                finish = "sil_stairs_service" if room.startswith(("stairs_service", "stairs_upper")) else "sil_stairs"
            m.finishes[room] = finish
        unfinished = sorted(room for room, finish in m.finishes.items() if finish is None)
        if unfinished:
            raise ValueError(f"rooms without a finish: {unfinished}")
        m.norms = dict(NORMS)


def way_round(walkable, pos: tuple[int, int, int], shut: set, box: int = 4) -> bool:
    """Whether the cells beside `pos` stay joined within `box` blocks without it and without the cells over `shut` floors."""
    x, y, z = pos
    near = [(x + dx, y, z + dz) for dx, dz in DIRS.values() if walkable(x + dx, y, z + dz)]
    if len(near) < 2:
        return False
    seen = {near[0]}
    queue = deque([near[0]])
    while queue:
        cx, cy, cz = queue.popleft()
        for dx, dz in DIRS.values():
            nxt = (cx + dx, cy, cz + dz)
            if nxt == pos or nxt in seen or abs(nxt[0] - x) > box or abs(nxt[2] - z) > box or (nxt[0], y - 1, nxt[2]) in shut or not walkable(*nxt):
                continue
            seen.add(nxt)
            queue.append(nxt)
    return all(cell in seen for cell in near)


def build_silence_archive() -> MapPlan:
    return SilenceArchive().build()


def room_names() -> dict[str, tuple[str, str]]:
    archive = SilenceArchive()
    archive.build()
    return archive.names


# --- The logic of the zones ---------------------------------------------------------------------------------------------

def door_cells(plan: MapPlan, *names: str) -> set[tuple[int, int, int]]:
    cells = set()
    for name, entry in plan.objects.items():
        if any(name == want or name.startswith(want + "_") and name[len(want) + 1:].isdigit() for want in names):
            x, y, z = entry["pos"]
            cells.update({(x, y, z), (x, y + 1, z)})
    return cells


def section_under(rooms: dict, departments: dict[str, str], x: int, y: int, z: int) -> str:
    """The power section (a department's letter) of whatever hangs at this place: of the highest room under it."""
    under = [(base, -(x2 - x1) * (z2 - z1), room) for room, (base, x1, z1, x2, z2) in rooms.items() if x1 <= x <= x2 and z1 <= z <= z2 and base < y]
    if not under:
        raise ValueError(f"a lamp at {x} {y} {z} lights no room")
    dept = departments[max(under)[2]]
    return dept if dept in "abcd" else "d"


def check_power(plan) -> list[str]:
    """«Свет гаснет зал за залом»: every lamp burns with the hall it lights (five of the reading hall did with the dispatch)."""
    problems = []
    for name, entry in plan.objects.items():
        if name.startswith("lamp_"):
            section = section_under(plan.rooms, plan.departments, *entry["pos"])
            if name.split("_")[1] != section:
                problems.append(f"power: {name} at {entry['pos']} hangs in a room of section {section}")
    return problems


def check_zones(plan: MapPlan, seeded: bool = True) -> list[str]:
    """
    The chain of the scenario on the plan: before the cards are found, А and Б are walked and nothing else; with the vault
    open, В too; the dispatch once the files are found; the service stairs and the way out once they are sent. The slips and
    the drawers in А and Б, the bays in В, a station of the post in the zones open by its stage; everything reached without a
    lock pick, the way forward and the way back.
    """
    problems: list[str] = []
    vault = door_cells(plan, "gate_vault", "gate_stack")
    post = door_cells(plan, "gate_post", "gate_sorting")
    service = door_cells(plan, "service_door")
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

    def allowed(cells: dict, depts: set[str], when: str) -> None:
        for cell in cells:
            room = room_of(cell)
            if room is not None and plan.departments.get(room) not in depts:
                problems.append(f"zones: {room} is reached {when} (at {list(cell)})")
                return

    stages = ((set(), {"a", "b"}, "before the cards are found"), (vault, {"a", "b", "c"}, "before the files are found"),
              (vault | post, {"a", "b", "c", "d"}, "before the files are sent"))
    walks = []
    for opened, depts, when in stages:
        cells = walk(opened)
        allowed(cells, depts, when)
        walks.append(cells)
    first, second, third = walks
    # Upstairs in Г only the service stairs lead: the passage over them is not reached before they open.
    for cell in third:
        if (room_of(cell) or "").startswith(("stairs_service", "passage_service", "stairs_upper")):
            problems.append(f"zones: {room_of(cell)} is reached before the files are sent")
            break
    for slot in plan.slots.get("slip", []):
        if not reaches_block(first, tuple(slot)):
            problems.append(f"zones: the slip's place {slot} is not reached at the start")
    for name, entry in plan.objects.items():
        if name.startswith("drawer_") and not reaches_block(first, tuple(entry["pos"])):
            problems.append(f"zones: {name} is not reached at the start")
    for number, (x1, x2) in BAYS.items():
        for x in range(x1 + GAP, x2 + 1):
            for z in (BAY_Z[0] - 1, BAY_Z[1] + 1):
                if (x, L0 + 1, z) not in second:
                    problems.append(f"zones: the wheel of bay {number} at {x} {z} is not reached once the vault is open")
    for name in ("post_a", "post_b", "post_d"):
        if not reaches_block(third, tuple(plan.objects[name]["pos"])):
            problems.append(f"zones: {name} is not reached once the dispatch is open")
    out = walk(vault | post | service)
    box = plan.zones["exit"]
    if not any(box[0] <= c[0] <= box[3] and box[1] <= c[1] <= box[4] and box[2] <= c[2] <= box[5] for c in out):
        problems.append("zones: the way out is not reached with the service stairs open")
    if seeded:
        problems.extend(check_seed_doors(plan, zones=check_zones))
    return problems


def check_bays(plan: MapPlan) -> list[str]:
    """
    The mobile stacks: a bay is as wide as its carriages and its one open aisle, as the round will move them; nothing of the
    plan stands in it but the carriages; the cells before both ends of every carriage are free and joined round the bay without
    going through it — whichever aisle is open, every wheel is reached and nobody is shut in.
    """
    problems: list[str] = []
    walker = Walker(plan, {"none"})
    for name, box in plan.zones.items():
        if not name.startswith("bay_"):
            continue
        x1, y1, z1, x2, y2, z2 = box
        rows = x2 - x1 + 1 - GAP
        if rows < 2:
            problems.append(f"bays: {name} has {rows} carriage(s)")
        for x in range(x1, x2 + 1):
            for y in range(y1, y2 + 1):
                for z in range(z1, z2 + 1):
                    state = plan.get(x, y, z)
                    want = x >= x1 + GAP
                    if want != (split(state)[1] == "mobile_shelf") or not want and state != AIR:
                        problems.append(f"bays: {name} holds {state} at {x} {y} {z}")
        for cell in [tuple(entry["pos"]) for entry in plan.objects.values()] + [tuple(s) for g in plan.slots.values() for s in g] + [tuple(p) for p in plan.search_points]:
            if x1 <= cell[0] <= x2 and y1 <= cell[1] <= y2 and z1 <= cell[2] <= z2:
                problems.append(f"bays: something of the plan stands in {name} at {list(cell)}")
        fronts = [(x, y1, z) for x in range(x1 - 1, x2 + 2) for z in (z1 - 1, z2 + 1)]
        if any(walker.height(cell) is None for cell in fronts):
            problems.append(f"bays: a cell before the wheels of {name} is taken")
            continue
        seen = {fronts[0]}
        queue = deque([fronts[0]])
        while queue:
            cell = queue.popleft()
            for dx, dz in DIRS.values():
                nxt = walker.step(cell, dx, dz)
                if nxt is not None and nxt not in seen and not (x1 <= nxt[0] <= x2 and z1 <= nxt[2] <= z2) and abs(nxt[0] - x1) <= 12 and abs(nxt[2] - z1) <= 24:
                    seen.add(nxt)
                    queue.append(nxt)
        if any(cell not in seen for cell in fronts):
            problems.append(f"bays: the two ends of {name} are not joined round it")
    return problems


def check_collapses(plan: MapPlan, zones: bool = True) -> list[str]:
    """
    The racks that come down (objects and zones collapse_<n>): the cracked rack stands beside its aisle, the aisle is free —
    and with every one of them down at once the archive is as whole as before: its room stays one piece, every slot, point of a
    patrol, hiding place and the chain of the scenario are reached (check_zones).
    """
    problems: list[str] = []
    boxes = {name: box for name, box in plan.zones.items() if name.startswith("collapse_")}
    if len(boxes) < 6:
        problems.append(f"collapses: {len(boxes)} places, the archive needs 6 at least")
    fallen: dict[tuple[int, int, int], str] = {}
    slots = [tuple(slot) for group in plan.slots.values() for slot in group]
    for name, (x1, y1, z1, x2, y2, z2) in boxes.items():
        entry = plan.objects.get(name)
        if entry is None or split(plan.get(*entry["pos"]))[1] != "stack_shelf" or split(plan.get(*entry["pos"]))[2].get("cracked") != "true":
            problems.append(f"collapses: {name} has no cracked rack at its object")
            continue
        for x in range(x1, x2 + 1):
            for y in range(y1, y2 + 1):
                for z in range(z1, z2 + 1):
                    if kind(plan.get(x, y, z)) != "none":
                        problems.append(f"collapses: the aisle of {name} is taken at {x} {y} {z} by {plan.get(x, y, z)}")
                    if any(abs(x - s[0]) + abs(z - s[2]) <= 1 and abs(y - s[1]) <= 1 for s in slots):
                        problems.append(f"collapses: {name} falls on a slot")
                    fallen[(x, y, z)] = plan.get(x, y, z)
    walker = Walker(plan, {"none"})
    before = walker.reach(tuple(plan.routes["c_stacks"][0]))
    for x, y, z in fallen:
        plan.cells[(x, y, z)] = "polnoch:shelf_rubble"
    try:
        after = Walker(plan, {"none"}).reach(tuple(plan.routes["c_stacks"][0]))
        lost = [cell for cell in before if cell not in after and cell not in fallen]
        if lost:
            problems.append(f"collapses: with every rack down {len(lost)} cells are cut off, one of them {list(lost[0])}")
        for route, points in plan.routes.items():
            for point in points:
                if tuple(point) in fallen:
                    problems.append(f"collapses: a rack falls on the point {point} of {route}")
        if zones:
            problems.extend(f"with every rack down: {problem}" for problem in check_zones(plan, seeded=False))
    finally:
        for pos, state in fallen.items():
            if state == AIR:
                plan.cells.pop(pos, None)
            else:
                plan.cells[pos] = state
    return problems


def check_creaks(plan: MapPlan) -> list[str]:
    """The boards that creak: enough of them to be minded, each with a way round it, none before a door or by a slot."""
    boards = {pos for pos, state in plan.cells.items() if split(state)[1] == "parquet" and split(state)[2].get("creaky") == "true"}
    walked = {pos for pos, state in plan.cells.items() if split(state)[1] == "parquet"}
    problems: list[str] = []
    if len(boards) < 60:
        problems.append(f"creaks: {len(boards)} boards creak, the archive needs 60 at least")
    if walked and len(boards) > 0.1 * len(walked):
        problems.append(f"creaks: {len(boards)} of {len(walked)} boards creak, more than a tenth")
    walker = Walker(plan, {"none"})

    def walkable(x: int, y: int, z: int) -> bool:
        return walker.height((x, y, z)) is not None

    for x, y, z in sorted(boards):
        if walkable(x, y + 1, z) and not way_round(walkable, (x, y + 1, z), boards):
            problems.append(f"creaks: no way round the board at {x} {y} {z}")
    return problems


def check_post(plan: MapPlan) -> list[str]:
    """The stations of the post: three of them, the mouth on its desk, a free floor before each, no two in one department."""
    problems: list[str] = []
    walker = Walker(plan, {"none"})
    names = sorted(name for name in plan.objects if name.startswith("post_"))
    if len(names) < 3:
        problems.append(f"post: {len(names)} stations, the archive needs 3")
    for name in names:
        x, y, z = plan.objects[name]["pos"]
        namespace, path, props = split(plan.get(x, y, z))
        if path != "post_station" or props.get("half") != "upper" or split(plan.get(x, y - 1, z))[1] != "post_station":
            problems.append(f"post: {name} is no station at {x} {y} {z}")
            continue
        dx, dz = DIRS[props["facing"]]
        if walker.height((x + dx, y - 1, z + dz)) is None:
            problems.append(f"post: nobody can stand before {name}")
    return problems
