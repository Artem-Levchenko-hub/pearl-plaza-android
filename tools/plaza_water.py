"""Water footprints and stone access ramp at the Pearl Plaza landing."""

import math

from shapely.geometry import Point, Polygon, box

import district_extra_matisov as pier
import embankment
from outer_district import _components


STAIR_AXIS_X = -49.08
WIDTH = 3.60
DRY_SETBACK = 1.30
RAMP_LENGTH = 3.50
TOE_DEPTH = .89
REACH_LENGTH = 88.
BRIDGE_CLEARANCE = .75
BOARD_CLEARANCE = 2.1
BOARDS = ((-45.7, 339., .10), (-52.6, 337., -.08))
SEAM_TOLERANCE = 1.e-7


def _lerp(a, b, t):
    return a + (b - a) * t


def _ramp_mesh(mesh, lip, toe, toe_y, level):
    def top(u, v):
        x = _lerp(_lerp(lip[0][0], lip[1][0], u), _lerp(toe[0][0], toe[1][0], u), v)
        z = _lerp(_lerp(lip[0][1], lip[1][1], u), _lerp(toe[0][1], toe[1][1], u), v)
        return x, _lerp(pier.DECK, toe_y, v), z

    # A narrow coping course and staggered gray slabs echo the landing.
    tones = ((174, 174, 170), (181, 179, 174), (169, 169, 166))
    courses = (0., .11, .32, .54, .77, 1.)
    for row, (near, far) in enumerate(zip(courses, courses[1:])):
        joints = (0., 1 / 3, 2 / 3, 1.) if row % 2 == 0 else (0., 1 / 6, .5, 5 / 6, 1.)
        # Keep the original grout coordinates where the damp band crosses a slab.
        water_marks = ((pier.DECK - level - dy) / (pier.DECK - toe_y)
                       for dy in (.10, .035, -.025))
        stations = sorted((near, far, *(v for v in water_marks if near < v < far)))
        for lo, hi in zip(stations, stations[1:]):
            mid_y = top(0., (lo + hi) * .5)[1]
            damp = max(0., min(1., (level + .10 - mid_y) / .13))
            v0, v1 = (_lerp(.055, .94, (v - near) / (far - near)) for v in (lo, hi))
            for col, (west, east) in enumerate(zip(joints, joints[1:])):
                dry = tones[(2 * row + col) % len(tones)]
                wet = tuple(round(c * (1. - .23 * damp)) for c in dry)
                mesh.quad(top(west, lo), top(east, lo), top(east, hi), top(west, hi),
                          wet, 24, ((0., v0), (1., v0), (1., v1), (0., v1)))

    base = toe_y - .14
    damp = level + .05  # Estimated visible wet band, matching the dark edge in the panorama.
    scale = .66 / (pier.DECK - base)

    def facing(a, b, high_a, high_b, low_a, low_b, u0, u1, color):
        vertices = ((a[0], high_a, a[2]), (b[0], high_b, b[2]),
                    (b[0], low_b, b[2]), (a[0], low_a, a[2]))
        uv = [(u, .12 + (v[1] - base) * scale) for u, v in zip((u0, u1, u1, u0), vertices)]
        for i, j, k, height in ((0, 1, 2, high_b - low_b), (0, 2, 3, high_a - low_a)):
            if height > 1.e-7:
                mesh.tri(vertices[i], vertices[j], vertices[k], color, 23, (uv[i], uv[j], uv[k]))

    for a, b in ((top(0., 0.), top(0., 1.)), (top(1., 1.), top(1., 0.)),
                 (top(0., 1.), top(1., 1.))):
        count = max(1, round(math.hypot(a[0] - b[0], a[2] - b[2]) / 1.42))
        stations = [0., 1.]
        if min(a[1], b[1]) < damp < max(a[1], b[1]):
            stations.insert(1, (damp - a[1]) / (b[1] - a[1]))
        for t0, t1 in zip(stations, stations[1:]):
            p = tuple(_lerp(x, y, t0) for x, y in zip(a, b))
            q = tuple(_lerp(x, y, t1) for x, y in zip(a, b))
            wet_p, wet_q = min(p[1], damp), min(q[1], damp)
            facing(p, q, wet_p, wet_q, base, base, count * t0, count * t1, (105, 112, 105))
            facing(p, q, p[1], q[1], wet_p, wet_q, count * t0, count * t1, (152, 153, 147))



