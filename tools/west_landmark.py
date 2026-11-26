"""Pearl Premiere, Petergofskoye Shosse 53, OSM relation 3389562.

Three surveyed OSM parts define the podium and the occupied wings. The
developer's photos show a dark base, off-white ceramic piers, broad glass
loggias, repeated open balconies in the courtyard and set-back roof
structures. The balconies' bay positions, rail sections and depths are
estimates. Domavspb documents the section heights.
References:
https://bpearl.net/zhilye-kompleksy/zhemchuzhnaya-premiera/
https://fotoload.ru/fotoset/105739/?fid=1918717
https://www.gcn-spb.ru/kvartiry/details.php?id=819088&t=flat
"""
import math

from shapely.geometry import LineString, Point, Polygon, box
from shapely.geometry.polygon import orient
from shapely.ops import polygonize, unary_union


OSM_ID = 'r3389562'
PARTS = {
    'south': ('137033231', '252713280'),                    # relation 3389563
    'north': ('137033232', '252713277'),                    # relation 3389564
    'podium': ('137033232', '252713279', '139724992',
               '137033231', '252713278'),                   # relation 3389565
}
CREAM = (232, 229, 220)
TILE = (214, 212, 204)
STONE = (89, 79, 78)
REVEAL = (62, 65, 65)
METAL = (143, 149, 147)
ROOF = (141, 144, 137)
PODIUM = 3.82
FLOOR = 3.10
BASE = 6.50
# Approximate bay locations on the surveyed north and south courtyard faces.
COURTYARD_LOGGIAS = (Point(-243.05, 450.), Point(-307.28, 464.658))


def _pieces(shape):
    if shape.geom_type == 'Polygon' and shape.area > .01:
        yield orient(shape, sign=1)
    else:
        for part in getattr(shape, 'geoms', ()):
            yield from _pieces(part)


def volume_parts(ways):
    parts = {name: next(iter(polygonize([LineString(ways[k][1]) for k in keys])))
             for name, keys in PARTS.items()}
    # The low south L and the taller northern U have distinct surveyed outlines.
    # The 17/15 storey crowns face the school. The canal-side elevation to their
    # east drops in steps to the open end of the one-storey podium.
    remaining = parts['north']
    groups = [(parts['south'], 8)]
    for zone, levels in ((box(-330, 355, -284, 399), 17),
                         (box(-330, 355, -260.8, 431), 15),
                         (box(-261, 355, -210, 401), 13),
                         (box(-261, 400, -210, 426), 11)):
        portion = remaining.intersection(zone)
        groups.extend((p, levels) for p in _pieces(portion))
        remaining = remaining.difference(zone)
    groups.extend((p, 8) for p in _pieces(remaining))
    return orient(parts['podium'], sign=1), [(orient(p, sign=1), n) for p, n in groups]


def _edge(a, b):
    length = math.dist(a, b)
    ux, uz = (b[0] - a[0]) / length, (b[1] - a[1]) / length

    def point(s, y, offset=0.):
        return (a[0] + ux*s + uz*offset, y, a[1] + uz*s - ux*offset)

    return length, point


def _face(m, point, lo, hi, left, right, depth, color, material=0, sample=None):
    if sample is None:
        uv = ((left, lo), (right, lo), (right, hi), (left, hi))
    else:
        uv = ((sample+.002, .002), (sample+.998, .002),
              (sample+.998, .998), (sample+.002, .998))
    m.quad(point(left, lo, depth), point(right, lo, depth),
           point(right, hi, depth), point(left, hi, depth), color, material, uv)


def _plinth(m, a, b, lo, hi, upper=False):
    length, pt = _edge(a, b)
    if length < 3.6:
        _face(m, pt, lo, hi, 0, length, 0, STONE, 16)
        return

    def opening(left, right, sill, head, sample):
        depth = -.12
        _face(m, pt, lo, sill, left, right, 0, STONE, 16)
        _face(m, pt, head, hi, left, right, 0, STONE, 16)
        _face(m, pt, sill, head, left, right, depth, REVEAL, 39, sample)
        for s in (left,right):
            m.quad(pt(s,sill,0),pt(s,sill,depth),pt(s,head,depth),pt(s,head,0),STONE)
        for y in (sill,head):
            m.quad(pt(left,y,0),pt(right,y,0),pt(right,y,depth),pt(left,y,depth),STONE)

    count = max(1, round(length/5.15))
    pitch = length/count
    cursor = 0.
    for i in range(count):
        left, right = pitch*(i+.12), pitch*(i+.88)
        _face(m, pt, lo, hi, cursor, left, 0, STONE, 16)
        if not upper and i%4 == 1:
            centre = (left+right)/2
            door_left, door_right = centre-.47, centre+.47
            opening(left,door_left-.08,lo+.42,hi-.40,8+i%4)
            _face(m, pt, lo, hi, door_left-.08, door_left, 0, STONE, 16)
            opening(door_left,door_right,lo+.12,lo+2.44,8)
            _face(m, pt, lo, hi, door_right, door_right+.08, 0, STONE, 16)
            opening(door_right+.08,right,lo+.42,hi-.40,8+i%4)
        else:
            opening(left,right,lo+.42,hi-.40,8+i%4)
        cursor = right
    _face(m, pt, lo, hi, cursor, length, 0, STONE, 16)


