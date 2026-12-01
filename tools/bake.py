"""Build the bundled scene from OSM XML. Usage: python tools/bake.py region.osm[.gz]."""
import gzip
import json
import math
import random
import numpy as np
import sys
import xml.etree.ElementTree as ET
from io import BytesIO
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont, ImageFilter
from shapely import affinity
from shapely.geometry import Point, Polygon, LineString, box
from shapely.ops import polygonize, unary_union
from geometry import Mesh
from photohuman import build_avatar
from plaza import south_front, collision_footprint, replaces_wall as south_replaces_wall
from plaza import entry_surfaces, west_side
import east_trib
import avenue
import north_walk
import west_water
import south_parking
import plaza_south
import plaza_north_portals
import plaza_portals
import plaza_roof
import plaza_interior
import plaza_water
import southeast_corner
import block_w_grishchenko
import block_w_petergof55
import block_w_school509
import east_housing as house_facades
from pearl_centre import build_centre
import embankment
import district_extra_matisov
import district_map
import street_light
import urban_trees
import street_materials
import parked_cars
from vehicle_spawns import VehicleSpawns
import canal_housing
import kb_storefront
import road_markings
import outer_district
import katernikov
import katernikov_street
import district_light
import valaam_bridge
import katernikov_materials
import katernikov_odd
import outer_surroundings
import district_houses_west
import west_landmark
import climb_fences

assets=Path(__file__).resolve().parents[1]/'app/src/main/assets'
assets.mkdir(exist_ok=True,parents=True)
source=Path(sys.argv[1])
with (gzip.open if source.suffix=='.gz' else open)(source,'rb') as stream:
    xml=ET.parse(stream)
rng=random.Random(168301122)
def local(lon,lat):
    return ((lon-30.145)*55995.,(59.853-lat)*111410.)
deltas=[(30.137427,59.856071),(.016010,.003742),(.005850,-.003358),(.000300,-.009275),(-.026848,.000633),(-.000671,.004348),(.005286,.002321),(-.000033,.001375)]
lon=lat=0
outline=[]
for dx,dy in deltas:
    lon+=dx;lat+=dy
    outline.append(local(lon,lat))
boundary=Polygon(outline)
near_plaza=box(-187,340,85,526).intersection(boundary)
collision_extent=boundary.buffer(8)
scene=box(-340,170,220,650)
skyline=scene.buffer(155,join_style='mitre')
tags=lambda el:{v.get('k'):v.get('v') for v in el.findall('tag')}
nodes={e.get('id'):local(float(e.get('lon')),float(e.get('lat'))) for e in xml.findall('node')}
ways={e.get('id'):(tags(e),[nodes[n.get('ref')] for n in e.findall('nd') if n.get('ref') in nodes]) for e in xml.findall('way')}
areas=[]
lines=[]
used=set()
def polys(g):
    if g.is_empty: return []
    if g.geom_type=='Polygon': return [g]
    return [p for child in getattr(g,'geoms',[]) for p in polys(child)]
for rel in xml.findall('relation'):
    t=tags(rel)
    if t.get('type')!='multipolygon' or not set(t)&{'building','natural','landuse','leisure','amenity'}: continue
    def collect(role):
        ids=[m.get('ref') for m in rel.findall('member') if m.get('type')=='way' and (m.get('role') or 'outer')==role]
        pieces=[LineString(ways[i][1]) for i in ids if i in ways and len(ways[i][1])>1]
        return unary_union(list(polygonize(pieces))),ids
    ext,ids=collect('outer')
    holes,_=collect('inner')
    geom=ext.difference(holes)
    for p in polys(geom if t.get('building') and geom.intersects(skyline) else geom.intersection(scene)):
        areas.append((t,p,'r'+rel.get('id')))
    if not ext.is_empty: used.update(ids)
for key,(t,pts) in ways.items():
    if len(pts)<2: continue
    line=LineString(pts)
    if not line.intersects(skyline if t.get('building') else scene): continue
    if len(pts)>3 and pts[0]==pts[-1] and key not in used:
        footprint=Polygon(pts).buffer(0)
        for p in polys(footprint if t.get('building') else footprint.intersection(scene)):
            areas.append((t,p,key))
    if t.get('highway') and t.get('area')!='yes' and t.get('tunnel')!='yes':
        lines.append((t,line.intersection(scene),key))

