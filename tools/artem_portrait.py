"""Sculpt and bake Artëm's portrait in the original NPC rig's metre coordinates."""
from argparse import ArgumentParser
import math
from pathlib import Path

import numpy as np
from PIL import Image
from scipy.interpolate import PchipInterpolator
from scipy.ndimage import gaussian_filter

from grisha_accessories import _outward, _pinna, _tube
from grisha_portrait import (SIZE, SKIN_ROWS, Y_HIGH, Y_LOW, PortraitMesh, eye_surface,
                             eyelid_curves, face_and_skull, gaussian, longitude, mouth_line,
                             neck_mesh, normals, scalp_mesh, smooth, unit, unwrap)
from photohead import _boundaries


ASSETS = Path(__file__).resolve().parents[1] / 'app/src/main/assets'
SKIN = np.array([218., 178., 159.])
CHESTNUT = np.array([54., 37., 32.])
HAIRLINE = PchipInterpolator(
    [0., .35, .62, .84, 1.13, 1.42, 1.73, 2.13, 2.60, math.pi],
    [1.696, 1.700, 1.708, 1.711, 1.682, 1.650, 1.647, 1.635, 1.617, 1.609],
)


def hairline(angle):
    a = abs(angle)
    front = np.exp(-(a / .94)**4)
    return HAIRLINE(a) + front * (.0031 * np.cos(8. * angle - .7) + .0017 * np.sin(29. * angle))


def crown_volume(angle, rise):
    thickness = smooth(rise / .049)
    lobes = 1. + .30 * math.sin(8. * angle + 179. * rise) + .18 * math.cos(15. * angle - 72. * rise)
    return .0007 + thickness * (.0098 + .0053 * max(0., math.cos(angle))) * lobes


def sculpt(points):
    """Fit the long face, rounded nasal tip and angulated mandible."""
    x, y, z = points.T
    a = abs(x)
    front = smooth((.029 - z) / .068)
    jaw = gaussian(a, y, .047, 1.524, .029, .021)
    lower = smooth((1.570 - y) / .071)
    chin = gaussian(x, y, 0., 1.508, .029, .016)
    cheek = gaussian(a, y, .058, 1.593, .019, .025)
    brow = gaussian(a, y, .036, 1.653, .030, .012)
    tip = gaussian(x, y, .0008, 1.586, .0137, .0131)
    bridge = gaussian(x, y, .0005, 1.620, .011, .029)
    ala = gaussian(a, y, .0152, 1.580, .0063, .0083)
    rounded_forehead = 1. - .041 * gaussian(a, y, .078, 1.686, .042, .054)
    width = x * rounded_forehead + np.sign(x) * front * (.0017 * jaw + .0014 * cheek - .0022 * chin)
    height = y - front * (.0042 * lower + .0014 * jaw - .0012 * tip)
    depth = z - front * (.0037 * tip + .0026 * bridge + .0018 * ala + .0019 * brow + .0021 * jaw + .0029 * chin)
    depth -= front * .00068 * gaussian(x, y, 0., 1.539, .020, .0049)
    return np.column_stack([width, height, depth])


