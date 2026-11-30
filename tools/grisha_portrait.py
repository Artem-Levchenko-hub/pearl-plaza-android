"""Bake a textured story NPC head from the registered portrait proportions."""
from argparse import ArgumentParser
from functools import partial
from pathlib import Path
import math
import struct

import numpy as np
from PIL import Image

from photohead import _boundaries, _canonical, _subdivide
from scipy.interpolate import PchipInterpolator
from scipy.ndimage import gaussian_filter


ROOT = Path(__file__).resolve().parents[1]
SIZE = 1024
SKIN_ROWS = SIZE // 2
Y_LOW, Y_HIGH, SKULL_DEPTH = 1.435, 1.803, .019
SKIN_COLOR = np.array([218., 176., 150.])
HAIR_COLOR = np.array([43., 36., 33.])
HAIRLINE = PchipInterpolator(
    [0., .39, .68, .88, 1.12, 1.39, 1.66, 1.94, 2.36, math.pi],
    [1.705, 1.709, 1.716, 1.712, 1.683, 1.658, 1.652, 1.643, 1.621, 1.607],
)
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
    fringe = np.exp(-(a / .97)**4)
    sweep = .0053 * np.sin(3.8 * angle + .42) + .0021 * np.cos(14. * angle - .48)
    irregularity = .0012 * np.sin(51. * angle + .8) + .0008 * np.cos(87. * angle - .3)
    return HAIRLINE(a) + fringe * (sweep + irregularity)


def mouth_line(x):
    corners = smooth((np.abs(x) - .009) / .021)
    return 1.5454 - .0021 * corners + .00061 * np.sin(87. * x) + .00036 * np.cos(394. * x)


def face_and_skull():
    template, tris = _canonical()
    outer, = _boundaries(tris)
    x, canonical_y, forward = template.T
    # Front and side portrait proportions, in the NPC rig's metre coordinates.
    height = PchipInterpolator(
        [-9.404, -8.766, -7.179, -5.365, -4.542, -3.994, -3.406, -2.089, -1.127,
         -.463, 1.728, 2.664, 4.255, 5.109, 6.545, 8.262],
        [1.500, 1.504, 1.515, 1.5345, 1.544, 1.546, 1.555, 1.574, 1.586,
         1.594, 1.615, 1.628, 1.650, 1.660, 1.681, 1.709],
    )(canonical_y)
    lip = np.exp(-((canonical_y + 4.4) / .92)**2 - (x / 3.1)**4)
    nose = np.exp(-((canonical_y + 1.7) / 1.18)**2 - (x / 2.1)**4)
    central = np.exp(-(x / 4.5)**6)
    jaw = 1. - .068 * smooth((1.559 - height) / .062)
    width = x * (.01025 + .00165 * central + .00215 * lip + .00155 * nose) * jaw
    width *= 1. + .035 * gaussian(np.abs(width), height, .061, 1.595, .017, .019)
    width *= 1. - .045 * gaussian(np.abs(width), height, .050, 1.556, .019, .024)
    width += .0027 * np.sign(width) * gaussian(np.abs(width), height, .049, 1.522, .015, .011)
    width *= 1. + .082 * gaussian(np.abs(width), height, .025, 1.544, .023, .015)
    eyelids = np.exp(-((height - 1.628) / .015)**4 - ((np.abs(width) - .036) / .025)**4)
    width += .33 * (width - np.sign(width) * .036) * eyelids
    from_lid_centre = height - 1.6277
    height += np.where(from_lid_centre >= 0., .26, .10) * from_lid_centre * eyelids
    height += (.077 * (np.abs(width) - .036) + .00042 * np.sign(width)) * eyelids
    width += .00072 * (1. - (width / .086)**2) * np.cos((height - 1.61) * 23.)
    absx = np.abs(width)
    height -= .0032 * gaussian(width, height, .001, 1.590, .017, .010)
    height -= .0030 * gaussian(absx, height, .020, 1.502, .022, .010)
    depth = -.0405 - .0100 * forward
    # Separate the bony orbit, malar fat pad and hollow below the cheekbone.
    depth -= .0026 * gaussian(absx, height, .037, 1.652, .024, .009)
    depth += .0015 * gaussian(absx, height, .038, 1.637, .021, .007)
    depth -= .0033 * gaussian(absx, height, .036, 1.621, .019, .008)
    depth -= .0064 * gaussian(absx, height, .051, 1.598, .018, .016)
    depth += .0055 * gaussian(absx, height, .052, 1.560, .024, .026)
    depth -= .0031 * gaussian(absx, height, .046, 1.526, .020, .011)
    # The narrow bridge blends into the rounded tip. The alar wings sit proud
    # of the underside, with a recess beside the columella on each side.
    depth -= .0073 * gaussian(width, height, .0004, 1.613, .013, .034)
    depth -= .0068 * gaussian(width, height, .0008, 1.588, .0118, .013)
    depth -= .0023 * gaussian(absx, height, .0180, 1.580, .007, .009)
    depth += .0040 * gaussian(absx, height, .0098, 1.575, .0047, .0036)
    depth += .0020 * gaussian(absx, height, .0240, 1.580, .0052, .012)
    # Blend the two philtral columns, full lower lip and angular chin into skin.
    depth -= .0019 * gaussian(absx, height, .0055, 1.562, .0041, .009)
    depth += .0021 * gaussian(width, height, 0., 1.563, .0030, .009)
    depth -= .0011 * gaussian(absx, height, .0081, 1.5504, .0154, .0039)
    depth -= .0030 * gaussian(width, height, 0., 1.539, .025, .0051)
    depth += .0034 * gaussian(width, height, 0., 1.526, .024, .0050)
    depth -= .0030 * gaussian(width, height, -.001, 1.511, .030, .012)
    lip_margin = np.array(sorted(MOUTH))
    closing = .00051 * np.sign(canonical_y[lip_margin] + 4.276)
    height[lip_margin] = mouth_line(width[lip_margin]) + closing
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
    points[:, 0] *= 1. + .025 * smooth((points[:, 1] - 1.679) / .054)
    points[:, 1] -= .304 * np.maximum(0., points[:, 1] - 1.700)
    points, faces = _subdivide(points, np.asarray(faces, np.int32), levels=1)
    shape_lids(points, faces)
    return points, faces


