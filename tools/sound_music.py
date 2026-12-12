"""The music, the accents and the hum of the building (stage 10).

The music director of the client plays six layers, one for each state a player can be in, and fades between them. A
layer must be told from the others with the eyes shut, so each has its own signature:

    calm      a low drone and far glass tones            nobody knows you are here
    tension   trembling strings in a dissonance          something noticed something
    search    a clock that ticks and a probing glide     they lost you and look for you
    chase     drums and a bass that does not let go      run
    hiding    a thin held tone over a dull rumble        you are shut in: your breath and heart are on top
    downed    slow hollow swells, as from under water    you are on the floor

All of them are in D minor, so two layers heard at once during a fade agree. None of them has a pulse like a heart:
the heartbeat is the game's own sign that an enemy is near. The accents («стингеры») mark the moment a state changes.
"""

from __future__ import annotations

import math

import numpy as np

import soundlib as sl
from soundlib import SR, samples
from sound_designs import add, glass_tink, hinge, relay, sheet, spark, thud, wood_knock

D1, D2, D3, D4, D5 = 36.708, 73.416, 146.832, 293.665, 587.33


def n_(semitones: float, base: float = D3) -> float:
    return base * 2.0 ** (semitones / 12.0)


# --- Instruments ------------------------------------------------------------------------------------------------

def wide(left: np.ndarray, right: np.ndarray) -> np.ndarray:
    return np.stack([left, right], axis=1)


def pad(freqs: list[float], seconds: float, rng: np.random.Generator, cutoff: float = 1200.0, detune: float = 0.006,
        voices: int = 3, harmonics: int = 14) -> np.ndarray:
    """A sustained chord of detuned saws behind a low-pass: strings, an organ, a choir of machines. Stereo."""
    n = samples(seconds)
    sides = []
    for _ in range(2):
        total = np.zeros(n)
        for freq in freqs:
            for _voice in range(voices):
                drift = 1.0 + detune * rng.uniform(-1.0, 1.0) + 0.0015 * sl.smooth_random(n, rng, 0.4, -1.0, 1.0)
                total += sl.saw(freq * drift, n, harmonics, rng.uniform(0, sl.TAU))
        sides.append(sl.lowpass(total / (len(freqs) * voices), cutoff, 2))
    return wide(*sides)


def bowed(freq: float, seconds: float, rng: np.random.Generator, attack: float = 0.6, bright: float = 0.3) -> np.ndarray:
    """A glass rim or a bowed plate: a pure tone with a slow start, a faint octave and breath in it."""
    n = samples(seconds)
    vibrato = 1.0 + 0.003 * sl.sine(rng.uniform(4.2, 5.4), n, rng.uniform(0, sl.TAU))
    tone = sl.sine(freq * vibrato, n) + bright * sl.sine(freq * 2.003 * vibrato, n) + 0.5 * bright * sl.sine(freq * 3.01 * vibrato, n)
    air = 0.04 * sl.band_noise(n, rng, freq * 2.0, freq * 0.5)
    env = sl.env_points(n, [(0, 0), (attack, 1), (seconds * 0.6, 0.7), (seconds, 0)], 1.3)
    return (tone + air) * env


def bell_note(freq: float, seconds: float, rng: np.random.Generator, bright: float = 1.0) -> np.ndarray:
    """A vibraphone bar of the studio: the ident of the broadcast is played on it."""
    n = samples(seconds)
    index = 2.2 * bright * sl.env_exp(n, seconds * 0.35)
    tone = sl.fm(freq, 3.5, index, n) + 0.35 * sl.sine(freq * 0.5, n)
    return tone * sl.env_exp(n, seconds, 0.003) * (1.0 + 0.12 * sl.sine(5.2, n))


def kick(rng: np.random.Generator, freq: float = 48.0, seconds: float = 0.22) -> np.ndarray:
    n = samples(seconds)
    tone = sl.sine(sl.glide(n, freq * 3.4, freq, 0.35), n) * sl.env_exp(n, seconds * 0.9, 0.001)
    return sl.mix(sl.saturate(tone * 1.6, 1.8), 0.25 * sl.click(rng, 1800.0, 0.006, 0.9))


def snare(rng: np.random.Generator, seconds: float = 0.16) -> np.ndarray:
    n = samples(seconds)
    drum = sl.sine(sl.glide(n, 260.0, 170.0), n) * sl.env_exp(n, 0.09, 0.001)
    wires = sl.bandpass(sl.white(n, rng), 1400.0, 8500.0) * sl.env_exp(n, seconds * 0.8, 0.001)
    return 0.7 * drum + wires


def tick(rng: np.random.Generator, freq: float) -> np.ndarray:
    """One beat of the clock: a small wooden knock with a ring."""
    return sl.mix(wood_knock(rng, freq, 0.07, 0.9, 0.15), 0.4 * sl.click(rng, freq * 3.1, 0.012, 0.2))


def pluck(freq: float, seconds: float, rng: np.random.Generator) -> np.ndarray:
    """A low plucked string."""
    n = samples(seconds)
    tone = sl.saw(freq, n, 18)
    cutoff_env = sl.env_exp(n, seconds * 0.4)
    bright = sl.lowpass(tone, 2400.0) * cutoff_env + sl.lowpass(tone, 500.0) * (1.0 - cutoff_env)
    return bright * sl.env_exp(n, seconds, 0.002)


def place(total: float, events: list[tuple[float, np.ndarray]], tail: float = 0.0) -> np.ndarray:
    """Sounds at their times on a stereo canvas of `total` (+ `tail`) seconds."""
    n = samples(total + tail)
    out = np.zeros((n, 2))
    for at, data in events:
        start = samples(at) if at > 0 else 0
        if data.ndim == 1:
            data = np.stack([data, data], axis=1)
        end = min(n, start + len(data))
        if end > start:
            out[start:end] += data[:end - start]
    return out


