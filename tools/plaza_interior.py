"""Public rooms of Pearl Plaza in the exterior map's metre coordinates.

The visitor plans (pearlplaza.ru/scheme/) give circulation and the food court.
The entrances and roof lanterns are registered to OSM. Heights, storefronts,
furniture and the exact outlines of the mezzanines are estimates.
"""
import math

from shapely.geometry import LineString, Point, Polygon, box
from shapely.geometry.polygon import orient
from shapely.ops import linemerge, unary_union

from plaza import collision_footprint
from plaza_floor import add_floor
import plaza_east_portals
import plaza_north_portals
import plaza_portals
import plaza_south


FLOORS = (0., 5.1, 10.2)
ROOF = 16.4
PORTAL = box(-49.9, 454.7, -46.3, 457.1)
WEST_ESCALATOR_WELL = (-117.6, 414.05, -101.6, 421.7)
WEST_UPPER_ESCALATOR_WELL = (-99.65, 414.05, -83.2, 421.7)

# F1 axes also register the entry mats.
PUBLIC_APPROACHES = tuple((portal.id, *portal.axis) for portal in plaza_portals.PORTALS)
INTERIOR = 50
EMISSIVE = 51
WHITE = (242, 239, 229)
PLASTER = (225, 225, 216)
GRAPHITE = (57, 65, 67)
METAL = (176, 188, 190)
LAMP = (255, 250, 227)

# Recess centre lines by level, registered to the public decks in world metres.
# Endpoints describe the aperture. The diffuser starts .042 m inside each end.
GALLERY_CHANNEL_HALF_WIDTH = .24
GALLERY_DIFFUSER_HALF_WIDTH = .058
GALLERY_DIFFUSER_INSET = .042
GALLERY_DIFFUSER_RISE = .092
GALLERY_LIGHT_CHANNELS = (
    (
        ('S_MAIN_W', (-54.9, 432.4), (-54.9, 454.85)),
        ('S_MAIN_E', (-41.28, 432.4), (-41.28, 454.85)),
        ('F1_GALLERY_W', (-78., 423.45), (-64., 423.45)),
        ('F1_GALLERY_E', (-28., 423.45), (-14., 423.45)),
    ),
    (
        ('F2_GALLERY_W_N', (-113.7, 411.52), (-84.6, 411.52)),
        ('F2_GALLERY_W_S', (-113.7, 423.06), (-84.6, 423.06)),
        ('F2_GALLERY_E_N', (-22.6, 411.52), (10.7, 411.52)),
        ('F2_GALLERY_E_S', (-22.6, 423.06), (10.7, 423.06)),
    ),
    (
        ('F3_GALLERY_W', (-83.1, 423.79), (-63.8, 423.79)),
        ('F3_GALLERY_E', (-33.7, 412.14), (-16.3, 412.14)),
        ('F3_DINING_EDGE', (-78.4, 410.5), (-62.4, 410.5)),
    ),
)

# The actual roof openings are cut by the exterior baker. These insets keep
# the white reveals inside the three glazed lanterns (OSM 875286175–177).
LANTERNS = (
    box(-56.03, 379.05, -40.31, 456.55),
    box(-113.76, 413.23, -60.99, 421.39),
    box(-36.34, 413.37, 15.73, 421.61),
)


def _polygons(geometry):
    if geometry.is_empty:
        return
    if geometry.geom_type == 'Polygon':
        yield geometry
    else:
        for component in getattr(geometry, 'geoms', ()):
            yield from _polygons(component)


def _rings(polygon):
    return [list(ring.coords) for ring in (polygon.exterior, *polygon.interiors)]


def _rounded(x0, z0, x1, z1, radius):
    return box(x0 + radius, z0 + radius, x1 - radius, z1 - radius).buffer(
        radius, quad_segs=3)


def _layouts(footprint, *, ground_portals=()):
    inside = footprint.buffer(-.36, join_style='mitre')
    cross = box(-120.5, 410.85, 13., 425.25)
    long_cross = box(-144.0, 410.65, 41.6, 425.6)
    spine = box(-57.4, 378.95, -38.75, 453.8)
    junction = _rounded(-65.4, 408.45, -31.2, 427.05, 2.35)
    ground = unary_union([
        cross, spine, junction, box(-55.55, 440., -40.63, 456.32),
        box(-8.8, 374.25, 3.6, 418.2),
        LineString([(-130.54, 372.2), (-114.15, 415.8)]).buffer(5.85, cap_style='square'),
        LineString([(4.85, 419.1), (37.24, 465.3)]).buffer(5.7, cap_style='square'),
    ]).intersection(inside).union(PORTAL)
    if ground_portals:
        ground = ground.union(unary_union(ground_portals))
    mezzanine = unary_union([
        long_cross, spine, junction, box(-8.8, 374.25, 5.0, 417.5),
        box(-56.4, 446.2, -39.75, 455.8),
    ]).intersection(inside)
    upper = unary_union([
        long_cross, spine, junction, box(-56.4, 446.2, -39.75, 455.8),
        _rounded(-82.4, 372.4, -37.9, 417.35, 2.8),
    ]).intersection(inside)
    return [outline.simplify(.005, preserve_topology=True) for outline in (ground, mezzanine, upper)]


