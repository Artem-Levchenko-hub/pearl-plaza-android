"""Details of the main south vestibule. Model dimensions are in local metres.

The 2025 entrance panorama and Volkov's walkthrough show two revolving bays,
banded glass, a paved grey landing and a transverse drain between the lawns.
The passage widths, module and fitting sizes are estimates from those views.
"""
import math

import mapbox_earcut
import numpy as np
from shapely.geometry import LineString, Point, box
from shapely.ops import unary_union


PORTAL_ROUTES = {
    "S_MAIN": ((-48.157, 463.269), (-48.089, 456.770), (-48.089, 450.770)),
    "S_MAIN_DRUM_W": ((-51.889, 459.75), (-51.889, 456.75), (-51.889, 450.75)),
    "S_MAIN_DRUM_E": ((-44.289, 459.79), (-44.289, 456.79), (-44.289, 450.79)),
}
DRUM_CENTERS = (PORTAL_ROUTES["S_MAIN_DRUM_W"][1][0], PORTAL_ROUTES["S_MAIN_DRUM_E"][1][0])
DRUM_RADIUS = 1.63
DRUM_HALF_WIDTH = .90
APRON_BOUNDS = (-57.65, 456.80, -38.51, 461.15)
APRON_Y = .014
METAL = (174, 182, 177)


def drum_portals():
    """Ground-floor cuts to join the existing vestibule, keyed by registry ID."""
    cuts = {}
    for portal_id in ("S_MAIN_DRUM_W", "S_MAIN_DRUM_E"):
        x = PORTAL_ROUTES[portal_id][1][0]
        cuts[portal_id] = box(x - DRUM_HALF_WIDTH, 454.70, x + DRUM_HALF_WIDTH, 457.10)
    return cuts


def drum_mouths(cuts):
    """Exterior edges to leave open in the ground-floor wall mesh."""
    mouths = {}
    for portal_id, cut in cuts.items():
        x0, _, x1, z1 = cut.bounds
        mouths[portal_id] = LineString([(x0, z1), (x1, z1)])
    return mouths


def drum_collision(x, z, through):
    shell = Point(x, z).buffer(DRUM_RADIUS - .04, quad_segs=10)
    if through:
        half = DRUM_HALF_WIDTH
        shell = shell.difference(box(x - half, z - DRUM_RADIUS, x + half, z + DRUM_RADIUS))
    return shell


def _polygons(geometry):
    if geometry.geom_type == "Polygon":
        if not geometry.is_empty:
            yield geometry
    elif geometry.geom_type in ("MultiPolygon", "GeometryCollection"):
        for component in geometry.geoms:
            yield from _polygons(component)


def _rect(mesh, x0, z0, x1, z1, y, color):
    mesh.quad((x0, y, z0), (x1, y, z0), (x1, y, z1), (x0, y, z1), color)


def _grate(mesh, bounds, y, *, along_x, pitch, frame):
    """Coplanar, non-overlapping metal and dark openings on a single surface."""
    x0, z0, x1, z1 = bounds
    start, end = (x0, x1) if along_x else (z0, z1)
    rail, rib, slot = (126, 134, 132), (97, 106, 105), (47, 54, 55)
    if end - start <= 2 * frame:
        return

    def strip(a, b, color):
        if along_x:
            _rect(mesh, a, z0 + frame, b, z1 - frame, y, color)
        else:
            _rect(mesh, x0 + frame, a, x1 - frame, b, y, color)

    if along_x:
        _rect(mesh, x0, z0, x1, z0 + frame, y, rail)
        _rect(mesh, x0, z1 - frame, x1, z1, y, rail)
    else:
        _rect(mesh, x0, z0, x0 + frame, z1, y, rail)
        _rect(mesh, x1 - frame, z0, x1, z1, y, rail)
    strip(start, start + frame, rail)
    strip(end - frame, end, rail)
    lo, hi = start + frame, end - frame
    count = math.ceil((hi - lo) / pitch)
    for i in range(count):
        a = lo + (hi - lo) * i / count
        b = lo + (hi - lo) * (i + 1) / count
        split = a + (b - a) * .30
        strip(a, split, rib)
        strip(split, b, slot)


