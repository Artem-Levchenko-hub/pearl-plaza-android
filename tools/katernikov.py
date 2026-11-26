"""Low-rise Duderhof Club exteriors along Katernikov Street.

Footprints and storeys are from OSM. The stepped western wings at number 8,
recessed loggias, stone colours and glazing are reconstructed from street and
architect photographs. Dimensions of facade modules and setbacks are estimates.
"""
import math
import random

from shapely.geometry import Point, box
from shapely.geometry.polygon import orient
from shapely.ops import unary_union

import urban_trees
import street_materials
import katernikov_odd
import southeast_landmark

STONE = (226, 207, 174)
PALE = (237, 224, 197)
PLINTH = (69, 72, 71)
GRAPHITE = (93, 91, 88)
METAL = (147, 151, 148)
UNDER = (103, 104, 96)
SHOPS = {'307080836', '307080841'}
HOUSES = {
    '176817690','176817699','176817700','176817703','307080832','307080833',
    '307080835','307080836','307080838','307080839','307080840','307080841',
    '307080842','529543532'
}


def polygons(shape):
    if shape.is_empty:
        return
    if shape.geom_type == 'Polygon':
        yield orient(shape,sign=1)
    else:
        for child in getattr(shape,'geoms',()):
            yield from polygons(child)


class Wall:
    """Face coordinates measure metres along the wall and out from it."""
    def __init__(self,m,a,b):
        self.m,self.a=m,a
        self.length=math.dist(a,b)
        self.dx=(b[0]-a[0])/self.length
        self.dz=(b[1]-a[1])/self.length

    def pt(self,s,y,d):
        x,z=self.a
        return x+self.dx*s+self.dz*d,y,z+self.dz*s-self.dx*d

    def face(self,s,t,lo,hi,d,color,mat=0,uv=None):
        if t-s<.003 or hi-lo<.003:
            return
        self.m.quad(self.pt(s,lo,d),self.pt(t,lo,d),self.pt(t,hi,d),self.pt(s,hi,d),
                    color,mat,uv or ((s,lo),(t,lo),(t,hi),(s,hi)))

    def shelf(self,s,t,y,back,front,color):
        self.m.quad(self.pt(s,y,back),self.pt(t,y,back),self.pt(t,y,front),self.pt(s,y,front),color)

    def jamb(self,s,lo,hi,back,front,color):
        self.m.quad(self.pt(s,lo,front),self.pt(s,lo,back),self.pt(s,hi,back),self.pt(s,hi,front),color)

    def window(self,s,t,lo,hi,depth,variant,shop=False):
        # Explicit reveal thickness and a separate sill give oblique views parallax.
        self.jamb(s,lo,hi,-depth,0,(158,154,143))
        self.jamb(t,lo,hi,-depth,0,(170,166,154))
        self.shelf(s,t,hi,-depth,0,UNDER)
        self.shelf(s,t,lo,-depth,.065,(175,175,165))
        # UV.x stores a photographed pane variant plus position within its frame.
        u=8+variant%3 if shop else variant%8
        self.face(s,t,lo,hi,-depth,(255,255,255),39,
                  [(u+.998,.002),(u+.002,.002),(u+.002,.998),(u+.998,.998)])

    def loggia(self,s,t,lo,hi,variant):
        # The painted fascia, glass return and balustrade are all visible in
        # Florstein's street photograph, particularly along the upper corners.
        depth=.71
        # Sample the actual dark interior behind its separate projecting
        # handrail. The crop ends above the balustrade in the street photo.
        left=(1536+256*(variant%2)+6)/2048
        right=left+244/2048
        self.face(s,t,lo+.08,hi-.07,-.075,(210,217,214),29,
                  [(right,.145),(left,.145),(left,.023),(right,.023)])
        self.jamb(s,lo+.08,hi-.07,-.075,0,UNDER)
        self.jamb(t,lo+.08,hi-.07,-.075,0,UNDER)
        self.shelf(s-.06,t+.06,lo+.06,-.09,depth,(151,151,140))
        self.shelf(s-.06,t+.06,lo-.13,-.09,depth,UNDER)
        self.face(s-.06,t+.06,lo-.13,lo+.08,depth,GRAPHITE)
        for end in (s,t):
            self.jamb(end,lo+.09,lo+.95,.01,depth,(142,151,148))
            self.jamb(end,lo-.13,lo+.08,0,depth,GRAPHITE)
        for y,thick in ((.33,.032),(.57,.035),(.90,.065)):
            self.face(s,t,lo+y,lo+y+thick,depth-.03,METAL)
        for mid in (s,s+(t-s)*.55,t-.04):
            self.face(mid,mid+.045,lo+.08,lo+.96,depth,(124,135,136))


def edges(m,p):
    for ring in (p.exterior,*p.interiors):
        for a,b in zip(ring.coords,list(ring.coords)[1:]):
            if math.dist(a,b)>.02:
                yield Wall(m,a,b)


