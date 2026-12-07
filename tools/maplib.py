"""What every map plan of tools/gen_maps.py is made of and checked by.

A plan (MapPlan) is a grid of block states with the things a trial needs: spawns, objects, slots, zones, patrol routes,
search points, forbidden zones, places for tripwires. Because the Claude sandbox cannot run Minecraft, the game's rules
are repeated here and played on the plan before the game ever sees it:

* the way finding of the enemies (dev.polnoch.enemy.EnemyPaths: a body two blocks high, steps of at most 0.6, doors);
* block light, flooded from the lamps;
* the checks every map must pass (validate) and the pictures a person looks at instead of the game (preview).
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
}
# Light a block gives when it is lit (a copper bulb or a lamp with lit=true; lanterns always).
LIGHT = {
    "waxed_copper_bulb": 15, "waxed_exposed_copper_bulb": 12, "waxed_weathered_copper_bulb": 8, "waxed_oxidized_copper_bulb": 4,
    "redstone_lamp": 15, "lantern": 15, "soul_lantern": 10,
}
ALWAYS_LIT = {"lantern", "soul_lantern"}
# Blocks of objects only the script touches (lamps it lights, the bell of an alarm).
SCRIPTED = {"waxed_copper_bulb", "waxed_exposed_copper_bulb", "waxed_weathered_copper_bulb", "waxed_oxidized_copper_bulb", "redstone_lamp",
            "note_block"}
MOD = {
    "door": "door", "locker": "hiding", "crate": "hiding", "cot": "hiding", "supply_box": "part", "nightstand": "part",
    "medicine_cabinet": "part", "strongbox": "part", "broken_glass": "none", "puddle": "none", "floor_grate": "full", "tripwire": "none",
}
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
    # The floors (a name for the pictures, the y of the floor blocks) and how many blocks of air a room has.
    floors: list[tuple[str, int]] = field(default_factory=lambda: [("lower", 0), ("upper", 4)])
    height: int = 3
    # What the roadmap asks of the map at least.
    minimum: dict[str, int] = field(default_factory=lambda: {"rooms": 24, "hiding_spots": 31, "floors": 2, "vent_holes": 4})
    # Zones behind doors only the script opens: patrols need not be reachable from the spawn point (see validate).
    zoned: bool = False
    # More checks of this plan's own: functions of the plan that return a list of problems.
    checks: list = field(default_factory=list)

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



# --- What the maps are built of ---------------------------------------------------------------------------------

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


def bulb(sort: str, lit: bool) -> str:
    return f"minecraft:waxed_{sort}copper_bulb[lit={'true' if lit else 'false'}]"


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


def reaches_block(cells, pos: tuple[int, int, int], reach: float = 3.2) -> bool:
    """Whether someone standing in one of `cells` reaches the block at `pos` (eyes 1.6 up, the middle of the block)."""
    x, y, z = pos
    for cx in range(x - 4, x + 5):
        for cz in range(z - 4, z + 5):
            for cy in range(y - 4, y + 3):
                if (cx, cy, cz) in cells and ((cx - x) ** 2 + (cz - z) ** 2 + (cy + 1.6 - y - 0.5) ** 2) ** 0.5 <= reach:
                    return True
    return False


def validate(plan: MapPlan) -> list[str]:
    problems: list[str] = []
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
        for point in points:
            if tuple(point) not in walked:
                problems.append(f"route {name}: nobody walks to {point}" + ("" if plan.zoned else " through plain doors"))
    # A patrol is a round trip: every point must be reached from the one before it (the way down a floor is not the way
    # up), through doors an enemy opens.
    patrol = Walker(plan, {"none"})
    for name, points in plan.routes.items():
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

    counts = stats(plan)
    for what, least in plan.minimum.items():
        if counts[what] < least:
            problems.append(f"only {counts[what]} {what.replace('_', ' ')}, the map needs {least}")
    for check in plan.checks:
        problems.extend(check(plan))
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
            if split(lamp)[1] in LIGHT:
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
