# CI, релиз и сборка

*Часть описания [архитектуры](../ARCHITECTURE.md).*

## CI и релиз

`.github/workflows/ci.yml` на каждый пуш (кроме веток `probe/**`), три job:

1. **build** — проверка обёртки Gradle; `tools/gen_textures.py --check`, `tools/gen_models.py --check`, с этапа 8 — `tools/gen_entities.py --check` (модели, текстуры и анимации врагов; превью каждой модели и её анимаций — в лог), `tools/gen_maps.py --check` и `tools/check_lang.py`;
   с этапа 12 — `tools/test_maps.py` (тесты инструментов карт); `./gradlew build`
   (компиляция и серверные GameTest с JUnit-отчётом); `tools/check_logs.py` по логу GameTest; с этапа 12 — сводка ночного
   прогона сборки (`tools/nightly_report.py --expect 3`: один сид флигеля в каждой манере, в отчёт job); с этапа 22 —
   карты двух записанных раундов (прогон бота по корпусу, сид 7101, и тест бюджета тика, сид 2201): `tools/round_report.py`
   рисует их и печатает сводку, картинки идут в лог (с этапа 7 сервер GameTest хранит до 1000 записей,
   `polnoch.records.keep` в `build.gradle`: тесты играют больше ста раундов, а эти две — среди первых). Артефакты: jar, логи, отчёт, записи раундов и их карты
   (`build/reports/`, с этапа 12 там же числа карт `build/reports/maps/`), отчёт ночного прогона (`build/nightly/`),
   превью текстур и карт.
