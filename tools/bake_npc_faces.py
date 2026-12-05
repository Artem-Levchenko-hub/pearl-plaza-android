#!/usr/bin/env python3
"""Bake the human face bank from MakeHuman CC0 assets and a Forma eyeball."""
import argparse
from collections import defaultdict
from dataclasses import dataclass
import gzip
from pathlib import Path
import struct
import subprocess
import tempfile

import numpy as np
from PIL import Image, ImageEnhance, ImageFilter


# The order matches NpcDialogue.Actor. Most age and shape changes stay within the young/adult range.
# Skin, age/body target, age blend, hair, iris, nose depth, chin width, fullness.
CAST = (
    ('young_caucasian_female2', 'caucasian-female', .05, 'bob02', 'grey', -.25, -.35, -.15),
    ('young_caucasian_male', 'caucasian-male', .12, 'short02', 'bluegreen', .29, .27, -.22),
    ('young_caucasian_female', 'caucasian-female', .02, 'ponytail01', 'brown', -.27, -.22, .34),
    ('young_caucasian_male2', 'caucasian-male', .10, 'short03', 'grey', -.23, .44, .05),
    ('young_asian_female', 'asian-female', .02, 'bob02', 'brown', .01, -.10, .18),
    ('middleage_caucasian_male', 'caucasian-male', .35, 'short04', 'brown', .47, .45, .35),
    ('middleage_caucasian_female', 'caucasian-female', .38, 'long01', 'grey', .14, -.13, -.18),
    ('young_asian_male', 'asian-male', .08, 'short01', 'brown', .33, .10, -.19),
    ('young_caucasian_female2', 'caucasian-female', .19, 'long01', 'brown', .36, .18, .27),
    ('young_african_male', 'african-male', .04, 'afro01', 'brown', -.19, .20, -.32),
    ('young_caucasian_female', 'caucasian-female', .13, 'ponytail01', 'bluegreen', .33, -.44, -.27),
    ('old_caucasian_male', 'caucasian-male', .56, 'short04', 'grey', .35, .53, -.18),
    ('old_caucasian_female', 'caucasian-female', .55, 'bob02', 'bluegreen', .25, -.19, .31),
)
LIZA, VLAD = len(CAST), len(CAST) + 1
CAST += (
    ('young_caucasian_female', 'caucasian-female', .03, 'ponytail01', 'bluegreen', -.18, -.38, -.14),
    ('young_caucasian_male2', 'caucasian-male', .06, 'short02', 'grey', .07, .22, -.18),
)
# Fit the two portraits separately. The same morphs are used for the neck and hands.
STORY_MORPHS = {
    LIZA: (('head-oval', .25), ('forehead-temple-incr', .21), ('forehead-scale-vert-incr', .16),
           ('chin-height-decr', .13), ('nose-scale-horiz-decr', .23), ('nose-point-width-decr', .20),
           ('mouth-lowerlip-volume-incr', .25), ('mouth-upperlip-volume-incr', .10),
           ('mouth-cupidsbow-incr', .24), ('mouth-scale-horiz-decr', .16),
           ('eyebrows-angle-up', .15), ('eyebrows-trans-up', .08)),
    VLAD: (('head-rectangular', .23), ('forehead-scale-vert-incr', .14), ('chin-jaw-drop-incr', .20),
           ('chin-prominent-incr', .18), ('nose-scale-horiz-decr', .12), ('mouth-scale-horiz-incr', .23),
           ('mouth-angles-up', .44), ('mouth-dimples-in', .13), ('eyebrows-trans-down', .12)),
}
HAIR_TINT = {LIZA: (.66, .59, .55), VLAD: (1.15, 1.10, .96)}
SIDE_LEAD = {'bob02': 1, 'ponytail01': 1, 'long01': 1}
ATLAS_SIZE = 2048
PAD = 7
SKIN, EYE, HAIR, BROW = 7, 8, 9, 10


