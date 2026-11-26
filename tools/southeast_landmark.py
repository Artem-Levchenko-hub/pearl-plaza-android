"""Public canal elevations of the two Duderhof Club houses at Petergofskoye 43k2/k3.

OSM ways 176817704/176817706 locate the buildings and their differing footprints.
The developer describes two residential floors and sand-coloured ceramic/stone:
https://bpearl.net/zhilye-kompleksy/duderhof/description/
Its photo DSC03254 shows glazed end bays, a darker middle, slatted verandas and
the raised stone plinth. DSC03325 shows the return elevation. The architect's
project gallery shows the repeated paired bays along the southern canal frontage:
https://bpearl.net/zhilye-kompleksy/duderhof/
https://archi.ru/projects/russia/4467/zhiloi-kompleks-dudergoff-club
Bay widths, eaves and setbacks are estimates. No photographs are redistributed.
"""
import math

from shapely.geometry import Polygon
from shapely.geometry.polygon import orient

HOUSES = frozenset(('176817704', '176817706'))
CERAMIC = (233, 220, 191)
STONE = (88, 80, 78)
MID = (139, 118, 105)
STEEL = (173, 178, 172)
SOFFIT = (140, 138, 126)
ROOF = (150, 151, 143)


def _strip(front, start, end, back, forward):
    """Half-planes and bay cuts aligned to the slightly oblique surveyed wall."""
    return Polygon([front.pt(s, 0, d)[::2] for s, d in
                    ((start, back), (end, back), (end, forward), (start, forward))])


def _opening(wall, s, t, lo, hi, sill, lintel, left, right, color, variant,
             panorama=False):
    """Cut the hole in the tiled face so its recessed glazing is visible."""
    wall.face(s, t, lo, sill, 0, color, 16)
    wall.face(s, t, lintel, hi, 0, color, 16)
    wall.face(s, left, sill, lintel, 0, color, 16)
    wall.face(right, t, sill, lintel, 0, color, 16)
    if not panorama:
        wall.window(left, right, sill, lintel, .16, variant)
        return
    wall.jamb(left, sill, lintel, -.17, 0, SOFFIT)
    wall.jamb(right, sill, lintel, -.17, 0, SOFFIT)
    wall.shelf(left, right, lintel, -.17, 0, SOFFIT)
    wall.shelf(left, right, sill, -.17, .045, STEEL)
    wall.face(left, right, sill, lintel, -.17, (135, 154, 159), 4,
              ((0,0), (4.68,0), (4.68,2.27), (0,2.27)))
    for i in range(3):
        s = left + (right-left)*i/3
        wall.face(s, s+.048, sill, lintel, -.12, STEEL)
    wall.face(left, right, lintel-.67, lintel-.62, -.12, STEEL)


def _upper_front(wall, lo, hi, central, outer_first):
    length = wall.length
    if central:
        for i in range(3):
            s, t = i*length/3, (i+1)*length/3
            _opening(wall, s, t, lo, hi, lo+.45, hi-.64, s+.22, t-.22, MID, i+1)
        return
    # Each projecting end has a wraparound glazed corner and one tall window.
    # The mirrored outer corners bracket the recessed middle of the duplex.
    a, b = (0, .54*length) if outer_first else (.46*length, length)
    _opening(wall, a, b, lo, hi, lo+.22, hi-.62, a+.10, b-.10, STONE, 0, True)
    a, b = (.54*length, length) if outer_first else (0, .46*length)
    pier = min(.73, (b-a)*.22)
    if outer_first:
        wall.face(b-pier, b, lo, hi, 0, STONE, 16)
        b -= pier
    else:
        wall.face(a, a+pier, lo, hi, 0, STONE, 16)
        a += pier
    _opening(wall, a, b, lo, hi, lo+.45, hi-1.02,
             a+(b-a)*.23, b-(b-a)*.23, CERAMIC, 4)


def _side(wall, lo, hi, upper, front):
    length = wall.length
    if length < 2.4:
        wall.face(0, length, lo, hi, 0, STONE if upper else CERAMIC, 16)
        return
    if upper and abs(wall.dx)>.8:
        # Return the panoramic pane onto the end wall at the waterfront corner.
        x,z = wall.pt(0,0,0)[::2]
        x1,z1 = wall.pt(length,0,0)[::2]
        distance = lambda xx,zz: abs((xx-front.a[0])*front.dz-(zz-front.a[1])*front.dx)
        if min(distance(x,z),distance(x1,z1))<.20 and length>5:
            width = min(2.25, length/3)
            a,b = (0,width) if distance(x,z)<distance(x1,z1) else (length-width,length)
            _opening(wall,a,b,lo,hi,lo+.22,hi-.62,a+.10,b-.10,STONE,0,True)
            start,end = (b,length) if a==0 else (0,a)
        else:
            start,end=0,length
    else:
        start,end=0,length
    count = max(1,round((end-start)/4.1))
    for i in range(count):
        s=start+(end-start)*i/count
        t=start+(end-start)*(i+1)/count
        margin=(t-s)*.22
        _opening(wall,s,t,lo,hi,lo+(.69 if upper else .51),hi-.62,
                 s+margin,t-margin,CERAMIC if i%3!=1 else MID,i+2)


