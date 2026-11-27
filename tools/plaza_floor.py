"""Surface finishes for the public Pearl Plaza decks, in world metres."""
import math

from shapely.geometry import Polygon, box
from shapely.ops import unary_union

from plaza_east_portals import floor_connector
from plaza_portals import BY_ID


MATERIAL = 52
# Colour bands also identify the finishes in the interior-floor shader.
# Tile sizes and the widths of the transition strips are art estimates.
FINISHES = {
    'ceramic': ((224, 220, 213), (.66, .38)),
    'traffic': ((220, 218, 215), (.66, .38)),
    'graphite': ((91, 96, 98), (.68, .40)),
    'dining': ((212, 202, 184), (.64, .64)),
    'vestibule': ((168, 171, 164), (.74, .48)),
    'landing': ((133, 140, 139), (.62, .40)),
    'mat': ((50, 56, 55), (.30, .30)),
    'comb': ((74, 81, 80), (.30, .24)),
}
FOOD_COURT = box(-82.4, 378.2, -56.4, 411.)
_ORIGIN = (-48.089, 456.770)
_LEGACY_PERIOD = (1.25, 1.05)
_CHUNK_TILES = 16
_EDGE_WIDTH = (1.45, 1.60, 1.75)


def _polygons(geometry):
    if geometry.is_empty:
        return
    if geometry.geom_type == 'Polygon':
        if geometry.area > 1e-7:
            yield geometry
    else:
        for part in getattr(geometry, 'geoms', ()):
            yield from _polygons(part)


def _strip(origin, direction, start, stop, half_width):
    """Rectangle along a plan axis, measured from the threshold or landing."""
    x, z = origin
    dx, dz = direction[0] - x, direction[1] - z
    length = math.hypot(dx, dz)
    dx, dz = dx / length, dz / length
    return Polygon([(x + dx * s - dz * d, z + dz * s + dx * d)
                    for s, d in ((start, -half_width), (stop, -half_width),
                                 (stop, half_width), (start, half_width))])


def _approach_finishes(approaches):
    mats, stones = [], []
    for name, _, threshold, inward in approaches:
        half_width = 1.22 if 'DRUM' in name else 1.56
        near = 1.10 if name == 'S_MAIN' else .70
        # The sloped N_MAIN threshold already supplies the visible mat.
        mat_half_width = BY_ID[name].width * .5 if name == 'N_MAIN' else half_width
        mats.append(_strip(threshold, inward, near, near + 2.55, mat_half_width))
        stones.append(_strip(threshold, inward, .10, 5.20, half_width + .27))
        if name == 'S_EAST':
            stones.append(floor_connector())
    return unary_union(mats), unary_union(stones)


def _landing_finishes(ramps, y):
    aprons, combs = [], []
    for start, end, width, lower, upper in ramps:
        if y == lower:
            origin, direction = start, end
        elif y == upper:
            origin, direction = end, start
        else:
            continue
        # At both ends, the negative direction points away from the ramp.
        aprons.append(_strip(origin, direction, -1.34, .04, width / 2 + .15))
        combs.append(_strip(origin, direction, -.21, .02, width / 2 + .045))
    return unary_union(aprons), unary_union(combs)


def floor_zones(deck, outline, y, number, ramps, approaches):
    """Partition the deck by priority; overlays share the plane and cutouts."""
    aprons, combs = _landing_finishes(ramps, y)
    band = outline.difference(outline.buffer(-_EDGE_WIDTH[number], join_style='mitre'))
    traffic = unary_union((box(-148., 416.0, 44., 420.2),
                           box(-50.15, 379.8, -45.85, 455.9)))
    zones = [('comb', combs), ('landing', aprons)]
    if number == 0:
        mats, stones = _approach_finishes(approaches)
        zones.extend((('mat', mats), ('vestibule', stones)))
    if number == 2:
        # The cinema-side apron is visibly broader than the storefront band.
        band = band.union(box(-40.2, 423.15, 8.6, 427.35))
    zones.append(('graphite', band))
    if number == 2:
        zones.append(('dining', FOOD_COURT))
    zones.append(('traffic', traffic))

    remaining = deck
    for finish, shape in zones:
        clipped = remaining.intersection(shape)
        for piece in _polygons(clipped):
            yield finish, piece
        remaining = remaining.difference(clipped)
    for piece in _polygons(remaining):
        yield 'ceramic', piece


def _tile_pieces(polygon, pitch):
    """Keep UVs close to zero for mediump, with whole-tile shifts at joins."""
    sx, sz = (p * _CHUNK_TILES for p in pitch)
    ox, oz = _ORIGIN
    x0, z0, x1, z1 = polygon.bounds
    for row in range(math.floor((z0 - oz) / sz), math.ceil((z1 - oz) / sz)):
        z = oz + row * sz
        for col in range(math.floor((x0 - ox) / sx), math.ceil((x1 - ox) / sx)):
            x = ox + col * sx
            clipped = polygon.intersection(box(x, z, x + sx, z + sz))
            for part in _polygons(clipped):
                yield part, (x + sx * .5, z + sz * .5)


def add_floor(mesh, deck, outline, y, number, ramps, approaches):
    # The ground finish is 18 mm above the exterior terrain mesh as before.
    # Mats, grout, bevels and comb plates are treatments of one walking plane.
    height = y + (.018 if y == 0 else 0.)
    for finish, polygon in floor_zones(deck, outline, y, number, ramps, approaches):
        color, pitch = FINISHES[finish]
        u_scale, v_scale = (scale / step for scale, step in zip(_LEGACY_PERIOD, pitch))
        for part, (xc, zc) in _tile_pieces(polygon, pitch):
            def uv(x, z):
                return (x - xc) * u_scale, (z - zc) * v_scale
            mesh.slab(part, height, color, MATERIAL, uv_project=uv)
