"""Bake a textured story NPC head from the registered portrait proportions."""
from argparse import ArgumentParser
from pathlib import Path
import math
import struct

import numpy as np
from PIL import Image

from photohead import _boundaries, _canonical, _subdivide
from scipy.interpolate import PchipInterpolator


ROOT = Path(__file__).resolve().parents[1]
SIZE = 1024
SKIN_ROWS = SIZE // 2
Y_LOW, Y_HIGH, SKULL_DEPTH = 1.435, 1.803, .019
SKIN_COLOR = np.array([211., 169., 145.])
EYES = ({
    33, 7, 163, 144, 145, 153, 154, 155, 133, 173, 157, 158, 159, 160, 161, 246,
}, {
    263, 249, 390, 373, 374, 380, 381, 382, 362, 398, 384, 385, 386, 387, 388, 466,
})
MOUTH = {78, 95, 88, 178, 87, 14, 317, 402, 318, 324, 308, 415, 310, 311, 312, 13, 82, 81, 80, 191}
VERTEX = np.dtype([('xyz', '<f4', 3), ('normal', 'i1', 3), ('part', 'u1'), ('rgb', 'u1', 3), ('material', 'u1')])


def smooth(value):
    value = np.clip(value, 0., 1.)
    return value * value * (3. - 2. * value)


def longitude(points):
    return np.arctan2(points[..., 0], SKULL_DEPTH - points[..., 2])


def uv(points):
    u = longitude(points) / math.tau + .5
    v = (Y_HIGH - points[..., 1]) / (Y_HIGH - Y_LOW)
    return np.stack([u, v], axis=-1)


def hairline(angle):
    a = np.abs(angle)
    contour = np.interp(a, [0., .45, .80, 1.18, 1.55, 1.83, 2.35, math.pi],
                       [1.714, 1.715, 1.704, 1.686, 1.660, 1.655, 1.621, 1.608])
    fringe = .0023 * np.sin(angle * 4. - .76) + .0014 * np.sin(angle * 9. + .85)
    return contour + fringe + .0007 * np.sin(91. * angle)


