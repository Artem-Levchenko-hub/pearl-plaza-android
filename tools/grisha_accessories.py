"""Original low-poly ears and metal glasses in Grisha's NPC coordinates."""

import numpy as np
from scipy.interpolate import LinearNDInterpolator


EAR_SKIN = (220, 178, 160)
FRAME = (69, 69, 72)
TEMPLE = (81, 79, 79)
NOSE_PAD = (172, 151, 141)
RIM_POINTS, RIM_SIDES = 32, 6
RIM_DEPTH, RIM_WIDTH = .00088, .00079

# Local axes run from the root to the outer edge, from the lobe to the top,
# and from the back of the ear toward the opening of the concha.
EAR_OUTLINE = (
    (-.009, .020, .000), (-.004, .033, .002), (.009, .044, .005),
    (.028, .050, .007), (.045, .047, .008), (.060, .037, .009),
    (.070, .024, .008), (.073, .009, .005), (.071, -.008, .003),
    (.062, -.022, .001), (.049, -.033, -.001), (.037, -.043, -.004),
    (.024, -.049, -.001), (.012, -.047, .001), (.006, -.039, .002),
    (.005, -.027, .001), (-.005, -.013, .000), (-.008, .004, .000),
)


def _sample_curve(controls, *, steps=2, closed=False):
    points = np.asarray(controls, dtype=np.float64)
    count = len(points)
    segment = np.arange(count if closed else count-1)
    neighbors = segment[:, None] + np.arange(-1, 3)
    if closed:
        neighbors %= count
    else:
        neighbors = neighbors.clip(0, count-1)
    a, b, c, d = points[neighbors].transpose(1, 0, 2)
    t = np.arange(steps)[None, :, None] / steps
    sampled = (b[:, None] + .5*t*((c-a)[:, None] + t*((2*a-5*b+4*c-d)[:, None]
               + t*(3*(b-c)+d-a)[:, None])))
    shape = sampled.reshape(-1, points.shape[1])
    return shape if closed else np.vstack((shape, points[-1]))


def _loft(first, second, count):
    """Two consistently wound triangles per interval between equal-sized rings."""
    order = np.arange(count, dtype=np.int32)
    following = np.roll(order, -1)
    return np.concatenate((np.column_stack((first+order, first+following, second+following)),
                           np.column_stack((first+order, second+following, second+order))))


def _cap(ring, center, count):
    order = np.arange(count, dtype=np.int32) + ring
    return np.column_stack((order, np.roll(order, -1), np.full(count, center, dtype=np.int32)))


def _outward(points, faces):
    a, b, c = points[faces].transpose(1, 0, 2)
    signed = np.einsum('ij,ij->', a-points.mean(axis=0), np.cross(b-a, c-a))
    return faces if signed > 0 else faces[:, ::-1].copy()


def _unit(vectors):
    return vectors / np.linalg.norm(vectors, axis=1)[:, None]


def _tube(path, radius_a, radius_b, *, sides, hint, closed=False):
    """Sweep an elliptical section along a curve and close both free ends."""
    path = np.asarray(path, dtype=np.float64)
    count = len(path)
    tangent = np.roll(path, -1, axis=0) - np.roll(path, 1, axis=0)
    if not closed:
        tangent[0], tangent[-1] = path[1]-path[0], path[-1]-path[-2]
    tangent = _unit(tangent)
    axis_a = _unit(hint - (tangent @ hint)[:, None] * tangent)
    axis_b = np.cross(tangent, axis_a)
    angle = np.arange(sides) * (2*np.pi/sides)
    radial_a = np.broadcast_to(radius_a, count)[:, None, None] * np.cos(angle)[None, :, None]
    radial_b = np.broadcast_to(radius_b, count)[:, None, None] * np.sin(angle)[None, :, None]
    rings = path[:, None] + axis_a[:, None]*radial_a + axis_b[:, None]*radial_b
    points = rings.reshape(-1, 3)
    sections = count if closed else count-1
    faces = [_loft(i*sides, (i+1) % count * sides, sides) for i in range(sections)]
    if not closed:
        faces += [_cap(0, len(points), sides)[:, ::-1], _cap((count-1)*sides, len(points)+1, sides)]
        points = np.vstack((points, path[[0, -1]]))
    return points, np.concatenate(faces)


