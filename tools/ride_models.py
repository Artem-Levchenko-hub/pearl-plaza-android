"""Build the metre-scale rideable models from the original rigs and CC0 car meshes.
Local axes are +X right, +Y up, -Z forward. Part IDs match ride.vert.
The parked car source meshes and their license live in tools/vehicles.
"""
import math
from pathlib import Path
import struct

import parked_cars

TYRE = (35, 38, 41)
RUBBER = (47, 52, 54)
STEEL = (167, 177, 177)
ALLOY = (202, 208, 205)
RED = (172, 52, 40)
BLUE = (40, 108, 131)
DARK = (48, 61, 62)
PAINT = (50, 106, 117)
GLASS = (103, 145, 155, 88)

def unit(v):
    length = math.hypot(*v)
    return tuple(a / length for a in v)

def cross(a, b):
    x,y,z = a
    i,j,k = b
    return (y*k-z*j, z*i-x*k, x*j-y*i)

class Model:
    def __init__(self):
        self.solid, self.blend = bytearray(), bytearray()
        self.part = 0

    def tri(self, a, b, c, color):
        n = cross(tuple(j-i for i,j in zip(a,b)), tuple(j-i for i,j in zip(a,c)))
        if math.hypot(*n) < 1e-9:
            return
        norm = tuple(round(127*v) for v in unit(n))
        color = color if len(color)==4 else (*color,255)
        dst = self.blend if color[3]<255 else self.solid
        part = self.part + (8 if color[:3] in (BLUE, RED, PAINT) else 0)
        for point in (a,b,c):
            dst.extend(struct.pack('<3f4b4B', *point, *norm, part, *color))

    def quad(self, a,b,c,d, color):
        self.tri(a,b,c,color)
        self.tri(a,c,d,color)

    def ring(self, x,y,z, rx,rz, bevel):
        return [(x+u,y,z+w) for u,w in [
            (-rx+bevel,-rz),(-rx,-rz+bevel),(-rx,rz-bevel),(-rx+bevel,rz),
            (rx-bevel,rz),(rx,rz-bevel),(rx,-rz+bevel),(rx-bevel,-rz)]]

    def connect(self, a,b,color):
        for i in range(len(a)):
            j=(i+1)%len(a)
            self.quad(a[i],a[j],b[j],b[i],color)

    def hull(self, rings,color):
        for a,b in zip(rings,rings[1:]):
            self.connect(a,b,color)
        for face in (rings[0][::-1],rings[-1]):
            for j in range(1,len(face)-1):
                self.tri(face[0],face[j],face[j+1],color)

    def box(self,x,y,z,w,h,d,color):
        self.hull([[(x+sx*w/2, yy, z+sz*d/2) for sx,sz in [(-1,-1),(-1,1),(1,1),(1,-1)]]
                   for yy in (y-h/2,y+h/2)],color)

    def tube(self,a,b,r,color,n=6):
        axis=unit(tuple(j-i for i,j in zip(a,b)))
        perp=unit(cross(axis,(0,1,0) if abs(axis[1])<.85 else (1,0,0)))
        third=cross(axis,perp)
        def end(point):
            return [tuple(point[j]+r*(perp[j]*math.cos(t*math.tau/n)+third[j]*math.sin(t*math.tau/n))
                          for j in range(3)) for t in range(n)]
        self.hull([end(a),end(b)],color)

    def wheel(self,x,y,z,r,w,front):
        self.part=2 if front else 1
        n=16
        def hoop(offset,radius):
            return [(x+offset,y+radius*math.cos(i*math.tau/n),z+radius*math.sin(i*math.tau/n)) for i in range(n)]
        inner=r*.59
        profile=[(-w*.36,inner),(-w*.50,r*.93),(-w*.30,r),(w*.30,r),(w*.50,r*.93),(w*.36,inner)]
        for (oa,ra),(ob,rb) in zip(profile,profile[1:]):
            self.connect(hoop(oa,ra),hoop(ob,rb),TYRE)
        self.connect(hoop(w*.36,inner),hoop(-w*.36,inner),STEEL)
        for side in (-1,1):
            self.connect(hoop(side*w*.37,inner),hoop(side*w*.38,inner*.94),ALLOY)
        hub=w*.45
        self.tube((x-hub,y,z),(x+hub,y,z),r*.16,STEEL,8)
        # Two-sided, angled spokes rotate around each wheel's own hub.
        count=6
        for i in range(count):
            a=i*math.tau/count
            near=(x+w*.39*(1 if i%2 else -1),y+r*.12*math.cos(a+.19),z+r*.12*math.sin(a+.19))
            end=(x,y+inner*math.cos(a),z+inner*math.sin(a))
            self.tube(near,end,r*.073,ALLOY,4)
        self.part=0

    def shadow(self,rx,rz):
        # Fading contact patch, bundled in the translucent pass.
        inner=self.ring(0,.023,0,rx*.76,rz*.82,min(rx*.28,rz*.22))
        outer=self.ring(0,.022,0,rx,rz,min(rx*.36,rz*.30))
        for i in range(1,7):
            self.tri(inner[0],inner[i],inner[i+1],(30,39,43,54))
        self.connect(inner,outer,(40,46,47,22))


