#!/usr/bin/env python3
"""Sums up the night runs of the bots (stage 12).

    python tools/nightly_report.py build/nightly/results.jsonl [--expect N] [--out FILE]

NightlyGameTests (src/gametest) plays every map with pairs of bots of three manners — quiet, runner, noisy — against the
orderlies, seed after seed, and writes each round as a JSON object a line: the map, the manner, the seed, how it ended,
how long it took, how often the team was spotted, the tripwires set off and what a tick of the round cost. This script
turns those lines into a Markdown report: for each map and manner the share of rounds won, the detections and the time of
a round, the tick budget (average, 95th percentile and worst tick; ways, sounds and sight rays a tick) and the rounds that
were not won, with why. The report is printed and, in GitHub Actions, added to the summary of the job
($GITHUB_STEP_SUMMARY); --out writes it to a file as well.

--expect N fails when the file has another number of rounds (the CI build plays one seed of the annex in each manner: 3).
A round lost is not a failure: the night runs measure, they do not judge. The script fails only when the file is missing,
broken or has the wrong number of rounds.

Stage 24, part 3 («прохождение по каждой манере не ниже цели; на тепловой карте обнаружений из записей раундов нет
«горячих точек»»): each manner of each map is held to the share of rounds won of TARGET; each round brings the places
where its bots were spotted (spotted_at, the cells of the map), and a square of HOT_CELL x HOT_CELL blocks of a floor
that holds at least HOT_SHARE of the detections of its map (and HOT_MIN of them) is a hot spot — one place where the
bots are caught again and again: an orderly's post over the only way, a light no one can go round. Both are reported
(a section of the report and a warning on the run), not failed. --heat DIR draws the heat map of each map there:
heat_<map>.png, a plan of every floor from the map package of the mod with the detections as warm discs, the hot spots
framed.
"""

from __future__ import annotations

import argparse
import json
import os
import statistics
import sys
from collections import defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from polnoch_tools import RESOURCES, annotate  # noqa: E402

MAPS = RESOURCES / "polnoch" / "maps"

STYLES = ("quiet", "runner", "noisy")
# Stage 24, part 3: the share of rounds every manner of every map wins at least (BIBLE, «Нормы карты»).
TARGET = 0.75
# A hot spot: a square of HOT_CELL blocks of a floor with HOT_SHARE of the map's detections, HOT_MIN at least.
HOT_CELL = 6
HOT_SHARE = 0.2
HOT_MIN = 5
STYLE_NAMES = {"quiet": "тихий", "runner": "бегун", "noisy": "шумный"}
# The roadmap's limit of a tick with 4 players and 10 enemies; v0.6.3 (Issue #24): the slowest ticks above it are named.
TICK_LIMIT_MS = 15.0
SLOW_TICKS_SHOWN = 12
REQUIRED = ("map", "style", "seed", "outcome", "ticks", "detections", "tripwires", "tick_ms", "tick_ms_p95", "tick_ms_worst")


def own_ms(tick: dict) -> float:
    """A slow tick without the pause of the garbage collector that fell into it (v0.6.3: gc_ms; older lines have none)."""
    return tick["ms"] - tick.get("gc_ms", 0.0)