def append_curls(mesh, scalp, faces):
    """Sweep individually oriented tapered locks across the crown and fringe."""
    rng = np.random.default_rng(721103)
    vertices = scalp[faces]
    normal = normals(scalp, faces)
    at = vertices.mean(axis=1)
    a = longitude(at)
    rise = at[:, 1] - hairline(a)
    weights = np.linalg.norm(np.cross(vertices[:, 1] - vertices[:, 0], vertices[:, 2] - vertices[:, 0]), axis=1)
    t = np.linspace(0., 1., 14)
    front = (abs(a) < .94) & (rise < .022) & (at[:, 1] > 1.696)
    crown = (at[:, 1] > 1.726) & (rise > .016)
    side = (at[:, 1] > 1.687) & (abs(a) > 1.04) & (rise > .011) & ~crown
    for region, count, fringe, scale in ((front, 22, True, 1.), (crown, 43, False, 1.), (side, 5, False, .59)):
        density = weights * region
        chosen = rng.choice(len(vertices), count, p=density / density.sum())
        for face in chosen:
            barycentric = rng.dirichlet([2., 2., 2.])
            root = barycentric @ vertices[face]
            n = unit(barycentric @ normal[faces[face]])
            longitude_at_root = longitude(root)
            tangent = np.array([math.cos(longitude_at_root), 0., math.sin(longitude_at_root)])
            tangent = unit(tangent - (tangent @ n) * n)
            down = np.cross(n, tangent)
            direction = rng.uniform(.46, 2.76) if fringe else rng.uniform(-math.pi, math.pi)
            sweep = math.cos(direction) * tangent + math.sin(direction) * down
            axis = unit(.93 * sweep + (.25 if fringe else .41) * n)
            first = unit(np.cross(axis, n))
            second = np.cross(axis, first)
            turn = rng.uniform(.82, 1.36) * rng.choice([-1., 1.])
            theta = math.tau * turn * t + rng.uniform(-math.pi, math.pi)
            radius = scale * rng.uniform(.0054, .0096) * np.sin(math.pi * t)**.72
            trail = scale * rng.uniform(.017, .035) * t
            lift = scale * rng.uniform(.008, .017) * np.sin(math.pi * t)
            drift = np.cos(theta)[:, None] * first + np.sin(theta)[:, None] * second
            path = root - .0023 * n + trail[:, None] * axis + lift[:, None] * n + radius[:, None] * drift
            diameter = scale * rng.uniform(.0027, .0044) * np.sin(math.pi * t)**.56 + .00047
            points, triangles = _tube(path, diameter, diameter * .82, sides=6, hint=first)
            fleck = (6. * np.sin(20. * t + rng.uniform(0., math.tau)))[:, None]
            fiber = np.array([2., -3., -4., 0., 5., 6.])
            shade = (fleck + fiber).ravel()
            color = CHESTNUT + rng.normal(0., 5.) + np.r_[shade, 0., -6.][:, None]
            mesh.add(points, _outward(points, triangles), color)


def add_ears(mesh):
    cartilage, faces, rgb = _pinna(outline_steps=2)
    u, v, w = cartilage.T * np.array([.65, .65, .52])[:, None]
    # Use the same helix and concha construction at normal proportions.
    colors = rgb.astype(float) + SKIN - [220., 178., 160.]
    for side in (-1., 1.):
        x = side * (.078 + .74 * u + .673 * w)
        y = 1.608 + v + .0009 * side
        z = .005 + .673 * u - .74 * w + .085 * v
        points = np.column_stack([x, y, z])
        mesh.add(points, _outward(points, faces), colors)

        # The graphite in-ear enclosure sits at the concha with a short stem.
        case = ((.086, 1.596, .018), (.088, 1.598, .019), (.0895, 1.602, .0199),
                (.0888, 1.606, .0211), (.0868, 1.608, .0207))
        stem = ((.0902, 1.601, .0174), (.0922, 1.594, .016),
                (.0931, 1.585, .0151), (.0928, 1.5817, .015))
        for path, depth, width, tone in (
            (case, (.0017, .0045, .0052, .0041, .0013), (.0015, .0046, .0054, .0043, .0014), [43., 39., 41.]),
            (stem, (.0025, .0028, .0025, .0012), (.0025, .0030, .0024, .0011), [34., 32., 35.]),
        ):
            path = np.asarray(path) * [side, 1., 1.]
            points, triangles = _tube(path, depth, width, sides=9, hint=(side * .73, 0., -.68))
            sheen = np.r_[np.tile([8., 11., 4., -2., -5., -4., 0., 3., 6.], len(path)), 0., 0.]
            mesh.add(points, _outward(points, triangles), tone + sheen[:, None])


