# Сборка тестовой версии для ПК

Тестер для ПК использует запечённый район, шейдеры и модели Android-проекта. Отдельная папка запускается локально в Chrome или Edge. Сюжетные события, длительности сцен и субтитры извлекаются из Java во время сборки. Для проверки обеих концовок в меню этапов есть выбор исхода.

Нужны Python 3.11 или новее, JDK 17, Android SDK 36 и локальный JAR org.json 20240303. Это та же зависимость, что и у `validation/check.py`. Переменные в командах указывают на Android SDK и этот JAR. Упаковщик включает готовые звуковые дорожки из `app/src/main/assets/story-audio`.

```sh
./gradlew :app:packGameMeshes :app:compileDebugJavaWithJavac
python pc/export_story.py --repo . --out build/pc/story --json-jar "$JSON_JAR"
java -cp "app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes:$ANDROID_HOME/platforms/android-36/android.jar" \
  tools/birthday_films/ExportCast.java app/src/main/assets build/pc/cast
python tools/package_pc.py --data build/pc/story --cast build/pc/cast \
  --output build/pc/Pearl-Plaza-PC --zip build/pc/Pearl-Plaza-PC.zip
```

Проверка требует Node.js 24 и Chromium. При необходимости задай путь к браузеру через `CHROMIUM`. Браузерный тест поднимает сервер на локальном интерфейсе и проверяет ввод, быстрые переходы, паузу, пропуск и восстановление игровых сцен.

```sh
node pc/check-story.mjs build/pc/story
node pc/check-audio.mjs
node pc/check-browser.mjs build/pc/Pearl-Plaza-PC
```