def stitch(faces, outer, inner):
    for j, a in enumerate(outer):
        k = (j + 1) % len(outer)
        b = outer[k]
        faces.extend(((b, a, inner[j]), (b, inner[j], inner[k])))


def neck_mesh():
    heights = np.array([1.434, 1.449, 1.465, 1.486, 1.511, 1.535, 1.559, 1.581])
    # The two lowest rings sit inside the rib-knit collar.
    rx = [.053, .054, .052, .047, .044, .043, .046, .049]
    front = [-.047, -.042, -.038, -.035, -.035, -.039, -.033, -.029]
    back = [.047, .050, .055, .062, .065, .069, .076, .076]
    angles = np.linspace(-math.pi, math.pi, 48, endpoint=False)
    points, faces = [], []
    for y, width, f, b in zip(heights, rx, front, back, strict=True):
        progress = smooth((y - 1.434) / .139)
        cords = np.exp(-((np.abs(angles) - .44 - .69 * progress) / .22)**2)
        cords *= .0030 * np.sin(math.pi * progress)**.70
        throat = .0021 * gaussian(angles, y, 0., 1.494, .25, .012)
        points.extend(np.column_stack([(width + cords) * np.sin(angles), np.full_like(angles, y),
                                       (f + b) * .5 - ((b - f) * .5 + cords + throat) * np.cos(angles)]))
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