def fold(x: np.ndarray, seconds: float) -> np.ndarray:
    """A loop of exactly `seconds`: whatever rings on after its end is laid over its start."""
    n = samples(seconds)
    out = np.array(x[:n], copy=True)
    rest = x[n:]
    while len(rest) > 0:
        part = rest[:n]
        out[:len(part)] += part
        rest = rest[n:]
    return out


def hall(x: np.ndarray, rng: np.random.Generator, rt60: float = 2.4, wet: float = 0.3, bright: float = 0.45) -> np.ndarray:
    return sl.reverb(x, rt60, wet, rng, bright=bright, predelay=0.02, size=1.8)


# --- The six layers ---------------------------------------------------------------------------------------------

def music_calm(rng, variant):
    seconds, overlap = 32.0, 4.0
    total = seconds + overlap
    n = samples(total)
    # The drone: D and its fifth, each beating slowly against a twin, warm rather than deep.
    drone = wide(sl.sine(D2, n) * 0.5 + sl.sine(D3 * 1.0009, n) + 0.6 * sl.sine(n_(7), n),
                 sl.sine(D2 * 1.001, n) * 0.5 + sl.sine(D3, n) + 0.6 * sl.sine(n_(7) * 1.0011, n))
    drone *= (0.7 + 0.3 * sl.smooth_random(n, rng, 0.12))[:, None]
    warm = pad([D2, n_(7, D2), D3], total, rng, cutoff=520.0, detune=0.004, voices=2, harmonics=10)
    warm *= (0.6 + 0.4 * sl.smooth_random(n, rng, 0.1))[:, None]
    # Air in the ducts.
    air = wide(sl.band_noise(n, rng, 2600.0 + 900.0 * sl.smooth_random(n, rng, 0.08, -1, 1), 1800.0),
               sl.band_noise(n, rng, 2900.0 + 900.0 * sl.smooth_random(n, rng, 0.08, -1, 1), 1800.0))
    air *= (0.4 + 0.6 * sl.smooth_random(n, rng, 0.15))[:, None]
    # Far glass tones of the D minor ninth, every few seconds, each from its own side.
    notes = [n_(7, D4), n_(12, D4), n_(15, D4), n_(14, D4), n_(10, D4), n_(19, D4), n_(3, D4)]
    events = []
    at = 2.0
    while at < total - 7.0:
        tone = bowed(notes[int(rng.integers(0, len(notes)))], rng.uniform(5.0, 7.0), rng, attack=rng.uniform(1.2, 2.2), bright=0.2)
        events.append((at, sl.pan(tone, rng.uniform(-0.7, 0.7))))
        at += rng.uniform(4.5, 7.5)
    glass = hall(place(total, events), rng, 4.0, 0.7, 0.4)[:n]
    return sl.loop(sl.level(drone, -20) + sl.level(warm, -22) + sl.level(air, -38) + sl.level(glass, -24), overlap)


def music_tension(rng, variant):
    seconds, overlap = 24.0, 3.0
    total = seconds + overlap
    n = samples(total)
    # Trembling strings on D, E flat and A flat: a minor second and a tritone, never resolved.
    strings = pad([D3, n_(1), n_(6), n_(12), n_(13)], total, rng, cutoff=1900.0, detune=0.008, voices=3)
    tremolo = 0.55 + 0.45 * sl.sine(7.1 + 0.6 * sl.smooth_random(n, rng, 0.3, -1, 1), n) ** 2
    swell = 0.45 + 0.55 * sl.smooth_random(n, rng, 0.22) ** 1.5
    strings *= (tremolo * swell)[:, None]
    # A high whistle of two tones a hair apart.
    whistle = wide(sl.sine(n_(31), n) + sl.sine(n_(31) * 1.004, n), sl.sine(n_(31) * 1.002, n) + sl.sine(n_(32) * 0.999, n))
    whistle *= (sl.smooth_random(n, rng, 0.18) ** 2)[:, None]
    rumble = sl.bandpass(sl.brown(n, rng), 45.0, 140.0)
    rumble = np.stack([rumble, rumble], axis=1) * (0.5 + 0.5 * sl.smooth_random(n, rng, 0.1))[:, None]
    # Bowed metal rising out of the dark now and then.
    events = []
    at = 3.0
    while at < total - 6.0:
        length = rng.uniform(3.0, 4.5)
        m = samples(length)
        screech = sl.fm(sl.glide(m, n_(13) * 2, n_(14) * 2), 1.414, 2.5 * sl.env_bell(m, 0.7, 0.2), m) * sl.env_bell(m, 0.72, 0.18)
        events.append((at, sl.pan(screech, rng.uniform(-0.8, 0.8))))
        at += rng.uniform(6.0, 9.0)
    metal = hall(place(total, events), rng, 3.2, 0.6)[:n]
    return sl.loop(sl.level(strings, -18) + sl.level(whistle, -40) + sl.level(rumble, -26) + sl.level(metal, -27), overlap)


