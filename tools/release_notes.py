#!/usr/bin/env python3
"""Prints release notes for a version: its CHANGELOG.md section plus the .mrpack contents.

    python tools/release_notes.py 0.0.1 [--lock build/pack/modpack-lock.json]
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from polnoch_tools import ROOT  # noqa: E402


def changelog_section(version: str) -> str:
    text = (ROOT / "CHANGELOG.md").read_text(encoding="utf-8")
    # The section ends at the next heading of the second level: the next version, or the history of the stages.
    match = re.search(rf"^## \[{re.escape(version)}\][^\n]*\n(.*?)(?=^## |\Z)", text, re.S | re.M)
    if not match:
        raise SystemExit(f"CHANGELOG.md has no section for {version}")
    return match.group(1).strip()


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("version")
    parser.add_argument("--lock", type=Path)
    args = parser.parse_args()

    parts = [changelog_section(args.version)]
    if args.lock and args.lock.exists():
        lock = json.loads(args.lock.read_text(encoding="utf-8"))
        env = {"required": "да", "optional": "по желанию", "unsupported": "—"}
        rows = ["| Мод | Версия | Клиент | Сервер |", "| --- | --- | --- | --- |"]
        rows.append(f"| Протокол «Полночь» | {lock['mod_version']} | да | да |")
        for mod in lock["mods"]:
            rows.append(f"| {mod['title']} | {mod['version_number']} | {env[mod['env']['client']]} | {env[mod['env']['server']]} |")
        parts.append("### Состав сборки\n\n"
                     f"Minecraft {lock['minecraft']}, Fabric Loader {lock['fabric_loader']}.\n\n" + "\n".join(rows))
    parts.append("### Как установить\n\n"
                 "1. Скачайте `polnoch-" + args.version + ".mrpack` ниже.\n"
                 "2. Modrinth App → «+» (новая сборка) → «Импорт» → выберите файл.\n"
                 "3. Запустите. Чтобы позвать друзей: в мире меню паузы → «Настройки мира…» → «Сетевая игра» → «Локальная сеть: Вкл» → «Применить» — e4mc напишет "
                 "в чат адрес, друзья добавляют его как сервер.\n"
                 "4. В игре нажмите J — «Лобби испытаний»: один создаёт комнату, остальные входят в неё, каждый выбирает снаряжение, "
                 "хост нажимает «Старт».\n\n"
                 "Без Modrinth App — архив `polnoch-client-" + args.version + ".zip`: в папке `mods` мод, Fabric API "
                 "и необязательные моды со свободной лицензией, инструкция на русском внутри (README.txt): установщик Fabric, "
                 "куда положить файлы, как зайти к хосту через e4mc.\n\n"
                 "Серверный пакет `polnoch-server-" + args.version + ".zip` — для круглосуточного сервера, "
                 "инструкция внутри (README.txt).")
    print("\n\n".join(parts))
    return 0


if __name__ == "__main__":
    sys.exit(main())
