"""Street furniture for the mapped Coffee SOS / Velomarka corner.

The existing baker owns the kiosk shells, fascia signs and round planters.
This pass adds exterior fittings only; the mapped terrace remains level and
the west coffee entrance and south bicycle-shop entrance stay unobstructed.
"""
import math

from shapely.geometry import Point, box


def decorate(m, areas, roads, block, shade, plaque):
    """Enrich the southeast kiosks, without adding another shell or sign."""
    by_id = {str(key): (tags, poly) for tags, poly, key in areas}
    cafe = by_id.get('1002818254')
    cycle_shop = by_id.get('800543654')
    terrace = by_id.get('1002818255')
    if not (cafe and cycle_shop and terrace):
        return

    # All props are deliberately inside this location's allocation.  Neither
    # the parking aisles nor the service access between the kiosks is filled.
    boundary = box(22, 486, 59, 525)
    terrace_poly = terrace[1].intersection(boundary)
    metal = (65, 73, 69)
    trim = (181, 184, 173)
    timber = (148, 113, 78)
    glass = (69, 101, 108)

    def shadow(footprint, strength=53):
        shade(footprint.intersection(boundary), strength)

    def tube(a, b, radius, color, sides=4):
        # Open-ended, low-sided tubes avoid the invisible box end caps used by
        # many small props.  The bases meet another surface at both ends.
        dx, dy, dz = (b[i] - a[i] for i in range(3))
        length = math.sqrt(dx * dx + dy * dy + dz * dz)
        if length < 1e-6:
            return
        direction = (dx / length, dy / length, dz / length)
        side = (-direction[2], 0., direction[0])
        side_length = math.hypot(side[0], side[2])
        if side_length < .001:
            side = (1., 0., 0.)
        else:
            side = tuple(v / side_length for v in side)
        other = (direction[1] * side[2] - direction[2] * side[1],
                 direction[2] * side[0] - direction[0] * side[2],
                 direction[0] * side[1] - direction[1] * side[0])

        def point(origin, angle):
            return tuple(origin[i] + radius * (side[i] * math.cos(angle)
                         + other[i] * math.sin(angle)) for i in range(3))

        for i in range(sides):
            angle = i * math.tau / sides
            after = (i + 1) * math.tau / sides
            m.quad(point(a, angle), point(a, after),
                   point(b, after), point(b, angle), color)

    def cap(x, y, z, radius, color, sides=8):
        for i in range(sides):
            a = i * math.tau / sides
            b = (i + 1) * math.tau / sides
            m.tri((x, y, z), (x + radius * math.cos(b), y,
                  z + radius * math.sin(b)),
                  (x + radius * math.cos(a), y, z + radius * math.sin(a)), color)

    # OSM 1002818255 is explicitly leisure=outdoor_seating.  Pale paving with
    # sparse joints reads as a terrace without introducing a wheelchair step.
    m.slab(terrace_poly, .018, (184, 181, 166))
    for z in (487.0, 488.5, 490.0, 491.5, 493.0, 494.5, 496.0, 497.5):
        seam = terrace_poly.intersection(box(42, z - .012, 55, z + .012))
        for poly in getattr(seam, 'geoms', [seam]):
            if poly.geom_type == 'Polygon' and not poly.is_empty:
                m.slab(poly, .021, (153, 152, 142))

    def chair(x, z, outward):
        m.box(x, .43, z, .43, .065, .48, timber)
        for dx in (-.16, .16):
            for dz in (-.18, .18):
                tube((x + dx, .025, z + dz), (x + dx, .44, z + dz), .022, metal)
        back_x = x + outward * .205
        for dz in (-.19, .19):
            tube((back_x, .44, z + dz), (back_x, .84, z + dz), .02, metal)
        m.box(back_x, .64, z, .055, .19, .46, timber)
        footprint = box(x - .25, z - .28, x + .25, z + .28)
        block(footprint)
        shadow(footprint.buffer(.08), 54)

    def table(x, z):
        m.rings([(x, .72, z, .44, .44), (x, .77, z, .44, .44)],
                (192, 178, 151), n=10)
        cap(x, .77, z, .44, (201, 186, 157), 10)
        tube((x, .06, z), (x, .72, z), .045, metal, 6)
        m.box(x, .025, z, .57, .045, .07, metal)
        m.box(x, .025, z, .07, .045, .57, metal)
        # A pair of small takeaway cups ties the furniture to the coffee kiosk.
        for dx, dz in ((-.13, .07), (.14, -.09)):
            m.rings([(x + dx, .77, z + dz, .037, .037),
                     (x + dx, .88, z + dz, .048, .048)], (223, 211, 181), n=5)
            cap(x + dx, .886, z + dz, .049, (75, 77, 66), 5)
        block(Point(x, z).buffer(.43, quad_segs=5))
        shadow(Point(x + .12, z - .08).buffer(.52, quad_segs=5), 55)
        chair(x - 1.0, z, -1)
        chair(x + 1.0, z, 1)

    # These groups leave the existing planter at (46.7, 490.7), the west
    # entrance passage, and the entire north approach to that passage clear.
    table(49.45, 488.25)
    table(51.75, 491.55)

    # The north coffee service window sits below a shallow cloth awning.
    # Facade fittings stand slightly proud of the mapped wall to avoid z-fight.
    cx0, cz0, cx1, cz1 = cafe[1].bounds
    window_left, window_right = cx0 + .65, cx1 - .65
    face_z = cz0 - .035
    m.quad((window_right, 1.13, face_z), (window_left, 1.13, face_z),
           (window_left, 2.30, face_z), (window_right, 2.30, face_z), glass)
    for x in (window_left, (window_left + window_right) / 2, window_right):
        m.box(x, 1.10, face_z - .018, .055, 1.25, .045, metal)
    for y in (1.10, 2.30):
        m.box((window_left + window_right) / 2, y, face_z - .025,
              window_right - window_left + .09, .055, .055, metal)
    m.box((window_left + window_right) / 2, 1.055, cz0 - .20,
          window_right - window_left + .15, .07, .38, timber)
    m.box(cx0 + .90, 1.82, face_z - .055, .42, .32, .025, (172, 160, 131))
    for i in range(3):
        m.box(cx0 + .90, 2.04 - i * .075, face_z - .072,
              .29 - i * .025, .017, .012, (82, 88, 75))

    awning_left, awning_right = cx0 + .35, cx1 - .35
    for i in range(6):
        left = awning_left + (awning_right - awning_left) * i / 6
        right = awning_left + (awning_right - awning_left) * (i + 1) / 6
        color = (213, 204, 174) if i % 2 else (92, 108, 86)
        m.quad((left, 2.79, cz0 - .035), (right, 2.79, cz0 - .035),
               (right, 2.57, cz0 - 1.08), (left, 2.57, cz0 - 1.08), color)
        m.quad((left, 2.57, cz0 - 1.08), (right, 2.57, cz0 - 1.08),
               (right, 2.42, cz0 - 1.08), (left, 2.42, cz0 - 1.08), color)
    shadow(box(awning_left + .17, cz0 - 1.27, awning_right + .17, cz0), 40)

    # The west-side glazed coffee entrance opens into the mapped terrace.
    door_z, door_half = cz1 - 1.55, .52
    wall_x = cx0 - .038
    m.quad((wall_x, .04, door_z - door_half), (wall_x, .04, door_z + door_half),
           (wall_x, 2.26, door_z + door_half), (wall_x, 2.26, door_z - door_half), glass)
    for z in (door_z - door_half, door_z + door_half):
        m.box(wall_x - .018, .035, z, .055, 2.28, .055, trim)
    m.box(wall_x - .018, 2.26, door_z, .055, .055, 1.10, trim)
    m.box(wall_x - .065, .92, door_z + .32, .055, .29, .035, (201, 200, 180))

    # Velomarka already has its south fascia and counter.  Put the entrance
    # just west of that counter and add glazing above the existing shelf.
    vx0, vz0, vx1, vz1 = cycle_shop[1].bounds
    shop_z = vz1 + .035
    door_x = vx0 + .74
    m.quad((door_x - .51, .035, shop_z), (door_x + .51, .035, shop_z),
           (door_x + .51, 2.28, shop_z), (door_x - .51, 2.28, shop_z), glass)
    for x in (door_x - .51, door_x + .51):
        m.box(x, .035, shop_z + .017, .06, 2.30, .05, trim)
    m.box(door_x, 2.28, shop_z + .017, 1.08, .06, .05, trim)
    m.box(door_x + .33, .94, shop_z + .065, .035, .30, .055, trim)
    left, right = vx0 + 1.52, vx1 - .30
    m.quad((left, 1.17, shop_z), (right, 1.17, shop_z),
           (right, 2.69, shop_z), (left, 2.69, shop_z), (61, 88, 94))
    for x in (left, (left + right) / 2, right):
        m.box(x, 1.15, shop_z + .018, .055, 1.59, .05, trim)
    m.box((left + right) / 2, 2.69, shop_z + .018, right - left, .06, .05, trim)

    # East-side bicycle display: a single bike leaves a broad apron beside the
    # mapped parking aisle, unlike a row of display stock across the entrance.
    bike_x, bike_z = vx1 + .72, vz0 + 4.5
    wheels = [(bike_x, .37, bike_z - .60), (bike_x, .37, bike_z + .60)]
    for x, y, z in wheels:
        for i in range(12):
            a, b = i * math.tau / 12, (i + 1) * math.tau / 12
            def rim(radius, angle):
                return (x, y + radius * math.sin(angle), z + radius * math.cos(angle))
            m.quad(rim(.35, a), rim(.35, b), rim(.292, b), rim(.292, a), (39, 43, 42))
            if i % 3 == 0:
                tube((x, y, z), rim(.295, a), .005, (163, 167, 157))
    crank = (bike_x, .34, bike_z - .04)
    saddle = (bike_x, .83, bike_z - .22)
    head = (bike_x, .80, bike_z + .36)
    for a, b in ((wheels[0], crank), (wheels[0], saddle), (saddle, crank),
                 (saddle, head), (crank, head), (head, wheels[1])):
        tube(a, b, .024, (145, 78, 59))
    tube(head, (bike_x, 1.0, bike_z + .34), .021, trim)
    m.box(bike_x, .985, bike_z + .34, .42, .035, .045, metal)
    m.box(bike_x, .83, bike_z - .22, .18, .055, .25, (43, 47, 43))
    tube(crank, (bike_x + .13, .23, bike_z + .03), .018, trim)
    m.box(bike_x + .13, .22, bike_z + .03, .13, .025, .07, metal)
    tube((bike_x, .35, bike_z - .18), (bike_x + .22, .03, bike_z - .28), .014, metal)
    block(box(bike_x - .25, bike_z - 1, bike_x + .25, bike_z + 1))
    shadow(box(bike_x - .21, bike_z - .96, bike_x + .42, bike_z + .88), 56)

    # OSM explicitly maps service:bicycle:pump=yes.  Its hanging hose stays
    # next to the shop wall instead of trailing across a pedestrian route.
    pump_x, pump_z = vx1 + .62, vz1 - 1.1
    m.box(pump_x, .025, pump_z, .38, .07, .31, metal)
    m.rings([(pump_x, .095, pump_z, .065, .065),
             (pump_x, .78, pump_z, .065, .065)], (170, 62, 44), n=6)
    tube((pump_x, .76, pump_z), (pump_x, 1.0, pump_z), .022, trim)
    m.box(pump_x, .98, pump_z, .43, .055, .075, metal)
    hose = [(pump_x + .07, .68, pump_z), (pump_x + .24, .50, pump_z + .02),
            (pump_x + .22, .12, pump_z + .02), (pump_x + .11, .19, pump_z + .02)]
    for a, b in zip(hose, hose[1:]):
        tube(a, b, .014, (45, 48, 45))
    block(box(pump_x - .22, pump_z - .18, pump_x + .29, pump_z + .18))
    shadow(Point(pump_x + .12, pump_z - .09).buffer(.25, quad_segs=4), 55)
