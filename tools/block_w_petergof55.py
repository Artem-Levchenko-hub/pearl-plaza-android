"""Zhemchuzhinka, Peterhof Highway 55k2, first building (2010).

OSM way 95495625 fixes the 1,387.1 m² outline, three floors and flat roof.
Way 137033230 is the grounds; way 137036003 is the walk south of the entrance.
The kindergarten's photograph shows the dark brick, buff bands, white window
frames, plinth openings and three-bay stone loggia with an arched upper light:
https://ds78spb.ru/gallery/istoria_obr_org_2.jpg
https://ds78spb.ru/_istoriya_obrazovatelnoy_organizatsii.html
https://ds78.krsl.gov.spb.ru/about.html

The roof elevations, opening sizes, depth of the balcony, stair dimensions
and unphotographed elevations are estimates. The original OSM obstruction
covers the shell, including the exterior-only stair and balcony relief.
"""

import math

from shapely import affinity
from shapely.geometry import box
from shapely.geometry.polygon import orient
from shapely.ops import unary_union


OSM_ID = '95495625'
PARCEL_ID = '137033230'
# Keep the brown brick distinct from the warmer buff bands.
BRICK = (142, 108, 97)
BRICK_VARIANTS = (BRICK, (146, 112, 100), (139, 104, 94))
BUFF = (189, 147, 110)
STONE = (200, 184, 160)
PLINTH = (145, 119, 103)
PORCH_WALL = (111, 86, 77)
PORCH_FRAME = (165, 159, 146)
COPING = (77, 67, 63)
ROOF = (104, 102, 98)
WHITE = (230, 224, 208)
GLASS = (67, 83, 86)
GUARD = (185, 175, 154)
LOW_ROOF, HIGH_ROOF, CROWN = 8.05, 11.55, 13.05
PORCH_HALF = 4.65
BALCONY_DEPTH = 1.32
PORCH_BACK = 1.86
GROUND, STOOP, SECOND_DECK = .02, .62, 4.35


class _Facade:
    """Vertical face in metres, with depth positive into the building."""

    def __init__(self, mesh, a, b):
        self.mesh = mesh
        self.a = a
        self.length = math.dist(a, b)
        self.dx = (b[0] - a[0]) / self.length
        self.dz = (b[1] - a[1]) / self.length

    def pt(self, u, y, depth=0.):
        return (self.a[0] + self.dx*u + self.dz*depth, y,
                self.a[1] + self.dz*u - self.dx*depth)

    def panel(self, coords, color, mat=0, uv=None):
        if uv is None:
            if mat == 16:
                # Scale the atlas courses to .284 x .080 m brick.
                uv = [(u*3.95, y*1.68) for u, y, _ in coords]
                # Keep shaded faces above the baked red-channel threshold
                # that switches these courses to large granite joints.
                light = .80+.12*(.50*self.dz+.85*self.dx)
                scale = max(1.,112./(color[0]*light))
                color = tuple(round(c*scale) for c in color)
            elif mat == 26:
                # Reflect using the outward wall normal encoded as yaw.
                uv = [(math.atan2(self.dx,-self.dz),0.)]*4
            else:
                uv = [(u+d, y) for u, y, d in coords]
        self.mesh.quad(*(self.pt(*p) for p in coords), color, mat, uv)

    def face(self, u0, u1, y0, y1, color, mat=16, depth=0., uv=None):
        if u1-u0 < .002 or y1-y0 < .002:
            return
        self.panel(((u0,y0,depth), (u1,y0,depth),
                    (u1,y1,depth), (u0,y1,depth)), color, mat, uv)

    def side(self, u, y0, y1, front, back, color, *, left, mat=0):
        points = ((u,y0,front), (u,y1,front), (u,y1,back), (u,y0,back))
        self.panel(points if left else points[::-1], color, mat)

    def ledge(self, u0, u1, y, front, back, color, mat=0, *, underside=False):
        points = ((u0,y,front), (u1,y,front), (u1,y,back), (u0,y,back))
        points = points[::-1] if underside else points
        self.panel(points, color, mat, [(u,d) for u, _, d in points])

    def solid(self, u0, u1, y0, y1, front, back, color, mat=0, *,
              caps=True, ends=(True,True), back_face=True):
        self.face(u0,u1,y0,y1,color,mat,front)
        if back_face:
            self.panel(((u1,y0,back), (u0,y0,back),
                        (u0,y1,back), (u1,y1,back)), color, mat)
        if ends[0]:
            self.side(u0,y0,y1,front,back,color,left=True,mat=mat)
        if ends[1]:
            self.side(u1,y0,y1,front,back,color,left=False,mat=mat)
        if caps:
            self.ledge(u0,u1,y1,front,back,color,mat)
            self.ledge(u0,u1,y0,front,back,color,mat,underside=True)


