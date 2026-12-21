"""The music, the accents and the air of the building (stage 10).

The music director of the client plays six layers, one for each state a player can be in, and fades between them. Since
0.4.4 they are played on real instruments — the string sections, the double bass, the low brass, the bass drum, the
timpani, the tam-tam and the bowed cymbal of a chamber orchestra (VSCO 2 CE, in the public domain) — the way a horror
score is written: no tune anywhere, only what a room full of players can do to a listener. A layer must still be told
from the others with the eyes shut:

    calm      one double bass holding its lowest D, air       nobody knows you are here
    tension   violins and violas trembling a semitone apart   something noticed something
    search    a bass string struck with the bow, and waiting  they lost you and look for you
    chase     the bass drum, the low strings, the brass       run
    hiding    pressure, and one thread of sound far above     you are shut in: your breath and heart are on top
    downed    the same orchestra heard from under water       you are on the floor

None of them has a pulse like a heart: the heartbeat is the game's own sign that an enemy is near. The accents mark the
moment a state changes. The air of the building — the hum where lamps burn, the wind where they do not — is what the
owner's playtest of 0.4.3 kept: it stays what it was, lower and heavier, with real machines in it.
"""

from __future__ import annotations

import re

import numpy as np

import soundlib as sl
from soundlib import SR, samples
from sound_designs import S, add, amp, creak, of, peak, weight
from sound_sources import SOURCES

# --- The orchestra ----------------------------------------------------------------------------------------------

NOTES = {"c": 0, "cs": 1, "d": 2, "ds": 3, "e": 4, "f": 5, "fs": 6, "g": 7, "gs": 8, "a": 9, "as": 10, "b": 11}


def midi_of(name: str) -> int:
    """`d2` → 38, `as0` → 22 (middle C, `c4`, is 60)."""
    found = re.fullmatch(r"([a-g]s?)(\d)", name)
    return 12 * (int(found.group(2)) + 1) + NOTES[found.group(1)]


def _recorded() -> dict[tuple[str, str], dict[int, dict[int, str]]]:
    """What was recorded of each instrument: (instrument, articulation) → note → velocity → the recording."""
    table: dict[tuple[str, str], dict[int, dict[int, str]]] = {}
    for name in SOURCES:
        found = re.fullmatch(r"(violin|viola|cello|bass|tuba|trombone|horn)/(trem|sus|spic)_([a-g]s?\d)(?:_v(\d))?", name)
        if found:
            instrument, articulation, note, velocity = found.groups()
            table.setdefault((instrument, articulation), {}).setdefault(midi_of(note), {})[int(velocity or 1)] = name
    return table


RECORDED = _recorded()
D1, D2, D3, D4, D5 = 26, 38, 50, 62, 74


def play(instrument: str, articulation: str, midi: float, loud: bool = False, seconds: float | None = None, gain: float = 0.0, fade_in: float = 0.0,
         fade_out: float = 0.3) -> np.ndarray:
    """
    A note of an instrument, as near as it was recorded: the nearest recorded note, moved to the pitch the way a tape is
    (a quarter-tone is as good a pitch as any: clusters are made of them). `loud` takes the hardest bowing recorded.
    """
    notes = RECORDED[(instrument, articulation)]
    nearest = min(notes, key=lambda note: (abs(note - midi), note))
    velocities = notes[nearest]
    x = sl.repitch(sl.source(velocities[max(velocities) if loud else min(velocities)]), midi - nearest)
    if seconds is not None:
        x = x[:samples(seconds)]
    return amp(sl.fade(x, fade_in, min(fade_out, len(x) / SR * 0.5)), gain)


def wide(left: np.ndarray, right: np.ndarray) -> np.ndarray:
    return np.stack([left, right], axis=1)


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


def concert(x: np.ndarray, rng: np.random.Generator, rt60: float = 2.8, wet: float = 0.4, bright: float = 0.4) -> np.ndarray:
    """The hall the orchestra sits in."""
    return sl.reverb(x, rt60, wet, rng, bright=bright, predelay=0.025, size=2.0)


def held(instrument: str, articulation: str, midi: float, total: float, rng: np.random.Generator, loud: bool = False, pan: float = 0.0, every: float = 5.0,
         length: float = 7.5, swell: float = 0.5) -> np.ndarray:
    """
    A note held for as long as it takes: players relieving one another, each bow entering under the last (the recordings
    are eight seconds long), each a few cents off the one before, the whole swelling and sinking a little. Stereo.
    """
    events = []
    # The first bows began before the music did: it starts in the middle of the note, not at its beginning.
    at = -length + float(rng.uniform(0.0, every))
    while at < total:
        bow = play(instrument, articulation, midi + float(rng.uniform(-0.12, 0.12)), loud, length, fade_in=length * 0.35, fade_out=length * 0.4)
        events.append((max(0.0, at), sl.pan(bow[samples(-at):] if at < 0 else bow, pan + float(rng.uniform(-0.15, 0.15)))))
        at += every * float(rng.uniform(0.85, 1.15))
    out = place(total, events)
    n = len(out)
    return out * (1.0 - swell + swell * sl.smooth_random(n, rng, 0.15))[:, None]


def cluster(instrument: str, articulation: str, midis: list[float], seconds: float, rng: np.random.Generator, loud: bool = True, spread: float = 0.7,
            fade_in: float = 0.0, fade_out: float = 0.5) -> np.ndarray:
    """Several players a semitone or less apart, all at once: the chord nobody resolves. Stereo."""
    parts = []
    for i, midi in enumerate(midis):
        bow = play(instrument, articulation, midi + float(rng.uniform(-0.2, 0.2)), loud, seconds, fade_in=fade_in, fade_out=fade_out)
        parts.append((sl.pan(bow, spread * (2.0 * i / max(1, len(midis) - 1) - 1.0)), float(rng.uniform(0.0, 0.03))))
    return sl.mix(*parts) / max(1.0, len(midis) ** 0.5)


def stereo(x: np.ndarray) -> np.ndarray:
    return x if x.ndim == 2 else np.stack([x, x], axis=1)


def tile(x: np.ndarray, seconds: float, join: float = 0.4) -> np.ndarray:
    """`x` again and again until it lasts `seconds`, each repeat faded in over the end of the one before."""
    n, j = samples(seconds), samples(join)
    ramp = np.linspace(0.0, 1.0, j)
    if x.ndim == 2:
        ramp = ramp[:, None]
    out = x
    while len(out) < n:
        out = np.concatenate([out[:-j], out[-j:] * (1.0 - ramp) + x[:j] * ramp, x[j:]])
    return out[:n]


