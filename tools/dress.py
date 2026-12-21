"""Dresses a map plan in the look of its zone (stage 23).

A plan (tools/map_*.py) lays out walls, floors, doors and furniture from the roles of its zone set; this pass makes
the rooms look lived in and left in a hurry, by rules, the same on every run (all randomness is a hash of the cell and
the map's id):

* walls — each block of a painted wall gets its part (low with the baseboard, band with the border line at 1.5 m,
  high whitewash) from its height over the floor, and the paint of the zone from the foot of its column;
* wear — walls and floors are intact, worn or ruined in patches (a smooth noise, not single blocks): dirtier by the
  doors, more in the rooms whose finish says so (the morgue, the operating block, the basement);
* finishes — a room is painted, tiled to the ceiling or to 2 m, plastered or bare concrete: anything but paint is a
  cladding of plates on the inside of its walls (a wall block is shared by two rooms; the corridor keeps its paint);
* ceilings — corridors and offices get a suspended ceiling one block under the slab, its lamps drop into the grid, and
  a few panels have fallen out (a dark gap, plaster on the floor under it);
* lamps — fluorescent tubes along the room, milk-glass plafonds, lamps of the grid; a lamp set in a wall is a signal lamp;
* details — windows painted over or boarded up in the outer walls, radiators under them, pipes, grilles, switches by
  the doors, a clock stopped at midnight, signs with the names of rooms, posters of the Institute;
* marks — dirt by the doors, drag marks towards the morgue, papers in the offices, damp in the wet rooms, rust running
  down the walls, cracks;
* clutter and incidents (v0.5.1, the playtest of v0.5.0: «палата выглядит пустой») — what lies about a room by its kind
  (sheets pulled off the beds, pills, kidney dishes, papers, prints of shoes), as dense as its CLUTTER line says, and
  in a room that has a kind of incident, the one place where something happened (one story a room, docs/ART.md): the
  thing dropped there, what rolled out of it, the prints going from it to the nearest door and a hand that slid down
  the wall by that door. No naturalism: grey, smudged, things — never blood.

Nothing here changes how the map plays: what it adds stops nobody (marks, plates, panels, lamps under the ceiling),
except radiators, which stand only where nothing of the plan is (no spawn, route, search point, door front or hiding
spot front). Slots, tripwire places, objects, vents and the cells the plan keeps (`MapPlan.undressed`) are never touched.
tools/maplib.validate runs on the dressed plan.
"""

from __future__ import annotations

import fnmatch
from dataclasses import dataclass, field

from maplib import DIRS, AIR, MapPlan, kind, split, zone_set
from gen_env_textures import SIGNS, sign_blocks

# --- Finishes ------------------------------------------------------------------------------------------------------


@dataclass(frozen=True)
class Finish:
    walls: str = "paint"          # paint | tile | tile_low | plaster | concrete
    floor: str | None = None      # a role of the zone set (floor_wood...) or None: as the plan laid it
    ceiling: str = "plain"        # plain | grid
    lamp: str = "plafond"         # tube | plafond (in a grid: panel)
    wear: float = 1.0             # 1 — as the zone set says; more — worn, ruined
    extras: frozenset = frozenset()  # windows, radiators, pipes, damp, drag, papers, posters, clock, stains, vent
    sign: str | None = None       # the sign beside its doors on the corridor side (gen_env_textures.SIGNS)


def F(walls="paint", floor=None, ceiling="plain", lamp="plafond", wear=1.0, extras="", sign=None) -> Finish:
    return Finish(walls, floor, ceiling, lamp, wear, frozenset(extras.split()), sign)


