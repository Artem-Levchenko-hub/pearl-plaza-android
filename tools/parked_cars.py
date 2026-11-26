"""CC0 Toolbench cars with original trim, wheel, mirror and plate geometry.

The additions use metre dimensions and plain vertex colours: no extra texture,
brand graphic, plate photograph, or external source is needed at runtime.
"""
from functools import lru_cache
from pathlib import Path
import math
from shapely.geometry import Polygon
from shapely import affinity
import vehicle_shell


SOURCES=Path(__file__).with_name('vehicles')
MODELS=('sedan','hatchback','suv','sports_car')
PAINTS=((156,65,51),(210,213,208),(56,78,100),(69,80,76),(157,164,163),(44,82,116),(53,53,56))
# L, W, wheel radius, front/rear axle z, body top, cabin rear/base/roof profile.
SPECS={
    'sedan':(4.6,1.8,.33,(1.4,-1.35),.98,(-1.25,-.85,.55,1.0,1.45)),
    'hatchback':(3.9,1.75,.32,(1.25,-1.2),.95,(-1.95,-1.75,.35,.85,1.48)),
    'suv':(4.75,1.95,.38,(1.45,-1.45),1.18,(-2.37,-2.2,.50,.98,1.82)),
    'sports_car':(4.5,1.92,.33,(1.4,-1.35),.82,(-1.2,-.85,.25,.75,1.2)),
}
DETAIL_COLORS={
    'Seam':(36,40,42),'Rubber':(27,31,34),'Rim':(165,171,174),
    'RimEdge':(194,198,197),'Brake':(57,60,62),'Plate':(220,222,215),
    'PlateInk':(31,36,39),'PlateBlue':(55,83,111),'Mirror':(111,134,149),
}


class _Parts:
    """Small local-space surface builder, sharing the OBJ triangle contract."""
    def __init__(self):self.faces=[]

    def tri(self,a,b,c,material):
        u=tuple(q-p for p,q in zip(a,b));v=tuple(q-p for p,q in zip(a,c))
        n=(u[1]*v[2]-u[2]*v[1],u[2]*v[0]-u[0]*v[2],u[0]*v[1]-u[1]*v[0])
        length=math.sqrt(sum(k*k for k in n))
        if length>1e-10:self.faces.append(([a,b,c],tuple(k/length for k in n),material))

    def quad(self,a,b,c,d,material):
        self.tri(a,b,c,material);self.tri(a,c,d,material)

    def box(self,x,y,z,w,h,d,material):
        a,b=x-w/2,x+w/2;c,e=y-h/2,y+h/2;f,g=z-d/2,z+d/2
        for face in (
            ((a,c,g),(b,c,g),(b,e,g),(a,e,g)),((b,c,f),(a,c,f),(a,e,f),(b,e,f)),
            ((b,c,g),(b,c,f),(b,e,f),(b,e,g)),((a,c,f),(a,c,g),(a,e,g),(a,e,f)),
            ((a,e,g),(b,e,g),(b,e,f),(a,e,f)),((a,c,f),(b,c,f),(b,c,g),(a,c,g))):
            self.quad(*face,material)

    def side(self,side,x,points,material):
        points=[(side*x,y,z) for y,z in points]
        a,b,c=points[:3]
        normal=(b[1]-a[1])*(c[2]-a[2])-(b[2]-a[2])*(c[1]-a[1])
        if normal*side<0:points.reverse()
        self.quad(*points,material)

    def line(self,side,x,a,b,width,material='Seam'):
        dy,dz=b[0]-a[0],b[1]-a[1];length=math.hypot(dy,dz)
        if length<1e-8:return
        oy,oz=-dz/length*width/2,dy/length*width/2
        self.side(side,x,((a[0]+oy,a[1]+oz),(b[0]+oy,b[1]+oz),
                          (b[0]-oy,b[1]-oz),(a[0]-oy,a[1]-oz)),material)

    def disc(self,side,x,y,z,radius,material,sides=16):
        centre=(side*x,y,z)
        for i in range(sides):
            a,b=math.tau*i/sides,math.tau*(i+1)/sides
            points=[centre,(side*x,y+radius*math.sin(a),z+radius*math.cos(a)),
                    (side*x,y+radius*math.sin(b),z+radius*math.cos(b))]
            if side>0:points.reverse()
            self.tri(*points,material)


