"""Kapitana Grishchenko 3k2, the second building of kindergarten 78.

OSM way 307078706 is the building; 373599088 is its site. The four OSM
corners give a 67.3 by 25.1 m envelope, two floors and a flat roof. Esri's
north-up imagery shows twin chamfered western projections, narrower ends
and a recess halfway along the eastern elevation. Their offsets and the
roof equipment are interpreted, not surveyed.

The opening photographs show cream render, orange portal fields, a russet
tiled plinth, deep window reveals, blue coping and taller, paired downstairs
lights. The main entrance has a solid blue double door, three steps, side
ramps with blue double rails and a grey paver approach with twin globe lamps.
Seven play shelters follow OSM ways 800523599–800523605. The photographs and
overhead view show their form and colours. Heights, reveal and trim depths,
roof pitches, lamp positions and unphotographed bays are estimates.

Photographs (visual reference only):
https://ds78spb.ru/gallery/istoria_obr_org_8.jpg
https://bpearl.net/upload/medialibrary/522/img_5698.jpg
https://bpearl.net/upload/medialibrary/8f1/img_5491.jpg
https://bpearl.net/press-centr/novosti/novaya-zhemchuzhinka-v-ozherele-zhemchuzhiny/
https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer

In bake.py's main building loop replace the ordinary block(p) for this ID
with add_site(m, p, key, scene, block). Keep shadow bookkeeping. Then use:

    elif block_w_grishchenko.build_facade(m, p, key, t, 0., h):
        continue

add_site emits the exact ground-wall collision, finite stair/ramp/rail
contacts, and only the otherwise missing ground outside the old scene.
build_facade owns the complete shell, roof and visible porch. Both calls are
required once. outer_district skips this old-skyline building.
"""

import math

from shapely import set_precision
from shapely.affinity import affine_transform
from shapely.geometry import Point, Polygon, box
from shapely.geometry.polygon import orient
from shapely.ops import unary_union


OSM_ID = '307078706'
SITE_ID = '373599088'
CREAM = (232, 218, 185)
ORANGE = (211, 119, 84)
PLINTH = (153, 108, 97)
PLINTH_BASE = (123, 115, 102)
BLUE = (47, 84, 101)
DOOR = (35, 55, 65)
ROOF = (132, 142, 139)
METAL = (165, 167, 151)
STONE = (168, 153, 139)
PAVERS = (165, 164, 153)
LOW, HIGH = 7.47, 8.12
THRESHOLD = .45
ENTRANCES = (4.225, 33.5)
RAMP_EDGES = (22.67, 23.92)
RAIL_X = 23.89
GLOBE_LAMPS = ((32.72, 18.5), (32.72, 44.4))

# Local x points east, s south. Interpolate against the actual OSM rectangle,
# keeping all visible work within its extent. Dimensions below are metres.
PLAN = Polygon([
    (5.50, .30), (13.4, .30), (13.4, 1.10), (21.75, 1.10),
    (21.75, 7.35), (22.62, 7.35), (22.62, 29.20), (21.75, 29.20),
    (21.75, 37.80), (22.62, 37.80), (22.62, 59.65), (21.75, 59.65),
    (21.75, 65.90), (13.4, 65.90), (13.4, 66.70), (5.50, 66.70),
    (5.50, 64.35), (3.10, 64.35), (3.10, 59.10), (.40, 57.05),
    (.40, 50.15), (3.10, 48.10), (3.10, 38.30), (5.45, 38.30),
    (5.45, 28.70), (3.10, 28.70), (3.10, 18.90), (.40, 16.85),
    (.40, 9.95), (3.10, 7.90), (3.10, 2.65), (5.50, 2.65),
])

