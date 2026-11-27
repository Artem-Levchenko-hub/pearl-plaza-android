"""Choose repeatable vehicle parking from the same features that build the district."""
from collections import defaultdict
import math
import random
import zlib

from shapely import affinity
from shapely.geometry import Point, Polygon, box
from shapely.strtree import STRtree

import parked_cars


FOOTWAYS = {'footway', 'path', 'pedestrian', 'steps', 'cycleway', 'bridleway'}
BIKE_PAINTS = ((58,107,132), (145,78,59), (99,118,80), (110,96,144), (77,92,96))
SCOOTER_PAINTS = ((161,56,46), (64,123,103), (215,151,62), (60,66,78))
SECTOR = 115.0
COURIER_AREAS = (('plaza', -49, 505, -42, 504), ('west', -344, 541, -339, 537),
                 ('east', 490, 473, 497, 474))


def footprint(x, z, heading, width, length):
    rect = box(-width/2, -length/2, width/2, length/2)
    return affinity.translate(affinity.rotate(rect, heading, origin=(0,0), use_radians=True), x, z)


def packed_color(rgb):
    r,g,b = rgb
    return r << 16 | g << 8 | b


class VehicleSpawns:
    def __init__(self):
        self.cars = []
        self.stands = []

    def car(self, key, model, x, z, heading, paint, _hull, bay):
        self.cars.append((key, model, x, z, heading, paint, bay))

    def bike(self, key, x, z, heading, paint):
        self.stands.append((key, 'bicycle', x, z, heading, paint))

    def finish(self, boundary, water, areas, roads, points, obstacles, raised, supports, plaza):
        # Each parked car keeps its bay, body colour and source model. The
        # runtime owns its mesh, shadow and collision after the bake.
        result = []
        ids = set()

        def append(key, model, x, z, heading, paint):
            ident = 4 + zlib.crc32(key.encode('utf8')) % (0xFFFFFF - 3)
            if ident in ids:
                raise ValueError(f'Duplicate vehicle identity for {key}')
            ids.add(ident)
            result.append([ident, model, packed_color(paint), round(x,5), round(z,5), round(heading,5)])

        solids = [Polygon(shell, holes) for shell,*holes in obstacles]
        solids.extend(box(x0,z0,x1,z1) for x0,z0,x1,z1,height in supports if height>.08)
        bike_solids = solids + [Polygon(shell, holes) for ((shell,*holes),height,*step) in raised
                               if height>.165 or (step and not step[0])]
        scooter_solids = solids + [Polygon(shell, holes) for ((shell,*holes),height,*step) in raised
                                  if height>.095 or (step and not step[0])]
        solid_index = {'bicycle':STRtree(bike_solids), 'scooter':STRtree(scooter_solids)}
        motor = [line.buffer(width/2+.35,quad_segs=2) for tags,line,width,_ in roads
                 if tags['highway'] not in FOOTWAYS]
        motor.extend(p for tags,p,_ in areas if tags.get('area:highway') not in
                     (None,'footway','pedestrian','path','cycleway'))
        paths = [line.buffer(min(.72,width/2),quad_segs=2) for tags,line,width,_ in roads
                 if tags['highway'] in FOOTWAYS]
        doors = [Point(pos).buffer(2.3) for tags,pos,_ in points
                 if tags.get('entrance') not in (None,'no')]
        excluded = STRtree(motor+paths+doors+[plaza])
        parked = _resolve_car_parking(self.cars,boundary,water,solid_index['scooter'])
        car_index = STRtree([row[-1] for row in parked] + [footprint(-68,506,0,1.87,4.24)])
        occupied = [(-56.8,518.6),(-47.8,518.9)]
        for key,model,x,z,heading,paint,_ in parked:
            append(key,model,x,z,heading,paint)

        def place(candidate, model, paint, *, rack=False, spacing=9.0):
            key,x,z,angle = candidate
            width,length = (.60,1.82) if model=='bicycle' else (.51,1.14)
            # Room to walk alongside, and a little extra for the swept vehicle body.
            hull = footprint(x,z,angle,width+.13,length+.34)
            if not boundary.covers(hull) or water.intersects(hull):
                return False
            if solid_index[model].query(hull,predicate='intersects').size:
                return False
            if car_index.query(hull.buffer(.42),predicate='intersects').size:
                return False
            if not rack and excluded.query(hull,predicate='intersects').size:
                return False
            if any((x-px)**2+(z-pz)**2<spacing**2 for px,pz in occupied):
                return False
            append(key,model,x,z,angle,paint)
            occupied.append((x,z))
            return True

        for key,model,x,z,angle,paint in self.stands:
            # Align with the rack and preserve the old colour. A small offset
            # can make room for the handlebars and a person's feet.
            shifts = [(0.,0.)] + [(d*math.cos(i*math.tau/8),d*math.sin(i*math.tau/8))
                                 for d in (.25,.5,1.0,1.5,2.0) for i in range(8)]
            if not any(place((key,x+dx,z+dz,angle), model, paint, rack=True, spacing=1.15) for dx,dz in shifts):
                raise ValueError(f'No clear spot at bicycle stand {key}')

        cells = defaultdict(list)
        for tags,line,width,key in roads:
            if (tags['highway'] not in FOOTWAYS or tags['highway']=='steps'
                    or tags.get('bridge') not in (None,'no') or tags.get('footway')=='crossing'
                    or tags.get('indoor')=='yes' or tags.get('level','0') not in ('0','0.0','ground')
                    or tags.get('access') in ('private','no') or tags.get('tunnel') not in (None,'no')):
                continue
            for along in range(4, int(line.length)-2, 7):
                origin = line.interpolate(along)
                a,b = (line.interpolate(along+delta) for delta in (-1,1))
                dx,dz = b.x-a.x,b.y-a.y
                length = math.hypot(dx,dz)
                if length<1.0:
                    continue
                rng = random.Random(f'vehicle-side:{key}:{along}')
                for side in (-1,1):
                    offset = side * (max(.80,width/2)+rng.uniform(.34,.64))
                    x,z = origin.x+offset*dz/length,origin.y-offset*dx/length
                    angle = math.atan2(dx,-dz)+rng.choice((0.,math.pi))+rng.uniform(-.14,.14)
                    cells[math.floor(x/SECTOR),math.floor(z/SECTOR)].append((f'footway:{key}:{along}:{side}',x,z,angle))

        for i,(name,cx,cz,x,z) in enumerate(COURIER_AREAS):
            nearby = [(x,z,0.)]
            nearby += [(x,z,angle) for candidates in cells.values() for _,x,z,angle in candidates
                       if 3.0<=math.hypot(x-cx,z-cz)<=8.5]
            nearby += [(cx+r*math.cos(a),cz+r*math.sin(a),a) for r in (4.,6.,8.)
                       for a in (j*math.tau/16 for j in range(16))]
            key = f'courier-start:{name}'
            if not any(place((key,*position),'bicycle',BIKE_PAINTS[i],spacing=2.0) for position in nearby):
                raise ValueError(f'No clear bike parking near courier area {name}')
            print('Courier-area bicycle:',name,result[-1][3:6],flush=True)

        for sector,candidates in sorted(cells.items()):
            rng = random.Random(f'vehicle-sector:{sector}')
            rng.shuffle(candidates)
            for model,palette in (('bicycle',BIKE_PAINTS),('scooter',SCOOTER_PAINTS)):
                for candidate in candidates:
                    if place(candidate, model, rng.choice(palette)):
                        break
        return result


