"""Exterior detail for the canal-facing north approach of Pearl Plaza.

OSM way 168301122 supplies the facade, including its 6.9 m central recess.
Mapped entrances and furniture follow OSM. Unmapped fittings are estimated
from the canal-side walkthrough. The upper arcade preserves sightlines from
the food court to the canal.
"""
import math

from shapely.geometry import LineString, Point, Polygon, box
from shapely.ops import unary_union

from embankment import RIM, _triangles
import plaza_north_portals


def _polygons(geometry):
    if geometry.is_empty:
        return []
    if geometry.geom_type == 'Polygon':
        return [geometry]
    return [p for child in getattr(geometry, 'geoms', ())
            for p in _polygons(child)]


def replaces_wall(a, b):
    """True for the north wall edges owned by this module's complete skin."""
    dx, dz = b[0] - a[0], b[1] - a[1]
    return (-150.1 < (a[0] + b[0]) * .5 < 54.3
            and max(a[1], b[1]) < 379.05
            and abs(dx) > abs(dz) * .85 and math.hypot(dx, dz) > .25)


def _north_panels():
    sill, crown = 3.31, 16.31
    # Width and rise are fitted to the oblique and frontal 2026 views.
    arch = [(-48.1 - 27.7 * math.cos(i * math.pi / 40),
             sill + 12.55 * math.sin(i * math.pi / 40)) for i in range(41)]
    glazing = Polygon(arch)
    infill = glazing.intersection(box(-77, sill, -63, 6.7).union(box(-33, sill, -19, 6.7)))
    gold = box(-160, sill, 60, crown).difference(glazing)
    panels = [(glazing.difference(infill), (103, 133, 137), 4, .042),
              (infill, (222, 224, 225), 28, .042)]
    for outer, inner in ((-156., -78.5), (59., -18.5)):
        outward = math.copysign(1., outer - inner)
        bands = []
        for setback, rise, color in ((0., 12.7, (221, 225, 225)),
                                    (4., 9.1, (171, 188, 197)),
                                    (7., 8.2, (213, 220, 223)),
                                    (11., 5.2, (165, 181, 191)),
                                    (14., 4.35, (204, 215, 219))):
            width = inner + outward * setback - outer
            edge = [(outer + width * math.cos(i * math.pi / 36),
                     sill + rise * math.sin(i * math.pi / 36)) for i in range(19)]
            bands.append((Polygon([(outer, sill), *edge]), color))
        gold = gold.difference(bands[0][0])
        for (band, color), (inside, _) in zip(bands, bands[1:]):
            panels.append((band.difference(inside), color, 28, .115))
        band, color = bands[-1]
        panels.append((band, color, 28, .115))
    panels.append((gold, (187, 158, 106), 12, .115))
    return panels, arch


def _upper_paving(m, areas, apron, exclusions, block, shade, paint):
    # West upper footway 978966762 and the upper edge of grass 1002995429.
    brow = [(-82.128, 336.224), (-81.921, 358.072), (-81.915, 361.214)]
    side_walk = Polygon([(-87.1, 336.224), *brow, (-87.1, 361.214)])
    parking = next((p for _, p, key in areas if key == '244699292'), None)
    if parking is not None:
        side_walk = side_walk.difference(parking)
    if exclusions:
        side_walk = side_walk.difference(unary_union(exclusions))
    terrace = apron.intersection(box(-81.915, RIM + .18, -16.647, 372.7))
    paving = terrace.union(side_walk)
    if paint is not None:
        for p in _polygons(paving):
            paint(p, (169, 123, 111))

    if parking is not None:
        # Follow the surveyed long side of the parking lot. Its cross-end is flush.
        curb = LineString(((-86.562, 336.56), (-86.519, 345.16))).buffer(.075, cap_style='flat')
        # Stone batches read as individual blocks without additional seams.
        color = ((184, 182, 173), (176, 175, 166), (190, 187, 177))
        for i in range(9):
            for piece in _polygons(curb.intersection(box(-87., 336.55 + i,
                                                          -86., 337.55 + i))):
                m.slab(piece, .10, color[i % len(color)])
        m.walls(curb, 0., .10, (151, 150, 141))
        block(curb, .10)

    edge = LineString(brow)
    radius = .245
    for i in range(15):
        pos = edge.interpolate(1.2 + i * 1.51)
        x, z = pos.x - .29, pos.y
        base = Point(x, z).buffer(radius, quad_segs=4)
        if not side_walk.covers(base):
            continue
        levels = [(x, radius * math.sin(angle), z,
                   radius * math.cos(angle), radius * math.cos(angle))
                  for angle in (0., math.pi / 8, math.pi / 4, 3 * math.pi / 8)]
        color = (157, 157, 149)
        m.rings(levels, color, n=10)
        y, r = levels[-1][1], levels[-1][3]
        rim = [(x + r * math.cos(k * math.tau / 10), y, z + r * math.sin(k * math.tau / 10))
               for k in range(10)]
        for a, b in zip(rim, rim[1:] + rim[:1]):
            m.tri((x, radius, z), b, a, color)
        shade(Point(x + .055, z - .035).buffer(.285, quad_segs=4), 58)
        block(base, radius, step=False)


