"""Matisov Canal terrain and the promenade behind Pearl Plaza.

© OpenStreetMap contributors (ODbL). The walkways follow ways 440700688,
440700683, 1005045211, 244699290, 440700684 and 440700687. The retaining
walls are mapped as ways 244699291, 1002995433 and 1002995434.

The view north from the pier shows the open slopes and narrow stone edge:
https://commons.wikimedia.org/wiki/File:Вид_на_Матисов_канал.jpg
The view down the stairs shows ash-grey slabs and an open pier:
https://pikabu.ru/story/matisov_kanal_sanktpeterburg_9627890
The photo looking back at the mall shows the pale upper wall and reeds:
https://www.malls.ru/upload/iblock/4b3/fs37hmh5vf126zff1lzam020b57c6vpb/download_1_.jpeg

Pavement widths, stone courses, reed locations and heights are estimates.
GroundRelief.java mirrors the elevation profile used for the terrain below.
"""
import math
import random
from shapely.geometry import box, LineString, Point, Polygon
from shapely.ops import unary_union
from shapely.prepared import prep
import numpy as np
import mapbox_earcut
import district_extra_matisov as pier
from matisov_detail import concrete_riser

WEST_TOP, WEST_FOOT = -81.915, -72.418
EAST_FOOT, EAST_TOP = -25.747, -16.647
LANDING, BOTTOM, RIM = 361.314, 350.752, 362.66
CANAL_WAY_ID = '72064245'
WATER_LEVEL = -3.84
WEST_WALK_ID = '440700688'
WALK_WIDTH = 2.10
WALK_STONE = (184, 178, 161)
COPING_WIDTH = .20

# The mapped paths sit halfway up the banks. Coordinates use bake.local.
WEST_WALK = ((-72.648,129.837),(-72.435,226.575),(-72.430,302.824),
             (-72.474,306.935),(-72.469,312.037),(-72.424,358.061),(-72.418,361.247))
EAST_WALK = ((-25.131,130.561),(-25.086,237.370),(-25.080,252.912),
             (-26.155,303.960),(-26.026,307.993),(-26.088,313.196),
             (-25.780,358.127),(-25.747,361.369))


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


def drape(x,z,_material):
    return height(x,z)


def _triangles(poly):
    if poly.is_empty:
        return
    if poly.geom_type != 'Polygon':
        for part in getattr(poly,'geoms',()):
            yield from _triangles(part)
        return
    rings = [list(r.coords)[:-1] for r in [poly.exterior,*poly.interiors]]
    points = np.asarray([p for ring in rings for p in ring],dtype=np.float64)
    ends = np.cumsum([len(ring) for ring in rings],dtype=np.uint32)
    faces = mapbox_earcut.triangulate_float64(points,ends).reshape(-1,3)
    # Clipping can produce slivers whose vertices coincide once Mesh packs
    # their positions as floats. Discard those faces without moving edges.
    packed = points.astype(np.float32).astype(np.float64)[faces]
    first = packed[:,1]-packed[:,0]
    second = packed[:,2]-packed[:,0]
    area = first[:,0]*second[:,1]-first[:,1]*second[:,0]
    for ids in faces[area != 0.]:
        yield points[ids]


def _stone_repeat_offset(first, last):
    # Five mortar repeats match nine grain repeats in the GLES stone material.
    # Subtract whole groups before mediump interpolation loses their fractions.
    return 5. * round((first + last) / 10.)


def promenade_uv(line, x, z, origin_z):
    # Keep whole repeats of both the slab joints and the grain across tiles.
    origin = 5. * math.floor(origin_z / (.72 * 5.))
    center = line.interpolate(line.project(Point(x, z)))
    return (z / .72 - origin, .5 + (x - center.x) / WALK_WIDTH)


def _stone_band(mesh,a,b,lo,hi,color):
    # Keep stone UVs local to the strip for mediump precision on GLES 2.
    u0,u1 = [(z+.30*x)/1.22 for x,z in (a,b)]
    period = 5.*math.floor(min(u0,u1)/5.)
    u0,u1 = u0-period,u1-period
    mesh.quad((a[0],hi[0],a[1]),(b[0],hi[1],b[1]),
              (b[0],lo[1],b[1]),(a[0],lo[0],a[1]),color,23,
              [(u0,.91),(u1,.91),(u1,.10),(u0,.10)])


def _shore_faces(mesh,edge,sample):
    for line in getattr(edge,'geoms',(edge,)):
        if line.geom_type != 'LineString':
            continue
        for a,b in zip(line.coords,list(line.coords)[1:]):
            if math.dist(a,b) < .002:
                continue
            bank = (sample(*a),sample(*b))
            base = (WATER_LEVEL-.07,)*2
            if max(bank) < WATER_LEVEL+.17:
                _stone_band(mesh,a,b,base,bank,(118,126,110))
                continue
            damp = tuple(min(y - .018, WATER_LEVEL + .105) for y in bank)
            underside = tuple(y - min(.065, (y - lower) * .30) for y, lower in zip(bank, damp))
            _stone_band(mesh, a, b, base, damp, (101, 113, 98))
            _stone_band(mesh, a, b, damp, underside, (157, 157, 145))
            _stone_band(mesh, a, b, underside, bank, (187, 187, 177))


