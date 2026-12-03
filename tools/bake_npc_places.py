"""Bake NPC destinations from the district's OSM extract and playable geometry.

© OpenStreetMap contributors, ODbL 1.0 (openstreetmap.org/copyright).
The source extract is tools/sector.osm.gz. OSM tenant names reflect that snapshot.
The mall's public visitor scheme supplies current name and floor facts in
tools/plaza_mall_directory.json. The approach positions use baked collision,
parked vehicles, walking routes, and the modeled public entrances and decks.
"""
import argparse
from collections import Counter, defaultdict
from dataclasses import dataclass
import gzip
from hashlib import sha256
import json
import math
from pathlib import Path
import re
import struct
from tempfile import TemporaryDirectory
from xml.etree import ElementTree

from shapely.geometry import LineString, Point, Polygon, box
from shapely.ops import nearest_points, unary_union
from shapely.prepared import prep
from shapely.strtree import STRtree

import embankment
import kb_storefront
import outer_district
from bake_pedestrian_routes import ROAD_MARGIN, local, polygons
from vehicle_spawns import footprint


ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'app/src/main/assets'
MALL_DIRECTORY = ROOT / 'tools/plaza_mall_directory.json'
MALL_DISPLAY_ADDRESS = 'Петергофское шоссе, 51А'  # https://pearlplaza.ru/stores/
PORTAL_NAMES = {
    'S_MAIN': 'Южный вход', 'S_EAST': 'Юго-восточный вход',
    'N_MAIN': 'Северный вход', 'N_WEST': 'Северо-западный вход',
}
NO_APPROACH = 'Доступный проход к точке на игровой карте не найден'
MALL_ZONES = (
    ('game-plaza-info', 'Стойка информации Плазы', 'information',
     ('Инфостойка', 'Стойка информации', 'Справочная Плазы'), 1, ((-59.7, 0., 419.25, 0.),)),
    ('game-plaza-gallery', 'Галерея Плазы', 'gallery',
     ('Торговая галерея', 'Галерея на втором этаже', 'Галерея'), 2, ((-48.085, 5.1, 425.95, 0.),)),
    ('game-plaza-food-court', 'Фудкорт Плазы', 'food_court',
     ('Фудкорт', 'Фуд-корт', 'Ресторанный дворик'), 3,
     ((-65.8, 10.2, 412.75, 0.), (-58., 10.2, 379.32, 0.))),
)
MALL_PUBLIC_AREA = {
    'information': 'До общей зоны первого этажа',
    'gallery': 'До общей галереи второго этажа',
    'food_court': 'До общей зоны третьего этажа',
}
# Ground-level story markers from BirthdayScenario.Stage. These are authored
# approaches to the in-game doors, rather than inferred OSM door locations.
STORY_ENTRANCES = (
    ('game-denis-entrance', 'улица Адмирала Трибуца, 10', 'Подъезд 6', 'Дом Дениса', (344.537235, 166.780770)),
    ('game-grisha-entrance', 'улица Адмирала Черокова, 22 литА', 'Подъезд 5', 'Подъезд Гриши', (-558.25, 267.87)),
)
MODELED_APPROACHES = {
    'n7515227519': ((kb_storefront.DOOR_X, 198.09), 'У двери с южного торца'),
    'n7048704117': ((54.3146, -235.8752), 'У главного входа'),  # surveyed n11056632465
    'w172136324': ((421.35, 160.40), ''),  # EasterEggCheckpoint.ELEPHANT
}

