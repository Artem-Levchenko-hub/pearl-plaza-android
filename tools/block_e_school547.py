"""Street exterior of school No. 547, Admirala Konovalova 6k2.

OSM relation 4100384 (outer 307078731 and 995914616, inner 307078729)
defines the shell and open courtyard. Way 995914617 joins the west service
drive and the courtyard. outer_district owns its collision cut and floor.
https://www.openstreetmap.org/relation/4100384
https://www.openstreetmap.org/way/995914617

The opening report describes a three-storey school, while OSM tags four
levels. The Northwestern Federal District construction catalogue, p. 38,
and 78.ru's 2022 exterior photograph show warm light walls, terracotta
cladding, divided grey glazing and a canopy with yellow lettering.
https://bpearl.net/press-centr/novosti/baltiyskaya-zhemchuzhina-pozdravila-uchenikov-novoy-shkoly-547-s-1-sentyabrya/
https://gsomurman.ru/files/news/2015-10-08/Первое%20издание%20Каталога%20объектов%202013-2014.pdf#page=38
https://static.78.ru/images/uploads/1657635020324.jpg
Esri World Imagery shows the stepped roof and the southeast glass skylight.
https://www.arcgis.com/apps/mapviewer/index.html?basemap=satellite&center=30.15275,59.85151&level=19

The entrance is placed by the east approach (OSM 530097424). Roof heights,
window spacing, entrance dimensions and passage finishes are estimates.
Photographs informed the geometry and palette. The mesh uses project materials.
"""
from itertools import groupby
import math

from shapely import get_parts
from shapely.geometry import LineString, Point, box
from shapely.geometry.polygon import orient
from shapely.ops import unary_union


OSM_ID = 'r4100384'
PARCEL_ID = '172136324'
PARAPET = 12.55
TOWER_TOP = 14.10

SAND = (202, 187, 164)
COURT_SAND = (186, 176, 158)
# Material 16 selects granite below red .43 after directional shading.
STONE = (118, 120, 115)
RUSSET = (146, 91, 75)
TERRACOTTA = (156, 106, 89)
PALE_BAND = (180, 143, 115)
SILL = (162, 160, 145)
CAP = (177, 180, 172)
ROOF = (112, 119, 116)
FRAME = (121, 121, 113)
WHITE = (255, 255, 255)
ENTRY_GLASS = (119, 128, 130)
ENTRY_FRAME = (77, 82, 83)
ENTRY_GLAZING = 26
WINDOW_GLAZING = 39
WINDOW_SWATCHES = (0, 1, 4, 5, 6)
GRANITE = 16
PANELS = 28

BAY = 7.45
TOWER = (38.2, 43.9)
ENTRY = (68.15, 76.55)
PASSAGE = (54.10, 59.55)
STOREY_WINDOWS = ((1.54, 3.11), (5.09, 7.50), (9.06, 11.31))

# A compact sign on the canopy fascia. Each row partitions that face.
NUMBER = (
    '111 101 111',
    '100 101 001',
    '111 111 010',
    '001 001 010',
    '111 001 010',
)


def _passage_wall(quad, left, right, length, top):
    quad(left, right, 0, .46, STONE, GRANITE)
    quad(left, right, .46, 1.33, (147, 112, 98), PANELS)
    quad(left, right, 1.33, 2.66, (162, 157, 142))
    quad(left, right, 2.80, 2.96, (162, 157, 142))
    quad(left, right, 2.96, top, (130, 128, 117))
    # Flush fixtures occupy small apertures between continuous concrete bands.
    count = max(1, round(length / 4.6))
    cursor = left
    for n in range(count):
        center = left + (right - left) * (n + .5) / count
        half = min(.31, (right - left) / (count * 4))
        quad(cursor, center - half, 2.66, 2.80, (162, 157, 142))
        quad(center - half, center + half, 2.66, 2.80, (201, 196, 168), recess=.03)
        cursor = center + half
    quad(cursor, right, 2.66, 2.80, (162, 157, 142))


