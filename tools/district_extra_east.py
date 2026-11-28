"""Street facades of Zhemchuzhny Bereg at Prospekt Geroev 30 and 32.

Plan and stepped 10/11/12 storeys: © OpenStreetMap contributors, ODbL.
https://www.openstreetmap.org/way/594547881
https://www.openstreetmap.org/way/864178456
https://www.openstreetmap.org/way/864178457
https://www.openstreetmap.org/way/242538969 (continuous public footway).

The address panorama shows the pavement, separate level and stepped shop
thresholds, pale portal, open loggias and projecting faceted glazed stacks:
https://yandex.ru/maps/2/saint-petersburg/house/prospekt_geroyev_32/Z0kYdwJhS0IOQFtjfXR0dn5rYw==/panorama/
camera 30.151079222 E, 59.8574776171 N, bearing 152.4 degrees,
panorama 1253600016_627307133_23_1783515201. The view ray meets the facade
at (346.694, -486.824) m. The rear and distant street rhythm use the
developer's photographs of the complex and the cladding contractor's gallery:
https://bpearl.net/upload/resize_cache/iblock/69c/997_748_2/SME00458.jpg
https://bpearl.net/upload/resize_cache/iblock/11e/997_748_2/DJI_0720.jpg
https://www.ism-fasad.ru/images/objects/zhk-zhemchuzhnyi-bereg/zhk-zhemchuzhknyi-bereg-big-12.jpg
https://bpearl.net/zhilye-kompleksy/zhemchuzhnyy-bereg/

All mesh geometry is original; photographs are visual references. The floor
pitch follows the district's 3.05 m convention. Window, bay, step, paving
and parapet dimensions are estimates. The public sidewalk stays at grade.
"""
import math

from shapely.geometry import Point, Polygon
from shapely.geometry.polygon import orient

from katernikov import Wall


SECTIONS = {'594547881': 10, '864178456': 11, '864178457': 12}
BACK_BLOCK = '594547875'
SIDEWALK = '242538969'
GEROYEV_30_LOW_WING = frozenset(('594547877', '860296465'))
ENTRY = (346.69402, -486.82352)
# Two OSM nodes at the ends of the northern wall of the twelve-storey part.
FRONT = ((306.796605, -475.88795), (353.418, -488.667))
PORCELAIN = (225, 211, 190)
UMBER = (132, 100, 91)
PLINTH = (82, 83, 82)
RECESS = (57, 60, 62)
MULLION = (78, 82, 84)
GLASS = (118, 144, 151)
ROOF = (111, 116, 116)
PITCH = 3.05


def geroyev_30_ground_floor(mesh, key, a, b, low, high, color):
    """Ground-floor glazing on the mapped street and courtyard faces of no. 30."""
    if key not in GEROYEV_30_LOW_WING:
        return False
    length = math.dist(a, b)
    # Select the two long runs as they cross the mapped building-part join.
    if length < 20. or abs(b[1] - a[1]) <= .8 * length:
        return False
    wall = Wall(mesh, a, b)
    # Material 7's existing bay grid supplies the opening positions and sizes.
    pitch = 3.25
    sill, head = max(low, .24 * PITCH), min(high, .81 * PITCH)
    if head - sill < .003:
        return False
    wall.face(0., wall.length, low, sill, 0., color)
    wall.face(0., wall.length, head, high, 0., color)
    variant = round(a[0]) + 3 * round(a[1])
    cursor = 0.
    for bay in range(math.ceil(wall.length / pitch)):
        left = pitch * (bay + .18)
        right = min(wall.length, pitch * (bay + .77))
        if right - left < .003:
            break
        wall.face(cursor, left, sill, head, 0., color)
        wall.window(left, right, sill, head, .10, variant + 5 * bay, sill_overhang=0.)
        cursor = right
    wall.face(cursor, wall.length, sill, head, 0., color)
    return True


def geroyev_34_corner(mesh, outline, key, a, b, low, high, color):
    """Keep the incomplete ground-floor pane out of the northwest corner."""
    if key != '594547886' or b[1] != outline.bounds[1] or a[1]-b[1] <= abs(a[0]-b[0]):
        return False
    wall = Wall(mesh, a, b)
    # Material 7 repeats the pane window between .18 and .77 of each bay.
    pitch = 3.25
    bays = wall.length / pitch
    last = math.floor(bays)
    if not .18 < bays-last < .77:
        return False
    start = pitch * (last + .18)
    wall.face(0., start, low, high, 0., color, 7)
    wall.face(start, wall.length, low, high, 0., color)
    return True


