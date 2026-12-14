#!/usr/bin/env python3
"""Validates the lang files.

    python tools/check_lang.py

Checks that ru_ru (main language) and en_us (full translation) are valid JSON with the same keys,
non-empty values and the same %s placeholders, and that every key the mod uses exists:

- keys in Java code: Component.translatable("..."), and any other string literal that looks like one of
  our keys ("trial.polnoch.color.red"); literals ending with "." are prefixes for keys built at run time;
- keys built at run time from enums (RoundState, PlayerRole, RoundOutcome, HealthStage, PingKind, NoiseKind,
  HidingKind, Exposure.Motion, EnemyState, EnemyActivity, BehaviorNode.Type, LightField.Kind, ConsumableDefinition.Effect,
  TrapKind), listed in
  DYNAMIC below;
- keys in trial JSON (data/*/polnoch/trial/*.json): "name", "title", "text", "subtitle", "briefing";
- keys in enemy and difficulty JSON (data/*/polnoch/enemy|difficulty/*.json): "name";
- keys in habit and module JSON (data/*/polnoch/habit|module/*.json): "name", "description";
- the name of every room of every map (the map packages polnoch/maps/*/map.json): a zone "room_<name>" of the map <namespace>:<path> is
  shown in the team panel as map.<namespace>.<path>.room.<name>; the "name" of every camera of a map (stage 7);
- keys built from string literals (LITERALS below: what the map validator finds, what the marker takes away) and the
  portal kinds of the map editor's overlay;
- the name of every item (item.polnoch.<id>, or block.polnoch.<id> for the item of a block);
- stage 8: the name of every entity type (entity.polnoch.<id>, PolnochEntities) and the subtitle of every sound event
  (assets/polnoch/sounds.json);
- stage 10: the name of every speaker and the words of every variant of every voice line (the sound catalog,
  polnoch/sounds/catalog.json).
"""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from polnoch_tools import ASSETS, RESOURCES, ROOT, annotate  # noqa: E402

LANG_DIR = ASSETS / "lang"
LANGUAGES = ("ru_ru", "en_us")
JAVA_DIRS = [ROOT / "src" / "main" / "java", ROOT / "src" / "client" / "java"]
KEY_IN_CODE = re.compile(r'Component\.translatable(?:WithFallback)?\(\s*"([^"]+)"')
KEY_LITERAL = re.compile(r'"((?:item|block|entity|commands|hud|screen|message|trial|key)\.polnoch\.[a-z0-9_.]+)"')
PLACEHOLDER = re.compile(r"%(?:(\d+)\$)?s")
TRIAL_KEY_FIELDS = ("name", "title", "text", "subtitle")

