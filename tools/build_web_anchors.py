"""Bake web attachment points from the packaged city mesh and collision footprints."""

import argparse
from bisect import bisect_left
import json
import math
from pathlib import Path
import struct

import numpy as np
from shapely import STRtree, box, contains_xy, make_valid, prepare, union_all
from shapely.geometry import Polygon


ASSETS = Path(__file__).resolve().parents[1] / 'app/src/main/assets'
BATCH = struct.Struct('<6fI')
VERTEX = np.dtype([('xyz', '<f4', 3), ('uv', '<f4', 2), ('color', 'u1', 4)])
WALL_MATERIALS = (0, 2, 3, 4, 7, 9, 12, 13, 14, 16, 18, 19, 20, 28, 34, 35, 36)
FOLIAGE_MATERIALS = (10, 25, 33)
MIN_HEIGHT = 5.8
OFFSET = .10


def triangle_batches(path):
    """Read one original unindexed world.bin batch at a time."""
    with path.open('rb') as mesh:
        batches, = struct.unpack('<I', mesh.read(4))
        first = 0
        for _ in range(batches):
            *bounds, count = BATCH.unpack(mesh.read(BATCH.size))
            if count % 3:
                raise ValueError('Invalid triangle batch in world.bin')
            data = mesh.read(count * VERTEX.itemsize)
            yield first, bounds, np.frombuffer(data, VERTEX, count=count).reshape(-1, 3)
            first += count
        if mesh.read(1):
            raise ValueError('Unexpected data after world.bin batches')


def footprint(rings):
    return make_valid(Polygon(rings[0], rings[1:]))


def building_footprints(world):
    # Unlimited obstacles include water, tree trunks and narrow street fixtures.
    trees = {index for kind, ids, *_ in world['breakables'] if kind == 'tree' for index in ids}
    water = world['water']
    wet = union_all([footprint(rings) for rings in water['areas']]
                    + [footprint([ring]) for ring in water['shoreGuards']])
    buildings = [footprint([world['mall']])]
    for index, rings in enumerate(world['obstacles']):
        if index in trees:
            continue
        shape = footprint(rings)
        if shape.area >= 12 and shape.buffer(-.42).area >= 6 and not wet.covers(shape.representative_point()):
            buildings.append(shape)
    result = union_all(buildings)
    prepare(result)
    return result


def sample_triangle(triangle, nx, nz, spacing, lift_spacing):
    # Take vertical sections through the real triangle. Interpolation stays inside
    # the triangle even where a storefront or arch has cut away part of a wall.
    stations = triangle[:, 0] * nz - triangle[:, 2] * nx
    left, right = stations.min(), stations.max()
    count = max(1, math.ceil((right - left) / spacing))
    for index in range(count):
        station = left + (right - left) * (index + .5) / count
        section = []
        for a, b in ((0, 1), (1, 2), (2, 0)):
            if min(stations[a], stations[b]) <= station < max(stations[a], stations[b]):
                fraction = (station - stations[a]) / (stations[b] - stations[a])
                section.append(triangle[a] + fraction * (triangle[b] - triangle[a]))
        bottom, top = sorted(section, key=lambda point: point[1])
        if top[1] - max(bottom[1], MIN_HEIGHT) < .25:
            continue
        levels = max(1, math.ceil((top[1] - bottom[1]) / lift_spacing))
        for level in range(levels):
            point = bottom + (top - bottom) * ((level + .71) / levels)
            if point[1] >= MIN_HEIGHT:
                yield (*point, nx, nz)


def clear_approaches(mesh_path, anchors):
    if not anchors:
        return anchors
    rows = np.array(anchors)
    points = rows[:, :3]
    normals = np.column_stack((rows[:, 3], np.zeros(len(rows)), rows[:, 4]))
    reach = 2.
    exterior = points + reach * normals
    lo, hi = np.minimum(points, exterior), np.maximum(points, exterior)
    index = STRtree(box(lo[:, 0] - .001, lo[:, 2] - .001, hi[:, 0] + .001, hi[:, 2] + .001))
    blocked = np.zeros(len(rows), dtype=bool)
    # Some decorative walls project in front of their main wall. Reject points
    # immediately behind them, even when both meshes match the same footprint.
    for _, bounds, batch in triangle_batches(mesh_path):
        if bounds[4] < MIN_HEIGHT:
            continue
        triangles = batch['xyz']
        lo, hi = triangles.min(axis=1), triangles.max(axis=1)
        candidates = np.flatnonzero((hi[:, 1] >= MIN_HEIGHT)
                                    & ~np.isin(batch['color'][:, 0, 3], FOLIAGE_MATERIALS))
        i, j = index.query(box(lo[candidates, 0] - .001, lo[candidates, 2] - .001,
                               hi[candidates, 0] + .001, hi[candidates, 2] + .001))
        faces = candidates[i]
        possible = (~blocked[j] & (points[j, 1] >= lo[faces, 1] - .001)
                    & (points[j, 1] <= hi[faces, 1] + .001))
        a, b, c = np.moveaxis(triangles[faces[possible]], 1, 0)
        ids = j[possible]
        ab, ac = b - a, c - a
        # Vectorized segment/triangle intersection after the X/Z and Y filters.
        p = np.cross(normals[ids], ac)
        det = (ab * p).sum(axis=1)
        valid = abs(det) > 1e-7
        inverse = 1. / np.where(valid, det, 1.)
        offset = points[ids] - a
        q = np.cross(offset, ab)
        u = (offset * p).sum(axis=1) * inverse
        v = (normals[ids] * q).sum(axis=1) * inverse
        t = (ac * q).sum(axis=1) * inverse
        hit = valid & (u >= -.001) & (v >= -.001) & (u + v <= 1.001) & (t > .001) & (t < reach)
        blocked[ids[hit]] = True
    return [row for row, hidden in zip(anchors, blocked) if not hidden]