def music_search(rng, variant):
    beat = 0.6  # 100 beats a minute
    bars = 8
    seconds = bars * 4 * beat
    events = []
    # The clock: tick on the beat, tock between, the bar's first beat a little heavier.
    for i in range(bars * 4):
        at = i * beat
        events.append((at, sl.pan((0.9 if i % 4 == 0 else 0.6) * tick(rng, 950.0), -0.25)))
        events.append((at + beat * 0.5 + 0.012, sl.pan(0.45 * tick(rng, 700.0), 0.25)))
    # Low plucks: D, F, a breath, D — the question asked again and again.
    for bar in range(bars):
        start = bar * 4 * beat
        for step, semis in ((0.0, 0), (1.5, 3), (2.5, 0), (3.5, -2 if bar % 2 else 5)):
            events.append((start + step * beat, 0.5 * pluck(n_(semis, D2), 1.1, rng)))
    dry = place(seconds, events, tail=3.0)
    wet = hall(dry, rng, 1.8, 0.35, 0.5)
    overlap = 2.0
    n = samples(seconds + overlap)
    # The probing glide: up for two bars, down for two, like a lamp swept along a corridor. (The glide repeats every
    # four bars, so the crossfade of the loop joins it to itself.)
    sweep = 620.0 + 260.0 * np.sin(sl.TAU * np.arange(n) / SR / (16 * beat) - math.pi / 2)
    glide_l = sl.sine(sweep * (1.0 + 0.004 * sl.sine(5.5, n)), n)
    glide_r = sl.sine(sweep * 1.003 * (1.0 + 0.004 * sl.sine(5.1, n)), n)
    probe = wide(glide_l, glide_r)
    drone = wide(sl.sine(D2, n) + 0.8 * sl.sine(D2 * 2.001, n), sl.sine(D2 * 1.001, n) + 0.8 * sl.sine(D2 * 2.0, n))
    low = pad([D2, n_(1, D2) * 2], seconds + overlap, rng, cutoff=520.0, detune=0.005, voices=2, harmonics=10)
    return sl.level(fold(wet, seconds), -19) + sl.loop(sl.level(probe, -31) + sl.level(drone, -27) + sl.level(low, -25), overlap)


def music_chase(rng, variant):
    beat = 0.4  # 150 beats a minute
    step = beat / 4.0
    bars = 16
    seconds = bars * 4 * beat
    kick_pattern = "x...x...x..x.x.."
    bass_notes = [0, 0, 3, 0, 0, 0, 6, 5]  # D D F D | D D A flat G: the tritone that will not sit still
    drums, bass_line, brass = [], [], []
    for bar in range(bars):
        start = bar * 4 * beat
        for i, mark in enumerate(kick_pattern):
            if mark == "x":
                drums.append((start + i * step, kick(rng)))
            # Sixteenths on a closed hat, the off-beats louder: the hurry of it.
            hat_n = samples(0.03)
            hat = sl.highpass(sl.white(hat_n, rng), 7000.0) * sl.env_exp(hat_n, 0.02)
            drums.append((start + i * step, sl.pan((0.16 if i % 4 == 2 else 0.07) * hat, 0.35)))
        drums.append((start + 1 * beat, sl.pan(0.8 * snare(rng), 0.15)))
        drums.append((start + 3 * beat, sl.pan(0.9 * snare(rng), -0.15)))
        if bar % 4 == 3:
            # A fill into the next phrase.
            for j in range(6):
                drums.append((start + 3 * beat + j * step * 0.66, sl.pan((0.4 + 0.08 * j) * snare(rng, 0.08), -0.4 + 0.15 * j)))
        for eighth in range(8):
            semis = bass_notes[eighth] if bar % 2 == 0 else bass_notes[(eighth + 4) % 8]
            m = samples(beat * 0.5)
            raw = sl.saw(n_(semis, D2), m, 30) + 0.6 * sl.square(n_(semis, D2), m, 12)
            env = sl.env_exp(m, 0.16, 0.002)
            bass = sl.saturate(sl.lowpass(raw, 700.0) + sl.lowpass(raw, 3600.0) * env, 3.0) * sl.env_exp(m, 0.3, 0.002)
            bass_line.append((start + eighth * beat * 0.5, bass))
        if bar % 2 == 1:
            # A stab of brass on the last half-beat: D, E flat, A.
            stab_n = samples(0.5)
            stab = sum(sl.saw(n_(s, D4) * (1 + 0.004 * k), stab_n, 16) for k, s in enumerate((0, 1, 7, 12, 13)))
            stab = sl.lowpass(stab, 3600.0) * sl.env_exp(stab_n, 0.4, 0.004)
            brass.append((start + 3.5 * beat, sl.widen(sl.saturate(stab * 0.3, 2.0), rng, 0.5)))
    dry = sl.level(place(seconds, drums, tail=2.0), -19) + sl.level(place(seconds, bass_line, tail=2.0), -21) \
        + sl.level(place(seconds, brass, tail=2.0), -30)
    wet = sl.reverb(dry, 0.9, 0.16, rng, bright=0.5, size=1.0)
    overlap = 1.6
    n = samples(seconds + overlap)
    # A siren of a glide every four bars, rising for two of them (silent where the loop joins itself).
    phrase = 16 * beat
    position = (np.arange(n) / SR) % phrase
    rise = np.clip((position - phrase * 0.5) / (phrase * 0.5), 0.0, 1.0)
    siren = sl.lowpass(sl.saw(n_(12) * 2.0 ** (rise * 7.0 / 12.0), n, 10) * rise ** 2, 2600.0)
    drone = sl.sine(D2, n) + 0.5 * sl.sine(D3, n)
    bed = sl.level(np.stack([siren, siren * 0.9], axis=1), -32) + sl.level(np.stack([drone, drone], axis=1), -30)
    return fold(wet, seconds) + sl.loop(bed, overlap)


