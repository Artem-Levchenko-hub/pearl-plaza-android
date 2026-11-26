"""Street exterior of school No. 547, Admirala Konovalova 6k2.

Parcel way 172136324 contains the footprint relation 4100384 (key r4100384).
Its two outer ways 307078731 + 995914616 and inner way 307078729 form one
88.65 x 108.06 m footprint with an open courtyard (world-axis extents).

The street photograph on p. 38 of the 2013–2014 Northwestern Federal District
construction catalogue (publisher АВОК Северо-Запад) shows grey stone, muted
beige walls, dark red facing and alternating wide and narrow glazing.
The printed page gives no individual photographer credit. Reference only.
https://minstroy.gov-murman.ru/files/Katalog_SZFO_2013-2014.pdf#page=38
The developer's 2 September 2014 opening report confirms three storeys. OSM
tags four levels. The parapet height (12.55 m), raised bay (14.1 m), bay
spacing and finishes are estimates based on visible proportions.
https://bpearl.net/press-centr/novosti/baltiyskaya-zhemchuzhina-pozdravila-uchenikov-novoy-shkoly-547-s-1-sentyabrya/

Isolated address bake: 2,540 triangles / 7,620 emitted vertices, replacing
116 triangles. No duplicate or degenerate triangles. The collision footprint
matched the original, and all geometry tested inside the parcel. Fixed-camera
GLES renders at pedestrian height were compared before and after the palette
change. The beige wall and the dark red facing read separately, with three
rows of glazing and the raised bay visible. Daylight and camera perspective
differ from the catalogue photograph.

Integration (existing outer_district._buildings; no central bake branch):
  * Add build_facade(m, p, key, tags, base, eave) to the upper/full facade
    dispatcher. It owns walls, roof and, for a raised shell, the soffit.
  * In volume() before the generic lower _building_mesh call, use:
        if not block_e_school547.build_facade(
                m, lower, key, t, base, clearance, whole=piece):
            _building_mesh(m, lower, key, t, base, clearance, doors, None)
    The keyword whole distinguishes the clipped base; it never gets a roof.
    Leave the existing passage subtraction and collision call in place.
The base starts at the game's ground plane. No surveyed ground levels were
available. All detail stays inside the shell; no terrain or atlas changes.
"""
import math

from shapely.geometry import Point, box
from shapely.geometry.polygon import orient


OSM_ID = 'r4100384'
PARCEL_ID = '172136324'
PARAPET = 12.55
TOWER_TOP = 14.10
SAND = (187, 177, 169)
STONE = (130, 132, 126)
RUSSET = (139, 88, 81)
CAP = (170, 173, 165)
ROOF = (130, 138, 136)
GLASS = (255, 255, 255)
BAY = 7.8