def _terrace_lights(m, apron, block, shade):
    # Positions are fitted to the walk. The short flared head follows the video.
    for x, z in ((-69.2, 364.1), (-28.7, 364.1)):
        base = Point(x, z).buffer(.14, quad_segs=3)
        if not apron.covers(base):
            continue
        coating = (101, 111, 112)
        m.rings([(x, 0., z, .13, .13), (x, .11, z, .13, .13),
                 (x, .16, z, .082, .082), (x, 2.90, z, .044, .044),
                 (x, 3.00, z, .085, .085)], coating, n=8)
        m.rings([(x, 3.00, z, .085, .085), (x, 3.21, z, .20, .20)],
                (216, 215, 197), n=8)
        m.rings([(x, 3.21, z, .20, .20), (x, 3.255, z, .215, .215),
                 (x, 3.29, z, .14, .14)], coating, n=8)
        m.slab(Point(x, z).buffer(.14, quad_segs=2), 3.29, coating)
        shade(Point(x + .10, z - .04).buffer(.20, quad_segs=3), 63)
        block(base)



def _forest_camp(m, footprint):
    """Face the mapped Forest Camp shell with its timber, glass and steel."""
    rim = list(footprint.exterior.coords)
    a, b = max(zip(rim, rim[1:]), key=lambda edge: edge[0][1] + edge[1][1])
    a, b = sorted((a, b))
    width = math.dist(a, b)
    ux, uz = (b[0] - a[0]) / width, (b[1] - a[1]) / width

    def at(s, y, depth):
        return a[0] + ux * s - uz * depth, y, a[1] + uz * s + ux * depth

    def panel(start, end, bottom, top, depth, color, mat=0):
        corners = ((start, bottom), (end, bottom), (end, top), (start, top))
        m.quad(*(at(s, y, depth) for s, y in corners), color, mat,
               [(s - .10, y - .37) for s, y in corners])

    def trim(start, end, y, height, depth, thickness, color):
        x, _, z = at((start + end) * .5, y, depth)
        m.box(x, y, z, end - start, height, thickness, color)

    # The general building bake keeps its 3.65 m roof and 0.33 m parapet.
    # The thicker skin covers them and preserves the mapped collision shell.
    roof, crown = 3.65, 3.995
    steel = (40, 46, 46)
    body = footprint.buffer(.025, join_style='mitre')
    fascia = footprint.buffer(.049, join_style='mitre')
    louvre = footprint.buffer(.077, join_style='mitre')
    well = footprint.buffer(-.024, join_style='mitre')
    m.walls(body, .018, 3.36, (53, 55, 51))
    m.walls(fascia, 3.28, crown, (62, 66, 64))
    m.walls(well, roof + .014, crown, steel)
    m.slab(body, roof + .014, steel)
    m.slab(louvre.difference(well), crown, steel)
    band = louvre.difference(fascia)
    for y in (3.30, 3.46, 3.62, 3.78, 3.93):
        m.walls(louvre, y, y + .055, steel)
        m.slab(band, y, steel)
        m.slab(band, y + .055, steel)

    # The full-height glass on the left shares the charcoal frames of the roof.
    glass_left, glass_right = .10, 3.22
    # Material 4 stores the outward normal in the vertex color.
    glass_normal = tuple(round((c + 1.) * 127.5) for c in (-uz, 0., ux))
    panel(glass_left, glass_right, .37, 3.12, .044, glass_normal, 4)
    for s in (glass_left, 1.66, glass_right):
        trim(s - .036, s + .036, .29, 2.89, .063, .054, steel)
    for y in (.30, 2.16, 3.115):
        trim(.064, 3.256, y, .065, .063, .060, steel)
    trim(1.48, 1.63, 1.12, .046, .086, .029, (151, 154, 146))

    # Warm vertical battens meet the broad honey-coloured timber panels.
    timber = ((180, 119, 64), (193, 131, 72), (177, 115, 62), (186, 126, 70))
    for i in range(16):
        s = 3.34 + i * .125
        trim(s, s + .052, .18, 2.98, .057, .057, timber[i % len(timber)])
    boards = (5.34, 6.46, 7.55, width - .10)
    for i, (start, end) in enumerate(zip(boards, boards[1:])):
        panel(start, end - .012, .18, 3.16, .054, timber[(i + 1) % len(timber)])
    trim(3.318, width - .075, .128, .053, .064, .079, steel)
    trim(3.318, width - .075, 3.16, .060, .064, .079, steel)


