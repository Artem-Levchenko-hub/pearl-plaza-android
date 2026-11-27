"""Mapped west approach, service verge and narrow canal beside Pearl Plaza.

OSM source: sector.osm, with the same east/up/south metre coordinates as bake.py.
Water is deliberately absent above the two mapped culverts.  Material 11 takes
world-metre (x, z) UVs and should remain opaque; there is no transparent overlay.
The west elevation, sign rack and steel roof are visible from Grishchenko
Street in the 2026 panorama. OSM fixes the substation and roof plans; sizes
of the door-like panels, folded steel sections and rack members are estimates.
"""
import math

import mapbox_earcut
import numpy as np
from shapely.geometry import LineString, Point, box
from shapely.ops import unary_union


REGION = box(-249, 327, -153, 499)
WATER_MATERIAL = 11
_GROUND = (-340.0, 170.0, 560.0, 480.0)


def _polys(geometry):
    if geometry.is_empty:
        return
    if geometry.geom_type == 'Polygon':
        yield geometry
    else:
        for child in getattr(geometry, 'geoms', ()):
            yield from _polys(child)


def _lines(geometry):
    if geometry.is_empty:
        return
    if geometry.geom_type == 'LineString':
        yield geometry
    else:
        for child in getattr(geometry, 'geoms', ()):
            yield from _lines(child)


def _triangulate(poly):
    rings = [list(r.coords)[:-1] for r in (poly.exterior, *poly.interiors)]
    points = np.asarray([v for ring in rings for v in ring], dtype=np.float64)
    ends = np.cumsum([len(r) for r in rings], dtype=np.uint32)
    if len(points) < 3:
        return
    for ids in mapbox_earcut.triangulate_float64(points, ends).reshape(-1, 3):
        yield [points[i] for i in ids]


def _ground_slab(m, geometry, height):
    """Lift existing mapped paving/turf without losing the ground atlas detail."""
    x0, z0, width, depth = _GROUND
    for poly in _polys(geometry):
        for points in _triangulate(poly):
            vertices = [(float(x), height, float(z)) for x, z in points]
            uv = [((x - x0) / width, (z - z0) / depth) for x, _, z in vertices]
            m.tri(*vertices, (255, 255, 255), 1, uv)


def _bank(m, water):
    """A shallow grassy earth lip, rather than an invented concrete embankment."""
    outer = water.buffer(.70, quad_segs=1, join_style=2).intersection(REGION)
    for band in _polys(outer.difference(water)):
        for points in _triangulate(band):
            vertices = []
            for x, z in points:
                rise = min(1.0, water.distance(Point(x, z)) / .70)
                vertices.append((float(x), .031 + .105 * rise, float(z)))
            m.tri(*vertices, (125, 137, 92))
    # The thin, darker wet margin follows the real water outline.
    edge = water.buffer(.09, quad_segs=1, join_style=2).difference(water)
    for band in _polys(edge.intersection(REGION)):
        m.slab(band, .035, (94, 111, 81))


def _beam(m, a, b, thickness, color):
    a, b = np.asarray(a, dtype=float), np.asarray(b, dtype=float)
    axis = b - a
    axis /= max(float(np.linalg.norm(axis)), .001)
    side = np.cross(axis, (0.0, 1.0, 0.0))
    if np.linalg.norm(side) < .001:
        side = np.cross(axis, (1.0, 0.0, 0.0))
    side = side / np.linalg.norm(side) * thickness * .5
    other = np.cross(axis, side)
    corners = (side + other, side - other, -side - other, -side + other)
    for i in range(4):
        j = (i + 1) % 4
        m.quad(a + corners[i], a + corners[j], b + corners[j], b + corners[i], color)
    m.quad(*(a + v for v in reversed(corners)), color)
    m.quad(*(b + v for v in corners), color)


def _open_gate(m, x, z, dx, dz, block, shade):
    """A mapped lift gate shown raised, leaving the route underneath clear."""
    pivot = np.asarray((x, 1.02, z), dtype=float)
    m.box(x, .015, z, .60, .12, .65, (165, 164, 150))
    m.box(x, .135, z, .39, .90, .43, (196, 192, 170))
    m.box(x, .99, z, .44, .095, .47, (94, 100, 91))
    end = pivot + np.asarray((dx * 1.22, 3.58, dz * 1.22))
    for index in range(8):
        a = pivot + (end - pivot) * (index / 8)
        b = pivot + (end - pivot) * ((index + 1) / 8)
        _beam(m, a, b, .075, (207, 205, 187) if index % 2 else (163, 66, 47))
    m.box(x - dz * .226, .72, z + dx * .226, .09, .14, .09, (93, 113, 83))
    block(box(x - .25, z - .26, x + .25, z + .26))
    shade(box(x - .32, z - .31, x + .55, z + .35), 53)