m=Mesh()
m.drape=embankment.drape
ground=Image.new('RGB',(2048,2048),(157,166,127))
sx0,sz0,sx1,sz1=scene.bounds
def pix(x,z):return (round((x-sx0)/(sx1-sx0)*2047),round((z-sz0)/(sz1-sz0)*2047))
def paint(g,col,*,target=ground):
    draw=ImageDraw.Draw(target)
    for p in polys(g):
        if not p.interiors:
            draw.polygon([pix(*v) for v in p.exterior.coords],fill=col)
        else:
            mask=Image.new('1',target.size)
            pencil=ImageDraw.Draw(mask)
            for j,r in enumerate([p.exterior,*p.interiors]):
                pencil.polygon([pix(*v) for v in r.coords],fill=j==0)
            target.paste(col,(0,0,*target.size),mask)
roads=[]
asphalt_sidewalks = []
matisov_compacted_spur = None
matisov_paved_links = []
asphalt_walk_color = (108, 110, 110)
west_surface_ways = {'245346021', '661847587', '661847588', '1188332263', '1188332390'}


def clean_num(s,default):
    try: return float(str(s).split(';')[0].split(' ')[0])
    except (ValueError,TypeError): return default
for t,l,key in lines:
    typ=t['highway']
    if typ in ['construction','proposed','platform']:continue
    foot=typ in ['footway','path','pedestrian','steps','cycleway','track']
    width=clean_num(t.get('width'),(2.1 if foot else 4.6 if typ=='service' else 6.4 if typ=='residential' else max(6.8,clean_num(t.get('lanes'),2)*3.25)))
    if key in west_surface_ways:
        t = {**t, '_west_surface': t.get('surface')}
    elif key == '1002818258':
        # The north sidewalk ends at the asphalt crossing 1002818259.
        t = {**t, '_preserve_asphalt': True}
    cap = 2 if key in ('661847587', '661847588') else 1
    pavement = l.buffer(width/2,cap_style=cap)
    roads.append((foot,t,l,pavement,width))
    if foot and key in ('236510901', '373599089') and t.get('surface') == 'asphalt':
        asphalt_sidewalks.append(pavement)
    elif foot and key == '440700686' and t.get('surface') == 'compacted':
        matisov_compacted_spur = pavement
    elif foot and key in ('440700688', '978966762') and t.get('surface') == 'paving_stones':
        matisov_paved_links.append(pavement)
for t,p,key in areas:
    if t.get('landuse') in ['residential','retail','commercial','industrial'] or 'building' in t:paint(p,(192,190,178))
    if t.get('natural')=='water':paint(p,(96,153,155))
for t,p,key in areas:
    if t.get('parking')=='surface':paint(p,(122,126,125))
    if 'area:highway' in t or t.get('highway')=='pedestrian':paint(p,(170,125,108) if t.get('surface')=='paving_stones' else (183,179,165))
driveways=unary_union([surface for foot,_,_,surface,_ in roads if not foot])
for foot,t,l,p,w in sorted(roads,key=lambda r:r[0]):
    color=(191,184,167) if foot else (106,110,112)
    border=p.buffer(.22)
    # An OSM crossing also describes a pedestrian route across the carriageway.
    # Preserve its asphalt under the zebra, including at the sidewalk boundary.
    west_surface = t.get('_west_surface')
    if west_surface == 'paving_stones':
        color = (171, 128, 111)
    elif west_surface == 'asphalt':
        color = asphalt_walk_color
    asphalt_crossing = t.get('footway')=='crossing' and t.get('surface','asphalt')=='asphalt'
    if foot and (west_surface or asphalt_crossing or t.get('_preserve_asphalt')):
        border=border.difference(driveways)
        p=p.difference(driveways)
    paint(border,(171,170,156))
    paint(p,color)
    # Road paint is metric material-37 geometry, not pixels in ground.webp.
for t,p,key in areas:
    if t.get('area:highway')=='footway' and t.get('surface')=='paving_stones':paint(p,(168,119,106))
grass=[]
for t,p,key in areas:
    if t.get('landuse') in ('grass','meadow') or t.get('leisure') in ('garden','park') or t.get('natural') in ('wood','scrub','grassland'):
        paint(p,(131,151,92));grass.append(p)
