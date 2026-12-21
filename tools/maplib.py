"""What every map plan of tools/gen_maps.py is made of and checked by.

A plan (MapPlan) is a grid of block states with the things a trial needs: spawns, objects, slots, zones, patrol routes,
search points, forbidden zones, places for tripwires. Because the Claude sandbox cannot run Minecraft, the game's rules
are repeated here and played on the plan before the game ever sees it:

* the way finding of the enemies (dev.polnoch.enemy.EnemyPaths: a body two blocks high, steps of at most 0.6, doors);
* block light, flooded from the lamps;
* the checks every map must pass (validate) and the pictures a person looks at instead of the game (preview).

Stage 23: a plan builds from the zone set (data/polnoch/polnoch/zone_set/<zone>.json) — a block named "zone:<role>"
is the block of that role in the plan's zone set (`MapPlan.look`), so the walls, floors and furniture of a map are the
Institute's own. The vanilla blocks a map may still hold are the functional props of the block tag polnoch:map_allowed
(levers, buttons, lecterns...): validate fails on any other. tools/dress.py then dresses the plan — the parts of the
painted walls, wear, ceilings, lamps, cladding, details and marks.
"""

from __future__ import annotations

import functools
import json
import re
import math
import sys
from collections import deque
from dataclasses import dataclass, field
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from polnoch_tools import BUILD, RESOURCES, ROOT, annotate  # noqa: E402,F401

MAPS = RESOURCES / "polnoch" / "maps"
AIR = "minecraft:air"
ZONE_SETS = RESOURCES / "data" / "polnoch" / "polnoch" / "zone_set"
ALLOWED_TAG = RESOURCES / "data" / "polnoch" / "tags" / "block" / "map_allowed.json"

# --- Blocks ----------------------------------------------------------------------------------------------

# Vanilla blocks the maps may use, by what they do to a body walking through them: "full" is a whole cube, a number
# is the height of something low to stand on, "none" has no collision, "part" is anything else (blocks the cell).
VANILLA = {
    "air": "none",
    "smooth_stone": "full", "polished_andesite": "full", "andesite": "full", "polished_diorite": "full", "diorite": "full",
    "calcite": "full", "cyan_terracotta": "full", "white_terracotta": "full", "light_gray_terracotta": "full", "gray_terracotta": "full",
    "yellow_terracotta": "full",
    "gray_concrete": "full", "light_gray_concrete": "full", "lime_concrete": "full", "white_concrete": "full", "red_concrete": "full",
    "spruce_planks": "full", "dark_oak_planks": "full", "birch_planks": "full", "bookshelf": "full", "iron_block": "full",
    "polished_deepslate": "full", "stripped_spruce_log": "full", "barrel": "full", "white_wool": "full", "note_block": "full",
    "waxed_copper_bulb": "full", "waxed_exposed_copper_bulb": "full", "waxed_weathered_copper_bulb": "full",
    "waxed_oxidized_copper_bulb": "full", "redstone_lamp": "full", "observer": "full", "smooth_quartz": "full",
    "smooth_stone_slab": "slab", "spruce_slab": "slab", "smooth_quartz_slab": "slab",
    "red_carpet": 1 / 16, "gray_carpet": 1 / 16, "green_carpet": 1 / 16, "white_carpet": 1 / 16,
    "lever": "none", "stone_button": "none", "birch_pressure_plate": "none", "heavy_weighted_pressure_plate": "none",
    "ladder": "part", "lantern": "part", "soul_lantern": "part", "cauldron": "part", "iron_bars": "part", "flower_pot": "part",
    # Полигон-0 (stage 12: moved from the mod's code to a plan).
    "white_terracotta": "full", "orange_concrete": "full", "yellow_concrete": "full", "blue_concrete": "full", "spruce_log": "full",
    "jukebox": "full", "sea_lantern": "full", "spruce_stairs": "part", "lectern": "part", "spruce_trapdoor": 3 / 16,
    # Stage 15: the winch of the lift, the colour plates of a code lock, the bands of the wing.
    "grindstone": "part",
    # Stage 24: the snow of the courtyard (a layer or two: nothing a body stops at), the dead plants of the winter garden.
    "snow": "none", "potted_dead_bush": "part",
}
# Light a block gives when it is lit (a copper bulb or a lamp with lit=true; lanterns always).
LIGHT = {
    "waxed_copper_bulb": 15, "waxed_exposed_copper_bulb": 12, "waxed_weathered_copper_bulb": 8, "waxed_oxidized_copper_bulb": 4,
    "redstone_lamp": 15, "lantern": 15, "soul_lantern": 10, "sea_lantern": 15,
}
ALWAYS_LIT = {"lantern", "soul_lantern", "sea_lantern", "slag", "embers"}
# Stage 16: the light of the fires of the foundry (dev.polnoch.foundry): a lit boiler or cupola, a full ladle, slag, embers.
FIRE_LIGHT = {"boiler": 11, "cupola": 11, "ladle": 10, "slag": 9, "embers": 8,
              # Stage 17: a lit reading lamp of the archive, the green lamp of a station of the post that is ready.
              "reading_lamp": 10, "post_station": 4}
# Blocks of objects only the script touches (lamps it lights, the bell of an alarm).
SCRIPTED = {"waxed_copper_bulb", "waxed_exposed_copper_bulb", "waxed_weathered_copper_bulb", "waxed_oxidized_copper_bulb", "redstone_lamp",
            "note_block", "lamp", "signal_lamp"}
MOD = {
    "door": "door", "locker": "hiding", "crate": "hiding", "cot": "hiding", "supply_box": "part", "nightstand": "part",
    "medicine_cabinet": "part", "strongbox": "part", "broken_glass": "none", "puddle": "none", "floor_grate": "full", "tripwire": "none",
    # Stage 15: a gurney blocks its cell (players vault it, enemies shove it away); an IV stand is only in the way of a
    # careless body (it clatters, nobody stops).
    "gurney": "part", "iv_stand": "none",
    # v0.6.1: the winch of the lift and its brake lever stand in their cells; a dial hangs on a wall.
    "winch": "part", "lift_brake": "part", "lift_dial": "none",
    # Stage 7: the traps stand on the floor without stopping anyone; a camera and its fuse panel hang on walls.
    "bear_trap": "none", "gas_valve": "none", "signal_doll": "none", "door_bell": "none", "firecracker": "none",
    "camera": "none", "camera_panel": "none",
    # Stage 23: the Institute's own blocks. Walls, floors, windows, plates, screens (the walls of niches) and the bulky
    # furniture are whole cubes; the ceiling panels, lamps, cladding, things on walls, marks, signs and posters stop
    # nobody; a radiator, bars and a bucket block their cell; a bench is stood on like a slab, a runner is a carpet.
    "painted_wall": "full", "tiled_wall": "full", "plaster_wall": "full", "concrete_wall": "full",
    "linoleum": "full", "floor_tile": "full", "terrazzo": "full", "concrete_floor": "full", "steel_floor": "full",
    "ceiling_panel": "none", "lamp": "none", "signal_lamp": "full",
    "radiator": "part", "pipes": "none", "vent_grille": "none", "wall_fixture": "none", "window": "full", "code_plate": "full",
    "floor_mark": "none", "wall_mark": "none", "cladding": "none", "sign": "none", "poster": "none", "room_number": "none",
    "table": "full", "desk": "full", "counter": "full", "operating_table": "full", "shelf": "full", "steel_cabinet": "full",
    "screen": "full", "bench": 0.5, "rug": 1 / 16, "bucket": "part", "drum": "full", "bars": "part", "step": "slab", "steel_step": "slab", "concrete_step": "slab",
    "fallen_gurney": "full",
    # v0.6.5: a curtain or a sheet stops no body, but no eye sees through it (SIGHT_STOPPERS).
    "curtain": "none",
    # Stage 16, the foundry «Ржавчина» (dev.polnoch.foundry): brick and sheet walls, the cast-iron floor and the belts in
    # it, the fronts of the fires are whole cubes; a mould flask and the ladle block their cells; a heap of coal is stood
    # on like a slab; the hook, the valves, embers and slag stop nobody.
    "brick_wall": "full", "sheet_wall": "full", "cast_iron_floor": "full", "conveyor": "full", "boiler": "full", "cupola": "full",
    "mold_part": "part", "ladle": "part", "coal_heap": 0.5, "crane_hook": "none", "steam_valve": "none", "embers": "none", "slag": "none",
    # Stage 17, the archive «Тишина» (dev.polnoch.archive): the oak and the vault, the parquet, the racks fixed and on
    # rails, the cabinets of the catalogue, a station of the post, rubble and a plan chest are whole cubes; what stands on a
    # table or on the floor blocks its cell; the tubes and a book on the floor stop nobody.
    "oak_panel": "full", "vault_wall": "full", "parquet": "full", "stack_shelf": "full", "mobile_shelf": "full", "card_cabinet": "full",
    "post_station": "full", "shelf_rubble": "full", "flat_file": "full", "reading_lamp": "part", "typewriter": "part", "globe": "part",
    "bust": "part", "book_cart": "part", "microfilm_reader": "part", "paper_stack": "part", "newspaper_rack": "part", "post_tube": "none",
    "noise_book": "none",
}
# What stops the eye of the gallery's camera besides whole blocks and doors: curtains and sheets, which stop no body
# (v0.6.5, dev.polnoch.stealth.Sight), and lockers, taller than the eye.
SIGHT_STOPPERS = {"curtain", "locker"}
# Stage 23: the light of a lamp of the Institute by its power (dev.polnoch.institute.InstituteEnums.LampPower) and of a
# lit signal lamp (SignalLampBlock.LIGHT).
LAMP_POWER = {"bright": 15, "normal": 12, "soft": 10, "dim": 8, "faint": 4}
SIGNAL_LIGHT = 10
HIDING = {"locker", "crate", "cot"}
CONTAINERS = {"supply_box", "nightstand", "medicine_cabinet", "strongbox"}
DIRS = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}


@functools.lru_cache(maxsize=None)
def split(state: str) -> tuple[str, str, dict[str, str]]:
    """'polnoch:door[facing=south,half=lower]' -> ('polnoch', 'door', {'facing': 'south', 'half': 'lower'}). Read only: cached."""
    name, _, rest = state.partition("[")
    namespace, _, path = name.partition(":")
    props: dict[str, str] = {}
    if rest:
        for pair in rest.rstrip("]").split(","):
            key, _, value = pair.partition("=")
            props[key] = value
    return namespace, path, props


@functools.lru_cache(maxsize=None)
def kind(state: str):
    """What the block does to a walking body (see VANILLA)."""
    if state.startswith("zone:"):
        state = resolve("white", state)
    namespace, path, props = split(state)
    if namespace == "minecraft" and path == "iron_trapdoor":
        # v0.6.1: the hatch of the lift's service shaft — shut and up in the floor it is floor, open it is a hole.
        if props.get("open") == "true":
            return "none"
        return "full" if props.get("half") == "top" else 3 / 16
    table = VANILLA if namespace == "minecraft" else MOD
    if path not in table:
        raise KeyError(f"block {state} is not in the tables of tools/gen_maps.py")
    value = table[path]
    if value == "slab":
        return 0.5 if props.get("type", "bottom") == "bottom" else "part"
    return value


def lamp_level(state: str) -> int:
    """The light a lamp gives when it is lit (0 for anything that is not a lamp)."""
    namespace, path, props = split(state)
    if namespace == "polnoch":
        if path == "lamp":
            return LAMP_POWER[props.get("power", "normal")]
        if path == "signal_lamp":
            return SIGNAL_LIGHT
        return FIRE_LIGHT.get(path, 0)
    return LIGHT.get(path, 0)


def is_lamp(state: str) -> bool:
    return lamp_level(state) > 0


def light_of(state: str, power: bool) -> int:
    namespace, path, props = split(state)
    if not is_lamp(state):
        return 0
    if path in ALWAYS_LIT or props.get("lit") == "true" or props.get("full") == "true" or props.get("ready") == "true":
        return lamp_level(state)
    return 0


@functools.lru_cache(maxsize=None)
def allowed_vanilla() -> frozenset[str]:
    """The vanilla blocks a map may hold (the block tag polnoch:map_allowed): functional props, nothing to build of."""
    values = json.loads(ALLOWED_TAG.read_text(encoding="utf-8"))["values"]
    return frozenset(value.partition(":")[2] for value in values if isinstance(value, str) and value.startswith("minecraft:"))


