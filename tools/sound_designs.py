"""The sounds of the mod (stage 10): what each one is made of.

Every sound is a function `(rng, variant) -> samples` built of the bricks of tools/soundlib.py, and a line of the
catalog (`SOUNDS`) that says how loud it is, how far it carries and what its subtitle is. tools/gen_sounds.py renders
the catalog into `assets/polnoch/sounds/**.ogg`, `sounds.json` and the catalog the game reads; the music, the accents
and the hum of the building are in tools/sound_music.py, the voices in tools/voice_lines.py.

The rule of the building (ClientAtmosphere): a sound that tells the player something — a step, a door, glass — is never
used as decoration, and a sound of the same kind always means the same thing.
"""

from __future__ import annotations

import math
from dataclasses import dataclass, field
from typing import Callable

import numpy as np

import soundlib as sl
from soundlib import SR, samples

Maker = Callable[[np.random.Generator, int], np.ndarray]


@dataclass(frozen=True)
class Sound:
    """
    A sound event of the mod.

    name      the event without its namespace: "door.open" is polnoch:door.open, its files sounds/door/open_<n>.ogg
    make      draws variant n; None for an event that only points at other sounds (`files`, `vanilla`)
    kind      how loud its files are made (soundlib.LOUDNESS)
    variants  how many files it has (the game picks one at random)
    volume    how loud the game plays it (the `volume` of sounds.json)
    reach     how far it is heard, blocks (the `attenuation_distance` of sounds.json and the range of the event on the
              server); 0 — it is not in the world (music, accents, the interface)
    ru, en    its subtitle (the game's own subtitles); None — no subtitle
    files     another event whose files this one plays (footsteps of one floor at three gaits)
    vanilla   sounds of the game it points at instead of files: (event, volume, pitch)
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
    vanilla: tuple[tuple[str, float, float], ...] = ()
    stream: bool = False
    pitch: float = 1.0


SOUNDS: list[Sound] = []


def add(name: str, make: Maker | None, kind: str = "mid", variants: int = 1, volume: float = 1.0, reach: float = 16.0,
        ru: str | None = None, en: str | None = None, **more) -> None:
    SOUNDS.append(Sound(name, make, kind, variants, volume, reach, ru, en, **more))


# --- Common parts ----------------------------------------------------------------------------------------------

def room(x: np.ndarray, rng: np.random.Generator, size: float = 0.35, wet: float = 0.12) -> np.ndarray:
    """A touch of a tiled room on a dry sound, so that it does not sound glued to the ear."""
    return sl.reverb(x, 0.25 + size, wet, rng, bright=0.55, size=size)


def thud(rng: np.random.Generator, freq: float = 80.0, seconds: float = 0.22, noise: float = 0.4, cutoff: float = 500.0) -> np.ndarray:
    """A dull blow: a low tone that drops, and a little muffled noise."""
    n = samples(seconds)
    tone = sl.sine(sl.glide(n, freq * 1.9, freq * 0.75, 0.45), n) * sl.env_exp(n, seconds * 0.7, 0.0015)
    hit = sl.lowpass(sl.white(n, rng), cutoff) * sl.env_exp(n, seconds * 0.35, 0.001)
    return tone + noise * hit / (np.max(np.abs(hit)) + 1e-9)


def rustle(rng: np.random.Generator, seconds: float, low: float = 900.0, high: float = 7000.0, rate: float = 22.0) -> np.ndarray:
    """Cloth: noise with a restless loudness."""
    n = samples(seconds)
    gate = sl.smooth_random(n, rng, rate) ** 2.2
    return sl.bandpass(sl.pink(n, rng), low, high) * gate * sl.env_bell(n, 0.45, 0.3)


def whoosh(rng: np.random.Generator, seconds: float, low: float = 300.0, peak: float = 1800.0, width: float = 900.0) -> np.ndarray:
    """Something swung through the air: a band of noise that rises and falls."""
    n = samples(seconds)
    shape = sl.env_bell(n, 0.5, 0.22)
    return sl.band_noise(n, rng, low + (peak - low) * shape, width) * shape


def beep(freq: float, seconds: float, rng: np.random.Generator, harmonics: float = 0.35, t60: float | None = None) -> np.ndarray:
    """An electronic beep of old equipment: a sine with some square in it, switched on and off softly."""
    n = samples(seconds)
    tone = sl.sine(freq, n) + harmonics * sl.square(freq, n, 6)
    env = sl.env_exp(n, t60, 0.004) if t60 else sl.fade(np.ones(n), 0.004, 0.012)
    return sl.saturate(tone * env, 1.4)


def relay(rng: np.random.Generator, pitch: float = 1.0) -> np.ndarray:
    """A relay or a latch: a hard metal tick and a tiny clack after it."""
    first = sl.strike(sl.modes_of(2300.0 * pitch, sl.BAR[:4], 0.03, rng, damping=0.3), 0.06, rng, hardness=0.9)
    second = sl.strike(sl.modes_of(1500.0 * pitch, sl.BAR[:3], 0.05, rng), 0.08, rng, hardness=0.7, thump=0.5, thump_freq=160.0)
    return sl.mix(first, (0.6 * second, 0.018 + rng.uniform(0.0, 0.008)))


def sheet(rng: np.random.Generator, base: float, t60: float, hardness: float, seconds: float | None = None, thump: float = 0.0) -> np.ndarray:
    """Sheet metal struck: a locker door, a gurney, a duct."""
    modes = sl.modes_of(base, sl.PLATE, t60, rng, tilt=0.86, spread=0.04, damping=0.5)
    return sl.strike(modes, seconds or t60 * 1.2, rng, hardness, thump, base * 0.45)


def wood_knock(rng: np.random.Generator, base: float = 180.0, t60: float = 0.12, hardness: float = 0.5, thump: float = 0.6) -> np.ndarray:
    modes = sl.modes_of(base, sl.WOOD, t60, rng, tilt=0.7, spread=0.05, damping=0.6)
    return sl.strike(modes, max(0.12, t60 * 1.6), rng, hardness, thump, base * 0.5)


def glass_tink(rng: np.random.Generator, base: float | None = None, t60: float = 0.09) -> np.ndarray:
    base = base or rng.uniform(2600.0, 6200.0)
    return sl.strike(sl.modes_of(base, sl.GLASS, t60, rng, tilt=0.6, spread=0.03), t60 * 1.4, rng, hardness=0.95)


def hinge(rng: np.random.Generator, seconds: float, start: float, end: float, metal: bool = False) -> np.ndarray:
    """The creak of a hinge: wood groans low, a thin steel door squeals."""
    n = samples(seconds)
    pitch = sl.glide(n, start, end, rng.uniform(0.6, 1.4)) * (1.0 + 0.08 * sl.smooth_random(n, rng, 9.0, -1.0, 1.0))
    if metal:
        res = [(rng.uniform(850, 1050), 14, 1.0), (rng.uniform(1900, 2400), 18, 0.9), (rng.uniform(3500, 4200), 20, 0.7),
               (rng.uniform(5000, 5800), 16, 0.4)]
    else:
        res = [(rng.uniform(420, 560), 9, 1.0), (rng.uniform(950, 1250), 11, 0.8), (rng.uniform(2000, 2600), 12, 0.45)]
    out = sl.creak(seconds, rng, pitch, res, jitter=0.14 if metal else 0.2, roughness=0.6)
    return out * sl.smooth_random(n, rng, 7.0, 0.35, 1.0) * sl.fade(np.ones(n), 0.03, 0.08)


def spark(rng: np.random.Generator, seconds: float, density: float = 140.0) -> np.ndarray:
    """An electric arc: harsh noise chopped at random, with crackles."""
    n = samples(seconds)
    chop = (sl.smooth_random(n, rng, density, 0.0, 1.0) > 0.52).astype(float)
    arc = sl.bandpass(sl.white(n, rng), 1800.0, 9000.0) * sl.lowpass(chop, 3000.0)
    crackle = np.zeros(n)
    for _ in range(int(seconds * 60)):
        crackle[rng.integers(0, n)] = rng.uniform(-1.0, 1.0)
    crackle = sl.highpass(crackle, 2500.0) * 6.0
    buzz = 0.25 * sl.saturate(sl.sine(100.0, n) + 0.5 * sl.sine(50.0, n), 3.0)
    return (arc + crackle + buzz) * sl.env_points(n, [(0, 1.0), (seconds * 0.7, 0.7), (seconds, 0.0)])


# --- Footsteps (the player's, by what is under the feet) --------------------------------------------------------

def step_plain(rng: np.random.Generator, variant: int) -> np.ndarray:
    """A shoe on tile or concrete: the heel, then the sole."""
    heel = thud(rng, rng.uniform(95, 125), 0.11, 0.9, rng.uniform(1400, 2200))
    tick = 0.35 * sl.click(rng, rng.uniform(1700, 2600), 0.008, 0.9)
    sole_n = samples(0.07)
    sole = sl.bandpass(sl.pink(sole_n, rng), 700.0, 3800.0) * sl.env_exp(sole_n, 0.05, 0.006)
    out = sl.mix(heel, tick, (0.45 * sole, rng.uniform(0.055, 0.085)))
    return room(out, rng, 0.2, 0.14)


def step_carpet(rng: np.random.Generator, variant: int) -> np.ndarray:
    """A shoe on carpet: a soft press, no click."""
    n = samples(0.16)
    press = sl.lowpass(sl.pink(n, rng), rng.uniform(900, 1400)) * sl.env_exp(n, 0.1, 0.012)
    return sl.mix(0.8 * thud(rng, rng.uniform(70, 90), 0.13, 0.2, 300.0), press, (0.4 * rustle(rng, 0.09, 600, 3000), 0.05))


def step_metal(rng: np.random.Generator, variant: int) -> np.ndarray:
    """A shoe on a grate or a steel plate: it rings and rattles."""
    plate = sheet(rng, rng.uniform(260, 420), rng.uniform(0.25, 0.4), 0.75, 0.45, thump=0.5)
    rattle = sl.scatter(0.14, rng, lambda r: 0.5 * sl.click(r, r.uniform(2500, 5200), 0.01, 0.4), 4, spread=1.5, gain_fall=0.6)
    return room(sl.mix(plate, (rattle, 0.03)), rng, 0.3, 0.12)


def step_glass(rng: np.random.Generator, variant: int) -> np.ndarray:
    """A shoe on a glass floor: a hard knock with a high ring in it."""
    knock = thud(rng, rng.uniform(130, 160), 0.09, 0.7, 2600.0)
    ringing = 0.5 * sl.strike(sl.modes_of(rng.uniform(1500, 2100), sl.GLASS, 0.16, rng), 0.22, rng, hardness=0.85)
    return room(sl.mix(knock, ringing), rng, 0.2, 0.1)


def step_water(rng: np.random.Generator, variant: int) -> np.ndarray:
    """A shoe in a puddle: a slap and a few bubbles."""
    n = samples(0.22)
    slap = sl.bandpass(sl.white(n, rng), 500.0, 5200.0) * sl.env_exp(n, 0.12, 0.004)
    bubbles = np.zeros(n)
    for _ in range(rng.integers(3, 6)):
        length = samples(rng.uniform(0.02, 0.045))
        start = rng.integers(samples(0.01), n - length)
        f0 = rng.uniform(350, 800)
        bubbles[start:start + length] += sl.sine(sl.glide(length, f0, f0 * rng.uniform(1.6, 2.6)), length) * np.hanning(length)
    return room(sl.mix(slap, 0.7 * bubbles, 0.4 * thud(rng, 90, 0.1, 0.2)), rng, 0.25, 0.1)


def step_shards(rng: np.random.Generator, variant: int) -> np.ndarray:
    """A shoe on broken glass: it crunches — the loudest floor there is."""
    crunch = sl.scatter(0.2, rng, lambda r: glass_tink(r, t60=r.uniform(0.02, 0.06)), int(rng.integers(14, 22)), spread=1.6, gain_fall=0.5)
    n = samples(0.16)
    grit = sl.bandpass(sl.white(n, rng), 2500.0, 11000.0) * sl.smooth_random(n, rng, 60.0) ** 2 * sl.env_exp(n, 0.12, 0.003)
    return room(sl.mix(crunch, 0.5 * grit, 0.5 * thud(rng, 110, 0.09, 0.4)), rng, 0.2, 0.1)


STEP_RU = {"plain": "Шаги", "carpet": "Шаги по ковру", "metal": "Шаги по железу", "glass": "Шаги по стеклу", "water": "Шаги по воде",
           "shards": "Хруст битого стекла"}
STEP_EN = {"plain": "Footsteps", "carpet": "Footsteps on carpet", "metal": "Footsteps on metal", "glass": "Footsteps on glass",
           "water": "Footsteps in water", "shards": "Broken glass crunches"}
# How loud a floor is beside tile, as the noise of the round has it (balance: carpet ×0.5, metal ×1.5, glass ×1.3, water ×1.5).
STEP_GAIN = {"plain": 1.0, "carpet": 0.6, "metal": 1.25, "glass": 1.15, "water": 1.2, "shards": 1.4}
# The three gaits: how loud the game plays the step and how far it carries (the noise of the round: 2, 6 and 14 blocks).
GAITS = {"sneak": (0.22, 5.0), "walk": (0.6, 10.0), "run": (1.0, 16.0)}

for _surface, _maker in (("plain", step_plain), ("carpet", step_carpet), ("metal", step_metal), ("glass", step_glass), ("water", step_water),
                         ("shards", step_shards)):
    add(f"step.{_surface}", _maker, "soft", variants=5, volume=min(1.0, STEP_GAIN[_surface]), reach=16.0, ru=STEP_RU[_surface],
        en=STEP_EN[_surface])
    for _gait, (_volume, _reach) in GAITS.items():
        add(f"step.{_surface}.{_gait}", None, "soft", volume=min(1.0, _volume * STEP_GAIN[_surface]), reach=_reach * min(1.5, STEP_GAIN[_surface]),
            ru=STEP_RU[_surface], en=STEP_EN[_surface], files=f"step.{_surface}")


# --- The body ---------------------------------------------------------------------------------------------------

def body_land(rng, variant):
    """Both feet down after a jump or a vault."""
    return room(sl.mix(thud(rng, 70, 0.2, 0.8, 1600.0), (0.6 * step_plain(rng, variant), 0.02), (0.3 * rustle(rng, 0.15), 0.0)), rng, 0.25, 0.12)


def body_vault(rng, variant):
    """Over an obstacle: hands slap it, clothes swish."""
    slap = sl.mix(thud(rng, 150, 0.07, 1.0, 3000.0), (thud(rng, 140, 0.07, 1.0, 3000.0), 0.05))
    return sl.mix(0.8 * slap, (rustle(rng, 0.4, 700, 6000, 18.0), 0.05), (0.5 * whoosh(rng, 0.35, 200, 900, 500), 0.1))


def body_slide(rng, variant):
    """A slide on the floor: cloth and shoes scraping to a stop."""
    n = samples(0.75)
    scrape = sl.band_noise(n, rng, sl.glide(n, 1900.0, 700.0), 1400.0) * sl.env_points(n, [(0, 0.0), (0.04, 1.0), (0.5, 0.5), (0.75, 0.0)])
    scrape *= 0.6 + 0.4 * sl.smooth_random(n, rng, 35.0)
    return room(sl.mix(scrape, 0.5 * rustle(rng, 0.6, 500, 5000, 30.0), 0.5 * thud(rng, 75, 0.15, 0.4)), rng, 0.25, 0.1)


def body_down(rng, variant):
    """A body hits the floor: knees, then everything else."""
    return room(sl.mix(thud(rng, 85, 0.16, 0.7, 1400.0), (1.2 * thud(rng, 55, 0.3, 0.8, 900.0), 0.16), (0.5 * rustle(rng, 0.5, 400, 4000, 14.0), 0.1),
                       (0.25 * step_plain(rng, variant), 0.21)), rng, 0.35, 0.16)


def body_revive(rng, variant):
    """Hauled back up: a sharp breath in, hands on cloth."""
    return sl.mix(0.9 * breath(rng, 0.55, True, 1.3), (rustle(rng, 0.6, 600, 5000, 16.0), 0.15), (0.5 * thud(rng, 90, 0.12, 0.3), 0.5))


def breath(rng: np.random.Generator, seconds: float, inward: bool, force: float = 1.0) -> np.ndarray:
    """A breath: noise through the throat. In — brighter and rising; out — lower and falling."""
    n = samples(seconds)
    if inward:
        centre = sl.glide(n, 900.0, 1700.0 * force)
        env = sl.env_points(n, [(0, 0.0), (seconds * 0.55, 1.0), (seconds * 0.9, 0.5), (seconds, 0.0)], 1.4)
    else:
        centre = sl.glide(n, 1100.0, 520.0)
        env = sl.env_points(n, [(0, 0.0), (seconds * 0.15, 1.0), (seconds, 0.0)], 1.6)
    air = sl.band_noise(n, rng, centre, 900.0) + 0.5 * sl.band_noise(n, rng, centre * 2.6, 1500.0)
    throat = sl.body(air, [(480.0, 3.0, 0.6), (1350.0, 4.0, 0.5), (2600.0, 4.0, 0.3)], dry=0.5)
    return throat * env * (0.85 + 0.15 * sl.smooth_random(n, rng, 18.0))


def breath_gasp(rng, variant):
    """Out of breath in a hiding spot: a gasp anyone near can hear."""
    return sl.mix(breath(rng, 0.5, True, 1.5), (0.7 * breath(rng, 0.45, False), 0.55))


def breath_hold(rng, variant):
    """The quick breath in before holding it."""
    return breath(rng, 0.32, True, 1.1)


def breath_out(rng, variant):
    """Letting the held breath go, quietly."""
    return breath(rng, 0.7, False) * 0.9


def heart_beat(rng, variant):
    """One beat of the heart: lub-dub."""
    first = thud(rng, 52.0, 0.2, 0.25, 160.0)
    second = 0.7 * thud(rng, 64.0, 0.15, 0.2, 180.0)
    return sl.lowpass(sl.mix(first, (second, 0.21 + rng.uniform(-0.01, 0.01))), 260.0, 2)


add("body.land", body_land, "soft", 3, 1.0, 12.0, "Приземление", "Landing")
add("body.vault", body_vault, "soft", 3, 0.9, 10.0, "Перелезание", "Vaulting")
add("body.slide", body_slide, "mid", 3, 0.9, 14.0, "Подкат", "Sliding")
add("body.down", body_down, "mid", 2, 1.0, 16.0, "Тело падает", "A body falls")
add("body.revive", body_revive, "soft", 2, 1.0, 10.0, "Кого-то поднимают", "Someone is helped up")
add("breath.gasp", breath_gasp, "soft", 3, 1.0, 8.0, "Судорожный вдох", "A gasp")
add("breath.hold", breath_hold, "soft", 2, 0.7, 0.0, "Вдох", "A breath in")
add("breath.out", breath_out, "soft", 2, 0.6, 0.0, "Выдох", "A breath out")
add("heart.beat", heart_beat, "mid", 3, 1.0, 0.0, "Сердце стучит", "Heart pounding")


# --- Doors of the Institute -------------------------------------------------------------------------------------

def latch(rng: np.random.Generator) -> np.ndarray:
    return relay(rng, rng.uniform(0.7, 0.95))


def door_open(rng, variant):
    """Opened by hand, slowly: the latch, then the hinges."""
    return room(sl.mix(latch(rng), (0.8 * hinge(rng, rng.uniform(0.55, 0.8), rng.uniform(70, 95), rng.uniform(120, 170)), 0.09)), rng, 0.4, 0.16)


def door_close(rng, variant):
    """Closed by hand: a short creak, the door meets the frame, the latch."""
    return room(sl.mix(0.7 * hinge(rng, 0.35, rng.uniform(140, 170), rng.uniform(80, 100)), (0.8 * wood_knock(rng, 120, 0.1, 0.35, 0.9), 0.33),
                       (latch(rng), 0.36)), rng, 0.4, 0.16)


def door_ajar(rng, variant):
    """A door left ajar moves a little."""
    return room(0.9 * hinge(rng, rng.uniform(0.28, 0.4), rng.uniform(90, 120), rng.uniform(110, 150)), rng, 0.35, 0.14)


def door_slam(rng, variant):
    """Thrown open or slammed: the whole corridor hears it."""
    bang = sl.mix(wood_knock(rng, rng.uniform(85, 105), 0.28, 0.75, 1.2), 0.5 * thud(rng, 60, 0.3, 1.0, 2500.0))
    rattle = sl.scatter(0.25, rng, lambda r: 0.6 * relay(r, r.uniform(0.7, 1.1)), 4, spread=2.0, gain_fall=0.7)
    return sl.reverb(sl.mix(bang, (rattle, 0.02)), 1.1, 0.3, rng, bright=0.45, size=1.2)


def door_locked(rng, variant):
    """A locked door: the handle goes down and nothing gives."""
    rattle = sl.sequence(relay(rng, 0.8), 0.8 * relay(rng, 0.95), 0.9 * relay(rng, 0.85), gap=rng.uniform(0.03, 0.06))
    return room(sl.mix(rattle, (0.5 * wood_knock(rng, 150, 0.08, 0.4, 0.5), 0.06)), rng, 0.3, 0.14)


def door_board_creak(rng, variant):
    """Boards straining as they are pulled at."""
    return room(sl.mix(hinge(rng, rng.uniform(0.4, 0.6), rng.uniform(55, 70), rng.uniform(95, 130)),
                       (0.5 * wood_knock(rng, 320, 0.05, 0.8, 0.0), rng.uniform(0.2, 0.35))), rng, 0.3, 0.12)


def planks(rng: np.random.Generator, count: int, seconds: float) -> np.ndarray:
    """Wood cracking and splinters flying."""
    cracks = sl.scatter(seconds, rng, lambda r: wood_knock(r, r.uniform(280, 900), r.uniform(0.03, 0.08), 0.9, 0.0), count, spread=1.8, gain_fall=0.6)
    n = samples(seconds)
    tear = sl.bandpass(sl.white(n, rng), 900.0, 6000.0) * sl.smooth_random(n, rng, 45.0) ** 3 * sl.env_exp(n, seconds * 0.6, 0.002)
    return sl.mix(cracks, 0.6 * tear)


def door_unboard(rng, variant):
    """The boards come off a boarded door: nails squeal, planks crack and drop."""
    nail = hinge(rng, 0.22, 1300.0, 2300.0, metal=True)
    return sl.reverb(sl.mix(0.6 * nail, (planks(rng, 9, 0.4), 0.15), (wood_knock(rng, 110, 0.2, 0.6, 1.0), 0.5),
                            (0.7 * wood_knock(rng, 170, 0.15, 0.6, 0.6), 0.72)), 0.8, 0.22, rng, size=0.9)


def door_bash(rng, variant):
    """An enemy throws its weight at a door."""
    return sl.reverb(sl.mix(wood_knock(rng, rng.uniform(70, 90), 0.3, 0.55, 1.4), 0.6 * thud(rng, 50, 0.35, 0.8, 1200.0),
                            (0.4 * planks(rng, 3, 0.15), 0.02)), 1.0, 0.28, rng, bright=0.4, size=1.2)


def door_break(rng, variant):
    """An enemy breaks the boards of a door apart."""
    return sl.reverb(sl.mix(wood_knock(rng, 80, 0.3, 0.7, 1.3), (planks(rng, 16, 0.55), 0.01), (0.8 * wood_knock(rng, 140, 0.2, 0.6, 0.8), 0.6)),
                     1.1, 0.28, rng, size=1.2)


def door_keycard(rng, variant):
    """A card reader lets a door go: two tones and the bolt."""
    tones = sl.sequence(beep(1760.0, 0.09, rng), beep(2349.0, 0.14, rng), gap=0.045)
    bolt = sl.mix(thud(rng, 130, 0.1, 0.8, 2500.0), relay(rng, 0.6))
    return room(sl.mix(0.6 * tones, (bolt, 0.36)), rng, 0.3, 0.12)


def gate(rng: np.random.Generator, opening: bool) -> np.ndarray:
    """A heavy steel gate on rollers: it rumbles, squeals and stops with a clang."""
    seconds = 1.5
    n = samples(seconds)
    rollers = 0.5 + 0.5 * sl.sine(rng.uniform(15, 20), n) ** 2
    rumble = sl.bandpass(sl.brown(n, rng), 60.0, 380.0) * rollers * sl.env_points(n, [(0, 0), (0.15, 1), (1.3, 0.9), (1.5, 0)])
    squeal = 0.35 * hinge(rng, seconds, 520.0 if opening else 760.0, 760.0 if opening else 520.0, metal=True)
    clang = sheet(rng, rng.uniform(120, 150), 1.3, 0.6, 1.5, thump=0.8)
    return sl.reverb(sl.mix(rumble * 2.0, squeal, (clang, 1.42)), 1.3, 0.3, rng, bright=0.4, size=1.4)


add("door.open", door_open, "mid", 3, 0.9, 10.0, "Дверь открывается", "A door opens")
add("door.close", door_close, "mid", 3, 0.9, 10.0, "Дверь закрывается", "A door closes")
add("door.ajar", door_ajar, "soft", 3, 0.9, 8.0, "Дверь скрипит", "A door creaks")
add("door.slam", door_slam, "loud", 3, 1.0, 24.0, "Дверь хлопает", "A door slams")
add("door.locked", door_locked, "mid", 3, 0.8, 8.0, "Заперто", "A locked door rattles")
add("door.board_creak", door_board_creak, "mid", 3, 0.8, 10.0, "Доски трещат", "Boards strain")
add("door.unboard", door_unboard, "loud", 2, 0.9, 20.0, "Доски отлетают", "Boards come off")
add("door.bash", door_bash, "loud", 3, 1.0, 24.0, "Удар в дверь", "Something rams a door")
add("door.break", door_break, "loud", 2, 1.0, 24.0, "Дверь выламывают", "A door is broken down")
add("door.keycard", door_keycard, "mid", 1, 0.9, 10.0, "Картридер пищит", "A card reader beeps")
add("gate.open", lambda rng, v: gate(rng, True), "loud", 1, 1.0, 32.0, "Ворота открываются", "A gate opens")
add("gate.close", lambda rng, v: gate(rng, False), "loud", 1, 1.0, 32.0, "Ворота закрываются", "A gate closes")


# --- Hiding spots -----------------------------------------------------------------------------------------------

def locker_open(rng, variant):
    """A steel locker opened carefully: the catch, a thin squeal, the door wobbling."""
    return room(sl.mix(0.7 * relay(rng, 1.2), (0.7 * hinge(rng, rng.uniform(0.3, 0.45), 190.0, 320.0, metal=True), 0.05),
                       (0.35 * sheet(rng, rng.uniform(170, 210), 0.35, 0.25), 0.1)), rng, 0.3, 0.12)


def locker_close(rng, variant):
    """A locker pulled shut from inside: a soft clank."""
    return room(sl.mix(0.5 * hinge(rng, 0.2, 300.0, 200.0, metal=True), (0.8 * sheet(rng, rng.uniform(160, 200), 0.4, 0.4, thump=0.3), 0.18),
                       (0.6 * relay(rng, 1.2), 0.2)), rng, 0.3, 0.12)


def locker_burst(rng, variant):
    """Burst out of a locker: the door bangs against its neighbour."""
    bang = sheet(rng, rng.uniform(140, 170), 1.0, 0.8, 1.2, thump=0.9)
    return sl.reverb(sl.mix(bang, (0.6 * sheet(rng, 260, 0.5, 0.7), 0.11), (0.5 * relay(rng, 1.0), 0.02)), 1.0, 0.28, rng, size=1.1)


def locker_rattle(rng, variant):
    """Someone tries a locker from outside."""
    knocks = sl.sequence(0.8 * sheet(rng, 200, 0.25, 0.5), sheet(rng, 190, 0.3, 0.55), gap=rng.uniform(0.07, 0.11))
    return room(sl.mix(knocks, (0.6 * relay(rng, 1.1), 0.03)), rng, 0.3, 0.14)


def locker_smash(rng, variant):
    """«Громила» tears a locker open."""
    return sl.reverb(sl.mix(sheet(rng, 110, 1.4, 0.85, 1.6, thump=1.2), (0.8 * sheet(rng, 210, 0.8, 0.9), 0.09),
                            (0.6 * hinge(rng, 0.35, 420.0, 180.0, metal=True), 0.12), (0.7 * sheet(rng, 150, 0.9, 0.6, thump=0.6), 0.5)),
                     1.2, 0.3, rng, size=1.2)


def crate_open(rng, variant):
    """The lid of a wooden crate lifted."""
    return room(sl.mix(0.8 * hinge(rng, rng.uniform(0.3, 0.42), 80.0, 130.0), (0.5 * wood_knock(rng, 240, 0.06, 0.5, 0.2), 0.02)), rng, 0.25, 0.1)


def crate_close(rng, variant):
    """The lid let down."""
    return room(sl.mix(0.5 * hinge(rng, 0.18, 120.0, 85.0), (wood_knock(rng, rng.uniform(130, 160), 0.14, 0.4, 0.8), 0.16)), rng, 0.25, 0.1)


def crate_burst(rng, variant):
    """The lid thrown off."""
    return sl.reverb(sl.mix(wood_knock(rng, 120, 0.25, 0.75, 1.1), (0.8 * wood_knock(rng, 190, 0.18, 0.7, 0.7), 0.22),
                            (0.4 * planks(rng, 3, 0.12), 0.0)), 0.9, 0.25, rng, size=1.0)


def cot_creak(rng, variant):
    """Under a cot: the springs and the blanket."""
    springs = sl.scatter(0.4, rng, lambda r: 0.6 * sl.strike(sl.modes_of(r.uniform(1100, 1900), sl.BAR[:3], 0.12, r), 0.16, r, hardness=0.6), 3)
    return sl.mix(rustle(rng, 0.5, 500, 4500, 15.0), 0.5 * springs)


add("locker.open", locker_open, "soft", 3, 1.0, 10.0, "Шкафчик открывается", "A locker opens")
add("locker.close", locker_close, "soft", 3, 1.0, 10.0, "Шкафчик закрывается", "A locker closes")
add("locker.burst", locker_burst, "loud", 2, 1.0, 24.0, "Шкафчик распахивается", "A locker bursts open")
add("locker.rattle", locker_rattle, "mid", 2, 0.9, 12.0, "Кто-то дёргает шкафчик", "Someone tries a locker")
add("locker.smash", locker_smash, "loud", 2, 1.0, 28.0, "Шкафчик разворотили", "A locker is torn open")
add("crate.open", crate_open, "soft", 2, 1.0, 10.0, "Ящик открывается", "A crate opens")
add("crate.close", crate_close, "soft", 2, 1.0, 10.0, "Ящик закрывается", "A crate closes")
add("crate.burst", crate_burst, "loud", 2, 0.9, 24.0, "Крышка ящика отлетает", "A crate lid flies off")
add("cot.creak", cot_creak, "soft", 2, 0.8, 8.0, "Койка скрипит", "A cot creaks")


# --- Gear -------------------------------------------------------------------------------------------------------

def nv_whine(rng: np.random.Generator, seconds: float, start: float, end: float) -> np.ndarray:
    n = samples(seconds)
    pitch = sl.glide(n, start, end, 0.6)
    return (sl.sine(pitch, n) + 0.3 * sl.sine(pitch * 1.5, n)) * sl.fade(np.ones(n), 0.02, 0.1)


def nv_on(rng, variant):
    """«Филин» switched on: the switch, the converter whining up, the tube waking."""
    return sl.mix(relay(rng, 1.3), (0.25 * nv_whine(rng, 0.55, 1800.0, 7800.0), 0.03), (0.5 * thud(rng, 140, 0.08, 0.2, 800.0), 0.05))


def nv_off(rng, variant):
    """«Филин» switched off: the whine falls away."""
    return sl.mix(relay(rng, 1.15), (0.22 * nv_whine(rng, 0.4, 7000.0, 900.0), 0.02))


def nv_dead(rng, variant):
    """The battery of «Филин» is dead: the picture collapses with a fizz."""
    n = samples(0.5)
    fizz = sl.bandpass(sl.white(n, rng), 2000.0, 8000.0) * sl.smooth_random(n, rng, 70.0) ** 3 * sl.env_exp(n, 0.35)
    return sl.mix(0.35 * nv_whine(rng, 0.6, 6500.0, 200.0), 0.5 * fizz, (relay(rng, 0.9), 0.5))


def nv_low(rng, variant):
    """The battery of «Филин» runs low: two short beeps in the ear."""
    return sl.sequence(beep(2637.0, 0.06, rng, 0.2), beep(2637.0, 0.06, rng, 0.2), gap=0.07)


def use_bandage(rng, variant):
    """A bandage wound round: cloth pulled tight."""
    n = samples(0.4)
    rip = sl.bandpass(sl.white(n, rng), 1200.0, 7000.0) * (0.3 + 0.7 * sl.square(rng.uniform(55, 85), n, 4).clip(0, 1)) * sl.env_bell(n, 0.4, 0.25)
    return sl.mix(0.6 * rip, rustle(rng, 0.4, 700, 5000, 20.0))


def use_bandage_done(rng, variant):
    """The bandage is tied off."""
    return sl.mix(rustle(rng, 0.3, 800, 6000, 26.0), (0.6 * thud(rng, 160, 0.06, 0.3, 1500.0), 0.2))


def use_syringe(rng, variant):
    """A syringe-stimulant: the cap, the plunger."""
    n = samples(0.3)
    hiss = sl.band_noise(n, rng, sl.glide(n, 5200.0, 3200.0), 2500.0) * sl.env_points(n, [(0, 0), (0.03, 1), (0.25, 0.6), (0.3, 0)])
    return sl.mix(0.8 * sl.click(rng, 3400.0, 0.01, 0.6), (0.5 * hiss, 0.07), (0.7 * relay(rng, 1.6), 0.36))


def use_antidote(rng, variant):
    """An antidote inhaler: a press, a hiss, a breath."""
    n = samples(0.35)
    puff = sl.band_noise(n, rng, 4200.0, 3500.0) * sl.env_exp(n, 0.2, 0.004)
    return sl.mix(0.7 * relay(rng, 1.4), (0.8 * puff, 0.03), (0.7 * breath(rng, 0.45, True, 1.0), 0.18))


def use_battery(rng, variant):
    """A fresh battery snapped into «Филин»."""
    return sl.mix(0.7 * sl.click(rng, 2100.0, 0.012, 0.5), (relay(rng, 1.0), 0.12), (0.5 * thud(rng, 170, 0.06, 0.3, 2000.0), 0.13))


def use_battery_done(rng, variant):
    """The device takes the charge: a rising chirp."""
    n = samples(0.28)
    return sl.mix(relay(rng, 1.2), (0.3 * sl.sine(sl.glide(n, 900.0, 3200.0), n) * sl.fade(np.ones(n), 0.01, 0.08), 0.05))


def shocker_zap(rng, variant):
    """The shocker fires its one charge."""
    return room(sl.mix(spark(rng, 0.32, 220.0), 0.7 * thud(rng, 120, 0.1, 0.6, 3000.0)), rng, 0.3, 0.15)


def lockpick_pin(rng, variant):
    """A pin sets."""
    return sl.mix(sl.click(rng, rng.uniform(3600, 4600), 0.012, 0.3), (0.5 * sl.click(rng, 2400.0, 0.02, 0.2), 0.012))


def lockpick_miss(rng, variant):
    """The pick slips: a scrape and a rattle."""
    n = samples(0.14)
    scrape = sl.band_noise(n, rng, sl.glide(n, 3800.0, 2200.0), 1800.0) * sl.env_exp(n, 0.1, 0.003)
    return sl.mix(0.7 * scrape, (relay(rng, 1.0), 0.05), (0.7 * relay(rng, 0.9), 0.11))


def lockpick_open(rng, variant):
    """The lock gives: the cylinder turns, the bolt drops."""
    return room(sl.mix(sl.sequence(sl.click(rng, 3000.0, 0.01), sl.click(rng, 2600.0, 0.01), sl.click(rng, 2200.0, 0.012), gap=0.035),
                       (sl.mix(relay(rng, 0.6), thud(rng, 150, 0.09, 0.5, 2200.0)), 0.2)), rng, 0.25, 0.1)


def lockpick_break(rng, variant):
    """The pick snaps."""
    snap = sl.strike(sl.modes_of(rng.uniform(4200, 5200), sl.BAR[:4], 0.1, rng), 0.16, rng, hardness=1.0)
    return sl.mix(snap, (0.5 * sl.click(rng, 3000.0, 0.02), 0.09), (0.3 * sl.click(rng, 3900.0, 0.015), 0.17))


def throw_swing(rng, variant):
    """An arm throws something."""
    return sl.mix(whoosh(rng, rng.uniform(0.22, 0.3), 350.0, 2400.0, 1100.0), 0.4 * rustle(rng, 0.2, 800, 5000, 30.0))


def bottle_smash(rng, variant):
    """A bottle bursts on the floor."""
    burst = sl.mix(sl.strike(sl.modes_of(rng.uniform(1700, 2300), sl.GLASS, 0.2, rng), 0.3, rng, hardness=1.0),
                   0.8 * sl.bandpass(sl.white(samples(0.08), rng), 2500.0, 12000.0) * sl.env_exp(samples(0.08), 0.06))
    shards = sl.scatter(0.7, rng, lambda r: glass_tink(r, t60=r.uniform(0.03, 0.12)), 26, spread=2.4, gain_fall=0.7)
    return sl.reverb(sl.mix(burst, (0.7 * shards, 0.01)), 0.9, 0.22, rng, bright=0.7, size=0.9)


def brick_hit(rng, variant):
    """A brick strikes and tumbles."""
    hit = sl.mix(thud(rng, rng.uniform(140, 180), 0.12, 1.0, 3200.0), 0.5 * sl.click(rng, 1300.0, 0.03, 0.8))
    return sl.reverb(sl.mix(hit, (0.45 * thud(rng, 190, 0.08, 1.0, 2800.0), rng.uniform(0.16, 0.24))), 0.7, 0.22, rng, size=0.8)


def brick_break(rng, variant):
    """A cracked brick falls apart."""
    rubble = sl.scatter(0.45, rng, lambda r: thud(r, r.uniform(200, 500), 0.05, 1.5, 4000.0), 10, spread=1.8, gain_fall=0.6)
    return sl.reverb(sl.mix(thud(rng, 150, 0.12, 1.0, 3000.0), (rubble, 0.02)), 0.7, 0.2, rng, size=0.8)


def item_toss(rng, variant):
    """A small thing tossed to the floor."""
    return sl.mix(0.6 * whoosh(rng, 0.16, 400.0, 1800.0, 800.0), (0.8 * thud(rng, 180, 0.07, 0.8, 2500.0), 0.2))


def loot_open(rng, variant):
    """A supply box opened."""
    return room(sl.mix(relay(rng, 0.9), (0.7 * hinge(rng, 0.3, 130.0, 210.0, metal=True), 0.04), (0.4 * sheet(rng, 300, 0.2, 0.3), 0.1)), rng, 0.25, 0.1)


def loot_rummage(rng, variant):
    """Hands going through a box: things shifted."""
    things = sl.scatter(0.35, rng, lambda r: 0.7 * (glass_tink(r, r.uniform(1800, 3000), 0.04) if r.random() < 0.3 else wood_knock(r, r.uniform(300, 700), 0.04, 0.5, 0.2)), 4)
    return sl.mix(rustle(rng, 0.4, 500, 5000, 24.0), 0.6 * things)


def strongbox_locked(rng, variant):
    """A padlocked strongbox: the padlock clanks against the steel."""
    return room(sl.mix(sheet(rng, 240, 0.3, 0.5), (0.8 * relay(rng, 0.7), 0.05), (0.6 * sheet(rng, 250, 0.25, 0.4), 0.16)), rng, 0.3, 0.12)


add("nv.on", nv_on, "soft", 1, 1.0, 6.0, "«Филин» включён", "Night vision on")
add("nv.off", nv_off, "soft", 1, 1.0, 6.0, "«Филин» выключен", "Night vision off")
add("nv.dead", nv_dead, "mid", 1, 0.8, 8.0, "«Филин» разрядился", "Night vision dies")
add("nv.low", nv_low, "tick", 1, 0.9, 0.0, "Батарея садится", "Battery low")
add("use.bandage", use_bandage, "soft", 3, 0.9, 6.0, "Бинт", "Bandaging")
add("use.bandage_done", use_bandage_done, "soft", 1, 1.0, 6.0, "Бинт затянут", "Bandage tied")
add("use.syringe", use_syringe, "soft", 2, 0.9, 6.0, "Шприц", "A syringe")
add("use.antidote", use_antidote, "soft", 2, 0.9, 6.0, "Антидот", "Antidote")
add("use.battery", use_battery, "soft", 2, 0.9, 6.0, "Батарейка", "A battery")
add("use.battery_done", use_battery_done, "soft", 1, 0.9, 6.0, "«Филин» заряжен", "Night vision charged")
add("shocker.zap", shocker_zap, "loud", 2, 0.9, 20.0, "Разряд шокера", "A shocker cracks")
add("lockpick.pin", lockpick_pin, "tick", 4, 1.0, 6.0, "Штифт встал", "A pin sets")
add("lockpick.miss", lockpick_miss, "soft", 3, 1.0, 8.0, "Отмычка сорвалась", "The pick slips")
add("lockpick.open", lockpick_open, "mid", 1, 0.8, 8.0, "Замок открыт", "A lock opens")
add("lockpick.break", lockpick_break, "mid", 1, 0.8, 8.0, "Отмычка сломалась", "The pick snaps")
add("throw.swing", throw_swing, "soft", 3, 0.9, 8.0, "Бросок", "A throw")
add("bottle.smash", bottle_smash, "loud", 3, 1.0, 24.0, "Бутылка разбилась", "A bottle smashes")
add("brick.hit", brick_hit, "loud", 3, 0.9, 24.0, "Кирпич ударился", "A brick lands")
add("brick.break", brick_break, "mid", 2, 1.0, 16.0, "Кирпич рассыпался", "A brick crumbles")
add("item.toss", item_toss, "soft", 2, 0.8, 8.0, "Что-то бросили", "Something is tossed")
add("item.pickup", None, "soft", 1, 1.0, 8.0, "Предмет подобран", "Item picked up", vanilla=(("minecraft:entity.item.pickup", 0.35, 0.7),))
add("loot.open", loot_open, "mid", 2, 0.8, 10.0, "Ящик открыт", "A box opens")
add("loot.rummage", loot_rummage, "soft", 4, 1.0, 8.0, "Кто-то роется в ящике", "Someone rummages")
add("loot.locked", strongbox_locked, "mid", 2, 0.8, 10.0, "Железный ящик заперт", "A strongbox rattles")


# --- Modules ----------------------------------------------------------------------------------------------------

def module_spark(rng, variant):
    """«Искра»: a capacitor dumps its charge in an arc."""
    n = samples(0.12)
    charge = 0.3 * sl.sine(sl.glide(n, 1200.0, 6000.0), n) * sl.fade(np.ones(n), 0.01, 0.01)
    return sl.reverb(sl.mix(charge, (spark(rng, 0.5, 180.0), 0.1), (thud(rng, 90, 0.2, 0.7, 2500.0), 0.1)), 0.9, 0.25, rng, bright=0.7)


def module_vigor(rng, variant):
    """«Бодрость»: an injector hisses, a warm rising chord follows."""
    n = samples(0.9)
    chord = sum(sl.sine(sl.note(s, 293.66), n) for s in (0, 7, 12, 16)) * sl.env_points(n, [(0, 0), (0.25, 1), (0.9, 0)], 1.5)
    hiss_n = samples(0.25)
    hiss = sl.band_noise(hiss_n, rng, 5000.0, 3000.0) * sl.env_exp(hiss_n, 0.18, 0.004)
    return sl.reverb(sl.mix(0.6 * hiss, (0.3 * chord, 0.05)), 1.2, 0.35, rng, bright=0.6)


def module_echo(rng, variant):
    """«Эхо»: a sonar ping that goes out and comes back."""
    n = samples(0.5)
    ping = (sl.sine(1568.0, n) + 0.4 * sl.sine(3136.0, n)) * sl.env_exp(n, 0.4, 0.003)
    return sl.reverb(sl.mix(ping, (0.35 * ping, 0.31), (0.15 * ping, 0.62)), 1.8, 0.45, rng, bright=0.5, size=1.5)


def module_fog(rng, variant):
    """«Туман»: the canister bursts and hisses."""
    n = samples(1.6)
    hiss = sl.band_noise(n, rng, sl.glide(n, 6500.0, 3200.0), 4000.0) * sl.env_points(n, [(0, 0), (0.02, 1), (0.5, 0.55), (1.6, 0)], 1.3)
    return room(sl.mix(sheet(rng, 520, 0.2, 0.9, thump=0.6), (hiss, 0.02)), rng, 0.4, 0.15)


def module_cricket(rng, variant):
    """«Сверчок»: a chirp of the decoy."""
    chirps = []
    for _ in range(rng.integers(3, 5)):
        n = samples(rng.uniform(0.035, 0.05))
        chirps.append((sl.sine(rng.uniform(4100, 4500), n) * (0.5 + 0.5 * sl.sine(60.0, n))) * np.hanning(n))
    return room(sl.sequence(*chirps, gap=0.03), rng, 0.25, 0.12)


def module_snare_set(rng, variant):
    """«Капкан»: the snare is set on the floor."""
    return sl.mix(sl.strike(sl.modes_of(900.0, sl.BAR[:4], 0.12, rng), 0.18, rng, hardness=0.7), (relay(rng, 0.8), 0.09), (0.5 * relay(rng, 1.3), 0.2))


def module_snare_snap(rng, variant):
    """«Капкан» closes on an enemy."""
    jaws = sl.strike(sl.modes_of(640.0, sl.BAR, 0.5, rng), 0.7, rng, hardness=0.95, thump=0.6, thump_freq=110.0)
    return sl.reverb(sl.mix(jaws, (0.6 * hinge(rng, 0.12, 900.0, 1600.0, metal=True), 0.0)), 0.8, 0.22, rng)


add("module.spark", module_spark, "loud", 2, 0.9, 20.0, "«Искра»", "The Spark cracks")
add("module.vigor", module_vigor, "mid", 1, 0.9, 12.0, "«Бодрость»", "Vigor")
add("module.echo", module_echo, "mid", 1, 0.8, 12.0, "«Эхо»", "The Echo pings")
add("module.fog", module_fog, "mid", 2, 1.0, 20.0, "Баллончик шипит", "A canister hisses")
add("module.cricket", module_cricket, "mid", 3, 1.0, 20.0, "Стрекочет «Сверчок»", "The Cricket chirps")
add("module.snare_set", module_snare_set, "soft", 1, 1.0, 6.0, "Капкан взведён", "A snare is set")
add("module.snare_snap", module_snare_snap, "loud", 1, 0.9, 20.0, "Капкан сработал", "A snare snaps shut")


# --- Objectives and the things of the hospital -----------------------------------------------------------------

def task_collect(rng, variant):
    """A thing of the task taken: paper and a small confirming knock."""
    return sl.mix(rustle(rng, 0.2, 1200, 8000, 30.0), (0.6 * wood_knock(rng, 420, 0.05, 0.6, 0.2), 0.1))


def task_deliver(rng, variant):
    """A fuse pushed home: ceramic on brass, a spark, the hum taking hold."""
    n = samples(0.5)
    hum = sl.saturate(sl.sine(100.0, n) + 0.5 * sl.sine(200.0, n) + 0.25 * sl.sine(300.0, n), 2.0) * sl.env_points(n, [(0, 0), (0.1, 1), (0.5, 0)])
    return room(sl.mix(sl.strike(sl.modes_of(1900.0, sl.GLASS[:3], 0.05, rng), 0.08, rng, hardness=0.8, thump=0.6, thump_freq=200.0),
                       (0.5 * spark(rng, 0.09, 260.0), 0.03), (0.3 * hum, 0.05)), rng, 0.3, 0.12)


def keypad(ok: bool) -> Callable:
    def make(rng, variant):
        if ok:
            tones = sl.sequence(beep(1319.0, 0.07, rng), beep(1760.0, 0.07, rng), beep(2637.0, 0.16, rng), gap=0.03)
            return room(sl.mix(0.6 * tones, (sl.mix(relay(rng, 0.6), thud(rng, 140, 0.09, 0.6, 2200.0)), 0.42)), rng, 0.3, 0.12)
        n = samples(0.38)
        buzz = sl.saturate(sl.square(138.0, n, 10) + 0.4 * sl.square(146.0, n, 8), 2.0) * sl.fade(np.ones(n), 0.005, 0.03)
        return room(0.7 * sl.bandpass(buzz, 150.0, 3500.0), rng, 0.3, 0.12)
    return make


def keypad_press(rng, variant):
    """A button of the code lock."""
    return sl.mix(0.8 * sl.click(rng, 1900.0, 0.012, 0.5), (0.5 * beep(988.0 * 2 ** (variant / 12.0), 0.05, rng, 0.2), 0.01))


def carry_lift(rng, variant):
    """A heavy crate taken off the floor."""
    n = samples(0.3)
    scrape = sl.bandpass(sl.pink(n, rng), 250.0, 2500.0) * sl.smooth_random(n, rng, 30.0) * sl.env_bell(n, 0.4, 0.3)
    return room(sl.mix(scrape, (0.8 * wood_knock(rng, 110, 0.12, 0.4, 0.9), 0.05), (0.4 * rustle(rng, 0.3), 0.1)), rng, 0.3, 0.12)


def carry_put(rng, variant):
    """A heavy crate set down."""
    return room(sl.mix(wood_knock(rng, 95, 0.18, 0.45, 1.2), (0.6 * wood_knock(rng, 150, 0.1, 0.4, 0.5), 0.09)), rng, 0.35, 0.16)


def crank_turn(rng, variant):
    """The winch of the lift: the pawl clicks over the ratchet, the chain drags, the drum groans."""
    pawl = sl.scatter(0.45, rng, lambda r: sl.strike(sl.modes_of(r.uniform(1300, 1700), sl.BAR[:4], 0.06, r), 0.09, r, hardness=0.9, thump=0.3,
                                                      thump_freq=220.0), 5, spread=1.0)
    chain = sl.scatter(0.5, rng, lambda r: 0.5 * sl.strike(sl.modes_of(r.uniform(2400, 4800), sl.BAR[:3], 0.05, r), 0.07, r, hardness=0.95), 12)
    return sl.reverb(sl.mix(pawl, 0.6 * chain, 0.5 * hinge(rng, 0.5, 60.0, 85.0)), 1.3, 0.3, rng, bright=0.5, size=1.3)


def breaker(rng: np.random.Generator, up: bool) -> np.ndarray:
    """A knife switch thrown: the blade, the arc, the light coming (or dying)."""
    clunk = sl.mix(sl.strike(sl.modes_of(520.0, sl.BAR, 0.25, rng), 0.35, rng, hardness=0.8, thump=1.0, thump_freq=95.0), (relay(rng, 0.6), 0.03))
    n = samples(0.9)
    if up:
        hum = sl.saturate(sum(sl.sine(50.0 * k, n) / k for k in (2, 4, 6, 8)), 2.5) * sl.env_points(n, [(0, 0), (0.25, 1), (0.9, 0)], 1.3)
        return sl.reverb(sl.mix(clunk, (0.6 * spark(rng, 0.12, 240.0), 0.04), (0.4 * hum, 0.06)), 1.0, 0.25, rng)
    whine = sl.sine(sl.glide(n, 420.0, 38.0, 0.7), n) * sl.env_points(n, [(0, 0.8), (0.9, 0)], 1.4)
    return sl.reverb(sl.mix(clunk, (0.35 * sl.saturate(whine, 2.0), 0.05)), 1.0, 0.25, rng)


def breaker_dead(rng, variant):
    """A breaker with no fuse: it only clicks."""
    return room(sl.mix(sl.strike(sl.modes_of(560.0, sl.BAR[:4], 0.15, rng), 0.2, rng, hardness=0.8, thump=0.6, thump_freq=110.0), (relay(rng, 0.7), 0.03)),
                rng, 0.3, 0.14)


def gurney_roll(rng, variant):
    """A gurney pushed a step: the casters rattle and one squeaks."""
    n = samples(0.6)
    casters = sl.bandpass(sl.pink(n, rng), 180.0, 2600.0) * (0.4 + 0.6 * sl.sine(rng.uniform(22, 30), n) ** 2) * sl.env_points(n, [(0, 0), (0.06, 1), (0.45, 0.6), (0.6, 0)])
    squeak = 0.3 * hinge(rng, 0.5, 1500.0, 1900.0, metal=True)
    return room(sl.mix(casters, squeak, (0.4 * sheet(rng, 230, 0.3, 0.3), 0.02)), rng, 0.35, 0.14)


def gurney_stuck(rng, variant):
    """A gurney that has nowhere to go."""
    return room(sl.mix(0.8 * sheet(rng, 220, 0.3, 0.5, thump=0.4), (0.6 * relay(rng, 0.8), 0.06)), rng, 0.3, 0.12)


def gurney_shove(rng, variant):
    """An enemy shoves a gurney out of its way."""
    return sl.reverb(sl.mix(sheet(rng, 170, 0.8, 0.75, 1.0, thump=1.0), (0.8 * gurney_roll(rng, variant), 0.05)), 1.0, 0.25, rng, size=1.1)


def gurney_crash(rng, variant):
    """A gurney goes over."""
    debris = sl.scatter(0.5, rng, lambda r: sheet(r, r.uniform(260, 620), r.uniform(0.15, 0.4), 0.8), 5, spread=1.6, gain_fall=0.5)
    return sl.reverb(sl.mix(sheet(rng, 130, 1.2, 0.85, 1.4, thump=1.2), (debris, 0.08)), 1.2, 0.3, rng, size=1.2)


def iv_stand_crash(rng, variant):
    """An IV stand goes down: the pole bounces on the tiles, the bottle breaks."""
    pole = []
    gap = 0.0
    for i in range(5):
        hit = sl.strike(sl.modes_of(rng.uniform(560, 680), sl.BAR, 0.6 - 0.08 * i, rng), 0.7, rng, hardness=0.9, thump=0.4)
        pole.append((hit * 0.75 ** i, gap))
        gap += 0.22 * 0.62 ** i + 0.02
    return sl.reverb(sl.mix(*pole, (0.6 * bottle_smash(rng, variant)[:samples(0.7)], 0.12)), 1.2, 0.3, rng, bright=0.65, size=1.2)


add("task.collect", task_collect, "soft", 2, 1.0, 8.0, "Предмет задания взят", "Objective item taken")
add("task.deliver", task_deliver, "mid", 2, 0.9, 12.0, "Предохранитель вставлен", "A fuse goes in")
add("keypad.press", keypad_press, "tick", 4, 1.0, 8.0, "Кнопка", "A button")
add("keypad.ok", keypad(True), "mid", 1, 0.8, 12.0, "Код принят", "Code accepted")
add("keypad.fail", keypad(False), "mid", 1, 0.8, 12.0, "Неверный код", "Wrong code")
add("carry.lift", carry_lift, "mid", 1, 0.8, 10.0, "Ящик подняли", "A crate is lifted")
add("carry.put", carry_put, "mid", 1, 0.9, 12.0, "Ящик поставили", "A crate is set down")
add("crank.turn", crank_turn, "loud", 3, 0.9, 20.0, "Лебёдка", "A winch turns")
add("breaker.up", lambda rng, v: breaker(rng, True), "loud", 1, 0.9, 16.0, "Рубильник поднят", "A breaker goes up")
add("breaker.down", lambda rng, v: breaker(rng, False), "loud", 1, 0.9, 16.0, "Рубильник опущен", "A breaker goes down")
add("breaker.dead", breaker_dead, "mid", 1, 0.9, 12.0, "Рубильник щёлкает впустую", "A dead breaker clicks")
add("gurney.roll", gurney_roll, "mid", 2, 0.9, 14.0, "Каталка катится", "A gurney rolls")
add("gurney.stuck", gurney_stuck, "mid", 1, 0.8, 10.0, "Каталка упёрлась", "A gurney is stuck")
add("gurney.shove", gurney_shove, "loud", 2, 0.9, 24.0, "Каталку отшвырнули", "A gurney is shoved aside")
add("gurney.crash", gurney_crash, "loud", 1, 1.0, 28.0, "Каталка опрокинулась", "A gurney crashes over")
add("iv_stand.crash", iv_stand_crash, "loud", 2, 1.0, 24.0, "Стойка капельницы упала", "An IV stand crashes")


# --- Traps and cameras ------------------------------------------------------------------------------------------

def tripwire_clatter(rng, variant):
    """A tripwire set off: the bottles on it knock together and roll."""
    bottles = sl.scatter(0.9, rng, lambda r: sl.strike(sl.modes_of(r.uniform(900, 2400), sl.GLASS, r.uniform(0.12, 0.3), r), 0.35, r, hardness=0.9),
                         16, spread=1.7, gain_fall=0.6)
    n = samples(0.5)
    roll = sl.band_noise(n, rng, 1300.0, 900.0) * (0.5 + 0.5 * sl.sine(13.0, n)) * sl.env_points(n, [(0, 0), (0.1, 1), (0.5, 0)])
    return sl.reverb(sl.mix(bottles, (0.25 * roll, 0.6)), 1.1, 0.28, rng, bright=0.7, size=1.1)


def tripwire_cut(rng, variant):
    """A tripwire cut: the snip, the wire going slack."""
    n = samples(0.18)
    twang = sl.sine(sl.glide(n, 640.0, 420.0), n) * sl.env_exp(n, 0.14, 0.002)
    return sl.mix(sl.click(rng, 4200.0, 0.01, 0.5), (0.8 * sl.click(rng, 3300.0, 0.012, 0.5), 0.04), (0.35 * twang, 0.045))


def firecracker_bang(rng, variant):
    """A firecracker: a crack that leaves the ears ringing."""
    n = samples(0.12)
    crack = sl.white(n, rng) * sl.env_exp(n, 0.07)
    boom = thud(rng, 70.0, 0.4, 1.0, 1800.0)
    ringing_n = samples(1.2)
    ringing = 0.05 * sl.sine(3520.0, ringing_n) * sl.env_points(ringing_n, [(0, 0), (0.15, 1), (1.2, 0)], 1.5)
    return sl.reverb(sl.mix(1.2 * crack, boom, (ringing, 0.05)), 1.5, 0.7, rng, bright=0.6, size=1.5)


def beartrap_snap(rng, variant):
    """A bear trap closes: steel jaws and a spring."""
    jaws = sl.strike(sl.modes_of(430.0, sl.BAR, 0.8, rng, tilt=0.8), 1.0, rng, hardness=1.0, thump=0.9, thump_freq=100.0)
    n = samples(0.3)
    spring = 0.3 * sl.sine(sl.glide(n, 240.0, 520.0) * (1 + 0.1 * sl.sine(31.0, n)), n) * sl.env_exp(n, 0.25)
    return sl.reverb(sl.mix(jaws, spring), 0.9, 0.25, rng)


def beartrap_open(rng, variant):
    """The jaws of a trap forced apart."""
    return room(sl.mix(0.7 * hinge(rng, 0.45, 300.0, 520.0, metal=True), (relay(rng, 0.6), 0.44), (0.5 * sheet(rng, 380, 0.3, 0.5), 0.46)), rng, 0.3, 0.14)


def gas_hiss(rng, variant):
    """A gas valve opens: a squeak, then the hiss."""
    n = samples(2.6)
    hiss = sl.band_noise(n, rng, 5200.0 + 600.0 * sl.smooth_random(n, rng, 2.0, -1, 1), 4500.0) * sl.env_points(n, [(0, 0), (0.12, 1), (1.6, 0.8), (2.6, 0)])
    low = 0.3 * sl.band_noise(n, rng, 700.0, 500.0) * sl.env_points(n, [(0, 0), (0.2, 1), (2.6, 0)])
    return room(sl.mix(0.5 * hinge(rng, 0.18, 1400.0, 2200.0, metal=True), (hiss + low, 0.1)), rng, 0.4, 0.12)


def doll_scream(rng, variant):
    """The signal doll: a voice box shrieking «ма-ма» through a torn speaker, and the clockwork that drives it."""
    n = samples(1.5)
    pitch = 620.0 * (1.0 + 0.06 * sl.sine(6.5, n)) * sl.env_points(n, [(0, 0.8), (0.1, 1.0), (0.7, 1.12), (0.75, 0.85), (0.85, 1.05), (1.5, 0.9)])
    voice = sl.saw(pitch, n, 20)
    vowel = sl.body(voice, [(900.0, 6.0, 1.0), (1500.0, 7.0, 0.8), (3100.0, 8.0, 0.6)], dry=0.1)
    gate = sl.env_points(n, [(0, 0), (0.04, 1), (0.62, 1), (0.7, 0.1), (0.78, 1), (1.4, 0.9), (1.5, 0)])
    box = sl.crush(sl.saturate(vowel * gate, 4.0), 6, 3)
    clockwork = sl.scatter(1.5, rng, lambda r: 0.4 * sl.click(r, r.uniform(2200, 3200), 0.008), 26, spread=1.0)
    return sl.reverb(sl.mix(sl.bandpass(box, 500.0, 5000.0), 0.25 * clockwork), 1.3, 0.3, rng, bright=0.6, size=1.2)


def bell_ring(rng, variant):
    """The little bell over a door."""
    modes = sl.modes_of(rng.uniform(1750, 1950), sl.BELL, 1.3, rng, tilt=0.85, spread=0.01)
    strikes = [(sl.strike(modes, 1.4, rng, hardness=0.9) * g, t) for g, t in ((1.0, 0.0), (0.7, 0.13), (0.85, 0.3), (0.5, 0.41))]
    return sl.reverb(sl.mix(*strikes), 1.2, 0.25, rng, bright=0.8)


def trap_disarm(rng, variant):
    """A trap made safe: a careful click and something let go."""
    return sl.mix(sl.click(rng, 2800.0, 0.012, 0.4), (relay(rng, 0.9), 0.08), (0.5 * rustle(rng, 0.15), 0.1))


def camera_alert(rng, variant):
    """A camera has seen someone: three rising beeps and the motor turning to follow."""
    tones = sl.sequence(beep(1480.0, 0.1, rng), beep(1865.0, 0.1, rng), beep(2349.0, 0.2, rng), gap=0.05)
    n = samples(0.6)
    motor = sl.saturate(sl.saw(sl.glide(n, 90.0, 140.0), n, 20), 2.0) * sl.fade(np.ones(n), 0.05, 0.1)
    return sl.reverb(sl.mix(tones, (0.15 * sl.bandpass(motor, 200.0, 3000.0), 0.1)), 0.9, 0.25, rng)


def camera_off(rng, variant):
    """A camera loses its power: a pop and the motor running down."""
    n = samples(0.6)
    down = sl.saturate(sl.saw(sl.glide(n, 150.0, 30.0), n, 20), 2.0) * sl.env_points(n, [(0, 1), (0.6, 0)], 1.5)
    return room(sl.mix(0.8 * spark(rng, 0.08, 300.0), (relay(rng, 0.7), 0.02), (0.25 * sl.bandpass(down, 100.0, 2500.0), 0.05)), rng, 0.3, 0.14)


add("tripwire.clatter", tripwire_clatter, "loud", 3, 1.0, 28.0, "Растяжка гремит", "A tripwire clatters")
add("tripwire.cut", tripwire_cut, "tick", 2, 1.0, 6.0, "Растяжка срезана", "A tripwire is cut")
add("firecracker.bang", firecracker_bang, "loud", 2, 1.0, 32.0, "Хлопушка", "A firecracker bangs")
add("beartrap.snap", beartrap_snap, "loud", 2, 1.0, 20.0, "Капкан захлопнулся", "A bear trap snaps")
add("beartrap.open", beartrap_open, "mid", 1, 0.9, 10.0, "Капкан разжат", "A trap is forced open")
add("gas.hiss", gas_hiss, "mid", 1, 1.0, 14.0, "Шипит газ", "Gas hisses")
add("doll.scream", doll_scream, "loud", 2, 1.0, 32.0, "Кукла кричит", "A doll shrieks")
add("bell.ring", bell_ring, "loud", 2, 0.9, 24.0, "Колокольчик над дверью", "A door bell rings")
add("trap.disarm", trap_disarm, "soft", 2, 1.0, 6.0, "Ловушка обезврежена", "A trap is disarmed")
add("camera.alert", camera_alert, "loud", 1, 0.9, 24.0, "Камера заметила", "A camera raises the alarm")
add("camera.off", camera_off, "mid", 1, 0.9, 12.0, "Камера погасла", "A camera goes dark")


# --- The building: power, the alarm, the public address, the lift ----------------------------------------------

def alarm_bell(rng, variant):
    """The alarm of the wards: an electric bell, hammer on gong, two seconds of it."""
    modes = sl.modes_of(880.0, sl.BELL, 0.9, rng, tilt=0.9, spread=0.01)
    one = sl.strike(modes, 1.0, rng, hardness=0.95)
    rate = 21.0
    hits = [(one * rng.uniform(0.85, 1.0), i / rate) for i in range(int(1.9 * rate))]
    return sl.reverb(sl.saturate(sl.mix(*hits) * 0.5, 2.0), 1.6, 0.35, rng, bright=0.6, size=1.6)


def pa_chime(rng, variant):
    """The public address clears its throat: two notes through a horn loudspeaker in a tiled corridor."""
    def bar(freq, seconds):
        n = samples(seconds)
        return (sl.sine(freq, n) + 0.3 * sl.sine(freq * 4.0, n) * sl.env_exp(n, 0.25) + 0.12 * sl.sine(freq * 10.0, n) * sl.env_exp(n, 0.06)) * sl.env_exp(n, seconds * 0.9, 0.003)
    notes = sl.mix(bar(659.26, 1.3), (bar(523.25, 1.7), 0.55))
    return sl.reverb(sl.speaker(notes, rng, 350.0, 3800.0, 2.0), 2.2, 0.5, rng, bright=0.5, predelay=0.03, size=2.0)


def power_on(rng, variant):
    """The power comes back to a floor: contactors, the mains hum rising, tubes striking one after another."""
    n = samples(2.2)
    hum = sl.saturate(sum(sl.sine(50.0 * k, n) / k for k in (1, 2, 3, 4, 6)), 2.0) * sl.env_points(n, [(0, 0), (0.5, 1), (1.4, 0.6), (2.2, 0)], 1.4)
    tubes = sl.scatter(1.3, rng, lambda r: sl.mix(glass_tink(r, r.uniform(2800, 4200), 0.05), 0.5 * spark(r, 0.04, 300.0)), 9, spread=0.8)
    stereo_hum = sl.widen(0.5 * hum, rng, 0.4)
    return sl.reverb(sl.mix(sl.widen(thud(rng, 60, 0.3, 0.8, 1500.0), rng, 0.2), stereo_hum, (sl.widen(0.5 * tubes, rng, 0.6), 0.25)), 1.8, 0.4, rng,
                     bright=0.6, size=1.8)


def power_off(rng, variant):
    """The power dies: one heavy contactor, the hum sliding down into nothing, the tubes ticking as they cool."""
    n = samples(2.0)
    down = sl.saturate(sl.saw(sl.glide(n, 300.0, 24.0, 0.6), n, 30), 2.5) * sl.env_points(n, [(0, 1), (0.3, 0.8), (2.0, 0)], 1.6)
    ticks = sl.scatter(1.6, rng, lambda r: 0.6 * glass_tink(r, r.uniform(3000, 5000), 0.03), 7, spread=0.6, gain_fall=0.5)
    return sl.reverb(sl.mix(sl.widen(1.2 * thud(rng, 48, 0.5, 0.8, 900.0), rng, 0.2), sl.widen(0.4 * sl.lowpass(down, 1800.0), rng, 0.4),
                            (sl.widen(0.35 * ticks, rng, 0.6), 0.5)), 2.4, 0.45, rng, bright=0.35, size=2.2)


def lift_start(rng, variant):
    """The cabin of the lift lets go and starts down: a brake, the cable taking the weight."""
    n = samples(1.6)
    groan = sl.bandpass(sl.saturate(sl.saw(sl.glide(n, 46.0, 62.0) * (1 + 0.03 * sl.sine(7.0, n)), n, 30), 3.0), 60.0, 1400.0) * sl.env_points(n, [(0, 0), (0.3, 1), (1.6, 0)])
    return sl.reverb(sl.mix(sheet(rng, 95, 1.2, 0.7, 1.4, thump=1.2), (0.6 * groan, 0.1), (0.5 * crank_turn(rng, variant), 0.3)), 1.8, 0.35, rng,
                     bright=0.4, size=1.8)


def lift_stop(rng, variant):
    """The cabin lands at the bottom of the shaft."""
    n = samples(0.8)
    cable = 0.3 * sl.sine(sl.glide(n, 210.0, 190.0) * (1 + 0.02 * sl.sine(17.0, n)), n) * sl.env_exp(n, 0.7, 0.01)
    return sl.reverb(sl.mix(thud(rng, 42, 0.6, 0.9, 1100.0) * 1.3, sheet(rng, 80, 1.6, 0.65, 1.8, thump=0.8), (cable, 0.05)), 2.2, 0.4, rng, bright=0.35,
                     size=2.0)


def lamp_flicker(rng, variant):
    """A faulty tube: the starter ticks and the gas buzzes."""
    return sl.mix(0.6 * spark(rng, rng.uniform(0.08, 0.16), 320.0), (glass_tink(rng, rng.uniform(3000, 4400), 0.04), rng.uniform(0.02, 0.1)),
                  (0.6 * glass_tink(rng, rng.uniform(3000, 4400), 0.04), rng.uniform(0.14, 0.22)))


add("alarm.bell", alarm_bell, "loud", 1, 1.0, 48.0, "Звенит тревога", "The alarm rings")
add("pa.chime", pa_chime, "mid", 1, 1.0, 0.0, "Громкая связь", "The public address chimes")
add("power.on", power_on, "stinger", 1, 1.0, 0.0, "Дали свет", "The power comes on")
add("power.off", power_off, "stinger", 1, 1.0, 0.0, "Свет погас", "The power goes out")
add("lift.start", lift_start, "loud", 1, 1.0, 32.0, "Лифт тронулся", "The lift starts down")
add("lift.stop", lift_stop, "loud", 1, 1.0, 32.0, "Лифт встал", "The lift lands")
add("lamp.flicker", lamp_flicker, "tick", 4, 1.0, 10.0, "Лампа трещит", "A lamp sputters")


# --- Enemies: what their animations sound like ------------------------------------------------------------------

def enemy_step(rng, variant):
    """An orderly's shoe: heavier and slower than a subject's."""
    return room(sl.mix(thud(rng, rng.uniform(75, 95), 0.14, 0.9, 1500.0), 0.3 * sl.click(rng, rng.uniform(1300, 1900), 0.01, 0.9),
                       (0.5 * sl.bandpass(sl.pink(samples(0.08), rng), 500.0, 2800.0) * sl.env_exp(samples(0.08), 0.06, 0.008), 0.07)), rng, 0.3, 0.18)


def enemy_step_heavy(rng, variant):
    """«Громила»: the floor takes it."""
    return sl.reverb(sl.mix(1.3 * thud(rng, rng.uniform(44, 54), 0.35, 0.7, 700.0), (0.5 * thud(rng, 95, 0.15, 0.9, 1400.0), 0.01),
                            (0.25 * sheet(rng, 130, 0.4, 0.2), 0.03)), 0.9, 0.25, rng, bright=0.3, size=1.0)


def enemy_step_iron(rng, variant):
    """An iron tread: a boot with steel in it."""
    return room(sl.mix(thud(rng, 70, 0.18, 0.7, 1200.0), 0.7 * sl.strike(sl.modes_of(rng.uniform(700, 900), sl.BAR, 0.22, rng), 0.3, rng, hardness=0.85)),
                rng, 0.35, 0.2)


def enemy_step_soft(rng, variant):
    """Bare feet on tile: a soft slap."""
    n = samples(0.1)
    slap = sl.bandpass(sl.pink(n, rng), 500.0, 3500.0) * sl.env_exp(n, 0.06, 0.004)
    return room(sl.mix(slap, 0.5 * thud(rng, 100, 0.08, 0.3, 700.0)), rng, 0.25, 0.14)


def enemy_step_boot(rng, variant):
    """A rubber boot: a thump and the rubber giving."""
    squeak_n = samples(0.07)
    squeak = 0.25 * sl.sine(sl.glide(squeak_n, 900.0, 1400.0), squeak_n) * np.hanning(squeak_n)
    return room(sl.mix(thud(rng, rng.uniform(62, 78), 0.18, 0.8, 1000.0), (squeak, 0.09)), rng, 0.3, 0.16)


def enemy_skitter(rng, variant):
    """«Ползун»: claws on plaster, quick."""
    return room(sl.scatter(0.16, rng, lambda r: sl.click(r, r.uniform(2600, 5200), 0.008, 0.7), int(rng.integers(3, 6)), spread=1.0), rng, 0.25, 0.14)


def enemy_paw(rng, variant):
    """A dog's paw: the pad and the claws."""
    n = samples(0.06)
    pad = sl.lowpass(sl.pink(n, rng), 1200.0) * sl.env_exp(n, 0.04, 0.004)
    return room(sl.mix(pad, (0.5 * sl.click(rng, 3800.0, 0.006, 0.6), 0.012), (0.4 * sl.click(rng, 4300.0, 0.006, 0.6), 0.022)), rng, 0.25, 0.12)


