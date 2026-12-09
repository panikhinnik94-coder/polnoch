# Реестры и конфиг

*Часть описания [архитектуры](../ARCHITECTURE.md).*

## Реестры

| Id | Что | Где |
| --- | --- | --- |
| `polnoch:debug_marker` | Предмет «Отладочная метка» (стопка 1). Пока без действия; на этапе 12 станет инструментом разметки карт | `PolnochItems` |
| `polnoch:fuse` | Предмет «Предохранитель» (стопка 16): ключевой предмет задач «собрать» и «доставить» на Полигоне-0 | `PolnochItems` |
| `polnoch:keycard` | Предмет «Ключ-карта» (стопка 1): открывает двери с картридером | `PolnochItems` |
| `polnoch:door` | Блок «Дверь Института» (`InstituteDoorBlock`) и его предмет (две клетки в высоту, как ванильная дверь) | `PolnochBlocks`, `PolnochItems` |
| `polnoch:locker` | Блок «Шкафчик» (`LockerBlock`, две клетки, как дверь) и его предмет: укрытие, вид сквозь жалюзи | `PolnochBlocks`, `PolnochItems` |
| `polnoch:crate` | Блок «Ящик» (`CrateBlock`): укрытие лёжа, вид между досок | то же |
| `polnoch:cot` | Блок «Койка» (`CotBlock`): каркас на ножках в 10 px от пола, под ней прячутся ползком | то же |
| `polnoch:broken_glass`, `polnoch:puddle` | Блоки «Битое стекло» и «Лужа» (`LayerBlock`): слой в 1 px без столкновения, громкие шаги | то же |
| `polnoch:floor_grate` | Блок «Решётка»: стальной пол, громкие шаги (тег `polnoch:surface/metal`) | то же |
| `polnoch:bottle`, `polnoch:brick` | Предметы «Бутылка» и «Кирпич» (`DistractionItem`, стопка 4): бросок правым кликом | `PolnochItems` |
| `polnoch:thrown_item` | Сущность брошенной бутылки или кирпича (`ThrownDistraction`); клиент рисует её предметом (`ThrownItemRenderer`) | `PolnochEntities` |
| `polnoch:orderly` | Сущность врага (`EnemyEntity`, этап 4): санитар ростом 1,95 бл. С этапа 8 носит свою модель, анимации и текстуры (`assets/polnoch/bodies/orderly.json`, `EnemyRenderer`). Не умирает, не отлетает, не исчезает и не сохраняется с миром; какой это враг (`polnoch:orderly`…), пишется в его данные | `PolnochEntities` |
| `polnoch:shelest`, `brute`, `listener`, `crawler`, `whisperer` | Тела врагов этапов 15 и 7 — та же `EnemyEntity` своего размера (`PolnochEntities.enemyBody`) | `PolnochEntities` |
| `polnoch:stoker`, `librarian`, `machinist`, `huntsman`, `hound` | Этап 8: тела ведущих этапов 16–19 — Кочегара (0,9 × 1,95 бл.), Библиотекарши, Машиниста, Егеря — и собаки Егеря (0,7 × 0,9 бл.). Модели и анимации готовы, поведение придёт с их зонами | `PolnochEntities` |
| `polnoch:enemy.step`, `step_heavy`, `step_iron`, `step_soft`, `step_boot`, `skitter`, `paw`, `creak`, `bones`, `clang`, `swish`, `cloth`, `sniff`, `growl`, `hiss` | Этап 8: звуковые события анимаций врагов (шаги, суставы, удары, взмахи, ткань, нюх, рык, шипение) с субтитрами; каждое — звук игры с другим тоном (`assets/polnoch/sounds.json`), свои звуки — этап 10 | `PolnochSounds` |
| `polnoch:bandage`, `syringe`, `antidote`, `battery` | Расходники «Бинт», «Шприц-стимулятор», «Антидот», «Батарейка» (`ConsumableItem`, этап 5): применяются удержанием ПКМ, с анимацией (бинт — как кисть, шприц — как трезубец, антидот — пьют, батарейка — как щит) и звуком | `PolnochItems` |
| `polnoch:lockpick`, `polnoch:shocker` | «Отмычка» и «Шокер-кастет»: сами ничего не делают, их ищет `GearInteractions` у игрока, кликнувшего по запертой двери или врагу | `PolnochItems` |
| `polnoch:smoke_canister`, `polnoch:cricket` | Баллончик «Тумана» и приманка «Сверчка»: только вид летящего `polnoch:gadget` | `PolnochItems` |
| `polnoch:supply_box`, `nightstand`, `medicine_cabinet` | Блоки лута (`LootContainerBlock`, свойства `facing`, `open`): ящик снабжения, тумбочка, аптечка на стене; открытые — после обыска. И их предметы | `PolnochBlocks`, `PolnochItems` |
| `polnoch:strongbox` | «Железный ящик» (`StrongboxBlock`, ещё свойство `locked`, v0.2.0): контейнер лута с навесным замком под отмычку. И его предмет | `PolnochBlocks`, `PolnochItems` |
| `polnoch:cracked_brick` | «Надколотый кирпич» (v0.2.0): то, что остаётся от кирпича, попавшего во врага; бросается ещё раз | `PolnochItems` |
| `polnoch:snare` | Блок «Капкан» (`SnareBlock`): без столкновения, ломается сразу; ставит модуль | то же |
| `polnoch:gadget` | Сущность брошенного баллончика или приманки (`ThrownGadget`, 0,3 бл.): летит, отскакивает от стен до двух раз, ложится; клиент рисует её предметом | `PolnochEntities` |
| `polnoch:gear` | Data Attachment игрока в раунде: ПНВ и заряд, мерцание, модуль, уровень, заряды и перезарядка, слоты, помутнение (`GearState`; таймеры с шагом 10 тиков, чтобы не слать изменения каждый тик). Синхронизируется только владельцу; не сохраняется | `PolnochAttachments` |
| `polnoch:surface/carpet`, `metal`, `glass` | Теги блоков (`data/polnoch/tags/block/surface/`): по ним шаги тише или громче | данные |
| `polnoch:stealth` | Data Attachment игрока в раунде: заметность, свет, дыхание, враг рядом, последний шум (`StealthState`). Синхронизируется только владельцу; не сохраняется | `PolnochAttachments` |
| `polnoch:body` | Data Attachment игрока в раунде: стадия, ход, таймер без сознания, кто поднимает, груз, укрытие (`BodyState`). Синхронизируется всем, кто видит игрока; не сохраняется | `PolnochAttachments` |
| `polnoch:stamina` | Data Attachment игрока в раунде: выносливость и истощение (`StaminaState`). Синхронизируется только владельцу; не сохраняется | `PolnochAttachments` |
| `polnoch:return_point` | Data Attachment игрока: снимок до испытания (`PlayerSnapshot`). Сохраняется с игроком и переживает смерть | `PolnochAttachments` |
| `polnoch:instance_area` | Data Attachment измерения-павильона: рамка блоков, которые занимала прошлая карта. Сохраняется с миром | `PolnochAttachments` |
| `polnoch:trial` | Тип измерения павильонов (`data/polnoch/dimension_type/trial.json`): без неба и солнечного света, без погоды и смены дня, потолок, чёрный туман | данные |
| `polnoch:instance_0` … `instance_7` | Измерения-павильоны (`data/polnoch/dimension/instance_N.json`): плоский генератор без слоёв, биом `the_void` — пустота | данные |

Модели предметов — `assets/polnoch/items/<id>.json` → `models/item/<id>.json`; состояния и модели блоков, модели
предметов пишет `tools/gen_models.py`, текстуры рисует `tools/gen_textures.py`. Модели, анимации, текстуры и тела
врагов (этап 8) пишет `tools/gen_entities.py` (см. [client.md](client.md#модели-врагов)).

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
