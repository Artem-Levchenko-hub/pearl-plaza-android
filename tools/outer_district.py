"""OSM geometry for the playable Baltic Pearl district outside the original plaza.

The input uses the same east/south metre coordinates, XML and collision callback
as bake.py. Material 38 reuses the street grain atlas with a uniform column
number in UV.x. All other surfaces use the existing renderer materials.
"""
import math
import katernikov_street
import road_markings
import block_e_school547
import block_e_konovalova
import block_n_clinic106
import random
import re
from collections import defaultdict

import mapbox_earcut
import numpy as np
from shapely import affinity
from shapely.geometry import LineString, Point, Polygon, box
from shapely.geometry.polygon import orient
from shapely.ops import polygonize, unary_union
from shapely.strtree import STRtree

import embankment
import solunskiy_church
import valaam_bridge
import district_extra_tributsa
import district_extra_east
import west_guardhouse


FOOTWAYS = frozenset(('footway', 'path', 'pedestrian', 'steps', 'cycleway', 'bridleway'))
MAJOR = frozenset(('trunk', 'primary', 'secondary', 'tertiary', 'trunk_link', 'primary_link',
                   'secondary_link', 'tertiary_link'))
NORTH_KATERNIKOV_SHELTER = '4185176350'
GEROYEV_31_GROUND_PATHS = frozenset(('1583954422', '1583954423'))
ZUBKOV_DECK = '800523610'
_ROAD_WIDTH = {
    'service': 4.3, 'residential': 6.4, 'unclassified': 6., 'living_street': 4.8,
    'path': 1.65, 'cycleway': 2.6, 'footway': 2.1, 'pedestrian': 4.2, 'steps': 2.1,
    'track': 3.4, 'busway': 5.8, 'bridleway': 2.,
}


def _components(g, kind):
    if g.is_empty:
        return
    if g.geom_type == kind:
        yield g
    else:
        for child in getattr(g, 'geoms', ()):
            yield from _components(child, kind)


def _number(value, default):
    if value is not None:
        found = re.match(r'\s*([-+]?\d+(?:[.,]\d+)?)', str(value))
        if found:
            return float(found[1].replace(',', '.'))
    return default


def _tags(el):
    return {v.get('k'): v.get('v') for v in el.findall('tag')}


def _road_width(tags):
    kind = tags['highway']
    default = _ROAD_WIDTH.get(kind, 7.)
    if kind in MAJOR:
        default = 3.25 * _number(tags.get('lanes'), 2)
    elif tags.get('service') in ('parking_aisle', 'driveway'):
        default = 3.6
    return max(.55, min(40., _number(tags.get('width'), default)))


def read_features(xml, local, boundary):
    """Return (areas, roads, points) intersecting boundary, in metre coordinates.

    Areas are (tags, polygon, OSM id), roads (tags, line, width, OSM id), and
    tagged nodes (tags, (x,z), OSM id). Geometry is untrimmed so edge buildings
    retain their true roofs. Relation ids have an 'r' prefix, as in bake.py.
    """
    nodes = {}
    points = []
    for node in xml.findall('node'):
        key = node.get('id')
        pos = local(float(node.get('lon')), float(node.get('lat')))
        nodes[key] = pos
        if len(node) and boundary.covers(Point(pos)):
            points.append((_tags(node), pos, key))
    ways = {}
    for way in xml.findall('way'):
        coords = [nodes[n.get('ref')] for n in way.findall('nd') if n.get('ref') in nodes]
        if len(coords) > 1:
            ways[way.get('id')] = (_tags(way), LineString(coords))

    channels = unary_union([l for t,l in ways.values() if t.get('waterway') in ('river','canal')
                            and t.get('tunnel') in (None,'no') and l.intersects(boundary)])
    areas, roads, used = [], [], set()
    for rel in xml.findall('relation'):
        tags = _tags(rel)
        if tags.get('type') != 'multipolygon':
            continue
        members = defaultdict(list)
        for ref in rel.findall('member'):
            if ref.get('type') == 'way' and ref.get('ref') in ways:
                members[ref.get('role') or 'outer'].append(ref.get('ref'))
        def combine(role):
            return unary_union(list(polygonize([ways[key][1] for key in members[role]])))
        outer = combine('outer')
        # District extracts may omit distant members of a river relation.
        # The surveyed bank ways partition the boundary into land and water.
        # The mapped channel centreline identifies the wet faces. Use entire
        # bank segments during noding so floating-point clipped ends meet.
        if outer.is_empty and _is_water(tags):
            banks = [ways[key][1] for key in members['outer']]
            if any(boundary.intersects(bank) for bank in banks):
                faces = polygonize(unary_union([boundary.boundary, *banks]))
                outer = unary_union([p for p in faces if boundary.covers(p.representative_point())
                                     and p.area < 200 * p.intersection(channels).length])
        if outer.is_empty or not boundary.intersects(outer):
            continue
        if len(tags) <= 2 and members['outer']:
            tags = {**ways[members['outer'][0]][0], **tags}
        geom = outer.difference(combine('inner'))
        for p in _components(geom, 'Polygon'):
            if p.intersects(boundary):
                areas.append((tags, p, 'r' + rel.get('id')))
        # Inner member ways occasionally represent a separate feature in a hole.
        # A building may also outline an independent underground parking area.
        # A separately tagged part also retains its own height inside an outline.
        used.update(key for key in members['outer']
                    if not any(ways[key][0].get(k) not in (None, 'no')
                               and tags.get(k) in (None, 'no')
                               for k in ('building', 'building:part')))
    for key, (tags, line) in ways.items():
        if not tags:
            continue
        if key not in used and len(line.coords) > 3 and line.is_closed:
            for p in _components(Polygon(line.coords).buffer(0), 'Polygon'):
                if p.intersects(boundary):
                    areas.append((tags, p, key))
        kind = tags.get('highway')
        if (kind in _ROAD_WIDTH or kind in MAJOR) and tags.get('area') != 'yes':
            if tags.get('tunnel') not in (None, 'no', 'building_passage'):
                continue
            if line.intersects(boundary):
                roads.append((tags, line, _road_width(tags), key))
    # Short open drains also occur as centre lines. The explicit polygon
    # shoreline wins wherever one exists. Buried culverts stay dry at grade.
    shoreline = unary_union([p for t,p,_ in areas if _is_water(t)])
    for key,(t,line) in ways.items():
        if (t.get('waterway') not in ('drain','ditch','stream','canal','river')
                or t.get('tunnel') not in (None,'no') or not line.intersects(boundary)):
            continue
        width = _number(t.get('width'), 1.55 if t['waterway'] in ('ditch','drain') else 2.2)
        linear = line.intersection(boundary).difference(shoreline.buffer(3))
        if linear.length < 1:
            continue
        for p in _components(_corridor(linear, width), 'Polygon'):
            areas.append(({**t, 'natural':'water', 'linear:water':'yes'}, p, key))
    return areas, katernikov_street.measured_widths(roads), points


def _is_water(t):
    return t.get('natural') == 'water' or t.get('waterway') in ('riverbank', 'dock')


def _is_bridge(t):
    return t.get('bridge') not in ('no', None)


def _corridor(line, width):
    return line.buffer(width / 2, quad_segs=2, join_style='mitre', mitre_limit=2.)


