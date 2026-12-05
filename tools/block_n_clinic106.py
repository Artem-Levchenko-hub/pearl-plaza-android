"""Exterior of City Polyclinic 106, Admirala Cherokova 12, building 1.

OSM way 782564081 is the 4,060.96 m² footprint. The parcel is way
559011032. The two main doors are nodes 14100399297 (east, adult) and
14100399299 (south, children's). The local OSM snapshot labels nodes
14100399294 and 14100399293 as CT and outpatient urology courtyard entries.
The paired approach ways are 1190810641/1550288579 and 1190810634/1550288578.
The dated OSM snapshot assigns three levels and no building passage.

The developer's winter photo shows the ochre chamfers above the ivory
ground floor, deep warm window surrounds and a reddish entry fascia.
Kanoner's canal photo shows a dark broad vestibule and staggered white
risers in front of the sand-coloured upper wall. The department numbers
come from the clinic, while the modelled plates, metre dimensions of the
entry reveals and the roof setbacks are estimates. Estimated roof levels
are 11.2, 13.8 and 16.2 m.

https://bpearl.net/press-centr/novosti/v-baltiyskoy-zhemchuzhine-otkrylsya-poliklinicheskiy-kompleks/
https://bpearl.net/upload/medialibrary/a8d/s3jlmsyuufro1lme7s8l4wsschhu3mpe/2022_01_12-11_52_55AL1I7693_sayt1.jpg
https://kanoner.com/2021/03/12/167628/
https://www.p106.org.ru/index.php/about/struktura

outer_district._building_mesh calls build_facade for the original outline.
The doors sit just behind the collision outline on shallow mounting
reveals. The two public flights and their ramps meet at raised sills.
OSM records four risers, handrails and wheelchair access at each entry.
The rise, widths and ramp alignment are modeled from the adjacent walks.
"""
import math
from itertools import groupby

from shapely.geometry import LineString, Point, Polygon, box
from shapely.geometry.polygon import orient

OSM_ID = '782564081'
PARCEL_ID = '559011032'

IVORY = (243, 240, 225)
COURTYARD = (225, 220, 200)
OCHRE = (184, 128, 78)
SAND = (206, 162, 113)
PLINTH = (117, 86, 70)
SILL = (186, 173, 150)
TRIM = (125, 95, 74)
REVEAL = (150, 133, 106)
ROOF = (145, 144, 137)
BRONZE = (83, 67, 53)
ENTRY_RED = (133, 75, 59)
ENTRY_CLAY = (163, 102, 68)
ENTRY_STONE = (155, 144, 130)
TREAD_STONE = (183, 176, 163)
RAIL_STEEL = (168, 169, 165)
GLASS = (199, 181, 154)
BRONZE_GLASS = (124, 120, 105)

STONE = 16
REFLECTIVE_PANE = 4
TINTED_PANE = 26
PANEL = 28
PHOTO_PANE = 39
WINDOW_SWATCHES = (6, 1, 7, 5, 6, 0, 7)

PLINTH_TOP = .46
FIRST_STOREY = 3.60
EAVE = 11.20
EAST_ENTRY = (-97.24, -242.44)
EAST_ENTRY_WIDTH = 7.30
SOUTH_ENTRY = (-135.07, -195.16)
SOUTH_ENTRY_WIDTH = 5.80
ENTRY_RISER = .13
ENTRY_LANDING = 4 * ENTRY_RISER

# Local metres from the mapped door nodes, followed by along-wall unit
# direction, width, recess, soffit height, fascia and department plate.
ENTRANCES = (
    (EAST_ENTRY, (0, -1), EAST_ENTRY_WIDTH, .115, 3.12, ENTRY_RED, '126'),
    (SOUTH_ENTRY, (1, 0), SOUTH_ENTRY_WIDTH, .10, 3.02, ENTRY_CLAY, '78'),
    ((-162.89, -244.07), (-1, 0), 2.05, .10, 2.50, ENTRY_CLAY, ''),
    ((-118.76, -260.87), (0, 1), 2.25, .10, 2.55, TRIM, ''),
)

