"""Check the packaged facade/light atlases against bundled source images.

One command from the project root:
    python validation/check_facade_atlases.py
Requires Pillow; no downloads or external reference files.
"""
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw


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
    changed = ImageChops.difference(surfaces, original)
    ImageDraw.Draw(changed).rectangle((0, 1536, 511, 2047), fill=(0, 0, 0))
    assert changed.getbbox() is None, f'Original surface pixels changed outside reserved tile: {changed.getbbox()}'
    photo = rgb(TOOLS / 'katernikov-odd.webp')
    assert photo.size == (512, 512), 'Unexpected Katernikov photo sheet dimensions'
    same(surfaces.crop(PHOTO_BOX), photo, 'Registered Katernikov photo tile')

    daylight_original = rgb(TOOLS / 'daylight-base.jpg')
    with Image.open(ASSETS / 'daylight.webp') as daylight:
        same(daylight.convert('RGB'), daylight_original, 'Original daylight RGB')
        assert 'A' in daylight.getbands(), 'Daylight atlas lost its shadow alpha channel'
        alpha = daylight.getchannel('A')
        histogram = alpha.histogram()
        shadow, light = sum(histogram[:255]), histogram[255]
        assert shadow > 0 and light > 0, f'Empty shadow/light mask: shadow={shadow}, light={light}'
        low, high = alpha.getextrema()
    print('Facade atlases passed: original shop/door pixels intact; surface pixels intact '
          'outside (0,1536)-(512,2048); inserted photo exact; daylight RGB intact; '
          f'alpha {low}..{high}, {shadow:,} shadow and {light:,} lit pixels.')


if __name__ == '__main__':
    main()