def _drain(m, x, z, along_z=True):
    # A small inset shoulder drain, kept out of the centre of the walking route.
    width, depth = (.31, .60) if along_z else (.60, .31)
    m.box(x, .034, z, width, .025, depth, (64, 72, 69))
    for offset in (-.22, -.11, 0, .11, .22):
        if along_z:
            m.box(x, .059, z + offset, width - .025, .018, .033, (137, 143, 133))
        else:
            m.box(x + offset, .059, z, .033, .018, depth - .025, (137, 143, 133))


def _closed_vehicle_gate(m, block, shade):
    # Node 3511837870 is mapped as blocked, with motor vehicles prohibited.
    # The barrier is east of the separate continuous north-south footway.
    x, za, zb = -184.39, 490.75, 486.08
    m.box(x, .015, za, .55, .10, .58, (165, 164, 150))
    m.box(x, .115, za, .36, .93, .40, (185, 183, 163))
    m.box(x, .015, zb, .12, .92, .12, (111, 125, 116))
    for index in range(8):
        a = (x, .98, za + (zb - za) * index / 8)
        b = (x, .98, za + (zb - za) * (index + 1) / 8)
        _beam(m, a, b, .075, (207, 205, 187) if index % 2 else (163, 66, 47))
    block(box(x - .24, za - .25, x + .24, za + .25))
    block(LineString(((x, za), (x, zb))).buffer(.065, cap_style=2))
    shade(LineString(((x, za), (x, zb))).buffer(.10, cap_style=2), 44)


def substation(m, footprint, key, height):
    """Build the separate OSM utility shell in place of the generic building."""
    if key != '236510902':
        return False
    ring = list(footprint.exterior.coords)
    edges = list(zip(ring, ring[1:]))
    west = min(edges, key=lambda edge: edge[0][0] + edge[1][0])
    south = max(edges, key=lambda edge: edge[0][1] + edge[1][1])
    concrete = (177, 181, 165)
    recess = .082
    m.walls(footprint, .02, .30, (117, 128, 119), 20)
    for edge in edges:
        a, b = edge
        if (edge == west and a[1] > b[1]) or (edge == south and a[0] > b[0]):
            a, b = b, a
        length = math.dist(a, b)

        dx, dz = (b[0]-a[0])/length, (b[1]-a[1])/length

        def point(station, y, depth=0.):
            return a[0] + dx*station + dz*depth, y, a[1] + dz*station - dx*depth

        def panel(left, right, low, high, color, material=20, depth=0.):
            m.quad(point(left,low,depth),point(right,low,depth),
                   point(right,high,depth),point(left,high,depth),color,material,
                   [(left,low),(right,low),(right,high),(left,high)])

        if edge == south:
            left, right = (length-3.10)*.5, (length+3.10)*.5
            sill, head = .42, 1.62
            panel(0,left,.30,height,concrete)
            panel(right,length,.30,height,concrete)
            panel(left,right,.30,sill,concrete)
            panel(left,right,head,height,concrete)
            # Reuse the service-panel recess estimate within the existing opening.
            panel(left,right,sill,head,(68,85,80),0,recess)
            opening = ((left,sill),(right,sill),(right,head),(left,head))
            for (s, y), (t, h) in zip(opening, opening[1:] + opening[:1]):
                m.quad(point(s,y),point(t,h),point(t,h,recess),point(s,y,recess),
                       (130,140,127))
            for i in range(10):
                low = sill+i*.12
                lip = low+.014
                panel(left,right,low,lip,(137,150,134),0)
                m.quad(point(left,lip),point(right,lip),point(right,low+.035,recess),
                       point(left,low+.035,recess),(122,140,128))
                m.quad(point(right,low),point(left,low),point(left,low+.020,recess),
                       point(right,low+.020,recess),(102,117,108))
            continue
        if edge != west:
            panel(0,length,.30,height,concrete)
            continue
        # Project the four visible blue-grey fields onto the surveyed west face.
        # The photograph does not resolve their locks or access, so all stay shut.
        sill, head, depth = .39, min(2.88, height-.40), recess
        reveal, frame = (139, 149, 148), (70, 82, 86)
        cursor = 0.
        for left, right, steel in ((2.80, 5.20, (113,128,136)),
                                   (6.60, 9.00, (122,131,136)),
                                   (10.30,12.70, (111,124,131)),
                                   (14.20,16.50, (104,119,127))):
            panel(cursor,left,.30,height,concrete)
            panel(left,right,.30,sill,concrete)
            panel(left,right,head,height,concrete)
            for y in (sill, head):
                m.quad(point(left,y),point(right,y),point(right,y,depth),point(left,y,depth),reveal)
            for edge_at in (left, right):
                m.quad(point(edge_at,sill),point(edge_at,sill,depth),
                       point(edge_at,head,depth),point(edge_at,head),reveal)
            panel(left,right,sill,sill+.065,frame,0,depth)
            panel(left,right,head-.065,head,frame,0,depth)
            mid = (left+right)*.5
            for start, end, color in ((left,left+.065,frame), (left+.065,mid-.022,steel),
                                      (mid-.022,mid+.022,frame), (mid+.022,right-.065,steel),
                                      (right-.065,right,frame)):
                panel(start,end,sill+.065,head-.065,color,0,depth)
            cursor = right
        panel(cursor,length,.30,height,concrete)
        _beam(m, point(.15,height-.16,-.035),point(length-.15,height-.16,-.035),
              .088,(91,103,104))
    m.walls(footprint,height,height+.12,(128,134,126))
    m.slab(footprint,height+.12,(151,155,143))
    return True


