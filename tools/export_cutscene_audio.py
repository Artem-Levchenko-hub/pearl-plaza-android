#!/usr/bin/env python3
"""Build the original game music and effects as audio-only assets."""
from pathlib import Path
import subprocess

from export_live_cutscenes import shots
from soundtrack import RATE, soundtrack


def main():
    assets = Path(__file__).resolve().parents[1] / 'app/src/main/assets/story-audio'
    assets.mkdir(parents=True, exist_ok=True)
    durations = {name: seconds for name, (seconds, _) in shots().items()}
    durations['seryoga_ashtray'] = 49.5
    for name, seconds in durations.items():
        subprocess.run(['ffmpeg', '-nostdin', '-hide_banner', '-loglevel', 'error', '-y',
                        '-f', 'f32le', '-ar', str(RATE), '-ac', '2', '-i', 'pipe:0',
                        '-vn', '-c:a', 'aac', '-b:a', '64k', '-movflags', '+faststart',
                        str(assets / (name + '.m4a'))],
                       input=soundtrack(name, seconds).tobytes(), check=True)


if __name__ == '__main__':
    main()
