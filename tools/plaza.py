"""South Pearl Plaza skin registered to OSM way 168301122.

Plan and entrances use OSM. Heights are photo estimates, not a survey.
Florstein's 2014 Commons photographs supply the central glazing and east
wing. Only unlettered cassette patterns are reused for the west extension;
its ribbon layout was checked against the manufacturer's reference gallery.
"""
import math
import numpy as np
from PIL import Image
from shapely.geometry import LineString, Point, Polygon, box
from shapely.ops import linemerge

import east_trib
import plaza_east_portals
import plaza_south

ATLAS_HEIGHT=26.
GLASS_BASE=4.6
BODY_HEIGHT=16.4
ENTRY_X, ENTRY_Z = -48.089, 456.770
ENTRY_LEFT, ENTRY_RIGHT = -49.9, -46.3
ENTRY_HEAD = 2.58
ENTRY_SILL_OFFSET = .08
ENTRY_STONE_STEPS = ((.35, 1.04, .035), (0., .57, .07))
ENTRY_LINTELS = ((.052, .075, 3.21), (.145, .105, ENTRY_HEAD + .075))
# Exact south vertices rounded to millimetres, for standalone atlas generation.
_SOUTH_PATH=[(-154.126,394.068),(-154.020,443.468),(-153.981,461.694),(-152.939,464.257),
 (-150.218,465.259),(-63.622,465.237),(-59.780,463.956),(-56.813,460.212),
 (-56.656,456.725),(-48.089,456.770),(-40.098,456.814),(-40.165,460.290),
 (-37.869,463.588),(-34.476,465.282),(-20.724,465.326),(22.056,465.382),
 (30.097,465.404),(37.237,465.304),(40.613,465.393),(44.337,464.970),
 (48.525,464.491),(51.515,463.020),(53.374,459.845),(54.214,455.890),
 (54.192,452.670),(54.287,447.835),(54.276,445.785),(54.198,428.026),
 (54.293,413.443),(54.399,397.756)]
_PHOTO_X=[0,132,155,278,351,415.5,479,551,681,706,831]
_WORLD_X=[-93.25,-78.65,-76.18,-63.622,-56.656,-48.089,-40.098,-34.476,-20.48,-17.79,-4.3]
_ROOF_X=[0,65,115,170,212,255,300,350,390,416,445,482,529,574,621,677,724,775,831]
_ROOF_Y=[158,162,161,157,150,140,132,125,122,122,123,126,134,144,154,161,162,162,157]


def replaces_wall(a,b):
    """The complete south contour, including both rounded lateral returns."""
    return (min(a[1],b[1])>443.3
            or min(a[0],b[0])>54.19 and min(a[1],b[1])>397.7
            or max(a[0],b[0])<-153.8 and min(a[1],b[1])>394.)


def _west_run(a, b):
    return (max(a[0], b[0]) < -153.8 and min(a[1], b[1]) >= 379.4
            and max(a[1], b[1]) <= 461.7)


def west_side(m, a, b, top_a, top_b):
    """Straight western side. Cassette pitch and sign-bay heights are estimates."""
    if not _west_run(a, b):
        return False
    if a[1] > b[1]:
        a, b, top_a, top_b = b, a, top_b, top_a

    def band(lo_a, lo_b, hi_a, hi_b, color, material=0, pitch=2.5, course=1.25):
        # Global station keeps the joints registered across OSM subdivisions.
        uv = [((z-379.43)*1.25/pitch, y*1.05/course)
              for z, y in ((a[1],lo_a),(b[1],lo_b),(b[1],hi_b),(a[1],hi_a))]
        m.quad((a[0],lo_a,a[1]), (b[0],lo_b,b[1]),
               (b[0],hi_b,b[1]), (a[0],hi_a,a[1]), color, material, uv)

    # Close the western plinth against the paving datum.
    band(0.,0.,.47,.47,(119,119,113),20)
    band(.47,.47,3.72,3.72,(200,201,194),28)
    band(3.72,3.72,3.83,3.83,(71,76,73))
    # Align the sign-bay grid to the same station as the cassettes.
    band(3.83,3.83,5.66,5.66,(138,143,139),28,3.15,.92)
    band(5.66,5.66,5.76,5.76,(69,75,73))
    band(5.76,5.76,top_a-.42,top_b-.42,(228,227,215),28)
    band(top_a-.42,top_b-.42,top_a,top_b,(205,176,107))
    return True