# The four western and three eastern OSM roofs in the local building frame.
# Round the surveyed corners to centimetres and keep the offsets wall-free.
SHELTERS = (
    ((-10.29,29.02),(-18.14,29.07),(-18.17,23.58),(-10.32,23.53)),
    ((-10.25,36.68),(-18.10,36.72),(-18.12,31.94),(-10.28,31.90)),
    ((-10.23,46.65),(-18.23,46.69),(-18.25,41.88),(-10.26,41.83)),
    ((-10.24,60.36),(-17.97,60.44),(-18.02,55.40),(-10.29,55.31)),
    ((49.60,1.48),(41.53,1.52),(41.51,-3.23),(49.58,-3.27)),
    ((49.54,18.17),(41.51,18.21),(41.49,13.35),(49.52,13.31)),
    ((49.78,34.64),(41.74,34.68),(41.72,30.12),(49.75,30.08)),
)


class _Frame:
    def __init__(self, p):
        north = sorted(list(p.exterior.coords)[:-1], key=lambda point: point[1])
        nw, ne = sorted(north[:2])
        sw, _ = sorted(north[2:])
        self.ax, self.az = (ne[0]-nw[0])/25., (ne[1]-nw[1])/25.
        self.bx, self.bz = (sw[0]-nw[0])/67., (sw[1]-nw[1])/67.
        self.tx, self.tz = nw

    def vertex(self, x, y, s):
        return self.tx + self.ax*x + self.bx*s, y, self.tz + self.az*x + self.bz*s

    def polygon(self, shape):
        return affine_transform(shape, [self.ax, self.bx, self.az, self.bz, self.tx, self.tz])


def footprint(p):
    """Ground walls inside the mapped OSM envelope, with recessed bays free."""
    return _Frame(p).polygon(PLAN)


def _polygons(shape):
    if shape.geom_type == 'Polygon' and not shape.is_empty:
        yield shape
    else:
        for part in getattr(shape, 'geoms', ()):
            yield from _polygons(part)


def _prism(m, frame, poly, bottom, top, side, lid):
    world = orient(frame.polygon(poly), sign=-1)
    m.walls(world, bottom, top, side)
    m.slab(world, top, lid)


def _tint(color, delta):
    return tuple(channel+delta for channel in color)


def _wall_strip(panel, left, right, low, high, color, openings, mat=0):
    """Close one horizontal course around its apertures."""
    cursor = left
    for start, end, bottom, top, *_ in sorted(openings):
        if top <= low or bottom >= high or end <= left or start >= right:
            continue
        start, end = max(start, left), min(end, right)
        panel(cursor, start, low, high, color, mat=mat)
        panel(start, end, low, bottom, color, mat=mat)
        panel(start, end, top, high, color, mat=mat)
        cursor = end
    panel(cursor, right, low, high, color, mat=mat)


