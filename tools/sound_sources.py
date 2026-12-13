"""The recordings the sounds of the mod are made of: which, and where each comes from.

The first sound of the mod (0.4.3) was synthesized and the owner's playtest called it cartoonish; since 0.4.4 every
sound of the world, every accent and every layer of the music is built of recordings of real things and real
instruments. All of them are in the public domain (CC0 1.0): nothing here asks for attribution and nothing restricts
what the mod may do with it. docs/CREDITS.md thanks the people who recorded them all the same.

    REPOS    the upstream repositories on GitHub, each pinned to a commit
    PACKS    a folder of a repository that is one work of one author: its title, its author, its licence, the notice
             its author left
    SOURCES  the excerpts: name -> pack, the path of the file in the pack, how it is cut

tools/import_sound_sources.py brings the excerpts into tools/sound_sources/ (and --check keeps the folder and this list
the same); tools/soundlib.py reads them (`source("step/hall_e")`). The sounds of Minecraft itself are not used: the
game's own recordings are Mojang's, and the owner asked for sounds that are not of that world.

ESC-50 is a dataset of two thousand five-second clips cut from Freesound recordings; the dataset as a whole is CC BY-NC,
but its LICENSE file names the licence of every original, and only clips whose original is CC0 are taken (the import
checks each one against that file). Their authors are in tools/sound_sources/index.json.
"""

from __future__ import annotations

from dataclasses import dataclass


@dataclass(frozen=True)
class Repo:
    url: str
    commit: str


@dataclass(frozen=True)
class Pack:
    repo: str
    root: str
    title: str
    author: str
    licence: str = "CC0-1.0"
    notice: str = ""


@dataclass(frozen=True)
class Source:
    """
    An excerpt.

    pack    where it comes from (PACKS)
    path    the file, under the root of the pack
    stereo  keep both channels (music, beds); the sounds of the world are mono
    cut     (start, end) seconds of the file to keep instead of trimming its silence; end 0 — to its end
    """

    pack: str
    path: str
    stereo: bool = False
    cut: tuple[float, float] | None = None


LAV = "lav"
BURNES = "These sounds are public domain (Creative Commons 0). — Ben Burnes, _README.txt of the pack"
KENNEY = "License: (Creative Commons Zero, CC0). — License.txt of the pack"
RUBBERDUCK = "Published by rubberduck on OpenGameArt.org under CC0; collected in CC0-Public-Domain-Sounds"

REPOS: dict[str, Repo] = {
    "vsco": Repo("https://github.com/sgossner/VSCO-2-CE", "440300901dfe9275fd84e0b7763af1f8443ae62e"),
    "vcsl": Repo("https://github.com/sgossner/VCSL", "c1ea7bcc3c7309650ab0da9d15c9cd1fbc4a4c7e"),
    "lav": Repo("https://github.com/lavenderdotpet/CC0-Public-Domain-Sounds", "f2b6264f9ab89fabc266914c3654685d68c5a39b"),
    "esc50": Repo("https://github.com/karolpiczak/ESC-50", "33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6"),
}

PACKS: dict[str, Pack] = {
    "vsco": Pack("vsco", "", "VSCO 2: Community Edition", "Versilian Studios (Sam Gossner, Simon Dalzell)",
                 notice="CC0 1.0 Universal (LICENSE). «You are permitted to use these samples for ANY purpose.» — Readme.txt"),
    "vcsl": Pack("vcsl", "", "Versilian Community Sample Library", "Versilian Studios (Sam Gossner) and contributors",
                 notice="CC0 1.0 Universal (LICENSE)"),
    "esc50": Pack("esc50", "audio", "ESC-50: clips whose Freesound originals are CC0", "Freesound contributors (each clip's author is in the index)",
                  notice="Clips of the ESC-50 dataset (K. J. Piczak); the dataset's LICENSE file marks the original of each of these [CC0]"),
    "kenney_rpg": Pack(LAV, "kenney_rpgaudio/Audio", "RPG Audio", "Kenney (kenney.nl)", notice=KENNEY),
    "kenney_impact": Pack(LAV, "kenney_impactsounds/Audio", "Impact Sounds", "Kenney (kenney.nl)", notice=KENNEY),
    "kenney_ui": Pack(LAV, "kenney_uiaudio/Audio", "UI Audio", "Kenney (kenney.nl)", notice=KENNEY),
    "rd_100": Pack(LAV, "100-CC0-SFX", "100 CC0 SFX", "rubberduck (opengameart.org)", notice=RUBBERDUCK),
    "rd_100b": Pack(LAV, "100-cc0-sfx-2", "100 CC0 SFX #2", "rubberduck (opengameart.org)", notice=RUBBERDUCK),
    "rd_woodmetal": Pack(LAV, "100-CC0-wood-metal-SFX", "100 CC0 metal and wood SFX", "rubberduck (opengameart.org)", notice=RUBBERDUCK),
    "rd_break": Pack(LAV, "75-cc0-breaking-falling-hit-sfx", "75 CC0 breaking / falling / hit SFX", "rubberduck (opengameart.org)", notice=RUBBERDUCK),
    "rd_water": Pack(LAV, "40-cc0-water-splash-slime-sfx", "40 CC0 water / splash / slime SFX", "rubberduck (opengameart.org)", notice=RUBBERDUCK),
    "rd_loops": Pack(LAV, "30-cc0-sfx-loops", "30 CC0 SFX loops", "rubberduck (opengameart.org)", notice=RUBBERDUCK),
    "rd_creature": Pack(LAV, "80-CC0-creature-SFX", "80 CC0 creature SFX", "rubberduck (opengameart.org)", notice=RUBBERDUCK),
    "rd_creature2": Pack(LAV, "80-CC0-creature-sfx-2", "80 CC0 creature SFX #2", "rubberduck (opengameart.org)", notice=RUBBERDUCK),
    "rd_rpg": Pack(LAV, "80-CC0-RPG-SFX", "80 CC0 RPG SFX", "rubberduck (opengameart.org)", notice=RUBBERDUCK),
    "rd_bang": Pack(LAV, "25-CC0-bang-sfx", "25 CC0 bang / firework SFX", "rubberduck (opengameart.org)", notice=RUBBERDUCK),
    "bb_fans": Pack(LAV, "bb - Fans and Drones (Jul 2021)", "Fans and Drones", "Ben Burnes (abstractionmusic.com)", notice=BURNES),
    "bb_toolbox": Pack(LAV, "bb - Toolbox Rummaging (Sept 2021)", "Toolbox Rummaging", "Ben Burnes (abstractionmusic.com)", notice=BURNES),
    "bb_mech": Pack(LAV, "bb - Smol Mechanisms (May 2021)", "Smol Mechanisms", "Ben Burnes (abstractionmusic.com)", notice=BURNES),
    "bb_pills": Pack(LAV, "bb - Pill Bottles (Jun 2021)", "Pill Bottles", "Ben Burnes (abstractionmusic.com)", notice=BURNES),
    "bb_paper": Pack(LAV, "bb - Books, Paper, Writing (Jan 2021)", "Books, Paper, Writing", "Ben Burnes (abstractionmusic.com)", notice=BURNES),
    "bb_can": Pack(LAV, "Micro Pack - Small Can", "Micro Pack: Small Can", "Ben Burnes (abstractionmusic.com)", notice=BURNES),
    "bb_chairmat": Pack(LAV, "Micro Pack - Chairmat", "Micro Pack: Chairmat", "Ben Burnes (abstractionmusic.com)", notice=BURNES),
    "bb_record": Pack(LAV, "Micro Pack - Record Fuzzies", "Micro Pack: Record Fuzzies", "Ben Burnes (abstractionmusic.com)", notice=BURNES),
    "bb_em": Pack(LAV, "Micro Pack - NazdyNate - Electromagnetic Sounds", "Micro Pack: Electromagnetic Sounds", "NazdyNate, published by Ben Burnes",
                  notice=BURNES),
    "bb_woosh": Pack(LAV, "Micro Pack - Organic Wooshes", "Micro Pack: Organic Wooshes", "Ben Burnes (abstractionmusic.com)", notice=BURNES),
    "bb_knives": Pack(LAV, "Micro Pack - Kitchen Knives", "Micro Pack: Kitchen Knives", "Ben Burnes (abstractionmusic.com)", notice=BURNES),
    "bb_cutter": Pack(LAV, "Micro Pack - Paper Cutter", "Micro Pack: Paper Cutter", "Ben Burnes (abstractionmusic.com)", notice=BURNES),
    "bb_melon": Pack(LAV, "Micro Pack - CaptSubtle - Melon", "Micro Pack: Melon", "CaptSubtle, published by Ben Burnes", notice=BURNES),
    "lav_beast": Pack(LAV, "beast_or_animal", "Beast or animal", "collected by lavenderdotpet",
                      notice="CC0 1.0 Universal — the LICENSE of CC0-Public-Domain-Sounds"),
    "lav_dog": Pack(LAV, "angerdog", "Angerdog", "lavenderdotpet", notice="CC0 1.0 Universal — the LICENSE of CC0-Public-Domain-Sounds"),
}

