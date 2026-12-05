"""Small stone and asphalt transitions at the main south drop-off.

The frontage follows the north end of OSM crossing 1002818259 along footway
1002818257 (Yandex street panorama, 2025, 59.848687 N, 30.144121 E).
Stone, bevel and drain dimensions are estimates in local metres.
"""
from shapely.geometry import LineString, Polygon, box


FRONTAGE = ((-62.658, 477.804), (-50.351, 477.804), (-36.167, 477.793))
CLEAR_HALF = 2.65
TAPER_LENGTH = 1.20
CURB_LOW = .014
CURB_HIGH = .112
BEVEL_INNER_OFFSET = -.053
BEVEL_OUTER_OFFSET = -.006
STONE_LENGTHS = (.90, 1.09, .80, 1.18, .97, 1.03, .85)
SEAM_WIDTHS = (.011, .007, .012, .009, .014)
INLET_X = -39.58


def curb_height(x):
    fraction = (abs(x - FRONTAGE[1][0]) - CLEAR_HALF) / TAPER_LENGTH
    return CURB_LOW + (CURB_HIGH - CURB_LOW) * min(1., max(0., fraction))


def _edge_z(x):
    start, corner, end = FRONTAGE
    a, b = (start, corner) if x <= corner[0] else (corner, end)
    return a[1] + (b[1] - a[1]) * (x - a[0]) / (b[0] - a[0])


def _stations():
    start, center, end = (point[0] for point in FRONTAGE)
    cuts = [center + sign * distance for sign in (-1, 1)
            for distance in (CLEAR_HALF, CLEAR_HALF + TAPER_LENGTH)]
    stations = {start, center, end, *cuts}
    a, index = start, 0
    while a < end:
        b = min(end, a + STONE_LENGTHS[index % len(STONE_LENGTHS)])
        if b < end:
            seam = min(SEAM_WIDTHS[index % len(SEAM_WIDTHS)], (b - a) * .2)
            stations.update((b - seam, b))
        a, index = b, index + 1
    return sorted(stations)


def _bevel_bottom(top):
    return max(CURB_LOW, top - .026)


def _profile(x):
    edge, top = _edge_z(x), curb_height(x)
    return (
        (x, .014, edge - .54),
        (x, .014 + (top - .014) * .72, edge - .23),
        (x, top, edge - .18),
        (x, top, edge + BEVEL_INNER_OFFSET),
        (x, _bevel_bottom(top), edge + BEVEL_OUTER_OFFSET),
        (x, .010, edge),
    )


def _gutter(m):
    """Gutter and inlet share edges and depth, including the stamped grooves."""
    start, center, end = (point[0] for point in FRONTAGE)
    feed, width = INLET_X, 12 * .037
    tail = feed + width

    def patch(a, b, lo, hi, color):
        za, zb = _edge_z(a), _edge_z(b)
        m.quad((a, .010, za + lo), (b, .010, zb + lo),
               (b, .010, zb + hi), (a, .010, za + hi), color)

    stone = (93, 94, 89)
    for a, b in ((start, center), (center, feed), (tail, end)):
        patch(a, b, 0., .094, stone)
    patch(feed, tail, 0., .012, stone)
    patch(feed, tail, .081, .094, stone)
    for i in range(12):
        a, b = feed + i * .037, feed + (i + 1) * .037
        color = (125, 130, 123) if i % 2 == 0 else (55, 62, 61)
        patch(a, b, .012, .081, color)


def _paving_edging(m, areas):
    """A staggered border course on the paver side of the two lawn kerbs."""
    beds, paving = [], None
    for _, poly, key in areas:
        if str(key) == "1002818251":
            paving = poly
        elif str(key) in ("346263472", "346259640"):
            beds.append(poly)
    if paving is None:
        return
    reach = box(-74., 493., -19., 525.).difference(box(-74., 505.86, -19., 506.14))

    def brick_uv(x, z):
        return (0., 0.)

    lengths = (.41, .53, .47, .38, .56)
    colors = ((150, 108, 94), (160, 114, 99), (153, 106, 93), (163, 118, 101))
    for index, bed in enumerate(beds):
        course = paving.intersection(reach).intersection(bed.buffer(.31, join_style="mitre")).difference(bed)
        z, i = 493. - index * .23, 0
        while z < 525.:
            end = z + lengths[(i + 2 * index) % len(lengths)]
            tile = course.intersection(box(-74., z + .009, -19., end))
            color = colors[(i + index) % len(colors)]
            for part in getattr(tile, "geoms", (tile,)):
                if part.geom_type == "Polygon" and part.area > .001:
                    m.slab(part, .014, color, 38, uv_project=brick_uv)
            z, i = end, i + 1


def decorate(m, areas, block):
    """Emit the curb with shallow step supports outside the flush crossing."""
    walk = next((poly for _, poly, key in areas if str(key) == "1002818257"), None)
    before = sum(len(part) // 72 for part in m.parts.values())
    _paving_edging(m, areas)
    if walk is None or not walk.buffer(.10).covers(LineString(FRONTAGE)):
        return sum(len(part) // 72 for part in m.parts.values()) - before

    stations = _stations()
    colors = ((159, 109, 96), (164, 143, 122), (192, 187, 174),
              (208, 199, 184), (149, 145, 132))
    for index, (x0, x1) in enumerate(zip(stations, stations[1:])):
        a, b = _profile(x0), _profile(x1)
        short_joint = x1 - x0 <= .015
        tint = (-5, 3, 0, -2, 4, 1, -3)[index % 7]
        for face, color in enumerate(colors):
            rgb = tuple(channel + tint for channel in color)
            if short_joint and 1 <= face <= 4:
                rgb = (118, 117, 107)
            m.quad(a[face], b[face], b[face + 1], a[face + 1], rgb,
                   38 if face == 0 else 0, [(0., 0.)] * 4 if face == 0 else None)

    start, center, end = (point[0] for point in FRONTAGE)
    step_start, step_end = center - CLEAR_HALF - TAPER_LENGTH, center + CLEAR_HALF + TAPER_LENGTH
    bands = [(start, step_start), (step_end, end)]
    for side in (-1, 1):
        ramp_start = center + side * CLEAR_HALF
        for i in range(3):
            a = ramp_start + side * TAPER_LENGTH * i / 3
            b = ramp_start + side * TAPER_LENGTH * (i + 1) / 3
            bands.append(tuple(sorted((a, b))))
    for a, b in bands:
        za, zb = _edge_z(a), _edge_z(b)
        height = curb_height((a + b) * .5)
        ramp = CURB_LOW + (height - CURB_LOW) * .72
        # Ground supports sample the tread, bevel and rear slope in short,
        # walkable zones. The flush centre adds no raised collider.
        strips = ((-.54, -.385, CURB_LOW + (ramp - CURB_LOW) * .25),
                  (-.385, -.23, CURB_LOW + (ramp - CURB_LOW) * .75),
                  (-.23, -.18, (ramp + height) * .5),
                  (-.18, BEVEL_INNER_OFFSET, height),
                  (BEVEL_INNER_OFFSET, BEVEL_OUTER_OFFSET, (height + _bevel_bottom(height)) * .5))
        for lo, hi, level in strips:
            band = Polygon([(a, za + lo), (b, zb + lo), (b, zb + hi), (a, za + hi)])
            block(band, level)

    for x in (start, end):
        edge = _profile(x)
        for a, b in zip(edge, edge[1:]):
            m.quad((x, .003, a[2]), (x, .003, b[2]), b, a, (142, 136, 122))

    _gutter(m)
    return sum(len(part) // 72 for part in m.parts.values()) - before