def _entry_spans(open_entry, open_drums):
    spans = [(ENTRY_LEFT, ENTRY_RIGHT)] if open_entry else []
    if open_drums:
        for cut in plaza_south.drum_portals().values():
            left, _, right, _ = cut.bounds
            spans.append((left, right))
    return sorted(spans)


def entry_surfaces(*, open_drums=False):
    """Walkable thresholds and overhead obstacles share the entrance mesh dimensions."""
    def rings(left, right, start, end):
        outline = box(left, start, right, end).exterior
        return [[list(point) for point in outline.coords]]

    sill = ENTRY_Z + ENTRY_SILL_OFFSET
    steps, lintels = [], []
    for left, right in _entry_spans(True, open_drums):
        steps.extend([rings(left, right, sill, sill + depth), height]
                     for _, depth, height in ENTRY_STONE_STEPS)
        lintels.extend([rings(left, right, ENTRY_Z + offset - depth*.5,
                              ENTRY_Z + offset + depth*.5), ENTRY_HEAD, top]
                       for offset, depth, top in ENTRY_LINTELS)
    return steps, lintels


def collision_footprint(footprint):
    """Keep the mapped entrance recess with its solid 4 cm behind the skin.

    Photo geometry and blocking formerly used different plan outlines.
    They now share OSM; the clearance is smaller than the projecting frames.
    """
    return footprint.buffer(-.04,join_style='mitre')


def _path(footprint=None):
    if footprint is None:return LineString(_SOUTH_PATH)
    ring=list(footprint.exterior.coords)
    line=linemerge([LineString([a,b]) for a,b in zip(ring,ring[1:]) if replaces_wall(a,b)])
    if line.geom_type!='LineString':raise ValueError('South skin needs one continuous OSM path')
    return LineString(list(line.coords)[::-1]) if line.coords[0][0]>line.coords[-1][0] else line


def _smooth(lo,hi,value):
    t=np.clip((value-lo)/(hi-lo),0.,1.)
    return t*t*(3.-2.*t)


def _registration(path):
    return path.project(Point(-76.18,465.25)),path.project(Point(-20.724,465.326))


def _profile(path,s):
    p=path.interpolate(float(s));x,z=p.x,p.y
    left,right=_registration(path);west=s<left
    q=max(0.,left-s if west else s-right)
    # These two measured stations retain the frontal calibration when the
    # strip continues north along the side. The full side meets the body roof.
    scale=91./(97.9303889 if west else 90.4629046)
    q*=scale
    qend=(left if west else path.length-right)*scale
    wing_px=float(np.interp(q,[0,12,28,46,65,72,82,91,115,140],
                              [337,366,412,481,588,624,655,685,726,755]))
    if q<=74:wing_h=20.4+4.5*math.sin(q/74.*math.pi*.5)
    elif q<=91:wing_h=24.9-4.4*_smooth(74.,91.,q)
    else:wing_h=20.5-(20.5-BODY_HEIGHT)*_smooth(91.,qend,q)
    main_px=float(np.interp(x,_WORLD_X,_PHOTO_X));main_top=float(np.interp(main_px,_ROOF_X,_ROOF_Y))
    main_h=(354.-main_top)*.106
    wing_mix=float(_smooth(-76.,-94.,x) if west else _smooth(-22.,-4.,x))
    h=main_h*(1.-wing_mix)+wing_h*wing_mix
    return x,z,float(h),main_px,main_top,wing_px,wing_mix,west


