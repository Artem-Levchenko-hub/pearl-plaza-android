#!/usr/bin/env python3
"""Bake the authored birthday blocking into game camera, rig, and prop tracks."""
from argparse import ArgumentParser
from collections import Counter
from dataclasses import replace
import json
import math
from pathlib import Path
from struct import Struct
import sys
from tempfile import TemporaryDirectory

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'app/src/main/assets'
sys.path.insert(0, str(Path(__file__).resolve().parent / 'birthday_films'))

import balcony_shot
import extra_shots
import staged
from cast import CAST, Hero, _npc_pose, accessories, npc_hand, style_for
from hero_shots import ashtray_sergei
from mark_dog import STORY_CLIPS as DOG_CLIPS, DogActor
from props import _ink, shape
from stagekit import Camera, Frame, Prop, facing, local, rgb, smooth, transform
from story_sites import EXTERIORS


RATE = 24
NATIVE_SHOTS = {'arrival', 'vlad_dance', 'vlad_again', 'grisha_call'}
ACTOR_MODEL = {'grisha': 1, 'artem': 2, 'seryoga': 3, 'vlad_guest': 4}
CAST_SLOT = {name: i + 1 for i, name in enumerate(sorted(CAST.keys() - {'vlad_guest'}))}
CAST_SLOT['vlad_guest'] = max(CAST_SLOT.values()) + 1
PROP_MATERIAL = {'shadow': 2, 'smoke': 3, 'ear': 4}
# These records match BirthdayStageData and BirthdayStageProps on Android.
INT = Struct('<I')
HEADER = Struct('<4sIII')
VIEW = Struct('<20fI')
NPC = Struct('<II49f')
HERO = Struct('<47fI')
DOG = Struct('<I8f')
PROP = Struct('<II22f')
ASH_TRAY = (8.05, .896, 198.62)


class HeroMotion(Hero):
    """Use the existing joint solver without constructing its offline GL renderer."""

    def __init__(self):
        self.gait = np.fromfile(ASSETS / 'gait.bin', dtype='<f4').reshape((2, 64, 18))
        self.neutral_lean = self.gait[0, :, 12].mean()


def post_credits(seconds):
    # The bowl and storefront come from the current district mesh and game props.
    x, rim, z = ASH_TRAY
    drift = smooth(seconds, .0, 5.5)
    eye = (x + .19 - .06 * drift, rim + .31 - .047 * drift, z + .51 - .056 * drift)
    target = (x + .012, rim + .174, z + .012)
    yaw = facing((x, rim, z), eye)
    cheers = smooth(seconds, 1.35, 1.76) * (1. - smooth(seconds, 2.88, 3.35))
    actor = replace(ashtray_sergei(seconds, yaw=yaw, sorrow=.08),
                    at=(x + .019, rim - .016, z - .018), scale=.21,
                    arms=(.47, .86, .65 + .21 * cheers, 1.32 + .41 * cheers))
    hand = npc_hand(actor, seconds, right=True)
    glass = local(hand, actor.yaw, .005, .018, -.007)
    props = (Prop('cup', glass, (.031, .039, .031), '#79808e', shine=.72),
             Prop('torus', (glass[0], glass[1] + .0185, glass[2]),
                  (.032, .005, .032), '#c7bd9d', shine=.79))
    caption = staged.line(seconds, (1.15, 'Чуть раньше, у КБ'),
                          (3.44, 'Серёга\nДжинна встретите — скажите «пожалуйста».'),
                          (5.75, 'Серёга\nНу что, до встречи во второй части!'))
    return Frame(Camera(eye, target, fov=45, near=.024), (actor,), props,
                 night=.16, dusk=.56, subtitle=caption)


def shots():
    result = {name: entry for name, entry in (staged.SHOTS | extra_shots.SHOTS).items()
              if name not in NATIVE_SHOTS}
    result['grisha_balcony'] = (balcony_shot.DURATION, balcony_shot.grisha_balcony)
    result['post_credits'] = (5.75, post_credits)
    return result


def sampled_frames(duration, pose):
    # Include the last pose for a paused/finished frame, leaving scripted stops exclusive.
    for tick in range(math.ceil(duration * RATE) + 1):
        seconds = min(tick / RATE, math.nextafter(duration, 0))
        frame = pose(seconds)
        actors = []
        dogs = list(frame.dogs)
        for actor in frame.actors:
            if actor.name not in ('mark', 'mark_costume'):
                actors.append(actor)
                continue
            # Mark retains the game's dog rig wherever the older staging used a human stand-in.
            clip = {'walk': 'Walk', 'run': 'Run', 'air': 'Attack'}.get(actor.motion, 'Idle')
            dogs.append(DogActor(actor.at, actor.yaw, clip, seconds * 1.16,
                                 actor.gaze, actor.head_pitch))
        yield seconds, replace(frame, actors=tuple(actors), dogs=tuple(dogs))