def eye_surface(rim, iris_color=(68., 89., 101.)):
    # The final rows turn back into the fitted skin margin. They carry the wet
    # edge and the lash roots, while the iris and sclera form a single dome.
    bounds = np.stack([rim.min(axis=0), rim.max(axis=0)])
    centre = bounds.mean(axis=0)
    centre[0] += .0004
    centre[1] += .0008
    centre[2] = bounds[0, 2] - .0022
    wide = (rim[:, 0] - bounds[0, 0]) / (bounds[1, 0] - bounds[0, 0])
    corners = rim[[wide.argmin(), wide.argmax()], 1]
    upper = rim[:, 1] > corners[0] + wide * (corners[1] - corners[0])
    mid_lid = smooth(np.minimum(wide, 1. - wide) / .20)
    nasal = 1. - (wide if centre[0] > 0. else 1. - wide)
    points, faces, colors = [centre], [], [[17., 20., 22.]]
    for t in np.r_[np.linspace(.055, .87, 17), .914, .955, .984, 1.]:
        row = centre + (rim - centre) * t
        row[:, 2] = centre[2] + (rim[:, 2] - centre[2]) * t**1.85
        row[:, 2] -= .00047 * mid_lid * math.exp(-((t - .975) / .026)**2)
        coordinates = row[:, :2] - centre[:2]
        ir = np.linalg.norm(coordinates, axis=1) / .00633
        angle = np.arctan2(coordinates[:, 1], coordinates[:, 0])
        fibers = (.55 * np.sin(31. * angle + 6. * ir) + .39 * np.cos(21. * angle - 9. * ir)
                  + .25 * np.sin(13. * angle + 18. * ir))
        iris = iris_color + (18. * fibers)[:, None]
        iris += np.exp(-((ir - .52) / .20)**2)[:, None] * [18., 13., 5.]
        iris *= (1. - .61 * smooth((ir - .79) / .18))[:, None]
        pupil = smooth((ir - .39) / .105)[:, None]
        iris = pupil * iris + (1. - pupil) * [17., 20., 22.]
        sclera = np.array([212., 210., 205.]) - (26. * t**4)
        outer = smooth((ir - .95) / .12)[:, None]
        rgb = (1. - outer) * iris + outer * sclera
        glint = gaussian(coordinates[:, 0], coordinates[:, 1], -.00110, .00162, .00064, .00066)
        rgb += glint[:, None] * 95.
        tear_duct = smooth((nasal - .63) / .36) * t**3
        rgb = rgb * (1. - tear_duct[:, None]) + tear_duct[:, None] * [158., 101., 100.]
        edge = smooth((t - .920) / .080) * mid_lid
        roots = np.where(upper[:, None], [107., 81., 74.], [191., 141., 130.])
        rgb = rgb * (1. - edge[:, None]) + edge[:, None] * roots
        overhang = t**2 * upper * mid_lid * (1. - edge)
        rgb -= overhang[:, None] * [21., 25., 25.]
        colors.extend(rgb)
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


def eyelid_curves(rim, x):
    first = rim[:, 0].argmin()
    rim = np.roll(rim, -first, axis=0)
    last = rim[:, 0].argmax()
    edges = (rim[:last + 1], np.vstack([rim[last:], rim[:1]])[::-1])
    upper, lower = sorted(edges, key=lambda edge: -edge[:, 1].mean())
    distances = x - rim[:, 0].min()
    taper = smooth(distances / .0068) * smooth((np.ptp(rim[:, 0]) - distances) / .007)
    return np.interp(x, upper[:, 0], upper[:, 1]), np.interp(x, lower[:, 0], lower[:, 1]), taper


def shape_lids(points, faces):
    """Add eyelid volume on the skin side of each fitted lid margin."""
    x, y, z = points.T
    facing = smooth((-.040 - z) / .041)
    for indices in _boundaries(faces):
        upper, lower, width = eyelid_curves(points[indices], x)
        raised = y - upper
        lowered = lower - y
        lid = (1.75 * np.exp(-((raised - .0025) / .0021)**2) * smooth(raised / .0020)
               + 1.22 * np.exp(-((lowered - .0023) / .0015)**2) * smooth(lowered / .0016))
        z -= .001 * facing * width * lid


def clip(poly, distances, keep):
    result = []
    for a, b, da, db in zip(poly, np.roll(poly, -1, axis=0), distances, np.roll(distances, -1), strict=True):
        if keep * da >= 0.:
            result.append(a)
        if (da < 0. < db) or (db < 0. < da):
            result.append(a + (b - a) * (da / (da - db)))
    return np.asarray(result)


