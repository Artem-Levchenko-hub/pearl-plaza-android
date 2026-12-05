"""Quaternius's animated CC0 German Shepherd, fitted with the Mark portrait."""
from argparse import ArgumentParser
from base64 import b64decode
from dataclasses import dataclass
from io import BytesIO
import json
import math
from pathlib import Path
import struct

import numpy as np
from PIL import Image

from glscene import ARRAY_BUFFER, BYTE, ELEMENT_ARRAY_BUFFER, FLOAT, U, UNSIGNED_BYTE, Program


CLIPS = ('Idle', 'Walk', 'Run', 'Attack')
STORY_CLIPS = (*CLIPS, 'Brace')
HEADER = struct.Struct('<4s6I')
VERTEX = np.dtype([('xyz', '<f4', 3), ('normal', 'i1', 3), ('padding', 'u1'),
                   ('uv', '<f4', 2), ('color', 'u1', 4), ('joints', 'u1', 4), ('weights', 'u1', 4)])
HEAD_PIVOT = np.array([0., .925, -.615])
# The source faces +Z after its glTF scene transform. Mark faces -Z like the NPCs.
BIND = np.diag([-1.26, 1.26, -1.26, 1.])


@dataclass(frozen=True)
class DogActor:
    at: tuple
    yaw: float = 0.
    clip: str = 'Idle'
    clock: float = 0.
    head_yaw: float = 0.
    head_pitch: float = 0.
    blend: float = 1.


def rotation(quaternion):
    x, y, z, w = np.asarray(quaternion) / np.linalg.norm(quaternion)
    return np.array([[1. - 2. * (y*y + z*z), 2. * (x*y - z*w), 2. * (x*z + y*w)],
                     [2. * (x*y + z*w), 1. - 2. * (x*x + z*z), 2. * (y*z - x*w)],
                     [2. * (x*z - y*w), 2. * (y*z + x*w), 1. - 2. * (x*x + y*y)]])


def affine(move=(0., 0., 0.), turn=(0., 0., 0., 1.), scale=(1., 1., 1.)):
    matrix = np.eye(4)
    matrix[:3, :3] = rotation(turn) * scale
    matrix[:3, 3] = move
    return matrix


def track_at(keys, values, time, as_rotation):
    right = int(np.searchsorted(keys, time, side='right'))
    if right == 0 or right == len(keys):
        return values[0 if right == 0 else right - 1]
    start, end = values[right - 1], values[right]
    amount = (time - keys[right - 1]) / (keys[right] - keys[right - 1])
    if as_rotation:
        dot = float(np.dot(start, end))
        if dot < 0.:
            end, dot = -end, -dot
        if dot < .9995:
            arc = math.acos(max(-1., min(1., dot)))
            return (math.sin((1. - amount)*arc)*start + math.sin(amount*arc)*end) / math.sin(arc)
    return (1. - amount)*start + amount*end