# By the room's name, first match wins (fnmatch). The rooms of the corpus and the hospital, the wing and the annex.
FINISHES: list[tuple[str, Finish]] = [
    ("corridor_morgue", F("concrete", "floor_concrete", lamp="tube", wear=2.0, extras="pipes drag damp stains")),
    ("freight_tunnel", F("concrete", "floor_concrete", lamp="tube", wear=2.2, extras="pipes drag damp")),
    ("wing_corridor_lower", F("concrete", "floor_concrete", lamp="tube", wear=1.8, extras="pipes drag")),
    ("wing_passage_*", F("plaster", None, lamp="tube", wear=1.6, extras="pipes")),
    ("corridor_lab", F("paint", "floor_corridor", "grid", wear=1.1, extras="")),
    ("corridor*", F("paint", "floor_corridor", "grid", wear=1.2, extras="")),
    ("gallery", F("paint", "floor_corridor", lamp="plafond", wear=1.3, extras="posters")),
    ("hall", F("paint", "floor_corridor", lamp="plafond", wear=1.2, extras="posters clock stains")),
    ("reception", F("paint", "floor_corridor", lamp="plafond", wear=1.3, extras="posters clock stains", sign="reception")),
    ("vestibule", F("tile_low", "floor_tile", lamp="plafond", wear=1.6, extras="stains")),
    ("cloakroom", F("paint", "floor_room", lamp="tube", wear=1.3, extras="windows radiators")),
    ("decontamination", F("tile", "floor_tile", lamp="tube", wear=1.8, extras="damp stains")),
    ("showers*", F("tile", "floor_tile", lamp="tube", wear=1.9, extras="damp pipes")),
    ("washroom*", F("tile", "floor_tile", lamp="tube", wear=1.8, extras="damp")),
    ("lavatory*", F("tile", "floor_tile", lamp="tube", wear=2.0, extras="damp stains")),
    ("exam*", F("tile_low", "floor_room", lamp="plafond", wear=1.1, extras="windows radiators")),
    ("registry", F("paint", None, "grid", wear=1.1, extras="papers", sign="registry")),
    ("duty*", F("paint", None, "grid", wear=1.1, extras="papers")),
    # Stage 24, the rebuilt hospital: the ways round the courtyard and over it, the rooms of the catalogue.
    ("ward_gallery", F("paint", "floor_corridor", lamp="plafond", wear=1.3, extras="windows radiators posters")),
    ("service_passage", F("plaster", "floor_concrete", lamp="tube", wear=1.8, extras="pipes damp stains")),
    ("padded", F("padded", "floor_room", lamp="plafond", wear=1.7, extras="stains")),
    ("arcade_*", F("plaster", "floor_tile", lamp="plafond", wear=1.7, extras="damp stains")),
    ("winter_garden", F("paint", "floor_tile", lamp="plafond", wear=1.6, extras="windows damp")),
    ("courtyard", F("plaster", None, lamp="plafond", wear=2.0, extras="")),
    ("gallery_*", F("paint", "floor_corridor", lamp="plafond", wear=1.3, extras="windows posters")),
    ("garden_bridge", F("paint", "floor_corridor", lamp="plafond", wear=1.5, extras="")),
    ("mezzanine", F("paint", "floor_wood", lamp="plafond", wear=1.3, extras="papers posters")),
    ("xray", F("tile_low", "floor_room", lamp="tube", wear=1.4, extras="stains", sign="xray")),
    ("darkroom", F("paint", "floor_concrete", lamp="tube", wear=1.6, extras="pipes damp stains", sign="xray_warn")),
    ("sterilization", F("tile", "floor_tile", lamp="tube", wear=1.6, extras="pipes damp")),
    ("recovery", F("paint", "floor_room", lamp="plafond", wear=1.4, extras="windows radiators stains")),
    ("boiler_room", F("concrete", "floor_concrete", lamp="tube", wear=2.3, extras="pipes damp drag")),
    ("tunnel_west", F("concrete", "floor_concrete", lamp="tube", wear=2.1, extras="pipes damp")),
    # The numbered doors of the hospital (MapPlan.finishes picks them by room; no room has these names).
    ("hospital_ward_1", F("paint", "floor_wood", lamp="plafond", wear=1.35, extras="windows radiators clock stains posters", sign="ward_1")),
    ("hospital_ward_2", F("paint", "floor_wood", lamp="plafond", wear=1.35, extras="windows radiators clock stains posters", sign="ward_2")),
    ("hospital_ward_3", F("paint", "floor_wood", lamp="plafond", wear=1.35, extras="windows radiators clock stains posters", sign="ward_3")),
    ("hospital_operating_1", F("tile", "floor_corridor", lamp="tube", wear=2.3, extras="stains", sign="operating_1")),
    ("hospital_operating_2", F("tile", "floor_corridor", lamp="tube", wear=2.3, extras="stains", sign="operating_2")),
    ("ward*", F("paint", "floor_wood", lamp="plafond", wear=1.35, extras="windows radiators clock stains posters", sign="ward")),
    ("canteen*", F("paint", "floor_room", lamp="plafond", wear=1.3, extras="posters clock stains")),
    ("kitchen*", F("tile_low", "floor_tile", lamp="tube", wear=1.7, extras="pipes stains")),
    ("pantry", F("plaster", "floor_concrete", lamp="tube", wear=1.6, extras="")),
    ("laundry", F("tile_low", "floor_tile", lamp="tube", wear=1.8, extras="pipes damp")),
    ("procedure", F("tile_low", "floor_tile", lamp="tube", wear=1.3, extras="stains", sign="procedure")),
    ("dressing", F("tile_low", "floor_tile", lamp="tube", wear=1.3, extras="stains", sign="dressing")),
    ("nurse*", F("paint", None, lamp="plafond", wear=1.1, extras="papers clock", sign="nurses")),
    ("doctors", F("paint", None, "grid", wear=1.1, extras="papers", sign="doctors")),
    ("surgeons", F("paint", None, "grid", wear=1.1, extras="papers", sign="doctors")),
    ("head_office", F("paint", None, "grid", wear=1.0, extras="papers clock", sign="head")),
    ("isolation", F("tile_low", "floor_room", lamp="plafond", wear=1.6, extras="stains windows")),
    ("lounge*", F("paint", None, lamp="plafond", wear=1.2, extras="posters")),
    ("supplies", F("plaster", "floor_concrete", lamp="tube", wear=1.4, extras="windows", sign="supplies")),
    ("utility", F("plaster", "floor_concrete", lamp="tube", wear=1.6, extras="pipes", sign="utility")),
    ("store", F("plaster", "floor_concrete", lamp="tube", wear=1.5, extras="", sign="store")),
    ("storage*", F("plaster", "floor_concrete", lamp="tube", wear=1.5, extras="")),
    ("depot*", F("plaster", "floor_concrete", lamp="tube", wear=1.5, extras="")),
    ("equipment", F("plaster", "floor_concrete", lamp="tube", wear=1.5, extras="", sign="store")),
    ("linen_upper", F("plaster", "floor_concrete", lamp="tube", wear=1.4, extras="", sign="linen_store")),
    ("linen*", F("plaster", "floor_concrete", lamp="tube", wear=1.4, extras="", sign="linen")),
    ("closet", F("plaster", "floor_concrete", lamp="tube", wear=1.6, extras="pipes", sign="closet")),
    ("drug_store", F("plaster", "floor_room", lamp="tube", wear=1.3, extras="")),
    ("switchboard", F("paint", "floor_concrete", lamp="tube", wear=1.4, extras="pipes", sign="switch_room")),
    # v0.6.4: the fire stairs to the morgue on steel (their treads are steel too: the plan), the service stairs of the
    # laboratory in bare concrete with pipes up their walls.
    ("stairs_morgue*", F("paint", "floor_metal", lamp="tube", wear=1.6, extras="stains")),
    ("stairs_lab*", F("concrete", "floor_concrete", lamp="tube", wear=1.5, extras="pipes damp")),
    ("stairs*", F("paint", None, lamp="plafond", wear=1.3, extras="")),
    ("lift_machine", F("paint", "floor_metal", lamp="tube", wear=1.6, extras="pipes", sign="machine_room")),
    ("lift_pit", F("concrete", "floor_concrete", lamp="tube", wear=2.2, extras="damp drag")),
    ("lift*", F("paint", "floor_metal", lamp="plafond", wear=1.4, extras="")),
    ("operating*", F("tile", "floor_corridor", lamp="tube", wear=2.3, extras="stains", sign="operating")),
    ("preop", F("tile_low", "floor_corridor", lamp="tube", wear=1.6, extras="windows")),
    ("icu", F("paint", "floor_room", lamp="tube", wear=1.4, extras="windows radiators stains")),
    ("laboratory", F("tile_low", "floor_room", lamp="tube", wear=1.3, extras="")),
    ("pharmacy*", F("tile_low", "floor_room", lamp="tube", wear=1.2, extras="")),
    ("archive", F("plaster", "floor_wood", lamp="tube", wear=1.4, extras="papers", sign="archive")),
    ("security", F("paint", None, "grid", wear=1.2, extras="windows papers")),
    ("dispatch", F("paint", None, "grid", wear=1.1, extras="papers clock")),
    ("staff_room", F("paint", None, lamp="plafond", wear=1.2, extras="posters")),
    ("office*", F("paint", None, "grid", wear=1.1, extras="papers")),
    ("autopsy", F("tile", "floor_tile", lamp="tube", wear=2.2, extras="damp stains drag", sign="autopsy")),
    ("morgue", F("tile", "floor_tile", lamp="tube", wear=2.4, extras="damp stains drag", sign="cold")),
    ("morgue_office", F("paint", None, lamp="plafond", wear=1.6, extras="papers")),
    ("morgue_store", F("concrete", "floor_concrete", lamp="tube", wear=2.0, extras="pipes damp")),
    ("morgue_receiving", F("tile_low", "floor_concrete", lamp="tube", wear=2.0, extras="drag damp stains")),
    ("freight_gate", F("concrete", "floor_concrete", lamp="tube", wear=2.2, extras="damp")),
    ("lab", F("tile_low", "floor_tile", lamp="tube", wear=1.2, extras="", sign="lab")),
    ("lab_office", F("paint", None, "grid", wear=1.1, extras="papers")),
    ("lab_wash", F("tile", "floor_tile", lamp="tube", wear=1.7, extras="damp")),
    ("cold_store", F("tile", "floor_tile", lamp="tube", wear=1.6, extras="", sign="cold")),
    ("lab_boxes", F("tile", "floor_room", lamp="tube", wear=1.3, extras="")),
    ("lab_electrical", F("paint", "floor_concrete", lamp="tube", wear=1.4, extras="pipes", sign="electrical")),
    ("lab_staff", F("paint", None, lamp="plafond", wear=1.2, extras="posters")),
    ("operating", F("tile", "floor_corridor", lamp="tube", wear=2.2, extras="stains", sign="operating")),
    # Stage 16, the foundry «Ржавчина» (MapPlan.finishes of tools/map_rust_foundry.py picks them by room; no room has these
    # names). Its walls are what the plan built them of — brick in the shops, sheet steel in the partitions, the painted
    # panel in the offices — so «paint» here means no cladding over them.
    ("rust_hall", F("paint", None, lamp="tube", wear=1.7, extras="pipes stains drag")),
    ("rust_bay", F("paint", None, lamp="tube", wear=1.7, extras="pipes stains")),
    ("rust_catwalk", F("paint", None, lamp="tube", wear=1.5, extras="")),
    ("rust_crane", F("paint", None, lamp="tube", wear=1.6, extras="", sign="crane")),
    ("rust_stairs", F("paint", None, lamp="tube", wear=1.5, extras="pipes")),
    ("rust_corridor", F("paint", None, lamp="tube", wear=1.4, extras="posters")),
    ("rust_corridor_boiler", F("paint", None, lamp="tube", wear=1.9, extras="pipes damp drag")),
    ("rust_passage", F("paint", None, lamp="tube", wear=1.6, extras="pipes")),
    ("rust_vestibule", F("paint", None, lamp="tube", wear=1.6, extras="stains")),
    ("rust_gallery", F("paint", None, lamp="tube", wear=1.8, extras="pipes stains")),
    ("rust_tunnel", F("concrete", None, lamp="tube", wear=2.2, extras="damp pipes")),
    ("rust_airlock", F("paint", None, lamp="tube", wear=1.8, extras="pipes", sign="airlock")),
    ("rust_checkpoint", F("paint", None, lamp="plafond", wear=1.4, extras="posters clock stains", sign="checkpoint")),
    ("rust_lockers", F("tile_low", None, lamp="tube", wear=1.6, extras="pipes damp", sign="lockers")),
    ("rust_first_aid", F("tile_low", None, lamp="plafond", wear=1.3, extras="windows radiators", sign="first_aid")),
    ("rust_canteen", F("tile_low", None, lamp="plafond", wear=1.5, extras="posters stains", sign="canteen")),
    ("rust_time_office", F("paint", None, "grid", wear=1.2, extras="papers clock", sign="time_office")),
    ("rust_switch", F("paint", None, lamp="tube", wear=1.4, extras="pipes", sign="switch_room")),
    ("rust_office", F("paint", None, "grid", wear=1.2, extras="papers windows radiators", sign="shop_office")),
    ("rust_red_corner", F("paint", None, lamp="plafond", wear=1.2, extras="posters windows radiators", sign="red_corner")),
    ("rust_accounting", F("paint", None, "grid", wear=1.1, extras="papers windows radiators", sign="accounting")),
    ("rust_archive", F("paint", None, lamp="tube", wear=1.3, extras="papers", sign="drawing_archive")),
    ("rust_foreman", F("paint", None, "grid", wear=1.2, extras="papers clock", sign="foreman")),
    ("rust_design", F("paint", None, "grid", wear=1.2, extras="papers posters", sign="design_office")),
    ("rust_coal", F("paint", None, lamp="tube", wear=2.2, extras="drag stains", sign="coal_store")),
    ("rust_boiler", F("paint", None, lamp="tube", wear=2.0, extras="pipes damp stains", sign="boiler_room")),
    ("rust_den", F("paint", None, lamp="tube", wear=2.3, extras="stains drag", sign="den")),
    ("rust_boiler_store", F("paint", None, lamp="tube", wear=1.8, extras="pipes", sign="store")),
    ("rust_ash", F("paint", None, lamp="tube", wear=2.3, extras="drag stains", sign="ash_room")),
    ("rust_pump", F("paint", None, lamp="tube", wear=1.9, extras="pipes damp", sign="pump_room")),
    ("rust_control", F("paint", None, "grid", wear=1.4, extras="papers clock", sign="control_room")),
    ("rust_water", F("tile_low", None, lamp="tube", wear=1.9, extras="pipes damp", sign="water_treatment")),
    ("rust_scrap", F("paint", None, lamp="tube", wear=2.2, extras="drag stains", sign="scrap")),
    ("rust_tool_crib", F("paint", None, lamp="tube", wear=1.5, extras="pipes", sign="tool_crib")),
    ("rust_qc", F("tile_low", None, lamp="tube", wear=1.3, extras="papers", sign="qc_lab")),
    ("rust_loading", F("paint", None, lamp="tube", wear=2.0, extras="drag stains", sign="loading")),
    ("rust_warehouse", F("paint", None, lamp="tube", wear=1.6, extras="pipes", sign="goods_store")),
    ("rust_storekeeper", F("paint", None, "grid", wear=1.3, extras="papers clock", sign="storekeeper")),
    ("rust_paint_store", F("paint", None, lamp="tube", wear=1.8, extras="stains", sign="flammable")),
    ("rust_packing", F("paint", None, lamp="tube", wear=1.5, extras="papers", sign="packing")),
    ("rust_core_shop", F("paint", None, lamp="tube", wear=1.7, extras="stains", sign="core_shop")),
    ("rust_fettling", F("paint", None, lamp="tube", wear=1.9, extras="drag stains", sign="fettling")),
    ("rust_drying", F("paint", None, lamp="tube", wear=2.1, extras="pipes stains", sign="drying")),
    ("rust_shop_store", F("paint", None, lamp="tube", wear=1.6, extras="", sign="store")),
    ("rust_patterns", F("paint", None, lamp="tube", wear=1.4, extras="papers", sign="patterns")),
    # Stage 17, the archive «Тишина» (the zone set silence; the walls are what the plan built: oak and whitewash upstairs, the
    # vault below; the floor is the plan's — its parquet carries the boards that creak). Nothing underground has a window.
    ("sil_vestibule", F("paint", None, lamp="plafond", wear=1.1, extras="posters clock")),
    ("sil_coats", F("paint", None, lamp="tube", wear=1.2, extras="", sign="coats")),
    ("sil_registration", F("paint", None, "grid", wear=1.0, extras="papers clock", sign="registration")),
    ("sil_lavatory", F("tile", "floor_tile", lamp="tube", wear=1.8, extras="damp stains")),
    ("sil_buffet", F("tile_low", "floor_tile", lamp="plafond", wear=1.3, extras="posters", sign="buffet")),
    ("sil_smoking", F("paint", None, lamp="plafond", wear=1.5, extras="stains", sign="smoking")),
    ("sil_newspapers", F("paint", None, lamp="plafond", wear=1.2, extras="papers", sign="newspapers")),
    ("sil_corridor", F("paint", None, lamp="plafond", wear=1.0, extras="")),
    ("sil_reading", F("paint", None, lamp="plafond", wear=1.0, extras="papers clock", sign="reading_hall")),
    ("sil_gallery", F("paint", None, lamp="plafond", wear=1.1, extras="papers")),
    ("sil_issue", F("paint", None, lamp="plafond", wear=1.0, extras="papers", sign="issue_desk")),
    ("sil_periodicals", F("paint", None, lamp="tube", wear=1.1, extras="papers", sign="periodicals")),
    ("sil_lecture", F("paint", None, lamp="plafond", wear=1.2, extras="posters clock", sign="lecture_hall")),
    ("sil_exhibition", F("paint", None, lamp="plafond", wear=1.0, extras="posters", sign="exhibition")),
    ("sil_head_reader", F("paint", None, "grid", wear=1.0, extras="papers clock", sign="head_reader")),
    ("sil_method", F("paint", None, "grid", wear=1.1, extras="papers", sign="method_room")),
    ("sil_radio", F("padded", None, lamp="tube", wear=1.3, extras="clock", sign="radio_room")),
    ("sil_rest", F("paint", None, lamp="plafond", wear=1.2, extras="posters", sign="rest_room")),
    ("sil_catalog", F("paint", None, lamp="plafond", wear=1.0, extras="papers clock", sign="catalog_hall")),
    ("sil_corridor_b", F("paint", None, lamp="tube", wear=1.2, extras="posters")),
    ("sil_cataloguing", F("paint", None, "grid", wear=1.1, extras="papers", sign="cataloguing")),
    ("sil_bibliographer", F("paint", None, "grid", wear=1.0, extras="papers", sign="bibliographer")),
    ("sil_typists", F("paint", None, "grid", wear=1.1, extras="papers clock", sign="typists")),
    ("sil_copying", F("tile_low", None, lamp="tube", wear=1.4, extras="papers", sign="copying")),
    ("sil_restoration", F("tile_low", None, lamp="tube", wear=1.2, extras="papers", sign="restoration")),
    ("sil_bindery", F("plaster", None, lamp="tube", wear=1.4, extras="papers", sign="bindery")),
    ("sil_microfilm", F("paint", None, lamp="tube", wear=1.2, extras="papers", sign="microfilm")),
    ("sil_photo", F("tile_low", "floor_tile", lamp="tube", wear=1.6, extras="pipes damp stains", sign="photo_lab")),
    ("sil_viewing", F("padded", None, lamp="plafond", wear=1.1, extras="", sign="viewing")),
    ("sil_paper_store", F("plaster", None, lamp="tube", wear=1.4, extras="papers", sign="paper_store")),
    ("sil_switch", F("paint", None, lamp="tube", wear=1.4, extras="pipes", sign="switch_room")),
    ("sil_accession", F("paint", None, "grid", wear=1.1, extras="papers", sign="accession")),
    ("sil_director", F("paint", None, lamp="plafond", wear=0.9, extras="papers clock", sign="director")),
    ("sil_accounting", F("paint", None, "grid", wear=1.1, extras="papers", sign="accounting")),
    ("sil_council", F("paint", None, lamp="plafond", wear=0.9, extras="posters clock", sign="council")),
    ("sil_stacks", F("paint", None, lamp="tube", wear=1.4, extras="papers damp", sign="main_stacks")),
    ("sil_mobile", F("paint", None, lamp="tube", wear=1.2, extras="papers", sign="mobile_stacks")),
    ("sil_corridor_c", F("paint", None, lamp="tube", wear=1.4, extras="pipes damp")),
    ("sil_passage", F("paint", None, lamp="tube", wear=1.6, extras="pipes damp")),
    ("sil_keeper", F("paint", None, lamp="plafond", wear=1.6, extras="papers clock", sign="keeper")),
    ("sil_special", F("concrete", None, lamp="tube", wear=1.3, extras="papers", sign="special_store")),
    ("sil_maps", F("paint", None, lamp="tube", wear=1.2, extras="papers", sign="map_store")),
    ("sil_films", F("tile", "floor_tile", lamp="tube", wear=1.3, extras="damp", sign="film_store")),
    ("sil_disinfection", F("tile", "floor_tile", lamp="tube", wear=1.9, extras="pipes damp stains", sign="disinfection")),
    ("sil_dusting", F("tile_low", None, lamp="tube", wear=1.5, extras="pipes papers", sign="dusting")),
    ("sil_book_lift", F("concrete", None, lamp="tube", wear=1.6, extras="pipes", sign="book_lift")),
    ("sil_post", F("paint", None, "grid", wear=1.2, extras="papers clock", sign="stack_post")),
    ("sil_drawings", F("paint", None, lamp="tube", wear=1.3, extras="papers", sign="drawings_store")),
    ("sil_stairs", F("paint", None, lamp="plafond", wear=1.2, extras="")),
    ("sil_stairs_service", F("concrete", None, lamp="tube", wear=1.6, extras="pipes damp")),
    ("sil_corridor_d", F("paint", None, lamp="tube", wear=1.6, extras="pipes")),
    ("sil_post_hall", F("paint", None, lamp="tube", wear=1.2, extras="papers clock", sign="post_hall")),
    ("sil_compressor", F("concrete", None, lamp="tube", wear=1.8, extras="pipes stains", sign="compressor")),
    ("sil_sorting", F("paint", None, lamp="tube", wear=1.3, extras="papers", sign="sorting")),
    ("sil_packing", F("paint", None, lamp="tube", wear=1.4, extras="papers", sign="packing")),
    ("sil_dispatcher", F("paint", None, "grid", wear=1.2, extras="papers clock", sign="dispatcher")),
    ("sil_crates", F("paint", None, lamp="tube", wear=1.6, extras="", sign="crates_store")),
    ("sil_vent", F("concrete", None, lamp="tube", wear=1.9, extras="pipes damp", sign="vent_chamber")),
    ("sil_drainage", F("concrete", None, lamp="tube", wear=2.2, extras="pipes damp stains", sign="drainage")),
    ("sil_joinery", F("paint", None, lamp="tube", wear=1.6, extras="", sign="joinery")),
    ("sil_projection", F("padded", None, lamp="tube", wear=1.3, extras="", sign="projection")),
    ("sil_museum", F("paint", None, lamp="plafond", wear=0.9, extras="posters", sign="museum")),
    ("sil_duplicates", F("plaster", None, lamp="tube", wear=1.4, extras="papers", sign="duplicates")),
    ("sil_personnel", F("paint", None, "grid", wear=1.1, extras="papers clock", sign="personnel")),
    ("sil_reserve", F("paint", None, lamp="tube", wear=1.7, extras="damp", sign="reserve")),
    ("sil_phonotheque", F("padded", None, lamp="plafond", wear=1.2, extras="", sign="phonotheque")),
    ("sil_bound", F("paint", None, lamp="tube", wear=1.3, extras="papers", sign="bound_papers")),
    ("sil_negatives", F("tile", "floor_tile", lamp="tube", wear=1.2, extras="", sign="negatives")),
    ("sil_manuscripts", F("plaster", None, lamp="plafond", wear=1.0, extras="papers", sign="manuscripts")),
    ("sil_broadcast", F("paint", None, lamp="tube", wear=1.3, extras="papers", sign="broadcast_store")),
    ("sil_evacuated", F("concrete", None, lamp="tube", wear=1.8, extras="damp drag", sign="evacuated")),
    ("sil_conservation", F("tile_low", None, lamp="tube", wear=1.4, extras="pipes papers", sign="conservation")),
    ("sil_tunnel", F("concrete", None, lamp="tube", wear=1.9, extras="pipes damp")),
    ("sil_gatehouse", F("paint", None, "grid", wear=1.2, extras="clock", sign="gatehouse")),
]
DEFAULT = F()