def _entrance_glazing(quad, left, right, facing):
    # Keep the existing aperture and the five-by-two division. The grey panes
    # use the lower-reflection glazing already used elsewhere in the district.
    bottom, top, recess = .12, 3.13, .16
    aperture = (left, right, bottom, top)
    half_frame = .029
    transom = (bottom+top)/2
    rails = [(bottom, bottom+half_frame), (transom-half_frame, transom+half_frame),
             (top-half_frame, top)]
    stiles = [(left, left+half_frame)]
    for col in range(1, 5):
        x = left+col*(right-left)/5
        stiles.append((x-half_frame, x+half_frame))
    stiles.append((right-half_frame, right))
    for low, high in rails:
        quad(left, right, low, high, ENTRY_FRAME, recess=recess, reveal_bounds=aperture)
    for (_, low), (high, _) in zip(rails, rails[1:]):
        for l, r in stiles:
            quad(l, r, low, high, ENTRY_FRAME, recess=recess, reveal_bounds=aperture)
        for (_, l), (r, _) in zip(stiles, stiles[1:]):
            quad(l, r, low, high, ENTRY_GLASS, ENTRY_GLAZING, recess=recess,
                 texture=(facing, 0., 0.), reveal_bounds=aperture)


def _wall(mesh, a, b, low, high, bounds, east, courtyard, parent_edge, is_reveal):
    """Emit one oriented wall and replace its openings with inset panes."""
    length = math.dist(a, b)
    if length < .006:
        return
    ux, uz = (b[0]-a[0])/length, (b[1]-a[1])/length
    axis = 0 if abs(ux) > abs(uz) else 1
    origin = bounds[axis]
    direction = (ux, uz)[axis]
    u0, u1 = a[axis]-origin, b[axis]-origin
    umin, umax = sorted((u0, u1))

    def position(u, y, inset):
        distance = (u-u0)/direction
        return (a[0] + ux*distance + uz*inset, y,
                a[1] + uz*distance - ux*inset)

    def quad(left, right, bottom, top, color, material=0, *, recess=0., texture=None,
             reveal_bounds=None):
        l, r = max(umin, left), min(umax, right)
        lo, hi = max(low, bottom), min(high, top)
        if r-l <= .00002 or hi-lo <= .00002:
            return
        u, v = (l, r) if direction > 0 else (r, l)
        corners = ((u, lo), (v, lo), (v, hi), (u, hi))
        inset = tuple(position(s, y, recess) for s, y in corners)
        uv = corners
        if texture is not None:
            sample, width, height = texture
            uv = [(sample + width*(s-left)/(right-left),
                   height*(y-bottom)/(top-bottom)) for s, y in corners]
        mesh.quad(*inset, color, material, uv)
        if recess:
            face = tuple(position(s, y, 0.) for s, y in corners)
            outer_l, outer_r, outer_low, outer_high = reveal_bounds or (left, right, bottom, top)
            limits = (lo == outer_low, v in (outer_l, outer_r), hi == outer_high, u in (outer_l, outer_r))
            for i, visible in enumerate(limits):
                if visible:
                    j = (i+1) % 4
                    mesh.quad(face[i], face[j], inset[j], inset[i], SILL if i == 0 else FRAME)

    if is_reveal:
        _passage_wall(quad, umin, umax, length, high)
        return

    x0, z0, _, _ = bounds
    x, z = (a[0]+b[0])*.5, (a[1]+b[1])*.5
    west_wall = not courtyard and axis == 1 and abs(x-x0) < .05
    east_wall = not courtyard and axis == 1 and abs(x-east) < .05
    north_wall = not courtyard and axis == 0 and abs(z-z0) < .05
    courtyard_mouth = courtyard and axis == 1 and uz < -.9
    zones = []
    if west_wall or east_wall:
        zones.append((*TOWER, 'tower'))
    if west_wall or courtyard_mouth:
        zones.append((*PASSAGE, 'passage'))
    if east_wall:
        zones.append((*ENTRY, 'entry'))

    # Use the original OSM edge to lay out complete windows. The clipped
    # ground floor and raised shell then agree where they meet.
    edge_lo, edge_hi = sorted(v[axis]-origin for v in parent_edge)
    breaks = sorted((edge_lo, edge_hi, *(v for l, r, _ in zones for v in (l, r)
                                         if edge_lo < v < edge_hi)))
    field = COURT_SAND if courtyard else SAND
    for left, right in zip(breaks, breaks[1:]):
        if right <= umin or left >= umax:
            continue
        midpoint = (left+right)*.5
        zone = next((name for l, r, name in zones if l < midpoint < r), '')
        color = TERRACOTTA if zone == 'tower' else field
        material = PANELS if zone == 'tower' else 0
        quad(left, right, PARAPET-.12, PARAPET, CAP)

        if zone == 'entry':
            door_left, door_right = left+1.15, right-1.15
            for l, r in ((left, door_left), (door_right, right)):
                quad(l, r, 0, .45, STONE, GRANITE)
                quad(l, r, .45, 3.20, RUSSET, PANELS)
            quad(door_left, door_right, 0, .12, STONE, GRANITE)
            _entrance_glazing(quad, door_left, door_right, math.atan2(ux, -uz))
            quad(door_left, door_right, 3.13, 3.20, RUSSET, PANELS)
            band_top = 3.20
        else:
            quad(left, right, 0, .45, STONE, GRANITE)
            if zone == 'passage':
                quad(left, right, .45, 3.53, RUSSET, PANELS)
                band_top = 3.53
            else:
                quad(left, right, .45, 1.34, RUSSET, PANELS)
                quad(left, right, 1.34, 1.54, PALE_BAND, PANELS)
                band_top = STOREY_WINDOWS[0][1]
        quad(left, right, band_top, 5.09, color, material)
        quad(left, right, 7.50, 9.06, color, material)
        quad(left, right, 11.31, PARAPET-.12, color, material)

        for level, (bottom, top) in enumerate(STOREY_WINDOWS):
            if not low < top or not high > bottom:
                continue
            if level == 0 and zone in ('entry', 'passage'):
                continue
            openings = []
            if zone == 'tower':
                center = (TOWER[0]+TOWER[1])*.5
                openings.append((center-.60, center+.60, 6))
            else:
                if level == 2 and (east_wall or north_wall):
                    layout = ((.94, 1.72), (2.02, 2.81), (4.73, 5.53))
                elif north_wall and level == 0:
                    layout = ((.80, 4.73),)
                else:
                    layout = ((.80, 4.40), (5.17, 6.20))
                for bay in range(math.floor(left/BAY), math.ceil(right/BAY)):
                    offset = bay*BAY
                    sample = WINDOW_SWATCHES[(bay+level) % len(WINDOW_SWATCHES)]
                    openings.extend((offset+l, offset+r, sample) for l, r in layout)
            cursor = left
            for l, r, sample in openings:
                if l < left+.18 or r > right-.18:
                    continue
                quad(cursor, l, bottom, top, color, material)
                depth = .155 if level == 0 and not north_wall else 0.
                quad(l, r, bottom, top, WHITE, WINDOW_GLAZING, recess=depth,
                     texture=(sample+.006, .988, 1.))
                cursor = r
            quad(cursor, right, bottom, top, color, material)


