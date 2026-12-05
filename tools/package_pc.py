#!/usr/bin/env python3
"""Make a portable Pearl Plaza story folder and ZIP using the Android game assets."""
import argparse
import hashlib
import json
import math
from pathlib import Path
import shutil
import zipfile

from pack_pc_assets import pack


ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'app/src/main/assets'
JAVA = ROOT / 'app/src/main/java/ru/pearl/walk'
PC = ROOT / 'pc'
FILES = ('index.html', 'style.css', 'story.js', 'cutscenes.js', 'story-audio.js', 'game.js',
         'collision.js', 'renderer.js', 'README.txt')


def digest(path):
    with path.open('rb') as source:
        return hashlib.file_digest(source, 'sha256').hexdigest()


def write_script(data, output, member):
    output.write_text(f'window.{member} = ' + json.dumps(data, ensure_ascii=True, separators=(',', ':'))
                      + ';\n', encoding='utf-8')


def package(args):
    story = json.loads((args.data / 'plaza-story.json').read_text(encoding='utf-8'))
    collision = json.loads((args.data / 'plaza-collision.json').read_text(encoding='utf-8'))
    world_hash = digest(ASSETS / 'world.json')
    if collision['revision'] != story['revision'] or collision['worldSha256'] != world_hash:
        raise ValueError('Story and collision export must use the current game map.')
    expected = story['inputHashes']
    wake_pose = 'story/artem_wakes.bin'
    if (expected.get('world.json') != world_hash or expected.get(wake_pose) != digest(ASSETS / wake_pose)
            or 'BirthdayScenario.java' not in expected or any(
                digest(JAVA / name) != sha for name, sha in expected.items() if name.endswith('.java'))):
        raise ValueError('Story export is stale. Run pc/export_story.py against the current Android source.')
    scenes = story['clips']
    if not scenes or any(not isinstance(clip.get('duration'), (int, float)) or
                         not math.isfinite(clip['duration']) or clip['duration'] <= 0 or
                         not isinstance(clip.get('cues'), list) for clip in scenes):
        raise ValueError('The story export must include the in-game scene timelines.')
    if not (args.cast / 'clinic-bench.bin').is_file():
        raise ValueError('Run the current Android ExportCast.java before packaging the PC version.')

    out = args.output
    out.mkdir(parents=True, exist_ok=True)
    for name in FILES:
        shutil.copyfile(PC / name, out / name)
    shutil.copyfile(ASSETS / 'CREDITS.txt', out / 'CREDITS.txt')
    shutil.copyfile(args.data / 'ground-relief.js', out / 'ground-relief.js')
    audio = {path.stem: path for path in (ASSETS / 'story-audio').glob('*.m4a') if path.is_file()}
    audio_names = []
    for scene in scenes:
        scene.pop('audio', None)
        source = audio.get(scene['id'])
        if source is None:
            continue
        name = f'story-audio/{source.name}'
        destination = out / name
        destination.parent.mkdir(exist_ok=True)
        shutil.copyfile(source, destination)
        scene['audio'] = name
        audio_names.append(name)
    write_script(story, out / 'story-data.js', 'PearlStory')
    write_script(collision, out / 'collision-data.js', 'PearlCollisionData')
    pack(ASSETS, args.packed, args.cast, out / 'assets.js')
    receipt = {'revision': story['revision'], 'worldSha256': world_hash,
               'edition': 'pc-story', 'clips': len(scenes), 'audioTracks': len(audio_names)}
    (out / 'build.json').write_text(json.dumps(receipt, indent=2) + '\n', encoding='utf-8')
    names = [*FILES, 'CREDITS.txt', 'ground-relief.js', 'story-data.js', 'collision-data.js', 'assets.js',
             'build.json', *audio_names]
    args.zip.parent.mkdir(parents=True, exist_ok=True)
    temporary = args.zip.with_suffix('.zip.partial')
    try:
        with zipfile.ZipFile(temporary, 'w', zipfile.ZIP_DEFLATED, compresslevel=6) as archive:
            for name in names:
                compression = zipfile.ZIP_STORED if name.endswith('.m4a') else zipfile.ZIP_DEFLATED
                archive.write(out / name, 'Pearl-Plaza-PC/' + name, compress_type=compression)
        temporary.replace(args.zip)
    finally:
        temporary.unlink(missing_ok=True)
    print(f'{args.zip}: {len(scenes)} in-game scenes, {len(audio_names)} audio tracks, '
          f'{args.zip.stat().st_size:,} bytes, {story["revision"]}')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--data', required=True, type=Path, help='Output directory of pc/export_story.py')
    parser.add_argument('--cast', required=True, type=Path, help='Output directory of ExportCast.java')
    parser.add_argument('--packed', type=Path, default=ROOT / 'app/build/generated/gameMeshes')
    parser.add_argument('--output', type=Path, required=True, help='Portable directory')
    parser.add_argument('--zip', type=Path, required=True, help='Portable ZIP path')
    package(parser.parse_args())


if __name__ == '__main__':
    main()
