"""Zhemchuzhinka, Peterhof Highway 55k2, first building (2010).

Only way 95495625 owns a mesh. Way 137033230 is the surrounding parcel.
The local OSM ring measures 70.3 x 28.0 m in its own axes, area 1,387.1 m².
The mapped three storeys and flat roof agree with the developer's account.
Street photograph (used as reference only) and address identification:
https://ds78spb.ru/gallery/istoria_obr_org_2.jpg
https://ds78spb.ru/_istoriya_obrazovatelnoy_organizatsii.html
https://ds78spb.ru/gallery/istoria_obr_org_3.jpg

The photo shows the stepped brick wings, buff spandrels, white-framed windows,
three-bay stone loggia and raised threshold. The roof elevations (8.05, 11.55
and 13.05 m), window sizes, roof plan above ground, thresholds, treads and
unphotographed elevations are artistic estimates. The model uses existing
cladding/window and ceramic materials. There are no address-specific textures.

Central bake.py integration, after the existing block(p) and before generic
walls AND roofs: elif block_w_petergof55.build_facade(m, p, key, t, 0, h): continue
outer_district skips this old_skyline polygon. All porch surfaces and steps are
inside the same blocked footprint. The surrounding paths need no new supports.
"""

import math

from shapely import affinity
from shapely.geometry import box
from shapely.geometry.polygon import orient
from shapely.ops import unary_union


OSM_ID = '95495625'
PARCEL_ID = '137033230'
BRICK = (125, 94, 81)
BUFF = (194, 153, 121)
STONE = (202, 184, 163)
PLINTH = (138, 111, 105)
COPING = (78, 69, 68)
ROOF = (107, 105, 101)
WHITE = (230, 227, 212)
GLASS = (83, 102, 108)
LOW_ROOF, HIGH_ROOF, CROWN = 8.05, 11.55, 13.05
PORCH_HALF = 4.65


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

    def face(self, u0, u1, y0, y1, color, mat=16, depth=0., uv=None):
        if u1-u0 < .002 or y1-y0 < .002:
            return
        vertices = (self.pt(u0,y0,depth), self.pt(u1,y0,depth),
                    self.pt(u1,y1,depth), self.pt(u0,y1,depth))
        # Material 16 supplies ceramic grain and staggered joints. Convert its
        # nominal courses to brick scale with local UVs to retain GLES precision.
        uv = uv or [(u*3.95, y*1.68) for u,y in ((u0,y0),(u1,y0),(u1,y1),(u0,y1))]
        self.mesh.quad(*vertices, color, mat, uv)

    def ledge(self, u0, u1, y, front, back, color):
        self.mesh.quad(self.pt(u0,y,front), self.pt(u0,y,back),
                       self.pt(u1,y,back), self.pt(u1,y,front), color)


def _window(f, u0, u1, sill, lintel, alternate, depth=0.):
    # Two actual pane crops of the packed cladding atlas, both with pale reveals.
    top = 396 if alternate else 332
    left, right = 1043.5 / 2048, 1089.5 / 2048
    high, low = top / 2048, (top+36) / 2048
    # Split the pane tile at the transom so nothing is pasted over another face.
    transom = lintel-.44
    middle = high + (low-high)*.22
    f.face(u0,u1,sill,transom,WHITE,34,depth,uv=[(left,low),(right,low),(right,middle),(left,middle)])
    f.face(u0,u1,transom,transom+.07,WHITE,0,depth)
    f.face(u0,u1,transom+.07,lintel,WHITE,34,depth,
           uv=[(left,middle),(right,middle),(right,high),(left,high)])


def _windows(f, start, end, upper):
    """Tile a complete brick elevation; each window replaces its own aperture."""
    length = end-start
    y0, y1 = (LOW_ROOF, HIGH_ROOF) if upper else (.02, LOW_ROOF)
    top_band = y1-(.73 if upper else .84)
    sill = y0+(.38 if upper else 1.24)
    if not upper:
        f.face(start,end,y0,.67,PLINTH)
        f.face(start,end,.67,sill,BRICK)
    else:
        f.face(start,end,y0,sill,BUFF)
    f.face(start,end,top_band,top_band+.32,BUFF)
    f.face(start,end,top_band+.32,y1-.13,BRICK)
    f.face(start,end,y1-.13,y1,COPING,0)
    if length < 2.85:
        f.face(start,end,sill,top_band,BRICK)
        return
    count = max(1, round(length / (2.76 if upper else 3.55)))
    pitch = length/count
    width = min(pitch*.68, 1.65 if upper else 2.20)
    rows = [(sill, sill+1.72)] if upper else [(sill,sill+1.79),(4.80,6.62)]
    for i in range(count):
        center = start+(i+.5)*pitch
        left, right = center-width/2, center+width/2
        # Wide dark-brick piers group the buff panels and the two occupied floors.
        f.face(start+i*pitch,left,sill,top_band,BRICK)
        f.face(right,start+(i+1)*pitch,sill,top_band,BRICK)
        last = sill
        for j,(lo,hi) in enumerate(rows):
            f.face(left,right,last,lo,BUFF if i%3!=2 else BRICK)
            _window(f,left,right,lo,hi,(i+j)%2)
            last = hi
        f.face(left,right,last,top_band,BRICK)