def _skin_colors(shape, warmth, shade):
    base = np.asarray(EAR_SKIN, dtype=np.float64)
    rgb = base + np.asarray(warmth)[..., None] * (13., -12., -11.)
    rgb += np.asarray(shade)[..., None] * (1., .91, .82)
    return np.broadcast_to(np.rint(rgb).clip(0, 255), shape).astype(np.uint8)


def _ridge(uv, guide, *, width, height):
    """Shape a smooth raised fold through the continuous surface of the ear."""
    curve = _sample_curve(guide, steps=4)
    edge = np.diff(curve, axis=0)
    delta = uv[:, None] - curve[:-1]
    lengths = np.linalg.norm(edge, axis=1)
    fraction = (np.einsum('ijk,jk->ij', delta, edge) / lengths**2).clip(0., 1.)
    distance2 = ((delta-fraction[..., None]*edge)**2).sum(axis=2)
    nearest = distance2.argmin(axis=1)
    row = np.arange(len(uv))
    progress = (np.r_[0., np.cumsum(lengths[:-1])][nearest]
                + fraction[row, nearest]*lengths[nearest]) / lengths.sum()
    tapered = np.sin(np.pi*progress.clip(0., 1.))**.65
    return height*tapered*np.exp(-distance2[row, nearest]/width**2)


def _pinna_occlusion(uv, depth):
    """Estimate how much of the hemisphere is hidden by ear cartilage."""
    angles = np.arange(16) * (np.pi / 8.)
    directions = np.stack([np.cos(angles), np.sin(angles)], axis=1)
    distances = np.array([.0036, .0066, .0114, .0192, .028])
    rays = uv[:, None, None] + directions[None, :, None] * distances[None, None, :, None]
    result = LinearNDInterpolator(uv, depth, fill_value=-1.)(rays)
    slope = ((result - depth[:, None, None]) / distances).max(axis=2)
    # Opposing horizons cancel the tilt in an open, planar part of the ear.
    horizon = np.arctan(slope)
    opposite = horizon[:, :8] + horizon[:, 8:]
    return np.maximum(opposite, 0.).mean(axis=1) / (np.pi / 2.)