class Rig:
    """Read the stock dog's glTF attributes, bones and source motion tracks."""
    def __init__(self, path):
        self.document = json.loads(path.read_text())
        if self.document['asset']['version'] != '2.0':
            raise ValueError('Expected the open glTF 2.0 German Shepherd')
        self.buffers = []
        for item in self.document['buffers']:
            prefix, data = item['uri'].split(',', 1)
            if not prefix.startswith('data:') or not prefix.endswith(';base64'):
                raise ValueError('Expected the mirror’s self-contained glTF')
            self.buffers.append(b64decode(data))
        self.nodes = self.document['nodes']
        self.mesh_id, = (i for i, node in enumerate(self.nodes) if 'mesh' in node)
        skin = self.document['skins'][self.nodes[self.mesh_id]['skin']]
        self.joints = skin['joints']
        self.joint_names = [self.nodes[node]['name'] for node in self.joints]
        self.rest = self.world(self.transforms())
        self.vertices_to_bind = BIND @ self.rest[self.mesh_id]
        self.bind_inverse = np.linalg.inv(self.vertices_to_bind)
        self.inverse_bind = self.access(skin['inverseBindMatrices']).reshape(-1, 4, 4).transpose(0, 2, 1)
        primitive, = self.document['meshes'][self.nodes[self.mesh_id]['mesh']]['primitives']
        attrs = primitive['attributes']
        self.xyz = self.access(attrs['POSITION'])
        self.normal = self.access(attrs['NORMAL'])
        self.uv = self.access(attrs['TEXCOORD_0'])
        weights = self.access(attrs['WEIGHTS_0'])
        joints = self.access(attrs['JOINTS_0'])
        self.weights = np.zeros((len(self.xyz), len(self.joints)))
        np.add.at(self.weights, (np.arange(len(self.xyz))[:, None], joints), weights)
        self.faces = self.access(primitive['indices']).reshape(-1, 3)
        texture = self.document['images'][0]
        self.atlas = Image.open(BytesIO(self.view_bytes(texture['bufferView']))).convert('RGBA')
        self.clips = {}
        for anim in self.document['animations']:
            if anim['name'] not in CLIPS:
                continue
            tracks = []
            for channel in anim['channels']:
                key = channel['target']
                sampler = anim['samplers'][channel['sampler']]
                if sampler.get('interpolation', 'LINEAR') != 'LINEAR':
                    raise ValueError('Unsupported source interpolation')
                tracks.append((key['node'], key['path'], self.access(sampler['input'])[:, 0],
                               self.access(sampler['output'])))
            self.clips[anim['name']] = tracks

    def access(self, index):
        access = self.document['accessors'][index]
        view = self.document['bufferViews'][access['bufferView']]
        dtype = np.dtype({5121: 'u1', 5123: '<u2', 5125: '<u4', 5126: '<f4'}[access['componentType']])
        length = {'SCALAR': 1, 'VEC2': 2, 'VEC3': 3, 'VEC4': 4, 'MAT4': 16}[access['type']]
        stride = view.get('byteStride', length * dtype.itemsize)
        return np.ndarray((access['count'], length), dtype, self.buffers[view['buffer']],
                          view.get('byteOffset', 0) + access.get('byteOffset', 0),
                          strides=(stride, dtype.itemsize))

    def view_bytes(self, index):
        view = self.document['bufferViews'][index]
        start = view.get('byteOffset', 0)
        return self.buffers[view['buffer']][start:start + view['byteLength']]

    def transforms(self):
        return [{kind: node.get(kind, default) for kind, default in
                 (('translation', (0., 0., 0.)), ('rotation', (0., 0., 0., 1.)), ('scale', (1., 1., 1.)))}
                for node in self.nodes]

    def world(self, transforms):
        posed = np.empty((len(self.nodes), 4, 4))

        def visit(node, parent):
            state = transforms[node]
            posed[node] = parent @ affine(state['translation'], state['rotation'], state['scale'])
            for child in self.nodes[node].get('children', ()):
                visit(child, posed[node])

        for root in self.document['scenes'][self.document.get('scene', 0)]['nodes']:
            visit(root, np.eye(4))
        return posed

    def matrices(self, name, time):
        transforms = self.transforms()
        for node, kind, times, values in self.clips[name]:
            transforms[node][kind] = track_at(times, values, time, kind == 'rotation')
        animated = self.world(transforms)[self.joints]
        return (BIND @ animated @ self.inverse_bind @ self.bind_inverse)[:, :3, :]


def unit(values):
    return values / np.maximum(1.e-8, np.linalg.norm(values, axis=-1, keepdims=True))


def skin_points(vertices, pose):
    joints = pose[vertices['joints']]
    points = np.einsum('nkij,nj->nki', joints[:, :, :, :3], vertices['xyz']) + joints[:, :, :, 3]
    return np.einsum('nk,nki->ni', vertices['weights'] / 255., points)


