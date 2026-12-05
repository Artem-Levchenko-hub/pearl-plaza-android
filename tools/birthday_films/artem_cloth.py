"""The closed jacket silhouette and its contact points in the game rig."""
import numpy as np


VERTEX = np.dtype([('xyz','<f4',3),('normal','i1',3),('part','u1'),('paint','u1',4)])

HEIGHTS = np.array((1.031,1.094,1.158,1.216,1.271,1.315,1.349,1.380,1.405,1.435),dtype=np.float32)
# Match the neutral torso profile and contour samples in NpcRenderer.MeshData.
TORSO = np.array((
    (.904,.004,.151,.091),(.923,.003,.157,.093),(.951,.005,.159,.093),
    (1.003,.007,.151,.086),(1.063,.006,.151,.093),(1.128,.002,.160,.102),
    (1.180,.001,.167,.104),(1.248,.001,.181,.105),(1.311,.005,.189,.101),
    (1.365,.006,.193,.094),(1.404,.004,.175,.087),(1.432,.004,.132,.073),
    (1.450,.004,.077,.061)),dtype=np.float32)
REST_Y = (0.,-.009,-.011,.002,.014,.021,.021,.017,.008,0.)
REST_Z = (0.,.044,.114,.182,.222,.205,.169,.117,.054,0.)


def smooth(a,lo,hi):
    u = np.clip((a-lo)/(hi-lo),0.,1.)
    return u*u*(3.-2.*u)


def contour(y, values):
    values = np.asarray(values,dtype=np.float32)
    secants = np.diff(values)/np.diff(HEIGHTS)
    slopes = np.zeros_like(values)
    joins = (secants[:-1]*secants[1:])>0.
    slopes[1:-1][joins] = 2.*secants[:-1][joins]*secants[1:][joins]/(secants[:-1][joins]+secants[1:][joins])
    i = np.clip(np.searchsorted(HEIGHTS,y)-1,0,len(HEIGHTS)-2)
    distance = HEIGHTS[i+1]-HEIGHTS[i]
    u = np.clip((y-HEIGHTS[i])/distance,0.,1.)
    h = u*u*(3.-2.*u)
    return (1.-h)*values[i]+h*values[i+1]+distance*u*(1.-u)*((1.-u)*slopes[i]-u*slopes[i+1])


def deform(points):
    x,y,z = np.asarray(points,dtype=np.float32).T
    front = smooth(-z,.007,.070)
    cloth = front*smooth(y,1.031,1.150)*(1.-smooth(y,1.379,1.435))
    side = 2.*smooth(x,-.083,.083)-1.
    right = np.exp(-((x-.073)/.136)**2)
    left = .93*np.exp(-((x+.073*.947)/.128)**2)
    apart = np.sqrt((right-left)**2+.0144)
    bust = .92*front*(.79*(left+right)+.21*apart)
    section = y + .008*side
    rib = 1.-.83*smooth(abs(x),.150,.187)
    fold = .0041*cloth*np.sin(118.*(y+.28*abs(x))) * smooth(abs(x),.050,.16)
    lift = bust*contour(section,REST_Y)*rib
    depth = bust*contour(section,REST_Z)*rib
    return np.column_stack((x, y+lift, z-depth+fold))


def front_point(x, y, gap):
    center, width, depth = (float(np.interp(y,TORSO[:,0],values)) for values in TORSO[:,1:].T)
    base_z = center-depth*np.sqrt(max(0.,1.-(x/width)**2))
    dx,dy,dz = deform(((x,y,base_z),))[0]
    return float(dx),float(dy),float(dz)-gap


def _split(vertices, triangles):
    a,b,c = triangles.T
    requested = np.vstack((np.column_stack((a,b)),np.column_stack((b,c)),np.column_stack((c,a))))
    edges, mapped = np.unique(np.sort(requested,axis=1),axis=0,return_inverse=True)
    left,right = vertices[edges[:,0]],vertices[edges[:,1]]
    midpoint = left.copy()
    midpoint['xyz'] = (left['xyz']+right['xyz'])*.5
    midpoint['normal'] = np.rint((left['normal'].astype(np.float32)+right['normal'])*.5)
    midpoint['paint'][:,:3] = (left['paint'][:,:3].astype(np.uint16)+right['paint'][:,:3]+1)//2
    ab,bc,ca = (mapped+len(vertices)).reshape(3,-1)
    faces = np.vstack([np.column_stack(row) for row in ((a,ab,ca),(ab,b,bc),(ca,bc,c),(ab,bc,ca))])
    return np.concatenate((vertices,midpoint)),faces


def ensure_fitted_jacket(vertex_bytes, index_bytes, artem_range):
    """Update neutral legacy mesh exports to the same permanent jacket shape."""
    count,offset = artem_range
    vertices = np.frombuffer(vertex_bytes,VERTEX)
    indices = np.frombuffer(index_bytes,'<u2',count=count,offset=offset).reshape(-1,3)
    cloth = (vertices['part']==0) & np.isin(vertices['paint'][:,3],(0,4))
    use = np.all(cloth[indices],axis=1)
    if not np.any(use):
        raise ValueError('Artem export has no torso mesh')
    chosen,mapping = np.unique(indices[use],return_inverse=True)
    coat,faces = vertices[chosen],mapping.reshape(-1,3)
    if np.min(coat['xyz'][:,2]) < -.26:
        return vertex_bytes,index_bytes,artem_range
    if len(coat)+len(vertices)>65536:
        raise ValueError('Artem jacket exceeds the game’s index range')
    for _ in range(2):
        refined,triangles = _split(coat,faces)
        if len(refined)+len(vertices)>65536:
            break
        coat,faces = refined,triangles
    points = coat['xyz'].copy()
    normals = coat['normal'].astype(np.float32)
    normals /= np.maximum(1e-4,np.linalg.norm(normals,axis=1,keepdims=True))
    reference = np.zeros_like(normals)
    reference[:,1] = 1.
    reference[abs(normals[:,1])>.82] = (1.,0.,0.)
    tangent = np.cross(reference,normals)
    tangent *= .0008/np.maximum(.0001,np.linalg.norm(tangent,axis=1,keepdims=True))
    across = np.cross(normals,tangent)
    normal = np.cross(deform(points+tangent)-deform(points-tangent),
                      deform(points+across)-deform(points-across))
    normal /= np.maximum(1e-9,np.linalg.norm(normal,axis=1,keepdims=True))
    coat['xyz'] = deform(points)
    coat['normal'] = np.rint(normal*127.).astype(np.int8)
    order = np.concatenate((indices[~use].ravel(), (faces+len(vertices)).ravel())).astype('<u2')
    return vertex_bytes+coat.tobytes(),index_bytes+order.tobytes(),(order.size,len(index_bytes))
