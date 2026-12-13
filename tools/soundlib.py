"""Sound tools of the mod (stage 10): the bricks every sound of tools/sound_designs.py is built of.

The sounds are built of recordings of real things and real instruments (tools/sound_sources/, listed in
tools/sound_sources.py): this module reads a recording, cuts the events out of it, changes its pitch the way a tape
does, stretches it into a held texture, and puts it in a room. Around that — everything numpy and scipy — noise of
three colours for wind and hum, filters, envelopes, a reverb from a synthetic impulse response, saturation and the
filter of a loudspeaker. (The synthesis of struck bodies, tones and chirps the first version of the sound was made of
is still here for the tests of the meter and for the few places a recording has to be given weight.) Then the meter:
loudness by ITU-R BS.1770 (K-weighting, 400 ms blocks, gates) and the true peak, and the writer of OGG Vorbis files
(libsndfile through the `soundfile` package).

A sound is a float64 array: mono `(n,)` or stereo `(n, 2)`, at `SR`. Every random number comes from a generator
seeded by the name of the sound, so a sound is the same on every run.
"""

from __future__ import annotations

import math
import zlib
from dataclasses import dataclass
from fractions import Fraction
from functools import lru_cache
from pathlib import Path

import numpy as np
from scipy import signal

SR = 44100
TAU = 2.0 * math.pi


# --- Random and time -------------------------------------------------------------------------------------------

def rng_of(name: str, variant: int = 0) -> np.random.Generator:
    """The generator of a sound: seeded by its name and the number of its variant."""
    return np.random.default_rng([zlib.crc32(name.encode("utf-8")), variant])


def samples(seconds: float) -> int:
    return max(1, int(round(seconds * SR)))


def times(n: int) -> np.ndarray:
    return np.arange(n) / SR


def silence(seconds: float) -> np.ndarray:
    return np.zeros(samples(seconds))


def db(value: float) -> float:
    """Decibels to a factor."""
    return 10.0 ** (value / 20.0)


def to_db(value: float) -> float:
    return 20.0 * math.log10(max(value, 1e-12))


# --- Envelopes -------------------------------------------------------------------------------------------------

def env_exp(n: int, t60: float, attack: float = 0.0) -> np.ndarray:
    """A decay that falls 60 dB in `t60` seconds, after a linear attack."""
    t = times(n)
    out = np.exp(-6.9078 * t / max(t60, 1e-4))
    a = samples(attack) if attack > 0 else 0
    if a > 1:
        out[:a] *= np.linspace(0.0, 1.0, a)
    return out


def env_points(n: int, points: list[tuple[float, float]], curve: float = 1.0) -> np.ndarray:
    """An envelope through (seconds, value) points, linear between them (or bent by `curve`)."""
    xs = np.array([p[0] for p in points]) * SR
    ys = np.array([p[1] for p in points], dtype=float)
    out = np.interp(np.arange(n), xs, ys)
    return out if curve == 1.0 else np.sign(out) * np.abs(out) ** curve


def env_bell(n: int, centre: float = 0.5, width: float = 0.25) -> np.ndarray:
    """A smooth swell and fall: a Gaussian over the whole sound."""
    x = np.linspace(0.0, 1.0, n)
    return np.exp(-0.5 * ((x - centre) / width) ** 2)