SOURCES: dict[str, Source] = {}


def src(name: str, pack: str, path: str, stereo: bool = False, cut: tuple[float, float] | None = None) -> None:
    if name in SOURCES:
        raise ValueError(f"the recording {name} is listed twice")
    SOURCES[name] = Source(pack, path, stereo, cut)


def esc(name: str, clip: str, cut: tuple[float, float] | None = None) -> None:
    """A clip of ESC-50 (`1-155858-E-25`); whole unless `cut`."""
    src(name, "esc50", f"{clip}.wav", cut=cut or (0.0, 0.0))


def bb(name: str, pack: str, file: str, **how) -> None:
    src(name, pack, f"{file}.wav", **how)


def rd(name: str, pack: str, file: str, **how) -> None:
    src(name, pack, f"{file}.ogg", **how)


def vs(name: str, path: str, **how) -> None:
    src(name, "vsco", f"{path}.wav", **how)


# --- Footsteps -------------------------------------------------------------------------------------------------
# Someone walking through a factory hall, hard heels on concrete and boards (RutgerMuller): the steps of the corridors.
for letter in "acde":
    esc(f"step/hall_{letter}", f"1-155858-{letter.upper()}-25")
esc("step/wet", "1-51147-A-25")        # wet feet in a shower cabin
esc("step/carpet", "5-234855-A-25")
esc("step/wood", "4-198962-A-25")
esc("step/stairs", "5-51149-A-25")     # wooden stairs that squeak
for number in range(10):
    rd(f"step/boot_{number}", "kenney_rpg", f"footstep0{number}")
for number in (1, 2, 3):
    rd(f"step/puddle_{number}", "rd_100b", f"sfx100v2_footstep_wet_0{number}")

# --- The body, cloth -------------------------------------------------------------------------------------------
for number in (1, 2, 3, 4):
    rd(f"cloth/move_{number}", "kenney_rpg", f"cloth{number}")
rd("cloth/belt_1", "kenney_rpg", "clothBelt")
rd("cloth/belt_2", "kenney_rpg", "clothBelt2")
rd("cloth/drop", "kenney_rpg", "dropLeather")
rd("cloth/handle_1", "kenney_rpg", "handleSmallLeather")
rd("cloth/handle_2", "kenney_rpg", "handleSmallLeather2")
for number in range(5):
    rd(f"body/soft_{number}", "kenney_impact", f"impactSoft_heavy_00{number}")
    rd(f"body/punch_{number}", "kenney_impact", f"impactPunch_heavy_00{number}")
bb("body/thump", "bb_toolbox", "Big Thump")
bb("body/thunk", "bb_toolbox", "Good Thunk")
for number in (1, 2, 3):
    bb(f"body/knock_{number}", "bb_melon", f"Knock the Melon {number}")
    bb(f"body/slap_{number}", "bb_melon", f"Slap the Melon {number}")
bb("body/hammer", "bb_melon", "Hammer Strike")
bb("body/goo_1", "bb_melon", "Uncomfortable Gooshy Sounds 1")
bb("body/tear_1", "bb_melon", "Rip and Tear 1")
bb("body/tear_2", "bb_melon", "Rip and Tear 2")