def coping(m,p,y):
    # Low zinc coping with a small outward drip and an interior upstand.
    for ledge in polygons(p.buffer(.085,join_style='mitre')):
        m.walls(ledge,y+.25,y+.34,METAL)
        for lip in polygons(ledge.difference(p.buffer(-.18,join_style='mitre'))):
            m.slab(lip,y+.34,(176,178,168))
    m.walls(p,y,y+.25,(166,160,146))
    for inside in polygons(p.buffer(-.18,join_style='mitre')):
        m.walls(inside,y,y+.32,UNDER)


def walls(m,p,base,h,floors,key,shop=False,penthouse=False):
    pitch=(h-base)/floors
    for index,wall in enumerate(edges(m,p)):
        length=wall.length
        if length<2.15:
            wall.face(0,length,base,h,0,STONE,16)
            continue
        bays=max(1,round(length/(3.65 if shop else 3.85)))
        width=length/bays
        for b in range(bays):
            s,t=b*width,(b+1)*width
            # Vertical, graphite-coloured loggia stacks divide the long stone walls.
            balcony=not shop and not penthouse and bays>=3 and (b+index)%5==1
            corner=(b==0 or b==bays-1) and bays>=4
            panel=GRAPHITE if balcony else (PALE if corner and penthouse else STONE)
            if shop:panel=(147,147,142)
            margin=min(.15,width*.06) if (shop or balcony) else width*(.18 if penthouse else .23)
            if corner and not shop:margin=min(margin,.40)
            for f in range(floors):
                low=base+pitch*f
                inset=.17 if shop else (.40 if balcony else .16)
                horizontal_slot=f==floors-1 and b%4==2 and not (shop or balcony or penthouse)
                sill=low+(.21 if shop else .30 if balcony or penthouse else 1.23 if horizontal_slot else .80)
                lintel=low+pitch-(.63 if shop else .27 if balcony else .92 if horizontal_slot else .48)
                a,c=s+margin,t-margin
                surface=PLINTH if base<.10 and f==0 and not shop else panel
                wall.face(s,t,low,sill,0,surface,16)
                wall.face(s,t,lintel,low+pitch,0,surface,16)
                wall.face(s,a,sill,lintel,0,surface,16)
                wall.face(c,t,sill,lintel,0,surface,16)
                variant=int(key)+index+b+f*3
                if balcony:
                    wall.loggia(a,c,sill,lintel,variant)
                elif not (shop or horizontal_slot or penthouse) and c-a>2.06 and (index+b)%4!=0:
                    middle=(a+c)/2
                    wall.window(a,middle-.18,sill,lintel,inset,variant)
                    wall.face(middle-.18,middle+.18,sill,lintel,0,surface,16)
                    wall.window(middle+.18,c,sill,lintel,inset,variant+1)
                else:
                    wall.window(a,c,sill,lintel,inset,variant,shop)
                if shop:
                    wall.face(a,c,lintel-.07,lintel,-.10,(78,83,84))


def address_sign(m,p,x,z,y,w,h,row):
    reference=Point(x,z)
    nearest=None
    for wall in edges(m,p):
        if wall.length<w+.20:continue
        station=max(w/2,min(wall.length-w/2,(x-wall.a[0])*wall.dx+(z-wall.a[1])*wall.dz))
        xx,_,zz=wall.pt(station,0,0)
        d=reference.distance(Point(xx,zz))
        if nearest is None or d<nearest[0]:nearest=(d,wall,station)
    if nearest is None:return
    _,wall,s=nearest
    u0,u1=1026/2048,1534/2048
    top,bottom=(514+row*96)/1024,(606+row*96)/1024
    wall.face(s-w/2-.045,s+w/2+.045,y-.045,y+h+.045,.14,GRAPHITE)
    wall.face(s-w/2,s+w/2,y,y+h,.16,(232,232,228),29,
              [(u1,bottom),(u0,bottom),(u0,top),(u1,top)])
    wall.shelf(s-w/2,s+w/2,y+h+.045,-.01,.16,METAL)


def terrace(m,p,top,y):
    deck=p.difference(top)
    for part in polygons(deck):
        m.slab(part,y,(170,165,151))
    # Open sight-lines between separate uprights and two thin horizontal rails.
    for wall in edges(m,p):
        if wall.length<1.0:
            continue
        if top.distance(Point(wall.pt(wall.length*.5,0,0)[::2]))<.72:
            continue
        for rail_y,width in ((.48,.034),(.92,.05)):
            wall.face(0,wall.length,y+rail_y,y+rail_y+width,-.17,METAL)
            wall.shelf(0,wall.length,y+rail_y+width,-.17,-.21,METAL)
        count=max(1,math.ceil(wall.length/1.70))
        for i in range(count):
            s=(i+.04)*wall.length/count
            wall.face(s,min(s+.046,wall.length),y+.05,y+.95,-.17,GRAPHITE)


