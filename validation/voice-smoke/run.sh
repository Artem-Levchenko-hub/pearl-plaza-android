#!/usr/bin/env bash
set -euo pipefail
: "${ANDROID_SERIAL:?Set ANDROID_SERIAL to the disposable cloud emulator}"

adb_cloud() { adb -s "$ANDROID_SERIAL" "$@"; }

qemu="$(adb_cloud shell getprop ro.kernel.qemu | tr -d '\r')"
sdk="$(adb_cloud shell getprop ro.build.version.sdk | tr -d '\r')"
if [[ "$qemu" != 1 || "$sdk" != 28 ]]; then
    echo "Expected the cloud Android 9 emulator, found emulator=$qemu API=$sdk" >&2
    exit 1
fi

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.."
export PEARL_VOICE_SMOKE_SOURCE="$PWD/validation/voice-smoke"
fixture="$(mktemp -d)"
trap 'rm -rf -- "$fixture"' EXIT
mkdir -- "$fixture/assets"
export PEARL_VOICE_SMOKE_ASSETS="$fixture/assets"
synth="$(command -v espeak-ng || command -v espeak)"
"$synth" -v ru -s 138 -w "$fixture/russian.wav" 'Привет, как дела?'
ffmpeg -v error -i "$fixture/russian.wav" -af apad=pad_dur=2 -ar 16000 -ac 1 \
    -f s16le "$fixture/assets/russian.pcm"

cat >"$fixture/voice-smoke.init.gradle" <<'GRADLE'
gradle.beforeProject { project ->
    if (project.path == ':app') {
        project.plugins.withId('com.android.application') {
            project.extensions.getByName('androidComponents').finalizeDsl { android ->
                android.defaultConfig.testInstrumentationRunner = 'ru.pearl.walk.NpcVoiceSmoke'
                android.sourceSets.androidTest.java.srcDir(System.getenv('PEARL_VOICE_SMOKE_SOURCE'))
                android.sourceSets.androidTest.assets.srcDir(System.getenv('PEARL_VOICE_SMOKE_ASSETS'))
            }
        }
    }
}
GRADLE

# The exact tested debug game must already be installed on this emulator with the same signature.
adb_cloud shell pm path ru.pearl.walk
bash ./gradlew --init-script "$fixture/voice-smoke.init.gradle" :app:assembleDebugAndroidTest
adb_cloud install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

instrument() {
    local output
    output="$(timeout 120 adb -s "$ANDROID_SERIAL" shell am instrument -w -e mode "$1" \
        ru.pearl.walk.test/ru.pearl.walk.NpcVoiceSmoke)"
    printf '%s\n' "$output"
    [[ "$output" == *'INSTRUMENTATION_RESULT: voice_smoke=PASS'* ]] &&
        [[ "$output" == *'INSTRUMENTATION_CODE: -1'* ]]
}
adb_cloud shell pm revoke ru.pearl.walk android.permission.RECORD_AUDIO
instrument denied
adb_cloud shell pm grant ru.pearl.walk android.permission.RECORD_AUDIO
instrument granted
