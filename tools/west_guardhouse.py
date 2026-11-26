"""Small gate cabin, OSM way 800523670, south of Petergofskoye 57/59.

OSM supplies its 1.47 x 1.99 m footprint and building=guardhouse only:
https://www.openstreetmap.org/way/800523670
Height, openings and neutral panel colours are estimates, not surveyed details.
"""
import math

from shapely.geometry.polygon import orient


OSM_ID = '800523670'
HEIGHT = 2.55
PANEL = (194, 196, 189)
FRAME = (77, 84, 83)
GLASS = (111, 140, 146)
ROOF = (123, 131, 129)


def build(m, footprint, key):
    """Replace only this cabin; keep every wall and roof inside its OSM plan."""
    if str(key) != OSM_ID:
        return False
    p = orient(footprint, sign=1)
    m.slab(p, .05, FRAME)
    corners = list(p.exterior.coords)
    east = max((a[0] + b[0]) / 2 for a, b in zip(corners, corners[1:]))
    for a, b in zip(corners, corners[1:]):
        length = math.dist(a, b)
        ux, uz = (b[0] - a[0]) / length, (b[1] - a[1]) / length

        def pt(s, y, inset=0.):
            return (a[0] + ux*s - uz*inset, y,
                    a[1] + uz*s + ux*inset)

        def face(left, right, lo, hi, color, material=0, inset=0.):
            m.quad(pt(left, lo, inset), pt(right, lo, inset),
                   pt(right, hi, inset), pt(left, hi, inset), color, material,
                   ((left, lo), (right, lo), (right, hi), (left, hi)))

        # An east-facing door serves the drive. The other three elevations
        # have waist-high panels and separate, slightly recessed glazing.
        door = abs((a[0] + b[0]) / 2 - east) < .01
        left, right = ((length-.78)/2, (length+.78)/2) if door else (.12, length-.12)
        sill, head = (.06 if door else .95), 2.23
        face(.045, left, .05, 2.39, PANEL)
        face(right, length-.045, .05, 2.39, PANEL)
        if sill > .05:
            face(left, right, .05, sill, PANEL)
        face(left, right, head, 2.39, PANEL)
        face(left, left+.055, sill, head, FRAME, inset=.008)
        face(right-.055, right, sill, head, FRAME, inset=.008)
        face(left+.055, right-.055, sill, sill+.055, FRAME, inset=.008)
        face(left+.055, right-.055, head-.065, head, FRAME, inset=.008)
        glass_sill = 1.02 if door else sill+.065
        if door:
            face(left+.055, right-.055, sill+.055, .97, ROOF, inset=.016)
            face(left+.055, right-.055, .97, glass_sill, FRAME, inset=.008)
        face(left+.055, right-.055, glass_sill, head-.065, GLASS, 4, .025)
        if not door:
            middle = (left+right)/2
            face(middle-.023, middle+.023, sill+.04, head-.04, FRAME, inset=.012)
        else:
            face(right-.12, right-.085, 1.04, 1.21, (179, 184, 181), inset=.005)
        # Narrow vertical corner profiles, distinct from the panel material.
        face(0, .045, .05, 2.39, FRAME)
        face(length-.045, length, .05, 2.39, FRAME)
    # A shallow continuous metal cap replaces the apartment-style parapet.
    m.walls(p, 2.39, 2.49, FRAME)
    m.slab(p, 2.49, ROOF)
    inner = p.buffer(-.035, join_style='mitre')
    m.walls(inner, 2.49, HEIGHT, ROOF)
    m.slab(inner, HEIGHT, ROOF)
    return True