# Mapped flight, entrance anchor, modeled width, south orientation, and
# distance from the mapped stair foot to the parallel public walk.
APPROACHES = (
    ('1550288579', EAST_ENTRY, EAST_ENTRY_WIDTH, False, 1.98),
    ('1550288578', SOUTH_ENTRY, SOUTH_ENTRY_WIDTH, True, 1.02),
)

DIGITS = {
    '1': ('.#.', '##.', '.#.', '.#.', '###'),
    '2': ('###', '..#', '###', '#..', '###'),
    '6': ('###', '#..', '###', '#.#', '###'),
    '7': ('###', '..#', '.#.', '.#.', '.#.'),
    '8': ('###', '#.#', '###', '#.#', '###'),
}


def _polygons(shape):
    if shape.is_empty:
        return
    if shape.geom_type == 'Polygon':
        yield shape
    else:
        for child in getattr(shape, 'geoms', ()):
            yield from _polygons(child)


class _Face:
    """Metre coordinates along an oriented edge and into the wall."""
    def __init__(self, mesh, a, b):
        self.mesh = mesh
        self.a = a
        self.length = math.dist(a, b)
        self.dx = (b[0] - a[0]) / self.length
        self.dz = (b[1] - a[1]) / self.length

    def pt(self, u, y, inset=0.):
        return (self.a[0] + u*self.dx + inset*self.dz, y,
                self.a[1] + u*self.dz - inset*self.dx)

    def rect(self, u0, u1, lo, hi, color, mat=0, inset=0., uv=None):
        if u1 - u0 < .0001 or hi - lo < .0001:
            return
        vs = (self.pt(u0, lo, inset), self.pt(u1, lo, inset),
              self.pt(u1, hi, inset), self.pt(u0, hi, inset))
        self.mesh.quad(*vs, color, mat, uv or ((u0, lo), (u1, lo), (u1, hi), (u0, hi)))

    def sides(self, u0, u1, lo, hi, depth, color, sill=None):
        corners = ((u0, lo), (u1, lo), (u1, hi), (u0, hi))
        for i, (a, b) in enumerate(zip(corners, corners[1:]+corners[:1])):
            points = (self.pt(*a), self.pt(*b), self.pt(*b, depth), self.pt(*a, depth))
            self.mesh.quad(*(points if depth > 0 else reversed(points)),
                           sill if i == 0 and sill else color)

    def window(self, u0, u1, lo, hi, index, depth=0.):
        # Select a subdued, divided pane from the existing sign atlas.
        sample = WINDOW_SWATCHES[index % len(WINDOW_SWATCHES)]
        uv = ((sample+.002, .004), (sample+.998, .004),
              (sample+.998, .996), (sample+.002, .996))
        self.rect(u0, u1, lo, hi, GLASS, PHOTO_PANE, depth, uv)
        if depth:
            self.sides(u0, u1, lo, hi, depth, REVEAL, SILL)

    def bronze_pane(self, u0, u1, lo, hi):
        # Material 26 takes the outward normal as azimuth and elevation.
        normal = (math.atan2(self.dx, -self.dz), 0.)
        self.rect(u0, u1, lo, hi, BRONZE_GLASS, TINTED_PANE, uv=(normal,)*4)


def _number_plate(face, label, bottom, top):
    """Build a shallow enamel plate with an original numeral stencil."""
    length = face.length
    px = .038
    width = px*(4*len(label)+1)
    left = (length-width)*.5
    low = (bottom+top-7*px)*.5
    depth = -.028
    margin = '.'*(4*len(label)+1)
    face.sides(left, left+width, low, low+7*px, depth, BRONZE)
    for row in range(7):
        lo, hi = low + row*px, low + (row+1)*px
        cells = margin
        if 0 < row < 6:
            cells = '.' + '.'.join(DIGITS[digit][5-row] for digit in label) + '.'
        u = left
        for mark, run in groupby(cells):
            upper = u + px*sum(1 for _ in run)
            face.rect(u, upper, lo, hi, (239, 234, 218) if mark == '#' else (57, 82, 89),
                      inset=depth)
            u = upper


