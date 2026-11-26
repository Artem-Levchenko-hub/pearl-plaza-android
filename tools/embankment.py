"""Matisov Canal terrain. Axes in metres; the staircase counts are OSM tags.

The level differences are design estimates. GroundRelief.java mirrors this
profile so every rendered tread has a corresponding walkable floor.
"""
import math
from shapely.geometry import box, LineString
import numpy as np
import mapbox_earcut
import district_extra_matisov as pier

WEST_TOP, WEST_FOOT = -81.915, -72.418
EAST_FOOT, EAST_TOP = -25.747, -16.647
LANDING, BOTTOM, RIM = 361.314, 350.752, 362.66
WATER_LEVEL = -3.84


def unit(t):
    return min(1.,max(0.,t))


def height(x,z):
    if z<=158. or z>=RIM or x<=WEST_TOP or x>=EAST_TOP:
        return 0.
    across=min(unit((x-WEST_TOP)/(WEST_FOOT-WEST_TOP)),
               unit((EAST_TOP-x)/(EAST_TOP-EAST_FOOT)))
    if z>=360.24:
        across=math.floor(across*17+.000001)/17
    lower=unit((LANDING-z)/(LANDING-BOTTOM))
    centre=min(unit((x-WEST_FOOT)/15.8),unit((EAST_FOOT-x)/15.8))
    if -56.61<=x<=-41.55:
        lower=math.floor(lower*15+.000001)/15
    centre=pier.landing_factor(x,z,centre)
    stairs=-1.70*across-1.95*lower*centre
    grass_bank=min(unit((x-WEST_TOP)/22.8),unit((EAST_TOP-x)/22.1))
    blend=unit((341.-z)/20.)
    return (stairs*(1.-blend)+(WATER_LEVEL+.05)*grass_bank*blend)*unit((z-158.)/12.)


def drape(x,z,material):
    if material==11 and -66<x<-32 and z<351:
        return WATER_LEVEL-.016
    return height(x,z)


