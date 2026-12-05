"""Check the four detailed car shapes and their registered parking footprints."""
import random
import math
import numpy as np
from shapely import affinity
from shapely.geometry import Polygon,box
from parked_cars import park, read_model


def main():
    for seed,name,width in ((1,'sedan',1.8),(5,'hatchback',1.75),(0,'suv',1.95),(15,'sports_car',1.92)):
        places=[]
        result=park(0,0,random.Random(seed),lambda *row:places.append(row),name,box(-4,-4,4,4),Polygon(),Polygon())
        assert result==name,(seed,result)
        key,model,x,z,heading,_,outline,_=places[0]
        assert key==model==name
        triangles,_,*_=read_model(name)
        points=np.array([v for face,_,_ in triangles for v in face])
        assert np.isfinite(points).all()
        assert len(points)//3<=1500,(name,'vehicle detail exceeds triangle budget',len(points)//3)
        assert points[:,0].max()-points[:,0].min()>width+.25,(name,'mirrors remain hidden against the doors')
        # The registered navigation obstacle must protect every visible detail,
        # including projecting mirrors, without relying on a body-only box.
        local=Polygon(points[:,[0,2]]).convex_hull
        visible=affinity.translate(affinity.rotate(local,heading-math.pi,origin=(0,0),use_radians=True),x,z)
        assert outline.buffer(.001).covers(visible),(name,'detail outside navigation hull')
        print(name,len(points)//3,'triangles, physical mirrors and navigation bounds OK')
    for blocked in ('road','grass'):
        places=[]
        result=park(0,0,random.Random(1),lambda *row:places.append(row),blocked,
                    box(-4,-4,4,4),box(-4,-4,4,4) if blocked=='road' else Polygon(),
                    box(-4,-4,4,4) if blocked=='grass' else Polygon())
        assert result is None and not places,'vehicle added across '+blocked
    print('Parked vehicle geometry and occupancy checks passed.')


if __name__=='__main__':main()