def paint_brows(color, x, y, front, rng):
    shape = PchipInterpolator(
        [.011, .022, .035, .047, .054, .065],
        [1.6478, 1.651, 1.6541, 1.6554, 1.6515, 1.647],
    )
    rows = (y[:, 0] > 1.636) & (y[:, 0] < 1.671)
    xx, yy, field = x[rows], y[rows], color[rows].copy()
    cocoa = np.array([62., 43., 37.])
    for side in (-1., 1.):
        u = side * xx
        asym = .0006 * side
        band = np.exp(-((yy - shape(u.clip(.011, .065)) - asym) / .0037)**2)
        coverage = .38 * band * front * smooth((u - .011) / .0077) * smooth((.067 - u) / .011)
        field += coverage[..., None] * (cocoa - field)
        roots = .012 + .050 * rng.beta(1.40, 1.68, 206)
        for root in roots:
            q = (root - .012) / .050
            foot = shape(root) + asym + rng.normal(-.00184, .00142 - .00057 * q)
            length = rng.uniform(.0020, .0067) * (1. - .31 * q)
            direction = 1.20 - 1.77 * smooth(q) + rng.uniform(-.22, .22)
            dx, dy = length * np.cos(direction), length * np.sin(direction)
            t = (((u-root)*dx + (yy-foot)*dy) / length**2).clip(0., 1.)
            radius = rng.uniform(.00033, .00055) * (1. - .38 * t)
            mask = gaussian(u-dx*t, yy-dy*t, root, foot, radius, radius) * front * (.80 - .30 * q)
            field += mask[..., None] * (cocoa + rng.normal(0., 10.) - field)
    color[rows] = field


