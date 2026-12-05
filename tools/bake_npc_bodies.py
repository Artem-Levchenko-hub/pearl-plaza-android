#!/usr/bin/env python3
"""Fit MakeHuman CC0 clothes and anatomy to the residents' game skeleton."""
import argparse
from dataclasses import dataclass
import gzip
import json
from pathlib import Path
import struct
import sys

import bpy
import numpy as np
from PIL import Image, ImageFilter

sys.path.insert(0, str(Path(__file__).resolve().parent))
from bake_npc_faces import Atlas, CAST, LIZA, VLAD, fitted_human, read_obj, texture  # noqa: E402


WARDROBE = (
    ('female_casualsuit01', 'shoes03'),
    ('male_elegantsuit01', 'shoes06'),
    ('female_casualsuit02', 'shoes03'),
    ('male_casualsuit03', 'shoes01'),
    ('female_sportsuit01', 'shoes01'),
    ('male_casualsuit04', 'shoes06'),
    ('female_elegantsuit01', 'shoes06'),
    ('male_casualsuit05', 'shoes03'),
    ('female_casualsuit02', 'shoes06'),
    ('male_casualsuit06', 'shoes01'),
    ('female_elegantsuit01', 'shoes03'),
    ('male_casualsuit02', 'shoes01'),
    ('female_casualsuit01', 'shoes06'),
    ('female_elegantsuit01', 'shoes03'),
    ('male_elegantsuit01', 'shoes01'),
)
STORY_SUIT_COLORS = {LIZA: (66, 75, 90), VLAD: (49, 63, 84)}
# Dye colors for the stock tee and sports fabric. More structured outfits keep their original prints.
DYES = {
    0: (58, 82, 78), 2: (102, 63, 75), 4: (38, 104, 96), 5: (108, 86, 64),
    8: (111, 72, 61), 9: (86, 56, 48), 11: (66, 80, 106), 12: (73, 72, 94),
}
DECALS = {
    'female_casualsuit01': ((.793, .228, .107, .086, -.172, .017),),
    'female_casualsuit02': ((.793, .228, .107, .086, -.172, .017),),
    'male_casualsuit02': ((.558, .175, .081, .077, .000, .116),),
    'male_casualsuit04': ((.550, .172, .081, .082, .000, .117),),
    'male_casualsuit06': ((.246, .150, .103, .054, .010, .095),
                          (.535, .171, .150, .067, .000, .126)),
}
TORSO, HEAD = 0, 11
SKIN, FABRIC, SHOE = 7, 11, 12
HIP, KNEE, ANKLE, SHOULDER, ELBOW = .875, .485, .112, 1.395, 1.112
METRIC = np.array([.101, .101, -.101])
PACK = struct.Struct('<3h3bB4B2B')
DIGITS = {'thumb', 'index', 'middle', 'ring', 'pinky'}


def face_corners(groups):
    return [f for group in groups.values() for f in group]


@dataclass
class Garment:
    name: str
    uv: np.ndarray
    faces: list
    indices: np.ndarray
    influences: np.ndarray
    offsets: np.ndarray
    dimensions: list
    hidden: list
    image: Path

    @classmethod
    def read(cls, path):
        binding = next(path.glob('*.mhclo'))
        scales, anchors, weights, offsets, hidden = {}, [], [], [], []
        section = ''
        for line in binding.read_text().splitlines():
            words = line.split()
            if not words or words[0] == '#':
                continue
            field = words[0]
            if field in ('x_scale', 'y_scale', 'z_scale'):
                scales['xyz'.index(field[0])] = (int(words[1]), int(words[2]), float(words[3]))
            elif field == 'obj_file':
                obj = path / words[1]
            elif field in ('verts', 'delete_verts'):
                section = field
            elif field.isdigit() and section == 'verts':
                if len(words) == 1:
                    anchors.append([int(field)] * 3)
                    weights.append([1, 0, 0])
                    offsets.append([0, 0, 0])
                elif len(words) == 9:
                    anchors.append(list(map(int, words[:3])))
                    weights.append(list(map(float, words[3:6])))
                    offsets.append(list(map(float, words[6:])))
            elif field.isdigit() and section == 'delete_verts':
                i = 0
                while i < len(words):
                    start = int(words[i])
                    if i + 2 < len(words) and words[i + 1] == '-':
                        hidden.extend(range(start, int(words[i + 2]) + 1))
                        i += 3
                    else:
                        hidden.append(start)
                        i += 1
        coords, uv, groups = read_obj(obj)
        assert len(coords) == len(anchors), f'Incomplete clothing binding in {binding}'
        return cls(path.name, uv, face_corners(groups), np.array(anchors), np.array(weights),
                   np.array(offsets), [scales[i] for i in range(3)], hidden, texture(path))

    def fit(self, human, weights):
        scale = [abs(human[b, axis] - human[a, axis]) / span
                 for axis, (a, b, span) in enumerate(self.dimensions)]
        points = np.einsum('ijk,ij->ik', human[self.indices], self.influences)
        posed = points + self.offsets * scale
        bound = np.einsum('ijk,ij->ik', weights[self.indices], self.influences).clip(0)
        return posed, bound / bound.sum(axis=1, keepdims=True).clip(1.e-7)