# Category keys used by the in-game search and readable names for unnamed places.
SHOP_TYPES = {
    'mall': ('mall', 'Торговый центр'), 'supermarket': ('supermarket', 'Супермаркет'),
    'convenience': ('convenience', 'Продуктовый магазин'), 'bakery': ('bakery', 'Пекарня'),
    'outpost': ('outpost', 'Пункт выдачи'), 'alcohol': ('alcohol', 'Алкомаркет'),
    'wine': ('alcohol', 'Винный магазин'), 'florist': ('florist', 'Цветочный магазин'),
    'optician': ('optician', 'Оптика'), 'hairdresser': ('hairdresser', 'Парикмахерская'),
    'electronics': ('electronics', 'Магазин электроники'), 'mobile_phone': ('electronics', 'Салон связи'),
    'clothes': ('clothing', 'Магазин одежды'),
}
SHOP_LABELS = {
    'bathroom_furnishing': 'Магазин сантехники', 'beauty': 'Салон красоты', 'bed': 'Магазин кроватей',
    'beverages': 'Магазин напитков', 'bicycle': 'Веломагазин', 'books': 'Книжный магазин',
    'butcher': 'Мясной магазин', 'car_repair': 'Автосервис', 'confectionery': 'Кондитерская',
    'copyshop': 'Копицентр', 'cosmetics': 'Магазин косметики', 'craft': 'Магазин для творчества',
    'curtain': 'Магазин штор', 'deli': 'Гастроном', 'doityourself': 'Строительный магазин',
    'dry_cleaning': 'Химчистка', 'e-cigarette': 'Вейп-шоп', 'fishing': 'Рыболовный магазин',
    'furniture': 'Мебельный магазин', 'gift': 'Магазин подарков', 'greengrocer': 'Овощной магазин',
    'hardware': 'Хозяйственный магазин', 'houseware': 'Товары для дома', 'jewelry': 'Ювелирный магазин',
    'kiosk': 'Киоск', 'massage': 'Массажный салон', 'medical_supply': 'Ортопедический салон',
    'pawnbroker': 'Ломбард', 'pet': 'Зоомагазин', 'seafood': 'Рыбный магазин', 'shoes': 'Обувной магазин',
    'sports': 'Спортивный магазин', 'tailor': 'Ателье', 'tiles': 'Магазин плитки',
    'tobacco': 'Табачный магазин', 'toys': 'Магазин игрушек', 'travel_agency': 'Турагентство',
}
AMENITIES = {
    'atm': ('atm', 'Банкомат'), 'bank': ('bank', 'Банк'), 'bar': ('bar', 'Бар'),
    'cafe': ('cafe', 'Кафе'), 'restaurant': ('restaurant', 'Ресторан'), 'fast_food': ('fast_food', 'Фастфуд'),
    'pharmacy': ('pharmacy', 'Аптека'), 'clinic': ('clinic', 'Клиника'), 'doctors': ('clinic', 'Медцентр'),
    'hospital': ('hospital', 'Больница'), 'school': ('school', 'Школа'),
    'kindergarten': ('kindergarten', 'Детский сад'), 'childcare': ('kindergarten', 'Детский центр'),
    'training': ('school', 'Учебный центр'), 'language_school': ('school', 'Языковая школа'),
    'dancing_school': ('sport', 'Школа танцев'), 'parking': ('parking', 'Парковка'),
    'charging_station': ('service', 'Зарядная станция'), 'cinema': ('cinema', 'Кинотеатр'),
    'fire_station': ('service', 'Пожарная часть'), 'fountain': ('landmark', 'Фонтан'),
    'place_of_worship': ('landmark', 'Храм'), 'police': ('service', 'Полиция'),
    'post_office': ('service', 'Почта'), 'hookah_lounge': ('bar', 'Кальянная'),
    'social_facility': ('service', 'Социальный центр'), 'veterinary': ('clinic', 'Ветклиника'),
    'theatre': ('landmark', 'Театр'), 'photo_booth': ('service', 'Фотобудка'),
    'toilets': ('service', 'Туалет'),
}
LEISURE = {
    'park': ('park', 'Парк'), 'garden': ('park', 'Сад'), 'dog_park': ('park', 'Площадка для собак'),
    'playground': ('playground', 'Детская площадка'), 'pitch': ('sport', 'Спортивная площадка'),
    'fitness_station': ('sport', 'Уличные тренажёры'), 'fitness_centre': ('fitness', 'Фитнес-клуб'),
    'sports_centre': ('sport', 'Спортивный центр'), 'dance': ('sport', 'Школа танцев'),
    'amusement_arcade': ('service', 'Игровой клуб'), 'adult_gaming_centre': ('service', 'Игровой клуб'),
}
SPORTS = {'soccer': 'Футбольная площадка', 'basketball': 'Баскетбольная площадка',
          'tennis': 'Теннисный корт', 'table_tennis': 'Настольный теннис',
          'chess': 'Шахматы', 'fitness': 'Уличные тренажёры', 'athletics': 'Легкоатлетическая площадка'}