def music_hiding(rng, variant):
    seconds, overlap = 20.0, 3.0
    total = seconds + overlap
    n = samples(total)
    # The dull pressure of a shut box: what is left of the building through a steel door.
    rumble = sl.bandpass(sl.brown(n, rng), 40.0, 110.0) * (0.6 + 0.4 * sl.smooth_random(n, rng, 0.1))
    pressure_l = sl.lowpass(sl.pink(n, rng), 320.0) * (0.6 + 0.4 * sl.smooth_random(n, rng, 0.15))
    pressure_r = sl.lowpass(sl.pink(n, rng), 320.0) * (0.6 + 0.4 * sl.smooth_random(n, rng, 0.15))
    sub = sl.sine(D2, n) + 0.8 * sl.sine(D2 * 1.004, n) + 0.5 * sl.sine(D3 * 0.999, n)
    low = sl.level(np.stack([rumble, rumble], axis=1), -27) + sl.level(wide(pressure_l, pressure_r), -27) + sl.level(np.stack([sub, sub], axis=1), -25)
    # The held tone: string harmonics so thin they are almost a ringing in the ears.
    thin = wide(sl.sine(n_(43), n) + 0.6 * sl.sine(n_(43) * 1.0035, n) + 0.4 * sl.sine(n_(50), n),
                sl.sine(n_(43) * 1.0017, n) + 0.6 * sl.sine(n_(43) * 0.998, n) + 0.4 * sl.sine(n_(50) * 1.002, n))
    thin *= (0.55 + 0.45 * sl.smooth_random(n, rng, 0.25))[:, None]
    held = pad([n_(24), n_(25)], total, rng, cutoff=1100.0, detune=0.003, voices=2, harmonics=6)
    held *= (0.5 + 0.5 * sl.smooth_random(n, rng, 0.15))[:, None]
    return sl.loop(low + sl.level(thin, -36) + sl.level(held, -27), overlap)


def music_downed(rng, variant):
    seconds, overlap = 20.0, 3.0
    total = seconds + overlap
    n = samples(total)
    wobble = 1.0 + 0.006 * sl.sine(0.23, n) + 0.003 * sl.smooth_random(n, rng, 0.5, -1, 1)
    low = sl.sine(D2 * wobble, n) + 0.7 * sl.sine(D3 * wobble, n)
    water_l = sl.bandpass(sl.pink(n, rng), 90.0, 420.0) * (0.3 + 0.7 * sl.smooth_random(n, rng, 0.12))
    water_r = sl.bandpass(sl.pink(n, rng), 90.0, 420.0) * (0.3 + 0.7 * sl.smooth_random(n, rng, 0.12))
    # Hollow fifths that swell and go, like a record slowing down.
    events = []
    at = 1.0
    while at < total - 6.5:
        length = rng.uniform(5.0, 6.5)
        m = samples(length)
        bend = sl.glide(m, 1.0, 0.985, 2.0)
        tone = (sl.sine(D3 * bend, m) + 0.7 * sl.sine(n_(7) * bend, m) + 0.5 * sl.sine(D4 * bend, m) + 0.2 * sl.sine(n_(7, D4) * bend, m)) * sl.env_bell(m, 0.6, 0.22)
        events.append((at, sl.pan(tone, rng.uniform(-0.5, 0.5))))
        at += rng.uniform(3.5, 5.0)
    swells = hall(place(total, events), rng, 4.5, 0.8, 0.25)[:n]
    bed = sl.level(np.stack([low, low], axis=1), -25) + sl.level(wide(water_l, water_r), -24) + sl.level(swells, -19)
    return sl.loop(sl.lowpass(bed, 1600.0, 2), overlap)


add("music.calm", music_calm, "music", 1, 1.0, 0.0, stream=True)
add("music.tension", music_tension, "music", 1, 1.0, 0.0, stream=True)
add("music.search", music_search, "music", 1, 1.0, 0.0, stream=True)
add("music.chase", music_chase, "music", 1, 1.0, 0.0, stream=True)
add("music.hiding", music_hiding, "music", 1, 1.0, 0.0, stream=True)
add("music.downed", music_downed, "music", 1, 1.0, 0.0, stream=True)


# --- Accents ----------------------------------------------------------------------------------------------------

def boom(rng: np.random.Generator, freq: float = 34.0, seconds: float = 1.4) -> np.ndarray:
    n = samples(seconds)
    tone = sl.sine(sl.glide(n, freq * 2.8, freq, 0.3), n) * sl.env_exp(n, seconds, 0.002)
    return sl.saturate(tone * 1.5, 1.6) + 0.4 * sl.lowpass(sl.white(n, rng), 900.0) * sl.env_exp(n, 0.25, 0.001)


def cluster(semitones: tuple[int, ...], seconds: float, rng: np.random.Generator, cutoff: float = 2600.0, base: float = D3) -> np.ndarray:
    """A chord of brass struck at once."""
    n = samples(seconds)
    total = np.zeros(n)
    for s in semitones:
        total += sl.saw(n_(s, base) * (1.0 + 0.004 * rng.uniform(-1, 1)), n, 18, rng.uniform(0, sl.TAU))
    env = sl.env_exp(n, seconds, 0.004)
    return sl.lowpass(total / len(semitones), cutoff) * env + sl.lowpass(total / len(semitones), cutoff * 2.5) * sl.env_exp(n, seconds * 0.2, 0.002) * 0.6


def stinger_spotted(rng, variant):
    """They have seen you. The loudest accent of all: nothing else sounds like it."""
    swell_n = samples(0.14)
    swell = sl.band_noise(swell_n, rng, sl.glide(swell_n, 900.0, 5000.0), 3000.0) * np.linspace(0.0, 1.0, swell_n) ** 3
    shriek_n = samples(0.7)
    shriek = sl.fm(sl.glide(shriek_n, 2650.0, 1870.0, 0.6), 1.414, 3.0, shriek_n) * sl.env_exp(shriek_n, 0.6, 0.002)
    burst = sl.bandpass(sl.white(samples(0.12), rng), 400.0, 9000.0) * sl.env_exp(samples(0.12), 0.09)
    hit = sl.mix(sl.level(boom(rng), -17), sl.level(cluster((0, 1, 6, 12, 13, 18), 1.6, rng, 3400.0), -12), sl.level(shriek, -22),
                 sl.level(burst, -16))
    return hall(sl.mix(sl.widen(sl.level(swell, -18), rng, 0.5), (sl.widen(hit, rng, 0.35), 0.14)), rng, 2.2, 0.35)


