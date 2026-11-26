"""The public crossing and kerbside by the stop 'ulitsa Katernikov, 8'."""
from shapely.geometry import LineString, Point, box, GeometryCollection
import outer_parking
import street_light
import valaam_bridge

CROSSING = '1185663429'
KERB_SURVEYS = (('782564094', {'1185663419'}),
                (CROSSING, {'1185663420', '1192121587'}),
                ('782564089', {'1192121588', '1192121585', '1192121586'}),
                ('782564083', {'95495620'}))


def measured_widths(roads):
    # Each crossing has lowered kerbs at both endpoints. Use their separation
    # transverse to the road. A uniform residential default cut the street
    # width in half at driveways even though its carriageway continues.
    survey_ids = {key for key, _ in KERB_SURVEYS}
    surveyed = {key: abs(line.coords[-1][0]-line.coords[0][0])
                for _,line,_,key in roads if key in survey_ids}
    widths = {segment: surveyed[key] for key,segments in KERB_SURVEYS
              if key in surveyed for segment in segments}
    # Past the north approach the street curves west. The zebra just before
    # its one-way split spans both lanes at an angle to the local x axis.
    north_crossing = next((line for _,line,_,key in roads if key == '782564086'), None)
    if north_crossing is not None:
        widths.update(dict.fromkeys(('1192121567', '1192121566'), north_crossing.length))
    # The north approach continues the same two lanes over the abutment.
    # The residential fallback otherwise halves the road at that joint.
    widths.update(dict.fromkeys((valaam_bridge.ROAD_ID, '154804584'), valaam_bridge.ROAD_WIDTH))
    return [(tags,line,widths.get(key,original),key) for tags,line,original,key in roads]


def road_paint(m,x0,z0,x1,z1,height,color):
    m.quad((x0,height,z0),(x1,height,z0),(x1,height,z1),(x0,height,z1),color)


def crossing_sign(m,x,z,face,block):
    metal=(112,123,129)
    m.box(x,0,z,.07,3.04,.07,metal)
    m.box(x,2.16,z,.78,.78,.07,(183,210,68))
    def panel(coords,offset,color):
        pts=[(x+u,y,z+face*offset) for u,y in coords]
        if len(pts)==3:m.tri(*pts,color)
        else:m.quad(*pts,color)
    panel([(-.302,2.25),(.302,2.25),(.302,2.85),(-.302,2.85)],.039,(38,80,148))
    panel([(-.258,2.31),(.258,2.31),(0,2.79)],.042,(236,237,224))
    ink=(54,62,63)
    panel([(-.035,2.60),(.023,2.61),(.056,2.50),(-.014,2.47)],.045,ink)
    panel([(-.014,2.50),(.037,2.49),(.12,2.34),(.072,2.34)],.046,ink)
    panel([(-.015,2.50),(.021,2.47),(-.091,2.34),(-.142,2.34)],.046,ink)
    panel([(-.060,2.62),(-.012,2.62),(-.012,2.67),(-.06,2.67)],.045,ink)
    for i in range(3):
        u=-.21+i*.145
        panel([(u,2.318),(u+.07,2.318),(u+.09,2.344),(u+.02,2.344)],.048,ink)
    # Inclined solar collector above each fluorescent-backed sign.
    m.quad((x-.23,3.04,z-.12),(x+.23,3.04,z-.12),(x+.23,3.55,z+.13),(x-.23,3.55,z+.13),
           (57,75,95))
    block(Point(x,z).buffer(.065,quad_segs=3))


def speed_table(m,x,z,half_width,block):
    rubber=(63,66,65)
    for i in range(2):
        z0,z1=((z-.24,z),(z,z+.24))[i]
        a,b=((.019,.085),(.085,.019))[i]
        m.quad((x-half_width,a,z0),(x+half_width,a,z0),(x+half_width,b,z1),(x-half_width,b,z1),rubber)
        for k in range(-8,9):
            xx=x+k*.62
            m.quad((xx-.13,a+.003,z0),(xx+.13,a+.003,z0),(xx+.13,b+.003,z1),(xx-.13,b+.003,z1),
                   (198,167,74))
        for k in range(6):
            start=z0+(z1-z0)*k/6
            end=z0+(z1-z0)*(k+1)/6
            block(box(x-half_width,start,x+half_width,end),a+(b-a)*(k+.5)/6)