def face_and_skull():
    template, tris = _canonical()
    outer, = _boundaries(tris)
    x, canonical_y, forward = template.T
    # Front and side portrait proportions, in the NPC rig's metre coordinates.
    height = PchipInterpolator(
        [-9.404, -8.766, -7.179, -5.365, -4.542, -3.994, -3.406, -2.089, -1.127,
         -.463, 1.728, 2.664, 4.255, 5.109, 6.545, 8.262],
        [1.493, 1.498, 1.511, 1.536, 1.545, 1.5463, 1.555, 1.574, 1.586,
         1.594, 1.615, 1.628, 1.650, 1.660, 1.681, 1.709],
    )(canonical_y)
    lip = np.exp(-((canonical_y + 4.4) / .92)**2 - (x / 3.1)**4)
    nose = np.exp(-((canonical_y + 1.7) / 1.18)**2 - (x / 2.1)**4)
    central = np.exp(-(x / 4.5)**6)
    jaw = 1. - .056 * smooth((1.551 - height) / .051)
    width = x * (.01025 + .00165 * central + .00215 * lip + .00155 * nose) * jaw
    eyelids = np.exp(-((height - 1.628) / .012)**4 - ((np.abs(width) - .036) / .024)**4)
    width += .11 * (width - np.sign(width) * .036) * eyelids
    width += .00072 * (1. - (width / .086)**2) * np.cos((height - 1.61) * 23.)
    depth = -.0405 - .0100 * forward
    depth -= .0038 * np.exp(-((height - 1.625) / .014)**2 - ((np.abs(width) - .035) / .017)**2)
    depth += .0033 * np.exp(-((height - 1.501) / .023)**2 - (width / .027)**2)
    face = np.column_stack([width, height, depth])
    # The canonical surface is right-handed with Z towards the camera.
    tris = np.array([tri[::-1] for tri in tris if not any(set(tri) <= ring for ring in (*EYES, MOUTH))])
    outer = outer[::-1]
    rim = face[outer]
    centre = np.array([0., 1.625, SKULL_DEPTH])
    radii = np.array([.082, .149, .098])
    px = rim[:, 0] / radii[0]
    py = (rim[:, 1] - centre[1]) / radii[1]
    polar = np.arctan2(py, px)
    start = np.arcsin(np.clip(np.hypot(px, py), .01, .982))

    def skull_ring(t):
        angle = start + t * (math.pi - start)
        return centre + np.stack([np.cos(polar) * np.sin(angle),
                                  np.sin(polar) * np.sin(angle), -np.cos(angle)], axis=1) * radii

    fit = rim - skull_ring(0.)
    points, faces, previous = list(face), list(map(tuple, tris)), outer
    for t in np.linspace(0., 1., 17)[1:-1]:
        ring = skull_ring(t) + fit * (1. - t)**3
        # Make the lower rear skull meet the nape above the anterior jaw.
        ring[:, 1] += .047 * smooth((1.581 - ring[:, 1]) / .095) * smooth((ring[:, 2] + .016) / .094)
        current = list(range(len(points), len(points) + len(ring)))
        points.extend(ring)
        stitch(faces, previous, current)
        previous = current
    pole = len(points)
    points.append(centre + [0., 0., radii[2]])
    faces.extend((b, a, pole) for a, b in zip(previous, previous[1:] + previous[:1]))

    # A shallow return behind the closed lips keeps the mouth line continuous in profile.
    for loop in _boundaries(np.asarray(faces)):
        if not set(loop) & MOUTH:
            continue
        contour = np.asarray(points)[loop]
        inset = contour.mean(axis=0) + (contour - contour.mean(axis=0)) * .73 + [0., 0., .007]
        inside = list(range(len(points), len(points) + len(inset)))
        points.extend(inset)
        stitch(faces, loop, inside)
        pole = len(points)
        points.append(inset.mean(axis=0))
        faces.extend((b, a, pole) for a, b in zip(inside, inside[1:] + inside[:1]))
    points = np.asarray(points)
    points[:, 0] *= 1. + .053 * smooth((points[:, 1] - 1.679) / .054)
    points[:, 1] -= .304 * np.maximum(0., points[:, 1] - 1.700)
    return _subdivide(points, np.asarray(faces, np.int32), levels=1)


def stitch(faces, outer, inner):
    for j, a in enumerate(outer):
        k = (j + 1) % len(outer)
        b = outer[k]
        faces.extend(((b, a, inner[j]), (b, inner[j], inner[k])))


def neck_mesh():
    heights = np.array([1.434, 1.449, 1.465, 1.486, 1.511, 1.535, 1.559, 1.581])
    rx = [.061, .057, .052, .047, .044, .043, .046, .049]
    front = [-.059, -.045, -.038, -.035, -.035, -.039, -.033, -.029]
    back = [.072, .067, .063, .062, .065, .069, .076, .076]
    angles = np.linspace(-math.pi, math.pi, 48, endpoint=False)
    points, faces = [], []
    for y, width, f, b in zip(heights, rx, front, back, strict=True):
        points.extend(np.column_stack([width * np.sin(angles), np.full_like(angles, y),
                                       (f + b) * .5 - (b - f) * .5 * np.cos(angles)]))
    for row in range(len(heights) - 1):
        a = np.arange(len(angles), dtype=int) + row * len(angles)
        stitch(faces, a.tolist(), (a + len(angles)).tolist())
    return np.asarray(points), np.asarray(faces)


def normals(points, faces):
    directions = np.cross(points[faces[:, 1]] - points[faces[:, 0]], points[faces[:, 2]] - points[faces[:, 0]])
    result = np.zeros_like(points)
    for k in range(3):
        np.add.at(result, faces[:, k], directions)
    return result / np.maximum(1e-12, np.linalg.norm(result, axis=1, keepdims=True))