def _drive_canopy(m, footprint, block):
    """Mapped western entry roof. Eaves and steel sections are estimated."""
    x0,z0,x1,z1 = footprint.bounds

    def y(x):
        return 3.85-.56*(x-x0)/(x1-x0)

    for triangle in _triangulate(footprint):
        top = [(x,y(x)+.12,z) for x,z in triangle]
        bottom = [(x,y(x),z) for x,z in triangle]
        m.tri(*top,(154,160,155))
        m.tri(*reversed(bottom),(117,126,124))
    ring = list(footprint.exterior.coords)
    for (ax,az),(bx,bz) in zip(ring,ring[1:]):
        m.quad((ax,y(ax),az),(bx,y(bx),bz),(bx,y(bx)+.12,bz),(ax,y(ax)+.12,az),
               (100,109,107))
    inset = footprint.buffer(-.40,join_style='mitre')
    for x in (x0+.65,x1-.65):
        for z in (z0+.65,z1-.65):
            if inset.covers(Point(x,z)):
                post = box(x-.09,z-.09,x+.09,z+.09)
                corners = list(post.exterior.coords)
                for (ax,az),(bx,bz) in zip(corners,corners[1:]):
                    m.quad((ax,0.,az),(bx,0.,bz),(bx,y(bx),bz),(ax,y(ax),az),
                           (108,118,116))
                block(post)
    # The open eaves expose the longitudinal girders and lighter steel purlins.
    # These members leave the original lane and its ground contacts unchanged.
    for z in (z0+.70, z1-.70):
        _beam(m, (x0+.45,y(x0+.45)-.095,z), (x1-.45,y(x1-.45)-.095,z),
              .22,(92,106,105))
    for i in range(1, 8):
        x = x0+(x1-x0)*i/8
        _beam(m, (x,y(x)-.042,z0+.34), (x,y(x)-.042,z1-.34),
              .124,(128,139,138))


def _sign_rack(m, footprint):
    # The 79.49 degree panorama places the frame just south of the NW turn.
    start, end = 380.9, 396.7
    anchors = [footprint.boundary.intersection(LineString(((-155., z), (-153.8, z))))
               for z in (start, end)]
    if any(anchor.geom_type != 'Point' for anchor in anchors):
        return
    x0, x1 = (anchor.x for anchor in anchors)

    def point(station, y, standoff):
        fraction = (station-start)/(end-start)
        return x0+(x1-x0)*fraction-standoff, y, station

    uprights = (97, 102, 98)
    for i in range(11):
        z = start+(end-start)*i/10
        _beam(m, point(z,3.96,.18), point(z,15.24,.18), .067, uprights)
        if i % 2 == 0:
            for y in (4.27, 9.72, 14.96):
                _beam(m, point(z,y,-.028),point(z,y,.18),.054,uprights)
    for y in (4.20,4.81,5.42,6.03,6.64,7.25,7.86,8.47,9.70,10.95,12.22,13.49):
        _beam(m, point(start,y,.232),point(end,y,.232),.049,(106,110,100))


