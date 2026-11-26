"""School 509, Kapitana Grishchenko 3k1, PearlWalk exterior replacement.

The parcel is way 373599087. The actual building is relation 4100385, outer
307078732, courtyard 307078724. No building:part ways occur inside the parcel.
The OSM ring is 87.3 x 90.9 m including a 35.9 x 29.1 m open courtyard.
OSM specifies three floors. Eaves, openings, roof profiles and the recessed
entry are estimates from photographs. All geometry uses the existing mesh and
materials. In bake.py's central buildings loop, after block(p) and before
generic walls and roofs: if build_facade(m, p, key, t, 0, h): continue.
The blocked OSM footprint includes the modelled porch. No additional collision
or support callback is needed. Photo references are never baked into assets.

Street facade, photograph by Dmitry Ratnikov (2014):
https://kanoner.com/pics/2014/12/shkola-na-ulyce-kapytana-hryschenko-3.jpg
Entrance, School 509 (2019):
https://school509.spb.ru/wp-content/uploads/2019/06/photo_2019-06-29_11-04-08-1024x768.jpg
Roof forms, Archi.ru, exhibition of LenNIIproekt's design (2015):
https://archi.ru/russia/65591/arkhitekton-2015-s-nadezhdoi-na-buduschee
Roof positions estimated visually from Esri World Imagery at 59.85044, 30.13955.
"""
import math

import mapbox_earcut
import numpy as np
from shapely.geometry import box
from shapely.geometry.polygon import orient
from shapely.ops import unary_union


OSM_ID = 'r4100385'
PARCEL_ID = '373599087'
OUTER_WAY_ID = '307078732'
COURTYARD_WAY_ID = '307078724'
CREAM = (232, 221, 196)
BROWN = (102, 76, 73)
ROOF = (123, 132, 133)
COPING = (91, 90, 85)
EAVES = 12.05
CORNER_EAVES = 13.65


def _deck(m, poly, y):
    """Earcut keeps the courtyard and roof apertures; wind the top upward."""
    if poly.geom_type != 'Polygon':
        for part in poly.geoms:
            _deck(m, part, y)
        return
    rings = [list(r.coords)[:-1] for r in (poly.exterior, *poly.interiors)]
    points = np.asarray([point for ring in rings for point in ring], dtype=np.float64)
    ends = np.cumsum([len(ring) for ring in rings], dtype=np.uint32)
    for tri in mapbox_earcut.triangulate_float64(points, ends).reshape(-1, 3):
        m.tri(*[(x, y, z) for x, z in points[tri[::-1]]], ROOF)


class _Elevation:
    """Distance along one clockwise ring edge, height and inward setback."""
    def __init__(self, mesh, a, b):
        self.m = mesh
        self.a = a
        self.length = math.dist(a, b)
        self.ux = (b[0] - a[0]) / self.length
        self.uz = (b[1] - a[1]) / self.length

    def point(self, s, y, depth=0):
        return (self.a[0] + s*self.ux + depth*self.uz, y,
                self.a[1] + s*self.uz - depth*self.ux)

    def face(self, s, end, lo, hi, color, mat=0, depth=0, uv=None):
        if end - s < .001 or hi <= lo:
            return
        uv = uv or ((s, lo), (end, lo), (end, hi), (s, hi))
        self.m.quad(self.point(s, lo, depth), self.point(end, lo, depth),
                    self.point(end, hi, depth), self.point(s, hi, depth), color, mat, uv)

    def surface(self, coords, color, mat=0):
        self.m.quad(*(self.point(*c) for c in coords), color, mat)