def bicycle_wheel(m, z, front):
    m.part = 2 if front else 1

    def hoop(x, radius):
        return [(x, .34 + radius * math.cos(i * math.tau / 24),
                 z + radius * math.sin(i * math.tau / 24)) for i in range(24)]

    # Rounded sidewalls meet a narrower crown and a contrasting deep rim.
    tyre = [(-.018,.294),(-.027,.312),(-.021,.333),(-.010,.34),
            (.010,.34),(.021,.333),(.027,.312),(.018,.294)]
    for i, (a, b) in enumerate(zip(tyre, tyre[1:])):
        m.connect(hoop(*a), hoop(*b), TYRE if 1 <= i <= 5 else RUBBER)
    for side in (-1, 1):
        m.connect(hoop(side*.018,.294), hoop(side*.020,.278), ALLOY)
    m.connect(hoop(.020,.278), hoop(-.020,.278), STEEL)
    m.tube((-.052,.34,z),(.052,.34,z),.027,STEEL,8)
    for i in range(16):
        angle = i * math.tau / 16
        dy,dz = math.cos(angle),math.sin(angle)
        flange = angle + (-.53 if i%4 < 2 else .53)
        hub = ((-.035 if i%2 else .035), .34+.026*math.cos(flange), z+.026*math.sin(flange))
        end = (0, .34+.279*dy, z+.279*dz)
        offset = (.0035*dz, -.0035*dy)
        a,b = offset
        m.quad((hub[0],hub[1]-a,hub[2]-b),(hub[0],hub[1]+a,hub[2]+b),
               (end[0],end[1]+a,end[2]+b),(end[0],end[1]-a,end[2]-b),STEEL)
    m.tube((-.039,.34,z),(-.046,.34,z),.079,ALLOY,12)
    m.part = 0