def over(x: np.ndarray, seconds: float, fade: float = 0.6) -> np.ndarray:
    """An accent ends when it is told to: cut at `seconds`, the last `fade` of them dying away."""
    x = x[:samples(seconds)]
    return sl.fade(x, 0.0, min(fade, len(x) / SR * 0.5))


def drum(name: str, pitch: float = 0.0, gain: float = 0.0, pan: float = 0.0, seconds: float = 3.0) -> np.ndarray:
    """A stroke of the percussion, left to ring for `seconds`."""
    return sl.pan(S(name, pitch, gain, length=seconds, tail=min(0.8, seconds * 0.4)), pan)


def air(name: str, seconds: float, start: float = 0.0, cutoff: float | None = None, gain: float = 0.0) -> np.ndarray:
    """A stretch of a long stereo recording (a fan, a duct), from `start`."""
    x = tile(sl.source(name, stereo=True)[samples(start):], seconds)
    if cutoff:
        x = sl.lowpass(x, cutoff, 2)
    return amp(x, gain)


# --- The six layers ---------------------------------------------------------------------------------------------

def music_calm(rng, variant):
    seconds, overlap = 32.0, 4.0
    total = seconds + overlap
    # One double bass on its lowest D, without vibrato, a second one a hair under it: they beat against each other.
    low = held("bass", "sus", D1, total, rng, pan=-0.2, every=5.5) + amp(held("bass", "sus", D1 - 0.18, total, rng, pan=0.25, every=6.5), -3.0)
    fifth = sl.level(held("cello", "sus", D2 + 7, total, rng, pan=0.1, every=7.0, swell=0.8), -14.0)
    # The air of the hall itself: a bowed cymbal held until it is no longer a cymbal, and the blower of an organ.
    shimmer = sl.lowpass(tile(sl.stretch(sl.source("cymbal/bow_1")[samples(1.0):samples(13.0)], 3.2, rng, 0.37, wide=True), total), 1800.0)
    shimmer = shimmer * (sl.smooth_random(len(shimmer), rng, 0.07) ** 2)[:, None]
    blower = air("fan/blower", total, 0.0, 240.0)
    far = place(total, [(9.0, sl.pan(S("gong/old_hit_pppp", -5.0), -0.4)), (23.5, sl.pan(S("gong/old_hit_pp", -7.0, -4.0), 0.5))])[:samples(total)]
    wet = concert(sl.level(low, -10.0) + fifth + sl.level(stereo(shimmer), -27.0) + sl.level(far, -22.0), rng, 3.4, 0.45, 0.3)[:samples(total)]
    return sl.loop(wet + sl.level(blower, -16.0), overlap)


def music_tension(rng, variant):
    seconds, overlap = 24.0, 3.0
    total = seconds + overlap
    # Violins and violas trembling a semitone and less apart, hardly bowed: nothing in it ever resolves.
    high = sum(sl.level(held("violin", "trem", midi, total, rng, pan=pan, every=4.5, swell=0.7), gain)
               for midi, pan, gain in ((D5 - 3, -0.6, 0.0), (D5 - 2.1, 0.5, -1.0), (D5 - 1.4, 0.1, -3.0)))
    middle = sum(sl.level(held("viola", "trem", midi, total, rng, pan=pan, every=5.0, swell=0.7), gain) for midi, pan, gain in ((D4 + 5, 0.4, -3.0), (D4 + 5.9, -0.4, -4.0)))
    low = sl.level(held("cello", "trem", D2, total, rng, pan=0.2, every=5.0), -6.0) + sl.level(held("cello", "trem", D2 + 1.1, total, rng, pan=-0.3, every=6.0), -9.0)
    under = sl.level(held("bass", "sus", D1, total, rng, pan=0.0, every=6.0), -8.0)
    roll = tile(stereo(sl.lowpass(S("drum/old_roll_quietest", -5.0), 300.0)), total, 1.5)
    bowed = place(total, [(5.0, sl.pan(S("cymbal/bow_3", -7.0, length=7.0, tail=3.0), 0.6)), (16.0, sl.pan(S("cymbal/bow_1", -5.0, length=6.0, tail=3.0), -0.6))])[:samples(total)]
    return sl.loop(concert(sl.level(high, -12.0) + sl.level(middle, -14.0) + sl.level(low, -16.0) + sl.level(under, -18.0) + sl.level(roll, -22.0) + sl.level(bowed, -24.0),
                           rng, 3.0, 0.45)[:samples(total)], overlap)


def music_search(rng, variant):
    beat, beats = 1.25, 16
    seconds = beat * beats
    events = []
    # A double bass struck with the bow, low and dry, and never quite when it is expected.
    for at, midi, gain in ((0.0, D1 + 2, 0.0), (1.5, D1 + 2, -5.0), (4.0, D1 + 3, -1.0), (5.5, D1 + 2, -6.0), (8.0, D1 + 2, 0.0), (9.5, D1 - 4, -3.0), (10.5, D1 + 2, -7.0),
                           (12.0, D1 + 3, -1.0), (13.5, D1 + 2, -5.0), (14.75, D1 + 2, -9.0)):
        events.append((at * beat, sl.pan(play("bass", "spic", midi, True, 1.4, gain), -0.15)))
        events.append((at * beat + 0.012, sl.pan(play("cello", "spic", midi + 12, True, 1.0, gain - 9.0), 0.3)))
    # The timpani breathing in before each phrase.
    for at in (6.6, 14.4):
        roll = S("drum/timp1_roll_soft", -4.0, length=1.6, tail=0.6)
        events.append((at * beat, sl.pan(roll * np.linspace(0.2, 1.0, len(roll)) ** 2 * sl.db(-10.0), 0.4)))
    dry = place(seconds, events, tail=3.0)
    overlap = 2.5
    total = seconds + overlap
    # One thread of the violins far above, a semitone wide, and the violas shivering under it.
    thread = sl.level(held("violin", "sus", D5 + 5, total, rng, pan=-0.5, every=6.0, swell=0.6), -4.0) + sl.level(held("violin", "sus", D5 + 6.1, total, rng, pan=0.5, every=7.0, swell=0.8), -7.0)
    shiver = sl.level(held("viola", "trem", D4 - 2, total, rng, pan=0.3, every=5.5, swell=0.9), -8.0) + sl.level(held("viola", "trem", D4 - 1.1, total, rng, pan=-0.3, every=6.5, swell=0.9), -10.0)
    under = sl.level(held("bass", "sus", D1, total, rng, every=6.0), -10.0)
    bed = concert(sl.level(thread, -22.0) + sl.level(shiver, -20.0) + sl.level(under, -18.0), rng, 3.0, 0.45)[:samples(total)]
    return fold(concert(sl.level(dry, -12.0), rng, 2.2, 0.3, 0.45), seconds) + sl.loop(bed, overlap)