def dropped_approach(m,line,kerb,block):
    """Build the two surveyed asphalt links between street and sidewalk."""
    pts=list(line.coords)
    if Point(pts[-1]).distance(kerb)<Point(pts[0]).distance(kerb):pts.reverse()
    path=LineString(pts)
    # The two approaches here are straight and 6.7/7.6 m long. Taper back
    # into the existing sidewalk at its actual, mapped junction.
    dx=(pts[-1][0]-pts[0][0])/path.length
    dz=(pts[-1][1]-pts[0][1])/path.length
    def point(s,h,side):
        return (pts[0][0]+dx*s-dz*side,h,pts[0][1]+dz*s+dx*side)
    def height(s):
        return max(.012,min(.112,.012+s*.065,.012+(path.length-s)*.065))
    stations=(0.,1.54,path.length-1.54,path.length)
    for s,t in zip(stations,stations[1:]):
        top=[point(s,height(s),-1.05),point(t,height(t),-1.05),
             point(t,height(t),1.05),point(s,height(s),1.05)]
        m.quad(*top,(110,112,107),38,[(3,0)]*4)
        for side in (-1.05,1.05):
            m.quad(point(s,0,side),point(t,0,side),point(t,height(t),side),point(s,height(s),side),(119,124,118))
        slices=1 if abs(height(t)-height(s))<.001 else 10
        for i in range(slices):
            start=s+(t-s)*i/slices;end=s+(t-s)*(i+1)/slices
            a,b=path.interpolate(start),path.interpolate(end)
            footprint=LineString([a,b]).buffer(1.05,cap_style='flat')
            block(footprint,height((start+end)*.5))


def decorate(m,features,block):
    _,roads,points=features
    crossing=next((l for _,l,_,key in roads if key==CROSSING),None)
    if crossing is None:return
    points_by_id={key:pos for _,pos,key in points}
    left,right=sorted((crossing.coords[0],crossing.coords[-1]))
    x,z=(left[0]+right[0])*.5,(left[1]+right[1])*.5
    half=(right[0]-left[0])*.5
    for _,line,_,key in roads:
        if key in ('1185663427','1185663428'):
            dropped_approach(m,line,crossing,block)
    def centre(s):return x-.0054*(s-z)
    for s in (38.,72.7,108.8,145.5,181.6,218.4,255.0,291.):
        street_light.lamp(m,centre(s)-half-.52,s,True,block,lambda *_:None,direction=1)
    for key in ('11013618877','11013618878'):
        if key in points_by_id:
            xx,zz=points_by_id[key]
            speed_table(m,xx,zz,half-.33,block)
    crossing_sign(m,left[0]-.48,z-2.1,-1,block)
    crossing_sign(m,right[0]+.48,z+2.1,1,block)
    # Yellow inserts share the original crossing footprint with the white bars.
    for i in range(int((right[0]-left[0])//1.0)-1):
        xx=left[0]+1.10+i
        road_paint(m,xx-.21,z-1.54,xx+.21,z+1.54,.031,(213,184,103))
    if '11013618876' in points_by_id:
        bx,bz=points_by_id['11013618876']
        road_paint(m,bx-.40,bz+2.5,bx+1.28,bz+17.5,.020,(165,117,99))
        for i in range(3):
            top=bz+3.8+4.3*i
            xx=centre(top)+half-.18
            for a,b in [((xx,top),(xx-1.65,top+1.9)),((xx-1.65,top+1.9),(xx,top+4.3))]:
                m.slab(LineString([a,b]).buffer(.060,cap_style='flat'),.034,(207,175,75))
    # Parallel spaces visible on the western kerb in the street panorama.
    for i,s in enumerate((88.8,95.5,102.3,109.2,116.8)):
        xx=centre(s)-half+1.27
        bay=box(xx-1.22,s-3.05,xx+1.22,s+3.05)
        outer_parking.place_car(m,bay,xx,s,0.,f'katernikov-kerb-{i}',GeometryCollection(),block,False)
