"""«Корпус «Белый»» of stage 15 (polnoch:white_hospital): the whole hospital, the trial of Доктор Шелест.

The plan starts from the block of v0.2.0 (tools/map_white_block.py): its two floors are pasted one level up, so that a
basement fits under them, and a new east wing (x 105..131) is built beside them. The map is 132 x 21 x 68 blocks:

    level        y (floor block)   what is there
    basement     0                 the morgue under the wing, the freight tunnel west under the block, the way out
    ground       5                 zones A «Приёмное отделение» and B «Стационар» of the block; the wing's service door
    upper        10                zone C «Оперблок и архив»; the passage into the wing and the laboratory stairs
    top          15                zone D «Лаборатория»: the third floor of the wing, the lift down to the morgue

The scenario opens the way forward, as in the block; a lock pick never does:

    1 «Обход»       three fuses from zone A into the three fuse boxes of the switchboard: each lights one floor (a power
                    section of the trial); all three open the gate into zone B
    2 «Картотека»   the key card in zone B opens stairwell B up to zone C; two medical records in the archive, the third
                    in the head's office behind a code lock (the code is in the nurses' duty log, zone B)
    3 «Процедура»   the sample case from an operating room of zone C up to the analyzer of the laboratory: the passage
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

from maplib import (AIR, CORRIDOR, DIRS, ROOM, SLAB, STEP, STEP_SLAB, TILE, WALL_HIGH, WOOD, MapPlan, Walker, bulb, door_state, kind,
                    reaches_block, split)
import map_white_block
from map_white_block import BARREL, BARS_X, WhiteBlock

# The levels: the y of the floor blocks; rooms are four blocks of air above them.
B0, G1, G2, G3, ROOF = 0, 5, 10, 15, 20
H = 4
# The block of v0.2.0 goes up by this much.
DY = 5
SX, SY, SZ = 132, ROOF + 1, 68
# The wing: its west wall is the east wall of the block, its corridor runs north–south.
WING_X1, WING_X2, WING_Z2 = 105, 131, 47
CORRIDOR_X = (118, 120)
# The band of the walls of each level of the wing (the block keeps its own: cyan A, yellow B, light grey C).
# Stage 23: the paint of each floor of the wing at the foot of its walls (tools/dress.py carries it up the wall).
WING_BAND = {B0: "zone:paint_gray", G1: "zone:paint_ochre", G2: "zone:paint_blue", G3: "zone:paint_green"}
LEVEL_NAMES = {B0: ("подвал", "basement"), G1: ("1 этаж", "ground floor"), G2: ("2 этаж", "upper floor"), G3: ("3 этаж", "third floor")}
# Lamps on the power line by level: the trial's power sections light and darken them as groups.
SECTION = {G1: "g", G2: "u", G3: "t"}
GURNEY = "polnoch:gurney[facing={facing}]"
IV_STAND = "polnoch:iv_stand[facing={facing},fallen=false]"
LECTERN = "minecraft:lectern[facing={facing},has_book=true,powered=false]"
OBSERVER = "minecraft:observer[facing={facing},powered=false]"
NIGHT = "oxidized_"


class WhiteHospital(WhiteBlock):
    """The plan of the hospital. Coordinates are x (west to east) and z (north to south); a level is its base y."""

    def __init__(self) -> None:
        super().__init__()
        m = MapPlan("polnoch:white_hospital", SX, SY, SZ)
        m.floors = [("basement", B0), ("ground", G1), ("upper", G2), ("top", G3)]
        m.height = H
        m.minimum = {"rooms": 85, "hiding_spots": 280, "floors": 4, "vent_holes": 9, "containers": 135, "tripwire_places": 85,
                     "search_points": 280}
        m.zoned = True
        m.checks = [check_zones]
        self.m = m
        self.section_lamps = {floor: 0 for floor in SECTION.values()}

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
                # Every lamp of the block goes into the power section of its floor; the hall, two floors high, is the
                # ground floor's.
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
        # The laboratory of the block is the instrument room here: «Лаборатория» is the room of the analyzer upstairs, and
        # two rooms of one name sent the players of v0.3.0 with the samples into the wrong one.
        self.names["laboratory"] = ("Инструментальная", "Instrument room")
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
        """The furniture of the block, and two pieces of stage 15: g a gurney, i an IV stand."""
        m = self.m
        if code in "gi":
            if m.get(x, base + 1, z) != AIR:
                raise ValueError(f"{room}: '{code}' at {x} {z} lands on {m.get(x, base + 1, z)}")
            if (x, base, z) in self.keep_free:
                raise ValueError(f"{room}: '{code}' at {x} {z} stands in a doorway")
            m.set(x, base + 1, z, (GURNEY if code == "g" else IV_STAND).format(facing=facing))
            return
        super().piece(base, x, z, code, facing, room)

    # --- What the plan changes in the block ------------------------------------------------------------------------------

    def remake_block(self) -> None:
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
        m.object("duty_log", 78, g + 1, 22, LECTERN.format(facing="west"), "trial.polnoch.white_hospital.object.duty_log")
        for x in (39, 41):
            m.slot("office_record", x, u + 2, 42)
        # The orderly of the archive no longer walks into the office.
        route = m.routes["c_west"]
        at = next(i for i, point in enumerate(route) if point == [40, u + 1, 39])
        del route[at:at + 2]

        # The sample case lies on a counter of an operating room, intensive care or the scrub room.
        for x, z in ((50, 21), (70, 25), (79, 1), (61, 1)):
            m.slot("samples", x, u + 2, z)

        # Notes by the people who worked here (the scenario has them read nothing; they tell the story).
        m.object("note_1", 42, g + 1, 40, LECTERN.format(facing="west"), "trial.polnoch.white_hospital.object.note")
        m.object("note_2", 32, u + 1, 45, LECTERN.format(facing="north"), "trial.polnoch.white_hospital.object.note")

        # Gurneys along the walls of the wide corridors and the wards, IV stands by the beds.
        for x, y, z, facing in ((51, g + 1, 31, "south"), (79, g + 1, 35, "north"), (94, g + 1, 23, "west"), (48, u + 1, 44, "west"),
                                (69, u + 1, 31, "south"), (94, u + 1, 44, "west"), (53, g + 1, 52, "north")):
            self.place(x, y, z, GURNEY.format(facing=facing))
        for x, y, z in ((51, g + 1, 3), (69, g + 1, 9), (51, g + 1, 21), (69, g + 1, 27), (74, u + 1, 3), (88, u + 1, 12),
                        (74, u + 1, 17), (88, u + 1, 27), (54, u + 1, 25), (66, u + 1, 21)):
            self.place(x, y, z, IV_STAND.format(facing="south"))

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
        """The freight tunnel under the block: walls round it, the floor slab of the block is its ceiling."""
        m = self.m
        m.fill(64, B0, 42, WING_X1 - 1, B0, 46, SLAB)
        m.fill(64, B0 + 1, 42, WING_X1 - 1, B0 + 1, 46, WING_BAND[B0])
        m.fill(64, B0 + 2, 42, WING_X1 - 1, B0 + H, 46, WALL_HIGH)

    def level_name(self, base: int) -> tuple[str, str]:
        return LEVEL_NAMES[base]

    def stairwell_between(self, name: str, x0: int, z0: int, low: int, high: int, ru: str, en: str) -> None:
        """
        The stairwell of the block (WhiteBlock.stairwell) between any two levels five blocks apart: nine blocks wide
        (x0..x0+8), thirteen long (z0..z0+12), the strip of floor on its west side, the flights of half steps, the landing,
        the wall, the pier and the railings that keep everybody on the steps.
        """
        m = self.m

        def at(u: int, v: int) -> tuple[int, int]:
            return x0 + u, z0 + v

        (low_ru, low_en), (high_ru, high_en) = self.level_name(low), self.level_name(high)
        self.room(f"{name}_lower", low, x0, z0, x0 + 8, z0 + 12, f"{ru}, {low_ru}", f"{en}, {low_en}", SLAB)
        self.room(f"{name}_upper", high, x0, z0, x0 + 8, z0 + 12, f"{ru}, {high_ru}", f"{en}, {high_en}", SLAB)

        def column(u: int, v: int, top: float) -> None:
            x, z = at(u, v)
            whole = int(top)
            if whole >= 1:
                m.fill(x, low + 1, z, x, low + whole, z, STEP)
            first = low + whole + 1
            if top > whole:
                m.set(x, first, z, STEP_SLAB)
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
            m.set(x, high + 1, z, BARS_X)
        for u in (7, 8):
            x, z = at(u, 10)
            m.set(x, high + 1, z, BARS_X)
        x, z = at(7, 0)
        m.fill(x, low + 1, z, x, low + 2, z, BARREL)
        x, z = at(8, 0)
        self.niches += 1
        m.zone(f"niche_{self.niches}", x, low + 1, z, x, low + 2, z)
        # The night lights of both levels: over the strip, and (stage 23: dim, not faint) over the lobby at the foot of the
        # flights, so a stairwell reads as one from its landing while the flights go up into the dark.
        for base in (low, high):
            x, z = at(1, 6)
            self.night_light(x, base + H, z)
            x, z = at(5, 11)
            self.night_light(x, base + H, z)
            self.points(base, at(1, 2), at(1, 10), at(5, 11), at(5, 1))

    def lift(self) -> None:
        """
        The lift: a shaft of walls through the wing (x 121..125, z 17..21), a cabin of three by three at the top and at
        the bottom (zones lift_top and lift_bottom, the same cells fifteen blocks apart). The winch is in the top cabin;
        the script moves whoever is in it down when the winch is turned.
        """
        m = self.m
        for base, name, door in ((G3, "lift_top", "lift_top_door"), (B0, "lift_bottom", "lift_bottom_door")):
            ru, en = ("Кабина лифта, 3 этаж", "Lift cabin, third floor") if base == G3 else ("Кабина лифта, морг", "Lift cabin, morgue")
            self.room(name, base, 122, 18, 124, 20, ru, en, "zone:floor_metal")
            m.zone(name, 122, base + 1, 18, 124, base + H, 20)
            self.door(base, 121, 19, "east", "sealed", "left", door)
            self.night_light(123, base + H, 19, sort="weathered_")
        m.object("winch", 124, G3 + 1, 19, "minecraft:grindstone[face=floor,facing=west]", "trial.polnoch.white_hospital.object.winch")
        m.set(124, B0 + 1, 19, "minecraft:grindstone[face=floor,facing=west]")

    def wing_ground_and_upper(self) -> None:
        """The two levels of the wing the scenario only passes through: a passage from the block and the stairs."""
        m = self.m
        # Ground floor: from the lavatory of zone B (the door the script opens when the lift is down) to the morgue stairs.
        self.corridor("wing_passage_lower", G1, 106, 43, 117, 45, "Переход в морг", "Passage to the morgue")
        self.corridor("wing_corridor_lower", G1, 118, 33, 120, 46, "Служебный коридор флигеля", "Service corridor of the wing")
        self.door(G1, 105, 44, "east", "sealed", "left", "door_wing_lower")
        self.stairwell_between("stairs_morgue", 122, 33, B0, G1, "Лестница в морг", "Morgue stairs")
        self.door(G1, 121, 39, "east")
        self.furnish("wing_passage_lower", north="108:b 112:g", south="110:C 115:b", points=((108, 44), (115, 44)), lamps=[(111, 44)])
        self.furnish("wing_corridor_lower", west="35:b", east="42:i", points=((119, 35), (119, 45)), lamps=[(119, 38)])
        # Upper floor: from the security room of zone C (the door the script opens for the samples) to the lab stairs.
        self.corridor("wing_passage_upper", G2, 106, 8, 117, 10, "Переход в лабораторию", "Passage to the laboratory")
        self.corridor("wing_corridor_upper", G2, 118, 1, 120, 15, "Коридор флигеля, 2 этаж", "Wing corridor, upper floor")
        self.door(G2, 105, 9, "east", "sealed", "left", "door_wing_upper")
        self.stairwell_between("stairs_lab", 122, 1, G2, G3, "Лестница в лабораторию", "Laboratory stairs")
        self.door(G2, 121, 7, "east")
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
        for x, z, facing in ((117, 5, "east"), (117, 15, "east"), (117, 23, "east"), (117, 32, "east"), (117, 41, "east"),
                             (121, 7, "east"), (121, 27, "east"), (121, 35, "east"), (121, 42, "east")):
            self.door(t, x, z, facing)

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
        """The morgue under the wing and the freight tunnel out under the block."""
        m = self.m
        b = B0
        self.corridor("corridor_morgue", b, 118, 1, 120, 46, "Коридор морга", "Morgue corridor")
        self.room("autopsy", b, 106, 1, 116, 11, "Секционная", "Autopsy room", TILE)
        self.room("morgue", b, 106, 13, 116, 29, "Морг — холодильная камера", "Morgue cold room", TILE)
        self.room("morgue_office", b, 106, 31, 116, 40, "Кабинет патологоанатома", "Pathologist's office", WOOD)
        self.room("morgue_store", b, 122, 1, 130, 15, "Склад морга", "Morgue store")
        self.room("morgue_receiving", b, 122, 23, 130, 31, "Приёмная морга", "Morgue receiving room", TILE)
        self.corridor("freight_tunnel", b, 70, 43, 117, 45, "Грузовой тоннель", "Freight tunnel")
        self.room("freight_gate", b, 66, 43, 69, 45, "Грузовые ворота", "Freight gate", "zone:floor_concrete")
        m.zone("exit", 66, b + 1, 43, 69, b + H, 45)
        for x, z, facing in ((117, 6, "east"), (117, 17, "east"), (117, 25, "east"), (117, 35, "east"), (121, 8, "east"),
                             (121, 27, "east"), (121, 39, "east")):
            self.door(b, x, z, facing)

        self.furnish("corridor_morgue",
                     west="9:b 30:g 41:L",
                     east="13:C 24:i 32:b",
                     points=((119, 2), (119, 12), (119, 23), (119, 30), (119, 40)),
                     lamps=[])
        for z in (4, 13, 24, 32, 41):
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
        # Stage 23: of the two tubes of the cold room the one over its south end still works (a pool of light on the
        # overturned gurney of the story), the other barely glows.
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
                     north="74:C 82:g 94:G 103:g 112:C",
                     south="78:g 88:C 99:i 108:g",
                     points=((75, 44), (85, 44), (95, 44), (105, 44), (115, 44)),
                     lamps=[])
        for x in (73, 81, 89, 97, 105, 113):
            self.night_light(x, b + H, 44, sort=NIGHT)
        self.night_light(67, b + H, 44, sort="weathered_")

    def wing_traps(self) -> None:
        for z in (12, 28, 44):
            self.tripwire(G3, 118, z, 120, z)
        for x, z in ((116, 15), (116, 23), (122, 27), (122, 42)):
            self.tripwire(G3, x, z, x, z)
        for z in (10, 22, 36):
            self.tripwire(B0, 118, z, 120, z)
        for x in (80, 92, 104):
            self.tripwire(B0, x, 43, x, 45)
        for z in (5, 11):
            self.tripwire(G2, 118, z, 120, z)
        self.tripwire(G1, 119, 44, 119, 44)

    def wing_enemies(self) -> None:
        m = self.m

        def route(name: str, base: int, *points: tuple[int, int]) -> None:
            m.routes[name] = [[x, base + 1, z] for x, z in points]

        # Orderlies of the new parts: the laboratory floor and the morgue (with the tunnel).
        route("d_lab", G3, (119, 44), (119, 30), (112, 25), (114, 14), (119, 15), (119, 5), (112, 5), (119, 5), (119, 35), (126, 35),
              (119, 35), (119, 42), (126, 44), (119, 42))
        route("e_morgue", B0, (119, 30), (119, 10), (111, 7), (119, 6), (126, 8), (119, 8), (119, 21), (111, 22), (119, 25), (126, 27),
              (119, 27), (119, 44), (96, 44), (119, 44))
        # Доктор Шелест walks these: the script sends him from one to the next as the scenario goes on.
        route("shelest_wards", G1, (93, 33), (93, 15), (76, 15), (68, 15), (66, 22), (60, 19), (54, 22), (52, 15), (47, 15), (47, 33),
              (58, 33), (76, 33))
        route("shelest_upper", G2, (93, 33), (75, 33), (60, 33), (47, 33), (47, 15), (60, 15), (66, 22), (66, 33))
        route("shelest_lab", G3, (119, 40), (119, 10), (112, 19), (119, 20))
        route("shelest_morgue", B0, (111, 9), (119, 9), (119, 40), (119, 20), (112, 21))

    def build(self) -> MapPlan:
        self.paste_block()
        self.remake_block()
        self.wing_shell()
        self.tunnel_shell()
        self.wing_ground_and_upper()
        self.laboratory_floor()
        self.basement()
        self.lift()
        self.wing_traps()
        self.wing_enemies()
        self.stories()
        return self.m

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
        # The isolation ward was held from inside: a cabinet, drums and a desk against its door, pushed aside since — the
        # boards were nailed on from the corridor. The scratches of the furniture before the door.
        put(85, g, 29, "polnoch:steel_cabinet[facing=east,half=lower]", solid=True)
        put(85, g + 1, 29, "polnoch:steel_cabinet[facing=east,half=upper]", solid=True)
        put(87, g, 29, "polnoch:drum", solid=True)
        put(87, g + 1, 29, "polnoch:bench", solid=True)
        put(88, g, 29, "polnoch:desk[facing=north]", solid=True)
        put(86, g, 28, "polnoch:floor_mark[facing=south,mark=scratches]")
        put(86, g, 27, "polnoch:floor_mark[facing=south,mark=scratches]")
        put(84, g, 28, "polnoch:floor_mark[facing=north,mark=debris]")
        # Outside, by the boards, a note in pencil: «НЕ ШУМИ».
        for part, x in enumerate((87, 88, 89)):
            put(x, g + 1, 31, f"polnoch:sign[facing=south,part={part},text=note_quiet]")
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
        return "exit" if x <= 69 else "e"
    if x >= WING_X1:
        return "e" if y <= G1 + H else "d"
    block = map_white_block.zone_of((x, y - DY, z))
    return block


def check_zones(plan: MapPlan) -> list[str]:
    """
    The chain of the zones, played on the plan: what each stage of the scenario opens, and that a lock pick never
    opens the way forward.

    * before the power only zone A; with the gate open, A and B; with the key card, C as well — but not the head's
      office (its code lock) and not the wing (its passage opens for the samples);
    * the fuses, the switchboard and its breaker in A; the key card in B; the records in C; the record of the office
      behind its door; the sample case in C; the analyzer and the winch in D; the way out only behind the lift;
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
    in_lift = walk(gate | office | wing | lift, picks | {"keycard"})
    if not reaches_block(in_lift, tuple(plan.objects["winch"]["pos"]), 3.2) or reaches_block(upstairs, tuple(plan.objects["winch"]["pos"]), 3.2):
        problems.append("the winch is not in the cabin the scenario opens")
    if any(zone_of(cell) in ("e", "exit") for cell in in_lift):
        problems.append("the morgue is reached before the lift goes down")
    # The way out, once the lift is down: everything opened (the walk from the top cabin is the lift; the plan walks
    # down the morgue stairs instead).
    everything = walk(gate | office | wing | lift | down, picks | {"keycard"})
    if not any(zone_of(cell) == "exit" for cell in everything):
        problems.append("the way out is not reached when the lift is down")
    # Without a single lock pick, all the same.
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
    # v0.5.1 («ни одна цель не становится невыполнимой»): the doors of each cabin open onto a landing with two ways out
    # at least, so one enemy in front of it never shuts the players in.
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


def plan_cells_of_zone(plan: MapPlan, door: str) -> set:
    """The cells of the cabin a lift door belongs to (lift_top_door: the zone lift_top)."""
    name = door[: -len("_door")]
    box = plan.zones[name]
    return {(x, y, z) for x in range(box[0], box[3] + 1) for y in range(box[1], box[4] + 1) for z in range(box[2], box[5] + 1)}