# --- Breath and voices of people -------------------------------------------------------------------------------
esc("breath/frightened", "3-112557-A-23")
esc("breath/scared_a", "3-166125-A-23")
esc("breath/scared_b", "3-166125-B-23")
esc("breath/heavy_a", "1-30709-A-23")
esc("breath/heavy_b", "1-30709-B-23")
esc("breath/heavy_c", "1-30709-C-23")
esc("breath/deep", "1-18631-A-23")
esc("breath/slow_a", "4-205526-A-23")
esc("breath/slow_b", "4-205526-B-23")
esc("breath/asleep", "4-207116-A-23")
esc("breath/woman", "3-108160-A-23")
esc("breath/female", "2-95567-A-23")
esc("breath/girl", "5-235593-A-23")
esc("breath/contained_a", "5-232816-A-23")
esc("breath/contained_b", "5-233260-A-23")
esc("breath/sport", "5-238492-A-23")
esc("breath/long_a", "2-54961-A-23")
esc("breath/long_b", "2-54962-A-23")
esc("breath/werewolf", "5-261464-A-23")
# A man's voice without words: rubberduck's own recordings (docs/CONVENTIONS.md: no sound of another game, so not
# the players of an arena shooter, CC0 or not).
for number in range(1, 6):
    rd(f"man/hurt_{number}", "rd_creature", f"hurt_0{number}")
for number in range(1, 3):
    rd(f"man/scream_{number}", "rd_creature", f"scream_0{number}")
rd("man/ooh", "rd_creature", "ooh")
for number in range(1, 5):
    rd(f"man/die_{number}", "rd_creature2", f"die_0{number}")
for number in range(1, 6):
    rd(f"man/attack_{number}", "rd_creature2", f"attack_0{number}")
for number in range(1, 4):
    rd(f"cough/rd_{number}", "rd_creature", f"cough_0{number}")
rd("throat/breath_2", "rd_creature2", "breath_02")
esc("cough/sick", "3-146873-A-24")
esc("cough/man", "3-125418-A-24")
esc("cough/tos_1", "2-87794-A-24")
esc("cough/tos_6", "2-87799-A-24")
esc("cough/short", "5-209719-A-24")
esc("snore/deep", "1-20545-A-28")
esc("snore/man", "3-151557-A-28")
esc("snore/loud", "3-151557-B-28")
esc("laugh/man", "5-263775-A-26")
esc("laugh/male", "3-119459-A-26")
esc("baby/cry_hard", "3-151080-A-20")   # what is left in the voice box of the signal doll
esc("baby/cry_long", "4-167077-A-20")
for number in range(1, 9):
    rd(f"man/huh_{number}", "rd_creature2", f"human_0{number}")
for number in range(1, 6):
    rd(f"throat/grunt_{number}", "rd_creature", f"grunt_0{number}")
for number in range(6, 10):
    rd(f"throat/grunt_{number}", "rd_creature2", f"grunt_0{number}")
rd("throat/nose", "rd_creature", "nose")
rd("throat/breath", "rd_creature", "breath")
rd("throat/snore", "rd_creature2", "snore_02")

# --- Animals: the throats of what is not a person --------------------------------------------------------------
src("beast/growl_0", "lav_beast", "Growl.wav")
src("beast/growl_1", "lav_beast", "Growl 1.wav")
src("beast/growl_2", "lav_beast", "Growl 2.wav")
src("beast/voice_0", "lav_beast", "Voice.wav")
src("beast/voice_3", "lav_beast", "Voice 3.wav")
for number in (1, 2, 3, 5, 6):
    rd(f"beast/dog_{number}", "lav_dog", f"angerdog{number}")
for letter in "abcd":
    esc(f"beast/pig_{letter}", f"2-158746-{letter.upper()}-2")     # a pig grunting and grumbling (felix.blume)
esc("beast/pig_snort", "3-257858-A-2")
esc("beast/pig_squeal_a", "1-260640-A-2")
esc("beast/pig_squeal_c", "1-260640-C-2")
esc("beast/pig_scream", "3-233151-A-2")
esc("beast/cat_attack", "3-146972-A-5")
esc("beast/cat_mad_a", "4-133047-A-5")
esc("beast/cat_mad_b", "4-133047-B-5")
esc("beast/cat_mad_c", "4-133047-C-5")
esc("beast/cat_howl", "3-146965-A-5")
esc("beast/flies_a", "5-198278-A-7")
esc("beast/flies_b", "5-198278-B-7")
esc("beast/fly", "5-195518-A-7")

# --- Doors, hinges, knocks -------------------------------------------------------------------------------------
for number in (1, 2):
    rd(f"door/open_{number}", "kenney_rpg", f"doorOpen_{number}")
for number in (1, 2, 3, 4):
    rd(f"door/close_{number}", "kenney_rpg", f"doorClose_{number}")
for number in (1, 2, 3):
    rd(f"door/creak_{number}", "kenney_rpg", f"creak{number}")
rd("door/latch", "kenney_rpg", "metalLatch")
rd("door/click", "kenney_rpg", "metalClick")
for number in range(1, 6):
    rd(f"door/rd_{number}", "rd_100b", f"sfx100v2_door_0{number}")
for number in (1, 2, 3, 4):
    rd(f"door/rd_close_{number}", "rd_100", f"door_close_0{number}")
rd("door/rd_open", "rd_100", "door_open")
for number in range(1, 8):
    rd(f"door/slam_{number}", "rd_100", f"slam_0{number}")
esc("door/oc_close_mic", "2-118624-A-30")
esc("door/oc_ortf", "2-118625-A-30")
for letter in "abcdefgh":
    esc(f"creak/hinge_{letter}", f"1-51805-{letter.upper()}-33")
esc("creak/door", "3-94355-A-33")
for letter in "abcd":
    esc(f"creak/cabinet_{letter}", f"3-103401-{letter.upper()}-33")
esc("creak/crdr_2", "4-107117-A-33")
esc("creak/crdr_5", "4-107120-A-33")
esc("creak/crdr_7", "4-107122-A-33")
esc("creak/slow", "4-132839-A-33")
esc("creak/short", "5-173568-A-33")
esc("creak/pier", "5-191497-A-33")
esc("creak/screws", "2-123712-A-33")
esc("knock/large", "2-133889-A-30")
esc("knock/second", "2-134915-A-30")
esc("knock/urgent", "3-144510-A-30")
esc("knock/hunter", "5-256512-A-30")
esc("knock/bang", "4-261068-A-30")
esc("knock/room", "5-250026-B-30")
esc("knock/wood", "1-103999-A-30")
esc("knock/polite", "3-154378-A-30")
esc("knock/pay_a", "1-81001-A-30")
esc("knock/pay_b", "1-81001-B-30")

