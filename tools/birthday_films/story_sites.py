"""Exterior props shared by the authored shots and the walkable district."""
from dataclasses import replace
from functools import lru_cache
from math import atan2, cos, pi, sin, tau

from stagekit import Prop, local


BAKERY = (-89.40, 0., 185.10)
# Courtyard wall of OSM way 258783197 at the story's fifth entrance.
GRISHA_WALL = (-559.8464, 0., 267.87)
GRISHA_OUT = (.9999763, .0068849)
# Yandex Maps entrance 6, projected onto the courtyard wall of OSM way 307078713.
DENIS_ADDRESS = 'Адмирала Трибуца, 10 · Подъезд 6'
DENIS_WALL = (345.108628, 0., 166.778862)
DENIS_ENTRY_YAW = atan2(.999994422, .003340041)
# Street-level blocking retains the original distance from the door.
DENIS_PORCH = (0., 0., 2.5512)


def loaf(at, *, yaw=0, scale=1):
    body = Prop('sphere', at, (.36 * scale, .166 * scale, .22 * scale), '#c88a43', yaw=yaw, shine=.06)
    scores = tuple(Prop('sphere', local(at, yaw, x * scale, .070 * scale, 0.),
                        (.019 * scale, .022 * scale, .129 * scale), '#f1bf75',
                        yaw=yaw + .31, shine=.03) for x in (-.08, .00, .08))
    return (body, *scores)


@lru_cache(maxsize=1)
def bakery_facade():
    def at(x, y=0., z=0.):
        return local(BAKERY, 0., x, y, z)

    return (
        Prop('box', at(-.20, 1.28, -.07), (.098, 2.52, 2.72), '#86674f'),
        Prop('box', at(-.10, 1.59, -.07), (.14, 1.40, 2.42), '#4c4640'),
        Prop('box', at(-.01, 2.24, -.08), (.18, .44, 2.82), '#9c6439'),
        # Short returns join the original counter to the baked wall behind it.
        Prop('box', at(-.388, 1.26, -1.397), (.944, 2.52, .105), '#86674f'),
        Prop('box', at(-.388, 1.26, 1.257), (.944, 2.52, .105), '#86674f'),
        Prop('box', at(-.388, 2.48, -.07), (.944, .08, 2.80), '#86674f'),
        Prop('box', at(.40, .46), (.60, .92, 1.94), '#76614b'),
        Prop('box', at(.40, .955), (.70, .095, 2.02), '#c9a778'),
        Prop('box', at(.705, .47), (.03, .38, 1.82), '#866548'),
        Prop('sign', at(.123, 2.25, -.08), (2.63, .42, .085), '#f0d4a0',
             yaw=pi / 2, text='ХЛЕБНИК'),
        *loaf(at(.34, 1.043, -.67), yaw=.18, scale=.83),
        *loaf(at(.37, 1.043, -.30), yaw=-.22, scale=.90),
    )


@lru_cache(maxsize=1)
def grisha_facade():
    nx, nz = GRISHA_OUT
    yaw = atan2(nx, -nz)

    def at(u, y, depth):
        x, ground, z = GRISHA_WALL
        return x + nx * depth - nz * u, ground + y, z + nz * depth + nx * u

    def box(u, y, depth, width, height, thickness, color, *, shine=.1):
        return Prop('box', at(u, y, depth), (width, height, thickness), color, yaw=yaw, shine=shine)

    # Match the cream panels and slate double doors used by the mapped entrances.
    slate, cream, trim = '#454d50', '#bab19d', '#bcbdb1'
    return (
        box(0., 1.34, .034, 2.15, 2.68, .115, cream),
        box(0., 2.744, .127, 2.24, .128, .298, '#96958b'),
        box(0., .029, .113, 1.70, .058, .275, '#96958b'),
        box(0., 1.20, .111, 1.56, 2.34, .093, slate, shine=.24),
        box(-.362, 1.159, .160, .654, 1.620, .012, '#738e99', shine=.43),
        box(.362, 1.159, .160, .654, 1.620, .012, '#637a86', shine=.43),
        box(0., 2.164, .160, 1.382, .270, .012, '#738e99', shine=.43),
        box(-.122, 1.175, .188, .027, .244, .064, trim, shine=.39),
        box(.122, 1.175, .188, .027, .244, .064, trim, shine=.39),
        box(-.915, 1.378, .107, .105, .204, .045, slate),
        box(-.915, 1.428, .134, .065, .036, .011, trim),
        box(0., 2.509, .109, 1.64, .268, .052, slate),
        Prop('sign', at(0., 2.509, .139), (1.58, .251, .025), '#f2e8ce',
             yaw=yaw, text='ПОДЪЕЗД 5'),
    )