def _portal_back(face, height, label, sill):
    length = face.length
    leaf_top = 2.42 + min(sill, .30) if label else 2.26
    panes = 4 if label else 2
    pitch = length / panes
    face.rect(0, length, 0., sill, PLINTH, STONE)
    face.rect(0, length, sill, sill+.038, ENTRY_STONE)
    face.rect(0, length, sill+.038, sill+.11, BRONZE)
    face.rect(0, length, sill+.98, sill+1.05, BRONZE)
    face.rect(0, length, leaf_top, height, BRONZE)
    if label:
        _number_plate(face, label, leaf_top, height)

    # The existing reflective material contributes the daylight, while the
    # thick bronze stiles and horizontal door rails occupy their own quads.
    pane_uv = ((.021, .03), (1.539, .03), (1.539, 1.79), (.021, 1.79))
    for i in range(panes):
        a, b = i*pitch, (i+1)*pitch
        for lo, hi in ((sill+.11, sill+.98), (sill+1.05, leaf_top)):
            face.rect(a, a+.058, lo, hi, BRONZE)
            if i in (0, panes-1):
                face.bronze_pane(a+.058, b-.058, lo, hi)
            else:
                face.rect(a+.058, b-.058, lo, hi, GLASS, REFLECTIVE_PANE, uv=pane_uv)
            face.rect(b-.058, b, lo, hi, BRONZE)
    for u in (length*.5-.18, length*.5+.18):
        face.rect(u-.021, u+.021, sill+.91, sill+1.27, SILL, inset=-.044)
        face.sides(u-.021, u+.021, sill+.91, sill+1.27, -.044, REVEAL)


def _recesses(mesh, footprint, raised_sills):
    boundary = footprint.exterior
    for anchor, direction, width, depth, height, fascia, label in ENTRANCES:
        point = Point(anchor)
        if boundary.distance(point) > .08:
            continue
        x, z = boundary.interpolate(boundary.project(point)).coords[0]
        dx, dz = direction
        half = width*.5
        front = _Face(mesh, (x-half*dx, z-half*dz), (x+half*dx, z+half*dz))

        def route(u, inset):
            xx, _, zz = front.pt(u, 0., inset)
            return xx, zz

        rear = LineString((route(0, depth), route(width, depth)))
        cut = Polygon((route(0, -.14), route(width, -.14), *reversed(rear.coords)))
        cavity = footprint.intersection(cut)
        if cavity.geom_type != 'Polygon' or cavity.area < width*depth*.9:
            continue
        sill = ENTRY_LANDING if anchor in raised_sills else 0.
        mesh.slab(cavity, sill, ENTRY_STONE, 38, lambda x, z: (2., 0.))
        mesh.slab(cavity, height, BRONZE)
        ring = list(orient(cavity, sign=1).exterior.coords)
        for a, b in zip(ring, ring[1:]):
            if math.dist(a, b) < .005:
                continue
            mid = Point((a[0]+b[0])*.5, (a[1]+b[1])*.5)
            if boundary.distance(mid) < .001:
                continue
            face = _Face(mesh, a, b)
            if rear.distance(mid) < .001:
                _portal_back(face, height, label, sill)
            else:
                face.rect(0, face.length, 0., PLINTH_TOP, PLINTH, STONE)
                face.rect(0, face.length, PLINTH_TOP, height, fascia, PANEL)
        yield cut, height, fascia