def _window(f, u0, u1, sill, lintel, alternate, depth=0., frame=WHITE):
    """Two cladding atlas pane crops and a pale transom."""
    top = 396 if alternate else 332
    left, right = 1043.5 / 2048, 1089.5 / 2048
    high, low = top / 2048, (top + 36) / 2048
    if depth == 0.:
        f.face(u0,u1,sill,lintel,frame,34,depth,
               [(left,low),(right,low),(right,high),(left,high)])
        return
    middle = high + (low-high)*.22
    transom = lintel-.44
    f.face(u0,u1,sill,transom,frame,34,depth,
           [(left,low),(right,low),(right,middle),(left,middle)])
    f.face(u0,u1,transom,transom+.075,frame,0,depth)
    f.face(u0,u1,transom+.075,lintel,frame,34,depth,
           [(left,middle),(right,middle),(right,high),(left,high)])


def _recess(f, left, right, sill, head, depth):
    jamb = (137, 101, 84)
    f.side(left,sill,head,0.,depth,jamb,left=False,mat=20)
    f.side(right,sill,head,0.,depth,jamb,left=True,mat=20)
    f.ledge(left,right,head,0.,depth,jamb,20,underside=True)
    # A pale sill projects over the facing brick on the garden elevation.
    nose = -.058
    f.ledge(left,right,sill,nose,depth,WHITE,20)
    f.face(left,right,sill-.044,sill,STONE,20,nose)
    f.ledge(left,right,sill-.044,nose,0.,STONE,20,underside=True)
    f.side(left,sill-.044,sill,nose,0.,STONE,left=True,mat=20)
    f.side(right,sill-.044,sill,nose,0.,STONE,left=False,mat=20)


def _plinth(f, start, end, detailed):
    """The low window groups have rounded stone heads on the garden side."""
    if not detailed or end-start < 6.5:
        f.face(start,end,GROUND,.67,PLINTH,20)
        return
    count = max(1, round((end-start)/6.8))
    pitch, last = (end-start)/count, start
    for i in range(count):
        mid = start+(i+.5)*pitch
        left, right = mid-1.07, mid+1.07
        sill = .15
        f.face(last,left,GROUND,.67,PLINTH,20)
        f.face(left,right,GROUND,sill,PLINTH,20)
        stops = ((left,.40), (left+.18,.49), (right-.18,.49), (right,.40))
        depth = .16
        f.side(left,sill,stops[0][1],0.,depth,STONE,left=False,mat=20)
        f.side(right,sill,stops[-1][1],0.,depth,STONE,left=True,mat=20)
        f.ledge(left,right,sill,0.,depth,STONE,20)
        for (a,ha),(b,hb) in zip(stops,stops[1:]):
            f.panel(((a,ha,0.), (b,hb,0.), (b,hb+.095,0.), (a,ha+.095,0.)),STONE,20)
            f.panel(((a,ha+.095,0.), (b,hb+.095,0.), (b,.67,0.), (a,.67,0.)),PLINTH,20)
            f.panel(((a,ha,depth), (b,hb,depth), (b,hb,0.), (a,ha,0.)),STONE,20)
            f.panel(((a,sill,depth), (b,sill,depth), (b,hb,depth), (a,ha,depth)),GLASS,26)
        last = right
    f.face(last,end,GROUND,.67,PLINTH,20)