def read_obj(path):
    positions, uv, groups = [], [], defaultdict(list)
    group = 'default'
    with path.open() as source:
        for line in source:
            fields = line.split()
            if not fields or fields[0].startswith('#'):
                continue
            tag, *args = fields
            if tag == 'v':
                positions.append(tuple(map(float, args[:3])))
            elif tag == 'vt':
                uv.append(tuple(map(float, args[:2])))
            elif tag == 'g':
                group = args[0]
            elif tag == 'f':
                groups[group].append(tuple(
                    (int(corner.split('/')[0]) - 1,
                     int((corner.split('/') + [''])[1] or '1') - 1)
                    for corner in args))
    return np.array(positions), np.array(uv), groups


def faces_of(groups):
    return [face for faces in groups.values() for face in faces]


def triangles(faces, reverse=False):
    for face in faces:
        for i in range(1, len(face) - 1):
            yield (face[0], face[i + 1], face[i]) if reverse else (face[0], face[i], face[i + 1])


def follow(mesh_file, base):
    """Apply the original MakeHuman proxy's barycentric scalp/eyelid binding."""
    fitted = []
    scale = np.ones(3)
    for line in mesh_file.read_text().splitlines():
        fields = line.split()
        if not fields or fields[0].startswith('#'):
            continue
        if fields[0] in ('x_scale', 'y_scale', 'z_scale'):
            axis = 'xyz'.index(fields[0][0])
            first, second = map(int, fields[1:3])
            scale[axis] = abs(base[second, axis] - base[first, axis]) / float(fields[3])
        elif len(fields) == 9 and fields[0].lstrip('-').isdigit():
            anchors = base[list(map(int, fields[:3]))]
            weights = np.array(fields[3:6], dtype=float)
            fitted.append(weights @ anchors + scale * np.array(fields[6:], dtype=float))
        elif len(fields) == 1 and fields[0].isdigit():
            fitted.append(base[int(fields[0])])
    return np.array(fitted)


def target(folder, key, amount, body):
    path = folder / (key + '.target.gz')
    if not path.is_file():
        path = next(folder.rglob(path.name))
    with gzip.open(path, 'rt') as stream:
        data = np.loadtxt(stream)
    body[data[:, 0].astype(int)] += data[:, 1:] * amount


def fitted_human(base, targets, profile, index):
    _, shape, age, _, _, nose, chin, fullness = profile
    body = base.copy()
    target(targets, shape + '-young', 1 - age, body)
    if age:
        target(targets, shape + '-old', age, body)
    for morph, amount in (('nose-scale-depth', nose), ('chin-width', chin), ('head-fat', fullness)):
        if amount:
            target(targets, morph + ('-incr' if amount > 0 else '-decr'), abs(amount), body)
    for morph, amount in STORY_MORPHS.get(index, ()):
        target(targets, morph, amount, body)
    for side in ('l', 'r'):
        if index == LIZA:
            target(targets, f'{side}-cheek-bones-incr', .22, body)
            target(targets, f'{side}-eye-corner2-up', .11, body)
        elif index == VLAD:
            target(targets, f'{side}-eye-height2-decr', .15, body)
            target(targets, f'{side}-ear-flap-incr', .08, body)
    return body


def texture(folder):
    material = next(folder.glob('*.mhmat'))
    image = next(line.split(maxsplit=1)[1].strip() for line in material.read_text().splitlines()
                 if line.startswith('diffuseTexture '))
    return folder / image


