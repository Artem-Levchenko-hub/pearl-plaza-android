"""Small exterior details for the east service edge and Admiral Tributsa.

All positions use bake.py's east/up/south coordinates.  Placement anchors come
from sector.osm; the small utility fittings are simplified, unsurveyed details.
No new textures, draw materials, random props, or interior geometry are used.
"""
import math

from shapely.geometry import LineString, Point, Polygon, box


def plaza_east_path(footprint):
    """Mapped service elevation between the north and south returns."""
    points = {p for p in footprint.exterior.coords
              if p[0] >= 54. and 374.90 <= p[1] <= 446.}
    return LineString(sorted(points, key=lambda p: p[1])) if len(points) >= 2 else None


def plaza_east_edge(path, a, b):
    if path is None:
        return False
    mid = ((a[0] + b[0])*.5, (a[1] + b[1])*.5)
    return all(path.distance(Point(p)) < .0001 for p in (a, mid, b))


def plaza_wall(mesh, path, a, b, top_a, top_b):
    """Continuous cassette joints on both existing wall generators."""
    start, end = path.project(Point(a)), path.project(Point(b))
    origin = 1.25 * math.floor(min(start, end) / 1.25)

    def point(t, y):
        return (a[0] + (b[0]-a[0])*t, y, a[1] + (b[1]-a[1])*t)

    def panel(lo, hi_a, hi_b, color, material=0, left=0., right=1.):
        u = start + (end-start)*left - origin
        v = start + (end-start)*right - origin
        mesh.quad(point(left, lo), point(right, lo), point(right, hi_b),
                  point(left, hi_a), color, material,
                  ((u, lo), (v, lo), (v, hi_b), (u, hi_a)))

    # Closed service bays read as two dark bands between the mapped retaining
    # edges. The divider and loading-door heights are photo estimates.
    bays = ((413.47, 429.13), (430.06, 445.74))
    dz = b[1] - a[1]
    cuts = [0., 1.]
    if abs(dz) > .001:
        for edge in (edge for bay in bays for edge in bay):
            t = (edge-a[1])/dz
            if .00001 < t < .99999:
                cuts.append(t)
    cuts.sort()
    for left, right in zip(cuts, cuts[1:]):
        z = a[1] + dz*(left+right)*.5
        service = any(lo < z < hi for lo, hi in bays)
        if service:
            panel(.02, .20, .20, (70, 76, 73), left=left, right=right)
            panel(.20, 3.12, 3.12, (54, 62, 61), 28, left, right)
            panel(3.12, 3.68, 3.68, (116, 122, 118), left=left, right=right)
        else:
            panel(.02, .46, .46, (153, 157, 151), left=left, right=right)
            panel(.46, 3.68, 3.68, (214, 216, 211), 28, left, right)
    panel(3.68, 3.82, 3.82, (128, 135, 133))
    # Carry the three shadow bands of the curved wing across the straight
    # cassettes. Heights are in the existing south-facade atlas projection
    # at the join (z=445.79). Use the same UV grid through the bands.
    cassette = (234, 235, 230)
    shadow = (117, 126, 132)
    bottom = 3.82
    for low, high in ((6.9, 7.8), (10.2, 11.1), (14.1, 15.1)):
        panel(bottom, low, low, cassette, 28)
        panel(low, high, high, shadow, 28)
        bottom = high
    panel(bottom, top_a, top_b, cassette, 28)


