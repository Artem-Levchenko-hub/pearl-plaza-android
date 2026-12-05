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
CHESTNUT = np.array([52., 37., 33.])
HAIRLINE = PchipInterpolator(
    [0., .35, .62, .84, 1.13, 1.42, 1.73, 2.13, 2.60, math.pi],
    [1.694, 1.697, 1.706, 1.707, 1.681, 1.646, 1.640, 1.630, 1.612, 1.604],
)


def hairline(angle):
    a = abs(angle)
    front = np.exp(-(a / .94)**4)
    edge = .0014 * np.sin(23. * angle + .8) + .0009 * np.cos(47. * angle - .65)
    fringe = .0039 * np.cos(7. * angle - .84) + .0021 * np.sin(17. * angle + .56)
    return HAIRLINE(a) + edge + front * fringe


def crown_volume(angle, rise):
    front = max(0., math.cos(angle))
    temple = math.exp(-((abs(angle) - 1.27) / .71)**2)
    lobes = 1. + .18 * math.sin(7. * angle + 134. * rise) + .13 * math.cos(15. * angle - 91. * rise)
    sides = .0043 * temple * smooth(rise / .023)
    return .00042 + sides + (.0117 + .0071 * front) * smooth(rise / .038) * lobes


def sculpt(points, faces):
    """Fit the long face, rounded nasal tip and angulated mandible."""
    x, y, z = points.T
    a = abs(x)
    front = smooth((.029 - z) / .068)
    jaw = gaussian(a, y, .047, 1.524, .029, .021)
    lower = smooth((1.570 - y) / .071)
    chin = gaussian(x, y, 0., 1.508, .029, .016)
    cheek = gaussian(a, y, .058, 1.593, .019, .025)
    brow = gaussian(a, y, .036, 1.653, .030, .012)
    tip = gaussian(x, y, .0008, 1.585, .0151, .0127)
    apex = gaussian(x, y, .0007, 1.593, .0094, .0096)
    bridge = gaussian(x, y, .0005, 1.620, .011, .029)
    ala = gaussian(a, y, .0152, 1.580, .0063, .0083)
    rounded_forehead = 1. - .041 * gaussian(a, y, .078, 1.686, .042, .054)
    width = x * rounded_forehead + np.sign(x) * front * (.0017 * jaw + .0014 * cheek - .0022 * chin)
    height = y - front * (.0042 * lower + .0014 * jaw - .0012 * tip)
    depth = z - front * (.0025 * tip + .0023 * bridge + .0017 * ala + .0019 * brow + .0021 * jaw + .0029 * chin)
    depth += .0048 * front * apex
    lower_lip = gaussian(x, y, 0., 1.539, .023, .0051)
    upper_lip = gaussian(a, y, .007, 1.549, .018, .0036)
    depth -= front * (.00235 * lower_lip + .00068 * upper_lip)
    fitted = np.column_stack([width, height, depth])
    for ring in _boundaries(faces):
        opening = fitted[ring]
        centre = (opening.min(axis=0) + opening.max(axis=0)) * .5
        dx, dy = width - centre[0], height - centre[1]
        eye = np.exp(-(dx / .024)**4 - (dy / .016)**4) * front
        fitted[:, 0] += .11 * eye * dx
        fitted[:, 1] += eye * (.23 * np.maximum(dy, 0.) + .19 * np.minimum(dy, 0.))
    return fitted


def spaced_roots(vertices, faces, normal, weights, count, separation, rng):
    choices = rng.choice(len(faces), 28 * count, p=weights / weights.sum())
    barycentric = rng.dirichlet([1.6, 1.6, 1.6], len(choices))
    roots = np.einsum('ni,nij->nj', barycentric, vertices[choices])
    directions = unit(np.einsum('ni,nij->nj', barycentric, normal[faces[choices]]))
    accepted = []
    for i, root in enumerate(roots):
        if accepted and np.min(np.sum((roots[accepted] - root)**2, axis=1)) < separation**2:
            continue
        accepted.append(i)
        if len(accepted) == count:
            break
    return roots[accepted], directions[accepted]