def _veranda(front, landing, ceiling, stairs):
    length = front.length
    # The deck, columns and canopy all fit inside the original solid footprint.
    # The existing embankment path alongside these houses retains its clearance.
    for (a,b), (left,right) in zip(((.12, length*.5-.20), (length*.5+.20, length-.12)), stairs):
        front.face(a,b,ceiling-.15,ceiling,-.10,STEEL)
        front.shelf(a,b,ceiling,-.10,-.22,STEEL)
        for i in range(3):
            s=a+(b-a-.10)*i/2
            front.face(s,s+.10,landing,ceiling,-.14,STEEL)
            front.jamb(s,landing,ceiling,-.24,-.14,SOFFIT)
        count=math.ceil((b-a)/.60)
        for i in range(count):
            s=a+(b-a-.05)*i/count
            front.shelf(s,s+.065,ceiling,-1.86,-.10,STEEL)
            front.jamb(s,ceiling-.095,ceiling,-1.86,-.10,SOFFIT)
        for height in (.42,.91):
            for s,t in ((a,left), (right,b)):
                front.face(s,t,landing+height,landing+height+.045,-.28,STEEL)
        for i in range(1,8):
            s=a+(b-a)*i/8
            if s<left or s>right:
                front.face(s,s+.037,landing+.03,landing+.94,-.28,STEEL)


def build_facade(m, p, base, eave, edges, polygons):
    p=orient(p,sign=1)
    front=max((w for w in edges(m,p) if w.dz>.95),key=lambda w:w.length)
    length=front.length
    mid_z=front.pt(length*.5,0,0)[2]
    landing=.65
    # The source tags count three levels including the base. Photographs show
    # two glazed storeys above that base and a lower roof over the centre bay.
    top=eave-1.60
    joint=landing+(top-landing)*.45
    recess=_strip(front,length*.30,length*.70,-.95,5)
    center=_strip(front,length*.30,length*.70,-60,5)
    upper=orient(p.difference(recess),sign=1)
    lower=orient(p.difference(_strip(front,-60,length+60,-1.85,5)),sign=1)
    stairs=[(length*f-.76,length*f+.76) for f in (.25,.75)]
    plinth=p
    for left,right in stairs:
        plinth=plinth.difference(_strip(front,left,right,-1.00,.12))
        for index in range(4):
            front_d=-.25*index
            y=base+(landing-base)*(index+1)/4
            front.face(left,right,y-(landing-base)/4,y,front_d,STONE,16)
            front.shelf(left,right,y,front_d-.25,front_d,SOFFIT)
    m.walls(plinth,base,landing,STONE,16)
    for deck in polygons(plinth.difference(lower)):
        m.slab(deck,landing,(178,164,141))
    for wall in edges(m,lower):
        if wall.dz>.94 and wall.length>length*.76:
            for i in range(6):
                a,b=wall.length*i/6,wall.length*(i+1)/6
                door = i in (1,4)
                margin = .53 if door else .62 if i in (0,5) else .37
                _opening(wall,a,b,landing,joint,landing+(.07 if door else .65),joint-.31,
                         a+margin,b-margin,CERAMIC if i in (0,5) else MID,i,
                         panorama=door)
                if door:
                    wall.face(b-margin-.24,b-margin-.18,landing+.82,landing+1.22,
                              -.10,STEEL)
        else:
            _side(wall,landing,joint,False,front)
    for piece in polygons(upper.difference(lower)):
        m.slab(piece,joint,SOFFIT)
    for wall in edges(m,upper):
        half=wall.length*.5
        x,_,z=wall.pt(half,0,0)
        station=(x-front.a[0])*front.dx+(z-front.a[1])*front.dz
        depth=(x-front.a[0])*front.dz-(z-front.a[1])*front.dx
        central=length*.30+.03<station<length*.70-.03
        if wall.dz>.94 and depth>-1.0 and wall.length>3:
            _upper_front(wall,joint,top,central,z<mid_z)
        else:
            _side(wall,joint,top,True,front)
    for wing in polygons(upper.difference(center)):
        m.walls(wing,top,top+.40,STONE,16)
        m.walls(wing,top+.40,top+.47,STEEL)
        m.slab(wing,top+.47,ROOF)
    for terrace in polygons(upper.intersection(center)):
        m.slab(terrace,top,ROOF)
    a,b=length*.30,length*.70
    for y in (top+.25,top+.52):
        front.face(a,b,y,y+.047,-1.00,STEEL)
    for i in range(1,5):
        s=a+(b-a)*i/5
        front.face(s,s+.05,top,top+.55,-1.00,STEEL)
    _veranda(front,landing,joint,stairs)
    return True
