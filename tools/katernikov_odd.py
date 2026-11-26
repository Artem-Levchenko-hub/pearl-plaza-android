"""The odd-side street wall at Katernikov 7 (OSM 307078720, MORE-4).

Photo: Katernikov Street SPB 01.jpg, 31 July 2014, Alex "Florstein" Fedorov,
Wikimedia Commons, CC BY-SA 4.0. Rectified two-storey modules come only from
the completed left-hand wall in that north-facing photograph. The unfinished
Lincor buildings farther north (Katernikov 5) deliberately do not receive it.
https://commons.wikimedia.org/wiki/File:Katernikov_Street_SPB_01.jpg

The four high blades and lower connecting street wing follow the original
architect's MORE-4 views and OSM footprint; section heights are estimates.
https://prostor-l.ru/index.php/objects/001-04-more4
"""
import math
from pathlib import Path
import sys

from PIL import Image
from shapely.geometry import LineString, box
from shapely.geometry.polygon import orient
from shapely.ops import unary_union

from district_houses_west import _horizontal, _polygons, _quad, _span


KEY = '307078720'
PHOTO = Path(__file__).with_name('katernikov-odd.webp')
PANEL = (199, 202, 191)
DARK = (64, 72, 73)
METAL = (129, 140, 140)


def make_sheet(source):
    """Projectively rectify the original full-resolution licensed photograph."""
    from katernikov_materials import rectify
    image = Image.open(source).convert('RGB')
    sheet = Image.new('RGB', (512, 512), (109, 124, 125))
    reference = (0, 0, 214, 365), (504, 860)
    quads = [
        [(203,398),(380,470),(380,698),(203,671)],  # glazed loggia, two floors
        [(85,235),(151,272),(151,507),(85,492)],   # ceramic pier, two windows
        [(153,384),(200,401),(200,672),(153,660)], # recessed open balcony return
        [(206,719),(377,731),(377,817),(206,827)], # dark ground-floor shop/entry
    ]
    for cell, points in enumerate(quads):
        tile = rectify(image, *reference, points, (254, 254))
        # Extruded one-pixel gutters keep neighboring photographic cells out
        # of mobile texture filtering without losing any source detail.
        padded = tile.resize((256, 256), Image.Resampling.BICUBIC)
        padded.paste(tile, (1, 1))
        sheet.paste(padded, (cell % 2 * 256, cell // 2 * 256))
    sheet.save(PHOTO, lossless=True)


def pack_into(atlas):
    """Atlas hook: fill only uGrain's reserved row 3, column 0 square."""
    if atlas.mode != 'RGB' or atlas.size != (2048, 2048):
        raise ValueError('Katernikov odd photo expects the registered RGB 2048 x 2048 grain atlas')
    sheet = Image.open(PHOTO).convert('RGB')
    if sheet.size != (512, 512):
        raise ValueError('Expected a 512 x 512 Katernikov odd photo sheet')
    atlas.paste(sheet, (0, 1536))
    return atlas


def _photo_face(m, a, b, lo, hi, cell, offset=0., portion=1., mirror=False):
    length = math.dist(a, b)
    if length < .01 or hi <= lo:
        return
    nx, nz = (b[1] - a[1]) / length, (a[0] - b[0]) / length
    ax, az = a[0] + nx * offset, a[1] + nz * offset
    bx, bz = b[0] + nx * offset, b[1] + nz * offset
    # Negative U selects the registered uGrain photo branch of material 35.
    # Existing positive-U canal elevations keep their original sign atlas.
    u0 = -(cell % 2 * 256 + 1) / 2048
    u1 = u0 - 254 / 2048
    bottom = (1536 + cell // 2 * 256 + 255) / 2048
    top = bottom - 254 / 2048 * portion
    if mirror:
        u0, u1 = u1, u0
    m.quad((ax,lo,az),(bx,lo,bz),(bx,hi,bz),(ax,hi,az), (255,255,255), 35,
           ((u0,bottom),(u1,bottom),(u1,top),(u0,top)))


def sections(p):
    """Retain the true four-blade comb plan instead of a uniform tall slab."""
    west, _, east, _ = p.bounds
    occupied = []
    result = []
    for north, south in ((75.5,99.1),(154.1,176.0),(232.8,254.5),(309.1,332.0)):
        piece = p.intersection(box(west - 1, north, east + 1, south))
        for part in _polygons(piece):
            if part.area > .01:
                occupied.append(part)
                result.append((part, 19))
    for part in _polygons(p.difference(unary_union(occupied))):
        if part.area > .01:
            result.append((part, 9))
    return result


def _street(m, a, b, base, top):
    """Only the photographed east-facing street elevation receives the sheet."""
    length = math.dist(a, b)
    bays = max(1, round(length / 8.4))
    pitch = length / bays
    _quad(m, a, b, base, top, PANEL)
    for bay in range(bays):
        start = bay * pitch
        qa, qb = _span(a, b, start, start + pitch)
        _photo_face(m, qa, qb, base, base + 3.05, 3, .018, mirror=bay % 2 == 1)
        for pair in range(math.ceil((top - base - 3.05) / 6.10)):
            lo = base + 3.05 + pair * 6.10
            hi = min(top - .22, lo + 6.10)
            if hi <= lo:
                continue
            for left, right, cell, depth in ((0,.32,1,.028),(.32,.43,2,-.36),(.43,1,0,.16)):
                ca, cb = _span(a, b, start + pitch * left, start + pitch * right)
                _photo_face(m, ca, cb, lo, hi, cell, depth, (hi - lo) / 6.10)
                if cell == 0:
                    for side in (left, right):
                        bar = _span(a, b, start + pitch * side, min(length, start + pitch * side + .065))
                        _quad(m, *bar, lo, hi, METAL, offset=.20)
            if hi < top - .23:
                _quad(m, qa, qb, hi - .045, hi + .045, METAL, offset=.20)
        canopy = _span(a, b, start + pitch * .37, start + pitch * .72)
        _horizontal(m, *canopy, base + 2.75, .72, (151, 157, 148))
        _quad(m, *canopy, base + 2.69, base + 2.79, DARK, offset=.72)
    _quad(m, a, b, base + 2.98, base + 3.16, (173, 179, 170), offset=.23)
    _quad(m, a, b, top - .22, top + .29, (205, 207, 193), offset=.08)


def _rear(m, a, b, base, top, levels, index):
    length = math.dist(a, b)
    _quad(m, a, b, base, top, PANEL, 7)
    _quad(m, a, b, base, base + .58, DARK)
    if length < 7:
        return
    columns = max(1, round(length / 10.5))
    for column in range(columns):
        centre = length * (column + .5) / columns
        qa, qb = _span(a, b, centre - 2.8, centre + 2.8)
        _quad(m, qa, qb, base + 3.2, top - .4, (120, 147, 153), 4, .12)
        for floor in range(1, levels):
            y = base + floor * 3.05
            _quad(m, qa, qb, y - .08, y + .05, METAL, offset=.18)
            if (floor + column + index) % 6 == 0:
                _quad(m, qa, qb, y + .08, y + .57, (169, 126, 89), offset=.22)


def build_facade(m, p, key, tags, base, eave):
    """Facade hook: own only Katernikov 7, without changing its collision plan."""
    if str(key) != KEY or base > .2:
        return False
    p = orient(p, sign=1)
    for part, levels in sections(p):
        top = base + levels * 3.05 + .6
        m.slab(part, top, (130, 141, 139))
        m.walls(part, top, top + .30, (210, 211, 198))
        for ring in (part.exterior, *part.interiors):
            for index, (a, b) in enumerate(zip(ring.coords, list(ring.coords)[1:])):
                line = LineString((a, b))
                if line.length < .02:
                    continue
                external = line.difference(p.boundary.buffer(.025)).length < .03
                normal_x = (b[1] - a[1]) / line.length
                if external and normal_x > .8 and line.length > 5:
                    _street(m, a, b, base, top)
                elif external:
                    _rear(m, a, b, base, top, levels, index)
                else:
                    _quad(m, a, b, base, top, PANEL)
        inset = part.buffer(-2.7)
        if inset.area > 100:
            pos = inset.representative_point()
            m.box(pos.x, top, pos.y, 4.2, 1.15, 4.0, (164, 171, 160))
            m.box(pos.x, top + 1.15, pos.y, 4.4, .12, 4.2, (111, 123, 122))
    return True


if __name__ == '__main__':
    make_sheet(sys.argv[1])
