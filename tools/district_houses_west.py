"""Address-specific MORE-3 blocks on the west side of Baltic Pearl.

Primary reference: architect Prostor-L, project 001-03-more3 (2012-2014):
https://prostor-l.ru/index.php/objects/001-03-more3
The page identifies Cherokova 18k1, 20 and 22 and supplies three original
architectural renderings. Cream/ochre ceramic panels, glazed loggia stacks,
terracotta upper frames and stepped flat roofs are interpreted from those
renderings. OSM supplies the real plan outlines. Section heights and small
entrances are approximate; these are static architectural meshes, not photos.
"""
import math

from shapely.geometry import LineString, box
from shapely.geometry.polygon import orient
from shapely.ops import unary_union


ADDRESSES = {
    '258783194': 'улица Адмирала Черокова, 20',
    '258783196': 'улица Адмирала Черокова, 18 к1',
    '258783197': 'улица Адмирала Черокова, 22',
}
CREAM = (218, 210, 184)
OCHRE = (191, 151, 105)
TERRA = (145, 99, 71)
SLATE = (103, 111, 112)
GLASS = (115, 142, 153)
TRIM = (188, 189, 177)
DOOR_METAL = {
    '258783194': (74, 82, 82),
    '258783196': (95, 90, 83),
    '258783197': (69, 77, 80),
}
PASSAGE_TOP = 3.20  # Existing district fallback for a passage without maxheight.


def _polygons(shape):
    if shape.is_empty:
        return
    if shape.geom_type == 'Polygon':
        yield orient(shape, sign=1)
    else:
        for part in getattr(shape, 'geoms', ()):
            yield from _polygons(part)


def sections(p, key):
    """Partition the surveyed outline without growing or filling its courtyards."""
    if key == '258783196':
        zones = [(box(-310, -75, -284, 28), 17),
                 (box(-242, -75, -212, 28), 11)]
        low = 9
    elif key == '258783197':
        zones = [(box(-585, 238, -554, 345), 17)]
        low = 11
    else:
        zones = [(box(-525, 180, -448, 225), 17),
                 (box(-450, 112, -369, 180), 14),
                 (box(-379, 43, -352, 145), 17),
                 (box(-331, 43, -284, 145), 11)]
        low = 9
    occupied = []
    result = []
    for zone, levels in zones:
        part = p.intersection(zone).difference(unary_union(occupied))
        for piece in _polygons(part):
            if piece.area > .005:
                result.append((piece, levels))
                occupied.append(piece)
    for piece in _polygons(p.difference(unary_union(occupied))):
        if piece.area > .005:
            result.append((piece, low))
    return result


def _quad(m, a, b, lo, hi, color, mat=0, offset=0., u0=0.):
    length = math.dist(a, b)
    if length < .005 or hi <= lo:
        return
    nx, nz = (b[1] - a[1]) / length, (a[0] - b[0]) / length
    ax, az = a[0] + nx * offset, a[1] + nz * offset
    bx, bz = b[0] + nx * offset, b[1] + nz * offset
    uv = ((math.atan2(nz,nx),0.),)*4 if mat == 26 else (
        (u0,lo),(u0+length,lo),(u0+length,hi),(u0,hi))
    m.quad((ax, lo, az), (bx, lo, bz), (bx, hi, bz), (ax, hi, az), color, mat, uv)


def _span(a, b, start, end):
    length = math.dist(a, b)
    ux, uz = (b[0] - a[0]) / length, (b[1] - a[1]) / length
    return ((a[0] + ux * start, a[1] + uz * start),
            (a[0] + ux * end, a[1] + uz * end))


def _horizontal(m, a, b, y, depth, color):
    length = math.dist(a, b)
    nx, nz = (b[1] - a[1]) / length, (a[0] - b[0]) / length
    m.quad((a[0], y, a[1]), (b[0], y, b[1]),
           (b[0] + nx * depth, y, b[1] + nz * depth),
           (a[0] + nx * depth, y, a[1] + nz * depth), color)


def _line_parts(shape):
    if shape.geom_type == 'LineString' and not shape.is_empty:
        yield shape
    else:
        for part in getattr(shape, 'geoms', ()):
            yield from _line_parts(part)


def _wall(m, a, b, lo, hi, color, mat=0, offset=0., u0=0., *, passage):
    if passage is None or lo >= PASSAGE_TOP:
        _quad(m, a, b, lo, hi, color, mat, offset, u0)
        return
    _quad(m, a, b, PASSAGE_TOP, hi, color, mat, offset, u0)
    for part in _line_parts(LineString((a, b)).difference(passage)):
        first, last = part.coords[0], part.coords[-1]
        if math.dist(a, first) > math.dist(a, last):
            first, last = last, first
        _quad(m, first, last, lo, min(hi, PASSAGE_TOP), color, mat, offset, u0 + math.dist(a, first))