def source_body(rig):
    model = rig.vertices_to_bind
    positions = rig.xyz @ model[:3, :3].T + model[:3, 3]
    normals = unit(rig.normal @ np.linalg.inv(model[:3, :3]))
    muzzle = [i for i, name in enumerate(rig.joint_names) if name == 'Head' or name.startswith('Ear')]
    head_weight = rig.weights[:, muzzle].sum(axis=1)
    distance = .31 - head_weight
    bag = rig.joint_names.index('Torso.001')
    neck = rig.joint_names.index('Neck3')
    weights = rig.weights.copy()
    weights[:, neck] += head_weight
    weights[:, muzzle] = 0.
    source = np.column_stack([positions, normals, rig.uv, weights])
    without_backpack = (rig.weights[rig.faces, bag] < .5).all(axis=1)
    vertices = []
    for face in rig.faces[without_backpack]:
        poly, edge = [], []
        for i, j in zip(face, np.roll(face, -1)):
            if distance[i] >= 0.:
                poly.append(source[i])
            if (distance[i] >= 0.) != (distance[j] >= 0.):
                u = distance[i] / (distance[i] - distance[j])
                cross = source[i] + u*(source[j]-source[i])
                poly.append(cross)
                edge.append(cross)
        for i in range(1, len(poly)-1):
            vertices.extend((poly[0], poly[i], poly[i+1]))
        if len(edge) == 2:
            # Bridge the original weighted neck ring into the narrower human
            # throat. Retain the adjacent texture and attach to the neck joint.
            inner = []
            for outer in edge:
                rim = outer.copy()
                angle = math.atan2(outer[0], .82*(outer[2] + .609) + .57*(outer[1] - .857))
                s, c = math.sin(angle), math.cos(angle)
                rim[:3] = HEAD_PIVOT + [.067*s, -.008, .069*c]
                rim[3:6] = unit(np.array([s, .42, c]))
                rim[8:] = 0.
                rim[8 + neck] = 1.
                inner.append(rim)
            vertices.extend((edge[0], edge[1], inner[1], edge[0], inner[1], inner[0]))
    rows, indices = np.unique(np.round(vertices, 8), axis=0, return_inverse=True)
    xyz, normal, uv, weights = rows[:, :3], rows[:, 3:6], rows[:, 6:8], rows[:, 8:]
    strongest = np.argsort(-weights, axis=1, kind='stable')[:, :4]
    amount = np.take_along_axis(weights, strongest, axis=1)
    amount = (255. * amount / amount.sum(axis=1, keepdims=True)).round().astype('u1')
    amount[:, 0] = 255 - amount[:, 1:].sum(axis=1)
    used = np.unique(strongest[amount > 0])
    remap = np.zeros(len(rig.joints), dtype='u1')
    remap[used] = np.arange(len(used), dtype='u1')
    vertices = np.zeros(len(rows), dtype=VERTEX)
    vertices['xyz'] = xyz
    n = unit(normal)
    vertices['normal'] = np.rint(127. * n).clip(-127, 127)
    vertices['joints'] = remap[strongest]
    vertices['weights'] = amount
    vertices['uv'] = uv*.5
    vertices['color'] = 255
    return vertices, indices.reshape(-1), used