def stinger_heard(rng, variant):
    """Something heard you: a question of two notes, a minor second apart."""
    first = bowed(n_(24), 0.55, rng, attack=0.06, bright=0.35)
    second = bowed(n_(25), 0.9, rng, attack=0.06, bright=0.35)
    return hall(sl.mix(sl.pan(0.5 * first, -0.3), (sl.pan(0.6 * second, 0.3), 0.3), sl.widen(0.4 * thud(rng, 50.0, 0.4, 0.2, 300.0), rng, 0.2)), rng, 2.0, 0.4)


def stinger_lost(rng, variant):
    """They lost you: the chord of the chase slides down and lets go."""
    n = samples(1.8)
    bend = sl.glide(n, 1.0, 2.0 ** (-4.0 / 12.0), 0.8)
    chord = sum(sl.saw(n_(s, D4) * bend * (1.0 + 0.003 * k), n, 16) for k, s in enumerate((0, 1, 7)))
    out = sl.lowpass(chord / 3.0, 2400.0) * sl.env_points(n, [(0, 0), (0.05, 1), (1.8, 0)], 1.6)
    air_n = samples(1.2)
    air = sl.band_noise(air_n, rng, sl.glide(air_n, 3000.0, 800.0), 1500.0) * sl.env_bell(air_n, 0.3, 0.25)
    return hall(sl.mix(sl.widen(out, rng, 0.5), (sl.widen(0.25 * air, rng, 0.6), 0.2)), rng, 2.4, 0.4)


def stinger_clear(rng, variant):
    """Nobody is after you any more: an open fifth, warm, with room to breathe."""
    seconds = 3.2
    n = samples(seconds)
    chord = sum(g * sl.sine(f, n) + 0.15 * g * sl.sine(f * 2.0, n) for f, g in ((D3, 1.0), (n_(7), 0.8), (D4, 0.6), (n_(14), 0.25), (n_(19, D4), 0.08),
                                                                                (n_(24, D4), 0.04)))
    out = chord * sl.env_points(n, [(0, 0), (0.7, 1), (1.4, 0.8), (seconds, 0)], 1.4)
    return hall(sl.widen(0.5 * out, rng, 0.5), rng, 3.0, 0.5, 0.4)


def stinger_grab(rng, variant):
    """Hands on you: a shriek of metal."""
    n = samples(0.9)
    shriek = sl.fm(sl.glide(n, 820.0, 1100.0, 0.5), 1.414, 9.0 * sl.env_exp(n, 0.7) + 2.0, n) * sl.env_exp(n, 0.8, 0.002)
    return hall(sl.widen(sl.mix(sl.level(shriek, -14), sl.level(boom(rng, 40.0, 1.0), -18), sl.level(cluster((0, 1, 6), 0.8, rng, 3500.0, D4), -16)),
                         rng, 0.4), rng, 1.6, 0.3)


def stinger_down(rng, variant):
    """You are on the floor: the world drops an octave and goes dull."""
    n = samples(2.4)
    fall = (sl.sine(sl.glide(n, 440.0, 110.0, 0.6), n) + 0.5 * sl.sine(sl.glide(n, 660.0, 165.0, 0.6), n)) * sl.env_points(n, [(0, 0), (0.05, 1), (2.4, 0)], 1.4)
    wash = sl.bandpass(sl.pink(n, rng), 120.0, 700.0) * sl.env_points(n, [(0, 0), (0.3, 1), (2.4, 0)])
    return hall(sl.widen(sl.mix(sl.level(boom(rng, 36.0, 1.8), -17), sl.level(fall, -15), sl.level(wash, -20)), rng, 0.4), rng, 3.0, 0.45, 0.25)


def stinger_teammate_down(rng, variant):
    """A teammate is on the floor: one toll of a low bell."""
    modes = sl.modes_of(D3, sl.BELL, 3.2, rng, tilt=0.82, spread=0.004)
    toll = sl.strike(modes, 3.4, rng, hardness=0.5, thump=0.3, thump_freq=73.0)
    return hall(sl.widen(toll, rng, 0.35), rng, 3.5, 0.5, 0.35)


def stinger_revive(rng, variant):
    """Someone is back on their feet: air rushing in, and for once a major third."""
    swell_n = samples(1.0)
    swell = sl.band_noise(swell_n, rng, sl.glide(swell_n, 1500.0, 7000.0), 3000.0) * np.linspace(0.0, 1.0, swell_n) ** 2.5
    chord = sl.mix(bell_note(D4, 1.6, rng, 0.6), bell_note(n_(4, D4), 1.6, rng, 0.6), bell_note(n_(7, D4), 1.6, rng, 0.6))
    return hall(sl.mix(sl.widen(0.3 * swell, rng, 0.6), (sl.widen(0.4 * chord, rng, 0.4), 0.95)), rng, 2.4, 0.4)


def stinger_task(rng, variant):
    """A task is done: two notes up a fourth, small and dry."""
    return hall(sl.mix(sl.pan(0.5 * bell_note(n_(7, D4), 0.5, rng, 0.5), -0.2), (sl.pan(0.55 * bell_note(n_(12, D4), 0.9, rng, 0.5), 0.2), 0.14)), rng, 1.4, 0.25)


IDENT = (12, 7, 15, 14)  # D, A, F, E — the signature of «Полночный эфир»: it ends on the ninth and never comes home


