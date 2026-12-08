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
from polnoch_tools import annotate  # noqa: E402

STYLES = ("quiet", "runner", "noisy")
STYLE_NAMES = {"quiet": "тихий", "runner": "бегун", "noisy": "шумный"}
REQUIRED = ("map", "style", "seed", "outcome", "ticks", "detections", "tripwires", "tick_ms", "tick_ms_p95", "tick_ms_worst")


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
        lines += ["", f"Худший тик: {worst['tick_ms_worst']:.2f} мс ({worst['map'].split(':')[-1]}, {STYLE_NAMES.get(worst['style'], worst['style'])}, "
                      f"сид {worst['seed']}); предел дорожной карты — 15 мс."]
    return "\n".join(lines) + "\n"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("results", type=Path, help="the JSON lines NightlyGameTests wrote")
    parser.add_argument("--expect", type=int, help="the number of rounds the file must have")
    parser.add_argument("--out", type=Path, help="also write the report here")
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
    if args.expect is not None and len(rounds) != args.expect:
        annotate("error", f"the night report has {len(rounds)} rounds, expected {args.expect}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