SPOKEN_NAMES = {
    'красное белое': ('КБ', 'К Б', 'К и Б', 'Ка бэ', 'Красное и Белое'),
    'пятерочка': ('Пятёрка',),
    'супер лента': ('Лента',), 'сбер': ('Сбербанк',),
    'трц жемчужная плаза': ('Жемчужная Плаза', 'Pearl Plaza', 'Плаза'),
    'desport': ('Деспорт', 'Декатлон'), 'ddx fitness': ('ДДХ Фитнес', 'ДД Икс Фитнес'),
    'love republic': ('Лав Репаблик',), 'colin s': ('Колинс',), 'o stin': ('Остин',),
    'mango': ('Манго',), 'ecco': ('Экко',), 'lime': ('Лайм',), 'sokolov': ('Соколов',),
    'sunlight': ('Санлайт',), 'askona': ('Аскона',), 'cdek': ('СДЭК',),
    'fix price': ('Фикс Прайс',), 'wildberries': ('Вайлдберриз', 'ВБ'), 'ozon': ('Озон',),
    'ozon fresh': ('Озон Фреш',), 'cofix': ('Кофикс',), 'one price coffee': ('Ван Прайс Кофе',),
    'iport': ('Айпорт', 'iPort - Apple Premium Reseller'), 'yves rocher': ('Ив Роше',),
    'xiaomi': ('Сяоми', 'Ксиаоми'), 'gloria jeans': ('Глория Джинс',),
    'befree': ('Бифри',), 'kuchenland': ('Кюхенленд',), 'reserved': ('Резервед',),
    'henderson': ('Хендерсон',), 'adidas': ('Адидас',), 'reebok': ('Рибок',),
}
MALL_NAME_VARIANTS = {
    'barbershop поддубный': ('Поддубный',), 'fun day': ('FunDay',), 'люди любят': ('ЛюдиЛюбят',),
    'чайхана пахвала': ('Пахвала',), 'kuchenland home': ('Kuchenland', 'Кюхенленд'),
}
PARKED_SIZE = {  # RideSystem.Model, width and length in metres
    'car': (1.87, 4.24), 'sedan': (2.127, 4.797), 'hatchback': (2.084, 4.097),
    'suv': (2.288, 4.947), 'sports_car': (2.231, 4.697),
    'bicycle': (.60, 1.82), 'scooter': (.51, 1.14),
}
ADDRESS_KEYS = ('addr:street', 'addr:place')
UNTAGGED = (None, 'no', 'disused', 'vacant')


@dataclass(frozen=True)
class Feature:
    id: str
    tags: dict
    shape: object

    @property
    def point(self):
        if 'LineString' in self.shape.geom_type:
            return self.shape.interpolate(.5, normalized=True)
        return self.shape.representative_point()

    @property
    def address(self):
        street = next((self.tags[key] for key in ADDRESS_KEYS if self.tags.get(key)), '')
        number = self.tags.get('addr:housenumber', '')
        return f'{clean(street)}, {clean(number)}' if street and number else ''


def clean(text):
    return ' '.join(text.split())


def norm(text):
    return clean(re.sub(r'[^\w\d]+', ' ', text.casefold().replace('ё', 'е')))


def names(tags, label, *, atms=False):
    result = [clean(alias) for key in ('name:ru', 'name', 'brand:ru', 'brand', 'name:en', 'short_name', 'official_name',
                                       'alt_name', 'old_name', 'loc_name')
              for alias in tags.get(key, '').split(';') if alias.strip()]
    if atms and result and 'банкомат' not in norm(result[0]):
        result.insert(0, f'Банкомат {result[0]}')
    if not result:
        result.append(label)
    for name in tuple(result):
        result.extend(SPOKEN_NAMES.get(norm(name), ()))
    result.append(label)
    return list({name: None for name in result if name})


def category(tags, named):
    transport = tags.get('public_transport')
    if transport in ('platform', 'stop_position', 'station') or tags.get('highway') == 'bus_stop':
        return 'stop', 'Остановка'
    amenity = tags.get('amenity')
    if amenity in AMENITIES:
        return AMENITIES[amenity]
    shop = tags.get('shop')
    if shop not in UNTAGGED:
        kind = shop.split(';', 1)[0]
        return SHOP_TYPES.get(kind, ('shop', SHOP_LABELS.get(kind, 'Магазин')))
    healthcare = tags.get('healthcare')
    if healthcare == 'laboratory':
        return 'laboratory', 'Медицинская лаборатория'
    if healthcare in AMENITIES:
        return AMENITIES[healthcare]
    leisure = tags.get('leisure')
    if leisure in LEISURE:
        result, label = LEISURE[leisure]
        return result, SPORTS.get(tags.get('sport'), label) if result == 'sport' else label
    if tags.get('place') == 'square':
        return 'square', 'Площадь'
    if tags.get('man_made') == 'bridge':
        return 'bridge', 'Мост'
    if (tags.get('waterway') in ('canal', 'river') or tags.get('water') == 'canal'
            or tags.get('natural') == 'water' and 'канал' in norm(tags.get('name', '')).split()):
        return ('canal', 'Канал') if named else None
    if tags.get('highway') in (*outer_district.MAJOR, 'residential', 'living_street', 'pedestrian'):
        return ('street', 'Улица') if named else None
    if not named:
        return None
    if tags.get('landuse') == 'residential':
        return 'residential', 'Жилой комплекс'
    if tags.get('craft') or tags.get('office') or tags.get('club'):
        return 'service', 'Организация'
    return 'landmark', 'Достопримечательность'


