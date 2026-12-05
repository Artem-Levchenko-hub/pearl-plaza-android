"""Street-level geometry of the Valaam Naval Cadets bridge on Katernikov.

Mostotrest's bridge 415 inventory gives the width and three continuous spans.
Its photo gallery shows the tubes, folded road barriers, twin-arm standards,
seals and piers. Deck limits and the street axis follow the local OSM ways.
The September 2026 press photo shows the nameplate; its station, all heights
and the sizes of individual details are estimates.
"""
import math
from bisect import bisect_right
from itertools import groupby

import mapbox_earcut
import numpy as np
from shapely.geometry import LineString, Point, Polygon

from embankment import WATER_LEVEL
from matisov_detail import bridge_gullies, recessed_grate


DECK_ID = '645957389'
ROAD_ID = '154804583'
WAYS = {ROAD_ID, '242538966', '242538967'}
SOUTH_EAST_FOOTWAY = '242538970'
WIDTH = 21.63
ROAD_WIDTH = 12.40
EDGE = WIDTH / 2
KERB = ROAD_WIDTH / 2
FOOT_ASPHALT_INNER = KERB + .50
FOOT_ASPHALT_OUTER = EDGE - .43
ASPHALT = (82, 86, 89)
FOOT_ASPHALT = (136, 132, 128)
GREEN = (101, 150, 125)
STEEL = (158, 169, 170)
SHADOW_STEEL = (114, 126, 130)
CONCRETE = (166, 168, 162)
WET_CONCRETE = (125, 130, 116)
SEAL = (60, 62, 59)
ASPHALT_UV = [(3., 0.)] * 4

# A compact inlay for the lettering on the painted metal nameplate.
LETTERS = {
    'А': ('010', '101', '111', '101', '101'),
    'В': ('110', '101', '110', '101', '110'),
    'Г': ('111', '100', '100', '100', '100'),
    'И': ('1001', '1011', '1011', '1101', '1001'),
    'К': ('101', '110', '100', '110', '101'),
    'Л': ('011', '101', '101', '101', '101'),
    'М': ('10001', '11011', '10101', '10001', '10001'),
    'Н': ('101', '101', '111', '101', '101'),
    'О': ('111', '101', '101', '101', '111'),
    'С': ('111', '100', '100', '100', '111'),
    'Т': ('111', '010', '010', '010', '010'),
    'Х': ('101', '101', '010', '101', '101'),
    'Ю': ('10111', '10101', '11101', '10101', '10111'),
    ' ': ('00',) * 5,
}


def ink_rectangles(text):
    rows = ['0'.join(LETTERS[ch][i] for ch in text) for i in range(5)]
    active = {}
    for row, bits in enumerate([*rows, '']):
        start = 0
        following = {}
        for bit, run in groupby(bits):
            end = start+sum(1 for _ in run)
            span = (start, end, bit)
            following[span] = active.pop(span, row)
            start = end
        for (left, right, bit), top in active.items():
            yield left, right, top, row, bit
        active = following


def find(areas, roads):
    deck = next((p for _, p, key in areas if key == DECK_ID), None)
    axis = next((line for _, line, _, key in roads if key == ROAD_ID), None)
    if deck is not None and axis is not None:
        return Bridge(deck, axis)