def bicycle():
    m=Model()
    m.shadow(.24,.83)
    # The fork and both bearings use the steering axis in BikeRig and ride.vert.
    def axis(y):
        return (0, y, -.42 + (y-.65)*math.tan(.28))

    bb=(0,.325,-.09);seat=(0,.795,.14);head=axis(.80);crown=axis(.65)
    for a,b,r in [(bb,seat,.032),(head,seat,.033),(bb,crown,.043),(head,crown,.04)]:
        m.tube(a,b,r,BLUE)
    for side in (-1,1):
        drop=(side*.064,.34,.55)
        m.tube((side*.043,.325,-.09),drop,.016,BLUE)
        m.tube(seat,drop,.015,BLUE)
    m.tube(seat,(0,.85,.15),.021,STEEL)
    m.hull([m.ring(0,.83,.13,.077,.133,.038),m.ring(0,.866,.13,.079,.133,.041)],RUBBER)
    for is_front,z in [(False,.55),(True,-.55)]:
        bicycle_wheel(m,z,is_front)
    m.box(-.056,.407,.519,.042,.054,.049,DARK)
    m.tube((.067,.34,.55),(.084,.34,.55),.055,STEEL,8)
    for front_y,rear_y in ((.422,.395),(.228,.285)):
        m.tube((.077,front_y,-.09),(.077,rear_y,.55),.008,DARK,4)
    m.part=3
    for side in (-1,1):
        m.tube((side*.061,.34,-.55),(side*.046,.65,-.42),.022,STEEL)
    m.box(-.061,.403,-.531,.042,.052,.046,DARK)
    m.tube(head,axis(.99),.022,STEEL)
    m.tube(axis(.99),(0,1.016,-.46),.022,STEEL)
    m.tube((-.295,1.016,-.46),(.295,1.016,-.46),.014,STEEL)
    for side in (-1,1):
        m.tube((side*.19,1.016,-.46),(side*.298,1.016,-.46),.022,RUBBER)
        m.tube((side*.181,1.016,-.464),(side*.258,1.006,-.516),.010,DARK,4)
    m.part=4
    m.tube((.067,bb[1],bb[2]),(.084,bb[1],bb[2]),.099,STEEL,12)
    for side in (-1,1):
        p=(side*.116,.325+side*.16,-.09)
        m.part=4
        m.tube((side*.074,.325,-.09),p,.015,STEEL)
        m.part=6 if side>0 else 7
        m.box(side*.154,p[1],p[2],.093,.023,.072,DARK)
    m.part=0
    return m

def scooter():
    m=Model()
    m.shadow(.20,.53)
    for front,z in [(False,.425),(True,-.425)]:m.wheel(0,.12,z,.12,.069,front)
    m.hull([m.ring(0,.095,.04,.085,.39,.038),m.ring(0,.154,.04,.092,.39,.041)],RED)
    m.box(0,.158,.057,.147,.009,.61,RUBBER)
    m.box(0,.090,.052,.171,.080,.57,DARK)
    m.tube((0,.15,-.30),(0,.39,-.383),.034,RED)
    m.part=3
    m.tube((0,.14,-.425),(0,1.16,-.39),.030,DARK,8)
    m.tube((-.243,1.16,-.39),(.243,1.16,-.39),.022,STEEL)
    for side in (-1,1):
        m.tube((side*.14,1.16,-.39),(side*.248,1.16,-.39),.028,RUBBER)
    m.box(0,1.178,-.391,.074,.020,.07,DARK)
    m.box(0,1.189,-.391,.044,.004,.032,(129,201,186))
    m.box(0,1.131,-.427,.054,.033,.018,(228,230,197))
    m.part=0
    m.box(0,.225,.424,.085,.023,.15,RED)
    m.box(0,.225,.504,.048,.019,.013,(199,59,41))
    return m

