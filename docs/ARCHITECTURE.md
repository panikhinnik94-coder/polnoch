# Архитектура

Как устроен код, данные и сборка. Этот файл — оглавление: версии, моды, пакеты кода и порядок запуска; каждая
подсистема описана в своём файле папки [`architecture/`](architecture/) (таблица [«Подсистемы»](#подсистемы)).
Обновляется на каждом этапе, где меняется устройство кода: правится файл той подсистемы, которую этап изменил
(правило 4 из [ROADMAP.md](ROADMAP.md#общие-правила-каждого-этапа)). Замысел и числа — в [BIBLE.md](BIBLE.md),
правила оформления — в [CONVENTIONS.md](CONVENTIONS.md).

## Подсистемы

| Файл | Что внутри |
| --- | --- |
| [registries.md](architecture/registries.md) | Реестры: блоки, предметы, сущности, attachments, измерения; конфиг `config/polnoch.json` |
| [content.md](architecture/content.md) | Загрузчик JSON-контента: проверки и ошибки, типы `balance`, `enemy`, `behavior_tree`, `habit`, `consumable`, `module`, `loot` |
| [trial.md](architecture/trial.md) | Испытание: раунд и его машина состояний, подсистемы раунда и шина событий, запись раунда, бюджет тика, лобби, ловушки, павильоны, сессия игрока, цели, скрипт и режиссёр, формат файла испытания |
| [maps.md](architecture/maps.md) | Карты: шаблоны, пакет карты, граф комнат, генератор, проверки и метрики карты, редактор в игре |
| [body.md](architecture/body.md) | Тело испытуемого: стадии здоровья, выносливость, ходы, без сознания и подъём, позы и камера |
| [interactions.md](architecture/interactions.md) | Взаимодействия (удержание, подсказки), двери Института, метки команды |
| [stealth.md](architecture/stealth.md) | Скрытность: поле света, заметность, шаги и шум, укрытия, дыхание, что спрашивает ИИ, оверлей отладки |
| [enemies.md](architecture/enemies.md) | ИИ врагов: чувства, дерево поведения и состояния, путь, атаки, совместные действия, оверлей ИИ |
| [gear.md](architecture/gear.md) | Снаряжение: выбор и инвентарь раунда, ПНВ, расходники, модули, отмычка, лут |
| [network.md](architecture/network.md) | Сеть: версия протокола, пакеты, синхронизируемые attachments |
| [commands.md](architecture/commands.md) | Команда `/polnoch` и права |
| [client.md](architecture/client.md) | Клиент: панели HUD, экраны, клавиши, отрисовщики, клиентские mixin |
| [testing.md](architecture/testing.md) | Автотесты: серверные GameTest, клиентский тест, тестовые игроки и боты, эталонные скриншоты, тесты инструментов карт и ночные прогоны |
| [ci.md](architecture/ci.md) | CI и релиз, ночные прогоны ботов, сборка `.mrpack` и серверного пакета |
| [tools.md](architecture/tools.md) | Скрипты `tools/`: генераторы ассетов и карт, пакет карты, проверки, отчёт о раунде, сводка ночных прогонов |

Как всё связано, коротко. Сервер решает всё: `TrialManager` тикает раунды, раунд (`Round`) — свои подсистемы по
порядку (тела, зоны, цели, скрипт, режиссёр, метки, чувства, враги, снаряжение, ловушки, запись) и разбирает шину
событий. Враги видят и слышат через `Senses` и поле света (`LightField`), решают по своему дереву поведения
(`EnemyBrain`, дерево — JSON). Клиент получает состояние пакетами и синхронизируемыми attachments и только рисует
и шлёт ввод. Числа и контент — JSON в `data/<ns>/polnoch/`, перечитываются `/reload`.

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
| playerAnimator | нет сборки под 26.3 | — | — | нет | Оригинал (KosmX) не обновлён. Есть форк **Player Animation Library** 1.2.10 (beta, MIT). **Решение этапа 2: не берём.** Позам тела хватает правки углов частей модели после ванильной анимации (mixin `PlayerModelMixin`, см. «Тело испытуемого»): хромота, ползание без сознания, нырок при перелезании, подкат, руки к товарищу. Библиотека — только бета и лишняя зависимость у каждого игрока. Вернуться к ней, если понадобятся анимации по ключевым кадрам (жесты, эмоции хаба) |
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
| `dev.polnoch.core` | Общее для подсистем (этап 22): бюджет работы за тик (`TickBudget`) |
| `dev.polnoch.registry` | Всё, что регистрируется в реестрах Minecraft. `PolnochRegistries.init()` — единый вход; группы по классам (`PolnochItems`) |
| `dev.polnoch.config` | `config/polnoch.json`: формат (`PolnochConfig`, Codec) и чтение/запись (`ConfigManager`) |
| `dev.polnoch.data` | Загрузчик JSON-контента: `ContentType`, `ContentManager`, `PolnochCodecs`, `Checks` |
| `dev.polnoch.data.balance` | Стартовые числа баланса (`BalanceDefinition`) |
| `dev.polnoch.trial` | Раунды испытаний: `TrialManager` (все раунды сервера, события игроков), `Round` (машина состояний, участники, список подсистем), формат файла испытания `TrialDefinition`, `Rating`; с этапа 6 — комнаты лобби (`Lobby`) и ловушки раунда (`Traps`: растяжки); с этапа 22 — подсистема раунда (`RoundSystem`), шум (`RoundNoise`), объекты карты (`RoundObjects`), панель испытания (`RoundHud`), итоги (`RoundResults`), запись раунда (`RoundRecorder`); с этапа 15 — свет испытания по секциям и рубильники (`RoundPower`), вещи больницы (`RoundProps`); с этапа 7 — все ловушки Библии (`Traps`), камеры и операторы (`RoundCameras`), режиссёр угрозы и «ЭФИР» (`ThreatDirector`), сложность раунда (`DifficultyDefinition`) |
| `dev.polnoch.trial.instance` | Павильоны: пул измерений `InstancePool`, занятый павильон `TrialInstance`, установка и сброс карты пачками `BlockPlacer` |
| `dev.polnoch.trial.script` | Скрипт испытания: шина событий, триггеры, условия, действия, таймеры, триггер-зоны (`ZoneTracker`), режиссёр сцен (`Director`) |
| `dev.polnoch.objective` | Цели: этапы и задачи из JSON, восемь типов задач (с этапа 15 — лебёдка `CrankTask`), выбор мест по сиду (`SlotPicker`), `ObjectiveTracker` |
| `dev.polnoch.map` | Шаблоны карт (`MapTemplate`: блоки, точки появления, объекты, слоты, зоны, подсказки врагам, места растяжек, комнаты), `TrialMaps`; с этапа 12 — пакет карты (`MapPackage`: `map.json` и `blocks.bin`) и граф комнат (`RoomGraph`: области и проходы); карты из пакетов: `PolygonZero`, `WhiteWing` (этап 6), `WhiteBlock` (v0.2.0), `WhiteAnnex` (этап 12, генератор), `WhiteHospital` (этап 15, вся больница) |
| `dev.polnoch.player` | Роли игрока в раунде, снимок для возврата (`PlayerSnapshot`), привычки (`Habit` — id и слоты, `HabitDefinition` — файл привычки), числа, которые меняют привычки (`Stat`, `Stats`), Data Attachments |
| `dev.polnoch.body` | Тело испытуемого (этап 2): стадии здоровья, выносливость, без сознания и подъём (`Body`), состояние для клиентов (`BodyState`, `StaminaState`), планировщик ходов (`MotionPlanner`), позы (`BodyPoses`) |
| `dev.polnoch.interaction` | Взаимодействия с блоками и сущностями: удержание с кольцом, нажатие, подсказки, прерывание (`InteractionManager`, `Interaction`, `InteractionProvider`) |
| `dev.polnoch.door` | Двери Института: блок `InstituteDoorBlock`, чтение и смена дверей (`Doors`), что игрок делает с дверью (`DoorInteractions`) |
| `dev.polnoch.ping` | Метки команды (`Pings`, виды `PingKind`) |
| `dev.polnoch.stealth` | Скрытность (этап 3): заметность (`Exposure`), шаги, укрытия и дыхание игрока (`Concealment`, `StealthState`), поверхности (`Surface`), шум (`NoiseKind`, `Noise`) и его путь сквозь стены (`SoundField`; с этапа 12 на картах с графом — по комнатам, `RoomSound`), всё для ИИ (`Senses`); с этапа 22 — поле света раунда (`LightField`) |
| `dev.polnoch.stealth.block` | Укрытия и громкие полы: шкафчик (`LockerBlock`), ящик (`CrateBlock`), койка (`CotBlock`), слой на полу (`LayerBlock`: битое стекло, лужа); общий интерфейс `HidingBlock` |
| `dev.polnoch.enemy` | ИИ врагов (этап 4): описание врага из JSON (`EnemyDefinition`), тело (`EnemyEntity`), разум (`EnemyBrain`: чувства, память, переходы состояний, атаки; с этапа 22 решает дерево поведения — `BehaviorTree`, `BehaviorNode` и узлы-листья `PatrolNode`, `ChaseNode`…), свой поиск пути с дверями (`EnemyPaths`, с этапа 12 — сначала по графу комнат; `EnemyNavigator`), враги раунда и всё, что они делают вместе (`Enemies`: появление, тревога, раздача точек и укрытий, захват), укрытия, как их знает враг (`HidingSpot`); с этапа 15 — ведущий: лампа (`EnemyLamp`), листья «гасит свет» (`BreakerNode`) и «обход палат» (`WardRoundNode`) |
| `dev.polnoch.gear` | Снаряжение (этап 5): ПНВ, модуль, помутнение и отмычка игрока (`Gear`, состояние для клиента `GearState`), раскладка инвентаря раунда (`Kit`), выбор снаряжения (`Loadout`), модули раунда (`Modules`), лут (`Loot`, `LootTable`, блоки `LootContainerBlock`), мини-игра отмычки (`Lockpicking`), капкан (`SnareBlock`), файлы расходников и модулей (`ConsumableDefinition`, `ModuleDefinition`), время применения для клиента (`GearRules`), что игрок делает руками (`GearInteractions`) |
| `dev.polnoch.trap` | Блоки ловушек (этап 6): растяжка с бутылками (`TripwireBlock`); с этапа 7 — капкан (`BearTrapBlock`), газовый вентиль (`GasValveBlock`), сигнальная кукла (`SignalDollBlock`), колокольчик над дверью (`DoorBellBlock`), файл ловушки (`TrapDefinition`, виды `TrapKind`); что с ними происходит в раунде — `trial.Traps` |
| `dev.polnoch.camera` | Камеры наблюдения (этап 7): блок камеры (`CameraBlock`) и щиток с предохранителем (`CameraPanelBlock`); что с ними происходит в раунде — `trial.RoundCameras` |
| `dev.polnoch.prop` | Вещи больницы (этап 15): каталка (`GurneyBlock`, что с ней делают — `Gurneys`), стойка капельницы (`IvStandBlock`); что с ними происходит в раунде — `trial.RoundProps` |
| `dev.polnoch.entity` | Сущности мода: брошенная бутылка или кирпич (`ThrownDistraction`), баллончик «Тумана» и приманка «Сверчка» (`ThrownGadget`); с этапа 7 — глаз камеры для операторов (`CameraEye`) |
| `dev.polnoch.item` | Предметы с поведением: бросаемые бутылка и кирпич (`DistractionItem`), расходники, которые применяют удержанием (`ConsumableItem`), «Разметчик» редактора карт (`MarkerItem`, этап 12) |
| `dev.polnoch.editor` | Редактор карт в игре (этап 12): сессии правки в павильонах (`MapEditor`, `EditSession`), изменяемая разметка (`MapMarkup`), валидатор разметки на блоках (`MapValidator`), экспорт пакета |
| `dev.polnoch.mixin` | Mixin общего кода: `PlayerMixin` (поза и ход тела) |
| `dev.polnoch.net` | Версия сетевого протокола, регистрация и отправка пакетов |
| `dev.polnoch.debug` | Режим отладки сервера |
| `dev.polnoch.command` | Команда `/polnoch` и её ветки `trial`, `enemy`, `gear`, `lobby`, (этап 22) `light` и (этап 12) `map` |
| `dev.polnoch.client` | Клиентская точка входа, состояние с сервера; `hud` (панели), `body` (ходы, позы, камера), `interaction`, `ping`, `stealth`, `enemy` (отрисовка санитара и, с этапа 15, Доктора Шелеста, с этапа 7 — обликов санитара, Громилы, Слухача, Шептуна и Ползуна; данные оверлея ИИ, борьба в захвате), `gear` (клавиши снаряжения, отмычка, метки «Эха», экран выбора), `lobby` (клавиша и экран лобби), `atmosphere` (звуки здания, тёмные края экрана), `editor` (разметка редактора карт, этап 12), `broadcast` (плашка «ЭФИР» и вид оператора, этап 7), `mixin` (клиентские mixin) |
| `dev.polnoch.test` | Серверные GameTest и клиентский тест; боты, которые проходят раунд (`Bot`, этап 6; с этапа 12 — три манеры и ночные прогоны `NightlyGameTests`); `test.mixin` — mixin только для тестов |

Дальше по дорожной карте добавятся `progression`, `hub`; ведущие (этапы 15–19) встанут в `enemy` рядом с санитаром:
новый враг — это файл `enemy`, дерево поведения в JSON и, если нужно новое умение, новый лист дерева.

### Порядок инициализации

`Polnoch.onInitialize()`: конфиг → реестры (блоки, предметы, сущности) → Data Attachments → загрузчик контента →
сеть → режим отладки → взаимодействия (`InteractionManager.init`) → испытания (`TrialManager.init`, подписка на события
сервера и игроков; регистрирует свой поставщик взаимодействий первым) → снаряжение (поставщик `GearInteractions`: лут,
отмычка, шокер) → двери (поставщик `DoorInteractions`) → редактор карт (`MapEditor.init`, этап 12) → команды.
Клиент (`PolnochClient`): приём пакетов → тело (`ClientBody`) → взаимодействия → метки → скрытность (`ClientStealth`, клавиша
дыхания) → враги (`ClientEnemies`) → снаряжение (`ClientGear`: клавиши N, R, K) → отрисовщики брошенных предметов,
приманок и санитара → панели HUD. С этапа 6 после снаряжения идут лобби (`ClientLobby`, клавиша J) и атмосфера
(`ClientAtmosphere`), с этапа 12 — разметка редактора (`ClientMapEditor`, панель `MapEditorHud` перед экраном итогов), последней панелью — экран итогов (`ResultsHud`).
Конфиг первым, потому что его читают остальные. Клиент (`PolnochClient`) регистрирует приём пакетов и HUD.