@functools.lru_cache(maxsize=None)
def zone_set(name: str) -> dict:
    """A zone set: {"palette": {role: block state}, ...} (data/polnoch/polnoch/zone_set/<name>.json)."""
    path = ZONE_SETS / f"{name}.json"
    if not path.exists():
        raise KeyError(f"no zone set {name} ({path.relative_to(ROOT)})")
    return json.loads(path.read_text(encoding="utf-8"))


def resolve(zone: str | None, state: str) -> str:
    """A block named "zone:<role>" is the block of that role in the zone set; any other name is itself."""
    if not state.startswith("zone:"):
        return state
    if zone is None:
        raise ValueError(f"{state}: the plan has no zone set")
    role = state[5:]
    palette = zone_set(zone)["palette"]
    if role not in palette:
        raise KeyError(f"zone set {zone} has no role {role}")
    return palette[role]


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
    # The floors (a name for the pictures, the y of the floor blocks) and how many blocks of air a room has.
    floors: list[tuple[str, int]] = field(default_factory=lambda: [("lower", 0), ("upper", 4)])
    height: int = 3
    # What the roadmap asks of the map at least.
    minimum: dict[str, int] = field(default_factory=lambda: {"rooms": 24, "hiding_spots": 31, "floors": 2, "vent_holes": 4})
    # Zones behind doors only the script opens: patrols need not be reachable from the spawn point (see validate).
    zoned: bool = False
    # More checks of this plan's own: functions of the plan that return a list of problems.
    checks: list = field(default_factory=list)
    # Stage 12, written to the package: cameras ({"id", "pos", "yaw", "pitch", "fov", "range"}, stage 7), fog zones
    # (name -> {"box", "density"}, stage 9) and the zone the team starts in (by default the room of the first spawn).
    cameras: list[dict] = field(default_factory=list)
    fog_zones: dict[str, dict] = field(default_factory=dict)
    start: str | None = None
    # The longest walk (cells) from the start to an objective or the exit that the validator lets through.
    max_path: int = 400
    # Stage 23: the zone set the plan builds from ("zone:<role>" blocks) and how tools/dress.py finishes its rooms
    # (room name -> finish name of dress.FINISHES, or a function of the room name).
    look: str | None = "white"
    finishes: dict[str, str] = field(default_factory=dict)
    # Cells dress.py must leave as they are (the plan's own staging), and whether the plan is dressed at all.
    undressed: set[tuple[int, int, int]] = field(default_factory=set)
    dressed: bool = False
    # Enemies do not start next to the players (CONVENTIONS): the first point of a route on the floor of the spawns is
    # farther than this from each of them, blocks across.
    start_distance: float = 24.0
    # Stage 24, not written to the file: the place of the catalogue each room is (BIBLE, «Нормы карты»), its department
    # (a letter), the landmarks seen from afar ((name, cell)) and the norms the map is held to (see `norms`; empty: none).
    places: dict[str, str] = field(default_factory=dict)
    departments: dict[str, str] = field(default_factory=dict)
    landmarks: list[tuple[str, tuple[int, int, int]]] = field(default_factory=list)
    norms: dict[str, float] = field(default_factory=dict)
    # v0.6.4 (stage 24, «номера комнат»), not written to the file: the number of each room that has one (its department
    # is `departments`); tools/dress.py hangs a number plate (polnoch:room_number) by a door of each.
    numbers: dict[str, int] = field(default_factory=dict)

    def inside(self, x: int, y: int, z: int) -> bool:
        return 0 <= x < self.sx and 0 <= y < self.sy and 0 <= z < self.sz

    def get(self, x: int, y: int, z: int) -> str:
        return self.cells.get((x, y, z), AIR)

    def set(self, x: int, y: int, z: int, state: str) -> None:
        if not self.inside(x, y, z):
            raise ValueError(f"{x} {y} {z} is outside map {self.id}")
        state = resolve(self.look, state)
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
            state = resolve(self.look, state)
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



# --- What the maps are built of ---------------------------------------------------------------------------------

# Stage 23: the roles of the zone set (resolved by MapPlan.set); the walls get their part and paint from tools/dress.py.
WALL_LOW = "zone:paint_green"
WALL_HIGH = "zone:wall"
SLAB = "zone:slab"
CORRIDOR = "zone:floor_corridor"
ROOM = "zone:floor_room"
TILE = "zone:floor_tile"
WOOD = "zone:floor_wood"
STEP = "zone:step"
STEP_SLAB = "zone:step_slab"
TABLE = "zone:table"
DESK = "zone:desk"
CABINET = "zone:cabinet"
SHELF = "zone:shelf"
COUNTER = "zone:counter"
BENCH = "zone:bench"
# The floor of the ducts: steel (loud underfoot like a grate, but «Эхо» does not list it as a trap).
GRATE = "zone:floor_metal"
# The paint of a zone, at the foot of its walls (dress.py carries it up the wall).
PAINT = {"green": "zone:paint_green", "ochre": "zone:paint_ochre", "blue": "zone:paint_blue", "gray": "zone:paint_gray"}

# The power of a lamp by the copper bulb the plans of stages 6–15 spoke of (the same light: 15, 12, 8, 4).
BULB_POWER = {"": "bright", "exposed_": "normal", "weathered_": "dim", "oxidized_": "faint"}


def bulb(sort: str, lit: bool) -> str:
    """A lamp of the Institute as bright as the copper bulb `sort` was; dress.py gives it its kind and direction."""
    return lamp_state("tube", BULB_POWER[sort], lit)


def lamp_state(kind_name: str, power: str, lit: bool, axis: str = "x") -> str:
    return f"polnoch:lamp[axis={axis},kind={kind_name},lit={'true' if lit else 'false'},power={power}]"


def door_state(facing: str, half: str, lock: str = "none", hinge: str = "left") -> str:
    return f"polnoch:door[facing={facing},half={half},hinge={hinge},lock={lock}]"

# --- The game's rules, repeated -----------------------------------------------------------------------------

# Every lock a player gets through sooner or later (the script, a key card, a lock pick).
ANY_LOCK = {"none", "boarded", "keycard", "sealed", "locked", "bolted"}
MAX_STEP = 0.6
MAX_DROP = 3
# The deepest drop a map leaves open to those who walk it (the rules allow MAX_DROP; see validate).
MAX_WALK_DROP = 1.5
NEIGHBOURS = [(1, 0), (-1, 0), (0, 1), (0, -1), (1, 1), (1, -1), (-1, 1), (-1, -1)]


class Walker:
    """
    dev.polnoch.enemy.EnemyPaths over a plan. `doors`: which locks let the walker through; `opened`: cells of doors
    the script has opened whatever their lock; with `one_way`, a bolted door lets the walker in from its front only
    (the side its lock hangs on) — and once it is in, the door is open for good.
    """

    def __init__(self, plan: MapPlan, doors: set[str], opened: set[tuple[int, int, int]] | None = None, one_way: bool = False) -> None:
        self.plan = plan
        self.doors = doors
        self.opened = opened or set()
        self.one_way = one_way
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
            return props.get("open") == "true" or props.get("lock", "none") in self.doors or pos in self.opened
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
        nxt = self.walk(cell, dx, dz)
        if nxt is not None and self.one_way and not self.from_front(cell, nxt):
            return None
        return nxt

    def from_front(self, cell: tuple[int, int, int], nxt: tuple[int, int, int]) -> bool:
        """A bolted door is entered from the side it faces only (dev.polnoch.door.Doors#inFront)."""
        state = self.plan.get(*nxt)
        if kind(state) != "door":
            return True
        props = split(state)[2]
        if props.get("lock") != "bolted" or nxt in self.opened:
            return True
        fx, fz = DIRS[props["facing"]]
        return (cell[0] - nxt[0], cell[2] - nxt[2]) == (fx, fz)

    def walk(self, cell: tuple[int, int, int], dx: int, dz: int) -> tuple[int, int, int] | None:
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

    def reach(self, start: tuple[int, int, int], goal: tuple[int, int, int] | None = None) -> dict[tuple[int, int, int], int]:
        """Every cell the walker gets to from `start`, with the number of steps; with a `goal`, the search stops there."""
        if self.height(start) is None:
            raise ValueError(f"nobody can stand at {start}")
        seen = {start: 0}
        queue = deque([start])
        while queue:
            cell = queue.popleft()
            if cell == goal:
                break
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
        if is_lamp(state):
            if path in ALWAYS_LIT or props.get("lit") == "true" or props.get("full") == "true" or (power and pos in plan.powered):
                level = lamp_level(state)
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


def reaches_block(cells, pos: tuple[int, int, int], reach: float = 3.2) -> bool:
    """Whether someone standing in one of `cells` reaches the block at `pos` (eyes 1.6 up, the middle of the block)."""
    x, y, z = pos
    for cx in range(x - 4, x + 5):
        for cz in range(z - 4, z + 5):
            for cy in range(y - 4, y + 3):
                if (cx, cy, cz) in cells and ((cx - x) ** 2 + (cz - z) ** 2 + (cy + 1.6 - y - 0.5) ** 2) ** 0.5 <= reach:
                    return True
    return False


# --- The room graph (stage 12) ----------------------------------------------------------------------------------

@dataclass
class Area:
    """A node of the room graph: the cells of one room (zone room_*) that are joined without a door."""
    room: str
    cells: set[tuple[int, int, int]]
    box: list[int]


@dataclass
class Portal:
    """
    A way between areas: a doorway, an arch, the steps of a stairwell (cells outside every room, or doors), or the cells
    where two rooms meet without a wall. `areas` are the areas it joins (one for an alcove of a room).
    """
    areas: list[int]
    cells: list[tuple[int, int, int]]
    doors: list[tuple[int, int, int]]
    kind: str
    center: tuple[float, float, float]


@dataclass
class RoomGraph:
    areas: list[Area]
    portals: list[Portal]
    standable: dict[tuple[int, int, int], float]
    edges: dict[tuple[int, int, int], list[tuple[int, int, int]]]
    area_of: dict[tuple[int, int, int], int]
    portal_of: dict[tuple[int, int, int], int]
    problems: list[str]

    def area_by_box(self, cell: tuple[int, int, int]) -> int:
        """How the game finds the area of a cell (dev.polnoch.map.RoomGraph): the smallest area box around it."""
        best, volume = -1, None
        x, y, z = cell
        for index, area in enumerate(self.areas):
            b = area.box
            if b[0] <= x <= b[3] and b[1] <= y <= b[4] and b[2] <= z <= b[5]:
                size = (b[3] - b[0] + 1) * (b[4] - b[1] + 1) * (b[5] - b[2] + 1)
                if volume is None or size < volume:
                    best, volume = index, size
        return best

    def links(self) -> dict[int, set[int]]:
        """Areas next to each area through a portal."""
        out: dict[int, set[int]] = {index: set() for index in range(len(self.areas))}
        for portal in self.portals:
            for a in portal.areas:
                for b in portal.areas:
                    if a != b:
                        out[a].add(b)
        return out


def is_door(state: str) -> bool:
    namespace, path, props = split(state)
    return namespace == "polnoch" and path == "door"