# v0.6.1 (Issue #20: «все таблички и прочее должно иметь смысл»): a poster says something where it hangs (read, its whole
# text is a rule of the game: Readings in the mod) — the ward round in the wards, quiet in the galleries the wards look
# onto, the rules of the house in its halls, the Institute's «ВСЁ ХОРОШО» where the staff rest. Elsewhere, by chance.
POSTER_PLACES: list[tuple[str, str]] = [
    ("ward_gallery", "quiet"), ("gallery*", "quiet"), ("ward*", "rounds"), ("hall", "rules"), ("reception", "rules"),
    ("mezzanine", "rules"), ("canteen*", "safe"), ("lounge*", "safe"), ("staff_room", "safe"), ("lab_staff", "safe"),
    # Stage 17: the archive asks for silence where people read and walk, and says that all is well where the staff rest.
    ("sil_rest", "safe"), ("sil_buffet", "safe"), ("sil_*", "silence"),
]


def poster_for(room: str, roll: int) -> str:
    for pattern, poster in POSTER_PLACES:
        if fnmatch.fnmatchcase(room, pattern):
            return poster
    return ("quiet", "rules", "rounds", "safe")[roll % 4]


def finish_of(plan: MapPlan, room: str | None) -> Finish:
    if room is None:
        return DEFAULT
    own = plan.finishes.get(room)
    if own is not None:
        return dict(FINISHES)[own] if own in dict(FINISHES) else DEFAULT
    for pattern, finish in FINISHES:
        if fnmatch.fnmatchcase(room, pattern):
            return finish
    return DEFAULT


