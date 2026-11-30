"""Verify the packaged 3D scenes and their local sound assets."""
from pathlib import Path
import sys
from zipfile import ZIP_STORED, ZipFile


ROOT = Path(__file__).resolve().parents[1] / 'app/src/main/assets'


def check(apk):
    stages = {p.stem for p in (ROOT / 'story').glob('*.bin')} - {'props'}
    if len(stages) != 18:
        raise ValueError(f'Expected 18 authored 3D scenes, got {len(stages)}')
    native = {'arrival', 'vlad_dance', 'park_mark', 'mark_bond', 'vlad_again', 'seryoga_ashtray'}
    audio = {f'story-audio/{name}.m4a' for name in stages | native}
    scenes = {f'story/{name}.bin' for name in stages | {'props'}} | {'story/ink.png', 'seryoga-thimble.bin'}

    with ZipFile(apk) as archive:
        if any(name.lower().endswith('.mp4') for name in archive.namelist()):
            raise ValueError('An MP4 remains in the game package')
        for name in sorted(scenes | audio):
            info = archive.getinfo('assets/' + name)
            if name in audio and info.compress_type != ZIP_STORED:
                raise ValueError(f'{name} needs an openable audio file descriptor')
            if archive.read(info) != (ROOT / name).read_bytes():
                raise ValueError(f'{name} differs from its source asset')
    print(f'{len(stages)} authored 3D scenes, {len(audio)} audio tracks and Seryoga’s thimble verified, no MP4 assets.')


if __name__ == '__main__':
    check(sys.argv[1])