def room_graph(plan: MapPlan) -> RoomGraph | None:
    """
    The rooms of a plan as a graph, the way dev.polnoch.map.RoomGraph reads it from the package: areas (the cells of a
    room an enemy stands in, split where a door stands inside the room) and portals between them. None for a map without
    rooms (Полигон-0 keeps the way finding and the sound of stage 4 over blocks).
    """
    rooms = {name: box for name, box in plan.zones.items() if name.startswith("room_")}
    if not rooms:
        return None
    walker = Walker(plan, ANY_LOCK)
    # The cells a body walks to from the start once every lock is open: not the tops of tables and shelves.
    standable = {cell: walker.height(cell) for cell in walker.reach(tuple(plan.spawns[0][:3]))}
    edges: dict[tuple[int, int, int], list[tuple[int, int, int]]] = {cell: [] for cell in standable}
    for cell in standable:
        for dx, dz in NEIGHBOURS[:4]:
            nxt = walker.walk(cell, dx, dz)
            if nxt is not None and nxt in standable:
                edges[cell].append(nxt)
                if cell not in edges[nxt]:
                    edges[nxt].append(cell)
    # The room of a cell: the smallest room around it (MapTemplate.roomAt). Door cells belong to no area.
    room_of: dict[tuple[int, int, int], str] = {}
    by_volume = sorted(rooms.items(), key=lambda item: -(item[1][3] - item[1][0] + 1) * (item[1][4] - item[1][1] + 1) * (item[1][5] - item[1][2] + 1))
    for name, b in by_volume:
        for cell in standable:
            if b[0] <= cell[0] <= b[3] and b[1] <= cell[1] <= b[4] and b[2] <= cell[2] <= b[5]:
                room_of[cell] = name
    doors = {cell for cell in standable if is_door(plan.get(*cell))}
    areas: list[Area] = []
    area_of: dict[tuple[int, int, int], int] = {}
    for name in rooms:
        cells = sorted(cell for cell, room in room_of.items() if room == name and cell not in doors)
        for seed in cells:
            if seed in area_of:
                continue
            index = len(areas)
            members = {seed}
            area_of[seed] = index
            queue = deque([seed])
            while queue:
                cell = queue.popleft()
                for nxt in edges[cell]:
                    if nxt not in area_of and room_of.get(nxt) == name and nxt not in doors:
                        area_of[nxt] = index
                        members.add(nxt)
                        queue.append(nxt)
            xs = [c[0] for c in members]
            ys = [c[1] for c in members]
            zs = [c[2] for c in members]
            areas.append(Area(name, members, [min(xs), min(ys), min(zs), max(xs), max(ys), max(zs)]))
    problems: list[str] = []
    portals: list[Portal] = []
    portal_of: dict[tuple[int, int, int], int] = {}

    def add_portal(cells: set[tuple[int, int, int]], joined: set[int], kind_hint: str) -> None:
        ordered = sorted(cells)
        door_cells = [cell for cell in ordered if is_door(plan.get(*cell)) and split(plan.get(*cell))[2].get("half") == "lower"]
        if door_cells:
            sort = "door"
        elif len({cell[1] for cell in ordered}) > 1:
            sort = "stairs"
        else:
            sort = kind_hint
        n = len(ordered)
        center = (round(sum(c[0] + 0.5 for c in ordered) / n, 2), round(sum(standable[c] for c in ordered) / n, 2),
                  round(sum(c[2] + 0.5 for c in ordered) / n, 2))
        index = len(portals)
        portals.append(Portal(sorted(joined), ordered, door_cells, sort, center))
        for cell in ordered:
            portal_of.setdefault(cell, index)

    # Cells outside every area (doorways, arches, steps between floors), joined into pieces.
    connectors = {cell for cell in standable if cell not in area_of}
    seen: set[tuple[int, int, int]] = set()
    for seed in sorted(connectors):
        if seed in seen:
            continue
        piece = {seed}
        seen.add(seed)
        queue = deque([seed])
        while queue:
            cell = queue.popleft()
            for nxt in edges[cell]:
                if nxt in connectors and nxt not in seen:
                    seen.add(nxt)
                    piece.add(nxt)
                    queue.append(nxt)
        joined = {area_of[nxt] for cell in piece for nxt in edges[cell] if nxt in area_of}
        if not joined:
            problems.append(f"dead zone: {len(piece)} cells around {list(min(piece))} belong to no room")
            continue
        add_portal(piece, joined, "open" if len(joined) > 1 else "alcove")
    # Areas of different rooms that meet without a wall (a hall under a gallery, an arch inside both rooms).
    boundary: dict[tuple[int, int], set[tuple[int, int, int]]] = {}
    for cell, area in area_of.items():
        for nxt in edges[cell]:
            other = area_of.get(nxt)
            if other is not None and other != area:
                boundary.setdefault((min(area, other), max(area, other)), set()).update((cell, nxt))
    for pair, cells in sorted(boundary.items()):
        left = set(cells)
        while left:
            seed = min(left)
            piece = {seed}
            left.discard(seed)
            queue = deque([seed])
            while queue:
                cell = queue.popleft()
                x, y, z = cell
                near = set(edges[cell]) | {(x + dx, y + dy, z + dz) for dx in (-1, 0, 1) for dy in (-1, 0, 1) for dz in (-1, 0, 1)}
                for nxt in near:
                    if nxt in left:
                        left.discard(nxt)
                        piece.add(nxt)
                        queue.append(nxt)
            add_portal(piece, set(pair), "open")
    # The game finds the area of a cell by its box: boxes must not claim the cells of another area.
    graph = RoomGraph(areas, portals, standable, edges, area_of, portal_of, problems)
    for cell, area in sorted(area_of.items()):
        found = graph.area_by_box(cell)
        if found != area:
            problems.append(f"the box of area {found} ({areas[found].room}) covers {list(cell)} of area {area} ({areas[area].room}): "
                            "split the room or move the door")
            break
    without = [index for index in range(len(areas)) if not any(index in portal.areas for portal in portals)]
    if len(areas) > 1:
        for index in without:
            problems.append(f"room {areas[index].room} (area {index}) has no way in or out")
    return graph


def walk_lengths(plan: MapPlan, start: tuple[int, int, int]) -> dict[tuple[int, int, int], int]:
    """Steps from the start to every cell, every lock open (the way a team goes once the scenario has opened it)."""
    return Walker(plan, ANY_LOCK).reach(start)


def nearest_steps(lengths: dict[tuple[int, int, int], int], pos: tuple[int, int, int]) -> int | None:
    """Steps to the nearest cell from which `pos` (a block to use) is in reach."""
    x, y, z = pos
    best = None
    for cx in range(x - 3, x + 4):
        for cz in range(z - 3, z + 4):
            for cy in range(y - 3, y + 2):
                steps = lengths.get((cx, cy, cz))
                if steps is not None and ((cx - x) ** 2 + (cz - z) ** 2 + (cy + 1.6 - y - 0.5) ** 2) ** 0.5 <= 3.2:
                    best = steps if best is None else min(best, steps)
    return best


def crawls(route: str) -> bool:
    """Stage 7: a route of «Ползун» (crawl_*) runs over walls and ceilings, by ways of its own the walkers do not know:
    its points must be air the crawler can cling to (a solid block next to them), not cells a body stands in."""
    return route.startswith("crawl_")


def crawl_problems(plan: MapPlan) -> list[str]:
    problems = []
    for name, points in plan.routes.items():
        if not crawls(name):
            continue
        for point in points:
            x, y, z = point
            if kind(plan.get(x, y, z)) != "none":
                problems.append(f"route {name}: {point} is not air")
            elif not any(kind(plan.get(x + dx, y + dy, z + dz)) == "full"
                         for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1))):
                problems.append(f"route {name}: nothing to cling to at {point}")
    return problems


@functools.lru_cache(maxsize=None)
def drawn_variants(path: str) -> tuple[dict[str, str], ...] | None:
    """
    The variants of the mod's block `path` in its block state file (assets/polnoch/blockstates), each as the properties
    it asks for; () for a file of parts (multipart: a state no part matches is drawn as nothing), None for no file.
    """
    file = RESOURCES / "assets" / "polnoch" / "blockstates" / f"{path}.json"
    if not file.exists():
        return None
    data = json.loads(file.read_text(encoding="utf-8"))
    return tuple(dict(pair.partition("=")[::2] for pair in filter(None, key.split(","))) for key in data.get("variants", {}))


def undrawn_states(plan: MapPlan) -> list[str]:
    """
    The mod's block states of the plan that no variant of their block state file matches: the game would draw them as
    the purple cube of a missing model (one problem per state).
    """
    problems = []
    for state in sorted(set(plan.cells.values())):
        namespace, path, props = split(state)
        if namespace != "polnoch":
            continue
        variants = drawn_variants(path)
        if variants is None:
            problems.append(f"block {namespace}:{path} has no block state file")
        # A property the plan leaves out keeps its default in the game: it may be any value here.
        elif variants and not any(all(props.get(key, value) == value for key, value in variant.items()) for variant in variants):
            problems.append(f"block state {state}: no variant of blockstates/{path}.json draws it")
    return problems


def lamps_nobody_lights(plan: MapPlan) -> list[str]:
    """
    v0.8.0: the power of a round switches the lamps by their objects (lamp_*): an object with no lamp in its cell, or an
    unlit lamp without an object, stays dark for good — the corridors of the foundry did in v0.7.0.
    """
    problems = []
    hung = {tuple(entry["pos"]) for entry in plan.objects.values()}
    for name, entry in plan.objects.items():
        if name.startswith("lamp_") and "lit" not in split(plan.get(*entry["pos"]))[2]:
            problems.append(f"object {name} at {entry['pos']}: no lamp there but {plan.get(*entry['pos'])}")
    for pos, state in plan.cells.items():
        namespace, path, props = split(state)
        if namespace == "polnoch" and path == "lamp" and props.get("lit") == "false" and pos not in hung:
            problems.append(f"the lamp at {list(pos)} has no object: nothing ever lights it")
    return problems


def validate(plan: MapPlan, graph: RoomGraph | None = None) -> list[str]:
    problems: list[str] = []
    problems.extend(undrawn_states(plan))
    # The start zone the package names must be a zone of the map (MapPackage refuses the package otherwise: stage 16
    # named the room "checkpoint" instead of its zone "room_checkpoint", and only the game found it).
    if plan.start is not None and plan.start not in plan.zones:
        problems.append(f"start: zone '{plan.start}' is not on the map (a room's zone is room_<name>)")
    start = tuple(plan.spawns[0][:3])
    enemy = Walker(plan, {"none", "boarded"}).reach(start)
    anyone = Walker(plan, ANY_LOCK).reach(start)
    calm = Walker(plan, {"none"}).reach(start)

    near = reaches_block

    for spawn in plan.spawns:
        if tuple(spawn[:3]) not in calm:
            problems.append(f"spawn {spawn[:3]} is cut off")
    # A patrol walks through plain doors. On a map of one piece every point is reached from the spawn point; on a map
    # of zones the script opens one after another, a route stays in its zone: there it is enough that somebody gets to
    # it once every lock is open.
    walked = anyone if plan.zoned else calm
    for name, points in plan.routes.items():
        if crawls(name):
            continue
        for point in points:
            if tuple(point) not in walked:
                problems.append(f"route {name}: nobody walks to {point}" + ("" if plan.zoned else " through plain doors"))
    # A patrol is a round trip: every point must be reached from the one before it (the way down a floor is not the way
    # up), through doors an enemy opens.
    patrol = Walker(plan, {"none"})
    for name, points in plan.routes.items():
        if crawls(name):
            continue
        for index, point in enumerate(points):
            after = tuple(points[(index + 1) % len(points)])
            if tuple(point) in walked and after not in patrol.reach(tuple(point), after):
                problems.append(f"route {name}: no way from {point} to {list(after)}")
    # Nobody drops more than a step and a half: an enemy takes any drop the rules allow for a short cut, and a body
    # jumping down a stairwell is not what a patrol looks like.
    for cell in walked:
        if patrol.height(cell) is None:
            # A door only the script opens.
            continue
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
    problems.extend(lamps_nobody_lights(plan))
    for name, entry in plan.objects.items():
        if split(plan.get(*entry["pos"]))[1] in SCRIPTED:
            # A lamp or a bell of the script: nobody has to get at it.
            continue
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
            if tuple(cell) not in walked:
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

    # Stage 23: a map is built of the Institute's blocks; the vanilla blocks left are the props of polnoch:map_allowed.
    stray: dict[str, tuple[int, int, int]] = {}
    for pos, state in plan.cells.items():
        namespace, path, _ = split(state)
        if namespace == "minecraft" and path not in allowed_vanilla() and path not in stray:
            stray[path] = pos
    for path, pos in sorted(stray.items()):
        problems.append(f"vanilla block minecraft:{path} at {list(pos)} is not of the zone set (allowed: the block tag polnoch:map_allowed)")

    counts = stats(plan)
    for what, least in plan.minimum.items():
        if counts[what] < least:
            problems.append(f"only {counts[what]} {what.replace('_', ' ')}, the map needs {least}")

    # Stage 12: the room graph, dead zones and the length of the ways.
    graph = graph if graph is not None else room_graph(plan)
    if graph is not None:
        problems.extend(graph.problems)
        reached = {area.room for area in graph.areas}
        for name in plan.zones:
            if name.startswith("room_") and name not in reached:
                problems.append(f"dead zone: nobody gets into {name}")
    for group, slots in plan.slots.items():
        for slot in slots:
            steps = nearest_steps(anyone, tuple(slot))
            if steps is not None and steps > plan.max_path:
                problems.append(f"slot {group} {slot} is {steps} steps from the start, more than {plan.max_path}")
    if zone:
        exit_steps = min((steps for (x, y, z), steps in anyone.items() if zone[0] <= x <= zone[3] and zone[2] <= z <= zone[5] and y == zone[1]),
                         default=None)
        if exit_steps is not None and exit_steps > plan.max_path:
            problems.append(f"the exit is {exit_steps} steps from the start, more than {plan.max_path}")
    for name, points in plan.routes.items():
        first = points[0]
        for spawn in plan.spawns:
            across = ((first[0] - spawn[0]) ** 2 + (first[2] - spawn[2]) ** 2) ** 0.5
            if abs(first[1] - spawn[1]) <= 2.5 and across <= plan.start_distance:
                problems.append(f"route {name} starts {across:.1f} blocks from the spawn {spawn[:3]}, at most {plan.start_distance} away is too near")
                break
    problems.extend(crawl_problems(plan))
    problems.extend(number_plate_problems(plan))
    for check in plan.checks:
        problems.extend(check(plan))
    # Stage 24: the norms of diversity, balance, light, orientation and traps of a map that is held to them.
    if plan.norms and graph is not None:
        problems.extend(norms(plan, graph)[1])
    return problems