def _street_face(face, corner, canal, courtyard, recess_top=0., fascia=None):
    length = face.length
    ground = COURTYARD if courtyard else IVORY
    upper = OCHRE if corner else ground
    ground_top = FIRST_STOREY
    if recess_top:
        face.rect(0, length, recess_top, FIRST_STOREY, fascia, PANEL)
    else:
        face.rect(0, length, 0., PLINTH_TOP, PLINTH, STONE)
        if fascia:
            ground_top = 3.12
            face.rect(0, length, ground_top, FIRST_STOREY, fascia, PANEL)
        elif corner:
            ground_top = 3.49
            face.rect(0, length, ground_top, FIRST_STOREY, SILL)

    # Full-height piers on straight, unbroken walls need only one surface.
    continuous = not recess_top and ground_top == FIRST_STOREY
    pier_base = PLINTH_TOP if continuous else FIRST_STOREY
    face.rect(0, length, EAVE-.16, EAVE, TRIM)
    if length < 1.85:
        if not recess_top and not continuous:
            face.rect(0, length, PLINTH_TOP, ground_top, ground)
        face.rect(0, length, pier_base, EAVE-.16, upper)
        return

    bay_width = 2.14 if corner else 3.30 if canal else 3.65
    bays = max(1, round(length / bay_width))
    pitch = length / bays
    face.rect(0, length, 9.73, EAVE-.16, upper)
    sill, head = (1.06, 2.95) if canal else (1.19, 2.93)
    swatch_offset = round(face.a[0] + 2*face.a[1])
    previous = 0.
    for i in range(bays):
        center = (i+.5)*pitch
        width = pitch*(.65 if corner else .53 if i%3 == 1 else .60)
        left, right = center-width*.5, center+width*.5
        if not recess_top:
            highlight = corner or i%4 == 1 or (canal and i%2 == 0)
            if not continuous:
                face.rect(previous, left, PLINTH_TOP, ground_top, ground)
            reveal = .15 if highlight and width > 1.08 else 0.
            under = SAND if highlight else ground
            face.rect(left, right, PLINTH_TOP, sill, under, PANEL if highlight else 0)
            face.rect(left, left+reveal, sill, head, SAND, PANEL)
            face.rect(right-reveal, right, sill, head, SAND, PANEL)
            face.window(left+reveal, right-reveal, sill, head, swatch_offset+i,
                        .115 if highlight and (canal or (i+1)%3 == 0) else 0.)
            if not continuous:
                face.rect(left, right, head, ground_top, ground)

        face.rect(previous, left, pier_base, 9.73, upper)
        face.rect(left, right, head if continuous else FIRST_STOREY, 4.12, upper)
        face.window(left, right, 4.12, 6.12, swatch_offset+i+2)
        spandrel = (141, 139, 128) if corner else SAND if i%3 == 1 else upper
        face.rect(left, right, 6.12, 7.55, spandrel, PANEL if corner else 0)
        face.window(left, right, 7.55, 9.73, swatch_offset+i+4)
        previous = right
    if not recess_top and not continuous:
        face.rect(previous, length, PLINTH_TOP, ground_top, ground)
    face.rect(previous, length, pier_base, 9.73, upper)


def _perimeter(mesh, footprint, recesses):
    x0, z0, x1, z1 = footprint.bounds
    for ring in (footprint.exterior, *footprint.interiors):
        coords = list(ring.coords)
        for a, b in zip(coords, coords[1:]):
            length = math.dist(a, b)
            if length < .005:
                continue
            edge = LineString((a, b))
            x, z = (a[0]+b[0])*.5, (a[1]+b[1])*.5
            canal = x > x1-5.
            courtyard = x0+12. < x < x1-18. and z0+12. < z < z1-13.
            corner = (not courtyard and abs(a[0]-b[0]) > length*.30
                      and abs(a[1]-b[1]) > length*.30)
            previous = 0.
            segments = []
            for cut, height, fascia in recesses:
                match = edge.intersection(cut)
                if match.length > .005:
                    u0, u1 = sorted(edge.project(Point(q)) for q in (match.coords[0], match.coords[-1]))
                    segments.append((u0, u1, height, fascia))
            entry_fascia = next((fascia for _, _, height, fascia in segments if height >= 3.), None)
            for u0, u1, height, fascia in sorted(segments) + [(length, length, 0., None)]:
                if u0-previous > .005:
                    free = _Face(mesh, edge.interpolate(previous).coords[0], edge.interpolate(u0).coords[0])
                    _street_face(free, corner, canal, courtyard, fascia=entry_fascia)
                if height:
                    hood = _Face(mesh, edge.interpolate(u0).coords[0], edge.interpolate(u1).coords[0])
                    _street_face(hood, corner, canal, courtyard, height, fascia)
                previous = u1


