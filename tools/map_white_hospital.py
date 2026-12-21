"""«Корпус «Белый»» (polnoch:white_hospital): the hospital of Доктор Шелест, rebuilt on stage 24.

Stage 15 made the hospital out of the block of v0.2.0 (tools/map_white_block.py), one level up, a basement under it and a
wing of three floors to its east. The playtest of v0.5 (Issue #18) found it monotonous: rooms of one size in rows along
corridors 67 blocks long, walls of three colours, tripwires for the only trap. Stage 24 keeps the scenario, the host and
the outline of the building and rebuilds what a team walks through:

    level        y (floor block)   what is there
    basement     0                 the morgue under the wing, the freight tunnel west under the block with the boiler room
                                   on it, the way out
    ground       5                 zone A «Приёмное отделение» (the reception hall with the grand stair, the X-ray room);
                                   zone B «Стационар» rebuilt round a courtyard under snow: a row of wards with a narrow
                                   service passage behind them, a winter garden two floors high at the gate, a colonnade
                                   round the courtyard, the food block, the laundry, the nurses
    upper        10                zone C «Оперблок и архив» rebuilt round the two voids: galleries over the courtyard and
                                   the winter garden, a bridge across the garden, the operating suite, intensive care, the
                                   pharmacy store; the mezzanine of the reception hall belongs to zone A
    top          15                zone D «Лаборатория»: the third floor of the wing, the lift down to the morgue

How the departments look and are told apart (their faces, the signs, the stripes on the floor, the landmarks) and the
numbers every part must keep (corridors, loops, hiding, light, traps) are in docs/BIBLE.md («Нормы карты»); the plan
declares them (MapPlan.departments, places, landmarks) and maplib checks them.

The scenario opens the way forward; a lock pick never does:

    1 «Обход»       three fuses from zone A into the three fuse boxes of the switchboard: each lights one floor (a power
                    section of the trial); all three open the gate into zone B
    2 «Картотека»   the key card in zone B opens stairwell B up to zone C; two medical records in the archive, the third
                    in the head's office behind a code lock (the code is in the nurses' duty log, zone B)
    3 «Процедура»   the sample case from the operating suite of zone C up to the analyzer of the laboratory: the passage
                    into the wing opens; on the way the power goes out (the script)
    4 «Выписка»     the lift of the laboratory floor: two turn its winch, the cabin goes down to the morgue (the script
                    moves whoever is in it); out through the freight tunnel. The service door of the wing on the ground
                    floor and the morgue stairs open when the lift is down — a way down for whoever stayed behind

Each floor has a breaker (objects breaker_*): Доктор Шелест pulls them to put a floor in the dark, players push them
back. Gurneys (polnoch:gurney) stand in the corridors and the wards: players push them and vault over them, an enemy
has to shove one out of its way. IV stands (polnoch:iv_stand) clatter when somebody walks into them upright.
check_zones() plays the chain on the plan.
"""

from __future__ import annotations

import re
from itertools import zip_longest

from maplib import (AIR, CORRIDOR, DIRS, ROOM, SLAB, STEP, STEP_SLAB, TILE, WALL_HIGH, WOOD, MapPlan, Walker, bulb, door_state, kind,
                    lamp_state, reaches_block, split)
import map_white_block
from dress import OPPOSITE
from map_white_block import BARREL, BARS_X, BARS_Z, WhiteBlock

# The levels: the y of the floor blocks; rooms are four blocks of air above them.
B0, G1, G2, G3, ROOF = 0, 5, 10, 15, 20
H = 4
# The block of v0.2.0 goes up by this much; its roof is the floor of the top level.
DY = 5
BLOCK_ROOF = G3
SX, SY, SZ = 132, ROOF + 1, 68
# The wing: its west wall is the east wall of the block, its corridor runs north–south.
WING_X1, WING_X2, WING_Z2 = 105, 131, 47
CORRIDOR_X = (118, 120)
# The wall between zones A and B of the ground floor (the gate).
ZONE_WALL_X = 45
# Stage 24: the paint of each department at the foot of its walls (tools/dress.py carries it up the wall): admission
# green, the wards ochre, surgery blue, the laboratory and the basement grey (the laboratory is tiled to two metres, the
# basement is bare concrete — that tells them apart).
PAINT_A, PAINT_B, PAINT_C, PAINT_GREY = "zone:paint_green", "zone:paint_ochre", "zone:paint_blue", "zone:paint_gray"
WING_BAND = {B0: PAINT_GREY, G1: PAINT_GREY, G2: PAINT_C, G3: PAINT_GREY}
LEVEL_NAMES = {B0: ("подвал", "basement"), G1: ("1 этаж", "ground floor"), G2: ("2 этаж", "upper floor"), G3: ("3 этаж", "third floor")}
# Lamps on the power line by level: the trial's power sections light and darken them as groups.
SECTION = {G1: "g", G2: "u", G3: "t"}
GURNEY = "polnoch:gurney[facing={facing}]"
IV_STAND = "polnoch:iv_stand[facing={facing},fallen=false]"
LECTERN = "minecraft:lectern[facing={facing},has_book=true,powered=false]"
OBSERVER = "minecraft:observer[facing={facing},powered=false]"
NIGHT = "oxidized_"
SNOW = "minecraft:snow[layers=1]"
SNOW_DEEP = "minecraft:snow[layers=2]"
DEAD_PLANT = "minecraft:potted_dead_bush"
BARS_X_ = BARS_X
COLUMN = WALL_HIGH

# The voids of stage 24: two floors of air over the winter garden at the gate, the open sky over the courtyard.
ATRIUM = (46, 22, 53, 40)
# The columns of the winter garden along its east side, up through both floors (the bridge crosses at z 32..34).
GARDEN_COLUMNS = (25, 29, 37)
COURTYARD = (58, 22, 80, 40)
# Rooms under the open sky: no stripe is painted across them.
OUTDOORS = frozenset({"courtyard"})
# The mezzanine of the reception hall (zone A on the upper level) and the grand stair up to it.
MEZZANINE = (19, 18, 24, 48)
STAIRS_B = (96, 27, 104, 39)


# Stage 24: the norms the hospital is held to (BIBLE, «Нормы карты»; maplib.norms checks them on every build).
NORMS = {
    "place_types": 20,              # types of places of the catalogue, at least
    "loops_per_department": 2,      # loops for a chase in each department, at least
    "hiding_reach": 22,             # steps from any cell of a room to the nearest hiding place, at most
    "dead_ends_without_cover": 0,   # dead ends with neither a hiding place nor a second way
    "open_run": 16,                 # blocks of a straight way without cover, at most
    "patrols_in_narrow_ways": 0,    # patrol points in passages one block wide
    "objective_cover": 14,          # steps from a slot to a hiding place, at most
    "quiet_rooms": 1,               # rooms no patrol goes into, in each department
    "patrol_reach": 10,             # stage 24, part 3: blocks from a patrol point (±2 in height) ...
    "patrol_cover": 0.7,            # ... to this share of the floor of each department at least
    "patrol_crowd": 3,              # routes with points in one square of 6 x 6 blocks of a floor, at most
    "lit_share_power_min": 0.3,     # the share of the floor lit once the power is on
    "lit_share_power_max": 0.7,
    "lit_share_dark_max": 0.1,      # ... and in the dark of the start
    "battery_dark_blocks": 60,      # v0.6.4: blocks of the dark main way per battery expected in containers by it, at most
    "battery_reach": 4,             # ... the containers this near the way (blocks along the floor)
    "guide_lamp_reach": 8,          # a red lamp this close to each stairwell and to the exit
    "dept_signs": 1,                # the letter of the department at its entrance
    "evacuation_plans": 1,          # a plan of evacuation in each department
    "mark_reach": 12,               # a sign, a plan or a stripe this close ...
    "landmark_reach": 20,           # ... or a landmark this close ...
    "mark_in_sight": 0.85,          # ... to this share of the floor
    "trap_places": 6,               # places for each kind of trap, at least
    "trap_spacing": 8,              # blocks between two places of one kind, at least
}


# v0.6.1 (Issue #20: «поработай над неймингом комнат, чтобы было понятно и можно было адекватно ориентироваться»): what the
# team's panel calls each room (TrialHud.team, the line under a teammate's name). First the department (DEPARTMENT_TAGS:
# in Russian its letter, as on the plates at its entrances «Б — СТАЦИОНАР»; in English, which cannot read the plates, its
# word), then the room: what its door plate says (dress.py: «ПАЛАТА № 2», «ЩИТОВАЯ», «КАСТЕЛЯННАЯ»), and a corridor or a
# gallery by what it leads to or what stands by it — not by points of the compass nobody knows in the dark. The floor
# only where one department has the same thing on two floors (its stairs, the corridors of the wing). Short: the panel
# is as wide as its longest line and cuts what is wider (NAME_WIDTH), so what matters comes first.
DEPARTMENT_TAGS: dict[str, tuple[str, str]] = {
    "a": ("А", "Admission"), "b": ("Б", "Inpatient"), "c": ("В", "Surgery"), "d": ("Г", "Lab"), "e": ("Д", "Morgue"),
    "exit": ("Выход", "Exit"),
}
# v0.6.4 (stage 24, «номера комнат»): every room of a department has its number, on a plate by its door (dress.py,
# polnoch:room_number) and in its name before the room («Б-12 · Процедурная», «Inpatient 12 · Treatment room») — but
# the ways: the corridors, galleries, halls, stairs, the lift and the tunnel are named by what they lead to, as in a real
# hospital, where no corridor has a number. The rooms that had a number in their name keep it as their number (the
# wards 1–3, the exam rooms 1–2, the operating rooms 1–2); the others are numbered after them, floor by floor, from
# the north and the west.
WAY_PREFIXES = ("corridor", "gallery", "arcade", "ward_gallery", "service_passage", "wing_", "stairs", "lift_top", "lift_bottom", "lift_pit",
                "freight", "tunnel")
WAY_ROOMS = {"reception", "vestibule", "mezzanine", "winter_garden", "courtyard", "garden_bridge"}
FIXED_NUMBERS = {"exam_1": 1, "exam_2": 2, "ward_1": 1, "ward": 2, "ward_3": 3, "operating_1": 1, "operating_2": 2}


def numbered(room: str) -> bool:
    """Whether a room of the hospital has a number (a way has none)."""
    return not room.startswith(WAY_PREFIXES) and room not in WAY_ROOMS


def unnumbered_name(name: str) -> str:
    """The name of a room without the number it carries («Палата № 2» -> «Палата», «Operating room 1» -> «Operating room»)."""
    return re.sub(r"\s*(№\s*)?\d+$", "", name)
ROOM_NAMES: dict[str, tuple[str, str]] = {
    # А — admission: the ground floor west of the gate, and the mezzanine of its hall.
    "reception": ("Приёмный покой", "Hall"),
    "vestibule": ("Тамбур входа", "Entrance porch"),
    "cloakroom": ("Гардероб", "Cloakroom"),
    "exam_1": ("Смотровая № 1", "Exam room 1"),
    "exam_2": ("Смотровая № 2", "Exam room 2"),
    "equipment": ("Кладовая", "Storeroom"),
    "switchboard": ("Щитовая", "Switchboard room"),
    "registry": ("Регистратура", "Registry"),
    "duty_office": ("Кабинет дежурного врача", "Duty doctor's office"),
    "corridor_a_north": ("Коридор у гардероба", "Cloakroom corridor"),
    "corridor_a_main": ("Коридор к стационару", "Corridor to the wards"),
    "corridor_a_south": ("Коридор к рентгену", "X-ray corridor"),
    "decontamination": ("Санпропускник", "Decontamination"),
    "showers": ("Душевая", "Showers"),
    "xray": ("Рентген-кабинет", "X-ray room"),
    "linen": ("Бельевая", "Linen room"),
    "mezzanine": ("Антресоль, 2 этаж", "Mezzanine, upper floor"),
    # Б — the wards: the ground floor round the courtyard.
    "ward_gallery": ("Галерея у палат", "Ward gallery"),
    "service_passage": ("Ход за палатами", "Back passage"),
    "doctors": ("Ординаторская", "Doctors' room"),
    "ward_1": ("Палата № 1", "Ward 1"),
    "ward": ("Палата № 2", "Ward 2"),
    "ward_3": ("Палата № 3", "Ward 3"),
    "padded": ("Палата с мягкими стенами", "Padded room"),
    "isolation": ("Изолятор", "Isolation ward"),
    "supplies": ("Материальная", "Supply room"),
    "store": ("Кладовая", "Storeroom"),
    "winter_garden": ("Зимний сад", "Winter garden"),
    "courtyard": ("Двор", "Courtyard"),
    "arcade_west": ("Галерея у зимнего сада", "Cloister by the garden"),
    "arcade_east": ("Галерея у сестринской", "Cloister by the nurses"),
    "arcade_south": ("Галерея у столовой", "Cloister by the canteen"),
    "procedure": ("Процедурная", "Treatment room"),
    "nurses": ("Сестринская", "Nurses' room"),
    "corridor_b_east": ("Коридор у лестницы Б", "Stairwell B corridor"),
    "lavatory": ("Санузел", "Lavatory"),
    "canteen": ("Столовая", "Canteen"),
    "kitchen": ("Кухня", "Kitchen"),
    "showers_b": ("Душевые", "Showers"),
    "lounge": ("Комната отдыха", "Day room"),
    "pantry": ("Кладовая кухни", "Pantry"),
    "laundry": ("Прачечная", "Laundry"),
    "utility": ("Хозблок", "Utility room"),
    # В — surgery: the upper floor, and its stairwell Б from the wards.
    "stairs_b_lower": ("Лестница Б, 1 этаж", "Stairwell B, ground floor"),
    "stairs_b_upper": ("Лестница Б, 2 этаж", "Stairwell B, upper floor"),
    "archive": ("Архив", "Archive"),
    "preop": ("Предоперационная", "Scrub room"),
    "operating_1": ("Операционная 1", "Operating room 1"),
    "operating_2": ("Операционная 2", "Operating room 2"),
    "sterilization": ("Стерилизационная", "Sterilisation room"),
    "recovery": ("Послеоперационная палата", "Recovery ward"),
    "security": ("Комната охраны", "Security room"),
    "corridor_c_east": ("Коридор у лестницы Б", "Stairwell B corridor"),
    "closet": ("Подсобка", "Closet"),
    "gallery_north": ("Галерея у операционных", "Operating gallery"),
    "gallery_west": ("Галерея над зимним садом", "Garden gallery"),
    "gallery_east": ("Галерея у сестринской", "Nurses' gallery"),
    "gallery_south": ("Галерея у реанимации", "ICU gallery"),
    "garden_bridge": ("Мост над зимним садом", "Garden bridge"),
    "nurses_upper": ("Сестринская", "Nurses' room"),
    "corridor_c_main": ("Коридор у архива", "Archive corridor"),
    "linen_c": ("Бельевая", "Linen room"),
    "surgeons": ("Ординаторская", "Surgeons' room"),
    "head_office": ("Кабинет заведующего", "Head's office"),
    "lavatory_upper": ("Санузел", "Lavatory"),
    "icu": ("Реанимация", "Intensive care"),
    "pharmacy": ("Аптека", "Pharmacy"),
    "dressing": ("Перевязочная", "Dressing room"),
    "corridor_c_south": ("Коридор к проявочной", "Darkroom corridor"),
    "darkroom": ("Проявочная", "Darkroom"),
    "linen_upper": ("Кастелянная", "Linen store"),
    "staff_room": ("Комната персонала", "Staff room"),
    "laboratory": ("Инструментальная", "Instrument room"),
    "drug_store": ("Склад препаратов", "Drug store"),
    "dispatch": ("Диспетчерская", "Dispatch room"),
    # Г — the laboratory: the third floor of the wing, and the way up to it from the upper floor.
    "wing_passage_upper": ("Переход во флигель", "Passage to the wing"),
    "wing_corridor_upper": ("Коридор флигеля, 2 этаж", "Wing corridor, upper floor"),
    "stairs_lab_lower": ("Лестница флигеля, 2 этаж", "Wing stairs, upper floor"),
    "stairs_lab_upper": ("Лестница флигеля, 3 этаж", "Wing stairs, third floor"),
    "corridor_lab": ("Коридор лаборатории", "Lab corridor"),
    "lab_office": ("Кабинет завлаба", "Lab head's office"),
    "lab": ("Лаборатория", "Laboratory"),
    "lab_wash": ("Моечная", "Washing room"),
    "cold_store": ("Холодильник образцов", "Sample cold store"),
    "lab_boxes": ("Стерильные боксы", "Clean boxes"),
    "lab_electrical": ("Электрощитовая", "Switch room"),
    "lab_staff": ("Комната лаборантов", "Lab assistants' room"),
    "lift_machine": ("Машинное отделение", "Lift machine room"),
    "lift_top": ("Кабина лифта", "Lift cabin"),
    # Д — the morgue: the basement, and the wing's ground floor that leads down to it.
    "wing_passage_lower": ("Переход к моргу", "Wing passage"),
    "wing_corridor_lower": ("Коридор флигеля, 1 этаж", "Wing corridor"),
    "stairs_morgue_upper": ("Лестница в морг, 1 этаж", "Stairs, ground floor"),
    "stairs_morgue_lower": ("Лестница в морг, подвал", "Stairs, basement"),
    "corridor_morgue": ("Коридор морга", "Morgue corridor"),
    "autopsy": ("Секционная", "Autopsy room"),
    "morgue": ("Холодильник", "Cold room"),
    "morgue_office": ("Кабинет патологоанатома", "Pathologist's office"),
    "morgue_store": ("Склад", "Storeroom"),
    "morgue_receiving": ("Приёмная морга", "Receiving room"),
    "lift_bottom": ("Кабина лифта", "Lift cabin"),
    "lift_pit": ("Приямок лифта", "Lift pit"),
    "freight_tunnel": ("Грузовой тоннель", "Freight tunnel"),
    "boiler_room": ("Котельная", "Boiler room"),
    # The way out.
    "tunnel_west": ("Тоннель к воротам", "Tunnel to the gate"),
    "freight_gate": ("Грузовые ворота", "Freight gate"),
}
# The widest a name may be, in pixels of the game's font (estimated: NAME_GLYPHS): the column of the team's panel is at
# most 210 wide (HudLayout.COLUMN_MAX), 188 of it for text; past that the name is cut with «…».
NAME_WIDTH = 180
NAME_GLYPHS = {" ": 4, "i": 2, "!": 2, ".": 2, ",": 2, ":": 2, ";": 2, "'": 2, "|": 2, "·": 2, "l": 3, "I": 4, "t": 4,
               "f": 5, "k": 5, "(": 5, ")": 5, "№": 8, "—": 8}
NAME_WIDE = set("ЖШЩЫЮжшщыю")


def name_width(text: str) -> int:
    """How wide a line is in the game's font, roughly (6 a letter; NAME_GLYPHS the narrower and wider ones)."""
    return sum(NAME_GLYPHS.get(char, 7 if char in NAME_WIDE else 6) for char in text)

