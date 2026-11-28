"""Bake the original miniature NPC and a fitted chest pocket into one PMI1 draw."""
from argparse import ArgumentParser
from pathlib import Path
import struct

import numpy as np


VERTEX = np.dtype([('xyz', '<f4', 3), ('uv', '<f4', 2), ('rgba', 'u1', 4)])
NPC = np.dtype([('xyz', '<f4', 3), ('normal', 'i1', 3), ('part', 'u1'), ('rgb', 'u1', 3), ('material', 'u1')])
PALETTE = np.array([(211, 199, 214), (52, 50, 56), (202, 157, 133), (66, 44, 36), (255, 255, 255)])
POCKET = 53
X = -.130
LIP = 1.252
SCALE = .174


def chest(path):
    selected = []
    with path.open('rb') as stream:
        count, = struct.unpack('<I', stream.read(4))
        for _ in range(count):
            *_, count = struct.unpack('<6fI', stream.read(28))
            group = np.frombuffer(stream.read(count*24), VERTEX).reshape(-1, 3)
            torso = (group['rgba'][:, :, 3] == 40).all(axis=1) & (group['uv'][:, :, 0] < .5).all(axis=1)
            selected.extend(group['xyz'][torso])
    return np.asarray(selected)


def front_depth(torso, xy):
    a, b, c = torso.transpose(1, 0, 2)
    b, c = b-a, c-a
    cross = lambda p, q: p[..., 0]*q[..., 1]-p[..., 1]*q[..., 0]
    determinant = cross(b[:, :2], c[:, :2])
    keep = abs(determinant) > 1e-12
    a, b, c, determinant = a[keep], b[keep], c[keep], determinant[keep]
    delta = xy[:, None] - a[:, :2]
    u = cross(delta, c[:, :2]) / determinant
    v = cross(b[:, :2], delta) / determinant
    z = a[:, 2]+u*b[:, 2]+v*c[:, 2]
    depth = np.where((u >= -1e-6) & (v >= -1e-6) & (u+v <= 1+1e-6), z, np.inf).min(axis=1)
    if not np.isfinite(depth).all():
        raise ValueError('The pocket seam lies outside the hero chest')
    return depth


def join(first, second, span, closed=False):
    i = np.arange(span if closed else span-1)
    j = (i+1) % span
    return np.vstack((np.c_[first+i, second+i, second+j], np.c_[first+i, second+j, first+j]))


def outward(points, faces):
    a,b,c = points[faces].transpose(1,0,2)
    volume = np.einsum('ij,ij->', a-points.mean(axis=0), np.cross(b-a,c-a))
    return faces if volume > 0 else faces[:,::-1]


def normals(points, faces):
    a,b,c = points[faces].transpose(1,0,2)
    normal = np.cross(b-a,c-a)
    result = np.zeros_like(points)
    for axis in faces.T:
        np.add.at(result, axis, normal)
    return result / np.maximum(1e-12,np.linalg.norm(result,axis=1,keepdims=True))


def mesh(points, faces, rgb, normal=None):
    v = np.empty(len(points), dtype=VERTEX)
    color = np.broadcast_to(np.asarray(rgb,dtype=np.uint32), (len(points),3))
    v['xyz'] = points
    v['uv'][:,0] = color[:,0]*256 + color[:,1]
    v['uv'][:,1] = color[:,2] / 255.
    v['rgba'][:, :3] = np.rint((normals(points, faces) if normal is None else normal)*127.5+127.5).clip(0,255)
    v['rgba'][:, 3] = POCKET
    return v,faces


