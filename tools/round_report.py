#!/usr/bin/env python3
"""Draws the map of a round from its record and sums the round up.

    python tools/round_report.py RECORD [RECORD...] [--out DIR] [--maps DIR] [--scale N]

A record is the file the server writes for every round since stage 22:
polnoch/records/<date>_<time>_<trial>_<seed>_r<round>.jsonl.gz in the game folder (the path is in the results in the
chat of the round's host). Its lines are described in src/main/java/dev/polnoch/trial/RoundRecorder.java.

For each record the script writes into DIR (default build/reports/rounds):
  <record>.png  a plan of every floor of the map with the paths of the players (a colour each, a circle where they
                started, a square where they ended), the paths of the enemies (grey, red while they chased), the places
                of the detections (red crosses), grabs (purple rings) and hits (orange dots);
  <record>.txt  the summary: how the round ended, its time, what each player did (way walked, time hidden, noises),
                what the enemies did (time in each state), detections, grabs, hits, and the tick budget of the round.
The summary is printed too. The map is drawn from the map file of the mod (src/main/resources/polnoch/maps/<map>.json);
a map built by code (Полигон-0) has no file, and its plan is the paths alone.
"""

from __future__ import annotations

import argparse
import gzip
import json
import math
import sys
from collections import Counter, defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from polnoch_tools import BUILD, RESOURCES  # noqa: E402

MAPS = RESOURCES / "polnoch" / "maps"
PLAYER_COLOURS = [(46, 134, 222), (16, 172, 132), (243, 104, 224), (255, 159, 67), (84, 160, 255), (29, 209, 161)]
ENEMY_COLOUR = (120, 120, 120)
CHASE_COLOUR = (220, 40, 40)
WALL = (52, 54, 60)
FURNITURE = (110, 104, 96)
FLOOR = (222, 219, 210)
VOID = (250, 250, 248)
TEXT = (20, 20, 20)
# Blocks a body walks through or that stand on the floor without walling it off.
PASSABLE = ("air", "door", "carpet", "slab", "stairs", "trapdoor", "button", "lever", "torch", "lantern", "bulb", "light", "pressure_plate",
            "rail", "sign", "banner", "flower", "tripwire", "puddle", "broken_glass", "snare", "bars", "pane", "chain", "ladder", "barrier")
FURNITURE_BLOCKS = ("polnoch:locker", "polnoch:crate", "polnoch:cot", "polnoch:nightstand", "polnoch:supply_box", "polnoch:medicine_cabinet",
                    "polnoch:strongbox", "barrel", "bookshelf", "table", "shelf", "log", "chest", "lectern", "observer", "smoker", "loom", "anvil")
# A jump of the sampled place farther than this is a teleport (into a hiding spot, to the spawn), not a walk.
JUMP = 3.0


# --- Reading -----------------------------------------------------------------------------------------------

def read_record(path: Path) -> list[dict]:
    opener = gzip.open if path.suffix == ".gz" else open
    with opener(path, "rt", encoding="utf-8") as file:
        return [json.loads(line) for line in file if line.strip()]


def read_map(map_id: str, maps: Path) -> dict | None:
    namespace, _, name = map_id.partition(":")
    path = maps / f"{name}.json"
    if not path.exists():
        return None
    data = json.loads(path.read_text(encoding="utf-8"))
    return data if data.get("id") == map_id else None


def unpack_blocks(data: dict) -> list[int]:
    """Palette indices in the order y, z, x ("i*n" is a run of n)."""
    out: list[int] = []
    for token in data["blocks"].split():
        if "*" in token:
            index, count = token.split("*")
            out.extend([int(index)] * int(count))
        else:
            out.append(int(token))
    return out


def classify(entry: str) -> str:
    name = entry.split("[")[0]
    if name == "minecraft:air":
        return "air"
    if any(word in name for word in FURNITURE_BLOCKS):
        return "furniture"
    if any(word in name for word in PASSABLE):
        return "open"
    return "wall"


