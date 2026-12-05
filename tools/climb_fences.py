"""Connect visible grips to their precise finite collision solid in world.json."""

import math

from shapely.geometry import LineString, Point, Polygon, box
from shapely.strtree import STRtree


END_MARGIN = .40
PROBE_DISTANCE = .75
PLAYER_RADIUS = .29
MAX_STEP = .17
FOOTING_RELIEF = .10


def register(rows, raised_index, solid, collision_height, grips):
    """Emit one straight grip per panel, only inside the actual clipped solid."""
    envelope = solid.buffer(1e-6)
    for a, b, height, half_width in grips:
        if not all(math.isfinite(v) for v in (*a, *b, height, half_width, collision_height)):
            raise ValueError('Non-finite climb fence geometry')
        if not (.50 <= height <= collision_height <= 1.30 and .015 <= half_width <= .12):
            raise ValueError('Invalid climb fence height or width')
        axis = LineString((a, b))
        if axis.length < 2 * END_MARGIN + .20:
            continue
        # Do not attach an axis that was cut by the collision extent to a different piece.
        if not envelope.covers(axis):
            continue
        centre = LineString((axis.interpolate(END_MARGIN), axis.interpolate(axis.length - END_MARGIN)))
        footprint = centre.buffer(half_width, cap_style=2)
        if not envelope.covers(footprint):
            continue
        rows.append([raised_index, *a, *b, height, half_width])


def with_clear_approaches(rows, boundary, wet, obstacles, raised, supports, terrain):
    """Keep grips that admit a clear land-to-land crossing through the baked map."""
    if not rows:
        return rows
    solid_tree = STRtree([Polygon(rings[0], rings[1:]) for rings in obstacles])
    raised_tree = STRtree([Polygon(footprint[0], footprint[1:]) for footprint, *_ in raised])
    support_tree = STRtree([box(*entry[:4]) for entry in supports])

    def floor(point):
        base = terrain(point.x, point.y)
        step = max((raised[i][1] for i in raised_tree.query(point, predicate='intersects')
                    if len(raised[i]) == 2), default=0.)
        deck = max((supports[i][4] for i in support_tree.query(point, predicate='intersects')),
                   default=base)
        return max(base + step, deck)

    def footing(point):
        y = floor(point)
        samples = [floor(Point(point.x + PLAYER_RADIUS * math.cos(i * math.pi / 4),
                               point.y + PLAYER_RADIUS * math.sin(i * math.pi / 4))) for i in range(8)]
        if max(y, *samples) - min(y, *samples) > FOOTING_RELIEF:
            return None
        disk = point.buffer(PLAYER_RADIUS, quad_segs=8)
        base = terrain(point.x, point.y)
        for i in raised_tree.query(disk, predicate='intersects'):
            entry = raised[i]
            clearance = MAX_STEP if len(entry) == 2 else .001
            if base + entry[1] > y + clearance:
                return None
        if any(supports[i][4] > y + MAX_STEP for i in support_tree.query(disk, predicate='intersects')):
            return None
        return y

    def clear(row):
        _, ax, az, bx, bz, _, _ = row
        length = math.hypot(bx - ax, bz - az)
        nx, nz = (bz - az) / length, (ax - bx) / length
        for fraction in (.5, .25, .75):
            station = END_MARGIN + (length - 2 * END_MARGIN) * fraction
            x, z = ax + station * (bx - ax) / length, az + station * (bz - az) / length
            a = Point(x - nx * PROBE_DISTANCE, z - nz * PROBE_DISTANCE)
            b = Point(x + nx * PROBE_DISTANCE, z + nz * PROBE_DISTANCE)
            corridor = LineString((a, b)).buffer(PLAYER_RADIUS, quad_segs=8)
            if not boundary.covers(corridor) or wet.intersects(corridor):
                continue
            if len(solid_tree.query(corridor, predicate='intersects')):
                continue
            ya, yb = footing(a), footing(b)
            if ya is not None and yb is not None and abs(ya - yb) <= MAX_STEP:
                return True
        return False

    return [row for row in rows if clear(row)]