def _windows(f, start, end, upper, garden):
    """Tile the elevation; every pane occupies an opening in the masonry."""
    length = end-start
    base, top = (LOW_ROOF,HIGH_ROOF) if upper else (GROUND,LOW_ROOF)
    sill = base+(.49 if upper else 1.22)
    belt = top-(.94 if upper else .88)
    if upper:
        f.face(start,end,base,sill,BUFF)
    else:
        _plinth(f,start,end,garden)
        f.face(start,end,.67,sill,BRICK)
    f.face(start,end,belt,belt+.36,BUFF)
    f.face(start,end,belt+.36,top-.13,BRICK)
    f.face(start,end,top-.13,top,COPING,20)
    if length < 2.6:
        f.face(start,end,sill,belt,BRICK)
        return
    pitch, max_width = (3.36,2.18)
    if upper:
        pitch, max_width = (2.18,1.20) if garden else (2.68,1.65)
    count = max(1, round(length/pitch))
    pitch = length/count
    width = min(pitch*.64,max_width)
    rows = [(sill,sill+1.62)] if upper else [(sill,sill+1.81),(4.78,6.58)]
    last = start
    for i in range(count):
        center = start+(i+.5)*pitch
        left, right = center-width/2, center+width/2
        brick = BRICK_VARIANTS[i%len(BRICK_VARIANTS)]
        f.face(last,left,sill,belt,brick)
        bottom = sill
        for j,(lo,hi) in enumerate(rows):
            f.face(left,right,bottom,lo,BUFF)
            inset = .17 if garden else 0.
            if inset:
                _recess(f,left,right,lo,hi,inset)
            _window(f,left,right,lo,hi,(i+j)%2,inset)
            bottom = hi
        f.face(left,right,bottom,belt,brick)
        last = right
    f.face(last,end,sill,belt,BRICK)


def _guard(f, left, right, y):
    """Real profiles with their end faces hidden by the stone piers."""
    front, back = .34, .385
    f.solid(left,right,y+.88,y+.93,front,back,GUARD,ends=(False,False))
    f.solid(left,right,y+.105,y+.14,front,back,GUARD,ends=(False,False))
    count = round((right-left)/.36)
    for i in range(1,count):
        u = left+(right-left)*i/count
        f.solid(u-.017,u+.017,y+.14,y+.88,front,back,WHITE,caps=False)


def _stairs(f, left, right):
    """All four risers, their landing and the rails sit within the shell."""
    last = GROUND
    for i in range(4):
        front = i*.28
        y = GROUND+(i+1)*.15
        back = front+.28 if i < 3 else PORCH_BACK
        f.face(left,right,last,y,PLINTH,23,front,
               [(left/.48,0.),(right/.48,0.),(right/.48,1.),(left/.48,1.)])
        f.panel(((left,y,front),(right,y,front),(right,y,back),(left,y,back)),STONE,24,
                [(left/.48,0.),(right/.48,0.),(right/.48,1.),(left/.48,1.)])
        if i < 3:
            f.side(left,y,STOOP,front,back,PLINTH,left=False,mat=20)
            f.side(right,y,STOOP,front,back,PLINTH,left=True,mat=20)
        last = y
    for u in (left+.085, right-.085):
        front, back = .04, .95
        low = 1.015
        gradient = .15/.28
        for i in range(4):
            d = .07+i*.28
            y = GROUND+(i+1)*.15
            top = low+(d-front)*gradient
            f.solid(u-.021,u+.021,y,top-.038,d-.021,d+.021,WHITE,caps=False)
        high = low+(back-front)*gradient
        rail = ((u-.027,low,front),(u+.027,low,front),
                (u+.027,high,back),(u-.027,high,back))
        f.panel(rail,GUARD)
        bottom = tuple((x,y-.055,d) for x,y,d in rail)
        f.panel(bottom[::-1],GUARD)
        for i in range(4):
            j = (i+1)%4
            f.panel((bottom[i],bottom[j],rail[j],rail[i]),GUARD)


