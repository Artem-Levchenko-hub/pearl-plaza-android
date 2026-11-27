"""Street-facing apartment elevations, selected by the mapped building, in metres."""
from pathlib import Path
import math
import numpy as np
from PIL import Image, ImageDraw
from shapely import get_parts
from shapely.geometry import LineString, Point, Polygon, box


# Tile, typical metres per six-bay module. Each tile has eight floor strips.
ADDRESSES = {
    '176817694':(0,24.), 'r6187474':(2,23.), 'r6479770':(3,22.),
    'r20751903':(4,23.), '95495626':(6,21.), '95495627':(6,21.),
    '258783194':(5,23.), '258783195':(7,18.), '258783196':(5,23.),
    '258783197':(5,23.), '415277760':(7,18.)
}
DIR=Path(__file__).resolve().parent
STOREYS=3.05
# West and east sections are separate OSM volumes. Relief depths are estimates.
TRIBUTSA_LOGGIAS = {'r6479770': (.27, .43), 'r6187474': (.34, .47)}


def picture_samples(photo, target):
    """Rectified window and balcony photographs from Florstein's Baltic Pearl Centre SPB 01."""
    pic=Image.open(photo).convert('RGB')
    scale=pic.width/1000
    result=Image.new('RGB',(256,256))
    for i,(x,y) in enumerate([(919,372),(937,368),(949,383),(934,404),
                                (954,424),(942,442),(894,383),(883,413)]):
        # Each rectification keeps the variation between different occupied bays.
        quad=[(x,y),(x,y+12),(x+10,y+11),(x+10,y-1)]
        sample=pic.transform((64,128),Image.Transform.QUAD,tuple(a*scale for p in quad for a in p),
                             resample=Image.Resampling.BICUBIC)
        result.paste(sample,((i%4)*64,(i//4)*128))
    result.save(target)


# Physical order of recessed windows, glazed loggias and coloured infill
# across a module. The shades are separated from the lighting baked on walls.
FAMILIES=[
    ((221,218,208),(224,201,137),(132,131,125),(103,115,111),'wggywG'),
    ((180,178,167),(200,192,145),(108,113,111),(97,109,101),'GGGGGG'),
    ((215,211,195),(220,176,100),(125,123,117),(102,112,110),'GwygGw'),
    ((197,191,179),(166,104,72),(105,105,103),(101,110,109),'yGwywg'),
    ((218,218,210),(192,193,186),(102,107,108),(69,85,98),'wwGwgG'),
    ((192,186,171),(177,121,79),(111,96,85),(94,111,120),'yGwGyw'),
    ((215,215,207),(185,185,176),(117,119,116),(74,88,99),'GwgwwG'),
    ((194,185,170),(149,110,86),(112,98,86),(108,120,122),'ywwGgw')
]


def paint_panel(index, samples):
    wall,accent,base,glass,sequence=FAMILIES[index]
    image=Image.new('RGB',(512,512));draw=ImageDraw.Draw(image)
    rng=np.random.default_rng(283+index)
    # Keep a fixed pattern for each street family, within the same frame grid.
    balcony_seed = {0: 3, 2: 8, 3: 12, 6: 0}.get(index)
    def tone(color,delta):
        return tuple(int(np.clip(c+delta,0,255)) for c in color)
    def pane(x,y,w,h,apron,state=None):
        strip=samples[int(rng.integers(len(samples)))].resize((w,h),Image.Resampling.BICUBIC)
        detail=np.asarray(strip,dtype=float)
        med=np.median(detail,axis=(0,1))
        tint=np.array(glass)+rng.uniform(-10,14)
        if index in (4,6): tint+=np.array([-13,-8,10])
        window=(detail-med)*.70+tint
        if state in (4,10):
            curtain = window[2:int(h*.66),3:max(4,w//3)]
            curtain[:] = curtain*.64 + np.array((149,143,131))*.36
        elif state == 12:
            window += np.array((16,6,-4))
        elif state == 14:
            window[int(h*.50):int(h*.67),w//2:w//2+3] *= .79
        image.paste(Image.fromarray(window.clip(0,255).astype('uint8')),(x,y))
        if apron:
            draw.rectangle((x,y+h-int(h*.32),x+w-1,y+h-1),fill=tone(glass,-8+int(rng.integers(-9,10))))
            draw.line((x,y+h-int(h*.32),x+w-1,y+h-int(h*.32)),fill=tone(glass,20))
        for t in np.linspace(0,w-1,max(2,round(w/19)+1)):
            q=x+int(t)
            draw.line((q,y,q,y+h-1),fill=(55,65,68))
            if q<x+w-1:draw.line((q+1,y,q+1,y+h-1),fill=(148,152,145))
        draw.line((x,y+h-2,x+w-1,y+h-2),fill=(59,68,69))
    pos=np.rint(np.linspace(0,512,7)).astype(int)
    for row in range(8):
        y=row*64
        for bay,(x,end) in enumerate(zip(pos,pos[1:])):
            mode=sequence[bay]
            slim_pier=mode=='y' and index in (0,2) and row in (1,2,3,4)
            panel=accent if mode=='y' and not slim_pier else wall
            if row in (5,6):panel=base if mode!='y' else tuple((a+b)//2 for a,b in zip(base,accent))
            if row==7: panel=tone(base,-8)
            draw.rectangle((x,y,end-1,y+63),fill=tone(panel,int(rng.integers(-3,4))))
            if slim_pier:
                draw.rectangle((x,y,x+19,y+63),fill=accent)
            for yy in (y+1,y+31):
                draw.line((x,yy,end-1,yy),fill=tone(panel,-12))
            for xx in range(x+9+(row%2)*17,end,32):
                draw.line((xx,y+2,xx,y+29),fill=tone(panel,-9))
            draw.line((x,y,x,y+63),fill=tone(panel,-17))
            if row==7:
                pane(x+7,y+17,end-x-14,43,False)
                draw.rectangle((x+6,y+8,end-7,y+14),fill=tone(base,14))
                if mode=='y':
                    draw.rectangle((x+9,y+2,end-11,y+8),fill=accent)
                continue
            if mode in 'gG':
                margin=1 if mode=='G' or index==1 else 5
                state = ((balcony_seed + row*7 + bay*3) % 17
                         if balcony_seed is not None and 1 <= row <= 4 else None)
                pane(x+margin,y+2,end-x-2*margin,59,True,state)
                draw.rectangle((x,y+61,end-1,y+63),fill=tone(base,-17))
                if row==0 and index in (0,2,3) and bay in (1,4):
                    draw.rectangle((x+4,y+1,end-5,y+16),fill=accent)
                continue
            wide=mode=='y' and index in (3,5,7)
            opening=48 if wide else 43
            left=x+(end-x-opening)//2
            draw.rectangle((left-3,y+10,left+opening+1,y+49),fill=tone(panel,-50))
            draw.rectangle((left-1,y+12,left+opening,y+48),fill=(191,192,184))
            pane(left+2,y+14,opening-4,31,False)
            draw.line((left-2,y+49,left+opening+2,y+49),fill=tone(panel,18),width=2)
    rgb=np.asarray(image,dtype=np.float32)+rng.normal(0,.95,(512,512,1))
    return Image.fromarray(rgb.clip(0,255).astype('uint8'))


def pack(target):
    with Image.open(DIR/'cladding-base.jpg') as original:
        legacy=original.convert('RGB').crop((0,0,1024,2048))
    source=Image.open(DIR/'house-window-samples.png').convert('RGB')
    samples=[source.crop((x,y,x+64,y+128)) for y in (0,128) for x in range(0,256,64)]
    atlas=Image.new('RGB',(2048,2048))
    atlas.paste(legacy,(0,0))
    for i in range(len(FAMILIES)):
        atlas.paste(paint_panel(i,samples),(1024+512*(i%2),512*(i//2)))
    atlas.save(target,quality=95,subsampling=0)


def wall(m,a,b,lo,hi,tile,module,p=None,loggia_depth=None,*,base_at_grade=False):
    length=math.dist(a,b)
    if length<.04:return
    count=max(1,round(length/module))
    normal=np.array([a[1]-b[1],b[0]-a[0]])/length
    centre=(np.array(a)+b)*.5
    inward = p is not None and p.contains(Point(centre+normal*.045))
    if inward:
        normal=-normal
    front = (normal[0] < -.55 or normal[1] > .55
             or (loggia_depth is not None and normal[0] > .55))
    detailed = (p is not None and length > 10 and centre[0] < 375 and front
                and (tile in (0, 2, 4) or loggia_depth is not None))
    relief = .47 if loggia_depth is None else loggia_depth
    varied = detailed and tile in (0, 2, 3)
    parts=max(1,round((hi-lo)/STOREYS))
    left=1024+512*(tile%2);upper=512*(tile//2)
    runs=[]
    for i,mode in enumerate(FAMILIES[tile][4]):
        depth = relief if detailed and mode in 'gG' else 0.
        if runs and runs[-1][2]==depth:runs[-1]=(runs[-1][0],i+1,depth)
        else:runs.append((i,i+1,depth))
    def at(t,y,out):
        return (a[0]+(b[0]-a[0])*t+normal[0]*out,y,
                a[1]+(b[1]-a[1])*t+normal[1]*out)
    for floor in range(parts):
        y1=lo+(hi-lo)*floor/parts
        y2=lo+(hi-lo)*(floor+1)/parts
        row=7 if floor==0 and lo<1 else (6 if floor==1 and lo<1 else
            (5 if floor==2 and lo<1 else (0 if floor==parts-1 else 1+int(floor+round(lo/STOREYS))%4)))
        u0=(left+.6)/2048;u1=(left+511.4)/2048
        if length<.55*module:u1=u0+(u1-u0)*max(.10,length/module)
        for j in range(count):
            for start,end,depth in runs:
                s,e=(j+start/6)/count,(j+end/6)/count
                x0,x1=u0+(u1-u0)*start/6,u0+(u1-u0)*end/6
                edge_run = (j == 0 and start == 0) or (j == count-1 and end == 6)
                if row == 7 or (loggia_depth is not None and edge_run):
                    depth = 0.
                sample = row
                if varied and depth and 1 <= row <= 4:
                    # Typical rows share their frame grid and have different glass crops.
                    sample = 1 + (int(a[0] - a[1]) + floor + 3*j + start) % 4
                v0 = (upper + sample*64 + 63.) / 2048
                v1 = (upper + sample*64 + 1.) / 2048
                m.quad(at(s,y1,depth),at(e,y1,depth),at(e,y2,depth),at(s,y2,depth),
                       (250,250,248),34,[(x0,v0),(x1,v0),(x1,v1),(x0,v1)])
                if depth:
                    for at_end, reverse in ((s, inward), (e, not inward)):
                        side = (at(at_end,y1,0), at(at_end,y1,depth), at(at_end,y2,depth),
                                at(at_end,y2,0))
                        if loggia_depth is not None and reverse:
                            side = side[::-1]
                        m.quad(*side, (103,115,118))
                    if row in (0,6):
                        y=y2 if row==0 else y1
                        m.quad(at(s,y,0),at(e,y,0),at(e,y,depth),at(s,y,depth),(147,155,154))
            if base_at_grade and floor==0:
                # Continue the first cladding row to grade once per atlas repeat.
                seam=(upper+row*64+63.)/2048
                ground=seam+(62./2048)*y1/(y2-y1)
                a0,b0=j/count,(j+1)/count
                m.quad(at(a0,0.,0.),at(b0,0.,0.),at(b0,y1,0.),at(a0,y1,0.),
                       (250,250,248),34,[(u0,ground),(u1,ground),(u1,seam),(u0,seam)])


def skin(m,p,lo,hi,tile,module,loggia_depth=None):
    for ring in (p.exterior,*p.interiors):
        coords=list(ring.coords)
        for a,b in zip(coords,coords[1:]):
            wall(m,a,b,lo,hi,tile,module,p,loggia_depth)


def height(p,key,default):
    if key=='r20751903':return 19*STOREYS+.6
    if key=='r6187474':return (13 if p.bounds[0]<250 else 19)*STOREYS+.6
    if key=='r6479770':return (12 if p.bounds[0]<250 else 19)*STOREYS+.6
    return default


WEST_LOWER = 3.20
WEST_PASSAGE_LIGHT_DEPTHS = (1.75, 5.5)


def covered_passage(footprint, key, ways):
    """The surveyed covered pedestrian route through the east wing of no. 57."""
    if key != '95495627':
        return None
    tags, points = ways.get('139724970', ({}, ()))
    if tags.get('covered') != 'yes' or len(points) < 2:
        return None
    # OSM fixes the route and portals. The 2.40 m width and height are estimates.
    # Subtract the full corridor. Subtracting its intersection with the
    # footprint leaves a sliver at the shared OSM node in the west portal.
    opening = LineString(points).buffer(1.20,cap_style=3)
    return opening if opening.intersects(footprint) else None


def _passage_light(boundary, ambient):
    def shade(x, y, z):
        # In this straight passage the nearest facade is at one of the two mouths.
        depth = boundary.distance(Point(x, z))
        daylight = np.interp(depth, (0., *WEST_PASSAGE_LIGHT_DEPTHS), (1., .38, 0.))
        return ambient + (1. - ambient) * daylight

    return shade


def _passage_wall(m, edge, insets, light):
    a, b = edge.coords
    stations = {a, b}
    for inset in insets:
        stations.update(point.coords[0] for point in get_parts(edge.intersection(inset.boundary))
                        if point.geom_type == 'Point')
    stations = sorted(stations, key=lambda point: math.dist(a, point))
    for left, right in zip(stations, stations[1:]):
        m.quad((left[0],.52,left[1]),(right[0],.52,right[1]),
               (right[0],WEST_LOWER,right[1]),(left[0],WEST_LOWER,left[1]),(174,170,158),
               light_scale=light)


def _west_ground_floor(m, p, tile, module, passage):
    lower = p if passage is None else p.difference(passage)
    parts = [lower] if lower.geom_type == 'Polygon' else lower.geoms
    street = p.boundary.buffer(.02)
    if passage is not None:
        # Lighting stops are artistic, with the actual passage outline kept intact.
        near, deep = insets = [p.buffer(-depth, join_style=2) for depth in WEST_PASSAGE_LIGHT_DEPTHS]
        wall_light = _passage_light(p.boundary, .72)
        soffit_light = _passage_light(p.boundary, .64)
    for part in parts:
        if part.geom_type != 'Polygon' or part.area < .01:
            continue
        # Meet the ground where the terrain mesh ends at the footprint.
        m.walls(part,-.01,.52,(121,117,109),20)
        for ring in (part.exterior, *part.interiors):
            for a,b in zip(ring.coords,list(ring.coords)[1:]):
                edge = LineString([a,b])
                if passage is None or street.covers(edge):
                    wall(m,a,b,.52,WEST_LOWER,tile,module,part)
                else:
                    _passage_wall(m, edge, insets, wall_light)
    if passage is not None:
        opening = p.intersection(passage)
        floor_sections = [opening] if opening.geom_type == 'Polygon' else opening.geoms
        for floor in floor_sections:
            if floor.geom_type == 'Polygon' and floor.area >= .01:
                m.slab(floor,0.,(172,170,159),38,lambda x,z:(2.,0.))
                for band in (p.difference(near), near.difference(deep), deep):
                    for soffit in get_parts(floor.intersection(band)):
                        if soffit.geom_type == 'Polygon' and not soffit.is_empty:
                            m.slab(soffit,WEST_LOWER,(162,160,148),light_scale=soffit_light)


def building(m,p,h,key,*,passage=None):
    tile,module=ADDRESSES[key]
    if key in ('95495626','95495627'):
        _west_ground_floor(m,p,tile,module,passage)
        skin(m,p,WEST_LOWER,h,tile,module)
        return False
    if key!='176817694':
        depths = TRIBUTSA_LOGGIAS.get(key)
        depth = None if depths is None else depths[0 if p.bounds[0] < 250 else 1]
        skin(m,p,.02,h,tile,module,depth)
        return False  # The caller adds the roof and coping.
    # The photographed south frontage steps down from its 21-storey corner.
    # Clip the original footprint for each wing; the street line stays fixed.
    sections=[(box(150,235,181,341),21),(box(181,235,239,341),16),
              (box(239,235,323,341),11),(box(323,235,365,341),15)]
    cx,cz,rad=165.6,327.9,7.5
    arc=[(cx-rad*math.cos(a),cz+rad*math.sin(a)) for a in np.linspace(0,math.pi*.5,14)]
    removed=Polygon([(149.,cz),*arc,(cx,342.),(149.,342.)])
    for bounds,levels in sections:
        cut=p.intersection(bounds)
        if levels==21:cut=cut.difference(removed)
        polys=cut.geoms if cut.geom_type=='MultiPolygon' else [cut]
        cap=levels*STOREYS+.6
        for part in polys:
            if part.is_empty or part.geom_type!='Polygon':continue
            for ring in (part.exterior,*part.interiors):
                for a,b in zip(ring.coords,list(ring.coords)[1:]):
                    x,z=(a[0]+b[0])/2,(a[1]+b[1])/2
                    if levels==21 and x<=cx and z>=cz and abs(math.hypot(x-cx,z-cz)-rad)<.08:
                        wall(m,a,b,.02,8*STOREYS,0,6.,base_at_grade=True)
                        continue
                    if abs(a[0]-b[0])<.002 and any(abs(a[0]-edge)<.002 for edge in (181,239,323)):
                        neighbour={181:16,239:11,323:11}[round(a[0])]
                        if levels<=neighbour:continue
                        wall(m,a,b,neighbour*STOREYS+.60,cap,tile,module)
                    else:wall(m,a,b,.02,cap,tile,module,part,base_at_grade=True)
            m.slab(part,cap,(145,146,137))
            m.walls(part,cap,cap+.22,(208,206,196))
    # The upper glazed corner faces the intersection. Horizontal spandrels and
    # curved glazing are visible both in the 2014 street photo and after completion.
    # Continuous longitude along the curved glazed upper storeys. Do not restart
    # the frame pattern at every small chord of the rounded corner.
    for floor in range(8,21):
        y0=floor*STOREYS;y1=(floor+1)*STOREYS
        row=1+floor%4
        for j,(a,b) in enumerate(zip(arc,arc[1:])):
            u0=(1537+510*j/(len(arc)-1))/2048
            u1=(1537+510*(j+1)/(len(arc)-1))/2048
            v0=(row*64+63.)/2048;v1=(row*64+1.)/2048
            m.quad((a[0],y0,a[1]),(b[0],y0,b[1]),(b[0],y1,b[1]),(a[0],y1,a[1]),
                   (248,250,250),34,[(u0,v0),(u1,v0),(u1,v1),(u0,v1)])
    # Lift overruns follow the cores of the occupied wings. The bare roof
    # remains visible between them and in both open courtyards.
    cores=[(173,325),(203,326),(231,326),(257,326),(286,326),(317,326),(350,326),
           (169,272),(169,301),(175,248),(197,248),(222,248),(229,277),
           (280,278),(287,248),(316,248),(345,248),(353,271),(353,300)]
    for x,z in cores:
        levels=next(level for bounds,level in sections if bounds.covers(Point(x,z)))
        base=levels*STOREYS+.6
        core=box(x-3.3,z-2.15,x+3.3,z+2.15)
        if not p.covers(core):continue
        m.walls(core,base,base+1.95,(171,169,155))
        m.slab(core,base+1.95,(125,129,118))
        lip=core.buffer(.14,join_style='mitre')
        m.walls(lip,base+1.95,base+2.13,(199,195,179))
        m.slab(lip,base+2.13,(151,151,138))
    # The tall, open-sided continuations of the piers are visible against sky
    # on both the southern street front and the west return.
    for x,level in ((175,21),(225,16),(303,11),(350,15)):
        y=level*STOREYS+.6
        for xx in (x-2.25,x+2.25):
            m.box(xx,y,334.7,.48,3.24,.83,(185,180,158))
        m.box(x,y+3.02,334.7,4.98,.36,.83,(202,199,183))
    for z in (258.,287.,314.):
        y=21*STOREYS+.6
        for zz in (z-2.10,z+2.10):
            m.box(158.95,y,zz,.80,3.06,.46,(183,178,158))
        m.box(158.95,y+2.87,z,.80,.35,4.66,(203,200,185))
    return True


if __name__=='__main__':
    pack(DIR.parent/'app/src/main/assets/cladding.jpg')