def build_facade(m,p,key,t,base,eave):
    if key in southeast_landmark.HOUSES and base<=.2:
        return southeast_landmark.build_facade(m,p,base,eave,edges,polygons)
    if key==katernikov_odd.KEY:
        return katernikov_odd.build_facade(m,p,key,t,base,eave)
    if key not in HOUSES or base>.2 or p.area<38:
        return False
    p=orient(p,sign=1)
    floors=max(2,int(t['building:levels']))
    pitch=(eave-base)/floors
    main=p
    if key in SHOPS:
        # From the street the glazed, single-storey retail wings frame the garden.
        # Apartments rise behind and to either side of this line of shopfronts.
        cutoff=box(639,-500,850,63) if key=='307080836' else box(638,119,850,600)
        upper=p.intersection(cutoff)
        if upper.geom_type=='Polygon' and upper.area>50:
            walls(m,p,base,base+pitch,1,key,shop=True)
            if key=='307080836':
                address_sign(m,p,644,69,base+pitch-.48,4.72,.64,0)
                address_sign(m,p,657,67,base+pitch-.47,3.66,.57,1)
            else:
                address_sign(m,p,627,120,2.02,.91,.29,2)
            m.slab(p,base+pitch,(143,144,136))
            coping(m,p,base+pitch)
            main=orient(upper,sign=1)
            base+=pitch
            floors-=1
    # The final inhabited floor is set back, with a terrace and a second roof edge.
    roofbase=eave-pitch
    walls(m,main,base,roofbase,floors-1,key)
    if key=='529543532':
        address_sign(m,main,686,90,2.06,.90,.27,3)
    inset=1.42 if floors<=3 else 1.74
    upper=main.buffer(-inset,join_style='mitre')
    if upper.is_empty or upper.area<14:
        upper=main
    terrace(m,main,upper,roofbase)
    for ph in polygons(upper):
        walls(m,ph,roofbase,eave,1,key,penthouse=True)
        m.slab(ph,eave,(142,144,137))
        coping(m,ph,eave)
        plant=ph.buffer(-1.35)
        if plant.area>58:
            pos=plant.representative_point()
            for i in range(3 if floors>=4 else 2):
                x,z=pos.x+i*.68,pos.y
                if not plant.covers(Point(x,z)):continue
                h=.88+(i%2)*.28
                m.rings([(x,eave,z,.125,.125),(x,eave+h,z,.125,.125)],METAL,n=8)
                m.box(x,eave+h,z,.34,.06,.34,UNDER)
    return True


def garden(m,features,block,grass_mesh):
    """Plant the garden between the retail wings, leaving the surveyed paths clear."""
    areas,roads,points=features
    court=box(622.7,73.0,698,106.0)
    walks=[line.buffer(width*.5+.22) for t,line,width,_ in roads if line.intersects(court)]
    walks.extend(p for t,p,_ in areas if t.get('highway')=='footway' and p.intersects(court))
    safe=court.difference(unary_union(walks)).buffer(-.5)
    verge=box(611.2,52.,622.7,129.)
    gardens=unary_union([p for t,p,_ in areas if t.get('landuse')=='grass' and p.intersects(verge)]).intersection(verge)
    meadow=court.union(gardens)
    vicinity=meadow.buffer(4)
    streets=unary_union([line.buffer(width*.5) for _,line,width,_ in roads if line.intersects(vicinity)])
    plantations=unary_union([p for t,p,_ in areas if t.get('building') and p.intersects(meadow)])
    street_materials.grass_geometry(grass_mesh,meadow,streets.union(unary_union(walks)),plantations,meadow,
                                    samples=2950,seed=176817699,cut_height=.51)
    rng=random.Random(529543532)
    for x,z,h in [(633,80,4.3),(632,99,4.2),(651,79,3.7),(650,100,3.5),(684,80,5.1),(682,99,4.8)]:
        if not safe.covers(Point(x,z)):
            continue
        urban_trees.place(m,x,z,h,rng.random()*math.tau,20)
        block(Point(x,z).buffer(.085,quad_segs=3))
    for part in polygons(safe):
        x0,z0,x1,z1=part.bounds
        centres=[]
        for _ in range(45):
            x,z=rng.uniform(x0,x1),rng.uniform(z0,z1)
            if len(centres)>=min(8,round(part.area/24)) or not part.covers(Point(x,z)):continue
            if any(math.hypot(x-a,z-b)<1.8 for a,b in centres):continue
            centres.append((x,z))
            tall=rng.random()<.25
            width=rng.uniform(.48,.70) if tall else rng.uniform(.82,1.45)
            height=rng.uniform(1.25,1.80) if tall else width*rng.uniform(.64,.94)
            angle=rng.random()*math.pi
            for face in range(3):
                a=angle+face*math.pi/3
                dx,dz=width*math.cos(a),width*math.sin(a)
                m.quad((x-dx,.015,z-dz),(x+dx,.015,z+dz),(x+dx,height,z+dz),(x-dx,height,z-dz),
                       (214,232,201) if tall else (237,240,208),10,
                       ((.502,.997),(.998,.997),(.998,.003),(.502,.003)))
    # The topographical extract maps the spokes and the circular walk. The
    # street panorama additionally shows maintained grass between those lines.
    return [*areas,({'landuse':'grass','source':'street panorama'},court,'529543532')],roads,points