def portrait_photo_geometry():
    """Sculpt distinct cheeks, a rounded jaw, dark short curls and an open forehead."""
    from artem_portrait import spaced_roots
    from grisha_accessories import _outward, _pinna, _tube
    from grisha_portrait import (PortraitMesh, eye_surface, face_and_skull, gaussian, longitude,
                                 neck_mesh, normals, scalp_mesh, smooth)
    from photohead import _boundaries

    skin = np.array([211., 164., 143.])
    hair = np.array([31., 26., 25.])
    points, faces = face_and_skull()
    x, y, z = points.T.copy()
    a = np.abs(x)
    front = smooth((.033 - z) / .072)
    jaw = gaussian(a, y, .047, 1.528, .029, .024)
    chin = gaussian(a, y, .015, 1.510, .020, .017)
    cheek = gaussian(a, y, .052, 1.595, .032, .025)
    nose = gaussian(x, y, .0005, 1.592, .014, .013)
    nostril = gaussian(a, y, .013, 1.579, .006, .006)
    points[:, 0] = x * (1.025 + .031 * gaussian(a, y, .051, 1.670, .036, .048))
    points[:, 0] += np.sign(x) * front * (.0042 * jaw + .0017 * cheek - .0021 * chin)
    points[:, 1] = y + front * (.0023 * jaw - .0034 * chin + .0011 * nose)
    points[:, 2] = z - front * (.0051 * nose + .0026 * nostril + .0032 * chin + .0021 * cheek)

    def hairline(angle):
        a = np.abs(angle)
        line = np.interp(a, [0., .45, .80, 1.06, 1.34, 1.71, 2.17, 2.63, math.pi],
                         [1.718, 1.719, 1.722, 1.699, 1.670, 1.657, 1.638, 1.628, 1.624])
        return line + np.exp(-(a / 1.1)**4) * (.0023*np.sin(16.*angle)+.0012*np.cos(27.*angle))

    def hair_volume(angle, rise):
        return .0005 + smooth(rise / .035) * (.0051 + .0056 * max(0., math.cos(angle))) * (
            1. + .12 * math.sin(130. * rise + 9. * angle))

    head = PortraitMesh()
    neck, neck_faces = neck_mesh()
    head.textured(points, faces)
    head.textured(neck, neck_faces)
    for ring in _boundaries(faces):
        head.add(*eye_surface(points[ring], iris_color=(74., 52., 38.)))
    scalp, scalp_faces = scalp_mesh(points, faces, line=hairline, volume=hair_volume)
    head.textured(scalp, scalp_faces, hair=True)
    rng = np.random.default_rng(917264)
    scalp_triangles = scalp[scalp_faces]
    centers = scalp_triangles.mean(axis=1)
    rise = centers[:, 1] - hairline(longitude(centers))
    curls = (centers[:, 1] > 1.704) & (rise > .009)
    area = np.linalg.norm(np.cross(scalp_triangles[:, 1]-scalp_triangles[:, 0],
                                   scalp_triangles[:, 2]-scalp_triangles[:, 0]), axis=1)
    roots, directions = spaced_roots(scalp_triangles, scalp_faces, normals(scalp, scalp_faces),
                                      area*curls, 45, .0125, rng)
    t = np.linspace(0., 1., 11)
    arch = np.sin(math.pi*t)
    for root, n in zip(roots, directions, strict=True):
        tangent = unit(np.cross(n, [.05, .35, 1.]))
        cross = np.cross(n, tangent)
        angle = rng.uniform(-math.pi, math.pi) + math.tau * rng.uniform(.63, .96) * t
        radius = rng.uniform(.0051, .0084) * (.64 + .36*arch)
        shoulder = .0077*arch - .0029
        drift = rng.uniform(.003, .009) * (t - .5)
        path = (root + shoulder[:, None]*n + drift[:, None]*tangent
                + radius[:, None]*(np.cos(angle)[:, None]*tangent + np.sin(angle)[:, None]*cross))
        width = rng.uniform(.0025, .0042) * arch**.65 + .00044
        coil, triangles = _tube(path, width, width * .83, sides=6, hint=n)
        head.add(coil, _outward(coil, triangles), hair + rng.uniform(-3., 11.))

    cartilage, triangles, colors = _pinna(outline_steps=2)
    u, v, w = cartilage.T * np.array([.56, .66, .46])[:, None]
    for side in (-1., 1.):
        ear = np.column_stack([side*(.0745 + .66*u + .7513*w), 1.609 + v,
                               .004 + .7513*u - .66*w + .058*v])
        head.add(ear, _outward(ear, triangles), colors.astype(float) + skin - [220., 178., 160.])
    return head, points, faces, neck, neck_faces, skin, hair, hairline


