#!/usr/bin/env python3
"""Bake the cinematic Seryoga mesh into the live NPC renderer's binary format."""
import argparse
from pathlib import Path
import struct
import sys

sys.path.insert(0, str(Path(__file__).resolve().with_name('birthday_films')))
from artem_cloth import VERTEX
from seryoga_model import build_seryoga


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('output', type=Path, help='Destination seryoga-actor.bin')
    args = parser.parse_args()
    vertices, indices, (index_count, offset) = build_seryoga(b'', b'')
    vertex_count = len(vertices) // VERTEX.itemsize
    if offset or len(indices) != index_count * 2 or index_count % 3:
        raise ValueError('Seryoga must have a single indexed triangle range')
    args.output.write_bytes(struct.pack('<4sII', b'SER1', vertex_count, index_count) + vertices + indices)
    print(f'{args.output.name}: {vertex_count} vertices, {index_count // 3} triangles')


if __name__ == '__main__':
    main()