def eye_surface(rim):
    # Keep the scleral edge at the fitted lids. The cornea projects forward.
    bounds = np.stack([rim.min(axis=0), rim.max(axis=0)])
    centre = bounds.mean(axis=0)
    centre[1] += .0011
    centre[2] = bounds[0, 2] - .0019
    points, faces, colors = [centre], [], [[13., 15., 15.]]
    for t in np.linspace(0., 1., 19)[1:]:
        row = centre + (rim - centre) * t
        row[:, 2] = centre[2] + (rim[:, 2] - centre[2]) * t**1.85
        coordinates = row[:, :2] - centre[:2]
        ir = np.linalg.norm(coordinates, axis=1) / .0055
        angle = np.arctan2(coordinates[:, 1], coordinates[:, 0])
        bands = .58 * np.sin(33. * angle + 2. * ir) + .49 * np.cos(17. * angle - 9. * ir)
        iris = [70., 89., 95.] + (11. * bands + 11. * np.exp(-((ir - .53) / .22)**2))[:, None]
        iris = iris * (1. - .54 * smooth((ir - .80) / .20))[:, None]
        pupil = smooth((ir - .38) / .09)[:, None]
        iris = pupil * iris + (1. - pupil) * [11., 13., 14.]
        sclera = np.array([196., 189., 182.]) - (20. * t**5)
        sclera = sclera + np.column_stack([np.zeros_like(ir), -8. * t**6 * np.ones_like(ir),
                                          -10. * t**5 * np.ones_like(ir)])
        outer = smooth((ir - .97) / .11)[:, None]
        colors.extend((1. - outer) * iris + outer * sclera)
        ids = list(range(len(points), len(points) + len(row)))
        points.extend(row)
        if len(faces) == 0:
            faces.extend((0, b, a) for a, b in zip(ids, ids[1:] + ids[:1]))
        else:
            stitch(faces, previous, ids)
        previous = ids
    points, faces = np.asarray(points), np.asarray(faces)
    n = np.cross(points[faces[:, 1]] - points[faces[:, 0]], points[faces[:, 2]] - points[faces[:, 0]])
    if n[:, 2].sum() > 0.:
        faces = faces[:, ::-1]
    return points, faces, np.asarray(colors)


def clip(poly, distances, keep):
    result = []
    for a, b, da, db in zip(poly, np.roll(poly, -1, axis=0), distances, np.roll(distances, -1), strict=True):
        if keep * da >= 0.:
            result.append(a)
        if (da < 0. < db) or (db < 0. < da):
            result.append(a + (b - a) * (da / (da - db)))
    return np.asarray(result)


def scalp_mesh(points, faces):
    normal = normals(points, faces)
    signed = points[:, 1] - hairline(longitude(points))
    skin = np.column_stack([points, normal])
    indices = {}
    out, triangles = [], []
    for tri in faces:
        distances = signed[tri]
        if np.max(distances) < 0.:
            continue
        polygon = clip(skin[tri], distances, 1.)
        if len(polygon) < 3:
            continue
        ids = []
        for p in polygon:
            position = p[:3]
            angle = longitude(position)
            rise = max(0., position[1] - hairline(angle))
            # The short crown is fuller on the side the hair sweeps towards.
            edge = .0008 + .0006 * max(0., math.cos(angle))
            bulk = edge + (.0067 + .0028 * np.sin(angle + .50)) * smooth(rise / .069)
            bulk += .00125 * smooth(rise / .040) * math.sin(7. * angle + 48. * rise)
            vertex = position + p[3:] * bulk
            key = tuple(np.round(position, 8))
            if key not in indices:
                indices[key] = len(out)
                out.append(vertex)
            ids.append(indices[key])
        triangles.extend((ids[0], ids[i], ids[i + 1]) for i in range(1, len(ids) - 1))
    return np.asarray(out), np.asarray(triangles)


