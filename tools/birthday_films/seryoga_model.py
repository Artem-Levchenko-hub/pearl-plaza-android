"""Seryoga's film wardrobe on the original segmented game rig."""
from base64 import b85decode
from math import tau
from zlib import decompress

import numpy as np
from artem_cloth import VERTEX
from seryoga_face_colors import FACE_VERTEX_COLORS

COAT, SHORTS, SKIN, HAIR, PAINT = range(5)
WHITE = (255,255,255)
FACE_COLOR_ENTRY = np.dtype([("vertex", "<u2"), ("rgb", "u1", (3,))])


def unit(points):
    return points/np.maximum(1e-8,np.linalg.norm(points,axis=-1,keepdims=True))


class Costume:
    def __init__(self):
        self.vertices = []
        self.faces = []
        self.count = 0

    def surface(self, rings, part, material, color):
        rings = np.asarray(rings,dtype=np.float32)
        length,sides,_ = rings.shape
        a = np.arange(sides)
        b = np.roll(a,-1)
        quads=[]
        for row in range(length-1):
            lo,hi = row*sides,(row+1)*sides
            quads.extend((np.c_[lo+a,hi+a,hi+b],np.c_[lo+a,hi+b,lo+b]))
        positions = np.vstack((rings.reshape(-1,3),rings[0].mean(axis=0),rings[-1].mean(axis=0)))
        quads.extend((np.c_[np.full(sides,len(positions)-2),a,b],
                      np.c_[np.full(sides,len(positions)-1),(length-1)*sides+b,(length-1)*sides+a]))
        faces = np.concatenate(quads)
        p,q,r = positions[faces].transpose(1,0,2)
        normal = np.cross(q-p,r-p)
        if np.einsum('ij,ij->',normal,p-positions.mean(axis=0)) < 0.:
            faces = faces[:,::-1]
            normal = -normal
        smoothed = np.zeros_like(positions)
        np.add.at(smoothed,faces.ravel(),np.repeat(normal,3,axis=0))
        data = np.empty(len(positions),VERTEX)
        data['xyz'],data['normal'] = positions,np.rint(unit(smoothed)*127.).astype(np.int8)
        data['part'],data['paint'] = part,(*color,material)
        self.vertices.append(data)
        self.faces.append(faces+self.count)
        self.count += len(data)

    def profile(self, rows, part, material, color=WHITE, *, sides=18, x=0., detail=None):
        y,z,rx,rz = np.asarray(rows,dtype=np.float32).T[...,None]
        angle = np.arange(sides)[None,:]*tau/sides
        px = x+rx*np.cos(angle)
        pz = z+rz*np.sin(angle)
        py = np.broadcast_to(y,px.shape).copy()
        if detail is not None:
            px,py,pz = detail(px,py,pz,angle)
        self.surface(np.stack((px,py,pz),axis=-1),part,material,color)

    def oval(self, at, size, part, material, color=WHITE):
        x,y,z = at
        sx,sy,sz = np.asarray(size)*.5
        angles = np.linspace(-1.554,1.554,10)
        self.profile([(y+sy*np.sin(u),z,sx*np.cos(u),sz*np.cos(u)) for u in angles],
                     part,material,color,x=x)

    def cord(self, path, radius, part, material, color=WHITE):
        path = np.asarray(path,dtype=np.float32)
        tangent = unit(np.gradient(path,axis=0))
        reference = np.tile((1.,0.,0.),(len(path),1))
        reference[abs(tangent[:,0])>.8] = (0.,1.,0.)
        side = unit(np.cross(tangent,reference))
        depth = np.cross(tangent,side)
        angle = np.arange(8)[None,:,None]*tau/8
        rings = path[:,None,:]+radius*(side[:,None,:]*np.cos(angle)+depth[:,None,:]*np.sin(angle))
        self.surface(rings,part,material,color)