# --- Wood ------------------------------------------------------------------------------------------------------
for number in (1, 2):
    rd(f"wood/break_{number}", "rd_woodmetal", f"wood_breaking_0{number}")
    rd(f"wood/close_{number}", "rd_woodmetal", f"wood_close_0{number}")
    rd(f"wood/squeak_{number}", "rd_woodmetal", f"wood_squeak_0{number}")
for number in (1, 2, 3, 4):
    rd(f"wood/crack_{number}", "rd_woodmetal", f"wood_cracking_0{number}")
    rd(f"wood/slam_{number}", "rd_woodmetal", f"wood_slam_0{number}")
    rd(f"wood/bfh_break_{number}", "rd_break", f"bfh1_wood_breaking_0{number}")
for number in range(1, 7):
    rd(f"wood/fall_{number}", "rd_woodmetal", f"wood_falling_0{number}")
for number in range(1, 10):
    rd(f"wood/hit_{number}", "rd_woodmetal", f"wood_hit_0{number}")
for number in range(5):
    rd(f"wood/heavy_{number}", "kenney_impact", f"impactWood_heavy_00{number}")
    rd(f"wood/plank_{number}", "kenney_impact", f"impactPlank_medium_00{number}")
rd("wood/box_open", "rd_100", "wooded_box_open")
for number in (1, 2, 3):
    rd(f"wood/thing_{number}", "rd_100", f"wooden_0{number}")
bb("wood/drawer_close_1", "bb_toolbox", "Close Drawer 1")
bb("wood/drawer_close_2", "bb_toolbox", "Close Drawer 2")
bb("wood/drawer_move", "bb_toolbox", "Drawer Move")
for name in ("wood_click_f", "wood_click_mp", "wood_click_pp_1", "wood_click3", "wood_click3_loud", "claves_mf", "claves_pp1", "slapstick1", "slapstick2",
             "slapstick3", "slapstick_quiet1", "ratchet1", "ratchet2", "guiro_long", "guiro_short", "guiro_superlong", "vibraslap1", "vibraslap2",
             "maraca_shake"):
    vs(f"perc/{name}", f"VSCO 1 Percussion/varWood/{name}")
for number in (1, 2, 3, 4):
    vs(f"perc/slit_ff_{number}", f"VSCO 1 Percussion/varWood/log_drum/slitdrum0_ff_{number}")

# --- Metal -----------------------------------------------------------------------------------------------------
for number in range(1, 6):
    rd(f"metal/hit_{number}", "rd_woodmetal", f"metal_hit_0{number}")
for number in range(1, 7):
    rd(f"metal/sheet_{number}", "rd_woodmetal", f"metal_sheet_0{number}")
rd("metal/close", "rd_woodmetal", "metal_close_01")
rd("metal/open", "rd_woodmetal", "metal_open_01")
rd("metal/slam", "rd_woodmetal", "metal_slam_01")
rd("metal/fall_1", "rd_woodmetal", "metal_falling_01")
rd("metal/fall_2", "rd_woodmetal", "metal_falling_02")
rd("metal/spring_1", "rd_woodmetal", "metal_spring_01")
rd("metal/spring_2", "rd_woodmetal", "metal_spring_02")
rd("metal/lock_open", "rd_woodmetal", "lock_open_01")
for number in range(1, 8):
    rd(f"metal/keys_{number}", "rd_woodmetal", f"keys_0{number}")
for number in range(1, 13):
    rd(f"metal/thing_{number}", "rd_100", f"metal_{number:02d}")
for number in range(1, 10):
    rd(f"metal/coil_{number}", "rd_100", f"spring_0{number}")
for number in range(1, 6):
    rd(f"metal/bfh_fall_{number}", "rd_break", f"bfh1_metal_falling_0{number}")
for number in range(1, 7):
    rd(f"metal/bfh_hit_{number}", "rd_break", f"bfh1_metal_hit_0{number}")
for number in (1, 2, 3):
    rd(f"metal/chain_{number}", "rd_rpg", f"chain_0{number}")
    rd(f"metal/lock_{number}", "rd_rpg", f"lock_0{number}")
rd("metal/key_open_1", "rd_100", "key_open_01")
rd("metal/key_open_2", "rd_100", "key_open_02")
for number in range(5):
    rd(f"metal/heavy_{number}", "kenney_impact", f"impactMetal_heavy_00{number}")
    rd(f"metal/medium_{number}", "kenney_impact", f"impactMetal_medium_00{number}")
    rd(f"metal/light_{number}", "kenney_impact", f"impactMetal_light_00{number}")
    rd(f"metal/plate_{number}", "kenney_impact", f"impactPlate_heavy_00{number}")
    rd(f"metal/plate_light_{number}", "kenney_impact", f"impactPlate_light_00{number}")
    rd(f"metal/tin_{number}", "kenney_impact", f"impactTin_medium_00{number}")
    rd(f"metal/bell_{number}", "kenney_impact", f"impactBell_heavy_00{number}")
for number in (1, 2, 3):
    rd(f"metal/pot_{number}", "kenney_rpg", f"metalPot{number}")
for number in (1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 14):
    vs(f"metal/vs_hit_{number}", f"Miscellania Raw/Misc 1/metal_hit{number}")
vs("metal/chain_grind", "Miscellania Raw/Misc 1/chain_grind")
vs("metal/chain_loop", "Miscellania Raw/Misc 1/chain_loop")
vs("metal/chain_grind_loop", "Miscellania Raw/Misc 1/chaingrindLoop")
for number in (1, 2, 3):
    vs(f"metal/anvil_{number}", f"Percussion/Anvil_Hit1_v{number}_Sum")
    vs(f"metal/brake_{number}", f"Percussion/BrakeDrum1_Hammer_v{number}_Sum")
vs("metal/brake_fff", "VSCO 1 Percussion/varMetal/various/brake_fff")
bb("metal/hinge_1", "bb_toolbox", "Metal Hinge 1")
bb("metal/hinge_2", "bb_toolbox", "Metal Hinge 2")
bb("metal/snap", "bb_toolbox", "SNAP")
for number in (1, 2, 3, 4, 5):
    bb(f"metal/nails_{number}", "bb_toolbox", f"Shake Nail Box {number}")
for number in (1, 2, 3):
    bb(f"metal/brush_{number}", "bb_toolbox", f"Big Metal Brush {number}")
for number in range(1, 8):
    bb(f"metal/wrench_{number}", "bb_mech", f"Pipe Wrench {number}")
for number in (1, 2, 3):
    bb(f"metal/ratchet_harsh_{number}", "bb_mech", f"Ratchet Harsh {number}")
