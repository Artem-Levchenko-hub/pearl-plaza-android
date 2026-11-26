"""Lightweight OSM scenery beyond the movement polygon.

This module never registers collisions or changes the navigation map. Explicit
OSM extract bounds limit its ground coverage; complete source building outlines
are retained so a neighbouring roof is never sliced at the scenery edge.
"""
import math

from shapely.geometry import LineString,MultiPoint,Point,Polygon,box
from shapely.ops import unary_union

import outer_district as district


def _coverage(xml,local):
    bounds=xml.find('bounds')
    if bounds is not None:
        corners=[local(float(bounds.get(lon)),float(bounds.get(lat)))
                 for lon in ('minlon','maxlon') for lat in ('minlat','maxlat')]
        return box(min(x for x,_ in corners),min(z for _,z in corners),
                   max(x for x,_ in corners),max(z for _,z in corners))
    return MultiPoint([local(float(n.get('lon')),float(n.get('lat'))) for n in xml.findall('node')]).convex_hull


def build(m,xml,local,boundary,old_skyline,*,core=None,margin=300.):
    """Append source-backed surroundings; return their mesh/feature profile.

    Hook before Mesh.write: build(m,xml,local,boundary,skyline,core=scene).
    `core` excludes any original central terrain extending past the play edge.
    """
    stats={'buildings':0,'building_parts':0,'road_segments':0,'water_m2':0.,'ground_m2':0.,'triangles':0}
    coverage=_coverage(xml,local)
    region=boundary.buffer(margin,join_style='mitre').intersection(coverage)
    existing=boundary if core is None else boundary.union(core)
    ring=region.difference(existing)
    if ring.area<.1:
        return stats
    before=sum(len(buf)//72 for buf in m.parts.values())
    areas,roads,_=district.read_features(xml,local,region)
    water,decks=district.water_mask(areas,roads,region)
    parents=[(t,p,k) for t,p,k in areas if t.get('building') not in (None,'no','roof')
             and t.get('location')!='underground' and not t.get('building:part')]
    prebaked=unary_union([p for _,p,_ in parents if p.intersects(boundary) or p.intersects(old_skyline)])
    masks=[]
    for t,p,key in areas:
        part=t.get('building:part') not in (None,'no','roof','carport')
        building=t.get('building') not in (None,'no','roof')
        if not (part or building) or t.get('location')=='underground':
            continue
        masks.append(p)
        if (not p.intersects(ring) or p.intersects(boundary) or p.intersects(old_skyline)
                or part and prebaked.covers(p.representative_point())):
            continue
        inherited=None
        if part and not {'height','building:levels'}.intersection(t):
            owners=[(tt,pp) for tt,pp,_ in parents if pp.covers(p.representative_point())]
            if owners:
                inherited=district._building_height(min(owners,key=lambda item:item[1].area)[0])[1]
        base,eave=district._building_height(t,inherited)
        housing=t.get('building') in ('apartments','residential') or t.get('building:part')=='apartments'
        color=district._color(t.get('building:colour'),(201,193,169) if housing else (195,190,172))
        shape=p
        if building and not part:
            # Ground-level parts own their mapped height, including detached
            # service rooms in a multipart outline. Elevated parts leave the
            # parent's lower volume intact rather than punching a ground hole.
            ground_parts=[q for tt,q,_ in areas
                          if tt.get('building:part') not in (None,'no','roof','carport')
                          and tt.get('location')!='underground'
                          and district._building_height(tt,eave)[0]<.1
                          and p.intersection(q).area>q.area*.90]
            shape=p.difference(unary_union(ground_parts))
        for piece in district._components(shape,'Polygon'):
            m.walls(piece,base,eave,color,2 if housing else 7)
            if t.get('roof:shape') in ('mansard','hipped','gabled','pyramidal','dome'):
                district._roof(m,piece,eave,t,t.get('building'),color)
            else:
                m.slab(piece,eave,district._color(t.get('roof:colour'),(141,148,145)))
                m.walls(piece,eave,eave+.20,(172,175,162))
        stats['building_parts' if part else 'buildings']+=1
    ground=ring.difference(unary_union(masks))
    district._terrain(m,areas,roads,ground,water,decks)
    wet=water.intersection(ring)
    for tile in district._tile_cells(wet):
        for p in district._components(tile,'Polygon'):
            if p.area>.002:
                m.slab(p,-.16,(72,112,113),11)
    # Source bank edges continue across the play boundary. Neither clipping
    # edge is turned into a wall or an artificial fence across a bridge.
    shore=water.boundary.intersection(ring).difference(region.boundary.buffer(.04))
    for line in district._components(shore,'LineString'):
        for a,b in zip(line.coords,list(line.coords)[1:]):
            if math.dist(a,b)>.02:
                district._facade_quad(m,a,b,-.44,.025,(118,126,113))
    for p in district._components(decks.intersection(ring),'Polygon'):
        m.walls(p,-.40,-.018,(129,137,130))
    stats.update(road_segments=sum(l.intersects(ring) for _,l,_,_ in roads),
                 water_m2=round(wet.area,1),ground_m2=round(ground.difference(water.difference(decks)).area,1),
                 triangles=sum(len(buf)//72 for buf in m.parts.values())-before,
                 source_bounds=[round(v,3) for v in coverage.bounds])
    return stats