class Plan:
    """The blocks of a map, and its floors (the heights the rooms stand on)."""

    def __init__(self, data: dict):
        self.size_x, self.size_y, self.size_z = data["size"]
        kinds = [classify(entry) for entry in data["palette"]]
        self.kinds = [kinds[index] for index in unpack_blocks(data)]
        floors = sorted({zone[1] for name, zone in data.get("zones", {}).items() if name.startswith("room_")})
        self.floors = floors or [1]

    def kind(self, x: int, y: int, z: int) -> str:
        if not (0 <= x < self.size_x and 0 <= y < self.size_y and 0 <= z < self.size_z):
            return "air"
        return self.kinds[(y * self.size_z + z) * self.size_x + x]


# --- The round -----------------------------------------------------------------------------------------------

class Round:
    def __init__(self, lines: list[dict]):
        if not lines or lines[0].get("type") != "header":
            raise ValueError("not a round record: the first line is not a header")
        self.header = lines[0]
        self.origin = self.header.get("origin", [0, 0, 0])
        self.players = {player["i"]: player for player in self.header.get("players", [])}
        self.samples = [line for line in lines if line["type"] == "pos"]
        self.events = [line for line in lines if line["type"] == "event"]
        self.noises = [line for line in lines if line["type"] == "noise"]
        results = [line for line in lines if line["type"] == "results"]
        self.results = results[-1] if results else None
        self.last_tick = max((line.get("t", 0) for line in lines), default=0)

    def local(self, pos: list[float]) -> tuple[float, float, float]:
        return pos[0] - self.origin[0], pos[1] - self.origin[1], pos[2] - self.origin[2]

    def player_tracks(self) -> dict[int, list[tuple[int, tuple[float, float, float], str]]]:
        tracks: dict[int, list] = defaultdict(list)
        for sample in self.samples:
            for entry in sample.get("players", []):
                hiding = entry[5] if len(entry) > 5 else ""
                tracks[entry[0]].append((sample["t"], self.local(entry[1:4]), "" if hiding == "none" else hiding))
        return tracks

    def enemy_tracks(self) -> dict[int, list[tuple[int, tuple[float, float, float], str]]]:
        tracks: dict[int, list] = defaultdict(list)
        for sample in self.samples:
            for entry in sample.get("enemies", []):
                tracks[entry[0]].append((sample["t"], self.local(entry[1:4]), entry[4]))
        return tracks

    def name(self, index: int) -> str:
        return self.players.get(index, {}).get("name", f"player {index}")


def floor_of(y: float, floors: list[int]) -> int:
    """The floor a height belongs to: the highest floor not above it."""
    best = 0
    for i, floor in enumerate(floors):
        if y >= floor - 0.5:
            best = i
    return best


# --- Summary ---------------------------------------------------------------------------------------------------