def pouch(torso):
    # The stage pouch follows a flatter cinematic chest. Drape the hem over
    # the actual hero jacket so the edges are sewn into it in all poses.
    u = np.linspace(-1.,1.,13)
    y = LIP + np.array([-.085, -.078, -.065, -.044, -.022, 0.])
    w = np.array([.030,.045,.051,.052,.052,.052])
    x,py = np.broadcast_arrays(X+w[:,None]*u,y[:,None])
    fit = front_depth(torso,np.c_[x.ravel(),py.ravel()]).reshape(x.shape)
    rear = fit + .004
    bulge = (.046-.023*((LIP-y)/(LIP-y[0]))**2)[:,None]*np.maximum(0.,1.-u*u)**.62
    front = fit - .006 - bulge
    base = np.c_[x.ravel(),py.ravel(),front.ravel()]
    back = np.c_[x.ravel(),py.ravel(),rear.ravel()]
    count = x.size
    span = x.shape[1]
    front_faces = [join(i*span,(i+1)*span,span) for i in range(len(y)-1)]
    wall = list(front_faces)
    wall.extend(f[:,::-1]+count for f in front_faces)
    outline = np.r_[np.arange(span),np.arange(2*span-1,count,span),np.arange(count-2,count-span-1,-1),np.arange(count-2*span,0,-span)]
    for a,b in zip(outline,np.roll(outline,-1)):
        wall.extend((np.array([[b,a,a+count],[b,a+count,b+count]]),))
    wall = np.vstack(wall)
    p = np.vstack((base,back))
    wall = outward(p,wall)
    tones = np.tile(4.*(1.-abs(u))-(abs(u)>.87)*2.,len(y))
    rgb = np.vstack((np.rint(np.array([51,59,54])+tones[:,None]),np.tile([39,45,42],(count,1))))
    yield mesh(p,wall,rgb)

    # Rounded rolled edge with a slightly lighter facing stitches under the lip.
    xyz = base[-span:]
    theta = np.arange(8)*(2*np.pi/8)
    ridge = xyz[:,None] + np.c_[np.zeros(8),.0030*np.cos(theta),.0037*np.sin(theta)][None]
    p = np.vstack((ridge.reshape(-1,3),xyz[[0,-1]]))
    f = [join(i*8,(i+1)*8,8,True) for i in range(span-1)]
    i = np.arange(8); j = np.roll(i,-1)
    f.extend((np.c_[np.full(8,len(p)-2),i,j],np.c_[np.full(8,len(p)-1),(span-1)*8+j,(span-1)*8+i]))
    f = outward(p,np.vstack(f))
    yield mesh(p,f,(70,77,69))


def rotate_y(points, angle):
    x,y,z=points.T
    c,s=np.cos(angle),np.sin(angle)
    return np.c_[c*x-s*z,y,s*x+c*z]


def closed_profile(rings):
    count, span, _ = rings.shape
    points = np.vstack((rings.reshape(-1,3), rings[0].mean(axis=0), rings[-1].mean(axis=0)))
    faces = [join(i*span,(i+1)*span,span,True) for i in range(count-1)]
    i = np.arange(span)
    j = np.roll(i,-1)
    last = (count-1)*span
    faces.extend((np.c_[np.full(span,len(points)-2),i,j],
                  np.c_[np.full(span,len(points)-1),last+j,last+i]))
    return points,outward(points,np.vstack(faces))


def fitted_ribbon(surface, curve, half_width, offset):
    center = np.asarray(curve)
    direction = np.gradient(center,axis=0)
    side = np.c_[-direction[:,1],direction[:,0]]/np.linalg.norm(direction,axis=1,keepdims=True)
    width = np.broadcast_to(np.asarray(half_width),len(center))[:,None]
    xy = np.stack((center-side*width,center+side*width),axis=1).reshape(-1,2)
    points = np.c_[xy,front_depth(surface,xy)-offset]
    faces = np.vstack([join(i*2,(i+1)*2,2) for i in range(len(center)-1)])[:,::-1]
    return points,faces