def portrait_atlas(points, faces, neck, neck_faces, skin_tone, hair_tone, hairline):
    from grisha_portrait import (SKIN_ROWS, Y_HIGH, Y_LOW, eyelid_curves, gaussian,
                                 smooth, unwrap)
    from photohead import _boundaries
    from scipy.ndimage import gaussian_filter

    x, angle = unwrap(np.vstack([points, neck]), np.vstack([faces, neck_faces + len(points)]))
    y = np.linspace(Y_HIGH, Y_LOW, SKIN_ROWS)[:, None]
    a = abs(x)
    front = smooth((np.cos(angle) - .08) / .82)
    rng = np.random.default_rng(872309)
    grain = rng.standard_normal(x.shape)
    warmth = 80. * gaussian_filter(grain, sigma=8.0, mode=('reflect', 'wrap'))
    skin = skin_tone + warmth[..., None] * [1.15, .97, .83] + grain[..., None] * .92

    def tone(mask, value):
        skin[:] += (mask * front)[..., None] * value

    tone(gaussian(a, y, .048, 1.589, .035, .021), [10., -6., -8.])
    tone(gaussian(a, y, .054, 1.559, .020, .028), [-4., -11., -11.])
    tone(gaussian(a, y, .022, 1.612, .024, .013), [-12., -15., -12.])
    tone(gaussian(a, y, .042, 1.641, .028, .013), [-11., -13., -12.])
    tone(gaussian(x, y, .0005, 1.592, .021, .016), [9., -4., -8.])
    tone(gaussian(a, y, .011, 1.575, .0045, .0026), [-47., -44., -40.])
    tone(gaussian(x, y, .0005, 1.637, .019, .031), [8., 8., 8.])
    tone(gaussian(a, y, .033, 1.489, .027, .023), [-15., -16., -12.])
    for ring in _boundaries(faces):
        top, bottom, coverage = eyelid_curves(points[ring], x)
        tone(coverage * np.exp(-((y - top - .0015) / .0016)**2), [-25., -24., -23.])
        tone(coverage * np.exp(-((y - bottom + .0024) / .0018)**2), [5., 3., 3.])
    brow = 1.650 + .0013*np.sin(62.*a - .9) - .0037*smooth((a - .049) / .012)
    mask = smooth((a - .011) / .007) * smooth((.065 - a) / .010)
    hairs = .69 + .31*np.sin(x*1790. - y*1300.)**2
    tone(mask * hairs * np.exp(-((y - brow) / .0033)**2), [-133., -108., -91.])
    mouth = 1.544 + .00055 * np.cos(156.*x) - .0011*smooth((a - .016) / .011)
    span = smooth((.029-a) / .012)
    lips = span * (smooth((mouth + .006-y) / .0039) * smooth((y-mouth + .009) / .0036))
    tone(lips, [-9., -30., -26.])
    tone(span * np.exp(-((y-mouth) / .0011)**2), [-61., -58., -52.])
    tone(gaussian(x, y, 0., 1.531, .025, .0045), [2., -4., -5.])
    rise = y - hairline(angle)
    fibers = np.sin(angle*273. + y*1917. + .71*np.sin(angle*29. - y*196.))
    clumps = np.sin(angle*36. + y*310.) * np.cos(angle*19. - y*212.)
    hair = hair_tone + (6.2*fibers + 6.2*clumps + 1.5*grain)[..., None]
    cover = .84 + .16*smooth(rise / .006)
    hair = cover[..., None] * hair + (1. - cover[..., None]) * skin
    return Image.fromarray(np.rint(np.vstack([skin, hair])).clip(0, 255).astype('u1'))


def source_head(bone):
    face, points, faces, neck, neck_faces, tint, hair, hairline = portrait_photo_geometry()
    texture = portrait_atlas(points, faces, neck, neck_faces, tint, hair, hairline)
    packed = np.concatenate(face.vertices)
    vertices = np.zeros(len(packed), dtype=VERTEX)
    vertices['xyz'] = (packed['xyz'] - [0., 1.477, .014]) * 1.24 + HEAD_PIVOT
    vertices['normal'] = packed['normal']
    vertices['joints'][:, 0] = bone
    vertices['weights'][:, 0] = 255
    vertices['color'][:, :3] = packed['rgb']
    tex = packed['material'] == 5
    u, v, low = packed['rgb'][tex].astype(np.uint16).T
    vertices['uv'][tex] = np.column_stack([(u*16 + (low >> 4)) / 4095.,
                                          .5 + .5*(v*16 + (low & 15)) / 4095.])
    vertices['color'][tex] = 255
    return vertices, np.concatenate(face.indices), texture


def coat_atlas(upstream):
    pixels = np.array(upstream.convert('RGB'))
    # Reuse the source atlas and UV islands. Adapt its harness palette swatches
    # to brown and cream fur where the vest and strap used to be.
    for old, new in (((146, 60, 18), (120, 78, 49)),
                     ((163, 165, 156), (154, 118, 85)),
                     ((46, 46, 46), (96, 60, 37))):
        pixels[np.all(pixels == old, axis=-1)] = new
    return Image.fromarray(pixels)


def _retarget(matrix, old_anchor, new_anchor, turn):
    result = turn @ matrix
    result[:, 3] += new_anchor - turn @ old_anchor
    return result


