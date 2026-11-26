"""Admirala Tributsa 3, Saint Petersburg. East/up/south metres.

OSM contributors (ODbL), retail shell, sales hall, carport and covered aisle:
https://www.openstreetmap.org/way/1572182075
https://www.openstreetmap.org/way/782564082
https://www.openstreetmap.org/way/1559422306
https://www.openstreetmap.org/way/1559422307
Main door: https://www.openstreetmap.org/node/11056632465

Dmitry Ratnikov's photograph shows the ochre fins on both open elevations:
https://kanoner.com/2020/01/15/165003/
The opening photograph and published 10 m height establish the sloping blue
portal, patterned white metal and roof scale:
https://www.bn.ru/gazeta/articles/257271/
The Yandex Maps street photograph republished by RBC on 26 October 2026
confirms the DESPORT lettering above the surviving portal:
https://www.rbc.ru/spb_sz/26/10/2026/6adf6d949a7947c9793a157f
Fin spacing, portal sections and roof details are visual estimates. The mesh
is original geometry; no photograph, branding bitmap or new asset is bundled.
"""
import math

from shapely.geometry import Polygon, box
from shapely.ops import unary_union


OUTLINE = '1572182075'
HALL = '782564082'
CARPORT = '1559422306'
_WAYS = {OUTLINE, HALL, CARPORT}
_FIN_COLORS = ((192, 165, 120), (219, 193, 145), (168, 139, 101))


def _store(m, p):
    west, north, east, south = p.bounds
    length = south - north
    # East facade station increases to the right as seen from the pavement.
    def v(station, height, relief=.045):
        return (east + relief, height, south - station)

    def panel(left, right, lo, hi, color, relief=.045):
        m.quad(v(left, lo, relief), v(right, lo, relief),
               v(right, hi, relief), v(left, hi, relief), color)

    m.walls(p, 0, .42, (112, 118, 117))
    m.walls(p, .42, 9.88, (233, 234, 231))
    m.walls(p, 9.88, 10., (180, 187, 189))
    m.slab(p, 10., (168, 176, 180))

    # Tapered perforations of the front rainscreen. The dark backs read as
    # openings even on GLES at oblique angles; the panel remains a solid wall.
    for i in range(math.floor(length / .93)):
        station = .56 + i * .93
        for row in range(7):
            u = station + .22 * (row % 2)
            if 1.15 < u < 13.7:
                continue
            y = .7 + row * .94
            radius = .37 - row * .045
            direction = 1 if (row+i) % 2 else -1
            m.tri(v(u - direction * radius, y - radius, .024),
                  v(u + direction * radius, y, .024),
                  v(u - direction * radius, y + radius, .024),
                  (79 + 6*row, 96 + 6*row, 111 + 6*row))

    # A recessed four-sided screen fills the blue asymmetric entrance frame.
    # The registered OSM entrance is 5.87 m north of the carport seam.
    glass = (83, 106, 119)
    frame = (61, 70, 75)
    blue = (37, 113, 169)
    dark_blue = (30, 76, 130)
    left, knee, foot, top = 1.82, 7.05, 11.95, 7.16
    m.quad(v(left, .10), v(foot, .10), v(knee, top), v(left, top),
           glass, 27, [(0., 0.)] * 4)
    for i in range(1, 9):
        u = left + i * 1.1
        height = min(top, (foot - u) * top / (foot - knee))
        panel(u-.033, u+.033, .10, height, frame, .069)
    for y in (2.38, 3.42, 5.35):
        right = foot - (foot-knee)*y/top
        panel(left, right, y-.045, y+.045, frame, .071)
    panel(4.10, 7.57, 2.23, 2.44, frame, .080)
    panel(5.80, 5.87, .10, 2.25, frame, .081)

    # Each fold has a front face and a shaded return to the shop wall.
    outer = ((1.16, .055), (1.16, 7.87), (7.53, 7.87), (13.28, .055))
    inner = ((left, .055), (left, top), (knee, top), (foot, .055))
    for i in range(3):
        a,b = outer[i:i+2]
        c,d = inner[i:i+2]
        m.quad(v(*a,.28), v(*b,.28), v(*d,.28), v(*c,.28), blue)
        m.quad(v(*c,.28), v(*d,.28), v(*d,.050), v(*c,.050), dark_blue)
        m.quad(v(*a,.030), v(*b,.030), v(*b,.28), v(*a,.28), dark_blue)

    # Simple geometric block lettering traced by eye from the street view.
    letters = ('110/101/101/101/110', '111/100/111/100/111',
               '111/100/111/001/111', '110/101/110/100/100',
               '010/101/101/101/010', '110/101/110/101/101',
               '111/010/010/010/010')
    for column, letter in enumerate(letters):
        for row, pixels in enumerate(letter.split('/')):
            for i, bit in enumerate(pixels):
                if bit == '1':
                    u = 1.55 + column * 1.34 + i * .34
                    y = 8.38 + (4 - row) * .235
                    panel(u, u+.34, y, y+.235, (30, 74, 137), .092)
    # Flush delivery door on the wall under the shelter (OSM 14189153134).
    x = west + 3.3
    m.quad((x-1.25,.08,south+.02), (x+1.25,.08,south+.02),
           (x+1.25,3.15,south+.02), (x-1.25,3.15,south+.02),
           (103, 110, 109))


