"""Check detailed parked meshes and their actual navigation footprints."""
import random
import numpy as np
from shapely.geometry import Polygon,box
from geometry import Mesh
from parked_cars import park


def vertices(mesh):
    dtype=np.dtype([('v','<f4',(5,)),('c','u1',(4,))])
    return np.concatenate([np.frombuffer(part,dtype=dtype)['v'][:,:3] for part in mesh.parts.values()])


def main():
    for seed,name,width in ((1,'sedan',1.8),(5,'hatchback',1.75),(0,'suv',1.95),(15,'sports_car',1.92)):
        mesh=Mesh();obstacles=[]
        result=park(mesh,0,0,random.Random(seed),obstacles.append,lambda *_:None,
                    box(-4,-4,4,4),Polygon(),Polygon())
        assert result==name,(seed,result)
        points=vertices(mesh)
        assert np.isfinite(points).all()
        assert len(points)//3<=1500,(name,'vehicle detail exceeds triangle budget',len(points)//3)
        assert points[:,0].max()-points[:,0].min()>width+.25,(name,'mirrors remain hidden against the doors')
        # The registered navigation obstacle must protect every visible detail,
        # including projecting mirrors, without relying on a body-only box.
        visible=Polygon(points[:,[0,2]]).convex_hull
        assert obstacles[0].buffer(.047,join_style='mitre').covers(visible),(name,'detail outside navigation hull')
        print(name,len(points)//3,'triangles, physical mirrors and navigation bounds OK')
    for blocked in ('road','grass'):
        mesh=Mesh();obstacles=[]
        result=park(mesh,0,0,random.Random(1),obstacles.append,lambda *_:None,
                    box(-4,-4,4,4),box(-4,-4,4,4) if blocked=='road' else Polygon(),
                    box(-4,-4,4,4) if blocked=='grass' else Polygon())
        assert result is None and not mesh.parts and not obstacles,'vehicle added across '+blocked
    print('Parked vehicle geometry and occupancy checks passed.')


if __name__=='__main__':main()
