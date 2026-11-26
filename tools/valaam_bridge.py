"""Street-level geometry of the Valaam Naval Cadets bridge on Katernikov.

Mostotrest's bridge 415 inventory and photo set show the green tubular rails,
two twin-arm standards, three box-girder spans and three shafts per pier.
The mapped abutments control length. The inventory gives the overall width.
"""
import math

from shapely.geometry import LineString, Point, Polygon


DECK_ID = '645957389'
ROAD_ID = '154804583'
WAYS = {ROAD_ID, '242538966', '242538967'}
WIDTH = 21.63
ROAD_WIDTH = 12.40
EDGE = WIDTH / 2
KERB = ROAD_WIDTH / 2
ASPHALT = (82, 86, 89)
FOOT_ASPHALT = (136, 132, 128)
GREEN = (96, 148, 117)
STEEL = (158, 169, 170)
SHADOW_STEEL = (114, 126, 130)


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

    def elevation(self, s):
        run = max(0., min(s, self.length-s))
        crest = max(0., run-(self.length/2.-10.))
        return .024*(run - crest*crest/20.)

    def kerb(self, s):
        return .13 * min(1., max(0., min(s, self.length-s)/3.))

    def pt(self, s, d, height):
        x,z = self.xy(s,d)
        return x, self.elevation(s)+height, z

    def ribbon(self, m, a, b, section, color, *, close=False, material=0, uv=None):
        # Each section is a polyline (transverse offset, height above roadway).
        start = [self.pt(a,d,h) for d,h in section]
        end = [self.pt(b,d,h) for d,h in section]
        for j in range(len(section) if close else len(section)-1):
            k = (j+1) % len(section)
            m.quad(start[j],end[j],end[k],start[k],color,material,uv)

    def blade(self, m, s, side):
        # Curved steel plate leans out over the fascia at its foot. Two side
        # faces give the flat fin and a narrow bright edge from the sidewalk.
        edge = side*(EDGE-.14)
        profile = [(0.,.13),(-.28,.13),(-.23,.46),(-.17,.79),
                   (.015,1.13),(.09,1.13),(-.025,.73)]
        pts = [(edge+side*d,h) for d,h in profile]
        for station in (s-.025,s+.025):
            for k in range(1,len(pts)-1):
                m.tri(self.pt(station,*pts[0]),self.pt(station,*pts[k]),
                      self.pt(station,*pts[k+1]),GREEN)
        self.ribbon(m,s-.025,s+.025,pts,GREEN,close=True)

    def standard(self,m,s,block):
        # In the street photos both standards stand on the western footway.
        d = -EDGE+.45
        def pipe(stations, radius, color):
            levels = [(*self.pt(s+along,d+offset,h), radius, radius) for along,offset,h in stations]
            m.rings(levels,color,n=7)
        for sign in (-1,1):
            pipe([(sign*.20,0,.13),(sign*.20,0,6.6),(sign*.27,0,7.3),
                  (sign*.48,0,7.8),(sign*.86,0,8.02),(sign*1.65,0,8.13)],.055,SHADOW_STEEL)
            x,y,z=self.pt(s+sign*1.35,d,7.82)
            m.rings([(x,y,z,.14,.13),(x,y+.13,z,.21,.18),(x,y+.22,z,.10,.10)],(127,137,137),n=8)
            self.ribbon(m,s-.34,s+.34,[(d-.07,3.7+sign*.92),(d+.07,3.7+sign*.92),
                                       (d+.07,3.80+sign*.92),(d-.07,3.80+sign*.92)],STEEL,close=True)
        pipe([(0,0,2.5),(0,0,8.44)],.042,STEEL)
        block(Point(self.xy(s,d)).buffer(.27,quad_segs=3))

    def build(self,m,block):
        length=self.length
        # The two roadway lanes and asphalt footways meet the existing
        # approaches at their exact floor elevation on both ends.
        cuts=sorted({0.,3.,length-3.,length,*[length*i/24 for i in range(1,24)]})
        for a,b in zip(cuts,cuts[1:]):
            self.ribbon(m,a,b,[(-KERB,0),(KERB,0)],ASPHALT,material=38,uv=[(3.,0.)]*4)
            # One continuous 136 mm centreline. Only its lateral boundaries
            # fade; mesh subdivisions along the crest are not paint end caps.
            half=.068*1.4
            self.ribbon(m,a,b,[(-half,.009),(half,.009)],(220,218,204),material=37,
                        uv=[(-1.4,0.),(-1.4,0.),(1.4,0.),(1.4,0.)])
            for side in (-1,1):
                curb,edge=side*KERB,side*EDGE
                h0,h1=self.kerb(a),self.kerb(b)
                def surface(d0,d1,y0,y1,y2,y3,color,mat=0):
                    m.quad(self.pt(a,d0,y0),self.pt(b,d0,y1),self.pt(b,d1,y2),self.pt(a,d1,y3),
                           color,mat,[(3.,0.)]*4 if mat==38 else None)
                surface(curb,curb,0,0,h1,h0,(157,161,159))
                surface(curb,curb+side*.18,h0,h1,h1,h0,(179,180,173))
                surface(curb+side*.18,edge,h0,h1,h1,h0,FOOT_ASPHALT,38)
                # Outer fascia and the inclined web of the box girder.
                self.ribbon(m,a,b,[(edge,-.03),(edge,-.29),(edge-side*.65,-.39),
                                    (edge-side*1.0,-.68),(side*.25,-.68)],(147,153,153))
                rail=side*(EDGE-.14)
                for h,r in ((.27,.026),(.40,.028),(.60,.031),(.81,.034),(1.11,.063)):
                    d=rail + side*(h-1.11)*.23
                    section=[(d+r*math.cos(k*math.tau/6),h+r*math.sin(k*math.tau/6)) for k in range(6)]
                    self.ribbon(m,a,b,section,GREEN,close=True)
                guard=side*(KERB+.18)
                for bottom,top in ((.27,.49),(.91,1.01)):
                    ridge=[(guard+side*v,h) for v,h in ((-.08,bottom),(-.13,bottom+.045),
                           (-.07,(bottom+top)*.5),(-.13,top-.025),(-.07,top),(.035,top),(.035,bottom))]
                    self.ribbon(m,a,b,ridge,STEEL,close=True)
                for pos,half,top in ((rail,.18,1.17),(guard,.15,1.01)):
                    block(self.patch(a,b,pos-half,pos+half),self.elevation((a+b)/2)+top,step=False)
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
        for side in (-1,1):
            for i in range(41):
                self.blade(m,.15+(length-.3)*i/40,side)
            guard=side*(KERB+.18)
            for i in range(53):
                s=.20+(length-.4)*i/52
                post=[(guard+side*d,h) for d,h in ((-.06,.10),(.13,.10),(.045,.56),(.045,.99),(-.055,.99))]
                self.ribbon(m,s-.065,s+.065,post,SHADOW_STEEL,close=True)
                # Close the large visible face of each folded barrier post.
                for j in range(1,len(post)-1):
                    m.tri(self.pt(s+.065,*post[0]),self.pt(s+.065,*post[j]),self.pt(s+.065,*post[j+1]),STEEL)
                if i%4==1:
                    self.ribbon(m,s-.055,s+.055,[(guard-side*.136,.395),(guard-side*.136,.446)],(211,73,53))
        for s in (length/3,2*length/3):
            for d in (-6.9,0.,6.9):
                x,y,z=self.pt(s,d,0)
                m.box(x,-.42,z,1.70,y-.23,2.1,(154,157,151))
                m.box(x,y-.70,z,1.89,.17,2.28,(114,119,117))
            self.standard(m,s,block)
        # Two dark, narrow expansion seals visible across the asphalt.
        for s in (1.6,length-1.6):
            self.ribbon(m,s-.026,s+.026,[(-KERB,.012),(KERB,.012)],(66,69,67))