def slow_ticks(rounds: list[dict]) -> list[str]:
    """v0.6.3 (Issue #24): the slowest ticks of the night (each round keeps its five slowest, slow_ticks) — how many went
    over the roadmap's limit (and how many without the pause of the garbage collector in them: a pause stops the whole
    server, for what everything in it allocates — the game, the test harness, the mod), which part of the round took the
    most of each, and the slowest of them with their work."""
    ticks = []
    for entry in rounds:
        for tick in entry.get("slow_ticks", []):
            ticks.append((tick, entry))
    if not ticks:
        return []
    over = [(tick, entry) for tick, entry in ticks if tick["ms"] > TICK_LIMIT_MS]
    over_own = [(tick, entry) for tick, entry in over if own_ms(tick) > TICK_LIMIT_MS]
    lines = ["", f"### Медленные тики (пять худших каждого раунда; выше {TICK_LIMIT_MS:.0f} мс — {len(over)}, "
                 f"без пауз сборщика мусора — {len(over_own)})", ""]
    blame: dict[str, list[float]] = defaultdict(list)
    for tick, _ in over:
        parts = tick.get("parts") or {}
        if parts:
            part, millis = max(parts.items(), key=lambda item: item[1])
            blame[part].append(millis)
    if blame:
        lines.append("Больше всех в тиках выше предела работала часть: " + ", ".join(
            f"{part} — {len(values)} (до {max(values):.1f} мс)" for part, values in sorted(blame.items(), key=lambda item: -len(item[1]))) + ".")
        lines.append("")
    lines += ["| мс | Пауза сборщика, мс | Карта | Манера | Сид | Тик | Части (мс) | Работа |", "|---|---|---|---|---|---|---|---|"]
    for tick, entry in sorted(ticks, key=lambda item: -item[0]["ms"])[:SLOW_TICKS_SHOWN]:
        parts = ", ".join(f"{part} {millis:.1f}" for part, millis in (tick.get("parts") or {}).items())
        work = ", ".join(f"{name} {amount}" for name, amount in (tick.get("work") or {}).items())
        pause = tick.get("gc_ms", 0.0)
        lines.append(f"| {tick['ms']:.1f} | {f'{pause:.0f}' if pause else '—'} | {entry['map'].split(':')[-1]} "
                     f"| {STYLE_NAMES.get(entry['style'], entry['style'])} | {entry['seed']} | {tick['tick']} | {parts or '—'} | {work or '—'} |")
    return lines


def read(path: Path) -> list[dict]:
    rounds = []
    for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), start=1):
        if not line.strip():
            continue
        data = json.loads(line)
        missing = [field for field in REQUIRED if field not in data]
        if missing:
            raise ValueError(f"line {number}: no {', '.join(missing)}")
        rounds.append(data)
    return rounds


def time(ticks: float) -> str:
    seconds = int(round(ticks / 20))
    return f"{seconds // 60}:{seconds % 60:02d}"


def share(part: int, whole: int) -> str:
    return f"{part}/{whole} ({100 * part / whole:.0f} %)" if whole else "—"


