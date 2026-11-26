"""Street exterior of City Polyclinic 106, Admirala Cherokova 12, building 1.

Footprint way 782564081, inside clinic parcel way 559011032. The supplied
sector.osm has a 95.46 x 76.27 m oriented envelope, area 4060.96 m², three
levels, a flat roof, and no separate building parts or mapped through-passage.
The developer reports up to five levels in the complex. The canal-side image
shows three full window rows and a broken, partly windowed attic. The two
upper silhouettes, their setbacks and the window spacing are estimates.
Estimated roof heights are 11.2, 13.8 and 16.2 m. Selected focal windows
have an estimated 0.11 m recess. The base is flush with outer_district's
0 m terrain. Local slopes and thresholds have no surveyed heights.

Matched 960 x 540 GLES previews compared the generic model and this model
from the same public path at 1.65 m eye height. The developer's winter
facade photo and the canal-side photo guided the ivory ground storey under
the angled ochre corners and the interrupted sand-coloured attic. The
shared atlas still gives the glazing a cooler cast than the winter photo.
The final isolated mesh has 3,335 triangles, 6,223 distinct packed vertices
and 10,005 submitted vertices versus 986 triangles for the generic model
and 5,221 for the first custom mesh. No repeated or degenerate triangles
were found. Collision matches the original 4,060.96 m² footprint. Walkable
surfaces outside it remain controlled by the district terrain generator.

Sources (photographs inspected, not shipped):
https://bpearl.net/press-centr/novosti/v-baltiyskoy-zhemchuzhine-otkrylsya-poliklinicheskiy-kompleks/
https://bpearl.net/upload/medialibrary/a8d/s3jlmsyuufro1lme7s8l4wsschhu3mpe/2022_01_12-11_52_55AL1I7693_sayt1.jpg
https://kanoner.com/pics/2021/03/ulyca-admyrala-cherokova-dom-12-polyklynyka.jpg

Integration: precede the remaining outer facade callbacks with
    if block_n_clinic106.build_facade(m, p, key, t, base, eave):
        return True
outer_district._buildings handles the parent before generic volumes and
retains its existing block(p). This building lies outside the bake.py
skyline, so the central loop needs no call. The parcel and POIs do not emit
meshes. All construction is clipped to the building, with an opaque,
decorative ground-floor glazing motif. No road, collision or terrain writes.
"""
import math

from shapely.geometry import box
from shapely.geometry.polygon import orient

OSM_ID = '782564081'
PARCEL_ID = '559011032'

IVORY = (242, 241, 231)
OCHRE = (181, 137, 103)
SAND = (212, 164, 116)
PLINTH = (119, 84, 73)
TRIM = (124, 95, 77)
REVEAL = (150, 136, 116)
ROOF = (142, 146, 144)
GLASS = (199, 181, 154)


def _polygons(shape):
    if shape.is_empty:
        return
    if shape.geom_type == 'Polygon':
        yield shape
    else:
        for child in getattr(shape, 'geoms', ()):
            yield from _polygons(child)


class _Face:
    """Metre coordinates along a clockwise perimeter and into its facade."""
    def __init__(self, mesh, a, b):
        self.mesh = mesh
        self.a = a
        self.length = math.dist(a, b)
        self.dx = (b[0] - a[0]) / self.length
        self.dz = (b[1] - a[1]) / self.length

    def pt(self, u, y, inset=0.):
        return (self.a[0] + u*self.dx + inset*self.dz, y,
                self.a[1] + u*self.dz - inset*self.dx)

    def rect(self, u0, u1, lo, hi, color, mat=0, inset=0., sample=0):
        vs = (self.pt(u0, lo, inset), self.pt(u1, lo, inset),
              self.pt(u1, hi, inset), self.pt(u0, hi, inset))
        if mat == 39:
            # Material 39 reserves the integer part of U for the atlas swatch.
            uv = ((sample+.002, .004), (sample+.998, .004),
                  (sample+.998, .996), (sample+.002, .996))
        else:
            uv = ((u0, lo), (u1, lo), (u1, hi), (u0, hi))
        self.mesh.quad(*vs, color, mat, uv)

    def glass(self, u0, u1, lo, hi, sample, recess):
        self.rect(u0, u1, lo, hi, GLASS, 39, recess, sample)
        if recess:
            corners = ((u0, lo), (u1, lo), (u1, hi), (u0, hi))
            for a, b in zip(corners, corners[1:]+corners[:1]):
                self.mesh.quad(self.pt(*a), self.pt(*b), self.pt(*b, recess),
                               self.pt(*a, recess), REVEAL)