def hair_volume(angle, rise):
    # A close taper follows the sides. Footprints of short, diagonal locks
    # lift the front and the side the hair is combed toward.
    edge = .00062 + .00038 * max(0., math.cos(angle))
    front = math.exp(-((angle - .34) / .91)**4)
    wave = math.sin(12. * angle + 83. * rise + .39 * math.sin(29. * angle))
    bulk = edge + (.0052 + .0085 * front) * smooth(rise / .045)
    return bulk + (.0015 + .00125 * front) * smooth(rise / .027) * wave


def scalp_mesh(points, faces, *, line=hairline, volume=hair_volume):
    normal = normals(points, faces)
    signed = points[:, 1] - line(longitude(points))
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
            rise = max(0., position[1] - line(angle))
            vertex = position + p[3:] * volume(angle, rise)
            key = tuple(np.round(position, 8))
            if key not in indices:
                indices[key] = len(out)
                out.append(vertex)
            ids.append(indices[key])
        triangles.extend((ids[0], ids[i], ids[i + 1]) for i in range(1, len(ids) - 1))
    return np.asarray(out), np.asarray(triangles)


def append_hair_locks(mesh, scalp, faces):
    """Root tapered, swept locks in the scalp triangles around the fringe."""
    rng = np.random.default_rng(527113)
    normals_at_root = normals(scalp, faces)
    tri = scalp[faces]
    centres = tri.mean(axis=1)
    angle = longitude(centres)
    rise = centres[:, 1] - hairline(angle)
    area = np.linalg.norm(np.cross(tri[:, 1] - tri[:, 0], tri[:, 2] - tri[:, 0]), axis=1)
    fringe = (np.abs(angle) < 1.20) & (rise < .014)
    crown = (centres[:, 1] > 1.737) & ~fringe
    sections = np.array([
        [0, 1, 2], [0, 2, 3], [1, 4, 5], [1, 5, 2], [2, 5, 6], [2, 6, 3],
        [4, 8, 5], [5, 8, 6], [0, 3, 1], [1, 3, 7], [1, 7, 4], [3, 6, 7],
        [4, 7, 8], [7, 6, 8],
    ])
    for mask, count, limits in ((fringe, 149, (.0085, .017, .00065, .00170, .0025)),
                                (crown, 51, (.0065, .013, .00046, .00110, .0016))):
        weights = area * mask
        chosen = rng.choice(len(tri), count, p=weights / weights.sum())
        barycentric = rng.dirichlet([2., 2., 2.], count)
        roots = np.einsum('nij,ni->nj', tri[chosen], barycentric)
        normal = unit(np.einsum('nij,ni->nj', normals_at_root[faces[chosen]], barycentric))
        a = longitude(roots)
        around = np.column_stack([np.cos(a), np.zeros_like(a), np.sin(a)])
        up = unit(np.cross(around, normal))
        around = unit(np.cross(normal, up))
        across = np.where(np.cos(a) < .34, np.sign(a), 1.)[:, None]
        slope = rng.uniform(.54, 1.03, (count, 1))
        sweep = unit(across * around - slope * up)
        width = unit(np.cross(normal, sweep))
        length = rng.uniform(*limits[:2], (count, 1))
        spread = rng.uniform(*limits[2:4], (count, 1))
        lift = rng.uniform(.0005, limits[4], (count, 1))
        root = roots - .00185 * normal
        first = roots + sweep * length * .34 + normal * lift * .58
        end = roots + sweep * length * .76 + normal * lift
        tip = roots + sweep * length + normal * lift * .37
        points = np.stack([root, first - width * spread, first + normal * lift * .72,
                           first + width * spread, end - width * spread * .55,
                           end + normal * lift * .44, end + width * spread * .55,
                           end - normal * .00054, tip], axis=1)
        sheen = np.array([0., -2., 5., -1., 0., 7., 3., -3., 1.])
        stains = rng.normal(0., 4., (count, 1, 1)) + sheen[None, :, None]
        colors = HAIR_COLOR + stains
        indices = (sections[None] + 9 * np.arange(count)[:, None, None]).reshape(-1, 3)
        mesh.add(points.reshape(-1, 3), indices, colors.reshape(-1, 3))