def decorate(m, areas, roads, block, shade, plaque):
    """Add <3k triangles; mapped vehicle gates leave the west footway open."""
    before = sum(len(part) // 72 for part in m.parts.values())
    water_parts = []
    for tags, poly, key in areas:
        if tags.get('natural') != 'water' or not poly.intersects(REGION):
            continue
        for clipped in _polys(poly.intersection(REGION)):
            water_parts.append(clipped)
            _bank(m, clipped)
            m.slab(clipped, .028, (72, 112, 113), WATER_MATERIAL)

    # The west route and drive use the original OSM surfaces and widths.
    # No new transverse kerbs are introduced at their junctions.
    paving = []
    for foot, tags, line, poly, width in roads:
        if not poly.intersects(REGION) or not foot:
            continue
        if tags.get('highway') == 'steps':
            continue
        paving.append(poly.intersection(REGION))
    drives = unary_union([poly for foot, _, _, poly, _ in roads if not foot])
    if paving:
        walk = unary_union(paving).difference(drives)
        _ground_slab(m, walk, .023)
        block(walk, .023)

    # Real landscaped islands flanking the asphalt west walk and parking aisle.
    # Kerbs follow original outlines, including where an island crosses REGION.
    islands = {'346257394', '1002995421', '1002995422', '1002995423',
               '1002995424', '1002995425', '1002995426'}
    for tags, poly, key in areas:
        if str(key) not in islands or not poly.intersects(REGION):
            continue
        # Close the curb at the paving level around the western approach island.
        bottom = 0. if str(key) == '1002995426' else .008
        for edge in _lines(poly.boundary.intersection(REGION)):
            strip = edge.buffer(.075, cap_style=2, join_style=2).intersection(REGION).difference(drives)
            for kerb in _polys(strip):
                m.walls(kerb, bottom, .135, (181, 183, 165))
                m.slab(kerb, .135, (199, 199, 181))
                block(kerb, .135)
        bed = poly.buffer(-.085).intersection(REGION).difference(drives)
        _ground_slab(m, bed, .116)
        block(bed, .116)

    # Drain covers and road-edge wear make the mapped west service lane readable.
    for z in (419.4, 441.8, 459.4):
        _drain(m, -174.68, z)
    _drain(m, -183.62, 458.4)
    for z, length in ((419.0, 1.1), (438.2, 1.7), (452.1, .85)):
        m.box(-174.49, .009, z, .15, .007, length, (136, 137, 121))

    for tags, poly, key in areas:
        if key == '1002995427' and tags.get('building') == 'roof':
            _drive_canopy(m, poly, block)
        elif key == '168301122':
            _sign_rack(m, poly)

    # OSM lift_gate nodes 3514600158 and 1531255674 are shown raised.
    _open_gate(m, -175.15, 466.98, 1, 0, block, shade)
    _open_gate(m, -215.37, 482.14, 0, -1, block, shade)
    _closed_vehicle_gate(m, block, shade)

    # Sparse bank growth uses the existing alpha-tested foliage atlas.  It stays
    # in the canal's mapped grass verge, well outside the playable west footpath.
    for i, z in enumerate((409.6, 422.9, 438.3, 454.7)):
        x = -211.30 - (i % 2) * .18
        for angle in (.35, 1.92):
            dx, dz = math.cos(angle) * .46, math.sin(angle) * .46
            m.quad((x - dx, .10, z - dz), (x + dx, .10, z + dz),
                   (x + dx, .74, z + dz), (x - dx, .74, z - dz),
                   (214, 220, 178), 10,
                   ((.502, .997), (.998, .997), (.998, .003), (.502, .003)))

    after = sum(len(part) // 72 for part in m.parts.values())
    return {'triangles': after - before, 'water_areas': len(water_parts)}