# Red brick follows the full storefront up to the drop-off lane in the
# 2025/26 panoramas. The grey landing is emitted as geometry above this
# paving so the filtered ground texture keeps a clean edge.
south_mall=next(poly for _,poly,key in areas if key=='168301122')
front_walk=box(-151,456.8,41,476.8).difference(south_mall).difference(unary_union(grass))
paint(front_walk.difference(driveways),(163,112,96))
# Crossings are emitted once, clipped to the actual carriageways, below.

obstacles=[]
supports=[]
vehicle_spawns=VehicleSpawns()
shadow=Image.new('L',ground.size);sd=ImageDraw.Draw(shadow)
def shade(g,amount):
    for p in polys(g):
        sd.polygon([pix(*v) for v in p.exterior.coords],fill=amount)
raised=[]
fence_segments=[]
def block(poly,height=None,*,step=True,climb=()):
    if climb and (height is None or step):
        raise ValueError('Climbable fences require a finite non-step solid')
    ids=[]
    for p in polys(poly.intersection(collision_extent)):
        rings=[[list(v) for v in r.coords] for r in [p.exterior,*p.interiors]]
        if height is None:
            ids.append(len(obstacles))
            obstacles.append(rings)
        else:
            ids.append(len(raised))
            raised.append([rings,height] if step else [rings,height,False])
            if climb:
                climb_fences.register(fence_segments,len(raised)-1,p,height,climb)
    return ids
bridges = unary_union([p for _, t, _, p, _ in roads if t.get('bridge') not in (None, 'no')])
district_features=outer_district.read_features(xml,local,boundary)
connected_canal=outer_district.plaza_connected_water(district_features[0])
shore_guards=[]
surface_shore_guards=[]

def block_water(wet):
    first=len(obstacles)
    block(wet)
    for rings in obstacles[first:]:
        sample=Polygon(rings[0],rings[1:]).representative_point()
        if connected_canal.covers(sample):
            shore_guards.append(rings[0])


for t, p, key in areas:
    if t.get('natural') == 'water' and p.intersects(boundary):
        first=len(obstacles)
        block_water(p.difference(bridges))
        if key == embankment.CANAL_WAY_ID:
            surface_shore_guards.extend(rings[0] for rings in obstacles[first:])
        else:
            for pond in polys(p.intersection(scene).difference(bridges)):
                m.slab(pond, .016, (72, 112, 113), 11)
cherokova_passage=next((outer_district._corridor(line,width+.30)
                       for tags_,line,width,key_ in district_features[1]
                       if key_=='530405522' and tags_.get('tunnel')=='building_passage'),None)
residential_doors=[Point(pos) for t,pos,_ in district_features[2]
                   if t.get('entrance') in ('staircase','main','yes','shop','service')]