def unit(vectors):
    return vectors / np.maximum(1.e-9, np.linalg.norm(vectors, axis=-1, keepdims=True))


def fit_portrait(points):
    """Fit the face to the relative landmark positions in the front and side references."""
    x, y, z = points.T
    absolute_x = np.abs(x)
    front = smooth((-.022 - z) / .044) * smooth((.096 - absolute_x) / .043)
    eyes = gaussian(absolute_x, y, .036, 1.628, .025, .011)
    brow = gaussian(absolute_x, y, .036, 1.653, .026, .010)
    nose = gaussian(x, y, .0005, 1.587, .026, .019)
    bridge = gaussian(x, y, .0004, 1.611, .0118, .029)
    supratip = gaussian(x, y, .0007, 1.601, .0101, .0059)
    tip = gaussian(x, y, .0008, 1.588, .0128, .0078)
    muzzle = gaussian(x, y, 0., 1.546, .043, .016)
    cheek = gaussian(absolute_x, y, .057, 1.590, .023, .030)
    jaw = gaussian(absolute_x, y, .047, 1.526, .025, .026)
    labiomental = gaussian(x, y, 0., 1.526, .023, .0058)
    # Move the original vertex UVs with the anatomy. The hair roots and nape
    # sit outside this fit, and the eyes keep the registered lid contours.
    horizontal = np.sign(x) * (-.0011 * eyes + .0009 * cheek - .0041 * jaw)
    tilt = .029 * (absolute_x - .036) * eyes
    vertical = .0029 * eyes + tilt - .00265 * brow + .00185 * nose + .00375 * muzzle
    depth = .0022 * nose - .00145 * bridge + .0017 * supratip - .00135 * tip
    depth -= .0019 * muzzle + .00185 * cheek
    depth += .0013 * labiomental + .0014 * jaw
    # Keep the fitted lip return and its texture registration close to the
    # closed mouth. Blend the new mandible and philtrum around that surface.
    mouth = (1. - smooth((absolute_x - .032) / .013)) * (1. - smooth((np.abs(y - 1.543) - .013) / .012))
    mouth_fit = np.column_stack((np.sign(x) * (-.0022 * eyes + .0018 * cheek),
                                 .0038 * eyes - .0048 * brow + .0056 * nose + .0047 * muzzle,
                                 .0031 * nose - .0027 * muzzle - .0016 * cheek))
    displacement = np.column_stack((horizontal, vertical, depth))
    return points + front[:, None] * ((1. - mouth[:, None]) * displacement + mouth[:, None] * mouth_fit)


class PortraitMesh:
    def __init__(self):
        self.vertices = []
        self.indices = []
        self.count = 0

    def add(self, points, faces, rgb, material=4, *, part=11):
        points, faces = np.asarray(points), np.asarray(faces, np.int32)
        self.append(points, faces, normals(points, faces), rgb, material, part=part)

    def append(self, points, faces, normal, rgb, material, *, part=11):
        data = np.empty(len(points), dtype=VERTEX)
        data['xyz'] = points
        data['normal'] = np.rint(normal * 127.).clip(-127, 127)
        data['part'] = part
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

    def fit_references(self):
        # Move the UVs with the sculpt and transform the normals along the surface.
        # Lenses and ears are fitted separately around these facial proportions.
        for vertices in self.vertices:
            points = vertices["xyz"].astype(float)
            normal = unit(vertices["normal"].astype(float))
            tangent = np.cross(normal, [0., 1., 0.])
            parallel = np.linalg.norm(tangent, axis=1) < .10
            tangent[parallel] = np.cross(normal[parallel], [1., 0., 0.])
            tangent = unit(tangent)
            bitangent = np.cross(normal, tangent)
            fitted = fit_portrait(points)
            step = .00012
            along = fit_portrait(points + step * tangent) - fitted
            across = fit_portrait(points + step * bitangent) - fitted
            vertices["xyz"] = fitted
            vertices["normal"] = np.rint(127. * unit(np.cross(along, across))).clip(-127, 127)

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
        print(f'{path.stem}: {len(vertices)} vertices, {len(indices) // 3} triangles')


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