def unit(vector):
    return vector / max(np.linalg.norm(vector), 1.e-8)


def smooth(t):
    t = np.clip(t, 0., 1.)
    return t*t*(3.-2.*t)


def color_wardrobe(atlas, key, garment, dye):
    rect, image = atlas.tiles[key]
    x, y = np.meshgrid(np.linspace(rect[0], rect[2], image.width),
                       np.linspace(rect[1], rect[3], image.height))
    rgb = np.array(image.convert('RGB'), dtype=float)
    # Replace the template's chest print with fabric from a clean part of the same UV island.
    for cx, cy, width, height, dx, dy in DECALS.get(garment, ()):
        radius = ((x - cx) / width) ** 2 + ((y - cy) / height) ** 2
        coverage = 1 - smooth((radius - .74) / .30)
        col = np.clip(np.rint((x + dx - rect[0]) / (rect[2] - rect[0]) * (image.width - 1)),
                      0, image.width - 1).astype(int)
        row = np.clip(np.rint((y + dy - rect[1]) / (rect[3] - rect[1]) * (image.height - 1)),
                      0, image.height - 1).astype(int)
        rgb += (rgb[row, col] - rgb) * coverage[..., None]
    if dye is not None and 'elegantsuit' in garment:
        lum = rgb @ np.array([.2126, .7152, .0722])
        # Retain the suit's woven pattern. The white shirt and its collar keep their material.
        if garment.startswith('female'):
            cloth = np.ones_like(lum)
            shade = .68 + .49 * np.sqrt(lum / 255.)
        else:
            cloth = 1. - smooth((lum - 132.) / 65.)
            shade = np.clip(.43 + lum / 112., .55, 1.50)
        rgb += (shade[..., None] * np.array(dye) - rgb) * cloth[..., None]
    elif dye is not None:
        if garment == 'male_casualsuit06':
            shirt = smooth((.43-y) / .045)
            level = 219.
        elif garment.startswith('female'):
            shirt = np.maximum(smooth((.452-y) / .042),
                               smooth((x-.714)/.026) * smooth((y-.563)/.033) * smooth((.875-y)/.033))
            level = 80.
        else:
            shirt = np.maximum(smooth((.432-y)/.035),smooth((x-.730)/.039)*smooth((.91-y)/.048))
            level = 80.
        lum = rgb @ np.array([.2126, .7152, .0722])
        shade = np.clip(.64 + .36 * lum/level, .65, 1.30)
        if garment != 'male_casualsuit06':
            chroma = np.max(rgb,axis=2) - np.min(rgb,axis=2)
            shirt *= smooth(chroma/20.)
        rgb += (shade[..., None]*np.array(dye) - rgb)*shirt[..., None]
    diffuse = Image.fromarray(np.rint(rgb).clip(0,255).astype(np.uint8)).convert('RGBA')
    light = diffuse.convert('L')
    bumps = np.asarray(light,dtype=float) - np.asarray(light.filter(ImageFilter.GaussianBlur(2)),dtype=float)
    diffuse.putalpha(Image.fromarray(np.clip(181 + bumps*2.3,0,255).astype(np.uint8)))
    atlas.tiles[key] = rect,diffuse


def tuck_socks(shoes, trousers):
    for side in (-1, 1):
        hem = (trousers[:, 0]*side > 0) & (trousers[:, 1] < .175)
        sock = (shoes[:, 0]*side > 0) & (shoes[:, 1] > .108)
        if not np.any(hem) or not np.any(sock):
            continue
        center = np.median(shoes[sock][:, [0, 2]], axis=0)
        amount = smooth((shoes[sock, 1] - .108) / .068)
        for column, pivot in zip((0, 2), center):
            shoes[sock, column] += .40 * (pivot-shoes[sock,column])*amount
        shoes[sock, 1] -= .037*amount


