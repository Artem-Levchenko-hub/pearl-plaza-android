"""F1 pedestrian revolving entrance at the southeast return of Pearl Plaza.

The visitor plan and the mapped entrance (OSM 2525414446) identify this door.
The outside approach follows ways 881598517 and 245346022. Dimensions of
the curved frame, the lintel and the short floor join are visual estimates.
"""
import math

from shapely.geometry import LineString, Point, Polygon, box
from shapely.geometry.polygon import orient
from shapely.ops import linemerge


S_EAST = {
    'id': 'S_EAST',
    'level': 1,
    'osm_node': '2525414446',
    'osm_paths': ('881598517', '245346022'),
    'axis': ((38.991, 471.563), (37.237, 465.304), (34.808, 459.818)),
    'clear_width': 1.90,
    'facade_width': 2.80,
    'head': 2.58,
}
THRESHOLD, INSIDE = S_EAST['axis'][1:]
INNER_RADIUS = 1.105
OUTER_RADIUS = 1.18
DRUM_OFFSET = -.46
FLOOR_JOIN_DEPTH = 1.35
FLOOR_EDGE = .08
SILL = .018
DRUM_TOP = 2.78
LINTEL_TOP = 4.60


def _unit(start, end):
    x, z = end[0] - start[0], end[1] - start[1]
    length = math.hypot(x, z)
    return x / length, z / length


def _offset(origin, normal, forward, sideways=0.):
    x, z = normal
    return (origin[0] + forward*x + sideways*z,
            origin[1] + forward*z - sideways*x)


def floor_connector():
    """A short F1 gallery extension through the existing building shell."""
    x, z = THRESHOLD
    half = S_EAST['facade_width']*.5
    # Meet the existing pair of raised steps along their inner edge.
    return box(x-half, z-FLOOR_JOIN_DEPTH, x+half, z+FLOOR_EDGE)


def _opening_lines(path):
    opening = path.intersection(floor_connector())
    return [part for part in getattr(opening, 'geoms', (opening,))
            if part.geom_type == 'LineString' and part.length > .01]


def facade_span(path):
    """Stations of the cut in the existing south facade path."""
    stations = [path.project(Point(point)) for part in _opening_lines(path)
                for point in (part.coords[0], part.coords[-1])]
    return (min(stations), max(stations)) if stations else None


def gallery_edge(a, b, collision):
    """Open the floor's outer edge and fit its side walls to the solid shell."""
    x, z = THRESHOLD
    half = S_EAST['facade_width']*.5
    cap = z + FLOOR_EDGE
    a_on_cap = abs(a[1] - cap) < .009
    b_on_cap = abs(b[1] - cap) < .009
    if a_on_cap and b_on_cap and all(abs(p[0] - x) < half + .009 for p in (a, b)):
        return None
    if (not (a_on_cap or b_on_cap) or abs(a[0] - b[0]) >= .009
            or abs(abs(a[0] - x) - half) >= .009):
        return a, b
    side = LineString((a, b)).intersection(collision)
    if side.geom_type != 'LineString' or side.is_empty:
        return None
    first, last = side.coords[0], side.coords[-1]
    return (first, last) if math.dist(a, first) < math.dist(a, last) else (last, first)


def _drum_sides():
    outward = _unit(INSIDE, THRESHOLD)
    left = math.asin(S_EAST['clear_width']*.5 / INNER_RADIUS)
    angles = [left + (math.pi - 2*left)*j/6 for j in range(7)]
    for sign in (-1., 1.):
        rings = [[_offset(THRESHOLD, outward, DRUM_OFFSET + r*math.cos(t),
                          sign*r*math.sin(t)) for t in angles]
                 for r in (OUTER_RADIUS, INNER_RADIUS)]
        yield orient(Polygon(rings[0] + rings[1][::-1]), sign=-1.)


def _wall(poly, low, high):
    rings = [[list(p) for p in ring.coords] for ring in (poly.exterior, *poly.interiors)]
    return [rings, low, high]


def walls(footprint):
    """Register both drum sides and the glass transom above the opening."""
    walls = [_wall(side, SILL, DRUM_TOP) for side in _drum_sides()]
    lines = _opening_lines(footprint.exterior)
    if lines:
        # Cover the glazing and its 7 cm mullion offset, within the shell cut.
        transom = linemerge(lines).buffer(.075, cap_style='flat', join_style='mitre')
        transom = transom.intersection(floor_connector())
        walls.extend(_wall(part, S_EAST['head'], LINTEL_TOP)
                     for part in getattr(transom, 'geoms', (transom,))
                     if part.geom_type == 'Polygon' and part.area > .0001)
    return walls


def build(mesh):
    """Draw the two open sides of the drum. Reuse the exterior stone steps."""
    metal = (170, 179, 174)
    for side in _drum_sides():
        mesh.walls(side, SILL, .20, (79, 92, 90))
        mesh.walls(side, S_EAST['head'], DRUM_TOP, metal)
        mesh.slab(side, DRUM_TOP, metal)
        coords = list(side.exterior.coords)
        for a, b in zip(coords, coords[1:]):
            normal = math.atan2(b[0] - a[0], a[1] - b[1])
            mesh.quad((a[0], .20, a[1]), (b[0], .20, b[1]),
                      (b[0], S_EAST['head'], b[1]), (a[0], S_EAST['head'], a[1]),
                      (106, 124, 127), 27, ((normal, 0.),)*4)
