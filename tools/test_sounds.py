#!/usr/bin/env python3
"""Tests of the sound tools (stage 10): the loudness meter, the normalizer, the loops, and the checks of the catalog.

    python tools/test_sounds.py

CI runs them with the other checks of the generated files (gen_sounds.py --check reads the sound files themselves:
no gaps, every file at the loudness of its kind). Here the tools are tested against what is known in advance: the meter
against signals whose loudness the standard gives, the checks against files broken on purpose — and the music against
what the game promises: every state of a round has a picture of its own. The game's side (the events registered, the
mood a round sends, who speaks) is tested by the server GameTests (SoundGameTests) and the client test.
"""

from __future__ import annotations

import itertools
import json
import sys
import unittest
from pathlib import Path

import numpy as np
from scipy import signal

sys.path.insert(0, str(Path(__file__).resolve().parent))
import gen_sounds  # noqa: E402
import soundlib as sl  # noqa: E402
import voice_lines  # noqa: E402
from gen_sounds import SOUND_DIR, SOUNDS, file_problems, files_of, problems_of_catalog, problems_of_code  # noqa: E402
from polnoch_tools import ASSETS, RESOURCES  # noqa: E402

RATE = 48000
LAYERS = ("calm", "tension", "search", "chase", "hiding", "downed")


def tone(freq: float, seconds: float = 3.0, amplitude: float = 1.0, rate: int = RATE) -> np.ndarray:
    return amplitude * np.sin(2.0 * np.pi * freq * np.arange(int(seconds * rate)) / rate)


def onsets_per_second(x: np.ndarray, rate: int) -> float:
    """How many sharp starts a second a sound has: a clock or a drum has them, a held chord has none."""
    mono = x.mean(axis=1) if x.ndim == 2 else x
    hop = 512
    _, _, spectrum = signal.stft(mono, rate, nperseg=1024, noverlap=1024 - hop, boundary=None)
    level = 20.0 * np.log10(np.abs(spectrum) + 1e-5)
    level = np.maximum(level, level.max() - 60.0)
    rise = np.maximum(0.0, np.diff(level, axis=1)).mean(axis=0)
    peaks, _ = signal.find_peaks(rise, height=3.0, distance=int(0.06 * rate / hop))
    return len(peaks) / (len(mono) / rate)


def centroid(x: np.ndarray, rate: int) -> float:
    """Where the weight of a sound's spectrum lies, Hz: the brighter the sound, the higher."""
    mono = x.mean(axis=1) if x.ndim == 2 else x
    freqs, power = signal.welch(mono, rate, nperseg=4096)
    return float((freqs * power).sum() / power.sum())


class Meter(unittest.TestCase):
    """ITU-R BS.1770: a 997 Hz sine at full scale in one channel reads −3.01 LUFS."""

    def test_reference_tone(self) -> None:
        self.assertAlmostEqual(sl.loudness(tone(997.0), RATE), -3.01, delta=0.05)
        # The same at the rate the sounds are made at: the filters are made for any rate.
        self.assertAlmostEqual(sl.loudness(tone(997.0, rate=sl.SR), sl.SR), -3.01, delta=0.05)

    def test_follows_the_level(self) -> None:
        self.assertAlmostEqual(sl.loudness(tone(997.0, amplitude=0.1), RATE), -23.01, delta=0.05)

    def test_channels_add_up(self) -> None:
        both = np.stack([tone(997.0), tone(997.0)], axis=1)
        self.assertAlmostEqual(sl.loudness(both, RATE), 0.0, delta=0.05)

    def test_weighting(self) -> None:
        # The K-weighting: lows weigh less (the high-pass), highs a little more (the shelf of +4 dB).
        self.assertAlmostEqual(sl.loudness(tone(50.0), RATE), -7.6, delta=0.3)
        self.assertAlmostEqual(sl.loudness(tone(4000.0), RATE), 0.3, delta=0.3)
        self.assertLess(sl.loudness(tone(100.0), RATE), sl.loudness(tone(997.0), RATE) - 1.0)

    def test_silence_is_gated_out(self) -> None:
        # Two seconds of tone and eight of silence: ungated it would read 7 LU lower.
        padded = np.concatenate([tone(997.0, 2.0), np.zeros(RATE * 8)])
        self.assertGreater(sl.loudness(padded, RATE), -4.0)
        self.assertEqual(sl.loudness(np.zeros(RATE), RATE), -70.0)

    def test_momentary_of_a_short_sound(self) -> None:
        # A burst shorter than a block is measured in one block, padded with silence: quieter than the tone held.
        burst = tone(997.0, 0.1)
        self.assertLess(sl.momentary_max(burst, RATE), -3.01 - 5.0)
        self.assertAlmostEqual(sl.momentary_max(tone(997.0, 1.0), RATE), -3.01, delta=0.1)

    def test_true_peak_is_between_the_samples(self) -> None:
        # A quarter of the rate, sampled 45° off its peaks: every sample is at −3 dB, the wave itself reaches 0.
        n = np.arange(sl.SR)
        wave = np.sin(2.0 * np.pi * n / 4.0 + np.pi / 4.0)
        self.assertAlmostEqual(sl.to_db(float(np.abs(wave).max())), -3.01, delta=0.02)
        self.assertGreater(sl.true_peak(wave), -0.3)