buildings=[]
mall_footprint=None
for t,p,key in areas:
    if not t.get('building') or t.get('building') in ('roof','no') or t.get('location')=='underground': continue
    h=clean_num(t.get('height'),clean_num(t.get('building:levels'),8 if t.get('building')=='apartments' else 1)*3.05+.6)
    h=house_facades.height(p,key,h)
    h=canal_housing.height_for(key,p,h)
    mall=key=='168301122'
    h=16.4 if mall else h
    buildings.append((p,h))
    passage=(cherokova_passage if key=='258783194' else house_facades.covered_passage(p,key,ways))
    if not mall and not block_w_grishchenko.add_site(m,p,key,scene,block):
        block(p if passage is None else p.difference(passage))
    shade(affinity.translate(p,xoff=h*.31,yoff=-h*.32),54)
    color=rng.choice([(216,196,170),(191,168,148),(217,211,192),(205,173,148)])
    name=t.get('building:colour','').lower()
    if name.startswith('#') and len(name)==7:
        try:color=tuple(int(name[i:i+2],16) for i in (1,3,5))
        except ValueError:pass
    elif name in ('white','grey','beige','brown','orange','red'):
        color={'white':(225,222,211),'grey':(173,177,175),'beige':(218,198,171),'brown':(166,133,115),'orange':(193,145,111),'red':(171,116,96)}[name]
    if key=='76132436':
        build_centre(m,p)
        shade(affinity.translate(p,xoff=6.,yoff=-6.),68)
        continue
    if mall:
        mall_footprint=p
        east = east_trib.plaza_east_path(p)
        for a,b in zip(p.exterior.coords,list(p.exterior.coords)[1:]):
            if north_walk.replaces_wall(a,b):continue
            if south_replaces_wall(a,b):continue
            if west_side(m, a, b, h, h):continue
            if east_trib.plaza_east_edge(east, a, b):
                east_trib.plaza_wall(m, east, a, b, h, h)
                continue
            length=math.dist(a,b)
            m.quad((a[0],.02,a[1]),(b[0],.02,b[1]),(b[0],h,b[1]),(a[0],h,a[1]),(242,243,239),3,[(0,0),(length,0),(length,h),(0,h)])
    elif west_water.substation(m, p, key, h):
        continue
    elif key == west_landmark.OSM_ID:
        west_landmark.build(m, p, ways)
        continue
    elif (block_w_school509.build_facade(m,p,key,t,0,h)
          or block_w_grishchenko.build_facade(m,p,key,t,0,h)
          or block_w_petergof55.build_facade(m,p,key,t,0,h,block=block)):
        continue
    elif district_houses_west.build_facade(m,p,key,t,0,h,passage=passage,doors=residential_doors):
        continue
    elif canal_housing.build_walls(m,p,key,h):
        if key=='r2954300':kb_storefront.build(m,p,block)
    elif key in house_facades.ADDRESSES:
        if house_facades.building(m,p,h,key,passage=passage):
            continue
    else:
        mat=13 if t.get('building')=='apartments' and h>5 else 2 if h>5 else 7
        if key in canal_housing.BLOCKS:mat=19
        if t.get('name') in ('Coffee SOS','Веломарка'):mat=15
        # The east generator enclosure meets the ground at the service approach.
        wall_base = 0. if key == '1002818262' else .02
        m.walls(p,wall_base,h,color,mat)
    if (t.get('roof:shape')=='pyramidal' and not p.interiors
            and all(p.covers(LineString([p.centroid.coords[0],v])) for v in p.exterior.coords)):
        x0,z0,x1,z1=p.bounds
        apex=(p.centroid.x,h+clean_num(t.get('roof:height'),min(x1-x0,z1-z0)*.24),p.centroid.y)
        for a,b in zip(p.exterior.coords,list(p.exterior.coords)[1:]):
            first,second=(b,a) if p.exterior.is_ccw else (a,b)
            m.tri((first[0],h,first[1]),(second[0],h,second[1]),apex,(120,128,125))
        continue
    roof=p.difference(unary_union([Polygon(ways[key][1]) for key in plaza_roof.SKYLIGHTS])) if mall else p
    for piece in polys(roof):
        m.slab(piece,h,(144,150,148))
    if mall:
        # The south photo skin already includes the parapet. A second OSM
        # strip on the same plane would cross its panels and entrance glass.
        for a,b in zip(p.exterior.coords,list(p.exterior.coords)[1:]):
            if south_replaces_wall(a,b):continue
            m.quad((a[0],h,a[1]),(b[0],h,b[1]),(b[0],h+.33,b[1]),(a[0],h+.33,a[1]),(208,210,204))
    else:
        m.walls(p,h,h+.33,(208,210,204))
    if h>15 and not mall:
        for porch in polys(p.buffer(-.55)):
            m.walls(porch,h+.32,h+.88,(151,156,153))

supports.extend(south_front(m,mall_footprint,block,open_entry=True,open_drums=True))
print('Mapped mall skylights, horizontal area m²:',round(plaza_roof.build(m,ways,mall_footprint,16.4),1))
# Text sits on the roofline above the main entrance.
font_directory=Path('C:/Windows/Fonts')
font_path=font_directory/'arialbd.ttf'
font=ImageFont.truetype(str(font_path) if font_path.exists() else 'DejaVuSans-Bold.ttf',84)
sign=Image.new('RGBA',(512,512))
sign_draw=ImageDraw.Draw(sign)
for row,(name,bg,fg) in enumerate([('P   →',(44,92,129),(246,246,232)),('COFFEE SOS',(54,62,52),(233,224,195)),('ВЕЛОМАРКА',(61,68,70),(227,216,174)),('ВХОД',(87,83,69),(241,235,214))]):
    size=[94,63,59,78][row]
    face=ImageFont.truetype(str(font_path) if font_path.exists() else 'DejaVuSans-Bold.ttf',size)
    sign_draw.rectangle((0,row*128,511,row*128+127),fill=bg+(255,))
    sign_draw.text((256,row*128+64),name,anchor='mm',font=face,fill=fg+(255,))
regular_font=font_directory/'arial.ttf'
elevation_atlas=katernikov_materials.pack(canal_housing.add_to_signs(sign),
                          regular_font if regular_font.exists() else 'DejaVuSans.ttf',
                          font_path if font_path.exists() else 'DejaVuSans-Bold.ttf')