def water_mask(areas, roads, boundary):
    """Return the water and bridge-deck footprints intersected with boundary."""
    water = unary_union([p for t, p, _ in areas if _is_water(t)]).intersection(boundary)
    named = valaam_bridge.find(areas,roads)
    decks = [p for t, p, key in areas if t.get('man_made') == 'bridge'
             and (named is None or key != valaam_bridge.DECK_ID)]
    decks += [_corridor(line, width + .65) for t, line, width, key in roads
              if _is_bridge(t) and (named is None or key not in valaam_bridge.WAYS)]
    if named is not None:
        decks.append(named.footprint)
    narrow = unary_union([p for t,p,_ in areas if t.get('linear:water')])
    decks += [_corridor(line,width+.4).intersection(narrow.buffer(.5)) for t,line,width,_ in roads
              if line.crosses(narrow) and not _is_bridge(t)]
    return water, unary_union(decks).intersection(boundary)


def plaza_connected_water(areas):
    """Resolve the Plaza canal's adjoining OSM water polygons before scene clipping."""
    waterways = [(p, key) for tags, p, key in areas if _is_water(tags)]
    canal = unary_union([p for p, key in waterways if key == embankment.CANAL_WAY_ID])
    if canal.is_empty:
        return canal
    water = unary_union([p for p, _ in waterways])
    return unary_union([p for p in _components(water, 'Polygon')
                        if p.intersection(canal).area > 0.])


# Sort order is also the drawing priority. All coincident land surfaces are
# resolved as planar differences during the bake, independent of camera depth.
_GROUND = {
    'drive': (83, 87, 87, 3), 'service': (109, 110, 105, 3),
    'cycle': (150, 108, 96, 3), 'brick': (177, 148, 132, 0),
    'walk': (151, 152, 141, 2), 'walk_asphalt': (124, 125, 118, 3),
    'soil': (166, 153, 123, 2), 'deck': (170, 170, 156, 2),
    'parking': (121, 125, 122, 3), 'play': (159, 117, 90, 2),
    'court': (111, 145, 115, 2), 'grass': (142, 158, 107, 1),
    'wood': (118, 139, 89, 1), 'scrub': (133, 147, 102, 1),
    'grounds': (177, 173, 150, 2), 'yard': (169, 168, 145, 2),
    'earth': (145, 153, 116, 1),
}


def _area_style(t):
    if t.get('area:highway') or t.get('highway') in ('footway', 'pedestrian'):
        return 'brick' if t.get('surface') == 'paving_stones' else 'walk'
    if t.get('amenity') == 'parking' and t.get('parking') not in ('underground','multi-storey'):
        return 'parking'
    if t.get('leisure') in ('pitch','fitness_station'):
        return 'court'
    if t.get('leisure') == 'playground':
        return 'play'
    if t.get('natural') in ('wood','scrub'):
        return t['natural']
    if t.get('landuse') == 'grass' or t.get('natural') in ('grassland','wetland','heath') or t.get('leisure') == 'park':
        return 'grass'
    if t.get('amenity') in ('school','kindergarten') and 'building' not in t:
        return 'grounds'
    if t.get('landuse') in ('residential','retail','commercial','construction','industrial'):
        return 'yard'


def _road_style(t):
    if t['highway'] not in FOOTWAYS:
        return 'service' if t['highway'] in ('service','track','living_street') else 'drive'
    if t['highway'] == 'cycleway':
        return 'cycle'
    return {'paving_stones':'brick','asphalt':'walk_asphalt','compacted':'soil','ground':'soil',
            'dirt':'soil','fine_gravel':'soil'}.get(t.get('surface'), 'walk')


def _triangulate(p):
    rings = [list(r.coords)[:-1] for r in (p.exterior, *p.interiors)]
    pts = np.asarray([xy for r in rings for xy in r], dtype=np.float64)
    ids = mapbox_earcut.triangulate_float64(pts, np.cumsum([len(r) for r in rings], dtype=np.uint32))
    for tri in ids.reshape(-1, 3):
        yield pts[tri]


def _bank_height(x,z):
    # embankment.height already includes the 158..170 m transition.
    return embankment.height(x,z) if 158. < z <= 170.001 else 0.


_RELIEF_X = (-82., -81.915, -71., -59.115, -49., -38.747, -27., -16.647, -16.)
_RELIEF_Z = (158., 160., 162., 166., 170.)


def _tile_cells(area):
    # Keep ground triangles in their visibility cell. Narrow stations sample the
    # only graded seam, along the canal where it leaves the detailed plaza.
    x0,z0,x1,z1 = area.bounds
    for x in range(math.floor(x0/80)*80,math.ceil(x1/80)*80,80):
        for z in range(math.floor(z0/80)*80,math.ceil(z1/80)*80,80):
            tile = box(x,z,x+80,z+80).intersection(area)
            if tile.area < .002:
                continue
            if x < _RELIEF_X[-1] and x+80 > _RELIEF_X[0] and z < _RELIEF_Z[-1] and z+80 > _RELIEF_Z[0]:
                xs=[x,*[i for i in _RELIEF_X if x<i<x+80],x+80]
                zs=[z,*[j for j in _RELIEF_Z if z<j<z+80],z+80]
                for a,b in zip(xs,xs[1:]):
                    for c,d in zip(zs,zs[1:]):
                        small=tile.intersection(box(a,c,b,d))
                        if small.area>.002:
                            yield small
            else:
                yield tile


def _promenade_sections(paving):
    x0, z0, x1, z1 = paving.bounds
    # Short UV ranges preserve the slab joints on mediump mobile shaders.
    if z1 - z0 <= 7.2:
        yield from _components(paving, 'Polygon')
        return
    for index in range(math.floor(z0 / 7.2), math.ceil(z1 / 7.2)):
        section = box(x0, index * 7.2, x1, (index + 1) * 7.2)
        yield from _components(paving.intersection(section), 'Polygon')