def paint_brows(color, x, y, front, rng):
    """Lay controlled, overlapping hairs along the sparse front and tail."""
    brow = PchipInterpolator(
        [.013, .024, .041, .052, .067],
        [1.652, 1.655, 1.6574, 1.6552, 1.6485],
    )
    rows = (y[:, 0] > 1.641) & (y[:, 0] < 1.670)
    xx, yy, paint = x[rows], y[rows], color[rows].copy()
    brown = np.array([75., 59., 51.])
    for side in (-1., 1.):
        u = side * xx
        roots = .0133 + .049 * rng.beta(1.5, 1.65, 174)
        asymmetry = .00048 * side
        density = smooth((u - .014) / .009) * smooth((.065 - u) / .017)
        trace = front * density * .23 * np.exp(-((yy - brow(u.clip(.013, .067)) - asymmetry) / .0030)**2)
        paint += trace[..., None] * (brown - paint)
        for root in roots:
            t = (root - .0133) / .049
            foot = brow(root) + asymmetry + rng.normal(-.00152, (.00114 - .00051 * t))
            length = rng.uniform(.0018, .0057) * (1. - .24 * t)
            tilt = 1.31 - 1.54 * smooth(t) + rng.uniform(-.21, .21)
            dx, dy = length * np.cos(tilt), length * np.sin(tilt)
            fraction = ((u - root) * dx + (yy - foot) * dy) / length**2
            travel = np.clip(fraction, 0., 1.)
            radius = rng.uniform(.00032, .00051) * (1. - .40 * travel)
            weight = gaussian(u - root - dx * travel, yy - foot - dy * travel, 0., 0., radius, radius)
            weight *= front * (.76 - .26 * t)
            pigment = brown + rng.normal(0., 13.)
            paint += weight[..., None] * (pigment - paint)
    color[rows] = paint