kb_storefront.paint_signs(elevation_atlas)
elevation_atlas.save(assets/'sign.png')
house_facades.pack(assets/'cladding.jpg')
with Image.open(Path(__file__).with_name('surfaces-base.jpg')) as surface_source:
    import open_city_materials
    atlas=open_city_materials.pack_into(surface_source.convert('RGB'))
    katernikov_odd.pack_into(atlas).save(assets/'surfaces.webp',lossless=True,method=4)
def plaque(x,y,z,width,height,row):
    lo=row*.25+.004;hi=(row+1)*.25-.004
    m.quad((x-width/2,y,z),(x+width/2,y,z),(x+width/2,y+height,z),(x-width/2,y+height,z),(255,255,255),6,[(0,hi),(1,hi),(1,lo),(0,lo)])
for t,p,key in areas:
    if t.get('name') not in ('Coffee SOS','Веломарка') or not t.get('building'):continue
    a,b,c,d=p.bounds;mid=(a+c)*.5
    y=clean_num(t.get('height'),3.15)
    m.box(mid,y-.56,d+.11,min(c-a,6.9),.63,.36,(64,66,57))
    plaque(mid,y-.49,d+.302,min(c-a,6.65),.47,1 if t['name']=='Coffee SOS' else 2)
    m.box(mid,1.02,d+.16,min(3.2,c-a),.11,.49,(159,139,103))
for xx in (-65.3,-27.9):
    m.box(xx,0,467.4,1.22,.12,.65,(121,124,119))
    m.box(xx,.12,467.4,1.08,2.30,.18,(82,86,82))
    plaque(xx,1.72,467.51,.99,.52,3)
    m.box(xx,.57,467.52,.87,1.07,.03,(205,192,159))
    for n in range(4):m.box(xx,1.46-.16*n,467.548,.62-.06*n,.032,.015,(111,116,106))
    block(box(xx-.55,467.22,xx+.55,467.58))
# Bicycle stands are visible on the east side of the recessed entrance.
for xx in np.arange(-35.8,-30.7,.8):
    for zz in (466.8,467.55):m.box(xx,0,zz,.065,.78,.065,(157,163,158))
    m.box(xx,.76,467.175,.065,.065,.80,(180,183,172))
    block(box(xx-.065,466.76,xx+.065,467.59))
for j,(x,bike_paint) in enumerate([(-34.5,(68,99,108)),(-33.2,(149,66,52)),(-30.4,(114,126,75))]):
    vehicle_spawns.bike(f'plaza-bike-rack:{j}',x,468.75,0,bike_paint)
# Pale concrete hemispheres divide the drop-off lane from the red pedestrian square.
for xx in np.arange(-86,-7,3.2):
    if abs(xx+48)<3.6:continue
    zz=480.65
    tiers=[]
    for j in range(6):
        a=(j/5)*math.pi*.5;r=max(.012,.38*math.cos(a))
        tiers.append((xx,.022+.33*math.sin(a),zz,r,r))
    m.rings(tiers,(223,219,201),n=12)
    shade(Point(xx+.16,zz-.11).buffer(.405),71)
    block(Point(xx,zz).buffer(.335,quad_segs=5),.33)
for xx,zz in [(-81,485),(17,486)]:
    m.box(xx,0,zz,.105,2.3,.105,(116,123,121))
    m.box(xx,1.73,zz,1.01,.56,.07,(97,102,97));plaque(xx,1.75,zz+.045,.96,.52,0)

# Low-poly street furniture and cars, with baked contact shadows.
canopies=street_light.CanopyShadows(assets/'foliage.png')
def lamp(x,z):
    street_light.lamp(m,x,z,x>85 or z>525,block,shade)
def bench(x,z):
    for offset in (-.20,0,.20):m.box(x,.44,z+offset,1.85,.09,.15,(156,114,77))
    for offset in (-.64,.64):m.box(x+offset,0,z,.095,.48,.48,(72,78,74))
    m.box(x,.77,z+.25,1.85,.13,.09,(156,114,77))
    supports.append([x-.94,z-.29,x+.94,z+.31,.53])