def _window_band(wall, left, right, lo, hi, color, floor_zero):
    # Material 7 supplies the clear pairs of ordinary windows on this wall.
    # Keep their grid centred within the strip as it rounds each corner.
    repeats = max(1, round((right-left)/3.3))
    uv = [(0., lo-floor_zero), (3.25*repeats, lo-floor_zero),
          (3.25*repeats, hi-floor_zero), (0., hi-floor_zero)]
    wall.face(left, right, lo, hi, 0, color, 7, uv)


def _glass_stack(wall, a, b, lo, hi):
    # Very shallow chamfers read from the pavement while staying above it.
    corner = min(.82, (b-a)*.16)
    edges = ((a, 0.), (a+corner, .48), (b-corner, .48), (b, 0.))
    for (s,d), (t,e) in zip(edges,edges[1:]):
        a0, b0 = wall.pt(s,lo,d), wall.pt(t,lo,e)
        normal = math.atan2(b0[0] - a0[0], a0[2] - b0[2])
        wall.m.quad(a0, b0, wall.pt(t,hi,e), wall.pt(s,hi,d),
                    GLASS, 27, ((normal, 0.),) * 4)
    wall.m.quad(*(wall.pt(s,lo,d) for s,d in edges), PLINTH)
    wall.m.quad(*(wall.pt(s,hi,d) for s,d in reversed(edges)), MULLION)
    for x in (a+corner, (a+b)/2, b-corner):
        wall.face(x-.042,x+.042,lo,hi,.505,MULLION)
    for level in range(1, round((hi-lo)/PITCH)+1):
        y = lo+level*PITCH
        if y+.09 < hi:
            wall.face(a+corner,b-corner,y,y+.09,.505,MULLION)


def _portal(wall, left, right, lo, hi):
    # Two different thresholds in the central address view. From the street
    # the elevated opening is on the right (the western half of this face).
    mid = (left+right)/2
    for a,b,sill in ((left,mid,.47), (mid,right,.025)):
        cap = min(hi,3.04)
        wall.face(a,b,lo,sill,0,PLINTH)
        wall.face(a,b,sill,cap,-.18,RECESS)
        centre = (a + b) * .5
        glass_uv = ((math.atan2(wall.dx, -wall.dz), 0.),) * 4
        for start, end in ((a+.19, centre-.028), (centre+.028, b-.18)):
            wall.face(start,end,sill+.12,cap-.19,-.15,GLASS,27,glass_uv)
        wall.face(centre-.028,centre+.028,sill+.12,cap-.19,-.15,MULLION)
        wall.face(a+.17,b-.16,cap-.72,cap-.66,-.11,MULLION)
        wall.shelf(a,b,sill,-.18,0,PLINTH)
        wall.jamb(a,sill,cap,-.18,0,PLINTH)
        wall.jamb(b,sill,cap,-.18,0,PLINTH)
        wall.face(a,b,cap,hi,0,PORCELAIN)


def _street_unit(wall, left, right, base, eave, entry=None):
    width = right-left
    mid = entry if entry is not None else left+width*.73
    opening = min(2.35,width*.105)
    a,b = mid-opening,mid+opening
    pier = .64
    storefront = base+3.65
    crown = eave-2*PITCH
    glass0,glass1 = left+width*.10, left+width*.30
    for s,t in ((left,glass0), (glass1,a-pier), (b+pier,right)):
        wall.face(s,t,base,storefront,0,PLINTH,7)
        _window_band(wall,s,t,storefront,crown,UMBER,storefront)
        _window_band(wall,s,t,crown,eave,PORCELAIN,storefront)
    wall.face(glass0,glass1,base,storefront,0,PLINTH,7)
    _glass_stack(wall,glass0,glass1,storefront,eave-.66)
    wall.face(glass0,glass1,eave-.66,eave,0,PORCELAIN)
    wall.face(a-pier,a,base,eave+.75,0,PORCELAIN)
    wall.face(b,b+pier,base,eave+.75,0,PORCELAIN)
    if entry is not None:
        _portal(wall,a,b,base,storefront)
    else:
        wall.face(a,b,base,storefront,0,PLINTH,7)
    wall.face(a,b,storefront,eave,-.74,RECESS)
    wall.jamb(a,storefront,eave,-.74,0,PORCELAIN)
    wall.jamb(b,storefront,eave,-.74,0,PORCELAIN)
    for floor in range(round((eave-storefront)/PITCH)):
        y = storefront + floor*PITCH
        wall.shelf(a,b,y,-.74,0,(149,146,137))
        wall.face(a,b,y,y+.25,0,PORCELAIN)
        wall.face(a,b,y+.25,y+.85,-.10,(119,117,111))
        wall.face(a,b,y+.86,y+.92,-.08,MULLION)
    wall.face(a,b,eave-.38,eave,0,PORCELAIN)
    # A slit in the projecting crown shows sky above the final loggia.
    wall.face(a,b,eave+.48,eave+.75,0,PORCELAIN)
    wall.face(mid-.12,mid+.12,eave,eave+.48,0,PORCELAIN)


