"""Surveyed exterior parking, metric bay paint and CC0 Toolbench vehicles.

Only parking polygons and individually mapped car spaces authorize placement.
Mapped circulation, pedestrian routes and accessible/reserved bays stay open.
"""
import math
import random
import zlib
from collections import Counter

from shapely import affinity
from shapely.geometry import LineString, Point, Polygon, box
from shapely.ops import nearest_points, unary_union

import embankment
import parked_cars


FOOTWAYS=frozenset(('footway','path','pedestrian','steps','cycleway','bridleway'))
MAX_CARS=180
MAX_DETAILED=12


def _parts(shape,kind='Polygon'):
    if shape.is_empty:
        return
    if shape.geom_type==kind:
        yield shape
    else:
        for child in getattr(shape,'geoms',()):
            yield from _parts(child,kind)


def _surface(tags):
    return (tags.get('parking') not in ('underground','multi-storey','rooftop')
            and tags.get('location') not in ('underground','roof')
            and tags.get('access')!='no' and tags.get('level','0') in ('0','0.0','ground'))


def _reserved(tags):
    return (tags.get('parking_space') not in (None,'yes','normal','car')
            or tags.get('disabled') in ('yes','designated')
            or tags.get('wheelchair')=='designated'
            or tags.get('emergency') in ('yes','designated'))


def _rectangle(x,z,width,length,angle):
    co,si=math.cos(angle),math.sin(angle)
    return Polygon([(x+co*a-si*b,z+si*a+co*b) for a,b in
                    ((-width/2,-length/2),(width/2,-length/2),(width/2,length/2),(-width/2,length/2))])


def _long_axis(p):
    coords=list(p.minimum_rotated_rectangle.exterior.coords)
    edges=list(zip(coords,coords[1:]))
    a,b=max(edges,key=lambda edge:math.dist(*edge))
    return math.atan2(b[1]-a[1],b[0]-a[0]),math.dist(a,b),min(math.dist(*edge) for edge in edges)


def _plan(areas,roads,points,outer):
    motor=unary_union([l.buffer(w/2+.5,quad_segs=2) for t,l,w,_ in roads if t['highway'] not in FOOTWAYS])
    foot=unary_union([l.buffer(w/2+.55,quad_segs=2) for t,l,w,_ in roads if t['highway'] in FOOTWAYS])
    exclusions=[motor,foot]
    for t,p,_ in areas:
        if (t.get('building') not in (None,'no','roof') or t.get('building:part') not in (None,'no','roof')
                or t.get('natural') in ('water','wood','scrub','grassland','wetland')
                or t.get('landuse') in ('grass','forest','meadow')
                or t.get('leisure') in ('pitch','playground','garden','park')):
            exclusions.append(p.buffer(.45))
    exclusions += [Point(pos).buffer(2.8 if t.get('entrance') else 4.) for t,pos,_ in points
                   if t.get('entrance') not in (None,'no') or t.get('amenity')=='parking_entrance'
                   or t.get('emergency') in ('fire_hydrant','fire_service_inlet','yes')]
    exclusions += [Point(pos).buffer(1.25 if t.get('amenity')=='bench' else .6) for t,pos,_ in points
                   if t.get('highway')=='street_lamp' or t.get('amenity') in ('bench','waste_basket','bicycle_parking')]
    clear=unary_union(exclusions)
    individual=[]
    for t,p,key in areas:
        if t.get('amenity')!='parking_space' or not _surface(t) or not outer.covers(p):
            continue
        tangent,length,width=_long_axis(p)
        if not (3.6<=length<=9. and 1.95<=width<=5.5):
            continue
        center=p.centroid
        angle=tangent-math.pi/2
        reserved=_reserved(t)
        if not reserved and clear.intersects(p.buffer(-.06)):
            continue
        individual.append((p,center.x,center.y,angle,reserved,str(key)))
    space_mask=unary_union([p.buffer(.18) for p,*_ in individual])
    bays=list(individual)
    taken=[]
    for t,p,key in areas:
        if t.get('amenity')!='parking' or not _surface(t):
            continue
        free=p.intersection(outer).buffer(-.10).difference(clear).difference(space_mask)
        if taken:
            free=free.difference(unary_union(taken))
        taken.append(p)
        for piece in _parts(free):
            if piece.area<15:
                continue
            angle,_,_=_long_axis(piece)
            cx,cz=piece.centroid.coords[0]
            aligned=affinity.rotate(piece,-math.degrees(angle),origin=(cx,cz))
            x0,z0,x1,z1=aligned.bounds
            depth=z1-z0
            if depth<5.25:
                continue
            rows=[(z0+z1)/2] if depth<16.9 else [z0+2.75,z1-2.75]
            columns=max(0,int((x1-x0)/2.7))
            start=(x0+x1)/2-(columns-1)*1.35
            for row,zz in enumerate(rows):
                for col in range(columns):
                    xx=start+col*2.7
                    q=affinity.rotate(Point(xx,zz),math.degrees(angle),origin=(cx,cz))
                    bay=_rectangle(q.x,q.y,2.62,5.3,angle)
                    if not piece.covers(bay):
                        continue
                    bays.append((bay,q.x,q.y,angle,False,f'{key}:{row}:{col}:{round(cx)}:{round(cz)}'))
    return bays,motor,clear