def _entrance_fascia(mesh, x, z0):
    """The shallow canopy has a free underside and no posts in the approach."""
    left, right = (z0+offset for offset in ENTRY)
    front = x + 2.30
    bottom, top = 3.26, 3.84
    mesh.quad((x, bottom, left), (front, bottom, left),
              (front, bottom, right), (x, bottom, right), (122, 116, 102))
    mesh.quad((x, top, right), (front, top, right),
              (front, top, left), (x, top, left), ROOF)
    mesh.quad((x, bottom, left), (x, top, left),
              (front, top, left), (front, bottom, left), SAND)
    mesh.quad((front, bottom, right), (front, top, right),
              (x, top, right), (x, bottom, right), SAND)

    # Inset pilasters stay inside the existing building collision.
    for z in (left + 1.37, right - 1.37):
        mesh.box(x-.055, .121, z, .08, 3.015, .23, RUSSET)
        mesh.box(x+.88, bottom-.073, z, .23, .084, .21, FRAME)
        mesh.box(x+.88, bottom-.095, z, .18, .027, .165, (229, 220, 190))

    def face(l, r, lo, hi, color):
        mesh.quad((front, lo, r), (front, lo, l),
                  (front, hi, l), (front, hi, r), color)

    step = .071
    sign_left = (left+right-len(NUMBER[0])*step)*.5
    sign_top = top-.080
    sign_bottom = sign_top-len(NUMBER)*step
    face(left, right, sign_top, top, SAND)
    face(left, right, bottom, sign_bottom, SAND)
    sign_right = sign_left+len(NUMBER[0])*step
    face(left, sign_left, sign_bottom, sign_top, SAND)
    face(sign_right, right, sign_bottom, sign_top, SAND)
    for row, glyphs in enumerate(NUMBER):
        hi = sign_top-row*step
        lo = hi-step
        cursor = sign_left
        for filled, pixels in groupby(pixel == '1' for pixel in reversed(glyphs)):
            end = cursor + step*sum(1 for _ in pixels)
            face(cursor, end, lo, hi, (220, 190, 95) if filled else SAND)
            cursor = end