# --- Determinism -----------------------------------------------------------------------------------------------------

def _mix(value: int) -> int:
    value &= 0xFFFFFFFF
    value ^= value >> 16
    value = (value * 0x7FEB352D) & 0xFFFFFFFF
    value ^= value >> 15
    value = (value * 0x846CA68B) & 0xFFFFFFFF
    value ^= value >> 16
    return value


class Dice:
    """A hash of a cell and a purpose: the same answer on every run for the same map."""

    def __init__(self, seed: str) -> None:
        value = 0x811C9DC5
        for char in seed.encode("utf-8"):
            value = ((value ^ char) * 0x01000193) & 0xFFFFFFFF
        self.seed = value

    def roll(self, purpose: int, x: int, y: int, z: int) -> int:
        """0..65535."""
        return _mix(self.seed ^ _mix(purpose * 0x9E3779B1 + x * 0x85EBCA77 + y * 0xC2B2AE3D + z * 0x27D4EB2F)) & 0xFFFF

    def chance(self, purpose: int, x: int, y: int, z: int, p: float) -> bool:
        return self.roll(purpose, x, y, z) < int(p * 65536)

    def smooth(self, purpose: int, x: int, y: int, z: int, cell: int = 3) -> float:
        """A smooth noise 0..1 over a lattice of `cell` blocks (patches of wear, not single blocks)."""
        gx, fx = divmod(x, cell)
        gy, fy = divmod(y, 2)
        gz, fz = divmod(z, cell)
        total = 0.0
        for dx in (0, 1):
            wx = fx / cell if dx else 1 - fx / cell
            for dy in (0, 1):
                wy = fy / 2 if dy else 1 - fy / 2
                for dz in (0, 1):
                    wz = fz / cell if dz else 1 - fz / cell
                    total += wx * wy * wz * (self.roll(purpose, gx + dx, gy + dy, gz + dz) / 65535.0)
        return total


# --- Block states ------------------------------------------------------------------------------------------------------

def state(path: str, **props) -> str:
    if not props:
        return f"polnoch:{path}"
    return f"polnoch:{path}[" + ",".join(f"{key}={value}" for key, value in sorted(props.items())) + "]"


def with_props(current: str, **changes) -> str:
    namespace, path, props = split(current)
    merged = dict(props)
    merged.update({key: str(value) for key, value in changes.items()})
    return f"{namespace}:{path}[" + ",".join(f"{key}={value}" for key, value in sorted(merged.items())) + "]" if merged else f"{namespace}:{path}"


OPPOSITE = {"north": "south", "south": "north", "east": "west", "west": "east"}
CLOCKWISE = {"north": "east", "east": "south", "south": "west", "west": "north"}
COUNTER = {value: key for key, value in CLOCKWISE.items()}
WALLS = {"painted_wall", "tiled_wall", "plaster_wall", "concrete_wall", "brick_wall", "sheet_wall", "oak_panel", "vault_wall"}
FLOORS = {"linoleum", "floor_tile", "terrazzo", "concrete_floor", "steel_floor", "cast_iron_floor", "parquet"}
CLADDING = {"tile": "tile", "tile_low": "tile", "plaster": "plaster", "concrete": "concrete", "padded": "padded"}

# Purposes of the dice.
WEAR, FLOOR_WEAR, HOLE, PANEL_WEAR, WINDOW, BOARDED, RADIATOR, SWITCH, DIRT, STAIN, PAPER, DAMP, DRIP, CRACK, DEBRIS, POSTER, CLAD = range(17)
LITTER, INCIDENT, PRINTS, HAND, TALLY = range(17, 22)

# v0.5.1: what lies about a room besides dirt and stains (floor marks), the share of its free floor they cover, and the
# kind of what happened in it (None: nothing did): the place is next to a bed ("bed"), a table or a desk ("table"), a
# medicine cabinet ("cabinet") or anywhere in the room ("any"). By the room's name, first match wins.
CLUTTER: list[tuple[str, tuple[str, ...], float, str | None]] = [
    ("ward_gallery", ("footprints", "papers"), 0.02, None),
    ("ward*", ("linen", "pills", "papers"), 0.07, "bed"),
    ("recovery", ("linen", "pills"), 0.06, "bed"),
    ("padded", ("linen",), 0.04, None),
    ("sterilization", ("tray",), 0.05, "table"),
    ("gallery_*", ("footprints", "papers"), 0.02, None),
    ("arcade_*", ("footprints",), 0.02, None),
    ("service_passage", ("footprints", "linen"), 0.03, None),
    ("boiler_room", ("footprints",), 0.03, None),
    ("icu", ("linen", "pills", "tray"), 0.07, "bed"),
    ("isolation", ("linen", "pills"), 0.06, "bed"),
    ("preop", ("linen", "tray"), 0.05, "bed"),
    ("procedure", ("tray", "pills"), 0.06, "table"),
    ("dressing", ("tray", "linen"), 0.06, "table"),
    ("operating*", ("tray", "linen"), 0.06, "table"),
    ("autopsy", ("tray", "linen"), 0.05, "table"),
    ("morgue", ("linen", "footprints"), 0.04, "any"),
    ("morgue_*", ("papers", "footprints"), 0.03, "any"),
    ("exam*", ("papers", "pills"), 0.04, "table"),
    ("nurse*", ("papers", "pills"), 0.05, "table"),
    ("duty*", ("papers",), 0.04, "table"),
    ("doctors", ("papers", "pills"), 0.04, "table"),
    ("surgeons", ("papers", "tray"), 0.04, "table"),
    ("head_office", ("papers",), 0.04, "table"),
    ("pharmacy*", ("pills", "papers"), 0.07, "cabinet"),
    ("drug_store", ("pills",), 0.07, "cabinet"),
    ("laboratory", ("tray", "papers"), 0.04, "table"),
    ("lab", ("tray", "papers"), 0.04, "table"),
    ("lab_*", ("papers",), 0.03, None),
    ("canteen*", ("tray", "papers"), 0.04, "table"),
    ("linen*", ("linen",), 0.08, None),
    ("laundry", ("linen",), 0.06, None),
    ("archive", ("papers",), 0.05, "any"),
    ("registry", ("papers",), 0.04, "table"),
    ("office*", ("papers",), 0.03, "table"),
    ("security", ("papers", "footprints"), 0.03, "table"),
    ("corridor_morgue", ("footprints", "linen"), 0.03, None),
    ("corridor*", ("footprints", "papers", "linen"), 0.02, None),
    ("hall", ("papers", "footprints"), 0.03, None),
    ("reception", ("papers", "footprints"), 0.03, None),
    # Stage 16, the foundry: what was dropped when the shift ran — rubble and footprints in the shops, papers in the offices.
    ("casting_hall", ("debris", "footprints", "drag"), 0.03, "any"),
    ("coal_store", ("debris", "footprints"), 0.04, None),
    ("boiler_hall", ("debris", "footprints"), 0.03, "any"),
    ("stoker_den", ("debris", "stain"), 0.05, "any"),
    ("scrap_yard", ("debris", "drag"), 0.04, None),
    ("fettling", ("debris", "footprints"), 0.05, "table"),
    ("core_shop", ("debris", "papers"), 0.04, "table"),
    ("warehouse", ("papers", "footprints"), 0.02, None),
    ("loading_dock", ("debris", "footprints"), 0.03, None),
    ("checkpoint", ("papers", "footprints"), 0.03, None),
    ("locker_room", ("linen", "footprints"), 0.04, None),
    ("time_office", ("papers",), 0.05, "table"),
    ("accounting", ("papers",), 0.05, "table"),
    ("design_office", ("papers",), 0.05, "table"),
    ("foreman", ("papers",), 0.04, "table"),
    # Stage 17, the archive: papers everywhere, prints of shoes where somebody ran at last.
    ("reading_hall", ("papers", "footprints"), 0.03, "table"),
    ("catalog_hall", ("papers", "footprints"), 0.04, "any"),
    ("main_stacks", ("papers", "debris", "footprints"), 0.035, "any"),
    ("mobile_stacks", ("papers", "footprints"), 0.02, None),
    ("issue_desk", ("papers",), 0.05, "table"),
    ("cataloguing", ("papers",), 0.06, "table"),
    ("typists", ("papers",), 0.06, "table"),
    ("lecture_hall", ("papers", "footprints"), 0.03, None),
    ("keeper_room", ("papers",), 0.08, "any"),
    ("sorting", ("papers", "footprints"), 0.05, "table"),
    ("post_hall", ("papers", "footprints"), 0.04, "any"),
    ("packing", ("papers", "debris"), 0.04, "table"),
    ("special_store", ("papers",), 0.05, "any"),
]
# Next to these blocks of the plan an incident of the kind happens.
INCIDENT_NEAR = {"bed": ("cot",), "table": ("table", "desk", "furniture"), "cabinet": ("medicine_cabinet",), "any": ()}
# What is dropped at the place of an incident, and what rolls out round it.
INCIDENT_MARKS = {"bed": ("linen", "pills"), "table": ("tray", "pills"), "cabinet": ("pills", "pills"), "any": ("papers", "linen")}


