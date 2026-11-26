"""Exterior of kindergarten No. 89, Brigantina, Admirala Konovalova 6k1.

The local OSM footprint is 72.49 × 29.31 m and 1516.32 m². The building
has three storeys and flat roofs. The photos and aerial view show the warm
glazed bays, cream string courses, dark tiled base, stepped parapets and
covered approaches around the southern court. The kindergarten documents
ramps, yellow stair edges and call buttons. References used for observation:
https://www.openstreetmap.org/way/176817698
https://www.openstreetmap.org/way/530097453
https://gsomurman.ru/files/news/2015-10-08/%D0%9F%D0%B5%D1%80%D0%B2%D0%BE%D0%B5%20%D0%B8%D0%B7%D0%B4%D0%B0%D0%BD%D0%B8%D0%B5%20%D0%9A%D0%B0%D1%82%D0%B0%D0%BB%D0%BE%D0%B3%D0%B0%20%D0%BE%D0%B1%D1%8A%D0%B5%D0%BA%D1%82%D0%BE%D0%B2%202013-2014.pdf#page=37
https://spb.ros-spravka.ru/upload/iblock/c83/%D0%B7%D0%B4%D0%B0%D0%BD%D0%B8%D0%B5.jpg
https://www.arcgis.com/apps/mapviewer/index.html?basemap=satellite&center=30.1528,59.8505&level=19
https://brigantina89.spb.ru/материально-техническое-обеспечение/

Portal placement, heights, bay divisions and materials are reconstructions.
The shallow entrance assemblies are scenery inside the building blocker.
The yard paving follows the existing map. All surfaces use game materials.
"""
import math

from shapely.geometry import LineString, Point, Polygon, box
from shapely.geometry.polygon import orient
from shapely.ops import unary_union


OSM_ID = '176817698'
PARCEL_ID = '172139374'

# Four glazing wraps on the projecting southern bays, in local east/south metres.
OCHRE_BAYS = unary_union([
    box(406.8, 290.10, 412.1, 294.1),
    box(426.0, 290.25, 431.9, 294.1),
    box(445.8, 289.80, 451.2, 292.9),
    box(465.3, 289.65, 470.5, 292.9),
])
# Approximate centres of the three south-facing recess walls on this OSM way.
ENTRY_CENTRES = ((417.62, 289.36), (438.89, 285.97), (458.32, 289.05))

PLASTER = (234, 232, 223)
OCHRE = (206, 179, 146)
FASCIA = (208, 199, 182)
BAND_EDGE = (230, 225, 213)
SILL = (178, 151, 117)
SOFFIT = (133, 117, 99)
FRAME = (66, 48, 39)
METAL = (101, 80, 63)
PLINTH = (63, 65, 65)
STONE = (112, 112, 108)
ROOF = (123, 124, 117)
TREAD_MARK = (200, 162, 56)

PLINTH_HEIGHT = .52
PORTAL_HEAD = 3.25
LOW_ROOF = 7.38
UPPER_RIM = 10.77
HIGH_ROOF = 11.02

LOWER_LEVELS = ((PLINTH_HEIGHT, 1.13, 3.02, 3.34), (4.09, 4.15, 6.46, 7.21))
UPPER_LEVELS = ((LOW_ROOF, 7.93, 9.97, 10.60),)


def _pieces(shape):
    if shape.geom_type == 'Polygon' and not shape.is_empty and shape.area > .002:
        yield shape
    elif hasattr(shape, 'geoms'):
        for piece in shape.geoms:
            yield from _pieces(piece)


def _roof_zones(p):
    # Use the long north edge as a datum for the two high wings. A single cut
    # supplies both roof levels, preserving the wall and roof joint exactly.
    ring = list(p.exterior.coords)
    a, b = max(zip(ring, ring[1:]), key=lambda pair: math.dist(*pair))
    if b[0] < a[0]:
        a, b = b, a
    length = math.dist(a, b)
    ux, uz = (b[0] - a[0]) / length, (b[1] - a[1]) / length

    def pt(u, v):
        return a[0] + u * ux - v * uz, a[1] + u * uz + v * ux

    def strip(start, end):
        return Polygon([pt(start, 9.9), pt(end, 9.9), pt(end, 60), pt(start, 60)])

    mask = strip(-60, 14.05).union(strip(28.90, 100))
    return p.intersection(mask), p.difference(mask)