def _terrain(m,areas,roads,outer,water,decks,*,bridge=None):
    layers = defaultdict(list)
    unsealed_corridors = []
    west_promenade = None
    for t,p,_ in areas:
        style = _area_style(t)
        if style:
            layers[style].append(p)
    footlines = [l for t,l,_,_ in roads if t['highway'] in FOOTWAYS]
    footindex = STRtree(footlines)
    for t,l,w,key in roads:
        style = _road_style(t)
        corridor = _corridor(l,w)
        if key == embankment.WEST_WALK_ID and style == 'brick':
            west_promenade = l, corridor, corridor.buffer(1.e-6)
        if style == 'soil' and key in GEROYEV_31_GROUND_PATHS and t.get('surface') == 'ground':
            unsealed_corridors.append(corridor)
        if key == valaam_bridge.SOUTH_EAST_FOOTWAY and style == 'walk_asphalt' and bridge is not None:
            corridor = corridor.union(bridge.south_east_landing(l,w))
        elif key == '242538972' and style == 'walk_asphalt':
            # Paving in the 2026 panorama reaches 59.8569580 N.
            # The outer terrain clip already removes the bridge deck.
            end_z = -440.96078
            x0, _, x1, z1 = corridor.bounds
            if z1 > end_z:
                paving = corridor.intersection(box(x0, end_z, x1, z1))
                layers['brick'].append(paving)
                corridor = corridor.difference(paving)
        layers[style].append(corridor)
        if t['highway'] not in MAJOR or t.get('sidewalk') in ('no','separate'):
            continue
        # Use surveyed paths when they exist. Supplement an arterial's unmapped
        # side only where a parallel sidewalk is missing.
        for side in (-1,1):
            flank = l.offset_curve(side*(w/2+1.45),quad_segs=2)
            if flank.is_empty:
                continue
            nearby = [footlines[i] for i in footindex.query(flank.buffer(4))]
            existing = unary_union(nearby).buffer(3.5)
            rem = flank.difference(existing)
            layers['walk'].append(_corridor(rem,1.8))
    layers['deck'].append(decks)
    geoms = {k: unary_union(ps).intersection(outer) for k,ps in layers.items()}
    geoms['earth'] = outer
    # Keep the existing terrain partition. The buffer covers roundoff at clipped path edges.
    unsealed = unary_union(unsealed_corridors).buffer(1e-6)
    # Subtract surface layers inside each tile, keeping neither coincident
    # asphalt nor grass geometry underneath the water or pavement.
    dry = outer.difference(water.difference(decks))
    for tile in _tile_cells(dry):
        left = tile
        near_seam = box(-82,158,-16,170.001).intersects(tile)
        for kind, (*rgb, grain) in _GROUND.items():
            region = geoms.get(kind)
            if region is None or not left.intersects(region):
                continue
            top = left if kind=='earth' else left.intersection(region)
            for p in _components(top, 'Polygon'):
                if p.area < .002:
                    continue
                pieces = (p,)
                if kind == 'brick' and west_promenade is not None:
                    line, corridor, coverage = west_promenade
                    stone = p if coverage.covers(p) else p.intersection(corridor)
                    if stone.area > .002:
                        # Continue the same mapped promenade across the terrain boundary.
                        for section in _promenade_sections(stone):
                            origin_z = section.bounds[1]
                            for face in _triangulate(section):
                                points = [(x, _bank_height(x, z) if near_seam else 0., z) for x, z in face]
                                uv = [embankment.promenade_uv(line, x, z, origin_z) for x, z in face]
                                m.tri(*points, embankment.WALK_STONE, 24, uv)
                        pieces = _components(p.difference(stone), 'Polygon')
                for part in pieces:
                    column = 1 if kind == 'soil' and unsealed.covers(part) else grain
                    if near_seam:
                        for face in _triangulate(part):
                            m.tri(*[(x,_bank_height(x,z),z) for x,z in face],rgb,38,[(column,0)]*3)
                    else:
                        m.slab(part,0.,rgb,38,lambda x,z: (column,0.))
            if kind=='earth':
                break
            left = left.difference(region)
            if left.area < .002:
                break
    return geoms


def _mix(a,b,t):
    return tuple(round(x*(1-t)+y*t) for x,y in zip(a,b))


def _color(text,default):
    if not text:
        return default
    if re.fullmatch(r'#[a-fA-F0-9]{6}',text):
        raw = tuple(int(text[i:i+2],16) for i in (1,3,5))
        return _mix(raw, (196,189,172), .20)
    return {'white':(221,219,205),'grey':(162,165,159),'brown':(152,118,97),
            'orange':(195,147,114),'red':(170,115,94),'beige':(210,192,160)}.get(text,default)


def _facade_quad(m,a,b,base,top,color,mat=0,offset=0.):
    length = math.dist(a,b)
    if length < .005 or top <= base:
        return
    u,v=(b[0]-a[0])/length,(b[1]-a[1])/length
    x,z=v*offset,-u*offset
    corners=[(a[0]+x,base,a[1]+z),(b[0]+x,base,b[1]+z),
             (b[0]+x,top,b[1]+z),(a[0]+x,top,a[1]+z)]
    m.quad(*corners,color,mat,[(0,base),(length,base),(length,top),(0,top)])


def _bay(m,a,b,lo,hi,depth,color,mat):
    length=math.dist(a,b)
    n=((b[1]-a[1])*depth/length,(a[0]-b[0])*depth/length)
    c,d=(b[0]+n[0],b[1]+n[1]),(a[0]+n[0],a[1]+n[1])
    _facade_quad(m,d,c,lo,hi,color,mat)
    _facade_quad(m,a,d,lo,hi,_mix(color,(98,99,94),.24))
    _facade_quad(m,c,b,lo,hi,_mix(color,(98,99,94),.24))
    for h in (lo,hi):
        m.quad(*[(x,h,z) for x,z in (a,b,c,d)],(167,165,151))


def _door_mesh(m, edge, door, *, margin=.84):
    length = edge.length
    mid = max(margin, min(length - margin, edge.project(door)))
    side = lambda offset: edge.interpolate(mid + offset).coords[0]
    _facade_quad(m, side(-.78), side(.78), .06, 2.24, (63, 76, 77), 0, .045)
    _facade_quad(m, side(-.58), side(.58), .87, 2.04, (122, 150, 155), 0, .05)
    if length > 2.5:
        _bay(m, side(-1.02), side(1.02), 2.38, 2.56, .73, (128, 128, 115), 0)


def _roof(m,p,eave,t,kind,palette):
    shape = t.get('roof:shape','flat')
    tint = _color(t.get('roof:colour'), (113,121,122) if shape=='mansard' else (141,148,145))
    if shape in ('mansard','hipped','gabled','pyramidal','dome'):
        rise = max(.5,_number(t.get('roof:height'), _number(t.get('roof:levels'),1)*2.85))
        ridge = p.buffer(-min(rise*.83, max(1.,math.sqrt(p.area)*.18)), join_style='mitre')
        if not ridge.is_empty:
            ring = p.difference(ridge)
            for part in _components(ring,'Polygon'):
                for tri in _triangulate(part):
                    v=[(x,eave+(rise if ridge.boundary.distance(Point(x,z))<.0001 else 0),z) for x,z in tri]
                    m.tri(*v,tint)
            for part in _components(ridge,'Polygon'):
                m.slab(part,eave+rise,tint)
            return
    m.slab(p,eave,tint)
    if eave>5 and p.area>60:
        m.walls(p,eave,eave+.28,_mix(palette,(178,178,164),.5))
        # An understated rooftop stairwell, sited on the roof even for
        # U-shaped buildings and narrow wings.
        roofcore = p.buffer(-3.)
        if eave>16 and roofcore.area>150:
            pos=roofcore.representative_point()
            shaft=box(pos.x-2.8,pos.y-1.8,pos.x+2.8,pos.y+1.8).intersection(roofcore)
            for part in _components(shaft,'Polygon'):
                m.walls(part,eave,eave+1.7,(141,147,144))
                m.slab(part,eave+1.7,(158,163,159))


