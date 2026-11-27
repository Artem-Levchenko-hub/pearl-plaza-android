"""Geometry and mesh budget checks against the packaged Pearl Plaza map."""
import json
import math
from pathlib import Path
import unittest

import numpy as np
from shapely.geometry import LineString, Point, Polygon
from shapely.ops import unary_union

from district_light import VERTEX
from geometry import Mesh
from plaza_floor import FINISHES, MATERIAL, _LEGACY_PERIOD, _ORIGIN, add_floor, floor_zones
from plaza_interior import FLOORS, INTERIOR, PUBLIC_APPROACHES, _furniture, _layouts, _ramp, build
from plaza_north_portals import (
    ENTRANCES as NORTH_ENTRANCES,
    decorate as decorate_north_portal,
    floor_cut as north_floor_cut,
)


WORLD_JSON = Path(__file__).resolve().parents[1] / 'app/src/main/assets/world.json'


class FloorRecorder:
    def __init__(self):
        self.zones = []

    def slab(self, polygon, height, color, material, uv_project):
        for ring in (polygon.exterior, *polygon.interiors):
            for x, z in ring.coords:
                u, v = uv_project(x, z)
                if abs(u) > 10.001 or abs(v) > 8.401:
                    raise AssertionError(f'Tile UV escaped the mediump range: {u}, {v}')
        self.zones.append((polygon, height, color, material))


class MetadataMesh:
    """The interior builder is synchronous and never consumes an emit result."""
    def __getattr__(self, name):
        if name in ('box', 'quad', 'rings', 'slab', 'walls'):
            return lambda *args, **kwargs: None
        raise AttributeError(name)


class PlazaFloorTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        data = json.loads(WORLD_JSON.read_text(encoding='utf-8'))
        cls.footprint = Polygon(data['mall'])
        cls.interior = data['interior']
        cls.ramps = cls.interior['ramps']
        cls.decks = [Polygon(rings[0], rings[1:]) for rings, y in cls.interior['decks'] if y in FLOORS]
        cls.outlines = _layouts(cls.footprint)

    def test_finishes_cover_each_walkable_plane_without_duplicates(self):
        for i, (deck, outline, y) in enumerate(zip(self.decks, self.outlines, FLOORS, strict=True)):
            mesh = FloorRecorder()
            add_floor(mesh, deck, outline, y, i, self.ramps, PUBLIC_APPROACHES)
            pieces = [part for part, _, _, _ in mesh.zones]
            area = unary_union(pieces)
            self.assertLess(area.symmetric_difference(deck).area, .002)
            self.assertAlmostEqual(sum(p.area for p in pieces), deck.area, places=3)
            self.assertEqual({(height, mat) for _, height, _, mat in mesh.zones},
                             {(y + (.018 if i == 0 else 0.), MATERIAL)})
            self.assertIn(FINISHES['graphite'][0], {color for _, _, color, _ in mesh.zones})
            self.assertIn(FINISHES['landing'][0], {color for _, _, color, _ in mesh.zones})

    def test_ground_mats_and_inside_deck_reserve_on_six_axes(self):
        # External gates and the remaining shell belong to the map registry.
        zones = list(floor_zones(self.decks[0], self.outlines[0], 0., 0, self.ramps, PUBLIC_APPROACHES))
        mats = unary_union([shape for finish, shape in zones if finish == 'mat'])
        walls = unary_union([Polygon(rings[0], rings[1:]) for rings, lo, hi in self.interior['walls']
                             if lo < 1.85 and hi > .001])
        for name, _, gate, inside in PUBLIC_APPROACHES:
            with self.subTest(approach=name):
                axis = LineString((gate, inside))
                self.assertTrue(mats.covers(axis.interpolate(2.20)))
                reserve = LineString((axis.interpolate(1.15).coords[0], inside)).buffer(.48)
                self.assertTrue(self.decks[0].covers(reserve))
                self.assertTrue(walls.disjoint(reserve))

    def test_main_north_mat_has_no_strips_on_the_flat_deck(self):
        portal = next(portal for portal in NORTH_ENTRANCES if portal.name == 'N_MAIN')
        entrance = LineString(portal.axis[1:]).buffer(portal.clear_width)
        floor = self.decks[0].difference(north_floor_cut())
        zones = floor_zones(floor, self.outlines[0], 0., 0, self.ramps, PUBLIC_APPROACHES)
        self.assertTrue(all(shape.disjoint(entrance) for finish, shape in zones if finish == 'mat'))

    def test_main_north_ceramic_matches_the_first_floor_tile_grid(self):
        portal = next(portal for portal in NORTH_ENTRANCES if portal.name == 'N_MAIN')
        _, door, inner = portal.sections(portal.clear_width + .30)
        first = min((a[2] + b[2]) / 2 for a, b in zip(door, inner))
        mesh = Mesh(tiled=False)
        decorate_north_portal(mesh, lambda *args, **kwargs: None, portal)
        faces = np.frombuffer(mesh.parts[(0, 0)], VERTEX).reshape(-1, 3)
        deck = faces[(faces['color'][:, :, 3] == MATERIAL).all(axis=1)
                     & (faces['xyz'][:, :, 2] >= first - .0001).all(axis=1)]
        self.assertGreater(len(deck), 0)
        cell = deck['uv'] / _LEGACY_PERIOD
        planar = deck['xyz'][:, :, [0, 2]]
        # F1 chunks are centred on the eighth tile and repeat every 16 tiles.
        expected = (planar - _ORIGIN) / FINISHES['ceramic'][1] - 8
        residual = (cell - expected + 8) % 16 - 8
        self.assertLess(np.abs(residual).max(), .0001)

    def test_floor_mesh_matches_dining_and_batch_budget(self):
        mesh = Mesh()
        for i, (deck, outline, y) in enumerate(zip(self.decks, self.outlines, FLOORS, strict=True)):
            add_floor(mesh, deck, outline, y, i, self.ramps, PUBLIC_APPROACHES)
        triangles = sum(len(batch) // 72 for batch in mesh.parts.values())
        self.assertLessEqual(len(mesh.parts), 6)
        self.assertGreater(triangles, 100)
        self.assertLessEqual(triangles, 4500)
        zones = floor_zones(self.decks[2], self.outlines[2], FLOORS[2], 2, self.ramps, PUBLIC_APPROACHES)
        self.assertTrue(any(finish == 'dining' and poly.covers(Point(-70, 392)) for finish, poly in zones))

    def test_rebake_preserves_stair_contract_and_adds_top_ceiling(self):
        meta = build(MetadataMesh(), self.footprint)
        self.assertEqual(json.loads(json.dumps(meta['ramps'])), self.ramps)
        for old, (rings, y) in zip(self.decks, meta['decks'], strict=True):
            self.assertIn(y, FLOORS)
            self.assertTrue(math.isclose(old.symmetric_difference(Polygon(rings[0], rings[1:])).area, 0.,
                                         abs_tol=.001))
        self.assertTrue(any(abs(lo - 16.26) < .001 and abs(hi - 16.4) < .001
                            for _, lo, hi in meta['walls']))

    def test_south_escalator_uses_the_gallery_light_on_its_frame(self):
        ramp = next(ramp for ramp in self.ramps if ramp[0] == [-51.6, 441.6])
        mesh = Mesh(tiled=False)
        _ramp(mesh, [], ramp)
        vertices = np.frombuffer(mesh.parts[(0, 0)], VERTEX)
        # Emit the same indoor lighting for the treads and adjacent structure.
        materials = set(vertices['color'][:, 3])
        self.assertIn(INTERIOR, materials)
        self.assertNotIn(0, materials, 'escalator frame uses outdoor day/night lighting')

    def test_food_court_dining_set_uses_the_upper_gallery_light(self):
        mesh = Mesh(tiled=False)
        _furniture(mesh, [], self.decks)
        vertices = np.frombuffer(mesh.parts[(0, 0)], VERTEX).reshape(-1, 3)
        x, y, z = np.moveaxis(vertices['xyz'], -1, 0)
        dining_set = vertices[((abs(x + 75.4) < 1.055) & (y >= FLOORS[2] - .001)
                               & (abs(z - 396.3) < .55)).all(axis=1)]
        self.assertGreater(len(dining_set), 0)
        self.assertEqual(set(dining_set['color'][:, :, 3].flat), {INTERIOR})

    def test_information_islands_use_the_ground_gallery_light(self):
        mesh = Mesh(tiled=False)
        _furniture(mesh, [], self.decks)
        faces = np.frombuffer(mesh.parts[(0, 0)], VERTEX).reshape(-1, 3)
        x, y, z = np.moveaxis(faces['xyz'], -1, 0)
        for cx, cz in ((-59.7, 417.4), (-76.3, 417.4), (1.5, 417.55)):
            with self.subTest(cx=cx, cz=cz):
                island = faces[((abs(x - cx) < 1.47) & (abs(z - cz) < .81)
                                & (y > .01) & (y < 1.25)).all(axis=1)]
                self.assertGreater(len(island), 0)
                self.assertEqual(set(island['color'][:, :, 3].flat), {INTERIOR})


if __name__ == '__main__':
    unittest.main()
