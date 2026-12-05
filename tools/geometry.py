"""Bake small, interleaved GLES meshes. Coordinates are east/up/south in metres."""
import math
import struct
from collections import defaultdict
from contextlib import contextmanager
import numpy as np
import mapbox_earcut


class Mesh:
    def __init__(self, tiled=True, cell=80):
        self.parts = defaultdict(bytearray)
        self.tiled = tiled
        self.drape = None
        self.cell = cell
        self.breakables = []

    def breakable(self, kind, solids, x, z, span, height, angle=0.):
        if not solids:
            return None
        ranges = []
        self.breakables.append(([kind, solids, x, z, span, height, angle], ranges))
        return ranges

    @contextmanager
    def mark_breakable_mesh(self, ranges):
        if ranges is None:
            yield
            return
        before = {key: len(part) // 24 for key, part in self.parts.items()}
        yield
        for key, part in self.parts.items():
            end = len(part) // 24
            first = before.get(key, 0)
            if end > first:
                ranges.append((key, first, end))

    def breakable_metadata(self):
        # PackMeshes keeps triangle index order even when it splits a batch.
        offsets, index = {}, 0
        for key, part in self.parts.items():
            offsets[key] = index
            index += len(part) // 24
        return [[*item, sorted([[offsets[key] + first, offsets[key] + end]
                               for key, first, end in ranges])]
                for item, ranges in self.breakables]

    def tri(self, a, b, c, rgb, material=0, uv=None, *, light_scale=None):
        if self.drape is not None:
            a,b,c=((x,y+self.drape(x,z,material),z) for x,y,z in (a,b,c))
        normal = np.cross(np.subtract(b, a), np.subtract(c, a))
        normal = normal / max(float(np.linalg.norm(normal)), 1e-8)
        light = .80 + .20 * abs(normal[1]) + .12 * (normal[0] * -.5 + normal[2] * .85)
        if material in (1, 5, 6, 8, 9, 14, 29, 51):
            light = 1.
        color = tuple(max(0, min(255, round(v * light))) for v in rgb)
        if (material >= 39 and material not in (50,51,52)) or material in (4,11,12,15,21,22):
            # Textured characters reuse the colour triplet for compact surface normals.
            color=tuple(max(0,min(255,round((c*.5+.5)*255))) for c in normal)
        size=3*self.cell
        key = (math.floor((a[0]+b[0]+c[0])/size),math.floor((a[2]+b[2]+c[2])/size)) if self.tiled else (0, 0)
        target = self.parts[key]
        points = (a, b, c)
        colors = (color,) * 3
        if light_scale is not None:
            # On color materials, interpolate the baked illumination across the face.
            colors = [tuple(round(channel * scale) for channel in color)
                      for scale in (light_scale(*pt) for pt in points)]
        for pt, tex, lit in zip(points, uv or ((0,0),(1,0),(1,1)), colors):
            target.extend(struct.pack('<5f4B', *pt, *tex, *lit, material))

    def quad(self, a, b, c, d, color, mat=0, uv=None, *, light_scale=None):
        u = uv or ((0,1),(1,1),(1,0),(0,0))
        self.tri(a,b,c,color,mat,(u[0],u[1],u[2]),light_scale=light_scale)
        self.tri(a,c,d,color,mat,(u[0],u[2],u[3]),light_scale=light_scale)

    def slab(self, poly, height, color, mat=0,uv_project=None, *, light_scale=None):
        rings=[list(r.coords)[:-1] for r in [poly.exterior,*poly.interiors]]
        points=np.array([v for ring in rings for v in ring],dtype=np.float64)
        ends=np.cumsum([len(r) for r in rings],dtype=np.uint32)
        for ids in mapbox_earcut.triangulate_float64(points,ends).reshape(-1,3):
            vertices=[(float(points[i,0]),height,float(points[i,1])) for i in ids]
            self.tri(*vertices,color,mat,[uv_project(x,z) if uv_project else (x,z) for x,_,z in vertices],
                     light_scale=light_scale)

    def walls(self, poly, lo, hi, color, mat=0):
        for ring in [poly.exterior,*poly.interiors]:
            s=0
            for a,b in zip(ring.coords, list(ring.coords)[1:]):
                ln=math.dist(a,b)
                self.quad((a[0],lo,a[1]),(b[0],lo,b[1]),(b[0],hi,b[1]),(a[0],hi,a[1]),color,mat,((s,lo),(s+ln,lo),(s+ln,hi),(s,hi)))
                s+=ln

    def box(self,x,y,z,w,h,d,color,mat=0):
        p=[(x+dx*w/2,y,z+dz*d/2) for dx,dz in ((-1,-1),(1,-1),(1,1),(-1,1))]
        q=[(a,y+h,c) for a,_,c in p]
        self.quad(*q,color,mat)
        self.quad(*reversed(p),color,mat)
        for i in range(4):
            j=(i+1)%4
            self.quad(p[i],p[j],q[j],q[i],color,mat)

    def rings(self,levels,color,mat=0,n=12):
        # Each level is (center x, height, center z, x radius, z radius).
        for lower,upper in zip(levels,levels[1:]):
            def pt(level,i):
                x,y,z,rx,rz=level
                return (x+rx*math.cos(i*math.tau/n),y,z+rz*math.sin(i*math.tau/n))
            for i in range(n):
                self.quad(pt(lower,i),pt(lower,i+1),pt(upper,i+1),pt(upper,i),color,mat)

    def write(self,path):
        with open(path,'wb') as f:
            f.write(struct.pack('<I',len(self.parts)))
            for buf in self.parts.values():
                points=np.frombuffer(buf,dtype=np.dtype([('v','<f4',(5,)),('c','u1',(4,))]))['v']
                bounds=(*points[:,:3].min(axis=0),*points[:,:3].max(axis=0))
                f.write(struct.pack('<6fI',*bounds,len(buf)//24))
                f.write(buf)