def _street_face(face, corner, warm, glazed_portal):
    length = face.length
    face.rect(0, length, 0., .47, PLINTH, 16)
    face.rect(0, length, 11.04, 11.2, TRIM)
    field = OCHRE if corner else IVORY
    if length < 1.75:
        face.rect(0, length, .47, 11.04, field)
        return
    face.rect(0, length, 9.94, 11.04, field)
    count = max(1, round(length / (2.10 if corner else 3.5)))
    pitch = length / count
    previous_right = 0.
    for i in range(count):
        a, b = i*pitch, (i+1)*pitch
        width = pitch * (.65 if corner else .54 if i % 3 == 0 else .60)
        left, right = (a+b-width)*.5, (a+b+width)*.5
        # Three rows of punched windows. Adjacent quads tile the elevation.
        if corner:
            # The angled ochre panel starts above an ivory ground storey.
            face.rect(previous_right, left, .47, 3.74, IVORY)
            face.rect(previous_right, left, 3.74, 9.94, field)
        else:
            face.rect(previous_right, left, .47, 9.94, field)
        portal = glazed_portal and i == count//2
        ground_color = SAND if i%3 != 1 or corner else field
        sill = .51 if portal else 1.08
        face.rect(left, right, .47, sill, ground_color)
        # Reserve deep reveals for focal windows at eye level.
        face.glass(left, right, sill, 3.06, (i+2)%4, .11 if portal or (corner and i%3 == 1) else 0.)
        face.rect(left, right, 3.06, 4.34, field)
        face.glass(left, right, 4.34, 6.55, i%4, 0.)
        face.rect(left, right, 6.55, 7.71, SAND if i%3 == 0 else field)
        face.glass(left, right, 7.71, 9.94, (i+1)%4, 0.)
        previous_right = right
    if corner:
        face.rect(previous_right, length, .47, 3.74, IVORY)
        face.rect(previous_right, length, 3.74, 9.94, field)
    else:
        face.rect(previous_right, length, .47, 9.94, field)


def _attic(mesh, volume, bottom, top):
    for part in _polygons(volume):
        for ring in (orient(part, sign=-1).exterior, *orient(part, sign=-1).interiors):
            for a, b in zip(ring.coords, list(ring.coords)[1:]):
                if math.dist(a, b) < .005:
                    continue
                face = _Face(mesh, a, b)
                length = face.length
                # Long white risers interrupt the low sand-coloured roof screen.
                color = IVORY if length > 15. or top > 14. else SAND
                face.rect(0, length, top-.14, top, TRIM)
                if length < 8.:
                    face.rect(0, length, bottom, top-.14, color)
                    continue
                count = max(1, round(length/8.))
                pitch = length/count
                face.rect(0, length, bottom, bottom+.66, color)
                face.rect(0, length, bottom+1.38, top-.14, color)
                previous_right = 0.
                for i in range(count):
                    left, right = (i+.28)*pitch, (i+.63)*pitch
                    face.rect(previous_right, left, bottom+.66, bottom+1.38, color)
                    face.glass(left, right, bottom+.66, bottom+1.38, i%4, 0.)
                    previous_right = right
                face.rect(previous_right, length, bottom+.66, bottom+1.38, color)


def build_facade(m, p, key, t, base, eave):
    """Replace the single, whole ground-level parent in the outer builder."""
    if str(key) != OSM_ID or base != 0 or p.is_empty:
        return False
    p = orient(p, sign=-1)
    x0, z0, x1, z1 = p.bounds
    for ring in (p.exterior, *p.interiors):
        for a, b in zip(ring.coords, list(ring.coords)[1:]):
            length = math.dist(a, b)
            if length < .005:
                continue
            x, z = (a[0]+b[0])/2, (a[1]+b[1])/2
            corner = abs(a[0]-b[0]) > length*.30 and abs(a[1]-b[1]) > length*.30
            warm = corner or (x > x1-3.5 and (z < z0+18. or z > z1-17.))
            portal = length > 21. and not warm
            _street_face(_Face(m, a, b), corner, warm, portal)

    # Setbacks keep the three street storeys legible beneath the roof screens.
    # Clip all guesses to the mapped perimeter, including its deep courtyard.
    spine = box(x1-24., z0, x1, z1)
    wing = box(x0, z1-20., x1, z1)
    attic = p.buffer(-.75, join_style='mitre').intersection(spine.union(wing))
    crown = attic.intersection(box(x1-18., z0+33., x1-3.6, z0+59.))
    for shell, upper, height in ((p, attic, 11.2), (attic, crown, 13.8)):
        for part in _polygons(shell.difference(upper)):
            m.slab(part, height, ROOF)
    for top in _polygons(crown):
        m.slab(top, 16.2, ROOF)
    _attic(m, attic, 11.2, 13.8)
    _attic(m, crown, 13.8, 16.2)
    return True
