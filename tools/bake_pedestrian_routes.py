"""Clip mapped footways to the game's pedestrian space and write NPR1 routes."""
import argparse
import gzip
import json
from pathlib import Path
import struct
from xml.etree import ElementTree

from shapely.geometry import Polygon
from shapely.ops import substring, unary_union

import outer_district


WALKING = {'footway', 'path', 'pedestrian'}
MIN_LENGTH, MAX_LENGTH = 7., 36.
# The controller may drift .44 m away from the centreline when turning.
# Add its .30 m collision radius plus .11 m to the roadway half width.
ROAD_MARGIN = .85


def local(lon, lat):
    return (lon - 30.145) * 55995., (59.853 - lat) * 111410.


def pedestrian(tags):
    use = tags.get('highway')
    if use not in WALKING and not (use == 'cycleway' and tags.get('foot') in ('yes', 'designated')):
        return False
    return (tags.get('indoor') not in ('yes', 'corridor') and tags.get('foot') != 'no'
            and tags.get('access') not in ('private', 'no', 'customers')
            and tags.get('footway') != 'crossing' and tags.get('service') != 'driveway')


def polygons(rows):
    for rings in rows:
        polygon = Polygon(rings[0], rings[1:]).buffer(0)
        if not polygon.is_empty:
            yield polygon


def lines(geometry):
    if geometry.geom_type == 'LineString' and not geometry.is_empty:
        yield geometry
    else:
        for part in getattr(geometry, 'geoms', ()):
            yield from lines(part)


def routes(osm, world):
    with gzip.open(osm, 'rb') as stream:
        xml = ElementTree.parse(stream)
    boundary = Polygon(world['play'])
    _, roads, _ = outer_district.read_features(xml, local, boundary)
    roadway = unary_union([outer_district._corridor(line, width + 2 * ROAD_MARGIN)
                           for tags, line, width, _ in roads if tags['highway'] not in outer_district.FOOTWAYS])
    barriers = unary_union([*polygons(world['obstacles']), *polygons(p for p, *_ in world['raised'])])
    walkable = boundary.buffer(-.75).difference(roadway).difference(barriers.buffer(.48))
    result = []
    for tags, line, _, osm_id in roads:
        if not pedestrian(tags):
            continue
        for section in lines(line.intersection(walkable)):
            length = section.length
            if length < MIN_LENGTH or section.is_ring:
                continue
            count = max(1, int(length / MAX_LENGTH + .85))
            for i in range(count):
                piece = substring(section, length * i / count, length * (i + 1) / count)
                points = list(piece.coords)
                if len(points) < 2 or len(points) > 64:
                    continue
                result.append((osm_id, [[round(x, 4), round(z, 4)] for x, z in points]))
    return result


def write_pack(output, selected):
    if not 1 <= len(selected) <= 2048:
        raise ValueError(f'Unexpected number of footways: {len(selected)}')
    with output.open('wb') as stream:
        stream.write(struct.pack('>4sH', b'NPR1', len(selected)))
        for _, points in selected:
            stream.write(bytes([len(points)]))
            for x, z in points:
                stream.write(struct.pack('>ff', x, z))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--osm', type=Path, required=True)
    parser.add_argument('--world', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--audit', type=Path)
    args = parser.parse_args()
    selected = routes(args.osm, json.loads(args.world.read_text()))
    write_pack(args.output, selected)
    if args.audit:
        args.audit.write_text(json.dumps(selected, ensure_ascii=False, separators=(',', ':')) + '\n')
    print(f'{args.output}: {len(selected)} walking routes, {args.output.stat().st_size} bytes')


if __name__ == '__main__':
    main()
