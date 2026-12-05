"""Bake Grisha's original clothing and body in the NPC rig's metre coordinates.

Run `blender -b --factory-startup --python tools/grisha_body.py -- <output>`.
GRB1 uses LE counts, 20-byte vertices and unsigned 16-bit triangle indices.
"""
from pathlib import Path
import struct
import sys

import bpy
import numpy as np


HIP, KNEE, ANKLE = .875, .485, .112
SHOULDER, ELBOW = 1.395, 1.112
VERTEX = np.dtype([('xyz','<f4',3), ('normal','i1',3), ('part','u1'), ('rgb','u1',3), ('material','u1')])
SKIN = (211., 169., 145.)


def unit(points):
    return points / np.linalg.norm(points, axis=-1, keepdims=True).clip(1e-12)


def bridge(a, b, sides):
    ring = np.arange(sides)
    next_ = np.roll(ring, -1)
    return np.vstack((np.c_[a+ring, b+ring, b+next_], np.c_[a+ring, b+next_, a+next_]))


def shell(rings, closed=False):
    rings = np.asarray(rings)
    n, sides, _ = rings.shape
    p = rings.reshape(-1, 3)
    f = [bridge(i*sides, ((i+1)%n)*sides, sides) for i in range(n if closed else n-1)]
    if not closed:
        ring = np.arange(sides)
        next_ = np.roll(ring, -1)
        f.extend((np.c_[np.full(sides,len(p)), ring, next_],
                  np.c_[np.full(sides,len(p)+1), (n-1)*sides+next_, (n-1)*sides+ring]))
        p = np.vstack((p, rings[0].mean(axis=0), rings[-1].mean(axis=0)))
    return outward(p, np.vstack(f))


def outward(p, f):
    a, b, c = p[f].transpose(1, 0, 2)
    volume = np.einsum('ij,ij->', a-p.mean(axis=0), np.cross(b-a,c-a))
    return p, f if volume>0 else f[:,::-1].copy()


def oval(rows, sides, detail=None):
    """Closed form from rings containing y, lateral/forward centres and radii."""
    y, x, z, rx, rz = np.asarray(rows).T[:, :, None]
    theta = np.arange(sides)[None,:]*(2*np.pi/sides)
    c, s = np.cos(theta), np.sin(theta)
    px, py, pz = x+rx*c, np.broadcast_to(y,(len(y),sides)).copy(), z+rz*s
    if detail is not None:
        px, py, pz = detail(px, py, pz, c, s, y)
    return shell(np.stack((px, py, pz),axis=2))


def rows_between(rows, steps):
    rows = np.asarray(rows)
    axis = np.sort(np.unique(np.r_[np.linspace(rows[0,0], rows[-1,0],steps),rows[:,0]]))
    return np.column_stack([axis]+[np.interp(axis,rows[:,0],column) for column in rows.T[1:]])


def tube(path, radii, sides, hint):
    path = np.asarray(path)
    t = np.roll(path,-1,axis=0)-np.roll(path,1,axis=0)
    t[0],t[-1] = path[1]-path[0],path[-1]-path[-2]
    t = unit(t)
    a = unit(hint-(t@hint)[:,None]*t)
    b = np.cross(t,a)
    radius = np.asarray(radii)
    angle = np.arange(sides)[None,:,None]*(2*np.pi/sides)
    return shell(path[:,None]+a[:,None]*radius[:,0,None,None]*np.cos(angle)
                 +b[:,None]*radius[:,1,None,None]*np.sin(angle))


def reflect(geometry, side, offset=0.):
    p, f = geometry
    return p*(side,1.,1.)+(side*offset,0.,0.), f if side>0 else f[:,::-1].copy()