def route_lines(path):
    """Use the exact NPR1 route vertices loaded by the NPC runtime."""
    data = path.read_bytes()
    magic, count = struct.unpack_from('>4sH', data)
    if magic != b'NPR1' or not count:
        raise ValueError(f'Invalid pedestrian route pack: {path}')
    starts = 6
    result = []
    for _ in range(count):
        size = data[starts]
        starts += 1
        end = starts + 8 * size
        result.append(LineString(struct.iter_unpack('>ff', data[starts:end])))
        starts = end
    if starts != len(data):
        raise ValueError(f'Invalid pedestrian route payload: {path}')
    return result


class WalkingSpace:
    def __init__(self, world, boundary, areas, roads, walkways):
        non_steps = []
        self.steps = []
        bridge = outer_district.valaam_bridge.find(areas, roads)
        for rings, height, *step in world['raised']:
            for polygon in polygons([rings]):
                bridge_deck = (bridge is not None and bridge.footprint.covers(polygon.representative_point())
                               and polygon.area > .25 and height < 1.)
                if (step and not step[0]) or (height > .17 and not bridge_deck):
                    non_steps.append(polygon)
                else:
                    self.steps.append((polygon, height))
        self.step_index = STRtree([p for p, _ in self.steps])
        self.supports = [(box(x0, z0, x1, z1), y) for x0, z0, x1, z1, y in world['supports']]
        parked = [footprint(x, z, heading, *PARKED_SIZE[model])
                  for _, model, _, x, z, heading in world.get('vehicles', []) if model in PARKED_SIZE]
        walls = [rings for rings, low, high in world.get('interior', {}).get('walls', []) if low < 1.85 and high > .17]
        solid = unary_union([*polygons(world['obstacles']), *polygons(walls),
                             *polygons(world.get('water', {}).get('areas', [])), *non_steps, *parked])
        clear = boundary.buffer(-.75).difference(solid.buffer(.43, quad_segs=3))
        drives = unary_union([outer_district._corridor(line, width + 2 * ROAD_MARGIN)
                              for tags, line, width, _ in roads if tags['highway'] not in outer_district.FOOTWAYS])
        self.clear = prep(clear)
        self.sidewalk = clear.difference(drives)
        self.paths = STRtree(walkways)
        points = sorted({tuple(point) for line in walkways for point in line.coords})
        self.vertices = STRtree([p for point in points if self.clear.covers(p := Point(point))])
        self.links = {}

    def floor(self, point):
        ground = embankment.height(point.x, point.y)
        steps = [ground + self.steps[i][1] for i in self.step_index.query(point, predicate='covered_by')]
        return max([ground, *steps, *(y for shape, y in self.supports if shape.contains(point))])

    def row(self, point):
        return [round(point.x, 4), round(self.floor(point), 4), round(point.y, 4), 0.]

    def linked(self, point):
        key = tuple(point.coords[0])
        if key not in self.links:
            nearby = self.vertices.query(point, predicate='dwithin', distance=78.)
            ordered = sorted((point.distance(self.vertices.geometries[i]), int(i)) for i in nearby)
            self.links[key] = any(distance < .001 or self.clear.covers(LineString([point, self.vertices.geometries[i]]))
                                  for distance, i in ordered[:28])
        return self.links[key]

    def select(self, point, area, extra, count):
        if area.is_empty:
            return []
        hits = [nearest_points(point, area)[1]]
        hits.extend(extra)
        for i in self.paths.query(area, predicate='intersects'):
            edge = self.paths.geometries[i].intersection(area)
            if not edge.is_empty:
                hits.append(nearest_points(point, edge)[1])
        result = []
        for candidate in sorted(hits, key=lambda p: (point.distance(p), p.x, p.y)):
            if all(candidate.distance(previous) > 1.1 for previous in result) and self.linked(candidate):
                result.append(candidate)
                if len(result) == count:
                    break
        return result

    def approaches(self, point, limit, *, outside=None, count=3):
        """Test local sidewalk and route candidates through the real collision mask."""
        area = self.sidewalk.intersection(point.buffer(limit))
        if outside is not None:
            area = area.difference(outside.buffer(.36, quad_segs=2))
        # Alternatives on either side of the anchor survive temporary vehicle or actor blockage.
        hits = []
        for radius in (1.1, 2.4, 4.5, 7., 11., 17., 26., 40.):
            if radius >= limit:
                break
            for angle in range(8):
                offset = angle * math.tau / 8
                candidate = Point(point.x + radius * math.cos(offset), point.y + radius * math.sin(offset))
                if area.covers(candidate):
                    hits.append(candidate)
        return self.select(point, area, hits, count)

    def at_outline(self, point, shape, *, outside, limit=None):
        """Find another public side of the same property if its nearest side is blocked."""
        zone = shape.buffer(11., quad_segs=2)
        if outside:
            zone = zone.difference(shape.buffer(.36, quad_segs=2))
        if limit is not None:
            zone = zone.intersection(point.buffer(limit))
        area = self.sidewalk.intersection(zone)
        nearby = [nearest_points(point, part)[1] for part in outer_district._components(area, 'Polygon')]
        return self.select(point, area, nearby, 3)