def decorate(m, areas, roads, block, shade, plaque, *, paint=None, open_portals=False):
    """Add the facade and upper terrace, with portal cuts enabled by the baker."""
    # Opening these cuts requires the baker to remove the matching shell and
    # F1 wall sections and to append the two threshold surfaces.
    mall = next((p for _, p, key in areas if str(key) == '168301122'), None)
    if mall is None:
        return []
    supports = []
    portals = plaza_north_portals.ENTRANCES if open_portals else ()
    by_axis = {portal.axis[1]: portal for portal in portals}
    metal = (155, 161, 156)
    dark = (52, 65, 65)
    bronze = (187, 158, 106)
    pale = (219, 218, 204)

    # Work in facade elevation, then project each clipped piece onto the
    # surveyed edge. A common north offset keeps adjacent bays closed.
    panels, arch = _north_panels()
    ring = list(mall.exterior.coords)
    for a, b in zip(ring, ring[1:]):
        if not replaces_wall(a, b):
            continue
        left, right = sorted((a[0], b[0]))
        slope = (b[1] - a[1]) / (b[0] - a[0])

        def pt(x, y, offset):
            return x, y, a[1] + slope * (x - a[0]) - offset

        def band(lo, hi, color, material, offset):
            cuts = []
            for portal in portals:
                if lo >= portal.clear_height:
                    continue
                section = LineString([pt(x, 0., offset)[::2] for x in (left, right)])
                for piece in plaza_north_portals.line_parts(portal.aperture.intersection(section)):
                    cut_left, _, cut_right, _ = piece.bounds
                    cuts.append(box(cut_left, lo, cut_right, min(hi, portal.clear_height)))
            uv = lambda points: [(x + 151., y) for x, y in points]
            if cuts:
                visible = box(left, lo, right, hi).difference(unary_union(cuts))
                for triangle in _triangles(visible):
                    points = triangle[::-1]
                    m.tri(*(pt(x, y, offset) for x, y in points), color, material, uv(points))
            else:
                corners = ((right, lo), (left, lo), (left, hi), (right, hi))
                m.quad(*(pt(x, y, offset) for x, y in corners), color, material, uv(corners))

        band(.035, .103, (72, 78, 77), 0, .087)
        band(.103, .22, (94, 98, 94), 0, .09)
        band(.22, 3.17, (103, 133, 137), 4, .068)
        for x in (-135.5, -132.7, -128.4, -125.6, -56.10, -54.32,
                  -52.25, -50.32, -45.87, -43.92, -41.91, -40.02):
            if left + .031 < x < right - .031:
                z = pt(x, 0., .079)[2]
                if not any(portal.aperture.intersects(box(x - .027, z - .045,
                                                           x + .027, z + .026))
                           for portal in portals):
                    m.box(x, .22, z, .052, 2.95, .052, (77, 85, 84))
        band(3.17, 3.31, (181, 184, 180), 0, .115)
        band(16.31, 16.54, bronze, 12, .115)
        clip = box(left, 3.31, right, 16.31)
        lookout = box(-73.5, 10.35, -24.5, 16.30)
        for panel, color, material, offset in panels:
            visible = panel.intersection(clip)
            clear = visible.intersection(lookout) if material == 4 else None
            if clear is not None and not clear.is_empty:
                visible = visible.difference(clear)
            for triangle in _triangles(visible):
                corners = triangle[::-1]
                m.tri(*(pt(x, y, offset) for x, y in corners), color, material,
                      [(x + 151., y) for x, y in corners])
            if clear is not None and not clear.is_empty:
                rails = [box(-73.5, y, -24.5, y + .066) for y in (10.35, 13.03, 16.23)]
                rails.extend(box(x - .028, 10.35, x + .028, 16.30) for x in range(-73, -24, 2))
                for triangle in _triangles(clear.intersection(unary_union(rails))):
                    m.tri(*(pt(x, y, .054) for x, y in triangle[::-1]), metal)

        sill_left, sill_right = max(left, arch[0][0]), min(right, arch[-1][0])
        if sill_right - sill_left > 1.e-5:
            m.quad(pt(sill_left, 3.31, .115), pt(sill_right, 3.31, .115),
                   pt(sill_right, 3.31, .042), pt(sill_left, 3.31, .042), (102, 105, 103))
        for (x0, y0), (x1, y1) in zip(arch, arch[1:]):
            lo, hi = max(left, x0), min(right, x1)
            if hi - lo > 1.e-5:
                grade = (y1 - y0) / (x1 - x0)
                ylo, yhi = (y0 + (x - x0) * grade for x in (lo, hi))
                m.quad(pt(lo, ylo, .115), pt(hi, yhi, .115),
                       pt(hi, yhi, .042), pt(lo, ylo, .042), (73, 70, 61))

    def threshold(x, z, width, depth, portal):
        for w, d, h in ((width + .5, depth + .45, .03), (width, depth, .065)):
            left, right = x - w * .5, x + w * .5
            if portal is None:
                m.box(x, 0., z - d * .5, w, h, d, (188, 187, 174))
                supports.append([left, z - d, right, z, h])
            else:
                for wing in _polygons(box(left, z - d, right, z).difference(portal.surface)):
                    m.slab(wing, h, (188, 187, 174))
                    m.walls(wing, 0., h, (150, 148, 136))
                    block(wing, h)
        stripe = box(x - width * .5, z - depth + .025, x + width * .5, z - depth + .135)
        if portal is not None:
            stripe = stripe.difference(portal.surface)
        for piece in _polygons(stripe):
            m.slab(piece, .073, (211, 208, 188))

    def doors(x, z, width, height, count):
        # Closed doors: deep dark panes, pale sky reflections and real frames.
        # A dark backplate gives the glass depth without modelling an interior.
        m.box(x, .09, z, width, height, .055, dark)
        span = width / count
        for j in range(count):
            cx = x - width * .5 + (j + .5) * span
            left, right = cx - span * .5 + .065, cx + span * .5 - .065
            front = z - .038
            m.quad((left, .18, front), (right, .18, front),
                   (right, height - .04, front), (left, height - .04, front),
                   (99, 119, 123), 4,
                   [(left,.18),(right,.18),(right,height-.04),(left,height-.04)])
            m.box(cx - span * .5 + .033, .13, front - .015,
                  .055, height - .08, .065, metal)
            m.box(cx, height * .73, front - .017, span - .06,
                  .045, .065, metal)
            if j % 2 == 0:
                m.box(right - .10, .91, front - .09, .035, .53, .055,
                      (193, 195, 181))
        m.box(x + width * .5 - .03, .13, z - .053,
              .055, height - .08, .065, metal)

    # Canopy and storefront extents at the two mapped entrances.
    for x, z, width, canopy in ((-48.094, 378.805, 14.9, 17.9),
                                (-130.541, 372.210, 3.65, 5.2)):
        portal = by_axis.get((x, z))
        threshold(x, z - .12, width + .38, 1.35, portal)
        if portal is None:
            doors(x, z - .14, width, 2.76, 8 if width > 10 else 2)
        else:
            left, front, right, back = portal.lintel.bounds
            for a, b in ((x - width * .5, left + .034), (right - .034, x + width * .5)):
                doors((a + b) * .5, z - .14, b - a, 2.76, 3 if width > 10 else 1)
            for jamb in (left + .035, right - .035):
                m.box(jamb, 0., z - .102, .07, portal.clear_height, .34, dark)
            m.box((left + right) * .5, portal.clear_height, (front + back) * .5,
                  right - left, plaza_north_portals.LINTEL_HEIGHT, back - front, dark)
            plaza_north_portals.decorate(m, block, portal)
        m.box(x, 3.12, z - 1.31, canopy, .17, 2.75, (151, 157, 149))
        m.box(x, 3.29, z - 1.31, canopy + .08, .045, 2.81, pale)
        m.box(x, 3.01, z - 2.63, canopy - .18, .065, .065, bronze)
        for px in (x - canopy * .5 + .24, x + canopy * .5 - .24):
            m.rings([(px, .02, z - 2.39, .085, .085),
                     (px, 3.13, z - 2.39, .068, .068)], metal, n=6)
            block(Point(px, z - 2.39).buffer(.095, quad_segs=3))
            shade(Point(px + .26, z - 2.65).buffer(.23), 52)
        # Recessed soffit, drip edge, downlights and a door control plate.
        m.box(x, 3.055, z - 1.36, canopy - .17, .05, 2.39, (75, 78, 73))
        for dx in range(1, int(canopy), 2):
            px=x-canopy*.5+dx
            m.box(px, 3.035, z-1.86, .19, .023, .16, (222, 211, 174))
            m.box(px, 3.038, z-1.22, .036, .015, 1.92, (101, 103, 95))
        m.box(x + width*.5-.14, 1.03, z-.29, .16, .22, .045, (129, 131, 122))
        # Negative width turns the atlas label toward a viewer to the north.
        plaque(x, 2.77, z - .216, -min(2.05, width * .56), .31, 3)
        shade(box(x - canopy * .5, z - 2.82,
                  x + canopy * .5 + .7, z - .05), 91)

    # Pavement courses and drain channels give scale without separate tiles.
    apron = box(-150, 362.85, 54.2, 378.9).difference(mall.buffer(.025))
    grass = [p for t, p, _ in areas if t.get('landuse') == 'grass']
    vehicles = [p for foot, _, _, p, _ in roads if not foot]
    exclusions = grass + vehicles
    if exclusions:
        apron = apron.difference(unary_union(exclusions))
    _upper_paving(m, areas, apron, exclusions, block, shade, paint)
    if paint is not None:
        terrace = apron.intersection(box(-72.3, 362.84, -25.9, 378.9))
        for p in _polygons(terrace):
            paint(p, (168, 123, 108))
    _terrace_lights(m, apron, block, shade)
    paving = apron.difference(plaza_north_portals.floor_cut()) if portals else apron
    for z in (364.9, 369.7):
        for p in _polygons(box(-150, z, 54.2, z + .16).intersection(paving)):
            m.slab(p, .018, (148, 147, 136))
    for x in range(-148, 54, 6):
        for p in _polygons(box(x, 359.8, x + .025, 378.9).intersection(paving)):
            m.slab(p, .015, (141, 144, 133))
    for z in (372.7, 376.95):
        drain = box(-57.4, z, -38.8, z + .17).intersection(paving)
        for p in _polygons(drain):
            m.slab(p, .024, (72, 80, 77))
        for j in range(24):
            xx = -57.1 + j * .76
            for p in _polygons(box(xx, z, xx + .04, z + .17).intersection(drain)):
                m.slab(p, .028, (142, 149, 139))

    # The terrain mesh follows the two 17-riser flights and the 15-riser
    # central descent. The retaining wall separates the apron from the landing.
    wall = box(-72.3, RIM, -25.9, 362.84)
    m.slab(wall, .11, (157, 158, 150))
    m.walls(wall, 0., .11, (217, 217, 209))
    supports.append([*wall.bounds, .11])
    shade(wall.buffer(.22), 58)
    rail_z = 362.754
    left, right = -72.21, -25.99
    for i in range(24):
        x = left + (right - left) * i / 23
        m.box(x, .11, rail_z, .095, .026, .095, dark)
        m.box(x, .136, rail_z, .041, .85, .041, metal)
    for y in (.60, .962):
        m.box((left + right) / 2, y, rail_z, right - left, .04, .046, metal)
    for x in (left, right):
        m.box(x, .958, rail_z, .055, .044, .05, (175, 181, 174))
    block(box(left, rail_z - .048, right, rail_z + .048), 1.002, step=False)

    def rail_run(x0, x1, z, *, fit_lower_posts=False):
        # Handrails belong only on the two mapped side stairs (17 steps each).
        width = .055
        left, right = x0 - .035, x1 + .035
        for j in range(5):
            x = x0 + (x1 - x0) * j / 4
            if not fit_lower_posts or j < 3 or m.drape is None:
                m.box(x, .02, z, width, .86, width, metal)
                continue
            # Keep the feet on their treads and fit the tops inside the straight beam.
            base = tuple((x + dx * width / 2, .02, z + dz * width / 2)
                         for dx, dz in ((-1, -1), (1, -1), (1, 1), (-1, 1)))
            top = []
            for px, _, pz in base:
                t = (px - left) / (right - left)
                beam = (1 - t) * m.drape(left, pz, 0) + t * m.drape(right, pz, 0)
                top.append((px, .88 + width / 2 + beam - m.drape(px, pz, 0), pz))
            m.quad(*top, metal)
            m.quad(*reversed(base), metal)
            for i in range(4):
                k = (i + 1) % 4
                m.quad(base[i], base[k], top[k], top[i], metal)
        m.box((left + right) * .5, .88, z, right - left, width, width, metal)
        # A finite beam is not a curb: keep the STEP_UP allowance from letting
        # a descending shoe enter its side, while a clear jump stays possible.
        block(box(left, z - width / 2, right, z + width / 2), .88 + width, step=False)

    for x0, x1, z, west in ((-81.915, -72.418, 361.235, True),
                            (-25.747, -16.647, 361.381, False)):
        rail_run(x0, x1, z - 1.03)
        rail_run(x0, x1, z + 1.03, fit_lower_posts=west)

    def cycle_loop(x, z):
        # Capacity 15 at node 3166441135 is eight two-sided wall loops.
        for px in (x - .32, x + .32):
            m.box(px, .02, z, .055, .71, .055, metal)
        m.box(x, .70, z, .695, .065, .055, metal)
        shade(box(x - .36, z - .055, x + .47, z + .14), 50)
        block(box(x - .355, z - .055, x + .355, z + .055),.765)

    for j in range(8):
        cycle_loop(-16.412 + (j - 3.5) * .76, 358.272)
    for j in range(3):
        cycle_loop(2.262 + (j - 1) * .78, 354.250)

    # Existing bake.py builds the three OSM benches here.  Add only their gray
    # weathered seat tops and contact pads rather than duplicating furniture.
    for x, z in ((-6.042, 357.994), (-1.237, 357.994), (15.135, 358.139)):
        for dz in (-.20, 0, .20):
            m.box(x, .531, z + dz, 1.85, .018, .15, (146, 149, 135))
        shade(box(x - 1.02, z - .35, x + 1.18, z + .45), 56)

    # Forest Camp (way 1002818266) uses the archived facade photographs.
    for t, p, key in areas:
        if not t.get('building'):
            continue
        if str(key) == '1002818266':
            _forest_camp(m, p)
            continue
        # Coffee SOS is tagged outdoor_seating=no: keep the apron clear.
        if t.get('name') != 'Coffee SOS':
            continue
        left, _, right, front = p.bounds
        x = (left + right) * .5
        if not (-150 < x < 55 and 340 < front < 360):
            continue
        w = right - left
        m.box(x, 2.40, front + .36, w + .14, .12, .90, (61, 70, 64))
        m.box(x, 2.52, front + .36, w + .18, .035, .94, (160, 164, 151))
        # An external service window and a plain door, with no new shop labels.
        m.box(x + w * .18, .85, front + .043, w * .48, 1.25, .06, dark)
        m.box(x + w * .18, 1.04, front + .079, w * .44, .82, .018,
              (105, 135, 137))
        m.box(x - w * .32, .10, front + .038, min(1.1, w * .22),
              2.20, .065, (83, 106, 105))
        m.box(x - w * .32 + .30, .96, front + .11, .035, .40, .045, metal)
        shade(box(left - .08, front + .04, right + .4, front + .95), 46)

    return supports