def _building_mesh(m,p,key,t,base,eave,doors,facade,*,roads=(),block=None,passage=None):
    if west_guardhouse.build(m, p, key):
        return True
    if (block_e_school547.build_facade(m,p,key,t,base,eave,passage=passage)
            or block_e_konovalova.build_facade(m,p,key,t,base,eave)
            or block_n_clinic106.build_facade(m,p,key,t,base,eave,roads=roads,block=block)):
        return True
    if district_extra_east.build_facade(m,p,key,t,base,eave):
        return True
    if solunskiy_church.build_facade(m,p,key,t,base,eave):
        return True
    if facade and facade(m,p,key,t,base,eave):
        return True
    kind=t.get('building:part')
    if kind in (None,'yes'):
        kind=t.get('building','yes')
    housing=kind in ('residential','apartments') or 'building:flats' in t
    school=kind in ('school','kindergarten','hospital')
    palette=((211,198,169),(210,195,173),(190,161,135),(210,211,196),(191,182,162))
    seed=int(key.lstrip('r'))
    color=_color(t.get('building:colour'),palette[seed%len(palette)])
    if school:
        color=_mix(color,(200,179,145),.45)
    p=orient(p,sign=1)
    if key == '871939409' and base <= .1:
        # The mapped approach shares an untagged wall node at 4 k2.
        approach = next((line for _, line, _, path in roads if path == '1572318465'), None)
        if approach is not None:
            ends = (Point(approach.coords[0]), Point(approach.coords[-1]))
            threshold = next((end for end in ends if p.boundary.covers(end)), None)
            if threshold is not None and all(door.distance(threshold) > .28 for door in doors):
                doors = [*doors, threshold]
    if key in ('594547873', '871939409') and base <= .1 and doors:
        # Join the straight wall spans for entrance placement so each door is drawn once.
        outline = p.simplify(.02, preserve_topology=True)
        walls = [LineString((a, b)) for ring in (outline.exterior, *outline.interiors)
                 for a, b in zip(ring.coords, list(ring.coords)[1:]) if math.dist(a, b) > 1.8]
        for door in doors:
            wall = min(walls, key=door.distance, default=None)
            if wall is not None and wall.distance(door) <= .28:
                _door_mesh(m, wall, door, margin=1.02 if wall.length > 2.5 else .84)
        doors = ()
    tall=eave-base>7. and p.area>60
    for ring in (p.exterior,*p.interiors):
        for a,b in zip(ring.coords,list(ring.coords)[1:]):
            length=math.dist(a,b)
            if length<.015:
                continue
            edge=LineString([a,b])
            mat=2 if housing or school else 7
            if tall and base<.1:
                lower=3.0
                plinth = .64 if key == district_extra_east.BACK_BLOCK else base
                if plinth > base:
                    _facade_quad(m,a,b,base,plinth,district_extra_east.PLINTH)
                lower_color = _mix(color, (137,131,118), .40)
                if not (district_extra_east.geroyev_30_ground_floor(m,key,a,b,plinth,lower,lower_color)
                        or district_extra_east.geroyev_34_corner(m,p,key,a,b,plinth,lower,lower_color)):
                    _facade_quad(m,a,b,plinth,lower,lower_color,7)
                _facade_quad(m,a,b,lower,min(eave,lower+.23),_mix(color,(130,126,118),.34))
                _facade_quad(m,a,b,lower+.23,eave,color,mat)
            else:
                _facade_quad(m,a,b,base,eave,color,mat if p.area>30 else 0)
            if housing and tall and length>11:
                # Projecting glazed loggia stacks catch oblique daylight.
                count=max(1,int(length/14))
                for i in range(count):
                    s=length*(i+.5)/count
                    w=min(3.35,length/count*.4)
                    qa,qb=edge.interpolate(s-w/2).coords[0],edge.interpolate(s+w/2).coords[0]
                    _bay(m,qa,qb,max(3.25,base+.15),eave-.45,.50,
                         _mix(color,(147,158,157),.30),2)
            if base <= .1 and length>1.8:
                for door in doors:
                    if edge.distance(door)>.28:
                        continue
                    _door_mesh(m, edge, door)
    _roof(m,p,eave,t,kind,color)
    return False


def _building_height(tags, inherited=None):
    kind = tags.get('building:part', tags.get('building'))
    default = 8 if kind in ('apartments', 'residential') else 2 if kind in ('school', 'kindergarten', 'hospital') else 1
    top = _number(tags.get('height'), _number(tags.get('building:levels'), default) * 3.05 + .6)
    if inherited is not None and not {'height', 'building:levels'}.intersection(tags):
        top = inherited
    base = max(0., _number(tags.get('min_height'), _number(tags.get('building:min_level'), 0) * 3.05))
    roof = _number(tags.get('roof:height'), 0.)
    return base, max(base + .15, top - roof)


def _buildings(m, areas, roads, points, boundary, old_skyline, block, facade, stats):
    areas, retail_footprint = district_extra_tributsa.build(m, block, areas, old_skyline)
    if retail_footprint is not None:
        for category in ('buildings', 'building_parts', 'canopies', 'facades'):
            stats[category] += 1
    parents = [(t,p,k) for t,p,k in areas if t.get('building') not in (None,'no','roof')
               and t.get('location') != 'underground' and not t.get('building:part')]
    parts = [(t,p,k) for t,p,k in areas if t.get('building:part') not in (None,'no','roof','carport')
             and t.get('location') != 'underground']
    parent_index = STRtree([p for _,p,_ in parents])
    children = defaultdict(list)
    orphans = []
    for t,p,key in parts:
        candidates = [int(i) for i in parent_index.query(p)
                      if parents[i][1].intersection(p).area > p.area * .90]
        if candidates:
            children[min(candidates, key=lambda i:parents[i][1].area)].append((t,p,key))
        else:
            orphans.append((t,p,key))
    entrances = [Point(pos) for t,pos,_ in points if t.get('entrance') not in (None,'no')]
    door_index = STRtree(entrances)
    passages = [(_corridor(l,w+.30), _number(t.get('maxheight'),3.2))
                for t,l,w,_ in roads if t.get('tunnel') == 'building_passage']
    footprints = [] if retail_footprint is None else [retail_footprint]

    def volume(t, p, key, inherited=None, callback=facade):
        base,eave = _building_height(t,inherited)
        local_passages = [(g,h) for g,h in passages if base < h and g.intersects(p)]
        clear = unary_union([g for g,_ in local_passages])
        if base < 1.0:
            solid = p.difference(clear)
            block(solid)
            footprints.append(solid)
        doors = [entrances[i] for i in door_index.query(p.buffer(.35))]
        for piece in _components(p,'Polygon'):
            if piece.area < .10:
                continue
            if local_passages:
                clearance = min(eave, max(h for _,h in local_passages))
                for lower in _components(piece.difference(clear),'Polygon'):
                    if lower.area > .10:
                        if not block_e_school547.build_facade(m,lower,key,t,base,clearance,whole=piece):
                            _building_mesh(m,lower,key,t,base,clearance,doors,None)
                if clearance < eave:
                    stats['facades'] += bool(_building_mesh(m,piece,key,t,clearance,eave,[],callback,passage=clear))
                stats['passages'] += 1
            else:
                stats['facades'] += bool(_building_mesh(m,piece,key,t,base,eave,doors,callback,roads=roads,block=block))

    for i,(t,p,key) in enumerate(parents):
        # bake.py keeps whole roofs for its former skyline, rather than clipping
        # them to the old central scene. Never double up those existing houses.
        if p.intersects(old_skyline):
            continue
        if key == '594547881':
            sidewalk = next((_corridor(line, width) for tags, line, width, way in roads
                             if way == district_extra_east.SIDEWALK and tags.get('surface') == 'asphalt'), None)
            district_extra_east.build(m, block, sidewalk)
        stats['buildings'] += 1
        owned = children[i]
        inherited = _building_height(t)[1]
        # An address-specific implementation needs the surveyed outline, not
        # the leftover wing produced by subtracting generic building parts.
        has_passage = any(g.intersects(p) for g,_ in passages)
        if facade and not has_passage and facade(m,p,key,t,_building_height(t)[0],inherited):
            if _building_height(t)[0] < 1.:
                block(p)
                footprints.append(p)
            stats['facades'] += 1
            continue
        ground_parts = unary_union([q for tt,q,_ in owned if _building_height(tt,inherited)[0] < .1])
        for remain in _components(p.difference(ground_parts),'Polygon'):
            if remain.area > .1:
                volume(t,remain,key,callback=facade if has_passage else None)
        used = []
        for tt,q,kk in sorted(owned, key=lambda item:_building_height(item[0],inherited)[1], reverse=True):
            if _building_height(tt,inherited)[0] < .1:
                q = q.difference(unary_union(used))
                used.append(q)
            for piece in _components(q,'Polygon'):
                if piece.area > .1:
                    volume({**t,**tt},piece,kk,inherited)
                    stats['building_parts'] += 1
    for t,p,key in orphans:
        if not p.intersects(old_skyline):
            volume(t,p,key)
            stats['building_parts'] += 1
    # Open carports/roofs have a top and small supports, leaving the route below.
    for t,p,key in areas:
        if (t.get('building') != 'roof' and t.get('building:part') not in ('roof','carport')) or p.intersects(old_skyline):
            continue
        _,h = _building_height(t)
        h = max(2.6,h)
        m.slab(p,h,(141,148,141))
        m.walls(p,h-.16,h,(138,143,135))
        if p.area > 5:
            for x,z in list(p.minimum_rotated_rectangle.exterior.coords)[:-1]:
                q = Point(x,z)
                if p.buffer(.15).covers(q):
                    m.box(x,0,z,.11,h,.11,(112,118,113))
                    block(q.buffer(.09,quad_segs=2))
        stats['canopies'] += 1
    return unary_union(footprints)


