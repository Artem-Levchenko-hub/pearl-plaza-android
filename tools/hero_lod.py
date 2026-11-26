"""Bake a shadow mesh with identical triangles and shared vertices across UV and normal seams."""
import argparse
from pathlib import Path
import struct

import numpy as np


def build_lod(source, output=None):
    source = Path(source)
    output = Path(output) if output else source.with_name(source.stem + '-lod.bin')
    if source.resolve() == output.resolve():
        raise ValueError('Shadow output must be separate from the visible mesh')
    data = bytearray(source.read_bytes())
    batch_count, = struct.unpack_from('<I', data)
    offset = 4
    for _ in range(batch_count):
        _, _, _, _, _, _, count = struct.unpack_from('<6fI', data, offset)
        offset += 28
        if count % 3 or offset + count * 24 > len(data):
            raise ValueError('Invalid hero triangle batch')
        vertices = np.frombuffer(data, dtype=np.uint8, count=count * 24, offset=offset).reshape(-1, 24)
        if np.any(vertices[:, 23] < 40):
            raise ValueError('The hero shadow pass requires skinned character vertices')
        # The shadow branch reads xyz and the alpha material/bone ID. Making the
        # unused attributes constant lets PackMeshes share coincident seam vertices.
        vertices[:, 12:20] = 0
        vertices[:, 20:23] = 128
        offset += count * 24
    if offset != len(data):
        raise ValueError('Trailing hero mesh data')
    output.write_bytes(data)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', nargs='?', type=Path,
                        default=Path(__file__).resolve().parents[1] / 'app/src/main/assets/hero.bin')
    parser.add_argument('--output', type=Path)
    args = parser.parse_args()
    build_lod(args.source, args.output)