def _door(f, left, right, top):
    """The double door and its top light fill the central back opening."""
    a, b = left+.27, right-.27
    mid, head = (a+b)*.5, STOOP+2.43
    depth = PORCH_BACK
    f.face(left,a,STOOP,head,PORCH_WALL,20,depth)
    f.face(b,right,STOOP,head,PORCH_WALL,20,depth)
    f.face(left,right,head,top,PORCH_WALL,20,depth)
    f.face(a,a+.082,STOOP,head,WHITE,0,depth)
    f.face(b-.082,b,STOOP,head,WHITE,0,depth)
    f.face(a+.082,b-.082,STOOP,STOOP+.23,GUARD,0,depth)
    f.face(a+.082,b-.082,head-.42,head-.34,WHITE,0,depth)
    f.face(a+.082,b-.082,head-.34,head-.06,GLASS,26,depth)
    f.face(a+.082,b-.082,head-.06,head,WHITE,0,depth)
    f.face(a+.082,mid-.048,STOOP+.23,head-.42,GLASS,26,depth)
    f.face(mid-.048,mid+.048,STOOP+.23,head-.42,WHITE,0,depth)
    f.face(mid+.048,b-.082,STOOP+.23,head-.42,GLASS,26,depth)
    for u in (mid-.12,mid+.12):
        f.solid(u-.013,u+.013,1.48,1.73,depth-.048,depth,
                (117,111,98),back_face=False)


def _globe(f, u, y):
    """Wall-mounted glass globe and short metal arm from the garden photo."""
    f.solid(u-.038,u+.038,y-.16,y-.09,.14,.30,(101,96,81),back_face=False)
    color = (231,229,212)
    profile = ((-.112,.057),(-.064,.108),(.046,.118),(.112,.057))
    rings = [
        [f.pt(u+r*math.cos(i*math.tau/8),y+dy,.145+r*math.sin(i*math.tau/8))
         for i in range(8)]
        for dy,r in profile
    ]
    for i in range(8):
        j = (i+1)%8
        for a,b in zip(rings,rings[1:]):
            f.mesh.quad(a[i],a[j],b[j],b[i],color)
        f.mesh.tri(f.pt(u,y+profile[0][0],.145),rings[0][j],rings[0][i],color)
        f.mesh.tri(f.pt(u,y+profile[-1][0],.145),rings[-1][i],rings[-1][j],color)


