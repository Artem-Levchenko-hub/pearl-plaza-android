"""Street exterior, Admirala Konovalova 6k1, kindergarten No. 89, Brigantina.

Building way 176817698 lies wholly in amenity way 172139374. The parcel is
never a mesh input. Footprint 72.49 x 29.31 m (east/south extents), 1516.32 m².
OSM and the 2013–14 construction catalogue give three floors; OSM says flat
roof. The catalogue photograph and a second exterior photograph show pale
render, sand-coloured corner bays, dark transomed windows, a charcoal tiled
plinth, broad intermediate bands and stepped parapets. Source images:
https://minstroy.gov-murman.ru/files/Katalog_SZFO_2013-2014.pdf#page=37
https://spb.ros-spravka.ru/upload/iblock/c83/%D0%B7%D0%B4%D0%B0%D0%BD%D0%B8%D0%B5.jpg
https://www.openstreetmap.org/way/176817698

Model estimates, metres above local ground: 0.52 plinth, 7.38 low roof,
11.02 upper roof. Wing divisions, roof steps, bay count, trim, colours and
materials are photographic approximations. The single flush ground-floor
motif is illustrative. Thresholds, slopes, internal rooms and real entry
locations are not encoded. All detail stays inside the OSM outline.

Address-only bake on this snapshot: 2,596 triangles (30 roof triangles),
7,788 packed vertices or 186,912 bytes before indexing, materials 0/16/39.
Both roof levels cover their cut polygons within 0.1 mm after float32
packing. Minimum triangle area is 0.0496 m². The original collision polygon
is retained. A matched 1.65 m eye-level before/after GLES preview was
compared with the catalogue exterior to check stepped eaves, ground contact,
plaster fields, dark window frames and restrained glass reflections. The
photo viewpoint is approximate. Source photographs are visual references
only; the game reuses its existing texture atlas.

Outer generator: compose the existing callback, retaining its fallback:
    def facade(m, p, key, t, base, eave):
        return (block_e_konovalova.build_facade(m, p, key, t, base, eave)
                or katernikov.build_facade(m, p, key, t, base, eave))
Use facade=facade in outer_district.build. On this OSM snapshot the building
clears the old skyline by 27.24 m. _buildings accepts True before emitting the
generic parent/parts or roof and registers its original footprint blocker once.
No changes to the central loop or any parcel, pedestrian route or terrain.
"""
import math

from shapely.geometry import Polygon
from shapely.geometry.polygon import orient

OSM_ID = '176817698'
PARCEL_ID = '172139374'

STUCCO = (237, 239, 241)
SAND = (210, 188, 177)
FASCIA = (205, 205, 203)
SILL = (166, 155, 146)
REVEAL = (111, 99, 85)
COPING = (115, 94, 77)
PLINTH = (73, 74, 73)
ROOF = (147, 150, 145)
PLINTH_HEIGHT = .52
LOW_ROOF = 7.38
HIGH_ROOF = 11.02


def _pieces(shape):
    if shape.geom_type == 'Polygon' and not shape.is_empty and shape.area > .002:
        yield shape
    elif hasattr(shape, 'geoms'):
        for piece in shape.geoms:
            yield from _pieces(piece)


def _roof_zones(p):
    # Align the photographic massing to the long, near-east/west OSM edge.
    # This keeps the exact footprint, including the recesses between wings.
    ring = list(p.exterior.coords)
    a, b = max(zip(ring, ring[1:]), key=lambda pair: math.dist(*pair))
    if b[0] < a[0]:
        a, b = b, a
    length = math.dist(a, b)
    ux, uz = (b[0] - a[0]) / length, (b[1] - a[1]) / length
    def pt(u, v):
        return a[0] + u * ux - v * uz, a[1] + u * uz + v * ux

    def strip(start, end):
        return Polygon([pt(start, 9.9), pt(end, 9.9), pt(end, 60), pt(start, 60)])

    mask = strip(-60, 14.05).union(strip(28.90, 100))
    # Cut both levels with the same lines. Subtracting the already-clipped
    # wings would re-intersect coincident OSM edges and create needle faces.
    return p.intersection(mask), p.difference(mask)


