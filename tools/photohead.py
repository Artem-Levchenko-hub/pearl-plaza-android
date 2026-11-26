"""Photograph-fitted anatomical face, continuous skull, ocular globes and neck.

The Apache-2 MediaPipe face topology replaces the former horizontal skin rings.
Coordinates are portrait-sheet pixels: x right, y down, z away from the camera.
"""
from functools import lru_cache
from pathlib import Path
from collections import Counter, defaultdict
import json
import math
import numpy as np

STRIP_WIDTH, GUTTER = 1024, 12
Y_MIN, Y_MAX, CENTRE_Z = 192., 1169., 1070.
VERTEX = np.dtype([('p','<f4',(3,)),('uv','<f4',(2,)),('c','u1',(4,))])
SOURCE = Path(__file__).resolve().parent/'hero'


def texture_longitude(angle):
    return (np.asarray(angle)+.58*np.sin(angle))/math.tau+.5


def _smoothstep(t):
    t=np.clip(t,0.,1.)
    return t*t*(3-2*t)


def _canonical():
    vertices,faces=[],[]
    for line in (SOURCE/'anatomy/canonical_face_model.obj').read_text('utf8').splitlines():
        p=line.split()
        if p and p[0]=='v':vertices.append(list(map(float,p[1:4])))
        elif p and p[0]=='f':faces.append([int(x.split('/')[0])-1 for x in p[1:]])
    return np.asarray(vertices),np.asarray(faces,np.int32)


def _boundaries(faces):
    counts=Counter(tuple(sorted((int(a),int(b)))) for tri in faces for a,b in zip(tri,np.roll(tri,-1)))
    edges={}
    for tri in faces:
        for a,b in zip(tri,np.roll(tri,-1)):
            if counts[tuple(sorted((int(a),int(b))))]==1:edges[int(a)]=int(b)
    loops=[]
    while edges:
        first=next(iter(edges));loop=[];point=first
        while point in edges:
            loop.append(point);point=edges.pop(point)
        loops.append(loop)
    return loops


def _subdivide(points,faces,levels=2):
    """Loop subdivision smooths the anatomical edge flow in all directions."""
    for _ in range(levels):
        edges={};near=[set() for _ in points]
        for a,b,c in faces:
            for x,y,z in ((a,b,c),(b,c,a),(c,a,b)):
                edges.setdefault(tuple(sorted((int(x),int(y)))),[]).append(int(z))
                near[x].add(int(y));near[y].add(int(x))
        border=defaultdict(list)
        for (a,b),other in edges.items():
            if len(other)==1:border[a].append(b);border[b].append(a)
        new=np.empty((len(points)+len(edges),3))
        for i,nbr in enumerate(near):
            if i in border:new[i]=.75*points[i]+.125*points[border[i]].sum(0)
            elif nbr:
                n=len(nbr);beta=(5/8-(3/8+.25*math.cos(math.tau/n))**2)/n
                new[i]=(1-n*beta)*points[i]+beta*points[list(nbr)].sum(0)
            else:new[i]=points[i]
        indices={}
        for j,((a,b),other) in enumerate(edges.items(),len(points)):
            indices[(a,b)]=j
            new[j]=(.375*(points[a]+points[b])+.125*points[other].sum(0)
                    if len(other)==2 else .5*(points[a]+points[b]))
        refined=[]
        for a,b,c in faces:
            ab=indices[tuple(sorted((int(a),int(b))))]
            bc=indices[tuple(sorted((int(b),int(c))))]
            ca=indices[tuple(sorted((int(c),int(a))))]
            refined.extend(((a,ab,ca),(b,bc,ab),(c,ca,bc),(ab,bc,ca)))
        points,faces=new,np.asarray(refined,np.int32)
    return points,faces