def bone_frame(direction, sideways):
    long = unit(direction)
    side = unit(sideways - long * np.dot(sideways, long))
    return np.array([long, side, np.cross(long, side)])


def rebind(points, source_start, source_end, target_start, target_end, source_side, target_side, stretch=True):
    old = bone_frame(source_end - source_start, source_side)
    new = bone_frame(target_end - target_start, target_side)
    coords = (points - source_start) @ old.T
    if stretch:
        coords[:, 0] *= np.linalg.norm(target_end - target_start) / np.linalg.norm(source_end - source_start)
    return target_start + coords @ new


class BodyFit:
    def __init__(self, human, joints, names, shoes):
        self.joints = {k: np.mean(human[v], axis=0) * METRIC for k, v in joints.items()}
        self.names = names
        self.parts = self.game_parts(names)
        self.neck = self.joints['joint-neck']
        self.floor = shoes[:, 1].min() * METRIC[1]

    @staticmethod
    def game_parts(names):
        parts = []
        for name in names:
            side = name[-1] if name.endswith(('_l', '_r')) else ''
            stem = name[:-2] if side else name
            # The MakeHuman left limb is at positive X, the game's first chain is at negative X.
            leg = 4 if side == 'l' else 1
            arm = 9 if side == 'l' else 7
            part = (HEAD if stem in ('head', 'neck_01') else leg if stem == 'thigh'
                    else leg + 1 if stem == 'calf' else leg + 2 if stem in ('foot', 'ball')
                    else arm if stem == 'upperarm' else arm + 1 if stem == 'lowerarm' or stem == 'hand'
                    or stem.split('_')[0] in DIGITS else TORSO)
            parts.append(part)
        return np.array(parts)

    def fit(self, positions, source_weights):
        met = positions * METRIC
        y = met[:, 1]
        j = self.joints
        limb = lambda side, name: j[f'joint-{side}-{name}']
        originals = [self.floor,
                     .5 * sum(limb(s,'ankle')[1] for s in 'lr'),
                     .5 * sum(limb(s,'knee')[1] for s in 'lr'),
                     .5 * sum(limb(s,'upper-leg')[1] for s in 'lr'),
                     .5 * sum(limb(s,'shoulder')[1] for s in 'lr'), self.neck[1]]
        sa, sk, sh, ss, sn = originals[1:]
        result = met.copy()
        result[:, 1] = np.interp(y, originals, [0, ANKLE, KNEE, HIP, SHOULDER, 1.482])
        result[:, 2] += .016 - self.neck[2]
        # Both surfaces meet at the cut used to bake the portrait bank.
        neck = met - self.neck + (0., 1.482, .016)
        neck[:, 0] *= .76 + .24 * np.clip((neck[:, 1] - 1.45) / .08, 0, 1)
        neck[:, 1] = np.where(neck[:, 1] < 1.49, 1.49 + (neck[:, 1] - 1.49) * 1.60, neck[:, 1])
        transition = smooth((y - (sn - .060)) / .045)[:, None]
        result += (neck - result) * transition
        result[:, 1] = result[:, 1].clip(0)
        for side, sign in (('l', 1), ('r', -1)):
            a, k, h = (limb(side,key) for key in ('ankle','knee','upper-leg'))
            usual = (met[:, 0] * sign > 0)
            center = np.interp(y, [sa, sk, sh, sh+.13], [a[0], k[0], h[0], sign*.106])
            leg_taper = (1. - smooth((y-sh)/.13)) * usual
            result[:, 0] += leg_taper * (sign*.106-center)
            # Keep the visual sole within the gait's heel and toe pivots.
            feet = usual & (y < sa + .04)
            z = met[feet, 2] - a[2]
            offset = np.where(z < 0., z*.77, z*.84)
            falloff = (1. - smooth((y[feet] - sa) / .04))
            result[feet, 2] += (offset - result[feet, 2]) * falloff
        game_weights = np.stack([source_weights[:, self.parts == k].sum(axis=1) for k in range(12)], axis=1)
        # Shoulder, elbow and palm get the existing gameplay rig's rest positions.
        # The source keeps its wrist, knuckles and each finger's original thickness.
        arm_sum = np.zeros((len(y), 1))
        arms = np.zeros_like(result)
        for side, sign, index in (('l', 1, 9), ('r', -1, 7)):
            s, e, w, mid = (limb(side,key) for key in ('shoulder','elbow','hand','hand-3'))
            index_joint = limb(side, 'finger-2-1')
            little_joint = limb(side, 'finger-5-1')
            width = index_joint - little_joint
            forearm_length = np.linalg.norm(w-e)
            game_s = np.array([sign*(abs(s[0])+.015), SHOULDER, .001])
            # Slight abduction keeps cuffs out of the torso at rest.
            game_e = np.array([sign*max(.193, abs(s[0])+.033), ELBOW, .006])
            # A little space at the hip leaves room for the fingers and the trouser fabric.
            game_w = np.array([sign*max(.215, abs(s[0])+.052),
                               ELBOW-np.clip(forearm_length,.228,.248), -.010])
            game_mid = game_w + (0., -.072, -.010)
            front = np.array([0.,0.,-1.])
            transforms = (rebind(met, s, e, game_s, game_e, width, front),
                          rebind(met, e, w, game_e, game_w, width, front),
                          rebind(met, w, mid, game_w, game_mid, width, front, stretch=False))
            upper = game_weights[:, index]
            lower = np.sum(source_weights[:, [name == f'lowerarm_{side}' for name in self.names]], axis=1)
            hand = np.maximum(0, game_weights[:, index+1] - lower)
            for weights, posed in zip((upper, lower, hand), transforms):
                arms += weights[:, None] * posed
                arm_sum += weights[:, None]
        result = result * (1 - arm_sum) + arms
        return result, game_weights


