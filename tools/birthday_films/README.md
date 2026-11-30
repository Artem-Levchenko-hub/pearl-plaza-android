# Birthday cutscene authoring

The Android game renders the district, cast and props live. To update its authored camera, rig and prop data, run `python tools/export_live_cutscenes.py`. To rebuild the local effects and music, run `python tools/export_cutscene_audio.py`. The media renderer below can produce reference previews for authoring.

The film stages are measured in the game's local metres. X points east, Y points up, and Z points south. The storefront and the sixth-floor balcony at Admiral Cherokova Street 22 use game map positions. The fifth entrance is the story's sector between the fourth and sixth entrances present in the map. The opening, interior, floor and rail are cutscene props. The final pose and camera use the courtyard handoff in `balcony_shot.py`.

The renderer uploads the game's `world`, `grass`, and `hero` meshes to a Linux EGL pbuffer and reuses their shipped textures, sky, and lighting programs. The main character uses the original photo texture and gait samples. The NPC export records the Android renderer's vertices, triangles, index ranges, and shaders. Film poses drive those meshes and their portrait atlas. EGL streams every RGB frame directly to FFmpeg.

## Requirements

- Python 3.10 or later with NumPy and Pillow
- Mesa EGL with a surfaceless OpenGL ES context
- FFmpeg with libx264, plus FFprobe
- The game's `app/src/main/assets` and the matching NPC export
- Linux system DejaVu Sans fonts for Cyrillic subtitles

Build the packed meshes and NPC exporter inputs from the game checkout. Use the Android SDK platform configured by `app/build.gradle` in the Java classpath.

```sh
./gradlew :app:packGameMeshes :app:compileDebugJavaWithJavac
java --class-path "app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes:/path/to/sdk/platforms/android-36/android.jar" \
  tools/birthday_films/ExportCast.java app/src/main/assets /path/to/npc-export
```

Pass the built `app/build/generated/gameMeshes` directory through `--packed` to use its optimized buffers. When a pack is unavailable the renderer reads the original raw meshes. The NPC export contains `vertices.bin`, `indices.bin`, `ranges.txt`, `shader.vert`, and `shader.frag`. An optional `grisha-portrait.webp` in that directory takes precedence over the app's texture. The rows of `ranges.txt` describe the human, rival, Grisha opaque, Grisha lens, and Artem ranges in that order. Each row stores the index count followed by its byte offset. The exporter also writes the bench geometry for the PC scene.

```sh
python tools/birthday_films/film.py \
  --assets app/src/main/assets \
  --packed app/build/generated/gameMeshes \
  --cast /path/to/npc-export \
  --module tools/birthday_films/staged.py --module tools/birthday_films/hero_shots.py \
  --module tools/birthday_films/extra_shots.py \
  --output /path/to/encoded
```

The default is 640×360 at 24 frames per second. Supply shot stems to render a subset, or use `--still 2.25` for a framing preview. The ashtray and balcony clips can be rendered at 960×540 with `--width 960 --height 540 seryoga_ashtray grisha_balcony`. For the 270-frame balcony clip, `--video-kbps 1710 grisha_balcony` limits the Android package size. The courtyard clips `grisha_call`, `grisha_wait`, and `grisha_hall` use `--width 640 --height 360 --video-kbps 740`. Set `LP_NUM_THREADS` to a suitable number of CPU threads and `MESA_SHADER_CACHE_DIR` to a writable directory when needed.

For a reference preview of `grisha_balcony`, compare the final camera against the playable courtyard view. Android draws that transition directly in the game.

The canal lift, bucket, and entry scenes are filmed at 854×480. To render just this extension, use `--module tools/birthday_films/extra_shots.py --width 854 --height 480 canal_lift canal_bucket denis_door` with the same assets, cast, and output options.

For the compact APK versions, encode the three silent masters with two-pass libx264 at 1490, 1660, and 1275 kbps respectively. Use the `slow` preset, `main` profile, and `yuv420p`. Then run the soundtrack command on the compact files.

The preview renderer writes H.264 yuv420p MP4s. The soundtrack script adds the original AAC mix while preserving the preview video streams.

```sh
python tools/birthday_films/soundtrack.py /path/to/encoded /path/to/mixed
python tools/birthday_films/verify_films.py /path/to/mixed --audio \
  --module tools/birthday_films/staged.py --module tools/birthday_films/hero_shots.py \
  --module tools/birthday_films/extra_shots.py \
  --manifest film-manifest.json
```
