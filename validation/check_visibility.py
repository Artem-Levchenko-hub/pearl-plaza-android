"""Verify every culling box against its indexed vertices in the packaged Android scene."""
from pathlib import Path
import struct
import sys
import zipfile
import numpy as np


def validate(packed, ranges):
    assert packed[:4] == b"PMI1" and ranges[:4] == b"PVR1"
    batches, = struct.unpack_from("<I", packed, 4)
    assert struct.unpack_from(">I", ranges, 4)[0] == batches
    off = at = 8
    split = leaves = triangles = 0
    vertex = np.dtype([("xyz", "<f4", 3), ("uv", "<f4", 2), ("rgba", "u1", 4)])
    for _ in range(batches):
        vertices, indices = struct.unpack_from("<II", packed, off+24)
        expected, groups = struct.unpack_from(">II", ranges, at)
        assert expected == indices and 0 <= groups <= indices // 3
        at += 8
        off += 32
        table = np.frombuffer(packed, vertex, vertices, off)
        off += vertices * vertex.itemsize
        order = np.frombuffer(packed, "<u2", indices, off)
        off += indices * 2
        triangles += indices // 3
        if not groups:
            continue
        split += 1
        leaves += groups
        first = 0
        for _ in range(groups):
            end, *bounds = struct.unpack_from(">I6f", ranges, at)
            at += 28
            assert first < end <= indices and (end - first) % 3 == 0
            points = table[order[first:end]]
            xyz = points["xyz"]
            assert np.all(np.isfinite(bounds))
            assert np.all(xyz.min(0) >= bounds[:3]) and np.all(xyz.max(0) <= bounds[3:])
            for material, pad in ((25, .018), (37, 1.65)):
                selected = xyz[points["rgba"][:,3] == material]
                if len(selected):
                    assert np.all(selected.min(0) - pad >= bounds[:3])
                    assert np.all(selected.max(0) + pad <= bounds[3:])
            first = end
        assert first == indices
    assert off == len(packed) and at == len(ranges)
    print(f"Visibility OK: {triangles:,} triangles, {split}/{batches} subdivided batches, {leaves} bounded ranges.")


if __name__ == "__main__":
    path = Path(sys.argv[1])
    if path.is_dir():
        validate((path/"world.pmesh").read_bytes(), (path/"world.visibility").read_bytes())
    else:
        with zipfile.ZipFile(path) as apk:
            validate(apk.read("assets/world.pmesh"), apk.read("assets/world.visibility"))