def atlas(points, faces, neck, neck_faces, path):
    x, angle = unwrap(np.vstack([points, neck]), np.vstack([faces, neck_faces + len(points)]))
    y = (Y_HIGH - (np.arange(SKIN_ROWS) - 1.) / (SKIN_ROWS - 3.) * (Y_HIGH - Y_LOW))[:, None]
    absx = np.abs(x)
    front = smooth((np.cos(angle) - .18) / .72)
    rng = np.random.default_rng(21172)
    fine = rng.standard_normal(x.shape)
    pores = gaussian_filter(fine, sigma=.68, mode=('reflect', 'wrap'))
    mottling = (107. * gaussian_filter(fine, sigma=11.8, mode=('reflect', 'wrap'))
                + 19. * gaussian_filter(fine, sigma=3.3, mode=('reflect', 'wrap')))
    color = np.broadcast_to(SKIN_COLOR, (*x.shape, 3)).copy()
    color += mottling[..., None] * [1.35, 1.18, .85] + .83 * fine[..., None]

    def tint(weight, rgb):
        color[:] += (weight * front)[..., None] * rgb

    tint(gaussian(absx, y, .046, 1.597, .024, .017), [7., -8., -11.])
    tint(gaussian(x, y, -.052, 1.580, .023, .017), [2., -6., -7.])
    tint(gaussian(absx, y, .048, 1.567, .022, .022), [-11., -12., -8.])
    tint(gaussian(absx, y, .068, 1.635, .019, .030), [-12., -10., -7.])
    tint(gaussian(absx, y, .036, 1.610, .023, .012), [-15., -26., -9.])
    tint(gaussian(absx, y, .034, 1.637, .020, .008), [-15., -20., -16.])
    tint(gaussian(x, y, .000, 1.587, .016, .016), [7., -3., -5.])
    tint(gaussian(x, y, .000, 1.631, .013, .032), [4., 7., 9.])
    tint(gaussian(x, y, -.013, 1.673, .038, .023), [7., 8., 7.])
    tint(gaussian(absx, y, .0114, 1.5753, .0047, .00220), [-88., -75., -65.])
    tint(gaussian(absx, y, .0208, 1.578, .0041, .007), [-16., -16., -14.])
    tint(gaussian(x, y, 0., 1.565, .0043, .007), [-4., -10., -8.])
    tint(gaussian(x, y, 0., 1.510, .023, .013), [4., 4., 4.])
    color -= (16. * gaussian(absx, y, .019, 1.474, .027, .026) * (.74 + .26 * front))[..., None]

    lower_lid = np.zeros_like(x)
    upper_lid = np.zeros_like(x)
    for indices in _boundaries(faces):
        rim = points[indices]
        upper, lower, taper = eyelid_curves(rim, x)
        upper_lid += taper * np.exp(-((y - upper - .004) / .0018)**2)
        lower_lid += taper * np.exp(-((y - lower + .0023) / .00128)**2)
        tint(taper * np.exp(-((y - upper - .0012) / .0012)**2), [-22., -34., -31.])
        tint(taper * np.exp(-((y - lower - .0006) / .0015)**2), [3., -11., -9.])
    tint(upper_lid, [-15., -18., -15.])
    tint(lower_lid, [4., 5., 4.])

    crease = .017 + .47 * (1.588 - y) + .002 * np.sin((1.601 - y) * 43.)
    fold = gaussian(absx - crease, y, 0., 1.564, .0032, .019)
    tint(fold, [-6., -7., -5.])
    tint(gaussian(x, y, 0., 1.527, .020, .0041), [-10., -13., -11.])
    moustache = .65 * gaussian(absx, y, .0152, 1.560, .015, .0044)
    chin = gaussian(x, y, 0., 1.511, .033, .015)
    jaw = .51 * gaussian(absx, y, .045, 1.523, .025, .016)
    stubble = moustache + chin + jaw
    dots = (rng.random(x.shape) > .935) * rng.uniform(.42, 1.0, x.shape)
    follicles = 1.4 * gaussian_filter(dots, sigma=.57, mode=('reflect', 'wrap'))
    hairs = follicles + .47 * np.roll(np.roll(follicles, -1, axis=0), 1, axis=1)
    tint(stubble * (.17 + hairs), [-30., -24., -18.])
    jaw_path = 1.501 + 10.4 * absx**2
    jaw_beard = np.exp(-((y - jaw_path) / .0036)**2) * np.exp(-(absx / .064)**6)
    growth = hairs + .36 * np.roll(hairs, -1, axis=0)
    tint(jaw_beard * (.19 + .86 * growth), [-43., -39., -31.])
    for _ in range(34):
        fx = rng.uniform(-.046, .044)
        fy = rng.uniform(1.585, 1.618)
        radius = rng.uniform(.00036, .00125)
        tint(gaussian(x, y, fx, fy, radius, radius * .77), rng.uniform(.13, .55) * np.array([-14., -22., -20.]))

    lip_width = 1. - smooth((absx - .0203) / .0165)
    line = mouth_line(x)
    cupid = .0024 * np.exp(-((absx - .0069) / .0048)**2)
    top = line + lip_width * (.0072 + cupid)
    bottom = line - .0131 * lip_width
    lips = smooth((y - bottom) / .0031) * smooth((top - y) / .0022) * lip_width
    tint(lips, [-22., -54., -45.])
    tint(lips * np.exp(-((y - (line - .0062)) / .0036)**2), [14., 8., 14.])
    groove = 2.1 * np.sin((y - line) * 240.) + .50 * np.sin(860. * x)
    lip_fine = .50 + .37 * np.sin(3470. * x + groove) + .13 * np.cos(5870. * x - .73 * groove)
    tint(lips * lip_fine, [-3., -9., -7.])
    tint(lip_width * np.exp(-((y - line) / .00067)**2), [-38., -31., -28.])
    tint(gaussian(absx, y, .0313, 1.543, .0032, .0015), [-19., -20., -18.])
    tint(gaussian(x, y, .0107, 1.675, .0031, .0036) * .23, [7., -24., -22.])
    tint(gaussian(x, y, -.0058, 1.685, .0028, .0043) * .32, [3., -27., -26.])
    paint_brows(color, x, y, front, rng)

    elevation = y - hairline(angle)
    flow = angle + .89 * np.sin(16.2 * (y - 1.701)) + .155 * np.sin(2.2 * angle + .57)
    flow += .018 * np.sin(13. * flow + 68. * elevation)
    fibers = (.63 * np.sin(233. * flow) + .31 * np.sin(389. * flow + 1.1)
              + .18 * np.sin(579. * flow + 1.8) + .10 * np.cos(737. * flow - .3))
    tuft = np.sin(25. * flow + .51) + .61 * np.cos(38. * flow - .54)
    highlight = 8. * np.exp(-((y - 1.749) / .033)**2) * (.76 + .24 * np.cos(angle - .35))
    hair = HAIR_COLOR + (10. * fibers + 5. * tuft + highlight + 1.3 * fine)[..., None]
    stroke = .89 + .11 * smooth(elevation / .023)
    hair *= stroke[..., None]
    hair_edge = smooth((.92 - np.cos(angle)) / .61)
    fade = .87 - .64 * hair_edge + (.13 + .64 * hair_edge) * smooth(elevation / (.004 + .015 * hair_edge))
    fade += (1. - fade) * .33 * smooth((pores + .09) / .48)
    hair = hair * fade[..., None] + color * (1. - fade[..., None])
    rgb = np.rint(np.vstack([color, hair])).clip(0, 255).astype('u1')

    # Alpha holds surface height, sampled only for lighting. It describes small
    # pores, the lower lid fold, the grain of lips and the direction of short hair.
    skin_relief = .50 + .047 * pores + .009 * fine
    skin_relief += front * (.037 * lower_lid - .033 * upper_lid - .018 * fold + .052 * stubble * hairs)
    skin_relief += front * (.042 * lips * lip_fine
                           + .021 * gaussian(x, y, -.0058, 1.685, .0033, .0041))
    hair_relief = .50 + .061 * fibers + .025 * tuft + .015 * pores
    hair_relief = fade * hair_relief + (1. - fade) * skin_relief
    height_channel = np.rint(np.vstack([skin_relief, hair_relief]) * 255.).clip(0, 255).astype('u1')
    rgba = np.dstack([rgb, height_channel])
    Image.fromarray(rgba).save(path, lossless=True, method=6)