def miniature(torso, cast):
    src = np.fromfile(cast/'vertices.bin', NPC)
    count, offset = map(int,(cast/'ranges.txt').read_text().splitlines()[0].split())
    face = np.fromfile(cast/'indices.bin','<u2',count=count,offset=offset).reshape(-1,3)
    part, material = src['part'][face[:,0]],src['material'][face[:,0]]
    old_zipper = (part == 0) & (material == 4)
    old_hair = (part == 11) & (material == 3)
    old_mouth = (part == 11) & (material == 4) & (src['xyz'][face,1].max(axis=1) < 1.56)
    kept = face[((part == 0) | (part >= 7)) & ~(old_zipper | old_hair | old_mouth)]
    face_surface = src['xyz'][face[(part == 11) & (material == 2)]]
    cloth_surface = src['xyz'][face[(part == 0) & (material == 0)]]
    used, reverse = np.unique(kept,return_inverse=True)
    src = src[used]
    faces = reverse.reshape(-1,3)
    depth = front_depth(torso,np.array([[X, LIP]]))[0]
    anchor = np.array([X, LIP - .152, depth - .022])
    # Turn the tiny figure slightly outwards, with the angle of the jacket.
    yaw = -.46
    scale = SCALE*np.array([.92,.96,.92])
    def attach(points, triangles, colors, normal=None):
        p = anchor + rotate_y(points*scale,yaw)
        if normal is not None:
            normal = rotate_y(normal.astype(float)/scale,yaw)
            normal /= np.maximum(1e-12,np.linalg.norm(normal,axis=1,keepdims=True))
        return mesh(p,triangles,colors,normal)

    colors = np.rint(src['rgb']*PALETTE[src['material']]/255.)
    sleeve = np.isin(src['part'],(7,8)) & (src['material'] == 0) & (src['xyz'][:,0] < -.222)
    colors[sleeve] *= .57
    yield attach(src['xyz'],faces,colors,src['normal'])

    angle = np.arange(24)*(2*np.pi/24)
    u,v = np.cos(angle),np.sin(angle)
    # Folded hood behind the collar, with a soft asymmetric hairline above it.
    hood = ((1.377,.047,.055,.039),(1.429,.058,.112,.070),(1.506,.075,.106,.064),
            (1.551,.086,.077,.052),(1.581,.083,.033,.028))
    rings = np.array([np.c_[rx*u,np.full_like(u,y),z+rz*v] for y,z,rx,rz in hood])
    yield attach(*closed_profile(rings), (175,164,181))

    forehead = np.maximum(0.,-v)
    hair = ((1.638,.097,.098,0.,.040),(1.686,.096,.108,.004,.021),
            (1.734,.078,.087,.011,.016),(1.769,.058,.059,.018,.018),
            (1.794,.026,.030,.021,.009))
    rings = np.array([np.c_[x+rx*u,y+front*forehead+.004*np.sin(3*angle+y*9),.011+rz*v]
                      for y,rx,rz,x,front in hair])
    variation = [(i*2.+3*np.cos(8*angle-i*.45)+2*np.sin(3*angle)) for i in range(len(hair))]
    shade = np.r_[np.concatenate(variation),0.,8.]
    yield attach(*closed_profile(rings),np.rint(PALETTE[3]+shade[:,None]))

    for side in (-1,1):
        collar = [(side*x,y) for x,y in ((.100,1.424),(.074,1.397),(.053,1.380),(.016,1.365))]
        cord = [(side*x,y) for x,y in ((.034,1.376),(.038,1.333),(.033,1.292),(.039,1.245))]
        yield attach(*fitted_ribbon(cloth_surface,collar,.004,.0035), (163,151,171))
        yield attach(*fitted_ribbon(cloth_surface,cord,[.0022,.0020,.0020,.0027],.005), (234,224,235))
        brow = ((side*.019,1.643),(side*.032,1.637),(side*.050,1.629),(side*.059,1.625))
        yield attach(*fitted_ribbon(face_surface,brow,[.003,.0037,.0031,.0015],.003), (80,52,41))
    mouth = ((-.027,1.541),(-.013,1.547),(0.,1.549),(.014,1.546),(.027,1.540))
    yield attach(*fitted_ribbon(face_surface,mouth,[.0017,.0024,.0024,.0021,.0014],.0025), (115,69,64))


def bake(hero, cast, output):
    torso = chest(hero)
    blocks = [*pouch(torso),*miniature(torso,cast)]
    vertices = np.concatenate([v for v,_ in blocks])
    offset, triangles = 0, []
    for v,f in blocks:
        triangles.append(f+offset)
        offset += len(v)
    indices = np.vstack(triangles).astype('<u2')
    xyz = vertices['xyz']
    bounds = [*xyz.min(axis=0),*xyz.max(axis=0)]
    if not len(vertices)<65536 or indices.max()>=len(vertices):
        raise ValueError('Pocket mesh index range')
    output.parent.mkdir(parents=True,exist_ok=True)
    output.write_bytes(struct.pack('<4sI6fII',b'PMI1',1,*bounds,len(vertices),indices.size)
                       + vertices.tobytes()+indices.tobytes())
    print(f'{output}: {len(vertices)} vertices, {len(indices)} triangles, bounds {bounds}')


if __name__=='__main__':
    cli=ArgumentParser(description=__doc__)
    cli.add_argument('--hero',type=Path,required=True,help='Original hero.bin')
    cli.add_argument('--cast',type=Path,required=True,help='ExportCast directory')
    cli.add_argument('--output',type=Path,required=True)
    args=cli.parse_args()
    bake(args.hero,args.cast,args.output)