def _open_loggia(m, pt, left, right, levels, seed):
    depth = -.92
    rail = (184, 187, 180)
    back = (176, 177, 164)
    width = right - left
    for floor in range(levels-2):
        y = BASE + floor*FLOOR
        low, high = y+.19, y+FLOOR-.23
        _face(m, pt, y, low, left, right, 0., TILE, 28)
        _face(m, pt, high, y+FLOOR, left, right, 0., TILE, 28)
        m.quad(pt(left,low,depth), pt(right,low,depth), pt(right,low), pt(left,low), back)
        m.quad(pt(left,high), pt(right,high), pt(right,high,depth), pt(left,high,depth), back)
        m.quad(pt(left,low), pt(left,high), pt(left,high,depth), pt(left,low,depth), back)
        m.quad(pt(right,low,depth), pt(right,high,depth), pt(right,high), pt(right,low), back)

        window_left, window_right = left+.20*width, right-.24*width
        _face(m, pt, low, high, left, window_left, depth, back)
        _face(m, pt, low, high, window_right, right, depth, back)
        _face(m, pt, low, high-.25, window_left, window_right, depth,
              REVEAL, 39, (seed+3*floor)%8)
        _face(m, pt, high-.25, high, window_left, window_right, depth, back)

        rail_top, rail_bottom = low+.99, low+.942
        rail_front, rail_back = -.049, -.093
        _face(m, pt, rail_bottom, rail_top, left, right, rail_front, rail)
        m.quad(pt(right,rail_bottom,rail_back), pt(left,rail_bottom,rail_back),
               pt(left,rail_top,rail_back), pt(right,rail_top,rail_back), rail)
        m.quad(pt(left,rail_top,rail_back), pt(right,rail_top,rail_back),
               pt(right,rail_top,rail_front), pt(left,rail_top,rail_front), rail)
        m.quad(pt(left,rail_bottom,rail_front), pt(right,rail_bottom,rail_front),
               pt(right,rail_bottom,rail_back), pt(left,rail_bottom,rail_back), rail)
        count = max(2, round(width/.24))
        for i in range(1, count):
            s = left+width*i/count
            _face(m, pt, low, rail_bottom, s-.014, s+.014, -.059, rail)