def ident(rng: np.random.Generator, notes=IDENT, step: float = 0.26, last: float = 1.8, bright: float = 0.9) -> np.ndarray:
    parts = []
    for i, semis in enumerate(notes):
        parts.append((sl.pan(0.5 * bell_note(n_(semis, D4), last if i == len(notes) - 1 else 0.9, rng, bright), -0.3 + 0.2 * i), i * step))
    return sl.mix(*parts)


def stinger_stage(rng, variant):
    """A stage of the trial is done: the ident of the broadcast."""
    return hall(ident(rng), rng, 2.4, 0.35)


def applause(rng: np.random.Generator, seconds: float, crowd: int = 260) -> np.ndarray:
    """The audience nobody has seen: hands clapping somewhere behind the glass."""
    def clap(r):
        m = samples(0.018)
        return sl.bandpass(sl.white(m, r), r.uniform(900, 1500), r.uniform(2600, 4200)) * sl.env_exp(m, 0.012)
    left = sl.scatter(seconds, rng, clap, crowd, spread=0.9, gain_fall=0.0)
    right = sl.scatter(seconds, rng, clap, crowd, spread=0.9, gain_fall=0.0)
    n = len(left)
    shape = sl.env_points(n, [(0, 0), (0.5, 1), (seconds * 0.6, 0.8), (seconds, 0)], 1.3)
    return sl.lowpass(wide(left, right) * shape[:, None], 5000.0)


def stinger_win(rng, variant):
    """The trial is passed: the ident comes home at last (a D major chord), and the unseen audience applauds."""
    tune = ident(rng, (12, 15, 19, 24), 0.22, 2.6)
    chord = sl.mix(*[(sl.pan(0.25 * bell_note(n_(s, D4), 2.6, rng, 0.5), p), 0.9) for s, p in ((0, -0.5), (4, 0.0), (7, 0.5), (12, 0.2))])
    return sl.mix(sl.level(hall(sl.mix(tune, chord), rng, 2.8, 0.4), -17), (sl.level(hall(applause(rng, 3.4), rng, 1.6, 0.5, 0.3), -26), 1.0))


def stinger_lose(rng, variant):
    """The trial is lost: the ident runs down like a tape stopped by hand, into static. A few hands clap anyway."""
    tune = ident(rng, IDENT, 0.26, 1.2)
    n = len(tune)
    # Slow the tape: read it at a falling speed.
    speed = np.clip(1.0 - np.maximum(0.0, np.arange(n) / SR - 0.5) / 1.5, 0.08, 1.0)
    index = np.cumsum(speed)
    index = index[index < n - 1]
    stopped = np.stack([np.interp(index, np.arange(n), tune[:, c]) for c in range(2)], axis=1)
    static_n = samples(1.4)
    static = sl.bandpass(sl.white(static_n, rng), 800.0, 7000.0) * sl.smooth_random(static_n, rng, 30.0) ** 2 * sl.env_points(static_n, [(0, 0), (0.2, 1), (1.4, 0)])
    return sl.mix(hall(sl.mix(sl.level(stopped, -16), (sl.widen(sl.level(boom(rng, 36.0, 1.6), -20), rng, 0.3), 1.2)), rng, 2.6, 0.4),
                  (sl.widen(sl.level(static, -30), rng, 0.6), 1.3), (sl.level(hall(applause(rng, 2.2, 40), rng, 1.6, 0.5, 0.3), -30), 2.0))


def broadcast_peak(rng, variant):
    """«Диктор» on the air, pleased: the first two notes of the ident, upwards."""
    return hall(ident(rng, (7, 12), 0.16, 1.0, 1.1), rng, 1.6, 0.3)


def broadcast_lull(rng, variant):
    """«Диктор» on the air, bored: two notes down, and he is waiting."""
    return hall(ident(rng, (8, 3), 0.3, 1.3, 0.6), rng, 1.8, 0.35)


add("stinger.spotted", stinger_spotted, "stinger", 1, 1.0, 0.0, "Вас заметили", "You have been seen")
add("stinger.heard", stinger_heard, "stinger", 1, 0.7, 0.0, "Вас услышали", "Something heard you")
add("stinger.lost", stinger_lost, "stinger", 1, 0.8, 0.0, "Вас потеряли из виду", "They lost sight of you")
add("stinger.clear", stinger_clear, "stinger", 1, 0.8, 0.0, "Погоня позади", "Nobody is after you")
add("stinger.grab", stinger_grab, "stinger", 1, 1.0, 0.0, "Вас схватили", "You are grabbed")
add("stinger.down", stinger_down, "stinger", 1, 1.0, 0.0, "Вы без сознания", "You are down")
add("stinger.teammate_down", stinger_teammate_down, "stinger", 1, 0.9, 0.0, "Товарищ без сознания", "A teammate is down")
add("stinger.revive", stinger_revive, "stinger", 1, 0.8, 0.0, "Снова на ногах", "Back on your feet")
add("stinger.task", stinger_task, "stinger", 1, 0.7, 0.0, "Задача выполнена", "A task is done")
add("stinger.stage", stinger_stage, "stinger", 1, 0.9, 0.0, "Этап пройден", "A stage is done")
add("stinger.win", stinger_win, "stinger", 1, 1.0, 0.0, "Испытание пройдено", "The trial is passed")
add("stinger.lose", stinger_lose, "stinger", 1, 1.0, 0.0, "Испытание провалено", "The trial is lost")
add("broadcast.peak", broadcast_peak, "stinger", 1, 0.8, 0.0, "Диктор в эфире", "The announcer is on the air")
add("broadcast.lull", broadcast_lull, "stinger", 1, 0.8, 0.0, "Диктор скучает", "The announcer is bored")