def _attic(mesh, volume, bottom, top):
    for part in _polygons(volume):
        part = orient(part, sign=-1)
        for ring in (part.exterior, *part.interiors):
            coords = list(ring.coords)
            for a, b in zip(coords, coords[1:]):
                if math.dist(a, b) < .005:
                    continue
                face = _Face(mesh, a, b)
                length = face.length
                # White risers interrupt the low sand-coloured roof screen.
                color = IVORY if 6. < length < 17. or top > 14. else SAND
                face.rect(0, length, top-.14, top, TRIM)
                if length < 8.:
                    face.rect(0, length, bottom, top-.14, color)
                    continue
                bays = max(1, round(length/8.))
                pitch = length/bays
                face.rect(0, length, bottom, bottom+.66, color)
                face.rect(0, length, bottom+1.38, top-.14, color)
                previous = 0.
                for i in range(bays):
                    left, right = (i+.28)*pitch, (i+.63)*pitch
                    face.rect(previous, left, bottom+.66, bottom+1.38, color)
                    face.window(left, right, bottom+.66, bottom+1.38, i)
                    previous = right
                face.rect(previous, length, bottom+.66, bottom+1.38, color)


def _approach_axes(x, z, faces_south):
    return (z, -x) if faces_south else (x, z)


def _mapped_steps(roads, footprint, step_id, anchor, faces_south):
    for tags, line, _, key in roads:
        if (key == step_id and tags.get('highway') == 'steps'
                and tags.get('step_count') == '4' and tags.get('ramp:wheelchair') == 'yes'):
            foot, door = line.coords[0], line.coords[-1]
            foot_x, foot_z = _approach_axes(*foot, faces_south)
            door_x, door_z = _approach_axes(*door, faces_south)
            if (math.dist(door, anchor) < .08 and footprint.exterior.distance(Point(door)) < .08
                    and 2.8 < foot_x - door_x < 4. and abs(foot_z - door_z) < .15):
                return foot_x, (door_x, door_z)


def _approach_rail(m, block, a, b, y0, y1, post_floor):
    dx, dz = b[0] - a[0], b[1] - a[1]
    length = math.hypot(dx, dz)
    sx, sz = -.019 * dz / length, .019 * dx / length
    top = .91

    def point(f, extra=0.):
        return a[0] + f*dx, y0 + f*(y1-y0) + extra, a[1] + f*dz

    for hand_height in (.64, top):
        ends = [point(f, hand_height) for f in (0., 1.)]
        sections = [[(x+side*sx, y+up*.019, z+side*sz)
                     for side, up in ((-1,-1), (1,-1), (1,1), (-1,1))] for x, y, z in ends]
        for i in range(4):
            j = (i+1) % 4
            m.quad(sections[0][i], sections[0][j], sections[1][j], sections[1][i], RAIL_STEEL)
        m.quad(*sections[0], RAIL_STEEL)
        m.quad(*reversed(sections[1]), RAIL_STEEL)
    for f in (.08, .35, .65, .92):
        x, rail_y, z = point(f, top)
        floor = post_floor(x, z)
        m.box(x, floor, z, .037, rail_y-floor, .037, RAIL_STEEL)
    for i in range(4):
        x0, _, z0 = point(i/4)
        x1, _, z1 = point((i+1)/4)
        _, height, _ = point((i+.5)/4, top+.019)
        strip = LineString(((x0,z0), (x1,z1))).buffer(.019, cap_style='flat')
        block(strip, height, step=False)