def enemy_creak(rng, variant):
    """A joint that should not bend that way."""
    cracks = sl.scatter(0.3, rng, lambda r: wood_knock(r, r.uniform(500, 1400), 0.03, 0.95, 0.0), int(rng.integers(3, 6)), spread=1.2)
    return room(sl.mix(cracks, 0.4 * hinge(rng, 0.3, 45.0, 90.0)), rng, 0.25, 0.12)


def enemy_bones(rng, variant):
    """Dry clicking."""
    return room(sl.scatter(0.22, rng, lambda r: wood_knock(r, r.uniform(900, 2200), 0.025, 1.0, 0.0), int(rng.integers(2, 5))), rng, 0.25, 0.12)


def enemy_clang(rng, variant):
    """Iron on iron."""
    return sl.reverb(sl.strike(sl.modes_of(rng.uniform(380, 520), sl.BAR, 1.1, rng, tilt=0.85), 1.3, rng, hardness=0.95, thump=0.6), 1.0, 0.25, rng)


def enemy_swish(rng, variant):
    """An arm swung at someone."""
    return whoosh(rng, rng.uniform(0.25, 0.34), 250.0, 1700.0, 800.0)


def enemy_cloth(rng, variant):
    """A coat moves."""
    return rustle(rng, rng.uniform(0.25, 0.4), 500, 5000, 16.0)


