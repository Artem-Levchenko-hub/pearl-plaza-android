# Источники и ориентиры

Проверено 26 ноября 2026 года. **Использовано** означает включённый код, данные или аудио; **ориентир** — материал для сравнения и настройки. Процедурные позы, баланс и падение этой версии реализованы в `Runner.java` и `world.vert`.

## Движение, падение и камера

1. **Ориентир — Rockstar Games, GTA IV, Trailer 4: “Everyone’s a Rat”.** [Официальная страница](https://www.rockstargames.com/videos/16962ca8). Стилистический ориентир массы персонажа и реакции корпуса. Ссылка на трейлер не является техническим описанием физики GTA IV; игровые ассеты и её движок в проект не переносились.

2. **Использовано — three.js r181, `games_fps.html`.** [Код на фиксированном коммите `f265b19cceb299184bcc26653ad53452c4349e70`](https://github.com/mrdoob/three.js/blob/f265b19cceb299184bcc26653ad53452c4349e70/examples/games_fps.html), [MIT](https://github.com/mrdoob/three.js/blob/f265b19cceb299184bcc26653ad53452c4349e70/LICENSE), © 2010–2025 three.js authors. В Java адаптированы затухание скорости, проекция скорости на контакт, устранение проникновения и подшаги столкновений. Точный объём и уведомление: `app/src/main/assets/licenses/threejs.txt`.

3. **Ориентир — Godot, SpringArm3D.** [Официальная документация](https://docs.godotengine.org/en/stable/classes/class_springarm3d.html). Полезный принцип: сокращать плечо камеры у препятствия и оставлять зазор. В этой версии камера проверяет препятствия, приближается к герою и плавно возвращается; реализация локальная.

4. **Ориентир — Jolt Physics, Jorrit Rouwe.** [`CharacterVirtualTest.cpp`](https://github.com/jrouwe/JoltPhysics/blob/v5.3.0/Samples/Tests/Character/CharacterVirtualTest.cpp) показывает контакт с опорой и шаги по лестнице; [`PoweredRigTest.cpp`](https://github.com/jrouwe/JoltPhysics/blob/v5.3.0/Samples/Tests/Rig/PoweredRigTest.cpp) — управление физическим скелетом по целевой позе. В заголовках обоих файлов указана MIT. Это технические ориентиры; библиотека Jolt и её физический скелет в сборку не включены.

5. **Ориентир — KangKang Yin, Kevin Loken, Michiel van de Panne, SIMBICON, SIGGRAPH 2007.** [Страница авторов в UBC](https://www.cs.ubc.ca/~van/papers/simbicon.htm), [статья](https://www.cs.ubc.ca/~van/papers/2007-siggraph-simbicon.pdf). Материал для сравнения опоры, положения корпуса и восстановления баланса. Текущая двухзвенная обратная кинематика ног и параметрическая реакция на удар — собственная упрощённая реализация.

## Реальная площадка, фотографии и карта

6. **Ориентир — Алексей Волков, «Торговый центр ЖЕМЧУЖНАЯ ПЛАЗА».** [Видео, присланное пользователем](https://www.youtube.com/watch?v=NvfJnEiXO3s). Название и автор подтверждены метаданными YouTube. Для окружения использовались доступные обложка и превью входа; положение малых объектов оценено приблизительно.

7. **Использовано — Pearl Plaza Mall SPB 01.** [Авторская карточка фотографии на Commons](https://commons.wikimedia.org/wiki/File:Pearl_Plaza_Mall_SPB_01.jpg). © Алексей Фёдоров / Alex “Florstein” Fedorov, 31.07.2014. Фрагменты выправлены и включены в текстуру южного фасада; выбранная лицензия — [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).

8. **Использовано — Pearl Plaza Mall SPB 02.** [Авторская карточка на Commons](https://commons.wikimedia.org/wiki/File:Pearl_Plaza_Mall_SPB_02.jpg). Тот же автор и дата; кадрирование, коррекция перспективы и компоновка в `south-facade.jpg`, [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). Фотографии фиксируют исторический вид фасада. Полные подписи для фото района перечислены в `app/src/main/assets/CREDITS.txt`.

9. **Использовано — OpenStreetMap.** [Карта района](https://www.openstreetmap.org/#map=17/59.8488/30.1450), [условия и атрибуция](https://www.openstreetmap.org/copyright). © участники OpenStreetMap, ODbL 1.0. Контуры спроецированы в метры и преобразованы в геометрию сцены; исходный фрагмент включён в `tools/sector.osm.gz`.

Облицовку сверяли с [галереей ИСМ-Фасад для этого объекта](https://www.ism-fasad.ru/objects/trk-zhemchuzhnaya-plaza). На [фронтальном снимке №18](https://www.ism-fasad.ru/images/objects/trk-zhemchuzhnaya-plaza/trkl-zhemchuzhnaya-plaza-small-18.jpg) видны светлые ленты западного крыла, а [строительный снимок №15](https://www.ism-fasad.ru/images/objects/trk-zhemchuzhnaya-plaza/trkl-zhemchuzhnaya-plaza-small-15.jpg) помогает проследить центральный проём. Производитель указывает кассеты из алюминиевого композитного листа. Галерея использована как визуальный ориентир. Текстура западного крыла собрана из незаполненных вывесками участков открытой фотографии Фёдорова.

## Аудио

10. **Использовано — Footsteps on different surfaces, congusbongus / C-Dogs SDL.** [Страница набора на OpenGameArt](https://opengameart.org/content/footsteps-on-different-surfaces). Выбраны восемь OGG из групп `boots` и `grass`. Credits набора указывают записи swuing: [footstep-concrete.wav](https://freesound.org/people/swuing/sounds/38873/) и [footstep-grass.wav](https://freesound.org/people/swuing/sounds/38874/). Для включённых файлов лицензия CC BY 3.0 зафиксирована в `app/src/main/assets/licenses/footsteps.txt`; текущие страницы оригиналов обозначают Attribution 4.0. Воспроизведение привязано к контакту ноги и приземлению, с вариацией громкости и высоты.

## Как это проявляется в этой версии

### Кадры и эксперименты для сравнения с GTA IV

| Что сравнивать | На что смотреть | Первоисточник |
|---|---|---|
| Ходьба по кварталу | Расстояние от камеры до спины, высота горизонта, размер человека рядом с дверью и автомобилем. Для наблюдения за масштабом подходит спокойная прогулка по Steinway. | [Запись прогулки автора Katzenwagen TV](https://www.youtube.com/watch?v=z_bFJbZzj-Y) |
| Улица и набережная | На панораме из руководства хорошо видно, как читаются береговая линия, силуэт квартала и дальние здания при разном контрасте. В Петербурге ориентиры те же по назначению — арка Плазы, золотистый деловой центр и канал. | [Официальное иллюстрированное руководство Rockstar, стр. 4–5](https://media-rockstargames-com.akamaized.net/rockstargames-newsite/img/manuals/en_uk/GTAIV_360_MANUAL_CRED18_ENG.pdf) |
| Потеря равновесия | Сравнить момент удара, первую попытку удержаться, положение рук у земли и переход к подъёму. Delirium — независимая реконструкция на Rust. По документации автора, демонстрации и SDK получают параметры из собственной установленной GTA IV каждого игрока. В подборке проект служит для наблюдения за поведением. | [Delirium Physics, исходники и демонстрация автора](https://github.com/PVCPC/delirium-physics) |
| Старт, шаг в сторону и разворот | При покадровом просмотре отмечать положение опорной стопы и момент, когда таз начинает двигаться в новом направлении. Для дальнейших экспериментов с захватом движений доступен пример поиска подходящей позы по траектории. Код примера имеет лицензию MIT, для набора движений автор указывает CC BY-NC-ND 4.0. | [Код и демо Motion Matching](https://github.com/orangeduck/Motion-Matching), [доклад Симона Клаве на GDC](https://media.gdcvault.com/gdc2016/Presentations/Clavet_Simon_MotionMatching.pdf) |
| Северный вид от ТРЦ | Сверять ширину водного зеркала, откосы и фактуру жилых фасадов на обоих берегах. В тесте используются два выправленных фрагмента балконов с этого снимка. | [«Вид на Матисов канал», ВикторияКириллова, 28.08.2016, CC BY-SA 4.0](https://commons.wikimedia.org/wiki/File:Вид_на_Матисов_канал.jpg) |

### Что можно повторить в тесте

- **Шаг и бег:** фаза зависит от пройденного расстояния; опорная стопа остаётся на месте, таз переносит вес, колено сгибается при переносе ноги. Бег добавляет фазу полёта и более выраженную работу локтей.
- **Поворот и торможение:** корпус наклоняется по ускорению и в сторону поворота; плечи и внешняя рука помогают передать массу, сохраняя положение опорной стопы.
- **Удар и восстановление:** приземление сжимает ноги; при падении колени подбираются, руки закрывают корпус, затем герой возвращается в стойку. Это процедурная реакция, а не перенос технологии RAGE/Euphoria или полного физического скелета из указанных работ.


## Источники сборки 0.3

- Записи 16_15 (ходьба) и 16_45 (бег). Оригинальные ASF, AMC и C3D, контрольные суммы и процедура переноса включены в исходники. [CMU Graphics Lab Motion Capture Database](https://mocap.cs.cmu.edu/subjects.php?name=16)
- Видео «Natural Gait». Боковой ракурс при свободной ходьбе, работа рук и перекат стопы. [University of Utah, NeuroLogic Exam](https://neurologicexam.med.utah.edu/adult/html/gait_normal.html)
- Яндекс Панорамы. У главного входа видны наклонные опоры, входные барабаны и мощение. На западном проезде видны бордюр, скошенная трава и ряд бетонных полусфер. Видимая обстановка зависит от года съёмки. [Вход, 2025](https://yandex.ru/maps/2/saint-petersburg/?panorama%5Bid%5D=1253558508_627411372_23_1755509868&panorama%5Bpoint%5D=30.143813%2C59.848687&panorama%5Bdirection%5D=3%2C0), [западный проезд, 2026](https://yandex.ru/maps/2/saint-petersburg/?panorama%5Bpoint%5D=30.143141%2C59.848679&panorama%5Bdirection%5D=269%2C0)
- Четыре исходные модели легковых автомобилей, CC0. Модели кузова, шин, стекла, собственная отделка и геометрия колёс включены в сборку. [Toolbench, Low-poly Vehicles Kit](https://toolbenchdev.com/gamedev/cc0-game-assets/low-poly-vehicles-kit/)
- Для травы использованы сканы поверхности и отдельные фотографии лезвий листа. Для гранитных ступеней использована фактура внутреннего участка каменной плиты. [ambientCG Grass001](https://ambientcg.com/view?id=Grass001), [ambientCG PavingStones144](https://ambientcg.com/view?id=PavingStones144), [Poly Haven Grass Medium 02](https://polyhaven.com/a/grass_medium_02)
- Ясень и осина используют исходные модели и материалы [EZ-Tree, Daniel Greenheck](https://github.com/dgreenheck/ez-tree). Для ближнего и среднего планов в игру включены разные уровни детализации.
- Геометрия лица основана на анатомической сетке MediaPipe. По левому снимку размечены веки, крылья носа, губы и линия подбородка. Координаты сохраняются при подготовке модели. [Исходная сетка MediaPipe](https://github.com/google-ai-edge/mediapipe/blob/master/mediapipe/modules/face_geometry/data/canonical_face_model.obj)

## Жилые фасады в 0.3.1

На кровле ТРЦ продольный фонарь атриума и два поперечных фонаря построены по трём отдельным контурам OpenStreetMap. Их суммарная площадь в плане составляет 2212 м². Подрядчик указывает 2200 м² остекления. Высоты коньков и бортиков, размеры технических установок на кровле и надстроек жилого дома на Коновалова оценены по внешним видам. [Продольный фонарь](https://www.openstreetmap.org/way/875286177), [западный фонарь](https://www.openstreetmap.org/way/875286176), [восточный фонарь](https://www.openstreetmap.org/way/875286175), [«Петропрофиль Плюс», выполненные работы](https://p-3.su/trk-zhemchuzhnaya-plaza), [вид сверху, Esri World Imagery](https://www.arcgis.com/apps/mapviewer/index.html?basemap=satellite&center=30.1441,59.8492&level=19)

У дома на улице Адмирала Коновалова, 2–4 смоделированы скруглённый остеклённый угол, уступы крыши и ряды лоджий. Цвет облицовки и расположение остекления сверены с уличной панорамой и снимками архитекторов. Размеры выступов и детали невидимых со стороны улицы стен оценены по видимым секциям. [Яндекс Панорамы](https://yandex.ru/maps/2/saint-petersburg/?panorama%5Bpoint%5D=30.147410%2C59.850451&panorama%5Bdirection%5D=78.096%2C21.537&panorama%5Bfull%5D=true), [«Жемчужный фрегат», Архитектурный консорциум](https://archicon.spb.ru/katalog_proektov/project4.php)

Палитры фасадов на улице Адмирала Черокова и Петергофском шоссе подобраны по материалам конкретных жилых комплексов. В текстуры окон входят фрагменты фотографии Алексея Фёдорова, снятой с улицы. [«Море-3»](https://www.prostor-l.ru/objects/001-03-more3), [«Жемчужная симфония»](https://bpearl.net/zhilye-kompleksy/zhemchuzhnaya-simfoniya/), [«Жемчужная премьера»](https://bpearl.net/zhilye-kompleksy/zhemchuzhnaya-premiera/), [фотография и лицензия](https://commons.wikimedia.org/wiki/File:Baltic_Pearl_Centre_SPB_01.jpg)
## Улица Катерников и жилые кварталы в версии 0.4

Положение этажей, оконных групп, низких магазинов и прохода в сад сверялось с пешеходным ракурсом на улице Катерников. Для остекления, светлых керамических рядов и тёмного цоколя выправлены по перспективе фрагменты снимка, сделанного 31 июля 2014 года. Модель совмещает сведения разных лет. [Уличная панорама](https://yandex.ru/maps/2/saint-petersburg/?l=stv%2Csta&panorama%5Bpoint%5D=30.155878%2C59.851954&panorama%5Bdirection%5D=90%2C8&panorama%5Bfull%5D=true) · [Фото Алексея Фёдорова, Wikimedia Commons, CC BY-SA 4.0](https://commons.wikimedia.org/wiki/File:Katernikov_Street_SPB_01.jpg)

В описании «Дудергоф Клаба» приведены этажность и устройство террас. Подрядчик указывает материалы фасадов. Форму и этажность секций домов на улице Адмирала Черокова сверяли с материалами архитектурной мастерской. [Дудергоф Клаб](https://archi.ru/russia/70432/gorodskoe-prirodnoe-ili-dudergofskaya-idilliya) · [Фасады комплекса](https://www.ism-fasad.ru/objects/zhk-duderhof-club-2) · [«Море-3»](https://prostor-l.ru/index.php/objects/001-03-more3) · [«Море-4»](https://prostor-l.ru/index.php/objects/001-04-more4)

Для оценки глубины окон, силуэта кровли и читаемости материалов с тротуара использовались работы студии. [Портфолио InnerTalk](https://innertalk.space/portfolio/)

