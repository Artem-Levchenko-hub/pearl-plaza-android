"""F1 threshold geometry shared by the north facade and the walking surfaces."""
import math
from dataclasses import dataclass
from functools import cached_property

from shapely.geometry import LineString, Polygon, box
from shapely.geometry.polygon import orient
from shapely.ops import unary_union

from plaza_floor import FINISHES, MATERIAL, _LEGACY_PERIOD, _tile_pieces


@dataclass(frozen=True)
class Portal:
    name: str
    axis: tuple
    clear_width: float
    clear_height: float
    rise: float
    metal_approach: bool = False

    def sections(self, width):
        start, door, end = self.axis

        def normal(a, b):
            length = math.dist(a, b)
            return (b[1] - a[1]) / length, (a[0] - b[0]) / length

        outer, inner = normal(start, door), normal(door, end)
        scale = 1. + outer[0] * inner[0] + outer[1] * inner[1]
        joined = tuple((a + b) / scale for a, b in zip(outer, inner))
        return tuple(
            ((x - nx * width * .5, y, z - nz * width * .5),
             (x + nx * width * .5, y, z + nz * width * .5))
            for (x, z), (nx, nz), y in zip(self.axis, (outer, joined, inner),
                                           (0., self.rise, 0.))
        )

    @cached_property
    def aperture(self):
        return _footprint(self.sections(self.clear_width))

    @cached_property
    def surface(self):
        return _footprint(self.sections(self.clear_width + .30))

    @cached_property
    def lintel(self):
        x, z = self.axis[1]
        profile = self.aperture.intersection(box(x - 3., z - .29, x + 3., z + .46))
        left, front, right, back = profile.bounds
        return box(left - .075, front, right + .075, back)


# Axes follow OSM entrances 2502554983 / 8198894263 and their mapped approaches.
# Widths, clear heights and rises are modelling estimates. Both land on F1.
ENTRANCES = (
    Portal('N_MAIN', ((-48.035, 372.305), (-48.094, 378.805), (-48.094, 384.805)),
           2.50, 2.68, .065),
    Portal('N_WEST', ((-130.795, 368.218), (-130.541, 372.210), (-127.946, 377.619)),
           1.80, 2.55, .078, metal_approach=True),
)
LINTEL_HEIGHT = .105


def _footprint(sections):
    pairs = [((a[0], a[2]), (b[0], b[2])) for a, b in sections]
    return Polygon([a for a, _ in pairs] + [b for _, b in reversed(pairs)])


def openings():
    """Corridors to subtract from the exterior shell and the F1 wall spans."""
    return unary_union([portal.aperture for portal in ENTRANCES])


def floor_cut():
    """Remove the F1 finish below the continuous portal surface."""
    return unary_union([portal.surface for portal in ENTRANCES])


def line_parts(line):
    if line.geom_type == 'LineString':
        if line.length > 1e-6:
            yield line
    else:
        for part in getattr(line, 'geoms', ()):
            yield from line_parts(part)


def visible_edges(edges, mask):
    """Keep the original edge direction when a panel breaks at a doorway."""
    for start, end in edges:
        edge = LineString((start, end))
        for section in line_parts(edge.difference(mask)):
            a, b = section.coords[0], section.coords[-1]
            if math.dist(start, a) > math.dist(start, b):
                a, b = b, a
            yield a, b


def _between(first, second, t):
    return tuple(tuple(a + (b - a) * t for a, b in zip(lo, hi))
                 for lo, hi in zip(first, second))


def _supports(portal):
    sections = portal.sections(portal.clear_width + .30)
    for i, (first, second) in enumerate(zip(sections, sections[1:])):
        count = math.ceil(math.dist(*portal.axis[i:i + 2]) / .5)
        previous = first
        for j in range(1, count + 1):
            following = second if j == count else _between(first, second, j / count)
            height = (previous[0][1] + following[0][1]) * .5
            yield _footprint((previous, following)), height
            previous = following


def _rings(poly):
    return [list(poly.exterior.coords)]


def append_surfaces(interior):
    """The same approach profile serves both sides of the indoor region seam."""
    for portal in ENTRANCES:
        interior['decks'].extend([_rings(poly), y] for poly, y in _supports(portal))
        interior['walls'].append([_rings(portal.lintel), portal.clear_height,
                                  portal.clear_height + LINTEL_HEIGHT])


def _aligned_tile_top(mesh, corners, color, pitch):
    u_scale, v_scale = (scale / step for scale, step in zip(_LEGACY_PERIOD, pitch))
    # Clip the original two planes independently. Each tile chunk uses the
    # same origin as the F1 deck, including its grout and tile colour repeats.
    for a, b, c in ((corners[0], corners[1], corners[2]),
                    (corners[0], corners[2], corners[3])):
        x0, y0, z0 = a
        bx, bz = b[0] - x0, b[2] - z0
        cx, cz = c[0] - x0, c[2] - z0
        by, cy = b[1] - y0, c[1] - y0
        det = bx * cz - bz * cx
        slope_x = (by * cz - bz * cy) / det
        slope_z = (bx * cy - by * cx) / det
        outline = Polygon([(x, z) for x, _, z in (a, b, c)])
        for piece, (xc, zc) in _tile_pieces(outline, pitch):
            points = list(orient(piece, sign=math.copysign(1., det)).exterior.coords)[:-1]
            vertices = [(x, y0 + slope_x * (x - x0) + slope_z * (z - z0), z) for x, z in points]
            uv = [((x - xc) * u_scale, (z - zc) * v_scale) for x, z in points]
            for i in range(1, len(points) - 1):
                mesh.tri(vertices[0], vertices[i], vertices[i + 1], color, MATERIAL,
                         (uv[0], uv[i], uv[i + 1]))