def smooth_union(name, pieces, target, voxel, iterations=3):
    """Join the garment envelopes before assigning rigid bones to the surface."""
    p, f, count = [], [], 0
    for points, faces in pieces:
        p.extend(points.tolist())
        f.extend((faces+count).tolist())
        count += len(points)
    data = bpy.data.meshes.new(name)
    data.from_pydata(p, [], f)
    data.update()
    obj = bpy.data.objects.new(name, data)
    bpy.context.collection.objects.link(obj)
    bpy.context.view_layer.objects.active = obj
    obj.select_set(True)
    data.remesh_voxel_size = voxel
    bpy.ops.object.voxel_remesh()
    smooth = obj.modifiers.new('Blend garment joins','SMOOTH')
    smooth.factor, smooth.iterations = .95, iterations
    bpy.ops.object.modifier_apply(modifier=smooth.name)
    reduction = obj.modifiers.new('Mobile garment triangles','DECIMATE')
    reduction.ratio = min(1., target/len(obj.data.vertices))
    bpy.ops.object.modifier_apply(modifier=reduction.name)
    result = obj.data
    result.calc_loop_triangles()
    points = np.asarray([v.co[:] for v in result.vertices],dtype=np.float64)
    faces = np.asarray([t.vertices[:] for t in result.loop_triangles],dtype=np.int32)
    bpy.data.objects.remove(obj, do_unlink=True)
    return outward(points, faces)


class Body:
    def __init__(self):
        self.vertices, self.indices = [], []
        self.count = 0

    def add(self, geometry, part, rgb):
        p,f = geometry
        a,b,c = p[f].transpose(1,0,2)
        area_normals = np.cross(b-a,c-a)
        normals = np.zeros_like(p)
        for column in f.T:
            np.add.at(normals,column,area_normals)
        data = np.empty(len(p),dtype=VERTEX)
        data['xyz'], data['normal'] = p, np.rint(unit(normals)*127.).clip(-127,127)
        data['part'], data['rgb'], data['material'] = part, np.rint(rgb).clip(0,255), 4
        self.vertices.append(data)
        self.indices.append(f+self.count)
        self.count += len(p)

    def save(self, destination):
        v, i = np.concatenate(self.vertices), np.concatenate(self.indices).ravel()
        if not 0<len(v)<60_000 or i.max()>=len(v) or i.min()<0:
            raise ValueError('Grisha body exceeds the common unsigned-index range')
        if not np.isfinite(v['xyz']).all() or (v['normal']==0).all(axis=1).any():
            raise ValueError('Invalid body vertex')
        destination.parent.mkdir(parents=True,exist_ok=True)
        destination.write_bytes(struct.pack('<4sII',b'GRB1',len(v),len(i))+v.tobytes()+i.astype('<u2').tobytes())
        print(f'GRB1: {len(v)} vertices and {len(i)} indices')


def shade(rgb, value):
    return np.asarray(rgb) + np.asarray(value)[...,None]


def cotton(points, base):
    x,y,z = points.T
    weave = 1.7*np.sin(103*x+34*y)*np.sin(76*z-37*y) + .8*np.sin(227*y-19*x)
    return shade(base,weave)


def tee_drape(x,y,z,c,s,height):
    front, back = np.maximum(-s,0), np.maximum(s,0)
    folds = np.zeros_like(x)
    for t, slope, amplitude, width in ((.935,-.060,.0058,.012),(.970,.068,.0068,.014),
                                       (1.027,-.068,.0048,.017),(1.145,.100,.0045,.018)):
        center = t+slope*c
        ridge = (y-center)/width
        folds += amplitude*np.exp(-ridge**2)*(front**.65+.45*back)*(.46+.54*np.abs(c))
        folds -= amplitude*.46*np.exp(-(ridge-1.00)**2)*front
    z += s*folds
    x += c*folds*.78
    # Keep the cotton below the front opening outside the moving neck mesh.
    z -= .011*front**1.7*np.exp(-((height-1.441)/.026)**2)
    y -= .008*front**1.6*np.exp(-((height-1.456)/.039)**2)
    return x,y,z


