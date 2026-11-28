"""Bake the original miniature NPC and a fitted chest pocket into one PMI1 draw."""
from argparse import ArgumentParser
from pathlib import Path
import struct

import numpy as np


VERTEX = np.dtype([('xyz', '<f4', 3), ('uv', '<f4', 2), ('rgba', 'u1', 4)])
NPC = np.dtype([('xyz', '<f4', 3), ('normal', 'i1', 3), ('part', 'u1'), ('rgb', 'u1', 3), ('material', 'u1')])
PALETTE = np.array([(170, 87, 61), (51, 63, 71), (214, 167, 143), (87, 66, 57), (255, 255, 255)])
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


def miniature(torso, cast):
    src = np.fromfile(cast/'vertices.bin', NPC)
    count, offset = map(int,(cast/'ranges.txt').read_text().splitlines()[0].split())
    face = np.fromfile(cast/'indices.bin','<u2',count=count,offset=offset).reshape(-1,3)
    upper = (src['part'][face] == 0) | (src['part'][face] >= 7)
    kept = face[upper.all(axis=1)]
    used, reverse = np.unique(kept,return_inverse=True)
    src = src[used]
    faces = reverse.reshape(-1,3)
    depth = front_depth(torso,np.array([[X, LIP]]))[0]
    anchor = np.array([X, LIP - .152, depth - .022])
    # Turn the tiny figure slightly outwards, with the angle of the jacket.
    angle = -.46
    scale = SCALE*np.array([.92,.96,.92])
    p = anchor + rotate_y(src['xyz']*scale, angle)
    n = rotate_y(src['normal'].astype(float)/scale,angle)
    n /= np.maximum(1e-12,np.linalg.norm(n,axis=1,keepdims=True))
    colors = np.rint(src['rgb']*PALETTE[src['material']]/255.)
    yield mesh(p,faces,colors,n)

    # The film uses a brown knit cap to identify the miniature at this scale.
    hat_rows = ((1.671,.095,.096),(1.682,.105,.108),(1.701,.104,.109),(1.744,.089,.092),
                (1.774,.066,.071),(1.800,.028,.036),(1.806,.010,.014))
    steps = 14
    t = np.arange(steps)*(2*np.pi/steps)
    shape = np.vstack([np.c_[a*np.cos(t), np.full(steps,y), .014+b*np.sin(t)] for y,a,b in hat_rows])
    shape = np.vstack((shape,(0.,hat_rows[0][0],.014),(0.,hat_rows[-1][0],.014)))
    p = anchor + rotate_y(shape*scale,angle)
    f = [join(i*steps,(i+1)*steps,steps,True) for i in range(len(hat_rows)-1)]
    i = np.arange(steps); j = np.roll(i,-1); last = (len(hat_rows)-1)*steps
    f.extend((np.c_[np.full(steps,len(p)-2),i,j],np.c_[np.full(steps,len(p)-1),last+j,last+i]))
    f = outward(p,np.vstack(f))
    cap = np.array([77,57,54]) + np.r_[np.tile(3*np.cos(7*t),len(hat_rows)),[0,0]][:,None]
    yield mesh(p,f,np.rint(cap))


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