def denis_position(x, y, z):
    return local(DENIS_WALL, DENIS_ENTRY_YAW, x, y, z)


def _denis_prop(prop):
    axis = None if prop.axis is None else local((0., 0., 0.), DENIS_ENTRY_YAW, *prop.axis)
    return replace(prop, at=denis_position(*prop.at), yaw=DENIS_ENTRY_YAW + prop.yaw, axis=axis)


def denis_entry_frame(frame):
    def person(actor):
        return replace(actor, at=denis_position(*actor.at), yaw=DENIS_ENTRY_YAW + actor.yaw)

    camera = replace(frame.camera, eye=denis_position(*frame.camera.eye),
                     target=denis_position(*frame.camera.target))
    return replace(frame, camera=camera, actors=tuple(map(person, frame.actors)),
                   dogs=tuple(map(person, frame.dogs)), props=tuple(map(_denis_prop, frame.props)))


def denis_entry_parts(opening, pressed):
    dark, stone, metal = '#534843', '#a48c73', '#565b58'
    parts = [
        Prop('box', (.02, 1.19, .0382), (1.55, 2.34, .054), '#282e2b', shine=.04),
        Prop('box', (.01, .036, .3612), (2.38, .077, .80), stone, shine=.06),
        Prop('box', (.00, 2.41, .3012), (2.56, .159, .69), stone, shine=.10),
        Prop('box', (.00, 2.315, .2012), (2.39, .041, .53), '#736854', shine=.09),
        Prop('box', (-.675, 1.185, .1632), (.169, 2.34, .137), stone, shine=.11),
        Prop('box', (.668, 1.185, .1632), (.169, 2.34, .137), stone, shine=.11),
        Prop('box', (.013, 2.62, .630), (2.36, .263, .096), metal, shine=.15),
        Prop('sign', (.01, 2.62, .686), (2.28, .221, .03), '#e5dbc6', yaw=pi, text=DENIS_ADDRESS),
        Prop('box', (.807, 1.218, .1512), (.139, .259, .063), '#414946', shine=.24),
        Prop('box', (.807, 1.270, .1882), (.096, .064, .020), '#7ac391' if pressed else '#51635e',
             glow=.5 * pressed),
        Prop('box', (.808, 1.186, .1892), (.086, .091, .016), '#818a83'),
        Prop('box', (-.85, 2.100, .1452), (.168, .23, .137), '#5d5146', shine=.18),
        Prop('box', (-.85, 2.119, .2192), (.115, .131, .037), '#f0c39c', glow=.59),
    ]
    for x in (-1.78, 1.73):
        parts.append(Prop('cup', (x, .226, .5412), (.48, .45, .48), dark, shine=.09))
        for i in range(4):
            parts.append(Prop('sphere', (x + .096 * cos(i * tau / 4), .46 + .034 * (i % 2),
                                         .5412 + .09 * sin(i * tau / 4)),
                              (.26, .24, .22), '#657850', shine=.05))

    def point(x, y, z):
        return local((-.55, .992, .1572), opening, x, y, z)

    parts.extend((
        Prop('box', point(.545, .083, 0.), (1.09, 2.14, .067), metal, yaw=opening, shine=.22),
        Prop('box', point(.545, .482, .041), (.89, .767, .026), '#809392', yaw=opening, shine=.54),
        Prop('box', point(.545, -.301, .040), (.90, .76, .016), '#626b61', yaw=opening, shine=.14),
        Prop('box', point(.868, -.069, .064), (.042, .245, .044), '#c3b1a0', yaw=opening, shine=.61),
        Prop('box', point(.906, -.040, .042), (.081, .026, .063), '#b6a491', yaw=opening, shine=.48),
    ))
    return parts, point(.86, -.010, .081)


@lru_cache(maxsize=1)
def denis_facade():
    props, _ = denis_entry_parts(0., 0.)
    return tuple(map(_denis_prop, props))


EXTERIORS = {'bakery-exterior': bakery_facade, 'grisha-exterior': grisha_facade, 'denis-exterior': denis_facade}