def _pinna(outline_steps=3, *, portrait_fit=False):
    outline = _sample_curve(EAR_OUTLINE, steps=outline_steps, closed=True)
    count = len(outline)
    radial = np.array([1., .972, .940, .908, .874, .830, .783, .732, .676,
                       .617, .552, .473, .395, .307, .226, .147, .073])
    radius = np.r_[np.repeat(radial, count), 0.]
    centre = np.array([.021, -.011])
    uv = centre + radius[:, None] * (np.vstack([np.tile(outline[:, :2], (len(radial), 1)), centre]) - centre)
    u, v = uv.T

    def bowl(x, y, width, height):
        return np.exp(-((u - x) / width)**2 - ((v - y) / height)**2)

    # Helix and scapha are continuous around the top and back, with a smooth
    # taper at the lobe and an inward turn where the helix joins the temple.
    turn = np.clip((u + .008) / .030, 0., 1.) * np.clip((v + .047) / .023, 0., 1.)
    helix = turn * np.exp(-((radius - .895) / .073)**2)
    scapha = turn * np.exp(-((radius - .742) / .089)**2)
    depth = radius * np.r_[np.tile(outline[:, 2], len(radial)), 0.] - .0029 * (1. - radius**3)
    depth += .0104 * helix - .0046 * scapha
    depth += .0086 * bowl(.023, -.040, .025, .013) * (1. - radius**2)

    antihelix = _ridge(uv, ((.019, -.035), (.033, -.025), (.043, -.016), (.046, -.004),
                          (.046, .011), (.040, .025), (.035, .038)), width=.0049, height=.0150)
    inner_crus = _ridge(uv, ((.046, .000), (.039, .010), (.028, .017),
                            (.021, .029)), width=.0038, height=.0131)
    crus_of_helix = _ridge(uv, ((-.002, .008), (.008, .013), (.020, .013),
                               (.031, .007)), width=.0048, height=.0074)
    tragus = bowl(.009, -.011, .0060, .0090)
    antitragus = bowl(.024, -.026, .0081, .0047)
    concha = bowl(.025, -.009, .017, .018)
    meatus = bowl(.018, -.012, .0062, .0068)
    fossa = bowl(.029, .024, .0080, .010)
    cartilage = np.hypot(antihelix, inner_crus) + crus_of_helix + .0108 * tragus + .0058 * antitragus
    depth += (1. - radius**4) * (cartilage - .0146 * concha - .0070 * meatus - .0037 * fossa)
    if portrait_fit:
        upper_bend = bowl(.032, .031, .017, .008)
        depth += .0027 * upper_bend * (1. - radius**4)
        depth -= .0026 * bowl(.033, .018, .009, .010) * (1. - radius**4)
        depth += .0018 * bowl(.022, -.037, .015, .008) * (1. - radius**4)
    occlusion = _pinna_occlusion(uv, depth)
    shade = (3.8 * helix - 17. * scapha + 840. * cartilage - 11. * concha - 35. * occlusion
             - 34. * meatus - 16. * fossa - 6. * bowl(.000, -.003, .015, .030))
    shade += 2.4 * np.sin(144. * u + 92. * v) + 1.2 * np.cos(354. * u - 215. * v)
    warmth = .17 + .57 * concha + .19 * helix + .26 * bowl(.024, -.037, .019, .012)
    skin = _skin_colors((len(uv), 3), warmth, shade)

    front = np.column_stack([uv, depth])
    front_triangles = [_loft(i, i + count, count) for i in range(0, len(front) - count - 1, count)]
    front_triangles.append(_cap(len(front) - count - 1, len(front) - 1, count))
    rear_offsets = ((.88, -.0060), (.72, -.0129), (.53, -.0203), (.32, -.0259), (.14, -.0284))
    rear = np.vstack([np.column_stack([centre + r * (outline[:, :2] - centre), r * outline[:, 2] + offset])
                      for r, offset in rear_offsets] + [[centre[0], centre[1], -.0293]])
    u, v = rear[:, :2].T
    posterior_groove = np.exp(-((u - .010 - .14 * v) / .0062)**2 - ((v - .001) / .026)**2)
    padding = np.exp(-((v + .031) / .017)**2)
    rear[:, 2] += .0048 * posterior_groove - .0033 * padding
    rear_shade = (-4. - 14. * posterior_groove + 5. * padding
                  + 3. * np.sin(105. * u - 74. * v) + 1.3 * np.cos(381. * u + 236. * v))
    first = len(front)
    last = first + len(rear) - 1
    rear_triangles = [_loft(0, first, count)]
    rear_triangles.extend(_loft(i, i + count, count) for i in range(first, last - count, count))
    rear_triangles.append(_cap(last - count, last, count))
    colors = np.vstack([skin, _skin_colors((len(rear), 3), .12 + .16 * padding, rear_shade)])
    faces = np.vstack([*front_triangles, *(triangles[:, ::-1] for triangles in rear_triangles)])
    return np.vstack([front, rear]), faces, colors


def _ear_space(local, side, scale=1.):
    u, v, w = local.T
    # Enlarge around the existing temple attachment. Keep the inset root
    # and give the cartilage some extra depth as the visible shell grows.
    u = u + np.maximum(u, 0.) * (1. + .016 * side)
    v = (2. - .019 * side) * v
    w = 1.57 * w
    outward = np.clip((u - .013) / .125, 0., 1.)
    tilt = np.tanh(v / .040) * outward
    x = side * (.071 + .8660254*u + .5000000*w + .0018*tilt)
    y = 1.597 + v + .0011 * side
    z = .019 + .5000000*u - .8660254*w + .080*v + .0091*tilt
    anchor = np.array([side * .071, 1.597 + .0011 * side, .019])
    return anchor + scale * (np.column_stack((x, y, z)) - anchor)