@dataclass
class Context:
    plan: MapPlan
    dice: Dice
    wear_base: dict
    floor_ys: list[int] = field(default_factory=list)
    room_at: dict = field(default_factory=dict)
    rect_of: dict = field(default_factory=dict)
    doors: list = field(default_factory=list)
    keep: set = field(default_factory=set)      # never touched
    no_solid: set = field(default_factory=set)  # nothing that blocks a body
    near_door: set = field(default_factory=set)
    grid_rooms: set = field(default_factory=set)
    holes: list = field(default_factory=list)

    def base_of(self, y: int) -> int:
        below = [f for f in self.floor_ys if f < y]
        return below[-1] if below else -1

    def free(self, pos: tuple[int, int, int], solid: bool = False) -> bool:
        if pos in self.keep or (solid and pos in self.no_solid):
            return False
        return self.plan.inside(*pos) and self.plan.get(*pos) == AIR

    def put(self, pos: tuple[int, int, int], block: str) -> None:
        self.plan.cells[pos] = block

    def wall_at(self, pos: tuple[int, int, int]) -> bool:
        namespace, path, _ = split(self.plan.get(*pos))
        return namespace == "polnoch" and path in WALLS

    def finish(self, room: str | None) -> Finish:
        return finish_of(self.plan, room)


def context(plan: MapPlan) -> Context:
    zone = zone_set(plan.look)
    ctx = Context(plan, Dice(plan.id), zone.get("wear", {}))
    ctx.floor_ys = sorted({y for _, y in plan.floors} | {0})
    height = plan.height
    for name, (base, x1, z1, x2, z2) in plan.rooms.items():
        ctx.rect_of[name] = (base, x1, z1, x2, z2)
        for y in range(base + 1, base + height + 1):
            for x in range(x1, x2 + 1):
                for z in range(z1, z2 + 1):
                    ctx.room_at[(x, y, z)] = name
    for pos, block in plan.cells.items():
        namespace, path, props = split(block)
        if namespace == "polnoch" and path == "door":
            ctx.keep.add(pos)
            if props.get("half") == "lower":
                ctx.doors.append((pos, props["facing"]))
    for pos, facing in ctx.doors:
        x, y, z = pos
        fx, fz = DIRS[facing]
        for side in (1, -1):
            front = (x + fx * side, y, z + fz * side)
            ctx.no_solid.add(front)
            ctx.no_solid.add((front[0], y + 1, front[2]))
        for dx in range(-2, 3):
            for dz in range(-2, 3):
                for dy in range(0, 4):
                    ctx.near_door.add((x + dx, y + dy, z + dz))
    # What the plan's systems need as it is.
    for group in plan.slots.values():
        for slot in group:
            ctx.keep.add(tuple(slot))
    for line in plan.tripwires:
        for cell in line:
            ctx.keep.add(tuple(cell))
    for entry in plan.objects.values():
        ctx.keep.add(tuple(entry["pos"]))
    for vent in plan.vents:
        ctx.keep.add(tuple(vent))
        x, y, z = vent
        for dx, dz in DIRS.values():
            ctx.no_solid.add((x + dx, y, z + dz))
    for box in plan.forbidden.values():
        for x in range(box[0], box[3] + 1):
            for y in range(box[1], box[4] + 1):
                for z in range(box[2], box[5] + 1):
                    ctx.keep.add((x, y, z))
    ctx.keep |= plan.undressed
    for spawn in plan.spawns:
        ctx.no_solid.add(tuple(spawn[:3]))
    for points in plan.routes.values():
        for point in points:
            ctx.no_solid.add(tuple(point))
    for point in plan.search_points:
        ctx.no_solid.add(tuple(point))
    for name, box in plan.zones.items():
        if name.startswith("niche") or name == "exit" or name.startswith("trigger"):
            for x in range(box[0], box[3] + 1):
                for y in range(box[1], box[4] + 1):
                    for z in range(box[2], box[5] + 1):
                        ctx.no_solid.add((x, y, z))
    for (x, y, z), block in plan.cells.items():
        namespace, path, props = split(block)
        if namespace == "polnoch" and path in ("locker", "crate", "cot") and "facing" in props:
            dx, dz = DIRS[props["facing"]]
            ctx.no_solid.add((x + dx, y, z + dz))
            ctx.no_solid.add((x + dx, y + 1, z + dz))
    return ctx


def wear_name(ctx: Context, score: float, factor: float) -> str:
    worn = min(0.85, ctx.wear_base.get("worn", 0.34) * factor)
    ruined = min(0.5, ctx.wear_base.get("ruined", 0.07) * factor * factor)
    if score < ruined:
        return "ruined"
    if score < ruined + worn:
        return "worn"
    return "intact"


def neighbour_rooms(ctx: Context, pos: tuple[int, int, int]) -> list[str]:
    x, y, z = pos
    rooms = []
    for dx, dz in DIRS.values():
        room = ctx.room_at.get((x + dx, y, z + dz))
        if room is not None and room not in rooms:
            rooms.append(room)
    return rooms


# --- The passes -----------------------------------------------------------------------------------------------------------

def walls(ctx: Context) -> None:
    """Parts and paint of the painted walls; wear of every wall."""
    plan = ctx.plan
    for pos in sorted(plan.cells):
        block = plan.cells[pos]
        namespace, path, props = split(block)
        if namespace != "polnoch" or path not in WALLS or pos in ctx.keep:
            continue
        x, y, z = pos
        rooms = neighbour_rooms(ctx, pos) or neighbour_rooms(ctx, (x, y - 1, z))
        factor = max((ctx.finish(room).wear for room in rooms), default=1.0)
        score = 0.75 * ctx.dice.smooth(WEAR, x, y, z) + 0.25 * ctx.dice.roll(WEAR + 100, x, y, z) / 65535.0
        if pos in ctx.near_door:
            score -= 0.12
        changes = {"wear": wear_name(ctx, score, factor)}
        if path == "painted_wall":
            base = ctx.base_of(y)
            height = y - base
            changes["part"] = "low" if height == 1 else "band" if height == 2 else "high"
            foot = split(plan.get(x, base + 1, z))
            if foot[0] == "polnoch" and foot[1] == "painted_wall":
                changes["paint"] = foot[2]["paint"]
        plan.cells[pos] = with_props(block, **changes)


def floors(ctx: Context) -> None:
    """The floor of each room by its finish, and wear: in patches, dirtier by the doors."""
    plan = ctx.plan
    zone = zone_set(plan.look)["palette"]
    for name, (base, x1, z1, x2, z2) in ctx.rect_of.items():
        role = ctx.finish(name).floor
        if role is None:
            continue
        floor = zone[role]
        for x in range(x1, x2 + 1):
            for z in range(z1, z2 + 1):
                pos = (x, base, z)
                namespace, path, _ = split(plan.get(*pos))
                if namespace == "polnoch" and path in FLOORS and pos not in ctx.keep:
                    plan.cells[pos] = floor
    for pos in sorted(plan.cells):
        block = plan.cells[pos]
        namespace, path, props = split(block)
        if namespace != "polnoch" or path not in FLOORS or pos in ctx.keep:
            continue
        x, y, z = pos
        room = ctx.room_at.get((x, y + 1, z))
        factor = ctx.finish(room).wear if room else 1.0
        score = 0.7 * ctx.dice.smooth(FLOOR_WEAR, x, y, z, 4) + 0.3 * ctx.dice.roll(FLOOR_WEAR + 100, x, y, z) / 65535.0
        if (x, y + 1, z) in ctx.near_door:
            score -= 0.18
        plan.cells[pos] = with_props(block, wear=wear_name(ctx, score, factor))


