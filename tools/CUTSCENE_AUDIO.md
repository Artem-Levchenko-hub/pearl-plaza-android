# Озвучка сюжетных сцен

Сборка игры использует готовые дорожки AAC из `app/src/main/assets/story-audio`. Удары, шаги, музыка и другие эффекты создаются скриптом `birthday_films/soundtrack.py`. Реплики синтезированы разными голосами модели Silero `v5_cis_base_nostress`. Для ударений использован RUAccent и словарь имён и игровых выражений. После загрузки весов синтез идёт офлайн.

Модель Silero CIS выпущена Silero Team под лицензией MIT. Акцентуатор RUAccent и его модели также выпущены под MIT. [Лицензия Silero CIS](https://github.com/snakers4/silero-models/blob/e382298387332f2bf461fe6eadfde99104611b0c/LICENSE_CIS) · [Описание голосов](https://github.com/snakers4/silero-models/blob/e382298387332f2bf461fe6eadfde99104611b0c/README.md#models-and-speakers) · [RUAccent](https://github.com/Den4ikAI/ruaccent) · [Модель RUAccent и лицензия](https://huggingface.co/ruaccent/accentuator/tree/b78ae5ea1e62beaf138bed1865cd8c3b0b5ca855)

В `bakery_liza.m4a` записанный дубль Лизы начинается в 0,718 с. Ответ Дениса взят из прежней дорожки. При повторном синтезе сохраняйте этот микс и кривую движения губ в `LiveCutscene`.

## Повторная сборка дорожек

Нужны Python 3.12, JDK 17, FFmpeg с AAC и локальная копия `org.json:json:20240303`. Команды запускаются из корня проекта. `voice_work` задаёт рабочий каталог для весов и метаданных.

```sh
export voice_work=/tmp/pearl-story-audio
mkdir -p "$voice_work"
python -m venv "$voice_work/venv"
"$voice_work/venv/bin/python" -m pip install --index-url https://download.pytorch.org/whl/cpu 'torch==2.7.1+cpu'
"$voice_work/venv/bin/python" -m pip install 'ruaccent==1.6.0' 'numpy==2.3.5' 'scipy==1.17.0' Pillow
curl -fL https://models.silero.ai/models/tts/ru/v5_cis_base_nostress.pt -o "$voice_work/v5_cis_base_nostress.pt"
"$voice_work/venv/bin/python" - <<'PY'
import os
from pathlib import Path
from huggingface_hub import snapshot_download

snapshot_download('ruaccent/accentuator', revision='b78ae5ea1e62beaf138bed1865cd8c3b0b5ca855',
                  local_dir=Path(os.environ['voice_work']) / 'accents',
                  allow_patterns=['dictionary/*.json.gz', 'nn/nn_accent/*',
                                  'nn/nn_omograph/tiny2/*', 'nn/nn_yo_homograph_resolver/*',
                                  'nn/nn_stress_usage_predictor/*'],
                  ignore_patterns=['nn/nn_accent/big.onnx'])
PY
python pc/export_story.py --repo . --out "$voice_work/story" --json-jar /path/to/json-20240303.jar
HF_HUB_OFFLINE=1 "$voice_work/venv/bin/python" tools/export_cutscene_audio.py \
  --story "$voice_work/story/plaza-story.json" \
  --model "$voice_work/v5_cis_base_nostress.pt" \
  --accent-dir "$voice_work/accents" --report "$voice_work/cue-timings.json"
```

Скрипт сверяет SHA-256 весов Silero `0405777e332906f0644e08a680f7cfdc2137ea864090079c1fdd30a43c1b8761`. Он берёт текст и время из `LiveCutscene` через `pc/export_story.py`. Режим `--measure` записывает естественные длительности и коэффициенты темпа до изменения ассетов. Если реплика не помещается при умеренном ускорении, сначала нужно продлить её окно в `LiveCutscene`. После записи каждая дорожка проверяется через `ffprobe`.