def south_front(m,footprint=None,block=None,*,open_entry=False,open_drums=False):
    """Open only the entrances whose matching floor and wall cuts are installed."""
    path=_path(footprint)
    east = east_trib.plaza_east_path(footprint) if footprint is not None else None
    distances={0.,path.length,*(path.project(Point(p)) for p in path.coords)}
    for a,b in zip(sorted(distances),sorted(distances)[1:]):
        distances.update(np.linspace(a,b,max(2,math.ceil((b-a)/.72)+1)))
    for x in _WORLD_X:distances.add(path.project(Point(x,465.3)))
    openings = _entry_spans(open_entry, open_drums)
    door_stations = [(path.project(Point(left, ENTRY_Z)), path.project(Point(right, ENTRY_Z)))
                     for left, right in openings]
    for left, right in door_stations:
        distances.update((left, right))
    east_opening=plaza_east_portals.facade_span(path) if open_entry else None
    if east_opening:
        distances.update(east_opening)
    samples=sorted(distances)
    def uv(s,y):return float(s/path.length),float(1.-y/ATLAS_HEIGHT)
    def outer_z(x,z):
        return float(np.interp(x,[-63.622,-34.476],[465.237,465.282])) if -63.623<=x<=-34.475 else z
    def photo(a,b,lo_a,lo_b,hi_a,hi_b,front=False):
        xa,za,*_=_profile(path,a);xb,zb,*_=_profile(path,b)
        if front:za,zb=outer_z(xa,za),outer_z(xb,zb)
        m.quad((xa,lo_a,za),(xb,lo_b,zb),(xb,hi_b,zb),(xa,hi_a,za),(255,255,255),9,
               [uv(a,lo_a),uv(b,lo_b),uv(b,hi_b),uv(a,hi_a)])
    def skin(s,y,offset=.025):
        p=path.interpolate(float(s));a=path.interpolate(max(0.,float(s)-.05));b=path.interpolate(min(path.length,float(s)+.05))
        if offset > 0 and east is not None and east.distance(p) < .0001:
            return p.x, y, p.y
        dx,dz=b.x-a.x,b.y-a.y;ln=max(.001,math.hypot(dx,dz))
        return p.x-dz/ln*offset,y,p.y+dx/ln*offset
    for a,b in zip(samples,samples[1:]):
        xa,za,ha,pxa,*_=_profile(path,a);xb,zb,hb,pxb,*_=_profile(path,b);mid=(xa+xb)*.5
        if west_side(m, (xa,za), (xb,zb), ha, hb):
            m.quad((xa,ha,za),(xb,hb,zb),skin(b,BODY_HEIGHT,-8.),skin(a,BODY_HEIGHT,-8.),
                   (155,153,137))
            continue
        if east_trib.plaza_east_edge(east, (xa,za), (xb,zb)):
            east_trib.plaza_wall(m, east, (xa,za), (xb,zb), ha, hb)
            m.quad((xa,ha,za), (xb,hb,zb), skin(b,BODY_HEIGHT,-8.),
                   skin(a,BODY_HEIGHT,-8.), (155,153,137))
            continue
        if -63.6221<mid<-34.4759:
            # Real glass reveal: crown in front, glazing at the mapped recess.
            def inner(px):return float(np.interp(px,[278,315,351,415.5,479,515,551],[162,157,168,168,165,155,161]))
            def gold(px):return float(np.interp(px,[278,351,415.5,479,551],[158,143,142,145,157]))
            gla,glb=(354-inner(pxa))*.106,(354-inner(pxb))*.106
            fra,frb=(354-gold(pxa))*.106,(354-gold(pxb))*.106
            photo(a,b,GLASS_BASE,GLASS_BASE,gla,glb);photo(a,b,fra,frb,ha,hb,True)
            # The photo contains the actual cassette seams and depth shading
            # under the arch. Register them on the recessed soffit in 3D.
            m.quad((xa,gla,za),(xb,glb,zb),(xb,frb,outer_z(xb,zb)),(xa,fra,outer_z(xa,za)),
                   (255,255,255),9,[uv(a,gla),uv(b,glb),uv(b,frb),uv(a,fra)])
        else:photo(a,b,GLASS_BASE,GLASS_BASE,ha,hb)
        # Cars, people, doors and shop signs in the source first floor are
        # replaced by clean native glazing. Gold piers continue to pavement.
        pier=-78.65<mid<-76.18 or -20.48<mid<-17.79
        east_doorway = east_opening and east_opening[0] <= a and b <= east_opening[1]
        doorway = east_doorway or any(left <= a and b <= right for left, right in door_stations)
        # Closed shop glazing uses restrained native reflection bands. The
        # panorama includes this mall, so sampling it here would paint a second
        # gold facade and duplicate windows onto the doors at close range.
        if pier:
            m.quad(skin(a,.08),skin(b,.08),skin(b,GLASS_BASE),skin(a,GLASS_BASE),(220,184,91),12,
                   [(a,.08),(b,.08),(b,GLASS_BASE),(a,GLASS_BASE)])
        else:
            signed=(-93.2<mid<-56.8 or -39.8<mid<-4.4)
            hi=2.93 if signed else GLASS_BASE
            lo=plaza_east_portals.S_EAST['head'] if east_doorway else ENTRY_HEAD if doorway else .08
            m.quad(skin(a,lo),skin(b,lo),skin(b,hi),skin(a,hi),(255,255,255),21,
                   [(a,lo),(b,lo),(b,hi),(a,hi)])
            if signed:photo(a,b,hi,hi,GLASS_BASE,GLASS_BASE)
        if not doorway:
            m.quad(skin(a,.08,.04),skin(b,.08,.04),skin(b,.20,.04),skin(a,.20,.04),(98,100,92))
        if not pier:
            for y in (2.93,4.43):
                m.quad(skin(a,y,.052),skin(b,y,.052),skin(b,y+.055,.052),skin(a,y+.055,.052),(174,181,174))
        # The raised photographic crown joins the lower body with a roof,
        # avoiding the former thin floating facade strip at an oblique angle.
        pa,pb=(xa,ha,outer_z(xa,za)),(xb,hb,outer_z(xb,zb))
        if -63.6221<mid<-34.4759:
            # At the concave reveals a normal-offset roof can fold through the
            # soffit. Follow the photographed glass line before returning to
            # the roof body behind it, keeping a finite crown thickness.
            aft_a=(xa,gla+.42,za)
            aft_b=(xb,glb+.42,zb)
            m.quad(pa,pb,aft_b,aft_a,(155,153,137))
            m.quad(aft_a,aft_b,(xb,BODY_HEIGHT,zb-8.),(xa,BODY_HEIGHT,za-8.),(155,153,137))
        else:
            m.quad(pa,pb,skin(b,BODY_HEIGHT,-8.),skin(a,BODY_HEIGHT,-8.),(155,153,137))
        m.quad((pa[0],ha-.12,pa[2]+.015),(pb[0],hb-.12,pb[2]+.015),pb,pa,(203,176,112))
    for s in (0.,path.length):
        x,z,h,*_=_profile(path,s)
        if h>BODY_HEIGHT+.01:
            m.tri((x,BODY_HEIGHT,z),(x,h,z),skin(s,BODY_HEIGHT,-8.),(172,170,154))
    for s in np.arange(.4,path.length,1.42):
        if _west_run(path.interpolate(s-.026).coords[0], path.interpolate(s+.026).coords[0]):
            continue
        if east is not None and east.distance(path.interpolate(float(s))) < .0001:
            continue
        x,_,_=skin(s,0)
        if -78.65<x<-76.18 or -20.48<x<-17.79:continue
        if -63.622 < x < -34.476:
            spans_door = any(s + .028 > left and s - .028 < right for left, right in door_stations)
            plaza_south.glazing_post(m, skin, s, ENTRY_HEAD if spans_door else .20, 4.43)
        else:
            spans_east = east_opening and s+.026 > east_opening[0] and s-.026 < east_opening[1]
            lo = plaza_east_portals.S_EAST['head'] if spans_east else .20
            m.quad(skin(s-.026,lo,.07),skin(s+.026,lo,.07),skin(s+.026,4.43,.07),
                   skin(s-.026,4.43,.07),(171,179,174))
    supports=[];metal=(174,182,177)
    def threshold(x,z,width,*,jointed=False):
        for extra,d,h in ENTRY_STONE_STEPS:
            w=width+extra
            left,right,front=x-w*.5,x+w*.5,z+d
            if jointed:
                m.walls(box(left,z,right,front),0.,h,(132,136,134))
                stone,joint=(159,162,160),(113,117,115)
                start=left
                # Partition the top so the joints share its edges and depth.
                for i in range(1,16):
                    seam=left+i*w/16
                    m.slab(box(start,z,seam-.004,front),h,stone)
                    m.slab(box(seam-.004,z,seam+.004,front),h,joint)
                    start=seam+.004
                m.slab(box(start,z,right,front),h,stone)
            else:
                m.box(x,0,z+d*.5,w,h,d,(189,187,174))
            supports.append([left,z,right,front,h])
    # Main entrance node 2445335527. The paving stops at the lower tread.
    x,z=ENTRY_X,ENTRY_Z
    threshold(x,z+ENTRY_SILL_OFFSET,15.7,jointed=True)
    x0, z0, x1, z1, _ = supports[0]
    plaza_south.approach(m, footprint, box(x0, z0, x1, z1), z)
    m.box(x,.070,z+.629,15.68,.008,.056,(179,183,174))

    previous = x - 7.9
    for left, right in openings:
        m.box((previous + left) * .5, .08, z + .052, left - previous, 3.13, .075, (43, 58, 62))
        middle = (left + right) * .5
        for edge in (left - .035, right + .035):
            m.box(edge, .08, z + .145, .070, ENTRY_HEAD - .08, .105, metal)
        for (offset, depth, top), color in zip(ENTRY_LINTELS, ((43, 58, 62), metal)):
            m.box(middle, ENTRY_HEAD, z + offset, right - left, top - ENTRY_HEAD, depth, color)
        plaza_south.entrance_indicator(m, middle, z + .095, ENTRY_HEAD)
        previous = right
    far = x + 7.9
    m.box((previous + far) * .5, .08, z + .052, far - previous, 3.13, .075, (43, 58, 62))
    span=15.8/8
    for j in range(8):
        cx=x-7.9+(j+.5)*span
        if any(cx - span * .5 < right and cx + span * .5 > left for left, right in openings):
            continue
        lo,hi=.16,3.04
        m.quad((cx-span*.5+.06,lo,z+.10),(cx+span*.5-.06,lo,z+.10),
               (cx+span*.5-.06,hi,z+.10),(cx-span*.5+.06,hi,z+.10),(255,255,255),22,
               [(j+.003,0.),(j+.997,0.),(j+.997,1.),(j+.003,1.)])
        m.box(cx-span*.5+.025,.09,z+.145,.055,3.10,.07,metal);m.box(cx,2.45,z+.145,span-.06,.055,.07,metal)
        hx=cx+span*.5-.17 if j%2==0 else cx-span*.5+.17
        m.box(hx,.92,z+.22,.035,.61,.06,(207,206,188))
    m.box(x+7.88,.09,z+.145,.055,3.10,.07,metal)
    for cx in plaza_south.DRUM_CENTERS:
        za = z + .48
        plaza_south.revolving_bay(m, cx, za, open_drums)
        if block:
            block(plaza_south.drum_collision(cx, za, open_drums))
    canopy=Polygon([(x-9.7,z-.38),(x+9.7,z-.38),(x+9.7,z+5.12),
                    *[(x+9.7*math.cos(t),z+5.12+.61*math.sin(t)) for t in np.linspace(.02,math.pi-.02,37)],
                    (x-9.7,z+5.12)]).buffer(.27,quad_segs=5)
    # Material 28's panel grid uses metre UVs. Keep them near the origin
    # to preserve narrow joints in the fragment shader's mediump coordinates.
    m.slab(canopy,4.18,(173,169,161),28,
           uv_project=lambda px,pz:(px-x+.625,pz-z))
    m.slab(canopy,4.64,(214,212,203))
    reveal=canopy.buffer(-.045)
    shoulders=canopy.difference(reveal)
    m.walls(canopy,4.18,4.36,(219,216,205))
    m.slab(shoulders,4.36,(173,172,162))
    m.walls(reveal,4.36,4.40,(105,108,105))
    m.slab(shoulders,4.40,(152,153,145))
    m.walls(canopy,4.40,4.64,(231,229,219))
    # Recessed fittings are visible while approaching the doors under the soffit.
    for xx in (x-7.2,x-3.6,x,x+3.6,x+7.2):
        for depth in (1.55,3.68,4.85):
            plaza_south.recessed_light(m, xx, z + depth, 4.18)
    for px in (x-6.7,x+6.7):
        for side in (-1,1):
            m.rings([(px,.05,z+4.2,.105,.105),(px+side*.79,4.18,z+4.05,.14,.14)],(173,179,179),n=12)
        m.rings([(px,.02,z+4.2,.32,.28),(px,.095,z+4.2,.27,.22)],(122,127,124),n=12)
        cap=Polygon([(px+.27*math.cos(j*math.tau/12),z+4.2+.22*math.sin(j*math.tau/12))
                     for j in range(12)])
        m.slab(cap,.095,(153,158,152))
        for dx in (-.16,.16):
            for dz in (-.105,.105):
                m.box(px+dx,.095,z+4.2+dz,.041,.019,.041,(115,123,119))
        if block:block(Point(px,z+4.2).buffer(.30,quad_segs=5))
    for px in (x-16.3,x+15.8):
        for bx in (px-.91,px+.91):m.box(bx,.015,465.92,.29,.42,.52,(123,100,92))
        m.box(px,.42,465.92,2.3,.12,.57,(146,119,102))
        if block:block(Polygon([(px-1.15,465.64),(px+1.15,465.64),(px+1.15,466.21),(px-1.15,466.21)]),.54)
    # Revolving entrance node 2525414446: one cylinder and a short rain cover.
    x,z=37.237,465.304;threshold(x,z+.08,5.1)
    if east_opening:
        plaza_east_portals.build(m)
    else:
        m.rings([(x,.08,z-.75,1.18,1.18),(x,1.1,z-.75,1.18,1.18)],(61,82,84),n=20)
        m.rings([(x,1.1,z-.75,1.18,1.18),(x,3.14,z-.75,1.18,1.18)],(89,116,122),n=20)
        m.rings([(x,3.14,z-.75,1.23,1.23),(x,3.27,z-.75,1.23,1.23)],metal,n=20)
        for angle in (math.pi*.12,math.pi*.5,math.pi*.88):
            px=x+1.18*math.cos(angle);pz=z-.75+1.18*math.sin(angle);m.box(px,.10,pz,.055,3.08,.055,metal)
    m.box(x,3.74,z+.27,8.2,.18,1.36,(182,185,172));m.box(x,3.67,z+.27,7.92,.07,1.17,(71,80,78))
    return supports