def approach(mesh, footprint, sill, center_z):
    """Grey stone outside the existing tread supports and flush door grates."""
    mats = tuple(box(x - 1.55, center_z + 2.185, x + 1.55, center_z + 2.575)
                 for x in DRUM_CENTERS)
    if footprint is not None:
        bounds = box(*APRON_BOUNDS)
        walk = bounds.difference(footprint).difference(unary_union((sill, *mats)))
        x0, z0, x1, z1 = APRON_BOUNDS
        widths = (.89, 1.04, .83, .98, .93, 1.07)
        row_depths = (.62, .67, .60, .65)
        tints = ((172, 169, 159), (165, 164, 156), (171, 168, 162),
                 (169, 166, 156), (161, 162, 155), (169, 166, 160), (173, 170, 161))
        stones = []

        def material_uv(x, z):
            return (2., 0.)

        z, row = z0, 0
        while z < z1:
            depth = row_depths[row % len(row_depths)]
            x, col = x0 - ((.31 * row) % .79), 0
            while x < x1:
                width = widths[(col + 5 * row) % len(widths)]
                joint = (.007, .011, .008, .013)[(col + 3 * row) % 4]
                tile = walk.intersection(box(x + joint, z + .009, x + width, z + depth))
                for stone in _polygons(tile):
                    color = tints[(col * 3 + row * 2) % len(tints)]
                    mesh.slab(stone, APRON_Y, color, 38, uv_project=material_uv)
                    stones.append(stone)
                x, col = x + width, col + 1
            z, row = z + depth, row + 1
        for joint in _polygons(walk.difference(unary_union(stones))):
            mesh.slab(joint, APRON_Y, (123, 124, 117), 38, uv_project=material_uv)
    for mat in mats:
        _grate(mesh, mat.bounds, APRON_Y, along_x=False, pitch=.053, frame=.025)


def drainage(mesh, areas):
    """Replace the old transverse drain between two mapped OSM lawn polygons."""
    z = 506.0
    section = LineString([(-72., z), (-30., z)])
    west, east = "346263472", "346259640"
    banks = {key: poly.intersection(section) for _, poly, key in areas if key in (west, east)}
    if any(key not in banks or banks[key].is_empty for key in (west, east)):
        return
    x0 = banks[west].bounds[2] + .035
    x1 = banks[east].bounds[0] - .035
    if x1 > x0:
        _grate(mesh, (x0, z - .095, x1, z + .095), APRON_Y,
               along_x=True, pitch=.115, frame=.022)


def glazing_post(mesh, skin, s, low, high):
    """A front face and two visible returns, following the curved curtain wall."""
    inner, front = .036, .081
    a, b = s - .028, s + .028
    seals = (a, s - .019, s + .019, b)
    for index, (left, right) in enumerate(zip(seals, seals[1:])):
        color = METAL if index == 1 else (68, 81, 83)
        mesh.quad(skin(left, low, front), skin(right, low, front),
                  skin(right, high, front), skin(left, high, front), color)
    mesh.quad(skin(a, low, inner), skin(a, low, front),
              skin(a, high, front), skin(a, high, inner), (120, 130, 132))
    mesh.quad(skin(b, low, front), skin(b, low, inner),
              skin(b, high, inner), skin(b, high, front), (137, 146, 147))


def recessed_light(mesh, x, z, soffit):
    rim = box(x - .12, z - .12, x + .12, z + .12)
    lens = box(x - .083, z - .083, x + .083, z + .083)
    mesh.walls(rim, soffit - .030, soffit, (146, 149, 143))
    mesh.slab(rim.difference(lens), soffit - .030, (119, 124, 120))
    mesh.walls(lens, soffit - .030, soffit - .011, (78, 85, 82))
    mesh.slab(lens, soffit - .011, (222, 224, 214))