def _shafts():
    south = _rounded(-54.05, 427.2, -42.0, 447.7, 1.1)
    north = _rounded(-54.05, 389.65, -42.0, 406.2, 1.1)
    west = _rounded(*WEST_ESCALATOR_WELL, .8)
    east = _rounded(-3.8, 414.05, 13.15, 421.7, .8)
    west_upper = _rounded(*WEST_UPPER_ESCALATOR_WELL, .8)
    east_upper = _rounded(-21.6, 414.05, -5.8, 421.7, .8)
    openings = [(), (south, north, west, east), (south, north, west, west_upper, east_upper, east)]
    # Two independent lanes at each public escalator bank. The ends meet
    # straight sections of the holes; the rounded corners remain guarded.
    ramps = []
    for x in (-51.6, -44.45):
        ramps.extend([
            [(x, 441.6), (x, 427.2), 1.94, FLOORS[0], FLOORS[1]],
            [(x, 403.8), (x, 389.65), 1.94, FLOORS[0], FLOORS[1]],
        ])
    for z in (416.0, 419.65):
        ramps.extend([
            [(-115.6, z), (-101.6, z), 1.94, FLOORS[0], FLOORS[1]],
            [(10.2, z), (-3.8, z), 1.94, FLOORS[0], FLOORS[1]],
            [(-97.25, z), (-83.2, z), 1.94, FLOORS[1], FLOORS[2]],
            [(-7.6, z), (-21.6, z), 1.94, FLOORS[1], FLOORS[2]],
        ])
    return openings, ramps


class _Span:
    """Local coordinates along a wall, rail or flight of steps."""

    def __init__(self, start, end):
        self.x, self.z = start
        dx, dz = end[0] - self.x, end[1] - self.z
        self.length = math.hypot(dx, dz)
        self.dx, self.dz = dx / self.length, dz / self.length

    def point(self, distance, height, depth=0.):
        return (self.x + distance * self.dx + depth * self.dz, height,
                self.z + distance * self.dz - depth * self.dx)

    def panel(self, mesh, start, end, lo, hi, color, depth=0., material=INTERIOR):
        mesh.quad(self.point(start, lo, depth), self.point(end, lo, depth),
                  self.point(end, hi, depth), self.point(start, hi, depth), color, material)

    def rectangle(self, start, end, near, far):
        corners = [self.point(s, 0., d) for s, d in
                   ((start, near), (end, near), (end, far), (start, far))]
        return Polygon([(x, z) for x, _, z in corners])


def _beam(mesh, start, end, width, depth, color, *, caps=True, material=0):
    span = _Span((start[0], start[2]), (end[0], end[2]))
    corners = [(width * -.5, 0.), (width * .5, 0.),
               (width * .5, -depth), (width * -.5, -depth)]
    a = [span.point(0., start[1] + h, d) for d, h in corners]
    b = [span.point(span.length, end[1] + h, d) for d, h in corners]
    for j in range(4):
        k = (j + 1) % 4
        mesh.quad(a[j], b[j], b[k], a[k], color, material)
    if caps:
        mesh.quad(*a, color, material)
        mesh.quad(*reversed(b), color, material)


def _wall(walls, polygon, low, high):
    walls.extend([_rings(part), low, high] for part in _polygons(polygon) if part.area > 1e-5)


def _slab(mesh, geometry, height, color, material=INTERIOR):
    for polygon in _polygons(geometry):
        if polygon.area > 1e-5:
            mesh.slab(polygon, height, color, material)


# Five-column lettering keeps shop windows and wayfinding in the same mesh.
_GLYPHS = {
    'А': (14, 17, 17, 31, 17, 17, 17), 'Б': (31, 16, 16, 30, 17, 17, 30),
    'В': (30, 17, 17, 30, 17, 17, 30), 'Г': (31, 16, 16, 16, 16, 16, 16),
    'Д': (14, 10, 10, 10, 10, 31, 17), 'Е': (31, 16, 16, 30, 16, 16, 31),
    'Ж': (21, 21, 14, 4, 14, 21, 21), 'З': (30, 1, 1, 14, 1, 1, 30),
    'И': (17, 17, 19, 21, 25, 17, 17),
    'К': (17, 18, 20, 24, 20, 18, 17), 'Л': (15, 9, 9, 9, 9, 9, 17),
    'М': (17, 27, 21, 21, 17, 17, 17), 'Н': (17, 17, 17, 31, 17, 17, 17),
    'О': (14, 17, 17, 17, 17, 17, 14), 'П': (31, 17, 17, 17, 17, 17, 17),
    'Р': (30, 17, 17, 30, 16, 16, 16), 'С': (14, 17, 16, 16, 16, 17, 14),
    'Т': (31, 4, 4, 4, 4, 4, 4), 'У': (17, 17, 10, 4, 4, 8, 16),
    'Ф': (4, 14, 21, 21, 14, 4, 4), 'Ц': (18, 18, 18, 18, 18, 31, 1),
    'Ч': (17, 17, 17, 15, 1, 1, 1), 'Ш': (21, 21, 21, 21, 21, 21, 31),
    'Ы': (17, 17, 17, 29, 21, 21, 29),
    'Ь': (16, 16, 16, 30, 17, 17, 30), 'Я': (15, 17, 17, 15, 5, 9, 17),
    '1': (4, 12, 4, 4, 4, 4, 14), '2': (14, 17, 1, 2, 4, 8, 31),
    '3': (30, 1, 1, 14, 1, 1, 30), ' ': (0,) * 7,
}

_SHOP_COLORS = ((136, 102, 91), (127, 137, 126), (147, 110, 80),
                (115, 126, 157), (108, 142, 119), (143, 120, 94))
