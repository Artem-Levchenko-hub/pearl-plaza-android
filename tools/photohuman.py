"""A metre-scale, continuously skinned character with registered front/back photography."""
import math
from pathlib import Path
from geometry import Mesh
from hero_lod import build_lod

PHOTO=1254.
S=1.82/(1243-16)


def build_avatar(path):
    mesh=Mesh(False)
    # Profiles are anatomical cross-sections in the front reference. Positive depth
    # points towards the character's back. Back projection is registered separately.
    def tube(rows,bone,segments=32,shape=None,back_offset=0,back_y=0,uv_map=None):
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
            if uv_map:
                tx,by=uv_map(py,tx,bx,front)
                return pt,(tx/PHOTO*.5,by/PHOTO)
            return pt,((tx if front else bx)/PHOTO*.5,(py if front else by)/PHOTO)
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
    from photohead import append_head
    from prepare_human import prepare_hero
    from portrait_hair import append_strands
    append_head(mesh,S)
    texture=Path(path).with_name('human.jpg')
    prepare_hero(texture)
    append_strands(mesh,S,texture)
    # The side sleeve seam used the photographed silhouette as a UV boundary.
    # The back-view arm differs a few pixels from that projection, so some
    # vertices sampled grey studio background. Keep sleeve UVs on cloth with a
    # filtering margin; the actual sleeve geometry and the body UVs stay intact.
    import numpy as np
    from PIL import Image
    sleeve_photo=np.asarray(Image.open(Path(__file__).resolve().parent/'hero/body-sheet.png')
                            .convert('RGB').resize((1254,1254),Image.Resampling.LANCZOS))
    cloth=np.max(sleeve_photo,axis=2)<85
    cloth=np.minimum.reduce([np.roll(cloth,k,axis=1) for k in range(-6,7)])
    cloth=np.minimum.reduce([np.roll(cloth,k,axis=0) for k in range(-2,3)])
    def sleeve_uv(py,tx,bx,front):
        x=tx if front else bx
        # The photographed cuff ends above the authored hand attachment. Reuse
        # its final cloth row rather than jumping across to the trouser island.
        texture_y=min(py,615.)
        row=int(max(0,min(1253,round(texture_y))))
        start,end=(0,627) if front else (627,1254)
        candidates=np.flatnonzero(cloth[row,start:end])+start
        if len(candidates):
            # Below the armpit, sleeves and torso are separate photo islands.
            # Select the same sleeve throughout a quad, including its inner edge.
            runs=np.split(candidates,np.flatnonzero(np.diff(candidates)>1)+1)
            runs=[run for run in runs if len(run)>=7]
            if runs:
                right=(tx>356) if front else (tx<356)
                run=runs[-1] if right else runs[0]
                x=float(np.clip(x,run[0],run[-1]))
        return x,texture_y
    def drape(py,px,c):
        return math.cos((px-356)/22+.011*py)*3.0*abs(c)*min(1,max(0,(py-280)/90))
    tube([(192,356,43,39,3),(205,356,78,53,4),(222,356,109,66,4),
          (245,356,139,74,4),(276,356,140,78,4),(318,356,133,81,3),
          (360,356,129,79,3),(405,356,126,76,1),(447,356,125,74,0),
          (490,356,133,78,0),(531,356,136,80,0),(561,356,137,80,2),
          (580,356,135,76,2),(597,356,130,72,1),(617,356,131,73,0),(624,356,126,71,0)],40,48,drape)
    # Folded hood follows the neck in front and tapers down between shoulder blades.
    # Drop the opening down the throat in front while retaining the raised rear
    # collar. The inner rolled edge closes the visible gap onto the neck.
    collar = [(35,33,9,-2,0.),(46,41,10,-4,0.),(56,50,11,-5,0.),
              (69,59,12,-3,.12),(80,65,13,1,.47),
              (89,65,12,5,.84),(88,56,8,7,1.)]
    def collar_point(ring, angle, front):
        rx,rz,cz,drop,blend = ring
        sine,cosine = math.sin(angle),math.cos(angle)
        opening = 184+9*cosine+19*max(0,cosine)**2
        py = opening*(1-blend)+(229+2*cosine)*blend+drop
        px = 355+rx*sine
        position = ((356-px)*S,(1243-py)*S,(cz-rz*cosine)*S)
        if front:
            tx = 355+rx*sine*.85
            ty = 238+blend*19-26*abs(sine)
        else:
            tx = 902-rx*sine*.85
            ty = 193+blend*24+8*abs(sine)
        return position,(tx/PHOTO*.5,ty/PHOTO)
    for upper,lower in zip(collar,collar[1:]):
        for i in range(64):
            a = i*math.tau/64-math.pi
            b = a+math.tau/64
            front = math.cos((a+b)/2)>=0
            corners = [collar_point(ring,angle,front) for ring,angle in
                       [(lower,a),(lower,b),(upper,b),(upper,a)]]
            mesh.quad(*(p for p,_ in corners),(255,255,255),40,[uv for _,uv in corners])
    for j in range(16):
        def hood(u,v):
            width=78*(1-v)**.70+3
            px=356+u*width;py=210+80*v
            z=64+19*(1-u*u)+7*math.sin(v*math.pi)
            return ((356-px)*S,(1243-py)*S,z*S),((902-(px-356)) / PHOTO*.5,py / PHOTO)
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
        tube(rows,arm,32,back_offset=(-6 if sg<0 else -11),uv_map=sleeve_uv)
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
    build_lod(path)


if __name__ == '__main__':
    import argparse
    parser=argparse.ArgumentParser(description='Bake just the animated hero mesh and photographic atlas.')
    parser.add_argument('output',nargs='?',type=Path,
                        default=Path(__file__).resolve().parents[1]/'app/src/main/assets/hero.bin')
    build_avatar(parser.parse_args().output)
