"""The photographed Solunskiy church shell at Admirala Cherokova, 10.

Primary photographs: https://hramsolunskiy.ru/ and /about (parish website).
The OSM way 903774240 remains the ground footprint and collision authority.
Upper dimensions are estimates from the built shell in those photographs:
cream clinker, four curved gables, an east apse, west belfry and gold cupolas.
This is an architectural interpretation, without transient scaffolding/cranes.
No new atlas, material, terrain, navigation or collision data is introduced.
"""
import math

import mapbox_earcut
import numpy as np
from shapely.geometry import Polygon


OSM_ID = '903774240'
CLINKER = (223, 213, 187)
STONE = (235, 224, 198)
PLINTH = (167, 166, 148)
METAL = (139, 153, 151)
GOLD = (204, 168, 83)
DARK = (54, 64, 64)


def _polygons(g):
    if g.is_empty:
        return
    if g.geom_type == 'Polygon':
        yield g
    else:
        for part in getattr(g, 'geoms', ()):
            yield from _polygons(part)


def _triangles(p):
    for poly in _polygons(p):
        rings = [list(r.coords)[:-1] for r in (poly.exterior, *poly.interiors)]
        pts = np.array([v for ring in rings for v in ring], dtype=np.float64)
        ends = np.cumsum([len(r) for r in rings], dtype=np.uint32)
        for ids in mapbox_earcut.triangulate_float64(pts, ends).reshape(-1, 3):
            yield pts[ids]


class _Builder:
    """Local east/south axes follow the slight rotation of the surveyed plan."""
    def __init__(self, mesh, footprint):
        self.m = mesh
        corners = list(footprint.minimum_rotated_rectangle.exterior.coords)[:-1]
        edges = [(a, b) for a, b in zip(corners, corners[1:] + corners[:1])]
        a, b = max(edges, key=lambda e: math.dist(*e))
        length = math.dist(a, b)
        ux, uz = (b[0] - a[0]) / length, (b[1] - a[1]) / length
        if ux < 0:
            ux, uz = -ux, -uz
        self.u, self.v = (ux, uz), (-uz, ux)
        self.w = length
        self.d = min(math.dist(a, b) for a, b in edges)
        c = footprint.centroid
        self.origin = (c.x - ux * self.w / 2 + uz * self.d / 2,
                       c.y - uz * self.w / 2 - ux * self.d / 2)

    def pos(self, u, y, v):
        return (self.origin[0] + self.u[0] * u + self.v[0] * v, y,
                self.origin[1] + self.u[1] * u + self.v[1] * v)

    def tri(self, a, b, c, color, mat=0, uv=None):
        a, b, c = (self.pos(*pt) for pt in (a, b, c))
        if mat in (26, 27):
            normal = np.cross(np.subtract(b, a), np.subtract(c, a))
            normal /= max(float(np.linalg.norm(normal)), 1e-8)
            # Existing reflective metal/glass materials encode normals in UV.
            tex = (math.atan2(normal[2], normal[0]), float(normal[1]))
            uv = (tex, tex, tex)
        self.m.tri(a, b, c, color, mat, uv)

    def quad(self, a, b, c, d, color, mat=0, uv=None):
        uv = uv or ((0, 0), (1, 0), (1, 1), (0, 1))
        self.tri(a, b, c, color, mat, (uv[0], uv[1], uv[2]))
        self.tri(a, c, d, color, mat, (uv[0], uv[2], uv[3]))

    def wall_shape(self, a, b, shape, color, mat=0, offset=0.):
        length = math.dist(a, b)
        ux, uz = (b[0] - a[0]) / length, (b[1] - a[1]) / length
        def pt(t, y):
            return (a[0] + ux * t + uz * offset, y,
                    a[1] + uz * t - ux * offset)
        for tri in _triangles(shape):
            self.tri(*(pt(t, y) for t, y in tri), color, mat,
                     [(t * 4., y * 2.) for t, y in tri])

    def panel(self, a, b, lo, hi, color, mat=0, offset=0.):
        length = math.dist(a, b)
        self.wall_shape(a, b, Polygon(((0, lo), (length, lo), (length, hi), (0, hi))),
                        color, mat, offset)

    def volume(self, p, lo, hi, color=CLINKER, mat=16, roof=True):
        for ring in (p.exterior, *p.interiors):
            for a, b in zip(ring.coords, list(ring.coords)[1:]):
                self.panel(a, b, lo, hi, color, mat)
        if roof:
            for tri in _triangles(p):
                self.tri(*[(u, hi, v) for u, v in tri], METAL)

    def box(self, u, y, v, w, h, d, color, mat=0):
        p = [(u + du * w / 2, v + dv * d / 2)
             for du, dv in ((-1, -1), (1, -1), (1, 1), (-1, 1))]
        self.volume(Polygon(p), y, y + h, color, mat, False)
        for level in (y, y + h):
            self.quad(*[(x, level, z) for x, z in p], color, mat)


