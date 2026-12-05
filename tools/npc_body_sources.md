# Тела жителей

Тринадцать жителей используют отдельные модели тела, одежды и обуви. Плечи, кисти и пальцы основаны на анатомической сетке MakeHuman. Модели одежды подгоняются к пропорциям персонажа по трём опорным вершинам из исходных файлов `.mhclo`. В UV-атласе сохраняются карманы, швы и фактура ткани. Лиза и Влад используют по отдельной модели в деловой одежде на том же игровом скелете. Для нескольких жителей подобраны свои цвета повседневной и спортивной одежды.

Геометрия головы и кистей соответствует одному профилю из `NpcDialogue.Actor`. У каждой вершины тела есть до двух влияний от игрового скелета. Шейдер смешивает движения соседних костей у плеча, локтя, колена и щиколотки. Те же веса используются при ходьбе, жестах, в транспорте и при переходе к физической анимации.

- Сетка `src/mpfb/data/3dobjs/base.obj`, морфы `src/mpfb/data/targets` и веса `src/mpfb/data/rigs/standard/weights.game_engine.json` взяты из MPFB2 на ревизии `d9648f3257a0b9712281d466245f30d656250154`. [Файлы MPFB2](https://github.com/makehumancommunity/mpfb2/tree/d9648f3257a0b9712281d466245f30d656250154/src/mpfb/data) · [CC0](https://github.com/makehumancommunity/mpfb2/blob/d9648f3257a0b9712281d466245f30d656250154/LICENSE.ASSETS.md)
- Повседневная, деловая и спортивная одежда, обувь и материалы кожи из официального MakeHuman System Assets CC0. [Пакет MakeHuman](https://static.makehumancommunity.org/assets/assetpacks/makehuman_system_assets.html)

Для запекания нужен Blender 4.3 с NumPy и Pillow в его Python. Скрипт использует модификатор Decimate и сохраняет UV-развёртку и веса суставов.

```sh
blender --background --factory-startup --python tools/bake_npc_bodies.py -- \
  --base /data/mpfb/base.obj --targets /data/mpfb/targets \
  --weights /data/mpfb/weights.game_engine.json --clothes /data/makehuman/clothes \
  --skins /data/makehuman/skins --output app/src/main/assets
```

В игре используются `resident-bodies.npb` и один атлас `resident-bodies.webp`. Детализированные головы и тела обычных жителей отрисовываются вместе на расстоянии до 13 м.
