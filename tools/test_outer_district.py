"""Geometry contracts for the OSM district extension. Run with unittest."""
import gzip
import json
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

import numpy as np
from shapely.geometry import LineString, Point, Polygon, box
from shapely.ops import unary_union

import block_e_school547
from geometry import Mesh
import east_housing
import embankment
import katernikov_street
import outer_district as district
import west_water


VERTEX = np.dtype([('position', '<f4', (3,)), ('uv', '<f4', (2,)), ('color', 'u1', (4,))])


def source(passage=False):
    """A river, mapped bridge deck, and a two-height building, in metres."""
    root = ET.Element('osm')
    next_node = 1

    def way(key, coords, **tags):
        nonlocal next_node
        element = ET.SubElement(root, 'way', id=str(key))
        for x, z in coords:
            node = ET.SubElement(root, 'node', id=str(next_node), lon=str(x), lat=str(z))
            ET.SubElement(element, 'nd', ref=node.get('id'))
            next_node += 1
        for key, value in tags.items():
            ET.SubElement(element, 'tag', k=key, v=str(value))

    way(1, [(40, 40), (60, 40), (60, 100), (40, 100), (40, 40)], natural='water')
    way(2, [(25, 65), (75, 65)], highway='residential', bridge='yes', width=6)
    way(3, [(38, 60), (62, 60), (62, 70), (38, 70), (38, 60)], man_made='bridge')
    way(4, [(65, 10), (85, 10), (85, 30), (65, 30), (65, 10)], building='apartments', height=12)
    way(5, [(65, 10), (75, 10), (75, 30), (65, 30), (65, 10)], **{'building:part': 'yes', 'height': 21})
    if passage:
        way(6, [(60, 20), (90, 20)], highway='service', tunnel='building_passage', maxheight=3.4, width=3)
    return ET.ElementTree(root)


def bake_fixture(facade=None, passage=False):
    mesh = Mesh()
    obstacles = []

    def block(shape, height=None, *, step=True):
        if height is None:
            obstacles.append(shape)

    result = district.build(mesh, source(passage), lambda x, z: (x, z), box(0, 0, 20, 20),
                            box(0, 0, 20, 20), box(0, 0, 100, 100), block, facade=facade)
    vertices = np.concatenate([np.frombuffer(part, VERTEX) for part in mesh.parts.values()])
    return mesh, vertices, unary_union(obstacles), result