for number in (1, 2, 3, 4, 5):
    bb(f"metal/ratchet_{number}", "bb_mech", f"Ratchet Muted {number}")
    bb(f"metal/blade_{number}", "bb_mech", f"Spring Loaded Blade {number}")
    bb(f"metal/coiler_{number}", "bb_mech", f"Cable Coiler {number}")
for number in (1, 2, 3):
    bb(f"metal/scissors_{number}", "bb_mech", f"Jagged Scissors {number}")
for name, file in (("crush_1", "Small Can - Crush 1"), ("crush_2", "Small Can - Crush 2"), ("dent_1", "Small Can - Dent 1"), ("dent_2", "Small Can - Dent 2"),
                   ("drag", "Small Can - Drag on Tile"), ("roll_1", "Small Can - Roll on Tile"), ("roll_2", "Small Can - Roll on Tile 2"),
                   ("tap", "Small Can - Tap on Tile"), ("clatter_1", "Small Crushed Can - Clatter"), ("clatter_2", "Small Crushed Can - Clatter 2"),
                   ("clatter_3", "Small Crushed Can - Clatter 3"), ("drop", "Small Crushed Can - Dropping"), ("pluck", "Small Can - Pluck Tab 2"),
                   ("flick", "Small Can - Flick")):
    bb(f"can/{name}", "bb_can", file)
for number in range(1, 10):
    bb(f"scrape/knife_{number}", "bb_knives", f"Big Knife - Scrape {number}")
for number in (1, 2, 3):
    bb(f"scrape/unpleasant_{number}", "bb_knives", f"Unpleasant Scraping {number}")
    bb(f"scrape/tap_{number}", "bb_knives", f"Big Knife - Tap {number}")
for number in range(1, 6):
    bb(f"scrape/serrated_{number}", "bb_knives", f"Serrated Knife - Scrape {number}")
vs("scrape/brick_1", "Miscellania Raw/Misc 1/brick_scrape")
vs("scrape/brick_2", "Miscellania Raw/Misc 1/brick_scrape2")

# --- Glass, stone, ceramics ------------------------------------------------------------------------------------
for number in range(1, 9):
    vs(f"glass/break_{number}", f"Miscellania Raw/Misc 1/glass_break{'' if number == 1 else number}")
esc("glass/shatter_1", "3-203375-A-39")
esc("glass/shatter_2", "3-203374-A-39")
esc("glass/shatter_3", "3-203373-A-39")
esc("glass/shatter_5", "3-203377-A-39")
esc("glass/bottle", "4-212698-A-39")
esc("glass/window", "2-112213-B-39")
for number in range(1, 7):
    rd(f"glass/bfh_break_{number}", "rd_break", f"bfh1_glass_breaking_0{number}")
for number in (1, 2, 3, 4):
    rd(f"glass/bfh_fall_{number}", "rd_break", f"bfh1_glass_falling_0{number}")
for number in range(5):
    rd(f"glass/light_{number}", "kenney_impact", f"impactGlass_light_00{number}")
    rd(f"glass/medium_{number}", "kenney_impact", f"impactGlass_medium_00{number}")
for number in range(1, 6):
    rd(f"glass/thing_{number}", "rd_100", f"glass_0{number}")
for number in (1, 2, 3, 4):
    rd(f"glass/dishes_{number}", "rd_100", f"dishes_0{number}")
for number in range(1, 10):
    rd(f"stone/fall_{number}", "rd_break", f"bfh1_rock_falling_0{number}")
for number in (1, 2, 3):
    rd(f"stone/break_{number}", "rd_break", f"bfh1_rock_breaking_0{number}")
    rd(f"stone/pebbles_{number}", "rd_100b", f"sfx100v2_stones_0{number}")
for number in (1, 2, 3, 4):
    rd(f"stone/item_{number}", "rd_rpg", f"item_stone_0{number}")
for number in range(5):
    rd(f"stone/mining_{number}", "kenney_impact", f"impactMining_00{number}")
bb("stone/plaster_1", "bb_cutter", "Plaster Clatter")
bb("stone/plaster_2", "bb_cutter", "Plaster Clatter 2")

# --- Water -----------------------------------------------------------------------------------------------------
esc("drip/echoing", "3-166326-A-15")
esc("drip/parking", "5-262641-A-15")
esc("drip/metal", "3-166324-A-15")
esc("drip/one_a", "2-139748-A-15")
esc("drip/two", "2-139749-A-15")
esc("drip/droplets_a", "4-212604-A-15")
esc("drip/droplets_c", "4-212604-C-15")
esc("drip/drop", "3-156907-A-15")
esc("drip/will", "4-188293-A-15")
for number in (1, 2, 3, 4, 5, 6, 7, 8):
    rd(f"water/splash_{number}", "rd_water", f"splash_0{number}")
rd("water/loop_1", "rd_water", "loop_water_01")
rd("water/loop_2", "rd_water", "loop_water_02")
for number in (1, 2, 3):
    rd(f"water/bubble_{number}", "rd_water", f"bubble_0{number}")

# --- Small things in the hands ---------------------------------------------------------------------------------
for number in (1, 2, 3, 4):
    bb(f"hand/button_{number}", "bb_mech", f"Click Button {number}")
    bb(f"hand/rummage_{number}", "bb_toolbox", f"Rummage {number}")
bb("hand/flashlight_1", "bb_toolbox", "Flashlight Clicky 1")
bb("hand/flashlight_2", "bb_toolbox", "Flashlight Clicky 2")
bb("hand/click_1", "bb_toolbox", "Click 1")
bb("hand/click_2", "bb_toolbox", "Click 2")
for number in (1, 2, 3):
    bb(f"hand/tape_{number}", "bb_toolbox", f"Pull Tape {number}")
bb("hand/crinkle", "bb_toolbox", "Crinkly Plastic")
bb("hand/cap_click_1", "bb_pills", "Cap Click 1")
bb("hand/cap_click_2", "bb_pills", "Cap Click 2")
bb("hand/pop_1", "bb_pills", "Bottle Pop 1")
bb("hand/pop_2", "bb_pills", "Bottle Pop 2")
bb("hand/twist_1", "bb_pills", "Twist Cap 1")
bb("hand/twist_2", "bb_pills", "Twist Cap 2")
bb("hand/pills_1", "bb_pills", "Prescription - Shake 1")
bb("hand/pills_2", "bb_pills", "Prescription - Shake 2")
bb("hand/pills_3", "bb_pills", "Glucosamine - Shake 1")
bb("hand/pills_roll", "bb_pills", "Glucosamine - Roll 1")
for number in (1, 2, 3, 4, 5):
    bb(f"hand/plastic_{number}", "bb_mech", f"Spring Loaded Plastic {number}")