def _resolve_car_parking(cars, boundary, water, solids):
    """Preserve the old centers, relocating the few intersecting baked props."""
    parked = []
    blocked = []
    footprints = [footprint(-68,506,0,1.87,4.24)]

    def check(model, x, z, heading):
        _,_,xa,xb,za,zb = parked_cars.read_model(model)
        width,length = xb-xa,zb-za
        hull = footprint(x,z,heading,width,length)
        if not boundary.covers(hull) or water.intersects(hull):
            return None
        if any(hull.distance(other)<.029 for other in footprints):
            return None
        if not solids.query(hull.buffer(.24),predicate='intersects').size:
            return hull
        # Match the runtime's cross-section discs near static obstacles.
        strip,slice_size = width/3,length/7
        radius = math.hypot(strip,slice_size)/2+.006
        sin,cos = math.sin(heading),math.cos(heading)
        for i in range(7):
            along = (i+.5)*slice_size-length/2
            for j in (-1,0,1):
                across = j*strip
                disc = Point(x-sin*along+cos*across,z+cos*along+sin*across).buffer(radius,quad_segs=8)
                if solids.query(disc,predicate='intersects').size:
                    return None
        return hull

    for key,model,x,z,heading,paint,bay in cars:
        hull = check(model,x,z,heading)
        if hull is None:
            blocked.append((key,model,x,z,heading,paint,bay))
        else:
            parked.append((key,model,x,z,heading,paint,hull))
            footprints.append(hull)

    for key,model,x,z,heading,paint,bay in blocked:
        moved = None
        for dist in (.12,.22,.35,.5,.7,1.,1.4,2.,2.5,3.2,4.,5.,6.,8.,10.,12.):
            for i in range(16):
                angle = heading+i*math.tau/16
                px,pz = x+dist*math.cos(angle),z+dist*math.sin(angle)
                if not bay.covers(Point(px,pz)):
                    continue
                hull = check(model,px,pz,heading)
                if hull is not None and bay.buffer(.015).covers(hull):
                    moved = (key,model,px,pz,heading,paint,hull)
                    print('Shifted obstructed parking:',key,'by',dist,'m',flush=True)
                    break
            if moved is not None:
                break
        if moved is None:
            raise ValueError(f'No unobstructed parking for {key} at {x:.2f}, {z:.2f}')
        parked.append(moved)
        footprints.append(moved[-1])
    return parked
