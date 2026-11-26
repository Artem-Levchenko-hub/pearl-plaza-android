"""Furniture observed on Katernikov Street in the 2026 panoramas.

Positions are fitted to the OSM paths. Heights and small dimensions are estimates.
"""
import math

from shapely.geometry import Point, box


def has_room(site, roads, points, amenities=()):
    # Keep the mapped road or path width and an extra runner radius clear.
    return not any(line.distance(site) < width * .5 + .30 for _, line, width, _ in roads) and not any(
        tags.get('amenity') in amenities and site.distance(Point(pos)) < 1.2
        for tags, pos, _ in points
    )


def stone_bin(m, x, z, block):
    body = box(x-.22, z-.22, x+.22, z+.22)
    opening = box(x-.165, z-.165, x+.165, z+.165)
    for bottom, top, color in ((0.,.40,(142,146,145)),(.40,.46,(57,78,95)),(.46,.56,(158,162,158))):
        m.walls(body, bottom, top, color)
    m.slab(body.difference(opening), .56, (159,164,157))
    m.walls(opening, .43, .56, (68,72,72))
    m.slab(opening, .43, (54,56,56))
    block(body)


def planter(m, x, z, block):
    levels = [(x,h,z,r,r) for h,r in ((0.,.25),(.06,.31),(.25,.34),(.31,.32))]
    m.rings(levels, (176,175,162), n=12)
    rim = Point(x,z).buffer(.32, quad_segs=3)
    soil = Point(x,z).buffer(.266, quad_segs=3)
    m.slab(rim.difference(soil), .31, (180,178,165))
    m.walls(soil, .265, .31, (126,121,108))
    m.slab(soil, .265, (81,84,60))
    for dx, dz in ((-.11,.073),(.08,.08),(.06,-.09)):
        m.box(x+dx, .266, z+dz, .087, .035, .082, (171,145,57))
    block(Point(x,z).buffer(.34, quad_segs=3), .31, step=False)


def bench(m, x, z, block):
    wood = ((134,76,57),(149,86,63),(140,80,59))
    metal = (81,89,87)
    for j, color in enumerate(wood):
        m.box(x, .42, z + (j-1)*.142, 1.7, .049, .129, color)
        m.box(x, .548+j*.103, z+.205, 1.7, .091, .044, color)
    for dx in (-.61,.61):
        m.box(x+dx, 0., z, .061, .427, .383, metal)
        m.box(x+dx, .398, z+.213, .053, .462, .053, metal)
    block(box(x-.88, z-.27, x+.88, z+.27))

def shelter(m, x, z, block):
    # The street-facing side is open, with a bench and a segmented rear screen.
    # Match the standard shelter's jump clearance above its bench.
    base, roof = .043, 3.62
    frame = (115,129,126)
    rear = x + .61
    m.box(x, base+roof, z, 1.42, .079, 4.52, (138,145,138))
    m.box(x-.672, base+roof-.028, z, .061, .052, 4.52, frame)
    for xx, sides in ((x-.60,(-2.11,2.11)),(rear,(-2.11,0.,2.11))):
        for offset in sides:
            zz = z + offset
            m.box(xx, base, zz, .059, roof, .059, frame)
            block(box(xx-.032, zz-.032, xx+.032, zz+.032))
    for height in (.34, roof-.18):
        m.box(rear, base+height, z, .051, .045, 4.23, frame)
    uv = [(math.pi, 0.)] * 4
    for a, b in ((-2.08,-.03),(.03,2.08)):
        m.quad((rear,base+.385,z+a),(rear,base+.385,z+b),
               (rear,base+roof-.18,z+b),(rear,base+roof-.18,z+a),(205,221,219),27,uv)
    block(box(rear-.027, z-2.11, rear+.027, z+2.11))
    for offset in (-.075,.035,.145):
        m.box(x+offset, base+.41, z, .097, .043, 2.56, (134,133,112))
    for offset in (-.92,.92):
        m.box(x+.037, base, z+offset, .285, .412, .061, frame)
    block(box(x-.13, z-1.28, x+.20, z+1.28), base+.453)