def tee(body):
    torso_rows = ((.893,0.,.003,.165,.094),(.904,0.,.003,.164,.097),(.926,0.,.005,.161,.094),
                  (.984,0.,.006,.149,.084),(1.066,0.,.005,.146,.092),(1.157,0.,.003,.154,.101),
                  (1.250,0.,.002,.171,.106),(1.324,0.,.004,.179,.101),
                  (1.373,0.,.003,.174,.093),(1.408,0.,.005,.161,.083),
                  (1.435,0.,.006,.113,.066),(1.452,0.,.004,.069,.056),(1.458,0.,.003,.058,.049))
    sleeve_rows = ((1.225,.203,.002,.053,.057),(1.236,.203,.002,.054,.058),
                   (1.268,.200,.003,.054,.057),(1.317,.198,.005,.057,.064),
                   (1.358,.191,.006,.057,.062),(SHOULDER,.177,.007,.050,.053),
                   (1.417,.161,.005,.041,.045),(1.425,.150,.005,.035,.036))
    def sleeve_fold(x,y,z,c,s,height):
        delta = .0039*np.exp(-((height-1.259-.014*s)/.009)**2) * (.6+.4*c)
        return x+c*delta,y-.0038*c,z+s*delta
    torso = oval(rows_between(torso_rows,42),64,tee_drape)
    sleeve = oval(rows_between(sleeve_rows,22),38,sleeve_fold)
    p,f = smooth_union('cotton', (torso,reflect(sleeve,-1),sleeve), 1280, .0048)
    x,y,z = p.T
    side = np.where(x<0,7,9)
    cut = .158 + .027*np.clip((y-1.240)/.179,0,1)
    part = np.where((np.abs(x)>cut)&(y>1.212), side, 0)
    cuff_seam = np.exp(-((y-1.239-.002*np.sign(z))/.007)**2) * (np.abs(x)>.174)
    hem_seam = np.exp(-((y-.908)/.006)**2)
    color = cotton(p,(31.,32.,35.)) + (cuff_seam*4.+hem_seam*2.5)[:,None]
    body.add((p,f),part,color)
    # Rib-knit crew collar follows the sloped neck opening.
    t = np.arange(56)*(2*np.pi/56)
    c,s = np.cos(t), np.sin(t)
    ring = []
    for inset,y in ((0.,1.446),(.0015,1.451),(.0040,1.458),(.010,1.462),(.015,1.459),(.016,1.450)):
        front = np.maximum(-s,0.)
        v = y - .009*front**1.3
        ring.append(np.c_[c*(.073-inset),v,.004+s*(.061+front*.008-inset*.85)])
    scale = np.tile((1.3*np.cos(28*t))[None,:,None],(len(ring),1,1)).reshape(-1,1)
    body.add(shell(ring,closed=True),0,np.array([38.,39.,43.])+scale)


def bare_arms(body):
    rows = ((.842,.210,-.001,.014,.025),(.852,.211,-.002,.018,.031),(.869,.210,-.002,.019,.035),
            (.888,.209,.000,.017,.032),(.905,.209,.001,.016,.024),(.919,.208,.000,.017,.024),
            (.943,.208,.001,.020,.028),(.979,.207,.003,.026,.034),(1.02,.206,.007,.031,.040),
            (1.065,.204,.007,.035,.043),(1.092,.202,.004,.032,.039),(ELBOW,.202,.000,.032,.037),
            (1.132,.201,.000,.034,.040),(1.175,.200,-.003,.038,.043),(1.220,.198,-.002,.040,.046),
            (1.255,.195,.000,.040,.047),(1.283,.187,.002,.037,.042))
    def contour(x,y,z,c,s,h):
        muscle = .0028*np.exp(-((h-1.18)/.056)**2)*np.maximum(-s,0.)**2
        ulna = .0025*np.exp(-((h-1.008)/.101)**2)*np.maximum(s*c,0.)
        return x+c*(muscle+ulna), y, z+s*(muscle+ulna)
    pieces = [oval(rows,24,contour)]
    # At rest the palm faces the thigh. Each relaxed finger curls towards it.
    tips = []
    for finger,z in enumerate((-.025,-.009,.007,.022)):
        top = (.863,.858,.856,.859)[finger]
        bottom = (.805,.790,.798,.819)[finger]
        thickness = (1.0,1.03,.93,.82)[finger]
        t = np.array([0.,.14,.32,.48,.67,.84,1.])
        curl = t*t*(.013+.002*finger)
        path = np.c_[.211-curl,top+(bottom-top)*t,z+t*(z+.008)*.22]
        a = thickness*np.array([.0082,.0080,.0075,.0069,.0071,.0062,.0025])
        b = thickness*np.array([.0085,.0081,.0076,.0072,.0066,.0060,.0030])
        pieces.append(tube(path,np.c_[a,b],10,np.array([1.,0.,0.])))
        tips.append(path[-1])
    thumb = ((.204,.887,-.026),(.203,.877,-.032),(.201,.862,-.040),(.196,.849,-.047),
             (.190,.835,-.048),(.188,.830,-.046))
    widths = ((.011,.011),(.012,.012),(.011,.011),(.009,.010),(.008,.008),(.003,.004))
    pieces.append(tube(thumb,widths,12,np.array([1.,0.,0.])))
    tips.append(thumb[-1])
    surface = smooth_union('skin',pieces,766,.00155,iterations=2)
    p,_ = surface
    x,y,z = p.T
    forearm = np.clip((y-.877)/.320,0.,1.)
    pink = np.exp(-((y-.850)/.043)**2)
    rgb = shade(SKIN,2.*np.sin(z*63. + y*30.)) + pink[:,None]*(2.,-4.,-4.)
    rgb += forearm[:,None]*(0.,2.,3.)
    for tx,ty,tz in tips:
        nail = np.exp(-((y-ty-.007)/.005)**2-((z-tz)/.006)**4)*np.clip((x-tx)/.005,0.,1.)
        rgb += nail[:,None]*(9.,10.,9.)
    for side,upper in ((-1,7),(1,9)):
        part = np.where(y>=ELBOW,upper,upper+1)
        body.add(reflect(surface,side),part,rgb)


