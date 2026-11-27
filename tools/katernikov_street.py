"""The crossing and open bus stop at 8 Katernikov Street.

Positions and carriageway widths follow the OSM extract. The 2026 street
panoramas show the brick boarding strip, sign assemblies and two rubber bumps.
Furniture sizes, kerb finish and surface wear are estimates from those views.
"""
import math

from shapely.geometry import GeometryCollection, LineString, Point, Polygon, box
from shapely.ops import unary_union

import katernikov_props
import outer_parking
import street_light
import valaam_bridge

CROSSING = '1185663429'
STOP_NODE = '11013618876'
SHELTER_STOP = '9796751567'
EAST_APPROACH = '1185663427'
APPROACHES = (EAST_APPROACH, '1185663428')
DRIVEWAY_CROSSINGS = ('965943199', '965943204', '965943208')
BUMPS = ('11013618877', '11013618878')
EAST_SIDEWALK = '965943200'
KERB_SURVEYS = (('782564094', {'1185663419'}),
                (CROSSING, {'1185663420', '1192121587'}),
                ('782564089', {'1192121588', '1192121585', '1192121586'}),
                ('782564083', {'95495620'}))
STREET_SEGMENTS = KERB_SURVEYS[0][1] | KERB_SURVEYS[1][1]
KERB_HEIGHT = .105
# Widths of the low section along the road edge are model values from the views.
LOWERED_HALF_WIDTH = {'782564083': 1.50, '782564089': 1.50, CROSSING: 1.23, '782564094': 1.48}
LOWERED_HEIGHT = .018
KERB_CUT = 3.8  # Match the clearance cut in outer_district._street_edges.
PLATFORM_HEIGHT = .116
GRAIN = 38
METAL = (117, 127, 128)
BLUE = (40, 83, 149)
INK = (52, 57, 59)
WHITE = (225, 226, 214)


def measured_widths(roads):
    # Each crossing has lowered kerbs at both endpoints. Use their separation
    # transverse to the road. A uniform residential default cut the street
    # width in half at driveways even though its carriageway continues.
    survey_ids = {key for key, _ in KERB_SURVEYS}
    surveyed = {key: abs(line.coords[-1][0]-line.coords[0][0])
                for _,line,_,key in roads if key in survey_ids}
    widths = {segment: surveyed[key] for key,segments in KERB_SURVEYS
              if key in surveyed for segment in segments}
    # Past the north approach the street curves west. The zebra just before
    # its one-way split spans both lanes at an angle to the local x axis.
    north_crossing = next((line for _,line,_,key in roads if key == '782564086'), None)
    if north_crossing is not None:
        widths.update(dict.fromkeys(('1192121567', '1192121566'), north_crossing.length))
    # The north approach continues the same two lanes over the abutment.
    # The residential fallback otherwise halves the road at that joint.
    widths.update(dict.fromkeys((valaam_bridge.ROAD_ID, '154804584'), valaam_bridge.ROAD_WIDTH))
    surveyed_roads = []
    for tags,line,original,key in roads:
        # The three driveway crossings are tagged unmarked on their centre
        # nodes. Carry that information to the ways used by the paint pass.
        if key in DRIVEWAY_CROSSINGS and 'crossing:markings' not in tags:
            tags = {**tags, 'crossing:markings':'no'}
        surveyed_roads.append((tags,line,widths.get(key,original),key))
    return surveyed_roads


def _paint(m, shape, color):
    # Match the asphalt grain already below the marking. The offset is only
    # for depth precision, and the paint contributes no floor or collision.
    m.slab(shape, .025, color, GRAIN, lambda *_: (3., 0.))


def _rect(left, bottom, right, top):
    return ((left, bottom), (right, bottom), (right, top), (left, top))


def _panel(m, x, z, face, *, along_street=False):
    def draw(points, depth, color):
        vertices = [(x + face*depth, y, z+u) if along_street else (x+u, y, z+face*depth)
                    for u, y in points]
        for i in range(1, len(vertices)-1):
            m.tri(vertices[0], vertices[i], vertices[i+1], color)
    return draw