class PortraitMesh:
    def __init__(self):
        self.vertices = []
        self.indices = []
        self.count = 0

    def add(self, points, faces, rgb):
        points, faces = np.asarray(points), np.asarray(faces, np.int32)
        self.append(points, faces, normals(points, faces), rgb, 4)

    def append(self, points, faces, normal, rgb, material):
        data = np.empty(len(points), dtype=VERTEX)
        data['xyz'] = points
        data['normal'] = np.rint(normal * 127.).clip(-127, 127)
        data['part'] = 11
        data['rgb'] = np.rint(rgb).clip(0, 255)
        data['material'] = material
        self.vertices.append(data)
        self.indices.append(faces.reshape(-1) + self.count)
        self.count += len(points)

    def textured(self, points, faces, hair=False):
        normal = normals(points, faces)
        coordinates = uv(points)
        seam = np.ptp(coordinates[faces, 0], axis=1) > .5
        combined = np.column_stack([points, normal, coordinates])
        extras, extra_faces = [], []
        for tri in faces[seam]:
            poly = combined[tri].copy()
            poly[poly[:, 6] < .5, 6] += 1.
            for side in (-1., 1.):
                part = clip(poly, poly[:, 6] - 1., side)
                if len(part) < 3:
                    continue
                if side > 0.:
                    part[:, 6] -= 1.
                a = len(combined) + len(extras)
                extras.extend(part)
                extra_faces.extend((a, a + i, a + i + 1) for i in range(1, len(part) - 1))
        if extras:
            combined = np.vstack([combined, extras])
            faces = np.vstack([faces[~seam], extra_faces])
        coord = combined[:, 6:].copy()
        # Each atlas island gets a two-texel filtering margin.
        coord[:, 0] = (1.5 + np.clip(coord[:, 0], 0., 1.) * (SIZE - 3.)) / SIZE
        coord[:, 1] = (1.5 + np.clip(coord[:, 1], 0., 1.) * (SKIN_ROWS - 3.)
                       + (SKIN_ROWS if hair else 0)) / SIZE
        code = np.rint(coord * 4095.).astype(np.uint16)
        rgb = np.column_stack([code[:, 0] >> 4, code[:, 1] >> 4, ((code[:, 0] & 15) << 4) | (code[:, 1] & 15)])
        self.append(combined[:, :3], faces, combined[:, 3:6], rgb, 5)

    def write(self, path):
        vertices = np.concatenate(self.vertices)
        indices = np.concatenate(self.indices)
        if not 0 < len(vertices) <= 16000 or not 0 < len(indices) <= 96000 or indices.max() >= len(vertices):
            raise ValueError('Portrait geometry exceeds the NPC index budget')
        if not np.isfinite(vertices['xyz']).all() or not (vertices['normal'] != 0).any(axis=1).all():
            raise ValueError('Invalid portrait vertex')
        with path.open('wb') as out:
            out.write(struct.pack('<4sII', b'GRP1', len(vertices), len(indices)))
            out.write(vertices.tobytes())
            out.write(indices.astype('<u2').tobytes())
        print(f'Grisha portrait: {len(vertices)} vertices, {len(indices) // 3} triangles')