def entrance_indicator(mesh, x, z, head):
    """An unbranded arrow fixed to the exterior face above the aperture."""
    bottom = head + .115
    half_width, height, half_depth = .185, .21, .015
    face = z + half_depth
    case_color, arrow_color = (64, 85, 89), (232, 233, 221)
    base = tuple((x + dx, bottom, z + dz) for dx, dz in (
        (-half_width, -half_depth), (half_width, -half_depth),
        (half_width, half_depth), (-half_width, half_depth)))
    lid = tuple((px, bottom + height, pz) for px, _, pz in base)
    mesh.quad(*lid, case_color)
    mesh.quad(*reversed(base), case_color)
    for a, b in ((0, 1), (1, 2), (3, 0)):
        mesh.quad(base[a], base[b], lid[b], lid[a], case_color)

    # The arrow and its background share the face without overlapping.
    outline = ((-half_width, 0.), (half_width, 0.),
               (half_width, height), (-half_width, height))
    arrow = ((-.024, .035), (.024, .035), (.024, .100), (.077, .100),
             (0., .169), (-.077, .100), (-.024, .100))
    positions = [(x + dx, bottom + dy, face) for dx, dy in (*outline, *arrow)]
    ring_ends = np.array((len(outline), len(positions)), dtype=np.uint32)
    faces = mapbox_earcut.triangulate_float64(np.asarray((*outline, *arrow)), ring_ends)
    for a, b, c in faces.reshape(-1, 3):
        mesh.tri(positions[c], positions[b], positions[a], case_color)
    glyph = positions[len(outline):]
    mesh.quad(glyph[0], glyph[1], glyph[2], glyph[6], arrow_color)
    mesh.tri(glyph[5], glyph[3], glyph[4], arrow_color)


def revolving_bay(mesh, x, z, through):
    """A stationary revolving-door shell, with aligned clear slots in through mode."""
    radius = DRUM_RADIUS
    step = math.tau / 24
    if through:
        limit = math.acos(DRUM_HALF_WIDTH / radius)
        count = math.ceil(2 * limit / step)
        panels = [(side - limit + 2 * limit * j / count,
                   side - limit + 2 * limit * (j + 1) / count)
                  for side in (0., math.pi) for j in range(count)]
    else:
        panels = [(j * step, (j + 1) * step) for j in range(24)
                  if math.sin((j + .5) * step) >= -.31]

    def point(angle, y, r=radius):
        return (x + r * math.cos(angle), y, z + r * math.sin(angle))

    bands = ((.14, .72, 21, (255, 255, 255)),
             (.72, .758, 0, (171, 152, 122)),
             (.758, 1.87, 21, (255, 255, 255)),
             (1.87, 1.908, 0, (171, 152, 122)),
             (1.908, 2.72, 21, (255, 255, 255)))
    for j, (a, b) in enumerate(panels):
        for lo, hi, mat, color in bands:
            mesh.quad(point(a, lo), point(b, lo), point(b, hi), point(a, hi), color, mat,
                      [(j*.33, lo), ((j+1)*.33, lo), ((j+1)*.33, hi), (j*.33, hi)])
        if j % 3 == 1:
            px, _, pz = point(a, 0.)
            mesh.box(px, .13, pz, .050, 2.60, .050, METAL)
        if through:
            mesh.quad(point(a, .095, radius + .015), point(b, .095, radius + .015),
                      point(b, .19, radius + .015), point(a, .19, radius + .015), METAL)

    if through:
        # At the chord endpoints the frame is entirely outside the opening.
        reach = math.sqrt(radius * radius - DRUM_HALF_WIDTH * DRUM_HALF_WIDTH)
        for side in (-1., 1.):
            px = x + side * (DRUM_HALF_WIDTH + .033)
            for pz in (z - reach, z + reach):
                mesh.box(px, .075, pz, .066, 2.66, .068, METAL)
    else:
        r = radius + .015
        mesh.rings([(x, .095, z, r, r), (x, .19, z, r, r)], METAL, n=28)
    for lo, hi, r, color in (
            (2.68, 2.80, radius + .03, (103, 111, 112)),
            (2.80, 3.09, radius + .055, (187, 193, 193))):
        mesh.rings([(x, lo, z, r, r), (x, hi, z, r, r)], color, n=28)