def enemy_sniff(rng, variant):
    """Something takes the air in through its nose, twice."""
    def one(seconds):
        n = samples(seconds)
        return sl.band_noise(n, rng, sl.glide(n, 1500.0, 2600.0), 1200.0) * sl.env_points(n, [(0, 0), (seconds * 0.6, 1), (seconds, 0)], 1.5)
    return sl.sequence(one(0.14), one(0.2), gap=0.07)


def growl(rng: np.random.Generator, seconds: float, pitch: float, rough: float = 1.0) -> np.ndarray:
    """A throat that is not a person's: a low rattling tone through a long mouth."""
    n = samples(seconds)
    curve = pitch * (1.0 + 0.12 * sl.smooth_random(n, rng, 5.0, -1, 1)) * sl.env_points(n, [(0, 0.85), (seconds * 0.3, 1.0), (seconds, 0.8)])
    voice = sl.saw(curve, n, 40) * (0.55 + 0.45 * sl.sine(rng.uniform(24, 34) * rough, n))
    mouth = sl.body(voice, [(rng.uniform(380, 460), 5.0, 1.0), (rng.uniform(900, 1200), 6.0, 0.7), (rng.uniform(2300, 2700), 7.0, 0.35)], dry=0.15)
    air = 0.25 * sl.bandpass(sl.pink(n, rng), 600.0, 3500.0)
    return sl.saturate(mouth + air, 2.5) * sl.env_points(n, [(0, 0), (seconds * 0.15, 1), (seconds * 0.75, 0.8), (seconds, 0)], 1.2)