class Atlas:
    def __init__(self):
        self.tiles = {}
        self.placements = {}

    def tile(self, key, path, coordinates, max_size, bump=False):
        if key in self.tiles:
            return
        source = Image.open(path).convert('RGBA')
        uv = np.array(coordinates)
        lo, hi = np.maximum(0, uv.min(0) - .007), np.minimum(1, uv.max(0) + .007)
        box = (int(lo[0] * source.width), int((1 - hi[1]) * source.height),
               int(np.ceil(hi[0] * source.width)), int(np.ceil((1 - lo[1]) * source.height)))
        rect = np.array([box[0] / source.width, box[1] / source.height,
                         box[2] / source.width, box[3] / source.height])
        pixels = source.crop(box)
        pixels.thumbnail(max_size, Image.Resampling.LANCZOS)
        if key[0] == 'iris':
            pixels = ImageEnhance.Color(pixels).enhance(.50)
            pixels = ImageEnhance.Brightness(pixels).enhance(.92)
        if key[0] == 'hair' and len(key) == 3:
            rgba = np.array(pixels)
            rgba[:, :, :3] = np.clip(rgba[:, :, :3] * key[2], 0, 255).astype(np.uint8)
            pixels = Image.fromarray(rgba)
        if key[0] == 'brow':
            strands = pixels.getchannel('A')
            pixels = Image.new('RGBA', pixels.size, (*key[2], 255))
            pixels.putalpha(strands)
        if bump:
            lum = pixels.convert('L')
            local = np.asarray(lum, dtype=float) - np.asarray(lum.filter(ImageFilter.GaussianBlur(2)), dtype=float)
            pixels.putalpha(Image.fromarray(np.clip(180 + local * 2.3, 0, 255).astype(np.uint8)))
        self.tiles[key] = (rect, pixels)

    def pack(self, path):
        canvas = Image.new('RGBA', (ATLAS_SIZE, ATLAS_SIZE))
        heights = np.zeros(ATLAS_SIZE, dtype=int)
        order = sorted(self.tiles.items(), key=lambda entry: -entry[1][1].height)
        for key, (rect, image) in order:
            w, h = image.size
            extent = w + PAD * 2
            top = np.lib.stride_tricks.sliding_window_view(heights, extent).max(axis=1)
            x = int(top.argmin())
            y = int(top[x])
            if y + h + 2 * PAD > ATLAS_SIZE:
                raise ValueError('Face atlas is full')
            heights[x:x + extent] = y + h + 2 * PAD
            padded = np.pad(np.asarray(image), ((PAD, PAD), (PAD, PAD), (0, 0)), mode='edge')
            canvas.paste(Image.fromarray(padded), (x, y))
            self.placements[key] = (rect, np.array([x + PAD, y + PAD]), np.array([w, h]))
        canvas.save(path, method=6, quality=84, exact=True)

    def uv(self, key, coordinates):
        rect, offset, size = self.placements[key]
        uv = np.array(coordinates) * (1, -1) + (0, 1)
        return (offset + (uv - rect[:2]) / (rect[2:] - rect[:2]) * size) / ATLAS_SIZE


@dataclass
class Section:
    pos: np.ndarray
    tex: np.ndarray
    faces: list
    tile: object
    material: int
    reverse: bool = True


