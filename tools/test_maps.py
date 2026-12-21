#!/usr/bin/env python3
"""Tests of the map tools (stage 12): the package format, hand edits, the validator and the generator.

    python tools/test_maps.py

CI runs them with the other checks of the generated files. The game's own side of the same things (reading a package,
the editor's export and import, its validator) is tested by the server GameTests (MapEditorGameTests).
"""

from __future__ import annotations

import copy
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import maplib  # noqa: E402
import mappack  # noqa: E402
from dress import dress  # noqa: E402
from maplib import AIR, bare, gallery, norms, package, room_graph, validate  # noqa: E402
from map_polygon_0 import build_polygon_0  # noqa: E402
from map_white_annex import SPEC, build_white_annex  # noqa: E402
from map_white_block import build_white_block  # noqa: E402
from map_white_wing import build_white_wing  # noqa: E402
from mapgen import Spec, generate  # noqa: E402

PLANS = {"polygon_0": build_polygon_0, "white_wing": build_white_wing, "white_block": build_white_block, "white_annex": build_white_annex}
# The maps as the game gets them: dressed in the look of their zone (stage 23).
DRESSED = {name: (lambda build=build: dress(build())) for name, build in PLANS.items()}


class PackageFormat(unittest.TestCase):
    def test_blocks_round_trip(self) -> None:
        for name, build in PLANS.items():
            plan = build()
            meta, raw = package(plan)
            size, palette, cells = mappack.decode_blocks(raw)
            self.assertEqual(list(size), meta["size"], name)
            blocks = mappack.Blocks(size, palette, cells)
            for y in range(plan.sy):
                for z in range(plan.sz):
                    for x in range(plan.sx):
                        self.assertEqual(blocks.get(x, y, z), plan.get(x, y, z), f"{name} {x} {y} {z}")

    def test_written_package_reads_back(self) -> None:
        plan = build_white_wing()
        meta, raw = package(plan)
        with tempfile.TemporaryDirectory() as folder:
            mappack.write(Path(folder) / "white_wing", meta, raw)
            read, size, palette, cells = mappack.read(Path(folder) / "white_wing")
        self.assertEqual(read, json.loads(mappack.dump_meta(meta)))
        self.assertEqual(mappack.decode_blocks(raw)[2], cells)

    def test_sections_of_one_state_are_short(self) -> None:
        # A map of a single block is one section of kind 1 per 16 x 16 x 16.
        raw = mappack.encode_blocks((32, 16, 16), lambda x, y, z: "minecraft:stone")
        size, palette, cells = mappack.decode_blocks(raw)
        self.assertEqual(palette, [AIR, "minecraft:stone"])
        self.assertTrue(all(cell == 1 for cell in cells))
        self.assertLess(len(raw), 64)

    def test_broken_blocks_are_refused(self) -> None:
        raw = bytearray(mappack.encode_blocks((4, 4, 4), lambda x, y, z: AIR))
        raw[0:4] = b"XXXX"
        with self.assertRaises(ValueError):
            mappack.decode_blocks(bytes(raw))


class HandEdits(unittest.TestCase):
    def test_diff_and_apply(self) -> None:
        base = build_white_block()
        base_meta, base_raw = package(base)
        edited = build_white_block()
        edited.set(10, 1, 33, "minecraft:white_wool")
        edited.search_points.append([12, 1, 30])
        edited.search_points.remove(edited.search_points[0])
        edited.routes["a_north"] = edited.routes["a_north"][:-1] + [[20, 1, 15]]
        edited.slot("fuse", 30, 2, 44)
        meta, raw = package(edited)
        edits = mappack.diff(base_meta, mappack.Blocks(*mappack.decode_blocks(base_raw)), meta, mappack.Blocks(*mappack.decode_blocks(raw)))
        self.assertEqual(edits["blocks"], [[10, 1, 33, "minecraft:white_wool"]])
        self.assertEqual(edits["search_points"]["add"], [[12, 1, 30]])
        self.assertEqual(len(edits["search_points"]["remove"]), 1)
        self.assertIn("a_north", edits["routes"])
        self.assertEqual(edits["slots"]["fuse"]["add"], [[30, 2, 44]])
        again = build_white_block()
        mappack.apply(again, json.loads(json.dumps(edits)))
        self.assertEqual(package(again), (meta, raw))

    def test_stale_edit_is_an_error(self) -> None:
        plan = build_white_wing()
        with self.assertRaises(ValueError):
            mappack.apply(plan, {"map": plan.id, "search_points": {"remove": [[0, 0, 0]], "add": []}})
        with self.assertRaises(ValueError):
            mappack.apply(plan, {"map": "polnoch:other"})


