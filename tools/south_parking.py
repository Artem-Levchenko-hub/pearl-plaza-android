"""Exterior relief for the mapped south-west surface parking apron.

Coordinates and OSM feature IDs match bake.py and sector.osm. The existing
parking atlas, bay lines, vehicles and aisle widths are retained. Kerbs and the
two ramp cheeks follow mapped features; small drains, repair patches and kerb
joints are restrained construction details inferred from that setting.
"""
import math

import mapbox_earcut
import numpy as np
from shapely.geometry import LineString, Point, Polygon, box
from shapely.ops import unary_union

import plaza_south_forecourt


REGION = box(-160.0, 480.0, -65.0, 526.0)
_GROUND = (-340.0, 170.0, 560.0, 480.0)


def _polys(geometry):
    if geometry.is_empty:
        return
    if geometry.geom_type == 'Polygon':
        yield geometry
    else:
        for child in getattr(geometry, 'geoms', ()):
            yield from _polys(child)


def _ground_slab(m, geometry, height):
    """Raise mapped turf while keeping the ground atlas and baked shadows."""
    x0, z0, width, depth = _GROUND
    for poly in _polys(geometry):
        rings = [list(r.coords)[:-1] for r in (poly.exterior, *poly.interiors)]
        points = np.asarray([v for ring in rings for v in ring], dtype=np.float64)
        ends = np.cumsum([len(r) for r in rings], dtype=np.uint32)
        for ids in mapbox_earcut.triangulate_float64(points, ends).reshape(-1, 3):
            vertices = [(float(points[i, 0]), height, float(points[i, 1]))
                        for i in ids]
            uv = [((x - x0) / width, (z - z0) / depth)
                  for x, _, z in vertices]
            m.tri(*vertices, (255, 255, 255), 1, uv)


def _surface(m, geometry, height, color):
    for poly in _polys(geometry.intersection(REGION)):
        if poly.area > .0001:
            m.slab(poly, height, color)


def _joints(m, island, band, height):
    """Sparse joints in the actual cap, with no lines crossing the asphalt."""
    edge = island.exterior
    for distance in np.arange(1.5, edge.length, 3.6):
        a = edge.interpolate(max(0.0, distance - .08))
        b = edge.interpolate(min(edge.length, distance + .08))
        dx, dz = b.x - a.x, b.y - a.y
        length = max(.001, math.hypot(dx, dz))
        nx, nz = -dz / length, dx / length
        at = edge.interpolate(distance)
        if not island.contains(Point(at.x + nx * .06, at.y + nz * .06)):
            nx, nz = -nx, -nz
        seam = LineString([(at.x - nx * .015, at.y - nz * .015),
                           (at.x + nx * .21, at.y + nz * .21)])
        _surface(m, seam.buffer(.012, cap_style=2).intersection(band),
                 height, (124, 133, 124))


def _drain(m, x, z, along_x=True):
    """Flat inset grates use only tops, avoiding hidden box faces."""
    width, depth = (.65, .34) if along_x else (.34, .65)
    m.quad((x - width / 2, .025, z - depth / 2),
           (x + width / 2, .025, z - depth / 2),
           (x + width / 2, .025, z + depth / 2),
           (x - width / 2, .025, z + depth / 2), (58, 68, 65))
    for offset in (-.26, -.13, 0.0, .13, .26):
        if along_x:
            slit = box(x + offset - .018, z - .145,
                       x + offset + .018, z + .145)
        else:
            slit = box(x - .145, z + offset - .018,
                       x + .145, z + offset + .018)
        m.slab(slit, .040, (139, 149, 138))


def _arrow(m, x, z, dx, dz):
    # Used only on the explicitly one-way westbound ramp approach.
    outline = [(-.15, -1.25), (.15, -1.25), (.15, .22),
               (.55, .22), (0.0, 1.25), (-.55, .22), (-.15, .22)]
    poly = Polygon([(x - dz * across + dx * along,
                     z + dx * across + dz * along)
                    for across, along in outline])
    _surface(m, poly, .031, (191, 192, 172))


def _ramp_cheek(m, start, end, block, shade):
    """Only the above-ground retaining edge; the entrance remains open."""
    line = LineString([start, end])
    wall = line.buffer(.145, cap_style=2, join_style=2).intersection(REGION)
    for poly in _polys(wall):
        m.walls(poly, .018, .53, (169, 176, 163))
        m.slab(poly, .53, (204, 206, 190))
        block(poly,.53)
    shade(wall.buffer(.10).intersection(REGION), 48)

    # A light protective rail reads clearly from the pedestrian apron. Its
    # posts sit on the retaining edge, never inside the mapped 4.6 m aisle.
    ax, az = start
    bx, bz = end
    length = math.hypot(bx - ax, bz - az)
    for distance in np.arange(.55, length - .35, 8.0):
        t = distance / length
        x, z = ax + (bx - ax) * t, az + (bz - az) * t
        m.box(x, .53, z, .075, .43, .075, (117, 130, 124))
    # The mapped cheeks are almost east-west; a four-sided beam avoids
    # submitting a full hidden-bottom box for each long rail.
    nx, nz = -(bz - az) / length * .027, (bx - ax) / length * .027
    low, high = .905, .960
    half_width = .028
    block(line.buffer(half_width,cap_style=2),high,step=False,
          climb=((start,end,high,half_width),))
    m.quad((ax - nx, low, az - nz), (bx - nx, low, bz - nz),
           (bx - nx, high, bz - nz), (ax - nx, high, az - nz),
           (131, 144, 136))
    m.quad((bx + nx, low, bz + nz), (ax + nx, low, az + nz),
           (ax + nx, high, az + nz), (bx + nx, high, bz + nz),
           (131, 144, 136))
    m.quad((ax - nx, high, az - nz), (bx - nx, high, bz - nz),
           (bx + nx, high, bz + nz), (ax + nx, high, az + nz),
           (164, 173, 158))
    for x, z in (start, end):
        m.quad((x - nx, low, z - nz), (x + nx, low, z + nz),
               (x + nx, high, z + nz), (x - nx, high, z - nz),
               (117, 130, 124))