def _aim_segment(source, destination):
    source, destination = unit(source), unit(destination)
    cross = np.cross(source, destination)
    cosine = np.dot(source, destination)
    if cosine < -.99999:
        reference = np.eye(3)[np.argmin(np.abs(source))]
        axis = unit(np.cross(source, reference))
        return 2. * np.outer(axis, axis) - np.eye(3)
    x, y, z = cross
    skew = np.array([[0., -z, y], [z, 0., -x], [-y, x, 0.]])
    return np.eye(3) + skew + skew @ skew / (1. + cosine)


def _brace_frames(rig, body, used, neck):
    """Bake Mark raising one forepaw with the other three paws planted."""
    idle = rig.matrices('Idle', .25)
    joints = dict(zip(rig.joint_names, range(len(rig.joints))))
    upper, lower, wrist, paw = (joints[name] for name in (
        'FrontUpperLeg.R', 'FrontLowerLeg.R', 'IKFrontLeg.R', 'FF.R'))
    output_bones = np.r_[used, neck]
    floor = skin_points(body, idle[used])[:, 1].min()
    idle[:, 1, 3] -= floor

    def pivot(bone):
        bind = rig.vertices_to_bind @ np.linalg.inv(rig.inverse_bind[bone])[:, 3]
        return idle[bone] @ bind

    shoulder, elbow, foot = (pivot(bone) for bone in (upper, lower, paw))
    original_upper, original_lower = elbow - shoulder, foot - elbow
    first, second = np.linalg.norm(original_upper), np.linalg.norm(original_lower)
    original_axis = unit(foot - shoulder)
    original_pole = unit(original_upper - original_axis * np.dot(original_upper, original_axis))
    for amount in np.linspace(0., 1., 25):
        pose = idle.copy()
        target = foot + (np.array([.170, .759, -.696]) - foot) * amount
        # Arc forward and out, then gently turn the pad onto the cloth.
        target += np.array([.034, .096, -.048]) * math.sin(math.pi * amount)
        direction = unit(target - shoulder)
        reach = min(np.linalg.norm(target - shoulder), first + second - .0001)
        along = (first**2 - second**2 + reach**2) / (2. * reach)
        outward = original_pole * (1. - amount) + np.array([.80, -.60, .23]) * amount
        outward = unit(outward - direction * np.dot(outward, direction))
        knee = shoulder + direction * along + outward * math.sqrt(max(0., first**2 - along**2))
        foot_at = shoulder + direction * reach
        arm = _aim_segment(original_upper, knee - shoulder)
        shin = _aim_segment(original_lower, foot_at - knee)
        pad = rotation((math.sin(.54 * amount), 0., 0., math.cos(.54 * amount)))
        pose[upper] = _retarget(idle[upper], shoulder, shoulder, arm)
        pose[lower] = _retarget(idle[lower], elbow, knee, shin)
        pose[wrist] = _retarget(idle[wrist], elbow, knee, shin)
        pose[paw] = _retarget(idle[paw], foot, foot_at, pad)
        yield pose[output_bones]


def bake(rig, dest):
    dest.mkdir(parents=True, exist_ok=True)
    body, triangles, used = source_body(rig)
    head_bone = len(used)
    head, face_triangles, paint = source_head(head_bone)
    vertices = np.concatenate([body, head])
    indices = np.r_[triangles, face_triangles + len(body)].astype('<u2')
    atlas = Image.new('RGB', (1024, 1024))
    atlas.paste(coat_atlas(rig.atlas), (0, 0))
    atlas.paste(paint.resize((1024, 512), Image.Resampling.LANCZOS), (0, 512))
    atlas.save(dest / 'mark-dog.webp', lossless=True, method=6)
    neck = rig.joint_names.index('Neck3')
    if len(vertices) >= 65536 or head_bone + 1 > 40 or any(clip not in rig.clips for clip in CLIPS):
        raise ValueError('Mark Dog exceeds the index budget or lacks required clips')
    with (dest / 'mark-dog.bin').open('wb') as out:
        out.write(HEADER.pack(b'MDG1', len(vertices), len(indices), len(body), len(triangles),
                              head_bone + 1, len(STORY_CLIPS)))
        out.write(vertices.tobytes())
        out.write(indices.tobytes())
        for clip in CLIPS:
            raw_root = rig.joint_names.index('Body')
            duration = max(float(track[2][-1]) for track in rig.clips[clip])
            samples = np.linspace(0., duration, round(duration * 24.) + 1)
            out.write(struct.pack('<If', len(samples), duration))
            for time in samples:
                joints = rig.matrices(clip, time)
                # The glTF run has authored root motion. Gameplay/staging already
                # leads the dog along the park route, so retain only the local gait.
                if clip in ('Run', 'Walk'):
                    joints[:, 0, 3] -= joints[raw_root, 0, 3]
                    joints[:, 2, 3] -= joints[raw_root, 2, 3]
                joints = np.concatenate([joints[used], joints[neck:neck+1]])
                floor = skin_points(body, joints)[:, 1].min()
                if clip == 'Idle' or floor < -.004:
                    joints[:, 1, 3] -= floor
                out.write(joints.astype('<f4').tobytes())
        brace = np.array(list(_brace_frames(rig, body, used, neck)), dtype='<f4')
        out.write(struct.pack('<If', len(brace), 1.))
        out.write(brace.tobytes())
    (dest / 'mark-dog.vert').write_text(VERT)
    (dest / 'mark-dog.frag').write_text(FRAG)
    print(f'Mark Dog: {len(body)} body vertices, {len(head)} portrait vertices, '
          f'{len(indices)//3} triangles, {head_bone+1} skin bones')