def main_way(plan: MapPlan) -> tuple[set[tuple[int, int, int]], dict[tuple[int, int, int], int]]:
    """
    v0.6.4: the main way of a map — the shortest walks from the start to every slot of its tasks and to the exit, the
    doors of the script open (Walker with every lock) — and the steps from the start to every cell.
    """
    walker = Walker(plan, ANY_LOCK)
    start = tuple(plan.spawns[0][:3])
    parent: dict[tuple[int, int, int], tuple[int, int, int] | None] = {start: None}
    steps = {start: 0}
    queue = deque([start])
    while queue:
        cell = queue.popleft()
        x, y, z = cell
        for dx, dz in NEIGHBOURS:
            if dx and dz and (not walker.clear((x + dx, y, z)) or not walker.clear((x, y, z + dz))):
                continue
            nxt = walker.step(cell, dx, dz)
            if nxt is not None and nxt not in parent:
                parent[nxt] = cell
                steps[nxt] = steps[cell] + 1
                queue.append(nxt)
    ends = [stand_cell(steps, tuple(slot)) for slots in plan.slots.values() for slot in slots]
    box = plan.zones.get("exit")
    if box:
        inside = [cell for cell in steps if box[0] <= cell[0] <= box[3] and box[1] <= cell[1] <= box[4] and box[2] <= cell[2] <= box[5]]
        ends.append(min(inside, key=lambda cell: (steps[cell], cell)) if inside else None)
    way: set[tuple[int, int, int]] = set()
    for end in ends:
        while end is not None and end not in way:
            way.add(end)
            end = parent[end]
    return way, steps


def stand_cell(steps: dict[tuple[int, int, int], int], pos: tuple[int, int, int]) -> tuple[int, int, int] | None:
    """The cell nearest the start from which `pos` (a block to use) is in reach (see nearest_steps)."""
    x, y, z = pos
    best = None
    for cx in range(x - 3, x + 4):
        for cz in range(z - 3, z + 4):
            for cy in range(y - 3, y + 2):
                cell = (cx, cy, cz)
                if cell in steps and ((cx - x) ** 2 + (cz - z) ** 2 + (cy + 1.6 - y - 0.5) ** 2) ** 0.5 <= 3.2:
                    if best is None or (steps[cell], cell) < (steps[best], best):
                        best = cell
    return best


def expected_batteries(look: str | None) -> dict[str, float]:
    """Batteries a container of each kind holds on the normal difficulty, on average (its loot table of the zone set)."""
    result: dict[str, float] = {}
    for container in sorted(CONTAINERS):
        path = RESOURCES / "data" / "polnoch" / "polnoch" / "loot" / (look or "white") / f"{container}.json"
        if not path.exists():
            result[container] = 0.0
            continue
        pool = json.loads(path.read_text(encoding="utf-8"))["pools"]["normal"]
        weights = sum(entry["weight"] for entry in pool["entries"]) + pool.get("empty_weight", 0)
        battery = sum(entry["weight"] for entry in pool["entries"] if entry["item"] == "polnoch:battery")
        rolls = (pool["rolls"]["min"] + pool["rolls"]["max"]) / 2
        result[container] = rolls * battery / weights if weights else 0.0
    return result