def _roof(mesh, piece, base, scale, upper):
    rim_height = base + (UPPER_RIM if upper else LOW_ROOF) * scale
    mesh.slab(piece, rim_height, ROOF)
    if upper:
        for p in _pieces(piece.intersection(OCHRE_BAYS)):
            cap = base + HIGH_ROOF * scale
            flashing = cap - .06 * scale
            p = orient(p, sign=-1)
            mesh.walls(p, rim_height, flashing, OCHRE)
            mesh.walls(p, flashing, cap, METAL)
            mesh.slab(p, cap, METAL)


class _Elevation:
    def __init__(self, mesh, a, b, base, scale):
        self.mesh = mesh
        self.a = a
        self.length = math.dist(a, b)
        self.ux = (b[0] - a[0]) / self.length
        self.uz = (b[1] - a[1]) / self.length
        self.base = base
        self.scale = scale

    def vertex(self, s, height, inset=0.):
        x, z = self.a
        return (x + self.ux * s + self.uz * inset, self.base + height * self.scale,
                z + self.uz * s - self.ux * inset)

    def panel(self, left, right, lo, hi, color, mat=0, inset=0., uv=None):
        self.mesh.quad(self.vertex(left, lo, inset), self.vertex(right, lo, inset),
                       self.vertex(right, hi, inset), self.vertex(left, hi, inset),
                       color, mat, uv or ((left, lo), (right, lo), (right, hi), (left, hi)))

    def tread(self, left, right, near, far, height, color, mat=0):
        self.mesh.quad(self.vertex(left, height, near), self.vertex(right, height, near),
                       self.vertex(right, height, far), self.vertex(left, height, far),
                       color, mat, ((left, 0), (right, 0), (right, 1), (left, 1)))

    def prism(self, left, right, profile, color, joined_edge=None):
        # Extrude a four-point section in (inset, height) coordinates.
        # An edge meeting another surface needs no cap at their junction.
        lo = [self.vertex(left, y, d) for d, y in profile]
        hi = [self.vertex(right, y, d) for d, y in profile]
        self.mesh.quad(*reversed(lo), color)
        self.mesh.quad(*hi, color)
        for i in range(4):
            if i != joined_edge:
                j = (i + 1) % 4
                self.mesh.quad(lo[i], lo[j], hi[j], hi[i], color)

    def trim(self, left, right, near, far, lo, hi, color, joined_edge):
        self.prism(left, right, ((near, lo), (far, lo), (far, hi), (near, hi)),
                   color, joined_edge)

    def bays(self, b, portal):
        line = LineString((self.a, b))
        warm = line.intersection(OCHRE_BAYS)
        spans = warm.geoms if warm.geom_type == 'MultiLineString' else (warm,)
        ends = {0., self.length}
        for span in spans:
            if span.geom_type == 'LineString' and span.length > .03:
                ends.update(sorted(line.project(Point(p)) for p in (span.coords[0], span.coords[-1])))
        ends = sorted(ends)
        for start, end in zip(ends, ends[1:]):
            width = end - start
            if width < .000001:
                continue
            ochre = OCHRE_BAYS.covers(line.interpolate((start + end) / 2))
            count = max(1, round(width / 4.35))
            if portal:
                count = 1 if width < 6. else 3
            for index in range(count):
                yield (start + width * index / count, start + width * (index + 1) / count,
                       ochre, portal and index == count // 2)

    def skirting(self, left, right):
        self.panel(left, right, 0., .47, PLINTH, 16)
        self.panel(left, right, .47, PLINTH_HEIGHT, (92, 89, 85))

    def window(self, left, right, sill, head, ochre, variant, recessed):
        sample = (6, 5, 7, 6, 1, 7)[variant % 6]

        def glaze(x0, x1, lo, hi, depth, u0=.008, u1=.992):
            uv = ((sample + u0, .006), (sample + u1, .006),
                  (sample + u1, .994), (sample + u0, .994))
            self.panel(x0, x1, lo, hi, (255, 255, 255), 39, depth, uv)

        if not recessed:
            glaze(left, right, sill, head, 0.)
            return
        depth = .10 if ochre else .17
        x0, x1 = left + .053, right - .053
        y0, y1 = sill + .036, head - .047
        outside = (self.vertex(left, sill), self.vertex(right, sill),
                   self.vertex(right, head), self.vertex(left, head))
        inside = (self.vertex(x0, y0, depth), self.vertex(x1, y0, depth),
                  self.vertex(x1, y1, depth), self.vertex(x0, y1, depth))
        jamb = FRAME if ochre else FASCIA
        for i, color in enumerate((SILL, jamb, SOFFIT, jamb)):
            j = (i + 1) % 4
            self.mesh.quad(outside[i], outside[j], inside[j], inside[i], color)
        if ochre:
            # A wider walnut-coloured meeting stile around the glazing wraps.
            mid = x0 + .53 * (x1 - x0)
            half = .043
            sample_half = .984 * half / (x1 - x0)
            glaze(x0, mid - half, y0, y1, depth, u1=.53 - sample_half)
            self.panel(mid - half, mid + half, y0, y1, FRAME, inset=depth)
            glaze(mid + half, x1, y0, y1, depth, u0=.53 + sample_half)
        else:
            glaze(x0, x1, y0, y1, depth)

    def canopy(self, left, right):
        # A rounded, shallow canopy with a visible shell thickness and end caps.
        roof = ((.04, 2.76), (.24, 2.96), (.50, 3.07), (.85, 3.11))
        skin = .035
        for (near, lo), (far, hi) in zip(roof, roof[1:]):
            p = (self.vertex(left, lo, near), self.vertex(right, lo, near),
                 self.vertex(right, hi, far), self.vertex(left, hi, far))
            q = (self.vertex(left, lo - skin, near), self.vertex(right, lo - skin, near),
                 self.vertex(right, hi - skin, far), self.vertex(left, hi - skin, far))
            self.mesh.quad(*p, (155, 153, 140))
            self.mesh.quad(*reversed(q), (115, 112, 104))
            self.mesh.quad(p[0], p[3], q[3], q[0], METAL)
            self.mesh.quad(p[2], p[1], q[1], q[2], METAL)
        front, bottom = roof[0]
        self.panel(left, right, bottom - skin, bottom, METAL, inset=front)

    def portal(self, left, right):
        threshold, ceiling, depth = .30, PORTAL_HEAD, .85
        # The wall faces stop at the opening edges, so there are no decals or
        # coincident doorway backing planes. Steps are wholly inside the shell.
        for side, color in ((left, SOFFIT), (right, SILL)):
            side_quad = (self.vertex(side, 0.), self.vertex(side, 0., depth),
                         self.vertex(side, ceiling, depth), self.vertex(side, ceiling))
            if side == right:
                side_quad = tuple(reversed(side_quad))
            self.mesh.quad(*side_quad, color)
        ceiling_quad = (self.vertex(left, ceiling), self.vertex(right, ceiling),
                        self.vertex(right, ceiling, depth), self.vertex(left, ceiling, depth))
        self.mesh.quad(*reversed(ceiling_quad), SOFFIT)

        for near, far, bottom, top in ((0., .25, 0., .15), (.25, depth, .15, threshold)):
            self.panel(left, right, bottom, top - .032, STONE, 23, near,
                       ((left, 0.), (right, 0.), (right, .78), (left, .78)))
            self.panel(left, right, top - .032, top, TREAD_MARK, inset=near)
            self.tread(left, right, near, far, top, STONE, 24)

        mid = (left + right) * .5
        self.panel(left, right, threshold, .79, FRAME, inset=depth)
        self.panel(left, right, 2.31, 2.38, FRAME, inset=depth)
        self.panel(left, right, 2.63, ceiling, SOFFIT, inset=depth)
        stiles = ((left, left + .09), (mid - .043, mid + .043), (right - .09, right))
        panes = ((left + .09, mid - .043), (mid + .043, right - .09))
        # Keep the transom and door frames on the same backing plane.
        glass_uv = ((math.atan2(self.ux, -self.uz), 0.),) * 4
        for lo, hi in ((.79, 2.31), (2.38, 2.63)):
            for s0, s1 in stiles:
                self.panel(s0, s1, lo, hi, FRAME, inset=depth)
            for s0, s1 in panes:
                self.panel(s0, s1, lo, hi, (255, 255, 255), 27, depth, glass_uv)
        for s in (mid - .125, mid + .092):
            self.trim(s, s + .033, .79, depth, 1.01, 1.22, METAL, joined_edge=1)
        self.trim(right - .19, right - .098, .78, depth, 1.42, 1.58,
                  (173, 174, 163), joined_edge=1)
        self.trim(right - .16, right - .125, .755, .78, 1.48, 1.522, FRAME, joined_edge=1)

        self.canopy(left + .025, right - .025)
        for s in (left + .084, right - .122):
            self.trim(s + .005, s + .033, .11, .15, .15, .91, METAL, joined_edge=0)
            self.trim(s + .005, s + .033, .62, .66, threshold, 1.04, METAL, joined_edge=0)
            self.prism(s, s + .038, ((.05, .883), (.71, 1.015),
                                     (.71, 1.055), (.05, .923)), METAL)


def _elevation(mesh, a, b, lower, base, scale):
    if math.dist(a, b) < .03:
        return
    face = _Elevation(mesh, a, b, base, scale)
    mid = ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2)
    entry = lower and any(math.dist(mid, centre) < .025 for centre in ENTRY_CENTRES)
    length = face.length
    levels = LOWER_LEVELS if lower else UPPER_LEVELS
    if lower:
        if not entry:
            face.skirting(0, length)
        face.panel(0, length, 3.34, 3.43, BAND_EDGE)
        face.panel(0, length, 3.43, 3.98, FASCIA)
        face.panel(0, length, 3.98, 4.09, BAND_EDGE)
    for index, (start, end, ochre, door) in enumerate(face.bays(b, entry)):
        width = end - start
        tone = ((int(a[0] + a[1]) + index * 3) % 5 - 2) * 2
        color = tuple(c + tone for c in (OCHRE if ochre else PLASTER))
        if door:
            margin = max(.20, (width - 2.45) * .5)
            left, right = start + margin, end - margin
            face.skirting(start, left)
            face.skirting(right, end)
            face.panel(start, left, PLINTH_HEIGHT, PORTAL_HEAD, color)
            face.panel(right, end, PLINTH_HEIGHT, PORTAL_HEAD, color)
            face.panel(start, end, PORTAL_HEAD, 3.34, color)
            face.portal(left, right)
        elif entry:
            face.skirting(start, end)
        for floor, (bottom, sill, head, top) in enumerate(levels):
            if door and floor == 0:
                continue
            if width < 1.85:
                face.panel(start, end, bottom, top, color)
                continue
            margin = .16 if ochre else .20 + .027 * (index % 3)
            left, right = start + width * margin, end - width * margin
            lintel = head if ochre else head + .11
            face.panel(start, end, bottom, sill, color)
            face.panel(start, left, sill, lintel, color)
            face.panel(right, end, sill, lintel, color)
            if not ochre:
                face.panel(left, right, head, lintel, SILL)
            face.panel(start, end, lintel, top, color)
            face.window(left, right, sill, head, ochre, index + 2 * floor + int(a[0]),
                        recessed=lower or ochre)
    rim = LOW_ROOF if lower else UPPER_RIM
    flashing = rim - .044 if lower else rim - .06
    face.panel(0, length, levels[-1][-1], flashing, BAND_EDGE)
    face.panel(0, length, flashing, rim, METAL)


def build_facade(mesh, p, key, t, base, eave):
    """Append the complete exterior. The district owns the footprint blocker."""
    if str(key) != OSM_ID or p.is_empty:
        return False
    p = orient(p, sign=-1)
    scale = (eave - base) / HIGH_ROOF if t.get('height') and eave > base else 1.
    high, low = _roof_zones(p)
    for ring in (p.exterior, *p.interiors):
        for a, b in zip(ring.coords, list(ring.coords)[1:]):
            _elevation(mesh, a, b, True, base, scale)
    for piece in _pieces(low):
        _roof(mesh, piece, base, scale, upper=False)
    for wing in _pieces(high):
        wing = orient(wing, sign=-1)
        for ring in (wing.exterior, *wing.interiors):
            for a, b in zip(ring.coords, list(ring.coords)[1:]):
                _elevation(mesh, a, b, False, base, scale)
        _roof(mesh, wing, base, scale, upper=True)
    return True