def _skin():
    canonical,faces=_canonical()
    reg=json.loads((SOURCE/'face-landmarks.json').read_text('utf8'))
    p=np.asarray(reg['target'],float)[:468].copy();p[:,0]-=344.;p[:,2]+=780.
    boundary=_boundaries(faces)[0]
    # FaceMesh locates skin at the chin. The photographed beard extends below it.
    original=np.asarray(reg['original'],float)[:468]
    transform=np.asarray(reg['original_to_target'],float)
    down=14.*_smoothstep((original[:,1]-150.)/39.)
    p[:,1]+=down*transform[1,1]
    oy=[150,164,174,184,194,200,203]
    ol=[157,160,165,174,185,200,209];orr=[279,275,269,261,252,241,232]
    for i in boundary:
        if original[i,1]<150:continue
        yy=min(203.,original[i,1]+down[i])
        xx=np.interp(yy,oy,ol if original[i,0]<218.5 else orr)
        if i==152:xx=.5*(np.interp(yy,oy,ol)+np.interp(yy,oy,orr))
        p[i,:2]=transform@np.array([xx,yy,1.]);p[i,0]-=344.
    eyes=[{33,7,163,144,145,153,154,155,133,173,157,158,159,160,161,246},
          {263,249,390,373,374,380,381,382,362,398,384,385,386,387,388,466}]
    mouth={78,95,88,178,87,14,317,402,318,324,308,415,310,311,312,13,82,81,80,191}
    # The canonical disk has flat covers. Actual eye openings replace those faces.
    faces=np.asarray([tri for tri in faces if not any(set(tri)<=ring for ring in eyes+[mouth])],np.int32)
    vertices=list(p);triangles=list(map(tuple,faces))
    rim=p[boundary]
    phi=np.arctan2((625.-rim[:,1])/433.,rim[:,0]/280.)
    r=np.sqrt((rim[:,0]/280.)**2+((625.-rim[:,1])/433.)**2)
    start=np.arcsin(np.clip(r,.02,.98))
    ellipse=np.stack([280*np.cos(phi)*np.sin(start),625-433*np.sin(phi)*np.sin(start),
                      CENTRE_Z-305*np.cos(start)],axis=1)
    previous=boundary
    for t in np.linspace(0.,1.,25)[1:-1]:
        a=start+(math.pi-start)*t
        ring=np.stack([280*np.cos(phi)*np.sin(a),625-433*np.sin(phi)*np.sin(a),
                       CENTRE_Z-305*np.cos(a)],axis=1)+(rim-ellipse)*(1-t)**3
        current=list(range(len(vertices),len(vertices)+len(ring)));vertices.extend(ring)
        for j in range(len(ring)):
            k=(j+1)%len(ring);x,y=previous[j],previous[k];nx,ny=current[j],current[k]
            triangles.extend(((y,x,nx),(y,nx,ny)))
        previous=current
    pole=len(vertices);vertices.append(np.array([0.,625.,CENTRE_Z+305.]))
    for j in range(len(previous)):triangles.append((previous[(j+1)%len(previous)],previous[j],pole))
    # Recess the oral cavity behind the real inner lip rim.
    for loop in _boundaries(np.asarray(triangles)):
        if not set(loop)&mouth:continue
        outer=p[loop];inner=outer.copy();inner[:,2]+=24.
        centre=outer.mean(0);inner[:,:2]=centre[:2]+(inner[:,:2]-centre[:2])*.88
        ids=list(range(len(vertices),len(vertices)+len(inner)));vertices.extend(inner)
        for j in range(len(loop)):
            k=(j+1)%len(loop);triangles.extend(((loop[k],loop[j],ids[j]),(loop[k],ids[j],ids[k])))
        mid=len(vertices);vertices.append(inner.mean(0))
        for j in range(len(ids)):triangles.append((ids[(j+1)%len(ids)],ids[j],mid))
    points,faces=_subdivide(np.asarray(vertices),np.asarray(triangles,np.int32),2)
    return points,faces,p,eyes