class Normalizer(unittest.TestCase):
    def test_every_kind_lands_on_its_loudness(self) -> None:
        rng = np.random.default_rng(10)
        for kind, (target, _) in sl.LOUDNESS.items():
            sound = sl.fade(sl.pink(sl.samples(1.5), rng), 0.01, 0.05)
            made = sl.normalize(sound, kind)
            self.assertAlmostEqual(sl.measure(made, kind), target, delta=0.5, msg=kind)
            self.assertLessEqual(sl.true_peak(made), 0.0, kind)

    def test_a_peaky_sound_is_rounded_off_not_clipped(self) -> None:
        # A bang is all peak and little loudness: a gain alone would put it several decibels over full scale.
        rng = np.random.default_rng(11)
        bang = sl.lowpass(sl.white(sl.samples(0.5), rng), 3000.0) * sl.env_exp(sl.samples(0.5), 0.2)
        unit = bang / np.abs(bang).max()
        self.assertGreater(sl.true_peak(unit) + sl.LOUDNESS["loud"][0] - sl.measure(unit, "loud"), 3.0, "not a peaky sound")
        made = sl.normalize(bang, "loud")
        self.assertLessEqual(sl.true_peak(made), 0.0)
        self.assertAlmostEqual(sl.measure(made, "loud"), sl.LOUDNESS["loud"][0], delta=sl.TOLERANCE)
        # The shortest crack cannot be that loud at all: it stays under full scale and comes as near as it can.
        crack = sl.white(sl.samples(0.5), rng) * sl.env_exp(sl.samples(0.5), 0.03)
        made = sl.normalize(crack, "loud")
        self.assertLessEqual(sl.true_peak(made), 0.0)
        self.assertLessEqual(sl.measure(made, "loud"), sl.LOUDNESS["loud"][0] + 0.1)

    def test_loop_joins_without_a_step(self) -> None:
        rng = np.random.default_rng(12)
        n = sl.samples(3.0)
        chord = sl.sine(110.3, n) + 0.5 * sl.sine(331.7, n) + 0.1 * sl.pink(n, rng)
        looped = sl.loop(chord, 0.5)
        steps = np.abs(np.diff(looped))
        join = abs(float(looped[0] - looped[-1]))
        self.assertLess(join, 4.0 * float(np.percentile(steps, 99)), "the end runs into the beginning")
        self.assertLess(len(looped), len(chord))


class Checks(unittest.TestCase):
    """The checks of gen_sounds.py --check find what is broken on purpose."""

    @classmethod
    def setUpClass(cls) -> None:
        cls.manifest = gen_sounds.load_manifest()
        cls.door = next(sound for sound in SOUNDS if sound.name == "door.slam")
        cls.file = files_of(cls.door)[0]
        cls.data, cls.rate = sl.read_audio(SOUND_DIR / f"{cls.file}.ogg")
        cls.noted = cls.manifest["files"][cls.file]

    def test_a_good_file_passes(self) -> None:
        self.assertEqual(file_problems(self.data, self.rate, self.door.kind, self.noted, True), [])

    def test_a_wrong_loudness_is_found(self) -> None:
        found = file_problems(self.data * 0.4, self.rate, self.door.kind, self.noted, True)
        self.assertTrue(any("LUFS" in problem for problem in found), found)

    def test_a_clipped_file_is_found(self) -> None:
        found = file_problems(np.clip(self.data * 8.0, -1.2, 1.2), self.rate, self.door.kind, self.noted, True)
        self.assertTrue(any("clips" in problem for problem in found), found)

    def test_a_stereo_sound_of_the_world_is_found(self) -> None:
        found = file_problems(np.stack([self.data, self.data], axis=1) * 0.7, self.rate, self.door.kind, self.noted, True)
        self.assertTrue(any("mono" in problem for problem in found), found)

    def test_a_file_unknown_to_the_manifest_is_found(self) -> None:
        found = file_problems(self.data, self.rate, self.door.kind, None, True)
        self.assertTrue(any("manifest" in problem for problem in found), found)

    def test_a_sound_the_code_names_and_the_catalog_lacks_is_found(self) -> None:
        by_name = {sound.name: sound for sound in SOUNDS if sound.name != "door.slam"}
        self.assertTrue(any("door.slam" in problem for problem in problems_of_code(by_name)))


