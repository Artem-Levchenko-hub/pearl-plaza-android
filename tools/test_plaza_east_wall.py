"""Keep the east wing's dark bands legible across both facade generators."""
import unittest

import numpy as np
from shapely.geometry import Point, Polygon

import east_trib
from geometry import Mesh
import plaza
from plaza_south_check import VERTEX, mapped_areas


class EastWallTest(unittest.TestCase):
    def test_curved_wing_bands_continue_through_the_straight_wall(self):
        footprint = mapped_areas()['168301122']
        wall_path = east_trib.plaza_east_path(footprint)
        mesh = Mesh(tiled=False)
        plaza.south_front(mesh, footprint)
        ring = list(footprint.exterior.coords)
        for start, end in zip(ring, ring[1:]):
            if east_trib.plaza_east_edge(wall_path, start, end) and not plaza.replaces_wall(start, end):
                east_trib.plaza_wall(mesh, wall_path, start, end, 16.4, 16.4)

        faces = np.frombuffer(mesh.parts[(0, 0)], VERTEX).reshape(-1, 3)
        # A probe on each side of the division between the two builders.
        for z in (441.25, 389.30):
            positions = faces['xyz']
            east = faces[(positions[:, :, 0].min(axis=1) > 54.)
                         & (positions[:, :, 0].max(axis=1) < 55.)
                         & (positions[:, :, 2].min(axis=1) < z)
                         & (positions[:, :, 2].max(axis=1) > z)]

            def lightness(height):
                colors = [face['color'][0, :3].mean() for face in east
                          if Polygon(face['xyz'][:, (2, 1)]).covers(Point(z, height))]
                self.assertEqual(len(colors), 1, (z, height))
                return colors[0]

            # Heights sampled from the dark and adjacent light bands in the
            # existing photo atlas beside the rounded-to-straight junction.
            for shadow, cassette in ((7.35, 8.65), (10.65, 12.35), (14.75, 15.65)):
                with self.subTest(z=z, height=shadow):
                    self.assertLess(lightness(shadow), lightness(cassette) * .75)