def append_curls(mesh, scalp, faces):
    """Layer short open curls over the tapered scalp mass."""
    rng = np.random.default_rng(721103)
    vertices = scalp[faces]
    normal = normals(scalp, faces)
    at = vertices.mean(axis=1)
    a = longitude(at)
    rise = at[:, 1] - hairline(a)
    weights = np.linalg.norm(np.cross(vertices[:, 1] - vertices[:, 0], vertices[:, 2] - vertices[:, 0]), axis=1)
    t = np.linspace(0., 1., 13)
    middle = np.sin(math.pi * t)
    front = (abs(a) < 1.00) & (rise < .022) & (at[:, 1] > 1.696)
    crown = (at[:, 1] > 1.727) & (rise > .018) & ~front
    side = (at[:, 1] > 1.681) & (abs(a) > .94) & (rise > .012) & ~crown
    for region, count, scale, separation in ((front, 18, 1., .0095), (crown, 30, 1.05, .019), (side, 14, .66, .015)):
        density = weights * region
        roots, directions = spaced_roots(vertices, faces, normal, density, count, separation, rng)
        for root, n in zip(roots, directions, strict=True):
            azimuth = longitude(root)
            tangent = np.array([math.cos(azimuth), 0., math.sin(azimuth)])
            tangent = unit(tangent - (tangent @ n) * n)
            downward = np.cross(n, tangent)
            yaw = rng.uniform(-math.pi, math.pi)
            along = math.cos(yaw) * tangent + math.sin(yaw) * downward
            across = np.cross(n, along)
            turn = rng.uniform(.46, .83) * rng.choice([-1., 1.])
            theta = math.tau * turn * t + rng.uniform(-math.pi, math.pi)
            radius = scale * rng.uniform(.0063, .0138) * (.63 + .37 * middle)
            lift = scale * rng.uniform(.0055, .013) * middle**1.12 - .0037
            drift = scale * rng.uniform(.007, .014) * (t - .5)
            curl = radius[:, None] * (np.cos(theta)[:, None] * along + .74 * np.sin(theta)[:, None] * across)
            path = root + drift[:, None] * along + lift[:, None] * n + curl
            thickness = scale * rng.uniform(.0034, .0056) * middle**.62 + .00052
            points, triangles = _tube(path, thickness, thickness * .79, sides=7, hint=n)
            fleck = (5.3 * np.sin(24. * t + rng.uniform(0., math.tau)))[:, None]
            fiber = np.array([5., 3., -1., -5., -3., 0., 3.])
            shade = (fleck + fiber).ravel()
            color = CHESTNUT + rng.normal(0., 5.) + np.r_[shade, 0., -6.][:, None]
            mesh.add(points, _outward(points, triangles), color)