def report(rounds: list[dict]) -> str:
    by_map: dict[str, dict[str, list[dict]]] = defaultdict(lambda: defaultdict(list))
    for entry in rounds:
        by_map[entry["map"]][entry["style"]].append(entry)

    won = sum(1 for entry in rounds if entry["outcome"] == "success")
    seeds = sorted({entry["seed"] for entry in rounds})
    lines = [
        "## Ночная симуляция ботов",
        "",
        f"Раундов: {len(rounds)}, пройдено {share(won, len(rounds))}; карт {len(by_map)}, сидов {len(seeds)} "
        f"({seeds[0]}–{seeds[-1]}), ботов в раунде {rounds[0].get('bots', '?')}." if rounds else "Раундов нет.",
        "",
        "| Карта | Манера | Пройдено | Обнаружений (сред.) | Растяжек | Время раунда (медиана) | Тик, мс: сред. / 95 % / худший | "
        "Путь, клеток/тик | Звук, клеток/тик | Пути по графу |",
        "|---|---|---|---|---|---|---|---|---|---|",
    ]
    for map_id in sorted(by_map):
        styles = by_map[map_id]
        for style in sorted(styles, key=lambda name: STYLES.index(name) if name in STYLES else len(STYLES)):
            entries = styles[style]
            passed = sum(1 for entry in entries if entry["outcome"] == "success")
            won_ticks = [entry["ticks"] for entry in entries if entry["outcome"] == "success"]
            ways = sum(entry.get("ways", 0) for entry in entries)
            over_rooms = sum(entry.get("ways_over_rooms", 0) for entry in entries)
            lines.append(
                f"| {map_id.split(':')[-1]} | {STYLE_NAMES.get(style, style)} | {share(passed, len(entries))} "
                f"| {statistics.mean(entry['detections'] for entry in entries):.1f} "
                f"| {statistics.mean(entry['tripwires'] for entry in entries):.1f} "
                f"| {time(statistics.median(won_ticks)) + ' (пройденные)' if won_ticks else time(statistics.median(entry['ticks'] for entry in entries))} "
                f"| {statistics.mean(entry['tick_ms'] for entry in entries):.2f} / {max(entry['tick_ms_p95'] for entry in entries):.2f} "
                f"/ {max(entry['tick_ms_worst'] for entry in entries):.2f} "
                f"| {statistics.mean(entry.get('path_cells', 0) for entry in entries):.0f} "
                f"(худший {max(entry.get('path_cells_worst', 0) for entry in entries)}) "
                f"| {statistics.mean(entry.get('sound_cells', 0) for entry in entries):.0f} "
                f"(худший {max(entry.get('sound_cells_worst', 0) for entry in entries)}) "
                f"| {share(over_rooms, ways)} |"
            )

    lost = [entry for entry in rounds if entry["outcome"] != "success"]
    lines += ["", f"### Не пройдены: {len(lost)}", ""]
    if lost:
        lines += ["| Карта | Манера | Сид | Итог | Этапов | Время | Обнаружений | Почему прерван |", "|---|---|---|---|---|---|---|---|"]
        for entry in sorted(lost, key=lambda item: (item["map"], item["style"], item["seed"])):
            lines.append(
                f"| {entry['map'].split(':')[-1]} | {STYLE_NAMES.get(entry['style'], entry['style'])} | {entry['seed']} | {entry['outcome']} "
                f"| {entry.get('stages', '?')}/{entry.get('stages_total', '?')} | {time(entry['ticks'])} | {entry['detections']} "
                f"| {entry.get('cut') or '—'} |"
            )
    else:
        lines.append("Все раунды пройдены.")
    worst = max(rounds, key=lambda entry: entry["tick_ms_worst"], default=None)
    if worst:
        line = (f"Худший тик: {worst['tick_ms_worst']:.2f} мс ({worst['map'].split(':')[-1]}, {STYLE_NAMES.get(worst['style'], worst['style'])}, "
                f"сид {worst['seed']})")
        # v0.6.3: the worst tick of the rounds' own work — without the pause of the garbage collector that fell into it.
        own = max((entry for entry in rounds if "tick_ms_worst_own" in entry), key=lambda entry: entry["tick_ms_worst_own"], default=None)
        if own:
            paused = sum(entry.get("gc_paused_ticks", 0) for entry in rounds)
            line += (f"; без пауз сборщика мусора — {own['tick_ms_worst_own']:.2f} мс ({own['map'].split(':')[-1]}, "
                     f"{STYLE_NAMES.get(own['style'], own['style'])}, сид {own['seed']}; паузы попали в {paused} тиков раундов, "
                     f"{sum(entry.get('gc_pause_ms', 0.0) for entry in rounds):.0f} мс)")
        lines += ["", line + f"; предел дорожной карты — {TICK_LIMIT_MS:.0f} мс."]
    lines += slow_ticks(rounds)

    # Stage 24, part 3: the targets of the manners and the hot spots of the detections.
    below = below_target(by_map)
    lines += ["", f"### Цель: каждая манера проходит не меньше {TARGET:.0%} раундов карты", ""]
    if below:
        lines += [f"- {map_id.split(':')[-1]}, {STYLE_NAMES.get(style, style)}: {share(passed, total)}" for map_id, style, passed, total in below]
    else:
        lines.append("Все манеры всех карт — не ниже цели.")
    lines += ["", f"### Горячие точки обнаружений (квадрат {HOT_CELL}×{HOT_CELL} бл. с {HOT_SHARE:.0%} обнаружений карты, не меньше {HOT_MIN})", ""]
    found_any = False
    for map_id in sorted(by_map):
        points = spotted(rounds, map_id)
        if not points:
            continue
        found_any = True
        spots = hot_spots(points)
        zones = zones_of(map_id)
        if spots:
            for (cx, cz, y), count in spots:
                room = room_at(zones, cx * HOT_CELL + HOT_CELL // 2, y, cz * HOT_CELL + HOT_CELL // 2)
                lines.append(f"- {map_id.split(':')[-1]}: {count} из {len(points)} обнаружений в квадрате x {cx * HOT_CELL}–{cx * HOT_CELL + HOT_CELL - 1}, "
                             f"z {cz * HOT_CELL}–{cz * HOT_CELL + HOT_CELL - 1}, высота {y}" + (f" ({room})" if room else ""))
        else:
            busiest = max(squares(points).items(), key=lambda item: item[1])
            lines.append(f"- {map_id.split(':')[-1]}: нет; обнаружений {len(points)}, больше всего в одном квадрате — {busiest[1]} "
                         f"({busiest[1] / len(points):.0%})")
    if not found_any:
        lines.append("Мест обнаружений в отчёте нет (раунды без обнаружений или записаны до v0.6.2).")
    return "\n".join(lines) + "\n"


def below_target(by_map: dict[str, dict[str, list[dict]]]) -> list[tuple[str, str, int, int]]:
    """The manners of the maps that won less than TARGET of their rounds."""
    below = []
    for map_id in sorted(by_map):
        for style, entries in sorted(by_map[map_id].items()):
            passed = sum(1 for entry in entries if entry["outcome"] == "success")
            if entries and passed / len(entries) < TARGET:
                below.append((map_id, style, passed, len(entries)))
    return below


def spotted(rounds: list[dict], map_id: str) -> list[tuple[int, int, int]]:
    """Where the bots of the map were spotted, every round of every manner."""
    return [tuple(cell) for entry in rounds if entry["map"] == map_id for cell in entry.get("spotted_at", [])]


def squares(points: list[tuple[int, int, int]]) -> dict[tuple[int, int, int], int]:
    """
    The detections by square of HOT_CELL blocks and by floor: the height of the feet in steps of 5 from 1, as the floors
    of the maps go (1, 6, 11, 16; a step of a stair counts with its floor).
    """
    found: dict[tuple[int, int, int], int] = defaultdict(int)
    for x, y, z in points:
        found[(x // HOT_CELL, z // HOT_CELL, 1 + (y - 1) // 5 * 5)] += 1
    return found


def hot_spots(points: list[tuple[int, int, int]]) -> list[tuple[tuple[int, int, int], int]]:
    """The squares holding HOT_SHARE of the detections of the map and HOT_MIN of them at least, the busiest first."""
    found = squares(points)
    hot = [(key, count) for key, count in found.items() if count >= HOT_MIN and count >= HOT_SHARE * len(points)]
    return sorted(hot, key=lambda item: -item[1])


def zones_of(map_id: str) -> dict:
    """The rooms of a map package of the mod: name -> box."""
    folder = MAPS / map_id.partition(":")[2]
    meta = folder / "map.json"
    if not meta.exists():
        return {}
    return json.loads(meta.read_text(encoding="utf-8")).get("zones", {})


def room_at(zones: dict, x: int, y: int, z: int) -> str | None:
    best, volume = None, None
    for name, box in zones.items():
        x1, y1, z1, x2, y2, z2 = box
        if x1 <= x <= x2 and y1 <= y <= y2 and z1 <= z <= z2:
            size = (x2 - x1 + 1) * (y2 - y1 + 1) * (z2 - z1 + 1)
            if volume is None or size < volume:
                best, volume = name, size
    return best[len("room_"):] if best and best.startswith("room_") else best


def heat(rounds: list[dict], out: Path, scale: int = 4) -> list[Path]:
    """heat_<map>.png for every map with detections: its floors (round_report's plan), the detections as warm discs."""
    import round_report
    from PIL import Image, ImageDraw

    written = []
    for map_id in sorted({entry["map"] for entry in rounds}):
        points = spotted(rounds, map_id)
        if not points:
            continue
        data = round_report.read_map(map_id, MAPS)
        if data is None:
            continue
        plan = round_report.Plan(data)
        floors = plan.floors
        margin, title = 10, 40
        panel_w, panel_h = plan.size_x * scale, plan.size_z * scale
        image = Image.new("RGB", (margin + len(floors) * (panel_w + margin), title + panel_h + margin), round_report.VOID)
        pen = ImageDraw.Draw(image)
        for i, floor in enumerate(floors):
            left = margin + i * (panel_w + margin)
            for z in range(plan.size_z):
                for x in range(plan.size_x):
                    body, head, under = plan.kind(x, floor, z), plan.kind(x, floor + 1, z), plan.kind(x, floor - 1, z)
                    colour = round_report.WALL if "wall" in (body, head) else round_report.FURNITURE if "furniture" in (body, head) \
                        else round_report.FLOOR if under != "air" else None
                    if colour:
                        pen.rectangle([left + x * scale, title + z * scale, left + (x + 1) * scale - 1, title + (z + 1) * scale - 1], fill=colour)
            pen.text((left, title - 14), f"floor y={floor}", fill=round_report.TEXT)
        heatmap = Image.new("RGBA", image.size, (0, 0, 0, 0))
        warm = ImageDraw.Draw(heatmap)
        for x, y, z in points:
            i = round_report.floor_of(y, floors)
            cx, cy = margin + i * (panel_w + margin) + (x + 0.5) * scale, title + (z + 0.5) * scale
            for radius, alpha in ((3.0, 40), (1.8, 70), (0.8, 120)):
                r = radius * scale
                warm.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(230, 40, 20, alpha))
        image = Image.alpha_composite(image.convert("RGBA"), heatmap).convert("RGB")
        pen = ImageDraw.Draw(image)
        for (sx, sz, y), count in hot_spots(points):
            i = round_report.floor_of(y, floors)
            left = margin + i * (panel_w + margin)
            pen.rectangle([left + sx * HOT_CELL * scale, title + sz * HOT_CELL * scale, left + (sx + 1) * HOT_CELL * scale - 1,
                           title + (sz + 1) * HOT_CELL * scale - 1], outline=(255, 0, 255), width=2)
        pen.text((margin, 8), f"{map_id}: {len(points)} detections of {sum(1 for e in rounds if e['map'] == map_id)} rounds; "
                              f"magenta - hot spots ({HOT_SHARE:.0%} of the detections in {HOT_CELL}x{HOT_CELL} blocks)", fill=round_report.TEXT)
        out.mkdir(parents=True, exist_ok=True)
        target = out / f"heat_{map_id.partition(':')[2]}.png"
        image.save(target)
        written.append(target)
    return written


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("results", type=Path, help="the JSON lines NightlyGameTests wrote")
    parser.add_argument("--expect", type=int, help="the number of rounds the file must have")
    parser.add_argument("--out", type=Path, help="also write the report here")
    parser.add_argument("--heat", type=Path, help="draw the heat map of the detections of each map into this folder")
    args = parser.parse_args()

    if not args.results.exists():
        annotate("error", f"no night report at {args.results}: did NightlyGameTests run?")
        return 1
    try:
        rounds = read(args.results)
    except (ValueError, json.JSONDecodeError) as error:
        annotate("error", f"the night report {args.results} is broken: {error}")
        return 1

    text = report(rounds)
    print(text)
    if args.out:
        args.out.parent.mkdir(parents=True, exist_ok=True)
        args.out.write_text(text, encoding="utf-8")
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as handle:
            handle.write(text)
    by_map: dict[str, dict[str, list[dict]]] = defaultdict(lambda: defaultdict(list))
    for entry in rounds:
        by_map[entry["map"]][entry["style"]].append(entry)
    for map_id, style, passed, total in below_target(by_map):
        annotate("warning", f"the night of {map_id}: the {style} bots won {passed} of {total} rounds, the target is {TARGET:.0%}")
    for map_id in sorted(by_map):
        for (cx, cz, y), count in hot_spots(spotted(rounds, map_id)):
            annotate("warning", f"the night of {map_id}: a hot spot of detections — {count} in x {cx * HOT_CELL}..{cx * HOT_CELL + HOT_CELL - 1}, "
                                f"z {cz * HOT_CELL}..{cz * HOT_CELL + HOT_CELL - 1} at the height {y}")
    if args.heat:
        try:
            for target in heat(rounds, args.heat):
                print(f"heat map: {target}")
        except ImportError:
            print("Pillow is not installed: no heat maps")
    if args.expect is not None and len(rounds) != args.expect:
        annotate("error", f"the night report has {len(rounds)} rounds, expected {args.expect}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