def unwrap(points, faces):
    """Rasterise the outer skin in cylindrical coordinates for painting facial detail."""
    coordinates = uv(points)
    coordinates = coordinates * [SIZE - 3., SKIN_ROWS - 3.] + 1.
    radius = np.hypot(points[:, 0], SKULL_DEPTH - points[:, 2])
    x = np.full((SKIN_ROWS, SIZE), np.nan)
    depth = np.full_like(x, -1.)
    for tri in faces:
        q = coordinates[tri].copy()
        if np.ptp(q[:, 0]) > SIZE * .5:
            q[q[:, 0] < SIZE * .5, 0] += SIZE - 3.
        xmin, xmax = math.floor(q[:, 0].min()), math.ceil(q[:, 0].max())
        ymin = max(0, math.floor(q[:, 1].min()))
        ymax = min(SKIN_ROWS - 1, math.ceil(q[:, 1].max()))
        if ymin > ymax:
            continue
        y, column = np.mgrid[ymin:ymax + 1, xmin:xmax + 1]
        a, b, c = q
        det = (b[1] - c[1]) * (a[0] - c[0]) + (c[0] - b[0]) * (a[1] - c[1])
        if abs(det) < 1e-8:
            continue
        u = ((b[1] - c[1]) * (column - c[0]) + (c[0] - b[0]) * (y - c[1])) / det
        v = ((c[1] - a[1]) * (column - c[0]) + (a[0] - c[0]) * (y - c[1])) / det
        w = 1. - u - v
        r = u * radius[tri[0]] + v * radius[tri[1]] + w * radius[tri[2]]
        column = (column - 1) % (SIZE - 3) + 1
        selected = (u >= -1e-6) & (v >= -1e-6) & (w >= -1e-6) & (r > depth[y, column])
        location = y[selected], column[selected]
        depth[location] = r[selected]
        x[location] = (u * points[tri[0], 0] + v * points[tri[1], 0] + w * points[tri[2], 0])[selected]
    angle = ((np.arange(SIZE) - 1.) / (SIZE - 3.) - .5) * math.tau
    for row, values in enumerate(x):
        valid = np.flatnonzero(np.isfinite(values))
        if len(valid):
            x[row] = np.interp(np.arange(SIZE), valid, values[valid], period=SIZE - 3.)
        else:
            x[row] = .055 * np.sin(angle)
    return x, angle[None, :]


def gaussian(x, y, cx, cy, width, height):
    return np.exp(-((x - cx) / width)**2 - ((y - cy) / height)**2)


