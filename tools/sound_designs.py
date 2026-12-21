"""The sounds of the mod (stage 10): what each one is made of.

Every sound is a function `(rng, variant) -> samples` and a line of the catalog (`SOUNDS`) that says how loud it is, how
far it carries and what its subtitle is. Since 0.4.4 a sound is built of recordings of real things (tools/sound_sources,
all in the public domain): a door is a door somebody recorded, made heavier — a few semitones down, the way a tape
slows — and put where it belongs; a growl is a throat. The first version synthesized everything and the owner's
playtest heard it at once («мультяшно», «битно»). What is still drawn from noise here is only what is noise in life.

tools/gen_sounds.py renders the catalog into `assets/polnoch/sounds/**.ogg`, `sounds.json` and the catalog the game
reads; the music, the accents and the hum of the building are in tools/sound_music.py, the lines of the script and what
the enemies' throats do in tools/voice_lines.py.

The rule of the building (ClientAtmosphere): a sound that tells the player something — a step, a door, glass — is never
used as decoration, and a sound of the same kind always means the same thing. The sounds stay dry: the client puts each
one in the room it sounds in (ClientAcoustics); a recording that came with a room of its own keeps a short tail of it.
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Callable

import numpy as np

import soundlib as sl
from soundlib import samples

Maker = Callable[[np.random.Generator, int], np.ndarray]


@dataclass(frozen=True)
class Sound:
    """
    A sound event of the mod.

    name      the event without its namespace: "door.open" is polnoch:door.open, its files sounds/door/open_<n>.ogg
    make      draws variant n; None for an event that only plays the files of another (`files`)
    kind      how loud its files are made (soundlib.LOUDNESS)
    variants  how many files it has (the game picks one at random)
    volume    how loud the game plays it (the `volume` of sounds.json)
    reach     how far it is heard, blocks (the `attenuation_distance` of sounds.json and the range of the event on the
              server); 0 — it is not in the world (music, accents, the interface)
    ru, en    its subtitle (the game's own subtitles); None — no subtitle
    files     another event whose files this one plays (footsteps of one floor at three gaits)
    stream    long files are streamed, not loaded whole
    pitch     the pitch the game plays it at (the `pitch` of sounds.json)
    """

    name: str
    make: Maker | None
    kind: str = "mid"
    variants: int = 1
    volume: float = 1.0
    reach: float = 16.0
    ru: str | None = None
    en: str | None = None
    files: str | None = None
    stream: bool = False
    pitch: float = 1.0


SOUNDS: list[Sound] = []


def add(name: str, make: Maker | None, kind: str = "mid", variants: int = 1, volume: float = 1.0, reach: float = 16.0,
        ru: str | None = None, en: str | None = None, **more) -> None:
    SOUNDS.append(Sound(name, make, kind, variants, volume, reach, ru, en, **more))


# --- Common parts ----------------------------------------------------------------------------------------------

def S(name: str, pitch: float = 0.0, gain: float = 0.0, start: float = 0.0, length: float | None = None, tail: float = 0.03) -> np.ndarray:
    """
    A recording: `pitch` semitones up (a tape: lower is slower), `gain` dB louder, from `start` seconds into it, and
    `length` seconds long as it comes out (so a slowed recording gives up less of itself).
    """
    x = sl.source(name)
    speed = 2.0 ** (pitch / 12.0)
    if start > 0 or length is not None:
        first = samples(start) if start > 0 else 0
        x = x[first:first + samples(length * speed) if length is not None else None]
        x = sl.fade(x, 0.003 if start > 0 else 0.0, min(tail * speed, len(x) / sl.SR * 0.4))
    x = sl.repitch(x, pitch)
    return x * sl.db(gain) if gain else x


def E(name: str, index: int, pitch: float = 0.0, gain: float = 0.0, length: float | None = None, **how) -> np.ndarray:
    """The `index`-th event of a recording of many (a step of someone walking, a drop, a knock), cut out of it."""
    x = sl.repitch(sl.event(sl.source(name), index, length * 2.0 ** (pitch / 12.0) if length is not None else None, **how), pitch)
    return x * sl.db(gain) if gain else x


def of(variant: int, *choices):
    return choices[variant % len(choices)]


def amp(x: np.ndarray, decibels: float) -> np.ndarray:
    """Louder or quieter by so many decibels."""
    return x * sl.db(decibels)


def peak(x: np.ndarray, decibels: float = -1.0) -> np.ndarray:
    """Brought to a peak of `decibels` dBFS: a part of a mix after it has been cut or filtered (the recordings come at −1)."""
    top = float(np.max(np.abs(x)))
    return x * (sl.db(decibels) / top) if top > 0 else x


def room(x: np.ndarray, rng: np.random.Generator, size: float = 0.35, wet: float = 0.12) -> np.ndarray:
    """A touch of a tiled room on a dry sound, so that it does not sound glued to the ear."""
    return sl.reverb(x, 0.25 + size, wet, rng, bright=0.55, size=size)


def hall(x: np.ndarray, rng: np.random.Generator, seconds: float = 1.6, wet: float = 0.3) -> np.ndarray:
    """The corridor answers: for what is loud enough to wake it."""
    return sl.reverb(x, seconds, wet, rng, bright=0.4, predelay=0.02, size=1.6)


def dark(x: np.ndarray, cutoff: float = 4500.0) -> np.ndarray:
    """The top taken off, gently."""
    return sl.lowpass(x, cutoff, 1)


def weight(pitch: float = -4.0, gain: float = -6.0, hard: bool = False) -> np.ndarray:
    """The low body under a blow: a muted bass drum, struck once."""
    return dark(S("drum/old_muted_fff_1" if hard else "drum/old_muted_mf_1", pitch, gain, length=0.7), 220.0)


def burst(name: str, rng: np.random.Generator, seconds: float, start_max: float, pitch: float = 0.0, gain: float = 0.0) -> np.ndarray:
    """A stretch of a long recording, from wherever the generator points: no two variants start at the same place."""
    return S(name, pitch, gain, start=float(rng.uniform(0.0, start_max)), length=seconds, tail=min(0.08, seconds * 0.3))


# --- Footsteps (the player's, by what is under the feet) --------------------------------------------------------

STEPS = {"rise": 12.0, "floor": -10.0, "gap": 0.3}


def hall_step(variant: int, pitch: float = -1.0, length: float = 0.42) -> np.ndarray:
    """A hard heel in a long corridor: somebody really walked there."""
    return E("step/hall_e", variant, pitch, length=length, **STEPS)


def step_plain(rng, variant):
    """A shoe on tile or concrete: the heel, then the sole, and the corridor after it."""
    return dark(hall_step(variant), 7000.0)


def step_carpet(rng, variant):
    """A shoe on carpet: a soft press, no click."""
    step = E("step/carpet", variant + 1, -2.0, length=0.3, rise=8.0, floor=-16.0, gap=0.25)
    return sl.mix(sl.lowpass(step, 1800.0), S(of(variant, "cloth/move_2", "cloth/move_3"), -3.0, -14.0, length=0.25))


def step_linoleum(rng, variant):
    """A shoe on linoleum (stage 23): the heel goes dull in the soft sheet, the sole squeaks a little; no ring."""
    heel = sl.lowpass(hall_step(variant, -2.0, 0.34), 2200.0) * sl.db(-2.0)
    squeak = sl.bandpass(S(f"mat/roll_{variant % 3 + 1}", 4.0, -16.0, start=of(variant, 0.35, 0.8, 0.55, 1.1, 0.65), length=0.1, tail=0.05),
                         900.0, 3600.0)
    return sl.mix(heel, (squeak, 0.02))


def step_tile(rng, variant):
    """A shoe on floor tile (stage 23): a hard heel and the short click of a tile that rings under it."""
    heel = sl.highpass(hall_step(variant, 0.5, 0.4), 220.0)
    click = sl.highpass(S(f"stone/item_{variant % 3 + 1}", of(variant, 5.0, 4.0, 6.0, 4.5, 5.5), -15.0, length=0.1, tail=0.05), 1500.0)
    return sl.mix(heel, (click, 0.004))


def step_metal(rng, variant):
    """A shoe on a grate or a steel plate: the heel, the plate ringing under it, the grate rattling in its frame."""
    heel = sl.lowpass(hall_step(variant, -3.0, 0.3), 3000.0)
    plate = S(f"metal/plate_light_{variant % 5}", of(variant, -3.0, -4.0, -2.0, -5.0, -3.5), -3.0, length=0.4, tail=0.15)
    rattle = sl.highpass(S(f"metal/nails_{variant % 2 + 1}", 1.0, -12.0, start=of(variant, 0.62, 1.0, 1.22, 0.9, 1.4), length=0.16, tail=0.08), 1200.0)
    return sl.mix(heel * sl.db(-4.0), (plate, 0.004), (rattle, 0.02))


def step_glass(rng, variant):
    """A shoe on a glass floor: a hard knock with a high ring in it."""
    return sl.mix(sl.highpass(hall_step(variant, 1.0, 0.3), 380.0), (S(f"glass/light_{variant % 5}", -2.0, -5.0, length=0.3), 0.004))


def step_water(rng, variant):
    """A shoe in a puddle: a slap and the water after it."""
    if variant % 2 == 0:
        return S(f"step/puddle_{variant // 2 % 3 + 1}", -2.0)
    return E("step/wet", variant, -2.0, length=0.4, rise=8.0, floor=-14.0, gap=0.2)


def step_shards(rng, variant):
    """A shoe on broken glass: it crunches — the loudest floor there is."""
    crunch = S(f"glass/bfh_fall_{variant % 4 + 1}", -1.0, -3.0, start=0.02 + 0.05 * (variant % 3), length=0.32)
    return sl.mix(sl.lowpass(hall_step(variant, -2.0, 0.25), 2500.0) * sl.db(-6.0), crunch, (S(f"glass/medium_{variant % 5}", 0.0, -8.0, length=0.2), 0.03))


STEP_RU = {"plain": "Шаги", "carpet": "Шаги по ковру", "linoleum": "Шаги по линолеуму", "tile": "Шаги по плитке", "metal": "Шаги по железу",
           "glass": "Шаги по стеклу", "water": "Шаги по воде", "shards": "Хруст битого стекла"}
STEP_EN = {"plain": "Footsteps", "carpet": "Footsteps on carpet", "linoleum": "Footsteps on linoleum", "tile": "Footsteps on tile",
           "metal": "Footsteps on metal", "glass": "Footsteps on glass", "water": "Footsteps in water", "shards": "Broken glass crunches"}
# How loud a floor is beside concrete, as the noise of the round has it (balance stealth.floors: carpet ×0.5, linoleum ×0.75,
# tile ×1.25, metal ×1.5, glass ×1.3, water ×1.5).
STEP_GAIN = {"plain": 1.0, "carpet": 0.6, "linoleum": 0.8, "tile": 1.12, "metal": 1.25, "glass": 1.15, "water": 1.2, "shards": 1.4}
# The three gaits: how loud the game plays the step and how far it carries (the noise of the round: 2, 6 and 14 blocks).
GAITS = {"sneak": (0.22, 5.0), "walk": (0.6, 10.0), "run": (1.0, 16.0)}

for _surface, _maker in (("plain", step_plain), ("carpet", step_carpet), ("linoleum", step_linoleum), ("tile", step_tile),
                         ("metal", step_metal), ("glass", step_glass), ("water", step_water), ("shards", step_shards)):
    add(f"step.{_surface}", _maker, "soft", variants=5, volume=min(1.0, STEP_GAIN[_surface]), reach=16.0, ru=STEP_RU[_surface],
        en=STEP_EN[_surface])
    for _gait, (_volume, _reach) in GAITS.items():
        add(f"step.{_surface}.{_gait}", None, "soft", volume=min(1.0, _volume * STEP_GAIN[_surface]), reach=_reach * min(1.5, STEP_GAIN[_surface]),
            ru=STEP_RU[_surface], en=STEP_EN[_surface], files=f"step.{_surface}")


# --- The body ---------------------------------------------------------------------------------------------------

def body_land(rng, variant):
    """Both feet down after a jump or a vault."""
    return sl.mix(S(f"man/hurt_{(4, 5, 1)[variant % 3]}", -4.0, -8.0), sl.lowpass(hall_step(variant + 2, -4.0, 0.3), 1500.0) * sl.db(-3.0), weight(-2.0, -8.0))


def body_vault(rng, variant):
    """Over an obstacle: hands slap it, clothes swish."""
    return sl.mix(sl.lowpass(S(f"body/slap_{variant % 3 + 1}", -2.0, -4.0, length=0.25), 2200.0), (S(f"cloth/move_{variant % 4 + 1}", -2.0), 0.06),
                  (sl.lowpass(hall_step(variant, -3.0, 0.25), 1800.0) * sl.db(-10.0), 0.42))


def body_slide(rng, variant):
    """A slide on the floor: cloth and shoes scraping to a stop."""
    cloth = sl.stretch(S(f"cloth/move_{variant % 4 + 1}", -5.0), 1.6, rng, 0.05)
    scrape = sl.lowpass(S(of(variant, "scrape/brick_1", "scrape/brick_2", "can/drag"), -6.0, -8.0, length=0.8), 2600.0)
    n = max(len(cloth), len(scrape))
    return sl.mix(cloth, scrape) * sl.env_points(n, [(0, 0.4), (0.08, 1), (n / sl.SR * 0.6, 0.6), (n / sl.SR, 0)])


def body_down(rng, variant):
    """A body hits the floor: knees, then everything else."""
    return sl.mix(S(f"body/soft_{variant % 5}", -4.0, -3.0), (S("body/thump", -2.0 - variant, 0.0, length=0.9), 0.17), (S("cloth/drop", -3.0, -6.0), 0.2),
                  (weight(-5.0, -4.0, hard=True), 0.18))


def body_revive(rng, variant):
    """Hauled back up: a sharp breath in, hands on cloth."""
    gasp = of(variant, S("breath/frightened", -1.0, start=2.57, length=0.95, tail=0.15), S("breath/scared_a", -2.0, start=1.15, length=0.9, tail=0.15))
    return sl.mix(gasp, (S("cloth/belt_1", -2.0, -8.0), 0.1), (S(f"cloth/move_{variant + 1}", -2.0, -6.0), 0.5))


def breath_gasp(rng, variant):
    """Out of breath in a hiding spot: a gasp anyone near can hear."""
    name, start, length, pitch = of(variant, ("breath/frightened", 2.48, 0.95, -1.0), ("breath/scared_a", 1.1, 0.95, -1.5), ("breath/scared_b", 0.81, 0.85, -2.0))
    return sl.fade(S(name, pitch, start=start, length=length, tail=0.1), 0.03, 0.0)


def breath_hold(rng, variant):
    """The quick breath in before holding it."""
    return S(*of(variant, ("breath/heavy_a", -1.0), ("breath/heavy_b", -1.0)), start=of(variant, 1.72, 1.33), length=of(variant, 0.36, 0.3), tail=0.05)


def breath_out(rng, variant):
    """Letting the held breath go, quietly."""
    out = S(*of(variant, ("breath/heavy_a", -1.0), ("breath/heavy_b", -1.0)), start=of(variant, 2.06, 2.55), length=of(variant, 1.0, 0.62), tail=0.25)
    return dark(sl.fade(out, 0.04, 0.0), 5000.0)


def heart_beat(rng, variant):
    """One beat of the heart: lub-dub. A drum skin under a hand, with everything above the chest taken away."""
    lub = sl.lowpass(S("drum/old_muted_pp_1", -6.0 - variant, length=0.35), 140.0, 3)
    dub = sl.lowpass(S("drum/old_muted_ppp_1", -3.0 - variant, -5.0, length=0.3), 170.0, 3)
    return sl.mix(lub, (dub, 0.27 + 0.01 * variant))


add("body.land", body_land, "soft", 3, 1.0, 12.0, "Приземление", "Someone lands")
add("body.vault", body_vault, "soft", 3, 0.9, 10.0, "Перелезание", "Someone climbs over")
add("body.slide", body_slide, "mid", 3, 0.9, 14.0, "Подкат", "Someone slides")
add("body.down", body_down, "mid", 2, 1.0, 16.0, "Тело падает", "A body hits the floor")
add("body.revive", body_revive, "soft", 2, 1.0, 10.0, "Кого-то поднимают", "Someone is helped up")
add("breath.gasp", breath_gasp, "soft", 3, 1.0, 8.0, "Судорожный вдох", "A gasp for air")
add("breath.hold", breath_hold, "soft", 2, 0.7, 0.0, "Вдох", "A breath in")
add("breath.out", breath_out, "soft", 2, 0.6, 0.0, "Выдох", "A breath out")
add("heart.beat", heart_beat, "mid", 3, 1.0, 0.0, "Сердце стучит", "A heartbeat")


# --- Doors of the Institute -------------------------------------------------------------------------------------

def creak(variant: int, pitch: float = -3.0, length: float = 0.6, gain: float = 0.0) -> np.ndarray:
    """A hinge that has not been oiled since the Institute was shut: a real door, slowed."""
    name, start = of(variant, ("creak/hinge_b", 0.9), ("creak/hinge_d", 0.6), ("creak/door", 1.2), ("creak/hinge_a", 1.1), ("creak/slow", 1.0), ("creak/hinge_f", 2.0))
    return sl.fade(S(name, pitch, gain, start=start, length=length, tail=length * 0.35), 0.02, 0.0)


def door_open(rng, variant):
    """Opened by hand, slowly: the latch, then the hinges."""
    opened = S(of(variant, "door/open_1", "door/open_2", "door/rd_open"), -3.0)
    return sl.mix(opened, (creak(variant, -3.0, 0.5, -9.0), 0.25))


def door_close(rng, variant):
    """Closed by hand: the door meets the frame, the latch."""
    return sl.mix(S(of(variant, "door/close_2", "door/close_4", "door/close_1"), -3.0), (weight(-3.0, -12.0), 0.25 if variant == 2 else 0.05))


def door_ajar(rng, variant):
    """A door left ajar moves a little."""
    return dark(creak(variant + 3, of(variant, -4.0, -2.0, -5.0), of(variant, 0.9, 0.7, 1.1)), 6000.0)


def door_slam(rng, variant):
    """Thrown open or slammed: the whole corridor hears it."""
    slam = sl.mix(S(of(variant, "door/close_3", "door/slam_3", "door/slam_5"), -4.0), S(f"wood/slam_{variant % 4 + 1}", -5.0, -3.0), weight(-4.0, -2.0, hard=True),
                  (S("door/latch", -5.0, -10.0), 0.12))
    return hall(slam, rng, 1.5, 0.28)


def door_locked(rng, variant):
    """A locked door: the handle goes down and nothing gives."""
    return sl.mix(S(f"metal/lock_{variant % 3 + 1}", -3.0), (S("door/latch", -4.0, -6.0), 0.16), (S("body/thunk", -2.0, -8.0), 0.2), (S("door/click", -3.0, -8.0), 0.42))


def door_board_creak(rng, variant):
    """Boards straining as they are pulled at."""
    strain = S(of(variant, "creak/cabinet_a", "creak/cabinet_d", "creak/screws"), -4.0, start=of(variant, 0.2, 1.5, 0.0), length=of(variant, 0.9, 0.9, 0.55), tail=0.2)
    return sl.mix(strain, (S(f"wood/crack_{variant % 4 + 1}", -3.0, -4.0), 0.3), (S(f"wood/crack_{(variant + 2) % 4 + 1}", -5.0, -6.0), 0.62))


def planks(variant: int) -> np.ndarray:
    """Wood cracking and splinters flying."""
    return sl.mix(S(f"wood/break_{variant % 2 + 1}", -3.0), (S(f"wood/bfh_break_{variant % 4 + 1}", -4.0, -3.0), 0.05), (S(f"wood/fall_{variant % 6 + 1}", -3.0, -6.0), 0.3))


def door_unboard(rng, variant):
    """The boards come off a boarded door: nails squeal, planks crack and drop."""
    squeal = S("creak/screws", -2.0, -6.0, start=of(variant, 0.0, 3.58), length=of(variant, 0.45, 0.3), tail=0.1)
    return hall(sl.mix(squeal, (planks(variant), 0.3), (S(f"wood/fall_{variant + 3}", -4.0, -4.0), 0.75)), rng, 1.0, 0.18)


def door_bash(rng, variant):
    """An enemy throws its weight at a door."""
    blow = E(of(variant, "knock/bang", "knock/hunter", "knock/large"), variant, -4.0, length=0.5, rise=8.0, floor=-12.0, gap=0.15)
    return hall(sl.mix(blow, weight(-5.0, 0.0, hard=True), (S(f"wood/heavy_{variant % 5}", -6.0, -4.0), 0.0), (S(f"metal/lock_{variant % 3 + 1}", -4.0, -12.0), 0.08)),
                rng, 1.3, 0.22)


def door_break(rng, variant):
    """An enemy breaks the boards of a door apart."""
    return hall(sl.mix(weight(-5.0, 0.0, hard=True), S(f"wood/slam_{variant + 2}", -6.0), (planks(variant + 1), 0.04), (S(f"wood/fall_{variant + 1}", -5.0, -3.0), 0.5)),
                rng, 1.3, 0.22)


def door_keycard(rng, variant):
    """A card reader lets a door go: a relay, a buzz in the magnet, the bolt."""
    buzz = sl.bandpass(S("em/monitor_3", 0.0, -8.0, start=1.0, length=0.32, tail=0.05), 180.0, 3200.0)
    return sl.mix(S("hand/switch_4", -3.0, -4.0), (buzz, 0.08), (S("metal/lock_open", -4.0), 0.36))


def gate(rng: np.random.Generator, closing: bool) -> np.ndarray:
    """A heavy steel gate on rollers: it rumbles, the chain drags, and it stops with a clang."""
    seconds = 2.3
    rumble = sl.lowpass(S("machine/rolling", -9.0, start=0.2, length=seconds, tail=0.25), 900.0)
    chain = S("metal/chain_grind_loop", -5.0, -8.0, start=1.0 if closing else 3.2, length=seconds, tail=0.3)
    moving = sl.mix(rumble, chain)
    moving = moving * sl.env_points(len(moving), [(0, 0), (0.25, 1), (seconds - 0.2, 1), (seconds, 0.3)])
    start = sl.mix(S("metal/heavy_1", -7.0, -4.0), S("metal/chain_1", -4.0, -8.0))
    if closing:
        stop = sl.mix(S("metal/slam", -8.0), S("metal/anvil_3", -12.0, -4.0, length=1.4), weight(-5.0, 2.0, hard=True))
    else:
        stop = sl.mix(S("metal/heavy_3", -8.0, -3.0), weight(-4.0, -6.0))
    return hall(sl.mix(start, (moving, 0.1), (stop, seconds)), rng, 2.0, 0.3)


add("door.open", door_open, "mid", 3, 0.9, 10.0, "Дверь открывается", "A door opens")
add("door.close", door_close, "mid", 3, 0.9, 10.0, "Дверь закрывается", "A door closes")
add("door.ajar", door_ajar, "soft", 3, 0.9, 8.0, "Дверь скрипит", "A door creaks")
add("door.slam", door_slam, "loud", 3, 1.0, 24.0, "Дверь хлопает", "A door slams")
add("door.locked", door_locked, "mid", 3, 0.8, 8.0, "Заперто", "A locked door rattles")
add("door.board_creak", door_board_creak, "mid", 3, 0.8, 10.0, "Доски трещат", "Boards creak")
add("door.unboard", door_unboard, "loud", 2, 0.9, 20.0, "Доски отлетают", "Boards come off")
add("door.bash", door_bash, "loud", 3, 1.0, 24.0, "Удар в дверь", "Something hits a door")
add("door.break", door_break, "loud", 2, 1.0, 24.0, "Дверь выламывают", "A door is broken down")
add("door.keycard", door_keycard, "mid", 1, 0.9, 10.0, "Картридер щёлкает", "A card reader clicks")
add("gate.open", lambda rng, variant: gate(rng, False), "loud", 1, 1.0, 32.0, "Ворота открываются", "A gate opens")
add("gate.close", lambda rng, variant: gate(rng, True), "loud", 1, 1.0, 32.0, "Ворота закрываются", "A gate closes")


# --- Hiding spots -----------------------------------------------------------------------------------------------

def locker_open(rng, variant):
    """A steel locker opened carefully: the catch, a thin squeal, the door wobbling."""
    squeal = S(of(variant, "metal/hinge_2", "metal/hinge_1", "metal/hinge_2"), -3.0, -8.0, start=of(variant, 0.3, 1.2, 1.1), length=0.45, tail=0.15)
    return sl.mix(S("door/latch", -5.0, -6.0), (squeal, 0.1), (dark(S(f"metal/sheet_{variant % 3 + 4}", -4.0, -6.0), 4000.0), 0.4))


def locker_close(rng, variant):
    """A locker pulled shut from inside: a soft clank."""
    return sl.mix(dark(S("metal/close", -4.0 - variant), 5000.0), (S("door/click", -4.0, -8.0), 0.2))


def locker_burst(rng, variant):
    """Burst out of a locker: the door bangs against its neighbour."""
    return hall(sl.mix(S("metal/slam", -5.0), S(f"metal/sheet_{variant * 2 + 2}", -5.0), (S(f"metal/vs_hit_{variant * 3 + 2}", -4.0, -3.0, length=1.2), 0.1), weight(-3.0, -4.0, hard=True)),
                rng, 1.2, 0.2)


def locker_rattle(rng, variant):
    """Someone tries a locker from outside."""
    parts = []
    at = 0.0
    for i in range(4):
        parts.append((S(f"metal/sheet_{(variant * 2 + i) % 6 + 1}", -5.0 + i % 2, -3.0 * (i % 2), length=0.35), at))
        parts.append((S(f"metal/lock_{(variant + i) % 3 + 1}", -5.0, -8.0), at + 0.03))
        at += float(rng.uniform(0.16, 0.24))
    return sl.mix(*parts)


def locker_smash(rng, variant):
    """«Громила» tears a locker open."""
    return hall(sl.mix(S(f"metal/bfh_hit_{variant * 2 + 1}", -6.0), S(f"metal/plate_{variant * 2}", -7.0), weight(-5.0, 2.0, hard=True), (S(f"metal/fall_{variant + 1}", -6.0, -2.0), 0.18),
                       (S(f"metal/vs_hit_{variant * 4 + 6}", -7.0, -2.0, length=1.6), 0.05)), rng, 1.4, 0.24)


def crate_open(rng, variant):
    """The lid of a wooden crate lifted."""
    return sl.mix(S(of(variant, "wood/box_open", "wood/thing_2"), -4.0), (creak(variant + 2, -1.0, 0.35, -10.0), 0.12))


def crate_close(rng, variant):
    """The lid let down."""
    return sl.mix(S(f"wood/close_{variant % 2 + 1}", -5.0), weight(-2.0, -14.0))


def crate_burst(rng, variant):
    """The lid thrown off."""
    return hall(sl.mix(S(f"wood/slam_{variant * 2 + 1}", -5.0), weight(-4.0, -3.0, hard=True), (S(f"wood/fall_{variant * 3 + 1}", -4.0, -3.0), 0.22),
                       (S(f"wood/crack_{variant + 1}", -3.0, -6.0), 0.02)), rng, 1.0, 0.18)


def cot_creak(rng, variant):
    """Under a cot: the springs and the blanket."""
    return sl.mix(dark(S(f"metal/spring_{variant % 2 + 1}", -6.0), 5000.0), (S(f"metal/coil_{variant * 3 + 2}", -7.0, -8.0), 0.12), (S(f"cloth/move_{variant + 1}", -3.0, -8.0), 0.05))


add("locker.open", locker_open, "soft", 3, 1.0, 10.0, "Шкафчик открывается", "A locker opens")
add("locker.close", locker_close, "soft", 3, 1.0, 10.0, "Шкафчик закрывается", "A locker closes")
add("locker.burst", locker_burst, "loud", 2, 1.0, 24.0, "Шкафчик распахивается", "A locker bursts open")
add("locker.rattle", locker_rattle, "mid", 2, 0.9, 12.0, "Кто-то дёргает шкафчик", "A locker is tried")
add("locker.smash", locker_smash, "loud", 2, 1.0, 28.0, "Шкафчик разворотили", "A locker is torn open")
add("crate.open", crate_open, "soft", 2, 1.0, 10.0, "Ящик открывается", "A crate opens")
add("crate.close", crate_close, "soft", 2, 1.0, 10.0, "Ящик закрывается", "A crate closes")
add("crate.burst", crate_burst, "loud", 2, 0.9, 24.0, "Крышка ящика отлетает", "A crate lid flies off")
add("cot.creak", cot_creak, "soft", 2, 0.8, 8.0, "Койка скрипит", "A cot creaks")


# --- Gear -------------------------------------------------------------------------------------------------------

def whine(seconds: float, rising: bool) -> np.ndarray:
    """The converter of the night vision device: what a pickup coil hears next to a cathode-ray tube."""
    x = sl.highpass(S("em/monitor_1", 0.0, start=1.5, length=seconds, tail=0.05), 2500.0)
    n = len(x)
    # Waking, it overshoots and settles to the thread of nv.hum; let go, it runs down.
    return x * (sl.env_points(n, [(0, 0), (seconds * 0.4, 1), (seconds, 0.12)], 1.6) if rising else np.linspace(1.0, 0.0, n) ** 1.5)


def nv_on(rng, variant):
    """«Филин» switched on: the switch, the converter waking."""
    return sl.mix(E("hand/flashlight_1", 0, -2.0, length=0.2), (peak(whine(0.7, True), -16.0), 0.05))


def nv_off(rng, variant):
    """«Филин» switched off: the switch, the converter letting go."""
    return sl.mix(E("hand/flashlight_2", 1, -2.0, length=0.2), (peak(whine(0.4, False), -18.0), 0.03))


def nv_dead(rng, variant):
    """The battery of «Филин» is dead: the picture collapses with a crackle."""
    crackle = sl.highpass(S("static/crackle", 0.0, start=1.0, length=0.6, tail=0.2), 600.0) * sl.env_exp(samples(0.6), 0.5)
    return sl.mix(peak(crackle, -3.0), peak(whine(0.5, False), -12.0), (S("hand/switch_2", -4.0, -6.0), 0.02))


def nv_low(rng, variant):
    """The battery of «Филин» runs low: two dry ticks in the ear."""
    tick = sl.highpass(S("paper/pencil_1", 2.0, length=0.08), 900.0)
    return sl.mix(tick, (tick * 0.8, 0.14))


def use_bandage(rng, variant):
    """A bandage wound round: gauze off the roll, cloth pulled tight."""
    name, start, length = of(variant, ("hand/tape_1", 0.3, 0.9), ("hand/tape_2", 0.1, 0.9), ("hand/tape_3", 2.02, 0.4))
    return sl.mix(S(name, -3.0, -4.0, start=start, length=length, tail=length * 0.25), (S(f"cloth/move_{variant % 4 + 1}", -2.0), length * 0.4))


def use_bandage_done(rng, variant):
    """The bandage is tied off."""
    return sl.mix(S("cloth/belt_1", -3.0), (S("cloth/handle_1", -2.0, -4.0), 0.4))


def use_syringe(rng, variant):
    """A syringe-stimulant: the cap, the plunger."""
    return sl.mix(S(f"hand/cap_click_{variant % 2 + 1}", -2.0), (S(f"paper/pencil_{variant % 2 + 1}", -5.0, -2.0), 0.3), (S("air/hiss_3", 2.0, -14.0), 0.34))


def use_antidote(rng, variant):
    """An antidote inhaler: the cap, a puff, a breath in."""
    return sl.mix(S(f"hand/pop_{variant % 2 + 1}", -2.0, -3.0), (S("air/hiss_3", 4.0, -6.0), 0.2), (S("breath/heavy_b", 0.0, -8.0, start=1.33, length=0.3, tail=0.08), 0.42))


def use_battery(rng, variant):
    """A fresh battery snapped into «Филин»."""
    return sl.mix(S(of(variant, "hand/plastic_4", "paper/lid_snap"), -2.0), (S("door/click", -2.0, -6.0), 0.22))


def use_battery_done(rng, variant):
    """The device takes the charge: the cover, the converter coming up."""
    return sl.mix(S("hand/cap_click_2", -3.0), (peak(whine(0.5, True), -18.0), 0.1))


def arc(rng: np.random.Generator, seconds: float, rate: float = 38.0) -> np.ndarray:
    """An electric arc: a crack repeated too fast to count, what a coil hears of it, the air burning."""
    n = samples(seconds)
    crack = sl.highpass(S("perc/slapstick_quiet1", 5.0, length=0.03), 1200.0)
    out = np.zeros(n + len(crack))
    at = 0.0
    while at < seconds:
        start = samples(at)
        out[start:start + len(crack)] += crack * float(rng.uniform(0.5, 1.0))
        at += float(rng.uniform(0.6, 1.4)) / rate
    buzz = sl.bandpass(S("em/tower_2", 0.0, start=float(rng.uniform(0.5, 3.0)), length=seconds, tail=0.03), 300.0, 9000.0)
    return sl.saturate(sl.mix(peak(out[:n], -3.0), peak(buzz, -8.0)), 2.0) * sl.env_points(n, [(0, 1), (seconds * 0.7, 0.8), (seconds, 0)])


def shocker_zap(rng, variant):
    """The shocker fires its one charge."""
    return sl.mix(S("perc/slapstick1", 2.0, -3.0), arc(rng, 0.55 + 0.1 * variant), (S("hand/switch_2", -2.0, -10.0), 0.0))


def lockpick_pin(rng, variant):
    """A pin sets."""
    return sl.highpass(S(f"hand/switch_{variant + 5}", 3.0, length=0.09), 700.0)


def lockpick_miss(rng, variant):
    """The pick slips: a scrape and a rattle."""
    return sl.mix(S(f"metal/keys_{variant + 1}", -2.0, -3.0, length=0.35), (S(f"scrape/tap_{variant % 3 + 1}", 0.0, -12.0, length=0.12), 0.05))


def lockpick_open(rng, variant):
    """The lock gives: the cylinder turns, the bolt drops."""
    return sl.mix(S("metal/key_open_1", -3.0), (S("metal/lock_open", -4.0, -3.0), 0.25))


def lockpick_break(rng, variant):
    """The pick snaps."""
    return sl.mix(S("metal/snap", -2.0), (S("metal/keys_3", -1.0, -10.0, length=0.25), 0.08))


def throw_swing(rng, variant):
    """An arm throws something."""
    return sl.mix(S(of(variant, "air/swish_1", "air/swish_3", "air/swish_6"), -3.0), (S(f"cloth/move_{variant + 2}", -2.0, -12.0, length=0.3), 0.0))


def bottle_smash(rng, variant):
    """A bottle bursts on the floor."""
    smash = S(of(variant, "glass/shatter_1", "glass/break_5", "glass/shatter_2"), -1.0)
    return room(sl.mix(smash, (S(f"glass/bfh_fall_{variant + 1}", -1.0, -8.0), 0.12), weight(0.0, -14.0)), rng, 0.5, 0.15)


def brick_hit(rng, variant):
    """A brick strikes and tumbles."""
    return room(sl.mix(S(f"stone/mining_{variant % 5}", -6.0), S(f"stone/item_{variant + 1}", -5.0, -3.0), weight(-2.0, -8.0), (S(f"stone/fall_{variant * 3 + 1}", -4.0, -6.0), 0.12)),
                rng, 0.5, 0.15)


def brick_break(rng, variant):
    """A cracked brick falls apart."""
    return sl.mix(S(f"stone/break_{variant + 1}", -4.0), (S(f"stone/pebbles_{variant + 1}", -3.0, -4.0), 0.1))


def item_toss(rng, variant):
    """A small thing tossed to the floor."""
    return sl.mix(S(of(variant, "paper/tap_1", "paper/soft_tap"), -3.0), (S("cloth/handle_2", -2.0, -10.0), 0.0), (S(f"wood/hit_{variant * 4 + 2}", -2.0, -14.0, length=0.2), 0.11))


def item_pickup(rng, variant):
    """A thing taken into the hand."""
    return sl.mix(S("cloth/handle_1", -2.0), (S("paper/soft_tap", -1.0, -12.0, length=0.15), 0.02))


def loot_open(rng, variant):
    """A supply box opened."""
    return sl.mix(S("wood/drawer_move", -3.0, start=of(variant, 0.1, 0.8), length=0.7, tail=0.2), (S(f"wood/thing_{variant * 2 + 1}", -3.0, -6.0), 0.1))


def loot_rummage(rng, variant):
    """Hands going through a box: things shifted."""
    return S(f"hand/rummage_{variant % 4 + 1}", -2.0, start=of(variant, 0.6, 1.2, 2.0, 0.8), length=1.0, tail=0.3)


def strongbox_locked(rng, variant):
    """A padlocked strongbox: the padlock clanks against the steel."""
    return sl.mix(S(f"metal/lock_{variant + 2}", -4.0), S(f"metal/chain_{variant + 1}", -3.0, -6.0, length=0.5), (S(f"metal/medium_{variant + 1}", -6.0, -6.0), 0.1))


add("nv.on", nv_on, "soft", 1, 1.0, 6.0, "«Филин» включён", "Night vision switched on")
add("nv.off", nv_off, "soft", 1, 1.0, 6.0, "«Филин» выключен", "Night vision switched off")
add("nv.dead", nv_dead, "mid", 1, 0.8, 8.0, "«Филин» разрядился", "Night vision dies")
add("nv.low", nv_low, "tick", 1, 0.9, 0.0, "Батарея садится", "The battery is low")
add("use.bandage", use_bandage, "soft", 3, 0.9, 6.0, "Бинт", "A bandage is wound")
add("use.bandage_done", use_bandage_done, "soft", 1, 1.0, 6.0, "Бинт затянут", "A bandage is tied")
add("use.syringe", use_syringe, "soft", 2, 0.9, 6.0, "Шприц", "A syringe")
add("use.antidote", use_antidote, "soft", 2, 0.9, 6.0, "Антидот", "An antidote inhaler")
add("use.battery", use_battery, "soft", 2, 0.9, 6.0, "Батарейка", "A battery clicks in")
add("use.battery_done", use_battery_done, "soft", 1, 0.9, 6.0, "«Филин» заряжен", "Night vision is charged")
add("shocker.zap", shocker_zap, "loud", 2, 0.9, 20.0, "Разряд шокера", "A shocker fires")
add("lockpick.pin", lockpick_pin, "tick", 4, 1.0, 6.0, "Штифт встал", "A pin sets")
add("lockpick.miss", lockpick_miss, "soft", 3, 1.0, 8.0, "Отмычка сорвалась", "A lock pick slips")
add("lockpick.open", lockpick_open, "mid", 1, 0.8, 8.0, "Замок открыт", "A lock opens")
add("lockpick.break", lockpick_break, "mid", 1, 0.8, 8.0, "Отмычка сломалась", "A lock pick snaps")
add("throw.swing", throw_swing, "soft", 3, 0.9, 8.0, "Бросок", "Something is thrown")
add("bottle.smash", bottle_smash, "loud", 3, 1.0, 24.0, "Бутылка разбилась", "A bottle smashes")
add("brick.hit", brick_hit, "loud", 3, 0.9, 24.0, "Кирпич ударился", "A brick hits")
add("brick.break", brick_break, "mid", 2, 1.0, 16.0, "Кирпич рассыпался", "A brick falls apart")
add("item.toss", item_toss, "soft", 2, 0.8, 8.0, "Что-то бросили", "Something is dropped")
add("item.pickup", item_pickup, "soft", 1, 0.9, 8.0, "Предмет подобран", "Something is picked up")
add("loot.open", loot_open, "mid", 2, 0.8, 10.0, "Ящик открыт", "A supply box opens")
add("loot.rummage", loot_rummage, "soft", 4, 1.0, 8.0, "Кто-то роется в ящике", "Someone rummages")
add("loot.locked", strongbox_locked, "mid", 2, 0.8, 10.0, "Железный ящик заперт", "A strongbox is locked")


# --- Modules ----------------------------------------------------------------------------------------------------

def module_spark(rng, variant):
    """«Искра»: a capacitor dumps its charge in an arc."""
    return hall(sl.mix(S("perc/slapstick2", 0.0), S(f"bang/shot_{variant + 2}", 2.0, -6.0, length=0.35), arc(rng, 0.8, 30.0), weight(0.0, -8.0, hard=True)), rng, 1.0, 0.15)


def module_vigor(rng, variant):
    """«Бодрость»: an injector hisses, and the heart answers."""
    beat = heart_beat(rng, 0)
    return sl.mix(S("hand/cap_click_1", -2.0, -4.0), (S("air/hiss_2", 1.0, -4.0), 0.12), (amp(beat, -5.0), 0.75), (beat, 1.35))


def module_echo(rng, variant):
    """«Эхо»: a struck bell that goes out, and the room that answers."""
    ping = S("metal/bell_1", -7.0, length=1.4, tail=0.6)
    back = sl.lowpass(ping, 1400.0) * sl.db(-9.0)
    return sl.reverb(sl.mix(ping, (back, 0.42), (sl.lowpass(back, 700.0) * sl.db(-6.0), 0.86)), 2.2, 0.35, rng, bright=0.35, size=2.0)


def module_fog(rng, variant):
    """«Туман»: the canister bursts and hisses."""
    return sl.mix(S(f"hand/pop_{variant + 1}", -5.0), (S("air/hiss_1", -2.0 + variant, -2.0), 0.04))


def module_cricket(rng, variant):
    """«Сверчок»: the ratchet of the decoy chirrs."""
    chirr = sl.highpass(S(of(variant, "perc/ratchet1_fast", "perc/guiro_fast", "perc/ratchet1_fast"), of(variant, 7.0, 9.0, 5.0), length=0.3, tail=0.05), 1500.0)
    return sl.mix(chirr, (chirr * 0.8, 0.42))


def module_snare_set(rng, variant):
    """«Капкан»: the snare is set on the floor."""
    return sl.mix(S("metal/spring_1", -4.0, -4.0), (S("door/click", -3.0), 0.28), (S("can/dent_1", -5.0, -8.0), 0.3))


def module_snare_snap(rng, variant):
    """«Капкан» closes on an enemy."""
    return hall(sl.mix(S("metal/blade_3", -5.0), S("metal/heavy_2", -6.0, -2.0), S("metal/snap", -6.0, -3.0), (S("metal/anvil_2", -9.0, -8.0, length=0.9), 0.01), weight(-2.0, -6.0, hard=True)),
                rng, 1.0, 0.15)


add("module.spark", module_spark, "loud", 2, 0.9, 20.0, "«Искра»", "The Spark discharges")
add("module.vigor", module_vigor, "mid", 1, 0.9, 12.0, "«Бодрость»", "Vigor is injected")
add("module.echo", module_echo, "mid", 1, 0.8, 12.0, "«Эхо»", "The Echo pings")
add("module.fog", module_fog, "mid", 2, 1.0, 20.0, "Баллончик шипит", "A canister hisses")
add("module.cricket", module_cricket, "mid", 3, 1.0, 20.0, "Стрекочет «Сверчок»", "The Cricket chirps")
add("module.snare_set", module_snare_set, "soft", 1, 1.0, 6.0, "Капкан взведён", "A snare is set")
add("module.snare_snap", module_snare_snap, "loud", 1, 0.9, 20.0, "Капкан сработал", "A snare snaps")


# --- Objectives and the things of the hospital -----------------------------------------------------------------

def hum_in(seconds: float, gain: float = 0.0) -> np.ndarray:
    """The mains taking hold: what a coil hears in a room full of wiring."""
    x = sl.lowpass(S("em/room_1", 0.0, gain, start=2.0, length=seconds, tail=0.15), 2400.0)
    # It swells and settles into the hum of the room (amb.lit) — it is not cut off at its loudest.
    return x * sl.env_points(len(x), [(0, 0), (seconds * 0.45, 1), (seconds, 0.0)], 1.3)


def task_collect(rng, variant):
    """A thing of the task taken: paper, and the cover closed on it."""
    return sl.mix(S(f"paper/page_{variant + 1}", -2.0, length=0.5, tail=0.15), (S("paper/book_close", -3.0, -3.0), 0.3))


def task_deliver(rng, variant):
    """A fuse pushed home: ceramic on brass, a spark, the hum taking hold."""
    spark = sl.highpass(S("static/crackle", 0.0, -6.0, start=2.0 + variant, length=0.12, tail=0.05), 1500.0)
    return sl.mix(S(f"glass/dishes_{variant + 1}", -3.0, -6.0, length=0.3), (S("door/latch", -5.0), 0.1), (spark, 0.16), (hum_in(0.8, -10.0), 0.2))


def keypad_press(rng, variant):
    """A button of the code lock."""
    return S(f"hand/button_{variant % 4 + 1}", -2.0, length=0.3)


def keypad_ok(rng, variant):
    """The code is taken: the relay, the bolt drawn back."""
    return sl.mix(S("hand/switch_4", -4.0, -4.0), (S("metal/lock_open", -5.0), 0.12), (S("body/thunk", -2.0, -6.0), 0.5))


def keypad_fail(rng, variant):
    """A wrong code: the buzzer of the lock, twice."""
    buzz = sl.saturate(sl.bandpass(S("em/monitor_3", -3.0, start=2.0, length=0.2, tail=0.02), 150.0, 2600.0), 2.5)
    return sl.mix(buzz, (buzz, 0.28), (S("hand/switch_2", -4.0, -8.0), 0.0))


def carry_lift(rng, variant):
    """A heavy crate taken off the floor."""
    return sl.mix(S("wood/heavy_1", -5.0, -3.0), (S("cloth/move_1", -3.0, -4.0), 0.08), (S("man/hurt_4", -4.0, -12.0), 0.12), (creak(1, -6.0, 0.4, -10.0), 0.15))


def carry_put(rng, variant):
    """A heavy crate set down."""
    return sl.mix(S("wood/heavy_3", -6.0), weight(-3.0, -3.0), (S("wood/thing_1", -5.0, -8.0), 0.12))


def crank_turn(rng, variant):
    """The winch of the lift: the pawl clicks over the ratchet, the chain drags, the drum groans."""
    ratchet = S(f"metal/ratchet_harsh_{variant % 3 + 1}", -7.0, start=0.3, length=1.1, tail=0.2)
    return sl.mix(ratchet, (S("metal/chain_grind_loop", -6.0, -6.0, start=1.5 + variant, length=1.0, tail=0.3), 0.05), (creak(variant, -8.0, 0.9, -8.0), 0.1), weight(-4.0, -10.0))


def breaker(rng: np.random.Generator, on: bool) -> np.ndarray:
    """A knife switch thrown: the blade, the arc, the mains coming (or going)."""
    throw = sl.mix(S("hand/switch_a", -9.0), S("metal/heavy_4", -6.0, -5.0), S("metal/snap", -7.0, -6.0), weight(-2.0, -8.0, hard=True))
    if on:
        return sl.mix(throw, (arc(rng, 0.18, 45.0) * sl.db(-8.0), 0.02), (hum_in(0.9, -8.0), 0.1))
    return sl.mix(throw, (S("body/thunk", -4.0, -6.0), 0.12))


def breaker_dead(rng, variant):
    """A breaker with no fuse: it only clicks."""
    return sl.mix(S("hand/switch_a", -9.0), (S("metal/medium_2", -8.0, -12.0), 0.01))


def gurney_roll(rng, variant):
    """A gurney pushed a step: the casters rattle and one squeaks."""
    roll = S(of(variant, "mat/roll_1", "mat/roll_3"), -2.0, start=0.4, length=1.2, tail=0.3)
    return sl.mix(roll, (sl.lowpass(S("metal/nails_3", -5.0, -10.0), 3500.0), 0.1), (creak(variant + 3, 4.0, 0.3, -14.0), 0.4))


def gurney_stuck(rng, variant):
    """A gurney that has nowhere to go."""
    return sl.mix(S("metal/medium_3", -6.0), S("metal/sheet_5", -6.0, -4.0), weight(-2.0, -8.0), (S("metal/nails_3", -5.0, -12.0), 0.05))


def gurney_shove(rng, variant):
    """An enemy shoves a gurney out of its way."""
    return hall(sl.mix(S(f"metal/sheet_{variant * 2 + 3}", -6.0), weight(-3.0, -4.0, hard=True), (S("mat/roll_2", 2.0, -2.0, start=1.0, length=0.9, tail=0.3), 0.05),
                       (S(f"metal/nails_{variant + 1}", -4.0, -6.0, length=0.8), 0.08)), rng, 1.0, 0.18)


def gurney_crash(rng, variant):
    """A gurney goes over."""
    return hall(sl.mix(S("metal/fall_1", -5.0), S("metal/plate_3", -7.0), weight(-5.0, 0.0, hard=True), (S("metal/bfh_fall_2", -5.0, -2.0), 0.25), (S("metal/pot_1", -7.0, -6.0), 0.4),
                       (S("metal/nails_2", -4.0, -8.0, length=0.9), 0.3)), rng, 1.4, 0.22)


def iv_stand_crash(rng, variant):
    """An IV stand goes down: the pole bounces on the tiles, the bottle breaks."""
    return hall(sl.mix(S(f"metal/fall_{variant % 2 + 1}", -3.0), (S(f"metal/bfh_fall_{variant * 2 + 3}", -4.0, -3.0), 0.15), (S(f"glass/bfh_break_{variant * 2 + 1}", -1.0, -2.0), 0.22)),
                rng, 1.2, 0.2)


add("task.collect", task_collect, "soft", 2, 1.0, 8.0, "Предмет задания взят", "A task item is taken")
add("task.deliver", task_deliver, "mid", 2, 0.9, 12.0, "Деталь встала на место", "Something clicks into place")
add("keypad.press", keypad_press, "tick", 4, 1.0, 8.0, "Кнопка", "A button is pressed")
add("keypad.ok", keypad_ok, "mid", 1, 0.8, 12.0, "Код принят", "The code is accepted")
add("keypad.fail", keypad_fail, "mid", 1, 0.8, 12.0, "Неверный код", "The code is wrong")
add("carry.lift", carry_lift, "mid", 1, 0.8, 10.0, "Ящик подняли", "A crate is lifted")
add("carry.put", carry_put, "mid", 1, 0.9, 12.0, "Ящик поставили", "A crate is set down")
add("crank.turn", crank_turn, "loud", 3, 0.9, 20.0, "Лебёдка", "A winch turns")
add("breaker.up", lambda rng, variant: breaker(rng, True), "loud", 1, 0.9, 16.0, "Рубильник поднят", "A breaker is thrown on")
add("breaker.down", lambda rng, variant: breaker(rng, False), "loud", 1, 0.9, 16.0, "Рубильник опущен", "A breaker is thrown off")
add("breaker.dead", breaker_dead, "mid", 1, 0.9, 12.0, "Рубильник щёлкает впустую", "A dead breaker clicks")
add("gurney.roll", gurney_roll, "mid", 2, 0.9, 14.0, "Каталка катится", "A gurney rolls")
add("gurney.stuck", gurney_stuck, "mid", 1, 0.8, 10.0, "Каталка упёрлась", "A gurney is stuck")
add("gurney.shove", gurney_shove, "loud", 2, 0.9, 24.0, "Каталку отшвырнули", "A gurney is shoved")
add("gurney.crash", gurney_crash, "loud", 1, 1.0, 28.0, "Каталка опрокинулась", "A gurney crashes over")
add("iv_stand.crash", iv_stand_crash, "loud", 2, 1.0, 24.0, "Стойка капельницы упала", "An IV stand crashes")


# --- Traps and cameras ------------------------------------------------------------------------------------------

def tripwire_clatter(rng, variant):
    """A tripwire set off: the cans and bottles on it knock together and roll."""
    return room(sl.mix(S(f"can/clatter_{variant % 3 + 1}", -3.0), (S(f"glass/dishes_{variant + 1}", -3.0, -4.0), 0.06), (S("can/drop", -4.0, -3.0), 0.28),
                       (S(f"can/roll_{variant % 2 + 1}", -3.0, -6.0, length=1.0), 0.5)), rng, 0.6, 0.18)


def tripwire_cut(rng, variant):
    """A tripwire cut: the snip, the wire going slack."""
    return sl.mix(E(f"metal/scissors_{variant + 1}", 0, 0.0, length=0.25, rise=8.0, floor=-18.0, gap=0.1), (S("can/pluck", -5.0, -10.0, length=0.3), 0.12))


def firecracker_bang(rng, variant):
    """A firecracker: a crack that leaves the ears ringing."""
    return hall(sl.mix(S("perc/slapstick3", -2.0), S(f"bang/shot_{variant * 3 + 1}", -3.0, -2.0), weight(-2.0, -2.0, hard=True)), rng, 2.2, 0.3)


def beartrap_snap(rng, variant):
    """A bear trap closes: steel jaws and a spring."""
    return hall(sl.mix(S(f"metal/blade_{variant * 2 + 1}", -6.0), S(f"metal/heavy_{variant}", -7.0), S(f"metal/anvil_{variant + 1}", -10.0, -5.0, length=1.0), (S("metal/spring_2", -6.0, -8.0), 0.03),
                       weight(-2.0, -4.0, hard=True)), rng, 1.0, 0.16)


def beartrap_open(rng, variant):
    """The jaws of a trap forced apart."""
    return sl.mix(S("metal/ratchet_3", -8.0), (S("metal/spring_2", -8.0, -6.0), 0.3), (creak(0, -2.0, 0.6, -8.0), 0.2))


def beartrap_struggle(rng, variant):
    """v0.5.1: the jaws of a trap worked apart by hand: the chain jerks, the spring groans, the teeth grind on steel."""
    chain = S(f"metal/chain_{variant + 1}", -3.0 - variant, -2.0, length=0.5)
    return sl.mix(chain, (S("metal/spring_2", -5.0 - variant, -10.0, length=0.45), 0.06),
                  (S(f"metal/ratchet_harsh_{variant % 2 + 1}", -7.0, -10.0, length=0.3), 0.14))


def gas_hiss(rng, variant):
    """A gas valve opens: a squeak, then the hiss."""
    return sl.mix(creak(1, 3.0, 0.3, -6.0), (S("air/hiss_1", -4.0), 0.2))


def doll_scream(rng, variant):
    """The signal doll: what is left of a crying child in its voice box, played too slow through a torn speaker, and the
    clockwork that drives it."""
    name, start, length = of(variant, ("baby/cry_hard", 3.43, 1.4), ("baby/cry_long", 3.92, 0.9))
    shriek = sl.mix(S(name, -2.0 - variant, start=start, length=length, tail=0.3), S("beast/pig_scream", 5.0, -14.0, length=1.0, tail=0.3))
    clockwork = S("perc/ratchet1_slow", 5.0, -12.0, length=len(shriek) / sl.SR + 0.3)
    return room(sl.mix(sl.speaker(shriek, rng, 500.0, 3600.0, 4.0, hiss=0.01, hum=0.0, peak=1800.0), clockwork), rng, 0.5, 0.2)


def bell_ring(rng, variant):
    """The little bell over a door."""
    bell = S(f"bell/small_{variant % 3 + 1}", 2.0)
    return sl.mix(bell, (bell * 0.6, 0.19 + 0.02 * variant), (bell * 0.35, 0.33 + 0.03 * variant))


def trap_disarm(rng, variant):
    """A trap made safe: a careful click and something let go."""
    return sl.mix(S("door/click", -3.0), (S(f"metal/coil_{variant * 4 + 1}", -5.0, -8.0), 0.2), (S(f"hand/cap_click_{variant + 1}", -4.0, -6.0), 0.3))


def camera_alert(rng, variant):
    """A camera has seen someone: its buzzer three times, and the motor turning to follow."""
    buzz = sl.saturate(sl.bandpass(S("em/monitor_3", 2.0, start=2.5, length=0.16, tail=0.02), 300.0, 4200.0), 3.0)
    motor = sl.lowpass(S("metal/coiler_3", -7.0, -6.0), 3000.0)
    return room(sl.mix(S("hand/switch_3", -3.0, -6.0), (buzz, 0.05), (buzz, 0.3), (buzz, 0.55), (motor, 0.75)), rng, 0.5, 0.15)


def camera_off(rng, variant):
    """A camera loses its power: a pop and the motor running down."""
    motor = sl.repitch(S("metal/coiler_4", -5.0), 0.0)
    n = len(motor)
    slowed = np.interp(np.cumsum(np.linspace(1.0, 0.35, n)), np.arange(n), motor)[:int(n * 1.3)]
    return sl.mix(S("hand/pop_2", -4.0), (sl.lowpass(slowed, 2500.0) * np.linspace(1.0, 0.0, len(slowed)), 0.05),
                  (sl.highpass(S("static/crackle", 0.0, -8.0, start=3.0, length=0.2, tail=0.1), 1000.0), 0.0))


# v0.6.4 (stage 24): the hospital's own traps. Each sound is its own sign: the clatter of a tray is not a tripwire's
# cans, the creak of a door spring is not a hinge, the phone of a post rings near and hard (the far phone of the
# building's sounds, amb.phone, no longer rings in the hospital — BIBLE, «Числа звука»).

def tray_clatter(rng, variant):
    """A tray of instruments off the edge of a gurney onto the tiles: the enamel dish rings, the steel scatters."""
    dish = S(of(variant, "metal/plate_light_1", "metal/plate_light_3"), -2.0)
    scatter = S(f"metal/nails_{variant % 3 + 1}", -2.0, -3.0, length=0.9)
    return room(sl.mix(dish, (S("metal/scissors_1", -4.0, -6.0, length=0.3), 0.04), (scatter, 0.06), (S("metal/pot_1", -6.0, -8.0), 0.18)), rng, 0.6, 0.16)


def spring_creak(rng, variant):
    """A door spring stretched as the door goes: the coil groans and sings — in a moment it pulls the door back."""
    return sl.mix(S(f"metal/spring_{variant % 2 + 1}", -3.0, -2.0), (creak(variant + 6, 1.0, 0.5, -10.0), 0.05),
                  (S(of(variant, "metal/coil_1", "metal/coil_2"), -4.0, -8.0), 0.1))


def sensor_click(rng, variant):
    """The relay in a motion sensor's box, and the lamp under it humming awake (or going out)."""
    click = S(of(variant, "hand/switch_5", "hand/switch_7"), -2.0)
    hum = sl.lowpass(S("em/room_1", -3.0, -10.0, start=0.5, length=0.6, tail=0.2), 2000.0)
    return room(sl.mix(click, (hum, 0.02)), rng, 0.3, 0.1)


def phone_ring(rng, variant):
    """The telephone of a post: its bells hammered close by, hard, a little rough — one ring; it rings again and again."""
    ring = S("bell/alarm_clock", of(variant, 0.0, -0.5), 0.0, start=0.1, length=1.1, tail=0.15)
    return room(sl.saturate(sl.bandpass(ring, 350.0, 6500.0), 1.6), rng, 0.45, 0.14)


# v0.6.5 (stage 24): curtains and sheets that cut the view. Going through one parts it: the cloth swishes, and the
# rings of a ward's curtain run along their rail — near, soft, a sign for whoever is in the room.

def curtain_rustle(rng, variant):
    """A curtain or a sheet pushed aside by someone going through it: cloth swishing, rings sliding on a rail."""
    cloth = sl.lowpass(S(f"cloth/move_{variant % 3 + 1}", -1.0, -1.0), 7000.0)
    rings = sl.highpass(S(of(variant, "metal/keys_1", "metal/keys_2", "metal/keys_3"), 4.0, -15.0, length=0.3), 1800.0)
    return room(sl.mix(cloth, (rings, 0.03 + 0.02 * variant)), rng, 0.25, 0.08)


add("tripwire.clatter", tripwire_clatter, "loud", 3, 1.0, 28.0, "Растяжка гремит", "A tripwire clatters")
add("tripwire.cut", tripwire_cut, "tick", 2, 1.0, 6.0, "Растяжка срезана", "A tripwire is cut")
add("firecracker.bang", firecracker_bang, "loud", 2, 1.0, 32.0, "Хлопушка", "A firecracker bangs")
add("beartrap.snap", beartrap_snap, "loud", 2, 1.0, 20.0, "Капкан захлопнулся", "A bear trap snaps shut")
add("beartrap.open", beartrap_open, "mid", 1, 0.9, 10.0, "Капкан разжат", "A bear trap is forced open")
add("beartrap.struggle", beartrap_struggle, "mid", 3, 0.9, 14.0, "Лязг капкана: кто-то вырывается", "A bear trap rattles: someone works it open")
add("gas.hiss", gas_hiss, "mid", 1, 1.0, 14.0, "Шипит газ", "Gas hisses")
add("doll.scream", doll_scream, "loud", 2, 1.0, 32.0, "Кукла кричит", "A doll screams")
add("bell.ring", bell_ring, "loud", 2, 0.9, 24.0, "Колокольчик над дверью", "A door bell rings")
add("trap.disarm", trap_disarm, "soft", 2, 1.0, 6.0, "Ловушка обезврежена", "A trap is disarmed")
add("tray.clatter", tray_clatter, "loud", 2, 1.0, 24.0, "Поднос с инструментами загремел", "A tray of instruments clatters")
add("spring.creak", spring_creak, "mid", 2, 0.9, 10.0, "Скрипит дверная пружина", "A door spring creaks")
add("sensor.click", sensor_click, "tick", 2, 0.9, 10.0, "Щёлкнул датчик движения", "A motion sensor clicks")
add("phone.ring", phone_ring, "loud", 2, 1.0, 32.0, "Звонит телефон на посту", "A post's telephone rings")
add("camera.alert", camera_alert, "loud", 1, 0.9, 24.0, "Камера заметила", "A camera spots someone")
add("camera.off", camera_off, "mid", 1, 0.9, 12.0, "Камера погасла", "A camera goes dark")
add("curtain.rustle", curtain_rustle, "soft", 3, 0.8, 10.0, "Шуршит занавеска", "A curtain rustles")


# --- The building: power, the alarm, the public address, the lift ----------------------------------------------

def spin(x: np.ndarray, start: float, end: float) -> np.ndarray:
    """A motor running up or down: the recording read at a speed that changes."""
    n = len(x)
    position = np.cumsum(np.linspace(start, end, int(n / max(0.05, (start + end) / 2.0))))
    position = position[position < n - 1]
    if x.ndim == 2:
        return np.stack([np.interp(position, np.arange(n), x[:, c]) for c in range(x.shape[1])], axis=1)
    return np.interp(position, np.arange(n), x)


def alarm_bell(rng, variant):
    """The alarm of the wards: an electric bell, hammer on gong, two seconds of it — and the rattle of a real one under it."""
    stroke = S("metal/bell_3", -1.0, length=0.5, tail=0.3)
    seconds, rate = 2.2, 13.0
    out = np.zeros(samples(seconds) + len(stroke))
    at = 0.0
    while at < seconds:
        start = samples(at)
        out[start:start + len(stroke)] += stroke * float(rng.uniform(0.8, 1.0))
        at += float(rng.normal(1.0, 0.03)) / rate
    rattle = sl.lowpass(S("bell/alarm_clock", -6.0, start=0.05, length=seconds, tail=0.25), 6000.0)
    return hall(sl.mix(sl.saturate(out / np.max(np.abs(out)), 1.5), peak(rattle, -13.0)), rng, 1.8, 0.25)


def pa_open(rng, variant):
    """The public address opens its line: the relay, the hum of a horn loudspeaker, a crackle down a tiled corridor."""
    line = sl.mix(S("static/needle_drop", 0.0, start=0.3, length=1.1, tail=0.4), peak(S("em/room_1", 0.0, start=1.0, length=1.1, tail=0.4), -18.0))
    spoken = sl.speaker(line, rng, 380.0, 3000.0, 3.0, hiss=0.006, hum=0.0, peak=1500.0)
    return sl.reverb(sl.mix(S("hand/switch_a", -6.0, -6.0), (spoken, 0.03)), 2.2, 0.5, rng, bright=0.4, predelay=0.04, size=2.0)


def tube_strikes(rng: np.random.Generator, seconds: float, count: int, spread: float = 1.0) -> np.ndarray:
    """Fluorescent tubes striking (or ticking as they cool) one after another, each in its own place."""
    left, right = [], []
    for _ in range(count):
        at = float(rng.uniform(0.0, seconds) ** spread)
        tick = sl.mix(S(f"glass/light_{int(rng.integers(0, 5))}", float(rng.uniform(2.0, 7.0)), -8.0, length=0.2),
                      sl.highpass(S("static/crackle", 0.0, -12.0, start=float(rng.uniform(0.5, 5.0)), length=0.06, tail=0.03), 2000.0))
        side = float(rng.uniform(-0.8, 0.8))
        left.append((tick * (1.0 - max(0.0, side)), at))
        right.append((tick * (1.0 + min(0.0, side)), at))
    return sl.stereo(sl.mix(*left, length=samples(seconds + 0.4)), sl.mix(*right, length=samples(seconds + 0.4)))


def power_on(rng, variant):
    """The power comes back to a floor: contactors, the fans winding up, tubes striking one after another, the hum."""
    contactor = sl.mix(S("hand/switch_a", -10.0), S("metal/heavy_2", -8.0, -4.0), weight(-3.0, -2.0, hard=True))
    fans = spin(sl.source("fan/large", stereo=True)[:samples(4.0)], 0.35, 1.0)
    fans = fans[:samples(3.2)] * sl.env_points(min(len(fans), samples(3.2)), [(0, 0), (1.4, 1), (2.4, 0.7), (3.2, 0)])[:, None]
    hum = sl.source("em/room_1", stereo=True)[samples(1.0):samples(4.0)] * sl.env_points(samples(3.0), [(0, 0), (1.0, 1), (2.2, 0.6), (3.0, 0)])[:, None]
    return sl.reverb(sl.mix(sl.stereo(contactor), (sl.stereo(contactor) * 0.6, 0.22), (peak(fans, -8.0), 0.1), (peak(hum, -14.0), 0.3),
                            (peak(tube_strikes(rng, 1.8, 9), -6.0), 0.5)), 1.8, 0.25, rng, bright=0.5, size=1.6)


def power_off(rng, variant):
    """The power dies: one heavy contactor, everything that turned running down into nothing, the tubes ticking as they cool."""
    contactor = sl.mix(S("hand/switch_a", -12.0), S("metal/slam", -9.0, -3.0), weight(-6.0, 3.0, hard=True), S("drum/old_fff_1", -5.0, -6.0, length=2.5, tail=1.0))
    fans = spin(sl.source("fan/large", stereo=True)[:samples(5.0)], 1.0, 0.2)
    fans = fans[:samples(3.4)] * sl.env_points(min(len(fans), samples(3.4)), [(0, 1), (1.0, 0.7), (3.4, 0)], 1.4)[:, None]
    return sl.reverb(sl.mix(sl.stereo(contactor), (peak(fans, -7.0), 0.05), (peak(tube_strikes(rng, 2.6, 6, 0.6), -16.0), 0.9)), 2.6, 0.3, rng, bright=0.3, size=2.0)


def lift_start(rng, variant):
    """The cabin of the lift lets go and starts down: a brake, the cable taking the weight."""
    motor = spin(sl.lowpass(sl.source("fan/large")[:samples(4.0)], 1800.0), 0.5, 1.0)[:samples(2.4)]
    motor = motor * sl.env_points(len(motor), [(0, 0), (0.5, 1), (1.8, 0.8), (2.4, 0)])
    return hall(sl.mix(S("metal/heavy_0", -8.0), S("metal/slam", -7.0, -4.0), weight(-4.0, -2.0, hard=True), (motor, 0.15),
                       (S("metal/chain_grind_loop", -7.0, -8.0, start=4.0, length=2.0, tail=0.5), 0.3), (creak(4, -9.0, 1.2, -6.0), 0.2)), rng, 2.0, 0.28)


def lift_stop(rng, variant):
    """The cabin lands at the bottom of the shaft."""
    motor = spin(sl.lowpass(sl.source("fan/large")[:samples(3.0)], 1800.0), 1.0, 0.3)[:samples(1.2)]
    motor = motor * np.linspace(1.0, 0.0, len(motor))
    landing = sl.mix(S("drum/old_fff_1", -6.0, length=2.5, tail=1.2), S("metal/slam", -10.0), S("wood/heavy_2", -9.0, -3.0), (S("metal/chain_2", -6.0, -6.0), 0.2),
                     (S("metal/vs_hit_8", -10.0, -6.0, length=1.6), 0.03))
    return hall(sl.mix(motor, (landing, 1.0)), rng, 2.4, 0.3)


def lift_pass(rng, variant):
    """v0.6.1: the cabin goes past a floor: its shoes knock over the sill of the landing, the lock of the landing's doors
    rattles in its catch, the cable creaks over the drum."""
    knock = sl.mix(S(f"metal/heavy_{variant + 2}", -7.0, -4.0), weight(-6.0, -6.0), (S(f"metal/lock_{variant + 1}", -5.0, -6.0), 0.06))
    return hall(sl.mix(knock, (S("metal/chain_2", -8.0, -10.0, length=0.8), 0.12), (creak(variant + 4, -8.0, 0.8, -10.0), 0.2)), rng, 1.6, 0.26)


def winch_mount(rng, variant):
    """v0.6.1: the hand wheel slid onto the square end of the winch's shaft: steel on steel, then home with a clunk and
    the pin dropped in."""
    slide = S("metal/sheet_2", -6.0, -8.0, length=0.35, tail=0.1)
    home = sl.mix(S("metal/medium_1", -7.0, -3.0), weight(-4.0, -8.0), (S("metal/keys_2", -4.0, -12.0, length=0.3), 0.12))
    return room(sl.mix(slide, (home, 0.22)), rng, 0.4, 0.14)


def winch_brake(rng, variant):
    """v0.6.1: the brake lever of the winch thrown: the long lever, the spring giving, the shoes coming off the drum."""
    lever = sl.mix(S("hand/switch_a", -10.0), S("metal/heavy_4", -6.0, -4.0), (S("metal/spring_1", -7.0, -6.0), 0.05))
    shoes = sl.mix(S("metal/brake_3", -4.0, -6.0, length=0.9, tail=0.4), weight(-3.0, -8.0))
    return hall(sl.mix(lever, (shoes, 0.18)), rng, 1.4, 0.22)


def lamp_flicker(rng, variant):
    """A faulty tube: the starter ticks and the gas buzzes."""
    buzz = sl.bandpass(S("em/tower_1", 0.0, -8.0, start=1.0 + variant, length=0.14 + 0.05 * (variant % 2), tail=0.03), 400.0, 7000.0)
    tick = S(f"glass/light_{variant % 5}", 5.0, -4.0, length=0.15)
    return sl.mix(tick, (buzz, 0.02), (tick * 0.6, 0.2 + 0.04 * variant), (buzz * 0.7, 0.22 + 0.04 * variant))


add("alarm.bell", alarm_bell, "loud", 1, 1.0, 48.0, "Звенит тревога", "An alarm bell rings")
add("pa.chime", pa_open, "mid", 1, 1.0, 0.0, "Громкая связь", "The public address opens")
add("power.on", power_on, "stinger", 1, 1.0, 0.0, "Дали свет", "The power is back")
add("power.off", power_off, "stinger", 1, 1.0, 0.0, "Свет погас", "The power is out")
add("lift.start", lift_start, "loud", 1, 1.0, 32.0, "Лифт тронулся", "The lift starts")
add("lift.stop", lift_stop, "loud", 1, 1.0, 32.0, "Лифт встал", "The lift stops")
add("lift.pass", lift_pass, "loud", 2, 0.9, 24.0, "Кабина прошла этаж", "The cabin passes a floor")
add("winch.brake", winch_brake, "loud", 1, 0.9, 20.0, "Лебёдку сняли с тормоза", "The winch's brake is let off")
add("winch.mount", winch_mount, "mid", 1, 0.9, 12.0, "Штурвал надет на вал", "The hand wheel goes onto the shaft")
add("lamp.flicker", lamp_flicker, "tick", 4, 1.0, 10.0, "Лампа трещит", "A lamp flickers")


# --- Enemies: what their animations sound like ------------------------------------------------------------------

def boot(variant: int, pitch: float, lowpass: float = 5000.0) -> np.ndarray:
    return sl.lowpass(S(f"step/boot_{variant % 10}", pitch), lowpass)


def enemy_step(rng, variant):
    """An orderly's shoe: heavier and slower than a subject's."""
    return sl.mix(boot(variant, -5.0), weight(-3.0, -12.0))


def enemy_step_heavy(rng, variant):
    """«Громила»: the floor takes it, and the chain on him answers."""
    return sl.mix(boot(variant + 3, -9.0, 2500.0), S("drum/hand_hit_f_1", -5.0, -3.0, length=0.8), weight(-6.0, -2.0, hard=True),
                  (S(f"metal/chain_{variant % 3 + 1}", -5.0, -12.0, length=0.5), 0.06))


def enemy_step_iron(rng, variant):
    """An iron tread: a boot with steel in it."""
    return sl.mix(boot(variant + 5, -6.0), S(f"metal/medium_{variant % 5}", -7.0, -6.0, length=0.5), weight(-4.0, -8.0))


def enemy_step_soft(rng, variant):
    """Bare feet on tile: a soft slap."""
    return sl.lowpass(S(f"body/slap_{variant % 3 + 1}", -1.0 - variant % 2, length=0.2), 3200.0)


def enemy_step_boot(rng, variant):
    """A rubber boot: a thump and the rubber giving."""
    return sl.mix(boot(variant + 1, -3.0, 2600.0), (S("cloth/drop", -4.0, -10.0, length=0.25), 0.02))


def enemy_skitter(rng, variant):
    """«Ползун»: claws on plaster, quick."""
    name, start = of(variant, ("stone/plaster_1", 1.4), ("stone/plaster_2", 0.02), ("stone/plaster_2", 1.7), ("stone/plaster_2", 2.05), ("stone/plaster_1", 0.44))
    claws = sl.highpass(S(name, 2.0, start=start, length=0.28, tail=0.08), 700.0)
    return sl.mix(claws, (sl.highpass(S("paper/taps_1", 5.0, -6.0, start=0.08 * variant, length=0.25, tail=0.05), 900.0), 0.0))


def enemy_paw(rng, variant):
    """A dog's paw: the pad and the claws."""
    return sl.mix(sl.lowpass(S(f"body/slap_{variant % 3 + 1}", 2.0, length=0.12), 1800.0), (sl.highpass(S("paper/pencil_2", 4.0, -10.0, length=0.05), 1500.0), 0.012))


def enemy_creak(rng, variant):
    """A joint that should not bend that way."""
    return sl.mix(S(f"wood/crack_{variant % 4 + 1}", -4.0), (creak(variant, 2.0, 0.3, -8.0), 0.04))


def enemy_bones(rng, variant):
    """Dry clicking."""
    return sl.mix(S(of(variant, "perc/wood_click_pp_1", "perc/claves_pp1", "perc/wood_click_mp", "perc/wood_click3"), 3.0 - variant, length=0.12),
                  (S(f"wood/crack_{(variant + 1) % 4 + 1}", 2.0, -8.0, length=0.1), 0.06))


def enemy_clang(rng, variant):
    """Iron on iron."""
    return hall(sl.mix(S(of(variant, "metal/anvil_3", "metal/brake_3", "metal/brake_fff"), -6.0, length=1.6, tail=0.8), S(f"metal/heavy_{variant + 1}", -6.0, -3.0)), rng, 1.2, 0.2)


def enemy_swish(rng, variant):
    """An arm swung at someone."""
    return S(of(variant, "air/classic_1", "air/classic_3", "air/slash"), -5.0)


def enemy_cloth(rng, variant):
    """A coat moves."""
    return S(f"cloth/move_{variant % 3 + 1}", -4.0)


def enemy_sniff(rng, variant):
    """Something takes the air in through its nose, twice."""
    sniff = S("throat/nose", -4.0 - 2 * variant)
    return sl.mix(sniff, (sniff * 0.8, 0.42))


def growl(rng: np.random.Generator, seconds: float, variant: int = 0, pitch: float = -4.0) -> np.ndarray:
    """A throat that is not a person's: a dog that means it, slowed until it is something bigger."""
    name, start = of(variant, ("beast/dog_2", 2.74), ("beast/dog_5", 1.7), ("beast/dog_6", 8.4), ("beast/dog_1", 4.84))
    return S(name, pitch, start=start, length=seconds, tail=0.2)


def enemy_growl(rng, variant):
    """A growl with teeth in it."""
    return growl(rng, 0.9, variant)


def enemy_hiss(rng, variant):
    """A hiss with a spit in it: a cat that has been cornered, slowed."""
    if variant % 3 == 0:
        return S("beast/cat_attack", -6.0, start=0.14, length=0.55, tail=0.15)
    return sl.mix(S("air/hiss_2", -5.0, -6.0, length=0.6, tail=0.3), S("beast/cat_attack", -9.0 + variant, -3.0, start=0.14, length=0.4, tail=0.1))


def enemy_windup(rng, variant):
    """The swing before a blow."""
    return sl.mix(S(of(variant, "air/twirl_1", "air/twirl_3", "air/combo_1"), -6.0, length=0.6, tail=0.2), (S(f"throat/grunt_{variant + 3}", -5.0, -8.0, length=0.4), 0.1))


def enemy_hit(rng, variant):
    """A blow lands on a body."""
    return sl.mix(S(f"body/punch_{variant % 5}", -4.0), S(f"body/soft_{variant + 1}", -5.0, -2.0), sl.lowpass(S("body/hammer", -4.0, -4.0, length=0.4), 900.0), weight(-3.0, -4.0, hard=True))


def enemy_grab(rng, variant):
    """Hands close on a coat."""
    return sl.mix(S(f"cloth/belt_{variant + 1}", -4.0), S(f"body/soft_{variant + 3}", -4.0, -6.0), (S(f"cloth/move_{variant + 1}", -5.0, -3.0), 0.12))


def enemy_throw(rng, variant):
    """A body thrown."""
    return sl.mix(S(of(variant, "air/swish_2", "air/swish_5"), -7.0), (S(f"cloth/move_{variant + 3}", -5.0, -4.0), 0.05), (S(f"throat/grunt_{variant + 1}", -5.0, -10.0, length=0.4), 0.0))


def enemy_stun(rng, variant):
    """It reels: a choked sound and a stumble."""
    choke = S(of(variant, "man/die_1", "man/die_3"), -6.0, length=0.6, tail=0.2)
    return sl.mix(choke, (boot(variant, -6.0) * sl.db(-8.0), 0.35), (boot(variant + 4, -5.0) * sl.db(-10.0), 0.62))


def enemy_sheet(rng, variant):
    """Доктор Шелест lifts a blanket to look under a cot."""
    return sl.mix(sl.stretch(S(f"cloth/move_{variant * 2 + 1}", -6.0), 1.5, rng, 0.05), (S("paper/floppy", -4.0, -10.0, start=0.4, length=0.7, tail=0.3), 0.1))


def listener_click(rng, variant):
    """«Слухач» sounds the room: a run of clicks from the throat, slowing."""
    parts, at, step = [], 0.0, 0.07 + 0.01 * variant
    for i in range(6):
        click = sl.mix(S("perc/wood_click_pp_1", 6.0 - 0.6 * i, length=0.06), S("perc/claves_pp1", 2.0, -8.0, length=0.05))
        parts.append((click * (1.0 - 0.08 * i), at))
        at += step
        step *= 1.22
    return room(sl.mix(*parts), rng, 0.6, 0.25)


def whisperer_steal(rng, variant):
    """«Шептун» takes something: a snatch, and breath let out right behind the ear."""
    breath = sl.highpass(S("breath/woman", 2.0, start=of(variant, 0.0, 1.6), length=0.75, tail=0.3), 500.0)
    return sl.mix(S(of(variant, "air/swish_4", "air/slash"), -2.0), (S("cloth/handle_2", 0.0, -6.0), 0.04), (peak(breath, -5.0), 0.14))


add("enemy.step", enemy_step, "soft", 5, 1.0, 16.0, "Шаги", "Footsteps")
add("enemy.step_heavy", enemy_step_heavy, "mid", 4, 1.0, 24.0, "Тяжёлые шаги", "Heavy footsteps")
add("enemy.step_iron", enemy_step_iron, "mid", 4, 0.9, 20.0, "Железная поступь", "An iron tread")
add("enemy.step_soft", enemy_step_soft, "soft", 4, 0.9, 12.0, "Шорох босых ног", "Bare feet")
add("enemy.step_boot", enemy_step_boot, "soft", 4, 1.0, 16.0, "Шаги в сапогах", "Boots")
add("enemy.skitter", enemy_skitter, "tick", 5, 1.0, 14.0, "Что-то ползёт", "Something skitters")
add("enemy.paw", enemy_paw, "tick", 4, 1.0, 12.0, "Лапы по полу", "Paws on the floor")
add("enemy.creak", enemy_creak, "soft", 4, 0.9, 12.0, "Хруст суставов", "Joints creak")
add("enemy.bones", enemy_bones, "tick", 4, 1.0, 10.0, "Щёлкают кости", "Bones click")
add("enemy.clang", enemy_clang, "loud", 3, 0.8, 24.0, "Удар по металлу", "Metal clangs")
add("enemy.swish", enemy_swish, "soft", 3, 1.0, 10.0, "Взмах", "A swing")
add("enemy.cloth", enemy_cloth, "soft", 3, 0.8, 8.0, "Шорох ткани", "Cloth rustles")
add("enemy.sniff", enemy_sniff, "soft", 2, 1.0, 12.0, "Что-то принюхивается", "Something sniffs")
add("enemy.growl", enemy_growl, "mid", 3, 0.9, 20.0, "Рычание", "A growl")
add("enemy.hiss", enemy_hiss, "mid", 3, 0.8, 16.0, "Шипение", "A hiss")
add("enemy.windup", enemy_windup, "mid", 3, 0.9, 12.0, "Замах", "A wind-up")
add("enemy.hit", enemy_hit, "loud", 3, 0.9, 16.0, "Удар", "A blow lands")
add("enemy.grab", enemy_grab, "mid", 2, 1.0, 12.0, "Захват", "Someone is grabbed")
add("enemy.throw", enemy_throw, "mid", 2, 1.0, 14.0, "Бросок", "Someone is thrown")
add("enemy.stun", enemy_stun, "mid", 2, 0.9, 14.0, "Враг оглушён", "An enemy reels")
add("enemy.sheet", enemy_sheet, "soft", 2, 1.0, 10.0, "Кто-то заглядывает под койку", "Someone looks under a cot")
add("listener.click", listener_click, "mid", 3, 1.0, 20.0, "Слухач щёлкает", "The Listener clicks")
add("whisperer.steal", whisperer_steal, "soft", 2, 1.0, 8.0, "Что-то выхватили из рук", "Something is snatched away")


# --- Stage 16: the foundry «Ржавчина» ----------------------------------------------------------------------------

def foundry_shovel(rng, variant):
    """A shovel into a heap of coal, the coal into a tin bucket: stones rattle on tin."""
    scoop = S(of(variant, "stone/pebbles_1", "stone/pebbles_2", "stone/pebbles_1"), -3.0 - variant, start=of(variant, 0.0, 0.0, 0.05), length=0.4)
    tin = S(of(variant, "can/clatter_1", "can/clatter_2", "can/clatter_3"), -6.0, -8.0, length=0.6)
    return room(sl.mix(scoop, (tin, 0.25), (S("metal/blade_1", -9.0, -14.0, length=0.3), 0.05)), rng, 0.5, 0.16)


def foundry_coal(rng, variant):
    """Coal tipped into a firebox: stones on iron, the door's clang, the fire answering with a breath."""
    coal = sl.mix(S(of(variant, "stone/pebbles_2", "stone/fall_4", "stone/pebbles_1"), -4.0, length=0.45), (S("stone/fall_1", -6.0, -6.0, length=0.8), 0.06))
    door = S(of(variant, "metal/heavy_1", "metal/heavy_2", "metal/heavy_3"), -5.0, -6.0, length=0.8)
    roar = sl.lowpass(S("fan/furnace", -3.0, -8.0, start=float(rng.uniform(0.5, 3.0)), length=1.4, tail=0.6), 2200.0)
    return hall(sl.mix(door, (coal, 0.08), (roar, 0.3), weight(-5.0, -10.0)), rng, 1.4, 0.24)


def foundry_bucket(rng, variant):
    """A full bucket swinging at a walk: its handle and the coal shifting in it."""
    clank = S(of(variant, "can/dent_1", "can/drop", "can/pluck", "can/dent_1"), -4.0 + variant * 0.5, -2.0, length=0.35)
    shift = S("stone/pebbles_1", -5.0, -12.0, start=float(rng.uniform(0.0, 0.1)), length=0.3)
    return room(sl.mix(clank, (shift, 0.03)), rng, 0.4, 0.12)


def foundry_fire(rng, variant):
    """A firebox catching: a whump of air, then the roar of the draft."""
    whump = sl.lowpass(S("wind/roaring", -4.0, start=0.5, length=0.5, tail=0.3), 900.0)
    roar = S("fan/furnace", -2.0, start=0.2, length=2.6, tail=1.0)
    return hall(sl.mix(weight(-6.0, -4.0, hard=True), (whump, 0.0), (roar * sl.env_points(len(roar), [(0, 0), (0.4, 1), (2.6, 0.6)]), 0.15)), rng, 1.8, 0.3)


def foundry_whistle(rng, variant):
    """«Гудок»: the plant's steam whistle — a low brass chord blown hard through steam, rising and holding."""
    chord = sl.mix(S("trombone/sus_as1", -5.0, -2.0, length=3.4, tail=1.0), (S("tuba/sus_ds1", -2.0, -4.0, length=3.4, tail=1.0), 0.05),
                   (S("trombone/sus_d2", -5.0, -6.0, length=3.2, tail=1.0), 0.1))
    chord = sl.saturate(chord, 1.6) * sl.env_points(len(chord), [(0, 0), (0.35, 1), (2.8, 1), (3.4, 0)])
    hiss = sl.highpass(S("fan/blower", 0.0, -6.0, start=2.0, length=3.4, tail=1.0), 2500.0)
    return sl.reverb(sl.mix(chord, (hiss, 0.0)), 3.2, 0.5, rng, bright=0.35, predelay=0.05, size=2.4)


def foundry_crane(rng, variant):
    """The crane's motor and its chains: a hum under the rattle."""
    hum = sl.mix(sl.lowpass(S("machine/rolling", -6.0, -4.0, start=float(rng.uniform(0.0, 0.3)), length=0.6, tail=0.2), 1400.0),
                 (sl.lowpass(S("fan/large", -5.0, -10.0, start=float(rng.uniform(1.0, 18.0)), length=0.6, tail=0.2), 500.0), 0.0))
    chain = S(of(variant, "metal/chain_1", "metal/chain_2", "metal/chain_3"), -4.0, -6.0, length=0.6)
    return hall(sl.mix(hum, (chain, 0.05)), rng, 1.2, 0.22)


def foundry_hook(rng, variant):
    """The hook taken: iron into an eye, the chains go taut."""
    return hall(sl.mix(S(of(variant, "metal/heavy_0", "metal/medium_2"), -4.0, length=0.7), (S("metal/chain_2", -3.0, -6.0, length=0.8), 0.1)), rng, 1.2, 0.22)


def foundry_flask(rng, variant):
    """A flask of the mould set down in the pit: cast iron on sand, heavy."""
    return hall(sl.mix(S(of(variant, "metal/bfh_fall_2", "metal/bfh_fall_3"), -6.0, length=1.0), weight(-7.0, -4.0, hard=True),
                       (S("stone/fall_1", -5.0, -10.0, length=0.6), 0.03)), rng, 1.6, 0.28)


def foundry_roar(rng, variant):
    """The cupola before the tap: the blast rises to a roar."""
    roar = S("fan/furnace", -4.0, start=float(rng.uniform(0.2, 2.0)), length=2.0, tail=0.6)
    roar = roar * sl.env_points(len(roar), [(0, 0.2), (1.6, 1), (2.0, 0.7)])
    return hall(sl.mix(sl.lowpass(roar, 3000.0), (sl.lowpass(S("wind/roaring", -5.0, -6.0, start=1.0, length=2.0, tail=0.6), 700.0), 0.0)), rng, 1.8, 0.3)


def foundry_signal(rng, variant):
    """The signal over the tap hole: a bell struck twice."""
    ring = S("bell/small_1", -7.0, length=1.2, tail=0.5)
    return hall(sl.mix(ring, (S("bell/small_1", -7.0, -3.0, length=1.2, tail=0.5), 0.35)), rng, 1.6, 0.3)


def foundry_pour(rng, variant):
    """Molten iron poured: a seething rush, sparks spitting on the floor."""
    rush = sl.lowpass(S("fan/blower", -6.0, start=0.5, length=2.4, tail=0.8), 2600.0)
    hiss = sl.bandpass(S("air/hiss_1", -3.0, -6.0, length=2.4, tail=0.8), 1500.0, 7000.0)
    sparks = sl.highpass(S("metal/nails_2", 4.0, -12.0, length=1.4), 3000.0)
    return hall(sl.mix(rush, (hiss, 0.1), (sparks, 0.4)), rng, 1.6, 0.25)


def foundry_splash(rng, variant):
    """Metal splashed where it should not be: a slap of liquid fire and a hiss in the face."""
    slap = sl.saturate(sl.mix(S("body/slap_2", -6.0), weight(-4.0, -6.0, hard=True)), 1.6)
    hiss = sl.bandpass(S("air/hiss_1", -2.0, -2.0, length=1.4, tail=0.6), 1200.0, 8000.0)
    return hall(sl.mix(slap, (hiss, 0.05), (S("metal/nails_3", 3.0, -10.0, length=0.8), 0.1)), rng, 1.4, 0.25)


def foundry_steam(rng, variant):
    """Steam out of an open valve: a hard hiss with the pipe's tremble in it."""
    hiss = sl.bandpass(S("air/hiss_1", -4.0 - variant, start=of(variant, 0.0, 0.2, 0.35), length=2.0, tail=0.8), 600.0, 9000.0)
    hiss = hiss * sl.env_points(len(hiss), [(0, 0), (0.15, 1), (1.8, 0.8), (2.2, 0.3)])
    return hall(sl.mix(hiss, (sl.lowpass(S("fan/blower", -8.0, -12.0, length=2.2, tail=0.8), 400.0), 0.0)), rng, 1.4, 0.25)


def foundry_valve(rng, variant):
    """A valve wheel turned: the screech of a dry stem."""
    return room(sl.mix(S(of(variant, "metal/ratchet_harsh_1", "metal/ratchet_harsh_2"), -6.0, -2.0, length=0.6), (S("metal/hinge_1", -3.0, -6.0, length=0.6), 0.1)),
                rng, 0.5, 0.15)


def foundry_pipe(rng, variant):
    """A knock on a steam pipe: the clang runs away down the line."""
    knock = S(of(variant, "metal/vs_hit_2", "metal/vs_hit_5", "metal/vs_hit_9"), -3.0, length=0.9, tail=0.5)
    ring = sl.resonate(knock, 420.0 + 40 * variant, 18.0, 0.6)
    return sl.reverb(sl.mix(knock, (ring, 0.0)), 2.6, 0.45, rng, bright=0.45, predelay=0.03, size=2.2)


def foundry_belt(rng, variant):
    """The belts start: a clunk, then the rumble of the rollers."""
    rumble = sl.mix(sl.lowpass(S("fan/large", -4.0, start=2.0, length=2.2, tail=0.8), 900.0), (sl.lowpass(S("machine/rolling", -4.0, -4.0, length=1.0), 1800.0), 0.2))
    return hall(sl.mix(S("metal/heavy_4", -6.0, -4.0, length=0.6), (rumble * sl.env_points(len(rumble), [(0, 0), (0.6, 1), (2.2, 0.7)]), 0.15)), rng, 1.6, 0.25)


def foundry_burn(rng, variant):
    """Skin too near the fire: a sizzle and a sharp breath in."""
    sizzle = sl.bandpass(S("air/hiss_2", 2.0, -6.0, start=0.1, length=0.7, tail=0.3), 2500.0, 9000.0)
    return room(sl.mix(S(of(variant, "man/hurt_1", "man/hurt_2"), -2.0, -2.0), (sizzle, 0.0)), rng, 0.4, 0.15)


add("foundry.shovel", foundry_shovel, "mid", 3, 1.0, 16.0, "Уголь в ведро", "Coal into a bucket")
add("foundry.coal", foundry_coal, "loud", 3, 1.0, 24.0, "Уголь в топку", "Coal into the firebox")
add("foundry.bucket", foundry_bucket, "mid", 4, 0.9, 12.0, "Гремит ведро", "A bucket clanks")
add("foundry.fire", foundry_fire, "loud", 1, 1.0, 32.0, "Топка разгорелась", "The firebox catches")
add("foundry.whistle", foundry_whistle, "loud", 1, 1.0, 96.0, "Заводской гудок", "The factory whistle")
add("foundry.crane", foundry_crane, "mid", 3, 0.9, 20.0, "Гудит кран", "The crane hums")
add("foundry.hook", foundry_hook, "mid", 2, 1.0, 16.0, "Крюк зацеплен", "The hook is on")
add("foundry.flask", foundry_flask, "loud", 2, 1.0, 24.0, "Деталь легла в форму", "A flask is set down")
add("foundry.roar", foundry_roar, "loud", 2, 1.0, 32.0, "Ревёт вагранка", "The cupola roars")
add("foundry.signal", foundry_signal, "mid", 1, 1.0, 24.0, "Сигнал у летка", "The signal at the tap")
add("foundry.pour", foundry_pour, "loud", 1, 1.0, 32.0, "Льётся металл", "Molten metal pours")
add("foundry.splash", foundry_splash, "loud", 2, 1.0, 24.0, "Металл плеснул!", "Molten metal splashes!")
add("foundry.steam", foundry_steam, "mid", 3, 1.0, 20.0, "Шипит пар", "Steam hisses")
add("foundry.valve", foundry_valve, "mid", 2, 1.0, 12.0, "Скрипит вентиль", "A valve screeches")
add("foundry.pipe", foundry_pipe, "loud", 3, 1.0, 24.0, "Стук по трубе", "A knock on a pipe")
add("foundry.belt", foundry_belt, "mid", 1, 1.0, 32.0, "Пошли конвейеры", "The belts start")
add("foundry.burn", foundry_burn, "mid", 2, 1.0, 10.0, "Ожог", "A burn")


# --- Stage 17: the archive «Тишина» ------------------------------------------------------------------------------

def archive_board(rng, variant):
    """A risen board of the parquet under a heel: old wood groans, and the empty hall gives it back."""
    groan = S(of(variant, "creak/slow", "creak/pier", "creak/door", "creak/screws"), of(variant, -2.0, -4.0, -3.0, -5.0), -1.0,
              start=of(variant, 0.15, 0.4, 0.1, 0.2), length=0.75, tail=0.25)
    knock = S(of(variant, "wood/thing_1", "wood/thing_2", "wood/thing_3"), -6.0, -8.0, length=0.3)
    return hall(sl.mix(peak(groan, -2.0), (knock, 0.02)), rng, 1.5, 0.28)


def archive_board_soft(rng, variant):
    """The same board under a sole put down slowly: a tick and a long thin creak."""
    creep = peak(S(of(variant, "creak/slow", "creak/hinge_d", "creak/pier"), of(variant, 1.0, -5.0, -1.0), start=of(variant, 0.6, 0.1, 0.9), length=0.55, tail=0.25), -5.0)
    return room(dark(creep, 3500.0), rng, 0.5, 0.18)


def archive_book(rng, variant):
    """A book with a clapper: the spring lets go, the covers bang like a slat, pages after them."""
    bang = sl.mix(S(of(variant, "perc/slapstick1", "perc/slapstick2", "perc/slapstick3"), -3.0, length=0.6), (S("paper/book_close", -4.0, -2.0, length=0.6), 0.0),
                  weight(-2.0, -8.0, hard=True))
    spring = S(of(variant, "metal/spring_1", "metal/spring_2", "metal/spring_1"), 2.0 + variant, -10.0, length=0.5)
    pages = S(of(variant, "paper/book_flip_1", "paper/book_flip_2", "paper/book_flip_3"), -1.0, -9.0, length=0.6)
    return hall(sl.mix(bang, (spring, 0.01), (pages, 0.12)), rng, 1.6, 0.3)


def archive_book_drop(rng, variant):
    """She leaves a book on the floor: a cover on wood, no more."""
    return room(sl.mix(S("paper/book_place_1", of(variant, -3.0, -5.0), length=0.5), (S(of(variant, "paper/soft_tap", "paper/tap_1"), -4.0, -6.0, length=0.3), 0.05)), rng, 0.4, 0.14)


def archive_capsule(rng, variant):
    """
    A capsule of the pneumatic post: the brass flap, the valve lets the pressure in, and the case howls away down the tube,
    knocking at every bend, farther and farther — the whole archive hears where it went from.
    """
    flap = sl.mix(S("door/latch", -3.0, -2.0, length=0.3), (S("metal/medium_1", -2.0, -8.0, length=0.4), 0.05))
    blast = sl.bandpass(S("air/hiss_1", -5.0, length=1.6, tail=0.6), 500.0, 8000.0)
    howl = sl.resonate(sl.bandpass(S("fan/blower", 0.0, start=1.0, length=3.2, tail=1.4), 200.0, 3000.0), 310.0, 14.0, 0.7)
    howl = howl * sl.env_points(len(howl), [(0, 0), (0.25, 1), (1.4, 0.7), (3.2, 0)])
    bends = [(S(of(i, "metal/vs_hit_5", "metal/vs_hit_9", "metal/vs_hit_2"), 3.0 - i, -7.0 - 3.5 * i, length=0.6, tail=0.3), 0.75 + 0.42 * i) for i in range(4)]
    return sl.reverb(sl.mix(flap, (blast, 0.12), (peak(howl, -4.0), 0.15), *bends), 3.0, 0.42, rng, bright=0.4, predelay=0.03, size=2.4)


def archive_case(rng, variant):
    """A file pulled out of a tight shelf: cardboard on cardboard, the string on its tag."""
    pull = S(of(variant, "hand/rummage_1", "hand/rummage_3", "hand/rummage_4"), -2.0, -2.0, length=0.6, tail=0.2)
    return room(sl.mix(pull, (S("paper/riffle_2", -2.0, -8.0, length=0.6), 0.1)), rng, 0.4, 0.12)


def archive_drawer(rng, variant):
    """A long drawer of cards pulled right out, the cards leaning over in it."""
    slide = S("wood/drawer_move", of(variant, -2.0, -4.0), length=0.8, tail=0.2)
    return room(sl.mix(slide, (S(of(variant, "paper/riffle_2", "paper/flutter_3"), 1.0, -7.0, length=0.6), 0.35)), rng, 0.5, 0.15)


def archive_drawer_shut(rng, variant):
    """The wrong drawer: run back and slammed."""
    slide = S("wood/drawer_move", of(variant, 1.0, -1.0, 2.0), -5.0, length=0.35)
    slam = sl.mix(S(of(variant, "wood/slam_1", "wood/slam_2", "wood/slam_3"), -3.0, length=0.6), weight(-3.0, -8.0, hard=True))
    return hall(sl.mix(slide, (slam, 0.28)), rng, 1.3, 0.24)


def archive_lamp(rng, variant):
    """The pull chain of a brass lamp."""
    return room(sl.mix(S(of(variant, "hand/switch_4", "hand/switch_7"), 1.0, -2.0), (S("metal/keys_2", 4.0, -18.0, length=0.2), 0.02)), rng, 0.3, 0.1)


def archive_page(rng, variant):
    """A slip of paper taken off a table and turned to the light."""
    return room(S(of(variant, "paper/page_1", "paper/page_2", "paper/page_3"), -1.0, length=0.7, tail=0.2), rng, 0.4, 0.12)


def archive_post_ready(rng, variant):
    """The line has its pressure again: the little bell of the station."""
    return hall(sl.mix(S("bell/small_2", -5.0, -4.0, length=1.4, tail=0.6), (S("door/click", 0.0, -8.0, length=0.2), 0.0)), rng, 1.4, 0.26)


def archive_rack_creak(rng, variant):
    """A rack on a broken post begins to go: cracks running up the wood, the iron complaining."""
    cracks = [(S(f"wood/crack_{1 + (variant + i) % 4}", -4.0 - i, -5.0 + 1.5 * i, length=0.5), 0.28 * i) for i in range(4)]
    iron = peak(S(of(variant, "creak/pier", "creak/slow"), -7.0, length=1.4, tail=0.4), -4.0)
    return hall(sl.mix(iron, *cracks), rng, 1.4, 0.24)


def archive_rack_fall(rng, variant):
    """It comes down: tons of files, boards breaking, sheets settling long after it."""
    wood = sl.mix(S(of(variant, "wood/bfh_break_1", "wood/bfh_break_3"), -5.0, length=1.2, tail=0.4), (S(of(variant, "wood/fall_2", "wood/fall_4"), -5.0, -2.0, length=1.2, tail=0.4), 0.12),
                  (S("wood/break_2", -6.0, -3.0, length=1.0), 0.3))
    iron = S(of(variant, "metal/fall_1", "metal/fall_2"), -5.0, -4.0, length=1.4, tail=0.5)
    books = [(S("paper/book_place_1", -4.0 - i % 3, -6.0 - i, length=0.4), 0.35 + 0.13 * i) for i in range(6)]
    paper = S("paper/flutter_3", -2.0, -10.0, length=1.2, tail=0.5)
    return hall(sl.mix(wood, (iron, 0.08), weight(-8.0, 0.0, hard=True), (weight(-6.0, -3.0, hard=True), 0.22), *books, (paper, 1.0)), rng, 2.2, 0.32)


def archive_rail(rng, variant):
    """A carriage goes its step over the rails: iron wheels grind, the shelves shiver."""
    grind = sl.lowpass(S("machine/rolling", -5.0 - variant * 0.5, start=float(rng.uniform(0.0, 0.3)), length=0.75, tail=0.2), 2600.0)
    howl = peak(S(of(variant, "metal/hinge_1", "metal/brake_3", "metal/hinge_2", "scrape/unpleasant_3"), -8.0 + variant, length=0.7, tail=0.25), -8.0)
    shiver = S(of(variant, "metal/plate_light_0", "metal/plate_light_2", "metal/plate_light_3"), -4.0, -14.0, length=0.4)
    return hall(sl.mix(grind, (howl, 0.05), (shiver, 0.2), weight(-7.0, -12.0)), rng, 1.6, 0.26)


def archive_rail_stop(rng, variant):
    """Something is in the way: the carriage knocks against it and rolls back."""
    return hall(sl.mix(S(of(variant, "metal/heavy_1", "metal/heavy_4"), -5.0, -2.0, length=0.7), (S("metal/chain_3", -4.0, -10.0, length=0.5), 0.08)), rng, 1.4, 0.24)


def archive_wheel(rng, variant):
    """The big wheel at the end of a carriage: a pawl over its ratchet, the chain taking up."""
    return hall(sl.mix(S(of(variant, "metal/ratchet_3", "metal/ratchet_harsh_3"), -5.0, -3.0, length=0.8, tail=0.2), (S("metal/chain_grind_loop", -4.0, -9.0, length=0.8, tail=0.3), 0.15)),
                rng, 1.1, 0.2)


add("archive.board", archive_board, "mid", 4, 1.0, 18.0, "Скрипит половица", "A floorboard creaks")
add("archive.board_soft", archive_board_soft, "soft", 3, 1.0, 9.0, "Тихо скрипит половица", "A floorboard creaks softly")
add("archive.book", archive_book, "loud", 3, 1.0, 24.0, "Хлопает книга-шумелка!", "A clapper book bangs!")
add("archive.book_drop", archive_book_drop, "soft", 2, 1.0, 12.0, "Книгу положили на пол", "A book is laid on the floor")
add("archive.capsule", archive_capsule, "loud", 1, 1.0, 64.0, "Воет пневмопочта", "The pneumatic post howls")
add("archive.case", archive_case, "soft", 3, 1.0, 8.0, "Дело вынули с полки", "A file is taken off the shelf")
add("archive.drawer", archive_drawer, "mid", 2, 1.0, 12.0, "Выдвинут ящик каталога", "A catalogue drawer slides out")
add("archive.drawer_shut", archive_drawer_shut, "mid", 3, 1.0, 18.0, "Хлопнул ящик каталога", "A catalogue drawer slams")
add("archive.lamp", archive_lamp, "soft", 2, 1.0, 8.0, "Щёлкает лампа", "A lamp clicks")
add("archive.page", archive_page, "soft", 3, 1.0, 8.0, "Шелестит листок", "A slip of paper rustles")
add("archive.post_ready", archive_post_ready, "mid", 1, 1.0, 32.0, "Звонок: пневмопочта готова", "A bell: the post is ready")
add("archive.rack_creak", archive_rack_creak, "loud", 2, 1.0, 28.0, "Стеллаж трещит!", "A rack is cracking!")
add("archive.rack_fall", archive_rack_fall, "loud", 2, 1.0, 64.0, "Рухнул стеллаж", "A rack comes down")
add("archive.rail", archive_rail, "loud", 4, 1.0, 32.0, "Едет стеллаж", "A carriage rolls")
add("archive.rail_stop", archive_rail_stop, "mid", 2, 1.0, 24.0, "Стеллаж упёрся", "The carriage is blocked")
add("archive.wheel", archive_wheel, "mid", 2, 1.0, 16.0, "Скрежещет штурвал", "The wheel grates")


# --- The interface ----------------------------------------------------------------------------------------------

def ui_ping(rng, variant):
    """A mark for the team: one knock of wood on wood, somewhere in the room."""
    return sl.reverb(S("perc/claves_mf", -7.0, length=0.3), 1.2, 0.35, rng, bright=0.5, size=1.0)


def ui_stamp(rng, variant):
    """The rating stamped onto the form."""
    return sl.mix(S("paper/book_place_1", -5.0), weight(-1.0, -4.0, hard=True), (S("paper/flutter_3", -2.0, -12.0, length=0.4), 0.08))


def ui_mic(rng, variant):
    """The microphone hears you: one small tick in the ear."""
    return sl.highpass(S("paper/pencil_2", 3.0, length=0.06), 1000.0)


add("ui.ping", ui_ping, "soft", 1, 1.0, 0.0, "Метка", "A mark is placed")
add("ui.stamp", ui_stamp, "loud", 1, 0.9, 0.0, "Штамп", "A stamp")
add("ui.mic", ui_mic, "tick", 1, 1.0, 0.0)