def _reveal(m, point, panel, opening, plaster, projecting_sill):
    left, right, low, high, kind, sample = opening
    depth = -.24 if kind == 'door' else -.16

    def ledge(y, inside, outside, color):
        m.quad(point(left,y,inside), point(right,y,inside),
               point(right,y,outside), point(left,y,outside), color)

    m.quad(point(left,low,0), point(left,low,depth), point(left,high,depth),
           point(left,high,0), _tint(plaster,-27))
    m.quad(point(right,low,depth), point(right,low,0), point(right,high,0),
           point(right,high,depth), _tint(plaster,-19))
    ledge(high, depth, 0, _tint(plaster, -47))
    if kind == 'door':
        # A continuous threshold from the last tread to the door casing.
        ledge(low, depth, 0, STONE)
        middle = (left+right)*.5
        jamb = .054
        casing = (53, 51, 49)
        panel(left,left+jamb,low,high,casing,depth)
        panel(right-jamb,right,low,high,casing,depth)
        panel(left+jamb,right-jamb,high-jamb,high,casing,depth)
        panel(left+jamb,middle-.012,low,high-jamb,DOOR,depth)
        panel(middle-.012,middle+.012,low,high-jamb,(26,39,47),depth)
        panel(middle+.012,right-jamb,low,high-jamb,_tint(DOOR, 3),depth)
        handle_l, handle_r, handle_y = middle+.045, middle+.16, 1.44
        metal = (27,32,35)
        panel(handle_l,handle_r,handle_y,handle_y+.035,metal,depth+.025)
        for y in (handle_y, handle_y+.035):
            m.quad(point(handle_l,y,depth),point(handle_r,y,depth),
                   point(handle_r,y,depth+.025),point(handle_l,y,depth+.025),metal)
        for at in (handle_l, handle_r):
            m.quad(point(at,handle_y,depth),point(at,handle_y,depth+.025),
                   point(at,handle_y+.035,depth+.025),point(at,handle_y+.035,depth),metal)
        lamp_y = high+.24
        for index in range(8):
            a,b = index*math.tau/8, (index+1)*math.tau/8
            def rim(angle, radius, offset):
                return point(middle+radius*math.cos(angle),lamp_y+radius*math.sin(angle),offset)
            m.quad(rim(a,.112,0.),rim(b,.112,0.),rim(b,.084,.047),rim(a,.084,.047),(117,122,112))
            m.tri(point(middle,lamp_y,.047),rim(a,.084,.047),rim(b,.084,.047),(201,201,180))
        return

    lip = .073 if projecting_sill else 0.
    ledge(low, depth, lip, BLUE)
    if projecting_sill:
        panel(left, right, low-.042, low, _tint(BLUE, -7), lip)
        ledge(low-.042, 0, lip, _tint(BLUE, -13))
        for at in (left, right):
            m.quad(point(at,low-.042,0), point(at,low-.042,lip),
                   point(at,low,lip), point(at,low,0), BLUE)
    if kind == 'vent':
        pitch = (high-low)/5
        for index in range(5):
            y = low+index*pitch
            panel(left, right, y, y+pitch*.43, (125,128,115), depth+.035)
            panel(left, right, y+pitch*.43, y+pitch, (75,80,74), depth)
            ledge(y+pitch*.43, depth, depth+.035, (105,109,98))
        return
    # The existing atlas supplies the glass and its transom. A narrow opening
    # samples only one sash to avoid a second, implausibly thin vertical bar.
    a, b = (.028, .97) if kind == 'wide' else (.045, .49)
    panel(left, right, low, high, BLUE, depth, 39,
          ((sample+a,.025),(sample+b,.025),(sample+b,.974),(sample+a,.974)))


