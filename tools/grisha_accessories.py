"""Original low-poly ears and metal glasses in Grisha's NPC coordinates."""

import numpy as np


EAR_SKIN = (214, 170, 148)
FRAME = (48, 47, 49)
TEMPLE = (49, 47, 49)
NOSE_PAD = (102, 93, 89)
RIM_POINTS, RIM_SIDES = 24, 5
RIM_DEPTH, RIM_WIDTH = .00092, .00103

# Local axes run from the root to the outer edge, from the lobe to the top,
# and from the back of the ear toward the opening of the concha.
EAR_OUTLINE = (
    (-.008, .021, .001), (-.003, .034, .003), (.012, .044, .005),
    (.030, .050, .007), (.047, .046, .008), (.061, .036, .008),
    (.070, .022, .006), (.073, .006, .004), (.071, -.009, .003),
    (.064, -.025, .001), (.053, -.037, -.001), (.040, -.045, -.001),
    (.026, -.049, -.001), (.014, -.044, .000), (.007, -.035, .001),
    (.002, -.024, .001), (-.004, -.010, .001), (-.008, .004, .001),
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
    rgb = base + np.asarray(warmth)[..., None] * (7., -3., -2.)
    rgb += np.asarray(shade)[..., None] * (1., 1., 1.)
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


def _pinna():
    outline = _sample_curve(EAR_OUTLINE, closed=True)
    count = len(outline)
    # The helix rolls forward at the upper and outer rim. The concha descends
    # toward the anterior root, and the lower lobe is thicker on both sides.
    taper = np.clip((outline[:, 0] + .006) / .034, 0., 1.)
    front_layers = (
        (1.00, .0000, .028, -.007, .001, .06, 0.),
        (.95, .0043, .029, -.006, .002, .15, 1.),
        (.89, .0080, .029, -.006, .002, .24, 2.),
        (.82, .0056, .029, -.006, .003, .23, 1.),
        (.73, .0009, .028, -.007, .003, .23, -1.),
        (.64, -.0021, .027, -.008, .002, .34, -1.),
        (.54, -.0030, .026, -.009, .002, .45, -2.),
        (.42, -.0035, .024, -.010, .001, .48, -3.),
        (.29, -.0045, .022, -.010, .000, .52, -3.),
        (.14, -.0055, .021, -.010, .000, .55, -4.),
    )
    rear_layers = (
        (.76, -.0112, .025, -.006, -.005, .07, -1.),
        (.38, -.0160, .019, -.003, -.006, .03, -1.),
    )
    rings, colors = [], []
    for index, layer in enumerate(front_layers + rear_layers):
        radius, height, u_center, v_center, lobe, warm, shade = layer
        u = u_center + radius * (outline[:, 0] - u_center)
        v = v_center + radius * (outline[:, 1] - v_center)
        w = radius * outline[:, 2] + height * (.62 + .38*taper)
        w += lobe*np.exp(-((v+.041)/.016)**2)
        notch = np.exp(-((u-.020)/.012)**2 - ((v+.012)/.017)**2)
        if radius < .60 and index < len(front_layers):
            w -= .0031*notch
            shade = shade - 8.*notch
        rings.append(np.column_stack((u, v, w)))
        colors.append(_skin_colors((count, 3), warm + .16*notch, shade))
    front_end = len(front_layers)*count
    center = len(rings)*count
    front = [_loft(i, i+count, count) for i in range(0, front_end-count, count)]
    front.append(_cap(front_end-count, center, count))
    rear = [_loft(0, front_end, count), _loft(front_end, front_end+count, count),
            _cap(front_end+count, center+1, count)]
    points = np.vstack((*rings, (.021, -.010, -.0072), (.015, -.004, -.0172)))
    uv = points[count:front_end, :2]
    # The antihelix forks above the concha. The tragus covers its anterior root.
    antihelix = _ridge(uv, ((.020, -.034), (.031, -.026), (.042, -.016), (.047, -.004),
                          (.046, .009), (.039, .023), (.031, .035)), width=.0049, height=.0076)
    crus = _ridge(uv, ((.046, .006), (.036, .012), (.027, .020), (.022, .027)),
                 width=.0043, height=.0056)
    tragus = _ridge(uv, ((.004, .007), (.011, -.002), (.013, -.011), (.008, -.022)),
                   width=.0066, height=.0080)
    cartilage = np.maximum(antihelix, crus) + tragus
    points[count:front_end, 2] += cartilage
    colors = np.vstack((*colors, _skin_colors((2, 3), (.57, .05), (-4., -1.))))
    colors[count:front_end] += np.rint(600.*cartilage).astype(np.uint8)[:, None]
    return points, np.concatenate(front + [faces[:, ::-1] for faces in rear]), colors


def _ear_space(local, side):
    u, v, w = local.T
    # Enlarge around the existing temple attachment. Keep the inset root
    # and give the cartilage some extra depth as the visible shell grows.
    u = u + np.maximum(u, 0.)
    v = 2. * v
    w = 1.80 * w
    x = side * (.071 + .8660254*u + .5000000*w)
    y = 1.597 + v
    z = .019 + .5000000*u - .8660254*w + .080*v
    return np.column_stack((x, y, z))


def _ears(add):
    points, faces, colors = _pinna()
    for side in (-1, 1):
        coordinates = _ear_space(points, side)
        add(coordinates, _outward(coordinates, faces), colors)


def _lens_path(angle):
    # The taller, softly cornered rims sit low and frame the eyes high in the opening.
    radius = 1. + .023*np.cos(4*angle) + .027*np.cos(6*angle)
    x = .0365 + .0287*radius*np.cos(angle)
    y = 1.6195 + .02945*radius*np.sin(angle)
    z = -.1067 + .18*(x-.0365) + .010*(y-1.6195)
    return np.column_stack((x, y, z))


def _rim_centerline():
    return _lens_path(np.arange(RIM_POINTS) * (2*np.pi/RIM_POINTS))


def _glasses(add):
    def metal(path, color, front_radius, side_radius, *, sides, hint, closed=False):
        p, f = _tube(path, front_radius, side_radius, sides=sides, hint=hint, closed=closed)
        add(p, _outward(p, f), color)

    count = RIM_POINTS
    lens = _rim_centerline()
    outer = lens[1]
    bridge_join, pad_join = lens[count//2-2], lens[count//2-1]
    for side in (-1, 1):
        mirror = np.array((side, 1., 1.))
        metal(lens*mirror, FRAME, RIM_DEPTH, RIM_WIDTH, sides=RIM_SIDES, hint=(0., 0., 1.), closed=True)
        # Start at the frame itself. The back tip curves down behind the auricle.
        temple = np.vstack((outer, (.073, 1.629, -.091), (.077, 1.628, -.072),
                            (.079, 1.627, -.043), (.0835, 1.625, -.012), (.0845, 1.625, .012),
                            (.083, 1.625, .031), (.080, 1.606, .041), (.077, 1.589, .045)))
        metal(temple*mirror, TEMPLE, (.00110, .00115, .00110, .00110, .00113, .00118, .00134, .00129, .00105),
              .00085, sides=6, hint=(0., 1., 0.))
        pad = np.array((pad_join + (.000, -.002, .0005), (.0094, 1.624, -.108),
                        (.0102, 1.622, -.1055), (.0109, 1.617, -.1042), (.0112, 1.614, -.1039)))
        metal(pad*mirror, NOSE_PAD, (.00055, .00080, .00110, .00125, .00065),
              (.00060, .00120, .00155, .00130, .00070), sides=5, hint=(1., 0., 0.))
    bridge = np.vstack((bridge_join*(-1., 1., 1.), (-.006, 1.6347, -.113), (0., 1.635, -.114),
                        (.006, 1.6347, -.113), bridge_join))
    metal(bridge, FRAME, .00080, .00104, sides=6, hint=(0., 0., 1.))


def _right_earbud(add):
    # The rounded case is partly inset in the right concha. The stem sits
    # against the front of the lobe, slightly lower than the speaker body.
    case = ((.1054, 1.576, .0450), (.1062, 1.5776, .0460), (.1068, 1.5805, .0467),
            (.1067, 1.5850, .0477), (.1057, 1.5885, .0485),
            (.1046, 1.5909, .0488), (.1040, 1.592, .0487))
    stem = ((.1093, 1.5815, .0432), (.1097, 1.578, .0425), (.1103, 1.569, .0423),
            (.1106, 1.560, .0417), (.1106, 1.5587, .0415))
    for path, depth, width, sides, color in (
        (case, (.001, .0035, .0056, .0064, .0052, .0032, .0011),
         (.0015, .0048, .0067, .0069, .0059, .0037, .0018), 9, (238, 237, 232)),
        (stem, (.0018, .0021, .0021, .0018, .0008),
         (.0023, .0031, .0027, .0021, .00095), 8, (233, 233, 229)),
    ):
        points, faces = _tube(path, depth, width, sides=sides, hint=(.5, 0., -.8660254))
        add(points, _outward(points, faces), color)


def append_accessories(add):
    """Append outward-wound triangle meshes as (points, faces, RGB)."""
    _ears(add)
    _glasses(add)
    _right_earbud(add)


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