def _post(m, x, z, base, top, block):
    m.box(x, base, z, .066, top-base, .066, METAL)
    block(Point(x, z).buffer(.044, quad_segs=2))


def _solar_panel(m, x, z):
    lower = [(x-.25, 3.08, z+.21), (x+.25, 3.08, z+.21),
             (x+.25, 3.71, z-.11), (x-.25, 3.71, z-.11)]
    upper = [(a, h, b+.045) for a, h, b in lower]
    frame = (94, 104, 108)
    m.quad(*lower, frame)
    m.quad(*upper, frame)
    for i in range(4):
        j = (i+1) % 4
        m.quad(lower[i], lower[j], upper[j], upper[i], frame)
    for i in range(2):
        left = x-.234+i*.236
        for j in range(3):
            lo, hi = .024+j*.204, .216+j*.204
            a, b = z+.258-lo*.32/.63, z+.258-hi*.32/.63
            tint = (57+4*j, 77+2*i, 103+4*j)
            m.quad((left,3.08+lo,a), (left+.226,3.08+lo,a),
                   (left+.226,3.08+hi,b), (left,3.08+hi,b), tint)


def crossing_sign(m, x, z, face, block):
    _post(m, x, z, 0., 3.43, block)
    m.box(x, 2.16, z, .76, .76, .064, (181,205,72))
    m.box(x, 2.19, z-face*.048, .30, .70, .046, (86,97,99))
    panel = _panel(m, x, z, face)
    panel(_rect(-.31, 2.23, .31, 2.85), .035, BLUE)
    panel(((-.258,2.31),(.258,2.31),(0,2.79)), .038, WHITE)
    panel(((-.035,2.60),(.023,2.61),(.056,2.50),(-.014,2.47)), .041, INK)
    panel(((-.014,2.50),(.037,2.49),(.12,2.34),(.072,2.34)), .043, INK)
    panel(((-.015,2.50),(.021,2.47),(-.091,2.34),(-.142,2.34)), .043, INK)
    panel(_rect(-.060,2.62,-.012,2.67), .041, INK)
    for i in range(3):
        u = -.21+i*.145
        panel(((u,2.318),(u+.07,2.318),(u+.09,2.344),(u+.02,2.344)), .043, INK)
    m.box(x, 2.97, z+.07, .16, .19, .14, (76,87,89))
    _solar_panel(m, x, z)


def _digits(panel, text, width, bottom, depth):
    segments = ((.15,.88,.85,1.), (.78,.56,.98,.88), (.78,.13,.98,.44),
                (.15,0.,.85,.13), (.02,.13,.22,.44), (.02,.56,.22,.88),
                (.15,.44,.85,.56))
    glyphs = {'0': (0,1,2,3,4,5), '2': (0,1,3,4,6), '3': (0,1,2,3,6),
              '4': (1,2,5,6), '9': (0,1,2,3,5,6)}
    start = -(len(text)*1.18-.18)*width*.5
    for i, digit in enumerate(text):
        x = start+i*width*1.18
        for j in glyphs[digit]:
            a, b, c, d = segments[j]
            panel(_rect(x+a*width,bottom+b*width*1.52,x+c*width,bottom+d*width*1.52), depth, INK)


def _hump_sign(m, x, z, face, block, speed_limit=False, base=0.):
    _post(m, x, z, base, 2.80, block)
    m.box(x, 2.28, z, .54, .54, .048, BLUE)
    panel = _panel(m, x, z, face)
    panel(((-.22,2.33),(.22,2.33),(0,2.75)), .027, WHITE)
    panel(((-.156,2.35),(.156,2.35),(.072,2.404),(0.,2.414),(-.072,2.404)), .030, INK)
    if not speed_limit:
        return
    center = 1.98
    def ring(radius, offset):
        return [(x+radius*math.cos(i*math.tau/16),center+radius*math.sin(i*math.tau/16),z+offset)
                for i in range(16)]
    rim = ring(.242, face*.026)
    back = ring(.242, -face*.024)
    disk = ring(.200, face*.026)
    for i in range(len(rim)):
        j = (i+1) % len(rim)
        m.quad(rim[i], rim[j], disk[j], disk[i], (172, 56, 53))
        m.quad(rim[i], back[i], back[j], rim[j], (114, 122, 122))
        m.tri((x,center,z+face*.026), disk[i], disk[j], WHITE)
        m.tri((x,center,z-face*.024), back[j], back[i], (109, 119, 119))
    _digits(panel, '40', .101, 1.905, .029)
    m.box(x, 1.55, z, .435, .137, .047, WHITE)
    for u in (-.147,.147):
        panel(((u-.025,1.615),(u+.025,1.615),(u,1.655)), .026, INK)
        panel(_rect(u-.008,1.58,u+.008,1.615), .026, INK)