def _apartments(m, a, b, levels):
    length, pt = _edge(a, b)
    roof = BASE+(levels-2)*FLOOR
    if length < 3.3:
        _face(m, pt, BASE, roof, 0., length, 0., CREAM, 28)
        return
    count = max(1, round(length/5.10))
    pitch = length/count
    edge = LineString((a,b))
    station = next((edge.project(anchor) for anchor in COURTYARD_LOGGIAS
                    if length >= 12. and edge.distance(anchor) < .18), None)
    open_bay = min(count-1, int(station/pitch)) if station is not None else None
    if open_bay is None:
        _face(m, pt, BASE, roof, 0., length, 0., CREAM, 28)
    else:
        left, right = pitch*(open_bay+.13), pitch*(open_bay+.87)
        _face(m, pt, BASE, roof, 0., left, 0., CREAM, 28)
        _face(m, pt, BASE, roof, right, length, 0., CREAM, 28)
        _open_loggia(m, pt, left, right, levels, int(abs(a[0])))

    for bay in range(count):
        if bay == open_bay:
            continue
        left, right = pitch*bay, pitch*(bay+1)
        # Broad vertical stacks are paired with a narrower punched strip.
        glazed = count > 1 and bay%3 != 1
        margin = min(pitch*.115, .32) if glazed else pitch*.205
        left, right = left+margin, right-margin
        if glazed:
            _face(m, pt, BASE, roof-.25, left, right, .075, REVEAL)
        for floor in range(levels-2):
            y = BASE+floor*FLOOR
            sample = (bay*3+floor//3+int(abs(a[0])*.5))%8
            if glazed:
                sample = (sample + 3*floor + int(abs(a[1])))%8
                _face(m, pt, y+.20, y+2.92, left+.075, right-.075, .10,
                      REVEAL, 39, sample)
                _face(m, pt, y+.10, y+.72, left+.075, right-.075, .12,
                      (91+5*(floor%3), 104+4*(bay%3), 111+3*(floor%3)))
            else:
                _face(m, pt, y+.73, y+2.61, left, right, .055, REVEAL, 39, sample)
        if glazed:
            # A continuous column lip casts a small real side profile at the
            # recessed apartment glazing, most visible along the canal road.
            for s, direction in ((left, -1.), (right, 1.)):
                m.quad(pt(s, BASE, .06), pt(s, roof, .06),
                       pt(s+direction*.10, roof, .28), pt(s+direction*.10, BASE, .28), TILE)
    _face(m, pt, roof-.23, roof+.13, 0., length, .10, CREAM)


def _roof(m, p, roof):
    m.slab(p, roof, ROOF)
    m.walls(p, roof, roof+.34, TILE)
    # Each original roof shows a partly recessed mechanical headhouse. Keep
    # small service structures fully inside their corresponding terrace.
    centreline = p.buffer(-4.5, join_style='mitre')
    for part in _pieces(centreline):
        target = max(1, round(part.bounds[2]-part.bounds[0])//25,
                     round(part.bounds[3]-part.bounds[1])//24)
        long_x = part.bounds[2]-part.bounds[0] > part.bounds[3]-part.bounds[1]
        low, high = (part.bounds[0], part.bounds[2]) if long_x else (part.bounds[1], part.bounds[3])
        for i in range(target):
            start = low+(high-low)*i/target
            end = low+(high-low)*(i+1)/target
            cell = box(start,-1000,end,1000) if long_x else box(-1000,start,1000,end)
            zone = part.intersection(cell)
            if zone.is_empty:
                continue
            cp = zone.representative_point()
            head = p.intersection(box(cp.x-3.5,cp.y-2.0,cp.x+3.5,cp.y+2.0))
            for piece in _pieces(head):
                m.walls(piece, roof, roof+2.15, CREAM, 28)
                m.slab(piece, roof+2.15, (165,166,157))
                m.walls(piece, roof+2.15, roof+2.28, METAL)


def _courtyard(m, podium, ways):
    # These are the three surveyed layer=1 paths above the garage. The
    # planted islands between them are interpreted from the overhead view
    # and the photographer's courtyard view from this address.
    paths = unary_union([LineString(ways[k][1]).buffer(1.15, quad_segs=3)
                         for k in ('137036007', '137036010', '137036013')])
    paths = podium.intersection(paths)
    bed_outlines = [
        [(-294,422), (-281,416), (-262,418), (-259,430), (-262,444), (-275,443)],
        [(-299,430), (-289,430), (-279,439), (-263,447), (-259,461),
         (-269,466), (-289,460), (-299,447)],
        [(-289,470), (-267,470), (-258,475), (-263,481), (-281,480)],
    ]
    beds = unary_union([Polygon(outline).buffer(1.3,quad_segs=3) for outline in bed_outlines])
    beds = beds.intersection(podium.buffer(-2)).difference(paths.buffer(.22))
    for p in _pieces(podium.difference(paths.union(beds))):
        m.slab(p, PODIUM, (147,146,140), 38, lambda x,z:(3.,0.))
    for p in _pieces(paths):
        m.slab(p, PODIUM, (183,169,154), 38, lambda x,z:(0.,0.))
    for p in _pieces(beds):
        m.walls(p, PODIUM, PODIUM+.15, (187,182,169))
        m.slab(p, PODIUM+.15, (127,148,95), 38, lambda x,z:(1.,0.))
    # Low hedges visible behind the podium wall from the canal approach.
    hedge = LineString([(-260,424),(-262,437),(-264,441)]).buffer(.64,quad_segs=2)
    hedge = hedge.union(LineString([(-270,461),(-280,459),(-285,455)]).buffer(.63,quad_segs=2))
    for p in _pieces(beds.intersection(hedge)):
        m.walls(p, PODIUM+.15, PODIUM+.79, (93,114,77))
        m.slab(p, PODIUM+.79, (119,138,90), 38, lambda x,z:(1.,0.))


def build(m, footprint, ways):
    podium, volumes = volume_parts(ways)
    footprint = orient(footprint, sign=1)
    for a, b in zip(footprint.exterior.coords, list(footprint.exterior.coords)[1:]):
        _plinth(m, a, b, 0., PODIUM)
    # The open courtyard sits over the car park. Real breaks in the upper
    # wings remain visible from the pavement on both sides of the podium.
    _courtyard(m, podium, ways)
    exposed = podium.boundary.intersection(footprint.boundary)
    for line in getattr(exposed, 'geoms', [exposed]):
        if line.geom_type == 'LineString':
            for a, b in zip(line.coords, list(line.coords)[1:]):
                length, pt = _edge(a,b)
                _face(m,pt,PODIUM,PODIUM+.73,0,length,0,(163,160,148))
    shells = unary_union([p for p, _ in volumes]).boundary.buffer(.015)
    for p, levels in volumes:
        roof = BASE+(levels-2)*FLOOR
        _roof(m, p, roof)
        for a, b in zip(p.exterior.coords, list(p.exterior.coords)[1:]):
            if math.dist(a,b) < .02:
                continue
            midpoint = Point((a[0]+b[0])/2, (a[1]+b[1])/2)
            if shells.covers(midpoint):
                _plinth(m, a, b, PODIUM, BASE, upper=True)
                _apartments(m, a, b, levels)
                continue
            # Only the exposed return above the neighbouring roof needs a wall.
            neighbours = [n for q,n in volumes if q is not p and q.distance(midpoint)<.02]
            if neighbours and max(neighbours) < levels:
                length, pt = _edge(a, b)
                lower = BASE+(max(neighbours)-2)*FLOOR
                _face(m, pt, lower, roof, 0., length, 0., CREAM, 28)
