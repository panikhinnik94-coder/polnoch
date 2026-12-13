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
}
# Light a block gives when it is lit (a copper bulb or a lamp with lit=true; lanterns always).
LIGHT = {
    "waxed_copper_bulb": 15, "waxed_exposed_copper_bulb": 12, "waxed_weathered_copper_bulb": 8, "waxed_oxidized_copper_bulb": 4,
    "redstone_lamp": 15, "lantern": 15, "soul_lantern": 10, "sea_lantern": 15,
}
ALWAYS_LIT = {"lantern", "soul_lantern", "sea_lantern"}
# Blocks of objects only the script touches (lamps it lights, the bell of an alarm).
SCRIPTED = {"waxed_copper_bulb", "waxed_exposed_copper_bulb", "waxed_weathered_copper_bulb", "waxed_oxidized_copper_bulb", "redstone_lamp",
            "note_block", "lamp", "signal_lamp"}
MOD = {
    "door": "door", "locker": "hiding", "crate": "hiding", "cot": "hiding", "supply_box": "part", "nightstand": "part",
    "medicine_cabinet": "part", "strongbox": "part", "broken_glass": "none", "puddle": "none", "floor_grate": "full", "tripwire": "none",
    # Stage 15: a gurney blocks its cell (players vault it, enemies shove it away); an IV stand is only in the way of a
    # careless body (it clatters, nobody stops).
    "gurney": "part", "iv_stand": "none",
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
    "floor_mark": "none", "wall_mark": "none", "cladding": "none", "sign": "none", "poster": "none",
    "table": "full", "desk": "full", "counter": "full", "operating_table": "full", "shelf": "full", "steel_cabinet": "full",
    "screen": "full", "bench": 0.5, "rug": 1 / 16, "bucket": "part", "drum": "full", "bars": "part", "step": "slab",
    "fallen_gurney": "full",
}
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
        return 0
    return LIGHT.get(path, 0)


def is_lamp(state: str) -> bool:
    return lamp_level(state) > 0


def light_of(state: str, power: bool) -> int:
    namespace, path, props = split(state)
    if not is_lamp(state):
        return 0
    if path in ALWAYS_LIT or props.get("lit") == "true":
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
            if path in ALWAYS_LIT or props.get("lit") == "true" or (power and pos in plan.powered):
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


def validate(plan: MapPlan, graph: RoomGraph | None = None) -> list[str]:
    problems: list[str] = []
    problems.extend(undrawn_states(plan))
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
    for check in plan.checks:
        problems.extend(check(plan))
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
    """How a room sounds (stage 10 gives it its reverb): by its volume; a corridor is a corridor."""
    volume = (box[3] - box[0] + 1) * (box[4] - box[1] + 1) * (box[5] - box[2] + 1)
    if "corridor" in name:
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
    ("screen", (200, 198, 188)), ("bench", (120, 84, 60)), ("rug", (130, 50, 44)), ("bucket", (200, 200, 192)), ("drum", (90, 100, 108)),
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