def _globe(centre,radii,segments=48,rings=24):
    a=np.linspace(-math.pi,math.pi,segments,endpoint=False)[None,:]
    lat=np.linspace(-math.pi/2+.001,math.pi/2-.001,rings+1)[:,None]
    p=np.stack(np.broadcast_arrays(np.cos(lat)*np.sin(a),np.sin(lat),-np.cos(lat)*np.cos(a)),axis=-1)
    points=(p*np.asarray(radii)+np.asarray(centre)).reshape(-1,3);faces=[]
    for row in range(rings):
        for j in range(segments):
            x=row*segments+j;y=row*segments+(j+1)%segments;z=y+segments;w=x+segments
            faces.extend(((x,z,y),(x,w,z)))
    return points,np.asarray(faces,np.int32)


def _eye_cap(rim):
    """Fit the exposed globe to the measured lid margin, without a black gap."""
    centre=np.array([(rim[:,0].min()+rim[:,0].max())*.5,
                     (rim[:,1].min()+rim[:,1].max())*.5,rim[:,2].min()-3.5])
    points=[centre];faces=[];previous=None;n=len(rim)
    for fraction in np.linspace(.1,1.,10):
        row=centre+(rim-centre)*fraction
        row[:,2]=centre[2]+(rim[:,2]-centre[2])*fraction*fraction
        # A shallow corneal dome and pupil depression remain inside the lids.
        distance=np.hypot((row[:,0]-centre[0])/15.,(row[:,1]-centre[1])/15.)
        relief=-.65*np.exp(-((distance-.58)/.31)**2)+.28*np.exp(-(distance/.25)**2)
        row[:,2]+=relief*(1-fraction)**.5
        current=list(range(len(points),len(points)+n));points.extend(row)
        if previous is None:
            for j in range(n):faces.append((0,current[j],current[(j+1)%n]))
        else:
            for j in range(n):
                k=(j+1)%n;faces.extend(((previous[j],current[j],current[k]),
                                       (previous[j],current[k],previous[k])))
        previous=current
    points,faces=np.asarray(points),np.asarray(faces,np.int32)
    normals=np.cross(points[faces[:,1]]-points[faces[:,0]],points[faces[:,2]]-points[faces[:,0]])
    if normals[:,2].mean()>0:faces=faces[:,::-1]
    return points,faces


def _ears():
    points=[];faces=[]
    for side in (-1.,1.):
        r=np.linspace(.001,1.14,19)[:,None];a=np.linspace(-math.pi,math.pi,64,endpoint=False)[None,:]
        ey=r*np.sin(a);ez=r*np.cos(a)
        bowl=np.exp(-((ez+.09)/.47)**2-((ey+.03)/.55)**2)
        pinna=18*np.exp(-(r/.89)**4)+24*np.exp(-((r-.82)/.16)**2)-13*bowl
        pinna+=11*np.exp(-((ez-.17-.20*ey)/.17)**2-((ey+.14)/.54)**2)
        pinna+=12*np.exp(-((ez+.60)/.23)**2-((ey-.03)/.22)**2)
        pinna+=9*np.exp(-(ez/.62)**2-((ey-.76)/.24)**2)
        p=np.stack(np.broadcast_arrays(side*(255+pinna),678+101*ey,
                                       1097-15*ey+62*(1-.13*np.clip(ey,-1,1))*ez),axis=-1).reshape(-1,3)
        f=[]
        for row in range(len(r)-1):
            for j in range(64):
                x=row*64+j;y=row*64+(j+1)%64;z=y+64;w=x+64
                f.extend(((x,y,z),(x,z,w)))
        f=np.asarray(f,np.int32)
        n=np.cross(p[f[:,1]]-p[f[:,0]],p[f[:,2]]-p[f[:,0]])
        if n[:,0].mean()*side<0:f=f[:,::-1]
        faces.extend(f+len(points));points.extend(p)
    return np.asarray(points),np.asarray(faces,np.int32)