def _elevation(m, frame, a, b, base):
    dx, ds = b[0]-a[0], b[1]-a[1]
    length = math.hypot(dx, ds)
    ux, us = dx/length, ds/length
    # PLAN is traversed clockwise for outward faces in the east/up/south mesh.
    def point(at, height, offset):
        return frame.vertex(a[0]+at*ux-us*offset, base+height, a[1]+at*us+ux*offset)

    def panel(left, right, low, high, color, offset=0., mat=0, uv=None):
        if right-left < .001 or high-low < .001:
            return
        vertices = (point(left, low, offset), point(right, low, offset),
                    point(right, high, offset), point(left, high, offset))
        if mat == 23:
            uv = ((left/.48,0.),(right/.48,0.),(right/.48,1.),(left/.48,1.))
        m.quad(*vertices, color, mat, uv)

    mx, ms = (a[0]+b[0])*.5, (a[1]+b[1])*.5
    east_recess = abs(mx-21.75) < .001 and abs(dx) < .001
    center_entry = east_recess and 29 < ms < 38
    north_entry = east_recess and ms < 7.35
    entry = center_entry or north_entry
    east_wing = abs(mx-22.62) < .002 and length > 15.
    east_step = mx > 13.39 and (ms < 7.35 or 29.2 < ms < 37.8 or ms > 59.65)
    face_top = LOW if east_step else HIGH
    plaster = _tint(CREAM, (-3, 0, 2, -1)[int(mx*11+ms*7)%4])
    sill, lintel = (1.02,3.03) if east_wing else (1.04,3.06)
    openings = []

    def window(mid, width, low, high, kind, sample):
        openings.append((mid-width/2, mid+width/2, low, high, kind, sample))

    if length >= 3.05:
        count = 9 if east_wing else max(1, round(length/(3.12 if entry else 3.42)))
        pitch = length/count
        for i in range(count):
            middle = (i+.5)*pitch
            sample = (6,7,5,7)[(i+int(mx+ms))%4]
            window(middle, min(1.55 if east_wing else 1.70, .64*pitch),
                   4.70, 6.38 if entry else 6.57, 'wide', sample)
            if entry:
                if center_entry and i != count//2:
                    window(middle, 1.18, 1.10, 3.10, 'wide', sample)
                continue
            if east_wing:
                if ms < 30 and i == 5:
                    window(middle, .46, 2.43, 3.00, 'vent', 0)
                else:
                    for shift in ((-.45, .45) if i%3 != 1 else (0.,)):
                        window(middle+shift, .59, sill, lintel, 'narrow', sample)
                if ms < 30 and i == 2:
                    window(middle-.24, 1.18, .19, .52, 'wide', 7)
            else:
                window(middle, min(1.39, .59*pitch), sill, lintel, 'wide', 2+i%3)

    middle = length*.5
    if center_entry:
        window(middle, 1.32, THRESHOLD, 2.67, 'door', 0)
    elif north_entry:
        window(middle, 1.32, THRESHOLD, 2.65, 'wide', 6)

    for low, high, color, mat in ((0.,.145,PLINTH_BASE,23),(.145,.655,PLINTH,23),
                                  (.655,.701,BLUE,0),(face_top-.14,face_top,BLUE,0)):
        _wall_strip(panel, 0, length, low, high, color, openings, mat)
    if entry:
        # The lower jambs interrupt the orange colour field beneath the canopy.
        low_bands = ((0.,.55,plaster),(.55,middle-.99,ORANGE),
                     (middle-.99,middle-.78,plaster),(middle-.78,middle+.78,ORANGE),
                     (middle+.78,middle+.99,plaster),(middle+.99,length-.55,ORANGE),
                     (length-.55,length,plaster))
        for left, right, color in low_bands:
            _wall_strip(panel,left,right,.701,3.48,color,openings)
        for left,right,color in ((0.,.44,plaster),(.44,length-.44,ORANGE),
                                 (length-.44,length,plaster)):
            _wall_strip(panel,left,right,3.48,6.42,color,openings)
        panel(0,length,6.42,face_top-.14,plaster)
    else:
        for low, high in ((.701,sill),(sill,lintel),(lintel,4.70),(4.70,6.57),
                          (6.57,face_top-.14)):
            _wall_strip(panel,0,length,low,high,plaster,openings)
    for opening in openings:
        _reveal(m,point,panel,opening,ORANGE if entry else plaster,
                (entry or east_wing) and opening[2] < 4. and opening[2] != THRESHOLD)


def _landing(c):
    return box(21.75, c-1.10, 23.95, c+1.10)


def _steps(c):
    for index in range(3):
        outer = 24.88-.31*index
        yield box(outer-.31, c-1.10, outer, c+1.10), .15*(index+1)


def _ramp(direction, fraction):
    return 33.5+direction*(1.10+7.60*fraction), THRESHOLD*(1.-fraction)


def _cheeks(center):
    for lo, hi in ((center-1.27, center-1.10), (center+1.10, center+1.27)):
        yield box(23.95, lo, 24.88, hi)


def _pipe(m, frame, x, stations, radius, color, sides=6):
    """A round tube along a polyline in the vertical section of the east facade."""
    rings = []
    for i, (s, y) in enumerate(stations):
        a, b = stations[max(0,i-1)], stations[min(i+1,len(stations)-1)]
        ds, dy = b[0]-a[0], b[1]-a[1]
        length = math.hypot(ds,dy)
        section = []
        for j in range(sides):
            angle = j*math.tau/sides
            radial = radius*math.sin(angle)/length
            section.append(frame.vertex(x+radius*math.cos(angle),y+radial*ds,s-radial*dy))
        rings.append(section)
    for a, b in zip(rings,rings[1:]):
        for i in range(sides):
            j = (i+1)%sides
            m.quad(a[i],a[j],b[j],b[i],color)


def _tread(m, frame, shape, height, center, color=STONE):
    left, near, right, far = shape.bounds
    corners = ((left,near),(right,near),(right,far),(left,far))
    m.quad(*(frame.vertex(x,height,s) for x,s in corners),color,24,
           [((s-center)/.38,(right-x)/(right-left)) for x,s in corners])