def _manhole(m, x, z):
    # One flush utility cover in a mapped service lane; no collision volume.
    for i in range(12):
        a, b = i * math.tau / 12, (i + 1) * math.tau / 12
        def point(radius, angle, y):
            return (x + radius * math.cos(angle), y,
                    z + radius * math.sin(angle))
        m.quad(point(.37, a, .026), point(.37, b, .026),
               point(.31, b, .026), point(.31, a, .026), (65, 77, 71))
        m.tri((x, .028, z), point(.31, a, .028),
              point(.31, b, .028), (114, 124, 109))
    for offset in (-.19, -.095, 0.0, .095, .19):
        half = math.sqrt(.28 * .28 - offset * offset)
        m.quad((x - half, .034, z + offset - .009),
               (x + half, .034, z + offset - .009),
               (x + half, .034, z + offset + .009),
               (x - half, .034, z + offset + .009), (72, 86, 78))


def decorate(m, areas, roads, block, shade, plaque):
    """Add a small batched exterior mesh, leaving every parking aisle open."""
    before = sum(len(part) // 72 for part in m.parts.values())
    parking = unary_union([poly for tags, poly, key in areas
                           if tags.get('parking') == 'surface'
                           and poly.intersects(REGION)])
    asphalt = unary_union([poly for foot, tags, line, poly, width in roads
                           if not foot and poly.intersects(REGION)])
    # A little clearance around the existing road buffers prevents new kerbs
    # from closing any mapped aisle or its junction with the front drive.
    openings = asphalt.buffer(.18, quad_segs=1, join_style=2)
    greens = unary_union([poly for tags, poly, key in areas
                          if tags.get('landuse') == 'grass'
                          and poly.intersects(REGION)])

    # Missing relief on the long west island (way 346257393). The small island
    # 346257394 is already covered by west_water; the two eastern islands
    # already receive walls/caps in bake.py, so their kerbs are not duplicated.
    island_ids = {'346257393', '346259644', '346260737'}
    island_count = 0
    for tags, poly, key in areas:
        if str(key) not in island_ids or not poly.intersects(REGION):
            continue
        island_count += 1
        band = poly.difference(poly.buffer(-.18, join_style=2))
        cap_height = .13
        if str(key) == '346257393':
            band = band.difference(openings).intersection(REGION)
            cap_height = .15
            for kerb in _polys(band):
                m.walls(kerb, .008, cap_height, (181, 186, 169))
                m.slab(kerb, cap_height, (203, 204, 184))
        _ground_slab(m, poly.buffer(-.20, join_style=2).intersection(REGION), .112)
        _joints(m, poly, band.intersection(REGION), cap_height + .007)

    # Resurfacing follows existing drive lanes only. The patches therefore
    # cannot cover the atlas's bay stripes or create a competing stall layout.
    repairs = [
        ([(-150.76, 486.5), (-150.76, 501.9)], .84),
        ([(-119.80, 485.6), (-119.80, 501.6)], .75),
        ([(-105.60, 488.8), (-105.49, 505.5)], .90),
        ([(-87.69, 494.3), (-87.68, 516.8)], .77),
        ([(-158.8, 512.45), (-114.4, 512.62)], 1.86),
    ]
    for index, (points, radius) in enumerate(repairs):
        patch = LineString(points).buffer(radius, cap_style=2, join_style=2)
        patch = patch.intersection(asphalt).intersection(parking).difference(greens)
        _surface(m, patch, .020, (100 + index % 2 * 4, 108, 106))

    # OSM retaining_wall 1002995428 flanks the open ramp approach. Its short
    # transverse segment represents the below-ground portal, so it is not
    # rendered as a ground-level barrier across entrance node 4310013958.
    _ramp_cheek(m, (-159.80, 509.48), (-112.62, 509.37), block, shade)
    _ramp_cheek(m, (-159.80, 517.40), (-112.61, 517.31), block, shade)
    # The two existing westbound arrows are emitted once by road_markings in
    # the final material-37 paint pass, above the repairs and retaining details.

    # Small shoulder fittings, separated from all generated car rows. No
    # accessible-bay symbol is invented: sector.osm maps no individual bays.
    for x, z, along_x in [(-145.9, 493.35, True), (-127.3, 493.35, True),
                           (-101.24, 505.5, False), (-82.40, 506.5, False)]:
        _drain(m, x, z, along_x)
    _manhole(m, -105.54, 504.6)

    forecourt_triangles = plaza_south_forecourt.decorate(m, areas, block)
    after = sum(len(part) // 72 for part in m.parts.values())
    return {'triangles': after - before, 'islands': island_count,
            'ramp_cheeks': 2, 'forecourt_triangles': forecourt_triangles}
