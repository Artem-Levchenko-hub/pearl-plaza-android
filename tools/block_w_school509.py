"""School 509, Kapitana Grishchenko 3k1, PearlWalk exterior replacement.

The parcel is way 373599087. The actual building is relation 4100385, outer
307078732, courtyard 307078724. No building:part ways occur inside the parcel.
The OSM ring is 87.3 x 90.9 m including a 35.9 x 29.1 m open courtyard.
OSM specifies three floors. Way 661847588 ends on the main entrance wall. Entrance
photos show pale square tiles, brown panelled columns, globe lamps, wooden
double doors and a burgundy-railed switchback ramp. The school also documents
a yellow accessibility plaque beside the doors. Dimensions, elevations,
window spacing and roof profiles are estimates. The bake keeps the original
blocked footprint, including the exterior porch model. Site paths retain the
terrain surface. Photo references are never baked into assets.

Street facade, photograph by Dmitry Ratnikov (2014):
https://kanoner.com/pics/2014/12/shkola-na-ulyce-kapytana-hryschenko-3.jpg
Entrance photos and approach, School 509:
https://school509.spb.ru/info/accessibility/
https://school509.spb.ru/wp-content/uploads/2019/06/photo_2019-06-29_11-04-05.jpg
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
PLINTH = (86, 74, 70)
FRAME = (77, 56, 54)
TILE = (214, 201, 175)
RAIL = (122, 72, 74)
ROOF = (123, 132, 133)
COPING = (91, 90, 85)
EAVES = 12.05
CORNER_EAVES = 13.65


def _tile_uv(s, depth):
    # Convert 0.32 m on each axis to the joint spacing of material 16.
    return s * 1.12/.32, depth * .135/.32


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
        self.glass_uv = ((math.atan2(self.ux, -self.uz), 0.),) * 4

    def point(self, s, y, depth=0):
        return (self.a[0] + s*self.ux + depth*self.uz, y,
                self.a[1] + s*self.uz - depth*self.ux)

    def face(self, s, end, lo, hi, color, mat=0, depth=0, uv=None):
        if end - s < .001 or hi <= lo:
            return
        uv = uv or (self.glass_uv if mat in (26, 27) else ((s, lo), (end, lo), (end, hi), (s, hi)))
        self.m.quad(self.point(s, lo, depth), self.point(end, lo, depth),
                    self.point(end, hi, depth), self.point(s, hi, depth), color, mat, uv)

    def surface(self, coords, color, mat=0, uv=None):
        self.m.quad(*(self.point(*c) for c in coords), color, mat, uv)

    def reveal(self, s, end, lo, hi, front, back, color):
        self.surface(((s,lo,back),(s,hi,back),(s,hi,front),(s,lo,front)), color)
        self.surface(((end,lo,front),(end,hi,front),(end,hi,back),(end,lo,back)), color)
        self.surface(((s,hi,back),(end,hi,back),(end,hi,front),(s,hi,front)), color)
        self.surface(((s,lo,front),(end,lo,front),(end,lo,back),(s,lo,back)), color)

    def floor(self, s, end, front, back, low, high):
        coords = ((s,low,front),(end,high,front),(end,high,back),(s,low,back))
        self.surface(coords, TILE, 16, tuple(_tile_uv(a,d) for a,_,d in coords))

    def solid(self, s, end, front, back, low, height, color, mat=0, slope=0., caps=True):
        base = ((s,low,front),(end,low+slope,front),(end,low+slope,back),(s,low,back))
        top = tuple((a,y+height,d) for a,y,d in base)
        for i in range(4):
            j = (i+1) % 4
            side = (base[i],base[j],top[j],top[i])
            uv = tuple((a if i % 2 == 0 else d, y) for a,y,d in side)
            self.surface(side, color, mat, uv)
        if caps:
            self.surface(top, color, mat, tuple((a,d) for a,_,d in top))
            self.surface(base[::-1], color, mat, tuple((a,d) for a,_,d in base[::-1]))


def _row(edge, start, end, band, wall, courtyard, narrow=False, inset=0.):
    lo, sill, head, hi = band
    mat = 16 if wall == BROWN else 0
    length = end - start
    if length < 2.7:
        edge.face(start, end, lo, hi, wall, mat)
        return
    if wall == BROWN:
        edge.face(start, end, lo, .47, PLINTH, 16)
        lo = .47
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
        for slot, (mid, width) in enumerate(zip(centers, widths)):
            a, b = mid-width*cell/2, mid+width*cell/2
            edge.face(cursor, a, sill, head, wall, mat)
            if narrow:
                # The tinted glass keeps the tall lights subdued in daylight.
                # A dark transom separates the two panes on the wall plane.
                split = sill + .63*(head-sill)
                tint = ((86,86,78), (103,104,91), (78,85,80))[(i+slot) % 3]
                edge.face(a, b, sill, split-.035, tint, 26)
                edge.face(a, b, split-.035, split+.035, (59,53,47))
                edge.face(a, b, split+.035, head, (104,106,100), 26)
            else:
                panes = 2 if b-a > 2.9 else 1
                # Material 39 repeats framed samples at integer U. This pair
                # shares one quad without ever reaching shop tile 8.
                sample = (3*i + int(abs(edge.a[0]) + edge.a[1]) + round(lo)) % (9-panes)
                uv = ((sample+.003, .005), (sample+panes-.003, .005),
                      (sample+panes-.003, .995), (sample+.003, .995))
                if inset:
                    edge.reveal(a, b, sill, head, 0., inset, PLINTH if mat else (162,148,130))
                edge.face(a, b, sill, head, (255,255,255), 39, depth=inset, uv=uv)
            cursor = b
    edge.face(cursor, end, sill, head, wall, mat)


def _door(edge, s, end, low, high, depth):
    wood, panel = (177,151,122), (159,136,112)
    edge.face(s, s+.105, low, high, wood, depth=depth)
    edge.face(end-.105, end, low, high, wood, depth=depth)
    bottom = low
    for a, b in ((low+.23, low+.74), (low+.82, low+1.34), (low+1.42, high-.15)):
        edge.face(s+.105, end-.105, bottom, a, wood, depth=depth)
        edge.reveal(s+.105, end-.105, a, b, depth, depth+.028, wood)
        edge.face(s+.105, end-.105, a, b, panel, depth=depth+.028)
        bottom = b
    edge.face(s+.105, end-.105, bottom, high, wood, depth=depth)


def _globe(edge, s, y, depth):
    """Opal globe on a short metal arm at the face of a porch column."""
    edge.solid(s-.039, s+.039, depth, depth+.23, y-.19, .068, (123, 132, 129))
    circle = [(math.cos(i*math.tau/6), math.sin(i*math.tau/6)) for i in range(6)]
    ring = [(s+.151*x, y, depth+.151*z) for x,z in circle]
    crown = [(s+.107*x, y+.105, depth+.107*z) for x,z in circle]
    top, bottom = edge.point(s, y+.155, depth), edge.point(s, y-.15, depth)
    for i in range(6):
        j = (i+1) % 6
        edge.surface((ring[i],ring[j],crown[j],crown[i]), (222, 228, 224))
        edge.m.tri(edge.point(*crown[i]), edge.point(*crown[j]), top, (230, 232, 224))
        edge.m.tri(edge.point(*ring[j]), edge.point(*ring[i]), bottom, (168, 179, 177))


def _handrail(edge, s, end, depth, low, high):
    for level in (.64, .91):
        edge.solid(s, end, depth-.023, depth+.023, low+level, .046, RAIL, slope=high-low)
    for fraction in (.014, .255, .5, .745, .986):
        a = s + fraction*(end-s)
        y = low + fraction*(high-low)
        edge.solid(a-.021, a+.021, depth-.021, depth+.021, y, .91, RAIL, caps=False)


def _porch(edge, s, e):
    """The south porch and its entrance furnishings, inside the OSM wall."""
    h, back, rise = 4.12, 4.32, .94
    edge.surface(((s,0,back),(s,h,back),(s,h,0),(s,0,0)), BROWN, 16,
                 ((back,0),(back,h),(0,h),(0,0)))
    edge.surface(((e,0,0),(e,h,0),(e,h,back),(e,0,back)), BROWN, 16,
                 ((0,0),(0,h),(back,h),(back,0)))
    soffit = ((s,h,back),(e,h,back),(e,h,0),(s,h,0))
    # Lengthwise soffit lines reuse the antialiased joints of material 16.
    edge.surface(soffit, (203,198,184), 16, tuple((.16+d*.08,a*.75) for a,_,d in soffit))
    edge.solid(s-.006, s+.024, .71, 1.15, 1.81, .33, (196,170,40))

    wing = s + 2.58
    edge.face(s, s+.18, rise, 3.32, FRAME, depth=back)
    for a in (s+.18, s+1.35):
        _door(edge, a, a+1.10, rise, 3.32, back)
        edge.face(a+1.10, a+1.17, rise, 3.32, FRAME, depth=back)
    edge.face(s+2.52, wing, rise, 3.32, FRAME, depth=back)
    edge.face(s, wing, 3.32, 3.40, FRAME, depth=back)
    edge.face(s, wing, 3.40, h, (124,133,125), 27, back)
    for i in range(6):
        a, b = (wing+(e-wing)*j/6 for j in (i,i+1))
        edge.face(a, b-.075, rise, 3.32, (111,120,114), 27, back)
        edge.face(a, b-.075, 3.32, 3.40, FRAME, depth=back)
        edge.face(a, b-.075, 3.40, h, (124,133,125), 27, back)
        edge.face(b-.075, b, rise, h, FRAME, depth=back)

    step_end = s + 3.05
    floor_y = .025
    edge.floor(s, step_end, 0., .045, floor_y, floor_y)
    edge.surface(((s,floor_y,.045),(step_end,floor_y,.045),
                  (step_end,floor_y,.121),(s,floor_y,.121)), (89,84,77))
    edge.floor(s, step_end, .121, .18, floor_y, floor_y)
    for j in range(6):
        d0, d1, y = .18+j*.36, .18+(j+1)*.36, (j+1)*rise/6
        bottom = max(floor_y, y-rise/6)
        edge.face(s, step_end, bottom, y, TILE, 16, d0,
                  tuple(_tile_uv(a,b) for a,b in ((s,bottom),(step_end,bottom),(step_end,y),(s,y))))
        edge.floor(s, step_end, d0, d1, y, y)
        edge.surface(((step_end,floor_y,d0),(step_end,floor_y,d1),
                      (step_end,y,d1),(step_end,y,d0)), BROWN)
    # Low apron, two 1.10 m ramp runs and a level turn. The stone curbs and
    # column footprints sit outside the clear widths of the runs and stairs.
    start, turn, middle = step_end+1.35, e-1.36, rise/2
    front, divider, rear = .70, 1.80, 2.99
    edge.floor(s, step_end, 2.34, rear, rise, rise)
    edge.floor(s, e, rear, back, rise, rise)
    edge.floor(step_end, start, 0., divider, floor_y, floor_y)
    # Close the thin tile edge where the ground path meets the porch apron.
    edge.face(s, start, 0., floor_y, TILE, 16,
              uv=(_tile_uv(s,-floor_y), _tile_uv(start,-floor_y),
                  _tile_uv(start,0.), _tile_uv(s,0.)))
    edge.floor(step_end, start, divider+.09, rear, rise, rise)
    edge.floor(start, turn, front, divider, floor_y, middle)
    edge.floor(start, turn, divider+.09, rear, rise, middle)
    edge.floor(turn, e, front, rear, middle, middle)
    # Continuous low stone curb. Its open end meets the right reveal, so
    # neither the slope break nor the wall gets a hidden coplanar end face.
    curb, cap, stone = .24, .235, (131,122,108)
    for a, b, lo, hi in ((start,turn,floor_y,middle),(turn,e,middle,middle)):
        outside = ((a,floor_y,curb),(b,floor_y,curb),(b,hi+cap,curb),(a,lo+cap,curb))
        inside = ((b,hi,front),(a,lo,front),(a,lo+cap,front),(b,hi+cap,front))
        edge.surface(outside, stone, 16, tuple((along,y) for along,y,_ in outside))
        edge.surface(inside, stone, 16, tuple((along,y) for along,y,_ in inside))
        edge.surface(((a,lo+cap,curb),(b,hi+cap,curb),
                      (b,hi+cap,front),(a,lo+cap,front)), stone)
    edge.surface(((start,floor_y,front),(start,floor_y,curb),
                  (start,floor_y+cap,curb),(start,floor_y+cap,front)), stone)
    # The high run's retaining riser faces the low run. Its cap spans their
    # separation, with no open crack between the side and the two landings.
    edge.face(step_end, start, floor_y, rise, BROWN, 16, divider)
    edge.surface(((step_end,rise,divider),(start,rise,divider),
                  (start,rise,divider+.09),(step_end,rise,divider+.09)), BROWN)
    edge.m.tri(edge.point(start, floor_y, divider), edge.point(turn, middle, divider),
               edge.point(start, rise, divider), BROWN)
    edge.surface(((start,rise,divider),(turn,middle,divider),
                  (turn,middle,divider+.09),(start,rise,divider+.09)), BROWN)
    edge.m.tri(edge.point(start, rise, rear), edge.point(turn, middle, rear),
               edge.point(turn, rise, rear), BROWN)
    edge.face(turn, e, middle, rise, BROWN, 16, rear)

    for d, lo, hi in ((front-.07, floor_y+.235, middle+.235),
                      (divider-.045, floor_y, middle),
                      (divider+.135, rise, middle), (rear-.045, rise, middle)):
        _handrail(edge, start, turn, d, lo, hi)

    for a, d, low in ((step_end+.38,.51,floor_y),(e-3.40,.51,.28),(e-5.8,3.86,rise)):
        edge.solid(a-.225, a+.225, d-.16, d+.16, low, h-low, (109,88,85), 16, caps=False)
        _globe(edge, a, 3.39, d-.33)


def _glass_normal(a, b, c):
    normal = np.cross(np.subtract(b, a), np.subtract(c, a))
    x, y, z = normal / np.linalg.norm(normal)
    return math.atan2(z,x), float(y)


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
        left, right = (b[0],CORNER_EAVES,b[1]), (a[0],CORNER_EAVES,a[1])
        m.tri(left, right, tip, (99,124,136), 26, (_glass_normal(left,right,tip),)*3)
    # Shallow arched north hall with a strip of high-level glazing at its crest.
    x0,z0,x1,z1 = hall.bounds
    profile = [(z0+(z1-z0)*i/8, EAVES+.28+1.35*math.sin(math.pi*i/8)) for i in range(9)]
    for i,((za,ya),(zb,yb)) in enumerate(zip(profile,profile[1:])):
        roof_panel = ((x0,ya,za),(x0,yb,zb),(x1,yb,zb),(x1,ya,za))
        if i == 4:
            m.quad(*roof_panel, (115,139,144), 26, (_glass_normal(*roof_panel[:3]),)*4)
        else:
            m.quad(*roof_panel, ROOF)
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
        # The path node splits the south wall into two nearly collinear metre
        # segments. Join those wall faces to centre the stairs on that node.
        coords = list(ring.simplify(.006).coords)
        for a,b in zip(coords,coords[1:]):
            if math.dist(a,b) < .002:
                continue
            edge = _Elevation(m,a,b)
            south = not courtyard and min(a[1],b[1]) > 336.
            pavilion = not courtyard and min(a[1],b[1]) > 316. and min(a[0],b[0]) > -289.
            east_end = pavilion and edge.uz < -.98 and min(a[0],b[0]) > -265.
            lower = (.025,1.04,3.45,4.12)
            if south and edge.length > 20.:
                start, end = 4.86, 19.10
                _porch(edge, start, end)
                _row(edge, 0, start, lower, BROWN, courtyard, inset=.18)
                _row(edge, end, edge.length, lower, BROWN, courtyard, inset=.18)
            elif east_end:
                edge.face(0, edge.length, .025, .47, PLINTH, 16)
                edge.face(0, edge.length, .47, lower[-1], BROWN, 16)
            else:
                inset = .16 if not courtyard and edge.ux > .98 and min(a[1],b[1]) > 322. else 0.
                _row(edge,0,edge.length,lower,BROWN,courtyard,inset=inset)
            _row(edge,0,edge.length,(4.12,4.86,7.24,8.10),CREAM,courtyard,
                 inset=.18 if pavilion else 0.)
            _row(edge,0,edge.length,(8.10,8.89,11.22,EAVES-.12),CREAM,courtyard,pavilion)
            edge.face(0,edge.length,EAVES-.12,EAVES,CREAM if pavilion else COPING)
    _roof(m,p)
    return True
