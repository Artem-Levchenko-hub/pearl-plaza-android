"""Verify the full district boundary, map origin, pixels and mapped crossings.

Run after the scene bake, using the same Python dependencies as tools/bake.py:
    python validation/check_district_map.py tools/sector.osm.gz
This regenerates only a temporary comparison image; bundled assets stay intact.
"""
import ast
import gzip
from itertools import accumulate
import json
import math
from pathlib import Path
import sys
import tempfile
import xml.etree.ElementTree as ET

from PIL import Image, ImageChops
from shapely.geometry import Polygon
from shapely.ops import unary_union

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'app/src/main/assets'
sys.path.insert(0, str(ROOT / 'tools'))
import district_map
import outer_district

# The original eight ruler vertices are deliberately independent of the bake.
DELTAS = [(30.137427, 59.856071), (.016010, .003742), (.005850, -.003358),
          (.000300, -.009275), (-.026848, .000633), (-.000671, .004348),
          (.005286, .002321), (-.000033, .001375)]


def local(lon, lat):
    return (lon - 30.145) * 55995., (59.853 - lat) * 111410.


def main():
    tree = ast.parse((ROOT / 'tools/bake.py').read_text(encoding='utf-8'))
    saved = next(ast.literal_eval(node.value) for node in tree.body
                 if isinstance(node, ast.Assign) and getattr(node.targets[0], 'id', '') == 'deltas')
    assert saved == DELTAS, 'Bake no longer uses the original eight ruler vertices'
    outline = [local(lon, lat) for lon, lat in zip(accumulate(d[0] for d in DELTAS),
                                                accumulate(d[1] for d in DELTAS))]
    boundary = Polygon(outline)
    world = json.loads((ASSETS / 'world.json').read_text(encoding='utf-8'))
    assert len(world['play']) == 9, 'Expected eight original vertices and closed final edge'
    for index, (actual, expected) in enumerate(zip(world['play'], [*outline, outline[0]])):
        assert math.dist(actual, expected) < .00001, f'World boundary vertex {index} moved'
    assert 1_625_242 < boundary.area < 1_625_244

    origin = json.loads((ASSETS / 'district.json').read_text(encoding='utf-8'))['origin']
    left, top, right, bottom = boundary.bounds
    expected_origin = [math.floor(left) - 12, math.floor(top) - 12]
    expected_size = (math.ceil(right) + 12 - expected_origin[0] + 1,
                     math.ceil(bottom) + 12 - expected_origin[1] + 1)
    assert origin == expected_origin, f'Map origin {origin} differs from {expected_origin}'
    actual_map = Image.open(ASSETS / 'district.png').convert('RGB')
    assert actual_map.size == expected_size, f'Map size {actual_map.size} differs from {expected_size}'

    source = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / 'tools/sector.osm.gz'
    if not source.exists() and len(sys.argv) == 1:
        source = ROOT.parent / 'sector.osm'
    with (gzip.open if source.suffix == '.gz' else open)(source, 'rb') as stream:
        xml = ET.parse(stream)
    features = outer_district.read_features(xml, local, boundary)
    with tempfile.TemporaryDirectory(prefix='pearl-map-check-') as folder:
        district_map.render_full(Path(folder), xml, local, boundary, features)
        expected = Image.open(Path(folder) / 'district.png').convert('RGB')
        assert ImageChops.difference(actual_map, expected).getbbox() is None, \
            'Bundled district.png differs from the current source geometry'

    def color_at(point):
        return actual_map.getpixel((round(point.x - origin[0]), round(point.y - origin[1])))

    areas, roads, _ = features
    water, decks = outer_district.water_mask(areas, roads, boundary)
    dry_decks = decks.buffer(-1)
    bridges = list(outer_district._components(dry_decks, 'Polygon'))
    assert len(bridges) >= 6, 'Missing mapped bridge openings'
    for bridge in bridges:
        assert color_at(bridge.representative_point()) == district_map.BRIDGE, \
            f'Map lost a bridge at {bridge.centroid.coords[0]}'
    buildings = unary_union([p for tags, p, _ in areas
                             if tags.get('building') not in (None, 'no', 'roof')
                             and tags.get('location') != 'underground'])
    open_water = water.difference(decks.buffer(2)).difference(buildings.buffer(2)).buffer(-1)
    wet_areas = [p for p in outer_district._components(open_water, 'Polygon') if p.area > 100]
    assert len(wet_areas) >= 3, 'Missing river or canal map footprints'
    for wet in wet_areas:
        assert color_at(wet.representative_point()) == district_map.WATER, \
            f'Map water differs at {wet.centroid.coords[0]}'
    colors = dict((color, count) for count, color in actual_map.getcolors(actual_map.width * actual_map.height))
    assert colors.get(district_map.GRASS, 0) > 1000, 'Grass footstep sampling color missing'
    print(f'District map passed: {boundary.area / 1_000_000:.6f} km2, '
          f'{actual_map.width} x {actual_map.height} pixels, origin {origin}, '
          f'{len(bridges)} bridge footprints, {len(wet_areas)} water footprints.')


if __name__ == '__main__':
    main()