def foliage(x,z,size,radius,low=0,shrub=False):
    angle=rng.random()*math.pi
    # Cutout planes have baked directional light, individual leaves and open sky holes.
    for offset in (0,math.pi/3,2*math.pi/3):
        dx=math.cos(angle+offset)*radius;dz=math.sin(angle+offset)*radius
        u0,u1=(.502,.998) if shrub else (.002,.498)
        m.quad((x-dx,low,z-dz),(x+dx,low,z+dz),(x+dx,low+size,z+dz),(x-dx,low+size,z-dz),
               (242,246,226),10,[(u0,.997),(u1,.997),(u1,.003),(u0,.003)])
def tree(x,z,size,unplantable=unary_union(
        [surface for _,_,_,surface,_ in roads] + [p for p,_ in buildings]
        + [p for t,p,_ in areas if t.get('natural')=='water'])):
    point=Point(x,z)
    distance=near_plaza.distance(point)
    if unplantable.contains(point):
        rng.random()  # Preserve the deterministic layout of subsequent site features.
        return
    segments=m.breakable('tree',block(point.buffer(.13,quad_segs=4)),x,z,.26,size)
    with m.mark_breakable_mesh(segments):
        if distance<=42:
            raised=.112 if -108<x<5 and 482<z<555 and any(p.contains(point) for p in grass) else 0.
            urban_trees.place(m,x,z,size,rng.random()*math.tau,distance,raised)
        else:
            m.rings([(x,0,z,.12,.12),(x,size*.27,z,.085,.085)],(99,88,67),n=6)
            foliage(x,z,size,size*.39)
    canopies.draw(shadow,pix,x,z,size)
for e in xml.findall('node'):
    x,z=nodes[e.get('id')]
    if not scene.contains(Point(x,z)):continue
    t=tags(e)
    if t.get('amenity')=='bench':bench(x,z)
    if t.get('highway')=='street_lamp':lamp(x,z)
    if t.get('natural')=='tree':tree(x,z,rng.uniform(4,6.5))
greens=unary_union(grass)
road_surface=unary_union([p for _,_,_,p,_ in roads])
grass_mesh=Mesh(cell=14)
raised_lawns=unary_union([p for p in grass if p.area>=10 and p.intersects(box(-108,480,4,555))])
from shapely.prepared import prep
raised_ground=prep(raised_lawns)
grass_mesh.drape=lambda x,z,mat:embankment.drape(x,z,mat)+(.112 if raised_ground.contains(Point(x,z)) else 0.)
tufts=street_materials.grass_geometry(grass_mesh,greens,road_surface,unary_union([p for p,_ in buildings]),near_plaza)
print('Mapped grass tufts:',tufts)
for p in grass:
    if p.area<10:continue
    for i in range(min(22,int(p.area/80))):
        x=rng.uniform(p.bounds[0],p.bounds[2]);z=rng.uniform(p.bounds[1],p.bounds[3])
        pt=Point(x,z)
        if p.contains(pt) and not road_surface.contains(pt) and all(not g.contains(pt) for g,_ in buildings):
            if -108<x<5 and 482<z<555:foliage(x,z,rng.uniform(.5,1.05),rng.uniform(.50,.88),0,True)
            # Photos show open grass banks along the canal and lawns around
            # the landmark office. Keep mapped trees, leave those sightlines open.
            elif not (-83<x<-16 and z<364 or 102<x<205 and 466<z<530):
                tree(x,z,rng.uniform(3.7,6.8))
    if p.intersects(box(-108,480,4,555)):
        for dist in np.arange(1,p.exterior.length,1.25):
            pt=p.exterior.interpolate(dist)
            if 483<pt.y<552 and -105<pt.x<3:
                inner=p.representative_point();vec=np.array([inner.x-pt.x,inner.y-pt.y]);vec=vec/max(1,np.linalg.norm(vec))
                xx,zz=np.array([pt.x,pt.y])+vec*.62
                if p.contains(Point(xx,zz)):
                    foliage(xx,zz,rng.uniform(.38,.69),rng.uniform(.30,.54),0,True)
                    shade(Point(xx+.17,zz-.11).buffer(.41),68)
        m.walls(p,0,.13,(188,183,164))
        block(p,.112)
        m.slab(p,.112,(255,255,255),1,lambda x,z:((x-sx0)/(sx1-sx0),(z-sz0)/(sz1-sz0)))
        for edge in polys(p.difference(p.buffer(-.18))):m.slab(edge,.13,(194,190,177))