def bake(output, natural_ears=False):
    output.mkdir(parents=True, exist_ok=True)
    points, faces = face_and_skull()
    mesh = PortraitMesh()
    mesh.textured(points, faces)
    neck, neck_faces = neck_mesh()
    mesh.textured(neck, neck_faces)
    for ring in _boundaries(faces):
        eye_points, eye_faces, rgb = eye_surface(points[ring], iris_color=(64., 83., 97.))
        mesh.add(eye_points, eye_faces, rgb)
    scalp, scalp_faces = scalp_mesh(points, faces)
    mesh.textured(scalp, scalp_faces, hair=True)
    append_hair_locks(mesh, scalp, scalp_faces)
    mesh.fit_references()
    from grisha_accessories import append_accessories, append_lenses
    append_accessories(mesh.add, partial(mesh.add, part=12), ear_scale=.38 if natural_ears else 1.55)
    append_lenses(partial(mesh.add, material=6))
    mesh.write(output / 'grisha-head.bin')
    atlas(points, faces, neck, neck_faces, output / 'grisha-portrait.webp')


if __name__ == '__main__':
    parser = ArgumentParser(description=__doc__)
    parser.add_argument('output', type=Path, nargs='?', default=ROOT / 'app/src/main/assets')
    parser.add_argument('--natural-ears', action='store_true', help='Bake portrait-scale ears for studio comparison')
    args = parser.parse_args()
    if args.natural_ears and args.output.resolve() == (ROOT / 'app/src/main/assets').resolve():
        parser.error('Choose a separate output directory for the studio variant')
    bake(args.output, args.natural_ears)