def _bank_segments(a, b):
    # Subdivide mapped shore edges at the same grade changes as the land mesh.
    grid = (_RELIEF_X, _RELIEF_Z)
    if any(max(a[i], b[i]) < axis[0] or min(a[i], b[i]) > axis[-1] for i, axis in enumerate(grid)):
        return [(a, b)]

    stations = [a, b]
    for i, axis in enumerate(grid):
        other = 1 - i
        span = b[i] - a[i]
        if span == 0.:
            continue
        for station in axis:
            t = (station - a[i]) / span
            if 0. < t < 1.:
                across = a[other] + (b[other] - a[other]) * t
                if grid[other][0] <= across <= grid[other][-1]:
                    stations.append((station, across) if i == 0 else (across, station))
    stations.sort(key=lambda p: math.dist(a, p))
    return zip(stations, stations[1:])


def _water_surfaces_and_banks(m, water, canal, extent, border, *, shore_trim=.03):
    wet = water.intersection(extent)
    if wet.is_empty:
        return
    for tile in _tile_cells(wet):
        for p in _components(tile,'Polygon'):
            if p.area < .002:
                continue
            level = embankment.WATER_LEVEL if canal.covers(p.representative_point()) else -.16
            for tri in _triangulate(p):
                m.tri(*[(x,level,z) for x,z in tri],(72,112,113),11,
                      [(x,z) for x,z in tri])
    trim = border.buffer(shore_trim)
    shores = [(part.boundary.intersection(extent).difference(trim), -.16)
              for part in _components(water, 'Polygon') if not canal.covers(part.representative_point())]
    clip_edges = border.buffer(1.e-7)
    if not canal.is_empty:
        # Clip the existing shore lines so they meet exactly at the scene and play edges.
        shores.append((canal.boundary.intersection(extent), embankment.WATER_LEVEL))
    for shore, level in shores:
        for line in _components(shore, 'LineString'):
            for start,end in zip(line.coords,list(line.coords)[1:]):
                if math.dist(start,end) < .02:
                    continue
                # Partial OSM relations can close along the extraction edge.
                if level == embankment.WATER_LEVEL and clip_edges.covers(LineString((start,end))):
                    continue
                for a,b in _bank_segments(start,end):
                    if math.dist(a,b) < 1.e-7:
                        continue
                    m.quad((a[0],level-.28,a[1]),(b[0],level-.28,b[1]),
                           (b[0],_bank_height(*b)+.025,b[1]),(a[0],_bank_height(*a)+.025,a[1]),(118,126,113))


def _waterfront(m,water,decks,outer,boundary,canal,block,stats,named=None,*,zubkov=None):
    _water_surfaces_and_banks(m, water, canal, outer, boundary.boundary)
    near_water = water.buffer(.6)
    generic = decks.difference(named.footprint) if named is not None else decks
    zubkov_anchor = zubkov.representative_point() if zubkov is not None else None
    for p in _components(generic.intersection(outer),'Polygon'):
        m.walls(p,-.40,-.018,(129,137,130))
        finish_rail = zubkov_anchor is not None and p.covers(zubkov_anchor)
        # Long edges carry a rail. Short edges remain open at the abutments.
        rect = list(p.minimum_rotated_rectangle.exterior.coords)
        segments = list(zip(rect,rect[1:]))
        a,b = max(segments,key=lambda edge:math.dist(*edge))
        axis = ((b[0]-a[0])/math.dist(a,b),(b[1]-a[1])/math.dist(a,b))
        for a,b in zip(p.exterior.coords,list(p.exterior.coords)[1:]):
            length = math.dist(a,b)
            if length < 2. or abs((b[0]-a[0])*axis[0]+(b[1]-a[1])*axis[1])/length < .65:
                continue
            edge = LineString([a,b]).intersection(near_water)
            for rail in _components(edge,'LineString'):
                for c,d in zip(rail.coords,list(rail.coords)[1:]):
                    _facade_quad(m,c,d,.84,.90,(91,111,109))
                    _facade_quad(m,c,d,.37,.41,(110,128,124))
                stations = np.arange(0., rail.length+.01, 2.8)
                if finish_rail and rail.length - stations[-1] > .065:
                    # Support the existing rail end beyond the final regularly spaced post.
                    stations = np.append(stations, rail.length)
                for distance in stations:
                    q = rail.interpolate(distance)
                    m.box(q.x,0,q.y,.065,.93,.065,(96,116,113))
                block(rail.buffer(.075,quad_segs=1),.93,step=False)
        stats['bridges'] += 1
    stats['water_m2'] = round(water.intersection(outer).area,1)


def _paint_slab(m,shape,height=.026,color=(219,219,202)):
    for p in _components(shape,'Polygon'):
        if p.area > .002:
            m.slab(p,height,color)


