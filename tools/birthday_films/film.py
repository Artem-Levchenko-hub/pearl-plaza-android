#!/usr/bin/env python3
"""Render authored scenes with the game's meshes and textures into Android MP4s."""
import argparse
from collections import OrderedDict
import importlib.util
import math
from pathlib import Path
import subprocess
import tempfile
import time

import numpy as np
from PIL import Image, ImageDraw, ImageFont

from cast import Hero, NPCs, accessories
from glscene import ARRAY_BUFFER, B, BLEND, DEPTH_TEST, F, FLOAT, S, U, GL, GameMesh, Program, projection
from mark_dog import DogModels
from props import PropModels, find_font
from stagekit import Prop

SKY_VERTEX = '''
attribute vec2 aPos;
varying mediump vec2 pos;
void main(){pos=aPos;gl_Position=vec4(aPos,1.,1.);}
'''
GAME_TEXTURES = (
    ('uGround', 'ground.webp'), ('uSign', 'sign.png'), ('uFace', 'human.jpg'),
    ('uCladding', 'cladding.jpg'), ('uDaylight', 'daylight.webp'), ('uElevation', 'south-facade.jpg'),
    ('uGrain', 'surfaces.webp'), ('uFoliage', 'foliage.png'),
)


class Backdrop:
    def __init__(self, gl, assets, packed):
        self.gl = gl
        source = (assets / 'sky.frag').read_text()
        if 'uniform vec2 uLens;' not in source:
            source = source.replace('uniform vec3 aim;', 'uniform vec3 aim;\nuniform vec2 uLens;')
            source = source.replace('vec3 ray=normalize(vec3(pos.x*aim.z*.53171,pos.y*.53171,1.));',
                                    'vec2 p=vec2(pos.x*aim.z,pos.y);\n'
                                    '    p=mat2(uLens.x,uLens.y,-uLens.y,uLens.x)*p;\n'
                                    '    vec3 ray=normalize(vec3(p,1.));')
        self.sky = Program(gl, SKY_VERTEX, source, 'game sky', ('aPos',))
        self.sky.use()
        self.sky.integer('clouds', 4)
        self.sky_buffer = gl.buffer(ARRAY_BUFFER, np.array((-1.,-1.,3.,-1.,-1.,3.), np.float32).tobytes())
        vertex = (assets / 'world.vert').read_text()
        fragment = (assets / 'world.frag').read_text()
        # A cutscene can reveal a matching interior within one existing façade bay.
        # Bind an empty box in every other shot and keep the game's world shaders.
        point = 'varying highp vec3 vFilmWorld;\n'
        vertex = vertex.replace('void main(){', point + 'void main(){\n    vFilmWorld=aPos;', 1)
        fragment = fragment.replace('void main(){', point +
            'uniform highp vec3 uFilmCutMin,uFilmCutMax;\nvoid main(){\n'
            '    if(uFilmCutMin.x<uFilmCutMax.x&&all(greaterThan(vFilmWorld,uFilmCutMin))'
            '&&all(lessThan(vFilmWorld,uFilmCutMax)))discard;\n', 1)
        self.program = Program(gl, '#define ENVIRONMENT_PASS\n' + vertex, fragment, 'game world')
        self.program.use()
        self.textures = []
        for unit, (uniform, path) in enumerate(GAME_TEXTURES):
            with Image.open(assets / path) as image:
                self.textures.append(gl.texture(image, unit, wrap_x=unit in (3,4)))
            self.program.integer(uniform, unit)
        self.empty_shadow = gl.texture(Image.new('RGBA', (1, 1), (0,0,0,0)), 2, mipmap=False)
        self.city = GameMesh(gl, packed / 'world.pmesh', assets / 'world.bin')
        self.grass = GameMesh(gl, packed / 'grass.pmesh', assets / 'grass.bin')

    def draw(self, frame, vp, lighting, time):
        gl, camera = self.gl, frame.camera
        for unit, texture in enumerate(self.textures):
            gl.bind_texture(unit, self.empty_shadow if unit == 2 else texture)
        x, y, z = (b-a for a, b in zip(camera.eye, camera.target))
        yaw = math.atan2(x, -z)
        pitch = math.atan2(-y, math.hypot(x,z))
        gl.enable(DEPTH_TEST, False)
        self.sky.use()
        self.sky.floats('aim', yaw, pitch, gl.width/gl.height)
        lens = math.tan(math.radians(camera.fov)*.5)
        self.sky.floats('uLens', lens*math.cos(camera.roll), lens*math.sin(camera.roll))
        self.sky.floats('uDayCycle', *lighting)
        gl.fn('glBindBuffer', None, U, U)(ARRAY_BUFFER, self.sky_buffer)
        gl.attribute(0, 2, FLOAT, 0, 8, 0)
        gl.arrays(3)
        gl.enable(DEPTH_TEST)
        program = self.program
        program.use()
        program.matrix('uVP', vp)
        program.floats('uEye', *camera.eye)
        low, high = frame.cutout or ((0.,0.,0.), (0.,0.,0.))
        program.floats('uFilmCutMin', *low)
        program.floats('uFilmCutMax', *high)
        lead_actor = next((a for a in frame.actors if a.name == 'denis'), None)
        x, y, z = camera.target if lead_actor is None else lead_actor.at
        program.floats('uActor', x, z, 0., y)
        program.floats('uDayCycle', *lighting)
        program.floats('uTime', time)
        self.city.draw(vp)
        self.grass.draw(vp, camera.eye, 32.)