class OuterDistrictTest(unittest.TestCase):
    def test_geroyev_ground_paths_use_unpaved_detail(self):
        mesh = Mesh()
        ground_paths = [(4., '1583954422', 1.), (10., '1583954423', 1.), (16., '1583954424', 2.)]
        roads = [({'highway': 'path', 'surface': 'ground'}, LineString([(2., z), (18., z)]), 1.65, key)
                 for z, key, _ in ground_paths]
        district._terrain(mesh, [], roads, box(0., 0., 20., 20.), Polygon(), Polygon())
        vertices = np.concatenate([np.frombuffer(part, VERTEX) for part in mesh.parts.values()])
        soil = vertices[(vertices['color'] == (166, 153, 123, 38)).all(axis=1)]
        for z, key, grain in ground_paths:
            with self.subTest(way=key):
                path = soil[np.abs(soil['position'][:, 2] - z) < 1.]
                self.assertGreater(len(path), 0)
                self.assertTrue((path['uv'][:, 0] == grain).all())

    def test_bus_stop_shelter_can_clear_the_mapped_sidewalk(self):
        road = LineString([(-12., -6.), (12., -6.)])
        sidewalk = box(-11., .50, 11., 3.50)
        clear = box(-12., -9., 12., 7.).difference(sidewalk)
        blocks = []

        def block(shape, height=None):
            blocks.append((shape, height))

        self.assertIsNone(district._bus_shelter(Mesh(), Point(0., 0.), road, clear, block))
        site = district._bus_shelter(Mesh(), Point(0., 0.), road, clear, block, sidewalk=sidewalk)
        self.assertIsNotNone(site)
        self.assertTrue(clear.covers(site))
        self.assertAlmostEqual(site.bounds[1], sidewalk.bounds[3], places=5)
        self.assertEqual(len(blocks), 6)
        self.assertTrue(all(shape.within(site) for shape, _ in blocks))

    def test_building_outline_survives_shared_underground_parking_boundary(self):
        xml = source()
        rel = ET.SubElement(xml.getroot(), 'relation', id='90')
        ET.SubElement(rel, 'member', type='way', ref='4', role='outer')
        for key, value in {'type':'multipolygon', 'amenity':'parking',
                           'parking':'underground', 'location':'underground'}.items():
            ET.SubElement(rel, 'tag', k=key, v=value)
        areas, _, _ = district.read_features(xml, lambda x,z:(x,z), box(0,0,100,100))
        buildings = [(p, t) for t,p,k in areas if k == '4']
        self.assertEqual(len(buildings), 1, 'independently tagged building must retain its ground floor')
        self.assertAlmostEqual(buildings[0][0].area, 400)
        self.assertEqual(buildings[0][1]['building'], 'apartments')

    def test_building_relation_retains_separately_tagged_outer_part(self):
        xml = source()
        rel = ET.SubElement(xml.getroot(), 'relation', id='91')
        ET.SubElement(rel, 'member', type='way', ref='5', role='outer')
        for key, value in {'type':'multipolygon', 'building':'apartments', 'height':'62.85'}.items():
            ET.SubElement(rel, 'tag', k=key, v=value)
        areas, _, _ = district.read_features(xml, lambda x,z:(x,z), box(0,0,100,100))
        parts = [(p,t) for t,p,k in areas if k == '5']
        self.assertEqual(len(parts), 1, 'outer member has an independent building-part height')
        self.assertEqual(parts[0][1]['height'], '21')

    def test_driveway_opening_and_unmarked_crossing(self):
        street=LineString([(0.,0.),(0.,45.)])
        side=LineString([(0.,12.),(16.,12.)])
        cross=LineString([(-4.,25.),(4.,25.)])
        roads=[({'highway':'residential'},street,8.,'101'),
               ({'highway':'service'},side,4.,'102'),
               ({'highway':'footway','footway':'crossing','crossing:markings':'no'},cross,2.,'103')]
        area=box(-10,-10,20,50)
        kerbs=[]
        counts={'lane_dashes':0,'zebra_bars':0}
        district._street_edges(Mesh(),roads,area,Polygon(),Polygon(),lambda p,h:kerbs.append(p),counts)
        edges=unary_union(kerbs)
        self.assertFalse(edges.covers(Point(4.075,12.)))
        self.assertFalse(edges.covers(Point(4.075,25.)))
        self.assertTrue(edges.covers(Point(4.075,18.)))
        self.assertEqual(counts['zebra_bars'],0)

    def require_builder(self):
        self.assertTrue(callable(getattr(district, 'build', None)), 'missing district build entry point')

    def test_canal_taper_matches_walkable_relief(self):
        # A second taper makes the floor and the visual bank disagree at z=164.
        self.assertAlmostEqual(district._bank_height(-49, 164), embankment.height(-49, 164))
        self.assertEqual(district._bank_height(-49, 158), 0)

    def test_matisov_stairs_use_local_stone_coordinates(self):
        mesh = Mesh(tiled=False)
        embankment.terrain(mesh, box(-91., 335., -11., 366.), Polygon())
        triangles = np.frombuffer(mesh.parts[(0, 0)], VERTEX).reshape(-1, 3)
        x, _, z = np.moveaxis(triangles['position'], -1, 0)
        material = triangles['color'][:, 0, 3]
        flights = ((embankment.WEST_TOP, embankment.WEST_FOOT, 360.24, embankment.RIM),
                   (embankment.EAST_FOOT, embankment.EAST_TOP, 360.24, embankment.RIM),
                   (-56.61, -41.55, embankment.BOTTOM, embankment.LANDING))
        for left, right, low, high in flights:
            stair = ((x >= left - .001) & (x <= right + .001) & (z >= low - .001)
                     & (z <= high + .001)).all(axis=1)
            for kind in (23, 24):
                u = triangles['uv'][stair & (material == kind), :, 0]
                self.assertTrue(u.size, f'Missing stair material {kind}')
                self.assertLess(np.abs(u).max(), 8., 'The GPU must retain fractional stone UVs')

    def test_west_plaza_louvre_retains_ten_blades_over_a_recessed_back(self):
        mesh = Mesh(tiled=False)
        self.assertTrue(west_water.substation(mesh, box(0., 0., 10.4, 17.5), '236510902', 4.))
        triangles = np.frombuffer(mesh.parts[(0, 0)], VERTEX).reshape(-1, 3)['position']
        x, y, z = np.moveaxis(triangles, -1, 0)
        aperture = ((x >= 3.6499) & (x <= 6.7501) & (y >= .4199) & (y <= 1.6201)
                    & (z >= 17.35) & (z <= 17.5001)).all(axis=1)
        backing = triangles[aperture & (z < 17.46).all(axis=1)]
        covered = unary_union([Polygon(face[:, :2]) for face in backing])
        self.assertAlmostEqual(covered.symmetric_difference(box(3.65, .42, 6.75, 1.62)).area,
                               0., places=4)
        blades = triangles[aperture & np.isclose(z, 17.5).all(axis=1)]
        self.assertEqual(len(blades), 20, 'The ten existing blade lips stay separated')

    def test_geroyev_30_ground_floor_keeps_its_bay_grid_with_recessed_glazing(self):
        mesh = Mesh(tiled=False)
        tags = {'building': 'apartments', 'building:colour': '#7b3f00'}
        district._building_mesh(mesh, box(0., 0., 10., 33.), '594547877', tags, 0., 12.8, [], None)
        vertices = np.frombuffer(mesh.parts[(0, 0)], VERTEX).reshape(-1, 3)
        glass = vertices[(vertices['color'][:, :, 3] == 39).all(axis=1)]
        x, y, z = np.moveaxis(glass['position'], -1, 0)
        self.assertEqual(len(glass), 40, 'Ten existing bays on each longitudinal face')
        self.assertTrue(((x > 0.) & (x < 10.)).all(), 'Window panes stay inside the wall envelope')
        self.assertTrue(np.allclose(np.unique(y), (.24 * 3.05, .81 * 3.05)))
        east = glass[(x > 9.).all(axis=1)]
        expected = sorted(3.25 * (bay + edge) for bay in range(10) for edge in (.18, .77))
        self.assertTrue(np.allclose(np.unique(east['position'][:, :, 2]), expected))
        self.assertGreater(len(np.unique(east['uv'][:, :, 0].astype(int))), 4)

    def test_nautilus_renders_one_door_for_each_mapped_entrance_node(self):
        with gzip.open(Path(__file__).with_name('sector.osm.gz'), 'rb') as stream:
            xml = ET.parse(stream)

        def local(lon, lat):
            return (lon - 30.145) * 55995., (59.853 - lat) * 111410.

        areas, _, points = district.read_features(xml, local, box(145., -273., 269., -193.))
        tags, outline, key = next(area for area in areas if area[2] == '594547873')
        entrances = [Point(pos) for _, pos, node in points
                     if node in ('11624952888', '11624952887')]
        self.assertEqual(len(entrances), 2)
        mesh = Mesh(tiled=False)
        base, eave = district._building_height(tags)
        district._building_mesh(mesh, outline, key, tags, base, eave, entrances, None)
        faces = np.frombuffer(mesh.parts[(0, 0)], VERTEX).reshape(-1, 3)
        x, y, _ = np.moveaxis(faces['position'], -1, 0)
        leaves = np.isclose(y.min(axis=1), .06) & np.isclose(y.max(axis=1), 2.24)
        centers = .5 * (x[leaves].min(axis=1) + x[leaves].max(axis=1))
        self.assertEqual(len(centers), 2 * len(entrances))
        self.assertTrue(np.allclose(sorted(centers), sorted(door.x for door in entrances for _ in range(2)),
                                    rtol=0., atol=.02))

    def test_duderhof_4k2_uses_one_door_on_the_mapped_approach(self):
        with gzip.open(Path(__file__).with_name('sector.osm.gz'), 'rb') as stream:
            xml = ET.parse(stream)

        def local(lon, lat):
            return (lon - 30.145) * 55995., (59.853 - lat) * 111410.

        areas, roads, _ = district.read_features(xml, local, box(300., -730., 350., -680.))
        tags, outline, key = next(area for area in areas if area[2] == '871939409')
        approach = next(line for _, line, _, path in roads if path == '1572318465')
        threshold = Point(approach.coords[-1])
        self.assertTrue(outline.boundary.covers(threshold))
        base, eave = district._building_height(tags)

        for entrances in ([], [threshold]):
            with self.subTest(tagged=bool(entrances)):
                mesh = Mesh(tiled=False)
                district._building_mesh(mesh, outline, key, tags, base, eave, entrances, None, roads=roads)
                faces = np.frombuffer(mesh.parts[(0, 0)], VERTEX).reshape(-1, 3)
                x, y, z = np.moveaxis(faces['position'], -1, 0)
                leaves = np.isclose(y.min(axis=1), .06) & np.isclose(y.max(axis=1), 2.24)
                self.assertEqual(leaves.sum(), 2)
                self.assertTrue(np.allclose(.5 * (x[leaves].min(axis=1) + x[leaves].max(axis=1)),
                                            threshold.x, rtol=0., atol=.02))
                self.assertTrue((z[leaves] > threshold.y).all())

    def test_bridge_deck_opens_water_collision(self):
        self.require_builder()
        _, _, obstacles, stats = bake_fixture()
        self.assertTrue(obstacles.covers(Point(50, 50)))
        self.assertTrue(obstacles.covers(Point(50, 85)))
        self.assertFalse(obstacles.covers(Point(50, 65)), 'bridge centre must be traversable')
        self.assertFalse(obstacles.covers(Point(10, 10)), 'original core is owned by bake.py')
        self.assertGreater(stats['water_m2'], 1100)

    def test_connected_water_uses_one_datum_across_bake_boundaries(self):
        tags = {'natural': 'water'}
        canal = box(-63, 160, -52, 205)
        downstream = box(-63, 120, -52, 160)
        pond = box(-46, 158.8, -42, 159.2)
        areas = [(tags, canal, '72064245'), (tags, downstream, 'river'), (tags, pond, 'pond')]
        connected = district.plaza_connected_water(areas)
        self.assertTrue(connected.equals(canal.union(downstream)))
        water = unary_union([p for _, p, _ in areas])
        mesh = Mesh()
        for extent in (box(-75, 105, -35, 170), box(-75, 170, -35, 220)):
            # The imported river relation can already end along an extractor edge.
            district._water_surfaces_and_banks(
                mesh, water.intersection(extent), connected.intersection(extent), extent, extent.boundary)
        vertices = np.concatenate([np.frombuffer(part, VERTEX) for part in mesh.parts.values()])
        surface = vertices['position'][vertices['color'][:, 3] == 11]
        for x, height in ((surface[:, 0] < -50, embankment.WATER_LEVEL),
                          (surface[:, 0] > -50, -.16)):
            self.assertTrue(np.any(x))
            np.testing.assert_allclose(surface[x, 1], height)
        bank = vertices['position'][vertices['color'][:, 3] == 0]
        self.assertAlmostEqual(bank[bank[:, 0] < -50, 1].min(), embankment.WATER_LEVEL - .28, places=5)
        self.assertAlmostEqual(bank[bank[:, 0] > -50, 1].min(), -.44, places=5)
        for z in (158., 160., 162., 166., 170.):
            edge = bank[np.isclose(bank[:, 0], -63.) & np.isclose(bank[:, 2], z)]
            self.assertTrue(len(edge), f'bank top skips relief station {z}')
            self.assertAlmostEqual(edge[:, 1].max(), embankment.height(-63., z) + .025, places=5)
        faces = bank.reshape(-1, 3, 3)
        self.assertFalse(np.isclose(faces[:, :, 2], 170.).all(axis=1).any(),
                         'the scene cut cannot become a bank across the canal')

    def test_valaam_south_sidewalk_joins_the_deck_at_grade(self):
        tools = Path(__file__).resolve().parent
        with gzip.open(tools / 'sector.osm.gz', 'rb') as stream:
            osm = ET.parse(stream)
        metadata = tools.parent / 'app/src/main/assets/world.json'
        play = Polygon(json.loads(metadata.read_text(encoding='utf-8'))['play'])
        boundary = box(590., -420., 632., -289.)
        areas, roads, _ = district.read_features(
            osm, lambda lon, lat: ((lon - 30.145) * 55995., (59.853 - lat) * 111410.), play)
        areas = [entry for entry in areas if entry[2] == '645957389' or district._is_water(entry[0])]
        roads = [entry for entry in roads if entry[3] in ('154804583', '242538970')]
        mesh = Mesh()
        district.build(mesh, None, None, Polygon(), Polygon(), boundary,
                       lambda *args, **kwargs: None, features=(areas, roads, []))
        verts = np.concatenate([np.frombuffer(part, VERTEX) for part in mesh.parts.values()])
        color = (124, 125, 118, 38)  # The existing district sidewalk asphalt.
        ground = verts[np.all(verts['color'] == color, axis=1)]['position'].reshape(-1, 3, 3)
        at_grade = unary_union([Polygon(face[:, [0, 2]]) for face in ground if not face[:, 1].any()])
        for point in (Point(617.65, -295.45), Point(618.92, -293.45), Point(621.18, -291.4)):
            self.assertTrue(at_grade.covers(point), f'Missing at-grade asphalt at {point}')
        self.assertFalse(at_grade.covers(Point(622.50, -294.)))

    def test_katernikov_platform_meets_the_crossing_approach(self):
        with gzip.open(Path(__file__).with_name('sector.osm.gz'), 'rb') as stream:
            osm = ET.parse(stream)
        areas, roads, points = district.read_features(
            osm, lambda lon, lat: ((lon - 30.145) * 55995., (59.853 - lat) * 111410.),
            box(586., 52., 637., 105.))
        roads = katernikov_street.measured_widths(roads)
        platform = []

        def block(shape, height=None, **options):
            if height == katernikov_street.PLATFORM_HEIGHT:
                platform.append(shape)

        katernikov_street.decorate(Mesh(), (areas, roads, points), block, lambda *args: None)
        deck = unary_union(platform)
        self.assertTrue(deck.covers(Point(617.35, 71.70)), 'gap between asphalt and boarding bricks')
        roadway = unary_union([district._corridor(line, width) for tags, line, width, _ in roads
                                if tags['highway'] not in district.FOOTWAYS])
        self.assertTrue(deck.disjoint(roadway))

    def test_building_parts_keep_their_mapped_heights_and_collision(self):
        self.require_builder()
        _, vertices, obstacles, stats = bake_fixture()
        pos = vertices['position']
        high = pos[np.abs(pos[:, 1] - 21) < .001]
        self.assertTrue(len(high), 'the upper mapped building part needs a roof')
        self.assertLessEqual(high[:, 0].max(), 75.01)
        self.assertTrue(obstacles.covers(Point(80, 20)))
        self.assertEqual(stats['buildings'], 1)
        self.assertEqual(stats['building_parts'], 1)

    def test_water_has_no_coincident_ground_and_original_core_stays_empty(self):
        self.require_builder()
        _, vertices, _, _ = bake_fixture()
        ground = vertices[vertices['color'][:, 3] == 38]['position'].reshape(-1, 3, 3)
        faces = [Polygon(tri[:, [0, 2]]) for tri in ground]
        covered = unary_union(faces)
        self.assertFalse(covered.covers(Point(50, 50)))
        self.assertTrue(covered.covers(Point(50, 65)))
        self.assertTrue(covered.covers(Point(95, 95)))
        self.assertLess(covered.intersection(box(0, 0, 20, 20)).area, .001)

    def test_specialized_facade_receives_the_unchanged_mapped_footprint(self):
        self.require_builder()
        calls = []

        def facade(mesh, polygon, key, tags, base, eave):
            calls.append((key, base, eave, round(polygon.area)))
            mesh.walls(polygon, base, eave, (190, 180, 170))
            mesh.slab(polygon, eave, (140, 145, 145))
            return True

        _, _, _, stats = bake_fixture(facade)
        self.assertEqual(calls, [('4', 0., 12., 400)])
        self.assertEqual(stats['facades'], 1)

    def test_mapped_building_passage_keeps_a_ground_floor_and_clear_opening(self):
        self.require_builder()
        _, vertices, obstacles, _ = bake_fixture(passage=True)
        self.assertFalse(obstacles.covers(Point(80, 20)))
        self.assertTrue(obstacles.covers(Point(80, 12)))
        ground = vertices[vertices['color'][:, 3] == 38]['position'].reshape(-1, 3, 3)
        self.assertTrue(unary_union([Polygon(t[:, [0, 2]]) for t in ground]).covers(Point(80, 20)))
        walls = vertices['position'].reshape(-1, 3, 3)
        east = [Polygon(t[:, [2, 1]]) for t in walls if np.max(np.abs(t[:, 0] - 85)) < .001]
        wall = unary_union(east)
        self.assertFalse(wall.covers(Point(20, 1.5)))
        self.assertTrue(wall.covers(Point(20, 6)))

    def test_peterhof_57_covered_passage_loses_daylight_toward_its_centre(self):
        footprint = box(0., 0., 16., 18.)
        passage = east_housing.covered_passage(footprint, '95495627', {
            '139724970': ({'covered': 'yes'}, [(0., 9.), (16., 9.)]),
        })
        mesh = Mesh(tiled=False)
        east_housing.building(mesh, footprint, 28., '95495627', passage=passage)
        vertices = np.frombuffer(mesh.parts[(0, 0)], VERTEX).reshape(-1, 3)
        plain = vertices[(vertices['color'][:, :, 3] == 0).all(axis=1)]
        ceiling = plain[np.isclose(plain['position'][:, :, 1], east_housing.WEST_LOWER).all(axis=1)]
        projection = unary_union([Polygon(face[:, [0, 2]]) for face in ceiling['position']])
        self.assertAlmostEqual(projection.symmetric_difference(footprint.intersection(passage)).area,
                               0., places=4)
        surfaces = [ceiling]
        for z in (7.8, 10.2):
            surfaces.append(plain[np.isclose(plain['position'][:, :, 2], z).all(axis=1)])
        for surface in surfaces:
            x = surface['position'][:, :, 0]
            tone = surface['color'][:, :, :3].mean(axis=2)
            deep = tone[(x > 5.) & (x < 11.)]
            self.assertTrue(deep.size, 'The shaded centre must have vertices of its own')
            for depth in (x, 16. - x):
                mouth = tone[np.isclose(depth, 0.)]
                near = tone[(depth > 0.) & (depth < 4.)]
                self.assertAlmostEqual(mouth.min(), mouth.max())
                self.assertGreater(mouth.min() * .94, near.max())
                self.assertGreater(near.min(), deep.max())
                self.assertGreater(deep.min(), mouth.max() * .55)

    def test_school_east_entrance_uses_divided_neutral_glazing(self):
        mesh = Mesh(tiled=False)
        shell = box(0., 0., 80., 83.)
        block_e_school547.build_facade(mesh, shell, 'r4100384', {}, 0., 12.55)
        vertices = np.frombuffer(mesh.parts[(0, 0)], VERTEX).reshape(-1, 3)
        x, y, z = np.moveaxis(vertices['position'], -1, 0)
        opening = (np.isclose(x, 79.84) & (y >= .1199) & (y <= 3.1301)
                   & (z >= 69.2999) & (z <= 75.4001)).all(axis=1)
        door = vertices[opening]
        panes = door[(door['color'][:, :, 3] == 26).all(axis=1)]
        glazed = unary_union([Polygon(face[:, [2, 1]]) for face in panes['position']])
        self.assertEqual(glazed.geom_type, 'MultiPolygon')
        self.assertEqual(len(glazed.geoms), 10, 'Five panes in each of two rows')
        self.assertTrue((np.ptp(panes['color'][:, :, :3], axis=2) < 22).all())
        self.assertTrue((np.cos(panes['uv'][:, :, 0]) > .99).all(), 'Glass faces the east approach')
        outline = unary_union([Polygon(face[:, [2, 1]]) for face in door['position']])
        self.assertAlmostEqual(outline.symmetric_difference(box(69.30, .12, 75.40, 3.13)).area,
                               0., places=4)

    def test_a_shared_feature_snapshot_can_be_used_for_the_bake(self):
        self.require_builder()
        mesh = Mesh()
        boundary = box(0, 0, 100, 100)
        features = district.read_features(source(), lambda x, z: (x, z), boundary)
        result = district.build(mesh, None, None, box(0, 0, 20, 20), box(0, 0, 20, 20),
                                boundary, lambda *args,**kwargs:None, features=features)
        self.assertEqual(result['buildings'], 1)

    def test_bridge_side_rails_have_finite_nonstep_collision(self):
        self.require_builder()
        volumes=[]

        def block(shape, height=None, *, step=True):
            if height is not None and not step:
                volumes.append((shape,height))

        district.build(Mesh(),source(),lambda x,z:(x,z),box(0,0,20,20),
                       box(0,0,20,20),box(0,0,100,100),block)
        self.assertTrue(volumes,'bridge side rails need finite collision entries')
        self.assertTrue(all(height>=.9 and height<1.1 for _,height in volumes))

    def test_tree_and_shrub_cards_use_their_own_atlas_columns(self):
        for shrub in (False,True):
            mesh=Mesh()
            district._tree(mesh,0,0,1.2 if shrub else 6.,0,lambda *a,**k:None,shrub)
            data=np.concatenate([np.frombuffer(part,VERTEX) for part in mesh.parts.values()])
            cards=data[data['color'][:,3]==10]
            if shrub:
                self.assertGreater(cards['uv'][:,0].min(),.5)
            else:
                self.assertLess(cards['uv'][:,0].max(),.5)

    def test_incomplete_river_relation_uses_shores_instead_of_closing_across_land(self):
        xml=ET.fromstring('''<osm>
          <node id="1" lon="40" lat="-20"/><node id="2" lon="40" lat="120"/>
          <node id="3" lon="60" lat="120"/><node id="4" lon="60" lat="-20"/>
          <node id="5" lon="50" lat="-20"/><node id="6" lon="50" lat="120"/>
          <way id="1"><nd ref="1"/><nd ref="2"/></way>
          <way id="2"><nd ref="3"/><nd ref="4"/></way>
          <way id="3"><nd ref="5"/><nd ref="6"/><tag k="waterway" v="river"/></way>
          <relation id="99"><member type="way" ref="1" role="outer"/>
          <member type="way" ref="2" role="outer"/><member type="way" ref="999" role="outer"/>
          <tag k="type" v="multipolygon"/><tag k="natural" v="water"/></relation>
        </osm>''')
        boundary=box(0,0,100,100)
        areas,roads,_=district.read_features(xml,lambda x,z:(x,z),boundary)
        water,_=district.water_mask(areas,roads,boundary)
        self.assertAlmostEqual(water.area,2000.)
        self.assertTrue(water.covers(Point(50,50)))
        self.assertFalse(water.covers(Point(20,50)))


if __name__ == '__main__':
    unittest.main()