def _street_edges(m,roads,outer,water,decks,block,stats):
    paint=road_markings.Paint(m,outer=True)
    motor = [(t,l,w) for t,l,w,_ in roads if t['highway'] not in FOOTWAYS]
    drive = unary_union([_corridor(l,w) for _,l,w in motor]).intersection(outer)
    safe = outer.difference(water.difference(decks))
    crossings = [(t,l) for t,l,_,_ in roads if t.get('footway')=='crossing' or t.get('crossing:markings')=='zebra']
    cut_width = 3.8
    cross_clear = unary_union([_corridor(l,cut_width) for _,l in crossings])
    short_dash_cut = next((_corridor(l,cut_width) for t,l,_,key in roads
                           if key=='782564089' and t.get('footway')=='crossing'), Polygon())
    kerb_roads = unary_union([_corridor(l,w) for t,l,w in motor if t['highway'] in MAJOR or t['highway']=='residential'])
    # A continuous kerb follows the edge of the carriageway. Cut its return at
    # every joining driveway as well as at pedestrian crossings.
    kerb = kerb_roads.buffer(.15,quad_segs=2).difference(drive).intersection(safe).difference(cross_clear)
    # Curbs are a step, not an impassable horizontal fence.
    for p in _components(kerb,'Polygon'):
        if p.area > .02:
            m.slab(p,.105,(186,183,164))
            m.walls(p,0,.105,(154,158,143))
            block(p,.105)
    seen = set()
    dash_width = .16
    for t,l,w in motor:
        if w < 6.2 or t.get('lane_markings')=='no' or t['highway']=='service':
            continue
        lanes = max(1,min(8,round(_number(t.get('lanes'),2))))
        for divider in range(1,lanes):
            offset = w*(divider/lanes-.5)
            route = l if abs(offset)<.001 else l.offset_curve(offset,quad_segs=2)
            for line in _components(route.intersection(safe),'LineString'):
                for start in np.arange(2.,line.length-1.,10.):
                    a,b = line.interpolate(start),line.interpolate(min(start+3.,line.length-1.))
                    if a.distance(b)<.2:
                        continue
                    before=paint.count
                    dash = LineString((a,b))
                    line_piece=dash.difference(cross_clear)
                    for piece in _components(line_piece,'LineString'):
                        # Keep the middle Katernikov crossing clear of the nearly square dash tail.
                        if piece.length < 2*dash_width and dash.intersects(short_dash_cut):
                            continue
                        paint.line(piece.coords[0],piece.coords[-1],dash_width)
                    stats['lane_dashes'] += paint.count-before
    asphalt = drive.intersection(safe)
    for tags,path in crossings:
        if tags.get('crossing:markings')=='no' or tags.get('crossing')=='unmarked':
            continue
        for line in _components(path.intersection(asphalt),'LineString'):
            for d in np.arange(.6,line.length-.2,1.):
                q=line.interpolate(d)
                ident=(round(q.x),round(q.y))
                if ident in seen:
                    continue
                seen.add(ident)
                a,b=line.interpolate(max(0.,d-.2)),line.interpolate(min(line.length,d+.2))
                dx,dz=b.x-a.x,b.y-a.y
                length=max(.001,math.hypot(dx,dz))
                start=(q.x-dz/length*1.55,q.y+dx/length*1.55)
                end=(q.x+dz/length*1.55,q.y-dx/length*1.55)
                before=paint.count
                for piece in _components(LineString([start,end]).intersection(asphalt),'LineString'):
                    paint.line(piece.coords[0],piece.coords[-1],.45)
                stats['zebra_bars'] += paint.count-before
    return drive


def _oriented_box(m,x,y,z,w,h,d,angle,color,mat=0):
    c,s=math.cos(angle),math.sin(angle)
    def pt(a,b,height):
        return (x+a*c-b*s,height,z+a*s+b*c)
    ring=[pt(a*w*.5,b*d*.5,y) for a,b in ((-1,-1),(1,-1),(1,1),(-1,1))]
    top=[(a,y+h,b) for a,_,b in ring]
    m.quad(*top,color,mat)
    for i in range(4):
        j=(i+1)%4
        m.quad(ring[i],ring[j],top[j],top[i],color,mat)


def _tactile_paving(m,points,roads,drive,dry):
    crossings=[(l,w) for t,l,w,_ in roads if t.get('footway')=='crossing' and w>=1.2]
    if not crossings:
        return 0
    index=STRtree([line for line,_ in crossings])
    count=0
    seen=set()
    for tags,pos,_ in points:
        if tags.get('highway')!='crossing' or tags.get('tactile_paving')!='yes':
            continue
        q=Point(pos)
        ident=int(index.nearest(q))
        path,width=crossings[ident]
        if ident in seen or path.distance(q)>.8:
            continue
        segments=list(_components(path.intersection(drive),'LineString'))
        if not segments:
            continue
        crossing=min(segments,key=q.distance)
        if q.distance(crossing)>.8:
            continue
        seen.add(ident)
        low,high=sorted(path.project(Point(end)) for end in (crossing.coords[0],crossing.coords[-1]))
        for s in (low-.33,high+.33):
            if not .27<=s<=path.length-.27:
                continue
            a,p,b=(path.interpolate(s+delta) for delta in (-.23,0.,.23))
            angle=math.atan2(b.y-a.y,b.x-a.x)-math.pi/2
            w=min(1.45,width-.12)
            pad=affinity.rotate(box(p.x-w/2,p.y-.25,p.x+w/2,p.y+.25),angle,
                                origin=(p.x,p.y),use_radians=True)
            if not dry.covers(pad) or drive.intersects(pad):
                continue
            y=_bank_height(p.x,p.y)
            m.slab(pad,y+.009,(190,157,82))
            c,d=math.cos(angle),math.sin(angle)
            for off in np.linspace(-w*.40,w*.40,9):
                for row in (-.146,0.,.146):
                    x,z=p.x+c*off-d*row,p.y+d*off+c*row
                    m.quad((x-.021,y+.013,z),(x,y+.013,z-.021),
                           (x+.021,y+.013,z),(x,y+.013,z+.021),(205,172,94))
            count+=1
    return count


def _bench(m,x,z,angle,tags):
    height=_bank_height(x,z)
    nx,nz=-math.sin(angle),math.cos(angle)
    wood=((146,122,87),(151,129,94),(141,117,83))
    metal=(82,92,87)
    for offset,color in zip((-.17,0.,.17),wood):
        _oriented_box(m,x+nx*offset,height+.418,z+nz*offset,1.74,.055,.156,angle,color)
    for side in (-.61,.61):
        xx,zz=x+math.cos(angle)*side,z+math.sin(angle)*side
        _oriented_box(m,xx,height,zz,.065,.435,.37,angle,metal)
        if tags.get('backrest')!='no':
            _oriented_box(m,xx+nx*.21,height+.39,zz+nz*.21,.052,.49,.052,angle,metal)
    if tags.get('backrest')!='no':
        for y,color in zip((.558,.67,.782),wood):
            _oriented_box(m,x+nx*.228,height+y,z+nz*.228,1.74,.097,.042,angle,color)


