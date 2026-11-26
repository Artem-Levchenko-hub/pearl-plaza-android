"""Exterior cars must occupy surveyed parking without blocking access."""
import importlib
import importlib.util
import unittest

from shapely.geometry import LineString, Point, box
from shapely import affinity
from geometry import Mesh


class OuterParkingTest(unittest.TestCase):
    def parking(self):
        self.assertIsNotNone(importlib.util.find_spec('outer_parking'), 'missing exterior parking builder')
        return importlib.import_module('outer_parking')

    def fixture(self):
        areas=[({'amenity':'parking','parking':'surface'},box(0,0,70,30),'1'),
               ({'amenity':'parking_space','parking_space':'disabled'},box(10,1,12.7,6.3),'2'),
               ({'building':'service'},box(60,0,70,8),'3'),
               ({'landuse':'grass'},box(0,20,8,30),'4')]
        roads=[({'highway':'service','service':'parking_aisle'},LineString([(0,15),(70,15)]),6.,'5'),
               ({'highway':'footway'},LineString([(35,0),(35,30)]),2.,'6')]
        points=[({'entrance':'yes'},(50,0),'7')]
        return areas,roads,points

    def test_cars_leave_aisles_paths_disabled_bays_and_entrances_clear(self):
        parking=self.parking()
        mesh=Mesh()
        cars=[]

        def block(shape,height=None,*,step=True):
            if height is not None:
                cars.append((shape,height,step))

        stats=parking.build(mesh,*self.fixture(),box(0,0,70,30),block)
        self.assertGreater(stats['cars'],0)
        self.assertGreater(stats['stall_markings'],0)
        self.assertEqual(stats['reserved_stalls'],1)
        forbidden=[box(0,11.5,70,18.5),box(33.5,0,36.5,30),box(10,1,12.7,6.3),
                   Point(50,0).buffer(2.5),box(60,0,70,8),box(0,20,8,30)]
        for hull,height,step in cars:
            self.assertTrue(box(0,0,70,30).covers(hull))
            self.assertFalse(any(hull.intersects(g) for g in forbidden))
            self.assertFalse(step)
            self.assertGreater(height,1.)
            self.assertLess(height,2.4)

    def test_parking_placement_and_mesh_are_repeatable(self):
        parking=self.parking()
        first,second=Mesh(),Mesh()
        a=parking.build(first,*self.fixture(),box(0,0,70,30),lambda *a,**k:None)
        b=parking.build(second,*self.fixture(),box(0,0,70,30),lambda *a,**k:None)
        self.assertEqual(a,b)
        self.assertEqual(first.parts,second.parts)

    def test_rotated_mapped_bays_set_vehicle_heading(self):
        parking=self.parking()
        bay=affinity.rotate(box(-1.4,-2.8,1.4,2.8),32,origin=(0,0))
        areas=[({'amenity':'parking_space'},affinity.translate(bay,xoff=i*8.),str(i+10)) for i in range(8)]
        hulls=[]
        stats=parking.build(Mesh(),areas,[],[],box(-5,-5,65,5),
                            lambda shape,height=None,**kwargs:hulls.append(shape))
        self.assertGreater(stats['cars'],0)
        for hull in hulls:
            self.assertTrue(any(p.covers(hull) for _,p,_ in areas))


if __name__=='__main__':
    unittest.main()