# Keys built at run time: (Java file, enum name, key patterns with {id} = the lowercase constant, skipped constants).
DYNAMIC = [
    ("src/main/java/dev/polnoch/trial/RoundState.java", "RoundState", ["trial.polnoch.state.{id}"], set()),
    ("src/main/java/dev/polnoch/player/PlayerRole.java", "PlayerRole", ["trial.polnoch.role.{id}"], set()),
    ("src/main/java/dev/polnoch/trial/RoundOutcome.java", "RoundOutcome", ["trial.polnoch.outcome.{id}"], set()),
    ("src/main/java/dev/polnoch/trial/RoundOutcome.java", "RoundOutcome",
     ["trial.polnoch.finale.{id}.title", "trial.polnoch.finale.{id}.subtitle"], {"none"}),
    # Round.stageChanged: the action bar when a hit makes the stage worse (unconscious has its own chat message).
    ("src/main/java/dev/polnoch/body/HealthStage.java", "HealthStage", ["message.polnoch.trial.hurt.{id}"], {"intact", "downed"}),
    ("src/main/java/dev/polnoch/ping/PingKind.java", "PingKind", ["hud.polnoch.ping.{id}"], set()),
    # Stage 3: the debug overlay names noises, hiding spots and how a player moves; the HUD names the hiding spot.
    ("src/main/java/dev/polnoch/stealth/NoiseKind.java", "NoiseKind", ["hud.polnoch.noise.{id}"], set()),
    ("src/main/java/dev/polnoch/stealth/HidingKind.java", "HidingKind", ["hud.polnoch.hiding.{id}"], set()),
    ("src/main/java/dev/polnoch/stealth/Exposure.java", "Motion", ["hud.polnoch.stealth.motion.{id}"], set()),
    # Stage 4: the AI debug overlay and /polnoch enemy list name the state and the activity of an enemy.
    ("src/main/java/dev/polnoch/enemy/EnemyState.java", "EnemyState", ["hud.polnoch.enemy.state.{id}"], set()),
    ("src/main/java/dev/polnoch/enemy/EnemyActivity.java", "EnemyActivity", ["hud.polnoch.enemy.activity.{id}"], set()),
    # Stage 22: /polnoch light list names the kind of a light source.
    ("src/main/java/dev/polnoch/stealth/LightField.java", "Kind", ["commands.polnoch.light.kind.{id}"], set()),
    # Stage 22: the AI debug overlay names the leaf of the behavior tree that runs (composites never do).
    ("src/main/java/dev/polnoch/enemy/BehaviorNode.java", "Type", ["hud.polnoch.enemy.node.{id}"],
     {"selector", "sequence", "cooldown", "chance", "invert", "lit", "hunting", "target_wounded", "player_near"}),
    # Stage 7: a trap's name, what the use key does to it and the line when it is done (Traps builds them from the kind).
    ("src/main/java/dev/polnoch/trap/TrapKind.java", "TrapKind",
     ["hud.polnoch.trap.{id}", "hud.polnoch.hint.trap.{id}", "hud.polnoch.action.trap.{id}", "message.polnoch.trap.{id}.disarmed"], set()),
    # Stage 5: what applying a consumable shows (the ring's label, the action bar when it is done).
    ("src/main/java/dev/polnoch/gear/ConsumableDefinition.java", "Effect",
     ["hud.polnoch.applying.{id}", "message.polnoch.gear.applied.{id}"], {"throw", "stun", "lockpick"}),
    # Stage 12: the map editor names the marker's tool (/polnoch map tool, the editor's panel).
    ("src/main/java/dev/polnoch/editor/EditSession.java", "Tool", ["commands.polnoch.map.tool.{id}"], set()),
    # Stage 10: the overlay of the sound names the mood of the round, the last accent and the layers of the music.
    ("src/main/java/dev/polnoch/sound/Mood.java", "Mood", ["hud.polnoch.sound.mood.{id}"], set()),
    ("src/main/java/dev/polnoch/sound/SoundCue.java", "SoundCue", ["hud.polnoch.sound.cue.{id}"], set()),
    ("src/client/java/dev/polnoch/client/sound/MusicDirector.java", "Layer", ["hud.polnoch.sound.layer.{id}"], set()),
    # Stage 11: the panel «СОСТОЯНИЕ» names the stage of the wounds (StatusHud).
    ("src/main/java/dev/polnoch/body/HealthStage.java", "HealthStage", ["hud.polnoch.status.health.{id}"], set()),
]

# Keys built at run time from string literals of a Java file: (file, regex whose group 1 is the id, key pattern).
LITERALS = [
    # Stage 12: what the map validator finds (new Problem("<kind>", ...)) and what the marker takes away.
    ("src/main/java/dev/polnoch/editor/MapValidator.java", r'new Problem\(\s*"([a-z_]+)"', "commands.polnoch.map.problem.{id}"),
    ("src/main/java/dev/polnoch/editor/MapMarkup.java", r'new Removed\(\s*"([a-z_]+)"', "commands.polnoch.map.kind.{id}"),
]

# Keys the game builds from our ids (key mapping categories).
FIXED = {
    "key.category.polnoch.polnoch": "src/client/java/dev/polnoch/client/ping/ClientPings.java (KeyMapping.Category)",
}
# Stage 10: the reverberation of a room (the map packages' reverb_zones, client.sound.Efx.Reverb), the state of the
# acoustics' effects (Efx.status, ClientAcoustics.effects) and of the microphone (MicInput.status), as the overlay and
# the settings screen name them.
for _reverb in ("small", "room", "large", "hall", "corridor", "stairwell"):
    FIXED[f"hud.polnoch.sound.reverb.{_reverb}"] = "src/client/java/dev/polnoch/client/sound/Efx.java (Reverb)"
for _status in ("ready", "idle", "no_efx", "failed", "off", "other_mod"):
    FIXED[f"hud.polnoch.sound.effects.{_status}"] = "src/client/java/dev/polnoch/client/sound/ClientAcoustics.java (effects)"
    FIXED[f"screen.polnoch.sound.acoustics.{_status}"] = "src/client/java/dev/polnoch/client/sound/SoundSettingsScreen.java (acoustics)"