def scene_props(frame, time):
    yield from frame.props
    for actor in frame.actors:
        if actor.scale <= 0.:
            continue
        yield from accessories(actor, time)
        if actor.shadow and actor.motion != 'air':
            x, y, z = actor.at
            yield Prop('shadow', (x, y + .013, z), (.72 * actor.scale, .01, .60 * actor.scale),
                       '#29313c', alpha=.28)
    for dog in frame.dogs:
        x, y, z = dog.at
        yield Prop('shadow', (x, y + .016, z), (.72, .01, 1.49), '#29313c', yaw=dog.yaw, alpha=.31)


def usable(prop):
    return prop.alpha > 0. and min(prop.size) > 0.


def sign_key(prop):
    return (prop.text, round(prop.size[0] / prop.size[1], 2))


def collect_props(scenes):
    kinds, labels = set(), set()
    for duration, pose in scenes.values():
        for time, frame in sampled_frames(duration, pose):
            for prop in scene_props(frame, time):
                if usable(prop):
                    kinds.add(prop.kind)
                    if prop.text:
                        labels.add(sign_key(prop))
    return sorted(kinds), sorted(labels)


def build_atlas(labels, output):
    images = sorted(((key, _ink(*key)) for key in labels), key=lambda item: -item[1].height)
    width, padding = 2048, 2
    placements = {}
    x = y = padding
    height = 0
    for key, image in images:
        if x + image.width + padding > width:
            x, y = padding, y + height + 2 * padding
            height = 0
        placements[key] = (x, y)
        x += image.width + 2 * padding
        height = max(height, image.height)
    atlas_height = 1 << (y + height + padding - 1).bit_length()
    if atlas_height > 2048:
        raise ValueError('Too many sign images for the stage texture')
    atlas = Image.new('RGBA', (width, atlas_height), (255, 255, 255, 0))
    rects = {}
    for key, image in images:
        x, y = placements[key]
        atlas.paste(image, (x, y))
        rects[key] = ((x + .5) / width, (y + .5) / atlas_height,
                      (x + image.width - .5) / width, (y + image.height - .5) / atlas_height)
    atlas.save(output)
    return rects


def write_shapes(kinds, output):
    with output.open('wb') as stream:
        stream.write(b'PCP1')
        stream.write(INT.pack(len(kinds)))
        for kind in kinds:
            mesh = shape(kind)
            stream.write(INT.pack(len(mesh)))
            stream.write(mesh.astype('<f4', copy=False).tobytes())


def prop_record(prop, kinds, ink):
    material = PROP_MATERIAL.get(prop.kind, 1 if prop.text else 0)
    return PROP.pack(kinds[prop.kind], material, *transform(prop)[:3].ravel(),
                     *rgb(prop.color), prop.alpha, prop.shine, prop.glow,
                     *(ink[sign_key(prop)] if prop.text else (0., 0., 0., 0.)))


def crossed_cut(previous, frame):
    if previous is None:
        return False
    old, new = previous.camera, frame.camera
    return (frame.world != previous.world or frame.cutout != previous.cutout
            or math.dist(old.eye, new.eye) > .66 or math.dist(old.target, new.target) > .72
            or abs(old.fov - new.fov) > 6.)


def write_frame(stream, frame, previous, time, hero_motion):
    camera = frame.camera
    flags = int(frame.world) | (int(frame.cutout is not None) << 1) | (int(crossed_cut(previous, frame)) << 2)
    low, high = frame.cutout or ((0., 0., 0.), (0., 0., 0.))
    stream.write(VIEW.pack(*camera.eye, *camera.target, camera.fov, camera.roll, camera.near, camera.far,
                           frame.night, frame.dusk, *(frame.sun or (-.28, .94)), *low, *high, flags))
    npc = [actor for actor in frame.actors if actor.name != 'denis' and actor.scale > 0.]
    stream.write(INT.pack(len(npc)))
    repeats = Counter()
    for actor in npc:
        style = style_for(actor.name)
        palette = tuple(channel for tone in style.palette for channel in rgb(tone))
        spread = actor.spread
        if actor.motion == 'dance':
            spread += .38 * actor.power + .20 * math.sin(actor.phase)
        pose = _npc_pose(actor, style, time)
        identity = CAST_SLOT[actor.name] * 16 + repeats[actor.name]
        repeats[actor.name] += 1
        stream.write(NPC.pack(ACTOR_MODEL.get(actor.name, 0), identity, *palette, *pose,
                              spread, actor.head_pitch, actor.roll, actor.scale,
                              actor.ear_flap if actor.name == 'grisha' else actor.head_lift))
    heroes = [actor for actor in frame.actors if actor.name == 'denis' and actor.scale > 0.]
    if len(heroes) > 1:
        raise ValueError('Multiple simultaneous Denis actors')
    stream.write(INT.pack(len(heroes)))
    for actor in heroes:
        hands = tuple(axis for hand in actor.hands for axis in hand) if actor.hands else (0.,) * 8
        stream.write(HERO.pack(*actor.at, actor.yaw, actor.pitch, actor.width * actor.scale, actor.scale,
                               *hero_motion._skeleton(actor, time), *hands, int(actor.pocket_seryoga)))
    stream.write(INT.pack(len(frame.dogs)))
    for dog in frame.dogs:
        stream.write(DOG.pack(DOG_CLIPS.index(dog.clip), *dog.at, dog.yaw, dog.clock, dog.blend,
                              dog.head_yaw, dog.head_pitch))