# --- The hum of the building -----------------------------------------------------------------------------------

def amb_lit(rng, variant):
    """Where the lamps burn: the mains in the tubes, the ballasts, the air in the ducts."""
    seconds, overlap = 20.0, 2.0
    total = seconds + overlap
    n = samples(total)
    drift = 0.8 + 0.2 * sl.smooth_random(n, rng, 0.2)
    hum = sum(g * sl.sine(100.0 * k, n, rng.uniform(0, sl.TAU)) for k, g in ((1, 1.0), (2, 0.45), (3, 0.3), (4, 0.12), (6, 0.06))) * drift
    buzz = 0.02 * sl.saturate(sl.saw(100.0, n, 60), 3.0)
    buzz = sl.bandpass(buzz, 1800.0, 7000.0) * (0.6 + 0.4 * sl.smooth_random(n, rng, 0.7))
    air_l = sl.lowpass(sl.brown(n, rng), 160.0) * 0.5 + 0.08 * sl.band_noise(n, rng, 520.0, 500.0)
    air_r = sl.lowpass(sl.brown(n, rng), 160.0) * 0.5 + 0.08 * sl.band_noise(n, rng, 560.0, 500.0)
    return sl.loop(wide(0.5 * hum + buzz + air_l, 0.5 * np.roll(hum, samples(0.004)) + buzz * 0.9 + air_r), overlap)


def amb_dark(rng, variant):
    """Where the lamps are out: no hum at all — wind in the ducts and the size of the building."""
    seconds, overlap = 24.0, 3.0
    total = seconds + overlap
    n = samples(total)
    def duct():
        centre = 300.0 + 120.0 * sl.smooth_random(n, rng, 0.12, -1, 1)
        return sl.band_noise(n, rng, centre, 260.0) * (0.35 + 0.65 * sl.smooth_random(n, rng, 0.18) ** 1.5)
    low_l = sl.lowpass(sl.brown(n, rng), 90.0)
    low_r = sl.lowpass(sl.brown(n, rng), 90.0)
    whistle = 0.02 * sl.sine(980.0 + 60.0 * sl.smooth_random(n, rng, 0.1, -1, 1), n) * sl.smooth_random(n, rng, 0.08) ** 4
    return sl.loop(wide(duct() + 0.8 * low_l + whistle, duct() + 0.8 * low_r + whistle * 0.7), overlap)


def amb_drip(rng, variant):
    """Water finds its way down somewhere."""
    drops = []
    at = 0.0
    for _ in range(int(rng.integers(1, 4))):
        m = samples(0.05)
        f0 = rng.uniform(900, 1700)
        drops.append((sl.sine(sl.glide(m, f0, f0 * rng.uniform(1.5, 2.2)), m) * sl.env_exp(m, 0.04, 0.001), at))
        at += rng.uniform(0.25, 0.7)
    return sl.reverb(sl.mix(*drops), 1.6, 0.6, rng, bright=0.7, size=1.5)


def amb_pipe_groan(rng, variant):
    """A pipe takes the strain."""
    seconds = rng.uniform(2.2, 3.2)
    n = samples(seconds)
    pitch = rng.uniform(70, 110) * (1.0 + 0.08 * sl.smooth_random(n, rng, 1.5, -1, 1))
    moan = sl.body(sl.fm(pitch, 2.01, 1.5 + sl.smooth_random(n, rng, 2.0), n), [(rng.uniform(240, 320), 8, 1.0), (rng.uniform(520, 700), 10, 0.6)], dry=0.3)
    return sl.reverb(moan * sl.env_bell(n, 0.45, 0.25), 2.2, 0.6, rng, bright=0.3, size=2.0)


def amb_pipe_tick(rng, variant):
    """Hot metal cooling: a few ticks, each later than the last."""
    ticks = []
    at, gap = 0.0, rng.uniform(0.12, 0.2)
    for _ in range(int(rng.integers(3, 7))):
        ticks.append((sl.strike(sl.modes_of(rng.uniform(1400, 2600), sl.BAR[:4], 0.12, rng), 0.2, rng, hardness=0.9) * rng.uniform(0.5, 1.0), at))
        at += gap
        gap *= rng.uniform(1.2, 1.6)
    return sl.reverb(sl.mix(*ticks), 1.4, 0.5, rng, bright=0.6, size=1.4)


def amb_vent(rng, variant):
    """A loose grille shudders in a duct."""
    seconds = rng.uniform(1.2, 1.8)
    n = samples(seconds)
    shudder = sl.bandpass(sl.pink(n, rng), 200.0, 2500.0) * (0.5 + 0.5 * sl.sine(rng.uniform(11, 15), n)) ** 2 * sl.env_bell(n, 0.4, 0.25)
    return sl.reverb(sl.mix(shudder, 0.3 * sheet(rng, 190, 0.6, 0.2)), 1.6, 0.5, rng, bright=0.4, size=1.5)


def amb_creak(rng, variant):
    """The building shifts its weight."""
    return sl.reverb(0.9 * hinge(rng, rng.uniform(1.0, 1.6), rng.uniform(28, 40), rng.uniform(50, 75)), 2.0, 0.6, rng, bright=0.3, size=1.8)


def amb_wind(rng, variant):
    """The polar night leans on the walls."""
    seconds = rng.uniform(3.0, 4.2)
    n = samples(seconds)
    gust = sl.band_noise(n, rng, 380.0 + 260.0 * sl.env_bell(n, 0.5, 0.25), 420.0) * sl.env_bell(n, 0.5, 0.24)
    return sl.reverb(gust, 2.0, 0.5, rng, bright=0.3, size=1.8)


