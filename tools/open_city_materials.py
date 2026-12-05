"""Pack Poly Haven colour, OpenGL normals, and height into the RGB street atlas."""

import argparse
import hashlib
import json
from pathlib import Path

import numpy as np
from PIL import Image

TILE = 512
TILES = Path(__file__).with_name('open-city-materials.webp')
ATLAS_SIZE = (4 * TILE, 4 * TILE)
SHEET_SIZE = (4 * TILE, 2 * TILE)
LUMA = np.array([.2126, .7152, .0722], dtype=np.float32)

# Asset ID, diffuse atlas cell, relief atlas cell, target contrast and normal gain.
MATERIALS = (
    ('concrete_pavers', (1, 1), (1, 3), 21.5, 1.03),
    ('concrete_pavement_02', (0, 1), (0, 1), 18.5, 1.03),
    ('asphalt_07', (3, 0), (3, 2), 13.5, 1.03),
    ('concrete_wall_004', (2, 1), (2, 3), 14.0, .88),
)


def _input(folder, record, mode):
    path = folder / record['file']
    if hashlib.sha256(path.read_bytes()).hexdigest() != record['sha256']:
        raise ValueError(f'Unexpected Poly Haven input {path.name}')
    with Image.open(path) as raw:
        if raw.size != (1024, 1024):
            raise ValueError(f'Expected a 1K source map for {path.name}')
        return raw.convert(mode)


def _sample(image):
    return np.array(image.resize((TILE, TILE), Image.Resampling.LANCZOS), dtype=np.float32)


def _rgb(values):
    return Image.fromarray(np.rint(np.clip(values, 0, 255)).astype(np.uint8))


def prepare(source_dir, manifest_path, target):
    manifest = json.loads(manifest_path.read_text(encoding='utf-8'))
    sheet = Image.new('RGB', SHEET_SIZE)
    for column, (asset, _, _, contrast, normal_gain) in enumerate(MATERIALS):
        maps = manifest[asset]['maps']
        colour = _sample(_input(source_dir, maps['colour'], 'RGB'))
        luma = colour @ LUMA
        albedo = 128. + (luma - luma.mean()) * (contrast / luma.std())
        # A neutral luminance keeps the baked palette, including asphalt
        # differences between streets, with the original scan's chroma.
        chroma = np.clip(colour - luma[..., None], -23., 23.)
        albedo = np.clip(albedo[..., None] + .52 * chroma, 45., 214.)
        albedo += 128. - float((albedo @ LUMA).mean())

        normal = _sample(_input(source_dir, maps['normal_gl'], 'RGB'))
        height = _sample(_input(source_dir, maps['height'], 'L'))
        p2, p98 = np.percentile(height, (2, 98))
        depth = 127.5 + (height - (p2 + p98) / 2.) * (134. / (p98 - p2))
        relief = np.stack((127.5 + normal_gain * (normal[..., 0] - 127.5),
                           127.5 + normal_gain * (normal[..., 1] - 127.5),
                           np.clip(depth, 45., 210.)), axis=2)
        sheet.paste(_rgb(albedo), (column * TILE, 0))
        sheet.paste(_rgb(relief), (column * TILE, TILE))
    sheet.save(target, lossless=True, method=6)


def pack_into(atlas, packed=TILES):
    if atlas.mode != 'RGB' or atlas.size != ATLAS_SIZE:
        raise ValueError('The grain atlas must be RGB 2048 by 2048')
    with Image.open(packed) as sheet:
        if sheet.mode != 'RGB' or sheet.size != SHEET_SIZE:
            raise ValueError('Expected four 512 px Poly Haven tiles and their relief')
        for column, (_, colour, relief, _, _) in enumerate(MATERIALS):
            for row, (x, y) in enumerate((colour, relief)):
                left, top = column * TILE, row * TILE
                tile = sheet.crop((left, top, left + TILE, top + TILE))
                if colour == relief:
                    # Co-locate the slab diffuse and relief in the unused
                    # cell so the shared dirt and generic stone keep their grain.
                    tile = tile.resize((TILE // 2, TILE), Image.Resampling.LANCZOS)
                    left = x * TILE + row * (TILE // 2)
                else:
                    left = x * TILE
                atlas.paste(tile, (left, y * TILE))
    return atlas


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('sources', type=Path)
    parser.add_argument('manifest', type=Path)
    parser.add_argument('output', nargs='?', type=Path, default=TILES)
    args = parser.parse_args()
    prepare(args.sources, args.manifest, args.output)