def add_ears(mesh):
    cartilage, faces, rgb = _pinna(outline_steps=2)
    u, v, w = cartilage.T * np.array([.54, .61, .46])[:, None]
    colors = rgb.astype(float) + SKIN - [220., 178., 160.]
    for side in (-1., 1.):
        x = side * (.0747 + .66 * u + .7513 * w)
        y = 1.608 + v + .0009 * side
        z = .005 + .7513 * u - .66 * w + .085 * v
        points = np.column_stack([x, y, z])
        mesh.add(points, _outward(points, faces), colors)

        # The graphite in-ear enclosure sits at the concha with a short stem.
        case = ((.0818, 1.597, .0175), (.0835, 1.599, .0184), (.0849, 1.603, .0191),
                (.0845, 1.607, .0200), (.0829, 1.609, .0196))
        stem = ((.0854, 1.602, .0169), (.0870, 1.596, .0156),
                (.0883, 1.586, .0147), (.0880, 1.583, .0145))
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
        [1.6483, 1.650, 1.6532, 1.6551, 1.6530, 1.6477],
    )
    rows = (y[:, 0] > 1.636) & (y[:, 0] < 1.671)
    xx, yy, field = x[rows], y[rows], color[rows].copy()
    cocoa = np.array([75., 55., 47.])
    for side in (-1., 1.):
        u = side * xx
        asym = .00049 * side + .00045 * np.sin(112. * u + side)
        band = np.exp(-((yy - shape(u.clip(.011, .065)) - asym) / .00355)**2)
        coverage = .32 * band * front * smooth((u - .012) / .0087) * smooth((.067 - u) / .011)
        field += coverage[..., None] * (cocoa - field)
        roots = .0119 + .050 * rng.beta(1.48 + .12 * side, 1.54, 198)
        for root in roots:
            q = (root - .012) / .050
            foot = shape(root) + .00049 * side + rng.normal(-.00148, .00135 - .00048 * q)
            length = rng.uniform(.0020, .0064) * (1. - .35 * q)
            direction = 1.13 - 1.64 * smooth(q) + rng.uniform(-.30, .30)
            dx, dy = length * np.cos(direction), length * np.sin(direction)
            t = (((u-root)*dx + (yy-foot)*dy) / length**2).clip(0., 1.)
            radius = rng.uniform(.00030, .00052) * (1. - .38 * t)
            mask = gaussian(u-dx*t, yy-dy*t, root, foot, radius, radius) * front * (.76 - .31 * q)
            field += mask[..., None] * (cocoa + rng.normal(0., 14.) - field)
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
    tint(gaussian(a, y, .036, 1.611, .025, .0105), [-10., -14., -9.])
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
        shadow = taper * np.exp(-((y - top - .00128) / .00164)**2)
        lower = taper * np.exp(-((y - bottom + .0026) / .00150)**2)
        tint(shadow, [-19., -23., -21.])
        tint(lower, [4., 2., 2.])
        eyelid_relief += .035 * lower - .021 * shadow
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
    support = 1. - smooth((a - .0175) / .0165)
    peak = .0023 * np.exp(-((a - .007) / .0045)**2)
    top, bottom = line + support * (.0057 + peak), line - .0128 * support
    lips = support * smooth((top - y) / .0026) * smooth((y - bottom) / .0032)
    ridge = .50 + .36 * np.sin(3573. * x + 2.1 * np.sin((y-line)*219.)) + .14 * np.cos(6231. * x)
    tint(lips, [-9., -33., -27.])
    tint(lips * ridge, [-2., -7., -6.])
    tint(lips * np.exp(-((y - line + .0051) / .0037)**2), [10., 6., 7.])
    tint(support * np.exp(-((y - line) / .00081)**2), [-33., -34., -31.])

    height = .50 + .049 * pores + .007 * grain + front * (eyelid_relief + .035 * lips * ridge + .039 * beard * stubble)
    rise = y - hairline(angle)
    weave = .50 * np.sin(13. * angle + 194. * rise) + .34 * np.cos(23. * angle - 130. * rise)
    flow = angle + .42 * np.sin(26. * y) + .22 * np.sin(11. * angle - 167. * y) + .063 * weave
    fibers = .60 * np.sin(239. * flow) + .30 * np.cos(443. * flow) + .15 * np.sin(673. * flow)
    clusters = .74 * np.cos(24. * angle + 167. * rise + 3. * weave) + .46 * np.sin(33. * angle - 214. * rise - weave)
    hair = CHESTNUT + (7.5 * fibers + 6. * clusters + 1.6 * grain)[..., None]
    side = smooth((.89 - np.cos(angle)) / .63)
    edge = rise + .0019 * np.sin(41. * angle - 197. * rise) + .0011 * pores
    trace = side * smooth((edge + .009) / .0135) * (1. - smooth(edge / .0061))
    trace *= .064 + .20 * smooth((pores + .14) / .73)
    skin += trace[..., None] * (CHESTNUT - skin)
    cover = .68 - .54 * side + (.32 + .54 * side) * smooth(edge / (.0037 + .0133 * side))
    cover += (1. - cover) * .23 * smooth((pores + .04) / .54)
    hair = cover[..., None] * hair + (1. - cover[..., None]) * skin
    hair_height = cover * (.5 + .063 * fibers + .029 * clusters) + (1. - cover) * height
    rgb = np.vstack([skin, hair])
    rgba = np.dstack([rgb, 255. * np.vstack([height, hair_height])]).round().clip(0, 255).astype('u1')
    assert rgba.shape == (SIZE, SIZE, 4)
    Image.fromarray(rgba).save(path, lossless=True, method=6)


def bake(output):
    output.mkdir(parents=True, exist_ok=True)
    face, triangles = face_and_skull()
    face = sculpt(face, triangles)
    neck, neck_faces = neck_mesh()
    scalp, scalp_faces = scalp_mesh(face, triangles, line=hairline, volume=crown_volume)
    mesh = PortraitMesh()
    mesh.textured(face, triangles)
    mesh.textured(neck, neck_faces)
    for ring in _boundaries(triangles):
        mesh.add(*eye_surface(face[ring], iris_color=(81., 61., 51.)))
    mesh.textured(scalp, scalp_faces, hair=True)
    append_curls(mesh, scalp, scalp_faces)
    add_ears(mesh)
    mesh.write(output / 'artem-head.bin')
    atlas(face, triangles, neck, neck_faces, output / 'artem-portrait.webp')


if __name__ == '__main__':
    parser = ArgumentParser(description=__doc__)
    parser.add_argument('output', type=Path, nargs='?', default=ASSETS)
    bake(parser.parse_args().output)