def music_chase(rng, variant):
    beat = 0.4  # 150 beats a minute
    bars = 16
    seconds = bars * 4 * beat
    low, drums, strings, brass = [], [], [], []
    grind = [0, 0, 1, 0, 0, 0, 3, 1]  # D D E♭ D | D D F E♭: a semitone that will not let go
    for bar in range(bars):
        start = bar * 4 * beat
        # The low strings, bows bouncing: eight to the bar, the first of every pair harder, every note let go before the
        # next — a smear of strings is a pad, the separate strokes are the pursuit.
        for eighth in range(8):
            midi = D2 + grind[eighth] + (5 if bar % 8 == 7 and eighth >= 4 else 0)
            accent = 0.0 if eighth % 2 == 0 else -4.0
            low.append((start + eighth * beat * 0.5, sl.pan(play("cello", "spic", midi, True, 0.17, accent, fade_out=0.06), 0.25)))
            low.append((start + eighth * beat * 0.5 + 0.006, sl.pan(play("bass", "spic", midi - 12, True, 0.19, accent - 2.0, fade_out=0.07), -0.25)))
        # The bass drum: on the bar, and where it is not expected.
        for at, name, gain in (((0.0, "drum/bass_7", 0.0), (1.5, "drum/bass_5", -5.0), (2.5, "drum/bass_6", -2.0)) if bar % 2 == 0
                               else ((0.0, "drum/bass_7b", 0.0), (0.75, "drum/bass_4", -7.0), (1.5, "drum/bass_6", -3.0), (3.0, "drum/bass_7", -1.0), (3.5, "drum/bass_5b", -4.0))):
            drums.append((start + at * beat, drum(name, -2.0, gain, 0.0, 1.2)))
        if bar % 4 == 0:
            drums.append((start, drum("drum/giant_ff_1", -3.0, -2.0, -0.3)))
            drums.append((start, drum("drum/timp1_v3", -2.0, -6.0, 0.4, 2.0)))
        if bar % 4 == 3:
            # The timpani rolling into the next phrase, and the violins climbing over it until they tear.
            roll = S("drum/timp2_roll", -3.0, length=1.6, tail=0.2)
            drums.append((start, sl.pan(roll * np.linspace(0.15, 1.0, len(roll)) ** 2 * sl.db(-5.0), 0.4)))
        if bar % 4 == 2:
            scream = cluster("violin", "trem", [D5 + 3, D5 + 4.1, D5 + 4.9, D5 + 6.2], 3.2, rng, fade_in=2.6, fade_out=0.08)
            strings.append((start, scream))
            strings.append((start, amp(cluster("viola", "trem", [D4 + 8, D4 + 9.1, D4 + 10.2], 3.2, rng, fade_in=2.4, fade_out=0.08), -3.0)))
        if bar % 4 == 1:
            # The trombones and the tuba leaning on a second: it swells and is cut off.
            stab = sl.mix(cluster("trombone", "sus", [D2, D2 + 1.1, D2 - 5], 1.5, rng, spread=0.5, fade_in=0.9, fade_out=0.1), amp(stereo(play("tuba", "sus", D1, True, 1.5, fade_in=0.7, fade_out=0.1)), -2.0))
            brass.append((start + 2 * beat, stab))
    dry = (sl.level(place(seconds, low, tail=2.5), -10.0) + sl.level(place(seconds, drums, tail=2.5), -9.0) + sl.level(place(seconds, strings, tail=2.5), -15.0)
           + sl.level(place(seconds, brass, tail=2.5), -14.0))
    overlap = 2.0
    under = sl.level(held("bass", "trem", D1, seconds + overlap, rng, loud=True, every=4.0), -22.0) + sl.level(held("cello", "trem", D2 + 1, seconds + overlap, rng, loud=True, pan=0.3, every=4.5), -24.0)
    return fold(concert(dry, rng, 1.8, 0.25, 0.45), seconds) + sl.loop(concert(under, rng, 2.4, 0.4)[:samples(seconds + overlap)], overlap)


def music_hiding(rng, variant):
    seconds, overlap = 20.0, 3.0
    total = seconds + overlap
    # The dull pressure of a shut box: what is left of the building through a steel door.
    pressure = peak(air("fan/blower", total, 6.0, 110.0)) + peak(air("fan/large", total, 2.0, 90.0), -5.0)
    roll = tile(stereo(sl.lowpass(S("drum/old_roll_quietest", -9.0), 140.0)), total, 1.5)
    # One thread of the violins, so thin it is almost a ringing in the ears.
    thread = held("violin", "trem", D5 + 9, total, rng, pan=0.2, every=5.0, swell=0.8) + amp(held("violin", "trem", D5 + 9.8, total, rng, pan=-0.3, every=6.0, swell=0.9), -4.0)
    under = held("bass", "sus", D1 - 2, total, rng, every=6.5, swell=0.7)
    return sl.loop(sl.level(pressure, -12.0) + sl.level(roll, -16.0) + concert(sl.level(sl.highpass(thread, 900.0), -30.0) + sl.level(under, -16.0), rng, 3.0, 0.5)[:samples(total)], overlap)


def music_downed(rng, variant):
    seconds, overlap = 20.0, 3.0
    total = seconds + overlap
    # The orchestra an octave down and far away: bows that take twice as long, a tam-tam rolled in another room.
    low = held("cello", "sus", D2 - 12, total, rng, pan=-0.3, every=9.0, length=15.0) + amp(held("cello", "sus", D2 - 5, total, rng, pan=0.3, every=11.0, length=15.0, swell=0.9), -4.0)
    tam = stereo(S("gong/old_roll_long_f", -9.0, start=3.0, length=14.0, tail=3.0))
    tam = np.concatenate([tam, tam[::-1]] * 2)[:samples(total)] * (0.4 + 0.6 * sl.smooth_random(samples(total), rng, 0.12))[:, None]
    wobble = (0.75 + 0.25 * sl.sine(0.23, samples(total)))[:, None]
    bed = concert(sl.level(low, -10.0) + sl.level(tam, -18.0), rng, 4.5, 0.6, 0.2)[:samples(total)] * wobble
    return sl.loop(sl.lowpass(bed, 700.0, 2) + sl.level(air("fan/blower", total, 12.0, 160.0), -18.0), overlap)


