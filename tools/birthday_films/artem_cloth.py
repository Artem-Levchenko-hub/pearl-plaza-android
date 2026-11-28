"""Deform the game jacket itself for the two clinic shots."""
import numpy as np


VERTEX = np.dtype([('xyz','<f4',3),('normal','i1',3),('part','u1'),('paint','u1',4)])

HEIGHTS = np.array((1.031,1.094,1.158,1.216,1.271,1.315,1.349,1.380,1.405,1.435),dtype=np.float32)
# Sagittal sections through the two bust shapes. From the lower seam to the
# collar, the y and z variations make a rounded shoulder to each bulge.
PRONE_Y = (0.,.008,.017,.026,.036,.042,.039,.028,.014,0.)
PRONE_Z = (0.,.061,.159,.231,.251,.235,.188,.129,.065,0.)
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


def deform(points, slide, grip, reclining):
    """Gravity spreads the two sides when reclining and the hand moves each at a different rate."""
    x,y,z = np.asarray(points,dtype=np.float32).T
    front = smooth(-z,.007,.070)
    cloth = front*smooth(y,1.031,1.150)*(1.-smooth(y,1.379,1.435))
    side = 2.*smooth(x,-.083,.083)-1.
    chest_x = .073+.018*reclining
    right = np.exp(-((x-chest_x)/.136)**2)
    left = .93*np.exp(-((x+chest_x*.947)/.128)**2)
    apart = np.sqrt((right-left)**2+.0144)
    bust = .92*front*(.79*(left+right)+.21*apart)
    lag = np.clip(slide + .127*grip*side,0.,1.)
    loose = (1.-lag)*reclining
    section = y + .008*side
    lift = loose*contour(section,PRONE_Y)+(1.-loose)*contour(section,REST_Y)
    lift += .012*grip*cloth*(1.+.22*side)
    tension = loose*contour(section,PRONE_Z)+(1.-loose)*contour(section,REST_Z)
    tension += .037*grip*cloth*(.55+.45*side)
    fold = .0041*cloth*np.sin(118.*(y+.28*abs(x))) * smooth(abs(x),.050,.16)
    gravity = .053*side*bust*cloth*reclining*(1.-.54*slide)
    rib_join = 1.-.83*smooth(abs(x),.150,.187)
    return np.column_stack((x+gravity, y+bust*lift*rib_join, z-bust*tension*rib_join+fold))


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


class Jacket:
    def __init__(self, vertex_bytes, index_bytes, artem_range):
        """Refine the sewn torso and its painted seam strips, preserving the rig and atlas."""
        count,offset = artem_range
        vertices = np.frombuffer(vertex_bytes,VERTEX)
        indices = np.frombuffer(index_bytes,'<u2',count=count,offset=offset).reshape(-1,3)
        cloth = (vertices['part']==0) & np.isin(vertices['paint'][:,3],(0,4))
        use = np.all(cloth[indices],axis=1)
        if not np.any(use):
            raise ValueError('Artem export has no torso mesh')
        chosen,mapping = np.unique(indices[use],return_inverse=True)
        coat,faces = vertices[chosen],mapping.reshape(-1,3)
        for _ in range(2):
            coat,faces = _split(coat,faces)
        if len(coat)+len(vertices)>65536:
            raise ValueError('Film jacket exceeds the game’s index range')
        self.byte_offset = len(vertex_bytes)
        self.coat,self.faces = coat,faces
        self._positions = coat['xyz'].copy()
        normals = coat['normal'].astype(np.float32)
        normals /= np.maximum(1e-4,np.linalg.norm(normals,axis=1,keepdims=True))
        reference = np.zeros_like(normals)
        reference[:,1] = 1.
        reference[abs(normals[:,1])>.82] = (1.,0.,0.)
        tangent = np.cross(reference,normals)
        tangent /= np.maximum(.0001,np.linalg.norm(tangent,axis=1,keepdims=True))
        self._along = tangent*.0008
        self._across = np.cross(normals,tangent)*.0008
        self.vertices = vertex_bytes+coat.tobytes()
        order = np.concatenate((indices[~use].ravel(), (faces+len(vertices)).ravel())).astype('<u2')
        self.indices = index_bytes+order.tobytes()
        self.draw_range = (order.size,len(index_bytes))

    def pose(self, slide, grip, reclining):
        args = slide,grip,reclining
        x = self._positions
        along = deform(x+self._along,*args)-deform(x-self._along,*args)
        across = deform(x+self._across,*args)-deform(x-self._across,*args)
        normal = np.cross(along,across)
        normal /= np.maximum(1e-9,np.linalg.norm(normal,axis=1,keepdims=True))
        self.coat['xyz'] = deform(x,*args)
        self.coat['normal'] = np.rint(normal*127.).astype(np.int8)
        return self.coat.tobytes()