def sweatshirt(mesh):
    def cotton(x,y,z,theta):
        pleat = .004*np.sin(22*y+3.0*np.cos(theta))+.0021*np.sin(65*y+4*theta)
        return x+pleat*np.cos(theta),y,z+pleat*np.sin(theta)

    mesh.profile(((.875,.008,.145,.081),(.906,.008,.164,.091),(.943,.009,.165,.095),
                  (.980,.011,.170,.099),(1.024,.013,.176,.105),(1.077,.013,.182,.110),
                  (1.124,.011,.177,.113),(1.174,.009,.170,.104),(1.230,.006,.179,.111),
                  (1.278,.006,.180,.108),(1.329,.006,.193,.102),(1.377,.003,.188,.091),
                  (1.410,.009,.163,.082),(1.442,.014,.110,.065),(1.470,.012,.077,.055)),
                 0,COAT,sides=28,detail=cotton)
    mesh.profile(((.868,.009,.144,.082),(.892,.009,.150,.084),(.918,.009,.163,.093)),
                 0,COAT,(224,222,231),sides=24)
    mesh.profile(((1.302,.098,.101,.066),(1.362,.109,.134,.080),(1.421,.109,.116,.079),
                  (1.47,.103,.097,.067),(1.522,.086,.076,.057),(1.553,.07,.049,.040)),
                 0,COAT,(225,222,236),sides=22,detail=cotton)
    path = ((-.076,1.438,-.029),(-.050,1.432,-.055),(0.,1.419,-.065),(.049,1.433,-.053),(.074,1.451,-.037))
    mesh.cord(path,.0056,0,COAT,(177,176,193))
    for side in (-1,1):
        endpoint = 1.226+.020*(side>0)
        string = ((side*.043,1.435,-.053),(side*.052,1.384,-.086),
                  (side*.048,1.316,-.105),(side*.056,1.271,-.109),(side*.05,endpoint,-.115))
        mesh.cord(string,.0045,0,PAINT,(201,199,217))
        mesh.cord((string[-1],(side*.05,endpoint-.018,-.115)),.0043,0,PAINT,(155,154,174))
        mesh.cord(((side*.108,1.097,-.079),(side*.119,1.075,-.076),
                   (side*.120,1.041,-.073),(side*.115,1.012,-.072)),.0031,0,COAT,(191,187,205))
    mesh.cord(((-.113,1.009,-.071),(-.059,.998,-.098),(0.,.991,-.111),(.056,.998,-.097),(.113,1.011,-.072)),
              .0028,0,COAT,(205,200,217))
    for side,part in ((-1,7),(1,9)):
        arm = side*.194
        mesh.profile(((1.080,.003,.050,.049),(1.123,.004,.053,.050),(1.169,.007,.059,.053),
                      (1.218,.011,.056,.059),(1.271,.012,.065,.059),(1.316,.009,.066,.064),
                      (1.365,.005,.071,.068),(1.406,.007,.065,.065),(1.434,.007,.039,.041)),
                     part,COAT,x=arm,sides=20,detail=cotton)
        mesh.profile(((.910,.004,.036,.041),(.952,.008,.040,.042),(1.001,.008,.047,.045),
                      (1.056,.006,.047,.050),(1.115,.007,.052,.050),(1.155,.005,.048,.047)),
                     part+1,COAT,x=arm,sides=20,detail=cotton)
        mesh.profile(((.905,.002,.034,.038),(.922,.003,.039,.041),(.950,.005,.041,.043)),
                     part+1,COAT,(218,214,230),x=arm,sides=20)
        mesh.profile(((.802,-.010,.022,.023),(.839,-.013,.035,.029),(.891,-.010,.035,.028),(.924,-.004,.027,.025)),
                     part+1,SKIN,x=arm,sides=16)
    # The dark fabric patch is restricted to the right outer sleeve.
    mesh.cord(((.254,1.356,-.007),(.263,1.313,-.012),(.251,1.235,-.018),(.250,1.179,-.022)),
              .0115,9,PAINT,(69,65,81))


def legs(mesh):
    mesh.profile(((.801,.012,.131,.071),(.854,.009,.158,.089),(.902,.008,.148,.086)),0,SHORTS,sides=26)
    for side,part in ((-1,1),(1,4)):
        x = side*.092
        mesh.profile(((.464,-.006,.066,.061),(.486,-.003,.071,.063),(.523,-.002,.073,.066),
                      (.586,.004,.074,.069),(.664,.009,.083,.073),(.750,.011,.088,.076),(.888,.011,.081,.082)),
                     part,SHORTS,x=x,sides=21)
        mesh.profile(((.463,-.006,.066,.061),(.478,-.004,.071,.063),(.494,-.003,.071,.064)),
                     part,SHORTS,(216,216,221),x=x,sides=21)
        mesh.profile(((.111,.004,.033,.034),(.171,.005,.036,.039),(.233,.006,.041,.044),(.302,.009,.048,.047),
                      (.356,.007,.049,.048),(.423,.006,.044,.045),(.502,.004,.045,.041)),
                     part+1,SKIN,x=x,sides=19)
        mesh.profile(((.094,.002,.040,.044),(.157,.003,.037,.041),(.182,.003,.038,.042)),
                     part+1,PAINT,(42,43,48),x=x,sides=18)
        mesh.profile(((.009,-.040,.057,.120),(.023,-.044,.058,.121),(.037,-.040,.058,.117)),
                     part+2,PAINT,(50,51,54),x=x,sides=22)
        mesh.profile(((.029,-.041,.057,.116),(.064,-.041,.056,.114),(.093,-.020,.049,.095),(.114,.002,.036,.059)),
                     part+2,PAINT,(22,23,27),x=x,sides=22)
        for j in range(3):
            z=-.108+j*.018
            mesh.cord(((x-.026,.086+j*.006,z),(x,.094+j*.007,z-.003),(x+.025,.086+j*.006,z)),
                      .0023,part+2,PAINT,(72,71,76))