def enemy_growl(rng, variant):
    return room(growl(rng, rng.uniform(0.8, 1.1), rng.uniform(62, 78)), rng, 0.4, 0.16)


def enemy_hiss(rng, variant):
    """A hiss with a flutter in it."""
    n = samples(rng.uniform(0.6, 0.9))
    out = sl.band_noise(n, rng, sl.glide(n, 3800.0, 6200.0), 3500.0) * (0.6 + 0.4 * sl.sine(rng.uniform(26, 38), n)) * sl.env_bell(n, 0.35, 0.3)
    return room(out, rng, 0.3, 0.14)


def enemy_windup(rng, variant):
    """The swing before a blow."""
    return sl.mix(whoosh(rng, 0.3, 200.0, 1300.0, 700.0), 0.5 * rustle(rng, 0.3, 500, 4000, 20.0), (0.4 * growl(rng, 0.25, 110.0, 1.5), 0.02))


def enemy_hit(rng, variant):
    """A blow lands on a body."""
    n = samples(0.05)
    slap = sl.bandpass(sl.white(n, rng), 700.0, 5000.0) * sl.env_exp(n, 0.035)
    return room(sl.mix(1.2 * thud(rng, rng.uniform(65, 85), 0.22, 0.9, 1200.0), 0.8 * slap), rng, 0.3, 0.14)


