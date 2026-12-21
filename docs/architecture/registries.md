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
| `polnoch:stoker`, `librarian`, `machinist`, `huntsman`, `hound` | Этап 8: тела ведущих этапов 16–19 — Кочегара (0,9 × 1,95 бл.), Библиотекарши, Машиниста, Егеря — и собаки Егеря (0,7 × 0,9 бл.). Модели и анимации готовы; поведение Кочегара — с этапа 16 (`enemy/stoker.json`), остальных придёт с их зонами | `PolnochEntities` |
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
| `polnoch:surface/carpet`, `metal`, `glass` | Теги блоков (`data/polnoch/tags/block/surface/`): по ним шаги тише или громче. С этапа 23 ещё `linoleum` (тише, ×0,75) и `tile` (звонче, ×1,25); в `metal` — стальной пол, в `carpet` — дорожка | данные |
| `polnoch:painted_wall`, `tiled_wall`, `plaster_wall`, `concrete_wall` | Этап 23, пакет `institute`: стены Института. Крашеная (`PaintedWallBlock`: `paint` green/ochre/blue/gray, `part` low/band/high — панель с плинтусом, полоса на 1,5 м, побелка; `wear` intact/worn/ruined; поставленная на крашеную берёт её краску и следующую часть), плиточная, штукатурка, бетон (`WornBlock`: `wear`) | `PolnochBlocks`, `PolnochItems` |
| `polnoch:linoleum`, `floor_tile`, `terrazzo`, `concrete_floor`, `steel_floor` | Полы Института (`wear`; линолеум ещё `color` brown/gray): сверху пол, снизу — побелённый потолок комнаты под ним, сбоку бетон. Звук шага — по материалу (`polnoch:step.linoleum`, `step.tile`; сталь — как решётка) | то же |
| `polnoch:ceiling_panel` | Панель подвесного потолка (`CeilingPanelBlock`, `wear`): пластина в верхнем пиксельном слое, без столкновения, свет снизу не пропускает вверх | то же |
| `polnoch:lamp`, `polnoch:signal_lamp` | Лампа Института (`LampBlock`: `kind` tube/plafond/panel/alarm, `axis`, `power` bright 15/normal 12/soft 10/dim 8/faint 4, `lit`; без столкновения, светится) и сигнальная лампа щитка (`SignalLampBlock`: `lit`, свет 10). Питание, мерцание и аварийный свет — как у медных ламп раньше: по свойству `lit` | то же |
| `polnoch:radiator`, `pipes`, `vent_grille`, `wall_fixture`, `window`, `code_plate` | Детали: чугунный радиатор (`WallDecorBlock`, у стены, стоит на пути), трубы и решётка вентиляции (без столкновения), выключатель, розетка, звонок, часы (`WallFixtureBlock`: `kind`, `facing`), окно (`WindowBlock`: `kind` painted/boarded, `part`), цветная плашка кодового замка (`CodePlateBlock`: `color`) | то же |
| `polnoch:floor_mark`, `wall_mark`, `cladding` | Следы на полу (`mark` dirt/stain/drag/scratches/debris/papers) и на стене (drip/crack/damp/soot/scratches), без столкновения; облицовка (`CladdingBlock`: `material` tile/plaster/concrete, `wear`, `mark` none/damp/drip/crack, стороны `north`…`west` — пластина на стене с той стороны) | то же |
| `polnoch:sign`, `poster` | Табличка (`SignBlock`: `text` — 17 эмалевых и 2 записки карандашом, `part` 0–4 — блок длинного текста, `facing`) и плакат 2×2 (`PosterBlock`: `kind` quiet/rules/rounds/safe, `part` 0–3) | то же |
| `polnoch:curtain` (v0.6.5) | Занавеска или простыня (`prop.CurtainBlock`): ткань в два блока вдоль `axis`, `half`, `cloth` (`curtain` — зелёная на карнизе, `sheet` — простыня на верёвке с прищепками), `parted` (раздвинута: собрана у краёв). Формы столкновения нет; форма для глаза — ткань (`CurtainBlock.sight`, `stealth.Sight`) | модели `institute/curtain_<cloth>_<half>[_parted]`, текстуры — `tools/gen_env_textures.py` |
| `polnoch:table`, `desk`, `counter`, `operating_table`, `shelf`, `steel_cabinet`, `screen`, `bench`, `rug`, `bucket`, `drum`, `bars`, `step`, `fallen_gurney` | Мебель Института: стол на ножках, письменный стол, стойка, операционный стол, стеллаж и стальной шкаф (`TallFurnitureBlock`: две клетки, `half`), ширма (`ScreenBlock`: полный блок — стенка ниши, `axis`, `half`), скамья (полблока), ковровая дорожка (`RugBlock`: `color`, `axis`), ведро, бочка (груз задачи «отнести»), решётка, ступень-полублок (`SlabBlock`), опрокинутая каталка (модель каталки на боку) | то же |
| `polnoch:brick_wall`, `sheet_wall`, `cast_iron_floor` (этап 16) | Стены и пол цеха (`WornBlock`: `wear`): кирпич, клёпаное листовое железо, чугунные плиты пола (звенят, тег `polnoch:surface/metal`) — набор зоны `polnoch:rust` | `PolnochBlocks`, `PolnochItems`; текстуры — `tools/gen_env_textures.py` |
| `polnoch:boiler`, `cupola` (этап 16) | Топки (`foundry.FurnaceBlock`: `facing`, `lit` — свет 11 и огонь за дверцей): котёл котельной и вагранка литейки. Горящая — жар-зона перед фронтом (`RoundFoundry`) | `PolnochBlocks`, `PolnochItems`; модели и текстуры — `tools/foundry_art.py` |
| `polnoch:conveyor` (этап 16) | Лента конвейера в полу (`ConveyorBlock`: `facing` — куда везёт, `running`); идущая везёт игроков (клиент) и предметы (сервер) | то же |
| `polnoch:mold_part`, `crane_hook` (этап 16) | Опока литейной формы — груз крана (`MoldPartBlock`) и крюк крана (`CraneHookBlock`) — висит над грузом, который везёт | то же |
| `polnoch:steam_valve`, `steam` (этап 16) | Паровой клапан на стене (`SteamValveBlock`: `facing`, `open`) и клетка облака пара (`SteamBlock`: без столкновения и выпадения, заменяемая, полупрозрачная анимированная текстура; глаз раунда сквозь неё не видит — `stealth.Sight`) | то же |
| `polnoch:embers`, `slag`, `ladle`, `coal_heap` (этап 16) | Горящие угли от кочерги Кочегара (`EmbersBlock`: `age` 0–2, свет по возрасту), шлак на полу (`SlagBlock`, светится), разливочный ковш (`LadleBlock`: `facing`, `full` — металл светится), куча угля в полблока | то же |
| `polnoch:coal_bucket`, `cast_key` (этап 16) | Предметы задач цеха: ведро угля (задача `haul`, стопка 1) и отлитый ключ шлюза (стопка 1) | `PolnochItems`; текстуры — `tools/foundry_art.py` |
| `polnoch:oak_panel`, `vault_wall`, `parquet` (этап 17) | Стены и пол архива (`WornBlock`: `wear`): дубовая панель, стена хранилища; паркет (`archive.ParquetBlock`) — ещё и `creaky`: светлая приподнятая половица, которая скрипит под ногой (`RoundArchive`) — набор зоны `polnoch:silence` | `PolnochBlocks`, `PolnochItems`; текстуры — `tools/gen_env_textures.py` |
| `polnoch:stack_shelf`, `shelf_rubble` (этап 17) | Стеллаж с делами (`archive.StackShelfBlock`: `axis`, `fill` folders/boxes/books/empty, `cracked` — упадёт от грохота) и то, что лежит в проходе после обвала (полный блок) | `PolnochBlocks`, `PolnochItems`; модели и текстуры — `tools/archive_art.py` |
| `polnoch:mobile_shelf` (этап 17) | Передвижной стеллаж (`archive.MobileShelfBlock`: `row` — номер на торце, `end` none/north/south — торец со штурвалом, `case` none/west/east — дело с красным ярлыком торчит из полки) | то же |
| `polnoch:card_cabinet`, `post_station`, `post_tube` (этап 17) | Каталожный шкаф (`CardCabinetBlock`: `facing`, `plate` 0–5 — ярлык букв, `open`), станция пневмопочты в два блока (`PostStationBlock`: `facing`, `half`, `ready` — зелёная лампа) и труба (`PostTubeBlock`: `axis`, без столкновения) | то же |
| `polnoch:reading_lamp` (этап 17) | Читальная лампа с зелёным абажуром (`ReadingLampBlock`: `lit`, свет 10): стоит на столе, зажигается кликом | то же |
| `polnoch:noise_book` (этап 17) | Книга-шумелка (`trap.NoiseBookBlock`: `facing`, `sprung`): раскрытая книга на полу, без столкновения; ловушка `noise_book` | то же |
| `polnoch:typewriter`, `globe`, `bust`, `book_cart`, `microfilm_reader`, `paper_stack`, `newspaper_rack`, `flat_file` (этап 17) | Обстановка архива (`archive.ArchiveThingBlock`: `facing`, своя форма у каждой) | то же |
| `polnoch:request_slip`, `case_file` (этап 17) | Предметы задач архива: читательское требование (лежит блоком `task_item`) и дело с красным ярлыком (стопка 4, ключевой предмет) | `PolnochItems`; текстуры — `tools/archive_art.py` |
| `polnoch:map_allowed` | Тег блоков (этап 23, `data/polnoch/tags/block/map_allowed.json`): ванильные блоки, которые можно ставить в карту, — функциональные (рубильник, кнопка, пюпитр, наблюдатель, точило-лебёдка, нотный блок, лестница, нажимные плиты, стойка для зелий, проигрыватель, цветочный горшок); остальное — блоки набора зоны | данные |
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
