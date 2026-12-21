#!/usr/bin/env python3
"""Tests of the sound tools (stage 10): the loudness meter, the normalizer, the loops, and the checks of the catalog.

    python tools/test_sounds.py

CI runs them with the other checks of the generated files (gen_sounds.py --check reads the sound files themselves:
no gaps, every file at the loudness of its kind, every sound made of recordings). Here the tools are tested against
what is known in advance: the meter against signals whose loudness the standard gives, the checks against files broken
on purpose — and the sound against what the game and the owner's playtests ask of it: every state of a round has a
picture of its own; nobody speaks (0.4.4: the synthesized speech is cut for good); every recording is in the public
domain and credited. The game's side (the events registered, the mood a round sends, whose line it is) is tested by
the server GameTests (SoundGameTests) and the client test.
"""

from __future__ import annotations

import dataclasses
import itertools
import json
import re
import sys
import unittest
from pathlib import Path

import numpy as np
from scipy import signal

sys.path.insert(0, str(Path(__file__).resolve().parent))
import gen_sounds  # noqa: E402
import import_sound_sources  # noqa: E402
import soundlib as sl  # noqa: E402
import voice_lines  # noqa: E402
from gen_sounds import SOUND_DIR, SOUNDS, file_problems, files_of, problems_of_catalog, problems_of_code  # noqa: E402
from polnoch_tools import ASSETS, RESOURCES, ROOT  # noqa: E402

RATE = 48000
LAYERS = ("calm", "tension", "search", "chase", "hiding", "downed")


def tone(freq: float, seconds: float = 3.0, amplitude: float = 1.0, rate: int = RATE) -> np.ndarray:
    return amplitude * np.sin(2.0 * np.pi * freq * np.arange(int(seconds * rate)) / rate)


def attacks(x: np.ndarray, rate: int) -> tuple[np.ndarray, float]:
    """
    How sharply a sound starts anew, moment by moment (frames a second): the rise of its spectrum between 40 Hz and
    4 kHz, over what was rising in the half-second around it. A struck string, a drum has it; a held chord does not.
    """
    mono = x.mean(axis=1) if x.ndim == 2 else x
    hop = 512
    freqs, _, spectrum = signal.stft(mono, rate, nperseg=2048, noverlap=2048 - hop, boundary=None)
    band = (freqs >= 40.0) & (freqs <= 4000.0)
    level = 20.0 * np.log10(np.abs(spectrum[band]) + 1e-6)
    level = np.maximum(level, level.max() - 50.0)
    rise = np.maximum(0.0, np.diff(level, axis=1)).mean(axis=0)
    fps = rate / hop
    width = int(0.5 * fps)
    return np.maximum(0.0, rise - np.convolve(rise, np.ones(width) / width, mode="same")), fps


def strike(x: np.ndarray, rate: int) -> float:
    """How hard the sharpest starts of a sound are (the 99.5th percentile of its attacks)."""
    return float(np.percentile(attacks(x, rate)[0], 99.5))


def beat(x: np.ndarray, rate: int) -> float:
    """How regular the starts of a sound are, 0–1: the autocorrelation of its attacks at the best lag of 0.25–1.5 s."""
    envelope, fps = attacks(x, rate)
    centred = envelope - envelope.mean()
    correlation = np.correlate(centred, centred, "full")[len(centred) - 1:]
    correlation /= correlation[0] + 1e-12
    return float(correlation[int(0.25 * fps):int(1.5 * fps)].max())


def centroid(x: np.ndarray, rate: int) -> float:
    """Where the weight of a sound's spectrum lies, Hz: the brighter the sound, the higher."""
    mono = x.mean(axis=1) if x.ndim == 2 else x
    freqs, power = signal.welch(mono, rate, nperseg=4096)
    return float((freqs * power).sum() / power.sum())