for name, file in (("page_1", "Page Turn 1"), ("page_2", "Page Turn 2"), ("page_3", "Page Turn 3"), ("page_fast", "Page Turn Fast"), ("riffle_1", "Riffle Pages 1"),
                   ("riffle_2", "Riffle Pages 2"), ("riffle_3", "Riffle Pages 3"), ("tap_1", "Hardcover Tap 1"), ("tap_2", "Hardcover Tap 2"),
                   ("taps_1", "Hardcover Taps 1"), ("soft_tap", "Softcover Tap 1"), ("pencil_1", "Mech Pencil Click 1"), ("pencil_2", "Mech Pencil Click 2"),
                   ("pen_cap", "Pen Cap Clicks 1")):
    bb(f"paper/{name}", "bb_paper", file)
for name, file in (("flutter_1", "Paper Flutter"), ("flutter_2", "Paper Flutter 2"), ("flutter_3", "Paper Flutter 3"), ("floppy", "Floppy Paper"),
                   ("cut_1", "Cut Paper 1"), ("cut_2", "Cut Paper 2"), ("lid_snap", "Lid Snap"), ("open_close", "Open Close"), ("open_close_2", "Open Close 2"),
                   ("scraps", "Paper Scraps"), ("caress", "Caress Paper")):
    bb(f"paper/{name}", "bb_cutter", file)
rd("paper/book_close", "kenney_rpg", "bookClose")
rd("paper/book_open", "kenney_rpg", "bookOpen")
for number in (1, 2, 3):
    rd(f"paper/book_place_{number}", "kenney_rpg", f"bookPlace{number}")
    rd(f"paper/book_flip_{number}", "kenney_rpg", f"bookFlip{number}")
for number in range(1, 12):
    rd(f"hand/switch_{number}", "kenney_ui", f"switch{number}")
rd("hand/switch_a", "rd_100", "switch_01")
rd("hand/switch_b", "rd_100", "switch_02")
rd("hand/switch_c", "rd_100b", "sfx100v2_switch_01")
rd("hand/switch_d", "rd_100b", "sfx100v2_switch_02")
for name, file in (("swish_1", "Swish 1"), ("swish_2", "Swish 2"), ("swish_3", "Swish 3"), ("swish_4", "Swish 4"), ("swish_5", "Swish 5"), ("swish_6", "Swish 6"),
                   ("classic_1", "Classic Swish 1"), ("classic_2", "Classic Swish 2"), ("classic_3", "Classic Swish 3"), ("slash", "Slash"), ("combo_1", "Combo 1"),
                   ("twirl_1", "Twirl 1"), ("twirl_3", "Twirl 3"), ("thunk_1", "Thunk 1"), ("gentle", "Gentle Swish")):
    bb(f"air/{name}", "bb_woosh", file)
for number in (1, 2, 3):
    rd(f"air/hiss_{number}", "rd_100b", f"sfx100v2_air_0{number}")

# --- Machines, electricity, air of the building ----------------------------------------------------------------
for name, file in (("vent", "Air Vent"), ("furnace", "Furnace Fan"), ("large", "Large Fan"), ("fridge", "Refridgerator"), ("dehumidifier", "Dehumidifier"),
                   ("bathroom", "Bathroom Fan"), ("small", "Small Fan")):
    bb(f"fan/{name}", "bb_fans", file, stereo=True, cut=(8.0, 32.0))
vs("fan/blower", "Keys/Organ/Rode_Blower", stereo=True, cut=(4.0, 30.0))
for name, file in (("room_1", "NazdyNate - EM Room Noise 1"), ("room_2", "NazdyNate - EM Room Noise 2"), ("room_3", "NazdyNate - EM Room Noise 3"),
                   ("monitor_1", "NazdyNate - Computer Monitor 1"), ("monitor_2", "NazdyNate - Computer Monitor 2"), ("monitor_3", "NazdyNate - Computer Monitor 3"),
                   ("tower_1", "NazdyNate -Computer Tower 1"), ("tower_2", "NazdyNate -Computer Tower 2"), ("phone_1", "NazdyNate - Cell Phone 1"),
                   ("phone_3", "NazdyNate - Cell Phone 3"), ("reception", "NazdyNate -Cell Reception 1"), ("mic", "NazdyNate -Cell Microphone 2")):
    bb(f"em/{name}", "bb_em", file, cut=(0.5, 8.0))
for name, file, cut in (("crackle", "Big Crackle", (0.2, 6.2)), ("fuzz", "Classic Record Fuzz", (2.0, 14.0)), ("clean", "Good Clean Noise", (1.0, 13.0)),
                        ("needle_drop", "Needle Drop", (0.0, 6.0)), ("dirty", "Dirty Intro", (0.0, 8.0)), ("breaker", "Needle Breaker", (0.0, 6.0)),
                        ("clean_me", "I Should Clean My Records More Often", (0.0, 8.0)), ("erosion", "Noise Erosion", (0.0, 8.0)),
                        ("skip", "Record Skipping 1", (0.0, 8.0))):
    bb(f"static/{name}", "bb_record", file, cut=cut)
for name, file in (("roll_1", "Chair Roll 1"), ("roll_2", "Chair Roll 2"), ("roll_3", "Chair Roll 3"), ("thunder_1", "Fake Thunder 1"), ("thunder_2", "Fake Thunder 2"),
                   ("woom_1", "Woom 1"), ("woom_3", "Woom 3"), ("woom_4", "Woom 4"), ("woom_6", "Woom 6"), ("multi_2", "Multi Woom 2"), ("tap_1", "Tapping 1"),
                   ("tap_2", "Tapping 2")):
    bb(f"mat/{name}", "bb_chairmat", file)
for number in range(1, 12):
    rd(f"machine/loop_{number}", "rd_loops", f"machine_{number:02d}")
rd("machine/pump_1", "rd_loops", "pump_01")
rd("machine/pump_2", "rd_loops", "pump_02")
rd("machine/rolling", "rd_loops", "rolling")
rd("machine/saw", "rd_loops", "saw")
for number in (1, 2, 3):
    rd(f"machine/alarm_{number}", "rd_loops", f"alarm_0{number}")
    rd(f"machine/thing_{number}", "rd_100", f"machine_0{number}")