def _reeds(mesh,canal):
    rng = random.Random(72064245)
    # Irregular water-side clumps. Each blade has a broad base and a bent tip.
    for western,stations in (
        (True,(191.3,223.1,251.6,280.7,312.4,323.6,329.4,338.2,343.1)),
        (False,(204.6,239.1,272.3,290.1,306.9,322.,335.6,342.5)),
    ):
        direction = 1. if western else -1.
        for z in stations:
            section = canal.intersection(LineString([(WEST_TOP,z),(EAST_TOP,z)]))
            if section.is_empty:
                continue
            edge_x = section.bounds[0 if western else 2]
            for blade in range(rng.randrange(6,10)):
                x = edge_x + direction*rng.uniform(.13,.39)
                zz = z + rng.uniform(-.39,.39)
                y = WATER_LEVEL-.035
                rise = rng.uniform(.32,.64)
                angle = rng.uniform(0.,math.tau)
                width = rng.uniform(.009,.019)
                dx,dz = math.cos(angle)*width,math.sin(angle)*width
                sway = rng.uniform(-.09,.09)
                mx,my,mz = x+direction*.04,y+rise*.64,zz+sway*.3
                a,b = (mx-dx*.64,my,mz-dz*.64),(mx+dx*.64,my,mz+dz*.64)
                mesh.quad((x-dx,y,zz-dz),(x+dx,y,zz+dz),b,a,(73,97,53))
                tip = (mx+direction*.07,y+rise,zz+sway)
                color = (134,142,79) if blade%4 == 0 else (100,126,66)
                mesh.tri(a,b,tip,color)