def enemy_grab(rng, variant):
    """Hands close on a coat."""
    return sl.mix(0.8 * whoosh(rng, 0.18, 300.0, 1500.0, 700.0), (rustle(rng, 0.35, 500, 5000, 30.0), 0.08), (thud(rng, 90, 0.14, 0.6, 1300.0), 0.12))


def enemy_throw(rng, variant):
    """A body thrown."""
    return sl.mix(whoosh(rng, 0.4, 180.0, 1100.0, 600.0), 0.6 * rustle(rng, 0.4, 500, 4000, 24.0), (0.5 * growl(rng, 0.3, 95.0, 1.4), 0.0))


def enemy_stun(rng, variant):
    """It reels: a choked sound and a stumble."""
    return room(sl.mix(growl(rng, 0.45, 150.0, 2.0) * 0.8, (enemy_step(rng, variant), 0.3), (0.7 * enemy_step(rng, variant + 7), 0.52)), rng, 0.3, 0.14)


def enemy_sheet(rng, variant):
    """Доктор Шелест lifts a blanket to look under a cot."""
    return sl.mix(rustle(rng, 0.6, 400, 4500, 12.0), (0.4 * cot_creak(rng, variant), 0.2))


def listener_click(rng, variant):
    """«Слухач» sounds the room: a run of throat clicks, slowing."""
    clicks = []
    gap = 0.035
    at = 0.0
    for _ in range(9):
        clicks.append((sl.mix(sl.click(rng, rng.uniform(2300, 2700), 0.01, 0.3), 0.6 * wood_knock(rng, 700, 0.02, 1.0, 0.0)), at))
        at += gap
        gap *= 1.22
    return sl.reverb(sl.mix(*clicks), 1.0, 0.3, rng, bright=0.7)


