# Исходники карт

Здесь будут метаданные и исходники карт, когда появится формат пакета карты (этап 12).

Пока карты строит код:

- «Полигон-0» — прямо в моде, `dev.polnoch.map.PolygonZero`;
- «Корпус «Белый» — малое крыло» (этап 6) — `tools/gen_maps.py`: план карты записан в `build_white_wing()`, скрипт
  проверяет его правилами игры и пишет `src/main/resources/polnoch/maps/white_wing.json`, который читает игра.

```sh
python tools/gen_maps.py                 # записать карты и превью этажей в build/previews/map_*.png
python tools/gen_maps.py --check         # сверить закоммиченные файлы с планом (это делает CI)
python tools/gen_maps.py --preview-only  # только превью
```

Превью проверяются глазами. Ручная правка файла карты без правки генератора запрещена
(см. [docs/CONVENTIONS.md](../docs/CONVENTIONS.md)): CI её отклонит. Что именно проверяет скрипт — в
[docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md#карты).
