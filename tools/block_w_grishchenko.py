"""Kapitana Grishchenko 3k2, the second building of kindergarten 78.

OSM way 307078706 is the building; 373599088 is its site. The four OSM
corners give a 67.3 by 25.1 m envelope, two floors and a flat roof. Esri's
north-up imagery shows twin chamfered western projections, narrower ends
and a recess halfway along the eastern elevation. Their offsets and the
roof equipment are interpreted, not surveyed.

The institution's opening-day photograph shows cream render, orange portal
fields, a russet plinth, blue-grey copings, broad upstairs glazing and pairs
of narrower downstairs lights. It also shows the central landing, three
steps, side ramps and blue rails. The 8.12/7.47 m copings, 0.45 m threshold,
three 0.15 m rises, ramp length and the window positions are estimates.
The other elevations use the same vocabulary with approximate bay spacing.

Photographs (visual reference only):
https://ds78spb.ru/gallery/istoria_obr_org_8.jpg
https://bpearl.net/upload/medialibrary/522/img_5698.jpg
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
from shapely.geometry import Polygon, box
from shapely.geometry.polygon import orient
from shapely.ops import unary_union


OSM_ID = '307078706'
SITE_ID = '373599088'
CREAM = (237, 222, 186)
ORANGE = (213, 118, 84)
PLINTH = (151, 103, 93)
BLUE = (44, 83, 99)
ROOF = (132, 142, 139)
METAL = (165, 167, 151)
STONE = (171, 147, 132)
LOW, HIGH = 7.47, 8.12
THRESHOLD = .45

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


def _elevation(m, frame, a, b, base):
    dx, ds = b[0]-a[0], b[1]-a[1]
    length = math.hypot(dx, ds)
    ux, us = dx/length, ds/length
    # PLAN is traversed clockwise for outward faces in the east/up/south mesh.
    def point(at, height, offset):
        return frame.vertex(a[0]+at*ux-us*offset, base+height, a[1]+at*us+ux*offset)

    def panel(left, right, low, high, color, offset=0., sample=None):
        vertices = (point(left, low, offset), point(right, low, offset),
                    point(right, high, offset), point(left, high, offset))
        if sample is None:
            m.quad(*vertices, color)
        else:
            uv = ((sample+.002,.002), (sample+.998,.002),
                  (sample+.998,.998), (sample+.002,.998))
            m.quad(*vertices, color, 39, uv)

    mx, ms = (a[0]+b[0])*.5, (a[1]+b[1])*.5
    east_recess = abs(mx-21.75) < .001 and abs(dx) < .001
    center_entry = east_recess and 29 < ms < 38
    north_entry = east_recess and ms < 7.35
    east_step = mx > 13.39 and (ms < 7.35 or 29.2 < ms < 37.8 or ms > 59.65)
    face_top = LOW if east_step else HIGH
    panel(0, length, .01, .67, PLINTH)
    if center_entry or north_entry:
        margin = .58 if center_entry else .83
        panel(0, margin, .67, face_top-.14, CREAM)
        panel(margin, length-margin, .67, face_top-.14, ORANGE)
        panel(length-margin, length, .67, face_top-.14, CREAM)
        # The upper cream lintel and orange vertical piers enclose the glazing.
        panel(margin, length-margin, 6.53, face_top-.14, CREAM, .027)
    else:
        panel(0, length, .67, face_top-.14, CREAM)
    panel(0, length, face_top-.14, face_top, BLUE)
    if length < 3.05:
        return
    count = max(1, round(length/(3.15 if mx > 20 else 3.42)))
    pitch = length/count
    entry = center_entry or north_entry
    for i in range(count):
        middle = (i+.5)*pitch
        width = min(1.98, .67*pitch)
        sample = (6,7,5,7)[i%4]
        panel(middle-width/2, middle+width/2, 4.75, 6.48, BLUE, .042, sample)
        panel(middle-width/2-.045, middle+width/2+.045, 4.67, 4.75, BLUE, .052)
        panel(middle-width/2, middle+width/2, 5.96, 6.005, METAL, .063)
        if entry and abs(middle-length*.5) < 1.27:
            continue
        if abs(mx-22.62) < .002 and i%3 != 1:
            for shift in (-.61, .61):
                panel(middle+shift-.39, middle+shift+.39, 1.10, 3.14, BLUE, .04, sample)
                panel(middle+shift-.39, middle+shift+.39, 2.66, 2.705, METAL, .063)
        else:
            width = min(.84 if abs(mx-22.62) < .002 else 1.45, .62*pitch)
            panel(middle-width/2, middle+width/2, 1.12, 3.08, BLUE, .04, 2+i%3)
    if entry:
        middle = length*.5
        panel(middle-.69, middle+.69, THRESHOLD, 2.65, BLUE, .068)
        panel(middle-.52, middle-.03, .96, 2.43, METAL, .09, 2)
        panel(middle+.03, middle+.52, .96, 2.43, METAL, .09, 3)


def _landing(c):
    return box(21.75, c-1.10, 23.95, c+1.10)


def _steps(c):
    for index in range(3):
        outer = 24.88-.31*index
        yield box(outer-.31, c-1.10, outer, c+1.10), .15*(index+1)


def _ramp(direction, fraction):
    return 33.5+direction*(1.10+7.60*fraction), THRESHOLD*(1.-fraction)


def _porches(m, frame, base):
    for center in (4.225, 33.5):
        m.slab(frame.polygon(_landing(center)), base+THRESHOLD, STONE)
        # Neither the back against the wall nor the landing-to-tread seam is
        # exposed. The two side ramps join at full landing height.
        spans = ((21.75,22.67),(23.92,23.95)) if center > 10 else ((21.75,23.95),)
        for s in (center-1.10,center+1.10):
            for left,right in spans:
                m.quad(frame.vertex(left,base,s), frame.vertex(right,base,s),
                       frame.vertex(right,base+THRESHOLD,s), frame.vertex(left,base+THRESHOLD,s), PLINTH)
        for tread, height in _steps(center):
            # Tread and exposed outer riser; share inner and side edges without
            # stacking closed boxes with coincident vertical faces.
            m.slab(frame.polygon(tread), base+height, STONE)
            left, near, right, far = tread.bounds
            def pt(x, y, s):
                return frame.vertex(x, base+y, s)
            m.quad(pt(right,height-.15,far), pt(right,height-.15,near),
                   pt(right,height,near), pt(right,height,far), PLINTH)
            for side in (near, far):
                m.quad(pt(left,0,side), pt(right,0,side), pt(right,height,side),
                       pt(left,height,side), PLINTH)
        canopy_half = 6.55 if center > 10 else 2.87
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
    for direction in (-1, 1):
        def ramp_point(x, fraction, extra=0.):
            s, y = _ramp(direction, fraction)
            return frame.vertex(x, base+y+extra, s)
        m.quad(ramp_point(22.67,0), ramp_point(23.92,0), ramp_point(23.92,1), ramp_point(22.67,1), STONE)
        s0, _ = _ramp(direction, 0)
        s1, _ = _ramp(direction, 1)
        for x in (22.67, 23.92):
            m.tri(frame.vertex(x,base,s0), ramp_point(x,0), frame.vertex(x,base,s1), PLINTH)
        # Two slender rectangular blue rails follow the continuous incline.
        for height in (.55, .88):
            a,b,c,d = [ramp_point(x, f, height+dy) for x,f,dy in
                       ((23.86,0,0),(23.92,0,0),(23.92,1,0),(23.86,1,0))]
            aa,bb,cc,dd = [(x,y+.052,z) for x,y,z in (a,b,c,d)]
            m.quad(aa,bb,cc,dd,BLUE)
            m.quad(a,d,dd,aa,BLUE)
            m.quad(b,c,cc,bb,BLUE)
        for k in range(5):
            s, y = _ramp(direction, k/4)
            m.walls(frame.polygon(box(23.868,s-.032,23.912,s+.032)), base+y, base+y+.88, BLUE)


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
    for center in (5.6,61.4):
        housing = box(14.15, center-1.70, 18.50, center+1.70)
        _prism(m, frame, housing, low, base+8.77, CREAM, METAL)
        for x in (15.15,17.20):
            vent = box(x-.28,center-.30,x+.28,center+.30)
            _prism(m, frame, vent, base+8.77, base+9.16, PLINTH, ROOF)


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
    for center in (4.225, 33.5):
        for shape, level in [(_landing(center), THRESHOLD), *_steps(center)]:
            block(frame.polygon(shape), level)
            occupied.append(shape)
    for direction in (-1, 1):
        # World.raised stores a constant height per polygon. Sixteen mid-height
        # strips put feet within 1.41 cm of the smooth 5.9% visible ramp.
        for k in range(16):
            a, ya = _ramp(direction, k/16)
            b, yb = _ramp(direction, (k+1)/16)
            strip = box(22.67,min(a,b),23.92,max(a,b))
            height = (ya+yb)*.5
            block(frame.polygon(strip), height)
            rail = box(23.86,min(a,b),23.92,max(a,b))
            block(frame.polygon(rail), height+.932, step=False)
            occupied.append(strip)
    # Outside the legacy scene outer_district._terrain subtracts the original
    # building rectangle. Restore just the exposed sliver at the same datum.
    fill = set_precision(p.difference(frame.polygon(unary_union(occupied))).difference(core), .0001)
    for poly in _polygons(fill):
        m.slab(poly.simplify(.0002), 0., (177,173,163), 38, lambda x,z: (0.,0.))
    return True