def denim(body):
    hips = oval(((.766,0.,.006,.093,.063),(.805,0.,.007,.126,.078),(.863,0.,.008,.153,.082),
                 (.889,0.,.007,.145,.076),(.910,0.,.005,.133,.069),(.930,0.,.005,.130,.066)),44)
    leg_rows = ((.082,.086,.001,.040,.048),(.095,.086,.000,.045,.051),
                (.125,.084,.003,.047,.052),(.181,.085,.003,.045,.051),(.254,.087,.009,.046,.052),
                (.325,.089,.010,.052,.058),(.403,.090,.006,.054,.058),
                (KNEE,.090,-.001,.057,.059),(.559,.090,-.001,.059,.055),(.641,.088,.005,.067,.060),
                (.726,.087,.007,.074,.070),(.798,.083,.010,.079,.075),
                (.846,.080,.007,.079,.080),(.867,.079,.005,.076,.076))
    def crease(x,y,z,c,s,height):
        rise = np.zeros_like(x)
        for level,slope,peak,w in ((.126,-.018,.0047,.011),(.169,.023,.0035,.012),
                                   (.426,.033,.0036,.014),(.482,-.034,.0045,.018),
                                   (.535,.024,.0032,.012),(.703,.043,.0042,.019)):
            d=(y-level-slope*c)/w
            rise += peak*(np.exp(-d*d)-.44*np.exp(-(d-1.23)**2))*(.53+.47*np.maximum(-s,0))
        return x+c*rise,y,z+s*rise
    leg = oval(rows_between(leg_rows,47),40,crease)
    p,f = smooth_union('denim', (hips,reflect(leg,-1),leg), 1290, .0047)
    x,y,z = p.T
    limb = np.where(x<0,1,4)
    part = np.where((y>HIP-.015)|((y>.747)&(np.abs(x)<.035)),0,np.where(y>=KNEE,limb,limb+1))
    outside = (np.abs(x)>.125)&(y<.874)
    seam = np.exp(-((z-.005)/.0060)**2)*outside
    fade = np.exp(-((np.abs(x)-.086)/.059)**2)*(np.maximum(-z,0)*13.)*np.clip((y-.12)/.35,0.,1.)
    pocket = np.exp(-((y-.818-.84*(np.abs(x)-.110))/.008)**2)*np.exp(-((np.abs(x)-.120)/.032)**4)*(z<-.040)
    volume = cotton(p,(48.,55.,66.)) + (8.*fade+6.*seam-7.*pocket)[:,None]
    body.add((p,f),part,volume)