def _stop_signs(m, x, z, road_x, end_z, block):
    _post(m, x, z, PLATFORM_HEIGHT, 2.37, block)
    m.box(x, 1.82, z, .059, .54, .60, (206,211,206))
    schedule = _panel(m, x, z, -1, along_street=True)
    schedule(_rect(-.275,1.848,.275,2.337), .033, WHITE)
    schedule(_rect(-.259,1.99,.259,2.174), .036, (213,167,67))
    schedule(_rect(.005,2.255,.244,2.278), .036, (112,126,132))
    _digits(schedule, '239', .060, 2.221, .036)
    for y in (1.875,1.908,1.941):
        schedule(_rect(-.235,y,.198,y+.012), .036, (124,135,133))

    bx, bz = road_x(end_z-.68)+.67, end_z-.68
    _post(m, bx, bz, PLATFORM_HEIGHT, 2.70, block)
    m.box(bx, 2.09, bz, .47, .64, .058, (45, 105, 164))
    for face in (-1,1):
        panel = _panel(m, bx, bz, face)
        panel(_rect(-.18,2.27,.18,2.66), .032, WHITE)
        panel(((-.142,2.366),(.146,2.366),(.146,2.49),(.106,2.525),(-.142,2.525)), .035, INK)
        for u in (-.109,-.030,.049):
            panel(_rect(u,2.451,u+.058,2.5), .038, (192,204,203))
        for u in (-.098,.067):
            panel(_rect(u-.022,2.342,u+.022,2.386), .038, INK)


def _ramp(m, start, end, stations, block):
    """Emit a tapered walkable solid and match its slope with small floor steps."""
    length = math.dist(start, end)
    dx, dz = (end[0]-start[0])/length, (end[1]-start[1])/length

    def pt(s, y, edge):
        return (start[0]+dx*s-dz*edge, y, start[1]+dz*s+dx*edge)

    for (s,h,w,color,grain), (t,k,v,_,_) in zip(stations,stations[1:]):
        a,b,c,d = pt(s,h,-w),pt(t,k,-v),pt(t,k,v),pt(s,h,w)
        m.quad(a,b,c,d,color,GRAIN,[(grain,0.)]*4)
        for p,q in ((a,b),(c,d)):
            m.quad((p[0],0.,p[2]),(q[0],0.,q[2]),q,p,(104,110,105))
        slices = max(1, math.ceil(abs(h-k)/.010))
        for i in range(slices):
            u, j = i/slices, (i+1)/slices
            start_s, end_s = s+(t-s)*u, s+(t-s)*j
            start_w, end_w = w+(v-w)*u, w+(v-w)*j
            plan = (pt(start_s,0.,-start_w), pt(end_s,0.,-end_w),
                    pt(end_s,0.,end_w), pt(start_s,0.,start_w))
            block(Polygon([(x,z) for x,_,z in plan]), h+(k-h)*(u+j)*.5)
    left = [pt(s, 0., -w)[::2] for s, _, w, _, _ in stations]
    right = [pt(s, 0., w)[::2] for s, _, w, _, _ in reversed(stations)]
    return Polygon(left + right)