def terrain(mesh,scene,canal):
    def uv(x,z):
        return ((x-scene.bounds[0])/560,(z-scene.bounds[1])/480)
    def top(corners):
        mx=sum(p[0] for p in corners)*.25;mz=sum(p[2] for p in corners)*.25
        central=-56.61<mx<-41.55 and BOTTOM<mz<LANDING
        lateral=360.24<mz<RIM and (WEST_TOP<mx<WEST_FOOT or EAST_FOOT<mx<EAST_TOP)
        if central or lateral:
            run=(LANDING-BOTTOM)/15. if central else ((WEST_FOOT-WEST_TOP) if mx<WEST_FOOT else (EAST_TOP-EAST_FOOT))/17.
            def coord(x,z):
                along=x if central else z
                towards=(z-BOTTOM if central else WEST_FOOT-x if mx<WEST_FOOT else x-EAST_FOOT)/run
                centre=(mz-BOTTOM if central else WEST_FOOT-mx if mx<WEST_FOOT else mx-EAST_FOOT)/run
                row=math.floor(centre)
                return along/1.18+(row%3)*.334,towards-row
            mesh.quad(*corners,(188,186,176),24,[coord(x,z) for x,y,z in corners])
        else:
            mesh.quad(*corners,(255,255,255),1,[uv(x,z) for x,y,z in corners])
    def skirt(a,b,c,d):
        if abs(a[1]-d[1])+abs(b[1]-c[1])>.002:
            delta=max(abs(a[1]-d[1]),abs(b[1]-c[1]))
            if .075<delta<.15:
                low0,hi0=sorted((a,d),key=lambda p:p[1]);low1,hi1=sorted((b,c),key=lambda p:p[1])
                axis=0 if abs(a[0]-b[0])>abs(a[2]-b[2]) else 2
                row=round(max(hi0[1],hi1[1])/.13)
                u0=hi0[axis]/1.18+(row%3)*.334;u1=hi1[axis]/1.18+(row%3)*.334
                mesh.quad(low0,low1,hi1,hi0,(147,146,139),23,[(u0,0.),(u1,0.),(u1,1.),(u0,1.)])
                if axis==0 and -56.61<.5*(a[0]+b[0])<-41.55:
                    def nose(p,out,height):return (p[0],p[1]+height,p[2]-out)
                    mesh.quad(nose(hi0,.011,-.011),nose(hi1,.011,-.011),nose(hi1,-.002,.0008),nose(hi0,-.002,.0008),
                              (186,184,173),23,[(u0,.53),(u1,.53),(u1,.72),(u0,.72)])
            else:
                mesh.quad(a,b,c,d,(163,163,154))
    def slab(poly,base_y):
        if poly.is_empty:return
        if poly.geom_type!='Polygon':
            for part in getattr(poly,'geoms',[]): slab(part,base_y)
            return
        rings=[list(r.coords)[:-1] for r in [poly.exterior,*poly.interiors]]
        pts=np.asarray([p for r in rings for p in r],dtype=np.float64)
        idx=mapbox_earcut.triangulate_float64(pts,np.cumsum([len(r) for r in rings],dtype=np.uint32))
        for face in idx.reshape(-1,3):
            vs=[(x,base_y(x,z),z) for x,z in pts[face]]
            mesh.tri(*vs,(255,255,255),1,[uv(x,z) for x,y,z in vs])
    cutouts=canal.union(pier.LANDING)
    cut=box(WEST_TOP,scene.bounds[1],EAST_TOP,RIM)
    slab(scene.difference(cut),lambda x,z:0.)
    xs=sorted(set([*np.linspace(WEST_TOP,WEST_FOOT,18),*np.linspace(EAST_FOOT,EAST_TOP,18),
                   -64,-60.038,-60,-56.618,-56.61,-49.,-41.55,-41.547,-38,-37.297,-34,-30]))
    zs=sorted(set([scene.bounds[1],*np.arange(178,349,8),*np.linspace(BOTTOM,LANDING,16),
                   340.,345.8,350.8,358.1,360.24,RIM]))
    def side_height(x,z,mx,mz):
        return height(x+math.copysign(.00002,mx-x),z+math.copysign(.00002,mz-z))
    for x0,x1 in zip(xs,xs[1:]):
        for z0,z1 in zip(zs,zs[1:]):
            mx,mz=(x0+x1)*.5,(z0+z1)*.5
            h=lambda x,z:side_height(x,z,mx,mz)
            cell=box(x0,z0,x1,z1)
            if cutouts.intersects(cell):
                slab(cell.difference(cutouts),h)
            else:
                top([(x0,h(x0,z1),z1),(x1,h(x1,z1),z1),(x1,h(x1,z0),z0),(x0,h(x0,z0),z0)])
            for (ax,az),(bx,bz),ox,oz in [((x0,z1),(x1,z1),0,.00008),((x1,z0),(x1,z1),.00008,0)]:
                ya,yb=h(ax,az),h(bx,bz)
                outside=lambda x,z:height(x+ox+math.copysign(.00002,mx-x),z+oz+math.copysign(.00002,mz-z))
                skirt((ax,ya,az),(bx,yb,bz),(bx,outside(bx,bz),bz),(ax,outside(ax,az),az))
    for a,b in zip(canal.exterior.coords,list(canal.exterior.coords)[1:]):
        if pier.LANDING.covers(LineString((a,b))):
            continue
        length=math.dist(a,b)
        count=max(1,math.ceil(length/4))
        for i in range(count):
            def p(t):
                x=a[0]+(b[0]-a[0])*t;z=a[1]+(b[1]-a[1])*t
                return x,height(x,z),z
            u,v=p(i/count),p((i+1)/count)
            mesh.quad(u,v,(v[0],WATER_LEVEL-.07,v[2]),(u[0],WATER_LEVEL-.07,u[2]),(120,125,108))


def distant_canal(mesh,full_canal,north_edge):
    """Continue the mapped open water behind the extent of the pedestrian map."""
    remote=full_canal.intersection(box(-85,-95,-15,north_edge))
    mesh.slab(remote,WATER_LEVEL,(72,112,113),11)
    def shoreline(z):
        cut=full_canal.intersection(LineString([(-85,z),(-15,z)]))
        return cut.bounds[0],cut.bounds[2]
    def bankquad(x0,x1,z0,z1,outer):
        low0,low1=(x0,WATER_LEVEL+.045,z0),(x1,WATER_LEVEL+.045,z1)
        high0,high1=(outer,0,z0),(outer,0,z1)
        corners=[low0,high0,high1,low1]
        mesh.quad(*corners,(133,152,88),20,[(x/4,z/4) for x,y,z in corners])
        end=-340 if outer<WEST_FOOT else 220
        corners=[high0,(end,0,z0),(end,0,z1),high1]
        mesh.quad(*corners,(133,152,88),20,[(x/4,z/4) for x,y,z in corners])
    stations=sorted({-95.,north_edge,*[p[1] for p in remote.exterior.coords]})
    for near,far in zip(stations,stations[1:]):
        a,b=shoreline(near+.0001);c,d=shoreline(far-.0001)
        bankquad(a,c,near,far,WEST_TOP)
        bankquad(b,d,near,far,EAST_TOP)
