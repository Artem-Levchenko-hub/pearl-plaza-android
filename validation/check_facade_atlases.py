"""Check the packaged facade/light atlases against bundled source images.

One command from the project root:
    python validation/check_facade_atlases.py
Requires Pillow; no downloads or external reference files.
"""
from pathlib import Path

from PIL import Image, ImageChops


ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / 'tools'
ASSETS = ROOT / 'app/src/main/assets'
PHOTO_BOX = (0, 1536, 512, 2048)


def rgb(path):
    with Image.open(path) as image:
        return image.convert('RGB')


def same(actual, expected, description):
    assert actual.size == expected.size, f'{description}: size {actual.size} differs from {expected.size}'
    changed = ImageChops.difference(actual, expected).getbbox()
    assert changed is None, f'{description}: changed pixels in {changed}'


def main():
    shops = rgb(TOOLS / 'shop-bays.jpg')
    sign = rgb(ASSETS / 'sign.png')
    assert shops.size == (1024, 512), f'Unexpected shop source size: {shops.size}'
    assert sign.size == (2048, 1024), f'Unexpected sign atlas size: {sign.size}'
    same(sign.crop((0, 512, 1024, 1024)), shops, 'Original Plaza shop/door photographs')

    original = rgb(TOOLS / 'surfaces-base.jpg')
    surfaces = rgb(ASSETS / 'surfaces.webp')
    assert original.size == surfaces.size == (2048, 2048), 'Unexpected surface atlas dimensions'
    photo = rgb(TOOLS / 'katernikov-odd.webp')
    assert photo.size == (512, 512), 'Unexpected Katernikov photo sheet dimensions'
    original.paste(photo, PHOTO_BOX)
    scans = rgb(TOOLS / 'open-city-materials.webp')
    assert scans.size == (2048, 1024), 'Unexpected CC0 scan sheet dimensions'
    slots = (
        ((512, 512), (512, 1536)),
        ((0, 512), (256, 512)),
        ((1536, 0), (1536, 1024)),
        ((1024, 512), (1024, 1536)),
    )
    for column, pair in enumerate(slots):
        for row, destination in enumerate(pair):
            left, top = column * 512, row * 512
            tile = scans.crop((left, top, left + 512, top + 512))
            if column == 1:
                tile = tile.resize((256, 512), Image.Resampling.LANCZOS)
            original.paste(tile, destination)
    same(surfaces, original, 'Registered CC0 colour, relief, and facade tiles')

    daylight_original = rgb(TOOLS / 'daylight-base.jpg')
    with Image.open(ASSETS / 'daylight.webp') as daylight:
        same(daylight.convert('RGB'), daylight_original, 'Original daylight RGB')
        assert 'A' in daylight.getbands(), 'Daylight atlas lost its shadow alpha channel'
        alpha = daylight.getchannel('A')
        histogram = alpha.histogram()
        shadow, light = sum(histogram[:255]), histogram[255]
        assert shadow > 0 and light > 0, f'Empty shadow/light mask: shadow={shadow}, light={light}'
        # On the Valaam bridge the slab underside must not darken the road or
        # footway above it. These probes sit between the rail shadows.
        for x, z in ((610., -354.), (618.2, -369.)):
            texel = (int((x + 800.) * alpha.width / 1664.),
                     int((z + 800.) * alpha.height / 1664.))
            value = alpha.getpixel(texel)
            assert value >= 205, f'Bridge deck self-shadow at {(x, z)}: alpha {value}'
        low, high = alpha.getextrema()
    print('Facade atlases passed: original shop/door pixels intact; CC0 scans, relief '
          'and Katernikov photo exact; daylight RGB intact; '
          f'alpha {low}..{high}, {shadow:,} shadow and {light:,} lit pixels.')


if __name__ == '__main__':
    main()