class Buildings:
    def __init__(self, features):
        self.entries = [item for item in features if item.tags.get('building') not in (None, 'no', 'roof')
                        and item.tags.get('location') != 'underground' and item.tags.get('parking') != 'underground']
        self.index = STRtree([item.shape for item in self.entries])

    def nearby(self, point, distance, address=''):
        entries = [self.entries[i] for i in self.index.query(point, predicate='dwithin', distance=distance)]
        matching = [item for item in entries if address and norm(item.address) == norm(address)]
        return min(matching or entries, key=lambda item: (item.shape.distance(point), item.shape.area, item.id), default=None)

    def facility(self, feature):
        """A school/clinic ground can contain the addressed main building."""
        candidates = [self.entries[i] for i in self.index.query(feature.shape, predicate='covers') if self.entries[i].address]
        return max(candidates, key=lambda item: (item.shape.area, item.id), default=None)


def features(xml, boundary):
    areas, roads, points = outer_district.read_features(xml, local, boundary)
    grouped = defaultdict(list)
    for tags, shape, key in areas:
        grouped[key].append((tags, shape))
    area_features = [Feature(key if key.startswith('r') else 'w' + key, rows[0][0], unary_union([p for _, p in rows]))
                     for key, rows in grouped.items()]
    node_features = [Feature('n' + key, tags, Point(point)) for tags, point, key in points]

    nodes = {node.get('id'): local(float(node.get('lon')), float(node.get('lat'))) for node in xml.findall('node')}
    lines = defaultdict(list)
    for way in xml.findall('way'):
        tags = outer_district._tags(way)
        kind = category(tags, named=bool(tags.get('name')))
        if not tags.get('name') or kind is None or kind[0] not in ('street', 'canal', 'bridge', 'stop'):
            continue
        if tags.get('tunnel') not in (None, 'no', 'building_passage') or tags.get('area') == 'yes':
            continue
        coords = [nodes[ref] for nd in way.findall('nd') if (ref := nd.get('ref')) in nodes]
        if len(coords) < 2:
            continue
        line = LineString(coords).intersection(boundary)
        if not line.is_empty and line.length > 0:
            lines[kind[0], norm(tags['name'])].append((way.get('id'), tags, line))
    for rows in lines.values():
        key, tags, _ = min(rows, key=lambda row: int(row[0]))
        node_features.append(Feature('w' + key, tags, unary_union([line for _, _, line in rows])))
    return areas, roads, area_features, node_features


def record(identifier, name, kind, approaches, *, address='', aliases=(), entrance='', access='', level=None):
    result = {'id': identifier, 'name': name, 'category': kind}
    if address:
        result['address'] = address
    if aliases:
        unique = {norm(name)}
        result['aliases'] = []
        for alias in aliases:
            if norm(alias) not in unique:
                result['aliases'].append(alias)
                unique.add(norm(alias))
        if not result['aliases']:
            del result['aliases']
    if entrance:
        result['entrance'] = entrance
    if access or not approaches:
        result['access'] = access if approaches else NO_APPROACH
    if level is not None:
        result['level'] = level
    result['approaches'] = [list(point) for point in dict.fromkeys(tuple(point) for point in approaches)]
    return result


def numbered_entrance(feature, owner):
    tags = feature.tags
    entrance = tags.get('entrance')
    ref = tags.get('ref') or tags.get('addr:door') or ''
    if entrance in ('no', 'service', 'emergency', 'exit') or tags.get('access') == 'no':
        return ''
    if not re.fullmatch(r'\d+[А-Яа-яA-Za-z]?', ref):
        return 'Главный вход' if entrance == 'main' else ''
    residential = owner is not None and owner.tags.get('building') in ('apartments', 'residential', 'house')
    word = 'Подъезд' if residential or entrance == 'staircase' else 'Вход'
    return f'{word} {ref}'


def address_approaches(space, building, location, doors):
    if building is None:
        return space.approaches(location, 15.)
    # Use nearby survey points on the facade before choosing generic points at the building.
    result = []
    for door in sorted(doors, key=lambda door: (door.tags.get('entrance') != 'main', door.point.distance(location), door.id)):
        if building.shape.boundary.distance(door.point) > 2.5:
            continue
        result.extend(space.approaches(door.point, 5., outside=building.shape, count=1))
        if len(result) >= 3:
            return result
    facade = nearest_points(location, building.shape.boundary)[1]
    nearby = space.approaches(facade, 15., outside=building.shape)
    if not nearby:
        nearby = space.at_outline(location, building.shape, outside=True)
    for point in nearby:
        if all(point.distance(previous) > 1.1 for previous in result):
            result.append(point)
    return result[:3]