def bake_face(args, base, uv, joints, head, proxy, sphere, atlas, profile, index):
    skin, _, _, hair, iris, _, _, _ = profile
    body = fitted_human(base, args.targets, profile, index)
    neck = body[joints['joint-neck']].mean(axis=0)
    # Affix the neck to the existing mobile skeleton. Taper the original shoulder below the collar.
    def local(vertices):
        positions = (vertices - neck) * np.array([.101, .101, -.101]) + (0, 1.482, .016)
        collar = np.clip((positions[:, 1] - 1.45) / .08, 0, 1)
        positions[:, 0] *= .76 + collar * .24
        low = positions[:, 1] < 1.49
        positions[low, 1] = 1.49 + (positions[low, 1] - 1.49) * 1.60
        return positions

    sections = []
    skin_pos = local(body)
    skin_image = texture(args.pack / 'skins' / skin)
    throat = np.array(sorted({(v, t) for f in head['face'] for v, t in f}))
    distance = np.linalg.norm(skin_pos[throat[:, 0]] - (0, 1.465, -.054), axis=1)
    coordinates = uv[throat[np.argsort(distance)[:25], 1]]
    skin_pixels = Image.open(skin_image).convert('RGB')
    coordinates = np.clip(coordinates * (1, -1) + (0, 1), 0, .9999)
    pixels = [skin_pixels.getpixel((int(u * skin_pixels.width), int(v * skin_pixels.height)))
              for u, v in coordinates]
    skin_tone = np.rint(np.median(pixels, axis=0)).astype(int)
    for label, faces in head.items():
        key = skin, label
        atlas.tile(key, skin_image, [uv[t] for f in faces for _, t in f],
                   (345, 530) if label == 'face' else (105, 115), bump=True)
        sections.append(Section(skin_pos, uv, faces, key, SKIN))

    # Real sclera/iris material follows the curved surface of Forma's watertight spherical mesh.
    eye_image = args.pack / 'eyes' / 'materials' / (iris + '_eye.png')
    for side in ('l', 'r'):
        fixed = body[joints[f'joint-{side}-eye']].mean(axis=0)
        center = local(fixed.reshape(1, 3))[0]
        center[2] -= .0004
        pos, faces = sphere
        eye_uv = pos[:, :2] * (17.2, 17.2) + (.707, .705)
        key = 'iris', iris
        atlas.tile(key, eye_image, eye_uv, (122, 122))
        sections.append(Section(center + pos * (1.077, 1.077, 1.077), eye_uv,
                                faces, key, EYE, reverse=False))

    path, uvs, faces = proxy[hair]
    fitted = follow(path / (hair + '.mhclo'), body)
    if len(fitted) <= max(v for f in faces for v, _ in f):
        raise ValueError(f'Incomplete {hair} scalp binding')
    if hair in SIDE_LEAD:
        # A small swept part distinguishes residents that share a licensed hairstyle.
        fitted[:, 0] += (.027 if index % 3 == 0 else -.016) * np.maximum(0, fitted[:, 1] - 7.3)
    hair_pos = local(fitted)
    if index == LIZA:
        # Gather the hanging part of the ponytail at the back of her head.
        tail = np.clip((hair_pos[:, 2] - .072) / .075, 0, 1)
        low = np.clip((1.635 - hair_pos[:, 1]) / .16, 0, 1)
        hair_pos[:, 1] += .12 * tail * low
        hair_pos[:, 2] -= .037 * tail * low
    elif index == VLAD:
        # Short tapered sides with the front brushed upward and across.
        front = np.clip((.025 - hair_pos[:, 2]) / .10, 0, 1)
        crown = np.clip((hair_pos[:, 1] - 1.66) / .08, 0, 1)
        temple = np.clip((np.abs(hair_pos[:, 0]) - .038) / .044, 0, 1)
        hair_pos[:, 0] *= 1 - .072 * temple * (1 - crown)
        hair_pos[:, 0] += .010 * front * crown
        hair_pos[:, 1] += front * (.020 * (1 - crown) * (1 - temple) + .008 * crown)
    key = ('hair', hair, HAIR_TINT[index]) if index in HAIR_TINT else ('hair', hair)
    atlas.tile(key, texture(path), [uvs[t] for f in faces for _, t in f], (310, 316))
    sections.append(Section(hair_pos, uvs, faces, key, HAIR))
    brows = 'eyebrow003' if index == LIZA else ('eyebrow001' if index % 2 == 0 else 'eyebrow004')
    path, uvs, faces = proxy[brows]
    brow_color = (95, 73, 61) if hair == 'bob02' or index == VLAD else (63, 43, 34)
    key = 'brow', brows, brow_color
    atlas.tile(key, texture(path), [uvs[t] for f in faces for _, t in f], (156, 105))
    sections.append(Section(local(follow(path / (brows + '.mhclo'), body)), uvs, faces, key, BROW))
    return sections, float(local(body[joints['joint-mouth']])[..., 1].mean()), skin_tone