def high_share(x: np.ndarray, rate: int, edge: float = 1000.0) -> float:
    """How much of a sound's power is above `edge` Hz: a sound heard through water or a wall has almost none."""
    mono = x.mean(axis=1) if x.ndim == 2 else x
    freqs, power = signal.welch(mono, rate, nperseg=4096)
    return float(power[freqs > edge].sum() / power.sum())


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
                # The owner's playtest of 0.4.3: «звуки не майнкрафтовского мира» — no event plays a sound of the game.
                self.assertNotEqual(sound.get("type"), "event", f"{name} plays a sound of the game: {sound['name']}")
                namespace, _, path = sound["name"].partition(":")
                self.assertEqual(namespace, "polnoch", name)
                self.assertTrue((SOUND_DIR / f"{path}.ogg").is_file(), f"{name}: {path}.ogg")

    def test_the_game_and_the_resources_know_the_same_events(self) -> None:
        events = set(self.catalog["events"])
        for line, entry in self.catalog["lines"].items():
            if entry["words"]:
                # A line of text plays its speaker's carrier, an event of the catalog.
                self.assertIn(entry["sound"], self.catalog["events"], line)
                continue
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

    def test_only_the_search_and_the_chase_strike(self) -> None:
        # The search strikes a bass string now and then, the chase drums and bows: the others hold, tremble, rumble.
        strikes = {layer: strike(*self.audio[layer]) for layer in LAYERS}
        for layer in ("calm", "tension", "hiding", "downed"):
            self.assertLess(strikes[layer], 0.9, f"{layer} strikes: {strikes}")
        for layer in ("search", "chase"):
            self.assertGreater(strikes[layer], 1.2, f"{layer} does not strike: {strikes}")

    def test_only_the_chase_keeps_a_beat(self) -> None:
        # A regular pulse is the chase's alone — and the heartbeat's, the game's own sign that an enemy is near: no other
        # layer may sound like it. The search strikes when it is not expected.
        beats = {layer: beat(*self.audio[layer]) for layer in LAYERS}
        self.assertGreater(beats["chase"], 0.3, beats)
        for layer in ("calm", "tension", "search", "hiding", "downed"):
            self.assertLess(beats[layer], 0.15, f"{layer} keeps a beat: {beats}")

    def test_tension_is_brighter_than_calm_and_unconsciousness_is_the_most_muffled(self) -> None:
        weight = {layer: centroid(*self.audio[layer]) for layer in LAYERS}
        self.assertGreater(weight["tension"], weight["calm"] * 1.2, weight)
        highs = {layer: high_share(*self.audio[layer]) for layer in LAYERS}
        self.assertEqual(min(highs, key=highs.get), "downed", highs)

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