def _roof(mesh, poly, east):
    x0, z0, x1, z1 = poly.bounds
    south = z0+TOWER[1]
    north = z0+TOWER[0]
    masses = (
        (poly.intersection(box(x0-.02, north, x0+7.6, south)), TOWER_TOP, TERRACOTTA),
        (poly.intersection(box(east-7.6, north, east+.02, south)), TOWER_TOP, TERRACOTTA),
        (box(x0+17.0, z0+17.8, x0+61.1, z0+35.5), PARAPET+1.22, (164, 158, 143)),
    )
    skylight = orient(box(x1-19.2, z1-14.7, x1-9.6, z1-5.9), sign=-1)
    flat = poly.difference(unary_union([skylight, *(piece for piece, _, _ in masses)]))
    mesh.slab(flat, PARAPET, ROOF)
    for piece, top, color in masses:
        mesh.walls(orient(piece, sign=-1), PARAPET, top-.12, color, PANELS)
        mesh.walls(orient(piece, sign=-1), top-.12, top, CAP)
        mesh.slab(piece, top, ROOF)
    sill = PARAPET+.24
    mesh.walls(skylight, PARAPET, sill, CAP)
    center = skylight.centroid
    corners = list(skylight.exterior.coords)
    for a, b in zip(corners, corners[1:]):
        length = math.dist(a, b)
        nx, nz = (a[1]-b[1])/length, (b[0]-a[0])/length
        run = abs(nx*(center.x-a[0]) + nz*(center.y-a[1]))
        # Reflective material takes the direction and vertical component of
        # the face normal in its UVs.
        reflection = (math.atan2(nz, nx), run/math.hypot(run, TOWER_TOP-sill))
        mesh.tri((a[0], sill, a[1]), (b[0], sill, b[1]),
                 (center.x, TOWER_TOP, center.y), (126, 149, 155), 26, [reflection]*3)


def _passage_ceiling(mesh, footprint, height, passage):
    color = (108, 106, 96)
    exposed = footprint.intersection(passage) if passage is not None else None
    if exposed is None or exposed.area == 0.:
        mesh.slab(footprint, height, color)
        return

    # The modeled opening gets daylight at both ends. Keep the original
    # ceiling and its facade joins at the mouths.
    x0, z0, x1, z1 = exposed.bounds
    span = x1-x0
    stops = ((.07,1.), (.24,.89), (.44,.76), (.56,.76), (.76,.89), (.93,1.))
    shaded = exposed.intersection(box(x0+span*stops[0][0], z0, x0+span*stops[-1][0], z1))
    for solid in get_parts(footprint.difference(shaded)):
        if solid.geom_type == 'Polygon':
            mesh.slab(solid, height, color)

    for (t0, light0), (t1, light1) in zip(stops, stops[1:]):
        left, right = x0+span*t0, x0+span*t1

        def fade(x, y, z):
            return light0 + (light1-light0)*(x-left)/(right-left)

        band = exposed.intersection(box(left, z0, right, z1))
        for piece in get_parts(band):
            if piece.geom_type == 'Polygon':
                mesh.slab(piece, height, color, light_scale=fade)


def build_facade(m, p, key, tags, base, eave, *, whole=None, passage=None):
    """Handle the shell and its clipped base via the existing passage hook."""
    if key != OSM_ID or p.is_empty or p.geom_type != 'Polygon':
        return False
    poly = orient(p, sign=-1)
    footprint = poly if whole is None else orient(whole, sign=-1)
    bounds = footprint.bounds
    z0 = bounds[1]
    east = max(x for x, z in footprint.exterior.coords if abs(z-z0) < .01)
    top = PARAPET if whole is None else min(eave, PARAPET)
    original_edges = []
    if whole is not None:
        for index, ring in enumerate((footprint.exterior, *footprint.interiors)):
            coords = list(ring.coords)
            original_edges.extend((a, b, LineString((a, b)), index > 0)
                                  for a, b in zip(coords, coords[1:]))
    for index, ring in enumerate((poly.exterior, *poly.interiors)):
        points = list(ring.coords)
        for a, b in zip(points, points[1:]):
            # The passage opens the original interior ring into the base's
            # exterior ring, so classify faces by the unclipped ring itself.
            if whole is None:
                edge, courtyard = (a, b), index > 0
            else:
                mid = Point((a[0]+b[0])*.5, (a[1]+b[1])*.5)
                original = next((item for item in original_edges
                                 if item[2].distance(mid) < .005), None)
                edge, courtyard = (None, False) if original is None else (original[:2], original[3])
            _wall(m, a, b, base, top, bounds, east, courtyard,
                  (a, b) if edge is None else edge, edge is None)
    if whole is None:
        if base > .01:
            # This shared soffit closes the raised shell; the terrain owns
            # the passage floor and the courtyard stays open above it.
            _passage_ceiling(m, poly, base, passage)
        _entrance_fascia(m, east, z0)
        _roof(m, poly, east)
    return True