def terrain(mesh,scene,canal):
    cutouts = canal.union(pier.LANDING)
    cut = box(WEST_TOP,scene.bounds[1],EAST_TOP,RIM)
    shore = canal.boundary.difference(pier.LANDING).difference(scene.boundary)
    walks = [LineString(points) for points in (WEST_WALK,EAST_WALK)]
    walkway = unary_union([line.buffer(WALK_WIDTH/2,cap_style='flat',join_style='mitre')
                           for line in walks])
    coping = canal.buffer(COPING_WIDTH,join_style='mitre').difference(cutouts)
    walkway = walkway.difference(coping)
    paving = coping.union(walkway)
    paving_cut = prep(paving)
    stair_join = prep(box(-56.61, pier.LANDING.bounds[1], -41.55, BOTTOM)
                      .difference(cutouts).buffer(1.e-8))
    west, east = pier.BACK_WEST, pier.BACK_EAST

    def uv(x,z):
        return ((x-scene.bounds[0])/560,(z-scene.bounds[1])/480)

    def ground(corners):
        footprint = Polygon([(x,z) for x,y,z in corners])
        emit = mesh.quad if len(corners) == 4 else mesh.tri
        if stair_join.covers(footprint):
            # Continue the grey slabs across the dry strip below the last tread.
            along = [x / 1.18 for x, _, _ in corners]
            period = _stone_repeat_offset(min(along), max(along))
            coords = []
            for (x, _, z), u in zip(corners, along):
                edge = west[1] + (east[1] - west[1]) * (x - west[0]) / (east[0] - west[0])
                coords.append((u - period, .055 + .885 * (z - edge) / (BOTTOM - edge)))
            emit(*corners, (181, 179, 174), 24, coords)
            return
        if not paving_cut.intersects(footprint) or footprint.area < 1.e-8:
            emit(*corners,(255,255,255),1,[uv(x,z) for x,y,z in corners])
            return

        # Cut the material into the original triangles to keep their elevation
        # and keep coplanar faces from competing at foot and wheel level.
        if len(corners) == 4:
            ya,yb,yc,yd = (p[1] for p in corners)
            if abs(ya+yc-yb-yd) > 1.e-7:
                ground(corners[:3])
                ground([corners[i] for i in (0,2,3)])
                return
        a,b,c = np.asarray(corners[:3])
        nx,ny,nz = np.cross(b-a,c-a)

        def draw(poly,color,material,coords):
            for face in _triangles(poly):
                # Earcut winds counter-clockwise in X/Z, so reverse the
                # stone surfaces and preserve the existing ground winding.
                if material == 24 or ny > 0.:
                    face = face[::-1]
                points = [(x,a[1]-(nx*(x-a[0])+nz*(z-a[2]))/ny,z) for x,z in face]
                mesh.tri(*points,color,material,[coords(x,z) for x,z in face])

        s0 = 5.*math.floor((a[2]+.30*a[0])/(1.22*5.))

        def stone(x,z):
            return ((z+.30*x)/1.22-s0,shore.distance(Point(x,z))/COPING_WIDTH)

        def walk(x,z):
            return promenade_uv(walks[0 if x < -49. else 1], x, z, a[2])

        draw(footprint.difference(paving),(255,255,255),1,uv)
        draw(footprint.intersection(coping),(154,154,141),24,stone)
        draw(footprint.intersection(walkway),WALK_STONE,24,walk)

    def top(corners):
        mx=sum(p[0] for p in corners)*.25;mz=sum(p[2] for p in corners)*.25
        central=-56.61<mx<-41.55 and BOTTOM<mz<LANDING
        lateral=360.24<mz<RIM and (WEST_TOP<mx<WEST_FOOT or EAST_FOOT<mx<EAST_TOP)
        if central or lateral:
            run=(LANDING-BOTTOM)/15. if central else ((WEST_FOOT-WEST_TOP) if mx<WEST_FOOT else (EAST_TOP-EAST_FOOT))/17.
            centre=(mz-BOTTOM if central else WEST_FOOT-mx if mx<WEST_FOOT else mx-EAST_FOOT)/run
            row=math.floor(centre)
            stagger=(row%3)*.334
            along_axis=0 if central else 2
            u=[p[along_axis]/1.18+stagger for p in corners]
            period=_stone_repeat_offset(min(u),max(u))

            def coord(p,along):
                x,_,z=p
                towards=(z-BOTTOM if central else WEST_FOOT-x if mx<WEST_FOOT else x-EAST_FOOT)/run
                return along-period,towards-row

            mesh.quad(*corners,(188,186,176),24,[coord(p,along) for p,along in zip(corners,u)])
        else:
            ground(corners)
    def skirt(a,b,c,d):
        if abs(a[1]-d[1])+abs(b[1]-c[1])>.002:
            delta=max(abs(a[1]-d[1]),abs(b[1]-c[1]))
            if a[2] == b[2] == RIM:
                ends = ((a[0],a[2]),(b[0],b[2]))
                low = (min(a[1],d[1]),min(b[1],c[1]))
                high = (max(a[1],d[1]),max(b[1],c[1]))
                # Painted retaining face with a shallow shadow under the cap.
                cap = tuple(y - min(.075, (y - x) * .28) for x, y in zip(low, high))
                for bottom, top, color in ((low, cap, (238, 239, 232)),
                                           (cap, high, (206, 209, 201))):
                    face = [(x, y, z) for (x, z), y in zip(ends, top)]
                    base = [(x, y, z) for (x, z), y in zip(ends, bottom)]
                    if top[0] > bottom[0]:
                        mesh.tri(face[0], face[1], base[0], color)
                    if top[1] > bottom[1]:
                        mesh.tri(face[1], base[1], base[0], color)
            elif .075<delta<.15:
                low0,hi0=sorted((a,d),key=lambda p:p[1]);low1,hi1=sorted((b,c),key=lambda p:p[1])
                axis=0 if abs(a[0]-b[0])>abs(a[2]-b[2]) else 2
                row=round(max(hi0[1],hi1[1])/.13)
                u0=hi0[axis]/1.18+(row%3)*.334;u1=hi1[axis]/1.18+(row%3)*.334
                period = _stone_repeat_offset(u0, u1)
                u0, u1 = u0-period, u1-period
                lateral = (axis == 2 and min(a[2], b[2]) >= 360.24
                           and (WEST_TOP < a[0] <= WEST_FOOT or EAST_FOOT <= a[0] < EAST_TOP))
                if lateral:
                    concrete_riser(mesh, (low0, low1), (hi0, hi1), (u0, u1))
                else:
                    mesh.quad(low0,low1,hi1,hi0,(147,146,139),23,[(u0,0.),(u1,0.),(u1,1.),(u0,1.)])
                if axis==0 and -56.61<.5*(a[0]+b[0])<-41.55:
                    def nose(p,out,height):return (p[0],p[1]+height,p[2]-out)
                    mesh.quad(nose(hi0,.011,-.011),nose(hi1,.011,-.011),nose(hi1,-.002,.0008),nose(hi0,-.002,.0008),
                              (186,184,173),23,[(u0,.53),(u1,.53),(u1,.72),(u0,.72)])
            else:
                mesh.quad(a,b,c,d,(163,163,154))
    for face in _triangles(scene.difference(cut)):
        mesh.tri(*[(x,0.,z) for x,z in face],(255,255,255),1,[uv(x,z) for x,z in face])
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
                dry = cell.difference(cutouts)
                for face in _triangles(dry):
                    ground([(x,h(x,z),z) for x,z in face])
                if not dry.is_empty:
                    _shore_faces(mesh,shore.intersection(cell),h)
            else:
                top([(x0,h(x0,z1),z1),(x1,h(x1,z1),z1),(x1,h(x1,z0),z0),(x0,h(x0,z0),z0)])
            for (ax,az),(bx,bz),ox,oz in [((x0,z1),(x1,z1),0,.00008),((x1,z0),(x1,z1),.00008,0)]:
                ya,yb=h(ax,az),h(bx,bz)
                outside=lambda x,z:height(x+ox+math.copysign(.00002,mx-x),z+oz+math.copysign(.00002,mz-z))
                skirt((ax,ya,az),(bx,yb,bz),(bx,outside(bx,bz),bz),(ax,outside(ax,az),az))
    _reeds(mesh,canal)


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