class DogAsset:
    def __init__(self, directory):
        data = (directory / 'mark-dog.bin').read_bytes()
        magic, nvertices, nindices, self.head_vertex, self.body_indices, self.bones, clips = HEADER.unpack_from(data)
        if (magic != b'MDG1' or not len(CLIPS) <= clips <= len(STORY_CLIPS)
                or not 1 <= self.bones <= 40 or not 0 < nvertices < 65536):
            raise ValueError('Invalid Mark Dog asset header')
        self.head_bone = self.bones - 1
        start = HEADER.size
        self.vertices = np.frombuffer(data, dtype=VERTEX, count=nvertices, offset=start)
        start += self.vertices.nbytes
        self.indices = np.frombuffer(data, dtype='<u2', count=nindices, offset=start)
        start += self.indices.nbytes
        self.poses, self.duration = [], []
        for _ in range(clips):
            count, duration = struct.unpack_from('<If', data, start)
            start += 8
            poses = np.frombuffer(data, dtype='<f4', count=count*self.bones*12, offset=start)
            self.poses.append(poses.reshape(count, self.bones, 3, 4))
            self.duration.append(duration)
            start += poses.nbytes
        if start != len(data):
            raise ValueError('Invalid Mark Dog asset length')

    def pose(self, name, time):
        clip = STORY_CLIPS.index(name)
        if clip >= len(self.poses):
            return self.pose('Idle', time)
        duration = self.duration[clip]
        poses = self.poses[clip]
        time = min(duration, max(0., time)) if name in ('Attack', 'Brace') else time % duration
        position = (len(poses)-1) * time / duration
        i = min(len(poses)-2, int(position))
        return poses[i] + (position-i) * (poses[i+1]-poses[i])

    def actor_pose(self, actor):
        matrices = self.pose(actor.clip, actor.clock)
        if actor.blend < 1.:
            idle = self.pose('Idle', actor.clock)
            matrices = idle + actor.blend * (matrices - idle)
        yaw, pitch = actor.head_yaw, actor.head_pitch
        cy, sy, cp, sp = math.cos(yaw), math.sin(yaw), math.cos(pitch), math.sin(pitch)
        turn = np.eye(4)
        turn[:3, :3] = ([cy, -sy*sp, -sy*cp], [0., cp, -sp], [sy, cy*sp, cy*cp])
        turn[:3, 3] = HEAD_PIVOT - turn[:3, :3] @ HEAD_PIVOT
        matrices[self.head_bone] = matrices[self.head_bone] @ turn
        return matrices


