#!/usr/bin/env python3
"""Tests of pack/build_pack.py that need no network: the client archive for players without Modrinth (stage 24).

    python pack/test_build_pack.py

The mods are made up here (the real ones come from the Modrinth API in CI): what goes into the archive is decided by
the license and the side of each mod, and that is what is checked.
"""

from __future__ import annotations

import sys
import tempfile
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_pack  # noqa: E402
from build_pack import PackError, ResolvedMod, build_client, validate_client  # noqa: E402

PROPS = {"mod_version": "9.9.9", "minecraft_version": "26.3", "loader_version": "0.20.1", "archives_base_name": "polnoch"}


def mod(project: str, license_id: str, client: str = "required", server: str = "unsupported", why: str = "Что-то полезное.") -> ResolvedMod:
    return ResolvedMod(project=project, project_id=project.upper(), title=project.title(), license=license_id, version_id=f"v-{project}",
                       version_number="1.0", filename=f"{project}-1.0.jar", url=f"https://cdn.modrinth.com/{project}.jar", sha1="0" * 40,
                       sha512="0" * 128, size=4, env={"client": client, "server": server}, why=why,
                       source_url=f"https://github.com/example/{project}")


MODS = [
    mod("fabric-api", "Apache-2.0", server="required"),
    mod("e4mc", "MIT"),
    mod("sodium", "LicenseRef-PolyForm-Shield-License-1.0.0", why="Производительность клиента."),
    mod("lithium", "LGPL-3.0-only", server="required"),
    mod("server-only", "MIT", client="unsupported", server="required"),
]


def check(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)


def build(folder: Path, mods: list[ResolvedMod]) -> tuple[Path, list[str]]:
    jar = folder / "polnoch-9.9.9.jar"
    jar.write_bytes(b"PK\x05\x06" + b"\0" * 18)
    files = {}
    for entry in mods:
        file = folder / entry.filename
        file.write_bytes(entry.project.encode("utf-8"))
        files[entry.project] = file
    path = folder / "polnoch-client-9.9.9.zip"
    return path, build_client(path, mods, files, jar, PROPS)


def test_what_goes_in() -> None:
    with tempfile.TemporaryDirectory() as tmp:
        path, names = build(Path(tmp), MODS)
        check(names == ["polnoch-9.9.9.jar", "fabric-api-1.0.jar", "e4mc-1.0.jar", "lithium-1.0.jar"], f"bundled: {names}")
        with zipfile.ZipFile(path) as archive:
            listed = sorted(archive.namelist())
            root = "polnoch-client-9.9.9/"
            check(listed == sorted([root + "mods/" + name for name in names] + [root + "README.txt", root + "THIRD-PARTY.txt"]), f"files: {listed}")
            raw = archive.read(root + "README.txt")
            check(raw.startswith(b"\xef\xbb\xbf"), "the instruction starts with a byte order mark (Notepad)")
            text = raw.decode("utf-8-sig")
            check("\r\n" in text and "\n" not in text.replace("\r\n", ""), "the instruction has Windows line ends")
            for needed in ("fabricmc.net/use/installer", "Minecraft 26.3", "Loader 0.20.1", "e4mc.link", "%APPDATA%\\.minecraft\\mods",
                           "Create Profile", "Локальная сеть: Вкл", "Прямое подключение", "клавиша J"):
                check(needed in text, f"the instruction says {needed!r}")
            # Sodium's license is not on the list: linked, not bundled, and its line says what it is for.
            check("https://modrinth.com/mod/sodium/version/v-sodium" in text, "the instruction links the mod it cannot bundle")
            check("производительность клиента" in text, "and says what that mod is for")
            check("server-only" not in text, "a mod the client does not run is not mentioned")
            third = archive.read(root + "THIRD-PARTY.txt").decode("utf-8-sig")
            check("LGPL-3.0-only" in third and "https://github.com/example/lithium" in third, "THIRD-PARTY names licenses and sources")
            check("Sodium 1.0 — LicenseRef-PolyForm-Shield-License-1.0.0" in third, "and the mods left out")


def test_fabric_api_is_required() -> None:
    with tempfile.TemporaryDirectory() as tmp:
        try:
            build(Path(tmp), [entry for entry in MODS if entry.project != "fabric-api"])
        except PackError as error:
            check("Fabric API" in str(error), str(error))
        else:
            raise AssertionError("an archive without Fabric API was built")


def test_validator_catches_a_wrong_archive() -> None:
    with tempfile.TemporaryDirectory() as tmp:
        folder = Path(tmp)
        path, _ = build(folder, MODS)
        bad = folder / "bad.zip"
        root = "polnoch-client-9.9.9/"
        with zipfile.ZipFile(path) as source, zipfile.ZipFile(bad, "w") as target:
            for name in source.namelist():
                target.writestr(name, source.read(name))
            # A mod whose license does not allow it, slipped into mods.
            target.writestr(root + "mods/sodium-1.0.jar", b"sodium")
        try:
            validate_client(bad, MODS, PROPS)
        except PackError as error:
            check("sodium-1.0.jar must not be bundled" in str(error), str(error))
        else:
            raise AssertionError("the validator let a mod of a closed license through")


def main() -> int:
    tests = [test_what_goes_in, test_fabric_api_is_required, test_validator_catches_a_wrong_archive]
    for test in tests:
        test()
        print(f"ok {test.__name__}")
    print(f"{len(tests)} tests of {Path(build_pack.__file__).name} passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