_FOOD_COLORS = ((140, 101, 68), (174, 138, 88), (171, 86, 66), (104, 139, 128))


def _strokes(rows):
    active = {}
    for row, bits in enumerate((*rows, 0)):
        continued = {}
        column = 0
        while column < 5:
            left = column
            while column < 5 and bits & (16 >> column):
                column += 1
            if left == column:
                column += 1
                continue
            run = left, column
            continued[run] = active.pop(run, row)
        for (left, right), top in active.items():
            yield left, right, top, row
        active = continued


def _label(mesh, span, center, y, word, max_width, color, depth):
    pixel = min(.066, max_width / (len(word) * 6))
    start = center - (len(word) * 6 - 1) * pixel * .5
    for j, ch in enumerate(word):
        for left, right, top, bottom in _strokes(_GLYPHS[ch]):
            x0 = start + (6 * j + left) * pixel
            x1 = start + (6 * j + right) * pixel
            span.panel(mesh, x0, x1, y + (7 - bottom) * pixel,
                       y + (7 - top) * pixel, color, depth)


def _sign(mesh, span, y, ceiling, word, *, material=0):
    start, end = (span.point(s, y + .64, .03) for s in (0., span.length))
    _beam(mesh, start, end, .07, .64, GRAPHITE, material=material)
    _label(mesh, span, span.length * .5, y + .088, word, span.length - .48, WHITE, -.014)
    for s in (.30, span.length - .30):
        x, _, z = span.point(s, y, .03)
        mesh.box(x, y + .64, z, .038, ceiling - y - .64, .038, METAL, material)


def _display_shelf(mesh, span, left, right, y, depth, lamp_y, color, objects):
    """Divide the shelf into lit and occluded faces under the overhead strip."""
    front, near, rear = .42, .68, 1.01
    shade = tuple(round(value * .77) for value in color)
    cursor = left
    for x, height in objects:
        start, end = x - .175, x + .175
        # Project the top rear edge away from the light onto the shelf.
        shadow_end = min(depth, rear + (rear - .305) * height / (lamp_y - y - height))
        for a, b, d0, d1, tint in (
            (cursor, start, front, depth, color),
            (start, end, front, near, color),
            (start, end, near, shadow_end, shade),
            (start, end, shadow_end, depth, color),
        ):
            if d1 > d0:
                _slab(mesh, span.rectangle(a, b, d0, d1), y, tint)
        cursor = end
    _slab(mesh, span.rectangle(cursor, right, front, depth), y, color)


def _showcase(mesh, span, a, b, floor, color, food, back, *,
              both_display_sides=False, close_base=False):
    center = (a + b) * .5
    left, right = a + .14, b - .14
    warm = food or color[0] > color[2]
    metal = (163, 151, 129) if warm else (154, 167, 170)
    shelf = (221, 207, 175) if warm else (204, 207, 195)
    soffit = (209, 191, 157) if warm else (192, 197, 191)
    lamp_y = floor + 3.562
    plinth_y = floor + .025
    rear_base = plinth_y if close_base else floor + .12
    side_start, side_top = floor + .08, floor + 3.56
    side_base = plinth_y if close_base else side_start
    span.panel(mesh, left, right, rear_base, floor + 3.28, color, back)
    span.panel(mesh, left, right, floor + 3.28, floor + 3.6,
               tuple(round(value * .82) for value in color), back)
    for s, d in ((left, .015), (right, -.015)):
        bottom = s + d * (side_base - side_start) / (side_top - side_start)
        mesh.quad(span.point(bottom, side_base), span.point(bottom, side_base, back),
                  span.point(s + d, side_top, back), span.point(s + d, side_top),
                  (171, 164, 143) if warm else (153, 161, 158), INTERIOR)
    _slab(mesh, span.rectangle(left, right, 0., back), plinth_y, (159, 151, 134))
    _slab(mesh, span.rectangle(left, right, 0., back), floor + 3.57, soffit)
    _slab(mesh, span.rectangle(left + .18, right - .18, .27, .34), lamp_y, LAMP, EMISSIVE)
    for s in (left, right, center):
        p, q = s - .023, s + .023
        lo, hi = floor + .06, floor + 3.57
        span.panel(mesh, p, q, lo, hi, metal, -.017)
        for x, first, last in ((p, .049, -.017), (q, -.017, .049)):
            mesh.quad(span.point(x, lo, first), span.point(x, lo, last),
                      span.point(x, hi, last), span.point(x, hi, first),
                      (91, 99, 98), INTERIOR)

    span.panel(mesh, a, b, floor + .08, floor + .148, GRAPHITE, -.028)
    mesh.quad(span.point(a, floor + .148, -.028), span.point(b, floor + .148, -.028),
              span.point(b, floor + .174, .079), span.point(a, floor + .174, .079),
              (180, 177, 162), INTERIOR)
    span.panel(mesh, a, b, floor + 2.82, floor + 2.855, GRAPHITE, -.02)
    span.panel(mesh, a, b, floor + 3.56, floor + 4.3, GRAPHITE, -.035)
    mesh.quad(span.point(b, floor + 3.56, -.035), span.point(a, floor + 3.56, -.035),
              span.point(a, floor + 3.52, .127), span.point(b, floor + 3.52, .127),
              (101, 105, 100), INTERIOR)
    span.panel(mesh, a + .10, b - .10, floor + 4.29, floor + 4.33, LAMP, -.039, EMISSIVE)

    display = floor + (1.24 if food else 1.17)
    objects = [(left + (j + 1) * (right - left) / 4., .31 + j * .09) for j in range(3)]
    for h in ((.84, 1.24) if food else (.47, 1.17, 1.86)):
        y = floor + h
        if y == display:
            _display_shelf(mesh, span, left + .16, right - .16, y, back - .10, lamp_y,
                           shelf, objects)
        else:
            _slab(mesh, span.rectangle(left + .16, right - .16, .42, back - .10), y, shelf)
        span.panel(mesh, left + .16, right - .16, y - .067, y,
                   (177, 155, 115) if food else GRAPHITE, .42)
    for j, (s, height) in enumerate(objects):
        tint = ((196, 182, 154), (87, 106, 113), (177, 130, 111))[j]
        span.panel(mesh, s - .175, s + .175, display, display + height, tint, .68)
        _slab(mesh, span.rectangle(s - .175, s + .175, .68, 1.01), display + height, tint)
        offset = .175 if j == 2 else -.175
        side = s + offset
        mesh.quad(span.point(side, display, .68), span.point(side, display, 1.01),
                  span.point(side, display + height, 1.01), span.point(side, display + height, .68),
                  tint, INTERIOR)
        if both_display_sides:
            opposite = s - offset
            first, last = (1.01, .68) if offset > 0. else (.68, 1.01)
            mesh.quad(span.point(opposite, display, first), span.point(opposite, display, last),
                      span.point(opposite, display + height, last),
                      span.point(opposite, display + height, first), tint, INTERIOR)