def summary(record: Path, round_: Round) -> str:
    header = round_.header
    lines = [f"Round #{header.get('round')} of {header.get('trial')} on {header.get('map')}, seed {header.get('seed')}, "
             f"mod {header.get('mod')} (format {header.get('format')}), started {header.get('started')}",
             f"Record: {record}"]
    results = round_.results
    if results:
        lines.append(f"Outcome: {results['outcome']}, rating {results['rating']}, {results['seconds'] // 60}:{results['seconds'] % 60:02d}; "
                     f"stages {results['stages'][0]}/{results['stages'][1]}, tasks {results['tasks'][0]}/{results['tasks'][1]}; "
                     f"detections {results['detections']}, revives {results['revives']}, cooperative {results['cooperative']}; "
                     f"tripwires hung {results['tripwires'][0]}, set off {results['tripwires'][1]}, cut {results['tripwires'][2]}")
    else:
        lines.append(f"Outcome: none (the record ends at tick {round_.last_tick} without results)")

    noises_by_player: dict[int, Counter] = defaultdict(Counter)
    for noise in round_.noises:
        if "p" in noise:
            noises_by_player[noise["p"]][noise["kind"]] += 1

    lines.append("Players:")
    for index, track in sorted(round_.player_tracks().items()):
        walked = 0.0
        hidden = 0
        for (_, a, _), (_, b, hiding) in zip(track, track[1:]):
            step = math.dist(a, b)
            if step <= JUMP:
                walked += step
            if hiding:
                hidden += 1
        noises = ", ".join(f"{kind} {count}" for kind, count in noises_by_player[index].most_common()) or "none"
        lines.append(f"  {round_.name(index)}: walked {walked:.0f} blocks, hidden {hidden / 4:.1f} s, noises: {noises}")

    states: dict[str, int] = Counter()
    for track in round_.enemy_tracks().values():
        for _, _, state in track:
            states[state] += 1
    if states:
        total = sum(states.values())
        shares = ", ".join(f"{state} {count * 100 / total:.0f}%" for state, count in states.most_common())
        lines.append(f"Enemies: {len(round_.enemy_tracks())}, time in states: {shares}")

    kinds = Counter(event["kind"] for event in round_.events)
    for kind in ("detected", "grabbed", "broke_free", "thrown", "hit", "revived", "module_used", "task_completed", "stage_completed"):
        if kinds[kind]:
            lines.append(f"  {kind}: {kinds[kind]}")
    for event in round_.events:
        if event["kind"] == "detected":
            x, y, z = round_.local(event["pos"])
            lines.append(f"  detection at {event['t'] / 20:.1f} s: {round_.name(event.get('p', -1))} at ({x:.0f}, {y:.0f}, {z:.0f}) by enemy {event.get('e')}")

    if results and "budget" in results:
        budget = results["budget"]
        lines.append(f"Tick budget: {budget['ticks']} ticks, {budget['average_ms']} ms a tick on average, {budget['worst_ms']} ms at worst; "
                     + ", ".join(f"{name.replace('_', ' ')} {values[0]} / {values[1]}" for name, values in budget.items()
                                 if isinstance(values, list)))
    return "\n".join(lines)


# --- Picture ---------------------------------------------------------------------------------------------------