class Validator(unittest.TestCase):
    """«Валидатор ловит ошибки разметки»: each mistake a person can make in the editor is named."""

    def test_shipped_maps_pass(self) -> None:
        for name, build in {**PLANS, **{f"{name} dressed": build for name, build in DRESSED.items()}}.items():
            plan = build()
            self.assertEqual(validate(plan), [], name)

    def test_markup_mistakes_are_caught(self) -> None:
        plan = build_white_wing()
        wall = [0, 1, 0]
        plan.routes["ground"] = plan.routes["ground"] + [wall]
        plan.search_points.append([0, 1, 5])
        plan.slots["fuse"].append(list(plan.spawns[0][:3])[:1] + [0, 0])
        plan.tripwires.append([[0, 1, 1]])
        problems = validate(plan)
        self.assertTrue(any("route ground: nobody walks to [0, 1, 0]" in problem for problem in problems), problems)
        self.assertTrue(any("search point [0, 1, 5] cannot be reached" in problem for problem in problems), problems)
        self.assertTrue(any("slot fuse" in problem and "is not empty" in problem for problem in problems), problems)
        self.assertTrue(any("tripwire cell [0, 1, 1]" in problem for problem in problems), problems)

    def test_dead_room_is_caught(self) -> None:
        plan = build_white_annex()
        # Brick up the door of the first room: its area is cut off.
        room = next(name for name in plan.zones if name.startswith("room_storage"))
        box = plan.zones[room]
        for (x, y, z), state in list(plan.cells.items()):
            if "polnoch:door" in state and box[0] <= x <= box[3] and (z == box[2] - 1 or z == box[5] + 1) and box[1] <= y <= box[1] + 1:
                plan.set(x, y, z, "zone:wall")
        problems = validate(plan)
        self.assertTrue(any(f"nobody gets into {room}" in problem for problem in problems), problems)

    def test_way_too_long_is_caught(self) -> None:
        plan = build_white_block()
        plan.max_path = 50
        problems = validate(plan)
        self.assertTrue(any("steps from the start, more than 50" in problem for problem in problems), problems)


class RoomNames(unittest.TestCase):
    def test_rooms_of_a_map_have_different_names(self) -> None:
        """
        The panel of the team names the room each player is in. Two rooms of one map under one name send players into
        the wrong one: in v0.3.0 the hospital had «Лаборатория» on the upper floor of the block and in the wing, and the
        samples went into the one without the analyzer.
        """
        lang_dir = Path(__file__).resolve().parent.parent / "src" / "main" / "resources" / "assets" / "polnoch" / "lang"
        for language in ("ru_ru", "en_us"):
            lang = json.loads((lang_dir / f"{language}.json").read_text(encoding="utf-8"))
            maps: dict[str, dict[str, list[str]]] = {}
            for key, text in lang.items():
                if key.startswith("map.") and ".room." in key:
                    maps.setdefault(key.split(".room.")[0], {}).setdefault(text, []).append(key)
            self.assertTrue(maps, language)
            for prefix, names in maps.items():
                twins = {text: keys for text, keys in names.items() if len(keys) > 1}
                self.assertEqual(twins, {}, f"{language} {prefix}")


class RoomGraph(unittest.TestCase):
    def test_every_cell_is_a_room_or_a_portal(self) -> None:
        for name in ("white_wing", "white_block", "white_annex"):
            plan = PLANS[name]()
            graph = room_graph(plan)
            self.assertEqual(graph.problems, [], name)
            for cell in graph.standable:
                self.assertTrue(cell in graph.area_of or cell in graph.portal_of, f"{name} {cell}")
                if cell in graph.area_of:
                    self.assertEqual(graph.area_by_box(cell), graph.area_of[cell], f"{name} {cell}")

    def test_polygon_has_no_rooms(self) -> None:
        self.assertIsNone(room_graph(build_polygon_0()))


