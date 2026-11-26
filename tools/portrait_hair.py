"""Small opaque tapered locks along the temples and the lower edge of the beard."""
import numpy as np
from PIL import Image


def unit(vectors):
    return vectors / np.maximum(1e-9, np.linalg.norm(vectors,axis=-1,keepdims=True))


def append_strands(mesh, scale, texture):
    from photohead import GUTTER, STRIP_WIDTH, Y_MIN, Y_MAX, surface, texture_longitude
    rng=np.random.default_rng(3104)
    rgb=np.asarray(Image.open(texture).convert('RGB'))
    vertex=np.dtype([('p','<f4',(3,)),('uv','<f4',(2,)),('color','u1',(4,))])

    def points(y,angle):
        x,z=surface(y,angle)
        return np.stack([(-x/5.05+1)*scale,(1243-(y-143)/4.65)*scale,
                         (z-1040)/4.45*scale],axis=-1)

    def groom(y,angle,beard):
        centre=points(y,angle)
        around=unit(points(y,angle+.013)-points(y,angle-.013))
        down=unit(points(y+2,angle)-points(y-2,angle))
        normal=unit(np.cross(around,-down))
        u=.5+(GUTTER+.5+texture_longitude(angle)*(STRIP_WIDTH-2*GUTTER-1))/(2*STRIP_WIDTH)
        uv=np.stack([u,np.clip((y-Y_MIN)/(Y_MAX-Y_MIN),0,1)],axis=-1)
        sample=rgb[np.minimum((uv[:,1]*rgb.shape[0]).astype(int),rgb.shape[0]-1),
                   np.minimum((uv[:,0]*rgb.shape[1]).astype(int),rgb.shape[1]-1)].astype(float)
        # Reject bare scalp and exposed neck. Only rooted, actually photographed
        # hair receives additional silhouette detail.
        luma=sample @ [0.21,.72,.07]
        keep=(luma<82) if beard else ((luma<137)&(sample[:,0]>sample[:,2]*1.12))
        if not np.any(keep):
            return
        centre,normal,around,down,uv,angle=(v[keep] for v in (centre,normal,around,down,uv,angle))
        count=len(angle)
        side=np.sign(angle)[:,None]
        sweep=unit(down + around*side*.18) if beard else unit(-down*.75+around*side*.66)
        width=unit(np.cross(normal,sweep))
        spread=rng.uniform(.00032,.00072,(count,1)) if beard else rng.uniform(.00046,.00105,(count,1))
        length=rng.uniform(.0028,.0052,(count,1)) if beard else rng.uniform(.005,.010,(count,1))
        height=rng.uniform(.00065,.0018,(count,1)) if beard else rng.uniform(.0013,.0031,(count,1))
        root=centre-normal*.00048
        shoulder=root+sweep*length*.45+normal*height*.70
        tip=root+sweep*length+normal*height
        positions=np.stack([root,shoulder-width*spread,shoulder+normal*spread*.48,
                            shoulder+width*spread,tip],axis=1)
        triangles=np.array([[0,1,2],[0,2,3],[1,4,2],[2,4,3]])
        data=np.empty((count,5),dtype=vertex)
        data['p']=positions
        data['uv']=uv[:,None,:]
        data['color'][...,:3]=np.rint((normal[:,None,:]+1)*127.5).clip(0,255).astype('uint8')
        data['color'][...,3]=40
        mesh.parts[(0,0)].extend(data[:,triangles].tobytes())

    sides=rng.choice([-1.,1.],900)
    angles=sides*rng.uniform(.14,2.33,len(sides))
    # The subject has hair across the front and sides and a visibly open crown.
    heights=277+76*(abs(angles)/2.33)**1.35+rng.uniform(-32,39,len(sides))
    groom(heights,angles,False)
    angles=rng.uniform(-1.45,1.45,560)
    heights=977-77*(abs(angles)/1.45)**1.75+rng.uniform(-30,1,len(angles))
    groom(heights,angles,True)