def fade(x: np.ndarray, fade_in: float = 0.002, fade_out: float = 0.01) -> np.ndarray:
    """Short fades at both ends: no click where the sound starts and stops."""
    out = np.array(x, dtype=float, copy=True)
    n = len(out)
    a = min(samples(fade_in), n // 2)
    b = min(samples(fade_out), n // 2)
    ramp_in = 0.5 - 0.5 * np.cos(np.linspace(0.0, math.pi, a))
    ramp_out = 0.5 + 0.5 * np.cos(np.linspace(0.0, math.pi, b))
    if out.ndim == 2:
        ramp_in, ramp_out = ramp_in[:, None], ramp_out[:, None]
    if a > 0:
        out[:a] *= ramp_in
    if b > 0:
        out[-b:] *= ramp_out
    return out


def smooth_random(n: int, rng: np.random.Generator, rate: float, low: float = 0.0, high: float = 1.0) -> np.ndarray:
    """A slow random curve between `low` and `high` that changes about `rate` times a second."""
    knots = max(4, int(n / SR * rate) + 4)
    values = rng.uniform(low, high, knots)
    x = np.linspace(0, knots - 1, n)
    index = np.floor(x).astype(int).clip(0, knots - 2)
    frac = x - index
    frac = frac * frac * (3.0 - 2.0 * frac)
    return values[index] * (1.0 - frac) + values[index + 1] * frac


# --- Noise -----------------------------------------------------------------------------------------------------

def white(n: int, rng: np.random.Generator) -> np.ndarray:
    return rng.standard_normal(n)


def pink(n: int, rng: np.random.Generator) -> np.ndarray:
    """1/f noise (Paul Kellet's filter of white noise)."""
    b = [0.049922035, -0.095993537, 0.050612699, -0.004408786]
    a = [1.0, -2.494956002, 2.017265875, -0.522189400]
    out = signal.lfilter(b, a, rng.standard_normal(n + 2048))[2048:]
    return out / (np.std(out) + 1e-12)


def brown(n: int, rng: np.random.Generator) -> np.ndarray:
    """1/f² noise: a leaky sum of white noise."""
    out = signal.lfilter([1.0], [1.0, -0.997], rng.standard_normal(n + 4096))[4096:]
    return out / (np.std(out) + 1e-12)


# --- Filters ---------------------------------------------------------------------------------------------------

def _clip_freq(f: float) -> float:
    return float(min(max(f, 5.0), SR * 0.49))


def lowpass(x: np.ndarray, cutoff: float, order: int = 2) -> np.ndarray:
    sos = signal.butter(order, _clip_freq(cutoff), "lowpass", fs=SR, output="sos")
    return signal.sosfilt(sos, x, axis=0)


def highpass(x: np.ndarray, cutoff: float, order: int = 2) -> np.ndarray:
    sos = signal.butter(order, _clip_freq(cutoff), "highpass", fs=SR, output="sos")
    return signal.sosfilt(sos, x, axis=0)


def bandpass(x: np.ndarray, low: float, high: float, order: int = 2) -> np.ndarray:
    sos = signal.butter(order, [_clip_freq(low), _clip_freq(max(high, low * 1.01))], "bandpass", fs=SR, output="sos")
    return signal.sosfilt(sos, x, axis=0)


def resonate(x: np.ndarray, freq: float, q: float, gain: float = 1.0) -> np.ndarray:
    """One resonance: a band-pass biquad of quality `q` at `freq`, with unit gain at its peak."""
    b, a = signal.iirpeak(_clip_freq(freq), q, fs=SR)
    return gain * signal.lfilter(b, a, x, axis=0)


def body(x: np.ndarray, resonances: list[tuple[float, float, float]], dry: float = 0.0) -> np.ndarray:
    """A resonant body: `x` through parallel resonances (freq, q, gain), plus some of `x` itself."""
    out = dry * np.asarray(x, dtype=float)
    for freq, q, gain in resonances:
        out = out + resonate(x, freq, q, gain)
    return out


def shelf(x: np.ndarray, freq: float, gain_db: float, high: bool = True) -> np.ndarray:
    """A shelving filter (RBJ): raises or lowers everything above (or below) `freq` by `gain_db`."""
    a_lin = 10.0 ** (gain_db / 40.0)
    w0 = TAU * _clip_freq(freq) / SR
    alpha = math.sin(w0) / 2.0 * math.sqrt(2.0)
    cos = math.cos(w0)
    root = 2.0 * math.sqrt(a_lin) * alpha
    if high:
        b = [a_lin * ((a_lin + 1) + (a_lin - 1) * cos + root), -2 * a_lin * ((a_lin - 1) + (a_lin + 1) * cos),
             a_lin * ((a_lin + 1) + (a_lin - 1) * cos - root)]
        a = [(a_lin + 1) - (a_lin - 1) * cos + root, 2 * ((a_lin - 1) - (a_lin + 1) * cos), (a_lin + 1) - (a_lin - 1) * cos - root]
    else:
        b = [a_lin * ((a_lin + 1) - (a_lin - 1) * cos + root), 2 * a_lin * ((a_lin - 1) - (a_lin + 1) * cos),
             a_lin * ((a_lin + 1) - (a_lin - 1) * cos - root)]
        a = [(a_lin + 1) + (a_lin - 1) * cos + root, -2 * ((a_lin - 1) + (a_lin + 1) * cos), (a_lin + 1) + (a_lin - 1) * cos - root]
    return signal.lfilter(np.array(b) / a[0], np.array(a) / a[0], x, axis=0)


def band_noise(n: int, rng: np.random.Generator, centre, width: float) -> np.ndarray:
    """
    Noise in a band `width` Hz wide around `centre` (a number or a curve of n values, Hz): two slow noises carried by
    a sine and a cosine whose pitch follows the curve. This is how whooshes, wind and hisses move.
    """
    centre = np.broadcast_to(np.asarray(centre, dtype=float), (n,))
    phase = TAU * np.cumsum(centre) / SR
    half = max(width * 0.5, 2.0)
    i = lowpass(rng.standard_normal(n + 1024), half, 2)[1024:]
    q = lowpass(rng.standard_normal(n + 1024), half, 2)[1024:]
    out = i * np.cos(phase) + q * np.sin(phase)
    return out / (np.std(out) + 1e-12)


# --- Tones -----------------------------------------------------------------------------------------------------

def phase_of(freq, n: int) -> np.ndarray:
    """The running phase of a tone whose pitch is a number or a curve (Hz)."""
    freq = np.broadcast_to(np.asarray(freq, dtype=float), (n,))
    return TAU * np.cumsum(freq) / SR


def sine(freq, n: int, phase: float = 0.0) -> np.ndarray:
    return np.sin(phase_of(freq, n) + phase)


def saw(freq, n: int, harmonics: int = 24, phase: float = 0.0) -> np.ndarray:
    """A band-limited sawtooth: a sum of harmonics that stay below a third of the sample rate."""
    base = phase_of(freq, n) + phase
    top = float(np.max(freq)) if np.ndim(freq) else float(freq)
    count = max(1, min(harmonics, int(SR / 3.0 / max(top, 1.0))))
    out = np.zeros(n)
    for k in range(1, count + 1):
        out += np.sin(k * base) / k
    return out * (2.0 / math.pi)


def square(freq, n: int, harmonics: int = 16) -> np.ndarray:
    base = phase_of(freq, n)
    top = float(np.max(freq)) if np.ndim(freq) else float(freq)
    out = np.zeros(n)
    for k in range(1, 2 * harmonics, 2):
        if k * top > SR / 3.0:
            break
        out += np.sin(k * base) / k
    return out * (4.0 / math.pi)


def fm(carrier, ratio: float, index, n: int) -> np.ndarray:
    """A two-operator FM tone: bells, growls, buzzers."""
    mod = np.sin(phase_of(np.asarray(carrier, dtype=float) * ratio, n))
    return np.sin(phase_of(carrier, n) + np.asarray(index) * mod)


def glide(n: int, start: float, end: float, curve: float = 1.0) -> np.ndarray:
    """A pitch curve from `start` to `end` Hz, exponential in pitch; `curve` > 1 lingers at the start."""
    x = np.linspace(0.0, 1.0, n) ** curve
    return start * (end / start) ** x


def note(semitones: float, base: float = 146.83) -> float:
    """A pitch `semitones` above D3 (the key of the music: D minor)."""
    return base * 2.0 ** (semitones / 12.0)


# --- Struck and rubbed bodies ----------------------------------------------------------------------------------

# Ratios of the partials of struck things (to the lowest one).
BAR = (1.0, 2.756, 5.404, 8.933, 13.344, 18.64)
PLATE = (1.0, 1.59, 2.14, 2.30, 2.65, 2.92, 3.16, 3.50, 3.60, 4.06, 4.60, 5.1, 5.9, 6.8)
GLASS = (1.0, 2.32, 4.25, 6.63, 9.38)
BELL = (0.5, 1.0, 1.183, 1.506, 2.0, 2.514, 2.662, 3.011, 4.166, 5.433, 6.796)
WOOD = (1.0, 1.72, 2.41, 3.3, 4.6)


@dataclass(frozen=True)
class Mode:
    freq: float
    t60: float
    amp: float


def modes_of(base: float, ratios, t60: float, rng: np.random.Generator, tilt: float = 0.7, spread: float = 0.02,
             damping: float = 0.6) -> list[Mode]:
    """
    The modes of a body: partials at `ratios` of `base`, each a little off (`spread`), higher ones quieter (`tilt` per
    partial) and shorter (`damping`: how much faster the highest dies than the lowest).
    """
    out = []
    count = len(ratios)
    for i, ratio in enumerate(ratios):
        freq = base * ratio * (1.0 + rng.uniform(-spread, spread))
        if freq > SR * 0.45:
            continue
        share = i / max(1, count - 1)
        out.append(Mode(freq, t60 * (1.0 - damping * share) * rng.uniform(0.8, 1.2), tilt ** i * rng.uniform(0.6, 1.0)))
    return out


def ring(modes: list[Mode], seconds: float, rng: np.random.Generator) -> np.ndarray:
    """The ringing of a struck body: its modes as decaying sines (the impulse response)."""
    n = samples(seconds)
    t = times(n)
    out = np.zeros(n)
    for mode in modes:
        out += mode.amp * np.exp(-6.9078 * t / max(mode.t60, 1e-3)) * np.sin(TAU * mode.freq * t + rng.uniform(0, TAU))
    return out


def strike(modes: list[Mode], seconds: float, rng: np.random.Generator, hardness: float = 0.5, thump: float = 0.0,
           thump_freq: float = 90.0) -> np.ndarray:
    """
    A blow: the body's ringing excited by a short burst of noise — the harder the blow, the shorter and brighter the
    burst — plus, for heavy things, a low thump.
    """
    contact = samples(0.0008 + (1.0 - hardness) * 0.006)
    burst = rng.standard_normal(contact) * np.hanning(contact)
    burst = lowpass(np.concatenate([burst, np.zeros(64)]), 1500.0 + hardness * 14000.0)
    out = signal.fftconvolve(ring(modes, seconds, rng), burst)[:samples(seconds)]
    out /= np.max(np.abs(out)) + 1e-12
    if thump > 0:
        n = len(out)
        length = min(n, samples(0.25))
        low = sine(glide(length, thump_freq * 1.8, thump_freq * 0.7, 0.5), length) * env_exp(length, 0.16, 0.002)
        out[:length] += thump * low
    return out


def click(rng: np.random.Generator, freq: float = 3000.0, t60: float = 0.012, noise: float = 0.5) -> np.ndarray:
    """A tiny tick: a few milliseconds of a damped tone and noise."""
    n = samples(max(0.02, t60 * 2.5))
    out = sine(freq, n, rng.uniform(0, TAU)) * env_exp(n, t60) + noise * highpass(white(n, rng), freq * 0.6) * env_exp(n, t60 * 0.5)
    return out / (np.max(np.abs(out)) + 1e-12)


def creak(seconds: float, rng: np.random.Generator, pitch, resonances: list[tuple[float, float, float]], jitter: float = 0.12,
          roughness: float = 0.5) -> np.ndarray:
    """
    Stick-slip friction (a hinge, a floorboard, a joint): a train of pulses whose rate follows `pitch` (Hz, a number
    or a curve) with a jitter, through the resonances of the thing that creaks.
    """
    n = samples(seconds)
    pitch = np.broadcast_to(np.asarray(pitch, dtype=float), (n,))
    pulses = np.zeros(n)
    position = 0.0
    while position < n - 1:
        index = int(position)
        pulses[index] += rng.uniform(1.0 - roughness, 1.0) * (1.0 if rng.random() > 0.08 else -0.6)
        period = SR / max(pitch[index], 1.0)
        position += period * (1.0 + rng.uniform(-jitter, jitter))
    pulses = lowpass(pulses, 9000.0)
    out = body(pulses, resonances, dry=0.15)
    return out / (np.max(np.abs(out)) + 1e-12)


def scatter(seconds: float, rng: np.random.Generator, grain, count: int, spread: float = 1.0, gain_fall: float = 0.0) -> np.ndarray:
    """
    Many small sounds over a while (shards, a chain, bottles): `grain(rng)` gives each one; they crowd towards the
    start when `spread` > 1 and get quieter towards the end by `gain_fall` (0..1).
    """
    n = samples(seconds)
    out = np.zeros(n)
    for _ in range(count):
        at = rng.random() ** spread
        piece = grain(rng)
        start = int(at * (n - 1))
        end = min(n, start + len(piece))
        out[start:end] += piece[:end - start] * (1.0 - gain_fall * at) * rng.uniform(0.4, 1.0)
    return out


# --- Space and colour ------------------------------------------------------------------------------------------

def impulse_response(rt60: float, rng: np.random.Generator, bright: float = 0.5, predelay: float = 0.0, early: int = 6,
                     size: float = 1.0) -> np.ndarray:
    """
    A room as an impulse response: a few early reflections, then noise that decays `rt60` seconds, its highs dying
    faster (the darker the room, the faster).
    """
    n = samples(rt60 * 1.1 + predelay + 0.05)
    t = times(n)
    tail = rng.standard_normal(n) * np.exp(-6.9078 * t / rt60)
    dark = lowpass(tail, 900.0 + 2500.0 * bright) * np.exp(-6.9078 * t / (rt60 * 1.0))
    high = highpass(tail, 2000.0) * np.exp(-6.9078 * t / (rt60 * (0.25 + 0.5 * bright)))
    out = dark + (0.3 + 0.7 * bright) * high
    # The tail swells in over the first milliseconds: the first reflections come before it is dense.
    build = samples(0.008 + 0.02 * size)
    out[:build] *= np.linspace(0.0, 1.0, build) ** 2
    for _ in range(early):
        at = samples(rng.uniform(0.004, 0.012 + 0.035 * size))
        if at < n:
            out[at] += rng.uniform(0.3, 0.8) * (1.0 if rng.random() > 0.5 else -1.0) * 6.0
    shift = samples(predelay)
    if shift > 1:
        out = np.concatenate([np.zeros(shift), out])[:n]
    return out / (np.sqrt(np.sum(out ** 2)) + 1e-12)


def reverb(x: np.ndarray, rt60: float, wet: float, rng: np.random.Generator, bright: float = 0.5, predelay: float = 0.0,
           size: float = 1.0, tail: bool = True) -> np.ndarray:
    """`x` in a room: itself plus `wet` of its reverberation. The result is longer by the room's tail (unless `tail` is False)."""
    x = np.asarray(x, dtype=float)
    if x.ndim == 2:
        left = reverb(x[:, 0], rt60, wet, rng, bright, predelay, size, tail)
        right = reverb(x[:, 1], rt60, wet, rng, bright, predelay, size, tail)
        return np.stack([left, right], axis=1)
    ir = impulse_response(rt60, rng, bright, predelay, size=size)
    echo = signal.fftconvolve(x, ir)
    out = np.zeros(len(echo))
    out[:len(x)] = x
    out += wet * echo
    return out if tail else out[:len(x)]


def saturate(x: np.ndarray, drive: float) -> np.ndarray:
    """Soft clipping: the warmth (or the growl) of an overdriven amplifier. Loudness stays about the same."""
    drive = max(drive, 1e-3)
    return np.tanh(np.asarray(x, dtype=float) * drive) / math.tanh(drive)


def crush(x: np.ndarray, bits: int = 8, hold: int = 4) -> np.ndarray:
    """A cheap converter: fewer bits, each sample held `hold` times."""
    x = np.asarray(x, dtype=float)
    held = np.repeat(x[::hold], hold, axis=0)[:len(x)]
    if len(held) < len(x):
        held = np.concatenate([held, np.zeros(len(x) - len(held))])
    levels = 2.0 ** (bits - 1)
    return np.round(held * levels) / levels


def speaker(x: np.ndarray, rng: np.random.Generator, low: float = 320.0, high: float = 3400.0, drive: float = 2.5,
            hiss: float = 0.012, hum: float = 0.006, peak: float = 1700.0) -> np.ndarray:
    """
    The loudspeaker of a public address system or a radio set: a narrow band with a nasal peak, an overdriven
    amplifier, tape hiss and the hum of the mains under it.
    """
    x = np.asarray(x, dtype=float)
    x = x / (np.max(np.abs(x)) + 1e-12)
    out = bandpass(x, low, high, 3)
    out = out + 0.6 * resonate(out, peak, 2.5)
    out = saturate(out, drive)
    out = bandpass(out, low * 0.9, high * 1.1, 2)
    n = len(out)
    out = out + hiss * bandpass(white(n, rng), 600.0, 5000.0) + hum * (sine(50.0, n) + 0.5 * sine(100.0, n) + 0.3 * sine(150.0, n))
    return out


def stereo(left: np.ndarray, right: np.ndarray | None = None) -> np.ndarray:
    right = left if right is None else right
    n = max(len(left), len(right))
    out = np.zeros((n, 2))
    out[:len(left), 0] = left
    out[:len(right), 1] = right
    return out


def widen(x: np.ndarray, rng: np.random.Generator, amount: float = 0.35, delay: float = 0.011) -> np.ndarray:
    """A mono sound made wide: a short delayed, filtered copy, out of phase between the ears."""
    x = np.asarray(x, dtype=float)
    shift = samples(delay * rng.uniform(0.8, 1.2))
    side = np.concatenate([np.zeros(shift), bandpass(x, 300.0, 6000.0)])[:len(x)] * amount
    return np.stack([x + side, x - side], axis=1)


def pan(x: np.ndarray, position: float) -> np.ndarray:
    """A mono sound placed between the ears: -1 left, 0 centre, 1 right (equal power)."""
    angle = (position + 1.0) * math.pi / 4.0
    return np.stack([x * math.cos(angle), x * math.sin(angle)], axis=1)


def level(x: np.ndarray, decibels: float) -> np.ndarray:
    """A part of a mix at a chosen level: its loudness over the whole of it (root mean square) set to `decibels`."""
    x = np.asarray(x, dtype=float)
    rms = math.sqrt(float(np.mean(x ** 2)))
    return x * (db(decibels) / rms) if rms > 0 else x


def mix(*parts: tuple[np.ndarray, float] | np.ndarray, length: int | None = None) -> np.ndarray:
    """Sounds on top of each other: arrays, or (array, start in seconds) pairs."""
    placed = []
    for part in parts:
        data, start = (part, 0.0) if isinstance(part, np.ndarray) else part
        placed.append((np.asarray(data, dtype=float), samples(start) if start > 0 else 0))
    wide = any(data.ndim == 2 for data, _ in placed)
    total = length or max(start + len(data) for data, start in placed)
    out = np.zeros((total, 2)) if wide else np.zeros(total)
    for data, start in placed:
        end = min(total, start + len(data))
        if end <= start:
            continue
        piece = data[:end - start]
        if wide and piece.ndim == 1:
            piece = np.stack([piece, piece], axis=1)
        out[start:end] += piece
    return out


def sequence(*parts: np.ndarray, gap: float = 0.0) -> np.ndarray:
    """Sounds one after another, `gap` seconds apart."""
    out = []
    for i, part in enumerate(parts):
        out.append(np.asarray(part, dtype=float))
        if gap > 0 and i < len(parts) - 1:
            out.append(np.zeros((samples(gap),) + out[-1].shape[1:]))
    return np.concatenate(out, axis=0)


def loop(x: np.ndarray, overlap: float) -> np.ndarray:
    """
    A seamless loop out of `x`: its last `overlap` seconds are folded onto its start with an equal-power crossfade,
    so the end of the result runs straight into its beginning.
    """
    x = np.asarray(x, dtype=float)
    o = samples(overlap)
    if o * 2 >= len(x):
        raise ValueError("the overlap of a loop must be shorter than half of it")
    body_part = np.array(x[:len(x) - o], copy=True)
    ramp = np.linspace(0.0, math.pi / 2.0, o)
    fade_in, fade_out = np.sin(ramp), np.cos(ramp)
    if x.ndim == 2:
        fade_in, fade_out = fade_in[:, None], fade_out[:, None]
    body_part[:o] = body_part[:o] * fade_in + x[len(x) - o:] * fade_out
    return body_part


# --- Recordings ------------------------------------------------------------------------------------------------

SOURCES = Path(__file__).resolve().parent / "sound_sources"
# The recordings read since the module was loaded (tools/gen_sounds.py --used; the importer keeps only these).
USED: set[str] = set()


@lru_cache(maxsize=None)
def _recording(name: str) -> np.ndarray:
    path = SOURCES / f"{name}.ogg"
    if not path.is_file():
        raise FileNotFoundError(f"no recording «{name}» in tools/sound_sources (tools/sound_sources.py lists them; "
                                "python tools/import_sound_sources.py brings them in)")
    data, rate = read_audio(path)
    data = resample(data, rate, SR)
    data.setflags(write=False)
    return data


def source(name: str, stereo: bool = False) -> np.ndarray:
    """A recording of tools/sound_sources: mono (a stereo file is mixed down) unless `stereo` (a mono file is doubled)."""
    USED.add(name)
    data = _recording(name)
    if stereo:
        return np.array(data if data.ndim == 2 else np.stack([data, data], axis=1), dtype=float)
    return np.array(data.mean(axis=1) if data.ndim == 2 else data, dtype=float)


def repitch(x: np.ndarray, semitones: float) -> np.ndarray:
    """Higher or lower the way a tape does it: `semitones` down is also that much slower. A voice a third lower is a
    bigger throat, a door a fourth lower is a heavier door."""
    if abs(semitones) < 1e-6:
        return np.array(x, dtype=float)
    ratio = Fraction(2.0 ** (-semitones / 12.0)).limit_denominator(240)
    return signal.resample_poly(np.asarray(x, dtype=float), ratio.numerator, ratio.denominator, axis=0)


def events(x: np.ndarray, rise: float = 9.0, floor: float = -24.0, gap: float = 0.12, lead: float = 0.012) -> list[tuple[int, int]]:
    """
    Where the separate events of a recording are — the steps of someone walking, the drops of a tap, the breaths:
    (start, end) in samples, in the order they come. An event starts where the level jumps `rise` dB over what was
    just before, at least `floor` dB from the loudest moment of the recording and `gap` seconds after the last one;
    it ends where the next one starts (or the recording ends). `lead` seconds are kept before each start.
    """
    mono = x.mean(axis=1) if x.ndim == 2 else np.asarray(x, dtype=float)
    hop = samples(0.005)
    frames = len(mono) // hop
    if frames < 4:
        return [(0, len(mono))]
    envelope = np.sqrt(np.mean(mono[:frames * hop].reshape(frames, hop) ** 2, axis=1)) + 1e-9
    level = 20.0 * np.log10(envelope / envelope.max())
    window = max(4, int(round(0.1 / 0.005)))
    starts: list[int] = []
    last = -10 ** 9
    for k in range(1, frames - 1):
        if level[k] < floor or level[k] < level[k - 1] or level[k] < level[k + 1] or (k - last) * 0.005 < gap:
            continue
        before = float(np.min(level[max(0, k - window):k]))
        if level[k] - before < rise:
            continue
        start = k
        while start > 0 and level[start - 1] > before + 3.0:
            start -= 1
        starts.append(max(0, start * hop - samples(lead)))
        last = k
    if not starts:
        return [(0, len(mono))]
    ends = starts[1:] + [len(mono)]
    return list(zip(starts, ends))


def event(x: np.ndarray, index: int, length: float | None = None, tail: float = 0.03, **how) -> np.ndarray:
    """The `index`-th event of a recording (they wrap around), faded out before the next one starts."""
    found = events(x, **how)
    start, end = found[index % len(found)]
    if length is not None:
        end = min(end, start + samples(length))
    return fade(np.array(x[start:end], dtype=float), 0.001, min(tail, max(0.002, (end - start) / SR * 0.4)))


def stretch(x: np.ndarray, factor: float, rng: np.random.Generator, window: float = 0.25, wide: bool = False) -> np.ndarray:
    """
    A recording held `factor` times longer without getting lower (the «Paulstretch» of Nasca Octavian Paul): each
    window of it keeps what it is made of — which frequencies, how much of each — and loses when exactly each of them
    sounded. A bowed cymbal becomes a minute of bowed cymbal, a breath becomes air in a duct; nothing of it is an
    oscillator. `wide` makes the two channels differ (a mono recording becomes stereo).
    """
    x = np.asarray(x, dtype=float)
    channels = [x] if x.ndim == 1 else [x[:, c] for c in range(x.shape[1])]
    if wide and len(channels) == 1:
        channels = [x, x]
    size = 1 << int(round(math.log2(max(256, window * SR))))
    half = size // 2
    shape = (1.0 - np.linspace(-1.0, 1.0, size) ** 2) ** 1.25
    step_in = half / factor
    count = max(1, int((len(channels[0]) - size) / step_in) + 1) if len(channels[0]) > size else 1
    out = []
    for channel in channels:
        padded = np.concatenate([channel, np.zeros(size)])
        y = np.zeros(count * half + size)
        for i in range(count):
            start = int(i * step_in)
            spectrum = np.abs(np.fft.rfft(padded[start:start + size] * shape))
            phases = rng.uniform(0.0, TAU, len(spectrum))
            y[i * half:i * half + size] += np.fft.irfft(spectrum * np.exp(1j * phases), size) * shape
        out.append(y[half:half + count * half])
    made = out[0] if len(out) == 1 else np.stack(out, axis=1)
    peak = float(np.max(np.abs(made)))
    return made / peak * float(np.max(np.abs(x))) if peak > 0 else made


def hush(x: np.ndarray, floor: float = -32.0, depth: float = 14.0, knee: float = 10.0) -> np.ndarray:
    """
    The room a quiet thing was recorded in, pushed back: whatever is more than `floor` dB under the loudest moment goes
    down by up to `depth` dB more (over `knee` dB), so that between two breaths there is not the hiss of a microphone.
    """
    x = np.asarray(x, dtype=float)
    mono = x.mean(axis=1) if x.ndim == 2 else x
    level = np.sqrt(np.maximum(lowpass(mono ** 2, 9.0), 1e-14))
    relative = 20.0 * np.log10(level / (level.max() + 1e-12) + 1e-9)
    gain = db(-depth * np.clip((floor - relative) / knee, 0.0, 1.0))
    return x * (gain[:, None] if x.ndim == 2 else gain)


def reverse(x: np.ndarray) -> np.ndarray:
    return np.array(x[::-1], dtype=float)


def clip_to(x: np.ndarray, seconds: float, fade_out: float = 0.05) -> np.ndarray:
    """The first `seconds` of a sound, faded out."""
    return fade(np.array(x[:samples(seconds)], dtype=float), 0.0, fade_out)


def duck_under(x: np.ndarray, by: np.ndarray, depth: float = 0.6, attack: float = 0.01, release: float = 0.2) -> np.ndarray:
    """`x` steps back while `by` is loud (a side-chain): a drum is heard through a drone."""
    mono = by.mean(axis=1) if by.ndim == 2 else by
    n = len(x)
    level = np.abs(np.concatenate([mono, np.zeros(max(0, n - len(mono)))])[:n])
    follow = np.zeros(n)
    up, down = math.exp(-1.0 / (attack * SR)), math.exp(-1.0 / (release * SR))
    state = 0.0
    for i in range(n):
        coefficient = up if level[i] > state else down
        state = coefficient * state + (1.0 - coefficient) * level[i]
        follow[i] = state
    gain = 1.0 - depth * np.clip(follow / (follow.max() + 1e-12), 0.0, 1.0)
    return x * (gain[:, None] if x.ndim == 2 else gain)


# --- Loudness and peaks (ITU-R BS.1770-4) ----------------------------------------------------------------------

def k_weight(x: np.ndarray, rate: int = SR) -> np.ndarray:
    """
    The K-weighting of BS.1770: a high shelf of +4 dB above 1.7 kHz, then a high-pass at 38 Hz. The two biquads are
    made for any sample rate from the standard's analogue prototype (at 48 kHz they are the coefficients of the
    standard itself).
    """
    gain, f0, q = 3.999843853973347, 1681.974450955533, 0.7071752369554196
    k = math.tan(math.pi * f0 / rate)
    vh = 10.0 ** (gain / 20.0)
    vb = vh ** 0.4996667741545416
    a0 = 1.0 + k / q + k * k
    b = np.array([(vh + vb * k / q + k * k) / a0, 2.0 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0])
    a = np.array([1.0, 2.0 * (k * k - 1.0) / a0, (1.0 - k / q + k * k) / a0])
    out = signal.lfilter(b, a, x, axis=0)
    f0, q = 38.13547087602444, 0.5003270373238773
    k = math.tan(math.pi * f0 / rate)
    a0 = 1.0 + k / q + k * k
    a = np.array([1.0, 2.0 * (k * k - 1.0) / a0, (1.0 - k / q + k * k) / a0])
    return signal.lfilter(np.array([1.0, -2.0, 1.0]), a, out, axis=0)


def block_loudness(x: np.ndarray, rate: int = SR) -> np.ndarray:
    """The loudness of every 400 ms block (75 % overlap), LUFS. A shorter sound is one block, padded with silence."""
    x = np.asarray(x, dtype=float)
    if x.ndim == 1:
        x = x[:, None]
    block = int(round(0.4 * rate))
    step = block // 4
    if len(x) < block:
        x = np.concatenate([x, np.zeros((block - len(x), x.shape[1]))])
    weighted = k_weight(x, rate)
    power = np.sum(weighted ** 2, axis=1)
    sums = np.concatenate([[0.0], np.cumsum(power)])
    starts = np.arange(0, len(x) - block + 1, step)
    mean = (sums[starts + block] - sums[starts]) / block
    return -0.691 + 10.0 * np.log10(np.maximum(mean, 1e-15))


def loudness(x: np.ndarray, rate: int = SR) -> float:
    """
    Integrated loudness, LUFS: the mean of the blocks that pass the absolute gate (−70 LUFS) and the relative gate
    (10 LU under the mean of those).
    """
    blocks = block_loudness(x, rate)
    power = 10.0 ** ((blocks + 0.691) / 10.0)
    kept = power[blocks > -70.0]
    if len(kept) == 0:
        return -70.0
    relative = -0.691 + 10.0 * math.log10(np.mean(kept)) - 10.0
    kept = power[(blocks > -70.0) & (blocks > relative)]
    if len(kept) == 0:
        return -70.0
    return float(-0.691 + 10.0 * math.log10(np.mean(kept)))


def momentary_max(x: np.ndarray, rate: int = SR) -> float:
    """The loudest 400 ms of a sound, LUFS: how loud a short sound is at its loudest."""
    return float(np.max(block_loudness(x, rate)))


def true_peak(x: np.ndarray) -> float:
    """The peak between the samples too (four times oversampled), dBFS."""
    x = np.asarray(x, dtype=float)
    if len(x) == 0:
        return -120.0
    up = signal.resample_poly(x, 4, 1, axis=0)
    return to_db(float(np.max(np.abs(up))))


# How loud each kind of sound is made (LUFS) and how it is measured: «m» — the loudest 400 ms, «i» — integrated.
LOUDNESS = {
    "tick": (-32.0, "m"),     # pins, relays, small clicks
    "soft": (-27.0, "m"),     # footsteps, cloth, breath
    "mid": (-21.0, "m"),      # doors, things, mechanisms
    "loud": (-15.0, "m"),     # slams, crashes, bangs, screams
    "amb": (-25.0, "m"),      # sounds of the building
    "bed": (-30.0, "i"),      # the hum and the wind under everything
    "music": (-21.0, "i"),    # layers of the music director
    "stinger": (-16.0, "i"),  # musical accents
    "voice": (-18.0, "i"),    # speech
}
PEAK_CEILING = -1.5
TOLERANCE = 1.0


def measure(x: np.ndarray, kind: str, rate: int = SR) -> float:
    return loudness(x, rate) if LOUDNESS[kind][1] == "i" else momentary_max(x, rate)


def normalize(x: np.ndarray, kind: str) -> np.ndarray:
    """
    Brings a sound to the loudness of its kind with its peaks under the ceiling. Most sounds only need a gain. A sound
    too peaky for that (a crack, a slam) is driven into a soft clipper — the peaks are rounded off at the ceiling —
    just hard enough to reach its loudness: that is what makes a bang a bang.
    """
    target = LOUDNESS[kind][0]
    out = np.asarray(x, dtype=float)
    out = out - np.mean(out, axis=0)
    peak = np.max(np.abs(out))
    if peak <= 0:
        return out
    out = out / peak
    ceiling = db(PEAK_CEILING)
    gain = db(target - measure(out, kind))
    if gain <= ceiling:
        return out * gain

    # The clipper works on the sound four times oversampled, so the rounded peaks stay under the ceiling between the
    # samples too.
    fine = signal.resample_poly(out, 4, 1, axis=0)

    # (a decibel lower than the ceiling: coming back down to the sample rate lets the rounded tops ring a little).
    top = ceiling * db(-1.0)

    def driven(drive: float) -> np.ndarray:
        return signal.resample_poly(top * np.tanh(drive * fine), 1, 4, axis=0)[:len(out)]

    low, high = gain / ceiling * 0.5, gain / ceiling * 64.0
    for _ in range(40):
        middle = math.sqrt(low * high)
        if measure(driven(middle), kind) < target:
            low = middle
        else:
            high = middle
    shaped = driven(math.sqrt(low * high))
    # Whatever still pokes out between the samples is brought under full scale (at the cost of a little loudness).
    over = true_peak(shaped) + 0.3
    return shaped * db(-over) if over > 0 else shaped


# --- Files -----------------------------------------------------------------------------------------------------

def write_ogg(path: Path, x: np.ndarray, rate: int = SR, quality: float = 0.4) -> None:
    """Writes an OGG Vorbis file (the format the game plays); `quality` is the encoder's, 0 (smallest) to 1 (best)."""
    import soundfile

    path.parent.mkdir(parents=True, exist_ok=True)
    data = np.clip(np.asarray(x, dtype=np.float32), -1.0, 1.0)
    # In blocks: libsndfile has had trouble with very long Vorbis streams written in one call. (libsndfile's
    # «compression level» is the quality upside down.)
    with soundfile.SoundFile(str(path), "w", samplerate=rate, channels=1 if data.ndim == 1 else data.shape[1], format="OGG",
                             subtype="VORBIS", compression_level=1.0 - quality) as out:
        for start in range(0, len(data), 1 << 16):
            out.write(data[start:start + (1 << 16)])


def read_audio(path: Path) -> tuple[np.ndarray, int]:
    import soundfile

    data, rate = soundfile.read(str(path), dtype="float64", always_2d=False)
    return data, rate


def resample(x: np.ndarray, source: int, target: int = SR) -> np.ndarray:
    if source == target:
        return np.asarray(x, dtype=float)
    divisor = math.gcd(source, target)
    return signal.resample_poly(np.asarray(x, dtype=float), target // divisor, source // divisor, axis=0)


def shape_of(x: np.ndarray, rate: int = SR, bands: int = 24, frames: int = 16) -> np.ndarray:
    """
    The shape of a sound for comparing two renderings of it: the level (dB) of `bands` bands over `frames` stretches
    of time. Two encodings of the same sound differ here by a fraction of a decibel; another sound by many.
    """
    x = np.asarray(x, dtype=float)
    if x.ndim == 2:
        x = x.mean(axis=1)
    if len(x) < 2048:
        x = np.concatenate([x, np.zeros(2048 - len(x))])
    _, _, spectrum = signal.stft(x, fs=rate, nperseg=1024, noverlap=512, padded=True)
    power = np.abs(spectrum) ** 2
    freqs = np.linspace(0, rate / 2.0, power.shape[0])
    edges = np.geomspace(60.0, min(16000.0, rate / 2.0 - 1.0), bands + 1)
    rows = []
    for lo, hi in zip(edges[:-1], edges[1:]):
        chosen = (freqs >= lo) & (freqs < hi)
        rows.append(power[chosen].sum(axis=0) if chosen.any() else np.zeros(power.shape[1]))
    grid = np.array(rows)
    cuts = np.linspace(0, grid.shape[1], frames + 1).astype(int)
    cells = np.array([[grid[b, cuts[f]:max(cuts[f + 1], cuts[f] + 1)].mean() for f in range(frames)] for b in range(bands)])
    return 10.0 * np.log10(cells + 1e-10)


def shape_distance(a: np.ndarray, b: np.ndarray) -> float:
    """How far two shapes are apart, dB, where either of them has something to hear (within 40 dB of its loudest cell)."""
    floor = max(a.max(), b.max()) - 40.0
    heard = (a > floor) | (b > floor)
    if not heard.any():
        return 0.0
    return float(np.mean(np.abs(np.maximum(a, floor) - np.maximum(b, floor))[heard]))
