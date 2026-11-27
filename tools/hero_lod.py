"""Bake a lower-detail skinned mesh for the character's 256-pixel shadow map."""
import argparse
from pathlib import Path
import struct

import numpy as np


VERTEX = np.dtype([('position', '<f4', (3,)), ('uv', '<f4', (2,)), ('color', 'u1', (4,))])
SHADOW_CELL_METRES = .012


def locked_vertices(batches):
    sizes = [len(batch) for batch in batches]
    positions = np.concatenate([batch['position'] for batch in batches])
    kinds = np.concatenate([batch['color'][:, 3] for batch in batches])
    if not np.isfinite(positions).all() or np.any(kinds < 40):
        raise ValueError('The hero shadow pass requires finite skinned character vertices')

    # Keep the exact positions of vertices shared by deformation groups or
    # raw batches. Otherwise separate representatives can open a visible seam.
    unique_positions, welded = np.unique(positions, axis=0, return_inverse=True)
    welded = welded.reshape(-1)
    count = len(unique_positions)
    low_kind = np.full(count, 255, dtype=np.uint8)
    high_kind = np.zeros(count, dtype=np.uint8)
    np.minimum.at(low_kind, welded, kinds)
    np.maximum.at(high_kind, welded, kinds)
    seam = low_kind != high_kind
    if len(batches) > 1:
        batch_ids = np.repeat(np.arange(len(batches), dtype=np.int32), sizes)
        low_batch = np.full(count, len(batches), dtype=np.int32)
        high_batch = np.zeros(count, dtype=np.int32)
        np.minimum.at(low_batch, welded, batch_ids)
        np.maximum.at(high_batch, welded, batch_ids)
        seam |= low_batch != high_batch
    return np.split(np.where(seam[welded], welded, -1), np.cumsum(sizes)[:-1])


def shadow_batch(vertices, pinned, cell_size):
    positions = vertices['position']
    kinds = vertices['color'][:, 3]
    max_coordinate = float(np.max(np.abs(positions)))
    if max_coordinate / cell_size >= np.iinfo(np.int32).max - 1:
        raise ValueError('Shadow cell size is too small for the mesh coordinates')
    cells = np.rint(positions.astype(np.float64) / cell_size).astype(np.int32)
    keys = np.column_stack((cells, kinds, pinned))
    _, groups = np.unique(keys, axis=0, return_inverse=True)
    groups = groups.reshape(-1)
    cell_error = np.sum((positions - cells * cell_size) ** 2, axis=1)
    ordered = np.lexsort((cell_error, groups))
    first_in_group = np.r_[True, groups[ordered][1:] != groups[ordered][:-1]]
    representatives = ordered[first_in_group]

    faces = groups.reshape(-1, 3)
    a, b, c = faces.T
    faces = faces[(a != b) & (a != c) & (b != c)]
    if len(faces):
        lod = vertices[representatives[faces].reshape(-1)]
    else:
        lod = vertices.copy()

    # PackMeshes can share UV and normal seams in this pass. A vertex still
    # carries its original deformation group in alpha.
    lod['uv'] = 0
    lod['color'][:, :3] = 128
    return lod


def build_lod(source, output=None, cell_size=SHADOW_CELL_METRES):
    source = Path(source)
    output = Path(output) if output else source.with_name(source.stem + '-lod.bin')
    if source.resolve() == output.resolve():
        raise ValueError('Shadow output must be separate from the visible mesh')
    if not np.isfinite(cell_size) or cell_size <= 0:
        raise ValueError('Shadow cell size must be finite and positive')

    data = source.read_bytes()
    if len(data) < 4:
        raise ValueError('Invalid hero mesh header')
    batch_count, = struct.unpack_from('<I', data)
    offset = 4
    batches = []
    for _ in range(batch_count):
        if offset + 28 > len(data):
            raise ValueError('Truncated hero batch header')
        *bounds, count = struct.unpack_from('<6fI', data, offset)
        offset += 28
        end = offset + count * VERTEX.itemsize
        if count % 3 or count == 0 or end > len(data):
            raise ValueError('Invalid hero triangle batch')

        vertices = np.frombuffer(data, dtype=VERTEX, count=count, offset=offset)
        batches.append((bounds, vertices))
        offset = end
    if offset != len(data):
        raise ValueError('Trailing hero mesh data')

    result = bytearray(data[:4])
    pins = locked_vertices([vertices for _, vertices in batches]) if batches else ()
    for (bounds, vertices), pinned in zip(batches, pins):
        lod = shadow_batch(vertices, pinned, cell_size)
        result += struct.pack('<6fI', *bounds, len(lod))
        result += lod.tobytes()
    output.write_bytes(result)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', nargs='?', type=Path,
                        default=Path(__file__).resolve().parents[1] / 'app/src/main/assets/hero.bin')
    parser.add_argument('--output', type=Path)
    parser.add_argument('--cell-size', type=float, default=SHADOW_CELL_METRES)
    args = parser.parse_args()
    build_lod(args.source, args.output, args.cell_size)