def atlas(points, faces, neck, neck_faces, path):
    x, angle = unwrap(np.vstack([points, neck]), np.vstack([faces, neck_faces + len(points)]))
    y = (Y_HIGH - (np.arange(SKIN_ROWS) - 1.) / (SKIN_ROWS - 3.) * (Y_HIGH - Y_LOW))[:, None]
    a = abs(x)
    front = smooth((np.cos(angle) - .14) / .77)
    rng = np.random.default_rng(319223)
    grain = rng.standard_normal(x.shape)
    pores = gaussian_filter(grain, sigma=.65, mode=('reflect', 'wrap'))
    mottle = (101. * gaussian_filter(grain, sigma=11.2, mode=('reflect', 'wrap'))
              + 22. * gaussian_filter(grain, sigma=3.4, mode=('reflect', 'wrap')))
    skin = np.broadcast_to(SKIN, (*x.shape, 3)).copy()
    skin += mottle[..., None] * [1.22, 1.06, .84] + .86 * grain[..., None]

    def tint(mask, rgb):
        skin[:] += (mask * front)[..., None] * rgb

    tint(gaussian(a, y, .047, 1.594, .029, .020), [9., -6., -8.])
    tint(gaussian(a, y, .055, 1.561, .025, .020), [-9., -12., -9.])
    tint(gaussian(a, y, .036, 1.611, .025, .0105), [-12., -16., -10.])
    tint(gaussian(a, y, .039, 1.637, .027, .0090), [-8., -14., -11.])
    tint(gaussian(a, y, .066, 1.636, .021, .032), [-10., -10., -7.])
    tint(gaussian(x, y, .001, 1.591, .018, .0130), [9., -3., -7.])
    tint(gaussian(a, y, .010, 1.575, .0044, .0021), [-46., -42., -38.])
    tint(gaussian(x, y, 0., 1.636, .014, .036), [6., 7., 7.])
    tint(gaussian(a, y, .025, 1.477, .026, .022), [-17., -15., -12.])
    tint(gaussian(x, y, .002, 1.522, .020, .0050), [-12., -15., -12.])
    tint(gaussian(x, y, -.010, 1.670, .036, .0270), [8., 7., 6.])

    eyelid_relief = np.zeros_like(x)
    for ring in _boundaries(faces):
        top, bottom, taper = eyelid_curves(points[ring], x)
        shadow = taper * np.exp(-((y - top - .00105) / .00145)**2)
        lower = taper * np.exp(-((y - bottom + .0025) / .00148)**2)
        tint(shadow, [-23., -29., -25.])
        tint(lower, [4., 3., 3.])
        eyelid_relief += .043 * lower - .025 * shadow
    paint_brows(skin, x, y, front, rng)

    dots = (rng.random(x.shape) > .928) * rng.uniform(.32, 1.0, x.shape)
    pores_stubble = 1.62 * gaussian_filter(dots, sigma=.53, mode=('reflect', 'wrap'))
    stubble = pores_stubble + .35 * np.roll(pores_stubble, -1, axis=0)
    chin = gaussian(x, y, 0., 1.509, .035, .013)
    upper = gaussian(a, y, .012, 1.556, .018, .0072)
    jaw = .47 * gaussian(a, y, .049, 1.527, .027, .016)
    beard = chin + .80 * upper + jaw
    tint(beard * (.22 + stubble), [-40., -32., -26.])

    line = mouth_line(x) - .0015
    support = 1. - smooth((a - .017) / .016)
    peak = .0023 * np.exp(-((a - .007) / .0045)**2)
    top, bottom = line + support * (.0055 + peak), line - .0111 * support
    lips = support * smooth((top - y) / .0026) * smooth((y - bottom) / .0032)
    ridge = .50 + .36 * np.sin(3573. * x + 2.1 * np.sin((y-line)*219.)) + .14 * np.cos(6231. * x)
    tint(lips, [-10., -34., -28.])
    tint(lips * ridge, [-2., -7., -6.])
    tint(lips * np.exp(-((y - line + .0047) / .0033)**2), [11., 6., 7.])
    tint(support * np.exp(-((y - line) / .00081)**2), [-33., -34., -31.])

    height = .50 + .049 * pores + .007 * grain + front * (eyelid_relief + .035 * lips * ridge + .039 * beard * stubble)
    rise = y - hairline(angle)
    flow = angle + .37 * np.sin(28. * y) + .072 * np.sin(24. * angle - 165. * y)
    fibers = .66 * np.sin(225. * flow) + .24 * np.cos(507. * flow) + .17 * np.sin(687. * flow)
    clusters = .85 * np.cos(20. * angle + 163. * rise) + .44 * np.sin(39. * angle - 201. * rise)
    hair = CHESTNUT + (7. * fibers + 5. * clusters + 2. * grain)[..., None]
    side = smooth((.88 - np.cos(angle)) / .59)
    cover = .85 - .62 * side + (.15 + .62 * side) * smooth(rise / (.004 + .014 * side))
    cover += (1. - cover) * .32 * smooth((pores + .07) / .47)
    hair = cover[..., None] * hair + (1. - cover[..., None]) * skin
    hair_height = cover * (.5 + .063 * fibers + .029 * clusters) + (1. - cover) * height
    rgb = np.vstack([skin, hair])
    rgba = np.dstack([rgb, 255. * np.vstack([height, hair_height])]).round().clip(0, 255).astype('u1')
    assert rgba.shape == (SIZE, SIZE, 4)
    Image.fromarray(rgba).save(path, lossless=True, method=6)


def bake(output):
    output.mkdir(parents=True, exist_ok=True)
    face, triangles = face_and_skull()
    face = sculpt(face)
    neck, neck_faces = neck_mesh()
    scalp, scalp_faces = scalp_mesh(face, triangles, line=hairline, volume=crown_volume)
    mesh = PortraitMesh()
    mesh.textured(face, triangles)
    mesh.textured(neck, neck_faces)
    for ring in _boundaries(triangles):
        mesh.add(*eye_surface(face[ring], iris_color=(76., 54., 47.)))
    mesh.textured(scalp, scalp_faces, hair=True)
    append_curls(mesh, scalp, scalp_faces)
    add_ears(mesh)
    mesh.write(output / 'artem-head.bin')
    atlas(face, triangles, neck, neck_faces, output / 'artem-portrait.webp')


if __name__ == '__main__':
    parser = ArgumentParser(description=__doc__)
    parser.add_argument('output', type=Path, nargs='?', default=ASSETS)
    bake(parser.parse_args().output)
