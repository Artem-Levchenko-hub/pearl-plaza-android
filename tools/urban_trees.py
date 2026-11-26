"""Bake street ash and aspen meshes exported from the open EZ-Tree models."""
import gzip
import json
import math
from functools import lru_cache
from pathlib import Path

import numpy as np
from PIL import Image


SOURCES = Path(__file__).resolve().parent / 'trees'
ASSETS = SOURCES.parents[1] / 'app/src/main/assets'
VERTEX = np.dtype([('position', '<f4', (3,)), ('uv', '<f4', (2,)), ('color', 'u1', (4,))])


def build_atlas(path):
    """The original 1024-square tree, shrub and grass atlas occupies the left half."""
    with Image.open(path) as existing:
        original = existing.crop((0, 0, 1024, 1024)).convert('RGBA')
    image = Image.new('RGBA', (2048, 1024))
    image.paste(original)
    for species, x, bark in [('ash', 1024, 'Bark001'), ('aspen', 1536, 'Bark002')]:
        sprig = Image.open(SOURCES / 'textures' / (species + '.png')).convert('RGBA')
        if species == 'aspen':
            # The original source photographed this sprig in autumn. Its
            # luminance preserves veins and folds through the summer recolour.
            pixels = np.array(sprig)
            rg = pixels[:, :, :2].astype(float)
            value = .43 * rg[:, :, 0] + .57 * rg[:, :, 1]
            pixels[:, :, :3] = np.clip(value[:, :, None] * [.52, .72, .33], 0, 255)
            sprig = Image.fromarray(pixels)
        sprig = sprig.resize((506, 506), Image.Resampling.LANCZOS)
        image.paste(sprig, (x + 3, 3))
        tile = Image.open(SOURCES / 'textures' / (bark + '.jpg')).convert('RGBA')
        image.paste(tile.resize((512, 512), Image.Resampling.LANCZOS), (x, 512))
    image.save(path, optimize=True)


@lru_cache(maxsize=1)
def _models():
    with gzip.open(SOURCES / 'models.json.gz', 'rt', encoding='utf8') as source:
        models = json.load(source)
    converted = {}
    for name, model in models.items():
        parts = []
        for part in ('branches', 'leaves'):
            data = model[part]
            index = np.array(data['index'], dtype=np.int32)
            points = np.asarray(data['position'], dtype='f').reshape(-1, 3)
            normals = np.asarray(data['normal'], dtype='f').reshape(-1, 3)
            uv = np.asarray(data['uv'], dtype='f').reshape(-1, 2)
            parts.append((points, normals, uv, index))
        # A common tree height lets the environment consistently place trees
        # on a site even though EZ-Tree presets grow in their own model units.
        height = max(points[:, 1].max() for points, _, _, _ in parts)
        converted[name] = [(points / height, normals, uv, index)
                           for points, normals, uv, index in parts]
    return converted


def place(mesh, x, z, height, angle, distance, raised=0.0):
    """Higher detail within 12 m of the walkable zone, lighter crowns out to 42 m."""
    species = 'ash' if (round(x * 13) + round(z * 19)) % 5 < 3 else 'aspen'
    detail = 'near' if distance <= 12 else 'middle'
    model = _models()[species + '_' + detail]
    # A rigid model rests on one terrain sample, including on sloping banks.
    y = raised + (mesh.drape(x, z, 33) if mesh.drape else 0)
    sin, cos = math.sin(angle), math.cos(angle)
    key = (math.floor(x / mesh.cell), math.floor(z / mesh.cell)) if mesh.tiled else (0, 0)
    atlas_x = 1024 if species == 'ash' else 1536
    for part, (points, normals, uv, index) in enumerate(model):
        pos = points * height
        world = np.column_stack((x + pos[:, 0] * cos - pos[:, 2] * sin,
                                 y + pos[:, 1],
                                 z + pos[:, 0] * sin + pos[:, 2] * cos))
        tex = np.empty_like(uv)
        tex[:, 0] = (atlas_x + 3.5 + 505 * uv[:, 0]) / 2048
        tex[:, 1] = (3.5 + 505 * (1 - uv[:, 1]) + (0 if part else 512)) / 1024
        if part:
            # Full-sphere canopy lighting avoids dark seams between crossed
            # sprigs. Interior and lower leaves receive less open-sky light.
            outward = np.column_stack((world[:, 0] - x, pos[:, 1] - .64 * height, world[:, 2] - z))
            radius = np.linalg.norm(outward, axis=1)
            facing = outward @ [-.48, .65, .38] / np.maximum(radius, .1)
            shade = np.clip(.80 + .14 * facing + .23 * radius / height, .63, 1.02)
            base = [250, 251, 245]
        else:
            nx = normals[:, 0] * cos - normals[:, 2] * sin
            nz = normals[:, 0] * sin + normals[:, 2] * cos
            facing = -.48 * nx + .77 * normals[:, 1] + .36 * nz
            shade = .76 + .23 * np.maximum(0, facing)
            base = [235, 235, 229]
        vertices = np.empty(len(index), dtype=VERTEX)
        vertices['position'] = world[index]
        vertices['uv'] = tex[index]
        vertices['color'][:, :3] = np.clip(shade[index, None] * base, 0, 255)
        vertices['color'][:, 3] = 33
        mesh.parts[key].extend(vertices.tobytes())


if __name__ == '__main__':
    build_atlas(ASSETS / 'foliage.png')