class Titles:
    def __init__(self, width, height):
        self.width, self.height = width, height
        self.subtitle_font = ImageFont.truetype(find_font(True), max(15, round(height*.046)))
        self.small_font = ImageFont.truetype(find_font(True), max(12, round(height*.035)))
        self.cache = OrderedDict()

    def _wrap(self, draw, text, limit):
        lines = []
        for raw in text.splitlines():
            line = ''
            for word in raw.split():
                trial = (line + ' ' + word).strip()
                if line and draw.textlength(trial, font=self.subtitle_font) >= limit:
                    lines.append(line)
                    line = word
                else:
                    line = trial
            if line:
                lines.append(line)
        return lines[:4]

    def overlay(self, frame):
        key = frame.subtitle, frame.tag, frame.checklist
        if key in self.cache:
            return self.cache[key]
        width, height = self.width, self.height
        layer = Image.new('RGBA', (width, height))
        draw = ImageDraw.Draw(layer)
        margin = round(height * .055)
        if frame.tag:
            font, text = self.small_font, frame.tag
            length = draw.textlength(text, font=font)
            draw.rounded_rectangle((margin,margin,margin + length + 22,margin+27), radius=6, fill=(11,14,20,198))
            draw.text((margin+11,margin+13), text, font=font, fill=(245,243,237), anchor='lm')
        if frame.checklist is not None:
            font, text = self.small_font, f'Собрано: {frame.checklist}/5'
            length = draw.textlength(text, font=font)
            x = width - margin - length - 29
            draw.rounded_rectangle((x,margin,width-margin,margin+27), radius=6, fill=(11,14,20,193))
            draw.ellipse((x+9,margin+10,x+15,margin+16), fill=(171,220,192,247))
            draw.text((width-margin-9,margin+13), text, font=font, fill=(235,243,238), anchor='rm')
        if frame.subtitle:
            contents = frame.subtitle.split('\n', maxsplit=1)
            speaker, text = ('', contents[0]) if len(contents) == 1 else contents
            lines = self._wrap(draw, text, width - margin * 3)
            line_height = self.subtitle_font.size * 1.30
            speaker_room = (self.small_font.size + 6) if speaker else 0
            y = height - margin - line_height*len(lines) - speaker_room - 6
            fade_start = max(0, int(y)-20)
            for row in range(fade_start, height):
                amount = (row-fade_start) / (height-fade_start)
                draw.line((0,row,width,row), fill=(10,13,21,round(195*amount**.83)))
            if speaker:
                draw.text((width*.5,y+6), speaker.upper(), font=self.small_font, fill=(175,228,200,255), anchor='mt', stroke_width=1, stroke_fill=(12,18,23,200))
                y += speaker_room
            for line in lines:
                draw.text((width*.5,y+5), line, font=self.subtitle_font, fill=(255,251,241), anchor='mt',
                          stroke_width=1, stroke_fill=(9,10,13,225))
                y += line_height
        self.cache[key] = layer
        if len(self.cache) > 20:
            self.cache.popitem(last=False)
        return layer