def _rings(p):
    return [list(map(list, ring.coords)) for ring in (p.exterior, *p.interiors)]


def build(mesh, water, decks, boundary, canal):
    """Append the stone descent and return the JSON value for world['water'].

    Pass the absolute-height Mesh and the footprints from outer_district.water_mask.
    Access sections have X/Z centres and a full width in metres. Board headings
    are radians clockwise from north. The ramp floor goes from edgeY to wetY.
    Gameplay uses the connected canal inside the map, with bridge decks cut
    out. The animated surface still covers the local reach around the ramp.
    Area polygons contain closed rings.
    """
    if mesh.drape is not None:
        raise ValueError('Build the Matisov water access on an absolute-height mesh')

    west, east = pier.FRONT_WEST, pier.FRONT_EAST
    dx, dz = east[0] - west[0], east[1] - west[1]
    length = math.hypot(dx, dz)
    tx, tz = dx / length, dz / length
    edge = (STAIR_AXIS_X, _lerp(west[1], east[1], (STAIR_AXIS_X - west[0]) / dx))

    def offset(along, across=0.):
        return edge[0] + tz * along + tx * across, edge[1] - tx * along + tz * across

    def section(along):
        return offset(along, -WIDTH * .5), offset(along, WIDTH * .5)

    dry, wet = offset(-DRY_SETBACK), offset(RAMP_LENGTH)
    lip, toe = section(0.), section(RAMP_LENGTH)
    dry_apron = Polygon((*section(-DRY_SETBACK), *lip[::-1]))
    dry_clearance = Point(dry).buffer(.35)
    level = embankment.WATER_LEVEL
    if (pier.DECK <= level or not math.isclose(embankment.height(*dry), pier.DECK, abs_tol=.003)
            or not pier.LANDING.buffer(SEAM_TOLERANCE).covers(dry_apron)
            or not boundary.covers(dry_apron) or water.intersection(dry_apron).area > SEAM_TOLERANCE * WIDTH
            or not pier.LANDING.covers(dry_clearance) or not boundary.covers(dry_clearance)
            or water.intersects(dry_clearance)):
        raise ValueError('The Matisov access does not join the dry apron at grade')

    limits = box(embankment.WEST_TOP, edge[1] - REACH_LENGTH,
                 embankment.EAST_TOP, pier.LANDING.bounds[3] + .15)
    reach = water.intersection(boundary).intersection(limits).difference(decks.buffer(BRIDGE_CLEARANCE))
    area = next((p for p in _components(reach, 'Polygon') if p.covers(Point(wet))), None)
    ramp = Polygon((*lip, *toe[::-1]))
    if area is None or not area.buffer(SEAM_TOLERANCE).covers(ramp):
        raise ValueError('The Matisov descent extends outside the connected water reach')
    if any(not area.covers(Point(x, z).buffer(BOARD_CLEARANCE)) for x, z, _ in BOARDS):
        raise ValueError('A Matisov SUP lacks launch clearance in the water reach')

    toe_y = level - TOE_DEPTH
    _ramp_mesh(mesh, lip, toe, toe_y, level)
    playable = canal.intersection(boundary).difference(decks)
    return {
        'level': level,
        'areas': [_rings(p) for p in _components(playable, 'Polygon')],
        'surfaceAreas': [_rings(area)],
        'access': [{'dry': list(dry), 'edge': list(edge), 'wet': list(wet), 'width': WIDTH,
                    'edgeY': pier.DECK, 'wetY': toe_y}],
        'boards': [list(board) for board in BOARDS],
    }