for _status in ("off", "idle", "listening", "unavailable", "test"):
    FIXED[f"hud.polnoch.sound.mic.{_status}"] = "src/client/java/dev/polnoch/client/sound/MicInput.java (status)"
    FIXED[f"screen.polnoch.sound.microphone.{_status}"] = "src/client/java/dev/polnoch/client/sound/SoundSettingsScreen.java (microphone)"
# The editor's overlay names the kind of a portal of the room graph (tools/maplib.py room_graph: door, stairs, open, alcove).
for _kind in ("door", "stairs", "open", "alcove"):
    FIXED[f"hud.polnoch.editor.portal.{_kind}"] = "src/client/java/dev/polnoch/client/hud/MapEditorHud.java (portal kinds)"
# The level buttons of the loadout screen (LoadoutScreen builds "screen.polnoch.loadout.level.<n>" for n 0..3).
for _level in range(4):
    FIXED[f"screen.polnoch.loadout.level.{_level}"] = "src/client/java/dev/polnoch/client/gear/LoadoutScreen.java (levels 0-3)"
# Stage 11: the compass names eight directions (CompassHud.POINTS), the panel «ЗАМЕТНОСТЬ» three kinds of light
# (StealthHud), the hints have a card each (Hints.HINTS), the lobby explains the three difficulties, the loadout screen
# describes every consumable of the store and every upgrade of the Bible's modules.
for _point in ("n", "ne", "e", "se", "s", "sw", "w", "nw"):
    FIXED[f"hud.polnoch.compass.{_point}"] = "src/client/java/dev/polnoch/client/hud/CompassHud.java (POINTS)"
for _light in ("dark", "dim", "lit"):
    FIXED[f"hud.polnoch.visibility.light.{_light}"] = "src/client/java/dev/polnoch/client/hud/StealthHud.java (light)"
_hints = (ROOT / "src/client/java/dev/polnoch/client/ui/Hints.java").read_text(encoding="utf-8")
for _hint in re.findall(r'new Hint\("([a-z_]+)"', _hints):
    FIXED[f"hud.polnoch.hint_card.{_hint}"] = "src/client/java/dev/polnoch/client/ui/Hints.java (HINTS)"
for _difficulty in sorted(path.stem for path in (RESOURCES / "data" / "polnoch" / "polnoch" / "difficulty").glob("*.json")):
    FIXED[f"screen.polnoch.lobby.difficulty_note.{_difficulty}"] = "src/client/java/dev/polnoch/client/lobby/LobbyScreen.java (difficulty notes)"
for _consumable in sorted((RESOURCES / "data" / "polnoch" / "polnoch" / "consumable").glob("*.json")):
    if json.loads(_consumable.read_text(encoding="utf-8")).get("loadout", True):
        FIXED[f"screen.polnoch.loadout.item.{_consumable.stem}"] = "src/client/java/dev/polnoch/client/gear/LoadoutScreen.java (the store)"
for _module in sorted((RESOURCES / "data" / "polnoch" / "polnoch" / "module").glob("*.json")):
    for _upgrade in range(1, 4):
        FIXED[f"module.polnoch.{_module.stem}.upgrade.{_upgrade}"] = "src/client/java/dev/polnoch/client/gear/LoadoutScreen.java (upgrades)"
# Getting into a hiding spot a block offers (Senses.enter builds "hud.polnoch.hint.hide.<kind>" and
# "hud.polnoch.action.hide.<kind>" for the kinds of the hiding blocks).
for _kind in ("locker", "crate", "under_bed"):
    for _key in (f"hud.polnoch.hint.hide.{_kind}", f"hud.polnoch.action.hide.{_kind}"):
        FIXED[_key] = "src/main/java/dev/polnoch/stealth/Senses.java (HidingBlock kinds)"


def load(language: str) -> dict[str, str]:
    path = LANG_DIR / f"{language}.json"
    pairs = json.loads(path.read_text(encoding="utf-8"), object_pairs_hook=list)
    seen: dict[str, str] = {}
    for key, value in pairs:
        if key in seen:
            raise ValueError(f"duplicate key {key}")
        seen[key] = value
    return seen


def placeholders(text: str) -> list[str]:
    found = []
    for index, match in enumerate(PLACEHOLDER.finditer(text), start=1):
        found.append(match.group(1) or str(index))
    return sorted(found)


