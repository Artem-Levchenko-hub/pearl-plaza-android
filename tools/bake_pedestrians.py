"""Retarget Quaternius's CC0 game models to the current lightweight NPC rig."""
import argparse
import hashlib
import json
from pathlib import Path
import struct

import numpy as np
from scipy.spatial.transform import Rotation


# Animated Men Pack and Animated Women Pack. See the source manifest for URLs.
MODELS = (
    ('DLptRuewTn', 1.78), ('jpKRgGDxhk', 1.68), ('mQnGoME1ez', 1.82),
    ('AQsd9ngvKU', 1.72), ('HMnuH5geEG', 1.76), ('zMyPlQXBzq', 1.69),
)
COMPONENT = {5121: 'u1', 5123: '<u2', 5125: '<u4', 5126: '<f4'}
SHAPE = {'SCALAR': 1, 'VEC2': 2, 'VEC3': 3, 'VEC4': 4, 'MAT4': 16}
VERTEX = np.dtype([('pos','<f4',3), ('normal','i1',3), ('part','u1'), ('rgb','u1',3), ('kind','u1')])
SKIN_COLORS = ((93, 77, 67), (104, 85, 63), (123, 100, 57),
               (169, 138, 102), (169, 138, 102), (146, 129, 94))


def smooth_garment_normals(vertices):
    seams = {}
    for i, vertex in enumerate(vertices):
        if vertex['part'] == 11:
            continue
        key = (tuple(vertex['pos']), tuple(vertex['rgb']))
        seams.setdefault(key, []).append(i)
    for indices in seams.values():
        if len(indices) < 2:
            continue
        normals = vertices['normal'][indices].astype(float)
        directions = normals / np.linalg.norm(normals, axis=1, keepdims=True).clip(.000001)
        for i, axis in zip(indices, directions):
            average = directions[directions @ axis >= .5].sum(axis=0)
            length = np.linalg.norm(average)
            if length:
                vertices['normal'][i] = np.rint(127 * average / length).clip(-127, 127)


class Gltf:
    def __init__(self, path):
        raw = path.read_bytes()
        magic, version, length, metadata, json_chunk = struct.unpack_from('<4sIII4s', raw)
        if (magic, version, length, json_chunk) != (b'glTF', 2, len(raw), b'JSON'):
            raise ValueError(f'Invalid GLB v2 in {path}')
        self.doc = json.loads(raw[20:20 + metadata])
        self.payload = raw[28 + metadata:]

    def attribute(self, index):
        access = self.doc['accessors'][index]
        view = self.doc['bufferViews'][access['bufferView']]
        dtype = np.dtype(COMPONENT[access['componentType']])
        width = SHAPE[access['type']]
        offset = view.get('byteOffset', 0) + access.get('byteOffset', 0)
        stride = view.get('byteStride', dtype.itemsize * width)
        return np.ndarray((access['count'], width), dtype, self.payload, offset,
                          strides=(stride, dtype.itemsize)).copy()

    def transforms(self):
        nodes = self.doc['nodes']
        result = [None] * len(nodes)

        def visit(i, parent):
            node = nodes[i]
            local = np.eye(4)
            rotation = Rotation.from_quat(node.get('rotation', (0, 0, 0, 1))).as_matrix()
            local[:3, :3] = rotation * node.get('scale', [1, 1, 1])
            local[:3, 3] = node.get('translation', [0, 0, 0])
            result[i] = parent @ local
            for j in node.get('children', []):
                visit(j, result[i])

        for i in self.doc['scenes'][self.doc.get('scene', 0)]['nodes']:
            visit(i, np.eye(4))
        return np.stack(result)


def part(name):
    joint, _, side = name.partition('.')
    if joint in ('Neck', 'Head'):
        return 11
    if joint in ('UpperLeg', 'LowerLeg', 'Foot'):
        return 1 + 3 * (side == 'R') + ('UpperLeg', 'LowerLeg', 'Foot').index(joint)
    if joint in ('UpperArm', 'LowerArm', 'Palm', 'MiddleHand', 'Fingers', 'Thumb1', 'Thumb2'):
        return 7 + 2 * (side == 'R') + (joint != 'UpperArm')
    return 0


def scale_y(y, source, target):
    source, target = np.asarray(source), np.asarray(target)
    lower = np.searchsorted(source, y, side='right').clip(1, len(source) - 1) - 1
    ratio = np.diff(target)[lower] / np.diff(source)[lower]
    return target[lower] + (y - source[lower]) * ratio, ratio


def palette(linear_rgb):
    # glTF stores the author's maps as linear factors. The existing NPC shader
    # accepts 8-bit display colors like its procedural clothing palettes.
    lin = np.asarray(linear_rgb[:3])
    color = np.where(lin < .0031308, lin * 12.92, 1.055 * lin**(1 / 2.4) - .055)
    return np.rint(color * 255).clip(0, 255)


