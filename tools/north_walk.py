"""Exterior detail for the canal-facing north approach of Pearl Plaza.

OSM way 168301122 supplies the facade, including its 6.9 m central recess.
Entrance and furniture positions below are OSM nodes, not a second footprint.
The closed glazing is an opaque reflection treatment for the GLES2 city pass;
no shop interior is modelled.  Only existing material IDs are used.
"""
import math

from shapely.geometry import LineString, Point, box
from shapely.ops import unary_union


def _polygons(geometry):
    if geometry.is_empty:
        return []
    if geometry.geom_type == 'Polygon':
        return [geometry]
    return [p for child in getattr(geometry, 'geoms', ())
            for p in _polygons(child)]


def replaces_wall(a, b):
    """True for the north wall edges owned by this module's complete skin."""
    dx, dz = b[0] - a[0], b[1] - a[1]
    return (-150.1 < (a[0] + b[0]) * .5 < 54.3
            and max(a[1], b[1]) < 379.05
            and abs(dx) > abs(dz) * .85 and math.hypot(dx, dz) > .25)


def decorate(m, areas, roads, block, shade, plaque):
    """Add a north facade and mapped approach details; return floor supports.

    Kept below 3,000 triangles on sector.osm.  Low thresholds have matching
    support rectangles; freestanding fixtures have matching collision shapes.
    The terrain baker supplies the three mapped flights below this entrance.
    """
    mall = next((p for _, p, key in areas if str(key) == '168301122'), None)
    if mall is None:
        return []
    supports = []
    metal = (155, 161, 156)
    dark = (52, 65, 65)
    bronze = (187, 158, 106)
    pale = (219, 218, 204)

    # Follow the real north wall, including the two splayed atrium returns.
    # Offsets are outward from each segment, avoiding coplanar z-fighting.
    phase = 0.
    ring = list(mall.exterior.coords)
    for a, b in zip(ring, ring[1:]):
        dx, dz = b[0] - a[0], b[1] - a[1]
        length = math.hypot(dx, dz)
        midx = (a[0] + b[0]) * .5
        if not replaces_wall(a, b):
            continue
        nx, nz = dz / length, -dx / length
        if nz > 0:
            nx, nz = -nx, -nz

        def pt(t, y, offset=.06):
            return (a[0] + dx * t + nx * offset, y,
                    a[1] + dz * t + nz * offset)

        def face(lo, hi, y0, y1, color, material=0, offset=.06):
            m.quad(pt(lo, y0, offset), pt(hi, y0, offset),
                   pt(hi, y1, offset), pt(lo, y1, offset), color, material,
                   [(phase + length * lo, y0), (phase + length * hi, y0),
                    (phase + length * hi, y1), (phase + length * lo, y1)])

        atrium = -56.4 < midx < -39.5
        splay = -74.1 < midx < -21.3 and not atrium
        face(0, 1, .035, .22, (82, 85, 79), offset=.09)
        if atrium:
            previous = .22
            for y in (3.24, 6.52, 9.78, 13.03):
                face(0, 1, previous, y, (103, 133, 137), 4)
                face(0, 1, y, y + .075, metal)
                previous = y + .075
            face(0, 1, previous, 16.31, (103, 133, 137), 4)
        elif splay:
            # The bevel makes the entrance visibly recede from both wings.
            face(0, 1, .22, 3.28, (82, 111, 118), 4, .075)
            face(0, 1, 3.28, 16.31, bronze, 12)
        else:
            face(0, 1, .22, 3.17, (100, 129, 133), 4)
            face(0, 1, 3.17, 3.31, (178, 182, 173), offset=.105)
            # Complete white cassette skin, split at the horizontal reveals.
            previous = 3.31
            for y in (8.24, 12.31):
                face(0, 1, previous, y, (242, 243, 239), 3)
                face(0, 1, y, y + .065, (168, 175, 169))
                previous = y + .065
            face(0, 1, previous, 16.31, (242, 243, 239), 3)
        face(0, 1, 16.31, 16.54, bronze, offset=.085)
        phase += length

    def threshold(x, z, width, depth):
        # Two very shallow outside steps, supported by the existing floor API.
        for w, d, h in ((width + .5, depth + .45, .03),
                        (width, depth, .065)):
            cz = z - d * .5
            m.box(x, 0, cz, w, h, d, (188, 187, 174))
            supports.append([x - w * .5, z - d, x + w * .5, z, h])
        m.box(x, .066, z - depth + .08, width, .007, .11,
              (211, 208, 188))

    def doors(x, z, width, height, count):
        # Closed doors: deep dark panes, pale sky reflections and real frames.
        # A dark backplate gives the glass depth without modelling an interior.
        m.box(x, .09, z, width, height, .055, dark)
        span = width / count
        for j in range(count):
            cx = x - width * .5 + (j + .5) * span
            left, right = cx - span * .5 + .065, cx + span * .5 - .065
            front = z - .038
            m.quad((left, .18, front), (right, .18, front),
                   (right, height - .04, front), (left, height - .04, front),
                   (99, 119, 123), 4,
                   [(left,.18),(right,.18),(right,height-.04),(left,height-.04)])
            m.box(cx - span * .5 + .033, .13, front - .015,
                  .055, height - .08, .065, metal)
            m.box(cx, height * .73, front - .017, span - .06,
                  .045, .065, metal)
            if j % 2 == 0:
                m.box(right - .10, .91, front - .09, .035, .53, .055,
                      (193, 195, 181))
        m.box(x + width * .5 - .03, .13, z - .053,
              .055, height - .08, .065, metal)

    # Nodes 2502554983 and 8198894263 are the actual two north entrances.
    for x, z, width, canopy in ((-48.094, 378.805, 14.9, 17.9),
                                (-130.541, 372.210, 3.65, 5.2)):
        threshold(x, z - .12, width + .38, 1.35)
        doors(x, z - .14, width, 2.76, 8 if width > 10 else 2)
        m.box(x, 3.12, z - 1.31, canopy, .17, 2.75, (151, 157, 149))
        m.box(x, 3.29, z - 1.31, canopy + .08, .045, 2.81, pale)
        m.box(x, 3.01, z - 2.63, canopy - .18, .065, .065, bronze)
        for px in (x - canopy * .5 + .24, x + canopy * .5 - .24):
            m.rings([(px, .02, z - 2.39, .085, .085),
                     (px, 3.13, z - 2.39, .068, .068)], metal, n=6)
            block(Point(px, z - 2.39).buffer(.095, quad_segs=3))
            shade(Point(px + .26, z - 2.65).buffer(.23), 52)
        # Recessed soffit, drip edge, downlights and a door control plate.
        m.box(x, 3.055, z - 1.36, canopy - .17, .05, 2.39, (75, 78, 73))
        for dx in range(1, int(canopy), 2):
            px=x-canopy*.5+dx
            m.box(px, 3.035, z-1.86, .19, .023, .16, (222, 211, 174))
            m.box(px, 3.038, z-1.22, .036, .015, 1.92, (101, 103, 95))
        m.box(x + width*.5-.14, 1.03, z-.29, .16, .22, .045, (129, 131, 122))
        # Negative width turns the atlas label toward a viewer to the north.
        plaque(x, 2.77, z - .216, -min(2.05, width * .56), .31, 3)
        shade(box(x - canopy * .5, z - 2.82,
                  x + canopy * .5 + .7, z - .05), 91)

    # Pavement courses and drain channels give scale without separate tiles.
    apron = box(-150, 362.85, 54.2, 378.9).difference(mall.buffer(.025))
    grass = [p for t, p, _ in areas if t.get('landuse') == 'grass']
    vehicles = [p for foot, _, _, p, _ in roads if not foot]
    exclusions = grass + vehicles
    if exclusions:
        apron = apron.difference(unary_union(exclusions))
    for z in (364.9, 369.7):
        for p in _polygons(box(-150, z, 54.2, z + .16).intersection(apron)):
            m.slab(p, .018, (148, 147, 136))
    for x in range(-148, 54, 6):
        for p in _polygons(box(x, 359.8, x + .025, 378.9).intersection(apron)):
            m.slab(p, .015, (141, 144, 133))
    for z in (372.7, 376.95):
        drain = box(-57.4, z, -38.8, z + .17).intersection(apron)
        for p in _polygons(drain):
            m.slab(p, .024, (72, 80, 77))
        for j in range(24):
            xx = -57.1 + j * .76
            for p in _polygons(box(xx, z, xx + .04, z + .17).intersection(drain)):
                m.slab(p, .028, (142, 149, 139))

    # The terrain mesh follows the two 17-riser flights and the 15-riser
    # central descent. The retaining wall separates the apron from the landing.
    wall=box(-72.3,362.65,-25.9,362.84)
    m.slab(wall,.11,(197,192,175))
    supports.append([*wall.bounds,.11])
    shade(wall.buffer(.22),58)

    def rail_run(x0, x1, z):
        # Handrails belong only on the two mapped side stairs (17 steps each).
        for j in range(5):
            x = x0 + (x1 - x0) * j / 4
            m.box(x, .02, z, .055, .86, .055, metal)
        width = .055
        left, right = x0 - .035, x1 + .035
        m.box((left + right) * .5, .88, z, right - left, width, width, metal)
        # A finite beam is not a curb: keep the STEP_UP allowance from letting
        # a descending shoe enter its side, while a clear jump stays possible.
        block(box(left, z - width / 2, right, z + width / 2), .88 + width, step=False)

    for x0, x1, z in ((-81.915, -72.418, 361.235),
                      (-25.747, -16.647, 361.381)):
        rail_run(x0, x1, z - 1.03)
        rail_run(x0, x1, z + 1.03)

    def cycle_loop(x, z):
        # Capacity 15 at node 3166441135 is eight two-sided wall loops.
        for px in (x - .32, x + .32):
            m.box(px, .02, z, .055, .71, .055, metal)
        m.box(x, .70, z, .695, .065, .055, metal)
        shade(box(x - .36, z - .055, x + .47, z + .14), 50)
        block(box(x - .355, z - .055, x + .355, z + .055),.765)

    for j in range(8):
        cycle_loop(-16.412 + (j - 3.5) * .76, 358.272)
    for j in range(3):
        cycle_loop(2.262 + (j - 1) * .78, 354.250)

    # Existing bake.py builds the three OSM benches here.  Add only their gray
    # weathered seat tops and contact pads rather than duplicating furniture.
    for x, z in ((-6.042, 357.994), (-1.237, 357.994), (15.135, 358.139)):
        for dz in (-.20, 0, .20):
            m.box(x, .531, z + dz, 1.85, .018, .15, (146, 149, 135))
        shade(box(x - 1.02, z - .35, x + 1.18, z + .45), 56)

    # Both kiosks are in the supplied OSM, with no invented terrace seating.
    # Coffee SOS is tagged outdoor_seating=no: keep the apron clear.
    for t, p, _ in areas:
        if t.get('name') not in ('Coffee SOS', 'Forest Camp') or not t.get('building'):
            continue
        left, _, right, front = p.bounds
        x = (left + right) * .5
        if not (-150 < x < 55 and 340 < front < 360):
            continue
        w = right - left
        m.box(x, 2.40, front + .36, w + .14, .12, .90, (61, 70, 64))
        m.box(x, 2.52, front + .36, w + .18, .035, .94, (160, 164, 151))
        # An external service window and a plain door, with no new shop labels.
        m.box(x + w * .18, .85, front + .043, w * .48, 1.25, .06, dark)
        m.box(x + w * .18, 1.04, front + .079, w * .44, .82, .018,
              (105, 135, 137))
        m.box(x - w * .32, .10, front + .038, min(1.1, w * .22),
              2.20, .065, (83, 106, 105))
        m.box(x - w * .32 + .30, .96, front + .11, .035, .40, .045, metal)
        shade(box(left - .08, front + .04, right + .4, front + .95), 46)

    return supports