def enum_constants(source: Path, name: str) -> list[str]:
    """Constants of `enum name` in a Java file (the identifiers before the first ';' of its body)."""
    text = source.read_text(encoding="utf-8")
    match = re.search(r"\benum\s+" + re.escape(name) + r"\b[^{]*\{(.*?);", text, re.S)
    if not match:
        raise ValueError(f"enum {name} not found in {source}")
    body = re.sub(r"/\*.*?\*/|//[^\n]*", "", match.group(1), flags=re.S)
    body = re.sub(r"\([^)]*\)", "", body)  # constructor arguments
    return [part.strip() for part in body.split(",") if part.strip()]


def keys_in_code() -> dict[str, str]:
    used: dict[str, str] = {}
    for directory in JAVA_DIRS:
        for java in sorted(directory.rglob("*.java")):
            text = java.read_text(encoding="utf-8")
            source = str(java.relative_to(ROOT))
            for key in KEY_IN_CODE.findall(text) + KEY_LITERAL.findall(text):
                if not key.endswith("."):
                    used.setdefault(key, source)
    return used


def keys_in_trials() -> dict[str, str]:
    used: dict[str, str] = {}

    def walk(node: object, source: str) -> None:
        if isinstance(node, dict):
            for field, value in node.items():
                if field in TRIAL_KEY_FIELDS and isinstance(value, str):
                    used.setdefault(value, source)
                elif field == "briefing" and isinstance(value, list):
                    for line in value:
                        if isinstance(line, str):
                            used.setdefault(line, source)
                else:
                    walk(value, source)
        elif isinstance(node, list):
            for value in node:
                walk(value, source)

    for trial in sorted((RESOURCES / "data").glob("*/polnoch/trial/**/*.json")):
        source = str(trial.relative_to(ROOT))
        walk(json.loads(trial.read_text(encoding="utf-8")), source)
    for enemy in sorted((RESOURCES / "data").glob("*/polnoch/enemy/**/*.json")):
        name = json.loads(enemy.read_text(encoding="utf-8")).get("name")
        if isinstance(name, str):
            used.setdefault(name, str(enemy.relative_to(ROOT)))
    for difficulty in sorted((RESOURCES / "data").glob("*/polnoch/difficulty/**/*.json")):
        name = json.loads(difficulty.read_text(encoding="utf-8")).get("name")
        if isinstance(name, str):
            used.setdefault(name, str(difficulty.relative_to(ROOT)))
    for kind in ("habit", "module"):
        for content in sorted((RESOURCES / "data").glob(f"*/polnoch/{kind}/**/*.json")):
            data = json.loads(content.read_text(encoding="utf-8"))
            for field in ("name", "description"):
                if isinstance(data.get(field), str):
                    used.setdefault(data[field], str(content.relative_to(ROOT)))
    return used


def keys_in_maps() -> dict[str, str]:
    """Room names: MapTemplate.roomKey builds them from the zones "room_<name>" of a map."""
    used: dict[str, str] = {}
    for map_file in sorted((RESOURCES / "polnoch" / "maps").glob("*/map.json")):
        source = str(map_file.relative_to(ROOT))
        data = json.loads(map_file.read_text(encoding="utf-8"))
        namespace, _, path = str(data.get("id", "")).partition(":")
        for zone in data.get("zones", {}):
            if zone.startswith("room_"):
                used.setdefault(f"map.{namespace}.{path}.room.{zone[len('room_'):]}", source)
        # Stage 7: the operators see the name of the camera they watch.
        for camera in data.get("cameras", []):
            if isinstance(camera, dict) and isinstance(camera.get("name"), str) and camera["name"]:
                used.setdefault(camera["name"], source)
    return used


ENTITY_TYPE = re.compile(r'register\(\s*"([a-z0-9_]+)",\s*EntityType\.Builder')
ENTITIES = "src/main/java/dev/polnoch/registry/PolnochEntities.java"


def keys_of_entities_and_sounds(problems: list[tuple[str, str]]) -> dict[str, str]:
    """Stage 8: the name of every entity type of the mod and the subtitle of every sound event."""
    used: dict[str, str] = {}
    names = ENTITY_TYPE.findall((ROOT / ENTITIES).read_text(encoding="utf-8"))
    if not names:
        problems.append((ENTITIES, "no entity types found"))
    for name in names:
        used.setdefault(f"entity.polnoch.{name}", ENTITIES)
    sounds = ASSETS / "sounds.json"
    if sounds.exists():
        source = str(sounds.relative_to(ROOT))
        for name, entry in json.loads(sounds.read_text(encoding="utf-8")).items():
            if isinstance(entry, dict) and isinstance(entry.get("subtitle"), str):
                used.setdefault(entry["subtitle"], f"{source} ({name})")
    return used