def _shelter(m, p):
    west, north, east, south = p.bounds
    solid = []

    def fin(x, z, width, depth, color):
        # No base or top polygons are needed where the fins meet floor/roof.
        post = box(x-width/2, z-depth/2, x+width/2, z+depth/2)
        m.walls(post, 0., 7.5, color)
        solid.append(post)

    # Outer district cuts terrain beneath the whole OSM parent. Give the
    # drive-through a floor; it sits below any separately drawn road surface.
    m.slab(p, 0., (102, 106, 105), 38, lambda x,z: (3., 0.))
    m.slab(p, 7.49, (124, 130, 126))
    m.walls(p, 7.49, 7.78, (162, 153, 130))
    m.slab(p, 7.78, (178, 179, 171))
    m.walls(p, 5.52, 7.49, (210, 188, 145))
    # Paired aisle mouths on the east face lie at z=-220.18 and -203.02.
    # The alternating blades are inside the roof edge, clear of both mouths.
    east_stations = (0.35, 1.21, 2.13, 3.08, 3.90,
                     13.45, 14.43, 15.26, 16.11, 17.03, 18.05,
                     21.03, 21.94, 30.48, 31.30, 32.16, 33.02, 34.03, 35.15)
    for i, station in enumerate(east_stations):
        fin(east-.38, north+station, .57, .20 if i%3 else .34, _FIN_COLORS[i%3])
    # South-facing banks leave the delivery lane at the western end open.
    for group, start in enumerate((7.4, 13.5, 19.4, 25.65, 32.7, 39.2, 46.1, 51.5)):
        for i in range(3):
            fin(west+start+i*.91, south-.40, .21 if i!=1 else .35, .57,
                _FIN_COLORS[(group+i)%3])
    # The roof's structural grid sits between the two one-way aisle legs.
    for x in (west+16., west+31., west+46.):
        post = box(x-.20, north+17.55, x+.20, north+17.95)
        m.walls(post, 0., 7.50, (146, 148, 140))
        solid.append(post)
    # A few runs of strip lights make the direction of the soffit legible.
    for z in (north+7.0, north+24.0):
        for x in (west+11., west+25., west+39.):
            m.box(x, 7.30, z, 5.6, .095, .12, (222, 220, 187))
    return solid


def _entrance_paving(m, obstacles, hall):
    # Door and crosswalk joins are way 1559887050 and node 11056632464.
    # The photo shows a shallow curb alongside the private parking aisle and
    # tactile pavers at its dropped section. Heights and ramp runs are estimates.
    inner = hall.bounds[2]
    edge = 57.33
    crossing = -229.94
    previous = None
    for step in range(1, 9):
        fraction = (step-1) / 7.
        height = step * .0125
        inset = 1.32*fraction
        north = -249.5 + 1.25*fraction
        south = -222.98 - 1.25*fraction
        ring = [(inner,north), (edge,north), (edge,crossing-1.28-fraction),
                (edge-inset,crossing-1.28), (edge-inset,crossing+1.28),
                (edge,crossing+1.28+fraction), (edge,south), (inner,south)]
        surface = Polygon(ring) if step>1 else box(inner,north,edge,south)
        if previous is not None:
            # Only the exposed strip gets a top. Walkable collision heights
            # follow precisely the same small steps as the visible transition.
            exposed = previous.difference(surface)
            for piece in getattr(exposed, 'geoms', (exposed,)):
                if piece.area > 0:
                    m.slab(piece, height-.0125, (169, 165, 151), 38, lambda x,z: (0.,0.))
            m.walls(surface, height-.0125, height, (164, 162, 148))
        else:
            m.walls(surface, 0., height, (162, 161, 147))
        obstacles(surface, height)
        previous = surface
    # The tactile inlay shares the landing's surface and collision height.
    tactile = box(edge-1.92,crossing-1.20,edge-1.38,crossing+1.20)
    inlay = previous.intersection(tactile)
    for surface, color in ((previous.difference(inlay), (169, 165, 151)),
                           (inlay, (197, 171, 107))):
        for piece in getattr(surface, 'geoms', (surface,)):
            if piece.area > 0.:
                m.slab(piece, .10, color, 38, lambda x,z: (0.,0.))


def build(m, obstacles, areas, old_skyline):
    """Consume this address's three OSM polygons for the district building pass.

    Returns (remaining areas, occupied ground or None). Other district passes
    keep their original feature list. The callback accepts (Polygon, height=None).
    """
    selected = {key: p for _,p,key in areas if key in _WAYS}
    if selected.keys() != _WAYS or selected[OUTLINE].intersects(old_skyline):
        return areas, None
    hall = selected[HALL]
    _store(m, hall)
    occupied = [hall, *_shelter(m, selected[CARPORT])]
    for polygon in occupied:
        obstacles(polygon)
    _entrance_paving(m, obstacles, hall)
    return [area for area in areas if area[2] not in _WAYS], unary_union(occupied)