def _entry_showcase(mesh, span, a, b, floor, back, west):
    """The first two F1 bays, seen on approach from the south entrance."""
    frame, edge, backboard, accent = (
        ((109, 82, 60), (181, 153, 111), (116, 100, 82), (160, 128, 96)) if west else
        ((64, 77, 75), (164, 174, 162), (91, 108, 104), (137, 151, 137))
    )
    dark = (58, 53, 47) if west else (46, 57, 56)
    inside_floor = (148, 130, 105) if west else (136, 146, 137)
    left, right = a + .28, b - .28

    def casework(start, end, near, far, low, high, color, shadow=None):
        profile = span.rectangle(start, end, near, far)
        mesh.walls(profile, floor + low, floor + high, color, INTERIOR)
        if shadow is None:
            mesh.slab(profile, floor + high, color, INTERIOR)
        else:
            _slab(mesh, profile.difference(shadow), floor + high, color)
            _slab(mesh, shadow, floor + high, dark)

    def north_station(distance):
        return b - distance if west else a + distance

    # Recessed toe kick, visible sill, opaque jamb returns and a deep lintel.
    span.panel(mesh, a + .04, b - .04, floor + .025, floor + .146, dark, .11)
    casework(a + .02, b - .02, .02, .29, .146, .195, edge)
    _slab(mesh, span.rectangle(left, right, .43, back), floor + .040, inside_floor)
    _slab(mesh, span.rectangle(left, right, .29, .43), floor + .040, dark)
    for start, end in ((a + .02, left), (right, b - .02)):
        casework(start, end, .069, back, .195, 3.53, frame)
        span.panel(mesh, start + .028, end - .028, floor + .21, floor + 3.51, edge, .027)
    casework(a + .02, b - .02, .069, .39, 3.53, 4.30, frame)
    span.panel(mesh, left, right, floor + 3.60, floor + 3.675, dark, .027)
    span.panel(mesh, left, right, floor + 4.12, floor + 4.19, edge, .027)
    _slab(mesh, span.rectangle(left, right, .39, back), floor + 3.52, accent)
    span.panel(mesh, left, right, floor + .041, floor + 3.52, backboard, back)
    # Tall matte finish panels stand proud of the rear lining.
    panels = ((.62, 2.58), (3.40, 6.94)) if west else ((.66, 3.62), (4.09, 7.77))
    for lo, hi in panels:
        q, r = sorted((north_station(lo), north_station(hi)))
        span.panel(mesh, q, r, floor + .20, floor + 3.42, accent, back - .055)
    lintel_base = span.rectangle(left, right, .069, .39)
    light_slot = span.rectangle(left + .10, right - .10, .229, .257)
    _slab(mesh, lintel_base.difference(light_slot), floor + 3.53, dark)
    _slab(mesh, light_slot, floor + 3.53, (224, 210, 178) if west else (210, 220, 211), EMISSIVE)

    if west:
        # Two staggered plinths, with a necked bottle and a wide open bowl.
        for station, width, top, tint, ceramic, profile in (
            (1.20, 1.48, 1.03, (177, 141, 99), (223, 216, 192),
             ((0., .24), (.08, .35), (.48, .39), (.73, .14), (.84, .14),
              (.84, .105), (.77, .105))),
            (3.65, 1.90, .62, (164, 127, 92), (104, 132, 112),
             ((0., .25), (.07, .33), (.22, .48), (.28, .50), (.28, .43), (.10, .25))),
        ):
            s = north_station(station)
            lo, hi = s - width / 2, s + width / 2
            x, _, z = span.point(s, floor, .71)
            base_shadow = Point(x, z).buffer(profile[0][1] + .065, quad_segs=2)
            casework(lo + .055, hi - .055, .39, 1.04, .041, .116, dark)
            casework(lo, hi, .34, 1.09, .116, top, tint, shadow=base_shadow)
            mesh.rings([(x, floor + top + y, z, rx, rx * .90) for y, rx in profile],
                       ceramic, INTERIOR, n=8)
        s = north_station(6.38)
        casework(s - .92, s + .92, .34, 1.10, .04, .80, (136, 107, 77))
        casework(s - .39, s + .27, .49, .92, .80, .875, (189, 178, 151))
        casework(s - .22, s + .39, .53, .87, .875, .93, (101, 114, 111))
    else:
        # Open bookcase with different shelf spans and blocks of upright books.
        start, end = north_station(.57), north_station(4.64)
        casework(start, end, .49, 1.14, .041, .303, dark)
        for s in (start, end - .13):
            casework(s, s + .13, .43, 1.17, .303, 3.04, frame)
        for top in (1.13, 2.07, 3.04):
            casework(start + .13, end - .13, .43, 1.14, top - .088, top, edge)
        for station, width, shelf, height, tint in (
            (.94, .38, .303, .61, (187, 174, 143)),
            (1.42, .48, .303, .49, (139, 154, 143)),
            (2.30, .62, .303, .34, (149, 104, 82)),
            (1.14, .72, 1.13, .62, (221, 211, 182)),
            (2.02, .48, 1.13, .46, (93, 117, 120)),
            (3.26, .58, 1.13, .18, (171, 151, 114)),
            (2.64, .41, 2.07, .49, (183, 195, 175)),
        ):
            s = north_station(station)
            casework(s - width / 2, s + width / 2, .48, .93, shelf, shelf + height, tint)
        s = north_station(6.44)
        casework(s - 1.02, s + 1.02, .35, 1.13, .04, .86, (95, 119, 111))
        casework(s - .64, s + .38, .53, .98, .86, .956, (202, 187, 153))
        casework(s - .49, s + .43, .57, .91, .956, 1.036, (117, 141, 142))