for number in range(1, 11):
    rd(f"bang/shot_{number}", "rd_bang", f"bang_{number:02d}")
rd("bang/explosion", "rd_100", "explosion")
esc("wind/winter_a", "3-117504-A-16")
esc("wind/winter_b", "3-117504-B-16")
esc("wind/roaring", "5-117773-A-16")
esc("wind/gusts", "5-179496-A-16")

# --- Bells and sirens ------------------------------------------------------------------------------------------
for number in (1, 2, 3):
    rd(f"bell/small_{number}", "rd_100", f"bell_0{number}")
for number in (2, 5, 8, 9, 10):
    src(f"bell/siren_{number}", "vcsl", f"Aerophones/Free Aerophones/Siren/Main_SirenWhistle-{number:03d}.wav")
for number in (1, 2, 3, 4, 5):
    vs(f"bell/hand_siren_{number}", f"Miscellania Raw/Misc 1/siren{number}")
for name in ("chimes_C3_f_rr1", "chimes_D3_ff_rr1", "chimes_E3_ff_rr2", "chimes_F#3_fff_rr1"):
    src(f"bell/tubular_{name.split('_')[1].replace('#', 's').lower()}", "vcsl", f"Idiophones/Struck Idiophones/Tubular Bells 1/{name}.wav", stereo=True)
for number, glass in ((1, "glass1_D#4"), (2, "glass2_F#4"), (3, "glass3_A#4")):
    src(f"bell/wine_{number}", "vcsl", f"Idiophones/Friction Idiophones/Wine Glasses/Sustains/Slow/{glass}_Slow_1_Main.wav", stereo=True)

esc("bell/alarm_clock", "2-102435-A-37")     # an old alarm clock ringing: hammer between two bells
esc("bell/windup", "3-139958-A-37")
esc("bell/civil_siren", "1-54084-A-42")
esc("bell/siren_low", "5-117118-A-42")
esc("crowd/claps_far", "1-115921-A-22")      # a small audience, far away
esc("crowd/claps_polite", "3-130330-A-22")
esc("crowd/claps_medium", "1-115920-A-22")
esc("cough/distant", "2-98676-A-24")
esc("thunder/deep_b", "5-156999-B-19")
esc("thunder/deep_c", "5-156999-C-19")
esc("thunder/deep_d", "5-156999-D-19")
esc("thunder/far", "4-161519-A-19")

# --- The orchestra: percussion ---------------------------------------------------------------------------------
# (Mono: the music puts each instrument in its place and a hall around it.)
for velocity in range(1, 8):
    vs(f"drum/bass_{velocity}", f"Percussion/BDrumNewhit_v{velocity}_rr1_Sum")
vs("drum/bass_7b", "Percussion/BDrumNewhit_v7_rr2_Sum")
vs("drum/bass_5b", "Percussion/BDrumNewhit_v5_rr2_Sum")
for number in (1, 2, 3, 4):
    vs(f"drum/rub_{number}", f"Percussion/bassdrum_rub{number}_v1")
for name in ("bdrum_fff_1", "bdrum_fff_2", "bdrum_ff_1", "bdrum_f_1", "bdrum_mp_1", "bdrum_pp_1", "bdrum_ppp_1", "bdrum_muted_fff_1", "bdrum_muted_fff_2",
             "bdrum_muted_ff_1", "bdrum_muted_mf_1", "bdrum_muted_mp_1", "bdrum_muted_pp_1", "bdrum_muted_pp_2", "bdrum_muted_ppp_1", "bdrum_roll1",
             "bdrum_roll_long1", "bdrum_roll_quieter", "bdrum_roll-quietest", "bdrum_roll_short_1", "bdrum3_fff_1", "bdrum_special_sidehit"):
    vs(f"drum/{name.replace('bdrum_', 'old_').replace('bdrum3_', 'old3_').replace('-', '_')}", f"VSCO 1 Percussion/drums/bass/{name}")
for name in ("EthnicLargeMallet_hit_ff_1", "EthnicLargeMallet_hit_ff_2", "EthnicLargeMallet_hit_f_1", "EthnicLargeMallet_hit_mf_1", "EthnicLargeMallet_hit_pp_1"):
    vs(f"drum/giant_{name.split('_hit_')[1]}", f"VSCO 1 Percussion/drums/other/ethnic/giant/mallet/{name}")
for name in ("EthnicLargeHand_hit_ff_1", "EthnicLargeHand_hit_f_1", "EthnicLargeHand_hit_mp_1", "EthnicLargeHand_hit_pp_1", "EthnicLargeHand_brush_1"):
    vs(f"drum/hand_{name.split('Hand_')[1]}", f"VSCO 1 Percussion/drums/other/ethnic/giant/hand/{name}")
for number in (1, 2, 3, 4, 5):
    for velocity in (1, 3):
        vs(f"drum/timp{number}_v{velocity}", f"Percussion/Timpani/Timpani{number}_Hit_v{velocity}_rr1_Sum")
    vs(f"drum/timp{number}_roll", f"Percussion/Timpani/Rolls/Timpani{number}_Roll_v{'4' if number == 5 else '5'}_rr1_Sum")
    vs(f"drum/timp{number}_roll_soft", f"Percussion/Timpani/Rolls/Timpani{number}_Roll_v3_rr1_Sum")
for name in ("snare1_nosnare_fff_1", "snare1_nosnare_f_2", "snare1_nosnare_mp_1", "snare1_click", "snare1_click2", "snare1_rimshot_fff_1"):
    vs(f"drum/{name}", f"VSCO 1 Percussion/drums/snare/drum1/{name}")
for name in ("tenor_fff_1", "tenor_fff_2", "tenor_ff_1", "tenor_mf_1", "tenor_pp_1"):
    vs(f"drum/{name}", f"VSCO 1 Percussion/drums/tenor/tenor_lower/{name}")
for name in ("gongHit_p", "gongHit_mf", "gongHit_f", "gongHit_fff", "gongscrape_mf", "gongscrape_pp"):
    vs(f"gong/{name.replace('gongHit_', 'hit_').replace('gongscrape_', 'scrape_')}", f"Percussion/{name}")
