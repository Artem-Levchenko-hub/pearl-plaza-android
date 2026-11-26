"""Mapped apartment silhouettes across Admiral Tributsa, in east/up/south metres.

The OSM multipolygons flatten several separately tagged 13/19-storey members
to their relation's height.  Restore those upper volumes on the supplied full
footprints, without covering or replacing the existing lower walls.  Balcony
ledges are a sparse interpretation of the existing material-2 balcony columns;
their colours and small fittings are not an architectural survey.
"""
import math

from shapely import affinity
from shapely.geometry import Point


# Member bounds identify components after bake.py polygonizes each relation.
# Values are from sector.osm, not approximate replacement building rectangles.
_MEMBERS = {
    'r6187474': (
        ('307078711', 157.161, 95.891, 13),
        ('307078713', 277.153, 95.478, 19),
    ),
    'r20751903': (
        ('138470238', 289.909, 375.017, 19),
        ('138470233', 378.011, 371.229, 19),
    ),
}


def _polygons(g):
    if g.is_empty:
        return
    if g.geom_type == 'Polygon':
        yield g
    else:
        for child in getattr(g, 'geoms', ()):
            yield from _polygons(child)


def _number(value, default):
    try:
        return float(str(value).split(';')[0].split(' ')[0])
    except (ValueError, TypeError):
        return default


def _member(key, p):
    for member, x, z, levels in _MEMBERS.get(str(key), ()):
        if abs(p.bounds[0] - x) < .15 and abs(p.bounds[1] - z) < .15:
            return member, levels
    return None


def _balcony_columns(p, limit):
    """Choose columns on the actual west/south edges facing the test area.

    The phase matches Mesh.walls/material 2: two 3.25 m balcony bays in each
    seven-bay cycle.  No panels are placed across footprint recesses or corners.
    """
    candidates = []
    s = 0.
    points = list(p.exterior.coords)
    for a, b in zip(points, points[1:]):
        length = math.dist(a, b)
        if length < .001:
            continue
        dx, dz = (b[0] - a[0]) / length, (b[1] - a[1]) / length
        nx, nz = -dz, dx
        cx, cz = (a[0] + b[0]) * .5, (a[1] + b[1]) * .5
        if p.contains(Point(cx + nx * .08, cz + nz * .08)):
            nx, nz = -nx, -nz
        if nx < -.85 or nz > .85:
            # A full pair of bays, with generous clearance at footprint corners.
            for cycle in range(math.floor(s / 22.75) - 1,
                               math.ceil((s + length) / 22.75) + 1):
                left = cycle * 22.75 + .28 - s
                right = left + 5.94
                if left < 1.1 or right > length - 1.1:
                    continue
                mid = (left + right) * .5
                candidates.append((a[0] + dx * mid, a[1] + dz * mid,
                                   dx, dz, nx, nz, 5.94))
        s += length
    # Spread a small fixed number over the perimeter, avoiding a distant dense
    # comb of rails.  Geometry and floor counts, rather than random props, vary.
    if len(candidates) <= limit:
        return candidates
    return [candidates[round(i * (len(candidates) - 1) / (limit - 1))]
            for i in range(limit)]


def _balconies(m, p, levels, limit):
    for x, z, dx, dz, nx, nz, width in _balcony_columns(p, limit):
        def pt(u, y, out):
            return x + dx * u + nx * out, y, z + dz * u + nz * out

        a, b = -width * .5, width * .5
        # Four quads per level: slab, its leading edge, glass guard and top rail.
        # All geometry stays at least 4 cm outside the generated building wall.
        for floor in range(1, levels):
            y = floor * 3.05 + .11
            m.quad(pt(a, y + .13, .04), pt(b, y + .13, .04),
                   pt(b, y + .13, .68), pt(a, y + .13, .68),
                   (201, 202, 190))
            m.quad(pt(a, y, .68), pt(b, y, .68),
                   pt(b, y + .13, .68), pt(a, y + .13, .68),
                   (166, 174, 165))
            m.quad(pt(a + .08, y + .15, .64),
                   pt(b - .08, y + .15, .64),
                   pt(b - .08, y + .99, .64),
                   pt(a + .08, y + .99, .64), (116, 141, 144))
            m.quad(pt(a + .05, y + .99, .61),
                   pt(b - .05, y + .99, .61),
                   pt(b - .05, y + .99, .69),
                   pt(a + .05, y + .99, .69), (205, 208, 195))


def decorate(m, areas, roads, block, shade, plaque):
    """Add at most 2,500 triangles; leave all walking furniture untouched."""
    for t, p, key in areas:
        member = _member(key, p)
        nearest = str(key) == '176817694'
        if member is None and not nearest:
            continue
        if member is not None:
            member_id, levels = member
            # Exactly the same default and conversion as the base scene bake.
            base = _number(t.get('height'),
                           _number(t.get('building:levels'), 8) * 3.05 + .6)
            top = levels * 3.05 + .6
            if top > base + .34:
                color = ((215, 211, 193) if str(key) == 'r6187474'
                         else (210, 194, 174))
                # The original .33 m coping becomes a horizontal facade belt;
                # the extension meets its top, so no coplanar walls are added.
                m.walls(p, base + .33, top, color, 13)
                m.slab(p, top, (149, 155, 151))
                m.walls(p, top, top + .33, (210, 212, 203))
                for inset in _polygons(p.buffer(-.55, join_style=2)):
                    m.walls(inset, top + .32, top + .88, (154, 162, 154))
                shade(affinity.translate(p, xoff=top * .31,
                                         yoff=-top * .32), 54)
            # The two nearest nineteen-storey wings are visible due east from
            # the test's public edge.  The farther 13/19-storey pair only needs
            # its genuine stepped roofline, not more tiny facade geometry.
            if member_id in ('138470238', '138470233'):
                _balconies(m, p, levels, 2)
        else:
            # OSM 176817694: the 21-storey double-U Konovalova 2-4 footprint.
            # Its existing full-height walls and roof remain the primary mass.
            _balconies(m, p, 21, 8)
    return []