def _storefronts(mesh, walls, outline, footprint, floor, ceiling, number, openings, mouths):
    ring = list(orient(outline, sign=1.).exterior.coords)
    facade_room = footprint.buffer(-.09)
    shell = collision_footprint(footprint) if number == 0 else None
    edges = zip(ring, ring[1:])
    if shell is not None:
        edges = plaza_north_portals.visible_edges(edges, openings)
    for start, end in edges:
        if shell is not None:
            edge = plaza_east_portals.gallery_edge(start, end, shell)
            if edge is None:
                continue
            start, end = edge
        if math.dist(start, end) < .02:
            continue
        x = (start[0] + end[0]) * .5
        z = (start[1] + end[1]) * .5
        if number == 0 and ((z > 456.315 and -50.01 < x < -46.19)
                            or any(mouth.distance(Point(x, z)) < .006 for mouth in mouths)):
            continue  # The fitted exterior door frames own the portal.
        span = _Span(start, end)
        if z < 379.5 and -56.4 < x < -39.45:
            _canal_front(mesh, walls, span, floor, ceiling, number)
            continue
        n = max(1, math.ceil(span.length / 10.1))
        food = number == 2 and x < -76. and z < 411.
        palette = _FOOD_COLORS if food else _SHOP_COLORS
        for j in range(n):
            a, b = j * span.length / n, (j + 1) * span.length / n
            variant = j + round(x * 2 + z) + number
            back = (1.28, 1.43, 1.55)[variant % 3]
            shop = (b - a > 2.7
                    and facade_room.covers(span.rectangle(a + .02, b - .02, 0., 1.32))
                    and outline.intersection(span.rectangle(a + .02, b - .02, .02, 1.32)).area < .001)
            if shop:
                if back > 1.28:
                    deep = span.rectangle(a + .02, b - .02, 0., back + .035)
                    inset = span.rectangle(a + .02, b - .02, .02, back + .035)
                    if not facade_room.covers(deep) or outline.intersection(inset).area >= .001:
                        back = 1.28
                bx, _, bz = span.point((a + b) * .5, floor)
                south_entry = (number == 0 and 444.883 < bz < 453.8
                               and (abs(bx + 57.4) < .01 or abs(bx + 38.75) < .01))
                if south_entry:
                    _entry_showcase(mesh, span, a, b, floor, back, west=bx < -48.)
                else:
                    faces_east_bank = number == 1 and 5.08 < bx < 14.21 and abs(bz - 425.6) < .01
                    north_f3_bay = number == 2 and -13.03 < bx < -3.925 and abs(bz - 410.65) < .01
                    west_f1_corner = number == 0 and -112. < bx < -104. and 406. < bz < 411.
                    _showcase(mesh, span, a, b, floor, palette[variant % len(palette)], food, back,
                              both_display_sides=faces_east_bank, close_base=north_f3_bay or west_f1_corner)
                span.panel(mesh, a, b, floor + 4.3, ceiling, WHITE)
            else:
                span.panel(mesh, a, b, floor, ceiling, PLASTER)
            span.panel(mesh, a, b, floor, floor + .09, (101, 109, 105), -.016)


def _canal_front(mesh, walls, span, floor, ceiling, number):
    # The exterior module provides the canal curtain wall; this sill holds
    # the public gallery back from it and supplies the interior framing.
    _beam(mesh, span.point(0., floor + .34, .13), span.point(span.length, floor + .34, .13),
          .42, .34, WHITE)
    for y in (floor + .37, floor + 1.13, ceiling - .12):
        _beam(mesh, span.point(0., y), span.point(span.length, y), .09, .065, METAL)
    if number < 2:
        span.panel(mesh, 0., span.length, floor + .39, ceiling - .12, (137, 164, 177), .045)
    else:
        _wall(walls, span.rectangle(0., span.length, -.072, .072), floor, floor + 1.23)
    for s in range(1, math.ceil(span.length), 2):
        x, _, z = span.point(s, floor)
        mesh.box(x, floor + .34, z, .063, ceiling - floor - .46, .10, METAL)


