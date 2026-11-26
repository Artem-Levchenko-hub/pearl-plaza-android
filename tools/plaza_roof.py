"""Exterior of Pearl Plaza's three mapped atrium skylights and roof plant."""
import math
from shapely.geometry import Polygon


SKYLIGHTS=('875286175','875286176','875286177')


def _skylight(mesh, shape, deck, open_south):
    # OSM also supplies intermediate, collinear nodes along the short ends.
    # Their midpoints define the ridge even when the bay is slightly skewed.
    coords=list(shape.exterior.coords)[:-1]
    x0,z0,x1,z1=shape.bounds
    along_z=(z1-z0)>(x1-x0)
    axis=1 if along_z else 0
    ordered=sorted(coords,key=lambda point:point[axis])
    start=[pt for pt in ordered if abs(pt[axis]-ordered[0][axis])<.65]
    end=[pt for pt in ordered if abs(pt[axis]-ordered[-1][axis])<.65]
    def corners(points):
        return min(points,key=lambda p:p[1-axis]),max(points,key=lambda p:p[1-axis])
    a,b=corners(start);c,d=corners(end)
    width=(math.dist(a,b)+math.dist(c,d))*.5
    length=(math.dist(a,c)+math.dist(b,d))*.5
    eave=deck+(1.10 if along_z else .83)
    rise=width*(.134 if along_z else .143)
    curb=(146,155,155);metal=(190,193,187)
    south_z=shape.bounds[3]
    for left,right in zip(shape.exterior.coords,list(shape.exterior.coords)[1:]):
        # The long lantern meets the entrance curtain wall. A second opaque
        # curb in that plane used to replace a patch of glass with grey.
        if open_south and min(left[1],right[1])>south_z-.65:
            continue
        mesh.quad((left[0],deck,left[1]),(right[0],deck,right[1]),
                  (right[0],eave,right[1]),(left[0],eave,left[1]),curb)

    def point(t,s,lift=0.):
        l=(a[0]+t*(c[0]-a[0]),a[1]+t*(c[1]-a[1]))
        r=(b[0]+t*(d[0]-b[0]),b[1]+t*(d[1]-b[1]))
        return (l[0]+(r[0]-l[0])*s,eave+rise*(1.-abs(2*s-1.))+lift,l[1]+(r[1]-l[1])*s)

    def pane(t0,t1,s0,s1,color,material=0,lift=0.):
        vertices=[point(t0,s0,lift),point(t1,s0,lift),point(t1,s1,lift),point(t0,s1,lift)]
        uvs=[(t0*length,s0*width),(t1*length,s0*width),(t1*length,s1*width),(t0*length,s1*width)]
        if not along_z:
            vertices.reverse();uvs.reverse()
        mesh.quad(*vertices,color,material,uvs)

    # The long and transverse paired pitches use the same native reflective
    # glass as the mall. Ridge and frame widths are fixed in world metres.
    for lo,hi in ((0.,.5),(.5,1.)):
        pane(0.,1.,lo,hi,(202,214,215),4)
    for t in (0.,1.):
        if open_south and t==1.:
            continue
        end=[point(t,0.),point(t,.5),point(t,1.)]
        if (t==1.)==along_z:end.reverse()
        mesh.tri(*end,curb)
    for s in (0.,.25,.5,.75,1.):
        half=(.12 if s in (0.,1.) else .075)/width
        for lo,hi in ((max(0.,s-half),s),(s,min(1.,s+half))):
            if hi>lo:pane(0.,1.,lo,hi,metal,lift=.028)
    spans=max(1,round(length/3.85))
    for i in range(spans+1):
        t=i/spans;half=.065/length
        for lo,hi in ((0.,.5),(.5,1.)):
            pane(max(0.,t-half),min(1.,t+half),lo,hi,metal,lift=.039)


def build(mesh,ways,footprint,deck):
    area=0.
    for key in SKYLIGHTS:
        shape=Polygon(ways[key][1])
        if not footprint.buffer(.20).covers(shape):
            raise ValueError('Skylight outside mapped Pearl Plaza roof: '+key)
        _skylight(mesh,shape,deck,key=='875286177')
        area+=shape.area
    # The two prominent plant banks are set back behind the north parapet.
    # Cabinet heights and access strips are estimated from the overhead view.
    for x in (-125.5,24.8):
        z=386.7
        mesh.box(x,deck,z,23.4,.29,15.5,(127,133,129))
        for dx in (-8.4,-2.8,2.8,8.4):
            mesh.box(x+dx,deck+.29,z,3.7,1.62,12.8,(166,175,175))
            for dz in (-4.15,0.,4.15):
                mesh.box(x+dx,deck+1.91,z+dz,2.56,.09,2.95,(74,89,88))
    return area