def furniture(ctx: Context) -> None:
    """Halves of tall furniture, the direction of furniture with a front, of screens and runners."""
    plan = ctx.plan
    for pos in sorted(plan.cells):
        block = plan.cells[pos]
        namespace, path, props = split(block)
        if namespace != "polnoch":
            continue
        x, y, z = pos
        if path in ("shelf", "steel_cabinet", "screen"):
            below = split(plan.get(x, y - 1, z))
            props_half = "upper" if below[0] == "polnoch" and below[1] == path else "lower"
            block = with_props(block, half=props_half)
        if path in ("desk", "counter", "shelf", "steel_cabinet", "operating_table"):
            room = ctx.room_at.get(pos)
            facing = None
            for side in ("south", "north", "east", "west"):
                dx, dz = DIRS[side]
                behind = (x - dx, y, z - dz)
                if kind(plan.get(*behind)) == "full" and plan.get(x + dx, y, z + dz) == AIR:
                    facing = side
                    break
            if facing is None:
                for side in ("south", "north", "east", "west"):
                    dx, dz = DIRS[side]
                    if plan.get(x + dx, y, z + dz) == AIR:
                        facing = side
                        break
            if facing is not None:
                block = with_props(block, facing=facing)
            del room
        if path == "screen":
            along_x = any(split(plan.get(x + dx, y, z))[1] == "screen" for dx in (-1, 1))
            along_z = any(split(plan.get(x, y, z + dz))[1] == "screen" for dz in (-1, 1))
            block = with_props(block, axis="z" if along_z and not along_x else "x")
        if path == "rug":
            along_x = any(split(plan.get(x + dx, y, z))[1] == "rug" for dx in (-1, 1))
            block = with_props(block, axis="x" if along_x else "z")
        plan.cells[pos] = block


def cladding(ctx: Context) -> None:
    """Tiles, plaster or concrete on the inside of the walls of a room whose finish is not paint."""
    plan = ctx.plan
    for name in sorted(ctx.rect_of):
        base, x1, z1, x2, z2 = ctx.rect_of[name]
        finish = ctx.finish(name)
        material = CLADDING.get(finish.walls)
        if material is None or finish.ceiling == "grid":
            continue
        top = base + (2 if finish.walls == "tile_low" else plan.height)
        for y in range(base + 1, top + 1):
            for x in range(x1, x2 + 1):
                for z in range(z1, z2 + 1):
                    if x not in (x1, x2) and z not in (z1, z2):
                        continue
                    pos = (x, y, z)
                    if not ctx.free(pos):
                        continue
                    sides = {}
                    for side, (dx, dz) in DIRS.items():
                        outside = (x + dx, y, z + dz)
                        if x1 <= outside[0] <= x2 and z1 <= outside[2] <= z2:
                            continue
                        if ctx.wall_at(outside):
                            sides[side] = "true"
                    if not sides:
                        continue
                    score = 0.7 * ctx.dice.smooth(CLAD, x, y, z) + 0.3 * ctx.dice.roll(CLAD + 100, x, y, z) / 65535.0
                    props = {side: sides.get(side, "false") for side in DIRS}
                    ctx.put(pos, state("cladding", material=material, wear=wear_name(ctx, score, finish.wear), mark="none", **props))


def ceilings(ctx: Context) -> None:
    """A suspended ceiling one block under the slab in the rooms whose finish says so; its lamps drop into the grid."""
    plan = ctx.plan
    if plan.height < 4:
        return
    panel = zone_set(plan.look)["palette"]["ceiling"]
    for name in sorted(ctx.rect_of):
        base, x1, z1, x2, z2 = ctx.rect_of[name]
        finish = ctx.finish(name)
        if finish.ceiling != "grid":
            continue
        ctx.grid_rooms.add(name)
        grid = base + plan.height - 1
        top = base + plan.height
        # The lamps of the room (at the top of the room) come down into the grid.
        moved = {}
        for x in range(x1, x2 + 1):
            for z in range(z1, z2 + 1):
                lamp = plan.get(x, top, z)
                namespace, path, props = split(lamp)
                if namespace == "polnoch" and path == "lamp" and plan.get(x, grid, z) == AIR:
                    moved[(x, top, z)] = (x, grid, z)
        for old, new in moved.items():
            lamp = plan.cells.pop(old)
            # A red lamp of the alarm stays red in the grid (stage 24: it leads to the stairs and the exit).
            plan.cells[new] = lamp if split(lamp)[2].get("kind") == "alarm" else with_props(lamp, kind="panel")
            if old in plan.powered:
                plan.powered.discard(old)
                plan.powered.add(new)
            for entry in plan.objects.values():
                if tuple(entry["pos"]) == old:
                    entry["pos"] = list(new)
            ctx.keep.discard(old)
            ctx.keep.add(new)
        factor = finish.wear
        for x in range(x1, x2 + 1):
            for z in range(z1, z2 + 1):
                pos = (x, grid, z)
                if not ctx.free(pos):
                    continue
                if ctx.dice.smooth(HOLE, x, grid, z, 2) < 0.07 * factor * factor:
                    ctx.holes.append((x, base + 1, z))
                    continue
                score = 0.7 * ctx.dice.smooth(PANEL_WEAR, x, grid, z) + 0.3 * ctx.dice.roll(PANEL_WEAR + 100, x, grid, z) / 65535.0
                ctx.put(pos, with_props(panel, wear=wear_name(ctx, score, factor)))


def lamps(ctx: Context) -> None:
    """The kind and direction of the lamps of the rooms: tubes along the room, plafonds (by the room's finish)."""
    plan = ctx.plan
    for pos in sorted(plan.cells):
        block = plan.cells[pos]
        namespace, path, props = split(block)
        if namespace != "polnoch" or path != "lamp" or props.get("kind") in ("alarm", "panel"):
            continue
        x, y, z = pos
        room = ctx.room_at.get(pos)
        finish = ctx.finish(room)
        if room is not None:
            _, x1, z1, x2, z2 = ctx.rect_of[room]
            axis = "x" if (x2 - x1) >= (z2 - z1) else "z"
        else:
            axis = "x"
        plan.cells[pos] = with_props(block, kind=finish.lamp if finish.lamp in ("tube", "plafond") else "plafond", axis=axis)


def wall_cells(ctx: Context, name: str, y: int):
    """The cells of a room along its walls at height y, with the side of the wall: (pos, side)."""
    base, x1, z1, x2, z2 = ctx.rect_of[name]
    for x in range(x1, x2 + 1):
        for z in range(z1, z2 + 1):
            if x not in (x1, x2) and z not in (z1, z2):
                continue
            for side, (dx, dz) in DIRS.items():
                outside = (x + dx, y, z + dz)
                if x1 <= outside[0] <= x2 and z1 <= outside[2] <= z2:
                    continue
                if ctx.wall_at(outside):
                    yield (x, y, z), side


def outer(ctx: Context, wall: tuple[int, int, int], side: str) -> bool:
    """Whether a wall block is in the outer wall of the building: beyond it, no room and no wall (or the plan's edge)."""
    x, y, z = wall
    dx, dz = DIRS[side]
    beyond = (x + dx, y, z + dz)
    if not ctx.plan.inside(*beyond):
        return True
    return beyond not in ctx.room_at and ctx.plan.get(*beyond) == AIR


def details(ctx: Context) -> None:
    plan = ctx.plan
    zone = zone_set(plan.look)["palette"]
    for name in sorted(ctx.rect_of):
        base, x1, z1, x2, z2 = ctx.rect_of[name]
        finish = ctx.finish(name)
        extras = finish.extras
        grid = name in ctx.grid_rooms
        # Windows in the outer walls, every third block, and a radiator under some of them.
        if "windows" in extras:
            for (x, y, z), side in wall_cells(ctx, name, base + 2):
                dx, dz = DIRS[side]
                lower, upper = (x + dx, base + 2, z + dz), (x + dx, base + 3, z + dz)
                along = x if side in ("north", "south") else z
                if along % 3 != 1 or not outer(ctx, lower, side):
                    continue
                if not (ctx.wall_at(lower) and ctx.wall_at(upper)) or lower in ctx.keep or upper in ctx.keep:
                    continue
                boarded = ctx.dice.chance(BOARDED, *lower, 0.25 * finish.wear)
                window_kind = "boarded" if boarded else "painted"
                plan.cells[lower] = state("window", kind=window_kind, part="lower")
                plan.cells[upper] = state("window", kind=window_kind, part="upper")
                if "radiators" in extras and ctx.dice.chance(RADIATOR, *lower, 0.7):
                    spot = (x, base + 1, z)
                    if ctx.free(spot, solid=True) and spot not in ctx.near_door:
                        plan.cells[spot] = state("radiator", facing=OPPOSITE[side])
        # Pipes along the longest wall, at the top of the room (in a grid room: above the grid, seen through its gaps).
        if "pipes" in extras or grid:
            y = base + plan.height
            run = "x" if (x2 - x1) >= (z2 - z1) else "z"
            side = ("north" if run == "x" else "west")
            for (x, yy, z), wall_side in wall_cells(ctx, name, y):
                if wall_side != side:
                    continue
                if ctx.free((x, y, z)) and plan.get(x, y, z) == AIR:
                    plan.cells[(x, y, z)] = state("pipes", facing=OPPOSITE[wall_side])
        # A ventilation grille high on a wall.
        if not grid and (x2 - x1 + 1) * (z2 - z1 + 1) >= 20:
            for (x, y, z), side in wall_cells(ctx, name, base + 3):
                if ctx.dice.chance(PAPER + 50, x, y, z, 0.08) and ctx.free((x, y, z)):
                    plan.cells[(x, y, z)] = state("vent_grille", facing=OPPOSITE[side])
                    break
        # A clock stopped at midnight.
        if "clock" in extras and not grid:
            for (x, y, z), side in wall_cells(ctx, name, base + 3):
                if ctx.free((x, y, z)) and (x + z) % 5 == 2:
                    plan.cells[(x, y, z)] = state("wall_fixture", kind="clock", facing=OPPOSITE[side])
                    break
        # A poster of the Institute on a free stretch of wall (two blocks wide, two high).
        if "posters" in extras and not grid:
            placed = False
            for (x, y, z), side in wall_cells(ctx, name, base + 2):
                if placed:
                    break
                facing = OPPOSITE[side]
                right = DIRS[COUNTER[facing]]
                other = (x + right[0], y, z + right[1])
                cells = [(x, y, z), other, (x, y + 1, z), (other[0], y + 1, other[2])]
                if not all(ctx.free(cell) for cell in cells):
                    continue
                if not ctx.wall_at((other[0] + DIRS[side][0], y, other[2] + DIRS[side][1])):
                    continue
                if ctx.dice.roll(POSTER, x, y, z) > 16000:
                    continue
                # Stage 17: a room of the archive is known by its finish (sil_*).
                own = str(plan.finishes.get(name) or "")
                poster = poster_for(own if own.startswith("sil_") else name, ctx.dice.roll(POSTER + 1, x, y, z))
                # Part 0 top left, 1 top right, 2 bottom left, 3 bottom right as the reader sees it.
                for cell, part in ((cells[2], 0), (cells[3], 1), (cells[0], 2), (cells[1], 3)):
                    plan.cells[cell] = state("poster", kind=poster, part=part, facing=facing)
                placed = True
    switches_and_signs(ctx)
    corridor_signs(ctx)