def _bus_shelter(m,q,road,clear,block,*,sidewalk=None):
    """Place a mapped shelter behind the walkway, facing the carriageway."""
    s=road.project(q)
    a,b=road.interpolate(max(0.,s-1.2)),road.interpolate(min(road.length,s+1.2))
    angle=math.atan2(b.y-a.y,b.x-a.x)
    nx,nz=-math.sin(angle),math.cos(angle)
    edge=road.interpolate(s)
    if (q.x-edge.x)*nx+(q.y-edge.y)*nz<0.:
        angle+=math.pi
        nx,nz=-nx,-nz
    dx,dz=math.cos(angle),math.sin(angle)
    def footprint(along,depth,width,length):
        shape=box(along-width/2,depth-length/2,along+width/2,depth+length/2)
        return affinity.translate(affinity.rotate(shape,angle,origin=(0,0),use_radians=True),x,z)

    canopy_width,canopy_depth=4.48,1.54
    offsets=(1.55,2.75,3.95)
    if sidewalk is not None:
        # Find the far edge of the protected sidewalk across the canopy's span.
        local=affinity.rotate(affinity.translate(sidewalk,-q.x,-q.y),-angle,origin=(0,0),use_radians=True)
        span=local.intersection(box(-canopy_width/2,local.bounds[1],canopy_width/2,local.bounds[3]))
        if not span.is_empty:
            offsets+=(span.bounds[3]+canopy_depth/2+1e-6,)
    for offset in offsets:
        x,z=q.x+nx*offset,q.y+nz*offset
        site=footprint(0.,0.,canopy_width,canopy_depth)
        if clear.covers(site):
            break
    else:
        return None

    base=_bank_height(x,z)
    frame=(78,94,91)
    # The open canopy clears the standing jump, including the raised bench.
    roof=3.62

    def part(along,y,depth,w,height,d,color):
        _oriented_box(m,x+dx*along+nx*depth,base+y,z+dz*along+nz*depth,w,height,d,angle,color)

    part(0.,.006,0.,4.40,.022,1.48,(162,165,151))
    part(0.,roof,0.,canopy_width,.095,canopy_depth,(151,162,155))
    part(0.,roof,-.738,4.48,.064,.06,frame)
    for side in (-2.06,2.06):
        for depth in (-.59,.62):
            part(side,.028,depth,.078,roof-.028,.078,frame)
            block(footprint(side,depth,.078,.078))
    for y in (.14,.49,2.27):
        part(0.,y,.62,4.12,.038,.059,frame)
    part(0.,.176,.62,4.10,.34,.032,(127,142,136))
    part(0.,.526,.62,.047,1.76,.053,frame)
    def glass(along,y):
        return (x+dx*along+nx*.62,base+y,z+dz*along+nz*.62)
    reflection=[(math.atan2(nz,nx),0.)]*4
    for start,end in ((-2.02,-.024),(.024,2.02)):
        m.quad(glass(start,.525),glass(end,.525),glass(end,2.269),glass(start,2.269),
               (255,255,255),27,reflection)
    part(1.42,.98,.58,.56,.72,.028,(62,89,108))
    part(1.42,1.009,.56,.5,.62,.015,(213,218,201))
    for row in range(5):
        part(1.42,1.14+row*.083,.55,.39,.009,.009,(109,122,116))
    part(-.45,.435,.39,2.2,.062,.37,(130,114,87))
    for side in (-1.27,.37):
        part(side,.028,.42,.056,.44,.10,frame)
    block(footprint(0.,.62,4.17,.066))
    block(footprint(-.45,.39,2.2,.37),.5)
    return site


def _tree(m,x,z,height,angle,block,shrub=False):
    y=_bank_height(x,z)
    piece=None if shrub else m.breakable('tree',block(Point(x,z).buffer(.11,quad_segs=2)),x,z,.22,height)
    base=y+.02
    width=height*(1.5 if shrub else .76)
    u0,u1=(.502,.998) if shrub else (.002,.498)
    with m.mark_breakable_mesh(piece):
        if not shrub:
            m.rings([(x,y,z,.11,.11),(x,y+height*.27,z,.065,.065)],(117,113,88),n=5)
        for i in range(3):
            a=angle+i*math.pi/3
            dx,dz=math.cos(a)*width*.5,math.sin(a)*width*.5
            m.quad((x-dx,base,z-dz),(x+dx,base,z+dz),(x+dx,y+height,z+dz),(x-dx,y+height,z-dz),
                   (229,235,211),10,[(u0,.997),(u1,.997),(u1,.003),(u0,.003)])


def _street_furniture(m,points,roads,outer,blocked,water,drive,sidewalks,block,stats):
    footways=[(l,w) for t,l,w,_ in roads if t['highway'] in FOOTWAYS]
    paths=[l for l,_ in footways]
    path_index=STRtree(paths)
    streets=[l for t,l,_,_ in roads if t['highway'] in MAJOR or t['highway']=='residential']
    street_index=STRtree(streets)
    blocked=blocked.buffer(.10)
    # Preserve the full walkable width and room for the runner around the edge.
    walk_clearance=[_corridor(l,w+1.40) for l,w in footways]
    clearance=walk_clearance+[Point(pos).buffer(1.,quad_segs=3) for t,pos,_ in points
                              if t.get('natural')=='tree' or t.get('amenity')=='bench' or t.get('highway')=='street_lamp']
    shelter_sites=outer.difference(unary_union([blocked,water,drive.buffer(.22),sidewalks.buffer(.7),*clearance]))
    no_shade=lambda *args:None
    import street_light
    mapped_trees=[]
    shelters=[]
    for t,pos,key in points:
        q=Point(pos)
        if not outer.covers(q) or blocked.covers(q) or water.covers(q):
            continue
        x,z=pos
        nearest=int(path_index.nearest(q)) if paths else None
        angle=0.
        if nearest is not None:
            path=paths[nearest]
            d=path.project(q)
            a,b=path.interpolate(max(0.,d-.7)),path.interpolate(min(path.length,d+.7))
            angle=math.atan2(b.y-a.y,b.x-a.x)
            facing=path.interpolate(d)
            if (facing.x-x)*-math.sin(angle)+(facing.y-z)*math.cos(angle)>0.:
                angle+=math.pi
        if t.get('direction'):
            angle=math.radians(_number(t.get('direction'),0.))
        if t.get('natural')=='tree':
            rng=random.Random(int(key))
            _tree(m,x,z,_number(t.get('height'),rng.uniform(4.2,7.1)),rng.random()*math.tau,block)
            mapped_trees.append(q)
            stats['trees_mapped']+=1
        elif t.get('highway')=='street_lamp':
            street_light.lamp(m,x,z,False,block,no_shade)
            stats['lamps']+=1
        elif t.get('amenity')=='bench':
            _bench(m,x,z,angle,t)
            block(affinity.rotate(box(x-.88,z-.27,x+.88,z+.27),math.degrees(angle),origin=(x,z)))
            stats['benches']+=1
        elif t.get('amenity') in ('waste_basket','waste_disposal','recycling'):
            w=.42 if t['amenity']=='waste_basket' else .9
            m.box(x,0,z,w,.87,w,(91,112,102))
            m.box(x,.87,z,w+.055,.075,w+.055,(130,137,120))
            block(q.buffer(w*.55,quad_segs=2))
            stats['bins']+=1
        elif t.get('highway')=='bus_stop' or t.get('public_transport')=='platform' and t.get('bus')=='yes':
            if key==katernikov_street.STOP_NODE:
                continue  # The address-specific platform includes this sign.
            m.box(x,0,z,.065,2.85,.065,(124,139,137))
            _oriented_box(m,x,2.13,z,.43,.53,.05,angle,(47,97,137))
            _oriented_box(m,x,2.26,z,.28,.23,.057,angle,(224,226,209))
            block(q.buffer(.065,quad_segs=2))
            stats['bus_stops']+=1
            if t.get('shelter')=='yes' and streets:
                street=streets[int(street_index.nearest(q))]
                sidewalk=walk_clearance[nearest] if key==NORTH_KATERNIKOV_SHELTER and nearest is not None else None
                site=_bus_shelter(m,q,street,shelter_sites,block,sidewalk=sidewalk)
                if site is not None:
                    shelters.append(site)
                    shelter_sites=shelter_sites.difference(site.buffer(.25))
                    stats['bus_shelters']+=1
        elif t.get('amenity')=='bicycle_parking':
            for off in (-.8,0.,.8):
                xx,zz=x+math.cos(angle)*off,z+math.sin(angle)*off
                for side in (-.32,.32):
                    m.box(xx-math.sin(angle)*side,0,zz+math.cos(angle)*side,.045,.76,.045,(145,154,143))
                _oriented_box(m,xx,.73,zz,.045,.045,.68,angle,(154,161,150))
            stats['cycle_stands']+=1
        elif t.get('barrier') in ('bollard','gate','lift_gate','sliding_gate','block'):
            # Keep mapped entrances open; the side posts locate access controls.
            offsets=(-1.6,1.6) if t['barrier'] in ('gate','lift_gate','sliding_gate') else (0.,)
            for off in offsets:
                xx,zz=x-math.sin(angle)*off,z+math.cos(angle)*off
                m.box(xx,0,zz,.14,.9,.14,(111,123,113))
                m.box(xx,.63,zz,.15,.08,.15,(211,205,171))
                block(Point(xx,zz).buffer(.08,quad_segs=2))
            stats['access_posts']+=len(offsets)
    return unary_union(mapped_trees),unary_union(shelters)


