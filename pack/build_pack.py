#!/usr/bin/env python3
"""Builds the Modrinth pack (.mrpack), the client archive for players without Modrinth and the server package.

    python pack/build_pack.py                         build the three from build/libs/polnoch-<version>.jar
    python pack/build_pack.py --resolve-only --download-client-mods build/pack/client-mods
                                                      only resolve and download the pack's client mods
                                                      (for ./gradlew runPackClientGameTest)

Inputs: versions from gradle.properties, the mod list from pack/modpack.json.
Every mod is looked up in the Modrinth API by its pinned version_number for the pinned Minecraft
version; the .mrpack references the files by their Modrinth CDN links and hashes, and our own jar
goes into overrides/mods. Required dependencies of every mod must be in the pack.

The server package bundles the Fabric server launcher, our jar and the server-side mods whose
licenses allow redistribution (the Minecraft server itself is downloaded by the launcher from
Mojang on first start).

Stage 24 (the owner, Issue #18): the client archive is for players without Modrinth App — a folder
mods with our jar, Fabric API and the other client mods of the pack whose licenses allow
redistribution, and a short instruction in Russian (the Fabric installer for the pinned Minecraft,
where the files go, how to join a host through e4mc). A client mod whose license is not on the
list is not bundled: the instruction links its Modrinth page instead.

Only the standard library is used, so this runs on a bare CI runner.

Outputs in --out (default build/pack):
    polnoch-<version>.mrpack, polnoch-client-<version>.zip, polnoch-server-<version>.zip, modpack-lock.json
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import shutil
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from dataclasses import asdict, dataclass, field
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MODRINTH_API = "https://api.modrinth.com/v2"
FABRIC_META = "https://meta.fabricmc.net/v2"
ALLOWED_DOWNLOAD_HOSTS = {"cdn.modrinth.com", "github.com", "raw.githubusercontent.com", "gitlab.com"}
# Licenses that allow us to put the unmodified jar into the server zip (SPDX ids as Modrinth reports them).
REDISTRIBUTABLE = {
    "Apache-2.0", "MIT", "BSD-2-Clause", "BSD-3-Clause", "ISC", "Zlib", "CC0-1.0", "Unlicense",
    "MPL-2.0", "LGPL-2.1-only", "LGPL-2.1-or-later", "LGPL-3.0-only", "LGPL-3.0-or-later",
}
FIXED_ZIP_TIME = (2026, 1, 1, 0, 0, 0)


class PackError(Exception):
    pass


@dataclass
class ResolvedMod:
    project: str
    project_id: str
    title: str
    license: str
    version_id: str
    version_number: str
    filename: str
    url: str
    sha1: str
    sha512: str
    size: int
    env: dict[str, str]
    why: str
    dependencies: list[dict] = field(default_factory=list)
    # Where the source of the mod is (Modrinth's source_url): THIRD-PARTY.txt names it for the copyleft licenses.
    source_url: str = ""


def gradle_properties() -> dict[str, str]:
    props = {}
    for raw in (ROOT / "gradle.properties").read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if line and not line.startswith("#") and "=" in line:
            key, value = line.split("=", 1)
            props[key.strip()] = value.strip()
    return props


class Http:
    def __init__(self, user_agent: str):
        self.user_agent = user_agent

    def get(self, url: str) -> bytes:
        last_error: Exception | None = None
        for attempt in range(5):
            request = urllib.request.Request(url, headers={"User-Agent": self.user_agent})
            try:
                with urllib.request.urlopen(request, timeout=120) as response:
                    return response.read()
            except urllib.error.HTTPError as error:
                if 400 <= error.code < 500 and error.code != 429:
                    raise PackError(f"GET {url} failed: HTTP {error.code} {error.reason}") from error
                last_error = error
            except (urllib.error.URLError, TimeoutError, ConnectionError) as error:
                last_error = error
            time.sleep(2 ** attempt)
        raise PackError(f"GET {url} failed after retries: {last_error}")

    def json(self, url: str):
        return json.loads(self.get(url).decode("utf-8"))


def resolve(http: Http, spec: dict, props: dict[str, str], minecraft: str) -> ResolvedMod:
    project = spec["project"]
    wanted = props.get(spec["version_property"])
    if not wanted:
        raise PackError(f"{project}: gradle.properties has no {spec['version_property']}")
    query = urllib.parse.urlencode({"loaders": json.dumps(["fabric"]), "game_versions": json.dumps([minecraft])})
    versions = http.json(f"{MODRINTH_API}/project/{project}/version?{query}")
    match = next((v for v in versions if v["version_number"] == wanted), None)
    if match is None:
        available = ", ".join(v["version_number"] for v in versions[:10]) or "none"
        raise PackError(f"{project}: version {wanted} for Minecraft {minecraft} (Fabric) not found on Modrinth; available: {available}")
    files = match["files"]
    primary = next((f for f in files if f.get("primary")), files[0])
    info = http.json(f"{MODRINTH_API}/project/{project}")
    return ResolvedMod(
        project=project,
        project_id=match["project_id"],
        title=info.get("title", project),
        license=(info.get("license") or {}).get("id", "unknown"),
        version_id=match["id"],
        version_number=match["version_number"],
        filename=primary["filename"],
        url=primary["url"],
        sha1=primary["hashes"]["sha1"],
        sha512=primary["hashes"]["sha512"],
        size=int(primary["size"]),
        env={"client": spec["client"], "server": spec["server"]},
        why=spec.get("why", ""),
        dependencies=[{"project_id": d.get("project_id"), "version_id": d.get("version_id"), "type": d["dependency_type"]}
                      for d in match.get("dependencies", [])],
        source_url=info.get("source_url") or "",
    )


def check_dependencies(http: Http, mods: list[ResolvedMod]) -> None:
    included = {mod.project_id: mod for mod in mods}
    problems = []
    for mod in mods:
        for dependency in mod.dependencies:
            project_id = dependency["project_id"]
            if project_id is None and dependency["version_id"]:
                project_id = http.json(f"{MODRINTH_API}/version/{dependency['version_id']}")["project_id"]
            if dependency["type"] == "required" and project_id not in included:
                name = http.json(f"{MODRINTH_API}/project/{project_id}").get("slug", project_id)
                problems.append(f"{mod.project} requires {name}, which is not in pack/modpack.json")
            if dependency["type"] == "incompatible" and project_id in included:
                problems.append(f"{mod.project} is incompatible with {included[project_id].project}")
    if problems:
        raise PackError("; ".join(problems))


def fetch(http: Http, mod: ResolvedMod, cache: Path) -> Path:
    target = cache / mod.sha1 / mod.filename
    if target.exists() and hashlib.sha512(target.read_bytes()).hexdigest() == mod.sha512:
        return target
    data = http.get(mod.url)
    if len(data) != mod.size or hashlib.sha1(data).hexdigest() != mod.sha1 or hashlib.sha512(data).hexdigest() != mod.sha512:
        raise PackError(f"{mod.project}: downloaded file does not match the hashes from Modrinth")
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(data)
    return target


def zip_bytes(archive: zipfile.ZipFile, name: str, data: bytes, executable: bool = False) -> None:
    info = zipfile.ZipInfo(name, date_time=FIXED_ZIP_TIME)
    info.compress_type = zipfile.ZIP_DEFLATED
    info.external_attr = (0o755 if executable else 0o644) << 16
    archive.writestr(info, data)


def build_mrpack(path: Path, mods: list[ResolvedMod], jar: Path, props: dict[str, str], config: dict) -> None:
    index = {
        "formatVersion": 1,
        "game": "minecraft",
        "versionId": props["mod_version"],
        "name": config["name"],
        "summary": config["summary"],
        "files": [
            {
                "path": f"mods/{mod.filename}",
                "hashes": {"sha1": mod.sha1, "sha512": mod.sha512},
                "env": mod.env,
                "downloads": [mod.url],
                "fileSize": mod.size,
            }
            for mod in mods
        ],
        "dependencies": {"minecraft": props["minecraft_version"], "fabric-loader": props["loader_version"]},
    }
    path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(path, "w") as archive:
        zip_bytes(archive, "modrinth.index.json", json.dumps(index, ensure_ascii=False, indent=2).encode("utf-8"))
        zip_bytes(archive, f"overrides/mods/{jar.name}", jar.read_bytes())
    validate_mrpack(path)


def validate_mrpack(path: Path) -> None:
    """Checks the rules of the Modrinth pack format that Modrinth App enforces on import."""
    with zipfile.ZipFile(path) as archive:
        names = archive.namelist()
        if "modrinth.index.json" not in names:
            raise PackError("mrpack: modrinth.index.json is missing")
        index = json.loads(archive.read("modrinth.index.json"))
        if index.get("formatVersion") != 1 or index.get("game") != "minecraft":
            raise PackError("mrpack: wrong formatVersion/game")
        if set(index["dependencies"]) - {"minecraft", "fabric-loader", "forge", "neoforge", "quilt-loader"}:
            raise PackError("mrpack: unknown dependency keys")
        for entry in index["files"]:
            file_path = entry["path"]
            if file_path.startswith("/") or ".." in Path(file_path).parts or "\\" in file_path:
                raise PackError(f"mrpack: unsafe path {file_path}")
            if len(entry["hashes"]["sha1"]) != 40 or len(entry["hashes"]["sha512"]) != 128:
                raise PackError(f"mrpack: bad hashes for {file_path}")
            for url in entry["downloads"]:
                host = urllib.parse.urlparse(url).hostname
                if host not in ALLOWED_DOWNLOAD_HOSTS:
                    raise PackError(f"mrpack: {url} is not on a host Modrinth App accepts")
            if set(entry["env"].values()) - {"required", "optional", "unsupported"}:
                raise PackError(f"mrpack: bad env for {file_path}")
        if not any(name.startswith("overrides/mods/") and name.endswith(".jar") for name in names):
            raise PackError("mrpack: our mod jar is missing from overrides/mods")

# Stage 24: the archive for players without Modrinth App. The text is for a player on Windows first (the instruction
# opens in Notepad: CRLF, a byte order mark), the names of the game's menus are those of its Russian interface.
CLIENT_README = """\
«Протокол «Полночь»» {version} — сборка без Modrinth App
Minecraft {minecraft}, Fabric Loader {loader}