def _neck():
    heights=np.linspace(950.,Y_MAX,33);a=np.linspace(-math.pi,math.pi,96,endpoint=False)[None,:]
    y=heights[:,None];width=np.interp(y,[950,1008,1050,1100,Y_MAX],[150,185,214,208,196])
    front=np.interp(y,[950,1008,1050,1100,Y_MAX],[1000,930,900,916,914])
    back=np.interp(y,[950,1008,1050,1100,Y_MAX],[1240,1283,1281,1279,1277])
    p=np.stack(np.broadcast_arrays(width*np.sin(a),y,(front+back)*.5-(back-front)*.5*np.cos(a)),axis=-1).reshape(-1,3)
    faces=[]
    for row in range(len(heights)-1):
        for j in range(96):
            x=row*96+j;yy=row*96+(j+1)%96;z=yy+96;w=x+96
            faces.extend(((x,z,yy),(x,w,z)))
    # The open upper rim is buried inside the skull, avoiding a horizontal shelf.
    for row,reverse in ((len(heights)-1,True),):
        mid=len(p);p=np.vstack((p,p[row*96:(row+1)*96].mean(0)))
        for j in range(96):
            tri=(row*96+j,row*96+(j+1)%96,mid);faces.append(tri[::-1] if reverse else tri)
    return p,np.asarray(faces,np.int32)


@lru_cache(maxsize=1)
def _head_geometry():
    skin,faces,landmarks,eyes=_skin();parts=[(skin,faces)]
    for loop in _boundaries(faces):parts.append(_eye_cap(skin[loop]))
    for eye in eyes:
        rim=landmarks[sorted(eye)]
        cx=(rim[:,0].min()+rim[:,0].max())*.5;cy=(rim[:,1].min()+rim[:,1].max())*.5
        r=(rim[:,0].max()-rim[:,0].min())*.54
        parts.append(_globe([cx,cy,float(rim[:,2].mean()+r-5.)],[r,r*.93,r]))
    parts.extend((_ears(),_neck()))
    points=[];triangles=[]
    for p,f in parts:triangles.extend(f+len(points));points.extend(p)
    points,triangles=np.asarray(points),np.asarray(triangles,np.int32)
    assert np.isfinite(points).all()
    return points,triangles


def _angle(p):return np.arctan2(p[...,0],CENTRE_Z-p[...,2])


@lru_cache(maxsize=1)
def _surface_lookup():
    """Rasterise the actual head, choosing the outermost point at each longitude."""
    points,faces=_head_geometry();rows,columns=1025,2048
    xz=np.full((rows,columns,2),np.nan,np.float32);radius=np.full((rows,columns),-1.,np.float32)
    uv=np.column_stack([(_angle(points)+math.pi)/math.tau*columns,(points[:,1]-Y_MIN)/(Y_MAX-Y_MIN)*(rows-1)])
    radial=np.hypot(points[:,0],CENTRE_Z-points[:,2])
    for face in faces:
        q=uv[face].copy()
        if np.ptp(q[:,0])>columns*.5:q[q[:,0]<columns*.5,0]+=columns
        x0,x1=math.floor(q[:,0].min()),math.ceil(q[:,0].max())
        y0,y1=max(0,math.floor(q[:,1].min())),min(rows-1,math.ceil(q[:,1].max()))
        if y0>y1:continue
        det=(q[1,1]-q[2,1])*(q[0,0]-q[2,0])+(q[2,0]-q[1,0])*(q[0,1]-q[2,1])
        if abs(det)<1e-9:continue
        yy,xx=np.mgrid[y0:y1+1,x0:x1+1]
        aa=((q[1,1]-q[2,1])*(xx-q[2,0])+(q[2,0]-q[1,0])*(yy-q[2,1]))/det
        bb=((q[2,1]-q[0,1])*(xx-q[2,0])+(q[0,0]-q[2,0])*(yy-q[2,1]))/det
        cc=1-aa-bb;rr=aa*radial[face[0]]+bb*radial[face[1]]+cc*radial[face[2]];cols=xx%columns
        use=(aa>=-1e-6)&(bb>=-1e-6)&(cc>=-1e-6)&(rr>radius[yy,cols])
        if not use.any():continue
        px=aa*points[face[0],0]+bb*points[face[1],0]+cc*points[face[2],0]
        pz=aa*points[face[0],2]+bb*points[face[1],2]+cc*points[face[2],2]
        radius[yy[use],cols[use]]=rr[use]
        xz[yy[use],cols[use],0]=px[use];xz[yy[use],cols[use],1]=pz[use]
    for row in range(rows):
        good=np.flatnonzero(np.isfinite(xz[row,:,0]))
        if len(good):
            for channel in range(2):xz[row,:,channel]=np.interp(np.arange(columns),good,xz[row,good,channel],period=columns)
        elif row:xz[row]=xz[row-1]
    good=np.flatnonzero(np.isfinite(xz[:,0,0]));assert len(good)
    xz[:good[0]]=xz[good[0]];assert np.isfinite(xz).all()
    return xz


