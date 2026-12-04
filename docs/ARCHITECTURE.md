# Архитектура

Как устроен код, данные и сборка. Обновляется на каждом этапе, где меняется устройство кода
(правило 4 из [ROADMAP.md](ROADMAP.md#общие-правила-каждого-этапа)). Замысел и числа — в [BIBLE.md](BIBLE.md),
правила оформления — в [CONVENTIONS.md](CONVENTIONS.md).

## Версии

Закреплены в `gradle.properties`; сверены 4 декабря 2026.

| Что | Версия | Откуда |
| --- | --- | --- |
| Minecraft Java | 26.3 | Последняя стабильная (вышла 15 сентября 2026). 26.4 на эту дату — только `26.4-rc-1`; переход на неё — отдельный мини-этап |
| Java | 25 | Минимум для 26.x |
| Fabric Loader | 0.20.1 | Последняя стабильная по meta.fabricmc.net |
| Fabric API | 0.168.0+26.3 | Последний релиз под 26.3 на Modrinth (1 декабря 2026) |
| Fabric Loom | 1.19.7 (`net.fabricmc.fabric-loom`) | Последний релиз ветки 1.19, на которой стоит официальный шаблон мода для 26.3 |
| Gradle | 9.8.2 | Как в официальном шаблоне Fabric |
| Fabric installer | 1.1.2 | Серверный лаунчер в серверном пакете |

С 26.1 игра не обфусцирована: в коде официальные имена Mojang (`Identifier`, `GuiGraphicsExtractor`,
`ServerPlayer`...), ремаппинга нет, собранный jar запускается в игре как есть.
Клиент 26.x рисует через Vulkan, поэтому в CI нужен программный Vulkan от Mesa (lavapipe).

## Решение по модам: проверка наличия под 26.3

Проверено через Modrinth API 4 декабря 2026 (Fabric, Minecraft 26.3). Версии закреплены в `gradle.properties`;
какие из них входят в `.mrpack`, решает `pack/modpack.json`. По правилу из дорожной карты решение «берём или пишем своё»
принимается на этапе, где мод впервые нужен, после проверки на тестовой сцене.

| Мод | Версия под 26.3 | Тип | Лицензия | В сборке v0.0.1 | Решение / заметки |
| --- | --- | --- | --- | --- | --- |
| Fabric API | 0.168.0+26.3 | release | Apache-2.0 | да (клиент и сервер) | Обязателен |
| e4mc | 6.2.3-fabric-modern | release | MIT | да (клиент) | Выбран для игры по ссылке. Альтернатива World Host под 26.3 не вышла. Требует Fabric API. **Только клиент:** на выделенном сервере 26.x версия 6.2.3 падает при входе игрока — её команда `/e4mc` вызывает удалённый в 26.x `CommandSourceStack.hasPermission(int)` (найдено в CI). На встроенном сервере хоста этот вызов не выполняется, игра с друзьями работает |
| Sodium | mc26.3-0.9.4-beta.2-fabric | только beta | PolyForm Shield 1.0.0 | да (клиент) | Под 26.3 есть только бета. Проверяется в CI прогоном клиента со всей сборкой — на программном Vulkan, потому что OpenGL в CI нет. Совместимость с нашими эффектами — этап 9 |
| Lithium | mc26.3-0.26.4-fabric | release | LGPL-3.0-only | да (клиент и сервер) | |
| FerriteCore | 9.0.0-fabric | release | MIT | да (клиент и сервер) | |
| Mod Menu | 21.0.2 | release | MIT | да (клиент) | Требует Fabric API и Text Placeholder API 3.2.0+26.3 (LGPL-3.0-only), он тоже в сборке |
| YACL | 3.9.7+26.3-fabric | release | LGPL-3.0-or-later | нет | Экран настроек — этап 11 |
| GeckoLib | 5.5.7 | release | MIT | нет | Модели и анимации врагов — этап 8 |
| playerAnimator | нет сборки под 26.3 | — | — | нет | Оригинал (KosmX) не обновлён. Есть форк **Player Animation Library** 1.2.10 (beta, MIT), он и закреплён. Решение — этап 2 |
| Simple Voice Chat | fabric-2.6.27+26.3 | beta | All Rights Reserved | нет | Решение — этап 10. Две находки: голос идёт по отдельному UDP-порту, который e4mc не пробрасывает (есть сторонние «мосты», под 26.3 не проверены); лицензия запрещает класть jar в серверный пакет, только ссылкой в `.mrpack` |
| LambDynamicLights | 4.13.0+26.3 | release | собственная (Lambda License) | нет | Динамический свет — этап 9 |
| Sound Physics Remastered | fabric-1.5.4+26.3 | beta | GPL-3.0-only | нет | Окклюзия звука — этап 10 |

## Модули кода

Мод `polnoch`, пакет `dev.polnoch`. Наборы исходников (Loom `splitEnvironmentSourceSets` + `fabricApi.configureTests`):

| Набор | Путь | Что внутри |
| --- | --- | --- |
| main | `src/main/java`, `src/main/resources` | Общий код: работает и на клиенте, и на сервере. Данные `data/`, ассеты `assets/` |
| client | `src/client/java` | Только клиент: HUD, приём пакетов, рендер. Попадает в тот же jar |
| gametest | `src/gametest/java`, `src/gametest/resources` | Автотесты: отдельный мод `polnoch-test`, игрокам не поставляется |

| Пакет | Ответственность |
| --- | --- |
| `dev.polnoch.Polnoch` | Общая точка входа (`main`), порядок инициализации, логгер, `id()` |
| `dev.polnoch.registry` | Всё, что регистрируется в реестрах Minecraft. `PolnochRegistries.init()` — единый вход; группы по классам (`PolnochItems`) |
| `dev.polnoch.config` | `config/polnoch.json`: формат (`PolnochConfig`, Codec) и чтение/запись (`ConfigManager`) |
| `dev.polnoch.data` | Загрузчик JSON-контента: `ContentType`, `ContentManager`, `PolnochCodecs`, `Checks` |
| `dev.polnoch.data.balance` | Стартовые числа баланса (`BalanceDefinition`) |
| `dev.polnoch.net` | Версия сетевого протокола, регистрация и отправка пакетов |
| `dev.polnoch.debug` | Режим отладки сервера |
| `dev.polnoch.command` | Команда `/polnoch` |
| `dev.polnoch.client` | Клиентская точка входа, состояние с сервера, `hud` |
| `dev.polnoch.test` | Серверные GameTest и клиентский тест |

Дальше по дорожной карте добавятся `core`, `trial`, `objective`, `player`, `stealth`, `ai`, `enemy`, `item`, `module`,
`progression`, `map`, `hub`.

### Порядок инициализации

`Polnoch.onInitialize()`: конфиг → реестры → загрузчик контента → сеть → режим отладки → команды.
Конфиг первым, потому что его читают остальные. Клиент (`PolnochClient`) регистрирует приём пакетов и HUD.

## Реестры

| Id | Что | Где |
| --- | --- | --- |
| `polnoch:debug_marker` | Предмет «Отладочная метка» (стопка 1). Пока без действия; на этапе 12 станет инструментом разметки карт | `PolnochItems` |

Модель предмета — `assets/polnoch/items/debug_marker.json` → `models/item/debug_marker.json`; текстуру рисует `tools/gen_textures.py`.

## Конфиг `config/polnoch.json`

```json
{
  "schema_version": 1,
  "debug_on_start": false
}
```

| Ключ | Тип | По умолчанию | Смысл |
| --- | --- | --- | --- |
| `schema_version` | int | 1 | Версия формата; по ней делаются миграции |
| `debug_on_start` | bool | false | Включать ли режим отладки при старте сервера |

Поведение: нет файла — создаётся со всеми ключами. Сломанный JSON или неверный тип — ERROR в логе с причиной,
игра идёт на значениях по умолчанию, файл не трогается. Неизвестный ключ — WARN, ключ сохраняется. Нет части ключей
или старая схема — недостающее дописывается. Перечитывается командой `/polnoch reload`.

## Загрузчик JSON-контента

Каждый вид контента — это `ContentType<T>` с именем, Codec и валидатором. Файлы лежат в
`data/<namespace>/polnoch/<тип>/<путь>.json` мода или любого набора данных. Например, файл
`data/polnoch/polnoch/balance/default.json` даёт запись `polnoch:default` типа `balance`.
Двойное `polnoch` — это пространство имён плюс папка мода: так чужой набор данных может добавить
`data/mypack/polnoch/enemies/x.json`, и папки разных модов не пересекаются.

Загрузка идёт при старте сервера и при каждой перезагрузке данных (`/reload` или `/polnoch reload`)
через `SimpleReloadListener` Fabric API: чтение и разбор в фоне, подмена данных на главном потоке.

Проверки и ошибки:

1. Разбор JSON строгий (`StrictJsonParser`). Ошибка синтаксиса → `invalid JSON: ... line N column M`.
2. Структура: `PolnochCodecs.strict` отклоняет неизвестные поля и подсказывает похожее (`unknown field 'rnu' (did you mean 'run'?)`),
   отсутствующие поля называются по имени (`missing field 'sprint_seconds'`), к ошибке добавляется путь (`stamina: ...`).
3. Правила, которых нет в Codec (диапазоны, связи полей), — валидатор типа, сообщения вида
   `noise_radius.run: must be between 0 and 128, got -3`.

Сломанный файл пропускается, остальные загружаются. В лог — по строке ERROR на каждую проблему:
`Content error [balance] polnoch:default (data/polnoch/polnoch/balance/default.json): stamina: missing field 'sprint_seconds'`,
затем итог `Content loaded: balance=1 (0 errors)`. `ContentManager.lastReport()` хранит итог для команды и тестов.

Новый тип контента: запись-record с Codec на `PolnochCodecs.field/strict`, метод валидации на `Checks`,
одна строка `register(new ContentType<>(...))` в `ContentManager`, серверный GameTest.

### Тип `balance`

Стартовые числа баланса из Библии; соответствие таблицы и полей — в [BIBLE.md](BIBLE.md#где-это-в-коде).
Числа читаются как `double` (кроме счётчиков и процентов), чтобы их можно было подстраивать дробно.

## Сеть

| Что | Значение |
| --- | --- |
| Версия протокола | `PolnochNetwork.PROTOCOL_VERSION = 1` |
| Проверка | Fabric Mod Protocol API, протокол `polnoch:network`, требование `=1` с обеих сторон |
| Поведение | Клиент без мода или с другой версией не попадёт на сервер; экран отказа и список серверов показывают, чего не хватает |

Номер протокола поднимается при любом изменении состава или формата пакетов.

| Пакет | Направление | Фаза | Поля | Когда |
| --- | --- | --- | --- | --- |
| `polnoch:debug_state` (`DebugStatePayload`) | сервер → клиент | play | `enabled: bool` | При входе игрока и при каждом `/polnoch debug on/off` |

Пакеты регистрируются в `PolnochNetwork.init()`; отправка — через `PolnochNetwork.send/broadcast`, которые проверяют,
что клиент умеет принимать пакет.

## Команда `/polnoch`

| Команда | Права | Что делает |
| --- | --- | --- |
| `/polnoch`, `/polnoch version` | все | Версии мода, сетевого протокола, Minecraft и Fabric Loader |
| `/polnoch reload` | `polnoch:command/admin`, по умолчанию оператор уровня 2 | Перечитывает конфиг и весь контент, сообщает число записей и ошибок |
| `/polnoch debug [on\|off]` | то же | Показывает или переключает режим отладки для всего сервера |

Права проверяются через Fabric Permission API: моды прав могут выдать `polnoch:command/admin` без оператора.

## Клиент

- `ClientDebugState` — режим отладки, как его сообщил сервер; сбрасывается при выходе.
- `DebugHud` — плашка «ПОЛНОЧЬ · ОТЛАДКА» с версией мода и протокола в левом верхнем углу, пока включена отладка.

## Автотесты

| Тест | Где | Что проверяет |
| --- | --- | --- |
| `PolnochGameTests.modInitialized` | сервер | Мод инициализирован, предмет в реестре |
| `PolnochGameTests.balanceMatchesBible` | сервер | Файл баланса загружен без ошибок, все числа совпадают с Библией |
| `PolnochGameTests.invalidContentNamesTheField` | сервер | Пропущенное поле, опечатка, выход за диапазон, неверный тип и битый JSON дают понятные сообщения с именем поля |
| `PolnochGameTests.configParsing` | сервер | Конфиг: полный, пустой, битый, неверный тип, неизвестный ключ |
| `PolnochGameTests.networkProtocol` | сервер | Протокол зарегистрирован; своя версия принимается, соседние — нет |
| `PolnochGameTests.polnochCommand` | сервер | Дерево `/polnoch`, выполнение `version` и `debug on/off` |
| `PolnochClientGameTest` | клиент | Мир в одиночной игре: пакет отладки доходит до клиента, плашка видна, предмет в руке, `/polnoch reload` без ошибок; затем (кроме прогона со сборкой) вход на выделенный сервер с модом — проверка рукопожатия протокола. Скриншоты `polnoch-<вариант>-world.png` и `polnoch-<вариант>-dedicated-server.png` |

Клиентский тест запускается в «продакшен»-клиенте (Loom `ClientProductionRunTask`) — так же, как игру запускает лаунчер:
`runProductionClientGameTest` — наш мод и Fabric API; `runPackClientGameTest` — наш мод и все клиентские моды `.mrpack`.
Fabric API с Modrinth (тот, что получают игроки) не содержит модулей тестового фреймворка, поэтому прогон со сборкой
добавляет `fabric-gametest-api-v1` и `fabric-client-gametest-api-v1` из Maven той же версии Fabric API (конфигурация
`packGameTestMods`). Без них тест не стартует и игра стоит на экране первого запуска. Прогон со сборкой проверяет
только одиночный мир (`-Dpolnoch.test.dedicatedServer=false`): выделенный сервер теста работает внутри клиента со всеми
клиентскими модами, а e4mc роняет выделенный сервер 26.x. Выделенный сервер проверяют прогон без сборки и запуск
настоящего серверного пакета.
Перед запуском папка запуска очищается и в неё пишется `eula.txt`: тест поднимает выделенный сервер.

## CI и релиз

`.github/workflows/ci.yml` на каждый пуш, три job:

1. **build** — проверка обёртки Gradle; `tools/gen_textures.py --check` и `tools/check_lang.py`; `./gradlew build`
   (компиляция и серверные GameTest с JUnit-отчётом); `tools/check_logs.py` по логу GameTest. Артефакты: jar, логи, отчёт, превью текстур.
2. **client** — Xvfb и Mesa (Vulkan на процессоре); `runProductionClientGameTest`; проверка лога; скачивание клиентских модов
   сборки (`pack/build_pack.py --resolve-only`); `runPackClientGameTest`; проверка лога. Артефакты: скриншоты, логи.
3. **package** (после build) — `pack/build_pack.py` собирает `.mrpack` и серверный пакет из jar job build;
   `pack/smoke_server.py` запускает серверный пакет, ждёт `Done`, выполняет `polnoch version`, останавливает; проверка лога.
   Артефакты: `.mrpack`, lock-файл, серверный пакет, логи.

`tools/check_logs.py` валит прогон на любой строке ERROR/FATAL и на любом исключении; исключения из этого правила
перечислены в `tools/log-allowlist.txt`, у каждого — причина.

Кэши: `setup-gradle` хранит зависимости и обёртку Gradle, отдельный `actions/cache` — файлы Minecraft
(`~/.gradle/caches/fabric-loom`, ключ — хэш `gradle.properties`). Порядок важен: сначала `setup-gradle`, потом кэш
Minecraft. Иначе `setup-gradle` находит уже созданный `~/.gradle`, свой кэш не восстанавливает, и каждый прогон качает
зависимости с Maven Central заново. Maven Central отвечает загруженным раннерам 429 Too Many Requests; Gradle такие
запросы повторяет, а в `gradle.properties` попыток больше, чем по умолчанию: 6 вместо 3, с паузами 2–32 с.

Клиент в CI запускается через `tools/ci/client-test.sh`: Xvfb с 24-битным экраном, Mesa (OpenGL и Vulkan на процессоре),
звук OpenAL в режиме «без устройства» (`ALSOFT_DRIVERS=null`), сторож с дампом потоков и снимком экрана при зависании.
Под Xvfb игре не достаётся GLX-визуал, поэтому она работает на Vulkan (lavapipe). Скриншоты, превью текстур и снимки
сторожа печатаются в лог job (`tools/ci/print_images.py`): артефакты из песочницы Claude не скачиваются, а логи читаются через API.

`.github/workflows/release.yml` запускается кнопкой Actions → Release → Run workflow (версия, например `0.0.1`) или тегом
`vX.Y.Z`: весь CI (вызовом `ci.yml`), сверка версии с `mod_version`, проверка, что уже существующий тег указывает
на собранный коммит, заметки к релизу из `CHANGELOG.md` и состава сборки, публикация `.mrpack`, серверного пакета
и jar в GitHub Releases. По кнопке тег создаёт сам workflow; если релиз уже создан вручную на GitHub, файлы и заметки
добавляются в него, повторный запуск перезаливает файлы. Сессия Claude теги не пушит (прокси песочницы отвечает 403),
поэтому релиз запускает владелец.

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

## Инструменты `tools/`

| Файл | Что делает |
| --- | --- |
| `requirements.txt` | Pillow, numpy, scipy, nbtlib с закреплёнными версиями (Python 3.13) |
| `gen_textures.py` | Рисует текстуры (сейчас бирка `debug_marker` 16×16 и иконка мода 128×128), пишет превью `build/previews/textures.png`; `--check` сверяет пиксели с закоммиченными |
| `check_lang.py` | Одинаковые ключи и плейсхолдеры в `ru_ru`/`en_us`, ключи из кода существуют, у каждого предмета есть имя |
| `check_logs.py` | Ищет в логах игры ERROR, FATAL и исключения; обязательные строки; отчёты о падении |
| `release_notes.py` | Текст релиза из `CHANGELOG.md` и lock-файла сборки |
| `ci/client-test.sh` | Запуск клиентского теста в CI: Xvfb, сторож при зависании |
| `ci/print_images.py` | Печатает картинки в лог job и достаёт их обратно (`--extract`) |
| `polnoch_tools.py` | Общие пути и аннотации GitHub Actions |