def whisperer_steal(rng, variant):
    """«Шептун» takes something: a snatch and a dry laugh breathed out."""
    laugh = sl.sequence(*[0.8 * breath(rng, 0.09, False) for _ in range(4)], gap=0.05)
    return sl.mix(whoosh(rng, 0.16, 500.0, 2600.0, 1200.0), (0.7 * laugh, 0.15))


ENEMY_RU = {"step": "Шаги", "step_heavy": "Тяжёлые шаги", "step_iron": "Железная поступь", "step_soft": "Шорох босых ног",
            "step_boot": "Шаги в сапогах", "skitter": "Что-то ползёт", "paw": "Лапы по полу", "creak": "Хруст суставов", "bones": "Щёлкают кости",
            "clang": "Удар по металлу", "swish": "Взмах", "cloth": "Шорох ткани", "sniff": "Что-то принюхивается", "growl": "Рычание",
            "hiss": "Шипение"}
ENEMY_EN = {"step": "Footsteps", "step_heavy": "Heavy footsteps", "step_iron": "An iron tread", "step_soft": "Bare feet shuffle",
            "step_boot": "Boots", "skitter": "Something crawls", "paw": "Paws on the floor", "creak": "Joints crack", "bones": "Bones click",
            "clang": "Metal is struck", "swish": "A swing", "cloth": "Cloth rustles", "sniff": "Something sniffs", "growl": "A growl", "hiss": "A hiss"}