def _glazing(m, a, b, lo, hi, seed):
    # Shift by whole panes to vary reflection without moving the mullions.
    phase = 1.56 * (seed % 13)
    if seed % 4:
        _quad(m, a, b, lo, hi, GLASS, 4, .26, phase)
        return
    length = math.dist(a, b)
    row = math.ceil((lo + .35) / 1.82) + (seed//4)%4
    rows = (row, row+5+(seed//8)%3) if seed % 12 == 0 else (row,)
    cursor = lo
    for index, row in enumerate(rows):
        y0, y1 = row*1.82+.20, row*1.82+1.48
        if y1 >= hi:
            break
        pane = 1.56 * ((seed//4+index)%2)
        left, split, right = pane+.19, pane+.46, pane+.81
        _quad(m, a, b, cursor, y0, GLASS, 4, .26, phase)
        for start, end in ((0.,left),(right,length)):
            _quad(m, *_span(a,b,start,end), y0,y1, GLASS,4,.26,phase+start)
        tones = ((153,135,109),(135,121,105)) if (seed//4+index)%3 == 0 else (
                 (101,113,116),(123,129,124))
        for start, end, color in ((left,split,tones[0]),(split,right,tones[1])):
            _quad(m, *_span(a,b,start,end), y0,y1, color,26,.26)
        cursor = y1
    _quad(m, a, b, cursor, hi, GLASS, 4, .26, phase)


def _loggia(m, a, b, lo, top, levels, framed, seed):
    length = math.dist(a, b)
    _glazing(m, a, b, lo, top - .55, seed)
    for edge in (_span(a, b, 0, .11), _span(a, b, length - .11, length)):
        _quad(m, *edge, lo, top - .4, SLATE, offset=.30)
    for floor in range(1, levels + 1):
        y = floor * 3.05
        if lo < y < top:
            _quad(m, a, b, y - .11, y + .05, TRIM, offset=.32)
    if framed:
        # Tall rectangular terracotta surrounds are the roof-line signature
        # of the architect's two street elevations, rather than a pitched roof.
        frame_lo = max(lo + 1, top - 6 * 3.05)
        for edge in (_span(a, b, -.46, .22), _span(a, b, length - .22, length + .46)):
            _quad(m, *edge, frame_lo, top + 1.0, TERRA, offset=.44)
        _quad(m, *_span(a, b, -.46, length + .46), top + .40, top + 1.0, TERRA, offset=.44)
        _quad(m, *_span(a, b, -.46, length + .46), frame_lo, frame_lo + .60, TERRA, offset=.44)
    else:
        for y in (lo + 3.05, top - .58):
            _quad(m, a, b, y, y + .34, OCHRE, offset=.36)


def _entrance(m, a, b, base, frame):
    length = math.dist(a,b)
    dx, dz = (b[0]-a[0])/length, (b[1]-a[1])/length

    def point(s, y, depth):
        return a[0]+dx*s+dz*depth, base+y, a[1]+dz*s-dx*depth

    def panel(left, right, lo, hi, color, mat=0, depth=.084):
        uv = ((math.atan2(-dx,dz),0.),)*4 if mat == 26 else None
        m.quad(point(left,lo,depth), point(right,lo,depth),
               point(right,hi,depth), point(left,hi,depth), color, mat, uv)

    mid = length*.5
    left, right = .087, length-.087
    # Solid jamb and lintel returns frame the inset glazing on the closed leaf.
    for u0, u1, y0, y1 in ((0.,left,.045,2.40),(right,length,.045,2.40),
                          (left,right,2.32,2.40),(left,right,.045,.12)):
        panel(u0,u1,y0,y1,frame)
    for station in (left,right):
        m.quad(point(station,.12,.084),point(station,.12,.044),
               point(station,2.32,.044),point(station,2.32,.084),frame)
    for y in (.12,2.32):
        m.quad(point(left,y,.044),point(right,y,.044),
               point(right,y,.084),point(left,y,.084),frame)
    panel(left,right,.12,.34,frame,depth=.044)
    panel(left,right,1.95,2.01,frame,depth=.044)
    panel(left,right,2.01,2.32,GLASS,26,.044)
    panel(left,mid-.033,.34,1.95,GLASS,26,.044)
    panel(mid+.033,right,.34,1.95,(99,122,134),26,.044)
    panel(mid-.033,mid+.033,.34,1.95,frame,depth=.044)
    for station in (mid-.121,mid+.121):
        panel(station-.012,station+.012,1.06,1.31,TRIM,depth=.100)
        for height in (1.06,1.31):
            m.quad(point(station-.012,height,.044),point(station+.012,height,.044),
                   point(station+.012,height,.10),point(station-.012,height,.10),TRIM)


def _mapped_doors(m, p, doors, base, passage, frame_color):
    wall = p.boundary.buffer(.025)
    edges = [LineString((a, b)) for ring in (p.exterior, *p.interiors)
             for a, b in zip(ring.coords, list(ring.coords)[1:]) if math.dist(a, b) > .025]
    for point in doors:
        if not wall.covers(point):
            continue
        for edge in edges:
            if edge.distance(point) > .025:
                continue
            a, b = edge.coords
            station = edge.project(point)
            span = _span(a, b, station - .76, station + .76)
            frame = LineString(span)
            if wall.covers(frame) and (passage is None or not passage.intersects(frame)):
                _entrance(m, *span, base, frame_color)
                break


def _elevation(m, a, b, base, top, levels, index, outer, passage):
    length = math.dist(a, b)
    if length < .02:
        return
    # The plan has many tiny returns around surveyed bays. Keep their real
    # edges, then add complete modules only along sufficiently long faces.
    _wall(m, a, b, base + .48, top, CREAM, 7, u0=index * 1.13, passage=passage)
    _wall(m, a, b, base, base + .48, SLATE, 16, passage=passage)
    _wall(m, a, b, base + 2.9, base + 3.27, TERRA, offset=.04, passage=passage)
    if length < 6:
        return
    bays = max(1, int(length / 11.2))
    for bay in range(bays):
        centre = length * (bay + .5) / bays
        width = min(4.05, length / bays * .45)
        qa, qb = _span(a, b, centre - width / 2, centre + width / 2)
        color = OCHRE if (bay + index) % 3 else TERRA
        panel = _span(a, b, max(.1, centre - width / 2 - 1.25),
                      min(length - .1, centre - width / 2 - .14))
        _quad(m, *panel, base + 3.27, top, color, 7, .015, u0=centre)
        seed = index * 17 + bay * 7 + levels * 11
        _loggia(m, qa, qb, base + 3.30, top, levels, levels >= 14 and outer and bay % 2 == 0, seed)
    if outer and length > 15:
        # Recessed shop glazing and columns make the route past the house
        # readable at eye level without introducing ground-plane obstacles.
        for bay in range(max(1, int(length / 6))):
            centre = length * (bay + .5) / max(1, int(length / 6))
            qa, qb = _span(a, b, centre - 1.6, centre + 1.6)
            _wall(m, qa, qb, base + .65, base + 2.62, GLASS, 4, .025, passage=passage)


def build_facade(m, p, key, tags, base, eave, *, passage=None, doors=()):
    """Own these three complete surveyed volumes and their stepped flat roofs."""
    key = str(key)
    if key not in ADDRESSES:
        return False
    p = orient(p, sign=1)
    parts = sections(p, key)
    for part_index, (part, levels) in enumerate(parts):
        top = base + levels * 3.05 + .60
        m.slab(part, top, (130, 138, 136))
        m.walls(part, top, top + .29, CREAM)
        # Only external faces get architectural modules. At roof-height cuts,
        # the side wall remains plain and cannot grow a false balcony/canopy.
        for ring in (part.exterior, *part.interiors):
            for index, (a, b) in enumerate(zip(ring.coords, list(ring.coords)[1:])):
                line = LineString((a, b))
                if line.length < .02:
                    continue
                is_external = line.difference(p.boundary.buffer(.025)).length < .03
                if is_external:
                    midpoint = line.interpolate(.5, normalized=True)
                    outer = p.exterior.distance(midpoint) < .03
                    _elevation(m, a, b, base, top, levels, index + part_index * 3, outer, passage)
                else:
                    _wall(m, a, b, base, top, CREAM, passage=passage)
        safe = part.buffer(-2.7)
        if not safe.is_empty and part.area > 150:
            point = safe.representative_point()
            m.box(point.x, top, point.y, 3.7, 1.2, 3.2, (157, 161, 150))
            m.box(point.x, top + 1.2, point.y, 3.9, .13, 3.4, (125, 133, 129))
    if passage is not None:
        for cut in _polygons(p.intersection(passage)):
            m.slab(cut, PASSAGE_TOP, (153, 155, 149))
        for line in _line_parts(p.intersection(passage.boundary)):
            for a, b in zip(line.coords, list(line.coords)[1:]):
                _quad(m, a, b, base, PASSAGE_TOP, (155, 154, 145))
    _mapped_doors(m, p, doors, base, passage, DOOR_METAL[key])
    return True