for x,z in [(-111,474),(-79,475),(-21,474),(13,474),(63,449),(63,422),(-166,441)]: lamp(x,z)
# Flowering shrubs and low round concrete planters from the pedestrian walk reference.
for x,z in [(-66.4,474),(-30.2,474),(-15.4,473),(27.6,474),(41.7,487.3),(46.7,490.7)]:
    m.rings([(x,.02,z,.59,.59),(x,.11,z,.65,.65),(x,.34,z,.73,.73),(x,.41,z,.72,.72),(x,.41,z,.56,.56),(x,.33,z,.53,.53)],(200,193,176),n=18)
    foliage(x,z,.85,.62,.32,True)
    for j in range(14):
        angle=rng.uniform(0,math.tau);r=rng.uniform(.03,.40)
        xx=x+math.cos(angle)*r;zz=z+math.sin(angle)*r;yy=.76+rng.uniform(0,.15)
        m.rings([(xx,yy,zz,.025,.026),(xx,yy+.035,zz,.060,.049),(xx,yy+.084,zz,.030,.026)],(232,227,191),n=5)
    block(Point(x,z).buffer(.68,quad_segs=5),.41)
# Leave two open crossings between the mall forecourt and the parking lanes.
for x,z in [(-64,508),(-37,508),(-67,522),(-33,522)]:
    m.rings([(x,0,z,.15,.15),(x,.50,z,.145,.145),(x,.61,z,.145,.145),(x,.67,z,.125,.125)],(81,88,88),n=10)
    m.rings([(x,.53,z,.149,.149),(x,.568,z,.149,.149)],(202,199,182),n=10)
    shade(Point(x+.17,z-.12).buffer(.18),57)
    block(Point(x,z).buffer(.145,quad_segs=4),.67)
vehicle_rng=random.Random(51023)
parked={}
parking_stalls=[]
for t,p,key in areas:
    if t.get('parking')!='surface':continue
    for z in range(int(p.bounds[1])+4,int(p.bounds[3])-3,14):
        for x in range(int(p.bounds[0])+3,int(p.bounds[2])-2,3):
            stall=box(x-1.37,z-2.45,x+1.37,z+2.45)
            if not p.contains(stall) or road_surface.intersects(stall) or greens.intersects(stall):continue
            parking_stalls.append((x,z,p))
            if vehicle_rng.random()<.58:
                name=parked_cars.park(x,z,vehicle_rng,vehicle_spawns.car,f'central-bay:{key}:{x}:{z}',
                                      p,road_surface,greens,near_plaza.distance(Point(x,z))<38)
                if name:parked[name]=parked.get(name,0)+1
print('Parked vehicles:',parked,flush=True)
east_trib.decorate(m,areas,roads,block,shade,plaque)
avenue.decorate(m,areas,roads,block,shade,plaque)
supports.extend(north_walk.decorate(m,areas,roads,block,shade,plaque,paint=paint,open_portals=True) or [])
west_water.decorate(m,areas,roads,block,shade,plaque)
south_parking.decorate(m,areas,roads,block,shade,plaque)
plaza_south.drainage(m,areas)
southeast_corner.decorate(m,areas,roads,block,shade,plaque,vehicle_spawns.bike)
print('Geometric road paint:',road_markings.decorate(m,areas,roads,parking_stalls),flush=True)
soft_shadow=Image.blend(shadow.filter(ImageFilter.GaussianBlur(3.1)),shadow,.64)
base_rgb=np.asarray(ground,dtype=np.int16)
red,green,blue=base_rgb.transpose(2,0,1)
# Keep surface identity independent of baked illumination. Alpha carries
# the mipmapped material index in the existing ground texture fetch.
surface=np.select([red-green>19,green-blue>27,red>153],[32,96,160],default=224).astype(np.uint8)
shadow_tint = Image.new('RGB',ground.size,(37,51,64))
shadow_mask = soft_shadow.point(lambda v:min(255,round(v*1.54)))
ground = Image.composite(shadow_tint,ground,shadow_mask)
ground.putalpha(Image.fromarray(surface))
ground_path = assets/'ground.webp'
mapped_walk_surfaces = []
for sidewalk in asphalt_sidewalks:
    mapped_walk_surfaces.append((sidewalk, asphalt_walk_color, 224))
if matisov_compacted_spur is not None:
    spur = matisov_compacted_spur.difference(unary_union(matisov_paved_links))
    mapped_walk_surfaces.append((spur, (166, 153, 123), 96))
if not mapped_walk_surfaces:
    ground.save(ground_path,quality=92,method=4)