def web_anchors(mesh_path, world):
    buildings = building_footprints(world)
    play = Polygon(world['play'])
    prepare(play)
    broken_ranges = sorted(tuple(span) for item in world['breakables'] for span in item[-1])
    broken_ends = [end for _, end in broken_ranges]
    saved = {}
    for first, bounds, batch in triangle_batches(mesh_path):
        if bounds[4] < MIN_HEIGHT:
            continue
        triangles = batch['xyz']
        normals = np.cross(triangles[:, 1] - triangles[:, 0], triangles[:, 2] - triangles[:, 0])
        horizontal = np.hypot(normals[:, 0], normals[:, 2])
        y = triangles[:, :, 1]
        eligible = ((horizontal >= 1.4) & (abs(normals[:, 1]) <= horizontal * .045)
                    & (y.max(axis=1) > MIN_HEIGHT) & (np.ptp(y, axis=1) >= .75)
                    & np.isin(batch['color'][:, 0, 3], WALL_MATERIALS))
        last = first + len(batch) * 3
        for i in range(bisect_left(broken_ends, first + 1), len(broken_ranges)):
            start, end = broken_ranges[i]
            if start >= last:
                break
            eligible[(max(start, first) - first) // 3:(min(end, last) - first) // 3] = False
        samples = []
        for triangle, normal, length in zip(triangles[eligible], normals[eligible], horizontal[eligible]):
            nx, nz = normal[[0, 2]] / length
            # Denser sampling keeps both recessed north-bay cheeks usable from
            # the food court and the north promenade.
            lookout = (-84 < triangle[0, 0] < -17 and 370 < triangle[0, 2] < 380)
            samples.extend((*point, lookout) for point in sample_triangle(
                triangle.astype(np.float64), nx, nz, 2.2 if lookout else 9., 3.2 if lookout else 20.))
        if not samples:
            continue
        xyz = np.array(samples)
        x, _, z, nx, nz, _ = xyz.T
        # Winding varies across bake modules. Probe both sides against the
        # footprint to find the normal facing the street or courtyard.
        for side in (1, -1):
            dx, dz = side * nx, side * nz
            eligible = (contains_xy(buildings, x - .9 * dx, z - .9 * dz)
                        & ~contains_xy(buildings, x + .22 * dx, z + .22 * dz)
                        & contains_xy(play, x + OFFSET * dx, z + OFFSET * dz))
            for px, py, pz, nx_, nz_, lookout in xyz[eligible]:
                sx, sz = float(side * nx_), float(side * nz_)
                xz_cell, y_cell = (2.8, 3.2) if lookout else (9., 20.)
                heading = round(math.atan2(sz, sx) * 4 / math.pi) % 8
                key = (math.floor(px / xz_cell), math.floor(pz / xz_cell),
                       math.floor(py / y_cell), heading, bool(lookout))
                if key not in saved or py > saved[key][1]:
                    saved[key] = (px + OFFSET * sx, py, pz + OFFSET * sz, sx, sz)
    anchors = sorted({tuple(round(float(value), 3 if i < 3 else 5) + 0. for i, value in enumerate(row))
                      for row in saved.values()})
    return clear_approaches(mesh_path, anchors)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--assets', type=Path, default=ASSETS)
    parser.add_argument('--output', type=Path, default=ASSETS / 'web-anchors.json')
    args = parser.parse_args()
    world = json.loads((args.assets / 'world.json').read_text(encoding='utf-8'))
    anchors = web_anchors(args.assets / 'world.bin', world)
    with args.output.open('w', encoding='utf-8', newline='\n') as out:
        out.write('[\n' + ',\n'.join(json.dumps(row, separators=(',', ':')) for row in anchors) + '\n]\n')
    print(f'{args.output.name}: {len(anchors):,} facade points, {args.output.stat().st_size:,} bytes')


if __name__ == '__main__':
    main()