def _sample(pixels,x,y):
    """Bilinear sampling in the 831-pixel reference coordinate frame."""
    scale=pixels.shape[1]/831.;x,y=np.broadcast_arrays(np.asarray(x)*scale,np.asarray(y)*scale)
    x=np.clip(x,0,pixels.shape[1]-1.001);y=np.clip(y,0,pixels.shape[0]-1.001)
    ix,iy=x.astype(int),y.astype(int);fx=(x-ix)[...,None];fy=(y-iy)[...,None]
    return (1-fy)*((1-fx)*pixels[iy,ix]+fx*pixels[iy,ix+1])+fy*((1-fx)*pixels[iy+1,ix]+fx*pixels[iy+1,ix+1])


def facade_texture(source,oblique,out):
    """One continuous metric atlas, with perspective stations around the bend.

    The two credited originals remain the only incorporated photographic
    sources. Below 4.6 m native glazing intentionally replaces the photos.
    """
    main=np.asarray(Image.open(source).convert('RGB'),dtype=float)
    side=np.asarray(Image.open(oblique).convert('RGB'),dtype=float);scale=side.shape[1]/831.
    for lamp_x,head_y,half_width in [(362,297,2.6),(397.2,267,4.9),(479,303,2.5),
                                    (560.5,283,3.7),(589,312,2.),(748.2,252.,5.1)]:
        x0,x1=round((lamp_x-half_width)*scale),round((lamp_x+half_width)*scale);y0,y1=round(head_y*scale),round(335*scale)
        for xx in range(x0,x1+1):
            t=(xx-x0+1)/(x1-x0+2);side[y0:y1,xx]=(1-t)*side[y0:y1,x0-1]+t*side[y0:y1,x1+1]
    path=_path();width,height=4096,1024;stations=np.linspace(0,path.length,width)
    profiles=np.array([_profile(path,s)[:-1] for s in stations])
    xs,zs,hs,main_px,main_top,wing_px,mixes=profiles.T
    def gold_top(px):
        col=side[round(170*scale):round(267*scale),round(px*scale)]
        ids=np.flatnonzero((col[:,0]>col[:,2]*1.10)&(col[:,1]>col[:,2]*1.04)&(col[:,0]>65))
        return (170+ids[0]/scale+1.1) if len(ids) else 224.
    wing_top=np.array([gold_top(px) for px in wing_px])
    wing_top=np.convolve(np.pad(wing_top,4,mode='edge'),np.ones(9)/9,mode='valid')
    wing_bottom=314+(wing_px-337)*.012;ys=np.linspace(ATLAS_HEIGHT,0,height)[:,None]
    t=np.clip((hs[None,:]-ys)/(hs[None,:]-GLASS_BASE),0,1)
    my=main_top[None,:]+(310.6-main_top)[None,:]*t;wy=wing_top[None,:]+(wing_bottom-wing_top)[None,:]*t
    # The shop fascia sits below the large white directory panels. Keep the
    # photographed signs aligned to their real stations. Doors use separate UVs.
    my=np.where(ys<GLASS_BASE,310.6+(GLASS_BASE-ys)*9.0,my)
    a=_sample(main,main_px[None,:],my);b=_sample(side,wing_px[None,:],wy)
    # The west wing must not carry a second or mirrored shopping-centre name.
    # Remove only the dark lettering, keeping the photographed white cassette
    # grid and horizontal window courses instead of painting a broad flat band.
    west=stations<_registration(path)[0]
    unlettered=side.copy()
    for xx in range(round(360*scale),round(530*scale)):
        top=gold_top(xx/scale)
        y0,y1=round((top+10)*scale),round((top+36)*scale)
        patch=side[y0:y1,max(0,xx-8):xx+9]
        bright=patch[np.mean(patch,axis=2)>215]
        if not len(bright):continue
        white=np.median(bright,axis=0)
        column=side[y0:y1,xx]
        mask=np.mean(column,axis=1)<215
        unlettered[y0:y1,xx][mask]=white
    clean=_sample(unlettered,wing_px[None,:],wy)
    # The actual west return is unlettered. The plain photographed front
    # cassettes continue around it; east tenant signs stay only on the east.
    plain_top=gold_top(590.)
    plain_y=plain_top+(314+(590-337)*.012-plain_top)*t
    plain=_sample(unlettered,590.,plain_y)
    wrap=_smooth(592.,635.,wing_px)[None,:,None]
    clean=clean*(1-wrap)+plain*wrap
    b=np.where(west[None,:,None],clean,b)
    b=b*np.array([1.025,1.012,.993]);blend=mixes[None,:,None]
    atlas=np.clip(a*(1-blend)+b*blend,0,255).astype('uint8')
    Image.fromarray(atlas).save(out,quality=94,subsampling=0)