def _details(name):
    p=_Parts();length,width,radius,axles,top,cabin=SPECS[name]
    rear,rear_roof,front_roof,front,roof=cabin;base=top-.01;cw=width*.88
    for side in (-1,1):
        # Thin rubber seals follow the actual four-sided cabin, including the
        # sloping A/C pillars. A dark B pillar separates real side windows.
        window=((base,rear),(base,front),(roof,front_roof),(roof,rear_roof))
        for a,b in zip(window,window[1:]+window[:1]):p.line(side,cw/2+.005,a,b,.018,'Rubber')
        middle=(front_roof+rear_roof)*.5
        p.line(side,cw/2+.012,(base,middle),(roof,middle),.073,'Rubber')
        p.line(side,width/2+.003,(top-.025,rear),(top-.025,front),.012,'Seam')
        # Front/rear door cuts end above the wheel opening rather than running
        # through a tyre. Coupes receive one long door and one handle per side.
        ends=[front,rear] if name!='sports_car' else [front,rear+.13]
        for end in ends:
            p.line(side,width/2+.004,(top-.045,end),(.57*top,end),.009)
        if name!='sports_car':p.line(side,width/2+.004,(top-.03,middle),(.45,middle),.009)
        p.line(side,width/2+.004,(.45,rear+.22),(.45,front-.10),.009)
        handles=[middle+.19] if name=='sports_car' else [middle+.20,rear+.32]
        for handle in handles:
            p.box(side*(width/2+.013),top-.13,handle,.020,.033,.16,'Seam')
            p.box(side*(width/2+.025),top-.124,handle,.022,.019,.131,'Rim')
        # The original kit's tiny mirrors barely clear its body. These have a
        # narrow stalk, painted cap and a rear-facing glass insert.
        mirror_z=front-.13;mirror_y=base+.15
        p.box(side*(cw/2+.073),mirror_y-.018,mirror_z,.16,.032,.043,'Rubber')
        p.box(side*(width/2+.10),mirror_y,mirror_z,.18,.105,.15,'Paint')
        mirror=[(side*(width/2+.02),mirror_y-.038,mirror_z-.076),
                (side*(width/2+.18),mirror_y-.038,mirror_z-.076),
                (side*(width/2+.18),mirror_y+.036,mirror_z-.076),
                (side*(width/2+.02),mirror_y+.036,mirror_z-.076)]
        if side>0:mirror.reverse()
        p.quad(*mirror,'Mirror')
        for axle in axles:
            x=width/2+.042
            # A recessed brake disc, bevelled rim lip and five swept spokes
            # replace the kit's featureless solid hub cylinder.
            p.disc(side,x,radius,axle,radius*.60,'Brake')
            for i in range(16):
                a,b=math.tau*i/16,math.tau*(i+1)/16
                point=lambda r,t:(radius+r*math.sin(t),axle+r*math.cos(t))
                p.side(side,x+.002,(point(radius*.62,a),point(radius*.62,b),
                                   point(radius*.51,b),point(radius*.51,a)),'RimEdge')
            for i in range(5):
                a=math.tau*i/5+.22
                point=lambda r,t:(radius+r*math.sin(t),axle+r*math.cos(t))
                p.side(side,x+.004,(point(radius*.15,a-.23),point(radius*.54,a+.08),
                                   point(radius*.54,a+.28),point(radius*.15,a+.23)),'Rim')
            p.disc(side,x+.006,radius,axle,radius*.15,'RimEdge',10)
            # A narrow dark arch lip gives the painted panel a visible opening.
            for i in range(9):
                a,b=math.pi*i/9,math.pi*(i+1)/9
                point=lambda r,t:(radius+r*math.sin(t),axle+r*math.cos(t))
                p.side(side,width/2+.005,(point(radius+.032,a),point(radius+.032,b),
                                         point(radius+.015,b),point(radius+.015,a)),'Rubber')
    # Empty plate frames are real surfaces; fictional glyphs are added per car.
    for sign in (-1,1):
        y=top-.25 if sign<0 else radius*.95+.13;z=sign*(length/2+.087)
        p.box(0,y,z,.55,.128,.016,'Rubber')
        p.box(0,y,z+sign*.009,.51,.101,.005,'Plate')
    # Model-specific front grille divisions and separate light lenses.
    grille_y=radius*.95+.13
    for row in (-1,0,1):
        p.box(0,grille_y+row*.025,length/2+.083,width*.37,.009,.012,'Rim')
    front_y={'sedan':.74,'hatchback':.72,'suv':.92,'sports_car':.54}[name]
    rear_y=top-(.10 if name in ('hatchback','suv') else .14)
    for side in (-1,1):
        p.box(side*(width/2-.22),front_y,length/2+.022,.25,.033,.009,'Headlight')
        p.box(side*(width/2-.20),rear_y,-length/2-.022,.23,.014,.009,'Seam')
    if name in ('hatchback','suv'):
        # A rear window wiper follows the steep hatch glass.
        y=base+.14;z=rear+(rear_roof-rear)*(.14/(roof-base))-.008
        p.box(-.13,y,z,.35,.018,.017,'Rubber')
    if name=='suv':
        for side in (-1,1):p.box(side*.60,roof+.025,-.80,.035,.040,2.15,'Rubber')
    return p.faces