else:
    # Preserve the decoded atlas outside the mapped paths.
    original = BytesIO()
    ground.save(original,format='WEBP',quality=92,method=4)
    with Image.open(original) as decoded:
        for shape, color, material in mapped_walk_surfaces:
            pavement = Image.new('L',ground.size)
            paint(shape.difference(driveways),255,target=pavement)
            selected = Image.fromarray((np.asarray(pavement) > 0) & (surface == 160))
            finish = Image.composite(shadow_tint,Image.new('RGB',ground.size,color),shadow_mask)
            finish.putalpha(material)
            decoded.paste(finish,(0,0),selected)
        decoded.save(ground_path,lossless=True,method=6)
m.drape=None
district_map.render_full(assets,xml,local,boundary,district_features)
canal=unary_union([poly for _,poly,key in areas if key==embankment.CANAL_WAY_ID])
for part in polys(canal):
    m.slab(part,embankment.WATER_LEVEL,(72,112,113),11)
embankment.terrain(m,scene,canal)
district_extra_matisov.build(m, block)
district_features=katernikov.garden(m,district_features,block,grass_mesh)
katernikov_street.decorate(m,district_features,block,vehicle_spawns.car)
grass_mesh.write(assets/'grass.bin')
interior=plaza_interior.build(m,mall_footprint)
entry_steps,entry_lintels=entry_surfaces(open_drums=True)
interior['decks'].extend(entry_steps)
interior['walls'].extend(entry_lintels)
plaza_north_portals.append_surfaces(interior)
interior['portals']=plaza_portals.metadata()
shell,*holes=interior['region']
mall_shell=collision_footprint(mall_footprint).difference(Polygon(shell,holes))
for portal in plaza_north_portals.ENTRANCES:
    # The opening removes an unlimited-height solid. Restore the shell above each lintel.
    for piece in polys(mall_shell.intersection(portal.aperture)):
        rings=[list(r.coords) for r in (piece.exterior,*piece.interiors)]
        interior['walls'].append([rings,portal.clear_height,plaza_interior.ROOF])
block(mall_shell.difference(plaza_north_portals.openings()))
print('Outer district:',outer_district.build(m,xml,local,scene,skyline,boundary,block,
                                              register_car=vehicle_spawns.car,features=district_features,block_water=block_water,
                                              facade=katernikov.build_facade),flush=True)
print('Outside the walking boundary:',outer_surroundings.build(m,xml,local,boundary,skyline,core=scene),flush=True)
water_mask,decks=outer_district.water_mask(*district_features[:2],boundary)
water=plaza_water.build(m,water_mask,decks,boundary,connected_canal)
water['shoreGuards']=shore_guards
water['surfaceShoreGuards']=surface_shore_guards
for support in supports:
    x0,z0,x1,z1,y=support
    support[4]=y+embankment.height((x0+x1)*.5,(z0+z1)*.5)
vehicles=vehicle_spawns.finish(boundary,water_mask,*district_features,obstacles,raised,supports,mall_footprint)
m.write(assets/'world.bin')
skylights=[Polygon(ways[key][1]) for key in plaza_roof.SKYLIGHTS]
bridge=valaam_bridge.find(*district_features[:2])
if bridge is not None and not boundary.difference(scene).covers(bridge.footprint):
    bridge=None
district_light.bake(m,assets/'daylight.webp',gallery=(interior,skylights,boundary),bridge=bridge)
if '--world-only' not in sys.argv:build_avatar(assets/'hero.bin')
fences=climb_fences.with_clear_approaches(fence_segments,boundary,water_mask.difference(decks),
                                          obstacles,raised,supports,embankment.height)
meta={'play':list(boundary.exterior.coords),'obstacles':obstacles,'raised':raised,'supports':supports,'spawn':[-53,518],'yaw':.115,'mall':list(mall_footprint.exterior.coords),'interior':interior,'water':water,
      'climbFences':fences,'vehicles':vehicles,'breakables':m.breakable_metadata()}
print('Climbable fence segments',len(fences),'of',len(fence_segments))
print('Rideable district fleet',len(vehicles),'vehicles')
(assets/'world.json').write_text(json.dumps(meta,separators=(',',':')),encoding='utf8')
print('Play area',boundary.bounds,'square metres',boundary.area,'world triangles',sum(len(b)//72 for b in m.parts.values()),'batches',len(m.parts),'obstacles',len(obstacles))