class NoSpeech(unittest.TestCase):
    """
    «Озвучку диктора и мобов вырежи и не добавляй» (the owner's playtest of 0.4.3): a line with words is text, marked by
    a short sound of its speaker; an enemy makes sounds without words; no speech synthesizer is left in the tools. The
    lead of a trial speaks his lines of the script as text with subtitles (the card of a trial): Доктор Шелест in the
    hospital (stage 15), Кочегар in the foundry (stage 16), Библиотекарша in the archive (stage 17).
    """

    LEADS = ("shelest", "stoker", "librarian")

    @classmethod
    def setUpClass(cls) -> None:
        cls.catalog = json.loads((RESOURCES / "polnoch" / "sounds" / "catalog.json").read_text(encoding="utf-8"))
        cls.sounds = json.loads((ASSETS / "sounds.json").read_text(encoding="utf-8"))

    def test_a_line_with_words_has_no_sound_of_its_own(self) -> None:
        lines_of_text = [line for line in voice_lines.all_lines() if line.words]
        self.assertGreater(len(lines_of_text), 40, "the script of the trials is text")
        for line in lines_of_text:
            carrier = voice_lines.SPEAKERS[line.speaker].carrier
            self.assertEqual(self.catalog["lines"][line.id].get("sound"), carrier, line.id)
            self.assertNotIn(f"voice.{line.id}.1", self.sounds, line.id)
            self.assertFalse((SOUND_DIR / f"{voice_lines.file_of(line, 0)}.ogg").exists(), line.id)
            # The carrier is short: it marks the line, it does not read it out.
            self.assertLess(self.catalog["events"][carrier]["ticks"], 40, carrier)
            self.assertGreater(self.catalog["lines"][line.id]["ticks"][0], self.catalog["events"][carrier]["ticks"], line.id)

    def test_the_enemies_have_no_words(self) -> None:
        for line in voice_lines.all_lines():
            if voice_lines.SPEAKERS[line.speaker].positional and line.speaker not in self.LEADS:
                self.assertFalse(line.words, f"{line.id}: an enemy says something in words")

    def test_a_line_of_text_stays_as_long_as_it_takes_to_read(self) -> None:
        short = voice_lines.text_ticks(voice_lines.Line("x.short", "announcer", (("Тише", "Hush"),)), 0)
        long = voice_lines.text_ticks(voice_lines.Line("x.long", "announcer", (("Слово " * 60, "Word " * 60),)), 0)
        self.assertEqual(short, voice_lines.READ_MIN * 20)
        self.assertEqual(long, voice_lines.READ_MAX * 20)
        some = voice_lines.Line("x.some", "announcer", (("Три предохранителя. Щитовая — у ворот", "Three fuses. The switchboard is by the gate"),))
        self.assertTrue(voice_lines.READ_MIN * 20 < voice_lines.text_ticks(some, 0) < voice_lines.READ_MAX * 20)

    def test_no_speech_synthesizer_is_left(self) -> None:
        tools = Path(__file__).resolve().parent
        self.assertFalse((tools / "requirements-voice.txt").exists(), "the speech synthesizer's requirements")
        for path in tools.glob("*.py"):
            if path.name == Path(__file__).name:
                continue
            self.assertIsNone(re.search(r"espeak|pyttsx|\bgTTS\b|text.to.speech", path.read_text(encoding="utf-8"), re.IGNORECASE), path.name)

    def test_every_sound_is_made_of_recordings(self) -> None:
        # gen_sounds.py --check sees to it for every file; here one file of each group, and a synthesized one is caught.
        firsts = {}
        for file, (name, kind, make) in gen_sounds.all_files().items():
            firsts.setdefault(file.split("/")[0] + "/" + file.split("/")[1] if file.startswith("voice/") else file.split("/")[0], (file, make))
        for group, (file, make) in firsts.items():
            sl.USED.clear()
            make()
            self.assertTrue(sl.USED, f"{file} is not made of any recording")
        sl.USED.clear()
        sl.normalize(sl.sine(440.0, sl.samples(0.5)), "mid")
        self.assertFalse(sl.USED, "a sine is not a recording")


class Recordings(unittest.TestCase):
    """The recordings the sounds are made of: what their index says, in the public domain, credited."""

    def test_the_folder_is_what_its_index_says(self) -> None:
        self.assertEqual(import_sound_sources.problems(), [])

    def test_only_the_public_domain_is_taken(self) -> None:
        pack = next(iter(import_sound_sources.PACKS))
        original = import_sound_sources.PACKS[pack]
        try:
            import_sound_sources.PACKS[pack] = dataclasses.replace(original, licence="CC-BY-NC-4.0")
            found = import_sound_sources.problems()
        finally:
            import_sound_sources.PACKS[pack] = original
        self.assertTrue(any("CC-BY-NC-4.0" in problem and pack in problem for problem in found), found)

    def test_every_pack_is_credited(self) -> None:
        credits = (ROOT / "docs" / "CREDITS.md").read_text(encoding="utf-8")
        index = json.loads(import_sound_sources.INDEX.read_text(encoding="utf-8"))
        for name, pack in index["packs"].items():
            self.assertIn(pack["title"], credits, f"pack {name}")
            self.assertIn(pack["repository"], credits, f"pack {name}")
        for name, entry in index["sources"].items():
            if "original" in entry:
                self.assertIn(entry["original"]["url"], credits, f"{name}: the Freesound original")


if __name__ == "__main__":
    unittest.main(verbosity=1)
