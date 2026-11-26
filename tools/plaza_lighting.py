"""Bake reflected window light and fixture pools for the three public floors."""

import math

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter
from shapely.geometry import box, Polygon

# These coordinates also define the lookup in world.vert / world.frag.
BOUNDS = (-170., 366., 60., 476.)
FIELD_SIZE = (112, 106)
ATLAS_EXTENT = 1664.
ATLAS_ORIGIN = (8, 8)
ATLAS_STRIDE = (120, 124)
ATLAS_GUARD = (364, 248)
ATLAS_WORLD_ORIGIN = -800.
VERTEX = np.dtype([('xyz', '<f4', 3), ('uv', '<f4', 2), ('color', 'u1', 4)])


def _mask(polygons):
    image = Image.new('L', FIELD_SIZE)
    draw = ImageDraw.Draw(image)
    x0, z0, x1, z1 = BOUNDS
    w, h = FIELD_SIZE

    def points(ring):
        return [((x - x0) * (w - 1) / (x1 - x0), (z - z0) * (h - 1) / (z1 - z0))
                for x, z in ring.coords]

    for polygon in polygons:
        draw.polygon(points(polygon.exterior), fill=255)
        for hole in polygon.interiors:
            draw.polygon(points(hole), fill=0)
    return image


def _lamp_buckets(mesh, heights):
    lamps = {}
    x0, z0, x1, z1 = BOUNDS
    for buffer in mesh.parts.values():
        triangles = np.frombuffer(buffer, VERTEX).reshape(-1, 3)
        for triangle in triangles['xyz'][triangles['color'][:, 0, 3] == 51]:
            center = triangle.mean(axis=0)
            x, y, z = map(float, center)
            if y < heights[0] + 1.40 or not (x0 <= x <= x1 and z0 <= z <= z1):
                continue
            level = max(i for i, floor in enumerate(heights) if y >= floor)
            if y - heights[level] < 1.40:
                continue
            edge1, edge2 = triangle[1] - triangle[0], triangle[2] - triangle[0]
            # Fixtures face downward. Vertical luminous signs do not light the entire floor.
            area = .5 * abs(float(edge1[2] * edge2[0] - edge1[0] * edge2[2]))
            if area <= .00001:
                continue
            key = level, math.floor(x), math.floor(z)
            weighted = lamps.setdefault(key, np.zeros(4))
            weighted[:3] += center * area
            weighted[3] += area
    return lamps


def _electric_field(lamps, level, floor):
    x0, z0, x1, z1 = BOUNDS
    width, height = FIELD_SIZE
    x = np.linspace(x0, x1, width)[None, :]
    z = np.linspace(z0, z1, height)[:, None]
    field = np.zeros((height, width), dtype=np.float32)
    for (source_level, _, _), weighted in lamps.items():
        if source_level != level:
            continue
        area = weighted[3]
        cx, cy, cz = weighted[:3] / area
        rise = cy - floor
        radius = 2.4 + .74 * rise
        strength = min(.66, .18 + .70 * math.sqrt(area)) * (1. - .048 * rise)
        distance2 = ((x - cx) ** 2 + (z - cz) ** 2) / (radius * radius)
        field += strength * np.maximum(1. - distance2, 0.) ** 2
    return Image.fromarray(np.rint(np.minimum(field, 1.) * 255.).astype(np.uint8))


def _put_field(alpha, field, level, row):
    x = ATLAS_ORIGIN[0] + ATLAS_STRIDE[0] * level
    y = ATLAS_ORIGIN[1] + ATLAS_STRIDE[1] * row
    width, height = FIELD_SIZE
    x0 = round(x * alpha.width / ATLAS_EXTENT)
    x1 = round((x + width) * alpha.width / ATLAS_EXTENT)
    y0 = round(y * alpha.height / ATLAS_EXTENT)
    y1 = round((y + height) * alpha.height / ATLAS_EXTENT)
    # Nonzero alpha keeps lossless WebP from discarding the panorama RGB.
    packed = field.resize((x1 - x0, y1 - y0), Image.Resampling.BILINEAR)
    alpha.paste(packed.point(lambda value: 32 + round(192 * value / 255)), (x0, y0))


def add_gallery_light(alpha, mesh, interior, skylights, boundary):
    # The former shadow atlas has no playable coordinates in this corner.
    corner = box(ATLAS_WORLD_ORIGIN, ATLAS_WORLD_ORIGIN,
                 ATLAS_WORLD_ORIGIN + ATLAS_GUARD[0], ATLAS_WORLD_ORIGIN + ATLAS_GUARD[1])
    if boundary.intersects(corner):
        raise ValueError('Gallery light atlas overlaps the district shadow coordinates')
    ground_levels = interior['decks'][:3]
    heights = [y for _, y in ground_levels]
    if heights != [0., 5.1, 10.2]:
        raise ValueError('Unexpected public gallery floor heights')
    decks = [Polygon(rings[0], rings[1:]) for rings, _ in ground_levels]
    daylight = _mask(skylights)
    above = [_mask([deck]) for deck in decks]
    lamps = _lamp_buckets(mesh, heights)
    for level, floor in enumerate(heights):
        opening = daylight.copy()
        for mask in above[level + 1:]:
            opening = ImageChops.subtract(opening, mask)
        reflected = opening.filter(ImageFilter.GaussianBlur(2.9 + 1.35 * (2 - level)))
        skylight = Image.blend(reflected, opening, .13)
        _put_field(alpha, skylight, level, 0)
        _put_field(alpha, _electric_field(lamps, level, floor), level, 1)
