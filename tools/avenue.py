"""Photo-referenced exterior furniture for Admiral Tributsa's two carriageways.

The low crossed steel panels and bent street-light shape follow tributsa-ref.jpg.
Their exact spacing is estimated; road edges, lawn extents and access gaps follow
the supplied OSM geometries. east_trib.py already supplies the mapped bus-stop
post, bin, bay and dropped kerbs (shelter=no, bench=no); those are not duplicated.
The baker clips collision footprints to the playable map and its margin.
"""
import math

from shapely.geometry import LineString, Point, box
from shapely.ops import linemerge, unary_union


def _lines(geometry):
    if geometry.is_empty:
        return []
    if geometry.geom_type == "LineString":
        return [geometry]
    return [line for part in getattr(geometry, "geoms", ()) for line in _lines(part)]


def decorate(m, areas, roads, block, shade, plaque):
    """Append verge rails, road lamps and low shrubs; return useful bake counts."""
    del plaque
    scope = box(98, 340, 133, 550)
    steel = (138, 148, 140)
    pole_color = (146, 155, 149)
    stats = {"panels": 0, "posts": 0, "lamps": 0, "shrub_clumps": 0,
             "triangles": 0, "rail_metres": 0.0}

    # Actual road objects remain the authority. Select both nearly north/south
    # Tributsa carriageways (centre lines x~114 and x~123), never the side road.
    carriageways = {"west": [], "east": []}
    widths = {"west": [], "east": []}
    access = []
    walk_surfaces = []
    buildings = []
    lawns = []
    for foot, tags, line, surface, width in roads:
        selected = False
        if not foot and tags.get("highway") == "tertiary":
            for part in _lines(line.intersection(box(109, 339, 128, 551))):
                if part.length < 1 or part.bounds[3] - part.bounds[1] < 2:
                    continue
                if part.bounds[2] - part.bounds[0] > 2.5:
                    continue
                side = "west" if part.centroid.x < 118.3 else "east"
                carriageways[side].append(part)
                widths[side].append(width)
                selected = True
        if foot:
            walk_surfaces.append(surface)
            # A longitudinal sidewalk does not erase a parallel verge rail;
            # crossing links and every transverse path keep their entire width.
            transverse = any(p.bounds[2] - p.bounds[0] > 1.5
                             and p.bounds[2] - p.bounds[0] >
                             .35 * (p.bounds[3] - p.bounds[1]) for p in _lines(line))
            if tags.get("footway") == "crossing" or transverse:
                access.append(surface.buffer(.55, cap_style=2))
        elif not selected:
            access.append(surface.buffer(.65, cap_style=2))
    for tags, polygon, _ in areas:
        if tags.get("building") not in (None, "no", "roof"):
            buildings.append(polygon.buffer(.3))
        if tags.get("landuse") == "grass" or tags.get("natural") in ("scrub", "hedge"):
            if polygon.intersects(scope):
                lawns.append(polygon)
        if tags.get("area:highway") in ("footway", "pedestrian") or tags.get("highway") == "pedestrian":
            access.append(polygon.buffer(.4))

    # east_trib's widened bus bay follows OSM bus_bay=right. Its boarding edge
    # must be wholly open, including the narrow approach beyond the platform.
    bay_opening = box(100, 385.2, 112, 442.3)
    bus_platform = box(100.6, 402.1, 107.7, 427.1)
    clear = unary_union(access + buildings)
    walking = unary_union(walk_surfaces)
    lamp_clear = clear.union(walking.buffer(.18))

    def beam(a, b, width, color):
        # Four sides of a square steel member. Connected ends need no caps.
        delta = tuple(b[i] - a[i] for i in range(3))
        length = math.sqrt(sum(v * v for v in delta))
        if length < .001:
            return
        direction = tuple(v / length for v in delta)
        side = (-direction[2], 0.0, direction[0])
        norm = math.hypot(side[0], side[2])
        side = (1.0, 0.0, 0.0) if norm < .001 else tuple(v / norm for v in side)
        other = (direction[1] * side[2] - direction[2] * side[1],
                 direction[2] * side[0] - direction[0] * side[2],
                 direction[0] * side[1] - direction[1] * side[0])
        def corners(p):
            return [tuple(p[j] + width * .5 * (s * side[j] + t * other[j])
                          for j in range(3)) for s, t in ((-1, -1), (1, -1), (1, 1), (-1, 1))]
        lower, upper = corners(a), corners(b)
        for i in range(4):
            j = (i + 1) % 4
            m.quad(lower[i], lower[j], upper[j], upper[i], color)
        stats["triangles"] += 8

    def railing(line):
        if line.length < 1.15:
            return
        panels = max(1, math.ceil(line.length / 2.55))
        points = [line.interpolate(i * line.length / panels) for i in range(panels + 1)]
        # Follow the same chords as the rendered panels. Separate runs leave
        # the bus platform, side streets and pedestrian crossings open.
        half_width = .0275
        sections = list(zip(points, points[1:]))
        pieces = []
        for a, b in sections:
            start, end = (a.x, a.y), (b.x, b.y)
            axis = LineString((start, end))
            footprint = axis.buffer(half_width, cap_style=3)
            grip = (start, end, .9875, half_width)
            solids = block(footprint, 1.06, step=False, climb=(grip,))
            pieces.append(m.breakable('fence', solids, (a.x+b.x)*.5, (a.y+b.y)*.5,
                                      axis.length, 1.06, math.atan2(b.x-a.x, b.y-a.y)))
        for i, p in enumerate(points):
            with m.mark_breakable_mesh(pieces[min(i, panels-1)]):
                m.box(p.x, .035, p.y, .055, 1.025, .055, steel)
            stats["posts"] += 1
            stats["triangles"] += 12
        for (a, b), piece in zip(sections, pieces):
            dx, dz = b.x - a.x, b.y - a.y
            length = max(.001, math.hypot(dx, dz))
            inset_x, inset_z = dx / length * .045, dz / length * .045
            ax, az, bx, bz = a.x + inset_x, a.y + inset_z, b.x - inset_x, b.y - inset_z
            with m.mark_breakable_mesh(piece):
                for height in (.225, .965):
                    beam((ax, height, az), (bx, height, bz), .045, steel)
                beam((ax, .255, az), (bx, .935, bz), .026, (127, 139, 131))
                beam((ax, .935, az), (bx, .255, bz), .026, (127, 139, 131))
            stats["panels"] += 1
        stats["rail_metres"] += line.length
        shade(line.buffer(.045, cap_style=2), 35)

    def road_lamp(x, z, inward):
        # A restrained eight-metre tapered mast with a bent over-road arm.
        # Six radial sides suffice at its distance from the playable square.
        levels = [(x, .02, z, .145, .145), (x, .28, z, .14, .14),
                  (x, .45, z, .085, .085), (x, 7.05, z, .062, .062),
                  (x + inward * .12, 7.65, z, .060, .060),
                  (x + inward * .56, 8.16, z, .055, .055),
                  (x + inward * 1.25, 8.46, z, .049, .049),
                  (x + inward * 2.20, 8.62, z, .043, .043)]
        m.rings(levels, pole_color, n=6)
        m.box(x + inward * 2.43, 8.56, z, .75, .125, .29, (103, 115, 111))
        # A separate downward-facing diffuser has no coplanar overlap.
        m.quad((x + inward * 2.43 - .28, 8.552, z - .105),
               (x + inward * 2.43 - .28, 8.552, z + .105),
               (x + inward * 2.43 + .28, 8.552, z + .105),
               (x + inward * 2.43 + .28, 8.552, z - .105), (222, 228, 208))
        shade(LineString([(x, z), (x + 2.7, z - 2.75)]).buffer(.075), 38)
        stats["lamps"] += 1
        stats["triangles"] += (len(levels) - 1) * 12 + 14

    for side, pieces in carriageways.items():
        if not pieces:
            continue
        joined = unary_union(pieces)
        centre = joined if joined.geom_type == "LineString" else linemerge(joined)
        width = sum(widths[side]) / len(widths[side])
        outward = -1 if side == "west" else 1
        for path in _lines(centre):
            candidate = path.parallel_offset(width * .5 + .32, "left", join_style=2)
            if (candidate.centroid.x - path.centroid.x) * outward < 0:
                candidate = path.parallel_offset(width * .5 + .32, "right", join_style=2)
            visible = candidate.intersection(scope).difference(clear)
            if side == "west":
                visible = visible.difference(bay_opening)
            for segment in _lines(visible):
                railing(segment)
        # Stagger neither road geometry nor actual accesses. At a rejected
        # point the light is simply omitted, rather than moved into a walkway.
        for z in (351.0, 393.0, 435.0, 477.0, 519.0):
            point = centre.interpolate(centre.project(Point(114 if side == "west" else 123, z)))
            if abs(point.y - z) > 1:
                continue
            x = point.x + outward * (width * .5 + 1.05)
            base = Point(x, z).buffer(.22, quad_segs=4)
            if lamp_clear.intersects(base) or side == "west" and bay_opening.intersects(base):
                continue
            road_lamp(x, z, -outward)

    # Photograph-inspired low hedge runs sit INSIDE mapped lawn polygons. No
    # hedge is asserted to be individually surveyed in OSM. Road/footway gaps,
    # the bus-stop sign and the complete platform remain clear.
    vegetation_clear = clear.union(walking.buffer(.45)).union(bus_platform)
    for lawn in lawns:
        inner = lawn.intersection(scope).buffer(-.58)
        if inner.is_empty or inner.area < 4:
            continue
        west = lawn.centroid.x < 118.3
        x = lawn.bounds[2] - .76 if west else lawn.bounds[0] + .88
        hedge = LineString([(x, 347), (x, 549)]).intersection(inner).difference(vegetation_clear)
        for line in _lines(hedge):
            if line.length < 2:
                continue
            count = max(2, math.floor(line.length / 1.18))
            for n in range(count):
                p = line.interpolate((n + .5) * line.length / count)
                radius = .59
                # Require the whole clump footprint to remain within its lawn.
                footprint = Point(p.x, p.y).buffer(radius, quad_segs=4)
                if not lawn.contains(footprint) or vegetation_clear.intersects(footprint):
                    continue
                height = .63 + .055 * math.sin(n * 1.7 + p.y)
                for dx, dz in ((radius, .10), (-.10, radius)):
                    m.quad((p.x - dx, .035, p.y - dz), (p.x + dx, .035, p.y + dz),
                           (p.x + dx, height, p.y + dz), (p.x - dx, height, p.y - dz),
                           (234, 242, 214), 10,
                           [( .502, .997), (.998, .997), (.998, .003), (.502, .003)])
                shade(Point(p.x + .14, p.y - .12).buffer(.48, quad_segs=4), 36)
                stats["shrub_clumps"] += 1
                stats["triangles"] += 4
    return stats