HEAD = np.array(((1.482,-.012,.031,.040),(1.504,-.012,.049,.058),
                 (1.528,-.008,.065,.071),(1.552,-.004,.078,.081),
                 (1.578,-.002,.091,.088),(1.601,.000,.091,.091),
                 (1.625,.002,.088,.091),(1.649,.005,.087,.091),
                 (1.673,.008,.084,.087),(1.699,.012,.070,.076),
                 (1.724,.014,.043,.051),(1.743,.016,.015,.021)))


def face_relief(x, y):
    side = abs(x)
    bridge = .020*np.exp(-(x/.016)**2-((y-1.589)/.033)**2)
    tip = .024*np.exp(-(x/.017)**2-((y-1.571)/.012)**2)
    nose_wings = .010*np.exp(-((side-.017)/.012)**2-((y-1.569)/.009)**2)
    eyelids = .008*np.exp(-((side-.036)/.024)**2-((y-1.636)/.011)**2)
    sockets = .012*np.exp(-((side-.038)/.024)**2-((y-1.618)/.015)**2)
    cheeks = .011*np.exp(-((side-.050)/.028)**2-((y-1.585)/.021)**2)
    lip_plane = .007*np.exp(-(x/.032)**2-((y-1.542)/.014)**2)
    philtrum = .003*np.exp(-(x/.006)**2-((y-1.552)/.009)**2)
    chin = .009*np.exp(-(x/.032)**2-((y-1.510)/.014)**2)
    return bridge+tip+nose_wings+eyelids+cheeks+lip_plane+chin-sockets-philtrum


def face_front(x, y):
    center, rx, rz = (np.interp(y,HEAD[:,0],HEAD[:,i]) for i in range(1,4))
    amount = np.sqrt(np.maximum(0.,1.-(x/rx)**2))
    return center-rz*amount-face_relief(x,y)*amount**4


def face_mark(mesh, x, y, color, depth):
    x, y = np.r_[x, np.mean(x)], np.r_[y, np.mean(y)]
    z = face_front(x,y)-depth
    du = (face_front(x+.001,y)-face_front(x-.001,y))/.002
    dv = (face_front(x,y+.001)-face_front(x,y-.001))/.002
    vertices = np.empty(len(x),VERTEX)
    vertices['xyz'] = np.column_stack((x,y,z))
    vertices['normal'] = np.rint(unit(np.column_stack((du,dv,-np.ones_like(z))))*127.).astype(np.int8)
    vertices['part'],vertices['paint'] = 11,(*color,PAINT)
    ring = np.arange(len(x)-1)
    faces = np.c_[np.full_like(ring,len(x)-1),np.roll(ring,-1),ring]
    mesh.vertices.append(vertices)
    mesh.faces.append(faces+mesh.count)
    mesh.count += len(x)


def face_stroke(mesh, points, color, radius, material=PAINT):
    x, y = np.asarray(points).T
    mesh.cord(np.c_[x,y,face_front(x,y)-.0022], radius,11,material,color)


def eyes(mesh):
    a = np.arange(24)*tau/24
    across, up = np.cos(a), np.sin(a)
    for side in (-1,1):
        eye_x = side*.038
        eye_y = 1.620 + .0009*side
        x = eye_x + .0188*across
        slope = -.0022*side*across
        y = eye_y+slope+up*(.0062+.0012*up)
        face_mark(mesh,x,y,(158,124,110),.0021)
        slit = eye_y+slope+up*(.0045+.0006*up)-.00035
        face_mark(mesh,eye_x+.0174*across,slit,(166,153,137),.0030)
        iris_x,iris_y = eye_x-.0025,eye_y-.0012
        face_mark(mesh,iris_x+.0054*across,iris_y+.0043*up,(83,67,54),.0046)
        face_mark(mesh,iris_x+.0026*across,iris_y+.0030*up,(44,38,35),.0062)
        face_mark(mesh,iris_x-.00085+.00095*across,iris_y+.0007+.00090*up,
                  (172,157,134),.0068)
        lid_x = side*np.array((.020,.027,.038,.049,.056))
        face_stroke(mesh,np.c_[lid_x,eye_y+np.array((.0029,.0044,.0045,.0026,-.0020))],
                    (111,80,68),.00135)
        lid_low = np.array((-.0030,-.0044,-.0052,-.0059,-.0030))
        face_stroke(mesh,np.c_[lid_x,eye_y+lid_low],(177,133,115),.0012)
        brow = ((side*.016,1.6488),(side*.027,1.6492),(side*.038,1.6479),
                (side*.050,1.6458),(side*.057,1.6425))
        face_stroke(mesh,brow,(201,188,177),.0031,HAIR)


