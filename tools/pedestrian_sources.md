# Уличные прохожие

Исходные модели создал Quaternius. Лицензия обеих коллекций и каждой использованной модели — CC0 1.0. Автор публикует их для личного и коммерческого использования. Облики подобраны для обычных игровых улиц. Геометрия и цвета материалов запечены в `app/src/main/assets/pedestrians.bin`, локальные суставы подогнаны к `NpcRenderer`. Игра читает один общий буфер и использует прежнюю анимацию ходьбы и реакций.

- [Animated Men Pack](https://quaternius.com/packs/animatedmen.html)
- [Animated Women Pack](https://quaternius.com/packs/animatedwomen.html)
- [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/)

| Исходный облик | GLB | SHA-256 |
| --- | --- | --- |
| [Man in Long Sleeves](https://poly.pizza/m/DLptRuewTn) | [DLptRuewTn.glb](https://static.poly.pizza/e6019b9f-aed0-400c-8df4-ce5b648e9b82.glb) | `48536b0e0ea375f0831dbf5154b4c2eafda8b6c9c19ba0996dd298f2fcc9164c` |
| [Woman Casual](https://poly.pizza/m/jpKRgGDxhk) | [jpKRgGDxhk.glb](https://static.poly.pizza/51d5abdd-bb87-4b8d-9967-21738ffb8437.glb) | `99c4df0aaabd19022809facc68f5fb5f564d35df3a9893c273a31fdaacf68e96` |
| [Man in Suit](https://poly.pizza/m/mQnGoME1ez) | [mQnGoME1ez.glb](https://static.poly.pizza/66b57880-bcb0-479a-8d72-5c3e88afaa39.glb) | `31ff1539e7a9a209d4eb1107e696d798fedc7e35d84a58bbabfdc0f1b8b73763` |
| [Woman](https://poly.pizza/m/AQsd9ngvKU) | [AQsd9ngvKU.glb](https://static.poly.pizza/906a0cbe-b0a4-4312-b898-0f974b6f6771.glb) | `bae371b11e0dcd5dbd26442025567ca9f7041781f3410259d6ec379bffcbac27` |
| [Man](https://poly.pizza/m/HMnuH5geEG) | [HMnuH5geEG.glb](https://static.poly.pizza/3746be88-6799-4817-929b-6bc067c47caa.glb) | `dad8fa3ca2bc7760892f9ff47f544941179e50acb2aa772cf9f035154a37fc58` |
| [Woman in Dress](https://poly.pizza/m/zMyPlQXBzq) | [zMyPlQXBzq.glb](https://static.poly.pizza/a642af96-e239-4c5f-b50d-7661ff51deec.glb) | `53db49ba84193beb60173e94396764c86f7805752582a81dfdfd7f0889a10783` |

Сохраните GLB в одном каталоге с именами из таблицы и проверьте их контрольные суммы. Запекание моделей использует Python, NumPy и SciPy. Запекание маршрутов использует тот же набор Python-зависимостей, что сборка карты.

```sh
python tools/bake_pedestrians.py --models /path/to/glb --output app/src/main/assets/pedestrians.bin
python tools/bake_pedestrian_routes.py --osm tools/sector.osm.gz \
  --world app/src/main/assets/world.json --output app/src/main/assets/pedestrian-routes.bin
```

Маршруты используют геоданные участников OpenStreetMap из `tools/sector.osm.gz` под ODbL 1.0. Генератор обрезает пешеходные линии по игровой границе, ограждениям и смоделированной ширине дорог. Контроллер на каждом шаге проверяет опору и коллизии. [OpenStreetMap и ODbL](https://www.openstreetmap.org/copyright)