for _name, _maker, _kind, _variants, _volume, _reach in (
        ("step", enemy_step, "soft", 5, 1.0, 16.0), ("step_heavy", enemy_step_heavy, "mid", 4, 1.0, 24.0), ("step_iron", enemy_step_iron, "mid", 4, 0.9, 20.0),
        ("step_soft", enemy_step_soft, "soft", 4, 0.9, 12.0), ("step_boot", enemy_step_boot, "soft", 4, 1.0, 16.0),
        ("skitter", enemy_skitter, "tick", 5, 1.0, 14.0), ("paw", enemy_paw, "tick", 4, 1.0, 12.0), ("creak", enemy_creak, "soft", 4, 0.9, 12.0),
        ("bones", enemy_bones, "tick", 4, 1.0, 10.0), ("clang", enemy_clang, "loud", 3, 0.8, 24.0), ("swish", enemy_swish, "soft", 3, 1.0, 10.0),
        ("cloth", enemy_cloth, "soft", 3, 0.8, 8.0), ("sniff", enemy_sniff, "soft", 2, 1.0, 12.0), ("growl", enemy_growl, "mid", 3, 0.9, 20.0),
        ("hiss", enemy_hiss, "mid", 3, 0.8, 16.0)):
    add(f"enemy.{_name}", _maker, _kind, _variants, _volume, _reach, ENEMY_RU[_name], ENEMY_EN[_name])

