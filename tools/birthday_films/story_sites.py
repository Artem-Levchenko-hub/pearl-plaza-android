"""Exterior props shared by the authored shots and the walkable district."""
from functools import lru_cache
from math import atan2, pi

from stagekit import Prop, local


BAKERY = (-89.40, 0., 185.10)
# Courtyard wall of OSM way 258783197 at the story's fifth entrance.
GRISHA_WALL = (-559.8464, 0., 267.87)
GRISHA_OUT = (.9999763, .0068849)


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


EXTERIORS = {'bakery-exterior': bakery_facade, 'grisha-exterior': grisha_facade}