def encode(sections, atlas):
    # A tenth of a millimetre is below the pixel footprint even in dialogue shots.
    stride = struct.calcsize('<3h3b4B')
    data = bytearray()
    indices = []
    for section in sections:
        points = section.pos
        norms = np.zeros_like(points)
        faces = list(triangles(section.faces, reverse=section.reverse))
        xyz = np.array([[v for v, _ in face] for face in faces])
        cross = np.cross(points[xyz[:, 1]] - points[xyz[:, 0]], points[xyz[:, 2]] - points[xyz[:, 0]])
        for i in range(3):
            np.add.at(norms, xyz[:, i], cross)
        norms /= np.maximum(1.e-8, np.linalg.norm(norms, axis=1, keepdims=True))
        uv = np.clip(np.rint(atlas.uv(section.tile, section.tex) * 4095), 0, 4095).astype(int)
        remap = {}
        for face in faces:
            for corner in face:
                if corner not in remap:
                    vertex, t = corner
                    u, v = uv[t]
                    remap[corner] = len(data) // stride
                    n = np.clip(np.rint(norms[vertex] * 127), -127, 127).astype(int)
                    p = np.rint(points[vertex] * 10000).astype(int)
                    data.extend(struct.pack('<3h3b4B', *p, *n,
                                            u >> 4, v >> 4, (u & 15) * 16 + (v & 15),
                                            section.material))
                indices.append(remap[corner])
    return data, struct.pack('<' + 'H' * len(indices), *indices)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for flag in ('base', 'targets', 'pack', 'forma', 'output'):
        parser.add_argument('--' + flag, required=True, type=Path)
    args = parser.parse_args()
    base, uv, groups = read_obj(args.base)
    joints = {key: sorted({i for f in group for i, _ in f})
              for key, group in groups.items() if key.startswith('joint-')}
    head = defaultdict(list)
    for f in groups['body']:
        if min(base[i, 1] for i, _ in f) > 5.63:
            head['face' if min(uv[t, 0] for _, t in f) > .65 else 'seams'].append(f)
    proxies = {}
    for name in {p[3] for p in CAST}:
        directory = args.pack / 'hair' / name
        _, chart, mesh = read_obj(directory / (name + '.obj'))
        proxies[name] = directory, chart, faces_of(mesh)
    for name in ('eyebrow001', 'eyebrow003', 'eyebrow004'):
        directory = args.pack / 'eyebrows' / name
        _, chart, mesh = read_obj(directory / (name + '.obj'))
        proxies[name] = directory, chart, faces_of(mesh)
    with tempfile.TemporaryDirectory(prefix='forma-eye-') as work:
        work = Path(work)
        recipe = work / 'eye.forma'
        recipe.write_text('eye = sphere(0.0122) | decimate(0.45) | smooth(angle=78)\n')
        result = work / 'eye.obj'
        subprocess.run([args.forma, 'eval', '--strict', '--out', result, recipe], check=True)
        points, _, parts = read_obj(result)
        sphere = points, [tuple((v, v) for v, _ in f) for f in faces_of(parts)]
    atlas = Atlas()
    # Keep the same atlas regions for NPCs that share a color or strand material.
    portraits = [bake_face(args, base, uv, joints, head, proxies, sphere, atlas, p, i)
                 for i, p in enumerate(CAST)]
    args.output.mkdir(parents=True, exist_ok=True)
    atlas.pack(args.output / 'resident-faces.webp')
    with (args.output / 'resident-faces.npf').open('wb') as raw:
        with gzip.GzipFile(filename='', fileobj=raw, mode='wb', mtime=0, compresslevel=9) as bank:
            bank.write(b'NPF3' + struct.pack('<H', len(portraits)))
            for i, (sections, mouth, skin_tone) in enumerate(portraits):
                vertices, indices = encode(sections, atlas)
                bank.write(struct.pack('<IIf3B', len(vertices) // 13, len(indices) // 2, mouth, *skin_tone))
                bank.write(vertices)
                bank.write(indices)
                print(f'{i + 1:2} {len(vertices) // 13:5} vertices {len(indices) // 6:5} triangles')


if __name__ == '__main__':
    main()
