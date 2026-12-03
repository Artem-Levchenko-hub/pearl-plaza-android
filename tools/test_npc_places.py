"""Exercise the offline place bake with surveyed metre coordinates."""
import unittest
from xml.etree import ElementTree as ET

from shapely.geometry import LineString, Point, box


class NpcPlacesTest(unittest.TestCase):
    def setUp(self):
        import importlib.util

        self.assertIsNotNone(importlib.util.find_spec('bake_npc_places'), 'missing NPC place bake')
        import bake_npc_places

        root = ET.Element('osm')

        def tags(element, items):
            for key, value in items.items():
                ET.SubElement(element, 'tag', k=key, v=value)

        def node(identifier, x, z, **items):
            tags(ET.SubElement(root, 'node', id=str(identifier), lon=str(30.145 + x / 55995),
                               lat=str(59.853 - z / 111410)), items)

        homes = (box(15, 20, 28, 35), box(45, 20, 58, 35))
        for house, outline in enumerate(homes, 1):
            way = ET.SubElement(root, 'way', id=str(100 + house))
            for index, (x, z) in enumerate(outline.exterior.coords[:-1]):
                identifier = house * 10 + index
                node(identifier, x, z)
                ET.SubElement(way, 'nd', ref=str(identifier))
            ET.SubElement(way, 'nd', ref=str(house * 10))
            tags(way, {'building': 'apartments', 'addr:street': 'улица Катерников', 'addr:housenumber': f'8 к{house}'})

        node(30, 22, 28, name='Пятёрочка', shop='supermarket')
        node(31, 51, 28, name='Пятёрочка', shop='supermarket')
        node(32, 80, 28, name='За границей', shop='supermarket')
        node(33, 21, 35, entrance='staircase', ref='2', access='private')
        node(34, 51, 35, entrance='service', ref='9')
        node(35, 52, 36, name='улица Катерников', public_transport='platform', highway='bus_stop')
        node(36, 52, 44, name='улица Катерников', public_transport='stop_position')
        boundary = box(0, 0, 70, 70)
        world = {'play': list(boundary.exterior.coords), 'obstacles': [[list(home.exterior.coords)] for home in homes],
                 'raised': [], 'supports': []}
        paths = [LineString([(3, 38), (35, 38), (66, 38)])]
        records, _ = bake_npc_places.catalog(ET.ElementTree(root), world, paths)
        self.bake = bake_npc_places.catalog
        self.extract = ET.ElementTree(root)
        self.world = world
        self.homes = homes
        self.records = records

    def test_chain_branches_keep_distinct_addresses(self):
        stores = [row for row in self.records if row['category'] == 'supermarket']
        self.assertEqual({row['address'] for row in stores}, {'улица Катерников, 8 к1', 'улица Катерников, 8 к2'})
        self.assertEqual(len(stores), 2)
        for row in stores:
            for x, _, z, _ in row['approaches']:
                self.assertFalse(any(home.buffer(.30).covers(Point(x, z)) for home in self.homes))

    def test_numbered_door_ends_outside_the_matching_house(self):
        entrances = [row for row in self.records if row['category'] == 'entrance']
        self.assertEqual(len(entrances), 1)
        entrance = entrances[0]
        self.assertEqual(entrance['address'], 'улица Катерников, 8 к1')
        self.assertEqual(entrance['entrance'], 'Подъезд 2')
        self.assertLess(Point(entrance['approaches'][0][0], entrance['approaches'][0][2]).distance(Point(21, 35)), 4)

    def test_bus_platform_wins_over_the_roadside_stop_position(self):
        stops = [row for row in self.records if row['category'] == 'stop']
        self.assertEqual(len(stops), 1)
        self.assertLess(stops[0]['approaches'][0][2], 39)

    def test_bus_platform_retains_the_short_spoken_stop_name(self):
        stop = next(row for row in self.records if row['category'] == 'stop')
        self.assertIn('Остановка Катерников', stop['aliases'])

    def test_in_bounds_location_is_known_without_a_walk_route(self):
        rows, _ = self.bake(self.extract, self.world, [])
        stores = [row for row in rows if row['category'] == 'supermarket']
        self.assertEqual(len(stores), 2)
        self.assertTrue(all(row['access'] and row['approaches'] == [] for row in stores))

    def test_official_floor_reuses_public_approach_and_keeps_original_store_id(self):
        from bake_npc_places import merge_mall_directory

        store = {'id': 'n9000', 'name': 'Colin’s', 'category': 'clothing', 'site': 'w168301122',
                 'aliases': ['Колинс', 'Магазин одежды'], 'approaches': [[38.991, 0., 471.563, 0.]]}
        elsewhere = store | {'id': 'n9001', 'site': 'w100'}
        gallery = {'id': 'game-plaza-gallery', 'name': 'Галерея Плазы', 'category': 'gallery',
                   'site': 'w168301122', 'level': 2, 'approaches': [[-48.085, 5.1, 425.95, 0.]]}
        directory = [{'name': 'COLIN’S', 'level': 2, 'category': 'clothing'},
                     {'name': 'Банкомат', 'level': -1, 'category': 'atm'}]
        rows = merge_mall_directory([store, elsewhere, gallery], directory, 'w168301122',
                                    'Петергофское шоссе, 51', store['approaches'])
        match = [row for row in rows if row['id'] == 'n9000']
        self.assertEqual(len(match), 1)
        self.assertEqual(match[0]['level'], 2)
        self.assertEqual(match[0]['approaches'], gallery['approaches'])
        self.assertEqual(match[0]['address'], 'Петергофское шоссе, 51А')
        self.assertEqual(match[0]['addressAliases'], ['Петергофское шоссе, 51'])
        self.assertIn('Колинс', match[0]['aliases'])
        self.assertIn(elsewhere, rows)
        atm = next(row for row in rows if row['category'] == 'atm')
        self.assertEqual(atm['approaches'], store['approaches'])
        self.assertEqual(atm['level'], -1)


if __name__ == '__main__':
    unittest.main()