def music_stoker(rng, variant):
    """
    Stage 16, «музыка ведущего»: the Stoker's theme, which the script of «Цех «Ржавчина»» plays when he comes out and in the
    final chase through the steam — a forge at work: the anvil struck on a slow beat, the tuba and the trombones leaning on
    a semitone under it, the low strings grinding, the furnace roaring under everything.
    """
    beat = 1.1
    bars = 6
    seconds = bars * 4 * beat
    hits, brass = [], []
    for bar in range(bars):
        start = bar * 4 * beat
        for at, name, gain in ((0.0, "metal/anvil_1", 0.0), (2.0, "metal/anvil_2", -4.0), (3.0, "metal/anvil_3", -7.0)):
            hits.append((start + at * beat, sl.pan(S(name, -6.0, gain, length=1.6, tail=0.6), 0.2 if at else -0.1)))
        hits.append((start, drum("drum/bass_7", -4.0, -2.0, 0.0, 1.5)))
        if bar % 2 == 1:
            hits.append((start + 3.5 * beat, drum("drum/timp1_v3", -3.0, -6.0, 0.3, 2.0)))
        stab = sl.mix(cluster("trombone", "sus", [D2, D2 + 1.1], 3.2, rng, spread=0.4, fade_in=1.4, fade_out=0.6),
                      amp(stereo(play("tuba", "sus", D1, True, 3.2, fade_in=1.2, fade_out=0.6)), -2.0))
        brass.append((start + beat, stab))
    total = seconds + 3.0
    dry = sl.level(place(seconds, hits, tail=3.0), -11.0) + sl.level(place(seconds, brass, tail=3.0), -15.0)
    dry = dry[:samples(total)]
    grind = sl.level(held("cello", "trem", D2, total, rng, loud=True, pan=0.25, every=4.5), -18.0) \
        + sl.level(held("cello", "trem", D2 + 1, total, rng, loud=True, pan=-0.25, every=5.0), -21.0)
    body = dry + grind[:len(dry)]
    roar = sl.level(air("fan/furnace", total, 0.5, 900.0), -14.0)[:len(body)]
    return over(concert(body, rng, 2.4, 0.35, 0.4)[:len(body)] + roar, total, 3.0)


def music_librarian(rng, variant):
    """
    Stage 17, «музыка ведущей»: the Librarian's theme, which the script of «Архив «Тишина»» plays when she comes out and in
    the closing of the archive. It is made of silence: a wooden metronome in an empty hall that never quite keeps its time,
    one violin holding a note by a hair and another a quarter-tone beside it, a page turned where a bar should end; the low
    strings come in under them only at the close.
    """
    beat = 0.92
    bars = 7
    seconds = bars * 4 * beat
    ticks, pages = [], []
    at = 0.0
    for step in range(bars * 4):
        strong = step % 4 == 0
        ticks.append((at, sl.pan(S("perc/wood_click_mp" if strong else "perc/wood_click_pp_1", -5.0 if strong else -2.0, 0.0 if strong else -6.0), 0.35 if step % 2 else -0.35)))
        if step % 8 == 7:
            pages.append((at + 0.3 * beat, sl.pan(S(f"paper/page_{1 + step // 8 % 3}", -3.0, 0.0, length=0.9, tail=0.3), 0.6 if step % 16 == 7 else -0.6)))
        # The metronome limps: whoever counts along is always a little early.
        at += beat * (1.0 + (0.09 if step % 4 == 2 else -0.03))
    total = max(seconds, at) + 3.0
    thread = sl.level(held("violin", "sus", D5 + 5, total, rng, pan=0.3, every=5.0, swell=0.6), -20.0) \
        + sl.level(held("violin", "sus", D5 + 5.5, total, rng, pan=-0.35, every=6.0, swell=0.8), -23.0)
    tremble = sl.level(held("viola", "trem", D4 + 6, total, rng, pan=-0.1, every=5.5, swell=0.9), -25.0)
    swell = np.clip((np.arange(samples(total)) / SR - seconds * 0.5) / (seconds * 0.4), 0.0, 1.0)[:, None]
    under = sl.level(held("cello", "trem", D2 + 1, total, rng, loud=True, pan=0.2, every=4.5) + held("bass", "sus", D1, total, rng, loud=True, pan=-0.2, every=5.5), -15.0)
    glass = place(total, [(seconds * 0.48, sl.pan(S("cymbal/bow_4", -6.0, length=5.0, tail=2.5), 0.5))])[:samples(total)]
    body = place(total, ticks)[:samples(total)] * sl.db(-9.0) + place(total, pages)[:samples(total)] * sl.db(-13.0)
    n = min(len(body), len(thread), len(tremble), len(under), len(glass), len(swell))
    body = body[:n] + thread[:n] + tremble[:n] + under[:n] * swell[:n] + sl.level(glass, -24.0)[:n]
    hallway = sl.level(air("fan/vent", total, 1.0, 500.0), -27.0)
    wet = concert(body, rng, 3.2, 0.42, 0.45)[:n]
    return over(wet + hallway[:n], total, 3.0)


add("music.calm", music_calm, "music", 1, 1.0, 0.0, stream=True)
add("music.tension", music_tension, "music", 1, 1.0, 0.0, stream=True)
add("music.search", music_search, "music", 1, 1.0, 0.0, stream=True)
add("music.chase", music_chase, "music", 1, 1.0, 0.0, stream=True)
add("music.hiding", music_hiding, "music", 1, 1.0, 0.0, stream=True)
add("music.downed", music_downed, "music", 1, 1.0, 0.0, stream=True)
add("music.stoker", music_stoker, "music", 1, 1.0, 0.0, "Тема Кочегара", "The Stoker's theme", stream=True)
add("music.librarian", music_librarian, "music", 1, 1.0, 0.0, "Тема Библиотекарши", "The Librarian's theme", stream=True)


# --- Accents ----------------------------------------------------------------------------------------------------