def dropped_approach(m, line, kerb, width, block):
    """A concrete lip and compact asphalt flare at the OSM lowered kerb."""
    start, end = line.coords[0], line.coords[-1]
    if Point(end).distance(kerb) < Point(start).distance(kerb):
        start, end = end, start
    length = math.dist(start, end)
    taper = min(1.54, length*.27)
    half = width*.5
    stations = ((-.10,.009,half+.18,(151,153,143),2.),
                (.15,.022,half+.17,(105,109,106),3.),
                (taper,.112,half,(116,118,110),3.),
                (length-taper,.112,half,(111,115,109),3.),
                (length,.012,half,None,None))
    return _ramp(m, start, end, stations, block), half


def _driveway_approach(m, line, width, block):
    if line.length < 2.:
        return
    for index in (0,-1):
        start = line.coords[index]
        next_point = line.coords[1 if index==0 else -2]
        half = width*.5
        stations = ((-.33,.006,half,(120,123,116),3.),
                    (-.13,.028,half+.06,(149,150,141),2.),
                    (.06,.024,half+.06,(110,114,110),3.),
                    (.55,.006,half,None,None))
        _ramp(m, start, next_point, stations, block)


def _boarding_strip(road_x, start, end, near, far, stations=()):
    if not stations:
        count = max(1, math.ceil((end - start) / 3.))
        stations = [start + (end - start) * i / count for i in range(count + 1)]
    return Polygon([(road_x(z) + near, z) for z in stations] +
                   [(road_x(z) + far, z) for z in reversed(stations)])


def _platform(m, road_x, crossing_z, stop_z, sidewalk, block, *, approach=None):
    from outer_district import _components

    end_z = stop_z+21.78
    edge_origin = crossing_z+1.26
    start_z = min(edge_origin, crossing_z+approach[1]) if approach is not None else edge_origin
    stations = sorted({start_z, end_z, *(z for z in range(math.floor(start_z)+1, math.ceil(end_z), 2))})
    edge = _boarding_strip(road_x, start_z, end_z, .150, .30, stations)
    footprint = _boarding_strip(road_x, start_z, end_z, .150, 1.78, stations)
    if approach is not None:
        # Join the existing raised areas along the asphalt taper. Keep the
        # full curb opening and cut the brick top at the shared outline.
        footprint = footprint.difference(approach[0])
        edge = edge.intersection(footprint)
    if sidewalk is not None:
        tie = end_z-2.0
        along = sidewalk.project(Point(road_x(tie), tie))
        walk_x = sidewalk.interpolate(along).x
        ramp_x = walk_x-1.78
        if ramp_x > road_x(tie)+1.8:
            z0, z1 = tie-.69, tie+.69
            connector = Polygon([(road_x(z0)+1.75,z0),(ramp_x,z0),
                                 (ramp_x,z1),(road_x(z1)+1.75,z1)])
            footprint = footprint.union(connector)
            _ramp(m, (ramp_x,tie), (walk_x,tie),
                  ((0., PLATFORM_HEIGHT,.69,(161,116,100),0.),(1.12,.009,.69,None,None)), block)

    # Type 0 supplies the shared brick texture. Only the concrete edge has
    # an independent joint pitch, in metres along the platform.
    for part in _components(footprint.difference(edge), 'Polygon'):
        m.slab(part, PLATFORM_HEIGHT, (158,113,96), GRAIN, lambda *_: (0.,0.))
    for part in _components(edge, 'Polygon'):
        m.slab(part, PLATFORM_HEIGHT, (158,156,143), 28,
               lambda x,z: (.06 + (x - road_x(z) - .15) * 7., (z - edge_origin) * 1.05))
    for part in _components(footprint, 'Polygon'):
        m.walls(part, 0., PLATFORM_HEIGHT, (122,106,96))
        block(part, PLATFORM_HEIGHT)
    return end_z


def _concrete_ball(m, x, z, base, color, block):
    radii = ((0.,.267),(.10,.249),(.20,.157),(.255,.033))
    m.rings([(x,base+h,z,r,r) for h,r in radii], color, n=9)
    h, r = radii[-1]
    cap = Polygon([(x+r*math.cos(i*math.tau/9),z+r*math.sin(i*math.tau/9)) for i in range(9)])
    m.slab(cap,base+h,color)
    block(Point(x,z).buffer(.25,quad_segs=3), base+.255, step=False)