def _arch(mid, width, lo, hi):
    r = width / 2
    return Polygon([(mid - r, lo), (mid + r, lo),
                    *[(mid + r * math.cos(i * math.pi / 8),
                       hi - r + r * math.sin(i * math.pi / 8)) for i in range(9)]])


def _window(b, a, c, mid, width, lo, hi, *, open_bell=False):
    pane = _arch(mid, width, lo, hi)
    outer = _arch(mid, width + .24, lo - .11, hi + .12)
    b.wall_shape(a, c, outer.difference(pane), STONE, offset=.055)
    b.wall_shape(a, c, pane, DARK, 0 if open_bell else 27, -.65 if open_bell else .035)
    # Thin horizontal glazing bars and a deep lower sill are visible at foot level.
    if not open_bell:
        for y in np.arange(lo + .8, hi - width / 2, .9):
            b.wall_shape(a, c, Polygon(((mid-width/2, y-.025), (mid+width/2, y-.025),
                                        (mid+width/2, y+.025), (mid-width/2, y+.025))),
                         DARK, offset=.075)


def _gable_shape(length, lo, eave, rise, n=12):
    return Polygon([(0, lo), (length, lo),
                    *[(length * i / n, eave + rise * (1 - (2 * i / n - 1) ** 2))
                      for i in range(n, -1, -1)]])


def _gable(b, a, c, lo, eave, rise, holes=None):
    length = math.dist(a, c)
    shape = _gable_shape(length, lo, eave, rise)
    if holes is not None:
        shape = shape.difference(holes)
    b.wall_shape(a, c, shape, CLINKER, 16)
    top = _gable_shape(length, eave - .05, eave, rise)
    inner = _gable_shape(length, eave - .5, eave - .33, rise)
    b.wall_shape(a, c, top.difference(inner), STONE, offset=.13)


def _vault(b, u0, v0, u1, v1, eave, rise, crossed=True):
    n = 10
    def pos(i, j):
        u, v = u0 + (u1-u0)*i/n, v0 + (v1-v0)*j/n
        profile_v = 1 - (2*j/n - 1) ** 2
        profile_u = 1 - (2*i/n - 1) ** 2
        y = eave + rise * (max(profile_u, profile_v) if crossed else profile_v)
        return u, y, v
    for i in range(n if crossed else 1):
        ia, ib = (i, i + 1) if crossed else (0, n)
        for j in range(n):
            b.quad(pos(ia, j), pos(ib, j), pos(ib, j+1), pos(ia, j+1), METAL, 26)


def _rings(b, u, v, levels, color, n=24, mat=26):
    for (y0, r0), (y1, r1) in zip(levels, levels[1:]):
        for i in range(n):
            a, c = math.tau * i / n, math.tau * (i + 1) / n
            b.quad((u+r0*math.cos(a), y0, v+r0*math.sin(a)),
                   (u+r0*math.cos(c), y0, v+r0*math.sin(c)),
                   (u+r1*math.cos(c), y1, v+r1*math.sin(c)),
                   (u+r1*math.cos(a), y1, v+r1*math.sin(a)), color, mat)


def _cross(b, u, v, y, scale):
    b.box(u, y, v, .12*scale, 2.25*scale, .12*scale, GOLD, 26)
    b.box(u, y+1.55*scale, v, .13*scale, .12*scale, 1.45*scale, GOLD, 26)
    b.box(u, y+2.02*scale, v, .12*scale, .10*scale, .70*scale, GOLD, 26)
    # The lower Orthodox crossbar is diagonal in the north/south plane.
    for du in (-.065, .065):
        b.quad((u+du*scale, y+.39*scale, v-.48*scale),
               (u+du*scale, y+.64*scale, v+.48*scale),
               (u+du*scale, y+.76*scale, v+.48*scale),
               (u+du*scale, y+.51*scale, v-.48*scale), GOLD, 26)