def slide(x: np.ndarray, semitones: float) -> np.ndarray:
    """Every player sliding down (or up) together while the note lasts."""
    n = len(x)
    position = np.cumsum(2.0 ** (np.linspace(0.0, semitones, n) / 12.0))
    position = position[position < n - 1]
    if x.ndim == 2:
        return np.stack([np.interp(position, np.arange(n), x[:, c]) for c in range(x.shape[1])], axis=1)
    return np.interp(position, np.arange(n), x)


def stinger_spotted(rng, variant):
    """They have seen you. The loudest accent of all: every bow in the room at once, the tam-tam, the bass drum."""
    strings = sl.mix(cluster("violin", "trem", [D5 + 2, D5 + 3.1, D5 + 3.9, D5 + 5.2, D5 + 6], 2.6, rng, fade_out=1.6),
                     amp(cluster("viola", "trem", [D4 + 7, D4 + 8.1, D4 + 9], 2.6, rng, fade_out=1.6), -2.0))
    low = sl.mix(cluster("trombone", "sus", [D2, D2 + 1, D2 - 6], 2.4, rng, spread=0.4, fade_out=1.4), amp(stereo(play("tuba", "sus", D1, True, 2.4, fade_out=1.4)), -1.0))
    hit = sl.mix(drum("drum/bass_7", -3.0), drum("drum/old_fff_1", -5.0, -2.0, -0.2, 2.5), drum("gong/old_smack_low_1", -4.0, -6.0, 0.3, 3.5), drum("cymbal/scrape1", -3.0, -10.0, -0.5, 2.0))
    return over(concert(sl.mix(sl.level(strings, -6.0), sl.level(low, -9.0), sl.level(hit, -3.0)), rng, 2.6, 0.35), 5.0, 2.0)


def stinger_heard(rng, variant):
    """Something heard you: the cellos lean in for a breath and the bass drum is touched."""
    swell = cluster("cello", "trem", [D2 + 5, D2 + 6.1], 1.6, rng, loud=False, fade_in=0.7, fade_out=0.8)
    return concert(sl.mix(sl.level(swell, -4.0), sl.level(drum("drum/old_pp_1", -4.0, 0.0, 0.0, 1.6), -6.0), (sl.level(drum("cymbal/bow_4", -5.0, 0.0, 0.5, 1.2), -16.0), 0.2)), rng, 2.4, 0.45)


def stinger_lost(rng, variant):
    """They lost you: the cluster of the chase slides down and lets go."""
    falling = slide(sl.mix(cluster("violin", "trem", [D5 + 1, D5 + 2.1, D5 + 3], 2.6, rng, fade_out=2.0), amp(cluster("viola", "trem", [D4 + 6, D4 + 7.1], 2.6, rng, fade_out=2.0), -3.0)), -4.0)
    return concert(sl.mix(sl.level(falling, -6.0), sl.level(drum("gong/hit_p", -5.0, 0.0, -0.3, 2.6), -10.0)), rng, 2.8, 0.45)


def stinger_clear(rng, variant):
    """Nobody is after you any more: the low strings find an open fifth and stay on it."""
    fifth = sl.mix(stereo(play("bass", "sus", D1, False, 3.6, fade_in=1.0, fade_out=2.0)), sl.pan(play("cello", "sus", D2, False, 3.6, -2.0, fade_in=1.2, fade_out=2.0), -0.3),
                   sl.pan(play("cello", "sus", D2 + 7, False, 3.6, -5.0, fade_in=1.4, fade_out=2.0), 0.3))
    return concert(fifth, rng, 3.2, 0.5, 0.3)


def stinger_grab(rng, variant):
    """Hands on you: the bass drum, an anvil, and the violins torn off the string."""
    tear = cluster("violin", "trem", [D5 + 5, D5 + 6.1, D5 + 7.2, D5 + 8], 1.1, rng, fade_out=0.7)
    hit = sl.mix(drum("drum/bass_7b", -2.0), drum("metal/anvil_3", -10.0, -4.0, 0.3, 1.6), drum("drum/giant_ff_1", -4.0, -2.0, -0.3), drum("gong/scrape_mf", -2.0, -10.0, 0.5, 1.4))
    return concert(sl.mix(sl.level(tear, -7.0), sl.level(hit, -3.0), sl.level(cluster("trombone", "sus", [D2 + 1, D2 - 5], 1.0, rng, spread=0.4, fade_out=0.6), -10.0)), rng, 1.8, 0.3)


def stinger_down(rng, variant):
    """You are on the floor: the whole orchestra drops and goes dull."""
    falling = slide(sl.mix(cluster("cello", "trem", [D2 + 5, D2 + 6], 3.0, rng, fade_out=2.2), cluster("trombone", "sus", [D2, D2 - 6], 3.0, rng, spread=0.4, fade_out=2.2)), -9.0)
    roll = S("drum/timp1_roll", -5.0, length=2.6, tail=1.6)
    hit = sl.mix(drum("drum/old_fff_2", -6.0, 0.0, 0.0, 3.0), sl.pan(roll * np.linspace(1.0, 0.0, len(roll)) * sl.db(-8.0), 0.3), drum("gong/hit_mf", -9.0, -8.0, -0.3, 3.0))
    return sl.lowpass(concert(sl.mix(sl.level(falling, -8.0), sl.level(hit, -3.0)), rng, 3.2, 0.5, 0.25), 2600.0)


def stinger_teammate_down(rng, variant):
    """A teammate is on the floor: one toll of a low bell, and the bass drum under it."""
    toll = sl.source("bell/tubular_c3", stereo=True)
    toll = sl.repitch(toll, -7.0)[:samples(4.0)]
    return concert(sl.mix(sl.fade(toll, 0.0, 2.0), drum("drum/old_mp_1", -5.0, -6.0, 0.0, 2.0)), rng, 3.6, 0.5, 0.35)


def stinger_revive(rng, variant):
    """Someone is back on their feet: a cymbal rolled up from nothing, and for once the strings agree."""
    roll = drum("cymbal/cresc_short", -3.0, -12.0, 0.3, 2.8)
    chord = sl.mix(sl.pan(play("cello", "sus", D2, False, 2.6, fade_in=0.7, fade_out=1.6), -0.4), sl.pan(play("cello", "sus", D2 + 7, False, 2.6, -3.0, fade_in=0.8, fade_out=1.6), 0.0),
                   sl.pan(play("violin", "sus", D4 + 4, False, 2.6, -8.0, fade_in=0.9, fade_out=1.6), 0.4))
    return over(concert(sl.mix(roll, (chord, 1.1)), rng, 2.6, 0.45), 5.0, 1.5)