class Film:
    def __init__(self, assets, packed, cast, width, height, *, artem_head=None, artem_portrait=None,
                 dog_assets=None):
        self.gl = GL(width, height)
        self.dog_assets = dog_assets or assets
        self.dogs = None
        try:
            self.backdrop = Backdrop(self.gl, assets, packed)
            self.npcs = NPCs(self.gl, cast, assets, artem_head=artem_head, artem_portrait=artem_portrait)
            self.hero = Hero(self.gl, packed, assets)
            self.props = PropModels(self.gl)
            self.titles = Titles(width, height)
            self.gl.check('opening film assets')
        except Exception:
            self.gl.close()
            raise

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.gl.close()

    def render(self, frame, time, subtitles=True):
        gl = self.gl
        camera = frame.camera
        vp = projection(camera, gl.width, gl.height)
        light = (frame.night, frame.dusk, *(frame.sun or (-.28, .94)))
        sun = (light[2], .92, light[3])
        gl.enable(DEPTH_TEST)
        gl.enable(BLEND, False)
        gl.fn('glClearColor', None, F, F, F, F)(.57,.62,.66,1.)
        gl.fn('glClear', None, U)(0x4100)
        if frame.world:
            self.backdrop.draw(frame, vp, light, time)
        n, d = frame.night, frame.dusk
        prop_light = (.98-.55*n+.07*d,.99-.48*n-.05*d,1.-.35*n-.10*d) if frame.world else (1.11-.14*n,1.04-.13*n,.95-.11*n)
        props = list(frame.props)
        for actor in frame.actors:
            if actor.scale > 0:
                props.extend(accessories(actor, time))
        self.props.set_camera(vp, camera.eye, prop_light, sun)
        self.props.draw(props)
        gl.bind_texture(2, self.backdrop.textures[2])
        gl.bind_texture(4, self.backdrop.textures[4])
        for actor in frame.actors:
            if actor.name == 'denis' and actor.scale > 0:
                self.hero.draw(actor, vp, camera.eye, light, time)
        people = [actor for actor in frame.actors if actor.name != 'denis' and actor.scale > 0]
        self.npcs.draw(people, vp, camera.eye, sun, light, not frame.world, time)
        if frame.dogs:
            if self.dogs is None:
                self.dogs = DogModels(gl, self.dog_assets)
            self.dogs.draw(frame.dogs, vp, prop_light, sun, camera.eye)
        shadows = [Prop('shadow', (a.at[0],a.at[1]+.013,a.at[2]), (.72*a.scale,.01,.60*a.scale), '#29313c', alpha=.28)
                   for a in frame.actors if a.shadow and a.scale > 0 and a.motion != 'air']
        shadows.extend(Prop('shadow', (dog.at[0], dog.at[1]+.016, dog.at[2]), (.72,.01,1.49), '#29313c',
                            yaw=dog.yaw, alpha=.31) for dog in frame.dogs)
        gl.enable(BLEND)
        gl.fn('glDepthMask', None, B)(0)
        self.props.set_camera(vp, camera.eye, prop_light, sun)
        self.props.draw(shadows, transparent=True)
        props.sort(key=lambda p: sum((x-y)**2 for x,y in zip(camera.eye,p.at)), reverse=True)
        self.props.draw(props, transparent=True)
        self.npcs.draw([a for a in people if a.name == 'grisha'], vp, camera.eye, sun, light,
                       not frame.world, time, glasses=True)
        gl.fn('glDepthMask', None, B)(1)
        gl.enable(BLEND, False)
        image = gl.read_pixels()
        if subtitles and (frame.subtitle or frame.tag or frame.checklist is not None):
            image.alpha_composite(self.titles.overlay(frame))
        return image.convert('RGB')


def encode(film, stage, duration, output, fps, *, subtitles=True, video_kbps=None):
    count = math.ceil(duration * fps)
    size = f'{film.gl.width}x{film.gl.height}'
    with tempfile.NamedTemporaryFile(prefix=f'.{output.stem}-', suffix='.partial', dir=output.parent, delete=False) as file:
        temporary = Path(file.name)
    quality = ['-crf', '20'] if video_kbps is None else ['-b:v', f'{video_kbps}k',
                '-maxrate', f'{round(video_kbps*1.13)}k', '-bufsize', f'{video_kbps}k']
    args = ['ffmpeg', '-hide_banner', '-loglevel', 'error', '-y', '-threads', '1',
            '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-video_size', size, '-framerate', str(fps), '-i', '-',
            '-map', '0:v:0', '-an', '-c:v', 'libx264', '-preset', 'veryfast', *quality, '-profile:v', 'main',
            '-vf', 'scale=out_color_matrix=bt709', '-pix_fmt', 'yuv420p', '-movflags', '+faststart', '-colorspace', 'bt709', '-color_primaries', 'bt709',
            '-color_trc', 'bt709', '-threads', '2', '-f', 'mp4', str(temporary)]
    began = time.monotonic()
    process = None
    try:
        process = subprocess.Popen(args, stdin=subprocess.PIPE)
        with process.stdin as stream:
            for i in range(count):
                seconds = i/fps
                image = film.render(stage(seconds), seconds, subtitles)
                stream.write(image.tobytes())
        if process.wait() != 0:
            raise RuntimeError(f'FFmpeg could not encode {output.name}')
        temporary.replace(output)
    except BaseException:
        if process is not None and process.poll() is None:
            process.terminate()
            process.wait()
        temporary.unlink(missing_ok=True)
        raise
    delay = time.monotonic() - began
    print(f'{output.name}: {count} frames at {fps:g} fps, {delay:.1f}s render', flush=True)