def business_approaches(space, feature, building, label):
    point = feature.point
    if building is None:
        return space.approaches(point, 16.)
    address = norm(building.address)
    if norm(label) == 'красное белое' and address == 'улица адмирала трибуца 7':
        # This specific shop's photographed door is part of the model, see REFERENCES.md.
        facade = nearest_points(Point(kb_storefront.DOOR_X, 199.), building.shape.boundary)[1]
    elif feature.shape.geom_type == 'Point' and not building.shape.covers(point):
        facade = point
    else:
        facade = nearest_points(point, building.shape.boundary)[1]
    close = space.approaches(facade, 12., outside=building.shape)
    return close or space.at_outline(point, building.shape, outside=True, limit=36.)


def plaza_portals(world, space, address):
    result = []
    for portal in world.get('interior', {}).get('portals', []):
        name = PORTAL_NAMES.get(portal['id'])
        if not name or portal['osm_node'] is None:
            continue
        outside = Point(portal['axis'][0])
        points = space.approaches(outside, 6., count=2)
        if points:
            result.append((outside, record(f"n{portal['osm_node']}", f'{name} Плазы', 'entrance',
                                           [space.row(p) for p in points], address=address, entrance=name,
                                           aliases=(name, f'{name} ТРЦ Жемчужная Плаза'), level=1)))
    return result


def merge_mall_directory(records, directory, site, osm_address, exterior):
    """Use first-party name/floor facts with independently modeled common-area approaches."""
    sites = [row for row in records if row.get('site') == site]
    zones = {row['level']: row for row in sites if row['category'] in MALL_PUBLIC_AREA}
    candidates = [row for row in sites if row['category'] not in ('mall', 'address', 'entrance', *MALL_PUBLIC_AREA)]
    removed, additions = set(), []
    used = set()
    address_aliases = [osm_address] if osm_address and norm(osm_address) != norm(MALL_DISPLAY_ADDRESS) else []
    for tenant in sorted(directory, key=lambda row: (norm(row['name']), row.get('level') or 0)):
        name = clean(tenant['name'])
        key = norm(name), tenant.get('level')
        if not name or key in used:
            continue
        used.add(key)
        kind, level = tenant.get('category') or 'shop', tenant.get('level')
        aliases = [*tenant.get('aliases', []), *SPOKEN_NAMES.get(norm(name), ()), *MALL_NAME_VARIANTS.get(norm(name), ())]
        known_names = {norm(alias) for alias in (name, *aliases)}
        nearby = [row for row in candidates if row['id'] not in removed and
                  (norm(row['name']) in known_names or norm(name) in {norm(alias) for alias in row.get('aliases', [])})]
        best = min(nearby, key=lambda row: (norm(row['name']) != norm(name), row['category'] != kind, row['id']),
                   default=None)
        identifier = best['id'] if best else 'plaza-' + sha256(f'{key[0]}:{level}'.encode('utf-8')).hexdigest()[:16]
        for matched in nearby:
            aliases.extend((matched['name'], *matched.get('aliases', [])))
            removed.add(matched['id'])
        zone = zones.get(level)
        if zone is not None:
            approaches = zone['approaches']
            access = MALL_PUBLIC_AREA[zone['category']] + '. Интерьер этой точки в игре отсутствует.'
        else:
            approaches = exterior
            access = 'До входа в ТЦ' if level is None else 'До входа в ТЦ. Этот этаж в игре недоступен.'
        row = record(identifier, name, kind, approaches, address=MALL_DISPLAY_ADDRESS,
                     aliases=aliases, access=access, level=level)
        row['site'] = site
        additions.append(row)

    result = []
    for row in records:
        if row['id'] in removed:
            continue
        # Some unbuilt points independently reuse 51А. The official building is
        # the numbered address destination. Its separately mapped shops retain their rows.
        if (row['category'] == 'address' and norm(row['address']) == norm(MALL_DISPLAY_ADDRESS)
                and row.get('site') != site):
            continue
        result.append(row)
    result.extend(additions)
    for row in result:
        if row.get('site') != site:
            continue
        row['address'] = MALL_DISPLAY_ADDRESS
        if row['category'] == 'address':
            row['name'] = MALL_DISPLAY_ADDRESS
        if address_aliases:
            row['addressAliases'] = address_aliases
    return result