def stinger_task(rng, variant):
    """A task is done: the timpani, twice, quietly."""
    return concert(sl.mix(sl.level(drum("drum/timp2_v1", -2.0, 0.0, -0.2, 1.2), -4.0), (sl.level(drum("drum/timp1_v1", -4.0, 0.0, 0.2, 1.8), -2.0), 0.24)), rng, 1.8, 0.3)


def stinger_stage(rng, variant):
    """A stage of the trial is done: the timpani rolled up to a stroke, the tam-tam, the low strings holding."""
    roll = S("drum/timp1_roll_soft", -4.0, length=1.0, tail=0.1)
    roll = sl.pan(roll * np.linspace(0.2, 1.0, len(roll)) ** 2, 0.2)
    chord = sl.mix(stereo(play("bass", "sus", D1, True, 3.2, fade_out=2.2)), sl.pan(play("cello", "sus", D2, True, 3.2, -3.0, fade_out=2.2), -0.3), sl.pan(play("cello", "sus", D2 + 7, True, 3.2, -6.0, fade_out=2.2), 0.3))
    return concert(sl.mix(sl.level(roll, -6.0), (sl.mix(sl.level(drum("drum/timp1_v3", -4.0, 0.0, 0.2, 2.6), -3.0), sl.level(drum("gong/hit_mf", -5.0, 0.0, -0.3, 3.0), -11.0), sl.level(chord, -8.0)), 0.95)), rng, 2.8, 0.4)


def applause(rng: np.random.Generator, seconds: float, gain: float = 0.0, far: bool = True) -> np.ndarray:
    """The audience nobody has seen: hands clapping somewhere behind the glass. People, recorded."""
    name = "crowd/claps_far" if far else "crowd/claps_polite"
    left = S(name, 0.0, start=0.2, length=seconds, tail=seconds * 0.5)
    right = S(name, -0.3, start=0.9 if far else 0.1, length=seconds, tail=seconds * 0.5)
    n = min(len(left), len(right))
    return sl.level(sl.lowpass(wide(left[:n], right[:n]), 5000.0), gain)


def stinger_win(rng, variant):
    """The trial is passed: the orchestra comes home at last — a D major chord — and the unseen audience applauds."""
    roll = S("drum/timp1_roll", -4.0, length=1.2, tail=0.1)
    roll = sl.pan(roll * np.linspace(0.2, 1.0, len(roll)) ** 2, 0.2)
    chord = sl.mix(stereo(play("bass", "sus", D1, True, 4.0, fade_out=2.6)), sl.pan(play("cello", "sus", D2, True, 4.0, -2.0, fade_out=2.6), -0.4), sl.pan(play("cello", "sus", D2 + 7, True, 4.0, -4.0, fade_out=2.6), 0.1),
                   sl.pan(play("violin", "sus", D4 + 4, False, 4.0, -7.0, fade_in=0.2, fade_out=2.6), 0.4), sl.pan(play("violin", "sus", D4 + 9, False, 4.0, -9.0, fade_in=0.3, fade_out=2.6), -0.2))
    stroke = sl.mix(drum("drum/timp1_v3", -4.0, 0.0, 0.2, 3.0), drum("drum/bass_6", -2.0, -3.0), drum("cymbal/cymbal_crash1_ff_rr1", -2.0, -12.0, -0.4, 3.0))
    return sl.mix(concert(sl.mix(sl.level(roll, -6.0), (sl.mix(sl.level(stroke, -3.0), sl.level(chord, -6.0)), 1.15)), rng, 3.0, 0.4), (sl.level(concert(applause(rng, 3.6), rng, 1.8, 0.5, 0.3), -15.0), 1.6))


def stinger_lose(rng, variant):
    """The trial is lost: the strings run down like a tape stopped by hand, the tam-tam, static. A few hands clap anyway."""
    falling = slide(sl.mix(cluster("cello", "trem", [D2, D2 + 1, D2 + 6], 2.8, rng, fade_out=1.8), amp(cluster("viola", "trem", [D4, D4 + 1.1], 2.8, rng, fade_out=1.8), -4.0)), -14.0)
    hit = sl.mix(drum("drum/old_fff_1", -7.0, 0.0, 0.0, 3.2), drum("gong/hit_f", -7.0, -8.0, 0.3, 3.5))
    static = sl.level(stereo(sl.highpass(S("static/dirty", 0.0, start=1.0, length=1.6, tail=1.0), 400.0)), -22.0)
    return sl.mix(concert(sl.mix(sl.level(falling, -7.0), (sl.level(hit, -3.0), 0.9)), rng, 3.0, 0.45, 0.3), (static, 1.4), (sl.level(concert(applause(rng, 2.0), rng, 1.8, 0.5, 0.3), -22.0), 2.2))


def broadcast_peak(rng, variant):
    """The show is going well: somewhere behind the glass they applaud."""
    return sl.mix(concert(sl.level(applause(rng, 2.4, far=False), -6.0), rng, 1.6, 0.45, 0.3), sl.level(drum("drum/timp2_v1", -2.0, 0.0, 0.2, 1.4), -10.0))


def broadcast_lull(rng, variant):
    """The show drags: in the dark of the studio somebody coughs, and a chair creaks."""
    return concert(sl.mix(sl.pan(S("cough/distant", -1.0), -0.4), (sl.pan(creak(4, -2.0, 0.7, -8.0), 0.4), 1.3)), rng, 1.8, 0.5, 0.3)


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
add("broadcast.peak", broadcast_peak, "stinger", 1, 0.8, 0.0, "В студии аплодируют", "The studio applauds")
add("broadcast.lull", broadcast_lull, "stinger", 1, 0.8, 0.0, "В студии скучают", "The studio is bored")


# --- The air of the building -----------------------------------------------------------------------------------

def amb_lit(rng, variant):
    """Where the lamps burn: the mains in the tubes and the wiring, the air in the ducts."""
    seconds, overlap = 20.0, 2.0
    total = seconds + overlap
    n = samples(total)
    # What a pickup coil hears in a room full of wiring — the hum of the mains as it really is — and a real vent.
    mains = sl.level(sl.lowpass(air("em/room_1", total, 0.3), 1800.0), 0.0) + sl.level(sl.bandpass(air("em/room_3", total, 0.2), 1500.0, 6500.0), -14.0)
    mains = mains * (0.8 + 0.2 * sl.smooth_random(n, rng, 0.2))[:len(mains), None]
    vent = air("fan/vent", total, 1.0, 900.0)
    low_l = sl.lowpass(sl.brown(n, rng), 120.0)
    low_r = sl.lowpass(sl.brown(n, rng), 120.0)
    return sl.loop(sl.level(mains, -8.0) + sl.level(vent, -6.0) + sl.level(wide(low_l, low_r) / np.max(np.abs(low_l)), -12.0), overlap)