class Stage24Part3(unittest.TestCase):
    """Stage 24, part 3: the cameras of the CI gallery and the norms of the patrols."""

    def test_one_camera_a_type_on_a_clear_floor(self) -> None:
        plan = DRESSED["white_annex"]()
        graph = room_graph(plan)
        rooms = sorted({bare(area.room) for area in graph.areas})[:6]
        plan.places = {room: f"type_{i % 3}" for i, room in enumerate(rooms)}
        spots = gallery(plan, graph)
        self.assertEqual(sorted(spot["type"] for spot in spots), ["type_0", "type_1", "type_2"])
        for spot in spots:
            x, y, z = spot["feet"]
            self.assertEqual(plan.places[spot["room"]], spot["type"])
            self.assertAlmostEqual(graph.standable[(x, y, z)], y, msg=spot)
            self.assertEqual(bare(graph.areas[graph.area_of[(x, y, z)]].room), spot["room"], spot)
            self.assertGreater(spot["sees"], 0.0, spot)
            self.assertTrue(-90.0 <= spot["pitch"] <= 90.0 and -180.0 <= spot["yaw"] <= 180.0, spot)
        # The same plan, the same cameras: the file the client test reads only changes with the map.
        self.assertEqual(gallery(plan, graph), spots)

    def test_patrols_cover_and_do_not_crowd(self) -> None:
        plan = build_white_annex()
        graph = room_graph(plan)
        plan.departments = {bare(area.room): "a" for area in graph.areas}
        plan.norms = {"patrol_reach": 10, "patrol_cover": 0.0, "patrol_crowd": 99}
        report, problems = norms(plan, graph)
        self.assertEqual([problem for problem in problems if "patrol" in problem], [])
        self.assertIn("a", report["patrol_cover"])
        self.assertGreater(report["patrol_crowd"]["routes"], 0)
        plan.norms = {"patrol_reach": 1, "patrol_cover": 1.0, "patrol_crowd": 0}
        report, problems = norms(plan, graph)
        self.assertTrue(any("patrols reach" in problem for problem in problems), problems)
        self.assertTrue(any("patrol routes crowd" in problem for problem in problems), problems)


class Stage24Rest(unittest.TestCase):
    """v0.6.4 (the rest of stage 24): the stock of batteries against the dark of the main way, the numbers of the rooms."""

    def test_batteries_follow_the_dark_of_the_main_way(self) -> None:
        plan = DRESSED["white_annex"]()
        graph = room_graph(plan)
        plan.norms = {"battery_dark_blocks": 60, "battery_reach": 4}
        report, problems = norms(plan, graph)
        stock = report["battery"]
        self.assertGreater(stock["way"], 50, stock)
        self.assertTrue(0 < stock["dark"] <= stock["way"], stock)
        self.assertGreater(stock["containers"], 0, stock)
        # One battery for every block of the dark: no map has as many.
        plan.norms = {"battery_dark_blocks": 1, "battery_reach": 4}
        self.assertTrue(any("batteries expected" in problem for problem in norms(plan, graph)[1]))
        # Containers taken away: nothing by the way.
        empty = copy.copy(plan)
        empty.cells = {pos: state for pos, state in plan.cells.items() if maplib.split(state)[1] not in maplib.CONTAINERS}
        self.assertEqual(maplib.battery_stock(empty, maplib.flood_light(empty, False), 4)["expected"], 0.0)

    def test_a_lamp_nobody_lights_is_found(self) -> None:
        plan = build_white_block()
        self.assertEqual(maplib.lamps_nobody_lights(plan), [])
        name, entry = next((n, e) for n, e in plan.objects.items() if n.startswith("lamp_") and maplib.split(plan.get(*e["pos"]))[1] == "lamp")
        x, y, z = entry["pos"]
        # The object a block under its lamp, as in the corridors of the foundry of v0.7.0: both ends of it are missed.
        entry["pos"] = [x, y - 1, z]
        problems = maplib.lamps_nobody_lights(plan)
        self.assertTrue(any(name in problem for problem in problems), problems)
        self.assertTrue(any(f"the lamp at [{x}, {y}, {z}] has no object" in problem for problem in problems), problems)

    def test_every_numbered_room_has_its_plate(self) -> None:
        plan = build_white_annex()
        graph = room_graph(plan)
        rooms = sorted({bare(area.room) for area in graph.areas if not bare(area.room).startswith(("corridor", "stairs"))})
        self.assertGreater(len(rooms), 5)
        plan.departments = {room: "b" for room in plan.rooms}
        plan.numbers = {room: number for number, room in enumerate(rooms, start=1)}
        dress(plan)
        self.assertEqual(maplib.number_plate_problems(plan), [])
        plates = [pos for pos, state in plan.cells.items() if maplib.split(state)[1] == "room_number"]
        self.assertGreaterEqual(len(plates), len(rooms))
        # A plate taken down: its room is missed.
        for pos in plates:
            if maplib.split(plan.cells[pos])[2]["number"] == "1":
                del plan.cells[pos]
        self.assertTrue(any(f"room {rooms[0]} " in problem for problem in maplib.number_plate_problems(plan)))