def _faces(mesh, a, b, lo, hi, footprint, facade):
    """Tile one wall face. Each pane replaces the masonry in its own opening."""
    length = math.dist(a, b)
    if length < .006:
        return
    ux, uz = (b[0] - a[0]) / length, (b[1] - a[1]) / length
    # Project onto the dominant coordinate. This keeps window UVs and pier
    # positions continuous where the passage splits an OSM edge at its foot.
    axis = 0 if abs(ux) > abs(uz) else 1
    direction = (ux, uz)[axis]
    x0, z0, x1, z1 = footprint.bounds
    start = (x0, z0)[axis]
    u0, u1 = a[axis] - start, b[axis] - start
    umin, umax = sorted((u0, u1))
    west = axis == 1 and abs((a[0] + b[0]) * .5 - x0) < .25
    tower_center = (z1 - z0) * .38
    tower_edges = (tower_center - 2.8, tower_center + 2.8)
    north_face = axis == 0 and abs((a[1] + b[1]) * .5 - z0) < .25
    portal_left = math.floor((x1 - x0) * .43 / BAY) * BAY + .83
    portal_edges = (portal_left, portal_left + 4.02)

    def quad(left, right, bottom, top, color, mat=0, pane=None):
        left, right = max(umin, left), min(umax, right)
        y0, y1 = max(lo, bottom), min(hi, top)
        if right - left < 1e-6 or y1 <= y0 + 1e-6:
            return
        u, v = (left, right) if direction > 0 else (right, left)
        def pos(s, y):
            d = (s - u0) / direction
            return (a[0] + ux * d, y, a[1] + uz * d)
        xy = ((u, y0), (v, y0), (v, y1), (u, y1))
        if pane is None:
            uv = xy
        else:
            origin, width, sample = pane
            uv = [(sample + .005 + .99 * (s - origin) / width,
                   (y - bottom) / (top - bottom)) for s, y in xy]
        mesh.quad(*(pos(s, y) for s, y in xy), color, mat, uv)

    if not facade:
        quad(umin, umax, lo, hi, STONE, 16)
        return

    # Treat the little projecting shaft as one vertical strip at each height.
    # All surrounding surfaces share its edges; nothing floats over the facade.
    breaks = [umin, umax]
    if west:
        breaks.extend(s for s in tower_edges if umin < s < umax)
    if north_face:
        breaks.extend(s for s in portal_edges if umin < s < umax)
    breaks.sort()
    for left, right in zip(breaks, breaks[1:]):
        mid = (left + right) / 2
        is_shaft = west and tower_edges[0] < mid < tower_edges[1]
        is_portal = north_face and portal_edges[0] < mid < portal_edges[1]
        field = RUSSET if is_shaft else SAND
        if is_portal:
            # A nonfunctional framed motif takes one bay in the game's shell.
            quad(left, right, 0, .12, STONE, 16)
            quad(left, right, .12, 3.13, GLASS, 39, (portal_left, 4.02, 8))
            quad(left, right, 3.13, 3.67, RUSSET)
        else:
            quad(left, right, 0, .55, STONE, 16)
            quad(left, right, .55, 1.53, RUSSET, 28)
        quad(left, right, 3.67, 5.02, field)
        quad(left, right, 7.31, 8.95, field)
        quad(left, right, 11.24, PARAPET - .12, field)
        quad(left, right, PARAPET - .12, PARAPET, CAP)
        for row, (bottom, top) in enumerate(((1.53, 3.67), (5.02, 7.31), (8.95, 11.24))):
            if bottom >= hi or top <= lo or (is_portal and row == 0):
                continue
            intervals = []
            if is_shaft:
                intervals.append((tower_center - .78, tower_center + .78, 2))
            else:
                for bay in range(math.floor(left / BAY), math.ceil(right / BAY)):
                    x = bay * BAY
                    broad = (x + .83, x + 4.85, 2 + (bay % 2))
                    narrow = (x + 5.70, x + 6.87, 2)
                    intervals.extend((broad, narrow))
            cursor = left
            for opening, end, sample in intervals:
                l, r = max(opening, left), min(end, right)
                if r <= l:
                    continue
                quad(cursor, l, bottom, top, field)
                quad(l, r, bottom, top, GLASS, 39, (opening, end - opening, sample))
                cursor = r
            quad(cursor, right, bottom, top, field)


def build_facade(m, p, key, tags, base, eave, *, whole=None):
    """Return True when this range of the school shell has been emitted."""
    if key != OSM_ID or p.is_empty or p.geom_type != 'Polygon':
        return False
    footprint = p if whole is None else whole
    top = PARAPET if whole is None else min(eave, PARAPET)
    # For clockwise outer rings, (a,b,b_top) faces out in east/up/south.
    poly = orient(p, sign=-1)
    for ring in (poly.exterior, *poly.interiors):
        edges = list(ring.coords)
        for a, b in zip(edges, edges[1:]):
            # The generator supplies the uncut building for the base. Walls
            # created by its subtraction are plain stone reveals.
            boundary = (whole is None or footprint.boundary.distance(
                Point((a[0] + b[0]) * .5, (a[1] + b[1]) * .5)) < .005)
            _faces(m, a, b, base, top, footprint, boundary)
    if whole is not None:
        return True
    if base > .01:
        # The lower segment has no cap. This continuous underside is exposed
        # only in the generator's clearance and preserves the courtyard hole.
        m.slab(poly, base, (128, 121, 109))
    x0, z0, _, z1 = poly.bounds
    z = z0 + (z1 - z0) * .38
    tower = poly.intersection(box(x0 - .05, z - 2.8, x0 + 4.1, z + 2.8))
    roof = poly.difference(tower)
    m.slab(roof, PARAPET, ROOF)
    m.walls(orient(tower, sign=-1), PARAPET, TOWER_TOP - .12, RUSSET)
    m.walls(orient(tower, sign=-1), TOWER_TOP - .12, TOWER_TOP, CAP)
    m.slab(tower, TOWER_TOP, ROOF)
    return True