def _handrail(mesh, rails, floor):
    path = linemerge(rails) if rails.geom_type == 'MultiLineString' else rails
    rail = path.buffer(.042, cap_style='flat', join_style='mitre')
    _slab(mesh, rail, floor + 1.10, GRAPHITE)
    for section in _polygons(rail):
        mesh.walls(section, floor + 1.045, floor + 1.10, GRAPHITE, INTERIOR)


def _railing(mesh, walls, line, floor, *, handrail=True):
    _wall(walls, line.buffer(.092, cap_style='square', join_style='mitre'), floor, floor + 1.21)
    for start, end in zip(line.coords, list(line.coords)[1:]):
        if math.dist(start, end) < .015:
            continue
        span = _Span(start, end)
        span.panel(mesh, 0., span.length, floor - .292, floor + .018, WHITE)
        span.panel(mesh, 0., span.length, floor + .115, floor + .164, METAL)
    if handrail:
        _handrail(mesh, line, floor)
    qty = math.ceil(line.length / 1.68)
    for i in range(qty):
        p = line.interpolate(i * line.length / qty)
        mesh.box(p.x, floor + .13, p.y, .046, .94, .046, METAL, INTERIOR)


def _rail_edging(mesh, rails, floor):
    # Rejoin the outline's starting seam before extruding the profile.
    # Ramp gates remain open at the ends of the merged lines.
    path = linemerge(rails) if rails.geom_type == 'MultiLineString' else rails
    edging = path.buffer(.033, cap_style='flat', join_style='mitre')
    for section in _polygons(edging):
        mesh.walls(section, floor - .354, floor - .292, (85, 94, 94), INTERIOR)
        mesh.slab(section, floor - .354, (143, 151, 147), INTERIOR)


def _ramp(mesh, walls, ramp):
    start, end, width, lower, upper = ramp
    span = _Span(start, end)
    rise = upper - lower
    for side in (-1, 1):
        edge = side * (width * .5 + .075)
        p = lambda s, h: span.point(s * span.length, lower + s * rise + h, edge)
        for y, w, h, color in ((-.035, .165, .25, WHITE), (.16, .135, .13, METAL),
                               (1.02, .095, .09, GRAPHITE), (.213, .038, .019, (108, 196, 220))):
            _beam(mesh, p(0., y), p(1., y), w, h, color, material=INTERIOR)
        for i in range(9):
            t = i / 8
            x, by, z = p(t, .12)
            mesh.box(x, by, z, .057, .83, .057, METAL, INTERIOR)
        for j in range(8):
            a, b = j / 8, (j + 1) / 8
            barrier = span.rectangle(a * span.length, b * span.length, edge - .075, edge + .075)
            _wall(walls, barrier, lower + a * rise - .10, lower + b * rise + 1.18)

    # The player follows a continuous slope. The treads stay close to
    # this surface so the feet can use their normal contact solver.
    steps = math.ceil(rise / .13)
    half = width / 2
    for i in range(steps):
        a, b = i * span.length / steps, (i + 1) * span.length / steps
        top = lower + (i + .5) / steps * rise
        mesh.quad(span.point(a, top, -half), span.point(b, top, -half),
                  span.point(b, top, half), span.point(a, top, half), (105, 115, 116), INTERIOR)
        mesh.quad(span.point(a, top, -half), span.point(a, top, half),
                  span.point(a, max(lower, top - rise / steps), half),
                  span.point(a, max(lower, top - rise / steps), -half), (68, 77, 81), INTERIOR)
        mesh.quad(span.point(a, top + .003, -half), span.point(a + .022, top + .003, -half),
                  span.point(a + .022, top + .003, half), span.point(a, top + .003, half),
                  (168, 173, 164), INTERIOR)
    last_tread = upper - rise / (2 * steps)
    landing = span.length
    mesh.quad(span.point(landing, upper, -half), span.point(landing, upper, half),
              span.point(landing, last_tread, half), span.point(landing, last_tread, -half),
              (101, 112, 113), INTERIOR)
    _beam(mesh, span.point(0., lower - .10), span.point(span.length, upper - .10),
          width + .18, .19, (168, 177, 176), material=INTERIOR)


