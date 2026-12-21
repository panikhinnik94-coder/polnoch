# Загрузчик JSON-контента

*Часть описания [архитектуры](../ARCHITECTURE.md).*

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
затем итог `Content loaded: balance=1, trial=6, enemy=6, behavior_tree=6, habit=12, consumable=9, module=6, loot=8, trap=10, difficulty=3, zone_set=2 (0 errors)` (с этапа 23 — наборы зон `zone_set`, см. [maps.md](maps.md#набор-зоны-и-отделка))
(с этапа 7: шесть испытаний — Полигон-0, малое крыло, корпус v0.2, флигель генератора, больница и «Зверинец»; шесть
врагов и их деревьев; пять ловушек и три сложности; у сервера GameTest с тестовым набором данных — `enemy=8,
behavior_tree=8`). `ContentManager.lastReport()` хранит итог для команды и тестов.

Новый тип контента: запись-record с Codec на `PolnochCodecs.field/strict`, метод валидации на `Checks`,
одна строка `register(new ContentType<>(...))` в `ContentManager`, серверный GameTest.

## Тип `balance`

Стартовые числа баланса из Библии; соответствие таблицы и полей — в [BIBLE.md](../BIBLE.md#где-это-в-коде).
Числа читаются как `double` (кроме счётчиков и процентов), чтобы их можно было подстраивать дробно.

## Тип `enemy`

Этап 4. Враг описан файлом `data/<ns>/polnoch/enemy/<id>.json`; первый — `polnoch:orderly` (санитар), с этапа 15 —
`polnoch:shelest` (Доктор Шелест, ведущий «Корпуса «Белый»»). Числа — в [BIBLE.md](../BIBLE.md) (таблицы «Числа
врагов» и «Числа Доктора Шелеста»); поля:

| Группа | Поля | Смысл |
| --- | --- | --- |
| — | `name` | Ключ имени для игрока (`entity.polnoch.orderly`) |
| `senses` | `sight_multiplier`, `field_of_view`, `touch_range`, `hearing_multiplier`, `hearing_threshold` | × дальности, с которой видна заметность игрока; полный угол конуса, °; «чует» вплотную в любую сторону, бл.; × силы шума; тише порога — не слышит |
| `speeds` | `patrol`, `search`, `chase` | Скорость, бл./с: патруль, проверка и поиск, погоня (и тревога) |
| `suspicion` | `alert`, `investigate`, `alert_seconds`, `forget_seconds` | Интерес, с которого останавливается и смотрит; с которого идёт проверить; сколько смотрит; за сколько гаснет полоса обнаружения без новых сведений |
| `memory` | `chase_seconds`, `lose_seconds`, `search_seconds`, `search_radius`, `hiding_spots` | Сколько гонится вслепую до «потери цели»; через сколько без сведений теряет цель; сколько ищет; радиус поиска; сколько укрытий обыскивает |
| `doors` | `open_seconds`, `break_seconds` | Открыть дверь руками; выбить доски |
| `attacks` | `reach`, `windup_seconds`, `hit_damage_percent`, `hit_cooldown_seconds`, `grab_cooldown_seconds`, `grab_seconds`, `struggle_per_press`, `throw_speed`, `throw_damage_percent`, `stun_seconds`; необязательные `grab_respite_seconds`, `hit_respite_seconds` (v0.2.0, по умолчанию 0) | Удар и захват: досягаемость, замах, урон удара в % полного здоровья, пауза между ударами и захватами, время вырваться, доля за нажатие, скорость и урон броска, оглушение; передышка игрока после захвата и после удара — от всех врагов сразу |
| `behavior` (необязательно) | `opens_doors`, `breaks_boards`, `searches_hiding_spots`, `shouts`, `follows_blood`, `grabs` | Что враг делает вообще; всё по умолчанию `true` |
| — | `shout_radius`, `patrol_pause_seconds` | Радиус крика тревоги; остановка на точке маршрута |
| — | `voice` (необязательно, этап 10) | Голос врага — говорящий с местом из каталога звуков (`orderly`, `shelest`, `brute`, `listener`, `crawler`, `whisperer`): враг произносит реплики `<голос>.<повод>` оттуда, где стоит. Без поля враг молчит; голоса нет в каталоге — файл врага сломан ([sound.md](sound.md#голоса)) |
| — | `tree` (необязательно, этап 22) | Дерево поведения врага — запись типа `behavior_tree`; по умолчанию `polnoch:orderly`. Дерева с таким id не загружено — файл врага сломан и пропускается: `tree: behavior tree 'polnoch:x' is not loaded (trees: [...])` |
| `senses` (этап 15) | `dark_hearing_multiplier` (необязательно, 1) | × силы шума, сделанного в темноте (свет не выше `visibility.dark_light_threshold` баланса) |
| — | `body` (необязательно, этап 15) | Тело в мире: `polnoch:orderly` (по умолчанию) или `polnoch:shelest` |
| `lamp` (необязательно, этап 15) | `level`, `range`, `half_angle`, `block_light` (0) | Лампа ведущего: свет луча (1–15), дальность, бл., полуугол конуса, °; свет блоков вокруг головки лампы (0 — нет). См. [enemies.md](enemies.md#ведущий-доктор-шелест) |

Валидатор проверяет диапазоны и связи (`suspicion.alert` ≤ `investigate`, `memory.chase_seconds` ≤ `lose_seconds`);
ошибки, как у других типов: `memory.chase_seconds: must not be greater than memory.lose_seconds`.

## Тип `behavior_tree`

Этап 22. Дерево поведения врага: `data/<ns>/polnoch/behavior_tree/<имя>.json`, `{"root": {...}}`; первое —
`polnoch:orderly`, дерево санитара. Узлы, их поля и правила дерева — в [enemies.md](enemies.md#дерево-поведения).
Ошибки называют путь узла: `root.children[3].lead_seconds: must be between 0 and 5, got 9`,
`root.children[9].blood_range: is not used by node 'patrol'`, `root: a tree needs the node 'patrol'`.

## Типы `trap` и `difficulty`

Этап 7.

- `trap/<вид>.json` (`trap.TrapDefinition`): `kind` (`bear_trap`, `gas`, `doll`, `bell`, `firecracker`) и числа вида —
  `noise`, `range`, `crouch_range`, `radius`, `damage_percent`, `hold_seconds`, `lockpick_seconds`, `seconds`,
  `cloud_seconds`, `stun_seconds`, `cooldown_seconds` (v0.5.1 — `self_release_seconds`, `struggle_noise`,
  `hands_seconds`; v0.6.5 — `enemy_seconds`: сколько капкан держит врага, сколько враг, глотнувший газа, идёт медленно).
  Какие поля нужны какому виду — в описании класса; нужного нет —
  `hold_seconds: a gas needs hold_seconds`, лишнее — `range: is not used by a bell`. Числа — в [BIBLE.md](../BIBLE.md)
  («Числа ловушек»), устройство — в [trial.md](trial.md#ловушки-этапа-7).
- `difficulty/<id>.json` (`trial.DifficultyDefinition`): `name` (ключ lang), `enemies` (`extra`, `speed`, `sight`,
  `hearing`), `traps` (множитель), `director` (`max_extra`, `tension`), `loot` (`easy`, `normal`, `hard`; нет — пулы
  испытания). Мод несёт `polnoch:easy`, `polnoch:normal`, `polnoch:hard`; раунд без загруженного файла сложности
  играет испытание как есть (`DifficultyDefinition.PLAIN`).

## Тип `zone_set`

Этап 23. `zone_set/<зона>.json` (`institute.ZoneSet`): `maps` (карты набора, хотя бы одна), `palette` (роль → состояние
блока в записи команд, порядок сохраняется: в нём редактор раздаёт палитру; роль — строчные буквы, цифры и `_`),
`wear` (`worn`, `ruined` — доли от 0 до 1, вместе не больше 1). Мод несёт `polnoch:white` и `polnoch:polygon`, с этапа
16 — `polnoch:rust` (цех: кирпич, листовое железо, чугунные плиты, конвейеры, топки), с этапа 17 — `polnoch:silence`
(архив: дуб, стена хранилища, паркет, стеллажи); как ими строятся и отделываются карты —
[maps.md](maps.md#набор-зоны-и-отделка).

Поля врага этапа 7 (`enemy`): `look` (облик: `white`, `rust`, `silence`, `depth`, `pines`), `steal`
(`battery_percent`, `min_battery_percent`), `senses.voice_multiplier`, `attacks.stun_slow_factor`, в `behavior` —
`wide`, `breaks_hiding_spots`, `climbs` (только у тела `polnoch:crawler`, и у него обязательно), `drags`; тела —
`polnoch:brute`, `polnoch:listener`, `polnoch:crawler`, `polnoch:whisperer`. Поле испытания `threat` — ловушки по видам
(`traps.<вид>`: `base`, `per_player`, `max`) и режиссёр (`director`: `enemies`, `max_extra`, `lull_seconds`,
`peak_seconds`, `relax_seconds`, `spawn_distance`); у врага списка испытания — необязательный `look`.

Этап 16: в `behavior` врага — `hears_pipes` (слышит удары по трубам откуда угодно) и `embers` (оставляет горящие угли),
у Кочегара (`polnoch:stoker`, тело `polnoch:stoker`) оба; лист дерева `vent` (`cooldown_seconds`). Задачи испытания
`haul`, `crane`, `signal` ([trial.md](trial.md#цели)); в `balance` — радиусы шумов `noise_radius.pipe` (8)
и `noise_radius.bucket` (10). Лут цеха — `loot/rust/*.json` (как у больницы, в ящиках снабжения кирпичей и батареек
чуть больше).

Этап 17: в `behavior` врага — `hears_silence` (полная шкала тишины зовёт его с любого места карты, а его шаг на обходе
зависит от неё) — у Библиотекарши (`polnoch:librarian`); её же лист дерева `scatter` (`cooldown_seconds`). Ловушка
`trap/noise_book.json` (`noise`, `hold_seconds`). Задачи испытания `catalog`, `shelves`, `post`, действия скрипта
`silence`, `collapse`, `stacks`, группа мест у `enemy_hunt` ([trial.md](trial.md#цели)); в `balance` — радиусы шумов
`noise_radius.creak` (12), `drawer` (10), `stacks` (18), `collapse` (24), `post` (24). Лут архива — `loot/silence/*.json`:
бутылок и кирпичей — приманок для слепой — больше, батареек меньше.

## Типы `habit`, `consumable`, `module`, `loot`

Этап 5; числа — в [BIBLE.md](../BIBLE.md) (таблица «Числа снаряжения»), устройство — в разделе [«Снаряжение»](gear.md#снаряжение).

| Тип | Файл | Поля |
| --- | --- | --- |
| `habit` | `habit/<id>.json` | `name`, `description` (ключи lang), `modifiers`: `[{"stat": "search_time", "multiply": 0.6}]` или `{"stat": "consumable_slots", "add": 1}`. Числа (`player.Stat`): множители `sprint_time`, `step_noise`, `breath_time`, `revive_time`, `vault_time`, `dark_visibility`, `night_vision_drain`, `lockpick_zone`, `search_time`, `search_noise`, `clouding_time`; счётчики `consumable_slots`, `self_revives` |
| `consumable` | `consumable/<id>.json`, id = id предмета | `effect` (`heal`, `cure`, `battery`, `throw`, `stun`, `lockpick`), `use_seconds`, `stack` (сколько в ячейке), `noise`; у `heal` — `heal_stages`, у `stun` — `stun_seconds` и `reach`, у `throw` — необязательное `stun_seconds` (v0.2.0: оглушение врага, в которого попали); `loadout` (v0.2.0, по умолчанию `true`) — можно ли взять предмет с собой при выборе снаряжения. Лишнее для эффекта поле — ошибка |
| `module` | `module/<id>.json` | `name`, `description`, `effect` (`spark`, `vigor`, `echo`, `fog`, `cricket`, `snare`) и ровно 4 `levels` — база и три улучшения, каждое целиком: `cooldown_seconds`, `charges` (по умолчанию 1) и поля эффекта (`range`, `angle`, `radius`, `seconds`, `noise`, `heal_stages`, `speed_percent`, `slow_percent`, `throw_speed`, `interval_seconds`), `perks` — что открывает улучшение (`revive`, `cure_clouding`, `show_traps`, `team`, `silent`, `voice`, `hidden`; у каждого эффекта свои). Валидатор требует поля своего эффекта и запрещает чужие |
| `loot` | `loot/<зона>/<контейнер>.json` | `search_seconds`, `noise`, `pools` — по пулу на каждую сложность (`easy`, `normal`, `hard`): `rolls {min, max}`, `empty_weight` и `entries [{item, weight, count}]`; предмет должен быть в реестре |

Испытание называет свои таблицы в поле `loot` (см. формат файла испытания).
