"""Shared helpers for the Python tools in tools/ (paths, gradle.properties, GitHub annotations)."""

from __future__ import annotations

import os
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RESOURCES = ROOT / "src" / "main" / "resources"
ASSETS = RESOURCES / "assets" / "polnoch"
BUILD = ROOT / "build"


def gradle_properties(path: Path = ROOT / "gradle.properties") -> dict[str, str]:
    """Reads key=value pairs of gradle.properties (comments and blank lines skipped)."""
    props: dict[str, str] = {}
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith(("#", "!")) or "=" not in line:
            continue
        key, value = line.split("=", 1)
        props[key.strip()] = value.strip()
    return props


def in_github_actions() -> bool:
    return os.environ.get("GITHUB_ACTIONS") == "true"


def annotate(level: str, message: str, file: str | None = None) -> None:
    """Prints a GitHub Actions annotation (shown on the run page); plain text elsewhere."""
    if in_github_actions():
        location = f" file={file}" if file else ""
        safe = message.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
        print(f"::{level}{location}::{safe}")
    else:
        prefix = f"{file}: " if file else ""
        print(f"{level.upper()}: {prefix}{message}")