class WhiteHospital(WhiteBlock):
    """The plan of the hospital. Coordinates are x (west to east) and z (north to south); a level is its base y."""

    def __init__(self) -> None:
        super().__init__()
        m = MapPlan("polnoch:white_hospital", SX, SY, SZ)
        m.floors = [("basement", B0), ("ground", G1), ("upper", G2), ("top", G3)]
        m.height = H
        m.minimum = {"rooms": 85, "hiding_spots": 280, "floors": 4, "vent_holes": 6, "containers": 120, "tripwire_places": 70,
                     "search_points": 280}
        m.zoned = True
        m.checks = [check_zones]
        self.m = m
        self.section_lamps = {floor: 0 for floor in SECTION.values()}
        self.hung: dict[str, int] = {}
        # Stage 24: what each room is (a place of the catalogue in docs/BIBLE.md) and which department it belongs to.
        self.places: dict[str, str] = {}
        self.departments: dict[str, str] = {}

    # --- The block of v0.2.0, one level up ----------------------------------------------------------------------------

    def paste_block(self) -> None:
        old = WhiteBlock()
        plan = old.build()
        m = self.m
        for (x, y, z), state in plan.cells.items():
            m.cells[(x, y + DY, z)] = state
        m.spawns = [[x, y + DY, z, yaw] for x, y, z, yaw in plan.spawns]
        for name, entry in plan.objects.items():
            x, y, z = entry["pos"]
            moved = dict(entry, pos=[x, y + DY, z])
            if name.startswith("lamp"):
                floor = "g" if y < map_white_block.G2 or x <= 20 and 18 <= z <= 48 else "u"
                name = self.section_name(floor)
                moved["id"] = name
            m.objects[name] = moved
        for group, slots in plan.slots.items():
            m.slots[group] = [[x, y + DY, z] for x, y, z in slots]
        for name, box in plan.zones.items():
            if name == "exit":
                # The vestibule of the block is not the way out any more: the freight tunnel is.
                continue
            m.zones[name] = [box[0], box[1] + DY, box[2], box[3], box[4] + DY, box[5]]
        for name, points in plan.routes.items():
            m.routes[name] = [[x, y + DY, z] for x, y, z in points]
        m.search_points = [[x, y + DY, z] for x, y, z in plan.search_points]
        for name, box in plan.forbidden.items():
            m.forbidden[name] = [box[0], box[1] + DY, box[2], box[3], box[4] + DY, box[5]]
        m.tripwires = [[[x, y + DY, z] for x, y, z in line] for line in plan.tripwires]
        m.rooms = {name: (base + DY, x1, z1, x2, z2) for name, (base, x1, z1, x2, z2) in plan.rooms.items()}
        m.powered = {(x, y + DY, z) for x, y, z in plan.powered}
        m.vents = [(x, y + DY, z) for x, y, z in plan.vents]
        self.names = dict(old.names)
        self.keep_free = {(x, y + DY, z) for x, y, z in old.keep_free}
        self.niches = old.niches

    def section_name(self, floor: str) -> str:
        self.section_lamps[floor] += 1
        return f"lamp_{floor}_{self.section_lamps[floor]}"

    def lamp(self, x: int, base: int, z: int, y: int | None = None, bright: bool = False) -> None:
        """A ceiling lamp of the power section of its level (objects lamp_g_*, lamp_u_*, lamp_t_*)."""
        pos = (x, base + H if y is None else y, z)
        if self.m.get(*pos) != AIR:
            raise ValueError(f"a lamp at {pos} lands on {self.m.get(*pos)}")
        self.m.object(self.section_name(SECTION[base]), *pos, bulb("" if bright else "exposed_", False))
        self.m.powered.add(pos)

    def piece(self, base: int, x: int, z: int, code: str, facing: str, room: str) -> None:
        """
        The furniture of the block and of stage 15 (g a gurney, i an IV stand), and of stage 24: p a tub with a dead
        plant (a drum, the pot on it), Y a tall one (two drums), s a drift of snow.
        """
        m = self.m
        if code in "gipYs":
            if m.get(x, base + 1, z) != AIR:
                raise ValueError(f"{room}: '{code}' at {x} {z} lands on {m.get(x, base + 1, z)}")
            if (x, base, z) in self.keep_free and code != "s":
                raise ValueError(f"{room}: '{code}' at {x} {z} stands in a doorway")
            if code in "gi":
                m.set(x, base + 1, z, (GURNEY if code == "g" else IV_STAND).format(facing=facing))
            elif code == "s":
                m.set(x, base + 1, z, SNOW)
            else:
                tall = 2 if code == "Y" else 1
                m.fill(x, base + 1, z, x, base + tall, z, BARREL)
                m.set(x, base + tall + 1, z, DEAD_PLANT)
            return
        super().piece(base, x, z, code, facing, room)

    def place(self, x: int, y: int, z: int, state: str) -> None:
        if self.m.get(x, y, z) != AIR or (x, y - 1, z) in self.keep_free:
            raise ValueError(f"{state} at {x} {y} {z} lands on {self.m.get(x, y, z)} or in a doorway")
        self.m.set(x, y, z, state)

    def relock(self, x: int, y: int, z: int, lock: str, name: str | None = None) -> None:
        """Gives the door at (x, y, z) of the block another lock (both halves) and a name."""
        m = self.m
        for dy in (0, 1):
            namespace, path, props = split(m.get(x, y + dy, z))
            if path != "door":
                raise ValueError(f"no door at {x} {y + dy} {z}")
            props = dict(props, lock=lock)
            m.set(x, y + dy, z, f"{namespace}:{path}[" + ",".join(f"{key}={value}" for key, value in props.items()) + "]")
        if name:
            m.objects[name] = {"id": name, "pos": [x, y, z]}

    def breaker(self, name: str, x: int, y: int, z: int, facing: str) -> None:
        """A breaker: a lever on a wall (its block is behind it, opposite `facing`)."""
        fx, fz = DIRS[facing]
        if kind(self.m.get(x - fx, y, z - fz)) != "full":
            raise ValueError(f"{name}: no wall behind {x} {y} {z}")
        self.m.object(name, x, y, z, f"minecraft:lever[face=wall,facing={facing},powered=true]", "trial.polnoch.white_hospital.object.breaker")

    # --- Stage 24: taking parts of the old block away ---------------------------------------------------------------------

    def wipe(self, base: int, x1: int, z1: int, x2: int, z2: int, band: str) -> list[str]:
        """
        Turns the box of a level (floor block `base` and the four blocks of air above it) back into solid wall, and takes
        away everything the old plan put there: rooms, doors, furniture, lamps, points, slots, tripwires, ducts. Returns the
        names of the patrol routes it cut (they are made anew).
        """
        m = self.m
        top = base + H

        def inside(x: int, y: int, z: int) -> bool:
            return x1 <= x <= x2 and z1 <= z <= z2 and base <= y <= top

        for x in range(x1, x2 + 1):
            for z in range(z1, z2 + 1):
                m.set(x, base, z, SLAB)
                m.set(x, base + 1, z, band)
                for y in range(base + 2, top + 1):
                    m.set(x, y, z, WALL_HIGH)
        for name in [name for name, entry in m.objects.items() if inside(*entry["pos"])]:
            del m.objects[name]
        m.powered = {pos for pos in m.powered if not inside(*pos)}
        for group in list(m.slots):
            m.slots[group] = [slot for slot in m.slots[group] if not inside(*slot)]
            if not m.slots[group]:
                del m.slots[group]
        m.search_points = [point for point in m.search_points if not inside(*point)]
        m.tripwires = [line for line in m.tripwires if not any(inside(*cell) for cell in line)]
        cut = [name for name, points in m.routes.items() if any(inside(*point) for point in points)]
        for name in cut:
            del m.routes[name]
        for name in [name for name, box in m.forbidden.items() if box[0] <= x2 and box[3] >= x1 and box[2] <= z2 and box[5] >= z1
                     and base <= box[1] <= top]:
            del m.forbidden[name]
        m.vents = [vent for vent in m.vents if not inside(*vent)]
        for name in [name for name, box in m.zones.items() if box[0] <= x2 and box[3] >= x1 and box[2] <= z2 and box[5] >= z1
                     and base < box[1] <= top and box[4] <= top]:
            del m.zones[name]
            room = name[len("room_"):] if name.startswith("room_") else None
            if room in m.rooms:
                del m.rooms[room]
                self.names.pop(room, None)
        self.keep_free = {cell for cell in self.keep_free if not inside(*cell)}
        m.undressed = {cell for cell in m.undressed if not inside(*cell)}
        return cut

    def wall_cell(self, base: int, x: int, z: int, band: str) -> None:
        """One cell of a level made solid wall again (where a door or an arch was)."""
        m = self.m
        m.set(x, base, z, SLAB)
        m.set(x, base + 1, z, band)
        for y in range(base + 2, base + H + 1):
            m.set(x, y, z, WALL_HIGH)

    def through_door(self, base: int, x: int, z: int, facing: str, band: str, lock: str = "none", name: str | None = None) -> None:
        """A door across an open run (a passage, a gallery): the cell becomes wall, then a door."""
        self.wall_cell(base, x, z, band)
        self.m.set(x, base, z, CORRIDOR)
        self.door(base, x, z, facing, lock, name=name)

    def bars(self, base: int, x1: int, z1: int, x2: int, z2: int, height: int = 2) -> None:
        """A railing two blocks high on a level: nobody climbs over it, everybody sees through it."""
        state = BARS_X if x1 != x2 else BARS_Z
        if x1 == x2 and z1 == z2:
            state = BARS_X
        self.m.fill(x1, base + 1, z1, x2, base + height, z2, state)

    def column(self, x: int, z: int, low: int, high: int, band: str) -> None:
        """A column from the floor of level `low` up to the ceiling of level `high` (the floor slabs on the way stay)."""
        m = self.m
        m.set(x, low + 1, z, band)
        m.fill(x, low + 2, z, x, high + H, z, COLUMN)

    def curtains(self, room: str, cloth: str, *lines: tuple[int, int, int, int]) -> None:
        """
        v0.6.5 (stage 24, «занавеси и простыни, режущие обзор»): curtains (`cloth` "curtain": a ward's, on a rail) or sheets
        ("sheet": the laundry's, on a line) two blocks high along lines (x1, z1, x2, z2) of the room's floor — a line runs
        along x or along z, the cloth along it. Bodies go through them, eyes do not (dev.polnoch.prop.CurtainBlock): a
        bed behind its curtain, a stall behind its shower curtain, a row of sheets in the laundry is a screen to hide
        behind, not a wall. Every cell must be free, and none in front of a door.
        """
        m = self.m
        base, rx1, rz1, rx2, rz2 = m.rooms[room]
        for x1, z1, x2, z2 in lines:
            if x1 != x2 and z1 != z2:
                raise ValueError(f"{room}: a line of curtains runs along x or along z: {x1, z1, x2, z2}")
            axis = "x" if z1 == z2 else "z"
            for x in range(min(x1, x2), max(x1, x2) + 1):
                for z in range(min(z1, z2), max(z1, z2) + 1):
                    if not (rx1 <= x <= rx2 and rz1 <= z <= rz2):
                        raise ValueError(f"{room}: a curtain at {x} {z} is outside the room")
                    if m.get(x, base + 1, z) != AIR or m.get(x, base + 2, z) != AIR:
                        raise ValueError(f"{room}: a curtain at {x} {z} lands on {m.get(x, base + 1, z)}")
                    if (x, base, z) in self.keep_free:
                        raise ValueError(f"{room}: a curtain at {x} {z} hangs in a doorway")
                    for half, dy in (("lower", 1), ("upper", 2)):
                        m.set(x, base + dy, z, f"polnoch:curtain[axis={axis},cloth={cloth},half={half},parted=false]")

    def catalogue(self, room: str, place: str, department: str) -> None:
        """Stage 24: the room is a place of the catalogue (BIBLE, «Нормы карты») in a department."""
        self.places[room] = place
        self.departments[room] = department

    def refresh_doors(self) -> None:
        """The cells in front of and behind every door stay free (after the wiping, for the doors that stayed)."""
        m = self.m
        for (x, y, z), state in m.cells.items():
            namespace, path, props = split(state)
            if namespace == "polnoch" and path == "door" and props.get("half") == "lower":
                fx, fz = DIRS[props["facing"]]
                for side in (1, -1):
                    if m.get(x + fx * side, y, z + fz * side) == AIR or kind(m.get(x + fx * side, y, z + fz * side)) == "none":
                        self.keep_free.add((x + fx * side, y - 1, z + fz * side))

    # --- Zone A: the reception hall, the grand stair, the X-ray room ---------------------------------------------------

    def remake_admission(self) -> None:
        m = self.m
        g, u = G1, G2
        # Stairwell A goes: the grand stair of the hall leads up to its mezzanine instead. Below, the X-ray room behind a
        # heavy door; above, the darkroom of the X-ray department.
        self.wipe(g, 26, 54, 34, 66, PAINT_A)
        self.wipe(u, 26, 54, 34, 66, PAINT_C)
        self.room("xray", g, 26, 54, 34, 66, "Рентген-кабинет", "X-ray room", TILE)
        self.catalogue("xray", "xray", "a")
        self.room("darkroom", u, 26, 54, 34, 66, "Проявочная", "Darkroom", ROOM)
        self.catalogue("darkroom", "darkroom", "c")
        # The old short cut (bolted from the corridor of zone C onto stairwell A) is a plain door into the darkroom.
        del m.objects["door_shortcut_a"]
        self.relock(30, u + 1, 53, "none")
        # The X-ray room: the table under the tube, the control booth behind a screen of lead glass (a partition), the
        # lead aprons on their hooks (lockers), cassettes on the shelves.
        self.furnish("xray",
                     north="26:L 27:L 32:H 33:H 34:L",
                     south="26:I 28:K 29:K 30:D 31:D 33:I 34:n",
                     west="57:H 60:H 63:S",
                     east="57:I 59:M 62:I",
                     inside=((29, 58, "Q"), (30, 58, "Q"), (28, 61, "WWWW"), (30, 60, "U"), (32, 57, "f")),
                     points=((30, 56), (27, 59), (33, 60), (30, 64)),
                     lamps=[(30, 58)])
        # The fuse slot of the equipment of the X-ray room: an extra place for a fuse, in admission.
        self.furnish("darkroom",
                     north="26:K 28:K 32:K 34:L",
                     south="26:H 28:H 31:I 33:H 34:n",
                     west="57:K 61:K",
                     east="58:H 62:S",
                     inside=((29, 59, "KKKK"), (29, 62, "~"), (32, 63, "x")),
                     points=((30, 56), (27, 60), (33, 61), (30, 64)),
                     lamps=[])
        # The red safelight of the darkroom, always on and barely there.
        m.set(30, u + H, 60, lamp_state("alarm", "faint", True))

        # The gallery of the hall becomes its mezzanine, zone A: the grand stair climbs to it along the north wall of the
        # hall. The arch from the corridor of zone C is walled up; a bolted door there is the short cut back (picked from
        # the corridor's side).
        self.wipe_gallery()
        for z in range(31, 36):
            self.wall_cell(u, 25, z, PAINT_C)
        m.set(25, u, 33, CORRIDOR)
        self.door(u, 25, 33, "east", "bolted", name="door_shortcut_a")
        self.grand_stair()
        # The north patrol of zone A goes into the hall by the door west of the stair.
        self.m.routes["a_north"] = [[x, g + 1, z] for x, z in ((40, 33), (40, 27), (40, 21), (40, 15), (22, 15), (15, 11), (15, 7), (15, 15),
                                                              (7, 15), (7, 20), (14, 24), (15, 33), (14, 24), (7, 20), (7, 15), (30, 15),
                                                              (30, 21), (30, 27), (30, 33))]

    def wipe_gallery(self) -> None:
        """The gallery of the block over the hall (zone C) goes; its floor and the railing are made anew below."""
        m = self.m
        u = G2
        name = "gallery"
        del m.zones[f"room_{name}"]
        del m.rooms[name]
        self.names.pop(name, None)
        for x in range(21, 25):
            for z in range(18, 53):
                for y in range(u + 1, u + H + 1):
                    m.set(x, y, z, AIR)
        for x in range(21, 25):
            for z in range(49, 53):
                self.wall_cell(u, x, z, PAINT_A)
        for name in [name for name, entry in m.objects.items() if 19 <= entry["pos"][0] <= 24 and entry["pos"][1] > u and 18 <= entry["pos"][2] <= 52]:
            del m.objects[name]
        m.powered = {pos for pos in m.powered if not (19 <= pos[0] <= 24 and pos[1] > u and 18 <= pos[2] <= 52)}
        m.search_points = [p for p in m.search_points if not (19 <= p[0] <= 24 and p[1] > u and 18 <= p[2] <= 52)]
        m.tripwires = [line for line in m.tripwires if not any(19 <= c[0] <= 24 and c[1] > u and 18 <= c[2] <= 52 for c in line)]

    def grand_stair(self) -> None:
        """
        «Парадная лестница»: ten half steps three blocks wide along the north wall of the hall (x 9..18, z 18..20), up to a
        landing (x 19..21) and the mezzanine along the east side of the hall (x 22..24). A balustrade of bars keeps
        everybody on the steps once they are higher than a step and a half.
        """
        m = self.m
        g, u = G1, G2
        # What stood in the north strip of the hall goes (the benches, the lockers at the wall, a lamp).
        self.clear(6, g + 1, 18, 24, u + H, 21)
        # The door from the north corridor came out where the stair climbs: it moves west of the stair.
        self.wall_cell(g, 15, 17, PAINT_A)
        self.door(g, 7, 17, "south")
        for k in range(10):
            x = 9 + k
            top = 0.5 * (k + 1)
            whole = int(top)
            for z in range(18, 21):
                if whole >= 1:
                    m.fill(x, g + 1, z, x, g + whole, z, STEP)
                if top > whole:
                    m.set(x, g + whole + 1, z, STEP_SLAB)
        # The landing and the mezzanine: the floor of the upper level over the east side of the hall.
        m.fill(19, u, 18, 21, u, 20, SLAB)
        m.fill(19, u, 18, 21, u, 20, CORRIDOR)
        m.fill(22, u, 18, 24, u, 48, CORRIDOR)
        # The balustrade of the stair, and the railing of the landing and of the mezzanine.
        for x in range(12, 19):
            m.fill(x, g + 1, 21, x, u + 2, 21, BARS_X)
        self.bars(u, 19, 21, 21, 21)
        self.bars(u, 21, 22, 21, 48)
        self.room_box("mezzanine", u, 19, 18, 24, 48, "Антресоль приёмного покоя", "Mezzanine of the reception hall")
        self.catalogue("mezzanine", "mezzanine", "a")
        self.catalogue("reception", "reception", "a")
        self.furnish("mezzanine",
                     east="22:b 24:b 26:L 30:C 38:b 40:b 44:L 46:N",
                     inside=((23, 34, "f"),),
                     points=((20, 19), (23, 24), (23, 33), (23, 44)),
                     lamps=[(23, 28), (23, 40)])
        # Under the landing: a nook to crouch in, dark.
        self.niches += 1
        m.zone(f"niche_{self.niches}", 20, g + 1, 18, 20, g + 2, 18)
        m.fill(19, g + 1, 18, 19, g + 2, 18, BARREL)
        m.fill(21, g + 1, 18, 21, g + 2, 18, BARREL)
        m.fill(20, g + 3, 18, 20, g + 4, 18, WALL_HIGH)
        # The hall again where the stair took its north side: the benches of those who wait, facing the counters.
        for x in (6, 7, 8):
            self.points(g, (x, 19))
        self.points(g, (22, 20), (15, 23))

    def clear(self, x1: int, y1: int, z1: int, x2: int, y2: int, z2: int) -> None:
        """Empties a box of air: its blocks, lamps, points, slots and tripwires go (the rooms and their walls stay)."""
        m = self.m

        def inside(x: int, y: int, z: int) -> bool:
            return x1 <= x <= x2 and y1 <= y <= y2 and z1 <= z <= z2

        m.fill(x1, y1, z1, x2, y2, z2, AIR)
        for name in [name for name, entry in m.objects.items() if inside(*entry["pos"])]:
            del m.objects[name]
        m.powered = {pos for pos in m.powered if not inside(*pos)}
        m.search_points = [point for point in m.search_points if not inside(*point)]
        for group in list(m.slots):
            m.slots[group] = [slot for slot in m.slots[group] if not inside(*slot)]
        m.tripwires = [line for line in m.tripwires if not any(inside(*cell) for cell in line)]
        self.keep_free = {cell for cell in self.keep_free if not inside(cell[0], cell[1] + 1, cell[2])}

    def room_box(self, name: str, base: int, x1: int, z1: int, x2: int, z2: int, ru: str, en: str) -> None:
        """A room of the plan whose cells are made by hand (a mezzanine, a gallery): only its zone and its name."""
        self.m.zone(f"room_{name}", x1, base + 1, z1, x2, base + H, z2)
        self.m.rooms[name] = (base, x1, z1, x2, z2)
        self.names[name] = (ru, en)

    # --- Zone B: the wards round the courtyard ---------------------------------------------------------------------------

    def rebuild_wards(self) -> None:
        m = self.m
        g = G1
        self.wipe(g, 46, 0, 91, 67, PAINT_B)

        # The service passage behind the wards: one block wide, doors across it, two niches off it.
        self.room("service_passage", g, 46, 2, 90, 2, "Служебный ход", "Service passage", "zone:floor_concrete")
        self.catalogue("service_passage", "service_passage", "b")
        for x in (63, 83):
            self.through_door(g, x, 2, "east", PAINT_B)
        for x in (52, 74):
            m.fill(x, g + 1, 1, x, g + 2, 1, AIR)
            self.niches += 1
            m.zone(f"niche_{self.niches}", x, g + 1, 1, x, g + 2, 1)

        # The row of wards: the doctors' room, three wards of eight beds (the middle one is the ward of the round), the
        # padded room and the isolation ward.
        self.room("doctors", g, 46, 4, 52, 16, "Ординаторская", "Doctors' room", WOOD)
        self.room("ward_1", g, 54, 4, 62, 16, "Палата № 1", "Ward 1", WOOD)
        self.room("ward", g, 64, 4, 72, 16, "Палата № 2", "Ward 2", WOOD)
        self.room("ward_3", g, 74, 4, 82, 16, "Палата № 3", "Ward 3", WOOD)
        self.room("padded", g, 84, 4, 90, 9, "Палата с мягкими стенами", "Padded room", ROOM)
        self.room("isolation", g, 84, 11, 90, 16, "Изолятор", "Isolation ward", TILE)
        self.catalogue("doctors", "doctors", "b")
        for name in ("ward_1", "ward", "ward_3"):
            self.catalogue(name, "ward", "b")
        self.catalogue("padded", "padded_room", "b")
        self.catalogue("isolation", "isolation", "b")

        # The colonnade round the courtyard: the ward gallery (north), the west and east arcades, the south arcade; the
        # winter garden two floors high at the gate; the courtyard open to the sky.
        self.room("ward_gallery", g, 46, 18, 90, 21, "Палатная галерея", "Ward gallery", CORRIDOR)
        self.room("arcade_west", g, 54, 22, 57, 40, "Западная галерея двора", "West cloister", CORRIDOR)
        self.room("arcade_east", g, 81, 22, 84, 40, "Восточная галерея двора", "East cloister", CORRIDOR)
        self.room("arcade_south", g, 46, 41, 90, 44, "Южная галерея двора", "South cloister", CORRIDOR)
        self.catalogue("ward_gallery", "ward_corridor", "b")
        for name in ("arcade_west", "arcade_east", "arcade_south"):
            self.catalogue(name, "cloister", "b")
        self.room("winter_garden", g, *ATRIUM[:2], *ATRIUM[2:], "Зимний сад", "Winter garden", "zone:floor_tile")
        m.zones["room_winter_garden"][4] = G2 + H
        self.catalogue("winter_garden", "atrium", "b")
        self.room("courtyard", g, *COURTYARD[:2], *COURTYARD[2:], "Внутренний двор", "Courtyard", "zone:floor_concrete")
        m.zones["room_courtyard"][4] = G2 + H
        self.catalogue("courtyard", "courtyard", "b")
        # The columns of the colonnade, every four blocks along the courtyard and the garden.
        for x in range(58, 81, 4):
            self.column(x, 21, g, g, PAINT_B)
            self.column(x, 41, g, g, PAINT_B)
        for z in range(25, 40, 4):
            self.column(57, z, g, g, PAINT_B)
            self.column(81, z, g, g, PAINT_B)
        for z in GARDEN_COLUMNS:
            self.column(53, z, g, g, PAINT_B)
        # Fire doors across the ward gallery and the south cloister: what one sees along them ends at a door.
        for x in (63, 73):
            for z in range(18, 21):
                self.wall_cell(g, x, z, PAINT_B)
            self.door(g, x, 19, "east", hinge="left")
        for x in (63, 73):
            for z in range(42, 45):
                self.wall_cell(g, x, z, PAINT_B)
            self.door(g, x, 43, "east", hinge="left")

        # The doors of the row of wards: one onto the service passage, one onto the ward gallery.
        for x in (49, 58, 68, 78):
            self.door(g, x, 3, "north")
            self.door(g, x, 17, "south")
        self.door(g, 87, 3, "north")
        self.door(g, 87, 17, "south", "boarded", name="door_isolation")

        # East of the courtyard: the treatment room and the nurses' room, between the east cloister and the corridor.
        self.room("procedure", g, 86, 23, 90, 28, "Процедурная", "Treatment room", TILE)
        self.room("nurses", g, 86, 30, 90, 39, "Сестринская", "Nurses' room", WOOD)
        self.catalogue("procedure", "procedure", "b")
        self.catalogue("nurses", "nurses", "b")
        for z, facing in ((25, "east"), (35, "east")):
            self.door(g, 85, z, facing)
            self.door(g, 91, z, facing)

        # South: the food block, the showers, the laundry, the day room (a quiet room), the pantry.
        self.room("canteen", g, 46, 46, 61, 56, "Столовая", "Canteen", ROOM)
        self.room("kitchen", g, 63, 46, 75, 56, "Пищеблок", "Kitchen", TILE)
        self.room("showers_b", g, 77, 46, 90, 56, "Душевые стационара", "Ward showers", TILE)
        self.room("lounge", g, 46, 58, 56, 66, "Комната отдыха", "Day room", WOOD)
        self.room("pantry", g, 58, 58, 66, 66, "Кладовая пищеблока", "Pantry", "zone:floor_concrete")
        self.room("laundry", g, 68, 58, 90, 66, "Прачечная", "Laundry", TILE)
        self.catalogue("canteen", "canteen", "b")
        self.catalogue("kitchen", "food_block", "b")
        self.catalogue("showers_b", "showers", "b")
        self.catalogue("lounge", "quiet_room", "b")
        self.catalogue("pantry", "store", "b")
        self.catalogue("laundry", "laundry", "b")
        for x, z, facing in ((53, 45, "south"), (69, 45, "south"), (83, 45, "south"), (62, 51, "east"), (52, 57, "south"),
                             (63, 57, "south"), (57, 62, "east"), (67, 62, "east"), (83, 57, "south"), (91, 51, "east"), (91, 60, "east")):
            self.door(g, x, z, facing)
        # The ends of the ward gallery and the south cloister open onto the east corridor of the block.
        self.door(g, 91, 19, "east")
        self.door(g, 91, 43, "east")
        # The east corridor: its west side lost the rooms of v0.2.0; a passage of the service door to the supply room.
        self.clear(92, g + 1, 2, 92, g + 2, 2)
        self.door(g, 91, 2, "east")

        self.duct("duct_b_south", g, 50, 67, 74, 67, [(50, 67), (60, 67), (74, 67)])
        self.furnish_wards()

    def furnish_wards(self) -> None:
        m = self.m
        g = G1
        beds = "6:B 7:N 8:B 11:B 12:N 13:B"
        for name, x1 in (("ward_1", 54), ("ward", 64), ("ward_3", 74)):
            x2 = x1 + 8
            # v0.6.5: each pair of beds behind its curtain, a step from the beds (an IV stand at the head of a bed inside).
            self.furnish(name,
                         north=f"{x1}:L {x1 + 2}:U {x2 - 2}:U {x2}:M",
                         south=f"{x1}:L {x1 + 2}:S {x2 - 2}:i {x2}:L",
                         west=beds,
                         east=beds,
                         inside=((x1 + 1, 5, "i"), (x2 - 1, 10, "i"), (x1 + 4, 10, "T")),
                         points=((x1 + 4, 6), (x1 + 4, 14), (x1 + 2, 10), (x1 + 5, 8)),
                         lamps=[(x1 + 4, 7), (x1 + 4, 13)])
            self.curtains(name, "curtain", (x1 + 2, 5, x1 + 2, 9), (x1 + 2, 11, x1 + 2, 14), (x2 - 2, 5, x2 - 2, 9), (x2 - 2, 11, x2 - 2, 14))
        # One keycard slot in each ward: the card fell from somebody's pocket by a bed.
        for x1 in (54, 64, 74):
            m.set(x1 + 6, g + 1, 10, "zone:desk")
            m.slot("keycard", x1 + 6, g + 2, 10)
        self.furnish("doctors",
                     north="46:H 48:H 50:L 52:L",
                     south="46:L 48:N 51:D 52:D",
                     west="6:D 8:D 11:B 13:N",
                     east="6:k 9:I 13:L",
                     inside=((48, 10, "22"), (48, 11, "TT")),
                     points=((49, 6), (49, 14), (50, 10)),
                     lamps=[(49, 9)])
        self.furnish("padded",
                     south="84:C",
                     east="5:B 8:N",
                     points=((87, 6),),
                     lamps=[])
        self.furnish("isolation",
                     north="84:B 86:N 88:X 89:I 90:n",
                     south="84:U 90:C",
                     west="13:B",
                     east="13:M",
                     inside=((87, 13, "x"), (86, 14, "~")),
                     points=((87, 12), (89, 13)),
                     lamps=[])
        self.furnish("service_passage", points=((47, 2), (57, 2), (68, 2), (78, 2), (89, 2)), lamps=[])
        self.furnish("ward_gallery",
                     north="47:b 51:L 56:b 61:C 66:b 71:L 76:b 81:C 85:b 90:L",
                     inside=((60, 20, "g", "south"), (79, 20, "g", "south")),
                     points=((48, 19), (58, 19), (68, 19), (78, 19), (88, 19), (55, 21), (86, 20)),
                     lamps=[(50, 19), (60, 19), (70, 19), (80, 19), (88, 19)])
        self.furnish("arcade_west",
                     west="27:b 33:b",
                     points=((55, 24), (55, 31), (55, 38)),
                     lamps=[(55, 27), (55, 35)])
        self.furnish("arcade_east",
                     east="24:L 30:b 37:C",
                     points=((83, 24), (83, 31), (83, 38)),
                     lamps=[(83, 27), (83, 35)])
        self.furnish("arcade_south",
                     south="48:b 55:L 60:b 66:C 71:b 78:L 86:b",
                     inside=((59, 42, "g", "north"), (80, 42, "g", "north")),
                     points=((48, 43), (58, 43), (68, 43), (78, 43), (88, 43), (56, 41)),
                     lamps=[(50, 43), (60, 43), (70, 43), (80, 43), (88, 43)])
        # The winter garden: tubs of dead palms and ficus in rows, benches between them, the dry fountain in the middle.
        self.furnish("winter_garden",
                     north="",
                     west="23:Y 26:p 29:b 31:b 36:b 38:p",
                     inside=((48, 24, "pbp"), (48, 28, "Y.Y"), (49, 31, "c"), (48, 36, "Y.p"), (48, 39, "pbp"), (51, 24, "Y"), (51, 39, "Y")),
                     points=((47, 33), (50, 26), (50, 37), (52, 31)),
                     lamps=[])
        for z in (26, 37):
            self.lamp(50, G1, z, y=G2 + H)
        # The courtyard under snow: the snow everywhere, deeper by the walls; the dead tree of the courtyard in its bed of
        # tubs, benches round it, a lamp post that does not light.
        for x in range(COURTYARD[0], COURTYARD[2] + 1):
            for z in range(COURTYARD[1], COURTYARD[3] + 1):
                if m.get(x, g + 1, z) == AIR:
                    m.set(x, g + 1, z, SNOW)
        for x in range(68, 71):
            for z in range(30, 33):
                m.set(x, g + 1, z, BARREL)
        m.set(69, g + 2, 31, BARREL)
        m.set(69, g + 3, 31, DEAD_PLANT)
        for x, z in ((68, 30), (70, 30), (68, 32), (70, 32)):
            m.set(x, g + 2, z, DEAD_PLANT)
        for x, z in ((63, 27), (75, 27), (63, 35), (75, 35)):
            m.set(x, g + 1, z, "zone:bench")
        m.fill(62, g + 1, 38, 62, g + 3, 38, "zone:post")
        self.points(g, (60, 24), (78, 24), (60, 38), (78, 38), (66, 31), (72, 31))
        self.furnish("procedure",
                     north="86:M 88:I 90:K",
                     south="86:L 88:S 90:N",
                     east="24:K 26:K",
                     inside=((88, 25, "Q"),),
                     points=((87, 23), (88, 27)),
                     lamps=[(88, 25)])
        self.furnish("nurses",
                     north="86:M 87:N 90:H",
                     south="86:L 88:S 90:L",
                     west="32:D 37:B",
                     east="31:k 33:D 37:H",
                     inside=((88, 34, "TT"),),
                     points=((88, 31), (88, 38)),
                     lamps=[(88, 35)])
        m.object("duty_log", 89, g + 1, 36, LECTERN.format(facing="west"), "trial.polnoch.white_hospital.object.duty_log")
        self.furnish("canteen",
                     north="47:L 50:C 58:S 61:L",
                     south="46:K 48:K 50:K 55:N 58:K 60:K",
                     west="48:b 50:b 53:b",
                     east="48:b 53:b",
                     inside=((49, 49, "TT.TT"), (49, 50, "bb.bb"), (56, 49, "TT"), (56, 50, "bb"), (49, 53, "TT.TT"), (49, 54, "bb.bb"),
                             (56, 53, "k"), (57, 54, "x")),
                     points=((47, 47), (53, 51), (60, 47), (60, 55), (52, 55)),
                     lamps=[(50, 51), (57, 51)])
        self.furnish("kitchen",
                     north="64:KKK 70:K 74:L",
                     south="64:K 66:K 70:S 72:C 75:L",
                     west="48:K 54:K",
                     east="48:K 50:K 52:K 54:I",
                     inside=((66, 50, "KKKKK"), (67, 51, "c"), (70, 51, "c"), (66, 53, "~"), (72, 49, "x")),
                     points=((64, 47), (69, 49), (74, 52), (65, 55)),
                     lamps=[(68, 48), (68, 54)])
        self.furnish("showers_b",
                     north="77:W 79:W 81:W 85:W 87:W 90:L",
                     south="77:W 79:W 81:W 86:W 89:W 90:n",
                     west="49:~ 53:W",
                     inside=((80, 50, "~"), (85, 52, "~"), (88, 50, "x")),
                     points=((79, 48), (84, 51), (89, 53)),
                     lamps=[])
        # v0.6.5: a curtain in front of every stall.
        self.curtains("showers_b", "curtain", (78, 47, 78, 47), (80, 47, 80, 47), (86, 47, 86, 47), (88, 47, 89, 47),
                      (78, 55, 78, 55), (80, 55, 80, 55), (87, 55, 88, 55))
        self.night_light(84, g + H, 51, sort=NIGHT)
        self.furnish("lounge",
                     north="46:L 50:H 56:L",
                     south="46:B 48:N 51:b 52:b 55:C 56:L",
                     west="60:b 62:b",
                     east="60:H",
                     inside=((49, 61, "2222"), (49, 62, "TTTT"), (49, 63, "2222"), (54, 60, "p")),
                     points=((48, 59), (51, 64), (55, 62)),
                     lamps=[(51, 62)])
        self.furnish("pantry",
                     north="58:HH 61:H 65:HH",
                     south="58:CC 61:J 63:S 66:G",
                     west="60:H 64:H",
                     east="64:k",
                     inside=((60, 61, "HH"), (64, 61, "J")),
                     points=((59, 59), (62, 63), (65, 60)),
                     lamps=[])
        self.night_light(62, g + H, 62, sort=NIGHT)
        # The laundry: the machines by the walls, a sluice of water, and — v0.6.5 — two rows of sheets drying on lines
        # across the room (bodies go through them, eyes do not), with gaps that do not line up.
        self.furnish("laundry",
                     north="68:c 70:c 72:c 74:J 76:G 78:c 80:c 84:J 86:G 88:C 90:L",
                     south="68:CC 72:S 76:J 80:G 84:C 87:S 89:J 90:n",
                     west="61:J",
                     east="62:L",
                     inside=((76, 61, "~"), (82, 62, "~")),
                     points=((69, 62), (75, 59), (81, 64), (87, 61)),
                     lamps=[(74, 62), (85, 62)])
        self.curtains("laundry", "sheet", (70, 60, 77, 60), (79, 60, 86, 60), (71, 63, 74, 63), (76, 63, 81, 63), (83, 63, 87, 63))

    # --- Zone C: surgery round the voids --------------------------------------------------------------------------------

    def rebuild_surgery(self) -> None:
        m = self.m
        u = G2
        self.wipe(u, 46, 0, 91, 67, PAINT_C)
        # The kept corridors of the west part of zone C end at the wall of the wiped part.
        for name, box in (("corridor_c_main", (26, 31, 44, 35)), ("corridor_c_south", (26, 50, 44, 52))):
            if f"room_{name}" in m.zones:
                del m.zones[f"room_{name}"]
                del m.rooms[name]
            self.room_box(name, u, *box[:2], *box[2:], *self.old_name(name))
        for z in range(50, 53):
            self.wall_cell(u, 25, z, PAINT_C)

        for z in list(range(31, 36)) + list(range(50, 53)):
            self.wall_cell(u, 45, z, PAINT_C)

        # The voids: the winter garden (two floors), the courtyard (the open sky above it).
        x1, z1, x2, z2 = ATRIUM
        m.fill(x1, u, z1, x2, u + H, z2, AIR)
        x1, z1, x2, z2 = COURTYARD
        m.fill(x1, u, z1, x2, ROOF, z2, AIR)
        # The roof of the block over the courtyard is gone too: the slab of the top level there.

        # The galleries over the colonnade, railings on the side of the voids.
        self.room_box("gallery_north", u, 46, 18, 90, 21, "Северная галерея над двором", "North gallery over the courtyard")
        self.room_box("gallery_west", u, 54, 22, 57, 40, "Галерея над зимним садом", "Gallery over the winter garden")
        self.room_box("gallery_east", u, 81, 22, 84, 40, "Восточная галерея над двором", "East gallery over the courtyard")
        self.room_box("gallery_south", u, 46, 41, 90, 44, "Южная галерея над двором", "South gallery over the courtyard")
        for name in ("gallery_north", "gallery_west", "gallery_east", "gallery_south"):
            self.catalogue(name, "glazed_gallery", "c")
        for x1, z1, x2, z2 in ((46, 18, 90, 21), (54, 22, 57, 40), (81, 22, 84, 40), (46, 41, 90, 44)):
            m.fill(x1, u, z1, x2, u, z2, CORRIDOR)
            m.fill(x1, u + 1, z1, x2, u + H, z2, AIR)
        self.bars(u, 46, 21, 53, 21)
        self.bars(u, 58, 21, 80, 21)
        self.bars(u, 46, 41, 53, 41)
        self.bars(u, 58, 41, 80, 41)
        self.bars(u, 54, 22, 54, 40)
        self.bars(u, 57, 22, 57, 40)
        self.bars(u, 81, 22, 81, 40)
        # The bridge across the winter garden: from the main corridor of the west part to the west gallery.
        self.room_box("garden_bridge", u, 46, 32, 53, 34, "Мост над зимним садом", "Bridge over the winter garden")
        self.catalogue("garden_bridge", "bridge", "c")
        m.fill(46, u, 32, 53, u, 34, CORRIDOR)
        self.bars(u, 46, 31, 53, 31)
        self.bars(u, 46, 35, 53, 35)
        self.door(u, 45, 33, "east")
        # The columns of the winter garden go on up to its roof.
        for z in GARDEN_COLUMNS:
            m.fill(53, u, z, 53, u + H, z, COLUMN)
        # The bars of the west gallery leave the bridge through.
        for z in range(32, 35):
            for y in (u + 1, u + 2):
                m.set(54, y, z, AIR)
        # Fire doors across the north and south galleries.
        for x in (63, 73):
            for z in range(18, 21):
                self.wall_cell(u, x, z, PAINT_C)
            m.set(x, u, 19, CORRIDOR)
            self.door(u, x, 19, "east")
            for z in range(42, 45):
                self.wall_cell(u, x, z, PAINT_C)
            m.set(x, u, 43, CORRIDOR)
            self.door(u, x, 43, "east")

        # North: the operating suite — scrub room, two operating rooms with the sterilisation room between them, the
        # recovery ward; each opens onto the gallery and onto its neighbours.
        self.room("preop", u, 46, 1, 53, 16, "Предоперационная", "Scrub room", TILE)
        self.room("operating_1", u, 55, 1, 64, 16, "Операционная № 1", "Operating room 1", TILE)
        self.room("sterilization", u, 66, 4, 70, 16, "Стерилизационная", "Sterilisation room", TILE)
        self.room("operating_2", u, 72, 1, 81, 16, "Операционная № 2", "Operating room 2", TILE)
        self.room("recovery", u, 83, 1, 90, 16, "Послеоперационная палата", "Recovery ward", WOOD)
        self.catalogue("preop", "preop", "c")
        self.catalogue("operating_1", "operating", "c")
        self.catalogue("operating_2", "operating", "c")
        self.catalogue("sterilization", "sterilization", "c")
        self.catalogue("recovery", "ward", "c")
        for x in (50, 60, 68, 77, 86):
            self.door(u, x, 17, "south")
        for x, z in ((54, 8), (65, 10), (71, 10), (82, 8)):
            self.door(u, x, z, "east")
        # South: intensive care, the pharmacy store, the dressing room; behind them the staff room, the instrument room,
        # the drug store and the dispatch room.
        self.room("icu", u, 46, 46, 61, 56, "Реанимация", "Intensive care", TILE)
        self.room("pharmacy", u, 63, 46, 75, 56, "Аптечный склад", "Pharmacy store", ROOM)
        self.room("dressing", u, 77, 46, 90, 56, "Перевязочная", "Dressing room", TILE)
        self.room("staff_room", u, 46, 58, 56, 66, "Комната персонала", "Staff room", WOOD)
        self.room("laboratory", u, 58, 58, 66, 66, "Инструментальная", "Instrument room", TILE)
        self.room("drug_store", u, 68, 58, 78, 66, "Склад препаратов", "Drug store", ROOM)
        self.room("dispatch", u, 80, 58, 90, 66, "Диспетчерская", "Dispatch room", WOOD)
        self.catalogue("icu", "icu", "c")
        self.catalogue("pharmacy", "pharmacy_store", "c")
        self.catalogue("dressing", "dressing", "c")
        self.catalogue("staff_room", "staff_room", "c")
        self.catalogue("laboratory", "instrument_room", "c")
        self.catalogue("drug_store", "store", "c")
        self.catalogue("dispatch", "dispatch", "c")
        for x, z, facing in ((53, 45, "south"), (69, 45, "south"), (83, 45, "south"), (51, 57, "south"), (64, 57, "south"), (85, 57, "south"),
                             (67, 62, "east"), (79, 62, "east"), (45, 51, "east"), (91, 60, "east"), (62, 50, "east"), (76, 50, "east")):
            self.door(u, x, z, facing)
        # East of the courtyard: the surgery nurses and the linen of the suite, between the east gallery and the corridor.
        self.room("nurses_upper", u, 86, 23, 90, 30, "Сестринская оперблока", "Surgery nurses' room", WOOD)
        self.room("linen_c", u, 86, 32, 90, 39, "Бельевая оперблока", "Surgery linen room", ROOM)
        self.catalogue("nurses_upper", "nurses", "c")
        self.catalogue("linen_c", "store", "c")
        for z in (26, 36):
            self.door(u, 85, z, "east")
        # (the corridor of the east column has a fire door at z 26)
        for z in (24, 36):
            self.door(u, 91, z, "east")
        # The galleries open onto the corridor of the east column, the archive and the old south corridor.
        self.door(u, 91, 19, "east")
        self.door(u, 91, 43, "east")
        self.door(u, 45, 19, "east")

        m.forbidden["duct_c"] = [45, u + 1, 6, 45, u + 1, 6]
        self.duct("duct_c_south", u, 52, 67, 70, 67, [(52, 67), (61, 67), (70, 67)])
        self.furnish_surgery()

    def old_name(self, room: str) -> tuple[str, str]:
        return {"corridor_c_main": ("Главный коридор оперблока", "Surgery, main corridor"),
                "corridor_c_south": ("Южный коридор оперблока", "Surgery, south corridor")}[room]

    def furnish_surgery(self) -> None:
        m = self.m
        u = G2
        self.furnish("gallery_north",
                     north="47:b 52:L 57:b 62:C 66:b 71:L 76:b 80:C 84:b 89:L",
                     points=((48, 19), (58, 19), (68, 19), (78, 19), (88, 19)),
                     lamps=[(50, 19), (60, 19), (70, 19), (80, 19), (88, 19)])
        self.furnish("gallery_west", points=((55, 25), (55, 38)), lamps=[(56, 28), (56, 37)])
        self.furnish("gallery_east", east="24:L 31:b 38:C", points=((83, 25), (83, 37)), lamps=[(83, 28), (83, 36)])
        self.furnish("gallery_south",
                     south="47:L 52:b 58:C 62:b 66:L 71:b 77:C 81:b 88:L",
                     points=((48, 43), (58, 43), (68, 43), (78, 43), (88, 43)),
                     lamps=[(50, 43), (60, 43), (70, 43), (80, 43), (88, 43)])
        self.furnish("garden_bridge", points=((49, 33),), lamps=[])
        self.furnish("preop",
                     north="46:K 48:K 50:K 52:M",
                     south="46:L 48:b 52:L",
                     west="4:b 7:b 12:L",
                     east="3:K 13:S",
                     inside=((49, 6, "~"), (48, 10, "bbbb"), (50, 13, "x")),
                     points=((47, 3), (50, 8), (52, 14)),
                     lamps=[(50, 5), (50, 12)])
        for name, x1 in (("operating_1", 55), ("operating_2", 72)):
            x2 = x1 + 9
            self.furnish(name,
                         north=f"{x1}:M {x1 + 2}:K {x2 - 2}:K {x2}:I",
                         south=f"{x1}:L {x1 + 2}:K {x2 - 1}:I {x2}:n",
                         west="4:K 12:I",
                         east="4:K 13:K",
                         inside=((x1 + 4, 8, "QQ"), (x1 + 2, 11, "i"), (x2 - 2, 6, "i"), (x1 + 5, 12, "x")),
                         points=((x1 + 2, 4), (x2 - 2, 13), (x1 + 6, 10)),
                         lamps=[(x1 + 4, 7), (x1 + 5, 7)], bright=True)
        self.furnish("sterilization",
                     north="66:K 68:I 70:K",
                     south="66:C 70:L",
                     west="8:K 12:I",
                     east="7:I 13:K",
                     inside=((68, 9, "c"), (68, 13, "~")),
                     points=((68, 6), (68, 15)),
                     lamps=[(68, 11)])
        bays = "3:B 4:N 7:B 9:B 10:N 13:B"
        self.furnish("recovery",
                     north="84:L 86:M 89:L",
                     south="83:L 85:S 89:N",
                     west=bays,
                     east="5:B 6:N 10:B 11:N 14:B",
                     inside=((86, 5, "U"), (86, 10, "U"), (87, 13, "i")),
                     points=((86, 3), (86, 8), (86, 15)),
                     lamps=[(86, 7), (86, 13)])
        # v0.6.5: the beds behind their curtains (not those by the west door).
        self.curtains("recovery", "curtain", (85, 2, 85, 4), (85, 12, 85, 14), (88, 4, 88, 6), (88, 9, 88, 11), (88, 13, 88, 15))
        # The sample case lies on a counter of an operating room, the sterilisation room or the scrub room.
        for x, z in ((57, 1), (74, 1), (66, 4), (48, 1)):
            m.slot("samples", x, u + 2, z)
        icu_beds = "48:B 49:N 53:B 54:N"
        self.furnish("icu",
                     north="46:L 48:M 52:K 56:K 59:M 61:L",
                     south="46:L 48:S 52:N 56:C 61:L",
                     west=icu_beds,
                     east=icu_beds,
                     inside=((49, 49, "U"), (58, 49, "U"), (49, 53, "U"), (58, 53, "U"), (52, 51, "DDDD"), (52, 52, "D"), (55, 52, "D"),
                             (50, 50, "i"), (57, 54, "i")),
                     points=((47, 47), (60, 47), (53, 49), (53, 54), (47, 55), (60, 55)),
                     lamps=[(50, 51), (57, 51)])
        # v0.6.5: every bed of the intensive care behind its curtain.
        self.curtains("icu", "curtain", (48, 47, 48, 49), (48, 52, 48, 54), (59, 47, 59, 49), (59, 52, 59, 54))
        # The pharmacy store: a maze of shelves with narrow aisles, a counter by the door.
        shelves = tuple(entry for z in (48, 51, 54) for entry in ((64, z, "HHHH"), (70, z, "HHHH")))
        self.furnish("pharmacy",
                     north="63:K 65:K 75:L",
                     south="63:S 69:X 75:L",
                     west="49:M 52:M",
                     east="49:H 52:H 54:M",
                     inside=shelves,
                     points=((63, 47), (69, 50), (74, 53), (66, 56)),
                     lamps=[(69, 47), (69, 55)])
        self.furnish("dressing",
                     north="77:M 79:K 81:K 87:K 90:M",
                     south="77:L 79:U 82:B 86:U 90:N",
                     west="49:B 53:K",
                     east="49:B 54:L",
                     inside=((82, 50, "Q"), (86, 50, "Q"), (84, 53, "~")),
                     points=((80, 48), (88, 51), (84, 55)),
                     lamps=[(84, 51)])
        # v0.6.5: the couches by the east wall and the south wall behind curtains.
        self.curtains("dressing", "curtain", (88, 48, 88, 50), (81, 54, 83, 54))
        self.furnish("staff_room",
                     north="46:LL 52:N 54:LL",
                     south="46:B 48:N 50:S 54:C 56:L",
                     west="60:b 62:b",
                     east="60:b 64:H",
                     inside=((48, 61, "TTT"), (48, 62, "bbb"), (53, 63, "11"), (53, 64, "11")),
                     points=((47, 59), (51, 63), (55, 61)),
                     lamps=[(51, 62)])
        self.furnish("laboratory",
                     north="58:K 60:K 62:K 66:L",
                     south="58:I 60:K 62:K 64:S 66:L",
                     west="61:I",
                     east="60:I 64:K",
                     inside=((60, 62, "KKKK"), (62, 63, "c")),
                     points=((59, 59), (64, 61), (60, 65)),
                     lamps=[(62, 61)])
        self.furnish("drug_store",
                     north="68:HH 71:HH 74:HH 77:X 78:H",
                     south="68:CC 71:HH 74:HH 77:H 78:n",
                     west="61:H",
                     east="61:H 64:S",
                     inside=((70, 60, "HHH"), (74, 60, "HH"), (70, 63, "JGJ"), (74, 63, "HH")),
                     points=((69, 59), (73, 62), (77, 65)),
                     lamps=[])
        self.night_light(73, u + H, 62, sort=NIGHT)
        self.furnish("dispatch",
                     north="80:DD 83:D 87:D 89:DD",
                     south="80:L 82:I 84:I 89:I 90:n",
                     west="61:D 63:D",
                     east="59:D 63:S",
                     inside=((84, 61, "TTT"), (85, 63, "N", "north")),
                     points=((82, 59), (87, 61), (85, 65)),
                     lamps=[(85, 62)])
        self.furnish("nurses_upper",
                     north="86:M 88:N 90:L",
                     south="86:D 88:D 90:L",
                     east="27:H",
                     inside=((88, 25, "TT"),),
                     points=((87, 23), (88, 28)),
                     lamps=[(88, 26)])
        self.furnish("linen_c",
                     north="86:HH 89:HH",
                     south="86:CC 88:S 89:H 90:n",
                     east="34:H",
                     inside=((88, 35, "UU"),),
                     points=((87, 33), (88, 38)),
                     lamps=[])
        self.night_light(88, u + H, 36, sort=NIGHT)

    # --- The objects of the scenario in the block ----------------------------------------------------------------------

    def scenario_objects(self) -> None:
        m = self.m
        g, u = G1, G2
        # The switchboard: three fuse boxes on the cabinets of the east wall (the switch of v0.2.0 is gone), each the
        # power of one floor; the breaker of the ground floor beside them.
        del m.objects["fuse_box"]
        del m.objects["switch"]
        for index, z in enumerate((23, 24, 25), start=1):
            m.set(44, g + 1, z, map_white_block.CABINET)
            m.object(f"fuse_box_{index}", 44, g + 2, z, "zone:signal_lamp", f"trial.polnoch.white_hospital.object.fuse_box_{index}")
        self.breaker("breaker_ground", 44, g + 2, 27, "west")
        # The breaker of the upper floor: on the west wall of the closet by stairwell B.
        self.breaker("breaker_upper", 96, u + 2, 22, "east")

        # The head's office is shut: its door opens when the code is pressed on the lock beside it (four buttons and the
        # colour plates above them, on the corridor's side); the code is in the duty log of the nurses' room.
        self.relock(40, u + 1, 36, "sealed", "door_office")
        colours = (("red", "polnoch:code_plate[color=red]"), ("green", "polnoch:code_plate[color=green]"), ("blue", "polnoch:code_plate[color=blue]"),
                   ("yellow", "polnoch:code_plate[color=yellow]"))
        for (colour, plate), x in zip(colours, (37, 38, 42, 43)):
            m.set(x, u + 3, 36, plate)
            m.object(f"office_button_{colour}", x, u + 2, 35, "minecraft:stone_button[face=wall,facing=north,powered=false]",
                     f"trial.polnoch.color.{colour}")
        for x in (39, 41):
            m.slot("office_record", x, u + 2, 42)
        self.catalogue("head_office", "chief_office", "c")
        self.catalogue("archive", "archive", "c")
        self.catalogue("surgeons", "doctors", "c")
        # Notes by the people who worked here (the scenario has them read nothing; they tell the story).
        m.object("note_1", 42, g + 1, 40, LECTERN.format(facing="west"), "trial.polnoch.white_hospital.object.note")
        m.object("note_2", 32, u + 1, 45, LECTERN.format(facing="north"), "trial.polnoch.white_hospital.object.note")

        # Gurneys along the wide corridors, IV stands by the beds (the wards have theirs).
        for x, y, z, facing in ((94, g + 1, 23, "west"), (94, u + 1, 44, "west"), (90, g + 1, 42, "north")):
            self.place(x, y, z, GURNEY.format(facing=facing))

    # --- The wing and the basement --------------------------------------------------------------------------------------

    def wing_shell(self) -> None:
        """The wing as solid walls and slabs on all four levels; rooms are carved out of it."""
        m = self.m
        for base in (B0, G1, G2, G3):
            for z in range(0, WING_Z2 + 1):
                for x in range(WING_X1, WING_X2 + 1):
                    for y, state in ((base, SLAB), (base + 1, WING_BAND[base])):
                        if m.get(x, y, z) == AIR:
                            m.set(x, y, z, state)
                    for y in range(base + 2, base + H + 1):
                        if m.get(x, y, z) == AIR:
                            m.set(x, y, z, WALL_HIGH)
        m.fill(WING_X1, ROOF, 0, WING_X2, ROOF, WING_Z2, SLAB)

    def tunnel_shell(self) -> None:
        """The freight tunnel under the block and the boiler room on it: walls round them, the block's floor is their ceiling."""
        m = self.m
        m.fill(64, B0, 36, WING_X1 - 1, B0, 52, SLAB)
        m.fill(64, B0 + 1, 36, WING_X1 - 1, B0 + 1, 52, WING_BAND[B0])
        m.fill(64, B0 + 2, 36, WING_X1 - 1, B0 + H, 52, WALL_HIGH)

    def level_name(self, base: int) -> tuple[str, str]:
        return LEVEL_NAMES[base]

    # v0.6.4 (stage 24, «разные пожарная и служебная лестницы»): what the two stairwells of the wing are made of. The fire
    # stairs to the morgue: treads of chequered steel that ring under a foot (surface/metal), red railings. The service
    # stairs of the laboratory: cast concrete steps, a concrete parapet instead of the railings, bare concrete walls and
    # pipes on them (tools/dress.py), and the flights the other way round — the gallery of the places found the two alike
    # (0.105 of 0.15) when they were one stair in two places.
    STAIR_KINDS = {
        "plain": (STEP, STEP_SLAB, BARS_X),
        "fire": ("polnoch:steel_floor[wear=worn]", "polnoch:steel_step[type=bottom,waterlogged=false]", "polnoch:bars[axis=x,paint=red]"),
        "service": ("polnoch:concrete_floor[wear=worn]", "polnoch:concrete_step[type=bottom,waterlogged=false]", "polnoch:concrete_wall[wear=worn]"),
    }

    def stairwell_between(self, name: str, x0: int, z0: int, low: int, high: int, ru: str, en: str, kind: str = "plain",
                          mirror: bool = False) -> None:
        """
        The stairwell of the block (WhiteBlock.stairwell) between any two levels five blocks apart: nine blocks wide
        (x0..x0+8), thirteen long (z0..z0+12), the strip of floor on its west side, the flights of half steps, the landing,
        the wall, the pier and the railings that keep everybody on the steps. `kind` (STAIR_KINDS) says what the steps and
        the railings are made of; `mirror` turns the flights round north for south (the door in the middle of the west
        side stays where it is).
        """
        m = self.m
        step, step_slab, railing = self.STAIR_KINDS[kind]

        def at(u: int, v: int) -> tuple[int, int]:
            return x0 + u, z0 + (12 - v if mirror else v)

        (low_ru, low_en), (high_ru, high_en) = self.level_name(low), self.level_name(high)
        self.room(f"{name}_lower", low, x0, z0, x0 + 8, z0 + 12, f"{ru}, {low_ru}", f"{en}, {low_en}", SLAB)
        self.room(f"{name}_upper", high, x0, z0, x0 + 8, z0 + 12, f"{ru}, {high_ru}", f"{en}, {high_en}", SLAB)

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
                m.set(x, base + 1, z, WING_BAND[base])
                m.fill(x, base + 2, z, x, base + H, z, WALL_HIGH)

        for u, rows in ((3, range(4, 10)), (6, range(6, 10))):
            for v in rows:
                wall_column(*at(u, v))
        for u in range(4, 9):
            x, z = at(u, 3)
            m.set(x, low + 1, z, WING_BAND[low])
            m.fill(x, low + 2, z, x, low + H, z, WALL_HIGH)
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

    def lift(self) -> None:
        """
        The lift: a shaft of walls through the wing (x 121..125, z 17..21), a cabin of three by three at the top and at
        the bottom (zones lift_top and lift_bottom, the same cells fifteen blocks apart). v0.6.1 (Issue #20): its winch
        is in the machine room beside the shaft (machine_room); the cabin goes down as far as the winch is turned, and a
        dial over each of its doors, inside and out, follows it (objects lift_dial_*).
        """
        m = self.m
        for base, name, door in ((G3, "lift_top", "lift_top_door"), (B0, "lift_bottom", "lift_bottom_door")):
            ru, en = ("Кабина лифта, 3 этаж", "Lift cabin, third floor") if base == G3 else ("Кабина лифта, морг", "Lift cabin, morgue")
            self.room(name, base, 122, 18, 124, 20, ru, en, "zone:floor_metal")
            self.catalogue(name, "lift", "d" if base == G3 else "e")
            m.zone(name, 122, base + 1, 18, 124, base + H, 20)
            self.door(base, 121, 19, "east", "sealed", "left", door)
            self.night_light(123, base + H, 19, sort="weathered_")
            # The dials: over the doors in the cabin (read facing the doors) and on the landing (read facing the shaft).
            where = "top" if base == G3 else "bottom"
            self.lift_dial(f"lift_dial_{where}_cabin", 122, base + 3, 20, "east")
            self.lift_dial(f"lift_dial_{where}", 120, base + 3, 18, "west")
        self.machine_room()

    def lift_dial(self, name: str, x: int, y: int, z: int, facing: str) -> None:
        """A floor dial of the lift, two blocks on the wall behind (x, z); (x, y, z) is its left block (the object)."""
        from dress import COUNTER

        m = self.m
        right = DIRS[COUNTER[facing]]
        back = DIRS[OPPOSITE[facing]]
        for part in (0, 1):
            pos = (x + right[0] * part, y, z + right[1] * part)
            wall = (pos[0] + back[0], y, pos[2] + back[1])
            if m.get(*pos) != AIR or kind(m.get(*wall)) != "full":
                raise ValueError(f"the dial {name} at {pos}: the cell is {m.get(*pos)}, the wall behind is {m.get(*wall)}")
            state = f"polnoch:lift_dial[facing={facing},part={part},pos=12]"
            if part == 0:
                m.object(name, *pos, state)
            else:
                m.set(*pos, state)
            m.undressed.add(pos)

    def machine_room(self) -> None:
        """
        v0.6.1 (Issue #20): the machine room of the lift beside its shaft on the third floor (off the landing of the
        laboratory stairs), the pit under the shaft in the basement (off the morgue's receiving room), and the service
        shaft between them: a ladder down a well of one block, an iron hatch in the floor of the machine room over it.

        The machine room holds the winch — the drum the cable winds on and the gearbox, the shaft of the hand drive coming
        out of it to the east (object winch: the hand wheel goes on it, then it is turned) —, the brake lever (object
        lift_brake), a dial, and the instruction for moving the cabin by hand on the wall (a poster). The hatch (object
        shaft_hatch) is shut until the cabin is down: then whoever turned the winch climbs down to the pit and comes out
        in the morgue. The hand wheel lies in one of three places of the laboratory floor (slots handwheel): the switch
        room, the lab assistants' room, the head's office.
        """
        m = self.m
        t, b = G3, B0
        self.room("lift_machine", t, 126, 15, 130, 21, "Машинное отделение лифта", "Lift machine room", "zone:floor_metal")
        self.catalogue("lift_machine", "machine_room", "d")
        self.door(t, 128, 14, "south")
        m.set(126, t + 1, 19, "polnoch:winch[facing=east,handle=false,part=drum,turning=false]")
        m.object("winch", 127, t + 1, 19, "polnoch:winch[facing=east,handle=false,part=drive,turning=false]",
                 "trial.polnoch.white_hospital.object.winch")
        m.object("lift_brake", 126, t + 1, 17, "polnoch:lift_brake[facing=east,released=false]", "trial.polnoch.white_hospital.object.lift_brake")
        self.lift_dial("lift_dial_machine", 126, t + 3, 20, "east")
        self.wall_poster(t, 126, 15, "south", "lift_manual")
        # The mechanic's note by the hatch: read, it says where he left the hand wheel.
        self.wall_sign(t, 130, 18, "west", "note_lift")
        self.furnish("lift_machine",
                     north="130:L",
                     east="17:S",
                     points=((128, 16), (129, 20)),
                     lamps=[(128, 18)])
        for cell in ((126, t, 18), (126, t, 20), (127, t, 18), (127, t, 20), (128, t, 19), (128, t, 17), (127, t, 17)):
            # Room to stand at the winch, the brake and the wheel.
            self.keep_free.add(cell)

        self.room("lift_pit", b, 126, 17, 130, 21, "Приямок лифта", "Lift pit", "zone:floor_concrete")
        self.catalogue("lift_pit", "lift_pit", "e")
        self.door(b, 127, 22, "south")
        self.furnish("lift_pit",
                     north="126:L",
                     west="19:~",
                     points=((128, 19),),
                     lamps=[])
        self.guide_lamp(b, 128, 19)

        # The service shaft: a well at (130, 21) from the floor of the machine room down to the pit; the ladder on its
        # east wall (the outer wall of the wing) stops two blocks over the floor of the pit (one drops off it onto the
        # floor and walks out; a body stands under it), the hatch is its top. It is a way down only.
        for y in range(b + 1, t):
            m.set(130, y, 21, AIR)
        for y in range(b + 3, t):
            m.set(130, y, 21, "minecraft:ladder[facing=west,waterlogged=false]")
        m.object("shaft_hatch", 130, t, 21, "minecraft:iron_trapdoor[facing=west,half=top,open=false,powered=false,waterlogged=false]")
        m.undressed.update({(130, y, 21) for y in range(b + 1, t + 1)})
        self.keep_free.update({(130, t, 21), (130, b, 21)})

        # The hand wheel: on the drum in the switch room, on the table of the lab assistants' room, on the desk of the
        # head's office (the mechanic took it off the shaft «so that nobody rides without him»: note_lift).
        for x, z in ((126, 37), (125, 42), (110, 5)):
            m.slot("handwheel", x, t + 2, z)

    def wing_ground_and_upper(self) -> None:
        """The two levels of the wing the scenario only passes through: a passage from the block and the stairs."""
        m = self.m
        # Ground floor: from the lavatory of zone B (the door the script opens when the lift is down) to the morgue stairs.
        self.corridor("wing_passage_lower", G1, 106, 43, 117, 45, "Переход в морг", "Passage to the morgue")
        self.corridor("wing_corridor_lower", G1, 118, 33, 120, 46, "Служебный коридор флигеля", "Service corridor of the wing")
        self.door(G1, 105, 44, "east", "sealed", "left", "door_wing_lower")
        self.stairwell_between("stairs_morgue", 122, 33, B0, G1, "Пожарная лестница в морг", "Fire stairs to the morgue", kind="fire")
        self.door(G1, 121, 39, "east")
        self.catalogue("wing_passage_lower", "corridor", "e")
        self.catalogue("wing_corridor_lower", "service_passage", "e")
        self.catalogue("stairs_morgue_lower", "fire_stairs", "e")
        self.catalogue("stairs_morgue_upper", "fire_stairs", "e")
        self.furnish("wing_passage_lower", north="108:b 112:g", south="110:C 115:b", points=((108, 44), (115, 44)), lamps=[(111, 44)])
        self.furnish("wing_corridor_lower", west="35:b", east="42:i", points=((119, 35), (119, 45)), lamps=[(119, 38)])
        # Upper floor: from the security room of zone C (the door the script opens for the samples) to the lab stairs.
        self.corridor("wing_passage_upper", G2, 106, 8, 117, 10, "Переход в лабораторию", "Passage to the laboratory")
        self.corridor("wing_corridor_upper", G2, 118, 1, 120, 15, "Коридор флигеля, 2 этаж", "Wing corridor, upper floor")
        self.door(G2, 105, 9, "east", "sealed", "left", "door_wing_upper")
        self.stairwell_between("stairs_lab", 122, 1, G2, G3, "Служебная лестница лаборатории", "Laboratory service stairs", kind="service",
                               mirror=True)
        self.door(G2, 121, 7, "east")
        self.catalogue("wing_passage_upper", "corridor", "d")
        self.catalogue("wing_corridor_upper", "corridor", "d")
        self.catalogue("stairs_lab_lower", "service_stairs", "d")
        self.catalogue("stairs_lab_upper", "service_stairs", "d")
        self.furnish("wing_passage_upper", north="108:b 113:L", south="110:g 115:C", points=((109, 9), (115, 9)), lamps=[(111, 9)])
        self.furnish("wing_corridor_upper", west="3:L 13:b", east="12:C", points=((119, 3), (119, 13)), lamps=[(119, 4), (119, 12)])

    def laboratory_floor(self) -> None:
        """Zone D, the third floor of the wing: the laboratory and its rooms along one corridor, the lift."""
        m = self.m
        t = G3
        self.corridor("corridor_lab", t, 118, 1, 120, 46, "Коридор лаборатории", "Laboratory corridor")
        self.room("lab_office", t, 106, 1, 116, 9, "Кабинет заведующего лабораторией", "Laboratory head's office", WOOD)
        self.room("lab", t, 106, 11, 116, 27, "Лаборатория", "Laboratory", TILE)
        self.room("lab_wash", t, 106, 29, 116, 35, "Моечная", "Washing room", TILE)
        self.room("cold_store", t, 106, 37, 116, 46, "Холодильник с образцами", "Sample cold store", TILE)
        self.room("lab_boxes", t, 122, 23, 130, 31, "Боксы", "Clean boxes", TILE)
        self.room("lab_electrical", t, 122, 33, 130, 37, "Электрощитовая лаборатории", "Laboratory switch room")
        self.room("lab_staff", t, 122, 39, 130, 46, "Комната лаборантов", "Lab assistants' room", WOOD)
        for name, place in (("corridor_lab", "corridor"), ("lab_office", "office"), ("lab", "laboratory"), ("lab_wash", "washroom"),
                            ("cold_store", "cold_store"), ("lab_boxes", "clean_boxes"), ("lab_electrical", "switch_room"), ("lab_staff", "staff_room")):
            self.catalogue(name, place, "d")
        for x, z, facing in ((117, 5, "east"), (117, 15, "east"), (117, 23, "east"), (117, 32, "east"), (117, 41, "east"),
                             (121, 7, "east"), (121, 27, "east"), (121, 35, "east"), (121, 42, "east")):
            self.door(t, x, z, facing)
        # Stage 24: fire doors across the corridor of the laboratory — no more forty-six blocks to see along.
        for z in (12, 31):
            for x in range(118, 121):
                self.wall_cell(t, x, z, WING_BAND[t])
            m.set(119, t, z, CORRIDOR)
            self.door(t, 119, z, "south")

        self.furnish("corridor_lab",
                     west="10:b 20:g 34:b 45:L",
                     east="14:b 25:i 30:g 39:b",
                     points=((119, 2), (119, 11), (119, 21), (119, 29), (119, 37), (119, 45)),
                     lamps=[(119, 6), (119, 16), (119, 26), (119, 36), (119, 44)])
        self.furnish("lab_office",
                     north="106:HH 109:I 112:HH 115:L",
                     south="106:L 108:N 111:D 112:D 114:S 116:L",
                     west="3:H 6:H",
                     inside=((109, 5, "DDD"),),
                     points=((108, 3), (114, 7)))
        m.object("note_3", 113, t + 1, 3, LECTERN.format(facing="south"), "trial.polnoch.white_hospital.object.note")
        self.furnish("lab",
                     north="106:I 108:M 110:K 112:K 114:M 116:L",
                     south="106:L 108:C 111:N 113:X 116:L",
                     west="13:K 15:K 23:K 25:K",
                     east="13:H 18:S 20:C 25:I",
                     inside=((109, 14, "KKKK"), (109, 19, "KKK"), (109, 24, "KKKK"), (114, 17, "i"), (108, 21, "i")),
                     points=((108, 12), (114, 13), (112, 21), (108, 26), (114, 26)),
                     lamps=[(110, 15), (110, 23)], bright=False)
        m.object("analyzer", 106, t + 1, 19, OBSERVER.format(facing="east"), "trial.polnoch.white_hospital.object.analyzer")
        self.furnish("lab_wash",
                     north="106:W 108:c 110:c 112:W 114:c 116:L",
                     south="106:L 108:c 110:W 113:C 116:S",
                     inside=((109, 32, "~"), (113, 33, "x")),
                     points=((108, 31), (114, 33)),
                     lamps=[(111, 32)])
        self.furnish("cold_store",
                     north="106:LLL 110:HH 114:LLL",
                     south="106:LLLL 112:J 114:LLL",
                     west="39:H 42:C",
                     inside=((109, 41, "HH"), (113, 41, "HH"), (110, 44, "C")),
                     points=((108, 39), (114, 39), (111, 43)),
                     lamps=[])
        self.night_light(111, t + H, 41, sort=NIGHT)
        self.furnish("lab_boxes",
                     north="122:L 124:K 126:K 128:K 130:L",
                     south="122:K 124:M 126:K 128:K 130:C",
                     east="25:I 29:S",
                     inside=((124, 26, "U.U"), (124, 29, "QQ")),
                     points=((123, 25), (128, 27), (127, 30)),
                     lamps=[(126, 27)])
        self.furnish("lab_electrical",
                     north="122:I 124:I 127:I 129:I",
                     south="122:I 124:J 126:G 129:I 130:n",
                     points=((124, 35), (128, 35)),
                     lamps=[])
        self.breaker("breaker_lab", 130, t + 2, 35, "west")
        self.night_light(126, t + H, 35, sort=NIGHT)
        self.furnish("lab_staff",
                     north="122:LL 125:B 126:N 127:B 129:LL",
                     south="122:S 124:B 125:N 126:B 129:C 130:L",
                     inside=((125, 42, "TT"), (125, 43, "bb")),
                     points=((123, 41), (128, 44)))

    def basement(self) -> None:
        """The morgue under the wing, the freight tunnel out under the block and the boiler room on its way."""
        m = self.m
        b = B0
        self.corridor("corridor_morgue", b, 118, 1, 120, 46, "Коридор морга", "Morgue corridor")
        self.room("autopsy", b, 106, 1, 116, 11, "Секционная", "Autopsy room", TILE)
        self.room("morgue", b, 106, 13, 116, 29, "Морг — холодильная камера", "Morgue cold room", TILE)
        self.room("morgue_office", b, 106, 31, 116, 40, "Кабинет патологоанатома", "Pathologist's office", WOOD)
        self.room("morgue_store", b, 122, 1, 130, 15, "Склад морга", "Morgue store")
        self.room("morgue_receiving", b, 122, 23, 130, 31, "Приёмная морга", "Morgue receiving room", TILE)
        for name, place in (("corridor_morgue", "basement_corridor"), ("autopsy", "autopsy"), ("morgue", "morgue"), ("morgue_office", "office"),
                            ("morgue_store", "store"), ("morgue_receiving", "morgue_receiving")):
            self.catalogue(name, place, "e")
        # The freight tunnel: from the morgue corridor west, through the boiler room, to the freight gate. Its two
        # stretches are offset, the boiler room between them, so nobody sees from one end to the other.
        self.corridor("freight_tunnel", b, 98, 43, 116, 45, "Грузовой тоннель", "Freight tunnel")
        self.room("boiler_room", b, 82, 37, 96, 51, "Котельная", "Boiler room", "zone:floor_metal")
        self.corridor("tunnel_west", b, 70, 47, 80, 49, "Тоннель к воротам", "Tunnel to the gate")
        self.room("freight_gate", b, 66, 46, 69, 50, "Грузовые ворота", "Freight gate", "zone:floor_concrete")
        m.zone("exit", 66, b + 1, 46, 69, b + H, 50)
        self.catalogue("freight_tunnel", "pipe_basement", "e")
        self.catalogue("boiler_room", "boiler_room", "e")
        self.catalogue("tunnel_west", "pipe_basement", "exit")
        self.catalogue("freight_gate", "gate", "exit")
        for x, z, facing in ((117, 6, "east"), (117, 17, "east"), (117, 25, "east"), (117, 35, "east"), (121, 8, "east"),
                             (121, 27, "east"), (121, 39, "east"), (117, 44, "east"), (97, 44, "east"), (81, 48, "east")):
            self.door(b, x, z, facing)
        # Stage 24: fire doors across the morgue corridor.
        for z in (12, 32):
            for x in range(118, 121):
                self.wall_cell(b, x, z, WING_BAND[b])
            m.set(119, b, z, CORRIDOR)
            self.door(b, 119, z, "south")

        self.furnish("corridor_morgue",
                     west="9:b 30:g 41:L",
                     east="13:C 24:i 34:b",
                     points=((119, 2), (119, 10), (119, 23), (119, 30), (119, 40)),
                     lamps=[])
        for z in (4, 14, 24, 34, 41):
            self.night_light(119, b + H, z, sort=NIGHT)
        self.furnish("autopsy",
                     north="106:K 108:K 110:M 112:K 114:K 116:L",
                     south="106:L 108:C 110:N 112:I 114:I 116:L",
                     west="3:H 8:I",
                     inside=((109, 4, "Q"), (113, 4, "Q"), (109, 8, "Q"), (113, 8, "Q"), (111, 6, "i")),
                     points=((107, 6), (111, 3), (111, 9)),
                     lamps=[])
        self.night_light(111, b + H, 6, sort=NIGHT)
        # Where Доктор Шелест comes out for the chase in the morgue (the script puts him here).
        m.object("shelest_morgue", 108, b + 1, 10)
        self.furnish("morgue",
                     north="106:LLLL 112:LLLL",
                     south="106:LLLL 112:LLLL",
                     west="15:LL 18:LL 21:LL 24:LL",
                     inside=((110, 17, "g"), (113, 17, "g"), (110, 21, "g"), (113, 25, "g"), (111, 19, "i")),
                     points=((108, 16), (114, 15), (111, 23), (108, 27), (114, 27)),
                     lamps=[])
        self.night_light(111, b + H, 17, sort=NIGHT)
        self.night_light(111, b + H, 25, sort="weathered_")
        self.furnish("morgue_office",
                     north="106:HH 109:I 112:H 114:L 116:L",
                     south="106:B 108:N 111:DD 114:S 116:L",
                     west="33:D 35:D",
                     inside=((110, 35, "11"), (110, 36, "TT")),
                     points=((108, 33), (114, 38)),
                     lamps=[])
        m.object("note_4", 113, b + 1, 33, LECTERN.format(facing="south"), "trial.polnoch.white_hospital.object.note")
        self.night_light(111, b + H, 35, sort=NIGHT)
        self.furnish("morgue_store",
                     north="122:HH 125:HH 128:CC 130:X",
                     south="122:CC 125:J 127:G 129:HH",
                     east="3:H 6:S 10:H 13:C",
                     inside=((124, 5, "HH"), (124, 9, "JG"), (127, 7, "HH")),
                     points=((123, 3), (126, 11), (128, 13)),
                     lamps=[])
        self.night_light(126, b + H, 8, sort=NIGHT)
        self.furnish("morgue_receiving",
                     north="122:L 124:B 126:B 128:B 130:L",
                     south="122:L 124:N 127:C 130:S",
                     east="25:M 29:L",
                     inside=((124, 27, "g"), (127, 27, "g")),
                     points=((123, 26), (128, 25), (126, 30)),
                     lamps=[])
        self.night_light(126, b + H, 27, sort=NIGHT)
        self.furnish("freight_tunnel",
                     north="100:C 106:g 113:C",
                     south="103:G 110:i",
                     points=((100, 44), (108, 44), (115, 44)),
                     lamps=[])
        for x in (101, 109, 115):
            self.night_light(x, b + H, 44, sort=NIGHT)
        # The boiler room: three boilers (stacks of drums) on a steel floor, the pipes, the coal heap; its fire is the
        # only warm light of the basement.
        self.furnish("boiler_room",
                     north="82:J 84:J 88:I 92:J 94:J 96:C",
                     south="82:C 84:J 88:G 92:J 93:L 95:J 96:n",
                     west="40:J 45:G",
                     east="40:J 48:J",
                     inside=((85, 41, "JJ"), (91, 41, "JJ"), (85, 47, "JJ"), (91, 47, "JJ"), (88, 44, "c"), (84, 44, "~")),
                     points=((83, 38), (89, 39), (95, 38), (83, 50), (89, 49), (95, 50), (88, 46)),
                     lamps=[])
        m.set(89, b + H, 44, lamp_state("alarm", "dim", True))
        self.furnish("tunnel_west", north="72:G 77:C", south="74:g 79:i", points=((72, 48), (78, 48)), lamps=[])
        self.night_light(75, b + H, 48, sort=NIGHT)
        self.night_light(67, b + H, 48, sort="weathered_")

    def wing_traps(self) -> None:
        for z in (8, 22, 40):
            self.tripwire(G3, 118, z, 120, z)
        for x, z in ((116, 15), (116, 23), (122, 27), (122, 42)):
            self.tripwire(G3, x, z, x, z)
        for z in (8, 22, 38):
            self.tripwire(B0, 118, z, 120, z)
        for x in (102, 112):
            self.tripwire(B0, x, 43, x, 45)
        self.tripwire(B0, 76, 47, 76, 49)
        for z in (5, 11):
            self.tripwire(G2, 118, z, 120, z)
        self.tripwire(G1, 119, 44, 119, 44)

    # --- Stage 24: traps, patrols, search points of the rebuilt parts ----------------------------------------------------

    def block_traps(self) -> None:
        g, u = G1, G2
        # Tripwires where they belong: in the narrow passage, across the cloisters and galleries, behind doors.
        for x in (56, 70, 77, 88):
            self.tripwire(g, x, 2, x, 2)
        for x in (52, 68, 86):
            self.tripwire(g, x, 18, x, 20)
        for x in (51, 67, 87):
            self.tripwire(g, x, 42, x, 44)
        for z in (24, 37):
            self.tripwire(g, 54, z, 56, z)
        for z in (27, 34):
            self.tripwire(g, 82, z, 84, z)
        for x, z in ((49, 16), (58, 16), (68, 16), (78, 16), (53, 46), (69, 46), (83, 46), (84, 23), (84, 36)):
            self.tripwire(g, x, z, x, z)
        for x in (54, 69, 87):
            self.tripwire(u, x, 18, x, 20)
        for x in (50, 68, 86):
            self.tripwire(u, x, 42, x, 44)
        for z in (25, 38):
            self.tripwire(u, 55, z, 56, z)
        for z in (28, 33):
            self.tripwire(u, 82, z, 84, z)
        for x, z in ((50, 16), (60, 16), (77, 16), (86, 16), (53, 46), (69, 46), (83, 46), (51, 58), (85, 58), (28, 33), (41, 51)):
            self.tripwire(u, x, z, x, z)

    def block_enemies(self) -> None:
        m = self.m

        def route(name: str, base: int, *points: tuple[int, int]) -> None:
            m.routes[name] = [[x, base + 1, z] for x, z in points]

        g, u = G1, G2
        route("b_ward", g, (47, 33), (50, 25), (55, 19), (58, 19), (58, 8), (58, 19), (68, 19), (68, 8), (68, 19), (78, 19), (78, 8),
              (78, 19), (68, 19), (56, 22), (56, 31), (50, 37))
        route("b_east", g, (93, 33), (93, 29), (89, 25), (83, 25), (83, 31), (83, 38), (88, 35), (93, 35), (93, 43), (88, 43),
              (83, 51), (79, 61), (69, 62), (69, 51), (60, 51), (53, 43), (60, 43), (70, 43), (80, 43), (93, 43), (93, 20), (88, 19),
              (80, 19), (93, 19))
        route("c_west", u, (33, 11), (33, 3), (39, 3), (39, 11), (39, 15), (43, 19), (48, 19), (50, 12), (50, 4), (50, 12),
              (48, 19), (55, 24), (55, 33), (49, 33), (40, 33), (30, 33), (30, 39), (30, 46), (30, 51), (40, 51), (49, 51), (53, 44),
              (55, 38), (55, 24), (48, 19), (43, 19), (35, 27))
        route("c_east", u, (93, 33), (93, 29), (93, 20), (98, 20), (93, 20), (93, 19), (86, 19), (86, 8), (77, 10), (77, 19), (68, 19),
              (68, 10), (60, 10), (60, 19), (70, 19), (83, 25), (83, 36), (88, 36), (93, 36), (93, 43), (83, 43), (84, 51), (85, 62),
              (77, 62), (69, 51), (69, 43), (83, 43), (93, 43), (93, 37))
        # Доктор Шелест walks these: the script sends him from one to the next as the scenario goes on.
        route("shelest_wards", g, (93, 33), (93, 19), (78, 19), (68, 19), (68, 8), (67, 6), (69, 13), (68, 19), (58, 19), (56, 31),
              (50, 33), (56, 38), (68, 43), (83, 43), (83, 31), (93, 33))
        route("shelest_upper", u, (93, 33), (93, 19), (77, 19), (77, 10), (68, 19), (55, 24), (55, 33), (47, 33), (55, 33), (55, 43),
              (69, 43), (83, 43), (83, 25), (86, 19))

    def wing_enemies(self) -> None:
        m = self.m

        def route(name: str, base: int, *points: tuple[int, int]) -> None:
            m.routes[name] = [[x, base + 1, z] for x, z in points]

        # Orderlies of the new parts: the laboratory floor and the morgue (with the tunnel).
        route("d_lab", G3, (119, 44), (119, 30), (112, 25), (114, 14), (119, 15), (119, 5), (112, 5), (119, 5), (119, 35), (126, 35),
              (119, 35), (119, 42), (126, 44), (119, 42))
        route("e_morgue", B0, (119, 30), (119, 10), (111, 7), (119, 6), (126, 8), (119, 8), (119, 21), (111, 22), (119, 25), (126, 27),
              (119, 27), (119, 44), (108, 44), (99, 44), (90, 44), (99, 44), (119, 44))
        route("shelest_lab", G3, (119, 40), (119, 10), (112, 19), (119, 20))
        route("shelest_morgue", B0, (111, 9), (119, 9), (119, 40), (119, 20), (112, 21))

    # --- Stage 24: traps by the meaning of the place, the way about, the red lamps ----------------------------------------

    def walkable(self, x: int, y: int, z: int) -> bool:
        """A body stands at (x, y, z): its feet and head pass (a door too), the floor under it is whole."""
        m = self.m
        if not m.inside(x, y, z):
            return False
        return (kind(m.get(x, y, z)) in ("none", "door") and kind(m.get(x, y + 1, z)) in ("none", "door")
                and kind(m.get(x, y - 1, z)) == "full")

    def floor_path(self, base: int, points: tuple[tuple[int, int], ...]) -> list[tuple[int, int]]:
        """
        The way a stripe takes through `points` on the floor `base`: the shortest walk that keeps off the walls and turns
        seldom (Dijkstra over cells and directions).
        """
        import heapq

        y = base + 1
        cost_of: dict[tuple[int, int], int] = {}
        # A stripe is painted indoors: never across the courtyard under the sky (its snow would swallow it).
        outdoors = {room for room in self.m.rooms if room in OUTDOORS}

        known: dict[tuple[int, int], bool] = {}

        def inside(x: int, z: int) -> bool:
            if (x, z) not in known:
                known[(x, z)] = self.walkable(x, y, z) and self.room_at((x, y, z)) not in outdoors
            return known[(x, z)]

        def cost(x: int, z: int) -> int:
            if (x, z) not in cost_of:
                near = sum(1 for dx, dz in DIRS.values() if not self.walkable(x + dx, y, z + dz))
                far = sum(1 for dx, dz in DIRS.values() if not self.walkable(x + 2 * dx, y, z + 2 * dz))
                cost_of[(x, z)] = 1 + 3 * near + far
            return cost_of[(x, z)]

        def snap(point: tuple[int, int]) -> tuple[int, int]:
            """The point, or the nearest cell to it (2 blocks at most) a body stands at: a plant may stand on the line."""
            near = sorted(((dx * dx + dz * dz, (point[0] + dx, point[1] + dz)) for dx in range(-2, 3) for dz in range(-2, 3)))
            for _, cell in near:
                if inside(*cell):
                    return cell
            raise ValueError(f"a stripe on {base} runs through {point}, and nobody stands there or next to it")

        points = tuple(snap(point) for point in points)
        path: list[tuple[int, int]] = [points[0]]
        for start, goal in zip(points, points[1:]):
            best = {(start, None): 0}
            back: dict = {}
            queue = [(0, start, None)]
            end = None
            while queue:
                spent, cell, came = heapq.heappop(queue)
                if cell == goal:
                    end = (cell, came)
                    break
                if spent > best.get((cell, came), 1 << 30):
                    continue
                for direction, (dx, dz) in DIRS.items():
                    nxt = (cell[0] + dx, cell[1] + dz)
                    if not inside(*nxt):
                        continue
                    total = spent + cost(*nxt) + (2 if came is not None and came != direction else 0)
                    if total < best.get((nxt, direction), 1 << 30):
                        best[(nxt, direction)] = total
                        back[(nxt, direction)] = (cell, came)
                        heapq.heappush(queue, (total, nxt, direction))
            if end is None:
                raise ValueError(f"a stripe on {base} finds no way from {start} to {goal}")
            leg = []
            node = end
            while node != (start, None):
                leg.append(node[0])
                node = back[node]
            path.extend(reversed(leg))
        return path

    def stripe(self, base: int, colour: str, *points: tuple[int, int]) -> None:
        """
        A coloured stripe on the floor (floor_mark stripe_<colour>) from the first point through the others, as in a real
        hospital: it runs through doorways and halls; where another stripe already lies it moves a block aside.
        """
        m = self.m
        y = base + 1
        path = self.floor_path(base, points)
        reserved = self.reserved()
        mark = f"stripe_{colour}"
        for index, (x, z) in enumerate(path):
            ahead = path[index + 1] if index + 1 < len(path) else path[index - 1]
            along_x = ahead[0] != x
            facing = "east" if along_x else "north"
            candidates = [(x, z)]
            if along_x:
                candidates += [(x, z + 1), (x, z - 1)]
            else:
                candidates += [(x + 1, z), (x - 1, z)]
            for cx, cz in candidates:
                pos = (cx, y, cz)
                state = m.get(*pos)
                if state == AIR and pos not in reserved and kind(m.get(cx, y - 1, cz)) == "full":
                    m.set(*pos, f"polnoch:floor_mark[facing={facing},mark={mark}]")
                    m.undressed.add(pos)
                    break
                if split(state)[1] == "floor_mark" and split(state)[2].get("mark") == mark:
                    break
                if not (split(state)[1] == "floor_mark" and split(state)[2].get("mark", "").startswith("stripe_")):
                    break

    def reserved(self) -> set:
        """The cells the plan's systems keep (dress.context): slots, tripwires, objects, vents, forbidden, staged."""
        import dress

        return dress.context(self.m).keep

    def wall_sign(self, base: int, x: int, z: int, facing: str, text: str, y: int | None = None) -> None:
        """A sign of gen_env_textures.SIGNS on the wall behind (x, z); (x, z) is its left end as the reader sees it."""
        from dress import COUNTER
        from gen_env_textures import SIGNS, sign_blocks

        m = self.m
        y = base + 2 if y is None else y
        right = DIRS[COUNTER[facing]]
        back = DIRS[OPPOSITE[facing]]
        for part in range(sign_blocks(SIGNS[text][0])):
            pos = (x + right[0] * part, y, z + right[1] * part)
            wall = (pos[0] + back[0], y, pos[2] + back[1])
            if m.get(*pos) != AIR or kind(m.get(*wall)) != "full":
                raise ValueError(f"the sign {text} at {pos}: the cell is {m.get(*pos)}, the wall behind is {m.get(*wall)}")
            m.set(*pos, f"polnoch:sign[facing={facing},part={part},text={text}]")
            m.undressed.add(pos)

    def way_sign(self, base: int, x: int, z: int, facing: str, where: str, target: tuple[int, int], y: int | None = None) -> None:
        """A pointer «← <where>» or «<where> →» by the side `target` is on as the reader sees it."""
        from dress import COUNTER

        right = DIRS[COUNTER[facing]]
        side = (target[0] - x) * right[0] + (target[1] - z) * right[1]
        self.wall_sign(base, x, z, facing, f"way_{where}_{'r' if side > 0 else 'l'}", y)

    def wall_poster(self, base: int, x: int, z: int, facing: str, poster: str, y: int | None = None) -> None:
        """A poster 2 x 2 on the wall behind (x, z), its lower left block as the reader sees it at (x, y, z)."""
        from dress import COUNTER

        m = self.m
        y = base + 2 if y is None else y
        right = DIRS[COUNTER[facing]]
        back = DIRS[OPPOSITE[facing]]
        other = (x + right[0], z + right[1])
        cells = {2: (x, y, z), 3: (other[0], y, other[1]), 0: (x, y + 1, z), 1: (other[0], y + 1, other[1])}
        for part, pos in sorted(cells.items()):
            wall = (pos[0] + back[0], pos[1], pos[2] + back[1])
            if m.get(*pos) != AIR or kind(m.get(*wall)) != "full":
                raise ValueError(f"the poster {poster} at {pos}: the cell is {m.get(*pos)}, the wall behind is {m.get(*wall)}")
            m.set(*pos, f"polnoch:poster[facing={facing},kind={poster},part={part}]")
            m.undressed.add(pos)

    def guide_lamp(self, base: int, x: int, z: int) -> None:
        """A red lamp of the alarm under the ceiling, always lit and faint: it leads to the stairs and to the exit."""
        pos = (x, base + H, z)
        if self.m.get(*pos) != AIR:
            raise ValueError(f"a red lamp at {pos} lands on {self.m.get(*pos)}")
        self.m.set(*pos, lamp_state("alarm", "faint", True))
        self.m.undressed.add(pos)

    def trap_places(self) -> None:
        """
        Places for the traps of the Bible by the meaning of the place (objects trap_<kind>_<n>; the round picks among them
        by its seed, the trial says how many): a gas valve in the wet and the procedure rooms, a bear trap by a bed, a
        signal doll where a doll would be left, a firecracker across a narrow way, a bell over the door of a department.
        Two places of one kind stand 8 blocks apart at least; none is by a slot, before a door or the only way through.
        """
        import dress

        m = self.m
        ctx = dress.context(m)
        slots = [tuple(slot) for group in m.slots.values() for slot in group]
        taken: list[tuple[int, int, int]] = []

        def free_floor(pos: tuple[int, int, int]) -> bool:
            return (m.get(*pos) == AIR and pos not in ctx.keep and pos not in ctx.no_solid and self.walkable(*pos)
                    and not any(abs(pos[0] - s[0]) + abs(pos[2] - s[2]) <= 2 and abs(pos[1] - s[1]) <= 2 for s in slots)
                    and not any(abs(pos[0] - t[0]) + abs(pos[2] - t[2]) <= 1 and pos[1] == t[1] for t in taken))

        def way_round(pos: tuple[int, int, int]) -> bool:
            x, y, z = pos
            near = [(x + dx, y, z + dz) for dx, dz in DIRS.values() if self.walkable(x + dx, y, z + dz)]
            if len(near) < 2:
                return False
            seen = {near[0]}
            queue = [near[0]]
            while queue:
                cx, cy, cz = queue.pop()
                for dx, dz in DIRS.values():
                    nxt = (cx + dx, cy, cz + dz)
                    if nxt != pos and nxt not in seen and abs(nxt[0] - x) <= 6 and abs(nxt[2] - z) <= 6 and self.walkable(*nxt):
                        seen.add(nxt)
                        queue.append(nxt)
            return all(n in seen for n in near)

        def by_wall(pos: tuple[int, int, int]) -> bool:
            x, y, z = pos
            return any(kind(m.get(x + dx, y, z + dz)) == "full" for dx, dz in DIRS.values())

        def next_to(pos: tuple[int, int, int], what: str) -> bool:
            x, y, z = pos
            return any(split(m.get(x + dx, y, z + dz))[1] == what for dx, dz in DIRS.values())

        import maplib

        edges = self.dressed_edges()

        def creep_round(trap: str, pos: tuple[int, int, int]) -> bool:
            """v0.6.4: a creeping body has a way round the trap's reach (maplib, the zones of the traps)."""
            return trap not in maplib.TRAP_CREEP or maplib.zone_way_round(edges, maplib.trap_zone(m, trap, pos, edges), pos)

        def pick(trap: str, rooms: tuple[str, ...], fits, per_room: int = 1, spacing: int = 8) -> None:
            chosen: list[tuple[int, int, int]] = []
            for room in rooms:
                base, x1, z1, x2, z2 = m.rooms[room]
                y = base + 1
                cx, cz = (x1 + x2) / 2, (z1 + z2) / 2
                cells = sorted(((x, y, z) for x in range(x1, x2 + 1) for z in range(z1, z2 + 1)),
                               key=lambda c: ((c[0] - cx) ** 2 + (c[2] - cz) ** 2, c))
                placed = 0
                for pos in cells:
                    if placed >= per_room:
                        break
                    if not free_floor(pos) or not fits(pos):
                        continue
                    if any(abs(pos[0] - c[0]) + abs(pos[2] - c[2]) < spacing and abs(pos[1] - c[1]) < 4 for c in chosen):
                        continue
                    if trap != "firecracker" and not way_round(pos):
                        continue
                    if not creep_round(trap, pos):
                        continue
                    chosen.append(pos)
                    taken.append(pos)
                    placed += 1
            for number, pos in enumerate(chosen, start=1):
                m.object(f"trap_{trap}_{number}", *pos)

        pick("gas", self.GAS_ROOMS, by_wall)
        pick("bear_trap", self.BEAR_ROOMS, lambda pos: any(next_to(pos, what) for what in self.BEAR_BY), per_room=1)
        pick("doll", self.DOLL_ROOMS, by_wall)
        pick("firecracker", self.FIRECRACKER_ROOMS, lambda pos: kind(m.get(pos[0], pos[1] + 1, pos[2])) == "none")
        # The bells: over the doors from a way into a department's room, on the side of the way.
        ways = self.BELL_WAYS
        bells: list[tuple[int, int, int]] = []
        for (x, y, z), state in sorted(m.cells.items(), key=lambda kv: (kv[0][1], kv[0][0], kv[0][2])):
            namespace, path, props = split(state)
            if path != "door" or props.get("half") != "lower" or props.get("lock", "none") != "none":
                continue
            fx, fz = DIRS[props["facing"]]
            for sign in (1, -1):
                side = (x + fx * sign, y, z + fz * sign)
                other = (x - fx * sign, y, z - fz * sign)
                room_here, room_there = self.room_at(side), self.room_at(other)
                if room_here is None or room_there is None or not room_here.startswith(ways) or room_there.startswith(ways):
                    continue
                bell = (side[0], y + 2, side[2])
                if m.get(*bell) != AIR or bell in ctx.keep or kind(m.get(x, y + 2, z)) != "full":
                    continue
                if any(abs(bell[0] - b[0]) + abs(bell[2] - b[2]) < 8 and abs(bell[1] - b[1]) < 4 for b in bells):
                    continue
                bells.append(bell)
                break
        for number, pos in enumerate(bells, start=1):
            m.object(f"trap_bell_{number}", *pos)

    # The rooms where each trap of the Bible belongs (trap_places): a gas valve in the wet and the procedure rooms, a bear
    # trap by a bed (by what BEAR_BY names), a doll where a doll would be left, a firecracker across a narrow way; the
    # bells hang over the doors from the ways BELL_WAYS into the rooms of a department.
    GAS_ROOMS = ("procedure", "dressing", "sterilization", "darkroom", "decontamination", "showers_b", "laundry", "lab_wash", "autopsy",
                 "kitchen")
    BEAR_ROOMS = ("ward_1", "ward", "ward_3", "icu", "recovery", "preop", "isolation", "morgue")
    BEAR_BY = ("cot", "operating_table", "morgue_drawer")
    DOLL_ROOMS = ("ward_1", "ward_3", "padded", "lounge", "staff_room", "winter_garden", "mezzanine", "canteen", "laboratory", "lab_staff",
                  "showers")
    FIRECRACKER_ROOMS = ("service_passage", "garden_bridge", "mezzanine", "wing_passage_lower", "wing_passage_upper", "freight_tunnel",
                         "tunnel_west", "corridor_lab", "corridor_morgue", "arcade_west", "gallery_east")
    BELL_WAYS = ("corridor", "gallery", "arcade", "passage", "ward_gallery")
    # The ways a door with a spring joins (hospital_trap_places): two of them, or one of them and a room of SPRING_ROOMS.
    SPRING_WAYS = ("corridor", "gallery", "arcade", "passage", "ward_gallery", "wing_", "stairs", "freight", "tunnel")

    # v0.6.4 (stage 24, «свои ловушки больницы»): the rooms where each of the hospital's own traps belongs.
    TRAY_ROOMS = ("ward_gallery", "arcade_south", "corridor_b_east", "corridor_c_east", "wing_passage_lower", "wing_passage_upper", "corridor_lab",
                  "corridor_morgue", "morgue", "morgue_receiving", "freight_tunnel")
    DOLL_LOCKER_ROOMS = ("ward_1", "ward", "ward_3", "lounge", "cloakroom", "decontamination", "doctors", "staff_room", "lab_staff", "nurses",
                         "morgue_office")
    PHONE_ROOMS = ("nurses", "nurses_upper", "registry", "duty_office", "dispatch", "security", "lab_staff", "morgue_office", "doctors", "surgeons")
    SENSOR_ROOMS = ("corridor_a_north", "corridor_a_main", "corridor_a_south", "corridor_b_east", "corridor_c_east", "corridor_c_main",
                    "corridor_c_south", "corridor_lab", "corridor_morgue", "freight_tunnel", "wing_passage_lower", "wing_passage_upper",
                    "ward_gallery", "arcade_south", "gallery_south", "reception")
    # Doors with a spring: between two ways (the fire doors across a corridor, the doors of the stairs), and swing doors of
    # the rooms that had them: the canteen, the kitchen, the laundry, the showers, the autopsy room.
    SPRING_ROOMS = ("canteen", "kitchen", "laundry", "showers_b", "showers", "decontamination", "autopsy", "morgue", "lab_wash")

    def hospital_trap_places(self) -> None:
        """
        v0.6.4: places for the hospital's own traps (objects trap_<kind>_<n>), by the meaning of the place, 8 blocks apart:
        a tray on a gurney of the corridors and the morgue, a doll in a locker where people left their things, a phone on
        the wall of a post, a motion sensor under the ceiling of a long way, a spring over a door between two ways or the
        swing door of a canteen, a kitchen, a laundry, showers, the autopsy room. Chosen after the signs and plans of
        wayfinding(), so that none of them comes to hang where a sensor or a phone was meant to be.
        """
        import dress
        import maplib

        m = self.m
        ctx = dress.context(m)
        slots = [tuple(slot) for group in m.slots.values() for slot in group]
        edges = self.dressed_edges()

        def creep_round(trap: str, pos) -> bool:
            """A creeping body has a way round the trap's reach (maplib, the zones of the traps)."""
            return maplib.zone_way_round(edges, maplib.trap_zone(m, trap, pos, edges), pos)

        def spaced(pos, chosen: list, spacing: int = 8) -> bool:
            return not any(abs(pos[0] - c[0]) + abs(pos[2] - c[2]) < spacing and abs(pos[1] - c[1]) < 4 for c in chosen)

        def by_slot(pos) -> bool:
            return any(abs(pos[0] - s[0]) + abs(pos[2] - s[2]) <= 2 and abs(pos[1] - s[1]) <= 3 for s in slots)

        def name(kind_name: str, chosen: list) -> None:
            for number, pos in enumerate(chosen, start=1):
                m.object(f"trap_{kind_name}_{number}", *pos)

        def in_rooms(rooms: tuple[str, ...]):
            for room in rooms:
                base, x1, z1, x2, z2 = m.rooms[room]
                cx, cz = (x1 + x2) / 2, (z1 + z2) / 2
                yield room, base, sorted(((x, z) for x in range(x1, x2 + 1) for z in range(z1, z2 + 1)),
                                         key=lambda c: ((c[0] - cx) ** 2 + (c[1] - cz) ** 2, c))

        # A tray: on a gurney the plan put there (not by a slot, not before a door).
        trays: list = []
        for room, base, cells in in_rooms(self.TRAY_ROOMS):
            for x, z in cells:
                pos = (x, base + 1, z)
                if split(m.get(*pos))[1] == "gurney" and spaced(pos, trays) and not by_slot(pos) and self.room_at(pos) == room:
                    trays.append(pos)
                    break
        name("tray", trays)

        # A doll in a locker: the lower half of a locker with the floor in front of it free.
        lockers: list = []
        for room, base, cells in in_rooms(self.DOLL_LOCKER_ROOMS):
            for x, z in cells:
                pos = (x, base + 1, z)
                namespace, path, props = split(m.get(*pos))
                if path != "locker" or props.get("half") != "lower" or self.room_at(pos) != room:
                    continue
                dx, dz = DIRS[props["facing"]]
                front = (x + dx, base + 1, z + dz)
                if m.get(*front) == AIR and self.walkable(*front) and spaced(pos, lockers) and not by_slot(pos):
                    lockers.append(pos)
                    break
        name("doll_locker", lockers)

        def wall_spot(pos, height: int) -> bool:
            """Air on a whole wall on one side (whole from the floor up past the spot: no door, no window under it)."""
            x, y, z = pos
            if m.get(*pos) != AIR or pos in ctx.keep:
                return False
            walls = [(dx, dz) for dx, dz in DIRS.values() if kind(m.get(x + dx, y, z + dz)) == "full"]
            if len(walls) != 1:
                return False
            dx, dz = walls[0]
            base = y - height
            if any(kind(m.get(x + dx, h, z + dz)) != "full" for h in range(base + 1, base + 4)):
                return False
            return m.get(x - dx, y, z - dz) == AIR and self.walkable(x - dx, base + 1, z - dz)

        # A phone on the wall of a post, at the height of the eyes, over a free floor or a desk.
        phones: list = []
        for room, base, cells in in_rooms(self.PHONE_ROOMS):
            for x, z in reversed(cells):
                pos = (x, base + 2, z)
                below = (x, base + 1, z)
                if (wall_spot(pos, 2) and (m.get(*below) == AIR or split(m.get(*below))[1] in ("desk", "table", "counter"))
                        and below not in ctx.keep and spaced(pos, phones) and not by_slot(pos) and self.room_at(below) == room
                        and creep_round("phone", pos)):
                    phones.append(pos)
                    break
        name("phone", phones)

        # A motion sensor high on the wall of a long way, just under the ceiling the dressing lowers to three blocks (tools/
        # dress.py), looking along its floor (never over a door: that is a bell's).
        sensors: list = []
        for room, base, cells in in_rooms(self.SENSOR_ROOMS):
            for x, z in cells:
                pos = (x, base + 2, z)
                if (wall_spot(pos, 2) and spaced(pos, sensors, 10) and not by_slot(pos) and self.room_at((x, base + 1, z)) == room
                        and creep_round("motion_sensor", pos)):
                    sensors.append(pos)
                    break
        name("motion_sensor", sensors)

        # A spring over a door: a door between two ways (or a way and stairs), or the swing door of a room that had one; on
        # the side of the way, where no bell hangs.
        bells = {tuple(entry["pos"]) for key, entry in m.objects.items() if key.startswith("trap_bell_")}
        springs: list = []
        for (x, y, z), state in sorted(m.cells.items(), key=lambda kv: (kv[0][1], kv[0][0], kv[0][2])):
            namespace, path, props = split(state)
            if path != "door" or props.get("half") != "lower" or props.get("lock", "none") != "none":
                continue
            if any(tuple(entry["pos"]) == (x, y, z) for entry in m.objects.values()):
                continue
            fx, fz = DIRS[props["facing"]]
            sides = [((x + fx * sign, y, z + fz * sign), self.room_at((x + fx * sign, y, z + fz * sign))) for sign in (1, -1)]
            if any(room is None for _, room in sides):
                continue
            rooms = [room for _, room in sides]
            ways_or_stairs = [room.startswith(self.SPRING_WAYS) for room in rooms]
            if not (all(ways_or_stairs) or any(ways_or_stairs) and any(room in self.SPRING_ROOMS for room in rooms)):
                continue
            for cell, room in sides:
                spot = (cell[0], y + 2, cell[2])
                if (m.get(*spot) == AIR and spot not in ctx.keep and spot not in bells and kind(m.get(x, y + 2, z)) == "full"
                        and spaced(spot, springs) and not by_slot(spot)):
                    springs.append(spot)
                    break
        name("spring_door", springs)

    # v0.6.4 (stage 24, «варианты по сиду»): at most this many doors of the seed, and this far apart.
    VARIANT_DOORS = 30
    VARIANT_SPACING = 6
    # Stage 16: doors a plan keeps out of the seed whatever the checks below say (a door that is the cover of a long way).
    KEEP_DOORS: tuple[tuple[int, int, int], ...] = ()

    def variant_doors(self) -> None:
        """
        v0.6.4 (stage 24, «часть дверей заперта или заколочена по-разному, поэтому маршрут меняется от раунда к раунду»):
        the doors a round may board up or lock by its seed (objects door_variant_<n>, the lower half). Only a plain door
        inside one zone, a door of its own (not of a pair), not one the script names; and only one the map can do without:
        with it and every door taken before it shut at once, the rooms of its zone and of the whole map are as joined as
        before (the room graph), every department keeps the loops for a chase of the norm, no room becomes a dead end
        without cover and no cell gets farther from a hiding place than the norm allows. So every door of the seed is a
        short cut with a way round it, whichever of them a round shuts; check_seed_doors plays the whole plan again with
        all of them shut.
        """
        import maplib

        m = self.m
        graph = maplib.room_graph(m)
        want = m.norms
        named = {tuple(entry["pos"]) for entry in m.objects.values()}
        area_zone = {index: self.zone_of(next(iter(sorted(area.cells)))) for index, area in enumerate(graph.areas) if area.cells}
        area_dept = {index: maplib.department_of(m, area.room) for index, area in enumerate(graph.areas)}
        spots = maplib.hiding_spots(m)
        fronts = [stand if stand is not None and stand in graph.edges else spot for _, spot, stand in spots]
        hiding_areas = {graph.area_of[cell] for cell in fronts + [spot for _, spot, _ in spots] if cell in graph.area_of}
        vents = [tuple(v) for v in m.vents]
        floors_cells = [cell for cell in graph.area_of if not maplib.bare(graph.areas[graph.area_of[cell]].room).startswith(("stairs", "lift"))]

        # A way round goes through plain doors, arches and stairs only: never through a door the script or a key opens
        # (it may be shut yet), so that it is there from the first minute of the round.
        unplain = {number for number, portal in enumerate(graph.portals)
                   if any(split(m.get(*door))[2].get("lock", "none") != "none" for door in portal.doors)}

        def joined(nodes: list[int], closed: set[int]) -> tuple[int, int]:
            """Pieces of the areas and the portals that join two of them, over the open portals."""
            closed = closed | unplain
            parent = {index: index for index in nodes}

            def root(i: int) -> int:
                while parent[i] != i:
                    parent[i] = parent[parent[i]]
                    i = parent[i]
                return i

            links = 0
            for number, portal in enumerate(graph.portals):
                if number in closed:
                    continue
                inside = sorted({a for a in portal.areas if a in parent})
                for a in inside[1:]:
                    links += 1
                    parent[root(a)] = root(inside[0])
            return len({root(i) for i in nodes}), links

        def loops(dept: str, closed: set[int]) -> int:
            nodes = [index for index, d in area_dept.items() if d == dept]
            pieces, links = joined(nodes, closed)
            return links - len(nodes) + pieces

        def dead_ends(closed: set[int]) -> set[int]:
            """Areas with one way out and no cover (maplib.norms, «тупики»), over the open portals."""
            near: dict[int, set[int]] = {}
            doors_out: dict[int, int] = {}
            for number, portal in enumerate(graph.portals):
                if number in closed or len(portal.areas) < 2:
                    continue
                for a in portal.areas:
                    near.setdefault(a, set()).update(b for b in portal.areas if b != a)
                    doors_out[a] = doors_out.get(a, 0) + 1
            bad = set()
            for index, area in enumerate(graph.areas):
                if (len(near.get(index, ())) != 1 or maplib.bare(area.room).startswith("lift") or len(area.cells) < 6
                        or area_dept.get(index) == "exit" or doors_out.get(index, 0) >= 2 or index in hiding_areas):
                    continue
                if not any(abs(v[0] - c[0]) + abs(v[2] - c[2]) <= 2 and -1 <= v[1] - c[1] <= 3 for v in vents for c in area.cells):
                    bad.add(index)
            return bad

        def hiding_reach(closed: set[int]) -> int:
            shut = {cell for number in closed for cell in graph.portals[number].cells}
            edges = {cell: [n for n in near if n not in shut] for cell, near in graph.edges.items() if cell not in shut}
            steps = maplib.spread([cell for cell in fronts if cell in edges], edges)
            return max((steps.get(cell, 999) for cell in floors_cells), default=0)

        portal_of_door: dict[tuple[int, int, int], int] = {}
        for number, portal in enumerate(graph.portals):
            for cell in portal.doors:
                portal_of_door[tuple(cell)] = number
        patrolled = self.patrolled_doors()
        by_zone: dict[str, list] = {}
        for (x, y, z), state in sorted(m.cells.items(), key=lambda kv: (kv[0][1], kv[0][2], kv[0][0])):
            namespace, path, props = split(state)
            if (path != "door" or props.get("half") != "lower" or props.get("lock", "none") != "none" or (x, y, z) in named
                    or (x, y, z) in patrolled or self.door_leaves((x, y, z)) or (x, y, z) in self.KEEP_DOORS):
                # Stage 16: a leaf of a double door is not a door of its own (the docstring above always said so; the
                # den of the Stoker had one, and a seed that locked it kept him in there).
                continue
            number = portal_of_door.get((x, y, z), portal_of_door.get((x, y + 1, z)))
            if number is None or len(graph.portals[number].doors) > 2 or len(graph.portals[number].areas) != 2:
                continue
            fx, fz = DIRS[props["facing"]]
            sides = [(x + fx, y, z + fz), (x - fx, y, z - fz)]
            zones = {self.zone_of(cell) for cell in sides}
            rooms = [self.room_at(cell) for cell in sides]
            if (len(zones) != 1 or "exit" in zones or any(room is None or room.startswith("lift") or self.departments.get(room) == "exit"
                                                          for room in rooms)):
                continue
            by_zone.setdefault(zones.pop(), []).append(((x, y, z), number))
        # Taken in turns from the zones, so that every zone gets doors of its own before the cap.
        candidates = [candidate for row in zip_longest(*(by_zone[zone] for zone in sorted(by_zone))) for candidate in row if candidate is not None]

        # v0.6.4: the ways round the traps' zones (maplib.zone_way_round) must not go through a door of the seed — on the
        # floor as the dressing leaves it.
        walks = self.dressed_edges()
        trap_zones = []
        for name, entry in sorted(m.objects.items()):
            trap_kind = maplib.trap_place_kind(name)
            if trap_kind in maplib.TRAP_CREEP:
                place = tuple(entry["pos"])
                trap_zones.append((place, maplib.trap_zone(m, trap_kind, place, walks)))

        def traps_kept(doors: set) -> bool:
            return all(maplib.zone_way_round(walks, zone, place, blocked=doors) for place, zone in trap_zones
                       if any(abs(place[0] - d[0]) <= 11 and abs(place[2] - d[2]) <= 11 and abs(place[1] - d[1]) <= 4 for d in doors))

        everything = list(area_zone)
        pieces_before = joined(everything, set())[0]
        zone_pieces = {zone: joined([i for i, z in area_zone.items() if z == zone], set())[0] for zone in set(area_zone.values())}
        loops_need = {dept: min(loops(dept, set()), int(want.get("loops_per_department", 0))) for dept in set(area_dept.values()) if dept}
        dead_before = dead_ends(set())
        reach_limit = max(hiding_reach(set()), int(want.get("hiding_reach", 0)))

        chosen: list[tuple[int, int, int]] = []
        closed: set[int] = set()
        for pos, number in candidates:
            if len(chosen) >= self.VARIANT_DOORS:
                break
            if any(abs(pos[0] - c[0]) + abs(pos[2] - c[2]) < self.VARIANT_SPACING and abs(pos[1] - c[1]) < 4 for c in chosen):
                continue
            trial = closed | {number}
            zone = area_zone[graph.portals[number].areas[0]]
            if joined([i for i, z in area_zone.items() if z == zone], trial)[0] != zone_pieces[zone] or joined(everything, trial)[0] != pieces_before:
                continue
            if any(loops(dept, trial) < need for dept, need in loops_need.items()):
                continue
            if not dead_ends(trial) <= dead_before or hiding_reach(trial) > reach_limit:
                continue
            if not traps_kept(set(chosen) | {pos}):
                continue
            chosen.append(pos)
            closed = trial
        for index, pos in enumerate(chosen, start=1):
            m.objects[f"door_variant_{index}"] = {"id": f"door_variant_{index}", "pos": list(pos)}

    def dressed_edges(self) -> dict:
        """
        v0.6.4: the walk graph of the plan as the dressing will leave it (furniture stands where the dresser puts it) —
        for the ways round the traps' zones, chosen before the dressing. The copy shares nothing the dresser changes with the
        plan: a lamp it lowers into a grid ceiling takes its object along (v0.8.0: the objects were shared, and where the plan
        gave a corridor another ceiling afterwards, the object hung in the air under a lamp that nothing ever lit).
        """
        import copy

        import dress
        import maplib

        shadow = copy.copy(self.m)
        shadow.cells = dict(self.m.cells)
        shadow.objects = {name: dict(entry) for name, entry in self.m.objects.items()}
        shadow.powered = set(self.m.powered)
        shadow.undressed = set(self.m.undressed)
        shadow.dressed = False
        dress.dress(shadow)
        # How high the dresser hangs each lamp: they are numbered floor by floor in that order (renumber_lamps).
        self.hung = {name: entry["pos"][1] for name, entry in shadow.objects.items() if name.startswith("lamp_")}
        graph = maplib.room_graph(shadow)
        return graph.edges if graph is not None else {}

    def patrolled_doors(self) -> set[tuple[int, int, int]]:
        """
        v0.6.4: the doors the patrols walk through — on the shortest way between each two points of a route, as a calm
        orderly finds it (plain doors only). The seed shuts none of them: a patrol keeps the way it was made for (a way
        round a shut door through furniture the orderly was not made to walk among — the screens of the recovery room —
        left one stuck there in the first runs).
        """
        from collections import deque

        import maplib

        m = self.m
        walker = maplib.Walker(m, {"none"})
        doors: set[tuple[int, int, int]] = set()
        for name, points in sorted(m.routes.items()):
            if name.startswith("crawl"):
                continue
            for index, point in enumerate(points):
                start, goal = tuple(point), tuple(points[(index + 1) % len(points)])
                if walker.height(start) is None:
                    continue
                parent: dict = {start: None}
                queue = deque([start])
                while queue:
                    cell = queue.popleft()
                    if cell == goal:
                        break
                    x, y, z = cell
                    for dx, dz in maplib.NEIGHBOURS:
                        if dx and dz and (not walker.clear((x + dx, y, z)) or not walker.clear((x, y, z + dz))):
                            continue
                        nxt = walker.step(cell, dx, dz)
                        if nxt is not None and nxt not in parent:
                            parent[nxt] = cell
                            queue.append(nxt)
                cell = goal if goal in parent else None
                while cell is not None:
                    if split(m.get(*cell))[1] == "door":
                        doors.add(cell)
                        # Stage 16: a door of a pair goes with its other leaf — a body wider than a block (the Stoker)
                        # needs both, and the walk above may have taken either.
                        doors.update(self.door_leaves(cell))
                    cell = parent[cell]
        return doors

    def door_leaves(self, cell: tuple[int, int, int]) -> list[tuple[int, int, int]]:
        """Stage 16: the other leaf of a double door (a door beside it in its plane), if the door at the cell has one."""
        x, y, z = cell
        namespace, path, props = split(self.m.get(x, y, z) or AIR)
        if path != "door" or "facing" not in props:
            return []
        fx, fz = DIRS[props["facing"]]
        return [side for side in ((x + fz, y, z + fx), (x - fz, y, z - fx)) if split(self.m.get(*side) or AIR)[1] == "door"]

    def zone_of(self, cell: tuple[int, int, int]) -> str:
        """The zone of the chain a cell belongs to (variant_doors keeps a door of the seed inside one)."""
        return zone_of(cell)

    def room_at(self, pos: tuple[int, int, int]) -> str | None:
        x, y, z = pos
        best = None
        for room, (base, x1, z1, x2, z2) in self.m.rooms.items():
            if x1 <= x <= x2 and z1 <= z <= z2 and base < y <= base + H:
                area = (x2 - x1 + 1) * (z2 - z1 + 1)
                if best is None or area < best[0]:
                    best = (area, room)
        return best[1] if best else None

    def chases(self) -> None:
        """
        Stage 24, the norms of balance: a second loop for a chase in the laboratory and in the morgue (doors between
        rooms side by side), and cover halfway down the main corridor of admission (a locker for the bench facing the locker there was).
        """
        self.through_door(G3, 112, 36, "south", WING_BAND[G3])
        self.through_door(B0, 111, 12, "south", WING_BAND[B0])
        self.through_door(B0, 111, 30, "south", WING_BAND[B0])
        self.m.set(35, G1 + 1, 35, AIR)
        self.piece(G1, 35, 35, "L", "north", "corridor_a_main")

    def wayfinding(self) -> None:
        """
        How a team finds its way (BIBLE, «Нормы карты»; ART, «Ориентирование»): stripes on the floor in the colour of
        the department they lead to, the letter of each department at its entrance, pointers at the forks, a plan of
        evacuation in every department, the big clock of the hall stopped at midnight; red lamps of the alarm, always
        lit and faint, at the stairs and along the way out.
        """
        g, u, t, b = G1, G2, G3, B0
        # Stripes. Ochre to the wards, blue to surgery (up stairwell B), red down to the morgue and out, grey to the
        # laboratory, green along the corridors of admission.
        self.stripe(g, "ochre", (10, 33), (44, 33), (49, 31), (50, 20), (89, 20))
        self.stripe(g, "blue", (10, 34), (44, 34), (50, 38), (52, 42), (89, 42), (93, 42), (94, 33))
        self.stripe(g, "green", (10, 30), (7, 19), (7, 15), (43, 15))
        self.stripe(g, "green", (15, 46), (15, 51), (43, 51))
        self.stripe(g, "red", (93, 44), (93, 47), (100, 46), (104, 44), (119, 44), (119, 39), (120, 39))
        self.stripe(u, "blue", (94, 33), (93, 20), (89, 20), (50, 19))
        self.stripe(u, "blue", (94, 34), (93, 42), (89, 42), (50, 42))
        self.stripe(u, "gray", (93, 20), (93, 15), (96, 8), (104, 9), (119, 9), (120, 7))
        self.stripe(t, "gray", (120, 7), (119, 10), (119, 44))
        self.stripe(b, "red", (120, 39), (119, 42), (118, 44), (99, 44), (96, 44), (90, 47), (82, 48), (79, 48), (68, 48))
        # The letters of the departments at their entrances.
        self.wall_sign(g, 6, 29, "east", "dept_a")
        self.wall_sign(g, 44, 31, "west", "dept_b", y=g + 3)
        self.wall_sign(u, 92, 35, "east", "dept_c")
        self.wall_sign(u, 104, 7, "west", "dept_d", y=u + 3)
        self.wall_sign(t, 118, 10, "east", "dept_d")
        self.wall_sign(g, 104, 43, "west", "dept_e", y=g + 3)
        self.wall_sign(b, 118, 40, "east", "dept_e")
        # The plate of the autopsy room on the concrete of the morgue corridor, where the dresser finds no bare wall.
        self.wall_sign(b, 118, 5, "east", "autopsy")
        # Pointers at the forks (v0.6.1: the one to the stairs over the plate of the storeroom, not in its place).
        self.way_sign(g, 94, 21, "west", "stairs", (95, 33), y=g + 3)
        self.way_sign(g, 94, 41, "west", "stairs", (95, 33))
        self.way_sign(g, 94, 41, "west", "morgue", (95, 46), y=g + 3)
        self.way_sign(u, 94, 21, "west", "lab", (93, 13))
        self.way_sign(b, 118, 41, "east", "exit", (117, 44), y=b + 3)
        # The plans of evacuation with their red dot. v0.6.1 (Issue #20): each is an object of the map — read, it says
        # where one is and where the stairs and the way out are (the trial's script, objects evac_*).
        for name, base, x, z, facing in (("evac_a", g, 20, 14, "south"), ("evac_b", g, 53, 18, "south"), ("evac_c", u, 55, 18, "south"),
                                         ("evac_d", t, 118, 20, "east"), ("evac_e", b, 118, 30, "east"), ("evac_archive", u, 28, 29, "north")):
            self.wall_poster(base, x, z, facing, "evacuation")
            self.m.object(name, x, base + 2, z, None, "trial.polnoch.white_hospital.object.evacuation")
        # The big clock of the reception hall, over the doors in from the street.
        self.wall_poster(g, 6, 34, "east", "clock", y=g + 6)
        # The red lamps: before the doors of the stairwells, along the way out.
        for base, x, z in ((g, 94, 33), (u, 94, 33), (g, 120, 39), (b, 120, 39), (u, 120, 7), (t, 120, 7), (b, 120, 44), (b, 99, 44),
                           (b, 90, 47), (b, 78, 48), (b, 72, 48)):
            self.guide_lamp(base, x, z)
        # v0.6.1 (stage 24, part 2): the landmark of the laboratory — at the end of its long corridor a window with its
        # glass gone, the polar night behind the bars, snow blown in on the floor. Seen down the whole corridor.
        self.broken_window(t, 119, 47)
        self.m.landmarks = [("clock", (6, g + 6, 33)), ("winter_garden", (50, g + 1, 31)), ("courtyard", (69, g + 1, 31)),
                            ("broken_window", (119, t + 2, 46)),
                            ("boiler", (89, b + 1, 44)), ("fridges", (111, b + 1, 20)), ("freight_gate", (67, b + 1, 48))]

    def broken_window(self, base: int, x: int, z: int) -> None:
        """A broken window in the outer wall at (x, z) — the wall block itself, two high — and the snow blown in under it:
        deeper at the wall, a layer further in."""
        m = self.m
        for y, part in ((base + 2, "lower"), (base + 3, "upper")):
            if kind(m.get(x, y, z)) != "full":
                raise ValueError(f"the broken window at {(x, y, z)}: no wall there but {m.get(x, y, z)}")
            m.set(x, y, z, f"polnoch:window[kind=broken,part={part}]")
            m.undressed.add((x, y, z))
        inward = -1 if m.get(x, base + 1, z - 1) == AIR else 1
        for dx, dz, snow in ((0, 1, SNOW_DEEP), (-1, 1, SNOW), (1, 1, SNOW), (0, 2, SNOW)):
            cell = (x + dx, base + 1, z + inward * dz)
            if m.get(*cell) == AIR:
                m.set(*cell, snow)
                m.undressed.add(cell)

    def finishing(self) -> None:
        """What the plan says of itself for tools/dress.py and maplib: departments, finishes, the norms of stage 24."""
        m = self.m
        for room, (base, x1, z1, x2, z2) in m.rooms.items():
            if room not in self.departments:
                self.departments[room] = zone_of(((x1 + x2) // 2, base + 1, (z1 + z2) // 2))
        m.departments = dict(self.departments)
        m.places = dict(self.places)
        # The wards and the operating rooms have numbers on their doors.
        m.finishes.update({"ward_1": "hospital_ward_1", "ward": "hospital_ward_2", "ward_3": "hospital_ward_3",
                           "operating_1": "hospital_operating_1", "operating_2": "hospital_operating_2"})
        m.norms = dict(NORMS)

    def build(self) -> MapPlan:
        self.paste_block()
        self.remake_admission()
        self.rebuild_wards()
        self.rebuild_surgery()
        self.scenario_objects()
        self.wing_shell()
        self.tunnel_shell()
        self.wing_ground_and_upper()
        self.laboratory_floor()
        self.basement()
        self.lift()
        self.wing_traps()
        self.block_traps()
        self.block_enemies()
        self.wing_enemies()
        self.refresh_doors()
        self.stories()
        self.chases()
        self.trap_places()
        self.wayfinding()
        self.hospital_trap_places()
        self.renumber_lamps()
        self.finishing()
        self.variant_doors()
        self.number_rooms()
        self.name_rooms()
        return self.m

    def number_rooms(self) -> None:
        """v0.6.4: the number of every room that has one (`numbered`), in its department: FIXED_NUMBERS first, then floor by
        floor, from the north and the west."""
        m = self.m
        numbers: dict[str, int] = {}
        for dept in sorted({d for d in m.departments.values() if d in DEPARTMENT_TAGS and d != "exit"}):
            rooms = [room for room, d in m.departments.items() if d == dept and room in m.rooms and numbered(room)]
            taken = {FIXED_NUMBERS[room] for room in rooms if room in FIXED_NUMBERS}
            numbers.update({room: FIXED_NUMBERS[room] for room in rooms if room in FIXED_NUMBERS})
            following = (n for n in range(1, 100) if n not in taken)
            for room in sorted((room for room in rooms if room not in FIXED_NUMBERS), key=lambda r: (m.rooms[r][0], m.rooms[r][2], m.rooms[r][1], r)):
                numbers[room] = next(following)
        m.numbers = numbers

    def name_rooms(self) -> None:
        """
        v0.6.1: every room gets its name of ROOM_NAMES after the tag of its department; no room goes nameless, no two
        rooms are called the same, and no name is wider than the team's panel shows whole.
        """
        missing = sorted(room for room in self.m.rooms if room not in ROOM_NAMES)
        stale = sorted(room for room in ROOM_NAMES if room not in self.m.rooms)
        if missing or stale:
            raise ValueError(f"ROOM_NAMES: rooms without a name {missing}, names of no room {stale}")
        names = {}
        for room in self.m.rooms:
            ru, en = DEPARTMENT_TAGS[self.m.departments[room]]
            body_ru, body_en = ROOM_NAMES[room]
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

    def renumber_lamps(self) -> None:
        """The lamps of each power section numbered again in the order of their places (the wiping left gaps)."""
        m = self.m
        for floor in SECTION.values():
            prefix = f"lamp_{floor}_"
            lamps = sorted((self.hung.get(name, entry["pos"][1]), entry["pos"][2], entry["pos"][0], name) for name, entry in m.objects.items()
                           if name.startswith(prefix))
            entries = [m.objects.pop(name) for *_, name in lamps]
            for index, entry in enumerate(entries, start=1):
                name = f"{prefix}{index}"
                entry["id"] = name
                m.objects[name] = entry
            self.section_lamps[floor] = len(entries)

    def stories(self) -> None:
        """
        Stage 23: small stories told by things, where the sample rooms and the ways of the players pass — what happened
        here before the subjects came. tools/dress.py leaves them as they are (MapPlan.undressed); a solid thing stands
        on no way, spawn, search point, door front or hiding spot front (dress.context knows them).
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

        b, g = B0 + 1, G1 + 1
        # The morgue: a gurney went over on its side by the cold room's south doors, its IV stand with it; something was
        # dragged out through the door, and the papers of the round lie where they fell.
        put(108, b, 26, "polnoch:fallen_gurney[facing=east]", solid=True)
        put(109, b, 27, "polnoch:iv_stand[facing=east,fallen=true]", solid=True)
        for x in range(110, 116):
            put(x, b, 26, "polnoch:floor_mark[facing=east,mark=drag]")
        put(107, b, 27, "polnoch:floor_mark[facing=north,mark=papers]")
        put(110, b, 27, "polnoch:floor_mark[facing=west,mark=stain]")
        # The isolation ward was held from inside: a cabinet and a desk against its door, pushed aside since — the boards
        # were nailed on from the gallery. The scratches of the furniture before the door.
        put(86, g, 15, "polnoch:steel_cabinet[facing=north,half=lower]", solid=True)
        put(86, g + 1, 15, "polnoch:steel_cabinet[facing=north,half=upper]", solid=True)
        put(88, g, 15, "polnoch:desk[facing=north]", solid=True)
        put(87, g, 14, "polnoch:floor_mark[facing=south,mark=scratches]")
        # Outside, by the boards, a note in pencil: «НЕ ШУМИ».
        for part, x in enumerate((84, 85, 86)):
            put(x, g + 1, 18, f"polnoch:sign[facing=south,part={part},text=note_quiet]")
        # The reception, in sight of the start: «ОНИ ВИДЯТ СВЕТ» on the east wall.
        for part, z in enumerate((26, 27, 28, 29)):
            put(24, g + 1, z, f"polnoch:sign[facing=west,part={part},text=note_light]")


def build_white_hospital() -> MapPlan:
    return WhiteHospital().build()


def room_names() -> dict[str, tuple[str, str]]:
    """Room ids with their names in Russian and English, for the lang files."""
    hospital = WhiteHospital()
    hospital.build()
    return hospital.names


# --- The logic of the zones ---------------------------------------------------------------------------------------

def zone_of(cell: tuple[int, int, int]) -> str:
    """Which zone a cell belongs to: a, b, c (the block), d (the laboratory: the wing above the ground floor), e (the
    morgue and the tunnel, and the wing's ground floor that leads down there), exit."""
    x, y, z = cell
    if y <= B0 + H:
        return "exit" if x <= 70 else "e"
    if x >= WING_X1:
        return "e" if y <= G1 + H else "d"
    if STAIRS_B[0] <= x <= STAIRS_B[2] and STAIRS_B[1] <= z <= STAIRS_B[3]:
        return "c"
    if y <= G1 + H:
        return "a" if x <= ZONE_WALL_X else "b"
    if x <= MEZZANINE[2] and MEZZANINE[1] - 1 <= z <= MEZZANINE[3]:
        return "a"
    return "c"


def check_zones(plan: MapPlan, seeded: bool = True) -> list[str]:
    """
    The chain of the zones, played on the plan: what each stage of the scenario opens, and that a lock pick never
    opens the way forward.

    * before the power only zone A; with the gate open, A and B; with the key card, C as well — but not the head's
      office (its code lock) and not the wing (its passage opens for the samples);
    * the fuses, the switchboard and its breaker in A; the key card in B; the records in C; the record of the office
      behind its door; the sample case in C; the analyzer, the hand wheel, the winch and its brake in D; the way out
      only behind the lift; the ladder of the service shaft from the machine room down to the pit (v0.6.1);
    * nothing on the way is reached only with a lock pick; every route stays in its zone.
    """
    problems: list[str] = []
    start = tuple(plan.spawns[0][:3])
    picks = {"none", "boarded", "locked", "bolted"}

    def cells_of(*names: str) -> set:
        out = set()
        for name in names:
            x, y, z = plan.objects[name]["pos"]
            out |= {(x, y, z), (x, y + 1, z)}
        return out

    gate = cells_of("gate_north", "gate_south")
    office = cells_of("door_office")
    wing = cells_of("door_wing_upper")
    lift = cells_of("lift_top_door")
    down = cells_of("lift_bottom_door", "door_wing_lower")

    def allowed(cells: dict, zones: set[str], what: str) -> None:
        strays = sorted(cell for cell in cells if kind(plan.get(*cell)) != "door" and zone_of(cell) not in zones)
        if strays:
            problems.append(f"{what}: {len(strays)} cells outside zones {sorted(zones)} are reached, the first at {list(strays[0])}")

    def walk(opened: set, doors: set[str] = frozenset(picks), one_way: bool = True) -> dict:
        return Walker(plan, set(doors), opened=opened, one_way=one_way).reach(start)

    dark = walk(set())
    powered = walk(gate)
    carded = walk(gate, picks | {"keycard"})
    coded = walk(gate | office, picks | {"keycard"})
    upstairs = walk(gate | office | wing, picks | {"keycard"})
    allowed(dark, {"a"}, "before the power")
    allowed(powered, {"a", "b"}, "with the power on")
    allowed(carded, {"a", "b", "c"}, "with the key card")
    allowed(upstairs, {"a", "b", "c", "d"}, "with the passage to the laboratory open")
    if any(cell in carded for cell in office):
        problems.append("the head's office is open with the key card alone")
    if not any(zone_of(cell) == "d" for cell in upstairs):
        problems.append("the passage to the laboratory leads nowhere")

    def near(cells: dict, pos) -> bool:
        return reaches_block(cells, tuple(pos))

    def slots(group: str, cells: dict, without: dict | None, what: str) -> None:
        if not plan.slots.get(group):
            problems.append(f"no slots {group}")
        for slot in plan.slots.get(group, []):
            if not near(cells, slot):
                problems.append(f"slot {group} {slot} is not reached {what}")
            if without is not None and near(without, slot):
                problems.append(f"slot {group} {slot} is reached too early")

    slots("fuse", dark, None, "before the power")
    slots("keycard", powered, dark, "with the power on")
    slots("record", carded, powered, "with the key card")
    slots("office_record", coded, carded, "with the office open")
    slots("samples", carded, powered, "with the key card")
    for name in ("fuse_box_1", "fuse_box_2", "fuse_box_3", "breaker_ground"):
        if not reaches_block(dark, tuple(plan.objects[name]["pos"]), 4.5):
            problems.append(f"{name} is not reached before the power")
    for name, cells, without in (("analyzer", upstairs, carded), ("breaker_lab", upstairs, carded), ("breaker_upper", carded, powered)):
        if not reaches_block(cells, tuple(plan.objects[name]["pos"]), 4.5):
            problems.append(f"{name} is not reached when it should be")
        if reaches_block(without, tuple(plan.objects[name]["pos"]), 4.5):
            problems.append(f"{name} is reached too early")
    # v0.6.1: the winch and its brake are in the machine room off the landing of the laboratory stairs, the hand wheel
    # lies on the laboratory floor: all of them are reached once the passage to the laboratory is open, none before.
    for name in ("winch", "lift_brake"):
        pos = tuple(plan.objects[name]["pos"])
        if not reaches_block(upstairs, pos, 3.2) or reaches_block(carded, pos, 3.2):
            problems.append(f"{name} is not reached with the laboratory, or is reached before it")
    slots("handwheel", upstairs, carded, "with the passage to the laboratory open")
    in_lift = walk(gate | office | wing | lift, picks | {"keycard"})
    if any(zone_of(cell) in ("e", "exit") for cell in in_lift):
        problems.append("the morgue is reached before the lift goes down")
    everything = walk(gate | office | wing | lift | down, picks | {"keycard"})
    if not any(zone_of(cell) == "exit" for cell in everything):
        problems.append("the way out is not reached when the lift is down")
    # The service shaft: under the hatch a ladder all the way down, two blocks of air at its foot over the floor of the
    # pit, and the pit is reached from the morgue (whoever climbs down walks out).
    hx, hy, hz = plan.objects["shaft_hatch"]["pos"]
    rungs = [y for y in range(hy - 1, 0, -1) if split(plan.get(hx, y, hz))[1] == "ladder"]
    foot = (hx, rungs[-1] - 2, hz) if rungs else None
    if not rungs or rungs[0] != hy - 1 or rungs != list(range(hy - 1, rungs[-1] - 1, -1)):
        problems.append(f"the ladder under the hatch at {[hx, hy, hz]} does not go down unbroken")
    elif plan.get(*foot) != AIR or plan.get(hx, foot[1] + 1, hz) != AIR or kind(plan.get(hx, foot[1] - 1, hz)) != "full" or foot not in everything:
        problems.append(f"the foot of the ladder {list(foot)} is no place to step off and walk out")
    no_picks = Walker(plan, {"none", "boarded", "keycard"}, opened=gate | office | wing | lift | down).reach(start)
    missed = sorted(cell for cell in everything if cell not in no_picks and kind(plan.get(*cell)) != "door")
    if missed:
        problems.append(f"{len(missed)} cells are reached with a lock pick only, the first at {list(missed[0])}")
    for (x, y, z), state in plan.cells.items():
        props = split(state)[2]
        if kind(state) == "door" and props.get("half") == "lower" and props.get("lock") == "bolted":
            if (x, y, z) not in carded:
                problems.append(f"the bolted door at {x} {y} {z} is never reached from its lock")
            if (x, y, z) in dark:
                problems.append(f"the bolted door at {x} {y} {z} is picked too early")
    for name, points in plan.routes.items():
        zones = {zone_of(tuple(point)) for point in points}
        if len(zones) != 1:
            problems.append(f"route {name} walks through zones {sorted(zones)}")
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
    if len(plan.slots.get("office_record", [])) < 2 or len(plan.slots.get("samples", [])) < 3:
        problems.append(f"too few slots: {dict((group, len(cells)) for group, cells in plan.slots.items())}")
    if seeded:
        problems.extend(check_seed_doors(plan))
    for door in ("lift_top_door", "lift_bottom_door"):
        x, y, z = plan.objects[door]["pos"]
        facing = split(plan.get(x, y, z))[2].get("facing", "east")
        dx, dz = DIRS[facing]
        cabin_side = (x + dx, y, z + dz) if plan.get(x + dx, y, z + dz) == AIR and (x + dx, y, z + dz) in plan_cells_of_zone(plan, door) else None
        landing = (x - dx, y, z - dz) if cabin_side is not None else (x + dx, y, z + dz)
        ways = 0
        for ex, ez in DIRS.values():
            cell = (landing[0] + ex, landing[1], landing[2] + ez)
            if cell == (x, y, z):
                continue
            if plan.get(*cell) == AIR and plan.get(cell[0], cell[1] + 1, cell[2]) == AIR:
                ways += 1
        if ways < 2:
            problems.append(f"the landing of {door} at {list(landing)} has {ways} way(s) out")
    return problems


def check_seed_doors(plan: MapPlan, zones=None) -> list[str]:
    """
    v0.6.4: the doors of the seed (door_variant_*) all shut at once — walled up here, harder than any lock — and the whole
    plan checked again (maplib.validate: the chain of the zones — `zones`, the hospital's by default —, every task, slot and
    patrol in reach, the length of the ways, the norms). Only the trap places over the walled doors are let be: a round
    hangs nothing over a door it shut.
    """
    import copy

    import maplib

    doors = [tuple(entry["pos"]) for name, entry in sorted(plan.objects.items()) if name.startswith("door_variant_")]
    if not doors:
        return []
    shut = copy.copy(plan)
    shut.cells = dict(plan.cells)
    chain = zones if zones is not None else check_zones
    shut.checks = [lambda sealed: chain(sealed, seeded=False)]
    over: set[tuple[int, int, int]] = set()
    for x, y, z in doors:
        namespace, path, props = split(plan.get(x, y, z))
        if path != "door" or props.get("half") != "lower" or props.get("lock", "none") != "none":
            return [f"the door of the seed at {[x, y, z]} is no plain door"]
        shut.cells[(x, y, z)] = WALL_HIGH
        shut.cells[(x, y + 1, z)] = WALL_HIGH
        over.update((x + dx, y + 2, z + dz) for dx, dz in DIRS.values())
    problems = []
    for problem in maplib.validate(shut):
        place = re.search(r"the (?:bell|spring_door)'s place \[(-?\d+), (-?\d+), (-?\d+)\] is not over a door", problem)
        if place and tuple(int(v) for v in place.groups()) in over:
            continue
        problems.append(f"with every door of the seed shut: {problem}")
    return problems


def plan_cells_of_zone(plan: MapPlan, door: str) -> set:
    """The cells of the cabin a lift door belongs to (lift_top_door: the zone lift_top)."""
    name = door[: -len("_door")]
    box = plan.zones[name]
    return {(x, y, z) for x in range(box[0], box[3] + 1) for y in range(box[1], box[4] + 1) for z in range(box[2], box[5] + 1)}