def _row(edge, start, end, band, wall, courtyard, narrow=False):
    lo, sill, head, hi = band
    mat = 16 if wall == BROWN else 0
    length = end - start
    if length < 2.7:
        edge.face(start, end, lo, hi, wall, mat)
        return
    edge.face(start, end, lo, sill, wall, mat)
    edge.face(start, end, head, hi, wall, mat)
    pitch = 7.3 if courtyard else 4.3 if narrow else 5.65
    count = max(1, round(length / pitch))
    cell = length / count
    cursor = start
    for i in range(count):
        center = start + (i + .5)*cell
        # Narrow paired vertical lights break up the top of the street pavilion.
        widths = (.17, .17) if narrow else ((.45, .68, .74, .59)[i % 4],)
        centers = (center-.16*cell, center+.16*cell) if narrow else (center,)
        for mid, width in zip(centers, widths):
            a, b = mid-width*cell/2, mid+width*cell/2
            edge.face(cursor, a, sill, head, wall, mat)
            panes = 2 if b-a > 2.9 else 1
            # Material 39 repeats a separate framed sample at each integer U.
            # The pair therefore shares one quad and never reaches shop tile 8.
            sample = (i+(2 if lo > 4 else 0)) % (9-panes)
            uv = ((sample+.003, .005), (sample+panes-.003, .005),
                  (sample+panes-.003, .995), (sample+.003, .995))
            edge.face(a,b,sill,head,(255,255,255),39,uv=uv)
            cursor = b
    edge.face(cursor, end, sill, head, wall, mat)


def _porch(edge, s, e):
    """A roofed recess with tiled treads and a parallel ramp, all inside p."""
    h, back, rise = 4.12, 3.75, .94
    tile = (194, 179, 155)
    # Reveals and soffit are the exposed shell around the opening.
    edge.surface([(s,0,0),(s,h,0),(s,h,back),(s,0,back)], BROWN)
    edge.surface([(e,0,back),(e,h,back),(e,h,0),(e,0,0)], BROWN)
    edge.surface([(s,h,0),(e,h,0),(e,h,back),(s,h,back)], (199,194,178))
    edge.face(s,e,3.42,h,(95,102,96),27,back)
    edge.face(s,e,3.33,3.42,BROWN,16,back)
    edge.face(s,s+.2,rise,3.33,BROWN,16,back)
    # Pale entrance doors at the head of the steps; dark-framed glazing beside them.
    for i in range(2):
        a = s+.2+i*1.12
        edge.face(a,a+1.05,rise,3.33,(179,153,124),0,back)
        edge.face(a+1.05,a+1.12,rise,3.33,BROWN,16,back)
    for i in range(4):
        a = s+2.44+(e-s-2.44)*i/4
        b = s+2.44+(e-s-2.44)*(i+1)/4
        edge.face(a,b-.095,rise,3.33,(95,100,94),27,back)
        edge.face(b-.095,b,rise,3.33,BROWN,16,back)
    edge.surface([(s,rise,2.26),(e,rise,2.26),(e,rise,back),(s,rise,back)],tile)
    step_end = s+3.
    for j in range(6):
        d0, d1, y = .34+j*.32, .34+(j+1)*.32, (j+1)*rise/6
        edge.face(s,step_end,y-rise/6,y,tile,0,d0)
        edge.surface([(s,y,d0),(step_end,y,d0),(step_end,y,d1),(s,y,d1)],tile)
    # Two short runs share a level turn at the east end of the recess. Both
    # their tops and the pale outer curb stay behind the original OSM wall.
    turn = e-.95
    for front,rear,low,high in ((.30,1.26,.045,rise/2),(1.26,2.26,rise,rise/2)):
        edge.surface([(step_end,low,front),(turn,high,front),
                      (turn,high,rear),(step_end,low,rear)],tile)
        edge.surface([(step_end,.025,front),(turn,.025,front),
                      (turn,high,front),(step_end,low,front)],(177,170,154))
        for rail in (.62,.91):
            edge.surface([(step_end,low+rail,front),(turn,high+rail,front),
                          (turn,high+rail+.055,front),(step_end,low+rail+.055,front)],(103,67,64))
        for fraction in (.04,.34,.64,.97):
            along = step_end+(turn-step_end)*fraction
            y = low+(high-low)*fraction
            edge.face(along,along+.065,y,y+.92,(103,67,64),depth=front)
    edge.surface([(turn,rise/2,.30),(e,rise/2,.30),(e,rise/2,2.26),(turn,rise/2,2.26)],tile)
    edge.face(turn,e,.025,rise/2,(177,170,154),16,.30)
    for center in (s+3.1,e-.62):
        a,b = center-.20,center+.20
        edge.face(a,b,0,h,BROWN,16,.15)
        edge.surface([(b,0,.55),(a,0,.55),(a,h,.55),(b,h,.55)],BROWN)
        edge.surface([(a,0,.55),(a,0,.15),(a,h,.15),(a,h,.55)],BROWN)
        edge.surface([(b,0,.15),(b,0,.55),(b,h,.55),(b,h,.15)],BROWN)