def _ears(add, scale):
    points, faces, colors = _pinna(portrait_fit=True)
    colors = colors.astype(float) + [-2., -1., -7.]
    for side in (-1, 1):
        coordinates = _ear_space(points, side, scale)
        add(coordinates, _outward(coordinates, faces), colors)


def _rim_centerline():
    """Six shallow facets with rounded corners, sampled by perimeter length."""
    corners = np.array([(1.040, .10), (.66, .99), (-.58, .96),
                        (-1.035, .065), (-.61, -.90), (.52, -1.015)])
    start = .79 * corners + .21 * np.roll(corners, 1, axis=0)
    end = .79 * corners + .21 * np.roll(corners, -1, axis=0)
    t = np.linspace(0., 1., 9)[None, :, None]
    rounded = (1. - t)**2 * start[:, None] + 2. * t * (1. - t) * corners[:, None] + t**2 * end[:, None]
    outline = rounded.reshape(-1, 2) * [.02955, .02195] + [.0369, 1.6285]
    closed = np.vstack((outline, outline[:1]))
    length = np.r_[0., np.cumsum(np.linalg.norm(np.diff(closed, axis=0), axis=1))]
    sample = np.linspace(0., length[-1], RIM_POINTS, endpoint=False)
    x, y = (np.interp(sample, length, component) for component in closed.T)
    z = -.10125 + .299 * (x - .0369) + .058 * (y - 1.6285)
    return np.column_stack((x, y, z))


def _glasses(add):
    def metal(path, color, front_radius, side_radius, *, sides, hint, closed=False):
        p, f = _tube(path, front_radius, side_radius, sides=sides, hint=hint, closed=closed)
        add(p, _outward(p, f), color)

    lens = _rim_centerline()

    def nearest(x, y):
        return lens[np.sum((lens[:, :2] - [x, y])**2, axis=1).argmin()]

    outer = nearest(.0650, 1.6342)
    bridge_join = nearest(.0095, 1.6366)
    pad_join = nearest(.0074, 1.6300)
    sections = np.arange(RIM_SIDES) * (2. * np.pi / RIM_SIDES)
    silver_edge = np.maximum(-np.cos(sections), 0.)[None, :]
    top = np.clip((lens[:, 1] - 1.621) / .026, 0., 1.)[:, None]
    brushed = 22. + 62. * silver_edge * (1. - .49 * top)
    rim_color = np.array([40., 39., 41.]) + brushed.reshape(-1, 1) * [.95, 1., 1.035]
    for side in (-1, 1):
        mirror = np.array((side, 1., 1.))
        metal(lens*mirror, rim_color, RIM_DEPTH, RIM_WIDTH, sides=RIM_SIDES, hint=(0., 0., 1.), closed=True)
        # Start at the frame itself. The back tip curves down behind the auricle.
        temple = np.vstack((outer, (.072, 1.633, -.085), (.076, 1.632, -.072),
                            (.080, 1.630, -.044), (.084, 1.628, -.013), (.0848, 1.627, .012),
                            (.083, 1.624, .030), (.078, 1.605, .041), (.075, 1.590, .045)))
        metal(temple*mirror, TEMPLE, (.00113, .00115, .00104, .00094, .00098, .00124, .00137, .00125, .00097),
              .00077, sides=6, hint=(0., 1., 0.))
        hinge = np.array([outer + (.0007, -.0001, -.0011), (.0693, 1.634, -.089), (.072, 1.633, -.085)])
        metal(hinge*mirror, (107, 104, 103), (.00108, .00159, .00117),
              (.00110, .00133, .00110), sides=6, hint=(0., 1., 0.))
        pad = np.array((pad_join + (.000, -.0012, .0008), (.0085, 1.6306, -.1069),
                        (.0092, 1.6282, -.1043), (.0101, 1.6250, -.1020), (.0108, 1.6230, -.1010)))
        metal(pad*mirror, NOSE_PAD, (.00050, .00078, .00100, .00119, .00054),
              (.00052, .00108, .00142, .00135, .00062), sides=6, hint=(1., 0., 0.))
    bridge = np.vstack((bridge_join*(-1., 1., 1.), (-.0066, 1.6366, -.1097), (0., 1.6375, -.1116),
                        (.0066, 1.6366, -.1097), bridge_join))
    metal(bridge, FRAME, .00084, .00092, sides=RIM_SIDES, hint=(0., 0., 1.))