def _planting(m,areas,outer,occupied,mapped_trees,block,stats):
    planted=[]
    # This photographed courtyard has a separate garden model in the main bake.
    modeled_garden=box(620,71,666,108)
    greens=[(t,p,k) for t,p,k in areas if _area_style(t) in ('grass','wood','scrub')]
    for t,p,key in greens:
        safe=p.intersection(outer).difference(occupied).difference(modeled_garden)
        if safe.area<18:
            continue
        if planted:
            safe=safe.difference(unary_union(planted))
        planted.append(p)
        shrub=t.get('natural')=='scrub'
        density=72 if shrub else 145 if t.get('natural')=='wood' else 540
        count=min(300,int(safe.area/density))
        rng=random.Random(int(key.lstrip('r')))
        x0,z0,x1,z1=safe.bounds
        kept=[]
        for _ in range(count*9):
            if len(kept)>=count:
                break
            x,z=rng.uniform(x0,x1),rng.uniform(z0,z1)
            q=Point(x,z)
            if (not safe.covers(q) or safe.boundary.distance(q)<1.1 or mapped_trees.distance(q)<3.
                    or any(q.distance(other)<(1.5 if shrub else 4.2) for other in kept)):
                continue
            kept.append(q)
            height=rng.uniform(.72,1.36) if shrub else rng.uniform(4.1,7.4)
            _tree(m,x,z,height,rng.uniform(0,math.tau),block,shrub)
            stats['shrubs' if shrub else 'trees_planted']+=1


def _playgrounds(m,areas,outer,occupied,block,stats):
    for t,p,key in areas:
        if t.get('leisure') not in ('playground','pitch','fitness_station'):
            continue
        safe=p.intersection(outer).difference(occupied)
        if safe.area<25:
            continue
        q=safe.representative_point()
        x,z=q.x,q.y
        if t['leisure']=='pitch':
            inner=p.buffer(-.8)
            line=inner.difference(inner.buffer(-.10)).intersection(outer)
            _paint_slab(m,line,.019,(207,214,190))
            stats['sports_courts']+=1
        elif safe.covers(box(x-2,z-2,x+2,z+2)):
            # Compact, open equipment stays wholly inside the surveyed play area.
            for xx in (x-1.4,x+1.4):
                for zz in (z-.65,z+.65):
                    m.box(xx,0,zz,.095,2.3,.095,(127,155,113))
                    block(Point(xx,zz).buffer(.08,quad_segs=2))
            m.box(x,2.22,z,3.,.12,.13,(174,138,88))
            for xx in (x-.6,x+.6):
                for zz in (z-.18,z+.18):
                    m.box(xx,.52,zz,.022,1.7,.022,(109,124,119))
                m.box(xx,.46,z,.47,.075,.44,(183,143,86))
            stats['playgrounds']+=1


def build(m,xml,local,core,old_skyline,boundary,block,*,register_car=None,facade=None,features=None,block_water=None):
    """Append the full OSM district without rebaking the detailed central scene.

    Geometry remains in the renderer's normal spatial batches. The callback can
    own an address-specific building volume, including its roof, by returning
    true. Collisions and the offline map use the same water/deck footprints.
    """
    stats={key:0 for key in ('buildings','building_parts','facades','passages','canopies','bridges',
                             'lane_dashes','zebra_bars','trees_mapped','trees_planted','shrubs','lamps',
                             'benches','bins','bus_stops','bus_shelters','cycle_stands','access_posts',
                             'sports_courts','playgrounds')}
    before=sum(len(buf)//72 for buf in m.parts.values())
    areas,roads,points=features if features is not None else read_features(xml,local,boundary)
    outer=boundary.difference(core)
    water,decks=water_mask(areas,roads,boundary)
    buildings=_buildings(m,areas,roads,points,boundary,old_skyline,block,facade,stats)
    # Existing skyline footprints also keep planting and surface geometry out of
    # the houses that straddle the old scene's edge.
    all_buildings=unary_union([p for t,p,_ in areas if t.get('building') not in (None,'no','roof')
                              and t.get('location')!='underground'])
    passage_floor=unary_union([_corridor(l,w+.30) for t,l,w,_ in roads if t.get('tunnel')=='building_passage'])
    ground=outer.difference(all_buildings.difference(passage_floor))
    bridge=valaam_bridge.find(areas,roads)
    street_ground=outer
    if bridge is not None and outer.covers(bridge.footprint):
        ground=ground.difference(bridge.footprint)
        street_ground=outer.difference(bridge.footprint)
        bridge.build(m,block)
        stats['bridges']+=1
    else:
        bridge=None
    terrain=_terrain(m,areas,roads,ground,water,decks,bridge=bridge)
    register_wet = block if block_water is None else block_water
    register_wet(water.intersection(outer).difference(decks))
    zubkov = next((p for _,p,key in areas if key == ZUBKOV_DECK), None)
    _waterfront(m,water,decks,outer,boundary,plaza_connected_water(areas),block,stats,bridge,zubkov=zubkov)
    drive=_street_edges(m,roads,street_ground,water,decks,block,stats)
    stats['tactile_pads']=_tactile_paving(m,points,roads,drive,ground.difference(water.difference(decks)))
    mapped,shelters=_street_furniture(m,points,roads,outer,all_buildings,water,drive,
                                     terrain.get('walk',Polygon()),block,stats)
    pavement=unary_union([_corridor(l,w+1.25) for _,l,w,_ in roads])
    occupied=all_buildings.buffer(1.2).union(pavement).union(water.buffer(1.1)).union(shelters.buffer(.6))
    _planting(m,areas,outer,occupied,mapped,block,stats)
    _playgrounds(m,areas,outer,all_buildings.union(pavement),block,stats)
    import outer_parking
    stats['parking']=outer_parking.build(m,areas,roads,points,outer,register_car)
    stats.update(areas=len(areas),road_segments=len(roads),tagged_nodes=len(points),
                 terrain_m2=round(ground.difference(water.difference(decks)).area,1),
                 road_m=round(sum(l.intersection(boundary).length for t,l,_,_ in roads if t['highway'] not in FOOTWAYS),1),
                 footpath_m=round(sum(l.intersection(boundary).length for t,l,_,_ in roads if t['highway'] in FOOTWAYS),1),
                 triangles=sum(len(buf)//72 for buf in m.parts.values())-before,batches=len(m.parts))
    return stats