def _porch(f, start, end):
    """Three stone bays and the recessed garden entrance."""
    span = (end-start)/3
    posts = [(start,start+.47), (start+span-.23,start+span+.23),
             (end-span-.23,end-span+.23), (end-.47,end)]
    bays = [(a[1],b[0]) for a,b in zip(posts,posts[1:])]
    f.side(start,GROUND,LOW_ROOF,0.,PORCH_BACK,STONE,left=False,mat=20)
    f.side(end,GROUND,LOW_ROOF,0.,PORCH_BACK,STONE,left=True,mat=20)
    for i,(a,b) in enumerate(posts):
        f.face(a,b,GROUND,STOOP,PLINTH,20)
        f.ledge(a,b,STOOP,0.,PORCH_BACK,STONE,24)
        f.face(a,b,GROUND,LOW_ROOF,PORCH_WALL,20,PORCH_BACK)
        ends = (i > 0, i < len(posts)-1)
        for low,high in ((STOOP,SECOND_DECK-.29),(SECOND_DECK,LOW_ROOF-.29)):
            f.solid(a,b,low,high,.30,.74,STONE,20,caps=False,ends=ends)
        f.solid(a,b,LOW_ROOF,LOW_ROOF+1.01,.30,.74,STONE,20,caps=False,ends=ends)
        f.ledge(a,b,LOW_ROOF+1.01,.30,.74,STONE,20)
    for y in (SECOND_DECK,LOW_ROOF):
        front = .14 if y == SECOND_DECK else 0.
        f.face(start,end,y-.29,y,STONE,20,front)
        f.ledge(start,end,y-.29,front,PORCH_BACK,STONE,20,underside=True)
    f.ledge(start,end,SECOND_DECK,.14,PORCH_BACK,STONE,24)
    # The roof slab spans the third deck through to the arched gallery.
    for i,(a,b) in enumerate(bays):
        f.face(a,b,GROUND,STOOP,PLINTH,20,PORCH_BACK)
        if i == 1:
            _stairs(f,a,b)
            _door(f,a,b,SECOND_DECK-.29)
        else:
            f.face(a,b,GROUND,STOOP,PLINTH,20)
            f.ledge(a,b,STOOP,0.,PORCH_BACK,STONE,24)
        for y, top in ((STOOP,SECOND_DECK),(SECOND_DECK,LOW_ROOF)):
            if y == STOOP and i == 1:
                f.face(a,b,top-.29,top,STONE,20,PORCH_BACK)
                continue
            lo, hi = y+.59, min(y+2.58,top-.45)
            f.face(a,b,y,lo,PORCH_WALL,20,PORCH_BACK)
            f.face(a,a+.15,lo,hi,PORCH_FRAME,20,PORCH_BACK)
            f.face(b-.15,b,lo,hi,PORCH_FRAME,20,PORCH_BACK)
            _window(f,a+.15,b-.15,lo,hi,i%2,PORCH_BACK,PORCH_FRAME)
            f.face(a,b,hi,top,PORCH_WALL,20,PORCH_BACK)
            _guard(f,a,b,y)
        _guard(f,a,b,LOW_ROOF)
    for a,b in posts[1:-1]:
        _globe(f,(a+b)*.5,3.21)


def _arched_gallery(f):
    """One broad segmental window behind the top terrace."""
    left, right, depth = .51, f.length-.51, .28
    sill, transom = LOW_ROOF+.38, 9.44
    stone_rim = .19
    spring = 9.81
    peak = 10.91

    def head(u):
        t = (u-left)/(right-left)*2.-1.
        return peak-(peak-spring)*t*t

    for a,b in ((0.,left-stone_rim),(right+stone_rim,f.length)):
        f.face(a,b,LOW_ROOF,HIGH_ROOF-.13,BRICK)
    for a,b in ((left-stone_rim,left),(right,right+stone_rim)):
        f.face(a,b,LOW_ROOF,spring+stone_rim,STONE,20)
        f.face(a,b,spring+stone_rim,HIGH_ROOF-.13,BRICK)
    f.face(0.,f.length,HIGH_ROOF-.13,HIGH_ROOF,COPING,20)
    f.face(left,right,LOW_ROOF,sill,STONE,20)
    f.ledge(left,right,sill,0.,depth,STONE,20)
    f.side(left,sill,spring,0.,depth,STONE,left=False,mat=20)
    f.side(right,sill,spring,0.,depth,STONE,left=True,mat=20)
    f.face(left,right,transom,transom+.074,WHITE,0,depth)
    pitch = (right-left)/10
    for i in range(10):
        a = left+i*pitch
        b = a+pitch
        va, vb = head(a), head(b)
        f.panel(((a,va,0.),(b,vb,0.),(b,vb+stone_rim,0.),(a,va+stone_rim,0.)),STONE,20)
        f.panel(((a,va+stone_rim,0.),(b,vb+stone_rim,0.),
                 (b,HIGH_ROOF-.13,0.),(a,HIGH_ROOF-.13,0.)),BRICK,16)
        f.panel(((a,va,depth),(b,vb,depth),(b,vb,0.),(a,va,0.)),STONE,20)
        stop = b-.060 if i < 9 else b
        vs = va + (vb-va)*(stop-a)/pitch
        f.face(a,stop,sill,transom,GLASS,26,depth)
        f.panel(((a,transom+.074,depth),(stop,transom+.074,depth),
                 (stop,vs,depth),(a,va,depth)),GLASS,26)
        if i < 9:
            f.face(stop,b,sill,transom,WHITE,0,depth)
            f.panel(((stop,transom+.074,depth),(b,transom+.074,depth),
                     (b,vb,depth),(stop,vs,depth)),WHITE)