add("enemy.windup", enemy_windup, "mid", 3, 0.9, 12.0, "Замах", "A swing is coming")
add("enemy.hit", enemy_hit, "loud", 3, 0.9, 16.0, "Удар", "A blow lands")
add("enemy.grab", enemy_grab, "mid", 2, 1.0, 12.0, "Захват", "A grab")
add("enemy.throw", enemy_throw, "mid", 2, 1.0, 14.0, "Бросок", "A body is thrown")
add("enemy.stun", enemy_stun, "mid", 2, 0.9, 14.0, "Враг оглушён", "An enemy reels")
add("enemy.sheet", enemy_sheet, "soft", 2, 1.0, 10.0, "Кто-то заглядывает под койку", "Someone looks under a cot")
add("listener.click", listener_click, "mid", 3, 1.0, 20.0, "Слухач щёлкает", "The Listener clicks")
add("whisperer.steal", whisperer_steal, "soft", 2, 1.0, 8.0, "Что-то выхватили из рук", "Something is snatched")


# --- The interface ----------------------------------------------------------------------------------------------

def ui_ping(rng, variant):
    """A mark for the team: a soft blip."""
    n = samples(0.3)
    blip = (sl.sine(1318.5, n) + 0.3 * sl.sine(2637.0, n)) * sl.env_exp(n, 0.22, 0.004)
    return sl.widen(sl.reverb(blip, 0.6, 0.25, rng, bright=0.7), rng, 0.3)


def ui_stamp(rng, variant):
    """The rating stamped onto the form."""
    n = samples(0.05)
    paper = sl.bandpass(sl.white(n, rng), 900.0, 6000.0) * sl.env_exp(n, 0.03)
    return sl.widen(sl.reverb(sl.mix(1.3 * thud(rng, 70, 0.3, 0.8, 1500.0), 0.6 * paper, (0.5 * wood_knock(rng, 130, 0.15, 0.4, 0.6), 0.01)), 0.8, 0.25, rng),
                    rng, 0.25)


def ui_mic(rng, variant):
    """The microphone hears you: one small tick in the ear."""
    return sl.click(rng, 2200.0, 0.01, 0.2)


add("ui.ping", ui_ping, "soft", 1, 1.0, 0.0, "Метка", "A mark")
add("ui.stamp", ui_stamp, "loud", 1, 0.9, 0.0, "Штамп", "A stamp")
add("ui.mic", ui_mic, "tick", 1, 1.0, 0.0)