def catalog(xml, world, walkways, directory=()):
    boundary = Polygon(world['play'])
    areas, roads, outlines, points = features(xml, boundary)
    space = WalkingSpace(world, boundary, areas, roads, walkways)
    buildings = Buildings(outlines)
    mall = Polygon(world.get('mall', []))
    mall_source = next((feature for feature in outlines if feature.id == 'w168301122'), None)
    mall_address = mall_source.address if mall_source else ''
    doors = [feature for feature in points if feature.tags.get('entrance') in ('staircase', 'yes', 'shop', 'main')
             and feature.tags.get('access') != 'no']
    portal_records = plaza_portals(world, space, mall_address)
    records = [row for _, row in portal_records]
    if mall_source is not None:
        for row in records:
            row['site'] = mall_source.id
    emitted = {row['id'] for row in records}
    omitted = []

    address_groups = defaultdict(list)
    for feature in (*outlines, *points):
        if feature.address and feature.tags.get('parking') != 'underground':
            address_groups[norm(feature.address)].append(feature)
    for group in address_groups.values():
        anchor = max(group, key=lambda feature: (feature.shape.area, feature.id))
        address = anchor.address
        if anchor == mall_source and portal_records:
            approaches = [row['approaches'][0] for _, row in portal_records]
        else:
            owner = buildings.nearby(anchor.point, 4., address)
            owner = owner if owner is not None and norm(owner.address) == norm(address) else None
            approaches = [space.row(p) for p in address_approaches(space, owner, anchor.point, doors)]
        if not approaches:
            omitted.append((anchor.id, 'address', address))
            if not boundary.covers(anchor.point):
                continue
        row = record(f'{anchor.id}-address', address, 'address', approaches, address=address)
        if anchor == mall_source:
            row['site'] = mall_source.id
        records.append(row)

    for door in doors:
        if door.id in emitted or mall.covers(door.point):
            continue
        owner = buildings.nearby(door.point, 2.5, door.address)
        address = door.address or (owner.address if owner else '')
        title = numbered_entrance(door, owner)
        if not title or not address:
            continue
        approaches = space.approaches(door.point, 5., outside=owner.shape if owner else None)
        if not approaches:
            omitted.append((door.id, 'entrance', f'{address}, {title}'))
        title_names = names(door.tags, title)
        records.append(record(door.id, title_names[0], 'entrance', [space.row(p) for p in approaches],
                              address=address, aliases=(*title_names[1:], f'{address} {title}'), entrance=title,
                              access='Снаружи у подъезда' if title.startswith('Подъезд') else 'Снаружи у входа'))
        emitted.add(door.id)

    for identifier, address, title, alias, coordinates in STORY_ENTRANCES:
        point = Point(coordinates)
        if boundary.covers(point) and norm(address) in address_groups:
            nearby = space.approaches(point, 4.)
            options = [point] if space.clear.covers(point) else []
            options.extend(p for p in nearby if p.distance(point) > .6 or not options)
            row = record(identifier, title, 'entrance', [space.row(p) for p in options[:3]],
                         address=address, aliases=(alias, f'{address} {title}'), entrance=title, access='Снаружи у подъезда')
            if identifier == 'game-grisha-entrance':
                row['addressAliases'] = ['улица Адмирала Черокова, 22']
            records.append(row)

    stop_platforms = [feature for feature in (*outlines, *points) if feature.tags.get('public_transport') == 'platform'
                      or feature.tags.get('highway') == 'bus_stop']
    seen = defaultdict(list)
    for feature in (*outlines, *points):
        tags = feature.tags
        if feature.id in emitted or tags.get('entrance') or not boundary.intersects(feature.shape):
            continue
        if tags.get('access') == 'no' or tags.get('disused') == 'yes' or tags.get('abandoned') == 'yes':
            continue
        named = any(tags.get(key) for key in ('name', 'name:ru', 'brand', 'brand:ru', 'official_name'))
        classification = category(tags, named)
        if classification is None:
            continue
        kind, label = classification
        labels = names(tags, label, atms=kind == 'atm')
        name, *aliases = labels
        if kind == 'stop':
            if tags.get('public_transport') == 'stop_position' and any(
                    norm(other.tags.get('name', '')) == norm(name) and feature.shape.distance(other.shape) < 27.
                    for other in stop_platforms):
                continue
            if named:
                shortened = re.sub(r'^(улица|проспект|набережная)\s+', '', name, flags=re.IGNORECASE)
                aliases.extend((name, f'Остановка {shortened}'))
                if ',' not in shortened:
                    street = re.sub(r'^(Адмирала|Капитана|Лётчика)\s+', '', shortened, flags=re.IGNORECASE)
                    aliases.append(f'Остановка {street}')
                name = f'Остановка «{name}»'
        if kind == 'parking' and tags.get('parking') in ('underground', 'multi-storey') and not named:
            continue
        point = feature.point
        in_bounds = boundary.covers(point)
        if not in_bounds:
            point = feature.shape.intersection(boundary).representative_point()
        inside_mall = mall.covers(point) and kind not in ('park', 'canal', 'street')
        owner = buildings.nearby(point, 3.5, feature.address)
        if kind in ('school', 'kindergarten', 'clinic', 'hospital') and not feature.address and not feature.shape.geom_type == 'Point':
            owner = buildings.facility(feature) or owner
        address = feature.address or (mall_address if inside_mall else '') or (owner.address if owner else '')
        key = (kind, norm(name), norm(address))
        if named and any(point.distance(previous) < 12. for previous in seen[key]):
            continue
        access, entrance = '', ''
        if (inside_mall or feature == mall_source) and portal_records:
            ordered = sorted(portal_records, key=lambda portal: (portal[0].distance(point), portal[1]['id']))
            if feature == mall_source:
                ordered = portal_records
            approaches = [row['approaches'][0] for _, row in ordered]
            access = 'До входа в ТЦ'
            if len(approaches) == 1:
                entrance = ordered[0][1]['entrance']
        else:
            building = owner if kind not in ('stop', 'street', 'bridge', 'canal', 'park', 'square', 'playground', 'sport', 'residential') else None
            if building is not None and building.shape.distance(point) < 4.:
                selected = business_approaches(space, feature, building, name)
                access = 'К зданию' if not building.shape.equals(feature.shape) else ''
            else:
                limit = 55. if kind in ('canal', 'street', 'residential', 'bridge') else 24.
                selected = space.approaches(point, limit)
                if not selected and feature.shape.geom_type != 'Point':
                    selected = space.at_outline(point, feature.shape.intersection(boundary), outside=False)
            approaches = [space.row(p) for p in selected]
        if feature.id in MODELED_APPROACHES:
            coordinates, modeled_access = MODELED_APPROACHES[feature.id]
            approach = Point(coordinates)
            if boundary.covers(approach) and space.clear.covers(approach):
                if modeled_access:
                    approaches = [space.row(p) for p in space.approaches(approach, 4.)] + approaches
                approaches = [space.row(approach), *(p for p in approaches
                    if .6 < math.hypot(p[0] - approach.x, p[2] - approach.y) < (5. if modeled_access else math.inf))][:3]
                access = modeled_access
        if not approaches:
            omitted.append((feature.id, kind, name))
            if not in_bounds:
                continue
        row = record(feature.id, name, kind, approaches, address=address,
                     aliases=aliases, entrance=entrance, access=access)
        if (inside_mall or feature == mall_source) and mall_source is not None:
            row['site'] = mall_source.id
        records.append(row)
        emitted.add(feature.id)
        seen[key].append(point)

    if mall_source is not None:
        decks = world.get('interior', {}).get('decks', [])
        for identifier, name, kind, aliases, level, approaches in MALL_ZONES:
            if level <= len(decks) and all(row[1] == decks[level - 1][1] and
                    Polygon(decks[level - 1][0][0], decks[level - 1][0][1:]).covers(Point(row[0], row[2]))
                    for row in approaches):
                row = record(identifier, name, kind, approaches, address=mall_address, aliases=aliases, level=level)
                row['site'] = mall_source.id
                records.append(row)
        if directory:
            records = merge_mall_directory(records, directory, mall_source.id, mall_address,
                                           [row['approaches'][0] for _, row in portal_records])
    return sorted(records, key=lambda row: row['id']), omitted


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--osm', type=Path, default=ROOT / 'tools/sector.osm.gz')
    parser.add_argument('--world', type=Path, default=ASSETS / 'world.json')
    parser.add_argument('--routes', type=Path, default=ASSETS / 'pedestrian-routes.bin')
    parser.add_argument('--mall-directory', type=Path, default=MALL_DIRECTORY)
    parser.add_argument('--output', type=Path, default=ASSETS / 'npc-places.json')
    parser.add_argument('--audit', type=Path, help='write source IDs without a safe local walking approach')
    args = parser.parse_args()
    with gzip.open(args.osm, 'rb') as stream:
        xml = ElementTree.parse(stream)
    world = json.loads(args.world.read_text(encoding='utf-8'))
    directory = json.loads(args.mall_directory.read_text(encoding='utf-8'))
    records, omitted = catalog(xml, world, route_lines(args.routes), directory)
    encoded = ',\n'.join(json.dumps(row, ensure_ascii=False, separators=(',', ':')) for row in records)
    with TemporaryDirectory(prefix='.npc-places-', dir=args.output.parent) as staging:
        output = Path(staging) / args.output.name
        output.write_text('[\n' + encoded + '\n]\n', encoding='utf-8')
        output.replace(args.output)
    if args.audit:
        args.audit.write_text(json.dumps(sorted(omitted), ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    unavailable = sum(not row['approaches'] for row in records)
    print(f'{args.output}: {len(records)} mapped places, {unavailable} with no verified approach')
    print(', '.join(f'{key}={count}' for key, count in sorted(Counter(row['category'] for row in records).items())))


if __name__ == '__main__':
    main()