def _porch(f, start, end, upper):
    """Short, blind loggia within the shell; all treads terminate inside it."""
    back = 1.30
    floor = LOW_ROOF if upper else .02
    top = HIGH_ROOF if upper else LOW_ROOF
    for u in (start,end):
        f.mesh.quad(f.pt(u,floor),f.pt(u,top),f.pt(u,top,back),f.pt(u,floor,back),STONE)
    span = (end-start)/3
    def arch(u):
        t = (u-start)/(end-start)*2-1
        return top-.69-.70*t*t
    for bay in range(3):
        left, right = start+bay*span, start+(bay+1)*span
        a, b = left+.22, right-.22
        for u,v in ((left,a),(b,right)):
            f.mesh.quad(f.pt(u,floor),f.pt(v,floor),
                        f.pt(v,arch(v) if upper else top),
                        f.pt(u,arch(u) if upper else top),STONE)
        f.face(left,a,floor,top,BRICK,0,back)
        f.face(b,right,floor,top,BRICK,0,back)
        rows = [(LOW_ROOF,top)] if upper else [(.02,4.35),(4.35,LOW_ROOF)]
        for lo,hi in rows:
            sill = lo+(.54 if lo<1 else .35)
            f.face(a,b,lo,sill,PLINTH,0,back)
            # White-framed glazing sits behind the deep stone arcade. The
            # darker, wider ground-floor threshold remains visible between piers.
            f.face(a,a+.11,sill,hi-.36,STONE,0,back)
            f.face(b-.11,b,sill,hi-.36,STONE,0,back)
            if lo < 1 and bay==1:
                mid=(a+b)*.5
                f.face(a+.11,mid-.045,sill,hi-.36,GLASS,27,back)
                f.face(mid-.045,mid+.045,sill,hi-.36,WHITE,0,back)
                f.face(mid+.045,b-.11,sill,hi-.36,GLASS,27,back)
            else:
                _window(f,a+.11,b-.11,sill,hi-.36,bay%2,back)
            f.face(a,b,hi-.36,hi,STONE,0,back)
            f.face(a,b,lo,min(lo+.27,hi),STONE,0)
            f.ledge(a,b,lo+.27,0.,back,STONE)
            if lo > 1 or bay != 1:
                # Uprights lie between the bottom curb and handrail, inset
                # enough to reveal a shadow line against the glazing.
                f.face(a,b,lo+.95,lo+1.03,STONE,0,.10)
                for bar in range(1,7):
                    x = a+(b-a)*bar/7
                    f.face(x-.025,x+.025,lo+.27,lo+.95,STONE,0,.10)
            else:
                # A stylised threshold based on the visible short flight.
                for tread in range(1,4):
                    d0, d1 = (tread-1)*.31+.13, tread*.31+.13
                    rise = lo+.27+.11*tread
                    f.face(a,b,rise-.11,rise,PLINTH,0,d0)
                    f.ledge(a,b,rise,d0,d1,STONE)
    if upper:
        # A low segmental arch, visible above the three rectilinear balconies.
        for bay in range(3):
            left, right = start+span*bay, start+span*(bay+1)
            stops = (left,left+.22,(left+right)/2,right-.22,right)
            for a,b in zip(stops,stops[1:]):
                va,vb = arch(a),arch(b)
                f.mesh.quad(f.pt(a,va),f.pt(b,vb),f.pt(b,vb+.22),f.pt(a,va+.22),STONE)
                f.mesh.quad(f.pt(a,va+.22),f.pt(b,vb+.22),f.pt(b,top),f.pt(a,top),BRICK)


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
    # A small actual coping setback keeps the cast-to-float mesh clear of
    # sub-millimetre roof slivers at the upper storey's junction with the wings.
    upper_front = -.08
    upper = plan.intersection(box(-23.,-17.,23.,upper_front))
    crown = box(-12.6,-9.9,12.2,-2.9)
    flues = [box(x,-7.2,x+1.55,-5.92) for x in (-8.1,6.35)]

    def slab(shape, y, color):
        parts = shape.geoms if shape.geom_type=='MultiPolygon' else [shape]
        for part in parts:
            if part.area > .001:
                m.slab(affinity.affine_transform(part,to_world), y, color)

    for shape, is_upper in ((plan,False),(upper,True)):
        outline = list(orient(shape,sign=-1).exterior.coords)
        for a,b in zip(outline,outline[1:]):
            if math.dist(a,b) < .01:
                continue
            def world(pt):
                x,z = pt
                return (cx+cs*x-sn*z, cz+sn*x+cs*z)
            wall = _Facade(m,world(a),world(b))
            front = upper_front if is_upper else 0.
            if (abs(a[1]-front) < .001 and abs(b[1]-front) < .001
                    and a[0] < -PORCH_HALF and b[0] > PORCH_HALF):
                start,end = -PORCH_HALF-a[0], PORCH_HALF-a[0]
                _windows(wall,0.,start,is_upper)
                _porch(wall,start,end,is_upper)
                _windows(wall,end,wall.length,is_upper)
            else:
                _windows(wall,0.,wall.length,is_upper)
    slab(plan.difference(upper),LOW_ROOF,ROOF)
    slab(upper.difference(crown),HIGH_ROOF,ROOF)
    slab(crown.difference(unary_union(flues)),CROWN,ROOF)
    for shape,lo,hi in [(crown,HIGH_ROOF,CROWN),*((flue,CROWN,CROWN+.62) for flue in flues)]:
        cap = orient(affinity.affine_transform(shape,to_world),sign=-1)
        m.walls(cap,lo,hi-.16,BRICK,16)
        m.walls(cap,hi-.16,hi,COPING)
        if lo==CROWN:
            m.slab(cap,hi,COPING)
    return True