def battery_stock(plan: MapPlan, light: dict[tuple[int, int, int], int], reach: int) -> dict:
    """
    v0.6.4: the main way, its dark part (light under 4 at the feet and the head with the power off: the dark of the start,
    and the dark Доктор Шелест brings back with his breakers) and the batteries expected in the containers whose front is
    within `reach` blocks of it along the floor.
    """
    way, steps = main_way(plan)
    dark = sum(1 for (x, y, z) in way if max(light.get((x, y, z), 0), light.get((x, y + 1, z), 0)) < 4)
    by_square: dict[tuple[int, int], list[tuple[int, int, int]]] = {}
    for cell in way:
        by_square.setdefault((cell[0] // 8, cell[2] // 8), []).append(cell)
    per_kind = expected_batteries(plan.look)
    expected = 0.0
    containers = 0
    for pos, state in plan.cells.items():
        namespace, path, props = split(state)
        if namespace != "polnoch" or path not in CONTAINERS:
            continue
        stand = stand_cell(steps, pos)
        if stand is None:
            continue
        near = any(abs(cell[1] - stand[1]) <= 2 and abs(cell[0] - stand[0]) + abs(cell[2] - stand[2]) <= reach
                   for bx in range((stand[0] - reach) // 8, (stand[0] + reach) // 8 + 1)
                   for bz in range((stand[2] - reach) // 8, (stand[2] + reach) // 8 + 1)
                   for cell in by_square.get((bx, bz), ()))
        if near:
            containers += 1
            expected += per_kind.get(path, 0.0)
    return {"way": len(way), "dark": dark, "containers": containers, "expected": round(expected, 1)}


def number_plate_problems(plan: MapPlan) -> list[str]:
    """
    v0.6.4 (stage 24, «номера комнат»): of a dressed plan with numbered rooms — no two rooms of a department have one
    number, every numbered room has its plate (polnoch:room_number) by a door, and no plate shows a number of no room.
    """
    if not plan.numbers or not plan.dressed:
        return []
    problems = []
    rooms_of: dict[tuple[str, str], str] = {}
    for room, number in plan.numbers.items():
        key = (plan.departments.get(room, "?"), str(number))
        if key in rooms_of:
            problems.append(f"rooms {rooms_of[key]} and {room} both have the number {key[0]}-{key[1]}")
        rooms_of[key] = room
    shown: set[tuple[str, str]] = set()
    for pos, state in plan.cells.items():
        namespace, path, props = split(state)
        if namespace == "polnoch" and path == "room_number":
            key = (props.get("dept", "?"), props.get("number", "0"))
            if key not in rooms_of:
                problems.append(f"the number plate at {list(pos)} shows {key[0]}-{key[1]}, the number of no room")
            shown.add(key)
    for key, room in sorted(rooms_of.items(), key=lambda kv: kv[1]):
        if key not in shown:
            problems.append(f"room {room} ({key[0]}-{key[1]}) has no number plate by its door")
    return problems


def metrics(plan: MapPlan, graph: RoomGraph | None = None) -> dict:
    """
    Numbers that tell how a map plays, for the report of gen_maps.py (stage 12): the longest straight sight lines of
    each room, the loops a chase can run round (cycles of the room graph), how densely each room hides, the length of
    the way to each objective and to the exit, and the rooms that are dead ends.
    """
    graph = graph if graph is not None else room_graph(plan)
    start = tuple(plan.spawns[0][:3])
    lengths = walk_lengths(plan, start)
    out: dict = {"map": plan.id, "cells": len(lengths)}
    ways: dict = {}
    for group, slots in sorted(plan.slots.items()):
        steps = [s for s in (nearest_steps(lengths, tuple(slot)) for slot in slots) if s is not None]
        if steps:
            ways[group] = {"nearest": min(steps), "farthest": max(steps)}
    zone = plan.zones.get("exit")
    if zone:
        exit_steps = [steps for (x, y, z), steps in lengths.items() if zone[0] <= x <= zone[3] and zone[2] <= z <= zone[5] and y == zone[1]]
        if exit_steps:
            ways["exit"] = {"nearest": min(exit_steps), "farthest": max(exit_steps)}
    out["ways"] = ways
    spots = hiding_spots(plan)
    if graph is None:
        out["hiding_spots"] = len(spots)
        return out
    rooms: dict[str, dict] = {}
    for index, area in enumerate(graph.areas):
        room = rooms.setdefault(area.room, {"cells": 0, "hiding": 0, "sight": 0, "portals": 0})
        room["cells"] += len(area.cells)
        # The longest run of cells in a straight line along x or z: how far an enemy sees down the room.
        for cell in area.cells:
            for dx, dz in ((1, 0), (0, 1)):
                if (cell[0] - dx, cell[1], cell[2] - dz) in area.cells:
                    continue
                run = 1
                while (cell[0] + dx * run, cell[1], cell[2] + dz * run) in area.cells:
                    run += 1
                room["sight"] = max(room["sight"], run)
        room["portals"] += sum(1 for portal in graph.portals if index in portal.areas and len(portal.areas) > 1)
    for what, spot, stand in spots:
        cell = stand if stand is not None else spot
        area = graph.area_of.get(cell)
        if area is None:
            area = graph.area_of.get(spot)
        if area is not None:
            rooms[graph.areas[area].room]["hiding"] += 1
    for room in rooms.values():
        room["hiding_per_100"] = round(room["hiding"] * 100.0 / max(1, room["cells"]), 1)
    # Loops: an edge of the room graph is on a loop when it is not a bridge (Tarjan).
    links = graph.links()
    order: dict[int, int] = {}
    low: dict[int, int] = {}
    bridges: set[tuple[int, int]] = set()
    counter = [0]

    def visit(node: int, parent: int) -> None:
        order[node] = low[node] = counter[0]
        counter[0] += 1
        stack = [(node, parent, iter(sorted(links[node])))]
        while stack:
            current, came_from, children = stack[-1]
            advanced = False
            for child in children:
                if child == came_from:
                    continue
                if child in order:
                    low[current] = min(low[current], order[child])
                else:
                    order[child] = low[child] = counter[0]
                    counter[0] += 1
                    stack.append((child, current, iter(sorted(links[child]))))
                    advanced = True
                    break
            if not advanced:
                stack.pop()
                if stack:
                    upper = stack[-1][0]
                    low[upper] = min(low[upper], low[current])
                    if low[current] > order[upper]:
                        bridges.add((min(upper, current), max(upper, current)))

    components = 0
    for node in links:
        if node not in order:
            components += 1
            visit(node, -1)
    edge_count = sum(len(near) for near in links.values()) // 2
    on_loops = {a for a, near in links.items() for b in near if (min(a, b), max(a, b)) not in bridges}
    out["rooms"] = len(rooms)
    out["areas"] = len(graph.areas)
    out["portals"] = len(graph.portals)
    out["loops"] = edge_count - len(links) + components
    out["rooms_on_loops"] = sorted({graph.areas[a].room for a in on_loops})
    out["dead_ends"] = sorted({graph.areas[a].room for a, near in links.items() if len(near) == 1})
    sights = sorted(((room["sight"], name) for name, room in rooms.items()), reverse=True)
    out["sight_lines"] = {"average": round(sum(s for s, _ in sights) / max(1, len(sights)), 1), "longest": [[name, s] for s, name in sights[:5]]}
    out["hiding"] = {"spots": len(spots), "per_100_cells": round(len(spots) * 100.0 / max(1, len(lengths)), 1),
                     "rooms_without": sorted(name for name, room in rooms.items() if room["hiding"] == 0 and room["cells"] >= 20 and "corridor" not in name)}
    out["by_room"] = {name: rooms[name] for name in sorted(rooms)}
    return out


# --- Stage 24: the norms of a map (BIBLE, «Нормы карты») -------------------------------------------------------------

# Rooms that are ways rather than places: their straight runs must break (a door, a niche, a hiding spot, a turn).
WAYS = ("corridor", "gallery", "arcade", "passage", "tunnel", "mezzanine", "bridge", "catwalk")
# The kinds of the traps of stage 7 (trial.TrapKind) and how far apart two places of one kind stand at least.
TRAP_KINDS = ("bear_trap", "gas", "doll", "bell", "firecracker")
# v0.6.4 (stage 24): the hospital's own traps — a map that names places for one of them is held to the norms for it.
HOSPITAL_TRAP_KINDS = ("tray", "spring_door", "motion_sensor", "phone", "doll_locker",
                       # Stage 17: the archive's own — a book on the floor with a spring clapper in it.
                       "noise_book")
# What a player finds his way by: signs, posters, the stripes on the floor (and MapPlan.landmarks).
MARKS = {"sign", "poster", "room_number"}


def bare(room: str) -> str:
    """The name of a room without the prefix of its zone (room_ward -> ward)."""
    return room[len("room_"):] if room.startswith("room_") else room


def department_of(plan: MapPlan, room: str | None) -> str | None:
    return plan.departments.get(bare(room)) if room else None


def spread(sources: list[tuple[int, int, int]], edges: dict[tuple[int, int, int], list[tuple[int, int, int]]]) -> dict[tuple[int, int, int], int]:
    """Steps from the nearest of `sources` to every cell the walk graph reaches."""
    dist = {cell: 0 for cell in sources if cell in edges}
    queue = deque(dist)
    while queue:
        cell = queue.popleft()
        for nxt in edges[cell]:
            if nxt not in dist:
                dist[nxt] = dist[cell] + 1
                queue.append(nxt)
    return dist


def is_bell_place(plan: MapPlan, cell: tuple[int, int, int]) -> bool:
    """trial.Traps#place for a bell: air, a wall on one side and the lower half of a door two blocks under that wall."""
    x, y, z = cell
    if plan.get(*cell) != AIR:
        return False
    for dx, dz in DIRS.values():
        wall = (x + dx, y, z + dz)
        door = (x + dx, y - 2, z + dz)
        namespace, path, props = split(plan.get(*door))
        if kind(plan.get(*wall)) == "full" and path == "door" and props.get("half") == "lower":
            return True
    return False


def is_wall_place(plan: MapPlan, cell: tuple[int, int, int]) -> bool:
    """v0.6.4: a place on a wall (a motion sensor, a phone): air with a whole wall on exactly one side and air opposite it."""
    x, y, z = cell
    if plan.get(*cell) != AIR:
        return False
    walls = [(dx, dz) for dx, dz in DIRS.values() if kind(plan.get(x + dx, y, z + dz)) == "full"]
    return len(walls) == 1 and plan.get(x - walls[0][0], y, z - walls[0][1]) == AIR


# v0.6.4 (stage 24, «боты в обход ловушек»): what a creeping body keeps out of round a trap — its reach for a crouching
# player (the gas's for anyone) and a margin of half the diagonal of a cell, so that whatever point of a cell outside it a
# body is on, it is out of the reach (trial.Traps#avoided, CAREFUL_MARGIN). A motion sensor's zone is its cone, widened
# by what a cell takes up at the distance, down from its eye; every other kind's a circle on its floor.
TRAP_ZONE_MARGIN = 0.75
CELL_HALF_DIAGONAL = 0.71
TRAP_CREEP = {"gas": 1.5, "doll": 1.25, "phone": 1.5, "motion_sensor": 1.5}
SENSOR_HALF_ANGLE = 60.0
SENSOR_DEPTH = 6.0


def wall_facing(plan: MapPlan, cell: tuple[int, int, int]) -> tuple[int, int] | None:
    """Which way a thing on a wall looks (trial.Traps#place): away from the first whole side, north, east, south, west."""
    x, y, z = cell
    for name in ("north", "east", "south", "west"):
        dx, dz = DIRS[name]
        if kind(plan.get(x + dx, y, z + dz)) == "full":
            return -dx, -dz
    return None


def in_trap_zone(kind_name: str, place: tuple[int, int, int], cell: tuple[int, int, int], facing: tuple[int, int] | None = None) -> bool:
    """Whether a creeping body standing in `cell` (its feet) keeps out of the trap of `kind_name` at `place`."""
    ax, ay, az = place
    cx, cy, cz = cell
    if kind_name == "motion_sensor":
        if facing is None:
            return False
        ex, ey, ez = ax + 0.5 + facing[0] * 0.4, ay + 0.7, az + 0.5 + facing[1] * 0.4
        dx, dz = cx + 0.5 - ex, cz + 0.5 - ez
        flat = math.hypot(dx, dz)
        below = ey - cy
        if flat > TRAP_CREEP["motion_sensor"] + TRAP_ZONE_MARGIN or below < 0.0 or below > SENSOR_DEPTH:
            return False
        if flat < CELL_HALF_DIAGONAL:
            return True
        half = SENSOR_HALF_ANGLE + math.degrees(math.asin(min(1.0, CELL_HALF_DIAGONAL / flat)))
        return (dx * facing[0] + dz * facing[1]) / flat >= math.cos(math.radians(min(180.0, half)))
    reach = TRAP_CREEP.get(kind_name)
    if reach is None or abs(ay - cy) > 3:
        return False
    return math.hypot(cx - ax, cz - az) <= reach + TRAP_ZONE_MARGIN


def trap_zone(plan: MapPlan, kind_name: str, place: tuple[int, int, int], cells) -> set[tuple[int, int, int]]:
    """The walk cells (of `cells`) a creeping body keeps out of round a trap at `place` (a bear trap: its own cell)."""
    if kind_name == "bear_trap":
        return {place} if place in cells else set()
    facing = wall_facing(plan, place) if kind_name == "motion_sensor" else None
    ax, ay, az = place
    return {c for c in cells if abs(c[0] - ax) <= 3 and abs(c[2] - az) <= 3 and -7 <= c[1] - ay <= 3 and in_trap_zone(kind_name, place, c, facing)}


def zone_way_round(edges: dict, zone: set, center: tuple[int, int, int], box: int = 10, blocked: set | None = None) -> bool:
    """
    Whether the cells round a zone stay joined without it, within `box` blocks of its middle: a way round it. `blocked`
    cells are no way (the doors of the seed: a round may shut any of them).
    """
    if not zone:
        return True
    blocked = blocked or set()
    border = sorted({n for c in zone for n in edges.get(c, ()) if n not in zone and n not in blocked})
    if len(border) <= 1:
        return True
    reached = {border[0]}
    queue = deque([border[0]])
    while queue:
        cell = queue.popleft()
        for nxt in edges[cell]:
            if nxt in zone or nxt in blocked or nxt in reached or abs(nxt[0] - center[0]) > box or abs(nxt[2] - center[2]) > box:
                continue
            reached.add(nxt)
            queue.append(nxt)
    return all(cell in reached for cell in border)


def trap_place_kind(name: str) -> str | None:
    """The kind of trap an object of the map is a place for (trap_<kind>_<n>), or None."""
    match = re.fullmatch(r"trap_([a-z_]+?)_(\d+)", name)
    return match.group(1) if match and match.group(1) in TRAP_KINDS + HOSPITAL_TRAP_KINDS else None


def norms(plan: MapPlan, graph: RoomGraph | None = None) -> tuple[dict, list[str]]:
    """
    The numbers of stage 24 (diversity, balance with the enemies, light, orientation, traps) and what is out of the
    norms of `plan.norms` (BIBLE, «Нормы карты»). A plan without norms gets an empty report.
    """
    want = plan.norms
    if not want:
        return {}, []
    graph = graph if graph is not None else room_graph(plan)
    report: dict = {}
    problems: list[str] = []
    if graph is None:
        return report, ["norms: the map has no rooms"]
    edges = graph.edges
    in_rooms = set(graph.area_of)
    area_dept = {index: department_of(plan, area.room) for index, area in enumerate(graph.areas)}
    departments = sorted({d for d in area_dept.values() if d and d != "exit"})

    # Diversity: the types of places of the catalogue.
    types = sorted(set(plan.places.values()))
    report["place_types"] = len(types)
    if len(types) < want.get("place_types", 0):
        problems.append(f"norms: {len(types)} types of places, the norm is {int(want['place_types'])} at least")

    # Loops a chase runs round inside each department: portals between its areas minus areas plus pieces.
    loops: dict[str, int] = {}
    for dept in departments:
        nodes = {i for i, d in area_dept.items() if d == dept}
        parent = {i: i for i in nodes}

        def root(i: int) -> int:
            while parent[i] != i:
                parent[i] = parent[parent[i]]
                i = parent[i]
            return i

        count = 0
        for portal in graph.portals:
            inside = sorted({a for a in portal.areas if a in nodes})
            for a in inside[1:]:
                count += 1
                parent[root(a)] = root(inside[0])
        pieces = len({root(i) for i in nodes})
        loops[dept] = count - len(nodes) + pieces
    report["loops_by_department"] = loops
    for dept, value in loops.items():
        if value < want.get("loops_per_department", 0):
            problems.append(f"norms: department {dept} has {value} loop(s) for a chase, the norm is {int(want['loops_per_department'])}")

    # How far a hiding place is: steps from every cell of the rooms to the nearest one.
    spots = hiding_spots(plan)
    fronts = [stand if stand is not None and stand in edges else spot for _, spot, stand in spots]
    to_hiding = spread([cell for cell in fronts if cell in edges], edges)
    # A stairwell is itself a way to get away (up or down): the norm is for the rooms and ways of the floors.
    floors_cells = [cell for cell in in_rooms if not bare(graph.areas[graph.area_of[cell]].room).startswith(("stairs", "lift"))]
    far = sorted(((to_hiding.get(cell, 999), cell) for cell in floors_cells), reverse=True)
    report["hiding_reach"] = {"farthest": far[0][0] if far else 0, "at": list(far[0][1]) if far else None,
                              "p95": far[len(far) // 20][0] if far else 0}
    limit = want.get("hiding_reach")
    if limit is not None:
        bad = [(steps, cell) for steps, cell in far if steps > limit]
        if bad:
            rooms_far = sorted({bare(graph.areas[graph.area_of[cell]].room) for _, cell in bad})
            problems.append(f"norms: {len(bad)} cell(s) farther than {int(limit)} steps from a hiding place (farthest {bad[0][0]} "
                            f"at {list(bad[0][1])}; rooms {', '.join(rooms_far[:6])})")

    # Dead ends: an area with one way out has a hiding place or a vent in it.
    links = graph.links()
    vents = {tuple(v) for v in plan.vents}
    dead_bad = []
    for index, near in links.items():
        area = graph.areas[index]
        if len(near) != 1 or bare(area.room).startswith("lift") or len(area.cells) < 6 or area_dept.get(index) == "exit":
            continue
        doors_out = sum(1 for portal in graph.portals if index in portal.areas and len(portal.areas) > 1)
        hides = any(cell in area.cells for cell in fronts) or any(spot in area.cells for _, spot, _ in spots)
        vented = any(abs(v[0] - c[0]) + abs(v[2] - c[2]) <= 2 and -1 <= v[1] - c[1] <= 3 for v in vents for c in area.cells)
        if doors_out < 2 and not hides and not vented:
            dead_bad.append(bare(area.room))
    report["dead_ends_without_cover"] = sorted(dead_bad)
    if dead_bad and want.get("dead_ends_without_cover", 0) < len(dead_bad):
        problems.append(f"norms: dead ends without a hiding place or a second way: {', '.join(sorted(dead_bad))}")

    # Straight runs of the ways: no stretch longer than the norm without cover (a door or a portal beside the run, a
    # hiding place, a niche).
    cover: set[tuple[int, int, int]] = set()
    for _, spot, stand in spots:
        for cell in (spot, stand):
            if cell is not None:
                for dx in (-1, 0, 1):
                    for dz in (-1, 0, 1):
                        cover.add((cell[0] + dx, cell[1], cell[2] + dz))
    for cell in graph.portal_of:
        for dx, dz in DIRS.values():
            cover.add((cell[0] + dx, cell[1], cell[2] + dz))
    longest: list = [0, None, None]
    for index, area in enumerate(graph.areas):
        if not any(word in area.room for word in WAYS):
            continue
        for cell in area.cells:
            for dx, dz in ((1, 0), (0, 1)):
                if (cell[0] - dx, cell[1], cell[2] - dz) in area.cells:
                    continue
                run = 0
                step = 0
                while (cell[0] + dx * step, cell[1], cell[2] + dz * step) in area.cells:
                    here = (cell[0] + dx * step, cell[1], cell[2] + dz * step)
                    run = 0 if here in cover else run + 1
                    if run > longest[0]:
                        longest = [run, bare(area.room), list(here)]
                    step += 1
    report["open_run"] = {"longest": longest[0], "room": longest[1], "at": longest[2]}
    if want.get("open_run") is not None and longest[0] > want["open_run"]:
        problems.append(f"norms: a straight run of {longest[0]} blocks without cover in {longest[1]} (to {longest[2]}), "
                        f"the norm is {int(want['open_run'])}")

    # Patrols do not squeeze through passages one block wide.
    narrow = []
    for name, points in sorted(plan.routes.items()):
        for point in points:
            x, y, z = point
            for room, (base, x1, z1, x2, z2) in plan.rooms.items():
                if x1 <= x <= x2 and z1 <= z <= z2 and base < y <= base + plan.height and min(x2 - x1, z2 - z1) == 0:
                    narrow.append(f"{name} at {point} ({room})")
    report["patrols_in_narrow_ways"] = narrow
    if narrow and want.get("patrols_in_narrow_ways", 0) < len(narrow):
        problems.append(f"norms: patrol points in passages one block wide: {'; '.join(narrow[:5])}")

    # Objectives: a hiding place near each slot.
    worst = [0, None]
    for group, slots in sorted(plan.slots.items()):
        for slot in slots:
            sx, sy, sz = slot
            near = [to_hiding[c] for c in to_hiding if abs(c[0] - sx) + abs(c[2] - sz) <= 2 and -3 <= sy - c[1] <= 2]
            steps = min(near) if near else 999
            if steps > worst[0]:
                worst = [steps, f"{group} {slot}"]
    report["objective_cover"] = {"farthest": worst[0], "slot": worst[1]}
    if want.get("objective_cover") is not None and worst[0] > want["objective_cover"]:
        problems.append(f"norms: the slot {worst[1]} is {worst[0]} steps from a hiding place, the norm is {int(want['objective_cover'])}")

    # Quiet rooms: rooms of a department no patrol point is in.
    patrolled = set()
    for points in plan.routes.values():
        for x, y, z in points:
            for room, (base, x1, z1, x2, z2) in plan.rooms.items():
                if x1 <= x <= x2 and z1 <= z <= z2 and base < y <= base + plan.height:
                    patrolled.add(room)
    quiet = {dept: sorted(room for room, d in plan.departments.items() if d == dept and room not in patrolled and room in plan.rooms
                          and not room.startswith(WAYS) and not room.startswith(("stairs", "lift")))
             for dept in departments}
    report["quiet_rooms"] = {dept: len(rooms) for dept, rooms in quiet.items()}
    for dept, rooms in quiet.items():
        if len(rooms) < want.get("quiet_rooms", 0):
            problems.append(f"norms: department {dept} has {len(rooms)} quiet room(s), the norm is {int(want['quiet_rooms'])}")

    # Stage 24, part 3, «патрули покрывают отделения и не толпятся в одном месте»: the share of the floor of each
    # department within reach of a patrol point, and how many routes have points in one square of 6 x 6 blocks.
    points = [(name, tuple(point)) for name, route in plan.routes.items() for point in route]
    reach = want.get("patrol_reach", 10)
    near_points: dict[tuple[int, int], list[tuple[int, int, int]]] = {}
    for _, (px, py, pz) in points:
        near_points.setdefault((px // 8, pz // 8), []).append((px, py, pz))
    cover: dict[str, list[int]] = {dept: [0, 0] for dept in departments}
    span = int(reach) // 8 + 1
    for cell in in_rooms:
        dept = area_dept.get(graph.area_of[cell])
        if dept not in cover:
            continue
        x, y, z = cell
        cover[dept][1] += 1
        near = any(abs(py - y) <= 2 and (px - x) ** 2 + (pz - z) ** 2 <= reach * reach
                   for bx in range(x // 8 - span, x // 8 + span + 1) for bz in range(z // 8 - span, z // 8 + span + 1)
                   for (px, py, pz) in near_points.get((bx, bz), ()))
        cover[dept][0] += 1 if near else 0
    report["patrol_cover"] = {dept: round(covered / max(1, total), 2) for dept, (covered, total) in cover.items()}
    for dept, share in report["patrol_cover"].items():
        if want.get("patrol_cover") is not None and share < want["patrol_cover"]:
            problems.append(f"norms: patrols reach {share:.0%} of department {dept} (within {int(reach)} blocks), the norm is "
                            f"{want['patrol_cover']:.0%}")
    squares: dict[tuple[int, int, int], set[str]] = {}
    for name, (px, py, pz) in points:
        squares.setdefault((px // 6, pz // 6, py), set()).add(name)
    crowd = max(squares.items(), key=lambda item: (len(item[1]), item[0]), default=((0, 0, 0), set()))
    report["patrol_crowd"] = {"routes": len(crowd[1]), "at": [crowd[0][0] * 6, crowd[0][2], crowd[0][1] * 6], "names": sorted(crowd[1])}
    if want.get("patrol_crowd") is not None and len(crowd[1]) > want["patrol_crowd"]:
        problems.append(f"norms: {len(crowd[1])} patrol routes crowd in the square at {report['patrol_crowd']['at']} "
                        f"({', '.join(sorted(crowd[1]))}), the norm is {int(want['patrol_crowd'])}")

    # Light: the share of the floor of the rooms that is lit once the power is on, and in the dark of the start.
    dark_light: dict[tuple[int, int, int], int] = {}
    for power, key in ((True, "lit_share_power"), (False, "lit_share_dark")):
        light = flood_light(plan, power)
        if not power:
            dark_light = light
        lit = sum(1 for (x, y, z) in in_rooms if max(light.get((x, y, z), 0), light.get((x, y + 1, z), 0)) >= 4)
        share = round(lit / max(1, len(in_rooms)), 3)
        report[key] = share
        low, high = want.get(f"{key}_min"), want.get(f"{key}_max")
        if low is not None and share < low or high is not None and share > high:
            problems.append(f"norms: {key} is {share}, the norm is {low}..{high}")

    # v0.6.4 (stage 24, «запас батареек рассчитан по длине тёмных участков»): the batteries the containers by the main way
    # hold (expected, on the normal difficulty) against the length of its dark part.
    if want.get("battery_dark_blocks"):
        stock = battery_stock(plan, dark_light, int(want.get("battery_reach", 4)))
        report["battery"] = stock
        if stock["expected"] * want["battery_dark_blocks"] < stock["dark"]:
            problems.append(f"norms: {stock['expected']} batteries expected in the containers by the main way, {stock['dark']} blocks of it "
                            f"dark: the norm is one for every {int(want['battery_dark_blocks'])} blocks ({stock['dark'] / want['battery_dark_blocks']:.1f})")

    # The red lamps of the alarm lead to the stairs and to the exit.
    alarms = [pos for pos, state in plan.cells.items() if split(state)[1] == "lamp" and split(state)[2].get("kind") == "alarm"
              and split(state)[2].get("lit") == "true"]
    unguided = []
    targets = [(room, box) for room, box in plan.rooms.items() if room.startswith("stairs")]
    exit_zone = plan.zones.get("exit")
    if exit_zone:
        targets.append(("exit", (exit_zone[1] - 1, exit_zone[0], exit_zone[2], exit_zone[3], exit_zone[5])))
    for room, (base, x1, z1, x2, z2) in targets:
        reach = want.get("guide_lamp_reach", 8)
        if not any(x1 - reach <= a[0] <= x2 + reach and z1 - reach <= a[2] <= z2 + reach and base < a[1] <= base + plan.height + 1 for a in alarms):
            unguided.append(room)
    report["guide_lamps"] = {"lamps": len(alarms), "unguided": unguided}
    if want.get("guide_lamp_reach") is not None and unguided:
        problems.append(f"norms: no red lamp leads to {', '.join(unguided)}")

    # Orientation: the signs of the departments, the plans of evacuation, a mark in sight from (almost) everywhere.
    marks: list[tuple[int, int, int]] = []
    dept_signs: dict[str, int] = {dept: 0 for dept in departments}
    evacuation: dict[str, int] = {dept: 0 for dept in departments}
    room_at_cell = {}
    for room, (base, x1, z1, x2, z2) in plan.rooms.items():
        room_at_cell[room] = (base, x1, z1, x2, z2)

    def room_of(pos: tuple[int, int, int]) -> str | None:
        x, y, z = pos
        best, size = None, None
        for room, (base, x1, z1, x2, z2) in room_at_cell.items():
            if x1 - 1 <= x <= x2 + 1 and z1 - 1 <= z <= z2 + 1 and base < y <= base + plan.height:
                area = (x2 - x1 + 1) * (z2 - z1 + 1)
                inside = x1 <= x <= x2 and z1 <= z <= z2
                if size is None or (inside, -area) > size:
                    best, size = room, (inside, -area)
        return best

    for pos, state in plan.cells.items():
        namespace, path, props = split(state)
        if namespace != "polnoch":
            continue
        if path in MARKS or path == "floor_mark" and props.get("mark", "").startswith("stripe_"):
            marks.append(pos)
            if path == "sign" and props.get("text", "").startswith("dept_") and props.get("part") == "0":
                # The letter is the last word of the plate's name: dept_a of the hospital, dept_rust_a of the foundry.
                dept = props["text"].rsplit("_", 1)[-1]
                if dept in dept_signs:
                    dept_signs[dept] += 1
            if path == "poster" and props.get("kind") == "evacuation" and props.get("part") == "0":
                dept = department_of(plan, room_of(pos))
                if dept in evacuation:
                    evacuation[dept] += 1
    reach = want.get("mark_reach", 12)
    far_reach = want.get("landmark_reach", reach)
    reaches = [(pos, reach) for pos in marks] + [(pos, far_reach) for _, pos in plan.landmarks]
    report["dept_signs"] = dept_signs
    report["evacuation_plans"] = evacuation
    for dept in departments:
        if dept_signs[dept] < want.get("dept_signs", 0):
            problems.append(f"norms: department {dept} has {dept_signs[dept]} sign(s) of its letter, the norm is {int(want['dept_signs'])}")
        if evacuation[dept] < want.get("evacuation_plans", 0):
            problems.append(f"norms: department {dept} has {evacuation[dept]} plan(s) of evacuation, the norm is {int(want['evacuation_plans'])}")
    buckets: dict[tuple[int, int], list[tuple[tuple[int, int, int], float]]] = {}
    for pos, distance in reaches:
        buckets.setdefault((pos[0] // 8, pos[2] // 8), []).append((pos, distance))
    seen_ok = 0
    blind: dict[str, int] = {}
    widest = int(max(reach, far_reach))
    for cell in in_rooms:
        x, y, z = cell
        found = False
        for bx in range((x - widest) // 8, (x + widest) // 8 + 1):
            for bz in range((z - widest) // 8, (z + widest) // 8 + 1):
                for pos, distance in buckets.get((bx, bz), ()):
                    if -1 <= pos[1] - y <= 6 and (pos[0] - x) ** 2 + (pos[2] - z) ** 2 <= distance * distance:
                        found = True
                        break
                if found:
                    break
            if found:
                break
        if found:
            seen_ok += 1
        else:
            room = bare(graph.areas[graph.area_of[cell]].room)
            blind[room] = blind.get(room, 0) + 1
    share = round(seen_ok / max(1, len(in_rooms)), 3)
    report["mark_in_sight"] = {"share": share, "blind_rooms": dict(sorted(blind.items(), key=lambda kv: -kv[1])[:8])}
    if want.get("mark_in_sight") is not None and share < want["mark_in_sight"]:
        problems.append(f"norms: a sign, plan, stripe or landmark is within {int(reach)} blocks of {share:.0%} of the floor, the norm "
                        f"is {want['mark_in_sight']:.0%} (blind: {', '.join(list(blind)[:6])})")

    # Traps: places for every kind, spread out, by meaning; none takes a slot, the front of a door or the only way.
    slots = [tuple(slot) for group in plan.slots.values() for slot in group]
    fronts_of_doors = set()
    for pos, state in plan.cells.items():
        namespace, path, props = split(state)
        if path == "door" and props.get("half") == "lower":
            fx, fz = DIRS[props["facing"]]
            fronts_of_doors.add((pos[0] + fx, pos[1], pos[2] + fz))
            fronts_of_doors.add((pos[0] - fx, pos[1], pos[2] - fz))
    places: dict[str, list[tuple[int, int, int]]] = {kind_name: [] for kind_name in TRAP_KINDS}
    for name, entry in plan.objects.items():
        kind_name = trap_place_kind(name)
        if kind_name is not None:
            places.setdefault(kind_name, []).append(tuple(entry["pos"]))
    report["trap_places"] = {k: len(v) for k, v in places.items()}
    spacing = want.get("trap_spacing", 0)
    # v0.6.4: a way round a trap does not go through a door the seed may shut.
    seed_doors = {tuple(entry["pos"]) for name, entry in plan.objects.items() if name.startswith("door_variant_")}
    for kind_name, cells in places.items():
        if len(cells) < want.get("trap_places", 0):
            problems.append(f"norms: {len(cells)} place(s) for traps of kind {kind_name}, the norm is {int(want['trap_places'])}")
        for i, a in enumerate(cells):
            for b in cells[i + 1:]:
                if a[1] // 5 == b[1] // 5 and abs(a[0] - b[0]) + abs(a[2] - b[2]) < spacing:
                    problems.append(f"norms: two places of {kind_name} traps too close: {list(a)} and {list(b)}")
            if kind_name in ("bell", "spring_door"):
                if not is_bell_place(plan, a):
                    problems.append(f"norms: the {kind_name}'s place {list(a)} is not over a door on its wall")
                continue
            # v0.6.4: the hospital's own — a tray on a gurney, a doll in a locker (its front free), a sensor and a phone on
            # a wall.
            if kind_name == "tray":
                if split(plan.get(*a))[1] != "gurney":
                    problems.append(f"norms: the tray's place {list(a)} is no gurney")
                continue
            if kind_name == "doll_locker":
                namespace, path, props = split(plan.get(*a))
                facing = props.get("facing", "north")
                front = (a[0] + DIRS[facing][0], a[1], a[2] + DIRS[facing][1])
                # trial.Traps#fits: the floor in front free, or a mark on it (the doll's leg takes its place).
                if path != "locker" or props.get("half") != "lower" or (plan.get(*front) != AIR and split(plan.get(*front))[1] != "floor_mark") \
                        or front not in edges:
                    problems.append(f"norms: the doll locker's place {list(a)} is no locker with a free floor in front")
                continue
            if kind_name in ("motion_sensor", "phone"):
                if not is_wall_place(plan, a):
                    problems.append(f"norms: the {kind_name}'s place {list(a)} is not on a wall")
                elif not zone_way_round(edges, trap_zone(plan, kind_name, a, edges), a, blocked=seed_doors):
                    problems.append(f"norms: the {kind_name}'s place {list(a)} has no way round it for a creeping body")
                continue
            if plan.get(*a) != AIR or a not in edges:
                problems.append(f"norms: the {kind_name} trap's place {list(a)} is not air on a floor")
                continue
            if any(abs(a[0] - s[0]) + abs(a[2] - s[2]) <= 2 and abs(a[1] - s[1]) <= 2 for s in slots):
                problems.append(f"norms: the {kind_name} trap's place {list(a)} is by a slot")
            if a in fronts_of_doors:
                problems.append(f"norms: the {kind_name} trap's place {list(a)} is in front of a door")
            if kind_name in ("gas", "doll") and not zone_way_round(edges, trap_zone(plan, kind_name, a, edges), a, blocked=seed_doors):
                # v0.6.4: round the reach a creeping body keeps out of, not only round its block.
                problems.append(f"norms: the {kind_name} trap's place {list(a)} has no way round it for a creeping body")
            if kind_name in ("bear_trap", "gas", "doll"):
                # A way round it: its neighbours stay joined within 6 blocks without it.
                near = [n for n in edges[a]]
                if len(near) > 1:
                    start = near[0]
                    reached = {start}
                    queue = deque([start])
                    while queue:
                        cell = queue.popleft()
                        for nxt in edges[cell]:
                            if nxt != a and nxt not in reached and abs(nxt[0] - a[0]) <= 6 and abs(nxt[2] - a[2]) <= 6:
                                reached.add(nxt)
                                queue.append(nxt)
                    if not all(n in reached for n in near):
                        problems.append(f"norms: the {kind_name} trap's place {list(a)} has no way round it")
    return report, problems


DEPARTMENT_COLOURS = {"a": (70, 132, 82), "b": (168, 134, 56), "c": (70, 108, 160), "d": (128, 130, 126), "e": (90, 84, 92),
                      "exit": (150, 50, 44)}


def scheme(plan: MapPlan, base: int, path: Path) -> None:
    """
    Stage 24: the scheme of a floor — the departments in their colours, walls, doors, hiding places (white), patrol
    routes (red), the slots of the objectives (yellow), signs and plans (cyan), the stripes on the floor, the red lamps,
    the landmarks (stars) and the places of traps (magenta); the light of the lamps with the power on as brightness.
    """
    from PIL import Image, ImageDraw

    scale = 12
    image = Image.new("RGB", (plan.sx * scale, plan.sz * scale + 40), (8, 8, 10))
    draw = ImageDraw.Draw(image)
    light = flood_light(plan, True)
    feet = base + 1
    dept_at: dict[tuple[int, int], str] = {}
    for room, (room_base, x1, z1, x2, z2) in sorted(plan.rooms.items(), key=lambda kv: -(kv[1][3] - kv[1][1] + 1) * (kv[1][4] - kv[1][2] + 1)):
        if room_base != base:
            continue
        dept = plan.departments.get(room)
        if dept:
            for x in range(x1, x2 + 1):
                for z in range(z1, z2 + 1):
                    dept_at[(x, z)] = dept
    for z in range(plan.sz):
        for x in range(plan.sx):
            state = plan.get(x, feet, z)
            what = kind(state)
            box = (x * scale, z * scale, x * scale + scale - 1, z * scale + scale - 1)
            if what == "full":
                colour = (46, 46, 50)
            elif what == "door":
                colour = (200, 200, 200)
            else:
                dept = dept_at.get((x, z))
                colour = DEPARTMENT_COLOURS.get(dept, (30, 30, 34)) if dept else (20, 20, 24)
                level = max(light.get((x, feet, z), 0), light.get((x, feet + 1, z), 0))
                factor = 0.35 + 0.65 * min(1.0, level / 12)
                colour = tuple(int(c * factor) for c in colour)
                if what != "none":
                    colour = tuple(min(255, c + 30) for c in colour)
            draw.rectangle(box, fill=colour)
            namespace, name, props = split(state)
            if name == "floor_mark" and props.get("mark", "").startswith("stripe_"):
                stripe = {"green": (110, 220, 120), "ochre": (240, 200, 90), "blue": (110, 170, 255), "gray": (220, 220, 220),
                          "red": (255, 80, 70)}[props["mark"][len("stripe_"):]]
                draw.rectangle((x * scale + 4, z * scale + 4, x * scale + 7, z * scale + 7), fill=stripe)
    for _, spot, stand in hiding_spots(plan):
        if spot[1] == feet:
            draw.ellipse((spot[0] * scale + 3, spot[2] * scale + 3, spot[0] * scale + 8, spot[2] * scale + 8), fill=(240, 240, 240))
    for pos, state in plan.cells.items():
        x, y, z = pos
        if not base < y <= base + plan.height + 1:
            continue
        namespace, name, props = split(state)
        if name in ("sign", "poster") and props.get("part") == "0":
            draw.rectangle((x * scale + 2, z * scale + 2, x * scale + 9, z * scale + 9), outline=(80, 230, 230), width=2)
        if name == "lamp" and props.get("kind") == "alarm":
            draw.ellipse((x * scale + 1, z * scale + 1, x * scale + 10, z * scale + 10), outline=(255, 40, 40), width=2)
    for name, points in sorted(plan.routes.items()):
        line = [(p[0] * scale + scale // 2, p[2] * scale + scale // 2) for p in points if p[1] == feet]
        if len(line) > 1:
            draw.line(line, fill=(220, 60, 60), width=2)
    for group, slots in plan.slots.items():
        for x, y, z in slots:
            if base < y <= base + plan.height:
                draw.rectangle((x * scale + 3, z * scale + 3, x * scale + 8, z * scale + 8), fill=(250, 220, 40))
    for name, entry in plan.objects.items():
        x, y, z = entry["pos"]
        if name.startswith("trap_") and base < y <= base + plan.height:
            draw.line((x * scale + 1, z * scale + 1, x * scale + 10, z * scale + 10), fill=(250, 60, 250), width=2)
            draw.line((x * scale + 10, z * scale + 1, x * scale + 1, z * scale + 10), fill=(250, 60, 250), width=2)
    for label, (x, y, z) in plan.landmarks:
        if base < y <= base + plan.height + 6:
            cx, cz = x * scale + scale // 2, z * scale + scale // 2
            draw.polygon([(cx, cz - 9), (cx + 3, cz - 3), (cx + 9, cz - 2), (cx + 4, cz + 2), (cx + 6, cz + 9), (cx, cz + 5),
                          (cx - 6, cz + 9), (cx - 4, cz + 2), (cx - 9, cz - 2), (cx - 3, cz - 3)], fill=(255, 230, 90))
    legend_y = plan.sz * scale + 6
    x0 = 6
    for dept, colour in DEPARTMENT_COLOURS.items():
        draw.rectangle((x0, legend_y, x0 + 14, legend_y + 14), fill=colour)
        draw.text((x0 + 18, legend_y + 2), dept.upper(), fill=(220, 220, 220))
        x0 += 60
    draw.text((x0 + 10, legend_y + 2), "white: hiding  red: patrols  yellow: slots  cyan: signs  magenta: traps  star: landmark",
              fill=(220, 220, 220))
    path.parent.mkdir(parents=True, exist_ok=True)
    image.save(path)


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

def reverb_of(name: str, box: list[int]) -> str:
    """How a room sounds (stage 10 gives it its reverb): by its volume; a corridor is a corridor, and so is a gallery, a
    passage, an arcade or a tunnel (stage 24)."""
    volume = (box[3] - box[0] + 1) * (box[4] - box[1] + 1) * (box[5] - box[2] + 1)
    if any(word in name for word in ("corridor", "gallery", "passage", "arcade", "tunnel")):
        return "corridor"
    if "stair" in name:
        return "stairwell"
    return "small" if volume < 120 else "room" if volume < 500 else "large" if volume < 1500 else "hall"


def package(plan: MapPlan, graph: RoomGraph | None = None) -> tuple[dict, bytes]:
    """The markup (map.json) and the raw blocks (blocks.bin before gzip) of the plan's map package."""
    from mappack import FORMAT, encode_blocks

    graph = graph if graph is not None else room_graph(plan)
    rooms = {name: box for name, box in plan.zones.items() if name.startswith("room_")}
    start = plan.start
    if start is None and plan.spawns:
        x, y, z = plan.spawns[0][:3]
        inside = [name for name, b in rooms.items() if b[0] <= x <= b[3] and b[1] <= y <= b[4] and b[2] <= z <= b[5]]
        start = min(inside, key=lambda n: (rooms[n][3] - rooms[n][0]) * (rooms[n][4] - rooms[n][1]) * (rooms[n][5] - rooms[n][2])) if inside else None
    containers = []
    for (x, y, z), state in sorted(plan.cells.items(), key=lambda item: (item[0][1], item[0][2], item[0][0])):
        namespace, path, props = split(state)
        if namespace == "polnoch" and path in CONTAINERS:
            containers.append([x, y, z, path])
    vents: dict[str, dict] = {}
    for name, box in plan.forbidden.items():
        if name.startswith("duct"):
            holes = [list(hole) for hole in plan.vents
                     if box[0] - 1 <= hole[0] <= box[3] + 1 and box[1] <= hole[1] <= box[4] and box[2] - 1 <= hole[2] <= box[5] + 1]
            vents[name] = {"box": box, "holes": holes}
    lamps: dict[str, dict] = {}
    for name, b in rooms.items():
        inside = [pos for pos in plan.powered if b[0] <= pos[0] <= b[3] and b[1] <= pos[1] <= b[4] + 1 and b[2] <= pos[2] <= b[5]]
        if inside:
            lamps[name] = {"box": b, "lamps": len(inside)}
    meta = {
        "format": FORMAT,
        "id": plan.id,
        "size": [plan.sx, plan.sy, plan.sz],
        "start": start,
        "exit": "exit" if "exit" in plan.zones else None,
        "spawns": plan.spawns,
        "objects": list(plan.objects.values()),
        "slots": plan.slots,
        "zones": plan.zones,
        "routes": plan.routes,
        "search_points": plan.search_points,
        "forbidden": plan.forbidden,
        "tripwires": plan.tripwires,
        "hiding_spots": [[*spot, what] for what, spot, _ in hiding_spots(plan)],
        "containers": containers,
        "vents": vents,
        "cameras": plan.cameras,
        "light_zones": lamps,
        "reverb_zones": {name: {"box": b, "reverb": reverb_of(name, b)} for name, b in rooms.items()},
        "fog_zones": plan.fog_zones,
        "areas": [] if graph is None else [{"room": area.room, "box": area.box} for area in graph.areas],
        "portals": [] if graph is None else [{"areas": portal.areas, "kind": portal.kind, "center": list(portal.center),
                                              "cells": [list(cell) for cell in portal.cells], "doors": [list(cell) for cell in portal.doors]}
                                             for portal in graph.portals],
        # v0.6.1: the department of each room (MapTemplate.departmentAt): its lamps take the department's colour.
        "departments": {name: plan.departments[name[len("room_"):]] for name in sorted(rooms) if name[len("room_"):] in plan.departments},
    }
    return meta, encode_blocks((plan.sx, plan.sy, plan.sz), plan.get)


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
                label = {"north": "^", "south": "v", "west": "<", "east": ">"}[props["facing"]] if lock == "bolted" else "D"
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
            lamp = plan.get(x, base + plan.height, z)
            if not is_lamp(lamp):
                lamp = plan.get(x, base + plan.height - 1, z)
            if is_lamp(lamp):
                on = light_of(lamp, False) or (power and (x, base + plan.height, z) in plan.powered)
                draw.ellipse((x * scale + 6, z * scale + 6, x * scale + 13, z * scale + 13), fill=(255, 230, 90) if on else (110, 100, 60))
    for group, slots in plan.slots.items():
        for x, y, z in slots:
            if base < y <= base + plan.height:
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


# Colours of the isometric preview by block name (the first word that matches); the top face is the lightest.
ISO_COLOURS = [
    ("door", (150, 104, 60)), ("locker", (70, 150, 160)), ("crate", (60, 130, 140)), ("cot", (110, 160, 170)),
    ("supply_box", (190, 150, 50)), ("nightstand", (190, 150, 50)), ("medicine_cabinet", (220, 220, 230)), ("strongbox", (120, 120, 130)),
    ("tripwire", (255, 60, 60)), ("broken_glass", (200, 220, 230)), ("puddle", (60, 90, 160)), ("floor_grate", (90, 90, 100)),
    ("copper_bulb", (255, 220, 120)), ("lantern", (255, 220, 120)), ("sea_lantern", (200, 240, 240)), ("redstone_lamp", (255, 200, 120)),
    ("cyan_terracotta", (70, 120, 125)), ("yellow_terracotta", (190, 150, 60)), ("light_gray_terracotta", (140, 120, 115)),
    ("white_terracotta", (210, 180, 165)), ("calcite", (225, 225, 222)), ("carpet", (160, 50, 50)), ("concrete", (120, 120, 125)),
    ("andesite", (135, 135, 135)), ("diorite", (200, 200, 200)), ("smooth_stone", (165, 165, 165)), ("planks", (140, 105, 65)),
    ("log", (120, 90, 55)), ("bookshelf", (120, 80, 50)), ("barrel", (130, 95, 55)), ("iron", (200, 200, 205)), ("quartz", (235, 232, 226)),
    ("wool", (235, 235, 235)), ("deepslate", (70, 70, 75)), ("slab", (165, 165, 165)), ("stairs", (140, 105, 65)),
    # Stage 23: the Institute's own blocks.
    ("painted_wall", (150, 160, 150)), ("tiled_wall", (200, 210, 208)), ("plaster_wall", (200, 196, 186)), ("concrete_wall", (120, 120, 116)),
    ("linoleum", (110, 72, 58)), ("floor_tile", (150, 110, 84)), ("terrazzo", (140, 138, 130)), ("concrete_floor", (120, 120, 116)),
    ("steel_floor", (100, 104, 108)), ("ceiling_panel", (210, 206, 196)), ("signal_lamp", (120, 200, 120)), ("lamp", (255, 230, 150)),
    ("radiator", (140, 140, 136)), ("window", (180, 182, 172)), ("table", (150, 158, 150)), ("desk", (110, 74, 52)),
    ("counter", (196, 196, 188)), ("operating_table", (150, 154, 154)), ("shelf", (120, 84, 60)), ("steel_cabinet", (100, 112, 104)),
    ("screen", (200, 198, 188)), ("curtain", (150, 170, 156)), ("bench", (120, 84, 60)), ("rug", (130, 50, 44)), ("bucket", (200, 200, 192)), ("drum", (90, 100, 108)),
    # Stage 16: the foundry «Ржавчина».
    ("brick_wall", (124, 74, 60)), ("sheet_wall", (96, 100, 90)), ("cast_iron_floor", (92, 90, 86)), ("conveyor", (54, 54, 54)),
    ("boiler", (60, 56, 52)), ("cupola", (120, 80, 60)), ("mold_part", (110, 108, 100)), ("ladle", (80, 76, 72)), ("coal_heap", (40, 40, 44)),
    ("steam_valve", (170, 50, 40)), ("embers", (230, 100, 40)), ("slag", (200, 90, 40)), ("crane_hook", (140, 140, 136)),
    # Stage 17: the archive «Тишина».
    ("oak_panel", (106, 76, 50)), ("vault_wall", (136, 140, 128)), ("parquet", (124, 90, 58)), ("stack_shelf", (120, 112, 92)),
    ("mobile_shelf", (96, 116, 108)), ("card_cabinet", (140, 104, 62)), ("post_station", (170, 132, 60)), ("shelf_rubble", (90, 80, 70)),
    ("flat_file", (118, 84, 56)), ("reading_lamp", (70, 150, 100)), ("typewriter", (50, 52, 52)), ("globe", (80, 110, 110)), ("bust", (190, 186, 172)),
    ("book_cart", (130, 92, 60)), ("microfilm_reader", (120, 130, 122)), ("paper_stack", (180, 170, 140)), ("newspaper_rack", (190, 182, 158)),
    ("post_tube", (170, 140, 70)), ("noise_book", (40, 100, 112)),
    ("bars", (60, 60, 58)), ("step", (140, 138, 130)), ("code_plate", (150, 60, 50)), ("fallen_gurney", (150, 154, 150)),
]


def iso_colour(state: str) -> tuple[int, int, int]:
    path = split(state)[1]
    for word, colour in ISO_COLOURS:
        if word in path:
            return colour
    return (150, 150, 150)


def preview_iso(plan: MapPlan, base: int, path: Path, cut: int = 2) -> None:
    """
    An isometric picture of one floor, the walls cut `cut` blocks above the floor (a doll's house seen from the south
    east): the floor, the furniture, the doors, where the rooms are — what a person checks a generated map by.
    """
    from PIL import Image, ImageDraw

    half_w, half_h, rise = 6, 3, 7
    top = base + cut
    width = (plan.sx + plan.sz) * half_w + 4
    height = (plan.sx + plan.sz) * half_h + (cut + 2) * rise + 8
    image = Image.new("RGB", (width, height), (12, 12, 16))
    draw = ImageDraw.Draw(image)
    origin_x = plan.sz * half_w + 2
    origin_y = (cut + 1) * rise + 4

    def corner(x: float, y: float, z: float) -> tuple[float, float]:
        return origin_x + (x - z) * half_w, origin_y + (x + z) * half_h - (y - base) * rise

    def shade(colour: tuple[int, int, int], factor: float) -> tuple[int, int, int]:
        return tuple(max(0, min(255, int(channel * factor))) for channel in colour)

    cells = [(pos, state) for pos, state in plan.cells.items() if base <= pos[1] <= top]
    cells.sort(key=lambda item: (item[0][0] + item[0][2], item[0][1], item[0][0]))
    for (x, y, z), state in cells:
        colour = iso_colour(state)
        what = kind(state)
        thick = 1.0 if what in ("full", "door", "hiding", "part") else (what if isinstance(what, float) else 0.1)
        h = y + thick
        if y == top and what == "full":
            # The cut through a wall: darker, so rooms stand out.
            colour = shade(colour, 0.55)
        draw.polygon([corner(x, h, z), corner(x + 1, h, z), corner(x + 1, h, z + 1), corner(x, h, z + 1)], fill=shade(colour, 1.1))
        draw.polygon([corner(x, y, z + 1), corner(x + 1, y, z + 1), corner(x + 1, h, z + 1), corner(x, h, z + 1)], fill=shade(colour, 0.8))
        draw.polygon([corner(x + 1, y, z), corner(x + 1, y, z + 1), corner(x + 1, h, z + 1), corner(x + 1, h, z)], fill=shade(colour, 0.65))
    for name, (room_base, x1, z1, x2, z2) in plan.rooms.items():
        if room_base == base:
            cx, cy = corner((x1 + x2 + 1) / 2, base + 1, (z1 + z2 + 1) / 2)
            draw.text((cx - 3 * len(name), cy - 5), name, fill=(255, 255, 255))
    path.parent.mkdir(parents=True, exist_ok=True)
    image.save(path)


# --- Stage 24, part 3: the gallery of the places ---------------------------------------------------------------------

GALLERY_EYE = 1.62
# Cells of a room a camera is tried from, and cells it should see (every k-th, so a big hall costs what a small one does).
GALLERY_CANDIDATES = 48
GALLERY_TARGETS = 72


def _sees(plan: MapPlan, a: tuple[float, float, float], b: tuple[float, float, float]) -> bool:
    """
    Whether nothing whole stands between two points (a full block stops the sight; glass, bars and furniture do not; v0.6.5:
    a curtain or a sheet does; v0.8.0: a door does and a locker, taller than the eye: cameras of the gallery filmed them
    point-blank in the corridors with a partition).
    """
    ax, ay, az = a
    bx, by, bz = b
    steps = int(max(abs(bx - ax), abs(by - ay), abs(bz - az)) * 3) + 1
    last = None
    for i in range(1, steps):
        t = i / steps
        cell = (math.floor(ax + (bx - ax) * t), math.floor(ay + (by - ay) * t), math.floor(az + (bz - az) * t))
        if cell == last:
            continue
        last = cell
        state = plan.get(*cell)
        if state != AIR and (kind(state) in ("full", "door") or split(state)[1] in SIGHT_STOPPERS):
            return False
    return True


def _clear(state: str) -> bool:
    return state == AIR or kind(state) == "none"


def gallery(plan: MapPlan, graph: RoomGraph | None = None) -> list[dict]:
    """
    Stage 24, part 3, «галерея CI: кадр каждого типа места на свету, в темноте и в ПНВ»: where the camera of the gallery
    stands for each type of place of the catalogue (`plan.places`). The largest room of the type is filmed; the camera
    stands on a cell of it a player can stand on — on the floor, with room for the head — from which it sees the most of
    the room at the height of the eyes (the cells tried and the cells to see are every k-th of the room, so a hall costs
    what a closet does), the farthest such cell from the middle of the room winning a tie; it looks at the middle of what
    it sees, a little down (up in a room two floors high). The client test films every one in the dark, in night vision
    and with the power on (PolnochClientGameTest.playGallery); tools/ci/gallery.py lays the frames out in sheets.
    """
    graph = graph if graph is not None else room_graph(plan)
    if graph is None or not plan.places:
        return []
    cells_of: dict[str, list[tuple[int, int, int]]] = {}
    for cell, index in graph.area_of.items():
        cells_of.setdefault(bare(graph.areas[index].room), []).append(cell)
    largest: dict[str, tuple[int, str]] = {}
    for room, place in sorted(plan.places.items()):
        count = len(cells_of.get(room, []))
        if count and (place not in largest or count > largest[place][0]):
            largest[place] = (count, room)
    spots: list[dict] = []
    for place in sorted(largest):
        room = largest[place][1]
        # On the floor itself (not on a slab, a bed or a step), with nothing a body bumps into at the feet or the head
        # (the cladding of the walls, snow, marks on the floor are nothing).
        cells = sorted(c for c in cells_of[room] if abs(graph.standable.get(c, c[1] + 1.0) - c[1]) < 0.01
                       and _clear(plan.get(*c)) and _clear(plan.get(c[0], c[1] + 1, c[2])))
        if not cells:
            continue
        targets = cells[::max(1, len(cells) // GALLERY_TARGETS)]
        candidates = cells[::max(1, len(cells) // GALLERY_CANDIDATES)]
        middle_x = sum(c[0] for c in cells) / len(cells) + 0.5
        middle_z = sum(c[2] for c in cells) / len(cells) + 0.5
        best = None
        for cx, cy, cz in candidates:
            eye = (cx + 0.5, cy + GALLERY_EYE, cz + 0.5)
            seen = [t for t in targets if t != (cx, cy, cz) and _sees(plan, eye, (t[0] + 0.5, t[1] + 1.0, t[2] + 0.5))]
            if not seen:
                continue
            spread = (cx + 0.5 - middle_x) ** 2 + (cz + 0.5 - middle_z) ** 2
            score = (len(seen), round(spread, 3))
            if best is None or score > best[0]:
                best = (score, (cx, cy, cz), seen)
        if best is None:
            continue
        (_, (cx, cy, cz), seen) = best
        look_x = sum(t[0] for t in seen) / len(seen) + 0.5 - (cx + 0.5)
        look_y = sum(t[1] for t in seen) / len(seen) + 1.0 - (cy + GALLERY_EYE)
        look_z = sum(t[2] for t in seen) / len(seen) + 0.5 - (cz + 0.5)
        yaw = round(math.degrees(math.atan2(-look_x, look_z)), 1)
        across = max(1.0, (look_x ** 2 + look_z ** 2) ** 0.5)
        tall = all(plan.get(cx, cy + up, cz) == AIR for up in range(2, 8))
        pitch = -10.0 if tall else round(min(18.0, max(4.0, math.degrees(math.atan2(-look_y, across)) + 4.0)), 1)
        spots.append({"type": place, "room": room, "feet": [cx, cy, cz], "yaw": yaw, "pitch": pitch, "sees": round(len(seen) / len(targets), 2)})
    return spots
