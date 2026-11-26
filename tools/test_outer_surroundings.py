"""Outside scenery may continue source roads without changing playable land."""
import importlib
import importlib.util
import unittest
import xml.etree.ElementTree as ET

import numpy as np
from shapely.geometry import Point,Polygon,box
from shapely.ops import unary_union
from geometry import Mesh


def source():
    root=ET.Element('osm')
    ET.SubElement(root,'bounds',minlon='0',minlat='0',maxlon='200',maxlat='200')
    number=1

    def way(key,coords,**tags):
        nonlocal number
        w=ET.SubElement(root,'way',id=str(key))
        for x,z in coords:
            ET.SubElement(root,'node',id=str(number),lon=str(x),lat=str(z))
            ET.SubElement(w,'nd',ref=str(number))
            number+=1
        for k,v in tags.items():
            ET.SubElement(w,'tag',k=k,v=str(v))

    way(1,[(160,60),(180,60),(180,80),(160,80),(160,60)],building='apartments',height=18)
    way(2,[(80,60),(100,60),(100,80),(80,80),(80,60)],building='apartments',height=80)
    way(3,[(0,100),(200,100)],highway='residential',width=6)
    way(4,[(160,120),(200,120),(200,190),(160,190),(160,120)],natural='water')
    return root


class OuterSurroundingsTest(unittest.TestCase):
    def test_elevated_part_keeps_parent_ground_floor(self):
        module=importlib.import_module('outer_surroundings')
        root=source()
        way=ET.SubElement(root,'way',id='5')
        for i,(x,z) in enumerate([(160,60),(170,60),(170,80),(160,80),(160,60)],1000):
            ET.SubElement(root,'node',id=str(i),lon=str(x),lat=str(z))
            ET.SubElement(way,'nd',ref=str(i))
        for key,value in {'building:part':'yes','height':'24','min_height':'3.05'}.items():
            ET.SubElement(way,'tag',k=key,v=value)
        mesh=Mesh()
        module.build(mesh,root,lambda x,z:(x,z),box(50,50,150,150),box(40,40,60,60))
        dtype=np.dtype([('p','<f4',(3,)),('uv','<f4',(2,)),('c','u1',(4,))])
        p=np.concatenate([np.frombuffer(buf,dtype)['p'] for buf in mesh.parts.values()]).reshape(-1,3,3)
        west=p[np.max(np.abs(p[:,:,0]-160),axis=1)<.001]
        self.assertTrue(np.any((west[:,:,1].min(axis=1)<.001)&(west[:,:,1].max(axis=1)>3.)))

    def test_ground_parts_override_parent_height(self):
        module=importlib.import_module('outer_surroundings')
        for levels, expected in [('1',3.65),('0.5',2.125)]:
            with self.subTest(levels=levels):
                root=source()
                way=ET.SubElement(root,'way',id='5')
                for i,(x,z) in enumerate([(160,60),(170,60),(170,80),(160,80),(160,60)],1000):
                    ET.SubElement(root,'node',id=str(i),lon=str(x),lat=str(z))
                    ET.SubElement(way,'nd',ref=str(i))
                ET.SubElement(way,'tag',k='building:part',v='yes')
                ET.SubElement(way,'tag',k='building:levels',v=levels)
                mesh=Mesh()
                module.build(mesh,root,lambda x,z:(x,z),box(50,50,150,150),box(40,40,60,60))
                dtype=np.dtype([('p','<f4',(3,)),('uv','<f4',(2,)),('c','u1',(4,))])
                p=np.concatenate([np.frombuffer(buf,dtype)['p'] for buf in mesh.parts.values()]).reshape(-1,3,3)
                centers=p.mean(axis=1)
                interior=p[(centers[:,0]>161)&(centers[:,0]<169)&(centers[:,2]>61)&(centers[:,2]<79)]
                self.assertAlmostEqual(float(interior[:,:,1].max()),expected,places=3)

    def build(self):
        self.assertIsNotNone(importlib.util.find_spec('outer_surroundings'),'missing outside scenery hook')
        module=importlib.import_module('outer_surroundings')
        mesh=Mesh()
        stats=module.build(mesh,source(),lambda x,z:(x,z),box(50,50,150,150),box(40,40,60,60))
        dtype=np.dtype([('p','<f4',(3,)),('uv','<f4',(2,)),('c','u1',(4,))])
        vertices=np.concatenate([np.frombuffer(part,dtype) for part in mesh.parts.values()])
        return stats,vertices

    def test_ground_stays_outside_play_and_inside_source_coverage(self):
        _,vertices=self.build()
        faces=vertices[vertices['c'][:,3]==38]['p'].reshape(-1,3,3)
        ground=unary_union([Polygon(t[:,[0,2]]) for t in faces])
        self.assertLess(ground.intersection(box(50,50,150,150)).area,.001)
        self.assertTrue(ground.covers(Point(20,100)))
        self.assertFalse(ground.covers(Point(-10,100)))

    def test_source_road_continues_to_the_original_boundary(self):
        _,vertices=self.build()
        road=vertices[np.all(vertices['c'][:,:3]==[83,87,87],axis=1) & (vertices['c'][:,3]==38)]['p']
        surface=unary_union([Polygon(t[:,[0,2]]) for t in road.reshape(-1,3,3)])
        self.assertTrue(surface.covers(Point(49.5,100)))
        self.assertTrue(surface.covers(Point(150.5,100)))

    def test_only_real_unbaked_buildings_are_added(self):
        stats,vertices=self.build()
        self.assertEqual(stats['buildings'],1)
        self.assertGreater(vertices['p'][:,1].max(),17.9)
        self.assertLess(vertices['p'][:,1].max(),19.)


if __name__=='__main__':
    unittest.main()