class Stage24Curtains(unittest.TestCase):
    """v0.6.5: curtains and sheets cut the view — the eye stops at them, the feet go through, the game draws every state."""

    @staticmethod
    def curtain(axis: str, half: str, cloth: str = "curtain", parted: str = "false") -> str:
        return f"polnoch:curtain[axis={axis},cloth={cloth},half={half},parted={parted}]"

    def test_the_eye_stops_at_a_curtain_and_the_feet_go_through(self) -> None:
        plan = build_white_annex()
        start = tuple(plan.spawns[0][:3])
        reached = maplib.Walker(plan, {"none"}).reach(start)
        # A line of curtains across the floor where the players start, both halves.
        x, y, z = start
        cells = [(x + dx, y, z + 2) for dx in range(-2, 3) if plan.get(x + dx, y, z + 2) == AIR and plan.get(x + dx, y + 1, z + 2) == AIR]
        self.assertGreater(len(cells), 1)
        eye = (x + 0.5, y + 1.6, z + 0.5)
        far = (cells[0][0] + 0.5, y + 1.6, z + 4.5)
        self.assertEqual(plan.get(int(far[0]), y, int(far[2])), AIR)
        self.assertTrue(maplib._sees(plan, eye, far), "the eye sees over the floor before the curtains hang")
        for cx, cy, cz in cells:
            plan.set(cx, cy, cz, self.curtain("x", "lower"))
            plan.set(cx, cy + 1, cz, self.curtain("x", "upper"))
        self.assertEqual(maplib.kind(self.curtain("x", "lower")), "none")
        self.assertEqual(maplib.Walker(plan, {"none"}).reach(start), reached, "the feet go through")
        self.assertFalse(maplib._sees(plan, eye, far), "the eye stops at the cloth")
        self.assertEqual(maplib.undrawn_states(plan), [], "the game draws every state of a curtain")

    def test_every_state_of_a_curtain_is_drawn(self) -> None:
        variants = maplib.drawn_variants("curtain")
        self.assertIsNotNone(variants)
        for axis in ("x", "z"):
            for half in ("lower", "upper"):
                for cloth in ("curtain", "sheet"):
                    for parted in ("false", "true"):
                        wanted = {"axis": axis, "half": half, "cloth": cloth, "parted": parted}
                        self.assertIn(wanted, [dict(variant) for variant in variants], wanted)


class Generator(unittest.TestCase):
    def test_same_seed_same_map(self) -> None:
        self.assertEqual(package(build_white_annex()), package(build_white_annex()))

    def test_other_seed_other_map_that_passes(self) -> None:
        spec = copy.deepcopy(SPEC)
        spec.seed = 4242
        plan, names = generate(spec)
        self.assertNotEqual(package(plan)[1], package(build_white_annex())[1])
        self.assertEqual(validate(plan), [])
        self.assertEqual(set(names), {name[len("room_"):] for name in plan.zones if name.startswith("room_")})

    def test_every_style_builds(self) -> None:
        for style in ("white", "rust", "silence", "depth", "pines"):
            spec = Spec(id=f"polnoch:test_{style}", seed=7, style=style, width=60, ground=(["switchboard:switchboard", "duty", "storage"],
                        ["depot", "ward", "kitchen"]), upper=(["ward", "archive:archive", "office", "exam"], ["ward", "office", "lounge", "storage"]),
                        stairs_lock="keycard")
            plan, _ = generate(spec)
            self.assertEqual(validate(plan), [], style)


if __name__ == "__main__":
    unittest.main(verbosity=1)