_GLYPHS={
    '0':('111','101','101','101','111'),'1':('010','110','010','010','111'),
    '2':('111','001','111','100','111'),'3':('111','001','111','001','111'),
    '4':('101','101','111','001','001'),'5':('111','100','111','001','111'),
    '6':('111','100','111','101','111'),'7':('111','001','010','010','010'),
    '8':('111','101','111','101','111'),'9':('111','101','111','001','111'),
    'P':('110','101','110','100','100'),'W':('101','101','101','111','101'),
}


def _plate_marks(name,number):
    p=_Parts();length,_,radius,_,top,_=SPECS[name]
    code='PW'+str(100+number%900)
    for sign in (-1,1):
        y=top-.25 if sign<0 else radius*.95+.13;z=sign*(length/2+.0992)
        def rect(x0,y0,x1,y1,color):
            points=[(x0,y0,z),(x1,y0,z),(x1,y1,z),(x0,y1,z)]
            if sign<0:points.reverse()
            p.quad(*points,color)
        rect(-.246,y-.042,-.214,y+.042,'PlateBlue')
        for character,glyph in enumerate(code):
            for row,bits in enumerate(_GLYPHS[glyph]):
                for column,bit in enumerate(bits):
                    if bit=='1':
                        xx=-.185+character*.074+column*.017
                        yy=y+.032-row*.013
                        rect(xx,yy-.011,xx+.014,yy,'PlateInk')
        for xx in (-.227,.229):rect(xx-.003,y-.003,xx+.003,y+.003,'Brake')
    return vehicle_shell.shape(p.faces,SPECS[name])


@lru_cache(maxsize=8)
def read_model(name,detailed=True):
    positions=[];normals=[];triangles=[];colors={}
    for line in (SOURCES/(name+'.mtl')).read_text().splitlines():
        v=line.split()
        if v and v[0]=='newmtl':material=v[1]
        if v and v[0]=='Kd':
            colors[material]=tuple(round(255*float(k)**(1/2.2)) for k in v[1:])
    for line in (SOURCES/(name+'.obj')).read_text().splitlines():
        v=line.split()
        if not v:continue
        if v[0]=='v':positions.append(tuple(map(float,v[1:4])))
        if v[0]=='vn':normals.append(tuple(map(float,v[1:4])))
        if v[0]=='usemtl':material=v[1]
        if v[0]=='f':
            face=[p.split('/') for p in v[1:]]
            assert len(face)==3
            triangles.append(([positions[int(p[0])-1] for p in face],normals[int(face[0][-1])-1],material))
    if detailed:triangles=[t for t in triangles if t[2]!='Hub']+_details(name)
    triangles=vehicle_shell.shape(triangles,SPECS[name])
    colors.update(DETAIL_COLORS)
    positions=[p for face,_,_ in triangles for p in face]
    return triangles,colors,min(p[0] for p in positions),max(p[0] for p in positions),min(p[2] for p in positions),max(p[2] for p in positions)


def park(mesh,x,z,rng,block,shade,bay,roads,grass,detailed=True):
    name=rng.choices(MODELS,(39,34,23,4))[0]
    triangles,colors,x0,x1,z0,z1=read_model(name,detailed)
    angle=rng.choice((0,math.pi))+rng.uniform(-.022,.022)
    x+=rng.uniform(-.065,.065)
    z+=rng.uniform(-.08,.08)
    si,co=math.sin(angle),math.cos(angle)
    def loc(a,b):
        return x+co*a-si*b,z+si*a+co*b
    outline=Polygon([loc(a,b) for a,b in ((x0,z0),(x1,z0),(x1,z1),(x0,z1))])
    if not bay.contains(outline) or roads.intersects(outline) or grass.intersects(outline):
        return
    paint=rng.choice(PAINTS)
    number=abs(round(x*31)+round(z*17))
    marks=_plate_marks(name,number) if detailed else []
    for face,(nx,ny,nz),material in triangles+marks:
        pts=[(x+co*a-si*c,b,z+si*a+co*c) for a,b,c in face]
        kind={'Paint':26,'Glass':27,'Mirror':27}.get(material,0)
        uv=(math.atan2(si*nx+co*nz,co*nx-si*nz),ny)
        mesh.tri(*pts,paint if material=='Paint' else colors[material],kind,[uv]*3)
    block(outline.buffer(-.045,join_style='mitre'))
    shade(affinity.translate(outline,.28,-.21).buffer(.10),86)
    shade(outline.buffer(-.19),112)
    return name