def _build_approach(m, footprint, approach, width, faces_south, walk_offset, block):
    foot_x, (door_x, z) = approach
    front = door_x + 1.57
    near, far = z - width/2, z + width/2

    def xz(x, z):
        return (-z, x) if faces_south else (x, z)

    def pt(x, y, z):
        wx, wz = xz(x, z)
        return wx, y, wz

    def plan(x0, z0, x1, z1):
        return box(-z1, x0, -z0, x1) if faces_south else box(x0, z0, x1, z1)

    landing = plan(door_x-.08, near, front, far).difference(footprint)
    for deck in _polygons(landing):
        m.slab(deck, ENTRY_LANDING, TREAD_STONE, 38, lambda x, z: (2., 0.))
        m.walls(deck, 0., ENTRY_LANDING, ENTRY_STONE)
        block(deck, ENTRY_LANDING)

    # The modeled landing is the fourth tread. Both routes share its sill.
    going = (foot_x-front)/3
    lo, hi = z-1.55, z+1.55
    for i in range(3):
        x0, x1 = foot_x-(i+1)*going, foot_x-i*going
        height = (i+1)*ENTRY_RISER
        tread = plan(x0, lo, x1, hi)
        m.slab(tread, height, TREAD_STONE, 38, lambda x, z: (2., 0.))
        m.quad(pt(x1,height-ENTRY_RISER,lo), pt(x1,height-ENTRY_RISER,hi),
               pt(x1,height,hi), pt(x1,height,lo), ENTRY_STONE)
        for side in (lo, hi):
            m.quad(pt(x0,0.,side), pt(x1,0.,side), pt(x1,height,side), pt(x0,height,side), ENTRY_STONE)
        block(tread, height)

    def stair_floor(x, z):
        along, _ = _approach_axes(x, z, faces_south)
        return ENTRY_RISER * max(0, min(4, 1 + math.floor((foot_x-along)/going)))

    for side in (lo+.05, hi-.05):
        _approach_rail(m, block, xz(foot_x+.06, side), xz(front, side), 0., ENTRY_LANDING, stair_floor)

    # The lateral runs join the mapped public walk where the verge is clear.
    length = 7.
    start = far+length
    left, right = front-1.49, front-.01
    m.quad(pt(left,0.,start), pt(right,0.,start), pt(right,ENTRY_LANDING,far), pt(left,ENTRY_LANDING,far),
           TREAD_STONE, 38, [(2.,0.)]*4)
    for side in (left, right):
        m.tri(pt(side,0.,start), pt(side,0.,far), pt(side,ENTRY_LANDING,far), ENTRY_STONE)
    apron = plan(left, start, foot_x+walk_offset, start+1.55)
    m.slab(apron, .009, (177,148,132), 38, lambda x, z: (0., 0.))
    # Reuse the constant-height polygon supports used by other district ramps.
    # Midpoint sampling keeps the runner within 17 mm of the visible plane.
    for i in range(16):
        a, b = start - length*i/16, start - length*(i+1)/16
        block(plan(left, b, right, a), ENTRY_LANDING*(i+.5)/16)

    def ramp_floor(x, z):
        _, across = _approach_axes(x, z, faces_south)
        return ENTRY_LANDING*(start-across)/length

    for side in (left+.015, right-.015):
        _approach_rail(m, block, xz(side,start), xz(side,far), 0., ENTRY_LANDING, ramp_floor)


def build_facade(m, p, key, t, base, eave, *, roads=(), block=None):
    """Replace the whole ground-level parent in the outer builder."""
    if str(key) != OSM_ID or base != 0 or p.is_empty:
        return False
    p = orient(p, sign=-1)
    approaches = []
    if block is not None:
        for step_id, anchor, width, faces_south, walk_offset in APPROACHES:
            mapped = _mapped_steps(roads, p, step_id, anchor, faces_south)
            if mapped:
                approaches.append((anchor, mapped, width, faces_south, walk_offset))
    _perimeter(m, p, tuple(_recesses(m, p, {anchor for anchor, *_ in approaches})))
    for _, mapped, width, faces_south, walk_offset in approaches:
        _build_approach(m, p, mapped, width, faces_south, walk_offset, block)

    # The white centre rises from the terraces above the canal entrance.
    # Setbacks and roof slabs stay within the mapped outer wall and courtyard.
    x0, z0, x1, z1 = p.bounds
    spine = box(x1-24., z0, x1, z1)
    wing = box(x0, z1-20., x1, z1)
    attic = p.buffer(-.75, join_style='mitre').intersection(spine.union(wing))
    crown = attic.intersection(box(x1-18., z0+38., x1-3.6, z0+58.))
    for shell, upper, height in ((p, attic, EAVE), (attic, crown, 13.8)):
        for part in _polygons(shell.difference(upper)):
            m.slab(part, height, ROOF)
    for part in _polygons(crown):
        m.slab(part, 16.2, ROOF)
    _attic(m, attic, EAVE, 13.8)
    _attic(m, crown, 13.8, 16.2)
    return True
