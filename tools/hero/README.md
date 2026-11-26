# Голова героя

Пропорции лица и выражение взяты из `original-reference.png`, вырезки левого снимка в присланной паре. Для микротекстуры и ракурсов сбоку и сзади используется `turnaround.png`. Эти ракурсы реконструированы. Карту соответствий двух изображений содержит `face-landmarks.json`.

Команда `python tools/photohuman.py` пересобирает геометрию и текстуру героя с сохранённой разметкой. Для новой сборки APK достаточно готовых файлов в `app/src/main/assets`.

Для повторной разметки исходных фотографий на компьютере запустите `python tools/hero/fit_portrait.py face_landmarker.task`. При подготовке использовались MediaPipe 1.2.3, NumPy, SciPy и Pillow. Разметка, перенос текстуры и расчёт геометрии выполняются до сборки игры. [Документация Face Landmarker](https://ai.google.dev/edge/mediapipe/solutions/vision/face_landmarker) · [Пакет модели](https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task)