def door_sides(ctx: Context, pos: tuple[int, int, int], facing: str):
    """The two cells in front of a door and the rooms they are in: [(cell, room, the side of the door it is on)]."""
    x, y, z = pos
    fx, fz = DIRS[facing]
    result = []
    for sign, side in ((1, facing), (-1, OPPOSITE[facing])):
        cell = (x + fx * sign, y, z + fz * sign)
        result.append((cell, ctx.room_at.get(cell), side))
    return result


def switches_and_signs(ctx: Context) -> None:
    plan = ctx.plan
    # The sign of the room first (v0.6.1: the plate matters more than the switch, which goes where the plate is not).
    for pos, facing in sorted(ctx.doors):
        x, y, z = pos
        # The sign of the room, on the other side, to the right of the door as the reader sees it.
        sides = door_sides(ctx, pos, facing)
        for (cell, room, side), (other_cell, other_room, other_side) in ((sides[0], sides[1]), (sides[1], sides[0])):
            if other_room is None or room is None:
                continue
            text = ctx.finish(other_room).sign
            if text is None or ctx.finish(room).sign == text or text not in SIGNS:
                continue
            width = sign_blocks(SIGNS[text][0])
            # The reader stands in `room` looking at the wall; the sign faces him (`side`). To the right of the door, at
            # the height of the eyes; where that wall is taken (a corner, a poster, the next door), to its left; failing
            # both, over the door. v0.6.1 (Issue #20, the names of the rooms): every room that has a plate gets it — the
            # team's panel names a room as its door does, and half of the doors of the hospital had no room for one.
            right = DIRS[COUNTER[side]]
            spots = (
                [(k, y + 1) for k in range(1, width + 1)],
                [(-k, y + 1) for k in range(width, 0, -1)],
                [(j - (width - 1) // 2, y + 2) for j in range(width)],
            )
            for spot in spots:
                cells = [(cell[0] + right[0] * k, h, cell[2] + right[1] * k) for k, h in spot]
                walls = [(x + right[0] * k, h, z + right[1] * k) for k, h in spot]
                # v0.6.4: a plate takes the place of plain cladding on the wall behind it (the concrete of the service
                # stairs, the tiles of a corridor) — the plate of the machine room had none once its landing was clad.
                if (all(ctx.free(c) or plain_cladding(ctx, c, OPPOSITE[side]) for c in cells) and all(ctx.wall_at(w) for w in walls)
                        and not any(c in ctx.no_solid for c in cells)):
                    for part, c in enumerate(cells):
                        plan.cells[c] = state("sign", text=text, part=part, facing=side)
                    break
    room_numbers(ctx)
    for pos, facing in sorted(ctx.doors):
        x, y, z = pos
        for cell, room, side in door_sides(ctx, pos, facing):
            if room is None:
                continue
            # The switch: on the room's side, beside the door, at the height of a hand.
            along = DIRS[CLOCKWISE[side]]
            for step in (1, -1):
                spot = (cell[0] + along[0] * step, y + 1, cell[2] + along[1] * step)
                wall = (x + along[0] * step, y + 1, z + along[1] * step)
                if ctx.wall_at(wall) and ctx.free(spot) and ctx.dice.chance(SWITCH, *spot, 0.55):
                    plan.cells[spot] = state("wall_fixture", kind="switch", facing=side)
                    break


# v0.6.4: where a number plate goes by a door, as (steps to the reader's right along the wall, height over the floor of
# the door): left of the door at the height of the eyes (the name plate goes right), right of it, over either, over the
# door itself, then farther along the wall, past a name plate that took the places by the door.
NUMBER_SPOTS = ((-1, 1), (1, 1), (-1, 2), (1, 2), (0, 2), (-2, 1), (2, 1), (-3, 1), (3, 1), (-4, 1), (4, 1), (-5, 1), (5, 1), (-6, 1), (6, 1))


def plain_cladding(ctx: Context, pos: tuple[int, int, int], wall_side: str) -> bool:
    """Whether a plate may take the place of the cladding in a cell: plain (no mark), on the one wall behind the plate only."""
    if pos in ctx.keep:
        return False
    namespace, path, props = split(ctx.plan.get(*pos))
    if namespace != "polnoch" or path != "cladding" or props.get("mark", "none") != "none":
        return False
    return props.get(wall_side) == "true" and all(props.get(other) != "true" for other in DIRS if other != wall_side)


def room_numbers(ctx: Context) -> None:
    """
    v0.6.4 (stage 24, «номера комнат»): the number plate of every numbered room (MapPlan.numbers, its department in
    MapPlan.departments) by each of its doors from a way — a corridor, a hall, a gallery, stairs: a room that has no
    number —, on the side the reader comes from; a room no way leads to gets its plate by a door from the next room, and
    one whose doors have no free wall outside (a narrow passage clad on both sides) by its door inside. A plate takes the
    place of plain cladding on the wall behind it, as the name plates of the plan do.
    """
    plan = ctx.plan
    if not plan.numbers:
        return
    hung: set[str] = set()
    # From the ways; then, for a room no way's wall had room for, from the next room; at last from inside the room itself.
    for reader in ("way", "room", "inside"):
        for pos, facing in sorted(ctx.doors):
            x, y, z = pos
            sides = door_sides(ctx, pos, facing)
            for (cell, room, side), (inner_cell, other_room, inner_side) in ((sides[0], sides[1]), (sides[1], sides[0])):
                if room is None or other_room is None or room == other_room or other_room not in plan.numbers:
                    continue
                if reader == "way" and room in plan.numbers or reader != "way" and other_room in hung:
                    continue
                if reader == "room" and room not in plan.numbers:
                    continue
                if reader == "inside":
                    cell, side = inner_cell, inner_side
                dept = plan.departments.get(other_room)
                if dept not in ("a", "b", "c", "d", "e"):
                    continue
                right = DIRS[COUNTER[side]]
                for k, h in NUMBER_SPOTS:
                    spot = (cell[0] + right[0] * k, y + h, cell[2] + right[1] * k)
                    wall = (x + right[0] * k, y + h, z + right[1] * k)
                    if (ctx.free(spot) or plain_cladding(ctx, spot, OPPOSITE[side])) and spot not in ctx.no_solid and ctx.wall_at(wall):
                        plan.cells[spot] = state("room_number", facing=side, dept=dept, number=str(plan.numbers[other_room]))
                        hung.add(other_room)
                        break


def corridor_signs(ctx: Context) -> None:
    """«ТИШЕ! ИДЁТ ЭФИР» and «ТИХИЙ ЧАС» on long free walls of the corridors."""
    plan = ctx.plan
    for name in sorted(ctx.rect_of):
        if not name.startswith("corridor") or ctx.finish(name).walls != "paint":
            continue
        base, x1, z1, x2, z2 = ctx.rect_of[name]
        text = "on_air" if ctx.dice.roll(DRIP + 7, x1, base, z1) % 2 == 0 else "quiet"
        width = sign_blocks(SIGNS[text][0])
        y = base + 2
        for (x, _, z), side in wall_cells(ctx, name, y):
            facing = OPPOSITE[side]
            right = DIRS[COUNTER[facing]]
            cells = [(x + right[0] * k, y, z + right[1] * k) for k in range(width)]
            walls = [(c[0] + DIRS[side][0], y, c[2] + DIRS[side][1]) for c in cells]
            if not all(ctx.free(c) and c not in ctx.no_solid and c not in ctx.near_door for c in cells):
                continue
            if not all(ctx.wall_at(w) for w in walls):
                continue
            if ctx.dice.roll(DRIP + 8, x, y, z) > 9000:
                continue
            for part, c in enumerate(cells):
                plan.cells[c] = state("sign", text=text, part=part, facing=facing)
            break


def marks(ctx: Context) -> None:
    plan = ctx.plan
    # Dirt before the doors.
    for pos, facing in ctx.doors:
        for cell, room, _ in door_sides(ctx, pos, facing):
            if ctx.free(cell) and ctx.dice.chance(DIRT, *cell, 0.55):
                plan.cells[cell] = state("floor_mark", mark="dirt", facing=facing)
    # Plaster under the gaps of the suspended ceiling.
    for cell in ctx.holes:
        if ctx.free(cell) and ctx.dice.chance(DEBRIS, *cell, 0.6):
            plan.cells[cell] = state("floor_mark", mark="debris", facing="north")
    for name in sorted(ctx.rect_of):
        base, x1, z1, x2, z2 = ctx.rect_of[name]
        finish = ctx.finish(name)
        extras = finish.extras
        floor_y = base + 1
        cells = [(x, floor_y, z) for x in range(x1, x2 + 1) for z in range(z1, z2 + 1)]
        # Drag marks down the middle of the room, along it: something was taken towards the morgue.
        if "drag" in extras:
            along_x = (x2 - x1) >= (z2 - z1)
            middle = (z1 + z2) // 2 if along_x else (x1 + x2) // 2
            length = x2 - x1 + 1 if along_x else z2 - z1 + 1
            start = ctx.dice.roll(STAIN + 9, x1, base, z1) % max(1, length // 3)
            for i in range(start, min(length, start + max(6, length // 2))):
                cell = (x1 + i, floor_y, middle) if along_x else (middle, floor_y, z1 + i)
                if ctx.free(cell):
                    plan.cells[cell] = state("floor_mark", mark="drag", facing="east" if along_x else "south")
        for cell in cells:
            if not ctx.free(cell):
                continue
            if "papers" in extras and ctx.dice.chance(PAPER, *cell, 0.05):
                plan.cells[cell] = state("floor_mark", mark="papers", facing=("north", "east", "south", "west")[ctx.dice.roll(PAPER + 1, *cell) % 4])
            elif "stains" in extras and ctx.dice.chance(STAIN, *cell, 0.025 * finish.wear):
                plan.cells[cell] = state("floor_mark", mark="stain", facing=("north", "east", "south", "west")[ctx.dice.roll(STAIN + 1, *cell) % 4])
            elif finish.wear >= 1.8 and ctx.dice.chance(DEBRIS + 1, *cell, 0.03):
                plan.cells[cell] = state("floor_mark", mark="debris", facing="north")
            elif finish.wear >= 1.3 and ctx.dice.chance(DIRT + 1, *cell, 0.025):
                plan.cells[cell] = state("floor_mark", mark="dirt", facing="north")
        # Marks on the walls.
        grid = name in ctx.grid_rooms
        for y in range(base + 1, base + plan.height + 1):
            if grid and y >= base + plan.height - 1:
                continue
            for pos, side in wall_cells(ctx, name, y):
                current = split(plan.get(*pos))
                clad = current[0] == "polnoch" and current[1] == "cladding" and current[2].get("mark") == "none"
                if not clad and not ctx.free(pos):
                    continue
                if clad and pos in ctx.keep:
                    continue
                wall = (pos[0] + DIRS[side][0], y, pos[2] + DIRS[side][1])
                wall_wear = current[2]["wear"] if clad else split(plan.get(*wall))[2].get("wear", "intact")
                facing = OPPOSITE[side]
                height = y - base
                # Marks come in patches (a smooth noise over the walls), not block by block: damp rises from the floor
                # of the wet rooms, rust runs down from under the ceiling where the wall is worn, ruined plaster cracks.
                mark = None
                patch = ctx.dice.smooth(DAMP, *pos, 4)
                if "damp" in extras and height <= 2 and patch > 0.72:
                    mark = "damp"
                elif height >= 3 and wall_wear != "intact" and ctx.dice.smooth(DRIP, *pos, 3) > 0.86 - 0.05 * finish.wear:
                    mark = "drip"
                elif wall_wear == "ruined" and ctx.dice.chance(CRACK, *pos, 0.12):
                    mark = "crack"
                elif not clad and height <= 2 and pos in ctx.near_door and finish.wear >= 1.3 and ctx.dice.chance(CRACK + 1, *pos, 0.06):
                    mark = "scratches"
                if mark is None:
                    continue
                if clad:
                    plan.cells[pos] = with_props(plan.get(*pos), mark=mark)
                else:
                    plan.cells[pos] = state("wall_mark", mark=mark, facing=facing)


def clutter_of(room: str) -> tuple[tuple[str, ...], float, str | None] | None:
    for pattern, marks_, share, incident in CLUTTER:
        if fnmatch.fnmatchcase(room, pattern):
            return marks_, share, incident
    return None


FACINGS = ("north", "east", "south", "west")


def floor_mark(mark: str, facing: str) -> str:
    return state("floor_mark", mark=mark, facing=facing)


def clutter(ctx: Context) -> None:
    """
    v0.5.1: what lies about a room by its kind, and where something happened in it (see the docstring of the module).
    Only on free floor (never a slot, a vent, an object, the cells the plan keeps): marks stop nobody.
    """
    plan = ctx.plan
    doors_of: dict[str, list[tuple[int, int, int]]] = {}
    for pos, facing in ctx.doors:
        for cell, room, _ in door_sides(ctx, pos, facing):
            if room is not None:
                doors_of.setdefault(room, []).append(cell)
    for name in sorted(ctx.rect_of):
        rule = clutter_of(name)
        if rule is None:
            continue
        kinds, share, incident = rule
        base, x1, z1, x2, z2 = ctx.rect_of[name]
        floor_y = base + 1
        cells = [(x, floor_y, z) for x in range(x1, x2 + 1) for z in range(z1, z2 + 1)]
        for cell in cells:
            if ctx.free(cell) and ctx.dice.chance(LITTER, *cell, share):
                mark = kinds[ctx.dice.roll(LITTER + 100, *cell) % len(kinds)]
                plan.cells[cell] = floor_mark(mark, FACINGS[ctx.dice.roll(LITTER + 200, *cell) % 4])
        if incident is not None:
            incidents(ctx, name, cells, incident, doors_of.get(name, []))


def incidents(ctx: Context, name: str, cells: list, kind_: str, doors: list) -> None:
    """The place of a room where something happened (one story a room, docs/ART.md): the thing dropped, what rolled out
    round it, the prints to the nearest door of the room and a hand that slid down the wall by that door."""
    plan = ctx.plan
    near = INCIDENT_NEAR[kind_]
    places = []
    for cell in cells:
        if not ctx.free(cell):
            continue
        x, y, z = cell
        if near and not any(split(plan.get(x + dx, y, z + dz))[1] in near for dx, dz in DIRS.values()):
            continue
        places.append(cell)
    if not places:
        return
    chosen = []
    if ctx.dice.chance(INCIDENT + 20, *cells[0], 0.8):
        chosen.append(places[ctx.dice.roll(INCIDENT + 30, *cells[0]) % len(places)])
    dropped, rolled = INCIDENT_MARKS[kind_]
    for place in chosen:
        x, y, z = place
        plan.cells[place] = floor_mark(dropped, FACINGS[ctx.dice.roll(INCIDENT + 10, *place) % 4])
        for dx, dz in list(DIRS.values()):
            around = (x + dx, y, z + dz)
            if ctx.free(around) and ctx.dice.chance(INCIDENT + 11, *around, 0.45):
                plan.cells[around] = floor_mark(rolled, FACINGS[ctx.dice.roll(INCIDENT + 12, *around) % 4])
        if doors:
            door = min(doors, key=lambda d: abs(d[0] - x) + abs(d[2] - z))
            prints(ctx, place, door)
            hand(ctx, name, door)


def prints(ctx: Context, start: tuple[int, int, int], door: tuple[int, int, int]) -> None:
    """Shoe prints from a place towards a door, every other cell, along x first and then along z."""
    x, y, z = start
    path = []
    while (x, z) != (door[0], door[2]):
        if x != door[0]:
            x += 1 if door[0] > x else -1
            facing = "east" if door[0] > start[0] else "west"
        else:
            z += 1 if door[2] > z else -1
            facing = "south" if door[2] > start[2] else "north"
        path.append(((x, y, z), facing))
    for i, (cell, facing) in enumerate(path[:-1]):
        if i % 2 == 1 and ctx.free(cell) and ctx.dice.chance(PRINTS, *cell, 0.8):
            ctx.plan.cells[cell] = floor_mark("footprints", facing)


def hand(ctx: Context, name: str, door: tuple[int, int, int]) -> None:
    """A hand that slid down the wall beside the door, inside the room (on a wall with no cladding)."""
    for height in (2, 1):
        for pos, side in wall_cells(ctx, name, door[1] + height - 1):
            if abs(pos[0] - door[0]) + abs(pos[2] - door[2]) == 1 and ctx.free(pos) and ctx.dice.chance(HAND, *pos, 0.7):
                ctx.plan.cells[pos] = state("wall_mark", mark="handprint", facing=OPPOSITE[side])
                return


def tallies(ctx: Context) -> None:
    """v0.5.1: days counted in the plaster over the beds of the wards and the isolation rooms."""
    plan = ctx.plan
    for name in sorted(ctx.rect_of):
        if not (fnmatch.fnmatchcase(name, "ward*") or name == "isolation"):
            continue
        base, _, _, _, _ = ctx.rect_of[name]
        for pos, side in wall_cells(ctx, name, base + 2):
            x, y, z = pos
            if not ctx.free(pos) or split(plan.get(x, y - 1, z))[1] != "cot":
                continue
            if ctx.dice.chance(TALLY, *pos, 0.3):
                plan.cells[pos] = state("wall_mark", mark="tally", facing=OPPOSITE[side])


def dress(plan: MapPlan) -> MapPlan:
    """Dresses the plan in place (once) and returns it."""
    if plan.dressed or plan.look is None:
        return plan
    ctx = context(plan)
    walls(ctx)
    floors(ctx)
    furniture(ctx)
    cladding(ctx)
    ceilings(ctx)
    lamps(ctx)
    details(ctx)
    marks(ctx)
    clutter(ctx)
    tallies(ctx)
    plan.dressed = True
    return plan