def _disk(mesh, x, y, z, r, housing=GRAPHITE):
    sides = 16 if r >= .8 else 12
    mesh.rings([(x, y, z, r, r), (x, y + .13, z, r, r)], housing, n=sides)
    mesh.slab(Point(x, z).buffer(r * .95, quad_segs=sides // 4), y - .007, LAMP, EMISSIVE)


def _ceiling_channel(mesh, span, y, number):
    # The splayed mouth narrows into a dark metal return. The luminous strip
    # sits on the back of the recess so it disappears at grazing angles.
    mouth = GALLERY_CHANNEL_HALF_WIDTH
    inset = GALLERY_DIFFUSER_INSET
    lip = mouth - inset
    rise = GALLERY_DIFFUSER_RISE
    bevel = ((140, 164, 151), (165, 168, 161), (179, 183, 179))[number]

    sections = []
    for offset, width, height in ((0., mouth, y), (inset, lip, y + .026),
                                  (inset, lip, y + rise)):
        sections.append([span.point(s, height, d) for s, d in
                         ((offset, -width), (offset, width),
                          (span.length - offset, width), (span.length - offset, -width))])
    for lower, upper, tint in ((sections[0], sections[1], bevel),
                               (sections[1], sections[2], (82, 92, 90))):
        for i in range(4):
            j = (i + 1) % 4
            mesh.quad(lower[i], lower[j], upper[j], upper[i], tint, INTERIOR)

    diffuser = GALLERY_DIFFUSER_HALF_WIDTH
    for near, far, tint, material in ((-lip, -diffuser, (113, 121, 112), INTERIOR),
                                       (-diffuser, diffuser, LAMP, EMISSIVE),
                                       (diffuser, lip, (113, 121, 112), INTERIOR)):
        p, q = inset, span.length - inset
        h = y + rise
        mesh.quad(span.point(p, h, near), span.point(p, h, far),
                  span.point(q, h, far), span.point(q, h, near), tint, material)


def _ceiling(mesh, walls, footprint, outline, openings, y, number):
    surface = outline.intersection(footprint).difference(unary_union(openings))
    if number == 2:
        _wall(walls, surface, y, ROOF)
    mouths = []
    for _, start, end in GALLERY_LIGHT_CHANNELS[number]:
        span = _Span(start, end)
        width = GALLERY_CHANNEL_HALF_WIDTH
        mouth = span.rectangle(0., span.length, -width, width)
        if surface.covers(mouth.buffer(.015, join_style='mitre')):
            mouths.append(mouth)
            _ceiling_channel(mesh, span, y, number)
    finish = surface.difference(unary_union(mouths))
    _slab(mesh, finish, y, PLASTER)
    trim_colors = ((135, 169, 151), (141, 159, 183), (203, 201, 189))
    for x in (-135, -119, -103, -87, -71, -30, -14, 2, 18, 34):
        trim = _rounded(x - 4.4, 411.35, x + 4.4, 414.03, 1.15)
        if not finish.covers(trim):
            continue
        _slab(mesh, trim, y - .044, trim_colors[number])
        inset = trim.buffer(-.075)
        _slab(mesh, inset, y - .054, WHITE)
        for s in (-2.8, 0., 2.8):
            _disk(mesh, x + s, y - .18, 412.68, .53)
    for x in (-56.0, -40.3):
        for z in range(386, 454, 8):
            if finish.covers(Point(x, z).buffer(.35)):
                _disk(mesh, x, y - .10, z, .29)
    if number == 2:
        for x in (-74., -65., -57.5):
            for z in (383.8, 393.5, 403.2):
                if surface.covers(Point(x, z).buffer(1.35)):
                    mesh.box(x, y - .83, z, .032, .80, .032, METAL)
                    _disk(mesh, x, y - .9, z, 1.26, WHITE)


def _roof_structure(mesh):
    for lantern in LANTERNS:
        x0, z0, x1, z1 = lantern.bounds
        along_z = z1 - z0 > x1 - x0
        width, length = (x1 - x0, z1 - z0) if along_z else (z1 - z0, x1 - x0)
        span = _Span((x0, z0) if along_z else (x0, z1), (x1, z0) if along_z else (x0, z0))
        for u in (0., width):
            _beam(mesh, span.point(u, ROOF + .02, 0.), span.point(u, ROOF + .02, -length),
                  .25, .31, WHITE)
        stations = math.ceil(length / 4.9)
        for i in range(1, stations):
            d = -i * length / stations
            a, b = span.point(0., ROOF - .14, d), span.point(width, ROOF - .14, d)
            _beam(mesh, a, b, .14, .14, WHITE)
            curb = ROOF + .69
            peak = curb + width * .12
            for u in (0., width):
                _beam(mesh, span.point(u, curb, d), span.point(width * .5, peak, d),
                      .12, .12, WHITE, caps=False)
                _beam(mesh, span.point(u, curb, d), span.point(width * .28 + u * .44, ROOF - .12, d),
                      .069, .069, WHITE, caps=False)
            x, _, z = span.point(width * .5, ROOF, d)
            mesh.box(x, ROOF - .88, z, .037, .81, .037, METAL)
            if i % 2 == 0:
                _disk(mesh, x, ROOF - .95, z, .87, (192, 198, 193))


def _planter(mesh, walls, x, y, z, *, material=0):
    pot = Point(x, z).buffer(.57, quad_segs=4)
    mesh.rings([(x, y + .025, z, .44, .44), (x, y + .69, z, .57, .57)],
               (133, 140, 135), material, n=12)
    mesh.slab(pot, y + .69, (104, 93, 72), material)
    mesh.box(x, y + .68, z, .075, .66, .075, (102, 91, 69), material)
    for i in range(7):
        angle = i * math.tau * .382
        dx, dz = math.cos(angle), math.sin(angle)
        tint = ((83, 119, 87), (126, 151, 89), (67, 106, 77))[i % 3]
        stem = (x, y + 1.0, z)
        tip = (x + dx * .59, y + 1.61 + .09 * (i % 3), z + dz * .59)
        left = (x + dx * .37 - dz * .15, y + 1.45, z + dz * .37 + dx * .15)
        right = (x + dx * .37 + dz * .15, y + 1.40, z + dz * .37 - dx * .15)
        mesh.quad(stem, left, tip, right, tint, material)
    _wall(walls, pot, y, y + .72)


def _furniture(mesh, walls, decks):
    for x, z in ((-55.1, 450.42), (-41.0, 450.42), (-62.8, 424.32), (-33.1, 411.9)):
        _planter(mesh, walls, x, 0., z)
    for x, z, word in ((-59.7, 417.4, 'ИНФО'), (-76.3, 417.4, ''), (1.5, 417.55, '')):
        counter = _rounded(x - 1.42, z - .76, x + 1.42, z + .76, .31)
        mesh.walls(counter, .02, .99, (126, 109, 85), INTERIOR)
        mesh.slab(counter.buffer(.04), 1.02, WHITE, INTERIOR)
        mesh.box(x, 1.02, z - .15, 1.9, .22, .42, (168, 186, 182), INTERIOR)
        sign = _Span((x - 1.1, z + .781), (x + 1.1, z + .781))
        sign.panel(mesh, 0., 2.2, .24, .79, GRAPHITE)
        if word:
            _label(mesh, sign, 1.1, .31, word, 1.85, WHITE, -.014)
        _wall(walls, counter, 0., 1.05)
    for x in (-75.4, -71.6, -66.0, -62.2):
        for z in (382.8, 387.3, 391.8, 396.3, 401.7, 406.2):
            group = box(x - 1.1, z - .77, x + 1.1, z + .77)
            if not decks[2].buffer(-.45).covers(group):
                continue
            y = FLOORS[2]
            mesh.box(x, y, z, .11, .72, .11, METAL, INTERIOR)
            mesh.box(x, y + .72, z, .93, .074, 1.08, WHITE, INTERIOR)
            for side in (-1, 1):
                cx = x + side * .78
                seat = (128, 155, 110) if int(z) % 2 == 0 else (76, 85, 78)
                mesh.box(cx, y + .39, z, .44, .071, .45, seat, INTERIOR)
                mesh.box(cx + side * .20, y + .42, z, .064, .50, .45, seat, INTERIOR)
                mesh.box(cx, y, z, .037, .39, .37, METAL, INTERIOR)
            _wall(walls, box(x - 1.01, z - .54, x + 1.01, z + .54), y, y + .83)
    for x, z, material in ((-69., 380.65, 0), (-59.5, 380.6, 0),
                           (-77.9, 409.0, INTERIOR), (-61.5, 409.0, INTERIOR)):
        if decks[2].buffer(-.6).covers(Point(x, z)):
            _planter(mesh, walls, x, FLOORS[2], z, material=material)
    for x, z in ((-56.2, 428.1), (-36.7, 416.9), (-83.1, 423.65)):
        _planter(mesh, walls, x, FLOORS[1], z)


def build(mesh, footprint):
    """Add the scenery and return deck, ramp and height-bounded wall geometry."""
    drums = plaza_south.drum_portals()
    mouths = tuple(plaza_south.drum_mouths(drums).values())
    outlines = _layouts(footprint, ground_portals=(*drums.values(), plaza_east_portals.floor_connector()))
    openings, ramps = _shafts()
    region = unary_union(outlines)
    decks = [outline.difference(unary_union(holes)) for outline, holes in zip(outlines, openings)]
    if region.geom_type != 'Polygon' or any(deck.geom_type != 'Polygon' for deck in decks):
        raise ValueError('The Pearl Plaza public galleries must be connected on each level')
    walls = plaza_east_portals.walls(footprint)
    north_openings = plaza_north_portals.openings()
    north_floor = plaza_north_portals.floor_cut()
    for i, (deck, outline, y) in enumerate(zip(decks, outlines, FLOORS)):
        ceiling = ROOF - .14 if i == 2 else FLOORS[i + 1] - .32
        finish = deck.difference(north_floor) if i == 0 else deck
        add_floor(mesh, finish, outline, y, i, ramps, PUBLIC_APPROACHES)
        _ceiling(mesh, walls, footprint, outline, LANTERNS if i == 2 else openings[i + 1], ceiling, i)
        _storefronts(mesh, walls, outline, footprint, y, ceiling, i, north_openings, mouths)
        _wall(walls, region.difference(outline), y - .05, ROOF if i == 2 else FLOORS[i + 1])
        gates = []
        for start, end, width, _, upper in ramps:
            if upper == y:
                span = _Span(start, end)
                gates.append(span.rectangle(span.length - .16, span.length + .16,
                                            -.5 * width - .12, .5 * width + .12))
        gates = unary_union(gates)
        for well in deck.interiors:
            rails = LineString(well.coords).difference(gates)
            join_handrail = (i, well.bounds) in (
                (1, WEST_ESCALATOR_WELL), (2, WEST_UPPER_ESCALATOR_WELL))
            for line in (rails,) if rails.geom_type == 'LineString' else rails.geoms:
                _railing(mesh, walls, line, y, handrail=not join_handrail)
            if join_handrail:
                _handrail(mesh, rails, y)
            _rail_edging(mesh, rails, y)
    for ramp in ramps:
        _ramp(mesh, walls, ramp)
    _roof_structure(mesh)
    _furniture(mesh, walls, decks)
    _sign(mesh, _Span((-51.41, 454.45), (-44.77, 454.45)), 3.19, 4.78, '1  ИНФО')
    _sign(mesh, _Span((-52.25, 425.95), (-43.92, 425.95)), 8.43, 9.88, '2  ГАЛЕРЕЯ',
          material=INTERIOR)
    _sign(mesh, _Span((-70.5, 412.75), (-61.1, 412.75)), 13.53, 16.26, '3  ФУДКОРТ')
    return {'decks': [[_rings(deck), y] for deck, y in zip(decks, FLOORS)],
            'ramps': ramps, 'walls': walls, 'region': _rings(region)}