Нужна купленная Minecraft: Java Edition и официальный лаунчер. Проще всего играть
через Modrinth App и файл polnoch-{version}.mrpack с той же страницы релиза: он ставит
всё сам. Этот архив — для тех, кто ставит руками.

УСТАНОВКА (один раз на каждом компьютере)
1. Закройте игру и лаунчер.
2. Скачайте установщик Fabric: https://fabricmc.net/use/installer/
   Windows — «Download for Windows» (.exe; Java не нужна, он берёт Java лаунчера).
   macOS и Linux — «Download universal jar» (нужна Java 25: https://adoptium.net/).
3. В установщике: вкладка «Client», Minecraft {minecraft}, Loader {loader},
   галочка «Create Profile» — «Install».
4. Скопируйте все файлы из папки mods этого архива в папку mods игры:
     Windows — %APPDATA%\\.minecraft\\mods  (Win+R, вставить путь, Enter)
     macOS   — ~/Library/Application Support/minecraft/mods
     Linux   — ~/.minecraft/mods
   Нет папки mods — создайте. Файлы прежней версии «Протокола» и тех же модов
   других версий из неё уберите: у всех игроков должна быть одна версия.
5. В лаунчере выберите профиль Fabric (fabric-loader-…-{minecraft}) и нажмите «Играть».
   В главном меню, в «Модах», должен быть «Протокол «Полночь»» {version}.

ИГРА С ДРУЗЬЯМИ ЧЕРЕЗ E4MC (порты открывать не надо)
1. У всех — этот архив одной версии (или .mrpack той же версии).
2. Хост заходит в свой мир → меню паузы (Esc) → «Настройки мира…» → «Сетевая игра» →
   «Локальная сеть: Вкл» → «Применить». e4mc пишет в чат адрес вида что-то.e4mc.link:
   щелчок по нему копирует адрес — отправьте его друзьям.
3. Друзья: главное меню → «Сетевая игра» → «Прямое подключение» (или «Добавить») →
   вставить адрес → «Подключиться».
4. В мире клавиша J — «Лобби испытаний»: один создаёт комнату, остальные входят,
   каждый выбирает снаряжение, хост комнаты нажимает «Старт».

{optional}Состав архива, лицензии и исходники модов — THIRD-PARTY.txt.
Об игре: https://github.com/panikhinnik94-coder/polnoch
"""


def client_text(text: str) -> bytes:
    """A text file of the client archive: UTF-8 with a byte order mark and CRLF, as Notepad reads it everywhere."""
    return ("\ufeff" + text.replace("\r\n", "\n").replace("\n", "\r\n")).encode("utf-8")


def build_client(path: Path, mods: list[ResolvedMod], files: dict[str, Path], jar: Path, props: dict[str, str]) -> list[str]:
    """
    The archive polnoch-client-<version>.zip: polnoch-client-<version>/mods (our jar, Fabric API and every other client mod
    of the pack whose license allows redistribution), README.txt (the instruction) and THIRD-PARTY.txt. Returns the file
    names in mods.
    """
    version = props["mod_version"]
    root = f"polnoch-client-{version}/"
    client_mods = [mod for mod in mods if mod.env["client"] != "unsupported"]
    bundled = [mod for mod in client_mods if mod.license in REDISTRIBUTABLE]
    linked = [mod for mod in client_mods if mod.license not in REDISTRIBUTABLE]
    if not any(mod.project == "fabric-api" for mod in bundled):
        raise PackError("the client archive needs Fabric API, and its license must allow bundling it")

    optional = ""
    if linked:
        lines = ["НЕОБЯЗАТЕЛЬНО. Этих модов сборки в архиве нет: их лицензии — не из свободных",
                 "(MIT, Apache, LGPL…), и класть их файлы в архив мы не берёмся. Игра идёт и без них;",
                 "кто хочет, скачивает сам и кладёт в mods:"]
        for mod in linked:
            lines.append(f"  {mod.title} {mod.version_number} ({mod.why.rstrip('.').lower()}) —")
            lines.append(f"    https://modrinth.com/mod/{mod.project}/version/{mod.version_id}")
        optional = "\n".join(lines) + "\n\n"

    third_party = [
        "Состав клиентского архива. Сторонние файлы распространяются без изменений по их лицензиям.",
        "",
        f"- polnoch {version} — мод проекта, https://github.com/panikhinnik94-coder/polnoch",
    ]
    for mod in bundled:
        line = f"- {mod.title} {mod.version_number} ({mod.filename}) — {mod.license} — https://modrinth.com/mod/{mod.project}"
        if mod.source_url:
            line += f"; исходный код: {mod.source_url}"
        third_party.append(line)
    if linked:
        third_party += ["", "Не входят (лицензия не из свободных — список REDISTRIBUTABLE в pack/build_pack.py), ссылки — в README.txt:"]
        third_party += [f"- {mod.title} {mod.version_number} — {mod.license}" for mod in linked]
    third_party += ["", "Minecraft и Fabric Loader в архив не входят: их ставят лаунчер и установщик Fabric."]

    path.parent.mkdir(parents=True, exist_ok=True)
    names = [jar.name] + [mod.filename for mod in bundled]
    with zipfile.ZipFile(path, "w") as archive:
        zip_bytes(archive, root + "mods/" + jar.name, jar.read_bytes())
        for mod in bundled:
            zip_bytes(archive, root + "mods/" + mod.filename, files[mod.project].read_bytes())
        zip_bytes(archive, root + "README.txt", client_text(CLIENT_README.format(
            version=version, minecraft=props["minecraft_version"], loader=props["loader_version"], optional=optional)))
        zip_bytes(archive, root + "THIRD-PARTY.txt", client_text("\n".join(third_party) + "\n"))
    validate_client(path, mods, props)
    return names


def validate_client(path: Path, mods: list[ResolvedMod], props: dict[str, str]) -> None:
    """What a player unpacking the client archive must find: our jar and Fabric API in mods, the instruction, nothing more."""
    version = props["mod_version"]
    root = f"polnoch-client-{version}/"
    with zipfile.ZipFile(path) as archive:
        names = archive.namelist()
        if any(not name.startswith(root) or ".." in Path(name).parts for name in names):
            raise PackError(f"client archive: a file outside {root}")
        jars = [name[len(root) + len("mods/"):] for name in names if name.startswith(root + "mods/")]
        if f"{props['archives_base_name']}-{version}.jar" not in jars:
            raise PackError("client archive: our mod jar is missing from mods")
        by_file = {mod.filename: mod for mod in mods}
        fabric = next((mod for mod in mods if mod.project == "fabric-api"), None)
        if fabric is None or fabric.filename not in jars:
            raise PackError("client archive: Fabric API is missing from mods")
        for name in jars:
            mod = by_file.get(name)
            if mod is not None and (mod.license not in REDISTRIBUTABLE or mod.env["client"] == "unsupported"):
                raise PackError(f"client archive: {name} must not be bundled ({mod.license}, client {mod.env['client']})")
        readme = archive.read(root + "README.txt").decode("utf-8-sig")
        for needed in ("fabricmc.net/use/installer", props["minecraft_version"], props["loader_version"], "e4mc", "mods"):
            if needed not in readme:
                raise PackError(f"client archive: README.txt does not say {needed!r}")
        if root + "THIRD-PARTY.txt" not in names:
            raise PackError("client archive: THIRD-PARTY.txt is missing")


SERVER_README = """\
Серверный пакет «Протокол «Полночь»» {version}
Minecraft {minecraft}, Fabric Loader {loader}

1. Нужна Java 25 (Microsoft Build of OpenJDK 25 или Eclipse Temurin 25).
2. Распакуйте архив в отдельную папку.
3. Запустите start.bat (Windows) или ./start.sh (Linux, macOS). Первый запуск скачает
   сервер Minecraft с серверов Mojang и остановится: откройте eula.txt и замените
   eula=false на eula=true. Так вы соглашаетесь с EULA Minecraft: https://aka.ms/MinecraftEULA
4. Запустите ещё раз. Сервер слушает порт 25565: откройте его на роутере или
   арендуйте VPS. Без проброса портов играйте через сборку .mrpack и e4mc
   (хост открывает мир для сети и отправляет друзьям адрес из чата).
5. Игроки ставят .mrpack той же версии в Modrinth App и подключаются по адресу
   сервера. Клиент без мода или с другой версией сетевого протокола сервер не
   пустит и покажет, чего не хватает.
6. Раунд собирают сами игроки: клавиша J открывает лобби испытаний, один создаёт
   комнату, остальные входят, хост комнаты нажимает «Старт». Права оператора для
   этого не нужны (узел прав polnoch:lobby/create, по умолчанию он есть у всех).

Проверка: в консоли сервера введите  polnoch version
Память: в start.sh и start.bat стоит -Xmx4G, для 4 игроков этого хватает.
Состав пакета и лицензии модов: THIRD-PARTY.txt
"""

START_SH = """\
#!/usr/bin/env sh
# Starts the Протокол «Полночь» server. Requires Java 25.
cd "$(dirname "$0")" || exit 1
exec java -Xms1G -Xmx4G -jar fabric-server-launch.jar nogui
"""

START_BAT = "@echo off\r\ncd /d \"%~dp0\"\r\njava -Xms1G -Xmx4G -jar fabric-server-launch.jar nogui\r\npause\r\n"


def build_server(path: Path, mods: list[ResolvedMod], files: dict[str, Path], jar: Path, launcher: bytes,
                 props: dict[str, str]) -> None:
    version = props["mod_version"]
    root = f"polnoch-server-{version}/"
    server_mods = [mod for mod in mods if mod.env["server"] != "unsupported"]
    not_redistributable = [f"{mod.project} ({mod.license})" for mod in server_mods if mod.license not in REDISTRIBUTABLE]
    if not_redistributable:
        raise PackError("these server mods cannot be bundled under their license: " + ", ".join(not_redistributable)
                        + ". Mark them server=unsupported or add a download step to the server package.")

    third_party = [
        "Состав серверного пакета. Сторонние файлы распространяются без изменений по их лицензиям.",
        "",
        f"- polnoch {version} — мод проекта, https://github.com/panikhinnik94-coder/polnoch",
        f"- Fabric server launcher (fabric-installer {props['fabric_installer_version']}, Fabric Loader {props['loader_version']})"
        " — Apache-2.0 — https://fabricmc.net",
    ]
    third_party += [f"- {mod.title} {mod.version_number} — {mod.license} — https://modrinth.com/mod/{mod.project}" for mod in server_mods]
    third_party += ["", "Сервер Minecraft в пакет не входит: лаунчер скачивает его с серверов Mojang при первом запуске."]

    path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(path, "w") as archive:
        zip_bytes(archive, root + "fabric-server-launch.jar", launcher)
        zip_bytes(archive, root + "mods/" + jar.name, jar.read_bytes())
        for mod in server_mods:
            zip_bytes(archive, root + "mods/" + mod.filename, files[mod.project].read_bytes())
        zip_bytes(archive, root + "start.sh", START_SH.encode("utf-8"), executable=True)
        zip_bytes(archive, root + "start.bat", START_BAT.encode("ascii"))
        zip_bytes(archive, root + "README.txt", SERVER_README.format(
            version=version, minecraft=props["minecraft_version"], loader=props["loader_version"]).encode("utf-8"))
        zip_bytes(archive, root + "THIRD-PARTY.txt", ("\n".join(third_party) + "\n").encode("utf-8"))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--jar", type=Path, help="mod jar (default: build/libs/<archives_base_name>-<mod_version>.jar)")
    parser.add_argument("--out", type=Path, default=ROOT / "build" / "pack")
    parser.add_argument("--download-client-mods", type=Path, metavar="DIR", help="copy every client-side mod jar here")
    parser.add_argument("--resolve-only", action="store_true", help="do not build the .mrpack and the server package")
    args = parser.parse_args()

    props = gradle_properties()
    config = json.loads((ROOT / "pack" / "modpack.json").read_text(encoding="utf-8"))
    version = props["mod_version"]
    minecraft = props["minecraft_version"]
    http = Http(f"panikhinnik94-coder/polnoch/{version} (https://github.com/panikhinnik94-coder/polnoch)")

    try:
        mods = [resolve(http, spec, props, minecraft) for spec in config["mods"]]
        check_dependencies(http, mods)
        for mod in mods:
            print(f"resolved {mod.project} {mod.version_number} -> {mod.filename} ({mod.license})")

        out = args.out
        out.mkdir(parents=True, exist_ok=True)
        lock = {
            "minecraft": minecraft,
            "fabric_loader": props["loader_version"],
            "mod_version": version,
            "mods": [{k: v for k, v in asdict(mod).items() if k != "dependencies"} for mod in mods],
        }
        (out / "modpack-lock.json").write_text(json.dumps(lock, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

        files = {mod.project: fetch(http, mod, out / "cache") for mod in mods}

        if args.download_client_mods:
            target = args.download_client_mods
            shutil.rmtree(target, ignore_errors=True)
            target.mkdir(parents=True)
            for mod in mods:
                if mod.env["client"] != "unsupported":
                    shutil.copy2(files[mod.project], target / mod.filename)
            print(f"client mods copied to {target}")

        if args.resolve_only:
            return 0

        jar = args.jar or ROOT / "build" / "libs" / f"{props['archives_base_name']}-{version}.jar"
        if not jar.exists():
            raise PackError(f"mod jar {jar} not found; run ./gradlew build first")

        mrpack = out / f"polnoch-{version}.mrpack"
        build_mrpack(mrpack, mods, jar, props, config)
        print(f"wrote {mrpack} ({mrpack.stat().st_size} bytes)")

        client = out / f"polnoch-client-{version}.zip"
        bundled = build_client(client, mods, files, jar, props)
        print(f"wrote {client} ({client.stat().st_size} bytes): mods {', '.join(bundled)}")

        launcher_url = (f"{FABRIC_META}/versions/loader/{minecraft}/{props['loader_version']}/"
                        f"{props['fabric_installer_version']}/server/jar")
        launcher = http.get(launcher_url)
        if not launcher.startswith(b"PK"):
            raise PackError(f"{launcher_url} did not return a jar")
        server = out / f"polnoch-server-{version}.zip"
        build_server(server, mods, files, jar, launcher, props)
        print(f"wrote {server} ({server.stat().st_size} bytes)")
    except PackError as error:
        print(f"::error::{error}" if os.environ.get("GITHUB_ACTIONS") == "true" else f"ERROR: {error}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