def _small_light(m, frame, x, y, s, radius):
    xx, _, zz = frame.vertex(x, y, s)
    m.rings([(xx,y-.065,zz,radius*.72,radius*.72),
             (xx,y-.03,zz,radius,radius),(xx,y,zz,radius,radius)],
            (182,182,162),n=8)
    m.slab(Point(xx,zz).buffer(radius*.72,quad_segs=2),y-.065,(220,217,195))


def _porches(m, frame, base):
    for center in ENTRANCES:
        main = center > 10
        _tread(m,frame,_landing(center),base+THRESHOLD,center,_tint(STONE,-7))
        # Neither the back against the wall nor the landing-to-tread seam is
        # exposed. The two side ramps join at full landing height.
        spans = ((21.75,RAMP_EDGES[0]),(RAMP_EDGES[1],23.95)) if main else ((21.75,23.95),)
        for s in (center-1.10,center+1.10):
            for left,right in spans:
                m.quad(frame.vertex(left,base,s), frame.vertex(right,base,s),
                       frame.vertex(right,base+THRESHOLD,s), frame.vertex(left,base+THRESHOLD,s), PLINTH)
        if main:
            for cheek in _cheeks(center):
                _prism(m,frame,cheek,base,base+THRESHOLD+.055,PLINTH,_tint(STONE, -6))
        for tread, height in _steps(center):
            # Tread and exposed outer riser; share inner and side edges without
            # stacking closed boxes with coincident vertical faces.
            _tread(m,frame,tread,base+height,center)
            left, near, right, far = tread.bounds
            def pt(x, y, s):
                return frame.vertex(x, base+y, s)
            m.quad(pt(right,height-.15,far), pt(right,height-.15,near),
                   pt(right,height,near), pt(right,height,far), PLINTH,23,
                   [((s-center)/.38,y) for s,y in ((far,0),(near,0),(near,1),(far,1))])
            if not main:
                for side in (near, far):
                    m.quad(pt(left,0,side), pt(right,0,side), pt(right,height,side),
                           pt(left,height,side), PLINTH)
        canopy_half = 6.55 if main else 2.87
        canopy = box(21.75, center-canopy_half, 24.54, center+canopy_half)
        # Where the canopy meets a projecting cream wing it joins the wall
        # exactly. Avoid horizontal faces extending behind the wall.
        canopy = canopy.difference(PLAN)
        world = orient(frame.polygon(canopy), sign=-1)
        m.slab(world, base+3.48, CREAM)
        for a,b in _edges(canopy.boundary.difference(PLAN.boundary)):
            for lo,hi,color in ((3.48,3.68,CREAM),(3.68,3.79,BLUE)):
                m.quad(frame.vertex(a[0],base+lo,a[1]), frame.vertex(b[0],base+lo,b[1]),
                       frame.vertex(b[0],base+hi,b[1]), frame.vertex(a[0],base+hi,a[1]), color)
        m.slab(world, base+3.79, METAL)
        for shift in ((-2.46,2.46) if main else (0.,)):
            _small_light(m,frame,23.72,base+3.48,center+shift,.125)
    for direction in (-1, 1):
        def ramp_point(x, fraction, extra=0.):
            s, y = _ramp(direction, fraction)
            return frame.vertex(x, base+y+extra, s)
        left, right = RAMP_EDGES
        corners = ((left,0),(right,0),(right,1),(left,1))
        m.quad(*(ramp_point(x,f) for x,f in corners),STONE,24,
               [((_ramp(direction,f)[0]-33.50)/.38,x-21.75) for x,f in corners])
        s0, _ = _ramp(direction, 0)
        s1, _ = _ramp(direction, 1)
        for x in RAMP_EDGES:
            m.tri(frame.vertex(x,base,s0), ramp_point(x,0), frame.vertex(x,base,s1), PLINTH)
        # The two steel tubes join in a round return at the bottom of the ramp.
        rail = [(s0,base+.45+.573),(s1,base+.573),
                (s1+direction*.113,base+.619),(s1+direction*.158,base+.738),
                (s1+direction*.113,base+.857),(s1,base+.903),
                (s0,base+.45+.903)]
        _pipe(m,frame,RAIL_X,rail,.026,BLUE)
        for k in range(5):
            s, y = _ramp(direction, k/4)
            _pipe(m,frame,RAIL_X,[(s,base+y),(s,base+y+.903)],.023,BLUE)