def dynamic_records(records, reused):
    seen = Counter()
    dynamic = []
    for prop in records:
        seen[prop] += 1
        if seen[prop] > reused[prop]:
            dynamic.append(prop)
    return dynamic


def write_scene(name, duration, pose, kinds, ink, motion, output, *, suffix='.bin'):
    samples = [(time, frame, tuple(prop_record(prop, kinds, ink)
                                  for prop in scene_props(frame, time) if usable(prop)))
               for time, frame in sampled_frames(duration, pose)]
    common = Counter(samples[0][2])
    for _, _, props in samples[1:]:
        common &= Counter(props)
        if not common:
            break
    static_props = tuple(common.elements())
    previous = None
    with (output / f'{name}{suffix}').open('wb') as stream:
        stream.write(HEADER.pack(b'PCS1', RATE, len(samples), len(static_props)))
        stream.writelines(static_props)
        for time, frame, props in samples:
            write_frame(stream, frame, previous, time, motion)
            dynamic = dynamic_records(props, common)
            stream.write(INT.pack(len(dynamic)))
            stream.writelines(dynamic)
            previous = frame
    return samples


def write_exteriors(kinds, ink, motion, output):
    for name, build in EXTERIORS.items():
        props = build()
        sign = next(prop for prop in props if prop.text)
        camera = Camera(local(sign.at, sign.yaw, z=-4.), sign.at)
        frame = Frame(camera, props=props)
        write_scene(name, 0., lambda _: frame, kinds, ink, motion, output, suffix='.site')


def dialogue_intervals(duration, samples):
    start, caption = 0., ''
    for time, frame, _ in samples:
        if frame.subtitle != caption:
            if caption and time > start:
                yield start, time, caption
            start, caption = time, frame.subtitle
    if caption and duration > start:
        yield start, duration, caption


def main():
    parser = ArgumentParser(description=__doc__)
    parser.add_argument('--out', type=Path, default=ASSETS / 'story')
    parser.add_argument('--cues', type=Path, help='Optional TSV of authored subtitle intervals')
    args = parser.parse_args()
    scenes = shots()
    args.out.parent.mkdir(parents=True, exist_ok=True)
    kinds, labels = collect_props(scenes)
    kind_indices = {kind: i for i, kind in enumerate(kinds)}
    motion = HeroMotion()
    cues = ['shot\tduration\tstart\tend\tsubtitle_json']
    with TemporaryDirectory(prefix='live-cutscenes-', dir=args.out.parent) as cache:
        scratch = Path(cache)
        ink = build_atlas(labels, scratch / 'ink.png')
        write_shapes(kinds, scratch / 'props.bin')
        for name, (duration, pose) in scenes.items():
            samples = write_scene(name, duration, pose, kind_indices, ink, motion, scratch)
            for start, end, caption in dialogue_intervals(duration, samples):
                text = json.dumps(caption, ensure_ascii=False)
                cues.append(f'{name}\t{duration:g}\t{start:.4f}\t{end:.4f}\t{text}')
            size = (scratch / f'{name}.bin').stat().st_size
            print(f'{name}: {len(samples)} keyframes at {RATE} Hz, {size:,} bytes')
        write_exteriors(kind_indices, ink, motion, scratch)
        args.out.mkdir(exist_ok=True)
        for asset in scratch.iterdir():
            asset.replace(args.out / asset.name)
    if args.cues is not None:
        args.cues.parent.mkdir(parents=True, exist_ok=True)
        args.cues.write_text('\n'.join(cues) + '\n', encoding='utf-8')
    print(f'{len(scenes)} scenes, {len(kinds)} reusable meshes, {len(labels)} sign labels')


if __name__ == '__main__':
    main()