def _tributsa_10_approach(m, areas, block):
    """Paved return beside the west block's north driveway."""
    house = next((p for _, p, key in areas
                  if key == 'r6187474' and p.bounds[0] < 180.), None)
    if house is None:
        return

    def polygons(geometry):
        if geometry.geom_type == 'Polygon':
            if not geometry.is_empty:
                yield geometry
        else:
            for part in getattr(geometry, 'geoms', ()):
                yield from polygons(part)

    def exposed_sides(polygon, lo, hi, color, covered, material=0):
        for ring in (polygon.exterior, *polygon.interiors):
            coords = list(ring.coords)
            start = 0.
            for a, b in zip(coords, coords[1:]):
                end = start + math.dist(a, b)
                if not covered.covers(LineString((a, b))):
                    m.quad((a[0], lo, a[1]), (b[0], lo, b[1]),
                           (b[0], hi, b[1]), (a[0], hi, a[1]), color, material,
                           ((start, lo), (end, lo), (end, hi), (start, hi)))
                start = end

    # Way 307078711 fixes the building corner. The radius and paving width
    # are estimated from the street view at 30.147704 E, 59.852207 N.
    x, z = min(house.exterior.coords, key=lambda p: p[0])
    curb_x, curb_z, radius = 152.735, 90.77, 3.05
    bend = [(curb_x + radius*(1.-math.cos(t)),
             curb_z + radius*(1.-math.sin(t)))
            for t in (math.pi*i/12 for i in range(7))]
    edge = LineString([(152.76, 107.6), *bend, (185., 90.70)])
    walk = edge.buffer(1.66, single_sided=True, join_style='mitre')
    landing = box(x+4.35, z-4., x+5.85, z+.04).difference(house)
    pavement = walk.union(landing)
    kerb = edge.buffer(.16, single_sided=True, join_style='mitre').intersection(walk)
    wall_contact = house.exterior.buffer(.0001, quad_segs=1)
    top = .082
    for part in polygons(pavement):
        exposed_sides(part, 0., top, (117, 116, 109), wall_contact)
    for surface, color in ((walk.difference(kerb), (154, 149, 139)),
                           (landing.difference(walk), (144, 141, 133))):
        for part in polygons(surface):
            m.slab(part, top, color, 38, lambda x,z: (0., 0.))
    for part in polygons(kerb):
        m.slab(part, top, (155, 154, 146), 28,
               lambda x,z: (edge.project(Point(x,z)), .525))
    block(pavement, top)

    # The asphalt at the curved mouth is wider than the mapped service
    # corridors 647848202 and 530097461. Fill only their missing shoulder.
    street = LineString([(150.621, -81.296), (150.559, 81.084), (150.823, 220.804)])
    driveway = LineString([(145.016, 80.895), (150.559, 81.084), (157.111, 81.04),
                           (162.889, 88.615), (243.993, 88.359)])
    mouth = Polygon([*bend, (185., 90.70), (185., 88.546), (162.889, 88.615),
                     (157.111, 81.04), (150.559, 81.084), (150.583, 93.82)])
    road_edges = [line.buffer(2.15, quad_segs=2, join_style='mitre', mitre_limit=2.)
                  for line in (street, driveway)]
    mapped = road_edges[0].union(road_edges[1])
    shoulder = mouth.difference(mapped).difference(pavement)
    kerb_contact = pavement.boundary.buffer(.0001, quad_segs=1)
    for part in polygons(shoulder):
        if part.area > .01:
            exposed_sides(part, 0., .018, (105, 105, 100), kerb_contact)
            m.slab(part, .018, (109, 110, 105), 38, lambda x,z: (3., 0.))
            block(part, .018)

    # Low stone facing follows the actual two walls and stops at the landing.
    corner = house.exterior.intersection(box(x-.1, z-.1, x+13., z+8.))
    stone = corner.buffer(.032, cap_style='flat', join_style='mitre')
    stone = stone.difference(house).difference(pavement)
    for part in polygons(stone):
        if part.area > .0001:
            exposed_sides(part, .006, .186, (91, 94, 91), wall_contact, 16)
            m.slab(part, .186, (110, 109, 102))