VERT = '''
attribute vec3 aPos, aNormal;
attribute vec2 aUv;
attribute vec4 aJoints, aColor, aWeights;
uniform mat4 uVP;
uniform vec4 uBones[MARK_BONE_ROWS];
uniform vec3 uAt;
uniform vec2 uYaw;
uniform float uScale;
varying highp vec3 vPosition, vNormal;
varying mediump vec2 vUv;
varying lowp vec4 vColor;
vec4 row(ivec4 i, int r){
    return aWeights.x*uBones[i.x+r] + aWeights.y*uBones[i.y+r]
         + aWeights.z*uBones[i.z+r] + aWeights.w*uBones[i.w+r];
}
void main(){
    ivec4 i=3*ivec4(aJoints);
    vec4 p=vec4(aPos,1.);
    vec4 a=row(i,0), b=row(i,1), c=row(i,2);
    vec3 q=vec3(dot(a,p),dot(b,p),dot(c,p));
    vec3 n=vec3(dot(a.xyz,aNormal),dot(b.xyz,aNormal),dot(c.xyz,aNormal));
    vPosition=uAt+uScale*vec3(uYaw.x*q.x-uYaw.y*q.z,q.y,uYaw.y*q.x+uYaw.x*q.z);
    vNormal=vec3(uYaw.x*n.x-uYaw.y*n.z,n.y,uYaw.y*n.x+uYaw.x*n.z);
    vUv=aUv;
    vColor=aColor;
    gl_Position=uVP*vec4(vPosition,1.);
}'''
FRAG = '''
precision mediump float;
uniform sampler2D uDogAtlas;
uniform vec3 uSun, uEye, uLight;
varying highp vec3 vPosition, vNormal;
varying mediump vec2 vUv;
varying lowp vec4 vColor;
void main(){
    vec3 n=normalize(vNormal), l=normalize(uSun), v=normalize(uEye-vPosition);
    vec3 albedo=mix(vColor.rgb,texture2D(uDogAtlas,vUv).rgb,vColor.a);
    float light=.57+.36*max(dot(n,l),0.)+.14*max(n.y,0.);
    float spec=.027*pow(max(dot(n,normalize(l+v)),0.),22.);
    gl_FragColor=vec4((albedo*light+spec)*uLight,1.);
}'''


class DogModels:
    def __init__(self, gl, directory):
        self.gl = gl
        self.asset = DogAsset(directory)
        self.program = Program(gl, f'#define MARK_BONE_ROWS {self.asset.bones*3}\n' + VERT,
                               FRAG, 'Mark Dog skin', ('aPos', 'aNormal', 'aUv', 'aJoints', 'aColor', 'aWeights'))
        self.vertex = gl.buffer(ARRAY_BUFFER, self.asset.vertices.tobytes())
        self.index = gl.buffer(ELEMENT_ARRAY_BUFFER, self.asset.indices.tobytes())
        with Image.open(directory / 'mark-dog.webp') as texture:
            self.texture = gl.texture(texture, 3)
        self.program.use()
        self.program.integer('uDogAtlas', 3)
        self.program.floats('uScale', 1.)

    def draw(self, dogs, vp, light, sun, eye):
        gl, program = self.gl, self.program
        program.use()
        program.matrix('uVP', vp)
        program.floats('uLight', *light)
        program.floats('uSun', *sun)
        program.floats('uEye', *eye)
        gl.bind_texture(3, self.texture)
        gl.fn('glBindBuffer', None, U, U)(ARRAY_BUFFER, self.vertex)
        gl.fn('glBindBuffer', None, U, U)(ELEMENT_ARRAY_BUFFER, self.index)
        stride = VERTEX.itemsize
        gl.attribute(0, 3, FLOAT, 0, stride, 0)
        gl.attribute(1, 3, BYTE, 1, stride, 12)
        gl.attribute(2, 2, FLOAT, 0, stride, 16)
        gl.attribute(3, 4, UNSIGNED_BYTE, 0, stride, 28)
        gl.attribute(4, 4, UNSIGNED_BYTE, 1, stride, 24)
        gl.attribute(5, 4, UNSIGNED_BYTE, 1, stride, 32)
        for dog in dogs:
            program.floats('uAt', *dog.at)
            program.floats('uYaw', math.cos(dog.yaw), math.sin(dog.yaw))
            program.vectors('uBones[0]', 4, self.asset.actor_pose(dog))
            gl.elements(len(self.asset.indices), 0)
        for index in (3, 4, 5):
            gl.fn('glDisableVertexAttribArray', None, U)(index)


if __name__ == '__main__':
    parser = ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path, help='The CC0 German Shepherd glTF from Quaternius')
    parser.add_argument('output', type=Path, help='Directory for the baked dog mesh, rig clips and atlas')
    args = parser.parse_args()
    bake(Rig(args.source), args.output)
