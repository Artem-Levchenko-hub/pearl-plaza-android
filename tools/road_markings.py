"""Metre-sized, analytically antialiased road paint, independent of ground mipmaps.

OSM road/parking/crossing surfaces are the authority. Existing stall centres are
supplied by bake.py so painted bays and parked vehicles cannot drift apart.
"""
import math
from collections import defaultdict

from shapely.geometry import LineString,Point,box
from shapely.ops import linemerge,unary_union

MATERIAL=37
HEIGHT=.036  # Above the 20 mm resurfacing patches; no collision volume.
WHITE=(225,226,214)
EXPAND=1.4  # Rasterize a border around the exact SDF shape, never widen its paint.


def _lines(g):
    if g.is_empty:return []
    if g.geom_type=='LineString':return [g]
    return [line for child in getattr(g,'geoms',()) for line in _lines(child)]


class Paint:
    def __init__(self,mesh,outer=False):
        self.mesh=mesh;self.seen=set();self.count=0
        self.outer=outer

    def line(self,a,b,width,clip=None):
        """One exact-width rectangle; reversed/shared borders are emitted once."""
        if clip is not None:
            safe=clip.buffer(-width*.5-.008)
            for piece in _lines(LineString((a,b)).intersection(safe)):
                points=list(piece.coords)
                for first,last in zip(points,points[1:]):self.line(first,last,width)
            return
        a,b=tuple(a),tuple(b)
        length=math.dist(a,b)
        if length<.035:return
        ends=tuple(sorted(tuple(round(v,3) for v in p) for p in (a,b)))
        key=(ends,round(width,4))
        if key in self.seen:return
        self.seen.add(key)
        dx,dz=(b[0]-a[0])/length,(b[1]-a[1])/length
        x,z=(a[0]+b[0])*.5,(a[1]+b[1])*.5
        def pt(u,v):
            across=u*width*.5;along=v*length*.5
            return x-dz*across+dx*along,HEIGHT,z+dx*across+dz*along
        uv=[(-EXPAND,-EXPAND),(EXPAND,-EXPAND),(EXPAND,EXPAND),(-EXPAND,EXPAND)]
        paint_uv=[(u,v+8.) for u,v in uv] if self.outer else uv
        self.mesh.quad(*(pt(u,v) for u,v in uv),WHITE,MATERIAL,paint_uv)
        self.count+=1

    def arrow(self,x,z,dx,dz):
        """The existing 2.5 x 1.1 m ramp arrow, as one union SDF (no join seam)."""
        n=math.hypot(dx,dz);dx,dz=dx/n,dz/n
        uv=[(-EXPAND,-EXPAND),(EXPAND,-EXPAND),(EXPAND,EXPAND),(-EXPAND,EXPAND)]
        def pt(u,v):return x-dz*u*.55+dx*v*1.25,HEIGHT,z+dx*u*.55+dz*v*1.25
        self.mesh.quad(*(pt(u,v) for u,v in uv),WHITE,MATERIAL,[(u,v+4) for u,v in uv])
        self.count+=1


def _number(value,default):
    try:return int(str(value).split(';')[0])
    except (ValueError,TypeError):return default


def decorate(mesh,areas,roads,stalls):
    """Append paint after all road repairs/kerbs; no old atlas paint is retained."""
    paint=Paint(mesh)
    stats={'lane_dashes':0,'zebra_bars':0,'stall_borders':0,'arrows':0,'triangles':0}
    motor=[r for r in roads if not r[0]]
    asphalt=unary_union([r[3] for r in motor])
    crossings=[(r[1],r[2]) for r in roads if r[0] and (r[1].get('footway')=='crossing' or r[1].get('crossing:markings')=='zebra')]
    cross_clear=unary_union([line.buffer(1.9,cap_style=2) for _,line in crossings])
    groups=defaultdict(list)
    group_roads=defaultdict(list)
    for foot,tags,line,surface,width in motor:
        lanes=_number(tags.get('lanes'),2 if width>=6.3 and tags.get('highway')!='service' else 1)
        if tags.get('lane_markings')=='no' or lanes<2 or width<6.3:continue
        key=(tags.get('name',tags.get('ref','')),tags.get('highway'),lanes,round(width,2),tags.get('oneway','no'))
        groups[key].extend(_lines(line));group_roads[key].append(surface)

    for key,pieces in groups.items():
        joined=unary_union(pieces)
        if joined.geom_type!='LineString':joined=linemerge(joined)
        family=unary_union(group_roads[key])
        # Clear true side-road junctions and every mapped pedestrian crossing.
        other=[surface.buffer(.45) for foot,t,line,surface,w in motor
               if (t.get('name',t.get('ref','')),t.get('highway'),_number(t.get('lanes'),2 if w>=6.3 and t.get('highway')!='service' else 1),round(w,2),t.get('oneway','no'))!=key]
        clear=unary_union(other).union(cross_clear)
        lanes,width=key[2:4]
        for path in _lines(joined):
            for divider in range(1,lanes):
                offset=width*(divider/lanes-.5)
                paths=[path] if abs(offset)<.001 else _lines(path.parallel_offset(abs(offset),'left' if offset>0 else 'right',join_style=2))
                for route in paths:
                    # Same three-metre dash and seven-metre gap as the old atlas.
                    for begin in range(2,max(2,int(route.length)-2),10):
                        end=min(begin+3.,route.length-1.)
                        if end-begin<.25:continue
                        a,b=route.interpolate(begin),route.interpolate(end)
                        before=paint.count
                        paint.line((a.x,a.y),(b.x,b.y),.16,family.difference(clear))
                        stats['lane_dashes']+=paint.count-before

    for tags,crossing in crossings:
        if tags.get('crossing:markings')=='no' or tags.get('crossing')=='unmarked':continue
        for line in _lines(crossing):
            for distance in range(1,int(line.length)):
                p=line.interpolate(distance)
                if asphalt.is_empty or not asphalt.contains(p):continue
                a,b=line.interpolate(distance-.25),line.interpolate(distance+.25)
                dx,dz=b.x-a.x,b.y-a.y;length=max(.001,math.hypot(dx,dz));nx,nz=-dz/length,dx/length
                before=paint.count
                paint.line((p.x-nx*1.6,p.y-nz*1.6),(p.x+nx*1.6,p.y+nz*1.6),.45,asphalt)
                stats['zebra_bars']+=paint.count-before

    greens=unary_union([p for tags,p,key in areas if tags.get('landuse')=='grass' or tags.get('natural') in ('wood','scrub','grassland')])
    for x,z,parking in stalls:
        mask=parking.difference(asphalt).difference(greens)
        before=paint.count
        # Three-metre modules coincide with the existing car centres. Shared
        # separators use identical endpoints and are removed by Paint.seen.
        for xx in (x-1.5,x+1.5):paint.line((xx,z-2.45),(xx,z+2.45),.13,mask)
        paint.line((x-1.5,z+2.45),(x+1.5,z+2.45),.13,mask)
        stats['stall_borders']+=paint.count-before

    # Existing one-way ramp approach in south_parking, not new traffic arrows.
    for x,z in [(-128.,512.57),(-151.,512.48)]:
        if not asphalt.is_empty and asphalt.contains(Point(x,z)):
            paint.arrow(x,z,-1.,0.);stats['arrows']+=1
    stats['triangles']=paint.count*2
    return stats