2. **client** — Xvfb и Mesa (Vulkan на процессоре); `runProductionClientGameTest`; проверка лога; скачивание клиентских модов
   сборки (`pack/build_pack.py --resolve-only`); `runPackClientGameTest`; проверка лога; с этапа 22 — сравнение
   скриншотов с эталонами (`tools/ci/compare_screenshots.py`, см. [testing.md](testing.md#эталонные-скриншоты)).
   Артефакты: скриншоты и таблица сравнения, логи.
3. **package** (после build) — `pack/build_pack.py` собирает `.mrpack` и серверный пакет из jar job build;
   `pack/smoke_server.py` запускает серверный пакет, ждёт `Done`, выполняет `polnoch version`, останавливает; проверка лога.
   Артефакты: `.mrpack`, lock-файл, серверный пакет, логи.

`tools/check_logs.py` валит прогон на любой строке ERROR/FATAL и на любом исключении; исключения из этого правила
перечислены в `tools/log-allowlist.txt`, у каждого — причина. Кроме того, в логах обязаны быть строки: сервер GameTest
и серверный пакет — `Content loaded: … (0 errors)` с числом записей каждого типа (у сервера GameTest с тестовым набором
данных `trial=5, enemy=4, behavior_tree=4` — с «Часовым» и «Хирургом» тестов, — у серверного пакета — `trial=5, enemy=2,
behavior_tree=2`); сервер GameTest — строки бюджета тика `Tick budget with 4 players and 10 enemies on
polnoch:white_block` и (этап 15) `… on polnoch:white_hospital`, прогон бота по больнице (этап 15) `Bot run of
polnoch:white_hospital: seed 15101, 1 bot` и (этап 12) итог ночного прогона `The night of polnoch:white_annex: 3
rounds`; серверный пакет — `network protocol 14` (этап 8); сервер GameTest и клиент (этап 8) — `Enemy models loaded:
11 bodies, 15 models, 11 animation sets (0 problems)`; клиент — `Polnoch client gametest passed (variant prod|pack)`.

`.github/workflows/api-probe.yml` — справка по API игры для песочницы Claude, у которой нет доступа к файлам Minecraft.
Пуш в ветку `probe/**` (или кнопка Run workflow с текстом запроса) печатает в лог сигнатуры классов Minecraft 26.3
(вывод `javap`: только объявления, без кода), списки пакетов и классов, ванильные ресурсы из jar. Запрос лежит
в `tools/ci/api-probe.txt`, формат строк — в `tools/ci/api_probe.py`. Удобно работать в отдельной копии репозитория
(`git worktree`) на ветке `probe/<имя>`, чтобы запросы не попадали в рабочую ветку.

Кэши: `setup-gradle` хранит зависимости и обёртку Gradle, отдельный `actions/cache` — файлы Minecraft
(`~/.gradle/caches/fabric-loom`, ключ — хэш `gradle.properties`). Порядок важен: сначала `setup-gradle`, потом кэш
Minecraft. Иначе `setup-gradle` находит уже созданный `~/.gradle`, свой кэш не восстанавливает, и каждый прогон качает
зависимости с Maven Central заново. Maven Central отвечает загруженным раннерам 429 Too Many Requests; Gradle такие
запросы повторяет, а в `gradle.properties` попыток больше, чем по умолчанию: 6 вместо 3, с паузами 2–32 с.

Клиент в CI запускается через `tools/ci/client-test.sh`: Xvfb с 24-битным экраном, Mesa (OpenGL и Vulkan на процессоре),
звук OpenAL в режиме «без устройства» (`ALSOFT_DRIVERS=null`), сторож с дампом потоков и снимком экрана при зависании.
Под Xvfb игре не достаётся GLX-визуал, поэтому она работает на Vulkan (lavapipe). Превью текстур и карт, карты записанных
раундов, снимки сторожа и — с этапа 22 — отличившиеся от эталонов скриншоты печатаются в лог job
(`tools/ci/print_images.py`): артефакты из песочницы Claude не скачиваются, а логи читаются через API.

`.github/workflows/release.yml` запускается кнопкой Actions → Release → Run workflow (версия, например `0.0.1`) или тегом
`vX.Y.Z`: весь CI (вызовом `ci.yml`), сверка версии с `mod_version`, проверка, что уже существующий тег указывает
на собранный коммит, заметки к релизу из `CHANGELOG.md` и состава сборки, публикация `.mrpack`, серверного пакета
и jar в GitHub Releases. По кнопке тег создаёт сам workflow; если релиз уже создан вручную на GitHub, файлы и заметки
добавляются в него, повторный запуск перезаливает файлы. Сессия Claude теги не пушит (прокси песочницы отвечает 403),
поэтому релиз запускает владелец.

### Ночные прогоны

`.github/workflows/nightly.yml` (этап 12) — каждую ночь в 02:47 UTC и кнопкой Actions → Nightly → Run workflow
(поля: сидов на карту и манеру, по умолчанию 8; карты через запятую): `./gradlew runGameTest
-Ppolnoch.nightly.seeds=N -Ppolnoch.nightly.maps=…` — все серверные GameTest, а с ними `NightlyGameTests`: пары ботов
трёх манер против санитаров каждой карты на N сидах (8 сидов × 3 манеры × 3 карты = 72 раунда). Сводка
`tools/nightly_report.py` — в отчёте job: доля пройденных раундов, обнаружения, растяжки, время раунда, бюджет тика
(в среднем, 95 % тиков, худший тик против 15 мс дорожной карты), клетки пути и звука за тик, доля путей ботов по графу
комнат и непройденные раунды с причиной. Артефакт `nightly-report`: строки раундов, отчёт и лог сервера. Проигранные
раунды job не валят — валят упавший тест, раунд, который не кончился, и ошибки в логе.

Прогоны CI одной ветки отменяют предыдущий незаконченный; CI внутри релиза идёт в своей группе и не отменяется
(`concurrency` в `ci.yml`). Релизы выполняются по одному.

## Сборка `.mrpack` и серверный пакет

`pack/build_pack.py` (только стандартная библиотека Python):

1. Берёт версии из `gradle.properties` и список модов из `pack/modpack.json` (мод, свойство версии, окружения клиент/сервер, зачем он).
2. Для каждого мода находит в Modrinth API ровно закреплённую версию под Minecraft 26.3 и Fabric; берёт ссылку на CDN, sha1, sha512, размер, лицензию.
3. Проверяет, что все обязательные зависимости модов есть в сборке и нет несовместимых.
4. `.mrpack`: `modrinth.index.json` со ссылками на моды и `overrides/mods/polnoch-<версия>.jar`; проверка формата (пути, хеши, разрешённые домены).
5. Серверный пакет: лаунчер сервера Fabric, наш jar, серверные моды, `start.sh`/`start.bat`, `README.txt`, `THIRD-PARTY.txt`.
   Кладутся только моды с лицензией, разрешающей распространение; иначе сборка падает с объяснением. Сервер Minecraft лаунчер скачивает сам с серверов Mojang.
6. `modpack-lock.json` — что именно попало в сборку; из него собираются заметки к релизу.