class Bridge:
    def __init__(self, deck, axis):
        ends = sorted((axis.coords[0], axis.coords[-1]), key=lambda p: -p[1])
        self.x, self.z = ends[0]
        self.length = length = math.dist(*ends)
        self.dx = (ends[1][0] - self.x) / length
        self.dz = (ends[1][1] - self.z) / length
        # Centre the published width between the two surveyed fascia edges.
        def midpoint(s):
            x, z = self.x + s*self.dx, self.z + s*self.dz
            cross = LineString([(x-k*self.dz, z+k*self.dx) for k in (-30., 30.)])
            q = deck.intersection(cross).centroid
            return -(q.x-x)*self.dz + (q.y-z)*self.dx
        start, end = midpoint(2.), midpoint(length-2.)
        self.skew = (end-start)/(length-4.)
        self.centre = start - 2.*self.skew
        self.footprint = self.patch(0., length, -EDGE, EDGE)

    def xy(self, s, d):
        # The carriageway follows the mapped street centreline into both
        # approaches. The small survey skew belongs to the two footways.
        sidewalk = min(1., max(0., (abs(d)-KERB)/(EDGE-KERB)))
        offset = d + sidewalk*(self.centre + s*self.skew)
        return self.x + s*self.dx - offset*self.dz, self.z + s*self.dz + offset*self.dx

    def patch(self, a, b, left, right):
        return Polygon([self.xy(a,left), self.xy(b,left), self.xy(b,right), self.xy(a,right)])

    def south_east_landing(self, path, width):
        """Join the deck asphalt to the first bend in the mapped footway."""
        # Ways 242538966 and 242538970 share node 2500062084 and the same
        # surface tag. Keep the mapped path and both modeled pavement widths.
        left = self.xy(0., FOOT_ASPHALT_INNER)
        right = self.xy(0., FOOT_ASPHALT_OUTER)
        mouth = LineString((left, right))
        coords = list(path.coords)
        if mouth.distance(Point(coords[-1])) < mouth.distance(Point(coords[0])):
            coords.reverse()
        start, bend = coords[:2]
        length = math.dist(start, bend)
        if length == 0. or not self.footprint.covers(Point(start)):
            return Polygon()
        scale = width / (2 * length)
        ox, oz = (bend[1] - start[1]) * scale, (start[0] - bend[0]) * scale
        return Polygon((left, right, (bend[0] + ox, bend[1] + oz),
                        (bend[0] - ox, bend[1] - oz)))

    def elevation(self, s):
        run = max(0., min(s, self.length-s))
        crest = max(0., run-(self.length/2.-10.))
        return .024*(run - crest*crest/20.)

    def shadow_heights(self, xyz):
        """Project bridge casters onto the sloping deck instead of level ground."""
        x, z = xyz[:, :, 0] - self.x, xyz[:, :, 2] - self.z
        station = x*self.dx + z*self.dz
        offset = -x*self.dz + z*self.dx - (self.centre + station*self.skew)
        # Allow for the float32 coordinates in the baked mesh at the edges.
        on_deck = ((station >= -.001) & (station <= self.length + .001)
                   & (abs(offset) <= EDGE + .001)).all(axis=1)
        heights = xyz[:, :, 1]
        if not on_deck.any():
            return heights
        deck = np.fromiter((self.elevation(s) for s in station[on_deck].flat), dtype=np.float32)
        heights = heights.copy()
        heights[on_deck] -= deck.reshape(-1, 3)
        return heights

    def kerb(self, s):
        return .13 * min(1., max(0., min(s, self.length-s)/3.))

    def pt(self, s, d, height):
        x,z = self.xy(s,d)
        return x, self.elevation(s)+height, z

    def ribbon(self, m, a, b, section, color, *, end_section=None, close=False, material=0,
               uv=None, light_scale=None):
        # Each section is a polyline (transverse offset, height above roadway).
        start = [self.pt(a, d, h) for d, h in section]
        end = [self.pt(b, d, h) for d, h in end_section or section]
        for j in range(len(section) if close else len(section)-1):
            k = (j+1) % len(section)
            m.quad(start[j], end[j], end[k], start[k], color, material, uv, light_scale=light_scale)

    def solid(self, m, a, b, section, color, *, open_base=False, light_scale=None):
        self.ribbon(m, a, b, section, color, close=not open_base, light_scale=light_scale)
        faces = mapbox_earcut.triangulate_float64(np.asarray(section), np.array([len(section)], dtype=np.uint32))
        for station, reverse in ((a, True), (b, False)):
            points = [self.pt(station, d, h) for d, h in section]
            for face in faces.reshape(-1, 3):
                m.tri(*(points[i] for i in (face[::-1] if reverse else face)), color, light_scale=light_scale)

    def blade(self, m, s, side):
        rail = side*(EDGE-.14)
        # The foot spreads over the concrete coping. The thinner concave edge
        # curves up to a saddle that partly wraps the top tube.
        base = self.kerb(s)-.006
        profile = ((-.30, base), (-.176, .58), (-.067, .979),
                   (.016, 1.176), (.073, 1.11), (-.053, .675), (-.096, base))
        section = [(rail + side * d, h) for d, h in profile]
        for station in (s - .045, s + .045):
            self.solid(m, station - .014, station + .014, section, GREEN, open_base=True)
        foot = [(rail + side * d, height)
                for d, height in ((-.30, base), (-.09, base), (-.09, base + .023), (-.30, base + .023))]
        self.solid(m, s - .09, s + .09, foot, (77, 109, 91))

    def deck(self, m, cuts):
        # The seals and their steel edges replace the original asphalt faces.
        # All their vertices share the walking surface at the joints.
        seals = (1.6, self.length-1.6)
        offsets = (-.17, -.063, -.037, -.022, .022, .037, .063, .17)
        cuts = sorted({*cuts, *(s + offset for s in seals for offset in offsets)})
        gullies = bridge_gullies(self.length, cuts)
        cuts = sorted({*cuts, *(s for span in gullies for s in span)})
        for a, b in zip(cuts, cuts[1:]):
            half = .068*1.4
            distance = min(abs((a+b)/2-s) for s in seals)
            joint = None
            if distance < .022:
                joint = SEAL
            elif distance < .037:
                joint = (145, 149, 146)
            elif distance < .063:
                joint = (94, 98, 96)
            asphalt_material = 0 if joint else 38
            asphalt_uv = None if joint else ASPHALT_UV
            asphalt = (73, 77, 77) if distance < .17 else ASPHALT
            road_edges = [(-KERB, KERB)]
            if (a, b) in gullies:
                # The western wheel track stays clear. The grate replaces a
                # small patch of the shoulder on the original road plane.
                left, right = -KERB + .08, -KERB + .41
                road_edges = [(-KERB, left), (right, KERB)]
                recessed_grate(m, self.pt, a, b, left, right)
            for left, right in road_edges:
                self.ribbon(m, a, b, [(left, 0.), (right, 0.)], joint or asphalt,
                            material=asphalt_material, uv=asphalt_uv)
            if joint is None:
                # The analytic paint still measures 136 mm. The full bridge
                # lies outside the core atlas and uses the exterior paint mode.
                self.ribbon(m, a, b, [(-half, .009), (half, .009)], (220, 218, 204), material=37,
                            uv=[(-1.4, 8.), (-1.4, 8.), (1.4, 8.), (1.4, 8.)])
            h0, h1 = self.kerb(a), self.kerb(b)
            for side in (-1, 1):
                curb, edge = side*KERB, side*EDGE
                p = self.pt(a, curb, 0)
                q = self.pt(b, curb, 0)
                r = self.pt(b, curb, h1)
                t = self.pt(a, curb, h0)
                if h0 and h1:
                    m.quad(p, q, r, t, CONCRETE)
                elif h1:
                    m.tri(p, q, r, CONCRETE)
                else:
                    m.tri(p, q, t, CONCRETE)
                # Narrow concrete coping and dirty asphalt behind the barrier
                # read as material changes from the pedestrian path.
                wear = round(3.*math.sin(.09*(a+b)+side))
                dirty = (124+wear, 123+wear, 118+wear)
                strips = ((EDGE-KERB, joint, 0),) if joint else (
                    (.022, (114, 117, 112), 0), (.18, CONCRETE, 0),
                    (FOOT_ASPHALT_INNER-KERB, dirty, 38),
                    (FOOT_ASPHALT_OUTER-KERB, FOOT_ASPHALT, 38), (EDGE-KERB, CONCRETE, 0))
                start = curb
                for offset, color, material in strips:
                    end = curb+side*offset
                    self.ribbon(m, a, b, [(start, h0), (end, h0)], color,
                                end_section=[(start, h1), (end, h1)], material=material,
                                uv=ASPHALT_UV if material else None)
                    start = end

    def fascia(self, m, a, b, side):
        edge = side*EDGE
        coping = [(edge, self.kerb(a)), (edge, -.07), (edge-side*.13, -.22)]
        lip = [(edge, self.kerb(b)), *coping[1:]]
        self.ribbon(m, a, b, coping[:2], (168, 175, 175), end_section=lip[:2])
        self.ribbon(m, a, b, coping[1:], (129, 139, 140))
        web = (edge - side * .83, -.49)
        bottom = (edge - side * 1.03, -.68)
        self.ribbon(m, a, b, [coping[-1], web, bottom], (129, 141, 145))
        self.ribbon(m, a, b, [bottom, (0., -.68)], (84, 96, 100))

    def barrier(self, m, a, b, side):
        rail = side*(EDGE-.14)
        for h, radius, sides in ((.27, .026, 5), (.40, .028, 5), (.60, .029, 5),
                                 (.81, .033, 5), (1.11, .063, 8)):
            d = rail + side*(h-1.11)*.23
            angles = [i * math.tau / sides for i in range(sides)]
            lamps = (self.length / 3, 2 * self.length / 3) if side < 0 and h == 1.11 else ()
            stations = sorted({a, b, *(s + delta for s in lamps for delta in (-.28, -.17, .17, .28)
                                       if a < s + delta < b)})

            def section_at(s):
                distance = min((abs(s - lamp) for lamp in lamps), default=.28)
                blend = max(0., min(1., (distance - .17) / .11))
                r = .021 + (radius - .021) * blend
                centre_y = h + radius - r
                return [(d + r * math.cos(k), centre_y + r * math.sin(k)) for k in angles]

            for start, end in zip(stations, stations[1:]):
                self.ribbon(m, start, end, section_at(start), GREEN,
                            end_section=section_at(end), close=True)
            # Close the exposed tube ends at the south landing.
            if a == 0.:
                rim = [self.pt(a, across, height) for across, height in section_at(a)]
                for j in range(1, len(rim) - 1):
                    m.tri(rim[0], rim[j], rim[j + 1], GREEN)
        guard = side*(KERB+.18)
        # Two cold-formed lower beams and one squared, sloping end rail.
        for h in (.22, .42):
            fold = ((-.12, .052), (-.076, 0.), (-.12, -.052), (.014, -.037), (.014, .038))
            self.ribbon(m, a, b, [(guard+side*d, h+y) for d, y in fold], STEEL, close=True)
        section = ((-.075, -.102), (.046, -.102), (.046, 0.), (-.075, 0.))
        top = [(guard+side*d, self.barrier_height(a)+y) for d, y in section]
        end = [(guard+side*d, self.barrier_height(b)+y) for d, y in section]
        self.ribbon(m, a, b, top, STEEL, end_section=end, close=True)

    def barrier_height(self, s):
        return .63+.38*min(1., max(0., min(s, self.length-s)/3.))

    def barrier_post(self, m, s, side):
        guard = side*(KERB+.18)
        base, top = self.kerb(s)-.006, self.barrier_height(s)-.005
        profile = ((.17, base), (.052, base+.31), (.047, top), (-.048, top), (-.048, base))
        self.solid(m, s-.054, s+.054, [(guard+side*d, h) for d, h in profile],
                   SHADOW_STEEL, open_base=True)

    def standard(self, m, s, block):
        d = -EDGE+.45
        for arm in (-1, 1):
            profile = ((.16,.126,.114), (.16,.154,.114), (.16,.235,.092), (.16,.36,.079),
                       (.16,6.48,.071), (.23,7.15,.066),
                       (.49,7.74,.060), (.97,8.03,.049), (1.66,8.14,.037))
            # Rings follow the tangent instead of flattening as the arm turns
            # horizontal. The transverse axis stays in the deck plane.
            rings = []
            for i, (along, h, radius) in enumerate(profile):
                before, after = profile[max(i-1, 0)], profile[min(i+1, len(profile)-1)]
                ds, dy = after[0]-before[0], after[1]-before[1]
                scale = radius/math.hypot(ds, dy)
                ring = []
                for k in range(7):
                    angle = k*math.tau/7
                    tilt = math.sin(angle)*scale
                    ring.append(self.pt(s+arm*(along+dy*tilt), d+radius*math.cos(angle), h-ds*tilt))
                rings.append(ring)
            for lower, upper in zip(rings, rings[1:]):
                for k in range(7):
                    j = (k+1) % 7
                    m.quad(lower[k], lower[j], upper[j], upper[k], SHADOW_STEEL)
            x, y, z = self.pt(s+arm*1.35, d, 7.86)
            levels = [(x, y, z, .15, .13), (x, y+.045, z, .207, .185),
                      (x, y+.12, z, .17, .15), (x, y+.21, z, .068, .065)]
            m.rings(levels, (124, 136, 134), n=8)
            lens = [(x+.15*math.cos(k*math.tau/8), y, z+.13*math.sin(k*math.tau/8)) for k in range(8)]
            for k in range(8):
                m.tri((x, y-.008, z), lens[k], lens[(k+1) % 8], (202, 202, 184))
        for h in (3.35, 5.1, 6.68):
            section = [(d-.083, h), (d+.083, h), (d+.083, h+.075), (d-.083, h+.075)]
            self.solid(m, s-.275, s+.275, section, STEEL)
        x, y, z = self.pt(s, d, 2.50)
        m.rings([(x, y, z, .043, .043), (x, y+5.99, z, .036, .036)], STEEL, n=7)
        block(Point(self.xy(s, d)).buffer(.27, quad_segs=3))

    def pier(self, m, s, d):
        def ring(y, half_width, half_length):
            corners = (self.xy(s+along*half_length, d+side*half_width)
                       for along, side in ((-1,-1),(1,-1),(1,1),(-1,1)))
            return [(x, y, z) for x,z in corners]
        top = self.elevation(s)-.78
        # Extend the shaft's existing footprint below the modeled canal level.
        # The upper taper and bearing remain fixed relative to the deck.
        base = ring(WATER_LEVEL-.26, .77, .91)
        wet = ring(WATER_LEVEL, .77, .91)
        splash = ring(WATER_LEVEL+.08, .77, .91)
        shaft = ring(-.42, .77, .91)
        shoulder = ring(-.08, .80, .96)
        head = ring(top, .90, 1.06)
        bearing = [tuple(a + (b - a) * .82 for a, b in zip(p, q))
                   for p, q in zip(shoulder, head)]
        levels = (base, wet, splash, shaft, shoulder, bearing, head)
        colors = ((103, 112, 100), WET_CONCRETE, CONCRETE, CONCRETE, CONCRETE, (133, 140, 135))
        for lower, upper, color in zip(levels, levels[1:], colors):
            for i in range(4):
                j = (i+1) % 4
                m.quad(lower[i], lower[j], upper[j], upper[i], color)
        self.solid(m, s-1.10, s+1.10, [(d-.94,-.81),(d+.94,-.81),
                                     (d+.94,-.71),(d-.94,-.71)], CONCRETE)
        self.solid(m, s-.86, s+.86, [(d-.65,-.71),(d+.65,-.71),
                                    (d+.65,-.676),(d-.65,-.676)], (72, 79, 78))

    def nameplate(self, m):
        # The site photo identifies the sign, but does not show its footing.
        # Use the outside rail strip at the north approach, clear of the path.
        s, d = self.length-4.7, -EDGE+.26
        base = self.kerb(s)
        bottom = base+2.23
        iron, enamel, white = (52, 53, 51), (72, 77, 83), (230, 231, 216)
        x, y, z = self.pt(s, d, base)
        m.rings([(x, y, z, .049, .049), (x, y+.10, z, .042, .042),
                 (x, y+2.20, z, .042, .042), (x, y+2.232, z, .014, .014),
                 (x, y+2.68, z, .014, .014)], iron, n=8)

        def contour(x0, y0, x1, y1, corner):
            return ((x0+corner,y0), (x1-corner,y0), (x1,y0+corner), (x1,y1-corner),
                    (x1-corner,y1), (x0+corner,y1), (x0,y1-corner), (x0,y0+corner))

        outside = contour(-.45, 0., .45, .31, .009)
        inset = contour(-.428, .021, .428, .289, .036)
        panel = contour(-.415, .034, .415, .276, .035)
        def edge(station):
            grade = self.elevation(s)-self.elevation(station)
            return [(d+u, bottom+h+grade) for u,h in outside]

        self.ribbon(m, s-.027, s+.027, edge(s-.027), iron, end_section=edge(s+.027), close=True)
        for front in (-1, 1):
            station = s-front*.027
            grade = self.elevation(s)-self.elevation(station)

            def face(coords, color):
                m.quad(*(self.pt(station, d+front*u, bottom+h+grade) for u,h in coords), color)

            def row(left, right, y0, y1, color):
                face(((left,y0), (right,y0), (right,y1), (left,y1)), color)

            for outer, inner, color in ((outside,inset,iron), (inset,panel,white)):
                for i in range(8):
                    j = (i+1) % 8
                    face((outer[i],outer[j],inner[j],inner[i]), color)
            face((panel[0],panel[1],panel[2],panel[7]), enamel)
            face((panel[6],panel[3],panel[4],panel[5]), enamel)

            # One continuous face. Blank runs and glyphs share their edges,
            # so the printed letters need no offset decal or texture atlas.
            for text, left, right, height in (('МОСТ',-.386,-.238,.087),
                                              ('ВАЛААМСКИХ ЮНГ',-.208,.381,.136)):
                y0, y1 = .155-height/2, .155+height/2
                row(left, right, .069, y0, enamel)
                row(left, right, y1, .241, enamel)
                columns = sum(len(LETTERS[ch][0])+1 for ch in text)-1
                stride = (right-left)/columns
                for start, end, upper, lower, bit in ink_rectangles(text):
                    row(left+start*stride, left+end*stride, y1-lower*height/5, y1-upper*height/5,
                        white if bit=='1' else enamel)
            for left, right in ((-.415,-.386), (-.238,-.208), (.381,.415)):
                row(left, right, .069, .241, enamel)

        scroll = ((.016,.002), (.052,.065), (.092,.129), (.145,.14), (.22,.115),
                  (.30,.052), (.353,.017), (.377,.035), (.374,.068), (.340,.083))
        for side in (-1, 1):
            for end in (-1, 1):
                edge = bottom+(.31 if end>0 else 0.)
                curve = LineString([(d+side*u, edge+end*h) for u,h in scroll])
                section = list(curve.buffer(.010, cap_style='flat', join_style='mitre').exterior.coords)[:-1]
                self.solid(m, s-.012, s+.012, section, iron)
        self.solid(m, s-.014, s+.014, [(d-.020,bottom+.475), (d,bottom+.54),
                                        (d+.020,bottom+.475), (d+.009,bottom+.43),
                                        (d-.009,bottom+.43)], iron)

    def build(self, m, block):
        length = self.length
        cuts = sorted({0., 3., length-3., length, *(length*i/24 for i in range(1, 24))})
        self.deck(m, cuts)
        for a,b in zip(cuts, cuts[1:]):
            for side in (-1,1):
                self.fascia(m, a, b, side)
                self.barrier(m, a, b, side)
                rail, guard = side*(EDGE-.14), side*(KERB+.18)
                block(self.patch(a, b, rail-.18, rail+.18), self.elevation((a+b)/2)+1.17, step=False)
                # At the tapered ends the taller collision strips would stop a
                # jump above the visible rail. Keep the XZ band and sample its top.
                divisions = math.ceil((b-a)/.40) if a == 0. or b == length else 1
                for i in range(divisions):
                    start = a+(b-a)*i/divisions
                    end = a+(b-a)*(i+1)/divisions
                    s = (start+end)/2
                    top = self.elevation(s)+self.barrier_height(s)
                    block(self.patch(start, end, guard-.15, guard+.15), top, step=False)
        # Sample each rendered linear face directly. End ramps combine the
        # road grade and lowered kerb, so they need shorter floor strips.
        for start,end in zip(cuts,cuts[1:]):
            count=math.ceil((end-start)/(.22 if start<3. or end>length-3. else .70))
            for i in range(count):
                a=start+(end-start)*i/count
                b=start+(end-start)*(i+1)/count
                fraction=(i+.5)/count
                road=self.elevation(start)*(1-fraction)+self.elevation(end)*fraction
                foot=road+self.kerb((a+b)*.5)
                block(self.patch(a,b,-EDGE,EDGE),road)
                for side in (-1,1):
                    block(self.patch(a,b,side*KERB,side*EDGE),foot)
        for side in (-1, 1):
            for i in range(41):
                self.blade(m, .15+(length-.3)*i/40, side)
            guard, edge = side*(KERB+.18), side*EDGE
            for i in range(53):
                s = .20+(length-.4)*i/52
                self.barrier_post(m, s, side)
                if i % 4 == 1:
                    x, y, z = self.pt(s, guard-side*.115, .456)
                    m.box(x, y, z, .044, .041, .063, (195, 69, 50))
                if i % 3 == 2:
                    for along in (-.105, -.0525, 0., .0525, .105):
                        points = []
                        for ds, d in ((-.009, -.025), (.009, -.025), (.009, -.005), (-.009, -.005)):
                            station = s + along + ds
                            cut = bisect_right(cuts, station) - 1
                            start, end = cuts[cut:cut + 2]
                            t = (station - start) / (end - start)
                            y0 = self.elevation(start) + self.barrier_height(start)
                            y1 = self.elevation(end) + self.barrier_height(end)
                            x, z = self.xy(station, guard + side * d)
                            points.append((x, y0 + t * (y1 - y0) + .001, z))
                        m.quad(*points, (73, 80, 81))
            bracket = [(edge-side*d,h) for d,h in ((.15,-.218), (.158,-.303), (.98,-.596))]
            for i in range(26):
                s = (i+.5)*length/26
                start = [self.pt(s-.047, d, h) for d,h in bracket]
                end = [self.pt(s+.047, d, h) for d,h in bracket]
                color = (101, 116, 120)
                m.tri(*reversed(start), color)
                m.tri(*end, color)
                m.quad(start[1], end[1], end[2], start[2], color)
        # Grade the exposed northern concrete toward the tone of the nearby pier waterline.
        wet_scale = sum(WET_CONCRETE) / sum(CONCRETE)
        def north_abutment_light(_x, y, _z):
            return wet_scale if y <= WATER_LEVEL else 1.

        for s in (5.73, length-6.75):
            start, end = s-.57, s+.42
            base = WATER_LEVEL - .26 - max(self.elevation(start),self.elevation(end))
            abutment = [(-EDGE+.58,base), (EDGE-.58,base), (EDGE-.58,-.24), (-EDGE+.58,-.24)]
            light_scale = north_abutment_light if s > length*.5 else None
            self.solid(m, start, end, abutment, (148, 152, 146), light_scale=light_scale)
        for s in (length/3, 2*length/3):
            for d in (-6.9, 0., 6.9):
                self.pier(m, s, d)
            self.standard(m, s, block)
        self.nameplate(m)
