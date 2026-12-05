# Лица жителей

В атласе 13 лиц жителей из списка `NpcDialogue.Actor` и два сюжетных портрета. Лицо Лизы используется в «Хлебнике», лицо Влада привязано к его игровому персонажу у Плазы. Пропорции и причёски подогнаны по присланным фото. Геометрия головы, морфы, UV-развёртки кожи, радужки, брови и волосы адаптированы из открытых материалов MakeHuman. Форма подбородка, носа и щёк меняется отдельно для каждого лица. Аксессуары привязаны к вершинам головы весами из исходного `.mhclo`. Игра передаёт в те же модели уже существующую анимацию разговора, поворотов головы и реакций.

- Исходная сетка `src/mpfb/data/3dobjs/base.obj` и морфы из `src/mpfb/data/targets` взяты из MPFB2 по ревизии `d9648f3257a0b9712281d466245f30d656250154`. [Сетка, морфы и лицензия CC0](https://github.com/makehumancommunity/mpfb2/tree/d9648f3257a0b9712281d466245f30d656250154/src/mpfb/data) · [LICENSE.ASSETS.md](https://github.com/makehumancommunity/mpfb2/blob/d9648f3257a0b9712281d466245f30d656250154/LICENSE.ASSETS.md)
- Текстуры и привязки взяты из официального MakeHuman System Assets CC0. Пути `skins`, `hair`, `eyes/materials` сохранены относительно каталога распаковки. [Пакет MakeHuman](https://static.makehumancommunity.org/assets/assetpacks/makehuman_system_assets.html)
- Forma 0.4.5 запекает сферическую сетку глаза, сокращает её до 432 треугольников и проверяет замкнутость. [Релиз Forma](https://github.com/wrong-nebula/forma/releases/tag/v0.4.5)

Генератор использует Python, NumPy, Pillow и исполняемый файл Forma.

```sh
python tools/bake_npc_faces.py --base /data/mpfb/base.obj --targets /data/mpfb/targets \
  --pack /data/makehuman_system_assets --forma /path/to/forma --output app/src/main/assets
```

В APK входят два файла. В `resident-faces.npf` позиции округлены до 0,1 мм, индексы 16-битные. Материалы упакованы в один WebP-атлас 2048 × 2048. Подробные лица рисуются в радиусе 10 м через общий буфер. Вдали работают облегчённые модели района. Гриша, Артём, Серёга и Марк используют свои сюжетные модели.