def _roof(m, p):
    # These nearly cardinal volumes were fitted to the aerial roof image.
    # The street pavilion rises above the teaching wings. The photo shows a
    # dark, narrow coping continuing around the top of its pale wall.
    corner = orient(p.intersection(box(-289,317.8,-260,342)), sign=-1)
    hall = box(-332.5,248.6,-289.7,265.8)
    lantern = box(-278.9,322.4,-270.1,331.2)
    _deck(m, p.difference(unary_union([corner, hall])), EAVES)
    m.walls(corner, EAVES, CORNER_EAVES-.13, CREAM)
    m.walls(corner, CORNER_EAVES-.13, CORNER_EAVES, COPING)
    _deck(m, corner.difference(lantern), CORNER_EAVES)
    ring = list(orient(lantern,sign=1).exterior.coords)
    tip = (lantern.centroid.x,CORNER_EAVES+2.32,lantern.centroid.y)
    for a,b in zip(ring,ring[1:]):
        m.tri((b[0],CORNER_EAVES,b[1]),(a[0],CORNER_EAVES,a[1]),tip,(99,124,136),26)
    # Shallow arched north hall with a strip of high-level glazing at its crest.
    x0,z0,x1,z1 = hall.bounds
    profile = [(z0+(z1-z0)*i/8, EAVES+.28+1.35*math.sin(math.pi*i/8)) for i in range(9)]
    for i,((za,ya),(zb,yb)) in enumerate(zip(profile,profile[1:])):
        m.quad((x0,ya,za),(x0,yb,zb),(x1,yb,zb),(x1,ya,za),
               (115,139,144) if i==4 else ROOF,26 if i==4 else 0)
        m.quad((x0,EAVES,zb),(x0,yb,zb),(x0,ya,za),(x0,EAVES,za),CREAM)
        m.quad((x1,EAVES,za),(x1,ya,za),(x1,yb,zb),(x1,EAVES,zb),CREAM)
    for z,side in ((z0,-1),(z1,1)):
        a,b = (x1,x0) if side < 0 else (x0,x1)
        m.quad((a,EAVES,z),(b,EAVES,z),(b,EAVES+.28,z),(a,EAVES+.28,z),CREAM)


def build_facade(m, p, key, t, base, h):
    """Return True only for the actual school relation in the central bake."""
    if key != OSM_ID:
        return False
    p = orient(p,sign=-1)
    for ring_index, ring in enumerate((p.exterior,*p.interiors)):
        courtyard = ring_index > 0
        coords = list(ring.coords)
        for a,b in zip(coords,coords[1:]):
            if math.dist(a,b) < .002:
                continue
            edge = _Elevation(m,a,b)
            south = min(a[1],b[1]) > 336.
            pavilion = min(a[1],b[1]) > 316. and max(a[0],b[0]) > -289.
            porch = south and edge.length > 10.
            lower = (.025,1.04,3.45,4.12)
            if porch:
                _porch(edge,.75,12.7)
                _row(edge,0,.75,lower,BROWN,courtyard)
                _row(edge,12.7,edge.length,lower,BROWN,courtyard)
            else:
                _row(edge,0,edge.length,lower,BROWN,courtyard)
            _row(edge,0,edge.length,(4.12,4.86,7.24,8.10),CREAM,courtyard)
            _row(edge,0,edge.length,(8.10,8.89,11.22,EAVES-.12),CREAM,courtyard,pavilion)
            edge.face(0,edge.length,EAVES-.12,EAVES,CREAM if pavilion else COPING)
    _roof(m,p)
    return True