def keys_of_voices() -> dict[str, str]:
    """Stage 10: who speaks and what every variant of every voice line says (the sound catalog, tools/gen_sounds.py)."""
    used: dict[str, str] = {}
    catalog = RESOURCES / "polnoch" / "sounds" / "catalog.json"
    source = str(catalog.relative_to(ROOT))
    data = json.loads(catalog.read_text(encoding="utf-8"))
    for speaker in data["speakers"]:
        used.setdefault(f"voice.polnoch.speaker.{speaker}", f"{source} (speakers)")
    for line, entry in data["lines"].items():
        for variant in range(len(entry["ticks"])):
            used.setdefault(f"voice.polnoch.{line}.{variant + 1}", f"{source} ({line})")
    return used


def dynamic_keys(problems: list[tuple[str, str]]) -> dict[str, str]:
    used: dict[str, str] = {}
    for file, enum, patterns, skipped in DYNAMIC:
        try:
            constants = enum_constants(ROOT / file, enum)
        except (OSError, ValueError) as error:
            problems.append((file, f"cannot read the constants of {enum}: {error}"))
            continue
        for constant in constants:
            identifier = constant.lower()
            if identifier in skipped:
                continue
            for pattern in patterns:
                used.setdefault(pattern.format(id=identifier), f"{file} ({enum}.{constant})")
    return used


def literal_keys(problems: list[tuple[str, str]]) -> dict[str, str]:
    used: dict[str, str] = {}
    for file, pattern, key in LITERALS:
        try:
            text = (ROOT / file).read_text(encoding="utf-8")
        except OSError as error:
            problems.append((file, f"cannot read: {error}"))
            continue
        found = sorted(set(re.findall(pattern, text)))
        if not found:
            problems.append((file, f"no ids found by {pattern}"))
        for identifier in found:
            used.setdefault(key.format(id=identifier), file)
    return used


def main() -> int:
    problems: list[tuple[str, str]] = []
    langs: dict[str, dict[str, str]] = {}

    for language in LANGUAGES:
        file = f"src/main/resources/assets/polnoch/lang/{language}.json"
        try:
            langs[language] = load(language)
        except (OSError, ValueError) as error:
            problems.append((file, f"cannot read: {error}"))
            continue
        for key, value in langs[language].items():
            if not isinstance(value, str) or not value.strip():
                problems.append((file, f"empty value for {key}"))

    if len(langs) == len(LANGUAGES):
        main_lang, *others = LANGUAGES
        for other in others:
            missing = sorted(set(langs[main_lang]) - set(langs[other]))
            extra = sorted(set(langs[other]) - set(langs[main_lang]))
            for key in missing:
                problems.append((f"lang/{other}.json", f"missing key {key} (present in {main_lang})"))
            for key in extra:
                problems.append((f"lang/{other}.json", f"key {key} is not in {main_lang}"))
            for key in sorted(set(langs[main_lang]) & set(langs[other])):
                if placeholders(langs[main_lang][key]) != placeholders(langs[other][key]):
                    problems.append((f"lang/{other}.json", f"placeholders of {key} differ from {main_lang}"))

        used = keys_in_code()
        for key, source in keys_in_trials().items():
            used.setdefault(key, source)
        for key, source in keys_in_maps().items():
            used.setdefault(key, source)
        for key, source in dynamic_keys(problems).items():
            used.setdefault(key, source)
        for key, source in literal_keys(problems).items():
            used.setdefault(key, source)
        for key, source in keys_of_entities_and_sounds(problems).items():
            used.setdefault(key, source)
        for key, source in keys_of_voices().items():
            used.setdefault(key, source)
        for key, source in FIXED.items():
            used.setdefault(key, source)
        for key, source in sorted(used.items()):
            for language in LANGUAGES:
                if key not in langs[language]:
                    problems.append((source, f"translation key {key} is missing in {language}"))

        for item_model in sorted((ASSETS / "items").glob("*.json")):
            # The item of a block is named after the block.
            is_block = (ASSETS / "blockstates" / item_model.name).exists()
            key = f"{'block' if is_block else 'item'}.polnoch.{item_model.stem}"
            for language in LANGUAGES:
                if key not in langs[language]:
                    problems.append((f"lang/{language}.json", f"item {item_model.stem} has no name ({key})"))

    for file, message in problems:
        annotate("error", message, file)
    if problems:
        print(f"{len(problems)} lang problem(s)")
        return 1
    print(f"lang files OK: {len(langs[LANGUAGES[0]])} keys in {', '.join(LANGUAGES)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