def _right_earbud(add, scale):
    # The rounded case is partly inset in the right concha. The stem sits
    # against the front of the lobe, slightly lower than the speaker body.
    case = ((.1069, 1.5699, .0540), (.1070, 1.5727, .0548), (.1060, 1.5763, .0552),
            (.1045, 1.5809, .0562), (.1029, 1.5850, .0563),
            (.1011, 1.5873, .0557), (.1005, 1.5884, .0550))
    stem = ((.1081, 1.5763, .0516), (.1089, 1.5704, .0503), (.1100, 1.5622, .0481),
            (.1101, 1.5539, .0466), (.1098, 1.5525, .0463))
    vent = ((.1100, 1.5779, .0505), (.1095, 1.5801, .0511), (.1088, 1.5820, .0518))
    tip = ((.1031, 1.5768, .0564), (.0989, 1.5777, .0615), (.0959, 1.5772, .0653),
           (.0924, 1.5767, .0680))
    shift = (scale - 1.) * np.array([.034, -.019, .037]) + scale * np.array([.0012, .0010, -.0025])
    for path, depth, width, sides, color in (
        (case, (.001, .0039, .0055, .0065, .0058, .0030, .0011),
         (.0015, .0043, .0066, .0069, .0058, .0037, .0015), 12, (243, 242, 238)),
        (stem, (.0018, .0021, .0021, .0018, .0008),
         (.0023, .0029, .0027, .0020, .00095), 9, (236, 235, 232)),
        (tip, (.0035, .0028, .0034, .00155), (.0036, .0030, .0037, .0020), 8, (209, 205, 200)),
        (vent, (.00019, .00042, .00018), (.00035, .00068, .00030), 6, (62, 61, 60)),
    ):
        points, faces = _tube(np.asarray(path) + shift, depth, width, sides=sides, hint=(.9, .1, .4))
        add(points, _outward(points, faces), color)


def append_accessories(add, add_ear, ear_scale=1.):
    """Keep the ears and the attached earbud on the same articulated part."""
    _ears(add_ear, ear_scale)
    _glasses(add)
    _right_earbud(add_ear, ear_scale)


def append_lenses(add):
    """Append one outward optical surface per lens for a single blended layer."""
    path = _rim_centerline()
    rim, _ = _tube(path, RIM_DEPTH, RIM_WIDTH, sides=RIM_SIDES, hint=(0., 0., 1.), closed=True)
    sections = rim.reshape(RIM_POINTS, RIM_SIDES, 3)
    radial = path[:, :2] - path[:, :2].mean(axis=0)
    inner = np.einsum('rsi,ri->rs', sections[:, :, :2] - path[:, None, :2], radial).argmin(axis=1)
    inner_edge = sections[np.arange(RIM_POINTS), inner]
    center = inner_edge.mean(axis=0)
    # A slight inset leaves the full metal edge visible without a coplanar seam.
    contour = .998 * (inner_edge - center)
    bow = np.array([0., 0., -.0017])
    rings = (1., .75, .50, .25)
    points = np.vstack([center + r*contour + (1.-r*r)*bow for r in rings] + [center+bow])
    faces = [_loft(i*RIM_POINTS, (i+1)*RIM_POINTS, RIM_POINTS) for i in range(len(rings)-1)]
    faces.append(_cap((len(rings)-1)*RIM_POINTS, len(points)-1, RIM_POINTS))
    front = np.concatenate(faces)[:, ::-1].copy()
    rgb = (244, 249, 252)
    add(points * (-1., 1., 1.), front[:, ::-1].copy(), rgb)
    add(points, front, rgb)