class Catalog(unittest.TestCase):
    """«В каталоге звуков нет пропусков»: what the game plays is there, in both languages."""

    @classmethod
    def setUpClass(cls) -> None:
        cls.sounds = json.loads((ASSETS / "sounds.json").read_text(encoding="utf-8"))
        cls.catalog = json.loads((RESOURCES / "polnoch" / "sounds" / "catalog.json").read_text(encoding="utf-8"))
        cls.langs = {language: json.loads((ASSETS / "lang" / f"{language}.json").read_text(encoding="utf-8")) for language in ("ru_ru", "en_us")}

    def test_the_catalog_has_no_problems(self) -> None:
        self.assertEqual(problems_of_catalog(), [])

    def test_every_event_has_its_files(self) -> None:
        for name, entry in self.sounds.items():
            self.assertTrue(entry["sounds"], name)
            for sound in entry["sounds"]:
                if sound.get("type") == "event":
                    self.assertTrue(sound["name"].startswith("minecraft:"), f"{name}: {sound['name']}")
                    continue
                namespace, _, path = sound["name"].partition(":")
                self.assertEqual(namespace, "polnoch", name)
                self.assertTrue((SOUND_DIR / f"{path}.ogg").is_file(), f"{name}: {path}.ogg")

    def test_the_game_and_the_resources_know_the_same_events(self) -> None:
        events = set(self.catalog["events"])
        for line, entry in self.catalog["lines"].items():
            events |= {f"voice.{line}.{variant + 1}" for variant in range(len(entry["ticks"]))}
        self.assertEqual(events, set(self.sounds))

    def test_every_sound_of_the_world_is_subtitled_in_both_languages(self) -> None:
        for name, entry in self.sounds.items():
            reach = self.catalog["events"].get(name, {}).get("reach", 0.0)
            if reach > 0:
                self.assertIn("subtitle", entry, name)
            if "subtitle" in entry:
                for language, lang in self.langs.items():
                    self.assertTrue(lang.get(entry["subtitle"], "").strip(), f"{name}: {entry['subtitle']} in {language}")

    def test_every_line_has_its_words_in_both_languages(self) -> None:
        self.assertEqual(voice_lines.problems(), [])
        for line, entry in self.catalog["lines"].items():
            self.assertIn(entry["speaker"], self.catalog["speakers"], line)
            for variant in range(len(entry["ticks"])):
                self.assertGreater(entry["ticks"][variant], 0, line)
                for language, lang in self.langs.items():
                    self.assertTrue(lang.get(f"voice.polnoch.{line}.{variant + 1}", "").strip(), f"{line} #{variant + 1} in {language}")
        for speaker in self.catalog["speakers"]:
            for language, lang in self.langs.items():
                self.assertTrue(lang.get(f"voice.polnoch.speaker.{speaker}", "").strip(), f"{speaker} in {language}")

    def test_the_voice_of_an_enemy_is_heard_no_farther_than_it_is_far(self) -> None:
        # A voice with a place carries a set distance; a voice with none carries everywhere.
        for speaker, entry in self.catalog["speakers"].items():
            self.assertEqual(entry["reach"] > 0, entry["positional"], speaker)


class States(unittest.TestCase):
    """«В каждой ситуации своя звуковая картина»: the layers of the music are told apart by what is measured in them."""

    @classmethod
    def setUpClass(cls) -> None:
        cls.audio = {layer: sl.read_audio(SOUND_DIR / "music" / f"{layer}_1.ogg") for layer in LAYERS}

    def test_only_the_search_and_the_chase_have_a_pulse(self) -> None:
        rates = {layer: onsets_per_second(*self.audio[layer]) for layer in LAYERS}
        for layer in ("calm", "tension", "hiding", "downed"):
            self.assertLess(rates[layer], 0.3, f"{layer} has a pulse: {rates}")
        # The search is a clock, the chase is drums: twice a second and more, the chase much the faster.
        self.assertGreater(rates["search"], 1.5, rates)
        self.assertGreater(rates["chase"], rates["search"] * 1.4, rates)

    def test_tension_is_brighter_than_calm_and_unconsciousness_is_the_darkest(self) -> None:
        weight = {layer: centroid(*self.audio[layer]) for layer in LAYERS}
        self.assertGreater(weight["tension"], weight["calm"] * 1.2, weight)
        self.assertEqual(min(weight, key=weight.get), "downed", weight)

    def test_no_two_layers_look_alike(self) -> None:
        shapes = {layer: sl.shape_of(*self.audio[layer]) for layer in LAYERS}
        for a, b in itertools.combinations(LAYERS, 2):
            self.assertGreater(sl.shape_distance(shapes[a], shapes[b]), 3.5, f"{a} and {b}")

    def test_layers_loop(self) -> None:
        for layer, (data, rate) in self.audio.items():
            mono = data.mean(axis=1)
            steps = np.abs(np.diff(mono))
            self.assertLess(abs(float(mono[0] - mono[-1])), max(0.02, 6.0 * float(np.percentile(steps, 99.5))), f"{layer} clicks where it loops")

    def test_floors_sound_different_underfoot(self) -> None:
        floors = ("plain", "carpet", "metal", "glass", "water", "shards")
        shapes = {floor: sl.shape_of(*sl.read_audio(SOUND_DIR / "step" / f"{floor}_1.ogg")) for floor in floors}
        for a, b in itertools.combinations(floors, 2):
            self.assertGreater(sl.shape_distance(shapes[a], shapes[b]), 6.0, f"{a} and {b}")


if __name__ == "__main__":
    unittest.main(verbosity=1)