def _edges(geometry):
    if geometry.geom_type in ('LineString','LinearRing'):
        yield from zip(geometry.coords, list(geometry.coords)[1:])
    else:
        for part in getattr(geometry, 'geoms', ()):
            yield from _edges(part)


def _roof(m, frame, base):
    low, high = base+LOW, base+HIGH
    recesses = unary_union([box(13.4, lo, 25., hi)
                           for lo, hi in ((0.,7.35),(29.20,37.80),(59.65,67.))])
    high_plan = PLAN.difference(recesses)
    for shape, level in ((PLAN.intersection(recesses), low), (high_plan, high)):
        for poly in _polygons(shape):
            m.slab(frame.polygon(poly), level, ROOF)
    # Shared step faces only. The elevations already cover the outside outline.
    for a,b in _edges(high_plan.boundary.intersection(recesses).difference(PLAN.boundary)):
        m.quad(frame.vertex(a[0], low, a[1]), frame.vertex(b[0], low, b[1]),
               frame.vertex(b[0], high, b[1]), frame.vertex(a[0], high, a[1]), CREAM)
    rail_color = (128, 148, 150)
    ends = [29.38+i*1.64 for i in range(6)]
    _pipe(m,frame,21.68,[(ends[0],low+.47),(ends[-1],low+.47)],.019,rail_color,4)
    for s in ends:
        _pipe(m,frame,21.68,[(s,low),(s,low+.47)],.018,rail_color,4)
    _pipe(m,frame,21.68,[(s,low+(.07 if i%2==0 else .44)) for i,s in enumerate(ends)],.014,rail_color,4)
    for center in (5.6,61.4):
        housing = box(14.15, center-1.70, 18.50, center+1.70)
        _prism(m, frame, housing, low, base+8.77, CREAM, METAL)
        for x in (15.15,17.20):
            vent = box(x-.28,center-.30,x+.28,center+.30)
            _prism(m, frame, vent, base+8.77, base+9.16, PLINTH, ROOF)


def _shed(m, frame, footprint, block):
    left, near, right, far = footprint.bounds
    east_side = left > 0
    pad_y = .055
    pad = footprint.buffer(-.10, join_style='mitre')
    world_pad = orient(frame.polygon(pad), sign=-1)
    m.slab(world_pad,pad_y,(153,148,135),38,lambda x,z: (2.,0.))
    m.walls(world_pad,0.,pad_y,(141,137,123))
    block(world_pad,pad_y)

    def underside(x):
        slope = (x-left)/(right-left)
        return 2.43+.28*(1.-slope if east_side else slope)

    ring = list(orient(footprint,sign=-1).exterior.coords)[:-1]
    bottom = [frame.vertex(x,underside(x),s) for x,s in ring]
    top = [frame.vertex(x,underside(x)+.13,s) for x,s in ring]
    m.quad(*top,(196,197,187))
    m.quad(*reversed(bottom),(173,170,151))
    for i,j in ((0,1),(1,2),(2,3),(3,0)):
        m.quad(bottom[i],bottom[j],top[j],top[i],(174,178,167))
    posts = [(x,s) for x in (left+.26,right-.26) for s in (near+.25,far-.25)]
    posts.append((left+.26 if east_side else right-.26,(near+far)*.5))
    for x,s in posts:
        post = orient(frame.polygon(box(x-.0625,s-.0625,x+.0625,s+.0625)),sign=-1)
        m.walls(post,pad_y,underside(x),(112,129,112))
        block(post,underside(x),step=False)

    # Leave both sides and the whole play-facing elevation open.
    back = right-.35 if east_side else left+.35
    screen = box(back-.04,near+.40,back+.04,far-.40)
    world_screen = orient(frame.polygon(screen),sign=-1)
    m.walls(world_screen,pad_y,.60,(66,105,76))
    m.walls(world_screen,.60,.91,(194,164,74))
    m.slab(world_screen,.91,(163,138,70))
    block(world_screen,.91,step=False)