def amb_dark(rng, variant):
    """Where the lamps are out: no hum at all — wind in the ducts and the size of the building, and it leans on you."""
    seconds, overlap = 24.0, 3.0
    total = seconds + overlap
    n = samples(total)

    def duct():
        centre = 240.0 + 110.0 * sl.smooth_random(n, rng, 0.12, -1, 1)
        return sl.band_noise(n, rng, centre, 220.0) * (0.35 + 0.65 * sl.smooth_random(n, rng, 0.18) ** 1.5)

    low_l = sl.lowpass(sl.brown(n, rng), 70.0)
    low_r = sl.lowpass(sl.brown(n, rng), 70.0)
    noise = wide(duct() + 1.1 * low_l, duct() + 1.1 * low_r)
    # The wind itself, recorded on a winter night, slowed to a third lower, and a fan that never stops somewhere below.
    wind = sl.repitch(sl.source("wind/roaring", stereo=True), -4.0)
    wind = np.concatenate([wind, wind[::-1]] * 4)[:n] * (0.4 + 0.6 * sl.smooth_random(n, rng, 0.1))[:, None]
    below = air("fan/furnace", total, 3.0, 110.0)
    swell = (0.7 + 0.3 * sl.smooth_random(n, rng, 0.05))[:, None]
    return sl.loop((sl.level(noise, 0.0) + sl.level(sl.lowpass(wind, 500.0), -6.0) + sl.level(below, -4.0)) * swell, overlap)