def car():
    m=Model()
    m.shadow(.96,2.12)
    def body(y,w,l,b,z=0):return m.ring(0,y,z,w,l,b)
    m.hull([body(.655,.83,2.09,.16),body(.80,.844,2.07,.17),body(.895,.79,1.97,.20)],PAINT)
    m.hull([body(.30,.63,1.96,.14),body(.658,.65,2.09,.14)],DARK)
    for z0,z1 in [(-2.08,-1.62),(-.93,.93),(1.62,2.08)]:
        mid=(z0+z1)/2;half=(z1-z0)/2
        m.hull([body(.34,.78,half,.09,mid),body(.50,.841,half,.12,mid),body(.659,.83,half,.12,mid)],PAINT)
    for end in (-1,1):m.box(0,.475,end*2.065,1.57,.078,.105,DARK)
    for s in (-1,1):
        m.box(s*.605,.732,-2.057,.34,.087,.065,(226,224,193))
        m.box(s*.645,.732,2.045,.30,.098,.068,(158,44,39))
        m.box(s*.85,.66,.02,.011,.019,2.51,(66,77,77))
        m.box(s*.841,.844,-.24,.024,.029,.13,ALLOY)
        m.box(s*.841,.844,.84,.024,.029,.13,ALLOY)
    m.box(0,.663,-2.077,.70,.13,.053,RUBBER)
    for front in (False,True):
        m.box(0,.535,-2.115 if front else 2.115,.44,.095,.012,(210,215,204))
    # Pillars, clear side windows and windscreen give a view of the seated hero.
    left=[(-.77,.897,-1.02),(-.655,1.54,-.49),(-.63,1.53,.63),(-.77,.897,1.24)]
    right=[(-x,y,z) for x,y,z in left]
    for side in (left,right):
        for a,b in zip(side,side[1:]):m.tube(a,b,.042,PAINT,5)
        s=1 if side is right else -1
        m.tube((s*.762,.895,.17),(s*.643,1.525,.17),.034,DARK,5)
        m.box(s*.872,.961,-.79,.12,.076,.15,PAINT)
        m.quad(*side,GLASS)
    m.quad(left[0],right[0],right[1],left[1],GLASS)
    m.quad(left[2],right[2],right[3],left[3],GLASS)
    m.hull([body(1.514,.65,.612,.085,.069),body(1.56,.621,.58,.09,.069)],PAINT)
    # Dashboard and upper seat backs are visible through the windows.
    m.box(0,.94,-.72,1.40,.11,.25,DARK)
    steering_wheel(m,0.)
    for s in (-1,1):
        m.box(s*.37,.91,.11,.51,.37,.14,RUBBER)
        m.box(s*.37,1.15,.14,.235,.17,.103,DARK)
    m.box(0,.96,.90,1.30,.33,.15,RUBBER)
    for front,z in [(True,-1.275),(False,1.275)]:
        for side in (-1,1):m.wheel(side*.79,.32,z,.32,.18,front)
    return m

def steering_wheel(m, height):
    centre=(-.37,1.018+height,-.54)
    m.tube((-.37,.87+height,-.72),centre,.034,RUBBER)
    m.part=5
    rim=[(centre[0]+.18*math.cos(t*math.tau/16),centre[1]+.157*math.sin(t*math.tau/16),
          centre[2]-.083*math.sin(t*math.tau/16)) for t in range(16)]
    for a,b in zip(rim,rim[1:]+rim[:1]):m.tube(a,b,.018,RUBBER,5)
    for idx in (0,8,12):m.tube(centre,rim[idx],.019,DARK,5)
    m.part=0

def parking_car(name, seat_height):
    m=Model()
    faces,colors,x0,x1,z0,z1=parked_cars.read_model(name)
    _,width,radius,_,_,_=parked_cars.SPECS[name]
    m.shadow((x1-x0)*.47,(z1-z0)*.498)
    for face,_,material in faces+parked_cars._plate_marks(name,190166):
        # The four local car profiles keep their own wheel centres and trim.
        is_wheel=(material in ('Tyre','Brake','Rim','RimEdge') and
                  max(p[1] for p in face)<radius*2.05 and
                  abs(sum(p[0] for p in face)/3)>width*.33)
        m.part=(2 if face[0][2]>0 else 1) if is_wheel else 0
        color={'Paint':PAINT,'Glass':GLASS}.get(material,colors[material])
        m.tri(*[(-x,y,-z) for x,y,z in face],color)
    m.part=0
    steering_wheel(m,seat_height)
    for side in (-1,1):
        m.box(side*.37,1.045+seat_height,.11,.36,.34,.13,RUBBER)
        m.box(side*.37,1.234+seat_height,.13,.19,.11,.09,DARK)
    return m

def build(path):
    meshes=[bicycle(),scooter(),car()]
    meshes.extend(parking_car(name,seat) for name,seat in zip(parked_cars.MODELS,(-.08,-.07,.16,-.31)))
    with path.open('wb') as out:
        out.write(b'RID2')
        for m in meshes:
            out.write(struct.pack('<2I',len(m.solid)//20,len(m.blend)//20))
            out.write(m.solid);out.write(m.blend)
    return [(len(m.solid)+len(m.blend))//60 for m in meshes]

if __name__=='__main__':
    target=Path(__file__).resolve().parents[1]/'app/src/main/assets/ride.bin'
    print('Bicycle, scooter and five car model triangle counts',build(target))