def _kerb_shoulder(m, footprint, axis, opening, brow, block):
    from outer_district import _components, _corridor

    rise = KERB_HEIGHT - LOWERED_HEIGHT
    def height_at(x, z):
        fraction = min(1., max(0., (axis.distance(Point(x, z)) - opening) / (brow - opening)))
        return LOWERED_HEIGHT + rise * fraction

    limit = _corridor(axis, brow * 2.)
    slope = list(_components(footprint.intersection(limit), 'Polygon'))
    landing = list(_components(footprint.difference(limit), 'Polygon'))
    drape = m.drape
    try:
        m.drape = lambda x, z, mat: height_at(x, z) + (drape(x, z, mat) if drape else 0.)
        for p in slope:
            m.slab(p, 0., (174,172,158))
    finally:
        m.drape = drape
    for p in landing:
        m.slab(p, KERB_HEIGHT, (174,172,158))
        block(p, KERB_HEIGHT)
    for p in (*slope, *landing):
        for ring in (p.exterior, *p.interiors):
            for (x, z), (xx, zz) in zip(ring.coords, list(ring.coords)[1:]):
                m.quad((x,0.,z), (xx,0.,zz), (xx,height_at(xx,zz),zz),
                       (x,height_at(x,z),z), (133,137,129))

    slices = math.ceil(rise / .010)
    inner = _corridor(axis, opening * 2.)
    for i in range(slices):
        width = opening + (brow - opening) * (i + 1) / slices
        outer = limit if i == slices - 1 else _corridor(axis, width * 2.)
        height = LOWERED_HEIGHT + rise * (i + .5) / slices
        for p in _components(footprint.intersection(outer.difference(inner)), 'Polygon'):
            block(p, height)
        inner = outer


def _crossing_kerbs(m, roads, by_road, block):
    # Fill only the shoulders inside the same 3.8 m cut as the generic kerb.
    from outer_district import FOOTWAYS, _components, _corridor

    for key, segments in KERB_SURVEYS:
        if key not in by_road:
            continue
        crossing, _ = by_road[key]
        street = unary_union([_corridor(*by_road[k]) for k in sorted(segments) if k in by_road])
        a, b = crossing.coords[0], crossing.coords[-1]
        length = math.dist(a, b)
        if street.is_empty or length < 1.:
            continue
        cut = _corridor(crossing, KERB_CUT)
        drive = unary_union([_corridor(line, width) for tags, line, width, _ in roads
                             if tags['highway'] not in FOOTWAYS
                             and line.distance(crossing) <= width * .5 + KERB_CUT * .5 + .15])
        kerb = street.buffer(.15, quad_segs=2).difference(drive).intersection(cut)

        # Extend the straight section past the carriageway edges. A round cap
        # ending at an OSM node would narrow the low opening at the real kerb.
        dx, dz = 3. * (b[0] - a[0]) / length, 3. * (b[1] - a[1]) / length
        axis = LineString([(a[0] - dx, a[1] - dz), (b[0] + dx, b[1] + dz)])
        opening = LOWERED_HALF_WIDTH[key]
        low = _corridor(axis, opening * 2.)
        if key != CROSSING:
            # The main crossing already has its concrete lip in the approach.
            for p in _components(kerb.intersection(low), 'Polygon'):
                m.slab(p, LOWERED_HEIGHT, (167,166,153), GRAIN, lambda *_: (2.,0.))
                m.walls(p, 0., LOWERED_HEIGHT, (132,135,127))
                block(p, LOWERED_HEIGHT)
        edge = cut.boundary.buffer(.001)
        for p in _components(kerb.difference(low), 'Polygon'):
            join = p.intersection(edge)
            brow = min(KERB_CUT * .5, axis.distance(join)) if not join.is_empty else KERB_CUT * .5
            _kerb_shoulder(m, p, axis, opening, max(opening + .001, brow), block)


