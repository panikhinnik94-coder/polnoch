#!/usr/bin/env python3
"""Validates the lang files.

    python tools/check_lang.py

Checks that ru_ru (main language) and en_us (full translation) are valid JSON with the same keys,
non-empty values and the same %s placeholders; that every translation key used in Java code exists;
and that every item has a name.
"""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from polnoch_tools import ASSETS, ROOT, annotate  # noqa: E402

LANG_DIR = ASSETS / "lang"
LANGUAGES = ("ru_ru", "en_us")
JAVA_DIRS = [ROOT / "src" / "main" / "java", ROOT / "src" / "client" / "java"]
KEY_IN_CODE = re.compile(r'Component\.translatable(?:WithFallback)?\(\s*"([^"]+)"')
PLACEHOLDER = re.compile(r"%(?:(\d+)\$)?s")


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

        used: dict[str, str] = {}
        for directory in JAVA_DIRS:
            for java in sorted(directory.rglob("*.java")):
                for key in KEY_IN_CODE.findall(java.read_text(encoding="utf-8")):
                    used.setdefault(key, str(java.relative_to(ROOT)))
        for key, source in sorted(used.items()):
            for language in LANGUAGES:
                if key not in langs[language]:
                    problems.append((source, f"translation key {key} is missing in {language}"))

        for item_model in sorted((ASSETS / "items").glob("*.json")):
            key = f"item.polnoch.{item_model.stem}"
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
