"""Bake long sun shadows from the same foliage cutouts used by GLES."""
import math
import numpy as np
from PIL import Image, ImageChops


class CanopyShadows:
    def __init__(self,atlas):
        self.leaves=Image.open(atlas).getchannel('A').crop((0,0,512,512)).resize((96,96),Image.Resampling.LANCZOS)

    def draw(self,shadow,pix,x,z,height):
        # The vertical card projects along the same world sun vector as the hero.
        dx,dz=.59*height,-.41*height
        lateral=(.57*height*.39,.82*height*.39)
        a=pix(x-lateral[0],z-lateral[1]);b=pix(x+lateral[0],z+lateral[1])
        c=pix(x-lateral[0]+dx,z-lateral[1]+dz)
        d=(b[0]+c[0]-a[0],b[1]+c[1]-a[1])
        l=max(0,min(t[0] for t in (a,b,c,d))-1);u=max(0,min(t[1] for t in (a,b,c,d))-1)
        r=min(shadow.width,max(t[0] for t in (a,b,c,d))+2);v=min(shadow.height,max(t[1] for t in (a,b,c,d))+2)
        if r<=l or v<=u:return
        mat=np.array(((b[0]-a[0], c[0]-a[0]), (b[1]-a[1], c[1]-a[1])),float)
        if abs(np.linalg.det(mat))<1:return
        inv=np.linalg.inv(mat);offset=inv@np.asarray([l-a[0],u-a[1]])
        warp=(95*inv[0,0],95*inv[0,1],95*offset[0],-95*inv[1,0],-95*inv[1,1],95*(1-offset[1]))
        patch=self.leaves.transform((r-l,v-u),Image.Transform.AFFINE,warp,Image.Resampling.BILINEAR).point(lambda k:k*.41)
        shadow.paste(ImageChops.lighter(shadow.crop((l,u,r,v)),patch),(l,u))


def lamp(m,x,z,long_arm,block,shade,direction=None):
    from shapely.geometry import Point,LineString
    height=7.4 if long_arm else 5.2
    reach=1.8 if long_arm else .81
    m.rings([(x,.01,z,.15,.15),(x,.20,z,.15,.15),(x,.37,z,.104,.104),
             (x,height*.79,z,.071,.071)],(112,122,122),n=8)
    axis=(1 if x<0 else -1) if direction is None else direction
    levels=[]
    for j in range(9):
        t=j/8
        levels.append((x+axis*reach*t*t,height*(.79+.21*math.sin(t*math.pi*.5)),
                       z+.15*t,.071-.027*t,.071-.027*t))
    m.rings(levels,(135,144,143),n=7)
    ex,ey,ez,_,_=levels[-1]
    m.rings([(ex,ey-.115,ez,.28,.106),(ex,ey-.046,ez,.33,.14),(ex,ey+.046,ez,.24,.11),(ex,ey+.079,ez,.035,.021)],
            (99,109,114),n=12)
    m.box(ex,ey-.132,ez,.42,.022,.174,(212,211,189))
    shade(LineString([(x,z),(ex+height*.59,ez-height*.41)]).buffer(.07),68)
    block(Point(x,z).buffer(.13,quad_segs=4))