SHOE_OUTLINE = np.array(((-.036,.081),(-.050,.054),(-.049,.007),(-.046,-.046),(-.048,-.100),
                         (-.048,-.132),(-.038,-.153),(-.023,-.164),(-.007,-.168),
                         (.015,-.165),(.035,-.154),(.050,-.133),(.057,-.106),(.055,-.064),
                         (.048,-.015),(.045,.038),(.038,.073),(.021,.089),(-.010,.091)))


def shoe_outline():
    p = SHOE_OUTLINE
    a,b,c,d = np.stack([np.roll(p,n,axis=0) for n in (1,0,-1,-2)])
    t=.5
    midpoint = b+.5*t*(c-a+t*(2*a-5*b+4*c-d+t*(3*(b-c)+d-a)))
    return np.stack((p,midpoint),axis=1).reshape(-1,2)


def surface_top(geometry, coords):
    p, f = geometry
    a,b,c = p[f].transpose(1,0,2)
    b,c=b-a,c-a
    cross = lambda u,v: u[...,0]*v[...,1]-u[...,1]*v[...,0]
    basis = (0,2)
    det = cross(b[:,basis],c[:,basis])
    stable = abs(det)>1e-10
    a,b,c,det = a[stable],b[stable],c[stable],det[stable]
    delta = coords[:,None]-a[:,basis]
    u,v = cross(delta,c[:,basis])/det, cross(b[:,basis],delta)/det
    top = np.where((u>=-1e-7)&(v>=-1e-7)&(u+v<1.0000001),a[:,1]+u*b[:,1]+v*c[:,1],-np.inf).max(axis=1)
    if not np.isfinite(top).all():
        raise ValueError('A shoe detail left the lace panel')
    return top


def sneakers(body, side):
    out = shoe_outline()
    rings=[]
    for height,scale in ((.002,.98),(.005,1.),(.015,1.009),(.024,.997),(.028,.963)):
        x,z = (scale*out).T
        rise = .007*np.maximum((-z-.124)/.045,0)**1.55
        rings.append(np.c_[x,np.maximum(.0,height+rise),z])
    sole = shell(rings)
    part = 3 if side<0 else 6
    tint = np.where(sole[0][:,1]<.009, -37.,np.where(sole[0][:,1]<.020,0.,-7.))
    body.add(reflect(sole,side,.086),part,shade((165.,164.,156.),tint))
    upper=[]
    for scale,height,back in ((.961,.027,.0),(.954,.040,.005),(.902,.054,.015),(.763,.067,.035),
                              (.502,.078,.059),(.313,.088,.077)):
        x,z=(out*scale).T
        z+=back
        ankle = .026*np.exp(-((z-.026)/.065)**2)*(height-.025)/.063
        upper.append(np.c_[x,height+ankle,z])
    top = shell(upper)
    p,f = top
    x,y,z = p.T
    panel = (5.5*np.exp(-((np.abs(x)-.038)/.008)**2) + 12.*(z<-.113)*np.maximum((.065-y)/.041,0))
    body.add(reflect(top,side,.086),part,cotton(p,(39.,46.,52.))+panel[:,None])
    for k,z in enumerate(np.linspace(-.078,-.018,5)):
        half=.020-.0011*k
        t=np.linspace(-1.,1.,5)
        coords=np.c_[t*half,z+.006*t]
        height=surface_top(top,coords)+.0016
        lace = tube(np.c_[coords[:,0],height,coords[:,1]], np.tile([.00145,.00135],(5,1)),5,np.array([0.,1.,0.]))
        body.add(reflect(lace,side,.086),part,(161,163,160))


def bake(destination):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    body = Body()
    tee(body)
    denim(body)
    bare_arms(body)
    for side in (-1,1):
        sneakers(body,side)
    body.save(destination)


if __name__ == '__main__':
    options = sys.argv[sys.argv.index('--')+1:] if '--' in sys.argv else []
    asset = Path(options[0]) if options else Path(__file__).resolve().parents[1]/'app/src/main/assets/grisha-body.bin'
    bake(asset)