def _elevation(m, a, b, lower, upper, base, scale, ground_motif=False):
    # Exterior clockwise in the map's east/south plane. Positive inset points
    # towards the solid. Reveals are built from the aperture edge inwards.
    length = math.dist(a, b)
    if length < .03:
        return
    ux, uz = (b[0] - a[0]) / length, (b[1] - a[1]) / length

    def vertex(s, height, inset=0):
        return (a[0] + ux*s + uz*inset, base + height*scale,
                a[1] + uz*s - ux*inset)

    def panel(x0, x1, lo, hi, color, mat=0, inset=0, uv=None):
        m.quad(vertex(x0,lo,inset), vertex(x1,lo,inset),
               vertex(x1,hi,inset), vertex(x0,hi,inset), color, mat,
               uv or [(x0,lo), (x1,lo), (x1,hi), (x0,hi)])

    levels = ((PLINTH_HEIGHT,1.13,3.03,3.33), (4.09,4.39,6.43,7.21)) if lower else (
        (LOW_ROOF,7.87,9.92,10.85),)
    count = max(1, round(length / 4.35))
    pitch = length / count
    if lower:
        panel(0, length, 0, PLINTH_HEIGHT, PLINTH, 16)
        panel(0, length, 3.33, 3.43, STUCCO)
        panel(0, length, 3.43, 4.0, FASCIA)
        panel(0, length, 4.0, 4.09, STUCCO)

    for index in range(count):
        start, end = pitch*index, pitch*(index+1)
        # The catalogue shows isolated warm bays separated by long plaster
        # fields. Align the estimated bands vertically across the roof cuts.
        bay_x = a[0] + ux * (start + end) * .5
        is_corner = 410.0 < bay_x < 416.0 or 452.0 < bay_x < 459.0
        color = SAND if is_corner else STUCCO
        for bottom, sill, head, ceiling in levels:
            if pitch < 2.15:
                panel(start, end, bottom, ceiling, color)
                continue
            ground = lower and bottom == PLINTH_HEIGHT
            motif = ground and ground_motif and index == count//2
            margin = pitch * (.16 if is_corner else .23)
            left, right = start + margin, end - margin
            lo = bottom + .04 if motif else sill
            panel(start, end, bottom, lo, color)
            panel(start, left, lo, head, color)
            panel(right, end, lo, head, color)
            pane_depth = .105 if ground else 0.
            if pane_depth:
                # Taper the four opaque reveals to the dark frame visible
                # around the lower panes, reusing their existing triangles.
                front = [vertex(left,lo),vertex(right,lo),
                         vertex(right,head),vertex(left,head)]
                frame = .065
                glass_l, glass_r = left + frame, right - frame
                glass_lo, glass_hi = lo + frame, head - frame
                back = [vertex(glass_l,glass_lo,pane_depth),vertex(glass_r,glass_lo,pane_depth),
                        vertex(glass_r,glass_hi,pane_depth),vertex(glass_l,glass_hi,pane_depth)]
                for j in range(4):
                    k = (j+1)%4
                    m.quad(front[j],front[k],back[k],back[j],REVEAL)
            else:
                glass_l, glass_r, glass_lo, glass_hi = left, right, lo, head
            # Material 39 supplies a dark outer frame and transom with subdued
            # daylight reflection. Select from the existing facade atlas.
            sample = (1, 6, 4, 7, 2)[(index + int(bottom) + round(a[0])) % 5]
            window_uv = ((sample+.002,.004), (sample+.998,.004),
                         (sample+.998,.996), (sample+.002,.996))
            panel(glass_l, glass_r, glass_lo, glass_hi, (255,255,255), 39, pane_depth, window_uv)
            if is_corner:
                panel(start, end, head, ceiling, color)
            else:
                panel(start, end, head, head+.12, SILL)
                panel(start, end, head+.12, ceiling, color)
    panel(0, length, 7.21 if lower else 10.85, upper, COPING)


def build_facade(m, p, key, t, base, eave):
    """Append one whole building with its roof; leave collision to the caller."""
    if str(key) != OSM_ID or p.is_empty:
        return False
    p = orient(p, sign=-1)
    # Preserve any future surveyed height while using the photographic height
    # for the current OSM way, whose eave input is a generic floor conversion.
    scale = (eave-base)/HIGH_ROOF if t.get('height') and eave > base else 1.
    high, low = _roof_zones(p)
    edges = [(a,b) for ring in (p.exterior,*p.interiors)
             for a,b in zip(ring.coords,list(ring.coords)[1:])]
    broadest = max(edges, key=lambda pair: math.dist(*pair))
    for a,b in edges:
        _elevation(m, a, b, True, LOW_ROOF, base, scale, (a,b) == broadest)
    for piece in _pieces(low):
        m.slab(piece, base+LOW_ROOF*scale, ROOF)
    for wing in _pieces(high):
        wing = orient(wing, sign=-1)
        for ring in (wing.exterior,*wing.interiors):
            for a,b in zip(ring.coords,list(ring.coords)[1:]):
                _elevation(m, a, b, False, HIGH_ROOF, base, scale)
        m.slab(wing, base+HIGH_ROOF*scale, ROOF)
    return True