def _mark(m,bay,x,z,angle,reserved,motor,seen):
    coords=list(bay.minimum_rotated_rectangle.exterior.coords)
    # The nearest aisle determines the open end; keep the two long sides and
    # the back line, including where a row follows a diagonal OSM footprint.
    facing=nearest_points(Point(x,z),motor)[1] if not motor.is_empty else Point(x,z+10.)
    edges=list(zip(coords,coords[1:]))
    short=sorted(range(4),key=lambda i:math.dist(*edges[i]))[:2]
    opening=min(short,key=lambda i:LineString(edges[i]).distance(facing))
    count=0
    for i,(a,b) in enumerate(edges):
        if i==opening and not reserved:
            continue
        ident=tuple(sorted((tuple(round(c,3) for c in a),tuple(round(c,3) for c in b))))
        if ident in seen:
            continue
        seen.add(ident)
        stripe=LineString([a,b]).buffer(.055,cap_style='flat')
        for p in _parts(stripe):
            m.slab(p,.028,(108,156,179) if reserved else (214,216,198))
        count+=1
    return count


def place_car(m,bay,x,z,angle,key,clear,block,detailed):
    rng=random.Random(zlib.crc32(str(key).encode('utf8')))
    name=rng.choices(parked_cars.MODELS,(39,34,24,3))[0]
    triangles,colors,x0,x1,z0,z1=parked_cars.read_model(name,detailed)
    angle+=rng.choice((0.,math.pi))+rng.uniform(-.012,.012)
    x+=rng.uniform(-.025,.025)
    z+=rng.uniform(-.035,.035)
    co,si=math.cos(angle),math.sin(angle)
    hull=Polygon([(x+co*a-si*b,z+si*a+co*b) for a,b in ((x0,z0),(x1,z0),(x1,z1),(x0,z1))])
    if not bay.buffer(-.025).covers(hull) or clear.intersects(hull):
        return None
    y=embankment.height(x,z) if 158.<z<=170.001 else 0.
    for p in _parts(hull.buffer(.10,join_style='mitre')):
        m.slab(p,y+.012,(66,74,68),38,lambda x,z:(3.,0.))
    paint=rng.choice(parked_cars.PAINTS)
    height=0.
    for face,(nx,ny,nz),material in triangles:
        vertices=[(x+co*a-si*c,y+b,z+si*a+co*c) for a,b,c in face]
        height=max(height,max(b for _,b,_ in face))
        kind={'Paint':26,'Glass':27,'Mirror':27}.get(material,0)
        uv=(math.atan2(si*nx+co*nz,co*nx-si*nz),ny)
        m.tri(*vertices,paint if material=='Paint' else colors[material],kind,[uv]*3)
    block(hull,height,step=False)
    return name,len(triangles)


def build(m,areas,roads,points,outer,block):
    """Return a deterministic parking profile; append only exterior geometry."""
    bays,motor,clear=_plan(areas,roads,points,outer)
    stats={'stalls':len(bays),'reserved_stalls':sum(reserved for _,_,_,_,reserved,_ in bays),
           'stall_markings':0,'cars':0,'detailed_cars':0,'vehicle_triangles':0,'models':{}}
    seen=set()
    models=Counter()
    for bay,x,z,angle,reserved,key in bays:
        stats['stall_markings']+=_mark(m,bay,x,z,angle,reserved,motor,seen)
    # Stable shuffling spreads a capped fleet across the entire district.
    candidates=sorted((bay for bay in bays if not bay[4]),key=lambda bay:zlib.crc32(bay[5].encode('utf8')))
    central=box(-340,170,220,650)
    for bay,x,z,angle,_,key in candidates:
        if stats['cars']>=MAX_CARS:
            break
        rng=random.Random(zlib.crc32((key+':occupied').encode('utf8')))
        if rng.random()>.47:
            continue
        detailed=stats['detailed_cars']<MAX_DETAILED and central.distance(Point(x,z))<32
        placed=place_car(m,bay,x,z,angle,key,clear,block,detailed)
        if placed is None:
            continue
        name,triangles=placed
        models[name]+=1
        stats['cars']+=1
        stats['detailed_cars']+=bool(detailed)
        stats['vehicle_triangles']+=triangles
    stats['models']=dict(models)
    return stats
