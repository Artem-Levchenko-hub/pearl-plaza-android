"""Offline navigation map. Each pixel is one metre east/south of its saved origin."""
import json
import math

from PIL import Image, ImageDraw


GROUND = (93, 105, 100)
GRASS = (77, 119, 83)  # DistrictMap.grass samples this precise colour for footsteps.
WATER = (50, 108, 132)
PARKING = (109, 116, 113)
PATH = (161, 168, 155)
STREET = (201, 202, 190)
BUILDING = (60, 72, 72)
PLAZA = (201, 162, 93)
BRIDGE_EDGE = (86, 77, 59)
BRIDGE = (217, 199, 152)


class MapImage:
    def __init__(self, origin, size):
        self.origin = origin
        self.image = Image.new('RGB', size, GROUND)
        self.draw = ImageDraw.Draw(self.image)

    def points(self, ring):
        x0, z0 = self.origin
        return [(round(x-x0), round(z-z0)) for x, z in ring.coords]

    def fill(self, shape, color):
        if shape.is_empty:
            return
        if shape.geom_type != 'Polygon':
            for child in getattr(shape, 'geoms', ()):
                self.fill(child, color)
            return
        outer = self.points(shape.exterior)
        if not shape.interiors:
            self.draw.polygon(outer, fill=color)
            return
        # Keep the underlying surface visible through courtyards and islands.
        mask = Image.new('1', self.image.size)
        pen = ImageDraw.Draw(mask)
        pen.polygon(outer, fill=1)
        for inner in shape.interiors:
            pen.polygon(self.points(inner), fill=0)
        self.image.paste(color, (0, 0, *self.image.size), mask)

    def paint_areas(self, areas):
        for tags, polygon, _ in areas:
            if (tags.get('landuse') in ('grass', 'meadow', 'forest', 'village_green')
                    or tags.get('leisure') in ('garden', 'park')
                    or tags.get('natural') in ('wood', 'scrub', 'grassland')):
                self.fill(polygon, GRASS)
        for tags, polygon, _ in areas:
            if tags.get('parking') == 'surface' or tags.get('amenity') == 'parking' and tags.get('parking') in (None, 'lane', 'street_side'):
                self.fill(polygon, PARKING)
            if tags.get('area:highway') in ('footway', 'pedestrian', 'cycleway') or tags.get('highway') == 'pedestrian' and tags.get('area') == 'yes':
                self.fill(polygon, PATH)

    def paint_buildings(self, areas):
        for tags, polygon, key in areas:
            if tags.get('building') not in (None, 'no', 'roof') and tags.get('location') != 'underground':
                self.fill(polygon, PLAZA if str(key) == '168301122' else BUILDING)

    def save(self, assets):
        self.image.save(assets / 'district.png', optimize=True)
        (assets / 'district.json').write_text(json.dumps({'origin': self.origin}), encoding='utf-8')


def render(assets, areas, roads, test):
    """Retain the old local bake entry point for standalone central-block builds."""
    sheet = MapImage((-340, 170), (560, 480))
    sheet.paint_areas(areas)
    for tags, polygon, _ in areas:
        if tags.get('natural') == 'water':
            sheet.fill(polygon, WATER)
    for foot, _, _, surface, _ in roads:
        sheet.fill(surface, PATH if foot else STREET)
    sheet.paint_buildings(areas)
    sheet.save(assets)


def render_full(assets, xml, local, boundary, features=None):
    """Draw the whole playable polygon from the same geometry as the outer bake."""
    import outer_district

    margin = 12
    x0, z0, x1, z1 = boundary.bounds
    left = math.floor(x0)-margin
    top = math.floor(z0)-margin
    size = (math.ceil(x1)+margin-left+1, math.ceil(z1)+margin-top+1)
    sheet = MapImage((left, top), size)
    areas, roads, _ = features if features is not None else outer_district.read_features(xml, local, boundary)
    sheet.paint_areas(areas)
    for tags, line, width, _ in roads:
        if tags.get('bridge') in (None, 'no'):
            color = PATH if tags.get('highway') in outer_district.FOOTWAYS else STREET
            sheet.fill(line.buffer(width/2, quad_segs=2), color)

    # Water covers roads that end at, or extend just under, the bank. Repaint
    # actual deck polygons last, exactly where World has a traversable opening.
    water, decks = outer_district.water_mask(areas, roads, boundary)
    sheet.fill(water, WATER)
    sheet.paint_buildings(areas)
    if not decks.is_empty:
        sheet.fill(decks.buffer(.7, quad_segs=2), BRIDGE_EDGE)
        sheet.fill(decks, BRIDGE)
    sheet.save(assets)