def build_facade(m, p, key, t, base, h):
    """Return True only after replacing 55k2's entire original mesh."""
    if key != OSM_ID:
        return False
    # The long recessed edge between the projecting garden wings fixes the
    # local axes. Using the actual OSM segment keeps even the tiny setbacks.
    ring = list(orient(p, sign=-1).exterior.coords)
    a,b = max(zip(ring,ring[1:]), key=lambda edge: math.dist(*edge))
    a,b = sorted((a,b))
    length = math.dist(a,b)
    cs, sn = (b[0]-a[0])/length,(b[1]-a[1])/length
    cx, cz = (a[0]+b[0])/2, (a[1]+b[1])/2
    to_world = (cs,-sn,sn,cs,cx,cz)
    to_local = (cs,sn,-sn,cs,-cs*cx-sn*cz,sn*cx-cs*cz)
    plan = affinity.affine_transform(p,to_local)
    upper = plan.intersection(box(-23.,-17.,23.,-.08))
    upper = upper.difference(box(-PORCH_HALF,-BALCONY_DEPTH,PORCH_HALF,.08))
    crown = box(-12.6,-9.9,12.2,-2.9)
    flues = [box(x,-7.2,x+1.55,-5.92) for x in (-8.1,6.35)]

    def world(pt):
        x,z = pt
        return cx+cs*x-sn*z, cz+sn*x+cs*z

    def slab(shape, y, color):
        parts = shape.geoms if shape.geom_type == 'MultiPolygon' else [shape]
        for part in parts:
            if part.area > .001:
                m.slab(affinity.affine_transform(part,to_world),y,color,20)

    for shape, is_upper in ((plan,False),(upper,True)):
        outline = list(orient(shape,sign=-1).exterior.coords)
        for a,b in zip(outline,outline[1:]):
            length = math.dist(a,b)
            if length < .01:
                continue
            wall = _Facade(m,world(a),world(b))
            garden = b[0]-a[0] > .94*length and max(a[1],b[1]) >= -.32
            if (is_upper and abs(a[1]+BALCONY_DEPTH) < .001
                    and abs(b[1]+BALCONY_DEPTH) < .001 and b[0] > a[0]):
                _arched_gallery(wall)
            elif (not is_upper and abs(a[1]) < .001 and abs(b[1]) < .001
                  and a[0] < -PORCH_HALF and b[0] > PORCH_HALF):
                start, end = -PORCH_HALF-a[0], PORCH_HALF-a[0]
                _windows(wall,0.,start,False,True)
                _porch(wall,start,end)
                _windows(wall,end,wall.length,False,True)
            else:
                _windows(wall,0.,wall.length,is_upper,garden)
    slab(plan.difference(upper),LOW_ROOF,ROOF)
    slab(upper.difference(crown),HIGH_ROOF,ROOF)
    slab(crown.difference(unary_union(flues)),CROWN,ROOF)
    for shape,lo,hi in [(crown,HIGH_ROOF,CROWN),*((flue,CROWN,CROWN+.62) for flue in flues)]:
        cap = orient(affinity.affine_transform(shape,to_world),sign=-1)
        outline = list(cap.exterior.coords)
        for a,b in zip(outline,outline[1:]):
            wall = _Facade(m,a,b)
            wall.face(0.,wall.length,lo,hi-.16,BRICK)
            wall.face(0.,wall.length,hi-.16,hi,COPING,20)
        if lo == CROWN:
            m.slab(cap,hi,COPING,20)
    return True
