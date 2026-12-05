"""Flush drainage and layered concrete for the Matisov Canal walk."""


def bridge_gullies(length, cuts):
    """Locate the western inlets seen on the 2026 Katernikov street panoramas."""
    # Distances and casting dimensions are estimates on the OSM axis.
    straight_faces = [(a, b) for a, b in zip(cuts, cuts[1:])
                      if b <= length / 2 - 10. or a >= length / 2 + 10.]
    spans = set()
    for fraction in (.034, .24, .35, .962):
        centre = length * fraction
        a, b = centre - .18, centre + .18
        if 3. < a < b < length - 3. and any(lo <= a and b <= hi for lo, hi in straight_faces):
            spans.add((a, b))
    return spans


def recessed_grate(mesh, point, a, b, left, right):
    """Fill one rectangular road cut with a flush metal frame and recessed slots."""
    rim = .026
    lo, hi = a + rim, b - rim
    inner_left, inner_right = left + rim, right - rim
    depth = -.016

    def surface(start, end, west, east, height, color):
        mesh.quad(point(start, east, height), point(end, east, height),
                  point(end, west, height), point(start, west, height), color)

    steel = (100, 104, 102)
    surface(a, b, left, inner_left, 0., steel)
    surface(a, b, inner_right, right, 0., steel)
    surface(a, lo, inner_left, inner_right, 0., steel)
    surface(hi, b, inner_left, inner_right, 0., steel)
    surface(lo, hi, inner_left, inner_right, depth, (48, 51, 49))
    corners = ((lo, inner_left), (hi, inner_left), (hi, inner_right), (lo, inner_right))
    for (s, d), (t, e) in zip(corners, corners[1:] + corners[:1]):
        mesh.quad(point(s, d, depth), point(t, e, depth),
                  point(t, e, 0.), point(s, d, 0.), (68, 73, 71))

    pitch = (hi - lo) / 7
    for i in range(1, 7):
        station = lo + i * pitch
        start, end = station - .011, station + .011
        surface(start, end, inner_left, inner_right, 0., (121, 123, 116))
        for edge in (start, end):
            mesh.quad(point(edge, inner_left, depth), point(edge, inner_right, depth),
                      point(edge, inner_right, 0.), point(edge, inner_left, 0.), (80, 85, 82))


def concrete_riser(mesh, bottom, top, u):
    """Draw the exposed tread slab and the shaded joint below it on one face."""
    # Use a fraction of the rise on short end faces so all layers meet.
    slab_lower = []
    joint_lower = []
    for low, high in zip(bottom, top):
        x, y, z = high
        rise = y - low[1]
        slab = min(.040, rise * .40)
        joint = min(.010, rise * .12)
        slab_lower.append((x, y - slab, z))
        joint_lower.append((x, y - slab - joint, z))
    u0, u1 = u
    mesh.quad(*bottom, joint_lower[1], joint_lower[0], (153, 151, 145), 23,
              [(u0, .08), (u1, .08), (u1, .76), (u0, .76)])
    mesh.quad(*joint_lower, slab_lower[1], slab_lower[0], (115, 116, 108))
    mesh.quad(*slab_lower, top[1], top[0], (178, 176, 165))