def build_facade(mesh, footprint, key, tags, base, eave):
    """Replace only this landmark; outer_district still owns the unchanged block."""
    if str(key) != OSM_ID or base > .1:
        return False
    b = _Builder(mesh, footprint)
    # Basement and terrace retain the complete, untrimmed survey footprint.
    for ring in (footprint.exterior, *footprint.interiors):
        for a, c in zip(ring.coords, list(ring.coords)[1:]):
            def axis(pt, direction):
                return sum((pt[i]-b.origin[i])*direction[i] for i in (0,1))
            pieces = [(a, c)]
            if max(abs(axis(pt,b.u)) for pt in (a,c)) < .02:
                va, vc = axis(a,b.v), axis(c,b.v)
                stops = [va, 12.30, 15.60, vc] if va < vc else [va, 15.60, 12.30, vc]
                pieces = []
                for va, vc in ((stops[0],stops[1]),(stops[2],stops[3])):
                    pa, pc = b.pos(0,0,va), b.pos(0,0,vc)
                    pieces.append(((pa[0],pa[2]),(pc[0],pc[2])))
            for a,c in pieces:
                length = math.dist(a, c)
                mesh.quad((a[0], 0, a[1]), (c[0], 0, c[1]),
                          (c[0], 3.05, c[1]), (a[0], 3.05, a[1]), CLINKER, 16,
                          ((0, 0), (4*length, 0), (4*length, 6.10), (0, 6.10)))
    stair_cut = Polygon([(b.pos(u,0,v)[0],b.pos(u,0,v)[2])
                         for u,v in ((0,12.30),(4.0,12.30),(4.0,15.60),(0,15.60))])
    for part in _polygons(footprint.difference(stair_cut)):
        mesh.slab(part, 3.05, (171, 174, 162))
    # Low basement glazing, a granite foot and coping replace generic house bays.
    for a, c in [((0, 0), (b.w, 0)), ((b.w, b.d), (0, b.d)),
                 ((0, b.d), (0, 0)), ((b.w, 0), (b.w, b.d))]:
        length = math.dist(a, c)
        west = a[0] == c[0] == 0
        opening = Polygon(((length-15.6,0),(length-12.3,0),
                           (length-12.3,3.3),(length-15.6,3.3))) if west else Polygon()
        for lo,hi,color,offset in ((.02,.34,PLINTH,.025),(2.87,3.12,STONE,.04)):
            panel = Polygon(((0,lo),(length,lo),(length,hi),(0,hi))).difference(opening)
            b.wall_shape(a,c,panel,color,offset=offset)
        for mid in np.arange(2.8, length - 1.5, 4.3):
            if west and length-16.1 < mid < length-11.8:
                continue
            pane = Polygon(((mid-.48, 1.0), (mid+.48, 1.0), (mid+.48, 2.33), (mid-.48, 2.33)))
            b.wall_shape(a, c, pane, DARK, 27, .025)

    u0, u1, v0, v1 = 15.5, 36.1, 3.55, 24.35
    main_edges = [((u0, v0), (u1, v0)), ((u1, v0), (u1, v1)),
                  ((u1, v1), (u0, v1)), ((u0, v1), (u0, v0))]
    for a, c in main_edges:
        _gable(b, a, c, 3.05, 16.4, 4.2)
        length = math.dist(a, c)
        # Photographs show tall groups of three, rather than apartment windows.
        for mid in (length/2-2.15, length/2, length/2+2.15):
            _window(b, a, c, mid, .86, 8.0, 15.6)
        b.panel(a, c, 3.06, 3.43, STONE, offset=.075)
    _vault(b, u0, v0, u1, v1, 16.4, 4.2)

    # Eastern semicircular sanctuary and its dark, shallow metal half dome.
    apse = Polygon([(34.9, 8.15),
                    *[(36.1+5.8*math.cos(a), 13.95+5.8*math.sin(a))
                      for a in np.linspace(-math.pi/2, math.pi/2, 13)], (34.9, 19.75)])
    b.volume(apse, 3.05, 10.55)
    arc = list(apse.exterior.coords)[1:-2]
    for a, c in zip(arc, arc[1:]):
        length = math.dist(a, c)
        if int(round((a[1]-8.15)*2)) % 3 == 0:
            _window(b, a, c, length/2, .62, 5.5, 9.2)
    # A half-round cap fits entirely over the apse; no outline is expanded.
    for i in range(12):
        a0, a1 = -math.pi/2+i*math.pi/12, -math.pi/2+(i+1)*math.pi/12
        for j in range(5):
            p0, p1 = j*math.pi/10, (j+1)*math.pi/10
            def pt(a, p):
                return (36.1+5.85*math.cos(p)*math.cos(a),
                        10.55+2.7*math.sin(p), 13.95+5.85*math.cos(p)*math.sin(a))
            b.quad(pt(a0,p0), pt(a1,p0), pt(a1,p1), pt(a0,p1), METAL, 26)

    # West narthex joins the smaller open belfry to the main upper church.
    b.volume(Polygon(((4.0, 7.5), (15.5, 7.5), (15.5, 20.4), (4.0, 20.4))), 3.05, 8.2)
    _vault(b, 10.5, 7.5, 15.5, 20.4, 8.2, 3.0, False)
    tower_edges = [((4.0, 7.5), (10.5, 7.5)), ((10.5, 7.5), (10.5, 20.4)),
                   ((10.5, 20.4), (4.0, 20.4)), ((4.0, 20.4), (4.0, 7.5))]
    for index, (a, c) in enumerate(tower_edges):
        length = math.dist(a, c)
        mids = (length/2-3.45, length/2, length/2+3.45) if index in (1,3) else (length/2,)
        holes = [_arch(mid, 1.65, 10.2, 14.0) for mid in mids]
        cut = holes[0]
        for h in holes[1:]:
            cut = cut.union(h)
        if index in (1, 3):
            _gable(b, a, c, 3.05, 14.35, 2.8, cut)
        else:
            b.wall_shape(a, c, Polygon(((0,3.05),(length,3.05),(length,14.35),(0,14.35))).difference(cut), CLINKER,16)
        for mid in mids:
            _window(b, a, c, mid, 1.65, 10.2, 14.0, open_bell=True)
    _vault(b, 4.0, 7.5, 10.5, 20.4, 14.35, 2.8, False)
    # Three small suspended bells remain dark against the open recesses.
    for v in (10.5, 13.95, 17.4):
        _rings(b, 4.8, v, [(12.1,.44),(12.65,.22),(12.85,.10)], (116,100,62), 8, 26)

    # Twelve narrow drum windows and a restrained faceted gold onion dome.
    cu, cv, radius = 25.8, 13.95, 3.75
    drum = Polygon([(cu+radius*math.cos(i*math.tau/24), cv+radius*math.sin(i*math.tau/24)) for i in range(24)])
    b.volume(drum, 20.25, 26.05, roof=False)
    coords = list(drum.exterior.coords)
    for i, (a, c) in enumerate(zip(coords, coords[1:])):
        if i % 2 == 0:
            _window(b, a, c, math.dist(a,c)/2, .66, 21.15, 25.12)
    _rings(b,cu,cv,[(25.84,3.82),(26.15,3.96),(26.34,3.96)], DARK)
    _rings(b,cu,cv,[(26.34,3.95),(27.1,4.04),(28.1,3.78),(29.15,3.02),
                    (30.15,1.94),(30.95,.65),(31.45,.13)],GOLD)
    _cross(b,cu,cv,31.4,1.0)
    _rings(b,7.3,cv,[(17.05,.64),(17.6,.64)],STONE,12,0)
    _rings(b,7.3,cv,[(17.6,.70),(18.0,.95),(18.45,.89),(19.0,.50),(19.4,.10)],GOLD,16)
    _cross(b,7.3,cv,19.35,.62)

    # Terrace balustrades, wall lamps and the west doorway stay inside the block.
    for v in (5.0, 22.9):
        b.box(7.5,3.10,v,12.0,.15,.24,STONE)
        b.box(7.5,4.04,v,12.0,.17,.30,STONE)
        for u in np.arange(1.8,13.5,1.4):
            b.box(u,3.25,v,.17,.83,.17,STONE)
    _window(b,(4.0,20.4),(4.0,7.5),6.45,2.35,3.1,6.85)
    # The observed upper portal is reached from the lower street level. Keep
    # the interpreted flight inside the already blocked OSM building footprint.
    for step in range(12):
        b.box((step+.5)/3,0,13.95,1/3,3.05*(step+1)/12,3.30,PLINTH)
    for v in (12.15,15.75):
        for u in (.15,1.05,1.95,2.85,3.75):
            b.box(u,3.05*u/4,v,.065,.90,.065,DARK)
        b.quad((.1,.94,v-.045),(3.9,3.84,v-.045),
               (3.9,3.92,v+.045),(.1,1.02,v+.045),DARK)
    for v in (9.8,18.1):
        b.box(3.88,5.8,v,.20,.42,.27,DARK)
        b.box(3.76,5.87,v,.12,.28,.18,(230,217,175))
    return True