def _painted_kerb(m, road_x, start, end, block):
    # The coloured face abuts the existing kerb at the surveyed asphalt edge.
    # Its 4 cm bevel leaves the generic concrete body and its floor in place.
    segments = math.ceil((end-start)/1.12)
    for i in range(segments):
        a, b = start+(end-start)*i/segments, start+(end-start)*(i+1)/segments
        x0, x1 = road_x(a), road_x(b)
        front_a, front_b = (x0-.040,.094,a), (x1-.040,.094,b)
        color = (164,166,155) if i%2==0 else (87,91,89)
        m.quad(front_a,front_b,(x1,KERB_HEIGHT,b),(x0,KERB_HEIGHT,a),color)
        m.quad((x0-.040,0.,a),(x1-.040,0.,b),front_b,front_a,color)
        block(Polygon([(x0-.04,a),(x1-.04,b),(x1,b),(x0,a)]), .098)


def _speed_bump(m, left, right, z, block):
    if right <= left:
        return
    count = max(1, round((right-left)/.59))
    module = (right-left)/count
    for i in range(count):
        x = left+i*module
        rubber = ((61,65,63),(68,70,66),(57,61,60))[i%3]
        insert = (157+i%3*9,133+i%3*7,70)
        bands = ((.015,1.,rubber),) if i%2 else ((.015,.31,rubber),(.31,.69,insert),(.69,1.,rubber))
        for a,b,color in ((0.,.015,(45,49,49)),*bands):
            x0, x1 = x+a*module, x+b*module
            for dz0,h0,dz1,h1 in ((-.24,.019,0.,.085),(0.,.085,.24,.019)):
                m.quad((x0,h0,z+dz0),(x1,h0,z+dz0),(x1,h1,z+dz1),(x0,h1,z+dz1),color)
        for row in (-1,1):
            uz = z+row*(.46 if i%2==0 else .77)
            _paint(m,box(x+.035,uz-.125,x+module-.035,uz+.125), (193,195,184) if i%3 else (174,177,165))
    for s in (-.24,.24):
        m.quad((left,0.,z+s),(right,0.,z+s),(right,.019,z+s),(left,.019,z+s),(68,71,67))
    for x in (left,right):
        m.quad((x,0.,z-.24),(x,.019,z-.24),(x,.085,z),(x,0.,z),(61,64,62))
        m.quad((x,0.,z),(x,.085,z),(x,.019,z+.24),(x,0.,z+.24),(61,64,62))
    for z0,z1,a,b in ((z-.24,z,.019,.085),(z,z+.24,.085,.019)):
        for i in range(6):
            start, end = z0+(z1-z0)*i/6, z0+(z1-z0)*(i+1)/6
            block(box(left,start,right,end),a+(b-a)*(i+.5)/6)


def _yellow_zebra(m, crossing, street):
    # outer_district paints 45 cm white bars at .6 m, 1.6 m and so on,
    # starting at the clipped crossing endpoint. Place yellow in those gaps.
    line = crossing.intersection(street)
    if line.geom_type != 'LineString':
        return
    for i in range(int(line.length-.4)):
        center = 1.10+i
        if center >= line.length-.57:
            break
        a, b = line.interpolate(center-.19), line.interpolate(center+.19)
        dx, dz = b.x-a.x, b.y-a.y
        scale = math.hypot(dx, dz)
        nx, nz = -dz/scale, dx/scale
        band = Polygon([(a.x-1.51*nx,a.y-1.51*nz),(b.x-(1.43+i%3*.04)*nx,b.y-(1.43+i%3*.04)*nz),
                        (b.x+1.52*nx,b.y+1.52*nz),(a.x+1.47*nx,a.y+1.47*nz)])
        _paint(m,band,(205+i%3*6,172+i%3*5,87+i%3*3))


def _stop_marking(m, road_x, begin, pitch=1.87, depth=1.60):
    points = [(road_x(begin)-.11,begin)]
    for i in range(7):
        z = begin + pitch*i
        points.append((road_x(z)-(depth if i%2==0 else .12),z))
    points.append((road_x(z)-.11,z))
    paint = LineString(points).buffer(.052,cap_style='flat',join_style='mitre',mitre_limit=2.)
    _paint(m, paint, (202,169,76))