def amb_static(rng, variant):
    """A radio point on the wall coughs up a second of static."""
    seconds = rng.uniform(0.7, 1.3)
    n = samples(seconds)
    static = sl.white(n, rng) * sl.smooth_random(n, rng, 25.0) ** 2
    tune = 0.3 * sl.sine(sl.glide(n, rng.uniform(600, 900), rng.uniform(1500, 2400)), n) * sl.smooth_random(n, rng, 6.0)
    return sl.reverb(sl.speaker((static + tune) * sl.fade(np.ones(n), 0.02, 0.1), rng, 400.0, 3200.0, 3.0, hiss=0.0), 1.2, 0.4, rng, size=1.2)


def amb_phone(rng, variant):
    """A telephone rings in an office nobody will come back to. Far away."""
    def ring(seconds):
        n = samples(seconds)
        bell = sl.strike(sl.modes_of(1250.0, sl.BELL[1:7], 0.5, rng, tilt=0.9), 0.6, rng, hardness=0.9)
        hits = [(bell, i / 24.0) for i in range(int(seconds * 24))]
        return sl.mix(*hits)[:n]
    return sl.reverb(sl.lowpass(sl.sequence(ring(0.9), ring(0.9), gap=0.35), 2400.0), 2.4, 0.8, rng, bright=0.25, size=2.2)


def amb_buzz(rng, variant):
    """A transformer behind a wall."""
    seconds = rng.uniform(1.4, 2.2)
    n = samples(seconds)
    buzz = sl.saturate(sl.saw(50.0, n, 60), 4.0) * (0.7 + 0.3 * sl.sine(rng.uniform(0.8, 1.6), n))
    return sl.reverb(sl.bandpass(buzz, 90.0, 1600.0) * sl.env_bell(n, 0.5, 0.28), 1.2, 0.4, rng, bright=0.3)


# The beds are loaded whole, not streamed: the game has eight streams at once, and the six layers of the music may all
# be fading at the same moment.
add("amb.lit", amb_lit, "bed", 1, 1.0, 0.0)
add("amb.dark", amb_dark, "bed", 1, 1.0, 0.0)
add("amb.drip", amb_drip, "amb", 4, 0.8, 16.0, "Капает вода", "Water drips")
add("amb.pipe_groan", amb_pipe_groan, "amb", 3, 0.8, 24.0, "Стонут трубы", "Pipes groan")
add("amb.pipe_tick", amb_pipe_tick, "amb", 3, 0.7, 16.0, "Щёлкает остывающая труба", "A cooling pipe ticks")
add("amb.vent", amb_vent, "amb", 3, 0.7, 20.0, "Дребезжит вентиляция", "A vent rattles")
add("amb.creak", amb_creak, "amb", 3, 0.8, 24.0, "Здание скрипит", "The building creaks")
add("amb.wind", amb_wind, "amb", 3, 0.8, 24.0, "Ветер за стеной", "Wind outside")
add("amb.static", amb_static, "amb", 3, 0.6, 16.0, "Хрипит радиоточка", "A radio point crackles")
add("amb.phone", amb_phone, "amb", 1, 0.6, 32.0, "Где-то звонит телефон", "A telephone rings somewhere")
add("amb.buzz", amb_buzz, "amb", 2, 0.6, 16.0, "Гудит трансформатор", "A transformer hums")


# --- Loops of the player's own state ---------------------------------------------------------------------------

def breath_loop(rng: np.random.Generator, seconds: float, in_s: float, out_s: float, force: float, shaky: float) -> np.ndarray:
    from sound_designs import breath

    n = samples(seconds)
    out = np.zeros(n)
    at = 0.05
    while at + in_s + out_s < seconds:
        inhale = breath(rng, in_s * rng.uniform(0.92, 1.08), True, force)
        exhale = breath(rng, out_s * rng.uniform(0.92, 1.08), False)
        if shaky > 0:
            exhale *= 1.0 - shaky * 0.5 * (1.0 + sl.sine(rng.uniform(9, 13), len(exhale)))
        for piece, start in ((0.8 * inhale, at), (exhale, at + in_s + 0.08)):
            begin = samples(start)
            end = min(n, begin + len(piece))
            out[begin:end] += piece[:end - begin]
        at += in_s + out_s + rng.uniform(0.25, 0.45)
    return out


def breath_hiding(rng, variant):
    """Your own breath in a shut locker: close, slow, kept as quiet as you can."""
    return sl.lowpass(breath_loop(rng, 9.6, 1.1, 1.5, 0.9, 0.0), 3200.0)


def breath_wounded(rng, variant):
    """Wounded: every breath is work."""
    return breath_loop(rng, 8.0, 0.8, 1.0, 1.25, 0.5)


def breath_bad(rng, variant):
    """Badly wounded: short, wet, shaking breaths."""
    return breath_loop(rng, 6.6, 0.55, 0.7, 1.4, 0.9)


def nv_hum(rng, variant):
    """«Филин» working: the whine of its converter, just on the edge of hearing."""
    seconds = 4.0
    n = samples(seconds)
    whine = sl.sine(7800.0, n) * 0.4 + sl.sine(7812.0, n) * 0.3 + 0.2 * sl.sine(15600.0, n)
    low = 0.6 * sl.saturate(sl.sine(400.0, n) + 0.3 * sl.sine(800.0, n), 1.5)
    return (whine + low) * (0.9 + 0.1 * sl.sine(0.5, n))


add("breath.hiding", breath_hiding, "soft", 1, 0.7, 0.0)
add("breath.wounded", breath_wounded, "soft", 1, 0.8, 0.0)
add("breath.bad", breath_bad, "soft", 1, 0.9, 0.0)
add("nv.hum", nv_hum, "tick", 1, 0.5, 0.0)