for name in ("gong_roll_long_f", "gong_roll_long_ff", "gong_roll_medium_f", "gong_scrape_1", "gong_scrape_2", "gong_scrape_3", "gong_smack_1", "gong_smack_low_1",
             "gong_hit_pppp", "gong_hit_pp", "gong_hit_ff_hard"):
    vs(f"gong/old_{name.replace('gong_', '')}", f"VSCO 1 Percussion/varMetal/Gong/{name}")
for number in (1, 2, 3, 4):
    vs(f"cymbal/bow_{number}", f"Percussion/susCymb1-bow-{number}")
for name in ("susCymb1-cresc-Long_v1", "susCymb1-cresc-Median_v1", "susCymb1-cresc-Short_v1", "susCymb1-scrape1_v1", "susCymb1-scrape2_v1", "susCymb1-hit_fff_rr1",
             "susCymb1-hit_pp_rr1", "cymbal-crash1_ff_rr1"):
    vs(f"cymbal/{name.replace('susCymb1-', '').replace('_v1', '').replace('-', '_').lower()}", f"Percussion/{name}")
for name in ("susp_FX_scrape_1", "susp_FX_scrape_2", "susp_FX_scrape_3", "susp_FX_scrape_continuous", "susp_FX_scrape_rapid", "susp_hit_softmall_roll2_cresc",
             "susp_hit_softmall_roll4_fff_long", "susp_hit_softmall_roll5_long_p", "susp_hit_woodmall_roll_fx"):
    vs(f"cymbal/old_{name.replace('susp_', '').replace('FX_', '').replace('hit_', '')}", f"VSCO 1 Percussion/varMetal/Cymbals/susp/{name}")
for name in ("flexatone1", "flexatone_long", "flexatone_extralong", "bell_tree_metalscrape1", "bell_tree_scrape1", "cabasa_roll1"):
    vs(f"perc/{name}", f"VSCO 1 Percussion/varMetal/various/{name}")
for name in ("Ratchet1-Crank_v1_rr1_Sum", "Ratchet1-Slow_v1_rr1_Sum", "Ratchet1-Fast_v1_rr1_Sum", "Guiro-Slow_v1_Sum", "Guiro-Fast_v1_Sum", "vibraring_v1_rr1"):
    vs(f"perc/{name.split('_v1')[0].replace('-', '_').lower()}", f"Percussion/{name}")
for name in ("alien1", "alien3_1", "alien5", "cymb_gong", "cymb_gong2", "cymbgong_weird", "ambience1", "bubbles", "bubbles2", "zap1", "zap3", "zap4", "zap8",
             "zap11", "zap12", "vibraring3", "timpsnare_tenor_fff", "timp_snare"):
    vs(f"odd/{name}", f"Miscellania Raw/Misc 1/{name}")

# --- The orchestra: strings, brass, the organ ------------------------------------------------------------------
STRINGS = {
    "cello": ("Strings/Cello Section", {"trem": ("trem/trem_{note}_v{v}_1", "E1 G1 B1 C1 D2 F2 A2 C3 E3 G3 B3 D4".split(), (1, 2)),
                                        "sus": ("susvib/susvib_{note}_v{v}_1", "C1 E1 G1 B1 D2 F2 A2 C3 E3 G3".split(), (1, 3)),
                                        "spic": ("spic/spic_{note}_v{v}_RR1", "C1 E1 G1 B1 D2 F2 A2 C3".split(), (2,))}),
    "viola": ("Strings/Viola Section", {"trem": ("trem/Violas_trem_{note}_v{v}_rr1", "C2 E2 G2 B2 D3 F3 A3 C4 E4 G4 B4 D5".split(), (1, 2))}),
    "violin": ("Strings/Violin Section", {"trem": ("Trem/VlnEns_Trem_{note}_v{v}", "G2 B2 D3 A3 C4 E4 G4 B4 D5".split(), (1, 2)),
                                          "sus": ("susVib/VlnEns_susVib_{note}_v{v}", "G2 D3 A3 E4 B4 D5".split(), (1,))}),
    "bass": ("Strings/Solo Contrabass", {"sus": ("SusNV/BKCtbss_SusNV_{note}_v{v}_rr1", "E0 G0 A#0 C1 D1 E1 F#1 G#1 A1 C#2".split(), (1, 3)),
                                         "trem": ("Trem/BKCtbss_Trem_{note}_v{v}_rr1", "E0 G0 C1 E1 G#1".split(), (1, 2)),
                                         "spic": ("Spic/BKCtbss_Spic_{note}_v{v}_rr1", "E0 G0 A#0 C1 E1".split(), (3,))}),
}
NOT_RECORDED = {("cello", "trem", "B1", 2), ("cello", "trem", "C1", 1)}
for instrument, (folder, articulations) in STRINGS.items():
    for articulation, (pattern, notes, velocities) in articulations.items():
        for note in notes:
            for velocity in velocities:
                if (instrument, articulation, note, velocity) in NOT_RECORDED:
                    continue
                vs(f"{instrument}/{articulation}_{note.replace('#', 's').lower()}_v{velocity}", f"{folder}/{pattern.format(note=note, v=velocity)}",
                   cut=(0.0, 8.0) if articulation in ("trem", "sus") else None)
for note, velocity in (("A#0", 2), ("D#1", 2), ("F1", 2), ("A#1", 3), ("D2", 2), ("F2", 2)):
    vs(f"tuba/sus_{note.replace('#', 's').lower()}", f"Brass/Tuba/sus/Tuba3_sus_{note}_v{velocity}_rr1_Mid", cut=(0.0, 7.0))
for note, velocity in (("A#0", 2), ("C#1", 2), ("D#1", 3), ("F1", 3), ("A#1", 3), ("D2", 3), ("F2", 3), ("C3", 3)):
    vs(f"trombone/sus_{note.replace('#', 's').lower()}", f"Brass/Tenor Trombone/sus/tenortbn_sus_{note}_v{velocity}_1", cut=(0.0, 7.0))
for note, velocity in (("A0", 1), ("C1", 3), ("D#1", 3), ("G1", 3), ("A#1", 3), ("D2", 4), ("F2", 3), ("C3", 4)):
    vs(f"horn/sus_{note.replace('#', 's').lower()}", f"Brass/F Horn/sus/MOHorn_sus_{note}_v{velocity}_1", cut=(0.0, 7.0))
for number in ("01", "07", "13"):
    vs(f"organ/pedal_{number}", f"Keys/Organ/Loud/Rode_Pedal_{number}", cut=(0.0, 10.0))