def retarget(path, height, skin=None):
    source = Gltf(path)
    doc = source.doc
    skin = doc['skins'][0]
    joints = skin['joints']
    transform = source.transforms()
    points = {doc['nodes'][j]['name']: transform[j, :3, 3] for j in joints}
    inv_bind = source.attribute(skin['inverseBindMatrices']).reshape(-1, 4, 4).transpose(0, 2, 1)
    matrices = transform[joints] @ inv_bind
    normal_matrices = np.linalg.inv(matrices[:, :3, :3]).transpose(0, 2, 1)
    mapping = np.array([part(doc['nodes'][j]['name']) for j in joints])
    batches = []
    for mesh in doc['meshes'][0]['primitives']:
        a = mesh['attributes']
        joints_at_point = source.attribute(a['JOINTS_0'])
        weights = source.attribute(a['WEIGHTS_0'])
        positions = source.attribute(a['POSITION'])
        base_normals = source.attribute(a['NORMAL'])
        if mesh.get('mode', 4) != 4 or not np.allclose(weights.sum(axis=1), 1, atol=.0001):
            raise ValueError(f'Unsupported primitive in {path}')
        posed = np.einsum('nwij,nj,nw->ni', matrices[joints_at_point], np.c_[positions, np.ones(len(positions))], weights)
        normal = np.einsum('nwij,nj,nw->ni', normal_matrices[joints_at_point], base_normals, weights)
        weights_by_part = np.stack([np.where(mapping[joints_at_point] == i, weights, 0).sum(axis=1) for i in range(12)], axis=1)
        material = doc['materials'][mesh['material']]['pbrMetallicRoughness']['baseColorFactor']
        faces = source.attribute(mesh['indices']).reshape(-1, 3)
        batches.append((posed[:, :3], normal, weights_by_part, palette(material), faces))

    low = min(p[:, 1].min() for p, *_ in batches)
    top = max(p[:, 1].max() for p, *_ in batches)
    # Match joints to the original NPC shader's rest skeleton and retain
    # the source's head, feet, fingers and distinct clothing silhouettes.
    mean_y = lambda name: (points[name + '.L'][1] + points[name + '.R'][1]) * .5
    hip, knee = mean_y('UpperLeg'), mean_y('LowerLeg')
    shoulder, elbow, palm = (mean_y(name) for name in ('UpperArm', 'LowerArm', 'Palm'))
    height_scale = height / (top - low)
    body_rest = [low, .26, knee, hip, shoulder, points['Neck'][1], top]
    body_game = [0, .112, .485, .875, 1.395, 1.49, height]
    arm_rest = [palm-.56, palm, elbow, shoulder, shoulder+.25]
    arm_game = [.647, .85, 1.112, 1.395, 1.49]
    vertices, triangles = [], []
    offset = 0
    for pos, normal, influence, rgb, faces in batches:
        y, dy = scale_y(pos[:, 1], body_rest, body_game)
        ya, dya = scale_y(pos[:, 1], arm_rest, arm_game)
        arm_weight = influence[:, 7:11].sum(axis=1)
        y += (ya - y) * arm_weight
        dy += (dya - dy) * arm_weight
        pos[:, 0] *= -height_scale
        pos[:, 1] = y
        pos[:, 2] = -(pos[:, 2] - .103) * height_scale
        normal *= [-1. / height_scale, 1., -1. / height_scale]
        normal[:, 1] /= dy
        normal /= np.linalg.norm(normal, axis=1, keepdims=True).clip(.0000001)
        v = np.empty(len(pos), VERTEX)
        v['pos'] = np.round(pos, 6)
        v['normal'] = np.rint(normal * 127).clip(-127, 127)
        v['part'] = influence.argmax(axis=1)
        v['rgb'], v['kind'] = rgb, 2 if tuple(rgb) == skin else 4
        vertices.append(v)
        triangles.append(faces.astype(np.uint32) + offset)
        offset += len(v)
    all_vertices = np.concatenate(vertices)
    smooth_garment_normals(all_vertices)
    unique, inverse = np.unique(all_vertices, return_inverse=True)
    all_faces = inverse[np.vstack(triangles)].reshape(-1, 3)
    va, vb, vc = unique['pos'][all_faces].transpose(1, 0, 2)
    valid = np.linalg.norm(np.cross(vb-va, vc-va), axis=1) > 1e-11
    all_faces = all_faces[valid]
    if len(unique) > 65535 or not len(all_faces) or not np.isfinite(unique['pos']).all():
        raise ValueError(f'Unsupported cooked mesh in {path}')
    return unique, all_faces.astype('<u2').ravel()


def bake(folder, output):
    with output.open('wb') as stream:
        stream.write(struct.pack('>4sB', b'NPC1', len(MODELS)))
        for (identifier, height), skin in zip(MODELS, SKIN_COLORS):
            path = folder / f'{identifier}.glb'
            verts, indices = retarget(path, height, skin)
            stream.write(struct.pack('<II', len(verts), len(indices)))
            stream.write(verts.tobytes())
            stream.write(indices.tobytes())
            bounds = np.r_[verts['pos'].min(axis=0), verts['pos'].max(axis=0)]
            print(identifier, hashlib.sha256(path.read_bytes()).hexdigest(), len(verts), len(indices)//3, bounds)
    print(f'{output}: {output.stat().st_size} bytes')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--models', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    bake(args.models, args.output)


if __name__ == '__main__':
    main()
