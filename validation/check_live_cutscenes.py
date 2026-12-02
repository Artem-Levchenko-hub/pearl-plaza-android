"""Verify the packaged 3D scenes and their local sound assets."""
from pathlib import Path
from struct import Struct
import sys
from zipfile import ZIP_STORED, ZipFile


ROOT = Path(__file__).resolve().parents[1] / 'app/src/main/assets'
EXTERIORS = {
    'bakery-exterior.site': ('bakery_liza.bin',),
    'grisha-exterior.site': ('grisha_wait.bin', 'grisha_balcony.bin'),
}
DENIS_ENTRANCE = 'denis-exterior.site'
PCS_HEADER = Struct('<4sIII')
PROP = Struct('<II22f')


def read_scenery(path):
    wire = path.read_bytes()
    magic, _, frames, count = PCS_HEADER.unpack_from(wire)
    if magic != b'PCS1' or len(wire) < PCS_HEADER.size + count * PROP.size:
        raise ValueError(f'Invalid scenery records in {path.name}')
    start = PCS_HEADER.size
    return frames, set(PROP.iter_unpack(wire[start:start + count * PROP.size]))


def check_exteriors(root):
    for name, shots in EXTERIORS.items():
        frames, exterior = read_scenery(root / 'story' / name)
        if frames != 1 or not any(prop[1] == 1 for prop in exterior):
            raise ValueError(f'{name} needs a static exterior with a sign')
        for shot in shots:
            _, scenery = read_scenery(root / 'story' / shot)
            if not exterior <= scenery:
                raise ValueError(f'{shot} has different scenery from gameplay at {name}')
    folder = root / 'story'
    frames, exterior = read_scenery(folder / DENIS_ENTRANCE)
    _, door = read_scenery(folder / 'denis_door.bin')
    entrance = exterior & door
    party = (folder / 'denis_party.bin').read_bytes()
    if frames != 1 or len(entrance) < 2 or not any(prop[1] == 1 for prop in entrance):
        raise ValueError('Denis needs the signed playable entrance in the door scene')
    if any(PROP.pack(*prop) not in party for prop in entrance):
        raise ValueError('The same entrance must appear in the opening of the party scene')


def check(apk):
    check_exteriors(ROOT)
    stages = {p.stem for p in (ROOT / 'story').glob('*.bin')} - {'props'}
    if len(stages) != 18:
        raise ValueError(f'Expected 18 3D sets, got {len(stages)}')
    native = {'arrival', 'vlad_dance', 'park_mark', 'mark_bond', 'vlad_again', 'seryoga_ashtray', 'grisha_call',
              'hat_shop', 'chalk_circle'}
    audio = {f'story-audio/{name}.m4a' for name in stages | native}
    scenes = {f'story/{name}.bin' for name in stages | {'props'}} | {'story/ink.png', 'seryoga-thimble.bin'}
    scenes.update(f'story/{name}' for name in EXTERIORS)
    scenes.add(f'story/{DENIS_ENTRANCE}')
    scenes.update({'mark-dog.bin', 'grisha-hall.json', 'grisha-hall-poses.bin', 'artem-jacket-motion.bin'})
    music = 'story-audio/grisha_hall_fight.ogg'
    play_voice = {f'res/raw/denis_{scene}.ogg' for scene in ('mark_chase', 'clinic_bench', 'grisha_wait', 'grisha_balcony')}
    play_voice.update(f'res/raw/{name}.ogg' for name in (
        'clinic_man_request', 'clinic_man_offer', 'clinic_man_confirmation',
        'clinic_nurse_reply', 'clinic_nurse_price', 'clinic_nurse_agreement',
        'boat_denis_intro', 'boat_passenger_reply', 'boat_denis_outro', 'police_window', 'school_elephant'))

    with ZipFile(apk) as archive:
        if any(name.lower().endswith('.mp4') for name in archive.namelist()):
            raise ValueError('An MP4 remains in the game package')
        for name in sorted(scenes | audio | {music}):
            info = archive.getinfo('assets/' + name)
            if (name in audio or name == music) and info.compress_type != ZIP_STORED:
                raise ValueError(f'{name} needs an openable audio file descriptor')
            if archive.read(info) != (ROOT / name).read_bytes():
                raise ValueError(f'{name} differs from its source asset')
        for name in sorted(play_voice):
            if archive.read(name) != (ROOT.parent / name).read_bytes():
                raise ValueError(f'{name} differs from its gameplay voice asset')
    print(f'{len(stages)} 3D sets, {len(audio)} scene tracks, {len(play_voice)} gameplay voices and hallway assets verified.')


if __name__ == '__main__':
    check(sys.argv[1])
