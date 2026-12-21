#!/usr/bin/env python3
"""Builds the trial maps, checks them before the game ever sees them and writes their map packages (stage 12).

    python tools/gen_maps.py                      write the packages into src/main/resources and the previews
    python tools/gen_maps.py --check              fail if a committed package differs from what this script builds
    python tools/gen_maps.py --preview-only       only the previews and the reports
    python tools/gen_maps.py --import DIR         take the hand edits of a package exported by the editor in the game
                                                  (/polnoch map export): writes maps/<name>.edits.json and the package
    python tools/gen_maps.py --lang               add the names of the rooms of generated maps to the lang files

Every map is a plan in a file of its own (tools/map_<name>.py; the plans made by the generator library tools/mapgen
start from a seed), built from the roles of its zone set and dressed by tools/dress.py (stage 23: the paint, wear,
ceilings, lamps, details and marks of the rooms). A plan may have hand edits, made in the game's editor: maps/<name>.edits.json in the repository is
applied on top of the plan before anything is checked (see tools/mappack.py: blocks, spawns, search points, slots,
routes, zones, forbidden zones, tripwire places, objects). The game reads the package
src/main/resources/polnoch/maps/<name>/ (map.json and blocks.bin, see dev.polnoch.map.MapPackage).

Because the Claude sandbox cannot run Minecraft, the script plays the game's rules on the plan:

* the way finding of the enemies (dev.polnoch.enemy.EnemyPaths) is repeated (maplib.Walker), and every patrol point,
  search point, spawn point, objective and hiding spot must be reachable;
* the room graph the game finds its ways and spreads its noises over is built here and written into the package: every
  cell a team walks belongs to a room or a portal, no room is cut off (maplib.room_graph);
* block light is flooded from the lamps, so dark niches are known to be dark;
* the counts the roadmap asks for (rooms, hiding spots, vents) and the length of the ways are checked.

The previews (build/previews/map_<name>_<floor>_<dark|power|iso>.png) are what a person looks at instead of the game,
the reports (build/reports/maps/<name>.json) are the numbers of each map: sight lines, chase loops, hiding density.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import map_white_annex  # noqa: E402
import map_white_hospital  # noqa: E402
import map_rust_foundry  # noqa: E402
import map_silence_archive  # noqa: E402
import mappack  # noqa: E402
from dress import dress  # noqa: E402
from maplib import BUILD, MAPS, ROOT, annotate, gallery, metrics, norms, package, preview, preview_iso, room_graph, scheme, stats, validate  # noqa: E402
from map_menagerie import build_menagerie  # noqa: E402
from map_polygon_0 import build_polygon_0  # noqa: E402
from map_white_annex import build_white_annex  # noqa: E402
from map_white_block import build_white_block  # noqa: E402
from map_white_hospital import build_white_hospital  # noqa: E402
from map_white_wing import build_white_wing  # noqa: E402
from map_rust_foundry import build_rust_foundry  # noqa: E402
from map_silence_archive import build_silence_archive  # noqa: E402

PLANS = {"polygon_0": build_polygon_0, "white_wing": build_white_wing, "white_block": build_white_block, "white_annex": build_white_annex,
         "white_hospital": build_white_hospital, "menagerie": build_menagerie, "rust_foundry": build_rust_foundry,
         "silence_archive": build_silence_archive}
# Maps whose room names the plan makes (gen_maps.py --lang writes the missing ones into the lang files).
NAMES = {"white_annex": map_white_annex.room_names, "white_hospital": map_white_hospital.room_names,
         "rust_foundry": map_rust_foundry.room_names, "silence_archive": map_silence_archive.room_names}
LANG = ROOT / "src" / "main" / "resources" / "assets" / "polnoch" / "lang"
EDITS = ROOT / "maps"
# Stage 24, part 3: the cameras of the CI gallery of a map with a catalogue of places (maplib.gallery), read by the client
# test (PolnochClientGameTest.playGallery) from its own resources.
GALLERY = ROOT / "src" / "gametest" / "resources" / "polnoch-test" / "gallery"


def edits_file(name: str) -> Path:
    return EDITS / f"{name}.edits.json"


def dressed(name: str):
    """The plan of a map dressed in the look of its zone (tools/dress.py, stage 23), before any hand edits."""
    return dress(PLANS[name]())


def build(name: str):
    """The plan of a map, dressed, with its hand edits applied."""
    plan = dressed(name)
    edits = edits_file(name)
    if edits.exists():
        mappack.apply(plan, json.loads(edits.read_text(encoding="utf-8")))
    return plan


def import_edits(folder: Path) -> int:
    """Turns a package exported from the game into maps/<name>.edits.json: what differs from the plan without edits."""
    meta, size, palette, cells = mappack.read(folder)
    name = meta["id"].partition(":")[2]
    if name not in PLANS:
        annotate("error", f"no plan for the map {meta['id']} (plans: {', '.join(PLANS)})", str(folder))
        return 1
    plan = dressed(name)
    base_meta, base_raw = package(plan)
    base_size, base_palette, base_cells = mappack.decode_blocks(base_raw)
    edits = mappack.diff(base_meta, mappack.Blocks(base_size, base_palette, base_cells), meta, mappack.Blocks(size, palette, cells))
    target = edits_file(name)
    if len(edits) == 1:
        if target.exists():
            target.unlink()
        print(f"{meta['id']}: the exported package is the plan itself, no edits")
        return 0
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(json.dumps(edits, ensure_ascii=False, indent="\t") + "\n", encoding="utf-8")
    print(f"wrote {target.relative_to(ROOT)}: " + ", ".join(f"{key} {len(value)}" for key, value in edits.items() if key != "map"))
    return 0


def write_room_names() -> int:
    """
    Writes the names of the rooms of generated maps (NAMES) into ru_ru and en_us: a missing one after the last key of its
    map; since v0.6.1 a changed one in its place, and the name of a room the map no longer has taken out.
    """
    added = 0
    for name, names in NAMES.items():
        namespace, _, path = PLANS[name]().id.partition(":")
        prefix = f"map.{namespace}.{path}.room."
        rooms = names()
        for language, index in (("ru_ru", 0), ("en_us", 1)):
            file = LANG / f"{language}.json"
            lines = file.read_text(encoding="utf-8").split("\n")
            have = json.loads("\n".join(lines))
            kept = []
            changed = 0
            for line in lines:
                key = line.strip().split('"')[1] if line.strip().startswith('"') else None
                if key is not None and key.startswith(prefix):
                    room = key[len(prefix):]
                    if room not in rooms:
                        changed += 1
                        continue
                    if have[key] != rooms[room][index]:
                        line = f"\t{json.dumps(key, ensure_ascii=False)}: {json.dumps(rooms[room][index], ensure_ascii=False)}" + ("," if line.rstrip().endswith(",") else "")
                        changed += 1
                kept.append(line)
            lines = kept
            if changed:
                print(f"{language}: {changed} room name(s) of {name} changed or taken out")
                added += changed
            missing = [(prefix + room, both[index]) for room, both in rooms.items() if prefix + room not in have]
            if not missing:
                file.write_text("\n".join(lines), encoding="utf-8")
                json.loads(file.read_text(encoding="utf-8"))
                continue
            # After the last key of this map, or at the end of the file after a blank line.
            at = max((i for i, line in enumerate(lines) if line.strip().startswith(f'"{prefix}')), default=None)
            entries = [f"\t{json.dumps(key, ensure_ascii=False)}: {json.dumps(text, ensure_ascii=False)}," for key, text in missing]
            if at is None:
                end = max(i for i, line in enumerate(lines) if line.strip() == "}")
                last = max(i for i in range(end) if lines[i].strip())
                lines[last] = lines[last].rstrip().rstrip(",") + ","
                entries[-1] = entries[-1].rstrip(",")
                lines[last + 1:last + 1] = [""] + entries
            else:
                lines[at + 1:at + 1] = entries
            file.write_text("\n".join(lines), encoding="utf-8")
            json.loads(file.read_text(encoding="utf-8"))
            added += len(missing)
            print(f"{language}: {len(missing)} room name(s) of {name}")
    return added


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--check", action="store_true", help="only compare the committed packages with the generator")
    parser.add_argument("--preview-only", action="store_true")
    parser.add_argument("--import", dest="imported", type=Path, help="a package folder exported by the editor in the game")
    parser.add_argument("--only", help="build this map only")
    parser.add_argument("--lang", action="store_true", help="add the room names of generated maps to the lang files")
    args = parser.parse_args()

    if args.lang:
        write_room_names()

    if args.imported:
        failed = import_edits(args.imported)
        if failed:
            return failed

    failures = 0
    names = [args.only] if args.only else list(PLANS)
    for name in names:
        plan = build(name)
        graph = room_graph(plan)
        problems = validate(plan, graph)
        for problem in problems:
            annotate("error", f"map {name}: {problem}", "tools/gen_maps.py")
        failures += len(problems)
        meta, raw = package(plan, graph)
        target = MAPS / name
        relative = str(target.relative_to(ROOT))

        if args.check:
            if not (target / mappack.META).exists() or not (target / mappack.BLOCKS).exists():
                annotate("error", "map package is missing; run python tools/gen_maps.py", relative)
                failures += 1
            elif json.loads((target / mappack.META).read_text(encoding="utf-8")) != json.loads(mappack.dump_meta(meta)):
                annotate("error", "map.json differs from tools/gen_maps.py output; run the generator and commit the result", relative)
                failures += 1
            elif mappack.raw_blocks(target) != raw:
                annotate("error", "blocks.bin differs from tools/gen_maps.py output; run the generator and commit the result", relative)
                failures += 1
        elif not args.preview_only:
            mappack.write(target, meta, raw)
            print(f"wrote {relative}")

        # Stage 24, part 3: where the gallery films each type of place of the map.
        if plan.places:
            spots = {"map": plan.id, "spots": gallery(plan, graph)}
            text = json.dumps(spots, ensure_ascii=False, indent="\t") + "\n"
            file = GALLERY / f"{name}.json"
            missing = sorted(set(plan.places.values()) - {spot["type"] for spot in spots["spots"]})
            for place in missing:
                annotate("error", f"map {name}: no camera of the gallery for the places of type {place}", "tools/maplib.py")
            failures += len(missing)
            if args.check:
                if not file.exists() or json.loads(file.read_text(encoding="utf-8")) != json.loads(text):
                    annotate("error", "the gallery differs from tools/gen_maps.py output; run the generator and commit the result",
                             str(file.relative_to(ROOT)))
                    failures += 1
            elif not args.preview_only:
                file.parent.mkdir(parents=True, exist_ok=True)
                file.write_text(text, encoding="utf-8")
                print(f"wrote {file.relative_to(ROOT)}: {len(spots['spots'])} cameras")

        report = metrics(plan, graph)
        if plan.norms:
            report["norms"] = norms(plan, graph)[0]
        reports = BUILD / "reports" / "maps"
        reports.mkdir(parents=True, exist_ok=True)
        (reports / f"{name}.json").write_text(json.dumps(report, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
        try:
            for label, base in plan.floors:
                for power in (False, True):
                    preview(plan, base, power, BUILD / "previews" / f"map_{name}_{label}_{'power' if power else 'dark'}.png")
                preview_iso(plan, base, BUILD / "previews" / f"map_{name}_{label}_iso.png")
                if plan.departments:
                    scheme(plan, base, BUILD / "previews" / f"map_{name}_{label}_scheme.png")
        except ImportError:
            print("Pillow is not installed: no previews")

        print(f"map {name}: " + ", ".join(f"{key} {value}" for key, value in stats(plan).items()))
        summary = [f"ways {', '.join(f'{group} {way['nearest']}–{way['farthest']}' for group, way in report['ways'].items())}"]
        if "loops" in report:
            summary.append(f"areas {report['areas']}, portals {report['portals']}, loops {report['loops']}, dead ends {len(report['dead_ends'])}")
            summary.append(f"sight lines {report['sight_lines']['average']} on average (longest {report['sight_lines']['longest'][0]})")
            summary.append(f"hiding {report['hiding']['per_100_cells']} per 100 cells")
        if "norms" in report:
            found = report["norms"]
            summary.append(f"place types {found['place_types']}, loops by department {found['loops_by_department']}, "
                           f"hiding within {found['hiding_reach']['farthest']} steps, open run {found['open_run']['longest']}, "
                           f"lit {found['lit_share_power']:.0%} (dark {found['lit_share_dark']:.0%}), marks in sight "
                           f"{found['mark_in_sight']['share']:.0%}, trap places {found['trap_places']}, patrols reach "
                           f"{found['patrol_cover']}, crowd {found['patrol_crowd']['routes']}")
            if "battery" in found:
                stock = found["battery"]
                summary.append(f"main way {stock['way']} (dark {stock['dark']}), batteries by it {stock['expected']} in "
                               f"{stock['containers']} containers")
        print(f"  {'; '.join(summary)}")

    if failures == 0:
        print(f"all {len(names)} map(s) pass their checks")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