def normalized_source_weights(path, count):
    source = json.loads(path.read_text())['weights']
    names = list(source)
    weights = np.zeros((count, len(names)))
    for k,name in enumerate(names):
        for v, weight in source[name]:
            if v < count:
                weights[v,k] += weight
    weights[weights.sum(axis=1) <= 1.e-8, names.index('pelvis')] = 1.
    return names, weights / weights.sum(axis=1, keepdims=True)


def make_surface(name, points, chart, faces, weights, cap):
    used = sorted({v for f in faces for v,_ in f})
    remap = {v:i for i,v in enumerate(used)}
    corners = [tuple(reversed(f)) for f in faces]
    mesh = bpy.data.meshes.new(name)
    mesh.from_pydata(points[used], [], [[remap[v] for v,t in f] for f in corners])
    uv = mesh.uv_layers.new(name='Surface')
    uv.data.foreach_set('uv', np.array([chart[t] for f in corners for v,t in f]).ravel())
    for poly in mesh.polygons:
        poly.use_smooth = True
    mesh.update()
    obj = bpy.data.objects.new(name, mesh)
    bpy.context.scene.collection.objects.link(obj)
    for part in range(12):
        group = obj.vertex_groups.new(name=str(part))
        for i, weight in enumerate(weights[used, part]):
            if weight > .0005:
                group.add([i], float(weight), 'REPLACE')
    mesh.calc_loop_triangles()
    if len(mesh.loop_triangles) > cap:
        modifier = obj.modifiers.new('Mobile triangle budget', 'DECIMATE')
        modifier.ratio = cap / len(mesh.loop_triangles)
        modifier.use_collapse_triangulate = True
    return obj


