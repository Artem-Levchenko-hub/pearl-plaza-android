"""A metre-scale, continuously skinned character with registered front/back photography."""
import math
import numpy as np
from geometry import Mesh

PHOTO=1254.
S=1.82/(1243-16)

def build_avatar(path):
    mesh=Mesh(False)
    # Profiles are anatomical cross-sections in the front reference. Positive depth
    # points towards the character's back. Back projection is registered separately.
    def tube(rows,bone,segments=32,shape=None,back_offset=0,back_y=0):
        # row: reference y, front-view centre x, horizontal radius, depth radius, depth offset
        def sample(row,angle,front):
            py,cx,rx,rz,cz=row
            sine=math.sin(angle);cosine=math.cos(angle)
            fx=cx+rx*sine
            depth=cz-rz*cosine
            if shape:depth+=shape(py,fx,cosine)
            pt=((356-fx)*S,(1243-py)*S,depth*S)
            # Sample just inside the silhouette to prevent grey studio background
            # bleeding into the sides when mipmaps blend adjacent texels.
            tx=cx+max(.15,rx-2.6)*sine
            by=py+(back_y(py) if callable(back_y) else back_y)
            off=back_offset(py) if callable(back_offset) else back_offset
            bx=902+(356-tx)*.985+off
            return pt,((tx if front else bx)/PHOTO,(py if front else by)/PHOTO)
        for upper,lower in zip(rows,rows[1:]):
            for i in range(segments):
                a=(i/segments)*math.tau-math.pi/2;b=a+math.tau/segments
                front=math.cos((a+b)/2)>=0
                verts=[sample(row,ang,front) for row,ang in [(lower,a),(lower,b),(upper,b),(upper,a)]]
                mesh.quad(*(v[0] for v in verts),(255,255,255),bone,[v[1] for v in verts])
        # Caps are small on the head, sleeve cuffs and shoes but matter in a fall.
        for row in (rows[0],rows[-1]):
            py,cx,_,_,cz=row
            mid=((356-cx)*S,(1243-py)*S,cz*S)
            for i in range(segments):
                a=i*math.tau/segments-math.pi/2;b=a+math.tau/segments;front=math.cos((a+b)/2)>=0
                first,uv1=sample(row,a,front);second,uv2=sample(row,b,front)
                mesh.tri(mid,first,second,(255,255,255),bone,((uv1[0]*.5+uv2[0]*.5,uv1[1]),uv1,uv2))
    def face_sculpt(y,x,c):
        if c<=0:return 0
        def bump(cx,cy,wx,wy):
            return math.exp(-((x-cx)/wx)**2-((y-cy)/wy)**2)
        return c*(-15*bump(356,118,10,11)-9*bump(356,104,8,22)
                  -4*bump(356,147,20,9)-6*bump(356,166,22,13)
                  +5*(bump(333,98,13,6)+bump(380,98,13,6))
                  -4*(bump(327,116,14,12)+bump(385,116,14,12)))
    head=[(16,354,4,7,2),(21,353,25,31,1),(29,354,43,52,2),
          (44,354,54,63,3),(59,354,56,69,4),(77,355,54,71,5),
          (89,355,53,70,5),(97,355,53,69,5),(105,355,53,69,5),
          (116,355,54,67,3),(126,355,53,66,3),(139,355,51,64,3),
          (152,355,47,59,3),(165,355,42,52,4),(178,355,33,41,2),(187,355,19,27,0)]
    tube(head,40,64,face_sculpt,2)
    for sign in (-1,1):
        ex=355+sign*54
        tube([(99,ex,1.5,4,0),(104,ex+sign*2,4,8,1),(118,ex+sign*2,5,10,2),(133,ex+sign,4,7,3),(141,ex,2,3,2)],40,16,back_offset=2)
    tube([(163,355,31,38,5),(182,355,37,37,7),(202,355,36,35,4),(218,355,33,34,2)],40,32)
    def drape(py,px,c):
        return math.cos((px-356)/22+.011*py)*3.0*abs(c)*min(1,max(0,(py-280)/90))
    tube([(192,356,43,39,3),(205,356,78,53,4),(222,356,109,66,4),
          (245,356,139,74,4),(276,356,140,78,4),(318,356,133,81,3),
          (360,356,129,79,3),(405,356,126,76,1),(447,356,125,74,0),
          (490,356,133,78,0),(531,356,136,80,0),(561,356,137,80,2),
          (580,356,135,76,2),(597,356,130,72,1),(617,356,131,73,0),(624,356,126,71,0)],40,48,drape)
    # Folded hood follows the neck in front and tapers down between shoulder blades.
    tube([(162,355,72,45,19),(173,355,80,61,13),(187,355,87,68,12),
          (203,355,93,72,12),(221,355,86,74,17)],40,40)
    for j in range(16):
        def hood(u,v):
            width=78*(1-v)**.70+3
            px=356+u*width;py=210+80*v
            z=64+19*(1-u*u)+7*math.sin(v*math.pi)
            return ((356-px)*S,(1243-py)*S,z*S),((902-(px-356)) / PHOTO,py / PHOTO)
        for k in range(8):
            verts=[hood(u,v) for u,v in [(j/8-1,k/8),((j+1)/8-1,k/8),((j+1)/8-1,(k+1)/8),(j/8-1,(k+1)/8)]]
            mesh.quad(*(v[0] for v in verts),(255,255,255),40,[v[1] for v in verts])
    # Centre of each leg follows the stance visible in the source photograph.
    for sg in (-1,1):
        leg=41 if sg<0 else 42
        arm=45 if sg<0 else 46
        def legrow(py,dist,rx,rz,cz):return (py,356+sg*dist,rx,rz,cz)
        rows=[legrow(*r) for r in [
           (605,65,69,64,1),(632,66,72,66,1),(681,68,72,65,1),
           (733,70,69,63,2),(777,72,66,58,2),(821,74,62,55,0),(860,76,57,53,-3),
           (891,76,52,50,-5),(912,76,49,46,-5),(932,76,51,49,-2),
           (961,76,49,49,2),(995,77,48,47,6),(1028,77,45,42,6),
           (1056,77,47,43,5),(1077,77,41,37,5),(1092,77,29,27,4),(1128,77,28,27,3)]]
        correction=lambda yy: (-(12 if sg<0 else 4))*max(0,min(1,(yy-600)/480))
        tube(rows,leg,36,back_offset=correction)
        # Separate ankle and shoe volume with heel, toe box and outsole.
        rows=[legrow(*r) for r in [(1121,77,23,29,4),(1142,79,27,38,-5),
               (1167,80,30,51,-14),(1193,83,34,68,-28),(1214,85,37,77,-34),
               (1229,86,36,79,-35),(1241,86,33,75,-35)]]
        tube(rows,leg,32,back_offset=correction)
        def armrow(py,dist,rx,rz,cz):return (py,356+sg*dist,rx,rz,cz)
        rows=[armrow(*r) for r in [(229,116,15,24,0),(245,126,29,45,0),
              (268,137,36,47,0),(300,143,39,47,1),(344,149,40,46,3),
              (390,154,39,44,4),(433,160,38,43,6),(477,168,35,39,3),
              (524,174,34,37,-2),(555,179,34,35,-6),(581,182,32,33,-8),
              (599,182,26,29,-9),(627,180,24,25,-11),(637,179,22,23,-12)]]
        tube(rows,arm,32,back_offset=(-6 if sg<0 else -11))
        palm=[armrow(*r) for r in [(628,179,18,19,-12),(641,178,22,20,-13),
               (657,177,24,20,-15),(674,176,24,18,-16),(687,175,20,14,-18)]]
        tube(palm,arm,28,back_offset=(-5 if sg<0 else -10))
        # Rounded fingertips are separate below the palm, so the hand retains
        # its silhouette against the trouser leg in a side-on running pose.
        for j,end in enumerate([710,720,727,717]):
            offset=(j-1.5)*8.1;dist=176+offset
            fingers=[armrow(*r) for r in [(676,dist,5.5,10,-17),(695,dist-1,5.6,9,-16),(end-4,dist-7,4.9,7,-16),(end,dist-8,2.5,4,-16)]]
            tube(fingers,arm,12,back_offset=(-5 if sg<0 else -10))
        thumb=[armrow(*r) for r in [(654,157,6.7,10,-18),(675,154,6.5,9,-22),(693,151,5.4,8,-23),(700,152,3.2,5,-22)]]
        tube(thumb,arm,12,back_offset=(-5 if sg<0 else -10))
    mesh.write(path)
