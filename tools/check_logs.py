#!/usr/bin/env python3
"""Fails when a game log has errors or exceptions.

    python tools/check_logs.py [--require REGEX]... [--crash-dir DIR]... LOG...

A line counts as a problem when it is logged at ERROR or FATAL level, or when it belongs to an
exception (a "...Exception:"/"Caused by:" line or a stack trace frame "\tat ..."), or when the game
warns that it rejected or could not load a resource of the mod (v0.5.1: block models of polnoch with
an item texture were rejected with a WARN, and the task items lay as the missing model). Lines matching
a pattern in tools/log-allowlist.txt are ignored; every pattern there must say why it is harmless.

--require REGEX   the logs together must contain a line matching REGEX (e.g. that the mod loaded)
--crash-dir DIR   fail if DIR contains crash reports
"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from polnoch_tools import ROOT, annotate  # noqa: E402

ALLOWLIST = ROOT / "tools" / "log-allowlist.txt"
LEVEL = re.compile(r"/(ERROR|FATAL)\]")
EXCEPTION = re.compile(r"^(?:Caused by: |Exception in thread |\S+(?:Exception|Error)(?::|$))")
FRAME = re.compile(r"^\s+at \S+\(.*\)\s*$|^\s+\.\.\. \d+ more\s*$")
OWN_RESOURCE = re.compile(r"/WARN\].*(?:Rejecting (?:block|item) model polnoch:|(?:Missing|Unable to (?:load|resolve|find)|Failed to load|Exception loading)"
                          r"[^\n]*\bpolnoch:)")


def load_allowlist() -> list[re.Pattern[str]]:
    patterns = []
    if ALLOWLIST.exists():
        for raw in ALLOWLIST.read_text(encoding="utf-8").splitlines():
            line = raw.strip()
            if line and not line.startswith("#"):
                patterns.append(re.compile(line))
    return patterns


def scan(path: Path, allowlist: list[re.Pattern[str]]) -> list[tuple[int, str]]:
    problems: list[tuple[int, str]] = []
    allowed_block = False  # the current ERROR entry (with its stack trace) was allowlisted
    for number, line in enumerate(path.read_text(encoding="utf-8", errors="replace").splitlines(), start=1):
        is_level = LEVEL.search(line) is not None or OWN_RESOURCE.search(line) is not None
        is_trace = EXCEPTION.search(line) is not None or FRAME.search(line) is not None
        if line.startswith("[") and not is_level:
            allowed_block = False  # a new, normal log entry ends any previous block
        if not (is_level or is_trace):
            continue
        if any(pattern.search(line) for pattern in allowlist):
            allowed_block = True
            continue
        if allowed_block and is_trace and not is_level:
            continue  # stack trace of an allowlisted entry
        allowed_block = False
        problems.append((number, line))
    return problems


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("logs", nargs="+", type=Path)
    parser.add_argument("--require", action="append", default=[], metavar="REGEX")
    parser.add_argument("--crash-dir", action="append", default=[], type=Path, metavar="DIR")
    args = parser.parse_args()

    allowlist = load_allowlist()
    failed = False
    all_lines: list[str] = []

    for log in args.logs:
        if not log.exists():
            annotate("error", "log file is missing (did the game start?)", str(log))
            failed = True
            continue
        all_lines.extend(log.read_text(encoding="utf-8", errors="replace").splitlines())
        problems = scan(log, allowlist)
        for number, line in problems[:50]:
            annotate("error", f"line {number}: {line.strip()}", str(log))
        if len(problems) > 50:
            print(f"... and {len(problems) - 50} more problem lines in {log}")
        if problems:
            failed = True
        else:
            print(f"{log}: no errors or exceptions")

    for pattern in args.require:
        regex = re.compile(pattern)
        if not any(regex.search(line) for line in all_lines):
            annotate("error", f"no log line matches the required pattern: {pattern}")
            failed = True

    for crash_dir in args.crash_dir:
        if crash_dir.is_dir():
            reports = sorted(p.name for p in crash_dir.iterdir() if p.is_file())
            if reports:
                annotate("error", f"crash reports found: {', '.join(reports)}", str(crash_dir))
                failed = True

    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
