# Состояние проекта

*Обновлено 4 декабря 2026 после этапа 0. Каждая сессия читает этот файл первым.*

## Коротко

Этап 0 «Фундамент» готов: CI полностью зелёный, вышел [релиз v0.0.1](https://github.com/panikhinnik94-coder/polnoch/releases/tag/v0.0.1) (`.mrpack`, серверный пакет, jar).
Геймплея ещё нет. Осталась твоя ручная проверка: поставить `.mrpack` в Modrinth App и запустить игру
(чек-лист — [PLAYTEST.md](PLAYTEST.md#этап-0--v001-сборка-ставится-и-запускается)).

Релизы запускает владелец: [Actions → Release](https://github.com/panikhinnik94-coder/polnoch/actions/workflows/release.yml)
→ «Run workflow» → версия. Тег создаёт сам workflow: сессия Claude теги не пушит (прокси песочницы отвечает 403).

Следующий этап — 1 «Ядро испытания».

## Сделано на этапе 0

- Версии сверены 4 декабря 2026 и закреплены в `gradle.properties`: Minecraft 26.3 (26.4 пока только rc-1), Java 25,
  Fabric Loader 0.20.1, Fabric API 0.168.0+26.3, Loom 1.19.7, Gradle 9.8.2. Наличие всех модов из таблицы «Решение по модам»
  проверено, их версии под 26.3 тоже закреплены ([ARCHITECTURE.md](ARCHITECTURE.md#решение-по-модам-проверка-наличия-под-263)).
- Gradle-проект с наборами исходников main, client, gametest.
- Каркас мода: точки входа и реестр (`polnoch:debug_marker`), `config/polnoch.json`, загрузчик JSON-контента на Codec
  с ошибками «файл — поле — что не так» (первый контент — числа баланса из Библии), сеть с версией протокола
  (Fabric Mod Protocol API), `/polnoch version|reload|debug`, плашка отладки, lang `ru_ru` и `en_us`.
- CI: сборка; 6 серверных GameTest; клиентский тест в продакшен-клиенте под Xvfb (мир, вход на выделенный сервер, скриншоты);
  тот же тест со всеми модами сборки; проверка логов на ERROR и исключения; сборка `.mrpack` и серверного пакета;
  пробный запуск серверного пакета. `release.yml` публикует релиз по кнопке Run workflow (тег создаёт сам) или по тегу.
- Документы: ROADMAP и BIBLE (исходный документ перенесён целиком), ARCHITECTURE, CONVENTIONS, PLAYTEST, README, CHANGELOG.
- `tools/`: `requirements.txt`, генератор текстур с превью (бирка и иконка мода), проверки lang и логов.

## Чем подтверждено

Прогон CI [47315682173](https://github.com/panikhinnik94-coder/polnoch/actions/runs/47315682173) (коммит `19f1c45`), все три job зелёные:

- серверные GameTest: `mod_initialized`, `balance_matches_bible`, `invalid_content_names_the_field`, `config_parsing`,
  `network_protocol`, `polnoch_command` (плюс встроенный `minecraft:always_pass`);
- клиент: скриншоты `polnoch-prod-world` (плашка «MIDNIGHT · DEBUG», бирка с текстурой в руке и в хотбаре),
  `polnoch-prod-dedicated-server` (вход на выделенный сервер, плашка пришла с сервера), `polnoch-pack-world`
  (то же со всей сборкой, включая Sodium). Скриншоты просмотрены;
- сборка: 7 модов с Modrinth по закреплённым версиям, `.mrpack` 79 КБ; серверный пакет стартует за 3 с,
  `polnoch version` отвечает, в логе ни одной ошибки.

Релиз: прогон Release [47323296729](https://github.com/panikhinnik94-coder/polnoch/actions/runs/47323296729) (коммит `f99f8ff`) зелёный, тег `v0.0.1`
создал сам workflow. В [релизе](https://github.com/panikhinnik94-coder/polnoch/releases/tag/v0.0.1) три файла: `polnoch-0.0.1.mrpack` (78 794 байта), `polnoch-server-0.0.1.zip`
(2 915 541) и `polnoch-0.0.1.jar` (85 059). `.mrpack` скачан со страницы релиза и проверен: в зависимостях Minecraft 26.3
и Fabric Loader 0.20.1, 7 модов со ссылками на `cdn.modrinth.com` и хэшами sha1 и sha512, мод — в `overrides/mods`.

## Не сделано или частично

- Ручная проверка `.mrpack` в Modrinth App — за тобой.
- Лицензия проекта не выбрана: решение на этапе 21, пока все права у автора.
- OpenGL в CI не работает (под Xvfb нет GLX-визуала для Mesa), игра в CI идёт на Vulkan (lavapipe). У игроков обычно
  OpenGL. До этапа 9 (шейдеры) это не мешает; на этапе 9 нужен OpenGL в CI или проверка на настоящей видеокарте.

## Известные проблемы и риски

- **e4mc только на клиенте.** Версия 6.2.3 роняет выделенный сервер 26.x при входе игрока: её команда вызывает метод,
  которого в 26.x нет. В серверный пакет e4mc не входит; игра с друзьями через встроенный сервер хоста не затронута.
  Поэтому прогон клиента со всей сборкой проверяет только одиночный мир.
- Sodium под 26.3 — только бета. В CI работает; совместимость с нашими эффектами — этап 9.
- Simple Voice Chat: голос идёт по отдельному UDP-порту, который e4mc не пробрасывает; лицензия не разрешает класть его
  в серверный пакет. Решение — этап 10.
- Вышел 26.4-rc-1: переход на 26.4 — отдельный мини-этап между основными.
- **Maven Central ограничивает частоту запросов** (429 Too Many Requests) с загруженных раннеров GitHub. До исправления
  кэш Gradle в CI не работал: шаг кэша Minecraft создавал `~/.gradle` раньше `setup-gradle`, а тот, увидев готовую
  папку, свой кэш не восстанавливает. Поэтому каждый прогон качал все зависимости заново, и прогон Release 47321077177
  на этом упал. Теперь `setup-gradle` идёт первым (в логах видно, что кэш восстанавливается), а Gradle повторяет
  запросы после 429 шесть раз, почти минуту (`gradle.properties`). Если 429 всё же повторится — перезапустить прогон.
- В `tools/log-allowlist.txt` пять строк окружения CI (офлайн-аккаунт, Realms, нет синтезатора речи, переход
  OpenGL → Vulkan, анизотропия от тестового фреймворка Fabric); у каждой записана причина.

## Как работать с CI из песочницы Claude

- Песочница не достаёт до maven.fabricmc.net, Modrinth, серверов Mojang и Maven Central: всё собирается только в CI.
  `raw.githubusercontent.com` и `git clone` публичных репозиториев работают: исходники Fabric API (ветка `26.3`),
  официальный шаблон мода и исходники модов — лучший справочник по API 26.3.
- Логи job: `gh api repos/panikhinnik94-coder/polnoch/actions/jobs/<id>/logs` — только после завершения job.
  Id job: `gh api "repos/panikhinnik94-coder/polnoch/actions/runs/<run>/jobs?per_page=5"` (большой `per_page` иногда отвечает 502).
- Артефакты (`gh run download`) из песочницы не скачиваются: хранилище артефактов GitHub закрыто прокси. Поэтому CI печатает
  скриншоты и превью в лог job; достать их: `python tools/ci/print_images.py --extract job.log out/`.
- Если клиент в CI висит дольше 8 минут, `tools/ci/client-test.sh` сохраняет дамп потоков и снимок экрана Xvfb
  в `build/run/*/diagnostics/` и печатает их в лог.
- Живой лог на github.com без входа в аккаунт не виден.
- Теги из песочницы не пушатся: прокси отвечает HTTP 403 на `git push` тега (ветки пушатся). Обходить не нужно —
  релиз запускает владелец кнопкой Run workflow в Actions → Release, тег создаёт сам workflow.
- `gh release view` и другие команды `gh` на GraphQL не работают (прокси закрывает GraphQL). Релиз читается через REST:
  `gh api repos/panikhinnik94-coder/polnoch/releases/tags/v0.0.1`; файлы релиза скачиваются `curl -L` по ссылке
  `https://github.com/panikhinnik94-coder/polnoch/releases/download/<тег>/<файл>`.

## Следующий шаг

Этап 1 «Ядро испытания: раунды, инстансы, цели» — промпт в [ROADMAP.md](ROADMAP.md#этап-1-ядро-испытания-раунды-инстансы-цели).
Перед ним — разобрать Issues с меткой `playtest`, если после проверки v0.0.1 они появятся.