def prepare_stops(m, roads, points, block):
    """Place the covered stop on its apron, with one downstream stop marker."""
    from outer_district import _corridor

    stop = next((pos for tags, pos, key in points if key == SHELTER_STOP and tags.get('shelter') == 'yes'), None)
    if stop is None:
        return points
    x, z = stop
    centre = x - .18
    site = box(centre-.73, z-2.27, centre+.73, z+2.27)
    if not katernikov_props.has_room(site, roads, points):
        return points
    street = unary_union([_corridor(line, width) for _, line, width, key in roads
                          if key in KERB_SURVEYS[2][1]])
    start, end = z-7.7, z+6.1
    if not all(street.intersects(Point(x-11., s)) for s in (start, z, end)):
        return points

    def road_x(s):
        section = street.intersection(LineString([(x-14.,s),(x+2.,s)]))
        return section.bounds[2]

    # The grey apron reaches the longitudinal sidewalk while all furniture
    # stays between that sidewalk and the carriageway.
    apron = _boarding_strip(road_x, start, end, .15, 6.55)
    m.slab(apron, .043, (163,159,148), GRAIN, lambda *_: (2.,0.))
    m.walls(apron, 0., .043, (134,132,122))
    block(apron, .043)
    katernikov_props.shelter(m, centre, z, block)
    _stop_marking(m, road_x, start+.35, pitch=2.17, depth=1.74)
    xx, zz = centre, z+3.10
    waste = ('waste_basket','waste_disposal','recycling')
    if katernikov_props.has_room(box(xx-.22,zz-.22,xx+.22,zz+.22), roads, points, waste):
        katernikov_props.stone_bin(m, xx, zz, block)
    return [({**tags, 'shelter':'no'}, (x,z-3.30), key) if key == SHELTER_STOP else (tags,pos,key)
            for tags,pos,key in points]


def _surveyed_props(m, roads, points, by_road, block):
    waste = ('waste_basket','waste_disposal','recycling')
    for way, x, z in (('782564089',617.6,373.2),('782564094',600.9,-260.75)):
        if way in by_road and katernikov_props.has_room(box(x-.22,z-.22,x+.22,z+.22), roads, points, waste):
            katernikov_props.stone_bin(m, x, z, block)
    for way, x, z in (('965943204',620.05,136.0),('965943208',620.70,146.94)):
        if way in by_road and katernikov_props.has_room(Point(x,z).buffer(.34), roads, points):
            katernikov_props.planter(m, x, z, block)


def _driveway_island_kerb(m, island, roads, block):
    # Street and lawn edges of the two angled runs visible between the
    # garage and courtyard driveways at No. 8. Kerb dimensions are estimates.
    stations = (((619.01,145.11), (619.05,145.25)),
                ((615.99,146.91), (616.23,146.94)),
                ((618.88,149.87), (618.96,149.73)))
    tops = ((166,165,159), (159,160,154), (163,162,156), (156,158,152))
    face = (143,144,138)
    joint = (130,132,126)

    def lerp(a, b, t):
        return (a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t)

    for (front_a, back_a), (front_b, back_b) in zip(stations, stations[1:]):
        footprint = Polygon((front_a, front_b, back_b, back_a))
        if not island.covers(footprint) or not katernikov_props.has_room(footprint, roads, ()):
            continue

        def section(t):
            x, z = lerp(front_a, front_b, t)
            bx, bz = lerp(back_a, back_b, t)
            bevel_x, bevel_z = lerp((x, z), (bx, bz), .18)
            return ((x,0.,z), (bx,0.,bz), (bx,KERB_HEIGHT,bz), (bevel_x,KERB_HEIGHT,bevel_z))

        length = math.dist(front_a, front_b)
        count = math.ceil(length / 1.20)
        half_joint = .006 / length
        for i in range(count):
            a0, a1, a2, a3 = section(i / count + half_joint)
            b0, b1, b2, b3 = section((i + 1) / count - half_joint)
            m.quad(a0, b0, b3, a3, face)
            m.quad(a3, b3, b2, a2, tops[i % len(tops)])
            m.quad(b1, a1, a2, b2, face)
            m.quad(a1, a0, a3, a2, joint)
            m.quad(b0, b1, b2, b3, joint)
        block(footprint, KERB_HEIGHT)


