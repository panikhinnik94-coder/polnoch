#!/usr/bin/env python3
"""Builds the trial maps that are made by code and checks them before the game ever sees them.

    python tools/gen_maps.py            write the map files into src/main/resources and the previews
    python tools/gen_maps.py --check    fail if a committed map differs from what this script builds
    python tools/gen_maps.py --preview-only

The first map made here is «Корпус «Белый» — малое крыло» (polnoch:white_wing, stage 6): a small hospital wing of two
floors. Until the map editor of stage 12 this script is the editor: the plan lives in build_white_wing() below, the
game reads the result (src/main/resources/polnoch/maps/white_wing.json, see dev.polnoch.map.MapFile).

Because the Claude sandbox cannot run Minecraft, the script also plays the game's rules on the plan:

* the way finding of the enemies (dev.polnoch.enemy.EnemyPaths: a body two blocks high, steps of at most 0.6, doors)
  is repeated here, and every patrol point, search point, spawn point, objective and hiding spot must be reachable;
* block light is flooded from the lamps, so dark niches are known to be dark and the previews show where it is light
  before and after the power comes on;
* the counts the roadmap asks for (rooms, hiding spots, vents) are checked.

The previews (build/previews/map_<name>_<floor>.png) are what a person looks at instead of the game.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from maplib import BUILD, MAPS, ROOT, annotate, dump, encode, preview, stats, validate  # noqa: E402
from map_white_block import build_white_block  # noqa: E402
from map_white_wing import build_white_wing  # noqa: E402

# --- Entry point -------------------------------------------------------------------------------------------------

PLANS = {"white_wing": build_white_wing, "white_block": build_white_block}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--check", action="store_true", help="only compare the committed files with the generator")
    parser.add_argument("--preview-only", action="store_true")
    args = parser.parse_args()
    failures = 0

    for name, builder in PLANS.items():
        plan = builder()
        problems = validate(plan)
        for problem in problems:
            annotate("error", f"map {name}: {problem}", "tools/gen_maps.py")
        failures += len(problems)
        text = dump(encode(plan))
        target = MAPS / f"{name}.json"
        relative = str(target.relative_to(ROOT))

        if args.check:
            if not target.exists():
                annotate("error", "map file is missing; run python tools/gen_maps.py", relative)
                failures += 1
            elif json.loads(target.read_text(encoding="utf-8")) != json.loads(text):
                annotate("error", "map file differs from tools/gen_maps.py output; run the generator and commit the result", relative)
                failures += 1
        elif not args.preview_only:
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(text, encoding="utf-8")
            print(f"wrote {relative}")

        try:
            for label, base in plan.floors:
                for power in (False, True):
                    preview(plan, base, power, BUILD / "previews" / f"map_{name}_{label}_{'power' if power else 'dark'}.png")
        except ImportError:
            print("Pillow is not installed: no previews")

        print(f"map {name}: " + ", ".join(f"{key} {value}" for key, value in stats(plan).items()))

    if failures == 0:
        print(f"all {len(PLANS)} map(s) pass their checks")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