def hair(mesh):
    def cropped(x, y, z, angle):
        height = np.clip((y-1.642)/.111,0.,1.)
        front = np.maximum(0.,-np.sin(angle))
        rear = np.maximum(0.,np.sin(angle))
        temples = abs(np.cos(angle))**6
        fringe = (.0046*np.sin(6*angle+.6)+.0029*np.sin(13*angle+1.3)) * front
        hairline = (1.-height)**3*(fringe-.018*rear-.012*temples)
        grain = .0016*np.sin(19*angle+12*height)+.0010*np.sin(31*angle-20*height)
        edge = .0045*front*np.cos(angle-9*height)*height
        return (x+grain*np.cos(angle),y+hairline+grain+edge,z+grain*np.sin(angle))

    mesh.profile(((1.646,.026,.085,.077),(1.661,.017,.090,.093),
                  (1.680,.012,.094,.096),(1.700,.013,.085,.091),
                  (1.719,.013,.074,.078),(1.737,.015,.055,.062),
                  (1.750,.016,.034,.039),(1.756,.016,.018,.025),
                  (1.760,.017,.005,.008)),11,PAINT,(46,37,32),sides=88,detail=cropped)
    cap = mesh.vertices[-1]
    x,y,z = cap['xyz'].T
    texture = (2.3*np.sin(152*x+150*y)+2.8*np.sin(268*z-215*y))
    light = np.clip((y-1.645)/.11,0.,1.)*4.
    painted = np.array((43.,35.,30.))+((texture+light)[:,None])
    cap['paint'][:,:3] = np.rint(painted).astype(np.uint8)


def portrait(mesh):
    mesh.profile(((1.445,.008,.051,.041),(1.481,.002,.052,.047),(1.532,-.004,.058,.053)),11,SKIN,sides=22)
    y = np.linspace(HEAD[0,0],HEAD[-1,0],47)
    cage = np.column_stack([y]+[np.interp(y,HEAD[:,0],HEAD[:,i]) for i in range(1,4)])
    def skin(x,y,z,angle):
        front = np.maximum(0.,-np.sin(angle))**4
        return x,y,z-face_relief(x,y)*front
    mesh.profile(cage,11,SKIN,sides=50,detail=skin)
    face = mesh.vertices[-1]
    x,y,z = face['xyz'].T
    front = np.clip(-z/.09,0.,1.)
    lids = np.exp(-((abs(x)-.038)/.022)**2-((y-1.614)/.018)**2)*front
    warm = np.exp(-((abs(x)-.054)/.022)**2-((y-1.567)/.026)**2)*front
    beard = np.exp(-((y-1.516)/.023)**2)*front
    face['paint'][:,:3] = np.column_stack((252-23*lids-7*beard,
                                          248-26*lids-14*warm-9*beard,
                                          246-19*lids-7*warm-6*beard)).astype(np.uint8)
    # Portrait colors are retargeted onto skin vertices while eyes and lips keep the authored expression.
    colors = np.frombuffer(decompress(b85decode(FACE_VERTEX_COLORS)), FACE_COLOR_ENTRY)
    face['paint'][colors['vertex'],:3] = colors['rgb']
    face['paint'][colors['vertex'],3] = PAINT
    for side in (-1,1):
        mesh.oval((side*.084,1.601,.012),(.029,.059,.043),11,SKIN,(238,221,210))
        ear = ((side*.089,1.575,.004),(side*.096,1.587,.009),(side*.099,1.602,.017),
               (side*.097,1.616,.018),(side*.093,1.622,.011),(side*.090,1.611,-.002))
        mesh.cord(ear,.0035,11,SKIN,(190,155,147))
        nostril = ((side*.008,1.564),(side*.013,1.564),(side*.019,1.566))
        face_stroke(mesh,nostril,(134,87,71),.00106)
    eyes(mesh)
    face_stroke(mesh,((-.021,1.533),(-.012,1.537),(-.006,1.540),(0.,1.538),
                      (.006,1.540),(.012,1.537),(.021,1.533)),(119,70,62),.0018)
    face_stroke(mesh,((-.018,1.533),(-.010,1.530),(0.,1.529),(.010,1.530),(.018,1.533)),
                (166,101,92),.00245)
    hair(mesh)


def build_seryoga(vertices, indices):
    mesh = Costume()
    sweatshirt(mesh)
    legs(mesh)
    portrait(mesh)
    start = len(vertices)//VERTEX.itemsize
    if start+mesh.count>65536:
        raise ValueError('Seryoga’s wardrobe exceeds the game index budget')
    body = np.concatenate(mesh.vertices).tobytes()
    order = (np.concatenate(mesh.faces)+start).astype('<u2')
    return vertices+body, indices+order.tobytes(), (order.size,len(indices))