def decorate(m,features,block,register_car):
    areas, roads, points = features
    by_road = {key:(line,width) for _,line,width,key in roads}
    _crossing_kerbs(m, roads, by_road, block)
    _surveyed_props(m, roads, points, by_road, block)
    island = next((p for _, p, key in areas if key == '801376499'), None)
    if island is not None:
        _driveway_island_kerb(m, island, roads, block)
    if CROSSING not in by_road:
        return
    crossing, _ = by_road[CROSSING]
    by_point = {key:pos for _,pos,key in points}
    west, east = sorted((crossing.coords[0],crossing.coords[-1]))
    z = crossing.interpolate(.5, normalized=True).y
    street = unary_union([line.buffer(w*.5, quad_segs=2, join_style='mitre', mitre_limit=2.)
                          for key,(line,w) in by_road.items() if key in STREET_SEGMENTS])

    def edges(s):
        segment = LineString([(west[0]-10.,s),(east[0]+10.,s)])
        section = segment.intersection(street)
        if section.is_empty:
            return west[0], east[0]
        return section.bounds[0], section.bounds[2]

    def road_east(s):
        return edges(s)[1]

    east_approach = None
    for key in APPROACHES:
        if key in by_road:
            line,width = by_road[key]
            approach = dropped_approach(m,line,crossing,width,block)
            if key == EAST_APPROACH:
                east_approach = approach
    for key in DRIVEWAY_CROSSINGS:
        if key in by_road:
            _driveway_approach(m,*by_road[key],block)

    crossing_sign(m,west[0]-.48,z-2.1,-1,block)
    crossing_sign(m,east[0]+.48,z+2.1,1,block)
    _yellow_zebra(m,crossing,street)
    _painted_kerb(m,road_east,z-11.1,z-1.95,block)
    _painted_kerb(m,road_east,z+1.95,z+17.4,block)
    _concrete_ball(m,east[0]+.42,z-1.61,.01,(158,98,87),block)

    if STOP_NODE in by_point:
        bx,bz = by_point[STOP_NODE]
        sidewalk, _ = by_road.get(EAST_SIDEWALK,(None,None))
        end_z = _platform(m,road_east,z,bz,sidewalk,block,approach=east_approach)
        _concrete_ball(m,east[0]+.43,z+1.61,PLATFORM_HEIGHT,(154,153,133),block)
        # The platform node locates the stop. On the 2026 view the timetable
        # pole stands a few metres farther along the same brick strip.
        timetable_z = bz+5.2
        timetable_x = road_east(timetable_z)+(bx-road_east(bz))
        _stop_signs(m,timetable_x,timetable_z,road_east,end_z,block)
        _stop_marking(m, road_east, bz+9.65)

    for i,key in enumerate(BUMPS):
        if key not in by_point:
            continue
        _,s = by_point[key]
        left,right = edges(s)
        _speed_bump(m,left+.34,right-.34,s,block)
        sign_z = s+.68
        _hump_sign(m,road_east(sign_z)+.74,sign_z,1,block,speed_limit=i==1,
                   base=PLATFORM_HEIGHT if i==1 and STOP_NODE in by_point else 0.)

    for s in (38.,72.7,108.8,145.5,181.6,218.4,255.0,291.):
        street_light.lamp(m,edges(s)[0]-.52,s,True,block,lambda *_:None,direction=1)
    # Parallel spaces visible on the western kerb in the street panorama.
    for i,s in enumerate((88.8,95.5,102.3,109.2,116.8)):
        xx = edges(s)[0]+1.27
        bay = box(xx-1.22,s-3.05,xx+1.22,s+3.05)
        outer_parking.place_car(bay,xx,s,0.,f'katernikov-kerb-{i}',GeometryCollection(),register_car,False)