def _deck_piece(mesh, first, second, color, *, finish=None, align_tiles=False):
    a, b = first
    c, d = second
    corners = (a, c, d, b)
    if finish is None:
        mesh.quad(*corners, color)
    elif align_tiles:
        _aligned_tile_top(mesh, corners, color, FINISHES[finish][1])
    else:
        _, pitch = FINISHES[finish]
        origin_x = sum(point[0] for point in corners) / 4
        origin_z = sum(point[2] for point in corners) / 4
        uv = [((x - origin_x) * 1.25 / pitch[0], (z - origin_z) * 1.05 / pitch[1])
              for x, _, z in corners]
        mesh.quad(*corners, color, MATERIAL, uv)
    for start, end in ((a, c), (d, b)):
        lower_start = (start[0], 0., start[2])
        lower_end = (end[0], 0., end[2])
        if start[1] == 0.:
            mesh.tri(lower_start, lower_end, end, color)
        elif end[1] == 0.:
            mesh.tri(lower_start, end, start, color)
        else:
            mesh.quad(lower_start, lower_end, end, start, color)


def _reveals(mesh, portal):
    # Follow the opening all the way from the face to the inside lining.
    sections = portal.sections(portal.clear_width)
    for i, side in enumerate(zip(*sections)):
        edge = LineString([(x, z) for x, _, z in side])
        for piece in line_parts(edge.intersection(portal.lintel)):
            coords = list(piece.coords)
            for (x0, z0), (x1, z1) in zip(coords, coords[1:]):
                if (z0 < z1) != (i == 1):
                    x0, z0, x1, z1 = x1, z1, x0, z0
                y = portal.clear_height
                mesh.quad((x0, 0., z0), (x1, 0., z1),
                          (x1, y, z1), (x0, y, z0), (85, 91, 89))


def _bridge_rails(mesh, block, portal):
    # Keep both ends open and recess the last posts behind the canopy approach.
    start, door, _ = portal.sections(portal.clear_width + .17)
    first, last = _between(start, door, .04), _between(start, door, .84)
    steel = (143, 153, 154)
    for a, b in zip(first, last):
        xa, ya, za = a
        xb, yb, zb = b
        length = math.hypot(xb - xa, zb - za)
        ox, oz = .024 * (zb - za) / length, .024 * (xa - xb) / length
        for t in (0., .5, 1.):
            x, y, z = (p + (q - p) * t for p, q in zip(a, b))
            mesh.box(x, y, z, .059, 1.01, .059, steel)
        for y in (.51, .97):
            rail_start = ((xa - ox, ya + y, za - oz), (xa + ox, ya + y, za + oz))
            rail_end = ((xb - ox, yb + y, zb - oz), (xb + ox, yb + y, zb + oz))
            la, ra = rail_start
            lb, rb = rail_end
            top = lambda p: (p[0], p[1] + .045, p[2])
            mesh.quad(top(la), top(lb), top(rb), top(ra), steel)
            mesh.quad(la, lb, top(lb), top(la), steel)
            mesh.quad(rb, ra, top(ra), top(rb), steel)
        # Store the inclined collision as short bands to match the visible top.
        count = math.ceil(length / .5)
        points = [(xa + (xb - xa) * i / count, za + (zb - za) * i / count)
                  for i in range(count + 1)]
        for i, (start, end) in enumerate(zip(points, points[1:]), 1):
            rail = LineString((start, end)).buffer(.042, cap_style='square')
            height = ya + (yb - ya) * i / count + 1.015
            block(rail, height, step=False)


def decorate(mesh, block, portal):
    """Bake the threshold, exterior support, and, at N_WEST, its deck rails."""
    outside, door, inside = portal.sections(portal.clear_width + .30)
    # The existing F1 tile finish is drawn 18 mm above its walkable floor.
    inside = tuple((x, .018, z) for x, _, z in inside)
    colors = ((120, 130, 133), (127, 137, 139)) if portal.metal_approach else (
        (179, 171, 150), (173, 165, 145))
    count = 5 if portal.metal_approach else 6
    joint_width = .016 if portal.metal_approach else .009
    joint = (92, 101, 104) if portal.metal_approach else (149, 141, 125)
    fraction = joint_width / math.dist(*portal.axis[:2])
    previous = outside
    for i in range(1, count):
        seam_start = _between(outside, door, i / count - fraction)
        seam_end = _between(outside, door, i / count)
        _deck_piece(mesh, previous, seam_start, colors[(i - 1) % 2])
        _deck_piece(mesh, seam_start, seam_end, joint)
        previous = seam_end
    _deck_piece(mesh, previous, door, colors[(count - 1) % 2])
    mat_end = _between(door, inside, .50)
    _deck_piece(mesh, door, mat_end, FINISHES['mat'][0], finish='mat')
    _deck_piece(mesh, mat_end, inside, FINISHES['ceramic'][0], finish='ceramic',
                align_tiles=portal.name == 'N_MAIN')
    _reveals(mesh, portal)
    for poly, y in _supports(portal):
        block(poly, y)
    if portal.metal_approach:
        _bridge_rails(mesh, block, portal)