def amb_drip(rng, variant):
    """Water finds its way down somewhere."""
    if variant % 2 == 0:
        return sl.reverb(S("drip/echoing", -2.0, start=of(variant // 2, 0.2, 2.4), length=of(variant // 2, 1.6, 2.0), tail=0.5), 1.6, 0.35, rng, bright=0.6, size=1.5)
    return sl.reverb(S(of(variant // 2, "drip/drop", "drip/metal"), -3.0, start=of(variant // 2, 0.3, 0.3), length=1.8, tail=0.5), 1.8, 0.5, rng, bright=0.6, size=1.6)


def amb_pipe_groan(rng, variant):
    """A pipe takes the strain: the skin of a bass drum rubbed with a wet thumb is the same sound."""
    groan = S(f"drum/rub_{variant + 1}", -7.0, length=of(variant, 2.6, 3.0, 2.8), tail=1.0)
    return sl.reverb(sl.lowpass(groan, 900.0), 2.4, 0.55, rng, bright=0.3, size=2.0)


def amb_pipe_tick(rng, variant):
    """Hot metal cooling: a few ticks, each later than the last."""
    ticks = []
    at, gap = 0.0, float(rng.uniform(0.12, 0.2))
    for i in range(int(rng.integers(3, 7))):
        ticks.append((S(f"scrape/tap_{(variant + i) % 3 + 1}", float(rng.uniform(-4.0, 1.0)), float(rng.uniform(-6.0, 0.0)), length=0.25, tail=0.15), at))
        at += gap
        gap *= float(rng.uniform(1.2, 1.6))
    return sl.reverb(sl.lowpass(sl.mix(*ticks), 5000.0), 1.4, 0.45, rng, bright=0.6, size=1.4)


def amb_vent(rng, variant):
    """A loose grille shudders in a duct."""
    rattle = sl.lowpass(S(f"metal/nails_{variant % 2 + 1}", -9.0, length=1.5, tail=0.5), 2200.0)
    shudder = S(f"metal/sheet_{variant + 3}", -9.0, -6.0)
    return sl.reverb(sl.mix(rattle, (shudder, 0.2)), 1.6, 0.5, rng, bright=0.4, size=1.5)


def amb_creak(rng, variant):
    """The building shifts its weight."""
    name, start, length, pitch = of(variant, ("creak/pier", 3.02, 1.7, -10.0), ("creak/hinge_e", 0.0, 2.2, -9.0), ("creak/hinge_h", 3.8, 1.8, -7.0))
    groan = sl.fade(S(name, pitch, start=start, length=length, tail=0.6), 0.12, 0.0)
    return sl.reverb(sl.lowpass(groan, 2200.0), 2.2, 0.6, rng, bright=0.3, size=1.8)


def amb_wind(rng, variant):
    """The polar night leans on the walls."""
    gust = S(of(variant, "wind/winter_a", "wind/winter_b", "wind/gusts"), -3.0, start=0.3, length=3.6, tail=1.2)
    gust = gust * sl.env_bell(len(gust), 0.5, 0.26)
    return sl.reverb(sl.lowpass(gust, 1600.0), 2.0, 0.5, rng, bright=0.3, size=1.8)


def amb_static(rng, variant):
    """A radio point on the wall coughs up a second of static."""
    static = S("static/clean", 0.0, start=of(variant, 0.15, 1.2, 2.2), length=of(variant, 1.1, 0.8, 1.0), tail=0.3)
    return sl.reverb(sl.speaker(sl.fade(static, 0.05, 0.0), rng, 400.0, 3200.0, 3.0, hiss=0.0, hum=0.0), 1.2, 0.4, rng, size=1.2)


def amb_phone(rng, variant):
    """A telephone rings in an office nobody will come back to. Far away."""
    ring = S("bell/alarm_clock", -3.0, start=0.1, length=0.9, tail=0.12)
    return sl.reverb(sl.lowpass(sl.sequence(ring, ring, gap=0.4), 2400.0), 2.4, 0.8, rng, bright=0.25, size=2.2)


def amb_buzz(rng, variant):
    """A transformer behind a wall."""
    buzz = S(of(variant, "em/room_3", "em/monitor_3"), -5.0, start=1.0, length=of(variant, 1.8, 2.2), tail=0.6)
    return sl.reverb(sl.lowpass(buzz * sl.env_bell(len(buzz), 0.5, 0.28), 1600.0), 1.2, 0.4, rng, bright=0.3)


def amb_boom(rng, variant):
    """Something heavy goes over, floors away: thunder heard through concrete is the same sound."""
    boom = S(of(variant, "thunder/deep_b", "thunder/deep_c", "mat/thunder_1"), -5.0, start=of(variant, 0.3, 1.0, 2.0), length=3.4, tail=2.0)
    return sl.reverb(sl.lowpass(sl.mix(boom, weight(-7.0, -4.0, hard=True)), 260.0), 3.0, 0.5, rng, bright=0.2, size=2.4)


def amb_scrape(rng, variant):
    """Metal drags along metal somewhere in the walls: a cymbal scraped with a coin, most of an octave down."""
    if variant % 2 == 0:
        scrape = S("cymbal/old_scrape_rapid", -10.0, length=3.6, tail=1.5)
    else:
        scrape = sl.fade(S("scrape/unpleasant_3", -7.0, start=0.3, length=3.2, tail=1.4), 0.3, 0.0)
    return sl.reverb(sl.lowpass(scrape, 2400.0), 2.8, 0.6, rng, bright=0.3, size=2.2)


# The beds are loaded whole, not streamed: the game has eight streams at once, and the six layers of the music may all
# be fading at the same moment.
def amb_pages(rng, variant):
    """Stage 17: somebody reads in the stacks, a hall away: a page, a wait, two pages, a book shut."""
    pages = [(S(f"paper/page_{1 + (variant + i) % 3}", -3.0 - i, -2.0 * i, length=0.9, tail=0.3), at) for i, at in enumerate((0.0, 1.3, 1.9)[:2 + variant % 2])]
    if variant == 2:
        pages.append((S("paper/book_close", -5.0, -4.0, length=0.7, tail=0.3), 2.6))
    return sl.reverb(sl.lowpass(sl.mix(*pages), 3600.0), 2.6, 0.6, rng, bright=0.35, size=2.0)


def amb_tube(rng, variant):
    """Stage 17: the draught in the tubes of the pneumatic post carries something past, knocking at the joints."""
    rush = sl.bandpass(S("fan/vent", 2.0, start=2.0 + 3.0 * variant, length=2.6, tail=1.0), 250.0, 2200.0)
    rush = rush * sl.env_bell(len(rush), 0.45, 0.22)
    knocks = [(S(of(variant + i, "metal/vs_hit_9", "metal/vs_hit_2"), 2.0, -12.0 - 2.0 * i, length=0.4, tail=0.2), 0.8 + 0.35 * i) for i in range(3)]
    return sl.reverb(sl.mix(peak(rush, -3.0), *knocks), 2.6, 0.5, rng, bright=0.35, size=2.0)


add("amb.lit", amb_lit, "bed", 1, 1.0, 0.0)
add("amb.dark", amb_dark, "bed", 1, 1.0, 0.0)
add("amb.drip", amb_drip, "amb", 4, 0.8, 16.0, "Капает вода", "Water drips")
add("amb.pipe_groan", amb_pipe_groan, "amb", 3, 0.8, 24.0, "Стонут трубы", "Pipes groan")
add("amb.pipe_tick", amb_pipe_tick, "amb", 3, 0.7, 16.0, "Щёлкает остывающая труба", "A cooling pipe ticks")
add("amb.vent", amb_vent, "amb", 3, 0.7, 20.0, "Дребезжит вентиляция", "A vent rattles")
add("amb.creak", amb_creak, "amb", 3, 0.8, 24.0, "Здание скрипит", "The building creaks")
add("amb.wind", amb_wind, "amb", 3, 0.8, 24.0, "Ветер за стеной", "Wind outside")
add("amb.static", amb_static, "amb", 3, 0.6, 16.0, "Хрипит радиоточка", "A radio point crackles")
add("amb.phone", amb_phone, "amb", 1, 0.8, 32.0, "Где-то звонит телефон", "A telephone rings somewhere")
add("amb.buzz", amb_buzz, "amb", 2, 0.6, 16.0, "Гудит трансформатор", "A transformer hums")
add("amb.boom", amb_boom, "amb", 3, 0.9, 32.0, "Где-то ухнуло", "Something booms far away")
add("amb.scrape", amb_scrape, "amb", 2, 0.9, 32.0, "Скрежет в стенах", "Metal scrapes in the walls")
add("amb.pages", amb_pages, "amb", 3, 0.8, 20.0, "Где-то листают страницы", "Somewhere pages are being turned")
add("amb.tube", amb_tube, "amb", 2, 0.8, 28.0, "В трубе что-то пронеслось", "Something flies past in a tube")


# --- Loops of the player's own state ---------------------------------------------------------------------------

def breathing(*parts: np.ndarray, overlap: float = 0.25, cutoff: float | None = None) -> np.ndarray:
    """Somebody's breath, as it was recorded, joined into a loop."""
    x = parts[0]
    for part in parts[1:]:
        o = samples(overlap)
        x = np.concatenate([x[:-o], x[-o:] * np.linspace(1.0, 0.0, o) + part[:o] * np.linspace(0.0, 1.0, o), part[o:]])
    if cutoff:
        x = sl.lowpass(x, cutoff, 1)
    return sl.loop(sl.hush(x), overlap)


def breath_hiding(rng, variant):
    """Your own breath in a shut locker: close, shaking, kept as quiet as you can."""
    return breathing(S("breath/scared_a", -1.0), S("breath/scared_b", -1.0), cutoff=4200.0)


def breath_wounded(rng, variant):
    """Wounded: every breath is work."""
    return breathing(S("breath/heavy_b", -1.0, start=0.2, length=4.9))


def breath_bad(rng, variant):
    """Badly wounded: slow, loud, dragged in and let go."""
    return breathing(S("breath/heavy_a", -3.0, length=5.9))


def nv_hum(rng, variant):
    """«Филин» working: the whine of its converter, just on the edge of hearing — a cathode-ray tube, as a coil hears it."""
    whine = sl.highpass(sl.source("em/monitor_1")[samples(1.5):samples(3.4)], 2500.0)
    # Held still, the way a sound is frozen by stretching it: a steady thread, no pulse to count.
    return sl.loop(sl.stretch(whine, 3.0, rng, 0.1)[:samples(4.5)], 0.5)


add("breath.hiding", breath_hiding, "soft", 1, 0.7, 0.0)
add("breath.wounded", breath_wounded, "soft", 1, 0.8, 0.0)
add("breath.bad", breath_bad, "soft", 1, 0.9, 0.0)
add("nv.hum", nv_hum, "tick", 1, 0.5, 0.0)