def draw(round_: Round, plan: Plan | None, scale: int):
    from PIL import Image, ImageDraw, ImageFont

    if plan is not None:
        floors = plan.floors
        size_x, size_z = plan.size_x, plan.size_z
    else:
        floors = [1]
        points = [p for track in round_.player_tracks().values() for _, p, _ in track]
        points += [p for track in round_.enemy_tracks().values() for _, p, _ in track]
        size_x = int(max((p[0] for p in points), default=16)) + 4
        size_z = int(max((p[2] for p in points), default=16)) + 4

    margin, title = 10, 46
    panel_w, panel_h = size_x * scale, size_z * scale
    width = margin + len(floors) * (panel_w + margin)
    height = title + panel_h + margin + 54
    image = Image.new("RGB", (width, height), VOID)
    pen = ImageDraw.Draw(image)
    font = ImageFont.load_default()

    def corner(floor_index: int) -> tuple[int, int]:
        return margin + floor_index * (panel_w + margin), title

    def at(floor_index: int, x: float, z: float) -> tuple[float, float]:
        cx, cy = corner(floor_index)
        return cx + x * scale, cy + z * scale

    for i, floor in enumerate(floors):
        cx, cy = corner(i)
        pen.rectangle([cx, cy, cx + panel_w - 1, cy + panel_h - 1], fill=FLOOR if plan is None else VOID)
        if plan is not None:
            for z in range(plan.size_z):
                for x in range(plan.size_x):
                    body = plan.kind(x, floor, z)
                    head = plan.kind(x, floor + 1, z)
                    under = plan.kind(x, floor - 1, z)
                    if body == "wall" or head == "wall":
                        colour = WALL
                    elif body == "furniture" or head == "furniture":
                        colour = FURNITURE
                    elif under != "air":
                        colour = FLOOR
                    else:
                        continue
                    pen.rectangle([cx + x * scale, cy + z * scale, cx + (x + 1) * scale - 1, cy + (z + 1) * scale - 1], fill=colour)
        pen.text((cx, cy - 14), f"floor y={floor}", fill=TEXT, font=font)

    # Enemies under the players: grey, red while they chase.
    for track in round_.enemy_tracks().values():
        for (_, a, _), (_, b, state) in zip(track, track[1:]):
            if math.dist(a, b) > JUMP:
                continue
            fa, fb = floor_of(a[1], floors), floor_of(b[1], floors)
            if fa != fb:
                continue
            colour = CHASE_COLOUR if state in ("chase", "lost") else ENEMY_COLOUR
            pen.line([at(fa, a[0], a[2]), at(fb, b[0], b[2])], fill=colour, width=1 if colour == ENEMY_COLOUR else 2)

    for index, track in sorted(round_.player_tracks().items()):
        colour = PLAYER_COLOURS[index % len(PLAYER_COLOURS)]
        for (_, a, _), (_, b, _) in zip(track, track[1:]):
            fa, fb = floor_of(a[1], floors), floor_of(b[1], floors)
            if math.dist(a, b) > JUMP or fa != fb:
                continue
            pen.line([at(fa, a[0], a[2]), at(fb, b[0], b[2])], fill=colour, width=3)
        if track:
            _, start, _ = track[0]
            _, end, _ = track[-1]
            sx, sy = at(floor_of(start[1], floors), start[0], start[2])
            ex, ey = at(floor_of(end[1], floors), end[0], end[2])
            pen.ellipse([sx - 5, sy - 5, sx + 5, sy + 5], outline=colour, width=2)
            pen.rectangle([ex - 5, ey - 5, ex + 5, ey + 5], outline=colour, width=2)

    for event in round_.events:
        if "pos" not in event:
            continue
        x, y, z = round_.local(event["pos"])
        px, py = at(floor_of(y, floors), x, z)
        kind = event["kind"]
        if kind == "detected":
            pen.line([px - 6, py - 6, px + 6, py + 6], fill=CHASE_COLOUR, width=3)
            pen.line([px - 6, py + 6, px + 6, py - 6], fill=CHASE_COLOUR, width=3)
        elif kind == "grabbed":
            pen.ellipse([px - 7, py - 7, px + 7, py + 7], outline=(140, 60, 200), width=3)
        elif kind == "hit":
            pen.ellipse([px - 3, py - 3, px + 3, py + 3], fill=(255, 140, 0))

    header = round_.header
    results = round_.results
    outcome = f"{results['outcome']}, rating {results['rating']}, {results['seconds'] // 60}:{results['seconds'] % 60:02d}" if results else "no results"
    pen.text((margin, 6), f"{header.get('trial')} - seed {header.get('seed')} - round #{header.get('round')} - {outcome}", fill=TEXT, font=font)
    pen.text((margin, 20), f"mod {header.get('mod')}; players {len(round_.players)}, enemies {len(round_.enemy_tracks())}; "
                           f"detections {sum(1 for e in round_.events if e['kind'] == 'detected')}", fill=TEXT, font=font)

    legend_y = title + panel_h + margin
    x = margin
    for index in sorted(round_.player_tracks()):
        colour = PLAYER_COLOURS[index % len(PLAYER_COLOURS)]
        pen.line([x, legend_y + 6, x + 20, legend_y + 6], fill=colour, width=3)
        pen.text((x + 24, legend_y), round_.name(index), fill=TEXT, font=font)
        x += 34 + int(pen.textlength(round_.name(index), font=font))
    pen.text((margin, legend_y + 18), "circle - start, square - end; grey - enemies, red - chase; X - detection, ring - grab, dot - hit",
             fill=TEXT, font=font)
    return image


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("records", nargs="+", type=Path)
    parser.add_argument("--out", type=Path, default=BUILD / "reports" / "rounds")
    parser.add_argument("--maps", type=Path, default=MAPS)
    parser.add_argument("--scale", type=int, default=6, help="pixels per block")
    args = parser.parse_args()

    args.out.mkdir(parents=True, exist_ok=True)
    failed = False
    for record in args.records:
        try:
            round_ = Round(read_record(record))
        except (OSError, ValueError, KeyError, json.JSONDecodeError) as error:
            print(f"{record}: cannot read the record: {error}", file=sys.stderr)
            failed = True
            continue
        map_data = read_map(round_.header.get("map", ""), args.maps)
        plan = Plan(map_data) if map_data else None
        stem = record.name.split(".")[0]
        text = summary(record, round_)
        (args.out / f"{stem}.txt").write_text(text + "\n", encoding="utf-8")
        draw(round_, plan, args.scale).save(args.out / f"{stem}.png")
        print(text)
        print(f"wrote {args.out / (stem + '.png')}")
        print()
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