def load_shots(paths):
    shots = {}
    for index, path in enumerate(paths):
        spec = importlib.util.spec_from_file_location(f'birthday_shots_{index}', path)
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        overlap = shots.keys() & module.SHOTS.keys()
        if overlap:
            raise ValueError(f'Duplicate film shots: {", ".join(sorted(overlap))}')
        shots.update(module.SHOTS)
    return shots


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('shots', nargs='*', help='Shot stems, or all registered shots when empty')
    parser.add_argument('--assets', required=True, type=Path, help='Android app/src/main/assets path')
    parser.add_argument('--packed', type=Path, help='Generated gameMesh directory. Raw original .bin meshes are also supported')
    parser.add_argument('--cast', type=Path, help='Game NPC desktop export directory')
    parser.add_argument('--artem-head', type=Path, help='Override the game’s Artem GRP1 head')
    parser.add_argument('--artem-portrait', type=Path, help='Override the game’s Artem portrait texture')
    parser.add_argument('--dog-assets', type=Path, help='Override the game’s baked Mark Dog asset directory')
    parser.add_argument('--module', required=True, type=Path, action='append', help='Shot module with a SHOTS dictionary. Repeat for additional modules')
    parser.add_argument('--output', required=True, type=Path, help='Destination directory')
    parser.add_argument('--width', default=640, type=int)
    parser.add_argument('--height', default=360, type=int)
    parser.add_argument('--fps', default=24, type=int)
    parser.add_argument('--video-kbps', type=int, help='Target H.264 bitrate for a compact package')
    parser.add_argument('--still', default=None, type=float, help='Render a single still at this second for each selected shot')
    parser.add_argument('--no-titles', action='store_true', help='Hide cinematic subtitles and captions')
    options = parser.parse_args()
    if options.width < 2 or options.height < 2 or options.width % 2 or options.height % 2 or options.fps < 1:
        parser.error('width and height must be positive even numbers, and fps must be positive')
    if options.video_kbps is not None and options.video_kbps < 1:
        parser.error('--video-kbps must be a positive integer')
    if bool(options.artem_head) != bool(options.artem_portrait):
        parser.error('--artem-head and --artem-portrait must be supplied together')
    if options.artem_head and not all(p.is_file() for p in (options.artem_head, options.artem_portrait)):
        parser.error('the Artem head and portrait must both exist')
    shots = load_shots(options.module)
    names = options.shots or list(shots)
    unknown = [name for name in names if name not in shots]
    if unknown:
        parser.error(f'unknown shot: {", ".join(unknown)}')
    options.output.mkdir(parents=True, exist_ok=True)
    packed = options.packed or options.assets.parents[2] / 'build' / 'generated' / 'gameMeshes'
    with Film(options.assets, packed, options.cast, options.width, options.height,
              artem_head=options.artem_head, artem_portrait=options.artem_portrait,
              dog_assets=options.dog_assets) as film:
        print(film.gl.fn('glGetString', S, U)(0x1F01).decode(), flush=True)
        for name in names:
            duration, stage = shots[name]
            if options.still is None:
                encode(film, stage, duration, options.output / (name+'.mp4'), options.fps,
                       subtitles=not options.no_titles, video_kbps=options.video_kbps)
            else:
                t = max(0, min(options.still, duration))
                path = options.output / f'{name}-{t:.2f}.png'
                film.render(stage(t), t, not options.no_titles).save(path)
                print(path, flush=True)


if __name__ == '__main__':
    main()