def surface(y,angle):
    lookup=_surface_lookup();rows,columns=lookup.shape[:2]
    yy,aa=np.broadcast_arrays(np.asarray(y,float),np.asarray(angle,float))
    fy=np.clip((yy-Y_MIN)/(Y_MAX-Y_MIN)*(rows-1),0,rows-1.000001);fx=((aa+math.pi)/math.tau*columns)%columns
    y0=np.floor(fy).astype(int);x0=np.floor(fx).astype(int);dy=(fy-y0)[...,None];dx=(fx-x0)[...,None]
    p=(1-dy)*((1-dx)*lookup[y0,x0]+dx*lookup[y0,(x0+1)%columns])+dy*((1-dx)*lookup[y0+1,x0]+dx*lookup[y0+1,(x0+1)%columns])
    return p[...,0],p[...,1]


def append_head(mesh,scale):
    points,faces=_head_geometry()
    world=np.stack([(-points[:,0]/5.05+1)*scale,(1243-(points[:,1]-143)/4.65)*scale,(points[:,2]-1040)/4.45*scale],axis=1)
    normals=np.zeros_like(world);n=np.cross(world[faces[:,1]]-world[faces[:,0]],world[faces[:,2]]-world[faces[:,0]])
    for j in range(3):np.add.at(normals,faces[:,j],n)
    normals/=np.maximum(1e-12,np.linalg.norm(normals,axis=1,keepdims=True))
    angles=_angle(points);vs=(points[:,1]-Y_MIN)/(Y_MAX-Y_MIN)
    def emit(poly):
        out=np.empty(3,dtype=VERTEX)
        out['p']=np.asarray([p[0] for p in poly]);nn=np.asarray([p[1] for p in poly])
        nn/=np.maximum(1e-12,np.linalg.norm(nn,axis=1,keepdims=True))
        out['c'][:,:3]=np.rint((nn+1)*127.5).clip(0,255).astype('u1');out['c'][:,3]=40
        out['uv'][:,0]=.5+(GUTTER+.5+texture_longitude(np.asarray([p[2] for p in poly]))*(STRIP_WIDTH-2*GUTTER-1))/(2*STRIP_WIDTH)
        out['uv'][:,1]=np.clip([p[3] for p in poly],0,1)
        mesh.parts[(0,0)].extend(out.tobytes())
    for face in faces:
        aa=angles[face];poly=[(world[i],normals[i],angles[i],vs[i]) for i in face]
        if np.ptp(aa)<=math.pi:emit(poly);continue
        # Clip the rear seam so each GPU triangle stays within its own atlas edge.
        for positive in (False,True):
            clipped=[]
            for j in range(3):
                k=(j+1)%3;inside=(aa[j]>=0)==positive;following=(aa[k]>=0)==positive
                if inside:clipped.append(poly[j])
                if inside!=following:
                    t=points[face[j],0]/(points[face[j],0]-points[face[k],0]);a,b=poly[j],poly[k]
                    clipped.append((a[0]+t*(b[0]-a[0]),a[1]+t*(b[1]-a[1]),math.pi if positive else -math.pi,a[3]+t*(b[3]-a[3])))
            for j in range(1,len(clipped)-1):emit([clipped[0],clipped[j],clipped[j+1]])
