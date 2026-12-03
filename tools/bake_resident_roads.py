"""Bake OSM road axes, directions, widths and roadside stop eligibility into NDR1."""

import argparse
from collections import Counter
import gzip
import json
import math
from pathlib import Path
import struct
from xml.etree import ElementTree

from shapely.geometry import LineString, Polygon

from bake_pedestrian_routes import local
from outer_district import MAJOR, _components, read_features


LOCAL_ROADS = frozenset(('service', 'residential', 'living_street', 'unclassified'))
MAX_SEGMENT_LENGTH = 24.0
SIMPLIFY_TOLERANCE = 0.40
FORWARD, BACKWARD, STOP = 1, 2, 4


def permissions(tags):
    """Retain motor access and the mapped road direction."""
    if tags['highway'] not in LOCAL_ROADS | MAJOR:
        return 0
    access = tags.get('motorcar', tags.get('motor_vehicle', tags.get('vehicle', tags.get('access'))))
    if access in ('no', 'private', 'delivery', 'agricultural', 'forestry'):
        return 0
    if tags.get('location') == 'underground' or tags.get('indoor') == 'yes':
        return 0
    direction = tags.get('oneway')
    if direction in ('-1', 'reverse'):
        result = BACKWARD
    elif direction in ('yes', '1', 'true') or direction is None and tags.get('junction') == 'roundabout':
        result = FORWARD
    else:
        result = FORWARD | BACKWARD
    if tags['highway'] in LOCAL_ROADS and tags.get('junction') != 'roundabout':
        result |= STOP
    return result


def section_coordinates(line, nodes):
    points = list(line.coords)
    start = 0
    for end, point in enumerate(points[1:], 1):
        if end != len(points) - 1 and nodes[point] <= 1:
            continue
        chain = LineString(points[start:end + 1]).simplify(SIMPLIFY_TOLERANCE)
        yield from zip(chain.coords, list(chain.coords)[1:])
        start = end


def build(osm, world):
    with gzip.open(osm, 'rb') as stream:
        xml = ElementTree.parse(stream)
    boundary = Polygon(world['play'])
    _, roads, _ = read_features(xml, local, boundary)
    interior = boundary.buffer(-2.8)
    sections = []
    for tags, axis, width, _ in roads:
        flags = permissions(tags)
        if not flags or width < 2.7:
            continue
        for part in _components(axis.intersection(interior), 'LineString'):
            if axis.project(part.interpolate(0.)) > axis.project(part.interpolate(1., normalized=True)):
                part = part.reverse()
            sections.append((part, round(width * 100), flags))

    shared = Counter(point for line, _, _ in sections for point in line.coords)
    nodes, links = {}, {}
    for line, width_cm, flags in sections:
        for a, b in section_coordinates(line, shared):
            splits = max(1, math.ceil(math.dist(a, b) / MAX_SEGMENT_LENGTH))
            for index in range(splits + 1):
                t = index / splits
                point = tuple(round(a[i] + t * (b[i] - a[i]), 4) for i in range(2))
                current = nodes.setdefault(point, len(nodes))
                if index and current != previous:
                    if previous < current:
                        key, direction = (previous, current), flags
                    else:
                        key = (current, previous)
                        direction = flags & STOP | (flags & FORWARD) << 1 | (flags & BACKWARD) >> 1
                    old_width, old_direction = links.get(key, (0, 0))
                    links[key] = max(width_cm, old_width), direction | old_direction
                previous = current
    return nodes, links


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--osm', type=Path, default=Path('tools/sector.osm.gz'))
    parser.add_argument('--world', type=Path, default=Path('app/src/main/assets/world.json'))
    parser.add_argument('--output', type=Path, default=Path('app/src/main/assets/resident-roads.bin'))
    args = parser.parse_args()
    nodes, links = build(args.osm, json.loads(args.world.read_text(encoding='utf-8')))
    if not (1 <= len(nodes) <= 8000 and 1 <= len(links) <= 12000):
        raise ValueError(f'Invalid road graph size: {len(nodes)} nodes, {len(links)} links')
    with args.output.open('wb') as stream:
        stream.write(struct.pack('>4sHH', b'NDR1', len(nodes), len(links)))
        for x, z in nodes:
            stream.write(struct.pack('>ff', x, z))
        for (a, b), (width, flags) in links.items():
            stream.write(struct.pack('>HHHB', a, b, width, flags))
    print(f'{args.output}: {len(nodes)} road nodes and {len(links)} links ({args.output.stat().st_size} bytes)')


if __name__ == '__main__':
    main()