def decorate(m, areas, roads, block, shade, plaque):
    _tributsa_10_approach(m, areas, block)

    concrete = (188, 190, 181)
    cap = (211, 210, 196)
    steel = (104, 113, 110)
    dark = (48, 59, 59)

    def curb(points, width=.19, height=.12, retaining=False):
        edge = LineString(points)
        p = edge.buffer(width / 2, cap_style=2, join_style=2)
        m.walls(p, .007, height, concrete)
        if len(points) == 2 and not retaining:
            m.slab(p, height, cap, 28, lambda x,z: (edge.project(Point(x,z)), .525))
            shade(p.buffer(.055, quad_segs=2), 29)
        else:
            m.slab(p, height, cap)
        block(p,height)
        return p

    def panel_x(x, y, z, height, width, color):
        # Vertical panel with its width along the north/south axis.
        m.quad((x, y, z - width / 2), (x, y, z + width / 2),
               (x, y + height, z + width / 2),
               (x, y + height, z - width / 2), color)

    def beam(a, b, width, depth, color):
        # Rectangular beam in the east/up plane, used by the raised gate arm.
        dx, dy = b[0] - a[0], b[1] - a[1]
        length = max(.001, math.hypot(dx, dy))
        nx, ny = -dy / length * width / 2, dx / length * width / 2
        p = [(a[0] - nx, a[1] - ny, a[2] - depth / 2),
             (b[0] - nx, b[1] - ny, b[2] - depth / 2),
             (b[0] + nx, b[1] + ny, b[2] - depth / 2),
             (a[0] + nx, a[1] + ny, a[2] - depth / 2)]
        q = [(x, y, z + depth) for x, y, z in p]
        m.quad(*p, color)
        m.quad(*reversed(q), color)
        for i in range(4):
            j = (i + 1) % 4
            m.quad(p[i], p[j], q[j], q[i], color)

    # The permit service drive (way 365511187) sits between the mall's
    # utility frontage and the public sidewalk. Leave its accesses open.
    for start, end in ((376.0, 394.0), (421.0, 443.0), (450.0, 470.0)):
        curb([(76.65, start), (76.65, end)], .18, .10)
    for start, end in ((376.0, 393.7), (413.3, 470.0)):
        curb([(81.55, start), (81.55, end)], .18, .10)

    # Actual mapped concrete retaining edges. They define the service pockets
    # but stop before the paving-stone pedestrian connection at z=475.
    wall_paths = [
        [(54.29, 413.44), (59.30, 413.46), (59.29, 416.32),
         (75.76, 416.38), (75.74, 420.21)],  # way 1002826046
        [(54.28, 445.78), (55.85, 446.58), (57.78, 447.36),
         (62.61, 447.36), (62.55, 464.97), (72.09, 464.97)],  # 1002826040
    ]
    for points in wall_paths:
        wall = curb(points, .22, .46, True)
        shade(wall.buffer(.09), 44)
        # Darker toe keeps the wall readable against the pale apron.
        toe = LineString(points).buffer(.125, cap_style=2, join_style=2)
        m.walls(toe, .008, .09, (135, 143, 136))

    # Power substation, way 236510898. Its east face is slightly oblique.
    # All fittings sit outside the generated building face by at least 3 cm.
    substation = next((p for t, p, key in areas if str(key) == '236510898'), None)
    if substation is not None:
        def east_face(z):
            return 71.43 + (z - 395.77) * .12 / 16.16

        m.box(71.54, .01, 403.85, .20, .22, 16.00, (125, 133, 128))
        # The street view shows four pale cabinet bays with high and low louvers.
        for i, z in enumerate((397.95, 401.70, 405.48, 409.22)):
            face = east_face(z) + .055
            m.box(face, .16, z, .14, 2.91, 2.45, (198, 201, 196))
            m.box(face + .071, 3.055, z, .16, .061, 2.59, cap)
            for side in (-1, 1):
                m.box(face + .079, .56, z + side*.53, .04, 1.83, 1.026,
                      (218, 221, 215) if i % 2 == 0 else (207, 212, 207))
                m.box(face + .109, 1.26, z + side*.095, .034, .16, .025, steel)
            for y in (.235, 2.63):
                m.box(face + .077, y, z, .046, .193, 2.05, (91, 102, 99))
                for n in range(3):
                    m.box(face + .104, y + .036 + n*.056, z, .026, .023, 1.99,
                          (142, 151, 144))
        shade(box(71.50, 395.9, 72.05, 411.9), 43)

    # OSM way 1002818262 is explicitly "2 emergency generators of the mall".
    # Their enclosure gets two vent banks and short capped exhausts.
    generators = next((p for t, p, key in areas if str(key) == '1002818262'), None)
    if generators is not None:
        for vent_z in (399.55, 406.70):
            face = 82.87 + (vent_z - 395.43) * .41 / 15.53 - .04
            m.box(face, .39, vent_z, .13, 2.52, 4.80, dark)
            for n in range(9):
                m.box(face - .075, .49 + n * .265, vent_z,
                      .06, .095, 4.61, (129, 140, 134))
            m.rings([(85.15, 3.65, vent_z, .15, .15),
                     (85.15, 4.24, vent_z, .15, .15)], steel, n=6)
            m.box(85.15, 4.24, vent_z, .43, .08, .43, dark)

    # Recycling node 10038897119. Keep the container beside the retaining
    # pocket, away from the clear service carriageway at x=79.
    rx, rz = 71.01, 419.88
    m.box(rx, .06, rz, 2.10, 1.35, 1.12, (90, 116, 103))
    m.box(rx, 1.41, rz, 2.20, .105, 1.20, (123, 143, 128))
    m.box(rx + 1.063, .34, rz, .055, .88, .85, (72, 93, 85))
    m.box(rx + 1.098, .94, rz, .027, .20, .69, (33, 47, 43))
    for dz in (-.39, .39):
        m.box(rx, .03, rz + dz, 1.66, .075, .12, dark)
    # A restrained three-arrow recycling mark on the lane-facing side.
    x = rx + 1.140
    for a, b, c in [((-.25, .55), (.00, .88), (.08, .69)),
                    ((.02, .83), (.27, .49), (.08, .50)),
                    ((.24, .45), (-.22, .45), (-.12, .61))]:
        m.tri((x, a[1], rz + a[0]), (x, b[1], rz + b[0]),
              (x, c[1], rz + c[0]), (207, 216, 198))
    shade(box(rx - .94, rz - .53, rx + 1.48, rz + .52), 65)
    block(box(rx - 1.08, rz - .59, rx + 1.11, rz + .59))

    # A raised arm reflects the mapped lift_gate node 2525414444, with
    # foot=yes. Its pedestal is collidable; the walking opening stays clear.
    gx, gz = 79.12, 485.13
    pivot_x = gx - 2.12
    m.box(pivot_x, .015, gz, .59, .12, .72, concrete)
    m.box(pivot_x, .135, gz, .38, 1.04, .46, (162, 169, 157))
    m.box(pivot_x + .205, .89, gz, .10, .22, .25, (77, 87, 81))
    m.box(pivot_x, 1.176, gz, .38, .037, .46, (94, 104, 96))
    start = (pivot_x + .21, 1.02, gz)
    end = (pivot_x + 2.31, 4.04, gz)
    for n in range(7):
        a = tuple(start[i] + (end[i] - start[i]) * n / 7 for i in range(3))
        b = tuple(start[i] + (end[i] - start[i]) * (n + 1) / 7 for i in range(3))
        beam(a, b, .095, .07, (213, 213, 193) if n % 2 == 0 else (167, 66, 53))
    block(box(pivot_x - .31, gz - .37, pivot_x + .31, gz + .37))
    shade(box(pivot_x - .26, gz - .30, pivot_x + .80, gz + .28), 58)

    # The arterial has two separately mapped carriageways. Its bus bay is
    # tagged on ways 1192121599/1192121603 but not represented by base widths.
    bay = Polygon([(110.74, 385.8), (108.55, 389.4), (106.90, 395.0),
                   (106.94, 422.6), (107.49, 432.5), (110.66, 441.6),
                   (112.0, 441.6), (112.0, 385.8)])
    m.slab(bay, .013, (103, 108, 109))
    curb([(110.74, 374.5), (110.73, 378.70)], .18, .13)
    curb([(110.73, 382.55), (110.74, 385.8), (108.55, 389.4),
          (106.90, 395.0), (106.94, 422.6), (107.49, 432.5),
          (110.66, 441.6), (110.60, 477.0)], .18, .13)
    # Dropped-kerb gap at the mapped crossing, way 800543678. Its OSM
    # nodes say tactile_paving=no, so there is no invented tactile strip.
    for start, end in ((374.5, 378.65), (382.45, 478.0)):
        curb([(125.98, start), (125.96, end)], .18, .13)
    for start, end in ((374.5, 378.65), (382.55, 489.0)):
        median = box(117.69, start, 119.03, end)
        m.walls(median, .007, .10, (168, 177, 159))
        m.slab(median, .10, (163, 171, 147))
        for xx in (117.69, 119.03):
            curb([(xx, start), (xx, end)], .13, .13)

    # Stop node 5058656024: shelter=no, bench=no, bin=yes. The standard
    # blue bus pictogram faces the public walk; no shelter is fabricated.
    sx, sz = 103.19, 416.00
    m.rings([(sx, .015, sz, .115, .115), (sx, .11, sz, .115, .115),
             (sx, .18, sz, .042, .042), (sx, 3.18, sz, .042, .042)],
            (144, 155, 150), n=8)
    m.box(sx, 2.44, sz, .085, .69, .64, (47, 91, 145))
    panel_x(sx - .060, 2.53, sz, .49, .47, (227, 231, 218))
    panel_x(sx - .075, 2.64, sz, .28, .30, (57, 76, 82))
    panel_x(sx - .090, 2.78, sz, .105, .23, (213, 226, 219))
    for dz in (-.095, .095):
        panel_x(sx - .090, 2.60, sz + dz, .065, .053, (45, 61, 62))
    # Timetable case: graphical lines remain modest rather than fake text.
    m.box(sx, 1.19, sz, .09, .59, .28, (165, 172, 163))
    panel_x(sx - .062, 1.24, sz, .48, .22, (207, 211, 195))
    for n in range(5):
        panel_x(sx - .077, 1.32 + n * .065, sz, .012, .15,
                (123, 139, 131))
    bx, bz = sx - .18, sz + 1.62
    m.rings([(bx, .025, bz, .18, .18), (bx, .12, bz, .22, .22),
             (bx, .72, bz, .22, .22), (bx, .80, bz, .245, .245),
             (bx, .87, bz, .235, .235), (bx, .87, bz, .14, .14)],
            (81, 100, 89), n=8)
    m.box(bx, .81, bz, .25, .018, .25, (37, 54, 48))
    shade(Point(sx + .30, sz - .20).buffer(.20, quad_segs=4), 54)
    shade(Point(bx + .19, bz - .14).buffer(.27, quad_segs=4), 58)
    block(Point(sx, sz).buffer(.10, quad_segs=4))
    block(Point(bx, bz).buffer(.23, quad_segs=4))

    # Low speed cushions at mapped traffic_calming=bump nodes. Their thin
    # sloping silhouettes add road detail without any collision beyond play.
    for x, z in ((114.13, 394.88), (122.57, 394.73)):
        for n in range(8):
            a = x - 2.68 + n * .67
            b = a + .66
            color = (198, 182, 102) if n % 2 == 0 else (61, 66, 63)
            m.quad((a, .018, z - .47), (b, .018, z - .47),
                   (b, .075, z), (a, .075, z), color)
            m.quad((a, .075, z), (b, .075, z),
                   (b, .018, z + .47), (a, .018, z + .47), color)
