"""«Корпус «Белый» — флигель» (polnoch:white_annex, stage 12): the first map the generator library makes.

Nobody planned it block by block: the spec below names the rooms of each floor by their kind, and tools/mapgen.py lays
them out along the corridors, joins the floors with a stairwell, opens loops and ducts between neighbours by the seed,
furnishes and lights every room by the rules of its module and marks the map up (search points, patrol routes,
tripwire places, objective slots). Its trial (trial/white_annex.json, for debugging, like the small wing) has the
scenario of the corpus: the power, the key card, the medical record, the way out. The stairwell's door has a card
reader, so the upper floor opens with the key card only (mapgen.check_chain proves it on the plan).

It is the generator's proof and the bots' third map; the large maps of stages 15–19 are made the same way and finished
by hand in the editor.
"""

from __future__ import annotations

from mapgen import Spec, generate

SPEC = Spec(
    id="polnoch:white_annex",
    seed=1207,
    style="white",
    width=70,
    ground=(["switchboard:switchboard", "storage", "duty", "exam", "washroom"],
            ["canteen", "kitchen", "depot", "duty", "ward"]),
    upper=(["ward", "office", "archive:archive", "storage", "exam", "ward", "washroom"],
           ["ward", "office", "operating", "pharmacy", "lounge", "ward", "storage"]),
    stairs_lock="keycard",
    loops=4,
    ducts=2,
    partitions=1,
)


def build_white_annex():
    return generate(SPEC)[0]


def room_names() -> dict[str, tuple[str, str]]:
    """Room ids with their names in Russian and English, for the lang files (gen_maps.py --lang)."""
    return generate(SPEC)[1]