def _party_height(wall):
    # At either of these two mapped joins only the exposed step of the higher
    # roof needs a wall. The section below it is solid on both sides.
    centre = wall.pt(wall.length*.5,0,0)
    for x,z,lower in ((355.406,-481.437,11), (380.965,-488.444,10)):
        if math.hypot(centre[0]-x, centre[2]-z)<.08:
            return lower*PITCH+.6
    return None


def build_facade(m, p, key, tags, base, eave):
    """Call on each resolved section in outer_district._building_mesh."""
    if key not in SECTIONS:
        return False
    p = orient(p, sign=1)
    for ring in (p.exterior,*p.interiors):
        coords = list(ring.coords)
        for a,b in zip(coords,coords[1:]):
            if math.dist(a,b)<.015:
                continue
            wall = Wall(m,a,b)
            length = wall.length
            neighbour = _party_height(wall)
            if neighbour is not None:
                wall.face(0,length,neighbour,eave,0,PORCELAIN)
            elif wall.dx>.94 and wall.dz<0 and length>19:
                units = max(1,round(length/23.))
                entry_s = (ENTRY[0]-a[0])*wall.dx + (ENTRY[1]-a[1])*wall.dz
                for i in range(units):
                    s,t = length*i/units,length*(i+1)/units
                    entry = entry_s if key=='864178457' and s<entry_s<t else None
                    _street_unit(wall,s,t,base,eave,entry)
            else:
                storefront = base+3.65
                cap = eave-2*PITCH
                count = max(1,round(length/18.))
                for i in range(count):
                    s,t = length*i/count,length*(i+1)/count
                    wall.face(s,t,base,storefront,0,PLINTH,7)
                    if t-s<8:
                        _window_band(wall,s,t,storefront,cap,UMBER,storefront)
                        _window_band(wall,s,t,cap,eave,PORCELAIN,storefront)
                        continue
                    cut = s+(t-s)*.31
                    _glass_stack(wall,s,cut,storefront,eave-.65)
                    wall.face(s,cut,eave-.65,eave,0,PORCELAIN)
                    _window_band(wall,cut,t,storefront,cap,UMBER,storefront)
                    _window_band(wall,cut,t,cap,eave,PORCELAIN,storefront)
    m.slab(p,eave,ROOF)
    return True


def build(m, obstacles, sidewalk=None):
    """Add the photographed short entrance approach; obstacles is bake.block."""
    wall = Wall(m,*FRONT)
    mid = (ENTRY[0]-wall.a[0])*wall.dx + (ENTRY[1]-wall.a[1])*wall.dz

    def strip(left,right,back,front,top):
        return Polygon([wall.pt(mid+s,top,d)[::2] for s,d in
                        ((left,back),(right,back),(right,front),(left,front))])

    # Two-toned interlocking paving lies between the door and existing
    # asphalt footway. Keep the original through route completely clear.
    paving = strip(-2.56,2.56,0,4.03,.024)
    border = (139, 139, 130)
    riser = (119, 116, 109)
    # The border and field share the same walked surface and support.
    strips = (
        (-2.56, 2.28, 0., 3.86, (162, 153, 141)),
        (-2.56, 2.28, 3.86, 4.03, border),
        (2.28, 2.56, 0., 4.03, border),
    )
    for left, right, back, front, tint in strips:
        m.slab(strip(left,right,back,front,.024),.024,tint,38,lambda x,z:(0.,0.))
    if sidewalk is not None:
        # Close the narrow grass seam using the mapped edge of the footway.
        seam = strip(-2.56, 2.56, 4.03, 4.13, .024)
        infill = seam.difference(sidewalk)
        joined = paving.union(infill)
        if isinstance(infill, Polygon) and 0. < infill.area < seam.area and isinstance(joined, Polygon):
            m.slab(infill, .024, border, 38, lambda x,z: (0.,0.))
            # Close the exposed lip against the lower asphalt surface.
            edge = list(orient(infill, sign=-1).exterior.coords)
            for a, b in zip(edge, edge[1:]):
                centre = Point((a[0] + b[0]) / 2, (a[1] + b[1]) / 2)
                if sidewalk.distance(centre) < 1.e-7:
                    trim = Wall(m, a, b)
                    trim.face(0., trim.length, 0., .024, 0., riser)
            paving = joined
    obstacles(paving,.024)
    # A short stair on the west half, beside the flush eastern doorway.
    # Use one polygon per terrace for both its visible top and walk support.
    for back,front,top in ((1.00,1.34,.17),(.66,1.00,.32),(0,.66,.47)):
        tread = strip(-2.26,-.13,back,front,top)
        m.walls(tread,.024,top,riser)
        m.slab(tread,top,(164,159,147),38,lambda x,z:(2.,0.))
        obstacles(tread,top)