def _globe_lamp(m, frame, x, s, block):
    xx, _, zz = frame.vertex(x,0.,s)
    m.rings([(xx,0.,zz,.098,.098),(xx,.20,zz,.058,.058),
             (xx,3.14,zz,.044,.044)],(106,122,123),n=6)
    block(Point(xx,zz).buffer(.098,quad_segs=2),3.14,step=False)
    for side in (-1,1):
        arm = [(s+side*ds,y) for ds,y in
               ((0.,3.10),(.17,3.42),(.49,3.57),(.81,3.46),(1.02,3.14))]
        _pipe(m,frame,x,arm,.028,(125,139,139),4)
        sx, _, sz = frame.vertex(x,0.,s+side*1.02)
        m.rings([(sx,y,sz,r,r) for y,r in
                 ((2.82,.042),(2.91,.144),(3.06,.144),(3.15,.042))],
                (225,225,216),n=6)
        for y in (2.82,3.15):
            points = [(sx+.042*math.cos(i*math.tau/6),sz+.042*math.sin(i*math.tau/6))
                      for i in range(6)]
            m.slab(Polygon(points),y,(216,216,206))


def build_facade(m, p, key, t, base, h):
    """Existing facade callback. A true return owns all wall and roof draws."""
    if key != OSM_ID:
        return False
    frame = _Frame(p)
    ring = orient(PLAN, sign=-1).exterior.coords
    for a,b in zip(ring, list(ring)[1:]):
        _elevation(m, frame, a, b, base)
    _roof(m, frame, base)
    _porches(m, frame, base)
    return True


def add_site(m, p, key, core, block):
    """Replace the default block(p) ONLY for this ID. Call independently of the mesh hook."""
    if key != OSM_ID:
        return False
    frame = _Frame(p)
    block(frame.polygon(PLAN))
    occupied = [PLAN]
    for center in ENTRANCES:
        for shape, level in [(_landing(center), THRESHOLD), *_steps(center)]:
            block(frame.polygon(shape), level)
            occupied.append(shape)
    for cheek in _cheeks(33.5):
        block(frame.polygon(cheek),THRESHOLD+.055,step=False)
        occupied.append(cheek)
    for direction in (-1, 1):
        # World.raised stores a constant height per polygon. Sixteen mid-height
        # strips put feet within 1.41 cm of the smooth 5.9% visible ramp.
        for k in range(16):
            a, ya = _ramp(direction, k/16)
            b, yb = _ramp(direction, (k+1)/16)
            strip = box(RAMP_EDGES[0],min(a,b),RAMP_EDGES[1],max(a,b))
            height = (ya+yb)*.5
            block(frame.polygon(strip), height)
            rail = box(RAIL_X-.03,min(a,b),RAIL_X+.03,max(a,b))
            block(frame.polygon(rail), height+.932, step=False)
            occupied.append(strip)
        end, _ = _ramp(direction, 1.)
        runout = end+direction*.184
        block(frame.polygon(box(RAIL_X-.03,min(end,runout),RAIL_X+.03,max(end,runout))),
              .903,step=False)
    for corners in SHELTERS:
        _shed(m,frame,Polygon(corners),block)
    for x,s in GLOBE_LAMPS:
        _globe_lamp(m,frame,x,s,block)
    # Outside the legacy scene outer_district._terrain subtracts the original
    # building rectangle. Restore the exposed sliver at the same datum,
    # with grey paving where the entrance walk meets the original envelope.
    fill = set_precision(p.difference(frame.polygon(unary_union(occupied))).difference(core), .0001)
    apron = set_precision(frame.polygon(box(21.75,.30,25.,66.70)), .0001)
    for surface,color,grain in ((fill.difference(apron),(177,173,163),2.),
                                (fill.intersection(apron),PAVERS,0.)):
        for poly in _polygons(surface):
            m.slab(poly.simplify(.0002),0.,color,38,lambda x,z: (grain,0.))
    return True