def atlas(points, faces, path):
    x, angle = unwrap(points, faces)
    y = (Y_HIGH - (np.arange(SKIN_ROWS) - 1.) / (SKIN_ROWS - 3.) * (Y_HIGH - Y_LOW))[:, None]
    absx = np.abs(x)
    front = smooth((np.cos(angle) - .18) / .72)
    rng = np.random.default_rng(21172)
    fine = rng.normal(0., .96, size=x.shape)
    grain = .62 * np.cos(1732. * x + 953. * y) + .46 * np.sin(2577. * x - 1392. * y)
    mottling = (1.55 * np.sin(91. * x + 104. * y) * np.cos(80. * x - 68. * y)
                + 1.03 * np.sin(221. * x + 148. * y) + .61 * np.cos(371. * x - 252. * y))
    color = np.broadcast_to(SKIN_COLOR, (*x.shape, 3)).copy()
    color += (fine + mottling + grain)[..., None]

    def tint(weight, rgb):
        color[:] += (weight * front)[..., None] * rgb

    tint(gaussian(absx, y, .049, 1.593, .025, .024), [2., -6., -6.])
    tint(gaussian(x, y, .000, 1.588, .021, .020), [4., -3., -4.])
    tint(gaussian(absx, y, .037, 1.616, .024, .011), [-12., -14., -11.])
    tint(gaussian(absx, y, .037, 1.638, .024, .009), [-12., -15., -12.])
    tint(gaussian(absx, y, .032, 1.621, .018, .0045), [1., -8., -8.])
    tint(gaussian(absx, y, .0127, 1.5734, .0035, .00235), [-40., -33., -30.])
    tint(gaussian(absx, y, .021, 1.574, .005, .009), [-12., -13., -11.])
    tint(gaussian(x, y, 0., 1.644, .025, .036), [7., 7., 5.])
    tint(gaussian(x, y, 0., 1.564, .006, .012), [-3., -5., -4.])
    stubble = gaussian(x, y, 0., 1.519, .033, .019) + .58 * gaussian(x, y, 0., 1.562, .029, .006)
    tint(stubble * (.57 + .43 * np.sin(3060. * x + 1890. * y) * np.cos(2250. * x - 1376. * y)),
         [-5.1, -4.2, -2.9])

    lip_width = 1. - smooth((absx - .026) / .010)
    line = 1.5467 - .002 * smooth(absx / .032)
    cupid = .0023 * np.exp(-((absx - .0075) / .0047)**2)
    top = line + lip_width * (.0075 + cupid)
    bottom = line - .0102 * lip_width
    lips = smooth((y - bottom) / .0028) * smooth((top - y) / .0021) * lip_width
    tint(lips, [-12., -47., -40.])
    tint(lip_width * np.exp(-((y - (line - .005)) / .0022)**2), [9., 4., 5.])
    tint(lip_width * np.exp(-((y - line) / .00125)**2), [-36., -28., -24.])

    brow_y = np.interp(absx, [.013, .024, .044, .055, .066], [1.654, 1.660, 1.661, 1.6575, 1.649])
    brow_width = smooth((absx - .012) / .008) * smooth((.068 - absx) / .013)
    brow_fiber = 7620. * (absx + .61 * (y - brow_y)) + .9 * np.sin(605. * y)
    brow_band = (.00355 + .0035 * brow_width) * (.94 + .06 * np.sin(brow_fiber * .46))
    brow = smooth(1. - np.abs(y - brow_y) / brow_band) * brow_width
    strands = .81 + .19 * np.sin(brow_fiber)
    tint(brow * strands, [-153., -122., -99.])
    tint(gaussian(x, y, -.0058, 1.685, .0044, .0053) * .32, [4., -33., -30.])
    speckled = smooth((fine - .8) / 1.8)
    tint(gaussian(absx, y, .028, 1.6, .035, .025) * speckled, [-5., -5., -5.])

    elevation = y - hairline(angle)
    scalp = np.stack(np.broadcast_arrays(angle, y), axis=-1)
    flow = scalp[..., 0] + .62 * np.sin(13.8 * (scalp[..., 1] - 1.694)) + .105 * np.sin(2.2 * angle)
    fibers = (.62 * np.sin(170. * flow) + .31 * np.sin(389. * flow + 1.1)
              + .18 * np.sin(579. * flow + 1.8) + .11 * np.cos(737. * flow - .3))
    tuft = np.sin(19. * flow + .51) + .64 * np.cos(34. * flow - .54)
    highlight = 6. * np.exp(-((y - 1.755) / .033)**2) * (.8 + .2 * np.cos(angle - .3))
    hair = [37., 29., 25.] + (8. * fibers + 3. * tuft + highlight + 1.7 * fine)[..., None]
    stroke = .80 + .20 * smooth(elevation / .023)
    hair *= stroke[..., None]
    hair_edge = smooth((.92 - np.cos(angle)) / .61)
    fade = .86 - .66 * hair_edge + (.14 + .66 * hair_edge) * smooth(elevation / (.003 + .013 * hair_edge))
    hair = hair * fade[..., None] + color * (1. - fade[..., None])
    rgb = np.rint(np.vstack([color, hair])).clip(0, 255).astype('u1')
    Image.fromarray(rgb).save(path, lossless=True, method=6)


def bake(output):
    output.mkdir(parents=True, exist_ok=True)
    points, faces = face_and_skull()
    mesh = PortraitMesh()
    mesh.textured(points, faces)
    neck, neck_faces = neck_mesh()
    mesh.textured(neck, neck_faces)
    for ring in _boundaries(faces):
        eye_points, eye_faces, rgb = eye_surface(points[ring])
        mesh.add(eye_points, eye_faces, rgb)
    scalp, scalp_faces = scalp_mesh(points, faces)
    mesh.textured(scalp, scalp_faces, hair=True)
    from grisha_accessories import append_accessories
    append_accessories(mesh.add)
    mesh.write(output / 'grisha-head.bin')
    atlas(np.vstack([points, neck]), np.vstack([faces, neck_faces + len(points)]),
          output / 'grisha-portrait.webp')


if __name__ == '__main__':
    parser = ArgumentParser(description=__doc__)
    parser.add_argument('output', type=Path, nargs='?', default=ROOT / 'app/src/main/assets')
    args = parser.parse_args()
    bake(args.output)
