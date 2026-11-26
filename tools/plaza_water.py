"""Playable reach of the Matisov Canal at the Pearl Plaza landing."""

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


def _ramp_mesh(mesh, lip, toe, toe_y):
    def top(u, v):
        x = _lerp(_lerp(lip[0][0], lip[1][0], u), _lerp(toe[0][0], toe[1][0], u), v)
        z = _lerp(_lerp(lip[0][1], lip[1][1], u), _lerp(toe[0][1], toe[1][1], u), v)
        return x, _lerp(pier.DECK, toe_y, v), z

    # Reuse the pier's stone paving and masonry materials.
    tones = ((174, 174, 170), (181, 179, 174), (169, 169, 166))
    courses = (0., .23, .48, .74, 1.)
    for row, (near, far) in enumerate(zip(courses, courses[1:])):
        joints = (0., 1 / 3, 2 / 3, 1.) if row % 2 == 0 else (0., 1 / 6, .5, 5 / 6, 1.)
        for col, (west, east) in enumerate(zip(joints, joints[1:])):
            mesh.quad(top(west, near), top(east, near), top(east, far), top(west, far),
                      tones[(2 * row + col) % len(tones)], 24,
                      ((0., .055), (1., .055), (1., .94), (0., .94)))

    base = toe_y - .14
    for a, b in ((top(0., 0.), top(0., 1.)), (top(1., 1.), top(1., 0.)),
                 (top(0., 1.), top(1., 1.))):
        count = max(1, round(math.hypot(a[0] - b[0], a[2] - b[2]) / 1.42))
        mesh.quad(a, b, (b[0], base, b[2]), (a[0], base, a[2]), (128, 134, 125), 23,
                  ((0., .78), (count, .78), (count, .12), (0., .12)))


def build(mesh, water, decks, boundary):
    """Append the stone descent and return the JSON value for world['water'].

    Pass the absolute-height Mesh and the footprints from outer_district.water_mask.
    Access sections have X/Z centres and a full width in metres. Board headings
    are radians clockwise from north. The ramp floor goes from edgeY to wetY.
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
    _ramp_mesh(mesh, lip, toe, toe_y)
    return {
        'level': level,
        'areas': [[list(map(list, ring.coords)) for ring in (area.exterior, *area.interiors)]],
        'access': [{'dry': list(dry), 'edge': list(edge), 'wet': list(wet), 'width': WIDTH,
                    'edgeY': pier.DECK, 'wetY': toe_y}],
        'boards': [list(board) for board in BOARDS],
    }