def encode_piece(mesh, atlas, key, material, vertex, indices):
    mesh.calc_loop_triangles()
    chart = [d.uv[:] for d in mesh.uv_layers.active.data]
    uv = np.clip(np.rint(atlas.uv(key, chart) * 4095), 0, 4095).astype(int)
    weights = [sorted(((g.weight, g.group) for g in v.groups), reverse=True)[:2] for v in mesh.vertices]
    remap = {}
    for face in mesh.loop_triangles:
        for corner in face.loops:
            idx = mesh.loops[corner].vertex_index
            u, v = uv[corner]
            key_uv = (idx, u, v)
            if key_uv not in remap:
                point = mesh.vertices[idx]
                norm = np.rint(np.clip(point.normal[:], -1., 1.)*127).astype(int)
                if not np.any(norm):
                    norm[1] = 127
                main, second = (weights[idx] + [(0., 0), (0., 0)])[:2]
                a,b = main[0],second[0]
                blend = round(255 * b / max(a+b,1.e-6))
                pos = np.rint(np.array(point.co[:])*10000).astype(int)
                remap[key_uv] = len(vertex)//PACK.size
                vertex.extend(PACK.pack(*pos, *norm, main[1], u >> 4, v >> 4,
                                       (u & 15)*16+(v & 15), material, second[1], blend))
            indices.append(remap[key_uv])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for flag in ('base','targets','clothes','skins','weights','output'):
        parser.add_argument('--'+flag, type=Path, required=True)
    args = parser.parse_args(sys.argv[sys.argv.index('--')+1:])
    base, uv, groups = read_obj(args.base)
    joints = {key: sorted({i for f in group for i,t in f})
              for key,group in groups.items() if key.startswith('joint-')}
    names, raw_weights = normalized_source_weights(args.weights, len(base))
    garments = {name: Garment.read(args.clothes/name) for name in {n for wear in WARDROBE for n in wear}}
    atlas = Atlas()
    batches = []
    for i,(profile,(outfit,shoes)) in enumerate(zip(CAST, WARDROBE)):
        human = fitted_human(base, args.targets, profile, i)
        foot, foot_weights = garments[shoes].fit(human, raw_weights)
        fit = BodyFit(human,joints,names,foot)
        hidden = set(garments[outfit].hidden) | set(garments[shoes].hidden)
        # Use the exact head seam used by bake_npc_faces. Garment masks remove covered skin.
        bare = [f for f in groups['body'] if min(base[v,1] for v,t in f)<=5.63
                and (not any(v in hidden for v,t in f) or
                     min(base[v,1] for v,t in f) >= 4.9 and not all(v in hidden for v,t in f))]
        pieces = []
        skin_name = profile[0]
        skin_path = texture(args.skins/skin_name)
        # Same skin can appear with a long or short sleeve, so reserve all its used body UVs.
        batches.append((pieces,skin_name,skin_path,bare))
        p,w = fit.fit(human,raw_weights)
        pieces.append((make_surface(f'Resident {i+1:02} skin',p,uv,bare,w,2700),('skin',skin_name),SKIN))
        posed_boots, boot_weights = fit.fit(foot, foot_weights)
        clothes, clothes_weights = fit.fit(*garments[outfit].fit(human,raw_weights))
        tuck_socks(posed_boots, clothes)
        for garment, code, size, cap, p, w in ((garments[outfit],FABRIC,(409,442),4250,clothes,clothes_weights),
                                             (garments[shoes],SHOE,(248,250),1200,posed_boots,boot_weights)):
            dye = STORY_SUIT_COLORS.get(i, DYES.get(i)) if code == FABRIC else None
            key = ('cloth',garment.name,dye)
            if key not in atlas.tiles:
                if code == FABRIC and i in STORY_SUIT_COLORS:
                    size = (385, 418)
                atlas.tile(key,garment.image,garment.uv,size)
                color_wardrobe(atlas,key,garment.name,dye)
            pieces.append((make_surface(f'Resident {i+1:02} {garment.name}',p,garment.uv,garment.faces,w,cap),key,code))
    for name in sorted({s for o,s,p,f in batches}):
        skin = [batch for batch in batches if batch[1]==name]
        coords = [uv[t] for o,s,p,faces in skin for f in faces for v,t in f]
        atlas.tile(('skin',name),skin[0][2],coords,(240,340),bump=True)
    args.output.mkdir(parents=True,exist_ok=True)
    atlas.pack(args.output/'resident-bodies.webp')
    depsgraph = bpy.context.evaluated_depsgraph_get()
    with (args.output/'resident-bodies.npb').open('wb') as raw:
        with gzip.GzipFile(filename='',fileobj=raw,mode='wb',mtime=0,compresslevel=8) as file:
            file.write(b'NPB1' + struct.pack('<H',len(batches)))
            for i,(pieces,name,skin,faces) in enumerate(batches):
                vertex, indices = bytearray(), []
                for obj,key,material in pieces:
                    evaluated = obj.evaluated_get(depsgraph)
                    mesh = evaluated.to_mesh()
                    encode_piece(mesh,atlas,key,material,vertex,indices)
                    evaluated.to_mesh_clear()
                v,n = len(vertex)//PACK.size,len(indices)
                assert 0<v<65536 and n%3==0
                file.write(struct.pack('<II',v,n))
                file.write(vertex)
                file.write(struct.pack('<'+'H'*n,*indices))
                print(f'{i+1:02d} {WARDROBE[i][0]:24} {v:5} vertices {n//3:5} triangles',flush=True)


if __name__ == '__main__':
    main()
